package app.znote.data

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 「捕获用哪个 typeId」的判定测试 —— **S22 首次设置第 ③ 步**。
 *
 * ## 为什么这条必须测
 *
 * 用户在向导里选的默认类型是**本机偏好**，而类型本身是**数据**（D31）——
 * 数据可以被删掉（`NoteStore.deleteType`）。删掉之后还照用偏好 →
 * `store.capture()` 里 `types[typeId]` 为 `null` → 落进去的块**没有类型定义**
 * → 详情页渲染不出来（用户以为「数据丢了」）。
 *
 * ⚠️ 这条回落**没有别的防线**：SQLite 不校验 `type_id` 是否在注册表里。
 */
class DefaultTypePickTest {

    private val available = listOf("todo", "note", "idea")

    @Test
    fun `选过的类型仍然存在就用它`() {
        assertEquals("note", DefaultTypePick.pick("note", available, "todo"))
        assertEquals("idea", DefaultTypePick.pick("idea", available, "todo"))
    }

    @Test
    fun `类型已被删除时回落默认`() {
        // 用户选了 note，之后在「类型管理」里把它删了
        assertEquals("todo", DefaultTypePick.pick("note", listOf("todo", "idea"), "todo"))
    }

    @Test
    fun `没选过（跳过）时回落默认`() {
        assertEquals("todo", DefaultTypePick.pick(null, available, "todo"))
        assertEquals("todo", DefaultTypePick.pick("", available, "todo"))
        assertEquals("todo", DefaultTypePick.pick("   ", available, "todo"))
    }

    @Test
    fun `类型注册表为空时也回落而不是返回空串`() {
        // 异常态（正常启动会 `ensureDefaultType` 兜一条 todo）—— 但也不能返回一个不存在的 id
        assertEquals("todo", DefaultTypePick.pick("note", emptyList(), "todo"))
    }

    @Test
    fun `偏好值两端空白被去掉再比对`() {
        // 存进去的值理论上不会带空白，但脏数据不该让它静默失效
        assertEquals("note", DefaultTypePick.pick(" note ", available, "todo"))
    }

    @Test
    fun `回落值由调用方给`() {
        // 纯函数不认识 NoteStore —— 回落值必须显式传入（也正因此它能被 JVM 单测）
        assertEquals("fallback", DefaultTypePick.pick(null, available, "fallback"))
    }
}
