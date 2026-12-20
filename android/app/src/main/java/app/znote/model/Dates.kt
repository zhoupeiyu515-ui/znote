package app.znote.model

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * 日期转换 —— **ISO8601 UTC 存储，本地时区显示**。
 *
 * 规格：`docs/SPEC-editor.md` §3.3（`Date` 输入器「存 ISO8601 UTC」）。
 *
 * 纯 `java.time`，**无 Android 依赖** → 可做 JVM 单元测试
 * （`app/src/test/java/app/znote/model/DatesTest.kt`）。
 *
 * ## 为什么存 UTC、显示本地
 *
 * `Value::Date` 在 `core-model` 里的语义是 **ISO8601 UTC**（`SPEC-core-model.md` §1.2）。
 * 同一个值在不同设备上必须表示**同一时刻**，所以存储用 UTC；
 * 而用户看到的是「哪一天」→ 显示时换回本地时区。
 *
 * ⚠️ 边界：**「截止」是日期而非时刻** —— 存的是「本地那天的 00:00」对应的 UTC 瞬间。
 * 这样在东八区是 `2026-11-19T16:00:00Z`，在 UTC 时区是 `2026-11-20T00:00:00Z` ——
 * **同一个值在不同时区会显示成不同的日期**。这是「按本地日历日定义截止」的固有代价，
 * v1 接受（跨时区使用是低频场景）。
 *
 * ⚠️ **V2.76 起可选时分**（owner 授权）：`Value::Date` 的存储形态不变（仍是 ISO8601 UTC
 * 字符串）—— 带时刻的 due 就是那个 UTC 瞬间，**没有新值语义、没有新字段**
 * （`SPEC-editor.md` §3.3 Date 输入器）。不带时刻的 due 仍按「本地那天的 00:00」写，
 * 于是两种形态在同一个字段里共存：**本地显示时刻为 00:00 = 只到日期**。
 */
object Dates {

    /** 本地日期 → ISO8601 UTC（`2026-11-20T00:00:00Z` 形态）。 */
    fun toIsoUtc(date: LocalDate, zone: ZoneId = ZoneId.systemDefault()): String =
        date.atStartOfDay(zone).toInstant().toString()

    /**
     * 本地日期 + 时分 → ISO8601 UTC（带时刻的 due）。
     *
     * ⚠️ 与 [toIsoUtc] 的日期重载**同一条存储形态** —— 只是本地时刻不是 00:00，
     *    所以返回值在本地时区还原时带时分（`2.5` 的显示规则见 `PlanText.dueBadge`）。
     */
    fun toIsoUtc(
        date: LocalDate,
        hour: Int,
        minute: Int,
        zone: ZoneId = ZoneId.systemDefault(),
    ): String = date.atTime(hour, minute).atZone(zone).toInstant().toString()

    /** ISO8601 → 本地日期；解析失败返回 null（**不抛** —— 输入来自用户数据）。 */
    fun toLocalDate(iso: String, zone: ZoneId = ZoneId.systemDefault()): LocalDate? = runCatching {
        Instant.parse(iso).atZone(zone).toLocalDate()
    }.getOrNull()

    /** ISO8601 → 本地日期时间（日期 + 时分）；解析失败返回 null。 */
    fun toLocalDateTime(iso: String, zone: ZoneId = ZoneId.systemDefault()): LocalDateTime? =
        runCatching { Instant.parse(iso).atZone(zone).toLocalDateTime() }.getOrNull()

    /**
     * ISO8601 → 本地时刻；解析失败返回 null。
     *
     * ⚠️ 「只到日期」的 due 存的是本地 00:00 → 这里返回 [LocalTime.MIDNIGHT]，
     *    调用方据此判断要不要显示时分。
     */
    fun toLocalTime(iso: String, zone: ZoneId = ZoneId.systemDefault()): LocalTime? =
        toLocalDateTime(iso, zone)?.toLocalTime()

    /** ISO8601 → UTC 毫秒；解析失败返回 null。 */
    fun toUtcMillis(iso: String): Long? = runCatching { Instant.parse(iso).toEpochMilli() }.getOrNull()

    /** 本地日期 → UTC 毫秒（Material3 `DatePicker` 的初值）。 */
    fun toUtcMillis(date: LocalDate, zone: ZoneId = ZoneId.systemDefault()): Long =
        date.atStartOfDay(zone).toInstant().toEpochMilli()

    /**
     * UTC 毫秒 → 本地日期（Material3 `DatePicker` 的选中值）。
     *
     * ⚠️ Material3 的 `DatePicker` 用 **UTC 毫秒**表示「日历日」，
     * 所以这里按 **UTC** 解释，不能按本地时区换算 —— 否则会偏一天。
     */
    fun fromUtcMillis(millis: Long, zone: ZoneId = ZoneId.systemDefault()): LocalDate =
        Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
}
