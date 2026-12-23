package app.znote.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * 「全部」屏时间线的两条显示规则（V2.118 · 纯函数）：
 * - 整屏同状态时状态点零信息 → 不画（[statusesWorthShowing]）
 * - 段标「今天 / 昨天」用相对词，不再和上方日期条重复印月日 + 周几（[dayHeading]）
 */
class AllScreenPartsTest {

    @Test
    fun `全同状态的列表不画状态点`() {
        assertFalse(statusesWorthShowing(listOf("inbox", "inbox", "inbox")))
    }

    @Test
    fun `全 null 也不画状态点`() {
        assertFalse(statusesWorthShowing(listOf(null, null)))
    }

    @Test
    fun `状态有差异才画状态点`() {
        assertTrue(statusesWorthShowing(listOf("inbox", "open")))
        assertTrue(statusesWorthShowing(listOf("inbox", null)))
    }

    @Test
    fun `空列表不画状态点`() {
        assertFalse(statusesWorthShowing(emptyList()))
    }

    @Test
    fun `段标今天和昨天用相对词`() {
        val today = LocalDate.of(2026, 12, 24)
        assertEquals("今天", dayHeading(today, today))
        assertEquals("昨天", dayHeading(LocalDate.of(2026, 12, 23), today))
    }

    @Test
    fun `更早的日期段标带月日和星期`() {
        val today = LocalDate.of(2026, 12, 24)
        // 2026-12-22 = 周二
        assertEquals("12 月 22 日 · 二", dayHeading(LocalDate.of(2026, 12, 22), today))
    }
}
