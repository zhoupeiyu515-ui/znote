package app.znote.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * 版本源 —— **三种源，同一个接口**（SPEC §4.1）。
 *
 * | 源 | 实现 | 何时可用 |
 * |---|---|---|
 * | 中继 R2 | [RelayUpdateSource] | 部署后（地址构建期注入） |
 * | 局域网直连 | [LanUpdateSource] | **现在** |
 * | 局域网自动发现 | [LanDiscovery] → 产出 baseUrl 后转 [LanUpdateSource] | **现在** |
 *
 * 「自动发现」不单开一个接口 —— 它只是**自动产出一个 baseUrl**，
 * 拿到之后仍然走 [LanUpdateSource]（SPEC §4.5）。
 */
interface UpdateSource {
    /** 源标识 —— 用来记住「上次成功的是哪个」（SPEC §4.4）。 */
    val id: String

    /**
     * **短名** —— 界面显示用（「正在连接局域网…」）。
     *
     * ⚠️ 不要放 URL —— 地址可能很长，会把按钮文字撑破。
     */
    val label: String

    /** 源地址 —— 记住它，下次直接从这里开始试。 */
    val baseUrl: String

    /** 拉取最新版本清单。失败抛 [UpdateError]。 */
    suspend fun fetchLatest(): UpdateManifest
}

/**
 * 局域网直连版本源 —— `GET <baseUrl>/latest.json`。
 *
 * **为什么明文 HTTP 可接受**：信任不来自 TLS，而来自**签名证书指纹校验**
 * （SPEC §2.3）—— TLS 防"被偷看"，指纹防"被换掉"，后者才是这里的关键。
 * 明文只在 `network_security_config.xml` 里对**私有网段**放行，不是全局放行。
 */
class LanUpdateSource(override val baseUrl: String) : UpdateSource {

    override val id: String = ID_LAN
    override val label: String get() = "局域网"

    override suspend fun fetchLatest(): UpdateManifest =
        fetchLatestJson(baseUrl, CONNECT_TIMEOUT_MS_LAN)
}

/**
 * 中继 R2 版本源 —— `GET <baseUrl>/latest.json`。
 *
 * ⚠️ **与局域网源的唯一实质差别**：中继在公网 → **必须 https**
 * （局域网源允许 http 私有网段，公网明文不行 —— 见 [UpdateNetworkPolicy]）。
 */
class RelayUpdateSource(override val baseUrl: String) : UpdateSource {

    override val id: String = ID_RELAY
    // V2.82：更新源已改用 GitHub Pages（D66）—— 文案不再叫「中继」（「正在连接中继…」）。
    override val label: String get() = "GitHub Pages"

    override suspend fun fetchLatest(): UpdateManifest {
        if (!baseUrl.startsWith("https://")) {
            throw UpdateError.Unreachable(null)
        }
        return fetchLatestJson(baseUrl, CONNECT_TIMEOUT_MS_RELAY)
    }
}

/** 源标识常量 —— 与 [UpdateStore] 里记录的字符串一致。 */
const val ID_LAN = "lan"
const val ID_RELAY = "relay"

/**
 * 取清单 —— 两个源共用的实现。
 *
 * ⚠️ **返回的 manifest 里 `url` 已绝对化**（相对路径按**实际连上的 baseUrl** 解析，
 * SPEC §3.1.1）—— 下载器拿到的因此一定是可直接下载的绝对地址。
 */
internal suspend fun fetchLatestJson(baseUrl: String, connectTimeoutMs: Int): UpdateManifest =
    withContext(Dispatchers.IO) {
        // 更新源本身也要过网络策略：http 只允许私有网段 / localhost
        if (!UpdateNetworkPolicy.isAcceptableUrl(baseUrl)) {
            throw UpdateError.InvalidManifest()
        }

        val url = URL("${baseUrl.trimEnd('/')}/latest.json")
        val connection = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = connectTimeoutMs
            readTimeout = READ_TIMEOUT_MS
            // 不跟随重定向到非 http(s)（防止被引到 file:// 之类）
            instanceFollowRedirects = true
        }
        try {
            val code = connection.responseCode
            if (code != HttpURLConnection.HTTP_OK) {
                throw UpdateError.Unreachable(null)
            }
            val text = connection.inputStream.bufferedReader().use { it.readText() }
            val manifest = UpdateManifestParser.parse(text)
            manifest.copy(url = UpdateManifestParser.resolveDownloadUrl(baseUrl, manifest.url))
        } catch (e: UpdateError) {
            throw e
        } catch (e: Exception) {
            // 解析失败已在 parse 内部转成 InvalidManifest；这里兜底网络类异常
            throw UpdateError.Unreachable(e)
        } finally {
            connection.disconnect()
        }
    }

/**
 * 连接超时 —— **局域网与公网分开**。
 *
 * ⚠️ 局域网给 3 秒：同网段本来就该毫秒级连上，连不上就是"地址不对/机器没开"，
 *    等 8 秒纯属浪费用户耐心。公网给 8 秒：跨境链路可能慢。
 */
private const val CONNECT_TIMEOUT_MS_LAN = 3_000
private const val CONNECT_TIMEOUT_MS_RELAY = 8_000
private const val READ_TIMEOUT_MS = 5_000
