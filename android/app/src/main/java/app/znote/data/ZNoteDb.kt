package app.znote.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteOpenHelper
import android.util.Log

/**
 * 本地库 —— 阶段 A 用**手写 SQLite** 而非 Room。
 *
 * ## 为什么不用 Room
 *
 * 1. **FTS5 的 tokenizer 必须手写 DDL**：Room 的 `@Fts5` 实体生成固定 DDL，
 *    **无法指定 `tokenize='trigram'`** —— 而 trigram 是中文子串检索的必需品
 *    （`unicode61` 按空白切词，中文整句会变成一个 token，检索等于失效）。
 *    见 `docs/SPEC-core-model.md` §11.1.2。
 * 2. **移除 KSP 构建依赖**：阶段 A 的构建链每一环都要最小化不确定项。
 * 3. **EAV + 动态属性的场景下，Room 的编译期 SQL 校验收益有限**，
 *    而"阶段 B/C 会换成经 `core-sync` 的访问"这一点让数据层的长期价值有限。
 *
 * ⚠️ 阶段 A 不接 Rust core（`PRODUCT-plan.md` §6.4），因此本层**直接访问 SQLite**。
 * 这**临时违反**了 `CLAUDE.md` §2.3「android/ 禁止直接操作 SQLite」——
 * 该约束是**阶段 C 之后**的架构要求，阶段 A 的取舍已记录在 `PRODUCT-plan.md` §6.4。
 */
class ZNoteDb(
    context: Context,
    /**
     * 库名 —— 默认 [DB_NAME]。
     *
     * ⚠️ instrumented 测试注入**独立临时库名**：测试跑在真实设备/模拟器的 App 进程里，
     *    用默认名会碰到真实数据目录里的 `znote.db`。
     */
    dbName: String = DB_NAME,
) : SQLiteOpenHelper(context, dbName, null, DB_VERSION) {

    /**
     * **trigram 全文索引是否可用**。
     *
     * ⚠️ 真实门槛不是「Android 12 起」，而是 **Android 14 起**：
     * trigram tokenizer 由 SQLite **3.34.0** 引入，而 AOSP 的系统 SQLite 版本是：
     *
     * | Android | API | AOSP SQLite | trigram |
     * |---|---|---|---|
     * | 12 | 31 | **3.32a** | ❌ 无 |
     * | 13 | 32 | **3.32a** | ❌ 无 |
     * | 14 | 33 | 3.39.2 | ✅ 有 |
     *
     * 来源：`external/sqlite` 的 `README.version`（android12/13-release 分支均为 3.32a）。
     *
     * 因此**不能**在 `onCreate` 里无条件建 trigram 虚表 —— 在 Android 12/13 上会抛
     * `SQLiteException: fts5: no such tokenizer: trigram`，而 `onCreate` 位于
     * `SQLiteOpenHelper` 的建库事务内，异常逃出去会导致**整库回滚 + 进程崩溃**。
     *
     * 不可用时降级为普通 `LIKE` 包含匹配（`NoteStore.search`）——
     * 检索能力保留，只是没有 FTS 索引加速。对个人自用工具的数据量完全够用。
     *
     * ⚠️ **每次打开数据库都重新探测**（`onOpen` → [ensureTrigram]）——
     *    `onCreate` 只在建库那一次跑；只在那里赋值会让第二次启动起恒为 false（2026-12-22 修）。
     */
    var trigramAvailable: Boolean = false
        private set

    /**
     * 系统 **SQLite 引擎版本** —— 诊断用（崩溃页会展示）。取不到时为 null。
     *
     * ⚠️ **不要在 `onCreate` 期间访问**：本属性会触发 `writableDatabase` → 建库。
     * 仅供诊断页（错误页 / 崩溃页）使用。
     */
    val sqliteVersion: String? get() = sqliteEngineVersion(writableDatabase)

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        // 外键约束（阶段 A 未用到关系，但开着更安全）
        db.setForeignKeyConstraintsEnabled(true)

        // ⚠️ **WAL 模式** —— 读写不互相阻塞。
        //
        // ## 为什么必须开
        //
        // 默认的 `journal_mode = DELETE`（回滚日志）下，**写事务持有全库写锁**
        // 直到提交；而 Z-Note 的写入是**高频小事务**（每次捕获、每次改一个属性），
        // 读是**列表全量扫描**（`queryBlocks` 是 N+1，见 `NoteStore`）。
        // 两者撞上时：写等读、读等写 → 捕获操作会被列表刷新卡住。
        //
        // WAL 下读写并发：读者不阻塞写者，写者不阻塞读者（同一时刻只有一个写者，
        // 但那个写者不会被读者挡住）。
        //
        // ## 为什么写在 onConfigure 而不是 onOpen
        //
        // `onConfigure` 在**任何事务开始之前**被调用 —— 此时 SQLite 才允许切换
        // `journal_mode`（切换本身需要一次隐式事务，在 onOpen 里做会报
        // "cannot change into wal mode from within a transaction"）。
        //
        // ⚠️ **journal_mode 是持久化属性** —— 切一次就写进库文件头，之后每次打开
        //    依然是 WAL，不需要重复设置（这里重复执行是无害的幂等操作）。
        //
        // ⚠️ **不手工 begin/commit 事务** —— 交给 SQLiteOpenHelper 与 SQLite 自己管；
        //    手工管理反而容易漏 commit → 写丢失。
        //
        // ⚠️ **必须用 `rawQuery`，不能用 `execSQL`** ——
        //    `PRAGMA journal_mode=WAL` **有返回值**（返回切换后的模式名，一行一列），
        //    而 `SQLiteDatabase.execSQL` 只接受无返回值的语句，会抛：
        //    `SQLiteException: Queries can be performed using SQLiteDatabase query
        //     or rawQuery methods only.`
        //
        //    🔴 **这个缺陷是真机验证抓到的（2026-11-15）** —— 编译、单元测试、
        //    以及复刻 SQL 的 Python 脚本**全都测不出来**：该检查在 Android 的
        //    Java 层（`execSQL` 的语句分类），不在 SQLite 引擎里。装上新版后
        //    App 直接停在「无法打开本地数据库」崩溃页。
        db.rawQuery("PRAGMA journal_mode=WAL", null).use { cursor ->
            if (cursor.moveToFirst()) {
                val mode = cursor.getString(0)
                if (!mode.equals("wal", ignoreCase = true)) {
                    // 不影响正确性（只是并发性能），但必须留痕 —— 静默失败比崩溃难查。
                    Log.w(TAG, "WAL 未生效：journal_mode=$mode")
                }
            }
        }
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(CREATE_BLOCKS)
        db.execSQL(CREATE_PROPERTIES)
        db.execSQL(CREATE_STATS)
        db.execSQL(CREATE_SEARCH)
        createIndexes(db)
        // ⚠️ FTS 放最后建，且失败不外抛 —— 见 [trigramAvailable] 的说明。
        trigramAvailable = ensureTrigram(db)
    }

    override fun onOpen(db: SQLiteDatabase) {
        super.onOpen(db)
        // ⚠️ **不改已有表的结构** —— 加表用 `IF NOT EXISTS` 在每次打开时确保存在。
        //    这样既让老库自动补上索引辅助表，又**不需要 bump DB_VERSION**、
        //    不触发 onUpgrade（更不会碰用户数据）。
        //    代价：每开一次库多一条 DDL —— 个人量级可忽略。
        db.execSQL(CREATE_SEARCH)
        // ⚠️ 索引版本表同理由：**只加新表、不改已有表结构** → 走 onOpen 而非 onUpgrade。
        db.execSQL(CREATE_SEARCH_META)
        // ⚠️ **[trigramAvailable] 必须每次打开都重新探测** —— `onCreate` 只在**建库那一次**
        //    被 `SQLiteOpenHelper` 调用（库文件已存在就只走 onOpen）→ 原来只在 onCreate 赋值，
        //    第二次启动起恒为 false → 走了 LIKE 降级、`reindex` 不再写 FTS、`ensureSearchIndex`
        //    也不再清 FTS（2026-12-22 审计 D1）。
        trigramAvailable = ensureTrigram(db)
    }

    /**
     * 探测本库的 trigram 全文索引是否可用 —— **每次打开数据库都调**（onCreate / onOpen）。
     *
     * 判据：`block_fts` 这个虚表在不在。在 → 本机支持 trigram（它建得出来）；
     * 不在 → 试着建一次（`IF NOT EXISTS`，失败即 `SQLiteException` → 不可用，降级 LIKE）。
     *
     * ⚠️ 不能只看「`CREATE` 是否成功」而不查 `sqlite_master` —— `CREATE ...
     *    IF NOT EXISTS` 在表已存在时也算成功，但那种情况下我们也必须返回 true。
     * ⚠️ 失败**不外抛** —— `onCreate` 在建库事务里，异常逃出去会导致整库回滚 + 进程崩溃。
     */
    private fun ensureTrigram(db: SQLiteDatabase): Boolean {
        val exists = try {
            db.rawQuery(
                "SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = ?",
                arrayOf(TABLE_FTS),
            ).use { c -> c.moveToFirst() }
        } catch (e: SQLiteException) {
            false
        }
        if (exists) return true
        return try {
            db.execSQL(CREATE_FTS)
            true
        } catch (e: SQLiteException) {
            false
        }
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // ⚠️ **绝不 DROP 表**。
        //    旧实现在这里 DROP 掉全部表 = **静默删库**（用户数据无声蒸发），
        //    且与 D14「墓碑永不清理」的精神相悖 —— 那是分布式正确性的底线。
        //
        //    v1 → v2：`properties` 表补 5 个**属性级墓碑**列 + 补索引（见 [migrateToV2]）。
        //    `SQLiteOpenHelper` 会把 `onUpgrade` 包在事务里 → 失败自动回滚。
        android.util.Log.w("ZNoteDb", "onUpgrade $oldVersion -> $newVersion")
        if (oldVersion < 2 && newVersion >= 2) {
            migrateToV2(db)
        }
        // ⚠️ 将来任何需要改 schema 的版本，**必须在这里实现增量迁移**
        //    （`migrate(from, to)`，见 `docs/SPEC-core-model.md` §5）。
        //    正确行为是**增量迁移**（`ALTER TABLE ADD COLUMN`），
        //    而不是静默地把用户的数据删掉。
    }

    /**
     * v1 → v2：`properties` 表补 5 个**属性级墓碑**列 + 补索引。
     *
     * ## 为什么加在 `properties` 而不是新建表
     *
     * `SPEC-core-model.md` §3.6.2 规定 `Property` 带 `deleted` / `deleted_at` /
     * `deleted_lamport` / `deleted_device` / `deleted_instance`；
     * `blocks` 表**v1 已经有了**这 5 列（只是 `NoteStore` 从没用过）→ 属性表补齐即可，
     * 两边形状一致。
     *
     * ## 为什么用 `ALTER TABLE ADD COLUMN` 而不是重建表
     *
     * 重建表需要 `INSERT INTO new SELECT … FROM old` + `DROP old` + `RENAME`，
     * 中间任何一步失败都会丢数据；`ADD COLUMN` 是**原地、可回滚**的。
     *
     * ⚠️ SQLite 的 `ADD COLUMN` **不支持 `IF NOT EXISTS`** → 用 `PRAGMA table_info` 探测。
     */
    private fun migrateToV2(db: SQLiteDatabase) {
        for ((name, ddl) in PROPERTY_TOMBSTONE_COLUMNS) {
            if (!hasColumn(db, TABLE_PROPERTIES, name)) {
                db.execSQL("ALTER TABLE $TABLE_PROPERTIES ADD COLUMN $ddl")
            }
        }
        createIndexes(db)
    }

    /** 回收站查询的索引 —— `onCreate` 与 `migrateToV2` 共用。 */
    private fun createIndexes(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_blocks_deleted ON $TABLE_BLOCKS(deleted, deleted_at)",
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_properties_deleted ON $TABLE_PROPERTIES(deleted, deleted_at)",
        )
    }

    /** 列是否存在 —— `ALTER TABLE ADD COLUMN` 没有 `IF NOT EXISTS`，只能探测。 */
    private fun hasColumn(db: SQLiteDatabase, table: String, column: String): Boolean =
        db.rawQuery("PRAGMA table_info($table)", null).use { c ->
            val nameIdx = c.getColumnIndexOrThrow("name")
            var found = false
            while (c.moveToNext()) {
                if (c.getString(nameIdx) == column) {
                    found = true
                    break
                }
            }
            found
        }

    companion object {
        /** 日志 tag —— 诊断「WAL 未生效」这类静默降级用。 */
        private const val TAG = "ZNoteDb"

        const val DB_NAME = "znote.db"

        /**
         * schema 版本。
         *
         * - **v1** —— 阶段 A 的基线（`blocks` / `properties` / `block_fts` / `block_search` / `usage_stats`）。
         * - **v2** —— `properties` 表补 5 个**属性级墓碑**列 + 回收站索引。
         */
        const val DB_VERSION = 2

        const val TABLE_BLOCKS = "blocks"
        const val TABLE_PROPERTIES = "properties"
        const val TABLE_FTS = "block_fts"
        const val TABLE_STATS = "usage_stats"

        /**
         * 检索辅助表 —— **块的纯文本检索内容**（不含 JSON 结构）。
         *
         * ## 为什么需要它
         *
         * `properties.value` 存的是 **JSON 编码**（`{"t":"Text","v":"..."}`）。
         * 直接对它做 `LIKE '%q%'` 会**命中 JSON 的结构字段** ——
         * 搜 "Text" 会命中所有文本属性，搜 "v" 会命中全部条目。
         * 这在 trigram 可用（Android 14+）时不暴露，因为 FTS 路径索引的是**值本身**；
         * 但降级路径（Android 12/13）会真实误命中。
         *
         * 这张表存**解码后的纯文本**（正文 + 标签元素 + 类型名），
         * 降级路径直接扫它 → 命中范围与 FTS 路径**完全一致**，且无 JSON 噪声。
         *
         * 索引范围见 `docs/SPEC-core-model.md` §11.1.2。
         */
        const val TABLE_SEARCH = "block_search"

        /** 检索索引的版本元信息表 —— 见 [CREATE_SEARCH_META]。 */
        const val TABLE_SEARCH_META = "search_meta"

        /**
         * 内容块 —— 与 core-model 的 `Block` 逐字段对应。
         * `deleted*` 系列是**块级墓碑**（D14：墓碑永不清理）。
         */
        private val CREATE_BLOCKS = """
            CREATE TABLE IF NOT EXISTS $TABLE_BLOCKS (
              id                TEXT PRIMARY KEY NOT NULL,
              type_id           TEXT NOT NULL,
              created_at        INTEGER NOT NULL,
              updated_at        INTEGER NOT NULL,
              deleted           INTEGER NOT NULL DEFAULT 0,
              deleted_at        INTEGER NOT NULL DEFAULT 0,
              deleted_lamport   INTEGER NOT NULL DEFAULT 0,
              deleted_device    TEXT NOT NULL DEFAULT '',
              deleted_instance  TEXT NOT NULL DEFAULT ''
            )
        """.trimIndent()

        /**
         * 属性 —— 与 core-model 的 `Property` 逐字段对应。
         * `value` 存 `Value` 的 JSON 编码（`{"t":..,"v":..}`，见 `model/Values.kt`）。
         *
         * 主键 `(block_id, key)`：EAV 下一个块的一个属性只有一行当前值。
         *
         * ⚠️ `deleted*` 系列是**属性级墓碑**（`SPEC-core-model.md` §3.6.2）——
         *    该属性已删除，但**块本身还在**。属性级墓碑与「同属性的写入」是
         *    **同一层级** → 走 LWW → **再写一次即复活**（Undo 路径，§3.6.5）。
         *    与块级规则**不同**（层级不同，删除的粒度决定谁能撤销它）。
         */
        private val CREATE_PROPERTIES = """
            CREATE TABLE IF NOT EXISTS $TABLE_PROPERTIES (
              block_id    TEXT NOT NULL,
              key         TEXT NOT NULL,
              value       TEXT NOT NULL,
              lamport     INTEGER NOT NULL,
              device_id   TEXT NOT NULL,
              instance    TEXT NOT NULL,
              ts          INTEGER NOT NULL,
              deleted           INTEGER NOT NULL DEFAULT 0,
              deleted_at        INTEGER NOT NULL DEFAULT 0,
              deleted_lamport   INTEGER NOT NULL DEFAULT 0,
              deleted_device    TEXT NOT NULL DEFAULT '',
              deleted_instance  TEXT NOT NULL DEFAULT '',
              PRIMARY KEY (block_id, key)
            )
        """.trimIndent()

        /**
         * 属性级墓碑列 —— 与 `blocks` 表的 5 列**逐字同构**
         * （`SPEC-core-model.md` §3.6.2）。
         *
         * ⚠️ SQLite 的 `ADD COLUMN` 要求新列有**常量默认值**或可空 → 全部给常量默认值。
         */
        private val PROPERTY_TOMBSTONE_COLUMNS = listOf(
            "deleted" to "deleted INTEGER NOT NULL DEFAULT 0",
            "deleted_at" to "deleted_at INTEGER NOT NULL DEFAULT 0",
            "deleted_lamport" to "deleted_lamport INTEGER NOT NULL DEFAULT 0",
            "deleted_device" to "deleted_device TEXT NOT NULL DEFAULT ''",
            "deleted_instance" to "deleted_instance TEXT NOT NULL DEFAULT ''",
        )

        /**
         * 全文索引 —— FTS5 + **trigram** 分词器。
         *
         * ⚠️ `tokenize='trigram'` 需要 SQLite **≥ 3.34.0**（trigram tokenizer 的引入版本），
         * 对应 **Android 14 / API 33** 起 —— **不是 Android 12**（那是 3.32a，没有 trigram）。
         * 建表失败时不外抛，降级为 `LIKE` 检索，见 [trigramAvailable]。
         *
         * 索引范围由类型定义决定（`ui_hint ∈ {Title, Body}` 或 `value_type = Tags`），
         * 枚举 / 数值 / 日期不进索引 —— 它们由**视图 filter** 表达（SPEC-core-model.md §11.2）。
         */
        private val CREATE_FTS = """
            CREATE VIRTUAL TABLE IF NOT EXISTS $TABLE_FTS USING fts5(
              body,
              block_id UNINDEXED,
              tokenize='trigram'
            )
        """.trimIndent()

        /**
         * 检索辅助表 —— 见 [TABLE_SEARCH] 的说明。
         * 与 FTS 表一样由应用层维护，不参与同步。
         */
        private val CREATE_SEARCH = """
            CREATE TABLE IF NOT EXISTS $TABLE_SEARCH (
              block_id  TEXT PRIMARY KEY NOT NULL,
              text      TEXT NOT NULL
            )
        """.trimIndent()

        /**
         * 检索索引的元信息 —— **只有一行**（`key='index_version'`）。
         *
         * ## 为什么需要它
         *
         * 索引内容会随**规则变更**而变（例如 2026-11-15 起把枚举的中文 label
         * 也放进索引 —— 用户界面上显示「进行中」，存的是 `open`，不索引 label
         * 就搜不到界面上看到的词）。
         *
         * 而 `ensureSearchIndex` 原来的判据是「索引行数 < 块数才重建」——
         * **规则变了但行数没变** → 老库永远不会重建 → 新规则对老用户不生效。
         *
         * 所以用**版本号**判定：版本不匹配 → 强制全量重建。
         *
         * ## 为什么不 bump `DB_VERSION`
         *
         * 加这张表**不改任何已有表的结构** → 用 `CREATE TABLE IF NOT EXISTS`
         * 在 `onOpen` 里确保存在即可（与 [TABLE_SEARCH] 同一个模式），
         * 不必触发 `onUpgrade`（那会多一次全库 schema 迁移的机会，没必要）。
         */
        private val CREATE_SEARCH_META = """
            CREATE TABLE IF NOT EXISTS $TABLE_SEARCH_META (
              key    TEXT PRIMARY KEY NOT NULL,
              value  TEXT NOT NULL
            )
        """.trimIndent()

        /**
         * **当前索引规则版本** —— 改变索引内容的规则时**必须 +1**。
         *
         * | 版本 | 变更 |
         * |---|---|
         * | 1 | 初版：`ui_hint ∈ {Title, Body}` 或 `value_type = Tags` |
         * | 2 | 枚举的**中文 label** 也进索引（2026-11-15） |
         */
        const val SEARCH_INDEX_VERSION = 2

        /**
         * 本地统计 —— **只记计数与元数据，绝不记正文**（PRODUCT-plan.md §3.4）。
         * 该表不参与同步。
         */
        private val CREATE_STATS = """
            CREATE TABLE IF NOT EXISTS $TABLE_STATS (
              id       INTEGER PRIMARY KEY AUTOINCREMENT,
              day      TEXT NOT NULL,
              ts       INTEGER NOT NULL,
              type_id  TEXT NOT NULL,
              source   TEXT NOT NULL,
              action   TEXT NOT NULL
            )
        """.trimIndent()
    }
}

/**
 * 取本机 **SQLite 引擎版本**（如 `3.39.2`）—— 仅用于诊断展示。
 *
 * ⚠️ **Android 没有 `SQLiteDatabase.sqliteVersion()` 这个 API** ——
 * 引擎版本只能通过 SQLite 内置函数 `sqlite_version()` 查询。
 *
 * 取不到时返回 null（调用方负责兜底文案）；**不抛异常** ——
 * 诊断信息的获取失败本身不该再制造一次崩溃。
 */
fun sqliteEngineVersion(db: SQLiteDatabase?): String? = try {
    db?.rawQuery("SELECT sqlite_version()", null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    }
} catch (e: Exception) {
    null
}
