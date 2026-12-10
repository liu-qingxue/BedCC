package com.liuqingxue.bedcc.network

import android.content.Context
import org.bouncycastle.crypto.generators.Ed25519KeyPairGenerator
import org.bouncycastle.crypto.params.Ed25519KeyGenerationParameters
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import java.security.SecureRandom

/**
 * 本机的 Ed25519 密钥对。
 *
 * 私钥只在签名时使用，永远不会出现在任何网络报文里 ——
 * 服务端只保存公钥，靠验签确认「对面这台手机」。
 *
 * 用 BouncyCastle 的 lightweight API 而非 JCA：
 * Android 系统自带的 BC provider 是裁剪版，不含 Ed25519；
 * lightweight API 直接操作 32 字节原始密钥，不涉及 PKCS#8/X.509 包装，
 * 存取与协议字段也正好一一对应。
 */
class AuthKeys(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val privateKey: Ed25519PrivateKeyParameters
    val publicHex: String

    init {
        val seed = prefs.getString(KEY_PRIVATE, null)?.let {
            runCatching { it.hexToBytes() }.getOrNull()?.takeIf { b -> b.size == 32 }
        }

        if (seed != null) {
            privateKey = Ed25519PrivateKeyParameters(seed, 0)
            publicHex = privateKey.generatePublicKey().encoded.toHex()
        } else {
            val generator = Ed25519KeyPairGenerator()
            generator.init(Ed25519KeyGenerationParameters(SecureRandom()))
            val pair = generator.generateKeyPair()
            privateKey = pair.private as Ed25519PrivateKeyParameters
            publicHex = (pair.public as Ed25519PublicKeyParameters).encoded.toHex()

            // 公钥可由私钥重新导出，因此只存种子，少一份可被改坏的冗余
            prefs.edit()
                .putString(KEY_PRIVATE, privateKey.encoded.toHex())
                .putBoolean(KEY_PAIRED, false)
                .apply()
        }
    }

    /** 对消息签名，返回 64 字节的十六进制签名。 */
    fun sign(message: ByteArray): String {
        val signer = Ed25519Signer()
        signer.init(true, privateKey)
        signer.update(message, 0, message.size)
        return signer.generateSignature().toHex()
    }

    companion object {
        private const val PREFS = "axon_auth"
        private const val KEY_PRIVATE = "ed25519_seed"
        private const val KEY_PAIRED = "paired"

        /** 验证电脑签名：signature 必须是用 hostkeyHex 对应私钥签出来的。 */
        fun verify(hostkeyHex: String, message: ByteArray, signatureHex: String): Boolean =
            runCatching {
                val pubBytes = hostkeyHex.hexToBytes()
                val sigBytes = signatureHex.hexToBytes()
                if (pubBytes.size != 32 || sigBytes.size != 64) return false

                val verifier = Ed25519Signer()
                verifier.init(false, Ed25519PublicKeyParameters(pubBytes, 0))
                verifier.update(message, 0, message.size)
                verifier.verifySignature(sigBytes)
            }.getOrDefault(false)
    }
}

internal fun ByteArray.toHex(): String {
    val out = StringBuilder(size * 2)
    for (b in this) out.append("%02x".format(b.toInt() and 0xFF))
    return out.toString()
}

internal fun String.hexToBytes(): ByteArray {
    require(length % 2 == 0) { "十六进制长度必须为偶数" }
    return ByteArray(length / 2) { i ->
        substring(i * 2, i * 2 + 2).toInt(16).toByte()
    }
}

/** 密码学用途的随机十六进制串，用于每次握手的 nonce。 */
internal fun randomHex(bytes: Int): String {
    val buf = ByteArray(bytes)
    SecureRandom().nextBytes(buf)
    return buf.toHex()
}
