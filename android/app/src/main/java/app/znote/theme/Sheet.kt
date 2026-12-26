package app.znote.theme

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * 半屏面板 —— **T-P0-09**（原型 `prototype/legacy/index.html:699-707` + `:726-733`）。
 *
 * ## 形态（原型为准，D61）
 *
 * ```
 * .sheet{
 *   position:absolute;left:0;right:0;bottom:0;background:var(--sc-low);z-index:21;
 *   border-radius:28px 28px 0 0;padding:8px 0 22px;max-height:62%;
 *   display:flex;flex-direction:column;
 * }
 * .sheet .grab{width:36px;height:4px;border-radius:2px;background:#6E6A62;opacity:.55;margin:2px auto 18px}
 * .sheet .st{font-family:衬线;font-size:19px;font-weight:600;padding:0 var(--space-xl) 4px}
 * ```
 *
 * 即：**底部弹起 + 28dp 顶部圆角 + 36dp 拖拽把手 + 衬线标题**。
 *
 * ⚠️ **为什么自建而不用 M3 `ModalBottomSheet`**：D35 纪律「视觉层全自建」——
 *    M3 的 sheet 外观（形状、背景、标题栏、内边距）全是 M3 规范。
 *    但**交互模型保留 M3 语义**：下滑关闭 + 返回键关闭（下面都实现了）。
 *
 * ⚠️ **下滑关闭的判定**：位移超过**把手高度的一倍**（`IconSize` 量级）→ 关闭；
 *    否则回弹。松手时按当前位移**动画**到目标位置。
 */
@Composable
fun ZNoteSheet(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
    /** 副标题（方案 C 档的 `.sheet .sd`）。 */
    description: String? = null,
    /**
     * **V2.122**：把手可**上下拖**放大 —— 半屏（62%）↔ 全屏（92%）两档，松手吸附。
     *
     * `false`（默认）= 旧行为：整块面板可往下拖、超阈值关闭（其它半屏不受影响）。
     * ⚠️ 开启后竖向拖拽**只认把手区**（不抢内容里的滚动 / 输入框选字）。
     */
    expandable: Boolean = false,
    content: @Composable () -> Unit,
) {
    val p = LocalZNotePalette.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    // 最大高度 = 屏幕的 62%（原型的 max-height:62%）—— 用 **heightIn(max)** 让内容自适应：
    // 此前是 fillMaxHeight(0.62f) 固定占满 → 「更多」「调整顺序」这种三行弹层下面一大片空白（V2.67）
    val maxSheetHeight = (LocalConfiguration.current.screenHeightDp * HALF_SHEET_FRACTION).dp

    // 拖拽位移 —— Animatable：松手后能**动画回弹**（旧实现 dragOffset = 0f 是瞬跳回去）
    val dragOffset = remember { Animatable(0f) }
    val dismissThresholdPx = with(density) { DISMISS_THRESHOLD.toPx() }

    // ---- V2.122：expandable —— 把手上下拖 = 半屏 ↔ 全屏两档 ----
    val screenHeightPx = with(density) { LocalConfiguration.current.screenHeightDp.dp.toPx() }
    val halfHeightPx = screenHeightPx * HALF_SHEET_FRACTION
    val fullHeightPx = screenHeightPx * EXPANDED_SHEET_FRACTION
    // 当前最大高度（px）—— 拖拽时 snapTo、松手 animateTo 吸附。
    // ⚠️ 只在下方的 Modifier.layout 的 **measure 阶段** 读 → 拖动每帧只重新布局，不重组内容
    //    （BasicTextField 这种重内容不会被每帧重组拖卡）。
    val sheetHeight = remember(screenHeightPx) { Animatable(halfHeightPx) }

    // 旧行为：整块面板往下拖（只允许向下）→ 超阈值关闭，否则回弹。
    val dismissOnlyDrag = Modifier.pointerInput(Unit) {
        detectVerticalDragGestures(
            onDragEnd = {
                if (dragOffset.value > dismissThresholdPx) {
                    onDismiss()
                } else {
                    scope.launch { dragOffset.animateTo(0f, tween(250)) }
                }
            },
            onDragCancel = {
                scope.launch { dragOffset.animateTo(0f, tween(250)) }
            },
            onVerticalDrag = { _, delta ->
                scope.launch {
                    dragOffset.snapTo((dragOffset.value + delta).coerceAtLeast(0f))
                }
            },
        )
    }

    // V2.122（expandable）：把手区拖动 —— 上拉变高（至全屏）；下拉先缩回半屏，过了半屏再往下才拖出关闭。
    val expandDrag = Modifier.pointerInput(screenHeightPx) {
        detectVerticalDragGestures(
            onDragEnd = {
                scope.launch {
                    if (dragOffset.value > dismissThresholdPx) {
                        onDismiss()
                    } else {
                        val mid = (halfHeightPx + fullHeightPx) / 2f
                        val target = if (sheetHeight.value > mid) fullHeightPx else halfHeightPx
                        // 高度与位移同时回位（并发 · 各自挂起等帧）
                        launch { sheetHeight.animateTo(target, tween(EXPAND_SETTLE_MS)) }
                        dragOffset.animateTo(0f, tween(250))
                    }
                }
            },
            onDragCancel = {
                scope.launch {
                    val mid = (halfHeightPx + fullHeightPx) / 2f
                    val target = if (sheetHeight.value > mid) fullHeightPx else halfHeightPx
                    launch { sheetHeight.animateTo(target, tween(EXPAND_SETTLE_MS)) }
                    dragOffset.animateTo(0f, tween(250))
                }
            },
            onVerticalDrag = { _, delta ->
                scope.launch {
                    // 向上拖（delta < 0）→ 变高；向下拖 → 变矮
                    val next = sheetHeight.value - delta
                    if (next >= halfHeightPx) {
                        sheetHeight.snapTo(next.coerceAtMost(fullHeightPx))
                        if (dragOffset.value > 0f) dragOffset.snapTo(0f)
                    } else {
                        // 已到半屏 → 多出来的向下位移转为「拖出关闭」（原逻辑）
                        sheetHeight.snapTo(halfHeightPx)
                        dragOffset.snapTo(dragOffset.value + (halfHeightPx - next))
                    }
                }
            },
        )
    }

    // ⚠️ **返回键关闭** —— 与 M3 `ModalBottomSheet` 的交互模型一致（D35 只管视觉层）。
    BackHandler(onBack = onDismiss)

    // 宿主的进退场进度（V2.97 · 来自 {@link LocalSheetProgress}）：null = 无宿主 → 静止展开
    val hostProgress = LocalSheetProgress.current
    // 遮罩色：背景已被虚化（API 31+ 且由宿主驱动）时减淡
    val scrim = sheetScrimColor()

    Box(
        modifier = modifier
            .fillMaxSize()
            // ⚠️ 键盘弹出时整块面板跟着顶上去（「记一条」半屏带输入框）
            .imePadding()
            // ⚠️ **点外面 = 关闭**（原型 `.scrim{...onclick="closeSheet()"}`）。
            .clickable(onClick = onDismiss),
    ) {
        // ---- 遮罩层（独立一层）----
        // ⚠️ **原地淡入淡出**（V2.96）—— 此前遮罩是根 Box 的 background，被宿主的
        //    slide 动画一起带着上下滑：按返回时整块灰幕跟着面板往下走（用户反馈
        //    「灰色背景跟着一起消失，很别扭」）。现在只有面板位移，遮罩只变 alpha。
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = hostProgress?.value ?: 1f }
                .background(scrim),
        )
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                // V2.122：expandable → 最大高度由 sheetHeight 在 **measure 阶段** 限制
                //   （Modifier.layout 里读 State = 只触发重新布局，不重组内容）；
                //   否则 = 旧行为（heightIn(max = 屏幕 62%)）。
                .then(
                    if (expandable) {
                        Modifier.layout { measurable, constraints ->
                            val maxH = minOf(constraints.maxHeight, sheetHeight.value.roundToInt())
                            val placeable = measurable.measure(constraints.copy(maxHeight = maxH))
                            layout(placeable.width, placeable.height) { placeable.placeRelative(0, 0) }
                        }
                    } else {
                        Modifier.heightIn(max = maxSheetHeight)
                    },
                )
                .clip(RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet))
                // ⚠️ **实底**（V2.82）：`surfaceRaise` 是叠层提亮色（深色 6% 白 / 浅色 72% 白）——
                //    当半屏底会透出底下的屏幕和底栏图标（实测：底栏图标叠在「保存」下面）。
                //    用 `overlaySheet`（不透明）+ 顶缘细玻璃边。
                .background(p.overlaySheet)
                .border(
                    width = 1.dp,
                    color = p.glassHair,
                    shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
                )
                // ⚠️ 半屏内容要避让系统导航栏 —— 弹层从屏幕底边升起，
                //    最下面一排 chip / 列表项不加的话会被三键导航盖住。
                .navigationBarsPadding()
                .graphicsLayer {
                    // ⚠️ **位移用 `translationY`** —— 不改 layout（否则内容每帧重新测量 → 卡顿）。
                    // 进退场：进度 0 → 1 从屏底滑上来（自身高度 = 完全藏在屏底之下）；
                    // 无宿主（null）只剩拖拽位移，静止展开。
                    val shown = hostProgress?.value ?: 1f
                    translationY = dragOffset.value + (1f - shown) * size.height
                }
                // V2.122：expandable 时拖拽只认把手区（见下面的把手 Box）—— 不抢内容里的滚动 / 选字。
                .then(if (expandable) Modifier else dismissOnlyDrag)
                .clickable(enabled = false) {},
        ) {
            // ---- 拖拽把手 ----
            // V2.122：expandable → 整行（含上下 padding）都是拖拽热区 · 上拉放大 / 下拉缩回 / 拖出关闭
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (expandable) expandDrag else Modifier)
                    .padding(top = Space.xs, bottom = Space.lg),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .width(Sheet.grabWidth)
                        .height(4.dp)
                        .clip(RoundedCornerShape(percent = 50))
                        .background(p.edgePill),
                )
            }
            if (title != null) {
                Text(
                    text = title,
                    // ⚠️ **衬线标题**（方案 C 档 `.sheet .st{font-family:衬线}`）。
                    style = ZNoteType.Title,
                    color = p.textPrimary,
                    modifier = Modifier.padding(horizontal = Space.xl),
                )
            }
            if (description != null) {
                Spacer(Modifier.height(Space.xs))
                Text(
                    text = description,
                    style = ZNoteType.BodySmall,
                    color = p.textSecondary,
                    modifier = Modifier.padding(horizontal = Space.xl),
                )
            }
            Spacer(Modifier.height(Space.md))
            // ⚠️ **weight(1f, fill = false)** —— 仍是加权子项（高度约束有界，里面的
            //    `verticalScroll` / `LazyColumn` 拿到有界高度，不会崩）；
            //    但 fill = false → **不强制撑满**剩余空间，短内容（chips / 菜单 / 三行按钮）
            //    面板高度跟着内容走（V2.67：此前 fillMaxHeight 固定 62% → 下方大片空白）。
            //    内容本身仍是**顶部对齐**（`Box` 默认 `TopStart`）。
            Box(modifier = Modifier.fillMaxWidth().weight(1f, fill = false)) { content() }
            Spacer(Modifier.height(Sheet.bottomPadding))
        }
    }
}

/** 下滑关闭的阈值 —— 手指下移超过这么多才关闭。 */
private val DISMISS_THRESHOLD = 64.dp

/** 半屏默认高度 = 屏高的这个比例（V2.122 抽成常量 · 原来写死 `0.62`）。 */
private const val HALF_SHEET_FRACTION = 0.62f

/** 把手拉到顶时的高度 = 屏高的这个比例（留 8% 给状态栏 / 顶部呼吸）。 */
private const val EXPANDED_SHEET_FRACTION = 0.92f

/** 把手松手后吸附到档位的时长（ms）。 */
private const val EXPAND_SETTLE_MS = 260
