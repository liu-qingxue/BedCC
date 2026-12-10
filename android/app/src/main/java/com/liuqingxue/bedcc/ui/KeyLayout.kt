package com.liuqingxue.bedcc.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import kotlin.math.roundToInt

/**
 * 键盘布局：把「键在哪个位置」变成可以检查的数据。
 *
 * 设计目的：布局错误能被自动发现，而不是靠在真机上肉眼看出错位。
 *
 * 三个能自动判定、而且历史上真的出过问题的情况：
 *   ① 键越界       —— 落到了网格外，画出去看不见
 *   ② 键重叠       —— 两个键抢同一块区域
 *   ③ 节点数不符   —— 某些键没产生渲染节点，导致后续所有键按索引错位
 *
 * 其中 ③ 最隐蔽：Compose 的自定义 Layout 用 measurables 和 keys 按索引
 * 一一对应，任何一侧少一个，后面全部串行，但不会报错。
 */

/** 行的总宽度，所有键的 start + span 都必须落在 [0, GRID_COLS] 内 */
internal const val GRID_COLS = 14f

/**
 * 一个键在网格中的位置。
 *
 * @param start   起始列（单位是 1/GRID_COLS 的行宽）
 * @param span    宽度，同上
 * @param rowSpan 跨几行，Enter 用 2
 */
internal data class KeyPos(
    val spec: KeySpec,
    val row: Int,
    val start: Float,
    val span: Float,
    val rowSpan: Int = 1,
    /** 非空表示这是一个可配置槽位，值是它的稳定标识（"f0"、"r3" 等） */
    val slotId: String? = null,
    /**
     * 非空表示 L 形键：跨行的最后一行只占右侧这个比例。
     * Enter 是 0.5 —— 上半全宽，下半只有右半。
     */
    val lShapeBottomRatio: Float? = null,
) {
    val end: Float get() = start + span

    /**
     * 逐行占用的水平区间。
     *
     * 普通键每行都是 [start, end]；L 形键的最后一行只有右侧一段。
     * 校验重叠必须按这个真实形状算 —— 否则 Enter 和它左下角的 ↑
     * 会因为包围盒相交而被误判成重叠。
     */
    fun occupiedSpans(): List<Pair<Int, ClosedFloatingPointRange<Float>>> {
        val ratio = lShapeBottomRatio
        return (row until row + rowSpan).map { r ->
            if (ratio != null && r == row + rowSpan - 1) {
                r to (end - span * ratio)..end
            } else {
                r to start..end
            }
        }
    }

    /** 两个键的实际形状是否相交 */
    fun overlaps(other: KeyPos): Boolean {
        val mine = occupiedSpans()
        val theirs = other.occupiedSpans()
        return mine.any { (rowA, spanA) ->
            theirs.any { (rowB, spanB) ->
                rowA == rowB &&
                    spanA.start < spanB.endInclusive - EPS &&
                    spanB.start < spanA.endInclusive - EPS
            }
        }
    }

    private companion object {
        // 浮点累加（比如 7 个 1.2286 相加）会带来 1e-4 量级的误差，
        // 容差按列宽的 1% 给，视觉上不可见但能容忍这类累积
        const val EPS = 0.01f
    }
}

/** 一整套键盘布局 */
internal data class KeyboardLayout(
    val rowWeights: List<Float>,
    val keys: List<KeyPos>,
) {
    /**
     * 检查布局是否自洽。
     *
     * 在 debug 构建里直接抛异常 —— 宁可启动就崩，也不要静默画错。
     * 这类错误的排查成本远高于崩溃：错位以后画面看起来「只是有点怪」，
     * 很容易被当成设计问题而不是 bug。
     */
    fun validate() {
        require(rowWeights.isNotEmpty()) { "布局没有任何行" }
        require(rowWeights.all { it > 0f }) { "行高权重必须为正：$rowWeights" }

        keys.forEach { k ->
            require(k.row >= 0 && k.row + k.rowSpan <= rowWeights.size) {
                "键「${k.spec.label}」行范围越界：row=${k.row}, rowSpan=${k.rowSpan}, 总行数=${rowWeights.size}"
            }
            require(k.start >= 0f && k.end <= GRID_COLS + 0.001f) {
                "键「${k.spec.label}」列范围越界：${k.start}~${k.end}（上限 $GRID_COLS）"
            }
            require(k.span > 0f) {
                "键「${k.spec.label}」宽度为 0"
            }
        }

        keys.forEachIndexed { i, a ->
            keys.drop(i + 1).forEach { b ->
                require(!a.overlaps(b)) {
                    "键「${a.spec.label}」与「${b.spec.label}」重叠：" +
                        "([${a.start}, ${a.end}] 行${a.row}) vs ([${b.start}, ${b.end}] 行${b.row})"
                }
            }
        }
    }
}

/**
 * 按网格摆放所有键。
 *
 * 每列宽度 = 可用宽度 / GRID_COLS，行高按 rowWeights 分配。
 * 跨行键的高度自然等于所跨行的高度之和，不需要拼两段。
 */
@Composable
internal fun KeyGrid(
    layout: KeyboardLayout,
    modifier: Modifier = Modifier,
    content: @Composable (KeyPos, Modifier) -> Unit,
) {
    Layout(
        content = { layout.keys.forEach { content(it, Modifier) } },
        modifier = modifier,
    ) { measurables, constraints ->
        // 任何一侧少一个都会让后面的键全部错位，宁可直接失败
        check(measurables.size == layout.keys.size) {
            "渲染节点数(${measurables.size}) 与键数(${layout.keys.size}) 不一致，" +
                "通常是有键没有产生布局节点（例如空槽位直接 return 而没有生成占位）"
        }

        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val colWidth = width / GRID_COLS

        // 每行的纵向起点
        val totalWeight = layout.rowWeights.sum()
        val rowTops = FloatArray(layout.rowWeights.size + 1)
        layout.rowWeights.forEachIndexed { i, w ->
            rowTops[i + 1] = rowTops[i] + height * (w / totalWeight)
        }

        val placeables = measurables.mapIndexed { i, measurable ->
            val pos = layout.keys[i]
            val top = rowTops[pos.row]
            val bottom = rowTops[pos.row + pos.rowSpan]
            measurable.measure(
                Constraints.fixed(
                    (pos.span * colWidth).roundToInt().coerceAtLeast(0),
                    (bottom - top).roundToInt().coerceAtLeast(0),
                )
            )
        }

        layout(width, height) {
            placeables.forEachIndexed { i, placeable ->
                val pos = layout.keys[i]
                placeable.place(
                    x = (pos.start * colWidth).roundToInt(),
                    y = rowTops[pos.row].roundToInt(),
                )
            }
        }
    }
}

// ============ 阶段一的真实布局 ============
//
// 与之前用 weight 累加的做法不同，这里每个键的位置都是显式写出的。
// 好处是「↑ 在 ↓ 正上方」这种要求是字面成立的，不受前面键宽影响。

/** 按顺序铺开一行，宽度取各自的 weight */
private fun rowKeys(row: Int, specs: List<KeySpec>, from: Float = 0f): List<KeyPos> {
    var x = from
    return specs.map { spec ->
        KeyPos(spec, row, x, spec.weight).also { x += spec.weight }
    }
}

/**
 * 行 1：` ~ + 数字 + 符号 + 退格
 *
 * 只有 1~0 这十个数字带方向副槽（用户指定可编辑的范围就是数字、字母、
 * 右侧槽位）。符号与退格仍是固定键。
 *
 * 数字键的右上角第二字符（`! @ # ...`）是 Shift 组合的显示，
 * 和四角副键是两回事，副槽不会挤掉它。
 */
private fun numberRow(slots: SlotConfig): List<KeySpec> = listOf(
    slots.directional("`", send = "Grave"),
) + "1234567890".map { ch ->
    slots.directional(label = ch.toString())
} + listOf(
    slots.directional("-", send = "Minus"),
    slots.directional("=", send = "Equal"),
    KeySpec("⌫", send = "BackSpace", kind = KeyKind.Action),
)

/** 行 2：Tab + QWERTY，收在 12.0 —— 右边 12~14 是 Enter 的上半 */
private fun qRow(slots: SlotConfig): List<KeySpec> =
    listOf(KeySpec("Tab", kind = KeyKind.Action, weight = 1.5f)) +
        "qwertyuiop".map { slots.directional(it.toString()).copy(weight = 1.05f) }

/**
 * 由槽位配置生成布局。
 *
 * 槽位是「可变部分」，位置是「不可变部分」：
 * 无论槽位填什么，键盘的几何形状都完全一样，不会因为某个槽位空了
 * 就整体塌一块。这也是把 KeyPos 和 KeyBinding 分开的原因。
 */
internal fun buildKeyboard(slots: SlotConfig): KeyboardLayout = KeyboardLayout(
    rowWeights = listOf(0.82f, 1f, 1f, 1f, 1f),
    keys = buildList {
        // Enter 最先声明：它跨行且包围盒盖住了 ↑ 的左半边，
        // 若声明在后面会连触摸一起抢走，导致 ↑ 点不动。
        // 这里靠后声明在上层的规则，让 ↑ 盖回去。
        add(
            KeyPos(
                spec = KeySpec("Enter", send = "Return", kind = KeyKind.Accent),
                row = 2, start = 12f, span = 2f, rowSpan = 2,
                lShapeBottomRatio = 0.5f,
            )
        )

        // 行 0：Esc + 13 个槽位（Esc 占 1 格，剩下 13 格全部利用）
        add(KeyPos(KeySpec("Esc", send = "Escape", kind = KeyKind.Action), 0, 0f, 1f))
        repeat(13) { i ->
            add(
                KeyPos(
                    spec = slots.toSpec(Slots.functionRow(i)),
                    row = 0,
                    start = 1f + i,
                    span = 1f,
                    slotId = Slots.functionRow(i),
                )
            )
        }

        // 行 1：14 个等宽键铺满整行
        addAll(rowKeys(1, numberRow(slots)))

        // 行 2：Tab + 字母，到 12.0 为止
        addAll(rowKeys(2, qRow(slots)))

        // 行 3：CAP + 字母 + 空格 + ↑
        add(KeyPos(KeySpec("CAP", send = "CapsLock", kind = KeyKind.Action), 3, 0f, 1.7f))
        "asdfghjkl".forEachIndexed { i, ch ->
            add(KeyPos(slots.directional(ch.toString()), 3, 1.7f + i, 1f))
        }
        add(KeyPos(KeySpec("␣", send = "space", kind = KeyKind.Action), 3, 10.7f, 1.3f))
        add(KeyPos(KeySpec("↑", send = "Up", kind = KeyKind.Modifier), 3, 12f, 1f))

        // 行 4：Shift + 字母 + ← ↓ →
        add(KeyPos(KeySpec("Shift", send = "Shift_L", kind = KeyKind.Modifier), 4, 0f, 2.4f))
        "zxcvbnm".forEachIndexed { i, ch ->
            add(KeyPos(slots.directional(ch.toString()), 4, 2.4f + i * 1.2286f, 1.2286f))
        }
        add(KeyPos(KeySpec("←", send = "Left", kind = KeyKind.Modifier), 4, 11f, 1f))
        add(KeyPos(KeySpec("↓", send = "Down", kind = KeyKind.Modifier), 4, 12f, 1f))
        add(KeyPos(KeySpec("→", send = "Right", kind = KeyKind.Modifier), 4, 13f, 1f))

    },
)

/** 槽位内容转成键规格；空槽用 EmptyKey 占位 */
internal fun SlotConfig.toSpec(slotId: String): KeySpec {
    val binding = this[slotId] ?: return EmptyKey
    // 右侧槽位区开放四个方向的副键；F 行槽位不开放
    val dirs = slotId.startsWith("r")
    return KeySpec(
        label = binding.label,
        send = binding.primaryKey,
        kind = if (binding.modifiers.isEmpty()) KeyKind.Action else KeyKind.Accent,
        binding = binding,
        dirUp = if (dirs) this[Slots.direction(slotId, SwipeDir.Up)] else null,
        dirDown = if (dirs) this[Slots.direction(slotId, SwipeDir.Down)] else null,
        dirLeft = if (dirs) this[Slots.direction(slotId, SwipeDir.Left)] else null,
        dirRight = if (dirs) this[Slots.direction(slotId, SwipeDir.Right)] else null,
    )
}

/** 带四个方向副槽的键 */
internal fun SlotConfig.directional(label: String, send: String = label): KeySpec = KeySpec(
    label = label,
    send = send,
    dirUp = this[Slots.direction(label, SwipeDir.Up)],
    dirDown = this[Slots.direction(label, SwipeDir.Down)],
    dirLeft = this[Slots.direction(label, SwipeDir.Left)],
    dirRight = this[Slots.direction(label, SwipeDir.Right)],
)

/** 启动时自检：布局不自洽直接失败，而不是画出错位的键盘 */
internal fun KeyboardLayout.validateInDebug() {
    validate()
}

/**
 * 这一格的副键是否可编辑。
 *
 * 允许的范围（用户指定）：数字 1~0、字母键、右侧槽位区。
 * 其余固定键（Esc、Tab、方向键、F 行槽位等）不开放副键。
 */
internal fun supportsDirectionSlots(spec: KeySpec, slotId: String?): Boolean {
    if (slotId != null) {
        // 右侧槽位区：既是大槽位又是小槽位。
        // 前提是主键已经填了 —— 连主键都没有的格子，配副键没有意义。
        if (!slotId.startsWith("r")) return false
        return spec.kind != KeyKind.Empty
    }
    val label = spec.label
    if (label.length != 1) return false
    return label[0].isDigit() || label[0] in 'a'..'z'
}
