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
    val BrandAmber = Color(0xFFE8B87A)
    /** Brand.Amber · 浅色形态。 */
    val BrandAmberLight = Color(0xFF8F5C1E)
    /** Brand.Cyan · 深色形态。 */
    val BrandCyan = Color(0xFF7FD7E8)
    /** Brand.Cyan · 浅色形态。 */
    val BrandCyanLight = Color(0xFF0E6B7E)
    /** Brand.Green · 深色形态。 */
    val BrandGreen = Color(0xFF9CD5AE)
    /** Brand.Green · 浅色形态。 */
    val BrandGreenLight = Color(0xFF2E6B4F)
    /** Brand.Danger · 深色形态。 */
    val BrandDanger = Color(0xFFE0705A)
    /** Brand.Danger · 浅色形态。 */
    val BrandDangerLight = Color(0xFFA63A22)
    /** Brand.AmberFillTop · 深色形态。 */
    val BrandAmberFillTop = Color(0xFFF0C78E)
    /** Brand.AmberFillTop · 浅色形态。 */
    val BrandAmberFillTopLight = Color(0xFFF0C78E)
    /** Brand.AmberFillBottom · 深色形态。 */
    val BrandAmberFillBottom = Color(0xFFE0A765)
    /** Brand.AmberFillBottom · 浅色形态。 */
    val BrandAmberFillBottomLight = Color(0xFFE0A765)
    /** Brand.OnAmber · 深色形态。 */
    val BrandOnAmber = Color(0xFF201A10)
    /** Brand.OnAmber · 浅色形态。 */
    val BrandOnAmberLight = Color(0xFF201A10)
    /** Brand.AmberInk · 深色形态。 */
    val BrandAmberInk = Color(0xFFF0D0A8)
    /** Brand.AmberInk · 浅色形态。 */
    val BrandAmberInkLight = Color(0xFF7A4A12)
    /** Brand.CyanInk · 深色形态。 */
    val BrandCyanInk = Color(0xFFCDEBF2)
    /** Brand.CyanInk · 浅色形态。 */
    val BrandCyanInkLight = Color(0xFF0E6B7E)
    /** Brand.OnCyan · 深色形态。 */
    val BrandOnCyan = Color(0xFF06222A)
    /** Brand.OnCyan · 浅色形态。 */
    val BrandOnCyanLight = Color(0xFFFFFFFF)
    /** Brand.CyanWash1 · 深色形态。 */
    val BrandCyanWash1 = Color(0x127FD7E8)
    /** Brand.CyanWash1 · 浅色形态。 */
    val BrandCyanWash1Light = Color(0x120E6B7E)
    /** Brand.CyanWash2 · 深色形态。 */
    val BrandCyanWash2 = Color(0x1A7FD7E8)
    /** Brand.CyanWash2 · 浅色形态。 */
    val BrandCyanWash2Light = Color(0x1C0E6B7E)
    /** Brand.CyanWash3 · 深色形态。 */
    val BrandCyanWash3 = Color(0x217FD7E8)
    /** Brand.CyanWash3 · 浅色形态。 */
    val BrandCyanWash3Light = Color(0x210E6B7E)
    /** Brand.CyanWash4 · 深色形态。 */
    val BrandCyanWash4 = Color(0x267FD7E8)
    /** Brand.CyanWash4 · 浅色形态。 */
    val BrandCyanWash4Light = Color(0x260E6B7E)
    /** Brand.CyanWash5 · 深色形态。 */
    val BrandCyanWash5 = Color(0x297FD7E8)
    /** Brand.CyanWash5 · 浅色形态。 */
    val BrandCyanWash5Light = Color(0x2B0E6B7E)
    /** Brand.CyanSwatch · 深色形态。 */
    val BrandCyanSwatch = Color(0x597FD7E8)
    /** Brand.CyanSwatch · 浅色形态。 */
    val BrandCyanSwatchLight = Color(0x4C0E6B7E)
    /** Brand.CyanEdge1 · 深色形态。 */
    val BrandCyanEdge1 = Color(0x737FD7E8)
    /** Brand.CyanEdge1 · 浅色形态。 */
    val BrandCyanEdge1Light = Color(0x730E6B7E)
    /** Brand.CyanEdge2 · 深色形态。 */
    val BrandCyanEdge2 = Color(0x807FD7E8)
    /** Brand.CyanEdge2 · 浅色形态。 */
    val BrandCyanEdge2Light = Color(0x800E6B7E)
    /** Brand.CyanEdge3 · 深色形态。 */
    val BrandCyanEdge3 = Color(0x8C7FD7E8)
    /** Brand.CyanEdge3 · 浅色形态。 */
    val BrandCyanEdge3Light = Color(0x8C0E6B7E)
    /** Brand.AmberWash · 深色形态。 */
    val BrandAmberWash = Color(0x29E8B87A)
    /** Brand.AmberWash · 浅色形态。 */
    val BrandAmberWashLight = Color(0x218F5C1E)
    /** Brand.AmberGlow · 深色形态。 */
    val BrandAmberGlow = Color(0x2EE8B87A)
    /** Brand.AmberGlow · 浅色形态。 */
    val BrandAmberGlowLight = Color(0x2E8F5C1E)

    // ---- 表面 ----
    /** Surface.Base · 深色形态。 */
    val SurfaceBase = Color(0xFF07070A)
    /** Surface.Base · 浅色形态。 */
    val SurfaceBaseLight = Color(0xFFF2F1EE)
    /** Surface.Raise · 深色形态。 */
    val SurfaceRaise = Color(0x0FFFFFFF)
    /** Surface.Raise · 浅色形态。 */
    val SurfaceRaiseLight = Color(0xB8FFFFFF)
    /** Surface.RaiseStrong · 深色形态。 */
    val SurfaceRaiseStrong = Color(0x16FFFFFF)
    /** Surface.RaiseStrong · 浅色形态。 */
    val SurfaceRaiseStrongLight = Color(0xCCFFFFFF)

    // ---- 文字 ----
    /** Text.Primary · 深色形态。 */
    val TextPrimary = Color(0xFFF2F2F4)
    /** Text.Primary · 浅色形态。 */
    val TextPrimaryLight = Color(0xFF1A1A1C)
    /** Text.Secondary · 深色形态。 */
    val TextSecondary = Color(0xA8FFFFFF)
    /** Text.Secondary · 浅色形态。 */
    val TextSecondaryLight = Color(0xA8000000)
    /** Text.Tertiary · 深色形态。 */
    val TextTertiary = Color(0x85FFFFFF)
    /** Text.Tertiary · 浅色形态。 */
    val TextTertiaryLight = Color(0x94000000)
    /** Text.Strong · 深色形态。 */
    val TextStrong = Color(0xFFFFFFFF)
    /** Text.Strong · 浅色形态。 */
    val TextStrongLight = Color(0xFF1A1A1C)
    /** Text.Flow · 深色形态。 */
    val TextFlow = Color(0xFAFFFFFF)
    /** Text.Flow · 浅色形态。 */
    val TextFlowLight = Color(0xE0121218)

    // ---- 玻璃材质 ----
    /** Glass.Line · 深色形态。 */
    val GlassLine = Color(0x24FFFFFF)
    /** Glass.Line · 浅色形态。 */
    val GlassLineLight = Color(0x21121218)
    /** Glass.Top · 深色形态。 */
    val GlassTop = Color(0x66FFFFFF)
    /** Glass.Top · 浅色形态。 */
    val GlassTopLight = Color(0xEBFFFFFF)
    /** Glass.Bottom · 深色形态。 */
    val GlassBottom = Color(0x0DFFFFFF)
    /** Glass.Bottom · 浅色形态。 */
    val GlassBottomLight = Color(0x14121218)
    /** Glass.Hair · 深色形态。 */
    val GlassHair = Color(0x17FFFFFF)
    /** Glass.Hair · 浅色形态。 */
    val GlassHairLight = Color(0x1F121218)
    /** Glass.HairStrong · 深色形态。 */
    val GlassHairStrong = Color(0x29FFFFFF)
    /** Glass.HairStrong · 浅色形态。 */
    val GlassHairStrongLight = Color(0x33121218)

    // ---- 弱化填充层 ----
    /** Fill.Weak1 · 深色形态。 */
    val FillWeak1 = Color(0x0AFFFFFF)
    /** Fill.Weak1 · 浅色形态。 */
    val FillWeak1Light = Color(0x8CFFFFFF)
    /** Fill.Weak2 · 深色形态。 */
    val FillWeak2 = Color(0x0DFFFFFF)
    /** Fill.Weak2 · 浅色形态。 */
    val FillWeak2Light = Color(0x9EFFFFFF)
    /** Fill.Weak3 · 深色形态。 */
    val FillWeak3 = Color(0x0FFFFFFF)
    /** Fill.Weak3 · 浅色形态。 */
    val FillWeak3Light = Color(0xB2FFFFFF)
    /** Fill.Weak4 · 深色形态。 */
    val FillWeak4 = Color(0x12FFFFFF)
    /** Fill.Weak4 · 浅色形态。 */
    val FillWeak4Light = Color(0x12121218)
    /** Fill.Weak5 · 深色形态。 */
    val FillWeak5 = Color(0x1AFFFFFF)
    /** Fill.Weak5 · 浅色形态。 */
    val FillWeak5Light = Color(0x1A121218)

    // ---- 边缘 / 描边 ----
    /** Edge.Pill · 深色形态。 */
    val EdgePill = Color(0x1CFFFFFF)
    /** Edge.Pill · 浅色形态。 */
    val EdgePillLight = Color(0x24121218)
    /** Edge.Fab · 深色形态。 */
    val EdgeFab = Color(0x33FFFFFF)
    /** Edge.Fab · 浅色形态。 */
    val EdgeFabLight = Color(0x2E121218)
    /** Edge.Swatch · 深色形态。 */
    val EdgeSwatch = Color(0x1FFFFFFF)
    /** Edge.Swatch · 浅色形态。 */
    val EdgeSwatchLight = Color(0x24121218)
    /** Edge.Dashed · 深色形态。 */
    val EdgeDashed = Color(0x4CFFFFFF)
    /** Edge.Dashed · 浅色形态。 */
    val EdgeDashedLight = Color(0x47121218)
    /** Edge.Rail · 深色形态。 */
    val EdgeRail = Color(0x57FFFFFF)
    /** Edge.Rail · 浅色形态。 */
    val EdgeRailLight = Color(0x52121218)
    /** Edge.FabInner · 深色形态。 */
    val EdgeFabInner = Color(0x52FFFFFF)
    /** Edge.FabInner · 浅色形态。 */
    val EdgeFabInnerLight = Color(0xEBFFFFFF)
    /** Edge.Cool · 深色形态。 */
    val EdgeCool = Color(0x388CC8FF)
    /** Edge.Cool · 浅色形态。 */
    val EdgeCoolLight = Color(0x3D5684BE)
    /** Edge.Warm · 深色形态。 */
    val EdgeWarm = Color(0x2EFFBE96)
    /** Edge.Warm · 浅色形态。 */
    val EdgeWarmLight = Color(0x33C68A60)

    // ---- 状态点 ----
    /** Dot.Fill · 深色形态。 */
    val DotFill = Color(0x42FFFFFF)
    /** Dot.Fill · 浅色形态。 */
    val DotFillLight = Color(0x42121218)
    /** Dot.Ring · 深色形态。 */
    val DotRing = Color(0xFF0A0A0C)
    /** Dot.Ring · 浅色形态。 */
    val DotRingLight = Color(0xFFF2F1EE)

    // ---- 时间线轨 ----
    /** Rail.SpecialTop · 深色形态。 */
    val RailSpecialTop = Color(0x47FFFFFF)
    /** Rail.SpecialTop · 浅色形态。 */
    val RailSpecialTopLight = Color(0xCCFFFFFF)

    // ---- 底部悬浮栏 ----
    /** Dock.Pill · 深色形态。 */
    val DockPill = Color(0xFF20232E)
    /** Dock.Pill · 浅色形态。 */
    val DockPillLight = Color(0xFFFFFFFF)
    /** Dock.PillLine · 深色形态。 */
    val DockPillLine = Color(0x38FFFFFF)
    /** Dock.PillLine · 浅色形态。 */
    val DockPillLineLight = Color(0x1A121218)
    /** Dock.PillSocket · 深色形态。 */
    val DockPillSocket = Color(0xFF14171F)
    /** Dock.PillSocket · 浅色形态。 */
    val DockPillSocketLight = Color(0xFFEDEBE6)
    /** Dock.FabTop · 深色形态。 */
    val DockFabTop = Color(0xFFF0C78E)
    /** Dock.FabTop · 浅色形态。 */
    val DockFabTopLight = Color(0xFF2A2F39)
    /** Dock.FabBottom · 深色形态。 */
    val DockFabBottom = Color(0xFFE0A765)
    /** Dock.FabBottom · 浅色形态。 */
    val DockFabBottomLight = Color(0xFF15191F)
    /** Dock.FabLine · 深色形态。 */
    val DockFabLine = Color(0x4C785014)
    /** Dock.FabLine · 浅色形态。 */
    val DockFabLineLight = Color(0x80000000)
    /** Dock.FabInk · 深色形态。 */
    val DockFabInk = Color(0xFF201A10)
    /** Dock.FabInk · 浅色形态。 */
    val DockFabInkLight = Color(0xFFFFFFFF)

    // ---- 浮层 / 弹层 ----
    /** Overlay.Scrim · 深色形态。 */
    val OverlayScrim = Color(0xA8030408)
    /** Overlay.Scrim · 浅色形态。 */
    val OverlayScrimLight = Color(0x662E2A24)
    /** Overlay.Sheet · 深色形态。 */
    val OverlaySheet = Color(0xFF121218)
    /** Overlay.Sheet · 浅色形态。 */
    val OverlaySheetLight = Color(0xFFFFFFFF)
    /** Overlay.Message · 深色形态。 */
    val OverlayMessage = Color(0xFF1B1B23)
    /** Overlay.Message · 浅色形态。 */
    val OverlayMessageLight = Color(0xFFFFFFFF)
    /** Overlay.Fade · 深色形态。 */
    val OverlayFade = Color(0xCC0A0A10)
    /** Overlay.Fade · 浅色形态。 */
    val OverlayFadeLight = Color(0xDBF2F1EE)
    /** Overlay.FadeEdge · 深色形态。 */
    val OverlayFadeEdge = Color(0x000A0A10)
    /** Overlay.FadeEdge · 浅色形态。 */
    val OverlayFadeEdgeLight = Color(0x00F2F1EE)
    /** Overlay.Dock · 深色形态。 */
    val OverlayDock = Color(0xC70A0A10)
    /** Overlay.Dock · 浅色形态。 */
    val OverlayDockLight = Color(0xD6FAF9F6)

    // ---- 输入面 ----
    /** Input.Background · 深色形态。 */
    val InputBackground = Color(0x47000000)
    /** Input.Background · 浅色形态。 */
    val InputBackgroundLight = Color(0x09000000)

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
    val BrandCyanA07 = Color(0x127FD7E8)
    /** Brand.CyanA07 · 浅色形态。 */
    val BrandCyanA07Light = Color(0x120E6B7E)
    /** Brand.CyanA12 · 深色形态。 */
    val BrandCyanA12 = Color(0x1F7FD7E8)
    /** Brand.CyanA12 · 浅色形态。 */
    val BrandCyanA12Light = Color(0x1F0E6B7E)
    /** Brand.CyanA20 · 深色形态。 */
    val BrandCyanA20 = Color(0x337FD7E8)
    /** Brand.CyanA20 · 浅色形态。 */
    val BrandCyanA20Light = Color(0x330E6B7E)
    /** Brand.CyanA28 · 深色形态。 */
    val BrandCyanA28 = Color(0x477FD7E8)
    /** Brand.CyanA28 · 浅色形态。 */
    val BrandCyanA28Light = Color(0x470E6B7E)
    /** Brand.CyanA35 · 深色形态。 */
    val BrandCyanA35 = Color(0x597FD7E8)
    /** Brand.CyanA35 · 浅色形态。 */
    val BrandCyanA35Light = Color(0x590E6B7E)
    /** Brand.CyanA50 · 深色形态。 */
    val BrandCyanA50 = Color(0x807FD7E8)
    /** Brand.CyanA50 · 浅色形态。 */
    val BrandCyanA50Light = Color(0x800E6B7E)
    /** Brand.AmberA08 · 深色形态。 */
    val BrandAmberA08 = Color(0x14E8B87A)
    /** Brand.AmberA08 · 浅色形态。 */
    val BrandAmberA08Light = Color(0x148F5C1E)
    /** Brand.AmberA22 · 深色形态。 */
    val BrandAmberA22 = Color(0x38E8B87A)
    /** Brand.AmberA22 · 浅色形态。 */
    val BrandAmberA22Light = Color(0x388F5C1E)
    /** Brand.AmberA26 · 深色形态。 */
    val BrandAmberA26 = Color(0x42E8B87A)
    /** Brand.AmberA26 · 浅色形态。 */
    val BrandAmberA26Light = Color(0x428F5C1E)
    /** Brand.AmberA38 · 深色形态。 */
    val BrandAmberA38 = Color(0x61E8B87A)
    /** Brand.AmberA38 · 浅色形态。 */
    val BrandAmberA38Light = Color(0x618F5C1E)
    /** Brand.GreenA10 · 深色形态。 */
    val BrandGreenA10 = Color(0x1A9CD5AE)
    /** Brand.GreenA10 · 浅色形态。 */
    val BrandGreenA10Light = Color(0x1A2E6B4F)
    /** Brand.GreenA26 · 深色形态。 */
    val BrandGreenA26 = Color(0x429CD5AE)
    /** Brand.GreenA26 · 浅色形态。 */
    val BrandGreenA26Light = Color(0x422E6B4F)
    /** Brand.GreenA38 · 深色形态。 */
    val BrandGreenA38 = Color(0x619CD5AE)
    /** Brand.GreenA38 · 浅色形态。 */
    val BrandGreenA38Light = Color(0x612E6B4F)
    /** Brand.DangerA06 · 深色形态。 */
    val BrandDangerA06 = Color(0x0FE0705A)
    /** Brand.DangerA06 · 浅色形态。 */
    val BrandDangerA06Light = Color(0x0FA63A22)
    /** Brand.DangerA10 · 深色形态。 */
    val BrandDangerA10 = Color(0x1AE0705A)
    /** Brand.DangerA10 · 浅色形态。 */
    val BrandDangerA10Light = Color(0x1AA63A22)
    /** Brand.DangerA30 · 深色形态。 */
    val BrandDangerA30 = Color(0x4CE0705A)
    /** Brand.DangerA30 · 浅色形态。 */
    val BrandDangerA30Light = Color(0x4CA63A22)
    /** Brand.DangerA48 · 深色形态。 */
    val BrandDangerA48 = Color(0x7AE0705A)
    /** Brand.DangerA48 · 浅色形态。 */
    val BrandDangerA48Light = Color(0x7AA63A22)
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
    val dotFill: Color,
    val dotRing: Color,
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

/** 深色形态（默认） —— 全部 85 个 token 的取值。 */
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
    dotFill = ZNoteColor.DotFill,
    dotRing = ZNoteColor.DotRing,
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

/** 浅色形态 —— 全部 85 个 token 的取值。 */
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
    dotFill = ZNoteColor.DotFillLight,
    dotRing = ZNoteColor.DotRingLight,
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
