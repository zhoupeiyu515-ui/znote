package app.znote.theme

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/**
 * 自建字阶 —— **D35：替代 M3 type scale**。
 *
 * **八级**，字体族是字阶的一部分（不是全局设置）：
 *
 * | 级别 | 字体族 | 用途 |
 * |---|---|---|
 * | `Display` | 衬线 | 刊头主标题 |
 * | `Title` | 衬线 | 顶栏标题、捕获窗标题 |
 * | `Numeral` | 等宽 | 所有数字与时间（等宽保证列对齐） |
 * | `Subtitle` | 无衬线 | 次级标题（日期数、输入标题） |
 * | `Body` | 无衬线 | 正文 |
 * | `BodySmall` | 无衬线 | 次要正文、选项文字 |
 * | `Label` | 无衬线 | 分类标签、章节小标题（**全大写**） |
 * | `Caption` | 无衬线 | 说明文字、元信息 |
 *
 * **字体从哪来**：`FontFamily.Serif` 映射到系统自带的 **Noto Serif CJK**，
 * `FontFamily.Monospace` 映射到 **Droid Sans Mono** —— **零打包成本**，
 * 原型里的 `NotoSerifSC-VF.ttf` 只是 Windows 预览用，不进仓库、不进 APK。
 *
 * ⚠️ **待真机确认**：Noto Serif CJK 的 Bold 字重是否随 API level 齐备；
 * 缺失时降级到 `SemiBold`（本表已用 SemiBold 承载 600）。
 *
 * **Label 是全大写** —— Compose 没有 `text-transform`，由调用方显式 `.uppercase()`。
 *
 * 数值与 `docs/design-tokens.json` 的 `typography` 段一一对应，
 * 由 `core-cli/tests/tokens.rs` 断言一致（**改这里必须同步改 JSON**）。
 */
object ZNoteType {

    /** 刊头主标题 —— 30sp / 38sp / 800 / 无衬线（黑白墨稿 · 2026-12-23：原衬线 34）。 */
    val Display = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.ExtraBold, fontSize = 30.sp, lineHeight = 38.sp, letterSpacing = 0.em)

    /** 顶栏标题 —— 22sp / 30sp / 800 / 无衬线（黑白墨稿 · 2026-12-23：原衬线 19）。 */
    val Title = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.ExtraBold, fontSize = 22.sp, lineHeight = 30.sp, letterSpacing = 0.em)

    /** 数字与时间 —— 23sp / 26sp / 800 / 无衬线（黑白墨稿：数字用粗黑，不再等宽）。 */
    val Numeral = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.ExtraBold, fontSize = 23.sp, lineHeight = 26.sp, letterSpacing = 0.em)

    /** 次级标题 —— 15sp / 22sp / 600 / 无衬线。 */
    val Subtitle = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 22.sp, letterSpacing = 0.em)

    /** 正文 —— 14sp / 21sp / 400 / 无衬线。 */
    val Body = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 21.sp, letterSpacing = 0.em)

    /** 次要正文 —— 13sp / 19sp / 400 / 无衬线。 */
    val BodySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 19.sp, letterSpacing = 0.em)

    /** 分类标签 —— 12sp / 16sp / 600 / 无衬线 / **全大写** / 字距 .18em。 */
    val Label = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.18.em)

    /** 说明文字 —— 11sp / 16sp / 400 / 无衬线。 */
    val Caption = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 11.sp, lineHeight = 16.sp, letterSpacing = 0.em)
}
