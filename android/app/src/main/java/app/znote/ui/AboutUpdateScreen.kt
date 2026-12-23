package app.znote.ui

import android.content.Context
import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import app.znote.theme.FootNote
import app.znote.theme.GlassBackdrop
import app.znote.theme.GlassSurface
import app.znote.theme.IdentityCard
import app.znote.theme.ListCard
import app.znote.theme.ListRow
import app.znote.theme.ListSectionLabel
import app.znote.theme.LocalZNotePalette
import app.znote.theme.Space
import app.znote.theme.TextLabel
import app.znote.theme.ZNoteButton
import app.znote.theme.ZNoteDialog
import app.znote.theme.ZNoteDialogPrimaryAction
import app.znote.theme.ZNoteDialogTextAction
import app.znote.theme.ZNoteProgressBar
import app.znote.theme.ZNoteSnackbarHost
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
    // 设计稿 21：开源许可（对话框）/ GitHub 仓库（浏览器）
    var showLicense by remember { mutableStateOf(false) }
    val uriHandler = LocalUriHandler.current
    fun openRepo() {
        runCatching { uriHandler.openUri(REPO_URL) }
            .onFailure { scope.launch { snackbarHostState.showSnackbar("没有可打开链接的应用") } }
    }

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
                    .padding(horizontal = Space.page),
            ) {
                // V2.67：改用统一 ZNoteTopBar（原为 M3 TextButton + "←" 字符 —— 字号 / 触控区 /
                //        ripple 都跟其它子屏的 ZNoteTopBar 不一样）
                ZNoteTopBar(title = "关于与更新", onBack = onBack)

                Spacer(Modifier.height(Space.md))

                // ---- 身份卡（黑白墨稿 21）：盾牌 + Z-Note + 版本状态 ----
                val versionName = installedVersionName(context)
                val statusLine = when (val s = state) {
                    is UpdateUiState.Checking -> "正在检查…"
                    is UpdateUiState.Downloading -> "下载中 ${UpdateFormat.percent(s.downloaded, s.total)}%"
                    is UpdateUiState.Verifying -> "正在校验…"
                    is UpdateUiState.ReadyToInstall -> "已下载，待安装"
                    is UpdateUiState.Failed -> "上次检查失败"
                    else -> if (vm.lastCheckedAt > 0) {
                        "上次检查 " + lastCheckedLabel(vm.lastCheckedAt)
                    } else {
                        "还没检查过更新"
                    }
                }
                IdentityCard(
                    title = "Z-Note",
                    subtitle = "版本 $versionName · $statusLine",
                )

                Spacer(Modifier.height(14.dp))

                // ---- 更新：一行「检查更新」（设计稿 21 的 listcard）；状态块只在忙碌/失败时出现 ----
                ListCard {
                    ListRow(
                        label = "检查更新",
                        meta = if (state is UpdateUiState.Checking) "检查中…" else lastCheckedLabel(vm.lastCheckedAt),
                        chevron = true,
                        onClick = {
                            if (state !is UpdateUiState.Checking &&
                                state !is UpdateUiState.Downloading &&
                                state !is UpdateUiState.Verifying
                            ) {
                                vm.check()
                            }
                        },
                    )
                    // 设计稿 21：同一张 listcard 里的「开源许可」「GitHub 仓库」两行
                    ListRow(
                        label = "开源许可",
                        meta = "AGPL-3.0",
                        chevron = true,
                        showDivider = true,
                        onClick = { showLicense = true },
                    )
                    ListRow(
                        label = "GitHub 仓库",
                        chevron = true,
                        showDivider = true,
                        onClick = { openRepo() },
                    )
                }

                when (val s = state) {
                    is UpdateUiState.Checking -> {
                        Spacer(Modifier.height(Space.sm))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(12.dp),
                                strokeWidth = 1.5.dp,
                                color = palette.brandCyan,
                            )
                            Spacer(Modifier.width(Space.xs))
                            Text(text = s.stage, style = ZNoteType.Body, color = palette.textSecondary)
                        }
                    }
                    is UpdateUiState.Downloading -> {
                        val percent = UpdateFormat.percent(s.downloaded, s.total)
                        Spacer(Modifier.height(Space.lg))
                        // 黑白墨稿 22：进度环（中心 64%）+「正在下载 v…」+ 流量行 + 细进度条
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            UpdateProgressRing(percent)
                            Spacer(Modifier.height(16.dp))
                            Text(
                                text = "正在下载 v${s.manifest.versionName}…",
                                style = ZNoteType.Body.copy(
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = palette.textPrimary,
                            )
                            Spacer(Modifier.height(Space.xs))
                            Text(
                                text = "${s.downloaded / 1024 / 1024} MB / ${s.total / 1024 / 1024} MB · 下载完自动校验并提示安装",
                                style = ZNoteType.BodySmall,
                                color = palette.textSecondary,
                            )
                            Spacer(Modifier.height(14.dp))
                            ZNoteProgressBar(progress = percent / 100f)
                            // ⚠️ 速率未知就不显示剩余时间（SPEC §8.2.1）
                            val remain = UpdateFormat.remainingSeconds(
                                s.total, s.downloaded, s.speedBytesPerSec,
                            )
                            if (remain != null) {
                                Spacer(Modifier.height(Space.xs))
                                Text(
                                    text = "预计剩余 ${UpdateFormat.duration(remain)}",
                                    style = ZNoteType.Caption,
                                    color = palette.textTertiary,
                                )
                            }
                        }
                        Spacer(Modifier.height(Space.md))
                        Text(
                            text = "安装时系统会再确认一次",
                            style = ZNoteType.Caption,
                            color = palette.textTertiary,
                            modifier = Modifier.fillMaxWidth(),
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(Space.sm))
                        ZNoteButton(
                            text = "取消下载",
                            modifier = Modifier.fillMaxWidth(),
                            primary = false,
                            onClick = { vm.cancelDownload() },
                        )
                    }
                    is UpdateUiState.Verifying -> {
                        Spacer(Modifier.height(Space.sm))
                        Text(
                            text = "正在校验安装包…",
                            style = ZNoteType.Body,
                            color = palette.textSecondary,
                        )
                    }
                    is UpdateUiState.ReadyToInstall -> {
                        Spacer(Modifier.height(Space.sm))
                        ZNoteButton(
                            text = "安装更新",
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                // ⚠️ 必须传 Activity 的 context（不是 Application）；失败原因必须上屏。
                                val reason = vm.startInstall(context)
                                if (reason != null) {
                                    scope.launch { snackbarHostState.showSnackbar(reason) }
                                }
                            },
                        )
                    }
                    is UpdateUiState.Failed -> {
                        Spacer(Modifier.height(Space.sm))
                        Text(
                            text = if (s.silent) {
                                "还没找到更新源 —— 检查网络后再点「检查更新」"
                            } else {
                                "更新失败：" + (s.error.message ?: "未知原因")
                            },
                            style = ZNoteType.BodySmall,
                            color = if (s.silent) palette.textSecondary else palette.brandDanger,
                        )
                    }
                    else -> Unit
                }

                Spacer(Modifier.height(Space.md))

                // ---- 更新源（次要信息 + 可选覆盖）----
                // ⚠️ 常态：内置 GitHub Pages 源（D66）+ 局域网自动发现；手填只是兜底。
                ListSectionLabel("更新源")
                ListCard {
                    ListRow(
                        label = "内置源",
                        meta = if (vm.relayUrl.isNotBlank()) "GitHub Pages" else "未配置",
                    )
                    ListRow(
                        label = "局域网",
                        meta = vm.baseUrl.ifBlank { "自动发现" },
                        showDivider = true,
                    )
                    ListRow(
                        label = if (vm.baseUrl.isBlank()) "手动填写" else "修改局域网地址",
                        chevron = true,
                        showDivider = true,
                        onClick = {
                            urlInput = vm.baseUrl
                            editingUrl = true
                        },
                    )
                }
                if (vm.relayUrl.isNotBlank()) {
                    FootNote(vm.relayUrl)
                }
                if (editingUrl) {
                    Spacer(Modifier.height(Space.sm))
                    GlassSurface(modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(Space.md)) {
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
                        }
                    }
                }

                FootNote("本地优先 · 单人 · 无账号")
            }
        }

        ZNoteSnackbarHost(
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

    // ---- 开源许可（设计稿 21）----
    AnimatedDialogHost(state = if (showLicense) Unit else null) { _ ->
        ZNoteDialog(
            title = "开源许可",
            onDismiss = { showLicense = false },
            actions = {
                ZNoteDialogTextAction(text = "关闭", onClick = { showLicense = false })
                ZNoteDialogPrimaryAction(
                    text = "打开仓库",
                    onClick = {
                        showLicense = false
                        openRepo()
                    },
                )
            },
            content = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "GNU AGPL-3.0-or-later",
                        style = ZNoteType.Body.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.textPrimary,
                    )
                    Spacer(Modifier.height(Space.xs))
                    Text(
                        text = "Z-Note 的源代码以 AGPL-3.0 发布：可以自由使用、修改和分发；" +
                            "修改后的版本若对外提供服务，须以同一许可公开源代码。",
                        style = ZNoteType.Body,
                        color = palette.textSecondary,
                    )
                    Spacer(Modifier.height(Space.xs))
                    Text(
                        text = "完整许可全文见 GitHub 仓库的 LICENSE 文件。",
                        style = ZNoteType.Caption,
                        color = palette.textTertiary,
                    )
                }
            },
        )
    }
}

/** GitHub 公开仓库（D64 · D66 · 与 `SPEC-update.md` §4.6 的 Pages 仓库同一出处）。 */
private const val REPO_URL = "https://github.com/zhoupeiyu515-ui/znote"

// ---------------------------------------------------------------- 辅助

/**
 * 更新进度环 —— 黑白墨稿 22 `.ring`（96dp 环 · 环宽 12 · 圆心 17/800 百分数）。
 *
 * 轨道用 `surfaceSoft`（浅灰），进度用 `brandCyan`（墨黑，与设计稿 `var(--ink)` 同义）。
 */
@Composable
private fun UpdateProgressRing(percent: Int, modifier: Modifier = Modifier) {
    val palette = LocalZNotePalette.current
    Box(
        modifier = modifier.size(96.dp),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val ringWidth = 12.dp.toPx()
            val inset = ringWidth / 2f
            val arcSize = Size(size.width - ringWidth, size.height - ringWidth)
            // 轨道
            drawArc(
                color = palette.surfaceSoft,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = ringWidth),
            )
            // 进度（从 12 点方向起，顺时针）
            drawArc(
                color = palette.brandCyan,
                startAngle = -90f,
                sweepAngle = 360f * percent.coerceIn(0, 100) / 100f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = ringWidth),
            )
        }
        Text(
            text = "$percent%",
            style = ZNoteType.Body.copy(
                fontSize = 17.sp,
                lineHeight = 22.sp,
                fontWeight = FontWeight.ExtraBold,
            ),
            color = palette.textPrimary,
        )
    }
}

private fun installedVersionLabel(context: Context): String = runCatching {
    val info = context.packageManager.getPackageInfo(context.packageName, 0)
    @Suppress("DEPRECATION")
    "${info.versionName} (${info.versionCode})"
}.getOrDefault("未知")

/** 当前 versionCode（版本 hero 的小字用）。 */
private fun installedVersionCode(context: Context): Int = runCatching {
    @Suppress("DEPRECATION")
    context.packageManager.getPackageInfo(context.packageName, 0).versionCode
}.getOrDefault(0)

/** 只取版本名 —— 「当前 X → Y」的版本对比用（不带 versionCode，那串数字对用户没意义）。 */
private fun installedVersionName(context: Context): String = runCatching {
    context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "未知"
}.getOrDefault("未知")

private fun lastCheckedLabel(timestamp: Long): String = if (timestamp <= 0L) {
    "从未检查过"
} else {
    SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(timestamp))
}
