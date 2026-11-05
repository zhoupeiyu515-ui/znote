package app.znote.model

import org.json.JSONArray
import org.json.JSONObject

/**
 * 属性值 —— 与 `core-model` 的 `Value` 枚举**逐变体对应**。
 *
 * ⚠️ **序列化格式必须与 Rust 侧逐字节一致**：
 * core-model 用 serde 的 `#[serde(tag = "t", content = "v")]`，即 `{"t":"Text","v":"..."}`。
 * 显式 tag 是必需的 —— untagged 下 `Text(String)` 与 `Enum(String)` 无法区分，
 * 会静默把枚举值还原成普通文本、绕过枚举取值校验（见 SPEC-core-model.md §1.2）。
 *
 * 等价性由 `app.znote.model.ValueCodecTest` 对着 core-model 的黄金向量验证。
 */
sealed interface Value {

    /** 普通文本 */
    data class Text(val v: String) : Value

    /** 数值 */
    data class Num(val v: Double) : Value

    /** 布尔 */
    data class Bool(val v: Boolean) : Value

    /** ISO8601 UTC 时间 */
    data class Date(val v: String) : Value

    /** 标签集合 */
    data class Tags(val v: List<String>) : Value

    /** 指向其他块的引用 */
    data class Ref(val v: List<String>) : Value

    /** 枚举字面量。取值必须落在所属 `PropDef.values` 中。 */
    data class Enum(val v: String) : Value
}

/** 变体名 —— 与 Rust 侧的枚举变体名完全一致（serde 用变体名作 tag）。 */
enum class ValueKind(val tag: String) {
    TEXT("Text"),
    NUM("Num"),
    BOOL("Bool"),
    DATE("Date"),
    TAGS("Tags"),
    REF("Ref"),
    ENUM("Enum"),
    ;

    companion object {
        fun fromTag(tag: String): ValueKind? = entries.firstOrNull { it.tag == tag }
    }
}

/**
 * `Value` 的 JSON 编解码 —— 对齐 core-model 的 serde 表示。
 *
 * 只做**形状**映射，不实现 core 的规则（合并、校验、类型定义编解码在 Rust 侧）。
 * 阶段 A 不接 Rust core（见 PRODUCT-plan.md §6.4），本文件是"数据形状"的对齐实现，
 * 由 `ValueCodecTest` 的黄金向量保证不漂移。
 */
object ValueCodec {

    /** 编码为 `{"t":"<变体>","v":<值>}`。 */
    fun encode(value: Value): String {
        val o = JSONObject()
        when (value) {
            is Value.Text -> { o.put("t", ValueKind.TEXT.tag); o.put("v", value.v) }
            is Value.Num -> { o.put("t", ValueKind.NUM.tag); o.put("v", value.v) }
            is Value.Bool -> { o.put("t", ValueKind.BOOL.tag); o.put("v", value.v) }
            is Value.Date -> { o.put("t", ValueKind.DATE.tag); o.put("v", value.v) }
            is Value.Tags -> { o.put("t", ValueKind.TAGS.tag); o.put("v", JSONArray(value.v)) }
            is Value.Ref -> { o.put("t", ValueKind.REF.tag); o.put("v", JSONArray(value.v)) }
            is Value.Enum -> { o.put("t", ValueKind.ENUM.tag); o.put("v", value.v) }
        }
        return o.toString()
    }

    /** 解码 `{"t":..,"v":..}`。未知变体名 → 抛异常（不静默降级）。 */
    fun decode(json: String): Value {
        val o = JSONObject(json)
        val tag = o.getString("t")
        val kind = ValueKind.fromTag(tag)
            ?: throw IllegalArgumentException("未知的 Value 变体: $tag")
        return when (kind) {
            ValueKind.TEXT -> Value.Text(o.getString("v"))
            ValueKind.NUM -> Value.Num(o.getDouble("v"))
            ValueKind.BOOL -> Value.Bool(o.getBoolean("v"))
            ValueKind.DATE -> Value.Date(o.getString("v"))
            ValueKind.TAGS -> Value.Tags(o.getJSONArray("v").toStringList())
            ValueKind.REF -> Value.Ref(o.getJSONArray("v").toStringList())
            ValueKind.ENUM -> Value.Enum(o.getString("v"))
        }
    }

    /** 取文本形式。非文本类型返回 null（与 core-model 的 `Value::as_text` 同义）。 */
    fun asText(value: Value): String? = when (value) {
        is Value.Text -> value.v
        is Value.Date -> value.v
        is Value.Enum -> value.v
        else -> null
    }

    /** 取标签集合。非标签类型返回 null（对应 `Value::as_tags`）。 */
    fun asTags(value: Value): List<String>? = (value as? Value.Tags)?.v

    private fun JSONArray.toStringList(): List<String> =
        (0 until length()).map { getString(it) }
}
