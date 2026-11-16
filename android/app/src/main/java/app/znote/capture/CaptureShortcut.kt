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

    /** 快捷方式 ID —— S14 的状态检测要与它对齐，故公开。 */
    const val ID_CAPTURE = "capture"

    private const val PREFS = "shortcuts"
    private const val KEY_PIN_PROMPTED = "pin_prompted"

    /**
     * 首次固定请求（**启动路径**用）—— 只弹一次，用户拒绝后不再打扰。
     *
     * @param context 必须是 **Activity** context —— `requestPinShortcut` 会启动系统的确认 Activity。
     */
    fun requestPinOnce(context: Context) {
        // 先注册动态快捷方式 —— 即使本机不支持「一键固定」，长按图标也必须能看到入口
        ensureDynamicShortcuts(context)

        // 部分 ROM 不支持「请求固定快捷方式」→ 静默跳过，不能因此崩了启动路径
        if (!ShortcutManagerCompat.isRequestPinShortcutSupported(context)) return

        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_PIN_PROMPTED, false)) return
        // 先记再请求 —— 用户拒绝后不该反复弹窗打扰
        prefs.edit().putBoolean(KEY_PIN_PROMPTED, true).apply()

        requestPin(context)
    }

    /**
     * 注册**动态快捷方式** —— 长按桌面图标必现「记一条」。
     *
     * ## 为什么必须有（这是真机发现的坑）
     *
     * `requestPinShortcut` 只是「**请求**固定到桌面」，而部分 ROM（vivo 实测）
     * `isRequestPinShortcutSupported()` 返回 true 却**静默不响应** ——
     * 既不弹确认框、也不抛异常。之前只调它、没注册动态快捷方式，结果是：
     * 用户点「固定到桌面」没反应，**长按图标也看不到「记一条」** → 入口等于不存在。
     *
     * 注册成动态快捷方式后，长按图标**必然**能看到，不依赖 launcher 的 pin 能力。
     */
    fun ensureDynamicShortcuts(context: Context): Boolean {
        // ⚠️ **必须看返回值**（真机定位出来的坑）：`ShortcutManagerCompat`
        //    在到达系统 binder 之前就可能失败，而它是**返回 false 而不是抛异常** ——
        //    只包 try/catch 的话，这种情况一点痕迹都不留。
        //    实测现场：系统内 0 条快捷方式、logcat 里 ShortcutService 一条记录都没有、
        //    App 侧也无异常 → 正是「还没到 binder 就返回了」。
        val ok = try {
            ShortcutManagerCompat.setDynamicShortcuts(context, listOf(buildShortcut(context)))
        } catch (e: Exception) {
            // ⚠️ **不吞异常**（真机的教训）：这里若静默失败，表现为
            //    「S14 显示待开启 → 点按钮没反应 → 长按图标也没有」，
            //    三处现象都指不到原因。留一行日志，至少能查。
            android.util.Log.w("ZNote", "注册动态快捷方式失败：${e.javaClass.simpleName} ${e.message}")
            false
        }

        // 回读系统里的真实结果 —— 区分「注册成功」与「系统收下又丢弃」。
        // 三态一次看全：ok=false（没到系统）/ ok=true 但 dynamic=0（系统丢弃）/ dynamic=1（正常）。
        val live = runCatching {
            ShortcutManagerCompat.getShortcuts(context, ShortcutManagerCompat.FLAG_MATCH_DYNAMIC).size
        }.getOrNull()
        if (ok) {
            // ⚠️ **本机（vivo）实测：INFO 级日志不落盘** —— `logcat -c` 后重启 App，
            //    整个缓冲区只剩 2 行，连 `am start` 的记录都没有，App 进程却活着。
            //    同一台机器上失败分支的 `Log.w` 却能抓到。
            //    ⇒ 「看不到这行」**不能推出「没执行」**；成功与否一律以
            //      `adb shell dumpsys shortcut` 里有没有 `id=capture` 为准。
            //    （排查时优先用 W/E 级：只有这两级在这类 ROM 上稳定可见。）
            android.util.Log.i("ZNote", "动态快捷方式注册返回 true，系统内 dynamic=$live 条")
        } else {
            android.util.Log.w("ZNote", "动态快捷方式注册返回 false，系统内 dynamic=$live 条")
        }
        return ok
    }

    /**
     * 请求固定快捷方式 —— **不检查「只弹一次」标记**。
     *
     * S14（捕获入口设置）的「一键修复」用它：用户是**明确点了「固定到桌面」**，
     * 就该真的弹一次；若走 [requestPinOnce] 会被启动路径留下的标记挡掉
     * （表现为「点了没反应」，比不显示按钮更糟）。
     */
    fun requestPin(context: Context) {
        ensureDynamicShortcuts(context)
        if (!ShortcutManagerCompat.isRequestPinShortcutSupported(context)) return

        // ⚠️ **必须包 try/catch** —— `requestPinShortcut` 会启动系统的确认 Activity，
        //    而各家 ROM 对它的实现差异很大（有的直接抛 `ActivityNotFoundException` /
        //    `IllegalStateException`）。它在**启动路径**上，崩了就是"点图标闪退"。
        //    快捷方式是**锦上添花**的功能，失败只该跳过，不能拖垮启动。
        try {
            ShortcutManagerCompat.requestPinShortcut(context, buildShortcut(context), null)
        } catch (e: Exception) {
            android.util.Log.w("ZNote", "请求固定快捷方式失败：${e.javaClass.simpleName}")
        }
    }

    /** 构造「记一条」快捷方式。 */
    private fun buildShortcut(context: Context): ShortcutInfoCompat =
        ShortcutInfoCompat.Builder(context, ID_CAPTURE)
            .setShortLabel(context.getString(R.string.shortcut_capture_short))
            .setLongLabel(context.getString(R.string.shortcut_capture_long))
            // ⚠️ 用 **App 自己的 launcher 图标**（adaptive icon），不用单独的单色图标：
            // 桌面快捷方式图标按惯例就该是 App 标识，而不是一个看不出属于哪个 App 的通用符号。
            // adaptive icon 由 launcher 自己套遮罩 → 不会出现「容器套容器」的双层圆角。
            .setIcon(IconCompat.createWithResource(context, R.mipmap.ic_launcher))
            // FLAG_ACTIVITY_NEW_TASK —— 从桌面启动需要独立任务栈；
            // **不加 CLEAR_TASK**：那会把已有的 Z-Note 任务栈一起清掉。
            //
            // ⚠️ `setAction` **不能省**：ShortcutInfo 校验 `intent's action must be set`，
            //    显式 Intent 的 action 默认是 null → 构建时抛 NPE，注册永远失败
            //    （详见 CaptureActivity.ACTION_CAPTURE 的注释）。
            .setIntent(
                Intent(context, CaptureActivity::class.java)
                    .setAction(CaptureActivity.ACTION_CAPTURE)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            .build()
}
