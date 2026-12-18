package app.znote.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * 导出快照文件名与展示时间的规则测试（纯函数 → JVM 可测）。
 *
 * 文件名带时间戳（到分钟）是「同一位置连续导出不互相覆盖」的保证；
 * 时区参数化以便测试与运行时不依赖本机时区。
 */
class ExportNamingTest {

    private val shanghai = ZoneId.of("Asia/Shanghai")

    private fun millis(y: Int, mo: Int, d: Int, h: Int, mi: Int): Long =
        ZonedDateTime.of(y, mo, d, h, mi, 0, 0, shanghai).toInstant().toEpochMilli()

    @Test
    fun `JSON 文件名带日期与分钟`() {
        assertEquals(
            "z-note-backup-20261219-0225.json",
            exportFileName(isJson = true, nowMillis = millis(2026, 12, 19, 2, 25), zone = shanghai),
        )
    }

    @Test
    fun `Markdown 文件名后缀是 md`() {
        assertEquals(
            "z-note-backup-20261219-0225.md",
            exportFileName(isJson = false, nowMillis = millis(2026, 12, 19, 2, 25), zone = shanghai),
        )
    }

    @Test
    fun `分钟补零且跨日正确`() {
        assertEquals(
            "z-note-backup-20260101-0005.json",
            exportFileName(isJson = true, nowMillis = millis(2026, 1, 1, 0, 5), zone = shanghai),
        )
    }

    @Test
    fun `不同分钟的两次导出文件名不同`() {
        val a = exportFileName(isJson = true, nowMillis = millis(2026, 12, 19, 2, 25), zone = shanghai)
        val b = exportFileName(isJson = true, nowMillis = millis(2026, 12, 19, 2, 26), zone = shanghai)
        assertTrue(a != b)
    }

    @Test
    fun `展示时间格式为本地年月日时分`() {
        assertEquals("2026-12-19 02:25", exportTimeLabel(millis(2026, 12, 19, 2, 25), zone = shanghai))
    }
}
