package app.znote.capture

import android.content.Context
import android.content.Intent
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import app.znote.R

/**
 * 捕获入口 ②：桌面快捷方式。
 *
 * **用动态快捷方式 + 主动请求固定，而不是 Manifest 里的静态快捷方式**：
 * - 静态快捷方式要把 `targetPackage` 写死在 XML 里，而 debug 构建的
 *   applicationId 是 `app.znote.debug`、release 是 `app.znote` → 写死就只对其中一个有效；
 *   动态方式在代码里用 `Intent(context, CaptureActivity::class.java)` 构造，
 *   **包名自动正确**（`Context` 用的是当前进程的包名）。
 * - `requestPinShortcut` 让系统弹一次确认框，用户点一下就固定到桌面 →
 *   之后长按桌面图标即可「记一条」，不用先进 App。
 */
object CaptureShortcut {

    private const val ID_CAPTURE = "capture"
    private const val PREFS = "shortcuts"
    private const val KEY_PIN_PROMPTED = "pin_prompted"

    /**
     * 请求把「记一条」快捷方式固定到桌面。**只在首次调用时弹系统确认框**。
     *
     * @param context 必须是 **Activity** context —— `requestPinShortcut` 会启动系统的确认 Activity。
     */
    fun requestPinOnce(context: Context) {
        // 部分 ROM 不支持「请求固定快捷方式」→ 静默跳过，不能因此崩了启动路径
        if (!ShortcutManagerCompat.isRequestPinShortcutSupported(context)) return

        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_PIN_PROMPTED, false)) return
        // 先记再请求 —— 用户拒绝后不该反复弹窗打扰
        prefs.edit().putBoolean(KEY_PIN_PROMPTED, true).apply()

        val info = ShortcutInfoCompat.Builder(context, ID_CAPTURE)
            .setShortLabel(context.getString(R.string.shortcut_capture_short))
            .setLongLabel(context.getString(R.string.shortcut_capture_long))
            // ⚠️ 用 **App 自己的 launcher 图标**（adaptive icon），不用单独的单色图标：
            // 桌面快捷方式图标按惯例就该是 App 标识，而不是一个看不出属于哪个 App 的通用符号。
            // adaptive icon 由 launcher 自己套遮罩 → 不会出现「容器套容器」的双层圆角。
            .setIcon(IconCompat.createWithResource(context, R.mipmap.ic_launcher))
            // FLAG_ACTIVITY_NEW_TASK —— 从桌面启动需要独立任务栈；
            // **不加 CLEAR_TASK**：那会把已有的 Z-Note 任务栈一起清掉。
            .setIntent(
                Intent(context, CaptureActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            .build()

        // ⚠️ **必须包 try/catch** —— `requestPinShortcut` 会启动系统的确认 Activity，
        //    而各家 ROM 对它的实现差异很大（有的直接抛 `ActivityNotFoundException` /
        //    `IllegalStateException`）。它在**启动路径**上，崩了就是"点图标闪退"。
        //    快捷方式是**锦上添花**的功能，失败只该跳过，不能拖垮启动。
        try {
            ShortcutManagerCompat.requestPinShortcut(context, info, null)
        } catch (e: Exception) {
            android.util.Log.w("ZNote", "请求固定快捷方式失败：${e.javaClass.simpleName}")
        }
    }
}
