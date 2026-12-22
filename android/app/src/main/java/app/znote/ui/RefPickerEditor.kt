package app.znote.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import app.znote.data.BlockSummary
import app.znote.data.NoteStore
import app.znote.model.Refs
import app.znote.theme.GlassStrip
import app.znote.theme.PropChip
import app.znote.theme.SearchSlot
import app.znote.theme.Space
import app.znote.theme.ZNoteEmptyState
import app.znote.theme.ZNoteIcon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import app.znote.data.search
import app.znote.data.listRecent

/**
 * **`Ref` 输入器 · 条目选择器** —— **T-P0-06**（`SPEC-editor.md` §3.3）。
 *
 * ## 形态
 *
 * ```
 * ┌─────────────────────────────────────┐
 * │  来源                                │  ← 属性值编辑半屏的标题
 * │  ┌───────────────────────────────┐  │
 * │  │ 甲笔记 · 当前来源              │  │  ← 当前来源（实时解析的标题）→ 可跳
 * │  └───────────────────────────────┘  │
 * │  ⌕ 搜索本机条目                  12 │  ← SearchSlot（复用，不另造）
 * │  [清除引用]                         │  ← 已有引用时才出现
 * │  ┌───────────────────────────────┐  │
 * │  │ 乙笔记                 2 天前  │  │  ← GlassStrip 列表（可滚）
 * │  │ 丙任务                 5 天前  │  │
 * │  └───────────────────────────────┘  │
 * └─────────────────────────────────────┘
 * ```
 *
 * ## 四条硬规则
 *
 * ① **只能选已存在的条目**（`SPEC-editor.md` §3.3）——
 *    结果全部来自 `store.search` / `store.listRecent`（**真实存在的块**），
 *    **不提供「新建条目并引用」入口**。
 * ② **禁止自引用** —— 本条目不在候选里（`RefPicker.candidates` 掐掉）。
 * ③ **不存标题快照** —— 写库只存 **id 列表**；选择器里显示的是**实时标题**。
 * ④ **单选** —— 选中即写入 `Value.Ref(listOf(id))`（`SPEC-editor.md` §3.3「选中写入」）。
 *
 * ## 为什么是**属性值编辑半屏的内容**，不是另一个半屏
 *
 * `SPEC-editor.md` §3.3 原则 3：「**每种属性有且只有一种输入器，由 `ValueType` 决定**」。
 * 另开半屏 = 两种输入器叠在一起（属性值编辑 + 条目选择器）→ 违反该原则。
 * 因此选择器**就是** `ValueType.REF` 分支的内容 —— 与 ENUM（chips）、DATE（日期选择器）
 * 同构：**都在属性值编辑半屏里就地改值**。
 *
 * ⚠️ **查询在 IO 线程**（`SPEC-ui.md` §5 差距 #16）—— 组合期查库会卡首帧。
 * ⚠️ **判定规则在 [RefPicker]（纯函数）** —— 筛选 / 排序 / 排除自身 / 空态都可 JVM 单测。
 */
@Composable
internal fun RefPickerEditor(
    store: NoteStore,
    /** 本条目 id —— **排除自身**（禁止自引用）。 */
    selfId: String,
    /** 当前来源（**实时解析**的标题）—— 可跳（`SPEC-editor.md` §3.6.5）。 */
    currentTarget: Refs.RefTarget?,
    /** 选中一个条目（写 `Value.Ref(listOf(id))`）。 */
    onPick: (String) -> Unit,
    /** 清除引用（**写属性级墓碑**）。 */
    onClear: () -> Unit,
    /** 跳到来源条目（`SPEC-editor.md` §3.6.5 第二处通道）。 */
    onOpenBlock: (String) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    /** 数据层查回来的原始结果（**未排除自身、未排序**）。 */
    var raw by remember { mutableStateOf<List<BlockSummary>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }

    // ⚠️ **查库在 IO 线程** —— `LaunchedEffect` + `withContext(Dispatchers.IO)`。
    //    ⚠️ **无搜索词 → 浏览最近条目**（`listRecent`）→ 选择器**不只有搜索才能用**。
    LaunchedEffect(query) {
        val q = query.trim()
        loaded = false
        raw = withContext(Dispatchers.IO) {
            if (q.isEmpty()) {
                store.listRecent(RefPicker.BROWSE_LIMIT)
            } else {
                store.search(q, RefPicker.SEARCH_LIMIT)
            }
        }
        loaded = true
    }

    // ⚠️ **判定规则走纯函数**（排除自身 + 排序 + 空态）→ 可 JVM 单测。
    val candidates = remember(raw, selfId) { RefPicker.candidates(raw, selfId) }
    val emptyState = remember(query, candidates.size, raw.size) {
        RefPicker.emptyStateOf(query, candidates.size, raw.size)
    }

    Column(modifier = Modifier.padding(horizontal = Space.xl)) {
        // ⚠️ **当前来源**（实时解析的标题）—— 跳原条目的通道在这里
        //    （`SPEC-editor.md` §3.6.5 第二处通道：任务详情「来源」行 → 跳原条目）。
        if (currentTarget != null) {
            GlassStrip(
                title = Refs.displayTitle(currentTarget),
                meta = "当前来源 · 点按跳转",
                onClick = if (currentTarget.alive) {
                    { onOpenBlock(currentTarget.blockId) }
                } else {
                    null
                },
            )
            Spacer(Modifier.height(Space.sm))
        }

        SearchSlot(
            query = query,
            // ⚠️ **结果计数 = 排除自身之后**的条数（用户能选的就是这些）。
            resultCount = if (loaded) candidates.size else null,
            placeholder = "搜索本机条目",
            onQueryChange = { query = it },
        )

        // ⚠️ **清除 = 写属性级墓碑**（`SPEC-editor.md` §3.3）——
        //    `Ref` **不能**写空值（`Value` 枚举没有 `Null` 变体）→ 只能走 `deleteProperty`。
        //    撤销由外层的 `clearProperty` 处理（属性级墓碑 → `RestoreProperty` 翻回）。
        if (currentTarget != null) {
            Spacer(Modifier.height(Space.sm))
            PropChip(text = "清除引用", selected = false, onClick = onClear)
        }

        Spacer(Modifier.height(Space.md))

        when {
            !loaded -> Unit
            emptyState != null -> ZNoteEmptyState(
                title = emptyState.title,
                description = emptyState.hint,
                icon = ZNoteIcon.SEARCH,
                modifier = Modifier.padding(top = Space.lg),
            )
            else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                items(candidates, key = { it.id }) { item ->
                    GlassStrip(
                        title = item.title.ifBlank { item.body.ifBlank { "（无内容）" } },
                        meta = relativeTime(item.updatedAt),
                        onClick = { onPick(item.id) },
                    )
                }
            }
        }
    }
}
