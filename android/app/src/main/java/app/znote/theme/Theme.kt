package app.znote.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

/**
 * 当前主题的色板 —— 组件层读它，不直接读 `ZNoteColor`。
 *
 * 取值来自 `ZNoteTheme` 里注入的 `DarkPalette` / `LightPalette`。
 */
val LocalZNotePalette = staticCompositionLocalOf { DarkPalette }

/**
 * 主题模式 —— **深浅两套都要能选**（D35.5：浅色版不是反色，是另一套材质）。
 */
enum class ThemeMode(val label: String) {
    /** 跟随系统。 */
    SYSTEM("跟随系统"),

    /** 强制深色（玻璃材质的主场）。 */
    DARK("深色"),

    /** 强制浅色。 */
    LIGHT("浅色"),
}

/**
 * 主题偏好的持久化。
 *
 * 存在 `SharedPreferences`（应用私有目录）—— 不是敏感数据，不涉及加密。
 */
class ThemeStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** 当前模式。默认跟随系统。 */
    var mode: ThemeMode
        get() = runCatching {
            ThemeMode.valueOf(prefs.getString(KEY_MODE, null) ?: ThemeMode.SYSTEM.name)
        }.getOrDefault(ThemeMode.SYSTEM)
        set(value) = prefs.edit().putString(KEY_MODE, value.name).apply()

    private companion object {
        const val PREFS_NAME = "znote_theme"
        const val KEY_MODE = "mode"
    }
}

/**
 * 应用主题 —— **D35：固定品牌色板 + 自建字阶**。
 *
 * **决策依据**：D35（见 `docs/DESIGN-decisions.md`）。要点复述：
 *
 * - **放弃 Material You 动态取色** —— 动态取色把整个界面染成壁纸色，
 *   **背后就没有可折射的内容了**，玻璃材质会退化成"一片带壁纸色的模糊糊"。
 *   动态取色是给界面染色，玻璃是让界面透出背后，方向相反。
 * - **固定色板，深浅两套** —— 浅色版不是反色，约一半 token 语义方向翻转
 *   （亮边 → 暗边、强调色整体加深）。
 * - **自建字阶** —— 衬线 Display / Title + 无衬线 Body + 全大写 Label + 等宽 Numeral。
 * - **交互模型仍是 M3**（D30 保留的部分）—— 手势、导航语义、返回行为不变。
 *
 * `MaterialTheme` 仍然存在，但**只作为 M3 组件的宿主**：
 * 它的 `colorScheme` 由固定色板构造（**不是动态取色**），`typography` 映射自建字阶。
 * 自建组件读 `LocalZNotePalette`。
 *
 * @param themeMode 深浅形态。默认跟随系统；可在设置里强制深色 / 浅色。
 * @param motionLevel 动效档位（设计稿 09 · SPEC-ui §3.6）—— 经 [LocalMotionLevel] 下发。
 */
@Composable
fun ZNoteTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    motionLevel: MotionLevel = MotionLevel.FULL,
    content: @Composable () -> Unit,
) {
    // 深浅两套**都是完整实现**（D35.5：浅色不是反色，约一半 token 语义方向翻转）
    val dark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
    }
    val palette = if (dark) DarkPalette else LightPalette
    // 【V2.82】系统栏图标深浅跟随 App 主题 —— 平台主题写死 Material.Light（没有 values-night），
    //   Android 15+ 强制 edge-to-edge 后状态栏透明、图标仍是「浅色主题的白图标」
    //   → 浅色模式下白字浮在近白舞台（#FBF9F5）上 = 看着像被白色盖住了。这里按 dark 切。
    SystemBarsAppearance(dark = dark)
    CompositionLocalProvider(
        LocalZNotePalette provides palette,
        LocalMotionLevel provides motionLevel,
    ) {
        MaterialTheme(
            colorScheme = palette.toM3Scheme(dark = dark),
            typography = palette.toM3Typography(),
            content = content,
        )
    }
}

/** 从 ComposeView 的 context（可能是 ContextWrapper 链）里找 Activity。 */
private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * 系统栏（状态栏 / 导航栏）图标的明暗 —— 跟 App 的 `dark` 同步。
 *
 * ⚠️ 命名反直觉：`isAppearanceLightStatusBars = true` 表示「**浅色底** → 深色图标」。
 * 放在 [SideEffect] 里：每次重组（切换主题）重设一次；预览（isInEditMode）跳过。
 */
@Composable
private fun SystemBarsAppearance(dark: Boolean) {
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = view.context.findActivity()?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
}

/**
 * 固定色板 → M3 `ColorScheme`。
 *
 * **只为了让仍在用 M3 组件的界面不至于塌掉**；自建组件一律读 `LocalZNotePalette`。
 * `surfaceTint` 置为透明 —— M3 默认会用 `primary` 给表面染色，那正是 D35 要避免的。
 */
private fun ZNotePalette.toM3Scheme(dark: Boolean): ColorScheme = if (dark) {
    darkColorScheme(
        primary = brandCyan,
        onPrimary = brandOnCyan,
        primaryContainer = brandCyanWash3,
        onPrimaryContainer = brandCyanInk,
        secondary = brandCyan,
        onSecondary = brandOnCyan,
        secondaryContainer = brandCyanWash3,
        onSecondaryContainer = brandCyanInk,
        tertiary = brandGreen,
        onTertiary = brandOnAmber,
        background = surfaceBase,
        onBackground = textPrimary,
        surface = surfaceBase,
        onSurface = textPrimary,
        surfaceVariant = surfaceRaiseStrong,
        onSurfaceVariant = textSecondary,
        surfaceTint = Color.Transparent,
        outline = edgePill,
        outlineVariant = glassHair,
        error = brandDanger,
        onError = brandOnAmber,
        scrim = overlayScrim,
    )
} else {
    lightColorScheme(
        primary = brandCyan,
        onPrimary = brandOnCyan,
        primaryContainer = brandCyanWash3,
        onPrimaryContainer = brandCyanInk,
        secondary = brandCyan,
        onSecondary = brandOnCyan,
        secondaryContainer = brandCyanWash3,
        onSecondaryContainer = brandCyanInk,
        tertiary = brandGreen,
        onTertiary = brandOnAmber,
        background = surfaceBase,
        onBackground = textPrimary,
        surface = surfaceBase,
        onSurface = textPrimary,
        surfaceVariant = surfaceRaiseStrong,
        onSurfaceVariant = textSecondary,
        surfaceTint = Color.Transparent,
        outline = edgePill,
        outlineVariant = glassHair,
        error = brandDanger,
        onError = brandOnAmber,
        scrim = overlayScrim,
    )
}

/** 自建字阶 → M3 `Typography` 槽位映射（供仍在用 M3 组件的界面使用）。 */
private fun ZNotePalette.toM3Typography(): Typography = Typography(
    displayLarge = ZNoteType.Display,
    displayMedium = ZNoteType.Display,
    displaySmall = ZNoteType.Display,
    headlineLarge = ZNoteType.Title,
    headlineMedium = ZNoteType.Title,
    headlineSmall = ZNoteType.Title,
    titleLarge = ZNoteType.Title,
    titleMedium = ZNoteType.Title,
    titleSmall = ZNoteType.Label,
    bodyLarge = ZNoteType.Body,
    bodyMedium = ZNoteType.Body,
    bodySmall = ZNoteType.Body,
    labelLarge = ZNoteType.Label,
    labelMedium = ZNoteType.Label,
    labelSmall = ZNoteType.Label,
)

/**
 * 状态色 —— **D35：颜色全部固定**，不再有"随壁纸变"的一类。
 *
 * | 状态 | 取色 | 理由 |
 * |---|---|---|
 * | `inbox` 收集箱 | `textTertiary` | 未处理 → 弱 |
 * | `open` 进行中 | `brandCyan` | **当前活跃** → 次强调色 |
 * | `done` 完成 | `brandGreen` | **状态是语义不是品牌** —— 不能因为壁纸是红的，"完成"就变红 |
 *
 * "完成"用固定的绿，是这套配色里**唯一必须钉死的语义**（D30.4 保留，D35 沿用）。
 */
@Composable
fun statusColorOf(status: String): Color {
    val p = LocalZNotePalette.current
    return when (status) {
        "inbox" -> p.textTertiary
        "open" -> p.brandCyan
        "done" -> p.brandGreen
        else -> p.textTertiary
    }
}
