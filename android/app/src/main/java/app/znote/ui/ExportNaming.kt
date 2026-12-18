package app.znote.ui

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 导出快照的文件名与展示时间 —— 纯函数（可 JVM 单测）。
 *
 * 文件名带时间戳（到分钟）：同一位置连续导出不会互相覆盖，
 * 用户也能一眼看出哪份是最新快照。
 */
internal fun exportFileName(
    isJson: Boolean,
    nowMillis: Long,
    zone: ZoneId = ZoneId.systemDefault(),
): String {
    val stamp = DateTimeFormatter.ofPattern("yyyyMMdd-HHmm")
        .withZone(zone)
        .format(Instant.ofEpochMilli(nowMillis))
    val ext = if (isJson) "json" else "md"
    return "z-note-backup-$stamp.$ext"
}

/** 导出屏「上次导出」的展示文本（本地时区 `yyyy-MM-dd HH:mm`）。 */
internal fun exportTimeLabel(
    millis: Long,
    zone: ZoneId = ZoneId.systemDefault(),
): String = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
    .withZone(zone)
    .format(Instant.ofEpochMilli(millis))
