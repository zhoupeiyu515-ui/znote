package app.znote.nav

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.tween
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import app.znote.theme.LocalMotionLevel
import app.znote.theme.MotionLevel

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

    /**
     * 视图切换 —— **200ms**（`SPEC-ui.md` §3.3 转场表「视图切换（chip）」那一行）。
     *
     * ⚠️ **这不是通用时长档位** —— 上面五档（100/150/250/300/400）是
     *    `SPEC-ui.md` §3.2 的通用档；200ms 是 §3.3 里**视图切换这一行单列的值**，
     *    所以单独立一个常量，**不用 `MEDIUM`(250) 顶替**（那是「展开/折叠/筛选切换」的档）。
     */
    const val VIEW_SWITCH = 200

    /** 减弱动效的时长上限（`SPEC-ui.md` §3.6：淡入淡出 ≤ 50ms、位移取消）。 */
    const val REDUCED_MAX_MS = 50

    /**
     * 按当前 [LocalMotionLevel] 压时长 —— FULL 原值；REDUCED ≤[REDUCED_MAX_MS]；OFF 0（立即切换）。
     */
    @Composable
    fun durationFor(durationMs: Int): Int = durationMsFor(LocalMotionLevel.current, durationMs)

    /** 非 @Composable 版本（NavHost 的转场 lambda 不是 composable 上下文）。 */
    fun durationMsFor(level: MotionLevel, durationMs: Int): Int = when (level) {
        MotionLevel.FULL -> durationMs
        MotionLevel.REDUCED -> minOf(durationMs, REDUCED_MAX_MS)
        MotionLevel.OFF -> 0
    }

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
     * 列表 → 详情 的**降级**转场：交叉淡入 + 8dp 上移（`SPEC-ui.md` §3.3 的降级写法）。
     *
     * ⚠️ **为什么是降级**：navigation-compose 2.10.2 **不集成** `SharedTransitionLayout`
     *    → 共享元素需手写 `SharedTransitionLayout { NavHost { … } }` + `Modifier.sharedElement`，
     *    属 `SPEC-ui` 的 **B-4** 批次。§3.3 明确允许降级且**不得因此阻塞阶段 B**。
     *
     * ⚠️ V2.80：原来写的是 `it / 4`（**屏高的 25%**，约 600px）—— 与 §3.3 的「8dp」不符，
     *    而且整屏大幅位移会把屏幕顶部露出来（深色下透出近白的窗口底色 → 切 tab 闪一下）。
     *    改为由调用方传进来的 8dp 像素值（这里不是 @Composable，拿不到 LocalDensity）。
     */
    fun crossFadeUp(
        level: MotionLevel = MotionLevel.FULL,
        liftPx: Int = 0,
        durationMs: Int = STANDARD,
    ): EnterTransition =
        when (level) {
            MotionLevel.FULL ->
                fadeIn(tween(durationMillis = durationMs, easing = Standard)) +
                    slideInVertically(tween(durationMillis = durationMs, easing = Standard)) { liftPx }
            MotionLevel.REDUCED, MotionLevel.OFF ->
                fadeIn(tween(durationMillis = durationMsFor(level, durationMs), easing = Standard))
        }

    /** 与 [crossFadeUp] 对应的退出转场。 */
    fun crossFadeOut(
        level: MotionLevel = MotionLevel.FULL,
        liftPx: Int = 0,
        durationMs: Int = STANDARD,
    ): ExitTransition =
        when (level) {
            MotionLevel.FULL ->
                fadeOut(tween(durationMillis = durationMs, easing = Standard)) +
                    slideOutVertically(tween(durationMillis = durationMs, easing = Standard)) { liftPx }
            MotionLevel.REDUCED, MotionLevel.OFF ->
                fadeOut(tween(durationMillis = durationMsFor(level, durationMs), easing = Standard))
        }

    /**
     * **返回（pop）时上一页的进入转场** —— 淡入 + 从上方 8dp 落到原位。
     *
     * ⚠️ V2.67：此前所有路由的 `popEnterTransition` 也用 [crossFadeUp]（从下方上浮）→
     *    返回时「方向」和前进一模一样，看着像又往前走了一层。返回改为自上而下，
     *    与 push 的「自下而上」方向相反。时长 / 缓动与 [crossFadeUp] 同源。
     */
    fun crossFadeFromTop(
        level: MotionLevel = MotionLevel.FULL,
        liftPx: Int = 0,
        durationMs: Int = STANDARD,
    ): EnterTransition =
        when (level) {
            MotionLevel.FULL ->
                fadeIn(tween(durationMillis = durationMs, easing = Standard)) +
                    slideInVertically(tween(durationMillis = durationMs, easing = Standard)) { -liftPx }
            MotionLevel.REDUCED, MotionLevel.OFF ->
                fadeIn(tween(durationMillis = durationMsFor(level, durationMs), easing = Standard))
        }

    /**
     * 视图切换 —— 淡入淡出 + 8dp 上移，**[VIEW_SWITCH]ms**（`SPEC-ui.md` §3.3）。
     *
     * ⚠️ **这是「内容级」转场**，不是屏幕转场 —— 用在 `AnimatedContent` 里包裹
     *    列表区（`ui/AllScreen.kt`）。SPEC §3.3 说的是「**列表内容**淡入淡出 + 8dp 上移」。
     * ⚠️ **8dp = `it` 的偏移量** → 进入时内容从下方 8dp 处滑入 = 视觉上「往上顶」。
     */
    @Composable
    fun viewSwitchIn(): EnterTransition {
        val density = LocalDensity.current
        return when (LocalMotionLevel.current) {
            MotionLevel.FULL -> fadeIn(tween(durationMillis = VIEW_SWITCH, easing = Standard)) +
                slideInVertically(tween(durationMillis = VIEW_SWITCH, easing = Standard)) {
                    with(density) { 8.dp.roundToPx() }
                }
            MotionLevel.REDUCED -> fadeIn(tween(durationMillis = durationFor(VIEW_SWITCH), easing = Standard))
            MotionLevel.OFF -> EnterTransition.None
        }
    }

    /** 视图切换的退出（向下 8dp，与进入方向相反）。 */
    @Composable
    fun viewSwitchOut(): ExitTransition {
        val density = LocalDensity.current
        return when (LocalMotionLevel.current) {
            MotionLevel.FULL -> fadeOut(tween(durationMillis = VIEW_SWITCH, easing = Standard)) +
                slideOutVertically(tween(durationMillis = VIEW_SWITCH, easing = Standard)) {
                    -with(density) { 8.dp.roundToPx() }
                }
            MotionLevel.REDUCED -> fadeOut(tween(durationMillis = durationFor(VIEW_SWITCH), easing = Standard))
            MotionLevel.OFF -> ExitTransition.None
        }
    }

    /**
     * 搜索模式 —— 淡入淡出**不位移**，150ms（SPEC-ui §3.3）。
     *
     * ⚠️ **只用于「进入搜索模式」这条路由**（旧深链 `search?q=` 落地）。
     *    搜索本身是**就地过滤、不换屏**（`SPEC-screens.md:201`）→ 在屏里输入时
     *    **没有转场**，只是当前屏的内容变了。
     */
    fun searchIn(level: MotionLevel = MotionLevel.FULL): EnterTransition = when (level) {
        MotionLevel.FULL -> fadeIn(tween(durationMillis = SHORT, easing = Standard))
        MotionLevel.REDUCED -> fadeIn(tween(durationMillis = durationMsFor(level, SHORT), easing = Standard))
        MotionLevel.OFF -> EnterTransition.None
    }

    /** 搜索模式的退出。 */
    fun searchOut(level: MotionLevel = MotionLevel.FULL): ExitTransition = when (level) {
        MotionLevel.FULL -> fadeOut(tween(durationMillis = SHORT, easing = Standard))
        MotionLevel.REDUCED -> fadeOut(tween(durationMillis = durationMsFor(level, SHORT), easing = Standard))
        MotionLevel.OFF -> ExitTransition.None
    }

    /** 底部弹层 —— 上滑 + 淡入 250ms decelerate（SPEC-ui §3.3）。 */
    fun sheetIn(level: MotionLevel = MotionLevel.FULL): EnterTransition = when (level) {
        MotionLevel.FULL ->
            fadeIn(tween(durationMillis = MEDIUM, easing = Decelerate)) +
                slideInVertically(tween(durationMillis = MEDIUM, easing = Decelerate)) { it }
        MotionLevel.REDUCED -> fadeIn(tween(durationMillis = durationMsFor(level, MEDIUM), easing = Decelerate))
        MotionLevel.OFF -> EnterTransition.None
    }

    /** 底部弹层的退出。 */
    fun sheetOut(level: MotionLevel = MotionLevel.FULL): ExitTransition = when (level) {
        MotionLevel.FULL ->
            fadeOut(tween(durationMillis = MEDIUM, easing = Accelerate)) +
                slideOutVertically(tween(durationMillis = MEDIUM, easing = Accelerate)) { it }
        MotionLevel.REDUCED -> fadeOut(tween(durationMillis = durationMsFor(level, MEDIUM), easing = Accelerate))
        MotionLevel.OFF -> ExitTransition.None
    }

    // ------------------------------------------------- 常规整页 · 前进 = 左右平移（V2.98）
    //
    // **前进**：新页整屏从右滑入，旧页向左让位 1/3 屏（叠在新页下面）。
    //
    // ⚠️ **纯位移，不叠 fadeIn** —— V2.80 踩过的「深色切页顶部闪灰白」根因是
    //    两页 alpha 同时 < 1 的中间帧透出窗口底色（近白）；左右平移两端始终满不透明、
    //    屏幕被两页拼接盖满 → 背景恒定不露底。
    // ⚠️ 时长 / 缓动：`STANDARD`(300ms) + `Standard` 曲线 —— iOS/Alma 手机端 push 的手感。
    //
    // ⚠️ **返回不是平移** —— 返回（点返回键 / 顶栏返回钮 / 侧滑手势）统一是「整页缩小 → 消失」，
    //    见下面的 `pagePopExit()` / `predictiveBackExit()`（V2.111 统一；此前是两种动画共存）。

    /** 常规整页 · **前进**（新页进入）—— 从屏幕右侧整屏滑入。 */
    fun pageEnter(level: MotionLevel = MotionLevel.FULL): EnterTransition = when (level) {
        MotionLevel.FULL -> slideInHorizontally(tween(durationMillis = STANDARD, easing = Standard)) { it }
        MotionLevel.REDUCED -> fadeIn(tween(durationMillis = durationMsFor(level, STANDARD), easing = Standard))
        MotionLevel.OFF -> EnterTransition.None
    }

    /** 常规整页 · **前进**（旧页让位）—— 向左退 1/3 屏（新页从右侧盖过来）。 */
    fun pageExit(level: MotionLevel = MotionLevel.FULL): ExitTransition = when (level) {
        MotionLevel.FULL -> slideOutHorizontally(tween(durationMillis = STANDARD, easing = Standard)) { -it / 3 }
        MotionLevel.REDUCED -> fadeOut(tween(durationMillis = durationMsFor(level, STANDARD), easing = Standard))
        MotionLevel.OFF -> ExitTransition.None
    }

    // ------------------------------------------------------ 返回 · 左右平移（2026-12-24 统一）
    //
    // **所有返回都是前进的反向**，与前进（进入 = 从右滑入 / 旧页向左让 1/3）对称：
    //   当前页向右滑出（`pagePopExit`）· 上一页从左侧滑回 1/3（`pagePopEnter`）。
    //   · 点返回键 / 顶栏返回钮 → `pagePopExit()`（+ `pagePopEnter()`）
    //   · 手指从屏幕边缘滑返回（predictive back，跟手）→ 同一套（`predictiveBackExit/Enter`）
    //   · ⚠️ V2.125 · D78：**底栏四个一级页之间（含 pop 回已有 tab）不再走这套** →
    //     直接切换（`EnterTransition.None` / `ExitTransition.None`，见 `ZNoteNavHost` 的 `Routes.isTabSwitch`）
    //
    // 2026-12-24：原先「返回 = 整页缩小到 0.7」（V2.111 / D72）与 tab 之间的「左右平移」
    //   并存 → 同一个「返回」有两种动画、连点还卡（spring 无固定时长 + popEnter 直接 None）。
    //   用户拍板统一为**左右平移**（D74）—— 时长固定 300ms（可被打断、可预期），
    //   `popEnter` 也有反向滑入（不再「啪」地闪现）。「缩小」那套与 PageClip 圆角一起撤掉。
    //   底栏一级页之间的切换后来按用户反馈改为直接跳转（V2.125 · D78），其余转场不变。

    /** 常规整页 · **返回**（上一页）—— 从左侧滑回 1/3（前进时旧页让位的反向）。 */
    fun pagePopEnter(level: MotionLevel = MotionLevel.FULL): EnterTransition = when (level) {
        MotionLevel.FULL ->
            slideInHorizontally(tween(durationMillis = STANDARD, easing = Standard)) { -it / 3 }
        MotionLevel.REDUCED -> fadeIn(tween(durationMillis = durationMsFor(level, STANDARD), easing = Standard))
        MotionLevel.OFF -> EnterTransition.None
    }

    /** 常规整页 · **返回**（当前页退出）—— 整页向右滑出（前进的反向）。 */
    fun pagePopExit(level: MotionLevel = MotionLevel.FULL): ExitTransition = when (level) {
        MotionLevel.FULL -> slideOutHorizontally(tween(durationMillis = STANDARD, easing = Standard)) { it }
        MotionLevel.REDUCED -> fadeOut(tween(durationMillis = durationMsFor(level, STANDARD), easing = Standard))
        MotionLevel.OFF -> ExitTransition.None
    }

    /**
     * 预测性返回（侧滑）· 当前页退出 —— 与 [pagePopExit] 同一套左右平移，但**跟手用线性**（V2.121）。
     *
     * ⚠️ **为什么不用 `Standard` 曲线**：侧滑是**手指驱动**的 —— navigation-compose 把手势 progress
     *    （0..1）映射到 `SeekableTransitionState` 的 play time 上，而 `tween` 的 easing 作用在时间上
     *    → 套到手势进度就变味：`Standard(0.2, 0, 0, 1)` 前段很缓 → **手指已经划出一段、页面几乎不动**
     *    （= 不跟手）。线性（[Linear]）→ 手指划多少、页面走多少（1:1）。
     * ⚠️ 松手后的 settle 走同一条 spec（线性 · [MEDIUM]ms）—— 同一个 transition 同时服务 seek 与
     *    settle，Compose 没给「seeking 时换曲线」的入口；250ms 线性收尾比 300ms 的 ease 更利落。
     *    点返回键 / 底栏 pop 仍走 [pagePopExit]（Standard · 300ms）。
     * ⚠️ 减弱动效 / 关闭 → 退回 [pagePopExit]（≤50ms 淡出 / 立即）。
     */
    fun predictiveBackExit(level: MotionLevel = MotionLevel.FULL): ExitTransition = when (level) {
        MotionLevel.FULL -> slideOutHorizontally(tween(durationMillis = MEDIUM, easing = Linear)) { it }
        MotionLevel.REDUCED, MotionLevel.OFF -> pagePopExit(level)
    }

    /** 预测性返回（侧滑）· 上一页 —— 与 [pagePopEnter] 同一套（从左侧滑回 1/3），同样线性跟手（V2.121）。 */
    fun predictiveBackEnter(level: MotionLevel = MotionLevel.FULL): EnterTransition = when (level) {
        MotionLevel.FULL -> slideInHorizontally(tween(durationMillis = MEDIUM, easing = Linear)) { -it / 3 }
        MotionLevel.REDUCED, MotionLevel.OFF -> pagePopEnter(level)
    }
}
