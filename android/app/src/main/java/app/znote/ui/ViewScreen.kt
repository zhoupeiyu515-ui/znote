package app.znote.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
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
import app.znote.core.ExportBridge
import app.znote.nav.PresetViews
import app.znote.data.BlockSummary
import app.znote.data.NoteStore
import app.znote.theme.GlassBackdrop
import app.znote.theme.GlassStrip
import app.znote.theme.LocalZNotePalette
import app.znote.theme.Space
import app.znote.theme.StatusDot
import app.znote.theme.ZNoteTopBar
import app.znote.theme.ZNoteType
import app.znote.theme.statusColorOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate

/**
 * S04 · 视图页 —— **预置视图 = 预置 filter**
 * （`SPEC-screens.md` S04 · `SPEC-core-model.md` §11.2.2）。
 *
 * ## 为什么筛选统一走 filter 表达式
 *
 * 预置视图**不是硬编码分支** —— 它们是**预置的 filter**。用户改一个预置视图
 * → 它变成用户自己的视图 → **底层仍是同一条表达式** → **不为视图写第二套查询逻辑**。
 *
 * ⚠️ 筛选规则全在 Rust（`core-model::filter`）→ Android 侧只负责把块喂进去求值。
 *
 * ## 四态（`SPEC-screens.md` §5 状态覆盖矩阵）
 *
 * ① 有条目 ② **该视图无条目** ③ **筛选中** ④ 无错误态（规格如此）
 */
@Composable
fun ViewScreen(
    store: NoteStore,
    viewId: String,
    onOpenBlock: (String) -> Unit,
    onBack: () -> Unit,
) {
    var items by remember { mutableStateOf<List<BlockSummary>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    val palette = LocalZNotePalette.current

    // ⚠️ **「今天」的基准随日期变化** —— 视图在跨零点后要重新求值，
    //    所以基准不进 `remember` 的 key，而是每次求值时现取。
    LaunchedEffect(viewId) {
        loading = true
        items = withContext(Dispatchers.IO) { runView(store, viewId) }
        loading = false
    }

    GlassBackdrop(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = Space.lg),
        ) {
            ZNoteTopBar(title = PresetViews.labelOf(viewId), onBack = onBack)

            Spacer(Modifier.height(Space.sm))

            when {
                loading -> Text(
                    text = "筛选中…",
                    style = ZNoteType.Body,
                    color = palette.textTertiary,
                )
                // ⚠️ **空态必须给出下一步动作**（硬性要求 #5：不得是死路）
                items.isEmpty() -> Column(modifier = Modifier.padding(top = Space.lg)) {
                    Text(
                        text = "这个视图里还没有条目",
                        style = ZNoteType.Body,
                        color = palette.textPrimary,
                    )
                    Text(
                        text = "换个视图看看，或者先记一条。",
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
                        GlassStrip(
                            title = item.body.ifBlank { "（无内容）" },
                            meta = relativeTime(item.updatedAt),
                            onClick = { onOpenBlock(item.id) },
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

/**
 * 跑一个预置视图 —— **筛选规则在 Rust**。
 *
 * @param store 数据源
 * @param viewId 预置视图 ID（见 `SPEC-core-model.md` §11.2.2 的清单）
 * @return 命中的条目摘要（按更新时间倒序）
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
