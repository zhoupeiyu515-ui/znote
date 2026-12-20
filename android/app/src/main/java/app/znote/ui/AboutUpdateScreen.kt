package app.znote.ui

import android.content.Context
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import app.znote.theme.GlassBackdrop
import app.znote.theme.GlassSurface
import app.znote.theme.LocalZNotePalette
import app.znote.theme.Space
import app.znote.theme.TextLabel
import app.znote.theme.ZNoteButton
import app.znote.theme.ZNoteDialog
import app.znote.theme.ZNoteDialogPrimaryAction
import app.znote.theme.ZNoteDialogTextAction
import app.znote.theme.ZNoteProgressBar
import app.znote.theme.ZNoteTopBar
import app.znote.theme.ZNoteType
import app.znote.update.InstallOutcome
import app.znote.update.UpdateFormat
import app.znote.update.UpdateUiState
import app.znote.update.UpdateViewModel
import app.znote.update.shouldNotify
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch

/**
 * 「关于与更新」—— SPEC-screens 的 **S20** 精简版（阶段 B 才有完整设置导航）。
 *
 * **三件事**（SPEC-update §8.1）：
 *
 * 1. 当前版本号（`versionName` + `versionCode`）· 上次检查时间
 * 2. 更新源（**中继 + 局域网**）—— 现在是**可选的**
 * 3. 「检查更新」按钮 —— **手动触发**（SPEC §5.1 第 1 条：绝不在启动路径联网）
 *
 * ⚠️ **「检查更新」不需要先配置任何东西**（SPEC-update §4.4）：
 *    客户端依次试「上次成功 → 中继 → 手填地址 → 局域网自动发现」，
 *    第一个取到清单的即采用。
 *
 * 视觉：**D35**（固定色板 + 玻璃面 + 自建字阶）。
 */
@Composable
fun AboutUpdateScreen(
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val palette = LocalZNotePalette.current
    val vm: UpdateViewModel = viewModel()
    val state by vm.state.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var editingUrl by remember { mutableStateOf(false) }
    var urlInput by remember { mutableStateOf(vm.baseUrl) }

    // 安装是**异步**的（用户要在系统弹窗里点「安装」）→ 结果由静态的
    // `UpdateInstallReceiver` 落盘，这里进页面时取一次并展示。
    DisposableEffect(Unit) {
        onDispose { vm.cleanup() }
    }

    // 上一次安装的结果 → Snackbar（只展示一次）
    LaunchedEffect(Unit) {
        val (outcome, message) = vm.consumeInstallOutcome() ?: return@LaunchedEffect
        val text = when (outcome) {
            InstallOutcome.SUCCESS -> "已更新到新版本，重启应用"
            InstallOutcome.CANCELLED -> "已取消安装"
            InstallOutcome.FAILED -> "安装失败：${message ?: "未知原因"}"
            InstallOutcome.NONE -> return@LaunchedEffect
        }
        snackbarHostState.showSnackbar(text)
    }

    // 一次性提示 / 失败 → Snackbar（P5：失败必须显性）
    // ⚠️ **静默规则**在 [shouldNotify] 里（SPEC §8.1.1）—— 抽成纯函数才能单测。
    //    进页面自动检查时，「已是最新」与「失败」都**不主动打扰**；
    //    手动触发的检查一律给反馈；**真有新版本时两种都弹对话框**。
    LaunchedEffect(state) {
        when (val s = state) {
            is UpdateUiState.Notice -> {
                if (s.shouldNotify) snackbarHostState.showSnackbar(s.text)
                vm.reset()
            }
            is UpdateUiState.Failed -> {
                // ⚠️ **失败状态不复位** —— 页面上的「更新失败：…」要一直留着，
                //    用户才知道出了什么事（SPEC §9：失败必须显性）。
                //    下一轮 `check()` 会把状态换成 `Checking`，不需要手动复位。
                if (s.shouldNotify) snackbarHostState.showSnackbar(s.error.message ?: "更新失败")
            }
            else -> Unit
        }
    }

    // ⚠️ **进页面自动检查一次**（SPEC §8.1.1 · Zpy 定）——
    //    形态对齐通用软件：进来就查一次，**开发者真的推送了新版本才在屏幕上提示**。
    //    ⚠️ 这**不违反** `CLAUDE.md` §7.2「禁止启动路径联网」——
    //    进「关于与更新」页是用户主动行为；**首屏 / 冷启动路径仍然零联网**。
    LaunchedEffect(Unit) {
        vm.check(silent = true)
    }

    Box(modifier = Modifier.fillMaxSize()) {
        GlassBackdrop(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    // V2.67：补 verticalScroll —— 此前内容超出屏高不能滚，小屏 / 大字体下底部按钮被截断
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = Space.lg),
            ) {
                // V2.67：改用统一 ZNoteTopBar（原为 M3 TextButton + "←" 字符 —— 字号 / 触控区 /
                //        ripple 都跟其它子屏的 ZNoteTopBar 不一样）
                ZNoteTopBar(title = "关于与更新", onBack = onBack)

                Spacer(Modifier.height(Space.md))

                // ---- 版本信息 ----
                GlassSurface(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(Space.lg)) {
                        TextLabel(text = "当前版本")
                        Spacer(Modifier.height(Space.sm))
                        Text(
                            text = installedVersionLabel(context),
                            style = ZNoteType.Numeral.copy(fontSize = 18.sp),
                            color = palette.textPrimary,
                        )
                        Spacer(Modifier.height(Space.sm))
                        Text(
                            text = "上次检查：" + lastCheckedLabel(vm.lastCheckedAt),
                            style = ZNoteType.Body,
                            color = palette.textTertiary,
                        )
                    }
                }

                Spacer(Modifier.height(Space.md))

                // ---- 更新源 ----
                // ⚠️ **更新源现在是可以不填的**（SPEC-update §4.4）：
                //    点「检查更新」会依次试「上次成功 → 中继 → 手填地址 → 局域网自动发现」。
                //    这一块从"必填项"降级成"信息 + 可选覆盖"。
                GlassSurface(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(Space.lg)) {
                        TextLabel(text = "更新源")
                        Spacer(Modifier.height(Space.sm))

                        // 中继（构建期注入；未配置 = 空串 → 客户端跳过这个候选源）
                        Text(
                            text = "中继：" + vm.relayUrl.ifBlank { "未配置" },
                            style = ZNoteType.Body,
                            color = if (vm.relayUrl.isBlank()) palette.textTertiary else palette.textPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(Space.xs))

                        // 局域网（用户手填；没填就在检查时自动发现）
                        if (editingUrl) {
                            BasicTextField(
                                value = urlInput,
                                onValueChange = { urlInput = it },
                                singleLine = true,
                                textStyle = ZNoteType.Body.copy(color = palette.textPrimary),
                                cursorBrush = androidx.compose.ui.graphics.SolidColor(palette.brandCyan),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Spacer(Modifier.height(Space.sm))
                            Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                                ZNoteButton(
                                    text = "保存",
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        vm.setBaseUrl(urlInput)
                                        editingUrl = false
                                    },
                                )
                                ZNoteButton(
                                    text = "取消",
                                    modifier = Modifier.weight(1f),
                                    primary = false,
                                    onClick = {
                                        urlInput = vm.baseUrl
                                        editingUrl = false
                                    },
                                )
                            }
                        } else {
                            Text(
                                text = "局域网：" + vm.baseUrl.ifBlank { "自动发现" },
                                style = ZNoteType.Body,
                                color = if (vm.baseUrl.isBlank()) palette.textTertiary else palette.textPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(Space.sm))
                            ZNoteButton(
                                text = if (vm.baseUrl.isBlank()) "手动填写" else "修改",
                                primary = false,
                                onClick = {
                                    urlInput = vm.baseUrl
                                    editingUrl = true
                                },
                            )
                        }
                    }
                }

                Spacer(Modifier.height(Space.md))

                // ---- 检查更新 ----
                // ⚠️ **这是主入口** —— 不需要先配置任何东西（SPEC-update §4.4）。
                // ⚠️ **检查中显示转圈 + 具体在干什么**（SPEC §8.2）——
                //    按钮同时禁用（防重复点击）。
                if (state is UpdateUiState.Checking) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(12.dp),
                            strokeWidth = 1.5.dp,
                            color = palette.brandCyan,
                        )
                        Spacer(Modifier.width(Space.xs))
                        Text(
                            text = (state as UpdateUiState.Checking).stage,
                            style = ZNoteType.Body,
                            color = palette.textSecondary,
                        )
                    }
                    Spacer(Modifier.height(Space.xs))
                }
                ZNoteButton(
                    text = if (state is UpdateUiState.Checking) "检查更新中…" else "检查更新",
                    modifier = Modifier.fillMaxWidth(),
                    enabled = state !is UpdateUiState.Checking &&
                        state !is UpdateUiState.Downloading &&
                        state !is UpdateUiState.Verifying,
                    onClick = { vm.check() },
                )

                Spacer(Modifier.height(Space.md))

                // ---- 下载进度 ----
                if (state is UpdateUiState.Downloading) {
                    val s = state as UpdateUiState.Downloading
                    val percent = UpdateFormat.percent(s.downloaded, s.total)
                    ZNoteProgressBar(progress = percent / 100f)
                    Spacer(Modifier.height(Space.xs))
                    Text(
                        text = buildString {
                            append("下载中 $percent% · ")
                            append("${s.downloaded / 1024 / 1024} / ${s.total / 1024 / 1024} MB")
                            // ⚠️ **速率未知就不显示剩余时间**（SPEC §8.2.1）——
                            //    给错的估计比不给更糟（用户会以为卡住了）。
                            val remain = UpdateFormat.remainingSeconds(
                                s.total, s.downloaded, s.speedBytesPerSec,
                            )
                            if (remain != null) {
                                append(" · 预计剩余 ${UpdateFormat.duration(remain)}")
                            }
                        },
                        style = ZNoteType.Numeral.copy(fontSize = 12.sp),
                        color = palette.textSecondary,
                    )
                    Spacer(Modifier.height(Space.sm))
                    ZNoteButton(
                        text = "取消下载",
                        modifier = Modifier.fillMaxWidth(),
                        primary = false,
                        onClick = { vm.cancelDownload() },
                    )
                }

                if (state is UpdateUiState.Failed) {
                    val failed = state as UpdateUiState.Failed
                    Spacer(Modifier.height(Space.sm))
                    Text(
                        // V2.68：进页面自动检查（silent）失败 → 中性提示（此前一进页面就是
                        //        「更新失败：无法连接更新源…」，从没配过更新源的人第一眼像报错）；
                        //        手动点「检查更新」失败才显示「更新失败：…」
                        text = if (failed.silent) {
                            "还没找到更新源 —— 检查电脑上的更新服务是否开着，再点「检查更新」"
                        } else {
                            "更新失败：" + (failed.error.message ?: "未知原因")
                        },
                        style = ZNoteType.Body,
                        color = palette.textSecondary,
                    )
                }

                if (state is UpdateUiState.Verifying) {
                    Spacer(Modifier.height(Space.sm))
                    Text(
                        text = "正在校验安装包…",
                        style = ZNoteType.Body,
                        color = palette.textSecondary,
                    )
                }

                // ---- 安装包已就绪 → 用户点「安装」交给系统安装器 ----
                // ⚠️ 2026-11-12：旧的「已提交安装 —— 请在系统弹出的窗口里点安装」那条路
                //    在国产 ROM 上**拉不起确认页**（SPEC-update §6.2）→
                //    改走 `FileProvider` + `ACTION_VIEW`（[ApkLauncher]），**由用户主动触发**。
                if (state is UpdateUiState.ReadyToInstall) {
                    Spacer(Modifier.height(Space.sm))
                    Text(
                        text = "安装包已下载并校验通过 —— 点下面的按钮开始安装",
                        style = ZNoteType.Body,
                        color = palette.brandCyan,
                    )
                    Spacer(Modifier.height(Space.xs))
                    ZNoteButton(
                        text = "安装更新",
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            // ⚠️ **传 Activity 的 context**（不是 Application 的）——
                            //    实证：Application context 启动时系统安装器不显示。
                            // ⚠️ **失败必须可见**（SPEC §9）—— 显示**具体**原因，
                            //    不能笼统说「请重试」：vivo 的 logcat 时灵时不灵，
                            //    用户看得见的原因才是唯一可靠的诊断渠道。
                            val reason = vm.startInstall(context)
                            if (reason != null) {
                                scope.launch {
                                    snackbarHostState.showSnackbar(reason)
                                }
                            }
                        },
                    )
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(Space.lg),
        )
    }

    // ---- 发现新版本对话框 ----
    // V2.67：AnimatedDialogHost 包一层 → 淡入淡出（原 if (available != null) 直接挂载/卸载）
    AnimatedDialogHost(state = state as? UpdateUiState.Available) { available ->
        val manifest = available.manifest
        // ⚠️ **收编到 `ZNoteDialog`**（T-P1-19）—— 原用 M3 `AlertDialog`，
        //    形状 / 配色 / 按钮排布全是 M3 规范，与本项目自建体系不一致。
        ZNoteDialog(
            title = "发现新版本 ${manifest.versionName}",
            onDismiss = { vm.reset() },
            actions = {
                // 不提供"跳过此版本" —— 单人自用，跳过只会让自己卡在旧版
                ZNoteDialogTextAction(text = "稍后再说", onClick = { vm.reset() })
                ZNoteDialogPrimaryAction(text = "立即更新", onClick = { vm.download() })
            },
            content = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // ---- 版本对比：一眼看出跨了几个版本（SPEC §8.2）----
                    Text(
                        text = "当前 ${installedVersionName(context)} → ${manifest.versionName}",
                        style = ZNoteType.Numeral.copy(fontSize = 12.sp),
                        color = palette.textSecondary,
                    )
                    Spacer(Modifier.height(Space.sm))

                    // ---- 更新日志：按行拆成条目（SPEC §8.2）----
                    // ⚠️ **日志要精简** —— 清单的 `notes` 是多行文本，一行一个条目；
                    //    最多 8 条，超出截断（写太长没人看）。
                    val notes = UpdateFormat.notesLines(manifest.notes)
                    if (notes.isNotEmpty()) {
                        TextLabel(text = "更新日志")
                        Spacer(Modifier.height(Space.xs))
                        notes.forEach { line ->
                            Text(
                                text = "· $line",
                                style = ZNoteType.Body,
                                color = palette.textSecondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(Modifier.height(Space.sm))
                    }
                    Text(
                        text = "大小 ${manifest.size / 1024 / 1024} MB",
                        style = ZNoteType.Numeral.copy(fontSize = 12.sp),
                        color = palette.textTertiary,
                    )
                }
            },
        )
    }
}

// ---------------------------------------------------------------- 辅助

private fun installedVersionLabel(context: Context): String = runCatching {
    val info = context.packageManager.getPackageInfo(context.packageName, 0)
    @Suppress("DEPRECATION")
    "${info.versionName} (${info.versionCode})"
}.getOrDefault("未知")

/** 只取版本名 —— 「当前 X → Y」的版本对比用（不带 versionCode，那串数字对用户没意义）。 */
private fun installedVersionName(context: Context): String = runCatching {
    context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "未知"
}.getOrDefault("未知")

private fun lastCheckedLabel(timestamp: Long): String = if (timestamp <= 0L) {
    "从未检查过"
} else {
    SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(timestamp))
}
