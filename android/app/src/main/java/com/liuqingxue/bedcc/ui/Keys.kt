package com.liuqingxue.bedcc.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import com.liuqingxue.bedcc.R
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
    /** 非空表示这是槽位填出来的键，按下时按序列依次发送 */
    val binding: KeyBinding? = null,
    /** 四个方向的副槽；为空表示该方向没有绑定 */
    val dirUp: KeyBinding? = null,
    val dirDown: KeyBinding? = null,
    val dirLeft: KeyBinding? = null,
    val dirRight: KeyBinding? = null,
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
