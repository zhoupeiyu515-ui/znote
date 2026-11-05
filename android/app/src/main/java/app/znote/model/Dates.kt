package app.znote.model

import java.time.Instant
import java.time.LocalDate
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
 */
object Dates {

    /** 本地日期 → ISO8601 UTC（`2026-11-20T00:00:00Z` 形态）。 */
    fun toIsoUtc(date: LocalDate, zone: ZoneId = ZoneId.systemDefault()): String =
        date.atStartOfDay(zone).toInstant().toString()

    /** ISO8601 → 本地日期；解析失败返回 null（**不抛** —— 输入来自用户数据）。 */
    fun toLocalDate(iso: String, zone: ZoneId = ZoneId.systemDefault()): LocalDate? = runCatching {
        Instant.parse(iso).atZone(zone).toLocalDate()
    }.getOrNull()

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
