package app.znote.update

import org.json.JSONObject

/**
 * 版本清单 —— 协议见 [`docs/SPEC-update.md`](../../../../docs/SPEC-update.md) §3。
 *
 * 字段与 `tools/serve_update.py` 生成的 `latest.json` **逐字段对应**。
 */
data class UpdateManifest(
    /** 唯一的大小判据 —— 与 `build.gradle.kts` 的 `versionCode` 严格一致。 */
    val versionCode: Int,
    /** 仅展示。 */
    val versionName: String,
    /**
     * APK 直链（http / https）。
     *
     * ⚠️ **解析完一定是绝对 URL** —— 清单里可以是相对路径（§3.1.1），
     * 但源层会用**自己实际连上的 baseUrl** 把它绝对化后才交到这里。
     */
    val url: String,
    /** APK 字节数 —— 下载前先比对剩余空间。 */
    val size: Long,
    /** APK 文件 sha256（小写 hex）。 */
    val sha256: String,
    /** **签名证书**指纹（小写 hex）—— 与 `sha256` 是两回事。 */
    val certSha256: String,
    /** 展示用。 */
    val publishedAt: String? = null,
    /** 更新说明（≤200 字）。 */
    val notes: String? = null,
)

/**
 * 更新流程的失败类型 —— 每种对应 SPEC §9 的一条用户可读文案。
 *
 * **不要用裸异常**：文案必须能区分"连不上"与"被篡改"——后者是安全事件。
 */
sealed class UpdateError(message: String) : Exception(message) {
    /** 连不上源（IP 错 / 电脑关机 / 超时）。 */
    class Unreachable(cause: Throwable?) :
        UpdateError("无法连接更新源 —— 检查电脑是否开着、地址是否正确")

    /** 返回的不是合法 JSON，或字段不合法。 */
    class InvalidManifest : UpdateError("更新源返回的数据无法识别")

    /** 下载失败。 */
    class DownloadFailed(cause: Throwable?) :
        UpdateError("下载失败：${cause?.message ?: "未知原因"}")

    /** sha256 不符 → 文件已被删除。 */
    class HashMismatch : UpdateError("下载的文件校验不通过，已删除")

    /**
     * **签名证书指纹不符** —— 这是本功能里最重要的失败。
     *
     * 它意味着"下载到的包不是我们签的" → 可能被篡改。**必须明确告诉用户**，
     * 而不是让系统弹一个"解析包错误"让人一头雾水。
     */
    class SignatureMismatch : UpdateError("下载的安装包签名与已安装版本不一致，已拒绝安装（可能已被篡改）")

    /** 剩余空间不足。 */
    class NotEnoughSpace(val neededMb: Long) :
        UpdateError("存储空间不足，无法下载安装包（需要 $neededMb MB）")

    /** 系统不允许安装此包。 */
    class InstallNotSupported(cause: Throwable?) :
        UpdateError("当前设备不允许安装此安装包")

    /** 安装失败（系统原因）。 */
    class InstallFailed(cause: Throwable?) :
        UpdateError("安装失败：${cause?.message ?: "未知原因"}")

    /**
     * **打不开系统安装器**（2026-11-12 新增）。
     *
     * ⚠️ 为什么要单独一类：vivo 这类国产 ROM 的日志系统**时灵时不灵**
     * （同一台机器上，有时 `logcat` 能看到 App 的日志，有时一条都没有）
     * → **失败原因必须落在用户看得见的地方**，不能只写日志
     * （`CLAUDE.md` §3.3「禁止吞异常」+ P5「失败要显性」）。
     *
     * @param reason **具体**原因（哪一步失败、异常是什么）
     */
    class InstallerUnavailable(val reason: String) :
        UpdateError("打不开系统安装器：$reason")

    /**
     * 清单版本比**本地记录的最高 versionCode** 还旧 → **拒绝**（降级防护）。
     *
     * @param remote 清单里的版本号
     * @param highest 本地记录的最高版本号
     */
    class Downgrade(remote: Int, highest: Int) :
        UpdateError("这是旧版本（$remote），当前装的是 $highest")
}

/**
 * 清单解析与校验 —— **纯逻辑**（不碰网络、不碰 Android API），可 JVM 单测。
 *
 * 校验规则来自 SPEC §3.2：
 *
 * | # | 规则 |
 * |---|---|
 * | 1 | `versionCode` 必须为正整数 |
 * | 2 | `url` 必须是**相对路径**或 http/https 绝对 URL（不接受 `file://` / `content://`） |
 * | 3 | `certSha256` 为 64 位小写 hex |
 * | 4 | `sha256` 为 64 位小写 hex |
 */
object UpdateManifestParser {

    /**
     * URL 里的 scheme 前缀（如 `https:`）—— 用于区分「相对路径」与「带 scheme 的绝对地址」。
     *
     * ⚠️ 刻意**允许只匹配前缀**：`file:/etc/passwd`（单斜杠）也必须被识别成带 scheme，
     *    否则会被当成相对路径拼到 base 后面（虽然拼出来的地址无害，但那是"靠运气"的安全）。
     */
    private val SCHEME = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:")

    /** 解析 `latest.json` 文本。失败抛 [UpdateError.InvalidManifest]。 */
    fun parse(text: String): UpdateManifest {
        val json = try {
            JSONObject(text)
        } catch (e: Exception) {
            throw UpdateError.InvalidManifest()
        }

        // ⚠️ **必须查原始类型** —— `org.json` 的 `optInt("3")` 会把字符串 `"3"` 静默转成 3，
        //    但规格要求"正整数"（场景 6：字符串 → 拒绝）。
        val rawVersion = json.opt("versionCode")
        if (rawVersion !is Number) throw UpdateError.InvalidManifest()
        val versionNumber = rawVersion.toDouble()
        if (versionNumber <= 0 || versionNumber % 1.0 != 0.0) {
            throw UpdateError.InvalidManifest()
        }
        val versionCode = versionNumber.toInt()

        val url = json.optString("url")
        // ⚠️ 这里只校验**形态** —— 相对路径此时还不知道 baseUrl，没法做网络策略检查。
        //    绝对化与网络策略都在 [resolveDownloadUrl] 里做（源层知道自己的 baseUrl）。
        if (!isAcceptableManifestUrl(url)) {
            throw UpdateError.InvalidManifest()
        }

        val sha256 = json.optString("sha256")
        if (!isHex64(sha256)) throw UpdateError.InvalidManifest()

        val certSha256 = json.optString("certSha256")
        if (!isHex64(certSha256)) throw UpdateError.InvalidManifest()

        // 同理 —— size 也必须是数值，不能是字符串
        val rawSize = json.opt("size")
        if (rawSize !is Number) throw UpdateError.InvalidManifest()
        val size = rawSize.toLong()
        if (size <= 0L) throw UpdateError.InvalidManifest()

        return UpdateManifest(
            versionCode = versionCode,
            versionName = json.optString("versionName"),
            url = url,
            size = size,
            sha256 = sha256.lowercase(),
            certSha256 = certSha256.lowercase(),
            publishedAt = json.optString("publishedAt").ifBlank { null },
            notes = json.optString("notes").ifBlank { null },
        )
    }

    /**
     * 清单里的 `url` 形态是否可接受（**不做网络策略检查** —— 见 §3.1.1）。
     *
     * | 写法 | 结果 |
     * |---|---|
     * 相对路径（`x.apk` / `/apk/x.apk`） | ✅ |
     * `http://` / `https://` 绝对 URL | ✅（网络策略另查） |
     * 其它 scheme（`file:` / `content:` / `ftp:` …） | ❌ |
     */
    fun isAcceptableManifestUrl(url: String): Boolean {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return false
        val scheme = SCHEME.find(trimmed) ?: return true   // 无 scheme → 相对路径
        val name = scheme.value.removeSuffix(":").lowercase()
        return name == "http" || name == "https"
    }

    /**
     * 把清单里的 `url` **绝对化** —— 相对路径用**实际连上的那个源**的 baseUrl 解析。
     *
     * ⚠️ **为什么必须相对实际连上的源**：提供方可能有多块网卡，
     *    手机能连上的那块**未必是清单里写死的那块**（§3.1.1）。
     *
     * @throws UpdateError.InvalidManifest URL 形态非法，或解析结果违反网络策略
     */
    fun resolveDownloadUrl(baseUrl: String, url: String): String {
        val trimmed = url.trim()
        if (!isAcceptableManifestUrl(trimmed)) throw UpdateError.InvalidManifest()

        val resolved = if (SCHEME.containsMatchIn(trimmed)) {
            trimmed
        } else {
            val base = baseUrl.trimEnd('/')
            if (base.isEmpty()) throw UpdateError.InvalidManifest()
            val path = trimmed.trimStart('/')
            if (path.isEmpty()) throw UpdateError.InvalidManifest()
            "$base/$path"
        }
        // 网络策略：http 只允许私有网段 / localhost（明文放行策略在代码层）
        if (!UpdateNetworkPolicy.isAcceptableUrl(resolved)) {
            throw UpdateError.InvalidManifest()
        }
        return resolved
    }

    /** 64 位小写 hex。 */
    private fun isHex64(value: String): Boolean =
        value.length == 64 && value.all { it in '0'..'9' || it in 'a'..'f' }
}

/**
 * 版本比较的结果 —— SPEC §5 流程里"比较 versionCode"那一步。
 */
sealed class UpdateDecision {
    /** 有新版本可装。 */
    data class Available(val manifest: UpdateManifest) : UpdateDecision()

    /** 已是最新版本。 */
    data object AlreadyLatest : UpdateDecision()

    /**
     * 清单版本比**本地记录的最高 versionCode** 还旧 → **拒绝**（降级防护）。
     *
     * @param remote 清单里的版本号
     * @param highest 本地记录的最高 versionCode
     */
    data class DowngradeBlocked(val remote: Int, val highest: Int) : UpdateDecision()
}

/**
 * 版本比较 —— **降级防护在这里**。
 *
 * `highest` 是**本地记录的最高 versionCode**，不是当前已装版本：
 * 两者可以不同（装了旧包，但记录里有过更高的版本）→ 那样也不许再降级。
 *
 * @param highest 本地记录的最高 versionCode（首次安装 = 当前已装版本）
 * @param manifest 远端清单
 */
fun decideUpdate(highest: Int, manifest: UpdateManifest): UpdateDecision = when {
    manifest.versionCode > highest -> UpdateDecision.Available(manifest)
    manifest.versionCode == highest -> UpdateDecision.AlreadyLatest
    else -> UpdateDecision.DowngradeBlocked(manifest.versionCode, highest)
}
