package app.znote.theme

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * 少量自定义组件 —— **D30 之后只保留 M3 没有的两个**。
 *
 * 其余全部用 M3 标准组件（`Card` / `FilterChip` / `Divider` / `TopAppBar` …）。
 */

/**
 * 状态标记 —— **小圆点 + 文字**。
 *
 * M3 有 `Badge` / `AssistChip`，但它们是"计数"或"可点击筛选"的语义；
 * 这里要表达的是"这条内容处于什么状态"，**圆点 + 文字**更贴切，
 * 且状态同时用颜色与文字表达 → 不依赖单一颜色识别（无障碍）。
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
            style = MaterialTheme.typography.labelMedium,
            color = color,
            modifier = Modifier.padding(start = Space.xs),
        )
    }
}

/** 区块标题 —— M3 `titleMedium` + 可选的右侧计数。 */
@Composable
fun SectionLabel(
    text: String,
    modifier: Modifier = Modifier,
    trailing: String? = null,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (trailing != null) {
            Text(
                text = trailing,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.outline,
                modifier = Modifier.padding(start = Space.sm),
            )
        }
    }
}
