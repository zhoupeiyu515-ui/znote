package app.znote.nav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 路由表的纯逻辑测试。
 *
 * ⚠️ **URL 编码是这里唯一的真风险** —— 搜索词里可能有 `?` / `&` / 空格 / 中文标点，
 *    不编码会被 NavController 截断（查询串变形 → 搜到别的东西）。
 */
class RoutesTest {

    @Test
    fun `搜索路由对查询词做 URL 编码`() {
        assertEquals("search?q=%E4%BD%A0%E5%A5%BD", Routes.search("你好"))
        assertEquals("search?q=a%20b", Routes.search("a b"))
        // `?` 与 `&` 是查询串的分隔符 → 不编码就会被截断
        assertEquals("search?q=a%3Fb", Routes.search("a?b"))
        assertEquals("search?q=a%26b", Routes.search("a&b"))
        assertEquals("search?q=", Routes.search(""))
    }

    @Test
    fun `条目路由直接拼 ID`() {
        assertEquals("block/01ABCDEFGHJKMNPQRSTVWXYZ01", Routes.block("01ABCDEFGHJKMNPQRSTVWXYZ01"))
    }

    @Test
    fun `已登记的路由都是唯一的`() {
        val routes = listOf(
            Routes.HOME,
            Routes.SEARCH,
            Routes.BLOCK,
            Routes.TRASH,
            Routes.SETTINGS_ABOUT,
        )
        assertEquals("路由不能重复", routes.size, routes.toSet().size)
        assertTrue("必须登记首屏", routes.contains(Routes.HOME))
    }

    // ---- v1.3 导航定案（D38）：底栏第 3 格是「全部」，时间线降为它内部的一个视图 ----

    @Test
    fun `底栏四格顺序是 今日 待整理 全部 我的`() {
        // ⚠️ 顺序即 tab 顺序 —— 改了这里必须同时改 `DOCK_TABS` 的 DockTab 列表
        assertEquals(
            listOf(Routes.HOME, Routes.INBOX, Routes.ALL, Routes.ME),
            Routes.TABS,
        )
    }

    @Test
    fun `底栏 pattern 不能直接拿去 navigate 带参数的 all`() {
        // `all` 带查询参数：把 pattern 原样 navigate 会把 `{viewId}` 当字面值传进去
        // → 落在一个不存在的视图上（空屏 = 死路）。必须经 `tabTarget` 转换。
        assertEquals("all?view=timeline", Routes.tabTarget(Routes.ALL))
        assertEquals(Routes.HOME, Routes.tabTarget(Routes.HOME))
    }

    @Test
    fun `all 路由默认落在时间线视图`() {
        assertEquals("all?view=timeline", Routes.all())
        assertEquals("all?view=overdue", Routes.all("overdue"))
    }

    // ---- S02 下线为独立屏（D61）· 旧深链仍要落地 ----

    @Test
    fun `旧搜索深链的 URL 形态不变`() {
        // ⚠️ **URL 必须保留**（`SPEC-screens.md:597`）：旧深链与分享链接要仍能落地。
        //    下线的是「独立搜索屏」，不是这条 URL。
        assertEquals("search?q={q}", Routes.SEARCH)
    }

    @Test
    fun `搜索深链与全部屏是两条不同的路由`() {
        // ⚠️ 搜索深链是 `all?view=` 的**别名**（不是同一个 pattern）：
        //    它多带一个 `q` 参数 → 落地时预填搜索词。
        assertTrue("搜索深链必须是独立 pattern", Routes.SEARCH != Routes.ALL)
        assertTrue("搜索深链必须带 q 参数", Routes.SEARCH.contains("q"))
    }
}
