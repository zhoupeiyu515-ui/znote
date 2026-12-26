package app.znote.data

import app.znote.model.Dir
import app.znote.model.PropDef
import app.znote.model.SortKey
import app.znote.model.SortSpec
import app.znote.model.TypeDef
import app.znote.model.UiHint
import app.znote.model.ValueType
import app.znote.model.Writer
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 待整理「笔记」动作对 `status` 的处置（V2.123 · 纯判定，不碰库）。
 *
 * ## 为什么这条必须测
 *
 * `fileAsNote` 以前无条件写 `status = open`，而 `note` 类型的属性表里**没有** `status`
 * → 笔记块带着一个类型定义里不存在的属性（2026-12-24 走查 · 高级用户小问题 18：
 * 导出 JSON 里 `note` 的 block 有 `"status": {"t":"Enum","v":"open"}`）。
 * 判定按**目标类型定义**来：「声明了 status 才写，否则删掉」——
 * 这个分叉抽成纯函数（[filingStatusAction]）钉在这里，别让它又退回无条件写。
 */
class FilingStatusActionTest {

    private fun typeDef(typeId: String, withStatus: Boolean): TypeDef {
        val props = buildList {
            add(
                PropDef(
                    key = "title", label = "标题", valueType = ValueType.TEXT,
                    values = emptyList(), required = false, writer = Writer.USER,
                    uiHint = UiHint.TITLE, defaultValue = null, maxLen = 8192,
                ),
            )
            if (withStatus) {
                add(
                    PropDef(
                        key = "status", label = "状态", valueType = ValueType.ENUM,
                        values = emptyList(), required = false, writer = Writer.SYSTEM,
                        uiHint = UiHint.BADGE, defaultValue = null, maxLen = null,
                    ),
                )
            }
        }
        return TypeDef(
            typeId = typeId,
            label = typeId,
            icon = null,
            props = props,
            defaults = emptyMap(),
            sortSpec = SortSpec(primary = SortKey("title", Dir.ASC), fallback = null),
            schemaVersion = 1,
        )
    }

    @Test
    fun `笔记类型不声明 status 时删掉属性而不写值`() {
        // note 类型只有 title / body（TypeDraft.minimalProps）→ 不能写孤儿属性
        val note = typeDef(NOTE_TYPE_ID, withStatus = false)
        assertEquals(FilingStatusAction.REMOVE, filingStatusAction(note))
    }

    @Test
    fun `目标类型声明了 status 时写 open`() {
        // 将来若「笔记」是一个带状态的自定义类型，这条分叉仍然正确
        val withStatus = typeDef("note", withStatus = true)
        assertEquals(FilingStatusAction.WRITE_OPEN, filingStatusAction(withStatus))
    }

    @Test
    fun `类型定义缺失时也不写值`() {
        // 类型没建出来（或建失败）→ 连属性表都没有，更不能写值
        assertEquals(FilingStatusAction.REMOVE, filingStatusAction(null))
    }
}
