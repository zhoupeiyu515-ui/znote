package app.znote.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign

/**
 * 分段控件 —— **T-P1-20**（原型 `prototype/legacy/index.html:574-588`）。
 *
 * ## 形态（原型为准，D61）
 *
 * ```
 * .seg{
 *   display:flex;gap:2px;margin:0 var(--space-lg) var(--space-sm);
 *   background:var(--sc-low);border-radius:var(--shape-full);padding:2px;
 * }
 * .seg span{
 *   flex:1;text-align:center;font-size:13.5px;padding:12px 0;
 *   border-radius:var(--shape-full);color:var(--on-surface-variant);
 * }
 * .seg span.on{
 *   background:var(--sc-highest);color:var(--primary);font-weight:500;
 *   box-shadow:0 1px 3px var(--shadow-1);
 * }
 * ```
 *
 * 即：**灰轨道 + 白色圆角凸起块**（iOS 语义）—— 不是「外框 + 直角内块」。
 *
 * ⚠️ **为什么不用 `StateBar` 代替**：原型 `.seg` 与 `StateBar` 的形态**不同**
 *    （`.seg` 是「轨道 + 内缩凸起块」，`StateBar` 是「描边 + 青色描边选中项」）。
 *    强行合并会让其中一处变形 → **两个组件并存**，`StateBar` 保留给已有的用法，
 *    本组件是**新增**的统一分段控件。
 */
@Composable
fun SegmentedControl(
    items: List<String>,
    selectedIndex: Int,
    modifier: Modifier = Modifier,
    onSelect: (Int) -> Unit,
) {
    val p = LocalZNotePalette.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            // ⚠️ **轨道底色 = 弱化填充层**（原型的 `--sc-low`）—— 不是描边。
            .clip(RoundedCornerShape(percent = 50))
            .background(p.fillWeak3)
            // ⚠️ **内缩 2dp** —— 原型 `.seg{padding:2px}`：凸起块与轨道之间留一圈。
            .padding(Space.xs),
        horizontalArrangement = Arrangement.spacedBy(Space.xs),
    ) {
        items.forEachIndexed { index, label ->
            val active = index == selectedIndex
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(percent = 50))
                    // ⚠️ **选中块 = 最亮层**（原型的 `--sc-highest`）→ 凸起感。
                    .background(if (active) p.surfaceRaiseStrong else Color.Transparent)
                    .clickable { onSelect(index) }
                    // ⚠️ **上下内距 12dp** —— 原型 2026-11-19 从 7 改到 12：
                    //    原来整块只有 32dp 高，低于 40dp 触控基线。
                    .padding(vertical = Space.md),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = ZNoteType.BodySmall,
                    // ⚠️ **选中态文字用品牌青**（原型的 `--primary`）——
                    //    选中块底已是亮的，再叠容器色会糊成一片。
                    color = if (active) p.brandCyan else p.textSecondary,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}
