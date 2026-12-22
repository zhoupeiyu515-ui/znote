package app.znote.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 计划页签状态点切换判定（[PlanStatus]）—— 2026-12-22 · 审计 A2。
 *
 * 钉住两件曾经写错的事：
 * ① 「恢复」必须回到 `open`（进行中），不能掉回 `inbox`（待整理，选项顺序的第一个非终态）；
 * ② 「完成 / 恢复」的目标字面量只取**条目自己类型**的选项，不拿所有类型的并集顺序碰运气。
 */
class PlanStatusTest {

    /** 出厂 `type:todo` 的 status 选项（与 `NoteStore.defaultTypeDef` 同源）。 */
    private val todoOptions = listOf(
        ValueOption("inbox", "收集箱", null, false, 0),
        ValueOption("open", "进行中", null, false, 1),
        ValueOption("done", "完成", null, true, 2),
    )

    @Test
    fun done_恢复为_open_而不是_inbox() {
        val d = PlanStatus.decide("done", todoOptions, unionTerminal = setOf("done"))
        assertTrue(d.wasTerminal)
        assertEquals("open", d.target)
    }

    @Test
    fun open_或_inbox_点一下变成_done() {
        val open = PlanStatus.decide("open", todoOptions, unionTerminal = setOf("done"))
        assertFalse(open.wasTerminal)
        assertEquals("done", open.target)

        val inbox = PlanStatus.decide("inbox", todoOptions, unionTerminal = setOf("done"))
        assertFalse(inbox.wasTerminal)
        assertEquals("done", inbox.target)
    }

    @Test
    fun 没有_open_选项时_恢复取第一个非终态() {
        val options = listOf(
            ValueOption("backlog", "积压", null, false, 0),
            ValueOption("done", "完成", null, true, 1),
        )
        val d = PlanStatus.decide("done", options, unionTerminal = setOf("done"))
        assertTrue(d.wasTerminal)
        assertEquals("backlog", d.target)
    }

    @Test
    fun 完成目标只取本类型的终态_不看全类型并集() {
        // 自定义类型：没有 done，只有 archived 是终态；并集里还有别的类型的完成字面量
        val options = listOf(
            ValueOption("todo", "待办", null, false, 0),
            ValueOption("archived", "归档", null, true, 1),
        )
        val d = PlanStatus.decide("todo", options, unionTerminal = setOf("done", "archived"))
        assertFalse(d.wasTerminal)
        assertEquals("archived", d.target)
    }

    @Test
    fun 当前字面量不在本类型选项里时_方向退回全类型并集() {
        // 脏数据：条目上写着 done，但该类型的 status 选项里没有 done
        val options = listOf(
            ValueOption("v1", "低", null, false, 0),
            ValueOption("v2", "高", null, false, 1),
        )
        val d = PlanStatus.decide("done", options, unionTerminal = setOf("done"))
        assertTrue(d.wasTerminal)
        // 该类型没有 open → 取第一个非终态
        assertEquals("v1", d.target)

        // 没有并集兜底时，方向按本类型（done 不在选项里 → 非终态）→ 本类型也没有终态 → null
        val noTerminal = PlanStatus.decide("done", options, unionTerminal = emptySet())
        assertFalse(noTerminal.wasTerminal)
        assertEquals(null, noTerminal.target)
    }

    @Test
    fun 没有合法目标时返回_null() {
        val allTerminal = listOf(ValueOption("done", "完成", null, true, 0))
        assertEquals(null, PlanStatus.decide("done", allTerminal, setOf("done")).target)

        val noOptions = PlanStatus.decide(null, emptyList(), emptySet())
        assertFalse(noOptions.wasTerminal)
        assertEquals(null, noOptions.target)
    }

    @Test
    fun 出厂选项顺序被固定住_第一个非终态是_inbox_所以不能直接取它() {
        // 这个断言是给未来改选项顺序的人看的：恢复必须显式优先 open，不能靠顺序
        assertEquals("inbox", todoOptions.first { !it.terminal }.value)
        assertEquals("open", PlanStatus.decide("done", todoOptions, setOf("done")).target)
    }
}
