package app.znote.model

/**
 * 「计划」页签状态点（终态 ↔ 非终态）的切换判定 —— **纯函数，可 JVM 单测**。
 *
 * 从 `ui/HomeScreen.kt` 的 `toggleStatus` 抽出（2026-12-22 · 审计 A2）：
 * 规则本体放 model 层，UI 只负责读库 + 写库 + 兜底文案。
 *
 * ## 判定规则
 *
 * - **方向**：当前状态在该类型里是不是终态（`ValueOption.terminal`）。
 *   当前字面量不在该类型选项里（脏数据 / 手动改过的库）时，退回全类型并集
 *   [unionTerminal]（与 `NoteStore.terminalStatusLiterals()` 同一份语义）。
 * - **恢复**：优先 `open`（进行中）—— 原型 `planToggle` 是 `b.status = "open"`；
 *   该类型没有 `open` 时才取第一个非终态。**不能**直接取第一个非终态：
 *   出厂选项顺序是 `inbox → open → done` → 会掉回待整理。
 * - **完成**：该类型自己的第一个 `terminal` 选项。
 * - 没有合法目标 → `target = null`（调用方不写库、给提示）。
 */
object PlanStatus {

    /** 恢复时优先写回的字面量（界面上的「进行中」）。 */
    const val REOPEN_PREFERRED = "open"

    /** 一次切换的判定结果。 */
    data class Decision(
        /** 切换前是否终态（决定兜底提示文案；`target == null` 时也用）。 */
        val wasTerminal: Boolean,
        /** 要写入的 status 字面量；`null` = 该类型没有可落的状态。 */
        val target: String?,
    )

    /**
     * @param status 条目当前的 status 字面量（`null` = 没有 status 属性）
     * @param options 条目**自己类型**的 status 选项（`PropDef.values`）
     * @param unionTerminal 所有类型的终态字面量并集（只在 [status] 不在 [options] 里时兜底）
     */
    fun decide(
        status: String?,
        options: List<ValueOption>,
        unionTerminal: Set<String> = emptySet(),
    ): Decision {
        val current = options.firstOrNull { it.value == status }
        val wasTerminal = current?.terminal ?: (status != null && status in unionTerminal)
        val target = if (wasTerminal) {
            options.firstOrNull { it.value == REOPEN_PREFERRED && !it.terminal }?.value
                ?: options.firstOrNull { !it.terminal }?.value
        } else {
            options.firstOrNull { it.terminal }?.value
        }
        return Decision(wasTerminal, target)
    }
}
