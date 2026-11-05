package app.znote.data

/**
 * SQLite `LIKE` 模式的转义 —— 纯函数，可单测。
 *
 * ⚠️ `LIKE` 的两个通配符必须转义，否则：
 * - 用户搜 `%` → 变成**全表匹配**（返回所有条目）
 * - 用户搜 `_` → 匹配任意单字符（噪声命中）
 *
 * 配合 `LIKE ? ESCAPE '\'` 使用（转义符本身也要先转义，否则会破坏后续转义的结果）。
 */
object LikePattern {

    /** 转义模式里的通配符与转义符本身。 */
    fun escape(raw: String): String = raw
        .replace("\\", "\\\\")
        .replace("%", "\\%")
        .replace("_", "\\_")

    /** 包成「包含匹配」模式：`%转义后的内容%`。 */
    fun contains(raw: String): String = "%" + escape(raw) + "%"
}
