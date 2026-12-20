@file:OptIn(
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
)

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

/**
 * 条目详情 —— **以原型 S05 为形态准绳**（`prototype/legacy/index.html#/block/b1`）。
 *
 * 规格见 [`SPEC-editor.md`](SPEC-editor.md)：
 * - §3.1 布局骨架（按 `ui_hint` 分区：标题区 / 正文区 / 胶囊区 / 详情区）
 * - §3.2 属性行渲染表（`Row` = 标签 + 值两列；`Chip` = 行内标签；`Badge` = 状态胶囊）
 * - §3.3 类型化输入器（本屏用到 Tags / Date / Enum / Text）
 *
 * 视觉：**D35**（固定色板 + 玻璃材质 + 自建字阶，深浅两套）。
 *
 * ## 与原型 S05 的结构对照
 *
 * | 原型（`index.html`） | 本实现 |
 * |---|---|
 * | `:2954` appbar(类型名, back, ⋮) | 顶栏 = **类型名**（T-P1-24，不写死「待办」） |
 * | `:2959-2965` `.titleinput` | **标题区** —— 单行就地编辑（回车保存） |
 * | `:2966` divider | 标题区后的发丝线 |
 * | `:2968-2974` 属性行区 | **胶囊区**（Badge/Chip）+ **详情区**（Row/Counter） |
 * | `:2976-2977` 正文段 | **正文区** —— 多行就地编辑 |
 * | `:2983-2985` 关联区 + 画布入口 | **关联区**（**真反向链接**，T-P0-07：列出「引用了本条目」的条目 + 可跳） |
 * | `:2986` 来源脚注 | 记录时间脚注 |
 * | `:2992-2996` `.bottombar` | **底部操作条**（T-P1-18） |
 *
 * ⚠️ **标题下方不放任何元信息**（原型 D43 结论，`index.html:2961-2964`）：
 *    依次验证过三版（tags+截止 / 只留类型+截止 / 全删）→ 全删才对。
 *    属性区已经把状态/标签/截止全列出来了，标题下方越干净，标题本身越像标题。
 *
 * ⚠️ **属性行按 `type_def` 动态渲染** —— 不硬编码「状态 / 标签 / 截止」三个属性；
 *    改类型定义即改形态（这是「类型即数据」的兑现，D31）。
 */
@Composable
fun BlockDetailScreen(
    store: NoteStore,
    blockId: String,
    snackbar: SnackbarController,
    onBack: () -> Unit,
    onDeleted: () -> Unit,
    /**
     * 跳到另一个条目详情 —— **T-P0-07**（反向链接与来源行都要能跳）。
     *
     * ⚠️ **由 NavHost 注入**（`navController.navigate(Routes.block(id))`）——
     *    屏内不持有 NavController（避免屏与导航框架耦合）。
     */
    onOpenBlock: (String) -> Unit,
    /**
     * 请求**列表屏重新读库**（由 `MainActivity` 注入：`refreshToken++`）。
     *
     * ⚠️ 为什么本屏需要它：删除后 `onDeleted()` 立刻回退到列表，列表**已经重新组合过**
     *    一次（那时块还是删除状态）。用户随后点 Snackbar 的「撤销」→ 块在库里恢复了，
     *    但列表的 `LaunchedEffect(refreshToken)` **不会自己重跑** → 用户看到「撤销无效」
     *    （V2.74 走查两份报告都复现）。所以撤销成功后必须显式请求一次刷新。
     */
    onRefresh: () -> Unit = {},
) {
    // ⚠️ **ViewModel + StateFlow**（`SPEC-ui.md` §5 差距 #16）——
    //    IO 不在组合期，且活过配置变化（旋转一次不重查）。
    val vm: BlockDetailViewModel = viewModel(key = blockId) { BlockDetailViewModel(store) }
    val uiState by vm.state.collectAsStateWithLifecycle()

    val palette = LocalZNotePalette.current
    val context = LocalContext.current
    // ⚠️ **写值后要重读数据** —— 重读是 IO → 必须有协程作用域（组合期不能查库）。
    val scope = rememberCoroutineScope()

    // ⚠️ **类型定义按需加载** —— 详情页的属性区完全由 `type_def` 驱动，
    //    所以必须先拿到类型定义才知道有哪些属性、怎么分区。
    var typeDef by remember(blockId) { mutableStateOf<TypeDef?>(null) }
    /**
     * 详情数据（含类型定义）是否读完 ——
     * ⚠️ 没有它的话，`typeDef` 的初值 null 会在加载期间误触发「类型已被删除」提示（V2.67 修）。
     */
    var detailLoaded by remember(blockId) { mutableStateOf(false) }
    var historyTags by remember(blockId) { mutableStateOf<List<String>>(emptyList()) }

    // ⚠️ **属性值与反向链接** —— **一律在 IO 线程读**（不能在组合期查库）。
    var values by remember(blockId) { mutableStateOf<Map<String, Value>>(emptyMap()) }
    /** **引用了本条目**的条目（真反向链接，T-P0-07）。 */
    var referrers by remember(blockId) { mutableStateOf<List<BlockSummary>>(emptyList()) }
    /** 本条目**指向**的目标（`属性 key → 目标列表`，实时解析，不存快照）。 */
    var refTargets by remember(blockId) {
        mutableStateOf<Map<String, List<Refs.RefTarget>>>(emptyMap())
    }

    // ---- 半屏弹层的状态（一个时刻只开一个）----
    var sheet by remember(blockId) { mutableStateOf<DetailSheet?>(null) }

    // ---- 就地编辑的状态 ----
    var editingTitle by remember(blockId) { mutableStateOf(false) }
    var editingBody by remember(blockId) { mutableStateOf(false) }
    /**
     * 「放弃修改？」确认框的目标（`null` = 没弹）。
     *
     * ⚠️ **必须挂在屏级**，不能放进 `InlineEditableText`：`ZNoteDialog` 是
     *    `fillMaxSize` 的遮罩层，塞进 `verticalScroll` 的内容列里会变成「列内一块」，
     *    不是覆盖全屏的弹窗。
     */
    var discardFor by remember(blockId) { mutableStateOf<EditTarget?>(null) }

    LaunchedEffect(blockId) { vm.load(blockId) }

    /**
     * 重读「本屏需要的全部数据」 —— 类型定义 / 属性值 / 反向链接 / 来源目标 / 历史标签。
     *
     * ⚠️ **IO 必须在 IO 线程**（`SPEC-ui.md` §5 差距 #16）：组合期查库会卡首帧。
     * ⚠️ **每次写值后都要重读** —— 否则属性区显示的是旧值（写库与刷新详情是两次 IO）。
     */
    suspend fun reload() {
        val loaded = withContext(Dispatchers.IO) {
            val detail = store.detail(blockId)
            val def = detail?.let { store.type(it.typeId) }
            val props = store.blockProperties(blockId).toMap()
            // ⚠️ **真反向链接**（T-P0-07）：「引用了本条目」的条目 —— 不是「同类型最近条目」。
            val referrerItems = store.referrersOf(blockId, limit = RELATED_LIMIT)
            // ⚠️ **来源目标实时解析**（不存标题快照，`SPEC-editor.md` §3.6.3 硬规则①）。
            val targets = store.resolveRefsOf(blockId)
            val tags = store.recentTags()
            LoadedDetail(def, props, referrerItems, targets, tags)
        }
        typeDef = loaded.def
        values = loaded.props
        referrers = loaded.referrers
        refTargets = loaded.refTargets
        historyTags = loaded.tags
        detailLoaded = true
    }

    LaunchedEffect(blockId) { reload() }

    /**
     * 删除条目 —— 写块级墓碑 + Snackbar 撤销。
     *
     * ⚠️ **不做二次确认弹窗** —— 确认靠撤销（`SPEC-ui.md` §3.4）。
     */
    fun deleteBlock() {
        val ok = store.deleteBlock(blockId)
        if (!ok) {
            snackbar.show("删除失败")
            return
        }
        snackbar.show(message = "已删除", actionLabel = "撤销") {
            // 撤销 = **显式的块级状态写入**（`SPEC-core-model.md` §3.6.5）。
            if (UndoAction.RestoreBlock(blockId).apply(store)) {
                vm.refresh()
                // ⚠️ **撤销发生在回到列表之后** —— 列表自己不会重读，必须显式请求刷新
                //    （否则用户看到的是「点了撤销，条目没回来」）。
                onRefresh()
            } else {
                snackbar.show("撤销失败")
            }
        }
        onDeleted()
    }

    /**
     * 请求退出就地编辑态。
     *
     * @param target 哪个编辑面（标题 / 正文）
     * @param dirty 草稿是否与已保存值不同
     *
     * ⚠️ **有改动就先确认**（V2.74 走查 P0-2：编辑到一半按返回 = 改动无声消失，
     *    没有任何提示）。**没改动就直接退出** —— 没东西可丢，不该多问一句。
     */
    fun requestExitEdit(target: EditTarget, dirty: Boolean) {
        if (dirty) {
            discardFor = target
        } else {
            when (target) {
                EditTarget.TITLE -> editingTitle = false
                EditTarget.BODY -> editingBody = false
            }
        }
    }

    /**
     * 写一个属性值 —— 写值一律走 `putValue`（`SPEC-editor.md` §3.3）。
     *
     * @param previous 旧值 —— 撤销时写回（属性级撤销必须先读旧值再写新值，§3.6.5）。
     */
    fun writeValue(key: String, value: Value, previous: Value?, label: String) {
        store.putValue(blockId, key, value)
        vm.refresh()
        scope.launch { reload() }
        // ⚠️ **撤销 = 写回旧值** —— 不是「反向操作」的泛化。
        if (previous != null) {
            snackbar.show(message = "已更新$label", actionLabel = "撤销") {
                store.putValue(blockId, key, previous)
                vm.refresh()
                scope.launch { reload() }
            }
        } else {
            snackbar.show(message = "已更新$label", actionLabel = "撤销") {
                // ⚠️ **之前没有这个属性 → 撤销 = 写属性级墓碑**（让属性重新消失）。
                //    不能用 `RestoreProperty`：它读的是「已存在但被墓碑」的值，
                //    对「刚创建」的属性只会原值重写一遍 → **撤销静默无效**。
                if (store.deleteProperty(blockId, key)) {
                    vm.refresh()
                    scope.launch { reload() }
                } else {
                    snackbar.show("撤销失败")
                }
            }
        }
    }

    /** 清除属性 —— 写属性级墓碑（行消失 → 可撤销，`SPEC-editor.md` §3.3）。 */
    fun clearProperty(key: String, label: String) {
        val ok = store.deleteProperty(blockId, key)
        if (!ok) {
            snackbar.show("清除失败")
            return
        }
        vm.refresh()
        scope.launch { reload() }
        snackbar.show(message = "已清除$label", actionLabel = "撤销") {
            if (UndoAction.RestoreProperty(blockId, key).apply(store)) {
                vm.refresh()
                scope.launch { reload() }
            } else {
                snackbar.show("撤销失败")
            }
        }
    }

    val d = (uiState as? BlockDetailUiState.Ready)?.detail

    if (uiState is BlockDetailUiState.Missing) {
        GlassBackdrop(modifier = Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().statusBarsPadding()) {
                ZNoteTopBar(title = "条目", onBack = onBack)
                ZNoteEmptyState(
                    title = "内容不存在",
                    description = "它可能在回收站里",
                    icon = ZNoteIcon.ERROR_OUTLINE,
                    modifier = Modifier.padding(top = Space.xl),
                )
            }
        }
        return
    }

    if (d == null) {
        GlassBackdrop(modifier = Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().statusBarsPadding()) {
                ZNoteTopBar(title = "条目", onBack = onBack)
                // 加载态不再是一片空白（V2.67）
                Text(
                    text = "加载中…",
                    style = ZNoteType.Body,
                    color = palette.textTertiary,
                    modifier = Modifier.padding(horizontal = Space.lg, vertical = Space.md),
                )
            }
        }
        return
    }

    val def = typeDef
    val props = def?.props.orEmpty()

    // ⚠️ **按 `ui_hint` 分区**（`SPEC-editor.md` §3.1）——
    //    规则抽在 `DetailSections`（纯函数 → 可 JVM 单测）。
    val sections = DetailSections.partition(props)
    val titleProps = sections.title
    val bodyProps = sections.body
    val badgeProps = sections.badge
    val chipProps = sections.chip
    val rowProps = sections.row

    GlassBackdrop(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
        ) {
            // ---- 顶栏：标题是**类型名**（T-P1-24）----
            // ⚠️ **类型名来自 `type_def`** —— 改类型定义即改顶栏，不写死「待办」。
            ZNoteTopBar(
                title = def?.label ?: "条目",
                onBack = onBack,
                trailing = {
                    Box {
                        ZNoteIconView(
                            icon = ZNoteIcon.MORE,
                            size = IconSize.medium,
                            tint = palette.textSecondary,
                            modifier = Modifier
                                .clickable { sheet = DetailSheet.Menu }
                                .padding(Space.sm),
                        )
                    }
                },
            )

            // ---- 「类型已删除」明示（T-P0-05 · 决策①）----
            // ⚠️ **删除类型不改条目的 `type_id`**（决策①）→ 条目仍在、属性值仍在，
            //    但**它的类型定义已不存在** → `store.type(typeId)` 返回 null。
            //    此时**必须明示**，不能静默回落成「条目」：
            //    静默 = 用户以为属性区是空的 = 「数据丢了」的错觉。
            if (def == null && detailLoaded) {
                Spacer(Modifier.height(Space.md))
                Text(
                    text = "这条属于的类型已被删除 —— 内容保留，可正常搜索与查看。" +
                        "恢复该类型后属性区会重新出现。",
                    style = ZNoteType.BodySmall,
                    color = palette.textSecondary,
                    // ⚠️ 此前没有水平内边距 → 文字贴屏幕左缘（V2.67 修）
                    modifier = Modifier.padding(horizontal = Space.lg),
                )
            }

            // ---- 滚动内容区 ----
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = Space.lg),
            ) {
                // ================================================ 标题区
                // ⚠️ **标题下方不放任何元信息**（原型 D43 结论）。
                //    标题是**单行就地编辑**（`SPEC-editor.md` §3.2 · §3.3）。
                Spacer(Modifier.height(Space.sm))
                for (prop in titleProps) {
                    InlineEditableText(
                        value = values[prop.key]?.let { ValueText(it) } ?: d.title,
                        placeholder = prop.label,
                        singleLine = true,
                        editing = editingTitle,
                        onStartEditing = { editingTitle = true },
                        onCancelRequest = { dirty ->
                            requestExitEdit(EditTarget.TITLE, dirty)
                        },
                        onSave = { newValue ->
                            editingTitle = false
                            writeValue(
                                prop.key,
                                Value.Text(newValue),
                                values[prop.key],
                                prop.label,
                            )
                        },
                        // V2.64：34 → 24sp（原型 `.titleinput` 24px；与 22sp 刊头同档，不再突兀）
                        style = ZNoteType.Display.copy(fontSize = 24.sp, lineHeight = 32.sp),
                        placeholderColor = palette.textTertiary,
                    )
                }
                // ⚠️ **类型定义里没有 Title 属性时**（老库迁移前 / 自定义类型）
                //    → 用读取侧回落出来的标题，并允许就地编辑。
                if (titleProps.isEmpty()) {
                    InlineEditableText(
                        value = d.title,
                        placeholder = "标题",
                        singleLine = true,
                        editing = editingTitle,
                        onStartEditing = { editingTitle = true },
                        onCancelRequest = { dirty ->
                            requestExitEdit(EditTarget.TITLE, dirty)
                        },
                        onSave = { newValue ->
                            editingTitle = false
                            writeValue("title", Value.Text(newValue), values["title"], "标题")
                        },
                        // V2.64：34 → 24sp（原型 `.titleinput` 24px；与 22sp 刊头同档，不再突兀）
                        style = ZNoteType.Display.copy(fontSize = 24.sp, lineHeight = 32.sp),
                        placeholderColor = palette.textTertiary,
                    )
                }

                Spacer(Modifier.height(Space.lg))
                ZNoteDivider()

                // ================================================ 正文区
                // ⚠️ **正文是 `ui_hint = Body` 的属性**，不是硬编码的 `body`。
                // V2.82：快速记下的单行条目——标题（derive 自正文首行）与正文**是同一句** →
                //        正文区不重复渲染（标题处仍可就地编辑）。多行正文 title ≠ body，照常显示。
                val titleForDedupe = (
                    titleProps.firstOrNull()?.key?.let { values[it] }?.let { ValueText(it) }
                        ?: d.title
                    ).trim()
                for (prop in bodyProps) {
                    val bodyForDedupe = (
                        values[prop.key]?.let { ValueText(it) } ?: d.body
                        ).trim()
                    if (titleForDedupe.isNotEmpty() && bodyForDedupe == titleForDedupe) continue
                    Spacer(Modifier.height(Space.lg))
                    SectionLabel(text = prop.label)
                    InlineEditableText(
                        value = values[prop.key]?.let { ValueText(it) } ?: d.body,
                        placeholder = "写点什么…",
                        singleLine = false,
                        editing = editingBody,
                        onStartEditing = { editingBody = true },
                        onCancelRequest = { dirty ->
                            requestExitEdit(EditTarget.BODY, dirty)
                        },
                        onSave = { newValue ->
                            editingBody = false
                            writeValue(
                                prop.key,
                                Value.Text(newValue),
                                values[prop.key],
                                prop.label,
                            )
                        },
                        style = ZNoteType.Body,
                        placeholderColor = palette.textTertiary,
                    )
                }

                // ================================================ 属性区
                // ⚠️ **胶囊区（Badge / Chip）与详情区（Row / Counter）都渲染成两列属性行**
                //    —— 原型 S05（`index.html:2968-2974`）就是这么画的：
                //    状态 / 标签 / 截止 全是 `propRow`，标签在左、值在右。
                //    ⚠️ **规格 §3.1 的「胶囊区」在本实现里 = Badge/Chip 两行**：
                //    值列里放的是**胶囊**（状态点 / 标签胶囊），行本身仍是两列形态。
                //    这样既满足「按 ui_hint 分区」，又与原型逐项对齐。
                val badgeOrChip = badgeProps + chipProps
                if (badgeOrChip.isNotEmpty() || rowProps.isNotEmpty()) {
                    Spacer(Modifier.height(Space.lg))
                    ZNoteDivider()
                    Spacer(Modifier.height(Space.xs))

                    // ---- 胶囊区：Badge（状态）· Chip（标签）----
                    for (prop in badgeProps) {
                        val current = values[prop.key]
                        val label = prop.displayLabel(current)
                        PropRow(
                            label = prop.label,
                            // ⚠️ **有值时只让 StatusDot 显示**（它自带 dot + 文字）——
                            //    V2.64 修：此前 value 也传了 label → 行里出现「● 完成 完成」两遍。
                            value = if (current == null) DetailSections.UNSET_LABEL else "",
                            empty = current == null,
                            leading = if (current == null) null else {
                                {
                                    // ⚠️ **状态值列里放状态点 + 文字**（原型 `statusDot(b.status)`）。
                                    StatusDot(
                                        label = label,
                                        color = statusColorOf(
                                            (current as? Value.Enum)?.v ?: "",
                                        ),
                                    )
                                }
                            },
                            onClick = { sheet = DetailSheet.Enum(prop, current) },
                        )
                    }
                    for (prop in chipProps) {
                        val current = values[prop.key]
                        val tags = (current as? Value.Tags)?.v.orEmpty()
                        PropRow(
                            label = prop.label,
                            value = if (tags.isEmpty()) {
                                DetailSections.UNSET_LABEL
                            } else {
                                ""
                            },
                            empty = tags.isEmpty(),
                            leading = {
                                // ⚠️ **标签值列里放标签胶囊**（原型 `.tag` 一行一个）。
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(Space.xs),
                                ) {
                                    for (tag in tags) {
                                        PropChip(text = tag, selected = false)
                                    }
                                }
                            },
                            onClick = { sheet = DetailSheet.Tags(prop, tags) },
                        )
                    }

                    // ---- 详情区：Row / Counter ----
                    for (prop in rowProps) {
                        // ⚠️ **`Ref` 属性单独渲染**（T-P0-07）——
                        //    原始值是**块 id 列表**，对人类无意义（`core-model/src/export.rs:650`）
                        //    → 显示**实时解析**的标题（`SPEC-editor.md` §3.6.5）。
                        if (prop.valueType == ValueType.REF) {
                            val targets = refTargets[prop.key].orEmpty()
                            val target = targets.firstOrNull()
                            PropRow(
                                label = prop.label,
                                value = Refs.displayTitles(targets),
                                empty = target == null,
                                // ⚠️ **点按 = 打开条目选择器**（T-P0-06 输入器）。
                                //    ⚠️ **为什么不是「跳到来源条目」** —— T-P0-07 把这一行做成了
                                //    「跳原条目详情」（`SPEC-editor.md` §3.6.5 第二处通道），
                                //    但那样一来**改绑就不可达了**：已绑定后再也打不开选择器
                                //    （没绑定时行是「未设置」，压根不跳）。
                                //    ⚠️ **跳原条目的通道没丢** —— 挪进了选择器里的「当前来源」行
                                //    （`SPEC-editor.md` §3.6.5 的能力仍在，见 `RefPickerEditor`）。
                                onClick = { sheet = DetailSheet.ValueEditor(prop, values[prop.key]) },
                            )
                            continue
                        }
                        val current = values[prop.key]
                        PropRow(
                            label = prop.label,
                            value = prop.displayValue(current),
                            empty = current == null,
                            onClick = { sheet = DetailSheet.ValueEditor(prop, current) },
                        )
                    }
                }

                // ================================================ 关联区（**真反向链接** · T-P0-07）
                // ⚠️ **这里列的是「引用了本条目」的条目**（`Ref` 反向索引）——
                //    `SPEC-editor.md` §3.6.2 操作② + §3.6.5「关联任务折叠区块 → 跳任务详情」。
                //    ⚠️ **不再保留「同类型最近条目」那个假关联** —— 同名不同义会让用户困惑。
                if (referrers.isNotEmpty()) {
                    Spacer(Modifier.height(Space.lg))
                    ZNoteDivider()
                    SectionLabel(text = "关联", trailing = "${referrers.size} 条")
                    for (item in referrers) {
                        RelatedRow(
                            title = item.title.ifBlank { item.body.ifBlank { "（无内容）" } },
                            onClick = { onOpenBlock(item.id) },
                        )
                    }
                }

                // ---- 来源脚注 ----
                Spacer(Modifier.height(Space.md))
                Text(
                    text = "记录于 ${relativeTime(d.createdAt)}",
                    style = ZNoteType.Caption,
                    color = palette.textTertiary,
                )
                Spacer(Modifier.height(Space.lg))
            }

            // ================================================ 底部操作条
            // ⚠️ **D43（原型 `:2989-2996`）**：底部只留「一个主操作 + 一个更多」——
            //    原来「收集箱 / 进行中 / 完成」等宽并列 → 归档意图与状态混在一排。
            val doneOption = def?.prop("status")?.values?.firstOrNull { it.terminal }
            val isDone = doneOption != null &&
                (values["status"] as? Value.Enum)?.v == doneOption.value
            BottomBar(gap = BottomBar.gap) {
                BottomBarPrimaryButton(
                    text = if (isDone) "已完成" else "标记完成",
                    enabled = doneOption != null && !isDone,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        doneOption?.let { option ->
                            writeValue(
                                "status",
                                Value.Enum(option.value),
                                values["status"],
                                "状态",
                            )
                        }
                    },
                )
                BottomBarSecondaryButton(
                    text = "更多",
                    onClick = { sheet = DetailSheet.Menu },
                )
            }
        }
    }

    // ---- 半屏弹层 ----
    // V2.67：包一层 AnimatedSheetHost —— 弹层有进退场动画（原本 if (sheet != null) 直接卸载，硬闪）；
    //        退出动画期间用「最后一个非空 sheet」顶住内容。
    AnimatedSheetHost(state = sheet) { s ->
    when (s) {
        is DetailSheet.Enum -> {
            val prop = s.prop
            ZNoteSheet(
                onDismiss = { sheet = null },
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
                                writeValue(
                                    prop.key,
                                    Value.Enum(option.value),
                                    s.current,
                                    prop.label,
                                )
                                sheet = null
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
                onDismiss = { sheet = null },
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
                                    writeValue(
                                        prop.key,
                                        Value.Tags(s.current - t),
                                        s.currentValue,
                                        prop.label,
                                    )
                                    sheet = null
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
                            writeValue(
                                prop.key,
                                Value.Tags(next),
                                s.currentValue,
                                prop.label,
                            )
                            tagInput = ""
                            sheet = null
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
                                        writeValue(
                                            prop.key,
                                            Value.Tags((s.current + tag).distinct()),
                                            s.currentValue,
                                            prop.label,
                                        )
                                        sheet = null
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
                onDismiss = { sheet = null },
                title = prop.label,
            ) {
                // ⚠️ **唯一路径** —— `ValueEditor` 按 `value_type` 分派输入器；
                //    `ValueType.REF` 分支**就地展开**条目选择器（`RefPickerEditor`）。
                //    ⚠️ **不另开半屏** —— 另开 = 同一属性两种输入器（`SPEC-editor.md` §3.3 原则 3）。
                ValueEditor(
                    prop = prop,
                    current = s.current,
                    onSave = { newValue ->
                        writeValue(prop.key, newValue, s.current, prop.label)
                        sheet = null
                    },
                    onClear = {
                        clearProperty(prop.key, prop.label)
                        sheet = null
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
            ZNoteSheet(onDismiss = { sheet = null }) {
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
                                clearProperty("plan", "今日计划")
                            } else {
                                writeValue("plan", Value.Bool(true), values["plan"], "今日计划")
                            }
                            sheet = null
                        },
                    )
                    MenuRow(text = "复制", onClick = {
                        copyToClipboard(context, d.body)
                        // ⚠️ **复制必须有反馈**（V2.74 走查 P2-10：此前点完只是弹层关闭，
                        //    无 Snackbar / Toast → 用户会反复点确认复制成功没有）。
                        snackbar.show("已复制")
                        sheet = null
                    })
                    MenuRow(text = "分享", onClick = {
                        shareText(context, d.body)
                        sheet = null
                    })
                    MenuRow(text = "删除", onClick = {
                        sheet = null
                        deleteBlock()
                    })
                    Spacer(Modifier.height(DETAIL_BOTTOM_BAR_CLEARANCE))
                }
            }
        }
    }
    }

    // ---- 「放弃修改？」确认（V2.74 走查 P0-2）----
    // ⚠️ 确认框在**屏级**渲染（`ZNoteDialog` 是 fillMaxSize 遮罩，放进滚动内容列就不是弹窗）。
    AnimatedDialogHost(state = discardFor) { target ->
        // ⚠️ 弹窗打开时返回键归弹窗 —— 本回调在编辑态的 `BackHandler` 之后注册，
        //    LIFO 顺序下先于它收到事件（否则按返回又会落回编辑态，弹窗关不掉）。
        BackHandler { discardFor = null }
        ZNoteDialog(
            title = "放弃修改？",
            body = "改动还没保存，退出就没了。",
            onDismiss = { discardFor = null },
            actions = {
                ZNoteDialogTextAction(text = "继续编辑", onClick = { discardFor = null })
                ZNoteDialogPrimaryAction(
                    text = "放弃",
                    onClick = {
                        discardFor = null
                        when (target) {
                            EditTarget.TITLE -> editingTitle = false
                            EditTarget.BODY -> editingBody = false
                        }
                    },
                )
            },
        )
    }
}

/** 关联区最多显示几条。 */
private const val RELATED_LIMIT = 3

/**
 * 详情页底部操作条占的高度 —— 「更多」弹层的最后一项要让开它。
 *
 * ⚠️ 与 `MainActivity` 里 Snackbar 在 `Routes.BLOCK` 上的抬升量（`56.dp`）同一个数：
 *    底条 = 1dp 发丝线 + 上下 10dp 内距 + 一个 Label 行高。
 */
private val DETAIL_BOTTOM_BAR_CLEARANCE = 56.dp

/** 就地编辑的两个编辑面 —— 「放弃修改？」确认要知道是哪个。 */
private enum class EditTarget { TITLE, BODY }

/**
 * 本屏需要的全部数据（**一次 IO 读齐**）。
 *
 * ⚠️ 为什么要打包 —— 四次查询分四次 `withContext` 会让首屏多等三个调度往返。
 */
private data class LoadedDetail(
    val def: TypeDef?,
    val props: Map<String, Value>,
    /** **引用了本条目**的条目（真反向链接，T-P0-07）。 */
    val referrers: List<BlockSummary>,
    /** 本条目**指向**的目标（`属性 key → 目标列表`，实时解析）。 */
    val refTargets: Map<String, List<Refs.RefTarget>>,
    val tags: List<String>,
)

/**
 * 半屏弹层的类型 —— **一个时刻只开一个**（原型也是单例弹层）。
 */
private sealed interface DetailSheet {
    /** 顶栏「⋮」菜单。 */
    data object Menu : DetailSheet

    /** 枚举选择（状态）。 */
    data class Enum(val prop: PropDef, val current: Value?) : DetailSheet

    /** 标签多选。 */
    data class Tags(val prop: PropDef, val current: List<String>) : DetailSheet {

        /** 旧值 —— 撤销时写回。 */
        val currentValue: Value? get() = Value.Tags(current)
    }

    /** 属性值编辑（按 `value_type` 分派输入器）。 */
    data class ValueEditor(val prop: PropDef, val current: Value?) : DetailSheet

    /**
     * **`Ref` 输入器 · 条目选择器**（T-P0-06）。
     *
     * ⚠️ **已删除** —— `Ref` 的输入器**不另开半屏**：它是 [ValueEditor] 里
     *    `ValueType.REF` 分支的内容（条目选择器就地展开），
     *    否则同一属性就有**两种输入器**（违反 `SPEC-editor.md` §3.3 原则 3）。
     *    ⚠️ **当前值不进这里** —— `Ref` 走**单选**（`SPEC-editor.md` §3.3「选中写入」），
     *    选中即覆盖；旧值由外层 `writeValue` 的 `previous` 参数负责（撤销用）。
     */
}

/**
 * 取值的文本形式 —— 空值返回 null（**空值显示「未设置」**，不显示空串）。
 */
private fun ValueText(value: Value): String = when (value) {
    is Value.Text -> value.v
    is Value.Date -> value.v
    is Value.Enum -> value.v
    is Value.Num -> value.v.toString()
    is Value.Bool -> if (value.v) "是" else "否"
    is Value.Tags -> value.v.joinToString(" ")
    is Value.Ref -> value.v.joinToString(" ")
}

/**
 * 属性值的**展示文案** —— 空值统一返回「未设置」。
 *
 * ⚠️ 枚举显示 **label** 而不是 literal（用户看到的是「进行中」，不是 `open`）。
 *    规则抽在 [DetailSections]（纯函数 → 可 JVM 单测）。
 */
private fun PropDef.displayValue(current: Value?): String = DetailSections.displayValue(this, current)

/**
 * 胶囊区的显示文案 —— 枚举取 label，其余取文本。
 */
private fun PropDef.displayLabel(current: Value?): String = DetailSections.displayLabel(this, current)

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
private fun InlineEditableText(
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
    var draft by remember(value, editing) {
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
private fun TagInputField(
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
private fun ValueEditor(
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
private val DATE_SHORTCUTS = listOf(
    "今天" to 0L,
    "明天" to 1L,
    "下周" to 7L,
)

/**
 * 关联区的一行 —— **图标 + 标题 + 尖角**（原型 `listRow`，`index.html:2040-2045`）。
 */
@Composable
private fun RelatedRow(title: String, onClick: () -> Unit) {
    val palette = LocalZNotePalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = Space.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ZNoteIconView(
            icon = ZNoteIcon.LINK,
            size = IconSize.medium,
            tint = palette.textSecondary,
        )
        Spacer(Modifier.width(Space.md))
        Text(
            text = title,
            style = ZNoteType.Body,
            color = palette.textPrimary,
            modifier = Modifier.weight(1f),
        )
        ZNoteIconView(
            icon = ZNoteIcon.CHEVRON,
            size = IconSize.small,
            tint = palette.edgePill,
        )
    }
}

/**
 * 半屏菜单里的一行（原型 `openBlockMenu` 的列表行，`index.html:2200-2209`）。
 */
@Composable
private fun MenuRow(text: String, onClick: () -> Unit) {
    val palette = LocalZNotePalette.current
    Text(
        text = text,
        style = ZNoteType.Body,
        color = palette.textPrimary,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = Space.md),
    )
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
