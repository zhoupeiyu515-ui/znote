package app.znote.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 更新安装回执的 intent-filter 与 [UpdateInstallReceiver] 行为
 * —— 2026-12-22 · 审计 A4。
 *
 * 钉住：`ACTION_PACKAGE_ADDED` 的 intent-filter **必须带 `<data android:scheme="package" />`**。
 * 系统发的广播 data 是 `package:<包名>`；filter 没写 scheme → `IntentFilter.matchData` 不匹配
 * → receiver 永远收不到（versionCode 不记录 → 降级防护失效、APK 不清理）。
 */
@RunWith(AndroidJUnit4::class)
class UpdateInstallReceiverInstrumentedTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("znote_update", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @After
    fun tearDown() {
        context.getSharedPreferences("znote_update", Context.MODE_PRIVATE).edit().clear().commit()
        runCatching { ApkDownloader.targetFile(context).delete() }
    }

    @Test
    fun intentFilter_匹配带package数据的PACKAGE_ADDED() {
        val intent = Intent(Intent.ACTION_PACKAGE_ADDED)
            .setData(Uri.parse("package:${context.packageName}"))
        val receivers = context.packageManager.queryBroadcastReceivers(intent, 0)
        val names = receivers.map { it.activityInfo.packageName + "/" + it.activityInfo.name }
        assertTrue(
            "应匹配到 UpdateInstallReceiver，实际：$names",
            receivers.any { it.activityInfo.name == UpdateInstallReceiver::class.java.name },
        )

        // 对照：没有 data 的 PACKAGE_ADDED 不该命中本 receiver（filter 限定了 scheme=package）
        val noData = context.packageManager.queryBroadcastReceivers(
            Intent(Intent.ACTION_PACKAGE_ADDED), 0,
        )
        assertFalse(
            noData.any { it.activityInfo.name == UpdateInstallReceiver::class.java.name },
        )
    }

    @Test
    fun onReceive_记录最高版本_写成功结果并清理临时APK() {
        val installed = @Suppress("DEPRECATION")
        context.packageManager.getPackageInfo(context.packageName, 0).versionCode

        val apk = ApkDownloader.targetFile(context)
        apk.parentFile?.mkdirs()
        apk.writeText("dummy-apk")
        assertTrue(apk.exists())

        val intent = Intent(Intent.ACTION_PACKAGE_ADDED)
            .setData(Uri.parse("package:${context.packageName}"))
        UpdateInstallReceiver().onReceive(context, intent)

        val store = UpdateStore(context)
        assertEquals(installed, store.highestVersionCode(installed))
        assertEquals(InstallOutcome.SUCCESS, store.consumeLastInstallOutcome().first)
        assertFalse("安装后应删除临时 APK", apk.exists())
    }

    @Test
    fun onReceive_别的包名的广播应忽略() {
        val intent = Intent(Intent.ACTION_PACKAGE_ADDED)
            .setData(Uri.parse("package:com.example.other"))
        UpdateInstallReceiver().onReceive(context, intent)
        // 什么都没写 → consume 得到 NONE
        assertEquals(InstallOutcome.NONE, UpdateStore(context).consumeLastInstallOutcome().first)
    }

    @Test
    fun noteInstalledVersion_首次安装只记录不写成功结果() {
        val store = UpdateStore(context)
        assertFalse(store.noteInstalledVersion(18))
        assertEquals(18, store.highestVersionCode(18))
        assertEquals(InstallOutcome.NONE, store.consumeLastInstallOutcome().first)
    }

    @Test
    fun noteInstalledVersion_从旧版本升上来_记录版本并写成功结果() {
        val store = UpdateStore(context)
        store.recordVersionCode(17)

        assertTrue(store.noteInstalledVersion(18))
        assertEquals(18, store.highestVersionCode(18))
        assertEquals(InstallOutcome.SUCCESS, store.consumeLastInstallOutcome().first)
    }

    @Test
    fun noteInstalledVersion_同版本或降级_不记录不写结果() {
        val store = UpdateStore(context)
        store.recordVersionCode(18)

        assertFalse(store.noteInstalledVersion(18))
        assertFalse(store.noteInstalledVersion(17))
        assertEquals(18, store.highestVersionCode(17))
        assertEquals(InstallOutcome.NONE, store.consumeLastInstallOutcome().first)
    }
}
