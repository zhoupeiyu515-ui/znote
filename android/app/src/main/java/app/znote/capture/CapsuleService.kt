package app.znote.capture

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat

/**
 * 通知胶囊的**前台服务** —— 让那条常驻通知真的常驻。
 *
 * 用 `specialUse` 类型：这个服务不属于任何一种既有类型（不是播放/定位/同步），
 * 它的用途就是「维持一条捕获入口常驻可见」。
 *
 * ⚠️ 个人自用工具、不上架 → Google Play 对 `specialUse` 的用途审核不适用。
 *
 * ## ⚠️ 为什么 `onCreate` 整个包着 try/catch
 *
 * **前台服务里抛异常 = 整个 App 进程被杀** —— 用户看到的就是「点桌面图标闪退」，
 * 而且**调用方抓不到**（`CapsuleNotifier.start()` 的 try/catch 只包住
 * `startForegroundService()` 那一次调用，服务内部的崩溃发生在另一个执行流）。
 *
 * 这个服务是**锦上添花**的功能（常驻通知），崩了最多是没有常驻通知，
 * **绝不能拖垮整个 App**。
 */
class CapsuleService : Service() {

    override fun onCreate() {
        super.onCreate()
        try {
            CapsuleNotifier.ensureChannel(this)
            // ⚠️ 必须在 5 秒内调用 startForeground，否则系统抛
            //    ForegroundServiceDidNotStartInTimeException 并杀掉进程。
            //
            // ⚠️⚠️ **必须用 `ServiceCompat.startForeground`，不能用两参数的
            //    `startForeground(id, notification)`** ——
            //    **Android 14+（API 34）起，两参数版本在 manifest 声明了
            //    `foregroundServiceType` 时会抛 `IllegalArgumentException`**：
            //    调用传入的类型与 manifest 声明的不一致就被拒。
            //    官方推荐 `ServiceCompat.startForeground(..., FOREGROUND_SERVICE_TYPE_MANIFEST)`
            //    —— 让系统用 manifest 里声明的类型。
            //
            //    ⚠️ 这一条曾经导致「点桌面图标就闪退」：服务在 `onCreate` 里抛异常
            //    → 进程被杀 → 调用方的 try/catch 完全看不到。
            ServiceCompat.startForeground(
                this,
                CapsuleNotifier.NOTIFICATION_ID,
                CapsuleNotifier.buildNotification(this),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MANIFEST,
            )
        } catch (e: Exception) {
            // 兜底：服务起不来就停掉自己，别让进程陪葬
            android.util.Log.w("ZNote", "通知胶囊服务启动失败：${e.javaClass.simpleName}")
            stopSelf()
        }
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
        runCatching {
            NotificationManagerCompat.from(this).notify(
                CapsuleNotifier.NOTIFICATION_ID,
                CapsuleNotifier.buildNotification(this),
            )
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
