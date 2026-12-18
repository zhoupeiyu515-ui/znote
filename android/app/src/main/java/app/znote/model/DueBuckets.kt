package app.znote.model

/**
 * 到期口径 —— **刊头计数与 S04 视图跳转的共同定义处**（纯函数，无 Android 依赖 → 可 JVM 单测）。
 *
 * ## 为什么要有这个文件
 *
 * 刊头那一行曾经是**三方不一致**的：
 *
 * | 项 | 原状 | 问题 |
 * |---|---|---|
 * | 文案 | 「N 项今天到期」 | 说的是「今天」 |
 * | 统计 | `listDueOpen()`（due 非空 + 状态非终态，**不限日期**） | 数出来含**未来**到期 |
 * | 跳转 | `overdue` 视图（`due < today`） | 只显示**已逾期**子集 |
 *
 * → 用户点进去看到的条数与刊头数字对不上（刊头 10 · 点进去只剩 3）。
 *
 * ## 本文件确立的**唯一口径**
 *
 * **「到期未完成」= S04「今天」视图所覆盖的集合。**
 *
 * 该集合由 **Rust 权威清单**定义（`core-model::filter::PRESET_VIEWS` 的 `today` 项）：
 *
 * ```
 * has due AND due <= today AND status != "done"
 * ```
 *
 * 三者自洽的证明：
 *
 * - **文案**：[dueCountLabel] —— 「N 项到期未完成」（**不说「今天」**：口径含逾期）；
 * - **统计**：`ui/DueCount.count` —— **直接对同一份表达式求值**（同一个 FFI 引擎、
 *   同一个 `today` 基准、同一批类型定义）→ **集合按构造相等**，不靠人工对齐；
 * - **跳转**：[TODAY_VIEW_ID] → S04 的「今天」预置视图 → 点进去看到的条数 **== 刊头数字**。
 *
 * ⚠️ **口径不在 Kotlin 里重写一遍**（那会让两边漂移）：Rust 的表达式是唯一落点，
 *    Android 侧只**引用**它（`PresetViews.exprOf(TODAY_VIEW_ID)`）——
 *    这与 `CLAUDE.md` §3.2「Android 侧不得复制 core 的规则」一致，
 *    也避免在 Kotlin 里硬编码 `"done"`。
 *
 * ⚠️ **「今天」= 本地日历日**（[today]）—— 与 Android 侧其它地方
 *    （`AllScreen` 的 `LocalDate.now()`）同源。Rust 侧的 `today` 基准由调用方注入
 *    → 两侧同一天。
 */
object DueBuckets {

    /**
     * S04 的「今天」预置视图 ID —— **刊头计数的跳转目标**。
     *
     * ⚠️ 这个 ID 必须与 `core-model::filter::PRESET_VIEWS` 里的 `today` 一致 ——
     *    它既是路由参数，也是取表达式的钥匙。
     */
    const val TODAY_VIEW_ID = "today"

    /**
     * 「今天」—— 本地日历日（`YYYY-MM-DD`）。
     *
     * ⚠️ **本地时区**（不是 UTC）—— 截止日是「哪一天」的事（`model/Dates.kt` 的纪律：
     *    存 UTC、显示本地）。
     */
    fun today(zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): String =
        java.time.LocalDate.now(zone).toString()

    /**
     * 刊头文案 —— **与统计口径同源**。
     *
     * ⚠️ 文案**不说「今天」**：口径含逾期（`due < today` 也满足 `due <= today`），
     *    说「今天」会与实际集合不符 —— 这正是本轮修掉的原问题。
     */
    fun dueCountLabel(count: Int): String = "$count 项到期未完成"
}
