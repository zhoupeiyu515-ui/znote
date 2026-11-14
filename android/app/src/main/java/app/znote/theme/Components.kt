package app.znote.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 状态与分区标记 —— **D35**。
 *
 * 与 D30 相比**保留了这两个**（它们表达的东西 M3 没有对应组件），
 * 但视觉换成 D35 的自建字阶与固定色板。
 */

/**
 * 状态标记 —— **小圆点 + 文字**。
 *
 * 状态同时用**颜色与文字**表达 → 不依赖单一颜色识别（无障碍）。
 */
@Composable
fun StatusDot(
    label: String,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .background(color, CircleShape),
        )
        Text(
            text = label,
            style = ZNoteType.Label,
            color = color,
            modifier = Modifier.padding(start = Space.xs),
        )
    }
}

/** 区块标题 —— 全大写小标签 + 可选的右侧计数。 */
@Composable
fun SectionLabel(
    text: String,
    modifier: Modifier = Modifier,
    trailing: String? = null,
) {
    val palette = LocalZNotePalette.current
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextLabel(text = text)
        if (trailing != null) {
            Text(
                text = trailing,
                style = ZNoteType.Numeral.copy(fontSize = 12.sp),
                color = palette.textTertiary,
                modifier = Modifier.padding(start = Space.sm),
            )
        }
    }
}
