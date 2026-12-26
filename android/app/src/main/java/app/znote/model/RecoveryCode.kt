package app.znote.model

import kotlin.random.Random

/**
 * 恢复码的**纯逻辑** —— 切词 / 抽查抽位 / 答案比对 / 判定哪几个槽错了（S22 首次设置向导）。
 *
 * ## 为什么单独一个文件
 *
 * `ui/OnboardingScreen.kt` 是 Compose 屏，**JVM 单测跑不了**（无 Robolectric）。
 * 而恢复码这条链上最需要钉桩的几件事恰好都是纯函数：
 * - **切词**（12 个词是规格数量，不是「有多少算多少」）；
 * - **抽查抽位**（必须是 3 个**互不相同**的合法下标 —— 抽重了用户会以为「同一题问了两次」，
 *   抽到越界下标会直接 `IndexOutOfBoundsException` 崩在抄录页）；
 * - **答案比对**（用户手抄后输入，大小写 / 首尾空格都不该算错 —— 那不是「没抄下来」）；
 * - **错槽判定**（[wrongPositions]：V2.77 起抽查答错**留在抽查页就地改**，不再强制重抄
 *   → 「哪几个词对不上」要算得准，标错词的位置不能错位）。
 *
 * 规则来源：`docs/SPEC-screens.md` S22「恢复码展示规范」④（抽查 3 个词、逐个输入、错则重来）。
 *
 * ⚠️ **不做 BIP39 校验** —— 那套规则（词表 + 校验和）在 Rust 侧（`core-bridge` 的
 *    `recovery_validate`），Android 侧不得复制（`CLAUDE.md` §3.2）。
 */
object RecoveryCode {

    /** 恢复码的词数 —— 16 字节熵在 BIP39 里恒对应 12 词（`SPEC-core-crypto.md` §1.1）。 */
    const val WORD_COUNT = 12

    /** 抽查的词数（S22 规范 ④）。 */
    const val QUIZ_COUNT = 3

    /**
     * 把恢复码切成词表。
     *
     * ⚠️ **按任意空白切分**（`split` 的正则用 `\\s+`）而不是只按单个空格 ——
     *    `bip39` 输出的是单空格，但用户从密码管理器粘回来时可能是换行 / 多空格。
     */
    fun words(mnemonic: String): List<String> =
        mnemonic.trim().split(WHITESPACE).filter { it.isNotEmpty() }

    /**
     * 随机抽 [count] 个**互不相同**的词位（返回下标，升序）。
     *
     * 升序是给 UI 用的：抽查按词序问（「第 3 个词 / 第 7 个词 / 第 11 个词」），
     * 顺序跳来跳去只会让用户以为要按屏幕上的顺序背。
     *
     * @param wordCount 词表长度（正常是 [WORD_COUNT]）
     * @param count 抽几个（正常是 [QUIZ_COUNT]）
     * @param random 随机源 —— 单测传固定种子，生产用默认
     * @return 长度 = `min(count, wordCount)` 的下标列表；`wordCount <= 0` 时为空表
     */
    fun pickQuizIndices(
        wordCount: Int,
        count: Int = QUIZ_COUNT,
        random: Random = Random.Default,
    ): List<Int> {
        if (wordCount <= 0 || count <= 0) return emptyList()
        return (0 until wordCount).shuffled(random).take(count).sorted()
    }

    /**
     * 答案归一化 —— **去首尾空白 + 忽略大小写**。
     *
     * 用户手抄的是纸上的词，输入时大小写 / 前后空格都不该算错。
     * ⚠️ **不做拼写容错**（不猜「是不是想输 brave」）—— 抽查要的就是「真的抄下来了」。
     */
    fun normalize(answer: String): String = answer.trim().lowercase()

    /**
     * 答案是否与期望的词一致（[normalize] 之后逐字比较）。
     */
    fun matches(answer: String, expected: String): Boolean =
        normalize(answer) == normalize(expected)

    /**
     * 哪些**输入槽**答错了（返回抽查槽下标集合，0-based，即 `answers` / `quizIndices` 的下标）。
     *
     * V2.77：抽查答错后**留在抽查页、就地改错词**（Codex 走查 P9）——
     * 此前是整页退回抄录态（清空答案 + 取消勾选 = 强制重抄），这里要把「哪几个对不上」算出来，
     * 让 UI 能逐槽标错。判定本身是纯逻辑（不依赖 Compose，可 JVM 单测）。
     *
     * @param positions 抽查的词位（[pickQuizIndices] 的结果，值是词表下标）
     * @param answers 与 [positions] 一一对应的输入（短了按空串算 —— 少填 = 没抄下来）
     * @param words 完整词表（长度 = [WORD_COUNT]）
     * @return 答错的输入槽下标；全对时为空集
     *
     * ⚠️ 词位越界（`words` 里没有这个词）= **算错**，不是跳过 —— 词表不完整时宁可拦下，
     *    也不能让用户带着一条不完整的恢复码进下一步（换机必丢数据）。
     */
    fun wrongPositions(
        positions: List<Int>,
        answers: List<String>,
        words: List<String>,
    ): Set<Int> = positions.withIndex()
        .filter { (slot, position) ->
            val expected = words.getOrNull(position)
            expected == null || !matches(answers.getOrEmpty(slot), expected)
        }
        .map { it.index }
        .toSet()

    /**
     * 抽查核对的**结果**（V2.123）。
     *
     * @property passed 是否通过（**空槽不算通过** —— 没填 = 没抄下来）。
     * @property wrongSlots 该标红的槽（**只含「填了但与词不符」的**；空槽不标红）。
     */
    data class QuizVerdict(val passed: Boolean, val wrongSlots: Set<Int>)

    /**
     * 核对一次抽查（V2.123）—— **空答案不算错**。
     *
     * ⚠️ 修的是 2026-12-24 走查里最刺眼的一处：抽查页三个输入框还空着时点一下「下一步」，
     *    三个框下面立刻各挂一个红字「不对」+ 顶部「有 3 个词不对 —— 改一下，再点『下一步』核对」。
     *    用户还没打字就被判错（小满 走查 P1）。
     *
     * 两条语义**分开**：
     * - **能不能通过** = [wrongPositions] 为空（空答案仍算不合格 —— 安全约束不变，
     *   不填词就永远进不了下一步）；
     * - **要不要标红** = 只标 `wrongSlots`（非空且与词不符的槽）→ 全空时一个红字都没有。
     *
     * 纯函数（JVM 单测）。
     */
    fun checkQuiz(
        positions: List<Int>,
        answers: List<String>,
        words: List<String>,
    ): QuizVerdict {
        val allWrong = wrongPositions(positions, answers, words)
        val blank = positions.indices
            .filter { normalize(answers.getOrEmpty(it)).isEmpty() }
            .toSet()
        return QuizVerdict(passed = allWrong.isEmpty(), wrongSlots = allWrong - blank)
    }

    /**
     * 抽查答案是否**都填了**（V2.123）—— 空着不算错，但也无从核对 → 主按钮先禁用。
     *
     * ⚠️ 只判「填没填」，不判对错（对错是 [checkQuiz] 的事）。
     *    纯函数（JVM 单测）。
     */
    fun allAnswered(positions: List<Int>, answers: List<String>): Boolean =
        positions.indices.all { normalize(answers.getOrEmpty(it)).isNotEmpty() }

    /** 取某个输入槽的答案 —— 越界 / 短表按空串（少填一个槽就是「没抄下来」）。 */
    private fun List<String>.getOrEmpty(index: Int): String = getOrNull(index).orEmpty()

    /** 空白（含换行 / 制表 / 全角空格 `\u3000` —— 中文输入法会打出这个）。 */
    private val WHITESPACE = Regex("[\\s\\u3000]+")
}
