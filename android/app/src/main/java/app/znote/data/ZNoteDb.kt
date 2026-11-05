package app.znote.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteOpenHelper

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
class ZNoteDb(context: Context) : SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {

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
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(CREATE_BLOCKS)
        db.execSQL(CREATE_PROPERTIES)
        db.execSQL(CREATE_STATS)
        db.execSQL(CREATE_SEARCH)
        // ⚠️ FTS 放最后建，且失败不外抛 —— 见 [trigramAvailable] 的说明。
        trigramAvailable = try {
            db.execSQL(CREATE_FTS)
            true
        } catch (e: SQLiteException) {
            false
        }
    }

    override fun onOpen(db: SQLiteDatabase) {
        super.onOpen(db)
        // ⚠️ **不改已有表的结构** —— 加表用 `IF NOT EXISTS` 在每次打开时确保存在。
        //    这样既让老库自动补上索引辅助表，又**不需要 bump DB_VERSION**、
        //    不触发 onUpgrade（更不会碰用户数据）。
        //    代价：每开一次库多一条 DDL —— 个人量级可忽略。
        db.execSQL(CREATE_SEARCH)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // ⚠️ **绝不 DROP 表**。
        //    旧实现在这里 DROP 掉全部表 = **静默删库**（用户数据无声蒸发），
        //    且与 D14「墓碑永不清理」的精神相悖 —— 那是分布式正确性的底线。
        //
        //    阶段 A 的 schema 一直是 `DB_VERSION = 1`，本方法**不会触发**。
        //    将来任何需要改 schema 的版本，**必须先在这里实现增量迁移**
        //    （`migrate(from, to)`，见 `docs/SPEC-core-model.md` §5）。
        //    在迁移实现之前，正确行为是**显式失败**（缺列时报错），
        //    而不是静默地把用户的数据删掉。
        android.util.Log.w(
            "ZNoteDb",
            "onUpgrade $oldVersion -> $newVersion：阶段 A 未实现迁移，保留旧表不动。" +
                "若新版本需要新列，必须先实现 migrate(from, to)。",
        )
    }

    companion object {
        const val DB_NAME = "znote.db"
        const val DB_VERSION = 1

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
              PRIMARY KEY (block_id, key)
            )
        """.trimIndent()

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
