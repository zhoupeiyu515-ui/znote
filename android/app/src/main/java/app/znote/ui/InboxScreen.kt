package app.znote.ui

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Text
import app.znote.data.BlockSummary
import app.znote.data.NoteStore
import app.znote.model.Value
import app.znote.theme.Dock
import app.znote.theme.GlassStrip
import app.znote.theme.LocalZNotePalette
import app.znote.theme.Masthead
import app.znote.theme.Radius
import app.znote.theme.SectionLabel
import app.znote.theme.Space
import app.znote.theme.ZNoteType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * S29 · 待整理（一级格 2 · 整理）—— `SPEC-screens.md` v1.3 / D38。
 *
 * **捕获的固定落点（INV-N1）**：零决策捕获（不选类型、不选标签）产生的块全部进这里。
 * 数据定义 = `status === "inbox"` 的块（`type:todo` 的默认值，见 `NoteStore.defaultTypeDef`），
 * **不是新类型、不是新表** —— 待整理是既有 status 枚举的一个取值。
 *
 * 归类动作（P2 落地两个，第三个等 note 类型就绪）：
 * - `→ 待办`  = 把 `status` 写成 `open`（属性级写入，走 LWW，可撤销）
 * - `丢弃`    = 块级墓碑（`deleteBlock`），可撤销（`restoreBlock`）
 * - `笔记`    = **未实现**：`type:todo` 没有 note 取值，需 S09/S10 类型系统就绪
 *
 * ⚠️ 撤销走 Snackbar 而不是确认框（`SPEC-screens` S29 关键规则 ③）。
 */
@Composable
fun InboxScreen(
    store: NoteStore,
    refreshToken: Int,
    snackbar: SnackbarController,
    modifier: Modifier = Modifier,
) {
    var items by remember { mutableStateOf<List<BlockSummary>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    suspend fun reload() {
        items = withContext(Dispatchers.IO) { store.listInbox() }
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

    Column(modifier = modifier.fillMaxSize()) {
        Masthead(
            title = "待整理",
            subtitle = if (loaded) "${items.size} 条未分类" else "读取中…",
            index = "02 / 04",
        )

        if (!loaded) {
            Spacer(Modifier.height(Space.xl))
            return@Column
        }

        if (items.isEmpty()) {
            EmptyInbox()
            return@Column
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = Space.lg,
                end = Space.lg,
                top = Space.md,
                // 底栏是浮层：底部内边距必须让最后一条能完整滚出来
                bottom = Dock.height + Dock.bottomMargin + Space.xxl,
            ),
            verticalArrangement = Arrangement.spacedBy(Space.sm),
        ) {
            item {
                SectionLabel(text = "待处理", trailing = "一键归类")
                Spacer(Modifier.height(Space.xs))
            }
            items(items, key = { it.id }) { item ->
                InboxRow(
                    item = item,
                    onFile = { fileAsTodo(item) },
                    onDiscard = { discard(item) },
                )
            }
        }
    }
}

/** 一条待整理项：玻璃条 + 两个归类动作。 */
@Composable
private fun InboxRow(
    item: BlockSummary,
    onFile: () -> Unit,
    onDiscard: () -> Unit,
) {
    val p = LocalZNotePalette.current
    Column(Modifier.fillMaxWidth()) {
        GlassStrip(
            title = item.body.ifBlank { "（空内容）" },
            meta = statusLabel(item.status ?: "inbox"),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = Space.xs),
            horizontalArrangement = Arrangement.spacedBy(Space.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ActionChip(text = "→ 待办", accent = true, onClick = onFile)
            ActionChip(text = "丢弃", accent = false, onClick = onDiscard)
        }
    }
}

/** 归类动作 chip —— 比 `ZNoteChip` 更小一号，用于列表内联操作。 */
@Composable
private fun ActionChip(
    text: String,
    accent: Boolean,
    onClick: () -> Unit,
) {
    val p = LocalZNotePalette.current
    val shape = RoundedCornerShape(Radius.control)
    Box(
        modifier = Modifier
            .clip(shape)
            .border(1.dp, if (accent) p.brandCyan else p.glassHair, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = Space.md, vertical = Space.xs),
    ) {
        Text(
            text = text,
            style = ZNoteType.Label,
            color = if (accent) p.brandCyan else p.textSecondary,
        )
    }
}

/**
 * 空状态 —— **不是空白页**（`SPEC-screens` §3.2 硬性要求 #5）：
 * 必须给出下一步动作。
 */
@Composable
private fun EmptyInbox() {
    val p = LocalZNotePalette.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.xl, vertical = Space.xxl),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "都整理完了",
            style = ZNoteType.Title,
            color = p.textPrimary,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(Space.sm))
        Text(
            text = "新记的东西会先落在这里。点中央的 + 记一条，再回来归类。",
            style = ZNoteType.Body,
            color = p.textSecondary,
            textAlign = TextAlign.Center,
        )
    }
}
