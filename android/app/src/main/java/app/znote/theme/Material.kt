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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.draw.alpha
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
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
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
/**
 * 背景层 —— **纸面底**（黑白墨稿 · 2026-12-23）。
 *
 * 铺一层 `Surface.Base` + 顶部一丝受光（`drawGlassStage`）。旧「玻璃舞台」的纵向三色 +
 * 径向彩光斑已随玻璃材质淘汰 —— 不要加回来。
 */
@Composable
fun GlassBackdrop(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit = {},
) {
    val p = LocalZNotePalette.current
    val density = LocalDensity.current
    val statusTopPx = with(density) { WindowInsets.statusBars.getTop(this).toFloat() }
    Box(modifier = modifier.drawBehind { drawGlassStage(p, statusTopPx) }) {
        content()
    }
}

/**
 * 纸面底 —— 黑白墨稿（2026-12-23）：**纯 `Surface.Base`** + 顶部一丝受光
 * （对应设计稿 `radial-gradient(120% 70% at 50% 0%, #FBF8F1, transparent 70%), #F5F1E8`）。
 *
 * 旧「玻璃舞台」的纵向三色 + 5 团彩光斑已随玻璃材质一起淘汰 —— 不要加回来。
 */
private fun DrawScope.drawGlassStage(p: ZNotePalette, statusTopPx: Float) {
    drawRect(p.surfaceBase)
    drawRect(
        Brush.verticalGradient(
            0f to p.surfaceRaise.copy(alpha = if (p.surfaceRaise == Color.White) 0.85f else 0.35f),
            0.32f to p.surfaceRaise.copy(alpha = 0f),
        ),
    )
}

/**
 * 卡片面 —— **承载绝大多数卡片**（黑白墨稿：纯白卡 + 轻投影，原玻璃配方已淘汰 · 2026-12-23）。
 *
 * - 浅色 = `Surface.Raise`（#FFFFFF）+ 轻影；深色 = `Surface.Raise`（炭黑）+ 影。
 * - `tint` 给了就用它当底（有些调用传自己的半透明底）。
 * - 不再有玻璃渐变 / 顶缘受光 / 底缘冷边 / 噪点 —— 不要加回来。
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
    Box(
        modifier = modifier
            .shadow(
                elevation = if (dark) 4.dp else 3.dp,
                shape = shape,
                ambientColor = p.shadowLevel1,
                spotColor = p.shadowLevel2,
            )
            .clip(shape)
            .background(tint ?: p.surfaceRaise),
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
 * 卡片左缘色条 —— 黑白墨稿 `.card.bar::before`（5dp 宽 · 撑满整高）。
 *
 * - [Soft] = 浅灰（默认编码：待整理卡片）；
 * - [Strong] = 深灰（超 3 天 / 超期）。
 */
enum class BarAccent { Soft, Strong }

/**
 * 玻璃条 —— 列表项（`GlassSurface` 的变体）。
 *
 * 结构：类型大写标签 + 标题 + 元信息。
 *
 * 黑白墨稿：可带**左缘 5dp 色条**（设计稿 `.card.bar::before` · 见 [BarAccent]）。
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
    /** 左缘 5dp 色条（null = 不画）—— `null` 是大多数卡片。 */
    accentBar: BarAccent? = null,
    /** 搜索命中词高亮（设计稿 07 `<mark>`）—— 空 / 空白 = 不高亮。 */
    titleHighlight: String? = null,
    onClick: (() -> Unit)? = null,
) {
    val p = LocalZNotePalette.current
    // 设计稿 07：命中词用浅灰底（`--teal-soft` · 黑白墨稿 = surfaceSoft）标出，颜色继承卡标题。
    val titleText: AnnotatedString = if (titleHighlight.isNullOrBlank()) {
        AnnotatedString(title)
    } else {
        val ranges = titleHighlightRanges(title, titleHighlight)
        if (ranges.isEmpty()) {
            AnnotatedString(title)
        } else {
            buildAnnotatedString {
                append(title)
                for (r in ranges) addStyle(SpanStyle(background = p.surfaceSoft), r.first, r.last + 1)
            }
        }
    }
    GlassSurface(
        modifier = modifier.fillMaxWidth(),
        content = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    // 黑白墨稿 `.card.bar::before`：左缘 5dp 色条（GlassSurface 已按圆角裁切）
                    .then(
                        if (accentBar != null) Modifier.drawBehind {
                            drawRect(
                                color = if (accentBar == BarAccent.Strong) p.brandAmberInk else p.surfaceSoft,
                                size = Size(5.dp.toPx(), size.height),
                            )
                        } else Modifier,
                    )
                    .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                    // 黑白墨稿 `.card{padding:13px 14px}`
                    .padding(horizontal = 14.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    if (typeLabel != null) {
                        TextLabel(text = typeLabel, color = typeColor ?: p.brandCyan)
                        Spacer(Modifier.height(Space.xs))
                    }
                    // 黑白墨稿 `.card-title`：15.5 / 600；`.card-meta`：11.5 / 辅灰
                    Text(
                        text = titleText,
                        style = ZNoteType.Body.copy(
                            fontSize = 15.5.sp,
                            lineHeight = 21.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = p.textPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (meta != null) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = meta,
                            style = ZNoteType.Caption.copy(fontSize = 11.5.sp, lineHeight = 16.sp),
                            color = p.textTertiary,
                        )
                    }
                }
                // V2.82：右侧状态（StatusDot 等）与正文之间留一口气——此前紧贴着
                //        「● 待开启」，meta 折行时视觉上像压进了状态文字里。
                if (trailing != null) {
                    Spacer(Modifier.width(Space.sm))
                    trailing()
                }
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
 * 搜索命中词的**高亮区间**（纯函数 → JVM 单测 · 设计稿 07 `<mark>`）。
 *
 * 大小写不敏感（与 FTS5 的默认不区分大小写一致）、按出现顺序不重叠。
 * 空白 query 或空文本 → 空列表（调用方不高亮）。
 */
internal fun titleHighlightRanges(text: String, query: String): List<IntRange> {
    val q = query.trim()
    if (q.isEmpty() || text.isEmpty()) return emptyList()
    val out = mutableListOf<IntRange>()
    var from = 0
    while (from <= text.length - q.length) {
        val idx = text.indexOf(q, from, ignoreCase = true)
        if (idx < 0) break
        out.add(idx until idx + q.length)
        from = idx + q.length
    }
    return out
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
    val bg = if (selected) p.surfaceSoft else Color.Transparent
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
                    .background(if (active) p.surfaceSoft else Color.Transparent)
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
                // 标题 —— 黑白墨稿（2026-12-23）：Display 30/800 无衬线（不再 copy 到 22）
                Text(
                    text = title,
                    style = ZNoteType.Display,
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
    // 黑白墨稿：四宫格 = 四张小白卡（圆角 14 · 轻影）；数字 23/800 居上，标签 10sp 中灰居下。
    GlassSurface(modifier = modifier, shape = RoundedCornerShape(14.dp)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(text = value, style = ZNoteType.Numeral, color = accent)
            Spacer(Modifier.height(2.dp))
            Text(
                text = label,
                style = ZNoteType.Caption.copy(fontSize = 10.sp, lineHeight = 13.sp),
                color = p.textSecondary,
            )
        }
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
    // V2.82：禁用态此前只把文字降到 40% —— 深青底 + 浅青字几乎读不出来。
    //        改为整只按钮一起降透明度（底 + 字同系数），文字本身保持对比干净。
    val contentAlpha = if (enabled) 1f else 0.38f
    Box(
        modifier = modifier
            .alpha(contentAlpha)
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
            // 黑白墨稿 `.primarybtn`：高 48 · 14/600 · 全胶囊
            .heightIn(min = 48.dp)
            .padding(horizontal = Space.xl, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = ZNoteType.Body.copy(fontWeight = FontWeight.SemiBold),
            color = if (primary) p.brandOnCyan else p.textPrimary,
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
    // 黑白墨稿 `.searchbar`：全胶囊（999）· 左右 14
    GlassSurface(modifier = modifier.fillMaxWidth(), shape = RoundedCornerShape(percent = 50)) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = Space.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 黑白墨稿：细线放大镜（设计稿 `.searchbar .ic` 18px · 1.8px 描边）——
            // 原来这里用 border 画了个空心圆当图标，没有手柄。
            ZNoteIconView(
                icon = ZNoteIcon.SEARCH,
                size = 18.dp,
                tint = p.textSecondary,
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
            if (query.isNotEmpty()) {
                // V2.68：清除按钮 —— 此前清空搜索只能一个字一个字删（实测按 3 次 DEL）
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable { onQueryChange("") }
                        .padding(Space.xs),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(text = "✕", style = ZNoteType.BodySmall, color = p.textTertiary)
                }
                Spacer(Modifier.width(Space.xs))
            }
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
 * 圆形图标按钮 —— 黑白墨稿 `.roundbtn`（子页顶栏的返回 / 更多 / 主操作）。
 *
 * ```
 * .roundbtn{width:36px;height:36px;border-radius:50%;background:var(--card);color:var(--ink)}
 * .roundbtn .ic{width:20px;height:20px}
 * .roundbtn.teal-btn{background:var(--teal);color:#fff}
 * ```
 *
 * @param primary 主操作变体（`.roundbtn.teal-btn`）—— 墨底反白图标
 * @param touchTarget **触控热区边长**（V2.124）—— 圆钮视觉仍是 36dp，热区默认也是 36dp
 *   （不改既有版面）；需要「≥48dp 热区」（`SPEC-ui.md` 无障碍基线：最小点击区域 48dp）的
 *   屏显式传 `48.dp` → 圆钮居中、外圈多出来的部分也可点。
 */
@Composable
fun RoundIconButton(
    icon: ZNoteIcon,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    primary: Boolean = false,
    touchTarget: Dp = 36.dp,
) {
    val p = LocalZNotePalette.current
    Box(
        modifier = modifier
            .size(if (touchTarget > 36.dp) touchTarget else 36.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .semantics { if (contentDescription != null) this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .shadow(
                    elevation = if (primary) 6.dp else 3.dp,
                    shape = CircleShape,
                    clip = false,
                    ambientColor = p.shadowLevel1,
                    spotColor = p.shadowLevel2,
                )
                .clip(CircleShape)
                .background(if (primary) p.brandCyan else p.surfaceRaise),
            contentAlignment = Alignment.Center,
        ) {
            ZNoteIconView(
                icon = icon,
                size = 20.dp,
                tint = if (primary) p.brandOnCyan else p.textPrimary,
            )
        }
    }
}

/**
 * 刊头右上「提醒」铃铛 —— 裸细线铃铛（黑白墨稿），**触控热区 48dp**（V2.124）。
 *
 * ⚠️ 此前各屏自己写 `Box(clickable).padding(Space.xs)` 包一个 20dp 图标
 *    → 热区只有 28dp（低于 `SPEC-ui.md` 无障碍基线的 48dp）。
 * ⚠️ 详情页的「更多」已从**顶栏右上**移到标题区（V2.124 · ⑨/⑪）——
 *    那时它和这里的铃铛几乎完全重叠（`[923,59]-[1049,185]` vs `[928,75]-[1054,201]`），
 *    切屏瞬间点右上会把「更多」误点到上一屏的铃铛。
 */
@Composable
fun MastheadBell(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalZNotePalette.current
    Box(
        modifier = modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .semantics { contentDescription = "提醒" },
        contentAlignment = Alignment.Center,
    ) {
        ZNoteIconView(
            icon = ZNoteIcon.BELL,
            size = IconSize.medium,
            tint = p.textPrimary,
        )
    }
}
/**
 * 自建顶栏 —— **黑白墨稿 子页顶栏**（2026-12-23；替代 D35 的「← 字符 + 发丝线」）。
 *
 * 设计稿 `.topbar`：圆形返回钮（[RoundIconButton] · 36dp 白圆）+ 22/800 小标题 + 右侧单个动作。
 * **没有底部发丝线** —— 旧实现底部那条线已删。
 *
 * ⚠️ 组件自身**不带水平内距**（页面 Column 已有 `padding(horizontal = Space.lg)`）；
 *    外层没加 padding 的屏（引导页 / 捕获页 / 详情页）传 `modifier = Modifier.padding(horizontal = Space.lg)`。
 */
@Composable
fun ZNoteTopBar(
    title: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    backLabel: String = "返回",
    /** 返回钮里的图标 —— 默认返回箭头；捕获页用 [ZNoteIcon.CLOSE]。 */
    backIcon: ZNoteIcon = ZNoteIcon.BACK,
    trailing: @Composable (() -> Unit)? = null,
) {
    val p = LocalZNotePalette.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = 14.dp)
            .height(44.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            RoundIconButton(
                icon = backIcon,
                onClick = onBack,
                contentDescription = backLabel,
            )
            Spacer(Modifier.width(10.dp))
        }
        Text(
            text = title,
            style = ZNoteType.Title.copy(letterSpacing = 0.2.sp),
            color = p.textPrimary,
            modifier = Modifier.weight(1f),
        )
        trailing?.invoke()
    }
}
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
            .background(LocalZNotePalette.current.surfaceLine),
    )
}

/**
 * 进度条 —— 下载进度（SPEC-update §8.2）。
 *
 * 结构与主按钮同源：**底 = 半透明深面，进度 = 青渐变**（V2.63 起；原为琥珀渐变）。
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
                        // V2.63：琥珀渐变 → 青（琥珀回收，主色唯一）
                        Brush.horizontalGradient(
                            listOf(p.brandCyan, p.brandCyanInk),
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
    /**
     * 输入框是否撑满父容器给的高度（V2.67）。
     * 捕获页 / 记一条半屏的调用方给了 `weight(1f)` —— 此前只拉伸了外层 Column，
     * 内部 GlassSurface 仍 wrap content → 输入框只有一行高、下方空一大片。
     */
    fillHeight: Boolean = false,
) {
    val p = LocalZNotePalette.current
    Column(modifier = modifier) {
        GlassSurface(
            modifier = Modifier
                .fillMaxWidth()
                // fillHeight：用 ColumnScope.weight(1f) 占剩余高度（**非** fillMaxHeight）——
                // 下面的 errorText 是「非加权子项」先量 → 出错文案不会把输入框挤出容器
                .then(if (fillHeight) Modifier.weight(1f) else Modifier),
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
                    .then(if (fillHeight) Modifier.fillMaxHeight() else Modifier)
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