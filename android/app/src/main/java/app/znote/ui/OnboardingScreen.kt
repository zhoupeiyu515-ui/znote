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

/**
 * S22 · 首次设置向导（`onboarding`）。
 *
 * ## 五步（`SPEC-screens.md` S22 · 形态以原型 `prototype/legacy/index.html` 为准）
 *
 * ① 欢迎 → ② **恢复码**（不可跳过）→ ③ 默认类型（可跳过）→ ④ 中继（可跳过）→ ⑤ 明文出设备说明。
 *
 * ⚠️ **V2.76**：③④⑤ 三步底部多一条次级文字按钮「**跳过剩余，直接开始**」——
 *    按默认值收尾（默认类型 = 已选的 / 没选就现状默认、中继不配、明文两档默认关闭）
 *    → 置完成标记 + 进主界面。**第 ② 步恢复码没有跳过路径**（安全硬约束）。
 *
 * ## 恢复码展示规范（S22 那一行的 7 条，本屏是**唯一落点**）
 *
 * | # | 规范 | 本屏怎么落 |
 * |---|---|---|
 * | ① | 12 个词逐个编号 + 等宽字阶 + 抄写间距 | [RecoveryWordsGrid]：3 列 × 4 行，`ZNoteType.Numeral`（等宽族），格间留白 |
 * | ② | **不默认打码 / 不折叠** | 词直接可读 —— 「隐藏」应由用户主动点，本屏不提供默认遮挡 |
 * | ③ | 必须先勾「我已抄录」才能继续 | 底部主按钮 `enabled = copied`（**不是**弹窗二次确认） |
 * | ④ | 抽查 3 个词、逐个输入、错则不放过 | [RecoveryQuiz]：3 个输入框（**不是选择题**），全对才进下一步；**答错留下就地改**（V2.77），错词位标「不对」 |
 * | ⑤ | 明写「唯一的后门 / 不要截图」 | 抄录页的两段文案（照原型） |
 * | ⑥ | **不得有「复制到剪贴板」按钮** | 本屏**没有任何复制动作**（剪贴板会被别的 App 读到 —— `CLAUDE.md` §2.2） |
 * | ⑦ | 与换机 4 词校验短语区分 | 标题是「恢复码」；抽查是**输入**而不是带序号的方块 |
 *
 * ## 抽查时为什么把词藏起来
 *
 * 抽查的目的是验证「**真的抄下来了**」。词还摆在屏幕上的话，照着敲一遍就过了
 * → 抽查等于没有。所以进入抽查态后词表收起，只剩 3 个输入框。
 *
 * ## 抽查答错怎么办（V2.77 —— Codex 走查 P9）
 *
 * **留在抽查页、保留已填答案**，把对不上的那几位标出来（[RecoveryCode.wrongPositions] +
 * 输入框的 `errorText`）+ 顶部提示「有 N 个词不对」。此前答错是**整页退回抄录态**
 * （清答案 + 取消勾选 + 要重新勾选重新抽查）= 让用户重抄一遍来改一个错别字。
 *
 * 想看词表 = 主动点「**重看词表**」→ 回到抄录态（勾选取消、答案清空 —— 等价旧行为）。
 * 安全约束没变：**抽查态仍隐藏词表**，词表只能靠「重看词表」拿回来。
 *
 * ## seed 的落盘时机（安全相关的取舍）
 *
 * 恢复码 = root seed 本身。本屏在**进入第 ② 步时才生成**（不在进屏时就生成）——
 * 否则用户在欢迎页直接退出，库里就多了一条**从没给用户看过**的 seed，
 * 之后从磁贴 / 分享捕获几条数据 → 下次启动判定为「库非空」→ 再也不进向导
 * → 用户手里的恢复码与库里的 seed 不是同一条 = 换机必丢数据。
 * 生成后**立刻** [SeedStore.save]（Keystore 包裹），再进「已就绪」态。
 *
 * @param store 数据仓库（第 ③ 步列类型用；只读内存里的类型注册表，不查库）
 * @param onDone 「完成」—— 调用方负责置 `OnboardingStore.completed` 并回首页
 */
@Composable
fun OnboardingScreen(
    store: NoteStore,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val onboarding = remember(context) { OnboardingStore(context) }
    val seedStore = remember(context) { SeedStore(context) }

    var step by remember { mutableIntStateOf(STEP_WELCOME) }
    var recovery by remember { mutableStateOf<RecoveryState>(RecoveryState.Loading) }
    // 重试计数 —— 递增即让下面的 LaunchedEffect 重跑一次（生成失败 → 重试）
    var attempt by remember { mutableIntStateOf(0) }
    var copied by remember { mutableStateOf(false) }
    // 抽查态：null = 抄录态；非 null = 正在抽查这些词位
    var quizIndices by remember { mutableStateOf<List<Int>?>(null) }
    var answers by remember { mutableStateOf(emptyList<String>()) }
    // 抽查答错的**输入槽**（V2.77：留在抽查页就地改，不再整页退回抄录态）
    var wrongSlots by remember { mutableStateOf(emptySet<Int>()) }

    val typeDefs = remember(store) { store.allTypesForExport() }
    var pickedType by remember { mutableStateOf<String?>(null) }

    // ---- 恢复码：进入第 ② 步时才生成 / 复用 ----
    // ⚠️ `step` 与 `attempt` 都是 key：进第 ② 步跑一次；点「重试」再跑一次。
    LaunchedEffect(step, attempt) {
        if (step != STEP_RECOVERY) return@LaunchedEffect
        // 已经就绪（从第 ③ 步退回来）→ **不重新生成**：新 seed 会让用户刚抄的码作废
        if (recovery is RecoveryState.Ready) return@LaunchedEffect
        recovery = RecoveryState.Loading
        recovery = withContext(Dispatchers.IO) { loadOrGenerateSeed(seedStore) }
    }

    fun back() {
        if (step == STEP_WELCOME) return
        if (step == STEP_RECOVERY) {
            // 离开抄录页 → 抽查态清掉（下次进来从抄录重新开始）
            quizIndices = null
            answers = emptyList()
            wrongSlots = emptySet()
        }
        step -= 1
    }

    /**
     * 「重看词表」（V2.77）—— 主动放弃本次抽查、回到抄录态。
     *
     * **等价 V2.76 之前「答错」的行为**：清答案 + 取消勾选 → 想继续就得重新勾选、重新抽查。
     * 这是**用户自己的选择**（不是被惩罚）：抽查态下词表仍然是藏起来的，
     * 看词表的唯一路径就是这条显式动作 —— 安全约束不变。
     */
    fun revealWords() {
        quizIndices = null
        answers = emptyList()
        copied = false
        wrongSlots = emptySet()
    }

    /** 走完向导：置完成标记 + 回主界面（「完成」与「跳过剩余」共用 —— 不写两处完成逻辑）。 */
    fun finish() {
        onboarding.completed = true
        onDone()
    }

    /**
     * 「跳过剩余，直接开始」（V2.76）—— **恢复码之后的步骤**（默认类型 / 中继 / 明文出设备）
     * 一键按默认值收尾：默认类型 = 用户已选的那个（没选就保持「现状默认」，即不写偏好）、
     * 中继不配、明文两档保持默认关闭 → 置完成标记 + 回主界面。
     *
     * ⚠️ **恢复码步（[STEP_RECOVERY]）不在范围内** —— 不抄恢复码 = 换机必丢数据，
     *    那是安全硬约束，不提供任何跳过路径。
     */
    fun skipRemaining() {
        if (step <= STEP_RECOVERY) return
        onboarding.defaultTypeId = pickedType
        finish()
    }

    fun primary() {
        when (step) {
            STEP_WELCOME -> step = STEP_RECOVERY

            STEP_RECOVERY -> {
                val ready = recovery as? RecoveryState.Ready ?: return
                val quiz = quizIndices
                if (quiz == null) {
                    // 抄录态 → 进入抽查（必须已勾「我已抄录」）
                    if (!copied) return
                    quizIndices = RecoveryCode.pickQuizIndices(ready.words.size)
                    answers = List(RecoveryCode.QUIZ_COUNT) { "" }
                    wrongSlots = emptySet()
                } else {
                    // 判定写在纯函数里（`RecoveryCode.wrongPositions` → 可 JVM 单测）
                    val wrong = RecoveryCode.wrongPositions(quiz, answers, ready.words)
                    if (wrong.isEmpty()) {
                        quizIndices = null
                        answers = emptyList()
                        wrongSlots = emptySet()
                        step = STEP_DEFAULT_TYPE
                    } else {
                        // V2.77：**留在抽查态、保留答案**，只标出错的那几位。
                        // 此前是整页退回抄录态（清答案 + 取消勾选 + 要重新勾选重新抽查）
                        // = 改一个错别字要把整条恢复码重抄一遍（Codex 走查 P9）。
                        wrongSlots = wrong
                    }
                }
            }

            STEP_DEFAULT_TYPE -> {
                onboarding.defaultTypeId = pickedType
                step = STEP_RELAY
            }

            STEP_RELAY -> step = STEP_PLAIN_OUT

            else -> finish()
        }
    }

    // 返回键：步骤 1–4 → 上一步；**步骤 0 不拦截**（交给系统退出 App）
    BackHandler(enabled = step > STEP_WELCOME) { back() }

    GlassBackdrop(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
        ) {
            // 第 0 步不给返回箭头 —— 它前面没有屏（栈底），点了只会让人以为坏了
            ZNoteTopBar(
                title = STEP_TITLES[step],
                onBack = if (step > STEP_WELCOME) ({ back() }) else null,
            )

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = Space.lg)
                        .padding(bottom = Space.lg),
                ) {
                    when (step) {
                        STEP_WELCOME -> WelcomeStep()

                        STEP_RECOVERY -> RecoveryStep(
                            recovery = recovery,
                            copied = copied,
                            onCopiedChange = { copied = it },
                            quizIndices = quizIndices,
                            answers = answers,
                            onAnswerChange = { index, value ->
                                answers = answers.toMutableList().also { it[index] = value }
                                // 改了某一位 → 该位的错误标记立刻清掉（`不对` 不该赖在新内容上）
                                wrongSlots = wrongSlots - index
                            },
                            wrongSlots = wrongSlots,
                            onRevealWords = { revealWords() },
                            onRetry = {
                                recovery = RecoveryState.Loading
                                attempt += 1
                            },
                        )

                        STEP_DEFAULT_TYPE -> DefaultTypeStep(
                            typeDefs = typeDefs,
                            picked = pickedType,
                            onPick = { pickedType = it },
                        )

                        STEP_RELAY -> RelayStep()

                        else -> PlainOutStep()
                    }
                }
            }

            // ---- 过了恢复码之后可一键按默认值收尾（V2.76）----
            // ⚠️ 恢复码步（step 1）**没有**这条 —— 不抄恢复码 = 换机必丢数据（安全硬约束）。
            if (step > STEP_RECOVERY) {
                val palette = LocalZNotePalette.current
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = Space.xs),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "跳过剩余，直接开始",
                        style = ZNoteType.BodySmall,
                        color = palette.brandCyan,
                        modifier = Modifier
                            .clip(RoundedCornerShape(Radius.control))
                            .clickable { skipRemaining() }
                            .padding(horizontal = Space.md, vertical = Space.xs),
                    )
                }
            }

            // ---- 底部操作条（**不是**底栏 —— 本屏在 Routes.TABS 之外，底栏本来就不显示）----
            BottomBar {
                // V2.76：原先只有第 ③ 步的「跳过」（只跳这一步）—— 已被上面的
                //        「跳过剩余，直接开始」覆盖（同一默认值，且真的收尾）→ 不再留两颗跳过键
                BottomBarPrimaryButton(
                    text = primaryLabel(step),
                    enabled = primaryEnabled(step, recovery, copied, quizIndices),
                    modifier = Modifier.weight(1f),
                    onClick = { primary() },
                )
            }
        }
    }
}

// ---------------------------------------------------------------- 各步内容

/** 第 ① 步 · 欢迎 —— 一句话讲清这是什么，不堆功能（S22 步骤 ①）。 */
@Composable
private fun WelcomeStep() {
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
private fun RecoveryStep(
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
private fun RecoveryWordsGrid(words: List<String>) {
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
private fun RecoveryQuiz(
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
private fun DefaultTypeStep(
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
private fun RelayStep() {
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

/** 第 ⑤ 步 · 明文出设备的一次性说明（照原型：A 档 / B 档两行 + 两句补充）。 */
@Composable
private fun PlainOutStep() {
    val palette = LocalZNotePalette.current
    Spacer(Modifier.height(Space.md))
    Text(
        text = "只有两处明文可能离开这台设备，都可一键关闭：",
        style = ZNoteType.Body,
        color = palette.textPrimary,
    )
    Spacer(Modifier.height(Space.md))
    GlassStrip(title = "A 档 · 后台自动", meta = "恒为单条「待分类文本」")
    Spacer(Modifier.height(Space.sm))
    GlassStrip(title = "B 档 · 用户主动", meta = "当场勾选 ≤10 条 + 逐次确认")
    Spacer(Modifier.height(Space.md))
    Text(
        text = "敏感类型不参与 B 档。默认两档都关闭。",
        style = ZNoteType.BodySmall.copy(lineHeight = 21.sp),
        color = palette.textSecondary,
    )
}

// ---------------------------------------------------------------- 状态与常量

/**
 * 恢复码的三态（S22 状态矩阵：正常 / 加载 = 生成恢复码中 / 错误 = 生成失败）。
 */
private sealed interface RecoveryState {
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
 *    （`MainActivity` 的三重判定 `!completed && !hasSeed && count() == 0`），
 *    没有旧 seed 加密过的数据可丢 —— 覆盖那份解不开的密文不会造成损失。
 */
private fun loadOrGenerateSeed(seedStore: SeedStore): RecoveryState {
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
private fun primaryLabel(step: Int): String = when (step) {
    STEP_WELCOME -> "开始"
    STEP_PLAIN_OUT -> "完成"
    else -> "下一步"
}

/**
 * 主按钮是否可点。
 *
 * ⚠️ 第 ② 步的门槛 = 规范 ③：**必须先勾「我已抄录」**才可继续
 *    （抽查态下「已勾选」是进入抽查的前提，所以抽查态恒可点 —— 点了是「核对」）。
 */
private fun primaryEnabled(
    step: Int,
    recovery: RecoveryState,
    copied: Boolean,
    quizIndices: List<Int>?,
): Boolean = when (step) {
    STEP_RECOVERY -> recovery is RecoveryState.Ready && (quizIndices != null || copied)
    else -> true
}

private const val STEP_WELCOME = 0
private const val STEP_RECOVERY = 1
private const val STEP_DEFAULT_TYPE = 2
private const val STEP_RELAY = 3
private const val STEP_PLAIN_OUT = 4

/** 五步的顶栏标题（照原型）。 */
private val STEP_TITLES = listOf("欢迎", "恢复码", "默认类型", "中继", "明文出设备")

/** 词表每行的列数（3 列 × 4 行）。 */
private const val WORDS_PER_ROW = 3

/**
 * 恢复码的字体 —— **等宽字阶**（`ZNoteType.Numeral`）收到 14sp。
 *
 * 见 [RecoveryWordsGrid] 的说明：3 列布局下 24sp 放不下一个词。
 */
private val RECOVERY_WORD_STYLE = ZNoteType.Numeral.copy(
    fontSize = 14.sp,
    lineHeight = 20.sp,
    letterSpacing = 0.sp,
)
