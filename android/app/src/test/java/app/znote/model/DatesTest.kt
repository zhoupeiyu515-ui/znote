package app.znote.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * 日期转换的单元测试。
 *
 * 规格：`docs/SPEC-editor.md` §3.3（`Date` 输入器「存 ISO8601 UTC」）。
 *
 * ⚠️ **测试用固定时区**，不依赖运行机器的本地时区 —— 否则在 CI（UTC）
 *    与本地（UTC+8）会得到不同结果，测试就失去意义。
 */
class DatesTest {

    private val shanghai = ZoneId.of("Asia/Shanghai")
    private val utc = ZoneId.of("UTC")

    // ------------------------------------------------------------ 存储

    @Test
    fun `本地日期存为 ISO8601 UTC`() {
        // 东八区 2026-11-20 的 00:00 = UTC 的 2026-11-19 16:00
        assertEquals("2026-11-19T16:00:00Z", Dates.toIsoUtc(LocalDate.of(2026, 11, 20), shanghai))
        assertEquals("2026-11-20T00:00:00Z", Dates.toIsoUtc(LocalDate.of(2026, 11, 20), utc))
    }

    @Test
    fun `ISO8601 的形态是 UTC 带 Z 后缀`() {
        val iso = Dates.toIsoUtc(LocalDate.of(2026, 1, 2), utc)
        assertEquals(true, iso.endsWith("Z"))
        assertEquals(false, iso.contains("+"))
    }

    // ------------------------------------------------------------ 显示

    @Test
    fun `ISO8601 换回本地日期`() {
        assertEquals(
            LocalDate.of(2026, 11, 20),
            Dates.toLocalDate("2026-11-19T16:00:00Z", shanghai),
        )
        assertEquals(
            LocalDate.of(2026, 11, 19),
            Dates.toLocalDate("2026-11-19T16:00:00Z", utc),
        )
    }

    @Test
    fun `存与取的往返一致`() {
        val d = LocalDate.of(2026, 11, 20)
        val iso = Dates.toIsoUtc(d, shanghai)
        assertEquals(d, Dates.toLocalDate(iso, shanghai))
    }

    @Test
    fun `非法输入返回 null 而不是抛异常`() {
        // ⚠️ 值来自用户数据（可能来自旧版本或损坏的库）→ 不能让解析失败炸掉界面
        assertNull(Dates.toLocalDate("不是日期", shanghai))
        assertNull(Dates.toLocalDate("", shanghai))
        assertNull(Dates.toUtcMillis("2026-13-45"))
    }

    // ------------------------------------------------------------ DatePicker 互转

    @Test
    fun `DatePicker 的 UTC 毫秒与本地日期互转`() {
        val d = LocalDate.of(2026, 11, 20)
        val millis = Dates.toUtcMillis(d, utc)
        assertEquals(d, Dates.fromUtcMillis(millis, shanghai))
    }

    @Test
    fun `DatePicker 初值由 ISO8601 得到`() {
        val iso = "2026-11-20T00:00:00Z"
        val millis = Dates.toUtcMillis(iso)
        assertNotNull(millis)
        assertEquals(LocalDate.of(2026, 11, 20), Dates.fromUtcMillis(millis!!, utc))
    }

    // ------------------------------------------- 带时刻的截止（V2.76）

    @Test
    fun `本地日期加时分存为带时刻的 ISO8601 UTC`() {
        // 东八区 2026-12-25 21:00 = UTC 的 2026-12-25 13:00
        assertEquals(
            "2026-12-25T13:00:00Z",
            Dates.toIsoUtc(LocalDate.of(2026, 12, 25), 21, 0, shanghai),
        )
        // 同一时刻在 UTC 写就是 13:00
        assertEquals(
            "2026-12-25T13:00:00Z",
            Dates.toIsoUtc(LocalDate.of(2026, 12, 25), 13, 0, utc),
        )
    }

    @Test
    fun `本地零点写入与只到日期的形态一致`() {
        // ⚠️ 选 00:00 = 「只到日期」的存储形态 —— 两条路径必须写出一模一样的串，
        //    否则同一个语义会有两种存储表示（`PlanText.dueBadge` 靠本地零点判断）
        assertEquals(
            Dates.toIsoUtc(LocalDate.of(2026, 12, 25), shanghai),
            Dates.toIsoUtc(LocalDate.of(2026, 12, 25), 0, 0, shanghai),
        )
    }

    @Test
    fun `带时刻的 ISO 换回本地日期与时分`() {
        assertEquals(
            LocalDate.of(2026, 12, 25),
            Dates.toLocalDate("2026-12-25T13:00:00Z", shanghai),
        )
        assertEquals(LocalTime.of(21, 0), Dates.toLocalTime("2026-12-25T13:00:00Z", shanghai))
        assertEquals(LocalTime.of(13, 0), Dates.toLocalTime("2026-12-25T13:00:00Z", utc))
    }

    @Test
    fun `只到日期的 ISO 的本地时刻是零点`() {
        // 东八区的 2026-12-25 00:00 == 2026-12-24T16:00:00Z
        assertEquals(
            LocalTime.MIDNIGHT,
            Dates.toLocalTime("2026-12-24T16:00:00Z", shanghai),
        )
    }

    @Test
    fun `带时刻的往返一致`() {
        val d = LocalDate.of(2026, 12, 25)
        val iso = Dates.toIsoUtc(d, 9, 45, shanghai)
        assertEquals(d, Dates.toLocalDate(iso, shanghai))
        assertEquals(LocalTime.of(9, 45), Dates.toLocalTime(iso, shanghai))
    }

    @Test
    fun `非法输入的本地时刻返回 null`() {
        assertNull(Dates.toLocalTime("不是日期", shanghai))
        assertNull(Dates.toLocalDateTime("", shanghai))
    }
}
