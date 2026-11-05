package app.znote.capture

import android.content.Intent
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/**
 * 捕获入口 ②：QS 快捷磁贴。
 *
 * 零特殊权限（用户手动把磁贴拖到下拉通知栏即可）。
 * 覆盖「任何 App 里一键唤起输入」这个核心诉求 —— 也是 Gboard IME spike 失败时的兜底方案
 * （`DESIGN-decisions.md` D21）。
 */
class CaptureTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        qsTile?.state = Tile.STATE_INACTIVE
    }

    override fun onClick() {
        super.onClick()
        val intent = Intent(this, CaptureActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivityAndCollapse(
            android.app.PendingIntent.getActivity(
                this,
                0,
                intent,
                android.app.PendingIntent.FLAG_IMMUTABLE or
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT,
            ),
        )
    }
}
