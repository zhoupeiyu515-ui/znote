package app.znote.capture

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.znote.R

/**
 * 捕获入口 ⑤：**通知胶囊**（D21）。
 *
 * ## 它是什么
 *
 * 通知栏里一条**常驻**通知，点一下直接弹输入框。既是捕获面入口
 * （`SPEC-editor.md` §3.1 把它列在 Share target / 磁贴 / 快捷方式 / 小部件之后），
 * 也是「常驻可见提醒」的验证载体。
 *
 * ## 为什么用前台服务而不是普通通知
 *
 * 普通 `ongoing` 通知在进程被杀后就消失了 —— 而这个功能的价值恰恰是
 * **常驻可见**（D21：「v1 先做通知胶囊而非 overlay，先用它验证『常驻可见提醒』
 * 是不是真需求」）。通知老是被清掉的话，验证的就是个残缺品。
 *
 * ## 边界（不可越界）
 *
 * - 这是**捕获入口**，不是「准时提醒」。定时提醒走 AlarmManager exact alarm
 *   （`CLAUDE.md` §7.2 禁止把「手机后台准时执行」写进任何用户可见承诺）。
 * - 通知正文固定为「点此记一条」。要显示「下一件待办 / 到期提醒」需要唤醒队列
 *   （`PRODUCT-plan.md` §5.8，阶段 B 的另一项），**本轮不做**。
 * - Live Update（Android 16）需要与 shortcut 关联，额外复杂度 —— **后续项**。
 */
object CapsuleNotifier {

    const val CHANNEL_ID = "capsule"
    const val NOTIFICATION_ID = 1001

    /** 通知上的「关闭」action —— 用户一键关掉常驻通知（可关闭是硬要求）。 */
    const val ACTION_DISABLE = "app.znote.action.DISABLE_CAPSULE"

    private const val PREFS = "capsule"
    private const val KEY_ENABLED = "enabled"

    /** 通知权限。API 33 之前通知权限是安装时自动授予的，无需运行时请求。 */
    fun hasPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 33) return true
        return ContextCompat.checkSelfPermission(
            context, Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
    }

    /**
     * 用户是否开启过这条通知。默认 **关** —— 没选择过就不替用户开常驻通知；
     * 由「我的 → 捕获入口」（S14）的「开启通知胶囊」主动开启。
     */
    fun isEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, false)

    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    /**
     * 建通知渠道。
     *
     * **IMPORTANCE_LOW** —— 不弹头、不响铃、不震动，只是安静地待在通知栏。
     * 这是「常驻可见」而不是「打扰」的分界线。
     */
    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.capsule_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = context.getString(R.string.capsule_channel_desc)
            setShowBadge(false)
        }
        nm.createNotificationChannel(channel)
    }

    fun buildNotification(context: Context): Notification {
        // 点整条通知 → 直接弹输入框（捕获面入口）
        val contentIntent = PendingIntent.getActivity(
            context,
            0,
            Intent(context, CaptureActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        // 「关闭」action → 服务收到后停掉自己
        val disableIntent = PendingIntent.getService(
            context,
            1,
            Intent(context, CapsuleService::class.java).setAction(ACTION_DISABLE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.capsule_title))
            .setContentText(context.getString(R.string.capsule_text))
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .setSilent(true)
            .setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            // 锁屏不露出内容 —— 只在解锁后可见
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .addAction(
                R.drawable.ic_notification,
                context.getString(R.string.capsule_disable),
                disableIntent,
            )
            .build()
    }

    /** 启动常驻通知。**必须在 App 处于前台时调用**（Android 12+ 限制后台启动前台服务）。 */
    fun start(context: Context) {
        if (!hasPermission(context)) return
        try {
            // ⚠️ 建渠道也在 try 里 —— 某些 ROM 上 `createNotificationChannel` 会抛，
            //    而它在**启动路径**上，崩了就是"点图标闪退"。
            ensureChannel(context)
        } catch (e: Exception) {
            android.util.Log.w("ZNote", "建通知渠道失败：${e.javaClass.simpleName}")
            return
        }
        try {
            ContextCompat.startForegroundService(
                context,
                Intent(context, CapsuleService::class.java),
            )
        } catch (e: Exception) {
            // ⚠️ Android 12+ 禁止从后台启动前台服务 → ForegroundServiceStartNotAllowedException。
            //    这属于**系统边界**（ROM 行为差异），失败只影响"常驻通知"这一个功能，
            //    绝不能因此让 App 崩 —— 捕获入口 ①~④ 都不依赖它。
            android.util.Log.w("ZNote", "启动通知胶囊服务失败：${e.javaClass.simpleName}")
        }
    }

    /** 停掉常驻通知并清掉开关。 */
    fun stop(context: Context) {
        context.stopService(Intent(context, CapsuleService::class.java))
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
    }
}
