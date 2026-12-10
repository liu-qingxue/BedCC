package com.liuqingxue.bedcc.network

import android.content.Context

/**
 * 连接凭证与配对状态。
 *
 * 电脑公钥（hostkey）是防中继的关键：扫码时从二维码拿到并存下，
 * 之后每次连接都要求服务端出示同一把公钥，冒充者拿不到对应私钥就过不了签名环节。
 *
 * 手动输 IP 这种没有二维码的路径走首次信任（TOFU）：
 * 第一次见到的公钥会被记住，此后若变化则拒绝连接。
 */
class AuthStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** 上次连接的地址，只存主机名或 IP，端口由 SettingsStore.serverPort 单独管理 */
    var lastAddress: String
        get() = prefs.getString(KEY_ADDRESS, "") ?: ""
        set(value) = prefs.edit().putString(KEY_ADDRESS, value).apply()

    /** 电脑公钥；为空表示尚未见过任何服务端 */
    var hostKey: String?
        get() = prefs.getString(KEY_HOST, null)
        set(value) = prefs.edit().putString(KEY_HOST, value).apply()

    /** 本机公钥是否已在服务端信任库中 */
    var paired: Boolean
        get() = prefs.getBoolean(KEY_PAIRED, false)
        set(value) = prefs.edit().putBoolean(KEY_PAIRED, value).apply()

    /**
     * 核对服务端出示的公钥。
     *
     * @return true 表示身份可信（已记录且一致，或首次记录）
     */
    fun checkHostKey(presented: String): HostCheck {
        val known = hostKey
        return when {
            known.isNullOrEmpty() -> {
                hostKey = presented
                HostCheck.FirstSeen
            }
            known == presented -> HostCheck.Match
            else -> HostCheck.Changed
        }
    }

    /** 配对成功后清掉「已配对」以外的临时状态 */
    fun markPaired() {
        paired = true
    }

    /** 服务端换了密钥或被撤销信任时调用 */
    fun forgetHost() {
        prefs.edit().remove(KEY_HOST).putBoolean(KEY_PAIRED, false).apply()
    }

    enum class HostCheck {
        /** 第一次见到这把公钥，已记录 */
        FirstSeen,
        /** 与记录一致 */
        Match,
        /** 与记录不一致，可能换机也可能被中继，必须中断 */
        Changed,
    }

    companion object {
        private const val PREFS = "axon_auth"
        private const val KEY_ADDRESS = "last_address"
        private const val KEY_HOST = "host_public"
        private const val KEY_PAIRED = "paired"
    }
}
