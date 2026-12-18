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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
    Box(modifier = modifier.background(p.surfaceBase)) {
        // 三团极淡的环境色光斑 —— 玻璃面透出它们，层次才立得住
        Box(
            Modifier
                .size(320.dp)
                .offset(x = 40.dp, y = (-120).dp)
                .background(
                    Brush.radialGradient(
                        listOf(p.brandCyan.copy(alpha = 0.13f), Color.Transparent),
                    ),
                    CircleShape,
                ),
        )
        Box(
            Modifier
                .size(260.dp)
                .offset(x = (-70).dp, y = 160.dp)
                .background(
                    Brush.radialGradient(
                        listOf(p.brandAmber.copy(alpha = 0.09f), Color.Transparent),
                    ),
                    CircleShape,
                ),
        )
        Box(
            Modifier
                .size(300.dp)
                .offset(x = 20.dp, y = 520.dp)
                .background(
                    Brush.radialGradient(
                        listOf(p.brandCyan.copy(alpha = 0.06f), Color.Transparent),
                    ),
                    CircleShape,
                ),
        )
        content()
    }
}
/**
 * 玻璃面 —— **承载绝大多数卡片**。
 *
 * 配方：半透明底 + 1px 描边 + 顶缘高光 + 双色内缘（左上冷 / 右下暖）+ 环境色投影 + 噪点。
 *
 * @param tint 半透明底色。默认 `surfaceRaiseStrong`（两套色板各自的玻璃底）。
 */
@Composable
fun GlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(Radius.card),
    tint: Color? = null,
    content: @Composable () -> Unit,
) {
    val p = LocalZNotePalette.current
    val noise = rememberNoiseBrush()
    Box(
        modifier = modifier
            .shadow(
                elevation = 10.dp,
                shape = shape,
                ambientColor = p.shadowLevel3,
                spotColor = p.shadowLevel4,
            )
            .clip(shape)
            .background(tint ?: p.surfaceRaiseStrong)
            .drawWithContent {
                drawContent()
                // 噪点（Overlay 混合，不改变整体明暗，只增加"材质颗粒"）
                drawRect(brush = noise, alpha = 0.05f, blendMode = BlendMode.Overlay)
                // 顶缘高光 —— 2dp 内侧渐变，模拟受光
                drawRect(
                    brush = Brush.verticalGradient(listOf(p.glassTop, Color.Transparent)),
                    size = Size(size.width, 2.dp.toPx()),
                )
                // 双色内缘：左上冷 / 右下暖（原型 dir-16 的边缘色散）
                val hair = 1.dp.toPx()
                drawLine(
                    color = p.edgeCool,
                    start = Offset(0f, 0f),
                    end = Offset(0f, size.height),
                    strokeWidth = hair,
                )
                drawLine(
                    color = p.edgeWarm,
                    start = Offset(size.width, 0f),
                    end = Offset(size.width, size.height),
                    strokeWidth = hair,
                )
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
                    Text(
                        text = title,
                        style = ZNoteType.Body,
                        color = p.textPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (meta != null) {
                        Spacer(Modifier.height(Space.xs))
                        Text(
                            text = meta,
                            style = ZNoteType.Numeral.copy(fontSize = 12.sp),
                            color = p.textTertiary,
                        )
                    }
                }
                trailing?.invoke()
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
    val shape = RoundedCornerShape(percent = 50)
    val bg = if (selected) p.brandCyanWash3 else p.fillWeak3
    val border = if (selected) p.brandCyanEdge2 else p.glassHair
    val ink = if (selected) p.brandCyanInk else p.textSecondary
    Row(
        modifier = modifier
            .clip(shape)
            .background(bg)
            .border(1.dp, border, shape)
            .clickable(onClick = onClick)
            .padding(start = Space.md, end = if (trailing != null) Space.sm else Space.md, top = Space.sm, bottom = Space.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = text, style = ZNoteType.Label, color = ink)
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
    subtitleContent: @Composable (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null,
) {
    val p = LocalZNotePalette.current
    Column(modifier = modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Text(text = title, style = ZNoteType.Display, color = p.textPrimary)
                if (subtitleContent != null) {
                    Spacer(Modifier.height(Space.xs))
                    subtitleContent()
                } else if (subtitle != null) {
                    Spacer(Modifier.height(Space.xs))
                    Text(text = subtitle, style = ZNoteType.Body, color = p.textSecondary)
                }
            }
            if (index != null) {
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
    val shape = RoundedCornerShape(Radius.control)
    val alpha = if (enabled) 1f else 0.4f
    Box(
        modifier = modifier
            .clip(shape)
            .then(
                if (primary) {
                    Modifier.background(
                        Brush.verticalGradient(
                            listOf(p.brandAmberFillTop, p.brandAmberFillBottom),
                        ),
                    )
                } else {
                    Modifier.background(p.surfaceRaiseStrong)
                },
            )
            .border(
                1.dp,
                if (primary) p.brandOnAmber.copy(alpha = 0.30f) else p.glassLine,
                shape,
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = Space.lg, vertical = Space.md),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = ZNoteType.Label,
            color = (if (primary) p.brandOnAmber else p.textPrimary).copy(alpha = alpha),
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