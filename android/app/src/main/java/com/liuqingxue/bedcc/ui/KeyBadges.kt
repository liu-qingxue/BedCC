package com.liuqingxue.bedcc.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.PopupPositionProvider

@Composable
internal fun KeyPreview(
    text: String,
    highlight: Boolean,
    modifier: Modifier = Modifier,
) {
    // 内容越长字越小，避免气泡把键盘盖住一大片
    val font = when {
        text.length <= 2 -> 19
        text.length == 3 -> 16
        text.length == 4 -> 14
        else -> 12
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (highlight) UiAccent else UiKeyModifier)
            .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(10.dp))
            .padding(horizontal = 6.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = UiText,
            fontSize = font.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            textAlign = TextAlign.Center,
        )
    }
}

/** 取某个方向的绑定，没有则为 null */
internal fun KeySpec.bindingFor(dir: SwipeDir): KeyBinding? = when (dir) {
    SwipeDir.Up -> dirUp
    SwipeDir.Down -> dirDown
    SwipeDir.Left -> dirLeft
    SwipeDir.Right -> dirRight
}

/** 这个方向是否配了副键 */
internal fun KeySpec.hasDirectionBinding(dir: SwipeDir): Boolean = when (dir) {
    SwipeDir.Up -> dirUp != null
    SwipeDir.Down -> dirDown != null
    SwipeDir.Left -> dirLeft != null
    SwipeDir.Right -> dirRight != null
}

/** 主键在键面上的显示名 */
internal fun primaryDisplayName(key: String): String = when (key) {
    "Return" -> "Enter"
    "BackSpace" -> "⌫"
    "space" -> "␣"
    "Escape" -> "Esc"
    "CapsLock" -> "CAP"
    "Prior" -> "PgUp"
    "Next" -> "PgDn"
    "Insert" -> "Ins"
    "Delete" -> "Del"
    "Print" -> "PrtSc"
    "Up" -> "↑"
    "Down" -> "↓"
    "Left" -> "←"
    "Right" -> "→"
    // 符号键的键名和键面字符不一样，副键上要显示字符
    "Grave" -> "`"
    "Minus" -> "-"
    "Equal" -> "="
    "BracketLeft" -> "["
    "BracketRight" -> "]"
    "Backslash" -> "\\"
    "Semicolon" -> ";"
    "Apostrophe" -> "'"
    "Comma" -> ","
    "Dot" -> "."
    "Slash" -> "/"
    else -> key
}

/**
 * 副键的紧凑写法。
 *
 * 角落只有一两个字的位置，`Ctrl+Shift+V` 这种放不下。修饰键各取首字母，
 * 用 `+` 连起来：`CS+V`。信息没有丢，肉眼也能读。
 */
/**
 * 副键的显示文本。
 *
 * 只显示主键 —— 修饰键不写字，由颜色表达。
 * 唯一的例外是「只有 Shift」时显示它打出的符号（Shift+1 → !、Shift+[ → {），
 * 因为那本身就是这个组合的全部信息。
 */
internal fun compactBindingLabel(binding: KeyBinding): String {
    if (binding.modifiers == listOf("Shift_L")) {
        shiftSymbolOf(binding.primaryKey)?.let { return it }
    }
    return primaryDisplayName(binding.primaryKey)
}

/**
 * Shift + 某键 → 实际打出的字符（US 布局）。
 *
 * 只用于显示。真正的产出仍由系统按当前键盘布局决定，
 * 这里列的是最常见的那一套。
 */
internal fun shiftSymbolOf(key: String): String? = when (key) {
    "Grave" -> "~"
    "1" -> "!"; "2" -> "@"; "3" -> "#"; "4" -> "$"; "5" -> "%"
    "6" -> "^"; "7" -> "&"; "8" -> "*"; "9" -> "("; "0" -> ")"
    "Minus" -> "_"
    "Equal" -> "+"
    "BracketLeft" -> "{"
    "BracketRight" -> "}"
    "Backslash" -> "|"
    "Semicolon" -> ":"
    "Apostrophe" -> "\""
    "Comma" -> "<"
    "Dot" -> ">"
    "Slash" -> "?"
    else -> if (key.length == 1 && key[0] in 'a'..'z') key.uppercase() else null
}

/** 角落显示区：固定宽高，内容在里面自适应，绝不撑开 */
private val BadgeWidth = 34.dp
private val BadgeHeight = 24.dp

/** 角落副键：未绑定则不画 */
@Composable
internal fun BoxScope.DirectionBadge(
    binding: KeyBinding?,
    corner: Alignment,
    textSize: Float,
) {
    if (binding == null) return
    // 颜色规则作用在副键上：它带哪些修饰键，看文字颜色
    val color = LocalColorRules.current
        .colorFor(binding.modifiers)
        ?.let { Color(it) }
        ?: UiTextDim.copy(alpha = 0.9f)
    val atStart = corner == Alignment.TopStart || corner == Alignment.BottomStart
    val atEnd = corner == Alignment.TopEnd || corner == Alignment.BottomEnd
    val atTop = corner == Alignment.TopStart || corner == Alignment.TopEnd

    // 组合键拆两行：修饰键一行、主键一行。角落宽度固定，
    // 单行写 "CS+v" 会横着溢出到相邻键上去。
    val mods = binding.modifiers
    Box(
        modifier = Modifier
            .align(corner)
            .size(BadgeWidth, BadgeHeight)
            .padding(
                start = if (atStart) 3.dp else 0.dp,
                end = if (atEnd) 3.dp else 0.dp,
                top = if (atTop) 1.dp else 0.dp,
                bottom = if (atTop) 0.dp else 1.dp,
            ),
        // 内容在角落区里居中，不贴边 —— `_` 这类字符的笔画落在基线下方，
        // 贴顶对齐时整条下线会被挤到可视边界外，看起来像没显示。
        contentAlignment = when {
            atStart && atTop -> Alignment.TopStart
            atEnd && atTop -> Alignment.TopEnd
            atStart -> Alignment.BottomStart
            else -> Alignment.BottomEnd
        },
    ) {
        // 只显示主键。修饰键不写字，改由颜色表达。
        Text(
            text = compactBindingLabel(binding),
            color = color,
            fontSize = (textSize * 0.9f).sp,
            lineHeight = (textSize * 1.1f).sp,
            // 让下划线这类贴基线的字符也有完整高度
            modifier = Modifier.wrapContentHeight(Alignment.CenterVertically, unbounded = true),
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/** 修饰键单字母 */
internal fun modLetter(key: String): String = when (key) {
    "Control_L" -> "C"
    "Shift_L" -> "S"
    "Alt_L" -> "A"
    "Super_L" -> "W"
    else -> key.take(1)
}


/** 气泡贴在键的外侧，尺寸跟随键本身 */
internal class KeyPreviewPositionProvider(
    private val dir: SwipeDir,
    private val x: Int,
    private val y: Int,
    private val w: Int,
    private val h: Int,
) : androidx.compose.ui.window.PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: androidx.compose.ui.unit.IntRect,
        windowSize: androidx.compose.ui.unit.IntSize,
        layoutDirection: androidx.compose.ui.unit.LayoutDirection,
        popupContentSize: androidx.compose.ui.unit.IntSize,
    ): androidx.compose.ui.unit.IntOffset {
        val gap = 4
        val px = when (dir) {
            SwipeDir.Left -> x - popupContentSize.width - gap
            SwipeDir.Right -> x + w + gap
            else -> x + (w - popupContentSize.width) / 2
        }
        val py = when (dir) {
            SwipeDir.Up -> y - popupContentSize.height - gap
            SwipeDir.Down -> y + h + gap
            else -> y + (h - popupContentSize.height) / 2
        }
        return androidx.compose.ui.unit.IntOffset(px, py)
    }
}
