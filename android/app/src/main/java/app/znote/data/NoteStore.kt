package app.znote.data

import android.content.ContentValues
import android.database.Cursor
import app.znote.model.Dir
import app.znote.model.PropDef
import app.znote.model.SortSpec
import app.znote.model.TypeDef
import app.znote.model.TypeDefCodec
import app.znote.model.Value
import app.znote.model.ValueCodec
import app.znote.model.ValueType

/** 条目的摘要 —— 列表视图用。 */
data class BlockSummary(
    val id: String,
    val typeId: String,
    /**
     * 文本内容。
     *
     * ⚠️ 阶段 A 只有一个文本属性 `body`（`ui_hint = Title`），**没有独立的标题字段** ——
     *    字段名用 `body` 而不是 `title` 是为了避免这个误导（`title` 读起来像"标题"，
     *    实际存的是用户写的那段内容）。
     */
    val body: String,
    val status: String?,
    val updatedAt: Long,
)

/** 条目的详情。 */
data class BlockDetail(
    val id: String,
    val typeId: String,
    /** 同 [BlockSummary.body] —— 阶段 A 无独立标题字段。 */
    val body: String,
    val status: String?,
    val tags: List<String>,
    val due: String?,
    val createdAt: Long,
    val updatedAt: Long,
)

/**
 * 捕获结果。
 *
 * ⚠️ **超长必须显式拒绝，不能静默截断**（`SPEC-editor.md` §5.2 / E14）：
 * 截断会丢内容且用户无感知 —— 那比报错更糟。
 */
sealed interface CaptureResult {
    /** 落盘成功，携带块 ID。 */
    data class Saved(val blockId: String) : CaptureResult

    /**
     * 正文超过该类型的 `max_len`。
     *
     * @param chars 实际字符数（给人看的）
     * @param limitBytes 字节上限（`max_len` 的语义是**字节**，见 `SPEC-core-model.md` §1.2.1）
     */
    data class TooLong(val chars: Int, val limitBytes: Int) : CaptureResult
}

/**
 * 数据访问 —— 阶段 A 的单一入口。
 *
 * 数据形状与 `core-model` 一致；**不实现 core 的业务规则**（合并、仲裁、类型编解码的真值在 Rust 侧）。
 * 阶段 A 是单设备原型，因此 `lamport` 用单调递增的墙钟毫秒（单设备下无并发，形状正确即可）。
 * 阶段 C 换成 `core-sync` 后，`lamport` 由 Rust 的 `LamportClock` 接管。
 */
class NoteStore(private val db: ZNoteDb) {

    private val writable = db.writableDatabase

    // ------------------------------------------------------------ 类型注册表

    private val types = mutableMapOf<String, TypeDef>()

    /** 载入全部类型定义（`type:*` 块）。 */
    fun loadTypes() {
        types.clear()
        writable.rawQuery(
            "SELECT id FROM $TABLE_BLOCKS WHERE id LIKE 'type:%' AND deleted = 0",
            null,
        ).use { c ->
            while (c.moveToNext()) {
                val blockId = c.getString(0)
                val typeId = blockId.removePrefix("type:")
                val entries = readTypeEntries(blockId)
                if (entries != null) {
                    runCatching { TypeDefCodec.decode(typeId, entries) }
                        .onSuccess { types[it.typeId] = it }
                }
            }
        }
    }

    fun type(typeId: String): TypeDef? = types[typeId]

    /** 写入默认类型 `type:todo`（若不存在）。 */
    fun ensureDefaultType() {
        if (types.containsKey(DEFAULT_TYPE_ID)) return
        val blockId = "type:$DEFAULT_TYPE_ID"
        val now = System.currentTimeMillis()
        writable.insertWithOnConflict(
            ZNoteDb.TABLE_BLOCKS, null,
            ContentValues().apply {
                put("id", blockId)
                put("type_id", TYPE_DEF_TYPE_ID)
                put("created_at", now)
                put("updated_at", now)
            },
            android.database.sqlite.SQLiteDatabase.CONFLICT_IGNORE,
        )
        val entries = TypeDefCodec.encode(defaultTypeDef())
        for ((key, value) in entries) {
            putProperty(blockId, key, value, now)
        }
        types[DEFAULT_TYPE_ID] = defaultTypeDef()
    }

    /**
     * 默认类型定义 —— `type:todo`。
     *
     * 与 `docs/SPEC-core-model.md` §1.4 的示例同构。
     * **只保留阶段 A 用得到的属性**：正文（Title）、状态（Enum）、标签、截止。
     */
    private fun defaultTypeDef(): TypeDef = TypeDef(
        typeId = DEFAULT_TYPE_ID,
        label = "待办",
        icon = null,
        props = listOf(
            PropDef(
                key = "body", label = "内容", valueType = ValueType.TEXT,
                values = emptyList(), required = true, writer = app.znote.model.Writer.USER,
                uiHint = app.znote.model.UiHint.TITLE, defaultValue = null, maxLen = 8192,
            ),
            PropDef(
                key = "status", label = "状态", valueType = ValueType.ENUM,
                values = listOf(
                    app.znote.model.ValueOption("inbox", "收集箱", null, false, 0),
                    app.znote.model.ValueOption("open", "进行中", null, false, 1),
                    app.znote.model.ValueOption("done", "完成", null, true, 2),
                ),
                required = false, writer = app.znote.model.Writer.USER,
                uiHint = app.znote.model.UiHint.BADGE, defaultValue = null, maxLen = null,
            ),
            PropDef(
                key = "tags", label = "标签", valueType = ValueType.TAGS,
                values = emptyList(), required = false, writer = app.znote.model.Writer.USER,
                uiHint = app.znote.model.UiHint.CHIP, defaultValue = null, maxLen = null,
            ),
            PropDef(
                key = "due", label = "截止", valueType = ValueType.DATE,
                values = emptyList(), required = false, writer = app.znote.model.Writer.USER,
                uiHint = app.znote.model.UiHint.CHIP, defaultValue = null, maxLen = null,
            ),
        ),
        defaults = mapOf("status" to Value.Enum("inbox")),
        sortSpec = SortSpec(primary = app.znote.model.SortKey("body", Dir.ASC), fallback = null),
        schemaVersion = 3,
    )

    private fun readTypeEntries(blockId: String): List<Pair<String, Value>>? {
        val out = mutableListOf<Pair<String, Value>>()
        writable.rawQuery(
            "SELECT key, value FROM $TABLE_PROPERTIES WHERE block_id = ? ORDER BY key",
            arrayOf(blockId),
        ).use { c ->
            while (c.moveToNext()) {
                val value = runCatching { ValueCodec.decode(c.getString(1)) }.getOrNull()
                    ?: return null
                out += c.getString(0) to value
            }
        }
        return out
    }

    // ---------------------------------------------------------------- 写入

    /** 捕获一条内容。返回 [CaptureResult]。 */
    fun capture(text: String, source: String, typeId: String = DEFAULT_TYPE_ID): CaptureResult {
        val now = System.currentTimeMillis()
        val def = types[typeId]

        // ⚠️ **超长拒绝保存，不截断**（`SPEC-editor.md` §5.2 / E14）。
        //    `max_len` 的语义是**字节上限**（`SPEC-core-model.md` §1.2.1）——
        //    中文 1 字符 = 3 字节（UTF-8），按字符数判会低估三倍。
        val limit = def?.prop("body")?.maxLen
        if (limit != null) {
            val bytes = text.toByteArray(Charsets.UTF_8).size
            if (bytes > limit) return CaptureResult.TooLong(text.length, limit)
        }

        val blockId = newBlockId(now)

        writable.insertWithOnConflict(
            ZNoteDb.TABLE_BLOCKS, null,
            ContentValues().apply {
                put("id", blockId)
                put("type_id", typeId)
                put("created_at", now)
                put("updated_at", now)
            },
            android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE,
        )

        // 正文
        putProperty(blockId, "body", Value.Text(text), now)
        // 默认值（阶段 A 只有 status）
        def?.defaults?.forEach { (k, v) -> putProperty(blockId, k, v, now) }

        reindex(blockId)
        recordStat(typeId, source, "capture", now)
        return CaptureResult.Saved(blockId)
    }

    /** 更新一个属性值。 */
    fun putValue(blockId: String, key: String, value: Value) {
        val now = System.currentTimeMillis()
        putProperty(blockId, key, value, now)
        writable.update(
            ZNoteDb.TABLE_BLOCKS,
            ContentValues().apply { put("updated_at", now) },
            "id = ?",
            arrayOf(blockId),
        )
        reindex(blockId)
    }

    private fun putProperty(blockId: String, key: String, value: Value, ts: Long) {
        val values = ContentValues().apply {
            put("value", ValueCodec.encode(value))
            put("lamport", ts)
            put("device_id", LOCAL_DEVICE_ID)
            put("instance", LOCAL_INSTANCE)
            put("ts", ts)
        }
        // ⚠️ **不能用 CONFLICT_REPLACE** —— SQLite 的 REPLACE 语义是「删旧行 + 插新行」，
        //    会把未来的**属性级墓碑**（`SPEC-core-model.md` §3.6 / D27）连同整行抹掉
        //    → 已删除的属性会复活，违反「删除绝对生效」（INV-6）。
        //    改为「先 UPDATE，命中 0 行才 INSERT」→ 将来加 `deleted` 字段时墓碑能被保留。
        val updated = writable.update(
            ZNoteDb.TABLE_PROPERTIES, values,
            "block_id = ? AND key = ?", arrayOf(blockId, key),
        )
        if (updated == 0) {
            writable.insertWithOnConflict(
                ZNoteDb.TABLE_PROPERTIES, null,
                ContentValues(values).apply {
                    put("block_id", blockId)
                    put("key", key)
                },
                android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE,
            )
        }
    }

    // ---------------------------------------------------------------- 读取

    fun listRecent(limit: Int = 50): List<BlockSummary> = queryBlocks(
        "SELECT b.id FROM $TABLE_BLOCKS b WHERE b.deleted = 0 ORDER BY b.updated_at DESC LIMIT ?",
        arrayOf(limit.toString()),
    )

    fun listByStatus(status: String, limit: Int = 50): List<BlockSummary> = queryBlocks(
        // ⚠️ **不依赖 JSON1**。
        //    JSON1 在 SQLite 3.38.0 之前是**编译期可选扩展**，AOSP 是否编译取决于分支 ——
        //    **不能靠推算**（V2.4 的教训）。一旦不可用，`json_extract` 会抛
        //    `SQLiteException: no such function: json_extract` → **「收集箱」视图直接崩溃**。
        //    改用对 JSON 编码的**精确 LIKE 匹配**：`{"t":"Enum","v":"inbox"}` 命中 '%"v":"inbox"%'。
        //    枚举字面量受 `[A-Za-z0-9_-]+` 约束（`SPEC-core-model.md` §1.2.1）→ 不含引号/通配符 → 匹配精确。
        """
        SELECT b.id FROM $TABLE_BLOCKS b
        JOIN $TABLE_PROPERTIES p ON p.block_id = b.id AND p.key = 'status'
        WHERE b.deleted = 0 AND p.value LIKE ?
        ORDER BY b.updated_at DESC LIMIT ?
        """.trimIndent(),
        arrayOf("%\"v\":\"$status\"%", limit.toString()),
    )

    fun listByType(typeId: String, limit: Int = 100): List<BlockSummary> = queryBlocks(
        "SELECT id FROM $TABLE_BLOCKS WHERE type_id = ? AND deleted = 0 ORDER BY updated_at DESC LIMIT ?",
        arrayOf(typeId, limit.toString()),
    )

    fun detail(blockId: String): BlockDetail? {
        writable.rawQuery(
            "SELECT id, type_id, created_at, updated_at FROM $TABLE_BLOCKS WHERE id = ? AND deleted = 0",
            arrayOf(blockId),
        ).use { c ->
            if (!c.moveToFirst()) return null
            val id = c.getString(0)
            val typeId = c.getString(1)
            val createdAt = c.getLong(2)
            val updatedAt = c.getLong(3)
            return BlockDetail(
                id = id,
                typeId = typeId,
                body = propertyText(blockId, "body").orEmpty(),
                status = propertyText(blockId, "status"),
                tags = propertyTags(blockId, "tags"),
                due = propertyText(blockId, "due"),
                createdAt = createdAt,
                updatedAt = updatedAt,
            )
        }
    }

    fun count(): Int = writable.rawQuery(
        "SELECT COUNT(*) FROM $TABLE_BLOCKS WHERE deleted = 0 AND type_id != ?",
        arrayOf(TYPE_DEF_TYPE_ID),
    ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

    // ---------------------------------------------------------------- 检索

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
     */
    fun search(query: String, limit: Int = 50): List<BlockSummary> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        return if (db.trigramAvailable && q.length >= 3) {
            val match = "\"" + q.replace("\"", "\"\"") + "\""
            queryBlocks(
                "SELECT block_id FROM $TABLE_FTS WHERE $TABLE_FTS MATCH ? ORDER BY rank LIMIT ?",
                arrayOf(match, limit.toString()),
            )
        } else {
            // ⚠️ 扫 `block_search`（**解码后的纯文本**）而不是 `properties.value`（JSON 编码）。
            //    后者会命中 JSON 的结构字段 —— 搜 "Text" 返回全部文本属性、搜 "v" 返回全部条目。
            //    LIKE 的通配符必须转义，否则用户搜 "%" 会变成全表匹配。
            val pattern = LikePattern.contains(q)
            queryBlocks(
                """
                SELECT block_id FROM $TABLE_SEARCH
                WHERE text LIKE ? ESCAPE '\'
                ORDER BY block_id LIMIT ?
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
    private fun reindex(blockId: String) {
        val typeId = writable.rawQuery(
            "SELECT type_id FROM $TABLE_BLOCKS WHERE id = ?",
            arrayOf(blockId),
        ).use { c -> if (c.moveToFirst()) c.getString(0) else return }

        val def = types[typeId]
        val parts = mutableListOf<String>()

        writable.rawQuery(
            "SELECT key, value FROM $TABLE_PROPERTIES WHERE block_id = ?",
            arrayOf(blockId),
        ).use { c ->
            while (c.moveToNext()) {
                val key = c.getString(0)
                val value = runCatching { ValueCodec.decode(c.getString(1)) }.getOrNull() ?: continue
                val prop = def?.prop(key) ?: continue
                // 索引范围：`ui_hint ∈ {Title, Body}` 或 `value_type = Tags`
                // （SPEC-core-model.md §11.1.2；Enum/Num/Bool/Date/Ref 不进索引）
                val searchable = prop.uiHint.isSearchable || prop.valueType == ValueType.TAGS
                if (!searchable) continue
                when (value) {
                    // ⚠️ **空值不入索引**（SPEC-editor.md §3.5）→ 清空过的条目不会被空串命中
                    is Value.Text -> if (value.v.isNotEmpty()) parts += value.v
                    is Value.Tags -> parts += value.v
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
     */
    fun ensureSearchIndex() {
        val blocks = writable.rawQuery(
            "SELECT COUNT(*) FROM $TABLE_BLOCKS WHERE deleted = 0 AND type_id != ?",
            arrayOf(TYPE_DEF_TYPE_ID),
        ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
        if (blocks == 0) return

        val indexed = writable.rawQuery(
            "SELECT COUNT(*) FROM $TABLE_SEARCH", null,
        ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
        if (indexed >= blocks) return

        writable.rawQuery(
            "SELECT id FROM $TABLE_BLOCKS WHERE deleted = 0 AND type_id != ?",
            arrayOf(TYPE_DEF_TYPE_ID),
        ).use { c ->
            while (c.moveToNext()) reindex(c.getString(0))
        }
    }

    /**
     * 最近使用过的标签 —— `Tags` 输入器的下拉建议来源（`SPEC-editor.md` §3.3，最近 20 个）。
     * 只取**词元**，不含任何正文。
     */
    fun recentTags(limit: Int = 20): List<String> {
        val out = linkedSetOf<String>()
        writable.rawQuery(
            "SELECT value FROM $TABLE_PROPERTIES WHERE key = 'tags' ORDER BY ts DESC LIMIT 200",
            null,
        ).use { c ->
            while (c.moveToNext() && out.size < limit) {
                val v = runCatching { ValueCodec.decode(c.getString(0)) }.getOrNull() ?: continue
                val tags = v as? Value.Tags ?: continue
                tags.v.forEach { out += it }
            }
        }
        return out.toList()
    }

    // ---------------------------------------------------------------- 统计

    /** 记录一条统计（**不含正文**）。 */
    fun recordStat(typeId: String, source: String, action: String, ts: Long = System.currentTimeMillis()) {
        // ⚠️ **按本地时区切分「日」** —— 用 UTC 会让中国大陆凌晨 0–8 点的捕获被算进「昨天」，
        //    直接污染 A1（日均有效捕获 ≥8 条）这个**生死判据**的数据源。
        val day = java.time.Instant.ofEpochMilli(ts)
            .atZone(java.time.ZoneId.systemDefault())
            .toLocalDate()
            .toString()
        writable.insert(
            ZNoteDb.TABLE_STATS, null,
            ContentValues().apply {
                put("day", day)
                put("ts", ts)
                put("type_id", typeId)
                put("source", source)
                put("action", action)
            },
        )
    }

    /** 今日捕获条数（本地统计，不上传）。 */
    fun capturedToday(): Int {
        // ⚠️ 与 [recordStat] 用**同一个时区**切分，否则两端口径不一致。
        val today = java.time.LocalDate.now(java.time.ZoneId.systemDefault()).toString()
        return writable.rawQuery(
            "SELECT COUNT(*) FROM $TABLE_STATS WHERE action = 'capture' AND day = ?",
            arrayOf(today),
        ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
    }

    // ---------------------------------------------------------------- 工具

    private fun queryBlocks(sql: String, args: Array<String>): List<BlockSummary> {
        val out = mutableListOf<BlockSummary>()
        writable.rawQuery(sql, args).use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0)
                val d = detail(id) ?: continue
                out += BlockSummary(
                    id = d.id,
                    typeId = d.typeId,
                    body = d.body,
                    status = d.status,
                    updatedAt = d.updatedAt,
                )
            }
        }
        return out
    }

    private fun propertyText(blockId: String, key: String): String? {
        writable.rawQuery(
            "SELECT value FROM $TABLE_PROPERTIES WHERE block_id = ? AND key = ?",
            arrayOf(blockId, key),
        ).use { c ->
            if (!c.moveToFirst()) return null
            val v = runCatching { ValueCodec.decode(c.getString(0)) }.getOrNull() ?: return null
            return ValueCodec.asText(v)
        }
    }

    private fun propertyTags(blockId: String, key: String): List<String> {
        writable.rawQuery(
            "SELECT value FROM $TABLE_PROPERTIES WHERE block_id = ? AND key = ?",
            arrayOf(blockId, key),
        ).use { c ->
            if (!c.moveToFirst()) return emptyList()
            val v = runCatching { ValueCodec.decode(c.getString(0)) }.getOrNull() ?: return emptyList()
            return ValueCodec.asTags(v).orEmpty()
        }
    }

    companion object {
        const val DEFAULT_TYPE_ID = "todo"
        const val TYPE_DEF_TYPE_ID = "type_def"

        // 表名别名 —— 让字符串模板 `$TABLE_BLOCKS` 能直接解析（companion 成员需显式引入）
        const val TABLE_BLOCKS = ZNoteDb.TABLE_BLOCKS
        const val TABLE_PROPERTIES = ZNoteDb.TABLE_PROPERTIES
        const val TABLE_FTS = ZNoteDb.TABLE_FTS
        const val TABLE_STATS = ZNoteDb.TABLE_STATS
        const val TABLE_SEARCH = ZNoteDb.TABLE_SEARCH

        /** 阶段 A 的本地设备标识（阶段 C 由 Ed25519 派生的 device_id 接管）。 */
        const val LOCAL_DEVICE_ID = "local"
        const val LOCAL_INSTANCE = "a"

        private const val CROCKFORD = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"

        /** 生成块 ID —— ULID 形态（26 字符 Crockford Base32，字典序 ≈ 时间序）。 */
        fun newBlockId(ts: Long): String {
            var time = ts
            val chars = CharArray(26)
            // 50 bit 时间戳 → 10 字符（10 × 5 bit；毫秒时间戳约需 41 bit，50 bit 足够）
            for (i in 9 downTo 0) {
                chars[i] = CROCKFORD[(time and 0x1F).toInt()]
                time = time shr 5
            }
            // 80 bit 随机 → 16 字符
            val rnd = java.security.SecureRandom()
            for (i in 25 downTo 10) {
                chars[i] = CROCKFORD[rnd.nextInt(32)]
            }
            return String(chars)
        }
    }
}
