package app.znote.model

import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale

/**
 * 列表卡片的**展示文案与本地顺序**规则 —— 纯函数（无 Android 依赖 → 可 JVM 单测）。
 *
 * 抽出来的理由与 [Titles] / [app.znote.ui.DetailSections] 相同：
 * UI 渲染在 JVM 上没法断言，而「排序错」与「文案错」是**用户直接看得见**的错误
 * → 把规则本身抽成可测的纯函数。
 */
object PlanText {

    /** 没有预估耗时时的占位 —— 与原型 `fmtEst` 的空值语义一致（显示「—」）。 */
    const val EMPTY_EST = "—"

    /**
     * 卡片的**第二行正文** —— 与标题逐字相同就返回 `null`（只显示一次）。
     *
     * ⚠️ **为什么必须去重**（V2.74 走查 P1-3）：捕获进来的单行条目
     *    `title` 是「正文首行」的回落（[Titles.fallback]）→ 与 `body` **逐字相同**
     *    → 卡片第一行粗体标题、第二行灰体正文是同一句话，纵向空间白吃一半。
     *
     * @param title 卡片标题（渲染时用的那一个，可能已带占位文案）
     * @param body 正文属性的值
     * @return 值得单独占一行时返回正文，否则 `null`
     */
    fun cardSecondLine(title: String, body: String): String? =
        body.takeIf { it.isNotBlank() && it.trim() != title.trim() }

    /**
     * 截止日的**卡片短标记**（本地时区）；没有就不画这个徽标。
     *
     * | 本地时刻 | 输出 |
     * |---|---|
     * | 00:00（只到日期） | `MM/DD` |
     * | 非 00:00（V2.76 起可选时分） | `MM/DD HH:mm` |
     *
     * ⚠️ 库里的 `due` 是 **ISO8601 UTC 时刻**（`SPEC-editor.md` §3.3），必须按本地时区
     *    还原成日期再格式化 —— 直接切字符串会切到 `T` 后面。
     * ⚠️ **00:00 不显示 `00:00`** —— 那正是「只选了日期」的存储形态（本地那天 00:00），
     *    把存储细节印在卡片上是噪音；只有真的选了时分才多出一段。
     * ⚠️ **详情页与卡片同款**（`DetailSections.displayValue` 也走本函数 —— V2.76 统一，
     *    此前详情页是 `2026-12-25`、卡片是 `12/25` 两套格式）。
     *
     * @param iso `due` 属性的 ISO8601 值；`null` / 空串 / 解析失败 → `null`
     */
    fun dueBadge(iso: String?, zone: ZoneId = ZoneId.systemDefault()): String? {
        if (iso.isNullOrBlank()) return null
        val dt = Dates.toLocalDateTime(iso, zone) ?: return null
        val day = String.format(Locale.US, "%02d/%02d", dt.monthValue, dt.dayOfMonth)
        return if (dt.toLocalTime() == LocalTime.MIDNIGHT) {
            day
        } else {
            // ⚠️ 固定 Locale.US —— 某些区域会用逗号做小数点 / 别的分隔符
            day + " " + String.format(Locale.US, "%02d:%02d", dt.hour, dt.minute)
        }
    }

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
