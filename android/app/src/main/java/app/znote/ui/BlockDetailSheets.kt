package app.znote.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.znote.data.BlockDetail
import app.znote.data.BlockSummary
import app.znote.data.NoteStore
import app.znote.model.Dates
import app.znote.model.PropDef
import app.znote.model.Refs
import app.znote.model.TypeDef
import app.znote.model.UiHint
import app.znote.model.Value
import app.znote.model.ValueType
import app.znote.theme.BottomBar
import app.znote.theme.BottomBarPrimaryButton
import app.znote.theme.BottomBarSecondaryButton
import app.znote.theme.ZNoteEmptyState
import app.znote.theme.GlassBackdrop
import app.znote.theme.GlassStrip
import app.znote.theme.IconSize
import app.znote.theme.LocalZNotePalette
import app.znote.theme.PropChip
import app.znote.theme.PropRow
import app.znote.theme.SearchSlot
import app.znote.theme.SectionLabel
import app.znote.theme.Space
import app.znote.theme.StatusDot
import app.znote.theme.statusColorOf
import app.znote.theme.ZNoteChip
import app.znote.theme.ZNoteDialog
import app.znote.theme.ZNoteDialogPrimaryAction
import app.znote.theme.ZNoteDialogTextAction
import app.znote.theme.ZNoteDivider
import app.znote.theme.ZNoteIcon
import app.znote.theme.ZNoteIconView
import app.znote.theme.ZNoteSheet
import app.znote.theme.ZNoteSwitch
import app.znote.theme.ZNoteTopBar
import app.znote.theme.ZNoteType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import app.znote.data.detail
import app.znote.data.blockProperties
import app.znote.data.recentTags
import app.znote.data.referrersOf
import app.znote.data.resolveRefsOf
import app.znote.data.putValue
import app.znote.data.deleteBlock
import app.znote.data.deleteProperty

/** 详情屏的半屏弹层（Enum / Tags / ValueEditor / 更多菜单）—— 从 BlockDetailScreen 拆出。 */
@Composable
internal fun BlockDetailSheets(
    sheet: DetailSheet?,
    onSheet: (DetailSheet?) -> Unit,
    historyTags: List<String>,
    onWriteValue: (key: String, value: Value, previous: Value?, label: String) -> Unit,
    onClearProperty: (key: String, label: String) -> Unit,
    onDeleteBlock: () -> Unit,
    store: NoteStore,
    blockId: String,
    refTargets: Map<String, List<Refs.RefTarget>>,
    onOpenBlock: (String) -> Unit,
    values: Map<String, Value>,
    body: String,
    snackbar: SnackbarController,
    context: Context,
) {
// ---- 半屏弹层 ----
// V2.67：包一层 AnimatedSheetHost —— 弹层有进退场动画（原本 if (sheet != null) 直接卸载，硬闪）；
//        退出动画期间用「最后一个非空 sheet」顶住内容。
AnimatedSheetHost(state = sheet) { s ->
when (s) {
    is DetailSheet.Enum -> {
        val prop = s.prop
        ZNoteSheet(
            onDismiss = { onSheet(null) },
            title = prop.label,
            description = "改动即时生效，可撤销",
        ) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Space.sm),
                verticalArrangement = Arrangement.spacedBy(Space.sm),
                modifier = Modifier.padding(horizontal = Space.xl),
            ) {
                for (option in prop.values) {
                    PropChip(
                        text = option.label,
                        selected = (s.current as? Value.Enum)?.v == option.value,
                        onClick = {
                            onWriteValue(
                                prop.key,
                                Value.Enum(option.value),
                                s.current,
                                prop.label,
                            )
                            onSheet(null)
                        },
                    )
                }
            }
        }
    }
    is DetailSheet.Tags -> {
        val prop = s.prop
        var tagInput by remember { mutableStateOf("") }
        ZNoteSheet(
            onDismiss = { onSheet(null) },
            title = prop.label,
            description = "回车成词",
        ) {
            Column(modifier = Modifier.padding(horizontal = Space.xl)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(Space.sm),
                    verticalArrangement = Arrangement.spacedBy(Space.sm),
                ) {
                    for (t in s.current) {
                        PropChip(
                            text = t,
                            selected = true,
                            onClick = {
                                onWriteValue(
                                    prop.key,
                                    Value.Tags(s.current - t),
                                    s.currentValue,
                                    prop.label,
                                )
                                onSheet(null)
                            },
                        )
                    }
                }
                Spacer(Modifier.height(Space.md))
                TagInputField(
                    value = tagInput,
                    onValueChange = { tagInput = it },
                    onSubmit = { raw ->
                        val tag = raw.trim()
                        if (tag.isEmpty()) return@TagInputField
                        val next = (s.current + tag).distinct()
                        onWriteValue(
                            prop.key,
                            Value.Tags(next),
                            s.currentValue,
                            prop.label,
                        )
                        tagInput = ""
                        onSheet(null)
                    },
                )
                // ⚠️ **历史标签建议**（`SPEC-editor.md` §3.3：最近 20 个）。
                val suggestions = historyTags.filter {
                    it !in s.current && tagInput.isNotEmpty() &&
                        it.contains(tagInput, ignoreCase = true)
                }
                if (suggestions.isNotEmpty()) {
                    Spacer(Modifier.height(Space.md))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(Space.sm),
                        verticalArrangement = Arrangement.spacedBy(Space.sm),
                    ) {
                        for (tag in suggestions) {
                            PropChip(
                                text = tag,
                                selected = false,
                                onClick = {
                                    onWriteValue(
                                        prop.key,
                                        Value.Tags((s.current + tag).distinct()),
                                        s.currentValue,
                                        prop.label,
                                    )
                                    onSheet(null)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
    is DetailSheet.ValueEditor -> {
        val prop = s.prop
        ZNoteSheet(
            onDismiss = { onSheet(null) },
            title = prop.label,
        ) {
            // ⚠️ **唯一路径** —— `ValueEditor` 按 `value_type` 分派输入器；
            //    `ValueType.REF` 分支**就地展开**条目选择器（`RefPickerEditor`）。
            //    ⚠️ **不另开半屏** —— 另开 = 同一属性两种输入器（`SPEC-editor.md` §3.3 原则 3）。
            ValueEditor(
                prop = prop,
                current = s.current,
                onSave = { newValue ->
                    onWriteValue(prop.key, newValue, s.current, prop.label)
                    onSheet(null)
                },
                onClear = {
                    onClearProperty(prop.key, prop.label)
                    onSheet(null)
                },
                store = store,
                selfId = blockId,
                // ⚠️ **当前来源**（实时解析的标题）→ 可跳（`SPEC-editor.md` §3.6.5）。
                currentTarget = refTargets[prop.key]?.firstOrNull(),
                onOpenBlock = onOpenBlock,
            )
        }
    }
    is DetailSheet.Menu -> {
        // V2.68：「今日计划」的唯一入口 —— `plan` 属性是 HIDDEN（详情属性区看不到它），
        //        此前**整个 App 没有任何地方能把它设为 true** → 「今日」页签永远空。
        //        放在「更多」菜单第一项（切换式：加入 / 移出）。
        val inPlan = (values["plan"] as? Value.Bool)?.v == true
        ZNoteSheet(onDismiss = { onSheet(null) }) {
            // ⚠️ **底部留出详情页操作条的高度 + 可滚动**（V2.74 走查 P2-9）：
            //    弹层玻璃底是半透明（`surfaceRaise` 6% 白），最后一项「删除」的 bounds
            //    落在 y≈2119-2245，正好压在「标记完成 / 更多」上 → 视觉上「删除被按钮压住」，
            //    且弹层此前不可滚动，内容再多也挤不出去。
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = Space.xl),
            ) {
                MenuRow(
                    text = if (inPlan) "移出今日计划" else "加入今日计划",
                    onClick = {
                        if (inPlan) {
                            onClearProperty("plan", "今日计划")
                        } else {
                            onWriteValue("plan", Value.Bool(true), values["plan"], "今日计划")
                        }
                        onSheet(null)
                    },
                )
                MenuRow(text = "复制", onClick = {
                    copyToClipboard(context, body)
                    // ⚠️ **复制必须有反馈**（V2.74 走查 P2-10：此前点完只是弹层关闭，
                    //    无 Snackbar / Toast → 用户会反复点确认复制成功没有）。
                    snackbar.show("已复制")
                    onSheet(null)
                })
                MenuRow(text = "分享", onClick = {
                    shareText(context, body)
                    onSheet(null)
                })
                MenuRow(text = "删除", onClick = {
                    onSheet(null)
                    onDeleteBlock()
                })
                Spacer(Modifier.height(DETAIL_BOTTOM_BAR_CLEARANCE))
            }
        }
    }
}
}
}

/** 退出就地编辑时的「放弃修改？」确认框。 */
@Composable
internal fun DiscardChangesDialog(
    discardFor: EditTarget?,
    onDismiss: () -> Unit,
    onDiscard: (EditTarget) -> Unit,
) {
    AnimatedDialogHost(state = discardFor) { target ->
        // ⚠️ 弹窗打开时返回键归弹窗 —— 本回调在编辑态的 `BackHandler` 之后注册，
        //    LIFO 顺序下先于它收到事件（否则按返回又会落回编辑态，弹窗关不掉）。
        BackHandler { onDismiss() }
        ZNoteDialog(
            title = "放弃修改？",
            body = "改动还没保存，退出就没了。",
            onDismiss = onDismiss,
            actions = {
                ZNoteDialogTextAction(text = "继续编辑", onClick = onDismiss)
                ZNoteDialogPrimaryAction(
                    text = "放弃",
                    onClick = { onDiscard(target) },
                )
            },
        )
    }
}
