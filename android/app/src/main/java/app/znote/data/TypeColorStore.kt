package app.znote.data

import android.content.Context

/**
 * 类型色（**数据色**）的**本机色码表** —— 设计稿 14「颜色」6 个色点。
 *
 * ⚠️ **为什么不写 `type_def`**：`type_def` 的键路径里没有「类型色」字段
 *    （与 `TypeOrderStore` 同一理由 —— 不扩展 core 的数据模型）。
 *    本机偏好，不进同步。没有记录的类型 → 调用方回落到按序号分配的 [TypeDataColors]。
 *
 * 存储：`typeId → "#RRGGBB"` 的字符串表（一个 prefs 文件，键 = typeId）。
 */
class TypeColorStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** 读本机记录的类型色（`#RRGGBB`）；未设置过 → null（走默认色板）。 */
    fun colorOf(typeId: String): String? = prefs.getString(typeId, null)

    /** 写入 / 清除类型色（null = 回到默认色板）。 */
    fun setColor(typeId: String, hex: String?) {
        if (hex == null) prefs.edit().remove(typeId).apply()
        else prefs.edit().putString(typeId, hex).apply()
    }

    companion object {
        const val PREFS_NAME = "znote_type_colors"
    }
}
