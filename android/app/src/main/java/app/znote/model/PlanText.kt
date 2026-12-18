package app.znote.model

/**
 * 今日屏的**展示文案与本地顺序**规则 —— 纯函数（无 Android 依赖 → 可 JVM 单测）。
 *
 * 抽出来的理由与 [Titles] / [app.znote.ui.DetailSections] 相同：
 * UI 渲染在 JVM 上没法断言，而「排序错」与「文案错」是**用户直接看得见**的错误
 * → 把规则本身抽成可测的纯函数。
 */
object PlanText {

    /** 没有预估耗时时的占位 —— 与原型 `fmtEst` 的空值语义一致（显示「—」）。 */
    const val EMPTY_EST = "—"

    /**
     * 分钟 → `h/m` 文案（原型 `index.html:2514` 的 `fmtEst`）。
     *
     * | 输入 | 输出 |
     * |---|---|
     * | `null` / `0` / 负数 | `—` |
     * | `45` | `45m` |
     * | `60` | `1h` |
     * | `90` | `1h30m` |
     *
     * ⚠️ **0 显示「—」而不是「0m」** —— 0 分钟在语义上等于「没设」；
     *    显示「0m」会让用户以为设过值。
     * ⚠️ 负数（不该出现，但库里的数是用户可写的）按「没设」处理，不抛异常。
     */
    fun formatEst(minutes: Int?): String {
        if (minutes == null || minutes <= 0) return EMPTY_EST
        val h = minutes / 60
        val m = minutes % 60
        return when {
            h == 0 -> "${m}m"
            m == 0 -> "${h}h"
            else -> "${h}h${m}m"
        }
    }

    /**
     * 按**本地顺序**重排计划项（原型 `index.html:2506-2513` 的 `planItems`）。
     *
     * ## 规则
     *
     * ① 顺序表里有的 → **按顺序表**；
     * ② 顺序表里没有的（新加入计划的、或顺序表是上轮遗留的）→ **按传入顺序追加在后**；
     * ③ 顺序表里指向已不存在条目的 id → **静默丢弃**（条被删了 / 取消计划了）。
     *
     * ## 为什么顺序表是「本地」的
     *
     * 原型注释（`index.html:2553`）明确 `planOrder` **不写数据、不跨端同步** ——
     * 它表达的是「我这台设备上今天先看哪条」，不是条目本身的属性。
     * 因此调用方用 SharedPreferences 存它（`app.znote.data.PlanOrderStore`），本函数只做纯计算。
     *
     * ⚠️ **重复 id 只取一次**：顺序表被写入脏数据（同一 id 出现两次）时
     *    不能把同一个卡片渲染两遍。
     */
    fun order(order: List<String>, items: List<PlanItem>): List<PlanItem> {
        if (items.isEmpty()) return emptyList()
        val byId = items.associateBy { it.id }
        val out = ArrayList<PlanItem>(items.size)
        val used = HashSet<String>(items.size)
        for (id in order) {
            // ③ 已删除的 id 取不到 → 跳过；⚠️ 重复 id 靠 `used` 挡掉
            val item = byId[id] ?: continue
            if (used.add(id)) out += item
        }
        // ② 不在顺序表里的，保持**查询原顺序**
        for (item in items) {
            if (used.add(item.id)) out += item
        }
        return out
    }
}
