package app.znote.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import app.znote.core.ExportBridge
import app.znote.data.BackupStore
import app.znote.data.NoteStore
import app.znote.theme.GlassBackdrop
import app.znote.theme.LocalZNotePalette
import app.znote.theme.Space
import app.znote.theme.SegmentedControl
import app.znote.theme.ZNoteButton
import app.znote.theme.ZNoteChip
import app.znote.theme.ZNoteEmptyState
import app.znote.theme.ZNoteIcon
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
    // 待写入的文件文本 —— 用户选定保存位置（SAF）后由回调写入
    var pendingText by remember { mutableStateOf<String?>(null) }

    val palette = LocalZNotePalette.current
    val context = LocalContext.current
    val coroScope = rememberCoroutineScope()
    val backupStore = remember { BackupStore(context) }
    var lastBackupAt by remember { mutableLongStateOf(backupStore.lastBackupAt) }

    // ⚠️ SAF 的 `CreateDocument` 的 MIME 在构造期固定 → 两种格式各一个 launcher。
    //    这是 C-8.2 方案 A 的落点：导出 = 把**明文快照文件**写到**用户自己选的位置**
    //    （不得写进应用私有目录 —— 那等于没导出）。
    fun onSaveResult(uri: Uri?) {
        val text = pendingText
        pendingText = null
        if (uri == null || text == null) {
            // 用户取消文件选择 —— 不是失败
            snackbar.show("已取消导出")
            return
        }
        coroScope.launch {
            val ok = runCatching {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(text.toByteArray(Charsets.UTF_8))
                        out.flush()
                    } ?: error("无法打开所选位置")
                }
            }.isSuccess
            if (ok) {
                val now = System.currentTimeMillis()
                backupStore.lastBackupAt = now
                lastBackupAt = now
                failed = false
                snackbar.show("已保存导出文件")
            } else {
                failed = true
                snackbar.show("写入失败：请换个位置再试")
            }
        }
    }

    val jsonSaver = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri -> onSaveResult(uri) }
    val mdSaver = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/markdown"),
    ) { uri -> onSaveResult(uri) }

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
                .statusBarsPadding()
                .navigationBarsPadding()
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
            // ⚠️ **收编到 `SegmentedControl`**（T-P1-20）—— 原来是手写的 chip 行，
            //    与 `StateBar` / `InboxScreen` 的实现各写各的。
            SegmentedControl(
                items = ExportFormat.entries.map { it.label },
                selectedIndex = ExportFormat.entries.indexOf(format),
                modifier = Modifier.padding(top = Space.sm),
                onSelect = { format = ExportFormat.entries[it] },
            )

            Spacer(Modifier.height(Space.md))

            Text(
                text = "范围",
                style = ZNoteType.Label,
                color = palette.textSecondary,
            )
            SegmentedControl(
                items = ExportScope.entries.map { it.label },
                selectedIndex = ExportScope.entries.indexOf(scope),
                modifier = Modifier.padding(top = Space.sm),
                onSelect = { scope = ExportScope.entries[it] },
            )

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
                blockCount == 0 -> ZNoteEmptyState(
                    title = "还没有可导出的内容",
                    description = "先记几条，再回来导出。",
                    icon = ZNoteIcon.INBOX,
                )
                else -> Column {
                    Text(
                        text = "将导出 $blockCount 条（含回收站）。",
                        style = ZNoteType.Body,
                        color = palette.textSecondary,
                    )
                    if (lastBackupAt > 0) {
                        Text(
                            text = "上次导出：${exportTimeLabel(lastBackupAt)}",
                            style = ZNoteType.Body,
                            color = palette.textTertiary,
                            modifier = Modifier.padding(top = Space.xs),
                        )
                    }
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
                                    pendingText = text
                                    val name = exportFileName(
                                        isJson = picked == ExportFormat.JSON,
                                        nowMillis = System.currentTimeMillis(),
                                    )
                                    // 交给系统文件选择器（SAF）—— 用户自己决定存到哪
                                    if (picked == ExportFormat.JSON) jsonSaver.launch(name)
                                    else mdSaver.launch(name)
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
            Text(
                text = "导出文件会保存到你选择的位置（明文快照，请自行妥善保管）。",
                style = ZNoteType.Body,
                color = palette.textTertiary,
            )
        }
    }
}
