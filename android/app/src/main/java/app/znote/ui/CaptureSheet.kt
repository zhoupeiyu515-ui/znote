package app.znote.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.znote.R
import app.znote.capture.CaptureDraft
import app.znote.capture.CaptureExtraPrefs
import app.znote.capture.readClipboardText
import app.znote.data.CaptureResult
import app.znote.data.NoteStore
import app.znote.data.defaultCaptureTypeId
import app.znote.theme.LocalZNotePalette
import app.znote.theme.Space
import app.znote.theme.ZNoteButton
import app.znote.theme.ZNoteSheet
import app.znote.theme.ZNoteTextField
import app.znote.theme.ZNoteType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import app.znote.data.captureSafely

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
@Composable
fun QuickCaptureSheet(
    store: NoteStore,
    onDismiss: () -> Unit,
    onSaved: (blockId: String) -> Unit,
) {
    val context = LocalContext.current
    // V2.118：**草稿恢复** —— 上次输入了没点保存就退出（返回 / 切到别的屏），再点「记一条」接着写。
    //        本机 SharedPreferences（还不是一条记录，不进库、不跨端同步）。
    var text by remember { mutableStateOf(CaptureDraft.load(context)) }
    var tooLong by remember { mutableStateOf<String?>(null) }
    // ⚠️ 写库（capture + reindex）走 Dispatchers.IO —— 不在主线程直写 SQLite；
    //    `saving` 防连点导致同一条被存两次（异步后两次点击会并发进入写入）。
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val palette = LocalZNotePalette.current
    // 剪贴板建议（设计稿 16）—— 打开时读一次剪贴板（前台才读得到）；点了就填进输入框
    var clipSuggestion by remember { mutableStateOf<String?>(null) }

    // 自动聚焦 + 弹键盘（与 CaptureActivity 同款：等一帧再聚焦，否则可能静默失效）
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) {
        delay(120)
        focusRequester.requestFocus()
        keyboardController?.show()
    }

    // 剪贴板建议：只在开关打开时读（开关默认关 —— 不让开捕获面板就碰剪贴板）
    LaunchedEffect(Unit) {
        if (CaptureExtraPrefs.clipboardEnabled(context)) {
            clipSuggestion = readClipboardText(context)?.takeIf { it.length <= 2000 }
        }
    }

    // ⚠️ **返回键的层级 = 标准两层**（V2.84 撤回 V2.83 的「IME 一收就关半屏」）：
    //    键盘可见时第一次返回由系统收键盘（半屏保留），第二次返回才通过
    //    ZNoteSheet 的 BackHandler 关半屏。V2.83 曾监听 `WindowInsets.isImeVisible`
    //    在键盘从可见→不可见时直接 onDismiss() —— 真机上等于「一次返回连撤两层」，
    //    误伤只想收键盘的用户，故撤回。
    ZNoteSheet(
        onDismiss = onDismiss,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp),
        ) {
            // ---- 剪贴板建议（设计稿 16 · 开关打开时才出现；点了就粘贴）----
            clipSuggestion?.let { clip ->
                val preview = clip.lineSequence().first().take(28).let {
                    if (clip.length > it.length) "$it…" else it
                }
                androidx.compose.foundation.layout.Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = Space.sm)
                        .clip(RoundedCornerShape(percent = 50))
                        .background(palette.surfaceSoft)
                        .clickable {
                            text = clip
                            tooLong = null
                            clipSuggestion = null
                        }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    Text(
                        text = "粘贴剪贴板：$preview",
                        style = ZNoteType.BodySmall.copy(fontSize = 12.5.sp),
                        color = palette.brandCyanInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            // 黑白墨稿 06 `.sheet .txt`：输入最大（19 / 行高 1.55 / 500），直接写在白面板上 ——
            // 不再套一层白卡输入框（旧 ZNoteTextField）。
            BasicTextField(
                value = text,
                onValueChange = {
                    text = it
                    tooLong = null
                    // V2.118：每次改动就落草稿（apply 异步写）—— 中途退出 / 被杀都不丢
                    CaptureDraft.save(context, it)
                },
                textStyle = ZNoteType.Body.copy(
                    fontSize = 19.sp,
                    lineHeight = 29.sp,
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
                            text = "此刻想写什么？",
                            style = ZNoteType.Body.copy(
                                fontSize = 19.sp,
                                lineHeight = 29.sp,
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
                    .padding(top = Space.sm, bottom = Space.sm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.sm),
            ) {
                Text(
                    text = "记下来就行，之后再整理",
                    style = ZNoteType.Caption,
                    color = palette.textTertiary,
                    modifier = Modifier.weight(1f),
                )
                ZNoteButton(
                    text = "保存",
                    // ⚠️ 空输入 = **保存按钮禁用**（`SPEC-editor.md` §3.6 E3 / `SPEC-screens.md` S07 状态①）；
                    //    此前按钮仍可点、点击后静默 return → 新手以为按钮坏了。
                    enabled = text.isNotBlank() && !saving,
                    onClick = {
                        val body = text.trim()
                        // 防御：按钮禁用后不会走到这里；保留以防 enabled 条件被改坏后把空串落库
                        if (body.isEmpty() || saving) return@ZNoteButton
                        saving = true
                        scope.launch {
                            // ⚠️ 写库异常（磁盘满 / 库损坏）不能把打好的字弄丢，也不能崩进程
                            //    （2026-12-22 · 审计 A5/C1）：失败时保留面板与文字、saving 复位可重试 + 明确提示。
                            // S22 首次设置里选的默认类型（没选 / 已被删 → 回落 `todo`）
                            val outcome = captureSafely(store, body, SOURCE_SHEET) {
                                defaultCaptureTypeId(context, store)
                            }
                            saving = false
                            outcome.onSuccess { r ->
                                when (r) {
                                    is CaptureResult.Saved -> {
                                        // V2.118：已保存 → 草稿作废（下次打开是空白的）
                                        CaptureDraft.clear(context)
                                        onSaved(r.blockId)
                                    }
                                    is CaptureResult.TooLong -> tooLong = context.getString(
                                        R.string.capture_too_long, r.chars, r.limitBytes,
                                    )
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

/** 捕获来源标记 —— App 内半屏「记一条」（只用于本地统计，不参与同步）。 */
const val SOURCE_SHEET = "sheet"
