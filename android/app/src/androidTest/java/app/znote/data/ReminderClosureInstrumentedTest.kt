package app.znote.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.znote.model.Dates
import app.znote.model.Value
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.util.UUID

/**
 * S15 提醒闭环（2026-12-22 · B1）的 instrumented 测试：
 *
 * ① `ReminderReceiver` 必须在 manifest 里监听「开机 / 改时间 / 改时区 / App 更新」——
 *    原来只监听 BOOT_COMPLETED，改时区后提醒时刻会漂在旧的本地时刻；
 * ② `countDueOnOrBefore` 必须数**全部**到期未完成条目 —— 原来 `listDueOpen()` 默认 limit=100
 *    → 超过 100 条的通知只写「有 100 项」。
 */
@RunWith(AndroidJUnit4::class)
class ReminderClosureInstrumentedTest {

    private lateinit var context: Context
    private lateinit var dbName: String
    private lateinit var db: ZNoteDb
    private lateinit var store: NoteStore

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        dbName = "znote-reminder-${UUID.randomUUID()}.db"
        db = ZNoteDb(context, dbName)
        store = NoteStore(db)
        store.ensureDefaultType()
        store.loadTypes()
    }

    @After
    fun tearDown() {
        db.close()
        context.deleteDatabase(dbName)
    }

    private fun matches(action: String): Boolean {
        val receivers = context.packageManager.queryBroadcastReceivers(Intent(action), 0)
        return receivers.any { it.activityInfo.name == ReminderReceiver::class.java.name }
    }

    @Test
    fun ReminderReceiver_监听开机_改时间_改时区_App更新() {
        assertTrue("BOOT_COMPLETED", matches(Intent.ACTION_BOOT_COMPLETED))
        assertTrue("TIME_SET", matches(Intent.ACTION_TIME_CHANGED))
        assertTrue("TIMEZONE_CHANGED", matches(Intent.ACTION_TIMEZONE_CHANGED))
        assertTrue("MY_PACKAGE_REPLACED", matches(Intent.ACTION_MY_PACKAGE_REPLACED))
    }

    @Test
    fun countDueOnOrBefore_超过100条也数全_且排除未来和终态() {
        val today = LocalDate.now()
        val dueToday = Dates.toIsoUtc(today)
        val dueTomorrow = Dates.toIsoUtc(today.plusDays(1))

        fun captureWithDue(text: String, dueIso: String): String {
            val id = (store.capture(text, source = "reminder-test") as CaptureResult.Saved).blockId
            store.putValue(id, "due", Value.Date(dueIso))
            return id
        }

        repeat(105) { i -> captureWithDue("到期条目 $i", dueToday) }
        captureWithDue("明天的条目", dueTomorrow)
        val done = captureWithDue("今天到期但已完成", dueToday)
        store.putValue(done, "status", Value.Enum("done")) // 终态 → 不算「到期未完成」

        assertEquals(105, store.countDueOnOrBefore(today))
        assertEquals(106, store.countDueOnOrBefore(today.plusDays(1)))
    }

    @Test
    fun ReminderPrefs_hour_默认9_持久化_非法回落9() {
        val prefs = context.getSharedPreferences("reminder", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        try {
            assertEquals(9, ReminderPrefs.hour(context))
            ReminderPrefs.setHour(context, 20)
            assertEquals(20, ReminderPrefs.hour(context))
            // 写入非法值 → setHour 自己回落 9
            ReminderPrefs.setHour(context, 99)
            assertEquals(9, ReminderPrefs.hour(context))
            // 存量脏数据（手改 prefs）→ 读时同样回落 9
            prefs.edit().putInt("hour", -3).commit()
            assertEquals(9, ReminderPrefs.hour(context))
        } finally {
            prefs.edit().clear().commit()
        }
    }

    @Test
    fun isChannelBlocked_渠道被关为true_不存在为false() {
        // 2026-12-22 · B1 补测：系统设置里把「到期提醒」类别关掉 → importance == NONE。
        val nm = context.getSystemService(NotificationManager::class.java)!!
        runCatching { nm.deleteNotificationChannel(ReminderScheduler.CHANNEL_ID) }
        assertFalse("渠道不存在 → 不算被关", ReminderScheduler.isChannelBlocked(context))

        nm.createNotificationChannel(
            NotificationChannel(
                ReminderScheduler.CHANNEL_ID,
                "到期提醒",
                NotificationManager.IMPORTANCE_NONE,
            ),
        )
        assertTrue("importance == NONE → 判定为被关", ReminderScheduler.isChannelBlocked(context))

        runCatching { nm.deleteNotificationChannel(ReminderScheduler.CHANNEL_ID) }
    }
}
