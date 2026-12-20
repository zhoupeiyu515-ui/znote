package app.znote.capture

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import app.znote.R
import app.znote.ZNoteApp
import app.znote.data.CaptureResult
import app.znote.data.defaultCaptureTypeId

/**
 * 捕获入口 ①：Share target（ACTION_SEND · text/plain）。
 *
 * **零 UI 零决策**（产品原则 P1）：内容已经由分享方给定 → 直接落盘 → 一条 Toast 确认 → 立即退出。
 * 不弹任何界面，是所有捕获入口里摩擦最低的一条。
 */
class ShareTargetActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val store = (application as ZNoteApp).store
        val text = intent.extractSharedText()

        if (text.isNullOrBlank()) {
            Toast.makeText(this, R.string.capture_empty, Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        // 数据库起不来时不外抛 —— 捕获入口是零摩擦路径，崩掉等于内容丢失
        if (store == null) {
            Toast.makeText(this, R.string.capture_failed, Toast.LENGTH_LONG).show()
            finish()
            return
        }

        // ⚠️ **超长拒绝保存**（SPEC-editor.md §5.2 / E14）—— 不截断。
        //    分享路径是零 UI 的，没有「拆成多条」的按钮可给 → 只能明确告知未保存。
        //    （阶段 B 的附件 / 长文方案会覆盖这个缺口。）
        when (
            val r = store.capture(
                text,
                source = SOURCE_SHARE,
                // S22 首次设置里选的默认类型（没选 / 已被删 → 回落 `todo`）
                typeId = defaultCaptureTypeId(this, store),
            )
        ) {
            is CaptureResult.Saved -> {
                Toast.makeText(this, R.string.capture_saved, Toast.LENGTH_SHORT).show()
                finish()
            }
            is CaptureResult.TooLong -> {
                Toast.makeText(this, R.string.capture_too_long_share, Toast.LENGTH_LONG).show()
                finish()
            }
        }
    }

    /** 取分享的文本。优先 `EXTRA_TEXT`，其次 `EXTRA_SUBJECT`（部分 App 只给标题）。 */
    private fun Intent.extractSharedText(): String? {
        getStringExtra(Intent.EXTRA_TEXT)?.let { if (it.isNotBlank()) return it }
        getStringExtra(Intent.EXTRA_SUBJECT)?.let { if (it.isNotBlank()) return it }
        return null
    }
}
