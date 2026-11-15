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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import uniffi.znote_core_bridge.remainingVisibilityDays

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

    /**
     * 后台任务作用域 —— **应用级**（跟着 [db] 的生命周期，不绑定任何界面）。
     *
     * ⚠️ **为什么不绑界面生命周期**：后台索引重建不该因为用户切走界面就被取消
     *    （重建到一半取消 → 索引永远不完整 → 下次启动还要重来）。
     *    `SupervisorJob` 保证单个子任务失败**不会**连带取消其它任务。
     */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * 本地 lamport 时钟 —— **规则在 Rust**（[LamportClock]）。
     *
     * ⚠️ 阶段 A 曾用**墙钟毫秒**冒充 lamport。阶段 B 起改用逻辑时钟：
     *    属性级撤销要求「恢复的 lamport **严格大于**删除的 lamport」
     *    （`SPEC-core-model.md` §3.6.3 / §3.6.5）→ 墙钟做不到
     *    （同毫秒平手 / 时钟回拨 → **撤销失效**）。
     */
    private val lamport = LamportClock(readMaxLamport())

    /**
     * 读取本地已用的最大 lamport —— **逻辑时钟的恢复点**。
     *
     * ⚠️ 必须同时看 `lamport` 与 `deleted_lamport` —— 墓碑的删除元信息也是
     *    参与仲裁的（§3.6.3），漏看它会让「恢复」的 lamport 输给旧墓碑。
     *
     * ⚠️ 阶段 A 的 `lamport` 存的是墙钟毫秒（≈ 1.77e12）→ 逻辑时钟从它**之上**
     *    起步 → 旧数据不会被新写入压制 ✓
     */
    private fun readMaxLamport(): Long {
        val max = writable.rawQuery(
            """
            SELECT MAX(m) FROM (
              SELECT MAX(lamport)         AS m FROM $TABLE_PROPERTIES
              UNION ALL SELECT MAX(deleted_lamport) FROM $TABLE_PROPERTIES
              UNION ALL SELECT MAX(deleted_lamport) FROM $TABLE_BLOCKS
            )
            """.trimIndent(),
            null,
        ).use { c -> if (c.moveToFirst()) c.getLong(0) else 0L }
        return max
    }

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

    /**
     * 写入默认类型 `type:todo`（若不存在）。
     *
     * ⚠️ **已存在的类型不会被整体覆盖** —— 类型定义是**用户的数据**（D31「类型定义是数据」），
     *    整体覆盖会抹掉用户的修改。出厂定义的演进只通过
     *    [migrateDefaultType] 里的**定点补丁**进行。
     */
    fun ensureDefaultType() {
        if (types.containsKey(DEFAULT_TYPE_ID)) {
            migrateDefaultType()
            return
        }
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
     * 出厂默认类型的**定点补丁** —— 只改明确列出的键，**不碰用户的其它修改**。
     *
     * ## 为什么需要它
     *
     * 类型定义是**数据**（D31）→ 存在库里 → 改了 [defaultTypeDef] 的代码，
     * **老库的 `type:todo` 不会自动更新**（`ensureDefaultType` 见到它存在就跳过）。
     * 而 `type_def` 是普通块 + 扁平属性 → 用**属性级墓碑**表达「这个属性没了」→
     * 属性级墓碑 + 块级墓碑是**同一层级** → LWW → **再写一次即复活**（§3.6.3 / §3.6.5）。
     *
     * ## V2.26 的补丁
     *
     * `due` 的 `ui_hint` 从 `Chip` 改成 `Row`：
     * - `Chip` 的定义是「行内标签 + 底部弹层 chips **多选**」—— 那是 `Tags` 的语义；
     * - `Date` 的输入器是「日期选择器 + 快捷 chip」（`SPEC-editor.md` §3.3）；
     * - `Row` 才是「标签 + 值两列」→ 语义正确，且属性行分区（§3.1）里日期属**详情区**。
     *
     * ⚠️ **只改这一个扁平键** —— 不碰 `label` / `values` / `defaults` / `sort_spec`
     *    （那些用户可能改过；且「类型管理页」S10/S11 本轮未做 → 用户目前**没有能力**
     *    改 `ui_hint` → 这个补丁不会覆盖任何用户改动）。
     */
    private fun migrateDefaultType() {
        val blockId = "type:$DEFAULT_TYPE_ID"
        val current = types[DEFAULT_TYPE_ID] ?: return
        val dueProp = current.prop("due") ?: return
        if (dueProp.uiHint == app.znote.model.UiHint.ROW) return
        putProperty(
            blockId,
            "prop/due/ui_hint",
            Value.Text(app.znote.model.UiHint.ROW.literal),
            System.currentTimeMillis(),
        )
        // 重新载入 → `types` 里的定义与库里一致
        loadTypes()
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
                // ⚠️ **`Row` 不是 `Chip`** —— `Chip` 的语义是「行内标签 + 多选弹层」（Tags 的）；
                //    日期是「标签 + 值两列」→ `Row`（`SPEC-editor.md` §3.2）。
                //    且 core-model §11.2 的预置视图把 `due` 当**日期维度**用。
                uiHint = app.znote.model.UiHint.ROW, defaultValue = null, maxLen = null,
            ),
        ),
        defaults = mapOf("status" to Value.Enum("inbox")),
        sortSpec = SortSpec(primary = app.znote.model.SortKey("body", Dir.ASC), fallback = null),
        schemaVersion = 3,
    )

    private fun readTypeEntries(blockId: String): List<Pair<String, Value>>? {
        val out = mutableListOf<Pair<String, Value>>()
        writable.rawQuery(
            // ⚠️ **必须排除属性级墓碑** —— 已删除的属性不能参与类型定义的解码
            "SELECT key, value FROM $TABLE_PROPERTIES WHERE block_id = ? AND deleted = 0 ORDER BY key",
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
            // ⚠️ **lamport 用逻辑时钟**，不再是墙钟毫秒 —— 属性级撤销要求
            //    「恢复的 lamport 严格大于删除的 lamport」（§3.6.3 / §3.6.5）。
            put("lamport", lamport.next())
            put("device_id", LOCAL_DEVICE_ID)
            put("instance", LOCAL_INSTANCE)
            put("ts", ts)
            // ⚠️ **写入即复活** —— 属性级墓碑与「同属性的写入」是同一层级 → LWW
            //    （§3.6.3）。新写入一律清掉墓碑元信息。
            put("deleted", 0)
            put("deleted_at", 0)
            put("deleted_lamport", 0)
            put("deleted_device", "")
            put("deleted_instance", "")
        }
        // ⚠️ **不能用 CONFLICT_REPLACE** —— SQLite 的 REPLACE 语义是「删旧行 + 插新行」，
        //    会把**属性级墓碑**（`SPEC-core-model.md` §3.6 / D27）连同整行抹掉
        //    → 已删除的属性会复活，违反「删除绝对生效」（INV-6）。
        //    改为「先 UPDATE，命中 0 行才 INSERT」→ 墓碑能被保留（并在复活时被清掉）。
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

    /**
     * 删除一个块 —— **写块级墓碑**（`SPEC-core-model.md` §3.3.1 读法 A'）。
     *
     * ⚠️ **绝不物理删除行**（`CLAUDE.md` §7.2 / D14）：墓碑永远保留。
     * ⚠️ **普通编辑不触碰 `deleted`**（INV-6）：已删除的块不会被改内容复活。
     * ⚠️ `deleted_lamport` 用**逻辑时钟** → 严格大于此前所有写入
     *    → 恢复事件（更大的 lamport）能胜出（§6 用例 18）。
     *
     * @return 是否真的删掉了（false = 块不存在或已删）
     */
    fun deleteBlock(blockId: String): Boolean {
        val now = System.currentTimeMillis()
        val updated = writable.update(
            TABLE_BLOCKS,
            ContentValues().apply {
                put("deleted", 1)
                put("deleted_at", now)
                put("deleted_lamport", lamport.next())
                put("deleted_device", LOCAL_DEVICE_ID)
                put("deleted_instance", LOCAL_INSTANCE)
                put("updated_at", now)
            },
            "id = ? AND deleted = 0",
            arrayOf(blockId),
        )
        return updated > 0
    }

    /**
     * 恢复一个块 —— **显式的块级状态写入**（§3.6.5）。
     *
     * ⚠️ **不是「再写一次属性」** —— 那只会写属性，不会复活块。
     * ⚠️ `deleted_lamport` **必须大于删除时的值** → 逻辑时钟保证（§3.6.3 的大者胜）。
     *
     * @return 是否真的恢复了
     */
    fun restoreBlock(blockId: String): Boolean {
        val now = System.currentTimeMillis()
        val updated = writable.update(
            TABLE_BLOCKS,
            ContentValues().apply {
                put("deleted", 0)
                put("deleted_at", 0)
                // ⚠️ **必须 > 删除时的 deleted_lamport** —— 逻辑时钟保证这一点
                put("deleted_lamport", lamport.next())
                put("deleted_device", LOCAL_DEVICE_ID)
                put("deleted_instance", LOCAL_INSTANCE)
                put("updated_at", now)
            },
            "id = ? AND deleted = 1",
            arrayOf(blockId),
        )
        return updated > 0
    }

    /**
     * 删除一个属性 —— **写属性级墓碑**（`SPEC-core-model.md` §3.6.2）。
     *
     * ⚠️ 属性值**不销毁**（仍在行里）→ 恢复是「状态翻转」，零数据搬运（§3.6.5）。
     * ⚠️ 块的 `deleted` **不被触碰**（属性级删除不隐式删块）。
     * ⚠️ 删除后**必须重算检索索引** → 已清除的内容不再被搜到。
     */
    fun deleteProperty(blockId: String, key: String): Boolean {
        val now = System.currentTimeMillis()
        val updated = writable.update(
            TABLE_PROPERTIES,
            ContentValues().apply {
                put("deleted", 1)
                put("deleted_at", now)
                // ⚠️ 墓碑的仲裁元信息在 `deleted_*` 里 —— 写入元信息（lamport 等）**不动**
                put("deleted_lamport", lamport.next())
                put("deleted_device", LOCAL_DEVICE_ID)
                put("deleted_instance", LOCAL_INSTANCE)
            },
            "block_id = ? AND key = ? AND deleted = 0",
            arrayOf(blockId, key),
        )
        if (updated > 0) reindex(blockId)
        return updated > 0
    }

    /**
     * 恢复一个属性 —— **再写一次该属性**（§3.6.5 的 Undo 路径）。
     *
     * ⚠️ 墓碑期间属性值仍在 → 恢复只需要翻转 `deleted` + 抬 lamport（**零数据搬运**）。
     * ⚠️ 恢复的 lamport 必须**严格大于**墓碑的 `deleted_lamport` → 逻辑时钟保证。
     */
    fun restoreProperty(blockId: String, key: String): Boolean {
        val encoded = writable.rawQuery(
            "SELECT value FROM $TABLE_PROPERTIES WHERE block_id = ? AND key = ?",
            arrayOf(blockId, key),
        ).use { c -> if (c.moveToFirst()) c.getString(0) else null } ?: return false
        val value = runCatching { ValueCodec.decode(encoded) }.getOrNull() ?: return false
        putProperty(blockId, key, value, System.currentTimeMillis())
        reindex(blockId)
        return true
    }

    /**
     * 回收站列表 —— 块级 + 属性级，**可见期独立计时**（§3.7.2）。
     *
     * ⚠️ **查询返回全部墓碑**；可见期只决定**渲染分级**：
     * - 可见期内 → 全不透明 + 「还剩 N 天」+ 恢复按钮；
     * - 超期 → **淡出** + 「已过可见期」+ **恢复按钮仍然可用**（墓碑完好，D14）。
     *
     * ⚠️ **可见期判定走 Rust**（`isVisibleInTrash` / `remainingVisibilityDays`）——
     *    规则只有一份（`CLAUDE.md` §3.2）。SQL 侧**不重复实现**这个判定，
     *    只负责把墓碑捞出来。
     *
     * @param visibleDays 可见期（天）—— **本地设置，不参与同步**
     * @param now 当前时刻（墙钟，毫秒）
     */
    fun trash(visibleDays: Int, now: Long = System.currentTimeMillis()): TrashListing {
        val blocks = mutableListOf<TrashEntry>()
        writable.rawQuery(
            """
            SELECT id, deleted_at FROM $TABLE_BLOCKS
            WHERE deleted = 1 AND type_id != ?
            ORDER BY deleted_at DESC
            """.trimIndent(),
            arrayOf(TYPE_DEF_TYPE_ID),
        ).use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0)
                val deletedAt = c.getLong(1)
                val remaining = remainingVisibilityDays(deletedAt, visibleDays.toLong(), now)
                blocks += TrashEntry(
                    kind = TrashKind.BLOCK,
                    blockId = id,
                    key = null,
                    title = propertyText(id, "body").orEmpty().ifEmpty { "（无标题）" },
                    deletedAt = deletedAt,
                    remainingDays = remaining.toInt(),
                    expired = remaining < 0,
                )
            }
        }

        val props = mutableListOf<TrashEntry>()
        writable.rawQuery(
            """
            SELECT p.block_id, p.key, p.deleted_at FROM $TABLE_PROPERTIES p
            JOIN $TABLE_BLOCKS b ON b.id = p.block_id AND b.deleted = 0
            WHERE p.deleted = 1 AND p.block_id NOT LIKE 'type:%'
            ORDER BY p.deleted_at DESC
            """.trimIndent(),
            null,
        ).use { c ->
            while (c.moveToNext()) {
                val blockId = c.getString(0)
                val key = c.getString(1)
                val deletedAt = c.getLong(2)
                val remaining = remainingVisibilityDays(deletedAt, visibleDays.toLong(), now)
                val propLabel = detailTypeId(blockId)?.let { types[it] }?.prop(key)?.label ?: key
                val blockTitle = propertyText(blockId, "body").orEmpty().ifEmpty { "（无标题）" }
                props += TrashEntry(
                    kind = TrashKind.PROPERTY,
                    blockId = blockId,
                    key = key,
                    title = "$blockTitle · $propLabel",
                    deletedAt = deletedAt,
                    remainingDays = remaining.toInt(),
                    expired = remaining < 0,
                )
            }
        }

        return TrashListing(blocks = blocks, properties = props)
    }

    /** 某块的类型 ID —— 回收站列表拼标题时用。 */
    private fun detailTypeId(blockId: String): String? =
        writable.rawQuery(
            "SELECT type_id FROM $TABLE_BLOCKS WHERE id = ?",
            arrayOf(blockId),
        ).use { c -> if (c.moveToFirst()) c.getString(0) else null }

    fun listRecent(limit: Int = 50): List<BlockSummary> = queryBlocks(
        // ⚠️ **必须 SELECT 三列**（id / type_id / updated_at）—— `queryBlocks` 靠它们装配摘要。
        "SELECT b.id, b.type_id, b.updated_at FROM $TABLE_BLOCKS b " +
            "WHERE b.deleted = 0 ORDER BY b.updated_at DESC LIMIT ?",
        arrayOf(limit.toString()),
    )

    fun listByStatus(status: String, limit: Int = 50): List<BlockSummary> = queryBlocks(
        // ⚠️ **不依赖 JSON1**。
        //    JSON1 在 SQLite 3.38.0 之前是**编译期可选扩展**，AOSP 是否编译取决于分支 ——
        //    **不能靠推算**（V2.4 的教训）。一旦不可用，`json_extract` 会抛
        //    `SQLiteException: no such function: json_extract` → **「收集箱」视图直接崩溃**。
        //    改用对 JSON 编码的**精确 LIKE 匹配**：`{"t":"Enum","v":"inbox"}` 命中 '%"v":"inbox"%'。
        //    枚举字面量受 `[A-Za-z0-9_-]+` 约束（`SPEC-core-model.md` §1.2.1）→ 不含引号/通配符 → 匹配精确。
        // ⚠️ **必须 SELECT 三列**（id / type_id / updated_at）—— `queryBlocks` 靠它们装配摘要。
        """
        SELECT b.id, b.type_id, b.updated_at FROM $TABLE_BLOCKS b
        JOIN $TABLE_PROPERTIES p ON p.block_id = b.id AND p.key = 'status' AND p.deleted = 0
        WHERE b.deleted = 0 AND p.value LIKE ?
        ORDER BY b.updated_at DESC LIMIT ?
        """.trimIndent(),
        arrayOf("%\"v\":\"$status\"%", limit.toString()),
    )

    /**
     * 待整理（S29）—— `status = inbox` 的块，**按捕获时间倒序**。
     *
     * ⚠️ 与 [listByStatus] 的唯一区别是**排序键**：待整理按 `created_at`（捕获时间）
     *    而不是 `updated_at`。规格 `SPEC-screens.md` S29 关键规则 ① 要求
     *    「按捕获时间倒序」—— 因为「刚记的」比「刚改过的」更符合「待处理」的直觉。
     */
    fun listInbox(limit: Int = 200): List<BlockSummary> = queryBlocks(
        """
        SELECT b.id, b.type_id, b.updated_at FROM $TABLE_BLOCKS b
        JOIN $TABLE_PROPERTIES p ON p.block_id = b.id AND p.key = 'status' AND p.deleted = 0
        WHERE b.deleted = 0 AND p.value LIKE ?
        ORDER BY b.created_at DESC LIMIT ?
        """.trimIndent(),
        arrayOf("%\"v\":\"inbox\"%", limit.toString()),
    )

    fun listByType(typeId: String, limit: Int = 100): List<BlockSummary> = queryBlocks(
        "SELECT id, type_id, updated_at FROM $TABLE_BLOCKS " +
            "WHERE type_id = ? AND deleted = 0 ORDER BY updated_at DESC LIMIT ?",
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

    /**
     * 某类型下的条目数（排除墓碑）。
     *
     * 「类型」页显示计数用 —— 不能用 `listByType(...).size`：那条查询有 `LIMIT`，
     * 超过上限后计数就停在 LIMIT 上，是**错的数字**。
     */
    fun countByType(typeId: String): Int = writable.rawQuery(
        "SELECT COUNT(*) FROM $TABLE_BLOCKS WHERE deleted = 0 AND type_id = ?",
        arrayOf(typeId),
    ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

    /**
     * 某状态下的条目数（排除墓碑）。
     *
     * ## 为什么单独存在
     *
     * 计数**不能**用 `listByStatus(...).size`：那条查询有 `LIMIT`（默认 50），
     * 超过上限后计数就停在 LIMIT 上，是**错的数字**；而且它会把整个列表
     * 拉进内存只为取一个整数（列表查询是 N+1，见 [queryBlocks]）。
     *
     * ## 匹配语义必须与 [listByStatus] 完全一致
     *
     * 两条查询用**同一套 LIKE 匹配**（`%"v":"<status>"%`），而不是 JSON1 的
     * `json_extract` —— 理由见 [listByStatus]：AOSP 的 SQLite 是否带 JSON1
     * 不能靠推算，不可用时 `json_extract` 会直接抛异常。
     *
     * ⚠️ **匹配条件必须逐字对齐 [listByStatus]**：块级墓碑 + 属性级墓碑都要排除，
     *    否则这里数出来的比列表里看到的多 → 角标数字与列表对不上。
     */
    fun countByStatus(status: String): Int = writable.rawQuery(
        """
        SELECT COUNT(*) FROM $TABLE_BLOCKS b
        JOIN $TABLE_PROPERTIES p ON p.block_id = b.id AND p.key = 'status' AND p.deleted = 0
        WHERE b.deleted = 0 AND p.value LIKE ?
        """.trimIndent(),
        arrayOf("%\"v\":\"$status\"%"),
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
                // ⚠️ **必须 JOIN blocks 表** —— `queryBlocks` 需要 `type_id` 与 `updated_at`。
                //    且必须 `b.deleted = 0`：原实现经 `detail(id)` 过滤了已删除的块，
                //    现在不 JOIN 过滤就会把回收站里的条目搜出来。
                """
                SELECT b.id, b.type_id, b.updated_at FROM $TABLE_FTS f
                JOIN $TABLE_BLOCKS b ON b.id = f.block_id
                WHERE $TABLE_FTS MATCH ? AND b.deleted = 0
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
                SELECT b.id, b.type_id, b.updated_at FROM $TABLE_SEARCH s
                JOIN $TABLE_BLOCKS b ON b.id = s.block_id
                WHERE s.text LIKE ? ESCAPE '\' AND b.deleted = 0
                ORDER BY s.block_id LIMIT ?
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
            // ⚠️ **必须排除属性级墓碑** —— 已删除的属性不进检索索引
            "SELECT key, value FROM $TABLE_PROPERTIES WHERE block_id = ? AND deleted = 0",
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
    fun ensureSearchIndex() {
        val blocks = writable.rawQuery(
            "SELECT COUNT(*) FROM $TABLE_BLOCKS WHERE deleted = 0 AND type_id != ?",
            arrayOf(TYPE_DEF_TYPE_ID),
        ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
        if (blocks == 0) return

        val indexed = writable.rawQuery(
            "SELECT COUNT(*) FROM $TABLE_SEARCH", null,
        ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

        // ⚠️ **两个条件都要看**（2026-11-15）：
        //   - 行数不足 → 老库从没建过索引
        //   - **版本不符 → 索引规则变了**（例如把枚举 label 加进索引）
        //
        //   ⚠️ 只看行数会漏第二种：规则变了但行数没变 → **老库永远不重建**
        //      → 新规则对老用户不生效（这正是本次修「搜不到进行中」时必须过的坎）。
        val versionOk = readSearchIndexVersion() == ZNoteDb.SEARCH_INDEX_VERSION
        if (indexed >= blocks && versionOk) return

        // ⚠️ **不要在主线程重建** —— 见上方说明。全量重建放 IO 线程。
        scope.launch(Dispatchers.IO) {
            runCatching {
                // ⚠️ **版本变更时必须先清空旧索引** —— 逐块 reindex 只覆盖「还存在的块」，
                //    已删除的块的索引行会残留；且旧规则写入的内容与新规则不一致。
                //    清空后若重建中途失败：索引为空 + 版本仍是旧的 →
                //    **下次启动会再次重建**（`indexed = 0 < blocks` 命中上方判据）→ 自愈。
                if (!versionOk) {
                    writable.delete(ZNoteDb.TABLE_SEARCH, null, null)
                    if (db.trigramAvailable) writable.delete(ZNoteDb.TABLE_FTS, null, null)
                }
                writable.rawQuery(
                    "SELECT id FROM $TABLE_BLOCKS WHERE deleted = 0 AND type_id != ?",
                    arrayOf(TYPE_DEF_TYPE_ID),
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
    private fun readSearchIndexVersion(): Int = writable.rawQuery(
        "SELECT value FROM ${ZNoteDb.TABLE_SEARCH_META} WHERE key = 'index_version'",
        null,
    ).use { c -> if (c.moveToFirst()) c.getString(0).toIntOrNull() ?: 0 else 0 }

    /** 写入索引规则版本（重建成功后调用）。 */
    private fun writeSearchIndexVersion(version: Int) {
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

    /**
     * 最近使用过的标签 —— `Tags` 输入器的下拉建议来源（`SPEC-editor.md` §3.3，最近 20 个）。
     * 只取**词元**，不含任何正文。
     */
    fun recentTags(limit: Int = 20): List<String> {
        val out = linkedSetOf<String>()
        writable.rawQuery(
            // ⚠️ **必须排除属性级墓碑** —— 已清除的标签不该再出现在建议里
            "SELECT value FROM $TABLE_PROPERTIES WHERE key = 'tags' AND deleted = 0 ORDER BY ts DESC LIMIT 200",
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

    /**
     * 近 **7 日**（含今天）捕获条数 —— **A1 判据要的是「7 日滚动」日均**。
     *
     * ⚠️ 只看「今日」会**误判**：判据是日均 ≥8，周末只记 2 条不代表不达标，
     * 工作日补回来就达标了。这个数让用户能**回看趋势**，而不是靠人工每天记。
     *
     * ⚠️ 按**自然日**切分（与 [recordStat] 同一个时区），窗口 = 今天往前 6 天（含今天共 7 天）。
     */
    fun capturedLast7Days(): Int {
        val from = java.time.LocalDate.now(java.time.ZoneId.systemDefault())
            .minusDays(6)
            .toString()
        return writable.rawQuery(
            "SELECT COUNT(*) FROM $TABLE_STATS WHERE action = 'capture' AND day >= ?",
            arrayOf(from),
        ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
    }


    // ---------------------------------------------------------------- 视图与导出

    /**
     * 一个参与 filter 求值的**候选块** —— 摘要 + 它��全部属性。
     *
     * ⚠️ filter 可能引用**任意属性**（不只是 body/status/tags/due）→
     *    所以必须带上**全部存活属性**（已删除的属性级墓碑不算 —— 属性不存在）。
     */
    data class FilterCandidate(
        /** 条目摘要。 */
        val summary: BlockSummary,
        /** 类型 ID。 */
        val typeId: String,
        /** 全部存活属性（key → 值）。 */
        val properties: List<Pair<String, Value>>,
    )

    /**
     * 全部**存活**块的候选列表 —— 供 filter 求值用。
     *
     * ⚠️ **不为视图写第二套查询逻辑**（`SPEC-core-model.md` §11.2.2 的设计意图）：
     *    预置视图是**预置 filter**，筛选统一走 filter 表达式 → 用户改一个预置视图
     *    就变成用户自己的视图，底层仍是同一条表达式。
     *
     * ⚠️ 个人自用工具的数据量下，逐块求值的开销可接受（IO 线程，不在首帧路径上）。
     */
    fun filterCandidates(): List<FilterCandidate> {
        val out = mutableListOf<FilterCandidate>()
        writable.rawQuery(
            """
            SELECT b.id, b.type_id FROM $TABLE_BLOCKS b
            WHERE b.deleted = 0 AND b.type_id != ?
            ORDER BY b.updated_at DESC
            """.trimIndent(),
            arrayOf(TYPE_DEF_TYPE_ID),
        ).use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0)
                val typeId = c.getString(1)
                val d = detail(id) ?: continue
                out += FilterCandidate(
                    summary = BlockSummary(
                        id = d.id,
                        typeId = d.typeId,
                        body = d.body,
                        status = d.status,
                        updatedAt = d.updatedAt,
                    ),
                    typeId = typeId,
                    properties = blockProperties(id),
                )
            }
        }
        return out
    }

    /**
     * 某块的**全部存活属性**（key → 值）—— 供 filter 求值与导出用。
     *
     * ⚠️ **已删除的属性级墓碑不算** —— 属性不存在（§3.6.2）。
     */
    fun blockProperties(blockId: String): List<Pair<String, Value>> {
        val out = mutableListOf<Pair<String, Value>>()
        writable.rawQuery(
            "SELECT key, value FROM $TABLE_PROPERTIES WHERE block_id = ? AND deleted = 0",
            arrayOf(blockId),
        ).use { c ->
            while (c.moveToNext()) {
                val value = runCatching { ValueCodec.decode(c.getString(1)) }.getOrNull() ?: continue
                out += c.getString(0) to value
            }
        }
        return out
    }

    /**
     * 某块的**属性级墓碑**（key → 墓碑元信息）—— 供导出用。
     *
     * ⚠️ D14：墓碑是数据的一部分 → 导出必须带上，否则**丢数据**。
     */
    fun blockPropertyTombstones(blockId: String): List<PropertyTombstone> {
        val out = mutableListOf<PropertyTombstone>()
        writable.rawQuery(
            """
            SELECT key, deleted_at, deleted_lamport, deleted_device, deleted_instance
            FROM $TABLE_PROPERTIES WHERE block_id = ? AND deleted = 1
            """.trimIndent(),
            arrayOf(blockId),
        ).use { c ->
            while (c.moveToNext()) {
                out += PropertyTombstone(
                    key = c.getString(0),
                    deletedAt = c.getLong(1),
                    deletedLamport = c.getLong(2),
                    deletedDevice = c.getString(3),
                    deletedInstance = c.getString(4),
                )
            }
        }
        return out
    }

    /**
     * 全部块（**含回收站**）—— 供导出用。
     *
     * @param includeTrashed 是否包含已删除的块（D14：默认要含 —— 不含就丢数据）
     * @param typeFilter 只导出某个类型（`null` = 全部）
     */
    fun allBlocksForExport(
        includeTrashed: Boolean = true,
        typeFilter: String? = null,
    ): List<ExportBlock> {
        val out = mutableListOf<ExportBlock>()
        val where = buildString {
            append(" WHERE type_id != ?")
            if (!includeTrashed) append(" AND deleted = 0")
            if (typeFilter != null) append(" AND type_id = ?")
        }
        val args = mutableListOf<String>(TYPE_DEF_TYPE_ID)
        if (typeFilter != null) args.add(typeFilter)
        writable.rawQuery(
            """
            SELECT id, type_id, created_at, updated_at,
                   deleted, deleted_at, deleted_lamport, deleted_device, deleted_instance
            FROM $TABLE_BLOCKS$where
            ORDER BY updated_at DESC
            """.trimIndent(),
            args.toTypedArray(),
        ).use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0)
                out += ExportBlock(
                    id = id,
                    typeId = c.getString(1),
                    createdAt = c.getLong(2),
                    updatedAt = c.getLong(3),
                    deleted = c.getInt(4) != 0,
                    deletedAt = c.getLong(5),
                    deletedLamport = c.getLong(6),
                    deletedDevice = c.getString(7),
                    deletedInstance = c.getString(8),
                    properties = blockProperties(id).map { (k, v) -> k to v }.toMap(),
                    propertyTombstones = blockPropertyTombstones(id).associateBy { it.key },
                )
            }
        }
        return out
    }

    /** 全部类型定义 —— 供导出用（**即使只导一个类型也要全带**，否则文件不自洽）。 */
    fun allTypesForExport(): List<TypeDef> = types.values.sortedBy { it.typeId }

    // ---------------------------------------------------------------- 工具

    /**
     * 执行「块列表」查询并装配 [BlockSummary]。
     *
     * ## ⚠️ 这里曾经是 **N+1 查询**（2026-11-15 改）
     *
     * 原实现是：
     *
     * ```kotlin
     * while (c.moveToNext()) {
     *     val d = detail(c.getString(0)) ?: continue   // ← 每行一次 detail()
     *     ...
     * ```
     *
     * 而 [detail] 每次执行 **1 条块查询 + 4 条属性查询**（`body` / `status` /
     * `tags` / `due`）→ **每行 5 次 SQL**。`listInbox` 的默认上限是 200
     * → 一次列表刷新 = **1000+ 次 SQL 往返**。
     *
     * 现在改成 **2 次 SQL**：
     * 1. 外层查询取回块元信息（`id` / `type_id` / `updated_at`）。
     * 2. **一次 `IN` 查询**取回这些块的 `body` 与 `status` 属性，内存拼装。
     *
     * ## 为什么不用 LEFT JOIN 一次拉平
     *
     * `blocks × properties` 的 JOIN 会产生**笛卡尔行**（每块 4 个属性 → 4 行），
     * 需要再用 `GROUP BY` + `MAX(CASE WHEN ...)` 折叠 —— SQL 更绕，
     * 且 `body` / `status` 的解码仍要在 Kotlin 侧做（value 存的是 JSON）。
     * 「先取 id，再批量取属性，内存拼装」更直白，也更好测。
     *
     * ## 为什么列表**不查** `tags` / `due`
     *
     * [BlockSummary] 只有 5 个字段，**没有** `tags` / `due` —— 列表项不显示它们。
     * 原实现经 `detail()` 顺带把这两个属性也查了 → 每个块白查 2 条 SQL。
     * 现在列表只取真正用到的 `body` 与 `status`。
     *
     * ## 语义不变的部分（⚠️ 改这里必须逐条对齐）
     *
     * - **排除属性级墓碑**：`deleted = 0`（同 `propertyText`）。
     * - **解码失败跳过该属性**：同 `propertyText` 的 `runCatching{}.getOrNull()`。
     * - **`body` 缺失时为空串**（`orEmpty()`），**`status` 缺失时为 null**（同 `detail`）。
     *
     * @param sql 取块 id 的查询（**必须**同时提供 `type_id` 与 `updated_at`，
     *   见各调用点；列顺序为 `id, type_id, updated_at`）。
     * @param args 外层查询的参数。
     */
    private fun queryBlocks(sql: String, args: Array<String>): List<BlockSummary> {
        // ---- 第一步：块元信息（id / type_id / updated_at）
        val meta = mutableListOf<Triple<String, String, Long>>()
        writable.rawQuery(sql, args).use { c ->
            while (c.moveToNext()) {
                meta += Triple(c.getString(0), c.getString(1), c.getLong(2))
            }
        }
        if (meta.isEmpty()) return emptyList()

        // ---- 第二步：一次拿回全部 body / status
        val ids = meta.map { it.first }
        // ⚠️ **用「blockId → (key → 文本)」两层结构**，不要把 body/status 挤进同一个
        //    Pair —— 两者缺失时的 fallback 会互相串味（body 缺失时可能被填成 status 的值）。
        val props = HashMap<String, HashMap<String, String>>(ids.size)
        // ⚠️ **IN 的参数个数有上限（SQLITE_MAX_VARIABLE_NUMBER）** —— 超了要分批。
        //    老版本 SQLite 的上限是 999，这里按 500 分批留足余量。
        ids.chunked(500).forEach { chunk ->
            val placeholders = chunk.joinToString(",") { "?" }
            writable.rawQuery(
                """
                SELECT block_id, key, value FROM $TABLE_PROPERTIES
                WHERE block_id IN ($placeholders) AND key IN ('body','status') AND deleted = 0
                """.trimIndent(),
                chunk.toTypedArray(),
            ).use { c ->
                while (c.moveToNext()) {
                    val blockId = c.getString(0)
                    val key = c.getString(1)
                    val v = runCatching { ValueCodec.decode(c.getString(2)) }.getOrNull() ?: continue
                    val text = ValueCodec.asText(v) ?: continue
                    props.getOrPut(blockId) { HashMap(2) }[key] = text
                }
            }
        }

        // ---- 装配
        return meta.map { (id, typeId, updatedAt) ->
            val p = props[id]
            BlockSummary(
                id = id,
                typeId = typeId,
                // ⚠️ **body 缺失 → 空串**（同 `detail` 的 `propertyText(...).orEmpty()`）
                body = p?.get("body").orEmpty(),
                // ⚠️ **status 缺失 → null**（同 `detail` 的 `propertyText(...)`）
                status = p?.get("status"),
                updatedAt = updatedAt,
            )
        }
    }

    private fun propertyText(blockId: String, key: String): String? {
        writable.rawQuery(
            // ⚠️ **必须排除属性级墓碑** —— 已删除的属性不显示
            "SELECT value FROM $TABLE_PROPERTIES WHERE block_id = ? AND key = ? AND deleted = 0",
            arrayOf(blockId, key),
        ).use { c ->
            if (!c.moveToFirst()) return null
            val v = runCatching { ValueCodec.decode(c.getString(0)) }.getOrNull() ?: return null
            return ValueCodec.asText(v)
        }
    }

    private fun propertyTags(blockId: String, key: String): List<String> {
        writable.rawQuery(
            // ⚠️ **必须排除属性级墓碑** —— 已删除的属性不显示
            "SELECT value FROM $TABLE_PROPERTIES WHERE block_id = ? AND key = ? AND deleted = 0",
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
