package app.znote.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * **更新界面格式化逻辑**的纯逻辑测试（SPEC-update §8.2 / §8.2.1）。
 *
 * 这些是用户**直接看见**的字符串 —— 算错了就是「界面说谎」，
 * 所以规则要钉死（尤其「不知道就不给」这条）。
 */
class UpdateFormatTest {

    // ---------------------------------------------------------------- 更新日志

    @Test
    fun 更新日志按行拆成条目() {
        val notes = "新增：进度条\n修复：闪退\n优化：安装路径"
        assertEquals(
            listOf("新增：进度条", "修复：闪退", "优化：安装路径"),
            UpdateFormat.notesLines(notes),
        )
    }

    @Test
    fun 更新日志丢掉空行并去空白() {
        val notes = "  第一条  \n\n   \n第二条\n"
        assertEquals(listOf("第一条", "第二条"), UpdateFormat.notesLines(notes))
    }

    @Test
    fun 更新日志最多八条() {
        val notes = (1..12).joinToString("\n") { "第 $it 条" }
        val lines = UpdateFormat.notesLines(notes)
        assertEquals(8, lines.size)
        assertEquals("第 1 条", lines.first())
        assertEquals("第 8 条", lines.last())
    }

    @Test
    fun 没有更新日志时是空列表() {
        assertEquals(emptyList<String>(), UpdateFormat.notesLines(null))
        assertEquals(emptyList<String>(), UpdateFormat.notesLines(""))
        assertEquals(emptyList<String>(), UpdateFormat.notesLines("   \n  "))
    }

    // ---------------------------------------------------------------- 剩余时间

    @Test
    fun 剩余时间按速率算() {
        // 剩 5 MB，速率 1 MB/s → 5 秒
        assertEquals(5L, UpdateFormat.remainingSeconds(10_000_000, 5_000_000, 1_000_000))
    }

    @Test
    fun 速率未知时不给剩余时间() {
        // ⚠️ **宁可不给，也不给错的** —— 猜一个数字会让用户以为卡住了
        assertNull(UpdateFormat.remainingSeconds(10_000_000, 0, 0))
    }

    @Test
    fun 已经下完时不给剩余时间() {
        assertNull(UpdateFormat.remainingSeconds(10_000_000, 10_000_000, 1_000_000))
        assertNull(UpdateFormat.remainingSeconds(10_000_000, 12_000_000, 1_000_000))
    }

    // ---------------------------------------------------------------- 时长文案

    @Test
    fun 时长文案() {
        assertEquals("0 秒", UpdateFormat.duration(0))
        assertEquals("45 秒", UpdateFormat.duration(45))
        assertEquals("1 分", UpdateFormat.duration(60))
        assertEquals("1 分 20 秒", UpdateFormat.duration(80))
        assertEquals("2 分", UpdateFormat.duration(120))
    }

    // ---------------------------------------------------------------- 进度

    @Test
    fun 进度百分比() {
        assertEquals(0, UpdateFormat.percent(0, 1000))
        assertEquals(50, UpdateFormat.percent(500, 1000))
        assertEquals(100, UpdateFormat.percent(1000, 1000))
        // ⚠️ 总大小未知 → 0（不显示进度，不显示 NaN）
        assertEquals(0, UpdateFormat.percent(500, 0))
    }
}
