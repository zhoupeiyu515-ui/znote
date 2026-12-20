package app.znote.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.znote.data.BlockSummary
import app.znote.data.NoteStore
import app.znote.data.PlanOrderStore
import app.znote.model.DueBuckets
import app.znote.model.PlanItem
import app.znote.nav.Motion
import app.znote.model.PlanText
import app.znote.model.Value
import app.znote.theme.Dock
import app.znote.theme.GlassBackdrop
import app.znote.theme.GlassStrip
import app.znote.theme.IconSize
import app.znote.theme.LocalZNotePalette
import app.znote.theme.Masthead
import app.znote.theme.PlanCard
import app.znote.theme.PlanStatRow
import app.znote.theme.Radius
import app.znote.theme.SectionLabel
import app.znote.theme.SegmentedControl
import app.znote.theme.Space
import app.znote.theme.StatTile
import app.znote.theme.StatusDot
import app.znote.theme.ThemeMode
import app.znote.theme.ZNoteButton
import app.znote.theme.ZNoteDialog
import app.znote.theme.ZNoteDialogTextAction
import app.znote.theme.ZNoteEmptyState
import app.znote.theme.ZNoteIcon
import app.znote.theme.ZNoteIconView
import app.znote.theme.ZNoteSheet
import app.znote.theme.ZNoteType
import app.znote.theme.statusColorOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * 今日屏的两个页签 —— 原型 `STATE.todayTab`（`index.html:2586`）。
 *
 * ⚠️ **第三页签「复盘」已删**（2026-11-18，见原型 `:2570-2585` 的删除记录）——
 *    不要因为「三个页签更对称」再把它加回来。
 *
 * ⚠️ **V2.76：第二页签从「今日」改名为「计划」**（owner 拍板）——
 *    屏名与刊头标题仍是「今日」（S01 = 今日），改的只是页签名：它与顶部四宫格的
 *    「今日捕获」原先重名，两个「今日」在同一屏里指两件事（捕获数 vs 排好的计划）。
 *    「队列」页签名与**默认页签（仍落「队列」）不变**。
 *
 * ⚠️ **V2.77：默认页签 smart 化**（唯一例外）—— 首次读完那一趟，**队列为空
 *    （到期空 且 待整理空）而「计划」非空**时默认落「计划」；其余情况仍落「队列」。
 *    用户手动切过的选择永不被覆盖（见 `tabChosen`）。
 */
private enum class TodayTab(val label: String) {
    QUEUE("队列"),
    DAY("计划"),
}

/**
 * 今日屏一次读回的**全部**数据。
 *
 * ⚠️ **两个页签在同一批里读完**（需求：切页签不重查库、也不闪空）——
 *    队列页用 `due` / `tidy`，今日页用 `plans`，四宫格用三个计数 + 捕获数，
 *    全部来自这一次 IO。
 */
private data class TodaySnapshot(
    val due: List<BlockSummary>,
    val tidy: List<BlockSummary>,
    val plans: List<PlanItem>,
    val planOrder: List<String>,
    val capturedToday: Int,
    val capturedLast7Days: Int,
    val inboxCount: Int,
    val openCount: Int,
    val doneCount: Int,
    /**
     * 刊头「到期」计数 —— **S04「今天」视图所覆盖的条数**。
     *
     * ⚠️ **不是 `due` 的条数** —— 队列页的「到期」分组是**全部有 due 的未完成项**
     *    （不限日期，见 [NoteStore.listDueOpen]），而刊头这个数字是**可点的入口**
     *    → 必须与跳转目标（`today` 视图）覆盖的集合一致。
     */
    val dueCount: Int,
    /** 终态字面量 —— **从 `type_def` 推导**（不硬编码 `"done"`）。 */
    val terminal: Set<String>,
    /** 「恢复」时写回的非终态字面量（同样是推导出来的，不硬编码 `"open"`）。 */
    val reopen: String?,
    /** 优先级字面量 → 显示名（`high` → 「高」），来自 `type_def` 的 `ValueOption.label`。 */
    val prioLabels: Map<String, String>,
)

/**
 * S01 今日屏 —— **原型 `SCREENS.today`（`index.html:2629-2666`）**。
 *
 * ## 形态（D43 定案）
 *
 * ```
 * 刊头      Z-NOTE/TODAY 01/04 + 「今日」+ 副行两个可点计数 + 右侧铃铛
 * 四宫格    今日捕获 / 待整理 / 进行中 / 完成 + 「近 7 日 N 条 · 日均 X.X」（V2.77：第二格原「收集箱」）
 * 分段控件  [队列] [计划]（V2.76：原「今日」页签改名「计划」）
 * 队列      「到期」分组（due 非终态）+「待整理」分组（inbox · 最多 3 条 + 去整理入口）；都空 → 空态 + 记一条
 * 计划      统计行（N 项 · N 已完成 · 预计 X）+ 计划卡列表（grip / 标题 / 正文 / 胶囊 / 状态点）
 * ```
 *
 * ## 三条已裁决的边界（不要自己发挥）
 *
 * ① **⋮ 菜单已下线**（D63：全局入口统一归 S13「我的」）→ 刊头右侧改**铃铛**；
 * ② **铃铛没有功能**（提醒层是 T-P0-01，未落地）→ 点击只弹「尚未落地」，
 *    既不做死按钮，也不编造提醒；③ **搜索槽已删**（S01 无搜索；搜索在 S04「全部」）。
 *
 * ## 数据
 *
 * 一次 `LaunchedEffect` 读完两个页签 + 四宫格（[TodaySnapshot]）；
 * 切页签**只切渲染**。本地顺序表（[PlanOrderStore]）不进库、不跨端同步（原型 `:2553`）。
 */
@Composable
fun HomeScreen(
    store: NoteStore,
    refreshToken: Int,
    snackbar: SnackbarController,
    onOpen: (String) -> Unit,
    onOpenInbox: () -> Unit,
    onOpenView: (String) -> Unit,
    onQuickCapture: () -> Unit,
) {
    val context = LocalContext.current
    val palette = LocalZNotePalette.current
    // ⚠️ 「今天先做哪个」是**本地 UI 状态**（原型 `:2553`）→ SharedPreferences，不写数据
    val planOrderStore = remember { PlanOrderStore(context) }

    var tab by remember { mutableStateOf(TodayTab.QUEUE) }
    var loaded by remember { mutableStateOf(false) }
    /**
     * 用户**手动切过**页签 → 之后不再替他改默认（V2.77 智能默认页签的护栏）。
     *
     * ⚠️ 只认「用户自己选过」—— 自动落「计划」那一次**不算**用户选择。
     */
    var tabChosen by remember { mutableStateOf(false) }
    var dueItems by remember { mutableStateOf<List<BlockSummary>>(emptyList()) }
    var tidyItems by remember { mutableStateOf<List<BlockSummary>>(emptyList()) }
    var planRaw by remember { mutableStateOf<List<PlanItem>>(emptyList()) }
    var planOrder by remember { mutableStateOf<List<String>>(emptyList()) }
    var capturedToday by remember { mutableStateOf(0) }
    var capturedLast7Days by remember { mutableStateOf(0) }
    /** 收集箱 / 进行中 / 完成（三个出厂状态的固定字面量）。 */
    var counts by remember { mutableStateOf(Triple(0, 0, 0)) }
    /** 刊头「到期」计数 —— 与跳转目标（`today` 视图）覆盖同一集合。 */
    var dueCount by remember { mutableStateOf(0) }
    var terminal by remember { mutableStateOf<Set<String>>(emptySet()) }
    var reopen by remember { mutableStateOf<String?>(null) }
    var prioLabels by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    /** 「调整顺序」半屏的当前条目 id（`null` = 关着）。 */
    var orderSheetFor by remember { mutableStateOf<String?>(null) }
    /** 本屏自己触发的写入（状态点切换）→ 递增触发重读；外部（捕获/详情）走 [refreshToken]。 */
    var reloadKey by remember { mutableStateOf(0) }

    // ⚠️ **页签切换不重查库**：今日页的顺序只在本地用纯函数重算（`PlanText.order`）
    val plans = remember(planRaw, planOrder) { PlanText.order(planOrder, planRaw) }

    LaunchedEffect(refreshToken, reloadKey) {
        val snapshot = withContext(Dispatchers.IO) {
            val def = store.type(NoteStore.DEFAULT_TYPE_ID)
            TodaySnapshot(
                due = store.listDueOpen(),
                tidy = store.listInbox(),
                plans = store.listPlanItems(),
                planOrder = planOrderStore.load(),
                capturedToday = store.capturedToday(),
                capturedLast7Days = store.capturedLast7Days(),
                // ⚠️ 必须用 `countByStatus`（整数查询），不能用 `listByStatus(...).size`
                //    —— 后者把整列拉进内存且带 LIMIT，超过上限后数字是错的。
                inboxCount = store.countByStatus("inbox"),
                openCount = store.countByStatus("open"),
                doneCount = store.countByStatus("done"),
                // ⚠️ **刊头「到期」计数** —— 走**与跳转目标同一套表达式**
                //    （S04「今天」视图，见 `ui/Views`）→ 文案/统计/跳转三者自洽。
                dueCount = Views.count(store, DueBuckets.TODAY_VIEW_ID, DueBuckets.today()),
                terminal = store.terminalStatusLiterals(),
                reopen = def?.prop("status")?.values?.firstOrNull { !it.terminal }?.value,
                prioLabels = def?.prop("prio")?.values?.associate { it.value to it.label }.orEmpty(),
            )
        }
        dueItems = snapshot.due
        tidyItems = snapshot.tidy
        planRaw = snapshot.plans
        planOrder = snapshot.planOrder
        capturedToday = snapshot.capturedToday
        capturedLast7Days = snapshot.capturedLast7Days
        counts = Triple(snapshot.inboxCount, snapshot.openCount, snapshot.doneCount)
        dueCount = snapshot.dueCount
        terminal = snapshot.terminal
        reopen = snapshot.reopen
        prioLabels = snapshot.prioLabels
        // ---- V2.77 智能默认页签（owner 授权 · Claude 走查 P0-1 的最后一截）----
        // 默认仍落「队列」（SPEC-screens.md S01/S03），**唯一例外**：首次读完那一趟，
        // 队列为空（到期空 且 待整理空）而「计划」非空 → 直接落「计划」。
        // 理由：那是用户唯一有事可看的一页，落在空队列上等于开屏一个空态。
        // ⚠️ 只在 `loaded` 从 false→true **那一次**判（重读库里不会突然换页签 ——
        //    用户正在看的东西不该被一次刷新切走）；`tabChosen` 保证手动选择永不被覆盖。
        val firstLoad = !loaded
        loaded = true
        if (firstLoad &&
            !tabChosen &&
            snapshot.due.isEmpty() &&
            snapshot.tidy.isEmpty() &&
            snapshot.plans.isNotEmpty()
        ) {
            tab = TodayTab.DAY
        }
    }

    /**
     * 写一个属性值 —— `BlockDetailScreen.writeValue` 的**最小等价实现**
     * （`putValue` + 可撤销的 Snackbar）。
     *
     * ⚠️ 今日屏只写 `status` 一个属性，所以不需要详情页那套「输入器 + 局部实体 + 弹层」
     *    → 复制那 20 行只会带来两份需要同步维护的撤销逻辑；**行为保持一致**才是要求。
     */
    fun writeValue(blockId: String, key: String, value: Value, previous: Value?, label: String) {
        store.putValue(blockId, key, value)
        reloadKey++
        snackbar.show(message = "已更新$label", actionLabel = "撤销") {
            if (previous != null) {
                // 撤销 = 写回旧值（属性级撤销必须带回旧值，§3.6.5）
                store.putValue(blockId, key, previous)
                reloadKey++
            } else if (store.deleteProperty(blockId, key)) {
                // ⚠️ **之前没有这个属性 → 撤销 = 写属性级墓碑**（让属性重新消失）。
                //    不能用 `RestoreProperty`：它读的是「已存在但被墓碑」的值，
                //    对「刚创建」的属性只会原值重写一遍 → **撤销静默无效**。
                reloadKey++
            } else {
                snackbar.show("撤销失败")
            }
        }
    }

    /**
     * 状态点的「终态 ↔ 非终态」切换（原型 `planToggle`，`index.html:2540-2546`）。
     *
     * ⚠️ **两个方向的目标值都从 `type_def` 推导**：终态取 [terminal]（`ValueOption.terminal`），
     *    恢复取该类型的第一个非终态。写死 `"done"` / `"open"` 会让自定义状态失效（D31）。
     */
    fun toggleStatus(item: PlanItem) {
        val isTerminal = item.status != null && item.status in terminal
        val target = if (isTerminal) reopen else terminal.firstOrNull()
        if (target == null) {
            // 类型定义里没有可落的目标 → **不写库**，明说原因（不静默失败）
            snackbar.show(
                if (isTerminal) "状态定义里没有可恢复的非终态" else "状态定义里没有终态，无法标记完成",
            )
            return
        }
        writeValue(
            blockId = item.id,
            key = "status",
            value = Value.Enum(target),
            previous = item.status?.let { Value.Enum(it) },
            label = "状态",
        )
    }

    /** 「调整顺序」的上移 / 下移（原型 `planMove`，`index.html:2561-2569`）—— **不是拖拽**。 */
    fun movePlan(id: String, delta: Int) {
        val list = plans.toMutableList()
        val i = list.indexOfFirst { it.id == id }
        val j = i + delta
        if (i < 0 || j < 0 || j >= list.size) return
        val moved = list[i]
        list[i] = list[j]
        list[j] = moved
        val next = list.map { it.id }
        // ⚠️ 只改本机顺序：不写数据、不跨端同步（每台设备排得不一样是正常的）
        planOrderStore.save(next)
        planOrder = next   // 立即生效：`plans` 由 remember 重算，**不重查库**
        orderSheetFor = null
        snackbar.show("顺序已更新 · 仅本机，不跨端同步")
    }

    // 「记一条」= 项目现有的捕获入口（与底栏中央键同一条路径，不另造）
    // V2.60：不再是跳全屏 CaptureActivity —— 由 MainActivity 弹「记一条」半屏
    val capture = onQuickCapture

    Box(modifier = Modifier.fillMaxSize()) {
        GlassBackdrop(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = Space.lg)
                    // 底栏是浮层 —— 列表最后一条必须能滚到它上面（不被药丸压住）
                    .padding(bottom = Dock.height + Dock.bottomMargin + Space.md),
            ) {
                Spacer(Modifier.height(Space.md))

                // ---------------------------------------------------------- 刊头
                Masthead(
                    // 【视觉减法实验】眉标 Z-NOTE / TODAY + 01 / 04 已去掉 —— 只留标题 + 副行
                    title = "今日",
                    subtitleContent = {
                        if (!loaded) {
                            // 与其他屏一致：还没读到库就不显示计数（否则会先闪一行 0）
                            Text(
                                text = "读取中…",
                                style = ZNoteType.Body,
                                color = palette.textSecondary,
                            )
                        } else {
                            // ⚠️ 两个计数**各自可点**（D59 / SPEC S01 规则②）——
                            //    「到期」→ S04「今天」视图；「待整理」→ S29 待整理。
                            // ⚠️ **文案/统计/跳转三者同源**（`model/DueBuckets`）：
                            //    文案「N 项到期未完成」· 统计 = `today` 视图的条数 ·
                            //    跳转 = `today` 视图 → 点进去看到的条数 == 刊头数字。
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CountLink(
                                    text = DueBuckets.dueCountLabel(dueCount),
                                    onClick = { onOpenView(DueBuckets.TODAY_VIEW_ID) },
                                )
                                Text(
                                    text = " · ",
                                    style = ZNoteType.Body,
                                    color = palette.textSecondary,
                                )
                                CountLink(
                                    text = "${counts.first} 条待整理",
                                    onClick = onOpenInbox,
                                )
                            }
                        }
                    },
                    trailing = {
                        // 铃铛 = 提醒入口（原型 `:2646`）。功能未落地 → 明说，不做死按钮。
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(palette.fillWeak3)
                                // V2.68：去掉「尚未落地（T-P0-01）」的技术提示（新手反馈看不懂）
                                .clickable { snackbar.show("提醒功能即将推出") }
                                .semantics { contentDescription = "提醒" }
                                .padding(Space.sm),
                        ) {
                            ZNoteIconView(
                                icon = ZNoteIcon.BELL,
                                size = IconSize.small,
                                tint = palette.textSecondary,
                            )
                        }
                    },
                )

                Spacer(Modifier.height(Space.lg))

                // ------------------------------------------------------ 四宫格
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Space.lg),
                ) {
                    // V2.63：单一强调色 —— 今日 / 收集箱 / 进行中 统一到主色青（原「今日」用琥珀，已回收）；
                    //    完成 = 语义绿（`--status-done`，唯一钉死的语义色）
                    // V2.76：文案「今日」→「今日捕获」—— 与页签「计划」（原「今日」）消歧义：
                    //    这一格说的是**今天捕获了几条**，不是「今天要做的事」
                    // V2.77：第二格「收集箱」→「待整理」—— 这个数字就是 inbox 计数，
                    //    底栏第 2 格 tab · S29 屏名 · 队列分组名都叫「待整理」→ **同一个东西四个叫法**收成一个。
                    //    ⚠️ **只改 UI 文案**：`type_def` 里 `inbox` 的 label「收集箱」（数据层）
                    //    与 `statusLabel("inbox")`（状态值显示名）**不动** —— 改数据层 label 会牵动
                    //    老库迁移 / 测试 / 导出格式（成本远大于收益）。
                    StatTile(capturedToday.toString(), "今日捕获", palette.brandCyan, Modifier.weight(1f))
                    StatTile(counts.first.toString(), "待整理", palette.brandCyan, Modifier.weight(1f))
                    StatTile(counts.second.toString(), "进行中", palette.brandCyan, Modifier.weight(1f))
                    StatTile(counts.third.toString(), "完成", palette.brandGreen, Modifier.weight(1f))
                }

                Spacer(Modifier.height(Space.xs))

                // 7 日滚动日均（原型 `:1961`）—— 用固定 Locale，避免不同区域的小数点变形
                Text(
                    text = "近 7 日 $capturedLast7Days 条 · 日均 ${
                        String.format(Locale.US, "%.1f", capturedLast7Days / 7.0)
                    }",
                    style = ZNoteType.Caption,
                    color = palette.textTertiary,
                )

                Spacer(Modifier.height(Space.lg))

                // -------------------------------------------------- 分段控件
                SegmentedControl(
                    items = TodayTab.entries.map { it.label },
                    selectedIndex = tab.ordinal,
                    // V2.77：手动切过 → 记下来（智能默认页签只在这一位为 false 时才可能改）
                    onSelect = {
                        tab = TodayTab.entries[it]
                        tabChosen = true
                    },
                )

                Spacer(Modifier.height(Space.md))

                // ------------------------------------------------------ 页签内容
                // V2.67：切页签带「淡入淡出 + 8dp 上移」（原来硬切、且两个页签共用同一滚动位置）
                val tabEnter = Motion.viewSwitchIn()
                val tabExit = Motion.viewSwitchOut()
                val queueListState = rememberLazyListState()
                val dayListState = rememberLazyListState()
                AnimatedContent(
                    targetState = tab,
                    transitionSpec = {
                        (tabEnter togetherWith tabExit).using(SizeTransform(clip = false))
                    },
                    modifier = Modifier.weight(1f),
                    label = "today-tab",
                ) { shownTab ->
                    LazyColumn(
                        state = if (shownTab == TodayTab.QUEUE) queueListState else dayListState,
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(Space.sm),
                        contentPadding = PaddingValues(bottom = Space.lg),
                    ) {
                        when (shownTab) {
                            TodayTab.QUEUE -> queueItems(
                                due = dueItems,
                                tidy = tidyItems,
                                loaded = loaded,
                                onOpen = onOpen,
                                onOpenInbox = onOpenInbox,
                                onCapture = capture,
                            )
                            TodayTab.DAY -> {
                                if (!loaded) {
                                    // 读取中不显示 0（与队列页签「读取中不渲染空态」同一口径）
                                    item(key = "day-loading") {
                                        Text(
                                            text = "读取中…",
                                            style = ZNoteType.Body,
                                            color = palette.textSecondary,
                                        )
                                    }
                                } else {
                                    item(key = "day-stat") {
                                        PlanStatRow(
                                            total = plans.size,
                                            done = plans.count { it.status != null && it.status in terminal },
                                            // 预计工时只累计**未完成**的（原型 `:2615`）
                                            est = PlanText.formatEst(
                                                plans
                                                    .filter { it.status == null || it.status !in terminal }
                                                    .sumOf { it.estMin ?: 0 },
                                            ),
                                        )
                                    }
                                    if (plans.isEmpty()) {
                                        // V2.67：今日页签此前没有空态 —— 0 项时只剩统计行 + 一片空白
                                        item(key = "day-empty") {
                                            ZNoteEmptyState(
                                                title = "今天还没有安排",
                                                icon = ZNoteIcon.INBOX,
                                                modifier = Modifier.padding(top = Space.xl),
                                                action = {
                                                    ZNoteButton(
                                                        text = "记一条",
                                                        primary = false,
                                                        onClick = capture,
                                                    )
                                                },
                                            )
                                        }
                                    }
                                    items(plans, key = { "plan-${it.id}" }) { plan ->
                                        val done = plan.status != null && plan.status in terminal
                                        val planTitle =
                                            plan.title.ifBlank { plan.body.ifBlank { "（无标题）" } }
                                        PlanCard(
                                            title = planTitle,
                                            // ⚠️ 正文与标题逐字相同时**不显示第二行**（V2.74 走查 P1-3）——
                                            //    捕获的单行条目 `title` 就是正文首行的回落 → 同一句话印两遍
                                            body = PlanText.cardSecondLine(planTitle, plan.body).orEmpty(),
                                            chips = planChips(plan, prioLabels),
                                            done = done,
                                            statusLabel = plan.status?.let { statusLabel(it) },
                                            statusColor = plan.status?.let { statusColorOf(it) },
                                            onOpen = { onOpen(plan.id) },
                                            onGrip = { orderSheetFor = plan.id },
                                            onToggleStatus = { toggleStatus(plan) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // ------------------------------------------------ 半屏「调整顺序」（原型 :2548-2559）
    // V2.67：AnimatedSheetHost 包一层 → 进退场动画；state = 当前可排的条目 id。
    val sheetId = orderSheetFor
    val sheetIndex = if (sheetId != null) plans.indexOfFirst { it.id == sheetId } else -1
    if (sheetId != null && sheetIndex < 0) {
        // 条目在重排后消失（被删 / 取消计划）→ 关掉半屏，不留死面板
        LaunchedEffect(sheetId) { orderSheetFor = null }
    }
    AnimatedSheetHost(state = if (sheetId != null && sheetIndex >= 0) sheetId else null) { id ->
        val index = plans.indexOfFirst { it.id == id }
        ZNoteSheet(onDismiss = { orderSheetFor = null }, title = "调整顺序") {
            Column(modifier = Modifier.padding(horizontal = Space.xl)) {
                Text(
                    text = "「今天先做哪个」是本地 UI 状态 —— 只改本机顺序，" +
                        "不写进数据、不跨端同步。每台设备排得不一样是正常的。",
                    style = ZNoteType.BodySmall,
                    color = palette.textSecondary,
                )
                Spacer(Modifier.height(Space.md))
                Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                    ZNoteButton(
                        text = "上移",
                        primary = false,
                        enabled = index > 0,
                        modifier = Modifier.weight(1f),
                        onClick = { movePlan(id, -1) },
                    )
                    ZNoteButton(
                        text = "下移",
                        primary = false,
                        enabled = index >= 0 && index < plans.size - 1,
                        modifier = Modifier.weight(1f),
                        onClick = { movePlan(id, 1) },
                    )
                }
                Spacer(Modifier.height(Space.sm))
                ZNoteButton(
                    text = "关闭",
                    primary = false,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { orderSheetFor = null },
                )
            }
        }
    }
}

/**
 * 队列页签的三段内容 —— 原型 `todayQueueTab`（`index.html:2587-2611`）。
 *
 * 分组规则：**到期** = due 非空且状态非终态（[NoteStore.listDueOpen] 已实现）；
 * **待整理** = status == inbox（[NoteStore.listInbox]）。两组都空 → 空态 + 「记一条」。
 *
 * ⚠️ 分组标题的计数用**实际列表长度** —— 与展开后的条目数严格一致，
 *    避免「标题 5 条、展开 3 条」（超过 limit 时才会出现，但数字对不上就是缺陷）。
 *
 * ⚠️ **V2.76：待整理组是「执行提醒」不是整理台**（`SPEC-screens.md` S01 规则⑥）——
 *    最多显示 [TIDY_PREVIEW_LIMIT] 条 + 「还有 N 条 · 去整理」；分组头常驻「去整理 →」
 *    入口（→ S29）。此前该组直接 `items(tidyOnly)` 显示全量且无入口 → 规格偏差已收尾。
 *    点条目仍**只进详情**（整理动作只在 S29，不在本组重复承载）。
 */
private fun LazyListScope.queueItems(
    due: List<BlockSummary>,
    tidy: List<BlockSummary>,
    loaded: Boolean,
    onOpen: (String) -> Unit,
    onOpenInbox: () -> Unit,
    onCapture: () -> Unit,
) {
    // ⚠️ 读取中不要渲染空态（否则加载完成的瞬间会闪一下「今天没有要做的事」）
    if (!loaded) return
    // V2.68：同一条既有 due 又是 inbox 时，会同时在「到期」和「待整理」两组各出现一次
    //        （实测：给收集箱条目设了截止后队列里同一条出现两次）→ 待整理组去掉已在到期组的条目
    val tidyOnly = tidy.filter { t -> due.none { it.id == t.id } }
    if (due.isEmpty() && tidyOnly.isEmpty()) {
        item(key = "queue-empty") {
            ZNoteEmptyState(
                // 【视觉减法实验】空态只留一句 —— description 已去掉
                title = "今天没有要做的事",
                icon = ZNoteIcon.INBOX,
                modifier = Modifier.padding(top = Space.xl),
                action = {
                    ZNoteButton(text = "记一条", primary = false, onClick = onCapture)
                },
            )
        }
        return
    }
    if (due.isNotEmpty()) {
        item(key = "due-label") {
            SectionLabel(text = "到期", trailing = due.size.toString())
        }
        items(due, key = { "due-${it.id}" }) { summary -> BlockCard(summary, onOpen) }
    }
    if (tidyOnly.isNotEmpty()) {
        item(key = "tidy-label") {
            val palette = LocalZNotePalette.current
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = Space.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // ⚠️ 计数写的是**全量**条数（不是预览条数）—— 它就是「还有多少要整理」
                SectionLabel(
                    text = "待整理",
                    trailing = tidyOnly.size.toString(),
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "去整理 →",
                    style = ZNoteType.BodySmall,
                    color = palette.brandCyan,
                    modifier = Modifier
                        .clip(RoundedCornerShape(Radius.control))
                        .clickable(onClick = onOpenInbox)
                        .padding(horizontal = Space.xs, vertical = Space.xs),
                )
            }
        }
        // 待整理组不画状态点（状态恒为「收集箱」，与分组名同义 —— V2.68 去冗余）
        items(tidyOnly.take(TIDY_PREVIEW_LIMIT), key = { "tidy-${it.id}" }) { summary ->
            BlockCard(summary, onOpen, showStatus = false)
        }
        if (tidyOnly.size > TIDY_PREVIEW_LIMIT) {
            item(key = "tidy-more") {
                val palette = LocalZNotePalette.current
                Text(
                    text = "还有 ${tidyOnly.size - TIDY_PREVIEW_LIMIT} 条 · 去整理",
                    style = ZNoteType.BodySmall,
                    color = palette.brandCyan,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(Radius.control))
                        .clickable(onClick = onOpenInbox)
                        .padding(vertical = Space.xs),
                )
            }
        }
    }
}

/** 队列「待整理」分组最多显示几条（`SPEC-screens.md` S01 规则⑥）。 */
private const val TIDY_PREVIEW_LIMIT = 3

/**
 * 计划卡的元信息胶囊 —— 优先级 · 预估 · 截止日（原型 `:2529-2533`）。
 *
 * ⚠️ 优先级显示**中文 label**（`高/中/低`），不是存储字面量（`high`）；
 *    label 从 `type_def` 的 `ValueOption.label` 取（[prioLabels]），不在 UI 里写死映射。
 * ⚠️ 截止日 `MM/DD`（原型 `b.due.slice(5).replace("-","/")`）；库里的 `due` 是
 *    ISO8601 **UTC 时刻**，必须先按本地时区还原成日期，直接切字符串会切到 `T` 后面。
 *    ⚠️ **格式化规则在 `PlanText.dueBadge`** —— S04「全部」的卡片徽标也走它
 *    （同一份数据在两个列表里必须显示同一个日期，V2.74 走查 P1-4）。
 */
private fun planChips(plan: PlanItem, prioLabels: Map<String, String>): List<String> = buildList {
    plan.prio?.let { add(prioLabels[it] ?: it) }
    // ⚠️ 只显示**有意义的**预估：`est = 0` 按「没设」处理（`formatEst` 会输出「—」，
    //    在胶囊里是噪音，原型之所以总显示是因为它的示例数据里都有值）
    plan.estMin?.takeIf { it > 0 }?.let { add(PlanText.formatEst(it)) }
    PlanText.dueBadge(plan.due)?.let { add(it) }
}

/**
 * 刊头副行里的一个可点计数（原型 `.mast .s a`）。
 *
 * ⚠️ 原型用**虚线下划线**表示可点；Compose 的 `TextDecoration` 只有实线
 *    → 用实线下划线表达同一个语义（差异已记入交付说明）。
 */
@Composable
private fun CountLink(text: String, onClick: () -> Unit) {
    // V2.82：去掉整行下划线 —— 两个计数各带一条下划线，读起来像一条被下划线
    //        连起来的链接带（同时像 Markdown 语法）。可点语义仍在（触控 + TalkBack）。
    Text(
        text = text,
        style = ZNoteType.Body,
        color = LocalZNotePalette.current.textSecondary,
        modifier = Modifier.clickable(onClick = onClick),
    )
}

/**
 * 队列页的条目卡片 —— 玻璃条（D35）。
 *
 * ⚠️ 标题取 `title` 属性（T-P0-25 的回落已在查询侧完成），**不是** `body` 首行；
 *    两者都空才显示占位。
 */
@Composable
private fun BlockCard(item: BlockSummary, onOpen: (String) -> Unit, showStatus: Boolean = true) {
    GlassStrip(
        title = item.title.ifBlank { item.body.ifBlank { "（无内容）" } },
        meta = relativeTime(item.updatedAt),
        onClick = { onOpen(item.id) },
        trailing = {
            if (showStatus && item.status != null) {
                StatusDot(
                    label = statusLabel(item.status),
                    color = statusColorOf(item.status),
                )
            }
        },
    )
}

/**
 * 外观选择 —— **深浅两套都可选**（D35.5：浅色不是反色，是另一套材质）。
 *
 * 三档：跟随系统 / 强制深色 / 强制浅色。
 *
 * ⚠️ 入口已按 D63 从首屏 ⋮ 菜单移到 S13「我的」（[MeScreen] 调用本组件）——
 *    仍留在本文件是历史位置，移动属独立重构，不在 S01 重写范围内。
 */
@Composable
internal fun AppearanceDialog(
    current: ThemeMode,
    onSelect: (ThemeMode) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalZNotePalette.current
    ZNoteDialog(
        title = "外观与动效",
        onDismiss = onDismiss,
        actions = {
            ZNoteDialogTextAction(text = "关闭", onClick = onDismiss)
        },
        content = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "深色是玻璃材质的主场；浅色版是另一套材质，不是反色。",
                    style = ZNoteType.Body,
                    color = palette.textSecondary,
                    modifier = Modifier.padding(bottom = Space.md),
                )
                for (mode in ThemeMode.entries) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onSelect(mode)
                                onDismiss()
                            }
                            .padding(vertical = Space.sm),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = mode.label,
                            style = ZNoteType.Body,
                            color = if (mode == current) palette.brandCyan else palette.textPrimary,
                        )
                        if (mode == current) {
                            Spacer(Modifier.weight(1f))
                            Text(
                                text = "当前",
                                style = ZNoteType.Caption,
                                color = palette.brandCyan,
                            )
                        }
                    }
                }
            }
        },
    )
}

// ---------------------------------------------------------------- 辅助

internal fun statusLabel(status: String): String = when (status) {
    "inbox" -> "收集箱"
    "open" -> "进行中"
    "done" -> "完成"
    else -> status
}

/** 相对时间 —— "刚刚 / 3 分钟前 / 昨天 / 2026-11-05"。 */
internal fun relativeTime(ts: Long, now: Long = System.currentTimeMillis()): String {
    val diff = now - ts
    val minute = 60_000L
    val hour = 60 * minute
    val day = 24 * hour
    return when {
        diff < minute -> "刚刚"
        diff < hour -> "${diff / minute} 分钟前"
        diff < day -> "${diff / hour} 小时前"
        diff < 2 * day -> "昨天"
        diff < 7 * day -> "${diff / day} 天前"
        else -> java.time.Instant.ofEpochMilli(ts)
            .atZone(java.time.ZoneId.systemDefault())
            .toLocalDate()
            .toString()
    }
}
