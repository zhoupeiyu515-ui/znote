package app.znote.ui

import app.znote.core.ExportBridge
import app.znote.data.NoteStore
import app.znote.model.DueBuckets
import app.znote.nav.PresetViews
import app.znote.data.allTypesForExport
import app.znote.data.filterSubjects
import app.znote.data.summariesOf

/**
 * **视图求值** —— 预置视图的**唯一**执行入口（Rust filter 引擎）。
 *
 * ## 为什么抽出来
 *
 * 原先求值逻辑写在 `AllScreen` 的私有函数 `runView` 里，刊头计数拿不到它 →
 * 刊头只能自己数一遍「有 due 且非终态」，**与视图覆盖的集合不是一回事**
 * （本轮修掉的原问题：文案「今天到期」/ 统计不限日期 / 跳转只到「已逾期」）。
 *
 * 现在**两边走同一个入口、同一条表达式** → 集合按构造相等。
 *
 * ## 为什么不把表达式写在 Kotlin 里
 *
 * ⚠️ **预置视图清单在 Rust**（`core-model::filter::PRESET_VIEWS`，权威源），
 *    Android 侧**只引用不复制**（`CLAUDE.md` §3.2）——
 *    表达式、日期基准的注入方式、`status != "done"` 的语义全在 Rust 一份。
 *
 * ⚠️ **不硬编码 `"done"`**：Rust 表达式里写的是 `status != "done"`，
 *    这是**预置视图的既定语义**（不是 Android 侧的终态判定）；
 *    Android 侧自己的「终态」判定走 `type_def` 推导（`NoteStore.terminalStatusLiterals`），
 *    两者是**不同的东西**：前者是视图的固定条件，后者是用户自定义类型的终态。
 */
object Views {

    /**
     * 求一个预置视图的**条目 id 列表**。
     *
     * @param store 数据源。
     * @param viewId 视图 ID（`PresetViews` 里的；`timeline` / `recent` 不是 filter → 返回空）。
     * @param today 「今天」（ISO 日期串）。
     */
    fun subjectIds(store: NoteStore, viewId: String, today: String): List<String> {
        val expr = PresetViews.exprOf(viewId) ?: return emptyList()
        val types = store.allTypesForExport()
        // ⚠️ **`has due` 类的存在性条件提前到 SQL**（`propertyKey = "due"`）——
        //    这不是业务筛选，只是避免为了算一个计数把整表拉进内存。
        val prefilter = when (viewId) {
            DueBuckets.TODAY_VIEW_ID, "overdue", "week" -> "due"
            else -> null
        }
        return store.filterSubjects(prefilter)
            .filter { subject ->
                runCatching {
                    ExportBridge.matches(
                        src = expr,
                        typeId = subject.typeId,
                        properties = subject.properties,
                        today = today,
                        visibleTypes = types,
                    )
                }.getOrDefault(false)
            }
            .map { it.id }
    }

    /**
     * 求一个预置视图的**条目摘要**（顺序 = 库的 `updated_at DESC`）。
     */
    fun summaries(store: NoteStore, viewId: String, today: String): List<app.znote.data.BlockSummary> {
        val ids = subjectIds(store, viewId, today)
        if (ids.isEmpty()) return emptyList()
        return store.summariesOf(ids)
    }

    /**
     * 求一个预置视图的**条数** —— 刊头计数走这条。
     *
     * ⚠️ **只数，不装配摘要** → 不读 body/title → 计数路径没有 N+1。
     */
    fun count(store: NoteStore, viewId: String, today: String): Int =
        subjectIds(store, viewId, today).size
}
