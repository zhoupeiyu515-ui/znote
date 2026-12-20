package app.znote.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.znote.BuildConfig
import app.znote.capture.CaptureEntries
import app.znote.data.DEFAULT_TRASH_VISIBLE_DAYS
import app.znote.data.NoteStore
import app.znote.data.PrivacyStore
import app.znote.theme.Dock
import app.znote.theme.GlassBackdrop
import app.znote.theme.GlassStrip
import app.znote.theme.GlassSurface
import app.znote.theme.LocalZNotePalette
import app.znote.theme.Masthead
import app.znote.theme.Radius
import app.znote.theme.SectionLabel
import app.znote.theme.Space
import app.znote.theme.ThemeMode
import app.znote.theme.ZNoteType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 我的（S13）—— 底栏一级页，设置与数据的**唯一收口**。
 *
 * ## 形态（原型 `SCREENS.settings` · D44 重规划）
 *
 * ```
 * 刊头      「我的」（副标已删 — 产品定位搬进身份卡；V2.62 起眉标/编号已去）
 * 身份卡    本地优先 · 单人 · 无账号 / 端到端加密
 * 段标      捕获 → 捕获入口
 * 段标      数据 → 类型管理 / 回收站 / 导出 / 存储管理
 * 段标      系统 → 外观与动效 / 唤醒与提醒 / 隐私与明文窗口 / 同步与加密 / 关于与更新
 * ```
 *
 * ⚠️ **还没落地的 3 行**（存储管理 / 唤醒与提醒 / 同步与加密）
 *    V2.68：从「可点 → Snackbar『尚未落地（Sxx）』」改为**不可点的占位行**
 *    （meta 写「即将推出」、无 chevron）—— 多角色体验里新手点了 4 个都弹一句
 *    `尚未落地（S26）` 的技术提示，像坏了的按钮。
 *    ⚠️ **S17 隐私与明文窗口已于 V2.73 落地** → 从占位行改为**可点行**
 *    （meta = 两档开关摘要 `PrivacyStore.summary`）。
 *    V2.76：这 3 行**视觉降权**（`PLACEHOLDER_ROW_ALPHA`）—— 与真实入口同款玻璃条时
 *    会被当成可点入口（走查反馈「像坏了」）。
 */
@Composable
fun MeScreen(
    store: NoteStore,
    themeMode: ThemeMode,
    onThemeModeChange: (ThemeMode) -> Unit,
    onOpenTrash: () -> Unit,
    onOpenExport: () -> Unit,
    onOpenAbout: () -> Unit,
    onOpenCapture: () -> Unit,
    /** S09 类型管理（`SPEC-screens.md:324`：S09 的入口 = S13 我的 → 类型管理）。 */
    onOpenTypes: () -> Unit,
    /** S17 隐私与明文窗口（两档明文开关 · D32）。 */
    onOpenPrivacy: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showAppearance by remember { mutableStateOf(false) }
    val palette = LocalZNotePalette.current
    val context = LocalContext.current
    // 状态摘要需要真实检测（不猜）—— 用 LifecycleEventEffect 在返回本屏时刷新
    var captureReady by remember {
        mutableStateOf(CaptureEntries.readyCount(CaptureEntries.detect(context)))
    }
    // ⚠️ **两档明文开关的摘要也要在返回本屏时刷新** —— 用户多半是「进 S17 拨开关 → 返回」，
    //    只在组合期读一次的话，回到「我的」看到的还是旧摘要（看起来像开关没生效）。
    val privacyStore = remember(context) { PrivacyStore(context) }
    var privacySummary by remember {
        mutableStateOf(PrivacyStore.summary(privacyStore.aiA, privacyStore.aiB))
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        captureReady = CaptureEntries.readyCount(CaptureEntries.detect(context))
        privacySummary = PrivacyStore.summary(privacyStore.aiA, privacyStore.aiB)
    }

    // ⚠️ **类型数 / 回收站数都是真实读出来的**（数据会变，不能写死）。
    //    在 IO 线程读，不在组合期查库。
    var typeCount by remember { mutableStateOf(0) }
    var trashCount by remember { mutableStateOf(0) }
    LaunchedEffect(store) {
        val (types, trash) = withContext(Dispatchers.IO) {
            store.allTypesForExport().size to
                store.trash(DEFAULT_TRASH_VISIBLE_DAYS).blocks.size
        }
        typeCount = types
        trashCount = trash
    }

    GlassBackdrop(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Space.lg)
                .padding(bottom = Dock.height + Dock.bottomMargin + Space.md),
        ) {
            Spacer(Modifier.height(Space.md))

            // 原型 `.mast`：h1「我的」（D44：副标整行删掉 → 身份卡承载）
            // V2.62：与今日屏同款 —— 眉标 + 编号已去掉
            Masthead(title = "我的")

            // ---- 身份卡（D44）：单张玻璃卡，不是多行 ----
            Spacer(Modifier.height(Space.sm))
            GlassSurface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(Radius.card),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Space.lg, vertical = Space.md),
                ) {
                    Text(
                        text = "本地优先 · 单人 · 无账号",
                        style = ZNoteType.Body.copy(fontSize = 15.sp, lineHeight = 22.sp),
                        color = palette.textPrimary,
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = "端到端加密",
                        style = ZNoteType.BodySmall.copy(fontSize = 12.5.sp, lineHeight = 18.sp),
                        color = palette.textSecondary,
                    )
                }
            }

            // ---- 捕获 ----
            SectionLabel("捕获", modifier = Modifier.padding(top = Space.xl, bottom = Space.sm))
            GlassStrip(
                title = "捕获入口",
                meta = "已启用 $captureReady / 6",
                chevron = true,
                onClick = onOpenCapture,
            )

            // ---- 数据 ----
            SectionLabel("数据", modifier = Modifier.padding(top = Space.xl, bottom = Space.sm))
            GlassStrip(
                title = "类型管理",
                meta = "$typeCount 个类型 · 改属性不需发版",
                chevron = true,
                onClick = onOpenTypes,
            )
            Spacer(Modifier.height(Space.sm))
            GlassStrip(
                title = "回收站",
                meta = "$trashCount 条待清理",
                chevron = true,
                onClick = onOpenTrash,
            )
            Spacer(Modifier.height(Space.sm))
            GlassStrip(
                title = "导出",
                meta = "JSON 双向 · Markdown 单向",
                chevron = true,
                onClick = onOpenExport,
            )
            Spacer(Modifier.height(Space.sm))
            // V2.68：未落地的 3 行 = 不可点的占位（meta 标「即将推出」，无 chevron）
            //        —— 原来可点 → 弹 Snackbar「尚未落地（S26）」的技术提示（新手反馈像坏按钮）
            //        ⚠️ V2.73 起 S17 隐私与明文窗口已落地 → 不在占位行之列（见下方「系统」段）
            // V2.76：占位行**视觉降权**（alpha 0.55）—— 它们仍与真实入口同款玻璃条，
            //        走查里被当成可点的入口（点了没反应 = 「像坏了」）→ 弱化后一眼看得出是未开放的。
            GlassStrip(
                title = "存储管理",
                meta = "应用占用 · 可清理缓存 · 即将推出",
                modifier = Modifier.alpha(PLACEHOLDER_ROW_ALPHA),
            )

            // ---- 系统 ----
            SectionLabel("系统", modifier = Modifier.padding(top = Space.xl, bottom = Space.sm))
            GlassStrip(
                title = "外观与动效",
                meta = themeMode.label,
                chevron = true,
                onClick = { showAppearance = true },
            )
            Spacer(Modifier.height(Space.sm))
            GlassStrip(
                title = "唤醒与提醒",
                meta = "即将推出",
                modifier = Modifier.alpha(PLACEHOLDER_ROW_ALPHA),
            )
            Spacer(Modifier.height(Space.sm))
            // V2.73：S17 落地 → 从「即将推出」占位行改为可点行；meta = 两档开关摘要
            GlassStrip(
                title = "隐私与明文窗口",
                meta = privacySummary,
                chevron = true,
                onClick = onOpenPrivacy,
            )
            Spacer(Modifier.height(Space.sm))
            GlassStrip(
                title = "同步与加密",
                meta = "即将推出",
                modifier = Modifier.alpha(PLACEHOLDER_ROW_ALPHA),
            )
            Spacer(Modifier.height(Space.sm))
            GlassStrip(
                title = "关于与更新",
                meta = "版本 ${BuildConfig.VERSION_NAME}",
                chevron = true,
                onClick = onOpenAbout,
            )

            Spacer(Modifier.height(Space.xxl))
        }
    }

    // V2.67：AnimatedDialogHost 包一层 → 淡入淡出
    AnimatedDialogHost(state = if (showAppearance) Unit else null) { _ ->
        AppearanceDialog(
            current = themeMode,
            onSelect = onThemeModeChange,
            onDismiss = { showAppearance = false },
        )
    }
}

/**
 * 「即将推出」占位行的**视觉降权**系数（V2.76）。
 *
 * ⚠️ 只调**整体透明度**（不改色 token）—— 文字与玻璃底一起变淡才读作「未开放」；
 *    单独把字改灰会与弱化色阶（`textTertiary`）抢语义。占位行仍是**不可点**的
 *    （`SPEC-screens.md` 硬性要求 #5：不放可点击的假入口）。
 */
private const val PLACEHOLDER_ROW_ALPHA = 0.55f
