package app.znote.capture

import android.app.Service
import android.content.Intent
import android.os.IBinder
import androidx.core.app.NotificationManagerCompat

/**
 * 通知胶囊的**前台服务** —— 让那条常驻通知真的常驻。
 *
 * 用 `specialUse` 类型：这个服务不属于任何一种既有类型（不是播放/定位/同步），
 * 它的用途就是「维持一条捕获入口常驻可见」。
 *
 * ⚠️ 个人自用工具、不上架 → Google Play 对 `specialUse` 的用途审核不适用。
 */
class CapsuleService : Service() {

    override fun onCreate() {
        super.onCreate()
        CapsuleNotifier.ensureChannel(this)
        // ⚠️ 必须在 5 秒内调用 startForeground，否则系统抛
        //    ForegroundServiceDidNotStartInTimeException 并杀掉进程。
        startForeground(
            CapsuleNotifier.NOTIFICATION_ID,
            CapsuleNotifier.buildNotification(this),
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == CapsuleNotifier.ACTION_DISABLE) {
            // 用户主动关掉 → 记下开关状态，停服务，撤掉通知
            CapsuleNotifier.setEnabled(this, false)
            stopSelf()
            NotificationManagerCompat.from(this).cancel(CapsuleNotifier.NOTIFICATION_ID)
            return START_NOT_STICKY
        }
        // START_STICKY：进程被杀后系统会重建服务 → 通知重新出现，「常驻」才成立。
        // 重建时 intent 为 null，这里不能假设它带 action。
        NotificationManagerCompat.from(this).notify(
            CapsuleNotifier.NOTIFICATION_ID,
            CapsuleNotifier.buildNotification(this),
        )
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
