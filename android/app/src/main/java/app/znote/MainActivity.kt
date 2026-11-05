package app.znote

import android.Manifest
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import app.znote.capture.CapsuleNotifier
import app.znote.capture.CaptureShortcut
import app.znote.diag.CrashReporter
import app.znote.theme.ZNoteTheme
import app.znote.ui.BlockDetailScreen
import app.znote.ui.ErrorScreen
import app.znote.ui.HomeScreen

/**
 * 主界面。
 *
 * 阶段 A 的首屏规格（`PRODUCT-plan.md` §5.3）：**搜索框 + 今日/最近列表**，
 * 不是类型列表，更不是功能宫格。
 *
 * ⚠️ **启动失败显示错误页，不闪退**：数据库初始化失败或上次运行崩溃时，
 * 展示可读诊断信息（用户截图即可定位），而不是让进程死掉。
 */
class MainActivity : ComponentActivity() {

    /**
     * 每次 `onResume` 递增 —— 首页列表以它为 key 重新加载。
     *
     * 捕获页保存后返回、磁贴捕获后切回 App，都靠它让列表刷新；
     * 否则列表停在旧数据上，**用户会以为没保存进去**。
     */
    private var refreshToken by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as ZNoteApp
        val store = app.store
        val lastCrash = CrashReporter.lastCrash(this)

        setContent {
            ZNoteTheme {
                var openBlockId by remember { mutableStateOf<String?>(null) }
                var crashDismissed by remember { mutableStateOf(false) }
                val current = openBlockId

                // 捕获入口 ②：请求把「记一条」固定到桌面（**只在首次启动时弹一次系统确认框**）。
                // 放在 LaunchedEffect 里而不是 onCreate —— 确认框是系统 Activity，
                // 要等本 Activity 完成 resume 后再拉起才不会丢焦点。
                LaunchedEffect(Unit) {
                    CaptureShortcut.requestPinOnce(this@MainActivity)
                }

                // 捕获入口 ⑤：通知胶囊。
                // ⚠️ 只有**需要权限时**才打断用户 —— API 33 以下通知权限是安装时授予的，
                //    `hasPermission` 直接为真 → 走 start 分支，不弹任何对话框。
                var showCapsulePrompt by remember { mutableStateOf(false) }
                val capsulePermissionLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission(),
                ) { granted ->
                    if (granted) CapsuleNotifier.start(this@MainActivity)
                }
                LaunchedEffect(Unit) {
                    when {
                        !CapsuleNotifier.isEnabled(this@MainActivity) -> Unit
                        CapsuleNotifier.hasPermission(this@MainActivity) ->
                            CapsuleNotifier.start(this@MainActivity)
                        else -> showCapsulePrompt = true
                    }
                }
                if (showCapsulePrompt) {
                    AlertDialog(
                        onDismissRequest = { showCapsulePrompt = false },
                        title = { Text(stringResource(R.string.capsule_prompt_title)) },
                        text = { Text(stringResource(R.string.capsule_prompt_text)) },
                        confirmButton = {
                            TextButton(onClick = {
                                showCapsulePrompt = false
                                capsulePermissionLauncher
                                    .launch(Manifest.permission.POST_NOTIFICATIONS)
                            }) { Text(stringResource(R.string.capsule_prompt_confirm)) }
                        },
                        dismissButton = {
                            TextButton(onClick = { showCapsulePrompt = false }) {
                                Text(stringResource(R.string.capsule_prompt_dismiss))
                            }
                        },
                    )
                }

                // ⚠️ 这里用 **if-else 链**而不是 `when`：Kotlin 对「无 subject 的 when」
                // **不做智能转换**，`store` 为可空时后续分支无法收窄为非空（编译不过）。
                // if-else 有智能转换，且分支顺序与语义与原 `when` 完全一致。
                if (lastCrash != null && !crashDismissed) {
                    // 上次运行崩溃过 —— 先把堆栈摆出来，用户截图即可定位
                    ErrorScreen(
                        title = "上次启动时崩溃了",
                        detail = lastCrash,
                        extraInfo = trigramInfo(app),
                        action = if (store != null) {
                            {
                                Button(
                                    onClick = {
                                        CrashReporter.clearLastCrash(this@MainActivity)
                                        crashDismissed = true
                                    },
                                ) {
                                    Text("忽略并继续")
                                }
                            }
                        } else {
                            null
                        },
                    )
                } else if (store == null) {
                    // 本次初始化失败 —— 数据库建不起来
                    ErrorScreen(
                        title = "无法打开本地数据库",
                        detail = app.initError,
                        extraInfo = trigramInfo(app),
                    )
                } else if (current != null) {
                    BlockDetailScreen(
                        store = store,
                        blockId = current,
                        onBack = { openBlockId = null },
                    )
                } else {
                    HomeScreen(
                        store = store,
                        refreshToken = refreshToken,
                        onOpen = { openBlockId = it },
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshToken++
    }

    /** 全文检索能力 —— 直接关系到「找回率」这个生死判据，必须在错误页可见。 */
    private fun trigramInfo(app: ZNoteApp): String? = runCatching {
        val db = app.db
        "trigram 全文索引: " + if (db.trigramAvailable) {
            "可用（走 FTS5 索引）"
        } else {
            "不可用 —— 本机 SQLite 无 trigram 分词器，已降级为 LIKE 检索"
        }
    }.getOrNull()
}
