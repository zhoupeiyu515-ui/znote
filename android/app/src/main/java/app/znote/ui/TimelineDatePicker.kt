package app.znote.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.znote.theme.LocalZNotePalette
import app.znote.theme.Radius
import app.znote.theme.Space
import app.znote.theme.ZNoteButton
import app.znote.theme.ZNoteDialog
import app.znote.theme.ZNoteDialogTextAction
import app.znote.theme.ZNoteIcon
import app.znote.theme.ZNoteIconView
import app.znote.theme.ZNoteType
import java.time.LocalDate
import java.time.YearMonth

/**
 * 时间线「年月日」日期选择（V2.118 · 用户意见：日期条只摆「当前那天前后几天」，整月太长 →
 * 切去任意年月日走这里）。
 *
 * ## 形态
 *
 * ```
 * 选择日期
 *   ‹   2026 年 ▾   12 月 ▾   ›       ← 年 / 月 是两个可点的「下拉」入口
 *   [ 年份网格 / 月份网格 / 月历 ]
 *                              显示所有日期   关闭
 * ```
 *
 * ## 三层
 *
 * - **日**（默认，当月月历 · 周一首列 · 点击即选）
 * - **年**（点「2026 年」→ 12 年网格，当前年 ±6）
 * - **月**（点「12 月」→ 12 个月网格）
 *
 * ⚠️ 纯几何（[daysInMonth] / [mondayFirstOffset]）抽成顶层函数 → JVM 单测。
 */
internal enum class DatePickerPane { DAY, MONTH, YEAR }

/** 某年某月有多少天（纯函数）。 */
internal fun daysInMonth(year: Int, month: Int): Int = YearMonth.of(year, month).lengthOfMonth()

/**
 * 该月 1 号在「周一首列」的日历网格里占第几列（0 = 周一 … 6 = 周日）。
 *
 * `DayOfWeek.value` 是 周一=1 … 周日=7 → `(value + 6) % 7` 转成周一=0。
 */
internal fun mondayFirstOffset(year: Int, month: Int): Int =
    (LocalDate.of(year, month, 1).dayOfWeek.value + 6) % 7

/**
 * 「下周一」= 严格在 [today] 之后的下一个周一（今天就是周一时 +7 天）。
 * 纯函数 → JVM 单测（详情页 chips 与选择器快捷项共用同一份）。
 */
internal fun nextMonday(today: LocalDate): LocalDate {
    val add = (8 - today.dayOfWeek.value) % 7
    return today.plusDays(if (add == 0) 7L else add.toLong())
}

/** 顶部快捷项 / 详情页 chips 共用：今天 · 明天 · 下周一（0.24.1 起「下周」文案与值同步为「下周一」）。 */
internal fun dateQuickPicks(today: LocalDate): List<Pair<String, LocalDate>> = listOf(
    "今天" to today,
    "明天" to today.plusDays(1),
    "下周一" to nextMonday(today),
)

/**
 * @param selected 当前选中的日期；`null` = 还没有值 —— 打开时定位到今天所在月，
 *   今天只留描边标记（不与选中态混淆）。
 * @param onPick 选中了某一天（回调内关闭对话框）。
 * @param onShowAll 「显示所有日期」= 清掉按天筛选；`null` = 不渲染（时间线筛选专用，详情页复用时不传）。
 */
@Composable
internal fun TimelineDatePickerDialog(
    selected: LocalDate?,
    onPick: (LocalDate) -> Unit,
    onDismiss: () -> Unit,
    onShowAll: (() -> Unit)? = null,
) {
    val p = LocalZNotePalette.current
    val today = remember { LocalDate.now() }
    var pane by remember { mutableStateOf(DatePickerPane.DAY) }
    var viewMonth by remember { mutableStateOf(YearMonth.from(selected ?: today)) }

    ZNoteDialog(
        title = "选择日期",
        onDismiss = onDismiss,
        content = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Spacer(Modifier.height(Space.md))

                // ---- 顶部快捷项：今天 / 明天 / 下周一（与详情页 chips 同一份纯函数，0.24.1）----
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Space.sm),
                ) {
                    for ((label, date) in dateQuickPicks(today)) {
                        ZNoteButton(
                            text = label,
                            primary = false,
                            modifier = Modifier.weight(1f),
                            onClick = { onPick(date) },
                        )
                    }
                }
                Spacer(Modifier.height(Space.md))

                // ---- 年月标题（可点 = 切到年 / 月网格）+ 左右翻月（仅月历层级）----
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (pane == DatePickerPane.DAY) {
                        ChevronButton(rotation = 180f) { viewMonth = viewMonth.minusMonths(1) }
                    } else {
                        Spacer(Modifier.width(32.dp))
                    }
                    Spacer(Modifier.weight(1f))
                    PickerTitle(
                        text = "${viewMonth.year} 年",
                        active = pane == DatePickerPane.YEAR,
                        onClick = {
                            pane = if (pane == DatePickerPane.YEAR) DatePickerPane.DAY else DatePickerPane.YEAR
                        },
                    )
                    Spacer(Modifier.width(Space.xs))
                    PickerTitle(
                        text = "${viewMonth.monthValue} 月",
                        active = pane == DatePickerPane.MONTH,
                        onClick = {
                            pane = if (pane == DatePickerPane.MONTH) DatePickerPane.DAY else DatePickerPane.MONTH
                        },
                    )
                    Spacer(Modifier.weight(1f))
                    if (pane == DatePickerPane.DAY) {
                        ChevronButton(rotation = 0f) { viewMonth = viewMonth.plusMonths(1) }
                    } else {
                        Spacer(Modifier.width(32.dp))
                    }
                }
                Spacer(Modifier.height(Space.sm))

                when (pane) {
                    DatePickerPane.DAY -> DayGrid(
                        year = viewMonth.year,
                        month = viewMonth.monthValue,
                        selected = selected,
                        today = today,
                        onPick = onPick,
                    )

                    DatePickerPane.MONTH -> CellGrid(
                        cells = (1..12).map { "$it 月" },
                        selectedIndex = viewMonth.monthValue - 1,
                        columns = 4,
                        onClick = { idx ->
                            viewMonth = YearMonth.of(viewMonth.year, idx + 1)
                            pane = DatePickerPane.DAY
                        },
                    )

                    DatePickerPane.YEAR -> {
                        // 12 年一屏：当前视图年 ±6（够用；选完年回到月历再翻月）
                        val start = viewMonth.year - 6
                        CellGrid(
                            cells = (start..start + 11).map { "$it" },
                            selectedIndex = viewMonth.year - start,
                            columns = 3,
                            onClick = { idx ->
                                viewMonth = YearMonth.of(start + idx, viewMonth.monthValue)
                                pane = DatePickerPane.DAY
                            },
                        )
                    }
                }
            }
        },
        actions = {
            if (onShowAll != null) {
                ZNoteDialogTextAction(text = "显示所有日期", onClick = onShowAll)
            }
            ZNoteDialogTextAction(text = "关闭", onClick = onDismiss)
        },
    )
}

/** 「2026 年 ▾」这类可点标题 —— active 时箭头朝上表示再点会收起。 */
@Composable
private fun PickerTitle(text: String, active: Boolean, onClick: () -> Unit) {
    val p = LocalZNotePalette.current
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(Radius.control))
            .background(if (active) p.surfaceSoft else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = Space.sm, vertical = Space.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            style = ZNoteType.BodySmall,
            color = if (active) p.brandCyanInk else p.textPrimary,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.width(2.dp))
        ZNoteIconView(
            icon = ZNoteIcon.CHEVRON,
            size = 12.dp,
            tint = if (active) p.brandCyanInk else p.textSecondary,
            modifier = Modifier.rotate(if (active) -90f else 90f),
        )
    }
}

/** 左右翻月的小尖角（32dp 触控）。 */
@Composable
private fun ChevronButton(rotation: Float, onClick: () -> Unit) {
    val p = LocalZNotePalette.current
    Box(
        modifier = Modifier
            .size(32.dp)
            .clip(RoundedCornerShape(Radius.control))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        ZNoteIconView(
            icon = ZNoteIcon.CHEVRON,
            size = 16.dp,
            tint = p.textSecondary,
            modifier = Modifier.rotate(rotation),
        )
    }
}

/** 等宽网格（年 / 月共用）。 */
@Composable
private fun CellGrid(
    cells: List<String>,
    selectedIndex: Int,
    columns: Int,
    onClick: (Int) -> Unit,
) {
    val p = LocalZNotePalette.current
    Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
        cells.chunked(columns).forEachIndexed { rowIdx, row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Space.xs),
            ) {
                row.forEachIndexed { colIdx, label ->
                    val index = rowIdx * columns + colIdx
                    val selected = index == selectedIndex
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(38.dp)
                            .clip(RoundedCornerShape(Radius.control))
                            .background(if (selected) p.surfaceSoft else Color.Transparent)
                            .clickable { onClick(index) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            style = ZNoteType.BodySmall,
                            color = if (selected) p.brandCyanInk else p.textPrimary,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        )
                    }
                }
                // 末行不满列 → 占位撑住，格子不被拉宽
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/**
 * 当月月历 —— 星期表头 + 日格。
 *
 * 格宽随对话框内容宽（280 − 2×24 = 232dp → 7 列每列 ~30dp）；选中 = 浅灰底 + 墨青字，
 * 「今天」用墨青描边圈出来。
 */
@Composable
private fun DayGrid(
    year: Int,
    month: Int,
    selected: LocalDate?,
    today: LocalDate,
    onPick: (LocalDate) -> Unit,
) {
    val p = LocalZNotePalette.current
    val lead = mondayFirstOffset(year, month)
    val count = daysInMonth(year, month)
    val rows = (lead + count + 6) / 7

    Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
        Row(modifier = Modifier.fillMaxWidth()) {
            for (w in listOf("一", "二", "三", "四", "五", "六", "日")) {
                Text(
                    text = w,
                    style = ZNoteType.Label,
                    color = p.textTertiary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        for (r in 0 until rows) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Space.xs),
            ) {
                for (c in 0..6) {
                    val day = r * 7 + c - lead + 1
                    if (day < 1 || day > count) {
                        Spacer(Modifier.weight(1f).height(34.dp))
                        continue
                    }
                    val date = LocalDate.of(year, month, day)
                    val isSelected = date == selected
                    val isToday = date == today
                    val shape = CircleShape
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(34.dp)
                            .clip(shape)
                            .background(if (isSelected) p.surfaceSoft else Color.Transparent)
                            .then(
                                if (isToday && !isSelected) {
                                    Modifier.border(1.dp, p.brandCyan, shape)
                                } else {
                                    Modifier
                                },
                            )
                            .clickable { onPick(date) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = day.toString(),
                            style = ZNoteType.BodySmall,
                            color = when {
                                isSelected -> p.brandCyanInk
                                isToday -> p.brandCyanInk
                                else -> p.textPrimary
                            },
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                        )
                    }
                }
            }
        }
    }
}
