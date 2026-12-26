package app.znote.ui

import android.Manifest
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.znote.capture.CapsuleNotifier
import app.znote.capture.CaptureEntries
import app.znote.capture.CaptureExtraPrefs
import app.znote.capture.CaptureShortcut
import app.znote.capture.CaptureWidgetProvider
import app.znote.theme.FootNote
import app.znote.theme.GlassBackdrop
import app.znote.theme.GlassStrip
import app.znote.theme.ListCard
import app.znote.theme.ListRow
import app.znote.theme.LocalZNotePalette
import app.znote.theme.Space
import app.znote.theme.StatusDot
import app.znote.theme.ZNoteButton
import app.znote.theme.ZNoteSwitch
import app.znote.theme.ZNoteTopBar
import app.znote.theme.ZNoteType

/**
 * S14 · 捕获入口设置（`settings/capture`）。
 *
 * ## 为什么是「状态 + 快速开启」，不是「开关」
 *
 * 6 个入口是**系统级注册**（Share target / QS 磁贴 / 小部件 / 快捷方式），
 * 应用侧的「禁用」只能靠 `setComponentEnabledSetting`，副作用是**已添加的
 * 小部件与快捷方式会一起失效**。规格要的是「让用户发现并开启」，
 * 而不是提供一条把功能弄坏的路 —— 所以本屏不做开关。
 *
 * ## 状态从哪来
 *
 * 全部来自 [CaptureEntries.detect]（官方 API；ROM 不暴露的项如实报「未知」）。
 * 从系统设置返回时会重新检测 —— 否则用户开完权限回来看到还是「待开启」，
 * 会以为没生效。
 */
@Composable
fun CaptureSettingsScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var entries by remember { mutableStateOf(CaptureEntries.detect(context)) }
    val palette = LocalZNotePalette.current

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        entries = CaptureEntries.detect(context)
    }

    // 开启通知胶囊需要通知权限（API 33+ 运行时权限）——
    // 用户意图先落盘（setEnabled(true)），权限到手立即启动常驻通知。
    val capsulePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) CapsuleNotifier.start(context)
        entries = CaptureEntries.detect(context)
    }

    fun enableCapsule() {
        CapsuleNotifier.setEnabled(context, true)
        if (CapsuleNotifier.hasPermission(context)) {
            CapsuleNotifier.start(context)
        } else {
            capsulePermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        entries = CaptureEntries.detect(context)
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

            ZNoteTopBar(title = "捕获入口", onBack = onBack)

            // 黑白墨稿 16 的副标题：已启用 N / M
            // ⚠️ V2.123：与「我的 → 捕获入口」共用 `CaptureEntries.summary` ——
            //    两处各写一遍必然漂移（上一轮就是这样：这里 /7、我的写死 /6）。
            Text(
                text = CaptureEntries.summary(entries),
                style = ZNoteType.BodySmall.copy(fontSize = 12.5.sp, lineHeight = 18.sp),
                color = palette.textSecondary,
            )

            Spacer(Modifier.height(14.dp))

            // 黑白墨稿 16：一张 listcard 装全部入口；
            // **应用内**入口（剪贴板建议）用开关（设计稿 16 的 switch 形态），
            // 系统入口仍走「状态 + 点行快速开启」（系统侧不做关闭开关）。
            ListCard {
                entries.forEachIndexed { index, entry ->
                    val appSwitch = entry.id == "clipboard"
                    if (appSwitch) {
                        ListRow(
                            label = entry.title,
                            meta = stateLabel(entry.state),
                            showDivider = index > 0,
                            trailing = {
                                ZNoteSwitch(
                                    checked = entry.state == CaptureEntries.State.READY,
                                    onCheckedChange = { on ->
                                        CaptureExtraPrefs.setClipboardEnabled(context, on)
                                        entries = CaptureEntries.detect(context)
                                    },
                                )
                            },
                        )
                    } else {
                        val canAct = entry.fix != CaptureEntries.Fix.NONE
                        ListRow(
                            label = entry.title,
                            meta = stateLabel(entry.state),
                            chevron = canAct,
                            showDivider = index > 0,
                            onClick = if (canAct) {
                                {
                                    if (entry.fix == CaptureEntries.Fix.ENABLE_CAPSULE) {
                                        enableCapsule()
                                    } else {
                                        runFix(context, entry.fix)
                                    }
                                    entries = CaptureEntries.detect(context)
                                }
                            } else {
                                null
                            },
                        )
                    }
                }
            }

            Spacer(Modifier.height(Space.sm))
            Text(
                text = "点一行可快速开启对应入口。系统入口不做关闭开关（会让已添加的小部件 / 快捷方式一起失效）；通知胶囊可在通知上随时关掉。",
                style = ZNoteType.BodySmall.copy(fontSize = 12.5.sp, lineHeight = 20.sp),
                color = palette.textSecondary,
            )

            FootNote("入口越多，记一条越顺手")

            // V2.67：本页是从「我的」进入的二级页（底栏不显示）→ 不再预留底栏高度，
            //        只留普通底部余量（原来有一整条 Dock 高度的空白）
            Spacer(Modifier.height(Space.xxl))
        }
    }
}

/**
 * 状态文案 —— 颜色 + 文字双通道（无障碍）。
 *
 * ⚠️ V2.123：`UNKNOWN` 原来直接印「未知」—— 那是内部枚举词（V2.100 走查小问题 13：
 *    「『快捷设置磁贴：未知』我看不出是要我去开，还是它没法检测」）。
 *    改成用户能懂的说法「无法检测」，具体原因由该行下方的 `detail` 说明
 *    （例：磁贴 = 「系统未暴露磁贴列表 · 请到通知栏编辑里自行确认」）。
 *    其余两个状态词不动。
 */
private fun stateLabel(state: CaptureEntries.State): String = when (state) {
    CaptureEntries.State.READY -> "已就绪"
    CaptureEntries.State.NEED_ACTION -> "待开启"
    CaptureEntries.State.UNKNOWN -> "无法检测"
}

@Composable
private fun stateColor(state: CaptureEntries.State): Color {
    val p = LocalZNotePalette.current
    return when (state) {
        CaptureEntries.State.READY -> p.brandCyan
        CaptureEntries.State.NEED_ACTION -> p.brandAmber
        CaptureEntries.State.UNKNOWN -> p.textTertiary
    }
}

private fun fixLabel(fix: CaptureEntries.Fix): String = when (fix) {
    CaptureEntries.Fix.PIN_WIDGET -> "添加到桌面"
    CaptureEntries.Fix.PIN_SHORTCUT -> "固定到桌面"
    CaptureEntries.Fix.NOTIFICATION_SETTINGS -> "去开通知权限"
    CaptureEntries.Fix.ENABLE_CAPSULE -> "开启通知胶囊"
    CaptureEntries.Fix.ENABLE_CLIPBOARD -> "开启剪贴板建议"
    CaptureEntries.Fix.NONE -> ""
}

/**
 * 执行「一键修复」。
 *
 * ⚠️ 每一次系统调用都包 `runCatching`：这些跳转会跨出本进程，
 *    各家 ROM 的实现差异很大（`ActivityNotFoundException` / `SecurityException`），
 *    而入口设置页**不能因为「跳转失败」就崩**。
 */
private fun runFix(context: Context, fix: CaptureEntries.Fix) {
    when (fix) {
        CaptureEntries.Fix.PIN_WIDGET -> {
            val manager = AppWidgetManager.getInstance(context)
            if (manager.isRequestPinAppWidgetSupported) {
                runCatching {
                    manager.requestPinAppWidget(
                        ComponentName(context, CaptureWidgetProvider::class.java),
                        null,
                        null,
                    )
                }
            }
        }

        CaptureEntries.Fix.PIN_SHORTCUT -> CaptureShortcut.requestPin(context)

        CaptureEntries.Fix.NOTIFICATION_SETTINGS -> {
            val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(intent) }
        }

        // 需要在 Composable 里拿权限 launcher，由屏内直接处理（不经过 runFix）
        CaptureEntries.Fix.ENABLE_CAPSULE -> Unit

        // 应用内开关（列表里走 ZNoteSwitch；这里兜底供点行路径用）
        CaptureEntries.Fix.ENABLE_CLIPBOARD -> CaptureExtraPrefs.setClipboardEnabled(context, true)

        CaptureEntries.Fix.NONE -> Unit
    }
}
