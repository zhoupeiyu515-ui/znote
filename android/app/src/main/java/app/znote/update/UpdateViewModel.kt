package app.znote.update

import android.app.Application
import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.znote.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import kotlin.coroutines.coroutineContext

/**
 * 更新流程的状态机。
 *
 * ```
 * Idle ──check()──▶ Checking ──┬─▶ Available ──download()──▶ Downloading
 *                              ├─▶ Notice("已是最新版本")
 *                              └─▶ Failed
 * Downloading ──▶ Verifying ──▶ ReadyToInstall ──（用户点「安装」）──▶ 系统安装器
 * ```
 */
sealed interface UpdateUiState {
    /** 空闲。 */
    data object Idle : UpdateUiState

    /**
     * 正在找源并拉清单。
     *
     * @param stage 当前在试哪一个源 —— 多源按序尝试时用户需要知道"还在动"
     */
    data class Checking(val stage: String = "检查更新中…") : UpdateUiState

    /** 有新版本。 */
    data class Available(val manifest: UpdateManifest) : UpdateUiState

    /** 正在下载（可取消）。 */
    data class Downloading(
        val manifest: UpdateManifest,
        val downloaded: Long,
        val total: Long,
        /**
         * **瞬时速率**（字节/秒）—— 用来算「预计剩余时间」（SPEC-update §8.2.1）。
         *
         * 0 = 尚不知道（首次回调）→ UI **不显示**剩余时间（宁可少给信息也不给错的）。
         */
        val speedBytesPerSec: Long = 0L,
    ) : UpdateUiState

    /** 正在校验（sha256 + 证书指纹）。 */
    data class Verifying(val manifest: UpdateManifest) : UpdateUiState

    /**
     * **安装包已就绪，等用户点「安装」**。
     *
     * ⚠️ 2026-11-12 起**不再有「已交给系统安装器」这个状态** ——
     * 旧的 `PackageInstaller.Session` 路径在国产 ROM 上拉不起确认页（SPEC-update §6.2），
     * 改走 `FileProvider` + `ACTION_VIEW` 后，**安装由用户主动点按钮触发**。
     *
     * @param apk **已校验通过的安装包文件** —— 放在状态里而不是 ViewModel 的可变字段：
     *   字段会被 `cleanup()` 清空（页面离开时），而**下载已经完成、文件还在**，
     *   装不上就是白跑一趟（2026-11-12 真机踩中）。
     */
    data class ReadyToInstall(val manifest: UpdateManifest, val apk: File) : UpdateUiState

    /** 一次性提示（不是错误）：「已是最新版本」。 */
    data class Notice(val text: String, val silent: Boolean = false) : UpdateUiState

    /** 失败 —— [error] 里带用户可读文案。 */
    data class Failed(val error: UpdateError, val silent: Boolean = false) : UpdateUiState
}

/**
 * 这个状态**要不要给用户看提示**（Snackbar）。
 *
 * ⚠️ **抽成纯函数是为了能单测** —— 「静默」这条规则是 SPEC §8.1.1 的核心，
 * 埋在 UI 的 `when` 里就没人能验证它。
 *
 * | 状态 | 手动触发 | 自动触发（进页面） |
 * |---|---|---|
 * | `Notice`「已是最新版本」 | 显示 | **静默** |
 * | `Failed` | 显示 | **静默** |
 * | `Available` | **显示**（弹对话框，不是 Snackbar） | **显示** |
 *
 * → 只有 `Available` 在两种触发下都可见 —— 这正是「**只有真的推送了新版本才提示**」。
 */
val UpdateUiState.shouldNotify: Boolean
    get() = when (this) {
        is UpdateUiState.Notice -> !silent
        is UpdateUiState.Failed -> !silent
        else -> false
    }

/**
 * 更新功能的 ViewModel —— **只在设置页手动触发**（SPEC §5.1 第 1 条）。
 *
 * ⚠️ **绝不在启动路径调用 [check]** —— `CLAUDE.md` §7.2 禁止启动路径联网。
 */
class UpdateViewModel(app: Application) : AndroidViewModel(app) {

    private val store = UpdateStore(app)

    private val _state = MutableStateFlow<UpdateUiState>(UpdateUiState.Idle)
    val state: StateFlow<UpdateUiState> = _state.asStateFlow()

    /** 当前更新源地址。 */
    var baseUrl: String = store.baseUrl
        private set

    /**
     * **内置中继地址**（构建期注入；未配置 = 空串）。
     *
     * 空串时客户端跳过中继这个候选源 —— 局域网自动发现照常可用。
     */
    val relayUrl: String get() = BuildConfig.RELAY_UPDATE_URL

    /** 上次检查时间（0 = 从未）。 */
    val lastCheckedAt: Long get() = store.lastCheckedAt

    /**
     * 用户点「安装」→ 打开系统安装器（SPEC-update §6.3）。
     *
     * ⚠️ **[context] 必须是 Activity 的 context** —— 实证（2026-11-12 vivo）：
     * 从 Application context 启动时系统安装器**不显示**。
     *
     * ⚠️ **没授权「安装未知来源应用」时不硬闯** —— 先跳系统设置页引导用户授权
     * （授权一次即永久有效），**状态保持不变** → 用户授权完回来直接再点一次即可
     * （不用重新下载）。
     *
     * ⚠️ **失败必须让用户看见** —— 硬失败时把状态置为 [UpdateUiState.Failed]，
     *    页面上的「更新失败：…」会**一直留着**。
     *    理由：vivo 的 logcat **时灵时不灵**（有时一条 App 日志都抓不到），
     *    只写日志等于没写。
     *
     * @return **null = 成功**；否则是**具体**原因（交给 UI 显示）
     */
    fun startInstall(context: Context): String? {
        // ⚠️ **从状态里取文件** —— 不用 ViewModel 的可变字段：
        //    `cleanup()`（页面离开时）会把它清空，而下载已经完成、文件还在。
        val ready = _state.value as? UpdateUiState.ReadyToInstall
        if (ready == null) {
            val reason = "状态不是 ReadyToInstall（当前=${_state.value.javaClass.simpleName}）"
            failInstall(reason)
            return reason
        }
        val apk = ready.apk
        Log.e("ZNote.Update", "开始安装：${apk.name} 大小=${apk.length()}")
        if (!ApkLauncher.canRequestInstall(context)) {
            Log.e("ZNote.Update", "未获得「安装未知来源应用」授权 → 跳系统设置页")
            val reason = ApkLauncher.openInstallPermissionSettings(context)
            if (reason != null) {
                failInstall(reason)
                return reason
            }
            // 跳去授权页了 → **状态不变**，用户授权完回来再点一次即可
            return "请在系统设置里允许「安装未知应用」，然后回到这里再点「安装更新」"
        }
        val reason = ApkLauncher.launch(context, apk)
        if (reason != null) {
            failInstall(reason)
            return reason
        }
        return null
    }

    /** 安装失败 → 记日志 + 落到状态里（页面会一直显示原因）。 */
    private fun failInstall(reason: String) {
        Log.e("ZNote.Update", "安装失败：$reason")
        _state.value = UpdateUiState.Failed(UpdateError.InstallerUnavailable(reason))
    }

    private var pendingManifest: UpdateManifest? = null
    private var apkFile: File? = null

    /**
     * 正在跑的下载任务 —— 取消时要**先取消协程**再删文件。
     *
     * ⚠️ 2026-11-12 vivo 真机崩在这：只删文件不取消协程 →
     *    协程在「已取消」状态下继续走到校验 → 文件已不在 → `FileNotFoundException` → 进程死。
     */
    private var downloadJob: Job? = null

    /** 全部源都失败时的**最有信息量**的那个错误。 */
    private var lastFailure: UpdateError? = null

    /** 保存更新源地址。 */
    fun setBaseUrl(url: String) {
        baseUrl = url.trim().trimEnd('/')
        store.baseUrl = baseUrl
    }

    /**
     * 触发检查更新。
     *
     * 流程：**按序试候选源**（SPEC §4.4）→ 第一个取到清单的即采用
     * → 校验合法性 → 比较 versionCode（含降级防护）。
     *
     * @param silent **静默模式**（进页面自动检查用，SPEC §8.1.1）——
     *   「已是最新」与「失败」都不主动弹提示，只有**真有新版本**才弹对话框。
     *   手动触发（用户点按钮）传 `false` → 一律给反馈。
     */
    fun check(silent: Boolean = false) {
        _state.value = UpdateUiState.Checking()
        viewModelScope.launch {
            val fetched = fetchFromCandidates()
            if (fetched == null) {
                _state.value = UpdateUiState.Failed(
                    lastFailure ?: UpdateError.Unreachable(null),
                    silent,
                )
                return@launch
            }
            val (source, manifest) = fetched
            // ⚠️ **记住成功的源** —— 下次先试它（省掉一次往返）
            store.rememberSource(source.id, source.baseUrl)
            val installed = installedVersionCode()
            val highest = store.highestVersionCode(installed)
            store.lastCheckedAt = System.currentTimeMillis()
            when (val decision = decideUpdate(highest, manifest)) {
                is UpdateDecision.Available -> {
                    pendingManifest = decision.manifest
                    _state.value = UpdateUiState.Available(decision.manifest)
                }
                is UpdateDecision.AlreadyLatest ->
                    _state.value = UpdateUiState.Notice("已是最新版本", silent)
                is UpdateDecision.DowngradeBlocked ->
                    _state.value = UpdateUiState.Failed(
                        UpdateError.Downgrade(decision.remote, decision.highest),
                        silent,
                    )
            }
        }
    }

    /**
     * 按序试候选源，取第一个成功的（SPEC §4.4）。
     *
     * 顺序：上次成功 → 中继 → 用户手填的地址 → **局域网自动发现**。
     * 自动发现放最后 —— 它要发广播、可能等一两秒，不能拖慢"上次就能用"的场景。
     */
    private suspend fun fetchFromCandidates(): Pair<UpdateSource, UpdateManifest>? {
        var failure: UpdateError? = null

        for (source in candidateSources()) {
            _state.value = UpdateUiState.Checking("正在连接${source.label}…")
            try {
                return source to source.fetchLatest()
            } catch (e: UpdateError) {
                failure = moreInformative(failure, e)
            }
        }

        // 自动发现 —— 产出候选地址后挨个试
        _state.value = UpdateUiState.Checking("正在查找局域网里的更新服务…")
        for (base in LanDiscovery.discover()) {
            val source = LanUpdateSource(base)
            try {
                return source to source.fetchLatest()
            } catch (e: UpdateError) {
                failure = moreInformative(failure, e)
            }
        }

        lastFailure = failure
        return null
    }

    /** 候选源（按优先级，去重）。 */
    private fun candidateSources(): List<UpdateSource> {
        val byUrl = LinkedHashMap<String, UpdateSource>()

        // 1) 上次成功的源 —— 最快命中
        val lastUrl = store.lastSourceUrl
        if (lastUrl.isNotBlank()) {
            byUrl[lastUrl] = if (store.lastSourceId == ID_RELAY) {
                RelayUpdateSource(lastUrl)
            } else {
                LanUpdateSource(lastUrl)
            }
        }

        // 2) 中继 —— 跨网可用（地址构建期注入，未部署时为空）
        val relay = BuildConfig.RELAY_UPDATE_URL
        if (relay.isNotBlank()) {
            byUrl.putIfAbsent(relay, RelayUpdateSource(relay))
        }

        // 3) 用户手填的地址
        if (baseUrl.isNotBlank()) {
            byUrl.putIfAbsent(baseUrl, LanUpdateSource(baseUrl))
        }

        return byUrl.values.toList()
    }

    /**
     * 哪个错误更值得报给用户。
     *
     * 「清单不合法」比「连不上」信息量大 —— 前者说明**连上了但内容不对**，
     * 后者可能只是电脑没开机。
     */
    private fun moreInformative(previous: UpdateError?, next: UpdateError): UpdateError =
        if (previous is UpdateError.InvalidManifest) previous else next

    /** 下载 → 校验 → 交给系统安装器。 */
    fun download() {
        val manifest = pendingManifest ?: return
        // 连点两次「下载并安装」→ 先把上一次的任务停掉，别让两个协程写同一个文件
        downloadJob?.cancel()
        _state.value = UpdateUiState.Downloading(manifest, 0, manifest.size)
        downloadJob = viewModelScope.launch {
            val target = ApkDownloader.targetFile(getApplication())
            apkFile = target
            try {
                // ⚠️ **速率在回调里现算** —— 相邻两次回调之间的瞬时速率。
                //    用于「预计剩余时间」（SPEC §8.2.1）。
                var lastTickMs = 0L
                var lastBytes = 0L
                ApkDownloader.download(
                    context = getApplication(),
                    url = manifest.url,
                    target = target,
                ) { downloaded, total ->
                    val now = SystemClock.elapsedRealtime()
                    val speed = if (lastTickMs > 0 && now > lastTickMs) {
                        (downloaded - lastBytes) * 1000L / (now - lastTickMs)
                    } else {
                        0L
                    }
                    lastTickMs = now
                    lastBytes = downloaded
                    _state.value = UpdateUiState.Downloading(manifest, downloaded, total, speed)
                }

                // ⚠️ **先确认协程还活着** —— 2026-11-12 vivo 真机崩在这（crash buffer）：
                //   `FileNotFoundException: .../cache/znote-update.apk`，
                //   且异常信息里写着 `Suppressed: qg1{Cancelling}`。
                //   成因：**用户离开更新页** → `DisposableEffect.onDispose` → `vm.cleanup()`
                //   删掉了临时 APK → **viewModelScope 之外的取消信号传不到这里**，
                //   而 `ApkVerifier.verify` / `ApkInstaller.install` **不是 suspend 函数**
                //   → **它们不检查取消** → 协程在「已取消」状态下继续跑 → 文件已不在 → 崩溃。
                //   → 显式检查：已取消就安静退出。
                if (!coroutineContext.isActive) return@launch

                // ⚠️ **再确认文件真的在** —— 同一次崩溃的第二道防线。
                if (!target.exists() || target.length() <= 0L) {
                    throw UpdateError.DownloadFailed(
                        IllegalStateException("下载完成后文件不存在：${target.name}"),
                    )
                }

                _state.value = UpdateUiState.Verifying(manifest)
                ApkVerifier.verify(getApplication(), target, manifest)

                if (!coroutineContext.isActive) return@launch

                // ⚠️ **不自动交给系统安装器** —— 由用户点「安装」按钮触发（[startInstall]）。
                //    2026-11-12 vivo 实测：自动启动确认页**拉不起来**（SPEC-update §6.2）；
                //    改成 `FileProvider` + `ACTION_VIEW` 后，**安装必须是用户主动的一下**。
                _state.value = UpdateUiState.ReadyToInstall(manifest, target)
            } catch (e: UpdateError) {
                _state.value = UpdateUiState.Failed(e)
            } catch (e: CancellationException) {
                // 协程被取消（用户取消下载 / 离开页面）—— **不是错误**，不弹失败提示
                throw e
            } catch (e: Exception) {
                // ⚠️ **任何异常都不许逃出去**（`CLAUDE.md` §3.3）——
                //    逃出去 = 进程崩溃 = 用户看到「闪退」且什么都不知道。
                Log.e("ZNote.Update", "更新流程异常：${e.javaClass.simpleName}: ${e.message}", e)
                _state.value = UpdateUiState.Failed(UpdateError.DownloadFailed(e))
            }
        }
    }

    /**
     * 读取并清除上一次安装结果 —— UI 进页面时调用（安装是异步的）。
     *
     * @return null = 没有待展示的结果
     */
    fun consumeInstallOutcome(): Pair<InstallOutcome, String?>? {
        val (outcome, message) = store.consumeLastInstallOutcome()
        if (outcome == InstallOutcome.NONE) return null
        return outcome to message
    }

    /** 清掉临时 APK（用户取消安装 / 离开页面时）。 */
    fun cleanup() {
        // ⚠️ **先取消协程，再删文件** —— 顺序反了会让协程拿着「已删除的文件」继续跑。
        downloadJob?.cancel()
        downloadJob = null
        // ⚠️ **`ReadyToInstall` 时绝不删** —— 安装包已经校验通过、就等用户点「安装」，
        //    这时删文件等于把用户下载的成果扔掉（离开页面再回来就装不上了）。
        //    由 `ACTION_PACKAGE_ADDED` 回执（装了）或用户主动取消（[cancelDownload]）来清。
        if (_state.value is UpdateUiState.ReadyToInstall) {
            Log.e("ZNote.Update", "安装包待装中 —— 不清理")
            return
        }
        Log.e("ZNote.Update", "清理临时 APK：${apkFile?.name ?: "(无)"}")
        ApkDownloader.cleanup(apkFile ?: return)
        apkFile = null
    }

    /** 用户点「取消下载」—— 取消协程 + 删半截文件 + 回到空闲态。 */
    fun cancelDownload() {
        downloadJob?.cancel()
        downloadJob = null
        ApkDownloader.cleanup(apkFile ?: return)
        apkFile = null
        reset()
    }

    /** 回到空闲态（关掉提示）。 */
    fun reset() {
        _state.value = UpdateUiState.Idle
    }

    /** 当前已安装的 versionCode。 */
    private fun installedVersionCode(): Int = try {
        val info = getApplication<Application>().packageManager.getPackageInfo(
            getApplication<Application>().packageName,
            0,
        )
        @Suppress("DEPRECATION")
        info.versionCode
    } catch (e: Exception) {
        0
    }
}
