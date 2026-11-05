@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package app.znote.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.znote.capture.CaptureActivity
import app.znote.data.BlockSummary
import app.znote.data.NoteStore
import app.znote.theme.IconSize
import app.znote.theme.Space
import app.znote.theme.StatusDot
import app.znote.theme.statusColorOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 三个固定视图。 */
private enum class HomeView(val label: String, val icon: ImageVector) {
    INBOX("收集箱", Icons.Outlined.Inbox),
    RECENT("最近", Icons.Outlined.History),
    TYPED("按类型", Icons.Outlined.Category),
}

/**
 * 首屏 —— **搜索 + 视图切换 + 列表**。
 *
 * 产品规格（`PRODUCT-plan.md` §5.3）：首屏是工作区，不是功能宫格；
 * 检索是主入口，分类是辅助维度。
 *
 * 视觉：**Material Design 3 + Material You 动态取色**（D30）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    store: NoteStore,
    refreshToken: Int,
    onOpen: (String) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var view by remember { mutableStateOf(HomeView.INBOX) }
    var items by remember { mutableStateOf<List<BlockSummary>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }
    var capturedToday by remember { mutableStateOf(0) }
    val context = LocalContext.current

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
        loaded = true
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Z-Note") },
                actions = {
                    // ⚠️ **不可点** —— 此前这里是个 `onClick = { }` 的空 `TextButton`，
                    //    看起来可点却什么都不做（死交互）。统计只是展示。
                    Text(
                        text = "今日 $capturedToday 条",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(end = Space.lg),
                    )
                },
            )
        },
        // ⚠️ **App 内的捕获入口** —— 此前 App 内**没有任何新建条目的路径**：
        //    唯一能写入的入口是「从别的 App 分享过来」或「磁贴」，而磁贴那条路
        //    还因 Activity 未注册而不可用 → 打开 App 只能看和搜，不能写。
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    context.startActivity(android.content.Intent(context, CaptureActivity::class.java))
                },
            ) {
                Icon(Icons.Default.Add, contentDescription = "记一条")
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = Space.lg),
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = Space.sm, bottom = Space.md),
                placeholder = { Text("搜索") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(Space.sm),
                modifier = Modifier.padding(bottom = Space.md),
            ) {
                for (v in HomeView.entries) {
                    FilterChip(
                        selected = query.isBlank() && view == v,
                        onClick = {
                            view = v
                            query = ""
                        },
                        label = { Text(v.label) },
                        leadingIcon = {
                            Icon(
                                imageVector = v.icon,
                                contentDescription = null,
                                modifier = Modifier.size(FilterChipDefaults.IconSize),
                            )
                        },
                    )
                }
            }

            if (loaded && items.isEmpty()) {
                EmptyState(hasQuery = query.isNotBlank())
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(Space.sm),
                ) {
                    items(items, key = { it.id }) { item ->
                        BlockCard(item, onOpen)
                    }
                }
            }
        }
    }
}

/** 条目卡片 —— M3 `Card`（带色调层抬升）。 */
@Composable
private fun BlockCard(item: BlockSummary, onOpen: (String) -> Unit) {
    Card(
        onClick = { onOpen(item.id) },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(Space.lg)) {
            Text(
                text = item.body.ifBlank { "（无内容）" },
                style = MaterialTheme.typography.titleMedium,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                modifier = Modifier.padding(top = Space.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (item.status != null) {
                    StatusDot(
                        label = statusLabel(item.status),
                        color = statusColorOf(item.status),
                    )
                }
                Text(
                    text = relativeTime(item.updatedAt),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.padding(start = Space.sm),
                )
            }
        }
    }
}

/** 空状态 —— M3 风格：图标 + 标题 + 说明。 */
@Composable
private fun EmptyState(hasQuery: Boolean) {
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
            tint = MaterialTheme.colorScheme.outline,
        )
        Text(
            text = if (hasQuery) "没找到匹配的内容" else "还没有内容",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(top = Space.md),
        )
        if (!hasQuery) {
            Text(
                text = "从任意 App 里分享一段文字，或点下拉通知栏的 Z-Note 磁贴",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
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
