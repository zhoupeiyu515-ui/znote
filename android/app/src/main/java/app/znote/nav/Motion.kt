package app.znote.nav

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.tween
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

/**
 * 动效 token —— **`docs/SPEC-ui.md` §3.2 / §3.3 的唯一代码落点**。
 *
 * ⚠️ **Material3 1.4.0 的 `MotionScheme` 是 `internal interface`**（不在公开 API 里）
 *    → 拿不到 → 一律显式 `tween(durationMillis = durationMillis, easing = easing)`（SPEC-ui §3.2 的兜底分支）。
 *
 * ⚠️ **时长不进 `design-tokens.json`** —— 颜色/尺寸跨端共享，**时长跨端不共享**
 *    （Web 侧用自己的惯例）。
 */
object Motion {

    // ---------------------------------------------------------- 时长（ms）

    /** 极短 —— 状态点变色、图标切换。 */
    const val EXTRA_SHORT = 100

    /** 短 —— chip 选中、checkbox、Snackbar 进出、捕获页关闭。 */
    const val SHORT = 150

    /** 中 —— 展开/折叠、筛选切换、底部弹层、FAB 展开。 */
    const val MEDIUM = 250

    /** 标准 —— 屏幕转场、对话框、共享元素。 */
    const val STANDARD = 300

    /** 长 —— 容器转场、跨层级共享元素。 */
    const val LONG = 400

    // ---------------------------------------------------------- 缓动

    /** standard —— 屏幕内的位置/尺寸变化（两端都慢、中间快）。 */
    val Standard: Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

    /** decelerate —— **进入**（元素飞入、Snackbar 弹入）。 */
    val Decelerate: Easing = CubicBezierEasing(0f, 0f, 0f, 1f)

    /** accelerate —— **退出**（元素飞出、页面关闭）。 */
    val Accelerate: Easing = CubicBezierEasing(0.3f, 0f, 1f, 1f)

    /** linear —— **仅用于连续进度**（进度条、加载指示）。 */
    val Linear: Easing = androidx.compose.animation.core.LinearEasing

    // ---------------------------------------------------------- 转场

    /**
     * 列表 → 详情 的**降级**转场：交叉淡入 + 8dp 上移。
     *
     * ⚠️ **为什么是降级**：navigation-compose 2.10.2 **不集成** `SharedTransitionLayout`
     *    → 共享元素需手写 `SharedTransitionLayout { NavHost { … } }` + `Modifier.sharedElement`，
     *    属 `SPEC-ui` 的 **B-4** 批次。§3.3 明确允许降级且**不得因此阻塞阶段 B**。
     */
    fun crossFadeUp(durationMs: Int = STANDARD): EnterTransition =
        fadeIn(tween(durationMillis = durationMs, easing = Standard)) +
            slideInVertically(tween(durationMillis = durationMs, easing = Standard)) { it / 4 }

    /** 与 [crossFadeUp] 对应的退出转场。 */
    fun crossFadeOut(durationMs: Int = STANDARD): ExitTransition =
        fadeOut(tween(durationMillis = durationMs, easing = Standard)) +
            slideOutVertically(tween(durationMillis = durationMs, easing = Standard)) { it / 4 }

    /** 视图切换 —— 淡入淡出 + 8dp 上移，**200ms**（SPEC-ui §3.3）。 */
    @Composable
    fun viewSwitchIn(): EnterTransition {
        val density = LocalDensity.current
        return fadeIn(tween(durationMillis = 200, easing = Standard)) +
            slideInVertically(tween(durationMillis = 200, easing = Standard)) { with(density) { 8.dp.roundToPx() } }
    }

    /** 视图切换的退出。 */
    @Composable
    fun viewSwitchOut(): ExitTransition {
        val density = LocalDensity.current
        return fadeOut(tween(durationMillis = 200, easing = Standard)) +
            slideOutVertically(tween(durationMillis = 200, easing = Standard)) { -with(density) { 8.dp.roundToPx() } }
    }

    /** 搜索结果 —— 淡入淡出**不位移**，150ms（SPEC-ui §3.3）。 */
    fun searchIn(): EnterTransition = fadeIn(tween(durationMillis = SHORT, easing = Standard))

    /** 搜索结果的退出。 */
    fun searchOut(): ExitTransition = fadeOut(tween(durationMillis = SHORT, easing = Standard))

    /** 底部弹层 —— 上滑 + 淡入 250ms decelerate（SPEC-ui §3.3）。 */
    fun sheetIn(): EnterTransition =
        fadeIn(tween(durationMillis = MEDIUM, easing = Decelerate)) +
            slideInVertically(tween(durationMillis = MEDIUM, easing = Decelerate)) { it }

    /** 底部弹层的退出。 */
    fun sheetOut(): ExitTransition =
        fadeOut(tween(durationMillis = MEDIUM, easing = Accelerate)) +
            slideOutVertically(tween(durationMillis = MEDIUM, easing = Accelerate)) { it }
}
