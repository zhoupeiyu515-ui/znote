package app.znote.nav

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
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
import app.znote.ui.TypesScreen
import app.znote.ui.SnackbarController
import app.znote.ui.ExportScreen
import app.znote.ui.TrashScreen
import app.znote.theme.ThemeMode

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
    modifier: Modifier = Modifier,
) {
    // ⚠⚠⚠ **builder lambda 必须是稳定引用** —— 见文件头注释。
    //    `NavHost` 内部 `remember(route, startDestination, builder)`；
    //    builder 变 → `NavControllerImpl.setGraph` 走 `_graph != graph` 分支
    //    → **整个返回栈被清空**（用户按返回直接退出 App）。
    val currentSnackbar by rememberUpdatedState(snackbar)
    val currentRefresh by rememberUpdatedState(refreshToken)
    val currentQuickCapture by rememberUpdatedState(onQuickCapture)

    val builder = remember(store, navController) {
        navGraphBuilder(
            store = store,
            navController = navController,
            refreshToken = { currentRefresh() },
            snackbar = { currentSnackbar() },
            themeMode = themeMode,
            onThemeModeChange = onThemeModeChange,
            onQuickCapture = { currentQuickCapture() },
        )
    }

    NavHost(
        navController = navController,
        startDestination = Routes.HOME,
        modifier = modifier,
        builder = builder,
    )
}

/**
 * 路由注册表。
 *
 * ⚠️ **只登记已落地的路由** —— 登记了但屏内是空白 = 死路
 *    （`SPEC-screens.md` §3.2 硬性要求 #5）。
 *
 * ⚠️ 转场：**本轮统一走「交叉淡入 + 8dp 位移」降级路径**
 *    （`SPEC-ui.md` §3.3 明确允许：「若当前 Compose 版本不提供或不稳定 →
 *    降级为交叉淡入 + 8dp 位移，**不得因此阻塞阶段 B**」）。
 *    navigation-compose 2.10.2 **不集成** `SharedTransitionLayout` → 共享元素属 B-4 批次。
 */
private fun navGraphBuilder(
    store: NoteStore,
    navController: NavHostController,
    refreshToken: () -> Int,
    snackbar: () -> SnackbarController,
    themeMode: ThemeMode,
    onThemeModeChange: (ThemeMode) -> Unit,
    onQuickCapture: () -> Unit,
): NavGraphBuilder.() -> Unit = {
    // ------------------------------------------------------------- S01 首屏
    composable(
        route = Routes.HOME,
        enterTransition = { Motion.crossFadeUp() },
        exitTransition = { Motion.crossFadeOut() },
        popEnterTransition = { Motion.crossFadeUp() },
        popExitTransition = { Motion.crossFadeOut() },
    ) {
        HomeScreen(
            store = store,
            refreshToken = refreshToken(),
            snackbar = snackbar(),
            onOpen = { id -> navController.navigate(Routes.block(id)) },
            // 刊头「N 条待整理」→ S29（底栏一级页）。**复用底栏的切 tab 语义**：
            // popUpTo(HOME) + restoreState → 不累积历史，返回键仍能一次退出 App。
            onOpenInbox = {
                navController.navigate(Routes.tabTarget(Routes.INBOX)) {
                    popUpTo(Routes.HOME) { saveState = true }
                    launchSingleTop = true
                    restoreState = true
                }
            },
            // 刊头「N 项今天到期」→ S04 的「已逾期」预置视图（原型 `:2642` 的 `#/view/overdue`）
            onOpenView = { viewId -> navController.navigate(Routes.view(viewId)) },
            onQuickCapture = onQuickCapture,
        )
    }

    // ------------------------------------- S29 待整理（底栏一级页 · v1.3）
    composable(
        route = Routes.INBOX,
        enterTransition = { Motion.crossFadeUp() },
        exitTransition = { Motion.crossFadeOut() },
        popEnterTransition = { Motion.crossFadeUp() },
        popExitTransition = { Motion.crossFadeOut() },
    ) {
        InboxScreen(
            store = store,
            refreshToken = refreshToken(),
            snackbar = snackbar(),
            onQuickCapture = onQuickCapture,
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
    composable(
        route = Routes.ALL,
        arguments = listOf(
            navArgument("viewId") {
                type = NavType.StringType
                defaultValue = Routes.DEFAULT_ALL_VIEW
            },
        ),
        enterTransition = { Motion.crossFadeUp() },
        exitTransition = { Motion.crossFadeOut() },
        popEnterTransition = { Motion.crossFadeUp() },
        popExitTransition = { Motion.crossFadeOut() },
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
        )
    }

    // --------------------------------- 旧「时间线」路由（别名 · 保留一个版本）
    //
    // `SPEC-screens.md` §3.1.1 要求保留别名一个版本：旧返回栈 / 深链带 `timeline`
    // 时仍落在同一屏（时间线视图），而不是变成死页面。
    composable(
        route = Routes.TIMELINE,
        enterTransition = { Motion.crossFadeUp() },
        exitTransition = { Motion.crossFadeOut() },
        popEnterTransition = { Motion.crossFadeUp() },
        popExitTransition = { Motion.crossFadeOut() },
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
        )
    }

    // ------------------------------------------------- 类型（底栏一级页）
    composable(
        route = Routes.TYPES,
        enterTransition = { Motion.crossFadeUp() },
        exitTransition = { Motion.crossFadeOut() },
        popEnterTransition = { Motion.crossFadeUp() },
        popExitTransition = { Motion.crossFadeOut() },
    ) {
        TypesScreen(
            store = store,
            refreshToken = refreshToken(),
            // ⚠️ **Snackbar 挂在 NavHost 之上**（`MainActivity`）→ 删除类型的「撤销」在
            //    离开本页后仍可按（与 `InboxScreen` / `BlockDetailScreen` 同一机制）。
            snackbar = snackbar(),
        )
    }

    // ------------------------------------------------- 我的（底栏一级页）
    composable(
        route = Routes.ME,
        enterTransition = { Motion.crossFadeUp() },
        exitTransition = { Motion.crossFadeOut() },
        popEnterTransition = { Motion.crossFadeUp() },
        popExitTransition = { Motion.crossFadeOut() },
    ) {
        MeScreen(
            store = store,
            themeMode = themeMode,
            onThemeModeChange = onThemeModeChange,
            onOpenTrash = { navController.navigate(Routes.TRASH) },
            onOpenExport = { navController.navigate(Routes.SETTINGS_EXPORT) },
            onOpenAbout = { navController.navigate(Routes.SETTINGS_ABOUT) },
            onOpenCapture = { navController.navigate(Routes.SETTINGS_CAPTURE) },
            // ⚠️ **S09 的入口 = S13 我的 → 类型管理**（`SPEC-screens.md:324`）
            onOpenTypes = { navController.navigate(Routes.TYPES) },
            snackbar = snackbar(),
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
    composable(
        route = Routes.SEARCH,
        arguments = listOf(
            navArgument("q") {
                type = NavType.StringType
                nullable = true
                defaultValue = ""
            },
        ),
        enterTransition = { Motion.searchIn() },
        exitTransition = { Motion.searchOut() },
        popEnterTransition = { Motion.searchIn() },
        popExitTransition = { Motion.searchOut() },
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
        )
    }

    // ------------------------------------------------------------- S05 详情
    composable(
        route = Routes.BLOCK,
        arguments = listOf(navArgument("id") { type = NavType.StringType }),
        enterTransition = { Motion.crossFadeUp() },
        exitTransition = { Motion.crossFadeOut() },
        popEnterTransition = { Motion.crossFadeUp() },
        popExitTransition = { Motion.crossFadeOut() },
    ) { entry ->
        BlockDetailScreen(
            store = store,
            blockId = entry.arguments?.getString("id").orEmpty(),
            snackbar = snackbar(),
            onBack = { navController.popBackStack() },
            onDeleted = { navController.popBackStack() },
            // ⚠️ **反向链接 / 来源行跳转**（T-P0-07）：跳到另一个条目详情。
            //    ⚠️ 用 `launchSingleTop` —— 同一个条目不叠栈（连点两下不会开两屏）。
            onOpenBlock = { id ->
                navController.navigate(Routes.block(id)) { launchSingleTop = true }
            },
        )
    }

    // ------------------------------------------------------------- S12 回收站
    composable(
        route = Routes.TRASH,
        enterTransition = { Motion.crossFadeUp() },
        exitTransition = { Motion.crossFadeOut() },
        popEnterTransition = { Motion.crossFadeUp() },
        popExitTransition = { Motion.crossFadeOut() },
    ) {
        TrashScreen(
            store = store,
            snackbar = snackbar(),
            onBack = { navController.popBackStack() },
        )
    }

    // ------------------------------------------------------------- S04 视图页
    composable(
        route = Routes.VIEW,
        arguments = listOf(navArgument("viewId") { type = NavType.StringType }),
        enterTransition = { Motion.crossFadeUp() },
        exitTransition = { Motion.crossFadeOut() },
        popEnterTransition = { Motion.crossFadeUp() },
        popExitTransition = { Motion.crossFadeOut() },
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
        )
    }

    // ------------------------------------------------------- S14 捕获入口设置
    composable(
        route = Routes.SETTINGS_CAPTURE,
        enterTransition = { Motion.crossFadeUp() },
        exitTransition = { Motion.crossFadeOut() },
        popEnterTransition = { Motion.crossFadeUp() },
        popExitTransition = { Motion.crossFadeOut() },
    ) {
        CaptureSettingsScreen(onBack = { navController.popBackStack() })
    }

    // ------------------------------------------------------------- S18 导出
    composable(
        route = Routes.SETTINGS_EXPORT,
        enterTransition = { Motion.crossFadeUp() },
        exitTransition = { Motion.crossFadeOut() },
        popEnterTransition = { Motion.crossFadeUp() },
        popExitTransition = { Motion.crossFadeOut() },
    ) {
        ExportScreen(
            store = store,
            snackbar = snackbar(),
            onBack = { navController.popBackStack() },
        )
    }

    // ------------------------------------------------------------- S20 关于与更新
    composable(
        route = Routes.SETTINGS_ABOUT,
        enterTransition = { Motion.crossFadeUp() },
        exitTransition = { Motion.crossFadeOut() },
        popEnterTransition = { Motion.crossFadeUp() },
        popExitTransition = { Motion.crossFadeOut() },
    ) {
        AboutUpdateScreen(onBack = { navController.popBackStack() })
    }
}
