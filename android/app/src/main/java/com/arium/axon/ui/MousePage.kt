package com.arium.axon.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.sp
import com.arium.axon.R
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/** 基础灵敏度：与旧实现一致，再乘以用户配置 */
private const val BASE_SENSITIVITY = 2.2f
/** 单指移动的发送间隔 */
private const val MOVE_INTERVAL_MS = 16L
/** 两次点击的间隔阈值，小于它算双击 */
private const val DOUBLE_TAP_MS = 300L
/** 判定为拖动的累计距离 */
private const val DRAG_THRESHOLD_PX = 8f
/** 双指滚动每格累积距离 */
private const val SCROLL_STEP_PX = 12f
private const val SCROLL_INTERVAL_MS = 20L

/** 位移累积器，避免每个 pointer 事件都发包 */
private class MoveAccumulator {
    var dx = 0.0
    var dy = 0.0
    var lastSend = 0L
    fun take(): Pair<Double, Double> {
        val r = dx to dy
        dx = 0.0
        dy = 0.0
        return r
    }
}

/** 滚动节流独立计时，不与鼠标移动共用 */
private class ScrollThrottle {
    var last = 0L
}

@Composable
fun MousePage(
    sensitivity: Float,
    dragLocked: Boolean,
    modifierActive: Boolean,
    onMove: (Double, Double) -> Unit,
    onScroll: (Double) -> Unit,
    onClick: (String) -> Unit,
    onButton: (String, Boolean) -> Unit,
    onPinch: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val acc = remember { MoveAccumulator() }
    val scrollClock = remember { ScrollThrottle() }
    var lastTapTime by remember { mutableStateOf(0L) }
    var touchPoint by remember { mutableStateOf<Offset?>(null) }
    val effSensitivity = BASE_SENSITIVITY * sensitivity

    Row(
        modifier = modifier
            .fillMaxSize()
            .padding(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 8.dp),
    ) {
        // ---- 触摸板 ----
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .clip(RoundedCornerShape(18.dp))
                .background(UiPlate)
                .border(1.dp, UiBorder, RoundedCornerShape(18.dp))
                .pointerInput(dragLocked, modifierActive, effSensitivity) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val downTime = System.currentTimeMillis()
                        val isDoubleTap = downTime - lastTapTime < DOUBLE_TAP_MS
                        touchPoint = down.position
                        var pointerId = down.id
                        var totalDist = 0f
                        var isDrag = false
                        // 按下的瞬间就按住左键的三种情况：
                        //   拖动锁定 / 修饰键激活（Ctrl/Shift/Alt 拖选）/ 双击后拖拽
                        var leftHeld = dragLocked || modifierActive
                        if (leftHeld) onButton("left", true)

                        var twoFingerMode: String? = null
                        var lastZoomDist: Float? = null
                        var lastCenterY: Float? = null
                        var twoFingerScrollAcc = 0f
                        var twoFingerTapCandidate = false
                        var twoFingerMaxMove = 0f
                        var twoFingerUsed = false

                        while (true) {
                            val event = awaitPointerEvent()
                            if (!event.changes.any { it.pressed }) {
                                touchPoint = null
                                flushMove(acc, onMove)
                                if (leftHeld) {
                                    onButton("left", false)
                                } else {
                                    val duration = System.currentTimeMillis() - downTime
                                    when {
                                        // 双指轻点 = 右键
                                        twoFingerTapCandidate &&
                                            twoFingerMaxMove < 15f && duration < 300 -> {
                                            onClick("right")
                                            lastTapTime = System.currentTimeMillis()
                                        }
                                        // 单指轻点 = 左键
                                        !isDrag && !twoFingerUsed &&
                                            duration < 200 && totalDist < 15f -> {
                                            onClick("left")
                                            lastTapTime = System.currentTimeMillis()
                                        }
                                    }
                                }
                                break
                            }

                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.size == 2) {
                                twoFingerUsed = true
                                handleTwoFinger(
                                    first = pressed[0].position,
                                    second = pressed[1].position,
                                    mode = { twoFingerMode },
                                    setMode = { twoFingerMode = it },
                                    lastZoomDist = lastZoomDist,
                                    setLastZoomDist = { lastZoomDist = it },
                                    lastCenterY = lastCenterY,
                                    setLastCenterY = { lastCenterY = it },
                                    onMaxMove = { twoFingerMaxMove = max(twoFingerMaxMove, it) },
                                    onScrollAcc = { delta ->
                                        twoFingerScrollAcc += delta
                                        if (abs(twoFingerScrollAcc) > SCROLL_STEP_PX) {
                                            val now = System.currentTimeMillis()
                                            if (now - scrollClock.last >= SCROLL_INTERVAL_MS) {
                                                scrollClock.last = now
                                                onScroll(if (twoFingerScrollAcc > 0) 1.0 else -1.0)
                                                twoFingerScrollAcc = 0f
                                            }
                                        }
                                    },
                                    onPinch = onPinch,
                                    onFirstTwoFingerFrame = {
                                        twoFingerTapCandidate = true
                                        twoFingerMaxMove = 0f
                                    },
                                )
                                event.changes.forEach { it.consume() }
                            } else {
                                lastZoomDist = null
                                lastCenterY = null
                                twoFingerScrollAcc = 0f
                                twoFingerMode = null

                                val change = event.changes.firstOrNull { it.id == pointerId && it.pressed }
                                    ?: event.changes.firstOrNull { it.pressed }
                                if (change != null) {
                                    pointerId = change.id
                                    touchPoint = change.position
                                    val delta = change.position - change.previousPosition
                                    change.consume()
                                    val step = sqrt(delta.x * delta.x + delta.y * delta.y)
                                    totalDist += step
                                    if (totalDist > DRAG_THRESHOLD_PX) {
                                        isDrag = true
                                        // 双击后拖动 = 按住左键
                                        if (isDoubleTap && !leftHeld) {
                                            leftHeld = true
                                            onButton("left", true)
                                        }
                                    }
                                    acc.dx += delta.x * effSensitivity
                                    acc.dy += delta.y * effSensitivity
                                    val now = System.currentTimeMillis()
                                    if (now - acc.lastSend >= MOVE_INTERVAL_MS) {
                                        acc.lastSend = now
                                        val (dx, dy) = acc.take()
                                        if (dx != 0.0 || dy != 0.0) onMove(dx, dy)
                                    }
                                }
                            }
                        }
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = when {
                    dragLocked -> stringResource(R.string.mouse_hint_drag_locked)
                    modifierActive -> stringResource(R.string.mouse_hint_modifier_drag)
                    else -> stringResource(R.string.mouse_hint_fullscreen)
                },
                color = if (dragLocked || modifierActive) UiAccent.copy(alpha = 0.30f)
                else UiTextDim.copy(alpha = 0.28f),
                fontSize = 13.sp,
            )
            // 触点指示
            touchPoint?.let { pos ->
                Canvas(modifier = Modifier.fillMaxSize()) {
                    drawCircle(
                        color = UiAccent.copy(alpha = 0.15f),
                        radius = 44.dp.toPx(),
                        center = pos,
                    )
                    drawCircle(
                        color = UiAccent.copy(alpha = 0.65f),
                        radius = 5.dp.toPx(),
                        center = pos,
                    )
                }
            }
        }

        Spacer(Modifier.width(8.dp))
        ScrollRail(
            onScroll = onScroll,
            modifier = Modifier.width(62.dp).fillMaxHeight(),
        )
    }
}

private fun flushMove(acc: MoveAccumulator, onMove: (Double, Double) -> Unit) {
    val (dx, dy) = acc.take()
    if (dx != 0.0 || dy != 0.0) onMove(dx, dy)
}

/** 双指手势：一次判定滚动或缩放后锁定，中途不再切换 */
private fun handleTwoFinger(
    first: Offset,
    second: Offset,
    mode: () -> String?,
    setMode: (String?) -> Unit,
    lastZoomDist: Float?,
    setLastZoomDist: (Float?) -> Unit,
    lastCenterY: Float?,
    setLastCenterY: (Float?) -> Unit,
    onMaxMove: (Float) -> Unit,
    onScrollAcc: (Float) -> Unit,
    onPinch: (Boolean) -> Unit,
    onFirstTwoFingerFrame: () -> Unit,
) {
    val centerY = (first.y + second.y) / 2f
    val dist = sqrt((first.x - second.x) * (first.x - second.x) + (first.y - second.y) * (first.y - second.y))
    val prevDist = lastZoomDist
    val prevCenterY = lastCenterY
    if (prevDist == null || prevCenterY == null) {
        setLastZoomDist(dist)
        setLastCenterY(centerY)
        onFirstTwoFingerFrame()
        return
    }
    val deltaDist = dist - prevDist
    val deltaY = centerY - prevCenterY
    onMaxMove(max(abs(deltaY), abs(deltaDist)))

    if (mode() == null) {
        when {
            abs(deltaY) > 12f && abs(deltaY) > abs(deltaDist) * 1.2f -> setMode("scroll")
            abs(deltaDist) > 20f && abs(deltaDist) > abs(deltaY) * 1.2f -> setMode("pinch")
        }
    }
    when (mode()) {
        "scroll" -> onScrollAcc(deltaY)
        "pinch" -> if (abs(deltaDist) > 18f) onPinch(deltaDist > 0)
    }
    setLastZoomDist(dist)
    setLastCenterY(centerY)
}

/** 右侧滚轮：整块区域接收上下拖拽 */
@Composable
private fun ScrollRail(
    onScroll: (Double) -> Unit,
    modifier: Modifier = Modifier,
) {
    val acc = remember { MoveAccumulator() }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(24.dp))
            .background(Color.White.copy(alpha = 0.04f))
            .border(1.dp, UiBorder, RoundedCornerShape(24.dp))
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var step = 0f
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        val dy = change.position.y - change.previousPosition.y
                        change.consume()
                        step += dy
                        if (abs(step) > 18f) {
                            val now = System.currentTimeMillis()
                            if (now - acc.lastSend >= SCROLL_INTERVAL_MS) {
                                acc.lastSend = now
                                onScroll(if (step > 0) 1.0 else -1.0)
                                step = 0f
                            }
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val gap = 22.dp.toPx()
            val inset = 12.dp.toPx()
            var y = 0f
            while (y < size.height + gap) {
                drawLine(
                    color = UiBorder.copy(alpha = 0.30f),
                    start = Offset(inset, y),
                    end = Offset(size.width - inset, y),
                    strokeWidth = 1f,
                )
                y += gap
            }
        }
        Text(
            text = "SCROLL",
            color = UiTextDim.copy(alpha = 0.40f),
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 2.sp,
            modifier = Modifier.rotate(90f),
        )
    }
}
