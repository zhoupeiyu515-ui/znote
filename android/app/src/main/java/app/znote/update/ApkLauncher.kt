package app.znote.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import java.io.File

/**
 * 把下载好的 APK 交给**系统安装器**（SPEC-update §6.3）。
 *
 * ## 为什么是 `FileProvider` + `ACTION_VIEW`，不是 `PackageInstaller.Session`
 *
 * 2026-11-12 在 vivo V2080A / Android 11 上实测：`PackageInstaller.Session`
 * 那条路的**用户确认页在国产 ROM 上根本拉不起来**（三条路径全试过，
 * 完整证据见 SPEC-update §6.2）。`ACTION_VIEW` 是**系统安装器的标准入口**，
 * 不依赖任何 @hide API，**所有 ROM 同一条路**。
 *
 * ## 信任模型不变
 *
 * 换的是**安装路径**，不是**信任模型** —— 交给系统安装器之前，
 * 仍然必须通过 **sha256 + 签名证书指纹**双校验（[ApkVerifier]）。
 * 少了那一步，任何人都能塞一个假 APK 进来。
 */
object ApkLauncher {

    /**
     * 本 App 是否已获得「安装未知来源应用」的授权。
     *
     * Android 8.0（API 26）起，`ACTION_VIEW` 装 APK 需要用户先在系统设置里
     * 给本 App 授权。**授权一次即永久有效**（系统按应用记）。
     */
    fun canRequestInstall(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }

    /**
     * 打开系统安装器安装 [apk]。
     *
     * ⚠️ **[context] 必须是 Activity 的 context** —— 实证（2026-11-12 vivo）：
     * 从 Application context 启动时系统安装器**不显示**；从 Activity context 启动正常。
     * 也**不要**加 `FLAG_ACTIVITY_NEW_TASK` —— 那会让 Activity 进到别的 task 里。
     *
     * @return **null = 成功**；否则是**具体**的失败原因（要展示给用户，不能只写日志）
     */
    fun launch(context: Context, apk: File): String? {
        if (!apk.exists()) {
            val reason = "安装包不存在（${apk.name}）"
            Log.e(TAG, reason)
            return reason
        }
        val uri = try {
            // ⚠️ **必须用 canonicalPath** —— Android 上 `/data/data/<pkg>` 与
            //    `/data/user/0/<pkg>` 是同一个目录（符号链接），而 FileProvider 的
            //    root 与传入 File 的路径**可能各用一种写法** →
            //    `SimplePathStrategy` 用字符串前缀比较 → 对不上就抛
            //    「Failed to find configured root that contains …」。
            //    → 解析符号链接，两边就一致了。
            val canonical = runCatching { File(apk.canonicalPath) }.getOrDefault(apk)
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", canonical)
        } catch (e: IllegalArgumentException) {
            // 授权串写错，或文件不在 `file_paths.xml` 暴露的范围内
            val reason = "FileProvider 取 URI 失败：${e.message}"
            Log.e(TAG, reason, e)
            return reason
        }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return try {
            context.startActivity(intent)
            Log.e(TAG, "已打开系统安装器：$uri")
            null
        } catch (e: Exception) {
            val reason = "${e.javaClass.simpleName}: ${e.message}"
            Log.e(TAG, "启动系统安装器失败：$reason", e)
            reason
        }
    }

    /**
     * 跳到系统设置里给本 App 授权「安装未知来源应用」。
     *
     * ⚠️ 部分 ROM 不接受带 `package:` 的 URI → 失败时退到**总列表页**再试一次。
     *
     * @return **null = 成功**；否则是具体失败原因
     */
    fun openInstallPermissionSettings(context: Context): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return "系统版本过低，不需要「安装未知来源」授权"
        }
        val targeted = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
            data = Uri.fromParts("package", context.packageName, null)
        }
        return try {
            context.startActivity(targeted)
            null
        } catch (e: Exception) {
            try {
                context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES))
                null
            } catch (e2: Exception) {
                val reason = "${e2.javaClass.simpleName}: ${e2.message}"
                Log.e(TAG, "打开安装权限设置页失败：$reason", e2)
                reason
            }
        }
    }

    /** 日志 tag —— 固定字符串（R8 混淆后类名会变）。 */
    private const val TAG = "ZNote.Update"
}
