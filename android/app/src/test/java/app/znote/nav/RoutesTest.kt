package app.znote.nav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    // ---- S22 首次设置向导（B-1d）----

    @Test
    fun `首次设置向导不在底栏里`() {
        // 路由名与 `SPEC-screens.md` §3.1 一致
        assertEquals("onboarding", Routes.ONBOARDING)
        // ⚠️ 不在 `TABS` → `MainActivity` 的 `tabIndex = -1` → **整屏没有底栏**：
        //    一次性流程不该让人中途跳去别的 tab（跳走就再也回不来了）。
        assertFalse("向导不能出现在底栏", Routes.TABS.contains(Routes.ONBOARDING))
    }

    // ---- S17 隐私与明文窗口（V2.72）----

    @Test
    fun `隐私屏的路由名与规格一致且不在底栏里`() {
        // 路由名与 `SPEC-screens.md` §3.1 路由表一致
        assertEquals("settings/privacy", Routes.SETTINGS_PRIVACY)
        // ⚠️ 设置子页 → 不在 `TABS` → 底栏不显示（二级全屏页，返回逐级回退）
        assertFalse("设置子页不能出现在底栏", Routes.TABS.contains(Routes.SETTINGS_PRIVACY))
    }

    // ---- B5（2026-12-22）：已在「全部」tab 上再点一次「全部」→ 回默认时间线 ----

    @Test
    fun `已在全部tab再点全部_非默认视图回时间线_默认视图不动作`() {
        // 从今日刊头「N 项到期」进来 → all?view=today → 再点底栏「全部」→ 回默认时间线
        assertEquals("all?view=timeline", Routes.sameTabReclickTarget(Routes.ALL, "today"))
        // 本来就在默认视图 / 没有视图参数 → 不导航
        assertEquals(null, Routes.sameTabReclickTarget(Routes.ALL, Routes.DEFAULT_ALL_VIEW))
        assertEquals(null, Routes.sameTabReclickTarget(Routes.ALL, null))
        assertEquals(null, Routes.sameTabReclickTarget(Routes.ALL, ""))
        // 别的 tab 不归它管
        assertEquals(null, Routes.sameTabReclickTarget(Routes.HOME, "today"))
        assertEquals(null, Routes.sameTabReclickTarget(Routes.ME, "today"))
    }

    // ---- V2.125 · D78：底栏四个一级页之间切换 = 直接跳转、无转场 ----

    @Test
    fun `底栏四个一级页之间互相切换算 tab 切换`() {
        for (from in Routes.TABS) {
            for (to in Routes.TABS) {
                assertTrue("$from → $to 应判 tab 切换", Routes.isTabSwitch(from, to))
            }
        }
        // 「全部」带参数：destination.route 仍是 `all?view={viewId}` pattern → 已含在 TABS
        assertTrue(Routes.isTabSwitch(Routes.HOME, Routes.ALL))
        assertTrue(Routes.isTabSwitch(Routes.INBOX, Routes.ME))
    }

    @Test
    fun `进出详情或设置页不算 tab 切换`() {
        // 一级页 ↔ 详情 / 设置 / 搜索 / 回收站 → 仍走左右平移
        assertFalse(Routes.isTabSwitch(Routes.HOME, Routes.BLOCK))
        assertFalse(Routes.isTabSwitch(Routes.BLOCK, Routes.HOME))
        assertFalse(Routes.isTabSwitch(Routes.ME, Routes.SETTINGS_PRIVACY))
        assertFalse(Routes.isTabSwitch(Routes.SETTINGS_PRIVACY, Routes.ME))
        assertFalse(Routes.isTabSwitch(Routes.ALL, Routes.SEARCH))
        assertFalse(Routes.isTabSwitch(Routes.ME, Routes.TRASH))
        // 缺失 route → 不算（不吞掉转场）
        assertFalse(Routes.isTabSwitch(null, Routes.HOME))
        assertFalse(Routes.isTabSwitch(Routes.HOME, null))
        assertFalse(Routes.isTabSwitch(null, null))
    }
}
