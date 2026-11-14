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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.znote.BuildConfig
import app.znote.theme.Dock
import app.znote.theme.GlassBackdrop
import app.znote.theme.GlassStrip
import app.znote.theme.Masthead
import app.znote.theme.SectionLabel
import app.znote.theme.Space
import app.znote.theme.ThemeMode

/**
 * 我的 —— 底栏一级页，设置与数据的**唯一收口**。
 *
 * 分三组（评审确认为真问题：「我的」入口发散、需要分组）：
 * **数据**（回收站 / 导出）· **偏好**（外观）· **关于**（版本 / 更新）。
 */
@Composable
fun MeScreen(
    themeMode: ThemeMode,
    onThemeModeChange: (ThemeMode) -> Unit,
    onOpenTrash: () -> Unit,
    onOpenExport: () -> Unit,
    onOpenAbout: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showAppearance by remember { mutableStateOf(false) }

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

            SectionLabel(text = "数据", modifier = Modifier.padding(bottom = Space.xs))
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
