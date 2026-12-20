package app.znote.data

import android.content.Context

/**
 * 首次设置向导（S22）的**本机偏好** —— 照 `theme/ThemeStore` 的模式。
 *
 * ## 为什么是 SharedPreferences，不是新数据表（D31）
 *
 * 这两项都是**本机偏好**，不是业务数据：
 * - [completed] 说的是「这台设备上的人走完向导了没有」—— 换设备 / 换人都不该跟着同步；
 * - [defaultTypeId] 是「这台设备上，新捕获先落哪个类型」的**默认值**，
 *   与 `type_def`（类型定义本身）无关 —— 类型是数据（D31），**「默认选哪个」不是**。
 *
 * 写进库会引出两个真问题：① 要进同步链路（同步的每个字段都得处理 LWW / 冲突，
 * 为一个纯偏好付这份代价换不到任何正确性）；② 要在 `type_def` 里加字段
 * → 那是**扩展 core 的数据模型**，`CLAUDE.md` §3.2 禁止。
 *
 * ⚠️ **这里不存恢复码** —— 恢复码是 seed 本身，必须经 AndroidKeyStore 加密
 *    （见 [SeedStore]）。`CLAUDE.md` §7.2：seed 不进明文存储 / 日志 / 剪贴板。
 */
class OnboardingStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** 向导是否已走完。默认 `false`（新装 = 没走完）。 */
    var completed: Boolean
        get() = runCatching { prefs.getBoolean(KEY_COMPLETED, false) }.getOrDefault(false)
        set(value) = prefs.edit().putBoolean(KEY_COMPLETED, value).apply()

    /**
     * 首次设置里选的「默认类型」；`null` = 用户点了「跳过」/ 还没选过。
     *
     * ⚠️ **读到的值不保证仍然有效** —— 类型可以被删掉。取用时必须过
     *    [DefaultTypePick.pick]（找不到就回落 `NoteStore.DEFAULT_TYPE_ID`）。
     */
    var defaultTypeId: String?
        get() = runCatching { prefs.getString(KEY_DEFAULT_TYPE, null) }.getOrNull()
        set(value) = prefs.edit().putString(KEY_DEFAULT_TYPE, value).apply()

    companion object {
        /** SharedPreferences 文件名。 */
        const val PREFS_NAME = "znote_onboarding"

        /** 键：向导是否走完。 */
        const val KEY_COMPLETED = "completed"

        /** 键：默认类型的 typeId（可缺省）。 */
        const val KEY_DEFAULT_TYPE = "default_type_id"
    }
}
