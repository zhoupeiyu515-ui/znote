package app.znote.data

/**
 * 回收站的**默认可见期**（天）—— `SPEC-core-model.md` §3.7.2。
 *
 * ⚠️ **这是本地设置，不参与同步**（各设备的可见期可以不同，不影响数据一致性）。
 *    范围 1–30 天，用户可调（设置页属后续批次）。
 */
const val DEFAULT_TRASH_VISIBLE_DAYS = 3

/**
 * 回收站条目的**种类**。
 */
enum class TrashKind {
    /** 块级墓碑（整个条目被删除）。 */
    BLOCK,

    /** 属性级墓碑（条目还在，只是某个属性被清除）。 */
    PROPERTY,
}

/**
 * 回收站里的一条。
 *
 * @param kind 块级 or 属性级
 * @param blockId 所属块
 * @param key 属性 key（块级为 null）
 * @param title 展示用标题（属性级 → 「块标题 · 属性名」）
 * @param deletedAt 删除时刻（墙钟，仅用于显示与可见期）
 * @param remainingDays 剩余可见天数（**负数 = 已过可见期**）
 * @param expired 是否已过可见期（**淡出展示，但墓碑仍在、仍可恢复** —— D14）
 */
data class TrashEntry(
    val kind: TrashKind,
    val blockId: String,
    val key: String?,
    val title: String,
    val deletedAt: Long,
    val remainingDays: Int,
    val expired: Boolean,
)

/**
 * 回收站的内容。
 *
 * ⚠️ **绝不提供「彻底删除」入口** —— `SPEC-core-model.md` §3.7.4：
 *    v1 不实现，也**不在 UI 上承诺**这个能力。
 */
data class TrashListing(
    val blocks: List<TrashEntry>,
    val properties: List<TrashEntry>,
) {
    /** 回收站是否一个墓碑都没有（→ 空状态）。 */
    val isEmpty: Boolean get() = blocks.isEmpty() && properties.isEmpty()

    /** 全部条目（块级在前）。 */
    val all: List<TrashEntry> get() = blocks + properties
}
