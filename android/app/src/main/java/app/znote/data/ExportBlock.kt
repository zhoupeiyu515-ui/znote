package app.znote.data

import app.znote.model.Value

/**
 * 一个待导出的**块** —— 与 `core-model::export::ExportBlock` 逐字段对应。
 *
 * ⚠️ 这是**搬运用的形状**，不是规则 —— 真正的格式规则在 Rust 侧
 * （`core-model::export`），Android 侧只负责从 SQLite 读数据、组装成这个形状、
 * 交给 `core-bridge` 渲染（`CLAUDE.md` §3.2）。
 */
data class ExportBlock(
    /** 块 ID。 */
    val id: String,
    /** 类型 ID。 */
    val typeId: String,
    /** 创建时间（墙钟，毫秒）。 */
    val createdAt: Long,
    /** 更新时间（墙钟，毫秒）。 */
    val updatedAt: Long,
    /** 是否已删除（块级墓碑）。 */
    val deleted: Boolean,
    /** 删除时间（墙钟，毫秒）。 */
    val deletedAt: Long,
    /** 删除状态的逻辑时钟。 */
    val deletedLamport: Long,
    /** 删除状态的写入设备。 */
    val deletedDevice: String,
    /** 删除状态的设备实例。 */
    val deletedInstance: String,
    /** 存活属性（key → 值）。 */
    val properties: Map<String, Value>,
    /** 属性级墓碑（key → 元信息）。 */
    val propertyTombstones: Map<String, PropertyTombstone>,
)

/**
 * 属性级墓碑的元信息。
 *
 * ⚠️ D14：墓碑是数据的一部分 → 导出必须带上，否则**丢数据**。
 */
data class PropertyTombstone(
    /** 属性 key。 */
    val key: String,
    /** 删除时间（墙钟，毫秒）。 */
    val deletedAt: Long,
    /** 删除的逻辑时钟。 */
    val deletedLamport: Long,
    /** 删除的写入设备。 */
    val deletedDevice: String,
    /** 删除的设备实例。 */
    val deletedInstance: String,
)
