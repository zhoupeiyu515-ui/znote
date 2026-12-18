package app.znote.ui

import app.znote.data.BlockSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * S04 搜索模式的**判定规则**测试（纯函数 → JVM 可测）。
 *
 * ## 为什么必须测
 *
 * 搜索的**渲染**在 JVM 上断言不了，但**规则**可以断言：
 * - 二次筛选各维度怎么收窄、能不能叠加；
 * - 空态是哪种（一个都没命中 vs 命中了但被筛光）—— **这两种的引导不同**，
 *   混为一谈会让用户以为搜索坏了。
 *
 * ⚠️ 本测试**不测** `NoteStore.search` 的检索命中（FTS5/LIKE 需真库），
 *    测的是**命中之后**的筛选与空态判定。
 */
class SearchModeTest {

    private fun item(
        id: String,
        typeId: String = "todo",
        status: String? = "open",
        updatedAt: Long = 0L,
    ) = BlockSummary(
        id = id,
        typeId = typeId,
        body = "内容 $id",
        status = status,
        updatedAt = updatedAt,
    )

    @Test
    fun `默认筛选不改变结果`() {
        val hits = listOf(item("a"), item("b"))
        assertEquals(hits, SearchMode.apply(hits, SearchMode.Filter()))
        assertTrue("默认态应标记为 isDefault", SearchMode.Filter().isDefault)
    }

    @Test
    fun `按类型收窄只留该类型`() {
        val hits = listOf(item("a", typeId = "todo"), item("b", typeId = "note"))
        val out = SearchMode.apply(hits, SearchMode.Filter(typeId = "note"))
        assertEquals(listOf("b"), out.map { it.id })
    }

    @Test
    fun `按状态收窄只留该状态`() {
        val hits = listOf(item("a", status = "open"), item("b", status = "done"))
        val out = SearchMode.apply(hits, SearchMode.Filter(status = "done"))
        assertEquals(listOf("b"), out.map { it.id })
    }

    @Test
    fun `类型与状态两个维度可叠加`() {
        val hits = listOf(
            item("a", typeId = "todo", status = "open"),
            item("b", typeId = "todo", status = "done"),
            item("c", typeId = "note", status = "done"),
        )
        val out = SearchMode.apply(hits, SearchMode.Filter(typeId = "todo", status = "done"))
        assertEquals(listOf("b"), out.map { it.id })
    }

    @Test
    fun `按时间把新的排在前面`() {
        val hits = listOf(
            item("old", updatedAt = 100L),
            item("new", updatedAt = 900L),
            item("mid", updatedAt = 500L),
        )
        val out = SearchMode.apply(hits, SearchMode.Filter(newestFirst = true))
        assertEquals(listOf("new", "mid", "old"), out.map { it.id })
    }

    @Test
    fun `没有搜索词不算空态`() {
        // ⚠️ 没有搜索词时本屏显示的是视图列表 → 不是空态。
        assertNull(SearchMode.emptyStateOf("", 0, 0))
        assertNull(SearchMode.emptyStateOf("   ", 0, 0))
    }

    @Test
    fun `一个都没命中时引导换词`() {
        val empty = SearchMode.emptyStateOf("会议", hitCount = 0, shownCount = 0)
        assertNotNull(empty)
        assertEquals("没找到匹配的内容", empty!!.title)
        assertTrue("提示必须给出下一步动作", empty.hint.isNotBlank())
    }

    @Test
    fun `命中了但被二次筛选滤光时提示放宽筛选`() {
        // ⚠️ 这两种空态**文案必须不同** —— 说「换个词」会让用户以为搜索坏了。
        val empty = SearchMode.emptyStateOf("会议", hitCount = 5, shownCount = 0)
        assertNotNull(empty)
        assertEquals("当前筛选下没有结果", empty!!.title)
        assertTrue("应告知命中了多少条", empty.hint.contains("5"))
    }

    @Test
    fun `有结果时不是空态`() {
        assertNull(SearchMode.emptyStateOf("会议", hitCount = 5, shownCount = 2))
    }
}
