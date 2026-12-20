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
}
