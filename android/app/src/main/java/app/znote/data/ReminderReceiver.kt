package app.znote.data

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import app.znote.ZNoteApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * 到期提醒的广播接收器（S15）。
 *
 * 两类触发：
 * 1. 每天 9:00 的 `ACTION_REMIND`（[ReminderScheduler] 排的闹钟）→ 读库数「到期未完成」
 *    条数 → **汇总一条**通知（没有到期条目就什么都不发）。
 * 2. 系统状态变化 → **重排闹钟**：`BOOT_COMPLETED`（重启后 `setInexactRepeating` 会被清掉）、
 *    `TIMEZONE_CHANGED` / `TIME_SET`（时刻按本地时区算 —— 改时区/改时间后不重排会漂移）、
 *    `MY_PACKAGE_REPLACED`（App 更新后兜底）。**2026-12-22 · B1**：原来只认 BOOT_COMPLETED。
 *
 * ⚠️ 读库在 `goAsync()` 的 IO 协程里做 —— 广播 `onReceive` 在主线程，最多 10 秒要 return。
 */
class ReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            -> {
                ReminderScheduler.ensureScheduled(context)
                return
            }
        }
        if (intent.action != ReminderScheduler.ACTION_REMIND) return
        if (!ReminderPrefs.isEnabled(context)) return
        // 没有通知权限 → 不发（设置页会显示「通知权限未开」并提供跳转）
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val store = (context.applicationContext as? ZNoteApp)?.store ?: return@launch
                // ⚠️ 数**全部**「到期日 ≤ 今天、非终态」的条目（2026-12-22 · B1）——
                //    原来 `listDueOpen()` 默认 limit=100 → 超过 100 条的通知只写「有 100 项」。
                // 提前提醒（设计稿 17）：0 = 到期当天；1 / 3 = due ≤ 今天 + N 天也数进来
                val lead = ReminderPrefs.leadDays(context)
                val count = store.countDueOnOrBefore(LocalDate.now().plusDays(lead.toLong()))
                if (count > 0) ReminderScheduler.notifyDue(context, count, lead)
            } finally {
                pending.finish()
            }
        }
    }
}
