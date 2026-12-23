package app.znote.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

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
}
