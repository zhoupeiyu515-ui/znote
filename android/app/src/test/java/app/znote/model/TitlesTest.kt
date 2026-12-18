package app.znote.model

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 标题回落规则的单元测试 —— **T-P0-25**。
 *
 * ## 为什么这条规则必须测
 *
 * `title` 是**独立属性**（`ui_hint = Title`），但**老数据没有它** ——
 * 阶段 A 只有 `body` 一个文本属性，且它自己是 `Title` hint。
 * 没有回落 → 升级后所有老条目的标题区**全空**（用户看到一片空白）。
 */
class TitlesTest {

    @Test
    fun `标题为空时回落正文首行`() {
        assertEquals("第一行", Titles.fallback(null, "第一行\n第二行"))
        assertEquals("第一行", Titles.fallback("", "第一行\n第二行"))
        assertEquals("第一行", Titles.fallback("   ", "第一行\n第二行"))
    }

    @Test
    fun `标题非空时不用回落`() {
        assertEquals("我的标题", Titles.fallback("我的标题", "正文第一行"))
    }

    @Test
    fun `首行是正文的第一条非空行`() {
        // ⚠️ 开头有空行 → 跳过它（否则标题会是一个空串）。
        assertEquals("真正的首行", Titles.firstLine("\n\n  真正的首行  \n第二行"))
    }

    @Test
    fun `首行去掉首尾空白`() {
        assertEquals("标题", Titles.firstLine("   标题   "))
    }

    @Test
    fun `纯空白文本没有首行`() {
        assertEquals("", Titles.firstLine(""))
        assertEquals("", Titles.firstLine("   \n\t\n  "))
    }

    @Test
    fun `回落时正文为空则标题也为空`() {
        assertEquals("", Titles.fallback(null, ""))
        assertEquals("", Titles.fallback(null, "   \n  "))
    }

    @Test
    fun `回落只用一行不吞掉后续内容`() {
        // ⚠️ 标题是**一行**（原型 `.titleinput` 单行）→ 不能把整段正文塞进标题。
        val body = "第一行\n第二行\n第三行"
        val title = Titles.fallback(null, body)
        assertEquals("第一行", title)
        assertEquals(false, title.contains("\n"))
    }
}
