package app.znote.diag

import android.content.Context

/**
 * 启动轨迹 —— **崩溃时"崩在哪一步"的定位手段**。
 *
 * ## 为什么需要它
 *
 * 崩溃捕获（[CrashReporter]）只在**未捕获异常**时才有记录。
 * 如果崩溃是 native 层 / 进程被系统杀死 / 记录本身没落盘，
 * 那就**什么线索都没有** —— 用户只看到"闪退"两个字。
 *
 * 所以在启动路径的关键节点写一条"最后已知位置"：
 * 即使崩溃记录丢了，下次启动也能看到**卡在哪一步**。
 *
 * ## 纪律
 *
 * - **同步写盘**（`commit`）：这里要的是"一定落盘"，不是"写得快"。
 *   启动路径只有几个节点，阻塞几十微秒可以接受。
 * - **只写步骤名**，不写任何业务数据（`CLAUDE.md` §7.2）。
 */
object BootTrace {

    private const val PREFS = "znote_boot"
    private const val KEY_STAGE = "stage"

    /** 记录一步。 */
    fun mark(context: Context, stage: String) {
        runCatching {
            context.applicationContext
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_STAGE, stage)
                .commit()
        }
    }

    /** 上一次记录到的步骤（null = 从未记录）。 */
    fun last(context: Context): String? =
        runCatching {
            context.applicationContext
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_STAGE, null)
                ?.takeIf { it.isNotBlank() }
        }.getOrNull()

    /** 清除（确认启动成功后调用，免得下次看到旧步骤误判）。 */
    fun clear(context: Context) {
        runCatching {
            context.applicationContext
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().remove(KEY_STAGE).commit()
        }
    }
}
