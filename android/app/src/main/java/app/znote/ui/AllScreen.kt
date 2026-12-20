package app.znote.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.znote.data.BlockSummary
import app.znote.data.NoteStore
import app.znote.model.PlanText
import app.znote.nav.Motion
import app.znote.nav.PresetViews
import app.znote.theme.Dock
import app.znote.theme.GlassBackdrop
import app.znote.theme.GlassStrip
import app.znote.theme.LocalZNotePalette
import app.znote.theme.Masthead
import app.znote.theme.PropChip
import app.znote.theme.Radius
import app.znote.theme.SearchSlot
import app.znote.theme.SectionLabel
import app.znote.theme.Space
import app.znote.theme.StatusDot
import app.znote.theme.ZNoteChip
import app.znote.theme.ZNoteEmptyState
import app.znote.theme.ZNoteIcon
import app.znote.theme.ZNoteType
import app.znote.theme.statusColorOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * **时间线视图 ID** —— UI 层视图，**不在** Rust 的 `PRESET_VIEWS` 里。
 *
 * 为什么单独存在：预置视图清单的每一项都是**一条 filter 表达式**（`SPEC-core-model.md` §11.2.2），
 * 而时间线不是筛选条件，是**另一种排布方式**（按本地日期分组 + 日期条）。把它塞进
 * Rust 清单会污染「视图 = filter」这条契约；放在 UI 层则符合
 * `SPEC-screens.md` INV-N2「时间线 / 按类型 / 筛选是 S04 内的视图切换」。
 */
const val TIMELINE_VIEW = "timeline"

/** 搜索结果上限（与 `NoteStore.search` 的默认 limit 同值）—— 命中数达到它时顶栏写明「仅前 N 条」。 */
private const val SEARCH_LIMIT = 50

/**
 * **「按类型」tab 的视图 ID** —— 原型 `#/view/type` 的落点。
 *
 * 与 Rust `PRESET_VIEWS` 里旧的 `by_type`（`type == "todo"` 的 filter）同 id，
 * 但 UI 层不再把它当 filter 跑：本屏把它渲染成**按 `type_def` 分组**的排布（原型 `SCREENS.view` 的 `tab === "type"`）。
 */
const val BY_TYPE_VIEW = "by_type"

/**
 * S04 · 全部（底栏一级格 3 · **查找**）。
 *
 * ## 为什么一个屏装两种排布
 *
 * `SPEC-screens.md` §3 INV-N2 规定：**时间线 / 按类型 / 筛选都是本屏内的视图切换，
 * 不是一级屏**。所以 v1.3 把原来的「时间线」一级屏降级成一个视图，与 8 个预置视图
 * 平级 —— 底部导航第 3 格因此从「时间线」变成「全部」。
 *
 * ## 筛选规则不在 Android
 *
 * 非时间线视图一律走 **Rust 的 filter 引擎**（`PresetViews.exprOf` → `ExportBridge.matches`）。
 * 视图清单也来自 Rust（`PresetViews.all()`）—— **Android 不复制清单**（`CLAUDE.md` §3.2）。
 *
 * ## 四态（`SPEC-screens.md` §5）
 *
 * ① 有条目 ② 该视图无条目 ③ 筛选中 ④ 无错误态（规格如此）
 *
 * @param viewId 当前视图 ID（`timeline` 或预置视图 ID）
 * @param onSelectView 切视图 —— **替换**当前条目，不压栈（见 `ZNoteNavHost` 的 popUpTo）
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AllScreen(
    store: NoteStore,
    refreshToken: Int,
    viewId: String,
    onOpen: (String) -> Unit,
    onSelectView: (String) -> Unit,
    modifier: Modifier = Modifier,
    /**
     * 搜索模式的**预置搜索词**（`null` = 没有）。
     *
     * ⚠️ **旧深链 `search?q=xxx` 靠它落到本屏的搜索模式**（D61 / `SPEC-screens.md:597`：
     *    URL 保留以兼容深链与分享链接）—— 有词就预填并直接出结果，**不落空、不死路**。
     */
    initialQuery: String? = null,
    /** 未落地的入口（按类型 →「画布 →」）要能明说 —— 不做死按钮。 */
    snackbar: SnackbarController,
) {
    var blocks by remember { mutableStateOf<List<BlockSummary>>(emptyList()) }
    /**
     * 当前列表里各条的**截止日**（`块 id → ISO8601 UTC`）—— 卡片上的到期徽标用它。
     *
     * ⚠️ **与 `blocks` 同一批 IO 读回**（`NoteStore.dueDatesOf` 是一次 `IN` 查询）——
     *    不能画到哪条再查哪条（200 条 = 200 次 SQL）。
     * ⚠️ 「今日」页签的卡片一直有 `12/25` 徽标，S04 的同一张卡此前**没有**
     *    （V2.74 走查 P1-4）→ 同一份数据两个列表两种长相。
     */
    var dues by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    /** 「按类型」tab 的类型清单（从 `type_def` 读 —— 类型是数据）。 */
    var types by remember { mutableStateOf<List<app.znote.model.TypeDef>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }
    var selectedDay by remember { mutableStateOf<LocalDate?>(null) }
    // ---- 视图切换（T-P1-04）----
    // ⚠️ **当前视图是屏内状态**，初值 = 路由参数（深链 `all?view=xxx` 靠它落地）。
    //    切视图**不再换 destination** → 屏内内容转场（`AnimatedContent`）语义准确，
    //    且不必再用「压栈再全弹」的 `popUpTo(ALL){inclusive=true}` 技巧。
    var currentViewId by remember { mutableStateOf(viewId) }
    // ⚠️ **路由参数变化时同步回屏内状态** —— 外部深链（`all?view=xxx`）进入、
    //    或别处导航过来时，路由参数是新的真相源。
    //    ⚠️ **不能无条件同步** —— 屏内切换时 `onSelectView` 会把新 id 写回路由，
    //    两者值相同 → `currentViewId != viewId` 为假 → 不会覆盖屏内状态（无抖动）。
    LaunchedEffect(viewId) {
        if (viewId != currentViewId) {
            currentViewId = viewId
            selectedDay = null
        }
    }
    // ---- 搜索模式（S02 寄生在 S04 内 · D61）----
    var query by remember { mutableStateOf(initialQuery.orEmpty()) }
    var hits by remember { mutableStateOf<List<BlockSummary>>(emptyList()) }
    /** 命中集的截止日 —— 与 [hits] 同一批 IO 读回（卡片到期徽标用，见 [dues]）。 */
    var hitDues by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var searchLoaded by remember { mutableStateOf(true) }
    var filter by remember { mutableStateOf(SearchMode.Filter()) }
    val palette = LocalZNotePalette.current

    val isTimeline = currentViewId == TIMELINE_VIEW
    val isByType = currentViewId == BY_TYPE_VIEW
    // ⚠️ **搜索模式 = 有搜索词**（与原型 `qFilterChips(q)` 的「只在有搜索词时出现」一致）。
    val searching = query.isNotBlank()

    // ---- 原型 `SCREENS.view` 的三视图 tab：时间线 / 按类型 / 筛选 ▾ ----
    // 「筛选」tab 里的预置视图 = Rust 的 PRESET_VIEWS 去掉 by_type（by_type 在本屏是「按类型」tab）
    val filterViews = remember { PresetViews.all().filter { it.id != BY_TYPE_VIEW } }
    // 上次在「筛选」tab 里选中的预置视图 —— 从「时间线」点回「筛选」时落回它
    var lastFilterView by remember {
        mutableStateOf(
            if (filterViews.any { it.id == currentViewId }) currentViewId
            else filterViews.firstOrNull()?.id ?: "inbox",
        )
    }
    LaunchedEffect(viewId) {
        if (filterViews.any { it.id == viewId }) lastFilterView = viewId
    }
    val activeTab = when {
        isTimeline -> "timeline"
        isByType -> BY_TYPE_VIEW
        else -> "filter"
    }

    fun selectView(id: String) {
        if (id == currentViewId) return
        currentViewId = id
        // ⚠️ **切视图要重置日期筛选** —— 新视图的条目集不同，
        //    留着旧视图选中的日期会让用户以为新视图是空的。
        selectedDay = null
        if (id != TIMELINE_VIEW && id != BY_TYPE_VIEW) lastFilterView = id
        onSelectView(id)
    }

    // ⚠️ `refreshToken` 进 key：捕获页保存 / 回收站恢复后返回，列表要刷新
    // ⚠️ **key 用 `currentViewId`（屏内状态）而非路由参数 `viewId`** —— 切视图改的是屏内状态。
    // 是否已经完成过一次加载 —— 只有「首次」才进空白加载态（V2.67）
    var everLoaded by remember { mutableStateOf(false) }
    LaunchedEffect(currentViewId, refreshToken) {
        // ⚠️ V2.67：切视图 / 刷新时**不再**把 loaded 置回 false ——
        //    之前每次切视图都先 loaded=false → AnimatedContent 的 200ms 转场里淡入的是空白，
        //    等 IO 回来内容再硬切出来，转场等于白播。现在保留旧列表直到新数据到位。
        if (!everLoaded) loaded = false
        blocks = withContext(Dispatchers.IO) {
            if (isTimeline || isByType) store.listRecent(200) else runView(store, currentViewId)
        }
        // ⚠️ 截止日与列表**同一批 IO**（一次 `IN` 查询）—— 卡片上的到期徽标（V2.74 P1-4）
        dues = withContext(Dispatchers.IO) { store.dueDatesOf(blocks.map { it.id }) }
        if (isByType) {
            types = withContext(Dispatchers.IO) { store.allTypesForExport() }
        }
        loaded = true
        everLoaded = true
    }

    // ⚠️ **搜索就地过滤，不换屏**（`SPEC-screens.md:201`）—— 只重查库，不导航。
    //    检索走 `NoteStore.search`（FTS5 trigram / LIKE 降级，**离线可用**）。
    LaunchedEffect(query) {
        val q = query.trim()
        if (q.isEmpty()) {
            hits = emptyList()
            hitDues = emptyMap()
            searchLoaded = true
            return@LaunchedEffect
        }
        // ⚠️ V2.67：180ms 防抖 —— 原来每敲一个字就查一次库，且查询期间结果区被清空 → 闪
        delay(180)
        searchLoaded = false
        hits = withContext(Dispatchers.IO) { store.search(q, SEARCH_LIMIT) }
        // ⚠️ 截止日与命中集同一批 IO（一次 `IN` 查询）—— 卡片到期徽标（V2.74 P1-4）
        hitDues = withContext(Dispatchers.IO) { store.dueDatesOf(hits.map { it.id }) }
        searchLoaded = true
    }

    // 二次筛选后的结果（纯函数 → 可单测）
    val shown = remember(hits, filter) { SearchMode.apply(hits, filter) }
    val searchEmpty = remember(query, hits.size, shown.size) {
        SearchMode.emptyStateOf(query, hits.size, shown.size)
    }

    // 日期条固定显示「今天往前 7 天」，有内容的那天底下打点
    val railDays = remember { (6 downTo 0).map { LocalDate.now().minusDays(it.toLong()) } }
    val dayCounts = remember(blocks) { blocks.groupingBy { localDate(it.updatedAt) }.eachCount() }
    val groups = remember(blocks, selectedDay) {
        groupByDay(blocks).filter { selectedDay == null || it.date == selectedDay }
    }

    GlassBackdrop(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = Space.lg)
                // 底栏是浮层 —— 内容必须让出它的高度，否则最后几条被压住
                .padding(bottom = Dock.height + Dock.bottomMargin + Space.md),
        ) {
            Spacer(Modifier.height(Space.md))

            Masthead(
                // V2.62：与今日屏同款 —— 眉标 + 编号已去掉
                title = "全部",
                // ⚠️ **搜索态下副标题必须跟着搜索走** —— 否则同屏出现两个数字
                //    （刊头说「N 条」· 搜索槽说「M 条」）→ 与本轮修的刊头口径同类问题。
                subtitle = when {
                    searching -> if (!searchLoaded) {
                        "搜索中…"
                    } else {
                        // V2.70：命中了整页上限（50）时如实写「仅前 50 条」—— 否则用户以为就这么多
                        "「$query」· ${shown.size} 条" +
                            if (hits.size >= SEARCH_LIMIT) " · 仅前 $SEARCH_LIMIT 条" else ""
                    }
                    !loaded -> "读取中…"
                    isTimeline -> if (selectedDay == null) {
                        // 原型 `.mast .s`：N 条 · 最近更新 X
                        "${blocks.size} 条 · 最近更新 ${
                            blocks.maxByOrNull { it.updatedAt }?.let { relativeTime(it.updatedAt) } ?: "—"
                        }"
                    } else {
                        "${selectedDay!!.monthValue} 月 ${selectedDay!!.dayOfMonth} 日 · ${
                            groups.sumOf { it.items.size }
                        } 条"
                    }
                    isByType -> "${blocks.size} 条 · 最近更新 ${
                        blocks.maxByOrNull { it.updatedAt }?.let { relativeTime(it.updatedAt) } ?: "—"
                    }"
                    else -> "「${PresetViews.labelOf(currentViewId)}」· ${blocks.size} 条"
                },
            )

            Spacer(Modifier.height(Space.md))

            // ---- 搜索槽（S02 的入口就在本屏 · D61）----
            // ⚠️ **就地过滤，不换屏**（`SPEC-screens.md:201`）：输入只改本屏内容。
            // ⚠️ `SearchSlot` 此前**零调用方** → 本轮接入，它就是为这个位置设计的。
            SearchSlot(
                query = query,
                // ⚠️ 结果计数 = **二次筛选后**的条数（用户看到的就是这个数）。
                resultCount = if (searching) shown.size else null,
                placeholder = "搜索正文 / 标题 / 标签 / 类型名",
                onQueryChange = { query = it },
            )

            Spacer(Modifier.height(Space.md))

            // ---- 三视图 tab（原型 `tabs`）：时间线 / 按类型 / 筛选 ▾ ----
            // ⚠️ **切视图 = 改屏内状态 + 播内容转场**（T-P1-04 · `SPEC-ui.md` §3.3）。
            //    同时**同步回路由**（`onSelectView`）→ 深链/分享链接仍带着当前视图。
            // ⚠️ V2.67：**搜索态下隐藏视图 chips** —— 搜索态优先渲染（见下方 AnimatedContent），
            //    此前 chips 仍可点 → 点了重播转场 + 重查库，但画面不变（空点一下）。
            if (!searching) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                    item(key = "tab-timeline") {
                        ZNoteChip(
                            text = "时间线",
                            selected = activeTab == "timeline",
                            onClick = { selectView(TIMELINE_VIEW) },
                        )
                    }
                    item(key = "tab-by-type") {
                        ZNoteChip(
                            text = "按类型",
                            selected = activeTab == BY_TYPE_VIEW,
                            onClick = { selectView(BY_TYPE_VIEW) },
                        )
                    }
                    item(key = "tab-filter") {
                        ZNoteChip(
                            text = "筛选 ▾",
                            selected = activeTab == "filter",
                            onClick = { selectView(lastFilterView) },
                        )
                    }
                }

                // ---- 「筛选」tab 下的预置视图 chips（原型：进 filter 才显示 presets）----
                // V2.67：出现/消失带展开动画（此前直接插入 → 列表整体往下跳）
                AnimatedVisibility(
                    visible = activeTab == "filter",
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut(),
                ) {
                    Column {
                        Spacer(Modifier.height(Space.xs))
                        // V2.76：**FlowRow 自动换行**（此前 LazyRow 横滑 → 「已完成 / 最近」在屏外，
                        //        走查里看不到）。顺序不变，只是不再横滑 —— 全部预置视图一屏可见。
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(Space.xs),
                            verticalArrangement = Arrangement.spacedBy(Space.xs),
                        ) {
                            for (view in filterViews) {
                                ZNoteChip(
                                    text = view.label,
                                    selected = view.id == currentViewId,
                                    onClick = { selectView(view.id) },
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(Space.md))

            // ---- 二次筛选 chip 行（**只在搜索态出现**）----
            // ⚠️ 维度 = 类型 / 状态 / 时间（`SPEC-screens.md:205`）。
            if (searching) {
                SearchFilterChips(
                    filter = filter,
                    types = store.allTypesForExport(),
                    onToggleType = { id ->
                        filter = filter.copy(typeId = if (filter.typeId == id) null else id)
                    },
                    onToggleStatus = { st ->
                        filter = filter.copy(status = if (filter.status == st) null else st)
                    },
                    onToggleNewest = { filter = filter.copy(newestFirst = !filter.newestFirst) },
                )
                Spacer(Modifier.height(Space.md))
            }

            // ⚠️ **视图切换的内容转场**（T-P1-04 · `SPEC-ui.md` §3.3）：
            //    「列表内容淡入淡出 + 8dp 上移」—— **内容级**，不是屏幕级。
            //    `AnimatedContent` 的 `targetState` = 当前视图 id → 变了就播转场。
            //    ⚠️ **搜索态不参与转场**（搜索是「就地过滤」，与视图切换无关）→
            //    `targetState` 用「视图 id + 是否搜索态」组合，搜索态变化时用无位移的淡入淡出。
            //
            // ⚠️ **转场必须在 Composable 上下文里算好** —— `AnimatedContent` 的
            //    `transitionSpec` 是**非** Composable 作用域（不能在里面调 `@Composable` 函数，
            //    而 `Motion.viewSwitchIn/Out` 需要 `LocalDensity`）→ 先在这里算，再传进去。
            val viewSwitchEnter = Motion.viewSwitchIn()
            val viewSwitchExit = Motion.viewSwitchOut()
            val searchFadeIn = fadeIn(tween(Motion.SHORT))
            val searchFadeOut = fadeOut(tween(Motion.SHORT))
            AnimatedContent(
                targetState = ViewContentKey(currentViewId, searching),
                transitionSpec = {
                    // ⚠️ **转场种类的判定走纯函数**（`viewTransitionKind`）→ 可 JVM 单测。
                    //    搜索态 = 纯淡入淡出（就地过滤，不该有位移）；
                    //    视图切换 = 淡入淡出 + 8dp 上移（换维度）。
                    when (viewTransitionKind(targetState)) {
                        ViewTransitionKind.SEARCH_FADE -> searchFadeIn togetherWith searchFadeOut
                        ViewTransitionKind.VIEW_SWITCH -> viewSwitchEnter togetherWith viewSwitchExit
                    }.using(SizeTransform(clip = false))
                },
                label = "view-switch",
            ) { key ->
                val shownViewId = key.viewId
                val isTimelineView = shownViewId == TIMELINE_VIEW
                val isByTypeView = shownViewId == BY_TYPE_VIEW
                when {
                    // ⚠️ **搜索态优先** —— 有搜索词时，本屏显示的是搜索结果，不是视图列表。
                    key.isSearching -> when {
                        // ⚠️ V2.67：首次搜索（还没有任何结果）时保持安静；**已有旧结果则继续显示**
                        //    直到新结果返回 —— 原来 `!searchLoaded -> Unit` 每敲一个字清空一次 → 闪
                        !searchLoaded && hits.isEmpty() -> Unit
                        searchEmpty != null -> ZNoteEmptyState(
                            title = searchEmpty.title,
                            description = searchEmpty.hint,
                            icon = ZNoteIcon.SEARCH,
                            modifier = Modifier.padding(top = Space.lg),
                        )
                        else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                            items(shown, key = { it.id }) { item ->
                                ItemCard(
                                    item = item,
                                    meta = relativeTime(item.updatedAt),
                                    due = hitDues[item.id],
                                    onOpen = onOpen,
                                )
                            }
                        }
                    }
                    !loaded -> Unit
                    blocks.isEmpty() -> CenteredHint(
                        title = "这个视图里还没有条目",
                        // V2.62：跟今日屏空态同一标准 —— 副句已去掉
                    )
                    isTimelineView && groups.isEmpty() -> CenteredHint(
                        title = "这一天没有记录",
                        hint = "点日期条上的同一天可取消筛选",
                    )
                    isTimelineView -> TimelineBody(
                        railDays = railDays,
                        dayCounts = dayCounts,
                        selectedDay = selectedDay,
                        onSelectDay = { day -> selectedDay = if (selectedDay == day) null else day },
                        groups = groups,
                        dues = dues,
                        onOpen = onOpen,
                    )
                    isByTypeView -> ByTypeBody(
                        blocks = blocks,
                        types = types,
                        dues = dues,
                        onOpen = onOpen,
                        onCanvas = { typeId -> snackbar.show("画布尚未落地（S06 · $typeId）") },
                    )
                    else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                        items(blocks, key = { it.id }) { item ->
                            ItemCard(
                                item = item,
                                meta = relativeTime(item.updatedAt),
                                due = dues[item.id],
                                onOpen = onOpen,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 搜索模式的**二次筛选 chip 行** —— 类型 / 状态 / 时间三个维度。
 *
 * ⚠️ **维度清单从 `type_def` 来**（D31「类型即数据」）——
 *    类型 chip 用各类型的 `label`，状态 chip 用 `status` 属性的 `ValueOption.label`
 *    → **不硬编码类型 id 与状态字面量**。
 *
 * ⚠️ **每个 chip 可独立开关**（再点一次取消）→ 各维度可叠加。
 */
@Composable
private fun SearchFilterChips(
    filter: SearchMode.Filter,
    types: List<app.znote.model.TypeDef>,
    onToggleType: (String) -> Unit,
    onToggleStatus: (String) -> Unit,
    onToggleNewest: () -> Unit,
) {
    // ⚠️ **状态 chip 的取值来自各类型的 `status` 属性**（`terminal` 决定分组）。
    //    全部类型的状态字面量取**并集**（同一个字面量在不同类型里可能标签不同 → 取首个）。
    val statusOptions = remember(types) {
        types.flatMap { def ->
            def.prop("status")?.values.orEmpty().map { opt -> opt.value to opt.label }
        }.distinctBy { it.first }
    }

    LazyRow(horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
        item(key = "chip-time") {
            ZNoteChip(
                // V2.70：原名「按时间」看不出是排序还是筛选（实测用户困惑）→ 改成能读懂的状态名
                text = "最新在前",
                selected = filter.newestFirst,
                onClick = onToggleNewest,
            )
        }
        items(statusOptions, key = { "chip-status-${it.first}" }) { (value, label) ->
            ZNoteChip(
                text = label,
                selected = filter.status == value,
                onClick = { onToggleStatus(value) },
            )
        }
        items(types, key = { "chip-type-${it.typeId}" }) { def ->
            ZNoteChip(
                text = def.label,
                selected = filter.typeId == def.typeId,
                onClick = { onToggleType(def.typeId) },
            )
        }
    }
}

/**
 * 本屏的一条**列表卡片** —— 四处渲染点共用（时间线 / 按类型 / 预置视图 / 搜索结果）。
 *
 * ⚠️ **抽出来的理由**：卡片的「到期徽标」（V2.74 走查 P1-4）必须**四个列表一个口径** ——
 *    同一个「全部」屏里，时间线有徽标而预置视图没有，比缺功能更糟。
 *
 * @param meta 副行文案（时间线用 `HH:mm`，其余用相对时间）
 * @param due 该条的 `due` 属性值（ISO8601 UTC）—— `null` / 解析失败则不画徽标
 */
@Composable
private fun ItemCard(
    item: BlockSummary,
    meta: String,
    due: String?,
    onOpen: (String) -> Unit,
) {
    val dueLabel = PlanText.dueBadge(due)
    GlassStrip(
        title = item.body.ifBlank { "（无内容）" },
        meta = meta,
        onClick = { onOpen(item.id) },
        trailing = {
            // ⚠️ 徽标在**状态点之前**（与「今日」页签的胶囊行同侧：先客观信息、后状态）
            if (dueLabel != null) {
                PropChip(text = dueLabel)
                Spacer(Modifier.width(Space.sm))
            }
            item.status?.let { status ->
                StatusDot(label = statusLabel(status), color = statusColorOf(status))
            }
        },
    )
}

/** 时间线排布 —— 日期条 + 按天分组。 */
@Composable
private fun TimelineBody(
    railDays: List<LocalDate>,
    dayCounts: Map<LocalDate, Int>,
    selectedDay: LocalDate?,
    onSelectDay: (LocalDate) -> Unit,
    groups: List<DayGroup>,
    dues: Map<String, String>,
    onOpen: (String) -> Unit,
) {
    // ⚠️ **必须包一层 Column** —— `TimelineBody` 是 `AnimatedContent`（= Box）的直接内容：
    //    DateRail + Spacer + LazyColumn 是三个兄弟节点 → 在 Box 里会**叠在一起**
    //    （日期条与第一组段标压在同一个位置）。Column + weight 才是正确的纵向排布。
    Column(modifier = Modifier.fillMaxSize()) {
        DateRail(
            days = railDays,
            counts = dayCounts,
            selected = selectedDay,
            onSelect = onSelectDay,
        )

        Spacer(Modifier.height(Space.sm))

        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(Space.sm),
        ) {
            groups.forEach { group ->
                item(key = "day-${group.date}") {
                    SectionLabel(
                        text = "${group.date.monthValue} 月 ${group.date.dayOfMonth} 日 · ${
                            weekdayName(group.date)
                        }",
                        trailing = "${group.items.size} 条",
                        modifier = Modifier.padding(top = Space.sm, bottom = Space.xs),
                    )
                }
                items(group.items, key = { it.id }) { item ->
                    ItemCard(
                        item = item,
                        meta = timeLabel(item.updatedAt),
                        due = dues[item.id],
                        onOpen = onOpen,
                    )
                }
            }
        }
    }
}

/**
 * 「按类型」tab —— 原型 `SCREENS.view` 的 `tab === "type"`：
 * 按 `type_def` 的类型分组，每组段头带条数 + 右侧「画布 →」入口（S06 · 尚未落地 → Snackbar 明说）。
 */
@Composable
private fun ByTypeBody(
    blocks: List<BlockSummary>,
    types: List<app.znote.model.TypeDef>,
    dues: Map<String, String>,
    onOpen: (String) -> Unit,
    onCanvas: (String) -> Unit,
) {
    val palette = LocalZNotePalette.current
    val grouped = remember(blocks, types) {
        types.map { t -> t to blocks.filter { it.typeId == t.typeId } }
            .filter { it.second.isNotEmpty() }
    }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
        grouped.forEach { (type, rows) ->
            item(key = "type-head-${type.typeId}") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = Space.sm, bottom = Space.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SectionLabel(
                        text = type.label,
                        trailing = "${rows.size} 条",
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "画布 →",
                        style = ZNoteType.BodySmall,
                        color = palette.brandCyan,
                        modifier = Modifier
                            .clip(RoundedCornerShape(Radius.control))
                            .clickable { onCanvas(type.typeId) }
                            .padding(horizontal = Space.xs, vertical = Space.xs),
                    )
                }
            }
            items(rows, key = { it.id }) { item ->
                ItemCard(
                    item = item,
                    meta = timeLabel(item.updatedAt),
                    due = dues[item.id],
                    onOpen = onOpen,
                )
            }
        }
    }
}

/**
 * 横向日期条 —— 星期 + 日号 + 有内容时的小点。
 */
@Composable
private fun DateRail(
    days: List<LocalDate>,
    counts: Map<LocalDate, Int>,
    selected: LocalDate?,
    onSelect: (LocalDate) -> Unit,
) {
    val palette = LocalZNotePalette.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Space.xs),
    ) {
        for (day in days) {
            val on = day == selected
            val hasContent = (counts[day] ?: 0) > 0
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(Radius.card))
                    .clickable { onSelect(day) }
                    .padding(vertical = Space.sm),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = weekdayName(day),
                    style = ZNoteType.Label,
                    color = if (on) palette.brandCyan else palette.textTertiary,
                )
                Text(
                    // 唯一的派生字号：日期条需要 26sp 以下的小号等宽数字，
                    // 字阶只有 5 级（Display/Title/Body/Label/Numeral），没有中间档。
                    text = day.dayOfMonth.toString(),
                    style = ZNoteType.Numeral.copy(fontSize = 17.sp, lineHeight = 20.sp),
                    color = if (on) palette.brandCyan else palette.textSecondary,
                )
                Box(
                    modifier = Modifier
                        .padding(top = 3.dp)
                        .size(3.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                on -> palette.brandCyan
                                hasContent -> palette.textTertiary
                                else -> Color.Transparent
                            },
                        ),
                )
            }
        }
    }
}

/**
 * 居中空态 —— **收编到 `theme/EmptyState`**（T-P1-22）。
 *
 * ⚠️ **必须给出下一步动作**（硬性要求 #5：不得是死路）。
 */
@Composable
private fun CenteredHint(title: String, hint: String? = null) {
    ZNoteEmptyState(
        title = title,
        description = hint,
        icon = ZNoteIcon.INBOX,
        modifier = Modifier.padding(top = Space.lg),
    )
}

/**
 * 视图切换转场的**目标状态键**（T-P1-04）。
 *
 * ⚠️ **为什么要两个字段而不是只用视图 id**：
 * 「搜索态」与「视图」是**两件正交的事** —— 视图切换 = 换维度（8dp 上移），
 * 搜索是**就地过滤**（`SPEC-ui.md` §3.4「搜索/筛选结果变化」= **淡入淡出，无位移**）。
 * 只用视图 id 的话，从「视图 A 无搜索词」切到「视图 A 有搜索词」**不会**触发任何转场
 * （视图没变）→ 搜索结果会硬切出来。合成一个键 → 两种变化都能被 `AnimatedContent` 察觉。
 *
 * ⚠️ **它是纯数据**（可 JVM 单测）—— 转场的判定规则抽在这里，不写在 Composable 里。
 */
internal data class ViewContentKey(
    /** 当前视图 id（`timeline` 或 Rust 预置视图 id）。 */
    val viewId: String,
    /** 是否处于搜索态（有搜索词）。 */
    val isSearching: Boolean,
)

/**
 * 转场的**种类** —— 纯判定（可 JVM 单测）。
 *
 * ⚠️ **为什么要抽出来**：转场的选择规则是「用户看得见的行为」——
 * 「切视图要上移」vs「搜索只淡入」搞反了就是错的交互，
 * 但 `AnimatedContent` 的 `transitionSpec` 在 **JVM 上没法断言** → 判定抽成纯函数。
 */
internal enum class ViewTransitionKind {
    /** 视图切换 —— 淡入淡出 + **8dp 上移**（`SPEC-ui.md` §3.3）。 */
    VIEW_SWITCH,

    /** 搜索态变化 —— **纯淡入淡出，无位移**（`SPEC-ui.md` §3.4「搜索/筛选结果变化」）。 */
    SEARCH_FADE,
}

/**
 * 判定一次内容变化该用哪种转场。
 *
 * @param target 变化后的状态键。
 * @return 转场种类。
 */
internal fun viewTransitionKind(target: ViewContentKey): ViewTransitionKind =
    if (target.isSearching) {
        ViewTransitionKind.SEARCH_FADE
    } else {
        ViewTransitionKind.VIEW_SWITCH
    }

/** 一天的一组条目。 */
private data class DayGroup(val date: LocalDate, val items: List<BlockSummary>)

private fun localDate(ts: Long): LocalDate =
    Instant.ofEpochMilli(ts).atZone(ZoneId.systemDefault()).toLocalDate()

/** 按**本地时区**的日期分组（与首屏「今日」口径一致 —— 不能用 UTC 切天）。 */
private fun groupByDay(blocks: List<BlockSummary>): List<DayGroup> =
    blocks
        .groupBy { localDate(it.updatedAt) }
        .entries
        .sortedByDescending { it.key }
        .map { DayGroup(it.key, it.value) }

private fun weekdayName(date: LocalDate): String =
    when (date.dayOfWeek.value) {
        1 -> "一"
        2 -> "二"
        3 -> "三"
        4 -> "四"
        5 -> "五"
        6 -> "六"
        else -> "日"
    }

private fun timeLabel(ts: Long): String {
    val t = Instant.ofEpochMilli(ts).atZone(ZoneId.systemDefault()).toLocalTime()
    return "%02d:%02d".format(t.hour, t.minute)
}

/**
 * 跑一个预置视图 —— **筛选规则在 Rust**。
 *
 * @param viewId 预置视图 ID（见 `SPEC-core-model.md` §11.2.2 的清单）
 */
private suspend fun runView(store: NoteStore, viewId: String): List<BlockSummary> {
    // ⚠️ **「最近」不是 filter** —— 它是「按更新时间倒序取 N 条」的时间窗视图
    //    （Rust 侧的清单里 `expr == null`）。
    val expr = PresetViews.exprOf(viewId) ?: return store.listRecent()
    // ⚠️ 求值走**统一入口**（`ui/Views`）—— 与刊头计数同一个入口、同一批表达式
    //    → 两处的数字按构造相等（见 `ui/Views` 的类注释）。
    return Views.summaries(store, viewId, LocalDate.now().toString())
}
