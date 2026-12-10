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

/** 长按修饰键时直接改写状态，松手立即复原 */
private fun setModifierActive(state: KeyboardState, spec: KeySpec, value: Boolean) {
    when (spec.label) {
        "Shift" -> state.shift = value
        "Ctrl" -> state.ctrl = value
        "Alt" -> state.alt = value
        "Win" -> state.win = value
    }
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
private fun dispatch(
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
        val next = !isActive(spec, state)
        setModifierActive(state, spec, next)
        sink.key(modName, next)
        return
    }

    // 槽位绑定：可能是组合键（如 Ctrl+C），按序列依次操作
    spec.binding?.let { binding ->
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

/** 释放处于一次性模式的修饰键；锁定模式的不动 */
private fun releaseModifiers(
    state: KeyboardState,
    locks: ModifierLockConfig,
    sink: ControlSink,
) {
    if (state.shift && !locks.shift) { state.shift = false; sink.key("Shift_L", false) }
    if (state.ctrl && !locks.ctrl) { state.ctrl = false; sink.key("Control_L", false) }
    if (state.alt && !locks.alt) { state.alt = false; sink.key("Alt_L", false) }
    if (state.win && !locks.win) { state.win = false; sink.key("Super_L", false) }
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
) {
    val modName = modifierProtocolName(spec.label)
    KeyButton(
        modifier = modifier,
        lShapeBottomRatio = lShapeBottomRatio,
        slotId = slotId,
        editing = editing,
        onSlotClick = onSlotClick,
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
                isModifierKey(spec) -> {
                    setModifierActive(state, spec, true)
                    modName?.let { sink.key(it, true) }
                }
                else -> sink.key(spec.send, true)
            }
        },
        onHoldEnd = {
            when {
                spec.button != null -> sink.button(spec.button, false)
                isModifierKey(spec) -> {
                    setModifierActive(state, spec, false)
                    modName?.let { sink.key(it, false) }
                }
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
