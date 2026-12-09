package com.arium.axon.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.withTimeoutOrNull

internal enum class KeyKind { Normal, Modifier, Action, Accent, Empty }

/**
 * 一个键位。
 * @param label 主字符，普通点击时按当前 Shift / CAP 状态发送
 * @param alt   Shift 字符，显示在键面左上角；上滑手势可直接输入（无需切 Shift）
 * @param kind  外观与语义分类
 * @param weight 行内宽度权重
 */
internal data class KeySpec(
    val label: String,
    val alt: String? = null,
    val kind: KeyKind = KeyKind.Normal,
    val weight: Float = 1f,
)

// ============ 行 1：Esc + F1~F12 + PrtSc ============
private val RowFunction = listOf(
    KeySpec("Esc", kind = KeyKind.Action),
    KeySpec("F1", kind = KeyKind.Action),
    KeySpec("F2", kind = KeyKind.Action),
    KeySpec("F3", kind = KeyKind.Action),
    KeySpec("F4", kind = KeyKind.Action),
    KeySpec("F5", kind = KeyKind.Action),
    KeySpec("F6", kind = KeyKind.Action),
    KeySpec("F7", kind = KeyKind.Action),
    KeySpec("F8", kind = KeyKind.Action),
    KeySpec("F9", kind = KeyKind.Action),
    KeySpec("F10", kind = KeyKind.Action),
    KeySpec("F11", kind = KeyKind.Action),
    KeySpec("F12", kind = KeyKind.Action),
    KeySpec("PrtSc", kind = KeyKind.Action),
)

// ============ 行 2：` ~ + 数字 + 符号 + 退格 ============
private val RowNumber = listOf(
    KeySpec("`", "~"),
    KeySpec("1", "!"),
    KeySpec("2", "@"),
    KeySpec("3", "#"),
    KeySpec("4", "$"),
    KeySpec("5", "%"),
    KeySpec("6", "^"),
    KeySpec("7", "&"),
    KeySpec("8", "*"),
    KeySpec("9", "("),
    KeySpec("0", ")"),
    KeySpec("-", "_"),
    KeySpec("=", "+"),
    KeySpec("⌫", kind = KeyKind.Action, weight = 1.4f),
)

// ============ 行 3：Tab + QWERTY ============
private val RowQ = listOf(
    KeySpec("Tab", kind = KeyKind.Action, weight = 1.5f),
    KeySpec("q", "Q"), KeySpec("w", "W"), KeySpec("e", "E"), KeySpec("r", "R"),
    KeySpec("t", "T"), KeySpec("y", "Y"), KeySpec("u", "U"), KeySpec("i", "I"),
    KeySpec("o", "O"), KeySpec("p", "P"),
    KeySpec("[", "{"),
    KeySpec("]", "}"),
    KeySpec("\\", "|"),
)

// ============ 行 4：CapsLock + ASDF ============
private val RowA = listOf(
    KeySpec("CAP", kind = KeyKind.Modifier, weight = 1.7f),
    KeySpec("a", "A"), KeySpec("s", "S"), KeySpec("d", "D"), KeySpec("f", "F"),
    KeySpec("g", "G"), KeySpec("h", "H"), KeySpec("j", "J"), KeySpec("k", "K"),
    KeySpec("l", "L"),
    KeySpec(";", ":"),
    KeySpec("'", "\""),
    KeySpec("Enter", kind = KeyKind.Accent, weight = 1.9f),
)

// ============ 行 5：左 Shift + ZXCV ============
private val RowZ = listOf(
    KeySpec("Shift", kind = KeyKind.Modifier, weight = 1.9f),
    KeySpec("z", "Z"), KeySpec("x", "X"), KeySpec("c", "C"), KeySpec("v", "V"),
    KeySpec("b", "B"), KeySpec("n", "N"), KeySpec("m", "M"),
    KeySpec(",", "<"),
    KeySpec(".", ">"),
    KeySpec("/", "?"),
)

// ============ 顶部操作条：Ctrl | Win | ⇄切换 | ⚙ | Alt ============
// 修饰键靠两侧边缘，拇指自然落点，中间是模式切换
internal val TopCtrl = KeySpec("Ctrl", kind = KeyKind.Modifier, weight = 1.5f)
internal val TopShift = KeySpec("Shift", kind = KeyKind.Modifier, weight = 1.2f)
internal val TopWin = KeySpec("Win", kind = KeyKind.Modifier, weight = 1.2f)
internal val TopSettings = KeySpec("⚙", kind = KeyKind.Action, weight = 1.2f)
internal val TopAlt = KeySpec("Alt", kind = KeyKind.Modifier, weight = 1.5f)
/** 鼠标页：中键点击（浏览器开新标签 / 关标签 / 自动滚动） */
internal val TopMid = KeySpec("中键", kind = KeyKind.Action, weight = 1.2f)
/** 拖动锁定：点亮后触摸板的滑动变成按住左键拖拽 */
internal val TopDrag = KeySpec("拖动", kind = KeyKind.Action, weight = 1.2f)

internal val KeyboardRows: List<Pair<List<KeySpec>, Float>> = listOf(
    RowFunction to 0.82f,
    RowNumber to 1f,
    RowQ to 1f,
    RowA to 1f,
    RowZ to 1f,
)

// ============ 右侧功能列：4 行 × 3 列 ============
// 方向键上提一行，腾出的位置给空格
internal val EmptyKey = KeySpec("", kind = KeyKind.Empty)
internal val FunctionColumn: List<List<KeySpec>> = listOf(
    listOf(KeySpec("Ins", kind = KeyKind.Action), KeySpec("Home", kind = KeyKind.Action), KeySpec("PgUp", kind = KeyKind.Action)),
    listOf(KeySpec("Del", kind = KeyKind.Action), KeySpec("End", kind = KeyKind.Action), KeySpec("PgDn", kind = KeyKind.Action)),
    listOf(KeySpec("PrtSc", kind = KeyKind.Action), KeySpec("↑", kind = KeyKind.Modifier), KeySpec("␣", kind = KeyKind.Normal)),
    listOf(KeySpec("←", kind = KeyKind.Modifier), KeySpec("↓", kind = KeyKind.Modifier), KeySpec("→", kind = KeyKind.Modifier)),
)

internal fun isModifierKey(spec: KeySpec): Boolean = when (spec.label) {
    "Shift", "Ctrl", "Alt", "Win", "CAP" -> true
    else -> false
}

/**
 * 单个按键的渲染 + 手势检测。
 *
 * 三条互斥路径：
 * - 修饰键长按 → onHoldStart / onHoldEnd（按住期间生效，松手释放）
 * - 普通键上滑 → onGesture(true)（直接输入副字符）
 * - 其余短按 → onGesture(false)
 *
 * 背景默认全透明，只靠按下提亮和锁定描边区分状态。
 */
@Composable
internal fun RowScope.ProtoKey(
    spec: KeySpec,
    active: Boolean,
    altTextSize: Float,
    longPressMs: Float,
    onGesture: (swipedUp: Boolean) -> Unit,
    onHoldStart: () -> Unit,
    onHoldEnd: () -> Unit,
) {
    // 占位键：只占宽度、不绘制
    if (spec.kind == KeyKind.Empty) {
        Spacer(Modifier.weight(spec.weight).fillMaxHeight())
        return
    }

    var pressed by remember { mutableStateOf(false) }
    var swipedUp by remember { mutableStateOf(false) }
    val isModifier = isModifierKey(spec)
    val shape = RoundedCornerShape(7.dp)

    val targetBg = when {
        pressed -> Color.White.copy(alpha = 0.16f)
        active -> ProtoAccent.copy(alpha = 0.78f)
        else -> Color.Transparent
    }
    // 过渡时长稍长，避免高亮一闪而过
    val bg by animateColorAsState(
        targetValue = targetBg,
        animationSpec = tween(durationMillis = 110),
        label = "key-bg",
    )
    val borderColor = if (active) ProtoAccent else Color.White.copy(alpha = 0.06f)

    Box(
        modifier = Modifier
            .weight(spec.weight)
            .fillMaxHeight()
            .padding(2.dp)
            // 不用 clip：子内容要能溢出到键上方画预览气泡
            .background(color = bg, shape = shape)
            .border(if (active) 1.5.dp else 1.dp, borderColor, shape)
            .pointerInput(spec) {
                // 上滑阈值换算成像素，抬手前全程实时判定（退回就取消预览）
                val swipeThreshold = 24.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    pressed = true
                    var up = false
                    var handledAsHold = false

                    if (isModifier) {
                        // 修饰键：走长按路径（可配置阈值），提前抬起则落到短按
                        val finished = withTimeoutOrNull(longPressMs.toLong()) {
                            waitForUpOrCancellation()
                            true
                        }
                        if (finished == null) {
                            handledAsHold = true
                            onHoldStart()
                            waitForUpOrCancellation()
                            onHoldEnd()
                        }
                    } else {
                        // 普通键：走拖动路径，越阈值才算上滑
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (spec.alt != null) {
                                val draggingUp =
                                    change.position.y - down.position.y < -swipeThreshold
                                up = draggingUp
                                swipedUp = draggingUp
                            }
                            if (!change.pressed) break
                        }
                    }

                    pressed = false
                    swipedUp = false
                    if (!handledAsHold) onGesture(up)
                }
            },
    ) {
        // 副字符：左上角小字，暗示「上滑可得」
        spec.alt?.let { alt ->
            Text(
                text = alt,
                color = ProtoTextDim.copy(alpha = 0.95f),
                fontSize = altTextSize.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 4.dp, top = 1.dp),
            )
        }
        Text(
            text = spec.label,
            color = ProtoText,
            fontSize = if (spec.label.length > 2) 9.sp else 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            textAlign = TextAlign.Center,
            modifier = Modifier.align(Alignment.Center),
        )

        // 上滑预览：仅当该键有副字符且已越过阈值时浮出
        if (swipedUp && spec.alt != null) {
            ProtoKeyPreview(
                text = spec.alt!!,
                highlight = true,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .offset(y = (-42).dp),
            )
        }
    }
}

/** 键上方弹出的预览气泡 */
@Composable
private fun ProtoKeyPreview(
    text: String,
    highlight: Boolean,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(42.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (highlight) ProtoAccent else ProtoKeyModifier)
            .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(10.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = ProtoText,
            fontSize = 19.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}
