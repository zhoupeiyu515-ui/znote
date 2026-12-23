package app.znote.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
        Spacer(Modifier.height(8.dp))
        // 黑白墨稿 26：标题 26/800 墨色（原 22/红）
        Text(
            text = title,
            style = ZNoteType.Title.copy(fontSize = 26.sp, lineHeight = 34.sp),
            color = palette.textPrimary,
        )
        Text(
            text = "重新打开还不行，就把下面这段发给我",
            style = ZNoteType.BodySmall.copy(fontSize = 12.5.sp, lineHeight = 18.sp),
            color = palette.textSecondary,
            modifier = Modifier.padding(top = 5.dp),
        )

        Spacer(Modifier.height(16.dp))

        // 黑白墨稿 26 `.mono`：一块白卡装诊断信息（等宽 10.5 / 行高 1.75）
        GlassSurface(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                Text(
                    text = title,
                    style = ZNoteType.Caption.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                    color = palette.textPrimary,
                )
                SelectionContainer {
                    Text(
                        text = buildString {
                            append(environmentInfo(sqliteVersion))
                            if (!extraInfo.isNullOrBlank()) append(extraInfo).append('\n')
                            if (!detail.isNullOrBlank()) append(detail)
                        }.trimEnd(),
                        style = ZNoteType.Caption.copy(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.5.sp,
                            lineHeight = 18.sp,
                        ),
                        color = palette.textSecondary,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
        }

        // 「复制错误信息」—— **用户零工具就能把堆栈交给开发者**（实心墨主按钮）。
        Box(modifier = Modifier.padding(top = 16.dp)) {
            ZNoteButton(
                text = "复制错误信息",
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    cm?.setPrimaryClip(ClipData.newPlainText("Z-Note 诊断信息", report))
                },
            )
        }

        // 次要文字动作（「忽略并继续」等）—— 设计稿 26 的居中文字按钮。
        // ⚠️ 有 action 的只有「上次启动时崩溃了」诊断页（用户从「我的」主动点进来的，
        //    返回键可用）；启动被挡的数据库错误页 action = null，不会出现要靠滚屏才能点的按钮。
        if (action != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                action()
            }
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
