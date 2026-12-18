package app.znote.ui

import app.znote.model.PlanProps
import app.znote.model.PropDef
import app.znote.model.Refs
import app.znote.model.UiHint
import app.znote.model.Value
import app.znote.model.ValueType
import app.znote.model.ValueOption
import app.znote.model.Writer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 详情页**分区规则**的单元测试 —— **T-P0-24**。
 *
 * ## 为什么这条规则必须测
 *
 * 详情页的属性区**完全由 `type_def` 的 `ui_hint` 决定**（`SPEC-editor.md` §3.1）。
 * 一旦分区写错：
 * - 漏分区 → 属性**静默消失**（用户以为没保存）
 * - 错分区 → 状态出现在标题区、标签跑进详情区
 *
 * 而 UI 渲染本身在 JVM 上没法断言 → 把规则抽成纯函数（`DetailSections`），
 * **规则本身可测**。
 */
class DetailSectionsTest {

    private fun prop(
        key: String,
        label: String,
        hint: UiHint,
        type: ValueType = ValueType.TEXT,
        values: List<ValueOption> = emptyList(),
    ) = PropDef(
        key = key,
        label = label,
        valueType = type,
        values = values,
        required = false,
        writer = Writer.USER,
        uiHint = hint,
        defaultValue = null,
        maxLen = null,
    )

    @Test
    fun `按 ui_hint 分到五个区`() {
        val props = listOf(
            prop("title", "标题", UiHint.TITLE),
            prop("body", "正文", UiHint.BODY),
            prop("status", "状态", UiHint.BADGE, ValueType.ENUM),
            prop("tags", "标签", UiHint.CHIP, ValueType.TAGS),
            prop("due", "截止", UiHint.ROW, ValueType.DATE),
            prop("count", "次数", UiHint.COUNTER, ValueType.NUM),
        )

        val s = DetailSections.partition(props)

        assertEquals(listOf("title"), s.title.map { it.key })
        assertEquals(listOf("body"), s.body.map { it.key })
        assertEquals(listOf("status"), s.badge.map { it.key })
        assertEquals(listOf("tags"), s.chip.map { it.key })
        assertEquals(listOf("due", "count"), s.row.map { it.key })
    }

    @Test
    fun `Hidden 属性不显示`() {
        val props = listOf(
            prop("title", "标题", UiHint.TITLE),
            prop("ai_raw", "AI 中间结果", UiHint.HIDDEN),
            prop("due", "截止", UiHint.ROW),
        )

        val s = DetailSections.partition(props)

        // ⚠️ `Hidden` 不属于任何区 → 不渲染（规格 §3.1：「Hidden 不显示」）。
        val all = s.title + s.body + s.badge + s.chip + s.row
        assertTrue("Hidden 属性不得出现在任何分区里", all.none { it.key == "ai_raw" })
    }

    @Test
    fun `区内保持 type_def 的声明顺序`() {
        // ⚠️ 规格 §3.1：「区内按 PropDef 在 TypeDef.props 中的声明顺序」。
        //    若实现里先按 hint 排序再分组 → 声明顺序会被打乱。
        val props = listOf(
            prop("zeta", "Z", UiHint.ROW),
            prop("alpha", "A", UiHint.ROW),
            prop("mid", "M", UiHint.ROW),
        )

        val s = DetailSections.partition(props)

        assertEquals(listOf("zeta", "alpha", "mid"), s.row.map { it.key })
    }

    @Test
    fun `空值显示未设置`() {
        val p = prop("due", "截止", UiHint.ROW)
        assertEquals("未设置", DetailSections.displayValue(p, null))
    }

    @Test
    fun `枚举显示 label 而不是 literal`() {
        val p = prop(
            "status", "状态", UiHint.BADGE, ValueType.ENUM,
            values = listOf(
                ValueOption("inbox", "收集箱", null, false, 0),
                ValueOption("open", "进行中", null, false, 1),
                ValueOption("done", "完成", null, true, 2),
            ),
        )
        assertEquals("进行中", DetailSections.displayValue(p, Value.Enum("open")))
        // ⚠️ 未声明的 literal → 回落显示 literal 本身（不显示空白）。
        assertEquals("weird", DetailSections.displayValue(p, Value.Enum("weird")))
    }

    @Test
    fun `空文本算未设置`() {
        val p = prop("body", "正文", UiHint.BODY)
        assertEquals("未设置", DetailSections.displayValue(p, Value.Text("")))
    }

    @Test
    fun `标签集合用空格连接`() {
        val p = prop("tags", "标签", UiHint.CHIP, ValueType.TAGS)
        assertEquals("产品 设计", DetailSections.displayValue(p, Value.Tags(listOf("产品", "设计"))))
        assertEquals("未设置", DetailSections.displayValue(p, Value.Tags(emptyList())))
    }

    @Test
    fun `日期显示本地日期而不是 ISO 串`() {
        val p = prop("due", "截止", UiHint.ROW, ValueType.DATE)
        // 2026-11-19T16:00:00Z 在东八区是 2026-11-20。
        // ⚠️ 断言只保证「不是 ISO 串」—— 本地时区随机器变，不写死具体日期。
        val shown = DetailSections.displayValue(p, Value.Date("2026-11-19T16:00:00Z"))
        assertTrue("日期应显示为日期而非 ISO 串，实际：$shown", !shown.endsWith("Z"))
    }

    @Test
    fun `胶囊区空值显示属性名`() {
        val p = prop("status", "状态", UiHint.BADGE, ValueType.ENUM)
        assertEquals("状态", DetailSections.displayLabel(p, null))
    }

    @Test
    fun `胶囊区枚举显示 label`() {
        val p = prop(
            "status", "状态", UiHint.BADGE, ValueType.ENUM,
            values = listOf(ValueOption("done", "完成", null, true, 0)),
        )
        assertEquals("完成", DetailSections.displayLabel(p, Value.Enum("done")))
    }

    // ------------------------------------------- T-P0-08：今日屏三属性的分区

    @Test
    fun `今日屏三属性的分区`() {
        val sections = DetailSections.partition(PlanProps.all)

        // `plan` 是 HIDDEN → 五个区里都不出现（详情页不该有它）
        assertTrue("plan 不应出现在任何区", sections.title.isEmpty())
        assertTrue("plan 不应出现在任何区", sections.body.isEmpty())
        assertTrue("plan 不应出现在胶囊区", sections.badgeOrChip.isEmpty())
        // `est`（Counter）与 `prio`（Row）都进详情区，且按声明顺序
        assertEquals(listOf("est", "prio"), sections.row.map { it.key })
    }

    @Test
    fun `Counter 的数值按预估文案显示`() {
        // ⚠️ `est` 的单位是分钟 → 详情区显示「1h30m」而不是「90.0」
        assertEquals("1h30m", DetailSections.displayValue(PlanProps.est, Value.Num(90.0)))
        assertEquals("45m", DetailSections.displayValue(PlanProps.est, Value.Num(45.0)))
        assertEquals("—", DetailSections.displayValue(PlanProps.est, Value.Num(0.0)))
    }

    @Test
    fun `空值文案与详情页一致`() {
        // ⚠️ **两处各写一个「未设置」迟早分叉** —— `Refs.UNSET_LABEL`（model 层）
        //    与 `DetailSections.UNSET_LABEL`（ui 层）必须同值。
        //    ⚠️ `model` 不能反向依赖 `ui`（层次倒置）→ 由这条测试钉住。
        assertEquals(DetailSections.UNSET_LABEL, Refs.UNSET_LABEL)
    }
}
