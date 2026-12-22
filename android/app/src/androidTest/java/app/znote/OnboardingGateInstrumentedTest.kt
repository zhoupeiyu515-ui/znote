package app.znote

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.znote.data.CaptureResult
import app.znote.data.NoteStore
import app.znote.data.OnboardingStore
import app.znote.data.SeedStore
import app.znote.data.ZNoteDb
import app.znote.data.capture
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

/**
 * 首次向导起点判定（[isOnboardingPending]）—— 2026-12-22 · 审计 A3。
 *
 * 钉住：**`hasSeed()` 不参与判定**。seed 在向导第 ② 步落盘 —— 用户那一刻划掉 App
 * （没抄码、没置 completed）之后，下次启动必须仍然进向导（而不是直接进主页）。
 * 之前的三重判定 `!completed && !hasSeed && count()==0` 会把这种情况吞掉。
 */
@RunWith(AndroidJUnit4::class)
class OnboardingGateInstrumentedTest {

    private lateinit var context: Context
    private lateinit var dbName: String
    private lateinit var db: ZNoteDb
    private lateinit var store: NoteStore

    private val onboardingPrefs
        get() = context.getSharedPreferences(OnboardingStore.PREFS_NAME, Context.MODE_PRIVATE)
    private val seedPrefs
        get() = context.getSharedPreferences(SeedStore.PREFS_NAME, Context.MODE_PRIVATE)

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        dbName = "znote-gate-${UUID.randomUUID()}.db"
        db = ZNoteDb(context, dbName)
        store = NoteStore(db)
        OnboardingStore(context).completed = false
        seedPrefs.edit().clear().commit()
    }

    @After
    fun tearDown() {
        db.close()
        context.deleteDatabase(dbName)
        onboardingPrefs.edit().clear().commit()
        seedPrefs.edit().clear().commit()
    }

    @Test
    fun 全新安装_空库_没有完成标记_应进向导() {
        assertTrue(isOnboardingPending(context, store))
    }

    @Test
    fun seed已落盘但没走完向导_仍应进向导() {
        // 模拟：走到第 ② 步（SeedStore.save 已执行）→ 划掉 App → 下次启动
        seedPrefs.edit().putString(SeedStore.KEY_SEED, "fake-keystore-blob").commit()
        assertTrue("前提：hasSeed 为真", SeedStore(context).hasSeed())
        assertTrue(
            "只有 seed、没有 completed 时必须仍进向导（否则恢复码再也看不到）",
            isOnboardingPending(context, store),
        )
    }

    @Test
    fun 完成向导后_不再进向导() {
        OnboardingStore(context).completed = true
        assertFalse(isOnboardingPending(context, store))
    }

    @Test
    fun 库里有数据_不进向导() {
        val r = store.capture("已有数据", source = "gate-test")
        assertTrue(r is CaptureResult.Saved)
        assertFalse(isOnboardingPending(context, store))
    }
}
