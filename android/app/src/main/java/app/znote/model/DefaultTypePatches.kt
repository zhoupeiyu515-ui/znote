package app.znote.model

/**
 * 出厂默认类型 `type:todo` 的**定点补丁规则** —— 纯函数（可 JVM 单测）。
 *
 * ## 为什么规则要独立于 `NoteStore`
 *
 * 类型定义是**数据**（D31）→ 存在库里 → 改了 [NoteStore.defaultTypeDef] 的代码，
 * **老库的 `type:todo` 不会自动更新**。补丁必须逐键、幂等、且不覆盖用户改动。
 * 这些规则若只写在 `NoteStore`（要 SQLite 才能跑）→ JVM 上断言不了；
 * 而「漏补一个键」的后果是**整个类型解码失败、从注册表消失**（`TypeDefCodec` 缺必填键即抛）。
 * 所以把规则抽成本函数：输入/输出都是**扁平条目列表**（`SPEC-core-model.md` §1.2.1），
 * `NoteStore` 只负责「算差异 → 一个事务里写进去」。
 *
 * ## 当前包含的补丁
 *
 * | 段 | 补丁 | 触发条件 |
 * |---|---|---|
 * | ① | `prop/title/{label,value_type,ui_hint,required,max_len}` | 缺哪个键补哪个（T-P0-25） |
 * | ② | `prop/body/ui_hint` `Title`→`Body` | 当前值仍是 `Title` |
 * | ③ | `prop/due/ui_hint` → `Row` | 当前值不是 `Row`（V2.26） |
 * | ④ | `prop/plan/…`、`prop/est/…`、`prop/prio/…`（含 values 扁平键） | 缺哪个键补哪个（T-P0-08） |
 * | ⑤ | `prop/source/…`（`value_type = Ref`） | 缺哪个键补哪个（T-P0-07） |
 *
 * ## 两条硬约束
 *
 * ① **幂等**：`apply(apply(x)) == apply(x)` —— 已是目标形态时**一个键都不动**；
 * ② **不覆盖用户改动**：④ 只补**缺失**的键；② 只在值仍等于出厂值时才改。
 *
 * ⚠️ 例外与既有实现一致：③ 的 `due` hint 是**无条件**拉回 `Row`（V2.26 的语义：
 *    `Chip` 对日期是错误语义，必须纠正）。当前「类型管理页」未做 → 用户**没有能力**
 *    改 `ui_hint` → 这条不会覆盖真实的用户改动。
 * ⚠️ 已知副作用（与 ① 相同）：用户若**删掉了**出厂属性（属性级墓碑），
 *    补丁会把它补回来 —— 出厂属性的删除目前不是受支持的用法。
 */
object DefaultTypePatches {

    /** 补丁后的完整条目列表（顺序：原有条目在前，补上的键追加在后）。 */
    fun apply(entries: List<Pair<String, Value>>): List<Pair<String, Value>> {
        val out = entries.toMutableList()
        val present = entries.mapTo(HashSet(entries.size)) { it.first }

        /** 缺失才补 —— 幂等 + 不覆盖用户改过的值。 */
        fun addIfMissing(key: String, value: Value) {
            if (present.add(key)) out += key to value
        }

        /** 键存在则原地改值（不改变条目顺序 → 幂等比较稳定）。 */
        fun replaceIfPresent(key: String, value: Value) {
            val i = out.indexOfFirst { it.first == key }
            if (i >= 0) out[i] = key to value
        }

        // ---- ① 补 `title` 属性（T-P0-25）----
        addIfMissing("prop/title/label", Value.Text("标题"))
        addIfMissing("prop/title/value_type", Value.Text(ValueType.TEXT.literal))
        addIfMissing("prop/title/ui_hint", Value.Text(UiHint.TITLE.literal))
        addIfMissing("prop/title/required", Value.Bool(false))
        addIfMissing("prop/title/max_len", Value.Num(8192.0))

        // ---- ② `body` 的 `ui_hint`：Title → Body（只纠正「仍是出厂值」的情况）----
        val bodyHintKey = "prop/body/ui_hint"
        if (out.firstOrNull { it.first == bodyHintKey }?.second == Value.Text(UiHint.TITLE.literal)) {
            replaceIfPresent(bodyHintKey, Value.Text(UiHint.BODY.literal))
        }

        // ---- ③ `due` 的 `ui_hint` → Row（V2.26，无条件纠正）----
        val dueHintKey = "prop/due/ui_hint"
        val dueHint = out.firstOrNull { it.first == dueHintKey }?.second
        if (dueHint != null && dueHint != Value.Text(UiHint.ROW.literal)) {
            replaceIfPresent(dueHintKey, Value.Text(UiHint.ROW.literal))
        }

        // ---- ④ `plan` / `est` / `prio`（T-P0-08）----
        // ⚠️ 键值**由 [PlanProps] 编码得出**，与新建库（`defaultTypeDef`）同源
        //    → 老库补出来的属性与新库写出来的逐键一致。
        for ((key, value) in planPropEntries()) {
            addIfMissing(key, value)
        }

        // ---- ⑤ `source`（T-P0-07 · 可持有 `Ref` 的属性）----
        // ⚠️ 键值**由 [SourceProps] 编码得出**，与新建库（`defaultTypeDef`）同源
        //    → 老库补出来的 `source` 与新库写出来的**逐键一致**。
        //    「反向链接」的数据基础：没有 `Ref` 属性就**没有任何东西能指向别人**。
        for ((key, value) in sourcePropEntries()) {
            addIfMissing(key, value)
        }

        return out
    }

    /** `plan` / `est` / `prio` 的扁平条目（含 Enum 的 `values/<字面量>/…`）。 */
    private fun planPropEntries(): List<Pair<String, Value>> =
        PlanProps.all.flatMap { TypeDefCodec.encodeProp(it) }

    /** `source` 的扁平条目（`Ref` 属性，无枚举取值）。 */
    private fun sourcePropEntries(): List<Pair<String, Value>> =
        SourceProps.all.flatMap { TypeDefCodec.encodeProp(it) }
}
