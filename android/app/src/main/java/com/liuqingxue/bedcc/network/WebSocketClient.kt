package com.liuqingxue.bedcc.network

import com.liuqingxue.bedcc.BuildConfig
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.Response
import org.json.JSONObject
import java.util.concurrent.TimeUnit
class WebSocketClient(
    private val listener: WebSocketConnectionListener,
    private val authKeys: AuthKeys,
    private val authStore: AuthStore,
) : InputClient {
    private var serverIp: String = ""
    override fun getServerIp(): String {
        return serverIp
    }

    /** 服务端在 challenge 里出示的公钥，用于验证 authok 的签名 */
    private var hostKey: String = ""
    /** 本次握手自生成的 nonce，服务端必须对它签名 */
    private var pendingNonce: String = ""
    /** 本次连接携带的配对码；为空表示走已配对设备的挑战应答 */
    private var pairCode: String? = null
    private var client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .writeTimeout(0, TimeUnit.MILLISECONDS)
        .build()
    private var webSocket: WebSocket? = null
    interface WebSocketConnectionListener {
        fun onConnected()
        fun onDisconnected()
        fun onError(message: String)

        /**
         * 两端版本不一致。不中断连接，只是提醒用户。
         *
         * @param serverIsNewer true 表示服务端更新，该更新电脑端；
         *                      false 表示本机更新，该更新手机 App
         */
        fun onVersionMismatch(serverVersion: String, serverIsNewer: Boolean) {}
    }
    /**
     * @param pairCode 配对码；已配对设备传 null 走挑战应答
     */
    fun connect(url: String, pairCode: String? = null) {
        this.pairCode = pairCode?.trim()?.takeIf { it.isNotEmpty() }
        hostKey = ""
        pendingNonce = ""
        try {
            val uri = java.net.URI(url)
            serverIp = uri.host ?: ""
            // 先按「同端口」假设，hello 会带来权威值
            udpPort = if (uri.port > 0) uri.port else 0
        } catch (e: Exception) {
            serverIp = ""
            udpPort = 0
        }
        val request = Request.Builder().url(url).build()
        // 上一轮连接（尤其是端口扫描时的那个）可能有回调还在路上，
        // 不取消掉就会在扫描结束后冒出一条莫名其妙的失败提示
        webSocket?.cancel()
        webSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                // 真正的「已连接」要等认证通过，这里不发 onConnected
            }
            override fun onMessage(webSocket: WebSocket, text: String) {
                if (webSocket !== this@WebSocketClient.webSocket) return
                try {
                    handleMessage(webSocket, JSONObject(text))
                } catch (e: Exception) {
                    listener.onError("响应解析失败：${e.message}")
                }
            }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (webSocket !== this@WebSocketClient.webSocket) return
                listener.onDisconnected()
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                // 端口扫描会连续建多条连接，旧连接失败时新一轮可能已开始；
                // 只处理仍然是最新的那条，否则会弹出无法归因的错误
                if (webSocket !== this@WebSocketClient.webSocket) return
                listener.onError(t.message ?: "Connection Failure")
            }
        })
    }
    /**
     * 认证握手。三步走完才算连上：
     *   1. 服务端 challenge → 核对 hostkey，回 auth 或 pair
     *   2. 服务端 authok → 用 hostkey 验证它对我们 nonce 的签名
     *   3. 服务端 hello → 记录 UDP 端口，通知上层可以进入控制页
     */
    private fun handleMessage(webSocket: WebSocket, json: JSONObject) {
        when (json.optString("type")) {
            "challenge" -> {
                hostKey = json.optString("hostkey")
                val serverNonce = json.optString("nonce")

                when (authStore.checkHostKey(hostKey)) {
                    AuthStore.HostCheck.Changed -> {
                        listener.onError("电脑身份与上次不一致，可能被冒充。请在设置里清除信任后重新扫码。")
                        webSocket.close(4001, "host key changed")
                        return
                    }
                    else -> Unit
                }

                pendingNonce = randomHex(16)
                val payload = JSONObject()
                if (pairCode != null) {
                    payload.put("type", "pair")
                    payload.put("code", pairCode)
                } else {
                    payload.put("type", "auth")
                    payload.put("sig", authKeys.sign(serverNonce.toByteArray()))
                }
                payload.put("pubkey", authKeys.publicHex)
                payload.put("nonce", pendingNonce)
                // 带上本机版本，供服务端对比两端是否一致
                payload.put("version", BuildConfig.VERSION_NAME)
                webSocket.send(payload.toString())
            }

            "authok" -> {
                val sig = json.optString("sig")
                if (!AuthKeys.verify(hostKey, pendingNonce.toByteArray(), sig)) {
                    listener.onError("电脑签名校验失败，连接不可信")
                    webSocket.close(4002, "bad host signature")
                    return
                }
                authStore.markPaired()
                // 认证过关，但还不算连上：真正的确认在随后的 hello
            }

            "authfail" -> {
                val reason = json.optString("reason").ifEmpty { "认证失败" }
                // 配对码过期时清掉配对标记，下一次会重新走配对
                if (reason.contains("配对码")) authStore.paired = false
                listener.onError(reason)
                webSocket.close(4003, "auth failed")
            }

            "hello" -> {
                // hello 是服务端认可连接的最终标志：
                // Wi-Fi 走 authok → hello，USB 免鉴权直接 hello。
                // 把「已连接」挂在这里，两条路径才都能进控制页。
                if (json.optString("app") != "bedcc") {
                    listener.onError("对面不是 BedCC 服务端")
                    webSocket.close(4004, "not bedcc")
                    return
                }
                udpPort = json.optInt("udp", 0)

                // 版本不一致不断开，只提示该更新哪一边（总是低的那一边）
                val serverVersion = json.optString("version")
                if (serverVersion.isNotEmpty()) {
                    compareSemver(serverVersion, BuildConfig.VERSION_NAME)?.let { cmp ->
                        if (cmp > 0) {
                            listener.onVersionMismatch(serverVersion, serverIsNewer = true)
                        } else if (cmp < 0) {
                            listener.onVersionMismatch(serverVersion, serverIsNewer = false)
                        }
                    }
                }

                listener.onConnected()
            }
        }
    }

    /**
     * UDP 端口。默认取 URL 里的端口（服务端让 TCP 与 UDP 共用同一个号），
     * hello 到达后以服务端声明的为准 —— 端口回退时这两个才可能不同。
     */
    private var udpPort: Int = 0

    override fun getUdpPort(): Int = udpPort

    override fun disconnect() {
        webSocket?.close(1000, "Normal Close")
        webSocket = null
        try {
            client.connectionPool.evictAll()
        } catch (e: Exception) {
        }
    }
    fun send(message: String) {
        webSocket?.send(message)
    }
    override fun sendMove(dx: Double, dy: Double) {
        send("{\"type\":\"move\",\"dx\":$dx,\"dy\":$dy}")
    }
    override fun sendClick(button: String) {
        send("{\"type\":\"click\",\"button\":\"$button\"}")
    }
    override fun sendMouseDown(button: String) {
        send("{\"type\":\"mousedown\",\"button\":\"$button\"}")
    }
    override fun sendMouseUp(button: String) {
        send("{\"type\":\"mouseup\",\"button\":\"$button\"}")
    }
    override fun sendScroll(dy: Double) {
        send("{\"type\":\"scroll\",\"dy\":$dy}")
    }
    override fun sendType(text: String) {
        val escaped = text.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")
        send("{\"type\":\"type\",\"text\":\"$escaped\"}")
    }
    override fun sendKey(key: String) {
        send("{\"type\":\"key\",\"key\":\"$key\"}")
    }
    override fun sendKeyCombo(modifier: String, key: String) {
        send("{\"type\":\"keycombo\",\"modifier\":\"$modifier\",\"key\":\"$key\"}")
    }

    override fun sendKeyEvent(key: String, down: Boolean) {
        send("{\"type\":\"key\",\"key\":\"$key\",\"down\":$down}")
    }

    override fun sendButton(button: String, down: Boolean) {
        send("{\"type\":\"button\",\"button\":\"$button\",\"down\":$down}")
    }
}
