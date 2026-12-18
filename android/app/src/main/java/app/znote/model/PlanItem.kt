package app.znote.model

/**
 * 「计划项」—— 今日屏「今日」页签的展示单位 —— **T-P0-08**。
 *
 * ## 为什么不复用 [app.znote.data.BlockSummary]
 *
 * `BlockSummary` 被 8 个屏共用（收集箱 / 全部 / 搜索 / 回收站 / …），
 * 往里加 `estMin` / `prio` 会让那 8 个屏都去查它们**用不到**的属性（N+1 放大）。
 * 今日屏需要的字段组合也不一样（要有预估与优先级做胶囊）→ 单独一个查询结果类型。
 *
 * ## 字段来源（全是 EAV 属性，没有一个是表列）
 *
 * `id` / `updatedAt` 来自 `blocks`；其余来自 `properties`：
 * `title` / `body` / `status` / `due` / `est` / `prio`。
 *
 * ⚠️ `estMin` 是**分钟**（`est` 属性的存储单位），显示要经 [PlanText.formatEst]。
 * ⚠️ `prio` 存**枚举字面量**（`high` / `mid` / `low`），显示要换成 label（「高」…）。
 *
 * 纯数据类，无 Android 依赖 → 可 JVM 单测。
 */
data class PlanItem(
    val id: String,
    /** 标题 —— **已做过回落**（`title` 空则取正文首行，见 [Titles.fallback]）。 */
    val title: String,
    /** 正文（`ui_hint = Body` 的 `body` 属性）。 */
    val body: String,
    /** 状态枚举字面量；没有该属性时为 null。 */
    val status: String?,
    /** 截止日（ISO8601 UTC）；没有或为空串时为 null。 */
    val due: String?,
    /** 预估耗时（分钟）；没有该属性时为 null。 */
    val estMin: Int?,
    /** 优先级字面量；没有该属性时为 null。 */
    val prio: String?,
    val updatedAt: Long,
)
