package app.znote.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.znote_core_bridge.UProperty
import uniffi.znote_core_bridge.cmpArbitrationMeta
import uniffi.znote_core_bridge.isVisibleInTrash
import uniffi.znote_core_bridge.lamportNextAfter
import uniffi.znote_core_bridge.mergeBlockDeletion
import uniffi.znote_core_bridge.mergeProperty
import uniffi.znote_core_bridge.remainingVisibilityDays

/**
 * **真调 Rust core** 的删除语义测试 —— 验证「撤销真的能撤销」。
 *
 * ## 为什么这些必须在 JVM 里测
 *
 * 撤销依赖两条 Rust 规则（`SPEC-core-model.md` §3.6.3 / §3.6.5）：
 * ① 属性级墓碑与同属性的写入**同层级** → LWW → **再写一次即复活**；
 * ② 恢复的 lamport 必须**严格大于**删除的 lamport。
 *
 * 两条都在 Rust 里（`CLAUDE.md` §3.2：Android 侧不得复制 core 的规则）→
 * Kotlin 侧只是**调用者** → 所以测「Rust 的行为」就等于测「App 的行为」。
 *
 * ⚠️ 与 [`TypeDefBridgeTest`] 同款：一旦 native 库没进 APK 或绑定没生成，
 *    测试会在 `UnsatisfiedLinkError` 上失败 —— 那正是我们要的
 *    （**静默降级成手写实现 = 假通过**）。
 */
class DeletionBridgeTest {

    private fun textValue(v: String) = uniffi.znote_core_bridge.UValue(
        kind = "Text",
        text = v,
        num = null,
        flag = null,
        list = null,
    )

    /** 一个存活的属性。 */
    private fun liveProp(lamport: Long) = UProperty(
        blockId = "b1",
        key = "due",
        value = textValue("2026-12-01"),
        lamport = lamport.toULong(),
        deviceId = "dev-a",
        instance = "inst-1",
        ts = 1_000L,
        deleted = false,
        deletedLamport = 0uL,
        deletedDevice = "",
        deletedInstance = "",
        deletedAt = 0L,
    )

    /** 一个属性级墓碑（`UProperty` 是 data class → 直接用 `copy`）。 */
    private fun tombstoneOf(p: UProperty, deletedLamport: Long) = p.copy(
        deleted = true,
        deletedLamport = deletedLamport.toULong(),
        deletedDevice = "dev-b",
        deletedInstance = "inst-1",
        deletedAt = 2_000L,
    )

    // ------------------------------------------------------------ lamport 单调性

    @Test
    fun `lamportNextAfter 严格大于传入值`() {
        assertEquals(1uL, lamportNextAfter(0uL))
        assertEquals(42uL, lamportNextAfter(41uL))
        // 阶段 A 的旧数据是墙钟毫秒量级 → 新逻辑时钟必须从它**之上**起步
        assertEquals(1_700_000_000_001uL, lamportNextAfter(1_700_000_000_000uL))
    }

    @Test
    fun `连续取 lamport 严格递增`() {
        var max = 0uL
        repeat(100) {
            val next = lamportNextAfter(max)
            assertTrue("lamport 必须严格递增：$next <= $max", next > max)
            max = next
        }
    }

    // ------------------------------------------------------------ 属性级合并

    @Test
    fun `墓碑的 lamport 更大时属性消失`() {
        val live = liveProp(10)
        val tomb = tombstoneOf(live, 20)
        val merged = mergeProperty(live, tomb)
        assertTrue("墓碑 lamport 更大 → 属性应消失", merged.deleted)
    }

    @Test
    fun `再写一次即复活`() {
        val live = liveProp(10)
        val tomb = tombstoneOf(live, 20)
        val newWrite = live.copy(lamport = 30uL, deleted = false, deletedLamport = 0uL)
        val merged = mergeProperty(tomb, newWrite)
        assertFalse("更大的 lamport 写入 → 属性必须复活", merged.deleted)
        assertEquals("2026-12-01", merged.value.text)
    }

    @Test
    fun `合并不同属性被拒绝`() {
        val a = liveProp(10)
        val b = liveProp(11).copy(key = "body")
        val error = runCatching { mergeProperty(a, b) }.exceptionOrNull()
        assertTrue("两侧不是同一属性时必须报错", error is uniffi.znote_core_bridge.BridgeException)
    }

    // ------------------------------------------------------------ 块级删除状态

    @Test
    fun `块级删除状态大者胜`() {
        val deleted = uniffi.znote_core_bridge.UBlockDeletion(
            blockId = "b1",
            deleted = true,
            deletedAt = 2_000L,
            deletedLamport = 100uL,
            deletedDevice = "dev-a",
            deletedInstance = "inst-1",
        )
        val restore = uniffi.znote_core_bridge.UBlockDeletion(
            blockId = "b1",
            deleted = false,
            deletedAt = 3_000L,
            deletedLamport = 200uL,
            deletedDevice = "dev-b",
            deletedInstance = "inst-1",
        )
        val merged = mergeBlockDeletion(deleted, restore)
        assertFalse("更大的 deleted_lamport → 恢复胜出 → 块复活", merged.deleted)
        assertEquals(200uL, merged.deletedLamport)
    }

    @Test
    fun `块级删除状态平手保持先到的值`() {
        val first = uniffi.znote_core_bridge.UBlockDeletion(
            blockId = "b1",
            deleted = true,
            deletedAt = 2_000L,
            deletedLamport = 100uL,
            deletedDevice = "dev-a",
            deletedInstance = "inst-1",
        )
        val sameMeta = uniffi.znote_core_bridge.UBlockDeletion(
            blockId = "b1",
            deleted = false,
            deletedAt = 9_000L,
            deletedLamport = 100uL,
            deletedDevice = "dev-a",
            deletedInstance = "inst-1",
        )
        val merged = mergeBlockDeletion(first, sameMeta)
        assertTrue("平手 → 保持先到的值", merged.deleted)
        assertEquals(2_000L, merged.deletedAt)
    }

    // ------------------------------------------------------------ 仲裁元信息比较

    @Test
    fun `仲裁比较器与 Rust 权威一致`() {
        // lamport 大者赢
        assertEquals(
            -1,
            cmpArbitrationMeta(10uL, "aaa", "i1", 11uL, "aaa", "i1").toInt(),
        )
        // lamport 相同 → device_id 大者赢
        assertEquals(
            -1,
            cmpArbitrationMeta(10uL, "aaa", "i1", 10uL, "bbb", "i1").toInt(),
        )
        // 全同 → 平手
        assertEquals(
            0,
            cmpArbitrationMeta(10uL, "aaa", "i1", 10uL, "aaa", "i1").toInt(),
        )
    }

    @Test
    fun `仲裁比较器对非 ASCII 设备名按 UTF-8 字节序`() {
        // ⚠️ **Rust 的 `str::cmp` 是 UTF-8 字节序，Kotlin 的 `String.compareTo` 是 UTF-16 码元序**
        //    → 非 ASCII 时结果不同 → 这条测试就是「Kotlin 侧不得自己写比较器」的证据。
        val rust = cmpArbitrationMeta(10uL, "设备乙", "i1", 10uL, "设备甲", "i1").toInt()
        assertEquals("Rust 的字节序：'乙'(U+4E59) > '甲'(U+7532)", -1, rust)
    }

    // ------------------------------------------------------------ 回收站可见期

    @Test
    fun `回收站可见期边界`() {
        val now = 1_700_000_000_000L
        val day = 86_400_000L
        // 刚删除 → 可见
        assertTrue(isVisibleInTrash(now, 3L, now))
        // 恰好到期 → 不可见（规则是 `deleted_at + 可见期 > now`）
        assertFalse(isVisibleInTrash(now - 3 * day, 3L, now))
        // 过期 1 毫秒 → 仍可见
        assertTrue(isVisibleInTrash(now - 3 * day + 1, 3L, now))
        // 从未删除 → 不在回收站
        assertFalse(isVisibleInTrash(0L, 3L, now))
    }

    @Test
    fun `回收站剩余天数向上取整`() {
        val now = 1_700_000_000_000L
        val day = 86_400_000L
        assertEquals(2L, remainingVisibilityDays(now - day, 3L, now))
        assertEquals(1L, remainingVisibilityDays(now - 3 * day + 1, 3L, now))
        assertEquals(-1L, remainingVisibilityDays(now - 3 * day, 3L, now))
        assertEquals(0L, remainingVisibilityDays(0L, 3L, now))
    }
}
