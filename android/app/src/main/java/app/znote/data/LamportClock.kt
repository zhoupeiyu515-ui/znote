package app.znote.data

import uniffi.znote_core_bridge.lamportNextAfter

/**
 * 本地 lamport 时钟 —— **规则在 Rust**（`core-model::merge::LamportClock`）。
 *
 * ## 为什么不用墙钟
 *
 * `SPEC-core-model.md` §3.6.5：属性级撤销 = 「再写一次该属性（**新 lamport**）」，
 * §3.6.3：墓碑与写入按 `(lamport, device_id, instance)` 仲裁 → **恢复必须严格大于删除**。
 *
 * 墙钟毫秒做不到：
 * - **同毫秒**删除再恢复 → lamport 相等 → 平手 → 撤销行为不确定；
 * - **时钟回拨** → 恢复的 lamport 小于删除 → **撤销失效**（用户点「撤销」没反应）。
 *
 * 后者违反 `CLAUDE.md` §7.2「禁止用墙钟时间做唯一仲裁依据」。
 *
 * ## 持久化
 *
 * **以数据库为真相**：启动时从 `MAX(lamport, deleted_lamport)` 恢复，
 * 之后每次写入把 `maxSeen` 抬到新值 → 进程重启后不回退
 * （`LamportClock::restore` 的语义）。
 *
 * ⚠️ **旧数据兼容**：阶段 A 的 `lamport` 用的是墙钟毫秒（≈ 1.77e12）。
 *    新的逻辑时钟从那个值**之上**起步 → 旧数据不会被新写入压制 ✓
 *    （数值大不代表「对」，只代表「更晚」—— 仲裁只看相对大小）。
 */
class LamportClock(initialMax: Long) {

    /** 已观察到的最大 lamport（u64 语义；Kotlin 用 Long 承载，够用）。 */
    private var maxSeen: Long = initialMax.coerceAtLeast(0)

    /**
     * 下一个 lamport —— **严格大于**此前所有值。
     *
     * ⚠️ 规则在 Rust（`lamportNextAfter`）—— Kotlin 侧**不复制**这条逻辑
     *    （`CLAUDE.md` §3.2「Android 侧不得复制实现 core 的规则」）。
     */
    // ⚠️ 并发：主线程直接调用与 IO 协程（withContext(Dispatchers.IO)）会同时读写 maxSeen。
    //    `next()` 的「读 maxSeen → 算新值 → 写回」必须原子，否则两次写入拿到同一个 lamport
    //    → 仲裁平手（`(lamport, device, instance)` 里 device/instance 也相同 → 结果不确定）。
    @Synchronized
    fun next(): Long {
        val n = lamportNextAfter(maxSeen.toULong()).toLong()
        maxSeen = n
        return n
    }

    /**
     * 观察一个远端值（阶段 C 同步用）—— **只抬不降**。
     */
    @Synchronized
    fun observe(remote: Long) {
        if (remote > maxSeen) maxSeen = remote
    }

    /** 当前已知的最大 lamport —— 供持久化用。 */
    @Synchronized
    fun currentMax(): Long = maxSeen
}
