package app.znote.data

import app.znote.model.TypeDef

/**
 * 一份**解析后的导入归档**（D65）—— 类型定义 + 块，**尚未写库**。
 *
 * ⚠️ 形状来自 `core-bridge::import_json`（Rust 侧解析 + 校验）——
 *    Android 侧只搬数据，不做格式解析（`CLAUDE.md` §3.2）。
 */
data class ImportArchive(
    /** 文件里的类型定义（按文件顺序）。 */
    val types: List<TypeDef>,
    /** 文件里的块（按文件顺序）。 */
    val blocks: List<ExportBlock>,
)

/**
 * 一次导入的**结果统计**（`NoteStore.importArchive` 的返回值）。
 *
 * ⚠️ 只含计数（不含正文）—— 可以直接进日志。
 */
data class ImportResult(
    /** 真的写进去的类型定义个数。 */
    val addedTypes: Int,
    /** 真的写进去的块个数。 */
    val addedBlocks: Int,
    /** 因为**本地已存在**而跳过的块数（含 `type:<id>` 这类不该当条目导的块）。 */
    val skippedBlocks: Int,
    /** 因为**引用的类型既不在文件里也不在本地**而跳过的块数。 */
    val missingTypeBlocks: Int,
) {
    /** 跳过的总数（已存在 + 缺类型）。 */
    val skippedTotal: Int get() = skippedBlocks + missingTypeBlocks
}

/**
 * 导入的**合并判定**（D65：只增不改 / skip-if-exists）—— **纯函数**，可 JVM 单测。
 *
 * ## 为什么判定要单独抽出来
 *
 * 「哪些该写、哪些该跳」是**导入的产品规则**，不是 SQL —— 抽成纯函数就能在
 * JVM 单测里覆盖「已存在跳过 / 缺类型跳过 / 幂等（导两次第二次全跳）」，
 * 不用起 SQLite（`NoteStore` 依赖 Android 运行时，JVM 单测测不了）。
 *
 * ## 规则（`docs/SPEC-core-model.md` §11.6）
 *
 * | 对象 | 规则 |
 * |---|---|
 * | **类型** | `type_id` 本地不存在 → 写入；已存在 → **跳过**（不覆盖用户改过的定义） |
 * | **块** | `id` 本地不存在（**含已删除的块也算存在**）→ 插入；已存在 → **整块跳过**（不做逐属性合并） |
 * | **缺类型** | 块的 `type_id` 既不在文件的 `types` 里、也不在本地 → 跳过并单独计数 |
 * | **类型定义块** | `type:<id>` / `type_id = type_def` 的行**不是条目** → 不插入（导出本来就不含它们） |
 *
 * ⚠️ **不做逐属性合并**：块是 LWW 的写入单位之一，半块合并会产生本地从未有过的组合。
 */
object ImportPlan {

    /** 类型定义块的 id 前缀（与 `NoteStore.typeBlockId` 一致）。 */
    private const val TYPE_BLOCK_ID_PREFIX = "type:"

    /** 一次导入的判定结果。 */
    data class Plan(
        /** 要写入的类型定义。 */
        val typesToAdd: List<TypeDef>,
        /** 要写入的块。 */
        val blocksToAdd: List<ExportBlock>,
        /** 因为本地已有同 `type_id` 而跳过的类型数。 */
        val skippedTypes: Int,
        /** 因为本地已有同 `id`（或不是普通条目）而跳过的块数。 */
        val skippedBlocks: Int,
        /** 因为引用的类型无处可寻而跳过的块数。 */
        val missingTypeBlocks: Int,
    ) {
        /** 跳过的块总数（已存在 + 缺类型）。 */
        val skippedTotal: Int get() = skippedBlocks + missingTypeBlocks
    }

    /**
     * 算出「这份归档里哪些要写、哪些要跳」。
     *
     * @param archive Rust 侧解析出来的归档
     * @param existingTypeIds 本地**已有**的类型 id（含已删除的类型 —— 只增不改）
     * @param existingBlockIds 本地**已有**的块 id（**含已删除的块** —— 墓碑也算存在）
     */
    fun plan(
        archive: ImportArchive,
        existingTypeIds: Set<String>,
        existingBlockIds: Set<String>,
    ): Plan {
        val typesToAdd = archive.types.filter { it.typeId !in existingTypeIds }
        // ⚠️ 可用类型 = 本地已有的 + 文件里带的（**含**被跳过的那些 —— 它们本地本来就有）
        val availableTypes = existingTypeIds + archive.types.map { it.typeId }

        val blocksToAdd = mutableListOf<ExportBlock>()
        var skippedBlocks = 0
        var missingTypeBlocks = 0
        for (block in archive.blocks) {
            // ⚠️ 类型定义块不是普通条目（它在 blocks 表里，但导出本来就不含它）→ 一律不插
            if (block.id.startsWith(TYPE_BLOCK_ID_PREFIX) || block.typeId == NoteStore.TYPE_DEF_TYPE_ID) {
                skippedBlocks++
                continue
            }
            if (block.id in existingBlockIds) {
                skippedBlocks++
                continue
            }
            if (block.typeId !in availableTypes) {
                missingTypeBlocks++
                continue
            }
            blocksToAdd += block
        }
        return Plan(
            typesToAdd = typesToAdd,
            blocksToAdd = blocksToAdd,
            skippedTypes = archive.types.size - typesToAdd.size,
            skippedBlocks = skippedBlocks,
            missingTypeBlocks = missingTypeBlocks,
        )
    }

    /**
     * **预览文案** —— 导入前必须给用户看的摘要（D65：预览 + 确认）。
     *
     * ⚠️ 只含计数，**不含任何正文**（`CLAUDE.md` §7.2）。
     */
    fun previewText(plan: Plan): String {
        val lines = mutableListOf<String>()
        lines += "将新增 ${plan.blocksToAdd.size} 条 · 跳过 ${plan.skippedTotal} 条 · 新增类型 ${plan.typesToAdd.size} 个"
        if (plan.missingTypeBlocks > 0) {
            lines += "其中 ${plan.missingTypeBlocks} 条引用的类型在本地和文件里都不存在，会被跳过。"
        }
        if (plan.blocksToAdd.isEmpty() && plan.typesToAdd.isEmpty()) {
            lines += "没有可导入的内容（条目与类型都已在本地）。"
        } else {
            lines += "只增不改：已存在的条目与类型一律跳过，不覆盖本地内容。"
        }
        return lines.joinToString("\n")
    }

    /** **确认按钮的文案** —— 说清这一下会写进去什么（条 / 类型）。 */
    fun confirmActionText(plan: Plan): String = when {
        plan.blocksToAdd.isEmpty() -> "导入 ${plan.typesToAdd.size} 个类型"
        plan.typesToAdd.isEmpty() -> "导入 ${plan.blocksToAdd.size} 条"
        else -> "导入 ${plan.blocksToAdd.size} 条 + ${plan.typesToAdd.size} 个类型"
    }

    /** **结果文案** —— 导入完成后的回执（只含计数）。 */
    fun resultText(result: ImportResult): String =
        "已导入 ${result.addedBlocks} 条（跳过 ${result.skippedTotal} 条）" +
            if (result.addedTypes > 0) " · 新增类型 ${result.addedTypes} 个" else ""

    /**
     * 判定里**没有一条可写**时的提示（幂等：第二次导同一个文件会走到这里）。
     *
     * ⚠️ 不说「导入成功」—— 实际什么都没写，说成功会让用户以为数据翻倍了。
     */
    fun nothingToImportText(plan: Plan): String =
        "没有可导入的新内容：${plan.skippedTotal} 条已存在 · ${plan.skippedTypes} 个类型已存在"

    /**
     * 文件名看起来是 **Markdown** 吗？—— 导入仅支持 JSON（D65）。
     *
     * ⚠️ 只在**选到 md 文件**时给出明确原因「仅支持 JSON」—— 否则一个 Markdown 文件
     *    会被解析成「不是合法的 JSON」，用户会以为文件坏了。
     */
    fun looksLikeMarkdown(fileName: String?): Boolean {
        val name = fileName?.trim()?.lowercase() ?: return false
        return name.endsWith(".md") || name.endsWith(".markdown")
    }
}
