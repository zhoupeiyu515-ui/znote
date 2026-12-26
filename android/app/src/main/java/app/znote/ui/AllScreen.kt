package app.znote.ui

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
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
import app.znote.theme.DockBar
import app.znote.theme.SegmentedControl
import app.znote.theme.ZNoteIconView
import app.znote.theme.IconSize
import app.znote.theme.GlassBackdrop
import app.znote.theme.GlassStrip
import app.znote.theme.LocalZNotePalette
import app.znote.theme.Masthead
import app.znote.theme.MastheadBell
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import app.znote.data.allTypesForExport
import app.znote.data.search
import app.znote.data.listRecent
import app.znote.data.dueDatesOf
import app.znote.data.createBlankEntry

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
 * 时间线 / 按类型的读取上限（`NoteStore.listRecent` 的显式 limit）——
 * 达到时副标题写明「仅显示最近 N 条」（此前超出部分静默消失，用户以为内容丢了）。
 */
private const val RECENT_LIST_LIMIT = 200

/** 预置视图「最近」的读取上限（`listRecent` 默认 limit）—— 达到时同样在副标题写明。 */
internal const val RECENT_VIEW_LIMIT = 50

/** 预置视图「最近」的 id（`core-model::filter::PRESET_VIEWS` 里的常量，非 filter 视图）。 */
private const val RECENT_VIEW_ID = "recent"

/**
 * **「按类型」tab 的视图 ID** —— 原型 `#/view/type` 的落点。
 *
 * 与 Rust `PRESET_VIEWS` 里旧的 `by_type`（`type == "todo"` 的 filter）同 id，
 * 但 UI 层不再把它当 filter 跑：本屏把它渲染成**按 `type_def` 分组**的排布（原型 `SCREENS.view` 的 `tab === "type"`）。
 */
const val BY_TYPE_VIEW = "by_type"

/**
 * **「筛选」页签「什么都没选中」的视图 ID**（V2.124）—— 显示**全部条目**。
 *
 * ⚠️ 不是一个新的「全部」胶囊（不改进预置视图清单，`PRESET_VIEWS` 一条都没动）——
 *    它只是「筛选取消了」这个状态的 id：chip 行里**没有一个**被选中，
 *    副标题写「全部 · N 条」，列表 = 与时间线 / 按类型同一套全量读法
 *    （`listRecent(RECENT_LIST_LIMIT)`，**不是**「最近」视图的 50 条）。
 *
 * ⚠️ 用非空字符串（不是 `""`）—— 空串会被导航参数的 `defaultValue` 吞掉，
 *    切回「筛选」时会被当成未传参 → 落回时间线。
 */
const val ALL_ENTRIES_VIEW = "all_entries"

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
    /** 右上铃铛 → 提醒（黑白墨稿：一级页统一刊头）。 */
    onOpenReminder: () -> Unit = {},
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
    /** V2.118：时间线「年月日」日期选择对话框的开关。 */
    var showDatePicker by remember { mutableStateOf(false) }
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
    // ⚠️ 2026-12-22 · B4：搜索词 `rememberSaveable` —— 旋转后搜索词与结果页不丢
    var query by rememberSaveable { mutableStateOf(initialQuery.orEmpty()) }
    var hits by remember { mutableStateOf<List<BlockSummary>>(emptyList()) }
    /** 命中集的截止日 —— 与 [hits] 同一批 IO 读回（卡片到期徽标用，见 [dues]）。 */
    var hitDues by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var searchLoaded by remember { mutableStateOf(true) }
    var filter by remember { mutableStateOf(SearchMode.Filter()) }
    val palette = LocalZNotePalette.current
    val scope = rememberCoroutineScope()
    /** 屏内自己写入后要重读（V2.124：「按类型 → ＋ 记一条」新建条目）。 */
    var localRefresh by remember { mutableStateOf(0) }

    val isTimeline = currentViewId == TIMELINE_VIEW
    val isByType = currentViewId == BY_TYPE_VIEW
    /** 「筛选」页签里取消了选中 → 全部条目（V2.124）。 */
    val isAllEntries = currentViewId == ALL_ENTRIES_VIEW
    // 达到上限时副标题写「仅显示最近 N 条」（与搜索的「仅前 50 条」同一口径）
    val listTruncated = blocks.size >= RECENT_LIST_LIMIT
    val recentViewTruncated = currentViewId == RECENT_VIEW_ID && blocks.size >= RECENT_VIEW_LIMIT
    // ⚠️ **搜索模式 = 有搜索词**（与原型 `qFilterChips(q)` 的「只在有搜索词时出现」一致）。
    val searching = query.isNotBlank()

    // ---- 原型 `SCREENS.view` 的三视图 tab：时间线 / 按类型 / 筛选 ▾ ----
    // 「筛选」tab 里的预置视图 = Rust 的 PRESET_VIEWS 去掉 by_type（by_type 在本屏是「按类型」tab）
    val filterViews = remember { PresetViews.all().filter { it.id != BY_TYPE_VIEW } }
    // 上次在「筛选」tab 里选中的预置视图 —— 从「时间线」点回「筛选」时落回它。
    // ⚠️ V2.124：`null` = **取消选中**（筛选页签里什么都没选 · 显示全部条目）——
    //    取消过就别偷偷恢复旧筛选。
    var lastFilterView by remember {
        mutableStateOf(filterViews.firstOrNull { it.id == currentViewId }?.id)
    }
    LaunchedEffect(viewId) {
        when {
            filterViews.any { it.id == viewId } -> lastFilterView = viewId
            // 路由参数 =「无选中」→ 屏内也记成无选中
            viewId == ALL_ENTRIES_VIEW -> lastFilterView = null
        }
    }
    val activeTab = when {
        isTimeline -> "timeline"
        isByType -> BY_TYPE_VIEW
        else -> "filter"
    }

    /**
     * 切到某个视图（屏内状态 + 同步回路由参数）。
     *
     * ⚠️ **切视图要重置日期筛选** —— 新视图的条目集不同，
     *    留着旧视图选中的日期会让用户以为新视图是空的。
     */
    fun applyView(id: String) {
        if (id == currentViewId) return
        currentViewId = id
        selectedDay = null
        // 「筛选」页签里记下这次的选中态（`null` = 取消选中）
        when (id) {
            TIMELINE_VIEW, BY_TYPE_VIEW -> Unit // 离开筛选页签 → 保留上次的筛选记录
            ALL_ENTRIES_VIEW -> lastFilterView = null
            else -> lastFilterView = id
        }
        onSelectView(id)
    }

    /**
     * 「筛选」页签点一个预置视图 chip（V2.124）：**再点当前选中的那个 → 取消选中**
     * （判定在纯函数 [filterChipTarget] 里）。
     */
    fun onFilterChip(id: String) {
        applyView(filterChipTarget(currentViewId, id))
    }

    /** 「按类型」每组的「＋ 记一条」—— 给该类型新建一条空条目，直接进详情页填内容（V2.124）。 */
    fun newEntry(typeId: String) {
        scope.launch {
            val blockId = createBlankEntry(store, typeId)
            if (blockId == null) {
                snackbar.show("新建失败")
            } else {
                // 回到本屏时列表要带上这条新条目
                localRefresh++
                onOpen(blockId)
            }
        }
    }

    // ⚠️ `refreshToken` 进 key：捕获页保存 / 回收站恢复后返回，列表要刷新
    // ⚠️ **key 用 `currentViewId`（屏内状态）而非路由参数 `viewId`** —— 切视图改的是屏内状态。
    // 是否已经完成过一次加载 —— 只有「首次」才进空白加载态（V2.67）
    var everLoaded by remember { mutableStateOf(false) }
    LaunchedEffect(currentViewId, refreshToken, localRefresh) {
        // ⚠️ V2.67：切视图 / 刷新时**不再**把 loaded 置回 false ——
        //    之前每次切视图都先 loaded=false → AnimatedContent 的 200ms 转场里淡入的是空白，
        //    等 IO 回来内容再硬切出来，转场等于白播。现在保留旧列表直到新数据到位。
        if (!everLoaded) loaded = false
        blocks = withContext(Dispatchers.IO) {
            // ⚠️ V2.124：「筛选」取消了选中（`isAllEntries`）→ **全量读法**（200 条），
            //    不能落到 `runView` 的「最近」分支（那只取 50 条）。
            if (isTimeline || isByType || isAllEntries) {
                store.listRecent(RECENT_LIST_LIMIT)
            } else {
                runView(store, currentViewId)
            }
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

    // V2.118：日期条 = **锚点（选中的那天 / 今天）前后各 3 天**（共 7 天）—— 整月太长（用户意见）。
    //        换到任意年月日走上方「YYYY 年 M 月」入口（TimelineDatePickerDialog）。
    val railAnchor = selectedDay ?: LocalDate.now()
    val railDays = remember(railAnchor) { (-3..3).map { railAnchor.plusDays(it.toLong()) } }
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
                .padding(horizontal = Space.page)
                // 底栏是浮层 —— 内容必须让出它的高度，否则最后几条被压住
                .padding(bottom = DockBar.containerHeight + DockBar.bottomMargin + Space.md),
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
                        "${blocks.size} 条" +
                            (if (listTruncated) " · 仅显示最近 $RECENT_LIST_LIMIT 条" else "") +
                            " · 最近更新 ${
                                blocks.maxByOrNull { it.updatedAt }?.let { relativeTime(it.updatedAt) } ?: "—"
                            }"
                    } else {
                        // V2.123：跨年带年份（`daySubtitle` 纯函数 · 可 JVM 单测）
                        daySubtitle(selectedDay!!, groups.sumOf { it.items.size })
                    }
                    isByType -> "${blocks.size} 条" +
                        (if (listTruncated) " · 仅显示最近 $RECENT_LIST_LIMIT 条" else "") +
                        " · 最近更新 ${
                            blocks.maxByOrNull { it.updatedAt }?.let { relativeTime(it.updatedAt) } ?: "—"
                        }"
                    // V2.124：「筛选」取消了选中 → 不写空 id / 空书名号，直接说清是「全部」
                    isAllEntries -> "全部 · ${blocks.size} 条" +
                        (if (listTruncated) " · 仅显示最近 $RECENT_LIST_LIMIT 条" else "")
                    else -> "「${PresetViews.labelOf(currentViewId).ifBlank { "全部" }}」· ${blocks.size} 条" +
                        (if (recentViewTruncated) " · 仅显示最近 $RECENT_VIEW_LIMIT 条" else "")
                },
                trailing = {
                    // 黑白墨稿：右上一颗裸细线铃铛（提醒入口，同今日 / 待整理）
                    // V2.124：热区 48dp（`MastheadBell`）
                    MastheadBell(onClick = onOpenReminder)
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
                // 黑白墨稿 03：三视图 = 居中窄分段（原 ZNoteChip 行）
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    SegmentedControl(
                        items = listOf("时间线", "按类型", "筛选"),
                        selectedIndex = when (activeTab) {
                            "timeline" -> 0
                            BY_TYPE_VIEW -> 1
                            else -> 2
                        },
                        fillWidth = false,
                        onSelect = { idx ->
                            when (idx) {
                                0 -> applyView(TIMELINE_VIEW)
                                1 -> applyView(BY_TYPE_VIEW)
                                // V2.124：回「筛选」落回上次选中的预置视图；
                                //    取消选中过（`null`）→ 仍是「无选中」的全部条目（不偷偷恢复旧筛选）
                                else -> applyView(lastFilterView ?: ALL_ENTRIES_VIEW)
                            }
                        },
                    )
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
                                    // V2.124：再点当前选中的胶囊 → 取消选中（回全部条目）
                                    onClick = { onFilterChip(view.id) },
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
            val searchFadeIn = fadeIn(tween(Motion.durationFor(Motion.SHORT)))
            val searchFadeOut = fadeOut(tween(Motion.durationFor(Motion.SHORT)))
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
                        else -> {
                            // V2.118：整屏同状态（含全 null）→ 状态点零信息，不画
                            val showStatus = statusesWorthShowing(shown.map { it.status })
                            LazyColumn(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                                items(shown, key = { it.id }) { item ->
                                    ItemCard(
                                        item = item,
                                        meta = relativeTime(item.updatedAt),
                                        due = hitDues[item.id],
                                        onOpen = onOpen,
                                        // 设计稿 07：搜索结果卡命中词高亮（浅灰底）
                                        highlight = query,
                                        showStatus = showStatus,
                                    )
                                }
                            }
                        }
                    }
                    !loaded -> Unit
                    // ⚠️ V2.124：「按类型」要在**库为空**时也列出来（每个类型一组 + 「＋ 记一条」）——
                    //    否则「按类型」被上面这句全局空态抢先 → 0 条的类型永远看不到，
                    //    刚建完类型的人进「按类型」又是「这个视图里还没有条目」。
                    isByTypeView -> if (types.isEmpty()) {
                        CenteredHint(title = "这个视图里还没有条目")
                    } else {
                        ByTypeBody(
                            blocks = blocks,
                            types = types,
                            dues = dues,
                            onOpen = onOpen,
                            onCanvas = { _ -> snackbar.show("画布功能即将推出") },
                            // V2.124：每组「＋ 记一条」→ 给该类型新建一条条目（直接进详情页填内容）
                            onNewEntry = { typeId -> newEntry(typeId) },
                        )
                    }
                    blocks.isEmpty() -> CenteredHint(
                        title = "这个视图里还没有条目",
                        // V2.62：跟今日屏空态同一标准 —— 副句已去掉
                    )
                    isTimelineView -> TimelineBody(
                        railDays = railDays,
                        dayCounts = dayCounts,
                        selectedDay = selectedDay,
                        onSelectDay = { day -> selectedDay = if (selectedDay == day) null else day },
                        onPickDate = { showDatePicker = true },
                        groups = groups,
                        dues = dues,
                        onOpen = onOpen,
                    )
                    else -> {
                        // V2.118：整屏同状态（含全 null）→ 状态点零信息，不画
                        val showStatus = statusesWorthShowing(blocks.map { it.status })
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                            items(blocks, key = { it.id }) { item ->
                                ItemCard(
                                    item = item,
                                    meta = relativeTime(item.updatedAt),
                                    due = dues[item.id],
                                    onOpen = onOpen,
                                    showStatus = showStatus,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // ---- 日期选择（V2.118）—— AnimatedDialogHost 放在 GlassBackdrop 之外（根层 / 不被背景虚化糊到）----
    AnimatedDialogHost(state = if (showDatePicker) Unit else null) { _ ->
        TimelineDatePickerDialog(
            initial = selectedDay ?: LocalDate.now(),
            onPick = { date ->
                selectedDay = date
                showDatePicker = false
            },
            onShowAll = {
                selectedDay = null
                showDatePicker = false
            },
            onDismiss = { showDatePicker = false },
        )
    }
}
