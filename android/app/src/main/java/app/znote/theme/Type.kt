package app.znote.theme

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/**
 * 自建字阶 —— **D35：替代 M3 type scale**。
 *
 * 五级，字体族是字阶的一部分（不是全局设置）：
 *
 * | 级别 | 字体族 | 用途 |
 * |---|---|---|
 * | `Display` | 衬线 | 刊头主标题 |
 * | `Title` | 衬线 | 区块标题、捕获窗标题 |
 * | `Body` | 无衬线 | 正文 |
 * | `Label` | 无衬线 | 分类标签、章节小标题（**全大写**） |
 * | `Numeral` | 等宽 | 所有数字与时间 |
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

    /** 刊头主标题 —— 34sp / 1.12 / 600 / 衬线。 */
    val Display = TextStyle(fontFamily = FontFamily.Serif, fontWeight = FontWeight.SemiBold, fontSize = 34.sp, lineHeight = 38.sp, letterSpacing = 0.em)

    /** 区块标题 —— 20sp / 1.4 / 600 / 衬线。 */
    val Title = TextStyle(fontFamily = FontFamily.Serif, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 28.sp, letterSpacing = 0.em)

    /** 正文 —— 14.5sp / 1.7 / 400 / 无衬线。 */
    val Body = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 14.5.sp, lineHeight = 25.sp, letterSpacing = 0.em)

    /** 分类标签 —— 12sp / 600 / 无衬线 / **全大写** / 字距 .18em。 */
    val Label = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.18.em)

    /** 数字与时间 —— 26sp / 1 / 500 / 等宽（等宽保证列对齐）。 */
    val Numeral = TextStyle(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Medium, fontSize = 26.sp, lineHeight = 26.sp, letterSpacing = 0.em)
}
