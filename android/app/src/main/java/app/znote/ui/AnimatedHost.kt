package app.znote.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import app.znote.nav.Motion
import app.znote.theme.LocalMotionLevel
import app.znote.theme.LocalSheetProgress
import app.znote.theme.MotionLevel
import app.znote.theme.SheetOverlay

/**
 * 弹层 / 对话框的**进退场宿主**（V2.67 引入，V2.97 改为进度驱动）。
 *
 * ## 为什么不再用 `AnimatedVisibility`
 *
 * 弹层内部要**分开**动：遮罩原地淡、面板 / 卡片自己动（V2.96 的 `ZNoteSheet.progress`）。
 * `AnimatedVisibility` 的 enter/exit 只能作用于**整块内容**（一起 slide / fade）→ 遮罩会被
 * 面板带着一起上下滑（V2.96 修掉的那个「灰幕跟着走」）。所以宿主的职责改成：
 *
 *   1. **生命周期**：`state != null` 挂载 → 播退场（1 → 0）直到进度归零才卸载；
 *      退场期间用「最后一个非空 state」顶住内容（同一个 state 的最后一帧不能丢）。
 *   2. **进度**：一个 `Animatable` 0 → 1 / 1 → 0，通过 [LocalSheetProgress] 下发
 *      （`ZNoteSheet` / `ZNoteDialog` 读它 → 遮罩 alpha / 面板位移 / 卡片缩放）。
 *   3. **背景虚化**：把进度同步给 [SheetOverlay]（根层的 `SheetBackdropBlur` 读它）。
 *   4. **画在哪**：内容经 [OverlayPortal] 注册到**根层**渲染（`SheetBackdropBlur` 之外）——
 *      否则屏内弹层会被包住整个 NavHost 的虚化一起糊掉（V2.97 实测）。
 *
 * 时长 / 缓动复用 `Motion`（[Motion.MEDIUM] / [Motion.SHORT] / [Motion.EXTRA_SHORT]）：
 * 半屏 250ms Decelerate / Accelerate（SPEC-ui §3.3「底部弹层」），对话框 150/100ms。
 *
 * ## 「最后一个非空 state」
 *
 * 退出动画期间 `state` 已经是 null，但内容 lambda 还需要渲染最后一帧的画面
 * （例如「归档 N 条」的 N）。用 `remember` 的普通数组顶住最后一个非空值 ——
 * 故意不用 State（不做重组），退出期间内容保持稳定。
 */

/**
 * 宿主共用内核 —— 返回（进度 State, 是否挂载）。
 *
 * @param visible `state != null`
 * @param enterMs 进场时长（ms）
 * @param exitMs 退场时长（ms）
 */
@Composable
private fun rememberOverlayProgress(
    visible: Boolean,
    enterMs: Int,
    exitMs: Int,
): Pair<State<Float>, Boolean> {
    val progress = remember { Animatable(0f) }
    var mounted by remember { mutableStateOf(visible) }
    // 动效档位（设计稿 09 / SPEC-ui §3.6）：减弱 → ≤50ms；界面动效关 → 0（立即切换）
    val level = LocalMotionLevel.current
    val enterSpec = when (level) {
        MotionLevel.FULL -> enterMs
        MotionLevel.REDUCED -> minOf(enterMs, Motion.REDUCED_MAX_MS)
        MotionLevel.OFF -> 0
    }
    val exitSpec = when (level) {
        MotionLevel.FULL -> exitMs
        MotionLevel.REDUCED -> minOf(exitMs, Motion.REDUCED_MAX_MS)
        MotionLevel.OFF -> 0
    }

    LaunchedEffect(visible) {
        if (visible) {
            mounted = true
            progress.animateTo(1f, tween(enterSpec, easing = Motion.Decelerate))
        } else if (mounted) {
            // 动画中途被打断（快速开 → 关 → 开）→ animateTo 从当前位置走向新目标，不跳变
            progress.animateTo(0f, tween(exitSpec, easing = Motion.Accelerate))
            mounted = false
        }
    }

    val progressState = remember { derivedStateOf { progress.value } }

    // 上报全局进度 → 根层的背景虚化（SheetBackdropBlur 在 graphicsLayer 里读）
    val key = remember { Any() }
    LaunchedEffect(Unit) {
        snapshotFlow { progress.value }.collect { SheetOverlay.setProgress(key, it) }
    }
    DisposableEffect(Unit) {
        onDispose { SheetOverlay.clear(key) }
    }

    return progressState to mounted
}

/**
 * 半屏弹层宿主 —— 进度驱动（0 → 1，[Motion.MEDIUM] = 250ms）。
 *
 * 用法不变：
 * ```
 * AnimatedSheetHost(state = sheetId) { id -> ZNoteSheet(onDismiss = { sheetId = null }) { … } }
 * ```
 */
@Composable
fun <T : Any> AnimatedSheetHost(
    state: T?,
    content: @Composable (T) -> Unit,
) {
    val holder = remember { arrayOfNulls<Any>(1) }
    if (state != null) holder[0] = state

    val (progress, mounted) = rememberOverlayProgress(
        visible = state != null,
        enterMs = Motion.MEDIUM,
        exitMs = Motion.MEDIUM,
    )
    if (!mounted) return

    // ⚠️ **不就地渲染** —— 注册进根层的 OverlayPortal（NavHost 子树之外）来画。
    //    否则屏内弹层会被 SheetBackdropBlur（包住整个 NavHost）一起糊掉（V2.97 实测）。
    val key = remember { Any() }
    val entry: @Composable () -> Unit = {
        CompositionLocalProvider(LocalSheetProgress provides progress) {
            @Suppress("UNCHECKED_CAST")
            (holder[0] as? T)?.let { content(it) }
        }
    }
    SideEffect { OverlayPortal.set(key, entry) }
    DisposableEffect(key) { onDispose { OverlayPortal.remove(key) } }
}

/** 对话框宿主 —— 进度驱动（进场 / 退场均 [Motion.SHORT] = 150ms；退场 100→150 · V2.98 缩小归位要看得见过程）。 */
@Composable
fun <T : Any> AnimatedDialogHost(
    state: T?,
    content: @Composable (T) -> Unit,
) {
    val holder = remember { arrayOfNulls<Any>(1) }
    if (state != null) holder[0] = state

    val (progress, mounted) = rememberOverlayProgress(
        visible = state != null,
        // V2.98：退场 100 → 150ms —— 小窗口「缩小归位」要看得到过程（原 100ms 太仓促）
        enterMs = Motion.SHORT,
        exitMs = Motion.SHORT,
    )
    if (!mounted) return

    // 同 AnimatedSheetHost：经 OverlayPortal 在根层渲染（不被背景虚化糊到）
    val key = remember { Any() }
    val entry: @Composable () -> Unit = {
        CompositionLocalProvider(LocalSheetProgress provides progress) {
            @Suppress("UNCHECKED_CAST")
            (holder[0] as? T)?.let { content(it) }
        }
    }
    SideEffect { OverlayPortal.set(key, entry) }
    DisposableEffect(key) { onDispose { OverlayPortal.remove(key) } }
}
