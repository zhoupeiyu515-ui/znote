package app.znote.update

/**
 * 更新通道的网络策略 —— **纯逻辑**（可 JVM 单测）。
 *
 * ## 为什么需要它
 *
 * SPEC §4.3 原打算用 `network_security_config.xml`「只对私有网段放行明文」。
 * **但 Android 的 `networkSecurityConfig` 不支持 CIDR** —— `<domain>` 只能填主机名，
 * 而局域网的 IP 是**动态的**，无法预列。
 *
 * 所以策略挪到**代码层**：
 *
 * - manifest 侧：`base-config cleartextTrafficPermitted="true"`（全局允许明文）
 * - 代码侧：**只有私有网段 / localhost 才允许用 http**，其余一律要求 https
 *
 * 这样"误连公共 Wi-Fi 的明文源"这条风险被挡住，且不依赖 manifest 的静态列表。
 *
 * ## 为什么明文本身可接受
 *
 * 信任不来自 TLS，而来自**签名证书指纹校验**（SPEC §2.3）：
 * TLS 防"传输被偷看"，指纹防"包被换掉" —— 后者才是这里的关键。
 */
object UpdateNetworkPolicy {

    /**
     * 该 URL 是否可以走明文 http。
     *
     * @return true = 私有网段 / localhost，允许 http
     */
    fun allowsCleartext(url: String): Boolean {
        val host = hostOf(url) ?: return false
        return isPrivateHost(host)
    }

    /**
     * 校验 URL 可用性：
     *
     * - 必须是 http / https（`file://` / `content://` 一律拒绝）
     * - 走 http 时**主机必须是私有网段 / localhost**
     */
    fun isAcceptableUrl(url: String): Boolean {
        if (!url.startsWith("http://") && !url.startsWith("https://")) return false
        if (url.startsWith("https://")) return true
        return allowsCleartext(url)
    }

    /** 取出 URL 的主机名（无 scheme 时按纯主机名处理）。 */
    fun hostOf(url: String): String? {
        val withoutScheme = when {
            url.startsWith("http://") -> url.removePrefix("http://")
            url.startsWith("https://") -> url.removePrefix("https://")
            else -> return null
        }
        val authority = withoutScheme.substringBefore('/').substringBefore('?')
        if (authority.isBlank()) return null
        // 去掉端口与 IPv6 的方括号
        val host = authority.substringBeforeLast(':').trim('[', ']')
        return host.ifBlank { null }
    }

    /**
     * 是否私有网段 / localhost。
     *
     * | 段 | 范围 |
     * |---|---|
     * | `localhost` / `127.0.0.0/8` | 回环 |
     * | `10.0.0.0/8` | 私有 |
     * | `172.16.0.0/12` | 私有（`172.16`–`172.31`） |
     * | `192.168.0.0/16` | 私有 |
     * | `::1` | IPv6 回环 |
     */
    fun isPrivateHost(host: String): Boolean {
        val h = host.lowercase().removePrefix("[").removeSuffix("]")
        if (h == "localhost" || h == "::1") return true
        if (h.startsWith("127.")) return true

        val parts = h.split('.')
        if (parts.size != 4) return false
        val octets = parts.map { it.toIntOrNull() ?: return false }
        if (octets.any { it !in 0..255 }) return false

        return when {
            octets[0] == 10 -> true
            octets[0] == 192 && octets[1] == 168 -> true
            octets[0] == 172 && octets[1] in 16..31 -> true
            else -> false
        }
    }
}
