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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.znote.data.DEFAULT_TRASH_VISIBLE_DAYS
import app.znote.data.NoteStore
import app.znote.data.TrashEntry
import app.znote.data.TrashKind
import app.znote.data.TrashListing
import app.znote.theme.GlassBackdrop
import app.znote.theme.GlassStrip
import app.znote.theme.GlassSurface
import app.znote.theme.LocalZNotePalette
import app.znote.theme.Space
import app.znote.theme.ZNoteEmptyState
import app.znote.theme.ZNoteIcon
import app.znote.theme.ZNoteTopBar
import app.znote.theme.ZNoteType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import app.znote.data.restoreBlock
import app.znote.data.restoreProperty
import app.znote.data.trash

/**
 * S12 · 回收站 —— **墓碑的可见视图**（`SPEC-core-model.md` §3.7 / `SPEC-screens.md` S12）。
 *
 * ## 铁律
 *
 * 1. **绝不物理删除**（D14 / `CLAUDE.md` §7.2）—— 超期只淡出。
 * 2. **绝不提供「彻底删除」入口**（§3.7.4：v1 不实现，也**不在 UI 上承诺**）。
 * 3. 恢复 = **显式块级写入**，属性值完整回来（**零重新上传**，E13）。
 * 4. 可见期**独立计时**：块级看 `blocks.deleted_at`，属性级看 `properties.deleted_at`。
 *
 * ## 四态（`SPEC-screens.md` §5 状态覆盖矩阵）
 *
 * ① 有条目（**逐条显示剩余可见天数**）② 空 ③ **已超期条目淡出但仍在** ④ 恢复失败
 */
@Composable
fun TrashScreen(
    store: NoteStore,
    snackbar: SnackbarController,
    onBack: () -> Unit,
) {
    // ⚠️ **可见期是本地设置**（`SPEC-core-model.md` §3.7.2，不参与同步）→ 默认 3 天
    val visibleDays = remember { DEFAULT_TRASH_VISIBLE_DAYS }
    var listing by remember { mutableStateOf(TrashListing(emptyList(), emptyList())) }
    var loaded by remember { mutableStateOf(false) }
    // ⚠️ **刷新令牌** —— 恢复后 `reloadToken++` → LaunchedEffect 重跑 → 重新拉列表。
    //    （不能用 `suspend fun refresh()` 直接调 —— onRestore 不是挂起上下文。）
    var reloadToken by remember { mutableIntStateOf(0) }
    val palette = LocalZNotePalette.current
    // 恢复操作写库走 Dispatchers.IO（见 onRestore）
    val scope = rememberCoroutineScope()

    LaunchedEffect(visibleDays, reloadToken) {
        listing = withContext(Dispatchers.IO) { store.trash(visibleDays) }
        loaded = true
    }

    GlassBackdrop(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                // ⚠️ 顶栏要避让状态栏（此前「← 回收站」和状态栏时间挤在同一行）；
                //    底部的 LazyColumn 也避让导航栏，最后一条不会被三键导航盖住。
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = Space.page),
        ) {
            ZNoteTopBar(title = "回收站", onBack = onBack)

            Text(
                // ⚠️ 2026-12-22 · B3：原写「在这里保留 N 天」→ 与实现不符（墓碑永不物理删除，
                //    超期只是淡出、仍可恢复）。文案如实说：N 天内高亮，过期变淡但仍可恢复。
                // 黑白墨稿 10：副标题带条数（「3 条 · …」）
                text = "${listing.all.size} 条 · 删除的内容 $visibleDays 天内高亮显示；过期后变淡，但仍可恢复。",
                style = ZNoteType.BodySmall.copy(fontSize = 12.5.sp, lineHeight = 18.sp),
                color = palette.textSecondary,
                modifier = Modifier.padding(vertical = Space.sm),
            )

            when {
                !loaded -> Text(
                    text = "加载中…",
                    style = ZNoteType.Body,
                    color = palette.textTertiary,
                )
                listing.isEmpty -> ZNoteEmptyState(
                    title = "回收站是空的",
                    description = "删掉的东西会在这里保留几天，可以随时恢复。",
                    icon = ZNoteIcon.INBOX,
                    modifier = Modifier.padding(top = Space.lg),
                )
                else -> LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(Space.sm),
                    modifier = Modifier.padding(top = Space.sm),
                ) {
                    items(listing.all, key = { "${it.kind}-${it.blockId}-${it.key}" }) { entry ->
                        TrashRow(
                            entry = entry,
                            onRestore = {
                                // ⚠️ 写库走 Dispatchers.IO（不在主线程直写 SQLite）。
                                scope.launch {
                                    val ok = withContext(Dispatchers.IO) {
                                        when (entry.kind) {
                                            TrashKind.BLOCK -> store.restoreBlock(entry.blockId)
                                            TrashKind.PROPERTY -> store.restoreProperty(
                                                entry.blockId,
                                                entry.key.orEmpty(),
                                            )
                                        }
                                    }
                                    if (!ok) {
                                        // ⚠️ **恢复失败必须可见**（状态矩阵 ④）——
                                        //    条目**保留**，不静默消失
                                        snackbar.show("恢复失败")
                                    } else {
                                        snackbar.show("已恢复")
                                    }
                                    reloadToken++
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
 * 回收站里的一条。
 *
 * | 情况 | 渲染 |
 * |---|---|
 * | 可见期内 | 全不透明；副标题「**还剩 N 天**」 |
 * | **已过可见期** | **淡出**（`alpha = 0.38`）；副标题「已过可见期」；**恢复按钮仍然可用**（墓碑完好，D14） |
 */
@Composable
private fun TrashRow(entry: TrashEntry, onRestore: () -> Unit) {
    val palette = LocalZNotePalette.current
    // 黑白墨稿 10 `.rcard`：左 标题+元信息，右 [还剩 N 天] + 小胶囊动作
    // ⚠️ **整卡不可点** —— 只有「恢复」胶囊可点（恢复是唯一动作）。
    GlassSurface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("trash-${entry.kind}-${entry.blockId}")
            .alpha(if (entry.expired) 0.38f else 1f),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = entry.title,
                    style = ZNoteType.Body.copy(
                        fontSize = 15.5.sp,
                        lineHeight = 21.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = palette.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = trashMetaLabel(entry),
                    style = ZNoteType.Caption.copy(fontSize = 11.5.sp, lineHeight = 16.sp),
                    color = palette.textTertiary,
                )
            }
            Spacer(Modifier.width(Space.sm))
            Text(
                text = if (entry.expired) "已过可见期" else "还剩 ${entry.remainingDays} 天",
                style = ZNoteType.Caption.copy(fontSize = 11.sp, lineHeight = 16.sp),
                color = palette.textTertiary,
            )
            Spacer(Modifier.width(Space.sm))
            // `.pill.main`：浅灰底 + 墨字 SemiBold（不是黑底白字）
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(percent = 50))
                    .background(palette.surfaceSoft)
                    .clickable { onRestore() }
                    .padding(horizontal = 11.dp, vertical = 5.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "恢复",
                    style = ZNoteType.BodySmall.copy(
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = palette.brandCyanInk,
                )
            }
        }
    }
}

/** 副标题 —— 「删除于 N 天前 · 属性名」这类信息。 */
private fun trashMetaLabel(entry: TrashEntry): String {
    val kindLabel = if (entry.kind == TrashKind.BLOCK) "整条" else "属性"
    return "$kindLabel · 删除于 ${relativeTime(entry.deletedAt)}"
}
