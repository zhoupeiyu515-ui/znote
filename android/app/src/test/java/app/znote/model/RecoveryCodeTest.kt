package app.znote.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * 恢复码纯逻辑的单元测试 —— **S22 首次设置向导**（`SPEC-screens.md` 恢复码展示规范 ④）。
 *
 * ## 为什么这三件事必须测
 *
 * - **切词**：12 是规格数量（`SPEC-core-crypto.md` §1.1）。切错了 UI 会少显示词
 *   → 用户抄下来的码**不完整** → 换机时解不开。
 * - **抽位**：必须 3 个**互不相同**的合法下标 —— 抽重了用户以为同一题问了两遍，
 *   抽越界直接崩在抄录页（`IndexOutOfBoundsException`）。
 * - **比对**：用户手抄后输入，大小写 / 首尾空格不该算错（那不是「没抄下来」）。
 */
class RecoveryCodeTest {

    private val sample =
        "olive brave copper drift ember fable glint harbor ivory juniper kestrel lantern"

    @Test
    fun `按空白切成十二个词`() {
        val words = RecoveryCode.words(sample)
        assertEquals(RecoveryCode.WORD_COUNT, words.size)
        assertEquals("olive", words.first())
        assertEquals("lantern", words.last())
    }

    @Test
    fun `换行与多空格同样能切`() {
        // 从密码管理器 / 打印稿粘回来可能是换行或连续空格
        val messy = "  olive brave  copper\ndrift ember fable glint harbor ivory juniper kestrel lantern  "
        assertEquals(RecoveryCode.words(sample), RecoveryCode.words(messy))
    }

    @Test
    fun `全角空格也算分隔符`() {
        // 中文输入法打出的是 U+3000 —— 不处理的话 12 个词会粘成一个
        val fullwidth = sample.replace(" ", "\u3000")
        assertEquals(RecoveryCode.WORD_COUNT, RecoveryCode.words(fullwidth).size)
    }

    @Test
    fun `空串切出空表`() {
        assertTrue(RecoveryCode.words("").isEmpty())
        assertTrue(RecoveryCode.words("   ").isEmpty())
    }

    @Test
    fun `抽查抽三个互不相同的合法下标`() {
        // 固定种子 → 可复现
        val picked = RecoveryCode.pickQuizIndices(RecoveryCode.WORD_COUNT, random = Random(42))
        assertEquals(RecoveryCode.QUIZ_COUNT, picked.size)
        assertEquals("下标不能重复", picked.size, picked.toSet().size)
        assertTrue("下标必须落在 0..11", picked.all { it in 0 until RecoveryCode.WORD_COUNT })
        assertEquals("抽查按词序问（升序）", picked.sorted(), picked)
    }

    @Test
    fun `多次抽取都不重复且不越界`() {
        // 随机性路径必须反复走 —— 单次抽中只能证明"这次没出事"
        repeat(200) { seed ->
            val picked = RecoveryCode.pickQuizIndices(RecoveryCode.WORD_COUNT, random = Random(seed))
            assertEquals(RecoveryCode.QUIZ_COUNT, picked.size)
            assertEquals(picked.size, picked.toSet().size)
            assertTrue(picked.all { it in 0 until RecoveryCode.WORD_COUNT })
        }
    }

    @Test
    fun `词数不足时抽不满就少抽`() {
        // 少抽不崩 —— 越界才是真事故
        assertEquals(listOf(0, 1), RecoveryCode.pickQuizIndices(2, random = Random(1)))
        assertTrue(RecoveryCode.pickQuizIndices(0, random = Random(1)).isEmpty())
        assertTrue(RecoveryCode.pickQuizIndices(-1, random = Random(1)).isEmpty())
        assertTrue(RecoveryCode.pickQuizIndices(12, count = 0, random = Random(1)).isEmpty())
    }

    @Test
    fun `同一随机种子抽到同样的位置`() {
        // 可复现 —— 出问题时能拿种子复算
        assertEquals(
            RecoveryCode.pickQuizIndices(12, random = Random(7)),
            RecoveryCode.pickQuizIndices(12, random = Random(7)),
        )
    }

    @Test
    fun `答案比对忽略大小写与首尾空白`() {
        assertTrue(RecoveryCode.matches("brave", "brave"))
        assertTrue(RecoveryCode.matches("  Brave  ", "brave"))
        assertTrue(RecoveryCode.matches("BRAVE", " brave "))
    }

    @Test
    fun `答案比对不做拼写容错`() {
        // 抽查要的就是「真的抄下来了」→ 拼错 / 少字母 / 空输入都算错
        assertFalse(RecoveryCode.matches("braev", "brave"))
        assertFalse(RecoveryCode.matches("brav", "brave"))
        assertFalse(RecoveryCode.matches("", "brave"))
        assertFalse(RecoveryCode.matches("brave copper", "brave"))
    }

    @Test
    fun `归一化只做去空白与转小写`() {
        assertEquals("brave", RecoveryCode.normalize("  BRAVE\n"))
        assertEquals("juniper", RecoveryCode.normalize("Juniper"))
    }

    // ------------------------------------------------ 错槽判定（V2.77 · 抽查答错就地改）

    /** 抽查位固定的样本：第 2 / 5 / 9 个词（0-based 下标 1 / 4 / 8）。 */
    private val quiz = listOf(1, 4, 8)

    @Test
    fun `全对时没有错槽`() {
        val words = RecoveryCode.words(sample)
        val wrong = RecoveryCode.wrongPositions(quiz, listOf("brave", "ember", "ivory"), words)
        assertTrue("全对必须是空集", wrong.isEmpty())
    }

    @Test
    fun `只有一个词错时只标那一个槽`() {
        // 抽查答错要就地改 —— 标错位置错位的话用户会去改一个本来对的词
        val words = RecoveryCode.words(sample)
        val wrong = RecoveryCode.wrongPositions(quiz, listOf("brave", "ember", "ivorx"), words)
        assertEquals("只应标第 3 个槽（下标 2）", setOf(2), wrong)
        val wrongFirst = RecoveryCode.wrongPositions(quiz, listOf("braev", "ember", "ivory"), words)
        assertEquals(setOf(0), wrongFirst)
    }

    @Test
    fun `大小写与首尾空白不算错槽`() {
        val words = RecoveryCode.words(sample)
        val wrong = RecoveryCode.wrongPositions(quiz, listOf("  BRAVE ", "Ember", "IVORY"), words)
        assertTrue(wrong.isEmpty())
    }

    @Test
    fun `没填的槽（空串或答案短于抽查）算错`() {
        val words = RecoveryCode.words(sample)
        assertEquals(setOf(1), RecoveryCode.wrongPositions(quiz, listOf("brave", "", "ivory"), words))
        // 答案表比抽查位短 = 后面的槽没填 → 同样算错（不能因为「没回答」就跳过）
        assertEquals(
            setOf(1, 2),
            RecoveryCode.wrongPositions(quiz, listOf("brave"), words),
        )
    }

    @Test
    fun `全错时三个槽都标出来`() {
        val words = RecoveryCode.words(sample)
        val wrong = RecoveryCode.wrongPositions(quiz, listOf("", "", ""), words)
        assertEquals(setOf(0, 1, 2), wrong)
    }

    @Test
    fun `词位越界算错而不是跳过`() {
        // 词表不完整时宁可拦下 —— 让用户带着不完整的恢复码进下一步 = 换机必丢数据
        val words = RecoveryCode.words(sample)
        val wrong = RecoveryCode.wrongPositions(listOf(1, 99), listOf("brave", "whatever"), words)
        assertEquals(setOf(1), wrong)
        // 词表整个空掉 → 一个都过不了（3 个槽全标错）
        assertEquals(setOf(0, 1, 2), RecoveryCode.wrongPositions(quiz, emptyList(), emptyList()))
    }

    // ------------------------------------------ 抽查核对：空答案不算错（V2.123）

    @Test
    fun `全空答案不通过但一个槽都不标红`() {
        // 走查 P1：一进抽查页三个框还空着，点「下一步」就三个红字 + 顶部「有 3 个词不对」
        val words = RecoveryCode.words(sample)
        val verdict = RecoveryCode.checkQuiz(quiz, listOf("", "", ""), words)
        assertFalse("空答案不能通过（没抄下来就是没抄下来）", verdict.passed)
        assertTrue("空槽不许标红", verdict.wrongSlots.isEmpty())
    }

    @Test
    fun `半填状态只标填了但不对的那个槽`() {
        val words = RecoveryCode.words(sample)
        // 第 2 个词填对了，第 1 个填错了，第 3 个还没填
        val verdict = RecoveryCode.checkQuiz(quiz, listOf("braev", "ember", ""), words)
        assertFalse(verdict.passed)
        assertEquals("只有填了且不对的槽标红", setOf(0), verdict.wrongSlots)
    }

    @Test
    fun `填对两个只差一个没填时不标红但也不通过`() {
        val words = RecoveryCode.words(sample)
        val verdict = RecoveryCode.checkQuiz(quiz, listOf("brave", "ember", ""), words)
        assertFalse("少填一个也不能过", verdict.passed)
        assertTrue("空槽不算错 → 没有红字", verdict.wrongSlots.isEmpty())
    }

    @Test
    fun `全对才通过`() {
        val words = RecoveryCode.words(sample)
        val verdict = RecoveryCode.checkQuiz(quiz, listOf("brave", "ember", "ivory"), words)
        assertTrue(verdict.passed)
        assertTrue(verdict.wrongSlots.isEmpty())
    }

    @Test
    fun `大小写与空白在核对里同样不算错`() {
        val words = RecoveryCode.words(sample)
        val verdict = RecoveryCode.checkQuiz(quiz, listOf("  BRAVE ", "Ember", "IVORY"), words)
        assertTrue(verdict.passed)
    }

    @Test
    fun `填错一个时该槽标红且不通过`() {
        val words = RecoveryCode.words(sample)
        val verdict = RecoveryCode.checkQuiz(quiz, listOf("brave", "ember", "ivorx"), words)
        assertFalse(verdict.passed)
        assertEquals(setOf(2), verdict.wrongSlots)
    }

    @Test
    fun `只含空白的答案按没填处理`() {
        val words = RecoveryCode.words(sample)
        val verdict = RecoveryCode.checkQuiz(quiz, listOf("   ", "ember", "ivory"), words)
        assertFalse(verdict.passed)
        assertTrue("只打了空格 = 没填，不标红", verdict.wrongSlots.isEmpty())
    }

    // ------------------------------------------ 抽查答案是否都填了（主按钮门槛 · V2.123）

    @Test
    fun `三个词都没填时主按钮不可点`() {
        assertFalse(RecoveryCode.allAnswered(quiz, listOf("", "", "")))
        assertFalse(RecoveryCode.allAnswered(quiz, emptyList()))
    }

    @Test
    fun `填齐三个词后主按钮可点`() {
        assertTrue(RecoveryCode.allAnswered(quiz, listOf("brave", "ember", "ivory")))
        // 填的内容对不对**不影响**门槛（对错由 checkQuiz 判）
        assertTrue(RecoveryCode.allAnswered(quiz, listOf("xxx", "yyy", "zzz")))
    }

    @Test
    fun `少填一个词主按钮仍不可点`() {
        assertFalse(RecoveryCode.allAnswered(quiz, listOf("brave", "ember")))
        assertFalse(RecoveryCode.allAnswered(quiz, listOf("brave", "", "ivory")))
        assertFalse(RecoveryCode.allAnswered(quiz, listOf("brave", "  ", "ivory")))
    }
}
