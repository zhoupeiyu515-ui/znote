package app.znote.data

import android.content.ContentValues
import android.database.Cursor
import app.znote.model.DefaultTypePatches
import app.znote.model.Dir
import app.znote.model.LegacyStatusPatch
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

// ---------------------------------------------------------------- 写入

/**
 * 把多步写库包成**一个事务**（2026-12-22 · 审计 A5）。
 *
 * 多属性一起改的场景（例：待整理「归入待办」= `status→open` + `plan→true`；
 * 撤销 = `status→inbox` + `plan` 还原/墓碑）必须是原子的：中途失败或进程被杀
 * 不能留下「状态改了、计划没改」的半状态。块内照常调 `putValue` / `deleteProperty`。
 */
internal fun <T> NoteStore.inWriteTransaction(block: () -> T): T {
    writable.beginTransaction()
    try {
        val result = block()
        writable.setTransactionSuccessful()
        return result
    } finally {
        writable.endTransaction()
    }
}

/**
 * 待整理「归入待办」：`status→open` + `plan→true`，**同一事务**（2026-12-22 · A5）。
 *
 * 原逻辑内联在 `InboxScreen.fileAsTodo` 的 Compose 协程里 → 不可 JVM/instrumented 单测，
 * 且两条 `putValue` 之间失败会留「状态改了、计划没进」的半状态。抽到数据层（事务 + 可测）。
 *
 * @return 归入前的 `plan` 旧值（撤销用；原本没有该属性 → `null`）。
 */
internal fun NoteStore.fileAsTodo(blockId: String): Value? {
    val prev = blockProperties(blockId).firstOrNull { it.first == "plan" }?.second
    inWriteTransaction {
        putValue(blockId, "status", Value.Enum("open"))
        putValue(blockId, "plan", Value.Bool(true))
    }
    return prev
}

/** 「笔记」类型 id —— 待整理「笔记」快捷动作的落点（设计稿 02 · X6 拍板后落地）。 */
internal const val NOTE_TYPE_ID = "note"

/** 「归类型」动作后 `status` 该怎么处置（V2.123）。 */
enum class FilingStatusAction {
    /** 目标类型**声明了** `status` → 写「离开待整理」的值（`open`）。 */
    WRITE_OPEN,

    /** 目标类型**不声明** `status` → **一个值都不写**，把已有属性删掉（写属性级墓碑）。 */
    REMOVE,
}

/**
 * 归类型（如待整理点「笔记」）时 `status` 的处置 —— **按目标类型定义判断**。
 *
 * ⚠️ **V2.123 修的缺陷**：`fileAsNote` 以前无条件写 `status → open`，而 `note` 类型
 *    （`TypeDraft.minimalProps`）只有 `title` / `body` 两个属性 → 那块笔记带着一个
 *    **类型定义里不存在的属性**（2026-12-24 走查 · 高级用户小问题 18：导出 JSON 里
 *    `note` 的 block 有 `"status": {"t":"Enum","v":"open"}`，schema 与数据对不上）。
 *
 * ⚠️ 为什么「不写」还不够：**「属于待整理」就是「存在未删的 `status = inbox` 属性」** ——
 *    `listInbox` / `countByStatus` / `listByStatus` 都 JOIN `properties.key='status'`，
 *    Rust 侧的预置视图「收集箱」表达式是 `status == "inbox"`（`core-model::filter`）。
 *    块是捕获进来的 → 它本来就带着 `status=inbox`。所以「离开待整理」只能靠**动这个属性**：
 *    要么改成别的值（= 孤儿属性），要么删掉（= 属性级墓碑）。删不掉、也不能留 → 见下。
 *
 * 纯函数（JVM 单测）。
 */
internal fun filingStatusAction(targetType: TypeDef?): FilingStatusAction =
    if (targetType?.prop("status") != null) FilingStatusAction.WRITE_OPEN else FilingStatusAction.REMOVE

/**
 * 待整理「笔记」动作（设计稿 02）：把条目**归为「笔记」** ——
 *
 * - `note` 类型不存在就先建一个内置最小类型（`title` + `body`，走 [createType]）；
 * - `blocks.type_id → note`；
 * - **`status` 按 [filingStatusAction] 处置**（V2.123）：`note` 不声明 `status` →
 *   删掉该属性（`deleteProperty` 写属性级墓碑），**不再写孤儿属性**；
 *   「离开待整理」靠的就是「没有 `status` 属性」—— 所有读取路径一致。
 *
 * ⚠️ 撤销 = 把 type 与 status 写回原值（调用方记着 `item.typeId` / `item.status`）——
 *    `putValue` 会把墓碑翻回存活（`putProperty` 里 `deleted = 0`），撤销仍然有效。
 *
 * ⚠️ 已知副作用（诚实记录）：被删的 `status` 会在**回收站**里留一条属性级墓碑
 *    （可见期内高亮、可恢复）。这与现有 undo 路径（`fileAsTodo` 撤销时
 *    `deleteProperty("plan")`）同一性质。要连这条都不留，只能物理删行（违反 D14）。
 *
 * @return 是否真的改了（false = 块不存在 / 没有改动）。
 */
internal fun NoteStore.fileAsNote(blockId: String): Boolean {
    if (types[NOTE_TYPE_ID] == null) createType(NOTE_TYPE_ID, "笔记")
    return inWriteTransaction {
        val updated = writable.update(
            ZNoteDb.TABLE_BLOCKS,
            ContentValues().apply { put("type_id", NOTE_TYPE_ID) },
            "id = ? AND deleted = 0 AND type_id != ?",
            arrayOf(blockId, NoteStore.TYPE_DEF_TYPE_ID),
        )
        if (updated > 0) {
            when (filingStatusAction(types[NOTE_TYPE_ID])) {
                // 目标类型声明了 status（今天没有 —— `note` 只有 title/body；
                // 将来若接入带状态的自定义类型，这里仍然正确）
                FilingStatusAction.WRITE_OPEN -> putValue(blockId, "status", Value.Enum("open"))
                // 目标类型不声明 status → 删掉，别让它成为孤儿属性
                FilingStatusAction.REMOVE -> deleteProperty(blockId, "status")
            }
        }
        updated > 0
    }
}

/** 改一个条目的类型（撤销「笔记」动作用）—— 只动 `blocks.type_id`。 */
internal fun NoteStore.setBlockType(blockId: String, typeId: String): Boolean =
    writable.update(
        ZNoteDb.TABLE_BLOCKS,
        ContentValues().apply { put("type_id", typeId) },
        "id = ? AND deleted = 0",
        arrayOf(blockId),
    ) > 0

/**
 * 彻底删除一条**块级墓碑**（设计稿 10 · 回收站「删除 / 清空」· 用户 2026-12-23 拍板）。
 *
 * ⚠️ 这是 D14「墓碑永不清理」的**例外**：会物理删除 `blocks` 行、`properties` 全部行、
 *    `block_search` 与 `block_fts` 的检索索引。
 * 只允许对**已在回收站（`deleted = 1`）**的条目生效；出厂 `type_def` 行不受影响。
 *
 * @return 是否真的删了。
 */
internal fun NoteStore.purgeTrashBlock(blockId: String): Boolean {
    var removed = 0
    inWriteTransaction {
        removed = writable.delete(
            ZNoteDb.TABLE_BLOCKS,
            "id = ? AND deleted = 1 AND type_id != ?",
            arrayOf(blockId, NoteStore.TYPE_DEF_TYPE_ID),
        )
        if (removed > 0) {
            writable.delete(ZNoteDb.TABLE_PROPERTIES, "block_id = ?", arrayOf(blockId))
            writable.delete(ZNoteDb.TABLE_SEARCH, "block_id = ?", arrayOf(blockId))
            if (db.trigramAvailable) {
                writable.delete(ZNoteDb.TABLE_FTS, "block_id = ?", arrayOf(blockId))
            }
        }
    }
    return removed > 0
}

/** 彻底删除一条**属性级墓碑**（回收站里的「属性」条目）—— 只删那一行属性。 */
internal fun NoteStore.purgeTrashProperty(blockId: String, key: String): Boolean =
    writable.delete(
        ZNoteDb.TABLE_PROPERTIES,
        "block_id = ? AND key = ? AND deleted = 1",
        arrayOf(blockId, key),
    ) > 0

/**
 * 清空回收站 —— 把回收站里所有墓碑（块级 + 属性级）一次性物理删除。
 *
 * @return 删掉的行数（`blocks` + `properties`）。
 */
internal fun NoteStore.purgeAllTrash(): Int {
    var removed = 0
    inWriteTransaction {
        val tomb = "SELECT id FROM ${ZNoteDb.TABLE_BLOCKS} WHERE deleted = 1 AND type_id != ?"
        writable.delete(ZNoteDb.TABLE_PROPERTIES, "block_id IN ($tomb)", arrayOf(NoteStore.TYPE_DEF_TYPE_ID))
        writable.delete(ZNoteDb.TABLE_SEARCH, "block_id IN ($tomb)", arrayOf(NoteStore.TYPE_DEF_TYPE_ID))
        if (db.trigramAvailable) {
            writable.delete(ZNoteDb.TABLE_FTS, "block_id IN ($tomb)", arrayOf(NoteStore.TYPE_DEF_TYPE_ID))
        }
        removed += writable.delete(
            ZNoteDb.TABLE_BLOCKS,
            "deleted = 1 AND type_id != ?",
            arrayOf(NoteStore.TYPE_DEF_TYPE_ID),
        )
        removed += writable.delete(ZNoteDb.TABLE_PROPERTIES, "deleted = 1", null)
    }
    return removed
}

/** 捕获一条内容。返回 [CaptureResult]。 */
internal fun NoteStore.capture(text: String, source: String, typeId: String = NoteStore.DEFAULT_TYPE_ID): CaptureResult {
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

    val blockId = NoteStore.newBlockId(now)

    // ⚠️ **整条捕获在一个事务里**（2026-12-22 · 审计 A5）——
    //    块行 + body/title/默认属性 + 检索索引 + 统计是「一条记录」的整体：
    //    中途抛异常/进程被杀不能留下「有块行、没正文」的半截条目
    //    （时间线里会显示成一条空块）。失败整条回滚，调用方拿到异常后提示用户。
    //    ⚠️ lamport 在回滚后不回退（`lamport.next()` 已经发生）—— 保守递增无害。
    writable.beginTransaction()
    try {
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
        // 标题（T-P0-25）—— **同时写 title 与 body**：
        // 捕获是一段连续文本 → 首行当标题、整段当正文；
        // 旧数据（只有 body）靠**读取侧回落**补齐标题，不必回填写库。
        val title = firstLine(text)
        if (title.isNotEmpty()) {
            putProperty(blockId, "title", Value.Text(title), now)
        }
        // 默认值（阶段 A 只有 status）
        def?.defaults?.forEach { (k, v) -> putProperty(blockId, k, v, now) }

        reindex(blockId)
        recordStat(typeId, source, "capture", now)
        writable.setTransactionSuccessful()
    } finally {
        writable.endTransaction()
    }
    return CaptureResult.Saved(blockId)
}

/** 更新一个属性值。 */
internal fun NoteStore.putValue(blockId: String, key: String, value: Value) {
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

internal fun NoteStore.putProperty(blockId: String, key: String, value: Value, ts: Long) {
    val values = ContentValues().apply {
        put("value", ValueCodec.encode(value))
        // ⚠️ **lamport 用逻辑时钟**，不再是墙钟毫秒 —— 属性级撤销要求
        //    「恢复的 lamport 严格大于删除的 lamport」（§3.6.3 / §3.6.5）。
        put("lamport", lamport.next())
        put("device_id", NoteStore.LOCAL_DEVICE_ID)
        put("instance", NoteStore.LOCAL_INSTANCE)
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
internal fun NoteStore.deleteBlock(blockId: String): Boolean {
    val now = System.currentTimeMillis()
    val updated = writable.update(
        ZNoteDb.TABLE_BLOCKS,
        ContentValues().apply {
            put("deleted", 1)
            put("deleted_at", now)
            put("deleted_lamport", lamport.next())
            put("deleted_device", NoteStore.LOCAL_DEVICE_ID)
            put("deleted_instance", NoteStore.LOCAL_INSTANCE)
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
internal fun NoteStore.restoreBlock(blockId: String): Boolean {
    val now = System.currentTimeMillis()
    val updated = writable.update(
        ZNoteDb.TABLE_BLOCKS,
        ContentValues().apply {
            put("deleted", 0)
            put("deleted_at", 0)
            // ⚠️ **必须 > 删除时的 deleted_lamport** —— 逻辑时钟保证这一点
            put("deleted_lamport", lamport.next())
            put("deleted_device", NoteStore.LOCAL_DEVICE_ID)
            put("deleted_instance", NoteStore.LOCAL_INSTANCE)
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
internal fun NoteStore.deleteProperty(blockId: String, key: String): Boolean {
    val now = System.currentTimeMillis()
    val updated = writable.update(
        ZNoteDb.TABLE_PROPERTIES,
        ContentValues().apply {
            put("deleted", 1)
            put("deleted_at", now)
            // ⚠️ 墓碑的仲裁元信息在 `deleted_*` 里 —— 写入元信息（lamport 等）**不动**
            put("deleted_lamport", lamport.next())
            put("deleted_device", NoteStore.LOCAL_DEVICE_ID)
            put("deleted_instance", NoteStore.LOCAL_INSTANCE)
        },
        "block_id = ? AND key = ? AND deleted = 0",
        arrayOf(blockId, key),
    )
    if (updated > 0) reindex(blockId)
    return updated > 0
}

/**
 * **遗留孤儿 `status` 属性的幂等补丁**（V2.124 · 启动时跑一次）。
 *
 * ## 修什么
 *
 * V2.123 之前，待整理点「笔记」会无条件写 `status = open` —— 而 `note` 类型只声明
 * `title` / `body`，**没有 `status`** → 那些老 note 块上留着一个**类型定义里不存在的
 * 孤儿属性**。V2.123 只保证「以后不再写」，**老数据没有迁移**（上一轮留给 owner 决定，
 * 本轮 owner 说「加上」）。
 *
 * ## 怎么做（幂等 · 不碰别的）
 *
 * 候选 = 「**未删块** + **存活的 `status` 属性**」（一条 SQL 捞出来）。
 * 判定走纯函数 [app.znote.model.LegacyStatusPatch.blocksToPrune]：
 * **只有「类型存在且确实没声明 `status`」的块才删**；`todo` 等声明了 `status` 的类型不碰；
 * 类型定义缺失（已删类型）也不碰（无从判断，且类型可恢复）。
 * 删 = [deleteProperty]（**写属性级墓碑**，不是物理删行 —— D14）→ 回收站里会看到一条
 * 属性级墓碑（与 V2.123 那条 `fileAsNote` 的墓碑同性质）。
 *
 * ## 幂等
 *
 * 候选只取 `p.deleted = 0` → 删完之后第二次跑**一行都不命中**（连 SQL 都空），零写入。
 *
 * @return 这次删掉（写墓碑）的属性条数；第二遍必为 0。
 */
internal fun NoteStore.pruneLegacyStatusProps(): Int {
    val candidates = mutableListOf<Pair<String, String>>()
    writable.rawQuery(
        """
        SELECT b.id, b.type_id FROM ${ZNoteDb.TABLE_BLOCKS} b
        JOIN ${ZNoteDb.TABLE_PROPERTIES} p ON p.block_id = b.id AND p.key = 'status' AND p.deleted = 0
        WHERE b.deleted = 0 AND b.type_id != ?
        ORDER BY b.id
        """.trimIndent(),
        arrayOf(NoteStore.TYPE_DEF_TYPE_ID),
    ).use { c ->
        while (c.moveToNext()) candidates += c.getString(0) to c.getString(1)
    }
    if (candidates.isEmpty()) return 0
    val targets = LegacyStatusPatch.blocksToPrune(candidates) { typeId ->
        // `null` = 类型定义不存在（已删 / 解不出来）→ 不碰
        types[typeId]?.let { it.prop("status") != null }
    }
    if (targets.isEmpty()) return 0
    var pruned = 0
    inWriteTransaction {
        for (id in targets) if (deleteProperty(id, "status")) pruned++
    }
    return pruned
}

/**
 * 恢复一个属性 —— **再写一次该属性**（§3.6.5 的 Undo 路径）。
 *
 * ⚠️ 墓碑期间属性值仍在 → 恢复只需要翻转 `deleted` + 抬 lamport（**零数据搬运**）。
 * ⚠️ 恢复的 lamport 必须**严格大于**墓碑的 `deleted_lamport` → 逻辑时钟保证。
 */
internal fun NoteStore.restoreProperty(blockId: String, key: String): Boolean {
    val encoded = writable.rawQuery(
        "SELECT value FROM ${ZNoteDb.TABLE_PROPERTIES} WHERE block_id = ? AND key = ?",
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
internal fun NoteStore.trash(visibleDays: Int, now: Long = System.currentTimeMillis()): TrashListing {
    val blocks = mutableListOf<TrashEntry>()
    writable.rawQuery(
        """
        SELECT id, deleted_at FROM ${ZNoteDb.TABLE_BLOCKS}
        WHERE deleted = 1 AND type_id != ?
        ORDER BY deleted_at DESC
        """.trimIndent(),
        arrayOf(NoteStore.TYPE_DEF_TYPE_ID),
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
        SELECT p.block_id, p.key, p.deleted_at FROM ${ZNoteDb.TABLE_PROPERTIES} p
        JOIN ${ZNoteDb.TABLE_BLOCKS} b ON b.id = p.block_id AND b.deleted = 0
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
internal fun NoteStore.detailTypeId(blockId: String): String? =
    writable.rawQuery(
        "SELECT type_id FROM ${ZNoteDb.TABLE_BLOCKS} WHERE id = ?",
        arrayOf(blockId),
    ).use { c -> if (c.moveToFirst()) c.getString(0) else null }

