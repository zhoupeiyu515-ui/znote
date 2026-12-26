package app.znote.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * 「全部」屏时间线的显示规则（纯函数）：
 * - 整屏同状态时状态点零信息 → 不画（[statusesWorthShowing] · V2.118）
 * - 段标「今天 / 昨天」用相对词，不再和上方日期条重复印月日 + 周几（[dayHeading] · V2.118）
 * - 选中某一天的头部副标题：跨年要带年份（[daySubtitle] · V2.123）
 */
class AllScreenPartsTest {

    @Test
    fun `全同状态的列表不画状态点`() {
        assertFalse(statusesWorthShowing(listOf("inbox", "inbox", "inbox")))
    }

    @Test
    fun `全 null 也不画状态点`() {
        assertFalse(statusesWorthShowing(listOf(null, null)))
    }

    @Test
    fun `状态有差异才画状态点`() {
        assertTrue(statusesWorthShowing(listOf("inbox", "open")))
        assertTrue(statusesWorthShowing(listOf("inbox", null)))
    }

    @Test
    fun `空列表不画状态点`() {
        assertFalse(statusesWorthShowing(emptyList()))
    }

    @Test
    fun `段标今天和昨天用相对词`() {
        val today = LocalDate.of(2026, 12, 24)
        assertEquals("今天", dayHeading(today, today))
        assertEquals("昨天", dayHeading(LocalDate.of(2026, 12, 23), today))
    }

    @Test
    fun `更早的日期段标带月日和星期`() {
        val today = LocalDate.of(2026, 12, 24)
        // 2026-12-22 = 周二
        assertEquals("12 月 22 日 · 二", dayHeading(LocalDate.of(2026, 12, 22), today))
    }

    // ---- V2.123：时间线「选中某一天」的头部副标题（跨年要带年份）----

    @Test
    fun `同一年选中某天时副标题不带年份`() {
        val today = LocalDate.of(2026, 12, 24)
        assertEquals("10 月 15 日 · 3 条", daySubtitle(LocalDate.of(2026, 10, 15), 3, today))
    }

    @Test
    fun `跨年选中某天时副标题带年份`() {
        // 走查：跳到 2025-10-15 与今天 10-15 文案逐字相同 → 看不出在看一年前的东西
        val today = LocalDate.of(2026, 12, 24)
        assertEquals("2025 年 10 月 15 日 · 3 条", daySubtitle(LocalDate.of(2025, 10, 15), 3, today))
    }

    @Test
    fun `同月同日的跨年被年份区分开`() {
        val today = LocalDate.of(2026, 10, 15)
        assertEquals("10 月 15 日 · 0 条", daySubtitle(LocalDate.of(2026, 10, 15), 0, today))
        assertEquals("2025 年 10 月 15 日 · 0 条", daySubtitle(LocalDate.of(2025, 10, 15), 0, today))
    }

    @Test
    fun `没有条目的一天也给出完整副标题`() {
        assertEquals("9 月 1 日 · 0 条", daySubtitle(LocalDate.of(2026, 9, 1), 0, LocalDate.of(2026, 12, 24)))
    }

    // ---- V2.124 · ① 「筛选」页签：再点当前选中的胶囊 → 取消选中（回全部条目）----

    @Test
    fun `点当前选中的筛选胶囊会取消选中`() {
        // 之前 `selectView` 里 `if (id == currentViewId) return` → 点了没反应，回不到全量
        assertEquals(ALL_ENTRIES_VIEW, filterChipTarget("today", "today"))
        assertEquals(ALL_ENTRIES_VIEW, filterChipTarget("inbox", "inbox"))
    }

    @Test
    fun `点别的筛选胶囊就是切到它`() {
        assertEquals("week", filterChipTarget("today", "week"))
        assertEquals("today", filterChipTarget(ALL_ENTRIES_VIEW, "today"))
    }

    @Test
    fun `无选中态不是任何预置视图`() {
        // 「无选中」不能是空串（空串会被导航参数默认值吞掉 → 落回时间线）
        assertTrue(ALL_ENTRIES_VIEW.isNotBlank())
        // 也不能撞上 Rust 的预置视图 id / UI 视图 id（否则 chip 行会有一颗「假选中」的胶囊）
        val existingViewIds = listOf(
            "inbox", "today", "week", "overdue", "no_due", "done", "by_type", "recent",
            "timeline",
        )
        assertFalse(ALL_ENTRIES_VIEW in existingViewIds)
    }

    // ---- V2.124 · ② 「按类型」不再隐藏 0 条的类型 ----

    private fun type(id: String, label: String = id) = app.znote.model.TypeDef(
        typeId = id,
        label = label,
        icon = null,
        props = emptyList(),
        defaults = emptyMap(),
        sortSpec = app.znote.model.SortSpec(
            primary = app.znote.model.SortKey("body", app.znote.model.Dir.ASC),
            fallback = null,
        ),
        schemaVersion = 1,
    )

    private fun block(id: String, typeId: String) = app.znote.data.BlockSummary(
        id = id,
        typeId = typeId,
        body = id,
        status = null,
        updatedAt = 0L,
    )

    @Test
    fun `按类型分组保留零条的类型`() {
        val types = listOf(type("todo", "待办"), type("book", "藏书"))
        val groups = byTypeGroups(types, listOf(block("a", "todo")))
        assertEquals(2, groups.size)
        assertEquals(listOf("todo", "book"), groups.map { it.first.typeId })
        assertEquals(1, groups[0].second.size)
        assertTrue("0 条的自建类型也要在分组里（否则永远看不见）", groups[1].second.isEmpty())
    }

    @Test
    fun `按类型分组条数归到各自的类型`() {
        val types = listOf(type("todo"), type("book"))
        val groups = byTypeGroups(
            types,
            listOf(block("a", "todo"), block("b", "book"), block("c", "book")),
        )
        assertEquals(listOf("a"), groups[0].second.map { it.id })
        assertEquals(listOf("b", "c"), groups[1].second.map { it.id })
    }
}
