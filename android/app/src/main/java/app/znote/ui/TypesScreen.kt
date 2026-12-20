@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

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
 * 类型 —— 底栏一级页。
 *
 * **结构照 `prototype/architecture.html` ③ 类型**：
 * 类型分布（色点 + 条数占比 + 进度条）→ 清单同源，不重复列两遍。
 *
 * 类型定义是**数据**（`type_def` 表），不是代码常量（`CLAUDE.md` §3.2）——
 * 这里只读取，不复制任何规则。
 *
 * ## T-P0-05：从只读改为**可写**
 *
 * | 动作 | 落点 | 写在哪 |
 * |---|---|---|
 * | **新建类型** | 「新建类型」按钮 → 半屏输入（类型名 + type_id） | `type:<id>` 块 + 最小出厂属性集（**跨端同步**） |
 * | **排序** | 行内 grip → 半屏「类型顺序与删除」→ 上移 / 下移 | **本机** SharedPreferences（**不写进 type_def、不跨端**） |
 * | **删除类型** | 半屏 → 确认对话框 → **块级墓碑** | `type:<id>` 块的 `deleted = 1`（**可撤销**） |
 *
 * ⚠️ **三个设计决策**（详见交付说明 `docs/CHANGES-2026-11-22-types-write.md`）：
 * ① **删除类型 = 软删除**：只写块级墓碑，**不改条目的 `type_id` / `status`**；
 * ② **排序 = 本机 UI 状态**：新建 [TypeOrderStore]，与今日屏的 `PlanOrderStore` 同口径；
 * ③ **新建类型带最小出厂属性集**（`title` + `body`）→ 建完立刻能用，不是空壳。
 */
@Composable
fun TypesScreen(
    store: NoteStore,
    refreshToken: Int,
    snackbar: SnackbarController,
    /** 返回 —— S09 是从「我的 → 类型管理」进入的**二级页**，必须有返回入口（V2.67 修）。 */
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // ⚠️ **类型顺序是本机 UI 状态**（决策②）→ SharedPreferences，不写数据、不跨端同步
    val typeOrderStore = remember { TypeOrderStore(context) }

    var rows by remember { mutableStateOf<List<TypeRow>>(emptyList()) }
    var order by remember { mutableStateOf<List<String>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }

    /** 正在打开「类型顺序与删除」半屏的类型 id（`null` = 关着）。 */
    var sheetFor by remember { mutableStateOf<String?>(null) }
    /** 正在「编辑类型」半屏（改名 / 加属性）的类型 id（`null` = 关着）。V2.70 */
    var editingType by remember { mutableStateOf<String?>(null) }
    /** 正在确认删除的类型 id（`null` = 关着）。 */
    var deletingFor by remember { mutableStateOf<String?>(null) }
    /** 「新建类型」半屏是否打开。 */
    var creating by remember { mutableStateOf(false) }

    /** 本屏自己触发的写入 → 递增触发重读（与 `HomeScreen` 同一机制）。 */
    var reloadKey by remember { mutableStateOf(0) }

    /**
     * 重读类型列表 + 本机顺序。
     *
     * ⚠️ **顺序先按本机顺序表重排，再统计** —— 排序立即生效（验收 A3），
     *    且**不重查库**就能改顺序（顺序是本机状态）。
     */
    suspend fun reload() {
        val loadedRows = withContext(Dispatchers.IO) {
            val defs = store.allTypesForExport()
            val savedOrder = typeOrderStore.load()
            val orderedIds = TypeDraft.order(savedOrder, defs.map { it.typeId })
            val byId = defs.associateBy { it.typeId }
            // ⚠️ **按重排后的顺序取定义**（顺序表里没有的类型追加在后）
            val ordered = orderedIds.mapNotNull { byId[it] }
            ordered.map { def ->
                TypeRow(
                    typeId = def.typeId,
                    label = def.label.ifBlank { def.typeId },
                    count = store.countByType(def.typeId),
                    propCount = def.props.size,
                )
            } to orderedIds
        }
        rows = loadedRows.first
        order = loadedRows.second
        loaded = true
    }

    // refreshToken 变化 = 捕获回来 / 从详情页返回 → 重新读
    LaunchedEffect(refreshToken, reloadKey) { reload() }

    /**
     * 上移 / 下移一个类型 —— **只改本机顺序**（决策②）。
     *
     * ⚠️ **不写库**（排序不是类型定义的属性）→ 顺序改完**立即生效**（验收 A3）。
     */
    fun moveType(typeId: String, delta: Int) {
        val next = TypeDraft.move(order, typeId, delta)
        if (next == order) return
        typeOrderStore.save(next)
        order = next
        // ⚠️ **列表顺序立即变** —— 按新顺序重排 `rows`（不重查库：顺序与计数无关）
        val byId = rows.associateBy { it.typeId }
        rows = next.mapNotNull { byId[it] }
        sheetFor = null
        snackbar.show("顺序已更新 · 仅本机，不跨端同步")
    }

    val total = rows.sumOf { it.count }

    GlassBackdrop(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = Space.lg)
                // ⚠️ 本页是二级页（底栏不在）→ 不预留底栏高度（原 Dock 高度留白 = 一条空带）
                .padding(bottom = Space.xxl),
        ) {
            // ⚠️ 二级页 → 顶栏带返回（此前用 Masthead 无返回键，只能按系统返回；V2.67 修）
            ZNoteTopBar(title = "类型管理", onBack = onBack)

            Spacer(Modifier.height(Space.sm))
            Text(
                // ⚠️ 文案如实：当前能力是 新建 / 删除 / 本机排序（原写「可增删改排序」但无「改」的入口）
                text = "类型即数据 · 新建 / 删除 / 本机排序 · 零发版",
                style = ZNoteType.BodySmall,
                color = LocalZNotePalette.current.textSecondary,
            )

            Spacer(Modifier.height(Space.md))

            when {
                !loaded -> Unit
                // ⚠️ **空态必须有行动按钮**（`SPEC-screens.md:326` / §3.2 硬性要求 #5：不得是死路）。
                //    文案照规格：「还没有类型，先用默认的收集箱」。
                rows.isEmpty() -> ZNoteEmptyState(
                    title = "还没有类型",
                    description = "先用默认的收集箱 —— 新建一个类型 = 一组属性，改数据不发版。",
                    icon = ZNoteIcon.CATEGORY,
                    modifier = Modifier.padding(top = Space.xxl),
                    action = {
                        ZNoteButton(text = "新建类型", primary = false, onClick = { creating = true })
                    },
                )

                else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                    item(key = "types-head") {
                        SectionLabel(
                            text = "类型分布",
                            trailing = "$total 条",
                            modifier = Modifier.padding(bottom = Space.xs),
                        )
                    }
                    itemsIndexed(rows, key = { _, row -> row.typeId }) { index, row ->
                        TypeRowCard(
                            row = row,
                            percent = if (total > 0) {
                                (row.count * 100.0 / total).toInt()
                            } else {
                                0
                            },
                            color = typeColor(index),
                            onGrip = { sheetFor = row.typeId },
                            // V2.70：点类型行本体 → 「编辑类型」半屏（改名 / 加属性）
                            onEdit = { editingType = row.typeId },
                        )
                    }
                    item(key = "types-new") {
                        Spacer(Modifier.height(Space.xs))
                        ZNoteButton(
                            text = "新建类型",
                            primary = false,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { creating = true },
                        )
                    }
                }
            }
        }
    }

    // ------------------------------------------------ 半屏「新建类型」
    // V2.67：AnimatedSheetHost 包一层 → 进退场动画
    AnimatedSheetHost(state = if (creating) Unit else null) { _ ->
        NewTypeSheet(
            existingIds = rows.map { it.typeId },
            onDismiss = { creating = false },
            onCreate = { typeId, label ->
                // ⚠️ **写库在 IO 线程**（组合期不能写库）
                scope.launch {
                    val ok = withContext(Dispatchers.IO) { store.createType(typeId, label) }
                    if (ok) {
                        creating = false
                        reloadKey++
                        snackbar.show("已新建类型「${label.ifBlank { typeId }}」· 立即可用")
                    } else {
                        // ⚠️ **失败要说明原因**（不吞异常、不做假成功）
                        snackbar.show("新建失败 · type_id「$typeId」已存在或不合法")
                    }
                }
            },
        )
    }

    // ------------------------------------------------ 半屏「类型顺序与删除」
    // V2.67：AnimatedSheetHost 包一层 → 进退场动画（state = 当前类型行）
    val sheetId = sheetFor
    val sheetRow = if (sheetId != null) rows.firstOrNull { it.typeId == sheetId } else null
    if (sheetId != null && sheetRow == null) {
        // 类型在重排 / 删除后消失 → 关掉半屏，不留死面板
        LaunchedEffect(sheetId) { sheetFor = null }
    }
    AnimatedSheetHost(state = sheetRow) { row ->
        val index = rows.indexOfFirst { it.typeId == row.typeId }
        ZNoteSheet(
            onDismiss = { sheetFor = null },
            title = "类型顺序与删除",
            description = "类型顺序是本机 UI 状态 —— 只改本机排列，" +
                "不写进数据、不跨端同步。",
        ) {
            Column(modifier = Modifier.padding(horizontal = Space.xl)) {
                Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                    ZNoteButton(
                        text = "上移",
                        primary = false,
                        enabled = index > 0,
                        modifier = Modifier.weight(1f),
                        onClick = { moveType(row.typeId, -1) },
                    )
                    ZNoteButton(
                        text = "下移",
                        primary = false,
                        enabled = index >= 0 && index < rows.size - 1,
                        modifier = Modifier.weight(1f),
                        onClick = { moveType(row.typeId, 1) },
                    )
                }
                Spacer(Modifier.height(Space.sm))
                ZNoteButton(
                    text = "关闭",
                    primary = false,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { sheetFor = null },
                )
                Spacer(Modifier.height(Space.sm))
                // ⚠️ **出厂默认类型不可删** —— 它是捕获的固定落点（决策见交付说明）
                if (row.typeId == NoteStore.DEFAULT_TYPE_ID) {
                    Text(
                        text = "「${row.label}」是出厂默认类型 —— 捕获的固定落点，不能删除。",
                        style = ZNoteType.BodySmall,
                        color = LocalZNotePalette.current.textSecondary,
                    )
                } else {
                    ZNoteButton(
                        text = "删除类型",
                        primary = false,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            sheetFor = null
                            deletingFor = row.typeId
                        },
                    )
                }
            }
        }
    }

    // ------------------------------------------------ 半屏「编辑类型」（V2.70：改名 / 增属性）
    val editingRow = if (editingType != null) rows.firstOrNull { it.typeId == editingType } else null
    AnimatedSheetHost(state = editingRow) { row ->
        TypeEditSheet(
            store = store,
            row = row,
            onDismiss = { editingType = null },
            onChanged = { reloadKey++ },
            snackbar = snackbar,
        )
    }

    // ------------------------------------------------ 确认删除对话框
    // V2.67：AnimatedDialogHost 包一层 → 淡入淡出
    val deletingId = deletingFor
    AnimatedDialogHost(state = deletingId) { id ->
        val row = rows.firstOrNull { it.typeId == id }
        // ⚠️ **计数走真实查询**（只数不写，决策①）
        // ⚠️ **不在组合期查库** → 打开对话框时查一次，存进状态。
        // ⚠️ 用 `countByType`（`COUNT(*)`，无 LIMIT）—— 不能用 `listByType(...).size`：
        //    那条查询带 LIMIT，超过上限后数字是错的。
        var itemCount by remember(id) { mutableStateOf(0) }
        LaunchedEffect(id) {
            itemCount = withContext(Dispatchers.IO) { store.countByType(id) }
        }
        val impact = TypeDraft.deleteImpact(
            itemCount = itemCount,
            typeLabel = row?.label ?: id,
        )
        ZNoteDialog(
            title = "删除类型「${impact.typeLabel}」？",
            body = impact.confirmBody(),
            onDismiss = { deletingFor = null },
            actions = {
                ZNoteDialogTextAction(text = "取消", onClick = { deletingFor = null })
                ZNoteDialogPrimaryAction(
                    text = "删除",
                    onClick = {
                        deletingFor = null
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) { store.deleteType(id) }
                            if (ok) {
                                reloadKey++
                                // ⚠️ **可撤销** —— 块级墓碑 → `restoreType` 翻回来
                                snackbar.show(
                                    message = "已删除类型 · 条目保留",
                                    actionLabel = "撤销",
                                ) {
                                    scope.launch {
                                        val restored = withContext(Dispatchers.IO) {
                                            store.restoreType(id)
                                        }
                                        if (restored) {
                                            reloadKey++
                                            snackbar.show("已恢复类型")
                                        } else {
                                            snackbar.show("恢复失败")
                                        }
                                    }
                                }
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

/**
 * 类型页的一行 —— 色点 + 名称 + 「N 个属性 · M 条 · P%」+ type_id 标签 + 占比条。
 *
 * ⚠️ **展示类型名 + 属性数 + 条目数**（`SPEC-screens.md:327` 的硬性要求）。
 * ⚠️ **grip 是排序 / 删除的入口**（原型 `index.html:3162` 的 `typeGrip`）——
 *    它是**点按入口**，不是拖拽（全库无手势基础设施，与 `PlanCard` 同一口径）。
 */
@Composable
private fun TypeRowCard(
    row: TypeRow,
    percent: Int,
    color: Color,
    onGrip: () -> Unit,
    onEdit: () -> Unit,
) {
    val p = LocalZNotePalette.current
    GlassSurface(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                // V2.70：点行本体 = 编辑类型（grip 的 clickable 在子节点，点击优先消费）
                .clickable(onClick = onEdit)
                .padding(Space.md),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // ⚠️ **grip「⣿」** —— 与 `PlanCard` 的 grip 同一形态（原型 `.prop-row` 的 `⣿`）
                Text(
                    text = "⣿",
                    style = ZNoteType.Body,
                    color = p.textTertiary,
                    modifier = Modifier
                        .width(IconSize.small)
                        .clickable(onClick = onGrip)
                        .semantics { contentDescription = "排序或删除" }
                        .padding(vertical = Space.xs),
                )
                Spacer(Modifier.width(Space.sm))
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .background(color, CircleShape),
                )
                Spacer(Modifier.width(Space.sm))
                Text(
                    text = row.label,
                    style = ZNoteType.Body,
                    color = p.textPrimary,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "${row.propCount} 个属性 · ${row.count} 条 · $percent%",
                    style = ZNoteType.Label,
                    color = p.textSecondary,
                )
            }
            Spacer(Modifier.height(Space.xs))
            Row(
                modifier = Modifier.padding(start = IconSize.small + Space.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = row.typeId,
                    style = ZNoteType.Caption,
                    color = p.textTertiary,
                )
            }
            Spacer(Modifier.height(Space.sm))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(p.fillWeak2),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(percent.coerceIn(0, 100) / 100f)
                        .fillMaxHeight()
                        .background(color),
                )
            }
        }
    }
}

/**
 * 半屏「新建类型」—— 输入**类型名** + **type_id**。
 *
 * ⚠️ **type_id 走 ASCII 校验**（[TypeDraft.checkTypeId] → `TypeDefCodec.isValidIdentifier`）——
 *    中文**只能作类型名**（label）。非法输入有**明确错误提示**（验收 A2）。
 */
@Composable
private fun NewTypeSheet(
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
 * 类型色 —— 按**显示顺序**循环取色（青 / 绿 —— V2.63：琥珀已回收）。
 */
@Composable
private fun typeColor(index: Int): Color {
    val p = LocalZNotePalette.current
    val palette = listOf(p.brandCyan, p.brandGreen)
    return palette[index % palette.size]
}

/** 类型页的一行。 */
private data class TypeRow(
    /** `type_id` —— ASCII 标识符（排序 / 删除都以它为准）。 */
    val typeId: String,
    val label: String,
    val count: Int,
    /** 属性数 —— 展示要求里的「类型名 + 属性数 + 条目数」。 */
    val propCount: Int,
)

// ---------------------------------------------------------------- 编辑类型（V2.70）

/**
 * 「新增属性」可选的 7 种值类型（V2.71 起补上 ENUM 与 REF）。
 * ENUM 的选项在表单里用「逗号分隔的文字」输入：中文写 label，
 * 存储字面量自动生成 `v1..vN`（`TypeDefCodec.validate` 要求字面量是 ASCII 标识符）。
 */
private val ADDABLE_VALUE_TYPES = listOf(
    ValueType.TEXT, ValueType.NUM, ValueType.DATE, ValueType.BOOL,
    ValueType.TAGS, ValueType.ENUM, ValueType.REF,
)

/** ValueType 的中文名。 */
private fun valueTypeLabel(t: ValueType): String = when (t) {
    ValueType.TEXT -> "文本"
    ValueType.NUM -> "数字"
    ValueType.BOOL -> "开关"
    ValueType.DATE -> "日期"
    ValueType.TAGS -> "标签"
    ValueType.REF -> "引用"
    ValueType.ENUM -> "枚举"
}

/** 新增属性时按值类型给一个默认的 ui_hint（用户不选这个技术概念）。 */
private fun uiHintForType(t: ValueType): UiHint = when (t) {
    ValueType.NUM -> UiHint.COUNTER
    ValueType.TAGS -> UiHint.CHIP
    else -> UiHint.ROW
}

/**
 * 「编辑类型」半屏 —— **V2.70**（S10 类型编辑的最小落点：改名 + 新增属性）。
 *
 * ⚠️ **不做**：删除 / 修改已有属性 —— 那要写属性级墓碑、还牵动条目里已有的值（另一个量级）。
 */
@Composable
private fun TypeEditSheet(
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
