@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.znote.ui

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import app.znote.core.ExportBridge
import app.znote.data.BackupStore
import app.znote.data.ImportArchive
import app.znote.data.ImportPlan
import app.znote.data.NoteStore
import app.znote.theme.GlassBackdrop
import app.znote.theme.ListCard
import app.znote.theme.ListRow
import app.znote.theme.ListSectionLabel
import app.znote.theme.LocalZNotePalette
import app.znote.theme.Space
import app.znote.theme.SegmentedControl
import app.znote.theme.ZNoteButton
import app.znote.theme.ZNoteChip
import app.znote.theme.ZNoteDialog
import app.znote.theme.ZNoteDialogPrimaryAction
import app.znote.theme.ZNoteDialogTextAction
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
import app.znote.data.importArchive
import app.znote.data.planImport
import app.znote.data.allBlocksForExport
import app.znote.data.allTypesForExport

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
 * S18 · 导出 / 导入 —— **Markdown / JSON**（`SPEC-screens.md` S18 ·
 * `SPEC-core-model.md` §11.5 / §11.6 · D65）。
 *
 * ## 四态（`SPEC-screens.md` §5 状态覆盖矩阵）
 *
 * ① 正常 ② **无可导出内容** ③ **导出中** ④ **导出失败**
 *
 * ## 铁律
 *
 * - **JSON 是双向的**（D65）：导出的 JSON 可导入回填 —— **只增不改**（已存在的
 *   类型 / 块一律跳过）、**幂等**、**导入前必须预览确认**；
 * - **Markdown 仍是单向的**（人类可读，不解析）→ 选到 md 文件时明确提示「仅支持 JSON」；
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
    // ⚠️ 2026-12-22 · B4：`rememberSaveable` —— 系统文件选择器返回途中 Activity 重建也不丢待写文本
    var pendingText by rememberSaveable { mutableStateOf<String?>(null) }
    // 导入进行中（读文件 / 解析 / 写库）—— 期间禁用导入按钮，防重复触发
    var importing by remember { mutableStateOf(false) }
    // 已解析、待用户确认的导入（D65：**预览 + 确认**后才写库）
    var pendingImport by remember { mutableStateOf<PendingImport?>(null) }

    val palette = LocalZNotePalette.current
    val context = LocalContext.current
    val coroScope = rememberCoroutineScope()
    val backupStore = remember { BackupStore(context) }
    var lastBackupAt by remember { mutableLongStateOf(backupStore.lastBackupAt) }

    // ⚠️ **导入 = OpenDocument（只挑 application/json）** —— 只读用户选的文件，
    //    不申请任何存储权限（SAF）。
    val jsonPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) {
            snackbar.show("已取消导入")
            return@rememberLauncherForActivityResult
        }
        importing = true
        coroScope.launch {
            val outcome = runCatching {
                withContext(Dispatchers.IO) {
                    // ⚠️ Markdown 是**单向**格式（D65）→ 选到 md 明确说清楚，不当成坏 JSON
                    if (ImportPlan.looksLikeMarkdown(displayNameOf(context, uri))) {
                        ImportReadOutcome.NotJson
                    } else {
                        val text = readImportText(context, uri)
                        if (text.isBlank()) {
                            ImportReadOutcome.Empty
                        } else {
                            val archive = ExportBridge.parseImport(text)
                            ImportReadOutcome.Parsed(archive, store.planImport(archive))
                        }
                    }
                }
            }
            importing = false
            outcome.onSuccess { read ->
                when (read) {
                    ImportReadOutcome.NotJson -> snackbar.show(
                        "导入仅支持 JSON 文件（Markdown 是单向导出格式）",
                    )
                    ImportReadOutcome.Empty -> snackbar.show("文件是空的，没有可导入的内容")
                    is ImportReadOutcome.Parsed -> {
                        if (read.plan.typesToAdd.isEmpty() && read.plan.blocksToAdd.isEmpty()) {
                            // 幂等：第二次导同一个文件会走到这里 —— 不做「假成功」
                            snackbar.show(ImportPlan.nothingToImportText(read.plan))
                        } else {
                            pendingImport = PendingImport(read.archive, read.plan)
                        }
                    }
                }
            }.onFailure { error ->
                snackbar.show("导入失败：${error.message ?: "未知原因"}")
            }
        }
    }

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

    // ⚠️ **本屏自己写完库之后 = 计数全部作废**（V2.123）：
    //    导入是在**同一个 composable 里**完成的 —— `scope` / `typeId` 都没变，
    //    下面两个 `LaunchedEffect` 不会重跑 → 导完 2 条，页上仍写「将导出 5 条」
    //    （而「全部」「我的 → 存储管理」已经是 7 条）。递增这个本地版本号当 key 即可，
    //    不引入任何全局状态。
    var dataVersion by remember { mutableIntStateOf(0) }

    // ⚠️ **查库在 IO 线程** —— `remember { store.allTypesForExport() }` 会在**组合期**
    //    查库（主线程）→ 卡顿。
    LaunchedEffect(dataVersion) {
        val types = withContext(Dispatchers.IO) { store.allTypesForExport() }
        typeIds = types.map { it.typeId to it.label }
        blockCount = withContext(Dispatchers.IO) { store.allBlocksForExport().size }
    }

    // V2.68：导出条数跟着「范围」走 —— 此前固定显示全量（选了「按类型」仍写「将导出 3 条」，
    //        选了一个 0 条的类型也一样）→ 现按当前 typeFilter 实时算
    var exportCount by remember { mutableIntStateOf(0) }
    LaunchedEffect(scope, typeId, dataVersion) {
        exportCount = withContext(Dispatchers.IO) {
            store.allBlocksForExport(
                typeFilter = if (scope == ExportScope.BY_TYPE) typeId else null,
            ).size
        }
    }

    GlassBackdrop(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = Space.page)
                .verticalScroll(rememberScrollState()),
        ) {
            ZNoteTopBar(title = "导出", onBack = onBack)

            // 黑白墨稿 19 副标题：上次导出 · …
            Text(
                text = if (lastBackupAt > 0) {
                    "上次导出 · ${exportTimeLabel(lastBackupAt)}"
                } else {
                    "还没有导出过"
                },
                style = ZNoteType.BodySmall.copy(fontSize = 12.5.sp, lineHeight = 18.sp),
                color = palette.textSecondary,
            )

            ListSectionLabel("格式")
            // ⚠️ **收编到 `SegmentedControl`**（T-P1-20）—— 原来是手写的 chip 行，
            //    与 `StateBar` / `InboxScreen` 的实现各写各的。
            SegmentedControl(
                items = ExportFormat.entries.map { it.label },
                selectedIndex = ExportFormat.entries.indexOf(format),
                modifier = Modifier.padding(top = Space.xs),
                onSelect = { format = ExportFormat.entries[it] },
            )

            ListSectionLabel("范围")
            SegmentedControl(
                items = ExportScope.entries.map { it.label },
                selectedIndex = ExportScope.entries.indexOf(scope),
                modifier = Modifier.padding(top = Space.xs),
                onSelect = { scope = ExportScope.entries[it] },
            )

            if (scope == ExportScope.BY_TYPE && typeIds.isNotEmpty()) {
                // V2.67：Row → FlowRow —— 类型多了会横向溢出屏外（不换行也不能滚）
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(Space.sm),
                    verticalArrangement = Arrangement.spacedBy(Space.sm),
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
                        // V2.70：「按类型」选到 0 条的类型时如实说明 + 禁用按钮（原来照样写「将导出 0 条」且可点）
                        text = if (exportCount == 0) {
                            "该范围下没有可导出的条目 —— 换一个类型或范围。"
                        } else {
                            "将导出 $exportCount 条（含回收站）。"
                        },
                        style = ZNoteType.Body,
                        color = palette.textSecondary,
                    )
                    // 上次导出时间已挪到页首副标题（黑白墨稿 19）→ 这里不再重复
                    Spacer(Modifier.height(Space.md))
                    ZNoteButton(
                        text = "导出 ${format.label}",
                        modifier = Modifier.fillMaxWidth(),
                        enabled = exportCount > 0,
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

            // ---- 导入（D65）—— **只支持 JSON**（Markdown 是单向的人类可读格式）
            ListSectionLabel("导入")
            ListCard {
                ListRow(
                    label = if (importing) "读取中…" else "从 JSON 回填",
                    meta = "只增不改",
                    chevron = !importing,
                    onClick = if (importing) {
                        null
                    } else {
                        {
                            // ⚠️ 只挑 `application/json` —— Markdown 是单向格式，不在导入范围（D65）
                            jsonPicker.launch(arrayOf("application/json"))
                        }
                    },
                )
            }
            Text(
                text = "选一个之前导出的 JSON 文件，把条目与类型定义回填进来 —— 已存在的条目与类型一律跳过，不覆盖本地内容；导入前会先给你看摘要。",
                style = ZNoteType.BodySmall.copy(fontSize = 12.5.sp, lineHeight = 20.sp),
                color = palette.textTertiary,
                modifier = Modifier.padding(top = Space.sm),
            )

            Spacer(Modifier.height(Space.lg))

            Text(
                text = "JSON 可导出也可导入回填（只增不改）；Markdown 仅单向导出。不设门槛 —— 随时可拿走全部数据。",
                style = ZNoteType.Body,
                color = palette.textTertiary,
            )
            Text(
                text = "导出文件会保存到你选择的位置（明文快照，请自行妥善保管）。",
                style = ZNoteType.Body,
                color = palette.textTertiary,
            )
            // V2.75：日期值按 SPEC 存 **ISO 8601 UTC**（`SPEC-core-model.md` §11.5.2 ·
            //        Date 值示例 `2026-12-01T00:00:00Z`）—— 界面按**本地时区**显示。
            //        实测（2026-12-20 走查）：界面显示 12-25、JSON 里是 12-24T16:00:00Z
            //        → 用户读导出文件会以为差一天。**不改协议**，把口径写在导出页。
            Text(
                text = "JSON 里的日期按 UTC（ISO 8601）记录，界面按本地时区显示；跨时区读导出文件时日期可能看起来差一天。",
                style = ZNoteType.Body,
                color = palette.textTertiary,
            )
        }
    }

    // ------------------------------------------------ 导入预览 + 确认（D65）
    // ⚠️ **写库前必须让用户看过摘要并确认** —— 导入是整份归档的批量写入。
    AnimatedDialogHost(state = pendingImport) { pending ->
        ZNoteDialog(
            title = "导入预览",
            body = ImportPlan.previewText(pending.plan),
            onDismiss = { pendingImport = null },
            actions = {
                ZNoteDialogTextAction(text = "取消", onClick = { pendingImport = null })
                ZNoteDialogPrimaryAction(
                    text = ImportPlan.confirmActionText(pending.plan),
                    onClick = {
                        pendingImport = null
                        importing = true
                        coroScope.launch {
                            val result = runCatching {
                                withContext(Dispatchers.IO) { store.importArchive(pending.archive) }
                            }
                            importing = false
                            result.onSuccess { imported ->
                                // V2.123：导入写进库了 → 让本屏的计数（可导出条数 / 类型清单）重读
                                dataVersion++
                                snackbar.show(ImportPlan.resultText(imported))
                            }.onFailure { error ->
                                snackbar.show("导入失败：${error.message ?: "未知原因"}")
                            }
                        }
                    },
                )
            },
        )
    }
}

/** 一份已解析、**待用户确认**的导入（`plan` 是只读算出来的判定）。 */
private data class PendingImport(val archive: ImportArchive, val plan: ImportPlan.Plan)

/** 选完文件后的读取结果 —— 三种「没有归档可写」的情况都要给可读提示。 */
private sealed interface ImportReadOutcome {
    /** 选到的是 Markdown（或扩展名表明不是 JSON）→ 「仅支持 JSON」。 */
    data object NotJson : ImportReadOutcome

    /** 空文件 —— 不是错误，但没什么可导。 */
    data object Empty : ImportReadOutcome

    /** 解析成功（Rust 侧已完成格式校验）。 */
    data class Parsed(val archive: ImportArchive, val plan: ImportPlan.Plan) : ImportReadOutcome
}

/**
 * 一次导入最多读多少字节 —— **防大文件把 App 读崩**（`OutOfMemoryError` 是崩溃）。
 *
 * 个人量级下全库导出远小于这个数（1 万条 × 约 1KB ≈ 10MB）；超过就明确拒绝，
 * 让用户知道是「文件太大」而不是「导入坏了」。
 */
private const val MAX_IMPORT_BYTES = 32L * 1024 * 1024

/**
 * 读所选文件的整段文本（UTF-8），**带上限**。
 *
 * @throws IllegalStateException 读不到（无权限 / 提供方不返回内容）或超过 [MAX_IMPORT_BYTES]
 */
private fun readImportText(context: Context, uri: Uri): String {
    val input = context.contentResolver.openInputStream(uri)
        ?: error("无法读取所选文件")
    input.use { stream ->
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val n = stream.read(buf)
            if (n < 0) break
            total += n
            if (total > MAX_IMPORT_BYTES) error("文件超过 32MB，无法导入")
            out.write(buf, 0, n)
        }
        return out.toString("UTF-8")
    }
}

/** 所选文件的显示名（拿不到就 null —— 只用于「是不是 Markdown」的提示判断）。 */
private fun displayNameOf(context: Context, uri: Uri): String? = runCatching {
    context.contentResolver.query(
        uri,
        arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),
        null,
        null,
        null,
    )?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
}.getOrNull()
