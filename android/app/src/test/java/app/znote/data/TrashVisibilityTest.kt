package app.znote.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.znote_core_bridge.isVisibleInTrash
import uniffi.znote_core_bridge.remainingVisibilityDays

/**
 * **Rust 权威判定 ↔ Kotlin SQL 条件的一致性**测试。
 *
 * ## 为什么需要这条
 *
 * 回收站的可见期在**两处**实现：
 * - Rust 侧：`core_model::trash::is_visible_in_trash`（**权威**）
 * - Android 侧：SQL 里的 `deleted_at + 可见期 > now` 过滤条件
 *
 * 两侧一旦漂移 → 「回收站里显示有、点进去没有」或反过来。
 * ⚠️ **这是唯一的防线** —— SQL 侧不调 Rust，漂移不会被编译期或运行期发现。
 */
class TrashVisibilityTest {

    private val day = 86_400_000L
    private val now = 1_700_000_000_000L

    /** Kotlin 侧 SQL 用的判定式（与 `NoteStore.trash` 的语义一致）。 */
    private fun sqlVisible(deletedAt: Long, visibleDays: Int): Boolean =
        deletedAt > 0 && deletedAt + visibleDays * day > now

    @Test
    fun `SQL 条件与 Rust 判定在边界上完全一致`() {
        val cases = listOf(
            now,                          // 刚删除
            now - 1,                      // 1 毫秒前
            now - day,                    // 1 天前
            now - 3 * day,                // 恰好 3 天（到期）
            now - 3 * day + 1,            // 到期前 1 毫秒
            now - 3 * day - 1,            // 过期 1 毫秒
            now - 10 * day,               // 很久以前
            0L,                           // 从未删除
        )
        for (deletedAt in cases) {
            for (days in listOf(1, 3, 7, 30)) {
                assertEquals(
                    "deletedAt=$deletedAt days=$days 两侧判定不一致",
                    isVisibleInTrash(deletedAt, days.toLong(), now),
                    sqlVisible(deletedAt, days),
                )
            }
        }
    }

    @Test
    fun `剩余天数在两侧也一致`() {
        for (deletedAt in listOf(now, now - day, now - 3 * day, now - 3 * day - 1, 0L)) {
            val rust = remainingVisibilityDays(deletedAt, 3L, now)
            val kotlin = when {
                deletedAt <= 0 -> 0L
                deletedAt + 3 * day > now -> (deletedAt + 3 * day - now + day - 1) / day
                else -> -1L
            }
            assertEquals("deletedAt=$deletedAt 剩余天数不一致", kotlin, rust)
        }
    }

    @Test
    fun `超期不意味著不可恢复`() {
        // ⚠️ **超期只淡出，绝不物理删除**（D14）—— 可见期为 false，但数据仍在
        assertFalse(isVisibleInTrash(now - 10 * day, 3L, now))
        // 剩余天数为负 → 渲染时淡出，恢复按钮仍然可用
        assertTrue(remainingVisibilityDays(now - 10 * day, 3L, now) < 0)
    }

    @Test
    fun `默认可见期是 3 天`() {
        assertEquals(3, DEFAULT_TRASH_VISIBLE_DAYS)
    }
}
