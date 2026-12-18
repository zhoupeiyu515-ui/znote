package app.znote.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.znote.BuildConfig
import app.znote.capture.CaptureEntries
import app.znote.data.NoteStore
import app.znote.theme.Dock
import app.znote.theme.GlassBackdrop
import app.znote.theme.GlassStrip
import app.znote.theme.Masthead
import app.znote.theme.SectionLabel
import app.znote.theme.Space
import app.znote.theme.ThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 我的 —— 底栏一级页，设置与数据的**唯一收口**。
 *
 * 分四组（评审确认为真问题：「我的」入口发散、需要分组）：
 * **捕获**（6 个入口的状态）· **数据**（回收站 / 导出）· **偏好**（外观）· **关于**（版本 / 更新）。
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
    modifier: Modifier = Modifier,
) {
    var showAppearance by remember { mutableStateOf(false) }
    val context = LocalContext.current
    // 状态摘要需要真实检测（不猜）—— 用 LifecycleEventEffect 在返回本屏时刷新
    var captureReady by remember {
        mutableStateOf(CaptureEntries.readyCount(CaptureEntries.detect(context)))
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        captureReady = CaptureEntries.readyCount(CaptureEntries.detect(context))
    }

    // ⚠️ **类型数是真实读出来的**（类型是数据 → 数量会变，不能写死）。
    //    在 IO 线程读，不在组合期查库。
    var typeCount by remember { mutableStateOf(0) }
    LaunchedEffect(store) {
        typeCount = withContext(Dispatchers.IO) { store.allTypesForExport().size }
    }

    GlassBackdrop(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Space.lg)
                .padding(bottom = Dock.height + Dock.bottomMargin + Space.md),
        ) {
            Spacer(Modifier.height(Space.md))

            Masthead(title = "我的", subtitle = "设置与数据", index = "04 / 04")

            Spacer(Modifier.height(Space.lg))

            SectionLabel(text = "捕获", modifier = Modifier.padding(bottom = Space.xs))
            GlassStrip(
                title = "捕获入口",
                // 摘要用真实检测结果（UNKNOWN 不计入，不虚报）
                meta = "6 个入口 · 已就绪 $captureReady 个",
                onClick = onOpenCapture,
            )

            Spacer(Modifier.height(Space.xl))

            SectionLabel(text = "数据", modifier = Modifier.padding(bottom = Space.xs))
            // ⚠️ **类型管理入口**（`SPEC-screens.md:324`：S09 的入口 = S13 我的 → 类型管理）
            GlassStrip(
                title = "类型管理",
                // ⚠️ **摘要用真实类型数**（不写死）—— 类型是数据，数量会变。
                meta = "$typeCount 个类型 · 改属性不需发版",
                onClick = onOpenTypes,
            )
            Spacer(Modifier.height(Space.sm))
            GlassStrip(
                title = "回收站",
                meta = "已删除条目，可恢复",
                onClick = onOpenTrash,
            )
            Spacer(Modifier.height(Space.sm))
            GlassStrip(
                title = "导出",
                meta = "Markdown / JSON",
                onClick = onOpenExport,
            )

            Spacer(Modifier.height(Space.xl))

            SectionLabel(text = "偏好", modifier = Modifier.padding(bottom = Space.xs))
            GlassStrip(
                title = "外观",
                meta = themeMode.label,
                onClick = { showAppearance = true },
            )

            Spacer(Modifier.height(Space.xl))

            SectionLabel(text = "关于", modifier = Modifier.padding(bottom = Space.xs))
            GlassStrip(
                title = "关于与更新",
                meta = "版本 ${BuildConfig.VERSION_NAME}",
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
