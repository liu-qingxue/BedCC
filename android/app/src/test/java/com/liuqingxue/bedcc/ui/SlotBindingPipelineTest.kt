package com.liuqingxue.bedcc.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

/**
 * 配置 → 布局 → 执行 的完整链路测试。
 *
 * 单测覆盖了 dispatch 的序列，但如果「配置里的组合键根本没进到 KeySpec」，
 * 那些测试依然全绿，真机上却什么也不发。这个类专门堵这个缺口。
 */
class SlotBindingPipelineTest {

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
    fun `配置里的组合键能进到布局`() {
        val config = SlotConfig(
            bindings = mapOf(
                Slots.functionRow(0) to KeyBinding("Ctrl+V", listOf("Control_L", "v")),
            )
        )
        val layout = buildKeyboard(config)
        val spec = layout.keys.first { it.slotId == Slots.functionRow(0) }.spec

        assertEquals("Ctrl+V", spec.label)
        assertNotNull("槽位键必须带着 binding，否则 dispatch 走的是普通键分支", spec.binding)
        assertEquals(listOf("Control_L"), spec.binding!!.modifiers)
        assertEquals("v", spec.binding!!.primaryKey)
    }

    @Test
    fun `从布局取出的键能正确执行组合`() {
        val config = SlotConfig(
            bindings = mapOf(
                Slots.functionRow(0) to KeyBinding("Ctrl+Shift+V", listOf("Control_L", "Shift_L", "v")),
            )
        )
        val layout = buildKeyboard(config)
        val spec = layout.keys.first { it.slotId == Slots.functionRow(0) }.spec

        val sink = RecordingSink()
        pressBinding(spec.binding!!, KeyboardState(), sink)
        releaseBinding(spec.binding!!, sink)

        assertEquals(
            listOf(
                "Control_L:down", "Shift_L:down",
                "v:down", "v:up",
                "Shift_L:up", "Control_L:up",
            ),
            sink.events,
        )
    }

    @Test
    fun `默认配置也能走通完整链路`() {
        val layout = buildKeyboard(DefaultSlots)
        val spec = layout.keys.first { it.slotId == Slots.functionRow(0) }.spec
        assertEquals("Ins", spec.label)
        assertNotNull(spec.binding)

        val sink = RecordingSink()
        pressBinding(spec.binding!!, KeyboardState(), sink)
        releaseBinding(spec.binding!!, sink)
        assertEquals(listOf("Insert:down", "Insert:up"), sink.events)
    }
}

/**
 * 右侧槽位区曾经直接渲染 FunctionColumn 里的静态键，配置完全没被读取 ——
 * 表现是「填了组合键，按下去只发主键」。这类问题的根源是渲染路径绕过了
 * 配置，而不是 dispatch 有问题，所以必须单独验证右侧这条路。
 */
class SideSlotPipelineTest {

    @Test
    fun `右侧槽位按配置渲染`() {
        val config = SlotConfig(
            bindings = mapOf(
                Slots.sideColumn(0) to KeyBinding("Ctrl+V", listOf("Control_L", "v")),
            )
        )
        val spec = config.toSpec(Slots.sideColumn(0))
        assertEquals("Ctrl+V", spec.label)
        assertEquals(listOf("Control_L"), spec.binding?.modifiers)
    }

    @Test
    fun `显式清空的右侧槽位是 Empty`() {
        val cleared = SlotConfig().withBinding(Slots.sideColumn(0), null)
        assertEquals(KeyKind.Empty, cleared.toSpec(Slots.sideColumn(0)).kind)
    }

    @Test
    fun `默认配置的右侧槽位有内容`() {
        val spec = DefaultSlots.toSpec(Slots.sideColumn(0))
        assertEquals("[", spec.label)
        assertEquals(KeyKind.Action, spec.kind)
    }
}
