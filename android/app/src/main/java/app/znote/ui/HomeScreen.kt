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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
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
import app.znote.model.PlanStatus
import app.znote.nav.Motion
import app.znote.model.PlanText
import app.znote.model.Value
import app.znote.theme.DockBar
import app.znote.theme.GlassBackdrop
import app.znote.theme.GlassStrip
import app.znote.theme.IconSize
import app.znote.theme.LocalZNotePalette
import app.znote.theme.Masthead
import app.znote.theme.MastheadBell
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import app.znote.data.listDueOpen
import app.znote.data.listInbox
import app.znote.data.listPlanItems
import app.znote.data.capturedToday
import app.znote.data.capturedLast7Days
import app.znote.data.countByStatus
import app.znote.data.terminalStatusLiterals
import app.znote.data.putValue
import app.znote.data.deleteProperty
import app.znote.data.detailTypeId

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
    /** 刊头铃铛 → S15 唤醒与提醒（V2.89 起可点）。 */
    onOpenReminder: () -> Unit,
) {
    val context = LocalContext.current
    val palette = LocalZNotePalette.current
    // 写库走 Dispatchers.IO（见 writeValue）—— 需要组合作用域
    val scope = rememberCoroutineScope()
    // ⚠️ 「今天先做哪个」是**本地 UI 状态**（原型 `:2553`）→ SharedPreferences，不写数据
    val planOrderStore = remember { PlanOrderStore(context) }

    // ⚠️ **V2.123：`tab` / `tabChosen` 必须 `rememberSaveable`** —— 原来用 `remember`
    //    → 打开任一待办（压栈）后返回，本 destination 重建 → 页签被重置回「队列」
    //    （V2.77 的智能默认再判一次：计划里的条目没有截止日、队列里根本不出现
    //     → 用户以为「我刚看的那些东西不见了」）。
    //    `rememberSaveable` 在同一个 `NavBackStackEntry` 的 SaveableStateHolder 里跨
    //    详情返回 / 底栏切换 / 配置变化复原。
    var tab by rememberSaveable { mutableStateOf(TodayTab.QUEUE) }
    // ⚠️ `loaded` **保持 `remember`**（故意不 saveable）：它下面那批 `dueItems` / `tidyItems` /
    //    `planRaw` … 都是 `remember`（重建后是空表）。若把 `loaded` 存成 true，
    //    重建的第一帧就是「loaded = true + 空列表」→ 先闪一下「今天没有要做的事」的空态，
    //    等 IO 回来再跳成真实内容。保持 false → 第一帧走「读取中…」（`!loaded` 分支），
    //    与首次进入同一套加载态。
    var loaded by remember { mutableStateOf(false) }
    /**
     * 用户**手动切过**页签 → 之后不再替他改默认（V2.77 智能默认页签的护栏）。
     *
     * ⚠️ 只认「用户自己选过」—— 自动落「计划」那一次**不算**用户选择。
     * ⚠️ V2.123：与 `tab` 一起 `rememberSaveable` —— 只要不同时存下来，重建后这一位
     *    回到 false，智能默认就会在「用户明确选过队列」的情况下再替他判一次。
     */
    var tabChosen by rememberSaveable { mutableStateOf(false) }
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
                due = store.listDueOpen(DUE_LIMIT),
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
        prioLabels = snapshot.prioLabels
        // ---- V2.77 智能默认页签（owner 授权 · Claude 走查 P0-1 的最后一截）----
        // 默认仍落「队列」（SPEC-screens.md S01/S03），**唯一例外**：首次读完那一趟，
        // 队列为空（到期空 且 待整理空）而「计划」非空 → 直接落「计划」。
        // 理由：那是用户唯一有事可看的一页，落在空队列上等于开屏一个空态。
        // ⚠️ 只在 `loaded` 从 false→true **那一次**判（重读库里不会突然换页签 ——
        //    用户正在看的东西不该被一次刷新切走）；`tabChosen` 保证手动选择永不被覆盖。
        // ⚠️ V2.123：这里**只会落「计划」、从不落「队列」** —— 从详情返回时 `tab` 是从
        //    saved state 复原的值，条件不满足就原样不动（用户看的东西不会被切走）。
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
        // ⚠️ 写库走 Dispatchers.IO（不在主线程直写 SQLite）。
        //    撤销回调走 SnackbarController 的挂起回调（Activity 级 scope，不依赖本屏 scope），
        //    回调内的写库在 IO 上做（2026-12-22 · A6）。
        scope.launch {
            withContext(Dispatchers.IO) { store.putValue(blockId, key, value) }
            reloadKey++
            snackbar.show(message = "已更新$label", actionLabel = "撤销") {
                // ⚠️ 撤销写库走 IO（2026-12-22 · A6）—— Snackbar 回调是挂起的，不在主线程写 SQLite
                if (previous != null) {
                    // 撤销 = 写回旧值（属性级撤销必须带回旧值，§3.6.5）
                    withContext(Dispatchers.IO) { store.putValue(blockId, key, previous) }
                    reloadKey++
                } else if (withContext(Dispatchers.IO) { store.deleteProperty(blockId, key) }) {
                    // ⚠️ **之前没有这个属性 → 撤销 = 写属性级墓碑**（让属性重新消失）。
                    //    不能用 `RestoreProperty`：它读的是「已存在但被墓碑」的值，
                    //    对「刚创建」的属性只会原值重写一遍 → **撤销静默无效**。
                    reloadKey++
                } else {
                    snackbar.show("撤销失败")
                }
            }
        }
    }

    /**
     * 状态点的「终态 ↔ 非终态」切换（原型 `planToggle`，`index.html:2540-2546`）。
     *
     * ⚠️ **目标字面量按「该条目自己的类型定义」取**（2026-12-22 · 审计 A2）：
     *    - 恢复：优先 `open`（进行中），否则第一个非终态 —— 原型是 `b.status = "open"`；
     *      原来取 `type:todo` 的第一个非终态，而选项顺序是 inbox → open → done
     *      → **恢复会掉回 `inbox`（待整理）**；
     *    - 完成：该类型自己的第一个 terminal 选项 —— 原来是**所有类型**的并集
     *      （`ConcurrentHashMap` 迭代顺序不定，且可能写出别的类型的字面量）。
     *    类型定义里没有合法目标 → **不写库**，明说原因（不静默失败）。
     */
    fun toggleStatus(item: PlanItem) {
        scope.launch {
            // 两件事都在 IO 上算：条目自己的 type_id（`detailTypeId`）+ 它类型的 status 选项
            val decision = withContext(Dispatchers.IO) {
                val ownType = store.detailTypeId(item.id)?.let { store.type(it) }
                val options = (ownType ?: store.type(NoteStore.DEFAULT_TYPE_ID))
                    ?.prop("status")?.values.orEmpty()
                PlanStatus.decide(item.status, options, terminal)
            }
            val wasTerminal = decision.wasTerminal
            val target = decision.target
            if (target == null) {
                snackbar.show(
                    if (wasTerminal) {
                        "没有可恢复的状态 —— 请到「类型管理」检查状态选项"
                    } else {
                        "没有可标记为「完成」的状态 —— 请到「类型管理」检查状态选项"
                    },
                )
                return@launch
            }
            writeValue(
                blockId = item.id,
                key = "status",
                value = Value.Enum(target),
                previous = item.status?.let { Value.Enum(it) },
                label = "状态",
            )
        }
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
        snackbar.show("顺序已更新（只保存在这台手机）")
    }

    // ⚠️ V2.124：本屏不再持有「记一条」入口 —— 队列空态的「记一条」按钮已去掉
    //    （与「计划」空态、底栏中央「＋」是同一动作，同屏两个一模一样的入口没有意义），
    //    空态改成一句可执行的指引（见 `queueItems`）。

    Box(modifier = Modifier.fillMaxSize()) {
        GlassBackdrop(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = Space.page)
                    // 底栏是浮层 —— 列表最后一条必须能滚到它上面（不被药丸压住）
                    .padding(bottom = DockBar.containerHeight + DockBar.bottomMargin + Space.md),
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
                        // 铃铛 = 提醒入口；黑白墨稿：裸细线铃铛（无圆底）、墨色
                        // V2.89：S15 落地 —— 直接进「唤醒与提醒」
                        // V2.124：热区 48dp（`MastheadBell`）
                        MastheadBell(onClick = onOpenReminder)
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
                    //    **不动**（改数据层 label 会牵动老库迁移 / 测试 / 导出格式）；
                    //    `statusLabel("inbox")` 的界面显示名已在 V2.118 一并改为「待整理」（见 HomeScreenParts）。
                    // 黑白墨稿（2026-12-23）：四格数字统一主色（墨）—— 原来的「完成 = 绿」在灰阶
                    //    色板里会变成深灰，和另外三格的墨黑不一致 → 统一走 brandCyan。
                    StatTile(capturedToday.toString(), "今日捕获", palette.brandCyan, Modifier.weight(1f))
                    StatTile(counts.first.toString(), "待整理", palette.brandCyan, Modifier.weight(1f))
                    StatTile(counts.second.toString(), "进行中", palette.brandCyan, Modifier.weight(1f))
                    StatTile(counts.third.toString(), "完成", palette.brandCyan, Modifier.weight(1f))
                }

                // 黑白墨稿（2026-12-23）：设计稿没有「近 7 日 · 日均」这行 → 移除（页面更干净）
                Spacer(Modifier.height(Space.lg))

                // -------------------------------------------------- 分段控件
                // 黑白墨稿：分段控件居中、只包内容宽（不是全宽）
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    SegmentedControl(
                        items = TodayTab.entries.map { it.label },
                        selectedIndex = tab.ordinal,
                        fillWidth = false,
                        // V2.77：手动切过 → 记下来（智能默认页签只在这一位为 false 时才可能改）
                        onSelect = {
                            tab = TodayTab.entries[it]
                            tabChosen = true
                        },
                    )
                }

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
                                // 0.24.1 · C：计划里未完成的条数（空态用）+ 直达「计划」页签
                                plannedOpenCount = plans.count {
                                    it.status == null || it.status !in terminal
                                },
                                onOpenPlans = {
                                    tab = TodayTab.DAY
                                    tabChosen = true
                                },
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
                                                // V2.118：去掉这里的「记一条」按钮 —— 与底栏中央「＋」是
                                                //        同一个动作（同屏两个一模一样的入口）；且在本页签
                                                //        点它保存的条目会落「待整理」、不会出现在计划里
                                                //        （计划只收 plan=true：待整理点「→ 待办」才写入）。
                                                //        改成一句可执行的指引（空态仍不是死路）。
                                                description = "给「待整理」里的条目点「→ 待办」，它就会排到这里。",
                                                icon = ZNoteIcon.INBOX,
                                                modifier = Modifier.padding(top = Space.xl),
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
                    text = "「今天的先后顺序」只保存在这台手机，调整它不会改动条目的内容。",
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
