package app.znote.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.znote.data.ReminderPrefs
import app.znote.data.ReminderScheduler
import app.znote.theme.FootNote
import app.znote.theme.GlassBackdrop
import app.znote.theme.ListCard
import app.znote.theme.ListRow
import app.znote.theme.ListSectionLabel
import app.znote.theme.LocalZNotePalette
import app.znote.theme.Space
import app.znote.theme.ZNoteButton
import app.znote.theme.ZNoteDialog
import app.znote.theme.ZNoteDialogTextAction
import app.znote.theme.ZNoteSwitch
import app.znote.theme.ZNoteTopBar
import app.znote.theme.ZNoteType

/**
 * S15 · 唤醒与提醒（`settings/reminder`）—— **最小可用版**。
 *
 * 目前只有一件事：**本地到期提醒**（默认开）。
 * - 每天 9:00（本地时间）由 [ReminderScheduler] 的 `AlarmManager` 闹钟触发 →
 *   当天有「到期未完成」条目才发**一条汇总通知**（「有 N 项已到期」），不逐条轰炸；
 * - 不联网、不上传；云端唤醒（AI / 推送）仍是阶段 D，未做；
 * - ⚠️ **不承诺准点**：系统省电 / Doze 可能让提醒晚一点到 —— 页面上如实写出来
 *   （`CLAUDE.md` §7.2 禁止把「手机后台准时执行」写进用户可见承诺）。
 */
@Composable
fun ReminderScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val palette = LocalZNotePalette.current
    var enabled by remember { mutableStateOf(ReminderPrefs.isEnabled(context)) }
    // 2026-12-22 · C1/C2：每日提醒时刻（本地小时 0–23，默认 9）—— 用户可 ±1 小时调整
    var hour by remember { mutableStateOf(ReminderPrefs.hour(context)) }
    var canNotify by remember { mutableStateOf(notificationsAllowed(context)) }
    // 黑白墨稿 17：「每日汇总时间」行可点 → 弹 0–23 的小时选择
    var showHourPicker by remember { mutableStateOf(false) }
    // 黑白墨稿 17：「提前提醒」行（到期当天 / 提前 1 天 / 提前 3 天）
    var leadDays by remember { mutableStateOf(ReminderPrefs.leadDays(context)) }
    var showLeadPicker by remember { mutableStateOf(false) }
    val hourLabel = "%02d:00".format(hour)

    // 打开提醒但通知权限没给 → 先申请（API 33+）；拒绝后页面上给「去开通知权限」按钮
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        canNotify = notificationsAllowed(context)
        if (granted) ReminderScheduler.ensureScheduled(context)
    }
    // 从系统设置返回 → 重新看权限（否则开了权限回来还显示「未开」）
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        canNotify = notificationsAllowed(context)
    }

    // 2026-12-22 · B1：进屏时
    //  （a）确保渠道已建 —— 系统「通知设置」里才看得到「到期提醒」这一项；
    //  （b）提醒默认是「开」但通知权限默认没授权 → 首次进本屏自动请求一次
    //      （只自动一次：prefs 记 asked；拒绝后靠下面的红字 + 按钮，不反复弹）。
    LaunchedEffect(Unit) {
        runCatching { ReminderScheduler.ensureChannel(context) }
        canNotify = notificationsAllowed(context)
        if (enabled && !canNotify && Build.VERSION.SDK_INT >= 33 &&
            !ReminderPrefs.isPermissionAsked(context)
        ) {
            ReminderPrefs.setPermissionAsked(context)
            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    /** 改提醒时刻：写偏好 + 已开启时立刻按新时间重排（同一 PendingIntent → 替换旧闹钟）。 */
    fun setHour(next: Int) {
        val h = ReminderScheduler.normalizeHour(((next % 24) + 24) % 24)
        if (h == hour) return
        hour = h
        ReminderPrefs.setHour(context, h)
        if (enabled) ReminderScheduler.ensureScheduled(context)
    }

    fun toggle(next: Boolean) {
        enabled = next
        ReminderPrefs.setEnabled(context, next)
        if (next) {
            ReminderScheduler.ensureScheduled(context)
            if (!canNotify && Build.VERSION.SDK_INT >= 33) {
                permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        } else {
            ReminderScheduler.cancel(context)
        }
    }

    GlassBackdrop(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Space.page),
        ) {
            Spacer(Modifier.height(Space.md))

            ZNoteTopBar(title = "唤醒与提醒", onBack = onBack)

            // 设计稿 17 的副标题：每天 09:00 汇总一条 · 不承诺准点
            Text(
                text = "每天 $hourLabel 汇总一条 · 不承诺准点",
                style = ZNoteType.BodySmall.copy(fontSize = 12.5.sp, lineHeight = 18.sp),
                color = palette.textSecondary,
            )

            Spacer(Modifier.height(14.dp))

            // 黑白墨稿 `.listcard`：开关行 + 时间行（点行 → 弹小时选择）
            ListCard {
                ListRow(
                    label = "到期提醒",
                    trailing = {
                        ZNoteSwitch(checked = enabled, onCheckedChange = { toggle(it) })
                    },
                )
                ListRow(
                    label = "每日汇总时间",
                    meta = hourLabel,
                    chevron = true,
                    showDivider = true,
                    onClick = { showHourPicker = true },
                )
                ListRow(
                    label = "提前提醒",
                    meta = ReminderScheduler.leadLabel(leadDays),
                    chevron = true,
                    showDivider = true,
                    onClick = { showLeadPicker = true },
                )
            }

            if (enabled && !canNotify) {
                Spacer(Modifier.height(Space.sm))
                Text(
                    // 2026-12-22 · B1：区分「App 级通知权限没开」和「系统把「到期提醒」渠道关了」
                    text = if (ReminderScheduler.isChannelBlocked(context)) {
                        "系统设置里把「到期提醒」这个通知类别关掉了 —— 提醒发不出来。"
                    } else {
                        "通知权限还没开 —— 提醒发不出来。"
                    },
                    style = ZNoteType.BodySmall,
                    color = palette.brandDanger,
                )
                Spacer(Modifier.height(Space.xs))
                ZNoteButton(
                    text = "去开通知权限",
                    primary = false,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        runCatching { context.startActivity(intent) }
                    },
                )
            }

            // 设计稿 17「云端」段：未落地的占位行（不可点 · 0.55 降权）
            ListSectionLabel("云端")
            ListCard {
                ListRow(
                    label = "云端唤醒",
                    meta = "规划中",
                    trailing = {
                        ZNoteSwitch(checked = false, onCheckedChange = {}, enabled = false)
                    },
                    // 占位行视觉降权 0.55（同「我的」页 PLACEHOLDER_ROW_ALPHA 的口径）
                    modifier = Modifier.alpha(0.55f),
                )
            }

            FootNote("提醒只在本地计算，不联网 · 系统省电策略可能让提醒晚一点到")

            Spacer(Modifier.height(Space.xxl))
        }
    }

    // 「每日汇总时间」的小时选择（0–23 · 6×4 网格）
    if (showHourPicker) {
        ZNoteDialog(
            title = "每日汇总时间",
            onDismiss = { showHourPicker = false },
            content = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (row in 0 until 4) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (col in 0 until 6) {
                                val h = row * 6 + col
                                val selected = h == hour
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(percent = 50))
                                        .background(if (selected) palette.surfaceSoft else Color.Transparent)
                                        .clickable {
                                            setHour(h)
                                            showHourPicker = false
                                        }
                                        .padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = "%02d".format(h),
                                        style = ZNoteType.BodySmall.copy(fontSize = 12.sp),
                                        color = if (selected) palette.brandCyanInk else palette.textSecondary,
                                    )
                                }
                            }
                        }
                    }
                }
            },
            actions = {
                ZNoteDialogTextAction(text = "取消", onClick = { showHourPicker = false })
            },
        )
    }

    // 「提前提醒」选择：到期当天 / 提前 1 天 / 提前 3 天（设计稿 17）
    if (showLeadPicker) {
        ZNoteDialog(
            title = "提前提醒",
            onDismiss = { showLeadPicker = false },
            content = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (d in ReminderScheduler.LEAD_DAYS_OPTIONS) {
                        val selected = d == leadDays
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(percent = 50))
                                .background(if (selected) palette.surfaceSoft else Color.Transparent)
                                .clickable {
                                    leadDays = d
                                    ReminderPrefs.setLeadDays(context, d)
                                    showLeadPicker = false
                                }
                                .padding(vertical = 10.dp, horizontal = 14.dp),
                        ) {
                            Text(
                                text = ReminderScheduler.leadLabel(d),
                                style = ZNoteType.BodySmall.copy(fontSize = 12.sp),
                                color = if (selected) palette.brandCyanInk else palette.textSecondary,
                            )
                        }
                    }
                }
            },
            actions = {
                ZNoteDialogTextAction(text = "取消", onClick = { showLeadPicker = false })
            },
        )
    }
}

/**
 * 系统层面是否允许本 App 发通知（API 33+ 的运行时权限也反映在这里）。
 * 2026-12-22 · B1：还要看**提醒渠道**没被关（`areNotificationsEnabled()` 只反映 App 级）。
 */
private fun notificationsAllowed(context: Context): Boolean =
    NotificationManagerCompat.from(context).areNotificationsEnabled() &&
        !ReminderScheduler.isChannelBlocked(context)
