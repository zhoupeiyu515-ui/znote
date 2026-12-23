package app.znote.model

/**
 * 属性定义的**编辑规则**（设计稿 15 · 属性编辑弹层）—— 纯函数 → JVM 单测。
 *
 * 覆盖两件事（改名已有 `NoteStore.renameTypeProp`，删除已有 `removeTypeProp`）：
 *
 * 1. 改**值类型**（[withValueType]）—— 顺带处理两处必须同步的东西：
 *    - `values`：改成非 Enum 时清空（`TypeDef.validate` 要求「带枚举选项的属性值类型必须是 Enum」）；
 *    - `defaults[propKey]`：与新类型不匹配就去掉（validate 会拒绝「默认值类型与属性声明不一致」）。
 * 2. 改**枚举选项**（[withEnumOptions]）—— 按 label 匹配保留旧选项的字面量
 *    （条目里存的 `Value.Enum("done")` 之类不能变），新选项分配新的 `vN`。
 *
 * ⚠️ 这些函数只改**定义**；条目里已有的属性值不迁移（UI 需要明说）。
 */
object PropEditing {

    /** 逗号（中英文）分隔 → 标签列表（去空、去重，保持输入顺序）。 */
    fun parseLabels(text: String): List<String> =
        text.split(',', '，').map { it.trim() }.filter { it.isNotEmpty() }.distinct()

    /** 现有选项按 [ValueOption.label] 对齐到新标签表：同 label 保留原字面量，新 label 分配 `vN`。 */
    fun mergeEnumOptions(existing: List<ValueOption>, labels: List<String>): List<ValueOption> {
        val used = existing.map { it.value }.toMutableSet()
        var next = (existing.mapNotNull { it.value.removePrefix("v").toIntOrNull() }.maxOrNull() ?: 0) + 1
        return labels.mapIndexed { i, label ->
            val matched = existing.firstOrNull { it.label == label }
            if (matched != null) {
                matched.copy(order = i)
            } else {
                while (!used.add("v$next")) next += 1
                val value = "v$next"
                next += 1
                ValueOption(value = value, label = label, color = null, terminal = false, order = i)
            }
        }
    }

    /** 改值类型 —— 返回新 `TypeDef`；属性不存在 / 类型没变 → `null`。 */
    fun withValueType(def: TypeDef, propKey: String, newType: ValueType): TypeDef? {
        val prop = def.props.firstOrNull { it.key == propKey } ?: return null
        if (prop.valueType == newType) return null
        val nextValues = if (newType == ValueType.ENUM) prop.values else emptyList()
        val nextProp = prop.copy(
            valueType = newType,
            values = nextValues,
            defaultValue = prop.defaultValue?.takeIf { it.matchesType(newType) },
        )
        val nextDefaults = def.defaults.toMutableMap().apply {
            val d = def.defaults[propKey]
            if (d != null && !d.matchesType(newType)) remove(propKey)
        }
        return def.copy(
            props = def.props.map { if (it.key == propKey) nextProp else it },
            defaults = nextDefaults,
        )
    }

    /** 改枚举选项（仅 ENUM 属性）——返回新 `TypeDef`；属性不存在 / 不是 ENUM / 没有选项 → `null`。 */
    fun withEnumOptions(def: TypeDef, propKey: String, labels: List<String>): TypeDef? {
        val prop = def.props.firstOrNull { it.key == propKey } ?: return null
        if (prop.valueType != ValueType.ENUM || labels.isEmpty()) return null
        val next = prop.copy(values = mergeEnumOptions(prop.values, labels))
        return def.copy(props = def.props.map { if (it.key == propKey) next else it })
    }
}
