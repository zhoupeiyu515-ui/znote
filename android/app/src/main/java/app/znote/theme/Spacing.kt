package app.znote.theme

import androidx.compose.ui.unit.dp

/**
 * 间距 token —— **D30 之后唯一保留的自定义 token 组**。
 *
 * M3 有形状层级与配色，但**没有间距 token** —— 而布局规范是需要的。
 * 这组值与 M3 隐含的栅格一致（4 的倍数），与动态取色无关，跨端同样适用。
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
