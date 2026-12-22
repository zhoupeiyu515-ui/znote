package app.znote.data

import android.content.ContentValues
import android.database.Cursor
import app.znote.model.DefaultTypePatches
import app.znote.model.Dir
import app.znote.model.PlanItem
import app.znote.model.PropDef
import app.znote.model.SortSpec
import app.znote.model.TypeDef
import app.znote.model.TypeDefCodec
import app.znote.model.TypeDraft
import app.znote.model.Value
import app.znote.model.ValueCodec
import app.znote.model.ValueType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import uniffi.znote_core_bridge.remainingVisibilityDays

/**
 * **谁引用了我** —— 引用了 `targetId` 的条目 —— **T-P0-07**。
 *
 * ## 判定规则（不硬编码属性名）
 *
 * ① **哪些属性算引用** → 由**类型定义**决定：任何 `value_type == Ref` 的属性
 *    （[app.znote.model.Refs.refPropKeys]）。出厂的 `"source"` 只是其中一个；
 *    自定义类型的任意 `Ref` 属性同样算数（D31「类型即数据」）。
 * ② **值的类型怎么判** → **按值的 JSON `t` 字段**（`{"t":"Ref","v":[...]}`）。
 *    一个 `Text` 值哪怕内容与块 id 一模一样，**不算引用**；
 *    反过来，声明为 `Ref` 的属性若被写成 `Text`，**也不算引用**。
 *    判定规则在 [app.znote.model.Refs]（纯函数 → 可 JVM 单测）。
 *
 * ## 为什么不用 JSON1
 *
 * `json_extract` 在 SQLite 3.38.0 之前是**编译期可选扩展**，AOSP 是否编译取决于分支
 * —— **不能靠推算**（V2.4 的教训）。一旦不可用，`json_extract` 会抛
 * `SQLiteException: no such function` → **整个关联区崩掉**。
 * 因此这里**在 SQL 层不做类型判定**：SQL 只负责捞出「候选块 + 这些 `Ref` 属性的原始值」，
 * 类型判定交给 Kotlin 侧按 `t` 字段做（[app.znote.model.Refs.isRefJson]）。
 *
 * ## 避免 N+1
 *
 * ① 候选块**一次查完**（不是逐块查）；
 * ② 这些块的 `Ref` 属性**一次批量取**（[propertiesOf]）；
 * ③ 命中的引用方**一次批量取摘要**（[summariesOf]）。
 *
 * @param targetId 被引用的条目 id。
 * @param limit 最多返回几条（列表视图需要截断）。
 * @return 引用了 `targetId` 的条目摘要（按 `updated_at` 倒序）。
 */
internal fun NoteStore.referrersOf(targetId: String, limit: Int = 50): List<BlockSummary> {
    if (targetId.isEmpty()) return emptyList()

    // ---- ① 哪些属性可能是 `Ref`（由类型定义决定，不硬编码属性名）----
    val refKeys = app.znote.model.Refs.refPropKeys(types.values)
    if (refKeys.isEmpty()) return emptyList()

    // ---- ② 一次查完「候选块 + 它们的 `Ref` 属性原始值」----
    // ⚠️ SQL 只按**属性名**预筛（那是类型定义给出的键集合，不是业务硬编码）；
    //    值的类型判定在 Kotlin 侧做（见上面的说明）。
    val keyFilter = refKeys.joinToString(",", prefix = "(", postfix = ")") { "'$it'" }
    val candidates = mutableListOf<Pair<String, String>>()   // blockId → 原始 JSON
    writable.rawQuery(
        """
        SELECT p.block_id, p.value FROM ${ZNoteDb.TABLE_PROPERTIES} p
        JOIN ${ZNoteDb.TABLE_BLOCKS} b ON b.id = p.block_id AND b.deleted = 0
        WHERE p.deleted = 0 AND p.key IN $keyFilter
        """.trimIndent(),
        null,
    ).use { c ->
        while (c.moveToNext()) {
            candidates += c.getString(0) to c.getString(1)
        }
    }
    if (candidates.isEmpty()) return emptyList()

    // ---- ③ 按值的 `t` 字段判类型 + 判是否引用了目标 ----
    val referrerIds = LinkedHashSet<String>()
    for ((blockId, json) in candidates) {
        if (blockId == targetId) continue   // 自引用不算
        // ⚠️ **一次解码判两件事**（是不是 `Ref` 值 + 是否含目标）——
        //    解两次 = 每行候选白解一遍。
        if (app.znote.model.Refs.jsonReferences(json, targetId)) {
            referrerIds += blockId
        }
    }
    if (referrerIds.isEmpty()) return emptyList()

    // ---- ④ 一次批量取摘要 ----
    return summariesOf(referrerIds.toList()).take(limit)
}

/**
 * 解析某条目上的**引用目标** —— **实时解析**，不存标题快照。
 *
 * ## 为什么不存快照
 *
 * `SPEC-editor.md` §3.6.3 硬规则①：快照会与源标题分叉（改了标题，任务侧还显示旧名），
 * 且快照是**纯 UI 派生数据**却要进同步载荷却不参与仲裁 → 一律**实时解析**。
 *
 * ## 解析规则
 *
 * - **逐个 `Ref` 属性**解析 → `属性 key → 目标列表`（每个属性各管各的，
 *   不合并 —— 否则界面分不清「这一行的来源」是哪个属性的）；
 * - 目标**存活** → 取它的**当前**标题（走 [Titles.fallback] 回落，与别处一致）；
 * - 目标**已删** → `alive = false`，界面显示「来源已删除」
 *   （`SPEC-editor.md` §3.6.2 操作④）。
 *
 * ## 避免 N+1
 *
 * 本条目的 `Ref` 属性**一次批量取**；所有目标的存活状态与标题**一次批量取**。
 *
 * @param blockId 持有引用的条目 id。
 * @return `属性 key → 目标列表`（没有引用的属性不在结果里）。
 */
internal fun NoteStore.resolveRefsOf(blockId: String): Map<String, List<app.znote.model.Refs.RefTarget>> {
    val refKeys = app.znote.model.Refs.refPropKeys(types.values)
    if (refKeys.isEmpty()) return emptyMap()

    // ---- ① 一次取齐本条目的 `Ref` 属性 ----
    val perProp = LinkedHashMap<String, LinkedHashSet<String>>()
    val props = propertiesOf(listOf(blockId), refKeys)
    props[blockId]?.forEach { (key, value) ->
        if (!app.znote.model.Refs.isRefValue(value)) return@forEach
        perProp.getOrPut(key) { LinkedHashSet() } += app.znote.model.Refs.refTargets(value)
    }
    if (perProp.isEmpty()) return emptyMap()

    // ---- ② 一次批量取全部目标的存活状态与当前标题 ----
    val allIds = perProp.values.flatten().distinct()
    val alive = HashSet<String>(allIds.size)
    val titles = HashMap<String, String>(allIds.size)
    allIds.chunked(500).forEach { chunk ->
        val placeholders = chunk.joinToString(",") { "?" }
        writable.rawQuery(
            "SELECT b.id, p.value FROM ${ZNoteDb.TABLE_BLOCKS} b " +
                "LEFT JOIN ${ZNoteDb.TABLE_PROPERTIES} p ON p.block_id = b.id AND p.key = 'title' AND p.deleted = 0 " +
                "WHERE b.id IN ($placeholders) AND b.deleted = 0",
            chunk.toTypedArray(),
        ).use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0)
                alive += id
                // ⚠️ LEFT JOIN 下 `p.value` 可能为 NULL（目标没有 `title` 属性）→ 空串。
                val raw = c.getString(1) ?: ""
                titles[id] = if (raw.isEmpty()) {
                    ""
                } else {
                    runCatching { ValueCodec.decode(raw) }
                        .getOrNull()
                        ?.let { ValueCodec.asText(it) }
                        .orEmpty()
                }
            }
        }
    }
    // ⚠️ 正文用于标题回落（老数据没有 `title` 属性）—— 一次批量取。
    val bodies = propertiesOf(allIds, listOf("body"))
    return perProp.mapValues { (_, ids) ->
        ids.sorted().map { id ->
            val body = (bodies[id]?.get("body") as? Value.Text)?.v.orEmpty()
            app.znote.model.Refs.RefTarget(
                blockId = id,
                title = app.znote.model.Titles.fallback(titles[id], body),
                alive = alive.contains(id),
            )
        }
    }
}

/**
 * 批量取多个块的属性**原值**（不解码成文本）→ `blockId → (key → Value)`。
 *
 * ## 与 `queryBlocks` 的两处差别
 *
 * ① **不转文本**：`queryBlocks` 用 `ValueCodec.asText` 只要 `body`/`status`/`title`；
 *    今日屏还要 `est`（Num）/`prio`（Enum）/`due`（Date）→ 必须保留类型信息，
 *    否则 `90` 会变成字符串、无法按分钟格式化。
 * ② **键集合由调用方给定**：不同查询要的字段不同，一次只取需要的（少查就不慢）。
 *
 * ⚠️ 解码失败**跳过该属性**（与 `propertyText` 同一条纪律：脏数据不能让整屏崩）。
 * ⚠️ `IN` 的参数个数有上限（`SQLITE_MAX_VARIABLE_NUMBER`）→ 按 500 分批（同 `queryBlocks`）。
 */
internal fun NoteStore.propertiesOf(
    ids: List<String>,
    keys: Collection<String>,
): Map<String, Map<String, Value>> {
    if (ids.isEmpty() || keys.isEmpty()) return emptyMap()
    val out = HashMap<String, MutableMap<String, Value>>(ids.size)
    // ⚠️ 键来自代码常量（不是用户输入）→ 拼接安全，且不能参数化（`IN` 的列值只能拼字面量）
    val keyFilter = keys.joinToString(",", prefix = "(", postfix = ")") { "'$it'" }
    ids.chunked(500).forEach { chunk ->
        val placeholders = chunk.joinToString(",") { "?" }
        writable.rawQuery(
            "SELECT block_id, key, value FROM ${ZNoteDb.TABLE_PROPERTIES} " +
                "WHERE block_id IN ($placeholders) AND key IN $keyFilter AND deleted = 0",
            chunk.toTypedArray(),
        ).use { c ->
            while (c.moveToNext()) {
                val v = runCatching { ValueCodec.decode(c.getString(2)) }.getOrNull() ?: continue
                out.getOrPut(c.getString(0)) { HashMap(keys.size) }[c.getString(1)] = v
            }
        }
    }
    return out
}
