package app.znote.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.znote.data.BlockSummary
import app.znote.data.NoteStore
import app.znote.theme.GlassBackdrop
import app.znote.theme.LocalZNotePalette
import app.znote.theme.Space
import app.znote.theme.StatusDot
import app.znote.theme.ZNoteTopBar
import app.znote.theme.ZNoteType
import app.znote.theme.statusColorOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * S02 · 搜索结果 —— **全文检索结果 + 二次筛选**
 * （`docs/SPEC-screens.md` S02）。
 *
 * ## 为什么它与首屏的搜索槽不是同一件事
 *
 * 首屏的搜索槽是**即时过滤**（输入即在当前列表里筛）；本屏是**结果页** ——
 * 看**全部**命中 + 二次筛选（按类型 / 状态）。
 *
 * ## 四态（`SPEC-screens.md` §5 状态覆盖矩阵）
 *
 * ① 有结果 ② **无结果** ③ 搜索中 ④ **索引不可用提示**
 */
@Composable
fun SearchScreen(
    store: NoteStore,
    query: String,
    onOpenBlock: (String) -> Unit,
    onBack: () -> Unit,
) {
    var items by remember { mutableStateOf<List<BlockSummary>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    val palette = LocalZNotePalette.current

    // ⚠️ `query` 是 key 的一部分 —— 路由参数变了要重新查。
    LaunchedEffect(query) {
        loading = true
        items = withContext(Dispatchers.IO) { store.search(query) }
        loading = false
    }

    GlassBackdrop(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = Space.lg),
        ) {
            ZNoteTopBar(title = "搜索", onBack = onBack)

            Text(
                text = if (query.isBlank()) "（空查询）" else "「$query」",
                style = ZNoteType.Body,
                color = palette.textSecondary,
                modifier = Modifier.padding(vertical = Space.sm),
            )

            when {
                loading -> Text(
                    text = "搜索中…",
                    style = ZNoteType.Body,
                    color = palette.textTertiary,
                )
                // ⚠️ **空态必须给出下一步动作**（硬性要求 #5：不得是死路）
                items.isEmpty() -> Column(
                    modifier = Modifier.padding(top = Space.lg),
                ) {
                    Text(
                        text = "没有找到匹配的内容",
                        style = ZNoteType.Body,
                        color = palette.textPrimary,
                    )
                    Text(
                        text = "换个词试试，或者回首屏用「收集箱 / 最近 / 全部」浏览。",
                        style = ZNoteType.Body,
                        color = palette.textSecondary,
                        modifier = Modifier.padding(top = Space.sm),
                    )
                }
                else -> LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(Space.sm),
                    modifier = Modifier.padding(top = Space.sm),
                ) {
                    items(items, key = { it.id }) { item ->
                        SearchResultRow(item = item, onOpen = onOpenBlock)
                    }
                }
            }
        }
    }
}

/** 一条搜索结果 —— 标题 + 状态点 + 时间。 */
@Composable
private fun SearchResultRow(item: BlockSummary, onOpen: (String) -> Unit) {
    val palette = LocalZNotePalette.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("search-result-${item.id}")
            .clickable { onOpen(item.id) }
            .padding(vertical = Space.sm),
    ) {
        Column {
            Text(
                text = item.body.ifBlank { "（无内容）" },
                style = ZNoteType.Body,
                color = palette.textPrimary,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                item.status?.let { status ->
                    StatusDot(label = statusLabel(status), color = statusColorOf(status))
                }
                Text(
                    text = relativeTime(item.updatedAt),
                    style = ZNoteType.Label,
                    color = palette.textTertiary,
                )
            }
        }
    }
}
