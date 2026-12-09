package com.arium.axon.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper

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

/** 返回键在控制页的处理方式 */
enum class ExitChoice {
    /** 退到后台，连接保持 */
    Background,
    /** 断开连接并退出 */
    Quit,
}

/** 三个同级页面，各自独占整屏 */
enum class ProtoMode { Mouse, Keyboard, Settings }

/** 修饰键（Shift / Ctrl / Alt / Win）按下后是只生效一次，还是锁定到下次再点 */
enum class ModifierMode { OneShot, Lock }

/**
 * 四个修饰键各自的模式。
 * true = 锁定（点一下一直保持）；false = 一次性（点一下只影响下一个键）。
 */
data class ModifierLockConfig(
    val shift: Boolean = false,
    val ctrl: Boolean = false,
    val alt: Boolean = false,
    val win: Boolean = false,
) {
    fun isLock(label: String): Boolean = when (label) {
        "Shift" -> shift
        "Ctrl" -> ctrl
        "Alt" -> alt
        "Win" -> win
        else -> false
    }
}

/** 键盘页的修饰键状态，提升到 ProtoRoot，切页回到键盘时不会丢 */
class ProtoKeyboardState {
    var shift by mutableStateOf(false)
    var ctrl by mutableStateOf(false)
    var alt by mutableStateOf(false)
    var win by mutableStateOf(false)

    /** 鼠标页的拖动锁定：点亮后触摸板滑动 = 按住左键拖 */
    var dragLocked by mutableStateOf(false)
}

@Composable
fun ProtoRoot(
    sink: ProtoSink = NoopSink,
    onDisconnect: (() -> Unit)? = null,
    store: ProtoSettingsStore? = null,
    language: String = "zh",
    onLanguageChange: (String) -> Unit = {},
    modifier: Modifier = Modifier,
    initialMode: ProtoMode = ProtoMode.Mouse,
    initialSensitivity: Float = 1.0f,
    initialSuggestionsEnabled: Boolean = false,
) {
    var mode by remember { mutableStateOf(initialMode) }
    // 进入设置前的页面，退出设置时回到这里
    var lastControlMode by remember { mutableStateOf(ProtoMode.Mouse) }
    // 有 store（真机）就以磁盘为准，没有（预览）才用参数默认值
    var sensitivity by remember { mutableFloatStateOf(store?.sensitivity ?: initialSensitivity) }
    var modifierLocks by remember {
        mutableStateOf(store?.modifierLocks ?: ModifierLockConfig())
    }
    var altTextSize by remember { mutableFloatStateOf(store?.altTextSize ?: 10f) }
    var longPressMs by remember { mutableFloatStateOf(store?.longPressMs ?: 350f) }
    var suggestionsEnabled by remember {
        mutableStateOf(store?.suggestionsEnabled ?: initialSuggestionsEnabled)
    }
    var keepKeySize by remember { mutableStateOf(store?.keepKeySize ?: true) }
    var modifierDrag by remember { mutableStateOf(store?.modifierDrag ?: true) }
    var exitBehavior by remember { mutableStateOf(store?.exitBehavior) }
    var showExitDialog by remember { mutableStateOf(false) }
    var exitRemember by remember { mutableStateOf(false) }
    val kbState = remember { ProtoKeyboardState() }
    val backOwner = LocalOnBackPressedDispatcherOwner.current
    val activity = LocalContext.current.findActivity()

    // 设置页返回上一页；控制页根据设置：直接退后台 / 断开退出 / 弹窗询问
    if (backOwner != null) {
        BackHandler {
            if (mode == ProtoMode.Settings) {
                mode = lastControlMode
            } else {
                when (exitBehavior) {
                    ExitChoice.Background -> activity?.moveTaskToBack(true)
                    ExitChoice.Quit -> {
                        onDisconnect?.invoke()
                        activity?.finish()
                    }
                    null -> showExitDialog = true
                }
            }
        }
    }

    // 任一设置变化就整体落盘（首次重组也会执行一次，无害）
    LaunchedEffect(
        sensitivity, modifierLocks, altTextSize,
        longPressMs, suggestionsEnabled, keepKeySize, modifierDrag, exitBehavior,
    ) {
        store?.save(
            sensitivity = sensitivity,
            modifierLocks = modifierLocks,
            altTextSize = altTextSize,
            longPressMs = longPressMs,
            suggestionsEnabled = suggestionsEnabled,
            keepKeySize = keepKeySize,
            modifierDrag = modifierDrag,
            exitBehavior = exitBehavior,
        )
    }

    // 背景铺满整屏，内容区避开状态栏与导航栏，否则顶部按钮会被状态栏盖住、
    // 边缘控件还会被系统的下拉/返回手势区抢走触摸。
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(ProtoBgTop, ProtoBgBottom))),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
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
                    modifierLocks = modifierLocks,
                    altTextSize = altTextSize,
                    longPressMs = longPressMs,
                    sink = sink,
                    onOpenSettings = { lastControlMode = mode; mode = ProtoMode.Settings },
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
                        // Ctrl / Shift / Alt / Win 任一激活时，按下即按住左键
                        modifierActive = modifierDrag && (kbState.ctrl || kbState.shift ||
                            kbState.alt || kbState.win),
                        onMove = { dx, dy -> sink.move(dx, dy) },
                        onScroll = { sink.scroll(it) },
                        onClick = { name ->
                            sink.button(name, true)
                            sink.button(name, false)
                        },
                        onButton = { name, down -> sink.button(name, down) },
                        onPinch = { zoomIn ->
                            // Ctrl + +/-，逐事件发送，由服务端拼合
                            val symbol = if (zoomIn) "=" else "-"
                            sink.key("Control_L", true)
                            sink.key(symbol, true)
                            sink.key(symbol, false)
                            sink.key("Control_L", false)
                        },
                    )
                    ProtoMode.Keyboard -> ProtoKeyboardPage(
                        state = kbState,
                        modifierLocks = modifierLocks,
                        altTextSize = altTextSize,
                        longPressMs = longPressMs,
                        suggestionsEnabled = suggestionsEnabled,
                        keepKeySize = keepKeySize,
                        sink = sink,
                        onOpenSettings = { lastControlMode = mode; mode = ProtoMode.Settings },
                    )
                    ProtoMode.Settings -> ProtoSettingsPage(
                        sensitivity = sensitivity,
                        onSensitivityChange = { sensitivity = it },
                        modifierLocks = modifierLocks,
                        onModifierLocksChange = { modifierLocks = it },
                        altTextSize = altTextSize,
                        onAltTextSizeChange = { altTextSize = it },
                        longPressMs = longPressMs,
                        onLongPressMsChange = { longPressMs = it },
                        suggestionsEnabled = suggestionsEnabled,
                        onSuggestionsEnabledChange = { suggestionsEnabled = it },
                        keepKeySize = keepKeySize,
                        onKeepKeySizeChange = { keepKeySize = it },
                        modifierDrag = modifierDrag,
                        onModifierDragChange = { modifierDrag = it },
                        exitBehavior = exitBehavior,
                        onExitBehaviorChange = { exitBehavior = it },
                        language = language,
                        onLanguageChange = onLanguageChange,
                        onDisconnect = onDisconnect,
                        onBack = { mode = lastControlMode },
                    )
                }
            }
        }

        // 退出确认（仅在「每次询问」模式下出现）
        if (showExitDialog) {
            ProtoExitDialog(
                rememberChecked = exitRemember,
                onRememberChange = { exitRemember = it },
                onBackground = {
                    showExitDialog = false
                    if (exitRemember) exitBehavior = ExitChoice.Background
                    activity?.moveTaskToBack(true)
                },
                onQuit = {
                    showExitDialog = false
                    if (exitRemember) exitBehavior = ExitChoice.Quit
                    onDisconnect?.invoke()
                    activity?.finish()
                },
                onCancel = { showExitDialog = false },
            )
        }
    }
}

/** 从任意 Context 向上找 Activity（调 moveTaskToBack / finish） */
internal fun Context.findActivity(): Activity? {
    var ctx: Context = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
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
    ProtoRoot(initialMode = ProtoMode.Settings)
}
