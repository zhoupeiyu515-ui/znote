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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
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
import app.znote.theme.SegmentedControl
import app.znote.theme.ZNoteEmptyState
import app.znote.theme.GlassBackdrop
import app.znote.theme.GlassStrip
import app.znote.theme.GlassSurface
import app.znote.theme.IconSize
import app.znote.theme.LocalZNotePalette
import app.znote.theme.PropChip
import app.znote.theme.PropRow
import app.znote.theme.PropRowDivider
import app.znote.theme.Radius
import app.znote.theme.RoundIconButton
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
    // ⚠️ 2026-12-22 · B4：编辑态用 `rememberSaveable` —— 旋转后仍停在编辑态（草稿由
    //    `InlineEditableText` 自己的 saveable draft 保住），不会无声回到查看态丢稿。
    var editingTitle by rememberSaveable(blockId) { mutableStateOf(false) }
    var editingBody by rememberSaveable(blockId) { mutableStateOf(false) }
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
        // ⚠️ 写库走 Dispatchers.IO（不在主线程直写 SQLite）。
        //    撤销回调由活动级 SnackbarController 触发（挂起回调跑在 MainContent 的 scope 里），
        //    不依赖本屏的 `rememberCoroutineScope`（它可能已随离开组合被取消 → 会吞掉撤销）；
        //    回调内的写库已包 `withContext(Dispatchers.IO)`（2026-12-22 · A6）。
        scope.launch {
            val ok = withContext(Dispatchers.IO) { store.deleteBlock(blockId) }
            if (!ok) {
                snackbar.show("删除失败")
                return@launch
            }
            snackbar.show(message = "已删除", actionLabel = "撤销") {
                // 撤销 = **显式的块级状态写入**（`SPEC-core-model.md` §3.6.5）。
                // ⚠️ 写库走 IO（2026-12-22 · A6）：Snackbar 回调现在可以挂起，别在主线程写 SQLite。
                val restored = withContext(Dispatchers.IO) {
                    UndoAction.RestoreBlock(blockId).apply(store)
                }
                if (restored) {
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
        // ⚠️ 写库走 Dispatchers.IO（不在主线程直写 SQLite）。
        scope.launch {
            withContext(Dispatchers.IO) { store.putValue(blockId, key, value) }
            vm.refresh()
            reload()
            // ⚠️ **撤销 = 写回旧值** —— 不是「反向操作」的泛化。
            //    ⚠️ 撤销回调里写库走 IO（2026-12-22 · A6）：Snackbar 回调是挂起的，
            //    不经本屏 scope（跨屏后本屏 scope 可能已取消）也仍然执行。
            if (previous != null) {
                snackbar.show(message = "已更新$label", actionLabel = "撤销") {
                    withContext(Dispatchers.IO) { store.putValue(blockId, key, previous) }
                    vm.refresh()
                    scope.launch { reload() }
                }
            } else {
                snackbar.show(message = "已更新$label", actionLabel = "撤销") {
                    // ⚠️ **之前没有这个属性 → 撤销 = 写属性级墓碑**（让属性重新消失）。
                    //    不能用 `RestoreProperty`：它读的是「已存在但被墓碑」的值，
                    //    对「刚创建」的属性只会原值重写一遍 → **撤销静默无效**。
                    val ok = withContext(Dispatchers.IO) { store.deleteProperty(blockId, key) }
                    if (ok) {
                        vm.refresh()
                        scope.launch { reload() }
                    } else {
                        snackbar.show("撤销失败")
                    }
                }
            }
        }
    }

    /** 清除属性 —— 写属性级墓碑（行消失 → 可撤销，`SPEC-editor.md` §3.3）。 */
    fun clearProperty(key: String, label: String) {
        // ⚠️ 写库走 Dispatchers.IO（不在主线程直写 SQLite）。
        scope.launch {
            val ok = withContext(Dispatchers.IO) { store.deleteProperty(blockId, key) }
            if (!ok) {
                snackbar.show("清除失败")
                return@launch
            }
            vm.refresh()
            reload()
            snackbar.show(message = "已清除$label", actionLabel = "撤销") {
                // ⚠️ 撤销写库走 IO（2026-12-22 · A6）
                val restored = withContext(Dispatchers.IO) {
                    UndoAction.RestoreProperty(blockId, key).apply(store)
                }
                if (restored) {
                    vm.refresh()
                    scope.launch { reload() }
                } else {
                    snackbar.show("撤销失败")
                }
            }
        }
    }

    val d = (uiState as? BlockDetailUiState.Ready)?.detail

    if (uiState is BlockDetailUiState.Missing) {
        GlassBackdrop(modifier = Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().statusBarsPadding()) {
                ZNoteTopBar(
                    title = "条目",
                    onBack = onBack,
                    modifier = Modifier.padding(horizontal = Space.page),
                )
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
                ZNoteTopBar(
                    title = "条目",
                    onBack = onBack,
                    modifier = Modifier.padding(horizontal = Space.page),
                )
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
            // ⚠️ **V2.124：顶栏右上不再放「更多」** —— 它与列表屏（今日 / 待整理 / 全部 / 我的）
            //    右上那颗提醒铃铛几乎完全重叠同一块热区（`[923,59]-[1049,185]` vs
            //    `[928,75]-[1054,201]`）→ 切屏瞬间点右上是「更多」落到上一屏的铃铛
            //    （进提醒页 + 弹系统通知权限）。「编辑」与「更多」一起挪到**标题区右侧**
            //    （见下 · 内容区第一行，y 明显低于列表顶栏）。
            ZNoteTopBar(
                title = def?.label ?: "条目",
                onBack = onBack,
                modifier = Modifier.padding(horizontal = Space.page),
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
                    modifier = Modifier.padding(horizontal = Space.page),
                )
            }

            // ---- 滚动内容区 ----
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = Space.page),
            ) {
                // ================================================ 标题区
                // ⚠️ **标题下方不放任何元信息**（原型 D43 结论）。
                //    标题是**单行就地编辑**（`SPEC-editor.md` §3.2 · §3.3）。
                Spacer(Modifier.height(Space.sm))
                // ⚠️ **V2.124：标题区右侧放「编辑」+「更多」**（两个都在内容区第一行，
                //    y 明显低于列表屏顶栏的提醒铃铛 —— 见顶栏处的注释）。
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                ) {
                Column(modifier = Modifier.weight(1f)) {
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
                }
                // ---- 详情页的显式动作（V2.124 · ⑨ + ⑪）----
                DetailActions(
                    // 等同点标题：`editingTitle = true` → `InlineEditableText` 自己聚焦输入框
                    onEdit = { editingTitle = true },
                    onMore = { sheet = DetailSheet.Menu },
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

                    // 黑白墨稿 05 `.attr`：属性区 = 一张白卡（行间 1dp 发丝线）
                    GlassSurface(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
                    var emitted = 0

                    // ---- 胶囊区：Badge（状态）· Chip（标签）----
                    for (prop in badgeProps) {
                        if (emitted++ > 0) PropRowDivider()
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
                        if (emitted++ > 0) PropRowDivider()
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
                        if (emitted++ > 0) PropRowDivider()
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
                    } // Column
                    } // GlassSurface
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

            // ================================================ 底部状态分段（设计稿 05 · `.bottomseg`）
            // 三段：待整理 / 进行中 / 完成 —— 点一段直接写 status；
            // 「更多」已收进顶栏的圆钮（`.roundbtn`）。
            // ⚠️ 选项与顺序来自 `type_def` 的 status 属性（类型是数据，不写死三档）。
            val statusOpts = def?.prop("status")?.values.orEmpty().sortedBy { it.order }
            val currentStatus = (values["status"] as? Value.Enum)?.v
            if (statusOpts.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = Space.page)
                        .padding(top = Space.sm, bottom = Space.page),
                ) {
                    SegmentedControl(
                        items = statusOpts.map { opt ->
                            // 设计稿 05 的文案：inbox 在 UI 里统一叫「待整理」（数据层 label 仍是旧称）
                            if (opt.value == "inbox") "待整理" else opt.label
                        },
                        selectedIndex = statusOpts.indexOfFirst { it.value == currentStatus },
                        onSelect = { idx ->
                            val opt = statusOpts.getOrNull(idx) ?: return@SegmentedControl
                            if (opt.value != currentStatus) {
                                writeValue(
                                    "status",
                                    Value.Enum(opt.value),
                                    values["status"],
                                    "状态",
                                )
                            }
                        },
                    )
                }
            }
        }
    }

    // ---- 半屏弹层 / 「放弃修改？」确认 → 见 BlockDetailSheets.kt ----
    BlockDetailSheets(
        sheet = sheet,
        onSheet = { sheet = it },
        historyTags = historyTags,
        onWriteValue = { k, v, prev, label -> writeValue(k, v, prev, label) },
        onClearProperty = { k, label -> clearProperty(k, label) },
        onDeleteBlock = { deleteBlock() },
        store = store,
        blockId = blockId,
        refTargets = refTargets,
        onOpenBlock = onOpenBlock,
        values = values,
        body = d.body,
        snackbar = snackbar,
        context = context,
    )
    DiscardChangesDialog(
        discardFor = discardFor,
        onDismiss = { discardFor = null },
        onDiscard = { target ->
            discardFor = null
            when (target) {
                EditTarget.TITLE -> editingTitle = false
                EditTarget.BODY -> editingBody = false
            }
        },
    )
}

/**
 * 详情页标题区右侧的两个动作（V2.124）—— **看得见的「编辑」** + 「更多」。
 *
 * ## 为什么「编辑」要做出来
 *
 * 详情页此前**只有点标题 / 点正文**才能进就地编辑 —— 界面上没有任何「可编辑」的提示
 * （2026-12-24 走查：新手在详情页找不到编辑入口）。这个文字按钮**等同点标题**
 * （`editingTitle = true` → 输入框聚焦），原有「点文字也能编辑」一个字没动。
 *
 * ## 为什么放在标题区而不是顶栏右上
 *
 * 顶栏右上是列表屏**提醒铃铛**的热区（铃铛 `[928,75]-[1054,201]` vs 原来的「更多」
 * `[923,59]-[1049,185]`）→ 切屏瞬间点右上会误点到上一屏的铃铛。放到标题区右侧后
 * 两者不再重叠（设备 UI 树 bounds 核对见交付说明）。
 *
 * ⚠️ 两个动作的触控热区都 **≥48dp**（`SPEC-ui.md` 无障碍基线）。
 */
@Composable
private fun DetailActions(onEdit: () -> Unit, onMore: () -> Unit) {
    val palette = LocalZNotePalette.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                // 热区 ≥ 48×48dp（只按文字宽度的话是 ~45dp 宽 —— 补齐宽向下限）
                .heightIn(min = 48.dp)
                .widthIn(min = 48.dp)
                .clip(RoundedCornerShape(Radius.control))
                .clickable(onClick = onEdit)
                .padding(horizontal = Space.sm),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "编辑",
                style = ZNoteType.BodySmall,
                color = palette.brandCyan,
                fontWeight = FontWeight.SemiBold,
            )
        }
        RoundIconButton(
            icon = ZNoteIcon.MORE,
            onClick = onMore,
            contentDescription = "更多",
            // 视觉仍是 36dp 圆钮，热区 48dp
            touchTarget = 48.dp,
        )
    }
}
