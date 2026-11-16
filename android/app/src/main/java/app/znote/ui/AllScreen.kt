package app.znote.ui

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
import app.znote.core.ExportBridge
import app.znote.data.BlockSummary
import app.znote.data.NoteStore
import app.znote.nav.PresetViews
import app.znote.theme.Dock
import app.znote.theme.GlassBackdrop
import app.znote.theme.GlassStrip
import app.znote.theme.LocalZNotePalette
import app.znote.theme.Masthead
import app.znote.theme.Radius
import app.znote.theme.SectionLabel
import app.znote.theme.Space
import app.znote.theme.StatusDot
import app.znote.theme.ZNoteChip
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
) {
    var blocks by remember { mutableStateOf<List<BlockSummary>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }
    var selectedDay by remember { mutableStateOf<LocalDate?>(null) }
    val palette = LocalZNotePalette.current

    val isTimeline = viewId == TIMELINE_VIEW

    // 视图清单 = 时间线（UI 层）+ Rust 的 8 个预置视图
    val views = remember {
        listOf(PresetViews.View(id = TIMELINE_VIEW, label = "时间线", expr = null)) + PresetViews.all()
    }

    // ⚠️ `refreshToken` 进 key：捕获页保存 / 回收站恢复后返回，列表要刷新
    LaunchedEffect(viewId, refreshToken) {
        loaded = false
        blocks = withContext(Dispatchers.IO) {
            if (isTimeline) store.listRecent(200) else runView(store, viewId)
        }
        loaded = true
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
                subtitle = when {
                    !loaded -> "读取中…"
                    isTimeline -> if (selectedDay == null) {
                        "按捕获时间倒序 · ${blocks.size} 条"
                    } else {
                        "${selectedDay!!.monthValue} 月 ${selectedDay!!.dayOfMonth} 日 · ${
                            groups.sumOf { it.items.size }
                        } 条"
                    }
                    else -> "「${PresetViews.labelOf(viewId)}」· ${blocks.size} 条"
                },
                index = "03 / 04",
            )

            Spacer(Modifier.height(Space.md))

            // ---- 视图切换栏（横向滚动）----
            LazyRow(horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                items(views, key = { it.id }) { view ->
                    ZNoteChip(
                        text = view.label,
                        selected = view.id == viewId,
                        onClick = { if (view.id != viewId) onSelectView(view.id) },
                    )
                }
            }

            Spacer(Modifier.height(Space.md))

            when {
                !loaded -> Unit
                blocks.isEmpty() -> CenteredHint(
                    title = "这个视图里还没有条目",
                    hint = "换个视图看看，或者先记一条。",
                )
                isTimeline && groups.isEmpty() -> CenteredHint(
                    title = "这一天没有记录",
                    hint = "点日期条上的同一天可取消筛选",
                )
                isTimeline -> TimelineBody(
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

/** 居中空态 —— **必须给出下一步动作**（硬性要求 #5：不得是死路）。 */
@Composable
private fun CenteredHint(title: String, hint: String) {
    val palette = LocalZNotePalette.current
    Column(modifier = Modifier.padding(top = Space.lg)) {
        Text(text = title, style = ZNoteType.Body, color = palette.textPrimary)
        Text(
            text = hint,
            style = ZNoteType.Body,
            color = palette.textSecondary,
            modifier = Modifier.padding(top = Space.sm),
        )
    }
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
    val types = store.allTypesForExport()
    val today = LocalDate.now().toString()
    return store.filterCandidates()
        .filter { candidate ->
            runCatching {
                ExportBridge.matches(
                    src = expr,
                    typeId = candidate.typeId,
                    properties = candidate.properties,
                    today = today,
                    visibleTypes = types,
                )
            }.getOrDefault(false)
        }
        .map { it.summary }
}
