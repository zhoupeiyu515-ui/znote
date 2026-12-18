package app.znote.ui

import app.znote.data.BlockSummary

/**
 * `Ref` 输入器（**条目选择器**）的判定规则 —— **T-P0-06**（输入器 7/7 收口）。
 *
 * ## 为什么抽成纯函数
 *
 * 选择器的**渲染**在 JVM 上没法断言，但**规则**可以：
 * 哪些条目能选（排除自身）· 怎么排（按更新时间倒序）· 空态是哪种。
 * 规则若只写在 Compose 里 → 要 Android 才能跑 = **断言不了**。
 * （与 `ui/SearchMode.kt` / `ui/DetailSections.kt` 同一套路。）
 *
 * ## 四条硬规则
 *
 * ① **只能选已存在的条目**（`SPEC-editor.md` §3.3「`Ref` 输入器 = 条目选择器」）：
 *    结果全部来自**真实存在的块**（`NoteStore.search` / `NoteStore.listRecent`）
 *    → **不提供「新建条目并引用」入口**。
 * ② **禁止自引用**（与 `NoteStore.referrersOf` 同一纪律，`NoteStore.kt:1709`）：
 *    本条目不出现在自己的候选里 —— 自己指向自己没有意义。
 * ③ **排序 = 按更新时间倒序** —— 新的在前（与列表默认序一致）。
 * ④ **空态分三种**（与 `SearchMode` 同一纪律）：「本机一条都没有」/「只有自己」
 *    /「有搜索词但没命中」—— **引导不同，文案不能混**（混为一谈会让用户以为搜索坏了）。
 *
 * ⚠️ **本文件不碰数据库** —— 查询在 `NoteStore`（数据层），这里只管「拿到结果之后怎么判」。
 */
object RefPicker {

    /** 浏览模式（无搜索词）最多列几条。 */
    const val BROWSE_LIMIT = 50

    /** 搜索模式最多列几条。 */
    const val SEARCH_LIMIT = 50

    /** 空态 · 有搜索词但没命中。 */
    const val EMPTY_MATCH_TITLE = "没有匹配的条目"

    const val EMPTY_MATCH_HINT =
        "换个关键词试试 —— 这里只列出本机已存在、且不是本条目自身的条目。"

    /** 空态 · 本机一条条目都没有。 */
    const val EMPTY_STORE_TITLE = "还没有可引用的条目"

    const val EMPTY_STORE_HINT = "先记一条，再回到这里把它设为来源。"

    /** 空态 · 本机只有本条目自己（不能自引用 → 候选被清空）。 */
    const val EMPTY_SELF_TITLE = "没有别的条目可引用"

    const val EMPTY_SELF_HINT = "条目不能引用自己 —— 先记一条别的条目再来。"

    /**
     * 空态。
     *
     * @param title 标题。
     * @param hint 提示（**必须给出下一步动作** —— 不得是死路）。
     */
    data class EmptyState(val title: String, val hint: String)

    /**
     * 候选条目 —— **排除自身** + **按更新时间倒序**。
     *
     * ⚠️ **自引用在这里被掐掉**，不在数据层 —— 数据层只负责「有哪些块」，
     *    「哪些能选」是**输入器的判定规则**（与 `SearchMode.apply` 同一分工）。
     *
     * ⚠️ **排序必须稳定** —— `updatedAt` 相同时保持入参顺序（`sortedBy` 是稳定排序）。
     *
     * @param items 数据层查回来的条目（搜索结果或最近列表）。
     * @param selfId 本条目 id（**要排除**）。
     */
    fun candidates(items: List<BlockSummary>, selfId: String): List<BlockSummary> =
        items.asSequence()
            .filter { it.id != selfId }
            .sortedByDescending { it.updatedAt }
            .toList()

    /**
     * 空态判定 —— 返回 `null` = **不是空态**（正常渲染列表）。
     *
     * ⚠️ **三种空要分开**（理由见类注释硬规则④）：
     * - 有搜索词 → 「没有匹配的条目」→ 引导**换词**；
     * - 无搜索词 + 一条都没有 → 「还没有可引用的条目」→ 引导**先记一条**；
     * - 无搜索词 + 有条目但只剩自己 → 「没有别的条目可引用」→ 引导**不能自引用**。
     *
     * @param query 当前搜索词（去空白后判断）。
     * @param shownCount **排除自身之后**留下的条数。
     * @param totalCount **排除自身之前**的条数（用来区分「本机空的」与「只剩自己」）。
     */
    fun emptyStateOf(query: String, shownCount: Int, totalCount: Int): EmptyState? {
        if (shownCount > 0) return null
        val q = query.trim()
        return when {
            q.isNotEmpty() -> EmptyState(EMPTY_MATCH_TITLE, EMPTY_MATCH_HINT)
            totalCount == 0 -> EmptyState(EMPTY_STORE_TITLE, EMPTY_STORE_HINT)
            else -> EmptyState(EMPTY_SELF_TITLE, EMPTY_SELF_HINT)
        }
    }
}
