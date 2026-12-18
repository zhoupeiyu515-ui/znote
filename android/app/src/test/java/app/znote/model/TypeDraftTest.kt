package app.znote.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 类型管理的判定规则 —— **T-P0-05**（S09 类型管理写操作）。
 *
 * ## 测的是什么
 *
 * 测**规则**，不是「数据库行为」—— 与 [DefaultTypeMigrationTest] 同一套路：
 * 写操作（`NoteStore.createType` / `deleteType` / `restoreType`）要读写 SQLite →
 * JVM 上跑不了；而**规则本身**（id 合法性、新类型定义、删除影响计数、本机排序）
 * 可以直接断言 → 规则改错会让单测变红。
 *
 * ## 覆盖的验收项
 *
 * - **A2** type_id 走 ASCII 校验（中文只能作 label）
 * - **A3** 排序重排规则（纯函数）
 * - **A4** 删除时受影响条目**只数不写**的计数
 * - **决策③** 新建类型带最小出厂属性集（不是空壳）
 */
class TypeDraftTest {

    // ------------------------------------------------------------ type_id 校验（A2）

    @Test
    fun `合法的 type_id 通过校验`() {
        assertTrue(TypeDraft.checkTypeId("todo") is TypeDraft.IdCheck.Ok)
        assertTrue(TypeDraft.checkTypeId("reading_note") is TypeDraft.IdCheck.Ok)
        assertTrue(TypeDraft.checkTypeId("my-type-2") is TypeDraft.IdCheck.Ok)
        assertTrue(TypeDraft.checkTypeId("A_1-b") is TypeDraft.IdCheck.Ok)
    }

    @Test
    fun `首尾空格被忽略`() {
        // ⚠️ 用户从别处粘贴 type_id 常常带空格 → 校验前先 trim
        assertTrue(TypeDraft.checkTypeId("  todo  ") is TypeDraft.IdCheck.Ok)
    }

    @Test
    fun `中文 type_id 被拒绝`() {
        // ⚠️ **中文 type_id 会让整个类型解码失败**（`TypeDefCodec.validate` 要求 ASCII 标识符）
        //    → 类型从注册表消失 → 必须拦住，并给出明确理由。
        val check = TypeDraft.checkTypeId("读书笔记")
        assertTrue(check is TypeDraft.IdCheck.Invalid)
        assertTrue((check as TypeDraft.IdCheck.Invalid).reason.contains("中文只能作类型名"))
    }

    @Test
    fun `空 type_id 与非法 type_id 要分开`() {
        // ⚠️ 空 = 「还没填」（可以继续填）；非法 = 「填了但不能用」（要告诉用户哪里不对）
        assertTrue(TypeDraft.checkTypeId("") is TypeDraft.IdCheck.Blank)
        assertTrue(TypeDraft.checkTypeId("   ") is TypeDraft.IdCheck.Blank)
        assertTrue(TypeDraft.checkTypeId("has space") is TypeDraft.IdCheck.Invalid)
        assertTrue(TypeDraft.checkTypeId("bad!char") is TypeDraft.IdCheck.Invalid)
    }

    @Test
    fun `超长 type_id 被拒绝`() {
        // ⚠️ 长度上限 64 —— 与 `TypeDefCodec.isValidIdentifier` 同源（不复制规则）
        val long = "a".repeat(64)
        assertTrue(TypeDraft.checkTypeId(long) is TypeDraft.IdCheck.Ok)
        assertTrue(TypeDraft.checkTypeId("a".repeat(65)) is TypeDraft.IdCheck.Invalid)
    }

    @Test
    fun `type_id 校验与编解码器的规则同源`() {
        // ⚠️ **不复制规则** → 抽样核对：TypeDraft 判合法的，编解码器也判合法
        val samples = listOf("todo", "a_b-c", "A1", "x", "a".repeat(64))
        for (s in samples) {
            assertTrue(TypeDraft.isValidTypeId(s))
            assertTrue(TypeDefCodec.isValidIdentifier(s))
        }
        val bad = listOf("中文", "a b", "a.b", "a".repeat(65), "")
        for (s in bad) {
            assertFalse(TypeDraft.isValidTypeId(s))
            assertFalse(TypeDefCodec.isValidIdentifier(s))
        }
    }

    // ------------------------------------------------------------ 新建类型（决策③）

    @Test
    fun `新类型带最小出厂属性集`() {
        // ⚠️ 决策③：不是空壳 → `title` + `body`（与默认类型同源）
        val def = TypeDraft.newTypeDef("reading", "读书笔记")
        assertEquals("reading", def.typeId)
        assertEquals("读书笔记", def.label)
        assertEquals(2, def.props.size)
        assertNotNull(def.prop("title"))
        assertNotNull(def.prop("body"))
        assertEquals(UiHint.TITLE, def.prop("title")!!.uiHint)
        assertEquals(UiHint.BODY, def.prop("body")!!.uiHint)
        assertEquals(ValueType.TEXT, def.prop("body")!!.valueType)
    }

    @Test
    fun `新类型的排序键指向真实存在的属性`() {
        // ⚠️ `sort/primary/prop` 指向的属性必须在定义里 → 否则解码后自洽性校验不过
        val def = TypeDraft.newTypeDef("reading", "读书笔记")
        assertNotNull(def.prop(def.sortSpec.primary.prop))
    }

    @Test
    fun `新类型没有默认值`() {
        // ⚠️ 新类型没有 status 这类枚举属性 → 默认值表必须为空
        //    （`TypeDef.validate` 拒绝「默认值引用未声明的属性」）
        assertTrue(TypeDraft.newTypeDef("reading", "读书笔记").defaults.isEmpty())
    }

    @Test
    fun `类型名为空时回落成 type_id`() {
        assertEquals("reading", TypeDraft.newTypeDef("reading", "").label)
        assertEquals("reading", TypeDraft.newTypeDef("reading", "   ").label)
    }

    @Test
    fun `新类型的扁平条目能解码回来`() {
        // ⚠️ **写进去必须读得出来** —— 逐键走 `TypeDefCodec.encode` / `decode` 对拍
        val entries = TypeDraft.newTypeEntries("reading", "读书笔记")
        val decoded = TypeDefCodec.decode("reading", entries)
        assertEquals("reading", decoded.typeId)
        assertEquals("读书笔记", decoded.label)
        assertEquals(2, decoded.props.size)
        assertNotNull(decoded.prop("body"))
    }

    @Test
    fun `新类型定义自洽校验通过`() {
        // ⚠️ `TypeDef.validate` 会检查属性 key / 枚举字面量 / 默认值引用
        TypeDraft.newTypeDef("reading", "读书笔记").validate()
    }

    @Test
    fun `编码是幂等的`() {
        // ⚠️ 编码顺序确定（props 按 key 排序）→ 编码两次结果逐键一致
        val a = TypeDraft.newTypeEntries("reading", "读书笔记")
        val b = TypeDraft.newTypeEntries("reading", "读书笔记")
        assertEquals(a, b)
    }

    // ------------------------------------------------------------ 删除影响（A4 · 只数不写）

    @Test
    fun `删除确认文案写明条目不会消失`() {
        // ⚠️ A4：确认对话框必须明写「该类型下的 N 条条目不会消失」
        val body = TypeDraft.deleteImpact(3, "读书笔记").confirmBody()
        assertTrue(body.contains("3 条条目不会消失"))
        assertTrue(body.contains("删除类型 ≠ 删除条目"))
    }

    @Test
    fun `零条目时不写那条数量句`() {
        // ⚠️ 「该类型下的 0 条条目不会消失」是废话 → 不写
        val body = TypeDraft.deleteImpact(0, "读书笔记").confirmBody()
        assertFalse(body.contains("0 条"))
        assertTrue(body.contains("删除类型 ≠ 删除条目"))
    }

    @Test
    fun `删除影响只数不改条目`() {
        // ⚠️ 决策①：**只数不写** → `deleteImpact` 是纯函数，
        //    输入只有「条目数 + 类型名」，**没有任何能改条目的入口**。
        val impact = TypeDraft.deleteImpact(7, "读书笔记")
        assertEquals(7, impact.itemCount)
        assertEquals("读书笔记", impact.typeLabel)
    }

    // ------------------------------------------------------------ 本机排序（A3）

    @Test
    fun `顺序表里的类型按顺序表排`() {
        assertEquals(
            listOf("b", "a", "c"),
            TypeDraft.order(listOf("b", "a"), listOf("a", "b", "c")),
        )
    }

    @Test
    fun `不在顺序表里的类型追加在后`() {
        // ⚠️ 新建的类型不在旧顺序表里 → 追加在最后，不能消失
        assertEquals(
            listOf("a", "b", "new"),
            TypeDraft.order(listOf("a"), listOf("a", "b", "new")),
        )
    }

    @Test
    fun `顺序表里已删除的类型被丢弃`() {
        // ⚠️ 类型被删了 → 它的 id 留在顺序表里也不能渲染出空行
        assertEquals(
            listOf("a", "b"),
            TypeDraft.order(listOf("gone", "a", "b"), listOf("a", "b")),
        )
    }

    @Test
    fun `顺序表里的重复 id 只出现一次`() {
        assertEquals(
            listOf("a", "b"),
            TypeDraft.order(listOf("a", "a", "b"), listOf("a", "b")),
        )
    }

    @Test
    fun `空顺序表时保持原顺序`() {
        assertEquals(
            listOf("a", "b", "c"),
            TypeDraft.order(emptyList(), listOf("a", "b", "c")),
        )
    }

    @Test
    fun `没有类型时返回空列表`() {
        assertEquals(emptyList<String>(), TypeDraft.order(listOf("a"), emptyList()))
    }

    @Test
    fun `上移把类型往前挪一位`() {
        assertEquals(
            listOf("b", "a", "c"),
            TypeDraft.move(listOf("a", "b", "c"), "b", -1),
        )
    }

    @Test
    fun `下移把类型往后挪一位`() {
        assertEquals(
            listOf("a", "c", "b"),
            TypeDraft.move(listOf("a", "b", "c"), "b", 1),
        )
    }

    @Test
    fun `在首的上移与在尾的下移都不改变顺序`() {
        // ⚠️ 边界不报错、返回原顺序 → 调用方据此禁用按钮
        val order = listOf("a", "b", "c")
        assertEquals(order, TypeDraft.move(order, "a", -1))
        assertEquals(order, TypeDraft.move(order, "c", 1))
    }

    @Test
    fun `移动不存在的类型不改变顺序`() {
        val order = listOf("a", "b")
        assertEquals(order, TypeDraft.move(order, "missing", -1))
    }

    @Test
    fun `排序不改类型集合`() {
        // ⚠️ 排序是**显示状态** → 集合不变，只是顺序变了
        val ids = listOf("a", "b", "c")
        val sorted = TypeDraft.move(ids, "c", -1)
        assertEquals(ids.toSet(), sorted.toSet())
        assertEquals(ids.size, sorted.size)
    }
}
