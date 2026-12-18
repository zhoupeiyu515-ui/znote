package app.znote.model

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 今日屏的**文案与本地顺序**规则 —— **T-P0-08**。
 *
 * ## 为什么这两条必须测
 *
 * ① `formatEst`：原型 `fmtEst` 的输出直接进卡片胶囊与统计行（「预计 1h30m」）；
 *    0 / 60 / 90 三种边界最容易写错（`0m` / `1h0m` / `90m` 都是错的样子）。
 * ② `order`：本地顺序表是**跨会话残留的数据** —— 里面的 id 可能已被删除、
 *    可能有新项没进表、可能是空表。这三种边界都会让卡片**重复或丢失**，
 *    而 UI 渲染在 JVM 上断言不了 → 规则抽成纯函数测。
 */
class PlanTextTest {

    private fun item(id: String) = PlanItem(
        id = id,
        title = id,
        body = id,
        status = null,
        due = null,
        estMin = null,
        prio = null,
        updatedAt = 0L,
    )

    // ------------------------------------------------------------ formatEst

    @Test
    fun `预估为 0 或缺失时显示破折号`() {
        // ⚠️ 0 分钟 = 没设 → 显示「—」；显示「0m」会让用户以为设过值
        assertEquals(PlanText.EMPTY_EST, PlanText.formatEst(0))
        assertEquals(PlanText.EMPTY_EST, PlanText.formatEst(null))
        // 负数（库里的数是用户可写的）按「没设」处理，不抛异常
        assertEquals(PlanText.EMPTY_EST, PlanText.formatEst(-5))
    }

    @Test
    fun `不足一小时只显示分钟`() {
        assertEquals("45m", PlanText.formatEst(45))
        assertEquals("1m", PlanText.formatEst(1))
    }

    @Test
    fun `整小时不带分钟位`() {
        assertEquals("1h", PlanText.formatEst(60))
        assertEquals("2h", PlanText.formatEst(120))
    }

    @Test
    fun `小时加分钟两段拼接`() {
        assertEquals("1h30m", PlanText.formatEst(90))
        assertEquals("2h5m", PlanText.formatEst(125))
    }

    // ------------------------------------------------------------ order

    @Test
    fun `顺序表为空时保持查询原顺序`() {
        val items = listOf(item("a"), item("b"), item("c"))
        assertEquals(items, PlanText.order(emptyList(), items))
    }

    @Test
    fun `顺序表决定顺序`() {
        val items = listOf(item("a"), item("b"), item("c"))
        assertEquals(
            listOf("c", "a", "b"),
            PlanText.order(listOf("c", "a", "b"), items).map { it.id },
        )
    }

    @Test
    fun `顺序表里的已删除 id 被跳过`() {
        // 条被删了 / 取消了计划 → 顺序表残留旧 id，不能因此少渲染别的
        val items = listOf(item("a"), item("b"))
        assertEquals(
            listOf("b", "a"),
            PlanText.order(listOf("gone", "b", "a"), items).map { it.id },
        )
    }

    @Test
    fun `不在顺序表里的新项按原顺序追加在后`() {
        val items = listOf(item("new1"), item("a"), item("new2"), item("b"))
        assertEquals(
            listOf("b", "a", "new1", "new2"),
            PlanText.order(listOf("b", "a"), items).map { it.id },
        )
    }

    @Test
    fun `顺序表里的重复 id 只出现一次`() {
        val items = listOf(item("a"), item("b"))
        assertEquals(
            listOf("a", "b"),
            PlanText.order(listOf("a", "a", "b", "a"), items).map { it.id },
        )
    }

    @Test
    fun `没有计划项时不返回空占位`() {
        assertEquals(emptyList<PlanItem>(), PlanText.order(listOf("a", "b"), emptyList()))
    }
}
