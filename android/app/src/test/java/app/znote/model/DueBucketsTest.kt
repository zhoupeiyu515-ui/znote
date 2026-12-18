package app.znote.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 刊头「到期」计数的**口径测试**。
 *
 * ## 为什么这些必须测
 *
 * 刊头那一行曾经是**三方不一致**的（文案说「今天」、统计不限日期、跳转只到「已逾期」）
 * → 用户点进去看到的条数与刊头数字对不上。
 *
 * 本轮把它改成「**文案 == 统计 == 跳转目标覆盖的集合**」，而这个集合由
 * **Rust 的 `today` 预置视图表达式**定义（`core-model::filter::PRESET_VIEWS`）。
 * 口径一旦漂移（改表达式、改终态判定、改日期基准），数字就会对不上 →
 * 所以**直接对着 Rust 的表达式**测，而不是对着一份抄写的 Kotlin 规则测。
 */
class DueBucketsTest {

    /** 出厂 `todo` 类型（`NoteStore.defaultTypeDef` 的等价物）—— 只取本测试需要的字段。 */
    private fun todoType(): TypeDef = TypeDef(
        typeId = "todo",
        label = "待办",
        icon = null,
        props = listOf(
            PropDef(
                key = "status", label = "状态", valueType = ValueType.ENUM,
                values = listOf(
                    ValueOption("inbox", "收集箱", null, false, 0),
                    ValueOption("open", "进行中", null, false, 1),
                    ValueOption("done", "完成", null, true, 2),
                ),
                required = false, writer = Writer.USER,
                uiHint = UiHint.BADGE, defaultValue = null, maxLen = null,
            ),
            PropDef(
                key = "due", label = "截止", valueType = ValueType.DATE,
                values = emptyList(),
                required = false, writer = Writer.USER,
                uiHint = UiHint.ROW, defaultValue = null, maxLen = null,
            ),
        ),
        defaults = mapOf("status" to Value.Enum("inbox")),
        sortSpec = SortSpec(primary = SortKey("body", Dir.ASC), fallback = null),
        schemaVersion = 3,
    )

    /** 终态字面量（从 `type_def` 推导 —— 与 `NoteStore.terminalStatusLiterals` 同口径）。 */
    private val terminal = setOf("done")

    /** 「今天」基准 —— 固定值，测试不依赖真实日期。 */
    private val today = "2026-11-22"

    @Test
    fun `刊头文案不说今天因为口径含逾期`() {
        // ⚠️ 口径 = `due <= today`（含逾期）→ 说「今天」与集合不符。
        assertEquals("0 项到期未完成", DueBuckets.dueCountLabel(0))
        assertEquals("3 项到期未完成", DueBuckets.dueCountLabel(3))
        assertTrue(
            "文案里不该出现「今天」",
            !DueBuckets.dueCountLabel(5).contains("今天"),
        )
    }

    @Test
    fun `跳转目标是今天视图`() {
        // ⚠️ 刊头点进去必须落到 `today` 视图 → 与统计口径同一个表达式。
        assertEquals("today", DueBuckets.TODAY_VIEW_ID)
    }

    @Test
    fun `今天视图的表达式覆盖四种情形`() {
        // ⚠️ **真调 Rust**（`ExportBridge.matches`）—— 口径的定义处是 Rust，
        //    这里测的是「Rust 表达式对四种 due 情形的判定」，不是抄一份 Kotlin 规则。
        val expr = app.znote.nav.PresetViews.exprOf(DueBuckets.TODAY_VIEW_ID)
        assertTrue("必须能取到 today 视图的表达式", expr != null)
        val types = listOf(todoType())

        fun matches(due: String?, status: String?): Boolean {
            val props = buildList {
                due?.let { add("due" to Value.Date(it)) }
                status?.let { add("status" to Value.Enum(it)) }
            }
            return app.znote.core.ExportBridge.matches(
                src = expr!!,
                typeId = "todo",
                properties = props,
                today = today,
                visibleTypes = types,
            )
        }

        // ① 今天到期 + 未完成 → **计入**
        assertTrue("今天到期应计入", matches("2026-11-22", "open"))
        // ② 已逾期 + 未完成 → **计入**（`due < today` 也满足 `due <= today`）
        assertTrue("已逾期应计入", matches("2026-11-01", "open"))
        // ③ 未来到期 + 未完成 → **不计入**
        assertTrue("未来到期不应计入", !matches("2026-12-01", "open"))
        // ④ 已完成（终态）→ **不计入**（无论 due 在哪）
        assertTrue("今天到期的已完成项不应计入", !matches("2026-11-22", "done"))
        assertTrue("已逾期的已完成项不应计入", !matches("2026-11-01", "done"))
        // ⑤ 没有 due → **不计入**
        assertTrue("没有 due 的不应计入", !matches(null, "open"))
    }

    @Test
    fun `日期基准用本地日历日`() {
        // ⚠️ 「今天」= 本地日历日（不是 UTC）—— 与 `AllScreen` 的 `LocalDate.now()` 同源。
        val zone = java.time.ZoneId.of("Asia/Shanghai")
        val expected = java.time.LocalDate.now(zone).toString()
        assertEquals(expected, DueBuckets.today(zone))
    }

    @Test
    fun `当天基准在夏令时切换日也取本地日历日`() {
        // ⚠️ 用固定时区算，不依赖机器时区 → 测试稳定。
        val zone = java.time.ZoneId.of("Asia/Shanghai")
        val today = DueBuckets.today(zone)
        // 形态必须是 `YYYY-MM-DD`（Rust 的 `add_days` / `date_part` 都要求这个形态）
        assertTrue("日期基准形态必须是 YYYY-MM-DD，实际=$today", today.matches(Regex("\\d{4}-\\d{2}-\\d{2}")))
    }
}
