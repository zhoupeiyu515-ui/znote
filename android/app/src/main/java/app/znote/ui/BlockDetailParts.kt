package app.znote.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.znote.data.BlockDetail
import app.znote.data.BlockSummary
import app.znote.data.NoteStore
import app.znote.model.Dates
import app.znote.model.PropDef
import app.znote.model.Refs
import app.znote.model.TypeDef
import app.znote.model.UiHint
import app.znote.model.Value
import app.znote.model.ValueType
import app.znote.theme.BottomBar
import app.znote.theme.BottomBarPrimaryButton
import app.znote.theme.BottomBarSecondaryButton
import app.znote.theme.ZNoteEmptyState
import app.znote.theme.GlassBackdrop
import app.znote.theme.GlassStrip
import app.znote.theme.IconSize
import app.znote.theme.LocalZNotePalette
import app.znote.theme.PropChip
import app.znote.theme.PropRow
import app.znote.theme.SearchSlot
import app.znote.theme.SectionLabel
import app.znote.theme.Space
import app.znote.theme.StatusDot
import app.znote.theme.statusColorOf
import app.znote.theme.ZNoteChip
import app.znote.theme.ZNoteDialog
import app.znote.theme.ZNoteDialogPrimaryAction
import app.znote.theme.ZNoteDialogTextAction
import app.znote.theme.ZNoteDivider
import app.znote.theme.ZNoteIcon
import app.znote.theme.ZNoteIconView
import app.znote.theme.ZNoteSheet
import app.znote.theme.ZNoteSwitch
import app.znote.theme.ZNoteTopBar
import app.znote.theme.ZNoteType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

/** 关联区最多显示几条。 */
internal const val RELATED_LIMIT = 3

/**
 * 详情页底部操作条占的高度 —— 「更多」弹层的最后一项要让开它。
 *
 * ⚠️ 与 `MainActivity` 里 Snackbar 在 `Routes.BLOCK` 上的抬升量（`56.dp`）同一个数：
 *    底条 = 1dp 发丝线 + 上下 10dp 内距 + 一个 Label 行高。
 */
internal val DETAIL_BOTTOM_BAR_CLEARANCE = 56.dp

/** 就地编辑的两个编辑面 —— 「放弃修改？」确认要知道是哪个。 */
internal enum class EditTarget { TITLE, BODY }

/**
 * 本屏需要的全部数据（**一次 IO 读齐**）。
 *
 * ⚠️ 为什么要打包 —— 四次查询分四次 `withContext` 会让首屏多等三个调度往返。
 */
internal data class LoadedDetail(
    val def: TypeDef?,
    val props: Map<String, Value>,
    /** **引用了本条目**的条目（真反向链接，T-P0-07）。 */
    val referrers: List<BlockSummary>,
    /** 本条目**指向**的目标（`属性 key → 目标列表`，实时解析）。 */
    val refTargets: Map<String, List<Refs.RefTarget>>,
    val tags: List<String>,
)

/**
 * 半屏弹层的类型 —— **一个时刻只开一个**（原型也是单例弹层）。
 */
internal sealed interface DetailSheet {
    /** 顶栏「⋮」菜单。 */
    data object Menu : DetailSheet

    /** 枚举选择（状态）。 */
    data class Enum(val prop: PropDef, val current: Value?) : DetailSheet

    /** 标签多选。 */
    data class Tags(val prop: PropDef, val current: List<String>) : DetailSheet {

        /** 旧值 —— 撤销时写回。 */
        val currentValue: Value? get() = Value.Tags(current)
    }

    /** 属性值编辑（按 `value_type` 分派输入器）。 */
    data class ValueEditor(val prop: PropDef, val current: Value?) : DetailSheet

    /**
     * **`Ref` 输入器 · 条目选择器**（T-P0-06）。
     *
     * ⚠️ **已删除** —— `Ref` 的输入器**不另开半屏**：它是 [ValueEditor] 里
     *    `ValueType.REF` 分支的内容（条目选择器就地展开），
     *    否则同一属性就有**两种输入器**（违反 `SPEC-editor.md` §3.3 原则 3）。
     *    ⚠️ **当前值不进这里** —— `Ref` 走**单选**（`SPEC-editor.md` §3.3「选中写入」），
     *    选中即覆盖；旧值由外层 `writeValue` 的 `previous` 参数负责（撤销用）。
     */
}

/**
 * 取值的文本形式 —— 空值返回 null（**空值显示「未设置」**，不显示空串）。
 */
internal fun ValueText(value: Value): String = when (value) {
    is Value.Text -> value.v
    is Value.Date -> value.v
    is Value.Enum -> value.v
    is Value.Num -> value.v.toString()
    is Value.Bool -> if (value.v) "是" else "否"
    is Value.Tags -> value.v.joinToString(" ")
    is Value.Ref -> value.v.joinToString(" ")
}

/**
 * 属性值的**展示文案** —— 空值统一返回「未设置」。
 *
 * ⚠️ 枚举显示 **label** 而不是 literal（用户看到的是「进行中」，不是 `open`）。
 *    规则抽在 [DetailSections]（纯函数 → 可 JVM 单测）。
 */
internal fun PropDef.displayValue(current: Value?): String = DetailSections.displayValue(this, current)

/**
 * 胶囊区的显示文案 —— 枚举取 label，其余取文本。
 */
internal fun PropDef.displayLabel(current: Value?): String = DetailSections.displayLabel(this, current)

/**
 * 关联区的一行 —— **图标 + 标题 + 尖角**（原型 `listRow`，`index.html:2040-2045`）。
 */
@Composable
internal fun RelatedRow(title: String, onClick: () -> Unit) {
    val palette = LocalZNotePalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = Space.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ZNoteIconView(
            icon = ZNoteIcon.LINK,
            size = IconSize.medium,
            tint = palette.textSecondary,
        )
        Spacer(Modifier.width(Space.md))
        Text(
            text = title,
            style = ZNoteType.Body,
            color = palette.textPrimary,
            modifier = Modifier.weight(1f),
        )
        ZNoteIconView(
            icon = ZNoteIcon.CHEVRON,
            size = IconSize.small,
            tint = palette.edgePill,
        )
    }
}

/**
 * 半屏菜单里的一行（原型 `openBlockMenu` 的列表行，`index.html:2200-2209`）。
 */
@Composable
internal fun MenuRow(text: String, onClick: () -> Unit) {
    val palette = LocalZNotePalette.current
    Text(
        text = text,
        style = ZNoteType.Body,
        color = palette.textPrimary,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = Space.md),
    )
}

// ---------------------------------------------------------------- 分享与复制

/**
 * 复制正文到剪贴板。
 *
 * ⚠️ **只复制用户自己写的正文** —— 不含任何内部 ID、设备信息或诊断数据
 *    （`CLAUDE.md` §7.2：禁止把内部数据写进剪贴板）。
 */
internal fun copyToClipboard(context: Context, body: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText("Z-Note", body))
}

/** 用系统分享面板分享正文。 */
internal fun shareText(context: Context, body: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, body)
    }
    context.startActivity(
        Intent.createChooser(intent, "分享到").apply {
            // ⚠️ 从非 Activity 上下文启动 chooser 必须加 NEW_TASK
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        },
    )
}
