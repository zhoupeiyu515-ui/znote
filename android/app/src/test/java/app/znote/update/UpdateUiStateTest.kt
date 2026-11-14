package app.znote.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **静默规则**的测试（SPEC-update §8.1.1 · 2026-11-11）。
 *
 * ## 规则是什么
 *
 * 进「关于与更新」页会**自动检查一次**（像通用软件那样）。
 * 规则：**只有开发者真的推送了新版本才在屏幕上提示**。
 *
 * | 状态 | 手动触发（点按钮） | 自动触发（进页面） |
 * |---|---|---|
 * | `Notice`「已是最新版本」 | Snackbar | **静默** |
 * | `Failed` | Snackbar | **静默** |
 * | `Available` | 弹对话框 | 弹对话框 |
 *
 * ## 为什么单测它
 *
 * 「静默」这条规则埋在 UI 的 `when` 分支里就没人能验证 ——
 * 而它恰恰是**产品形态的核心**（进页面不该被无关的失败打扰）。
 * 抽成纯函数 [shouldNotify] 后才能断言。
 */
class UpdateUiStateTest {

    @Test
    fun 手动检查_已是最新_要提示() {
        val state = UpdateUiState.Notice("已是最新版本", silent = false)
        assertTrue(state.shouldNotify)
    }

    @Test
    fun 自动检查_已是最新_静默() {
        val state = UpdateUiState.Notice("已是最新版本", silent = true)
        assertFalse(state.shouldNotify)
    }

    @Test
    fun 手动检查_失败_要提示() {
        val state = UpdateUiState.Failed(UpdateError.Unreachable(null), silent = false)
        assertTrue(state.shouldNotify)
    }

    @Test
    fun 自动检查_失败_静默() {
        val state = UpdateUiState.Failed(UpdateError.Unreachable(null), silent = true)
        assertFalse(state.shouldNotify)
    }

    @Test
    fun 有新版本时走对话框分支_不由_shouldNotify_表达() {
        // ⚠️ `Available` **两种触发下都要弹对话框** —— 那是本规则唯一要打扰用户的情况。
        //    `shouldNotify` 只管 Snackbar，所以这里断言它**不**由 shouldNotify 表达。
        val state = UpdateUiState.Available(
            UpdateManifest(
                versionCode = 8,
                versionName = "0.8.0",
                url = "https://relay.test/app-release.apk",
                size = 1024,
                sha256 = "a".repeat(64),
                certSha256 = "b".repeat(64),
                publishedAt = null,
                notes = null,
            ),
        )
        assertFalse(state.shouldNotify)
    }

    @Test
    fun 中间态都不提示() {
        assertFalse(UpdateUiState.Idle.shouldNotify)
        assertFalse(UpdateUiState.Checking().shouldNotify)
        assertFalse(UpdateUiState.Verifying(
            UpdateManifest(
                versionCode = 8,
                versionName = "0.8.0",
                url = "https://relay.test/app-release.apk",
                size = 1024,
                sha256 = "a".repeat(64),
                certSha256 = "b".repeat(64),
                publishedAt = null,
                notes = null,
            ),
        ).shouldNotify)
    }
}
