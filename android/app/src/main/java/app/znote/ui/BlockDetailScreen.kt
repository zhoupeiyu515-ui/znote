@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
)

package app.znote.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.znote.data.BlockDetail
import app.znote.data.NoteStore
import app.znote.model.Dates
import app.znote.model.Value
import app.znote.theme.GlassBackdrop
import app.znote.theme.LocalZNotePalette
import app.znote.theme.Space
import app.znote.theme.SectionLabel
import app.znote.theme.StateBar
import app.znote.theme.ZNoteChip
import app.znote.theme.ZNoteDivider
import app.znote.theme.ZNoteTextField
import app.znote.theme.ZNoteTopBar
import app.znote.theme.ZNoteType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate

/**
 * 条目详情 —— **属性行编辑面**。
 *
 * 规格见 [`SPEC-editor.md`](SPEC-editor.md)：
 * - §3.1 布局骨架（按 `ui_hint` 分区）
 * - §3.2 属性行渲染表（`Row` = 标签 + 值两列；`Chip` = 行内标签；`Badge` = 状态胶囊）
 * - §3.3 七种类型化输入器（本屏用到 **Tags** 与 **Date** 两种）
 *
 * 视觉：**D35**（固定色板 + 玻璃材质 + 自建字阶，深浅两套）。
 *
 * ⚠️ **阶段 B 已补齐的能力**（`SPEC-editor.md` §8.1）：
 * - **日期可以清除** —— 写**属性级墓碑**（`SPEC-core-model.md` §3.6）→ 行消失 → 可撤销（E7）。
 * - **顶栏 `⋮` 菜单** —— 复制 / 分享 / 删除（`SPEC-ui.md` §5 差距 #4）。
 * - **删除有 Snackbar 撤销**（差距 #5 / #11）。
 * - **数据加载走 ViewModel + StateFlow + IO 调度**（差距 #16）。
 *
 * ⚠️ **仍然是阶段 B 的已知简化**：
 * - 类型只有一个文本属性 `body`（`ui_hint = Title`）→ 没有独立的「标题 + 正文」两段。
 */
@Composable
fun BlockDetailScreen(
    store: NoteStore,
    blockId: String,
    snackbar: SnackbarController,
    onBack: () -> Unit,
    onDeleted: () -> Unit,
) {
    // ⚠️ **ViewModel + StateFlow**（`SPEC-ui.md` §5 差距 #16）——
    //    IO 不在组合期，且活过配置变化（旋转一次不重查）。
    val vm: BlockDetailViewModel = viewModel(key = blockId) { BlockDetailViewModel(store) }
    val uiState by vm.state.collectAsStateWithLifecycle()

    var tagInput by remember(blockId) { mutableStateOf("") }
    var showDatePicker by remember(blockId) { mutableStateOf(false) }
    var historyTags by remember(blockId) { mutableStateOf<List<String>>(emptyList()) }
    var showMenu by remember(blockId) { mutableStateOf(false) }

    val palette = LocalZNotePalette.current
    val context = LocalContext.current

    LaunchedEffect(blockId) { vm.load(blockId) }

    // 历史标签建议（Tags 输入器的下拉来源，`SPEC-editor.md` §3.3 最近 20 个）
    LaunchedEffect(blockId, (uiState as? BlockDetailUiState.Ready)?.detail?.tags) {
        historyTags = withContext(Dispatchers.IO) { store.recentTags() }
    }

    // ⚠️ **删除 → Snackbar 撤销**（`SPEC-ui.md` §5 差距 #5 / #11）。
    //    ⚠️ **不做二次确认弹窗** —— 确认靠撤销（`SPEC-ui.md` §3.4）。
    fun deleteBlock() {
        val ok = store.deleteBlock(blockId)
        if (!ok) {
            snackbar.show("删除失败")
            return
        }
        snackbar.show(
            message = "已删除",
            actionLabel = "撤销",
        ) {
            // 撤销 = **显式的块级状态写入**（`SPEC-core-model.md` §3.6.5），
            // 不是「再写一次属性」—— 那只会写属性，不会复活块。
            if (UndoAction.RestoreBlock(blockId).apply(store)) {
                vm.refresh()
            } else {
                snackbar.show("撤销失败")
            }
        }
        onDeleted()
    }

    val d = (uiState as? BlockDetailUiState.Ready)?.detail

    if (uiState is BlockDetailUiState.Missing) {
        GlassBackdrop(modifier = Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().statusBarsPadding()) {
                ZNoteTopBar(title = "条目", onBack = onBack)
                Text(
                    text = "内容不存在",
                    style = ZNoteType.Body,
                    color = palette.textTertiary,
                    modifier = Modifier.padding(Space.lg),
                )
            }
        }
        return
    }

    if (d == null) {
        // 加载中（`SPEC-screens.md` §5 状态矩阵：S05 有「读取中」态）
        GlassBackdrop(modifier = Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().statusBarsPadding()) {
                ZNoteTopBar(title = "条目", onBack = onBack)
                Text(
                    text = "读取中…",
                    style = ZNoteType.Body,
                    color = palette.textTertiary,
                    modifier = Modifier.padding(Space.lg),
                )
            }
        }
        return
    }

    /** 加入一个标签。回车 / 点「添加」/ 点历史标签建议都走这里。 */
    fun addTag(raw: String) {
        val t = raw.trim().removePrefix("#")
        if (t.isEmpty()) return
        // ⚠️ 读**当前状态**而不是再查一次库 —— 同步查询已随 ViewModel 化移除（#16）
        val current = d.tags
        if (current.contains(t)) {
            tagInput = ""
            return
        }
        store.putValue(blockId, "tags", Value.Tags(current + t))
        tagInput = ""
        vm.refresh()
    }

    /** 移除一个标签。规格：清空 Tags = 写 `Tags([])`（**属性仍存在**，不是删除）。 */
    fun removeTag(tag: String) {
        store.putValue(blockId, "tags", Value.Tags(d.tags - tag))
        vm.refresh()
    }

    /** 设置截止日期。存 **ISO8601 UTC**（`SPEC-editor.md` §3.3）。 */
    fun setDue(date: LocalDate) {
        store.putValue(blockId, "due", Value.Date(Dates.toIsoUtc(date)))
        vm.refresh()
    }

    /**
     * **清除截止** —— 写**属性级墓碑**（`SPEC-editor.md` §3.3 / E7）。
     *
     * ⚠️ 不是写空值：清空 `Date` 必须走属性级删除 → 行消失 → 回收站可见 → 可撤销。
     */
    fun clearDue() {
        val ok = store.deleteProperty(blockId, "due")
        if (!ok) return
        vm.refresh()
        snackbar.show(
            message = "已清除截止",
            actionLabel = "撤销",
        ) {
            // 撤销 = **再写一次该属性**（属性级墓碑与写入同层级 → LWW → 复活）
            if (UndoAction.RestoreProperty(blockId, "due").apply(store)) {
                vm.refresh()
            } else {
                snackbar.show("撤销失败")
            }
        }
    }

    val suggestions = historyTags.filter {
        it !in d.tags && tagInput.isNotEmpty() && it.contains(tagInput, ignoreCase = true)
    }

    val statuses = listOf("inbox", "open", "done")
    val statusIndex = statuses.indexOf(d.status).coerceAtLeast(0)

    GlassBackdrop(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            // 顶栏：标题是**类型名**（只读上下文），不是条目标题
            // ⚠️ `⋮` 菜单 —— `SPEC-ui.md` §5 差距 #4（编辑 / 复制 / 删除 / 分享）
            //    ⚠️ **「编辑」不进菜单** —— 详情页**本身就是编辑器**（属性行就地编辑）
            //    → 放一个「编辑」入口是**死交互**（违反硬性要求 #5）。
            //    本轮实现 3 项（复制 / 分享 / 删除），同层 ≤ 5 ✅
            ZNoteTopBar(
                title = "待办",
                onBack = onBack,
                trailing = {
                    Box {
                        TextButton(onClick = { showMenu = true }) {
                            Text(text = "⋮", style = ZNoteType.Title, color = palette.textSecondary)
                        }
                        DropdownMenu(
                            expanded = showMenu,
                            onDismissRequest = { showMenu = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text("复制") },
                                onClick = {
                                    showMenu = false
                                    copyToClipboard(context, d.body)
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("分享") },
                                onClick = {
                                    showMenu = false
                                    shareText(context, d.body)
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("删除") },
                                onClick = {
                                    showMenu = false
                                    deleteBlock()
                                },
                            )
                        }
                    }
                },
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = Space.lg)
                    .verticalScroll(rememberScrollState()),
            ) {
                // ---------------------------------------------------------- 标题区（ui_hint = Title）
                Spacer(Modifier.height(Space.xl))
                Text(
                    text = d.body.ifBlank { "（无内容）" },
                    style = ZNoteType.Title,
                    color = palette.textPrimary,
                )

                Spacer(Modifier.height(Space.xl))
                ZNoteDivider()
                Spacer(Modifier.height(Space.xl))

                // ---------------------------------------------------------- 标签区（ui_hint = Chip）
                SectionLabel(text = "标签")

                if (d.tags.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(Space.sm),
                        modifier = Modifier.padding(top = Space.sm),
                    ) {
                        for (tag in d.tags) {
                            ZNoteChip(
                                text = tag,
                                selected = true,
                                onClick = { removeTag(tag) },
                                trailing = {
                                    Text(
                                        text = "×",
                                        style = ZNoteType.Label,
                                        color = palette.brandCyanInk,
                                    )
                                },
                            )
                        }
                    }
                }

                ZNoteTextField(
                    value = tagInput,
                    onValueChange = { tagInput = it },
                    modifier = Modifier.padding(top = Space.sm),
                    placeholder = "添加标签，回车确认",
                    imeAction = ImeAction.Done,
                    onImeAction = { addTag(tagInput) },
                )

                if (suggestions.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(Space.sm),
                        modifier = Modifier.padding(top = Space.sm),
                    ) {
                        for (s in suggestions) {
                            ZNoteChip(
                                text = s,
                                selected = false,
                                onClick = { addTag(s) },
                            )
                        }
                    }
                }

                Spacer(Modifier.height(Space.xl))
                ZNoteDivider()
                Spacer(Modifier.height(Space.xl))

                // ---------------------------------------------------------- 详情区（ui_hint = Row）
                SectionLabel(text = "截止")
                Text(
                    text = d.due?.let { Dates.toLocalDate(it)?.toString() ?: it } ?: "未设置",
                    style = ZNoteType.Body,
                    color = if (d.due != null) palette.textPrimary else palette.textTertiary,
                    modifier = Modifier.padding(top = Space.sm),
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(Space.sm),
                    modifier = Modifier.padding(top = Space.sm),
                ) {
                    ZNoteChip(
                        text = "今天",
                        selected = false,
                        onClick = { setDue(LocalDate.now()) },
                    )
                    ZNoteChip(
                        text = "明天",
                        selected = false,
                        onClick = { setDue(LocalDate.now().plusDays(1)) },
                    )
                    ZNoteChip(
                        text = "下周",
                        selected = false,
                        onClick = { setDue(LocalDate.now().plusWeeks(1)) },
                    )
                    ZNoteChip(
                        text = "选择…",
                        selected = false,
                        onClick = { showDatePicker = true },
                    )
                    // ⚠️ **清除** —— 写**属性级墓碑**（`SPEC-editor.md` §3.3 / E7）
                    //    只在**有截止日期时**出现（没设过就不给一个无意义的按钮）
                    if (d.due != null) {
                        ZNoteChip(
                            text = "清除",
                            selected = false,
                            onClick = { clearDue() },
                        )
                    }
                }

                Spacer(Modifier.height(Space.xl))
                ZNoteDivider()
                Spacer(Modifier.height(Space.xl))

                // ---------------------------------------------------------- 状态区（ui_hint = Badge）
                SectionLabel(text = "状态")
                Spacer(Modifier.height(Space.sm))
                StateBar(
                    items = statuses.map { statusLabel(it) },
                    selectedIndex = statusIndex,
                    onSelect = { index ->
                        store.putValue(blockId, "status", Value.Enum(statuses[index]))
                        vm.refresh()
                    },
                )

                Spacer(Modifier.height(Space.xl))
                Text(
                    text = "记录于 ${relativeTime(d.createdAt)}",
                    style = ZNoteType.Numeral.copy(fontSize = 12.sp),
                    color = palette.textTertiary,
                    modifier = Modifier.padding(bottom = Space.xl),
                )
            }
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

// ---------------------------------------------------------------- 分享与复制

/**
 * 复制正文到剪贴板。
 *
 * ⚠️ **只复制用户自己写的正文** —— 不含任何内部 ID、设备信息或诊断数据
 *    （`CLAUDE.md` §7.2：禁止把内部数据写进剪贴板）。
 */
private fun copyToClipboard(context: Context, body: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText("Z-Note", body))
}

/** 用系统分享面板分享正文。 */
private fun shareText(context: Context, body: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, body)
    }
    context.startActivity(
        Intent.createChooser(intent, "分享到").apply {
            // ⚠️ 从非 Activity 上下文启动 chooser 必须加 NEW_TASK
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        },
    )
}

// ---------------------------------------------------------------- 日期辅助
//
// 日期转换统一走 `app.znote.model.Dates`（纯 java.time，可 JVM 单测）——
// 这里不再重复实现，避免两处逻辑漂移。
