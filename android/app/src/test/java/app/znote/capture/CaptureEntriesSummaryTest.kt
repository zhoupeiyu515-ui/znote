package app.znote.capture

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 「已启用 N / M」摘要的同源判定（V2.123 · 纯函数）。
 *
 * ## 为什么必须测
 *
 * 「我的 → 捕获入口」原来把分母**写死成 6**，而 `CaptureEntries.detect()` 在
 * 2026-12-22 加进「剪贴板建议」后已经是**7 条** → 同一件事两个分母
 * （「我的」说「已启用 N / 6」，点进 S14 说「已启用 N / 7」）。
 * 摘要抽成 [CaptureEntries.summary]，分母来自**检测结果本身** ——
 * 以后再加一个入口，两处一起变，不会再漂移。
 */
class CaptureEntriesSummaryTest {

    private fun entry(state: CaptureEntries.State) = CaptureEntries.Entry(
        id = "x",
        title = "入口",
        detail = "",
        state = state,
        fix = CaptureEntries.Fix.NONE,
    )

    @Test
    fun `分母来自检测结果的条数而不是写死的数字`() {
        val entries = listOf(
            entry(CaptureEntries.State.READY),
            entry(CaptureEntries.State.NEED_ACTION),
            entry(CaptureEntries.State.READY),
        )
        assertEquals("已启用 2 / 3", CaptureEntries.summary(entries))
    }

    @Test
    fun `七个入口的分母就是七`() {
        // 出厂 7 条（6 个系统入口 + 应用内「剪贴板建议」+ 中央记录键里的应用内项）——
        // 这里只钉住「分母 = 传入清单的长度」这条规则，不钉死出厂条数
        val entries = List(7) { entry(CaptureEntries.State.NEED_ACTION) }
        assertEquals("已启用 0 / 7", CaptureEntries.summary(entries))
    }

    @Test
    fun `未知状态不计入已启用也不虚报`() {
        val entries = listOf(
            entry(CaptureEntries.State.READY),
            entry(CaptureEntries.State.UNKNOWN),
        )
        assertEquals("已启用 1 / 2", CaptureEntries.summary(entries))
    }

    @Test
    fun `空清单不会除零或写出奇怪文案`() {
        assertEquals("已启用 0 / 0", CaptureEntries.summary(emptyList()))
    }
}
