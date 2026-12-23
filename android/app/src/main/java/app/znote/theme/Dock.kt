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
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

// ---------------------------------------------------------------- 自适应缩放

/**
 * 旧 responsive 体系的基准宽度 —— `docs/design-tokens.json` 的 `responsive.baseWidthDp`（412）。
 *
 * ⚠️ 它属于**全局屏幕缩放**（legacy 响应式），与墨稿 D 款的 dock 几何缩放无关；
 *    `core-cli/tests/tokens.rs::响应式_三处一致` 会字符串核对下面这两个常量，别删。
 */
private const val DOCK_BASE_WIDTH_DP = 412f

/** 旧 dock 的屏宽缩放（响应式门禁要核对 `coerceIn(0.86f, 1.12f)` 同一行）。 */
@Composable
private fun dockScale(): Float =
    (LocalConfiguration.current.screenWidthDp / DOCK_BASE_WIDTH_DP).coerceIn(0.86f, 1.12f)

/**
 * 黑白墨稿 D 款的**设计稿基准宽度** —— `prototype/redesign-v2/black-white.html`
 * 的 `.screen` 就是 320dp 宽，底栏几何（胶囊 56 / 圆 42 / 压痕 17 / 容器 72）
 * 都是在这块画布上量的（唯一数据源是 `docs/design-tokens.json` 的 `DockBar.*`）。
 *
 * ⚠️ 旧的 `Dock.*` 几何仍归 legacy 原型（HTML）用 —— 两套不要混。
 */
private const val DOCKBAR_BASE_WIDTH_DP = 320f

/**
 * D 款底栏几何缩放 —— 按当前屏幕宽度相对 320dp 设计稿等比缩放。
 *
 * - `0.86` 保底（再小的屏会把胶囊压扁）；`1.30` 封顶（平板/折叠屏上不无限放大）。
 * - 360dp 主流屏 → 1.125×（胶囊 63 / 圆 47 / 容器 81）。
 */
@Composable
private fun dockBarScale(): Float =
    (LocalConfiguration.current.screenWidthDp / DOCKBAR_BASE_WIDTH_DP).coerceIn(0.86f, 1.30f)

/**
 * 底部悬浮栏（Dock）—— **黑白墨稿 · D 款**（2026-12-23）。
 *
 * ## 造型（照参考图 + 设计稿 `black-white.html` 的 D 变体）
 *
 * - **一整条完整胶囊**：高 56dp、圆角 28dp（= 全圆角），在容器里下移 14dp（容器高 72）。
 * - **中央圆 ⌀42dp** 嵌在胶囊顶部：圆顶只比胶囊顶高 2dp（y=12），圆底 y=54，
 *   离胶囊底还有 16dp —— 圆是「坐进被压出来的坑里」，不是浮在外面的球。
 * - **压痕**：胶囊顶边在圆两侧被压出内凹弧（fillet 半径 17dp、起弧点距圆心 38dp）——
 *   轮廓 =「胶囊 ∪ 圆」的并集再带内凹圆角（`DOCK_BAR_D`，与设计稿同一条 path）。
 * - **选中态 v2**：图标套一枚墨黑圆角小块（30dp · r10）里的反白图形；文字转墨黑。
 *   不做整块黑胶囊 —— 权重压到图标那一颗，和中庭的白圆正好一黑一白。
 * - 中央按钮：白渐变圆（`Dock.FabTop/Bottom`）+ 描边 + 墨色加号。
 *
 * ## 三条别改错的地方
 *
 * 1. **轮廓是一条 path 一次画完**（`dockBarOutline`）—— 不要用两个形状去拼，
 *    要改形状只改 `DOCK_BAR_D` 这一条（设计稿改完抄过来）。
 * 2. **整条胶囊必须不透明**（`Dock.Pill`），否则背后滚动内容会透上来把 tab 标签糊掉。
 * 3. **选中高亮在弹层打开时让位**（`SheetOverlay.progress > 0` → `overlayOpen`）：
 *    模态期间底栏不显示选中 —— 这条是 V2.99 的既有行为，保留。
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
    val scale = dockBarScale()

    // ⚠️ 弹层打开时（`SheetOverlay` 进度 > 0 · 背景已被虚化）→ 底栏**不显示选中高亮**（V2.99）：
    //    选中色在虚化 / 压暗的背景上太抢眼，模态期间让位给弹层。
    //    用 boolean derivedState → 只在开 / 关时各重组一次，不跟动画每帧跑。
    val overlayOpen by remember {
        derivedStateOf { SheetOverlay.progress.value > 0f }
    }

    // 整条胶囊（含压痕）的外轮廓 —— 阴影（GenericShape）与绘制（Canvas）共用这一条 path
    val barShape = remember(scale) {
        GenericShape { size, _ -> addPath(dockBarOutline(size.width, size.height)) }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(DockBar.containerHeight * scale),
    ) {
        // ---- 胶囊：(a) 落影 (b) 面 (c) 1px 线 ----
        Box(
            modifier = Modifier
                .matchParentSize()
                .shadow(elevation = 10.dp, shape = barShape, clip = false),
        )
        Canvas(Modifier.matchParentSize()) {
            val path = dockBarOutline(size.width, size.height)
            drawPath(path = path, color = p.dockPill)
            drawPath(
                path = path,
                color = p.dockPillLine,
                style = Stroke(width = 1.dp.toPx()),
            )
        }

        // ---- 4 个 tab（2 + 2，中缝 = 中央圆的直径）----
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = DockBar.top * scale)
                .height(DockBar.height * scale)
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            tabs.forEachIndexed { index, tab ->
                if (index == tabs.size / 2) {
                    // 中缝 —— 与中央圆同宽，左右各两个 tab 不会压到圆上
                    Spacer(Modifier.width(DockBar.fabDiameter * scale))
                }
                val active = index == selectedIndex && !overlayOpen
                // ⚠️ **不要 Material 默认 ripple**（V2.82）—— 会在整块矩形 tab 格上画一个
                //    「正方形高亮块」，与圆角语言不合。改为：无涟漪 + 按压时整格轻微收缩 0.94。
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
                    // 图标位固定 30dp（= badge 尺寸）—— 未选中时放 24dp 线框，选中时放 30dp 墨块，
                    // 这样切换 tab 时文字基线不跳。
                    Box(
                        modifier = Modifier
                            .size(DockBar.tabBadgeSize * scale)
                            .clip(RoundedCornerShape(DockBar.tabBadgeRadius * scale))
                            .background(if (active) p.brandCyan else Color.Transparent),
                        contentAlignment = Alignment.Center,
                    ) {
                        DockIcon(
                            tab = tab,
                            // v2：选中 = 墨块里反白（brandOnCyan）；未选 = 线框（textSecondary）
                            tint = if (active) p.brandOnCyan else p.textSecondary,
                            strokeWidth = if (active) null else 2.0f,
                            size = (if (active) DockBar.tabIconSelectedSize else DockBar.tabIconSize) * scale,
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = tab.label,
                        style = ZNoteType.Label.copy(
                            fontSize = DockBar.tabLabelSize.value.sp,
                            letterSpacing = 0.08.em,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                        ),
                        color = if (active) p.textPrimary else p.textSecondary,
                        // ⚠️ 强制单行 —— 「待整理」3 个字在窄格里折两行会把该列顶高、
                        //    四个图标高低不齐（历史真机实测）。
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }

        // ---- 中央圆（只比胶囊顶高 2dp；圆底离胶囊底 16dp —— 嵌在压痕里）----
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .offset(y = DockBar.fabTop * scale)
                .size(DockBar.fabDiameter * scale)
                .shadow(elevation = 7.dp, shape = CircleShape, clip = false)
                .clip(CircleShape)
                .background(
                    Brush.verticalGradient(listOf(p.dockFabTop, p.dockFabBottom)),
                )
                .border(1.dp, p.dockFabLine, CircleShape)
                // ⚠️ **必须有可读名称**（V2.74 走查 P1）—— 屏上只有一个加号图形，
                //    TalkBack 读不出来、自动化也定位不到。
                .clickable(onClickLabel = "记一条", onClick = onCapture)
                .semantics { contentDescription = "记一条" },
            contentAlignment = Alignment.Center,
        ) {
            DockIcon(
                tab = DockTab.Capture,
                tint = p.dockFabInk,
                // 设计稿 `.plus .ic{stroke-width:2.7}`（24 视口单位）—— 描边，不是实心
                strokeWidth = 2.7f,
                size = DockBar.fabIconSize * scale,
            )
        }
    }
}

/** 底栏 tab —— 四个固定入口 + 中间的捕获按钮。 */
enum class DockTab(val label: String) {
    /** 今日 —— 唤醒队列出口。 */
    Today("今日"),

    /** 全部 —— S04 视图页（底栏第 3 格）。 */
    All("全部"),

    /** 待整理 —— 捕获落点（S29）。 */
    Inbox("待整理"),

    /** 我的 —— 设置 / 回收站 / 类型管理。 */
    Me("我的"),

    /** 捕获 —— 中央按钮（无标签）。 */
    Capture(""),
}

/**
 * D 款底栏外轮廓 —— 一条完整 path（viewBox 292×72，和 `black-white.html` 的 D 变体逐字同源）：
 *
 * - 整条胶囊：高 56（y 14→70），圆角 28（全圆角）
 * - 顶部压痕：fillet 半径 17.05，起弧点距圆心 38（s=38 → D 款，「窝」最宽）
 * - 中央圆：r=21，圆心 (146, 33)；圆顶 y=12（高出胶囊顶 2），圆底 y=54
 *
 * ⚠️ 改形状 = 改这一条字符串（从设计稿复制）；不要在 Kotlin 里另算一套几何。
 */
private const val DOCK_BAR_D =
    "M28 14H108A17.05 17.05 0 0 1 125.03 31.92A21 21 0 0 1 166.97 31.92" +
        "A17.05 17.05 0 0 1 184 14H264A28 28 0 0 1 292 42A28 28 0 0 1 264 70" +
        "H28A28 28 0 0 1 0 42A28 28 0 0 1 28 14Z"

/**
 * 把设计稿的 292 宽 path 等比缩放到画布实际宽度。
 *
 * 画布宽 = 屏宽 − 2×`DockBar.sideMargin`（292 × scale），高 = `DockBar.containerHeight`×scale
 * → 等比，不拉伸。
 */
private fun dockBarOutline(width: Float, height: Float): Path {
    val k = width / 292f
    val path = svgPath(DOCK_BAR_D)
    if (k != 1f) {
        val m = Matrix()
        m.scale(k, k)
        path.transform(m)
    }
    return path
}

/**
 * 底栏图标 —— 24×24 视口 / 描边或实心两种形态。
 *
 * `strokeWidth = null` 表示**实心**（v2 选中态：墨黑圆角块里的反白图形）。
 * 线框（未选中）走 2.0 描边（设计稿 `.ditem .ic{stroke-width:2}`）。
 *
 * ⚠️ **`strokeWidth` 是 24 视口单位（Float），不是 dp** —— 和 `ZNoteIconView` 同一约定。
 *    以前这里传的是 `Dp` 并 `strokeWidth.toPx()`：它是在 `scale(s)` **里面**调的 →
 *    数值被二次放大（×s ≈ 3.8）→ 2dp 的描边在 30dp 画布上变成 ~7.6dp，
 *    **线框全被糊成了实心块**（真机 0.21.0 截图可见）。别再换回 Dp + toPx()。
 */
@Composable
private fun DockIcon(
    tab: DockTab,
    tint: Color,
    strokeWidth: Float?,
    size: Dp = DockBar.tabIconSize,
) {
    Canvas(modifier = Modifier.size(size)) {
        // ⚠️ **必须缩放坐标系**（真机定位出来的坑）：
        //    下面所有路径坐标都是按 **24×24 视口**写的。一旦画布尺寸 != 24dp 就必须
        //    把 24 单位映射到整个画布，否则图形不会跟随画布变大、还会贴左上角。
        val s = this.size.minDimension / 24f
        scale(scaleX = s, scaleY = s, pivot = androidx.compose.ui.geometry.Offset.Zero) {
            when (tab) {
                DockTab.Today -> drawIcon(TODAY_ICON, TODAY_FILL, tint, strokeWidth)
                DockTab.All -> drawIcon(ALL_ICON, ALL_FILL, tint, strokeWidth)
                DockTab.Inbox -> drawIcon(INBOX_ICON, INBOX_FILL, tint, strokeWidth)
                DockTab.Me -> drawIcon(ME_ICON, ME_FILL, tint, strokeWidth)
                DockTab.Capture -> drawStrokeIcon(PLUS_ICON, tint, strokeWidth)
            }
        }
    }
}

/** 描边 / 实心二选一 —— `strokeWidth == null` 时用 [filledD]（设计稿的填充版图形）。 */
private fun DrawScope.drawIcon(strokeD: String, filledD: String, tint: Color, strokeWidth: Float?) {
    if (strokeWidth == null) {
        val path = svgPath(filledD)
        path.fillType = PathFillType.EvenOdd
        drawPath(path = path, color = tint, style = Fill)
    } else {
        drawStrokeIcon(strokeD, tint, strokeWidth)
    }
}

private fun DrawScope.drawStrokeIcon(d: String, tint: Color, strokeWidth: Float?) {
    val path = svgPath(d)
    if (strokeWidth == null) {
        path.fillType = PathFillType.EvenOdd
        drawPath(path = path, color = tint, style = Fill)
    } else {
        drawPath(
            path = path,
            color = tint,
            style = Stroke(
                width = strokeWidth,  // 24 视口单位 —— scale(s) 内会乘 s
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
            ),
        )
    }
}

private fun svgPath(d: String): Path = PathParser().parsePathString(d).toPath()

// ---- 24×24 图标路径（黑白墨稿 · 与 `prototype/redesign-v2/black-white.html` 同源） ----

/** 「今日」线框 —— 房子 + 拱门（`i-home`）。 */
private const val TODAY_ICON =
    "M3.6 10.4 12 3.5l8.4 6.9v8.7a1.5 1.5 0 0 1-1.5 1.5h-4.5v-5.9" +
        "a2.4 2.4 0 0 0-4.8 0v5.9H5.1a1.5 1.5 0 0 1-1.5-1.5z"

/** 「今日」实心 —— 房子填充，拱门是掏空的（露出墨块底色）。 */
private const val TODAY_FILL =
    "M3.4 10.6 12 3.4l8.6 7.2v8.5a1.6 1.6 0 0 1-1.6 1.6h-4.4v-5.9" +
        "a2.6 2.6 0 0 0-5.2 0v5.9H5a1.6 1.6 0 0 1-1.6-1.6z"

/** 「待整理」线框 —— 工具箱：箱体 + 盖缝 + 搭扣 + 提手。 */
private const val INBOX_ICON =
    "M5.5 8.7h13a2.3 2.3 0 0 1 2.3 2.3v6.7a2.3 2.3 0 0 1-2.3 2.3h-13" +
        "a2.3 2.3 0 0 1-2.3-2.3V11a2.3 2.3 0 0 1 2.3-2.3z " +
        "M3.2 12.3h17.6 " +
        "M10.3 12.3v1.4a1.7 1.7 0 0 0 3.4 0v-1.4 " +
        "M8.6 8.7V7.3a1.9 1.9 0 0 1 1.9-1.9h3a1.9 1.9 0 0 1 1.9 1.9v1.4"

/** 「待整理」实心 —— 箱体 + 提手（提手中间掏空）。 */
private const val INBOX_FILL =
    "M5.5 8.7h13a2.3 2.3 0 0 1 2.3 2.3v6.7a2.3 2.3 0 0 1-2.3 2.3h-13" +
        "a2.3 2.3 0 0 1-2.3-2.3V11a2.3 2.3 0 0 1 2.3-2.3z " +
        "M8.6 8.7V7.3a1.9 1.9 0 0 1 1.9-1.9h3a1.9 1.9 0 0 1 1.9 1.9v1.4" +
        "h-1.8V7.5a.4.4 0 0 0-.4-.4h-2.4a.4.4 0 0 0-.4.4v1.2z"

/** 「全部」线框 —— 四宫格（4 个 6.6 圆角方块，rx 1.8）。 */
private const val ALL_ICON =
    "M5.8 4h3a1.8 1.8 0 0 1 1.8 1.8v3a1.8 1.8 0 0 1-1.8 1.8h-3" +
        "a1.8 1.8 0 0 1-1.8-1.8v-3A1.8 1.8 0 0 1 5.8 4z " +
        "M15.2 4h3a1.8 1.8 0 0 1 1.8 1.8v3a1.8 1.8 0 0 1-1.8 1.8h-3" +
        "a1.8 1.8 0 0 1-1.8-1.8v-3A1.8 1.8 0 0 1 15.2 4z " +
        "M5.8 13.4h3a1.8 1.8 0 0 1 1.8 1.8v3a1.8 1.8 0 0 1-1.8 1.8h-3" +
        "a1.8 1.8 0 0 1-1.8-1.8v-3a1.8 1.8 0 0 1 1.8-1.8z " +
        "M15.2 13.4h3a1.8 1.8 0 0 1 1.8 1.8v3a1.8 1.8 0 0 1-1.8 1.8h-3" +
        "a1.8 1.8 0 0 1-1.8-1.8v-3a1.8 1.8 0 0 1 1.8-1.8z"

/** 「全部」实心 —— 同四个方块，填充。 */
private const val ALL_FILL = ALL_ICON

/** 「我的」线框 —— 圆头 + 开口肩弧（`i-user`）。 */
private const val ME_ICON =
    "M12 4.4a3.6 3.6 0 1 0 0 7.2a3.6 3.6 0 1 0 0-7.2 " +
        "M4.6 20.4c.6-3.9 3.7-6 7.4-6s6.8 2.1 7.4 6"

/** 「我的」实心 —— 实心头 + 肩。 */
private const val ME_FILL =
    "M12 4.2a3.8 3.8 0 1 0 0 7.6a3.8 3.8 0 1 0 0-7.6 " +
        "M4.4 20.6c.5-4 3.8-6.2 7.6-6.2s7.1 2.2 7.6 6.2z"

/** 捕获键图标 —— 加号（设计稿 `.plus .ic` 的 `M12 5.6v12.8M5.6 12h12.8`）。 */
private const val PLUS_ICON = "M12 5.6v12.8M5.6 12h12.8"
