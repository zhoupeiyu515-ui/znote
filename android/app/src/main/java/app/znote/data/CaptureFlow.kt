package app.znote.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 捕获入口共用的「IO + 异常兜底」保存（2026-12-22 · A5）。
 *
 * 三个零 UI 入口（`CaptureSheet` / `CaptureActivity` / `ShareTargetActivity`）此前各自写
 * `runCatching { withContext(IO) { store.capture(...) } }` —— 复制三份、也没有一处可测。
 * 抽到这里：
 * - 返回 [Result]（失败不向外抛）→ 调用方保留用户输入、给可见提示、`saving` 复位可重试；
 * - [typeId] 是函数：读默认类型偏好也包在 IO + 兜底里（不会在主线程碰 prefs / 注册表）。
 */
internal suspend fun captureSafely(
    store: NoteStore,
    text: String,
    source: String,
    typeId: () -> String,
): Result<CaptureResult> = runCatching {
    withContext(Dispatchers.IO) {
        store.capture(text, source = source, typeId = typeId())
    }
}
