package app.znote.core

import uniffi.znote_core_bridge.recoveryGenerate
import uniffi.znote_core_bridge.recoveryValidate

/**
 * 恢复码的生成与校验 —— **走 Rust core**（`core-bridge` 的 UniFFI 绑定）。
 *
 * ## 为什么不在 Kotlin 里写
 *
 * 恢复码是 **BIP39 助记词**（`SPEC-core-crypto.md` §1.1）：12 词 = 128 bit 熵 +
 * 校验和，词表与校验和规则都在 `core-crypto` 的 `RootSeed`（`bip39` crate）里。
 * Android 侧再写一套 = 第二份实现，两边的词表 / 校验和只要差一位，
 * 用户抄下来的码就再也解不开 —— `CLAUDE.md` §3.2 明令禁止复制 core 的规则。
 *
 * ## 安全边界（`CLAUDE.md` §7.2）
 *
 * 恢复码 = seed 本身 → **不得写进日志 / 剪贴板 / 崩溃上报**。
 * 本类**不记录任何东西**：失败就是 `null` / `false`，异常信息也不外传
 * （`BridgeException` 的文案虽然不含密钥，但把它带出去没有收益）。
 */
object RecoveryBridge {

    /**
     * 生成一条新的 12 词恢复码。
     *
     * @return 恢复码；**熵源不可用 / 绑定层出错时返回 `null`**（调用方进「生成失败」态，可重试）
     */
    fun generate(): String? = runCatching { recoveryGenerate() }.getOrNull()

    /**
     * 校验一串词是否是合法的 12 词 BIP39 恢复码（词数 + 词表 + 校验和）。
     *
     * ⚠️ 向导里的**抽查**不走这里 —— 抽查比的是「用户抄的词和屏幕上的词是否一致」，
     *    而这里判的是「这串词本身是不是一条合法助记词」。两者用途不同，不要互相替代。
     */
    fun validate(mnemonic: String): Boolean =
        runCatching { recoveryValidate(mnemonic) }.getOrDefault(false)
}
