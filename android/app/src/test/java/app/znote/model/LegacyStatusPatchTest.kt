package app.znote.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 遗留孤儿 `status` 属性的判定（V2.124 · 纯函数）。
 *
 * ## 判定必须保守
 *
 * - 类型**没声明** `status`（`note` / 自建无状态类型）→ 删（写属性级墓碑）；
 * - 类型**声明了** `status`（`todo` 等）→ **不动**（那是正经属性）；
 * - 类型定义**不存在**（已删 / 解不出来）→ **不动** —— 无从判断它当年有没有声明过，
 *   而且类型可恢复（`restoreType`），删了就找不回来了。
 */
class LegacyStatusPatchTest {

    /** 模拟类型注册表：`typeId → 是否声明 status`（`null` = 类型定义不存在）。 */
    private val registry: Map<String, Boolean> = mapOf(
        "todo" to true,
        "note" to false,
        "book" to false,
    )

    private fun prune(candidates: List<Pair<String, String>>): List<String> =
        LegacyStatusPatch.blocksToPrune(candidates) { registry[it] }

    @Test
    fun `没声明 status 的类型上的 status 要删`() {
        assertEquals(
            listOf("b-note-1"),
            prune(listOf("b-note-1" to "note")),
        )
    }

    @Test
    fun `声明了 status 的类型一条都不碰`() {
        assertTrue(prune(listOf("b-todo-1" to "todo", "b-todo-2" to "todo")).isEmpty())
    }

    @Test
    fun `类型定义不存在时不碰`() {
        // 已删类型（`restoreType` 之后属性还得在）→ 保守不删
        assertTrue(prune(listOf("b-ghost-1" to "deleted_type")).isEmpty())
    }

    @Test
    fun `混合清单只挑出该删的那几条`() {
        val out = prune(
            listOf(
                "b-todo-1" to "todo",
                "b-note-1" to "note",
                "b-ghost-1" to "gone",
                "b-book-1" to "book",
            ),
        )
        assertEquals(listOf("b-note-1", "b-book-1"), out)
    }

    @Test
    fun `空候选零写入`() {
        assertTrue(prune(emptyList()).isEmpty())
    }
}
