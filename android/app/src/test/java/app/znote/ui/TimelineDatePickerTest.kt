package app.znote.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * 时间线日期选择器的**纯几何**测试（V2.118）。
 *
 * 日历网格 = 月首偏移（周一首列）+ 当月天数 —— 算错一天，整月日期都会错位。
 */
class TimelineDatePickerTest {

    @Test
    fun `平年二月 28 天`() {
        assertEquals(28, daysInMonth(2025, 2))
    }

    @Test
    fun `闰年二月 29 天`() {
        assertEquals(29, daysInMonth(2024, 2))
    }

    @Test
    fun `大月 31 天 小月 30 天`() {
        assertEquals(31, daysInMonth(2026, 1))
        assertEquals(30, daysInMonth(2026, 4))
        assertEquals(31, daysInMonth(2026, 12))
    }

    @Test
    fun `月首偏移按周一首列`() {
        // 2026-12-01 = 周二 → 周一首列里占第 1 列（0 = 周一）
        assertEquals(1, mondayFirstOffset(2026, 12))
        // 2026-11-01 = 周日 → 第 6 列
        assertEquals(6, mondayFirstOffset(2026, 11))
        // 2000-01-01 = 周六 → 第 5 列
        assertEquals(5, mondayFirstOffset(2000, 1))
    }

    @Test
    fun `月初正好是周一 偏移为 0`() {
        // 2026-06-01 = 周一
        assertEquals(0, mondayFirstOffset(2026, 6))
    }

    @Test
    fun `偏移取值总在 0 到 6 之间`() {
        for (month in 1..12) {
            val off = mondayFirstOffset(2026, month)
            assertTrue("month=$month offset=$off", off in 0..6)
        }
    }

    @Test
    fun `下周一 —— 严格在今天之后的下一个周一`() {
        // 2026-12-26 = 周六 → 2026-12-28（周一）
        assertEquals(LocalDate.of(2026, 12, 28), nextMonday(LocalDate.of(2026, 12, 26)))
        // 2026-12-27 = 周日 → 次日 2026-12-28
        assertEquals(LocalDate.of(2026, 12, 28), nextMonday(LocalDate.of(2026, 12, 27)))
        // 2026-12-22 = 周二 → 2026-12-28
        assertEquals(LocalDate.of(2026, 12, 28), nextMonday(LocalDate.of(2026, 12, 22)))
    }

    @Test
    fun `今天就是周一时 下周一 加 7 天`() {
        // 2026-12-21 = 周一 → 2026-12-28（不是今天）
        assertEquals(LocalDate.of(2026, 12, 28), nextMonday(LocalDate.of(2026, 12, 21)))
    }

    @Test
    fun `快捷项 今天 明天 下周一`() {
        val today = LocalDate.of(2026, 12, 26) // 周六
        assertEquals(
            listOf(
                "今天" to today,
                "明天" to LocalDate.of(2026, 12, 27),
                "下周一" to LocalDate.of(2026, 12, 28),
            ),
            dateQuickPicks(today),
        )
    }
}
