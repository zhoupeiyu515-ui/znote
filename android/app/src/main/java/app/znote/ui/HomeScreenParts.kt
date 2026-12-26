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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.znote.data.BlockSummary
import app.znote.data.MotionStore
import app.znote.data.NoteStore
import app.znote.data.PlanOrderStore
import app.znote.model.DueBuckets
import app.znote.model.PlanItem
import app.znote.nav.Motion
import app.znote.model.PlanText
import app.znote.model.Value
import app.znote.theme.BarAccent
import app.znote.theme.Dock
import app.znote.theme.GlassBackdrop
import app.znote.theme.GlassStrip
import app.znote.theme.IconSize
import app.znote.theme.ListCard
import app.znote.theme.ListRow
import app.znote.theme.ListSectionLabel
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
import app.znote.theme.ZNoteDialog
import app.znote.theme.ZNoteDialogTextAction
import app.znote.theme.ZNoteButton
import app.znote.theme.ZNoteEmptyState
import app.znote.theme.ZNoteIcon
import app.znote.theme.ZNoteIconView
import app.znote.theme.ZNoteSheet
import app.znote.theme.ZNoteSwitch
import app.znote.theme.ZNoteType
import app.znote.theme.statusColorOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * 队列页签的三段内容 —— 原型 `todayQueueTab`（`index.html:2587-2611`）。
 *
 * 分组规则：**到期** = due 非空且状态非终态（[NoteStore.listDueOpen] 已实现）；
 * **待整理** = status == inbox（[NoteStore.listInbox]）。两组都空 → 空态 + 一行指引。
 *
 * ⚠️ 分组标题的计数用**实际列表长度** —— 与展开后的条目数严格一致，
 *    避免「标题 5 条、展开 3 条」（超过 limit 时才会出现，但数字对不上就是缺陷）。
 *
 * ⚠️ **V2.76：待整理组是「执行提醒」不是整理台**（`SPEC-screens.md` S01 规则⑥）——
 *    最多显示 [TIDY_PREVIEW_LIMIT] 条 + 「还有 N 条 · 去整理」；分组头常驻「去整理 →」
 *    入口（→ S29）。此前该组直接 `items(tidyOnly)` 显示全量且无入口 → 规格偏差已收尾。
 *    点条目仍**只进详情**（整理动作只在 S29，不在本组重复承载）。
 *
 * ⚠️ **V2.124：队列空态去掉「记一条」按钮** —— 它与底栏中央「＋」是同一个动作
 *    （同屏两个一模一样的入口），且在本页签点它保存的条目会落「待整理」、
 *    根本不出现在队列里。改成与「计划」空态同口径：**一句可执行的指引**（空态不是死路）。
 */
internal fun LazyListScope.queueItems(
    due: List<BlockSummary>,
    tidy: List<BlockSummary>,
    loaded: Boolean,
    onOpen: (String) -> Unit,
    onOpenInbox: () -> Unit,
    /** 0.24.1 · C：计划里未完成的条数（> 0 且今天队列为空 → 空态写「有 N 条在计划里」）。 */
    plannedOpenCount: Int = 0,
    /** 0.24.1 · C：空态里「去看计划」的直达入口（切到「计划」页签）。 */
    onOpenPlans: (() -> Unit)? = null,
) {
    // ⚠️ 读取中不要渲染空态（否则加载完成的瞬间会闪一下「今天没有要做的事」）
    if (!loaded) return
    // V2.68：同一条既有 due 又是 inbox 时，会同时在「到期」和「待整理」两组各出现一次
    //        （实测：给收集箱条目设了截止后队列里同一条出现两次）→ 待整理组去掉已在到期组的条目
    val tidyOnly = tidy.filter { t -> due.none { it.id == t.id } }
    if (due.isEmpty() && tidyOnly.isEmpty()) {
        item(key = "queue-empty") {
            // 0.24.1 · C：空态分两种 —— 真没待办 vs 有待办但今天不到期（计划里还有未完成的）。
            //   后者不能写「今天没有要做的事」（误导），改为写清条数 + 直达「计划」的入口。
            val openPlans = onOpenPlans
            if (plannedOpenCount > 0 && openPlans != null) {
                ZNoteEmptyState(
                    title = "今天没有到期的待办",
                    description = "有 $plannedOpenCount 条在计划里，今天不到期。",
                    icon = ZNoteIcon.INBOX,
                    modifier = Modifier.padding(top = Space.xl),
                    action = {
                        ZNoteButton(
                            text = "去看计划里的 $plannedOpenCount 条",
                            onClick = openPlans,
                        )
                    },
                )
            } else if (plannedOpenCount > 0) {
                ZNoteEmptyState(
                    title = "今天没有到期的待办",
                    description = "有 $plannedOpenCount 条在计划里，今天不到期。",
                    icon = ZNoteIcon.INBOX,
                    modifier = Modifier.padding(top = Space.xl),
                )
            } else {
                ZNoteEmptyState(
                    title = "今天没有要做的事",
                    // V2.124：与「计划」空态（`HomeScreen` 的 `day-empty`）同一口径 —— 只给指引，不给按钮
                    description = "给「待整理」里的条目点「→ 待办」，它就会排到这里。",
                    icon = ZNoteIcon.INBOX,
                    modifier = Modifier.padding(top = Space.xl),
                )
            }
        }
        return
    }
    if (due.isNotEmpty()) {
        item(key = "due-label") {
            SectionLabel(
                // 达到读取上限时如实写明（此前超出部分静默消失）
                text = if (due.size >= DUE_LIMIT) "到期（仅前 $DUE_LIMIT 条）" else "到期",
                trailing = due.size.toString(),
            )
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
                    text = "去整理 ›",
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
            BlockCard(summary, onOpen, showStatus = false, accentBar = BarAccent.Soft)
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
internal const val TIDY_PREVIEW_LIMIT = 3

/** 队列「到期」分组的读取上限（与 `NoteStore.listDueOpen` 的默认 limit 同值）。 */
internal const val DUE_LIMIT = 100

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
internal fun planChips(plan: PlanItem, prioLabels: Map<String, String>): List<String> = buildList {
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
internal fun CountLink(text: String, onClick: () -> Unit) {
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
internal fun BlockCard(
    item: BlockSummary,
    onOpen: (String) -> Unit,
    showStatus: Boolean = true,
    /** 左缘 5dp 色条（黑白墨稿 `.card.bar`）—— 待整理卡默认浅灰。 */
    accentBar: BarAccent? = null,
) {
    GlassStrip(
        title = item.title.ifBlank { item.body.ifBlank { "（无内容）" } },
        meta = relativeTime(item.updatedAt),
        accentBar = accentBar,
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
    val context = LocalContext.current
    // 动效偏好（设计稿 09「动效」两个开关）—— 本机 SharedPreferences，写后 MainActivity 监听生效
    val motionStore = remember(context) { MotionStore(context) }
    var uiMotion by remember { mutableStateOf(motionStore.uiMotion) }
    var reduceMotion by remember { mutableStateOf(motionStore.reduceMotion) }
    ZNoteDialog(
        title = "外观与动效",
        onDismiss = onDismiss,
        actions = {
            ZNoteDialogTextAction(text = "关闭", onClick = onDismiss)
        },
        content = {
            // 黑白墨稿 09：主题 = 一条全宽三段（跟随系统 / 浅色 / 深色）
            val modes = listOf(ThemeMode.SYSTEM, ThemeMode.LIGHT, ThemeMode.DARK)
            Column(modifier = Modifier.fillMaxWidth()) {
                ListSectionLabel("主题")
                SegmentedControl(
                    items = modes.map { it.label },
                    selectedIndex = modes.indexOf(current),
                    onSelect = { idx ->
                        onSelect(modes[idx])
                        onDismiss()
                    },
                )
                Text(
                    text = "深色只换明度，不换材质。",
                    style = ZNoteType.Caption,
                    color = palette.textTertiary,
                    modifier = Modifier.padding(top = Space.sm),
                )
                // 设计稿 09「动效」：界面动效 / 减弱动效 两个开关（SPEC-ui §3.6）
                ListSectionLabel("动效")
                ListCard {
                    ListRow(
                        label = "界面动效",
                        trailing = {
                            ZNoteSwitch(
                                checked = uiMotion,
                                onCheckedChange = { next ->
                                    uiMotion = next
                                    motionStore.uiMotion = next
                                },
                            )
                        },
                    )
                    ListRow(
                        label = "减弱动效",
                        showDivider = true,
                        trailing = {
                            ZNoteSwitch(
                                checked = reduceMotion,
                                onCheckedChange = { next ->
                                    reduceMotion = next
                                    motionStore.reduceMotion = next
                                },
                            )
                        },
                    )
                }
                Text(
                    text = "减弱动效会去掉位移、把过渡压到一瞬；关掉界面动效则全部立即切换。",
                    style = ZNoteType.Caption,
                    color = palette.textTertiary,
                    modifier = Modifier.padding(top = Space.sm),
                )
            }
        },
    )
}

// ---------------------------------------------------------------- 辅助

/**
 * 状态字面量 → 界面显示名。
 *
 * V2.118：`inbox` 的 UI 名从「收集箱」改为「待整理」—— 底栏第 2 格 / S29 屏名 / 队列分组名都叫
 * 「待整理」，此前只有卡片上的状态点还叫「收集箱」（同一状态两个叫法，用户反馈「怪」）。
 * ⚠️ 只改 **UI 映射**：数据层 `type_def` 里 `inbox` 的 label 仍是「收集箱」（那是值自身定义，
 *    改它牵动老库迁移 / 导出 / 测试），不在这里动。
 */
internal fun statusLabel(status: String): String = when (status) {
    "inbox" -> "待整理"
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
