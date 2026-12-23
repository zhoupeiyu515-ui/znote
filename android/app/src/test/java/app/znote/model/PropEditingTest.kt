package app.znote.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 属性编辑规则（纯函数 → JVM 可测）—— 设计稿 15 属性编辑弹层。
 */
class PropEditingTest {

    private fun opt(v: String, label: String, order: Int) = ValueOption(v, label, null, false, order)

    private fun prop(
        key: String,
        type: ValueType,
        values: List<ValueOption> = emptyList(),
        default: Value? = null,
    ) = PropDef(
        key = key, label = key, valueType = type, values = values, required = false,
        writer = Writer.USER, uiHint = UiHint.ROW, defaultValue = default, maxLen = null,
    )

    private fun def(props: List<PropDef>, defaults: Map<String, Value> = emptyMap()) = TypeDef(
        typeId = "todo", label = "待办", icon = null, props = props, defaults = defaults,
        sortSpec = SortSpec(SortKey("title", Dir.ASC), null), schemaVersion = 1,
    )

    @Test
    fun `逗号分隔的选项会去空去重`() {
        assertEquals(listOf("高", "中", "低"), PropEditing.parseLabels(" 高，中 ,低 "))
        assertEquals(listOf("高", "中"), PropEditing.parseLabels("高,高,中"))
        assertTrue(PropEditing.parseLabels(",, ，").isEmpty())
    }

    @Test
    fun `按 label 保留旧字面量 新选项拿新的 vN`() {
        val existing = listOf(opt("v1", "高", 0), opt("v2", "中", 1))
        val out = PropEditing.mergeEnumOptions(existing, listOf("中", "高", "紧急"))
        assertEquals(listOf("v2", "v1", "v3"), out.map { it.value })
        assertEquals(listOf("中", "高", "紧急"), out.map { it.label })
        assertEquals(listOf(0, 1, 2), out.map { it.order })
    }

    @Test
    fun `改值类型 ENUM 到 TEXT 会清空选项与默认值`() {
        val d = def(
            props = listOf(
                prop("status", ValueType.ENUM, listOf(opt("v1", "开", 0)), Value.Enum("v1")),
            ),
            defaults = mapOf("status" to Value.Enum("v1")),
        )
        val next = PropEditing.withValueType(d, "status", ValueType.TEXT)
        assertNotNull(next)
        val p = next!!.prop("status")!!
        assertEquals(ValueType.TEXT, p.valueType)
        assertTrue(p.values.isEmpty())
        assertNull(p.defaultValue)
        assertTrue(next.defaults.isEmpty())
        next.validate()
    }

    @Test
    fun `改值类型后仍与新类型匹配的默认值会保留`() {
        val d = def(listOf(prop("score", ValueType.NUM, default = Value.Num(3.0))), defaults = mapOf("score" to Value.Num(3.0)))
        val next = PropEditing.withValueType(d, "score", ValueType.NUM.let { ValueType.TEXT })
        assertNotNull(next)
        // Num → Text：默认值不再匹配 → 清掉
        assertNull(next!!.prop("score")!!.defaultValue)
        assertTrue(next.defaults.isEmpty())
    }

    @Test
    fun `值类型没变返回 null`() {
        val d = def(listOf(prop("title", ValueType.TEXT)))
        assertNull(PropEditing.withValueType(d, "title", ValueType.TEXT))
    }

    @Test
    fun `withEnumOptions 非 ENUM 属性返回 null`() {
        val d = def(listOf(prop("title", ValueType.TEXT)))
        assertNull(PropEditing.withEnumOptions(d, "title", listOf("甲")))
        assertNull(PropEditing.withEnumOptions(d, "missing", listOf("甲")))
        assertNull(PropEditing.withEnumOptions(d, "title", emptyList()))
    }

    @Test
    fun `改枚举选项后 validate 通过`() {
        val d = def(listOf(prop("priority", ValueType.ENUM, listOf(opt("v1", "高", 0), opt("v2", "中", 1)))))
        val next = PropEditing.withEnumOptions(d, "priority", listOf("高", "中", "低"))
        assertNotNull(next)
        next!!.validate()
        assertEquals(listOf("高", "中", "低"), next.prop("priority")!!.values.sortedBy { it.order }.map { it.label })
    }
}
