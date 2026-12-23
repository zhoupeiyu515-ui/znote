package app.znote.data

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import app.znote.MainActivity
import app.znote.R
import java.time.Instant
import java.time.ZoneId

/**
 * 到期提醒（S15 最小版）—— 本地到期提醒的**偏好**。
 *
 * 规格（`SPEC-screens.md` S15）：**本地唤醒默认开 / 云端唤醒默认关**。
 * 只存在本机 SharedPreferences，不参与同步、不联网。
 */
object ReminderPrefs {

    private const val PREFS = "reminder"
    private const val KEY_ENABLED = "enabled"

    /** 到期提醒是否开启 —— 默认**开**（本地唤醒默认开）。 */
    fun isEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, true)

    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    /**
     * 每日提醒时刻（本地时间的小时，0–23）—— 默认 [ReminderScheduler.REMINDER_HOUR]（9 点）。
     * 2026-12-22 · C1：提醒时间可调；非法存量值（手改 prefs / 老版本残留）回落 9 点。
     */
    fun hour(context: Context): Int {
        val stored = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getInt(KEY_HOUR, ReminderScheduler.REMINDER_HOUR)
        return ReminderScheduler.normalizeHour(stored)
    }

    /** 写入提醒时刻；非法值回落 9 点（不让坏值进 prefs）。 */
    fun setHour(context: Context, hour: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putInt(KEY_HOUR, ReminderScheduler.normalizeHour(hour)).apply()
    }

    private const val KEY_HOUR = "hour"

    /**
     * 提前提醒天数（设计稿 17「提前提醒」）—— 0 = 到期当天（默认 · 原行为）；
     * 1 / 3 = 提前 N 天开始汇总（判定：due ≤ 今天 + N 天）。
     */
    fun leadDays(context: Context): Int {
        val stored = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getInt(KEY_LEAD_DAYS, ReminderScheduler.LEAD_DAYS_DEFAULT)
        return ReminderScheduler.normalizeLeadDays(stored)
    }

    fun setLeadDays(context: Context, days: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putInt(KEY_LEAD_DAYS, ReminderScheduler.normalizeLeadDays(days)).apply()
    }

    private const val KEY_LEAD_DAYS = "lead_days"

    /**
     * 是否已经**自动请求过**通知权限（只自动请求一次 —— 用户拒绝后不反复弹，
     * 2026-12-22 · B1）。手动拨开关的请求不受这个标记限制。
     */
    fun isPermissionAsked(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_ASKED, false)

    fun setPermissionAsked(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_ASKED, true).apply()
    }

    private const val KEY_ASKED = "notify_permission_asked"
}

/**
 * 到期提醒的调度（S15）—— **每天一次汇总**，不逐条轰炸。
 *
 * - 用 `AlarmManager.setInexactRepeating`（不需要 `SCHEDULE_EXACT_ALARM`）；
 * - ⚠️ **不承诺准点**（`CLAUDE.md` §7.2）：系统省电 / Doze 可能让它晚一点到，
 *   页面上必须如实写这句；
 * - 每天 [ReminderPrefs.hour]（默认 9:00 · 本地时区）触发 [ReminderReceiver] → 当天有到期未完成条目才发一条汇总通知。
 */
object ReminderScheduler {

    const val CHANNEL_ID = "reminder"
    const val NOTIFICATION_ID = 2001
    private const val REQUEST_CODE = 2001

    /** 到点广播的 action（`ReminderReceiver` 用）。 */
    const val ACTION_REMIND = "app.znote.action.REMIND"

    /** 每日提醒时刻的**默认值**（本地时间 · 小时；分钟固定 0）。用户可在 S15 调整（C1）。 */
    const val REMINDER_HOUR = 9

    /** 合法小时 0–23；非法值回落 [REMINDER_HOUR]。 */
    fun normalizeHour(hour: Int): Int = if (hour in 0..23) hour else REMINDER_HOUR

    /** 提前提醒的默认档：0 = 到期当天。 */
    const val LEAD_DAYS_DEFAULT = 0

    /** 提前提醒可选档位（设计稿 17「提前提醒 · 到期当天」）—— 到期当天 / 提前 1 天 / 提前 3 天。 */
    val LEAD_DAYS_OPTIONS = listOf(0, 1, 3)

    /** 非法值回落 [LEAD_DAYS_DEFAULT]。 */
    fun normalizeLeadDays(days: Int): Int = if (days in LEAD_DAYS_OPTIONS) days else LEAD_DAYS_DEFAULT

    /** 提前提醒的显示文案：0 → 到期当天；否则「提前 N 天」。 */
    fun leadLabel(days: Int): String = if (days <= 0) "到期当天" else "提前 $days 天"

    /**
     * 下一个本地 `hour:00` 的时间戳（毫秒）。默认 9:00（[REMINDER_HOUR]）。
     *
     * 纯函数（只依赖 `java.time`）→ JVM 单测可覆盖。
     * 现在正好 `hour:00` 时返回**明天** `hour:00`（避免设置当下立刻触发一次）。
     * 2026-12-22 · C1：`hour` 可传（S15「提醒时间」选择）—— 原来写死 9 点。
     */
    fun nextTriggerAt(
        nowMillis: Long,
        zone: ZoneId = ZoneId.systemDefault(),
        hour: Int = REMINDER_HOUR,
    ): Long {
        val h = normalizeHour(hour)
        val now = Instant.ofEpochMilli(nowMillis).atZone(zone)
        val todayAt = now.toLocalDate().atTime(h, 0).atZone(zone)
        val next = if (now.isBefore(todayAt)) todayAt else todayAt.plusDays(1)
        return next.toInstant().toEpochMilli()
    }

    /**
     * 确保下一次提醒已排上；已关闭则取消。
     *
     * 在 App 启动 / 设置开关切换后调用。`setInexactRepeating` 在重启后会被系统清掉
     * → 由 `BOOT_COMPLETED` 的 [ReminderReceiver] 重新排。
     */
    fun ensureScheduled(context: Context) {
        if (!ReminderPrefs.isEnabled(context)) {
            cancel(context)
            return
        }
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        runCatching {
            am.setInexactRepeating(
                AlarmManager.RTC_WAKEUP,
                nextTriggerAt(System.currentTimeMillis(), hour = ReminderPrefs.hour(context)),
                AlarmManager.INTERVAL_DAY,
                pendingIntent(context),
            )
        }
    }

    /** 取消已排的提醒（关闭开关时用）。 */
    fun cancel(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        runCatching { am.cancel(pendingIntent(context)) }
    }

    private fun pendingIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context,
        REQUEST_CODE,
        Intent(context, ReminderReceiver::class.java).setAction(ACTION_REMIND),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /**
     * 提醒渠道是否被（用户 / 系统）在通知设置里关掉了 —— `importance == IMPORTANCE_NONE`
     * （2026-12-22 · B1）。
     *
     * ⚠️ `NotificationManagerCompat.areNotificationsEnabled()` 只反映 **App 级**开关 ——
     *    渠道被单独关掉时它仍为 true → 页面显示正常、9:00 的通知却被系统静默丢弃。
     *    渠道不存在（还没建过）→ false（不算被关）。
     */
    fun isChannelBlocked(context: Context): Boolean {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return false
        val channel = nm.getNotificationChannel(CHANNEL_ID) ?: return false
        return channel.importance == NotificationManager.IMPORTANCE_NONE
    }

    /** 建通知渠道（IMPORTANCE_DEFAULT —— 汇总提醒要能看到，但不响铃轰炸）。 */
    fun ensureChannel(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "到期提醒",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "到期当天汇总提醒（每天一条）"
            setShowBadge(true)
        }
        nm.createNotificationChannel(channel)
    }

    /**
     * 发一条汇总通知：「有 N 项已到期」（提前提醒档 > 0 时文案换成「N 天内有 N 项到期」）。
     *
     * 调用方负责确认通知权限；这里仍包 try/catch（部分 ROM 的 notify 会抛 SecurityException）。
     */
    fun notifyDue(context: Context, count: Int, leadDays: Int = 0) {
        if (count <= 0) return
        runCatching {
            ensureChannel(context)
            val contentIntent = PendingIntent.getActivity(
                context,
                0,
                Intent(context, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val text = if (leadDays > 0) "$leadDays 天内有 $count 项到期" else "有 $count 项已到期"
            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("到期提醒")
                .setContentText(text)
                .setContentIntent(contentIntent)
                .setAutoCancel(true)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .build()
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        }
    }
}
