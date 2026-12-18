package app.znote.model

/**
 * 类型定义 —— 与 `core-model` 的 `TypeDef` / `PropDef` / `ValueOption` **逐字段对应**。
 *
 * ⚠️ 阶段 A 不接 Rust core（见 PRODUCT-plan.md §6.4），本文件是"数据形状"的对齐实现。
 * 等价性由 `app.znote.model.TypeDefCodecTest` 对着 core-model 的黄金向量验证 ——
 * 保证阶段 B/C 切到 UniFFI 前后行为一致。
 *
 * 权威规格：`docs/SPEC-core-model.md` §1.2 / §1.2.1
 */

/** 枚举值的一个选项。 */
data class ValueOption(
    /** 实际存储的字面量 */
    val value: String,
    /** 显示名 */
    val label: String,
    /** 颜色（`#RRGGBB` 或语义名） */
    val color: String?,
    /** 终态（如 done）→ 影响自动归档 */
    val terminal: Boolean,
    /** 排序权重 */
    val order: Int,
)

/** 属性的值类型。字面量与 core-model 的 `ValueType::variant_name` 一致。 */
enum class ValueType(val literal: String) {
    TEXT("Text"),
    NUM("Num"),
    BOOL("Bool"),
    DATE("Date"),
    TAGS("Tags"),
    REF("Ref"),
    ENUM("Enum"),
    ;

    companion object {
        fun fromLiteral(s: String): ValueType? = entries.firstOrNull { it.literal == s }
    }
}

/** 谁有权写这个属性。字面量与 core-model 的 `Writer::as_literal` 一致。 */
enum class Writer(val literal: String) {
    USER("User"),
    SYSTEM("System"),
    ;

    companion object {
        fun fromLiteral(s: String): Writer? = entries.firstOrNull { it.literal == s }
    }
}

/** 属性在 UI 上扮演的角色。字面量与 core-model 的 `UiHint::as_literal` 一致。 */
enum class UiHint(val literal: String) {
    TITLE("Title"),
    BODY("Body"),
    BADGE("Badge"),
    CHIP("Chip"),
    ROW("Row"),
    COUNTER("Counter"),
    HIDDEN("Hidden"),
    ;

    /**
     * 是否应进入全文检索索引（对应 SPEC-core-model.md §11.1.2 的索引范围）。
     *
     * ⚠️ **索引范围是「`ui_hint ∈ {Title, Body}` OR `value_type == Tags`」** ——
     *    `Tags` 属性的 `ui_hint` 通常是 `Chip`，但**标签元素必须可检索**
     *    （§11.1.2 明确把 Tags 元素列进了索引范围）。
     *    因此判定**不能只看 `ui_hint`** → `NoteStore.reindex` 里用的是
     *    `prop.uiHint.isSearchable || prop.valueType == ValueType.TAGS`。
     *
     * ⚠️ 本属性**只覆盖 `ui_hint` 这一半**；另一半（`value_type == Tags`）在调用点补。
     */
    val isSearchable: Boolean
        get() = this == TITLE || this == BODY

    companion object {
        fun fromLiteral(s: String): UiHint? = entries.firstOrNull { it.literal == s }
    }
}

/** 排序方向。字面量与 core-model 的 `Dir::as_literal` 一致。 */
enum class Dir(val literal: String) {
    ASC("Asc"),
    DESC("Desc"),
    ;

    companion object {
        fun fromLiteral(s: String): Dir? = entries.firstOrNull { it.literal == s }
    }
}

/** 一个属性的定义。 */
data class PropDef(
    val key: String,
    val label: String,
    val valueType: ValueType,
    /** 枚举属于属性，不属于类型。 */
    val values: List<ValueOption>,
    val required: Boolean,
    val writer: Writer,
    val uiHint: UiHint,
    val defaultValue: Value?,
    /** 密文前明文上限，防单条撑爆同步。 */
    val maxLen: Int?,
)

/** 排序键。 */
data class SortKey(val prop: String, val dir: Dir)

/** 排序规格。 */
data class SortSpec(val primary: SortKey, val fallback: SortKey?)

/** 一个类型的定义。 */
data class TypeDef(
    val typeId: String,
    val label: String,
    val icon: String?,
    val props: List<PropDef>,
    /** 新建块时的默认属性值。 */
    val defaults: Map<String, Value>,
    val sortSpec: SortSpec,
    val schemaVersion: Int,
) {
    fun prop(key: String): PropDef? = props.firstOrNull { it.key == key }
}

/** 类型定义编解码的错误。变体名与 core-model 的 `TypeDefCodecError` 对齐。 */
sealed class TypeDefCodecError(message: String) : Exception(message) {
    /** 标识符不合法（属性 key / 枚举字面量 / 类型 ID）。 */
    class InvalidIdentifier(val kind: String, val value: String) :
        TypeDefCodecError("标识符 `$value` 不合法：只允许 `[A-Za-z0-9_-]`，长度 1..=64")

    /** 必填字段缺失。 */
    class MissingField(val field: String) :
        TypeDefCodecError("类型定义缺少必填字段 `$field`")

    /** 已知 key 的取值非法。 */
    class InvalidValue(val key: String, val reason: String) :
        TypeDefCodecError("类型定义字段 `$key` 取值非法：$reason")

    /** 同一 key 出现两次。 */
    class DuplicateKey(val key: String) :
        TypeDefCodecError("类型定义中 key `$key` 重复定义")
}

/**
 * 类型定义的扁平编解码 —— 对齐 core-model 的 `encode_type_def` / `decode_type_def`。
 *
 * key 路径语法见 `docs/SPEC-core-model.md` §1.2.1：
 * ```
 * label | icon | schema_version
 * sort/primary/{prop,dir} | sort/fallback/{prop,dir}
 * default/<prop_key>
 * prop/<prop_key>/{label,value_type,required,writer,ui_hint,max_len,default}
 * prop/<prop_key>/values/<literal>/{value,label,color,terminal,order}
 * ```
 *
 * 规则：
 * - **未知 key 一律忽略**（向前兼容）
 * - **已知 key 的取值非法一律报错**
 * - 必填字段缺失 → 报错
 * - 编码输出顺序确定（幂等同步的前提）：props 按 key 排序、values 按**字面量**排序、defaults 按 key 排序
 */
object TypeDefCodec {

    /** 标识符的合法字符集约束：`[A-Za-z0-9_-]+`，长度 1..64。 */
    fun isValidIdentifier(s: String): Boolean =
        s.isNotEmpty() && s.length <= 64 && s.all { it.isLetterOrDigit() && it.code < 128 || it == '_' || it == '-' }

    // ---------------------------------------------------------------- 编码

    /** 编码为扁平条目列表。顺序确定。 */
    fun encode(def: TypeDef): List<Pair<String, Value>> {
        val out = mutableListOf<Pair<String, Value>>()

        out += "label" to Value.Text(def.label)
        def.icon?.let { out += "icon" to Value.Text(it) }
        out += "schema_version" to Value.Num(def.schemaVersion.toDouble())

        out += "sort/primary/prop" to Value.Text(def.sortSpec.primary.prop)
        out += "sort/primary/dir" to Value.Text(def.sortSpec.primary.dir.literal)
        def.sortSpec.fallback?.let {
            out += "sort/fallback/prop" to Value.Text(it.prop)
            out += "sort/fallback/dir" to Value.Text(it.dir.literal)
        }

        def.defaults.entries.sortedBy { it.key }.forEach { (k, v) ->
            out += "default/$k" to v
        }

        def.props.sortedBy { it.key }.forEach { out += encodeProp(it) }

        return out
    }

    /**
     * 单个属性 → 扁平条目。
     *
     * ⚠️ **`internal` 不是 `private`**：`DefaultTypePatches`（迁移补丁）要用它把
     *    新属性补进**老库** —— 补丁写出的键值必须与新建库（`encode` 走同一条路径）
     *    逐键一致，绝不能各写一份（两份定义迟早漂移）。
     */
    internal fun encodeProp(prop: PropDef): List<Pair<String, Value>> {
        val prefix = "prop/${prop.key}"
        val out = mutableListOf<Pair<String, Value>>()

        out += "$prefix/label" to Value.Text(prop.label)
        out += "$prefix/value_type" to Value.Text(prop.valueType.literal)
        out += "$prefix/required" to Value.Bool(prop.required)
        out += "$prefix/writer" to Value.Text(prop.writer.literal)
        out += "$prefix/ui_hint" to Value.Text(prop.uiHint.literal)
        prop.maxLen?.let { out += "$prefix/max_len" to Value.Num(it.toDouble()) }
        prop.defaultValue?.let { out += "$prefix/default" to it }

        prop.values.sortedBy { it.value }.forEach { option ->
            val optPrefix = "$prefix/values/${option.value}"
            out += "$optPrefix/value" to Value.Text(option.value)
            out += "$optPrefix/label" to Value.Text(option.label)
            option.color?.let { out += "$optPrefix/color" to Value.Text(it) }
            out += "$optPrefix/terminal" to Value.Bool(option.terminal)
            out += "$optPrefix/order" to Value.Num(option.order.toDouble())
        }

        return out
    }

    // ---------------------------------------------------------------- 解码

    /** 解码扁平条目为类型定义。`typeId` 由调用方提供（`type:todo` 块 ID 已隐含它）。 */
    fun decode(typeId: String, entries: List<Pair<String, Value>>): TypeDef {
        if (!isValidIdentifier(typeId)) {
            throw TypeDefCodecError.InvalidIdentifier("类型 ID", typeId)
        }

        var label: String? = null
        var icon: String? = null
        var schemaVersion: Int? = null
        var primaryProp: String? = null
        var primaryDir: Dir? = null
        var fallbackProp: String? = null
        var fallbackDir: Dir? = null
        val defaults = linkedMapOf<String, Value>()
        val props = linkedMapOf<String, PropBuilder>()
        val seen = mutableSetOf<String>()

        for ((key, value) in entries) {
            if (!seen.add(key)) throw TypeDefCodecError.DuplicateKey(key)

            val segs = key.split('/')
            when {
                segs.size == 1 && segs[0] == "label" -> label = expectText(key, value)
                segs.size == 1 && segs[0] == "icon" -> icon = expectText(key, value)
                segs.size == 1 && segs[0] == "schema_version" -> schemaVersion = expectU32(key, value)

                segs.size == 3 && segs[0] == "sort" && segs[1] == "primary" && segs[2] == "prop" ->
                    primaryProp = expectText(key, value)
                segs.size == 3 && segs[0] == "sort" && segs[1] == "primary" && segs[2] == "dir" ->
                    primaryDir = expectDir(key, value)
                segs.size == 3 && segs[0] == "sort" && segs[1] == "fallback" && segs[2] == "prop" ->
                    fallbackProp = expectText(key, value)
                segs.size == 3 && segs[0] == "sort" && segs[1] == "fallback" && segs[2] == "dir" ->
                    fallbackDir = expectDir(key, value)

                segs.size == 2 && segs[0] == "default" -> {
                    checkIdentifier("属性 key", segs[1])
                    defaults[segs[1]] = value
                }

                segs.size == 3 && segs[0] == "prop" -> {
                    checkIdentifier("属性 key", segs[1])
                    val b = props.getOrPut(segs[1]) { PropBuilder() }
                    when (segs[2]) {
                        "label" -> b.label = expectText(key, value)
                        "value_type" -> b.valueType = expectValueType(key, value)
                        "required" -> b.required = expectBool(key, value)
                        "writer" -> b.writer = expectWriter(key, value)
                        "ui_hint" -> b.uiHint = expectUiHint(key, value)
                        "max_len" -> b.maxLen = expectU32(key, value)
                        "default" -> b.defaultValue = value
                        else -> Unit // 未知字段：忽略（向前兼容）
                    }
                }

                segs.size == 5 && segs[0] == "prop" && segs[2] == "values" -> {
                    checkIdentifier("属性 key", segs[1])
                    checkIdentifier("枚举字面量", segs[3])
                    val b = props.getOrPut(segs[1]) { PropBuilder() }
                    val option = b.values.getOrPut(segs[3]) { ValueOptionBuilder() }
                    when (segs[4]) {
                        "label" -> option.label = expectText(key, value)
                        "color" -> option.color = expectText(key, value)
                        "terminal" -> option.terminal = expectBool(key, value)
                        "order" -> option.order = expectI32(key, value)
                        else -> Unit // 未知字段：忽略
                    }
                }

                else -> Unit // 未知 key：忽略（向前兼容）
            }
        }

        val decoded = TypeDef(
            typeId = typeId,
            label = label ?: throw TypeDefCodecError.MissingField("label"),
            icon = icon,
            // ⚠️ 按 key 排序：Rust 侧用 `BTreeMap` 收集属性定义 → 输出顺序恒为 key 字典序。
            //    Kotlin 这里必须对齐，否则同一份定义在两侧解码出的属性顺序不同。
            props = props.toSortedMap().map { (k, b) -> b.finish(k) },
            defaults = defaults.toSortedMap(),
            sortSpec = SortSpec(
                primary = SortKey(
                    prop = primaryProp
                        ?: throw TypeDefCodecError.MissingField("sort/primary/prop"),
                    dir = primaryDir
                        ?: throw TypeDefCodecError.MissingField("sort/primary/dir"),
                ),
                fallback = if (fallbackProp != null || fallbackDir != null) {
                    SortKey(
                        prop = fallbackProp
                            ?: throw TypeDefCodecError.MissingField("sort/fallback/prop"),
                        dir = fallbackDir
                            ?: throw TypeDefCodecError.MissingField("sort/fallback/dir"),
                    )
                } else {
                    null
                },
            ),
            schemaVersion = schemaVersion
                ?: throw TypeDefCodecError.MissingField("schema_version"),
        )
        decoded.validate()
        return decoded
    }

    // ------------------------------------------------------------ 内部工具

    private class PropBuilder {
        var label: String? = null
        var valueType: ValueType? = null
        var required: Boolean = false
        var writer: Writer? = null
        var uiHint: UiHint? = null
        var maxLen: Int? = null
        var defaultValue: Value? = null
        val values = linkedMapOf<String, ValueOptionBuilder>()

        fun finish(key: String): PropDef {
            val options = values.map { (literal, o) ->
                ValueOption(
                    value = literal,
                    label = o.label
                        ?: throw TypeDefCodecError.MissingField("prop/$key/values/$literal/label"),
                    color = o.color,
                    terminal = o.terminal,
                    order = o.order,
                )
            }
            // 展示顺序由业务字段 `order` 决定；`order` 相同时按字面量兜底
            val sorted = options.sortedWith(compareBy({ it.order }, { it.value }))
            return PropDef(
                key = key,
                label = label ?: throw TypeDefCodecError.MissingField("prop/$key/label"),
                valueType = valueType
                    ?: throw TypeDefCodecError.MissingField("prop/$key/value_type"),
                values = sorted,
                required = required,
                writer = writer ?: Writer.USER,
                uiHint = uiHint ?: UiHint.BODY,
                maxLen = maxLen,
                defaultValue = defaultValue,
            )
        }
    }

    private class ValueOptionBuilder {
        var label: String? = null
        var color: String? = null
        var terminal: Boolean = false
        var order: Int = 0
    }

    private fun checkIdentifier(kind: String, value: String) {
        if (!isValidIdentifier(value)) throw TypeDefCodecError.InvalidIdentifier(kind, value)
    }

    private fun expectText(key: String, value: Value): String =
        (value as? Value.Text)?.v
            ?: throw TypeDefCodecError.InvalidValue(key, "期望 Text")

    private fun expectBool(key: String, value: Value): Boolean =
        (value as? Value.Bool)?.v
            ?: throw TypeDefCodecError.InvalidValue(key, "期望 Bool")

    private fun expectU32(key: String, value: Value): Int {
        val n = (value as? Value.Num)?.v
            ?: throw TypeDefCodecError.InvalidValue(key, "期望 Num")
        if (n < 0 || n > 4294967295.0 || n != Math.floor(n)) {
            throw TypeDefCodecError.InvalidValue(key, "期望 u32")
        }
        return n.toInt()
    }

    private fun expectI32(key: String, value: Value): Int {
        val n = (value as? Value.Num)?.v
            ?: throw TypeDefCodecError.InvalidValue(key, "期望 Num")
        if (n < -2147483648.0 || n > 2147483647.0 || n != Math.floor(n)) {
            throw TypeDefCodecError.InvalidValue(key, "期望 i32")
        }
        return n.toInt()
    }

    private fun expectValueType(key: String, value: Value): ValueType {
        val s = expectText(key, value)
        return ValueType.fromLiteral(s)
            ?: throw TypeDefCodecError.InvalidValue(key, "未知的 value_type `$s`")
    }

    private fun expectWriter(key: String, value: Value): Writer {
        val s = expectText(key, value)
        return Writer.fromLiteral(s)
            ?: throw TypeDefCodecError.InvalidValue(key, "未知的 writer `$s`")
    }

    private fun expectUiHint(key: String, value: Value): UiHint {
        val s = expectText(key, value)
        return UiHint.fromLiteral(s)
            ?: throw TypeDefCodecError.InvalidValue(key, "未知的 ui_hint `$s`")
    }

    private fun expectDir(key: String, value: Value): Dir {
        val s = expectText(key, value)
        return Dir.fromLiteral(s)
            ?: throw TypeDefCodecError.InvalidValue(key, "未知的 dir `$s`")
    }
}

/**
 * 类型定义的自洽性校验 —— 对齐 core-model 的 `TypeDef::validate`。
 *
 * 校验项：属性 key 合法且不重复、枚举字面量合法且不重复、默认值符合属性类型、
 * `defaults` 引用的是已声明的属性。
 */
fun TypeDef.validate() {
    if (!TypeDefCodec.isValidIdentifier(typeId)) {
        throw TypeDefCodecError.InvalidIdentifier("类型 ID", typeId)
    }
    val seenProps = mutableSetOf<String>()
    for (prop in props) {
        if (!TypeDefCodec.isValidIdentifier(prop.key)) {
            throw TypeDefCodecError.InvalidIdentifier("属性 key", prop.key)
        }
        if (!seenProps.add(prop.key)) {
            throw TypeDefCodecError.DuplicateKey("prop/${prop.key}")
        }
        val seenLiterals = mutableSetOf<String>()
        for (option in prop.values) {
            if (!TypeDefCodec.isValidIdentifier(option.value)) {
                throw TypeDefCodecError.InvalidIdentifier("枚举字面量", option.value)
            }
            if (!seenLiterals.add(option.value)) {
                throw TypeDefCodecError.DuplicateKey("prop/${prop.key}/values/${option.value}")
            }
        }
        // 有枚举选项的属性，其值类型必须是 Enum
        if (prop.values.isNotEmpty() && prop.valueType != ValueType.ENUM) {
            throw TypeDefCodecError.InvalidValue(
                "prop/${prop.key}/value_type",
                "带枚举选项的属性其值类型必须是 Enum",
            )
        }
    }
    for ((key, value) in defaults) {
        val prop = prop(key) ?: throw TypeDefCodecError.InvalidValue(
            "default/$key",
            "默认值引用了未声明的属性",
        )
        if (!value.matchesType(prop.valueType)) {
            throw TypeDefCodecError.InvalidValue(
                "default/$key",
                "默认值类型与属性声明不一致",
            )
        }
    }
}

/** 值是否匹配声明的值类型。 */
fun Value.matchesType(type: ValueType): Boolean = when (type) {
    ValueType.TEXT -> this is Value.Text
    ValueType.NUM -> this is Value.Num
    ValueType.BOOL -> this is Value.Bool
    ValueType.DATE -> this is Value.Date
    ValueType.TAGS -> this is Value.Tags
    ValueType.REF -> this is Value.Ref
    ValueType.ENUM -> this is Value.Enum
}
