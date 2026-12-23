package app.znote.theme

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset

/**
 * 「小窗口（`ZNoteDialog`）」进出的**入口锚点** —— 最近一次触摸在窗口里的位置（px）。
 *
 * 由 `MainActivity` 的根 Box 在 pointer 的 Initial pass 里记录（只观察、不消费），
 * `ZNoteDialog` 在**首次组合时**抓一份 `remember { LastTouch.position }` 当 `transformOrigin`
 * → 卡片从「点下去的地方」长出来、关闭时缩回原处（用户要的「小窗口整体缩小并归位到入口位置」）。
 *
 * 普通 `var`（不是 State）—— 只在触摸时写，不触发任何重组。
 */
object LastTouch {
    var position: Offset? = null
}

/**
 * 当前弹层（`ZNoteSheet` / `ZNoteDialog`）的**进退场进度**：0f = 完全收起 → 1f = 完全展开。
 *
 * 由 `ui/AnimatedHost.kt` 的 `AnimatedSheetHost` / `AnimatedDialogHost` 提供 ——
 * 它们用 `Animatable` 跑 0 → 1 / 1 → 0，并把进度放进这个 CompositionLocal。
 * **没有宿主时读到的是 null** → 组件按「静止展开（1f）」渲染，给直接 `if` 挂载的
 * 老式调用点兜底（行为与没有动画时一致）。
 */
val LocalSheetProgress = staticCompositionLocalOf<State<Float>?> { null }

/** 背景被虚化时遮罩的减淡系数 —— 0.45 后：深色 66% → 约 30%，浅色 40% → 约 18%。 */
internal const val SCRIM_FACTOR_BLURRED = 0.45f

/**
 * 弹层遮罩色 —— **背景被虚化时减淡**（已经被虚化了，再压一层重灰就白虚化了）。
 * 没有虚化（API < 31 或没有宿主）→ 用原 token。
 *
 * ⚠️ 只读 [LocalSheetProgress] 的**存在性**，不读它的 value —— 不引入额外重组。
 */
@Composable
fun sheetScrimColor(): androidx.compose.ui.graphics.Color {
    val p = LocalZNotePalette.current
    val blurred = LocalSheetProgress.current != null &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    return if (blurred) {
        p.overlayScrim.copy(alpha = p.overlayScrim.alpha * SCRIM_FACTOR_BLURRED)
    } else {
        p.overlayScrim
    }
}

/**
 * 全局「弹层进度」总线（V2.97）—— **根层的背景虚化**（`ui/SheetBackdrop.kt::SheetBackdropBlur`）
 * 在**绘制阶段**读它，不触发重组。
 *
 * ## 为什么是进程内单例
 *
 * 弹层散落在各个屏里（详情 / 类型管理 / 待整理……），而被虚化的「背景内容层」只有根层
 * 那一块（`MainActivity` 包住整个 NavHost 的 `SheetBackdropBlur`）—— 两者隔着一整棵
 * NavHost。用 CompositionLocal 也能传，但要从根一路穿过所有屏幕；这里是单 Activity、
 * 单窗口，直接一个单例最省。
 *
 * ## 多个弹层叠着（半屏上再弹对话框）
 *
 * 每个宿主按键登记自己的进度（[setProgress]），全局进度取**所有登记项的最大值** →
 * 叠两层也只虚化**同一层**背景一次（不存在「糊两遍」）。
 *
 * ⚠️ 宿主卸载时必须 [clear]（`DisposableEffect` 的 onDispose）—— 否则某个屏被直接弹出
 *    返回栈（没播退场动画）时，残留的进度会让背景一直糊着。
 */
object SheetOverlay {
    private val slots = HashMap<Any, Float>()
    private val state = mutableFloatStateOf(0f)

    /** 所有打开着的弹层里的最大进度（0f = 没有弹层）。`SheetBackdropBlur` 在 graphicsLayer 里读它。 */
    val progress: State<Float> get() = state

    fun setProgress(key: Any, value: Float) {
        if (value <= 0f) slots.remove(key) else slots[key] = value
        state.floatValue = slots.values.maxOrNull() ?: 0f
    }

    fun clear(key: Any) {
        slots.remove(key)
        state.floatValue = slots.values.maxOrNull() ?: 0f
    }
}
