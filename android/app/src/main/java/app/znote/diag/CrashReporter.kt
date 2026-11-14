package app.znote.diag

import android.content.Context
import java.io.PrintWriter
import java.io.StringWriter

/**
 * 崩溃捕获 —— 把「点图标就闪退」变成**下次启动可见的诊断信息**。
 *
 * ## 为什么需要
 *
 * 阶段 A 的启动路径（`Application.onCreate` → 建库）一旦抛异常，进程立刻死亡，
 * 用户只看到「闪退」两个字，既没有堆栈也没日志（Release 构建默认剥离 debug 日志）。
 * 本工具让崩溃变成一个**可读的页面**而不是一具尸体。
 *
 * ## 边界
 *
 * - 只记录**异常类型 + 堆栈**，不记录任何业务数据（CLAUDE.md §7.2：
 *   禁止 value 明文进入日志 / 落盘）。堆栈里只有类名、方法名、行号。
 * - 只写 `SharedPreferences`（应用私有目录），不外发、不上传。
 */
object CrashReporter {

    private const val PREFS = "znote_crash"
    private const val KEY_LAST = "last_crash"

    /** 装上默认异常处理器。必须在任何可能抛异常的初始化**之前**调用。 */
    fun install(context: Context) {
        val appContext = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_LAST, describe(context, thread, throwable))
                    // ⚠️ **必须用 `commit()`（同步写盘），不能用 `apply()`** ——
                    //    `apply()` 是异步写盘，而紧接着的 `previous.uncaughtException()`
                    //    会**立刻杀掉进程** → 写盘还没落盘，记录就丢了。
                    //    丢了的直接后果：**下次启动读不到崩溃记录 → 用户看到的还是"闪退"，
                    //    而不是可读的诊断页** → 永远定位不到问题。
                    //    崩溃时阻塞主线程几十微秒完全可以接受。
                    .commit()
            }
            // 交给系统默认处理器 —— 保持「崩溃后进程死亡」的正常语义，
            // 否则 Android 会认为进程被卡住并弹出 ANR 对话框。
            previous?.uncaughtException(thread, throwable)
        }
    }

    /** 取出上次崩溃的描述；没有则返回 null。 */
    fun lastCrash(context: Context): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_LAST, null)
            ?.takeIf { it.isNotBlank() }

    /** 清掉上次崩溃记录（用户看过之后调用，避免每次启动都弹）。 */
    fun clearLastCrash(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_LAST)
            .apply()
    }

    private fun describe(context: Context, thread: Thread, throwable: Throwable): String {
        val sw = StringWriter()
        throwable.printStackTrace(PrintWriter(sw))
        return buildString {
            // ⚠️ 启动轨迹放在最前面 —— 崩在 Application 之前时，堆栈可能没有有用信息，
            //    但"最后已知步骤"能直接指出崩在哪。
            append("最后步骤: ").append(BootTrace.last(context) ?: "(无)").append('\n')
            append("线程: ").append(thread.name).append('\n')
            append("异常: ").append(throwable.javaClass.name).append('\n')
            append("信息: ").append(throwable.message ?: "(无)").append('\n')
            append("堆栈:\n").append(sw.toString())
        }
    }
}
