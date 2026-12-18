package app.znote.model

/**
 * 「今日屏」用到的三个属性定义 —— **T-P0-08**。
 *
 * ## 为什么是**属性**而不是表列
 *
 * `CLAUDE.md` §1.3.8「存储层不认识业务概念」：`plan` / `est` / `prio` 是**待办**这个
 * 类型的业务概念，不是存储层概念 → 只能落在 EAV 属性上（`SPEC-core-model.md` §1.2）。
 * 加 `blocks` 表列会让「类型即数据」（D31）失效：换一个 App 版本就无法改这三个字段的形态。
 *
 * ## 一份定义，两处消费
 *
 * [NoteStore.defaultTypeDef]（新库）与 [DefaultTypePatches]（老库补丁）都从这里取 PropDef
 * → 补丁写出的键值与新建库写出的键值**逐字节一致**，不可能出现「新库对、老库错」。
 *
 * ⚠️ **枚举字面量必须是 ASCII** —— `TypeDefCodec.validate` 要求
 *    `[A-Za-z0-9_-]{1,64}`，中文只能作 `label`。
 */
object PlanProps {

    /**
     * `plan` —— 是否进入「今日」页签。
     *
     * ⚠️ **`HIDDEN`**：它不是一个「用户填的字段」，而是**视图的筛选条件**
     *    （原型 `index.html:2506-2513` 的 `planItems`）。放进详情页属性区会被误读成
     *    「这条笔记的名字叫计划」；用户改它的动作入口在今日屏的卡片上，不在这里。
     */
    val plan: PropDef = PropDef(
        key = "plan",
        label = "计划",
        valueType = ValueType.BOOL,
        values = emptyList(),
        required = false,
        writer = Writer.USER,
        uiHint = UiHint.HIDDEN,
        defaultValue = null,
        maxLen = null,
    )

    /**
     * `est` —— 预估耗时（**单位：分钟**）。
     *
     * ⚠️ **`COUNTER`**：数值属性，详情区可直接改；`COUNTER` 在原型里就是
     *    「数值 + 加/减」的语义（`SPEC-editor.md` §3.1 把它和 `Row` 同归详情区）。
     *    单位不写进 `label`：分钟是**存储单位**，展示由 `PlanText.formatEst` 转 `1h30m`。
     */
    val est: PropDef = PropDef(
        key = "est",
        label = "预估",
        valueType = ValueType.NUM,
        values = emptyList(),
        required = false,
        writer = Writer.USER,
        uiHint = UiHint.COUNTER,
        defaultValue = null,
        maxLen = null,
    )

    /**
     * `prio` —— 优先级（高 / 中 / 低）。
     *
     * ⚠️ **`ROW`**：枚举 + 固定三档 → 详情区一行「优先级 高」；
     *    `Badge` 是**状态**的形态（列表行左侧那个胶囊），优先级不该抢状态的位置。
     */
    val prio: PropDef = PropDef(
        key = "prio",
        label = "优先级",
        valueType = ValueType.ENUM,
        values = listOf(
            ValueOption(value = "high", label = "高", color = null, terminal = false, order = 0),
            ValueOption(value = "mid", label = "中", color = null, terminal = false, order = 1),
            ValueOption(value = "low", label = "低", color = null, terminal = false, order = 2),
        ),
        required = false,
        writer = Writer.USER,
        uiHint = UiHint.ROW,
        defaultValue = null,
        maxLen = null,
    )

    /** 三个属性（按声明顺序）—— 供 [NoteStore.defaultTypeDef] 追加。 */
    val all: List<PropDef> = listOf(plan, est, prio)
}
