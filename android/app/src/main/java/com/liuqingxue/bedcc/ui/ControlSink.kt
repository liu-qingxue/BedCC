package com.liuqingxue.bedcc.ui

import com.liuqingxue.bedcc.network.InputClient
import com.liuqingxue.bedcc.network.UdpClient

/**
 * 输出接口：Proto UI 只负责「产生了什么事件」，不关心怎么送到电脑。
 *
 * 采用状态式语义（down/up），修饰键与普通键一视同仁。
 * 组合效果（Ctrl+C、Ctrl+拖动）由服务端根据「此刻哪些键按着」计算，
 * 前端不拼装任何组合字符串。
 */
interface ControlSink {
    fun move(dx: Double, dy: Double)
    fun scroll(dy: Double)

    /** 鼠标按钮：name 为 left / right / middle */
    fun button(name: String, down: Boolean)

    /** 键盘按键：name 用服务端约定的键名，如 a / Return / Shift_L */
    fun key(name: String, down: Boolean)
}

/** 预览用空实现 */
object NoopSink : ControlSink {
    override fun move(dx: Double, dy: Double) = Unit
    override fun scroll(dy: Double) = Unit
    override fun button(name: String, down: Boolean) = Unit
    override fun key(name: String, down: Boolean) = Unit
}

/**
 * 真实输出。Wi-Fi 直连时鼠标移动与滚动走 UDP，其余走 WebSocket / 蓝牙。
 */
class ClientSink(
    private val client: InputClient,
    private val udp: UdpClient? = null,
) : ControlSink {

    override fun move(dx: Double, dy: Double) {
        if (udp != null) udp.sendMove(dx, dy) else client.sendMove(dx, dy)
    }

    override fun scroll(dy: Double) {
        if (udp != null) udp.sendScroll(dy) else client.sendScroll(dy)
    }

    override fun button(name: String, down: Boolean) = client.sendButton(name, down)

    override fun key(name: String, down: Boolean) = client.sendKeyEvent(name, down)
}
