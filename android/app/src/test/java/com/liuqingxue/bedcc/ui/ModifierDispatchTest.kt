package com.liuqingxue.bedcc.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 组合键执行序列的测试。
 *
 * 这一层最容易出错、也最难在真机上定位：顺序错一个位置，表现是
 * 「按了没反应」或打出意外字符，而日志里看不出任何异常。
 * 用事件序列断言，可以在改代码时立刻知道自己破坏了什么。
 */
class ModifierDispatchTest {

    /** 记录事件序列的假 sink */
    private class RecordingSink : ControlSink {
        val events = mutableListOf<String>()
        override fun move(dx: Double, dy: Double) = Unit
        override fun scroll(dy: Double) = Unit
        override fun button(name: String, down: Boolean) {
            events += "button:$name:${if (down) "down" else "up"}"
        }
        override fun key(name: String, down: Boolean) {
            events += "$name:${if (down) "down" else "up"}"
        }
    }

    /** 按下再松开，模拟一次完整点击 */
    private fun run(
        binding: KeyBinding,
        initial: KeyboardState = KeyboardState(),
    ): Pair<List<String>, KeyboardState> {
        val sink = RecordingSink()
        pressBinding(binding, initial, sink)
        releaseBinding(binding, sink)
        return sink.events to initial
    }

    @Test
    fun `单键绑定只有主键`() {
        val (events, _) = run(KeyBinding("F5", listOf("F5")))
        assertEquals(listOf("F5:down", "F5:up"), events)
    }

    /** 按住时修饰键和主键都应该保持按下，直到松开 */
    @Test
    fun `按住期间修饰键与主键都保持按下`() {
        val sink = RecordingSink()
        val binding = KeyBinding("Ctrl+V", listOf("Control_L", "v"))
        pressBinding(binding, KeyboardState(), sink)
        // 还没松开，此时应当只有两个 down
        assertEquals(listOf("Control_L:down", "v:down"), sink.events)
        // 松开后补齐 up，顺序与按下相反
        releaseBinding(binding, sink)
        assertEquals(
            listOf("Control_L:down", "v:down", "v:up", "Control_L:up"),
            sink.events,
        )
    }

    @Test
    fun `Ctrl 加 V 的序列`() {
        val (events, _) = run(KeyBinding("Ctrl+v", listOf("Control_L", "v")))
        assertEquals(
            listOf("Control_L:down", "v:down", "v:up", "Control_L:up"),
            events,
        )
    }

    @Test
    fun `Ctrl 加 Shift 加 V 的序列`() {
        val (events, _) = run(KeyBinding("Ctrl+Shift+v", listOf("Control_L", "Shift_L", "v")))
        assertEquals(
            listOf(
                "Control_L:down",
                "Shift_L:down",
                "v:down",
                "v:up",
                "Shift_L:up",
                "Control_L:up",
            ),
            events,
        )
    }

    /** 组合键前必须先清掉面板上已锁定的修饰键，否则会叠加 */
    @Test
    fun `已按下的修饰键会被先收回`() {
        val state = KeyboardState().apply {
            ctrl = true
            shift = true
        }
        val (events, finalState) = run(KeyBinding("Ctrl+v", listOf("Control_L", "v")), state)

        assertEquals(
            listOf(
                // 先收回面板上按着的两个
                "Shift_L:up",
                "Control_L:up",
                // 再执行组合键
                "Control_L:down",
                "v:down",
                "v:up",
                "Control_L:up",
            ),
            events,
        )
        // 执行完状态必须干净，不能残留
        assertEquals(false, finalState.shift)
        assertEquals(false, finalState.ctrl)
    }

    /**
     * 单键绑定保留面板上按着的修饰键 —— 这是「Shift 锁定 + 点 [ 」能打出 { 的前提。
     * 组合键才需要清理残留，因为它有自己的修饰键。
     */
    @Test
    fun `单键绑定保留已有修饰键`() {
        val state = KeyboardState().apply { alt = true }
        val (events, finalState) = run(KeyBinding("F1", listOf("F1")), state)
        assertEquals(listOf("F1:down", "F1:up"), events)
        assertEquals("Alt 状态必须保留", true, finalState.alt)
    }

    @Test
    fun `修饰键短按切换状态并发消息`() {
        val sink = RecordingSink()
        val state = KeyboardState()
        dispatch(
            spec = TopCtrl, swipedUp = false, state = state,
            modifierLocks = ModifierLockConfig(), sink = sink, onOpenSettings = {},
        )
        assertEquals(true, state.ctrl)
        assertEquals(listOf("Control_L:down"), sink.events)

        dispatch(
            spec = TopCtrl, swipedUp = false, state = state,
            modifierLocks = ModifierLockConfig(), sink = sink, onOpenSettings = {},
        )
        assertEquals(false, state.ctrl)
        assertEquals(listOf("Control_L:down", "Control_L:up"), sink.events)
    }

    @Test
    fun `离开控制页清零本地状态`() {
        val state = KeyboardState().apply { shift = true; ctrl = true }
        resetModifiersLocal(state)
        assertEquals(false, state.shift)
        assertEquals(false, state.ctrl)
        assertEquals(false, state.alt)
        assertEquals(false, state.win)
    }
}
