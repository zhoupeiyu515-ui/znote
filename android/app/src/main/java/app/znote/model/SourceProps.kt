package app.znote.model

/**
 * 「来源」属性的定义 —— **T-P0-07**（反向链接的数据基础）。
 *
 * ## 为什么是**属性**而不是表列
 *
 * `CLAUDE.md` §1.3.8「存储层不认识业务概念」：`source`（来源）是**业务概念**
 * （「这条任务是从哪条条目派生的」），不是存储层概念 → 只能落在 EAV 属性上。
 * 加 `blocks` 表列会让「类型即数据」（D31）失效。
 *
 * ## 一份定义，两处消费
 *
 * [NoteStore.defaultTypeDef]（新库）与 [DefaultTypePatches]（老库补丁）都从这里取
 * PropDef → 补丁写出的键值与新建库写出的键值**逐字节一致**，不可能出现「新库对、老库错」。
 * （与 [PlanProps] 同一套路。）
 *
 * ## 为什么 `value_type` 必须是 `Ref`
 *
 * 反向链接查询**不硬编码属性名** —— 它查「**任何** `value_type == Ref` 的属性」
 * （见 [Refs.refPropKeys]）。若 `source` 不是 `Ref` 类型，它就既不能当引用、
 * 也进不了反向索引 —— 出厂属性必须**自己先合规**。
 *
 * ⚠️ **`ui_hint = Row`** —— 「标签 + 值两列」是详情区的形态
 *    （`SPEC-editor.md` §3.2），与 `due` / `prio` 同类。
 */
object SourceProps {

    /**
     * `source` —— 指向**来源条目**的引用。
     *
     * ⚠️ **`writer = User`** —— 绑定是**用户的动作**（从条目创建任务），
     *    不是系统推导出来的。
     * ⚠️ **不是 `Hidden`** —— 来源要在详情页**显式可见**（`SPEC-editor.md` §3.6.5：
     *    「任务详情页『来源』行（实时解析的标题）→ 跳原条目详情」）。
     * ⚠️ **不存标题快照** —— 这里只声明「这是一个指向块 id 的引用」，
     *    来源标题由**读取侧实时解析**（`SPEC-editor.md` §3.6.3 硬规则①）。
     */
    val source: PropDef = PropDef(
        key = "source",
        label = "来源",
        valueType = ValueType.REF,
        values = emptyList(),
        required = false,
        writer = Writer.USER,
        uiHint = UiHint.ROW,
        defaultValue = null,
        maxLen = null,
    )

    /** 出厂的可持有 `Ref` 的属性（按声明顺序）—— 供 [NoteStore.defaultTypeDef] 追加。 */
    val all: List<PropDef> = listOf(source)
}
