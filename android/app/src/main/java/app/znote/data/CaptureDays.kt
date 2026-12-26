package app.znote.data

import java.time.Instant
import java.time.ZoneId

/**
 * 一个**本地自然日**对应的 epoch 毫秒半开区间 `[from, to)`（V2.124 · 纯函数 · 可 JVM 单测）。
 *
 * ## 为什么要有它
 *
 * 「今日捕获 / 近 7 日」原来数的是 `stats` 表里 `action='capture'` 的**事件数** ——
 * **导入的条目不算**（导入只写块、不写 stats）→ 用户导入 2 条后「今日捕获 5」而「全部」7 条，
 * 同一屏上两个数字对不上（2026-12-24 走查 · 高级用户小问题 18）。
 * 改成**按条目口径**后要拿到的就是「`blocks.created_at` 落在本地今天的区间里」——
 * 边界一定是**本地时区的自然日**（用 UTC 切天会让中国大陆凌晨 0–8 点的条目算进「昨天」）。
 *
 * ⚠️ `blocks.created_at` 的单位是**毫秒**（`System.currentTimeMillis()`）——
 *    与 `created_at` 的写入处（`NoteStore.capture`）同一个单位。
 */
internal data class EpochWindow(val from: Long, val to: Long) {
    /** 该时刻是否落在区间内（**左闭右开** —— 午夜 00:00 属于新的一天）。 */
    fun contains(ts: Long): Boolean = ts >= from && ts < to
}

/**
 * 「今天往前 [daysBack] 天」那个本地自然日的 epoch 毫秒区间 —— 纯函数。
 *
 * @param daysBack `0` = 今天；`6` = 今天往前 6 天（近 7 日窗口的左端）
 * @param now 参考时刻（默认当前时刻）—— 传进来是为了可测
 * @param zone 时区（默认系统时区）
 */
internal fun localDayWindow(
    daysBack: Int = 0,
    now: Long = System.currentTimeMillis(),
    zone: ZoneId = ZoneId.systemDefault(),
): EpochWindow {
    val day = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().minusDays(daysBack.toLong())
    val from = day.atStartOfDay(zone).toInstant().toEpochMilli()
    val to = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
    return EpochWindow(from, to)
}

/**
 * 「今日捕获」/「近 7 日」的**统计区间**（V2.124）—— 纯函数。
 *
 * @param days 窗口天数（1 = 今天；7 = 今天 + 往前 6 天）
 * @return 左闭右开区间 `[今天往前 days-1 天的 00:00, 明天的 00:00)`
 */
internal fun recentDayWindow(
    days: Int,
    now: Long = System.currentTimeMillis(),
    zone: ZoneId = ZoneId.systemDefault(),
): EpochWindow {
    val span = if (days < 1) 1 else days
    val from = localDayWindow(span - 1, now, zone).from
    val to = localDayWindow(0, now, zone).to
    return EpochWindow(from, to)
}
