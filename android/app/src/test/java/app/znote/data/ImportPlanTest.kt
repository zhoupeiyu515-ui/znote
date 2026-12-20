package app.znote.data

import app.znote.model.Dir
import app.znote.model.PropDef
import app.znote.model.SortKey
import app.znote.model.SortSpec
import app.znote.model.TypeDef
import app.znote.model.UiHint
import app.znote.model.Value
import app.znote.model.ValueType
import app.znote.model.Writer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 导入合并判定（D65）的 JVM 单测 —— `ImportPlan` 是**纯函数**，是「只增不改」
 * 这条规则的唯一落点（`NoteStore` 依赖 Android SQLite，JVM 测不了）。
 *
 * 覆盖：已存在跳过（含已删除的块）· 缺类型跳过 · 类型定义块不导入 · 幂等 · 文案。
 */
class ImportPlanTest {

    private fun todoType(): TypeDef = TypeDef(
        typeId = "todo",
        label = "待办",
        icon = null,
        props = listOf(
            PropDef(
                key = "body", label = "正文", valueType = ValueType.TEXT,
                values = emptyList(), required = false, writer = Writer.USER,
                uiHint = UiHint.BODY, defaultValue = null, maxLen = 8192,
            ),
        ),
        defaults = emptyMap(),
        sortSpec = SortSpec(primary = SortKey("body", Dir.ASC), fallback = null),
        schemaVersion = 3,
    )

    private fun block(
        id: String,
        typeId: String = "todo",
        deleted: Boolean = false,
    ): ExportBlock = ExportBlock(
        id = id,
        typeId = typeId,
        createdAt = 1_762_300_000_000,
        updatedAt = 1_762_300_000_000,
        deleted = deleted,
        deletedAt = if (deleted) 1_762_250_000_000 else 0,
        deletedLamport = if (deleted) 42 else 0,
        deletedDevice = if (deleted) "local" else "",
        deletedInstance = if (deleted) "a" else "",
        properties = mapOf("body" to Value.Text("内容")),
        propertyTombstones = emptyMap(),
    )

    @Test
    fun `本地已存在的块整块跳过_已删除的块也算存在`() {
        val archive = ImportArchive(
            types = listOf(todoType()),
            blocks = listOf(block("A"), block("TRASHED", deleted = true)),
        )
        // TRASHED 在本地是**已删除的块**（墓碑）—— 照样算存在（D14：墓碑不清理）
        val plan = ImportPlan.plan(
            archive = archive,
            existingTypeIds = setOf("todo"),
            existingBlockIds = setOf("TRASHED"),
        )
        assertEquals(listOf("A"), plan.blocksToAdd.map { it.id })
        assertEquals(1, plan.skippedBlocks)
        assertEquals(0, plan.missingTypeBlocks)
        assertEquals(1, plan.skippedTypes)
    }

    @Test
    fun `本地已存在的类型跳过_不覆盖用户改过的定义`() {
        val archive = ImportArchive(types = listOf(todoType()), blocks = emptyList())
        val plan = ImportPlan.plan(archive, existingTypeIds = setOf("todo"), existingBlockIds = emptySet())
        assertTrue("已存在的类型不能写", plan.typesToAdd.isEmpty())
        assertEquals(1, plan.skippedTypes)

        val fresh = ImportPlan.plan(archive, existingTypeIds = emptySet(), existingBlockIds = emptySet())
        assertEquals(listOf("todo"), fresh.typesToAdd.map { it.typeId })
        assertEquals(0, fresh.skippedTypes)
    }

    @Test
    fun `引用的类型既不在文件里也不在本地_跳过该块并计数`() {
        val archive = ImportArchive(
            types = emptyList(),
            blocks = listOf(block("A", typeId = "ghost"), block("B", typeId = "todo")),
        )
        // 文件里没有类型定义；本地只有 todo → 只有 B 能进
        val plan = ImportPlan.plan(archive, existingTypeIds = setOf("todo"), existingBlockIds = emptySet())
        assertEquals(listOf("B"), plan.blocksToAdd.map { it.id })
        assertEquals(1, plan.missingTypeBlocks)
        assertEquals(0, plan.skippedBlocks)
        assertEquals("跳过总数含缺类型", 1, plan.skippedTotal)
    }

    @Test
    fun `文件里带的类型定义能让块跟着进来`() {
        val archive = ImportArchive(
            types = listOf(todoType()),
            blocks = listOf(block("A", typeId = "todo")),
        )
        // 本地一个类型都没有 —— 文件带的 todo 会先被写入 → A 可用
        val plan = ImportPlan.plan(archive, existingTypeIds = emptySet(), existingBlockIds = emptySet())
        assertEquals(1, plan.typesToAdd.size)
        assertEquals(listOf("A"), plan.blocksToAdd.map { it.id })
        assertEquals(0, plan.missingTypeBlocks)
    }

    @Test
    fun `类型定义块不当条目导入`() {
        val archive = ImportArchive(
            types = listOf(todoType()),
            blocks = listOf(
                block("type:todo", typeId = NoteStore.TYPE_DEF_TYPE_ID),
                block("A"),
            ),
        )
        val plan = ImportPlan.plan(archive, existingTypeIds = setOf("todo"), existingBlockIds = emptySet())
        assertEquals(listOf("A"), plan.blocksToAdd.map { it.id })
        assertEquals("type:<id> 不是条目", 1, plan.skippedBlocks)
    }

    @Test
    fun `幂等_同一份文件导两次第二次全部跳过`() {
        val archive = ImportArchive(
            types = listOf(todoType()),
            blocks = listOf(block("A")),
        )
        val first = ImportPlan.plan(archive, existingTypeIds = emptySet(), existingBlockIds = emptySet())
        assertEquals(1, first.typesToAdd.size)
        assertEquals(1, first.blocksToAdd.size)

        // 第一次写完之后：类型与块都在本地
        val second = ImportPlan.plan(
            archive,
            existingTypeIds = setOf("todo"),
            existingBlockIds = setOf("A"),
        )
        assertTrue("第二次一条都不该写", second.typesToAdd.isEmpty() && second.blocksToAdd.isEmpty())
        assertEquals(1, second.skippedBlocks)
        assertEquals(1, second.skippedTypes)
    }

    @Test
    fun `预览文案含新增与跳过计数`() {
        val archive = ImportArchive(
            types = listOf(todoType()),
            blocks = listOf(block("A"), block("B"), block("C", typeId = "ghost")),
        )
        val plan = ImportPlan.plan(
            archive,
            existingTypeIds = setOf("todo"),
            existingBlockIds = setOf("B"),
        )
        val text = ImportPlan.previewText(plan)
        assertTrue(text, text.contains("将新增 1 条"))
        assertTrue(text, text.contains("跳过 2 条"))
        assertTrue(text, text.contains("新增类型 0 个"))
        assertTrue("缺类型要单独说明", text.contains("1 条引用的类型"))
        assertTrue("要说清只增不改", text.contains("只增不改"))
    }

    @Test
    fun `结果文案是已导入N条加跳过M条`() {
        val text = ImportPlan.resultText(
            ImportResult(addedTypes = 1, addedBlocks = 12, skippedBlocks = 3, missingTypeBlocks = 0),
        )
        assertEquals("已导入 12 条（跳过 3 条） · 新增类型 1 个", text)

        val noTypes = ImportPlan.resultText(
            ImportResult(addedTypes = 0, addedBlocks = 5, skippedBlocks = 2, missingTypeBlocks = 1),
        )
        assertEquals("已导入 5 条（跳过 3 条）", noTypes)
    }

    @Test
    fun `没有可写内容时不说导入成功`() {
        val plan = ImportPlan.Plan(
            typesToAdd = emptyList(),
            blocksToAdd = emptyList(),
            skippedTypes = 2,
            skippedBlocks = 5,
            missingTypeBlocks = 1,
        )
        val text = ImportPlan.nothingToImportText(plan)
        assertTrue(text, text.contains("没有可导入的新内容"))
        assertFalse(text, text.contains("已导入"))
    }

    @Test
    fun `确认按钮说清会写什么`() {
        val archive = ImportArchive(
            types = listOf(todoType()),
            blocks = listOf(block("A"), block("B")),
        )
        val plan = ImportPlan.plan(archive, existingTypeIds = emptySet(), existingBlockIds = emptySet())
        assertEquals("导入 2 条 + 1 个类型", ImportPlan.confirmActionText(plan))

        // 只有类型要写（块都已存在）→ 按钮不能说「导入 0 条」
        val typeOnly = ImportPlan.plan(archive, existingTypeIds = emptySet(), existingBlockIds = setOf("A", "B"))
        assertEquals("导入 1 个类型", ImportPlan.confirmActionText(typeOnly))

        // 只有块要写（类型已在本地）
        val blockOnly = ImportPlan.plan(archive, existingTypeIds = setOf("todo"), existingBlockIds = emptySet())
        assertEquals("导入 2 条", ImportPlan.confirmActionText(blockOnly))
    }

    @Test
    fun `挑到markdown文件时明确说仅支持json`() {
        assertTrue(ImportPlan.looksLikeMarkdown("z-note-backup-20261220-1015.md"))
        assertTrue(ImportPlan.looksLikeMarkdown("EXPORT.MARKDOWN"))
        assertFalse(ImportPlan.looksLikeMarkdown("z-note-backup-20261220-1015.json"))
        assertFalse(ImportPlan.looksLikeMarkdown(null))
    }
}
