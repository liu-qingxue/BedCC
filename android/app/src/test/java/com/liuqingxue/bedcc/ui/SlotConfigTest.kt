package com.liuqingxue.bedcc.ui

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
    fun `字母的上滑是它的大写`() {
        "qwertyuiopasdfghjklzxcvbnm".forEach { ch ->
            val binding = DefaultSlots[Slots.direction(ch.toString(), SwipeDir.Up)]
            assertEquals(ch.uppercase(), binding?.label)
            assertEquals(listOf("Shift_L", ch.toString()), binding?.keys)
        }
    }

    @Test
    fun `数字的右滑是 F1 到 F10`() {
        "1234567890".forEachIndexed { i, ch ->
            val binding = DefaultSlots[Slots.direction(ch.toString(), SwipeDir.Right)]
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
        val original = DefaultSlots.withBinding(Slots.functionRow(0), null)
        val roundTrip = SlotCodec.decode(SlotCodec.encode(original))
        assertEquals(original.bindings, roundTrip.bindings)
        assertEquals(original.cleared, roundTrip.cleared)
    }

    @Test
    fun `坏数据回落到空配置并从默认值取内容`() {
        listOf("{{{ 不是 json", null, "").forEach { raw ->
            val config = SlotCodec.decode(raw)
            assertTrue("空配置不应带用户绑定", config.bindings.isEmpty())
            assertEquals("Ins", config[Slots.functionRow(0)]?.label)
        }
    }

    /** 清空过的槽位不会被默认值补回来 */
    @Test
    fun `显式清空的槽位不复活`() {
        val cleared = SlotConfig().withBinding(Slots.functionRow(0), null)
        assertNull(cleared[Slots.functionRow(0)])
        val round = SlotCodec.decode(SlotCodec.encode(cleared))
        assertNull(round[Slots.functionRow(0)])
    }

    /** 值等于已知旧默认值的条目，读取时回落到当前默认 */
    @Test
    fun `旧快照残留被忽略`() {
        val old = """{"bindings":{"q.up":{"label":"F1","keys":["F1"]}}}"""
        val config = SlotCodec.decode(old)
        assertEquals("Q", config[Slots.direction("q", SwipeDir.Up)]?.label)
    }

    /** 用户真正改过的条目不受迁移影响 */
    @Test
    fun `用户自定义原样保留`() {
        val old = """
            {"bindings":{
              "q.up":{"label":"F1","keys":["F1"]},
              "f0":{"label":"F7","keys":["F7"]},
              "r0":{"label":"Esc","keys":["Escape"]}
            }}
        """.trimIndent()
        val config = SlotCodec.decode(old)

        assertEquals("Q", config[Slots.direction("q", SwipeDir.Up)]?.label)   // 回落
        assertEquals("F7", config[Slots.functionRow(0)]?.label)               // 保留
        assertEquals("Esc", config[Slots.sideColumn(0)]?.label)               // 保留
    }

    /** 逐条覆盖：改一个方向不影响同键的其它方向 */
    @Test
    fun `覆盖是逐条进行的`() {
        val onlyLeft = SlotConfig().withBinding(
            Slots.direction("q", SwipeDir.Left),
            KeyBinding.single("Home", "Home"),
        )
        assertEquals("Home", onlyLeft[Slots.direction("q", SwipeDir.Left)]?.label)
        assertEquals("Q", onlyLeft[Slots.direction("q", SwipeDir.Up)]?.label)
        assertEquals("W", onlyLeft[Slots.direction("w", SwipeDir.Up)]?.label)
    }

    /** 当前版本的自定义配置要保留 */
    @Test
    fun `当前版本配置正常读取`() {
        val custom = SlotConfig().withBinding(
            Slots.functionRow(0),
            KeyBinding.single("F7", "F7"),
        )
        val round = SlotCodec.decode(SlotCodec.encode(custom))
        assertEquals("F7", round[Slots.functionRow(0)]?.label)
    }

    @Test
    fun `未知字段被忽略而不是报错`() {
        val raw = """{"bindings":{},"future_field":42}"""
        val decoded = SlotCodec.decode(raw)
        assertTrue(decoded.bindings.isEmpty())
    }
}
