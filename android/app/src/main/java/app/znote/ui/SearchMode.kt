package app.znote.ui

import app.znote.data.BlockSummary

/**
 * 搜索模式（S02 寄生在 S04 内）—— **纯逻辑**（无 Android 依赖 → 可 JVM 单测）。
 *
 * ## 为什么是纯函数
 *
 * 搜索结果**渲染**在 JVM 上没法断言，但**判定规则**可以：
 * 哪些结果留下、什么算空态、结果怎么排序 —— 这些是规则，规则就该可测。
 * （与 `ui/DetailSections.kt` 同一套路：**UI 渲染在 JVM 上无法断言 →
 * 把判定抽成纯函数再单测**。）
 *
 * ## 形态（D61 + `SPEC-screens.md` S02）
 *
 * ```
 * ┌─────────────────────────────────────┐
 * │  全部                       03 / 04  │
 * ├─────────────────────────────────────┤
 * │  ⌕ 搜索正文 / 标题 / 标签 / 类型名  12│  ← SearchSlot（就地过滤，不换屏）
 * │  [全部] [待办] [笔记] [灵感] [按时间] │  ← 二次筛选 chip（仅搜索态出现）
 * │  · 结果 1                          │
 * │  · 结果 2                          │
 * └─────────────────────────────────────┘
 * ```
 *
 * ⚠️ **就地过滤，不换屏**（`SPEC-screens.md:201` 硬性要求）——
 *    输入不触发导航、结果不换屏；只是当前屏的内容变了。
 */
object SearchMode {

    /**
     * 二次筛选的**维度**。
     *
     * ⚠️ **三个维度彼此独立**（`SPEC-screens.md:205`：类型 / 状态 / 时间）：
     *    - **类型**：按 `type_id` 收窄（类型来自 `type_def` → **不硬编码类型 id**）；
     *    - **状态**：按 `status` 字面量收窄；
     *    - **时间**：按更新时间倒序（原型「按时间」chip）。
     *
     * ⚠️ 各维度的 chip **可独立开关**（不是单选一列）—— 单选会导致
     *    「选了类型就选不了状态」。
     *
     * @param typeId 类型 ID（`null` = 不按类型收窄）。
     * @param status 状态字面量（`null` = 不按状态收窄）。
     * @param newestFirst 是否按更新时间倒序。
     */
    data class Filter(
        /** 选中的类型 ID（`null` = 全部类型）。 */
        val typeId: String? = null,
        /** 选中的状态字面量（`null` = 全部状态）。 */
        val status: String? = null,
        /** 是否按捕获时间倒序（新的在前）。 */
        val newestFirst: Boolean = false,
    ) {
        /** 是否是「不过滤」的默认态。 */
        val isDefault: Boolean get() = typeId == null && status == null && !newestFirst
    }

    /**
     * 对搜索结果做**二次筛选**。
     *
     * ⚠️ **顺序**：先按维度收窄，再按时间排序 —— 排序必须在收窄之后
     *    （先排再滤结果一样，但先滤后排更省）。
     */
    fun apply(hits: List<BlockSummary>, filter: Filter): List<BlockSummary> {
        var out = hits
        if (filter.typeId != null) {
            out = out.filter { it.typeId == filter.typeId }
        }
        if (filter.status != null) {
            out = out.filter { it.status == filter.status }
        }
        if (filter.newestFirst) {
            // ⚠️ **按更新时间倒序**（新的在前）—— 与列表的默认序一致。
            out = out.sortedByDescending { it.updatedAt }
        }
        return out
    }

    /**
     * 空态判定 —— **结果为空**时的呈现。
     *
     * @param query 当前搜索词（去空白后）。
     * @param hitCount 全文检索命中的条数（**未二次筛选前**）。
     * @param shownCount 二次筛选后留下的条数。
     */
    fun emptyStateOf(query: String, hitCount: Int, shownCount: Int): EmptyState? {
        val q = query.trim()
        // ⚠️ **没有搜索词 → 不是空态** —— 那就是普通的「这个视图里还没有条目」。
        if (q.isEmpty()) return null
        // ⚠️ **有结果 → 不是空态**（二次筛选后还有东西 → 正常渲染列表）。
        if (shownCount > 0) return null
        // ⚠️ **区分两种空**（文案与引导不同）：
        //    ① 一个都没命中 → 换词；
        //    ② 命中了但被二次筛选滤光 → 放宽筛选。**后者不是「没找到」** ——
        //    说「换个词试试」会让用户以为搜索坏了。
        return if (hitCount == 0) {
            EmptyState(
                title = "没找到匹配的内容",
                hint = "试试更短的关键词，或换个筛选条件。",
            )
        } else {
            EmptyState(
                title = "当前筛选下没有结果",
                hint = "有 $hitCount 条命中了搜索，放宽筛选条件就能看到。",
            )
        }
    }

    /**
     * 搜索模式的空态文案。
     */
    data class EmptyState(
        /** 标题。 */
        val title: String,
        /** 提示（**必须给出下一步动作** —— 不得是死路）。 */
        val hint: String,
    )
}
