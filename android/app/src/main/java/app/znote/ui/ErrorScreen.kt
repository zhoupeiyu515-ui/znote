package app.znote.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import app.znote.ZNoteApp
import app.znote.data.sqliteEngineVersion
import app.znote.theme.GlassSurface
import app.znote.theme.LocalZNotePalette
import app.znote.theme.Space
import app.znote.theme.ZNoteButton
import app.znote.theme.ZNoteType

/**
 * 错误页 —— **把崩溃变成可读信息**。
 *
 * 启动路径上的任何异常都不该表现为「点图标闪退」：
 * 调用方把错误详情传进来，用户截图即可定位，无需 adb。
 *
 * @param detail 错误详情（异常类型 / 消息 / 堆栈）。可为空。
 * @param extraInfo 附加的运行环境信息（如 trigram 是否可用）。可为空。
 * @param action 可选的行动按钮（如「忽略并继续」）。可为空。
 */
@Composable
fun ErrorScreen(
    title: String,
    detail: String?,
    modifier: Modifier = Modifier,
    extraInfo: String? = null,
    action: (@Composable () -> Unit)? = null,
) {
    // SQLite 引擎版本 —— 诊断用。⚠️ `app.db` 可能未完成赋值（lateinit）→ 整段包 runCatching，
    // 诊断信息的获取失败本身不该再制造一次崩溃。
    val context = LocalContext.current
    val palette = LocalZNotePalette.current
    val app = context.applicationContext as? ZNoteApp
    val sqliteVersion = remember(app) {
        runCatching { app?.let { sqliteEngineVersion(it.db.readableDatabase) } }.getOrNull()
    }

    // 完整诊断报告 —— 用户点「复制诊断信息」直接粘给开发者，**不用 adb**。
    // ⚠️ 合规：报告只含**异常堆栈 + 运行环境 + 启动步骤**，**不含任何业务数据**
    //    （`CLAUDE.md` §7.2 禁止 value 明文进剪贴板 —— 这里没有 value）。
    val report = remember(detail, extraInfo, sqliteVersion, title) {
        buildString {
            append("Z-Note 诊断信息")
            append(NL)
            append("========")
            append(NL)
            append(environmentInfo(sqliteVersion))
            append(NL).append(title).append(NL)
            if (!extraInfo.isNullOrBlank()) append(extraInfo).append(NL)
            if (!detail.isNullOrBlank()) append(NL).append(detail)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(Space.lg),
    ) {
        Text(
            text = title,
            style = ZNoteType.Title,
            color = palette.brandDanger,
        )
        Text(
            text = "Z-Note 无法继续启动。下面是诊断信息 —— 截图给开发者即可定位。",
            style = ZNoteType.Body,
            color = palette.textTertiary,
            modifier = Modifier.padding(top = Space.sm, bottom = Space.md),
        )

        // ⚠️ **行动按钮放顶部**（2026-11-12 真机踩中）——
        //    崩溃堆栈有几十行，行动按钮原本在**最底部** → 用户要滚很久才够得到；
        //    够不到 = **App 永久卡在错误页**（每次启动都挡）。
        //    → 按钮提到标题下方，第一眼就能看到；诊断信息照旧完整保留在下方。
        if (action != null) {
            Box(modifier = Modifier.padding(bottom = Space.md)) {
                action()
            }
        }

        GlassSurface(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(Space.lg)) {
                Text(
                    text = "运行环境",
                    style = ZNoteType.Label,
                    color = palette.textTertiary,
                )
                Text(
                    text = environmentInfo(sqliteVersion) + (extraInfo?.let { "\n$it" } ?: ""),
                    style = ZNoteType.Body,
                    fontFamily = FontFamily.Monospace,
                    color = palette.textSecondary,
                    modifier = Modifier.padding(top = Space.sm),
                )
            }
        }

        if (!detail.isNullOrBlank()) {
            GlassSurface(modifier = Modifier.fillMaxWidth().padding(top = Space.md)) {
                Column(modifier = Modifier.padding(Space.lg)) {
                    Text(
                        text = "错误详情",
                        style = ZNoteType.Label,
                        color = palette.textTertiary,
                    )
                    SelectionContainer {
                        Text(
                            text = detail,
                            style = ZNoteType.Body,
                            fontFamily = FontFamily.Monospace,
                            color = palette.textSecondary,
                            modifier = Modifier.padding(top = Space.sm),
                        )
                    }
                }
            }
        }

        // 「复制诊断信息」—— **用户零工具就能把堆栈交给开发者**。
        // 放在最下面：先看错误详情，看完再复制。
        Box(modifier = Modifier.padding(top = Space.md)) {
            ZNoteButton(
                text = "复制诊断信息",
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    cm?.setPrimaryClip(ClipData.newPlainText("Z-Note 诊断信息", report))
                },
            )
        }
    }
}

/** 换行常量 —— 避免在字符串字面量里写转义。 */
private const val NL = "\n"

/** 运行环境摘要 —— 判断「是设备不支持」还是「代码有 bug」的第一手材料。 */
private fun environmentInfo(sqliteVersion: String?): String = buildString {
    append("Android: ").append(Build.VERSION.RELEASE)
    append(" (API ").append(Build.VERSION.SDK_INT).append(")\n")
    append("设备: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append('\n')
    append("SQLite: ").append(sqliteVersion ?: "(取不到)").append('\n')
}
