package app.znote.update

import android.content.Context
import android.os.StatFs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * APK 下载 —— 纯 `HttpURLConnection`，**零新依赖**。
 *
 * 三条硬规则（SPEC §5.1 / §11）：
 *
 * 1. **下载前先查剩余空间** —— 不足则提前中止（不是下到一半才失败）
 * 2. **下载中断不留半截文件** —— 失败时删掉目标文件
 * 3. **APK 只存在于临时目录** —— 安装后清理（[cleanup]）
 */
object ApkDownloader {

    /** 剩余可用空间是否够装下这个包。 */
    fun hasEnoughSpace(context: Context, neededBytes: Long): Boolean {
        val stat = StatFs(context.cacheDir.absolutePath)
        return stat.availableBytes >= neededBytes
    }

    /**
     * **待装 APK 的固定位置** —— 唯一来源（下载 / 清理 / 安装都调它）。
     *
     * ⚠️ **必须放在专用子目录 `cache/update/` 下**（2026-11-13 真机踩坑）——
     * `FileProvider` 的 root 必须是**目录**，且 root 与 `File` 的绝对路径前缀必须完全一致。
     * 放在子目录里 → root（`<cache-path path="update/">`）与文件的 parent
     * 都从同一个 `getCacheDir()` 派生 → 不可能因 `/data/data` vs `/data/user/0`
     * 两种写法对不上（见 `res/xml/file_paths.xml` 的注释）。
     */
    fun targetFile(context: Context): File {
        val dir = File(context.cacheDir, "update")
        dir.mkdirs()
        return File(dir, "znote-update.apk")
    }

    /**
     * 下载 APK 到 [target]。
     *
     * @param onProgress 已下载字节 / 总字节
     * @throws UpdateError.NotEnoughSpace 空间不足（**下载前**就抛）
     * @throws UpdateError.DownloadFailed 网络错误（**不留半截文件**）
     */
    suspend fun download(
        context: Context,
        url: String,
        target: File,
        onProgress: suspend (downloaded: Long, total: Long) -> Unit,
    ) = withContext(Dispatchers.IO) {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            instanceFollowRedirects = true
        }
        try {
            val code = connection.responseCode
            if (code != HttpURLConnection.HTTP_OK) {
                throw UpdateError.DownloadFailed(null)
            }
            val total = connection.contentLengthLong
            if (total > 0 && !hasEnoughSpace(context, total)) {
                throw UpdateError.NotEnoughSpace(total / (1024 * 1024))
            }

            var downloaded = 0L
            connection.inputStream.use { input ->
                target.outputStream().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        out.write(buffer, 0, read)
                        downloaded += read
                        onProgress(downloaded, if (total > 0) total else downloaded)
                    }
                    out.flush()
                }
            }
        } catch (e: UpdateError) {
            target.delete()
            throw e
        } catch (e: CancellationException) {
            // ⚠️ **协程取消不能当普通失败处理**（`CLAUDE.md` §3.3）——
            //    `CancellationException` 是 `Exception` 的子类，混进下面的兜底分支
            //    会被转成 `DownloadFailed` → **协程在「已取消」状态下继续往下走**。
            //    → 原样抛出，半截文件照样删。
            target.delete()
            throw e
        } catch (e: Exception) {
            // 半截文件不留
            target.delete()
            throw UpdateError.DownloadFailed(e)
        } finally {
            connection.disconnect()
        }
    }

    /** 清理临时 APK（安装完成后调用）。 */
    fun cleanup(file: File) {
        runCatching { file.delete() }
    }

    private const val CONNECT_TIMEOUT_MS = 5_000
    private const val READ_TIMEOUT_MS = 30_000
}
