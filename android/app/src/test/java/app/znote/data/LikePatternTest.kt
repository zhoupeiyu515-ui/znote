package app.znote.data

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * `LIKE` 模式转义的单元测试。
 *
 * ⚠️ 不转义的话，用户搜 `%` 会变成**全表匹配**、搜 `_` 会匹配任意单字符 ——
 * 这是检索结果里最容易被当成"功能坏了"的噪声源。
 */
class LikePatternTest {

    @Test
    fun `百分号被转义`() {
        assertEquals("\\%", LikePattern.escape("%"))
        assertEquals("%\\%%", LikePattern.contains("%"))
    }

    @Test
    fun `下划线被转义`() {
        assertEquals("\\_", LikePattern.escape("_"))
        assertEquals("%a\\_b%", LikePattern.contains("a_b"))
    }

    @Test
    fun `反斜杠自身先被转义`() {
        // ⚠️ 顺序很重要：先转义 `\` 再转义 `%`/`_`，
        //    否则后面加的 `\%` 会被二次转义成 `\\%` → 失去转义作用。
        //
        // 逐步推演 `a\%b`（1 个反斜杠）：
        //   1. `\` → `\\`  ⇒  a\\%b   （2 个反斜杠）
        //   2. `%` → `\%`  ⇒  a\\\%b  （3 个反斜杠）
        // 期望值里的 3 个反斜杠在 Kotlin 字面量中要写成 6 个 `\`。
        assertEquals("\\\\", LikePattern.escape("\\"))
        assertEquals("a\\\\\\%b", LikePattern.escape("a\\%b"))
        assertEquals("%a\\\\\\%b%", LikePattern.contains("a\\%b"))
    }

    @Test
    fun `普通内容不被改动`() {
        assertEquals("会议", LikePattern.escape("会议"))
        assertEquals("%会议%", LikePattern.contains("会议"))
    }

    @Test
    fun `空串得到空匹配模式`() {
        assertEquals("%%", LikePattern.contains(""))
    }
}
