package app.znote.nav

import uniffi.znote_core_bridge.presetViewExpr
import uniffi.znote_core_bridge.presetViewLabel
import uniffi.znote_core_bridge.presetViews

/**
 * 预置视图 —— **清单与表达式全在 Rust**（`core-model::filter::PRESET_VIEWS`）。
 *
 * ⚠️ **Android 侧不复制这份清单**（`CLAUDE.md` §3.2）→ 每次要显示时
 *    调 FFI 拿 —— 清单变了自动跟着变（Rust 改一次，Android 不用发版）。
 */
object PresetViews {

    /** 一个预置视图。 */
    data class View(
        /** 视图 ID（路由用）。 */
        val id: String,
        /** 显示名。 */
        val label: String,
        /** 过滤表达式 —— `null` 表示**不是 filter 视图**（「最近」是时间窗视图）。 */
        val expr: String?,
    )

    /** 全部预置视图（顺序 = 展示顺序）。 */
    fun all(): List<View> = presetViews().map {
        View(id = it.id, label = it.label, expr = it.expr)
    }

    /** 按 ID 取显示名 —— 找不到时回退成 ID 本身。 */
    fun labelOf(viewId: String): String = presetViewLabel(viewId) ?: viewId

    /** 按 ID 取过滤表达式 —— `null` = 不是 filter 视图或 ID 不存在。 */
    fun exprOf(viewId: String): String? = presetViewExpr(viewId)
}
