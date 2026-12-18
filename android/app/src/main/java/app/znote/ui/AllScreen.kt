package app.znote.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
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
import app.znote.nav.Motion
import app.znote.nav.PresetViews
import app.znote.theme.Dock
import app.znote.theme.GlassBackdrop
import app.znote.theme.GlassStrip
import app.znote.theme.LocalZNotePalette
import app.znote.theme.Masthead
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
) {
    var blocks by remember { mutableStateOf<List<BlockSummary>>(emptyList()) }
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
    var searchLoaded by remember { mutableStateOf(true) }
    var filter by remember { mutableStateOf(SearchMode.Filter()) }
    val palette = LocalZNotePalette.current

    val isTimeline = currentViewId == TIMELINE_VIEW
    // ⚠️ **搜索模式 = 有搜索词**（与原型 `qFilterChips(q)` 的「只在有搜索词时出现」一致）。
    val searching = query.isNotBlank()

    // 视图清单 = 时间线（UI 层）+ Rust 的 8 个预置视图
    val views = remember {
        listOf(PresetViews.View(id = TIMELINE_VIEW, label = "时间线", expr = null)) + PresetViews.all()
    }

    // ⚠️ `refreshToken` 进 key：捕获页保存 / 回收站恢复后返回，列表要刷新
    // ⚠️ **key 用 `currentViewId`（屏内状态）而非路由参数 `viewId`** —— 切视图改的是屏内状态。
    LaunchedEffect(currentViewId, refreshToken) {
        loaded = false
        blocks = withContext(Dispatchers.IO) {
            if (isTimeline) store.listRecent(200) else runView(store, currentViewId)
        }
        loaded = true
    }

    // ⚠️ **搜索就地过滤，不换屏**（`SPEC-screens.md:201`）—— 只重查库，不导航。
    //    检索走 `NoteStore.search`（FTS5 trigram / LIKE 降级，**离线可用**）。
    LaunchedEffect(query) {
        val q = query.trim()
        if (q.isEmpty()) {
            hits = emptyList()
            searchLoaded = true
            return@LaunchedEffect
        }
        searchLoaded = false
        hits = withContext(Dispatchers.IO) { store.search(q) }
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
                .padding(horizontal = Space.lg)
                // 底栏是浮层 —— 内容必须让出它的高度，否则最后几条被压住
                .padding(bottom = Dock.height + Dock.bottomMargin + Space.md),
        ) {
            Spacer(Modifier.height(Space.md))

            Masthead(
                title = "全部",
                // ⚠️ **搜索态下副标题必须跟着搜索走** —— 否则同屏出现两个数字
                //    （刊头说「N 条」· 搜索槽说「M 条」）→ 与本轮修的刊头口径同类问题。
                subtitle = when {
                    searching -> if (!searchLoaded) {
                        "搜索中…"
                    } else {
                        "「$query」· ${shown.size} 条"
                    }
                    !loaded -> "读取中…"
                    isTimeline -> if (selectedDay == null) {
                        "按捕获时间倒序 · ${blocks.size} 条"
                    } else {
                        "${selectedDay!!.monthValue} 月 ${selectedDay!!.dayOfMonth} 日 · ${
                            groups.sumOf { it.items.size }
                        } 条"
                    }
                    else -> "「${PresetViews.labelOf(currentViewId)}」· ${blocks.size} 条"
                },
                index = "03 / 04",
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

            // ---- 视图切换栏（横向滚动）----
            // ⚠️ **切视图 = 改屏内状态 + 播内容转场**（T-P1-04 · `SPEC-ui.md` §3.3）。
            //    同时**同步回路由**（`onSelectView`）→ 深链/分享链接仍带着当前视图。
            LazyRow(horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                items(views, key = { it.id }) { view ->
                    ZNoteChip(
                        text = view.label,
                        selected = view.id == currentViewId,
                        onClick = {
                            if (view.id != currentViewId) {
                                currentViewId = view.id
                                // ⚠️ **切视图要重置日期筛选** —— 新视图的条目集不同，
                                //    留着旧视图选中的日期会让用户以为新视图是空的。
                                selectedDay = null
                                onSelectView(view.id)
                            }
                        },
                    )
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
                when {
                    // ⚠️ **搜索态优先** —— 有搜索词时，本屏显示的是搜索结果，不是视图列表。
                    key.isSearching -> when {
                        !searchLoaded -> Unit
                        searchEmpty != null -> ZNoteEmptyState(
                            title = searchEmpty.title,
                            description = searchEmpty.hint,
                            icon = ZNoteIcon.SEARCH,
                            modifier = Modifier.padding(top = Space.lg),
                        )
                        else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                            items(shown, key = { it.id }) { item ->
                                GlassStrip(
                                    title = item.body.ifBlank { "（无内容）" },
                                    meta = relativeTime(item.updatedAt),
                                    onClick = { onOpen(item.id) },
                                    trailing = {
                                        item.status?.let { status ->
                                            StatusDot(
                                                label = statusLabel(status),
                                                color = statusColorOf(status),
                                            )
                                        }
                                    },
                                )
                            }
                        }
                    }
                    !loaded -> Unit
                    blocks.isEmpty() -> CenteredHint(
                        title = "这个视图里还没有条目",
                        hint = "换个视图看看，或者先记一条。",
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
                        onOpen = onOpen,
                    )
                    else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                        items(blocks, key = { it.id }) { item ->
                            GlassStrip(
                                title = item.body.ifBlank { "（无内容）" },
                                meta = relativeTime(item.updatedAt),
                                onClick = { onOpen(item.id) },
                                trailing = {
                                    item.status?.let { status ->
                                        StatusDot(
                                            label = statusLabel(status),
                                            color = statusColorOf(status),
                                        )
                                    }
                                },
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
                text = "按时间",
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

/** 时间线排布 —— 日期条 + 按天分组。 */
@Composable
private fun TimelineBody(
    railDays: List<LocalDate>,
    dayCounts: Map<LocalDate, Int>,
    selectedDay: LocalDate?,
    onSelectDay: (LocalDate) -> Unit,
    groups: List<DayGroup>,
    onOpen: (String) -> Unit,
) {
    DateRail(
        days = railDays,
        counts = dayCounts,
        selected = selectedDay,
        onSelect = onSelectDay,
    )

    Spacer(Modifier.height(Space.sm))

    LazyColumn(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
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
                GlassStrip(
                    title = item.body.ifBlank { "（无内容）" },
                    meta = timeLabel(item.updatedAt),
                    onClick = { onOpen(item.id) },
                    trailing = {
                        item.status?.let { status ->
                            StatusDot(
                                label = statusLabel(status),
                                color = statusColorOf(status),
                            )
                        }
                    },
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
private fun CenteredHint(title: String, hint: String) {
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
