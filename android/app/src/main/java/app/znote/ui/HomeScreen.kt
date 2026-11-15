package app.znote.ui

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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.znote.data.BlockSummary
import app.znote.data.NoteStore
import app.znote.theme.Dock
import app.znote.theme.GlassBackdrop
import app.znote.theme.GlassStrip
import app.znote.nav.PresetViews
import app.znote.theme.IconSize
import app.znote.theme.LocalZNotePalette
import app.znote.theme.Masthead
import app.znote.theme.SearchSlot
import app.znote.theme.Space
import app.znote.theme.ThemeMode
import app.znote.theme.StatTile
import app.znote.theme.StatusDot
import app.znote.theme.ZNoteButton
import app.znote.theme.ZNoteChip
import app.znote.theme.ZNoteType
import app.znote.theme.statusColorOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 三个固定视图。 */
private enum class HomeView(val label: String) {
    INBOX("收集箱"),
    RECENT("最近"),
    TYPED("按类型"),
}

/**
 * 首屏 —— **搜索 + 视图切换 + 列表**。
 *
 * 产品规格（`PRODUCT-plan.md` §5.3）：首屏是工作区，不是功能宫格；
 * 检索是主入口，分类是辅助维度。
 *
 * 视觉：**D35 —— 固定品牌色板 + 玻璃材质 + 自建字阶**（深浅两套）。
 *
 * > ⚠️ **底栏（Dock）组件已实现，但本屏暂不挂载** —— Dock 的 4 个 tab 对应
 * > `SPEC-screens.md` 里尚未落地的屏幕（时间线 / 我的 / 类型管理）。
 * > **不放假按钮**（项目明确把"看起来可点却什么都不做"列为缺陷）——
 * > Dock 随阶段 B 的导航架构一起挂载。
 */
@Composable
fun HomeScreen(
    store: NoteStore,
    refreshToken: Int,
    snackbar: SnackbarController,
    onOpen: (String) -> Unit,
    onOpenSearch: (String) -> Unit,
    onOpenTrash: () -> Unit,
    onOpenView: (String) -> Unit,
    onOpenExport: () -> Unit,
    onOpenAbout: () -> Unit,
    themeMode: ThemeMode,
    onThemeModeChange: (ThemeMode) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var view by remember { mutableStateOf(HomeView.INBOX) }
    var items by remember { mutableStateOf<List<BlockSummary>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }
    var capturedToday by remember { mutableStateOf(0) }
    var captured7Days by remember { mutableStateOf(0) }
    var counts by remember { mutableStateOf(Triple(0, 0, 0)) }
    var showMenu by remember { mutableStateOf(false) }
    var showAppearance by remember { mutableStateOf(false) }
    var showViews by remember { mutableStateOf(false) }
    val palette = LocalZNotePalette.current

    // ⚠️ `refreshToken` 是 key 的一部分 —— 捕获页保存后返回、磁贴捕获后切回 App，
    //    MainActivity 都会 `onResume` → token 变化 → **列表重新加载**。
    //    此前只以 (query, view) 为 key：捕获回来列表是旧的，**看起来像没保存进去**。
    LaunchedEffect(query, view, refreshToken) {
        items = withContext(Dispatchers.IO) {
            when {
                query.isNotBlank() -> store.search(query)
                view == HomeView.INBOX -> store.listByStatus("inbox")
                view == HomeView.RECENT -> store.listRecent()
                else -> store.listByType(NoteStore.DEFAULT_TYPE_ID)
            }
        }
        // 本地统计（A1 指标的数据源）—— 与列表同批刷新，且**不在主线程查库**
        capturedToday = withContext(Dispatchers.IO) { store.capturedToday() }
        // ⚠️ **A1 判据是「7 日滚动」日均** —— 只显示「今日」会误判
        //    （周末记 2 条 ≠ 日均不达标）。首屏要能**回看趋势**。
        captured7Days = withContext(Dispatchers.IO) { store.capturedLast7Days() }
        counts = withContext(Dispatchers.IO) {
            // ⚠️ **必须用 countByStatus，不能用 listByStatus(...).size** —— 后者会把
            //    三个完整列表拉进内存（且列表查询是 N+1，每行 5 次 SQL）只为取三个整数，
            //    而且它有 LIMIT 上限 → 超过上限后数字是**错的**。
            Triple(
                store.countByStatus("inbox"),
                store.countByStatus("open"),
                store.countByStatus("done"),
            )
        }
        loaded = true
    }

    Box(modifier = Modifier.fillMaxSize()) {
        GlassBackdrop(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = Space.lg)
                    // 底栏是浮层 —— 列表最后一条必须能滚到它上面（不被药丸压住）
                    .padding(bottom = Dock.height + Dock.bottomMargin + Space.md),
            ) {
                Spacer(Modifier.height(Space.md))

                Masthead(
                    title = "Z-Note",
                    subtitle = "今天记了 $capturedToday 条",
                    index = "01 / 03",
                    trailing = {
                        // 刊头右上角的「更多」—— SPEC-screens S01 的 `⋮` 入口
                        // （设置不放首屏，但入口在；SPEC-update §8.1 的更新入口挂这里）
                        Box {
                            TextButton(onClick = { showMenu = true }) {
                                Text(text = "⋮", style = ZNoteType.Title, color = palette.textSecondary)
                            }
                            DropdownMenu(
                                expanded = showMenu,
                                onDismissRequest = { showMenu = false },
                            ) {
                                DropdownMenuItem(
                                    text = { Text("外观") },
                                    onClick = {
                                        showMenu = false
                                        showAppearance = true
                                    },
                                )
                            DropdownMenuItem(
                                text = { Text("回收站") },
                                onClick = {
                                    showMenu = false
                                    onOpenTrash()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("视图") },
                                onClick = {
                                    showMenu = false
                                    showViews = true
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("导出") },
                                onClick = {
                                    showMenu = false
                                    onOpenExport()
                                },
                            )
                                DropdownMenuItem(
                                    text = { Text("关于与更新") },
                                    onClick = {
                                        showMenu = false
                                        onOpenAbout()
                                    },
                                )
                            }
                        }
                    },
                )

                Spacer(Modifier.height(Space.lg))

                // 统计四宫格 —— 等宽数字 + 语义色（琥珀 = 今日，青 = 进行中，绿 = 完成）
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    StatTile(capturedToday.toString(), "今日", palette.brandAmber)
                    StatTile(counts.first.toString(), "收集箱", palette.brandCyan)
                    StatTile(counts.second.toString(), "进行中", palette.brandCyan)
                    StatTile(counts.third.toString(), "完成", palette.brandGreen)
                }

                Spacer(Modifier.height(Space.sm))

                // ⚠️ **A1 判据的原始口径** —— 7 日滚动日均 ≥ 8 条。
                //    没有这一行，用户只能靠人工每天记「今日」的数字，忘了就回看不了。
                // ⚠️ 样式跟刊头副标题一致（`Body`）—— `Label` 是全大写 + 宽字距，中文会散。
                Text(
                    text = "近 7 日 $captured7Days 条 · 日均 ${"%.1f".format(captured7Days / 7.0)}",
                    style = ZNoteType.Body,
                    color = palette.textSecondary,
                )

                Spacer(Modifier.height(Space.lg))

                SearchSlot(
                    query = query,
                    resultCount = if (loaded) items.size else null,
                    onQueryChange = { query = it },
                )

                Spacer(Modifier.height(Space.md))

                Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                    for (v in HomeView.entries) {
                        ZNoteChip(
                            text = v.label,
                            selected = query.isBlank() && view == v,
                            onClick = {
                                view = v
                                query = ""
                            },
                        )
                    }
                }

                Spacer(Modifier.height(Space.md))

                if (loaded && items.isEmpty()) {
                    EmptyState(hasQuery = query.isNotBlank())
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                        // ⚠️ **搜索结果屏（S02）的入口** —— 首屏的搜索槽是「即时过滤」，
                        //    只显示前若干条；点这里进 S02 看**全部**结果 + 二次筛选
                        //    （`SPEC-screens.md` S02）。没有这个入口 S02 就不可达。
                        if (query.isNotBlank() && items.isNotEmpty()) {
                            item(key = "search-more") {
                                ZNoteButton(
                                    text = "在搜索结果中查看（${items.size} 条）",
                                    onClick = { onOpenSearch(query) },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                        items(items, key = { it.id }) { item ->
                            BlockCard(item, onOpen)
                        }
                    }
                }
            }
        }

    }

    if (showViews) {
        // ⚠️ **预置视图清单在 Rust**（`core-model::filter::PRESET_VIEWS`）→
        //    这里只把它列出来，不在 Android 侧复制（`CLAUDE.md` §3.2）。
        val views = remember { PresetViews.all() }
        AlertDialog(
            onDismissRequest = { showViews = false },
            title = { Text("视图") },
            text = {
                Column {
                    for (v in views) {
                        TextButton(
                            onClick = {
                                showViews = false
                                onOpenView(v.id)
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(v.label, style = ZNoteType.Body)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showViews = false }) { Text("取消") }
            },
        )
    }

    if (showAppearance) {
        AppearanceDialog(
            current = themeMode,
            onSelect = onThemeModeChange,
            onDismiss = { showAppearance = false },
        )
    }
}

/**
 * 外观选择 —— **深浅两套都可选**（D35.5：浅色不是反色，是另一套材质）。
 *
 * 三档：跟随系统 / 强制深色 / 强制浅色。
 */
@Composable
internal fun AppearanceDialog(
    current: ThemeMode,
    onSelect: (ThemeMode) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalZNotePalette.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("外观") },
        text = {
            Column {
                Text(
                    text = "深色是玻璃材质的主场；浅色版是另一套材质，不是反色。",
                    style = ZNoteType.Body,
                    color = palette.textSecondary,
                    modifier = Modifier.padding(bottom = Space.md),
                )
                for (mode in ThemeMode.entries) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onSelect(mode)
                                onDismiss()
                            }
                            .padding(vertical = Space.sm),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = mode.label,
                            style = ZNoteType.Body,
                            color = if (mode == current) palette.brandCyan else palette.textPrimary,
                        )
                        if (mode == current) {
                            Spacer(Modifier.weight(1f))
                            Text(
                                text = "当前",
                                style = ZNoteType.Label,
                                color = palette.brandCyan,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        },
    )
}

/** 条目卡片 —— 玻璃条（D35）。 */
@Composable
private fun BlockCard(item: BlockSummary, onOpen: (String) -> Unit) {
    GlassStrip(
        title = item.body.ifBlank { "（无内容）" },
        meta = relativeTime(item.updatedAt),
        onClick = { onOpen(item.id) },
        trailing = {
            if (item.status != null) {
                StatusDot(
                    label = statusLabel(item.status),
                    color = statusColorOf(item.status),
                )
            }
        },
    )
}

/** 空状态 —— 图标 + 标题 + 一行引导（不列功能、不做宫格）。 */
@Composable
private fun EmptyState(hasQuery: Boolean) {
    val palette = LocalZNotePalette.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = Space.xxl),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = if (hasQuery) Icons.Default.Search else Icons.Outlined.Inbox,
            contentDescription = null,
            modifier = Modifier.size(IconSize.large),
            tint = palette.textTertiary,
        )
        Text(
            text = if (hasQuery) "没找到匹配的内容" else "还没有内容",
            style = ZNoteType.Title,
            color = palette.textPrimary,
            modifier = Modifier.padding(top = Space.md),
        )
        if (!hasQuery) {
            Text(
                text = "从任意 App 里分享一段文字，或点下拉通知栏的 Z-Note 磁贴",
                style = ZNoteType.Body,
                color = palette.textTertiary,
                modifier = Modifier.padding(top = Space.sm),
            )
        }
    }
}

// ---------------------------------------------------------------- 辅助

internal fun statusLabel(status: String): String = when (status) {
    "inbox" -> "收集箱"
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
