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
import androidx.compose.ui.unit.sp
import app.znote.data.NoteStore
import app.znote.data.TypeColorStore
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
import app.znote.theme.RoundIconButton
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
import app.znote.data.allTypesForExport
import app.znote.data.countByType
import app.znote.data.createBlankEntry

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
    /**
     * 打开某条条目（V2.124）—— 「＋ 记一条」新建完直接进详情页填内容。
     * ⚠️ 由 `ZNoteNavHost` 注入（`navController.navigate(Routes.block(id))`）。
     */
    onOpenEntry: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // ⚠️ **类型顺序是本机 UI 状态**（决策②）→ SharedPreferences，不写数据、不跨端同步
    val typeOrderStore = remember { TypeOrderStore(context) }
    // 类型色（设计稿 14「颜色」）—— 同样本机偏好，不进 type_def
    val typeColorStore = remember { TypeColorStore(context) }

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
        snackbar.show("顺序已更新（只保存在这台手机）")
    }

    val total = rows.sumOf { it.count }

    GlassBackdrop(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = Space.page)
                // ⚠️ 本页是二级页（底栏不在）→ 不预留底栏高度（原 Dock 高度留白 = 一条空带）
                .padding(bottom = Space.xxl),
        ) {
            // ⚠️ 二级页 → 顶栏带返回（此前用 Masthead 无返回键，只能按系统返回；V2.67 修）
            ZNoteTopBar(
                title = "类型管理",
                onBack = onBack,
                trailing = {
                    // 黑白墨稿 08：右上角墨色圆钮「＋」= 新建类型
                    RoundIconButton(
                        icon = ZNoteIcon.PLUS,
                        onClick = { creating = true },
                        contentDescription = "新建类型",
                        primary = true,
                    )
                },
            )

            Spacer(Modifier.height(Space.xs))
            Text(
                // 黑白墨稿 08 的副标题：N 个类型 · M 条记录（数字是真实统计）
                text = "${rows.size} 个类型 · $total 条记录",
                style = ZNoteType.BodySmall.copy(fontSize = 12.5.sp, lineHeight = 18.sp),
                color = LocalZNotePalette.current.textSecondary,
            )

            Spacer(Modifier.height(Space.md))

            when {
                !loaded -> Unit
                // ⚠️ **空态必须有行动按钮**（`SPEC-screens.md:326` / §3.2 硬性要求 #5：不得是死路）。
                //    文案照规格：「还没有类型，先用默认的收集箱」。
                rows.isEmpty() -> ZNoteEmptyState(
                    title = "还没有类型",
                    description = "先用默认的待整理 —— 新建一个类型 = 一组属性，改数据不发版。",
                    icon = ZNoteIcon.CATEGORY,
                    modifier = Modifier.padding(top = Space.xxl),
                    action = {
                        ZNoteButton(text = "新建类型", primary = false, onClick = { creating = true })
                    },
                )

                else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                    itemsIndexed(rows, key = { _, row -> row.typeId }) { index, row ->
                        TypeRowCard(
                            row = row,
                            percent = if (total > 0) {
                                (row.count * 100.0 / total).toInt()
                            } else {
                                0
                            },
                            color = typeColorStore.colorOf(row.typeId)?.let { typeColorFromHex(it) }
                                ?: typeColor(index),
                            onGrip = { sheetFor = row.typeId },
                            // V2.70：点类型行本体 → 「编辑类型」半屏（改名 / 加属性）
                            onEdit = { editingType = row.typeId },
                        )
                    }
                    item(key = "types-new") {
                        Spacer(Modifier.height(Space.xs))
                        // 黑白墨稿 08：每屏一枚实心墨主按钮（`.primarybtn`）
                        ZNoteButton(
                            text = "＋ 新建类型",
                            primary = true,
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
            description = "这个顺序只保存在这台手机，改它不会动类型本身。",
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
        val index = rows.indexOfFirst { it.typeId == row.typeId }
        val currentColor = typeColorStore.colorOf(row.typeId)?.let { typeColorFromHex(it) }
            ?: typeColor(if (index >= 0) index else 0)
        TypeEditSheet(
            store = store,
            row = row,
            currentColor = currentColor,
            onDismiss = { editingType = null },
            onChanged = { reloadKey++ },
            snackbar = snackbar,
            // V2.124：「＋ 记一条」→ 给这个类型新建一条空条目 → 直接进详情页填内容
            onNewEntry = {
                scope.launch {
                    val blockId = createBlankEntry(store, row.typeId)
                    if (blockId == null) {
                        snackbar.show("新建失败")
                    } else {
                        editingType = null
                        reloadKey++
                        onOpenEntry(blockId)
                    }
                }
            },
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
