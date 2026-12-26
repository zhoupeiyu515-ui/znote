package app.znote.ui

import app.znote.model.RecoveryCode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 首次引导主按钮的门槛（V2.123 · 纯函数 [primaryEnabled]）。
 *
 * ## 为什么必须测
 *
 * 抽查态此前**恒可点**（`quizIndices != null` 就算过）→ 三个输入框还空着时点一下
 * 「下一步」立刻被判「有 3 个词不对」（2026-12-24 走查 P1）。
 * 现在抽查态多加一道门槛：**三个词都填了**才可点（`RecoveryCode.allAnswered`）。
 * 抄录态的原有门槛（必须勾「我已抄录并妥善保存」）一个字都没动。
 */
class OnboardingQuizGateTest {

    private val ready = RecoveryState.Ready(words = List(RecoveryCode.WORD_COUNT) { "word" })
    private val quiz = listOf(1, 4, 8)

    @Test
    fun `抄录态没勾选不可点`() {
        assertFalse(primaryEnabled(STEP_RECOVERY, ready, copied = false, quizIndices = null))
        assertTrue(primaryEnabled(STEP_RECOVERY, ready, copied = true, quizIndices = null))
    }

    @Test
    fun `抽查态三个词没填齐不可点`() {
        assertFalse(primaryEnabled(STEP_RECOVERY, ready, copied = true, quizIndices = quiz))
        assertFalse(
            primaryEnabled(
                STEP_RECOVERY, ready, copied = true, quizIndices = quiz,
                answers = listOf("", "", ""),
            ),
        )
        assertFalse(
            primaryEnabled(
                STEP_RECOVERY, ready, copied = true, quizIndices = quiz,
                answers = listOf("word", "", "word"),
            ),
        )
    }

    @Test
    fun `抽查态填齐三个词就可点`() {
        assertTrue(
            primaryEnabled(
                STEP_RECOVERY, ready, copied = true, quizIndices = quiz,
                answers = listOf("word", "word", "word"),
            ),
        )
        // 填的内容对不对**不归门槛管**（填错要能点下去才看得到「不对」）
        assertTrue(
            primaryEnabled(
                STEP_RECOVERY, ready, copied = true, quizIndices = quiz,
                answers = listOf("xxx", "yyy", "zzz"),
            ),
        )
    }

    @Test
    fun `恢复码还没生成时不可点`() {
        assertFalse(
            primaryEnabled(
                STEP_RECOVERY, RecoveryState.Loading, copied = true, quizIndices = quiz,
                answers = listOf("word", "word", "word"),
            ),
        )
        assertFalse(primaryEnabled(STEP_RECOVERY, RecoveryState.Failed, copied = true, null))
    }

    @Test
    fun `其它步骤的主按钮不受抽查门槛影响`() {
        assertTrue(primaryEnabled(STEP_WELCOME, RecoveryState.Loading, copied = false, null))
        assertTrue(primaryEnabled(STEP_DEFAULT_TYPE, RecoveryState.Loading, copied = false, null))
        assertTrue(primaryEnabled(STEP_RELAY, RecoveryState.Loading, copied = false, null))
        assertTrue(primaryEnabled(STEP_PLAIN_OUT, RecoveryState.Loading, copied = false, null))
    }

    // ---- V2.124 · ⑤ 「重看词表」不再重新折腾用户 ----

    @Test
    fun `重看词表保留我已抄录的勾选`() {
        // 用户只是「再看一眼词」，不该被要求重新勾一遍
        val next = afterRevealWords(copied = true, quizIndices = quiz)
        assertTrue(next.copied)
        // 回抄录态（抽查态关掉），答案与错槽清空
        assertEquals(null, next.quizIndices)
        assertTrue(next.answers.isEmpty())
        assertTrue(next.wrongSlots.isEmpty())
    }

    @Test
    fun `重看词表记住同一批抽查词位`() {
        val next = afterRevealWords(copied = true, quizIndices = quiz)
        assertEquals(quiz, next.lastQuizIndices)
        // 再进抽查 → **沿用同一批**（不重新随机）
        assertEquals(quiz, quizIndicesFor(next.lastQuizIndices, RecoveryCode.WORD_COUNT))
    }

    @Test
    fun `第一次进抽查才新抽词位`() {
        // 没有「上一批」（`last == null`）才真抽 —— 3 个互不相同的词位，落在词表范围内
        val picked = quizIndicesFor(null, RecoveryCode.WORD_COUNT)
        assertEquals(RecoveryCode.QUIZ_COUNT, picked.size)
        assertEquals(picked.size, picked.distinct().size)
        assertTrue(picked.all { it in 0 until RecoveryCode.WORD_COUNT })
        assertTrue(picked.all { it < RecoveryCode.WORD_COUNT })
    }

    @Test
    fun `重看词表后抽查态的门槛不变`() {
        // 安全门槛没有被这次改动削弱：没勾选仍不可点（抄录态）、空答案仍不可点（抽查态）
        val next = afterRevealWords(copied = true, quizIndices = quiz)
        assertTrue(primaryEnabled(STEP_RECOVERY, ready, next.copied, next.quizIndices))
        val again = quizIndicesFor(next.lastQuizIndices, RecoveryCode.WORD_COUNT)
        assertFalse(
            primaryEnabled(
                STEP_RECOVERY, ready, copied = next.copied, quizIndices = again,
                answers = listOf("", "", ""),
            ),
        )
    }
}
