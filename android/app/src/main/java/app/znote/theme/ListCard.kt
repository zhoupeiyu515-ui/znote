package app.znote.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 分组列表卡 —— **黑白墨稿 `.listcard`**（2026-12-23 · 设计稿 04「我的」/ 16–21 设置子页）。
 *
 * ```
 * .listcard{background:var(--card);border-radius:16px;box-shadow:var(--shadow);padding:2px 14px}
 * .lrow{display:flex;align-items:center;gap:8px;height:34px;font-size:13px}
 * .lrow+.lrow{border-top:1px solid var(--line)}
 * ```
 *
 * 一张白卡装**多行**，行间用 1dp 发丝线 —— 旧的「每项一张 GlassStrip 双行大卡」已淘汰。
 */
@Composable
fun ListCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    GlassSurface(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 4.dp),
            content = content,
        )
    }
}

/**
 * 页脚说明 —— 设计稿 `.foot-note`：居中 · 11sp · 辅灰 · `margin-top:16px`。
 */
@Composable
fun FootNote(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = ZNoteType.Caption.copy(fontSize = 11.sp, lineHeight = 16.sp),
        color = LocalZNotePalette.current.textTertiary,
        textAlign = TextAlign.Center,
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 16.dp),
    )
}

/**
 * 分组小标签 —— 设计稿 `.slabel`（11.5sp / 600 / 辅灰 / 字距 .4）：
 * `margin:14px 4px 6px`。
 *
 * ⚠️ 与 [SectionLabel]（16/700 正文色 · 区标题 `.sec h2`）不是一个东西 —— 不要合并。
 */
@Composable
fun ListSectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = ZNoteType.BodySmall.copy(
            fontSize = 12.sp,
            lineHeight = 16.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.4.sp,
        ),
        color = LocalZNotePalette.current.textTertiary,
        // 设计稿 `margin:14px 4px 6px` → 按 320→407 等比（14→18 / 6→8）
        modifier = modifier.padding(start = 4.dp, end = 4.dp, top = 18.dp, bottom = 8.dp),
    )
}

/**
 * [ListCard] 里的一行（设计稿 `.lrow`）：左 label（13sp / 500）→ 右 meta（11.5sp / 辅灰）→ 14dp chevron。
 *
 * @param showDivider 上方画一条 1dp 发丝线（**组内非首行**传 true；首行 false）
 * @param trailing 行尾控件槽（开关等）—— 给了就不再画 chevron
 * @param onClick 给了才可点（占位行/只读行不给 —— `SPEC-screens.md` 硬性要求 #5 不放可点假入口）
 */
@Composable
fun ListRow(
    label: String,
    modifier: Modifier = Modifier,
    meta: String? = null,
    chevron: Boolean = false,
    trailing: @Composable (() -> Unit)? = null,
    showDivider: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val p = LocalZNotePalette.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (showDivider) Modifier.drawBehind {
                    // `.lrow+.lrow{border-top:1px solid var(--line)}`
                    drawLine(
                        color = p.surfaceLine,
                        start = Offset(0f, 0f),
                        end = Offset(size.width, 0f),
                        strokeWidth = 1.dp.toPx(),
                    )
                } else Modifier,
            )
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            // ⚠️ 行高 44 而不是设计稿 320 画布上的 34 —— 320 → 407dp 屏按 1.29× 等比放大
            //    （34 × 1.29 ≈ 44），同时满足 44dp 最小触控高度。真机 0.21.0 上 34dp 显得挤。
            .height(44.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = ZNoteType.Body.copy(
                fontSize = 14.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.Medium,
            ),
            color = p.textPrimary,
        )
        Spacer(Modifier.weight(1f))
        if (meta != null) {
            Text(
                text = meta,
                style = ZNoteType.Caption.copy(fontSize = 12.sp, lineHeight = 16.sp),
                color = p.textTertiary,
            )
            Spacer(Modifier.width(2.dp))
        }
        if (trailing != null) {
            Spacer(Modifier.width(4.dp))
            trailing()
        } else if (chevron) {
            ZNoteIconView(
                icon = ZNoteIcon.CHEVRON,
                size = 16.dp,
                tint = p.textTertiary,
            )
        }
    }
}

/**
 * 身份卡 / 盾牌卡 —— 设计稿 `.idcard`（04 我的 · 20 同步与加密 · 21 关于与更新）。
 *
 * ```
 * .idcard{display:flex;align-items:center;gap:12px;border-radius:16px;padding:14px}
 * .shield{width:40px;height:40px;border-radius:12px;background:var(--teal-tint);color:var(--teal)}
 * b{font-size:13.5px;font-weight:600}  span{font-size:11.5px;color:var(--ink2)}
 * ```
 */
@Composable
fun IdentityCard(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
) {
    val p = LocalZNotePalette.current
    GlassSurface(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .width(40.dp)
                    .height(40.dp)
                    .background(p.surfaceTint, androidx.compose.foundation.shape.RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center,
            ) {
                ZNoteIconView(
                    icon = ZNoteIcon.SHIELD,
                    size = 22.dp,
                    tint = p.brandCyan,
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = ZNoteType.Body.copy(
                        fontSize = 13.5.sp,
                        lineHeight = 19.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = p.textPrimary,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = ZNoteType.BodySmall.copy(fontSize = 11.5.sp, lineHeight = 16.sp),
                    color = p.textSecondary,
                )
            }
        }
    }
}
