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

internal fun NoteStore.listRecent(limit: Int = 50): List<BlockSummary> = queryBlocks(
    // ⚠️ **必须 SELECT 三列**（id / type_id / updated_at）—— `queryBlocks` 靠它们装配摘要。
    // ⚠️ **排除 `type_def` 行**：类型定义也存 `blocks` 表（`type_id = "type_def"`）——
    //    不过滤的话它会被当成一条「（无内容）」的条目出现在时间线里（实测确认）。
    "SELECT b.id, b.type_id, b.updated_at FROM ${ZNoteDb.TABLE_BLOCKS} b " +
        "WHERE b.deleted = 0 AND b.type_id != ? ORDER BY b.updated_at DESC LIMIT ?",
    arrayOf(NoteStore.TYPE_DEF_TYPE_ID, limit.toString()),
)

internal fun NoteStore.listByStatus(status: String, limit: Int = 50): List<BlockSummary> = queryBlocks(
    // ⚠️ **不依赖 JSON1**。
    //    JSON1 在 SQLite 3.38.0 之前是**编译期可选扩展**，AOSP 是否编译取决于分支 ——
    //    **不能靠推算**（V2.4 的教训）。一旦不可用，`json_extract` 会抛
    //    `SQLiteException: no such function: json_extract` → **「收集箱」视图直接崩溃**。
    //    改用对 JSON 编码的**精确 LIKE 匹配**：`{"t":"Enum","v":"inbox"}` 命中 '%"v":"inbox"%'。
    //    枚举字面量受 `[A-Za-z0-9_-]+` 约束（`SPEC-core-model.md` §1.2.1）→ 不含引号/通配符 → 匹配精确。
    // ⚠️ **必须 SELECT 三列**（id / type_id / updated_at）—— `queryBlocks` 靠它们装配摘要。
    """
    SELECT b.id, b.type_id, b.updated_at FROM ${ZNoteDb.TABLE_BLOCKS} b
    JOIN ${ZNoteDb.TABLE_PROPERTIES} p ON p.block_id = b.id AND p.key = 'status' AND p.deleted = 0
    WHERE b.deleted = 0 AND p.value LIKE ?
    ORDER BY b.updated_at DESC LIMIT ?
    """.trimIndent(),
    arrayOf("%\"v\":\"$status\"%", limit.toString()),
)

/**
 * 待整理（S29）—— `status = inbox` 的块，**按捕获时间倒序**。
 *
 * ⚠️ 与 [listByStatus] 的唯一区别是**排序键**：待整理按 `created_at`（捕获时间）
 *    而不是 `updated_at`。规格 `SPEC-screens.md` S29 关键规则 ① 要求
 *    「按捕获时间倒序」—— 因为「刚记的」比「刚改过的」更符合「待处理」的直觉。
 */
internal fun NoteStore.listInbox(limit: Int = 200): List<BlockSummary> = queryBlocks(
    """
    SELECT b.id, b.type_id, b.updated_at FROM ${ZNoteDb.TABLE_BLOCKS} b
    JOIN ${ZNoteDb.TABLE_PROPERTIES} p ON p.block_id = b.id AND p.key = 'status' AND p.deleted = 0
    WHERE b.deleted = 0 AND p.value LIKE ?
    ORDER BY b.created_at DESC LIMIT ?
    """.trimIndent(),
    arrayOf("%\"v\":\"inbox\"%", limit.toString()),
)

internal fun NoteStore.listByType(typeId: String, limit: Int = 100): List<BlockSummary> = queryBlocks(
    "SELECT id, type_id, updated_at FROM ${ZNoteDb.TABLE_BLOCKS} " +
        "WHERE type_id = ? AND deleted = 0 ORDER BY updated_at DESC LIMIT ?",
    arrayOf(typeId, limit.toString()),
)

/**
 * 今日屏「今日」页签的计划项 —— `plan` 属性为 `true` 的块 —— **T-P0-08**。
 *
 * ## 为什么单独一条查询
 *
 * 需要的字段是 `title / body / status / due / est / prio` 六件套
 * （[app.znote.data.BlockSummary] 只有前三件的一半），且这六件是**EAV 属性**不是表列
 * （`CLAUDE.md` §1.3.8）→ 只能按块 id 批量取属性再装配。
 *
 * ## 排序
 *
 * 这里给的是**库侧默认顺序**（`updated_at DESC`，与其他列表查询一致）；
 * 「今日」页签的最终顺序由本地顺序表决定 → 调用方用
 * [app.znote.model.PlanText.order] 再排一次（纯函数，可单测）。
 *
 * ⚠️ **不过滤终态**：今日页签要显示已完成项（带删除线 + 降透明度，原型
 *    `index.html:2521-2539` 的 `planCard`）→ 过滤会把用户刚划掉的项直接藏起来，
 *    用户看不到「我刚才完成了什么」。
 * ⚠️ **不限定 `type:todo`**：`plan` 是属性，谁挂上谁就进今日页；
 *    硬编码类型 id 会让「自定义类型也能进计划」在将来失效。
 */
internal fun NoteStore.listPlanItems(): List<PlanItem> {
    val meta = mutableListOf<Triple<String, String, Long>>()
    writable.rawQuery(
        // ⚠️ 与 [listByStatus] 同理：**不依赖 JSON1**（AOSP 的 SQLite 是否带
        //    json_extract 不能靠推算），改用对 JSON 编码的精确 LIKE 匹配。
        //    `Value.Bool(true)` 编码为 `{"t":"Bool","v":true}` → 匹配 '%"v":true%'。
        """
        SELECT b.id, b.type_id, b.updated_at FROM ${ZNoteDb.TABLE_BLOCKS} b
        JOIN ${ZNoteDb.TABLE_PROPERTIES} p ON p.block_id = b.id AND p.key = 'plan' AND p.deleted = 0
        WHERE b.deleted = 0 AND p.value LIKE ?
        ORDER BY b.updated_at DESC
        """.trimIndent(),
        arrayOf("%\"v\":true%"),
    ).use { c ->
        while (c.moveToNext()) {
            meta += Triple(c.getString(0), c.getString(1), c.getLong(2))
        }
    }
    if (meta.isEmpty()) return emptyList()

    val props = propertiesOf(meta.map { it.first }, NoteStore.PLAN_ITEM_KEYS)
    return meta.map { (id, _, updatedAt) ->
        val p = props[id]
        val body = (p?.get("body") as? Value.Text)?.v.orEmpty()
        PlanItem(
            id = id,
            // ⚠️ 标题回落与 `detail` 同一条规则（T-P0-25）——
            //    否则同一块在列表与详情页显示两个不同的标题。
            title = app.znote.model.Titles.fallback((p?.get("title") as? Value.Text)?.v, body),
            body = body,
            status = (p?.get("status") as? Value.Enum)?.v,
            due = (p?.get("due") as? Value.Date)?.v?.takeIf { it.isNotBlank() },
            estMin = (p?.get("est") as? Value.Num)?.v?.toInt(),
            prio = (p?.get("prio") as? Value.Enum)?.v,
            updatedAt = updatedAt,
        )
    }
}

/**
 * 队列页签的「到期」分组 —— `due` 非空且状态**不是终态** —— **T-P0-08**。
 *
 * ## 终态**从 `type_def` 推导**，不硬编码 `"done"`
 *
 * 「哪些状态算终态」是类型定义的一部分（`ValueOption.terminal`，`SPEC-core-model.md` §1.2）。
 * 写死 `"done"` 的后果：用户自定义类型里把「已归档」等状态标成 terminal 时，
 * 那些块会**继续出现在到期列表里** —— 而这正是「类型即数据」（D31）要消灭的那类硬编码。
 *
 * ⚠️ 终态集合取**所有已注册类型的并集**（查询不 JOIN 类型，无法逐块挑表）——
 *    字面量都是全局语义（`done` / `archived` …），并集是安全的超集。
 *    块没有 `status` 属性时**保留**（它没被标成终态）。
 *
 * ## 排序
 *
 * 按 `due` **升序**（越早越靠前）：`Value.Date` 编码为 `{"t":"Date","v":"<ISO8601>"}`，
 * 前缀恒定 → 对 `p.value` 排序等价于按日期排序。
 *
 * @param limit 上限 —— 队列页只展示前几条，默认 100 足够（超出说明用户该去「全部」页）。
 */
internal fun NoteStore.listDueOpen(limit: Int = 100): List<BlockSummary> {
    val terminal = terminalStatusLiterals()
    // ⚠️ 终态过滤用**参数化 LIKE**（字面量受 `[A-Za-z0-9_-]+` 约束 → 不含引号/通配符）；
    //    不用 `json_extract`，理由同 [listByStatus]。
    val terminalFilter = terminal.joinToString("") {
        " AND NOT EXISTS (" +
            "SELECT 1 FROM ${ZNoteDb.TABLE_PROPERTIES} s " +
            "WHERE s.block_id = b.id AND s.key = 'status' AND s.deleted = 0 AND s.value LIKE ?)"
    }
    val args = mutableListOf(
        "%\"t\":\"Date\"%",   // `due` 是 Date 而非别的类型
        "%\"v\":\"\"%",       // 排除空串日期（`{"t":"Date","v":""}`）
    )
    terminal.forEach { args += "%\"v\":\"$it\"%" }
    args += limit.toString()

    return queryBlocks(
        """
        SELECT b.id, b.type_id, b.updated_at FROM ${ZNoteDb.TABLE_BLOCKS} b
        JOIN ${ZNoteDb.TABLE_PROPERTIES} p ON p.block_id = b.id AND p.key = 'due' AND p.deleted = 0
        WHERE b.deleted = 0 AND p.value LIKE ? AND p.value NOT LIKE ?$terminalFilter
        ORDER BY p.value ASC LIMIT ?
        """.trimIndent(),
        args.toTypedArray(),
    )
}

/**
 * 所有已注册类型的 `status` 属性里 `terminal = true` 的字面量。
 *
 * ⚠️ 类型定义里没有 `status` 属性 → 该类型不贡献任何终态（它的块永远算「未完成」）。
 *
 * ⚠️ **公开**（T-P0-08 的 HomeScreen 要用）：今日屏的状态点要做「终态 ↔ 非终态」切换，
 *    判断「现在是不是终态」必须按 `type_def` 推导 —— 在 UI 里写 `== "done"` 会
 *    让自定义类型的新终态失效（D31「类型即数据」）。
 */
internal fun NoteStore.terminalStatusLiterals(): Set<String> =
    types.values.flatMap { def ->
        def.prop("status")?.values?.filter { it.terminal }?.map { it.value }.orEmpty()
    }.toSet()

/**
 * 「到期日 ≤ [today]（本地日历日）且非终态」的条目数 —— **S15 提醒通知用**（2026-12-22 · B1）。
 *
 * ⚠️ 必须取**全部**候选：原来 `ReminderReceiver` 直接调 `listDueOpen()`（默认 limit=100）→
 *    超过 100 条到期只数到 100，通知永远写「有 100 项」。这里 `limit = Int.MAX_VALUE`
 *    再在日期上过滤（日期是 ISO8601 UTC 字符串，和本地日的比较只能在 Kotlin 里做）。
 */
internal fun NoteStore.countDueOnOrBefore(today: java.time.LocalDate): Int {
    val due = listDueOpen(limit = Int.MAX_VALUE)
    if (due.isEmpty()) return 0
    val dueDates = dueDatesOf(due.map { it.id })
    return due.count { item ->
        val date = dueDates[item.id]?.let { app.znote.model.Dates.toLocalDate(it) }
        date != null && !date.isAfter(today)
    }
}

internal fun NoteStore.detail(blockId: String): BlockDetail? {
    writable.rawQuery(
        "SELECT id, type_id, created_at, updated_at FROM ${ZNoteDb.TABLE_BLOCKS} WHERE id = ? AND deleted = 0",
        arrayOf(blockId),
    ).use { c ->
        if (!c.moveToFirst()) return null
        val id = c.getString(0)
        val typeId = c.getString(1)
        val createdAt = c.getLong(2)
        val updatedAt = c.getLong(3)
        val body = propertyText(blockId, "body").orEmpty()
        return BlockDetail(
            id = id,
            typeId = typeId,
            body = body,
            status = propertyText(blockId, "status"),
            tags = propertyTags(blockId, "tags"),
            due = propertyText(blockId, "due"),
            createdAt = createdAt,
            updatedAt = updatedAt,
            // ⚠️ **标题回落**（T-P0-25）：`title` 属性不存在（旧数据）→ 用正文首行顶上。
            //    回落只在**读取侧**发生 → 不回写库里（不制造写放大，也不覆盖用户的空标题）。
            title = app.znote.model.Titles.fallback(propertyText(blockId, "title"), body),
        )
    }
}

internal fun NoteStore.count(): Int = writable.rawQuery(
    "SELECT COUNT(*) FROM ${ZNoteDb.TABLE_BLOCKS} WHERE deleted = 0 AND type_id != ?",
    arrayOf(NoteStore.TYPE_DEF_TYPE_ID),
).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

/**
 * 某类型下的条目数（排除墓碑）。
 *
 * 「类型」页显示计数用 —— 不能用 `listByType(...).size`：那条查询有 `LIMIT`，
 * 超过上限后计数就停在 LIMIT 上，是**错的数字**。
 */
internal fun NoteStore.countByType(typeId: String): Int = writable.rawQuery(
    "SELECT COUNT(*) FROM ${ZNoteDb.TABLE_BLOCKS} WHERE deleted = 0 AND type_id = ?",
    arrayOf(typeId),
).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

/**
 * 某状态下的条目数（排除墓碑）。
 *
 * ## 为什么单独存在
 *
 * 计数**不能**用 `listByStatus(...).size`：那条查询有 `LIMIT`（默认 50），
 * 超过上限后计数就停在 LIMIT 上，是**错的数字**；而且它会把整个列表
 * 拉进内存只为取一个整数（列表查询是 N+1，见 [queryBlocks]）。
 *
 * ## 匹配语义必须与 [listByStatus] 完全一致
 *
 * 两条查询用**同一套 LIKE 匹配**（`%"v":"<status>"%`），而不是 JSON1 的
 * `json_extract` —— 理由见 [listByStatus]：AOSP 的 SQLite 是否带 JSON1
 * 不能靠推算，不可用时 `json_extract` 会直接抛异常。
 *
 * ⚠️ **匹配条件必须逐字对齐 [listByStatus]**：块级墓碑 + 属性级墓碑都要排除，
 *    否则这里数出来的比列表里看到的多 → 角标数字与列表对不上。
 */
internal fun NoteStore.countByStatus(status: String): Int = writable.rawQuery(
    """
    SELECT COUNT(*) FROM ${ZNoteDb.TABLE_BLOCKS} b
    JOIN ${ZNoteDb.TABLE_PROPERTIES} p ON p.block_id = b.id AND p.key = 'status' AND p.deleted = 0
    WHERE b.deleted = 0 AND p.value LIKE ?
    """.trimIndent(),
    arrayOf("%\"v\":\"$status\"%"),
).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

// ---------------------------------------------------------------- 检索

/**
 * 最近使用过的标签 —— `Tags` 输入器的下拉建议来源（`SPEC-editor.md` §3.3，最近 20 个）。
 * 只取**词元**，不含任何正文。
 */
internal fun NoteStore.recentTags(limit: Int = 20): List<String> {
    val out = linkedSetOf<String>()
    writable.rawQuery(
        // ⚠️ **必须排除属性级墓碑** —— 已清除的标签不该再出现在建议里
        "SELECT value FROM ${ZNoteDb.TABLE_PROPERTIES} WHERE key = 'tags' AND deleted = 0 ORDER BY ts DESC LIMIT 200",
        null,
    ).use { c ->
        while (c.moveToNext() && out.size < limit) {
            val v = runCatching { ValueCodec.decode(c.getString(0)) }.getOrNull() ?: continue
            val tags = v as? Value.Tags ?: continue
            tags.v.forEach { out += it }
        }
    }
    return out.toList()
}

// ---------------------------------------------------------------- 统计

/** 记录一条统计（**不含正文**）。 */
internal fun NoteStore.recordStat(typeId: String, source: String, action: String, ts: Long = System.currentTimeMillis()) {
    // ⚠️ **按本地时区切分「日」** —— 用 UTC 会让中国大陆凌晨 0–8 点的捕获被算进「昨天」，
    //    直接污染 A1（日均有效捕获 ≥8 条）这个**生死判据**的数据源。
    val day = java.time.Instant.ofEpochMilli(ts)
        .atZone(java.time.ZoneId.systemDefault())
        .toLocalDate()
        .toString()
    writable.insert(
        ZNoteDb.TABLE_STATS, null,
        ContentValues().apply {
            put("day", day)
            put("ts", ts)
            put("type_id", typeId)
            put("source", source)
            put("action", action)
        },
    )
}

/**
 * 今日捕获条数（**按条目口径** · V2.124）。
 *
 * ⚠️ **V2.124 改口径**：原来是 `stats` 表 `action='capture' AND day=today` 的**事件数** ——
 *    **不含导入的条目**（导入只写块、不写 stats）→ 用户导 2 条后四宫格写「今日捕获 5」
 *    而「全部」是 7 条：同一屏上两个数字对不上（2026-12-24 走查 · 高级用户 18）。
 *    现在数的是：`blocks.created_at` 落在**本地今天**的**未删除**条目数
 *    （含导入、含各种来源）→ 与「全部」的计数口径自洽。
 *
 * ⚠️ 仍然排除 `type_def` 行（类型定义也存 `blocks` 表 —— 与 [listRecent] 同一条排除）。
 * ⚠️ `stats` 表与 [recordStat] **保留**（schema 不动、仍记录来源与动作）。
 */
internal fun NoteStore.capturedToday(): Int = countBlocksCreatedIn(recentDayWindow(days = 1))

/**
 * 近 **7 日**（含今天）捕获条数 —— **A1 判据要的是「7 日滚动」日均**。
 *
 * ⚠️ 只看「今日」会**误判**：判据是日均 ≥8，周末只记 2 条不代表不达标，
 * 工作日补回来就达标了。这个数让用户能**回看趋势**，而不是靠人工每天记。
 *
 * ⚠️ 按**自然日**切分（与 [capturedToday] 同一个时区 / **同一个条目口径**，V2.124）：
 *    窗口 = 今天往前 6 天（含今天共 7 天）的 `blocks.created_at`。
 */
internal fun NoteStore.capturedLast7Days(): Int = countBlocksCreatedIn(recentDayWindow(days = 7))

/** 数 `created_at` 落在 [window] 内的未删除条目（排除 `type_def` 行）。 */
private fun NoteStore.countBlocksCreatedIn(window: EpochWindow): Int = writable.rawQuery(
    "SELECT COUNT(*) FROM ${ZNoteDb.TABLE_BLOCKS} " +
        "WHERE deleted = 0 AND type_id != ? AND created_at >= ? AND created_at < ?",
    arrayOf(NoteStore.TYPE_DEF_TYPE_ID, window.from.toString(), window.to.toString()),
).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }


// ---------------------------------------------------------------- 视图与导出

/**
 * 一个参与 filter 求值的**上下文** —— id + 类型 + 它的全部属性。
 *
 * ⚠️ filter 可能引用**任意属性**（不只是 body/status/tags/due）→
 *    所以必须带上**全部存活属性**（已删除的属性级墓碑不算 —— 属性不存在）。
 *
 * ⚠️ **不要摘要** —— 计数路径不需要 body/title（`status` 就在属性里）→
 *    省掉逐块 `detail()` 的 N+1 读取。
 */
data class FilterSubject(
    /** 条目 ID。 */
    val id: String,
    /** 类型 ID。 */
    val typeId: String,
    /** 全部存活属性（key → 值）。 */
    val properties: List<Pair<String, Value>>,
)

/**
 * 候选块（filter 求值用）—— **属性批量取**，不是逐块。
 *
 * ⚠️ **不为视图写第二套查询逻辑**（`SPEC-core-model.md` §11.2.2 的设计意图）：
 *    预置视图是**预置 filter**，筛选统一走 filter 表达式 → 用户改一个预置视图
 *    就变成用户自己的视图，底层仍是同一条表达式。
 *
 * @param propertyKey **结构性预筛**（如 `"due"`）：只取**确实有这个属性**的块。
 *   ⚠️ 这**不是业务筛选** —— 只是把「`has due`」这类**存在性**条件提前到 SQL，
 *      避免为了算一个计数把整表拉进内存。
 *   ⚠️ `null` = 不预筛（全部存活块）。
 */
internal fun NoteStore.filterSubjects(propertyKey: String?): List<FilterSubject> {
    val rows = mutableListOf<Pair<String, String>>()
    val sql = if (propertyKey == null) {
        """
        SELECT b.id, b.type_id FROM ${ZNoteDb.TABLE_BLOCKS} b
        WHERE b.deleted = 0 AND b.type_id != ?
        ORDER BY b.updated_at DESC
        """.trimIndent()
    } else {
        """
        SELECT b.id, b.type_id FROM ${ZNoteDb.TABLE_BLOCKS} b
        WHERE b.deleted = 0 AND b.type_id != ?
          AND EXISTS (SELECT 1 FROM ${ZNoteDb.TABLE_PROPERTIES} p
                      WHERE p.block_id = b.id AND p.key = ? AND p.deleted = 0)
        ORDER BY b.updated_at DESC
        """.trimIndent()
    }
    val args = if (propertyKey == null) {
        arrayOf(NoteStore.TYPE_DEF_TYPE_ID)
    } else {
        arrayOf(NoteStore.TYPE_DEF_TYPE_ID, propertyKey)
    }
    writable.rawQuery(sql, args).use { c ->
        while (c.moveToNext()) {
            rows += c.getString(0) to c.getString(1)
        }
    }
    if (rows.isEmpty()) return emptyList()
    // ⚠️ **批量取属性**（每 500 个一批）—— 逐块取就是 N+1。
    val props = propertiesOfAll(rows.map { it.first })
    return rows.map { (id, typeId) ->
        FilterSubject(id = id, typeId = typeId, properties = props[id].orEmpty())
    }
}

/**
 * 按 ID 取条目摘要 —— **批量**（供「已筛出 id 列表 → 装配摘要」用）。
 *
 * ⚠️ 返回顺序 = **SQL 结果顺序**（不是入参顺序）→ 调用方要保序请自己按 id 映射。
 */
internal fun NoteStore.summariesOf(ids: List<String>): List<BlockSummary> {
    if (ids.isEmpty()) return emptyList()
    val out = mutableListOf<BlockSummary>()
    // ⚠️ `IN` 的参数个数有上限（老 SQLite 是 999）→ 按 500 分批。
    ids.chunked(500).forEach { chunk ->
        val placeholders = chunk.joinToString(",") { "?" }
        out += queryBlocks(
            """
            SELECT b.id, b.type_id, b.updated_at FROM ${ZNoteDb.TABLE_BLOCKS} b
            WHERE b.id IN ($placeholders) AND b.deleted = 0
            """.trimIndent(),
            chunk.toTypedArray(),
        )
    }
    return out
}

/**
 * 批量取一批块的**全部存活属性**（key → 值）—— 不按 key 过滤。
 *
 * ⚠️ 解码失败**跳过该属性**（与 [propertyText] 同一条纪律：脏数据不能让整屏崩）。
 * ⚠️ `IN` 的参数个数有上限 → 按 500 分批（同 [summariesOf]）。
 */
internal fun NoteStore.propertiesOfAll(ids: List<String>): Map<String, List<Pair<String, Value>>> {
    if (ids.isEmpty()) return emptyMap()
    val out = HashMap<String, MutableList<Pair<String, Value>>>(ids.size)
    ids.chunked(500).forEach { chunk ->
        val placeholders = chunk.joinToString(",") { "?" }
        writable.rawQuery(
            "SELECT block_id, key, value FROM ${ZNoteDb.TABLE_PROPERTIES} " +
                "WHERE block_id IN ($placeholders) AND deleted = 0",
            chunk.toTypedArray(),
        ).use { c ->
            while (c.moveToNext()) {
                val v = runCatching { ValueCodec.decode(c.getString(2)) }.getOrNull() ?: continue
                out.getOrPut(c.getString(0)) { mutableListOf() } += c.getString(1) to v
            }
        }
    }
    return out
}

/**
 * 某块的**全部存活属性**（key → 值）—— 供 filter 求值与导出用。
 *
 * ⚠️ **已删除的属性级墓碑不算** —— 属性不存在（§3.6.2）。
 */
internal fun NoteStore.blockProperties(blockId: String): List<Pair<String, Value>> {
    val out = mutableListOf<Pair<String, Value>>()
    writable.rawQuery(
        "SELECT key, value FROM ${ZNoteDb.TABLE_PROPERTIES} WHERE block_id = ? AND deleted = 0",
        arrayOf(blockId),
    ).use { c ->
        while (c.moveToNext()) {
            val value = runCatching { ValueCodec.decode(c.getString(1)) }.getOrNull() ?: continue
            out += c.getString(0) to value
        }
    }
    return out
}

/**
 * 一批块的**截止日**（`due` 属性）—— `块 id → ISO8601 UTC`。
 *
 * ⚠️ **一次批量取**（`propertiesOf` 的 `IN` 查询）—— 不能每个块一条 SQL：
 *    「全部」屏一次要画 200 条（V2.74 走查 P1-4：那张卡此前根本没有到期徽标，
 *    加徽标不能顺手加出 200 次查询）。
 * ⚠️ **只取 `due`**（不是全部属性）—— 列表屏用不到别的（同 [listPlanItems] 的取舍）。
 * ⚠️ 没有 `due` / 空串 / 不是 `Value.Date` 的块**不出现**在结果里
 *    （`Value.Date("")` 是「清空后残留」的形态，按「没设」处理）。
 */
internal fun NoteStore.dueDatesOf(ids: List<String>): Map<String, String> {
    if (ids.isEmpty()) return emptyMap()
    return propertiesOf(ids, listOf("due")).mapNotNull { (id, props) ->
        val iso = (props["due"] as? Value.Date)?.v
        if (iso.isNullOrBlank()) null else id to iso
    }.toMap()
}

/**
 * 某块的**属性级墓碑**（key → 墓碑元信息）—— 供导出用。
 *
 * ⚠️ D14：墓碑是数据的一部分 → 导出必须带上，否则**丢数据**。
 */
internal fun NoteStore.blockPropertyTombstones(blockId: String): List<PropertyTombstone> {
    val out = mutableListOf<PropertyTombstone>()
    writable.rawQuery(
        """
        SELECT key, deleted_at, deleted_lamport, deleted_device, deleted_instance
        FROM ${ZNoteDb.TABLE_PROPERTIES} WHERE block_id = ? AND deleted = 1
        """.trimIndent(),
        arrayOf(blockId),
    ).use { c ->
        while (c.moveToNext()) {
            out += PropertyTombstone(
                key = c.getString(0),
                deletedAt = c.getLong(1),
                deletedLamport = c.getLong(2),
                deletedDevice = c.getString(3),
                deletedInstance = c.getString(4),
            )
        }
    }
    return out
}

