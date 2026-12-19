package app.znote.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import app.znote.model.TypeDraft
import app.znote.theme.Dock
import app.znote.theme.GlassBackdrop
import app.znote.theme.GlassSurface
import app.znote.theme.IconSize
import app.znote.theme.LocalZNotePalette
import app.znote.theme.Masthead
import app.znote.theme.SectionLabel
import app.znote.theme.Space
import app.znote.theme.ZNoteButton
import app.znote.theme.ZNoteDialog
import app.znote.theme.ZNoteDialogPrimaryAction
import app.znote.theme.ZNoteDialogTextAction
import app.znote.theme.ZNoteEmptyState
import app.znote.theme.ZNoteIcon
import app.znote.theme.ZNoteSheet
import app.znote.theme.ZNoteTextField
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
                .padding(bottom = Dock.height + Dock.bottomMargin + Space.md),
        ) {
            Spacer(Modifier.height(Space.md))

            // 原型 S09 的标题是「类型管理」（子屏 · 从「我的 → 类型管理」进入）
            Masthead(
                title = "类型管理",
                subtitle = "类型即数据 · 可增删改排序 · 零发版",
            )

            Spacer(Modifier.height(Space.lg))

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
    if (creating) {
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
                        reload()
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
    val sheetId = sheetFor
    if (sheetId != null) {
        val index = rows.indexOfFirst { it.typeId == sheetId }
        if (index >= 0) {
            val row = rows[index]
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
                            onClick = { moveType(sheetId, -1) },
                        )
                        ZNoteButton(
                            text = "下移",
                            primary = false,
                            enabled = index < rows.size - 1,
                            modifier = Modifier.weight(1f),
                            onClick = { moveType(sheetId, 1) },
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
                                deletingFor = sheetId
                            },
                        )
                    }
                }
            }
        } else {
            // 类型在重排 / 删除后消失 → 关掉半屏，不留死面板
            LaunchedEffect(sheetId) { sheetFor = null }
        }
    }

    // ------------------------------------------------ 确认删除对话框
    val deletingId = deletingFor
    if (deletingId != null) {
        val row = rows.firstOrNull { it.typeId == deletingId }
        // ⚠️ **计数走真实查询**（只数不写，决策①）
        // ⚠️ **不在组合期查库** → 打开对话框时查一次，存进状态。
        // ⚠️ 用 `countByType`（`COUNT(*)`，无 LIMIT）—— 不能用 `listByType(...).size`：
        //    那条查询带 LIMIT，超过上限后数字是错的。
        var itemCount by remember(deletingId) { mutableStateOf(0) }
        LaunchedEffect(deletingId) {
            itemCount = withContext(Dispatchers.IO) { store.countByType(deletingId) }
        }
        val impact = TypeDraft.deleteImpact(
            itemCount = itemCount,
            typeLabel = row?.label ?: deletingId,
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
                            val ok = withContext(Dispatchers.IO) { store.deleteType(deletingId) }
                            if (ok) {
                                reloadKey++
                                reload()
                                // ⚠️ **可撤销** —— 块级墓碑 → `restoreType` 翻回来
                                snackbar.show(
                                    message = "已删除类型 · 条目保留",
                                    actionLabel = "撤销",
                                ) {
                                    scope.launch {
                                        val restored = withContext(Dispatchers.IO) {
                                            store.restoreType(deletingId)
                                        }
                                        if (restored) {
                                            reloadKey++
                                            reload()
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
) {
    val p = LocalZNotePalette.current
    GlassSurface(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(Space.md)) {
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
 * 类型色 —— 按**显示顺序**循环取色（琥珀 / 青 / 绿）。
 */
@Composable
private fun typeColor(index: Int): Color {
    val p = LocalZNotePalette.current
    val palette = listOf(p.brandAmber, p.brandCyan, p.brandGreen)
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
