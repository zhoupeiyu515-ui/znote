package app.znote.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import app.znote.core.RecoveryBridge
import app.znote.data.NoteStore
import app.znote.data.OnboardingStore
import app.znote.data.SeedStore
import app.znote.model.RecoveryCode
import app.znote.model.TypeDef
import app.znote.theme.BottomBar
import app.znote.theme.BottomBarPrimaryButton
import app.znote.theme.GlassBackdrop
import app.znote.theme.GlassStrip
import app.znote.theme.GlassSurface
import app.znote.theme.LocalZNotePalette
import app.znote.theme.Radius
import app.znote.theme.Space
import app.znote.theme.ZNoteButton
import app.znote.theme.ZNoteChip
import app.znote.theme.ZNoteEmptyState
import app.znote.theme.ZNoteIcon
import app.znote.theme.ZNoteSwitch
import app.znote.theme.ZNoteTextField
import app.znote.theme.ZNoteTopBar
import app.znote.theme.ZNoteType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 第 ① 步 · 欢迎 —— 一句话讲清这是什么，不堆功能（S22 步骤 ①）。 */
@Composable
internal fun WelcomeStep() {
    val palette = LocalZNotePalette.current
    Spacer(Modifier.height(Space.xl))
    ZNoteEmptyState(
        title = "Z-Note",
        // ⚠️ 原型写的是「一个自用的捕获工作台」—— D64 起定位是**开源公开发布**
        //    （不再限于自用）→ 这里同步为「本地优先」（`ROADMAP-oss.md` §1）。
        description = "一个本地优先的捕获工作台。\n先记下来，之后再整理。",
        icon = ZNoteIcon.INBOX,
    )
    Spacer(Modifier.height(Space.lg))
    Text(
        text = "· 手机上一键捕获，不选类型、不选标签\n" +
            "· 全文检索，三个月前的东西也找得到\n" +
            "· 不注册账号、不上传明文",
        style = ZNoteType.BodySmall.copy(lineHeight = 23.sp),
        color = palette.textSecondary,
    )
}

/**
 * 第 ② 步 · 恢复码 —— **不可跳过**（唯一的后门）。
 *
 * 三态：生成中 / 生成失败（可重试）/ 正常；正常态下再分「抄录」与「抽查」两个子态。
 */
@Composable
internal fun RecoveryStep(
    recovery: RecoveryState,
    copied: Boolean,
    onCopiedChange: (Boolean) -> Unit,
    quizIndices: List<Int>?,
    answers: List<String>,
    onAnswerChange: (Int, String) -> Unit,
    wrongSlots: Set<Int>,
    onRevealWords: () -> Unit,
    onRetry: () -> Unit,
) {
    val palette = LocalZNotePalette.current
    Spacer(Modifier.height(Space.md))

    when (recovery) {
        RecoveryState.Loading -> {
            Text(text = "正在生成恢复码…", style = ZNoteType.Body, color = palette.textSecondary)
        }

        RecoveryState.Failed -> {
            Text(text = "恢复码生成失败", style = ZNoteType.Subtitle, color = palette.brandDanger)
            Spacer(Modifier.height(Space.sm))
            Text(
                text = "本机没能生成 / 保存恢复码。没有它，这个库将来换手机就找不回来了 —— " +
                    "所以这一步必须成功才能继续。",
                style = ZNoteType.Body,
                color = palette.textSecondary,
            )
            Spacer(Modifier.height(Space.md))
            ZNoteButton(
                text = "重试",
                primary = false,
                modifier = Modifier.fillMaxWidth(),
                onClick = onRetry,
            )
        }

        is RecoveryState.Ready -> {
            if (quizIndices == null) {
                // ---- 抄录态 ----
                Text(
                    // ⚠️ 本屏是纯 Compose `Text`（**不解析 Markdown**）——
                    //    写成 `**唯一的后门**` 会把星号原样印在屏上（V2.74 走查 P2-7）。
                    text = "这是唯一的后门。换手机时没有它，数据就找不回来了。",
                    style = ZNoteType.Body,
                    color = palette.textPrimary,
                )
                Spacer(Modifier.height(Space.sm))
                Text(
                    text = "抄下来，存到密码管理器或打印出来。",
                    style = ZNoteType.Body.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.textPrimary,
                )
                Spacer(Modifier.height(Space.xs))
                // ⚠️ 如实说明当前边界：换机 / 恢复入口还没做（阶段 C）——
                //    不写这句 = 用户以为抄完马上就能在新手机上恢复，找不到入口。
                Text(
                    text = "换机恢复功能还在开发中 —— 先把它保存好，开放后凭它在新手机上打开你的库。",
                    style = ZNoteType.BodySmall.copy(lineHeight = 21.sp),
                    color = palette.textSecondary,
                )
                Spacer(Modifier.height(Space.md))
                RecoveryWordsGrid(words = recovery.words)
                Spacer(Modifier.height(Space.md))
                // 规范 ⑤：必须写明不可找回 + 不要截图
                Text(
                    text = "这 12 个词是唯一的后门，丢了就再也打不开你的库。\n" +
                        "不要截图 / 不要存进相册 —— 截图会进相册，可能被云同步。",
                    style = ZNoteType.BodySmall.copy(lineHeight = 21.sp),
                    color = palette.textSecondary,
                )
                Spacer(Modifier.height(Space.lg))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "我已抄录并妥善保存",
                        style = ZNoteType.Body,
                        color = palette.textPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    ZNoteSwitch(checked = copied, onCheckedChange = onCopiedChange)
                }
                // ⚠️ V2.77：抄录态**不再有「抽查失败」提示** —— 答错留在抽查页就地改
                //    （`ui/OnboardingScreen.kt` 的 `wrongSlots`），只有用户主动点「重看词表」
                //    才回到这里。所以 V2.74 那条「提示不能放在复选框上方（会把整行推上推下）」
                //    的顾虑在这里也一并消失：复选框的位置恒不变。
            } else {
                // ---- 抽查态（规范 ④）：词表收起，逐个输入 3 个词 ----
                RecoveryQuiz(
                    quizIndices = quizIndices,
                    answers = answers,
                    onAnswerChange = onAnswerChange,
                    wrongSlots = wrongSlots,
                    onRevealWords = onRevealWords,
                )
            }
        }
    }
}

/**
 * 恢复码词表 —— **12 个词逐个编号**（规范 ①）。
 *
 * 3 列 × 4 行（规格允许「3 列 × 4 行或 1 列 × 12 行」；3 列一屏能看全，抄写时不用滚）。
 * ⚠️ 字号取 `ZNoteType.Numeral`（**等宽族**）但收到 14sp —— 24sp 在 3 列布局下
 *    一行放不下一个词（BIP39 最长 8 字母 + 序号），会折行 → 反而不利于抄写。
 */
@Composable
internal fun RecoveryWordsGrid(words: List<String>) {
    val palette = LocalZNotePalette.current
    GlassSurface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(Radius.control),
    ) {
        Column(
            modifier = Modifier.padding(Space.lg),
            verticalArrangement = Arrangement.spacedBy(Space.md),
        ) {
            words.chunked(WORDS_PER_ROW).forEachIndexed { row, chunk ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Space.sm),
                ) {
                    chunk.forEachIndexed { col, word ->
                        val number = row * WORDS_PER_ROW + col + 1
                        Text(
                            text = "$number. $word",
                            style = RECOVERY_WORD_STYLE,
                            color = palette.textPrimary,
                            maxLines = 1,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    // 末行不足 3 个 → 空白占位，列宽才不会被挤歪
                    repeat(WORDS_PER_ROW - chunk.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

/**
 * 抽查 3 个词（规范 ④）—— **逐个输入**，不是选择题。
 *
 * 每个输入框的标签写明「第 N 个词」（1-based，与词表上的序号一致）。
 *
 * V2.77：答错的槽在输入框下用 `errorText` 标「不对」+ 顶部写出错几个词；
 * 「重看词表」是**次级文字按钮**（回到抄录态 = 放弃本次抽查，不是惩罚）。
 */
@Composable
internal fun RecoveryQuiz(
    quizIndices: List<Int>,
    answers: List<String>,
    onAnswerChange: (Int, String) -> Unit,
    wrongSlots: Set<Int>,
    onRevealWords: () -> Unit,
) {
    val palette = LocalZNotePalette.current
    Text(
        text = "抽查 3 个词",
        style = ZNoteType.Subtitle,
        color = palette.textPrimary,
    )
    Spacer(Modifier.height(Space.xs))
    Text(
        text = "按序号输入刚才抄下的词 —— 全对才继续。错了就地改，也可以点「重看词表」重抄。",
        style = ZNoteType.BodySmall,
        color = palette.textSecondary,
    )
    // ⚠️ 提示里点名「下一步」这个按钮 —— 主按钮文案就是「下一步」（不在抽查态改名，
    //    避免同一颗按钮在两态下不同名）。
    if (wrongSlots.isNotEmpty()) {
        Spacer(Modifier.height(Space.xs))
        Text(
            text = "有 ${wrongSlots.size} 个词不对 —— 改一下，再点「下一步」核对",
            style = ZNoteType.BodySmall,
            color = palette.brandDanger,
        )
    }
    quizIndices.forEachIndexed { i, position ->
        Spacer(Modifier.height(Space.md))
        Text(
            text = "第 ${position + 1} 个词",
            style = ZNoteType.Label,
            color = palette.textTertiary,
        )
        Spacer(Modifier.height(Space.xs))
        ZNoteTextField(
            value = answers.getOrElse(i) { "" },
            onValueChange = { onAnswerChange(i, it) },
            modifier = Modifier.fillMaxWidth(),
            placeholder = "输入这个词",
            singleLine = true,
            errorText = if (i in wrongSlots) "不对" else null,
        )
    }
    // ---- 「重看词表」次级文字按钮（V2.77）----
    // ⚠️ 词表不在这一态渲染（安全约束：抽查时看不到词）—— 点了才回抄录态
    Spacer(Modifier.height(Space.lg))
    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "重看词表",
            style = ZNoteType.BodySmall,
            color = palette.brandCyan,
            modifier = Modifier
                .clip(RoundedCornerShape(Radius.control))
                .clickable { onRevealWords() }
                .padding(horizontal = Space.md, vertical = Space.xs),
        )
    }
}

/** 第 ③ 步 · 默认类型（**可跳过**）—— 选了就写进 [OnboardingStore.defaultTypeId]。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DefaultTypeStep(
    typeDefs: List<TypeDef>,
    picked: String?,
    onPick: (String) -> Unit,
) {
    val palette = LocalZNotePalette.current
    Spacer(Modifier.height(Space.md))
    Text(
        text = "新捕获的内容先放进哪个类型？",
        style = ZNoteType.Body,
        color = palette.textPrimary,
    )
    Spacer(Modifier.height(Space.xs))
    Text(
        // ⚠️ 面向用户的说法 —— 原句「类型是数据不是代码」是内部黑话（Claude 走查 P2-8：
        //    用户不知道「数据 / 代码」在这里指什么）。改成**入口在哪能改**。
        text = "可以跳过 —— 之后随时能在「我的 → 类型管理」里改。",
        style = ZNoteType.Body,
        color = palette.textSecondary,
    )
    Spacer(Modifier.height(Space.lg))
    if (typeDefs.isEmpty()) {
        // 类型注册表为空是异常态（`ensureDefaultType` 会兜一条 todo）→ 如实说，不留空白
        Text(
            text = "本机还没有类型定义 —— 跳过即可，之后在「我的 → 类型管理」里新建。",
            style = ZNoteType.BodySmall,
            color = palette.textSecondary,
        )
    } else {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Space.sm),
            verticalArrangement = Arrangement.spacedBy(Space.sm),
        ) {
            typeDefs.forEach { def ->
                ZNoteChip(
                    text = def.label,
                    selected = picked == def.typeId,
                    onClick = { onPick(def.typeId) },
                )
            }
        }
    }
}

/**
 * 第 ④ 步 · 中继（**可跳过，稍后设置**）。
 *
 * ⚠️ **不放假输入框**：同步（阶段 C）尚未落地 —— 给一个填了也没用的地址框
 *    等于骗用户「配了就能同步」。这里只说实话 + 下一步。
 */
@Composable
internal fun RelayStep() {
    val palette = LocalZNotePalette.current
    Spacer(Modifier.height(Space.md))
    Text(
        text = "同步需要一个自建中继地址。",
        style = ZNoteType.Body,
        color = palette.textPrimary,
    )
    Spacer(Modifier.height(Space.xs))
    Text(
        text = "可以稍后设置 —— 不配也能用，只是不跨设备同步。",
        style = ZNoteType.Body,
        color = palette.textSecondary,
    )
    Spacer(Modifier.height(Space.lg))
    GlassStrip(
        title = "同步尚未开放",
        // ⚠️ 面向用户的说法 —— **不出现「阶段 C」这类内部术语**（V2.74 走查 P2-8：
        //    用户不知道阶段 C 是什么，只会觉得这是个半成品）。
        meta = "可在「我的 → 同步与加密」里稍后设置（同步功能尚未开放）。",
    )
}

/**
 * 第 ⑤ 步 · 明文出设备 —— **A / B 两档开关**（V2.124）+ 两句补充。
 *
 * ⚠️ **此前是纯说明**（两个 `GlassStrip` 都没有 `onClick`），文案却写「都可一键关闭」——
 *    文案里的开关在 App 里不存在（2026-12-24 走查：新手在引导里就被承诺了一个做不到的事）。
 *    现在两个都是**真开关**：直接读写 `data/PrivacyStore` 的 `aiA` / `aiB`
 *    （默认关闭 · 两个各自独立 · 与 S17「隐私与明文窗口」读的是同一份偏好）。
 * ⚠️ 这里**只持久化偏好**：不发起通知权限、不联网（真正的 AI 出设备行为属阶段 D）。
 */
@Composable
internal fun PlainOutStep(
    aiA: Boolean,
    aiB: Boolean,
    onAiAChange: (Boolean) -> Unit,
    onAiBChange: (Boolean) -> Unit,
) {
    val palette = LocalZNotePalette.current
    Spacer(Modifier.height(Space.md))
    Text(
        text = "只有两处明文可能离开这台设备，都可一键关闭：",
        style = ZNoteType.Body,
        color = palette.textPrimary,
    )
    Spacer(Modifier.height(Space.md))
    GlassStrip(
        title = "A 档 · 后台自动",
        meta = "恒为单条「待分类文本」",
        trailing = { ZNoteSwitch(checked = aiA, onCheckedChange = onAiAChange) },
    )
    Spacer(Modifier.height(Space.sm))
    GlassStrip(
        title = "B 档 · 用户主动",
        meta = "当场勾选 ≤10 条 + 逐次确认",
        trailing = { ZNoteSwitch(checked = aiB, onCheckedChange = onAiBChange) },
    )
    Spacer(Modifier.height(Space.md))
    Text(
        text = "敏感类型不参与 B 档。默认两档都关闭 —— 之后可在「我的 → 隐私与明文窗口」里改。",
        style = ZNoteType.BodySmall.copy(lineHeight = 21.sp),
        color = palette.textSecondary,
    )
}

// ---------------------------------------------------------------- 状态与常量

/**
 * 恢复码的三态（S22 状态矩阵：正常 / 加载 = 生成恢复码中 / 错误 = 生成失败）。
 */
internal sealed interface RecoveryState {
    /** 生成中。 */
    data object Loading : RecoveryState

    /** 生成失败 —— 可重试。 */
    data object Failed : RecoveryState

    /** 就绪：12 个词（已落盘）。 */
    data class Ready(val words: List<String>) : RecoveryState
}

/**
 * 载入或生成恢复码 —— **在 IO 线程跑**（Keystore 加密 + SharedPreferences 同步落盘）。
 *
 * 顺序刻意如此：
 * 1. 已有密文且能解开 → **复用**（`SeedStore.hasSeed` + `load`）——
 *    重新生成会让用户手里刚抄的码作废；
 * 2. 否则生成 → **校验**（BIP39 词数 + 校验和）→ **立刻落盘** → 才算就绪。
 *
 * ⚠️ 「有密文但解不开」也走生成分支：能进向导 = 库是空的
 *    （`MainActivity.isOnboardingPending`：`!completed && count() == 0`），
 *    没有旧 seed 加密过的数据可丢 —— 覆盖那份解不开的密文不会造成损失。
 */
internal fun loadOrGenerateSeed(seedStore: SeedStore): RecoveryState {
    if (seedStore.hasSeed()) {
        val existing = seedStore.load()
        if (existing != null) {
            val words = RecoveryCode.words(existing)
            if (words.size == RecoveryCode.WORD_COUNT) return RecoveryState.Ready(words)
        }
    }
    val mnemonic = RecoveryBridge.generate() ?: return RecoveryState.Failed
    // 展示一条「抄了也解不开」的码，比生成失败更糟（用户会以为自己抄错了）
    if (!RecoveryBridge.validate(mnemonic)) return RecoveryState.Failed
    val words = RecoveryCode.words(mnemonic)
    if (words.size != RecoveryCode.WORD_COUNT) return RecoveryState.Failed
    // ⚠️ 存不进去就不给看 —— 用户抄下来的是「App 已经忘掉的那条」
    if (!seedStore.save(mnemonic)) return RecoveryState.Failed
    return RecoveryState.Ready(words)
}

/** 主按钮文案（照原型：开始 / 下一步 / 完成）。 */
internal fun primaryLabel(step: Int): String = when (step) {
    STEP_WELCOME -> "开始"
    STEP_PLAIN_OUT -> "完成"
    else -> "下一步"
}

/**
 * 主按钮是否可点。
 *
 * ⚠️ 第 ② 步的门槛 = 规范 ③：**必须先勾「我已抄录」**才可继续。
 *
 * ⚠️ V2.123：抽查态的门槛 = **三个词都填了**（`RecoveryCode.allAnswered`）。
 *    此前抽查态「恒可点」→ 空框时点一下就被判「3 个词不对」（2026-12-24 走查 P1）。
 *    填完才可点 = 空着时根本没有「点了判错」这条路（同样不会出现红字 / 红标题）。
 *    ⚠️ 只判「填没填」，**不判对错** —— 填错仍要点下去才报错（就地改，V2.77 行为不变）。
 */
internal fun primaryEnabled(
    step: Int,
    recovery: RecoveryState,
    copied: Boolean,
    quizIndices: List<Int>?,
    answers: List<String> = emptyList(),
): Boolean = when (step) {
    STEP_RECOVERY -> recovery is RecoveryState.Ready && if (quizIndices == null) {
        copied
    } else {
        RecoveryCode.allAnswered(quizIndices, answers)
    }
    else -> true
}

/**
 * 进入抽查时该用哪一批词位（V2.124 · 纯函数）。
 *
 * ⚠️ **「重看词表」之后再抽查 = 沿用同一批词位**（`last != null`），不是重新随机 ——
 *    用户点「重看词表」只是想再看一眼词，不是想被换三道题（2026-12-24 走查）。
 *    只有第一次进抽查（`last == null`）才抽新的 3 个。
 */
internal fun quizIndicesFor(last: List<Int>?, wordCount: Int): List<Int> =
    last ?: RecoveryCode.pickQuizIndices(wordCount)

/**
 * 「重看词表」之后的状态迁移（V2.124 · 纯函数）。
 *
 * 点「重看词表」= 从抽查态回到抄录态：
 * - **保留「我已抄录并妥善保存」的勾选**（用户已经抄过了，没理由让他再勾一遍）；
 * - **保留这一批抽查词位**（见 [quizIndicesFor]）→ 再进抽查是同一批词；
 * - 已填答案与错槽清空（下次重填）。
 *
 * ⚠️ 安全约束一个字没改：抽查态下词表仍然藏着，看词表的唯一路径就是这条显式动作。
 */
internal data class RecoveryRevealOutcome(
    /** 抄录勾选 —— **保持原值**（不再清成 false）。 */
    val copied: Boolean,
    /** 抽查态开关 —— 回到抄录态（`null`）。 */
    val quizIndices: List<Int>?,
    /** 已填答案 —— 清空。 */
    val answers: List<String>,
    /** 错槽 —— 清空。 */
    val wrongSlots: Set<Int>,
    /** 记住这一批词位（再进抽查沿用）。 */
    val lastQuizIndices: List<Int>?,
)

/** 见 [RecoveryRevealOutcome]。 */
internal fun afterRevealWords(copied: Boolean, quizIndices: List<Int>?): RecoveryRevealOutcome =
    RecoveryRevealOutcome(
        copied = copied,
        quizIndices = null,
        answers = emptyList(),
        wrongSlots = emptySet(),
        lastQuizIndices = quizIndices,
    )

internal const val STEP_WELCOME = 0
internal const val STEP_RECOVERY = 1
internal const val STEP_DEFAULT_TYPE = 2
internal const val STEP_RELAY = 3
internal const val STEP_PLAIN_OUT = 4

/** 五步的顶栏标题（照原型）。 */
internal val STEP_TITLES = listOf("欢迎", "恢复码", "默认类型", "中继", "明文出设备")

/** 词表每行的列数（3 列 × 4 行）。 */
internal const val WORDS_PER_ROW = 3

/**
 * 恢复码的字体 —— **等宽字阶**（`ZNoteType.Numeral`）收到 14sp。
 *
 * 见 [RecoveryWordsGrid] 的说明：3 列布局下 24sp 放不下一个词。
 */
internal val RECOVERY_WORD_STYLE = ZNoteType.Numeral.copy(
    fontSize = 14.sp,
    lineHeight = 20.sp,
    letterSpacing = 0.sp,
)
