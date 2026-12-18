package app.znote.ui

import app.znote.data.BlockSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `Ref` 输入器（条目选择器）的**判定规则**测试 —— **T-P0-06**（输入器 7/7 收口）。
 *
 * ## 测的是「规则」，不是「数据库行为」
 *
 * 选择器的**渲染**在 JVM 上没法断言，但**规则**可以：
 * - 哪些条目能选（**排除自身**）；
 * - 怎么排（**按更新时间倒序**）；
 * - 空态是哪种（**三种空要分开**）。
 *
 * ⚠️ 本测试**不测** `NoteStore.search` / `listRecent` 的检索命中（FTS5/LIKE 需真库），
 *    测的是**拿到结果之后**的筛选、排序与空态判定（与 `SearchModeTest` 同一套路）。
 */
class RefPickerTest {

    private fun item(
        id: String,
        updatedAt: Long = 0L,
        title: String = "标题 $id",
    ) = BlockSummary(
        id = id,
        typeId = "todo",
        body = "内容 $id",
        status = "open",
        updatedAt = updatedAt,
        title = title,
    )

    // ------------------------------------------------------------ 排除自身

    @Test
    fun `排除自身条目`() {
        val items = listOf(item("a"), item("self"), item("b"))

        val out = RefPicker.candidates(items, selfId = "self")

        assertEquals(listOf("a", "b"), out.map { it.id })
    }

    @Test
    fun `自身是唯一条目时候选为空`() {
        val out = RefPicker.candidates(listOf(item("self")), selfId = "self")

        assertTrue(out.isEmpty())
    }

    @Test
    fun `排除自身不改变其它条目的内容`() {
        val items = listOf(item("a", updatedAt = 1L), item("b", updatedAt = 2L))

        val out = RefPicker.candidates(items, selfId = "zzz")

        assertEquals(2, out.size)
        // ⚠️ **倒序** —— `b`（2L）比 `a`（1L）新 → 在前。
        assertEquals("b", out[0].id)
        assertEquals("a", out[1].id)
    }

    // ------------------------------------------------------------ 排序

    @Test
    fun `按更新时间倒序排列`() {
        val items = listOf(
            item("old", updatedAt = 100L),
            item("new", updatedAt = 300L),
            item("mid", updatedAt = 200L),
        )

        val out = RefPicker.candidates(items, selfId = "self")

        assertEquals(listOf("new", "mid", "old"), out.map { it.id })
    }

    @Test
    fun `更新时间相同时保持入参顺序`() {
        val items = listOf(
            item("first", updatedAt = 100L),
            item("second", updatedAt = 100L),
            item("third", updatedAt = 100L),
        )

        val out = RefPicker.candidates(items, selfId = "self")

        assertEquals(listOf("first", "second", "third"), out.map { it.id })
    }

    @Test
    fun `排序与排除自身同时生效`() {
        val items = listOf(
            item("self", updatedAt = 900L),
            item("old", updatedAt = 100L),
            item("new", updatedAt = 300L),
        )

        val out = RefPicker.candidates(items, selfId = "self")

        assertEquals(listOf("new", "old"), out.map { it.id })
    }

    @Test
    fun `候选为空时返回空列表`() {
        val out = RefPicker.candidates(emptyList(), selfId = "self")

        assertTrue(out.isEmpty())
    }

    // ------------------------------------------------------------ 空态

    @Test
    fun `有结果时不是空态`() {
        assertNull(RefPicker.emptyStateOf(query = "甲", shownCount = 1, totalCount = 3))
    }

    @Test
    fun `有搜索词但没命中是搜索空态`() {
        val state = RefPicker.emptyStateOf(query = "不存在", shownCount = 0, totalCount = 0)

        assertNotNull(state)
        assertEquals("没有匹配的条目", state!!.title)
        assertEquals(RefPicker.EMPTY_MATCH_HINT, state.hint)
    }

    @Test
    fun `无搜索词且本机一条都没有是空库空态`() {
        val state = RefPicker.emptyStateOf(query = "", shownCount = 0, totalCount = 0)

        assertNotNull(state)
        assertEquals("还没有可引用的条目", state!!.title)
        assertEquals(RefPicker.EMPTY_STORE_HINT, state.hint)
    }

    @Test
    fun `无搜索词且只剩自己时是自引用空态`() {
        // ⚠️ **只有自己** → 排除自身后候选为空，但本机并不是空的 → 不能说「还没有可引用的条目」。
        val state = RefPicker.emptyStateOf(query = "", shownCount = 0, totalCount = 1)

        assertNotNull(state)
        assertEquals("没有别的条目可引用", state!!.title)
        assertEquals(RefPicker.EMPTY_SELF_HINT, state.hint)
    }

    @Test
    fun `只有空格的搜索词按无搜索词处理`() {
        val state = RefPicker.emptyStateOf(query = "   ", shownCount = 0, totalCount = 0)

        assertNotNull(state)
        assertEquals("还没有可引用的条目", state!!.title)
    }

    @Test
    fun `三种空态互不相同`() {
        val match = RefPicker.emptyStateOf("x", 0, 0)
        val empty = RefPicker.emptyStateOf("", 0, 0)
        val self = RefPicker.emptyStateOf("", 0, 1)

        assertNotNull(match)
        assertNotNull(empty)
        assertNotNull(self)
        // ⚠️ **三种空的引导不同** —— 混为一谈会让用户以为搜索坏了。
        assertTrue(match!!.title != empty!!.title)
        assertTrue(empty!!.title != self!!.title)
        assertTrue(match.title != self!!.title)
    }

    @Test
    fun `空态提示都给出了下一步动作`() {
        val states = listOf(
            RefPicker.emptyStateOf("x", 0, 0),
            RefPicker.emptyStateOf("", 0, 0),
            RefPicker.emptyStateOf("", 0, 1),
        )

        for (s in states) {
            assertNotNull(s)
            assertTrue(s!!.hint.isNotBlank())
        }
    }
}
