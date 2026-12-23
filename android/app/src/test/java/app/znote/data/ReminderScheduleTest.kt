package app.znote.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

/**
 * S15 到期提醒的**触发时刻**纯函数测试（`ReminderScheduler.nextTriggerAt`）。
 *
 * 用固定的 Asia/Shanghai 时区 —— 不依赖跑测试的机器时区。
 */
class ReminderScheduleTest {

    private val zone = ZoneId.of("Asia/Shanghai")

    private fun at(iso: String): Long = Instant.parse(iso).toEpochMilli()

    @Test
    fun 未到九点_排今天九点() {
        // 本地 08:30 → 今天 09:00
        assertEquals(at("2026-12-22T01:00:00Z"), ReminderScheduler.nextTriggerAt(at("2026-12-22T00:30:00Z"), zone))
    }

    @Test
    fun 正好九点_排明天九点() {
        // 本地 09:00:00 整 → 不立刻触发，排明天 09:00
        assertEquals(at("2026-12-23T01:00:00Z"), ReminderScheduler.nextTriggerAt(at("2026-12-22T01:00:00Z"), zone))
    }

    @Test
    fun 过了九点_排明天九点() {
        // 本地 10:00 → 明天 09:00
        assertEquals(at("2026-12-23T01:00:00Z"), ReminderScheduler.nextTriggerAt(at("2026-12-22T02:00:00Z"), zone))
    }

    @Test
    fun 跨月跨年_排到下一天九点() {
        // 本地 2026-12-31 22:00 → 2027-01-01 09:00
        assertEquals(at("2027-01-01T01:00:00Z"), ReminderScheduler.nextTriggerAt(at("2026-12-31T14:00:00Z"), zone))
    }

    // ---------------------------------------------------------------- C1：可调时间（2026-12-22）

    @Test
    fun 自定义小时_未到点排今天_到点排明天() {
        // 本地 19:59，设 20:00 → 今天 20:00（12:00Z）
        assertEquals(
            at("2026-12-22T12:00:00Z"),
            ReminderScheduler.nextTriggerAt(at("2026-12-22T11:59:00Z"), zone, hour = 20),
        )
        // 本地 20:00 整 → 明天 20:00
        assertEquals(
            at("2026-12-23T12:00:00Z"),
            ReminderScheduler.nextTriggerAt(at("2026-12-22T12:00:00Z"), zone, hour = 20),
        )
        // 本地 10:00，设 12:00 → 今天 12:00（04:00Z）
        assertEquals(
            at("2026-12-22T04:00:00Z"),
            ReminderScheduler.nextTriggerAt(at("2026-12-22T02:00:00Z"), zone, hour = 12),
        )
    }

    @Test
    fun 午夜零点_可设且跨日正确() {
        // 本地 23:30 → 次日 00:00（16:00Z）
        assertEquals(
            at("2026-12-22T16:00:00Z"),
            ReminderScheduler.nextTriggerAt(at("2026-12-22T15:30:00Z"), zone, hour = 0),
        )
    }

    @Test
    fun 非法小时_回落九点() {
        val nine = ReminderScheduler.nextTriggerAt(at("2026-12-22T02:00:00Z"), zone)
        assertEquals(nine, ReminderScheduler.nextTriggerAt(at("2026-12-22T02:00:00Z"), zone, hour = 24))
        assertEquals(nine, ReminderScheduler.nextTriggerAt(at("2026-12-22T02:00:00Z"), zone, hour = -1))
        assertEquals(9, ReminderScheduler.normalizeHour(99))
        assertEquals(0, ReminderScheduler.normalizeHour(0))
        assertEquals(23, ReminderScheduler.normalizeHour(23))
    }

    @Test
    fun 提前提醒档位与文案() {
        assertEquals(0, ReminderScheduler.normalizeLeadDays(0))
        assertEquals(1, ReminderScheduler.normalizeLeadDays(1))
        assertEquals(3, ReminderScheduler.normalizeLeadDays(3))
        assertEquals(0, ReminderScheduler.normalizeLeadDays(7))
        assertEquals("到期当天", ReminderScheduler.leadLabel(0))
        assertEquals("提前 3 天", ReminderScheduler.leadLabel(3))
    }
}
