package com.liuqingxue.bedcc.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 方向副槽的数据层测试。
 *
 * 这一层决定「键面上能显示什么」和「滑动时能触发什么」，
 * 但两者都依赖同一份配置 —— 所以先把它固定住。
 */
class DirectionSlotTest {

    private fun keyOf(layout: KeyboardLayout, label: String) =
        layout.keys.first { it.spec.label == label }.spec

    @Test
    fun `字母键四个方向都能绑定`() {
        val config = SlotConfig(
            bindings = mapOf(
                // 用 F7 而不是 F1：F1 是 q.up 的旧默认值，会被迁移逻辑当作残留
                Slots.direction("q", SwipeDir.Up) to KeyBinding.single("F7", "F7"),
                Slots.direction("q", SwipeDir.Down) to KeyBinding.single("Home", "Home"),
                Slots.direction("q", SwipeDir.Left) to KeyBinding.single("F2", "F2"),
                Slots.direction("q", SwipeDir.Right) to KeyBinding.single("End", "End"),
            )
        )
        val q = keyOf(buildKeyboard(config), "q")
        assertEquals("F7", q.dirUp?.label)
        assertEquals("Home", q.dirDown?.label)
        assertEquals("F2", q.dirLeft?.label)
        assertEquals("End", q.dirRight?.label)
    }

    /** 符号键进体系（有默认上滑），但不开放编辑 */
    @Test
    fun `符号键的上滑默认是 Shift 组合`() {
        val layout = buildKeyboard(DefaultSlots)
        val expected = mapOf("`" to "Grave", "-" to "Minus", "=" to "Equal")
        expected.forEach { (label, key) ->
            val binding = keyOf(layout, label).dirUp
            assertEquals("$label 的上滑应为 Shift+$key", listOf("Shift_L", key), binding?.keys)
        }
        assertEquals("~", compactBindingLabel(keyOf(layout, "`").dirUp!!))
        assertEquals("_", compactBindingLabel(keyOf(layout, "-").dirUp!!))
        assertEquals("+", compactBindingLabel(keyOf(layout, "=").dirUp!!))
    }

    @Test
    fun `退格仍是固定键`() {
        val spec = keyOf(buildKeyboard(DefaultSlots), "⌫")
        assertNull(spec.dirUp)
        assertNull(spec.dirDown)
    }

    /** 数字键的上滑默认是对应的 Shift 字符，但这只是初始值 */
    @Test
    fun `数字键的上滑默认是 Shift 组合`() {
        val layout = buildKeyboard(DefaultSlots)
        val expected = mapOf(
            "1" to "!", "2" to "@", "3" to "#", "4" to "$", "5" to "%",
            "6" to "^", "7" to "&", "8" to "*", "9" to "(", "0" to ")",
        )
        expected.forEach { (key, symbol) ->
            val binding = keyOf(layout, key).dirUp
            assertEquals("$key 的上滑应为 Shift+$key", listOf("Shift_L", key), binding?.keys)
            // 绑定的 label 存的是符号，但显示仍按 keys 推导
            assertEquals(symbol, binding?.let { compactBindingLabel(it) })
        }
    }

    /** Shift+1 挂到别的键上，也显示成 ! */
    @Test
    fun `同一组合挂到不同键上都显示同一符号`() {
        val config = SlotConfig(
            bindings = mapOf(
                Slots.direction("q", SwipeDir.Up) to KeyBinding("!", listOf("Shift_L", "1")),
            )
        )
        val q = keyOf(buildKeyboard(config), "q")
        assertEquals("!", compactBindingLabel(q.dirUp!!))
    }

    /** 默认值可以被改掉 */
    @Test
    fun `数字键的上滑默认值可覆盖`() {
        val config = DefaultSlots.withBinding(
            Slots.direction("1", SwipeDir.Up),
            KeyBinding("@", listOf("Shift_L", "2")),
        )
        val one = keyOf(buildKeyboard(config), "1")
        assertEquals("@", compactBindingLabel(one.dirUp!!))
    }

    /** 数字键的 Shift 字符现在由方向副键表达，不再额外显示 alt 提示 */
    @Test
    fun `数字键不再显示 alt 提示`() {
        val layout = buildKeyboard(DefaultSlots)
        "1234567890".forEach { ch ->
            assertNull("$ch 不该有 alt 提示", keyOf(layout, ch.toString()).alt)
        }
    }

    /** 符号键的第二字符已并入方向副键，不再单独显示 alt */
    @Test
    fun `符号键不再显示 alt`() {
        val layout = buildKeyboard(DefaultSlots)
        listOf("`", "-", "=").forEach { label ->
            assertNull("$label 不该有 alt 提示", keyOf(layout, label).alt)
        }
    }

    @Test
    fun `显式清空的方向为空`() {
        // 默认配置里 q 的上滑是 F1，显式清空后才应该为空
        val cleared = SlotConfig().withBinding(Slots.direction("q", SwipeDir.Up), null)
        val q = keyOf(buildKeyboard(cleared), "q")
        assertNull(q.dirUp)
        assertNull(q.dirDown)
        assertNull(q.dirLeft)
        assertNull(q.dirRight)
    }

    @Test
    fun `默认配置的字母上滑是它的大写`() {
        val layout = buildKeyboard(DefaultSlots)
        "qwertyuiopasdfghjklzxcvbnm".forEach { ch ->
            val binding = keyOf(layout, ch.toString()).dirUp
            assertEquals(ch.uppercase(), binding?.label)
            assertEquals(listOf("Shift_L", ch.toString()), binding?.keys)
        }
    }

    @Test
    fun `数字的右滑是 F1 到 F10`() {
        val layout = buildKeyboard(DefaultSlots)
        "1234567890".forEachIndexed { i, ch ->
            assertEquals("F${i + 1}", keyOf(layout, ch.toString()).dirRight?.label)
        }
    }

    @Test
    fun `右侧槽位的上滑是对应的 Shift 字符`() {
        val layout = buildKeyboard(DefaultSlots)
        val expected = mapOf(
            "r0" to "{", "r1" to "}", "r2" to "|", "r3" to ":",
            "r4" to "\"", "r5" to "<", "r6" to ">", "r7" to "?",
        )
        expected.forEach { (slotId, symbol) ->
            val pos = layout.keys.firstOrNull { it.slotId == slotId }
                ?: buildKeyboard(DefaultSlots).keys.firstOrNull { it.slotId == slotId }
            // 右侧槽位不在网格里，直接从配置读
            val binding = DefaultSlots[Slots.direction(slotId, SwipeDir.Up)]
            assertEquals("$slotId 的上滑应为 $symbol", symbol, binding?.let { compactBindingLabel(it) })
        }
    }

    @Test
    fun `除Q到P之外字母的上滑是大写`() {
        val layout = buildKeyboard(DefaultSlots)
        "asdfghjklzxcvbnm".forEach { ch ->
            val binding = keyOf(layout, ch.toString()).dirUp
            assertEquals("${ch}U 的默认上滑应为大写", ch.uppercase(), binding?.label)
            // 大写不是独立键，必须是 Shift + 小写
            assertEquals(listOf("Shift_L", ch.toString()), binding?.keys)
        }
    }

    @Test
    fun `副槽不影响几何`() {
        val withDirs = buildKeyboard(
            SlotConfig(
                bindings = mapOf(
                    // 用 F7 而不是 F1：F1 是 q.up 的旧默认值，会被迁移逻辑当作残留
                Slots.direction("q", SwipeDir.Up) to KeyBinding.single("F7", "F7"),
                    Slots.direction("1", SwipeDir.Down) to KeyBinding.single("Home", "Home"),
                )
            )
        )
        val plain = buildKeyboard(SlotConfig())
        assertEquals(plain.keys.size, withDirs.keys.size)
        withDirs.keys.zip(plain.keys).forEach { (a, b) ->
            assertEquals(a.start, b.start, 0.0001f)
            assertEquals(a.span, b.span, 0.0001f)
        }
    }
}

/** 哪些键开放副键编辑，是产品约束，值得单独钉住 */
class DirectionScopeTest {

    private fun spec(label: String, slotId: String? = null) =
        KeySpec(label = label).let { it to slotId }

    @Test
    fun `数字与字母开放`() {
        "1234567890".forEach { ch ->
            assertTrue("$ch 应开放副键", supportsDirectionSlots(KeySpec(ch.toString()), null))
        }
        "qwertyuiopasdfghjklzxcvbnm".forEach { ch ->
            assertTrue("$ch 应开放副键", supportsDirectionSlots(KeySpec(ch.toString()), null))
        }
    }

    @Test
    fun `填了主键的右侧槽位开放副键`() {
        (0..7).forEach { i ->
            assertTrue(
                "r$i 填了主键后应开放副键",
                supportsDirectionSlots(KeySpec("x", kind = KeyKind.Action), Slots.sideColumn(i)),
            )
        }
    }

    /** 右侧槽位既是主键槽又是副键槽，主键没填时不该谈副键 */
    @Test
    fun `空的右侧槽位不开放副键`() {
        (0..7).forEach { i ->
            assertTrue(
                "r$i 为空时不应开放副键",
                !supportsDirectionSlots(EmptyKey, Slots.sideColumn(i)),
            )
        }
    }

    @Test
    fun `默认配置的右侧槽位开放副键`() {
        val layout = buildKeyboard(DefaultSlots)
        layout.keys.filter { it.slotId?.startsWith("r") == true }.forEach { pos ->
            assertTrue("${pos.slotId} 应有内容", pos.spec.kind != KeyKind.Empty)
            assertTrue("${pos.slotId} 应开放副键", supportsDirectionSlots(pos.spec, pos.slotId))
        }
    }

    @Test
    fun `F 行槽位不开放`() {
        (0..12).forEach { i ->
            assertTrue(
                "f$i 不应开放副键",
                !supportsDirectionSlots(KeySpec("x"), Slots.functionRow(i)),
            )
        }
    }

    @Test
    fun `固定键不开放`() {
        listOf("Esc", "Tab", "CAP", "Shift", "Enter", "↑", "↓", "←", "→", "⌫", "`", "-", "=").forEach { label ->
            assertTrue(
                "$label 不应开放副键",
                !supportsDirectionSlots(KeySpec(label), null),
            )
        }
    }
}
