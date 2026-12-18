package app.znote.theme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ExperimentalGraphicsApi
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp

/**
 * 描边图标 —— **T-P1-21：图标体系统一**。
 *
 * ## 为什么是描边而不是填充
 *
 * 原型是**单一体系**：全部图标都是 24×24 的 Material Symbols **填充** path
 * （`prototype/legacy/index.html:1769` 的 `ICON{}` 表 + `:1829` 的 `svg()`）。
 * 而 App 里此前有**两套**：
 * - `theme/Dock.kt:320` 的 `DockIcon` —— 描边（自绘 path）
 * - `ui/HomeScreen.kt:399-404` 的 `Icons.Default.Search` / `Icons.Outlined.Inbox` —— M3 填充图标
 *
 * D35 纪律「视觉层全自建」→ **统一走本组件**，M3 图标不得再进 `ui/`。
 *
 * ## 为什么用「填充 path + 描边渲染」
 *
 * 原型的 path 是 **Material Symbols 的填充轮廓**（不是中心线描边 path）。
 * 若直接照抄并用 `Stroke` 渲染 → 会画出一堆**双线轮廓**（填充图形的边界被描了两遍），
 * 与原型形态不符。因此本组件保留原型的**填充 path**，但渲染时按
 * 「描边风格」处理：**填充路径 + 可选描边**。
 *
 * ⚠️ 两种形态的取舍：
 * - **填充渲染**（`filled = true`）→ 与原型**逐像素同形**（原型就是这么画的）。
 * - **描边渲染**（`filled = false`）→ 走 `EvenOdd` 填充 + 挖内部横线的做法
 *   （与 `theme/Dock.kt:351 drawStrokeIcon` 的实心分支同源）。
 *
 * 默认取**填充** —— 因为原型的权威形态是填充（D61）。
 *
 * ## 坐标缩放
 *
 * 所有 path 按 **24×24 视口**书写 → 画布尺寸 != 24dp 时必须把 24 单位映射到整个画布
 * （`theme/Dock.kt:327-334` 记的是真机踩过的坑：图标偏左上、画布变大它也不变大）。
 */
enum class ZNoteIcon {
    /** 返回箭头。 */
    BACK,

    /** 竖排三点（顶栏「更多」）。 */
    MORE,

    /** 右向尖角（属性行右侧的进入箭头）。 */
    CHEVRON,

    /** 对勾（状态 / 完成）。 */
    CHECK,

    /** 日历（截止日期）。 */
    CALENDAR,

    /** 标签（Tags 属性）。 */
    LABEL,

    /** 放大镜（搜索 / 空状态）。 */
    SEARCH,

    /** 收件箱（空状态）。 */
    INBOX,

    /** 感叹号圆圈（错误 / 空状态）。 */
    ERROR_OUTLINE,

    /** 圆圈内的 i（信息）。 */
    INFO,

    /** 感叹号三角（警告）。 */
    WARNING,

    /** 链接（关联条目）。 */
    LINK,

    /** 分类（画布入口）。 */
    CATEGORY,

    /**
     * 铃铛（S01 刊头的提醒入口）。
     *
     * ⚠️ **图标存在 ≠ 功能存在** —— 提醒层是 T-P0-01（AlarmManager），本轮未落地；
     *    首页点击它只弹「尚未落地」的提示（不编造提醒、也不做死按钮）。
     */
    BELL,
}

/**
 * 描边图标 —— 按 24×24 视口渲染 [icon]。
 *
 * @param size 图标边长。
 * @param tint 图标色。
 * @param filled **填充渲染**（默认，与原型同形）还是描边渲染。
 */
@Composable
fun ZNoteIconView(
    icon: ZNoteIcon,
    modifier: Modifier = Modifier,
    size: Dp = IconSize.medium,
    tint: Color = LocalZNotePalette.current.textSecondary,
    filled: Boolean = true,
) {
    Canvas(modifier = modifier.size(size)) {
        // ⚠️ **必须缩放坐标系** —— path 按 24 单位写死（与 `theme/Dock.kt:327-334` 同理）。
        val s = this.size.minDimension / 24f
        scale(scaleX = s, scaleY = s, pivot = Offset.Zero) {
            drawIcon(icon, tint, filled)
        }
    }
}

@OptIn(ExperimentalGraphicsApi::class)
private fun DrawScope.drawIcon(icon: ZNoteIcon, tint: Color, filled: Boolean) {
    // ⚠️ Material Symbols 的 path 含**字母相对命令**（`h` / `v` / `l` / `c` …）→
    //    必须用真正的 path 解析器，不能用「按空格切数字」的简易算法。
    val path = PathParser().parsePathString(icon.pathData()).toPath()
    if (!filled) {
        // ⚠️ `EvenOdd` 让内部孔洞被挖掉（等价于 SVG 的 `fill-rule="evenodd"`）。
        path.fillType = PathFillType.EvenOdd
    }
    drawPath(path = path, color = tint, style = Fill)
}

/**
 * 图标 path —— **直接取自原型** `prototype/legacy/index.html:1769` 的 `ICON{}` 表。
 *
 * ⚠️ **不许改这些 path** —— 它们是原型形态的一部分（D61：原型管 UI 形态）。
 * 改形态请先改原型，再跑 `python tools/gen_html_css.py`（若涉及 token）。
 */
private fun ZNoteIcon.pathData(): String = when (this) {
    ZNoteIcon.BACK ->
        "M20 11H7.83l5.59-5.59L12 4l-8 8 8 8 1.41-1.41L7.83 13H20v-2z"
    ZNoteIcon.MORE ->
        "M12 8c1.1 0 2-.9 2-2s-.9-2-2-2-2 .9-2 2 .9 2 2 2zm0 2c-1.1 0-2 .9-2 2s.9 2 2 2 2-.9 2-2-.9-2-2-2zm0 6c-1.1 0-2 .9-2 2s.9 2 2 2 2-.9 2-2-.9-2-2-2z"
    ZNoteIcon.CHEVRON ->
        "M10 6L8.59 7.41 13.17 12l-4.58 4.59L10 18l6-6z"
    ZNoteIcon.CHECK ->
        "M9 16.17L4.83 12l-1.42 1.41L9 19 21 7l-1.41-1.41z"
    ZNoteIcon.CALENDAR ->
        "M19 3h-1V1h-2v2H8V1H6v2H5c-1.11 0-1.99.9-1.99 2L3 19c0 1.1.89 2 2 2h14c1.1 0 2-.9 2-2V5c0-1.1-.9-2-2-2zm0 16H5V8h14v11z"
    ZNoteIcon.LABEL ->
        "M17.63 5.84C17.27 5.33 16.67 5 16 5L5 5.01C3.9 5.01 3 5.9 3 7v10c0 1.1.9 1.99 2 1.99L16 19c.67 0 1.27-.33 1.63-.84L22 12l-4.37-6.16z"
    ZNoteIcon.SEARCH ->
        "M15.5 14h-.79l-.28-.27A6.47 6.47 0 0 0 16 9.5 6.5 6.5 0 1 0 9.5 16c1.61 0 3.09-.59 4.23-1.57l.27.28v.79l5 4.99L20.49 19l-4.99-5zm-6 0C7.01 14 5 11.99 5 9.5S7.01 5 9.5 5 14 7.01 14 9.5 11.99 14 9.5 14z"
    ZNoteIcon.INBOX ->
        "M19 3H4.99c-1.11 0-1.98.89-1.98 2L3 19c0 1.1.88 2 1.99 2H19c1.1 0 2-.9 2-2V5c0-1.11-.9-2-2-2zm0 12h-4c0 1.66-1.35 3-3 3s-3-1.34-3-3H4.99V5H19v10z"
    ZNoteIcon.ERROR_OUTLINE ->
        "M11 15h2v2h-2zm0-8h2v6h-2zm.99-5C6.47 2 2 6.48 2 12s4.47 10 9.99 10C17.52 22 22 17.52 22 12S17.52 2 11.99 2zM12 20c-4.42 0-8-3.58-8-8s3.58-8 8-8 8 3.58 8 8-3.58 8-8 8z"
    ZNoteIcon.INFO ->
        "M11 7h2v2h-2zm0 4h2v6h-2zm1-9C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm0 18c-4.41 0-8-3.59-8-8s3.59-8 8-8 8 3.59 8 8-3.59 8-8 8z"
    ZNoteIcon.WARNING ->
        "M1 21h22L12 2 1 21zm12-3h-2v-2h2v2zm0-4h-2v-4h2v4z"
    ZNoteIcon.LINK ->
        "M3.9 12c0-1.71 1.39-3.1 3.1-3.1h4V7H7c-2.76 0-5 2.24-5 5s2.24 5 5 5h4v-1.9H7c-1.71 0-3.1-1.39-3.1-3.1zM8 13h8v-2H8v2zm9-6h-4v1.9h4c1.71 0 3.1 1.39 3.1 3.1s-1.39 3.1-3.1 3.1H14V17h4c2.76 0 5-2.24 5-5s-2.24-5-5-5z"
    ZNoteIcon.CATEGORY ->
        "M12 2l-5.5 9h11L12 2zm0 3.84L13.93 9h-3.87L12 5.84zM17.5 17.5c0 1.38-1.12 2.5-2.5 2.5s-2.5-1.12-2.5-2.5 1.12-2.5 2.5-2.5 2.5 1.12 2.5 2.5zM3 21.5h8v-8H3v8zm2-6h4v4H5v-4z"
    // 原型 `index.html:1795` 的 `bell`（Material Symbols 的 notifications）
    ZNoteIcon.BELL ->
        "M12 22c1.1 0 2-.9 2-2h-4c0 1.1.9 2 2 2zm6-6v-5c0-3.07-1.63-5.64-4.5-6.32V4c0-.83-.67-1.5-1.5-1.5s-1.5.67-1.5 1.5v.68C7.64 5.36 6 7.92 6 11v5l-2 2v1h16v-1l-2-2z"
}
