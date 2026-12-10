package com.liuqingxue.bedcc.network
interface InputClient {
    fun sendMove(dx: Double, dy: Double)
    fun sendScroll(dy: Double)
    fun sendClick(button: String)
    fun sendMouseDown(button: String)
    fun sendMouseUp(button: String)
    fun sendType(text: String)
    fun sendKey(key: String)
    fun sendKeyCombo(modifier: String, key: String)

    /**
     * 状态式按键事件：修饰键与普通键一视同仁。
     * 组合效果（Ctrl+C）由服务端根据当前按下的键计算，不在协议层拼装。
     */
    fun sendKeyEvent(key: String, down: Boolean)

    /** 状态式鼠标按钮事件，按下与释放跨越中间的所有移动 */
    fun sendButton(button: String, down: Boolean)

    fun disconnect()
    fun getServerIp(): String

    /** 服务端告知的 UDP 端口；0 表示该连接方式不带 UDP（蓝牙 / USB） */
    fun getUdpPort(): Int
}
