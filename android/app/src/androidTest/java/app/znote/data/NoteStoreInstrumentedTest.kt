package app.znote.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.znote.core.ExportBridge
import app.znote.model.Value
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

/**
 * 数据层（[NoteStore] + [ZNoteDb]）的 instrumented 测试。
 *
 * ## 为什么必须在这里测（JVM 单测测不了）
 *
 * `NoteStore` 的 SQL、删除/恢复的 lamport 语义、搜索索引、导入写库都跑在
 * **Android 的真实 SQLite** 上 —— JVM 单测里的 `android.jar` 是空壳（方法直接抛）。
 * 所以这些路径此前只能靠真机手工验证；本文件用**独立临时库**在模拟器/真机上重放。
 *
 * ## 隔离
 *
 * 每个用例用随机库名（`znote-test-<uuid>.db`）—— 不碰设备上的真实 `znote.db`；
 * 用例结束后 close + 删库。
 */
@RunWith(AndroidJUnit4::class)
class NoteStoreInstrumentedTest {

    private lateinit var context: Context
    private lateinit var dbName: String
    private lateinit var db: ZNoteDb
    private lateinit var store: NoteStore

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        dbName = "znote-test-${UUID.randomUUID()}.db"
        db = ZNoteDb(context, dbName)
        store = NoteStore(db)
        // 与 `ZNoteApp` 启动时的初始化同序：默认类型 → 加载类型注册表
        store.ensureDefaultType()
        store.loadTypes()
    }

    @After
    fun tearDown() {
        db.close()
        context.deleteDatabase(dbName)
    }

    private fun capture(text: String): String =
        (store.capture(text, source = "instrumented-test") as CaptureResult.Saved).blockId

    private fun setUpdatedAt(id: String, ts: Long) {
        db.writableDatabase.execSQL(
            "UPDATE ${ZNoteDb.TABLE_BLOCKS} SET updated_at = ? WHERE id = ?",
            arrayOf<Any>(ts, id),
        )
    }

    // ---------------------------------------------------------------- 捕获 / 读取

    @Test
    fun capture_落库并在待整理里可读回() {
        val id = capture("买牛奶")

        assertEquals(1, store.countByStatus("inbox"))
        val inbox = store.listInbox()
        assertEquals(listOf(id), inbox.map { it.id })
        assertEquals("买牛奶", inbox.single().body)

        val detail = store.detail(id)
        assertEquals("买牛奶", detail?.body)
        assertEquals("todo", detail?.typeId)
        assertEquals("inbox", detail?.status)
    }

    @Test
    fun capture_超长拒收且不落库() {
        val tooLong = "字".repeat(20_000)

        val result = store.capture(tooLong, source = "instrumented-test")

        assertTrue(result is CaptureResult.TooLong)
        assertEquals(0, store.count())
    }

    // ---------------------------------------------------------------- 删除 / 回收站 / 恢复

    @Test
    fun delete_进回收站_恢复后回到待整理() {
        val id = capture("要删的条目")

        assertTrue(store.deleteBlock(id))
        assertEquals(0, store.countByStatus("inbox"))

        val trash = store.trash(DEFAULT_TRASH_VISIBLE_DAYS)
        assertTrue(trash.blocks.any { it.blockId == id && it.kind == TrashKind.BLOCK })

        assertTrue(store.restoreBlock(id))
        assertEquals(1, store.countByStatus("inbox"))
        assertTrue(store.trash(DEFAULT_TRASH_VISIBLE_DAYS).blocks.none { it.blockId == id })
    }

    @Test
    fun deleteProperty_写属性墓碑_恢复后原值回来() {
        val id = capture("带标题")
        store.putValue(id, "title", Value.Text("原来的标题"))
        assertTrue(store.blockProperties(id).any { it.first == "title" })

        assertTrue(store.deleteProperty(id, "title"))
        assertFalse(store.blockProperties(id).any { it.first == "title" })

        assertTrue(store.restoreProperty(id, "title"))
        assertEquals(
            Value.Text("原来的标题"),
            store.blockProperties(id).first { it.first == "title" }.second,
        )
    }

    // ---------------------------------------------------------------- 搜索

    @Test
    fun search_降级LIKE路径_按更新时间倒序且排除已删除() {
        // 2 个汉字 = 命中 LIKE 降级路径（trigram 最小 3 字符，FTS 走不到）
        val older = capture("咖啡 老的一条")
        val newer = capture("咖啡 新的一条")
        // 时间戳是墙钟毫秒，两次捕获可能同毫秒 → 显式拉开，测排序而不是测运气
        setUpdatedAt(older, 1_000L)
        setUpdatedAt(newer, 2_000L)

        val hits = store.search("咖啡", 50)
        assertEquals(
            "降级 LIKE 路径必须按 updated_at DESC（此前按 ULID 升序 = 最早命中最前）",
            listOf(newer, older),
            hits.map { it.id },
        )

        assertTrue(store.deleteBlock(newer))
        val afterDelete = store.search("咖啡", 50)
        assertTrue(afterDelete.none { it.id == newer })
        assertEquals(listOf(older), afterDelete.map { it.id })
    }

    @Test
    fun search_三字以上命中_且limit如实截断() {
        val id = capture("机器学习 第一课")
        capture("机器学习 第二课")

        val hits = store.search("机器学习", 50)
        assertTrue("3 字符以上必须能命中（FTS 可用走 FTS，不可用走 LIKE）", hits.any { it.id == id })

        val limited = store.search("机器学习", 1)
        assertEquals(1, limited.size)
    }

    @Test
    fun listRecent_按更新时间倒序_并遵守limit() {
        val a = capture("第一种")
        val b = capture("第二种")
        setUpdatedAt(a, 1_000L)
        setUpdatedAt(b, 2_000L)

        assertEquals(listOf(b, a), store.listRecent(50).map { it.id })
        assertEquals(listOf(b), store.listRecent(1).map { it.id })
    }

    // ---------------------------------------------------------------- 导出 / 导入

    @Test
    fun exportJson_导回新库_幂等且导入后可检索() {
        val id = capture("导出导入闭环 Alpha")
        val archive = run {
            val json = ExportBridge.toJson(
                types = store.allTypesForExport(),
                blocks = store.allBlocksForExport(),
                exportedAt = 1_700_000_000_000L,
                exportedAtLocal = null,
            )
            ExportBridge.parseImport(json)
        }

        // 同一个库导入：只增不改 → 块已存在 → 全跳过
        val same = store.importArchive(archive)
        assertEquals(0, same.addedBlocks)

        // 新库导入：块写进去，且**导入后搜得到**（reindex 已执行）
        val db2Name = "znote-test-import-${UUID.randomUUID()}.db"
        val db2 = ZNoteDb(context, db2Name)
        try {
            val store2 = NoteStore(db2)
            store2.ensureDefaultType()
            store2.loadTypes()

            val first = store2.importArchive(archive)
            assertTrue("新库应写入导入的块", first.addedBlocks >= 1)
            assertEquals(1, store2.countByStatus("inbox"))
            assertEquals("导出导入闭环 Alpha", store2.detail(id)?.body)
            assertTrue(
                "导入后必须能检索到",
                store2.search("导出导入闭环", 50).any { it.id == id },
            )

            // 同一个文件再导一次 → 幂等（零新增、零重复）
            val second = store2.importArchive(archive)
            assertEquals(0, second.addedBlocks)
            assertEquals(1, store2.countByStatus("inbox"))
        } finally {
            db2.close()
            context.deleteDatabase(db2Name)
        }
    }

    // ---------------------------------------------------------------- 迁移

    @Test
    fun migrateV1到V2_补墓碑列且不丢旧数据() {
        // 用**另一个库名**手工造一个 v1 形状（properties 表没有 5 个墓碑列），
        // 再用 DB_VERSION=2 的 ZNoteDb 打开 → 走 onUpgrade → migrateToV2。
        val v1Name = "znote-test-v1-${UUID.randomUUID()}.db"
        val v1File = context.getDatabasePath(v1Name)
        v1File.parentFile?.mkdirs()
        try {
            android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(v1File, null).use { raw ->
                // v1 的 blocks 表（v1 已有 deleted* 列）+ properties 表（无 deleted* 列）
                raw.execSQL(
                    """
                    CREATE TABLE blocks (
                      id TEXT PRIMARY KEY NOT NULL,
                      type_id TEXT NOT NULL,
                      created_at INTEGER NOT NULL,
                      updated_at INTEGER NOT NULL,
                      deleted INTEGER NOT NULL DEFAULT 0,
                      deleted_at INTEGER NOT NULL DEFAULT 0,
                      deleted_lamport INTEGER NOT NULL DEFAULT 0,
                      deleted_device TEXT NOT NULL DEFAULT '',
                      deleted_instance TEXT NOT NULL DEFAULT ''
                    )
                    """.trimIndent(),
                )
                raw.execSQL(
                    """
                    CREATE TABLE properties (
                      block_id TEXT NOT NULL,
                      key TEXT NOT NULL,
                      value TEXT NOT NULL,
                      lamport INTEGER NOT NULL,
                      device_id TEXT NOT NULL,
                      instance TEXT NOT NULL,
                      ts INTEGER NOT NULL,
                      PRIMARY KEY (block_id, key)
                    )
                    """.trimIndent(),
                )
                raw.execSQL(
                    "INSERT INTO properties VALUES ('b1','title','{\"t\":\"Text\",\"v\":\"旧值\"}',1,'d','i',1)",
                )
                raw.version = 1
            }

            val v1Db = ZNoteDb(context, v1Name)
            try {
                v1Db.writableDatabase // 触发 onUpgrade（SQLiteOpenHelper 按 version 走）
                v1Db.writableDatabase.rawQuery("PRAGMA table_info(properties)", null).use { c ->
                    val cols = buildSet {
                        while (c.moveToNext()) add(c.getString(c.getColumnIndexOrThrow("name")))
                    }
                    for (col in listOf(
                        "deleted",
                        "deleted_at",
                        "deleted_lamport",
                        "deleted_device",
                        "deleted_instance",
                    )) {
                        assertTrue("迁移后 properties 应有 $col", col in cols)
                    }
                }
                v1Db.writableDatabase.rawQuery(
                    "SELECT value FROM properties WHERE block_id='b1' AND key='title'",
                    null,
                ).use { c ->
                    assertTrue(c.moveToFirst())
                    assertEquals("{\"t\":\"Text\",\"v\":\"旧值\"}", c.getString(0))
                }
            } finally {
                v1Db.close()
            }
        } finally {
            context.deleteDatabase(v1Name)
        }
    }

    // ---------------------------------------------------------------- 检索索引（2026-12-22 · D1）

    private fun ftsCount(dbToCount: ZNoteDb): Int =
        dbToCount.readableDatabase.rawQuery("SELECT COUNT(*) FROM ${ZNoteDb.TABLE_FTS}", null)
            .use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

    private fun searchIndexCount(): Int =
        db.readableDatabase.rawQuery("SELECT COUNT(*) FROM ${ZNoteDb.TABLE_SEARCH}", null)
            .use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

    @Test
    fun trigramAvailable_关闭并重开同一个库后与首次一致_搜索仍可用() {
        val first = db.trigramAvailable
        val id = capture("关于重新打开数据库的验证条目")
        db.close()

        // 同一个库名再开一次 → SQLiteOpenHelper 只走 onOpen（onCreate 不再跑）
        val db2 = ZNoteDb(context, dbName)
        try {
            val store2 = NoteStore(db2)
            store2.loadTypes()
            assertEquals("重开库后 trigramAvailable 不应丢", first, db2.trigramAvailable)

            // 再捕获一条 → reindex 应继续写 FTS（两表行数保持一致）
            val id2 = (store2.capture("第二条验证文本", source = "instrumented-test") as CaptureResult.Saved).blockId
            if (db2.trigramAvailable) {
                assertTrue("FTS 应命中重开前捕获的块", store2.search("重新打开").any { it.id == id })
                assertTrue("FTS 应命中重开后捕获的块", store2.search("第二条验证").any { it.id == id2 })
                val fts = ftsCount(db2)
                val searchRows = db2.readableDatabase
                    .rawQuery("SELECT COUNT(*) FROM ${ZNoteDb.TABLE_SEARCH}", null)
                    .use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
                assertEquals("block_fts 行数应与 block_search 一致", searchRows, fts)
            }
        } finally {
            db2.close()
        }
    }

    @Test
    fun ensureSearchIndex_FTS为空时自动重建补回() {
        if (!db.trigramAvailable) return // API 34 以下没有 trigram → 不走这条
        val id = capture("补齐全文索引的验证内容")

        // 先让索引完整、版本号就位（否则走到的是「版本不符」那条旧路径，测不到 FTS 一致性校验）
        store.ensureSearchIndex()
        val deadline0 = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < deadline0 &&
            store.readSearchIndexVersion() != ZNoteDb.SEARCH_INDEX_VERSION
        ) Thread.sleep(20)
        assertEquals(ZNoteDb.SEARCH_INDEX_VERSION, store.readSearchIndexVersion())

        // 人工破坏：清空 FTS（模拟旧版本只在建库时探测 → 之后 FTS 从未写入/停在旧规则）
        db.writableDatabase.execSQL("DELETE FROM ${ZNoteDb.TABLE_FTS}")
        assertEquals(0, ftsCount(db))

        store.ensureSearchIndex() // 重建在 NoteStore.scope（IO）里异步跑 → 轮询等待

        val deadline = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < deadline && ftsCount(db) == 0) Thread.sleep(20)
        assertTrue("ensureSearchIndex 应重建 FTS", ftsCount(db) > 0)
        assertEquals(ftsCount(db), searchIndexCount())
        assertTrue("重建后应能搜到", store.search("补齐全文").any { it.id == id })
    }

    // ---------------------------------------------------------------- 捕获事务（2026-12-22 · D4/A5）

    private fun scalarCount(table: String): Int =
        db.readableDatabase.rawQuery("SELECT COUNT(*) FROM $table", null)
            .use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

    @Test
    fun capture_中途失败_整条回滚不留空块() {
        // 注入：写 properties 的 body 行时 abort → capture 在「块行已插入」之后抛异常
        db.writableDatabase.execSQL(
            "CREATE TRIGGER fail_body_insert BEFORE INSERT ON ${ZNoteDb.TABLE_PROPERTIES} " +
                "WHEN NEW.key = 'body' BEGIN SELECT RAISE(ABORT, 'injected-capture-failure'); END",
        )
        try {
            // 基线：setUp 的 ensureDefaultType 已经在 properties 里写了 type:todo 的属性行
            val propsBefore = scalarCount(ZNoteDb.TABLE_PROPERTIES)
            val searchBefore = scalarCount(ZNoteDb.TABLE_SEARCH)
            val statsBefore = scalarCount(ZNoteDb.TABLE_STATS)
            var threw = false
            try {
                store.capture("这条应当被回滚", source = "tx-test")
            } catch (e: Exception) {
                threw = true
            }
            assertTrue("应抛出异常（让调用方提示失败）", threw)
            assertEquals("块行应回滚", 0, store.count())
            assertEquals("属性行应回滚（不能留下半截属性）", propsBefore, scalarCount(ZNoteDb.TABLE_PROPERTIES))
            assertEquals("检索索引应回滚", searchBefore, scalarCount(ZNoteDb.TABLE_SEARCH))
            assertEquals("统计应回滚", statsBefore, scalarCount(ZNoteDb.TABLE_STATS))
        } finally {
            db.writableDatabase.execSQL("DROP TRIGGER IF EXISTS fail_body_insert")
        }

        // 触发器移除后，同一条 capture 能正常保存（连接没被弄坏）
        assertTrue(store.capture("恢复后可以保存", source = "tx-test") is CaptureResult.Saved)
        assertEquals(1, store.count())
    }

    // ---------------------------------------------------------------- 捕获入口兜底与 fileAsTodo 事务（2026-12-22 · A5 补）

    @Test
    fun captureSafely_写库异常_返回failure不抛() {
        // 注入：写 properties 的 body 行时 abort → capture 抛异常
        db.writableDatabase.execSQL(
            "CREATE TRIGGER fail_body_safely BEFORE INSERT ON ${ZNoteDb.TABLE_PROPERTIES} " +
                "WHEN NEW.key = 'body' BEGIN SELECT RAISE(ABORT, 'injected'); END",
        )
        try {
            val outcome = kotlinx.coroutines.runBlocking {
                captureSafely(store, "入口兜底测试", "test") { "todo" }
            }
            assertTrue("异常必须变成 Result.failure（三个入口据此提示、不崩）", outcome.isFailure)
            assertEquals("失败后不留空块", 0, store.count())
        } finally {
            db.writableDatabase.execSQL("DROP TRIGGER IF EXISTS fail_body_safely")
        }
        // 触发器移除后正常保存
        val ok = kotlinx.coroutines.runBlocking {
            captureSafely(store, "触发器移除后可保存", "test") { "todo" }
        }
        assertTrue(ok.isSuccess)
        assertEquals(1, store.count())
    }

    @Test
    fun fileAsTodo_两条属性同事务_中途失败整段回滚() {
        val id = capture("归档成待办")
        assertEquals("inbox", store.propertyText(id, "status"))

        val prev = store.fileAsTodo(id)
        assertEquals("原 plan 为空 → 撤销信息为 null", null, prev)
        assertEquals("open", store.propertyText(id, "status"))
        assertEquals(
            Value.Bool(true),
            store.blockProperties(id).firstOrNull { it.first == "plan" }?.second,
        )

        // 失败注入：plan 的 INSERT abort → status 必须回滚回 inbox（不能留「状态改了、计划没进」）
        val id2 = capture("归档失败注入")
        db.writableDatabase.execSQL(
            "CREATE TRIGGER fail_plan_insert BEFORE INSERT ON ${ZNoteDb.TABLE_PROPERTIES} " +
                "WHEN NEW.key = 'plan' BEGIN SELECT RAISE(ABORT, 'injected'); END",
        )
        try {
            var threw = false
            try {
                store.fileAsTodo(id2)
            } catch (e: Exception) {
                threw = true
            }
            assertTrue("应抛出异常（调用方据此提示失败）", threw)
            assertEquals("status 应回滚", "inbox", store.propertyText(id2, "status"))
            assertEquals(
                "plan 不应存在",
                null,
                store.blockProperties(id2).firstOrNull { it.first == "plan" },
            )
        } finally {
            db.writableDatabase.execSQL("DROP TRIGGER IF EXISTS fail_plan_insert")
        }
        // 移除触发器后可正常归入
        store.fileAsTodo(id2)
        assertEquals("open", store.propertyText(id2, "status"))
    }
}
