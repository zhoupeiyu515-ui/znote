package app.znote.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * 更新通道的纯逻辑测试 —— 清单校验 + 降级防护 + 网络策略。
 *
 * 全部是纯函数，不碰网络、不碰 Android API → JVM 单测即可。
 */
class UpdateManifestTest {

    private val validSha = "a".repeat(64)
    private val validCert = "b".repeat(64)

    private fun manifestJson(
        versionCode: String = "3",
        url: String = "http://192.168.1.10:8000/znote-release.apk",
        sha256: String = validSha,
        certSha256: String = validCert,
        size: String = "62914560",
    ): String = """
        {
          "versionCode": $versionCode,
          "versionName": "0.3.0",
          "url": "$url",
          "size": $size,
          "sha256": "$sha256",
          "certSha256": "$certSha256",
          "notes": "阶段 B"
        }
    """.trimIndent()

    // ---------------------------------------------------------- 清单解析

    @Test
    fun 合法清单被正确解析() {
        val m = UpdateManifestParser.parse(manifestJson())
        assertEquals(3, m.versionCode)
        assertEquals("0.3.0", m.versionName)
        assertEquals(62914560L, m.size)
        assertEquals(validSha, m.sha256)
        assertEquals(validCert, m.certSha256)
        assertEquals("阶段 B", m.notes)
    }

    @Test
    fun 非JSON被判为无法识别() {
        expectInvalid("这不是 JSON")
    }

    @Test
    fun versionCode为零或负数被拒绝() {
        expectInvalid(manifestJson(versionCode = "0"))
        expectInvalid(manifestJson(versionCode = "-1"))
    }

    @Test
    fun versionCode为字符串被拒绝() {
        expectInvalid(manifestJson(versionCode = "\"3\""))
    }

    @Test
    fun file协议被拒绝() {
        expectInvalid(manifestJson(url = "file:///sdcard/app.apk"))
    }

    @Test
    fun http指向公共地址被拒绝() {
        // 明文只允许私有网段 / localhost —— 公共地址必须用 https
        // ⚠️ **形态校验与网络策略是两层**（SPEC §3.1.1）：
        //    parser 只看「形态」（相对路径 or http/https），
        //    网络策略要等 resolveDownloadUrl —— 那时才拿到 baseUrl。
        val m = UpdateManifestParser.parse(manifestJson(url = "http://example.com/app.apk"))
        expectInvalidUrl("http://192.168.1.10:8000", m.url)
    }

    @Test
    fun sha256不是64位hex被拒绝() {
        expectInvalid(manifestJson(sha256 = "abc"))
        expectInvalid(manifestJson(sha256 = "z".repeat(64)))
    }

    @Test
    fun certSha256不是64位hex被拒绝() {
        expectInvalid(manifestJson(certSha256 = "1234"))
    }

    @Test
    fun size非正数被拒绝() {
        expectInvalid(manifestJson(size = "0"))
    }

    // ---------------------------------------------------------- 降级防护

    @Test
    fun 远端版本更高则可更新() {
        val m = UpdateManifestParser.parse(manifestJson(versionCode = "5"))
        val decision = decideUpdate(highest = 2, manifest = m)
        assertTrue(decision is UpdateDecision.Available)
    }

    @Test
    fun 远端版本等于本地记录则已是最新() {
        val m = UpdateManifestParser.parse(manifestJson(versionCode = "2"))
        val decision = decideUpdate(highest = 2, manifest = m)
        assertTrue(decision is UpdateDecision.AlreadyLatest)
    }

    @Test
    fun 远端版本低于本地记录则拒绝降级() {
        val m = UpdateManifestParser.parse(manifestJson(versionCode = "1"))
        val decision = decideUpdate(highest = 2, manifest = m)
        assertTrue(decision is UpdateDecision.DowngradeBlocked)
        val blocked = decision as UpdateDecision.DowngradeBlocked
        assertEquals(1, blocked.remote)
        assertEquals(2, blocked.highest)
    }

    @Test
    fun 全新安装不会误报有更新() {
        // 场景 16：本地没有历史记录 → highest = 当前已装版本 = 2
        val m = UpdateManifestParser.parse(manifestJson(versionCode = "2"))
        val decision = decideUpdate(highest = 2, manifest = m)
        assertTrue(decision is UpdateDecision.AlreadyLatest)
    }

    // ---------------------------------------------------------- 网络策略

    @Test
    fun 私有网段被识别() {
        for (host in listOf("10.0.0.1", "172.16.5.4", "172.31.255.255", "192.168.1.10", "127.0.0.1", "localhost")) {
            assertTrue("应识别为私有：$host", UpdateNetworkPolicy.isPrivateHost(host))
        }
    }

    @Test
    fun 公共地址不被识别为私有() {
        for (host in listOf("8.8.8.8", "172.32.0.1", "192.169.1.1", "11.0.0.1", "example.com")) {
            assertTrue("不应识别为私有：$host", !UpdateNetworkPolicy.isPrivateHost(host))
        }
    }

    @Test
    fun 明文只对私有网段放行() {
        assertTrue(UpdateNetworkPolicy.allowsCleartext("http://192.168.1.10:8000"))
        assertTrue(UpdateNetworkPolicy.allowsCleartext("http://localhost:8000"))
        assertTrue(!UpdateNetworkPolicy.allowsCleartext("http://example.com"))
    }

    @Test
    fun https一律接受() {
        assertTrue(UpdateNetworkPolicy.isAcceptableUrl("https://example.com/app.apk"))
    }

    // ---------------------------------------------------------- 相对 URL 解析
    // SPEC §3.1.1 —— 清单里的 url 可以是相对路径，由**实际连上的源**绝对化。

    @Test
    fun 相对路径按baseUrl解析() {
        assertEquals(
            "http://192.168.1.10:8000/app-release.apk",
            UpdateManifestParser.resolveDownloadUrl("http://192.168.1.10:8000", "app-release.apk"),
        )
    }

    @Test
    fun 绝对路径形式的相对url按baseUrl解析() {
        assertEquals(
            "http://192.168.1.10:8000/apk/app.apk",
            UpdateManifestParser.resolveDownloadUrl("http://192.168.1.10:8000", "/apk/app.apk"),
        )
    }

    @Test
    fun baseUrl末尾斜杠不会产生双斜杠() {
        assertEquals(
            "http://192.168.1.10:8000/app.apk",
            UpdateManifestParser.resolveDownloadUrl("http://192.168.1.10:8000/", "app.apk"),
        )
    }

    @Test
    fun 绝对url原样保留() {
        assertEquals(
            "https://cdn.example.com/app.apk",
            UpdateManifestParser.resolveDownloadUrl("http://192.168.1.10:8000", "https://cdn.example.com/app.apk"),
        )
    }

    @Test
    fun file协议即使写成相对形态也被拒绝() {
        // `file:/etc/passwd` 没有 `://` —— 仍必须按"带 scheme"识别并拒绝
        assertTrue(!UpdateManifestParser.isAcceptableManifestUrl("file:/etc/passwd"))
        assertTrue(!UpdateManifestParser.isAcceptableManifestUrl("content://media/x"))
        assertTrue(UpdateManifestParser.isAcceptableManifestUrl("app.apk"))
        assertTrue(UpdateManifestParser.isAcceptableManifestUrl("/apk/app.apk"))
    }

    @Test
    fun 相对url解析后仍要过网络策略() {
        // base 是公共地址 → 解析出来的 http 地址违反策略 → 拒绝
        expectInvalidUrl("http://example.com", "app.apk")
    }

    // ---------------------------------------------------------- 辅助

    private fun expectInvalid(json: String) {
        try {
            UpdateManifestParser.parse(json)
            fail("应当被判为无法识别，但解析成功了")
        } catch (e: UpdateError.InvalidManifest) {
            // 预期
        }
    }

    private fun expectInvalidUrl(baseUrl: String, url: String) {
        try {
            UpdateManifestParser.resolveDownloadUrl(baseUrl, url)
            fail("应当被判为无法识别，但解析成功了：$baseUrl + $url")
        } catch (e: UpdateError.InvalidManifest) {
            // 预期
        }
    }
}
