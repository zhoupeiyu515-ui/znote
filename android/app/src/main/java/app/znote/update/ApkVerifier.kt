package app.znote.update

import android.content.Context
import android.content.pm.PackageManager
import java.io.File
import java.security.MessageDigest

/**
 * APK 校验 —— **两道**（SPEC §2.3 / §5）。
 *
 * | # | 校验 | 防的是 |
 * |---|---|---|
 * | ① | `sha256`（文件哈希） | 下载损坏 / 传输截断 |
 * | ② | `certSha256`（**签名证书**指纹） | **包被换掉** —— 有人用别的密钥签了一个 APK 塞给你 |
 *
 * ⚠️ **两道不是一回事** —— 文件哈希对得上只说明"文件没坏"，
 * **证书指纹对得上才说明"这包是我们签的"**。
 *
 * ⚠️ **指纹必须从已安装版本动态读，不硬编码**（D34）：
 * 硬编码会在换密钥时静默失效，而换密钥 = 已安装版本永远无法覆盖更新。
 */
object ApkVerifier {

    /** 文件 sha256（小写 hex，无分隔符）。 */
    fun sha256Of(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().toHex()
    }

    /**
     * **已安装版本**的签名证书指纹集合（小写 hex）。
     *
     * 动态读取 → 换密钥后自动跟随，不会静默失效。
     * 多个签名者（历史密钥轮换）时返回全部 —— Android 覆盖安装也是按"任一匹配"判的。
     */
    fun installedCertSha256(context: Context): Set<String> {
        val pm = context.packageManager
        val info = pm.getPackageInfo(
            context.packageName,
            PackageManager.GET_SIGNING_CERTIFICATES,
        )
        val signingInfo = info.signingInfo ?: return emptySet()
        val signers = signingInfo.apkContentsSigners ?: return emptySet()
        return signers.map { cert ->
            MessageDigest.getInstance("SHA-256").digest(cert.toByteArray()).toHex()
        }.toSet()
    }

    /**
     * 两道校验。**任一不符 → 删文件 + 抛对应错误**。
     *
     * @throws UpdateError.HashMismatch sha256 不符
     * @throws UpdateError.SignatureMismatch 证书指纹不符（**安全事件**）
     */
    fun verify(context: Context, file: File, manifest: UpdateManifest) {
        val actualHash = sha256Of(file)
        if (actualHash != manifest.sha256.lowercase()) {
            file.delete()
            throw UpdateError.HashMismatch()
        }

        val installed = installedCertSha256(context)
        if (installed.isEmpty() || manifest.certSha256.lowercase() !in installed) {
            file.delete()
            throw UpdateError.SignatureMismatch()
        }
    }

    private fun ByteArray.toHex(): String =
        joinToString(separator = "") { "%02x".format(it) }
}
