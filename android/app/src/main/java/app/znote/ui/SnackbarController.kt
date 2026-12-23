package app.znote.ui

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Snackbar 控制器 —— **放在 NavHost 之上**，跨转场存活。
 *
 * ⚠️ **Material3 1.4.0 没有 `rememberSnackbarHostState()`**（不在公开 API 里；
 *    `SnackbarHostState()` 是公开构造器）→ 用 `remember { SnackbarHostState() }`。
 *
 * ⚠️ 这不是 `@Composable` → 不违反 `CLAUDE.md` §3.1「`@Composable` 不得含副作用」。
 */
class SnackbarController(
    private val hostState: SnackbarHostState,
    private val scope: CoroutineScope,
) {

    /** 正在显示（或排队等锁）的那一条 —— 新 `show` 先 cancel 它（V2.118）。 */
    private var currentJob: Job? = null

    /**
     * 弹一条 Snackbar；用户点了 action 就回调 [onAction]。
     *
     * @param message 文案
     * @param actionLabel 操作按钮文案（`null` = 不带操作）
     * @param duration 停留时长 —— 默认 **Short（4 秒）**（V2.118）：此前带操作按钮时用
     *        `Long`（10 秒），用户反馈「十秒太长」；4 秒对一行短句 + 一个撤销按钮够用。
     * @param onAction 用户点了操作按钮时的回调 —— **可以是挂起函数**（2026-12-22 · A6）。
     *   写库类撤销请在回调里 `withContext(Dispatchers.IO) { … }`：它在 Main 协程里执行，
     *   不要在主线程同步写 SQLite（批量撤销会卡住主线程）；回调里仍可直接改 Compose state。
     */
    fun show(
        message: String,
        actionLabel: String? = null,
        duration: SnackbarDuration = SnackbarDuration.Short,
        onAction: (suspend () -> Unit)? = null,
    ) {
        // V2.118：**新消息顶掉旧消息，不排队**。
        //   M3 的 `SnackbarHostState.showSnackbar` 是 Mutex FIFO 队列 —— 连续操作触发多次
        //   `show`（如连存 5 条「已存入待整理」）时，后一条要等前一条计时结束才出现，
        //   同文案攒成一长串 → 用户反馈「一直不消失，切屏才没」。
        //   取消上一条的协程 → `showSnackbar` 的 finally 会清 `currentSnackbarData` 并释放锁
        //   → 新的这条立即接上（它会在锁上等旧的那条 finally 跑完，不会互相覆盖）。
        //   被取消的那条不触发 [onAction]（其协程在 `showSnackbar` 处被取消）。
        currentJob?.cancel()
        currentJob = scope.launch {
            val result = hostState.showSnackbar(
                message = message,
                actionLabel = actionLabel,
                withDismissAction = false,
                duration = duration,
            )
            if (result == SnackbarResult.ActionPerformed) {
                onAction?.invoke()
            }
        }
    }
}
