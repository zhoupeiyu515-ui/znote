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
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.znote.data.BlockSummary
import app.znote.data.NoteStore
import app.znote.model.PlanText
import app.znote.nav.Motion
import app.znote.nav.PresetViews
import app.znote.theme.BarAccent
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
import app.znote.theme.ZNoteIconView
import app.znote.theme.ZNoteType
import app.znote.theme.statusColorOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import app.znote.data.listRecent

/**
 * 搜索模式的**二次筛选 chip 行** —— 类型 / 状态 / 时间三个维度。
 *
 * ⚠️ **维度清单从 `type_def` 来**（D31「类型即数据」）——
 *    类型 chip 用各类型的 `label`，状态 chip 用 `status` 属性的 `ValueOption.label`
 *    → **不硬编码类型 id 与状态字面量**。
 *
 * ⚠️ **每个 chip 可独立开关**（再点一次取消）→ 各维度可叠加。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SearchFilterChips(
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

    // ⚠️ **V2.123：`LazyRow` → `FlowRow`** —— 横滑时末尾的类型 chip 被屏幕右缘裁掉
    //    且没有任何「还能往右滑」的提示（2026-12-24 走查：高级用户小问题 12 ·
    //    搜索态末类型只剩半个字）。「筛选」页签的预置视图 chips 在 V2.76 已改成 FlowRow
    //    （`AllScreen`），搜索态这行当时漏了 → 现在同一种排布：**一屏可见，自动换行**。
    //    规格 `SPEC-screens.md:206` 只要求「结果页顶部提供 chip 行（类型 / 状态 / 时间）」，
    //    没有要求横滑。选中态与点击逻辑不变。
    //    顺序照旧：时间（最新在前）→ 状态 → 类型。
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Space.xs),
        verticalArrangement = Arrangement.spacedBy(Space.xs),
    ) {
        ZNoteChip(
            // V2.70：原名「按时间」看不出是排序还是筛选（实测用户困惑）→ 改成能读懂的状态名
            text = "最新在前",
            selected = filter.newestFirst,
            onClick = onToggleNewest,
        )
        for ((value, label) in statusOptions) {
            ZNoteChip(
                text = label,
                selected = filter.status == value,
                onClick = { onToggleStatus(value) },
            )
        }
        for (def in types) {
            ZNoteChip(
                text = def.label,
                selected = filter.typeId == def.typeId,
                onClick = { onToggleType(def.typeId) },
            )
        }
    }
}

/**
 * 「筛选」页签里点一个预置视图 chip 之后的**落点视图 id**（V2.124 · 纯函数）。
 *
 * ⚠️ **再点当前选中的那个 chip → 取消选中**（回到 [ALL_ENTRIES_VIEW] · 显示全部条目）——
 *    此前 `selectView(id)` 里 `if (id == currentViewId) return` → 点了没反应，用户回不到全量。
 *    点别的 chip 才是「切到它」。
 *
 * 纯函数（JVM 单测）：`filterChipTarget("today", "today") == ALL_ENTRIES_VIEW`；
 * `filterChipTarget("today", "week") == "week"`。
 */
internal fun filterChipTarget(currentViewId: String, clicked: String): String =
    if (currentViewId == clicked) ALL_ENTRIES_VIEW else clicked

/**
 * 「按类型」tab 的分组（V2.124 · 纯函数）—— **保留 0 条的类型**。
 *
 * ⚠️ 此前这里是 `types.map { … }.filter { it.second.isNotEmpty() }` → **自建类型永远看不见**
 *    （用户建了类型、加了属性，却哪儿都找不到它的条目 —— 因为根本没有地方能给它记条目）。
 *    现在每组都在；0 条时组里给一行空态 + 「＋ 记一条」入口。
 */
internal fun byTypeGroups(
    types: List<app.znote.model.TypeDef>,
    blocks: List<BlockSummary>,
): List<Pair<app.znote.model.TypeDef, List<BlockSummary>>> =
    types.map { t -> t to blocks.filter { it.typeId == t.typeId } }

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
internal fun ItemCard(
    item: BlockSummary,
    meta: String,
    due: String?,
    onOpen: (String) -> Unit,
    /** 搜索态：命中词高亮（设计稿 07 `<mark>`）—— 其它视图不传。 */
    highlight: String? = null,
    /**
     * 是否画状态点（V2.118）—— 列表里**全是同一个状态**时用 [statusesWorthShowing] 判 false：
     * 每张卡都印同一个「● 待整理」是零信息。
     */
    showStatus: Boolean = true,
) {
    val dueLabel = PlanText.dueBadge(due)
    GlassStrip(
        // ⚠️ V2.124：body 为空时**回落到标题**再落到「（无内容）」——
        //    「按类型 → ＋ 记一条」新建的空条目（body 空）用户在详情页只填了标题时，
        //    列表里显示成「（无内容）」等于告诉他白填了。加 loading 不进捕获路径：
        //    body 非空时显示规则**一个字没变**（仍是 body 优先，与既有卡片外观一致）。
        title = item.body.ifBlank { item.title }.ifBlank { "（无内容）" },
        titleHighlight = highlight,
        meta = meta,
        // V2.118：左缘 5dp 浅灰条（`BarAccent.Soft`）—— **与待整理卡同款**
        //    （此前只有待整理卡画条 → 两屏的同一张卡长相不一致；用户反馈「全部屏怪」之一）
        accentBar = BarAccent.Soft,
        onClick = { onOpen(item.id) },
        trailing = {
            // ⚠️ 徽标在**状态点之前**（与「今日」页签的胶囊行同侧：先客观信息、后状态）
            if (dueLabel != null) {
                PropChip(text = dueLabel)
                Spacer(Modifier.width(Space.sm))
            }
            if (showStatus) {
                item.status?.let { status ->
                    StatusDot(label = statusLabel(status), color = statusColorOf(status))
                }
            }
        },
    )
}

/**
 * 一组条目**是否值得画状态点**（V2.118）—— 全组同状态（含全是 `null`）= 零信息 → 不画。
 *
 * 纯函数（JVM 单测）：`["inbox","inbox"]` → false；`["inbox","done"]` → true。
 */
internal fun statusesWorthShowing(statuses: List<String?>): Boolean = statuses.distinct().size > 1

/**
 * 时间线头部「按某一天筛选」时的**副标题**（V2.123）。
 *
 * ⚠️ **跨年必须带年份** —— 原来一律写「M 月 D 日 · N 条」：跳到 2025-10-15 与今天
 *    2026-10-15 的头部文案**逐字相同**，用户看不出自己在看一年前的东西
 *    （2026-12-24 走查 · 小满 P2）。本年保持简短（不带年）。
 *
 * 纯函数（JVM 单测）：`daySubtitle(2025-10-15, 3)` → 「2025 年 10 月 15 日 · 3 条」。
 */
internal fun daySubtitle(
    date: LocalDate,
    count: Int,
    today: LocalDate = LocalDate.now(),
): String {
    val monthDay = "${date.monthValue} 月 ${date.dayOfMonth} 日"
    val head = if (date.year == today.year) monthDay else "${date.year} 年 $monthDay"
    return "$head · $count 条"
}

/**
 * 时间线按天分组的**段标日期文案**（V2.118）——
 * 「今天 / 昨天」用相对词，与上方 7 天日期条**不再重复印**「12 月 24 日 · 四」。
 */
internal fun dayHeading(date: LocalDate, today: LocalDate = LocalDate.now()): String = when (date) {
    today -> "今天"
    today.minusDays(1) -> "昨天"
    else -> "${date.monthValue} 月 ${date.dayOfMonth} 日 · ${weekdayName(date)}"
}

/**
 * 时间线排布 —— 日期条（锚点前后 3 天）+ 右端「M 月 ▾」入口 + 按天分组。
 *
 * V2.118（用户意见）：日期条只摆「当前那天左右几天」（整月太长）；切任意年月日走
 * 日期条右端的「M 月 ▾」→ 三层日期选择器（[TimelineDatePickerDialog]）。
 * 入口与日期条同行（不再另占一层标题行 → 头部少一层）。
 *
 * ⚠️ 空态（选中的那天无条目）**留在本组件里** —— 此前它在 `groups.isEmpty()` 分支走
 *    `CenteredHint`，日期条整条不见了（提示却写着「点日期条」）→ 没法换日期 / 取消筛选。
 */
@Composable
internal fun TimelineBody(
    railDays: List<LocalDate>,
    dayCounts: Map<LocalDate, Int>,
    selectedDay: LocalDate?,
    onSelectDay: (LocalDate) -> Unit,
    /** 打开年月日选择器（V2.118）。 */
    onPickDate: () -> Unit,
    groups: List<DayGroup>,
    dues: Map<String, String>,
    onOpen: (String) -> Unit,
) {
    // 日期窗口的锚点 = 选中的那天；没选 = 今天
    val anchor = selectedDay ?: LocalDate.now()
    // 整屏同状态（含全 null）→ 状态点零信息，不画（V2.118）
    val showStatus = remember(groups) {
        statusesWorthShowing(groups.flatMap { it.items }.map { it.status })
    }
    // ⚠️ **必须包一层 Column** —— `TimelineBody` 是 `AnimatedContent`（= Box）的直接内容：
    //    多个兄弟节点在 Box 里会**叠在一起**。Column + weight 才是正确的纵向排布。
    Column(modifier = Modifier.fillMaxSize()) {
        // ---- 日期条（锚点前后 3 天）+ 右端「M 月 ▾」入口（同一行 → 头部少一层）----
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DateRail(
                days = railDays,
                counts = dayCounts,
                selected = selectedDay,
                onSelect = onSelectDay,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(Space.xs))
            MonthEntry(month = anchor.monthValue, onClick = onPickDate)
        }

        Spacer(Modifier.height(Space.sm))

        if (groups.isEmpty()) {
            ZNoteEmptyState(
                title = "这一天没有记录",
                description = "点日期条上的同一天可取消筛选",
                icon = ZNoteIcon.INBOX,
                modifier = Modifier
                    .weight(1f)
                    .padding(top = Space.lg),
            )
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(Space.sm),
            ) {
                groups.forEach { group ->
                    // V2.118：按天筛选时上方标题已写明日期 → 段标不再重复印一遍；
                    //        未筛选时「今天 / 昨天」用相对词，不再和日期条重复印月日 + 周几。
                    if (selectedDay == null) {
                        item(key = "day-${group.date}") {
                            SectionLabel(
                                text = dayHeading(group.date),
                                trailing = "${group.items.size} 条",
                                modifier = Modifier.padding(top = Space.sm, bottom = Space.xs),
                            )
                        }
                    }
                    items(group.items, key = { it.id }) { item ->
                        ItemCard(
                            item = item,
                            meta = timeLabel(item.updatedAt),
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

/**
 * 日期条右端的**月份入口**（「12 月 ▾」）—— 点开 = 年月日选择器（V2.118）。
 * 描边胶囊 · 40dp 触控高（与待整理「批量」同款）。
 */
@Composable
private fun MonthEntry(month: Int, onClick: () -> Unit) {
    val p = LocalZNotePalette.current
    val shape = RoundedCornerShape(Radius.control)
    Row(
        modifier = Modifier
            .clip(shape)
            .border(1.dp, p.glassHair, shape)
            .clickable(onClick = onClick)
            .heightIn(min = 40.dp)
            .padding(horizontal = Space.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "$month 月",
            style = ZNoteType.BodySmall,
            color = p.textPrimary,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.width(2.dp))
        ZNoteIconView(
            icon = ZNoteIcon.CHEVRON,
            size = 12.dp,
            tint = p.textSecondary,
            modifier = Modifier.rotate(90f),
        )
    }
}

/**
 * 「按类型」tab —— 原型 `SCREENS.view` 的 `tab === "type"`：
 * 按 `type_def` 的类型分组，每组段头带条数 + 右侧「画布 →」入口（S06 · 尚未落地 → Snackbar 明说）。
 *
 * ⚠️ **V2.124：不再隐藏 0 条的类型** —— 每组都显示（0 条时组里一行空态），
 *    且每组都有一个「＋ 记一条」入口 → 给**该类型**新建一条条目并直接进详情页填内容。
 *    此前全 App 没有任何地方能给自建类型新建条目（捕获固定进默认类型、待整理只有
 *    → 待办 / 笔记 / 丢弃、类型管理也没有入口）→ 自建类型永远是空壳。
 */
@Composable
internal fun ByTypeBody(
    blocks: List<BlockSummary>,
    types: List<app.znote.model.TypeDef>,
    dues: Map<String, String>,
    onOpen: (String) -> Unit,
    onCanvas: (String) -> Unit,
    /** 「＋ 记一条」→ 给该类型新建一条条目（V2.124）。 */
    onNewEntry: (String) -> Unit,
) {
    val palette = LocalZNotePalette.current
    // V2.124：**不隐藏空类型**（纯函数 `byTypeGroups` · 可 JVM 单测）
    val grouped = remember(blocks, types) { byTypeGroups(types, blocks) }
    // V2.118：整屏同状态（含全 null）→ 状态点零信息，不画
    val showStatus = remember(blocks) { statusesWorthShowing(blocks.map { it.status }) }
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
                    // V2.124：给该类型新建一条条目（触控高 40dp —— 与 `MonthEntry` 同档）
                    Text(
                        text = "＋ 记一条",
                        style = ZNoteType.BodySmall,
                        color = palette.brandCyan,
                        modifier = Modifier
                            .clip(RoundedCornerShape(Radius.control))
                            .clickable { onNewEntry(type.typeId) }
                            .heightIn(min = 40.dp)
                            .padding(horizontal = Space.xs),
                    )
                    Text(
                        text = "画布 →",
                        style = ZNoteType.BodySmall,
                        color = palette.brandCyan,
                        modifier = Modifier
                            .clip(RoundedCornerShape(Radius.control))
                            .clickable { onCanvas(type.typeId) }
                            .heightIn(min = 40.dp)
                            .padding(horizontal = Space.xs),
                    )
                }
            }
            if (rows.isEmpty()) {
                // 空组的空态（不是死路：上面那颗「＋ 记一条」就是出口）
                item(key = "type-empty-${type.typeId}") {
                    Text(
                        text = "还没有条目 —— 点上面的「＋ 记一条」新建",
                        style = ZNoteType.BodySmall,
                        color = palette.textTertiary,
                        modifier = Modifier.padding(bottom = Space.xs),
                    )
                }
            }
            items(rows, key = { it.id }) { item ->
                ItemCard(
                    item = item,
                    meta = timeLabel(item.updatedAt),
                    due = dues[item.id],
                    onOpen = onOpen,
                    showStatus = showStatus,
                )
            }
        }
    }
}

/**
 * 横向日期条 —— 星期 + 日号 + 有内容时的小点。
 */
@Composable
internal fun DateRail(
    days: List<LocalDate>,
    counts: Map<LocalDate, Int>,
    selected: LocalDate?,
    onSelect: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalZNotePalette.current
    Row(
        modifier = modifier.fillMaxWidth(),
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
internal fun CenteredHint(title: String, hint: String? = null) {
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
internal data class DayGroup(val date: LocalDate, val items: List<BlockSummary>)

internal fun localDate(ts: Long): LocalDate =
    Instant.ofEpochMilli(ts).atZone(ZoneId.systemDefault()).toLocalDate()

/** 按**本地时区**的日期分组（与首屏「今日」口径一致 —— 不能用 UTC 切天）。 */
internal fun groupByDay(blocks: List<BlockSummary>): List<DayGroup> =
    blocks
        .groupBy { localDate(it.updatedAt) }
        .entries
        .sortedByDescending { it.key }
        .map { DayGroup(it.key, it.value) }

internal fun weekdayName(date: LocalDate): String =
    when (date.dayOfWeek.value) {
        1 -> "一"
        2 -> "二"
        3 -> "三"
        4 -> "四"
        5 -> "五"
        6 -> "六"
        else -> "日"
    }

internal fun timeLabel(ts: Long): String {
    val t = Instant.ofEpochMilli(ts).atZone(ZoneId.systemDefault()).toLocalTime()
    return "%02d:%02d".format(t.hour, t.minute)
}

/**
 * 跑一个预置视图 —— **筛选规则在 Rust**。
 *
 * @param viewId 预置视图 ID（见 `SPEC-core-model.md` §11.2.2 的清单）
 */
internal suspend fun runView(store: NoteStore, viewId: String): List<BlockSummary> {
    // ⚠️ **「最近」不是 filter** —— 它是「按更新时间倒序取 N 条」的时间窗视图
    //    （Rust 侧的清单里 `expr == null`）。
    val expr = PresetViews.exprOf(viewId) ?: return store.listRecent(RECENT_VIEW_LIMIT)
    // ⚠️ 求值走**统一入口**（`ui/Views`）—— 与刊头计数同一个入口、同一批表达式
    //    → 两处的数字按构造相等（见 `ui/Views` 的类注释）。
    return Views.summaries(store, viewId, LocalDate.now().toString())
}
