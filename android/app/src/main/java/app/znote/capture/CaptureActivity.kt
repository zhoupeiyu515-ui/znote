@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package app.znote.capture

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import app.znote.R
import app.znote.data.CaptureResult
import app.znote.data.NoteStore
import app.znote.theme.Space
import app.znote.theme.ZNoteTheme
import kotlinx.coroutines.delay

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
            ZNoteTheme {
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
    }
}

@OptIn(ExperimentalMaterial3Api::class)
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

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("记一条") },
                navigationIcon = {
                    TextButton(onClick = onCancel) { Text("取消") }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = Space.lg),
        ) {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it; tooLong = null },
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .focusRequester(focusRequester),
                placeholder = { Text("此刻想到什么？") },
                isError = tooLong != null,
                supportingText = if (tooLong != null) {
                    { Text(tooLong!!, color = MaterialTheme.colorScheme.error) }
                } else {
                    null
                },
            )
            Button(
                onClick = {
                    val body = text.trim()
                    // 空输入**无反应**（E3：不报错、不提示）
                    if (body.isEmpty()) return@Button
                    when (val r = store.capture(body, source = SOURCE_TILE)) {
                        is CaptureResult.Saved -> onSaved()
                        is CaptureResult.TooLong -> {
                            tooLong = context.getString(
                                R.string.capture_too_long, r.chars, r.limitBytes,
                            )
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = Space.md, bottom = Space.lg),
            ) {
                Text("保存")
            }
        }
    }
}

/** 捕获来源标记 —— 只用于本地统计，不参与同步。 */
const val SOURCE_TILE = "tile"
const val SOURCE_SHARE = "share"
const val SOURCE_WIDGET = "widget"
