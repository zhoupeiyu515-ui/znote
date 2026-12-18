package app.znote.data

import android.content.Context

/**
 * 类型页的**本机顺序表** —— **T-P0-05**。
 *
 * ## 为什么**只存本地**（决策②）
 *
 * 原型注释（`prototype/legacy/index.html:3203-3204`）明确：`typeOrder` 是 **UI 状态**，
 * 「只改本机排列，**不写进数据、不跨端同步**」。理由与今日屏的 `planOrder` 同源：
 * - 顺序表达的是「**我这台设备上**的类型列表怎么排」——**不是类型定义本身的属性**；
 *   把它写进 `type_def` 等于给「显示顺序」发一张跨端身份卡（D31 的边界：只有类型定义里
 *   声明过的**业务字段**才配进 EAV）；
 * - 同步要处理 LWW / 冲突合并，而顺序是**无冲突的纯偏好** → 付出同步代价换不到正确性。
 *
 * ⚠️ **排序不写进 `type_def`** —— `type_def` 里**没有**「顺序」这个字段
 *   （`SPEC-core-model.md` §1.2.1 的键路径里没有它）→ 硬塞一个就是**扩展 core 的数据模型**，
 *   而 `CLAUDE.md` §3.2 说 Android 侧不得复制 / 扩展 core 的规则。
 *
 * ## 存储形态
 *
 * 一个 **逗号分隔的 type_id 字符串**（键 [KEY_TYPE_ORDER]）。不用 JSON：
 * 值只是 id 列表，逗号分隔已无歧义（`type_id` 是 ASCII 标识符，不含逗号），
 * 且省掉一次 JSON 解析。
 *
 * ⚠️ **读到脏数据不抛**：无法识别的片段由 [app.znote.model.TypeDraft.order] 挡掉
 *   （不在当前类型清单里的 id 直接丢弃）。
 */
class TypeOrderStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** 本地顺序的 type_id 列表；未设置过时为空表（= 按注册表原顺序展示）。 */
    fun load(): List<String> {
        val raw = prefs.getString(KEY_TYPE_ORDER, null) ?: return emptyList()
        return raw.split(SEPARATOR).filter { it.isNotBlank() }
    }

    /** 覆盖写入本地顺序（上移 / 下移之后调用）。 */
    fun save(ids: List<String>) {
        prefs.edit()
            .putString(KEY_TYPE_ORDER, ids.filter { it.isNotBlank() }.joinToString(SEPARATOR))
            .apply()
    }

    companion object {
        const val PREFS_NAME = "znote_types"

        /** SharedPreferences 键 —— 原型 `STATE.typeOrder` 的落盘键。 */
        const val KEY_TYPE_ORDER = "type_order"

        /** id 之间的分隔符（`type_id` 是 ASCII 标识符 → 不含逗号）。 */
        private const val SEPARATOR = ","
    }
}
