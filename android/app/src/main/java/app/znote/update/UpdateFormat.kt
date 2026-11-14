package app.znote.update

/**
 * 更新流程里的**纯格式化逻辑** —— 抽出来是为了能单测。
 *
 * ⚠️ 这些函数**不碰 Android 框架** → 纯 JVM 单测即可（不用真机）。
 *
 * 依据：`CLAUDE.md` §3.2「可复用逻辑一律抽出来，不许埋进 UI 的 `when` 里」。
 */
object UpdateFormat {

    /**
     * 更新日志 → 展示用的条目列表。
     *
     * 清单的 `notes` 是**多行文本**，弹窗里每行渲染成一个 `· ` 条目（SPEC-update §8.2）。
     *
     * @param max 最多几条（超出截断 —— **日志要精简**，写太长没人看）
     */
    fun notesLines(notes: String?, max: Int = 8): List<String> =
        notes
            ?.lines()
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.take(max)
            ?: emptyList()

    /**
     * 预计剩余秒数。
     *
     * ⚠️ **返回 null = 「不知道」**，不是「0」——
     * 速率未知（首次回调）或已经下完时**宁可不给，也不给错的**（SPEC-update §8.2.1）。
     */
    fun remainingSeconds(total: Long, downloaded: Long, speedBytesPerSec: Long): Long? {
        if (speedBytesPerSec <= 0L) return null
        val left = total - downloaded
        if (left <= 0L) return null
        return left / speedBytesPerSec
    }

    /** 秒数 → 人话（「45 秒」/「1 分」/「1 分 20 秒」）。 */
    fun duration(seconds: Long): String = when {
        seconds < 60L -> "$seconds 秒"
        seconds % 60L == 0L -> "${seconds / 60L} 分"
        else -> "${seconds / 60L} 分 ${seconds % 60L} 秒"
    }

    /** 进度百分比（0~100）。总大小未知时返回 0。 */
    fun percent(downloaded: Long, total: Long): Int =
        if (total > 0L) ((downloaded * 100L) / total).toInt().coerceIn(0, 100) else 0
}
