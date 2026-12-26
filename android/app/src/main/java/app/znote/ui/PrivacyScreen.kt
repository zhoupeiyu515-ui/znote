@file:OptIn(
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
)

package app.znote.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.znote.data.PrivacyStore
import app.znote.theme.GlassBackdrop
import app.znote.theme.GlassStrip
import app.znote.theme.GlassSurface
import app.znote.theme.ListCard
import app.znote.theme.ListRow
import app.znote.theme.ListSectionLabel
import app.znote.theme.LocalZNotePalette
import app.znote.theme.PropChip
import app.znote.theme.Radius
import app.znote.theme.SectionLabel
import app.znote.theme.Space
import app.znote.theme.ZNoteDialog
import app.znote.theme.ZNoteDialogTextAction
import app.znote.theme.ZNotePalette
import app.znote.theme.ZNoteSwitch
import app.znote.theme.ZNoteTopBar
import app.znote.theme.ZNoteType

/**
 * S17 · 隐私与明文窗口（`settings/privacy`）。
 *
 * ## 这屏要回答的问题
 *
 * 「**我的内容什么时候会离开这台设备？**」—— 答案是两个显式窗口，没有第三个
 * （`SPEC-core-crypto.md` §0.2.5 · D32 · `CLAUDE.md` §7.2）。
 *
 * | 档 | 触发 | 内容 |
 * |---|---|---|
 * | **A 档 · 后台自动** | 用户在设置里预先开启，系统自动触发（AI 分类 / 整理） | **恒为单条**「待分类文本」 |
 * | **B 档 · 用户主动批量** | 用户当场勾选并触发动作 | **≤10 条** + 正文合计 ≤32KB + **逐次确认** + **不记忆授权** |
 *
 * ## 三条硬性规则（§0.2.5.4）都落在这屏的形态里
 *
 * 1. **两档各自独立、默认关闭、都可一键关闭** —— 两个 [ZNoteSwitch]，
 *    对应 `PrivacyStore.aiA` / `aiB` 两个独立的布尔，默认 `false`。
 * 2. **每个开关旁必须写明「发什么 / 什么时候发 / 怎么关」** —— 即每档底部那组
 *    三要素胶囊（`SPEC-screens.md` S17 关键规则）。**不是装饰**：这屏唯一可能被
 *    误读的地方就是「开了以后到底会送出去什么」。
 * 3. **不得承诺「已彻底删除」** —— 所以底部是「**它不能做什么**」警示卡
 *    （D28：设备失窃后无法远程擦除，多端共享全量数据 → 每台设备都有全库解密能力），
 *    而不是任何「已清理 / 已彻底删除」的措辞。
 *
 * ## ⚠️ 本屏只持久化偏好，不做任何出设备行为
 *
 * 真正的 AI 出设备（分类 / 多选整理）属**阶段 D**。所以：
 * - 开关**只写** [PrivacyStore]（本机 SharedPreferences），**不触达任何网络代码**；
 * - 屏上明确写出「出设备行为随阶段 D 生效」，**不假装现在已经在送**；
 * - **敏感数据模式**（按类型标记）同样未落地 → 做成**不可点的占位行**
 *   （与 S13「我的」的未落地行同一处理），**绝不放可点击的假入口**
 *   （点了什么都不发生 = 违反「任何屏都不得是死路」）。
 *
 * 视觉：**D35**（固定色板 + 玻璃面 + 自建字阶 + 自建开关），无 M3 控件。
 */
@Composable
fun PrivacyScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val palette = LocalZNotePalette.current
    // ⚠️ store 只建一次（SharedPreferences 实例缓存在 `getSharedPreferences` 里，
    //    但重建 store 会让 remember 的 state 失去依托）
    val store = remember(context) { PrivacyStore(context) }

    // 开关状态 = 屏内 state + store 双写：store 是落盘真相，state 驱动重组。
    var aiA by remember { mutableStateOf(store.aiA) }
    var aiB by remember { mutableStateOf(store.aiB) }
    // 设计稿 18「窗口时长 5 分钟」—— 本机偏好（1 / 5 / 15 分钟）
    var windowMinutes by remember { mutableStateOf(store.windowMinutes) }
    var showWindowPicker by remember { mutableStateOf(false) }

    GlassBackdrop(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Space.page),
        ) {
            Spacer(Modifier.height(Space.md))

            ZNoteTopBar(title = "隐私与明文窗口", onBack = onBack)

            // 黑白墨稿 18 的副标题
            Text(
                text = "默认全程加密；明文只在你打开时短暂存在",
                style = ZNoteType.BodySmall.copy(fontSize = 12.5.sp, lineHeight = 18.sp),
                color = palette.textSecondary,
            )

            Spacer(Modifier.height(14.dp))

            // 黑白墨稿 18 `.listcard`：两档明文窗口各一行开关（行内只有开关可点）
            ListCard {
                ListRow(
                    label = "A 档 · 后台自动",
                    trailing = {
                        ZNoteSwitch(checked = aiA, onCheckedChange = { next ->
                            aiA = next
                            store.aiA = next
                        })
                    },
                )
                ListRow(
                    label = "B 档 · 用户主动批量",
                    trailing = {
                        ZNoteSwitch(checked = aiB, onCheckedChange = { next ->
                            aiB = next
                            store.aiB = next
                        })
                    },
                    showDivider = true,
                )
                ListRow(
                    label = "窗口时长",
                    meta = PrivacyStore.windowLabel(windowMinutes),
                    chevron = true,
                    showDivider = true,
                    onClick = { showWindowPicker = true },
                )
            }

            Spacer(Modifier.height(Space.md))

            // 正文说明（`.bodytxt`：13.5 / 行高 1.7 / 中灰）
            Note(
                text = buildAnnotatedString {
                    append("A 档：自动分类时")
                    strong("恒为单条", palette)
                    append("「待分类文本」出设备。默认")
                    strong("关闭", palette)
                    append("。\n")
                    append("B 档：当场勾选 ≤10 条、正文合计 ≤32KB、")
                    strong("逐次确认", palette)
                    append("、")
                    strong("不记忆授权", palette)
                    append("。")
                },
            )

            Spacer(Modifier.height(Space.sm))

            // 三要素：发什么 / 何时 / 怎么关（`SPEC-screens.md` S17 关键规则）—— 两档各一组
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Space.xs),
                verticalArrangement = Arrangement.spacedBy(Space.xs),
            ) {
                for (tag in listOf(
                    "A 发什么：1 条文本", "A 何时：打开 App 后台", "A 怎么关：关闭此开关",
                    "B 发什么：≤10 条", "B 何时：每次确认", "B 怎么关：关闭此开关",
                )) {
                    PropChip(text = tag)
                }
            }

            Spacer(Modifier.height(Space.sm))

            Note(
                text = buildAnnotatedString {
                    append("两档")
                    strong("都可一键关闭", palette)
                    append("。敏感类型")
                    strong("不参与 B 档", palette)
                    append("。")
                    append("\n")
                    append("这是明文出设备的")
                    strong("全部", palette)
                    append("窗口 —— 没有第三个。")
                },
            )

            Spacer(Modifier.height(Space.xs))

            // ⚠️ **如实说明当前边界**：开关先落地，出设备行为属阶段 D。
            //    不写这句 = 用户以为一开就会外发（或以为已经在保护他）。
            Note(
                text = buildAnnotatedString {
                    append("开关现在只记住你的偏好 —— ")
                    append("联网功能开放后才会真正生效")
                    append("。")
                },
                color = palette.textTertiary,
            )

            Spacer(Modifier.height(Space.xl))

            // ---------------------------------------------------- 敏感类型
            ListSectionLabel("敏感类型")
            ListCard {
                // ⚠️ **不可点的占位行**（与 S13「我的」的未落地行同一处理）：
                //    敏感数据模式（按类型标记）是整个 S05 的工程（不进 FTS 索引 /
                //    不落明文缓存 / 打开需设备认证）→ **本屏只写说明，不放死按钮**。
                ListRow(
                    label = "敏感数据模式（按类型标记）",
                    meta = "即将推出",
                    modifier = Modifier.alpha(0.55f),
                )
            }

            Spacer(Modifier.height(Space.xl))

            // ---------------------------------------------------- 它不能做什么
            WarningCard()

            Spacer(Modifier.height(Space.xxl))
        }
    }

    // 「窗口时长」选择：1 / 5 / 15 分钟（设计稿 18）
    if (showWindowPicker) {
        ZNoteDialog(
            title = "窗口时长",
            onDismiss = { showWindowPicker = false },
            content = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (m in PrivacyStore.WINDOW_MINUTE_OPTIONS) {
                        val selected = m == windowMinutes
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(percent = 50))
                                .background(if (selected) palette.surfaceSoft else Color.Transparent)
                                .clickable {
                                    windowMinutes = m
                                    store.windowMinutes = m
                                    showWindowPicker = false
                                }
                                .padding(vertical = 10.dp, horizontal = 14.dp),
                        ) {
                            Text(
                                text = PrivacyStore.windowLabel(m),
                                style = ZNoteType.BodySmall.copy(fontSize = 12.sp),
                                color = if (selected) palette.brandCyanInk else palette.textSecondary,
                            )
                        }
                    }
                }
            },
            actions = {
                ZNoteDialogTextAction(text = "取消", onClick = { showWindowPicker = false })
            },
        )
    }
}

/**
 * 一档明文窗口 —— 玻璃卡：标题 + 说明 + 三要素胶囊 + 开关。
 *
 * ⚠️ **整卡不可点**（只有开关可点）：开关是唯一会改状态的控件，
 *    卡本体再挂一个 `clickable` 会让「点文字也能切」→ 误触即外发授权。
 */
@Composable
private fun TierCard(
    title: String,
    desc: AnnotatedString,
    tags: List<String>,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val palette = LocalZNotePalette.current
    GlassSurface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(Radius.card),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Space.lg, vertical = Space.md),
            verticalAlignment = Alignment.Top,
        ) {
            Column(Modifier.weight(1f)) {
                // 原型 `.listrow .t1` = 15px
                Text(
                    text = title,
                    style = ZNoteType.Body.copy(fontSize = 15.sp, lineHeight = 21.sp),
                    color = palette.textPrimary,
                )
                Spacer(Modifier.height(3.dp))
                // 原型 `.listrow .t2` = 12.5px
                Text(
                    text = desc,
                    style = ZNoteType.BodySmall.copy(fontSize = 12.5.sp, lineHeight = 18.sp),
                    color = palette.textSecondary,
                )
                Spacer(Modifier.height(Space.sm))
                // 三要素胶囊（原型 `.tag`）—— `PropChip` 不传 onClick = 只读展示
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(Space.xs),
                    verticalArrangement = Arrangement.spacedBy(Space.xs),
                ) {
                    for (tag in tags) {
                        PropChip(text = tag)
                    }
                }
            }
            Spacer(Modifier.width(Space.md))
            ZNoteSwitch(checked = checked, onCheckedChange = onCheckedChange)
        }
    }
}

/**
 * 说明文字 —— 原型 S17 的正文说明段（无卡片底，12.5px / 行高 1.7）。
 */
@Composable
private fun Note(
    text: AnnotatedString,
    modifier: Modifier = Modifier,
    color: Color? = null,
) {
    val palette = LocalZNotePalette.current
    Text(
        text = text,
        style = ZNoteType.BodySmall.copy(fontSize = 12.5.sp, lineHeight = 21.sp),
        color = color ?: palette.textSecondary,
        modifier = modifier,
    )
}

/**
 * 「它不能做什么」警示卡 —— **照原型 S17 的文案一字不改**（D28 / `SPEC-core-crypto.md` §0.2）。
 *
 * ⚠️ 这张卡的作用是**挡住一句不该说的话**：多端共享全量数据 → 每台设备都有全库解密能力
 *    → 设备物理失窃后无法远程擦除。所以 UI 里**不得承诺「已彻底删除」**。
 *    以后任何「删除成功 / 已彻底清理」的措辞都要回头核对这张卡。
 */
@Composable
private fun WarningCard() {
    val palette = LocalZNotePalette.current
    GlassSurface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(Radius.card),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(Space.lg),
        ) {
            Text(
                text = "它不能做什么",
                style = ZNoteType.Subtitle,
                color = palette.textPrimary,
            )
            Spacer(Modifier.height(Space.sm))
            Note(
                text = buildAnnotatedString {
                    append("设备物理失窃后")
                    strong("无法远程擦除", palette)
                    append(" —— 多端共享全量数据，每台设备都有全库解密能力。")
                },
            )
            Spacer(Modifier.height(Space.xs))
            Note(
                text = buildAnnotatedString {
                    // ⚠️ V2.123：原句是**写给开发者的设计备忘**（「所以 UI 里不得承诺
                    //    「已彻底删除」。」）—— 直接印在用户屏上（2026-12-24 走查 ·
                    //    高级用户小问题 15：「这是设计备忘，不是给我看的句子」）。
                    //    改成对用户说的话，原意（不承诺已彻底删除）不变。
                    append("所以这里不会向你承诺")
                    strong("「已彻底删除」", palette)
                    append(" —— 可见期内仍可恢复。")
                },
            )
        }
    }
}

/** 加粗强调（正文色）—— 原型 `<b>` 的等价物。 */
private fun AnnotatedString.Builder.strong(
    text: String,
    palette: ZNotePalette,
) {
    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = palette.textPrimary)) {
        append(text)
    }
}
