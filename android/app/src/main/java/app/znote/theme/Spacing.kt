package app.znote.theme

import androidx.compose.ui.unit.dp

/**
 * 间距 token —— **D30 起保留、D35 继续沿用**（与视觉方案无关）。
 *
 * 4 的倍数。跨端同样适用（阶段 E 的 Web 侧从 `design-tokens.json` 导出 CSS 变量）。
 */
object Space {
    /** 4dp —— 同一元素内部的极小间隙。 */
    val xs = 4.dp

    /** 8dp —— 图标与文字之间、芯片之间。 */
    val sm = 8.dp

    /** 12dp —— 元素内边距（紧凑）。 */
    val md = 12.dp

    /** 16dp —— 页面左右边距、卡片内边距（标准）。 */
    val lg = 16.dp

    /** 24dp —— 区块之间的间隔。 */
    val xl = 24.dp

    /** 32dp —— 空状态的大留白。 */
    val xxl = 32.dp
}

/** 图标尺寸 token —— 固定尺寸的图标（空状态大图标）。 */
object IconSize {
    /** 空状态的大图标。 */
    val large = 48.dp
}

/**
 * 圆角 token —— **D35 新增**。
 *
 * M3 有形状层级，但 D35 已放弃 M3 视觉规范，因此圆角改由本项目自己定义。
 */
object Radius {
    /** 10dp —— 输入框、按钮等控件。 */
    val control = 10.dp

    /** 12dp —— 玻璃卡片、列表条。 */
    val card = 12.dp

    /** 20dp —— 底部弹层。 */
    val sheet = 20.dp

    /** 34dp —— 底部悬浮药丸（= 高 68dp 的一半，即完全胶囊）。 */
    val pill = 34.dp
}

/**
 * 底部悬浮栏（Dock）几何 —— **D35 新增**。
 *
 * 数值来自参考图（`prototype/architecture.html` 的下凹槽方案 A），**几何必须整体照搬**：
 *
 * - 药丸高 68dp、圆角 24dp（**小于高度一半 34dp** → 切角胶囊，非完全胶囊）
 * - 中央圆形按钮直径 70dp，**上探 26dp**（球底沉进药丸 44dp）
 * - 顶边被按钮压出马鞍凹口：半宽 42dp、深 32dp，
 *   两端用**贝塞尔 S 曲线**接入直边（切线水平 → **不能出现尖角**）
 * - 药丸左右各留 16dp、离底 8dp
 *
 * **凹口轮廓必须用 path 一次画完整形状**（药丸 + 凹口），
 * 描边会顺着凹口弧线走；**不要用 mask 挖洞** —— mask 切边是硬边 + 锯齿，
 * 1.25× 缩放下会出现明显锯齿环。
 */
object Dock {
    /** 68dp —— 药丸高度。 */
    val height = 68.dp

    /** 70dp —— 中央圆形按钮直径。 */
    val fabDiameter = 70.dp

    /** 26dp —— 按钮顶端高出药丸顶边的距离（其余 44dp 沉进药丸）。 */
    val fabLift = 26.dp

    /** 42dp —— 凹口半宽（比按钮半径 35dp 宽 → 露出一圈窝边）。 */
    val notchHalfWidth = 42.dp

    /** 32dp —— 凹口深度。 */
    val notchDepth = 32.dp

    /**
     * 16dp —— 药丸左右各留的边距。
     *
     * ⚠️ 曾是 35dp：四格中「待整理」是 3 个字（12sp + 0.18em 字距 ≈ 42.5dp），
     *    35dp 边距下每格只有 ~42.5dp → **正好溢出折行**，把图标顶得高低不齐（真机实测确认）。
     *    收到 16dp 后每格 ~52dp，三字能单行放下。
     */
    val sideMargin = 16.dp

    /** 8dp —— 药丸离屏幕底部的距离（原 16dp，真机上显得离底边过远）。 */
    val bottomMargin = 8.dp

    /** 18dp —— tab 区域（4 格 + 中间缺口）的左右内边距。 */
    val tabPadding = 18.dp

    /** 28dp —— 底栏 tab 图标尺寸（**不随屏宽缩放**，低于 24dp 认不清）。 */
    val tabIconSize = 28.dp

    /** 11dp —— 底栏 tab 文字字号（比 `ZNoteType.Label` 的 12sp 小，让图标成为主体）。 */
    val tabLabelSize = 11.dp

    /** 3dp —— tab 下方选中圆点直径。 */
    val tabDotSize = 3.dp

    /** 26dp —— 中央捕获键图标尺寸（**不随屏宽缩放**）。 */
    val fabIconSize = 26.dp

    /** 24dp —— 药丸圆角（**切角胶囊**：小于高度一半 40dp，不是完全胶囊）。 */
    val pillRadius = 24.dp
}
