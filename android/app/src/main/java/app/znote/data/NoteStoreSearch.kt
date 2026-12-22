package app.znote.data

import android.content.ContentValues
import android.database.Cursor
import app.znote.model.DefaultTypePatches
import app.znote.model.Dir
import app.znote.model.PlanItem
import app.znote.model.PropDef
import app.znote.model.SortSpec
import app.znote.model.TypeDef
import app.znote.model.TypeDefCodec
import app.znote.model.TypeDraft
import app.znote.model.Value
import app.znote.model.ValueCodec
import app.znote.model.ValueType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import uniffi.znote_core_bridge.remainingVisibilityDays

/**
 * 全文检索。
 *
 * 两条路径：
 *
 * - **trigram 可用**（Android 14+）：走 FTS5 索引。但 trigram 的最小匹配长度是
 *   **3 字符** → 1–2 字的查询（如"钱""会议"）命中不了，退回 `LIKE`。
 * - **trigram 不可用**（Android 12/13，系统 SQLite 3.32a）：一律走 `LIKE` 包含匹配。
 *
 * `LIKE` 路径查 `body` 与 `tags` 两个属性 —— 与 FTS 索引范围一致
 * （`ui_hint ∈ {Title, Body}` 或 `value_type = Tags`，见 SPEC-core-model.md §11.1.2）。
 * value 存的是 JSON（`{"t":..,"v":..}`），`LIKE '%q%'` 命中的是 JSON 里的原文，
 * 够用 —— 个人自用工具的数据量下无需索引加速。
 *
 * ⚠️ **结果排序**：FTS 路径按相关度（`rank`）；降级 LIKE 路径按 `b.updated_at DESC`
 *    （与时间线一致）。此前降级路径写 `ORDER BY s.block_id` = ULID 升序 = **最早命中最前**。
 */
internal fun NoteStore.search(query: String, limit: Int = 50): List<BlockSummary> {
    val q = query.trim()
    if (q.isEmpty()) return emptyList()
    return if (db.trigramAvailable && q.length >= 3) {
        val match = "\"" + q.replace("\"", "\"\"") + "\""
        queryBlocks(
            // ⚠️ **必须 JOIN blocks 表** —— `queryBlocks` 需要 `type_id` 与 `updated_at`。
            //    且必须 `b.deleted = 0`：原实现经 `detail(id)` 过滤了已删除的块，
            //    现在不 JOIN 过滤就会把回收站里的条目搜出来。
            """
            SELECT b.id, b.type_id, b.updated_at FROM ${ZNoteDb.TABLE_FTS} f
            JOIN ${ZNoteDb.TABLE_BLOCKS} b ON b.id = f.block_id
            WHERE ${ZNoteDb.TABLE_FTS} MATCH ? AND b.deleted = 0
            ORDER BY rank LIMIT ?
            """.trimIndent(),
            arrayOf(match, limit.toString()),
        )
    } else {
        // ⚠️ 扫 `block_search`（**解码后的纯文本**）而不是 `properties.value`（JSON 编码）。
        //    后者会命中 JSON 的结构字段 —— 搜 "Text" 返回全部文本属性、搜 "v" 返回全部条目。
        //    LIKE 的通配符必须转义，否则用户搜 "%" 会变成全表匹配。
        val pattern = LikePattern.contains(q)
        queryBlocks(
            // ⚠️ 同上：JOIN blocks 表拿 `type_id`/`updated_at`，并排除已删除的块。
            // ⚠️ **保留三引号写法** —— `ESCAPE '\'` 在三引号里是合法的（与改动前一致）。
            """
            SELECT b.id, b.type_id, b.updated_at FROM ${ZNoteDb.TABLE_SEARCH} s
            JOIN ${ZNoteDb.TABLE_BLOCKS} b ON b.id = s.block_id
            WHERE s.text LIKE ? ESCAPE '\' AND b.deleted = 0
            ORDER BY b.updated_at DESC LIMIT ?
            """.trimIndent(),
            arrayOf(pattern, limit.toString()),
        )
    }
}

// ------------------------------------------------------------ FTS 维护

/**
 * 重建一个块的检索内容。
 *
 * 写入两个地方：
 * 1. `block_search`（纯文本）—— **降级路径**（无 trigram）扫它。
 *    命中范围与 FTS 一致，且不含 JSON 结构噪声。
 * 2. `block_fts`（trigram 虚表）—— trigram 可用时才有。
 */
internal fun NoteStore.reindex(blockId: String) {
    val typeId = writable.rawQuery(
        "SELECT type_id FROM ${ZNoteDb.TABLE_BLOCKS} WHERE id = ?",
        arrayOf(blockId),
    ).use { c -> if (c.moveToFirst()) c.getString(0) else return }

    val def = types[typeId]
    val parts = mutableListOf<String>()

    writable.rawQuery(
        // ⚠️ **必须排除属性级墓碑** —— 已删除的属性不进检索索引
        "SELECT key, value FROM ${ZNoteDb.TABLE_PROPERTIES} WHERE block_id = ? AND deleted = 0",
        arrayOf(blockId),
    ).use { c ->
        while (c.moveToNext()) {
            val key = c.getString(0)
            val value = runCatching { ValueCodec.decode(c.getString(1)) }.getOrNull() ?: continue
            val prop = def?.prop(key) ?: continue
            // 索引范围：`ui_hint ∈ {Title, Body}` 或 `value_type = Tags`
            // （SPEC-core-model.md §11.1.2）
            val searchable = prop.uiHint.isSearchable || prop.valueType == ValueType.TAGS
            // ⚠️ **枚举另外走一条判据**（2026-11-15 起，索引版本 2）。
            //
            // 为什么：枚举的**存储值是 literal**（`open` / `inbox` / `done`），
            // 而用户界面显示的是 **label**（「进行中」/「收集箱」/「已完成」）。
            // 只索引 literal 时，用户照着界面上的词搜「进行中」→ **一条都搜不到**。
            // 这不是边缘情况：状态是每一条待办都有的属性。
            //
            // ⚠️ 仍然**不索引** Num / Bool / Date / Ref ——
            //    它们没有「用户看得见却在索引里没有」的问题
            //    （日期由视图 filter 表达，见 §11.2）。
            val searchableEnum = value is Value.Enum
            if (!searchable && !searchableEnum) continue
            when (value) {
                // ⚠️ **空值不入索引**（SPEC-editor.md §3.5）→ 清空过的条目不会被空串命中
                is Value.Text -> if (value.v.isNotEmpty()) parts += value.v
                is Value.Tags -> parts += value.v
                is Value.Enum -> {
                    // label 排在前面（用户更可能搜中文显示名）
                    val label = prop.values.firstOrNull { it.value == value.v }?.label
                    if (!label.isNullOrEmpty()) parts += label
                    // literal 也保留 —— 兼容「知道内部值、直接搜英文」的用法
                    if (value.v.isNotEmpty()) parts += value.v
                }
                else -> Unit
            }
        }
    }

    // ⚠️ **类型名也在索引范围内**（SPEC-core-model.md §11.1.2）——
    //    此前漏了 → 搜「待办」搜不到任何东西。
    def?.label?.let { parts += it }

    val text = parts.joinToString(" ").trim()

    // 1) 纯文本检索表。
    //    ⚠️ 原先降级路径直接 `LIKE properties.value`，而 value 存的是 JSON 编码
    //    （`{"t":"Text","v":"..."}`）→ 搜 "Text" 会命中所有文本属性、搜 "v" 命中全部条目。
    //    改存解码后的纯文本 → 命中范围与 FTS 路径完全一致，且无结构噪声。
    writable.delete(ZNoteDb.TABLE_SEARCH, "block_id = ?", arrayOf(blockId))
    if (text.isNotEmpty()) {
        writable.insert(
            ZNoteDb.TABLE_SEARCH, null,
            ContentValues().apply {
                put("block_id", blockId)
                put("text", text)
            },
        )
    }

    // 2) FTS 表 —— trigram 不可用时（Android 12/13）没有该表可写。
    if (!db.trigramAvailable) return
    writable.delete(ZNoteDb.TABLE_FTS, "block_id = ?", arrayOf(blockId))
    if (text.isNotEmpty()) {
        writable.insert(
            ZNoteDb.TABLE_FTS, null,
            ContentValues().apply {
                put("body", text)
                put("block_id", blockId)
            },
        )
    }
}

/**
 * 确保检索索引与现有数据一致。
 *
 * 老库（加 `block_search` 之前建的）没有索引行 → 检索会搜不到东西。
 * 这里在**索引条数少于块数**时全量重建；之后每次写入都会同步维护，不会重复触发。
 *
 * ## ⚠️ 全量重建在**后台**执行（2026-11-15 改）
 *
 * 原本整个重建（扫全表 + 逐块 reindex）在**主线程**跑。而这条调用在
 * `ZNoteApp.onCreate` 里 —— 也就是**冷启动首帧的关键路径**上。
 *
 * 数据量小的时候没问题（几百块 = 毫秒级）；但按 `PRODUCT-plan.md` §1.2 的
 * 个人量级估算（1 万块 / 10 万属性），一次全量重建是**上万次 SQL**，
 * 足以顶破 `CLAUDE.md` §3.4 的「冷启动首帧 < 800ms」硬指标。
 *
 * 所以拆成两步：
 * - **主线程**：只跑两条 `COUNT(*)` 判断是否需要重建（走索引，微秒级）。
 * - **后台**：真正的全量重建（IO 线程，不阻塞首帧）。
 *
 * ## 为什么重建期间检索结果可能暂时不全
 *
 * 重建期间索引是**逐块补齐**的 → 此刻搜索可能只命中一部分块。
 * 这是**可接受的**：重建只在「老库首次升级」时发生一次（之后每次写入都增量维护），
 * 且此时用户刚打开 App、还没开始搜索。**重建完成后索引即完整。**
 *
 * ⚠️ **不要改成「重建完再放开搜索」** —— 那需要引入就绪状态机 + 等待队列，
 *    复杂度远大于收益（个人自用工具，索引重建窗口是毫秒级到秒级）。
 */
internal fun NoteStore.ensureSearchIndex() {
    val blocks = writable.rawQuery(
        "SELECT COUNT(*) FROM ${ZNoteDb.TABLE_BLOCKS} WHERE deleted = 0 AND type_id != ?",
        arrayOf(NoteStore.TYPE_DEF_TYPE_ID),
    ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
    if (blocks == 0) return

    val indexed = writable.rawQuery(
        "SELECT COUNT(*) FROM ${ZNoteDb.TABLE_SEARCH}", null,
    ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

    // ⚠️ **两个条件都要看**（2026-11-15）：
    //   - 行数不足 → 老库从没建过索引
    //   - **版本不符 → 索引规则变了**（例如把枚举 label 加进索引）
    //
    //   ⚠️ 只看行数会漏第二种：规则变了但行数没变 → **老库永远不重建**
    //      → 新规则对老用户不生效（这正是本次修「搜不到进行中」时必须过的坎）。
    val versionOk = readSearchIndexVersion() == ZNoteDb.SEARCH_INDEX_VERSION
    // ⚠️ **FTS 一致性**（2026-12-22 · 审计 A1）：trigram 可用时 `block_fts` 的行数必须与
    //    `block_search` 相同（两者由 `reindex` 同时维护）。历史上 `trigramAvailable` 只在
    //    建库时探测 → 老库的 FTS 表可能是空的 / 停在旧规则；只修探测不补这一条 →
    //    升级后 `search` 走 FTS 却命中 0 条（比降级更糟）。不一致 → 清空两表重建。
    val ftsCount = if (db.trigramAvailable) {
        writable.rawQuery("SELECT COUNT(*) FROM ${ZNoteDb.TABLE_FTS}", null)
            .use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
    } else 0
    val ftsOk = !db.trigramAvailable || ftsCount == indexed
    if (indexed >= blocks && versionOk && ftsOk) return

    // ⚠️ **不要在主线程重建** —— 见上方说明。全量重建放 IO 线程。
    scope.launch(Dispatchers.IO) {
        runCatching {
            // ⚠️ **版本变更时必须先清空旧索引** —— 逐块 reindex 只覆盖「还存在的块」，
            //    已删除的块的索引行会残留；且旧规则写入的内容与新规则不一致。
            //    清空后若重建中途失败：索引为空 + 版本仍是旧的 →
            //    **下次启动会再次重建**（`indexed = 0 < blocks` 命中上方判据）→ 自愈。
            if (!versionOk || !ftsOk) {
                writable.delete(ZNoteDb.TABLE_SEARCH, null, null)
                if (db.trigramAvailable) writable.delete(ZNoteDb.TABLE_FTS, null, null)
            }
            writable.rawQuery(
                "SELECT id FROM ${ZNoteDb.TABLE_BLOCKS} WHERE deleted = 0 AND type_id != ?",
                arrayOf(NoteStore.TYPE_DEF_TYPE_ID),
            ).use { c ->
                while (c.moveToNext()) reindex(c.getString(0))
            }
            // ⚠️ **重建成功后才写版本** —— 先写会让失败的重建被误认为已完成。
            writeSearchIndexVersion(ZNoteDb.SEARCH_INDEX_VERSION)
        }.onFailure { e ->
            // ⚠️ **重建失败不许让 App 崩** —— 索引缺失只是「搜不到」，
            //    不该升级成启动失败。下次启动会再试（索引条数仍少于块数）。
            android.util.Log.w("NoteStore", "检索索引重建失败", e)
        }
    }
}

/** 读取索引规则版本（无记录 = 0，即「未知版本」→ 会触发重建）。 */
internal fun NoteStore.readSearchIndexVersion(): Int = writable.rawQuery(
    "SELECT value FROM ${ZNoteDb.TABLE_SEARCH_META} WHERE key = 'index_version'",
    null,
).use { c -> if (c.moveToFirst()) c.getString(0).toIntOrNull() ?: 0 else 0 }

/** 写入索引规则版本（重建成功后调用）。 */
internal fun NoteStore.writeSearchIndexVersion(version: Int) {
    writable.insertWithOnConflict(
        ZNoteDb.TABLE_SEARCH_META,
        null,
        ContentValues().apply {
            put("key", "index_version")
            put("value", version.toString())
        },
        android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE,
    )
}

