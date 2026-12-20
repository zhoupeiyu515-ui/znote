package app.znote.model

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneId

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

    // ------------------------------------------------- cardSecondLine（V2.74 走查 P1-3）

    @Test
    fun `正文与标题逐字相同时不显示第二行`() {
        // 捕获进来的单行条目：`title` 是「正文首行的回落」→ 与 body 完全相同
        // → 卡片第一行粗体 + 第二行灰体是同一句话，纵向空间白吃一半
        assertEquals(
            null,
            PlanText.cardSecondLine("jiaodai jidu wenan friday", "jiaodai jidu wenan friday"),
        )
    }

    @Test
    fun `仅首尾空白不同也算重复`() {
        assertEquals(null, PlanText.cardSecondLine("买洗衣液", "  买洗衣液 "))
    }

    @Test
    fun `正文多行时保留第二行`() {
        // 标题 = 首行 → 与正文不同 → 第二行有信息量（第二行以后的内容）
        assertEquals(
            "第一行\n第二行",
            PlanText.cardSecondLine("第一行", "第一行\n第二行"),
        )
    }

    @Test
    fun `正文为空时不占第二行`() {
        assertEquals(null, PlanText.cardSecondLine("只有一个标题", ""))
        assertEquals(null, PlanText.cardSecondLine("只有一个标题", "   "))
    }

    // ------------------------------------------------------- dueBadge（V2.74 走查 P1-4）

    @Test
    fun `截止日按本地时区显示为月日短标记`() {
        // 东八区的 2026-12-25 00:00 == 2026-12-24T16:00:00Z（库里的存储形态）
        assertEquals(
            "12/25",
            PlanText.dueBadge("2026-12-24T16:00:00Z", ZoneId.of("Asia/Shanghai")),
        )
    }

    @Test
    fun `没有截止日时不画徽标`() {
        assertEquals(null, PlanText.dueBadge(null))
        assertEquals(null, PlanText.dueBadge(""))
        // 脏数据不能把整屏列表搞崩 —— 解析失败按「没设」处理
        assertEquals(null, PlanText.dueBadge("不是日期"))
    }

    // ------------------------------------------- dueBadge 带时刻（V2.76 截止支持到时分）

    @Test
    fun `截止带时刻时徽标显示月日与时分`() {
        // 东八区 2026-12-25 21:00 == 2026-12-25T13:00:00Z
        assertEquals(
            "12/25 21:00",
            PlanText.dueBadge("2026-12-25T13:00:00Z", ZoneId.of("Asia/Shanghai")),
        )
        // 同一时刻在 UTC 显示成 13:00 —— 时分也是**按本地时区**还原的，不是切 ISO 串
        assertEquals(
            "12/25 13:00",
            PlanText.dueBadge("2026-12-25T13:00:00Z", ZoneId.of("UTC")),
        )
    }

    @Test
    fun `东八区的凌晨时刻不会退成前一天`() {
        // 2026-12-26 00:30（东八区）== 2026-12-25T16:30:00Z
        // ⚠️ 非零时刻 → 显示时分；日期必须是本地的 12/26 而不是 UTC 的 12/25
        assertEquals(
            "12/26 00:30",
            PlanText.dueBadge("2026-12-25T16:30:00Z", ZoneId.of("Asia/Shanghai")),
        )
    }

    @Test
    fun `本地零点不显示时分`() {
        // 只选了日期（本地 00:00）→ 仍只显示 MM/DD —— 不能印出「00:00」这个存储细节
        assertEquals(
            "12/25",
            PlanText.dueBadge("2026-12-24T16:00:00Z", ZoneId.of("Asia/Shanghai")),
        )
    }
}
