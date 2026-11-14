package app.znote.core

import app.znote.model.Dir
import app.znote.model.PropDef
import app.znote.model.SortKey
import app.znote.model.SortSpec
import app.znote.model.TypeDef
import app.znote.model.UiHint
import app.znote.model.Value
import app.znote.model.ValueOption
import app.znote.model.ValueType
import app.znote.model.Writer
import uniffi.znote_core_bridge.UEntry
import uniffi.znote_core_bridge.UPropDef
import uniffi.znote_core_bridge.USortKey
import uniffi.znote_core_bridge.USortSpec
import uniffi.znote_core_bridge.UTypeDef
import uniffi.znote_core_bridge.UValue
import uniffi.znote_core_bridge.UValueOption
import uniffi.znote_core_bridge.decodeTypeDef
import uniffi.znote_core_bridge.encodeTypeDef
import uniffi.znote_core_bridge.validateTypeDef

/**
 * 类型定义编解码 —— **走 Rust core**（`core-bridge` 的 UniFFI 绑定）。
 *
 * ## 为什么还有这一层映射
 *
 * Rust 侧的 `Value` 是**带数据的枚举**（`Text(String)` / `Num(f64)` / …），
 * 而 UniFFI 的枚举导出在 Kotlin 后端支持面有限 —— 所以绑定层用
 * **扁平 record**（`kind` + 各变体的可选字段）承载它。
 * 代价是这里有一层**数据搬运**；收益是**规则全在 Rust 侧**
 * （编码顺序、校验、默认值合法性），Android 侧不再有第二套实现。
 *
 * ⚠️ 这层映射**只搬数据，不做规则**：
 * - `valueType` / `writer` / `uiHint` / `dir` 的字面量直接取自 Kotlin 侧枚举的 `literal`，
 *   而 Rust 侧的 `variant_name()` / `as_literal()` 与之**逐字相同**（有黄金向量钉桩）。
 * - 任何"取值非法"的判断都交给 Rust（`BridgeException`）。
 *
 * 权威规格：`docs/SPEC-core-model.md` §1.2 / §1.2.1
 */
object TypeDefBridge {

    /**
     * 编码为扁平条目列表（顺序确定）。
     *
     * @throws uniffi.znote_core_bridge.BridgeException 类型定义不合法时抛出
     */
    fun encode(def: TypeDef): List<Pair<String, Value>> =
        encodeTypeDef(def.toUTypeDef()).map { it.key to it.value.toValue() }

    /**
     * 从扁平条目解码出类型定义。
     *
     * @param typeId 类型 ID（由调用方提供 —— `type:todo` 块 ID 已隐含它）
     * @throws uniffi.znote_core_bridge.BridgeException 缺字段 / 取值非法 / key 重复时抛出
     */
    fun decode(typeId: String, entries: List<Pair<String, Value>>): TypeDef =
        decodeTypeDef(
            typeId,
            entries.map { (key, value) -> UEntry(key, value.toUValue()) },
        ).toTypeDef()

    /**
     * 校验类型定义的自洽性。
     *
     * @throws uniffi.znote_core_bridge.BridgeException 校验不通过时抛出
     */
    fun validate(def: TypeDef) {
        validateTypeDef(def.toUTypeDef())
    }
}

// ---------------------------------------------------------------- 形状映射

internal fun TypeDef.toUTypeDef(): UTypeDef = UTypeDef(
    typeId = typeId,
    label = label,
    icon = icon,
    props = props.map { it.toUPropDef() },
    defaults = defaults.map { (key, value) -> UEntry(key, value.toUValue()) },
    sortSpec = sortSpec.toUSortSpec(),
    schemaVersion = schemaVersion.toUInt(),
)

internal fun UTypeDef.toTypeDef(): TypeDef = TypeDef(
    typeId = typeId,
    label = label,
    icon = icon,
    props = props.map { it.toPropDef() },
    defaults = defaults.associate { it.key to it.value.toValue() },
    sortSpec = sortSpec.toSortSpec(),
    schemaVersion = schemaVersion.toInt(),
)

private fun PropDef.toUPropDef(): UPropDef = UPropDef(
    key = key,
    label = label,
    valueType = valueType.literal,
    values = values.map { it.toUValueOption() },
    required = required,
    writer = writer.literal,
    uiHint = uiHint.literal,
    defaultValue = defaultValue?.toUValue(),
    maxLen = maxLen?.toUInt(),
)

private fun UPropDef.toPropDef(): PropDef = PropDef(
    key = key,
    label = label,
    valueType = ValueType.fromLiteral(valueType)
        ?: throw IllegalStateException("Rust 侧返回了未知的 value_type `$valueType`"),
    values = values.map { it.toValueOption() },
    required = required,
    writer = Writer.fromLiteral(writer)
        ?: throw IllegalStateException("Rust 侧返回了未知的 writer `$writer`"),
    uiHint = UiHint.fromLiteral(uiHint)
        ?: throw IllegalStateException("Rust 侧返回了未知的 ui_hint `$uiHint`"),
    defaultValue = defaultValue?.toValue(),
    maxLen = maxLen?.toInt(),
)

private fun ValueOption.toUValueOption(): UValueOption = UValueOption(
    value = value,
    label = label,
    color = color,
    terminal = terminal,
    order = order,
)

private fun UValueOption.toValueOption(): ValueOption = ValueOption(
    value = value,
    label = label,
    color = color,
    terminal = terminal,
    order = order,
)

private fun SortSpec.toUSortSpec(): USortSpec = USortSpec(
    primary = primary.toUSortKey(),
    fallback = fallback?.toUSortKey(),
)

private fun USortSpec.toSortSpec(): SortSpec = SortSpec(
    primary = primary.toSortKey(),
    fallback = fallback?.toSortKey(),
)

private fun SortKey.toUSortKey(): USortKey = USortKey(prop = prop, dir = dir.literal)

private fun USortKey.toSortKey(): SortKey = SortKey(
    prop = prop,
    dir = Dir.fromLiteral(dir) ?: throw IllegalStateException("Rust 侧返回了未知的 dir `$dir`"),
)

internal fun Value.toUValue(): UValue = when (this) {
    is Value.Text -> UValue(kind = "Text", text = v, num = null, flag = null, list = null)
    is Value.Num -> UValue(kind = "Num", text = null, num = v, flag = null, list = null)
    is Value.Bool -> UValue(kind = "Bool", text = null, num = null, flag = v, list = null)
    is Value.Date -> UValue(kind = "Date", text = v, num = null, flag = null, list = null)
    is Value.Tags -> UValue(kind = "Tags", text = null, num = null, flag = null, list = v)
    is Value.Ref -> UValue(kind = "Ref", text = null, num = null, flag = null, list = v)
    is Value.Enum -> UValue(kind = "Enum", text = v, num = null, flag = null, list = null)
}

internal fun UValue.toValue(): Value = when (kind) {
    "Text" -> Value.Text(text ?: "")
    "Num" -> Value.Num(num ?: 0.0)
    "Bool" -> Value.Bool(flag ?: false)
    "Date" -> Value.Date(text ?: "")
    "Tags" -> Value.Tags(list ?: emptyList())
    "Ref" -> Value.Ref(list ?: emptyList())
    "Enum" -> Value.Enum(text ?: "")
    else -> throw IllegalStateException("Rust 侧返回了未知的 Value 变体 `$kind`")
}
