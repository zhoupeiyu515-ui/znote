package app.znote.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **局域网自动发现**的纯逻辑测试（SPEC-update §4.5）。
 *
 * 只测报文解析 —— 真机上的广播收发靠 `LanDiscovery.discover()`，
 * 那部分要靠真机验证（模拟器的网络栈与真机差异大）。
 */
class LanDiscoveryTest {

    @Test
    fun 解析出候选地址() {
        val json = """{"app":"znote","port":8000,"ips":["192.168.1.10","10.8.0.2"]}"""
        assertEquals(
            listOf("http://192.168.1.10:8000", "http://10.8.0.2:8000"),
            LanDiscovery.parseResponse(json, 8000),
        )
    }

    @Test
    fun 不是本应用的回应被忽略() {
        // ⚠️ 局域网里可能有别的 UDP 服务在回应 —— 靠 app 标识区分
        val json = """{"app":"other","port":8000,"ips":["192.168.1.10"]}"""
        assertTrue(LanDiscovery.parseResponse(json, 8000).isEmpty())
    }

    @Test
    fun 非JSON被忽略() {
        assertTrue(LanDiscovery.parseResponse("not json", 8000).isEmpty())
        assertTrue(LanDiscovery.parseResponse("", 8000).isEmpty())
    }

    @Test
    fun 没有ips字段时为空() {
        val json = """{"app":"znote","port":8000}"""
        assertTrue(LanDiscovery.parseResponse(json, 8000).isEmpty())
    }

    @Test
    fun 缺少端口时用默认端口() {
        val json = """{"app":"znote","ips":["192.168.1.10"]}"""
        assertEquals(
            listOf("http://192.168.1.10:8000"),
            LanDiscovery.parseResponse(json, 8000),
        )
    }

    @Test
    fun 端口非法时回落到默认端口() {
        val json = """{"app":"znote","port":0,"ips":["192.168.1.10"]}"""
        assertEquals(
            listOf("http://192.168.1.10:8000"),
            LanDiscovery.parseResponse(json, 8000),
        )
    }

    @Test
    fun 重复地址被去重() {
        val json = """{"app":"znote","port":8000,"ips":["192.168.1.10","192.168.1.10"]}"""
        assertEquals(
            listOf("http://192.168.1.10:8000"),
            LanDiscovery.parseResponse(json, 8000),
        )
    }

    @Test
    fun 非IPv4地址被忽略() {
        // 手机此刻不该指望能连到局域网里的 IPv6 地址
        val json = """{"app":"znote","port":8000,"ips":["fe80::1","192.168.1.10","不是IP"]}"""
        assertEquals(
            listOf("http://192.168.1.10:8000"),
            LanDiscovery.parseResponse(json, 8000),
        )
    }
}
