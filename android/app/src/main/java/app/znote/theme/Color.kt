package app.znote.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/**
 * 固定色板 —— **D35：放弃 Material You 动态取色**。
 *
 * 每个 token 都有**深浅两套值**：浅色版不是反色，约一半 token 语义方向翻转
 * （亮边 -> 暗边、白填充 -> 暗填充、强调色整体加深）—— 详见
 * `docs/DESIGN-decisions.md` D35.5。
 *
 * **本文件由 `tools/gen_color_kt.py` 从 `docs/design-tokens.json` 生成**
 * （跨端唯一数据源）。改色值请改 JSON 后重新生成，**不要手改这里**；
 * `core-cli/tests/tokens.rs` 会断言两处一致。
 *
 * 命名规则：`Brand.Amber` -> 深色 `BrandAmber` / 浅色 `BrandAmberLight`。
 */
object ZNoteColor {
    // ---- 品牌色板 ----
    /** Brand.Amber · 深色形态。 */
    val BrandAmber = Color(0xFFB5B0A3)
    /** Brand.Amber · 浅色形态。 */
    val BrandAmberLight = Color(0xFF615D54)
    /** Brand.Cyan · 深色形态。 */
    val BrandCyan = Color(0xFFF2EFE6)
    /** Brand.Cyan · 浅色形态。 */
    val BrandCyanLight = Color(0xFF1A1915)
    /** Brand.Green · 深色形态。 */
    val BrandGreen = Color(0xFFC9C4B5)
    /** Brand.Green · 浅色形态。 */
    val BrandGreenLight = Color(0xFF615D54)
    /** Brand.Danger · 深色形态。 */
    val BrandDanger = Color(0xFFE8806A)
    /** Brand.Danger · 浅色形态。 */
    val BrandDangerLight = Color(0xFFAD3B28)
    /** Brand.AmberFillTop · 深色形态。 */
    val BrandAmberFillTop = Color(0xFF3B362E)
    /** Brand.AmberFillTop · 浅色形态。 */
    val BrandAmberFillTopLight = Color(0xFF2E2B25)
    /** Brand.AmberFillBottom · 深色形态。 */
    val BrandAmberFillBottom = Color(0xFF2A2722)
    /** Brand.AmberFillBottom · 浅色形态。 */
    val BrandAmberFillBottomLight = Color(0xFF1A1915)
    /** Brand.OnAmber · 深色形态。 */
    val BrandOnAmber = Color(0xFFF2EFE6)
    /** Brand.OnAmber · 浅色形态。 */
    val BrandOnAmberLight = Color(0xFFFFFFFF)
    /** Brand.AmberInk · 深色形态。 */
    val BrandAmberInk = Color(0xFFB5B0A3)
    /** Brand.AmberInk · 浅色形态。 */
    val BrandAmberInkLight = Color(0xFF6A665C)
    /** Brand.CyanInk · 深色形态。 */
    val BrandCyanInk = Color(0xFFF2EFE6)
    /** Brand.CyanInk · 浅色形态。 */
    val BrandCyanInkLight = Color(0xFF1A1915)
    /** Brand.OnCyan · 深色形态。 */
    val BrandOnCyan = Color(0xFF1A1915)
    /** Brand.OnCyan · 浅色形态。 */
    val BrandOnCyanLight = Color(0xFFFFFFFF)
    /** Brand.CyanWash1 · 深色形态。 */
    val BrandCyanWash1 = Color(0x0AF2EFE6)
    /** Brand.CyanWash1 · 浅色形态。 */
    val BrandCyanWash1Light = Color(0x0A1A1915)
    /** Brand.CyanWash2 · 深色形态。 */
    val BrandCyanWash2 = Color(0x12F2EFE6)
    /** Brand.CyanWash2 · 浅色形态。 */
    val BrandCyanWash2Light = Color(0x121A1915)
    /** Brand.CyanWash3 · 深色形态。 */
    val BrandCyanWash3 = Color(0x18F2EFE6)
    /** Brand.CyanWash3 · 浅色形态。 */
    val BrandCyanWash3Light = Color(0x181A1915)
    /** Brand.CyanWash4 · 深色形态。 */
    val BrandCyanWash4 = Color(0x1FF2EFE6)
    /** Brand.CyanWash4 · 浅色形态。 */
    val BrandCyanWash4Light = Color(0x1F1A1915)
    /** Brand.CyanWash5 · 深色形态。 */
    val BrandCyanWash5 = Color(0x26F2EFE6)
    /** Brand.CyanWash5 · 浅色形态。 */
    val BrandCyanWash5Light = Color(0x261A1915)
    /** Brand.CyanSwatch · 深色形态。 */
    val BrandCyanSwatch = Color(0x59F2EFE6)
    /** Brand.CyanSwatch · 浅色形态。 */
    val BrandCyanSwatchLight = Color(0x4C1A1915)
    /** Brand.CyanEdge1 · 深色形态。 */
    val BrandCyanEdge1 = Color(0x73F2EFE6)
    /** Brand.CyanEdge1 · 浅色形态。 */
    val BrandCyanEdge1Light = Color(0x731A1915)
    /** Brand.CyanEdge2 · 深色形态。 */
    val BrandCyanEdge2 = Color(0x80F2EFE6)
    /** Brand.CyanEdge2 · 浅色形态。 */
    val BrandCyanEdge2Light = Color(0x801A1915)
    /** Brand.CyanEdge3 · 深色形态。 */
    val BrandCyanEdge3 = Color(0x8CF2EFE6)
    /** Brand.CyanEdge3 · 浅色形态。 */
    val BrandCyanEdge3Light = Color(0x8C1A1915)
    /** Brand.AmberWash · 深色形态。 */
    val BrandAmberWash = Color(0x29B5B0A3)
    /** Brand.AmberWash · 浅色形态。 */
    val BrandAmberWashLight = Color(0x216A665C)
    /** Brand.AmberGlow · 深色形态。 */
    val BrandAmberGlow = Color(0x2EB5B0A3)
    /** Brand.AmberGlow · 浅色形态。 */
    val BrandAmberGlowLight = Color(0x2E6A665C)

    // ---- 表面 ----
    /** Surface.Base · 深色形态。 */
    val SurfaceBase = Color(0xFF16150F)
    /** Surface.Base · 浅色形态。 */
    val SurfaceBaseLight = Color(0xFFF5F1E8)
    /** Surface.Raise · 深色形态。 */
    val SurfaceRaise = Color(0xFF24221B)
    /** Surface.Raise · 浅色形态。 */
    val SurfaceRaiseLight = Color(0xFFFFFFFF)
    /** Surface.RaiseStrong · 深色形态。 */
    val SurfaceRaiseStrong = Color(0xFF2C2921)
    /** Surface.RaiseStrong · 浅色形态。 */
    val SurfaceRaiseStrongLight = Color(0xFFFFFFFF)
    /** Surface.Soft · 深色形态。 */
    val SurfaceSoft = Color(0xFF33302A)
    /** Surface.Soft · 浅色形态。 */
    val SurfaceSoftLight = Color(0xFFE8E3D6)
    /** Surface.Tint · 深色形态。 */
    val SurfaceTint = Color(0xFF2E2B24)
    /** Surface.Tint · 浅色形态。 */
    val SurfaceTintLight = Color(0xFFEFEBDF)
    /** Surface.Line · 深色形态。 */
    val SurfaceLine = Color(0x1AF2EFE6)
    /** Surface.Line · 浅色形态。 */
    val SurfaceLineLight = Color(0xFFEDE9DE)

    // ---- 文字 ----
    /** Text.Primary · 深色形态。 */
    val TextPrimary = Color(0xFFF2EFE6)
    /** Text.Primary · 浅色形态。 */
    val TextPrimaryLight = Color(0xFF1A1915)
    /** Text.Secondary · 深色形态。 */
    val TextSecondary = Color(0xFFB5B0A3)
    /** Text.Secondary · 浅色形态。 */
    val TextSecondaryLight = Color(0xFF6A665C)
    /** Text.Tertiary · 深色形态。 */
    val TextTertiary = Color(0xFF8B877C)
    /** Text.Tertiary · 浅色形态。 */
    val TextTertiaryLight = Color(0xFF7E7A6E)
    /** Text.Strong · 深色形态。 */
    val TextStrong = Color(0xFFFFFFFF)
    /** Text.Strong · 浅色形态。 */
    val TextStrongLight = Color(0xFF1A1915)
    /** Text.Flow · 深色形态。 */
    val TextFlow = Color(0xFAF2EFE6)
    /** Text.Flow · 浅色形态。 */
    val TextFlowLight = Color(0xE01A1915)

    // ---- 玻璃材质 ----
    /** Glass.Line · 深色形态。 */
    val GlassLine = Color(0x24F2EFE6)
    /** Glass.Line · 浅色形态。 */
    val GlassLineLight = Color(0x211A1915)
    /** Glass.Top · 深色形态。 */
    val GlassTop = Color(0x66FFFFFF)
    /** Glass.Top · 浅色形态。 */
    val GlassTopLight = Color(0xEBFFFFFF)
    /** Glass.Bottom · 深色形态。 */
    val GlassBottom = Color(0x0DFFFFFF)
    /** Glass.Bottom · 浅色形态。 */
    val GlassBottomLight = Color(0x0F1A1915)
    /** Glass.Hair · 深色形态。 */
    val GlassHair = Color(0x17F2EFE6)
    /** Glass.Hair · 浅色形态。 */
    val GlassHairLight = Color(0x1A1A1915)
    /** Glass.HairStrong · 深色形态。 */
    val GlassHairStrong = Color(0x29F2EFE6)
    /** Glass.HairStrong · 浅色形态。 */
    val GlassHairStrongLight = Color(0x331A1915)

    // ---- 弱化填充层 ----
    /** Fill.Weak1 · 深色形态。 */
    val FillWeak1 = Color(0x0AF2EFE6)
    /** Fill.Weak1 · 浅色形态。 */
    val FillWeak1Light = Color(0xF0FFFFFF)
    /** Fill.Weak2 · 深色形态。 */
    val FillWeak2 = Color(0x0DF2EFE6)
    /** Fill.Weak2 · 浅色形态。 */
    val FillWeak2Light = Color(0xF5FFFFFF)
    /** Fill.Weak3 · 深色形态。 */
    val FillWeak3 = Color(0x12F2EFE6)
    /** Fill.Weak3 · 浅色形态。 */
    val FillWeak3Light = Color(0xFFFFFFFF)
    /** Fill.Weak4 · 深色形态。 */
    val FillWeak4 = Color(0x14F2EFE6)
    /** Fill.Weak4 · 浅色形态。 */
    val FillWeak4Light = Color(0x0C1A1915)
    /** Fill.Weak5 · 深色形态。 */
    val FillWeak5 = Color(0x1FF2EFE6)
    /** Fill.Weak5 · 浅色形态。 */
    val FillWeak5Light = Color(0x141A1915)

    // ---- 边缘 / 描边 ----
    /** Edge.Pill · 深色形态。 */
    val EdgePill = Color(0x1FF2EFE6)
    /** Edge.Pill · 浅色形态。 */
    val EdgePillLight = Color(0x1F1A1915)
    /** Edge.Fab · 深色形态。 */
    val EdgeFab = Color(0x3DF2EFE6)
    /** Edge.Fab · 浅色形态。 */
    val EdgeFabLight = Color(0x2E1A1915)
    /** Edge.Swatch · 深色形态。 */
    val EdgeSwatch = Color(0x24F2EFE6)
    /** Edge.Swatch · 浅色形态。 */
    val EdgeSwatchLight = Color(0x241A1915)
    /** Edge.Dashed · 深色形态。 */
    val EdgeDashed = Color(0x4CF2EFE6)
    /** Edge.Dashed · 浅色形态。 */
    val EdgeDashedLight = Color(0x451A1915)
    /** Edge.Rail · 深色形态。 */
    val EdgeRail = Color(0x57F2EFE6)
    /** Edge.Rail · 浅色形态。 */
    val EdgeRailLight = Color(0x401A1915)
    /** Edge.FabInner · 深色形态。 */
    val EdgeFabInner = Color(0x52FFFFFF)
    /** Edge.FabInner · 浅色形态。 */
    val EdgeFabInnerLight = Color(0xFFFFFFFF)
    /** Edge.Cool · 深色形态。 */
    val EdgeCool = Color(0x1FF2EFE6)
    /** Edge.Cool · 浅色形态。 */
    val EdgeCoolLight = Color(0x1F1A1915)
    /** Edge.Warm · 深色形态。 */
    val EdgeWarm = Color(0x1FF2EFE6)
    /** Edge.Warm · 浅色形态。 */
    val EdgeWarmLight = Color(0x1F1A1915)

    // ---- 时间线轨 ----
    /** Rail.SpecialTop · 深色形态。 */
    val RailSpecialTop = Color(0x47FFFFFF)
    /** Rail.SpecialTop · 浅色形态。 */
    val RailSpecialTopLight = Color(0xFFFFFFFF)

    // ---- 底部悬浮栏 ----
    /** Dock.Pill · 深色形态。 */
    val DockPill = Color(0xFF25231D)
    /** Dock.Pill · 浅色形态。 */
    val DockPillLight = Color(0xFFFFFFFF)
    /** Dock.PillLine · 深色形态。 */
    val DockPillLine = Color(0x1AF2EFE6)
    /** Dock.PillLine · 浅色形态。 */
    val DockPillLineLight = Color(0x121A1915)
    /** Dock.PillSocket · 深色形态。 */
    val DockPillSocket = Color(0xFF1B1A14)
    /** Dock.PillSocket · 浅色形态。 */
    val DockPillSocketLight = Color(0xFFF0EDE3)
    /** Dock.FabTop · 深色形态。 */
    val DockFabTop = Color(0xFF2D2A23)
    /** Dock.FabTop · 浅色形态。 */
    val DockFabTopLight = Color(0xFFFFFFFF)
    /** Dock.FabBottom · 深色形态。 */
    val DockFabBottom = Color(0xFF26241E)
    /** Dock.FabBottom · 浅色形态。 */
    val DockFabBottomLight = Color(0xFFF1EEE6)
    /** Dock.FabLine · 深色形态。 */
    val DockFabLine = Color(0x1FF2EFE6)
    /** Dock.FabLine · 浅色形态。 */
    val DockFabLineLight = Color(0x121A1915)
    /** Dock.FabInk · 深色形态。 */
    val DockFabInk = Color(0xFFF2EFE6)
    /** Dock.FabInk · 浅色形态。 */
    val DockFabInkLight = Color(0xFF1A1915)

    // ---- 浮层 / 弹层 ----
    /** Overlay.Scrim · 深色形态。 */
    val OverlayScrim = Color(0xA8000000)
    /** Overlay.Scrim · 浅色形态。 */
    val OverlayScrimLight = Color(0x661A1915)
    /** Overlay.Sheet · 深色形态。 */
    val OverlaySheet = Color(0xFF24221C)
    /** Overlay.Sheet · 浅色形态。 */
    val OverlaySheetLight = Color(0xFFFFFFFF)
    /** Overlay.Message · 深色形态。 */
    val OverlayMessage = Color(0xFF2B2922)
    /** Overlay.Message · 浅色形态。 */
    val OverlayMessageLight = Color(0xFFFFFFFF)
    /** Overlay.Fade · 深色形态。 */
    val OverlayFade = Color(0xCC16150F)
    /** Overlay.Fade · 浅色形态。 */
    val OverlayFadeLight = Color(0xDBF5F1E8)
    /** Overlay.FadeEdge · 深色形态。 */
    val OverlayFadeEdge = Color(0x0016150F)
    /** Overlay.FadeEdge · 浅色形态。 */
    val OverlayFadeEdgeLight = Color(0x00F5F1E8)
    /** Overlay.Dock · 深色形态。 */
    val OverlayDock = Color(0xC716150F)
    /** Overlay.Dock · 浅色形态。 */
    val OverlayDockLight = Color(0xD6F5F1E8)

    // ---- 输入面 ----
    /** Input.Background · 深色形态。 */
    val InputBackground = Color(0x14F2EFE6)
    /** Input.Background · 浅色形态。 */
    val InputBackgroundLight = Color(0x0A1A1915)

    // ---- 投影 ----
    /** Shadow.Level1 · 深色形态。 */
    val ShadowLevel1 = Color(0x73000000)
    /** Shadow.Level1 · 浅色形态。 */
    val ShadowLevel1Light = Color(0x2426221C)
    /** Shadow.Level2 · 深色形态。 */
    val ShadowLevel2 = Color(0x80000000)
    /** Shadow.Level2 · 浅色形态。 */
    val ShadowLevel2Light = Color(0x2926221C)
    /** Shadow.Level3 · 深色形态。 */
    val ShadowLevel3 = Color(0x8C000000)
    /** Shadow.Level3 · 浅色形态。 */
    val ShadowLevel3Light = Color(0x2E26221C)
    /** Shadow.Level4 · 深色形态。 */
    val ShadowLevel4 = Color(0x9E000000)
    /** Shadow.Level4 · 浅色形态。 */
    val ShadowLevel4Light = Color(0x3326221C)

    // ---- 品牌色板 ----
    /** Brand.CyanA07 · 深色形态。 */
    val BrandCyanA07 = Color(0x12F2EFE6)
    /** Brand.CyanA07 · 浅色形态。 */
    val BrandCyanA07Light = Color(0x121A1915)
    /** Brand.CyanA12 · 深色形态。 */
    val BrandCyanA12 = Color(0x1FF2EFE6)
    /** Brand.CyanA12 · 浅色形态。 */
    val BrandCyanA12Light = Color(0x1F1A1915)
    /** Brand.CyanA20 · 深色形态。 */
    val BrandCyanA20 = Color(0x33F2EFE6)
    /** Brand.CyanA20 · 浅色形态。 */
    val BrandCyanA20Light = Color(0x331A1915)
    /** Brand.CyanA28 · 深色形态。 */
    val BrandCyanA28 = Color(0x47F2EFE6)
    /** Brand.CyanA28 · 浅色形态。 */
    val BrandCyanA28Light = Color(0x471A1915)
    /** Brand.CyanA35 · 深色形态。 */
    val BrandCyanA35 = Color(0x59F2EFE6)
    /** Brand.CyanA35 · 浅色形态。 */
    val BrandCyanA35Light = Color(0x591A1915)
    /** Brand.CyanA50 · 深色形态。 */
    val BrandCyanA50 = Color(0x80F2EFE6)
    /** Brand.CyanA50 · 浅色形态。 */
    val BrandCyanA50Light = Color(0x801A1915)
    /** Brand.AmberA08 · 深色形态。 */
    val BrandAmberA08 = Color(0x14B5B0A3)
    /** Brand.AmberA08 · 浅色形态。 */
    val BrandAmberA08Light = Color(0x146A665C)
    /** Brand.AmberA22 · 深色形态。 */
    val BrandAmberA22 = Color(0x38B5B0A3)
    /** Brand.AmberA22 · 浅色形态。 */
    val BrandAmberA22Light = Color(0x386A665C)
    /** Brand.AmberA26 · 深色形态。 */
    val BrandAmberA26 = Color(0x42B5B0A3)
    /** Brand.AmberA26 · 浅色形态。 */
    val BrandAmberA26Light = Color(0x426A665C)
    /** Brand.AmberA38 · 深色形态。 */
    val BrandAmberA38 = Color(0x61B5B0A3)
    /** Brand.AmberA38 · 浅色形态。 */
    val BrandAmberA38Light = Color(0x616A665C)
    /** Brand.GreenA10 · 深色形态。 */
    val BrandGreenA10 = Color(0x1AC9C4B5)
    /** Brand.GreenA10 · 浅色形态。 */
    val BrandGreenA10Light = Color(0x1A6A665C)
    /** Brand.GreenA26 · 深色形态。 */
    val BrandGreenA26 = Color(0x42C9C4B5)
    /** Brand.GreenA26 · 浅色形态。 */
    val BrandGreenA26Light = Color(0x426A665C)
    /** Brand.GreenA38 · 深色形态。 */
    val BrandGreenA38 = Color(0x61C9C4B5)
    /** Brand.GreenA38 · 浅色形态。 */
    val BrandGreenA38Light = Color(0x616A665C)
    /** Brand.DangerA06 · 深色形态。 */
    val BrandDangerA06 = Color(0x0FE0705A)
    /** Brand.DangerA06 · 浅色形态。 */
    val BrandDangerA06Light = Color(0x0FC24A36)
    /** Brand.DangerA10 · 深色形态。 */
    val BrandDangerA10 = Color(0x1AE0705A)
    /** Brand.DangerA10 · 浅色形态。 */
    val BrandDangerA10Light = Color(0x1AC24A36)
    /** Brand.DangerA30 · 深色形态。 */
    val BrandDangerA30 = Color(0x4CE0705A)
    /** Brand.DangerA30 · 浅色形态。 */
    val BrandDangerA30Light = Color(0x4CC24A36)
    /** Brand.DangerA48 · 深色形态。 */
    val BrandDangerA48 = Color(0x7AE0705A)
    /** Brand.DangerA48 · 浅色形态。 */
    val BrandDangerA48Light = Color(0x7AC24A36)
}

/**
 * 当前主题下的语义色板 —— 全部 token 的运行时投影。
 *
 * 组件层**只读 palette**，不直接引用 `ZNoteColor` —— 这样深浅两套自动切换，
 * 且不存在「某个组件忘了用浅色值」的漏洞。
 *
 * 字段名 = token 名去掉点号后首字母小写（`Brand.Amber` -> `brandAmber`）。
 */
@Immutable
data class ZNotePalette(
    val brandAmber: Color,
    val brandCyan: Color,
    val brandGreen: Color,
    val brandDanger: Color,
    val brandAmberFillTop: Color,
    val brandAmberFillBottom: Color,
    val brandOnAmber: Color,
    val brandAmberInk: Color,
    val brandCyanInk: Color,
    val brandOnCyan: Color,
    val brandCyanWash1: Color,
    val brandCyanWash2: Color,
    val brandCyanWash3: Color,
    val brandCyanWash4: Color,
    val brandCyanWash5: Color,
    val brandCyanSwatch: Color,
    val brandCyanEdge1: Color,
    val brandCyanEdge2: Color,
    val brandCyanEdge3: Color,
    val brandAmberWash: Color,
    val brandAmberGlow: Color,
    val surfaceBase: Color,
    val surfaceRaise: Color,
    val surfaceRaiseStrong: Color,
    val surfaceSoft: Color,
    val surfaceTint: Color,
    val surfaceLine: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val textStrong: Color,
    val textFlow: Color,
    val glassLine: Color,
    val glassTop: Color,
    val glassBottom: Color,
    val glassHair: Color,
    val glassHairStrong: Color,
    val fillWeak1: Color,
    val fillWeak2: Color,
    val fillWeak3: Color,
    val fillWeak4: Color,
    val fillWeak5: Color,
    val edgePill: Color,
    val edgeFab: Color,
    val edgeSwatch: Color,
    val edgeDashed: Color,
    val edgeRail: Color,
    val edgeFabInner: Color,
    val edgeCool: Color,
    val edgeWarm: Color,
    val railSpecialTop: Color,
    val dockPill: Color,
    val dockPillLine: Color,
    val dockPillSocket: Color,
    val dockFabTop: Color,
    val dockFabBottom: Color,
    val dockFabLine: Color,
    val dockFabInk: Color,
    val overlayScrim: Color,
    val overlaySheet: Color,
    val overlayMessage: Color,
    val overlayFade: Color,
    val overlayFadeEdge: Color,
    val overlayDock: Color,
    val inputBackground: Color,
    val shadowLevel1: Color,
    val shadowLevel2: Color,
    val shadowLevel3: Color,
    val shadowLevel4: Color,
    val brandCyanA07: Color,
    val brandCyanA12: Color,
    val brandCyanA20: Color,
    val brandCyanA28: Color,
    val brandCyanA35: Color,
    val brandCyanA50: Color,
    val brandAmberA08: Color,
    val brandAmberA22: Color,
    val brandAmberA26: Color,
    val brandAmberA38: Color,
    val brandGreenA10: Color,
    val brandGreenA26: Color,
    val brandGreenA38: Color,
    val brandDangerA06: Color,
    val brandDangerA10: Color,
    val brandDangerA30: Color,
    val brandDangerA48: Color,
)

/** 深色形态（默认） —— 全部 86 个 token 的取值。 */
val DarkPalette = ZNotePalette(
    brandAmber = ZNoteColor.BrandAmber,
    brandCyan = ZNoteColor.BrandCyan,
    brandGreen = ZNoteColor.BrandGreen,
    brandDanger = ZNoteColor.BrandDanger,
    brandAmberFillTop = ZNoteColor.BrandAmberFillTop,
    brandAmberFillBottom = ZNoteColor.BrandAmberFillBottom,
    brandOnAmber = ZNoteColor.BrandOnAmber,
    brandAmberInk = ZNoteColor.BrandAmberInk,
    brandCyanInk = ZNoteColor.BrandCyanInk,
    brandOnCyan = ZNoteColor.BrandOnCyan,
    brandCyanWash1 = ZNoteColor.BrandCyanWash1,
    brandCyanWash2 = ZNoteColor.BrandCyanWash2,
    brandCyanWash3 = ZNoteColor.BrandCyanWash3,
    brandCyanWash4 = ZNoteColor.BrandCyanWash4,
    brandCyanWash5 = ZNoteColor.BrandCyanWash5,
    brandCyanSwatch = ZNoteColor.BrandCyanSwatch,
    brandCyanEdge1 = ZNoteColor.BrandCyanEdge1,
    brandCyanEdge2 = ZNoteColor.BrandCyanEdge2,
    brandCyanEdge3 = ZNoteColor.BrandCyanEdge3,
    brandAmberWash = ZNoteColor.BrandAmberWash,
    brandAmberGlow = ZNoteColor.BrandAmberGlow,
    surfaceBase = ZNoteColor.SurfaceBase,
    surfaceRaise = ZNoteColor.SurfaceRaise,
    surfaceRaiseStrong = ZNoteColor.SurfaceRaiseStrong,
    surfaceSoft = ZNoteColor.SurfaceSoft,
    surfaceTint = ZNoteColor.SurfaceTint,
    surfaceLine = ZNoteColor.SurfaceLine,
    textPrimary = ZNoteColor.TextPrimary,
    textSecondary = ZNoteColor.TextSecondary,
    textTertiary = ZNoteColor.TextTertiary,
    textStrong = ZNoteColor.TextStrong,
    textFlow = ZNoteColor.TextFlow,
    glassLine = ZNoteColor.GlassLine,
    glassTop = ZNoteColor.GlassTop,
    glassBottom = ZNoteColor.GlassBottom,
    glassHair = ZNoteColor.GlassHair,
    glassHairStrong = ZNoteColor.GlassHairStrong,
    fillWeak1 = ZNoteColor.FillWeak1,
    fillWeak2 = ZNoteColor.FillWeak2,
    fillWeak3 = ZNoteColor.FillWeak3,
    fillWeak4 = ZNoteColor.FillWeak4,
    fillWeak5 = ZNoteColor.FillWeak5,
    edgePill = ZNoteColor.EdgePill,
    edgeFab = ZNoteColor.EdgeFab,
    edgeSwatch = ZNoteColor.EdgeSwatch,
    edgeDashed = ZNoteColor.EdgeDashed,
    edgeRail = ZNoteColor.EdgeRail,
    edgeFabInner = ZNoteColor.EdgeFabInner,
    edgeCool = ZNoteColor.EdgeCool,
    edgeWarm = ZNoteColor.EdgeWarm,
    railSpecialTop = ZNoteColor.RailSpecialTop,
    dockPill = ZNoteColor.DockPill,
    dockPillLine = ZNoteColor.DockPillLine,
    dockPillSocket = ZNoteColor.DockPillSocket,
    dockFabTop = ZNoteColor.DockFabTop,
    dockFabBottom = ZNoteColor.DockFabBottom,
    dockFabLine = ZNoteColor.DockFabLine,
    dockFabInk = ZNoteColor.DockFabInk,
    overlayScrim = ZNoteColor.OverlayScrim,
    overlaySheet = ZNoteColor.OverlaySheet,
    overlayMessage = ZNoteColor.OverlayMessage,
    overlayFade = ZNoteColor.OverlayFade,
    overlayFadeEdge = ZNoteColor.OverlayFadeEdge,
    overlayDock = ZNoteColor.OverlayDock,
    inputBackground = ZNoteColor.InputBackground,
    shadowLevel1 = ZNoteColor.ShadowLevel1,
    shadowLevel2 = ZNoteColor.ShadowLevel2,
    shadowLevel3 = ZNoteColor.ShadowLevel3,
    shadowLevel4 = ZNoteColor.ShadowLevel4,
    brandCyanA07 = ZNoteColor.BrandCyanA07,
    brandCyanA12 = ZNoteColor.BrandCyanA12,
    brandCyanA20 = ZNoteColor.BrandCyanA20,
    brandCyanA28 = ZNoteColor.BrandCyanA28,
    brandCyanA35 = ZNoteColor.BrandCyanA35,
    brandCyanA50 = ZNoteColor.BrandCyanA50,
    brandAmberA08 = ZNoteColor.BrandAmberA08,
    brandAmberA22 = ZNoteColor.BrandAmberA22,
    brandAmberA26 = ZNoteColor.BrandAmberA26,
    brandAmberA38 = ZNoteColor.BrandAmberA38,
    brandGreenA10 = ZNoteColor.BrandGreenA10,
    brandGreenA26 = ZNoteColor.BrandGreenA26,
    brandGreenA38 = ZNoteColor.BrandGreenA38,
    brandDangerA06 = ZNoteColor.BrandDangerA06,
    brandDangerA10 = ZNoteColor.BrandDangerA10,
    brandDangerA30 = ZNoteColor.BrandDangerA30,
    brandDangerA48 = ZNoteColor.BrandDangerA48,
)

/** 浅色形态 —— 全部 86 个 token 的取值。 */
val LightPalette = ZNotePalette(
    brandAmber = ZNoteColor.BrandAmberLight,
    brandCyan = ZNoteColor.BrandCyanLight,
    brandGreen = ZNoteColor.BrandGreenLight,
    brandDanger = ZNoteColor.BrandDangerLight,
    brandAmberFillTop = ZNoteColor.BrandAmberFillTopLight,
    brandAmberFillBottom = ZNoteColor.BrandAmberFillBottomLight,
    brandOnAmber = ZNoteColor.BrandOnAmberLight,
    brandAmberInk = ZNoteColor.BrandAmberInkLight,
    brandCyanInk = ZNoteColor.BrandCyanInkLight,
    brandOnCyan = ZNoteColor.BrandOnCyanLight,
    brandCyanWash1 = ZNoteColor.BrandCyanWash1Light,
    brandCyanWash2 = ZNoteColor.BrandCyanWash2Light,
    brandCyanWash3 = ZNoteColor.BrandCyanWash3Light,
    brandCyanWash4 = ZNoteColor.BrandCyanWash4Light,
    brandCyanWash5 = ZNoteColor.BrandCyanWash5Light,
    brandCyanSwatch = ZNoteColor.BrandCyanSwatchLight,
    brandCyanEdge1 = ZNoteColor.BrandCyanEdge1Light,
    brandCyanEdge2 = ZNoteColor.BrandCyanEdge2Light,
    brandCyanEdge3 = ZNoteColor.BrandCyanEdge3Light,
    brandAmberWash = ZNoteColor.BrandAmberWashLight,
    brandAmberGlow = ZNoteColor.BrandAmberGlowLight,
    surfaceBase = ZNoteColor.SurfaceBaseLight,
    surfaceRaise = ZNoteColor.SurfaceRaiseLight,
    surfaceRaiseStrong = ZNoteColor.SurfaceRaiseStrongLight,
    surfaceSoft = ZNoteColor.SurfaceSoftLight,
    surfaceTint = ZNoteColor.SurfaceTintLight,
    surfaceLine = ZNoteColor.SurfaceLineLight,
    textPrimary = ZNoteColor.TextPrimaryLight,
    textSecondary = ZNoteColor.TextSecondaryLight,
    textTertiary = ZNoteColor.TextTertiaryLight,
    textStrong = ZNoteColor.TextStrongLight,
    textFlow = ZNoteColor.TextFlowLight,
    glassLine = ZNoteColor.GlassLineLight,
    glassTop = ZNoteColor.GlassTopLight,
    glassBottom = ZNoteColor.GlassBottomLight,
    glassHair = ZNoteColor.GlassHairLight,
    glassHairStrong = ZNoteColor.GlassHairStrongLight,
    fillWeak1 = ZNoteColor.FillWeak1Light,
    fillWeak2 = ZNoteColor.FillWeak2Light,
    fillWeak3 = ZNoteColor.FillWeak3Light,
    fillWeak4 = ZNoteColor.FillWeak4Light,
    fillWeak5 = ZNoteColor.FillWeak5Light,
    edgePill = ZNoteColor.EdgePillLight,
    edgeFab = ZNoteColor.EdgeFabLight,
    edgeSwatch = ZNoteColor.EdgeSwatchLight,
    edgeDashed = ZNoteColor.EdgeDashedLight,
    edgeRail = ZNoteColor.EdgeRailLight,
    edgeFabInner = ZNoteColor.EdgeFabInnerLight,
    edgeCool = ZNoteColor.EdgeCoolLight,
    edgeWarm = ZNoteColor.EdgeWarmLight,
    railSpecialTop = ZNoteColor.RailSpecialTopLight,
    dockPill = ZNoteColor.DockPillLight,
    dockPillLine = ZNoteColor.DockPillLineLight,
    dockPillSocket = ZNoteColor.DockPillSocketLight,
    dockFabTop = ZNoteColor.DockFabTopLight,
    dockFabBottom = ZNoteColor.DockFabBottomLight,
    dockFabLine = ZNoteColor.DockFabLineLight,
    dockFabInk = ZNoteColor.DockFabInkLight,
    overlayScrim = ZNoteColor.OverlayScrimLight,
    overlaySheet = ZNoteColor.OverlaySheetLight,
    overlayMessage = ZNoteColor.OverlayMessageLight,
    overlayFade = ZNoteColor.OverlayFadeLight,
    overlayFadeEdge = ZNoteColor.OverlayFadeEdgeLight,
    overlayDock = ZNoteColor.OverlayDockLight,
    inputBackground = ZNoteColor.InputBackgroundLight,
    shadowLevel1 = ZNoteColor.ShadowLevel1Light,
    shadowLevel2 = ZNoteColor.ShadowLevel2Light,
    shadowLevel3 = ZNoteColor.ShadowLevel3Light,
    shadowLevel4 = ZNoteColor.ShadowLevel4Light,
    brandCyanA07 = ZNoteColor.BrandCyanA07Light,
    brandCyanA12 = ZNoteColor.BrandCyanA12Light,
    brandCyanA20 = ZNoteColor.BrandCyanA20Light,
    brandCyanA28 = ZNoteColor.BrandCyanA28Light,
    brandCyanA35 = ZNoteColor.BrandCyanA35Light,
    brandCyanA50 = ZNoteColor.BrandCyanA50Light,
    brandAmberA08 = ZNoteColor.BrandAmberA08Light,
    brandAmberA22 = ZNoteColor.BrandAmberA22Light,
    brandAmberA26 = ZNoteColor.BrandAmberA26Light,
    brandAmberA38 = ZNoteColor.BrandAmberA38Light,
    brandGreenA10 = ZNoteColor.BrandGreenA10Light,
    brandGreenA26 = ZNoteColor.BrandGreenA26Light,
    brandGreenA38 = ZNoteColor.BrandGreenA38Light,
    brandDangerA06 = ZNoteColor.BrandDangerA06Light,
    brandDangerA10 = ZNoteColor.BrandDangerA10Light,
    brandDangerA30 = ZNoteColor.BrandDangerA30Light,
    brandDangerA48 = ZNoteColor.BrandDangerA48Light,
)
