package app.znote.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

/**
 * 应用主题 —— **Material Design 3 + Material You 动态取色**。
 *
 * **决策依据**：D30（见 `docs/DESIGN-decisions.md`）。要点复述：
 *
 * - **全面采用 M3 视觉规范** —— 色调层（tonal elevation）、形状层级、Roboto 字体、
 *   官方图标集，全部用官方的。自建视觉语言的维护成本在**个人自用工具**里是纯支出
 *   （不上架 → 不存在"品牌辨识度"这个收益项）。
 * - **动态取色默认开启** —— `minSdk = 31`（Android 12）意味着**全部设备都支持**，
 *   因此不需要做 fallback 配色。
 * - **深浅色跟随系统**，且动态色下会跟随壁纸色调。
 *
 * @param dynamicColor 是否跟随壁纸取色。默认开启；仅在需要固定品牌色时关闭。
 */
@Composable
fun ZNoteTheme(
    dynamicColor: Boolean = true,
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colorScheme = when {
        // `minSdk = 31` 已保证 Android 12+，此处判断是显式表达该能力的平台要求
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> darkColorScheme()
        else -> lightColorScheme()
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography(), // M3 默认（Roboto）
        shapes = Shapes(), // M3 默认形状层级
        content = content,
    )
}
