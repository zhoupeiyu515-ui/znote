package app.znote.ui

import android.os.Build
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import app.znote.ZNoteApp
import app.znote.data.sqliteEngineVersion
import app.znote.theme.Space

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
    val app = LocalContext.current.applicationContext as? ZNoteApp
    val sqliteVersion = remember(app) {
        runCatching { app?.let { sqliteEngineVersion(it.db.readableDatabase) } }.getOrNull()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(Space.lg),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.error,
        )
        Text(
            text = "Z-Note 无法继续启动。下面是诊断信息 —— 截图给开发者即可定位。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = Space.sm, bottom = Space.md),
        )

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(Space.lg)) {
                Text(
                    text = "运行环境",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = environmentInfo(sqliteVersion) + (extraInfo?.let { "\n$it" } ?: ""),
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.padding(top = Space.sm),
                )
            }
        }

        if (!detail.isNullOrBlank()) {
            Card(modifier = Modifier.fillMaxWidth().padding(top = Space.md)) {
                Column(modifier = Modifier.padding(Space.lg)) {
                    Text(
                        text = "错误详情",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    SelectionContainer {
                        Text(
                            text = detail,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.padding(top = Space.sm),
                        )
                    }
                }
            }
        }

        if (action != null) {
            Box(modifier = Modifier.padding(top = Space.md)) {
                action()
            }
        }
    }
}

/** 运行环境摘要 —— 判断「是设备不支持」还是「代码有 bug」的第一手材料。 */
private fun environmentInfo(sqliteVersion: String?): String = buildString {
    append("Android: ").append(Build.VERSION.RELEASE)
    append(" (API ").append(Build.VERSION.SDK_INT).append(")\n")
    append("设备: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append('\n')
    append("SQLite: ").append(sqliteVersion ?: "(取不到)").append('\n')
}
