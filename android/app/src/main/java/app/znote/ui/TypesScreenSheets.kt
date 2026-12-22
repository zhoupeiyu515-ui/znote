package app.znote.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.znote.data.NoteStore
import app.znote.data.TypeOrderStore
import app.znote.model.PropDef
import app.znote.model.TypeDefCodec
import app.znote.model.TypeDraft
import app.znote.model.UiHint
import app.znote.model.ValueOption
import app.znote.model.ValueType
import app.znote.model.Writer
import app.znote.theme.GlassBackdrop
import app.znote.theme.GlassSurface
import app.znote.theme.IconSize
import app.znote.theme.LocalZNotePalette
import app.znote.theme.PropChip
import app.znote.theme.SectionLabel
import app.znote.theme.Sheet
import app.znote.theme.Space
import app.znote.theme.ZNoteButton
import app.znote.theme.ZNoteDialog
import app.znote.theme.ZNoteDialogPrimaryAction
import app.znote.theme.ZNoteDialogTextAction
import app.znote.theme.ZNoteDivider
import app.znote.theme.ZNoteEmptyState
import app.znote.theme.ZNoteIcon
import app.znote.theme.ZNoteSheet
import app.znote.theme.ZNoteTextField
import app.znote.theme.ZNoteTopBar
import app.znote.theme.ZNoteType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 半屏「新建类型」—— 输入**类型名** + **type_id**。
 *
 * ⚠️ **type_id 走 ASCII 校验**（[TypeDraft.checkTypeId] → `TypeDefCodec.isValidIdentifier`）——
 *    中文**只能作类型名**（label）。非法输入有**明确错误提示**（验收 A2）。
 */
@Composable
internal fun NewTypeSheet(
    existingIds: List<String>,
    onDismiss: () -> Unit,
    onCreate: (typeId: String, label: String) -> Unit,
) {
    var label by remember { mutableStateOf("") }
    var typeId by remember { mutableStateOf("") }
    var idError by remember { mutableStateOf<String?>(null) }

    ZNoteSheet(
        onDismiss = onDismiss,
        title = "新建类型",
        description = "新建一个类型 = 一组属性。类型是数据 —— 建完立即可用，不需发版。",
    ) {
        Column(modifier = Modifier.padding(horizontal = Space.xl)) {
            Text(
                text = "类型名",
                style = ZNoteType.Label,
                color = LocalZNotePalette.current.textSecondary,
            )
            Spacer(Modifier.height(Space.xs))
            ZNoteTextField(
                value = label,
                onValueChange = { label = it },
                placeholder = "例如：读书笔记",
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(Space.md))
            Text(
                text = "type_id",
                style = ZNoteType.Label,
                color = LocalZNotePalette.current.textSecondary,
            )
            Spacer(Modifier.height(Space.xs))
            ZNoteTextField(
                value = typeId,
                onValueChange = {
                    typeId = it
                    // ⚠️ **输入时即时校验** → 错误提示跟着输入走（不等到点「创建」才知道）
                    idError = when (val check = TypeDraft.checkTypeId(it)) {
                        is TypeDraft.IdCheck.Ok -> null
                        is TypeDraft.IdCheck.Blank -> null
                        is TypeDraft.IdCheck.Invalid -> check.reason
                    }
                },
                placeholder = "例如：reading_note",
                errorText = idError,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(Space.xs))
            Text(
                text = "type_id 只能用英文字母、数字、下划线或连字符 —— 中文只能作类型名。",
                style = ZNoteType.Caption,
                color = LocalZNotePalette.current.textTertiary,
            )
            Spacer(Modifier.height(Space.lg))

            val idCheck = TypeDraft.checkTypeId(typeId)
            val duplicated = idCheck is TypeDraft.IdCheck.Ok && typeId.trim() in existingIds
            when {
                duplicated -> Text(
                    text = "type_id「${typeId.trim()}」已存在",
                    style = ZNoteType.Body,
                    color = LocalZNotePalette.current.brandDanger,
                )

                idCheck is TypeDraft.IdCheck.Invalid -> Text(
                    text = idCheck.reason,
                    style = ZNoteType.Body,
                    color = LocalZNotePalette.current.brandDanger,
                )

                else -> Unit
            }
            Spacer(Modifier.height(Space.md))
            ZNoteButton(
                text = "创建",
                primary = true,
                enabled = idCheck is TypeDraft.IdCheck.Ok && !duplicated,
                modifier = Modifier.fillMaxWidth(),
                onClick = { onCreate(typeId.trim(), label.trim()) },
            )
            Spacer(Modifier.height(Space.sm))
            ZNoteButton(
                text = "取消",
                primary = false,
                modifier = Modifier.fillMaxWidth(),
                onClick = onDismiss,
            )
        }
    }
}

/**
 * 「编辑类型」半屏 —— **V2.70**（S10 类型编辑的最小落点：改名 + 新增属性）。
 *
 * ⚠️ **不做**：删除 / 修改已有属性 —— 那要写属性级墓碑、还牵动条目里已有的值（另一个量级）。
 */
@Composable
internal fun TypeEditSheet(
    store: NoteStore,
    row: TypeRow,
    onDismiss: () -> Unit,
    onChanged: () -> Unit,
    snackbar: SnackbarController,
) {
    val palette = LocalZNotePalette.current
    val scope = rememberCoroutineScope()

    // 名称草稿（改名成功后 row.label 变 → remember key 变 → 草稿跟着重置）
    var labelDraft by remember(row.typeId, row.label) { mutableStateOf(row.label) }
    var savingName by remember { mutableStateOf(false) }

    // 新增属性表单
    var showAdd by remember { mutableStateOf(false) }
    var propLabel by remember { mutableStateOf("") }
    var propKey by remember { mutableStateOf("") }
    var propType by remember { mutableStateOf(ValueType.TEXT) }
    var adding by remember { mutableStateOf(false) }
    // 新增 ENUM 属性时的选项草稿（逗号分隔）
    var enumOptions by remember { mutableStateOf("") }

    // V2.71：点属性行 → 改显示名 / 删除属性
    var editingPropKey by remember { mutableStateOf<String?>(null) }
    var propRename by remember { mutableStateOf("") }
    var propBusy by remember { mutableStateOf(false) }
    var removingProp by remember { mutableStateOf<PropDef?>(null) }

    val props = store.type(row.typeId)?.props.orEmpty()

    ZNoteSheet(
        onDismiss = onDismiss,
        title = "编辑类型",
        description = "可改类型名；点属性行可改显示名 / 删除；可新增属性",
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Space.xl),
        ) {
            Text(text = "类型名", style = ZNoteType.Label, color = palette.textSecondary)
            Spacer(Modifier.height(Space.xs))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.sm),
            ) {
                ZNoteTextField(
                    value = labelDraft,
                    onValueChange = { labelDraft = it },
                    placeholder = row.typeId,
                    modifier = Modifier.weight(1f),
                )
                ZNoteButton(
                    text = "保存名称",
                    enabled = labelDraft.trim().isNotEmpty() &&
                        labelDraft.trim() != row.label && !savingName,
                    onClick = {
                        val next = labelDraft.trim()
                        savingName = true
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) {
                                store.renameType(row.typeId, next)
                            }
                            savingName = false
                            if (ok) {
                                onChanged()
                                snackbar.show("已改名为「$next」")
                            } else {
                                snackbar.show("改名失败")
                            }
                        }
                    },
                )
            }
            Spacer(Modifier.height(Space.xs))
            Text(
                text = "type_id：${row.typeId}（创建后不可改 —— 条目按它归属）",
                style = ZNoteType.Caption,
                color = palette.textTertiary,
            )

            Spacer(Modifier.height(Space.lg))
            ZNoteDivider()
            Spacer(Modifier.height(Space.sm))

            SectionLabel(text = "属性", trailing = "${props.size} 个")
            for (prop in props) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // V2.71：点属性行 → 展开「改显示名 / 删除属性」编辑区
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                editingPropKey = if (editingPropKey == prop.key) null else prop.key
                                propRename = prop.label
                            }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(text = prop.label, style = ZNoteType.Body, color = palette.textPrimary)
                        Spacer(Modifier.width(Space.sm))
                        Text(text = prop.key, style = ZNoteType.Caption, color = palette.textTertiary)
                        Spacer(Modifier.weight(1f))
                        Text(
                            text = valueTypeLabel(prop.valueType),
                            style = ZNoteType.Caption,
                            color = palette.textSecondary,
                        )
                    }
                    // V2.76：**隐藏属性要标出来** —— `ui_hint = Hidden` 的属性（如 `plan`）
                    //    在详情页看不到，用户会以为类型管理里列出来的 9 个属性都该出现在详情页
                    //    （走查里就被当成「少渲染了一个属性」）。这里写明它是什么、由谁控制；
                    //    **不改详情页的显示规则**（`SPEC-editor.md` §3.2：Hidden 不显示）。
                    if (prop.uiHint == UiHint.HIDDEN) {
                        Text(
                            text = "隐藏 · 详情页不显示，由「加入/移出今日计划」控制",
                            style = ZNoteType.Caption,
                            color = palette.textTertiary,
                            modifier = Modifier.padding(bottom = 6.dp),
                        )
                    }
                    if (editingPropKey == prop.key) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(Space.sm),
                        ) {
                            ZNoteTextField(
                                value = propRename,
                                onValueChange = { propRename = it },
                                placeholder = prop.label,
                                modifier = Modifier.weight(1f),
                            )
                            ZNoteButton(
                                text = "保存",
                                enabled = propRename.trim().isNotEmpty() &&
                                    propRename.trim() != prop.label && !propBusy,
                                onClick = {
                                    val next = propRename.trim()
                                    propBusy = true
                                    scope.launch {
                                        val ok = withContext(Dispatchers.IO) {
                                            store.renameTypeProp(row.typeId, prop.key, next)
                                        }
                                        propBusy = false
                                        if (ok) {
                                            onChanged()
                                            snackbar.show("属性已改名为「$next」")
                                        } else {
                                            snackbar.show("改名失败")
                                        }
                                    }
                                },
                            )
                        }
                        Spacer(Modifier.height(Space.xs))
                        Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                            ZNoteButton(
                                text = "删除属性",
                                primary = false,
                                modifier = Modifier.weight(1f),
                                onClick = { removingProp = prop },
                            )
                            ZNoteButton(
                                text = "收起",
                                primary = false,
                                modifier = Modifier.weight(1f),
                                onClick = { editingPropKey = null },
                            )
                        }
                        Spacer(Modifier.height(Space.sm))
                    }
                }
            }
            Spacer(Modifier.height(Space.sm))

            if (!showAdd) {
                ZNoteButton(
                    text = "＋ 新增属性",
                    primary = false,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { showAdd = true },
                )
            } else {
                Text(text = "新增属性", style = ZNoteType.Label, color = palette.textSecondary)
                Spacer(Modifier.height(Space.xs))
                ZNoteTextField(
                    value = propLabel,
                    onValueChange = { propLabel = it },
                    placeholder = "属性名（例如：评分）",
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(Space.sm))
                ZNoteTextField(
                    value = propKey,
                    onValueChange = { propKey = it },
                    placeholder = "属性 key（英文，例如：rating）",
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(Space.sm))
                Text(text = "值类型", style = ZNoteType.Label, color = palette.textSecondary)
                Spacer(Modifier.height(Space.xs))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(Space.sm),
                    verticalArrangement = Arrangement.spacedBy(Space.sm),
                ) {
                    for (t in ADDABLE_VALUE_TYPES) {
                        PropChip(
                            text = valueTypeLabel(t),
                            selected = propType == t,
                            onClick = { propType = t },
                        )
                    }
                }
                if (propType == ValueType.ENUM) {
                    Spacer(Modifier.height(Space.sm))
                    ZNoteTextField(
                        value = enumOptions,
                        onValueChange = { enumOptions = it },
                        placeholder = "选项（逗号分隔，例如：高,中,低）",
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                val k = propKey.trim()
                val opts = enumOptions.split(',', '，').map { it.trim() }.filter { it.isNotEmpty() }.distinct()
                val keyError = when {
                    k.isEmpty() -> null
                    !TypeDefCodec.isValidIdentifier(k) -> "key 只能用英文字母、数字、下划线或连字符"
                    props.any { it.key == k } -> "key「$k」已存在，换一个"
                    else -> null
                }
                val enumError = if (propType == ValueType.ENUM && opts.isEmpty()) {
                    "枚举至少要写一个选项（逗号分隔）"
                } else {
                    null
                }
                val formError = keyError ?: enumError
                if (formError != null) {
                    Spacer(Modifier.height(Space.xs))
                    Text(text = formError, style = ZNoteType.BodySmall, color = palette.brandDanger)
                }
                Spacer(Modifier.height(Space.sm))
                Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                    ZNoteButton(
                        text = "取消",
                        primary = false,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            showAdd = false
                            propLabel = ""
                            propKey = ""
                            enumOptions = ""
                        },
                    )
                    ZNoteButton(
                        text = "添加",
                        modifier = Modifier.weight(1f),
                        enabled = propLabel.trim().isNotEmpty() && k.isNotEmpty() &&
                            formError == null && !adding,
                        onClick = {
                            val prop = PropDef(
                                key = k,
                                label = propLabel.trim(),
                                valueType = propType,
                                // ENUM：中文写 label，存储字面量自动生成 v1..vN（validate 要求 ASCII）
                                values = if (propType == ValueType.ENUM) {
                                    opts.mapIndexed { i, lab ->
                                        ValueOption(
                                            value = "v${i + 1}",
                                            label = lab,
                                            color = null,
                                            terminal = false,
                                            order = i,
                                        )
                                    }
                                } else {
                                    emptyList()
                                },
                                required = false,
                                writer = Writer.USER,
                                uiHint = uiHintForType(propType),
                                defaultValue = null,
                                maxLen = null,
                            )
                            adding = true
                            scope.launch {
                                val ok = withContext(Dispatchers.IO) {
                                    store.addTypeProp(row.typeId, prop)
                                }
                                adding = false
                                if (ok) {
                                    onChanged()
                                    snackbar.show("已添加属性「${prop.label}」")
                                    showAdd = false
                                    propLabel = ""
                                    propKey = ""
                                    enumOptions = ""
                                } else {
                                    snackbar.show("添加失败")
                                }
                            }
                        },
                    )
                }
            }
            Spacer(Modifier.height(Sheet.bottomPadding))
        }
    }

    // ---- 删除属性确认（V2.71）----
    AnimatedDialogHost(state = removingProp) { prop ->
        ZNoteDialog(
            title = "删除属性「${prop.label}」？",
            body = "它会从类型定义里移除（写墓碑，不是物理删除）。\n\n" +
                "条目里已有的值不会消失 —— 只是这个属性不再显示。删除后暂不支持撤销。",
            onDismiss = { removingProp = null },
            actions = {
                ZNoteDialogTextAction(text = "取消", onClick = { removingProp = null })
                ZNoteDialogPrimaryAction(
                    text = "删除",
                    onClick = {
                        val key = prop.key
                        val label = prop.label
                        removingProp = null
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) {
                                store.removeTypeProp(row.typeId, key)
                            }
                            if (ok) {
                                onChanged()
                                if (editingPropKey == key) editingPropKey = null
                                snackbar.show("已删除属性「$label」")
                            } else {
                                snackbar.show("删除失败")
                            }
                        }
                    },
                )
            },
        )
    }
}
