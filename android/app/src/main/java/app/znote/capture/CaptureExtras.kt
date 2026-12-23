package app.znote.capture

import android.content.Context
import android.content.ClipboardManager

/**
 * S14 的**应用内**捕获入口的本机开关（设计稿 16）：
 *
 * - **剪贴板建议**：打开「记一条」时若剪贴板有文字 → 给一键粘贴的提示条。
 *
 * 这是 App 内部能力（不需要系统权限）→ 存本机 SharedPreferences，默认关闭。
 */
object CaptureExtraPrefs {

    private const val PREFS = "capture_extras"
    private const val KEY_CLIPBOARD = "clipboard"

    /** 剪贴板建议开关。默认关。 */
    fun clipboardEnabled(context: Context): Boolean =
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_CLIPBOARD, false)

    fun setClipboardEnabled(context: Context, on: Boolean) {
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_CLIPBOARD, on).apply()
    }
}

/**
 * 读剪贴板里的第一段文字（`null` = 没开 / 空 / 非文本）。
 *
 * ⚠️ Android 10+ 只有**前台应用**能读剪贴板 —— 这里只在「记一条」面板打开时调（App 在前台）。
 */
fun readClipboardText(context: Context): String? {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return null
    val clip = cm.primaryClip ?: return null
    if (clip.itemCount == 0) return null
    val text = runCatching { clip.getItemAt(0).coerceToText(context)?.toString() }.getOrNull() ?: return null
    return text.trim().takeIf { it.isNotEmpty() }
}
