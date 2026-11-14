package app.znote.core

import app.znote.data.ExportBlock
import app.znote.model.TypeDef
import app.znote.model.Value
import uniffi.znote_core_bridge.UExportBlock
import uniffi.znote_core_bridge.UExportOptions
import uniffi.znote_core_bridge.UExportProperty
import uniffi.znote_core_bridge.UFilterContext
import uniffi.znote_core_bridge.UPropertyTombstone
import uniffi.znote_core_bridge.evalFilter
import uniffi.znote_core_bridge.exportJson
import uniffi.znote_core_bridge.exportMarkdown
import uniffi.znote_core_bridge.parseFilter

/**
 * 导出与视图 filter —— **走 Rust core**（`core-bridge` 的 UniFFI 绑定）。
 *
 * ## 为什么规则全在 Rust
 *
 * - **导出格式**是**数据形状**的一部分（`SPEC-core-model.md` §11.5）→ 格式规则只此一份。
 * - **filter 文法与求值**是**声明式查询**的核心规则（§11.2.2）→ Kotlin 侧不复制。
 *
 * ⚠️ `CLAUDE.md` §3.2：「Android 侧不得复制实现 core 的规则」。
 *
 * 这一层**只搬数据** —— 与 [`TypeDefBridge`] 同款定位。
 */
object ExportBridge {

    /**
     * 导出为 JSON —— 完整镜像（类型定义 + 块 + 墓碑）。
     *
     * @param types 类型定义（**全部带上** —— 即使只导一个类型的块）
     * @param blocks 待导出的块
     * @param exportedAt 导出时间（墙钟，毫秒）
     * @param exportedAtLocal 导出时间的**本地时间文本**（`null` → Rust 侧用 UTC 并标注「UTC」）
     * @param typeFilter 只导出某个类型（`null` = 全部）
     * @param includeTrashed 是否包含回收站里的条目（D14：默认要含）
     *
     * @throws uniffi.znote_core_bridge.BridgeException 类型定义非法时抛出
     */
    fun toJson(
        types: List<TypeDef>,
        blocks: List<ExportBlock>,
        exportedAt: Long,
        exportedAtLocal: String?,
        typeFilter: String? = null,
        includeTrashed: Boolean = true,
    ): String = exportJson(
        types = types.map { it.toUTypeDef() },
        blocks = blocks.map { it.toUExportBlock() },
        options = UExportOptions(
            exportedAt = exportedAt,
            typeFilter = typeFilter,
            includeTrashed = includeTrashed,
            exportedAtLocal = exportedAtLocal,
        ),
    )

    /**
     * 导出为 Markdown —— 人类可读。
     *
     * @throws uniffi.znote_core_bridge.BridgeException 类型定义非法时抛出
     */
    fun toMarkdown(
        types: List<TypeDef>,
        blocks: List<ExportBlock>,
        exportedAt: Long,
        exportedAtLocal: String?,
        typeFilter: String? = null,
        includeTrashed: Boolean = true,
    ): String = exportMarkdown(
        types = types.map { it.toUTypeDef() },
        blocks = blocks.map { it.toUExportBlock() },
        options = UExportOptions(
            exportedAt = exportedAt,
            typeFilter = typeFilter,
            includeTrashed = includeTrashed,
            exportedAtLocal = exportedAtLocal,
        ),
    )

    /**
     * 校验 filter 表达式 —— 引用的属性必须存在。
     *
     * @param src 表达式文本
     * @param visibleTypes 当前可见的类型定义
     *
     * @throws uniffi.znote_core_bridge.BridgeException 语法错误 / 引用未知属性时抛出
     */
    fun validateFilter(src: String, visibleTypes: List<TypeDef>) {
        parseFilter(src, visibleTypes.map { it.toUTypeDef() })
    }

    /**
     * 求值 filter 表达式。
     *
     * @param src 表达式文本（**先经 [validateFilter] 校验**）
     * @param typeId 块的类型 ID
     * @param properties 块的存活属性
     * @param today 「今天」（ISO8601 日期字符串）
     * @param visibleTypes 当前可见的类型定义
     *
     * @throws uniffi.znote_core_bridge.BridgeException 表达式非法时抛出
     */
    fun matches(
        src: String,
        typeId: String,
        properties: List<Pair<String, Value>>,
        today: String,
        visibleTypes: List<TypeDef>,
    ): Boolean = evalFilter(
        src = src,
        ctx = UFilterContext(
            typeId = typeId,
            properties = properties.map { (key, value) ->
                UExportProperty(key = key, value = value.toUValue())
            },
        ),
        today = today,
        visibleTypes = visibleTypes.map { it.toUTypeDef() },
    )
}

// ---------------------------------------------------------------- 形状映射

private fun ExportBlock.toUExportBlock(): UExportBlock = UExportBlock(
    blockId = id,
    typeId = typeId,
    createdAt = createdAt,
    updatedAt = updatedAt,
    deleted = deleted,
    deletedAt = deletedAt,
    deletedLamport = deletedLamport.toULong(),
    deletedDevice = deletedDevice,
    deletedInstance = deletedInstance,
    properties = properties.map { (key, value) ->
        UExportProperty(key = key, value = value.toUValue())
    },
    propertyTombstones = propertyTombstones.values.map {
        UPropertyTombstone(
            key = it.key,
            deletedAt = it.deletedAt,
            deletedLamport = it.deletedLamport.toULong(),
            deletedDevice = it.deletedDevice,
            deletedInstance = it.deletedInstance,
        )
    },
)
