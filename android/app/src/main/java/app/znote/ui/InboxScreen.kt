package app.znote.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.znote.data.BlockSummary
import app.znote.data.NoteStore
import app.znote.model.Value
import app.znote.theme.BarAccent
import app.znote.theme.DockBar
import app.znote.theme.SegmentedControl
import app.znote.theme.GlassBackdrop
import app.znote.theme.GlassStrip
import app.znote.theme.GlassSurface
import app.znote.theme.IconSize
import app.znote.theme.LocalZNotePalette
import app.znote.theme.Masthead
import app.znote.theme.Radius
import app.znote.theme.Sheet
import app.znote.theme.Space
import app.znote.theme.ZNoteButton
import app.znote.theme.ZNoteEmptyState
import app.znote.theme.ZNoteIcon
import app.znote.theme.ZNoteIconView
import app.znote.theme.ZNoteSheet
import app.znote.theme.ZNoteType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import app.znote.data.listInbox
import app.znote.data.blockProperties
import app.znote.data.putValue
import app.znote.data.deleteBlock
import app.znote.data.restoreBlock
import app.znote.data.deleteProperty
import app.znote.data.inWriteTransaction
import app.znote.data.fileAsNote
import app.znote.data.fileAsTodo
import app.znote.data.setBlockType

/** 待整理列表的读取上限（`NoteStore.listInbox` 的显式 limit）—— 达到时刊头写明「仅显示前 N 条」。 */
private const val INBOX_LIMIT = 200

/**
 * S29 · 待整理（一级格 2 · 整理）—— `SPEC-screens.md` v1.3 / D38 / 原型 `SCREENS.tidy`。
 *
 * **捕获的固定落点（INV-N1）**：零决策捕获产生的块全部进这里（`status === "inbox"`）。
 *
 * ## 形态（对齐原型）
 *
 * ```
 * 刊头      「待整理」+「N 条未分类 · 最早的 X」+ 铃铛（V2.62 起眉标/编号已去）
 * 筛选      全部 N / 超过 3 天 · M                    [批量]   ← V2.76
 * 多选栏    已选 N 条 · 批量归档 · 取消（进入批量模式或有选中时出现）
 * 卡片      未分类 + 来源 / 标题 / 时间 / 动作（→ 待办 · 丢弃）/ 右上选择圈
 * ```
 *
 * ## 多选的进入方式（V2.76）
 *
 * 原型 S29 的刊头有 `[批量]` 入口；V2.67 曾把「点卡片 = 多选」改成「点卡片 = 进详情 +
 * 右侧选择圈 = 多选」→ 多选入口变得不可发现（Codex 走查没找到）。V2.76 补回显式的
 * 「批量」按钮（筛选行右端）：点它进多选模式，**此后点卡片 = 切换选中**；
 * 已有选中时点卡片同样是切换（V2.67 的行为原样保留 → 不回归）。
 * 批量模式 / 取消 / 批量动作完成后退出（系统返回键 = 取消）。
 *
 *
 * ## 与原型的三处「已知差异」（不是漏做）
 *
 * ① 原型第三动作「笔记」**未上**：系统里只有默认类型 `todo`，没有 `note` 类型
 *    （round3 X6 待 Zpy 拍板）→ 不放一个点了没反应的死按钮。
 * ② 单条动作走 Snackbar 撤销（与原型一致）；批量撤销同样走 Snackbar。
 * ③ 「超过 3 天」用 `updatedAt` 近似捕获时间 —— inbox 条目未被编辑过，二者相等。
 */
@Composable
fun InboxScreen(
    store: NoteStore,
    refreshToken: Int,
    snackbar: SnackbarController,
    onQuickCapture: () -> Unit,
    /** 打开条目详情 —— V2.67：此前整卡点击只能多选，待整理里的条目打不开详情。 */
    onOpen: (String) -> Unit,
    /** 刊头铃铛 → S15 唤醒与提醒（V2.89 起可点）。 */
    onOpenReminder: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalZNotePalette.current
    val scope = rememberCoroutineScope()

    var items by remember { mutableStateOf<List<BlockSummary>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }
    /** 筛选：全部 / 超过 3 天（原型 `STATE.tidyFilter`）。 */
    var onlyOverdue by remember { mutableStateOf(false) }
    /** 多选（原型 `STATE.tidySel`）—— 点卡片本体 = 选中；点卡片里的动作按钮 = 单条动作。 */
    var selected by remember { mutableStateOf(emptySet<String>()) }
    /**
     * 显式「批量」模式（V2.76）—— 点筛选行右端的「批量」进入。
     *
     * ⚠️ 它**只决定点卡片的含义**（进入后 0 条选中也算多选模式，多选栏可见但
     *    「批量归档」禁用）；退出方式：取消 / 批量动作完成 / 系统返回键。
     */
    var batchMode by remember { mutableStateOf(false) }
    var bulkSheet by remember { mutableStateOf(false) }
    // 多选栏退场动画期间 selected 已清空 —— 记住最后一个数字，避免闪「已选 0 条」
    var lastSelectedCount by remember { mutableStateOf(0) }
    LaunchedEffect(selected.size) {
        if (selected.isNotEmpty()) lastSelectedCount = selected.size
    }

    /** 是否处于多选（V2.76：批量模式 **或** 已有选中）—— 点卡片 = 切换选中。 */
    val selectionMode = batchMode || selected.isNotEmpty()

    /** 退出多选：清空选中 + 退出批量模式。 */
    fun exitSelection() {
        selected = emptySet()
        batchMode = false
    }

    // 批量模式下系统返回键 = 取消（不退出本屏 —— 用户想退的是多选）
    BackHandler(enabled = batchMode) { exitSelection() }

    // 「超过 3 天」阈值（原型 `tidyOverdueCount`：3 天前的条目）
    val overdueThreshold = 3L * 24 * 60 * 60 * 1000
    fun isOverdue(item: BlockSummary): Boolean =
        System.currentTimeMillis() - item.updatedAt >= overdueThreshold

    val overdueCount = items.count { isOverdue(it) }
    val shown = if (onlyOverdue) items.filter { isOverdue(it) } else items

    suspend fun reload() {
        items = withContext(Dispatchers.IO) { store.listInbox(INBOX_LIMIT) }
        // 列表刷新后清掉已不存在的选中项
        selected = selected.filter { id -> items.any { it.id == id } }.toSet()
        loaded = true
    }

    // refreshToken 变化 = 捕获回来 / 从详情页返回 → 重新读（与 HomeScreen 同一机制）
    LaunchedEffect(refreshToken) { reload() }

    fun fileAsTodo(item: BlockSummary) {
        // ⚠️ 写库走 Dispatchers.IO（不在主线程直写 SQLite）。
        //    撤销回调走 SnackbarController 的挂起回调（Activity 级 scope，不依赖本屏 scope），
        //    回调内的写库在 IO 上做（2026-12-22 · A6）。
        scope.launch {
            // V2.68：归入待办的同时加入「今日计划」（plan=true）——
            //   实测：「进行中」的条目在今日屏的两个页签都看不到（队列只有 到期/待整理 两组，
            //   今日页签只列 plan=true）→ 点「→ 待办」后条目去向成谜。现写入 plan 旧值供撤销。
            // ⚠️ 写入抽到数据层 `NoteStore.fileAsTodo`：status + plan 同一事务（2026-12-22 · A5），
            //    并带异常兜底（失败回滚 + 明确提示，不让协程异常崩掉）。
            val outcome = runCatching {
                withContext(Dispatchers.IO) { store.fileAsTodo(item.id) }
            }
            val prevPlan = outcome.getOrElse {
                snackbar.show("归入待办失败")
                return@launch
            }
            reload()
            // V2.76：补去向释义 —— 只写「已归入待办」的话，用户不知道它进了哪个页签
            //        （V2.68 起同时写 plan=true → 它出现在「计划」页签里）
            snackbar.show("已归入待办 · 已加入「计划」", actionLabel = "撤销") {
                // ⚠️ 撤销走 IO + 同一事务（2026-12-22 · A6）
                withContext(Dispatchers.IO) {
                    store.inWriteTransaction {
                        store.putValue(item.id, "status", Value.Enum("inbox"))
                        if (prevPlan == null) {
                            store.deleteProperty(item.id, "plan")
                        } else {
                            store.putValue(item.id, "plan", prevPlan)
                        }
                    }
                }
                scope.launch { reload() }
            }
        }
    }

    /** 「笔记」快捷动作（设计稿 02 · X6）—— 归为 note 类型、status → open（离开待整理）。 */
    fun fileAsNote(item: BlockSummary) {
        scope.launch {
            val ok = withContext(Dispatchers.IO) { store.fileAsNote(item.id) }
            if (!ok) {
                snackbar.show("转为笔记失败")
                return@launch
            }
            reload()
            snackbar.show("已转为笔记", actionLabel = "撤销") {
                withContext(Dispatchers.IO) {
                    store.inWriteTransaction {
                        store.setBlockType(item.id, item.typeId)
                        store.putValue(item.id, "status", Value.Enum(item.status ?: "inbox"))
                    }
                }
                scope.launch { reload() }
            }
        }
    }

    fun discard(item: BlockSummary) {
        // ⚠️ 写库走 Dispatchers.IO（不在主线程直写 SQLite）。
        scope.launch {
            val ok = withContext(Dispatchers.IO) { store.deleteBlock(item.id) }
            if (!ok) return@launch
            reload()
            snackbar.show("已丢弃", actionLabel = "撤销") {
                // ⚠️ 撤销走 IO（2026-12-22 · A6）—— 不在主线程同步写 SQLite
                withContext(Dispatchers.IO) { store.restoreBlock(item.id) }
                scope.launch { reload() }
            }
        }
    }

    /** 批量归档 → 待办。撤销 = 批量写回 `inbox`（+ 恢复 plan 原值，V2.68）。 */
    fun bulkTodo() {
        val ids = selected.toList()
        if (ids.isEmpty()) return
        // ⚠️ 写库走 Dispatchers.IO（不在主线程直写 SQLite）。
        scope.launch {
            val prevPlans = withContext(Dispatchers.IO) {
                val prevs = ids.associateWith { id ->
                    store.blockProperties(id).firstOrNull { it.first == "plan" }?.second
                }
                // ⚠️ 整批归档在**同一个事务**里（2026-12-22 · A5）
                store.inWriteTransaction {
                    ids.forEach { id -> store.putValue(id, "status", Value.Enum("open")) }
                    ids.forEach { id -> store.putValue(id, "plan", Value.Bool(true)) }
                }
                prevs
            }
            exitSelection()
            bulkSheet = false
            reload()
            snackbar.show("已归入待办 ${ids.size} 条 · 已加入「计划」", actionLabel = "撤销") {
                // ⚠️ 批量撤销走 IO + 同一事务（2026-12-22 · A6）——
                //    选中 100–200 条时在主线程同步写 = 卡死主线程。
                withContext(Dispatchers.IO) {
                    store.inWriteTransaction {
                        ids.forEach { id -> store.putValue(id, "status", Value.Enum("inbox")) }
                        ids.forEach { id ->
                            val p = prevPlans[id]
                            if (p == null) store.deleteProperty(id, "plan") else store.putValue(id, "plan", p)
                        }
                    }
                }
                scope.launch { reload() }
            }
        }
    }

    /** 批量归档 → 丢弃（块级墓碑，进回收站）。撤销 = 逐条恢复。 */
    fun bulkDrop() {
        val ids = selected.toList()
        if (ids.isEmpty()) return
        // ⚠️ 写库走 Dispatchers.IO（不在主线程直写 SQLite）。
        scope.launch {
            withContext(Dispatchers.IO) { ids.forEach { id -> store.deleteBlock(id) } }
            exitSelection()
            bulkSheet = false
            reload()
            snackbar.show("已丢弃 ${ids.size} 条", actionLabel = "撤销") {
                // ⚠️ 批量恢复走 IO + 同一事务（2026-12-22 · A6）
                withContext(Dispatchers.IO) {
                    store.inWriteTransaction { ids.forEach { id -> store.restoreBlock(id) } }
                }
                scope.launch { reload() }
            }
        }
    }

    // V2.60：改为「记一条」半屏（由 MainActivity 统一弹）
    val openCapture = onQuickCapture

    GlassBackdrop(modifier = modifier.fillMaxSize()) {
        // V2.68：外层包 Box —— 多选栏改为**底部浮层**（见下），不占 Column 流的位置
        Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = Space.page)
                .padding(bottom = DockBar.containerHeight + DockBar.bottomMargin + Space.md),
        ) {
            Spacer(Modifier.height(Space.md))

            // ---- 刊头（原型 `.mast`：眉标 + 标题 + 「N 条未分类 · 最早的 X」+ 铃铛）----
            Masthead(
                // V2.62：与今日屏同款 —— 眉标 + 编号已去掉（V2.61 实验已确认）
                title = "待整理",
                subtitle = if (!loaded) {
                    "读取中…"
                } else {
                    val oldest = items.lastOrNull()?.let { relativeTime(it.updatedAt) }
                    // 达到读取上限时如实写明（与「全部」搜索的「仅前 N 条」同一口径）
                    "${items.size} 条未分类" +
                        (if (items.size >= INBOX_LIMIT) " · 仅显示前 $INBOX_LIMIT 条" else "") +
                        if (oldest != null) " · 最早的 $oldest" else ""
                },
                trailing = {
                    // 黑白墨稿：裸细线铃铛（无圆底）、墨色（与今日屏同一处理）
                    Box(
                        modifier = Modifier
                            .clickable { onOpenReminder() }
                            .padding(Space.xs),
                    ) {
                        ZNoteIconView(
                            icon = ZNoteIcon.BELL,
                            size = IconSize.medium,
                            tint = palette.textPrimary,
                        )
                    }
                },
            )

            if (!loaded) {
                Spacer(Modifier.height(Space.xl))
                return@Column
            }

            // V2.118：刊头与筛选行之间的间距 —— 此前漏了（副标题与分段控件贴在一起）。
            Spacer(Modifier.height(Space.md))

            // ---- 筛选：分段（全部 N | 超过 3 天 · M）+ 右端「批量」----
            // 「批量」是设计稿之外的既有功能入口（V2.76 多选），保留在右端不滚。
            // V2.118：改为同一行的 Row —— 此前是 Box 里绝对定位（分段居中 + 批量贴右端），
            //   两者互不避让 → 窄屏上只差十几 dp 就相碰；分段撑满剩余宽度，不再居中漂着。
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.sm),
            ) {
                SegmentedControl(
                    items = listOf("全部 ${items.size}", "超过 3 天 · $overdueCount"),
                    selectedIndex = if (onlyOverdue) 1 else 0,
                    modifier = Modifier.weight(1f),
                    onSelect = { onlyOverdue = it == 1 },
                )
                InboxFilterPill(
                    text = "批量",
                    selected = batchMode,
                    onClick = { if (batchMode) exitSelection() else batchMode = true },
                )
            }
            Spacer(Modifier.height(10.dp))

            // （V2.68：多选栏从「列表前插入」改为底部浮层 —— 见本屏末尾的 AnimatedVisibility）

            if (items.isEmpty() || shown.isEmpty()) {
                ZNoteEmptyState(
                    title = if (onlyOverdue) "没有超过 3 天的条目" else "没有待整理的条目",
                    // V2.62：跟今日屏空态同一标准 —— 默认态只留一句；只有「超过 3 天」筛选的指引句留着
                    description = if (onlyOverdue) "切回「全部」看看。" else null,
                    icon = ZNoteIcon.INBOX,
                    modifier = Modifier.padding(vertical = Space.xxl),
                )
                if (!onlyOverdue) {
                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        ZNoteButton(text = "记一条", onClick = { openCapture() })
                    }
                }
                return@Column
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                // 多选时底部多留一截 —— 浮层多选栏会盖在列表最下面的条目上
                contentPadding = PaddingValues(
                    bottom = if (selectionMode) 72.dp else Space.lg,
                ),
                verticalArrangement = Arrangement.spacedBy(Space.sm),
            ) {
                items(shown, key = { it.id }) { item ->
                    InboxCard(
                        item = item,
                        overdue = isOverdue(item),
                        selected = item.id in selected,
                        // 批量模式或已有选中 → 点卡片 = 切换多选；否则 = 打开详情
                        selectionMode = selectionMode,
                        onToggle = {
                            selected = if (item.id in selected) selected - item.id else selected + item.id
                        },
                        onOpen = { onOpen(item.id) },
                        onTodo = { fileAsTodo(item) },
                        onNote = { fileAsNote(item) },
                        onDrop = { discard(item) },
                    )
                }
            }
        }

        // ---- 多选栏（原型 `bulkbar`）：已选 N 条 · 批量归档 · 取消 ----
        // V2.68：**底部浮层**（悬在列表上方、底栏之上）—— 此前插在筛选行与列表之间，
        //        一出现就把整个列表下移 ~60px → 刚瞄好的第二个选择圈位置就变了
        //        （实测连点两张卡只选中 1 条）；动画也从「展开推挤」改为「上滑」。
        AnimatedVisibility(
            visible = selectionMode,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                // ⚠️ 必须与 Column 同样避让系统导航栏 —— 漏了 navigationBarsPadding 时浮层落在
                //    dock 上方 32px 左右、压住底栏 tab 区（实测点「取消」会点到「我的」）
                .navigationBarsPadding()
                .padding(horizontal = Space.page)
                .padding(bottom = DockBar.containerHeight + DockBar.bottomMargin + Space.md),
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
        ) {
            // 批量模式下 0 条选中也要显示栏（否则进了多选看不出自己在多选里）
            val count = if (selectionMode) selected.size else lastSelectedCount
            GlassSurface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(Radius.card)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Space.md, vertical = Space.sm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "已选 $count 条",
                        style = ZNoteType.BodySmall,
                        color = palette.textPrimary,
                    )
                    Spacer(Modifier.weight(1f))
                    // V2.76：0 条选中时「批量归档」禁用（点开只有空半屏）
                    ZNoteButton(
                        text = "批量归档",
                        enabled = selected.isNotEmpty(),
                        onClick = { bulkSheet = true },
                    )
                    Text(
                        text = "取消",
                        style = ZNoteType.BodySmall,
                        color = palette.brandCyan,
                        modifier = Modifier
                            .clip(RoundedCornerShape(Radius.control))
                            .clickable { exitSelection() }
                            .padding(horizontal = Space.sm, vertical = Space.xs),
                    )
                }
            }
        }
        }
    }

    // ---- 批量归档半屏（原型 `openBulkSheet`）----
    // V2.67：AnimatedSheetHost —— 进退场动画；state 取「当前选中集合」
    //        （退出动画期间仍有 N 条可显示，不会闪「归档 0 条」）。
    val bulkState = if (bulkSheet && selected.isNotEmpty()) selected else null
    AnimatedSheetHost(state = bulkState) { sel ->
        val count = sel.size
        ZNoteSheet(
            onDismiss = { bulkSheet = false },
            title = "归档 $count 条",
            description = "一次写入 $count 条 · 可撤销",
        ) {
            Column(Modifier.padding(horizontal = Space.xl)) {
                GlassStrip(
                    title = "→ 待办",
                    // V2.76：去向写清 —— 改的是状态（进行中），同时加入「计划」页签
                    meta = "转成待办，并加入「计划」页签",
                    chevron = true,
                    onClick = { bulkTodo() },
                )
                Spacer(Modifier.height(Space.sm))
                GlassStrip(
                    title = "丢弃",
                    meta = "进回收站，3 天内可恢复",
                    chevron = true,
                    onClick = { bulkDrop() },
                )
                Spacer(Modifier.height(Sheet.bottomPadding))
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text(
                        text = "取消",
                        style = ZNoteType.BodySmall,
                        color = palette.brandCyan,
                        modifier = Modifier
                            .clip(RoundedCornerShape(Radius.control))
                            .clickable { bulkSheet = false }
                            .padding(horizontal = Space.lg, vertical = Space.sm),
                    )
                }
            }
        }
    }
}

/** 待整理筛选 pill —— 原型 `.tidyfilters span`。 */
@Composable
private fun InboxFilterPill(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalZNotePalette.current
    val shape = RoundedCornerShape(percent = 50)
    Box(
        modifier = modifier
            .clip(shape)
            .background(if (selected) p.surfaceSoft else Color.Transparent)
            .border(1.dp, if (selected) Color.Transparent else p.glassHair, shape)
            .clickable(onClick = onClick)
            // V2.118：触控高度保底 40dp（此前 5dp×2 + 12.5sp ≈ 26dp，低于 40dp 基线）
            .heightIn(min = 40.dp)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = ZNoteType.BodySmall.copy(
                fontSize = 12.5.sp,
                fontWeight = if (selected) androidx.compose.ui.text.font.FontWeight.Medium else androidx.compose.ui.text.font.FontWeight.Normal,
            ),
            color = if (selected) p.brandCyan else p.textSecondary,
        )
    }
}

/**
 * 待整理卡片 —— 原型 `.tidystrip`：
 * 未分类 + 来源 → 标题 → 时间 → 动作行；右上角为多选圈。
 */
@Composable
private fun InboxCard(
    item: BlockSummary,
    /** 超过 3 天（左缘色条深灰 · 黑白墨稿 `.card.bar.amber`）。 */
    overdue: Boolean,
    selected: Boolean,
    /** 多选模式（批量模式或已有选中）→ 点卡片 = 切换选中；否则 = 打开详情。 */
    selectionMode: Boolean,
    onToggle: () -> Unit,
    onOpen: () -> Unit,
    onTodo: () -> Unit,
    onNote: () -> Unit,
    onDrop: () -> Unit,
) {
    val p = LocalZNotePalette.current
    GlassSurface(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                // 黑白墨稿 `.card.bar::before`：左缘 5dp 色条（浅灰 / 超 3 天深灰）
                .drawBehind {
                    drawRect(
                        color = if (overdue) p.brandAmberInk else p.surfaceSoft,
                        size = Size(5.dp.toPx(), size.height),
                    )
                }
                // V2.67：点卡片本体 = 打开详情（此前只能多选，条目打不开详情）；
                //        已有多选 → 点卡片 = 切换选中（保持原多选流）
                .clickable(onClick = if (selectionMode) onToggle else onOpen)
                .padding(horizontal = Space.lg, vertical = Space.md),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "未分类",
                    style = ZNoteType.Caption.copy(
                        fontSize = 10.5.sp,
                        letterSpacing = 0.14.em,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                    ),
                    color = p.brandCyan,
                )
                Spacer(Modifier.width(Space.sm))
                Text(
                    text = "捕获",
                    style = ZNoteType.BodySmall.copy(fontSize = 12.sp),
                    color = p.textSecondary,
                )
                Spacer(Modifier.weight(1f))
                // 选择圈本身可点 —— 没进入多选时也能点它进入多选（V2.67）
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(onClick = onToggle)
                        .padding(Space.sm),
                ) {
                    SelectionRing(selected = selected)
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = item.title.ifBlank { item.body.ifBlank { "（空内容）" } },
                // 黑白墨稿 `.card-title`：15.5 / 600
                style = ZNoteType.Body.copy(
                    fontSize = 15.5.sp,
                    lineHeight = 21.sp,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                ),
                color = p.textPrimary,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = relativeTime(item.updatedAt),
                // 黑白墨稿 `.card-meta`：11.5 / 辅灰
                style = ZNoteType.Caption.copy(fontSize = 11.5.sp, lineHeight = 16.sp),
                color = p.textTertiary,
            )
            Spacer(Modifier.height(9.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                InboxActionButton(text = "→ 待办", primary = true, onClick = onTodo)
                InboxActionButton(text = "笔记", primary = false, onClick = onNote)
                InboxActionButton(text = "丢弃", primary = false, danger = true, onClick = onDrop)
            }
        }
    }
}

/** 多选圈（原型 `.tidystrip .sel`）—— 20dp 圆；选中 = 品牌青底 + 内缩 2dp 的留白环。 */
@Composable
private fun SelectionRing(selected: Boolean) {
    val p = LocalZNotePalette.current
    Box(
        modifier = Modifier
            .size(20.dp)
            .clip(CircleShape)
            .background(if (selected) p.brandCyan else Color.Transparent)
            .border(1.5.dp, if (selected) p.brandCyan else p.glassHair, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            // 原型 `.tidystrip .sel` 选中态：`box-shadow: inset 0 0 0 2px var(--sc-low)`
            // → 贴边 2dp 的亮色内环（中心仍是品牌青）。
            Box(
                Modifier
                    .size(16.dp)
                    .border(2.dp, p.surfaceRaiseStrong, CircleShape),
            )
        }
    }
}

/**
 * 待整理动作胶囊 —— 黑白墨稿 `.pill`（02 待整理）：
 *
 * - 主（→ 待办）= 浅灰底 + 墨字 SemiBold（`.pill.main`，**不是**黑底白字）
 * - 丢弃 = 红字 + 浅红描边（`.pill.danger`）
 * - 其余 = 白底 + 描边 + 中灰字
 *
 * ⚠️ 触控高度仍保底 40dp（V2.67 真机实测：27dp 容易点偏）—— 视觉是胶囊，热区更高。
 */
@Composable
private fun InboxActionButton(
    text: String,
    primary: Boolean,
    danger: Boolean = false,
    onClick: () -> Unit,
) {
    val p = LocalZNotePalette.current
    val shape = RoundedCornerShape(percent = 50)
    val ink = when {
        primary -> p.brandCyanInk
        danger -> p.brandDanger
        else -> p.textSecondary
    }
    Box(
        modifier = Modifier
            .clip(shape)
            .background(if (primary) p.surfaceSoft else p.surfaceRaise)
            .border(1.dp, if (primary) Color.Transparent else if (danger) p.brandDangerA30 else p.glassHair, shape)
            .clickable(onClick = onClick)
            // V2.67：触控高度 27dp → 40dp（原 5dp 竖内距太矮，手指容易点偏）
            .heightIn(min = 40.dp)
            .padding(horizontal = 11.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = ZNoteType.BodySmall.copy(
                fontSize = 11.sp,
                fontWeight = if (primary) androidx.compose.ui.text.font.FontWeight.SemiBold
                else androidx.compose.ui.text.font.FontWeight.Medium,
            ),
            color = ink,
        )
    }
}
