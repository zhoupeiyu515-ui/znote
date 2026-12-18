package app.znote.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * 视图切换转场的**判定规则**测试 —— **T-P1-04**（视图切换转场）。
 *
 * ## 测的是「规则」，不是「动画」
 *
 * `AnimatedContent` 的转场在 JVM 上没法断言，但**该用哪种转场**可以：
 * - 切视图 = 换维度 → 淡入淡出 + **8dp 上移**（`SPEC-ui.md` §3.3）；
 * - 搜索态变化 = 就地过滤 → **纯淡入淡出，无位移**（`SPEC-ui.md` §3.4）。
 *
 * ⚠️ 这两条**搞反了就是错的交互** —— 搜索时列表整体上移会像「换屏」，
 * 而切视图不上移就少了 SPEC 要求的「换维度」暗示。
 *
 * ⚠️ 本测试**不测**动画参数本身（200ms / 8dp / standard 在 `Motion.kt` 里，
 *    是 Compose 类型，JVM 上构造不了）—— 测的是**选择哪种转场**的判定。
 */
class ViewTransitionTest {

    @Test
    fun `切视图用上移转场`() {
        assertEquals(
            ViewTransitionKind.VIEW_SWITCH,
            viewTransitionKind(ViewContentKey(viewId = "timeline", isSearching = false)),
        )
    }

    @Test
    fun `切到预置视图也用上移转场`() {
        // Rust 的预置视图 id（如 "overdue"）与 UI 层的 "timeline" 同等对待
        assertEquals(
            ViewTransitionKind.VIEW_SWITCH,
            viewTransitionKind(ViewContentKey(viewId = "overdue", isSearching = false)),
        )
    }

    @Test
    fun `搜索态用纯淡入淡出`() {
        assertEquals(
            ViewTransitionKind.SEARCH_FADE,
            viewTransitionKind(ViewContentKey(viewId = "timeline", isSearching = true)),
        )
    }

    @Test
    fun `搜索态优先于视图`() {
        // ⚠️ **搜索态优先** —— 即使视图 id 也变了，只要目标态带搜索词，
        //    走的就是「就地过滤」的淡入淡出（不是 8dp 上移）。
        assertEquals(
            ViewTransitionKind.SEARCH_FADE,
            viewTransitionKind(ViewContentKey(viewId = "overdue", isSearching = true)),
        )
    }

    @Test
    fun `视图变化会被状态键察觉`() {
        // ⚠️ **只用视图 id 会漏掉搜索态变化** → 搜索结果硬切出来，没有转场。
        //    合成状态键后，两种变化都能被 `AnimatedContent` 察觉。
        assertNotEquals(
            ViewContentKey(viewId = "timeline", isSearching = false),
            ViewContentKey(viewId = "timeline", isSearching = true),
        )
    }

    @Test
    fun `视图变化也会被状态键察觉`() {
        assertNotEquals(
            ViewContentKey(viewId = "timeline", isSearching = false),
            ViewContentKey(viewId = "overdue", isSearching = false),
        )
    }

    @Test
    fun `状态完全相同时键相等`() {
        // ⚠️ 键相等 → `AnimatedContent` **不播转场** → 避免无意义的动画。
        assertEquals(
            ViewContentKey(viewId = "timeline", isSearching = false),
            ViewContentKey(viewId = "timeline", isSearching = false),
        )
    }
}
