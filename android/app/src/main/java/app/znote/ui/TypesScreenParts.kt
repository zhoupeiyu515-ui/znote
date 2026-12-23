@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.znote.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.znote.data.NoteStore
import app.znote.data.TypeOrderStore
import app.znote.model.PropDef
import app.znote.model.TypeDefCodec
import app.znote.model.TypeDraft
import app.znote.model.UiHint
import app.znote.model.ValueOption
import app.znote.model.ValueType
import app.znote.model.Writer
import app.znote.theme.GlassBackdrop
import app.znote.theme.GlassSurface
import app.znote.theme.IconSize
import app.znote.theme.LocalZNotePalette
import app.znote.theme.PropChip
import app.znote.theme.SectionLabel
import app.znote.theme.Sheet
import app.znote.theme.Space
import app.znote.theme.ZNoteButton
import app.znote.theme.ZNoteDialog
import app.znote.theme.ZNoteDialogPrimaryAction
import app.znote.theme.ZNoteDialogTextAction
import app.znote.theme.ZNoteDivider
import app.znote.theme.ZNoteEmptyState
import app.znote.theme.ZNoteIcon
import app.znote.theme.ZNoteSheet
import app.znote.theme.ZNoteTextField
import app.znote.theme.ZNoteTopBar
import app.znote.theme.ZNoteType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 类型页的一行 —— 色点 + 名称 + 「N 个属性 · M 条 · P%」+ type_id 标签 + 占比条。
 *
 * ⚠️ **展示类型名 + 属性数 + 条目数**（`SPEC-screens.md:327` 的硬性要求）。
 * ⚠️ **grip 是排序 / 删除的入口**（原型 `index.html:3162` 的 `typeGrip`）——
 *    它是**点按入口**，不是拖拽（全库无手势基础设施，与 `PlanCard` 同一口径）。
 */
@Composable
internal fun TypeRowCard(
    row: TypeRow,
    percent: Int,
    color: Color,
    onGrip: () -> Unit,
    onEdit: () -> Unit,
) {
    val p = LocalZNotePalette.current
    GlassSurface(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                // V2.70：点行本体 = 编辑类型（grip 的 clickable 在子节点，点击优先消费）
                .clickable(onClick = onEdit)
                .padding(Space.md),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // ⚠️ **grip「⣿」** —— 与 `PlanCard` 的 grip 同一形态（原型 `.prop-row` 的 `⣿`）
                Text(
                    text = "⣿",
                    style = ZNoteType.Body,
                    color = p.textTertiary,
                    modifier = Modifier
                        .width(IconSize.small)
                        .clickable(onClick = onGrip)
                        .semantics { contentDescription = "排序或删除" }
                        .padding(vertical = Space.xs),
                )
                Spacer(Modifier.width(Space.sm))
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .background(color, CircleShape),
                )
                Spacer(Modifier.width(Space.sm))
                Text(
                    text = row.label,
                    style = ZNoteType.Body,
                    color = p.textPrimary,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "${row.propCount} 个属性 · ${row.count} 条 · $percent%",
                    style = ZNoteType.Label,
                    color = p.textSecondary,
                )
            }
            Spacer(Modifier.height(Space.xs))
            Row(
                modifier = Modifier.padding(start = IconSize.small + Space.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = row.typeId,
                    style = ZNoteType.Caption,
                    color = p.textTertiary,
                )
            }
            Spacer(Modifier.height(Space.sm))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(p.fillWeak2),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(percent.coerceIn(0, 100) / 100f)
                        .fillMaxHeight()
                        .background(color),
                )
            }
        }
    }
}

/**
 * 类型色（**数据色**）—— 6 个固定彩点（取自 `prototype/redesign-v2/black-white.html` 的数据色板）。
 *
 * ⚠️ 黑白墨稿里界面色全是墨 / 灰，**彩色只留两处**：危险红 + 这里的类型数据色（只做小圆点）。
 *    它是「数据」不是 UI 配色 → **不随主题明暗变化**（原先是 brandCyan/brandGreen 循环，
 *    色板变灰阶后只剩墨和灰两色，数据色就没了）。
 */
internal val TypeDataColors = listOf(
    Color(0xFF1E7A6C), // 青
    Color(0xFFD08F3C), // 橙
    Color(0xFF8C7BB8), // 紫
    Color(0xFF6E9E7E), // 绿
    Color(0xFF6B8DB8), // 蓝
    Color(0xFFC78A9A), // 粉
)

@Composable
internal fun typeColor(index: Int): Color {
    val palette = TypeDataColors
    return palette[index % palette.size]
}

/** 类型页的一行。 */
internal data class TypeRow(
    /** `type_id` —— ASCII 标识符（排序 / 删除都以它为准）。 */
    val typeId: String,
    val label: String,
    val count: Int,
    /** 属性数 —— 展示要求里的「类型名 + 属性数 + 条目数」。 */
    val propCount: Int,
)

// ---------------------------------------------------------------- 编辑类型（V2.70）

/**
 * 「新增属性」可选的 7 种值类型（V2.71 起补上 ENUM 与 REF）。
 * ENUM 的选项在表单里用「逗号分隔的文字」输入：中文写 label，
 * 存储字面量自动生成 `v1..vN`（`TypeDefCodec.validate` 要求字面量是 ASCII 标识符）。
 */
internal val ADDABLE_VALUE_TYPES = listOf(
    ValueType.TEXT, ValueType.NUM, ValueType.DATE, ValueType.BOOL,
    ValueType.TAGS, ValueType.ENUM, ValueType.REF,
)

/** ValueType 的中文名。 */
internal fun valueTypeLabel(t: ValueType): String = when (t) {
    ValueType.TEXT -> "文本"
    ValueType.NUM -> "数字"
    ValueType.BOOL -> "开关"
    ValueType.DATE -> "日期"
    ValueType.TAGS -> "标签"
    ValueType.REF -> "引用"
    ValueType.ENUM -> "枚举"
}

/** 新增属性时按值类型给一个默认的 ui_hint（用户不选这个技术概念）。 */
internal fun uiHintForType(t: ValueType): UiHint = when (t) {
    ValueType.NUM -> UiHint.COUNTER
    ValueType.TAGS -> UiHint.CHIP
    else -> UiHint.ROW
}
