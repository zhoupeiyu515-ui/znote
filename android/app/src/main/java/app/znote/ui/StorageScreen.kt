package app.znote.ui

import android.content.Context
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.znote.data.NoteStore
import app.znote.data.ZNoteDb
import app.znote.data.count
import app.znote.theme.FootNote
import app.znote.theme.GlassBackdrop
import app.znote.theme.GlassSurface
import app.znote.theme.ListCard
import app.znote.theme.LocalZNotePalette
import app.znote.theme.Space
import app.znote.theme.ZNoteButton
import app.znote.theme.ZNoteTopBar
import app.znote.theme.ZNoteType
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * 存储管理（S26）—— 设计稿 27。
 *
 * ## 形态（黑白墨稿 27）
 *
 * ```
 * 顶栏「存储管理」
 * 副标题      N 条 · 共 X MB
 * 占用卡      「占用」+ 大号数字 + 四段占比条（这里只有数据库 / 缓存两段）
 * 图例卡      色点 + 数据库 / 缓存 + 大小
 * 主按钮      「清理 X 缓存」
 * 脚注        清理缓存不会删掉任何笔记
 * ```
 *
 * ⚠️ 素材 / 导出备份没有对应数据：没有附件（S08 未落地），导出走 SAF 存到用户选的位置
 *    （App 里没有本地备份文件）→ 图例只列「数据库」「缓存」两项，不画空段。
 *
 * ⚠️ 缓存 = `cacheDir`（更新包下载等可再生的东西）；清理只删 `cacheDir` 下的文件，
 *    不碰数据库 / prefs / 任何笔记。
 */
@Composable
fun StorageScreen(
    store: NoteStore,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val palette = LocalZNotePalette.current
    val scope = rememberCoroutineScope()

    var loaded by remember { mutableStateOf(false) }
    var count by remember { mutableIntStateOf(0) }
    var usage by remember { mutableStateOf(StorageUsage(0L, 0L)) }
    var clearing by remember { mutableStateOf(false) }

    suspend fun reload() {
        val (c, u) = withContext(Dispatchers.IO) { store.count() to readStorageUsage(context) }
        count = c
        usage = u
        loaded = true
    }

    LaunchedEffect(Unit) { reload() }

    GlassBackdrop(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Space.page),
        ) {
            Spacer(Modifier.height(Space.md))
            ZNoteTopBar(title = "存储管理", onBack = onBack)

            Text(
                text = if (loaded) "$count 条 · 共 ${humanBytes(usage.totalBytes)}" else "计算中…",
                style = ZNoteType.BodySmall.copy(fontSize = 12.5.sp, lineHeight = 18.sp),
                color = palette.textSecondary,
            )

            Spacer(Modifier.height(14.dp))

            // ---- 占用卡（设计稿 27 `.card` + `.sbar`）----
            GlassSurface(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Bottom,
                    ) {
                        Text(
                            text = "占用",
                            style = ZNoteType.Caption.copy(fontSize = 12.5.sp),
                            color = palette.textSecondary,
                        )
                        Spacer(Modifier.weight(1f))
                        Text(
                            text = humanBytes(usage.totalBytes),
                            style = ZNoteType.Body.copy(
                                fontSize = 22.sp,
                                lineHeight = 26.sp,
                                fontWeight = FontWeight.ExtraBold,
                            ),
                            color = palette.textPrimary,
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    UsageBar(dbBytes = usage.dbBytes, cacheBytes = usage.cacheBytes)
                }
            }

            Spacer(Modifier.height(14.dp))

            // ---- 图例卡 ----
            ListCard {
                StorageLegendRow(
                    dotColor = palette.textPrimary,
                    label = "数据库",
                    meta = humanBytes(usage.dbBytes),
                )
                StorageLegendRow(
                    dotColor = palette.surfaceSoft,
                    label = "缓存",
                    meta = humanBytes(usage.cacheBytes),
                    showDivider = true,
                )
            }

            Spacer(Modifier.height(14.dp))

            ZNoteButton(
                text = if (clearing) "清理中…" else "清理 ${humanBytes(usage.cacheBytes)} 缓存",
                enabled = usage.cacheBytes > 0 && !clearing,
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    scope.launch {
                        clearing = true
                        withContext(Dispatchers.IO) { clearCache(context) }
                        reload()
                        clearing = false
                    }
                },
            )
            FootNote("清理缓存不会删掉任何笔记")
            Spacer(Modifier.height(Space.xxl))
        }
    }
}

/** 占用统计（数据库 + 缓存）。 */
internal data class StorageUsage(val dbBytes: Long, val cacheBytes: Long) {
    val totalBytes: Long get() = dbBytes + cacheBytes
}

/** 读当前占用（数据库主文件 + WAL + SHM → 数据库；cacheDir → 缓存）。 */
internal fun readStorageUsage(context: Context): StorageUsage {
    val db = context.getDatabasePath(ZNoteDb.DB_NAME)
    val dbBytes = listOf(db, File("${db.path}-wal"), File("${db.path}-shm"))
        .sumOf { if (it.exists()) it.length() else 0L }
    return StorageUsage(dbBytes = dbBytes, cacheBytes = dirSize(context.cacheDir))
}

/** 清掉 `cacheDir` 下的所有文件 —— 返回释放的字节数。**不碰**数据库与笔记。 */
internal fun clearCache(context: Context): Long {
    var freed = 0L
    context.cacheDir.listFiles()?.forEach { child ->
        freed += dirSize(child)
        runCatching { child.deleteRecursively() }
    }
    return freed
}

private fun dirSize(dir: File?): Long = runCatching {
    if (dir == null || !dir.exists()) 0L
    else dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
}.getOrDefault(0L)

/** 字节 → 人读的字符串（B / KB / MB / GB）。 */
internal fun humanBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024) return "${kb.roundToInt()} KB"
    val mb = kb / 1024.0
    if (mb < 1024) return if (mb >= 100) "%.0f MB".format(mb) else "%.1f MB".format(mb)
    return "%.1f GB".format(mb / 1024.0)
}

/** 占比条 —— 设计稿 27 `.sbar`：12dp 高 · 全胶囊 · 浅底轨道。 */
@Composable
private fun UsageBar(dbBytes: Long, cacheBytes: Long) {
    val palette = LocalZNotePalette.current
    val total = (dbBytes + cacheBytes).coerceAtLeast(1L)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(12.dp)
            .clip(RoundedCornerShape(percent = 50))
            .background(palette.surfaceSoft),
    ) {
        if (dbBytes > 0) {
            Box(
                modifier = Modifier
                    .weight(dbBytes.toFloat() / total)
                    .fillMaxHeight()
                    .background(palette.textPrimary),
            )
        }
        if (cacheBytes > 0) {
            Box(
                modifier = Modifier
                    .weight(cacheBytes.toFloat() / total)
                    .fillMaxHeight()
                    .background(palette.surfaceSoft),
            )
        }
    }
}

/** 图例行 —— 与 [app.znote.theme.ListRow] 同款 44dp 行，但左侧多一个 10dp 色点（设计稿 `.tdot`）。 */
@Composable
private fun StorageLegendRow(
    dotColor: Color,
    label: String,
    meta: String,
    showDivider: Boolean = false,
) {
    val p = LocalZNotePalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (showDivider) Modifier.drawBehind {
                    drawLine(
                        color = p.surfaceLine,
                        start = Offset(0f, 0f),
                        end = Offset(size.width, 0f),
                        strokeWidth = 1.dp.toPx(),
                    )
                } else Modifier,
            )
            .height(44.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Start,
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(dotColor),
        )
        Spacer(Modifier.width(8.dp))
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
        Text(
            text = meta,
            style = ZNoteType.Caption.copy(fontSize = 12.sp, lineHeight = 16.sp),
            color = p.textTertiary,
        )
    }
}
