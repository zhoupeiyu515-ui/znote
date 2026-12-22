package app.znote.update

import android.content.Context

/**
 * 更新功能的本地记录 —— **三个字段**（SPEC §8.1 / §2.4）。
 *
 * | 字段 | 用途 |
 * |---|---|
 * | `baseUrl` | 更新源地址（局域网 `http://<电脑IP>:8000` / 阶段 C 的中继地址） |
 * | `lastCheckedAt` | 上次检查时间（展示用） |
 * | `highestVersionCode` | **已装过的最高 versionCode** —— 降级防护的依据 |
 *
 * ⚠️ **`highestVersionCode` 是客户端自防，不信服务端**（SPEC §2.4）：
 * 中继被控制时最多能**阻止更新**，不能**降级**。
 */
class UpdateStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** 更新源地址（不含尾部斜杠）。 */
    var baseUrl: String
        get() = prefs.getString(KEY_BASE_URL, "") ?: ""
        set(value) = prefs.edit().putString(KEY_BASE_URL, value.trim().trimEnd('/')).apply()

    /**
     * **上次成功取到清单的源** —— 标识 + 地址（SPEC §4.4 的第 1 优先位）。
     *
     * ⚠️ 为什么要记：局域网 IP 是 DHCP 动态的，中继可能下线 ——
     *    记住上次用的那个，下次**先试它**，命中就一秒内完成。
     */
    var lastSourceId: String
        get() = prefs.getString(KEY_LAST_SOURCE_ID, "") ?: ""
        set(value) = prefs.edit().putString(KEY_LAST_SOURCE_ID, value).apply()

    /** 上次成功的源的地址（与 [lastSourceId] 配对）。 */
    var lastSourceUrl: String
        get() = prefs.getString(KEY_LAST_SOURCE_URL, "") ?: ""
        set(value) = prefs.edit().putString(KEY_LAST_SOURCE_URL, value.trim().trimEnd('/')).apply()

    /** 记住上次成功的源（成功取到清单时调用）。 */
    fun rememberSource(id: String, url: String) {
        prefs.edit()
            .putString(KEY_LAST_SOURCE_ID, id)
            .putString(KEY_LAST_SOURCE_URL, url.trim().trimEnd('/'))
            .apply()
    }

    /** 上次检查更新的时间戳（0 = 从未检查过）。 */
    var lastCheckedAt: Long
        get() = prefs.getLong(KEY_LAST_CHECKED, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_CHECKED, value).apply()

    /**
     * 已装过的最高 versionCode —— **降级防护的依据**。
     *
     * 首次调用时用**当前已装版本**兜底（全新安装没有历史记录，
     * 见 SPEC §11 场景 16）→ 不会误报"有新版本"。
     *
     * @param installedVersionCode 当前已安装的 versionCode
     */
    fun highestVersionCode(installedVersionCode: Int): Int {
        val recorded = prefs.getInt(KEY_HIGHEST_VERSION, 0)
        if (recorded <= 0) {
            // 首次：把当前已装版本记下来
            prefs.edit().putInt(KEY_HIGHEST_VERSION, installedVersionCode).apply()
            return installedVersionCode
        }
        // 取两者较大值 —— 记录只会往高处走
        return maxOf(recorded, installedVersionCode)
    }

    /** 记录已装过的版本号（**只增不减**，防止被降级后"忘记"更高版本）。 */
    fun recordVersionCode(versionCode: Int) {
        val recorded = prefs.getInt(KEY_HIGHEST_VERSION, 0)
        if (versionCode > recorded) {
            prefs.edit().putInt(KEY_HIGHEST_VERSION, versionCode).apply()
        }
    }

    /**
     * App 启动时兜底记录版本（**不依赖 `PACKAGE_ADDED` 广播**）——
     * 2026-12-22 · 审计 A4 的第二道保险。
     *
     * 更新安装会把 App 置为 stopped 状态，系统广播未必送达静态 receiver →
     * 只靠 `UpdateInstallReceiver` 的话，`highestVersionCode` 可能永远停在首次记录的值。
     * App 被打开时（升级后的第一次启动）对比「已安装 versionCode」与
     * 「记录的最高版本」即可补上：更新后打开 App 是必经路径，比广播可靠。
     *
     * @param installedVersionCode 当前已安装的 versionCode
     * @return 是否是一次**从旧版本升上来**的升级（会顺带写入 `InstallOutcome.SUCCESS`）；
     *   首次安装（没有历史记录）只记录版本，不写「已更新」结果。
     */
    fun noteInstalledVersion(installedVersionCode: Int): Boolean {
        val recorded = prefs.getInt(KEY_HIGHEST_VERSION, 0)
        if (installedVersionCode <= recorded) return false
        val upgraded = recorded > 0
        prefs.edit().putInt(KEY_HIGHEST_VERSION, installedVersionCode).apply()
        if (upgraded) setLastInstallOutcome(InstallOutcome.SUCCESS, null)
        return upgraded
    }

    /**
     * 上一次安装的结果 —— 由 [UpdateInstallReceiver] 写入，UI 读取后展示并清除。
     *
     * 安装是异步的（用户要在系统弹窗里点「安装」），所以结果不能靠返回值传递。
     */
    fun setLastInstallOutcome(outcome: InstallOutcome, message: String?) {
        prefs.edit()
            .putString(KEY_LAST_OUTCOME, outcome.name)
            .putString(KEY_LAST_OUTCOME_MESSAGE, message)
            .apply()
    }

    /** 读取并清除上次安装结果（只展示一次）。 */
    fun consumeLastInstallOutcome(): Pair<InstallOutcome, String?> {
        val outcome = runCatching {
            InstallOutcome.valueOf(prefs.getString(KEY_LAST_OUTCOME, null) ?: "NONE")
        }.getOrDefault(InstallOutcome.NONE)
        val message = prefs.getString(KEY_LAST_OUTCOME_MESSAGE, null)
        prefs.edit().remove(KEY_LAST_OUTCOME).remove(KEY_LAST_OUTCOME_MESSAGE).apply()
        return outcome to message
    }

    private companion object {
        const val PREFS_NAME = "znote_update"
        const val KEY_BASE_URL = "base_url"
        const val KEY_LAST_CHECKED = "last_checked_at"
        const val KEY_HIGHEST_VERSION = "highest_version_code"
        const val KEY_LAST_OUTCOME = "last_outcome"
        const val KEY_LAST_OUTCOME_MESSAGE = "last_outcome_message"
        const val KEY_LAST_SOURCE_ID = "last_source_id"
        const val KEY_LAST_SOURCE_URL = "last_source_url"
    }
}

/**
 * 上一次安装的结果。
 *
 * ⚠️ **2026-11-12 的变化**：安装路径从 `PackageInstaller.Session` 改成
 * `FileProvider` + `ACTION_VIEW`（SPEC-update §6.1）→ **没有状态回执广播了**，
 * 成功与否只能靠 `ACTION_PACKAGE_ADDED` 判断（[UpdateInstallReceiver] 写入）。
 * → `CANCELLED` / `FAILED` 现在**不会**被记录（用户取消时没有任何广播），
 * 用户下次进更新页会看到「有新版本」→ 重新装即可（**取消不算错误**，符合 SPEC §9）。
 */
enum class InstallOutcome {
    /** 没有待展示的结果。 */
    NONE,

    /** 安装成功。 */
    SUCCESS,

    /** 用户取消（**不算错误**）。 */
    CANCELLED,

    /** 真失败。 */
    FAILED,
}
