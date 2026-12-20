package app.znote.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.unit.dp

/**
 * 自建消息条（Snackbar）—— **V2.82**。
 *
 * ## 为什么自建
 *
 * 此前直接用 M3 默认 `SnackbarHost`：全宽深色矩形（inverseSurface）+ 4dp 小圆角，
 * 和本项目的圆角 / 玻璃 / 青色调完全不搭（实测截图里像一条黑胶带）。
 *
 * ## 形态
 *
 * - 圆角 `Radius.card`（与玻璃卡一致）· 实底 `overlayMessage`（深 #1B1B23 / 浅白）
 * - 一道细边 `glassHair` · 轻投影
 * - 主文字 `textPrimary`；动作文字 `brandCyan`（可点区域按 `Space.sm/xs` 留足）
 *
 * ⚠️ 不带 `withDismissAction`：FIFO 排队（`SnackbarHostState.showSnackbar`）本身串行，
 *    由 `SnackbarController` 统一设置时长（带动作时 Long）。
 */
@Composable
fun ZNoteSnackbarHost(hostState: SnackbarHostState, modifier: Modifier = Modifier) {
    SnackbarHost(hostState = hostState, modifier = modifier) { data ->
        ZNoteSnackbar(data)
    }
}

@Composable
fun ZNoteSnackbar(data: SnackbarData) {
    val p = LocalZNotePalette.current
    val shape = RoundedCornerShape(Radius.card)
    val action = data.visuals.actionLabel
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.lg)
            .shadow(elevation = 8.dp, shape = shape)
            .clip(shape)
            .background(p.overlayMessage)
            .border(1.dp, p.glassHair, shape)
            .padding(
                start = Space.lg,
                end = if (action != null) Space.sm else Space.lg,
                top = Space.md,
                bottom = Space.md,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = data.visuals.message,
            style = ZNoteType.Body,
            color = p.textPrimary,
            modifier = Modifier.weight(1f),
        )
        if (action != null) {
            Spacer(Modifier.width(Space.xs))
            Text(
                text = action,
                style = ZNoteType.Label,
                color = p.brandCyan,
                modifier = Modifier
                    .clip(RoundedCornerShape(Radius.control))
                    .clickable { data.performAction() }
                    .padding(horizontal = Space.sm, vertical = Space.xs),
            )
        }
    }
}
