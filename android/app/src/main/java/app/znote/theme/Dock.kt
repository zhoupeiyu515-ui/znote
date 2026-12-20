package app.znote.theme

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ExperimentalGraphicsApi
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

// ---------------------------------------------------------------- 自适应缩放

/**
 * 定案画布的逻辑宽度 —— 对应 `prototype/architecture.html` 的 `--dev-w: 412px`。
 * 定案里所有尺寸（药丸 68 / 按键 70 / 凹口 42×32 / 图标 28·26）都是在这个宽度下量的。
 *
 * ⚠️ 这些数字的**唯一数据源是 `docs/design-tokens.json`**（`Dock.*` 尺寸段）——
 * HTML 设计稿的同名数值由 `tools/gen_html_css.py` 从同一份 JSON 生成，
 * 三处（JSON / Kotlin / HTML）由 `core-cli/tests/tokens.rs` 断言一致。
 */
private const val DOCK_BASE_WIDTH_DP = 412f

/**
 * 底栏几何缩放 —— 按**当前屏幕宽度**相对定案画布（412dp）等比缩放。
 *
 * ## 为什么需要
 *
 * 定案是在 412dp 宽的手机画布上做的，而主流安卓机的逻辑宽度跨度很大：
 * 360dp（1080@480 —— 本机实测就是这个）/ 393dp / 411dp / 412dp，折叠屏更宽。
 * 把 412dp 下的绝对 dp 直接铺到 360dp 屏上，中央键会占到 **70/360 ≈ 19% 屏宽**，
 * 观感「又黑又大」，两侧 tab 反而被衬托得更小 —— 真机反馈的失衡就是这么来的。
 *
 * ## 为什么只缩几何、不缩图标
 *
 * 几何（药丸高 / 按键直径 / 凹口）是**结构性**的，跟随屏宽才协调；
 * 图标低于 24dp 就辨不清，属于**可读性下限**，不能跟着一起缩。
 *
 * ## 为什么有上下限
 *
 * `0.86` 保底（再小药丸都要被压扁），`1.12` 封顶（平板/折叠屏上无限放大很怪）。
 */
@Composable
private fun dockScale(): Float =
    (LocalConfiguration.current.screenWidthDp / DOCK_BASE_WIDTH_DP).coerceIn(0.86f, 1.12f)

/**
 * 底部悬浮栏（Dock）—— **D35**，几何照参考图。
 *
 * ## 几何（来自参考图定稿，见 `prototype/architecture.html` 方案 A）
 *
 * - 药丸高 **68dp**、圆角 **24dp**（**小于高度一半 34dp** → 切角胶囊，非完全胶囊）
 * - 中央圆形按钮直径 **70dp**，**上探 26dp**（球底沉进药丸 44dp）
 * - 药丸顶边被按钮压出**马鞍凹口**：半宽 **42dp**、深 **32dp**
 * - 药丸左右各留 **16dp**、离底 **8dp**
 * - 4 个 tab 分 **2 + 2**（中间缺口 = 凹口全宽 84dp）
 *
 * ## 三条别改错的地方
 *
 * 1. **轮廓必须用 path 一次画完整形状**（药丸 + 凹口），描边会顺着凹口弧线走。
 *    **不要用 mask 挖洞** —— mask 的切边是硬边 + 锯齿，1.25× 缩放下会出现明显锯齿环。
 * 2. **凹口两端必须是贝塞尔 S 曲线，不能是椭圆弧** —— 椭圆弧以斜角撞上顶边，
 *    交点处切线不连续 → **肉眼可见的尖角**。S 曲线两端切线水平 → 天然无缝。
 *    曲线深度 32dp < 球底 44dp，多出来的部分被球挡住，**不会露出背景月牙**。
 * 3. **药丸必须不透明** —— 半透明会让背后条目透上来、tab 标签直接糊掉。
 */
@Composable
fun ZNoteDock(
    tabs: List<DockTab>,
    selectedIndex: Int,
    modifier: Modifier = Modifier,
    onTabSelect: (Int) -> Unit,
    onCapture: () -> Unit,
) {
    val p = LocalZNotePalette.current
    // 几何按屏宽自适应（图标不缩）—— 理由见 dockScale 的注释
    val scale = dockScale()
    val fabSize = Dock.fabDiameter * scale
    val fabLift = Dock.fabLift * scale
    val notchHalf = Dock.notchHalfWidth * scale
    val notchDepth = Dock.notchDepth * scale
    val cornerRadius = Dock.pillRadius * scale

    Box(modifier = modifier.fillMaxWidth()) {
        // ---- 药丸（不透明 + 1px 描边）----
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(Dock.height),
        ) {
            val path = dockPath(
                width = size.width,
                height = size.height,
                notchHalf = notchHalf.toPx(),
                notchDepth = notchDepth.toPx(),
                cornerRadius = cornerRadius.toPx(),
            )
            drawPath(path = path, color = p.dockPill)
            drawPath(
                path = path,
                color = p.dockPillLine,
                style = Stroke(width = 1.dp.toPx()),
            )
        }

        // ---- 4 个 tab（2 + 2）----
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(Dock.height)
                .padding(horizontal = Dock.tabPadding),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            tabs.forEachIndexed { index, tab ->
                if (index == tabs.size / 2) {
                    // 中间缺口 —— 与凹口同宽，tab 标签不会压到按钮上
                    Spacer(Modifier.width(notchHalf * 2))
                }
                val active = index == selectedIndex
                val tint = if (active) p.brandCyan else p.textSecondary
                // ⚠️ **不要 Material 默认 ripple**（V2.82）—— 它会在整块矩形 tab 格上画一个
                //    「正方形高亮块」（实测截图：点「今日」出现一块方形灰底），与圆角药丸语言不合。
                //    改成：点击无涟漪，按压时整格轻微收缩（0.94）+ 选中靠青 / 圆点。
                val interaction = remember { MutableInteractionSource() }
                val pressed by interaction.collectIsPressedAsState()
                val pressScale by animateFloatAsState(
                    targetValue = if (pressed) 0.94f else 1f,
                    animationSpec = tween(durationMillis = 90),
                    label = "dockTabPressScale",
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .graphicsLayer {
                            scaleX = pressScale
                            scaleY = pressScale
                        }
                        .clickable(
                            interactionSource = interaction,
                            indication = null,
                            onClickLabel = tab.label,
                            onClick = { onTabSelect(index) },
                        ),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    DockIcon(
                        tab = tab,
                        tint = tint,
                        // ⚠️ 这里是**24 视口单位**的线宽（不是最终 dp）：
                        //    DockIcon 会把 24 单位整体缩放到画布尺寸，所以 1.4 在
                        //    28dp 画布上约 1.63dp —— 与 `dockMetrics.tabIconStroke*` 同值。
                        // V2.79：1.7/2.0 → 1.4/1.4。1.98dp 的线对 11sp 标签太粗（视觉上「图标比文字重一倍」），
                        //    且选中加粗到 2.33dp 会糊细节；选中态只靠青 + 圆点，不再改线宽。
                        strokeWidth = 1.4.dp,
                        size = Dock.tabIconSize,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = tab.label,
                        // ⚠️ 字号必须压下来：`ZNoteType.Label` 是 12sp + 0.18em 字距，
                        //    在 68dp 高的药丸里文字比图标还抢眼 → 图标显得小（真机反馈）。
                        //    定案 `.docktabs a{font-size:10.5px}`；这里取 11sp + 0.10em，
                        //    让图标重新成为视觉主体。
                        style = ZNoteType.Label.copy(
                            fontSize = Dock.tabLabelSize.value.sp,
                            letterSpacing = 0.10.em,
                        ),
                        color = tint,
                        // ⚠️ 强制单行 —— 「待整理」3 个字在窄格里曾折成两行，
                        //    把该列顶高，Row 的 CenterVertically 让四个图标高低不齐。
                        maxLines = 1,
                        softWrap = false,
                    )
                    Spacer(Modifier.height(3.dp))
                    // 选中圆点 —— 始终占位（不选时全透明），避免切换 tab 时文字上下跳
                    Box(
                        modifier = Modifier
                            .size(Dock.tabDotSize)
                            .clip(CircleShape)
                            .background(if (active) p.brandCyan else Color.Transparent),
                    )
                }
            }
        }

        // ---- 中央按钮（圆心落在药丸顶边线上）----
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .offset(y = -fabLift)
                .size(fabSize)
                // 定案 `box-shadow: 0 6px 16px rgba(24,28,36,.26)` ——
                // 少了阴影，深色圆和白色药丸直接贴在一起，观感就是「一块黑饼」。
                .shadow(elevation = 9.dp, shape = CircleShape, clip = false)
                .clip(CircleShape)
                .background(
                    Brush.verticalGradient(listOf(p.dockFabTop, p.dockFabBottom)),
                )
                .border(1.dp, p.dockFabLine, CircleShape)
                // ⚠️ **必须有可读名称**（V2.74 走查 P1）—— 中央键是全 App 最高频入口，
                //    但屏上只有一个加号图形：TalkBack 读不出来，自动化也定位不到
                //    （uiautomator dump 里这个节点没有任何文本 / content-desc）。
                //    `onClickLabel` 给读屏的「点它会怎样」，`contentDescription` 给「它是什么」。
                .clickable(onClickLabel = "记一条", onClick = onCapture)
                .semantics { contentDescription = "记一条" },
            contentAlignment = Alignment.Center,
        ) {
            // 顶部内高光 —— 定案 `inset 0 1px 0 rgba(255,255,255,.16)` 的等价画法。
            // 纯两端渐变是线性的，缺这道高光就没有「凸起」的体积感。
            Canvas(Modifier.matchParentSize()) {
                drawCircle(
                    brush = Brush.verticalGradient(
                        0f to Color.White.copy(alpha = 0.18f),
                        0.18f to Color.Transparent,
                        1f to Color.Transparent,
                    ),
                )
            }
            DockIcon(
                tab = DockTab.Capture,
                tint = p.dockFabInk,
                // 定案 `.dockfab svg{fill:none;stroke-width:2.2}` —— **描边，不是实心填充**。
                // 24dp 实心剪贴板在真机上会糊成一团（用户反馈「看不清是什么」）。
                // V2.79：2.2 → 2.0（跟 tab 图标一起收细，2.38dp 的加号在大圆里偏莽）。
                strokeWidth = 2.0.dp,
                size = Dock.fabIconSize,
            )
        }
    }
}

/** 底栏 tab —— 四个固定入口 + 中间的捕获按钮。 */
enum class DockTab(val label: String) {
    /** 今日 —— 唤醒队列出口。 */
    Today("今日"),

    /**
     * 全部 —— S04 视图页（底栏第 3 格 · v1.3）。
     *
     * 图标用定案的**三条横线**（`ALL_ICON`，`architecture.html:622`）—— 列表语义。
     * 曾误用时间线轨图标，与定案不符，已纠正。
     */
    All("全部"),

    /** 待整理 —— 捕获落点（S29 · v1.3）。 */
    Inbox("待整理"),

    /** 我的 —— 设置 / 回收站 / 类型管理。 */
    Me("我的"),

    /** 捕获 —— 中央按钮（无标签）。 */
    Capture(""),
}

// （原 `CaptureFab` 已删除：Dock 落地后它再无调用点，且是第二套 FAB 实现
//   （56dp + 剪贴板实心图标），与 Dock 中央键数值/图形都不同 —— 留着只会让
//   下一次改样式的人改错地方。）

/**
 * 药丸轮廓 —— 药丸 + 马鞍凹口，一次画完整形状。
 *
 * ⚠️ **凹口两端必须用贝塞尔 S 曲线**：椭圆弧/圆弧与水平顶边相交时，
 * 交点处的切线不连续 → 屏幕上就是两个尖角。S 曲线的四个接点
 * （左入、凹底、右出、回到顶边）切线**全部水平** → 数学上不可能出现尖角。
 *
 * 凹口深度（32dp）小于球底（44dp），曲线下缘被圆形按钮盖住 → 不露背景月牙。
 *
 * @param cornerRadius 药丸圆角（`Dock.pillRadius` = 24dp）。
 *   **不强制等于高度一半** —— 24 < 34（高的一半）→ **切角胶囊**，不是完全胶囊。
 */
private fun dockPath(
    width: Float,
    height: Float,
    notchHalf: Float,
    notchDepth: Float,
    cornerRadius: Float,
): Path {
    val r = cornerRadius.coerceAtMost(height / 2f)
    val cx = width / 2f
    // 控制点比例照 `prototype/architecture.html` 的方案 A 实测（15/49、20/49）
    val c1 = notchHalf * 0.306f
    val c2 = notchHalf * 0.408f
    return Path().apply {
        moveTo(0f, r)
        // 左上圆角
        arcTo(Rect(0f, 0f, r * 2, r * 2), 180f, 90f, false)
        // 顶边 → 凹口起点
        lineTo(cx - notchHalf, 0f)
        // 凹口左半：起点切线水平
        cubicTo(cx - notchHalf + c1, 0f, cx - c2, notchDepth, cx, notchDepth)
        // 凹口右半：终点切线水平
        cubicTo(cx + c2, notchDepth, cx + notchHalf - c1, 0f, cx + notchHalf, 0f)
        // 顶边 → 右上圆角
        lineTo(width - r, 0f)
        arcTo(Rect(width - r * 2, 0f, width, r * 2), 270f, 90f, false)
        // 右下圆角
        lineTo(width, height - r)
        arcTo(Rect(width - r * 2, height - r * 2, width, height), 0f, 90f, false)
        // 左下圆角
        lineTo(r, height)
        arcTo(Rect(0f, height - r * 2, r * 2, height), 90f, 90f, false)
        close()
    }
}

/**
 * 底栏图标 —— 描边风格（原型 dir-16 的 24×24 stroke 图标）。
 *
 * `strokeWidth = null` 表示**实心**（仅个别场景需要；底栏与中央键一律走描边）。
 */
@Composable
private fun DockIcon(
    tab: DockTab,
    tint: Color,
    strokeWidth: androidx.compose.ui.unit.Dp?,
    size: androidx.compose.ui.unit.Dp = Dock.tabIconSize,
) {
    Canvas(modifier = Modifier.size(size)) {
        // ⚠️ **必须缩放坐标系**（真机定位出来的坑）：
        //    下面所有路径坐标都是按 **24×24 视口**写的（与定案 SVG 的
        //    `viewBox="0 0 24 24"` 完全对应）。一旦画布尺寸 != 24dp 就必须
        //    把 24 单位映射到整个画布，否则会出现两个症状：
        //      ① 图形仍按 24 单位的绝对长度绘制 → 画布变大它也不会变大；
        //      ② 路径从 (0,0) 开始画 → 整体贴左上角，看着就像「偏了」。
        //    真机实测症状正是：FAB 加号明显偏向左上、四个 tab 图标偏小。
        val s = this.size.minDimension / 24f
        scale(scaleX = s, scaleY = s, pivot = Offset.Zero) {
            when (tab) {
                DockTab.Today -> drawStrokeIcon(TODAY_ICON, tint, strokeWidth)
                // ⚠️ 定案「全部」是**三条横线**（列表语义），不是时间线轨 ——
                //    之前误用了 TIMELINE_ICON，与 `prototype/architecture.html:622` 不符。
                DockTab.All -> drawStrokeIcon(ALL_ICON, tint, strokeWidth)
                DockTab.Inbox -> drawStrokeIcon(INBOX_ICON, tint, strokeWidth)
                DockTab.Me -> drawStrokeIcon(ME_ICON, tint, strokeWidth)
                // ⚠️ 定案中央键是**加号**（`architecture.html:626` 的 `M12 5v14M5 12h14`），
                //    之前画成了剪贴板 → 真机上「看不出是什么」。
                DockTab.Capture -> drawStrokeIcon(PLUS_ICON, tint, strokeWidth)
            }
        }
    }
}

private fun DrawScope.drawStrokeIcon(d: String, tint: Color, strokeWidth: androidx.compose.ui.unit.Dp?) {
    val path = svgPath(d)
    if (strokeWidth == null) {
        // 实心：evenodd 让内部横线被"挖掉"（SVG fill-rule="evenodd" 的等价物）
        path.fillType = PathFillType.EvenOdd
        drawPath(path = path, color = tint, style = Fill)
    } else {
        drawPath(
            path = path,
            color = tint,
            style = Stroke(
                width = strokeWidth.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
            ),
        )
    }
}

// （原 `drawInboxIcon` 已删除：改用定案原 path `INBOX_ICON` 走通用 drawStrokeIcon，
//   不再维护一套自定义坐标 —— 两套坐标必然漂移。）

// （原 `drawMeIcon` 已删除：V2.66 把「我的」的 head+肩 并进 `ME_ICON` 常量，
//   和其它三个 tab 图标同走 drawStrokeIcon —— 不再单独一套坐标。）

// （原 `drawCaptureIcon` 已删除：中央键回归定案的**加号描边**图标，
//   走通用的 drawStrokeIcon 即可，不再需要单独的实心绘制函数。）

@OptIn(ExperimentalGraphicsApi::class)
private fun svgPath(d: String): Path = PathParser().parsePathString(d).toPath()

// ---- 24×24 图标路径 ----
// 【V2.78 · 图标语言统一】4 个 tab 图标改用 **Lucide**（ISC 许可 · 24 栅格 / 2px 线宽的
// 业界成熟图标集）的 path —— 同一套圆角语言、同一光学尺寸（都占 3→21 / 2→22 的标准盒），
// 四个图标剪影互不相似：日历 / 收件托盘 / 叠层 / 人形。不再手搓 path。

/** 「今日」图标 —— Lucide `calendar`：圆角日历 + 顶栏 + 两个挂耳。 */
private const val TODAY_ICON =
    "M5 4h14a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2z " +
        "M16 2v4M8 2v4M3 10h18"

/** 捕获键图标 —— **加号**（定案 `architecture.html:626`：`M12 5v14M5 12h14`）。 */
private const val PLUS_ICON = "M12 5v14M5 12h14"

/** 「全部」图标 —— Lucide `layout-grid`（2×2 四宫格 = 所有条目）。
 *  ⚠️ 试过 `layers`（三层叠片）：28dp 下三层缝会被 stroke 吃掉 → 糊成一团，弃用。 */
private const val ALL_ICON =
    "M4 3h5a1 1 0 0 1 1 1v5a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1z " +
        "M15 3h5a1 1 0 0 1 1 1v5a1 1 0 0 1-1 1h-5a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1z " +
        "M15 14h5a1 1 0 0 1 1 1v5a1 1 0 0 1-1 1h-5a1 1 0 0 1-1-1v-5a1 1 0 0 1 1-1z " +
        "M4 14h5a1 1 0 0 1 1 1v5a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1v-5a1 1 0 0 1 1-1z"

/** 「待整理」图标 —— Lucide `inbox`（收件托盘：开口 + 中间凹槽）。 */
private const val INBOX_ICON =
    "M22 12h-6l-2 3h-4l-2-3H2 " +
        "M5.45 5.11 2 12v6a2 2 0 0 0 2 2h16a2 2 0 0 0 2-2v-6l-3.45-6.89A2 2 0 0 0 16.76 4H7.24a2 2 0 0 0-1.79 1.11z"

/** 「我的」图标 —— Lucide `user`：头（圆 r4）+ 肩（开口肩线）。 */
private const val ME_ICON =
    "M19 21v-2a4 4 0 0 0-4-4H9a4 4 0 0 0-4 4v2 " +
        "M12 3a4 4 0 1 1 0 8a4 4 0 1 1 0-8"
