package app.znote

import android.content.Context
import android.content.SharedPreferences
import android.os.Bundle
import android.widget.Toast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.activity.ComponentActivity
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.setContent
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import app.znote.capture.CapsuleNotifier
import app.znote.capture.CaptureShortcut
import app.znote.diag.BootTrace
import app.znote.diag.CrashReporter
import app.znote.data.MotionStore
import app.znote.data.NoteStore
import app.znote.data.OnboardingStore
import app.znote.nav.Motion
import app.znote.nav.Routes
import app.znote.nav.ZNoteNavHost
import app.znote.theme.DockBar
import app.znote.theme.DockTab
import app.znote.theme.GlassBackdrop
import app.znote.theme.LastTouch
import app.znote.theme.LocalMotionLevel
import app.znote.theme.LocalZNotePalette
import app.znote.theme.MotionLevel
import app.znote.theme.SheetOverlay
import app.znote.theme.Space
import app.znote.theme.ThemeMode
import app.znote.theme.ThemeStore
import app.znote.theme.ZNoteDock
import app.znote.theme.ZNoteSnackbarHost
import app.znote.theme.ZNoteTheme
import app.znote.theme.ZNoteType
import app.znote.ui.AnimatedSheetHost
import app.znote.ui.OverlayPortal
import app.znote.ui.SheetBackdropBlur
import app.znote.ui.ErrorScreen
import app.znote.ui.QuickCaptureSheet
import app.znote.ui.SnackbarController
import app.znote.data.count
import app.znote.data.deleteBlock

/** 底栏的四个一级入口 —— 顺序必须与 `Routes.TABS` 一致。 */
private val DOCK_TABS = listOf(DockTab.Today, DockTab.Inbox, DockTab.All, DockTab.Me)

/** 根界面按返回的**二次确认窗口**（毫秒）。 */
private const val EXIT_CONFIRM_WINDOW_MS = 2_000L

/**
 * 根页（栈底 · 没有上一页可退）侧滑的**最大跟手位移**（屏宽比例 · V2.121）。
 *
 * 根页不能真的返回 → 不跟满屏，只跟着手指右移这一小段表示「收到手势」；松手 / 取消回弹。
 */
private const val ROOT_BACK_MAX_SHIFT = 0.18f

/** 根页侧滑松手 / 取消后的**回弹时长**（ms · V2.121 · `Motion.Decelerate`）。 */
private const val ROOT_BACK_SETTLE_MS = 220

/**
 * 主界面。
 *
 * 阶段 A 的首屏规格（`PRODUCT-plan.md` §5.3）：**搜索框 + 今日/最近列表**，
 * 不是类型列表，更不是功能宫格。
 *
 * ⚠️ **启动失败显示错误页，不闪退**：数据库初始化失败或上次运行崩溃时，
 *    展示可读诊断信息（用户截图即可定位），而不是让进程死掉。
 */
class MainActivity : ComponentActivity() {

    /**
     * 每次 `onResume` 递增 —— 首页列表以它为 key 重新加载。
     *
     * 捕获页保存后返回、磁贴捕获后切回 App，都靠它让列表刷新；
     * 否则列表停在旧数据上，**用户会以为没保存进去**。
     *
     * ⚠️ **必须是 Activity 字段、不能是 `remember`**：
     *    它要在 NavHost 的 destination 之外存活 —— destination 离开组合时
     *    `remember` 会被丢弃。
     */
    private val refreshToken = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as ZNoteApp
        val store = app.store
        val lastCrash = CrashReporter.lastCrash(this)
        // ⚠️ 上次启动走到哪一步 —— 崩溃记录可能因各种原因丢失（native 崩溃 / 进程被杀），
        //    这一行是**最后的位置线索**，必须一起显示给用户。
        val bootStage = BootTrace.last(this)

        // 主题偏好（跟随系统 / 深色 / 浅色）—— 存在 SharedPreferences，跨启动保留。
        // ⚠️ 不能用 `remember`（它只能在 composable 里用）—— ThemeStore 本身很轻，直接建。
        val themeStore = ThemeStore(this@MainActivity)

        setContent {
            var themeMode by remember { mutableStateOf(themeStore.mode) }
            // 动效偏好（设计稿 09）：本机 SharedPreferences 开关 + 系统动画缩放 → MotionLevel
            val motionStore = remember { MotionStore(this@MainActivity) }
            var motionLevel by remember { mutableStateOf(motionStore.level()) }
            DisposableEffect(Unit) {
                val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
                    motionLevel = motionStore.level()
                }
                motionStore.prefs.registerOnSharedPreferenceChangeListener(listener)
                onDispose { motionStore.prefs.unregisterOnSharedPreferenceChangeListener(listener) }
            }
            // 系统动画设置可能在「设置」里被改过 —— 回到前台时重读一次
            LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { motionLevel = motionStore.level() }
            // 首次启动 = 走 S22 向导 —— 此刻人还在「欢迎」页，启动路径不得再叠系统弹窗 /
            // 权限请求（捕获入口的开启统一由「我的 → 捕获入口」S14 主动发起）。
            val onboardingPending = remember {
                store != null && isOnboardingPending(this@MainActivity, store)
            }
            ZNoteTheme(themeMode = themeMode, motionLevel = motionLevel) {
                // 捕获入口 ②：只**静默注册**动态快捷方式（长按图标可见「记一条」）。
                // 不在这里弹「固定到桌面」确认框 —— 那是 S14 的「固定到桌面」按钮做的事。
                LaunchedEffect(Unit) {
                    CaptureShortcut.ensureDynamicShortcuts(this@MainActivity)
                }

                // 捕获入口 ⑤：只启动**用户此前主动开启过**的胶囊（S14 开启）。
                // 首次启动 / 向导期间不启动、不弹通知权限。
                LaunchedEffect(Unit) {
                    if (!onboardingPending &&
                        CapsuleNotifier.isEnabled(this@MainActivity) &&
                        CapsuleNotifier.hasPermission(this@MainActivity)
                    ) {
                        CapsuleNotifier.start(this@MainActivity)
                    }
                }

                MainContent(
                    store = store,
                    initError = app.initError,
                    lastCrash = lastCrash,
                    bootStage = "上次启动步骤: " + (bootStage ?: "(无记录)"),
                    trigramInfo = trigramInfo(app),
                    refreshToken = refreshToken,
                    themeMode = themeMode,
                    onThemeModeChange = { mode ->
                        themeStore.mode = mode
                        themeMode = mode
                    },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshToken.intValue++
    }

    private fun trigramInfo(app: ZNoteApp): String? = runCatching {
        val db = app.db
        "trigram 全文索引: " + if (db.trigramAvailable) {
            "可用（走 FTS5 索引）"
        } else {
            "不可用 —— 本机 SQLite 无 trigram 分词器，已降级为 LIKE 检索"
        }
    }.getOrNull()
}

/**
 * 是否应进首次设置向导（S22）—— 两个条件**全部成立**才是首次启动：
 *
 *   ① `!OnboardingStore.completed` —— 这台设备上没走完过向导；
 *   ② `store.count() == 0`        —— 库里一条数据都没有（有数据就不该把人拦在向导里）。
 *
 * ⚠️ **`SeedStore.hasSeed()` 不再参与判定**（2026-12-22 · 审计 A3）——
 *    seed 在进入向导第 ② 步（恢复码页）时就已经落盘（`OnboardingSteps.loadOrGenerateSeed`）。
 *    原来把「有 seed」当成「走完过向导」的证据 → 用户在第 ② 步划掉 App（还没抄码、
 *    也没置 completed）后，下次启动直接跳过向导进主页 → 恢复码从此再也看不到。
 *    现在只认 `completed`；第 ② 步重新进入时 `loadOrGenerateSeed` 会**复用**已存的 seed。
 *
 * ⚠️ `MainActivity` 的启动提示（Capsule / 快捷方式是否自动启动）与 `MainContent` 的
 *    起点判定**共用这一份** —— 两处各写一份条件会漂移，表现为「向导期间弹了胶囊」或反过来。
 */
internal fun isOnboardingPending(context: Context, store: NoteStore): Boolean {
    val onboarding = OnboardingStore(context)
    return !onboarding.completed && store.count() == 0
}

/**
 * 正常路径 —— **单一 Activity + NavHost**（`SPEC-screens.md` §3.2 硬性要求 #1）。
 *
 * ⚠️ **错误页在 NavHost 之外**（`SPEC-screens.md` §3.1.1 ①）：
 *    ① `store == null` 时数据库起不来 → **根本没有可导航的内容**；
 *    ② 崩溃门是**启动期模态**，不是导航目的地；
 *    ③ 现状的「不闪退」保护零风险保留。
 *
 * ⚠️ **返回键的两套机制共存，但用 `enabled` 精确互斥**：
 *
 * | 栈深 | NavHost 的 handler | 我们的 handler | 谁接管 |
 * |---|---|---|---|
 * | **1**（根界面） | **disabled** | **enabled** | 「再按一次退出」 |
 * | **> 1** | **enabled** | **disabled** | 逐级回退 |
 *
 * 两者的启用区间**不重叠** → 互斥，**不靠注册顺序碰运气**。
 * （它们确实注册进同一个 `NavigationEventDispatcher`、同优先级、LIFO ——
 * 但 `enabled` 门控让这个顺序**无关紧要**。）
 */
@Composable
private fun MainContent(
    store: NoteStore?,
    initError: String?,
    lastCrash: String?,
    bootStage: String,
    trigramInfo: String?,
    refreshToken: MutableIntState,
    themeMode: ThemeMode,
    onThemeModeChange: (ThemeMode) -> Unit,
) {
    var crashDismissed by remember { mutableStateOf(false) }
    // 2026-12-22 · B2：崩溃报告不再整屏挡主页 —— 默认照常进主页，
    // 详情从「我的 → 上次启动时崩溃了」点进来（点一次才显示下面这块整屏错误页）。
    var crashDetailOpen by remember { mutableStateOf(false) }
    val context = LocalContext.current

    // 打不开数据库 = 没有任何可用的内容 → 仍然整屏错误页（唯一保留的阻塞态）。
    if (store == null) {
        ErrorScreen(
            title = "无法打开本地数据库",
            detail = initError,
            extraInfo = bootStage + (trigramInfo?.let { "\n$it" } ?: ""),
            action = null,
        )
        return
    }

    // 用户主动点了「我的 → 上次启动时崩溃了」→ 才显示诊断页（忽略并继续 = 清除记录 + 回主页）。
    if (crashDetailOpen && lastCrash != null && !crashDismissed) {
        ErrorScreen(
            title = "上次启动时崩溃了",
            detail = lastCrash,
            extraInfo = bootStage + (trigramInfo?.let { "\n$it" } ?: ""),
            action = {
                // 黑白墨稿 26：次要动作 = 居中文字按钮（原为 M3 Button —— 也顺手清掉一处 M3 控件）
                val palette = LocalZNotePalette.current
                Text(
                    text = "忽略并继续",
                    style = ZNoteType.BodySmall.copy(fontSize = 12.5.sp),
                    color = palette.textSecondary,
                    modifier = Modifier
                        .clickable {
                            CrashReporter.clearLastCrash(context)
                            crashDismissed = true
                            crashDetailOpen = false
                        }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                )
            },
        )
        return
    }

    val navController = rememberNavController()
    val activity = LocalActivity.current

    // ---- S22 首次设置向导：起点判定（**只判一次**，`remember` 无 key）----
    //
    // 两个条件**全部成立**才是首次启动（判定本体在 `isOnboardingPending`）：
    //   ① `!OnboardingStore.completed` —— 这台设备上没走完过向导；
    //   ② `store.count() == 0`        —— 库里一条数据都没有（有数据就不该把人拦在向导里）。
    //   ⚠️ `SeedStore.hasSeed()` 不参与（2026-12-22 · A3）：第 ② 步一落盘 seed 就有了，
    //      拿它当「走完过」的证据会让中途退出的用户永久跳过向导。
    //
    // ⚠️ **必须 `remember`（无 key）**：起点只在 NavHost 首次构图时被读一次。
    //    如果每次都重算（比如 key 用 refreshToken），`completed` 一变成 true 起点就变
    //    → `NavHost` 的 `remember(route, startDestination, builder)` 命中
    //    → `setGraph` → **整个返回栈被清空**（这正是 `ZNoteNavHost` 文件头警告的那个坑）。
    val startDestination = remember {
        if (isOnboardingPending(context, store)) Routes.ONBOARDING else Routes.HOME
    }

    // ⚠️ **Material3 1.4.0 没有 `rememberSnackbarHostState()`** → 用 `remember { SnackbarHostState() }`
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val snackbar = remember(snackbarHostState, scope) {
        SnackbarController(snackbarHostState, scope)
    }

    // 「记一条」半屏（FAB 的出口 —— 原型 openCaptureSheet）
    var showCaptureSheet by remember { mutableStateOf(false) }

    // 根界面按返回 → 提示「再按一次退出」；两秒内再按才真退出
    var lastBackAt by remember { mutableLongStateOf(0L) }
    // V2.121：根页（栈底）的**侧滑跟手进度**（0..1）—— 驱动内容跟着手指右移一小段、松手回弹。
    //   此前根页的 PredictiveBackHandler 只是 `flow.collect { }` → 手势期间画面纹丝不动
    //   （「不跟手」），松手才弹 Toast。
    val rootBack = remember { Animatable(0f) }

    val currentEntry by navController.currentBackStackEntryAsState()
    val isAtRoot = currentEntry != null && navController.previousBackStackEntry == null

    // 底栏只在一级页显示。`-1` = 当前是全屏页（详情 / 搜索 / 回收站 / 导出 / 关于）
    // → 底栏隐藏，给内容让出整屏。
    val currentRoute = currentEntry?.destination?.route
    val tabIndex = Routes.TABS.indexOf(currentRoute)

    // 【V2.80 · 转场不再闪】舞台背景必须挂在**动画之外**：
    //   原来每一屏自己画 GlassBackdrop，转场时它跟着屏幕一起淡入淡出 —— 两屏 alpha 都 < 1 的
    //   中间帧会透出 NavHost 背后的**窗口底色**（`Theme.ZNote` 继承 Material.Light → 近白 #FAFAFA），
    //   深色模式下切 tab 就成了「顶部闪一下灰白」。这里在 NavHost 底下垫一层同样的舞台（静止不动），
    //   转场期间露出来的就是它 → 背景恒定，只有内容在换。
    GlassBackdrop(modifier = Modifier.fillMaxSize()) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            // 记录「最近一次触摸位置」—— ZNoteDialog（小窗口）退场缩回**入口**的锚点（V2.98）。
            // 只在 Initial pass 观察、不消费 → 不影响任何点击 / 手势。
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        event.changes.firstOrNull()?.let { LastTouch.position = it.position }
                    }
                }
            },
    ) {
        // 背景内容层 —— 任何弹层打开时整层虚化（API 31+，见 SheetBackdropBlur）。
        // 进度来自全局 SheetOverlay（V2.97：所有 ZNoteSheet / ZNoteDialog 的宿主都会上报）。
        // ⚠️ 弹层必须在它**外面**（兄弟节点，绘制在模糊层之上 → 不被模糊）。
        SheetBackdropBlur(
            progress = SheetOverlay.progress,
            modifier = Modifier
                .fillMaxSize()
                // V2.121：根页侧滑的跟手位移 —— 在**绘制阶段**读 rootBack.value（graphicsLayer 的
                //   lambda）→ 每帧只重绘、不重组。progress 为 0 时 translationX = 0（无开销）。
                .graphicsLayer {
                    translationX = rootBack.value * size.width * ROOT_BACK_MAX_SHIFT
                },
        ) {
        ZNoteNavHost(
            navController = navController,
            store = store,
            // ⚠️ **读取器函数**，不是值 —— 捕获值会把过期 token 钉进 builder
            refreshToken = { refreshToken.intValue },
            snackbar = { snackbar },
            themeMode = themeMode,
            onThemeModeChange = onThemeModeChange,
            onQuickCapture = { showCaptureSheet = true },
            // ⚠️ **跨屏刷新** —— 详情页删除后的 Snackbar「撤销」发生在回到列表之后，
            //    列表的 `LaunchedEffect(refreshToken)` 不会自己重跑 → 必须由这里递增 token。
            onRefresh = { refreshToken.intValue++ },
            // 2026-12-22 · B2：「我的 → 上次启动时崩溃了」点开诊断页
            onOpenCrash = { crashDetailOpen = true },
            startDestination = startDestination,
        )

        // V2.67：底栏出场 / 退场带动画（原本 if (tabIndex >= 0) 直接挂载/卸载，
        //        进详情 / 设置页时底栏同一帧原地消失）。退场期间保留最后选中的 tab。
        val dockSelected = remember { intArrayOf(0) }
        if (tabIndex >= 0) dockSelected[0] = tabIndex
        // 底栏出场/退场时长按动效档位压（减弱 → ≤50ms；界面动效关 → 0）
        val dockSlideMs = when (LocalMotionLevel.current) {
            MotionLevel.FULL -> Motion.MEDIUM
            MotionLevel.REDUCED -> Motion.REDUCED_MAX_MS
            MotionLevel.OFF -> 0
        }
        val dockFadeMs = when (LocalMotionLevel.current) {
            MotionLevel.FULL -> Motion.SHORT
            MotionLevel.REDUCED -> Motion.REDUCED_MAX_MS
            MotionLevel.OFF -> 0
        }
        AnimatedVisibility(
            visible = tabIndex >= 0,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically(
                animationSpec = tween(dockSlideMs, easing = Motion.Decelerate),
            ) { it } + fadeIn(tween(dockFadeMs)),
            exit = slideOutVertically(
                animationSpec = tween(dockSlideMs, easing = Motion.Accelerate),
            ) { it } + fadeOut(tween(dockFadeMs)),
        ) {
            ZNoteDock(
                tabs = DOCK_TABS,
                selectedIndex = dockSelected[0],
                modifier = Modifier
                    .navigationBarsPadding()
                    .padding(horizontal = DockBar.sideMargin)
                    .padding(bottom = DockBar.bottomMargin),
                onTabSelect = { index ->
                    // ⚠️ `TABS` 存的是 pattern（用于高亮匹配），导航要用 `tabTarget`
                    //    （`all?view=` 带参数，pattern 直接 navigate 会把 {viewId} 当字面值）。
                    val pattern = Routes.TABS[index]
                    // ⚠️ 已经在这个 tab 上就**不要 navigate**。
                    if (pattern != currentRoute) {
                        // ⚠️ **「返回 = 回上一级」**（V2.82 · 用户反馈）：
                        //    原来 `popUpTo(Routes.HOME) { saveState = true }` 让四个 tab
                        //    共享「今日」这一个根 —— 在「我的」按返回直接跳回今日，记不住
                        //    从哪个 tab 来。现在 tab 切换**进返回栈**：
                        //    ① 目标 tab 已在栈里 → 弹回那一条（浏览器式历史，不重复压栈）
                        //    ② 不在 → 压入目标 tab
                        //    → 今日→我的 返回回今日；今日→我的→全部 返回回我的→今日→再按退出。
                        val existing = navController.currentBackStack.value
                            .lastOrNull { it.destination.route == pattern }
                        if (existing != null) {
                            navController.popBackStack(existing.destination.id, inclusive = false)
                        } else {
                            navController.navigate(Routes.tabTarget(pattern)) {
                                launchSingleTop = true
                            }
                        }
                    } else {
                        // 2026-12-22 · B5：已在「全部」tab 上再点一次 → 回到默认视图（时间线）。
                        // 从今日刊头「N 项到期」跳到 `all?view=today` 时底栏高亮的是「全部」，
                        // 原来此刻再点「全部」完全没反应（pattern == currentRoute → 直接跳过）。
                        // 判定抽在 Routes.sameTabReclickTarget（纯函数 · RoutesTest 可测）。
                        val viewId = currentEntry?.arguments?.getString("viewId")
                        Routes.sameTabReclickTarget(pattern, viewId)?.let { target ->
                            navController.navigate(target) { launchSingleTop = true }
                        }
                    }
                },
                onCapture = { showCaptureSheet = true },
            )
        }

        // ⚠️ **SnackbarHost 放在 NavHost 之上** → 「删除详情页 → 退回首页 →
        //    Snackbar 仍在」，撤销按钮还能按（这是把 host 放在 NavHost 外的直接收益）。
        //    底栏在时把 Snackbar 抬到它上面，否则「撤销」按钮会被药丸盖住。
        ZNoteSnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                // ⚠️ Snackbar 也要避让系统导航栏 —— 非 tab 页 bottom padding 是 0，
                //    不加的话「撤销」会落到三键导航栏里（2026-12-19 实测）。
                .navigationBarsPadding()
                .padding(
                    bottom = when {
                        // V2.82：Snackbar 自建卡片后变高 —— 再加 FAB 上探量（fabLift），
                        //        否则卡片会压住中央「＋」按钮的上沿（实测截图）。
                        tabIndex >= 0 -> DockBar.containerHeight + DockBar.bottomMargin + Space.sm
                        // V2.67：详情页底部有 BottomBar（标记完成 / 更多）—— Snackbar 抬到它上面，
                        //        否则「已更新状态 · 撤销」会盖住操作条（此前非 tab 页 bottom 一律为 0）
                        currentRoute == Routes.BLOCK -> 56.dp
                        else -> 0.dp
                    },
                ),
        )
        } // SheetBackdropBlur

        // ---- 「记一条」半屏（FAB / 空态「记一条」按钮的出口）----
        // 原型 `openCaptureSheet()`：弹半屏、不离开当前屏；保存后关面板 + 刷新 + 可撤销。
        // V2.97：和其它半屏一样走 AnimatedSheetHost —— 进度驱动（遮罩原地淡 + 面板滑 + 背景虚化）
        AnimatedSheetHost(state = if (showCaptureSheet) Unit else null) { _ ->
            QuickCaptureSheet(
                store = store,
                onDismiss = { showCaptureSheet = false },
                onSaved = { blockId ->
                    showCaptureSheet = false
                    refreshToken.intValue++
                    snackbar.show("已存入待整理", actionLabel = "撤销") {
                        // 写库走 Dispatchers.IO（不在主线程直写 SQLite）；本 scope 是 Activity 级，
                        // 离开当前屏后仍有效（与各屏的 rememberCoroutineScope 不同）。
                        scope.launch {
                            withContext(Dispatchers.IO) { store.deleteBlock(blockId) }
                            refreshToken.intValue++
                        }
                    }
                },
            )
        }

        // ⚠️ 所有弹层的**唯一渲染出口**（V2.97 · OverlayPortal）—— 必须放在 SheetBackdropBlur
        //    之外（最上层）：各屏的 AnimatedSheetHost / AnimatedDialogHost 只在这里登记，由这里画。
        //    否则屏内弹层会被背景虚化一起糊掉。
        OverlayPortal.Host()
    }
    }

    // ⚠️⚠️ **这段必须写在 `ZNoteNavHost(...)` 之后** —— 同层组合顺序 = 注册顺序。
    //    写反了会让 NavHost 的 handler 后加入 → 它赢 → 根界面的退出确认失效。
    //    （即便如此，`enabled` 互斥仍是主防线 —— 见上面的表。）
    PredictiveBackHandler(enabled = isAtRoot) { flow ->
        try {
            // V2.121：**跟手** —— 根页没有上一页可退，也把 progress（0..1）驱动到内容右移
            //   （最多 ROOT_BACK_MAX_SHIFT 屏宽）→ 手势期间页面跟着手指走，不是纹丝不动。
            flow.collect { event -> rootBack.snapTo(event.progress.coerceIn(0f, 1f)) }
            // 走到这里 = 松手且越过了提交阈值 → 执行真正的「再按一次退出」
            val now = System.currentTimeMillis()
            if (now - lastBackAt < EXIT_CONFIRM_WINDOW_MS) {
                activity?.finish()
            } else {
                lastBackAt = now
                Toast.makeText(
                    activity,
                    R.string.exit_confirm,
                    Toast.LENGTH_SHORT,
                ).show()
            }
        } catch (e: CancellationException) {
            // 手势被取消（往回滑）→ **不返回**
            throw e
        } finally {
            // 取消（往回滑）/ 松手（提交）都**回弹**回原位。
            // ⚠️ NonCancellable：取消路径上本协程已被取消 → 不带它动画起不来（位移卡在半路）。
            withContext(NonCancellable) {
                rootBack.animateTo(
                    targetValue = 0f,
                    animationSpec = tween(durationMillis = ROOT_BACK_SETTLE_MS, easing = Motion.Decelerate),
                )
            }
        }
    }
}
