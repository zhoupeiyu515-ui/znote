package app.znote.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * 状态语义色 —— **唯一不随动态取色变化的一类颜色**。
 *
 * ## 为什么状态色要固定
 *
 * Material You 的动态调色板让 `primary` / `secondary` / `tertiary` 全部随壁纸漂移。
 * 但**状态是语义，不是品牌**：
 *
 * | 状态 | 语义 | 取色 |
 * |---|---|---|
 * | `inbox` 收集箱 | 未处理 → 弱 | `onSurfaceVariant`（动态但只是弱化，不承载识别） |
 * | `open` 进行中 | 正在推进 → 当前活跃 | `primary`（**动态是对的** —— "当前"就该跟系统强调色一致） |
 * | `done` 完成 | 已终结 | **固定的绿** —— 不能因为壁纸是红的，"完成"就变红 |
 *
 * "完成"用固定的语义绿，是这套动态配色里唯一必须钉死的值。
 */
object StatusColor {
    /** 浅色主题下的"完成"色。 */
    val DoneLight = Color(0xFF2E6B4F)

    /** 深色主题下的"完成"色。 */
    val DoneDark = Color(0xFF9CD5AE)
}

/**
 * 取某个状态字面量对应的颜色。
 *
 * @param status 状态字面量（`inbox` / `open` / `done`）
 */
@Composable
fun statusColorOf(status: String): Color = when (status) {
    "inbox" -> MaterialTheme.colorScheme.onSurfaceVariant
    "open" -> MaterialTheme.colorScheme.primary
    "done" -> if (isSystemInDarkTheme()) StatusColor.DoneDark else StatusColor.DoneLight
    else -> MaterialTheme.colorScheme.onSurfaceVariant
}
