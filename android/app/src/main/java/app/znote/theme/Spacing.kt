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

    /** 18dp —— **页边距**（黑白墨稿 spec「页边距 18」· 2026-12-23 新增）。 */
    val page = 18.dp

    /** 24dp —— 区块之间的间隔。 */
    val xl = 24.dp

    /** 32dp —— 空状态的大留白。 */
    val xxl = 32.dp
}

/** 图标尺寸 token —— 固定尺寸的图标。 */
object IconSize {
    /** 20dp —— 属性行右侧的进入箭头（原型 `.prop .chev` 20px）。 */
    val small = 20.dp

    /** 24dp —— 行内图标（列表行 / 顶栏按钮，原型 `.listrow .ic` 24px）。 */
    val medium = 24.dp

    /** 48dp —— 空状态的大图标（原型 `.empty svg` 48px）。 */
    val large = 48.dp
}

/**
 * 圆角 token —— **D35 新增**。
 *
 * M3 有形状层级，但 D35 已放弃 M3 视觉规范，因此圆角改由本项目自己定义。
 */
object Radius {
    /** 16dp —— 输入框、按钮等控件（V2.63：原 12，并入卡片档 → 圆角只剩 16 / 30 两个值）。 */
    val control = 16.dp

    /** 16dp —— 玻璃卡片、列表条。 */
    val card = 16.dp

    /** 30dp —— 底部弹层（黑白墨稿 `.sheet{border-radius:30px 30px 0 0}` · 2026-12-23）。 */
    val sheet = 30.dp

    /** 34dp —— 底部悬浮药丸（= 高 68dp 的一半，即完全胶囊）。 */
    val pill = 34.dp
}

/**
 * 开关几何 —— **T-P0-08**（D35 弃用 M3 视觉后，开关必须自建 → 几何要进 token）。
 *
 * 44 × 26 是 Material 系列开关的通行比例：轨道高 26dp 保证 13dp 圆角仍是全胶囊，
 * 滑块 20dp + 两侧 3dp 内缩 → 视觉上滑块「浮」在轨道里，不贴边。
 */
object SwitchMetrics {
    /** 38dp —— 轨道宽（黑白墨稿 `.switch{width:38px}` · 2026-12-23 由 44 改）。 */
    val trackWidth = 38.dp

    /** 22dp —— 轨道高（= 圆角半径 11dp 的两倍 → 全胶囊）。 */
    val trackHeight = 22.dp

    /** 18dp —— 滑块直径。 */
    val thumbSize = 18.dp

    /** 2dp —— 滑块与轨道边缘的间隙（`.switch::after{top:2px;left:2px;width:18px}`）。 */
    val thumbInset = 2.dp
}

/**
 * 属性行几何 —— **T-P0-24 / T-P1-24**（原型 `prototype/legacy/index.html:1547-1553`）。
 *
 * ⚠️ **标签列宽定死 76dp** —— 原型 `.prop .k{width:76px;flex:0 0 76px}`：
 *    定宽保证多行的值列起始位置一致（否则值的左边缘会随标签字数跳动）。
 */
object PropRow {
    /** 76dp —— 标签列宽（定宽，原型 `.prop .k`）。 */
    val labelWidth = 76.dp
}

/**
 * 底部操作条几何 —— **T-P1-18**（原型 `prototype/legacy/index.html:1565-1570`）。
 *
 * ⚠️ 上下内距 **10dp**（不是 12）—— 原型 `.bottombar{padding:10px var(--space-lg)}`：
 *    底条比常规卡片内距更紧 → 内容区让位给操作按钮。
 */
object BottomBar {
    /** 10dp —— 上下内距。 */
    val verticalPadding = 10.dp

    /** 10dp —— 按钮之间的间隙（S05 的「标记完成 / 更多」用 10，其余用 8）。 */
    val gap = 10.dp
}

/**
 * 半屏面板几何 —— **T-P0-09**（原型 `prototype/legacy/index.html:699-707` + `:726-733`）。
 */
object Sheet {
    /** 36dp —— 顶部拖拽把手宽度（方案 C 档，`.sheet .grab`）。 */
    val grabWidth = 36.dp

    /** 22dp —— 面板底部留白。 */
    val bottomPadding = 22.dp
}

/**
 * 对话框几何 —— **T-P1-19**（原型 `prototype/legacy/index.html:1499-1507`）。
 */
object Dialog {
    /** 280dp —— 对话框宽度（原型 `.dialog{width:280px}`）。 */
    val width = 280.dp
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

    /**
     * 32dp —— 凹口半宽。
     *
     * ⚠️ D58：**必须 < 按钮半径 35dp**，让圆钮把凹口边缘完全盖住。
     *    几何：按钮圆心在药丸顶边下方 9dp（fabLift 26 − 半径 35），
     *    半径 35 的圆与药丸顶边交点 = ±√(35² − 9²) = ±33.8dp。
     *    取 34dp 仍有 1~2px 亚像素缝（实测放大图可见）；收到 32dp 后圆钮边缘压在凹口之外，无缝。
     *    原值 42dp（「露出一圈窝边」）在去掉底栏模糊后缝隙变得明显，用户截图标注「缺了一块」。
     */
    val notchHalfWidth = 32.dp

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


/**
 * 底栏 · 黑白墨稿 D 款几何（2026-12-23）——
 *
 * 设计稿 `prototype/redesign-v2/black-white.html`（320dp 基准）：
 * - 整条完整胶囊 56 高（圆角 28 = 全圆角），在容器里下移 14（容器高 72）
 * - 中央圆 ⌀42，圆顶在容器 y=12（只比胶囊顶高 2）；圆底 y=54，离胶囊底 16
 * - 胶囊顶边在圆两侧被压出内凹弧（fillet 半径 17）→ 见 Dock.kt `dockBarOutline`
 * - ⚠️ 旧的 `Dock.*` 仍服务 legacy 原型（HTML）的几何，**不要混用**
 */
object DockBar {
    val height = 56.dp
    val radius = 28.dp
    val top = 14.dp
    val fabDiameter = 42.dp
    val fabTop = 12.dp
    val pressRadius = 17.dp
    val containerHeight = 72.dp
    val sideMargin = 14.dp
    val bottomMargin = 16.dp
    val tabIconSize = 24.dp
    val tabIconSelectedSize = 22.dp
    val tabBadgeSize = 30.dp
    val tabBadgeRadius = 10.dp
    val tabLabelSize = 10.6.dp
    val fabIconSize = 20.dp
}
