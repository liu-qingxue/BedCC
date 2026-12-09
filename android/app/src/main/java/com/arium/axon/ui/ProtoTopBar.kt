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
import androidx.compose.ui.unit.sp

private fun isActive(spec: KeySpec, state: ProtoKeyboardState): Boolean = when (spec.label) {
    "Shift" -> state.shift
    "Ctrl" -> state.ctrl
    "Alt" -> state.alt
    "Win" -> state.win
    "CAP" -> state.caps
    "拖动" -> state.dragLocked
    else -> false
}

/** 长按修饰键时直接改写状态，松手立即复原 */
private fun setModifierActive(state: ProtoKeyboardState, spec: KeySpec, value: Boolean) {
    when (spec.label) {
        "Shift" -> state.shift = value
        "Ctrl" -> state.ctrl = value
        "Alt" -> state.alt = value
        "Win" -> state.win = value
        "CAP" -> state.caps = value
    }
}

/**
 * 一次按键的语义分发。
 * 只计算「要发什么」并回调 onSend，不关心背后是 WS / BT / UDP。
 */
private fun dispatch(
    spec: KeySpec,
    swipedUp: Boolean,
    state: ProtoKeyboardState,
    modifierMode: ModifierMode,
    onSend: (String) -> Unit,
    onOpenSettings: () -> Unit,
) {
    // 设置键：只开设置页，不发送任何内容
    if (spec.label == "⚙") {
        onOpenSettings()
        return
    }

    // 拖动锁定：纯前端开关，不发送任何内容
    if (spec.label == "拖动") {
        state.dragLocked = !state.dragLocked
        return
    }

    // 1. 修饰键短按：只翻转自身状态，不发送
    when (spec.label) {
        "Shift" -> { state.shift = !state.shift; return }
        "Ctrl" -> { state.ctrl = !state.ctrl; return }
        "Alt" -> { state.alt = !state.alt; return }
        "Win" -> { state.win = !state.win; return }
        "CAP" -> { state.caps = !state.caps; return }
    }

    // 2. 计算主键内容
    val base: String = when {
        // 上滑：直接用副字符，不受 Shift 状态影响
        swipedUp && spec.alt != null -> spec.alt!!
        // 功能键（Esc / F1 / Tab / ⌫ / Enter …）原样发送
        spec.kind == KeyKind.Action || spec.kind == KeyKind.Accent -> spec.label
        // 普通可打印字符：虚拟 CAP 与 Shift 共同决定大小写
        else -> if (state.caps != state.shift) spec.label.uppercase() else spec.label
    }

    val prefix = buildString {
        if (state.ctrl) append("ctrl+")
        if (state.alt) append("alt+")
        if (state.win) append("win+")
        if (state.shift && spec.alt == null) append("shift+")
    }
    onSend(prefix + base)

    // 3. 一次性修饰键：发完立刻复位（锁定模式保持）
    if (modifierMode == ModifierMode.OneShot) {
        state.shift = false
        state.ctrl = false
        state.alt = false
        state.win = false
    }
}

/** 把状态判定与回调接好，交给 ProtoKey 只管画和收手势 */
@Composable
internal fun RowScope.KeyCell(
    spec: KeySpec,
    state: ProtoKeyboardState,
    modifierMode: ModifierMode,
    altTextSize: Float,
    longPressMs: Float,
    onSend: (String) -> Unit,
    onOpenSettings: () -> Unit,
) {
    ProtoKey(
        spec = spec,
        active = isActive(spec, state),
        altTextSize = altTextSize,
        longPressMs = longPressMs,
        onGesture = { swipedUp ->
            dispatch(spec, swipedUp, state, modifierMode, onSend, onOpenSettings)
        },
        onHoldStart = { setModifierActive(state, spec, true) },
        onHoldEnd = { setModifierActive(state, spec, false) },
    )
}

/**
 * 顶部操作条：鼠标页与键盘页共用，保证设置按钮位置一致。
 *
 *   <leading...> | ⇄ 目标模式（占满剩余） | ⚙ | <trailing...>
 *
 * 鼠标页 leading=[Ctrl,Shift] trailing=[Alt,Mid,Drag]
 * 键盘页 leading=[Ctrl,Win]   trailing=[Alt]
 */
@Composable
internal fun ProtoTopBar(
    mode: ProtoMode,
    leading: List<KeySpec>,
    trailing: List<KeySpec>,
    state: ProtoKeyboardState,
    modifierMode: ModifierMode,
    altTextSize: Float,
    longPressMs: Float,
    onSend: (String) -> Unit,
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
            leading.forEach {
                KeyCell(it, state, modifierMode, altTextSize, longPressMs, onSend, onOpenSettings)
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
                targetLabel = if (mode == ProtoMode.Mouse) "键盘" else "鼠标",
                onClick = onToggleMode,
            )
        }

        // 右半区：设置固定紧跟切换按钮
        Row(modifier = Modifier.weight(1f).fillMaxHeight()) {
            KeyCell(TopSettings, state, modifierMode, altTextSize, longPressMs, onSend, onOpenSettings)
            trailing.forEach {
                KeyCell(it, state, modifierMode, altTextSize, longPressMs, onSend, onOpenSettings)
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
            .background(ProtoSurface.copy(alpha = 0.92f))
            .border(1.dp, ProtoBorder, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = "⇄", color = ProtoAccent, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.width(8.dp))
        Text(
            text = targetLabel,
            color = ProtoText,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}
