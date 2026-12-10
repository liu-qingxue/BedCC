package com.arium.axon.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 槽位配置的测试。
 *
 * 这一层是纯逻辑，不出图、不依赖 Android，所以能跑得很快，
 * 而且能把「默认值是否符合约定」「序列化会不会丢数据」这类问题
 * 在编译阶段之后立刻暴露。
 */
class SlotConfigTest {

    @Test
    fun `默认配置的 F 行符合约定`() {
        val expected = listOf("Ins", "Home", "PgUp", "Del", "End", "PgDn", "PrtSc")
        expected.forEachIndexed { i, label ->
            assertEquals(
                "第 $i 格应该是 $label",
                label,
                DefaultSlots[Slots.functionRow(i)]?.label,
            )
        }
        // 第 7~9 格留空
        (7..9).forEach { i ->
            assertNull("第 $i 格应该为空", DefaultSlots[Slots.functionRow(i)])
        }
        assertEquals("F11", DefaultSlots[Slots.functionRow(10)]?.label)
        assertEquals("F12", DefaultSlots[Slots.functionRow(11)]?.label)
    }

    @Test
    fun `默认配置的右侧槽位是 8 个字符键`() {
        val labels = (0..7).mapNotNull { DefaultSlots[Slots.sideColumn(it)]?.label }
        assertEquals(8, labels.size)
        assertEquals(
            listOf("[", "]", "\\", ";", "'", ",", ".", "/"),
            labels,
        )
    }

    @Test
    fun `Q 到 P 的上滑是 F1 到 F10`() {
        "qwertyuiop".forEachIndexed { i, ch ->
            val binding = DefaultSlots[Slots.direction(ch.toString(), SwipeDir.Up)]
            assertEquals("F${i + 1}", binding?.primaryKey)
        }
    }

    @Test
    fun `组合键拆出修饰键与主键`() {
        val b = KeyBinding("Ctrl+C", listOf("Control_L", "c"))
        assertEquals(listOf("Control_L"), b.modifiers)
        assertEquals("c", b.primaryKey)
    }

    @Test
    fun `单键没有修饰键`() {
        val b = KeyBinding.single("F5", "F5")
        assertTrue(b.modifiers.isEmpty())
        assertEquals("F5", b.primaryKey)
    }

    @Test
    fun `空键序列被拒绝`() {
        try {
            KeyBinding("坏数据", emptyList())
            throw AssertionError("应当拒绝空键序列")
        } catch (e: IllegalArgumentException) {
            // 预期
        }
    }

    @Test
    fun `覆盖与清除绑定`() {
        val base = SlotConfig()
        val withOne = base.withBinding(Slots.functionRow(0), KeyBinding.single("F1", "F1"))
        assertEquals("F1", withOne[Slots.functionRow(0)]?.label)

        val cleared = withOne.withBinding(Slots.functionRow(0), null)
        assertNull(cleared[Slots.functionRow(0)])
    }

    @Test
    fun `序列化往返不丢数据`() {
        val roundTrip = SlotCodec.decode(SlotCodec.encode(DefaultSlots))
        assertEquals(DefaultSlots, roundTrip)
    }

    @Test
    fun `坏数据回落到默认配置`() {
        assertEquals(DefaultSlots, SlotCodec.decode("{{{ 不是 json"))
        assertEquals(DefaultSlots, SlotCodec.decode(null))
        assertEquals(DefaultSlots, SlotCodec.decode(""))
    }

    @Test
    fun `未知字段被忽略而不是报错`() {
        val raw = """{"bindings":{},"future_field":42}"""
        val decoded = SlotCodec.decode(raw)
        assertTrue(decoded.bindings.isEmpty())
    }
}
