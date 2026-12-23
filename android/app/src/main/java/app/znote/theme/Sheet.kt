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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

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
    content: @Composable () -> Unit,
) {
    val p = LocalZNotePalette.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    // 最大高度 = 屏幕的 62%（原型的 max-height:62%）—— 用 **heightIn(max)** 让内容自适应：
    // 此前是 fillMaxHeight(0.62f) 固定占满 → 「更多」「调整顺序」这种三行弹层下面一大片空白（V2.67）
    val maxSheetHeight = (LocalConfiguration.current.screenHeightDp * 0.62f).dp

    // 拖拽位移 —— Animatable：松手后能**动画回弹**（旧实现 dragOffset = 0f 是瞬跳回去）
    val dragOffset = remember { Animatable(0f) }
    val dismissThresholdPx = with(density) { DISMISS_THRESHOLD.toPx() }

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
                .heightIn(max = maxSheetHeight)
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
                .pointerInput(Unit) {
                    detectVerticalDragGestures(
                        onDragEnd = {
                            // ⚠️ **超过阈值才关** —— 否则轻微抖动就把面板关了。
                            if (dragOffset.value > dismissThresholdPx) {
                                onDismiss()
                            } else {
                                // 回弹动画（旧实现直接置 0 = 瞬跳，与 KDoc 说的「动画回弹」不符；V2.67）
                                scope.launch { dragOffset.animateTo(0f, tween(250)) }
                            }
                        },
                        onDragCancel = {
                            scope.launch { dragOffset.animateTo(0f, tween(250)) }
                        },
                        onVerticalDrag = { _, delta ->
                            // ⚠️ **只允许往下拖** —— 往上拖会露出面板后面的内容（视觉上像穿透）。
                            scope.launch {
                                dragOffset.snapTo((dragOffset.value + delta).coerceAtLeast(0f))
                            }
                        },
                    )
                }
                .clickable(enabled = false) {},
        ) {
            // ---- 拖拽把手 ----
            Box(
                modifier = Modifier
                    .fillMaxWidth()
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
