package app.znote.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 属性行 —— **T-P0-24**（原型 `prototype/legacy/index.html:1547-1553` + `:2918-2928`）。
 *
 * ## 形态（原型为准，D61）
 *
 * ```
 * .prop{display:flex;align-items:center;gap:var(--space-md);padding:12px 0}
 * .prop .k{font-size:14px;color:var(--on-surface-variant);width:76px;flex:0 0 76px}
 * .prop .v{flex:1;font-size:14px;color:var(--on-surface);display:flex;align-items:center;gap:8px;flex-wrap:wrap}
 * .prop .v.emptyv{color:var(--outline)}
 * .prop .chev{width:20px;height:20px;fill:var(--outline);flex:0 0 20px}
 * ```
 *
 * 即：**标签列定宽 76dp + 值列自适应 + 右侧 20dp 尖角**。
 * 空值显示「未设置」并用弱化色（`outline`）。
 *
 * ⚠️ **标签列必须定宽** —— 若让标签自适应宽度，值列的左边缘会随标签字数跳动
 *    （「截止」两字与「来源」两字还行，「AI 建议」四个字就会把整行的值顶右）→
 *    多行属性纵向对不齐。原型用 `flex:0 0 76px` 钉死，本组件照做。
 */
@Composable
fun PropRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    empty: Boolean = false,
    /** 是否显示右侧进入箭头 —— 原型 `opt.chev !== false` 时显示。 */
    showChevron: Boolean = true,
    /** 值列的额外内容（标签胶囊 / 状态点等）—— 排在文字之前。 */
    leading: @Composable (() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    val p = LocalZNotePalette.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            // ⚠️ **黑白墨稿 05 `.arow`**：行高 36（13sp 字 + 上下 9dp）；旧值 12dp 上下内距 → 45 高。
            .padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = ZNoteType.Body.copy(fontSize = 13.sp, lineHeight = 18.sp),
            color = p.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.width(PropRow.labelWidth),
        )
        Spacer(Modifier.width(Space.md))
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.sm),
        ) {
            leading?.invoke()
            Text(
                text = value,
                // 设计稿 `.arow .v{font-weight:500}` · 13px
                style = ZNoteType.Body.copy(
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    fontWeight = FontWeight.Medium,
                ),
                // ⚠️ **空值用弱化色** —— 原型 `.prop .v.emptyv{color:var(--outline)}`。
                color = if (empty) p.textTertiary else p.textPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (showChevron) {
            Spacer(Modifier.width(Space.sm))
            ZNoteIconView(
                icon = ZNoteIcon.CHEVRON,
                // 设计稿 `.lrow .chev` 14px · 辅灰
                size = 14.dp,
                tint = p.textTertiary,
            )
        }
    }
}

/**
 * 属性行之间的**发丝分隔线** —— 原型 `.prop-row{border-bottom:1px solid var(--outline-variant)}`。
 *
 * ⚠️ 原型的 `.prop-row` 只加在**类型管理页 / 属性定义页**的属性行上
 *    （`index.html:3161` · `:3241`），S05 详情页的属性行**不分隔**。
 *    本组件默认**不画线**，需要时显式调用。
 */
@Composable
fun PropRowDivider(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(LocalZNotePalette.current.surfaceLine),
    )
}

/**
 * 属性的**胶囊区**内容 —— 状态胶囊 / 标签胶囊横排（`SPEC-editor.md` §3.1 的胶囊区）。
 *
 * ⚠️ 胶囊区与详情区的区别：胶囊区是「**行内标签**」（`.tag`），详情区是「标签 + 值两列」。
 *    二者由 `ui_hint` 决定（`Badge` / `Chip` → 胶囊区；`Row` / `Counter` → 详情区），
 *    **不在本组件里判断** —— 判断在详情页（按 `type_def` 渲染）。
 */
@Composable
fun PropChip(
    text: String,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val p = LocalZNotePalette.current
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(Radius.control)
    Box(
        modifier = modifier
            .clip(shape)
            .background(if (selected) p.surfaceSoft else p.fillWeak3)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = Space.md, vertical = Space.xs),
    ) {
        Text(
            text = text,
            style = ZNoteType.Label,
            color = if (selected) p.brandCyanInk else p.textSecondary,
        )
    }
}
