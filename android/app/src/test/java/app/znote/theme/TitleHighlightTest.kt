package app.znote.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 搜索命中词高亮区间（纯函数 → JVM 可测）—— 设计稿 07 `<mark>`。
 *
 * 只测「区间判定」，渲染由 `GlassStrip(titleHighlight=…)` 负责。
 */
class TitleHighlightTest {

    @Test
    fun `空或空白 query 不高亮`() {
        assertTrue(titleHighlightRanges("周末把书架清单理一下", "").isEmpty())
        assertTrue(titleHighlightRanges("周末把书架清单理一下", "   ").isEmpty())
        assertTrue(titleHighlightRanges("", "清单").isEmpty())
    }

    @Test
    fun `中文命中返回精确区间`() {
        // 周(0)末(1)把(2)书(3)架(4)清(5)单(6)理(7)一(8)下(9)
        assertEquals(listOf(5..6), titleHighlightRanges("周末把书架清单理一下", "清单"))
    }

    @Test
    fun `同一词多次出现全部标出且不重叠`() {
        assertEquals(listOf(0..1, 2..3), titleHighlightRanges("清单清单", "清单"))
    }

    @Test
    fun `英文大小写不敏感`() {
        // C(0)h(1)e(2)c(3)k(4)L(5)i(6)s(7)t(8)
        assertEquals(listOf(5..8), titleHighlightRanges("CheckList", "list"))
    }

    @Test
    fun `没有命中返回空`() {
        assertTrue(titleHighlightRanges("周末把书架清单理一下", "机票").isEmpty())
    }

    @Test
    fun `query 两端空白被忽略`() {
        assertEquals(listOf(5..6), titleHighlightRanges("周末把书架清单理一下", "  清单  "))
    }
}
