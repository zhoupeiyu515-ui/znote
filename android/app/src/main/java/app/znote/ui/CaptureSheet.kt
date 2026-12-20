package app.znote.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import app.znote.R
import app.znote.data.CaptureResult
import app.znote.data.NoteStore
import app.znote.data.defaultCaptureTypeId
import app.znote.theme.LocalZNotePalette
import app.znote.theme.Space
import app.znote.theme.ZNoteButton
import app.znote.theme.ZNoteSheet
import app.znote.theme.ZNoteTextField
import app.znote.theme.ZNoteType
import kotlinx.coroutines.delay

/**
 * 「记一条」半屏 —— **FAB 的出口**（原型 `openCaptureSheet()`，legacy `:2084`）。
 *
 * ## 为什么是半屏而不是跳全屏 CaptureActivity
 *
 * 原型里中央「+」弹的是半屏「记一条」：**不离开当前屏**、零决策（不选类型 / 不选标签 /
 * 不选附件），只有输入框 + 保存（`SPEC-screens.md` S07 同一原则）。
 * 之前 Android 侧点「+」是 `startActivity(CaptureActivity)` 跳全屏 —— 两个后果：
 * ① 回来时整屏重建、看不到刚才的上下文；② 观感上和原型对不上（V2.57 未做清单第一条）。
 *
 * ## 行为
 *
 * - 打开即聚焦 + 弹键盘（≤2 次交互：点 + → 输入 → 保存）
 * - 空输入点保存 = 无反应（E3：不报错、不提示 —— 与 CaptureActivity 一致）
 * - 超长：拒绝保存并显示 [R.string.capture_too_long]（不截断，E14）
 * - 保存成功：调 [onSaved]（由调用方关面板 + 刷新 + snackbar 撤销）
 *
 * ⚠️ 与 `CaptureActivity` 不是重复实现 —— 那边是**系统入口**（磁贴 / 小部件 / 通知胶囊 /
 *    分享）的落地页，屏幕外拉起必须有独立 Activity；这里只是 App 内 FAB 的轻量半屏。
 *    两者共用 `NoteStore.capture()` 这一条写入路径。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QuickCaptureSheet(
    store: NoteStore,
    onDismiss: () -> Unit,
    onSaved: (blockId: String) -> Unit,
) {
    var text by remember { mutableStateOf("") }
    var tooLong by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val palette = LocalZNotePalette.current

    // 自动聚焦 + 弹键盘（与 CaptureActivity 同款：等一帧再聚焦，否则可能静默失效）
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) {
        delay(120)
        focusRequester.requestFocus()
        keyboardController?.show()
    }

    // ⚠️ **一次返回就关半屏**（V2.82）：
    //    打开即聚焦 + 弹键盘 → 键盘可见时，系统返回的第一下只会收起键盘
    //    （IME 在 Activity 的返回分发之前就把 back 消费掉了）→ 以前要点两次才关。
    //    这里监听 IME「可见 → 不可见」＝ 用户按返回 / 收起键盘 → 直接把半屏也关掉。
    val imeVisible = WindowInsets.isImeVisible
    var imeWasShown by remember { mutableStateOf(false) }
    LaunchedEffect(imeVisible) {
        if (imeVisible) {
            imeWasShown = true
        } else if (imeWasShown) {
            imeWasShown = false
            onDismiss()
        }
    }

    ZNoteSheet(
        onDismiss = onDismiss,
        title = "记一条",
        description = "随手记一条，之后再整理",
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = Space.xl),
        ) {
            ZNoteTextField(
                value = text,
                onValueChange = { text = it; tooLong = null },
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                placeholder = "此刻想写什么？",
                singleLine = false,
                errorText = tooLong,
                focusRequester = focusRequester,
                // V2.67：输入框撑满 weight 给的高度（此前只有一行高、下面空一大片）
                fillHeight = true,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = Space.sm, bottom = Space.sm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.sm),
            ) {
                Text(
                    text = "不选类型、不选标签，写完直接存",
                    style = ZNoteType.BodySmall,
                    color = palette.textTertiary,
                    modifier = Modifier.weight(1f),
                )
                ZNoteButton(
                    text = "保存",
                    onClick = {
                        val body = text.trim()
                        // 空输入无反应（E3）
                        if (body.isEmpty()) return@ZNoteButton
                        when (
                            val r = store.capture(
                                body,
                                source = SOURCE_SHEET,
                                // S22 首次设置里选的默认类型（没选 / 已被删 → 回落 `todo`）
                                typeId = defaultCaptureTypeId(context, store),
                            )
                        ) {
                            is CaptureResult.Saved -> onSaved(r.blockId)
                            is CaptureResult.TooLong -> tooLong = context.getString(
                                R.string.capture_too_long, r.chars, r.limitBytes,
                            )
                        }
                    },
                )
            }
        }
    }
}

/** 捕获来源标记 —— App 内半屏「记一条」（只用于本地统计，不参与同步）。 */
const val SOURCE_SHEET = "sheet"
