package app.znote.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import app.znote.core.ExportBridge
import app.znote.data.NoteStore
import app.znote.theme.GlassBackdrop
import app.znote.theme.LocalZNotePalette
import app.znote.theme.Space
import app.znote.theme.ZNoteButton
import app.znote.theme.ZNoteChip
import app.znote.theme.ZNoteTopBar
import app.znote.theme.ZNoteType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** 导出格式。 */
private enum class ExportFormat(val label: String) {
    MARKDOWN("Markdown"),
    JSON("JSON"),
}

/** 导出范围。 */
private enum class ExportScope(val label: String) {
    ALL("全部"),
    BY_TYPE("按类型"),
}

/**
 * S18 · 导出 —— **Markdown / JSON**（`SPEC-screens.md` S18 · `SPEC-core-model.md` §11.5）。
 *
 * ## 四态（`SPEC-screens.md` §5 状态覆盖矩阵）
 *
 * ① 正常 ② **无可导出内容** ③ **导出中** ④ **导出失败**
 *
 * ## 铁律
 *
 * - **导出是单向的**（v1 不做导入回填）—— 但 JSON 的完整性是为将来留的。
 * - **不设门槛**（P7）：随时可拿走全部数据。
 * - ⚠️ **导出文件是明文** —— 里面是用户写的一切。
 */
@Composable
fun ExportScreen(
    store: NoteStore,
    snackbar: SnackbarController,
    onBack: () -> Unit,
) {
    var format by remember { mutableStateOf(ExportFormat.MARKDOWN) }
    var scope by remember { mutableStateOf(ExportScope.ALL) }
    var typeId by remember { mutableStateOf<String?>(null) }
    var exporting by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var blockCount by remember { mutableIntStateOf(0) }
    var typeIds by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }

    val palette = LocalZNotePalette.current
    val context = LocalContext.current
    val coroScope = rememberCoroutineScope()

    // ⚠️ **查库在 IO 线程** —— `remember { store.allTypesForExport() }` 会在**组合期**
    //    查库（主线程）→ 卡顿。
    LaunchedEffect(Unit) {
        val types = withContext(Dispatchers.IO) { store.allTypesForExport() }
        typeIds = types.map { it.typeId to it.label }
        blockCount = withContext(Dispatchers.IO) { store.allBlocksForExport().size }
    }

    GlassBackdrop(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = Space.lg)
                .verticalScroll(rememberScrollState()),
        ) {
            ZNoteTopBar(title = "导出", onBack = onBack)

            Spacer(Modifier.height(Space.md))

            Text(
                text = "格式",
                style = ZNoteType.Label,
                color = palette.textSecondary,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(Space.sm),
                modifier = Modifier.padding(top = Space.sm),
            ) {
                for (f in ExportFormat.entries) {
                    ZNoteChip(
                        text = f.label,
                        selected = format == f,
                        onClick = { format = f },
                    )
                }
            }

            Spacer(Modifier.height(Space.md))

            Text(
                text = "范围",
                style = ZNoteType.Label,
                color = palette.textSecondary,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(Space.sm),
                modifier = Modifier.padding(top = Space.sm),
            ) {
                for (s in ExportScope.entries) {
                    ZNoteChip(
                        text = s.label,
                        selected = scope == s,
                        onClick = { scope = s },
                    )
                }
            }

            if (scope == ExportScope.BY_TYPE && typeIds.isNotEmpty()) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(Space.sm),
                    modifier = Modifier.padding(top = Space.sm),
                ) {
                    for ((id, label) in typeIds) {
                        ZNoteChip(
                            text = label,
                            selected = typeId == id,
                            onClick = { typeId = id },
                        )
                    }
                }
            }

            Spacer(Modifier.height(Space.lg))

            when {
                exporting -> Text(
                    text = "导出中…",
                    style = ZNoteType.Body,
                    color = palette.textTertiary,
                )
                failed -> Column {
                    Text(
                        text = "导出失败",
                        style = ZNoteType.Body,
                        color = palette.textPrimary,
                    )
                    Text(
                        text = "再试一次；如果一直失败，可能是本地库读不出来。",
                        style = ZNoteType.Body,
                        color = palette.textSecondary,
                        modifier = Modifier.padding(top = Space.sm),
                    )
                }
                // ⚠️ **空态必须给出下一步动作**（硬性要求 #5：不得是死路）
                blockCount == 0 -> Column {
                    Text(
                        text = "还没有可导出的内容",
                        style = ZNoteType.Body,
                        color = palette.textPrimary,
                    )
                    Text(
                        text = "先记几条，再回来导出。",
                        style = ZNoteType.Body,
                        color = palette.textSecondary,
                        modifier = Modifier.padding(top = Space.sm),
                    )
                }
                else -> Column {
                    Text(
                        text = "将导出 $blockCount 条（含回收站）。",
                        style = ZNoteType.Body,
                        color = palette.textSecondary,
                    )
                    Spacer(Modifier.height(Space.md))
                    ZNoteButton(
                        text = "导出 ${format.label}",
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            exporting = true
                            failed = false
                            val scopeType = if (scope == ExportScope.BY_TYPE) typeId else null
                            val picked = format
                            // ⚠️ **IO 在后台** —— 导出要读全库 + 渲染，不能在主线程；
                            //    也**不用 `runBlocking`**（那会把主线程卡住）。
                            coroScope.launch {
                                val result = runCatching {
                                    withContext(Dispatchers.IO) {
                                        val types = store.allTypesForExport()
                                        val blocks = store.allBlocksForExport(typeFilter = scopeType)
                                        val now = System.currentTimeMillis()
                                        val local = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
                                            .withZone(ZoneId.systemDefault())
                                            .format(Instant.ofEpochMilli(now))
                                        when (picked) {
                                            ExportFormat.MARKDOWN -> ExportBridge.toMarkdown(
                                                types = types,
                                                blocks = blocks,
                                                exportedAt = now,
                                                exportedAtLocal = local,
                                                typeFilter = scopeType,
                                            )
                                            ExportFormat.JSON -> ExportBridge.toJson(
                                                types = types,
                                                blocks = blocks,
                                                exportedAt = now,
                                                exportedAtLocal = local,
                                                typeFilter = scopeType,
                                            )
                                        }
                                    }
                                }
                                exporting = false
                                result.onSuccess { text ->
                                    shareExport(context, text, picked.label)
                                    snackbar.show("已生成导出文件")
                                }.onFailure { error ->
                                    failed = true
                                    snackbar.show("导出失败：${error.message ?: "未知原因"}")
                                }
                            }
                        },
                    )
                }
            }

            Spacer(Modifier.height(Space.lg))

            Text(
                text = "导出是单向的（v1 不做导入回填）。不设门槛 —— 随时可拿走全部数据。",
                style = ZNoteType.Body,
                color = palette.textTertiary,
            )
        }
    }
}

/**
 * 把导出内容交给系统分享 / 文件选择器。
 *
 * ⚠️ **不得把导出文件写进应用私有目录** —— 那等于没导出（用户拿不到）。
 * 走系统分享面板是最直接的「用户自己决定存到哪」。
 */
private fun shareExport(context: Context, text: String, formatLabel: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = if (formatLabel == "JSON") "application/json" else "text/markdown"
        putExtra(Intent.EXTRA_SUBJECT, "Z-Note 导出")
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(
        Intent.createChooser(intent, "导出到").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        },
    )
}
