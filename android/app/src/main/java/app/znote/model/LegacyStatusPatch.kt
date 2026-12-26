package app.znote.model

/**
 * 「历史遗留的孤儿 `status` 属性」的判定 —— **纯函数**（V2.124 · 可 JVM 单测）。
 *
 * ## 背景
 *
 * V2.123 让待整理点「笔记」**不再给 `note` 块写 `status`**（`note` 类型只声明
 * `title` / `body`，没有 `status`）→ 新产生的 note 块是干净的。
 * 但**旧版本已经写下的** note 块（`type_id = 'note'` 且仍带存活的 `status` 属性）
 * 是历史残留 —— owner 决定加一次**幂等补丁**清掉它们。
 *
 * ## 判定只说一件事
 *
 * 「这个类型**声明**了 `status` 吗？」
 * - **声明了**（`todo` 等）→ 不动（那是正经属性）；
 * - **没声明**（`note` / 自建的无状态类型）→ 删掉那块上存活的 `status`（属性级墓碑）；
 * - **类型定义不存在**（已删类型）→ **不碰** —— 无从判断它当年有没有声明过，
 *   而且类型是可恢复的（`restoreType`），删了就找不回来了。
 *
 * 判定的输入是「带存活 `status` 属性的块」，由数据层用一条 SQL 捞出来（`NoteStore`）。
 */
object LegacyStatusPatch {

    /**
     * 该删掉 `status` 属性的块 id（顺序 = 入参顺序）。
     *
     * @param candidates 带**存活** `status` 属性的块：`(blockId, typeId)`
     * @param declaresStatus `typeId → 该类型是否声明 status`；**`null` = 类型定义不存在**（不碰）
     */
    fun blocksToPrune(
        candidates: List<Pair<String, String>>,
        declaresStatus: (String) -> Boolean?,
    ): List<String> = candidates.mapNotNull { (blockId, typeId) ->
        if (declaresStatus(typeId) == false) blockId else null
    }
}
