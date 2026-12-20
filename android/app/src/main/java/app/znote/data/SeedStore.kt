package app.znote.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * **恢复码的本机保管** —— S22 首次设置向导第 ② 步生成后立刻落盘。
 *
 * ## 为什么不能明文存
 *
 * 恢复码（12 词）**就是 root seed 本身** —— 谁拿到它，谁就能解开这台设备上的库
 * （`SPEC-core-crypto.md` §1.1）。放进 SharedPreferences 明文 = 任何拿到
 * 设备备份 / root / 调试桥的人都直接拿到密钥。
 *
 * 所以密文用 **AndroidKeyStore 里的 AES-256-GCM 密钥**包裹：
 * - 密钥材料**不出 Keystore**（进程只拿到句柄）→ 密文被拷走也解不开；
 * - 密钥**固定 alias**（[KEY_ALIAS]）→ 每次启动拿的是同一把，
 *   `load()` 才能把它解回来。别名带 `v1`：将来换算法 / 换 alias 时**旧密文仍可读**。
 * - 这也正是 `SPEC-core-crypto.md` 的分工：**Keystore 只用于保护本地 seed**，
 *   派生（`k_data` / `k_auth`）仍然全在 Rust。
 *
 * ## 三条硬约束
 *
 * 1. **任何异常都不能崩** —— 存 / 取失败返回 `false` / `null`（Keystore 在部分 ROM 上
 *    会因系统升级 / 锁屏凭据变更让密钥失效）。首次启动判定靠 `hasSeed()`，
 *    它在失败时也必须给得出答案（宁可当「没有」也不能让 App 起不来）。
 * 2. **恢复码 / 密文一律不进日志**（`CLAUDE.md` §7.2）—— 本类**没有任何 `Log` 调用**，
 *    也不把异常信息拼进返回值。
 * 3. **不提供「导出明文」以外的旁路** —— 没有剪贴板、没有文件、没有 Intent。
 *
 * 存储形态：`SharedPreferences` 里一个 base64 字符串 = `IV(12) || 密文(GCM 含 tag)`。
 */
class SeedStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /**
     * 本机是否已经存过恢复码。
     *
     * ⚠️ 判据是「**密文在不在**」，不是「能不能解开」——
     *    首次启动判定要在几十毫秒内给出答案，不该在这里做 Keystore 解密。
     *    解不开时 [load] 返回 `null`，调用方自己决定怎么兜。
     */
    fun hasSeed(): Boolean = runCatching {
        !prefs.getString(KEY_SEED, null).isNullOrEmpty()
    }.getOrDefault(false)

    /**
     * 用 Keystore 密钥加密后存下恢复码。
     *
     * @param mnemonic 12 词恢复码（明文只在内存里过一遍，不落日志）
     * @return 是否**真的写进去了** —— 走 `commit()`（同步落盘）而不是 `apply()`：
     *         这是 seed，用户下一步就会被要求「抄下来」，写丢了等于给了一串作废的码。
     */
    fun save(mnemonic: String): Boolean {
        if (mnemonic.isBlank()) return false
        return runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, secretKey(create = true))
            val iv = cipher.iv
            // ⚠️ IV 长度不是 12 就不存 —— load() 按 12 字节切，存下去等于存了个解不开的密文
            if (iv == null || iv.size != IV_LEN) return false
            val ct = cipher.doFinal(mnemonic.toByteArray(Charsets.UTF_8))
            val blob = iv + ct
            prefs.edit()
                .putString(KEY_SEED, Base64.encodeToString(blob, Base64.NO_WRAP))
                .commit()
        }.getOrDefault(false)
    }

    /**
     * 取回恢复码；**没有 / 解不开都返回 `null`**（不抛、不崩）。
     */
    fun load(): String? = runCatching {
        val raw = prefs.getString(KEY_SEED, null)
        if (raw.isNullOrEmpty()) return null
        val blob = Base64.decode(raw, Base64.NO_WRAP)
        // IV(12) + 至少 16 字节 GCM tag → 比这短的一定不是我们写的密文
        if (blob.size <= IV_LEN + GCM_TAG_BYTES) return null
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(
            Cipher.DECRYPT_MODE,
            secretKey(create = false) ?: return null,
            GCMParameterSpec(GCM_TAG_BITS, blob, 0, IV_LEN),
        )
        String(cipher.doFinal(blob, IV_LEN, blob.size - IV_LEN), Charsets.UTF_8)
    }.getOrNull()

    /**
     * 取 Keystore 里的 AES 密钥；[create] 为真时**没有就生成一把**。
     *
     * ⚠️ **不设 `setUserAuthenticationRequired`** —— 那会让 `load()` 需要用户解锁 / 生物识别，
     *    而首次启动判定与向导渲染不该被锁屏挡住。
     */
    private fun secretKey(create: Boolean): SecretKey? {
        val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)
            ?.secretKey
            ?.let { return it }
        if (!create) return null
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(KEY_BITS)
                .build(),
        )
        return generator.generateKey()
    }

    companion object {
        /** SharedPreferences 文件名。 */
        const val PREFS_NAME = "znote_seed"

        /** 键：base64(IV || 密文)。 */
        const val KEY_SEED = "seed_blob"

        /** Keystore 别名 —— 带 `v1`：换算法时新开别名，旧密文仍可按旧别名读。 */
        const val KEY_ALIAS = "znote.seed.v1"

        /** Keystore provider 名（Android 平台常量，不随版本变）。 */
        private const val KEYSTORE = "AndroidKeyStore"

        /** 变换 —— AES/GCM/NoPadding（AEAD，篡改会被 tag 校验挡住）。 */
        private const val TRANSFORMATION = "AES/GCM/NoPadding"

        /** 密钥长度（bit）。 */
        private const val KEY_BITS = 256

        /** AndroidKeyStore 的 GCM IV 恒为 12 字节（96 bit）。 */
        private const val IV_LEN = 12

        /** GCM 认证标签长度（bit）。 */
        private const val GCM_TAG_BITS = 128

        /** GCM 认证标签字节数。 */
        private const val GCM_TAG_BYTES = GCM_TAG_BITS / 8
    }
}
