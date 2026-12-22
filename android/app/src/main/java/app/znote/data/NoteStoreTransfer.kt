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
 * 全部块（**含回收站**）—— 供导出用。
 *
 * @param includeTrashed 是否包含已删除的块（D14：默认要含 —— 不含就丢数据）
 * @param typeFilter 只导出某个类型（`null` = 全部）
 */
internal fun NoteStore.allBlocksForExport(
    includeTrashed: Boolean = true,
    typeFilter: String? = null,
): List<ExportBlock> {
    val out = mutableListOf<ExportBlock>()
    val where = buildString {
        append(" WHERE type_id != ?")
        if (!includeTrashed) append(" AND deleted = 0")
        if (typeFilter != null) append(" AND type_id = ?")
    }
    val args = mutableListOf<String>(NoteStore.TYPE_DEF_TYPE_ID)
    if (typeFilter != null) args.add(typeFilter)
    writable.rawQuery(
        """
        SELECT id, type_id, created_at, updated_at,
               deleted, deleted_at, deleted_lamport, deleted_device, deleted_instance
        FROM ${ZNoteDb.TABLE_BLOCKS}$where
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
internal fun NoteStore.allTypesForExport(): List<TypeDef> = types.values.sortedBy { it.typeId }

/**
 * 只读算出这份归档的导入判定（**不写任何东西**）—— 供导入前的预览（D65）。
 *
 * ⚠️ 与 [importArchive] 用的是**同一个**判定函数 → 预览里说的「将新增 N 条」
 *    就是真写进去的 N 条（除非两次之间有别的写入）。
 */
internal fun NoteStore.planImport(archive: ImportArchive): ImportPlan.Plan = ImportPlan.plan(
    archive = archive,
    existingTypeIds = existingTypeIds(),
    existingBlockIds = existingBlockIds(archive.blocks.map { it.id }),
)

/**
 * 把一份**已解析的导入归档**写进本地库（**D65**：只增不改 / skip-if-exists）。
 *
 * ## 判定
 *
 * 合并判定在 [ImportPlan]（纯函数，可 JVM 单测）—— 这里只负责**按判定结果落库**：
 * - 类型：`type_id` 本地不存在 → 写入完整定义（`type:<id>` 块 + 扁平属性）；
 * - 块：`id` 本地不存在（**含已删除的块也算存在**）→ 插入；已存在 → 整块跳过；
 * - 引用的 `type_id` 既不在文件里也不在本地 → 跳过该块并计数。
 *
 * ## 事务边界
 *
 * **整份导入在一个事务里**（`beginTransaction` / `setTransactionSuccessful`）——
 * 中途失败整份回滚，不留「导了一半」的半截归档（半截类型定义 = 整个类型解码不出来）。
 *
 * ## lamport 与版本元信息
 *
 * 导出格式里**没有**属性级的 `lamport` / `device_id` / `instance`（只有墓碑有 meta）→
 * 写属性行时由本机补：`lamport.next()` + [NoteStore.LOCAL_DEVICE_ID] / [NoteStore.LOCAL_INSTANCE] + 当前时间。
 * 块的 `created_at` / `updated_at` / 块级墓碑 5 字段、属性级墓碑的 4 个 meta 字段
 * **按文件原样写入** —— 它们是导出时那台设备的仲裁依据，改了就错了。
 * 写入前把时钟 `observe` 到导入数据里的最大 `deleted_lamport` → 本机之后的新写入
 * 严格排在导入的墓碑之后（§3.6.3 的大者胜）。
 *
 * ## 为什么每块写完都 `reindex`
 *
 * 检索索引是派生数据；不重建的话导入的条目**搜不到**（检索是 P0 能力，§11.1）。
 *
 * @param archive `ExportBridge.parseImport` 的产物
 * @returns 新增 / 跳过的计数（**只含数字**，可安全进日志）
 */
internal fun NoteStore.importArchive(archive: ImportArchive): ImportResult {
    val plan = planImport(archive)

    // ⚠️ **先把时钟抬到导入数据里最大的 deleted_lamport 之上** —— 否则本机之后写这个块 /
    //    属性的 lamport 会输给导入进来的墓碑（§3.6.3：`(lamport, device, instance)` 大者胜）
    //    → 用户改不动刚导入的条目。
    var maxSeenDeleted = 0L
    for (block in archive.blocks) {
        if (block.deletedLamport > maxSeenDeleted) maxSeenDeleted = block.deletedLamport
        for (t in block.propertyTombstones.values) {
            if (t.deletedLamport > maxSeenDeleted) maxSeenDeleted = t.deletedLamport
        }
    }
    lamport.observe(maxSeenDeleted)

    if (plan.typesToAdd.isEmpty() && plan.blocksToAdd.isEmpty()) {
        // 没有可写的 —— **连事务都不开**（幂等：第二次导入同一个文件走这条）
        return ImportResult(
            addedTypes = 0,
            addedBlocks = 0,
            skippedBlocks = plan.skippedBlocks,
            missingTypeBlocks = plan.missingTypeBlocks,
        )
    }

    val now = System.currentTimeMillis()
    var addedTypes = 0
    var addedBlocks = 0
    writable.beginTransaction()
    try {
        for (def in plan.typesToAdd) {
            if (writeImportedType(def, now)) addedTypes++
        }
        // ⚠️ **reindex 需要类型定义**（检索索引范围由 `ui_hint` / `value_type` 决定）→
        //    在事务里重载注册表（同一连接看得到未提交的行）；事务回滚时
        //    下面的 `finally` 会再载一次把它复原。
        loadTypes()
        for (block in plan.blocksToAdd) {
            if (writeImportedBlock(block, now)) addedBlocks++
        }
        writable.setTransactionSuccessful()
    } finally {
        writable.endTransaction()
        // 让内存里的类型注册表与库一致（无论提交还是回滚）
        loadTypes()
    }
    return ImportResult(
        addedTypes = addedTypes,
        addedBlocks = addedBlocks,
        skippedBlocks = plan.skippedBlocks,
        missingTypeBlocks = plan.missingTypeBlocks,
    )
}

/** 本地**已有**的类型 id（含已删除的类型 —— 只增不改）。 */
internal fun NoteStore.existingTypeIds(): Set<String> {
    val out = mutableSetOf<String>()
    writable.rawQuery(
        "SELECT id FROM ${ZNoteDb.TABLE_BLOCKS} WHERE id LIKE 'type:%'",
        null,
    ).use { c ->
        while (c.moveToNext()) out += c.getString(0).removePrefix("type:")
    }
    return out
}

/**
 * 这些块 id 里**本地已有**的那些（**含已删除的块** —— 墓碑也算存在，D14）。
 *
 * ⚠️ `IN` 的参数个数有上限（`SQLITE_MAX_VARIABLE_NUMBER`）→ 按 500 分批（同 [summariesOf]）。
 */
internal fun NoteStore.existingBlockIds(ids: List<String>): Set<String> {
    if (ids.isEmpty()) return emptySet()
    val out = mutableSetOf<String>()
    ids.chunked(500).forEach { chunk ->
        val placeholders = chunk.joinToString(",") { "?" }
        writable.rawQuery(
            "SELECT id FROM ${ZNoteDb.TABLE_BLOCKS} WHERE id IN ($placeholders)",
            chunk.toTypedArray(),
        ).use { c ->
            while (c.moveToNext()) out += c.getString(0)
        }
    }
    return out
}

/**
 * 写一个导入的类型定义（`type:<id>` 块 + 扁平属性）。
 *
 * ⚠️ **一个键都不覆盖**：块行用 `CONFLICT_IGNORE`，命中已存在行（并发 / 判定与实际之间
 *    有新写入）就**什么都不写**并返回 false。
 */
internal fun NoteStore.writeImportedType(def: TypeDef, now: Long): Boolean {
    val blockId = typeBlockId(def.typeId)
    val rowId = writable.insertWithOnConflict(
        ZNoteDb.TABLE_BLOCKS, null,
        ContentValues().apply {
            put("id", blockId)
            put("type_id", NoteStore.TYPE_DEF_TYPE_ID)
            put("created_at", now)
            put("updated_at", now)
            put("deleted", 0)
            put("deleted_at", 0)
            put("deleted_lamport", 0)
            put("deleted_device", "")
            put("deleted_instance", "")
        },
        android.database.sqlite.SQLiteDatabase.CONFLICT_IGNORE,
    )
    if (rowId == -1L) return false
    // ⚠️ 扁平属性走 `TypeDefCodec.encode`（与 `createType` 同源）——
    //    lamport / device / instance 由 `putProperty` 补（导入格式里没有这些）。
    for ((key, value) in TypeDefCodec.encode(def)) putProperty(blockId, key, value, now)
    return true
}

/**
 * 写一个导入的块：块行（**按文件原样**）+ 存活属性行 + 属性级墓碑行 + 重建检索索引。
 *
 * ⚠️ 块行**不做 `CONFLICT_REPLACE`** —— 判定为「本地不存在」才走到这里，
 *    并发下若已被写入则应「只增不改」地跳过 → 用 `CONFLICT_IGNORE`。
 */
internal fun NoteStore.writeImportedBlock(block: ExportBlock, now: Long): Boolean {
    val rowId = writable.insertWithOnConflict(
        ZNoteDb.TABLE_BLOCKS, null,
        ContentValues().apply {
            put("id", block.id)
            put("type_id", block.typeId)
            put("created_at", block.createdAt)
            put("updated_at", block.updatedAt)
            put("deleted", if (block.deleted) 1 else 0)
            put("deleted_at", block.deletedAt)
            put("deleted_lamport", block.deletedLamport)
            put("deleted_device", block.deletedDevice)
            put("deleted_instance", block.deletedInstance)
        },
        android.database.sqlite.SQLiteDatabase.CONFLICT_IGNORE,
    )
    if (rowId == -1L) return false

    for ((key, value) in block.properties) {
        putImportedProperty(block.id, key, value, now)
    }
    for ((key, tombstone) in block.propertyTombstones) {
        // ⚠️ 同一 key 既在存活属性里又在墓碑里（文件被手改过）→ **以存活属性为准**
        if (block.properties.containsKey(key)) continue
        putImportedTombstone(block.id, key, tombstone, now)
    }
    reindex(block.id)
    return true
}

/**
 * 写一条导入的**存活属性**行。
 *
 * ⚠️ 属性级版本元信息（`lamport` / `device_id` / `instance` / `ts`）**不在导出格式里**
 *    → 由本机补：`lamport.next()` + [NoteStore.LOCAL_DEVICE_ID] / [NoteStore.LOCAL_INSTANCE] + 当前时间。
 */
internal fun NoteStore.putImportedProperty(blockId: String, key: String, value: Value, now: Long) {
    writable.insertWithOnConflict(
        ZNoteDb.TABLE_PROPERTIES, null,
        ContentValues().apply {
            put("block_id", blockId)
            put("key", key)
            put("value", ValueCodec.encode(value))
            put("lamport", lamport.next())
            put("device_id", NoteStore.LOCAL_DEVICE_ID)
            put("instance", NoteStore.LOCAL_INSTANCE)
            put("ts", now)
            put("deleted", 0)
            put("deleted_at", 0)
            put("deleted_lamport", 0)
            put("deleted_device", "")
            put("deleted_instance", "")
        },
        android.database.sqlite.SQLiteDatabase.CONFLICT_IGNORE,
    )
}

/**
 * 写一条导入的**属性级墓碑**行。
 *
 * ⚠️ 墓碑的 4 个 meta 字段**按文件原样写入**（那是导出时那台设备的仲裁依据）；
 *    只有 `lamport` / `device_id` / `instance` / `ts` 是本机补的（导出格式里没有）。
 * ⚠️ `value` 列 NOT NULL，而墓碑行不需要值（读取一律 `deleted = 0` 过滤）→
 *    写一个空文本的合法编码（`{"t":"Text","v":""}`）。
 */
internal fun NoteStore.putImportedTombstone(
    blockId: String,
    key: String,
    tombstone: PropertyTombstone,
    now: Long,
) {
    writable.insertWithOnConflict(
        ZNoteDb.TABLE_PROPERTIES, null,
        ContentValues().apply {
            put("block_id", blockId)
            put("key", key)
            put("value", ValueCodec.encode(Value.Text("")))
            put("lamport", lamport.next())
            put("device_id", NoteStore.LOCAL_DEVICE_ID)
            put("instance", NoteStore.LOCAL_INSTANCE)
            put("ts", now)
            put("deleted", 1)
            put("deleted_at", tombstone.deletedAt)
            put("deleted_lamport", tombstone.deletedLamport)
            put("deleted_device", tombstone.deletedDevice)
            put("deleted_instance", tombstone.deletedInstance)
        },
        android.database.sqlite.SQLiteDatabase.CONFLICT_IGNORE,
    )
}

// ---------------------------------------------------------------- 工具

