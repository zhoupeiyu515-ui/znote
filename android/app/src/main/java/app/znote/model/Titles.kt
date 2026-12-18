package app.znote.model

/**
 * 标题回落规则 —— **T-P0-25**。
 *
 * ## 为什么需要回落
 *
 * `title` 是**独立属性**（`ui_hint = Title`），但**老数据没有它** ——
 * 阶段 A 只有 `body` 一个文本属性，且它自己是 `Title` hint。
 * 若不做回落 → 升级后所有老条目的标题区**全空**（用户看到的是一片空白）。
 *
 * ## 回落规则
 *
 * **`title` 为空 → 用正文首行顶上。**
 *
 * ⚠️ **为什么是首行而不是首句**：原型 S05 的标题是**一行**（`.titleinput` 单行），
 *    捕获到的一段文字若第一行就是完整的一句话 → 拿它当标题最自然；
 *    多行文本的第一行通常就是用户写的小标题。
 *
 * ⚠️ **回落只发生在读取侧** —— 不回写库里：
 * - 回写会产生写放大（升级一次要改全库）；
 * - 会覆盖「用户故意清空标题」的意图（空标题是合法状态，不是缺失）。
 *
 * 纯函数，无 Android 依赖 → 可 JVM 单测。
 */
object Titles {

    /**
     * 取文本的**首个非空行** —— 标题回落的来源。
     */
    fun firstLine(text: String): String =
        text.lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty()

    /**
     * 标题回落 —— `title` 非空则用它，否则取正文首行。
     *
     * @param title `title` 属性的值（不存在或空白都算「没有标题」）。
     * @param body 正文属性的值。
     */
    fun fallback(title: String?, body: String): String =
        title?.takeIf { it.isNotBlank() } ?: firstLine(body)
}
