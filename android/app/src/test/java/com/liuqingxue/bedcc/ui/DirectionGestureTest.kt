package com.liuqingxue.bedcc.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 方向副键的执行。
 *
 * 滑动触发的是「一次完整的按下+松开」，不是按住 —— 副键本身可能有自己的
 * 修饰键，按住语义会让人分不清到底哪个状态在生效。
 */
class DirectionGestureTest {

    private class RecordingSink : ControlSink {
        val events = mutableListOf<String>()
        override fun move(dx: Double, dy: Double) = Unit
        override fun scroll(dy: Double) = Unit
        override fun button(name: String, down: Boolean) = Unit
        override fun key(name: String, down: Boolean) {
            events += "$name:${if (down) "down" else "up"}"
        }
    }

    /** 模拟手势层：按方向取绑定并执行 */
    private fun swipe(spec: KeySpec, dir: SwipeDir): List<String> {
        val sink = RecordingSink()
        val binding = when (dir) {
            SwipeDir.Up -> spec.dirUp
            SwipeDir.Down -> spec.dirDown
            SwipeDir.Left -> spec.dirLeft
            SwipeDir.Right -> spec.dirRight
        }
        if (binding != null) {
            pressBinding(binding, KeyboardState(), sink)
            releaseBinding(binding, sink)
        }
        return sink.events
    }

    private fun keyOf(label: String, config: SlotConfig = DefaultSlots) =
        buildKeyboard(config).keys.first { it.spec.label == label }.spec

    @Test
    fun `q 上滑执行大写`() {
        assertEquals(
            listOf("Shift_L:down", "q:down", "q:up", "Shift_L:up"),
            swipe(keyOf("q"), SwipeDir.Up),
        )
    }

    @Test
    fun `数字 1 右滑执行 F1`() {
        assertEquals(listOf("F1:down", "F1:up"), swipe(keyOf("1"), SwipeDir.Right))
    }

    @Test
    fun `数字 1 上滑执行 Shift 加 1`() {
        assertEquals(
            listOf("Shift_L:down", "1:down", "1:up", "Shift_L:up"),
            swipe(keyOf("1"), SwipeDir.Up),
        )
    }

    @Test
    fun `字母上滑执行 Shift 加小写`() {
        assertEquals(
            listOf("Shift_L:down", "a:down", "a:up", "Shift_L:up"),
            swipe(keyOf("a"), SwipeDir.Up),
        )
    }

    @Test
    fun `未绑定的方向不产生事件`() {
        assertEquals(emptyList<String>(), swipe(keyOf("q"), SwipeDir.Left))
        assertEquals(emptyList<String>(), swipe(keyOf("q"), SwipeDir.Down))
        assertEquals(emptyList<String>(), swipe(keyOf("q"), SwipeDir.Right))
    }

    @Test
    fun `自定义副键能执行`() {
        val config = DefaultSlots
            .withBinding(Slots.direction("q", SwipeDir.Right), KeyBinding("Ctrl+V", listOf("Control_L", "v")))
            .withBinding(Slots.direction("q", SwipeDir.Left), KeyBinding.single("Home", "Home"))

        assertEquals(
            listOf("Control_L:down", "v:down", "v:up", "Control_L:up"),
            swipe(keyOf("q", config), SwipeDir.Right),
        )
        assertEquals(
            listOf("Home:down", "Home:up"),
            swipe(keyOf("q", config), SwipeDir.Left),
        )
    }

    @Test
    fun `右侧槽位的副键也能执行`() {
        val config = SlotConfig()
            .withBinding(Slots.sideColumn(0), KeyBinding.single("[", "BracketLeft"))
            .withBinding(Slots.direction(Slots.sideColumn(0), SwipeDir.Up), KeyBinding.single("{", "BracketLeft"))
        val spec = config.toSpec(Slots.sideColumn(0))
        assertEquals("BracketLeft:down", swipe(spec, SwipeDir.Up).first())
    }
}
