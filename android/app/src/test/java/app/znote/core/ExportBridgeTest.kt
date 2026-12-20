package app.znote.core

import app.znote.data.ExportBlock
import app.znote.data.PropertyTombstone
import app.znote.model.Dir
import app.znote.model.PropDef
import app.znote.model.SortKey
import app.znote.model.SortSpec
import app.znote.model.TypeDef
import app.znote.model.UiHint
import app.znote.model.Value
import app.znote.model.ValueOption
import app.znote.model.ValueType
import app.znote.model.Writer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **真调 Rust core** 的导出与视图 filter 测试。
 *
 * ## 为什么这些必须在 JVM 里测
 *
 * - **导出格式**是**数据形状**（`SPEC-core-model.md` §11.5）→ 格式规则只在 Rust 一份
 *   → 测「Rust 的行为」就等于测「App 的行为」。
 * - **filter 文法与求值**同理（§11.2.2）。
 *
 * ⚠️ 与 [`TypeDefBridgeTest`] / [`DeletionBridgeTest`] 同款：一旦 native 库没进 APK
 *    或绑定没生成，测试会在 `UnsatisfiedLinkError` 上失败 —— 那正是我们要的
 *    （**静默降级成手写实现 = 假通过**）。
 */
class ExportBridgeTest {

    private fun todoType(): TypeDef = TypeDef(
        typeId = "todo",
        label = "待办",
        icon = null,
        props = listOf(
            PropDef(
                key = "body", label = "内容", valueType = ValueType.TEXT,
                values = emptyList(), required = true, writer = Writer.USER,
                uiHint = UiHint.TITLE, defaultValue = null, maxLen = 8192,
            ),
            PropDef(
                key = "status", label = "状态", valueType = ValueType.ENUM,
                values = listOf(
                    ValueOption("inbox", "收集箱", null, false, 0),
                    ValueOption("open", "进行中", null, false, 1),
                ),
                required = false, writer = Writer.USER,
                uiHint = UiHint.BADGE, defaultValue = null, maxLen = null,
            ),
            PropDef(
                key = "due", label = "截止", valueType = ValueType.DATE,
                values = emptyList(), required = false, writer = Writer.USER,
                uiHint = UiHint.ROW, defaultValue = null, maxLen = null,
            ),
        ),
        defaults = mapOf("status" to Value.Enum("inbox")),
        sortSpec = SortSpec(primary = SortKey("body", Dir.ASC), fallback = null),
        schemaVersion = 3,
    )

    private fun block(
        id: String = "01ABCDEFGHJKMNPQRSTVWXYZ01",
        deleted: Boolean = false,
        properties: Map<String, Value> = mapOf(
            "body" to Value.Text("开会讨论定价方案"),
            "status" to Value.Enum("open"),
            "due" to Value.Date("2026-12-01T00:00:00Z"),
        ),
        tombstones: Map<String, PropertyTombstone> = emptyMap(),
    ): ExportBlock = ExportBlock(
        id = id,
        typeId = "todo",
        createdAt = 1_762_300_000_000,
        updatedAt = 1_762_300_000_000,
        deleted = deleted,
        deletedAt = if (deleted) 1_762_250_000_000 else 0,
        deletedLamport = if (deleted) 42 else 0,
        deletedDevice = if (deleted) "local" else "",
        deletedInstance = if (deleted) "a" else "",
        properties = properties,
        propertyTombstones = tombstones,
    )

    private fun options(local: String? = null) = Pair(
        1_762_300_000_000L,
        local,
    )

    // ------------------------------------------------------------ 导出

    @Test
    fun `导出的JSON是合法JSON且含类型定义`() {
        val (now, local) = options()
        val json = ExportBridge.toJson(
            types = listOf(todoType()),
            blocks = listOf(block()),
            exportedAt = now,
            exportedAtLocal = local,
        )
        // ⚠️ **用 org.json 真的解析一遍** —— 只看字符串「像 JSON」是不够的
        val obj = JSONObject(json)
        assertEquals("znote-export", obj.getString("format"))
        assertEquals(1, obj.getInt("version"))
        assertNotNull(obj.getString("exported_at"))

        val types = obj.getJSONArray("types")
        assertEquals(1, types.length())
        val type = types.getJSONObject(0)
        assertEquals("todo", type.getString("type_id"))
        assertEquals("待办", type.getString("label"))
        assertEquals(3, type.getJSONArray("props").length())

        val blocks = obj.getJSONArray("blocks")
        assertEquals(1, blocks.length())
        val b = blocks.getJSONObject(0)
        assertEquals("todo", b.getString("type_id"))
        assertEquals(
            "开会讨论定价方案",
            b.getJSONObject("properties").getJSONObject("body").getString("v"),
        )
    }

    @Test
    fun `导出的JSON含墓碑`() {
        val (now, local) = options()
        val json = ExportBridge.toJson(
            types = listOf(todoType()),
            blocks = listOf(
                block(
                    id = "01TRASHED00000000000001",
                    deleted = true,
                    properties = mapOf("body" to Value.Text("旧条目")),
                    tombstones = mapOf(
                        "due" to PropertyTombstone(
                            key = "due",
                            deletedAt = 1_762_250_100_000,
                            deletedLamport = 77,
                            deletedDevice = "local",
                            deletedInstance = "a",
                        ),
                    ),
                ),
            ),
            exportedAt = now,
            exportedAtLocal = local,
        )
        val b = JSONObject(json).getJSONArray("blocks").getJSONObject(0)
        assertTrue("块级墓碑必须导出", b.getBoolean("deleted"))
        assertEquals(42, b.getLong("deleted_lamport"))
        assertNotNull("属性级墓碑必须导出", b.getJSONObject("property_tombstones"))
        assertEquals(
            77,
            b.getJSONObject("property_tombstones").getJSONObject("due").getLong("deleted_lamport"),
        )
    }

    @Test
    fun `导出的Markdown按类型分组且回收站独立成章`() {
        val (now, local) = options()
        val md = ExportBridge.toMarkdown(
            types = listOf(todoType()),
            blocks = listOf(
                block(),
                block(
                    id = "01TRASHED00000000000001",
                    deleted = true,
                    properties = mapOf("body" to Value.Text("旧条目")),
                ),
            ),
            exportedAt = now,
            exportedAtLocal = local,
        )
        assertTrue(md.contains("## 待办"))
        assertTrue(md.contains("### 开会讨论定价方案"))
        assertTrue("回收站必须独立成章", md.contains("## 回收站"))
        assertTrue(md.contains("### 已删除：旧条目"))
        assertFalse("正常条目不能带「已删除」前缀", md.contains("### 已删除：开会讨论定价方案"))
    }

    @Test
    fun `导出的Markdown枚举用显示标签`() {
        val (now, local) = options()
        val md = ExportBridge.toMarkdown(
            types = listOf(todoType()),
            blocks = listOf(block()),
            exportedAt = now,
            exportedAtLocal = local,
        )
        assertTrue("枚举要用中文标签：$md", md.contains("- **状态**：进行中"))
    }

    // ------------------------------------------------------------ 导入（D65）

    @Test
    fun `导出的JSON可被parseImport读回且逐字段等价`() {
        val types = listOf(todoType())
        val blocks = listOf(
            block(),
            block(
                id = "01TRASHED00000000000001",
                deleted = true,
                properties = mapOf("body" to Value.Text("旧条目")),
                tombstones = mapOf(
                    "due" to PropertyTombstone(
                        key = "due",
                        deletedAt = 1_762_250_100_000,
                        deletedLamport = 77,
                        deletedDevice = "local",
                        deletedInstance = "a",
                    ),
                ),
            ),
        )
        val json = ExportBridge.toJson(
            types = types,
            blocks = blocks,
            exportedAt = 1_762_300_000_000,
            exportedAtLocal = null,
        )

        val archive = ExportBridge.parseImport(json)
        assertEquals("类型定义必须逐字段等价", types, archive.types)
        assertEquals("块必须逐字段等价（含墓碑）", blocks, archive.blocks)
    }

    @Test
    fun `parseImport拒绝非导出文件`() {
        val notExport = runCatching { ExportBridge.parseImport("{\"format\": \"other\"}") }
            .exceptionOrNull()
        assertNotNull("format 不符必须报错", notExport)

        val notJson = runCatching { ExportBridge.parseImport("这不是 JSON") }.exceptionOrNull()
        assertNotNull("非 JSON 必须报错", notJson)
    }

    // ------------------------------------------------------------ filter

    @Test
    fun `预置视图清单从Rust取且id唯一`() {
        val views = app.znote.nav.PresetViews.all()
        assertTrue("预置视图清单不能为空", views.isNotEmpty())
        assertEquals(
            "预置视图 ID 必须唯一",
            views.size,
            views.map { it.id }.toSet().size,
        )
        // ⚠️ **清单必须与 SPEC 一致**（`SPEC-core-model.md` §11.2.2）
        assertEquals(
            listOf("inbox", "today", "week", "overdue", "no_due", "done", "by_type", "recent"),
            views.map { it.id },
        )
    }

    @Test
    fun `filter求值走Rust规则`() {
        val types = listOf(todoType())
        // 收集箱：status == inbox
        assertTrue(
            ExportBridge.matches(
                src = "status == \"inbox\"",
                typeId = "todo",
                properties = listOf("status" to Value.Enum("inbox")),
                today = "2026-11-13",
                visibleTypes = types,
            ),
        )
        assertFalse(
            ExportBridge.matches(
                src = "status == \"inbox\"",
                typeId = "todo",
                properties = listOf("status" to Value.Enum("open")),
                today = "2026-11-13",
                visibleTypes = types,
            ),
        )
    }

    @Test
    fun `filter的相对日期基准正确`() {
        val types = listOf(todoType())
        val dueToday = listOf("due" to Value.Date("2026-11-13"))
        val dueNextWeek = listOf("due" to Value.Date("2026-11-20"))

        assertTrue(
            ExportBridge.matches(
                src = "due <= today", typeId = "todo", properties = dueToday,
                today = "2026-11-13", visibleTypes = types,
            ),
        )
        assertFalse(
            ExportBridge.matches(
                src = "due <= today", typeId = "todo", properties = dueNextWeek,
                today = "2026-11-13", visibleTypes = types,
            ),
        )
        assertTrue(
            ExportBridge.matches(
                src = "due <= today+7d", typeId = "todo", properties = dueNextWeek,
                today = "2026-11-13", visibleTypes = types,
            ),
        )
    }

    @Test
    fun `filter引用未知属性被拒`() {
        val error = runCatching {
            ExportBridge.validateFilter("nosuchprop = 1", listOf(todoType()))
        }.exceptionOrNull()
        assertNotNull("引用未知属性必须报错（§11.2.2 约束 2）", error)
    }

    @Test
    fun `预置视图的表达式全部能通过校验`() {
        val types = listOf(todoType())
        for (v in app.znote.nav.PresetViews.all()) {
            val expr = v.expr ?: continue
            ExportBridge.validateFilter(expr, types)
        }
    }
}
