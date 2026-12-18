package app.znote.model

/**
 * **`Ref`（引用）的判定规则** —— **T-P0-07**（反向链接）。
 *
 * ## 为什么抽成纯函数
 *
 * 「哪些条目引用了我」是**用户直接看得见**的能力，而 UI 渲染在 JVM 上没法断言。
 * 规则若只写在 `NoteStore` / `BlockDetailScreen` 里 → 要 SQLite / 要 Compose 才能跑
 * = 断言不了。所以规则本体放这里，**纯函数 → 可 JVM 单测**
 * （与 `DefaultTypePatches` / `PlanText` / `Titles` / `DetailSections` 同一套路）。
 *
 * ## 三条硬规则
 *
 * ① **不硬编码属性名** —— 「哪些属性是引用」由**类型定义**决定：
 *    任何 `value_type == Ref` 的属性都算（[refPropKeys]）。
 *    理由：D31「类型即数据」—— 自定义类型可以用**任意属性名**持有 `Ref`；
 *    把 `"source"` 写进查询逻辑 = 把一个业务概念写进存储层（违反 `CLAUDE.md` §1.3.8）。
 *
 * ② **按值的 `t` 字段判类型，不靠字符串包含** ——
 *    `ValueCodec.decode` 按 JSON 的 `t` 字段分派（`{"t":"Ref","v":[...]}`），
 *    因此「是 `Ref` 值」这件事**由类型系统判定**：
 *    一个 `Text("block-id")` 的值哪怕字符串与块 id 一模一样，**也不算引用**。
 *    反过来，一个声明为 `Ref` 的属性若被写成了 `Text`，**也不算引用**。
 *
 * ③ **不存标题快照** —— 来源标题**实时解析**（`SPEC-editor.md` §3.6.3 硬规则①）。
 *    本文件只给出「目标是否存活 + 实时标题」的**判定**，解析由数据层做。
 */
object Refs {

    /**
     * 空值时的文案 —— 与详情页其余属性的空值文案**同值**。
     *
     * ⚠️ **不反向依赖 `ui.DetailSections`** —— `model` 是**下层**，
     *    依赖 `ui` 会把层次倒过来（`CLAUDE.md` §3.2 的分层纪律）。
     *    同值由单测 `空值文案与详情页一致` 钉住 → 两处不会分叉。
     */
    const val UNSET_LABEL = "未设置"

    /**
     * 引用目标**已删除**时的文案（`SPEC-editor.md` §3.6.2 操作④：
     * 「任务侧显示『来源已删除』」）。
     */
    const val DELETED_TARGET_LABEL = "来源已删除"

    /**
     * 引用目标**解析结果** —— **实时解析**，不落库。
     *
     * @param blockId 目标块 id。
     * @param title 目标条目的**当前**标题（已删除 → 空串）。
     * @param alive 目标是否还在（已删 → false）。
     */
    data class RefTarget(
        val blockId: String,
        val title: String,
        val alive: Boolean,
    )

    // ---------------------------------------------------- Ref 属性的识别

    /**
     * 全部类型定义里**声明为 `Ref`** 的属性 key 集合。
     *
     * ⚠️ **不硬编码属性名** —— 出厂的 `"source"` 只是其中一个，
     *    自定义类型的任意 `Ref` 属性同样算数（决策①）。
     *
     * @param typeDefs 已注册的类型定义（全部类型的并集）。
     */
    fun refPropKeys(typeDefs: Collection<TypeDef>): Set<String> {
        val out = LinkedHashSet<String>()
        for (def in typeDefs) {
            for (prop in def.props) {
                if (prop.valueType == ValueType.REF) out += prop.key
            }
        }
        return out
    }

    // ---------------------------------------------------- 值的判定

    /**
     * 该值**是不是 `Ref` 值**。
     *
     * ⚠️ 判据是**值的类型**（`Value.Ref`），不是「字符串里有没有那个 id」——
     *    一个 `Text("01H...")` 哪怕内容与块 id 一模一样，**也不算引用**。
     */
    fun isRefValue(value: Value?): Boolean = value is Value.Ref

    /**
     * 该值引用的**块 id 列表**（非 `Ref` 值 → 空列表）。
     *
     * ⚠️ **空 `Ref` 与非 `Ref` 值都返回空列表** —— 但它们含义不同
     *    （「指向了 0 个」vs「压根不是引用」）→ 判定类型用 [isRefValue]。
     */
    fun refTargets(value: Value?): List<String> =
        (value as? Value.Ref)?.v ?: emptyList()

    /**
     * 该值**是否引用了** `targetId`。
     *
     * @param value 属性值（`null` → false）。
     * @param targetId 被引用的块 id。
     */
    fun references(value: Value?, targetId: String): Boolean {
        if (targetId.isEmpty()) return false
        return refTargets(value).contains(targetId)
    }

    // ---------------------------------------------------- 原始 JSON 入口

    /**
     * 该原始 JSON **是不是一个引用了 `targetId` 的 `Ref` 值**。
     *
     * ⚠️ **「按 `t` 字段判类型」就发生在这里** —— [ValueCodec.decode] 按 JSON 的
     *    `t` 字段分派变体（`{"t":"Ref","v":[...]}` → `Value.Ref`），
     *    所以「是不是 `Ref`」由**类型系统**判定，而不是靠字符串包含。
     *    解码失败（脏数据 / 未知变体）→ **当作不是引用**（不崩、不误判）。
     *
     * ⚠️ **只解码一次** —— 「判类型」与「判是否含目标」共用同一次解码
     *    （解两次 = 每行候选白解一遍）。
     *
     * @param json 库里读到的原始值（`{"t":..,"v":..}`）。
     * @param targetId 被引用的块 id。
     */
    fun jsonReferences(json: String, targetId: String): Boolean {
        val value = runCatching { ValueCodec.decode(json) }.getOrNull() ?: return false
        return isRefValue(value) && references(value, targetId)
    }

    // ---------------------------------------------------- 来源标题的展示

    /**
     * 来源标题的**展示文案** —— **实时解析**的结果，不存快照。
     *
     * | 情形 | 文案 |
     * |---|---|
     * | 没有引用（`null`） | 「未设置」 |
     * | 引用目标**已删除** | 「来源已删除」（`SPEC-editor.md` §3.6.2 操作④） |
     * | 引用目标存活 | 目标的**当前**标题 |
     *
     * @param target 解析结果（`null` = 没有引用）。
     */
    fun displayTitle(target: RefTarget?): String = when {
        target == null -> UNSET_LABEL
        !target.alive -> DELETED_TARGET_LABEL
        else -> target.title
    }

    /**
     * 多个引用目标的**展示文案** —— 逐个解析，用「 · 」分隔。
     *
     * ⚠️ **实时解析**（不存快照）—— 源标题改了，这里跟着变。
     * ⚠️ **目标已删除 → 显示「来源已删除」**（`SPEC-editor.md` §3.6.2 操作④：
     *    「任务侧显示『来源已删除』」）—— 引用还在，但指向的东西没了。
     *
     * @param targets 解析结果（空 → 「未设置」）。
     */
    fun displayTitles(targets: List<RefTarget>): String {
        if (targets.isEmpty()) return UNSET_LABEL
        return targets.joinToString(" · ") { displayTitle(it) }
    }
}
