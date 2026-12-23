package app.znote.nav

import android.os.Build
import android.view.RoundedCorner
import android.view.ViewTreeObserver
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView

/**
 * 页面内容的四角裁剪 —— 圆角半径 = **设备屏幕自己的圆角**（`PageClip`）。
 *
 * ## 为什么要有它
 *
 * 手指从屏幕边缘滑返回（预测性返回，未松手）时，navigation-compose 用的是自己的
 * `predictivePopExitTransition`：把整页缩小（`scaleOut` → 0.7）然后消失
 * （见 `Motion.predictiveBackExit` / `ZNoteNavHost`）—— 这是默认动画，用户要保留它，
 * 但缩小时页面的四角是**硬直角**，不像手机屏幕那样圆。
 *
 * `ExitTransition` 没有 shape 可设（Compose 1.12 的 `ExitTransition` 只有
 * Fade / Slide / ChangeSize / Scale / Veil），圆角做不进转场里 → 换一条路：
 * **每个页面的根节点都裁成设备屏幕的圆角**。全屏时看不出来（屏幕的物理圆角本来就
 * 切在同一个位置）；一旦页面被缩小，四个角露出来的就是跟手机一样的弧度。
 *
 * ## 半径从哪来
 *
 * `WindowInsets.getRoundedCorner(position).radius`（API 31+，**不是写死的 dp**）——
 * 每台机器的屏幕圆角各不相同，读到多少就裁多少，「按手机大小自适应」。
 * 没有圆角的设备（多数模拟器）→ 0 → 裁出来仍是直角（= 改造前的行为）。
 * 用 `OnGlobalLayoutListener` 跟随屏幕旋转 / 折叠状态变化重新读取。
 *
 * ⚠️ 半径是 **px**（`RoundedCorner.getRadius()` 的单位），转 dp 时必须走 `Density`。
 */
@Composable
fun PageClip(content: @Composable () -> Unit) {
    val shape = rememberScreenCornerShape()
    Box(
        modifier = Modifier
            .fillMaxSize()
            .clip(shape),
    ) {
        content()
    }
}

/** 设备屏幕的四角圆角 —— `RoundedCornerShape`（顺序：左上 / 右上 / 右下 / 左下）。 */
@Composable
private fun rememberScreenCornerShape(): RoundedCornerShape {
    val radii = rememberScreenCornerRadiiPx()
    val density = LocalDensity.current
    return remember(radii, density) {
        with(density) {
            RoundedCornerShape(
                topStart = radii[0].toDp(),
                topEnd = radii[1].toDp(),
                bottomEnd = radii[2].toDp(),
                bottomStart = radii[3].toDp(),
            )
        }
    }
}

/**
 * 设备屏幕四个角的半径（px）—— 顺序 TL / TR / BR / BL。
 *
 * API 31 以下没有 `getRoundedCorner` → 一律 0（直角）。`rootWindowInsets` 在 view
 * 挂到窗口之前是 null → 先返回 0，挂上后的第一次 layout 会经 `OnGlobalLayoutListener`
 * 读到真值。
 */
@Composable
private fun rememberScreenCornerRadiiPx(): IntArray {
    val view = LocalView.current
    var radii by remember(view) { mutableStateOf(IntArray(4)) }

    DisposableEffect(view) {
        fun read() {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
            val insets = view.rootWindowInsets ?: return
            val next = intArrayOf(
                insets.getRoundedCorner(RoundedCorner.POSITION_TOP_LEFT)?.radius ?: 0,
                insets.getRoundedCorner(RoundedCorner.POSITION_TOP_RIGHT)?.radius ?: 0,
                insets.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_RIGHT)?.radius ?: 0,
                insets.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_LEFT)?.radius ?: 0,
            )
            if (!next.contentEquals(radii)) radii = next
        }

        read()
        val observer = view.viewTreeObserver
        val listener = ViewTreeObserver.OnGlobalLayoutListener { read() }
        observer.addOnGlobalLayoutListener(listener)
        onDispose { observer.removeOnGlobalLayoutListener(listener) }
    }
    return radii
}
