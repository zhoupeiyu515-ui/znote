package app.znote.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/**
 * 底部操作条 —— **T-P1-18**（原型 `prototype/legacy/index.html:1565-1570`）。
 *
 * ## 形态（原型为准，D61）
 *
 * ```
 * .bottombar{
 *   flex:0 0 auto;display:flex;gap:var(--space-sm);padding:10px var(--space-lg);
 *   border-top:1px solid var(--outline-variant);background:var(--surface);
 * }
 * .bottombar .chip{flex:1;justify-content:center}
 * ```
 *
 * 即：**上边框 + 上下 10dp / 左右 16dp 内距 + 表面底色 + 内部按钮等分撑满**。
 *
 * ⚠️ **底条固定在屏幕底部**，不随内容滚动 —— 调用方需把它放在
 *    「滚动区 + 底条」的两层结构里（`Column { Box(weight=1f){滚动内容}; BottomBar {…} }`）。
 */
@Composable
fun BottomBar(
    modifier: Modifier = Modifier,
    /** 按钮之间的间隙 —— 默认 8dp（S05 的「标记完成 / 更多」用 10dp）。 */
    gap: androidx.compose.ui.unit.Dp = Space.sm,
    content: @Composable RowScope.() -> Unit,
) {
    val p = LocalZNotePalette.current
    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(p.glassHair),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.surfaceBase)
                // ⚠️ **必须避让系统导航栏**（三键导航的 126px 高，2026-12-19 模拟器实测）——
                //    不避让时「标记完成 / 更多」的下半截压在 navigationBars 里：
                //    点按钮中心会被系统当成 Home 键（直接回桌面）。背景在之前铺满到底，
                //    这里只把内容抬到导航栏上方。
                .navigationBarsPadding()
                .padding(
                    horizontal = Space.lg,
                    vertical = BottomBar.verticalPadding,
                ),
            horizontalArrangement = Arrangement.spacedBy(gap),
            verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
    }
}

/**
 * 底条里的**主操作按钮** —— 占满剩余宽度（原型 `.bottombar .chip{flex:1}`）。
 *
 * ⚠️ **不是 `ZNoteButton`** —— `ZNoteButton` 是「琥珀实心」的旧主按钮样式，
 *    而原型的 `.btn.full` 是**青色实心**（D62：主操作用 `--primary`）。
 *    本轮不改造 `ZNoteButton`（T-P1-26 的范围），底条用**独立的青色按钮**，
 *    避免动到已在用的 10 处 `ZNoteButton` 调用点。
 */
@Composable
fun BottomBarPrimaryButton(
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val p = LocalZNotePalette.current
    val shape = RoundedCornerShape(Radius.control)
    Box(
        modifier = modifier
            .clip(shape)
            .background(if (enabled) p.brandCyan else p.fillWeak3)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = Space.md),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = ZNoteType.Label,
            color = if (enabled) p.brandOnCyan else p.textTertiary,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * 底条里的**次操作按钮** —— 宽度由调用方决定（原型 `.btn.tonal` + `flex:0 0 auto`）。
 */
@Composable
fun BottomBarSecondaryButton(
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val p = LocalZNotePalette.current
    val shape = RoundedCornerShape(Radius.control)
    Box(
        modifier = modifier
            .clip(shape)
            .background(p.surfaceRaiseStrong)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = Space.lg, vertical = Space.md),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = ZNoteType.Label,
            color = if (enabled) p.textPrimary else p.textTertiary,
            textAlign = TextAlign.Center,
        )
    }
}
