package app.znote.core

import app.znote.model.Value
import app.znote.model.ValueCodec
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.znote_core_bridge.BridgeException

/**
 * **真调 Rust core** 的类型定义编解码测试。
 *
 * ## 与 `TypeDefCodecTest` 的分工
 *
 * | | 测什么 | 需要什么 |
 * |---|---|---|
 * | `TypeDefCodecTest` | Kotlin **手写实现**与 Rust 权威向量一致 | 纯 JVM |
 * | **本文件** | **Rust core 经 UniFFI 真正被调用**，且结果与权威向量一致 | **native 库** |
 *
 * ⚠️ 本文件是「**Rust core 接进 APK**」这件事的**验收证据**：
 * 一旦 native 库没被正确打进、或绑定没生成，测试会在 `UnsatisfiedLinkError` 上失败 ——
 * 那正是我们要的（**静默降级成手写实现 = 假通过**，必须避免）。
 *
 * 向量来源：`cargo run -p core-cli -- vectors typedef` → `src/test/resources/typedef-vectors.json`
 */
class TypeDefBridgeTest {

    // ------------------------------------------------------------ 与 Rust 权威向量一致

    @Test
    fun `Rust 侧编码结果与权威向量一致`() {
        for (case in loadCases()) {
            val decoded = TypeDefBridge.decode(case.typeId, case.entries)
            val encoded = TypeDefBridge.encode(decoded)
            assertEquals(
                "用例 `${case.name}` 的编码结果与 Rust 权威实现不一致",
                case.encoded,
                encoded,
            )
        }
    }

    @Test
    fun `Rust 侧解码语义与权威向量一致`() {
        for (case in loadCases()) {
            val decoded = TypeDefBridge.decode(case.typeId, case.entries)
            val s = case.summary

            assertEquals("用例 `${case.name}` 的 label", s.label, decoded.label)
            assertEquals("用例 `${case.name}` 的 icon", s.icon, decoded.icon)
            assertEquals("用例 `${case.name}` 的 schemaVersion", s.schemaVersion, decoded.schemaVersion)
            assertEquals("用例 `${case.name}` 的属性顺序", s.propKeys, decoded.props.map { it.key })
            assertEquals(
                "用例 `${case.name}` 的默认值",
                s.defaults,
                decoded.defaults.map { (k, v) -> k to ValueCodec.encode(v) },
            )
            assertEquals(
                "用例 `${case.name}` 的主排序",
                s.sortPrimary,
                decoded.sortSpec.primary.prop to decoded.sortSpec.primary.dir.literal,
            )
            assertEquals(
                "用例 `${case.name}` 的备用排序",
                s.sortFallback,
                decoded.sortSpec.fallback?.let { it.prop to it.dir.literal },
            )
        }
    }

    // ------------------------------------------------------------ 往返与语义

    @Test
    fun `编码再解码保持等价`() {
        for (case in loadCases()) {
            val decoded = TypeDefBridge.decode(case.typeId, case.entries)
            val encoded = TypeDefBridge.encode(decoded)
            val again = TypeDefBridge.encode(TypeDefBridge.decode(case.typeId, encoded))
            assertEquals("用例 `${case.name}` 的往返不稳定", encoded, again)
        }
    }

    @Test
    fun `枚举选项的展示顺序由 order 决定而非字面量字典序`() {
        val case = loadCases().first { it.name == "enum-order" }
        val decoded = TypeDefBridge.decode(case.typeId, case.entries)
        assertEquals(listOf("c", "b", "a"), decoded.prop("s")!!.values.map { it.value })
    }

    @Test
    fun `未知 key 被忽略而不是报错`() {
        val case = loadCases().first { it.name == "unknown-keys" }
        val decoded = TypeDefBridge.decode(case.typeId, case.entries)
        assertEquals(listOf("body"), decoded.props.map { it.key })
    }

    // ------------------------------------------------------------ 错误路径

    @Test
    fun `缺少必填字段时 Rust 抛 MissingField`() {
        val e = assertThrows {
            TypeDefBridge.decode("todo", listOf("schema_version" to Value.Num(3.0)))
        }
        assertTrue(
            "应为 MissingField，实际 ${e::class.simpleName}",
            e is BridgeException.MissingField,
        )
    }

    @Test
    fun `标识符不合法时 Rust 抛 InvalidIdentifier`() {
        val e = assertThrows {
            TypeDefBridge.decode(
                "todo",
                listOf(
                    "label" to Value.Text("x"),
                    "schema_version" to Value.Num(3.0),
                    "sort/primary/prop" to Value.Text("body"),
                    "sort/primary/dir" to Value.Text("Asc"),
                    "default/bad key" to Value.Num(1.0),
                ),
            )
        }
        assertTrue(
            "应为 InvalidIdentifier，实际 ${e::class.simpleName}",
            e is BridgeException.InvalidIdentifier,
        )
    }

    @Test
    fun `取值非法时 Rust 抛 InvalidDefinition`() {
        val e = assertThrows {
            TypeDefBridge.decode(
                "todo",
                listOf(
                    "label" to Value.Text("x"),
                    "schema_version" to Value.Num(3.0),
                    "sort/primary/prop" to Value.Text("body"),
                    "sort/primary/dir" to Value.Text("Asc"),
                    "prop/s/label" to Value.Text("状态"),
                    "prop/s/value_type" to Value.Text("Text"),
                    "prop/s/values/a/label" to Value.Text("A"),
                ),
            )
        }
        // ⚠️ Rust 侧走的是 `TypeDef::validate` → `InvalidDefinition` 这一类
        //    （"枚举选项属于属性，但 value_type 不是 Enum"）。
        //    ⚠️ 与 Kotlin 手写实现的分类**不同**（那边是 `InvalidValue`）——
        //    这条差异是接 core-bridge 时暴露出来的（Rust 侧此前**根本没有**这条规则）。
        assertTrue(
            "应为 InvalidDefinition，实际 ${e::class.simpleName}",
            e is BridgeException.InvalidDefinition,
        )
    }

    // ------------------------------------------------------------ 向量加载

    private data class Case(
        val name: String,
        val typeId: String,
        val entries: List<Pair<String, Value>>,
        val encoded: List<Pair<String, Value>>,
        val summary: PropSummary,
    )

    private data class PropSummary(
        val label: String,
        val icon: String?,
        val schemaVersion: Int,
        val propKeys: List<String>,
        val defaults: List<Pair<String, String>>,
        val sortPrimary: Pair<String, String>,
        val sortFallback: Pair<String, String>?,
    )

    private fun loadCases(): List<Case> {
        val text = javaClass.getResourceAsStream("/typedef-vectors.json")
            ?.bufferedReader()
            ?.use { it.readText() }
            ?: error("找不到测试资源 typedef-vectors.json")
        val arr = JSONObject(text).getJSONArray("cases")
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val s = o.getJSONObject("summary")
            Case(
                name = o.getString("name"),
                typeId = o.getString("type_id"),
                entries = parseEntries(o.getJSONArray("entries")),
                encoded = parseEntries(o.getJSONArray("encoded")),
                summary = PropSummary(
                    label = s.getString("label"),
                    icon = if (s.isNull("icon")) null else s.getString("icon"),
                    schemaVersion = s.getInt("schema_version"),
                    propKeys = s.getJSONArray("prop_keys").toStringList(),
                    defaults = s.getJSONArray("defaults").let { arr ->
                        // ⚠️ 格式是**数组对** `[["key", {"t":..,"v":..}], ...]`
                        //    （与 `entries` / `encoded` 同一形态），不是对象。
                        (0 until arr.length()).map { j ->
                            val pair = arr.getJSONArray(j)
                            pair.getString(0) to ValueCodec.encode(
                                ValueCodec.decode(pair.getJSONObject(1).toString()),
                            )
                        }
                    },
                    sortPrimary = s.getJSONObject("sort_primary").let {
                        it.getString("prop") to it.getString("dir")
                    },
                    sortFallback = if (s.isNull("sort_fallback")) {
                        null
                    } else {
                        s.getJSONObject("sort_fallback").let {
                            it.getString("prop") to it.getString("dir")
                        }
                    },
                ),
            )
        }
    }

    private fun parseEntries(arr: JSONArray): List<Pair<String, Value>> =
        (0 until arr.length()).map { i ->
            val pair = arr.getJSONArray(i)
            pair.getString(0) to ValueCodec.decode(pair.getJSONObject(1).toString())
        }

    private fun JSONArray.toStringList(): List<String> =
        (0 until length()).map { getString(it) }

    /** 断言块内抛出异常并返回它（与 `TypeDefCodecTest` 的同名辅助函数一致）。 */
    private fun assertThrows(block: () -> Unit): Throwable {
        try {
            block()
        } catch (t: Throwable) {
            return t
        }
        throw AssertionError("预期抛出异常，但没有")
    }
}
