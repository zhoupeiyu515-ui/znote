package app.znote.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException

/**
 * **局域网自动发现** —— 让「检查更新」不需要先填地址。
 *
 * 协议见 [`docs/SPEC-update.md`](../../../../docs/SPEC-update.md) §4.5：
 *
 * ```
 * 手机 → 广播（255.255.255.255:<port> + 本机子网定向广播 x.y.z.255:<port>）
 *       payload = "ZNOTE-UPDATE-DISCOVER/1"
 * 电脑 → 单播回应
 *       payload = {"app":"znote","port":8000,"ips":["192.168.1.10", ...]}
 * ```
 *
 * **为什么电脑要回全部 IP**：提供方可能同时挂着 WiFi / 有线 / VPN / 虚拟网卡，
 * 而手机**能连上的那个未必是默认路由那个** → 手机挨个试探（[discover] 只负责收集，
 * 试探由调用方做）。
 *
 * **不做什么**：这里不校验任何东西 —— 信任根是**签名证书指纹**（SPEC §2.3），
 * 不是"谁回了这个广播包"。
 */
object LanDiscovery {

    /** 探测包内容 —— 与 `tools/serve_update.py` 的 `DISCOVER_PROBE` 必须一致。 */
    const val PROBE = "ZNOTE-UPDATE-DISCOVER/1"

    /** 回应里的应用标识 —— 避免把局域网里**别的**服务误认成更新源。 */
    const val APP_ID = "znote"

    /** 默认端口 —— 与 `serve_update.py` 的 `--port` 默认值一致。 */
    const val DEFAULT_PORT = 8000

    /**
     * **纯逻辑**：把一次 UDP 回应的文本解析成候选 baseUrl 列表。
     *
     * @param json 回应报文
     * @param defaultPort 报文里没带 `port` 时用的端口
     * @return 候选地址（`http://<ip>:<port>`）；报文不是本应用的 → 空列表
     */
    fun parseResponse(json: String, defaultPort: Int): List<String> {
        val obj = try {
            JSONObject(json)
        } catch (e: Exception) {
            return emptyList()
        }
        // ⚠️ **必须比对 app 标识** —— 局域网里可能有别的 UDP 服务在回应
        if (obj.optString("app") != APP_ID) return emptyList()

        val port = when (val raw = obj.opt("port")) {
            is Number -> raw.toInt().takeIf { it in 1..65535 } ?: defaultPort
            else -> defaultPort
        }
        val ips = obj.optJSONArray("ips") ?: return emptyList()
        val out = LinkedHashSet<String>()
        for (i in 0 until ips.length()) {
            val ip = ips.optString(i).trim()
            // 只要 IPv4 —— 手机此刻也不该指望能连到 IPv6 的局域网地址
            if (ip.isNotEmpty() && ip.count { it == '.' } == 3) {
                out.add("http://$ip:$port")
            }
        }
        return out.toList()
    }

    /**
     * **真实探测** —— 广播一轮，收回应的候选地址。
     *
     * @param port 探测端口
     * @param timeoutMs 收多久（广播是即发即收，不需要长等）
     * @return 候选 baseUrl 列表（可能为空 —— 没找到不是错误，由调用方决定怎么办）
     */
    suspend fun discover(
        port: Int = DEFAULT_PORT,
        timeoutMs: Int = 1_500,
    ): List<String> = withContext(Dispatchers.IO) {
        val found = LinkedHashSet<String>()
        DatagramSocket().use { socket ->
            try {
                socket.broadcast = true
                socket.soTimeout = timeoutMs
            } catch (e: Exception) {
                return@withContext emptyList()
            }

            val probe = PROBE.toByteArray()
            for ((address, targetPort) in broadcastTargets(port)) {
                try {
                    socket.send(DatagramPacket(probe, probe.size, address, targetPort))
                } catch (e: Exception) {
                    // 单个目标发不出去不影响其它目标
                }
            }

            val buffer = ByteArray(4096)
            val deadline = System.currentTimeMillis() + timeoutMs
            while (System.currentTimeMillis() < deadline) {
                val packet = DatagramPacket(buffer, buffer.size)
                try {
                    socket.receive(packet)
                } catch (e: SocketTimeoutException) {
                    break
                } catch (e: Exception) {
                    break
                }
                val text = String(packet.data, 0, packet.length, Charsets.UTF_8)
                found += parseResponse(text, port)
            }
        }
        found.toList()
    }

    /**
     * 广播目标 —— **两个都发**。
     *
     * - `255.255.255.255`（全局广播）：部分环境会拦
     * - `x.y.z.255`（本机子网定向广播）：从手机自己的 IPv4 推导，覆盖面更准
     *
     * ⚠️ **定向广播在部分网络下不可用**（企业 WiFi / AP 隔离）→ 所以两个都试。
     */
    private fun broadcastTargets(port: Int): List<Pair<InetAddress, Int>> {
        val targets = LinkedHashSet<Pair<InetAddress, Int>>()
        try {
            targets.add(InetAddress.getByName("255.255.255.255") to port)
        } catch (e: Exception) {
            // 忽略 —— 定向广播仍可用
        }
        for (ip in localIPv4Addresses()) {
            val parts = ip.split(".")
            if (parts.size != 4) continue
            val directed = "${parts[0]}.${parts[1]}.${parts[2]}.255"
            try {
                targets.add(InetAddress.getByName(directed) to port)
            } catch (e: Exception) {
                // 忽略
            }
        }
        return targets.toList()
    }

    /** 手机自己的 IPv4（排除回环与 link-local）。 */
    private fun localIPv4Addresses(): List<String> = try {
        NetworkInterface.getNetworkInterfaces()
            ?.toList()
            ?.flatMap { it.inetAddresses.toList() }
            ?.filterIsInstance<Inet4Address>()
            ?.mapNotNull { it.hostAddress }
            ?.filter { !it.startsWith("127.") && !it.startsWith("169.254.") }
            ?.distinct()
            .orEmpty()
    } catch (e: Exception) {
        emptyList()
    }
}
