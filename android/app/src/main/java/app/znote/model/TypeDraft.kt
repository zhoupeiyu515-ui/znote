package app.znote.model

/**
 * 类型管理的**判定规则** —— **T-P0-05**（S09 类型管理写操作）。
 *
 * ## 为什么把规则抽成纯函数
 *
 * UI 渲染在 JVM 上没法断言，而这几条规则都是**用户直接看得见 / 直接踩得到**的：
 * - `type_id` 填中文 → 必须给明确错误，而不是写出一个解码不回来的类型；
 * - 排序上移 / 下移 → 边界（已在首 / 已在尾）不能把列表弄乱；
 * - 删除类型 → 「该类型下的 N 条条目不会消失」里的 N 必须是**真实计数**。
 *
 * 规则若只写在 `NoteStore` / `TypesScreen` 里 → 要 SQLite / 要 Compose 才能跑 = 断言不了；
 * 抽成纯函数后，「规则改错」会让单测变红（与 `DefaultTypePatches` / `PlanText` 同一套路）。
 *
 * ## 三条硬约束
 *
 * ① **type_id 走 [TypeDefCodec.isValidIdentifier]** —— ASCII only（`[A-Za-z0-9_-]{1,64}`）。
 *    中文**只能作 label**（显示名）：`TypeDefCodec.validate` 对 `typeId` 同样要求
 *    ASCII 标识符，中文 type_id 会让**整个类型解码失败** → 类型从注册表消失。
 * ② **新类型带最小出厂属性集**（`title` + `body`）→ 建完立刻能用（能捕获、能渲染详情页），
 *    不是空壳（理由见 [newTypeDef]）。
 * ③ **删除类型只数条目、不写条目**（决策①）—— 见 [deleteImpact]。
 */
object TypeDraft {

    // ------------------------------------------------------------ type_id 校验

    /**
     * type_id 的校验结果 —— **三态**（合法 / 空 / 非法），不是布尔。
     *
     * ⚠️ **空与非法要分开说**：空 = 「还没填」（可以继续填）；非法 = 「填了但不能用」
     *    （要告诉用户哪里不对）。两者混成一个布尔 → 用户不知道该改什么。
     */
    sealed interface IdCheck {

        /** 合法。 */
        data object Ok : IdCheck

        /** 空 —— 还没填。 */
        data object Blank : IdCheck

        /** 非法 —— 附可读的说明。 */
        data class Invalid(val reason: String) : IdCheck
    }

    /**
     * 校验 type_id。
     *
     * 规则**直接引用** [TypeDefCodec.isValidIdentifier]（不复制一份）——
     * 复制就会漂移：编解码器哪天放宽了字符集，这里还按旧规则拦。
     */
    fun checkTypeId(raw: String): IdCheck {
        val id = raw.trim()
        if (id.isEmpty()) return IdCheck.Blank
        if (!TypeDefCodec.isValidIdentifier(id)) {
            return IdCheck.Invalid(
                "type_id 只能用英文字母、数字、下划线或连字符（1–64 个字符）；" +
                    "中文只能作类型名",
            )
        }
        return IdCheck.Ok
    }

    /** type_id 是否可用（[checkTypeId] 的布尔简写）。 */
    fun isValidTypeId(raw: String): Boolean = checkTypeId(raw) is IdCheck.Ok

    // ------------------------------------------------------------ 新建类型

    /**
     * 新类型的**最小出厂属性集** —— `title`（标题）+ `body`（正文）。
     *
     * ⚠️ **为什么不是空壳**（决策③）：S10 类型编辑屏不在本轮范围 → 新类型建出来后
     *    **没有 UI 能给它加属性**。空壳类型 = 「立刻生效」名不副实（捕获进去没有属性可填、
     *    详情页没有属性区可渲染）。`title` / `body` 与默认类型**同源**
     *    （同 key、同 `ui_hint`）→ 新类型与 `type:todo` 的行为一致。
     *
     * ⚠️ **属性 key 硬编码在这里是安全的** —— `title` / `body` 是**出厂约定的属性 key**
     *    （与 `NoteStore.defaultTypeDef` 同一份），不是业务判定。
     */
    val minimalProps: List<PropDef> = listOf(
        PropDef(
            key = "title",
            label = "标题",
            valueType = ValueType.TEXT,
            values = emptyList(),
            required = false,
            writer = Writer.USER,
            uiHint = UiHint.TITLE,
            defaultValue = null,
            maxLen = 8192,
        ),
        PropDef(
            key = "body",
            label = "正文",
            valueType = ValueType.TEXT,
            values = emptyList(),
            required = false,
            writer = Writer.USER,
            uiHint = UiHint.BODY,
            defaultValue = null,
            maxLen = 8192,
        ),
    )

    /**
     * 新类型的 `schema_version` —— **1**。
     *
     * ⚠️ `schema_version` 是**类型定义自身的版本号**（`core-model::typedef`），不是 App 版本：
     *    新建的类型是「第 1 版定义」→ 1。出厂 `type:todo` 是 3（它经过 V2.25/V2.46/V2.47 三轮补丁）。
     */
    const val NEW_SCHEMA_VERSION = 1

    /**
     * 造一个新类型的定义。
     *
     * ⚠️ **label 兜底用 type_id** —— 中文名允许为空（用户还没起名），
     *    但类型不能没有显示名 → 空则回落成 type_id（与 `TypesScreen` 的展示回落一致）。
     *
     * @param typeId 已通过 [checkTypeId] 校验的 ASCII 标识符。
     * @param label 显示名（可空 → 回落成 type_id）。
     */
    fun newTypeDef(typeId: String, label: String): TypeDef = TypeDef(
        typeId = typeId,
        label = label.trim().ifEmpty { typeId },
        icon = null,
        props = minimalProps,
        // ⚠️ 无默认值 —— 新类型没有 `status` 这类枚举属性 → 默认值表必须为空
        //    （`TypeDef.validate` 会拒绝「默认值引用未声明的属性」）。
        defaults = emptyMap(),
        // ⚠️ 主排序键 = `body` 升序 —— 与默认类型同源（属性集里确实有 `body`）。
        sortSpec = SortSpec(primary = SortKey("body", Dir.ASC), fallback = null),
        schemaVersion = NEW_SCHEMA_VERSION,
    )

    /**
     * 新类型的**扁平条目**（写入库里的形态）。
     *
     * ⚠️ **必须走 [TypeDefCodec.encode]** —— 不手写扁平键 → 与解码器逐键对齐，
     *    不会出现「写进去解不出来」。
     */
    fun newTypeEntries(typeId: String, label: String): List<Pair<String, Value>> =
        TypeDefCodec.encode(newTypeDef(typeId, label))

    // ------------------------------------------------------------ 删除影响（只数不写）

    /**
     * 删除一个类型的影响面 —— **只数，不写**（决策①）。
     *
     * @param itemCount 该类型下**存活**的条目数（调用方给）。
     * @param typeLabel 该类型的显示名（用于文案）。
     */
    data class DeleteImpact(val itemCount: Int, val typeLabel: String) {

        /** 删除确认框的正文（原型 `index.html:3224-3233` 的语义）。 */
        fun confirmBody(): String = buildString {
            append("类型定义会从 type_def 移除。")
            if (itemCount > 0) {
                append("\n\n该类型下的 ")
                append(itemCount)
                append(" 条条目不会消失 —— 内容保留，仍可搜索与查看。")
            }
            append("\n\n删除类型 ≠ 删除条目（删除条目走回收站）。")
        }
    }

    /**
     * 算删除影响面。
     *
     * ⚠️ **只数不写**：`itemCount` 只是给用户看的一句话里的一个数字；
     *    删除类型**不碰任何条目的 `type_id` / `status`**（决策① —— 理由见交付说明）。
     */
    fun deleteImpact(itemCount: Int, typeLabel: String): DeleteImpact =
        DeleteImpact(itemCount = itemCount, typeLabel = typeLabel)

    // ------------------------------------------------------------ 本机排序

    /**
     * 按**本机顺序**重排类型 id。
     *
     * 规则与今日屏的 `PlanText.order` 同口径（原型 `index.html:3189-3196` 的 `orderedTypes`）：
     * ① 顺序表里有的 → 按顺序表；
     * ② 顺序表里没有的（新类型 / 上轮遗留）→ 按传入顺序**追加在后**；
     * ③ 顺序表里指向已不存在类型的 id → **静默丢弃**（那个类型被删了）。
     *
     * @param order 本机顺序表（type_id 列表）。
     * @param typeIds 当前全部类型 id（按定义序）。
     */
    fun order(order: List<String>, typeIds: List<String>): List<String> {
        if (typeIds.isEmpty()) return emptyList()
        val present = typeIds.toSet()
        val out = ArrayList<String>(typeIds.size)
        val used = HashSet<String>(typeIds.size)
        for (id in order) {
            // ③ 已删除的 id 不在 present 里 → 跳过；重复 id 靠 used 挡掉
            if (id !in present) continue
            if (used.add(id)) out += id
        }
        // ② 不在顺序表里的，保持**传入顺序**
        for (id in typeIds) {
            if (used.add(id)) out += id
        }
        return out
    }

    /**
     * 上移 / 下移一个类型 —— 返回**新的完整顺序**（type_id 列表）。
     *
     * ⚠️ **边界不报错，返回原顺序**：已经在首 / 已在尾时，调用方据此禁用按钮
     *    （原型 `index.html:3206-3207` 是 `disabled`，不是「点了没反应」）。
     *
     * @param order 当前显示顺序（type_id 列表）。
     * @param typeId 要移动的类型 id。
     * @param delta `-1` = 上移，`+1` = 下移。
     */
    fun move(order: List<String>, typeId: String, delta: Int): List<String> {
        val list = order.toMutableList()
        val i = list.indexOfFirst { it == typeId }
        if (i < 0) return order
        val j = i + delta
        if (j < 0 || j >= list.size) return order
        val moved = list.removeAt(i)
        list.add(j, moved)
        return list
    }
}
