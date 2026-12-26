package app.znote.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * 「今日捕获 / 近 7 日」的统计区间（V2.124 · 纯函数）。
 *
 * ## 为什么要测边界
 *
 * 这两个数字从 `stats` 事件数改成**按条目口径**（`blocks.created_at`）后，
 * 边界必须是**本地自然日**：用 UTC 切天会让中国大陆凌晨 0–8 点的条目被算进「昨天」；
 * 右端必须是**开区间** —— 明天 00:00 整不算今天。
 */
class CaptureDaysTest {

    /** 固定时区 —— 不依赖跑测试的机器在哪（CI 可能是 UTC）。 */
    private val shanghai: ZoneId = ZoneOffset.ofHours(8)

    private fun ts(y: Int, mo: Int, d: Int, h: Int, mi: Int = 0): Long =
        LocalDateTime.of(y, mo, d, h, mi).atZone(shanghai).toInstant().toEpochMilli()

    @Test
    fun `今天窗口是本地自然日`() {
        val now = ts(2026, 12, 24, 19, 16)
        val w = localDayWindow(0, now, shanghai)
        assertEquals(ts(2026, 12, 24, 0), w.from)
        assertEquals(ts(2026, 12, 25, 0), w.to)
        assertTrue(w.contains(now))
    }

    @Test
    fun `左闭右开_午夜属于新的一天`() {
        val now = ts(2026, 12, 24, 19, 16)
        val w = localDayWindow(0, now, shanghai)
        assertTrue("00:00 属于今天", w.contains(ts(2026, 12, 24, 0)))
        assertFalse("昨天 23:59 不算今天", w.contains(ts(2026, 12, 23, 23, 59)))
        assertFalse("明天 00:00 不算今天", w.contains(ts(2026, 12, 25, 0)))
    }

    @Test
    fun `凌晨条目算今天不是昨天`() {
        // 中国大陆凌晨 0–8 点 —— 用 UTC 切天会落到「昨天」
        val now = ts(2026, 12, 24, 3, 30)
        val w = localDayWindow(0, now, shanghai)
        assertTrue(w.contains(ts(2026, 12, 24, 0, 30)))
    }

    @Test
    fun `近 7 日窗口从今天往前 6 天起`() {
        val now = ts(2026, 12, 24, 19, 16)
        val w = recentDayWindow(7, now, shanghai)
        // 含今天共 7 天 → 左端 = 12-18 00:00，右端 = 12-25 00:00
        assertEquals(ts(2026, 12, 18, 0), w.from)
        assertEquals(ts(2026, 12, 25, 0), w.to)
        assertTrue(w.contains(ts(2026, 12, 18, 0)))
        assertFalse(w.contains(ts(2026, 12, 17, 23, 59)))
        assertTrue(w.contains(ts(2026, 12, 24, 23, 59)))
    }

    @Test
    fun `今日窗口就是只有一天的近7日窗口右端`() {
        val now = ts(2026, 12, 24, 8)
        val today = recentDayWindow(1, now, shanghai)
        assertEquals(localDayWindow(0, now, shanghai), today)
    }

    @Test
    fun `天数非法时按一天算`() {
        val now = ts(2026, 12, 24, 8)
        assertEquals(localDayWindow(0, now, shanghai), recentDayWindow(0, now, shanghai))
        assertEquals(localDayWindow(0, now, shanghai), recentDayWindow(-3, now, shanghai))
    }
}
