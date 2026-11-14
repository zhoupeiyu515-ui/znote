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
import app.znote.ui.BlockDetailScreen
import app.znote.ui.HomeScreen
import app.znote.ui.InboxScreen
import app.znote.ui.MeScreen
import app.znote.ui.SearchScreen
import app.znote.ui.TimelineScreen
import app.znote.ui.TypesScreen
import app.znote.ui.SnackbarController
import app.znote.ui.ExportScreen
import app.znote.ui.TrashScreen
import app.znote.ui.ViewScreen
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
    modifier: Modifier = Modifier,
) {
    // ⚠⚠⚠ **builder lambda 必须是稳定引用** —— 见文件头注释。
    //    `NavHost` 内部 `remember(route, startDestination, builder)`；
    //    builder 变 → `NavControllerImpl.setGraph` 走 `_graph != graph` 分支
    //    → **整个返回栈被清空**（用户按返回直接退出 App）。
    val currentSnackbar by rememberUpdatedState(snackbar)
    val currentRefresh by rememberUpdatedState(refreshToken)

    val builder = remember(store, navController) {
        navGraphBuilder(
            store = store,
            navController = navController,
            refreshToken = { currentRefresh() },
            snackbar = { currentSnackbar() },
            themeMode = themeMode,
            onThemeModeChange = onThemeModeChange,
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
            onOpenSearch = { q -> navController.navigate(Routes.search(q)) },
            onOpenTrash = { navController.navigate(Routes.TRASH) },
            onOpenView = { viewId -> navController.navigate(Routes.view(viewId)) },
            onOpenExport = { navController.navigate(Routes.SETTINGS_EXPORT) },
            onOpenAbout = { navController.navigate(Routes.SETTINGS_ABOUT) },
            themeMode = themeMode,
            onThemeModeChange = onThemeModeChange,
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
        )
    }

    // ------------------------------------------------- 时间线（底栏一级页）
    composable(
        route = Routes.TIMELINE,
        enterTransition = { Motion.crossFadeUp() },
        exitTransition = { Motion.crossFadeOut() },
        popEnterTransition = { Motion.crossFadeUp() },
        popExitTransition = { Motion.crossFadeOut() },
    ) {
        TimelineScreen(
            store = store,
            refreshToken = refreshToken(),
            onOpen = { id -> navController.navigate(Routes.block(id)) },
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
            themeMode = themeMode,
            onThemeModeChange = onThemeModeChange,
            onOpenTrash = { navController.navigate(Routes.TRASH) },
            onOpenExport = { navController.navigate(Routes.SETTINGS_EXPORT) },
            onOpenAbout = { navController.navigate(Routes.SETTINGS_ABOUT) },
        )
    }

    // ------------------------------------------------------------- S02 搜索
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
        SearchScreen(
            store = store,
            query = entry.arguments?.getString("q").orEmpty(),
            onOpenBlock = { id -> navController.navigate(Routes.block(id)) },
            onBack = { navController.popBackStack() },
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
        ViewScreen(
            store = store,
            viewId = entry.arguments?.getString("viewId").orEmpty(),
            onOpenBlock = { id -> navController.navigate(Routes.block(id)) },
            onBack = { navController.popBackStack() },
        )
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
