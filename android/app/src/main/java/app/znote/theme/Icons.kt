package app.znote.theme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp

/**
 * 细线图标 —— **黑白墨稿（2026-12-23）**。
 *
 * ## 形态
 *
 * 设计稿 `prototype/redesign-v2/black-white.html` 的 `<symbol>` 表：24×24 视口、
 * **中心线 path + 圆头描边**（`stroke-width:1.8`、`linecap/linejoin:round`）。
 * 旧的 Material 填充 path 体系（D35 / T-P1-21）已随黑白墨稿淘汰 —— 不要再加回填充图标。
 *
 * - 描边宽度是 **24 视口单位**（1.8 = 设计稿 `.ic` 的默认值）；画布尺寸变化时随
 *   `scale(size / 24)` 等比缩放，和设计稿的 viewBox 换算一致。
 * - 个别图标带**填充件**（「更多」的三个圆点）—— 由 [fillPathData] 单独给出。
 *
 * ## 设计稿没画的图标
 *
 * `CALENDAR` / `LABEL` / `ERROR_OUTLINE` / `INFO` / `WARNING` / `LINK` / `CATEGORY` /
 * `INBOX` 在设计稿里没有对应 `<symbol>` → 按同一套 24 视口 + 中心线描边的画法补画
 * （风格一致即可，不是设计稿原文）。
 *
 * ## 坐标缩放
 *
 * 所有 path 按 **24×24 视口**书写 → 画布尺寸 != 24dp 时必须把 24 单位映射到整个画布
 * （`theme/Dock.kt` 记过这个真机坑：图标偏左上、画布变大它也不变大）。
 */
enum class ZNoteIcon {
    /** 返回箭头（设计稿 `i-back`）。 */
    BACK,

    /** 竖排三点（设计稿 `i-more`，三个填充圆点）。 */
    MORE,

    /** 右向尖角（设计稿 `i-chev`）。 */
    CHEVRON,

    /** 对勾（设计稿 `i-check`）。 */
    CHECK,

    /** 日历（设计稿未画 · 同风格补画）。 */
    CALENDAR,

    /** 标签（设计稿未画 · 同风格补画）。 */
    LABEL,

    /** 放大镜（设计稿 `i-search`）。 */
    SEARCH,

    /** 收件箱（设计稿未画 · 同风格补画；空状态用）。 */
    INBOX,

    /** 感叹号圆圈（错误 · 设计稿未画 · 同风格补画）。 */
    ERROR_OUTLINE,

    /** 圆圈内的 i（信息 · 设计稿未画 · 同风格补画）。 */
    INFO,

    /** 感叹号三角（警告 · 设计稿未画 · 同风格补画）。 */
    WARNING,

    /** 链接（关联条目 · 设计稿未画 · 同风格补画）。 */
    LINK,

    /** 分类（画布入口 · 设计稿未画 · 同风格补画，沿用四宫格）。 */
    CATEGORY,

    /** 铃铛（设计稿 `i-bell` · S01 刊头的提醒入口）。 */
    BELL,

    /** 加号（设计稿 `i-plus`）。 */
    PLUS,

    /** 关闭叉（设计稿 `i-close`）。 */
    CLOSE,

    /** 图片（设计稿 `i-image` · 附件占位）。 */
    IMAGE,

    /** 盾牌（设计稿 `i-shield` · 身份卡）。 */
    SHIELD,
}

/** 24 视口下的默认描边宽 —— 设计稿 `.ic{stroke-width:1.8}`。 */
const val ICON_STROKE_WIDTH = 1.8f

/**
 * 细线图标 —— 按 24×24 视口渲染 [icon]。
 *
 * @param size 图标边长。
 * @param tint 图标色。
 * @param strokeWidth 24 视口下的描边宽（默认 [ICON_STROKE_WIDTH]；设计稿里
 *   `.plus .ic` 用 2.7、`.primarybtn .ic` 用 2.2，按需传）。
 */
@Composable
fun ZNoteIconView(
    icon: ZNoteIcon,
    modifier: Modifier = Modifier,
    size: Dp = IconSize.medium,
    tint: Color = LocalZNotePalette.current.textSecondary,
    strokeWidth: Float = ICON_STROKE_WIDTH,
) {
    Canvas(modifier = modifier.size(size)) {
        // ⚠️ **必须缩放坐标系** —— path 按 24 单位写死（与 `theme/Dock.kt` 同理）。
        val s = this.size.minDimension / 24f
        scale(scaleX = s, scaleY = s, pivot = Offset.Zero) {
            drawIcon(icon, tint, strokeWidth)
        }
    }
}

private fun DrawScope.drawIcon(icon: ZNoteIcon, tint: Color, strokeWidth: Float) {
    val strokeD = icon.strokePathData()
    if (strokeD != null) {
        val path = PathParser().parsePathString(strokeD).toPath()
        drawPath(
            path = path,
            color = tint,
            style = Stroke(
                width = strokeWidth,
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
            ),
        )
    }
    val fillD = icon.fillPathData()
    if (fillD != null) {
        val path = PathParser().parsePathString(fillD).toPath()
        path.fillType = PathFillType.EvenOdd
        drawPath(path = path, color = tint, style = Fill)
    }
}

/**
 * 描边 path（24×24 视口 · 中心线）。
 *
 * ⚠️ 与 `prototype/redesign-v2/black-white.html` 的 `<symbol>` 逐字同源
 * （`i-back` / `i-chev` / `i-check` / `i-search` / `i-bell` / `i-plus` / `i-close` /
 * `i-image` / `i-shield`）；设计稿未画的图标按同风格补画。
 */
private fun ZNoteIcon.strokePathData(): String? = when (this) {
    ZNoteIcon.BACK ->
        "M19 12H5.2M11.2 5.6 4.8 12l6.4 6.4"
    ZNoteIcon.MORE -> null
    ZNoteIcon.CHEVRON ->
        "M9.3 5.6 15.8 12l-6.5 6.4"
    ZNoteIcon.CHECK ->
        "m5.5 12.6 4.2 4.2L18.6 7.8"
    ZNoteIcon.CALENDAR ->
        "M5 5.5h14A1.5 1.5 0 0 1 20.5 7v12a1.5 1.5 0 0 1-1.5 1.5H5A1.5 1.5 0 0 1 3.5 19V7A1.5 1.5 0 0 1 5 5.5z" +
            "M3.5 10.5h17M8 3.2v4M16 3.2v4"
    ZNoteIcon.LABEL ->
        "M4 6.5A1.5 1.5 0 0 1 5.5 5h7.9c.4 0 .8.2 1.1.5l5.4 6.4a1 1 0 0 1 0 1.3" +
            "l-5.4 6.4c-.3.3-.7.5-1.1.5H5.5A1.5 1.5 0 0 1 4 18.5z" +
            "M8.4 9.6v.01"
    ZNoteIcon.SEARCH ->
        "M17.8 11a6.8 6.8 0 1 1-13.6 0a6.8 6.8 0 1 1 13.6 0zM16.2 16.2l4.4 4.4"
    ZNoteIcon.INBOX ->
        "M4.5 4.5h15A1.5 1.5 0 0 1 21 6v12a1.5 1.5 0 0 1-1.5 1.5h-15A1.5 1.5 0 0 1 3 18V6" +
            "a1.5 1.5 0 0 1 1.5-1.5zM3 13h5.2c0 1.6 1.7 2.8 3.8 2.8s3.8-1.2 3.8-2.8H21"
    ZNoteIcon.ERROR_OUTLINE ->
        "M12 3.2a8.8 8.8 0 1 0 0 17.6a8.8 8.8 0 1 0 0-17.6zM12 7.8v5M12 16.2v.3"
    ZNoteIcon.INFO ->
        "M12 3.2a8.8 8.8 0 1 0 0 17.6a8.8 8.8 0 1 0 0-17.6zM12 11v5.2M12 7.8v.3"
    ZNoteIcon.WARNING ->
        "M12 3.8 21.2 20H2.8zM12 10v4.6M12 17.4v.3"
    ZNoteIcon.LINK ->
        "M10.4 13.6a3.8 3.8 0 0 0 5.4 0l2.8-2.8a3.8 3.8 0 0 0-5.4-5.4l-1.4 1.4" +
            "M13.6 10.4a3.8 3.8 0 0 0-5.4 0l-2.8 2.8a3.8 3.8 0 0 0 5.4 5.4l1.4-1.4"
    ZNoteIcon.CATEGORY ->
        "M5.8 4h3A1.8 1.8 0 0 1 10.6 5.8v3a1.8 1.8 0 0 1-1.8 1.8h-3A1.8 1.8 0 0 1 4 8.8v-3A1.8 1.8 0 0 1 5.8 4z" +
            "M15.2 4h3A1.8 1.8 0 0 1 20 5.8v3a1.8 1.8 0 0 1-1.8 1.8h-3A1.8 1.8 0 0 1 13.4 8.8v-3A1.8 1.8 0 0 1 15.2 4z" +
            "M5.8 13.4h3a1.8 1.8 0 0 1 1.8 1.8v3A1.8 1.8 0 0 1 8.8 20h-3A1.8 1.8 0 0 1 4 18.2v-3a1.8 1.8 0 0 1 1.8-1.8z" +
            "M15.2 13.4h3a1.8 1.8 0 0 1 1.8 1.8v3a1.8 1.8 0 0 1-1.8 1.8h-3A1.8 1.8 0 0 1 13.4 18.2v-3a1.8 1.8 0 0 1 1.8-1.8z"
    ZNoteIcon.BELL ->
        "M6.2 9.4a5.8 5.8 0 0 1 11.6 0c0 3.6 1.4 4.8 1.4 4.8H4.8s1.4-1.2 1.4-4.8z" +
            "M10 17.6a2.1 2.1 0 0 0 4 0"
    ZNoteIcon.PLUS ->
        "M12 5.6v12.8M5.6 12h12.8"
    ZNoteIcon.CLOSE ->
        "M6.6 6.6l10.8 10.8M17.4 6.6 6.6 17.4"
    ZNoteIcon.IMAGE ->
        "M5.7 5h12.6A2.2 2.2 0 0 1 20.5 7.2v9.6A2.2 2.2 0 0 1 18.3 19H5.7A2.2 2.2 0 0 1 3.5 16.8V7.2" +
            "A2.2 2.2 0 0 1 5.7 5zM8.5 8.6a1.4 1.4 0 1 0 0 2.8a1.4 1.4 0 1 0 0-2.8z" +
            "m-3 7.9 4.3-3.8 3 2.5 3.4-3 3.3 3.6"
    ZNoteIcon.SHIELD ->
        "M12 3.2 19.6 6v5.6c0 4.7-3.2 7.6-7.6 8.9-4.4-1.3-7.6-4.2-7.6-8.9V6z" +
            "M9 12l2.2 2.2L15.2 10"
}

/** 填充件（设计稿 `i-more` 的三个圆点 · `fill="currentColor" stroke="none"`）。 */
private fun ZNoteIcon.fillPathData(): String? = when (this) {
    ZNoteIcon.MORE ->
        "M12 3.8a1.5 1.5 0 1 0 0 3a1.5 1.5 0 1 0 0-3z" +
            "M12 10.5a1.5 1.5 0 1 0 0 3a1.5 1.5 0 1 0 0-3z" +
            "M12 17.2a1.5 1.5 0 1 0 0 3a1.5 1.5 0 1 0 0-3z"
    else -> null
}
