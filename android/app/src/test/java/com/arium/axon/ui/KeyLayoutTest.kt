package com.arium.axon.ui

import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 布局校验器的测试。
 *
 * 这些用例覆盖的是「历史上真实出过的问题」，而不是假设的场景：
 *   - 键越界 → 画到屏幕外看不见
 *   - 键重叠 → 两个键抢同一块区域
 *   - 行高为零 → 整行高度算成 0
 *
 * 有这些用例兜底，以后加可配置槽位时不用再靠人眼检查布局。
 */
class KeyLayoutTest {

    private fun key(
        label: String,
        row: Int,
        start: Float,
        span: Float = 1f,
        rowSpan: Int = 1,
    ) = KeyPos(KeySpec(label), row, start, span, rowSpan)

    /** 正常布局应当通过 */
    @Test
    fun `合法布局通过校验`() {
        val layout = KeyboardLayout(
            rowWeights = listOf(1f, 1f),
            keys = listOf(
                key("a", 0, 0f),
                key("b", 0, 1f),
                key("c", 1, 0f, span = 2f),
            ),
        )
        layout.validate()
    }

    /** 键超出行宽：画出去会被裁掉，必须提前发现 */
    @Test
    fun `越界的键被抓出`() {
        val layout = KeyboardLayout(
            rowWeights = listOf(1f),
            keys = listOf(key("a", 0, GRID_COLS - 0.5f)),
        )
        val e = assertThrows(IllegalArgumentException::class.java) { layout.validate() }
        assertTrue(e.message!!.contains("列范围越界"))
    }

    /** 行号超出总行数 */
    @Test
    fun `行号越界被抓出`() {
        val layout = KeyboardLayout(
            rowWeights = listOf(1f),
            keys = listOf(key("a", 1, 0f)),
        )
        val e = assertThrows(IllegalArgumentException::class.java) { layout.validate() }
        assertTrue(e.message!!.contains("行范围越界"))
    }

    /** 同一行两个键重叠 */
    @Test
    fun `同行重叠被抓出`() {
        val layout = KeyboardLayout(
            rowWeights = listOf(1f),
            keys = listOf(key("a", 0, 0f, 2f), key("b", 0, 1f)),
        )
        val e = assertThrows(IllegalArgumentException::class.java) { layout.validate() }
        assertTrue(e.message!!.contains("重叠"))
    }

    /** 跨行键与相邻行的键重叠 */
    @Test
    fun `跨行重叠被抓出`() {
        val layout = KeyboardLayout(
            rowWeights = listOf(1f, 1f),
            keys = listOf(
                key("Enter", 0, 2f, span = 2f, rowSpan = 2),
                key("x", 1, 2.5f),
            ),
        )
        val e = assertThrows(IllegalArgumentException::class.java) { layout.validate() }
        assertTrue(e.message!!.contains("重叠"))
    }

    /** 紧邻但不重叠的键必须放行 */
    @Test
    fun `相邻键不误判为重叠`() {
        val layout = KeyboardLayout(
            rowWeights = listOf(1f),
            keys = listOf(key("a", 0, 0f), key("b", 0, 1f)),
        )
        layout.validate()
    }

    /** 行高权重必须为正 */
    @Test
    fun `零权重被抓出`() {
        val layout = KeyboardLayout(rowWeights = listOf(0f), keys = emptyList())
        val e = assertThrows(IllegalArgumentException::class.java) { layout.validate() }
        assertTrue(e.message!!.contains("行高权重"))
    }
}

/** 真实键盘的布局必须永远自洽 —— 这是接入数据后最基本的门槛 */
class RealKeyboardLayoutTest {

    @Test
    fun `键盘布局通过校验`() {
        BedccKeyboard.validate()
    }

    @Test
    fun `↑ 与 ↓ 在同一列`() {
        val up = BedccKeyboard.keys.first { it.spec.label == "↑" }
        val down = BedccKeyboard.keys.first { it.spec.label == "↓" }
        assertTrue(
            "↑ 在 ${up.start}，↓ 在 ${down.start}，两者必须同列",
            up.start == down.start && up.span == down.span,
        )
    }

    @Test
    fun `Enter 是 L 形且不与 ↑ 重叠`() {
        val enter = BedccKeyboard.keys.first { it.spec.label == "Enter" }
        val up = BedccKeyboard.keys.first { it.spec.label == "↑" }
        assertTrue("Enter 必须声明为 L 形", enter.lShapeBottomRatio != null)
        assertTrue("Enter 与 ↑ 的实际形状不能重叠", !enter.overlaps(up))
    }
}
