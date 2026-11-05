package app.znote.model

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 与 Rust 权威实现的等价性测试。
 *
 * 向量由 `cargo run -p core-cli -- vectors typedef` 生成，
 * 落在 `src/test/resources/typedef-vectors.json`。
 *
 * ## 为什么两侧各有独立期望值
 *
 * 向量文件里的 `encoded` 是 **Rust 权威实现**的输出，Kotlin 侧**独立断言**它 ——
 * 而不是让 Kotlin 去读 Rust 的运行时结果。这样任一侧漂移都能被发现：
 * Rust 改了但没重新导出 → Kotlin 测试失败；Kotlin 改了 → 同样失败。
 *
 * 权威规格：`docs/SPEC-core-model.md` §1.2 / §1.2.1
 */
class TypeDefCodecTest {

    // ------------------------------------------------------------ 与 Rust 一致

    @Test
    fun `编码结果与 Rust 权威实现一致`() {
        for (case in loadCases()) {
            val decoded = TypeDefCodec.decode(case.typeId, case.entries)
            val encoded = TypeDefCodec.encode(decoded)
            assertEquals(
                "用例 `${case.name}` 的编码结果与 Rust 不一致",
                case.encoded,
                encoded,
            )
        }
    }

    @Test
    fun `解码语义与 Rust 权威实现一致`() {
        for (case in loadCases()) {
            val decoded = TypeDefCodec.decode(case.typeId, case.entries)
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

            for ((i, expectedProp) in s.props.withIndex()) {
                val actual = decoded.props[i]
                assertEquals("属性 key", expectedProp.key, actual.key)
                assertEquals("属性 label", expectedProp.label, actual.label)
                assertEquals("属性 valueType", expectedProp.valueType, actual.valueType.literal)
                assertEquals("属性 required", expectedProp.required, actual.required)
                assertEquals("属性 writer", expectedProp.writer, actual.writer.literal)
                assertEquals("属性 uiHint", expectedProp.uiHint, actual.uiHint.literal)
                assertEquals("属性 maxLen", expectedProp.maxLen, actual.maxLen)
                assertEquals(
                    "属性的枚举选项展示顺序",
                    expectedProp.values.map { it.value },
                    actual.values.map { it.value },
                )
                for ((j, expectedOption) in expectedProp.values.withIndex()) {
                    val actualOption = actual.values[j]
                    assertEquals("枚举 label", expectedOption.label, actualOption.label)
                    assertEquals("枚举 color", expectedOption.color, actualOption.color)
                    assertEquals("枚举 terminal", expectedOption.terminal, actualOption.terminal)
                    assertEquals("枚举 order", expectedOption.order, actualOption.order)
                }
            }
        }
    }

    // ------------------------------------------------------------ 具体语义

    @Test
    fun `枚举选项的展示顺序由 order 决定而非字面量字典序`() {
        val case = loadCases().first { it.name == "enum-order" }
        val decoded = TypeDefCodec.decode(case.typeId, case.entries)
        val values = decoded.prop("s")!!.values.map { it.value }
        // 输入的字面量顺序是 a,b,c，但 order 分别是 2,1,0 → 展示顺序应为 c,b,a
        assertEquals(listOf("c", "b", "a"), values)
    }

    @Test
    fun `未知 key 被忽略而不是报错`() {
        val case = loadCases().first { it.name == "unknown-keys" }
        val decoded = TypeDefCodec.decode(case.typeId, case.entries)
        assertEquals(listOf("body"), decoded.props.map { it.key })
    }

    @Test
    fun `缺省值遵循协议缺省而非业务规则`() {
        val case = loadCases().first { it.name == "minimal" }
        val decoded = TypeDefCodec.decode(case.typeId, case.entries)
        assertTrue(decoded.props.isEmpty())
        assertEquals(null, decoded.icon)
        assertEquals(null, decoded.sortSpec.fallback)
    }

    @Test
    fun `带枚举选项的属性其值类型必须是 Enum`() {
        val e = assertThrows {
            TypeDefCodec.decode(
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
        assertTrue(e is TypeDefCodecError.InvalidValue)
    }

    @Test
    fun `缺少必填字段时报错`() {
        val e = assertThrows {
            TypeDefCodec.decode(
                "todo",
                listOf("schema_version" to Value.Num(3.0)),
            )
        }
        assertTrue(e is TypeDefCodecError.MissingField)
    }

    @Test
    fun `重复 key 报错`() {
        val e = assertThrows {
            TypeDefCodec.decode(
                "todo",
                listOf(
                    "label" to Value.Text("x"),
                    "label" to Value.Text("y"),
                ),
            )
        }
        assertTrue(e is TypeDefCodecError.DuplicateKey)
    }

    @Test
    fun `标识符不合法报错`() {
        val e = assertThrows {
            TypeDefCodec.decode(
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
        assertTrue(e is TypeDefCodecError.InvalidIdentifier)
    }

    // ------------------------------------------------------------ Value 编解码

    @Test
    fun `Value 的 JSON 表示与 serde 显式 tag 一致`() {
        assertEquals("""{"t":"Text","v":"hi"}""", ValueCodec.encode(Value.Text("hi")))
        assertEquals("""{"t":"Enum","v":"done"}""", ValueCodec.encode(Value.Enum("done")))
        assertEquals("""{"t":"Bool","v":true}""", ValueCodec.encode(Value.Bool(true)))
        assertEquals("""{"t":"Date","v":"2026-11-05T00:00:00Z"}""", ValueCodec.encode(Value.Date("2026-11-05T00:00:00Z")))
        assertEquals("""{"t":"Tags","v":["a","b"]}""", ValueCodec.encode(Value.Tags(listOf("a", "b"))))
        assertEquals("""{"t":"Ref","v":["01J1"]}""", ValueCodec.encode(Value.Ref(listOf("01J1"))))
    }

    @Test
    fun `Value 往返编解码保持等价`() {
        val values = listOf(
            Value.Text("hi"),
            Value.Num(3.5),
            Value.Bool(false),
            Value.Date("2026-11-05T00:00:00Z"),
            Value.Tags(listOf("a", "b")),
            Value.Ref(listOf("01J1", "01J2")),
            Value.Enum("done"),
        )
        for (v in values) {
            assertEquals(v, ValueCodec.decode(ValueCodec.encode(v)))
        }
    }

    @Test
    fun `未知 Value 变体报错而不是静默降级`() {
        val e = assertThrows { ValueCodec.decode("""{"t":"Unknown","v":"x"}""") }
        assertTrue(e is IllegalArgumentException)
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
        val props: List<PropSummaryItem>,
        val defaults: List<Pair<String, String>>,
        val sortPrimary: Pair<String, String>,
        val sortFallback: Pair<String, String>?,
    )

    private data class PropSummaryItem(
        val key: String,
        val label: String,
        val valueType: String,
        val required: Boolean,
        val writer: String,
        val uiHint: String,
        val maxLen: Int?,
        val defaultValue: String?,
        val values: List<OptionSummary>,
    )

    private data class OptionSummary(
        val value: String,
        val label: String,
        val color: String?,
        val terminal: Boolean,
        val order: Int,
    )

    private fun loadCases(): List<Case> {
        val text = javaClass.getResourceAsStream("/typedef-vectors.json")
            ?.bufferedReader()
            ?.use { it.readText() }
            ?: error("找不到测试资源 typedef-vectors.json")
        val root = JSONObject(text)
        val arr = root.getJSONArray("cases")
        return (0 until arr.length()).map { i -> parseCase(arr.getJSONObject(i)) }
    }

    private fun parseCase(o: JSONObject): Case {
        val s = o.getJSONObject("summary")
        return Case(
            name = o.getString("name"),
            typeId = o.getString("type_id"),
            entries = parseEntries(o.getJSONArray("entries")),
            encoded = parseEntries(o.getJSONArray("encoded")),
            summary = PropSummary(
                label = s.getString("label"),
                icon = if (s.isNull("icon")) null else s.getString("icon"),
                schemaVersion = s.getInt("schema_version"),
                propKeys = s.getJSONArray("prop_keys").toStringList(),
                props = s.getJSONArray("props").let { arr ->
                    (0 until arr.length()).map { j ->
                        val p = arr.getJSONObject(j)
                        PropSummaryItem(
                            key = p.getString("key"),
                            label = p.getString("label"),
                            valueType = p.getString("value_type"),
                            required = p.getBoolean("required"),
                            writer = p.getString("writer"),
                            uiHint = p.getString("ui_hint"),
                            maxLen = if (p.isNull("max_len")) null else p.getInt("max_len"),
                            defaultValue = if (p.isNull("default_value")) {
                                null
                            } else {
                                ValueCodec.encode(ValueCodec.decode(p.getJSONObject("default_value").toString()))
                            },
                            values = p.getJSONArray("values").let { varr ->
                                (0 until varr.length()).map { k ->
                                    val oo = varr.getJSONObject(k)
                                    OptionSummary(
                                        value = oo.getString("value"),
                                        label = oo.getString("label"),
                                        color = if (oo.isNull("color")) null else oo.getString("color"),
                                        terminal = oo.getBoolean("terminal"),
                                        order = oo.getInt("order"),
                                    )
                                }
                            },
                        )
                    }
                },
                defaults = s.getJSONArray("defaults").let { arr ->
                    (0 until arr.length()).map { i ->
                        val pair = arr.getJSONArray(i)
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

    private fun parseEntries(arr: JSONArray): List<Pair<String, Value>> =
        (0 until arr.length()).map { i ->
            val pair = arr.getJSONArray(i)
            pair.getString(0) to ValueCodec.decode(pair.getJSONObject(1).toString())
        }

    private fun JSONArray.toStringList(): List<String> = (0 until length()).map { getString(it) }

    private fun assertThrows(block: () -> Unit): Throwable {
        try {
            block()
        } catch (t: Throwable) {
            return t
        }
        throw AssertionError("预期抛出异常，但没有")
    }
}
