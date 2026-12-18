package app.znote.theme

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign

/**
 * 空状态 —— **T-P1-22**（原型 `prototype/legacy/index.html:691-694`）。
 *
 * ## 形态（原型为准，D61）
 *
 * ```
 * .empty{padding:56px var(--space-xl);text-align:center;display:flex;flex-direction:column;align-items:center;gap:var(--space-sm)}
 * .empty svg{width:48px;height:48px;fill:var(--outline);margin-bottom:var(--space-sm)}
 * .empty .t{font-size:16px;color:var(--on-surface)}
 * .empty .d{font-size:13px;color:var(--on-surface-variant);line-height:1.6}
 * ```
 *
 * 即：**48dp 图标 + 16sp 标题 + 13sp 说明**，整体居中。
 *
 * ⚠️ **必须给出下一步动作**（`SPEC-screens.md` §3.2 硬性要求 #5：不得是死路）——
 *    可选的 [action] 槽就是为此存在的（原型的空态是纯展示，但 App 侧要求可行动）。
 */
@Composable
fun ZNoteEmptyState(
    title: String,
    modifier: Modifier = Modifier,
    description: String? = null,
    icon: ZNoteIcon = ZNoteIcon.INBOX,
    /** 可选行动 —— 空状态不能是死路。 */
    action: @Composable (() -> Unit)? = null,
) {
    val p = LocalZNotePalette.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = Space.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        ZNoteIconView(
            icon = icon,
            size = IconSize.large,
            tint = p.edgePill,
        )
        Spacer(Modifier.height(Space.md))
        Text(
            text = title,
            style = ZNoteType.Subtitle,
            color = p.textPrimary,
            textAlign = TextAlign.Center,
        )
        if (description != null) {
            Spacer(Modifier.height(Space.sm))
            Text(
                text = description,
                style = ZNoteType.BodySmall,
                color = p.textSecondary,
                textAlign = TextAlign.Center,
            )
        }
        if (action != null) {
            Spacer(Modifier.height(Space.lg))
            action()
        }
    }
}
