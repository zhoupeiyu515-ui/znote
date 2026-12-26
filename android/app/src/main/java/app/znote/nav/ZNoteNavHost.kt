package app.znote.nav

import android.os.SystemClock
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.navigation.NamedNavArgument
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import app.znote.data.NoteStore
import app.znote.ui.AboutUpdateScreen
import app.znote.ui.AllScreen
import app.znote.ui.BlockDetailScreen
import app.znote.ui.CaptureSettingsScreen
import app.znote.ui.HomeScreen
import app.znote.ui.InboxScreen
import app.znote.ui.MeScreen
import app.znote.ui.OnboardingScreen
import app.znote.ui.PrivacyScreen
import app.znote.ui.ReminderScreen
import app.znote.ui.StorageScreen
import app.znote.ui.TypesScreen
import app.znote.ui.SnackbarController
import app.znote.ui.ExportScreen
import app.znote.ui.TrashScreen
import app.znote.theme.ThemeMode

/** 返回去抖窗口（ms）—— 快速连点「←」只退一层。 */
private const val BACK_DEBOUNCE_MS = 150L

/**
 * 应用内的导航宿主 —— **单一 Activity + NavHost**
 * （`SPEC-screens.md` §3.2 硬性要求 #1）。
 *
 * ⚠️ **返回键的两套机制共存**（详见 `MainActivity` 的注释）：
 *    NavHost 自己的 handler **只在栈深 > 1 时启用**；
 *    根界面的「再按一次退出」由 `PredictiveBackHandler(enabled = isAtRoot)`
 *    在**栈深 == 1** 时接管。两者的启用区间**不重叠** → 互斥。
 *
 * @param refreshToken **读取器函数**，不是值 —— 捕获值会把过期 token 钉进 builder。
 * @param onRefresh 让列表重新读库 —— **跨屏写入后**由目的地调用（例：详情页删除后的
 *   Snackbar「撤销」把块恢复回来了，但列表屏的 `LaunchedEffect(refreshToken)` 不会
 *   自己重跑 → 用户看到「撤销无效」）。接线在 `MainActivity`（`refreshToken++`）。
 */
@Composable
fun ZNoteNavHost(
    navController: NavHostController,
    store: NoteStore,
    refreshToken: () -> Int,
    snackbar: () -> SnackbarController,
    themeMode: ThemeMode,
    onThemeModeChange: (ThemeMode) -> Unit,
    /** 「记一条」半屏 —— App 内 FAB / 空态「记一条」按钮的统一出口。 */
    onQuickCapture: () -> Unit = {},
    /**
     * 请求列表重读（见类注释的 `onRefresh`）。
     *
     * ⚠️ 默认空实现 —— 老调用点不传也能编译，但**会退回「撤销后列表不刷新」的老缺陷**。
     */
    onRefresh: () -> Unit = {},
    /**
     * 2026-12-22 · B2：「我的 → 上次启动时崩溃了」→ 打开诊断页（由 `MainActivity` 管状态）。
     * 崩溃报告不再整屏挡主页；用户点这一行才进错误页看堆栈。
     */
    onOpenCrash: () -> Unit = {},
    /**
     * 起始目的地。
     *
     * 默认 [Routes.HOME]（老调用点不用改）。**首次启动**时由 `MainActivity` 传
     * [Routes.ONBOARDING] —— 判定条件见 `MainActivity` 的 `isFirstLaunch`。
     */
    startDestination: String = Routes.HOME,
    modifier: Modifier = Modifier,
) {
    // ⚠⚠⚠ **builder lambda 必须是稳定引用** —— 见文件头注释。
    //    `NavHost` 内部 `remember(route, startDestination, builder)`；
    //    builder 变 → `NavControllerImpl.setGraph` 走 `_graph != graph` 分支
    //    → **整个返回栈被清空**（用户按返回直接退出 App）。
    //
    // ⚠️ **所有会变的入参一律走 `rememberUpdatedState` + 读取器**（不是直接捕获值）——
    //    捕获值 = 把首个组合期的值钉进 builder：主题切换后「外观与动效」的副标题
    //    仍显示旧值（V2.74 走查 P2-13）；`onRefresh` 捕获旧下标同理。
    val currentSnackbar by rememberUpdatedState(snackbar)
    val currentRefresh by rememberUpdatedState(refreshToken)
    val currentQuickCapture by rememberUpdatedState(onQuickCapture)
    val currentThemeMode by rememberUpdatedState(themeMode)
    val currentThemeModeChange by rememberUpdatedState(onThemeModeChange)
    val currentOnRefresh by rememberUpdatedState(onRefresh)
    val currentOnOpenCrash by rememberUpdatedState(onOpenCrash)
    // 动效档位（设计稿 09 / SPEC-ui §3.6）—— NavHost 的转场 lambda 不是 @Composable，
    // 所以在组合体内读一次，作为值传进去
    val motionLevel = app.znote.theme.LocalMotionLevel.current

    // 返回去抖 —— 快速连点「←」只会退一层（150ms 内的重复 pop 忽略）
    val lastBackAt = remember { longArrayOf(0L) }
    val goBack: () -> Unit = remember(navController) {
        {
            val now = SystemClock.uptimeMillis()
            if (now - lastBackAt[0] >= BACK_DEBOUNCE_MS) {
                lastBackAt[0] = now
                navController.popBackStack()
            }
        }
    }

    val builder = remember(store, navController) {
        navGraphBuilder(
            store = store,
            navController = navController,
            refreshToken = { currentRefresh() },
            snackbar = { currentSnackbar() },
            themeMode = { currentThemeMode },
            onThemeModeChange = { currentThemeModeChange(it) },
            onQuickCapture = { currentQuickCapture() },
            onRefresh = { currentOnRefresh() },
            onOpenCrash = { currentOnOpenCrash() },
            onBack = goBack,
        )
    }

    NavHost(
        navController = navController,
        startDestination = startDestination,
        modifier = modifier,
        // 整页转场（2026-12-24 · D74）：**前进 = 左右平移**；**返回 = 前进的反向** ——
        //   当前页向右滑出、上一页从左侧滑回 1/3。所有 pop 同一套（详情 / 设置页、侧滑
        //   predictive back）；时长固定 300ms（可被打断、可预期）。
        //   ⚠️ **底栏四个一级页之间切换不走转场**（V2.125 · D78）→ `EnterTransition.None` /
        //   `ExitTransition.None`，直接切换。
        //   ⚠️ 原来的「返回 = 整页缩小到 0.7」与 PageClip 圆角一起撤掉了（两种返回并存太乱）。
        // ⚠️ 半屏（ZNoteSheet）与对话框（ZNoteDialog）不走这里 —— 它们各自在自己的宿主里
        //    上下平移 / 缩小淡出（见 `theme/Sheet.kt` / `theme/ZNoteDialog.kt`）。
        enterTransition = {
            if (Routes.isTabSwitch(initialState.destination.route, targetState.destination.route)) {
                EnterTransition.None
            } else {
                Motion.pageEnter(motionLevel)
            }
        },
        exitTransition = {
            if (Routes.isTabSwitch(initialState.destination.route, targetState.destination.route)) {
                ExitTransition.None
            } else {
                Motion.pageExit(motionLevel)
            }
        },
        popEnterTransition = {
            if (Routes.isTabSwitch(initialState.destination.route, targetState.destination.route)) {
                EnterTransition.None
            } else {
                Motion.pagePopEnter(motionLevel)
            }
        },
        popExitTransition = {
            if (Routes.isTabSwitch(initialState.destination.route, targetState.destination.route)) {
                ExitTransition.None
            } else {
                Motion.pagePopExit(motionLevel)
            }
        },
        predictivePopEnterTransition = {
            if (Routes.isTabSwitch(initialState.destination.route, targetState.destination.route)) {
                EnterTransition.None
            } else {
                Motion.predictiveBackEnter(motionLevel)
            }
        },
        predictivePopExitTransition = {
            if (Routes.isTabSwitch(initialState.destination.route, targetState.destination.route)) {
                ExitTransition.None
            } else {
                Motion.predictiveBackExit(motionLevel)
            }
        },
        builder = builder,
    )
}

/**
 * 注册一个**整页**目的地。
 *
 * ⚠️ 所有整页路由统一走 `page(...)` 注册 —— 里面只调 `composable`。
 *    （2026-12-24：原先外面包了一层 `PageClip` 给缩小返回裁屏幕圆角 —— 返回已改为左右平移，
 *    PageClip 一并撤掉，少一层每帧裁剪。）
 */
private fun NavGraphBuilder.page(
    route: String,
    arguments: List<NamedNavArgument> = emptyList(),
    content: @Composable (NavBackStackEntry) -> Unit,
) {
    composable(route, arguments) { entry -> content(entry) }
}

/**
 * 路由注册表。
 *
 * ⚠️ **只登记已落地的路由** —— 登记了但屏内是空白 = 死路
 *    （`SPEC-screens.md` §3.2 硬性要求 #5）。
 *
 * ⚠️ 转场（V2.98；V2.125 · D78 修订）：**非一级页的整页**走左右平移（`NavHost` 的
 *    enter/exit/pop 参数，见上方 `NavHost(...)` 调用）—— 前进从右进 / 返回向右出，方向互逆；
 *    **底栏四个一级页（今日 / 待整理 / 全部 / 我的）之间切换 = 直接跳转、无转场**
 *    （`Routes.isTabSwitch` → `EnterTransition.None` / `ExitTransition.None`）。
 *    `SPEC-ui.md` §3.3 的「列表 → 条目详情 = 共享元素（降级为交叉淡入 + 8dp）」已被
 *    「常规整页 = 左右平移」取代；navigation-compose 2.10.2 **不集成** `SharedTransitionLayout`
 *    → 共享元素仍属 B-4 批次。
 */
private fun navGraphBuilder(
    store: NoteStore,
    navController: NavHostController,
    refreshToken: () -> Int,
    snackbar: () -> SnackbarController,
    /**
     * 主题偏好 —— **读取器**，不是值。
     *
     * ⚠️ 传值会让 builder **在 `remember(store, navController)` 时就把首个值钉死**
     *    → 切主题后「我的 → 外观与动效」的副标题仍显示旧档（V2.74 走查 P2-13）。
     *    传读取器：lambda 身份不变（返回栈不被清空），读到的是最新值。
     */
    themeMode: () -> ThemeMode,
    onThemeModeChange: (ThemeMode) -> Unit,
    onQuickCapture: () -> Unit,
    /** 请求列表重读（见 `ZNoteNavHost` 的 `onRefresh`）。 */
    onRefresh: () -> Unit,
    /** 2026-12-22 · B2：打开「上次启动时崩溃了」诊断页（见 `ZNoteNavHost.onOpenCrash`）。 */
    onOpenCrash: () -> Unit,
    /** 统一的「返回」—— 带 150ms 去抖的 `popBackStack`（见 `ZNoteNavHost` 的 `goBack`）。 */
    onBack: () -> Unit,
): NavGraphBuilder.() -> Unit = {
    // ------------------------------------------------- S22 首次设置向导（B-1d）
    //
    // ⚠️ **它是首次启动的起点**（`MainActivity` 传 `startDestination = ONBOARDING`），
    //    所以注册在最前面。**不在 `Routes.TABS` 里** → `tabIndex = -1` → 没有底栏
    //    （一次性流程不该让人中途跳走）。
    //
    // ⚠️ **完成时 `popUpTo(ONBOARDING) { inclusive = true }`** —— 把向导本身从栈里
    //    弹掉：否则返回键会退回向导（已经设完了，再看到它是死路）。
    page(
        route = Routes.ONBOARDING,
    ) {
        OnboardingScreen(
            store = store,
            onDone = {
                navController.navigate(Routes.HOME) {
                    popUpTo(Routes.ONBOARDING) { inclusive = true }
                }
            },
        )
    }

    // ------------------------------------------------------------- S01 首屏
    page(
        route = Routes.HOME,
    ) {
        HomeScreen(
            store = store,
            refreshToken = refreshToken(),
            snackbar = snackbar(),
            onOpenReminder = { navController.navigate(Routes.SETTINGS_REMINDER) },
            onOpen = { id -> navController.navigate(Routes.block(id)) },
            // 刊头「N 条待整理」→ S29（底栏一级页）。
            // ⚠️ 2026-12-22 · B5：与底栏 tab 切同一套规则（历史入栈 + launchSingleTop）——
            //    原来这里是老写法 `popUpTo(HOME){saveState} + restoreState`，与 V2.82 的
            //    「tab 切换进返回栈」两套并存 → 同一目标两条路径的返回行为不一样。
            onOpenInbox = {
                navController.navigate(Routes.tabTarget(Routes.INBOX)) { launchSingleTop = true }
            },
            // 刊头「N 项今天到期」→ S04 的「今天」视图（底栏第 3 格高亮）。
            // ⚠️ 走 S04「全部」的正路由 `all?view=`（底栏第 3 格高亮）。
            //    旧写法 `Routes.view(viewId)` 是**别名路由**，不在 `Routes.TABS` 里 →
            //    `MainActivity` 的 tabIndex = -1 → 底栏整条消失，层级不对（V2.67 修）。
            onOpenView = { viewId ->
                navController.navigate(Routes.all(viewId)) { launchSingleTop = true }
            },
            // ⚠️ V2.124：本屏不再有「记一条」入口（队列空态的去按钮）→ 不再传 onQuickCapture
            // 刊头铃铛 → S15 唤醒与提醒（V2.89 起不再是「即将推出」）
        )
    }

    // ------------------------------------- S29 待整理（底栏一级页 · v1.3）
    page(
        route = Routes.INBOX,
    ) {
        InboxScreen(
            store = store,
            refreshToken = refreshToken(),
            snackbar = snackbar(),
            onOpenReminder = { navController.navigate(Routes.SETTINGS_REMINDER) },
            onQuickCapture = onQuickCapture,
            // 待整理 → 详情（V2.67：此前整卡点击只能多选，条目打不开详情）
            onOpen = { id -> navController.navigate(Routes.block(id)) },
            // 刊头铃铛 → S15 唤醒与提醒
        )
    }

    // ------------------------------------- S04 全部（底栏一级格 3 · v1.3）
    // ⚠️ **切视图用 `launchSingleTop`**（T-P1-04）—— 视图是同一屏的不同排布，
    //    **不是新的目的地层级**。
    //
    //    ⚠️ **为什么改成 `launchSingleTop` 而不是 `popUpTo(ALL){inclusive=true}`**：
    //    旧写法是「压一个新 entry 再把旧的弹掉」→ **composition 被重建** →
    //    ① 屏内内容转场（`AnimatedContent`）**播不出来**（没有上一帧内容）；
    //    ② 屏幕级转场（`crossFadeUp` 300ms + 1/4 屏位移）会**同时**播 →
    //       **双重转场**，违背 `SPEC-ui.md` §3.3「视图切换 = 列表内容淡入淡出 + 8dp 上移」。
    //
    //    `launchSingleTop` 对**同一 destination（忽略参数）**复用现有 entry、只更新参数
    //    → composition **不重建** → 屏内转场正常播，且**不压栈**（返回键一次就退出）。
    page(
        route = Routes.ALL,
        arguments = listOf(
            navArgument("viewId") {
                type = NavType.StringType
                defaultValue = Routes.DEFAULT_ALL_VIEW
            },
        ),
    ) { entry ->
        AllScreen(
            store = store,
            refreshToken = refreshToken(),
            viewId = entry.arguments?.getString("viewId") ?: Routes.DEFAULT_ALL_VIEW,
            onOpen = { id -> navController.navigate(Routes.block(id)) },
            onSelectView = { next ->
                navController.navigate(Routes.all(next)) {
                    // ⚠️ **只更新参数，不重建、不压栈**（见上方注释）。
                    launchSingleTop = true
                }
            },
            snackbar = snackbar(),
            onOpenReminder = { navController.navigate(Routes.SETTINGS_REMINDER) },
        )
    }

    // --------------------------------- 旧「时间线」路由（别名 · 保留一个版本）
    //
    // `SPEC-screens.md` §3.1.1 要求保留别名一个版本：旧返回栈 / 深链带 `timeline`
    // 时仍落在同一屏（时间线视图），而不是变成死页面。
    page(
        route = Routes.TIMELINE,
    ) {
        AllScreen(
            store = store,
            refreshToken = refreshToken(),
            viewId = Routes.DEFAULT_ALL_VIEW,
            onOpen = { id -> navController.navigate(Routes.block(id)) },
            // ⚠️ **`launchSingleTop`** —— 从旧别名切视图同样是「同一 destination 换参数」
            //    → 复用 entry、不压栈（否则返回键要按多次才能退出）。
            onSelectView = { next ->
                navController.navigate(Routes.all(next)) { launchSingleTop = true }
            },
            snackbar = snackbar(),
            onOpenReminder = { navController.navigate(Routes.SETTINGS_REMINDER) },
        )
    }

    // ------------------------------------------------- 类型（底栏一级页）
    page(
        route = Routes.TYPES,
    ) {
        TypesScreen(
            store = store,
            refreshToken = refreshToken(),
            // ⚠️ **Snackbar 挂在 NavHost 之上**（`MainActivity`）→ 删除类型的「撤销」在
            //    离开本页后仍可按（与 `InboxScreen` / `BlockDetailScreen` 同一机制）。
            snackbar = snackbar(),
            // 二级页 → 顶栏返回键（V2.67）
            onBack = onBack,
            // V2.124：「＋ 记一条」新建完直接进详情页填内容 → 这里给出跳转
            onOpenEntry = { id -> navController.navigate(Routes.block(id)) },
        )
    }

    // ------------------------------------------------- 我的（底栏一级页）
    page(
        route = Routes.ME,
    ) {
        MeScreen(
            store = store,
            // ⚠️ 读一次读取器 → 值的 State 被本组合作用域订阅 → 切主题时本屏重组
            themeMode = themeMode(),
            onThemeModeChange = onThemeModeChange,
            onOpenTrash = { navController.navigate(Routes.TRASH) },
            onOpenExport = { navController.navigate(Routes.SETTINGS_EXPORT) },
            onOpenAbout = { navController.navigate(Routes.SETTINGS_ABOUT) },
            onOpenCapture = { navController.navigate(Routes.SETTINGS_CAPTURE) },
            // ⚠️ **S09 的入口 = S13 我的 → 类型管理**（`SPEC-screens.md:324`）
            onOpenTypes = { navController.navigate(Routes.TYPES) },
            // S17 隐私与明文窗口（两档明文开关）—— 返回本屏时摘要会重算（ON_RESUME）
            onOpenPrivacy = { navController.navigate(Routes.SETTINGS_PRIVACY) },
            // S15 唤醒与提醒（V2.89 落地：本地到期提醒）
            // 2026-12-22 · B2：上次启动时崩溃了 → 打开诊断页（崩溃记录非空时才显示这一行）
            onOpenCrash = onOpenCrash,
            onOpenReminder = { navController.navigate(Routes.SETTINGS_REMINDER) },
            // S26 存储管理（设计稿 27）
            onOpenStorage = { navController.navigate(Routes.SETTINGS_STORAGE) },
            // V2.68：不再传 snackbar —— 「我的」里剩余的未落地行是不可点的占位（即将推出）
        )
    }

    // ------------------------------------------------- S02 搜索（**别名** → S04 搜索模式）
    //
    // ⚠️ **S02 已下线为独立屏**（D61 / `SPEC-screens.md:201`）：搜索是 S04「全部」内的
    //    一个**模式**，不是一级屏。这条路由**保留**是因为 `SPEC-screens.md:597` 明文要求
    //    「旧深链 `search?q={q}` 保留 URL 兼容」—— 删掉它 = 旧深链落空 = 死路
    //    （违反全局导航硬性要求 #5）。
    //
    // ⚠️ 渲染的是**同一个 `AllScreen`**，只是**预填了搜索词** → 旧深链落地即搜索模式。
    page(
        route = Routes.SEARCH,
        arguments = listOf(
            navArgument("q") {
                type = NavType.StringType
                nullable = true
                defaultValue = ""
            },
        ),
    ) { entry ->
        AllScreen(
            store = store,
            refreshToken = refreshToken(),
            viewId = Routes.DEFAULT_ALL_VIEW,
            // ⚠️ **预填搜索词** —— 旧深链落地后**直接出结果**，不是落空。
            initialQuery = entry.arguments?.getString("q").orEmpty(),
            onOpen = { id -> navController.navigate(Routes.block(id)) },
            // ⚠️ **`launchSingleTop`** —— 同上（从 S02 别名切视图也不压栈）。
            onSelectView = { next ->
                navController.navigate(Routes.all(next)) { launchSingleTop = true }
            },
            snackbar = snackbar(),
            onOpenReminder = { navController.navigate(Routes.SETTINGS_REMINDER) },
        )
    }

    // ------------------------------------------------------------- S05 详情
    page(
        route = Routes.BLOCK,
        arguments = listOf(navArgument("id") { type = NavType.StringType }),
    ) { entry ->
        val currentBlockId = entry.arguments?.getString("id").orEmpty()
        BlockDetailScreen(
            store = store,
            blockId = currentBlockId,
            snackbar = snackbar(),
            onBack = onBack,
            onDeleted = onBack,
            // ⚠️ **跨屏刷新** —— 删除后的 Snackbar「撤销」发生在**列表屏已经重新组合之后**
            //    （撤销时人已经回到列表）→ 列表的 `LaunchedEffect(refreshToken)` 不会自己重跑
            //    → 用户点了撤销却看不到条目回来（V2.74 走查 P2 / 两份报告都复现）。
            onRefresh = onRefresh,
            // ⚠️ **反向链接 / 来源行跳转**（T-P0-07）：跳到另一个条目详情。
            //    ⚠️ **不再用 `launchSingleTop`**（V2.67 修）：Navigation 的 singleTop 只比较
            //    destination、**不比较参数** → 从 A 的「关联」点进 B 会**替换** A 的 entry，
            //    返回键直接回 A 的上一级（跳过 A）。这里改成：同 id 不重复导航，其余正常入栈。
            onOpenBlock = { id ->
                if (id != currentBlockId) {
                    navController.navigate(Routes.block(id))
                }
            },
        )
    }

    // ------------------------------------------------------------- S12 回收站
    page(
        route = Routes.TRASH,
    ) {
        TrashScreen(
            store = store,
            snackbar = snackbar(),
            onBack = onBack,
        )
    }

    // ------------------------------------------------------------- S04 视图页
    page(
        route = Routes.VIEW,
        arguments = listOf(navArgument("viewId") { type = NavType.StringType }),
    ) { entry ->
        // 旧 `view/{viewId}` 路由 = **别名**，与 `all?view=` 渲染同一屏
        // （`SPEC-screens.md` §3.1.1：迁移时保留别名一个版本，免得旧深链落空）
        AllScreen(
            store = store,
            refreshToken = refreshToken(),
            viewId = entry.arguments?.getString("viewId").orEmpty()
                .ifBlank { Routes.DEFAULT_ALL_VIEW },
            onOpen = { id -> navController.navigate(Routes.block(id)) },
            // ⚠️ **`launchSingleTop`** —— 同上（从旧 `view/{viewId}` 别名切视图也不压栈）。
            onSelectView = { next ->
                navController.navigate(Routes.all(next)) { launchSingleTop = true }
            },
            snackbar = snackbar(),
            onOpenReminder = { navController.navigate(Routes.SETTINGS_REMINDER) },
        )
    }

    // ------------------------------------------------------- S14 捕获入口设置
    page(
        route = Routes.SETTINGS_CAPTURE,
    ) {
        CaptureSettingsScreen(onBack = onBack)
    }

    // ----------------------------------------------- S17 隐私与明文窗口（D32）
    //
    // ⚠️ 本屏**只写本机偏好**（`data/PrivacyStore`）—— 真正的 AI 出设备行为属阶段 D，
    //    敏感数据模式（按类型标记）也未落地（屏上是不可点的占位行，不是死按钮）。
    page(
        route = Routes.SETTINGS_PRIVACY,
    ) {
        PrivacyScreen(onBack = onBack)
    }

    // --------------------------------------------- S15 唤醒与提醒（最小版 · 本地到期提醒）
    page(
        route = Routes.SETTINGS_REMINDER,
    ) {
        ReminderScreen(onBack = onBack)
    }

    // ------------------------------------------------------------- S26 存储管理
    page(
        route = Routes.SETTINGS_STORAGE,
    ) {
        StorageScreen(
            store = store,
            onBack = onBack,
        )
    }

    // ------------------------------------------------------------- S18 导出
    page(
        route = Routes.SETTINGS_EXPORT,
    ) {
        ExportScreen(
            store = store,
            snackbar = snackbar(),
            onBack = onBack,
        )
    }

    // ------------------------------------------------------------- S20 关于与更新
    page(
        route = Routes.SETTINGS_ABOUT,
    ) {
        AboutUpdateScreen(onBack = onBack)
    }
}
