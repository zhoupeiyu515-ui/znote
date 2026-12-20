package app.znote

import android.Manifest
import android.os.Bundle
import android.widget.Toast
import kotlinx.coroutines.CancellationException
import androidx.activity.ComponentActivity
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import app.znote.capture.CapsuleNotifier
import app.znote.capture.CaptureShortcut
import app.znote.diag.BootTrace
import app.znote.diag.CrashReporter
import app.znote.data.NoteStore
import app.znote.data.OnboardingStore
import app.znote.data.SeedStore
import app.znote.nav.Motion
import app.znote.nav.Routes
import app.znote.nav.ZNoteNavHost
import app.znote.theme.Dock
import app.znote.theme.DockTab
import app.znote.theme.GlassBackdrop
import app.znote.theme.Space
import app.znote.theme.ThemeMode
import app.znote.theme.ThemeStore
import app.znote.theme.ZNoteDock
import app.znote.theme.ZNoteSnackbarHost
import app.znote.theme.ZNoteTheme
import app.znote.ui.AnimatedSheetHost
import app.znote.ui.ErrorScreen
import app.znote.ui.QuickCaptureSheet
import app.znote.ui.SnackbarController

/** 底栏的四个一级入口 —— 顺序必须与 `Routes.TABS` 一致。 */
private val DOCK_TABS = listOf(DockTab.Today, DockTab.Inbox, DockTab.All, DockTab.Me)

/** 根界面按返回的**二次确认窗口**（毫秒）。 */
private const val EXIT_CONFIRM_WINDOW_MS = 2_000L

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
            ZNoteTheme(themeMode = themeMode) {
                // 捕获入口 ②：请求把「记一条」固定到桌面（**只在首次启动时弹一次系统确认框**）。
                // 放在 LaunchedEffect 里而不是 onCreate —— 确认框是系统 Activity，
                // 要等本 Activity 完成 resume 后再拉起才不会丢焦点。
                LaunchedEffect(Unit) {
                    CaptureShortcut.requestPinOnce(this@MainActivity)
                }

                // 捕获入口 ⑤：通知胶囊。
                // ⚠️ 只有**需要权限时**才打断用户 —— API 33 以下通知权限是安装时授予的，
                //    `hasPermission` 直接为真 → 走 start 分支，不弹任何对话框。
                var showCapsulePrompt by remember { mutableStateOf(false) }
                val capsulePermissionLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission(),
                ) { granted ->
                    if (granted) CapsuleNotifier.start(this@MainActivity)
                }
                LaunchedEffect(Unit) {
                    when {
                        !CapsuleNotifier.isEnabled(this@MainActivity) -> Unit
                        CapsuleNotifier.hasPermission(this@MainActivity) ->
                            CapsuleNotifier.start(this@MainActivity)
                        else -> showCapsulePrompt = true
                    }
                }
                if (showCapsulePrompt) {
                    AlertDialog(
                        onDismissRequest = { showCapsulePrompt = false },
                        title = { Text(stringResource(R.string.capsule_prompt_title)) },
                        text = { Text(stringResource(R.string.capsule_prompt_text)) },
                        confirmButton = {
                            TextButton(onClick = {
                                showCapsulePrompt = false
                                capsulePermissionLauncher
                                    .launch(Manifest.permission.POST_NOTIFICATIONS)
                            }) { Text(stringResource(R.string.capsule_prompt_confirm)) }
                        },
                        dismissButton = {
                            TextButton(onClick = { showCapsulePrompt = false }) {
                                Text(stringResource(R.string.capsule_prompt_dismiss))
                            }
                        },
                    )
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
    val context = LocalContext.current

    if (store == null || (lastCrash != null && !crashDismissed)) {
        ErrorScreen(
            title = if (store == null) "无法打开本地数据库" else "上次启动时崩溃了",
            detail = if (store == null) initError else lastCrash,
            extraInfo = bootStage + (trigramInfo?.let { "\n$it" } ?: ""),
            action = if (store != null) {
                {
                    Button(
                        onClick = {
                            CrashReporter.clearLastCrash(context)
                            crashDismissed = true
                        },
                    ) {
                        Text("忽略并继续")
                    }
                }
            } else {
                null
            },
        )
        return
    }

    val navController = rememberNavController()
    val activity = LocalActivity.current

    // ---- S22 首次设置向导：起点判定（**只判一次**，`remember` 无 key）----
    //
    // 三个条件**全部成立**才是首次启动：
    //   ① `!OnboardingStore.completed` —— 这台设备上没走完过向导；
    //   ② `!SeedStore.hasSeed()`      —— 本机还没生成过恢复码（有 seed 说明走过）；
    //   ③ `store.count() == 0`        —— 库里一条数据都没有（有数据就不该把人拦在向导里）。
    //
    // ⚠️ **必须 `remember`（无 key）**：起点只在 NavHost 首次构图时被读一次。
    //    如果每次都重算（比如 key 用 refreshToken），`completed` 一变成 true 起点就变
    //    → `NavHost` 的 `remember(route, startDestination, builder)` 命中
    //    → `setGraph` → **整个返回栈被清空**（这正是 `ZNoteNavHost` 文件头警告的那个坑）。
    val startDestination = remember {
        val onboarding = OnboardingStore(context)
        val seedStore = SeedStore(context)
        if (!onboarding.completed && !seedStore.hasSeed() && store.count() == 0) {
            Routes.ONBOARDING
        } else {
            Routes.HOME
        }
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
    Box(modifier = Modifier.fillMaxSize()) {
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
            startDestination = startDestination,
        )

        // V2.67：底栏出场 / 退场带动画（原本 if (tabIndex >= 0) 直接挂载/卸载，
        //        进详情 / 设置页时底栏同一帧原地消失）。退场期间保留最后选中的 tab。
        val dockSelected = remember { intArrayOf(0) }
        if (tabIndex >= 0) dockSelected[0] = tabIndex
        AnimatedVisibility(
            visible = tabIndex >= 0,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically(
                animationSpec = tween(Motion.MEDIUM, easing = Motion.Decelerate),
            ) { it } + fadeIn(tween(Motion.SHORT)),
            exit = slideOutVertically(
                animationSpec = tween(Motion.MEDIUM, easing = Motion.Accelerate),
            ) { it } + fadeOut(tween(Motion.SHORT)),
        ) {
            ZNoteDock(
                tabs = DOCK_TABS,
                selectedIndex = dockSelected[0],
                modifier = Modifier
                    .navigationBarsPadding()
                    .padding(horizontal = Dock.sideMargin)
                    .padding(bottom = Dock.bottomMargin),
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
                        tabIndex >= 0 -> Dock.height + Dock.bottomMargin + Dock.fabLift + Space.sm
                        // V2.67：详情页底部有 BottomBar（标记完成 / 更多）—— Snackbar 抬到它上面，
                        //        否则「已更新状态 · 撤销」会盖住操作条（此前非 tab 页 bottom 一律为 0）
                        currentRoute == Routes.BLOCK -> 56.dp
                        else -> 0.dp
                    },
                ),
        )

        // ---- 「记一条」半屏（FAB / 空态「记一条」按钮的出口）----
        // 原型 `openCaptureSheet()`：弹半屏、不离开当前屏；保存后关面板 + 刷新 + 可撤销。
        // V2.67：AnimatedSheetHost —— 半屏「记一条」有了上滑 / 下滑的进退场动画
        AnimatedSheetHost(state = if (showCaptureSheet) Unit else null) { _ ->
            QuickCaptureSheet(
                store = store,
                onDismiss = { showCaptureSheet = false },
                onSaved = { blockId ->
                    showCaptureSheet = false
                    refreshToken.intValue++
                    snackbar.show("已存入待整理", actionLabel = "撤销") {
                        store.deleteBlock(blockId)
                        refreshToken.intValue++
                    }
                },
            )
        }
    }
    }

    // ⚠️⚠️ **这段必须写在 `ZNoteNavHost(...)` 之后** —— 同层组合顺序 = 注册顺序。
    //    写反了会让 NavHost 的 handler 后加入 → 它赢 → 根界面的退出确认失效。
    //    （即便如此，`enabled` 互斥仍是主防线 —— 见上面的表。）
    PredictiveBackHandler(enabled = isAtRoot) { flow ->
        try {
            // 手势进行中：只消费事件、不改状态
            // （跟手动画由 NavHost 的 AnimatedContent 负责）
            flow.collect { }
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
        }
    }
}
