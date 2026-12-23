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
import app.znote.model.validate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import uniffi.znote_core_bridge.remainingVisibilityDays

/** 条目的摘要 —— 列表视图用。 */
data class BlockSummary(
    val id: String,
    val typeId: String,
    /**
     * 文本内容。
     *
     * ⚠️ 这是**正文**（`ui_hint = Body` 的 `body` 属性），**不是标题**。
     *    标题是独立属性 `title`（`ui_hint = Title`），见 [BlockSummary.title]。
     */
    val body: String,
    val status: String?,
    val updatedAt: Long,
    /**
     * 条目标题（`ui_hint = Title` 的 `title` 属性）—— **T-P0-25**。
     *
     * ⚠️ **旧数据没有这个属性** → 回落规则见 [NoteStore.detail]：
     *    `title` 为空时用 `body` 首行顶上（详见 `docs/TASKS.md` T-P0-25 的验收列）。
     *    回落只发生在**读取侧**；落盘侧仍写 `title` 属性本身（不写库列 —— D31）。
     */
    val title: String = "",
)

/** 条目的详情。 */
data class BlockDetail(
    val id: String,
    val typeId: String,
    /** 正文（`ui_hint = Body` 的 `body` 属性）。 */
    val body: String,
    val status: String?,
    val tags: List<String>,
    val due: String?,
    val createdAt: Long,
    val updatedAt: Long,
    /**
     * 条目标题（`ui_hint = Title` 的 `title` 属性）—— **T-P0-25**。
     *
     * ⚠️ 旧数据无此属性 → 读取侧回落（见 [NoteStore.detail]）。
     */
    val title: String = "",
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
class NoteStore(internal val db: ZNoteDb) {

    internal val writable = db.writableDatabase

    /**
     * 后台任务作用域 —— **应用级**（跟着 [db] 的生命周期，不绑定任何界面）。
     *
     * ⚠️ **为什么不绑界面生命周期**：后台索引重建不该因为用户切走界面就被取消
     *    （重建到一半取消 → 索引永远不完整 → 下次启动还要重来）。
     *    `SupervisorJob` 保证单个子任务失败**不会**连带取消其它任务。
     */
    internal val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * 本地 lamport 时钟 —— **规则在 Rust**（[LamportClock]）。
     *
     * ⚠️ 阶段 A 曾用**墙钟毫秒**冒充 lamport。阶段 B 起改用逻辑时钟：
     *    属性级撤销要求「恢复的 lamport **严格大于**删除的 lamport」
     *    （`SPEC-core-model.md` §3.6.3 / §3.6.5）→ 墙钟做不到
     *    （同毫秒平手 / 时钟回拨 → **撤销失效**）。
     */
    internal val lamport = LamportClock(readMaxLamport())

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

    /**
     * 类型注册表 —— **并发访问**：主线程（类型管理写入）与 IO 线程（列表/搜索/视图求值）
     * 都会读它。用 [ConcurrentHashMap] 而不是 `mutableMapOf`：单次 get/put/遍历线程安全，
     * 迭代不会抛 `ConcurrentModificationException`。
     *
     * ⚠️ 复合的「读-改-写」仍要互斥 → 类型修改方法与 [loadTypes] 标了 `@Synchronized`。
     */
    internal val types = ConcurrentHashMap<String, TypeDef>()

    /** 载入全部类型定义（`type:*` 块）。 */
    @Synchronized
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
    @Synchronized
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

    // ------------------------------------------------- 类型定义的写操作（T-P0-05）

    /**
     * 新建一个类型 —— 写入 `type:<typeId>` 块 + 最小出厂属性集。
     *
     * ## 幂等
     *
     * 同一个 `typeId` **重复调用不产生副作用**：已存在（且未删）时直接返回 `false`，
     * **一个键都不写**（与 [migrateDefaultType] 的「已是目标形态 → 连事务都不开」同一道保险）。
     * ⚠️ **已删的类型**（块级墓碑）**不算存在** → 允许重建：块级墓碑 + 普通写入是
     *    **同一层级** → LWW → **再写一次即复活**（`SPEC-core-model.md` §3.6.3 / §3.6.5）。
     *
     * ## 事务边界
     *
     * **整个类型定义在一个事务里写** —— 与 [migrateDefaultType] 同理：
     * `label` / `schema_version` / `sort` 段 / `prop` 段都是**解码必填字段**
     * （`TypeDefCodec` 缺任一个 → 整个类型解码失败 → **类型从注册表消失**）。
     * 逐键裸写时进程在两个必填键之间被杀 → 老库留下半截定义 → 下次启动这个类型读不出来。
     * 事务保证「要么全写进去，要么什么都没写」。
     *
     * ## 只改明确键
     *
     * 只写这个新类型自己的 `type:<typeId>` 块 —— **不碰任何其它块**（尤其不碰条目）。
     *
     * ## 注册表同步
     *
     * 写完**同步 `types` 注册表**（[loadTypes] 的同等路径）→ 类型**立即**出现在类型列表，
     * 不需要重启 App（验收 A1）。
     *
     * @param typeId ASCII 标识符（`[A-Za-z0-9_-]{1,64}`）—— 校验走
     *   [app.znote.model.TypeDefCodec.isValidIdentifier]，**中文只能作 label**。
     * @param label 显示名（可空 → 回落成 type_id）。
     * @return 是否真的建了（`false` = 已存在或 typeId 非法）。
     */
    @Synchronized
    fun createType(typeId: String, label: String): Boolean {
        // ⚠️ **先校验再落库** —— 非法 type_id 写进去 = 一个解不回来的类型（解码失败 → 从注册表消失）。
        if (!TypeDefCodec.isValidIdentifier(typeId)) return false
        val blockId = typeBlockId(typeId)

        // ---- 幂等：已存在（未删）→ 一个键都不写 ----
        // ⚠️ 查「未删」而不是「存在」→ 已删的类型允许重建（块级墓碑 + 写入 = 同层级 → LWW 复活）。
        if (typeExists(blockId)) return false

        val now = System.currentTimeMillis()
        // ⚠️ **块的写入用 CONFLICT_IGNORE**：已删的块行仍在（墓碑保留），
        //    REPLACE 会把整行删掉重插 → 墓碑连同 `deleted_lamport` 一起消失（D14）。
        //    IGNORE 命中已删的行 → 下面 `restoreBlock` 把它翻回存活。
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

        val entries = TypeDraft.newTypeEntries(typeId, label)
        writable.beginTransaction()
        try {
            for ((key, value) in entries) {
                putProperty(blockId, key, value, now)
            }
            writable.setTransactionSuccessful()
        } finally {
            writable.endTransaction()
        }

        // ⚠️ **复活已删的块**（如果这个 type_id 之前被删过）——
        //    块级墓碑 + 属性写入是同一层级 → 墓碑会被写入清掉（`putProperty` 里 `deleted = 0`），
        //    但**块行自己的 `deleted` 标记**要显式翻回。
        restoreBlock(blockId)

        // 重新载入 → `types` 里的定义与库里一致（类型立即可见，验收 A1）
        loadTypes()
        return true
    }

    /**
     * 删除一个类型 —— **写块级墓碑**（决策①）。
     *
     * ## 绝不物理删除
     *
     * 只对 `type:<typeId>` 块写 `deleted = 1`（[deleteBlock] 的语义）——
     * 墓碑永远保留（D14 / `CLAUDE.md` §7.2）→ **可撤销**（[restoreType]）。
     *
     * ## 不碰条目（决策①）
     *
     * 该类型下的条目 `type_id` **不动**、`status` **不动** → 条目还在、内容保留。
     * ⚠️ **不做「条目落到收集箱」**：那要改每条目的 `type_id` + `status`，
     *    而条目是历史数据、类型定义可恢复 → 两者**无法同步恢复**；
     *    「删除类型」与「迁移条目」是两件事。
     *
     * ## 幂等
     *
     * 已删的类型再删一次 → `false`（块级墓碑已写过了，不再写第二遍）。
     *
     * @return 是否真的删了（`false` = 不存在 / 已删 / 是出厂默认类型）。
     */
    @Synchronized
    fun deleteType(typeId: String): Boolean {
        // ⚠️ **出厂默认类型不可删** —— 它是捕获的固定落点（`capture` 默认 `typeId = todo`）
        //    与「待整理」的数据源（`status == inbox` 挂在 `type:todo` 上）。
        //    删了它 = 捕获功能直接坏掉（捕获时找不到类型定义 → 属性写不进去）。
        if (typeId == DEFAULT_TYPE_ID) return false
        if (!TypeDefCodec.isValidIdentifier(typeId)) return false
        val blockId = typeBlockId(typeId)
        // ⚠️ **幂等**：已删（块级墓碑已写）→ 不重复写
        if (!typeExists(blockId)) return false
        val ok = deleteBlock(blockId)
        if (ok) loadTypes()
        return ok
    }

    /**
     * 恢复一个类型 —— **翻转块级状态**（§3.6.5）。
     *
     * ⚠️ **不是「重新写一遍定义」** —— 那会覆盖用户在类型存活期间的任何改动
     *    （虽然本轮没有编辑 UI，但语义上必须对）。
     * ⚠️ `deleted_lamport` **必须大于删除时的值** → 逻辑时钟保证（§3.6.3 的大者胜）。
     *
     * ## 幂等
     *
     * 恢复一个**没被删**的类型 → `false`（不重复翻转状态）。
     *
     * @return 是否真的恢复了。
     */
    @Synchronized
    fun restoreType(typeId: String): Boolean {
        if (!TypeDefCodec.isValidIdentifier(typeId)) return false
        val blockId = typeBlockId(typeId)
        val ok = restoreBlock(blockId)
        if (ok) loadTypes()
        return ok
    }

    /**
     * 修改一个类型的显示名（V2.70）。
     *
     * 走 [TypeDefCodec.encode] **整份重写**（键值确定、幂等），不动属性 / 默认值 / schema_version。
     * @return false = 类型不存在 / 新名为空 / 与原名相同（幂等，不写库）。
     */
    @Synchronized
    fun renameType(typeId: String, newLabel: String): Boolean {
        val label = newLabel.trim()
        if (label.isEmpty()) return false
        val def = types[typeId] ?: return false
        if (def.label == label) return false
        return writeTypeDef(def.copy(label = label))
    }

    /**
     * 给一个类型**新增一个属性**（V2.70 · S10 类型编辑的最小落点）。
     *
     * ⚠️ 校验：`key` 必须是合法标识符（与 type_id 同规则：ASCII `[A-Za-z0-9_-]{1,64}`）
     *    且不与现有属性重复（重复 = 静默覆盖别人的属性，必须挡住）。
     * ⚠️ 只**新增**、不删除 / 不改名已有属性 —— 删除属性要写属性级墓碑、并牵动条目里的
     *    既有值，属于另一个量级的事（不做半吊子）。
     */
    @Synchronized
    fun addTypeProp(typeId: String, prop: PropDef): Boolean {
        val def = types[typeId] ?: return false
        if (!TypeDefCodec.isValidIdentifier(prop.key)) return false
        if (def.props.any { it.key == prop.key }) return false
        return writeTypeDef(def.copy(props = def.props + prop))
    }

    /**
     * 修改一个已有属性的**显示名（label）**（V2.71）。
     *
     * ⚠️ **只改 label** —— 不改 `key`（条目里的值按 key 存，改了就失联）、
     *    不改 `value_type`（已有值的类型会打架）。
     * @return false = 类型 / 属性不存在、新名称为空、或与原名称相同（幂等，不写库）。
     */
    @Synchronized
    fun renameTypeProp(typeId: String, propKey: String, newLabel: String): Boolean {
        val def = types[typeId] ?: return false
        val label = newLabel.trim()
        if (label.isEmpty()) return false
        val current = def.props.firstOrNull { it.key == propKey } ?: return false
        if (current.label == label) return false
        val next = def.props.map { if (it.key == propKey) it.copy(label = label) else it }
        return writeTypeDef(def.copy(props = next))
    }

    /**
     * 从类型定义里**删除一个属性**（V2.71）。
     *
     * - 写**属性级墓碑**（`prop/<key>` 及 `prop/<key>/…` 的全部现存扁平键 + `default/<key>`）——
     *   （注：这里不能写 Slash-Star，Kotlin 的块注释可嵌套，会开一个嵌套注释使整份文件解析失败。）
     *   不是物理删除（墓碑保留，D14）。
     * - 条目里该属性已有的值**不动**（只是该属性不再属于类型 → 详情页不再渲染它）。
     * - ⚠️ `default/<key>` 必须一起墓碑：否则 decode 后 `defaults` 引用了未声明的属性 →
     *   `TypeDef.validate()` 抛错 → **整个类型解码失败从注册表消失**。
     *
     * @return 是否真的删掉了（`false` = 类型 / 属性不存在，或删完 decode 没生效）。
     */
    @Synchronized
    fun removeTypeProp(typeId: String, propKey: String): Boolean {
        val def = types[typeId] ?: return false
        if (def.props.none { it.key == propKey }) return false
        val blockId = typeBlockId(typeId)
        if (!typeExists(blockId)) return false
        val prefix = "prop/$propKey"
        val keys = blockProperties(blockId).map { it.first }.filter {
            it == prefix || it.startsWith("$prefix/") || it == "default/$propKey"
        }
        for (k in keys) deleteProperty(blockId, k)
        loadTypes()
        return types[typeId]?.props?.none { it.key == propKey } == true
    }

    /**
     * 用一份**完整的新定义**替换已有类型（V2.114 · 设计稿 15 属性编辑）。
     *
     * 用于改属性值类型 / 枚举选项（由 `PropEditing.withValueType` / `withEnumOptions` 算出新定义）。
     *
     * ⚠️ 只写 `encode(newDef)` 不够：旧定义里**被删掉的扁平键**（被删掉的枚举选项
     *    `prop/<key>/values/<v>/…` 这些子键、被清空的 values）还留在库里 → 解码时会被**读回来**
     *    → 把 ENUM 改成别的类型时 `validate()` 报「带枚举选项的属性其值类型必须是 Enum」
     *    → 整个类型从注册表消失。所以先把 `oldKeys - newKeys` 逐个写墓碑（deleteProperty）。
     *
     * @return false = 类型不存在 / 新定义不自洽（validate 失败）/ 写入失败。
     */
    @Synchronized
    fun replaceTypeDef(newDef: TypeDef): Boolean {
        val old = types[newDef.typeId] ?: return false
        try {
            newDef.validate()
        } catch (_: Exception) {
            return false
        }
        val blockId = typeBlockId(newDef.typeId)
        if (!typeExists(blockId)) return false
        val oldKeys = TypeDefCodec.encode(old).map { it.first }.toSet()
        val newKeys = TypeDefCodec.encode(newDef).map { it.first }.toSet()
        for (key in oldKeys - newKeys) deleteProperty(blockId, key)
        return writeTypeDef(newDef)
    }

    /**
     * 把一个 [TypeDef] 整份写回它的 `type:<id>` 块（[TypeDefCodec.encode] 的扁平条目逐键
     * `putProperty` → lamport 递增、墓碑清零），随后 [loadTypes] 让注册表与库一致。
     */
    private fun writeTypeDef(def: TypeDef): Boolean {
        val blockId = typeBlockId(def.typeId)
        if (!typeExists(blockId)) return false
        val now = System.currentTimeMillis()
        val entries = TypeDefCodec.encode(def)
        writable.beginTransaction()
        try {
            for ((key, value) in entries) putProperty(blockId, key, value, now)
            writable.setTransactionSuccessful()
        } finally {
            writable.endTransaction()
        }
        loadTypes()
        return true
    }

    /** 类型的块 id —— `type:<typeId>`。 */
    internal fun typeBlockId(typeId: String): String = "type:$typeId"

    /** 该类型的块**是否存在且未删**（幂等判据）。 */
    private fun typeExists(blockId: String): Boolean = writable.rawQuery(
        "SELECT 1 FROM $TABLE_BLOCKS WHERE id = ? AND deleted = 0",
        arrayOf(blockId),
    ).use { c -> c.moveToFirst() }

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
     *
     * ## V2.46 的补丁（T-P0-25：标题属性）
     *
     * ① 补 `prop/title/...`（新属性：`label` / `value_type` / `ui_hint` / `required` / `max_len`）；
     * ② 把 `prop/body/ui_hint` 从 `Title` 改成 `Body`（正文区）。
     *
     * ## V2.47 的补丁（T-P0-08：今日屏三属性）
     *
     * ④ 补 `prop/plan/…` / `prop/est/…` / `prop/prio/…`（含 Enum 的 `values/<字面量>/…` 扁平键）。
     *    键值**不在本文件里写死** —— 由 `DefaultTypePatches` 从 [app.znote.model.PlanProps] 编码得出
     *    → 与新建库（[defaultTypeDef]）同源，两处不可能漂移。
     *
     * ⚠️ **幂等**：补丁规则本体是 `DefaultTypePatches`（纯函数）→ 已是目标形态时差异集为空，
     *    这里**连事务都不开**（第二道保险）。
     * ⚠️ **不覆盖用户改动**：只补**缺失**的键；`body` 的 `label` / `required` / `max_len`
     *    一律不碰（用户可能改过名字或必填性）。
     */
    private fun migrateDefaultType() {
        val blockId = "type:$DEFAULT_TYPE_ID"
        if (!types.containsKey(DEFAULT_TYPE_ID)) return
        val now = System.currentTimeMillis()

        // ---- 第一步：算出「库现状 → 目标形态」的**差异**（规则本体是纯函数 → 可 JVM 单测）----
        // ⚠️ `readTypeEntries` 已排除属性级墓碑 → 墓碑行算「不存在」，会被补丁（重新写入）复活。
        val existing = readTypeEntries(blockId) ?: return
        val before = existing.toMap()
        val toWrite = DefaultTypePatches.apply(existing)
            .filter { (key, value) -> before[key] != value }
        // ⚠️ **已是目标形态 → 一个键都不写、连事务都不开**（幂等的第一道保险）
        if (toWrite.isEmpty()) return

        // ---- 第二步：一个事务写完全部差异 ----
        // ⚠️ **必须事务包裹**：`prop/title/label` 与 `prop/title/value_type` 是**解码必填字段**
        //    （`TypeDefCodec` 缺任一个 → 整个 `type:todo` 解码失败 → 类型从注册表消失）。
        //    若逐键裸写，进程在两个必填键之间被杀 → 老库留下半截定义 → 下次启动整个类型读不出来。
        //    事务保证「要么全写进去，要么什么都没写」。
        writable.beginTransaction()
        try {
            for ((key, value) in toWrite) {
                putProperty(blockId, key, value, now)
            }
            writable.setTransactionSuccessful()
        } finally {
            writable.endTransaction()
        }

        // 重新载入 → `types` 里的定义与库里一致
        loadTypes()
    }

    /**
     * 取文本的**首行** —— 标题回落规则的核心（T-P0-25）。
     *
     * ⚠️ 规则本体在 [app.znote.model.Titles]（纯函数 → 可 JVM 单测）；
     *    这里只是转发，避免数据层与 model 层各写一份。
     */
    internal fun firstLine(text: String): String = app.znote.model.Titles.firstLine(text)

    /**
     * 默认类型定义 —— `type:todo`。
     *
     * 与 `docs/SPEC-core-model.md` §1.4 的示例同构。
     * **只保留用得到的属性**：标题（Title）、正文（Body）、状态（Enum）、标签、截止，
     * 外加今日屏的三个（`plan` / `est` / `prio` —— 定义在 [app.znote.model.PlanProps]，
     * 与迁移补丁同源）与可持有 `Ref` 的 `source`（定义在 [app.znote.model.SourceProps]，
     * 与迁移补丁同源 —— **反向链接的数据基础**）。
     *
     * ⚠️ **标题与正文是两个属性**（T-P0-25）：
     *    `title` 是 `ui_hint = Title` 的**标题区**，`body` 是 `ui_hint = Body` 的**正文区**
     *    （`docs/SPEC-editor.md` §3.1 的五区骨架）。
     *    ⚠️ 此前 `body` 自己是 `Title` hint → 只有一个区，标题与正文挤在同一段里。
     */
    private fun defaultTypeDef(): TypeDef = TypeDef(
        typeId = DEFAULT_TYPE_ID,
        label = "待办",
        icon = null,
        props = listOf(
            PropDef(
                key = "title", label = "标题", valueType = ValueType.TEXT,
                values = emptyList(), required = false, writer = app.znote.model.Writer.USER,
                uiHint = app.znote.model.UiHint.TITLE, defaultValue = null, maxLen = 8192,
            ),
            PropDef(
                key = "body", label = "正文", valueType = ValueType.TEXT,
                values = emptyList(), required = false, writer = app.znote.model.Writer.USER,
                uiHint = app.znote.model.UiHint.BODY, defaultValue = null, maxLen = 8192,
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
        ) + app.znote.model.PlanProps.all   // plan / est / prio（T-P0-08，见 PlanProps）
            + app.znote.model.SourceProps.all,   // source（T-P0-07 · 可持有 Ref 的属性，见 SourceProps）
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
    internal fun queryBlocks(sql: String, args: Array<String>): List<BlockSummary> {
        // ---- 第一步：块元信息（id / type_id / updated_at）
        val meta = mutableListOf<Triple<String, String, Long>>()
        writable.rawQuery(sql, args).use { c ->
            while (c.moveToNext()) {
                meta += Triple(c.getString(0), c.getString(1), c.getLong(2))
            }
        }
        if (meta.isEmpty()) return emptyList()

        // ---- 第二步：一次拿回全部 body / status / title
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
                WHERE block_id IN ($placeholders) AND key IN ('body','status','title') AND deleted = 0
                """.trimIndent(),
                chunk.toTypedArray(),
            ).use { c ->
                while (c.moveToNext()) {
                    val blockId = c.getString(0)
                    val key = c.getString(1)
                    val v = runCatching { ValueCodec.decode(c.getString(2)) }.getOrNull() ?: continue
                    val text = ValueCodec.asText(v) ?: continue
                    props.getOrPut(blockId) { HashMap(3) }[key] = text
                }
            }
        }

        // ---- 装配
        return meta.map { (id, typeId, updatedAt) ->
            val p = props[id]
            val body = p?.get("body").orEmpty()
            BlockSummary(
                id = id,
                typeId = typeId,
                // ⚠️ **body 缺失 → 空串**（同 `detail` 的 `propertyText(...).orEmpty()`）
                body = body,
                // ⚠️ **status 缺失 → null**（同 `detail` 的 `propertyText(...)`）
                status = p?.get("status"),
                updatedAt = updatedAt,
                // ⚠️ **标题回落**（T-P0-25）：与 `detail` 同一规则 —— `title` 缺失 → 正文首行。
                title = app.znote.model.Titles.fallback(p?.get("title"), body),
            )
        }
    }

    internal fun propertyText(blockId: String, key: String): String? {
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

    internal fun propertyTags(blockId: String, key: String): List<String> {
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

    // ------------------------------------------------------- 反向链接（T-P0-07）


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

        /**
         * 「计划项」要读的属性键（`listPlanItems`）—— 与 [PlanItem] 的字段一一对应。
         *
         * ⚠️ **不是业务列的替代品**：这些仍是 EAV 属性的 key，查询照样走 `properties` 表。
         */
        internal val PLAN_ITEM_KEYS = listOf("title", "body", "status", "due", "est", "prio")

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
