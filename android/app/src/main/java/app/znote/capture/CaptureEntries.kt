package app.znote.capture

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.pm.ShortcutManagerCompat

/**
 * S14 · 捕获入口的**状态检测**（`SPEC-screens.md` S14）。
 *
 * ## 为什么集中在一处
 *
 * 6 个入口的实现散在 5 个文件里（ShareTarget / Tile / Shortcut / Widget / Capsule），
 * 但「它现在能不能用」是同一个问题 —— 集中检测，S13 的摘要与 S14 的详情
 * 才不会各算各的（两处各写一份必然漂移）。
 *
 * ## 检测能力的诚实边界（不猜）
 *
 * - **分享菜单**：应用侧**无法查询**自己是否出现在系统分享列表里 → 恒报「就绪」，
 *   并在文案里给一次性说明。
 * - **QS 磁贴**：只能读 `Settings.Secure.sysui_qs_tiles`（SystemUI 的非公开 key）。
 *   少数 ROM 返回 null / 空串 → 报 [State.UNKNOWN]，**不猜成「未添加」**。
 * - 其余四项都有官方 API，如实检测。
 */
object CaptureEntries {

    enum class State {
        /** 已就绪：现在就能用。 */
        READY,

        /** 缺一步用户操作。 */
        NEED_ACTION,

        /** 无法判断（ROM 不暴露信息）—— 不猜。 */
        UNKNOWN,
    }

    /** 「一键修复」的类型 —— UI 按它分发，本对象**不直接启动 Activity**（不可测）。 */
    enum class Fix {
        NONE,
        PIN_WIDGET,
        PIN_SHORTCUT,
        NOTIFICATION_SETTINGS,

        /** 通知胶囊：用户还没开启 → 点一下开启并启动（需要时同时申请通知权限）。 */
        ENABLE_CAPSULE,

        /** 剪贴板建议：应用内开关。 */
        ENABLE_CLIPBOARD,
    }

    data class Entry(
        val id: String,
        val title: String,
        /** 状态说明 / 操作指引（一句话）。 */
        val detail: String,
        val state: State,
        val fix: Fix,
    )

    /** 检测全部 7 个入口（6 个系统入口 + 1 个应用内入口「剪贴板建议」· 设计稿 16）。 */
    fun detect(context: Context): List<Entry> = listOf(
        // ① 分享菜单
        Entry(
            id = "share",
            title = "分享菜单",
            detail = "任意 App 里「分享 → Z-Note」即可记一条",
            state = State.READY,
            fix = Fix.NONE,
        ),
        tileEntry(context),
        shortcutEntry(context),
        widgetEntry(context),
        capsuleEntry(context),
        // 设计稿 16：剪贴板建议 —— 应用内开关，默认关
        Entry(
            id = "clipboard",
            title = "剪贴板建议",
            detail = if (CaptureExtraPrefs.clipboardEnabled(context)) {
                "打开「记一条」时会提示粘贴剪贴板文字"
            } else {
                "剪贴板有文字时，在「记一条」里一键粘贴"
            },
            state = if (CaptureExtraPrefs.clipboardEnabled(context)) State.READY else State.NEED_ACTION,
            fix = if (CaptureExtraPrefs.clipboardEnabled(context)) Fix.NONE else Fix.ENABLE_CLIPBOARD,
        ),
        // ⑥ App 内中央记录键
        Entry(
            id = "fab",
            title = "中央记录键",
            detail = "底栏中间的按钮 · App 内随时记一条",
            state = State.READY,
            fix = Fix.NONE,
        ),
    )

    /** 已就绪数 —— S13 的「捕获入口 · 已就绪 N 个」用它（未知不计入，不虚报）。 */
    fun readyCount(entries: List<Entry>): Int = entries.count { it.state == State.READY }

    /**
     * 「已启用 N / M」摘要（V2.123）—— **S13 我的** 与 **S14 捕获入口** 共用这一句。
     *
     * ⚠️ 分母必须来自[检测结果]的条数（`entries.size`），**不能写死数字**：
     *    原来 S13 写死「已启用 N / 6」，而 `detect()` 在 2026-12-22 加进「剪贴板建议」后
     *    已经是 7 条 → 同一件事两个分母（我的说 /6、点进去说 /7）。
     *
     * 纯函数（可 JVM 单测）。
     */
    fun summary(entries: List<Entry>): String = "已启用 ${readyCount(entries)} / ${entries.size}"

    // ---------------------------------------------------------------- ② QS 磁贴

    private fun tileEntry(context: Context): Entry {
        val added = tileAdded(context)
        return Entry(
            id = "tile",
            title = "快捷设置磁贴",
            detail = when (added) {
                true -> "已添加到下拉通知栏"
                false -> "下拉通知栏 → 编辑 → 把「Z-Note」拖进来（系统没有应用可跳的编辑页）"
                null -> "系统未暴露磁贴列表 · 请到通知栏编辑里自行确认"
            },
            state = when (added) {
                true -> State.READY
                false -> State.NEED_ACTION
                null -> State.UNKNOWN
            },
            // 没有公开的「打开磁贴编辑」入口 → 不给假按钮，只给文字指引
            fix = Fix.NONE,
        )
    }

    /**
     * 磁贴是否已添加 —— `true` / `false` / `null`（读不到，不猜）。
     *
     * ⚠️ `sysui_qs_tiles` 是 SystemUI 的非公开 key：AOSP 与多数 ROM 可读，
     *    少数 ROM 返回 null 或空串 → 此时必须报「未知」而不是「未添加」。
     */
    private fun tileAdded(context: Context): Boolean? {
        val raw = runCatching {
            Settings.Secure.getString(context.contentResolver, "sysui_qs_tiles")
        }.getOrNull()
        if (raw.isNullOrBlank()) return null
        return raw.contains(context.packageName)
    }

    // ------------------------------------------------------------ ③ 桌面快捷方式

    private fun shortcutEntry(context: Context): Entry {
        val pinned = runCatching {
            ShortcutManagerCompat
                .getShortcuts(context, ShortcutManagerCompat.FLAG_MATCH_PINNED)
                .any { it.id == CaptureShortcut.ID_CAPTURE }
        }.getOrDefault(false)
        val supported = ShortcutManagerCompat.isRequestPinShortcutSupported(context)

        return Entry(
            id = "shortcut",
            title = "桌面快捷方式",
            detail = when {
                pinned -> "已固定到桌面"
                !supported -> "长按 App 图标 →「记一条」（当前桌面不支持一键固定）"
                else -> "长按 App 图标 →「记一条」；也可点下方按钮一键固定"
            },
            state = when {
                pinned -> State.READY
                !supported -> State.UNKNOWN
                else -> State.NEED_ACTION
            },
            fix = if (!pinned && supported) Fix.PIN_SHORTCUT else Fix.NONE,
        )
    }

    // -------------------------------------------------------------- ④ 桌面小部件

    private fun widgetEntry(context: Context): Entry {
        val count = runCatching {
            AppWidgetManager.getInstance(context)
                .getAppWidgetIds(ComponentName(context, CaptureWidgetProvider::class.java))
                .size
        }.getOrDefault(0)

        return Entry(
            id = "widget",
            title = "桌面小部件",
            detail = if (count > 0) {
                "已添加到桌面 · $count 个"
            } else {
                "一键添加到桌面（部分桌面不支持则需长按桌面手动添加）"
            },
            state = if (count > 0) State.READY else State.NEED_ACTION,
            fix = if (count > 0) Fix.NONE else Fix.PIN_WIDGET,
        )
    }

    // ---------------------------------------------------------------- ⑤ 通知胶囊

    private fun capsuleEntry(context: Context): Entry {
        // ⚠️ 两件事分开算：用户是否**开过**胶囊（本机偏好，默认关）+ 系统通知是否可用。
        //    只看系统通知 → 用户没开启时也报「已就绪」，而且没有入口去开启它。
        val optedIn = CapsuleNotifier.isEnabled(context)
        val notificationsOn = NotificationManagerCompat.from(context).areNotificationsEnabled()
        return Entry(
            id = "capsule",
            title = "通知胶囊",
            detail = when {
                !optedIn -> "通知栏常驻「点此记一条」· 按需开启"
                !notificationsOn -> "需要通知权限才能显示常驻胶囊"
                else -> "通知栏常驻「点此记一条」"
            },
            state = if (optedIn && notificationsOn) State.READY else State.NEED_ACTION,
            fix = when {
                !optedIn -> Fix.ENABLE_CAPSULE
                !notificationsOn -> Fix.NOTIFICATION_SETTINGS
                else -> Fix.NONE
            },
        )
    }
}
