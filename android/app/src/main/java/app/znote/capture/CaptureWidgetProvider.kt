package app.znote.capture

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import app.znote.R

/**
 * 捕获入口 ④：桌面小部件。
 *
 * **点一下小部件 → 直接弹输入框** —— 6 个入口里摩擦最低的：
 * 不用开 App、不用找 FAB、不用下拉通知栏。
 *
 * 小部件内容用 XML 布局（`RemoteViews` 只支持 View 子树，不能用 Compose）。
 */
class CaptureWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        for (id in appWidgetIds) {
            appWidgetManager.updateAppWidget(id, buildViews(context))
        }
    }

    private fun buildViews(context: Context): RemoteViews {
        // 点击 → 直接开捕获页。用 PendingIntent 直达 Activity 而非广播，
        // 少一层中转，少一次失败点。
        val pending = PendingIntent.getActivity(
            context,
            0,
            Intent(context, CaptureActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return RemoteViews(context.packageName, R.layout.widget_capture).apply {
            setOnClickPendingIntent(R.id.widget_capture_root, pending)
        }
    }
}
