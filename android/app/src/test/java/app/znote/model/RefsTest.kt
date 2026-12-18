package app.znote.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **`Ref`（引用）判定规则**的单元测试 —— **T-P0-07**（反向链接）。
 *
 * ## 测的是「规则」，不是「数据库行为」
 *
 * 反向查询要读 SQLite → JVM 上跑不了。但**判定规则本身**
 * （哪些属性算引用 · 值怎么判类型 · 值包不包含目标 · 来源标题怎么显示）
 * 可以用纯数据直接断言 —— 因为规则本体就在 [Refs]（纯函数）。
 *
 * ## 四条硬要求（对应验收）
 *
 * ① **Ref 属性识别** —— 只认 `value_type == Ref` 的属性（不硬编码属性名）；
 * ② **值包含** —— `Ref` 值的数组含目标 id 即为引用；
 * ③ **类型不匹配不误判** —— 值里恰有相同字符串但**不是 `Ref` 值** → 不算引用；
 * ④ **空 Ref / 多 Ref** —— 空引用不算引用；多目标里含目标即算。
 * ⑤ **来源标题解析** —— 实时解析 + 已删除目标的文案。
 */
class RefsTest {

    private fun prop(
        key: String,
        type: ValueType,
        label: String = key,
        hint: UiHint = UiHint.ROW,
    ) = PropDef(
        key = key,
        label = label,
        valueType = type,
        values = emptyList(),
        required = false,
        writer = Writer.USER,
        uiHint = hint,
        defaultValue = null,
        maxLen = null,
    )

    private fun typeDef(typeId: String, vararg props: PropDef) = TypeDef(
        typeId = typeId,
        label = typeId,
        icon = null,
        props = props.toList(),
        defaults = emptyMap(),
        sortSpec = SortSpec(primary = SortKey("body", Dir.ASC), fallback = null),
        schemaVersion = 1,
    )

    // ---------------------------------------------------- Ref 属性的识别

    @Test
    fun `只认 value_type 为 Ref 的属性`() {
        val def = typeDef(
            "todo",
            prop("title", ValueType.TEXT),
            prop("source", ValueType.REF),
            prop("tags", ValueType.TAGS),
            prop("due", ValueType.DATE),
        )

        assertEquals(setOf("source"), Refs.refPropKeys(listOf(def)))
    }

    @Test
    fun `不硬编码属性名 - 自定义类型的任意 Ref 属性都算数`() {
        // ⚠️ **决策①**：D31「类型即数据」—— 自定义类型可以用**任意属性名**持有 `Ref`。
        //    若查询逻辑把 `"source"` 写死 → 这些属性会被漏掉。
        val def = typeDef(
            "meeting",
            prop("title", ValueType.TEXT),
            prop("actions", ValueType.REF),
            prop("related", ValueType.REF),
        )

        assertEquals(setOf("actions", "related"), Refs.refPropKeys(listOf(def)))
    }

    @Test
    fun `多个类型的 Ref 属性取并集`() {
        val todo = typeDef("todo", prop("source", ValueType.REF))
        val meeting = typeDef("meeting", prop("actions", ValueType.REF))
        val note = typeDef("note", prop("body", ValueType.TEXT))

        assertEquals(
            setOf("source", "actions"),
            Refs.refPropKeys(listOf(todo, meeting, note)),
        )
    }

    @Test
    fun `没有 Ref 属性时集合为空`() {
        val def = typeDef("note", prop("title", ValueType.TEXT), prop("body", ValueType.TEXT))

        assertTrue(Refs.refPropKeys(listOf(def)).isEmpty())
        assertTrue(Refs.refPropKeys(emptyList()).isEmpty())
    }

    // ---------------------------------------------------- 值的判定

    @Test
    fun `Ref 值取引用到的块 id`() {
        val value = Value.Ref(listOf("a", "b"))

        assertTrue(Refs.isRefValue(value))
        assertEquals(listOf("a", "b"), Refs.refTargets(value))
    }

    @Test
    fun `非 Ref 值不算引用`() {
        assertFalse(Refs.isRefValue(Value.Text("a")))
        assertFalse(Refs.isRefValue(Value.Tags(listOf("a"))))
        assertFalse(Refs.isRefValue(null))
        assertTrue(Refs.refTargets(Value.Text("a")).isEmpty())
    }

    @Test
    fun `值包含目标 id 才算引用`() {
        val value = Value.Ref(listOf("a", "b"))

        assertTrue(Refs.references(value, "a"))
        assertTrue(Refs.references(value, "b"))
        assertFalse(Refs.references(value, "c"))
    }

    @Test
    fun `空 Ref 不引用任何目标`() {
        val value = Value.Ref(emptyList())

        assertTrue(Refs.isRefValue(value))
        assertFalse(Refs.references(value, "a"))
        assertTrue(Refs.refTargets(value).isEmpty())
    }

    @Test
    fun `空目标 id 永不匹配`() {
        // ⚠️ 空 id 若被当成「匹配一切」→ 空串引用会把**所有**条目算成引用方。
        assertFalse(Refs.references(Value.Ref(listOf("")), ""))
        assertFalse(Refs.references(Value.Ref(listOf("a")), ""))
    }

    @Test
    fun `多 Ref 里含目标即算引用`() {
        val value = Value.Ref(listOf("x", "y", "z"))

        assertTrue(Refs.references(value, "y"))
        assertFalse(Refs.references(value, "w"))
    }

    // ---------------------------------------------------- 原始 JSON 入口（按 `t` 字段判类型）

    @Test
    fun `按 JSON 的 t 字段判 Ref 类型`() {
        // ⚠️ `ValueCodec.encode` 的形态：`{"t":"Ref","v":[...]}`。
        val json = ValueCodec.encode(Value.Ref(listOf("a")))
        assertTrue(Refs.jsonReferences(json, "a"))
        assertFalse(Refs.jsonReferences(json, "b"))
    }

    @Test
    fun `类型不匹配不误判 - Text 值里含相同字符串不算引用`() {
        // ⚠️ **决定性用例**：一个 `Text` 属性的值恰好等于某个块 id
        //    → **不得**被当成引用（否则关联区会列出根本不相关的条目）。
        val json = ValueCodec.encode(Value.Text("block-123"))

        assertFalse(Refs.jsonReferences(json, "block-123"))
        assertFalse(Refs.references(Value.Text("block-123"), "block-123"))
    }

    @Test
    fun `脏数据不当成引用也不崩`() {
        assertFalse(Refs.jsonReferences("不是 JSON", "a"))
        assertFalse(Refs.jsonReferences("""{"t":"Unknown","v":1}""", "a"))
    }

    // ---------------------------------------------------- 来源标题的展示

    @Test
    fun `来源标题实时解析 - 显示目标的当前标题`() {
        val target = Refs.RefTarget(blockId = "a", title = "我的条目", alive = true)

        assertEquals("我的条目", Refs.displayTitle(target))
        assertEquals("我的条目", Refs.displayTitles(listOf(target)))
    }

    @Test
    fun `没有引用时显示未设置`() {
        assertEquals("未设置", Refs.displayTitle(null))
        assertEquals("未设置", Refs.displayTitles(emptyList()))
    }

    @Test
    fun `来源已删除显示来源已删除`() {
        // ⚠️ `SPEC-editor.md` §3.6.2 操作④：源条目被删后，任务侧显示「来源已删除」。
        val target = Refs.RefTarget(blockId = "a", title = "", alive = false)

        assertEquals("来源已删除", Refs.displayTitle(target))
    }

    @Test
    fun `多个来源用间隔号分隔`() {
        val targets = listOf(
            Refs.RefTarget("a", "甲", alive = true),
            Refs.RefTarget("b", "乙", alive = true),
        )

        assertEquals("甲 · 乙", Refs.displayTitles(targets))
    }
}
