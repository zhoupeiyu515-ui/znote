package app.znote.ui

import app.znote.data.NoteStore
import app.znote.data.restoreBlock
import app.znote.data.restoreProperty

/**
 * 一次可撤销的操作。
 *
 * ⚠️ **批量撤销用同一个类型**（`SPEC-editor.md` E11「一键撤销整批整理」）：
 *    [RestoreMany] 持有一串子操作 → 一个 Snackbar 全撤。
 *
 * ⚠️ **撤销 = 写回旧值 / 翻转状态**，**不是**「反向操作」的泛化 ——
 *    属性级撤销必须**先读旧值再写新值**，否则撤不回来（§3.6.5）。
 */
sealed interface UndoAction {

    /** 恢复一个块（**显式的块级状态写入**，§3.6.5）。 */
    data class RestoreBlock(val blockId: String) : UndoAction

    /** 恢复一个属性（值仍在墓碑行里 → 恢复是状态翻转，零数据搬运）。 */
    data class RestoreProperty(val blockId: String, val key: String) : UndoAction

    /** 批量恢复（E11）。 */
    data class RestoreMany(val actions: List<UndoAction>) : UndoAction

    /**
     * 执行撤销。
     *
     * @return 是否**全部**成功（`RestoreMany` 里任一条失败 → 整体报失败）
     */
    fun apply(store: NoteStore): Boolean = when (this) {
        is RestoreBlock -> store.restoreBlock(blockId)
        is RestoreProperty -> store.restoreProperty(blockId, key)
        is RestoreMany -> {
            var allOk = true
            for (action in actions) {
                if (!action.apply(store)) allOk = false
            }
            allOk
        }
    }
}
