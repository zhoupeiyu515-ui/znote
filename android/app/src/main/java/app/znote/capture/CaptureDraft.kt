package app.znote.capture

import android.content.Context

/**
 * 「记一条」半屏的**草稿**（V2.118 · 用户反馈）——
 * 输入了文字没点保存就退出（返回 / 切屏），再点「记一条」时上次的字没了。
 *
 * 存在本机 SharedPreferences：它**还没成为一条记录**（不进库、不进同步、不是数据），
 * 只是输入框里那串字。
 *
 * - 每次输入变化就落盘（`apply()` 异步写）→ 被杀进程也不丢
 * - 保存成功后 [clear]（下次打开是空白）
 * - 空串等同清除（不把空草稿留着）
 */
object CaptureDraft {

    private const val PREFS = "capture_draft"
    private const val KEY_TEXT = "text"

    /** 读回上次没保存的草稿（没有 = 空串）。 */
    fun load(context: Context): String =
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_TEXT, "")
            .orEmpty()

    /** 写入草稿（空串 = 清掉）。 */
    fun save(context: Context, text: String) {
        val edit = context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
        if (text.isEmpty()) edit.remove(KEY_TEXT) else edit.putString(KEY_TEXT, text)
        edit.apply()
    }

    /** 清掉草稿（保存成功后调用）。 */
    fun clear(context: Context) = save(context, "")
}
