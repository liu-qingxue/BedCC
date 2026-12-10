package com.liuqingxue.bedcc.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Shift 组合的显示与执行。
 *
 * 这里区分两件容易混淆的事：
 *   执行：Shift+[ 是两个真实事件（Shift_L down、BracketLeft down）
 *   显示：它打出来的东西是 { —— 而 { 本身并不是一个键
 */
class ShiftDisplayTest {

    private class RecordingSink : ControlSink {
        val events = mutableListOf<String>()
        override fun move(dx: Double, dy: Double) = Unit
        override fun scroll(dy: Double) = Unit
        override fun button(name: String, down: Boolean) = Unit
        override fun key(name: String, down: Boolean) {
            events += "$name:${if (down) "down" else "up"}"
        }
    }

    @Test
    fun `Shift 加数字显示成对应符号`() {
        assertEquals("!", compactBindingLabel(KeyBinding("Shift+1", listOf("Shift_L", "1"))))
        assertEquals("@", compactBindingLabel(KeyBinding("Shift+2", listOf("Shift_L", "2"))))
        assertEquals(")", compactBindingLabel(KeyBinding("Shift+0", listOf("Shift_L", "0"))))
    }

    @Test
    fun `Shift 加中括号显示成花括号`() {
        assertEquals("{", compactBindingLabel(KeyBinding("Shift+[", listOf("Shift_L", "BracketLeft"))))
        assertEquals("}", compactBindingLabel(KeyBinding("Shift+]", listOf("Shift_L", "BracketRight"))))
    }

    @Test
    fun `Shift 加字母显示成大写`() {
        assertEquals("A", compactBindingLabel(KeyBinding("Shift+a", listOf("Shift_L", "a"))))
        assertEquals("Z", compactBindingLabel(KeyBinding("Shift+z", listOf("Shift_L", "z"))))
    }

    /** 副键只显示主键，修饰键由颜色表达 */
    @Test
    fun `多修饰键只显示主键`() {
        assertEquals(
            "v",
            compactBindingLabel(KeyBinding("Ctrl+Shift+v", listOf("Control_L", "Shift_L", "v"))),
        )
        assertEquals(
            "v",
            compactBindingLabel(KeyBinding("Ctrl+V", listOf("Control_L", "v"))),
        )
    }

    @Test
    fun `单键绑定原样显示`() {
        assertEquals("F5", compactBindingLabel(KeyBinding.single("F5", "F5")))
        // 主键是键名，显示成对应的字符
        assertEquals("[", compactBindingLabel(KeyBinding.single("[", "BracketLeft")))
    }

    // ---- 执行侧：面板上按着的 Shift 不能被单键绑定清掉 ----

    /** 这是「Shift+[ 打不出花括号」的根因 */
    @Test
    fun `单键绑定保留面板上按着的 Shift`() {
        val sink = RecordingSink()
        val state = KeyboardState().apply { shift = true }

        // 面板上 Shift 已锁定，此时点一个单键槽位 [ 
        pressBinding(KeyBinding.single("[", "BracketLeft"), state, sink)

        assertEquals(
            "单键绑定不该清理已有的修饰键",
            listOf("BracketLeft:down"),
            sink.events,
        )
        assertEquals("Shift 状态必须保留", true, state.shift)
    }

    @Test
    fun `组合键仍然清理残留修饰键`() {
        val sink = RecordingSink()
        val state = KeyboardState().apply { shift = true; ctrl = true }

        pressBinding(KeyBinding("Alt+F1", listOf("Alt_L", "F1")), state, sink)

        // 先收回 Shift、Ctrl，再压 Alt 和 F1
        assertEquals(
            listOf("Shift_L:up", "Control_L:up", "Alt_L:down", "F1:down"),
            sink.events,
        )
        assertEquals(false, state.shift)
        assertEquals(false, state.ctrl)
    }
}
