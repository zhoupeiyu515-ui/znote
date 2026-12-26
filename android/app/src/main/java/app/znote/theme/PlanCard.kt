package app.znote.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * 计划卡 —— 今日屏「今日」页签的单条 —— **T-P0-08**（原型 `index.html:2521-2539` 的 `planCard`）。
 *
 * ## 形态（原型逐项）
 *
 * ```
 * .card (display:flex; gap:12px; align-items:flex-start)    ← done 时整卡 opacity:.55
 *   ├ grip「⣿」 (flex:0 0 20px; color:outline; cursor:grab)   ← 点按开「调整顺序」半屏
 *   ├ 内容列 (flex:1; min-width:0)                             ← 点按进详情
 *   │   ├ .hd 标题 (15px/500；done 时 line-through)
 *   │   ├ .bd 正文 (13px；有才渲染，最多两行)
 *   │   └ .meta 胶囊：优先级 · 预估 · 截止日
 *   └ 右侧状态点 (点按切换完成 / 恢复)
 * ```
 *
 * ## 为什么单独一个组件（不复用 `GlassStrip`）
 *
 * `GlassStrip` 是「类型标签 + 标题 + 一行元信息 + 尾部」的列表条 —— 它没有左侧槽位、
 * 不能给标题加删除线、也不能放一排胶囊。硬塞 4 个可选参数进去会把一个 8 屏共用的
 * 组件改成「什么都能装」→ 每个调用方都要读 4 个参数才知道自己在渲染什么。
 * 计划卡的形态是**原型里独立存在的一块**，所以独立成组件。
 *
 * ⚠️ **不是拖拽**：grip 只是**点按入口**（原型 `planGrip` / `planMove` 就是两个按钮），
 *    全库无 `touchstart/move` 手势基础设施 —— 不擅自发明手势。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlanCard(
    title: String,
    body: String,
    /** 元信息胶囊（优先级 / 预估 / 截止日）—— 空列表则不渲染这一行。 */
    chips: List<String>,
    /** 已完成 —— 标题加删除线 + 整卡弱化（原型 `opacity:.55`）。 */
    done: Boolean,
    onOpen: () -> Unit,
    onGrip: () -> Unit,
    onToggleStatus: () -> Unit,
    modifier: Modifier = Modifier,
    /** 状态点文案（`null` = 不渲染状态点，例如没有 status 属性的块）。 */
    statusLabel: String? = null,
    /** 状态点颜色（`null` → 用弱化色；调用方通常传 `statusColorOf(status)`）。 */
    statusColor: Color? = null,
) {
    val p = LocalZNotePalette.current
    GlassSurface(
        modifier = modifier
            .fillMaxWidth()
            // ⚠️ 弱化的是**整张卡**（原型写在外层 div 的 inline style），不是只弱化标题
            .alpha(if (done) 0.55f else 1f),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Space.lg, vertical = Space.md),
            horizontalArrangement = Arrangement.spacedBy(Space.md),
        ) {
            Text(
                text = "⣿",
                style = ZNoteType.Body,
                color = p.textTertiary,
                modifier = Modifier
                    // 原型 `flex:0 0 20px`
                    .width(IconSize.small)
                    .clickable(onClick = onGrip)
                    .semantics { contentDescription = "调整顺序" }
                    .padding(vertical = Space.xs),
            )

            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable(onClick = onOpen),
            ) {
                Text(
                    text = title,
                    style = ZNoteType.Subtitle,
                    color = p.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    // 原型：`.hd` 里 done 时 text-decoration:line-through
                    textDecoration = if (done) TextDecoration.LineThrough else null,
                )
                if (body.isNotBlank()) {
                    Spacer(Modifier.height(Space.xs))
                    Text(
                        text = body,
                        style = ZNoteType.BodySmall,
                        color = p.textSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (chips.isNotEmpty()) {
                    Spacer(Modifier.height(Space.sm))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                        for (chip in chips) {
                            // 只读展示 —— `PropChip` 的 `onClick` 缺省为 null（不是死按钮）
                            PropChip(text = chip)
                        }
                    }
                }
            }

            // 0.24.1 · A（勾掉待办没有勾选框）：
            //   卡片右侧固定位置放勾选控件（可见、可点、热区 48dp）；
            //   原「点状态文字切换」保留不删 —— 两个入口走同一个 onToggleStatus。
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(Radius.control))
                        .clickable(onClick = onToggleStatus)
                        .semantics { contentDescription = if (done) "标记为未完成" else "标记为完成" },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (done) p.brandCyan else Color.Transparent)
                            .border(
                                width = 1.8.dp,
                                color = if (done) p.brandCyan else p.edgePill,
                                shape = RoundedCornerShape(6.dp),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (done) {
                            ZNoteIconView(
                                icon = ZNoteIcon.CHECK,
                                size = 14.dp,
                                tint = p.brandOnCyan,
                                strokeWidth = 2.6f,
                            )
                        }
                    }
                }
                if (statusLabel != null) {
                    Box(
                        modifier = Modifier
                            .clickable(onClick = onToggleStatus)
                            .semantics { contentDescription = "切换完成状态" }
                            .padding(vertical = Space.xs),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        StatusDot(label = statusLabel, color = statusColor ?: p.textTertiary)
                    }
                }
            }
        }
    }
}

/**
 * 「今日」页签的统计行 —— 原型 `index.html:2616-2620`。
 *
 * 三段：`N 项` · `N 已完成` · `预计 X`（数字用主文字色、说明用次文字色）。
 * ⚠️ 「预计」是**标签在前**（原型就是 `预计 <b>X</b>`），另两段是数字在前 —— 不改顺序。
 */
@Composable
fun PlanStatRow(
    total: Int,
    done: Int,
    est: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Space.xl),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StatPart(value = total.toString(), label = "项")
        StatPart(value = done.toString(), label = "已完成")
        StatPart(value = est, label = "预计", labelFirst = true)
    }
}

@Composable
private fun StatPart(
    value: String,
    label: String,
    labelFirst: Boolean = false,
) {
    val p = LocalZNotePalette.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (labelFirst) {
            Text(text = label, style = ZNoteType.BodySmall, color = p.textSecondary)
            Spacer(Modifier.width(Space.xs))
        }
        Text(
            text = value,
            style = ZNoteType.BodySmall.copy(fontWeight = FontWeight.SemiBold),
            color = p.textPrimary,
        )
        if (!labelFirst) {
            Spacer(Modifier.width(Space.xs))
            Text(text = label, style = ZNoteType.BodySmall, color = p.textSecondary)
        }
    }
}
