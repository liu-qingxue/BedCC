package com.arium.axon.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.math.roundToInt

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
    /** 非空表示这是可配置槽位 */
    slotId: String? = null,
    /** 编辑模式下所有槽位都可点，否则只有空槽位可点 */
    editing: Boolean = false,
    onSlotClick: (String) -> Unit = {},
    /** 编辑模式下四向滑动：改这个方向的副键。参数是键名与方向 */
    onDirectionEdit: (String, SwipeDir) -> Unit = { _, _ -> },
    /** 使用模式下四向滑动：执行该方向的副键 */
    onDirectionGesture: (SwipeDir) -> Unit = {},
) {
    // 空槽位：画一圈虚线提示「这里可以填」，同时必须产生布局节点 ——
    // 自定义 Layout 靠 measurables 与 keys 的索引一一对应，
    // 少一个节点会让后面所有键整体错位，而且不会报错。
    if (spec.kind == KeyKind.Empty) {
        Box(
            modifier = modifier
                .padding(2.dp)
                // 空槽位任何时候都能点开选择器直接填
                .then(
                    if (slotId != null) Modifier.clickable { onSlotClick(slotId) }
                    else Modifier
                )
                .drawBehind {
                    val r = 7.dp.toPx()
                    val path = Path().apply {
                        addRoundRect(
                            androidx.compose.ui.geometry.RoundRect(
                                0f, 0f, size.width, size.height,
                                androidx.compose.ui.geometry.CornerRadius(r),
                            )
                        )
                    }
                    drawPath(
                        path,
                        UiBorder.copy(alpha = 0.45f),
                        style = Stroke(
                            width = 1.dp.toPx(),
                            pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(
                                floatArrayOf(6.dp.toPx(), 5.dp.toPx())
                            ),
                        ),
                    )
                },
        )
        return
    }

    var pressed by remember { mutableStateOf(false) }
    var swipedUp by remember { mutableStateOf(false) }
    // 手指当前停在哪个方向：用于实时显示预览气泡
    var activeDir by remember { mutableStateOf<SwipeDir?>(null) }
    // 键在窗口中的位置与尺寸：预览气泡要贴着它画，并与之同大小
    var anchor by remember { mutableStateOf<androidx.compose.ui.layout.LayoutCoordinates?>(null) }
    val isModifier = isModifierKey(spec)
    // 有副字符的键需要滑动判定，不能按下就 down；
    // 无副字符的非修饰键完全忠实：按下 down，抬起 up，重复交给电脑。
    val hasAlt = spec.alt != null
    val hasDirs = spec.dirUp != null || spec.dirDown != null ||
        spec.dirLeft != null || spec.dirRight != null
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
            .onGloballyPositioned { anchor = it }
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
            .pointerInput(spec, editing) {
                // 编辑模式下槽位只负责「打开编辑器」，不发送任何按键
                if (editing) {
                    // 编辑模式：点 = 改主键，往某个方向滑 = 改那个方向的副键。
                    // 这样四角副键也能进编辑器，不需要给它们各开一个入口。
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        pressed = true
                        val threshold = 24.dp.toPx()
                        var dir: SwipeDir? = null
                        while (true) {
                            val e = awaitPointerEvent()
                            val c = e.changes.firstOrNull { it.id == down.id } ?: break
                            val dx = c.position.x - down.position.x
                            val dy = c.position.y - down.position.y
                            if (dir == null &&
                                dx * dx + dy * dy > threshold * threshold
                            ) {
                                dir = if (abs(dx) > abs(dy)) {
                                    if (dx > 0) SwipeDir.Right else SwipeDir.Left
                                } else {
                                    if (dy > 0) SwipeDir.Down else SwipeDir.Up
                                }
                            }
                            if (!c.pressed) break
                        }
                        pressed = false
                        val chose = dir
                        if (chose != null) {
                            onDirectionEdit(spec.label, chose)
                        } else {
                            slotId?.let(onSlotClick)
                        }
                    }
                    return@pointerInput
                }
                // 上滑阈值换算成像素，抬手前全程实时判定（退回就取消预览）
                val swipeThreshold = 24.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    pressed = true
                    var up = false
                    var dir: SwipeDir? = null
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
                    } else if (hasDirs || hasAlt) {
                        // 有副键：按下不发，松手时按位移方向决定触发哪一个。
                        // 斜着滑也能判定 —— 看主轴，取绝对值大的那个分量。
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            val dx = change.position.x - down.position.x
                            val dy = change.position.y - down.position.y
                            if (dx * dx + dy * dy > swipeThreshold * swipeThreshold) {
                                val now = if (abs(dx) > abs(dy)) {
                                    if (dx > 0) SwipeDir.Right else SwipeDir.Left
                                } else {
                                    if (dy > 0) SwipeDir.Down else SwipeDir.Up
                                }
                                dir = now
                                activeDir = now
                            } else {
                                // 退回原点：预览消失，同时取消这次执行 ——
                                // 必须滑出去并在外面松手才算数
                                activeDir = null
                                dir = null
                            }
                            up = dir == SwipeDir.Up
                            swipedUp = up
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
                    activeDir = null
                    if (!handledAsHold) {
                        val chosen = dir
                        if (chosen != null && spec.hasDirectionBinding(chosen)) {
                            onDirectionGesture(chosen)
                        } else if (chosen == null) {
                            // 没滑动 = 普通点击
                            onGesture(false)
                        }
                        // 滑了但那个方向没绑副键：什么都不发，避免误触
                    }
                }
            },
    ) {
        // 第二字符（数字键的 ! @ #、符号键的 _ + 等）：右上角。
        // 它表示「按住 Shift 能打出来」，和方向副键不是一回事，所以分开画。
        spec.alt?.let { alt ->
            Text(
                text = alt,
                color = UiTextDim.copy(alpha = 0.95f),
                fontSize = altTextSize.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = 4.dp, top = 1.dp),
            )
        }

        // 四个方向的副键：只画已绑定的，且避开右上角（那里是第二字符）。
        DirectionBadge(spec.dirUp, Alignment.TopStart, altTextSize)
        DirectionBadge(spec.dirRight, Alignment.TopEnd, altTextSize)
        DirectionBadge(spec.dirLeft, Alignment.BottomStart, altTextSize)
        DirectionBadge(spec.dirDown, Alignment.BottomEnd, altTextSize)
        // 带修饰键的槽位：修饰键缩小放上面，主键留在下面。
        // 原来把 "Ctrl+Shift+v" 塞成一行，修饰键一多主键就被挤没了。
        val binding = spec.binding
        val hasMods = binding != null && binding.modifiers.isNotEmpty()
        if (hasMods) {
            Text(
                // 单字母 + 号连接：Ctrl+Shift → C+S。
                // 四个修饰键时 C+S+A+W 一行放不下，允许折成两行，
                // 宁可占高也不要被截断（截断等于信息丢失）。
                text = binding!!.modifiers.joinToString("+") { modLetter(it) },
                color = UiTextDim.copy(alpha = 0.9f),
                fontSize = 7.sp,
                lineHeight = 8.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                softWrap = true,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 0.dp)
                    .padding(horizontal = 1.dp),
            )
        }

        Text(
            text = if (hasMods) {
                // 主键只显示自己的名字，不再带修饰键前缀
                binding!!.primaryKey.let { primaryDisplayName(it) }
            } else {
                spec.displayRes?.let { stringResource(it) } ?: spec.label
            },
            color = UiText,
            fontSize = if (hasMods) 14.sp else if (spec.label.length > 2) 9.sp else 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            textAlign = TextAlign.Center,
            // L 形下半只有右半，整体居中会显得偏下，放到上半部分的中心
            modifier = if (lShapeBottomRatio == null) {
                if (hasMods) Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp)
                else Modifier.align(Alignment.Center)
            } else {
                Modifier.align(Alignment.TopCenter).padding(top = 6.dp)
            },
        )

        // 滑动预览：手指停在某个方向时，在该侧浮出气泡。
        // 用 Popup 而不是 Box 内部偏移 —— 内部偏移仍属于键自己的绘制层，
        // 相邻键后画就会盖上来，文字会透过去。
        activeDir?.let { d ->
            val binding = spec.bindingFor(d)
            val coords = anchor
            if (binding != null && coords != null) {
                val size = coords.size
                val pos = coords.positionInWindow()
                val px = pos.x.roundToInt()
                val py = pos.y.roundToInt()
                val provider = remember(d, px, py, size) {
                    KeyPreviewPositionProvider(dir = d, x = px, y = py, w = size.width, h = size.height)
                }
                Popup(popupPositionProvider = provider, properties = PopupProperties(focusable = false)) {
                    val density = LocalDensity.current
                    val wDp = with(density) { (size.width * 0.85f).toDp() }
                    val hDp = with(density) { (size.height * 0.85f).toDp() }
                    KeyPreview(
                        text = compactBindingLabel(binding),
                        highlight = true,
                        modifier = Modifier.size(wDp, hDp),
                    )
                }
            }
        }
    }
}

/** 键外侧弹出的预览气泡。宽度随内容伸缩，最长也就 CS+Enter 这种 */
@Composable
private fun KeyPreview(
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
private fun KeySpec.hasDirectionBinding(dir: SwipeDir): Boolean = when (dir) {
    SwipeDir.Up -> dirUp != null
    SwipeDir.Down -> dirDown != null
    SwipeDir.Left -> dirLeft != null
    SwipeDir.Right -> dirRight != null
}

/** 主键在键面上的显示名 */
private fun primaryDisplayName(key: String): String = when (key) {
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
    else -> key
}

/**
 * 副键的紧凑写法。
 *
 * 角落只有一两个字的位置，`Ctrl+Shift+V` 这种放不下。修饰键各取首字母，
 * 用 `+` 连起来：`CS+V`。信息没有丢，肉眼也能读。
 */
internal fun compactBindingLabel(binding: KeyBinding): String {
    if (binding.modifiers.isEmpty()) return binding.label

    // 只有 Shift 一个修饰键时，显示成它实际打出的符号：
    // Shift+1 → !、Shift+[ → {、Shift+a → A。
    // 这些不是独立键，是 Shift 的加工结果，显示成 "S+1" 反而看不懂。
    if (binding.modifiers == listOf("Shift_L")) {
        shiftSymbolOf(binding.primaryKey)?.let { return it }
    }

    return binding.modifiers.joinToString("") {
        when (it) {
            "Control_L" -> "C"
            "Shift_L" -> "S"
            "Alt_L" -> "A"
            "Super_L" -> "W"
            else -> it.take(1)
        }
    } + "+" + primaryDisplayName(binding.primaryKey)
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
private val BadgeHeight = 20.dp

/** 角落副键：未绑定则不画 */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.DirectionBadge(
    binding: KeyBinding?,
    corner: Alignment,
    textSize: Float,
) {
    if (binding == null) return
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
        contentAlignment = when {
            atStart && atTop -> Alignment.TopStart
            atEnd && atTop -> Alignment.TopEnd
            atStart -> Alignment.BottomStart
            else -> Alignment.BottomEnd
        },
    ) {
        // 只有 Shift 一个修饰键时，直接显示它打出的字符（Shift+1 → !）。
        // 用户配的是组合，但看到的是结果，这和键面其他地方保持一致。
        val shiftOnly = mods.size == 1 && mods[0] == "Shift_L"
        val symbol = if (shiftOnly) shiftSymbolOf(binding.primaryKey) else null

        if (mods.isEmpty()) {
            Text(
                text = binding.label,
                color = UiTextDim.copy(alpha = 0.9f),
                fontSize = (textSize * 0.9f).sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                softWrap = false,
            )
        } else if (symbol != null) {
            Text(
                text = symbol,
                color = UiTextDim.copy(alpha = 0.9f),
                fontSize = (textSize * 0.9f).sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                softWrap = false,
            )
        } else {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = mods.joinToString("") { modLetter(it) },
                    color = UiTextDim.copy(alpha = 0.9f),
                    fontSize = (textSize * 0.75f).sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    softWrap = false,
                )
                Text(
                    text = "+" + primaryDisplayName(binding.primaryKey),
                    color = UiTextDim.copy(alpha = 0.75f),
                    fontSize = (textSize * 0.62f).sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

/** 修饰键单字母 */
private fun modLetter(key: String): String = when (key) {
    "Control_L" -> "C"
    "Shift_L" -> "S"
    "Alt_L" -> "A"
    "Super_L" -> "W"
    else -> key.take(1)
}


/** 气泡贴在键的外侧，尺寸跟随键本身 */
private class KeyPreviewPositionProvider(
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
