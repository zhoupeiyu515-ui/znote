package app.znote.data

import android.content.Context
import android.content.SharedPreferences
import android.provider.Settings
import app.znote.theme.MotionLevel

/**
 * 动效偏好 —— 设计稿 09「动效」的两个开关（本机偏好，不进库、不跨端）。
 *
 * - `界面动效`（默认 开）：关闭 = 所有动效时长归 0（[MotionLevel.OFF]）；
 * - `减弱动效`（默认 关）：开启 = 时长 ≤50ms + 取消位移（[MotionLevel.REDUCED]）；
 * - 系统 `Settings.Global.ANIMATOR_DURATION_SCALE == 0` → 也视为减弱
 *   （`SPEC-ui.md` §3.6：两者取「任一为关闭即减弱」）。
 *
 * ⚠️ 与 `ThemeStore`（主题）同一类本机偏好 —— 用 `SharedPreferences`，
 *    不写 `type_def` / 数据库（不进同步链路）。
 */
class MotionStore(ctx: Context) {

    private val appCtx: Context = ctx.applicationContext ?: ctx

    /** 直接暴露 prefs —— 供 `MainActivity` 注册变更监听（改开关后立即生效）。 */
    val prefs: SharedPreferences = appCtx.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    /** 界面动效（默认 开）。 */
    var uiMotion: Boolean
        get() = prefs.getBoolean(KEY_UI_MOTION, true)
        set(value) = prefs.edit().putBoolean(KEY_UI_MOTION, value).apply()

    /** 减弱动效（默认 关）。 */
    var reduceMotion: Boolean
        get() = prefs.getBoolean(KEY_REDUCE_MOTION, false)
        set(value) = prefs.edit().putBoolean(KEY_REDUCE_MOTION, value).apply()

    /** 当前应采用的动效档位（读系统动画缩放 + 两个本机开关）。 */
    fun level(): MotionLevel = motionLevelOf(
        uiMotion = uiMotion,
        reduceMotion = reduceMotion,
        systemScale = systemAnimatorScale(appCtx),
    )

    companion object {
        const val NAME = "znote_motion"
        private const val KEY_UI_MOTION = "ui_motion"
        private const val KEY_REDUCE_MOTION = "reduce_motion"

        /** 读系统动画缩放 —— 取不到（ROM 隐藏 / 权限）→ 当 1f（正常）。 */
        fun systemAnimatorScale(ctx: Context): Float = runCatching {
            Settings.Global.getFloat(
                (ctx.applicationContext ?: ctx).contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            )
        }.getOrDefault(1f)

        /** 快捷构造（`MotionStore(context).level()`）。 */
        fun levelOf(ctx: Context): MotionLevel = MotionStore(ctx).level()
    }
}

/**
 * 档位判定（纯函数 → JVM 单测）—— `SPEC-ui.md` §3.6：
 * 系统动画关闭 **或** 应用内「减弱动效」开 → 减弱；「界面动效」关 → 直接关。
 */
fun motionLevelOf(uiMotion: Boolean, reduceMotion: Boolean, systemScale: Float): MotionLevel =
    when {
        !uiMotion -> MotionLevel.OFF
        reduceMotion || systemScale == 0f -> MotionLevel.REDUCED
        else -> MotionLevel.FULL
    }
