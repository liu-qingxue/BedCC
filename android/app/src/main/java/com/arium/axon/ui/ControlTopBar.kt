package com.arium.axon.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.sp
import com.arium.axon.R

private fun isActive(spec: KeySpec, state: KeyboardState): Boolean = when (spec.label) {
    "Shift" -> state.shift
    "Ctrl" -> state.ctrl
    "Alt" -> state.alt
    "Win" -> state.win
    "拖动" -> state.dragLocked
    else -> false
}

/**
 * 修饰键状态的唯一写入口。
 *
 * 「改本地状态」和「发 down/up」必须成对发生：只改状态不发消息，后端会卡在
 * 按下；只发消息不改状态，本地下次判定就会重复发送或漏发。
 * 把所有修饰键操作都收口到这里，就不会出现其中一半被漏掉的情况。
 *
 * 可靠性来自传输层：WS 基于 TCP，消息不丢不乱序，所以「发了就一定到」。
 * 唯一会失同步的是断线，由 [resetModifiersLocal] 在离开控制页时兜底。
 */
internal fun applyModifier(
    key: String,
    down: Boolean,
    state: KeyboardState,
    sink: ControlSink,
) {
    when (key) {
        "Shift_L" -> state.shift = down
        "Control_L" -> state.ctrl = down
        "Alt_L" -> state.alt = down
        "Super_L" -> state.win = down
        else -> return
    }
    sink.key(key, down)
}

/**
 * 按下一个槽位绑定。
 *
 * 组合键的「按住」语义：修饰键全程按着，主键跟随手指。
 * 所以按下时先把修饰键压住，再压主键；松开时反过来。
 * 快速点击自然退化成「按下就松开」，不需要另设一条路径。
 */
internal fun pressBinding(binding: KeyBinding, state: KeyboardState, sink: ControlSink) {
    // 只有组合键才清残留修饰键。单键绑定必须原样保留面板上按着的修饰键 ——
    // 无条件清理会让「Shift 锁定 + 点 [ 」也把 Shift 清掉，于是打不出 {。
    if (binding.modifiers.isNotEmpty()) {
        clearAllModifiers(state, sink)
    }
    binding.modifiers.forEach { sink.key(it, true) }
    sink.key(binding.primaryKey, true)
}

/** 松开一个槽位绑定：先抬主键，再逆序抬修饰键 */
internal fun releaseBinding(binding: KeyBinding, sink: ControlSink) {
    sink.key(binding.primaryKey, false)
    binding.modifiers.reversed().forEach { sink.key(it, false) }
}

/** 只清本地状态，不发消息。用于断线/离开控制页，此时通道已经不可用 */
internal fun resetModifiersLocal(state: KeyboardState) {
    state.shift = false
    state.ctrl = false
    state.alt = false
    state.win = false
}

/**
 * 一次按键的语义分发。
 * 只计算「要发什么」并回调 onSend，不关心背后是 WS / BT / UDP。
 */
/** 修饰键 → 服务端键名。CAP 不在此列，它要按虚拟/真实模式区分处理 */
private fun modifierProtocolName(label: String): String? = when (label) {
    "Shift" -> "Shift_L"
    "Ctrl" -> "Control_L"
    "Alt" -> "Alt_L"
    "Win" -> "Super_L"
    else -> null
}

/**
 * 一次按键的语义分发 —— 全部产生 down/up 状态事件，不拼装组合字符串。
 *
 * 组合效果（Ctrl+C）由服务端根据「此刻哪些键按着」计算。
 */
internal fun dispatch(
    spec: KeySpec,
    swipedUp: Boolean,
    state: KeyboardState,
    modifierLocks: ModifierLockConfig,
    sink: ControlSink,
    onOpenSettings: () -> Unit,
) {
    // 设置键：只开设置页
    if (spec.label == "⚙") {
        onOpenSettings()
        return
    }

    // 拖动锁定：纯前端开关
    if (spec.label == "拖动") {
        state.dragLocked = !state.dragLocked
        return
    }

    // 鼠标按钮：中键短按是一次点击（浏览器开/关标签），按住则生效到松手
    spec.button?.let { name ->
        sink.button(name, true)
        sink.button(name, false)
        return
    }

    // CAP：CapsLock 是 toggle 键，必须 down + up 才翻转一次，前端不维护状态
    if (spec.label == "CAP") {
        sink.key("CapsLock", true)
        sink.key("CapsLock", false)
        return
    }

    // 其他修饰键：翻转状态并同步 down/up
    modifierProtocolName(spec.label)?.let { modName ->
        applyModifier(modName, !isActive(spec, state), state, sink)
        return
    }

    // 槽位绑定：可能是组合键（如 Ctrl+Shift+V）
    //
    // 执行前必须先清掉所有已按下的修饰键。否则面板上锁定着的 Shift / Ctrl
    // 会和组合键自身的修饰键叠加，服务端拼出来的是 Ctrl+Shift+Shift+V 这种
    // 状态不一致的东西，表现就是「按了没反应」或打出意外的字符。
    spec.binding?.let { binding ->
        clearAllModifiers(state, sink)

        binding.modifiers.forEach { sink.key(it, true) }
        sink.key(binding.primaryKey, true)
        sink.key(binding.primaryKey, false)
        binding.modifiers.reversed().forEach { sink.key(it, false) }
        return
    }

    // 上滑 = Shift + 主键。前端不发任何字符，大小写由服务端根据 Shift 拼合。
    if (swipedUp && spec.alt != null) {
        sink.key("Shift_L", true)
        sink.key(spec.send, true)
        sink.key(spec.send, false)
        sink.key("Shift_L", false)
        return
    }

    // 普通键：keycode down + up
    sink.key(spec.send, true)
    sink.key(spec.send, false)

    // 按各修饰键自己的配置决定是否释放（锁定的保持，一次性的清掉）
    releaseModifiers(state, modifierLocks, sink)
}

/**
 * 释放所有修饰键，不管它是锁定还是一次性。
 *
 * 组合键执行前调用：组合键自己会按下需要的修饰键，之前残留的状态
 * 只会干扰结果。锁定状态也一并清掉，因为「锁定」的语义是「下一次
 * 按键带上它」，而组合键已经把自己的修饰键带上了。
 */
internal fun clearAllModifiers(state: KeyboardState, sink: ControlSink) {
    if (state.shift) applyModifier("Shift_L", false, state, sink)
    if (state.ctrl) applyModifier("Control_L", false, state, sink)
    if (state.alt) applyModifier("Alt_L", false, state, sink)
    if (state.win) applyModifier("Super_L", false, state, sink)
}

/** 释放处于一次性模式的修饰键；锁定模式的不动 */
private fun releaseModifiers(
    state: KeyboardState,
    locks: ModifierLockConfig,
    sink: ControlSink,
) {
    if (state.shift && !locks.shift) applyModifier("Shift_L", false, state, sink)
    if (state.ctrl && !locks.ctrl) applyModifier("Control_L", false, state, sink)
    if (state.alt && !locks.alt) applyModifier("Alt_L", false, state, sink)
    if (state.win && !locks.win) applyModifier("Super_L", false, state, sink)
}

/** 把状态判定与回调接好，交给 KeyButton 只管画和收手势 */
@Composable
internal fun KeyCell(
    spec: KeySpec,
    state: KeyboardState,
    modifierLocks: ModifierLockConfig,
    altTextSize: Float,
    longPressMs: Float,
    sink: ControlSink,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    lShapeBottomRatio: Float? = null,
    slotId: String? = null,
    editing: Boolean = false,
    onSlotClick: (String) -> Unit = {},
    onDirectionEdit: (String, SwipeDir) -> Unit = { _, _ -> },
    onEmptyDirection: (String, SwipeDir) -> Unit = { _, _ -> },
) {
    val dirsSupported = supportsDirectionSlots(spec, slotId)
    val modName = modifierProtocolName(spec.label)
    KeyButton(
        modifier = modifier,
        lShapeBottomRatio = lShapeBottomRatio,
        slotId = slotId,
        editing = editing,
        directionEnabled = dirsSupported,
        onSlotClick = onSlotClick,
        onDirectionEdit = onDirectionEdit,
        // 在 KeyCell 里判断：只有这里同时握着 spec 和 slotId。
        // 上游拿 label 去 layout 里找是找不到右侧槽位的 —— 那 8 格不在网格里。
        onEmptyDirection = { dir ->
            if (supportsDirectionSlots(spec, slotId)) {
                onEmptyDirection(slotId ?: spec.label, dir)
            }
        },
        // 滑动触发副键：一次完整的按下+松开
        onDirectionGesture = { dir ->
            val binding = when (dir) {
                SwipeDir.Up -> spec.dirUp
                SwipeDir.Down -> spec.dirDown
                SwipeDir.Left -> spec.dirLeft
                SwipeDir.Right -> spec.dirRight
            }
            if (binding != null) {
                pressBinding(binding, state, sink)
                releaseBinding(binding, sink)
            }
        },
        spec = spec,
        active = isActive(spec, state),
        altTextSize = altTextSize,
        longPressMs = longPressMs,
        onGesture = { swipedUp ->
            dispatch(spec, swipedUp, state, modifierLocks, sink, onOpenSettings)
        },
        // 长按：修饰键是按住生效，普通键是发 key down 交给后端重复
        onHoldStart = {
            when {
                spec.button != null -> sink.button(spec.button, true)
                spec.binding != null -> pressBinding(spec.binding!!, state, sink)
                isModifierKey(spec) -> modName?.let { applyModifier(it, true, state, sink) }
                else -> sink.key(spec.send, true)
            }
        },
        onHoldEnd = {
            when {
                spec.button != null -> sink.button(spec.button, false)
                spec.binding != null -> releaseBinding(spec.binding!!, sink)
                isModifierKey(spec) -> modName?.let { applyModifier(it, false, state, sink) }
                else -> {
                    sink.key(spec.send, false)
                    // 按住结束，一次性修饰键也要跟着释放
                    releaseModifiers(state, modifierLocks, sink)
                }
            }
        },
    )
}

/**
 * 顶部操作条：鼠标页与键盘页共用，保证设置按钮位置一致。
 *
 *   <leading...> | → 目标模式（占满剩余） | ⚙ | <trailing...>
 *
 * 鼠标页 leading=[Ctrl,Shift] trailing=[Alt,Mid,Drag]
 * 键盘页 leading=[Ctrl,Win]   trailing=[Alt]
 */
@Composable
internal fun ControlTopBar(
    mode: ControlMode,
    leading: List<KeySpec>,
    trailing: List<KeySpec>,
    state: KeyboardState,
    modifierLocks: ModifierLockConfig,
    altTextSize: Float,
    longPressMs: Float,
    sink: ControlSink,
    onOpenSettings: () -> Unit,
    onToggleMode: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(52.dp)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 左半区
        Row(modifier = Modifier.weight(1f).fillMaxHeight()) {
            leading.forEach { spec ->
                KeyCell(
                    spec, state, modifierLocks, altTextSize, longPressMs, sink, onOpenSettings,
                    modifier = Modifier.weight(spec.weight).fillMaxHeight(),
                )
            }
        }

        // 中间切换区：固定宽度，两个页面大小一致
        Box(
            modifier = Modifier
                .width(200.dp)
                .fillMaxHeight()
                .padding(horizontal = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            ModeChip(
                targetLabel = if (mode == ControlMode.Mouse) {
                        stringResource(R.string.top_target_keyboard)
                    } else {
                        stringResource(R.string.top_target_mouse)
                    },
                onClick = onToggleMode,
            )
        }

        // 右半区：设置固定紧跟切换按钮
        Row(modifier = Modifier.weight(1f).fillMaxHeight()) {
            KeyCell(
                TopSettings, state, modifierLocks, altTextSize, longPressMs, sink, onOpenSettings,
                modifier = Modifier.weight(TopSettings.weight).fillMaxHeight(),
            )
            trailing.forEach { spec ->
                KeyCell(
                    spec, state, modifierLocks, altTextSize, longPressMs, sink, onOpenSettings,
                    modifier = Modifier.weight(spec.weight).fillMaxHeight(),
                )
            }
        }
    }
}

/** 显示的是「点了会去哪」，不是当前模式 */
@Composable
private fun ModeChip(targetLabel: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight()
            .clip(RoundedCornerShape(12.dp))
            .background(UiSurface.copy(alpha = 0.92f))
            .border(1.dp, UiBorder, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = "→", color = UiAccent, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.width(8.dp))
        Text(
            text = targetLabel,
            color = UiText,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}
