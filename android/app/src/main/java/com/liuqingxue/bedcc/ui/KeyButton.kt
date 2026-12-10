package com.liuqingxue.bedcc.ui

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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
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
    /** 滑到没配置副键的方向：交给上层引导去编辑 */
    onEmptyDirection: (SwipeDir) -> Unit = {},
    /** 这个键是否支持四向手势。即使四个方向全空也要参与方向判定 */
    directionEnabled: Boolean = false,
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

    val haptics = LocalHaptics.current
    val hapticFeedback = androidx.compose.ui.platform.LocalHapticFeedback.current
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
    // 四个方向全空也要参与方向判定，否则永远走不到「引导去编辑」那条路
    val swipesEnabled = hasDirs || hasAlt || directionEnabled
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
                    // L 形键的下半左侧是空的（那里属于邻居键），不能响应。
                    // 触摸区域必须和画出来的形状一致，否则 Enter 会盖住 ↑。
                    if (lShapeBottomRatio != null) {
                        val midY = size.height / 2f
                        val cutX = size.width * (1f - lShapeBottomRatio)
                        if (down.position.y > midY && down.position.x < cutX) {
                            return@awaitEachGesture
                        }
                    }
                    pressed = true
                    if (haptics) {
                        hapticFeedback.performHapticFeedback(
                            androidx.compose.ui.hapticfeedback.HapticFeedbackType.KeyboardTap
                        )
                    }
                    var up = false
                    var dir: SwipeDir? = null
                    // 区分「从未滑动」与「滑过又退回中心」：
                    // 前者松手是点击，后者松手是取消
                    var everSwiped = false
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
                    } else if (swipesEnabled) {
                        // 三态手势，优先级：点击 → 滑动 → 长按
                        //
                        //   短按抬起且没偏移   → 点击
                        //   偏移越过阈值       → 进入方向模式，期间不发任何键
                        //                        松手在中心 = 取消
                        //                        松手在某方向 = 触发该方向
                        //   超时仍未抬起未偏移 → 长按，进入按住
                        //
                        // 关键是方向模式一旦建立就退出超时窗口 ——
                        // 否则滑到某个方向停住不动会被误判成长按。
                        val outcome = withTimeoutOrNull(longPressMs.toLong()) {
                            while (true) {
                                val e = awaitPointerEvent()
                                val c = e.changes.firstOrNull { it.id == down.id }
                                    ?: return@withTimeoutOrNull SwipeOutcome.Lifted
                                val dx = c.position.x - down.position.x
                                val dy = c.position.y - down.position.y
                                if (dx * dx + dy * dy > swipeThreshold * swipeThreshold) {
                                    dir = swipeDirectionOf(dx, dy)
                                    activeDir = dir
                                    everSwiped = true
                                    return@withTimeoutOrNull SwipeOutcome.Swiping
                                }
                                if (!c.pressed) return@withTimeoutOrNull SwipeOutcome.Lifted
                            }
                            @Suppress("UNREACHABLE_CODE")
                            SwipeOutcome.Lifted
                        }

                        when (outcome) {
                            SwipeOutcome.Lifted -> Unit   // 点击，下面统一处理
                            SwipeOutcome.Swiping -> {
                                // 方向模式：继续跟踪手指，松手位置决定结果
                                while (true) {
                                    val e = awaitPointerEvent()
                                    val c = e.changes.firstOrNull { it.id == down.id } ?: break
                                    val dx = c.position.x - down.position.x
                                    val dy = c.position.y - down.position.y
                                    if (dx * dx + dy * dy > swipeThreshold * swipeThreshold) {
                                        dir = swipeDirectionOf(dx, dy)
                                        activeDir = dir
                                        everSwiped = true
                                    } else {
                                        // 退回中心：预览消失，这次滑动作废
                                        dir = null
                                        activeDir = null
                                    }
                                    if (!c.pressed) break
                                }
                            }
                            null -> {
                                // 超时：既没抬起也没滑出去 = 长按
                                handledAsHold = true
                                onHoldStart()
                                waitForUpOrCancellation()
                                onHoldEnd()
                            }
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
                        when {
                            // 滑过又退回中心：取消，什么都不发
                            everSwiped && chosen == null -> Unit
                            chosen == null -> onGesture(false)   // 从未滑动 = 普通点击
                            spec.hasDirectionBinding(chosen) -> onDirectionGesture(chosen)
                            // 滑到空方向：不发送任何键，交给上层引导去编辑
                            else -> onEmptyDirection(chosen)
                        }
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
        // 槽位键：修饰键单字母贴顶，主键沉底，中间留白分开
        val binding = spec.binding
        val hasMods = binding != null && binding.modifiers.isNotEmpty()
        if (hasMods) {
            Text(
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
                    .padding(horizontal = 1.dp),
            )
        }

        Text(
            text = if (hasMods) {
                primaryDisplayName(binding!!.primaryKey)
            } else {
                spec.displayRes?.let { stringResource(it) } ?: spec.label
            },
            color = UiText,
            fontSize = if (hasMods) 14.sp else if (spec.label.length > 2) 9.sp else 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            textAlign = TextAlign.Center,
            // L 形下半只有右半，整体居中会显得偏下，放到上半部分的中心
            modifier = when {
                lShapeBottomRatio != null -> Modifier.align(Alignment.TopCenter).padding(top = 6.dp)
                hasMods -> Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp)
                else -> Modifier.align(Alignment.Center)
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

/**
 * 按键是否震动。
 *
 * 用 CompositionLocal 而不是逐层传参：这是全局开关，从 ControlRoot 到
 * KeyButton 要过四五层，塞进签名只会让每个中间组件都多一个无关参数。
 */
internal val LocalHaptics = staticCompositionLocalOf { true }

/** 一次滑动的判定结果 */
private enum class SwipeOutcome { Lifted, Swiping }

/** 按主导轴决定方向：横向位移大算左右，纵向大算上下 */
internal fun swipeDirectionOf(dx: Float, dy: Float): SwipeDir =
    if (abs(dx) > abs(dy)) {
        if (dx > 0) SwipeDir.Right else SwipeDir.Left
    } else {
        if (dy > 0) SwipeDir.Down else SwipeDir.Up
    }
