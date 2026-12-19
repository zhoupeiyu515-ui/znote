package app.znote.ui

import android.content.Intent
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.znote.capture.CaptureActivity
import app.znote.data.BlockSummary
import app.znote.data.NoteStore
import app.znote.model.Value
import app.znote.theme.Dock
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

/**
 * S29 · 待整理（一级格 2 · 整理）—— `SPEC-screens.md` v1.3 / D38 / 原型 `SCREENS.tidy`。
 *
 * **捕获的固定落点（INV-N1）**：零决策捕获产生的块全部进这里（`status === "inbox"`）。
 *
 * ## 形态（对齐原型）
 *
 * ```
 * 刊头      Z-NOTE / INBOX 02 / 04 +「待整理」+「N 条未分类 · 最早的 X」+ 铃铛
 * 筛选      全部 N / 超过 3 天 · M
 * 多选栏    已选 N 条 · 批量归档 · 取消（有选中时出现）
 * 卡片      未分类 + 来源 / 标题 / 时间 / 动作（→ 待办 · 丢弃）/ 右上选择圈
 * ```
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
    modifier: Modifier = Modifier,
) {
    val palette = LocalZNotePalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var items by remember { mutableStateOf<List<BlockSummary>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }
    /** 筛选：全部 / 超过 3 天（原型 `STATE.tidyFilter`）。 */
    var onlyOverdue by remember { mutableStateOf(false) }
    /** 多选（原型 `STATE.tidySel`）—— 点卡片本体 = 选中；点卡片里的动作按钮 = 单条动作。 */
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var bulkSheet by remember { mutableStateOf(false) }

    // 「超过 3 天」阈值（原型 `tidyOverdueCount`：3 天前的条目）
    val overdueThreshold = 3L * 24 * 60 * 60 * 1000
    fun isOverdue(item: BlockSummary): Boolean =
        System.currentTimeMillis() - item.updatedAt >= overdueThreshold

    val overdueCount = items.count { isOverdue(it) }
    val shown = if (onlyOverdue) items.filter { isOverdue(it) } else items

    suspend fun reload() {
        items = withContext(Dispatchers.IO) { store.listInbox() }
        // 列表刷新后清掉已不存在的选中项
        selected = selected.filter { id -> items.any { it.id == id } }.toSet()
        loaded = true
    }

    // refreshToken 变化 = 捕获回来 / 从详情页返回 → 重新读（与 HomeScreen 同一机制）
    LaunchedEffect(refreshToken) { reload() }

    fun fileAsTodo(item: BlockSummary) {
        store.putValue(item.id, "status", Value.Enum("open"))
        scope.launch { reload() }
        snackbar.show("已归入待办", actionLabel = "撤销") {
            store.putValue(item.id, "status", Value.Enum("inbox"))
            scope.launch { reload() }
        }
    }

    fun discard(item: BlockSummary) {
        if (!store.deleteBlock(item.id)) return
        scope.launch { reload() }
        snackbar.show("已丢弃", actionLabel = "撤销") {
            store.restoreBlock(item.id)
            scope.launch { reload() }
        }
    }

    /** 批量归档 → 待办。撤销 = 批量写回 `inbox`。 */
    fun bulkTodo() {
        val ids = selected.toList()
        if (ids.isEmpty()) return
        ids.forEach { id -> store.putValue(id, "status", Value.Enum("open")) }
        selected = emptySet()
        bulkSheet = false
        scope.launch { reload() }
        snackbar.show("已归档为待办 ${ids.size} 条", actionLabel = "撤销") {
            ids.forEach { id -> store.putValue(id, "status", Value.Enum("inbox")) }
            scope.launch { reload() }
        }
    }

    /** 批量归档 → 丢弃（块级墓碑，进回收站）。撤销 = 逐条恢复。 */
    fun bulkDrop() {
        val ids = selected.toList()
        if (ids.isEmpty()) return
        ids.forEach { id -> store.deleteBlock(id) }
        selected = emptySet()
        bulkSheet = false
        scope.launch { reload() }
        snackbar.show("已丢弃 ${ids.size} 条", actionLabel = "撤销") {
            ids.forEach { id -> store.restoreBlock(id) }
            scope.launch { reload() }
        }
    }

    val openCapture = {
        context.startActivity(Intent(context, CaptureActivity::class.java))
    }

    GlassBackdrop(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = Space.lg)
                .padding(bottom = Dock.height + Dock.bottomMargin + Space.md),
        ) {
            Spacer(Modifier.height(Space.md))

            // ---- 刊头（原型 `.mast`：眉标 + 标题 + 「N 条未分类 · 最早的 X」+ 铃铛）----
            Masthead(
                kicker = "Z-NOTE / INBOX",
                title = "待整理",
                index = "02 / 04",
                subtitle = if (!loaded) {
                    "读取中…"
                } else {
                    val oldest = items.lastOrNull()?.let { relativeTime(it.updatedAt) }
                    "${items.size} 条未分类" + if (oldest != null) " · 最早的 $oldest" else ""
                },
                trailing = {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(palette.fillWeak3)
                            .clickable { snackbar.show("提醒中心尚未落地（T-P0-01）") }
                            .padding(Space.sm),
                    ) {
                        ZNoteIconView(
                            icon = ZNoteIcon.BELL,
                            size = IconSize.small,
                            tint = palette.textSecondary,
                        )
                    }
                },
            )

            if (!loaded) {
                Spacer(Modifier.height(Space.xl))
                return@Column
            }

            // ---- 筛选行：全部 N / 超过 3 天 · M（原型 `.tidyfilters`）----
            LazyRow(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                item(key = "filter-all") {
                    InboxFilterPill(
                        text = "全部 ${items.size}",
                        selected = !onlyOverdue,
                        onClick = { onlyOverdue = false },
                    )
                }
                item(key = "filter-over") {
                    InboxFilterPill(
                        text = "超过 3 天 · $overdueCount",
                        selected = onlyOverdue,
                        onClick = { onlyOverdue = true },
                    )
                }
            }
            Spacer(Modifier.height(10.dp))

            // ---- 多选栏（原型 `bulkbar`）：已选 N 条 · 批量归档 · 取消 ----
            if (selected.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "已选 ${selected.size} 条",
                        style = ZNoteType.BodySmall,
                        color = palette.textPrimary,
                    )
                    Spacer(Modifier.weight(1f))
                    ZNoteButton(text = "批量归档", onClick = { bulkSheet = true })
                    Text(
                        text = "取消",
                        style = ZNoteType.BodySmall,
                        color = palette.brandCyan,
                        modifier = Modifier
                            .clip(RoundedCornerShape(Radius.control))
                            .clickable { selected = emptySet() }
                            .padding(horizontal = Space.sm, vertical = Space.xs),
                    )
                }
            }

            if (items.isEmpty() || shown.isEmpty()) {
                ZNoteEmptyState(
                    title = if (onlyOverdue) "没有超过 3 天的条目" else "没有待整理的条目",
                    description = if (onlyOverdue) "切回「全部」看看。" else "捕获到的东西会先落在这里",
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
                contentPadding = PaddingValues(bottom = Space.lg),
                verticalArrangement = Arrangement.spacedBy(Space.sm),
            ) {
                items(shown, key = { it.id }) { item ->
                    InboxCard(
                        item = item,
                        selected = item.id in selected,
                        onToggle = {
                            selected = if (item.id in selected) selected - item.id else selected + item.id
                        },
                        onTodo = { fileAsTodo(item) },
                        onDrop = { discard(item) },
                    )
                }
            }
        }
    }

    // ---- 批量归档半屏（原型 `openBulkSheet`）----
    if (bulkSheet && selected.isNotEmpty()) {
        ZNoteSheet(
            onDismiss = { bulkSheet = false },
            title = "归档 ${selected.size} 条",
            description = "一次写入 ${selected.size} 条 · 可撤销",
        ) {
            Column(Modifier.padding(horizontal = Space.xl)) {
                GlassStrip(
                    title = "→ 待办",
                    meta = "转成待办，进「今日」队列",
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
) {
    val p = LocalZNotePalette.current
    val shape = RoundedCornerShape(percent = 50)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(if (selected) p.brandCyanWash3 else Color.Transparent)
            .border(1.dp, if (selected) Color.Transparent else p.glassHair, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 5.dp),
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
    selected: Boolean,
    onToggle: () -> Unit,
    onTodo: () -> Unit,
    onDrop: () -> Unit,
) {
    val p = LocalZNotePalette.current
    GlassSurface(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggle)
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
                SelectionRing(selected = selected)
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = item.title.ifBlank { item.body.ifBlank { "（空内容）" } },
                style = ZNoteType.Body.copy(fontSize = 14.sp, lineHeight = 20.sp),
                color = p.textPrimary,
            )
            Spacer(Modifier.height(9.dp))
            Text(
                text = relativeTime(item.updatedAt),
                style = ZNoteType.Caption.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, fontSize = 11.sp),
                color = p.textTertiary,
            )
            Spacer(Modifier.height(9.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                InboxActionButton(text = "→ 待办", primary = true, onClick = onTodo)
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

/** 待整理动作按钮 —— 原型 `.tidystrip .acts button`（12.5sp / 500 / 圆角 8 / 内距 5×12）。 */
@Composable
private fun InboxActionButton(
    text: String,
    primary: Boolean,
    danger: Boolean = false,
    onClick: () -> Unit,
) {
    val p = LocalZNotePalette.current
    val shape = RoundedCornerShape(8.dp)
    val ink = when {
        primary -> p.brandOnCyan
        danger -> p.brandDanger
        else -> p.textSecondary
    }
    Box(
        modifier = Modifier
            .clip(shape)
            .background(if (primary) p.brandCyan else Color.Transparent)
            .border(1.dp, if (primary) Color.Transparent else p.glassHair, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = Space.md, vertical = 5.dp),
    ) {
        Text(
            text = text,
            style = ZNoteType.BodySmall.copy(
                fontSize = 12.5.sp,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
            ),
            color = ink,
        )
    }
}
