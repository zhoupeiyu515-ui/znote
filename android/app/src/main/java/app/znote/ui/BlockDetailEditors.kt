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
import androidx.compose.runtime.saveable.rememberSaveable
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

/**
 * 单行 / 多行就地编辑 —— **T-P1-23**（`SPEC-editor.md` §3.2 · §3.3）。
 *
 * ## 为什么点一下才进编辑态
 *
 * 原型的 `.titleinput` 是**常驻 input**，但 App 侧详情页要同时展示「查看态」与「编辑态」——
 * 常驻 input 在中文输入法下会一直弹键盘，且滚动时输入框跟着动。
 * 因此本组件：**默认显示文本 → 点一下进编辑态 → 回车（单行）/ 失焦（多行）保存**。
 *
 * ⚠️ **进入编辑态前先读旧值** —— 取消编辑时要把值还原（撤销语义的前提，§3.6.5）。
 */
@Composable
internal fun InlineEditableText(
    value: String,
    placeholder: String,
    singleLine: Boolean,
    editing: Boolean,
    onStartEditing: () -> Unit,
    /**
     * 请求退出编辑态。
     *
     * @param dirty 草稿与已保存值是否不同 —— 调用方据此决定「直接退出」还是「先确认」。
     *
     * ⚠️ **为什么把 `dirty` 交给调用方**：草稿是本组件的局部状态，而「放弃修改？」的
     *    确认框必须是**屏级遮罩**（放进本组件所在的滚动列里就不是弹窗了）。
     */
    onCancelRequest: (Boolean) -> Unit,
    onSave: (String) -> Unit,
    style: androidx.compose.ui.text.TextStyle,
    placeholderColor: androidx.compose.ui.graphics.Color,
) {
    val palette = LocalZNotePalette.current
    // ⚠️ **编辑期间的草稿** —— 与已保存值分开，改坏了可以取消。
    // V2.68：用 TextFieldValue 把初始光标放在**末尾**（此前用 String 重载 → 光标默认在开头，
    //        点开标题输入一个词会变成前置：实测 ` urgent` + `dianfei 100` → ` urgentdianfei 100`）
    // ⚠️ 2026-12-22 · B4：`rememberSaveable` + `TextFieldValue.Saver` —— 编辑到一半旋转屏幕
    //    草稿不丢（原来 `remember` 直接重置成已保存值，改动无声消失）。
    var draft by rememberSaveable(value, editing, stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(text = value, selection = TextRange(value.length)))
    }
    val focusRequester = remember { FocusRequester() }

    // 进入编辑态即聚焦（否则还要再点一次输入框才出键盘）
    LaunchedEffect(editing) {
        if (editing) focusRequester.requestFocus()
    }
    // 编辑态按返回 = 请求退出编辑（先退回查看态，不离开详情页）
    // ⚠️ **不再静默丢稿**：草稿与已保存值不同 → 交给调用方弹「放弃修改？」确认
    //    （V2.74 走查 P0-2：此前 BackHandler 直接调 onCancel()，改动无声消失）。
    BackHandler(enabled = editing) { onCancelRequest(draft.text != value) }

    if (!editing) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onStartEditing() },
        ) {
            if (value.isBlank()) {
                Text(
                    text = placeholder,
                    style = style,
                    color = placeholderColor,
                )
            } else {
                Text(
                    text = value,
                    style = style,
                    color = palette.textPrimary,
                )
            }
        }
        return
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        BasicTextField(
            value = draft,
            onValueChange = { draft = it },
            singleLine = singleLine,
            textStyle = style.copy(color = palette.textPrimary),
            cursorBrush = SolidColor(palette.brandCyan),
            keyboardOptions = KeyboardOptions(
                // 单行才用 Done；多行回车 = 换行，保存走下面的「完成」
                imeAction = if (singleLine) ImeAction.Done else ImeAction.Default,
            ),
            keyboardActions = KeyboardActions(
                onDone = { onSave(draft.text) },
                onGo = { onSave(draft.text) },
            ),
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focusRequester),
            decorationBox = { inner ->
                if (draft.text.isEmpty()) {
                    Text(text = placeholder, style = style, color = placeholderColor)
                }
                inner()
            },
        )
        Spacer(Modifier.height(Space.xs))
        // 编辑态发丝线（青色）—— 查看态与编辑态肉眼可分
        Box(
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(palette.brandCyan.copy(alpha = 0.55f)),
        )
        Spacer(Modifier.height(Space.xs))
        // ⚠️ **多行编辑没有键盘 Done**（回车是换行）→ 必须有可点的「完成 / 取消」
        //    （V2.67 修：此前多行正文一旦进入编辑态就无法保存/退出，只能返回丢稿）
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Space.sm, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ZNoteDialogTextAction(
                text = "取消",
                onClick = { onCancelRequest(draft.text != value) },
            )
            ZNoteDialogPrimaryAction(text = "完成", onClick = { onSave(draft.text) })
        }
    }
}

/**
 * 标签输入框 —— 回车成词（`SPEC-editor.md` §3.3 的 Tags 输入器）。
 */
@Composable
internal fun TagInputField(
    value: String,
    onValueChange: (String) -> Unit,
    onSubmit: (String) -> Unit,
) {
    val palette = LocalZNotePalette.current
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = ZNoteType.Body.copy(color = palette.textPrimary),
        cursorBrush = SolidColor(palette.brandCyan),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(
            onDone = { onSubmit(value) },
            onGo = { onSubmit(value) },
            onSend = { onSubmit(value) },
        ),
        modifier = Modifier.fillMaxWidth(),
        decorationBox = { inner ->
            if (value.isEmpty()) {
                Text(
                    text = "输入标签，回车确认",
                    style = ZNoteType.Body,
                    color = palette.textTertiary,
                )
            }
            inner()
        },
    )
}

/**
 * 属性值输入器 —— **按 `value_type` 分派**（`SPEC-editor.md` §3.3）。
 *
 * ⚠️ **7 种类型全部有输入器**（T-P0-06 收口）：Text / Num / Date / Enum / Tags / Bool / **Ref**。
 *    ⚠️ **`Ref` 特殊**：它的输入器是**另一个半屏**（条目选择器）→
 *    这里只给**入口**，真正的选择动作在 [RefPickerEditor] 里。
 */
@Composable
internal fun ValueEditor(
    prop: PropDef,
    current: Value?,
    onSave: (Value) -> Unit,
    onClear: () -> Unit,
    /** 数据源 —— `Ref` 分支的条目选择器要查库（`RefPickerEditor` 用）。 */
    store: NoteStore,
    /** 本条目 id —— `Ref` 分支排除自身（禁止自引用）。 */
    selfId: String,
    /** 当前来源（**实时解析**的标题）—— `Ref` 分支展示 + 可跳。 */
    currentTarget: Refs.RefTarget?,
    /** 跳到来源条目（`SPEC-editor.md` §3.6.5 第二处通道）。 */
    onOpenBlock: (String) -> Unit,
) {
    val palette = LocalZNotePalette.current
    Column(modifier = Modifier.padding(horizontal = Space.xl)) {
        when (prop.valueType) {
            ValueType.TEXT -> {
                // ⚠️ **长正文转多行**（`SPEC-editor.md` §3.3：`max_len > 512` → 多行）。
                val multiline = (prop.maxLen ?: 0) > 512
                var draft by remember { mutableStateOf((current as? Value.Text)?.v.orEmpty()) }
                BasicTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    singleLine = !multiline,
                    textStyle = ZNoteType.Body.copy(color = palette.textPrimary),
                    cursorBrush = SolidColor(palette.brandCyan),
                    keyboardOptions = KeyboardOptions(
                        imeAction = if (multiline) ImeAction.Default else ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = { onSave(Value.Text(draft)) },
                        onGo = { onSave(Value.Text(draft)) },
                    ),
                    modifier = Modifier.fillMaxWidth(),
                    decorationBox = { inner ->
                        if (draft.isEmpty()) {
                            Text(
                                text = prop.label,
                                style = ZNoteType.Body,
                                color = palette.textTertiary,
                            )
                        }
                        inner()
                    },
                )
            }
            ValueType.NUM -> {
                var draft by remember {
                    // ⚠️ **整数不带 `.0`**：`est` 是分钟数（`Value.Num(90.0)`），
                    //    直接 `toString()` 会让输入框显示「90.0」——用户以为自己输错了。
                    mutableStateOf(
                        (current as? Value.Num)?.v?.let { v ->
                            if (v % 1.0 == 0.0) v.toLong().toString() else v.toString()
                        }.orEmpty(),
                    )
                }
                BasicTextField(
                    value = draft,
                    onValueChange = { draft = it.filter { c -> c.isDigit() || c == '.' || c == '-' } },
                    singleLine = true,
                    textStyle = ZNoteType.Body.copy(color = palette.textPrimary),
                    cursorBrush = SolidColor(palette.brandCyan),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            val n = draft.toDoubleOrNull()
                            if (n != null) onSave(Value.Num(n))
                        },
                    ),
                    modifier = Modifier.fillMaxWidth(),
                    decorationBox = { inner ->
                        if (draft.isEmpty()) {
                            Text(
                                // V2.70：预估的单位是分钟（存储值），用户不知道填 90 还是 1.5 小时
                                text = if (prop.key == "est") "分钟（例如 90）" else prop.label,
                                style = ZNoteType.Body,
                                color = palette.textTertiary,
                            )
                        }
                        inner()
                    },
                )
            }
            ValueType.DATE -> {
                // ⚠️ **快捷 chip 组**（原型 `index.html:3035-3046`：今天 / 明天 / 下周 / 选择… / 清除）。
                // V2.68：把原型里本来就有、实现里漏掉的「选择…」补上（系统日期选择器）——
                //        此前只有 今天 / 明天 / 下周 三选一，选不了「下周三」这类具体日期
                //        （多角色体验：待办用户实测卡在这里）
                // V2.76：「选择时间…」—— **只有已设过日期时才有意义**（时刻挂在日期上），
                //        所以 `current is Value.Date` 才出这个 chip（没日期时先选日期）。
                //        存储形态不变（ISO8601 UTC 字符串），不新增值类型。
                var showPicker by remember { mutableStateOf(false) }
                var showTimePicker by remember { mutableStateOf(false) }
                val pickerContext = LocalContext.current
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(Space.sm),
                    verticalArrangement = Arrangement.spacedBy(Space.sm),
                ) {
                    for ((label, days) in DATE_SHORTCUTS) {
                        PropChip(
                            text = label,
                            selected = false,
                            onClick = {
                                val date = LocalDate.now().plusDays(days)
                                onSave(Value.Date(Dates.toIsoUtc(date)))
                            },
                        )
                    }
                    PropChip(
                        text = "选择日期…",
                        selected = false,
                        onClick = { showPicker = true },
                    )
                    if (current is Value.Date) {
                        PropChip(
                            text = "选择时间…",
                            selected = false,
                            onClick = { showTimePicker = true },
                        )
                    }
                    if (current != null) {
                        PropChip(
                            text = "清除",
                            selected = false,
                            onClick = onClear,
                        )
                    }
                }
                if (showPicker) {
                    val initial = (current as? Value.Date)?.v
                        ?.let { Dates.toLocalDate(it) } ?: LocalDate.now()
                    val dialog = remember {
                        android.app.DatePickerDialog(
                            pickerContext,
                            { _, year, month, day ->
                                onSave(Value.Date(Dates.toIsoUtc(LocalDate.of(year, month + 1, day))))
                                showPicker = false
                            },
                            initial.year,
                            initial.monthValue - 1,
                            initial.dayOfMonth,
                        )
                    }
                    DisposableEffect(dialog) {
                        dialog.setOnDismissListener { showPicker = false }
                        dialog.show()
                        onDispose { dialog.dismiss() }
                    }
                }
                if (showTimePicker) {
                    // 初值 = 已存值的**本地时分**（只到日期的 due 存的是本地 00:00 → 从 0:00 起）
                    val iso = (current as? Value.Date)?.v.orEmpty()
                    val initialTime = Dates.toLocalTime(iso)
                    val hour = initialTime?.hour ?: 0
                    val minute = initialTime?.minute ?: 0
                    val dialog = remember {
                        // ⚠️ 24 小时制（国产 ROM 上 12/24 系统设置会改变呈现，用户选的是同一时刻）
                        android.app.TimePickerDialog(
                            pickerContext,
                            { _, h, m ->
                                // 日期用**当前本地日期**（改时刻不该顺带改日期）
                                val date = Dates.toLocalDate(iso) ?: LocalDate.now()
                                onSave(Value.Date(Dates.toIsoUtc(date, h, m)))
                                showTimePicker = false
                            },
                            hour,
                            minute,
                            true,
                        )
                    }
                    DisposableEffect(dialog) {
                        dialog.setOnDismissListener { showTimePicker = false }
                        dialog.show()
                        onDispose { dialog.dismiss() }
                    }
                }
            }
            ValueType.ENUM -> {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(Space.sm),
                    verticalArrangement = Arrangement.spacedBy(Space.sm),
                ) {
                    for (option in prop.values) {
                        PropChip(
                            text = option.label,
                            selected = (current as? Value.Enum)?.v == option.value,
                            onClick = { onSave(Value.Enum(option.value)) },
                        )
                    }
                }
            }
            ValueType.TAGS -> {
                // ⚠️ **Tags 走的是胶囊区的多选弹层** —— 这里的编辑器不重复实现。
                Text(
                    text = "标签请在胶囊区点开编辑。",
                    style = ZNoteType.BodySmall,
                    color = palette.textSecondary,
                )
            }
            ValueType.BOOL -> {
                // ⚠️ **切换即写入**（不是「改完再保存」）—— 布尔只有两个取值，
                //    多一次确认没有意义；走 `onSave` → `writeValue(key, value, previous, label)`
                //    → 撤销条照常可用（属性级撤销要求写入时带旧值，§3.6.5）。
                // ⚠️ 写入后底部弹层关闭（`onSave` 的既有行为，见 `DetailSheet.ValueEditor`）：
                //    开关的状态由**详情行**回读（「是 / 否」），不是让弹层停在那儿显示旧状态。
                val checked = (current as? Value.Bool)?.v ?: false
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = Space.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (checked) "是" else "否",
                        style = ZNoteType.Body,
                        color = if (checked) palette.textPrimary else palette.textSecondary,
                    )
                    Spacer(Modifier.weight(1f))
                    // ⚠️ **D35：自建开关**（M3 的 `Switch` 属于 M3 视觉规范，不许用）
                    ZNoteSwitch(
                        checked = checked,
                        onCheckedChange = { onSave(Value.Bool(it)) },
                    )
                }
            }
            ValueType.REF -> {
                // ⚠️ **`Ref` 输入器 = 条目选择器**（T-P0-06 · `SPEC-editor.md` §3.3）。
                //    ⚠️ **就地展开**，不另开半屏 —— 另开 = 同一属性两种输入器（违反 §3.3 原则 3）。
                //    ⚠️ **不提供「新建条目并引用」**（§3.3「只能选已存在的条目」）。
                RefPickerEditor(
                    store = store,
                    selfId = selfId,
                    currentTarget = currentTarget,
                    onPick = { pickedId -> onSave(Value.Ref(listOf(pickedId))) },
                    // ⚠️ **清空 = 写属性级墓碑**（不是写空 `Value.Ref([])`）。
                    onClear = onClear,
                    onOpenBlock = onOpenBlock,
                )
            }
        }
    }
}

/** 日期快捷 chip —— 今天 / 明天 / 下周（原型 `index.html:3040-3042`）。 */
internal val DATE_SHORTCUTS = listOf(
    "今天" to 0L,
    "明天" to 1L,
    "下周" to 7L,
)
