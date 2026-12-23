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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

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
    /** true = 撑满（设置页那种）；false = 包住内容的居中窄胶囊（墨稿 01/03 的形态）。 */
    fillWidth: Boolean = true,
    onSelect: (Int) -> Unit,
) {
    val p = LocalZNotePalette.current
    Row(
        modifier = modifier
            .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier)
            // 黑白墨稿（2026-12-23）：白轨道 + 轻影 + 浅灰选中块（原「灰轨道 + 白凸块」在
            // 新色板下 fillWeak3 与 surfaceRaiseStrong 都是纯白 → 选中态看不见，已换）
            .shadow(elevation = 2.dp, shape = RoundedCornerShape(percent = 50), clip = false)
            .clip(RoundedCornerShape(percent = 50))
            .background(p.surfaceRaise)
            // 内缩 4dp —— 凸起块与轨道之间留一圈。
            .padding(Space.xs),
        horizontalArrangement = Arrangement.spacedBy(Space.xs),
    ) {
        items.forEachIndexed { index, label ->
            val active = index == selectedIndex
            Box(
                modifier = Modifier
                    .then(if (fillWidth) Modifier.weight(1f) else Modifier)
                    .clip(RoundedCornerShape(percent = 50))
                    // 选中块 = 浅灰底（墨 9% wash）→ 白轨道上能读出来，又不抢
                    .background(if (active) p.surfaceSoft else Color.Transparent)
                    .clickable { onSelect(index) }
                    // ⚠️ **上下内距 12dp** —— 原型 2026-11-19 从 7 改到 12：
                    //    原来整块只有 32dp 高，低于 40dp 触控基线。
                    .padding(vertical = Space.md, horizontal = if (fillWidth) 0.dp else 20.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    // 黑白墨稿 `.seg span`：12.5px / 500（未选）· 600（选中 `.seg span.on`）
                    style = ZNoteType.BodySmall.copy(
                        fontSize = 12.5.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                    ),
                    // 选中态文字 = 墨（brandCyanInk）
                    color = if (active) p.brandCyanInk else p.textSecondary,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}
