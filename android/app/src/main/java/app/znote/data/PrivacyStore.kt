package app.znote.data

import android.content.Context

/**
 * 明文出设备**两档开关**的本机偏好（S17 · `SPEC-core-crypto.md` §0.2.5 · D32）。
 *
 * ## 为什么是 SharedPreferences，不是数据表
 *
 * 两个开关都是**本机偏好**（「这台设备上的这个用户，允不允许 A / B 档」），
 * 不是业务数据 —— 照 `theme/ThemeStore` / [OnboardingStore] 的同一模式：
 *
 * - 写进库 = 要进同步链路（每个字段都得处理 LWW / 冲突），
 *   而「这台设备允不允许外发」**本来就不该跨端同步**（另一台设备的授权是另一件事）；
 * - 也不该进 `type_def` —— 那是**扩展 core 的数据模型**（`CLAUDE.md` §3.2 禁止）。
 *
 * ## 两档必须各自独立、默认关闭（§0.2.5.4 硬性约束）
 *
 * - [aiA] **A 档 · 后台自动**（AI 自动分类 / 整理时**恒为单条**「待分类文本」出设备）；
 * - [aiB] **B 档 · 用户主动批量**（当场勾选 ≤10 条、正文合计 ≤32KB、**逐次确认**、**不记忆授权**）。
 *
 * 两个键**分开存**（不是位掩码 / 不是单个枚举）—— 关掉 B 档不能顺带把 A 档也关掉，
 * 反之亦然（「**都可一键关闭**」不等于「只能一起关」）。
 *
 * ⚠️ **默认关闭**（新装设备一个字节都不外发）。读取失败也按**关闭**处理
 *    （`runCatching` + `getOrDefault(false)`）—— 隐私开关的降级方向只能是更保守。
 *
 * ⚠️ **这里只持久化偏好**：真正的 AI 出设备行为属**阶段 D**（`PRODUCT-plan.md` §7）。
 *    在此之前这两个开关**不触达任何网络代码** —— 见 [app.znote.ui.PrivacyScreen]。
 */
class PrivacyStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** A 档 · 后台自动。默认 `false`（关闭）。 */
    var aiA: Boolean
        get() = runCatching { prefs.getBoolean(KEY_AI_A, false) }.getOrDefault(false)
        set(value) = prefs.edit().putBoolean(KEY_AI_A, value).apply()

    /** B 档 · 用户主动批量。默认 `false`（关闭）。 */
    var aiB: Boolean
        get() = runCatching { prefs.getBoolean(KEY_AI_B, false) }.getOrDefault(false)
        set(value) = prefs.edit().putBoolean(KEY_AI_B, value).apply()

    /** 明文窗口时长（分钟 · 设计稿 18「窗口时长 5 分钟」）。默认 [DEFAULT_WINDOW_MINUTES]。 */
    var windowMinutes: Int
        get() = runCatching { prefs.getInt(KEY_WINDOW_MIN, DEFAULT_WINDOW_MINUTES) }
            .getOrDefault(DEFAULT_WINDOW_MINUTES)
            .let { normalizeWindowMinutes(it) }
        set(value) = prefs.edit().putInt(KEY_WINDOW_MIN, normalizeWindowMinutes(value)).apply()

    companion object {
        /** SharedPreferences 文件名。 */
        const val PREFS_NAME = "znote_privacy"

        /** 键：A 档（后台自动）。 */
        const val KEY_AI_A = "ai_a"

        /** 键：B 档（用户主动批量）。 */
        const val KEY_AI_B = "ai_b"

        /** 键：明文窗口时长（分钟）。 */
        const val KEY_WINDOW_MIN = "window_minutes"

        /** 明文窗口时长的默认值（5 分钟）与可选档位（设计稿 18）。 */
        const val DEFAULT_WINDOW_MINUTES = 5
        val WINDOW_MINUTE_OPTIONS = listOf(1, 5, 15)

        /** 非法值回落 [DEFAULT_WINDOW_MINUTES]。 */
        fun normalizeWindowMinutes(min: Int): Int =
            if (min in WINDOW_MINUTE_OPTIONS) min else DEFAULT_WINDOW_MINUTES

        /** 时长显示文案：「5 分钟」。 */
        fun windowLabel(min: Int): String = "$min 分钟"

        /**
         * 两档状态摘要 —— **纯函数**（不碰 Android API → 可 JVM 单测）。
         *
         * 形态照原型 S17：`A 档开 · B 档关`。给 S13「我的」那一行的 meta 用
         * —— 用户不进本屏也能看出**有没有东西被允许出设备**。
         *
         * ⚠️ 两档**都要写出来**（即使都关）：只写「已关闭」两档一关一看不出是哪档关的，
         *    而这两档的隐私成本完全不同（A 档是后台自动，B 档是每次确认）。
         */
        fun summary(aiA: Boolean, aiB: Boolean): String =
            "A 档${onOff(aiA)} · B 档${onOff(aiB)}"

        private fun onOff(on: Boolean): String = if (on) "开" else "关"
    }
}
