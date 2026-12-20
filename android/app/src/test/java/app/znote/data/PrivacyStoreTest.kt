package app.znote.data

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 明文出设备两档的**状态摘要**测试 —— S17「隐私与明文窗口」在 S13「我的」那一行的 meta。
 *
 * ## 为什么这条必须测
 *
 * 这两档的隐私成本**完全不同**（`SPEC-core-crypto.md` §0.2.5.1）：
 * A 档是**后台自动**（用户不开就绝不该发生），B 档是**每次逐次确认**。
 * 「我的」那一行是用户不进 S17 时**唯一**能看出「有没有东西被允许出设备」的地方 ——
 * 摘要若把两档混成一个开关的状态，用户就会以为「关了 B = 都关了」。
 *
 * ⚠️ 两档**必须各自出现在摘要里**（都关也要写出来）：只写「已关闭」看不出是哪档关的。
 * ⚠️ 真值来自 `PrivacyStore.summary` 的**纯函数**部分（不碰 Android API → 无 Context 也能测）。
 */
class PrivacyStoreTest {

    @Test
    fun `两档都关是默认形态`() {
        // 新装设备：一个字节都不外发（§0.2.5.4「两档都必须默认关闭」）
        assertEquals("A 档关 · B 档关", PrivacyStore.summary(aiA = false, aiB = false))
    }

    @Test
    fun `A 档开 B 档关`() {
        // 原型 S17 的示例形态
        assertEquals("A 档开 · B 档关", PrivacyStore.summary(aiA = true, aiB = false))
    }

    @Test
    fun `A 档关 B 档开`() {
        // B 档单独开启也必须如实显示（它每次都要逐次确认，不像 A 档是后台自动）
        assertEquals("A 档关 · B 档开", PrivacyStore.summary(aiA = false, aiB = true))
    }

    @Test
    fun `两档都开`() {
        assertEquals("A 档开 · B 档开", PrivacyStore.summary(aiA = true, aiB = true))
    }

    @Test
    fun `摘要永远同时写两档 —— 单开哪一档都看得出来`() {
        // 四种组合互不相同 → 摘要不会把两种状态压成同一个字符串
        val all = listOf(
            PrivacyStore.summary(false, false),
            PrivacyStore.summary(true, false),
            PrivacyStore.summary(false, true),
            PrivacyStore.summary(true, true),
        )
        assertEquals("四种组合必须给出四个不同的摘要", all.size, all.toSet().size)
    }
}
