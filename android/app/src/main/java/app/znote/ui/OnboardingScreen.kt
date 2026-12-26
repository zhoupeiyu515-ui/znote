package app.znote.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.znote.core.RecoveryBridge
import app.znote.data.NoteStore
import app.znote.data.OnboardingStore
import app.znote.data.PrivacyStore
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
import app.znote.theme.RoundIconButton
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
import app.znote.data.allTypesForExport

/**
 * S22 · 首次设置向导（`onboarding`）。
 *
 * ## 五步（`SPEC-screens.md` S22 · 形态以原型 `prototype/legacy/index.html` 为准）
 *
 * ① 欢迎 → ② **恢复码**（不可跳过）→ ③ 默认类型（可跳过）→ ④ 中继（可跳过）→
 * ⑤ 明文出设备（**A / B 两档真开关** · V2.124）。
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
 * 想看词表 = 主动点「**重看词表**」→ 回到抄录态。
 * ⚠️ **V2.124**：回抄录态**保留勾选**（「我已抄录并妥善保存」不再被清掉）、
 *    **沿用同一批抽查词位**（不再重新随机 3 个词）—— 用户只是想再看一眼词，
 *    不是要被罚重抄一遍再抽三道新题。答案 / 错槽仍清空。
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
    // V2.124：第 ⑤ 步的 A / B 两档开关 —— 与「我的 → 隐私与明文窗口」同一份偏好
    val privacyStore = remember(context) { PrivacyStore(context) }

    // ⚠️ 2026-12-22 · B4：向导步骤 / 抄录勾选 / 抽查进度全部 `rememberSaveable` ——
    //    原来用 `remember`，旋转一次就退回欢迎页（抽查答案全丢）。
    var step by rememberSaveable { mutableIntStateOf(STEP_WELCOME) }
    var recovery by remember { mutableStateOf<RecoveryState>(RecoveryState.Loading) }
    // 重试计数 —— 递增即让下面的 LaunchedEffect 重跑一次（生成失败 → 重试）
    var attempt by remember { mutableIntStateOf(0) }
    var copied by rememberSaveable { mutableStateOf(false) }
    // 抽查态：null = 抄录态；非 null = 正在抽查这些词位
    var quizIndices by rememberSaveable { mutableStateOf<List<Int>?>(null) }
    // V2.124：上一批抽查词位 —— 点「重看词表」后回到抄录态时记着它，
    //         再进抽查**沿用同一批**（不重新随机）
    var lastQuizIndices by rememberSaveable { mutableStateOf<List<Int>?>(null) }
    var answers by rememberSaveable { mutableStateOf(emptyList<String>()) }
    // 抽查答错的**输入槽**（V2.77：留在抽查页就地改，不再整页退回抄录态）
    var wrongSlots by rememberSaveable { mutableStateOf(emptySet<Int>()) }
    // V2.124：第 ⑤ 步两档明文开关的界面状态（真值在 PrivacyStore；默认都关）
    var plainA by rememberSaveable { mutableStateOf(privacyStore.aiA) }
    var plainB by rememberSaveable { mutableStateOf(privacyStore.aiB) }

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
            lastQuizIndices = null
            answers = emptyList()
            wrongSlots = emptySet()
        }
        step -= 1
    }

    /**
     * 「重看词表」（V2.77 · V2.124 改）—— 主动回抄录态**再看一眼词**。
     *
     * ⚠️ **V2.124**：不再是「罚你重抄一遍」——
     * - **保留「我已抄录并妥善保存」的勾选**（用户已经抄过了）；
     * - **沿用同一批抽查词位**（`lastQuizIndices`）→ 再进抽查是同一批词，不是重新随机。
     * 已填答案与错槽清空（下次重填）。状态迁移走纯函数 [afterRevealWords]（可 JVM 单测）。
     *
     * 安全约束一个字没变：抽查态下词表仍然藏起来，看词表只能靠这条显式动作；
     * 第 ② 步仍然不可跳过，抽查态仍然**填齐 3 个词才可点**（[primaryEnabled]）。
     */
    fun revealWords() {
        val next = afterRevealWords(copied = copied, quizIndices = quizIndices)
        copied = next.copied
        quizIndices = next.quizIndices
        answers = next.answers
        wrongSlots = next.wrongSlots
        lastQuizIndices = next.lastQuizIndices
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
                    // ⚠️ V2.124：有「上一批」就沿用（「重看词表」之后再看同一批词），否则新抽
                    quizIndices = quizIndicesFor(lastQuizIndices, ready.words.size)
                    lastQuizIndices = quizIndices
                    answers = List(RecoveryCode.QUIZ_COUNT) { "" }
                    wrongSlots = emptySet()
                } else {
                    // 判定写在纯函数里（`RecoveryCode.checkQuiz` → 可 JVM 单测）
                    // ⚠️ V2.123：**空答案不算错** —— `checkQuiz` 把「能不能通过」（空槽仍
                    //    不能过）与「要不要标红」（只标填了但不对的槽）分开。原来走
                    //    `wrongPositions`：一进抽查页点一下「下一步」→ 三个空框立刻全红 +
                    //    顶部「有 3 个词不对」（2026-12-24 走查 P1）。
                    val verdict = RecoveryCode.checkQuiz(quiz, answers, ready.words)
                    if (verdict.passed) {
                        quizIndices = null
                        // 抽查过了 → 这一批词位不再需要（真的不再回来抽查）
                        lastQuizIndices = null
                        answers = emptyList()
                        wrongSlots = emptySet()
                        step = STEP_DEFAULT_TYPE
                    } else {
                        // V2.77：**留在抽查态、保留答案**，只标出错的那几位。
                        // 此前是整页退回抄录态（清答案 + 取消勾选 + 要重新勾选重新抽查）
                        // = 改一个错别字要把整条恢复码重抄一遍（Codex 走查 P9）。
                        // V2.123：只标「非空且不对」的槽 → 没填的槽不红（按钮已禁用，
                        //    全空时连点都点不到，点了也无副作用 = 不出现红字/红标题）。
                        wrongSlots = verdict.wrongSlots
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
                .statusBarsPadding()
                // ⚠️ 恢复码「抽查」步要输入 3 个词 —— 键盘弹起时没有 imePadding 的话，
                //    底部「下一步」被输入法整个盖住（2026-12-22 模拟器走查实测：键盘
                //    上方看不到主按钮）→ 必须给 IME 让位，按钮跟到键盘上方。
                .imePadding(),
        ) {
            // ---- 黑白墨稿 23：步骤点 + 大标题（无 topbar）----
            // 第 0 步不给返回钮 —— 它前面没有屏（栈底），点了只会让人以为坏了
            Column(modifier = Modifier.padding(horizontal = Space.page)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = Space.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (step > STEP_WELCOME) {
                        RoundIconButton(
                            icon = ZNoteIcon.BACK,
                            onClick = { back() },
                            contentDescription = "上一步",
                        )
                        Spacer(Modifier.width(Space.sm))
                    }
                    StepDots(current = step, total = STEP_TITLES.size)
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = STEP_TITLES[step],
                    style = ZNoteType.Display.copy(fontSize = 26.sp, lineHeight = 35.sp),
                    color = LocalZNotePalette.current.textPrimary,
                )
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = Space.page)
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

                        // V2.124：两档明文开关（真读写 `PrivacyStore` —— 状态真实落盘）
                        else -> PlainOutStep(
                            aiA = plainA,
                            aiB = plainB,
                            onAiAChange = {
                                plainA = it
                                privacyStore.aiA = it
                            },
                            onAiBChange = {
                                plainB = it
                                privacyStore.aiB = it
                            },
                        )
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
                    enabled = primaryEnabled(step, recovery, copied, quizIndices, answers),
                    modifier = Modifier.weight(1f),
                    onClick = { primary() },
                )
            }
        }
    }
}

/** 步骤点 —— 黑白墨稿 23 `.dots`（未选 6dp 圆点 · 当前 18dp 墨色小胶囊）。 */
@Composable
private fun StepDots(current: Int, total: Int, modifier: Modifier = Modifier) {
    val p = LocalZNotePalette.current
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        repeat(total) { i ->
            val on = i == current
            Box(
                modifier = Modifier
                    .height(6.dp)
                    .width(if (on) 18.dp else 6.dp)
                    .clip(RoundedCornerShape(percent = 50))
                    .background(if (on) p.textPrimary else p.surfaceSoft),
            )
        }
    }
}
