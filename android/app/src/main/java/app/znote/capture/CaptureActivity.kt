@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package app.znote.capture

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.znote.R
import app.znote.data.CaptureResult
import app.znote.data.NoteStore
import app.znote.data.defaultCaptureTypeId
import app.znote.theme.GlassBackdrop
import app.znote.theme.LocalZNotePalette
import app.znote.theme.RoundIconButton
import app.znote.theme.Space
import app.znote.theme.ZNoteButton
import app.znote.theme.ZNoteIcon
import app.znote.theme.ZNoteTopBar
import app.znote.theme.ZNoteType
import app.znote.theme.ZNoteTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import app.znote.data.captureSafely

/**
 * 捕获输入界面 —— QS 磁贴拉起的落地页。
 *
 * **零决策**（产品原则 P1）：只有输入框 + 保存。
 * 没有类型选择、没有标签、没有分类 —— 那些都是**事后**的事（`PRODUCT-plan.md` §5.2）。
 *
 * 视觉：**Material Design 3**（D30）。
 */
class CaptureActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val store = (application as app.znote.ZNoteApp).store
        val prefill = intent.getStringExtra(EXTRA_TEXT).orEmpty()

        // 数据库起不来时不外抛 —— 捕获入口是零摩擦路径，崩掉等于内容丢失
        if (store == null) {
            Toast.makeText(this, R.string.capture_failed, Toast.LENGTH_LONG).show()
            finish()
            return
        }

        setContent {
            // ⚠️ 主题模式要跟随全局偏好 —— 捕获页是**独立 Activity**，
            //    不经过 MainActivity，但视觉必须与主 App 一致（深浅两套）。
            ZNoteTheme(themeMode = app.znote.theme.ThemeStore(this@CaptureActivity).mode) {
                CaptureScreen(
                    store = store,
                    prefill = prefill,
                    onSaved = { finish() },
                    onCancel = { finish() },
                )
            }
        }
    }

    companion object {
        const val EXTRA_TEXT = "app.znote.extra.TEXT"

        /**
         * 「打开捕获」的动作 —— **桌面快捷方式强制要求，不能省**。
         *
         * `ShortcutInfo` 在构建时会校验 `intent's action must be set`。而
         * `Intent(context, CaptureActivity::class.java)` 构造出来的是**显式 Intent，
         * action 为 null** → 构建时直接抛 NPE（真机实测报错原文：
         * `NullPointerException: intent's action must be set`）。
         *
         * 后果很隐蔽：`setDynamicShortcuts` 在**到达系统 binder 之前**就失败，
         * 于是系统侧一条记录都没有（`dumpsys shortcut` 里 Shortcuts 为空、无任何
         * ShortcutService 日志），看起来像「被 ROM 限制了」。
         *
         * 其它捕获入口（磁贴 / 小部件 / 通知胶囊）走 `startActivity` / `PendingIntent`，
         * **不受这条校验约束**，所以只有快捷方式需要显式设置 action。
         */
        const val ACTION_CAPTURE = "app.znote.action.CAPTURE"
    }
}

@Composable
private fun CaptureScreen(
    store: NoteStore,
    prefill: String,
    onSaved: () -> Unit,
    onCancel: () -> Unit,
) {
    var text by remember { mutableStateOf(prefill) }
    // ⚠️ 超长提示 —— **拒绝保存**而不是截断（SPEC-editor.md §5.2 / E14）。
    //    截断会丢内容且用户无感知；这里明确告知并让用户自己拆。
    var tooLong by remember { mutableStateOf<String?>(null) }
    // ⚠️ 写库走 Dispatchers.IO（不在主线程直写 SQLite）；`saving` 防连点重复保存
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    // ⚠️ **自动聚焦 + 弹键盘** —— 捕获路径必须 ≤ 2 次交互（A2）。
    //    此前不聚焦：用户从磁贴拉起后还得先点一下输入框，键盘才出 → 直接违反 A2。
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) {
        // 等一帧再聚焦 —— `setContent` 的首次 composition 可能早于 window attach，
        // 此刻 requestFocus 会静默失效（输入框不弹键盘）。
        delay(120)
        focusRequester.requestFocus()
        keyboardController?.show()
    }

    val palette = LocalZNotePalette.current

    GlassBackdrop(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding(),
        ) {
            // ⚠️ 捕获页**顶部无标题**（SPEC-ui §2.5 第 4 条：标题是干扰）——
            //    黑白墨稿 12：✕ 收进**右上角**的圆钮（`.topbar.right`）。
            ZNoteTopBar(
                title = "",
                trailing = {
                    RoundIconButton(
                        icon = ZNoteIcon.CLOSE,
                        onClick = onCancel,
                        contentDescription = "取消",
                    )
                },
                modifier = Modifier.padding(horizontal = Space.page),
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = Space.page),
            ) {
                // 黑白墨稿 12 `.biginput`：20 / 行高 1.55 / 500 直接写在纸面上（不再套白卡输入框）
                BasicTextField(
                    value = text,
                    onValueChange = { text = it; tooLong = null },
                    textStyle = ZNoteType.Body.copy(
                        fontSize = 20.sp,
                        lineHeight = 31.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.textPrimary,
                    ),
                    cursorBrush = SolidColor(palette.brandCyan),
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .focusRequester(focusRequester),
                    decorationBox = { inner ->
                        if (text.isEmpty()) {
                            Text(
                                text = "此刻想到什么？",
                                style = ZNoteType.Body.copy(
                                    fontSize = 20.sp,
                                    lineHeight = 31.sp,
                                    fontWeight = FontWeight.Medium,
                                ),
                                color = palette.textTertiary,
                            )
                        }
                        inner()
                    },
                )
                if (tooLong != null) {
                    Text(
                        text = tooLong.orEmpty(),
                        style = ZNoteType.Caption,
                        color = palette.brandDanger,
                        modifier = Modifier.padding(top = Space.xs),
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = Space.sm, bottom = 22.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "记下来就行，之后再整理",
                        style = ZNoteType.Caption,
                        color = palette.textTertiary,
                        modifier = Modifier.weight(1f),
                    )
                    ZNoteButton(
                        text = "保存",
                        // ⚠️ 空输入 = **保存按钮禁用**（`SPEC-screens.md` S07 状态① / `SPEC-editor.md` E3）；
                        //    此前按钮可点、点击后静默 return → 用户以为没反应。
                        enabled = text.isNotBlank() && !saving,
                        onClick = {
                            val body = text.trim()
                            // 防御：按钮禁用后不会走到这里
                            if (body.isEmpty() || saving) return@ZNoteButton
                            saving = true
                            scope.launch {
                                // ⚠️ 写库异常（磁盘满 / 库损坏）不能把打好的字弄丢，也不能崩进程
                                //    （2026-12-22 · 审计 A5/C1）：失败时保留页面与文字、saving 复位可重试 + 明确提示。
                                // S22 首次设置里选的默认类型（没选 / 已被删 → 回落 `todo`）
                                val outcome = captureSafely(store, body, SOURCE_TILE) {
                                    defaultCaptureTypeId(context, store)
                                }
                                saving = false
                                outcome.onSuccess { r ->
                                    when (r) {
                                        is CaptureResult.Saved -> onSaved()
                                        is CaptureResult.TooLong -> {
                                            tooLong = context.getString(
                                                R.string.capture_too_long, r.chars, r.limitBytes,
                                            )
                                        }
                                    }
                                }.onFailure {
                                    Toast.makeText(context, R.string.capture_failed, Toast.LENGTH_LONG).show()
                                }
                            }
                        },
                    )
                }
            }
        }
    }
}

/** 捕获来源标记 —— 只用于本地统计，不参与同步。 */
const val SOURCE_TILE = "tile"
const val SOURCE_SHARE = "share"
const val SOURCE_WIDGET = "widget"
