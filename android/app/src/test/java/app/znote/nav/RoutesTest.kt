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
}
