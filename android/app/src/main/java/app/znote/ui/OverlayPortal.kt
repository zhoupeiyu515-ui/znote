package app.znote.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * 弹层「传送门」（V2.97）—— 把**任意屏**里的 `AnimatedSheetHost` / `AnimatedDialogHost`
 * 渲染内容，提升到**根层**（`MainActivity` 的 root Box、`SheetBackdropBlur` 之外）来画。
 *
 * ## 为什么必须这样
 *
 * V2.96 的背景虚化是把**整块 NavHost** 包进 `SheetBackdropBlur` 的 —— 屏幕里的弹层
 * （详情页 / 待整理 / 类型管理 ……）都在 NavHost 的子树里 → 打开时**连弹层自己也被糊**。
 * V2.96 的「记一条」之所以没露馅：它在 `MainActivity` 直属的 Box 里（NavHost 之外）。
 *
 * 要做到「一层虚化管所有弹层」且弹层清晰，弹层就得渲染在 NavHost 子树**之外** → 这个 portal。
 * 宿主（`ui/AnimatedHost.kt`）只管 `set` / `remove`，根层的 [Host] 负责画。
 *
 * ⚠️ 单实例（进程内单例）—— 本 App 单 Activity 单窗口；[Host] 卸载时 [clear] 兜底。
 */
internal object OverlayPortal {

    class Item(val key: Any) {
        var content by mutableStateOf<(@Composable () -> Unit)?>(null)
    }

    private val items = mutableStateListOf<Item>()

    /** 登记 / 更新一个弹层（同一个 key 覆盖内容）。 */
    fun set(key: Any, content: @Composable () -> Unit) {
        val item = items.firstOrNull { it.key == key }
        if (item != null) item.content = content
        else items.add(Item(key).also { it.content = content })
    }

    /** 撤下一个弹层（宿主卸载 / 退场播完）。 */
    fun remove(key: Any) {
        items.removeAll { it.key == key }
    }

    fun clear() {
        items.clear()
    }

    /**
     * 根层的渲染宿主 —— 必须放在 `SheetBackdropBlur` **之外**（且在背景内容之上）。
     * 列表顺序 = 打开顺序（后开的画在上面）。
     */
    @Composable
    fun Host() {
        // 根组合销毁（Activity 重建等）→ 清空，避免残留旧弹层
        DisposableEffect(Unit) { onDispose { clear() } }
        for (item in items) {
            key(item.key) { item.content?.invoke() }
        }
    }
}
