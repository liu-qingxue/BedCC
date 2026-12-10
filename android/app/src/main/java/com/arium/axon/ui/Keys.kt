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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arium.axon.R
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
    val send: String = label,
    val kind: KeyKind = KeyKind.Normal,
    val weight: Float = 1f,
    /** 纯前端交互按钮（设置 / 拖动锁定）：不向后端发任何事件 */
    val local: Boolean = false,
    /** 走鼠标按钮通道（left / right / middle），与键盘 keycode 分开 */
    val button: String? = null,
    /** 需要跟随语言显示时的资源 id；为空则直接用 label。
     *  label 仍是内部标识，逻辑判断不受影响 */
    val displayRes: Int? = null,
)

// ============ 行 1：Esc + F1~F12 + PrtSc ============
private val RowFunction = listOf(
    KeySpec("Esc", send = "Escape", kind = KeyKind.Action),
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
)

// ============ 行 2：` ~ + 数字 + 符号 + 退格 ============
private val RowNumber = listOf(
    KeySpec("`", "~", send = "Grave"),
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
    KeySpec("-", "_", send = "Minus"),
    KeySpec("=", "+", send = "Equal"),
    KeySpec("⌫", send = "BackSpace", kind = KeyKind.Action, weight = 1.4f),
)

// ============ 行 3：Tab + QWERTY ============
private val RowQ = listOf(
    KeySpec("Tab", kind = KeyKind.Action, weight = 1.5f),
    KeySpec("q", "Q"), KeySpec("w", "W"), KeySpec("e", "E"), KeySpec("r", "R"),
    KeySpec("t", "T"), KeySpec("y", "Y"), KeySpec("u", "U"), KeySpec("i", "I"),
    KeySpec("o", "O"), KeySpec("p", "P"),
    KeySpec("[", "{", send = "BracketLeft"),
    KeySpec("]", "}", send = "BracketRight"),
    KeySpec("\\", "|", send = "Backslash"),
)

// ============ 行 4：CapsLock + ASDF ============
private val RowA = listOf(
    KeySpec("CAP", send = "CapsLock", kind = KeyKind.Action, weight = 1.7f),
    KeySpec("a", "A"), KeySpec("s", "S"), KeySpec("d", "D"), KeySpec("f", "F"),
    KeySpec("g", "G"), KeySpec("h", "H"), KeySpec("j", "J"), KeySpec("k", "K"),
    KeySpec("l", "L"),
    KeySpec(";", ":", send = "Semicolon"),
    KeySpec("'", "\"", send = "Apostrophe"),
    KeySpec("Enter", send = "Return", kind = KeyKind.Accent, weight = 1.9f),
)

// ============ 行 5：左 Shift + ZXCV ============
private val RowZ = listOf(
    KeySpec("Shift", send = "Shift_L", kind = KeyKind.Modifier, weight = 1.9f),
    KeySpec("z", "Z"), KeySpec("x", "X"), KeySpec("c", "C"), KeySpec("v", "V"),
    KeySpec("b", "B"), KeySpec("n", "N"), KeySpec("m", "M"),
    KeySpec(",", "<", send = "Comma"),
    KeySpec(".", ">", send = "Dot"),
    KeySpec("/", "?", send = "Slash"),
)

// ============ 顶部操作条：Ctrl | Win | →切换 | ⚙ | Alt ============
// 修饰键靠两侧边缘，拇指自然落点，中间是模式切换
internal val TopCtrl = KeySpec("Ctrl", send = "Control_L", kind = KeyKind.Modifier, weight = 1.5f)
internal val TopShift = KeySpec("Shift", send = "Shift_L", kind = KeyKind.Modifier, weight = 1.2f)
internal val TopWin = KeySpec("Win", send = "Super_L", kind = KeyKind.Modifier, weight = 1.2f)
internal val TopSettings = KeySpec("⚙", kind = KeyKind.Action, weight = 1.2f, local = true)
internal val TopAlt = KeySpec("Alt", send = "Alt_L", kind = KeyKind.Modifier, weight = 1.5f)
/** 鼠标页：中键点击（浏览器开新标签 / 关标签 / 自动滚动） */
internal val TopMid = KeySpec(
    "中键",
    button = "middle",
    kind = KeyKind.Action,
    weight = 1.2f,
    displayRes = R.string.key_middle,
)
/** 拖动锁定：点亮后触摸板的滑动变成按住左键拖拽 */
internal val TopDrag = KeySpec(
    "拖动",
    kind = KeyKind.Action,
    weight = 1.2f,
    local = true,
    displayRes = R.string.key_drag,
)

internal val KeyboardRows: List<Pair<List<KeySpec>, Float>> = listOf(
    RowFunction to 0.82f,
    RowNumber to 1f,
    RowQ to 1f,
    RowA to 1f,
    RowZ to 1f,
)

// ============ 右侧槽位区：4 行 × 2 列 ============
// 默认值是原来 Enter 周围那 8 个字符键（阶段二改成可配置）
internal val EmptyKey = KeySpec("", kind = KeyKind.Empty)
internal val FunctionColumn: List<List<KeySpec>> = listOf(
    listOf(KeySpec("[", "{", send = "BracketLeft"), KeySpec("]", "}", send = "BracketRight")),
    listOf(KeySpec("\\", "|", send = "Backslash"), KeySpec(";", ":", send = "Semicolon")),
    listOf(KeySpec("'", "\"", send = "Apostrophe"), KeySpec(",", "<", send = "Comma")),
    listOf(KeySpec(".", ">", send = "Dot"), KeySpec("/", "?", send = "Slash")),
)

internal fun isModifierKey(spec: KeySpec): Boolean = when (spec.label) {
    "Shift", "Ctrl", "Alt", "Win" -> true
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
internal fun KeyButton(
    spec: KeySpec,
    active: Boolean,
    altTextSize: Float,
    longPressMs: Float,
    onGesture: (swipedUp: Boolean) -> Unit,
    onHoldStart: () -> Unit,
    onHoldEnd: () -> Unit,
    modifier: Modifier = Modifier,
    /** 非空表示 L 形：跨行的最后一行只占右侧这个比例 */
    lShapeBottomRatio: Float? = null,
) {
    // 空槽位：不绘制内容，但必须产生一个布局节点。
    // 自定义 Layout 靠 measurables 与 keys 的索引一一对应，
    // 这里少一个节点会让后面所有键整体错位，且不会报错。
    if (spec.kind == KeyKind.Empty) {
        Spacer(modifier)
        return
    }

    var pressed by remember { mutableStateOf(false) }
    var swipedUp by remember { mutableStateOf(false) }
    val isModifier = isModifierKey(spec)
    // 有副字符的键需要滑动判定，不能按下就 down；
    // 无副字符的非修饰键完全忠实：按下 down，抬起 up，重复交给电脑。
    val hasAlt = spec.alt != null
    val shape = RoundedCornerShape(7.dp)

    val targetBg = when {
        pressed -> Color.White.copy(alpha = 0.20f)
        active -> UiAccent.copy(alpha = 0.78f)
        // 平时也要有底色，否则一片整屏黑按键难以定位
        spec.kind == KeyKind.Accent -> UiAccent.copy(alpha = 0.16f)
        spec.kind == KeyKind.Action -> Color.White.copy(alpha = 0.06f)
        spec.kind == KeyKind.Modifier -> Color.White.copy(alpha = 0.045f)
        else -> Color.White.copy(alpha = 0.025f)
    }
    // 过渡时长稍长，避免高亮一闪而过
    val bg by animateColorAsState(
        targetValue = targetBg,
        animationSpec = tween(durationMillis = 110),
        label = "key-bg",
    )

    // 边框按功能分层：Enter 最亮，功能键（删除 / Esc / F 行）次之，
    // 普通字母只需要提示轮廓，不能抢过内容
    val borderColor = when {
        active -> UiAccent
        spec.kind == KeyKind.Accent -> UiAccent.copy(alpha = 0.55f)
        spec.kind == KeyKind.Action -> Color.White.copy(alpha = 0.30f)
        spec.kind == KeyKind.Modifier -> Color.White.copy(alpha = 0.22f)
        else -> Color.White.copy(alpha = 0.15f)
    }
    val borderWidth = if (active) 1.5.dp else 1.dp

    Box(
        modifier = modifier
            .padding(2.dp)
            // L 形必须自绘：background/border 只能画矩形
            .then(
                if (lShapeBottomRatio == null) {
                    Modifier.background(bg, shape).border(borderWidth, borderColor, shape)
                } else {
                    Modifier.drawBehind {
                        val r = 7.dp.toPx()
                        val w = size.width
                        val h = size.height
                        val mid = h / 2f
                        val cut = w * (1f - lShapeBottomRatio)
                        val path = Path().apply {
                            moveTo(0f, r)
                            arcTo(Rect(0f, 0f, 2 * r, 2 * r), 180f, 90f, false)
                            lineTo(w - r, 0f)
                            arcTo(Rect(w - 2 * r, 0f, w, 2 * r), 270f, 90f, false)
                            lineTo(w, h - r)
                            arcTo(Rect(w - 2 * r, h - 2 * r, w, h), 0f, 90f, false)
                            lineTo(cut + r, h)
                            arcTo(Rect(cut, h - 2 * r, cut + 2 * r, h), 90f, 90f, false)
                            // 内凹角用二次贝塞尔倒圆角。
                            // 不能用 arcTo：它按椭圆弧计算，起点必须落在弧上，
                            // 否则 forceMoveTo=true 会断开路径，画出一条斜线。
                            lineTo(cut, mid + r)
                            quadraticBezierTo(cut, mid, cut - r, mid)
                            lineTo(0f, mid)
                            close()
                        }
                        drawPath(path, bg)
                        drawPath(path, borderColor, style = Stroke(borderWidth.toPx()))
                    }
                }
            )
            .pointerInput(spec) {
                // 上滑阈值换算成像素，抬手前全程实时判定（退回就取消预览）
                val swipeThreshold = 24.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    pressed = true
                    var up = false
                    var handledAsHold = false

                    if (spec.local) {
                        // 纯前端交互按钮：不发任何事件，只在抬起时走短按回调
                        waitForUpOrCancellation()
                    } else if (isModifier) {
                        // 修饰键：长按成立就一直按住，否刚落到短按 toggle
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
                    } else if (hasAlt) {
                        // 有副字符：按下不发，等松手时判断是点击还是上滑
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            val draggingUp =
                                change.position.y - down.position.y < -swipeThreshold
                            up = draggingUp
                            swipedUp = draggingUp
                            if (!change.pressed) break
                        }
                    } else {
                        // 无副字符且非修饰键：完全忠实，按下 down，松开发 up
                        handledAsHold = true
                        onHoldStart()
                        waitForUpOrCancellation()
                        onHoldEnd()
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
                color = UiTextDim.copy(alpha = 0.95f),
                fontSize = altTextSize.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 4.dp, top = 1.dp),
            )
        }
        Text(
            text = spec.displayRes?.let { stringResource(it) } ?: spec.label,
            color = UiText,
            fontSize = if (spec.label.length > 2) 9.sp else 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            textAlign = TextAlign.Center,
            // L 形下半只有右半，整体居中会显得偏下，放到上半部分的中心
            modifier = if (lShapeBottomRatio == null) {
                Modifier.align(Alignment.Center)
            } else {
                Modifier.align(Alignment.TopCenter).padding(top = 6.dp)
            },
        )

        // 上滑预览：仅当该键有副字符且已越过阈值时浮出
        if (swipedUp && spec.alt != null) {
            KeyPreview(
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
private fun KeyPreview(
    text: String,
    highlight: Boolean,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(42.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (highlight) UiAccent else UiKeyModifier)
            .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(10.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = UiText,
            fontSize = 19.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}
