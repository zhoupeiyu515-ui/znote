package app.znote.ui

import app.znote.model.PlanText
import app.znote.model.PropDef
import app.znote.model.UiHint
import app.znote.model.Value

/**
 * 详情页的**分区逻辑** —— **纯函数**（无 Android 依赖 → 可 JVM 单测）。
 *
 * ## 为什么单独抽出来
 *
 * 分区规则是「类型即数据」的兑现点（`SPEC-editor.md` §3.1）：
 * **属性区完全由 `type_def` 的 `ui_hint` 决定**，不硬编码「状态 / 标签 / 截止」。
 * 这条规则一旦写错，详情页就会静默少渲染或错渲染属性 —— 而 UI 渲染本身
 * 没法在 JVM 上断言。所以把规则抽成纯函数，**规则本身可测**。
 *
 * ## 分区顺序（规格 §3.1）
 *
 * `Title` → `Body` → `Badge` / `Chip` → `Row` / `Counter`；`Hidden` **不显示**。
 */
object DetailSections {

    /** 空值的统一文案 —— 原型 `.prop .v.emptyv` 显示「未设置」。 */
    const val UNSET_LABEL = "未设置"

    /**
     * 按 `ui_hint` 把属性分到五个区。
     *
     * ⚠️ **区内按 `PropDef` 在 `type_def` 里的声明顺序**（规格 §3.1 的排序规则）——
     *    所以这里**不能**先按 hint 排序再分组（那会打乱声明顺序）。
     *
     * @param props 类型定义里的全部属性（顺序 = 声明顺序）。
     */
    fun partition(props: List<PropDef>): Sections = Sections(
        title = props.filter { it.uiHint == UiHint.TITLE },
        body = props.filter { it.uiHint == UiHint.BODY },
        badge = props.filter { it.uiHint == UiHint.BADGE },
        chip = props.filter { it.uiHint == UiHint.CHIP },
        row = props.filter { it.uiHint == UiHint.ROW || it.uiHint == UiHint.COUNTER },
    )

    /**
     * 属性的**展示文案** —— 空值统一返回「未设置」。
     *
     * ⚠️ **枚举显示 `label` 而不是 `literal`** —— 用户看到的是「进行中」，
     *    不是内部值 `open`（`SPEC-editor.md` §3.2 + `NoteStore.reindex` 的同一条纪律）。
     * ⚠️ **日期与卡片徽标同款**（`PlanText.dueBadge`：`MM/DD` 或 `MM/DD HH:mm`）——
     *    V2.76 起详情页不再自有一套 `2026-12-25`（同一份数据两个列表两种格式）。
     *    解析不了的脏值回落原串（不显示空白）。
     */
    fun displayValue(prop: PropDef, current: Value?): String {
        if (current == null) return UNSET_LABEL
        return when (current) {
            is Value.Enum -> prop.values.firstOrNull { it.value == current.v }?.label ?: current.v
            is Value.Date -> PlanText.dueBadge(current.v) ?: current.v
            is Value.Text -> current.v.ifBlank { UNSET_LABEL }
            // ⚠️ **`Counter` 的数值按「计数」显示**（T-P0-08）：`est` 的单位是分钟，
            //    用户要看的是「1h30m」，不是「90.0」。其余数值属性的语义未知 → 保持原样。
            is Value.Num ->
                if (prop.uiHint == UiHint.COUNTER) PlanText.formatEst(current.v.toInt())
                else current.v.toString()
            is Value.Bool -> if (current.v) "是" else "否"
            is Value.Tags -> current.v.joinToString(" ").ifBlank { UNSET_LABEL }
            is Value.Ref -> current.v.joinToString(" ").ifBlank { UNSET_LABEL }
        }
    }

    /**
     * 胶囊区的**展示文案** —— 枚举取 `label`，其余取文本形式。
     */
    fun displayLabel(prop: PropDef, current: Value?): String {
        if (current == null) return prop.label
        return when (current) {
            is Value.Enum -> prop.values.firstOrNull { it.value == current.v }?.label ?: current.v
            is Value.Text -> current.v
            is Value.Date -> current.v
            is Value.Num -> current.v.toString()
            is Value.Bool -> if (current.v) "是" else "否"
            is Value.Tags -> current.v.joinToString(" ")
            is Value.Ref -> current.v.joinToString(" ")
        }
    }

    /** 五区的内容。 */
    data class Sections(
        /** 标题区（`ui_hint = Title`）。 */
        val title: List<PropDef>,
        /** 正文区（`ui_hint = Body`）。 */
        val body: List<PropDef>,
        /** 胶囊区 · 状态（`ui_hint = Badge`）。 */
        val badge: List<PropDef>,
        /** 胶囊区 · 标签（`ui_hint = Chip`）。 */
        val chip: List<PropDef>,
        /** 详情区（`ui_hint = Row` / `Counter`）。 */
        val row: List<PropDef>,
    ) {
        /** 胶囊区合计（Badge + Chip）—— 空则整区不渲染。 */
        val badgeOrChip: List<PropDef> get() = badge + chip
    }
}
