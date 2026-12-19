package app.znote.theme

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlin.random.Random

/**
 * 玻璃材质与自建组件 —— **D35**。
 *
 * ## 为什么不用 M3 组件
 *
 * D35 放弃了 M3 视觉规范（颜色 / 组件 / 排版），组件全部自建。
 * 代价是无障碍要自己补（语义标注 / 焦点陷阱 / 触摸目标 / 涟漪）——
 * 清单见 `docs/DESIGN-ui.md` §6。
 *
 * ## 关于"背景模糊"（**平台限制，别改错**）
 *
 * CSS 的 `backdrop-filter`（背后内容模糊）**在 Compose 里没有对应 API**：
 * `Modifier.blur` 模糊的是**它自己和子节点**，不是背后的兄弟节点。
 *
 * 所以本实现走 **Solid Glass 配方**：`GlassBackdrop` 提供**多层径向渐变光斑**
 * （环境色的柔和过渡），玻璃面在其上做半透明 + 高光 + 边缘。
 *
 * ⚠️ **不要把 `Modifier.blur` 加回背景层** —— 那一层在页面最底，模糊的只是它自己的
 * 纯色底与光斑，玻璃面在它**上面**根本看不到 → **既无效果，又有 GPU 崩溃风险**
 * （API 31 上 `RenderEffect` 在部分设备/GPU 上会崩）。
 * 详见 `GlassBackdrop` 的 KDoc 与 `docs/DESIGN-ui.md` §4.1。
 */
/** 噪点贴图 —— 程序化生成一次并缓存（避免每次重组重生成）。 */
private fun noiseBitmap(size: Int = 180): ImageBitmap {
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bmp)
    val paint = android.graphics.Paint().apply {
        color = android.graphics.Color.WHITE
        strokeWidth = 1f
    }
    // 固定种子 → 每次启动噪点一致，不会因重组而"跳动"
    val rnd = Random(20261108)
    repeat(size * size / 6) {
        paint.alpha = rnd.nextInt(60, 140)
        canvas.drawPoint(rnd.nextFloat() * size, rnd.nextFloat() * size, paint)
    }
    return bmp.asImageBitmap()
}
/** 噪点着色器（remember 缓存一次）。 */
@Composable
private fun rememberNoiseBrush(): ShaderBrush {
    val shader = remember { ImageShader(noiseBitmap(), TileMode.Repeated, TileMode.Repeated) }
    return remember(shader) { ShaderBrush(shader) }
}
/**
 * 背景层 —— 玻璃面之下的**环境色光斑**。
 *
 * ## 为什么是渐变而不是模糊
 *
 * CSS 的 `backdrop-filter`（背后内容模糊）**在 Compose 里没有对应 API**：
 * `Modifier.blur` 模糊的是**它自己和子节点**，不是背后的兄弟节点。
 *
 * 把 `Modifier.blur` 放在这一层（页面最底）只会模糊**它自己的纯色底 + 自己的光斑**
 * —— 玻璃面在它**上面**，根本看不到被模糊的东西 → **既没有效果，又有 GPU 崩溃风险**
 * （API 31 上 `RenderEffect` 在部分设备/GPU 上会崩）。
 *
 * 所以改用**多层径向渐变光斑**：不依赖 GPU 特效，靠渐变本身的柔和过渡制造层次。
 * 这是 Solid Glass 配方 —— 观感与原型 `dir-16` 几乎一致，**零风险、零性能开销**。
 *
 * ⚠️ 若将来真要"背后内容被模糊"，需要自绘 backdrop（把背后内容画进离屏 Bitmap 再模糊）
 * 或引三方库 —— 那是另一个量级的工程，不在当前范围内。
 */
@Composable
fun GlassBackdrop(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit = {},
) {
    val p = LocalZNotePalette.current
    // 舞台底色 / 光斑不是 token —— 原型注释原话：「舞台底色不是 token（是屏幕底）→ 写死两档最直白」。
    // 这里按原型 `html[data-glass] .device`（浅色 D49 / 深色 D44）的两套值照抄。
    val dark = p.surfaceBase == DarkPalette.surfaceBase
    val density = LocalDensity.current
    val statusTopPx = with(density) { WindowInsets.statusBars.getTop(this).toFloat() }
    Box(modifier = modifier.drawBehind { drawGlassStage(dark, statusTopPx) }) {
        content()
    }
}

/**
 * 玻璃舞台 —— 原型 `html[data-glass] .device` 的 6 层（D49 / D44）：
 * 纵向基调 + 5 团光斑（右上暖杏 / 左上冷青 / 右下暖玫瑰杏 / 左下暖棕 / 中部暖雾）。
 *
 * ⚠️ 与原型一致：**全部是静态渐变**，不引入模糊（D58）→ 零 GPU 成本。
 * ⚠️ 顶部状态条区不露光斑（D47）：先用基色压住 `--zn-safe-top` 高度，再向下淡出 30px。
 */
private fun DrawScope.drawGlassStage(dark: Boolean, statusTopPx: Float) {
    val top = if (dark) Color(0xFF12141C) else Color(0xFFFBF9F5)
    val mid = if (dark) Color(0xFF0D0F16) else Color(0xFFF5F2EB)
    val bottom = if (dark) Color(0xFF090A10) else Color(0xFFEFEBE3)
    // ⑥ 纵向基调
    drawRect(Brush.verticalGradient(0f to top, 0.52f to mid, 1f to bottom))
    // ① 右上暖杏光斑
    drawRadialGlow(1.00f, 0.00f, 0.56f, 0.38f, Color(255, 178, 110), if (dark) 0.20f else 0.40f, 0.70f)
    // ② 左上冷青光斑
    drawRadialGlow(-0.04f, -0.02f, 0.52f, 0.34f, Color(14, 107, 126), if (dark) 0.30f else 0.28f, 0.72f)
    // ③ 右下 —— 暖玫瑰杏（D49：原紫光会让内容少的屏读成另一套配色）
    drawRadialGlow(1.04f, 0.72f, 0.62f, 0.40f, Color(226, 168, 142), if (dark) 0.12f else 0.14f, 0.72f)
    // ④ 左下暖棕（与底栏冷调拉开）
    drawRadialGlow(-0.06f, 0.98f, 0.58f, 0.36f, Color(160, 110, 45), if (dark) 0.18f else 0.20f, 0.70f)
    // ⑤ 中部暖雾（D49：上移到 46%，内容少的屏下半屏才不是无色白）
    drawRadialGlow(
        cx = 0.44f, cy = 0.46f, rx = 0.80f, ry = 0.58f,
        color = Color(255, 206, 164), alpha = if (dark) 0.14f else 0.38f, stop = 0.74f,
        endColor = Color(255, 212, 176),
    )
    // ⓪ 顶部安全区压底色 —— 别让光斑从状态条后面透出一条彩色横带（D47）
    if (statusTopPx > 0f && size.height > 0f) {
        val h = size.height
        val fadeEnd = (statusTopPx + 30.dp.toPx()) / h
        drawRect(
            Brush.verticalGradient(
                colorStops = arrayOf(
                    0f to top,
                    (statusTopPx / h).coerceIn(0f, 1f) to top,
                    fadeEnd.coerceIn(0f, 1f) to top.copy(alpha = 0f),
                ),
            ),
        )
    }
}

/**
 * 椭圆径向光斑 —— 对应原型 `radial-gradient(<rx>% <ry>% at <cx>% <cy>%, color 0%, transparent 70%)`。
 *
 * Compose 的 `Brush.radialGradient` 只能画正圆 → 用 `withTransform(scale)` 把单位圆拉成椭圆。
 */
private fun DrawScope.drawRadialGlow(
    cx: Float,
    cy: Float,
    rx: Float,
    ry: Float,
    color: Color,
    alpha: Float,
    stop: Float,
    endColor: Color = color,
) {
    withTransform({
        translate(cx * size.width, cy * size.height)
        scale(rx * size.width, ry * size.height, Offset.Zero)
    }) {
        drawCircle(
            brush = Brush.radialGradient(
                colorStops = arrayOf(0f to color.copy(alpha = alpha), stop to endColor.copy(alpha = 0f)),
                center = Offset.Zero,
                radius = 1f,
            ),
            center = Offset.Zero,
            radius = 1f,
        )
    }
}

/**
 * 玻璃面 —— **承载绝大多数卡片**（D50 单一玻璃面 / D55 冷白玻璃 / D57 三层质感）。
 *
 * 配方（原型 `.idcard` / `.card` / `.listrow` 共用的 `--zn-face`，浅色档）：
 * 主面 160° 三段玻璃渐变 + 左上径向受光 + 右下冷折射 + 顶部柔光 + 100° 反光带
 * + 顶缘 / 左缘受光 + 底缘冷暗边 + 噪点。
 * 深色档走自己的 `--zn-face`（冷瓷底，无 D57 的白色受光层）。
 *
 * @param tint 半透明底色。默认走原型 `--zn-face` 的整套渐变层。
 */
@Composable
fun GlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(Radius.card),
    tint: Color? = null,
    content: @Composable () -> Unit,
) {
    val p = LocalZNotePalette.current
    val dark = p.surfaceBase == DarkPalette.surfaceBase
    val noise = rememberNoiseBrush()
    // `--zn-glass` / `--zn-glass-2` 是原型本地变量（未进 design-tokens.json）→ 照原值取
    val glass = if (dark) Color(0x0AFFFFFF) else Color(0x8CFFFFFF)
    val glass2 = if (dark) Color(0x0DFFFFFF) else Color(0x9EFFFFFF)
    // 外投影 ≈ 原型 `--zn-face-shadow`（浅色 0 1px 2px rgba(38,34,28,.05) + 0 6px 14px rgba(70,84,110,.13)；
    // 深色 0 1px 2px rgba(0,0,0,.30) + 0 8px 20px rgba(0,0,0,.34)）
    val shadowAmbient = if (dark) Color(0x4D000000) else Color(0x2146546E)
    val shadowSpot = if (dark) Color(0x57000000) else Color(0x2146546E)
    Box(
        modifier = modifier
            .shadow(
                elevation = if (dark) 8.dp else 6.dp,
                shape = shape,
                ambientColor = shadowAmbient,
                spotColor = shadowSpot,
            )
            .clip(shape)
            .then(if (tint != null) Modifier.background(tint) else Modifier)
            .drawBehind {
                val w = size.width
                val h = size.height
                val cx = w / 2f
                val cy = h / 2f

                /** CSS `linear-gradient(<deg>deg, ...)` 的起止点（deg 从顶顺时针）。 */
                fun linePoints(deg: Float): Pair<Offset, Offset> {
                    val rad = Math.toRadians(deg.toDouble())
                    val dx = kotlin.math.sin(rad).toFloat()
                    val dy = -(kotlin.math.cos(rad)).toFloat()
                    val len = kotlin.math.abs(w * dx) + kotlin.math.abs(h * dy)
                    return Offset(cx - dx * len / 2f, cy - dy * len / 2f) to
                        Offset(cx + dx * len / 2f, cy + dy * len / 2f)
                }

                if (tint == null) {
                    if (dark) {
                        // 深色档 --zn-face：168deg 冷瓷底（color-mix(edge-cool 26%→18%, #1A1F28)）+ 淡白面
                        val baseTop = androidx.compose.ui.graphics.lerp(Color(0xFF1A1F28), p.edgeCool, 0.26f)
                        val baseBottom = androidx.compose.ui.graphics.lerp(Color(0xFF1A1F28), p.edgeCool, 0.18f)
                        val (s168, e168) = linePoints(168f)
                        drawRect(Brush.linearGradient(0f to baseTop, 1f to baseBottom, start = s168, end = e168))
                        drawRect(
                            Brush.linearGradient(
                                0f to Color.White.copy(alpha = 0.10f),
                                1f to Color.White.copy(alpha = 0.05f),
                                start = s168, end = e168,
                            ),
                        )
                    } else {
                        // ⑤ 主面：linear-gradient(160deg, --zn-glass 0%, glass@50% 46%, --zn-glass-2 100%)
                        val (s160, e160) = linePoints(160f)
                        drawRect(
                            Brush.linearGradient(
                                colorStops = arrayOf(
                                    0f to glass,
                                    0.46f to glass.copy(alpha = glass.alpha * 0.5f),
                                    1f to glass2,
                                ),
                                start = s160, end = e160,
                            ),
                        )
                        // ⑦ 左上径向受光：radial-gradient(120% 90% at 4% -14%, --zn-glass 0%, transparent 56%)
                        drawRadialGlow(0.04f, -0.14f, 1.20f, 0.90f, glass, 1f, 0.56f)
                        // ⑥ 右下冷折射：radial-gradient(80% 62% at 104% 112%, rgba(86,132,190,.16) 0%, transparent 64%)
                        drawRadialGlow(1.04f, 1.12f, 0.80f, 0.62f, Color(86, 132, 190), 0.16f, 0.64f)
                        // ⑤ 顶部柔光：linear-gradient(180deg, rgba(255,255,255,.16) 0%, transparent 36%)
                        drawRect(
                            Brush.verticalGradient(
                                0f to Color.White.copy(alpha = 0.16f),
                                0.36f to Color.Transparent,
                            ),
                        )
                        // ④ 100° 斜向反光带（D57）
                        val (s100, e100) = linePoints(100f)
                        drawRect(
                            Brush.linearGradient(
                                colorStops = arrayOf(
                                    0f to Color.White.copy(alpha = 0.28f),
                                    0.24f to Color.White.copy(alpha = 0.10f),
                                    0.42f to Color.White.copy(alpha = 0.02f),
                                    0.56f to Color.Transparent,
                                ),
                                start = s100, end = e100,
                            ),
                        )
                    }
                }

                // 噪点（Overlay 混合，不改变整体明暗，只增加"材质颗粒"）
                drawRect(brush = noise, alpha = 0.05f, blendMode = BlendMode.Overlay)

                // ③ 底缘：浅色 = --zn-glass 30%（1.5dp）；深色 = edge-cool 70%（2dp）
                val bottomEdge = if (dark) 2.dp.toPx() else 1.5.dp.toPx()
                drawRect(
                    brush = Brush.verticalGradient(
                        0f to Color.Transparent,
                        1f to if (dark) p.edgeCool.copy(alpha = p.edgeCool.alpha * 0.70f) else glass.copy(alpha = glass.alpha * 0.30f),
                    ),
                    topLeft = Offset(0f, h - bottomEdge),
                    size = Size(w, bottomEdge),
                )
                // ① 顶缘受光 1.5dp：--zn-glass-top
                val topEdge = 1.5.dp.toPx()
                drawRect(
                    brush = Brush.verticalGradient(
                        0f to p.glassTop,
                        1f to Color.Transparent,
                    ),
                    topLeft = Offset(0f, 0f),
                    size = Size(w, topEdge),
                )
                // ② 左缘受光 1.5dp：--zn-glass-top 62%
                if (!dark) {
                    drawRect(
                        brush = Brush.horizontalGradient(
                            0f to p.glassTop.copy(alpha = p.glassTop.alpha * 0.62f),
                            1f to Color.Transparent,
                        ),
                        topLeft = Offset(0f, 0f),
                        size = Size(topEdge, h),
                    )
                }
            }
            .border(1.dp, p.glassLine, shape),
    ) {
        content()
    }
}
/**
 * 全大写小标签 —— D35 字阶 `Label` 是全大写的
 * （Compose 没有 `text-transform`，由组件显式实现）。
 */
@Composable
fun TextLabel(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = LocalZNotePalette.current.textTertiary,
) {
    Text(
        text = text.uppercase(),
        style = ZNoteType.Label,
        color = color,
        modifier = modifier,
    )
}
/**
 * 玻璃条 —— 列表项（`GlassSurface` 的变体）。
 *
 * 结构：类型大写标签 + 标题 + 元信息。
 */
@Composable
fun GlassStrip(
    modifier: Modifier = Modifier,
    typeLabel: String? = null,
    typeColor: Color? = null,
    title: String,
    meta: String? = null,
    trailing: @Composable (() -> Unit)? = null,
    /** 右侧进入箭头（原型 `.listrow .chev`）—— 列表行可点的提示。 */
    chevron: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val p = LocalZNotePalette.current
    GlassSurface(
        modifier = modifier.fillMaxWidth(),
        content = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                    .padding(horizontal = Space.lg, vertical = Space.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    if (typeLabel != null) {
                        TextLabel(text = typeLabel, color = typeColor ?: p.brandCyan)
                        Spacer(Modifier.height(Space.xs))
                    }
                    // 原型 `.listrow .t1` = 15px；`.t2` = 12.5px 无衬线
                    Text(
                        text = title,
                        style = ZNoteType.Body.copy(fontSize = 15.sp, lineHeight = 21.sp),
                        color = p.textPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (meta != null) {
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = meta,
                            style = ZNoteType.BodySmall.copy(fontSize = 12.5.sp, lineHeight = 18.sp),
                            color = p.textSecondary,
                        )
                    }
                }
                trailing?.invoke()
                if (chevron) {
                    Spacer(Modifier.width(Space.sm))
                    ZNoteIconView(
                        icon = ZNoteIcon.CHEVRON,
                        size = IconSize.small,
                        tint = p.textSecondary,
                    )
                }
            }
        },
    )
}
/**
 * 胶囊标签 —— 选中态 = 青色描边 + 半透明底。
 */
@Composable
fun ZNoteChip(
    text: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    trailing: @Composable (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val p = LocalZNotePalette.current
    // 原型 `.chip`：圆角 12px（--shape-sm）· 高 32px · 字号 13px
    // 未选 = 描边（--outline）+ 无底；选 = --secondary-container 底 + 无描边 + 品牌青字
    val shape = RoundedCornerShape(Radius.control)
    val bg = if (selected) p.brandCyanWash3 else Color.Transparent
    val border = if (selected) Color.Transparent else p.textTertiary
    val ink = if (selected) p.brandCyan else p.textSecondary
    Row(
        modifier = modifier
            .clip(shape)
            .background(bg)
            .border(1.dp, border, shape)
            .clickable(onClick = onClick)
            .padding(start = 14.dp, end = if (trailing != null) Space.sm else 14.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = text, style = ZNoteType.BodySmall, color = ink)
        if (trailing != null) {
            Spacer(Modifier.width(Space.xs))
            trailing()
        }
    }
}
/**
 * 状态条 —— 三段（收集箱 / 进行中 / 完成），选中态青色描边。
 */
@Composable
fun StateBar(
    items: List<String>,
    selectedIndex: Int,
    modifier: Modifier = Modifier,
    onSelect: (Int) -> Unit,
) {
    val p = LocalZNotePalette.current
    val shape = RoundedCornerShape(Radius.control)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(p.fillWeak3)
            .border(1.dp, p.glassHair, shape)
            .padding(Space.xs),
        horizontalArrangement = Arrangement.spacedBy(Space.xs),
    ) {
        items.forEachIndexed { index, label ->
            val active = index == selectedIndex
            val itemShape = RoundedCornerShape(Radius.control - Space.xs)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(itemShape)
                    .background(if (active) p.brandCyanWash3 else Color.Transparent)
                    .border(
                        width = 1.dp,
                        color = if (active) p.brandCyanEdge2 else Color.Transparent,
                        shape = itemShape,
                    )
                    .clickable { onSelect(index) }
                    .padding(vertical = Space.sm),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = ZNoteType.Label,
                    color = if (active) p.brandCyanInk else p.textSecondary,
                )
            }
        }
    }
}
/**
 * 刊头 —— 大标题 + 副标题 + 等宽编号 + 发丝线。
 *
 * @param subtitle 纯文本副标题
 * @param subtitleContent **可交互的副标题**（T-P0-08）—— 给了它就用它替换 [subtitle]。
 *   S01 的副行是「N 项今天到期 · N 条待整理」，**两个计数各自可点**
 *   （原型 `index.html:2641-2644`）→ 纯 String 表达不了，只能给内容槽。
 *   ⚠️ 传了这个槽就不要再传 [subtitle]（避免两行副标题）。
 */
@Composable
fun Masthead(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    index: String? = null,
    /**
     * 眉标（原型 `.mast .head .k`）—— 例：`Z-NOTE / TODAY`。
     *
     * 给了它：`index` 不再放标题右侧，而是并进眉标后面的加粗青字
     * （原型 `Z-NOTE / TODAY <b>01 / 04</b>`）。不给则保持旧布局。
     */
    kicker: String? = null,
    subtitleContent: @Composable (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null,
) {
    val p = LocalZNotePalette.current
    Column(modifier = modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                if (kicker != null) {
                    // 眉标 —— 等宽 10.5sp / 字距 .14em / 大写（原型 `.mast .head .k`）
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = kicker.uppercase(),
                            style = ZNoteType.Caption.copy(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.5.sp,
                                letterSpacing = 0.14.em,
                            ),
                            color = p.textSecondary,
                        )
                        if (index != null) {
                            Spacer(Modifier.width(Space.xs))
                            Text(
                                text = index,
                                style = ZNoteType.Caption.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.5.sp,
                                    letterSpacing = 0.14.em,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = p.brandCyan,
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                }
                // 标题 —— 衬线 26sp / 600（原型 `.mast h1` 26px / 1.2 / -0.2）
                Text(
                    text = title,
                    style = ZNoteType.Display.copy(
                        fontSize = 26.sp,
                        lineHeight = 31.sp,
                        letterSpacing = (-0.2).sp,
                    ),
                    color = p.textPrimary,
                )
                if (subtitleContent != null) {
                    Spacer(Modifier.height(5.dp))
                    subtitleContent()
                } else if (subtitle != null) {
                    Spacer(Modifier.height(5.dp))
                    Text(
                        text = subtitle,
                        style = ZNoteType.BodySmall.copy(fontSize = 12.5.sp, lineHeight = 18.sp),
                        color = p.textSecondary,
                    )
                }
            }
            if (kicker == null && index != null) {
                Text(
                    text = index,
                    style = ZNoteType.Numeral.copy(fontSize = 12.sp),
                    color = p.textTertiary,
                )
            }
            trailing?.invoke()
        }
        Spacer(Modifier.height(Space.md))
        // 发丝线
        Box(
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(p.glassHair),
        )
    }
}
/**
 * 数据片 —— 四宫格里的一个：等宽数字 + 语义色 + 标签。
 */
@Composable
fun StatTile(
    value: String,
    label: String,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    val p = LocalZNotePalette.current
    Column(modifier = modifier) {
        Text(text = value, style = ZNoteType.Numeral, color = accent)
        Spacer(Modifier.height(Space.xs))
        TextLabel(text = label, color = p.textTertiary)
    }
}
/**
 * 按钮 —— **D35 自建**（替代 M3 `Button` / `TextButton`）。
 *
 * | 变体 | 外观 |
 * |---|---|
 * | 主按钮 | 琥珀渐变实心 + 描边 + 环境色投影 |
 * | 次按钮 | 玻璃面 + 1px 描边 |
 *
 * @param primary 主按钮（琥珀实心）还是次按钮（玻璃面）
 */
@Composable
fun ZNoteButton(
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    primary: Boolean = true,
    onClick: () -> Unit,
) {
    val p = LocalZNotePalette.current
    // 原型 `.btn`：全胶囊（--shape-full）· 高 40px · 左右 24px · 14px/500
    // D62：主操作色统一到青（原型 `.btn{background:var(--primary)}`）—— 原为琥珀渐变，与原型相反
    val shape = RoundedCornerShape(percent = 50)
    val alpha = if (enabled) 1f else 0.4f
    Box(
        modifier = modifier
            .clip(shape)
            .then(
                if (primary) {
                    Modifier.background(p.brandCyan)
                } else {
                    Modifier.background(p.surfaceRaiseStrong)
                },
            )
            .border(
                1.dp,
                if (primary) Color.Transparent else p.glassLine,
                shape,
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = Space.xl, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = ZNoteType.Body.copy(fontWeight = FontWeight.Medium),
            color = (if (primary) p.brandOnCyan else p.textPrimary).copy(alpha = alpha),
        )
    }
}
/**
 * 搜索槽 —— 玻璃面 + 内嵌输入 + 右侧结果计数。
 */
@Composable
fun SearchSlot(
    query: String,
    resultCount: Int?,
    modifier: Modifier = Modifier,
    placeholder: String = "搜索…",
    onQueryChange: (String) -> Unit,
) {
    val p = LocalZNotePalette.current
    GlassSurface(modifier = modifier.fillMaxWidth(), shape = RoundedCornerShape(Radius.control)) {
        Row(
            modifier = Modifier.padding(horizontal = Space.md, vertical = Space.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(14.dp)
                    .border(1.5.dp, p.textTertiary, CircleShape),
            )
            Spacer(Modifier.width(Space.sm))
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = ZNoteType.Body.copy(color = p.textPrimary),
                cursorBrush = SolidColor(p.brandCyan),
                modifier = Modifier.weight(1f),
                decorationBox = { inner ->
                    if (query.isEmpty()) {
                        Text(text = placeholder, style = ZNoteType.Body, color = p.textTertiary)
                    }
                    inner()
                },
            )
            if (resultCount != null) {
                Text(
                    text = resultCount.toString(),
                    style = ZNoteType.Numeral.copy(fontSize = 12.sp),
                    color = p.textTertiary,
                )
            }
        }
    }
}
/**
 * 自建顶栏 —— **D35**，替代 M3 `TopAppBar`。
 *
 * 视觉：返回箭头（可选）+ 衬线标题 + 可选右侧操作 + 底部发丝线。
 * ⚠️ M3 `TopAppBar` 的标题用 `titleMedium`（无衬线）—— D35 一律用自建字阶。
 */
@Composable
fun ZNoteTopBar(
    title: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    backLabel: String = "返回",
    backGlyph: String = "←",
    trailing: @Composable (() -> Unit)? = null,
) {
    val p = LocalZNotePalette.current
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(TOP_BAR_HEIGHT)
                .padding(horizontal = Space.lg),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) {
                // ⚠️ 用文字箭头而不是 M3 图标 —— D35 的图标一律自绘，
                // 而箭头这种极简图形用字符更省一个 drawable。
                Text(
                    text = backGlyph,
                    style = ZNoteType.Title,
                    color = p.textSecondary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(Radius.control))
                        .clickable(onClick = onBack)
                        .padding(horizontal = Space.sm, vertical = Space.xs)
                        .semantics { contentDescription = backLabel },
                )
                Spacer(Modifier.width(Space.sm))
            }
            Text(
                text = title,
                style = ZNoteType.Title,
                color = p.textPrimary,
                modifier = Modifier.weight(1f),
            )
            trailing?.invoke()
        }
        ZNoteDivider()
    }
}
/** 顶栏高度。 */
private val TOP_BAR_HEIGHT = 56.dp
/**
 * 发丝线 —— **D35**，替代 M3 `HorizontalDivider`。
 *
 * 颜色用 `glassHair`（玻璃材质的发丝线），不是纯黑/纯白的分隔线。
 */
@Composable
fun ZNoteDivider(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(LocalZNotePalette.current.glassHair),
    )
}

/**
 * 进度条 —— 下载进度（SPEC-update §8.2）。
 *
 * 结构与主按钮同源：**底 = 半透明深面，进度 = 琥珀渐变** → 视觉上属于同一套。
 * 高度 6dp、圆角 3dp —— 细，不抢内容的注意力。
 *
 * @param progress 0f ~ 1f（**内部会夹到区间内** —— 进度回调可能给越界值）
 */
@Composable
fun ZNoteProgressBar(
    progress: Float,
    modifier: Modifier = Modifier,
) {
    val p = LocalZNotePalette.current
    val clamped = progress.coerceIn(0f, 1f)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(6.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(p.surfaceRaiseStrong),
    ) {
        if (clamped > 0f) {
            Box(
                Modifier
                    .fillMaxWidth(clamped)
                    .fillMaxHeight()
                    .background(
                        Brush.horizontalGradient(
                            listOf(p.brandAmberFillTop, p.brandAmberFillBottom),
                        ),
                    ),
            )
        }
    }
}
/**
 * 玻璃输入框 —— **D35**，替代 M3 `OutlinedTextField`。
 *
 * 结构：玻璃面 + 内嵌 `BasicTextField` + 占位符 + 可选错误文案。
 *
 * @param focusRequester 自动聚焦用（捕获页的"≤2 次交互"要求）
 */
@Composable
fun ZNoteTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    singleLine: Boolean = true,
    errorText: String? = null,
    focusRequester: FocusRequester? = null,
    imeAction: ImeAction = ImeAction.Default,
    onImeAction: () -> Unit = {},
) {
    val p = LocalZNotePalette.current
    Column(modifier = modifier) {
        GlassSurface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(Radius.control),
        ) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = singleLine,
                textStyle = ZNoteType.Body.copy(color = p.textPrimary),
                cursorBrush = SolidColor(p.brandCyan),
                keyboardOptions = KeyboardOptions(imeAction = imeAction),
                keyboardActions = KeyboardActions(
                    onDone = { onImeAction() },
                    onGo = { onImeAction() },
                    onSend = { onImeAction() },
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Space.md, vertical = Space.md)
                    .then(
                        if (focusRequester != null) {
                            Modifier.focusRequester(focusRequester)
                        } else {
                            Modifier
                        },
                    ),
                decorationBox = { inner ->
                    if (value.isEmpty()) {
                        Text(
                            text = placeholder,
                            style = ZNoteType.Body,
                            color = p.textTertiary,
                        )
                    }
                    inner()
                },
            )
        }
        if (errorText != null) {
            Spacer(Modifier.height(Space.xs))
            Text(
                text = errorText,
                style = ZNoteType.Body,
                color = p.brandDanger,
            )
        }
    }
}