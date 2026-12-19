package app.znote.theme

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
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

/**
 * 区块标题 —— **原型 `.sectionlabel`**（16px / 500 / 正文色，中文不转换大小写）+ 可选计数（12px 弱色）。
 */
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
        Text(
            text = text,
            style = ZNoteType.Body.copy(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium),
            color = palette.textPrimary,
        )
        if (trailing != null) {
            Text(
                text = trailing,
                style = ZNoteType.BodySmall.copy(fontSize = 12.sp),
                color = palette.textTertiary,
                modifier = Modifier.padding(start = Space.sm),
            )
        }
    }
}

/**
 * 开关 —— **D35 自建视觉**（M3 的 `Switch` 是 M3 视觉规范的一部分，不许用）。
 *
 * ## 形态
 *
 * ```
 * 轨道 trackWidth × trackHeight，全胶囊；关闭 = `fillWeak4`，打开 = `brandCyan`
 * 滑块 thumbSize 圆形，左侧内缩 thumbInset；打开时滑到右端
 * ```
 *
 * 几何常量在 `SwitchMetrics`（不在这里写裸 dp —— D35 的 token 纪律）。
 *
 * ⚠️ 滑块位移走 `animateDpAsState`（120ms）—— 没有过渡时「点一下换个位置」
 *    看起来像重绘，而开关的**状态变化必须是可见的动作**。
 * ⚠️ **无障碍**：用 `toggleable(role = Role.Switch)`（而不是 `clickable`）——
 *    读屏会播报「开关 / 已关闭」，且整块轨道都是触控区。
 */
@Composable
fun ZNoteSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val p = LocalZNotePalette.current
    val trackShape = CircleShape
    // 位移上限 = 轨道宽 - 两侧内缩 - 滑块直径
    val travel = SwitchMetrics.trackWidth - SwitchMetrics.thumbInset * 2 - SwitchMetrics.thumbSize
    val offsetX by animateDpAsState(
        targetValue = if (checked) travel else 0.dp,
        label = "switchThumb",
    )
    Box(
        modifier = modifier
            .size(SwitchMetrics.trackWidth, SwitchMetrics.trackHeight)
            .clip(trackShape)
            .background(if (checked) p.brandCyan else p.fillWeak4)
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            )
            .padding(SwitchMetrics.thumbInset),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .offset(x = offsetX)
                .size(SwitchMetrics.thumbSize)
                .background(if (checked) p.brandOnCyan else p.textTertiary, CircleShape),
        )
    }
}
