package app.znote.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.znote.data.NoteStore
import app.znote.theme.Dock
import app.znote.theme.GlassBackdrop
import app.znote.theme.GlassSurface
import app.znote.theme.LocalZNotePalette
import app.znote.theme.Masthead
import app.znote.theme.SectionLabel
import app.znote.theme.Space
import app.znote.theme.ZNoteType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 类型 —— 底栏一级页。
 *
 * **结构照 `prototype/architecture.html` ③ 类型**：
 * 类型分布（色点 + 条数占比 + 进度条）→ 清单同源，不重复列两遍。
 *
 * 类型定义是**数据**（`type_def` 表），不是代码常量（`CLAUDE.md` §3.2）——
 * 这里只读取，不复制任何规则。
 */
@Composable
fun TypesScreen(
    store: NoteStore,
    refreshToken: Int,
    modifier: Modifier = Modifier,
) {
    var rows by remember { mutableStateOf<List<TypeRow>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }
    val palette = LocalZNotePalette.current

    LaunchedEffect(refreshToken) {
        rows = withContext(Dispatchers.IO) {
            store.allTypesForExport()
                .map { type ->
                    TypeRow(
                        label = type.label.ifBlank { type.typeId },
                        count = store.countByType(type.typeId),
                    )
                }
                .sortedByDescending { it.count }
        }
        loaded = true
    }

    val total = rows.sumOf { it.count }

    GlassBackdrop(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(horizontal = Space.lg)
                .padding(bottom = Dock.height + Dock.bottomMargin + Space.md),
        ) {
            Spacer(Modifier.height(Space.md))

            Masthead(
                title = "类型",
                subtitle = "类型即数据 · 可增删改排序 · 零发版",
                index = "03 / 03",
            )

            Spacer(Modifier.height(Space.lg))

            when {
                !loaded -> Unit
                rows.isEmpty() -> Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Spacer(Modifier.height(Space.xxl))
                    Text(
                        text = "还没有类型",
                        style = ZNoteType.Title,
                        color = palette.textPrimary,
                    )
                }

                else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                    item(key = "types-head") {
                        SectionLabel(
                            text = "类型分布",
                            trailing = "$total 条",
                            modifier = Modifier.padding(bottom = Space.xs),
                        )
                    }
                    itemsIndexed(rows, key = { _, row -> row.label }) { index, row ->
                        DistributionRow(
                            label = row.label,
                            count = row.count,
                            percent = if (total > 0) {
                                (row.count * 100.0 / total).toInt()
                            } else {
                                0
                            },
                            color = typeColor(index),
                        )
                    }
                }
            }
        }
    }
}

/**
 * 类型色 —— 按**显示顺序**循环取色（琥珀 / 青 / 绿）。
 *
 * 类型本身没有颜色字段（`type_def` 里不存颜色，避免把展示属性塞进数据），
 * 所以颜色只能由位置决定；超过 3 个类型后循环复用。
 */
@Composable
private fun typeColor(index: Int): Color {
    val p = LocalZNotePalette.current
    val palette = listOf(p.brandAmber, p.brandCyan, p.brandGreen)
    return palette[index % palette.size]
}

/** 分布一行：色点 + 名称 + 「N 条 · P%」+ 进度条。 */
@Composable
private fun DistributionRow(
    label: String,
    count: Int,
    percent: Int,
    color: Color,
) {
    val p = LocalZNotePalette.current
    GlassSurface(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(Space.md)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .background(color, CircleShape),
                )
                Spacer(Modifier.width(Space.sm))
                Text(text = label, style = ZNoteType.Body, color = p.textPrimary)
                Spacer(Modifier.weight(1f))
                Text(
                    text = "$count 条 · $percent%",
                    style = ZNoteType.Label,
                    color = p.textSecondary,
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

/** 类型页的一行。 */
private data class TypeRow(val label: String, val count: Int)
