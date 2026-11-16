package app.znote.theme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.unit.dp

/**
 * 底部悬浮栏（Dock）—— **D35**，几何照参考图。
 *
 * ## 几何（来自参考图定稿，见 `prototype/architecture.html` 方案 A）
 *
 * - 药丸高 **68dp**、圆角 **34dp**（= 一半高，完全胶囊）
 * - 中央圆形按钮直径 **70dp**，**上探 26dp**（球底沉进药丸 44dp）
 * - 药丸顶边被按钮压出**马鞍凹口**：半宽 **42dp**、深 **32dp**
 * - 药丸左右各留 **35dp**、离底 **16dp**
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
                notchHalf = Dock.notchHalfWidth.toPx(),
                notchDepth = Dock.notchDepth.toPx(),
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
                .padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            tabs.forEachIndexed { index, tab ->
                if (index == tabs.size / 2) {
                    // 中间缺口 —— 与凹口同宽，tab 标签不会压到按钮上
                    Spacer(Modifier.width(Dock.notchHalfWidth * 2))
                }
                val active = index == selectedIndex
                val tint = if (active) p.brandCyan else p.textSecondary
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable { onTabSelect(index) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    DockIcon(
                        tab = tab,
                        tint = tint,
                        strokeWidth = if (active) 2.1.dp else 1.7.dp,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = tab.label,
                        style = ZNoteType.Label,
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
                            .size(3.dp)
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
                .offset(y = -Dock.fabLift)
                .size(Dock.fabDiameter)
                .clip(CircleShape)
                .background(
                    Brush.verticalGradient(listOf(p.dockFabTop, p.dockFabBottom)),
                )
                .border(1.dp, p.dockFabLine, CircleShape)
                .clickable(onClick = onCapture),
            contentAlignment = Alignment.Center,
        ) {
            DockIcon(
                tab = DockTab.Capture,
                tint = p.dockFabInk,
                strokeWidth = null,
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
     * ⚠️ 图标暂沿用时间线轨（`TIMELINE_ICON`）：语义最接近（列表/轨迹），
     *    不自造图形；「全部」的专用图标待设计侧给出后替换。
     */
    All("全部"),

    /** 待整理 —— 捕获落点（S29 · v1.3）。 */
    Inbox("待整理"),

    /** 我的 —— 设置 / 回收站 / 类型管理。 */
    Me("我的"),

    /** 捕获 —— 中央按钮（无标签）。 */
    Capture(""),
}

/**
 * 悬浮捕获按钮 —— **App 内的捕获入口（P0）**。
 *
 * 视觉与 Dock 的中央按钮**完全一致**（实心圆 + 琥珀渐变 + 剪贴板图标），
 * 但独立悬浮 —— 因为 Dock 的 4 个 tab 对应的屏幕阶段 B 才落地，
 * 而**"App 内能记一条"是 P0 功能，不能等**。
 */
@Composable
fun CaptureFab(
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val p = LocalZNotePalette.current
    Box(
        modifier = modifier
            .size(56.dp)
            .shadow(
                elevation = 12.dp,
                shape = CircleShape,
                ambientColor = p.shadowLevel3,
                spotColor = p.shadowLevel4,
            )
            .clip(CircleShape)
            .background(Brush.verticalGradient(listOf(p.dockFabTop, p.dockFabBottom)))
            .border(1.dp, p.dockFabLine, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(24.dp)) {
            drawCaptureIcon(p.dockFabInk)
        }
    }
}

/**
 * 药丸轮廓 —— 药丸 + 马鞍凹口，一次画完整形状。
 *
 * ⚠️ **凹口两端必须用贝塞尔 S 曲线**：椭圆弧/圆弧与水平顶边相交时，
 * 交点处的切线不连续 → 屏幕上就是两个尖角。S 曲线的四个接点
 * （左入、凹底、右出、回到顶边）切线**全部水平** → 数学上不可能出现尖角。
 *
 * 凹口深度（32dp）小于球底（44dp），曲线下缘被圆形按钮盖住 → 不露背景月牙。
 */
private fun dockPath(
    width: Float,
    height: Float,
    notchHalf: Float,
    notchDepth: Float,
): Path {
    val r = height / 2f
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
 * `strokeWidth = null` 表示**实心**（中央按钮的剪贴板图标 —— 描边小图标在 24px 下辨识度不够）。
 */
@Composable
private fun DockIcon(
    tab: DockTab,
    tint: Color,
    strokeWidth: androidx.compose.ui.unit.Dp?,
) {
    Canvas(modifier = Modifier.size(24.dp)) {
        when (tab) {
            DockTab.Today -> drawStrokeIcon(TODAY_ICON, tint, strokeWidth)
            DockTab.All -> drawStrokeIcon(TIMELINE_ICON, tint, strokeWidth)
            DockTab.Inbox -> drawInboxIcon(tint, strokeWidth)
            DockTab.Me -> drawMeIcon(tint, strokeWidth)
            DockTab.Capture -> drawCaptureIcon(tint)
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

/** 「待整理」图标 —— 收件箱（梯形箱体 + 内凹托盘）。 */
private fun DrawScope.drawInboxIcon(tint: Color, strokeWidth: androidx.compose.ui.unit.Dp?) {
    val style = if (strokeWidth == null) {
        Fill
    } else {
        Stroke(width = strokeWidth.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
    }
    val box = Path().apply {
        moveTo(3.5f, 4.5f)
        lineTo(20.5f, 4.5f)
        lineTo(20.5f, 14.5f)
        lineTo(16.5f, 19.5f)
        lineTo(7.5f, 19.5f)
        lineTo(3.5f, 14.5f)
        close()
    }
    val tray = Path().apply {
        moveTo(3.5f, 13.5f)
        lineTo(9f, 13.5f)
        lineTo(10.5f, 16f)
        lineTo(13.5f, 16f)
        lineTo(15f, 13.5f)
        lineTo(20.5f, 13.5f)
    }
    drawPath(path = box, color = tint, style = style)
    drawPath(path = tray, color = tint, style = style)
}

/** 「我的」图标 —— 头 + 肩。 */
private fun DrawScope.drawMeIcon(tint: Color, strokeWidth: androidx.compose.ui.unit.Dp?) {
    val head = Path().apply { addOval(Rect(8.4f, 4.4f, 15.6f, 11.6f)) }
    val shoulders = svgPath("M4.8 20.5c.6-4 3.5-6.4 7.2-6.4s6.6 2.4 7.2 6.4")
    val style = if (strokeWidth == null) {
        Fill
    } else {
        Stroke(width = strokeWidth.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
    }
    drawPath(path = head, color = tint, style = style)
    drawPath(path = shoulders, color = tint, style = style)
}

/** 捕获按钮图标 —— 实心剪贴板（内部横线用 evenodd 挖出）。 */
private fun DrawScope.drawCaptureIcon(tint: Color) {
    val path = svgPath(CAPTURE_ICON)
    path.fillType = PathFillType.EvenOdd
    drawPath(path = path, color = tint, style = Fill)
}

@OptIn(ExperimentalGraphicsApi::class)
private fun svgPath(d: String): Path = PathParser().parsePathString(d).toPath()

// ---- 24×24 图标路径（与 design-demos/dir-16.html 一致）----
private const val TODAY_ICON =
    "M4 6.5h16v13a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2z " +
        "M4 10.5h16M8.5 3.5v4M15.5 3.5v4"

private const val TIMELINE_ICON =
    "M6 4h12l-1.4 16.4a2 2 0 0 1-2 1.9H9.4a2 2 0 0 1-2-1.9z " +
        "M10 10h4M10 14h4"

private const val CAPTURE_ICON =
    "M9 4.5V3.75A1.25 1.25 0 0 1 10.25 2.5h3.5A1.25 1.25 0 0 1 15 3.75V4.5h1.25" +
        "A1.75 1.75 0 0 1 18 6.25v12.5A1.75 1.75 0 0 1 16.25 20.5H7.75A1.75 1.75 0 0 1 6 18.75" +
        "V6.25A1.75 1.75 0 0 1 7.75 4.5H9zM8.25 9.5h7.5v1.8h-7.5zM8.25 13.4h5v1.8h-5z"
