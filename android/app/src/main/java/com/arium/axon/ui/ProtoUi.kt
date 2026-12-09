package com.arium.axon.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview

// ============ 原型配色 ============
internal val ProtoBgTop = Color(0xFF0F172A)
internal val ProtoBgBottom = Color(0xFF020617)
internal val ProtoSurface = Color(0xFF111827)
internal val ProtoPlate = Color(0xFF0B1220)
internal val ProtoKeyNormal = Color(0xFF1F2937)
internal val ProtoKeyModifier = Color(0xFF374151)
internal val ProtoKeyAction = Color(0xFF4B5563)
internal val ProtoAccent = Color(0xFF3B82F6)
internal val ProtoAccent2 = Color(0xFF8B5CF6)
internal val ProtoText = Color(0xFFF9FAFB)
internal val ProtoTextDim = Color(0xFF94A3B8)
internal val ProtoBorder = Color(0xFF334155)

/** 三个同级页面，各自独占整屏 */
enum class ProtoMode { Mouse, Keyboard, Settings }

/**
 * CAP 键的两种行为：
 * - Real：发真实的 CapsLock 给电脑，由电脑系统切换
 * - Virtual：前端自己记住大小写状态，直接发大写/小写字母
 */
enum class CapsMode { Real, Virtual }

/** 修饰键（Shift / Ctrl / Alt）按下后是只生效一次，还是锁定到下次再点 */
enum class ModifierMode { OneShot, Lock }

/** 键盘页的修饰键状态，提升到 ProtoRoot，切页回到键盘时不会丢 */
class ProtoKeyboardState {
    var shift by mutableStateOf(false)
    var ctrl by mutableStateOf(false)
    var alt by mutableStateOf(false)
    var win by mutableStateOf(false)
    var caps by mutableStateOf(false)
    /** 鼠标页的拖动锁定：点亮后触摸板滑动 = 按住左键拖 */
    var dragLocked by mutableStateOf(false)
}

@Composable
fun ProtoRoot(
    modifier: Modifier = Modifier,
    initialMode: ProtoMode = ProtoMode.Mouse,
    initialSensitivity: Float = 1.0f,
    initialCapsMode: CapsMode = CapsMode.Real,
    initialTempCaps: Boolean = false,
    initialSuggestionsEnabled: Boolean = false,
) {
    var mode by remember { mutableStateOf(initialMode) }
    var sensitivity by remember { mutableFloatStateOf(initialSensitivity) }
    var capsMode by remember { mutableStateOf(initialCapsMode) }
    var tempCaps by remember { mutableStateOf(initialTempCaps) }
    var modifierMode by remember { mutableStateOf(ModifierMode.OneShot) }
    var altTextSize by remember { mutableFloatStateOf(10f) }
    var longPressMs by remember { mutableFloatStateOf(350f) }
    // 按键补全：按下修饰键时在键盘下方提示常用组合
    var suggestionsEnabled by remember { mutableStateOf(initialSuggestionsEnabled) }
    // 关闭补全时是否保留下方占位，避免按键被拉长
    var keepKeySize by remember { mutableStateOf(true) }
    val kbState = remember { ProtoKeyboardState() }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(ProtoBgTop, ProtoBgBottom))),
    ) {
        // 顶部操作条：两个控制页共用，设置按钮位置一致
        if (mode != ProtoMode.Settings) {
            ProtoTopBar(
                mode = mode,
                leading = if (mode == ProtoMode.Mouse) {
                    // 鼠标页：Alt 紧跟 Shift，中键与拖动移到设置右侧
                    listOf(TopCtrl, TopShift, TopAlt)
                } else {
                    listOf(TopCtrl, TopWin)
                },
                trailing = if (mode == ProtoMode.Mouse) {
                    listOf(TopMid, TopDrag)
                } else {
                    listOf(TopAlt)
                },
                state = kbState,
                modifierMode = modifierMode,
                altTextSize = altTextSize,
                longPressMs = longPressMs,
                onSend = { _ -> /* 阶段 2 接入真实传输 */ },
                onOpenSettings = { mode = ProtoMode.Settings },
                onToggleMode = {
                    mode = if (mode == ProtoMode.Mouse) ProtoMode.Keyboard else ProtoMode.Mouse
                },
            )
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (mode) {
                ProtoMode.Mouse -> ProtoMousePage(
                    sensitivity = sensitivity,
                    dragLocked = kbState.dragLocked,
                    onMove = { _, _ -> /* 阶段 2 接入真实传输 */ },
                    onScroll = { _ -> },
                    onClick = { _ -> },
                    onMouseDown = { _ -> },
                    onMouseUp = { _ -> },
                    onPinch = { _ -> },
                )
                ProtoMode.Keyboard -> ProtoKeyboardPage(
                    state = kbState,
                    modifierMode = modifierMode,
                    altTextSize = altTextSize,
                    longPressMs = longPressMs,
                    suggestionsEnabled = suggestionsEnabled,
                    keepKeySize = keepKeySize,
                    onSend = { _ -> /* 阶段 2 接入真实传输 */ },
                    onOpenSettings = { mode = ProtoMode.Settings },
                )
                ProtoMode.Settings -> ProtoSettingsPage(
                    sensitivity = sensitivity,
                    onSensitivityChange = { sensitivity = it },
                    capsMode = capsMode,
                    onCapsModeChange = { capsMode = it },
                    tempCaps = tempCaps,
                    onTempCapsChange = { tempCaps = it },
                    modifierMode = modifierMode,
                    onModifierModeChange = { modifierMode = it },
                    altTextSize = altTextSize,
                    onAltTextSizeChange = { altTextSize = it },
                    longPressMs = longPressMs,
                    onLongPressMsChange = { longPressMs = it },
                    suggestionsEnabled = suggestionsEnabled,
                    onSuggestionsEnabledChange = { suggestionsEnabled = it },
                    keepKeySize = keepKeySize,
                    onKeepKeySizeChange = { keepKeySize = it },
                    onBack = { mode = ProtoMode.Mouse },
                )
            }
        }
    }
}

// ============ 预览 ============
@Preview(name = "鼠标页 · 横屏", widthDp = 800, heightDp = 360, showBackground = true)
@Composable
private fun PreviewMousePage() {
    ProtoRoot(initialMode = ProtoMode.Mouse)
}

@Preview(name = "键盘页 · 横屏", widthDp = 800, heightDp = 360, showBackground = true)
@Composable
private fun PreviewKeyboardPage() {
    ProtoRoot(initialMode = ProtoMode.Keyboard)
}

@Preview(name = "键盘页 · 补全开启", widthDp = 800, heightDp = 360, showBackground = true)
@Composable
private fun PreviewKeyboardWithSuggestions() {
    ProtoRoot(initialMode = ProtoMode.Keyboard, initialSuggestionsEnabled = true)
}

@Preview(name = "设置页 · 横屏", widthDp = 800, heightDp = 360, showBackground = true)
@Composable
private fun PreviewSettingsPage() {
    ProtoRoot(
        initialMode = ProtoMode.Settings,
        initialCapsMode = CapsMode.Virtual,
        initialTempCaps = true,
    )
}
