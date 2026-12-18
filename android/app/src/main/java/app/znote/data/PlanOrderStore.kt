package app.znote.data

import android.content.Context

/**
 * 今日屏「今日」页签的**本地顺序表** —— **T-P0-08**。
 *
 * ## 为什么**只存本地**
 *
 * 原型注释（`prototype/legacy/index.html:2553`）明确：`planOrder` 是 **UI 状态**，
 * 不写进块数据、不跨端同步。理由：
 * - 顺序表达的是「我这台设备上今天先看哪条」——**不是条目本身的属性**；
 *   把它写成 EAV 属性等于给「今天」这个临时视角发一张永久身份卡（D31 的边界：只有
 *   类型定义里声明过的业务字段才配进 EAV）；
 * - 同步要处理 LWW / 冲突合并，而顺序是**无冲突的纯偏好** → 付出同步代价换不到正确性。
 *
 * ## 存储形态
 *
 * 一个 **逗号分隔的块 id 字符串**（键 [KEY_PLAN_ORDER]）。不用 JSON：
 * 值只是 id 列表，逗号分隔已无歧义（块 id 是 Crockford Base32，不含逗号），
 * 且省掉一次 JSON 解析。
 *
 * ⚠️ **读到脏数据不抛**：任何无法识别的片段（空串 / 重复 id）由
 *    [app.znote.model.PlanText.order] 自行挡掉（取不到对应条目就跳过、重复只取一次）。
 */
class PlanOrderStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** 本地顺序的 id 列表；未设置过时为空表（= 按查询原顺序展示）。 */
    fun load(): List<String> {
        val raw = prefs.getString(KEY_PLAN_ORDER, null) ?: return emptyList()
        return raw.split(SEPARATOR).filter { it.isNotBlank() }
    }

    /** 覆盖写入本地顺序（半屏「调整顺序」确认后调用）。 */
    fun save(ids: List<String>) {
        prefs.edit()
            .putString(KEY_PLAN_ORDER, ids.filter { it.isNotBlank() }.joinToString(SEPARATOR))
            .apply()
    }

    companion object {
        const val PREFS_NAME = "znote_plan"

        /** SharedPreferences 键 —— 原型 `STATE.planOrder` 的落盘键。 */
        const val KEY_PLAN_ORDER = "plan_order"

        /** id 之间的分隔符（块 id 字符集是 Crockford Base32 → 不含逗号）。 */
        private const val SEPARATOR = ","
    }
}
