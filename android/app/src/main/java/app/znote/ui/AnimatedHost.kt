package app.znote.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import app.znote.nav.Motion

/**
 * 弹层 / 对话框的**进退场动画宿主**（V2.67）。
 *
 * ## 为什么需要它
 *
 * 此前所有弹层都是宿主 `if (state != null) { ZNoteSheet(...) }` 直接挂载 / 卸载——
 * 状态一置 null 组件就**立刻从组合里消失**，`ZNoteSheet` 内部想播退场动画也来不及。
 * 这里把「何时挂载」改成 `AnimatedVisibility`：state 变 null 后先播完 [exit] 再移除。
 *
 * ## 「最后一个非空 state」
 *
 * 退出动画期间 `state` 已经是 null，但内容 lambda 还需要渲染最后一帧的画面
 * （例如「归档 N 条」的 N）。用 `remember` 的普通数组顶住最后一个非空值 ——
 * 故意不用 State（不做重组），退出期间内容保持稳定。
 *
 * ## 用法
 * ```
 * AnimatedSheetHost(state = sheetId) { id -> ZNoteSheet(onDismiss = { sheetId = null }) { … } }
 * ```
 * `state` 为 Boolean 的调用方用 `if (show) Unit else null` 适配。
 */
@Composable
fun <T : Any> AnimatedHost(
    state: T?,
    enter: EnterTransition,
    exit: ExitTransition,
    content: @Composable (T) -> Unit,
) {
    val holder = remember { arrayOfNulls<Any>(1) }
    if (state != null) holder[0] = state
    AnimatedVisibility(
        visible = state != null,
        enter = enter,
        exit = exit,
    ) {
        @Suppress("UNCHECKED_CAST")
        (holder[0] as? T)?.let { content(it) }
    }
}

/**
 * 半屏弹层宿主 —— 上滑 + 淡入 250ms decelerate / 下滑 + 淡出 250ms accelerate。
 * 时长 / 缓动直接复用 `Motion.sheetIn() / sheetOut()`（原本定义了但零调用）。
 */
@Composable
fun <T : Any> AnimatedSheetHost(
    state: T?,
    content: @Composable (T) -> Unit,
) = AnimatedHost(
    state = state,
    enter = Motion.sheetIn(),
    exit = Motion.sheetOut(),
    content = content,
)

/** 对话框宿主 —— 淡入 150ms / 淡出 100ms（`Motion.SHORT` / `Motion.EXTRA_SHORT`）。 */
@Composable
fun <T : Any> AnimatedDialogHost(
    state: T?,
    content: @Composable (T) -> Unit,
) = AnimatedHost(
    state = state,
    enter = fadeIn(tween(durationMillis = Motion.SHORT)),
    exit = fadeOut(tween(durationMillis = Motion.EXTRA_SHORT)),
    content = content,
)
