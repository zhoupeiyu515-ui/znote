package app.znote.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * 安装结果回执 —— **静态注册**（manifest 里 `exported="false"`）。
 *
 * ## 只处理一件事：包真的装上了
 *
 * `ACTION_PACKAGE_ADDED` → 记录「已装过的最高 versionCode」
 * （**降级防护的记录点**，见 SPEC-update §2.4）。
 *
 * 这条广播也覆盖「用户从别处手动装 APK」的情况 → 记录必须准确。
 *
 * ⚠️ **2026-11-12 之前这里还处理 `PackageInstaller` 的安装状态回执**
 * （`EXTRA_STATUS == STATUS_PENDING_USER_ACTION` → 取 `Intent.EXTRA_INTENT`
 * → 自己 `startActivity` 拉起系统确认页）。
 * **那一整套已废弃**（SPEC-update §6.2）：在 vivo 上系统确认页**根本拉不起来**
 * （三条路径全试过），而且每次尝试都会在系统里堆一个 install session
 * （实测堆到 823 个，App 从不回收）。
 * → 改走 `FileProvider` + `ACTION_VIEW`（[ApkLauncher]），
 * 那条路由**系统安装器**接管，**不需要回执广播**。
 *
 * ⚠️ **静态注册是必须的**：系统发的广播若只在运行期动态注册就收不到 → 回调丢失。
 */
class UpdateInstallReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_PACKAGE_ADDED) return
        if (intent.data?.schemeSpecificPart != context.packageName) return

        val code = runCatching {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0).versionCode
        }.getOrDefault(0)
        if (code <= 0) {
            Log.e(TAG, "装上了但读不到 versionCode —— 不记录")
            return
        }
        UpdateStore(context).recordVersionCode(code)
        // 写「安装成功」→ 用户下次进更新页时看到「已更新到新版本，重启应用」（SPEC §8.3）
        UpdateStore(context).setLastInstallOutcome(InstallOutcome.SUCCESS, null)
        // 临时 APK 用完即删（SPEC §5.1 第 5 条：APK 只存在于临时目录）
        runCatching {
            ApkDownloader.targetFile(context).delete()
        }
        Log.e(TAG, "安装完成，已记录最高 versionCode = $code")
    }

    companion object {
        /** 日志 tag —— **固定字符串**（不用类名）：R8 混淆后类名会变成 `a.b.c`。 */
        private const val TAG = "ZNote.Update"
    }
}
