package app.znote.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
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
}
