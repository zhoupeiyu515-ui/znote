package app.znote.theme

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/**
 * 自建对话框 —— **T-P1-19**（原型 `prototype/legacy/index.html:1499-1507`）。
 *
 * ## 形态（原型为准，D61）
 *
 * ```
 * .dialog{
 *   position:absolute;z-index:22;left:50%;top:50%;transform:translate(-50%,-50%) scale(.9);
 *   width:280px;background:var(--sc-high);border-radius:28px;padding:24px;
 * }
 * .dialog .t{font-size:22px;font-weight:400;color:var(--on-surface);margin-bottom:12px}
 * .dialog .c{font-size:14px;line-height:1.6;color:var(--on-surface-variant);margin-bottom:20px}
 * .dialog .acts{display:flex;justify-content:flex-end;gap:8px}
 * ```
 *
 * 即：**遮罩 + 居中 280dp 卡片 + 28dp 圆角 + 24dp 内距 + 22sp 标题 + 14sp 正文 + 右对齐动作区**。
 *
 * ⚠️ **不用 M3 `AlertDialog`** —— D35 纪律「视觉层全自建」：M3 对话框的形状、
 *    配色、按钮排布全是 M3 规范，与本项目的自建字阶 / 固定色板不一致。
 *
 * ⚠️ **遮罩必须能吃掉点击**（原型 `.scrim{...}`）→ 点遮罩 = 取消。
 */
@Composable
fun ZNoteDialog(
    title: String,
    modifier: Modifier = Modifier,
    /** 正文 —— 可空（原型 `.c` 是可选的）。 */
    body: String? = null,
    onDismiss: () -> Unit,
    /**
     * 正文下方的**自定义内容槽** —— 列表、输入框等结构化内容走这里。
     *
     * ⚠️ **为什么需要它**：原型的 `.dialog` 只画了标题 / 正文 / 动作区，
     *    但「视图清单」这类内容是**一列可点项**，塞进 `body`（纯文本）表达不了。
     */
    content: @Composable (() -> Unit)? = null,
    actions: @Composable () -> Unit = {},
) {
    val p = LocalZNotePalette.current
    // ⚠️ **返回键先关弹层**（V2.82）—— 原来没有 BackHandler，返回事件直接落到
    //    NavHost → 从「我的」整屏弹回「今日」（`popUpTo(HOME)`），弹层被连带销毁。
    //    弹窗必须先吃掉一次返回：只关自己，留在当前屏。
    BackHandler(onBack = onDismiss)
    Box(
        modifier = modifier
            .fillMaxSize()
            // ⚠️ **遮罩色用 `overlayScrim`** —— token 里有专门的浮层遮罩色，
            //    不用纯黑（纯黑在深色主题下会把整个屏压死）。
            .background(p.overlayScrim)
            .clickable(onClick = onDismiss),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .width(Dialog.width)
                .clip(RoundedCornerShape(Radius.sheet))
                // ⚠️ **实底**：`surfaceRaiseStrong` 是「叠加提亮」的半透明色（深色 8.6% 白 /
                //    浅色 80% 白）→ 当弹窗底会透出背后的内容。弹层底用 `overlaySheet`
                //    （深 #121218 / 浅白，不透明）+ 一道细玻璃边（V2.82）。
                .background(p.overlaySheet)
                .border(1.dp, p.glassHair, RoundedCornerShape(Radius.sheet))
                .padding(Space.xl)
                // ⚠️ **点击卡片内容不许关闭** —— 原型的 `.dialog` 是独立层，
                //    点卡片内部不应触发遮罩的关闭（否则没法选中正文里的文字）。
                .clickable(enabled = false) {},
        ) {
            Text(
                text = title,
                style = ZNoteType.Title,
                color = p.textPrimary,
            )
            if (body != null) {
                Spacer(Modifier.height(Space.md))
                Text(
                    text = body,
                    style = ZNoteType.Body,
                    color = p.textSecondary,
                )
            }
            if (content != null) {
                content()
            }
            Spacer(Modifier.height(Space.xl))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Space.sm, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                actions()
            }
        }
    }
}

/**
 * 对话框的动作按钮 —— **文字型**（原型 `.dialog .acts` 里的次要动作）。
 *
 * ⚠️ 原型的动作区是**右对齐**的（`justify-content:flex-end`）→ 动作由调用方排序。
 */
@Composable
fun ZNoteDialogTextAction(
    text: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val p = LocalZNotePalette.current
    Text(
        text = text,
        style = ZNoteType.Body,
        color = p.textSecondary,
        textAlign = TextAlign.Center,
        modifier = modifier
            .clip(RoundedCornerShape(Radius.control))
            .clickable(onClick = onClick)
            .padding(horizontal = Space.md, vertical = Space.sm),
    )
}

/**
 * 对话框的动作按钮 —— **主操作型**（原型 `.dialog .acts` 里的确认动作）。
 *
 * ⚠️ 主操作用**青色**（D62：主操作用 `--primary`）。
 */
@Composable
fun ZNoteDialogPrimaryAction(
    text: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val p = LocalZNotePalette.current
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(Radius.control))
            .background(p.brandCyan)
            .clickable(onClick = onClick)
            .padding(horizontal = Space.lg, vertical = Space.sm),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = ZNoteType.Label,
            color = p.brandOnCyan,
        )
    }
}

/** 对话框遮罩的默认色（供单独使用）。 */
@Composable
fun dialogScrimColor(): Color = LocalZNotePalette.current.overlayScrim
