@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
)

package app.znote.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import app.znote.data.BlockDetail
import app.znote.data.NoteStore
import app.znote.model.Dates
import app.znote.model.Value
import app.znote.theme.Space
import app.znote.theme.SectionLabel
import app.znote.theme.StatusDot
import app.znote.theme.statusColorOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate

/**
 * 条目详情 —— **属性行编辑面**。
 *
 * 规格见 [`SPEC-editor.md`](docs/SPEC-editor.md)：
 * - §3.1 布局骨架（按 `ui_hint` 分区）
 * - §3.2 属性行渲染表（`Row` = 标签 + 值两列；`Chip` = 行内标签；`Badge` = 状态胶囊）
 * - §3.3 七种类型化输入器（本屏用到 **Tags** 与 **Date** 两种）
 *
 * ⚠️ **阶段 A 的已知简化**（不是缺陷，是阶段范围）：
 * - 类型只有一个文本属性 `body`（`ui_hint = Title`）→ 没有独立的"标题 + 正文"两段。
 * - **日期不能清除** —— `SPEC-editor.md` §3.3 规定清空 `Date` 要写**属性级墓碑**，
 *   而墓碑属 `SPEC-core-model.md` §3.6，**阶段 A 未实现**（阶段 B 交付物）。
 *   这里只提供「今天 / 明天 / 下周 / 选择…」四个设置动作。
 *
 * ⚠️ 这里用**同步查询**（阶段 A 数据量极小，本地 SQLite 单次查询 <1ms）；
 * 阶段 B 随数据层复杂化换成 ViewModel + StateFlow（`SPEC-ui.md` §5 第 16 项）。
 */
@Composable
fun BlockDetailScreen(
    store: NoteStore,
    blockId: String,
    onBack: () -> Unit,
) {
    var detail by remember(blockId) { mutableStateOf(store.detail(blockId)) }
    var tagInput by remember(blockId) { mutableStateOf("") }
    var showDatePicker by remember(blockId) { mutableStateOf(false) }
    var historyTags by remember(blockId) { mutableStateOf<List<String>>(emptyList()) }

    val d = detail

    // 历史标签建议（Tags 输入器的下拉来源，`SPEC-editor.md` §3.3 最近 20 个）
    LaunchedEffect(blockId, d?.tags) {
        historyTags = withContext(Dispatchers.IO) { store.recentTags() }
    }

    if (d == null) {
        Scaffold(
            topBar = { DetailTopBar(typeLabel = "", onBack = onBack) },
        ) { padding ->
            Text(
                text = "内容不存在",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(Space.lg),
            )
        }
        return
    }

    fun reload() {
        detail = store.detail(blockId)
    }

    /** 加入一个标签。回车 / 点「添加」/ 点历史标签建议都走这里。 */
    fun addTag(raw: String) {
        val t = raw.trim().removePrefix("#")
        if (t.isEmpty()) return
        val current = store.detail(blockId)?.tags.orEmpty()
        if (current.contains(t)) {
            tagInput = ""
            return
        }
        store.putValue(blockId, "tags", Value.Tags(current + t))
        tagInput = ""
        reload()
    }

    /** 移除一个标签。规格：清空 Tags = 写 `Tags([])`（**属性仍存在**，不是删除）。 */
    fun removeTag(tag: String) {
        val current = store.detail(blockId)?.tags.orEmpty()
        store.putValue(blockId, "tags", Value.Tags(current - tag))
        reload()
    }

    /** 设置截止日期。存 **ISO8601 UTC**（`SPEC-editor.md` §3.3）。 */
    fun setDue(date: LocalDate) {
        store.putValue(blockId, "due", Value.Date(Dates.toIsoUtc(date)))
        reload()
    }

    val suggestions = historyTags.filter {
        it !in d.tags && tagInput.isNotEmpty() && it.contains(tagInput, ignoreCase = true)
    }

    Scaffold(
        topBar = { DetailTopBar(typeLabel = "待办", onBack = onBack) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = Space.lg)
                .verticalScroll(rememberScrollState()),
        ) {
            // ---------------------------------------------------------- 标题区（ui_hint = Title）
            Text(
                text = d.body.ifBlank { "（无内容）" },
                style = MaterialTheme.typography.headlineSmall,
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = Space.xl))

            // ---------------------------------------------------------- 标签区（ui_hint = Chip）
            SectionLabel(text = "标签")

            if (d.tags.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(Space.sm),
                    modifier = Modifier.padding(top = Space.sm),
                ) {
                    for (tag in d.tags) {
                        InputChip(
                            selected = true,
                            onClick = { removeTag(tag) },
                            label = { Text(tag) },
                            trailingIcon = {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "移除标签 $tag",
                                    modifier = Modifier.padding(start = Space.xs),
                                )
                            },
                        )
                    }
                }
            }

            OutlinedTextField(
                value = tagInput,
                onValueChange = { tagInput = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = Space.sm),
                placeholder = { Text("添加标签，回车确认") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { addTag(tagInput) }),
            )

            if (suggestions.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(Space.sm),
                    modifier = Modifier.padding(top = Space.sm),
                ) {
                    for (s in suggestions) {
                        AssistChip(
                            onClick = { addTag(s) },
                            label = { Text(s) },
                        )
                    }
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = Space.xl))

            // ---------------------------------------------------------- 详情区（ui_hint = Row）
            SectionLabel(text = "截止")
            Row(
                horizontalArrangement = Arrangement.spacedBy(Space.sm),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                modifier = Modifier.padding(top = Space.md),
            ) {
                Text(
                    text = d.due?.let { Dates.toLocalDate(it)?.toString() ?: it } ?: "未设置",
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (d.due != null) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(Space.sm),
                modifier = Modifier.padding(top = Space.sm),
            ) {
                AssistChip(onClick = { setDue(LocalDate.now()) }, label = { Text("今天") })
                AssistChip(onClick = { setDue(LocalDate.now().plusDays(1)) }, label = { Text("明天") })
                AssistChip(onClick = { setDue(LocalDate.now().plusWeeks(1)) }, label = { Text("下周") })
                TextButton(onClick = { showDatePicker = true }) { Text("选择…") }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = Space.xl))

            // ---------------------------------------------------------- 状态区（ui_hint = Badge）
            SectionLabel(text = "状态")
            Row(
                horizontalArrangement = Arrangement.spacedBy(Space.sm),
                modifier = Modifier.padding(top = Space.md),
            ) {
                for (s in listOf("inbox", "open", "done")) {
                    FilterChip(
                        selected = d.status == s,
                        onClick = {
                            store.putValue(blockId, "status", Value.Enum(s))
                            reload()
                        },
                        label = { Text(statusLabel(s)) },
                        leadingIcon = {
                            StatusDot(
                                label = "",
                                color = statusColorOf(s),
                            )
                        },
                    )
                }
            }

            Text(
                text = "记录于 ${relativeTime(d.createdAt)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.outline,
                modifier = Modifier.padding(top = Space.xl, bottom = Space.xl),
            )
        }
    }

    if (showDatePicker) {
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = d.due?.let { Dates.toUtcMillis(it) },
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        // ⚠️ Material3 的 DatePicker 用 **UTC 毫秒**表示日历日
                        pickerState.selectedDateMillis?.let { millis ->
                            setDue(Dates.fromUtcMillis(millis))
                        }
                        showDatePicker = false
                    },
                ) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) { Text("取消") }
            },
        ) {
            DatePicker(state = pickerState)
        }
    }
}

/** 详情页顶栏 —— 标题是**类型名**（只读上下文），不是条目标题。 */
@Composable
private fun DetailTopBar(typeLabel: String, onBack: () -> Unit) {
    TopAppBar(
        title = { Text(typeLabel) },
        navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "返回",
                )
            }
        },
    )
}

// ---------------------------------------------------------------- 日期辅助
//
// 日期转换统一走 `app.znote.model.Dates`（纯 java.time，可 JVM 单测）——
// 这里不再重复实现，避免两处逻辑漂移。
