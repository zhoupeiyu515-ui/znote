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
import app.znote.theme.Dock
import app.znote.theme.GlassBackdrop
import app.znote.theme.GlassStrip
import app.znote.theme.LocalZNotePalette
import app.znote.theme.Masthead
import app.znote.theme.Radius
import app.znote.theme.SectionLabel
import app.znote.theme.Space
import app.znote.theme.StatusDot
import app.znote.theme.ZNoteType
import app.znote.theme.statusColorOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * 时间线 —— 底栏一级页。
 *
 * **结构照 `prototype/architecture.html` ② 时间线**：
 * 横向日期条（有内容的日子打点）→ 按天分组 → 列表。
 * **点某一天 = 只看那天**，再点一次取消筛选。
 *
 * 数据源与首屏同一条查询（`listRecent`）—— 不新增表、不新增规则。
 */
@Composable
fun TimelineScreen(
    store: NoteStore,
    refreshToken: Int,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var blocks by remember { mutableStateOf<List<BlockSummary>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }
    var selectedDay by remember { mutableStateOf<LocalDate?>(null) }
    val palette = LocalZNotePalette.current

    LaunchedEffect(refreshToken) {
        blocks = withContext(Dispatchers.IO) { store.listRecent(200) }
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
                title = "时间线",
                subtitle = if (selectedDay == null) {
                    "全部内容按捕获时间倒序 · ${blocks.size} 条"
                } else {
                    "${selectedDay!!.monthValue} 月 ${selectedDay!!.dayOfMonth} 日 · ${groups.sumOf { it.items.size }} 条"
                },
                index = "02 / 03",
            )

            Spacer(Modifier.height(Space.md))

            DateRail(
                days = railDays,
                counts = dayCounts,
                selected = selectedDay,
                onSelect = { day -> selectedDay = if (selectedDay == day) null else day },
            )

            Spacer(Modifier.height(Space.sm))

            when {
                !loaded -> Unit
                blocks.isEmpty() -> CenteredHint("还没有内容", "记下的东西会按天出现在这里")
                groups.isEmpty() -> CenteredHint("这一天没有记录", "点日期条上的同一天可取消筛选")
                else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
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
                                    val status = item.status
                                    if (status != null) {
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

/** 横向日期条 —— 星期 + 日号 + 有内容时的小点。 */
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

/** 居中提示（空列表 / 筛选无结果）。 */
@Composable
private fun CenteredHint(title: String, hint: String) {
    val palette = LocalZNotePalette.current
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(Space.xxl))
        Text(text = title, style = ZNoteType.Title, color = palette.textPrimary)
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
