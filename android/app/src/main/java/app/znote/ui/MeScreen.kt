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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.znote.BuildConfig
import app.znote.capture.CaptureEntries
import app.znote.data.DEFAULT_TRASH_VISIBLE_DAYS
import app.znote.data.NoteStore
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
 * 刊头      Z-NOTE / ME 04 / 04 + 「我的」（副标已删 — 产品定位搬进身份卡）
 * 身份卡    本地优先 · 单人 · 无账号 / 端到端加密
 * 段标      捕获 → 捕获入口
 * 段标      数据 → 类型管理 / 回收站 / 导出 / 存储管理
 * 段标      系统 → 外观与动效 / 唤醒与提醒 / 隐私与明文窗口 / 同步与加密 / 关于与更新
 * ```
 *
 * ⚠️ **9 行的内容一字不改**（原型 D44 明文）：行名与状态摘要照原型写；
 *    还没落地的屏（存储管理 / 唤醒与提醒 / 隐私与明文窗口 / 同步与加密）
 *    **不藏起来、不做死按钮** —— 点击用 Snackbar 明说「尚未落地」。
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
    snackbar: SnackbarController,
    modifier: Modifier = Modifier,
) {
    var showAppearance by remember { mutableStateOf(false) }
    val palette = LocalZNotePalette.current
    val context = LocalContext.current
    // 状态摘要需要真实检测（不猜）—— 用 LifecycleEventEffect 在返回本屏时刷新
    var captureReady by remember {
        mutableStateOf(CaptureEntries.readyCount(CaptureEntries.detect(context)))
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        captureReady = CaptureEntries.readyCount(CaptureEntries.detect(context))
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

            // 原型 `.mast`：眉标 + h1「我的」（D44：副标整行删掉 → 身份卡承载）
            Masthead(kicker = "Z-NOTE / ME", title = "我的", index = "04 / 04")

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
                meta = "Markdown / JSON · 单向",
                chevron = true,
                onClick = onOpenExport,
            )
            Spacer(Modifier.height(Space.sm))
            GlassStrip(
                title = "存储管理",
                meta = "应用占用 · 可清理缓存",
                chevron = true,
                onClick = { snackbar.show("存储管理尚未落地（S26）") },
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
                meta = "本地唤醒开 · 云端唤醒关",
                chevron = true,
                onClick = { snackbar.show("唤醒与提醒尚未落地（S15）") },
            )
            Spacer(Modifier.height(Space.sm))
            GlassStrip(
                title = "隐私与明文窗口",
                meta = "A 档关 · B 档关",
                chevron = true,
                onClick = { snackbar.show("隐私与明文窗口尚未落地（S17）") },
            )
            Spacer(Modifier.height(Space.sm))
            GlassStrip(
                title = "同步与加密",
                meta = "阶段 C 启用",
                chevron = true,
                onClick = { snackbar.show("同步与加密尚未落地（S19）") },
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

    if (showAppearance) {
        AppearanceDialog(
            current = themeMode,
            onSelect = onThemeModeChange,
            onDismiss = { showAppearance = false },
        )
    }
}
