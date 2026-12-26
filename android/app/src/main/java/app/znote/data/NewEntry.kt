package app.znote.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 「按类型 → ＋ 记一条」的写入入口 —— **给某个类型新建一条空条目**（V2.124）。
 *
 * ## 为什么需要它
 *
 * 此前**全 App 没有任何地方能给一个（自建）类型新建条目**：
 * - 「记一条」捕获面板固定进默认类型（`todo`），且面板刻意**不选类型**；
 * - 待整理的三条动作只有 `→ 待办 / 笔记 / 丢弃`；
 * - 「按类型」还把 0 条的类型从分组里滤掉；
 * - 「我的 → 类型管理」只有建类型 / 加属性，没有建条目。
 *
 * → 用户建了类型、加了属性，那个类型**永远是空壳**（2026-12-24 走查 · 高级用户）。
 *
 * ## 为什么不另写一条插入路径
 *
 * 复用的就是 [NoteStore.capture]（**唯一写入路径**）：块行 + 索引 + 默认属性 + 统计
 * 全在同一事务里。这里只是把文本传成 `""` —— 用户点完立刻进详情页填标题 / 正文，
 * **不造假数据**（没有塞「无标题条目 1」这种占位内容）。
 *
 * ⚠️ 不做「新建即保存空块就算完」：空条目在列表里就是「（无内容）」，
 *    所以入口直接进详情页（用户能立刻填）。
 *
 * @param source 统计来源（`stats` 表的 `source` 列）—— 与其它捕获入口同列。
 * @return 新块 id；失败（异常 / 被拒绝）返回 `null`（调用方给可见提示）。
 */
internal suspend fun createBlankEntry(
    store: NoteStore,
    typeId: String,
    source: String = SOURCE_NEW_ENTRY,
): String? = runCatching {
    withContext(Dispatchers.IO) {
        when (val result = store.capture(text = "", source = source, typeId = typeId)) {
            is CaptureResult.Saved -> result.blockId
            is CaptureResult.TooLong -> null
        }
    }
}.getOrNull()

/** 「新建条目」的来源标记（`stats.source`）。 */
const val SOURCE_NEW_ENTRY = "new_entry"
