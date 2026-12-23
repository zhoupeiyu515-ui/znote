package app.znote.ui

import android.os.Build
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 弹层的**背景虚化层**（V2.96 · 用户灵感；V2.97 起由**所有**弹层共用）。
 *
 * ## 为什么不用 `Modifier.blur` 直接加在背景上
 *
 * Compose 没有 CSS 的 `backdrop-filter` —— `Modifier.blur` 模糊的是「它自己和子节点」。
 * 这里把**背景内容整层**（NavHost + 底栏 + Snackbar）包进这个 Box，
 * `graphicsLayer` 的 `renderEffect` 挂 `BlurEffect` → 模糊的正是「背后那一整屏」。
 * 弹层（`ZNoteSheet` / `ZNoteDialog`）是**兄弟节点**（在它外面的上一层），
 * 画在模糊层之上 → 面板本身保持清晰。
 *
 * ## 进度从哪来
 *
 * [progress] 传 `SheetOverlay.progress`（全局总线）—— 任意弹层宿主（`AnimatedSheetHost` /
 * `AnimatedDialogHost`）打开时把进度上报到那里，多个弹层叠着时取最大值 → **同一时刻只有
 * 一层虚化**。没弹层时进度的 0 → `renderEffect = null`，不占离屏层。
 *
 * ## 为什么在 `graphicsLayer` 里读进度
 *
 * 进度每帧都在变 —— 在组合阶段读会让整棵背景树每帧重组（SPEC-ui §3.8：动画不进重组）。
 * `graphicsLayer { … }` 是**绘制阶段**的快照读取 → 只触发重绘，不触发重组。
 *
 * ## 降级
 *
 * `BlurEffect` 需要 **Android 12（API 31）+**（底层 `RenderEffect`）。
 * 低版本 `supported=false` → 整个分支不执行，背景不模糊；`sheetScrimColor()`
 * 也自动退回原遮罩浓度。**不崩、无额外分支**。
 */
@Composable
fun SheetBackdropBlur(
    progress: State<Float>,
    modifier: Modifier = Modifier,
    blurRadius: Dp = SHEET_BACKDROP_BLUR,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val maxBlurPx = with(density) { blurRadius.toPx() }
    val supported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    Box(
        modifier = modifier.graphicsLayer {
            if (supported) {
                val t = progress.value
                renderEffect = if (t > 0f) {
                    BlurEffect(maxBlurPx * t, maxBlurPx * t, TileMode.Clamp)
                } else {
                    // t == 0 把 effect 清掉 —— 不留「半径 0 的 blur」占着离屏层
                    null
                }
            }
        },
    ) { content() }
}

/** 半屏打开时的最大模糊半径 —— 20dp 刚好「糊到认不出字、还看得出形状」。 */
private val SHEET_BACKDROP_BLUR = 20.dp
