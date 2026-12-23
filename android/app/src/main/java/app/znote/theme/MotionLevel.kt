package app.znote.theme

import androidx.compose.runtime.staticCompositionLocalOf

/**
 * 动效档位 —— 设计稿 09「动效」两个开关 + `SPEC-ui.md` §3.6「减弱动效」。
 *
 * - [FULL]：正常（默认）；
 * - [REDUCED]：减弱（应用内开关 **或** 系统 `ANIMATOR_DURATION_SCALE == 0` → 任一命中即减弱）
 *   —— 时长压到 ≤50ms、位移取消；
 * - [OFF]：界面动效关闭 → 时长 0（立即切换）。
 *
 * 由 [ZNoteTheme] 通过 [LocalMotionLevel] 下发；[app.znote.nav.Motion] 与弹层宿主读它。
 */
enum class MotionLevel { FULL, REDUCED, OFF }

/**
 * 当前动效档位 —— 默认 [MotionLevel.FULL]（未在 [ZNoteTheme] 内提供时也不崩）。
 */
val LocalMotionLevel = staticCompositionLocalOf { MotionLevel.FULL }
