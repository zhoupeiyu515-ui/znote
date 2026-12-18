package app.znote.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 出厂默认类型的**定点补丁**的单元测试 —— **T-P0-25**。
 *
 * ## 测的是「补丁规则」，不是「数据库行为」
 *
 * 迁移补丁（`NoteStore.migrateDefaultType`）要读写 SQLite → JVM 上跑不了。
 * 但**补丁规则本身**（该补哪些键、幂等、不覆盖用户改动）可以用
 * 「扁平条目列表」直接断言 —— 因为类型定义就是**扁平属性列表**
 * （`SPEC-core-model.md` §1.2.1），补丁就是「往这个列表里补/改几个键」。
 *
 * ## 三条硬要求（对应 plan 的验收）
 *
 * ① **幂等** —— 重复执行不产生副作用；
 * ② **不覆盖用户改动** —— 只改明确列出的键；
 * ③ **不破坏解码** —— 补丁后 `TypeDefCodec.decode` 仍必须成功。
 */
class DefaultTypeMigrationTest {

    /** 老库的 `type:todo` 定义 —— 只有 `body`（Title hint），**没有 `title`**。 */
    private fun legacyEntries(): List<Pair<String, Value>> = listOf(
        "label" to Value.Text("待办"),
        "schema_version" to Value.Num(3.0),
        "sort/primary/prop" to Value.Text("body"),
        "sort/primary/dir" to Value.Text("Asc"),
        "prop/body/label" to Value.Text("内容"),
        "prop/body/value_type" to Value.Text("Text"),
        "prop/body/required" to Value.Bool(true),
        "prop/body/writer" to Value.Text("User"),
        "prop/body/ui_hint" to Value.Text("Title"),
        "prop/body/max_len" to Value.Num(8192.0),
        "prop/status/label" to Value.Text("状态"),
        "prop/status/value_type" to Value.Text("Enum"),
        "prop/status/required" to Value.Bool(false),
        "prop/status/writer" to Value.Text("User"),
        "prop/status/ui_hint" to Value.Text("Badge"),
        "prop/status/values/inbox/value" to Value.Text("inbox"),
        "prop/status/values/inbox/label" to Value.Text("收集箱"),
        "prop/status/values/inbox/terminal" to Value.Bool(false),
        "prop/status/values/inbox/order" to Value.Num(0.0),
        "prop/status/values/open/value" to Value.Text("open"),
        "prop/status/values/open/label" to Value.Text("进行中"),
        "prop/status/values/open/terminal" to Value.Bool(false),
        "prop/status/values/open/order" to Value.Num(1.0),
        "prop/status/values/done/value" to Value.Text("done"),
        "prop/status/values/done/label" to Value.Text("完成"),
        "prop/status/values/done/terminal" to Value.Bool(true),
        "prop/status/values/done/order" to Value.Num(2.0),
        "prop/tags/label" to Value.Text("标签"),
        "prop/tags/value_type" to Value.Text("Tags"),
        "prop/tags/required" to Value.Bool(false),
        "prop/tags/writer" to Value.Text("User"),
        "prop/tags/ui_hint" to Value.Text("Chip"),
        "prop/due/label" to Value.Text("截止"),
        "prop/due/value_type" to Value.Text("Date"),
        "prop/due/required" to Value.Bool(false),
        "prop/due/writer" to Value.Text("User"),
        "prop/due/ui_hint" to Value.Text("Row"),
        "default/status" to Value.Enum("inbox"),
    )

    /**
     * 补丁规则 —— **直接调用生产代码** `DefaultTypePatches.apply`。
     *
     * ⚠️ 这里**不复制规则**：迁移补丁的规则本体就是纯函数，测试必须打在同一份实现上
     *    （复制一份到测试里 = 测的是副本，生产代码改错了也不会红）。
     *    `NoteStore.migrateDefaultType` 只做「算差异 → 一个事务写进去」，不含规则。
     */
    private fun applyPatch(entries: List<Pair<String, Value>>): List<Pair<String, Value>> =
        DefaultTypePatches.apply(entries)

    @Test
    fun `补丁后能解出 title 属性且 hint 是 Title`() {
        val patched = applyPatch(legacyEntries())
        val def = TypeDefCodec.decode("todo", patched)

        val title = def.prop("title")
        assertNotNull("补丁后应有 title 属性", title)
        assertEquals(UiHint.TITLE, title!!.uiHint)
        assertEquals(ValueType.TEXT, title.valueType)
        assertEquals("标题", title.label)
    }

    @Test
    fun `补丁把 body 的 hint 从 Title 改成 Body`() {
        val patched = applyPatch(legacyEntries())
        val def = TypeDefCodec.decode("todo", patched)

        assertEquals(UiHint.BODY, def.prop("body")!!.uiHint)
    }

    @Test
    fun `补丁是幂等的`() {
        val once = applyPatch(legacyEntries())
        val twice = applyPatch(once)

        assertEquals("重复执行不得产生副作用", once.size, twice.size)
        assertEquals(once, twice)
    }

    @Test
    fun `补丁不覆盖用户改过的 body 标签`() {
        // ⚠️ 用户把 body 的 label 改成了「我的正文」→ 补丁不许碰它。
        val userEdited = legacyEntries().map {
            if (it.first == "prop/body/label") "prop/body/label" to Value.Text("我的正文") else it
        }

        val patched = applyPatch(userEdited)
        val def = TypeDefCodec.decode("todo", patched)

        assertEquals("我的正文", def.prop("body")!!.label)
    }

    @Test
    fun `补丁不覆盖用户改过的 title hint`() {
        // ⚠️ 用户把 title 的 ui_hint 改成了 Row → 补丁不许改回来。
        val userEdited = legacyEntries() +
            ("prop/title/label" to Value.Text("我的标题")) +
            ("prop/title/value_type" to Value.Text("Text")) +
            ("prop/title/ui_hint" to Value.Text("Row")) +
            ("prop/title/required" to Value.Bool(false)) +
            ("prop/title/max_len" to Value.Num(200.0))

        val patched = applyPatch(userEdited)
        val def = TypeDefCodec.decode("todo", patched)

        assertEquals(UiHint.ROW, def.prop("title")!!.uiHint)
        assertEquals(200, def.prop("title")!!.maxLen)
    }

    @Test
    fun `补丁后类型仍可解码且属性齐全`() {
        val patched = applyPatch(legacyEntries())
        val def = TypeDefCodec.decode("todo", patched)

        assertEquals("todo", def.typeId)
        // ⚠️ **属性按 key 字典序** —— `TypeDefCodec.decode` 用 `toSortedMap()`
        //    （与 Rust 侧 `BTreeMap` 对齐，见 `model/TypeDefs.kt:302-304`）。
        // ⚠️ T-P0-08 起多出 `est` / `plan` / `prio`（今日屏三属性）；
        // ⚠️ T-P0-07 起多出 `source`（可持有 `Ref` 的属性 —— 反向链接的数据基础）。
        //    这条断言是「补丁后属性齐全」的守门人，属性集变大时必须同步。
        assertEquals(
            listOf("body", "due", "est", "plan", "prio", "source", "status", "tags", "title"),
            def.props.map { it.key },
        )
        // 枚举取值仍在（补丁不许动 `values`）。
        assertEquals(3, def.prop("status")!!.values.size)
        assertEquals("收集箱", def.prop("status")!!.values.first().label)
    }

    // -------------------------------------------------- T-P0-08：今日屏三属性

    @Test
    fun `补丁补出今日屏的三个属性且 ui_hint 符合契约`() {
        val def = TypeDefCodec.decode("todo", applyPatch(legacyEntries()))

        val plan = def.prop("plan")
        assertNotNull("补丁后应有 plan 属性", plan)
        assertEquals(ValueType.BOOL, plan!!.valueType)
        // ⚠️ plan 不进详情页属性区（它只决定是否进「今日」页签）
        assertEquals(UiHint.HIDDEN, plan.uiHint)
        assertEquals("计划", plan.label)

        val est = def.prop("est")
        assertNotNull("补丁后应有 est 属性", est)
        assertEquals(ValueType.NUM, est!!.valueType)
        assertEquals(UiHint.COUNTER, est.uiHint)
        assertEquals("预估", est.label)

        val prio = def.prop("prio")
        assertNotNull("补丁后应有 prio 属性", prio)
        assertEquals(ValueType.ENUM, prio!!.valueType)
        assertEquals(UiHint.ROW, prio.uiHint)
        assertEquals("优先级", prio.label)
        // 三档：label 中文、字面量必须是 ASCII 标识符（`TypeDefCodec.validate` 的约束）
        assertEquals(listOf("高", "中", "低"), prio.values.map { it.label })
        assertEquals(listOf("high", "mid", "low"), prio.values.map { it.value })
        assertTrue("优先级三档都不是终态", prio.values.none { it.terminal })
    }

    @Test
    fun `补丁的今日屏键值与出厂定义逐键一致`() {
        // ⚠️ 补丁补出来的键值必须与 `defaultTypeDef`（新建库）编码出的完全相同 ——
        //    否则新库能用的属性在老库上是另一副样子（典型症状：老库详情页看不到「预估」）。
        val patched = applyPatch(legacyEntries()).toMap()
        for ((key, value) in PlanProps.all.flatMap { TypeDefCodec.encodeProp(it) }) {
            assertEquals("补丁缺少或写错键 $key", value, patched[key])
        }
    }

    @Test
    fun `连续跑两次迁移库内容不变`() {
        val once = applyPatch(legacyEntries())
        val twice = applyPatch(once)

        assertEquals("第二次迁移不得产生任何变化", once, twice)
        // ⚠️ 不只比总条数：**原有键的值**一个都不许被改
        //    （唯一的设计内例外是 ② 把 body 的 hint 从 Title 纠正为 Body）。
        val after = twice.toMap()
        for ((key, value) in legacyEntries()) {
            if (key == "prop/body/ui_hint") continue
            assertEquals("迁移改动了原有键 $key", value, after[key])
        }
    }

    @Test
    fun `补丁不覆盖用户改过的 plan 标签与 hint`() {
        // ⚠️ 用户已经自己建过 plan 属性（改了 label 与 hint）→ 补丁只补**缺失**的键。
        val userEdited = legacyEntries() +
            ("prop/plan/label" to Value.Text("我的计划")) +
            ("prop/plan/value_type" to Value.Text("Bool")) +
            ("prop/plan/ui_hint" to Value.Text("Row"))

        val def = TypeDefCodec.decode("todo", applyPatch(userEdited))

        assertEquals("我的计划", def.prop("plan")!!.label)
        assertEquals(UiHint.ROW, def.prop("plan")!!.uiHint)
    }

    @Test
    fun `新建库的默认定义自带 title 且 body 是 Body hint`() {
        // ⚠️ 这断言的是**出厂定义**（`NoteStore.defaultTypeDef`）的形状 ——
        //    与补丁后的老库形状必须一致，否则新老库表现不同。
        val def = TypeDefCodec.decode(
            "todo",
            listOf(
                "label" to Value.Text("待办"),
                "schema_version" to Value.Num(3.0),
                "sort/primary/prop" to Value.Text("title"),
                "sort/primary/dir" to Value.Text("Asc"),
                "prop/title/label" to Value.Text("标题"),
                "prop/title/value_type" to Value.Text("Text"),
                "prop/title/required" to Value.Bool(false),
                "prop/title/writer" to Value.Text("User"),
                "prop/title/ui_hint" to Value.Text("Title"),
                "prop/title/max_len" to Value.Num(8192.0),
                "prop/body/label" to Value.Text("正文"),
                "prop/body/value_type" to Value.Text("Text"),
                "prop/body/required" to Value.Bool(false),
                "prop/body/writer" to Value.Text("User"),
                "prop/body/ui_hint" to Value.Text("Body"),
                "prop/body/max_len" to Value.Num(8192.0),
            // ⚠️ T-P0-08：出厂定义同样带今日屏三属性（与迁移补丁同一份 `PlanProps`）
            // ⚠️ T-P0-07：出厂定义同样带 `source`（与迁移补丁同一份 `SourceProps`）
            ) + PlanProps.all.flatMap { TypeDefCodec.encodeProp(it) } +
                SourceProps.all.flatMap { TypeDefCodec.encodeProp(it) },
        )

        assertEquals(UiHint.TITLE, def.prop("title")!!.uiHint)
        assertEquals(UiHint.BODY, def.prop("body")!!.uiHint)
        assertEquals(false, def.prop("title")!!.required)
        assertEquals(UiHint.HIDDEN, def.prop("plan")!!.uiHint)
        assertEquals(UiHint.COUNTER, def.prop("est")!!.uiHint)
        assertEquals(UiHint.ROW, def.prop("prio")!!.uiHint)
    }

    // ---------------------------------------------------- `source` 属性（T-P0-07）

    @Test
    fun `补丁给老库补出 source 属性且是 Ref 类型`() {
        // ⚠️ **反向链接的数据基础**：没有 `Ref` 属性 → **没有任何东西能指向别人**。
        val def = TypeDefCodec.decode("todo", applyPatch(legacyEntries()))

        val source = def.prop("source")
        assertNotNull("补丁后应有 source 属性", source)
        assertEquals(ValueType.REF, source!!.valueType)
        assertEquals("来源", source.label)
        assertEquals(UiHint.ROW, source.uiHint)
    }

    @Test
    fun `新库与老库的 source 属性逐键一致`() {
        // ⚠️ **验收 A2**：新库（出厂定义）与老库（迁移补丁）的 `source` 必须**逐键一致**。
        //    两边都从 [SourceProps] 这一份定义编码而来 → 必然一致。
        val newDb = SourceProps.all.flatMap { TypeDefCodec.encodeProp(it) }
        val oldDb = applyPatch(legacyEntries())
            .filter { it.first.startsWith("prop/source/") }

        assertEquals("新库与老库的 source 键值必须逐键一致", newDb, oldDb)
        assertTrue("source 键不能为空", newDb.isNotEmpty())
    }

    @Test
    fun `补丁后 source 属性可解码且类型自洽`() {
        // ⚠️ 补出来的 `source` 必须能被 `TypeDefCodec` 解出来（否则整个类型解码失败 → 消失）。
        val def = TypeDefCodec.decode("todo", applyPatch(legacyEntries()))

        assertEquals("todo", def.typeId)
        assertEquals(1, def.props.count { it.key == "source" })
    }

    @Test
    fun `补丁不覆盖用户改过的 source 标签`() {
        // ⚠️ 用户把 `source` 的 label 改过了 → 补丁只补**缺失**的键，不许改回来。
        val userEdited = legacyEntries() +
            ("prop/source/label" to Value.Text("我的来源")) +
            ("prop/source/value_type" to Value.Text("Ref")) +
            ("prop/source/required" to Value.Bool(false)) +
            ("prop/source/writer" to Value.Text("User")) +
            ("prop/source/ui_hint" to Value.Text("Row"))

        val def = TypeDefCodec.decode("todo", applyPatch(userEdited))

        assertEquals("我的来源", def.prop("source")!!.label)
    }

    @Test
    fun `补丁是幂等的 - source 不重复补`() {
        val once = applyPatch(legacyEntries())
        val twice = applyPatch(once)

        assertEquals("重复执行不得产生副作用", once, twice)
        assertEquals(
            "source 的 value_type 键只应出现一次",
            1L,
            once.count { it.first == "prop/source/value_type" }.toLong(),
        )
    }

    @Test
    fun `title 的 ui_hint 是可检索的`() {
        // ⚠️ 标题必须能搜到 —— `ui_hint ∈ {Title, Body}` 才是索引范围
        //    （`SPEC-core-model.md` §11.1.2）。
        assertTrue(UiHint.TITLE.isSearchable)
        assertTrue(UiHint.BODY.isSearchable)
        assertTrue(!UiHint.ROW.isSearchable)
    }
}
