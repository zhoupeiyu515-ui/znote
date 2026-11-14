package app.znote.ui

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import kotlinx.coroutines.CoroutineScope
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

    /**
     * 弹一条 Snackbar；用户点了 action 就回调 [onAction]。
     *
     * @param message 文案
     * @param actionLabel 操作按钮文案（`null` = 不带操作）
     * @param duration 停留时长 —— **带操作按钮时必须给足用户反应时间**
     *        （「撤销」点不到 = 功能等于不存在）
     * @param onAction 用户点了操作按钮时的回调
     */
    fun show(
        message: String,
        actionLabel: String? = null,
        duration: SnackbarDuration = if (actionLabel == null) {
            SnackbarDuration.Short
        } else {
            SnackbarDuration.Long
        },
        onAction: (() -> Unit)? = null,
    ) {
        scope.launch {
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
