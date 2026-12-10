package com.arium.axon.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.withTimeoutOrNull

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
            .pointerInput(spec, editing) {
                // 编辑模式下槽位只负责「打开编辑器」，不发送任何按键
                if (editing && slotId != null) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        pressed = true
                        waitForUpOrCancellation()
                        pressed = false
                        onSlotClick(slotId)
                    }
                    return@pointerInput
                }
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
        // 带修饰键的槽位：修饰键缩小放上面，主键留在下面。
        // 原来把 "Ctrl+Shift+v" 塞成一行，修饰键一多主键就被挤没了。
        val binding = spec.binding
        val hasMods = binding != null && binding.modifiers.isNotEmpty()
        if (hasMods) {
            Text(
                text = binding!!.modifiers.joinToString("+") { modShortName(it) },
                color = UiTextDim.copy(alpha = 0.9f),
                fontSize = 8.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .align(if (lShapeBottomRatio == null) Alignment.TopCenter else Alignment.TopCenter)
                    .padding(top = if (lShapeBottomRatio == null) 4.dp else 6.dp)
                    .padding(horizontal = 2.dp),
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
                if (hasMods) Modifier.align(Alignment.Center).padding(top = 7.dp)
                else Modifier.align(Alignment.Center)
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

/** 修饰键在键面上的短名 */
private fun modShortName(key: String): String = when (key) {
    "Control_L" -> "Ctrl"
    "Shift_L" -> "Shift"
    "Alt_L" -> "Alt"
    "Super_L" -> "Win"
    else -> key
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
