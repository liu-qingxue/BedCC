package com.liuqingxue.bedcc.ui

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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.ui.tooling.preview.Preview
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper

// ============ 原型配色 ============
internal val UiBgTop = Color(0xFF0F172A)
internal val UiBgBottom = Color(0xFF020617)
internal val UiSurface = Color(0xFF111827)
internal val UiPlate = Color(0xFF0B1220)
internal val UiKeyNormal = Color(0xFF1F2937)
internal val UiKeyModifier = Color(0xFF374151)
internal val UiKeyAction = Color(0xFF4B5563)
internal val UiAccent = Color(0xFF3B82F6)
internal val UiAccent2 = Color(0xFF8B5CF6)
internal val UiText = Color(0xFFF9FAFB)
internal val UiTextDim = Color(0xFF94A3B8)
internal val UiBorder = Color(0xFF334155)

/** 返回键在控制页的处理方式 */
enum class ExitChoice {
    /** 退到后台，连接保持 */
    Background,
    /** 断开连接并退出 */
    Quit,
}

/** 三个同级页面，各自独占整屏 */
enum class ControlMode { Mouse, Keyboard }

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

/** 键盘页的修饰键状态，提升到 ControlRoot，切页回到键盘时不会丢 */
class KeyboardState {
    var shift by mutableStateOf(false)
    var ctrl by mutableStateOf(false)
    var alt by mutableStateOf(false)
    var win by mutableStateOf(false)

    /** 鼠标页的拖动锁定：点亮后触摸板滑动 = 按住左键拖 */
    var dragLocked by mutableStateOf(false)
}

@Composable
fun ControlRoot(
    sink: ControlSink = NoopSink,
    onDisconnect: (() -> Unit)? = null,
    store: SettingsStore? = null,
    language: String = "zh",
    onLanguageChange: (String) -> Unit = {},
    onOpenSettings: () -> Unit = {},
    /** 点空槽位：跳到编辑页并直接打开该槽位 */
    onEditSlot: (String) -> Unit = {},
    /** 滑到空方向：跳到编辑页并直接打开那个方向的编辑器 */
    onEditDirection: (String, SwipeDir) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
    mode: ControlMode = ControlMode.Mouse,
    onModeChange: (ControlMode) -> Unit = {},
    initialSensitivity: Float = 1.0f,
    initialSuggestionsEnabled: Boolean = false,
) {
    // 设置全是全局的，不属于控制页：每次进入时从磁盘读最新值。
    // 从设置页返回会重建本页，因此改完立即生效。
    val sensitivity = store?.sensitivity ?: initialSensitivity
    val modifierLocks = store?.modifierLocks ?: ModifierLockConfig()
    val altTextSize = store?.altTextSize ?: 10f
    val longPressMs = store?.longPressMs ?: 350f
    val suggestionsEnabled = store?.suggestionsEnabled ?: initialSuggestionsEnabled
    val keepKeySize = store?.keepKeySize ?: true
    val exitBehavior = store?.exitBehavior
    // 布局由槽位配置生成。空槽位也会占位，几何形状不随内容变化。
    val slots = store?.slotConfig ?: DefaultSlots
    val keyboardLayout = remember(slots) { buildKeyboard(slots) }
    val colorRules = store?.colorRules ?: ColorRuleSet()
    val hapticsEnabled = store?.hapticsEnabled ?: true
    // 自检：不自洽就直接失败，而不是画出错位的键盘
    remember(keyboardLayout) { keyboardLayout.validateInDebug() }
    var showExitDialog by remember { mutableStateOf(false) }
    var exitRemember by remember { mutableStateOf(false) }
    val kbState = remember { KeyboardState() }
    // 离开控制页时把本地修饰键状态清零。通道断开时后端状态已经归零，
    // 本地若还留着「Ctrl 按着」，下次进来第一次按键就会带上不该有的修饰。
    DisposableEffect(Unit) {
        onDispose { resetModifiersLocal(kbState) }
    }
    val backOwner = LocalOnBackPressedDispatcherOwner.current
    val activity = LocalContext.current.findActivity()
    val view = LocalView.current
    // 下拉唤出状态栏后，点一下页面就收回去。只在 Press 时调用：
    // 每次 pointer 事件都 hide 会让 insets 反复变化、无限重组，直接把页面卡死。
    val insetsController = remember(view) {
        activity?.window?.let { WindowInsetsControllerCompat(it, view) }
    }

    // 控制页的返回键：直接退后台 / 断开退出 / 弹窗询问
    if (backOwner != null) {
        BackHandler {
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

    // 背景铺满整屏，内容区避开状态栏与导航栏，否则顶部按钮会被状态栏盖住、
    // 边缘控件还会被系统的下拉/返回手势区抢走触摸。
    CompositionLocalProvider(
        LocalColorRules provides colorRules,
        LocalHaptics provides hapticsEnabled,
    ) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(UiBgTop, UiBgBottom))),
    ) {
        // 控制页状态栏是隐藏的，这里不能按 insets 留白：
        // 用户下拉唤出状态栏时 insets 变大，整块 UI 会被瞬间压下去。
        Column(
            modifier = Modifier
                .fillMaxSize()
                .navigationBarsPadding()
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val e = awaitPointerEvent(PointerEventPass.Initial)
                            if (e.type == PointerEventType.Press) {
                                insetsController?.hide(WindowInsetsCompat.Type.statusBars())
                            }
                        }
                    }
                },
        ) {
            // 顶部按钮条放到底部：拇指持机时下沿好够，而且顶部让给补全区，
            // 误触到系统状态栏的风险也小。
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when (mode) {
                    ControlMode.Mouse -> MousePage(
                        sensitivity = sensitivity,
                        dragLocked = kbState.dragLocked,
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
                    ControlMode.Keyboard -> KeyboardPage(
                        state = kbState,
                        modifierLocks = modifierLocks,
                        altTextSize = altTextSize,
                        longPressMs = longPressMs,
                        suggestionsEnabled = suggestionsEnabled,
                        keepKeySize = keepKeySize,
                        sink = sink,
                        onOpenSettings = onOpenSettings,
                        layout = keyboardLayout,
                        slots = slots,
                        onEditSlot = onEditSlot,
                        // 可编辑性已在 KeyCell 里判过，这里直接转
                        onEmptyDirection = onEditDirection,
                    )
                }
            }

            // 键面颜色规则往下传：槽位带哪些修饰键靠颜色表达
            // 底部操作条：两个控制页共用，设置按钮位置一致
            ControlTopBar(
                    mode = mode,
                    leading = if (mode == ControlMode.Mouse) {
                        // 鼠标页：Alt 紧跟 Shift，中键与拖动移到设置右侧
                        listOf(TopCtrl, TopShift, TopAlt)
                    } else {
                        listOf(TopCtrl, TopWin)
                    },
                    trailing = if (mode == ControlMode.Mouse) {
                        listOf(TopMid, TopDrag)
                    } else {
                        listOf(TopAlt)
                    },
                    state = kbState,
                    modifierLocks = modifierLocks,
                    altTextSize = altTextSize,
                    longPressMs = longPressMs,
                    sink = sink,
                    onOpenSettings = onOpenSettings,
                    onToggleMode = {
                        onModeChange(
                            if (mode == ControlMode.Mouse) ControlMode.Keyboard else ControlMode.Mouse
                        )
                    },
                )
        }

        // 退出确认（仅在「每次询问」模式下出现）
        if (showExitDialog) {
            ExitDialog(
                rememberChecked = exitRemember,
                onRememberChange = { exitRemember = it },
                onBackground = {
                    showExitDialog = false
                    if (exitRemember) store?.saveExitBehavior(ExitChoice.Background)
                    activity?.moveTaskToBack(true)
                },
                onQuit = {
                    showExitDialog = false
                    if (exitRemember) store?.saveExitBehavior(ExitChoice.Quit)
                    onDisconnect?.invoke()
                    activity?.finish()
                },
                onCancel = { showExitDialog = false },
            )
        }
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
    ControlRoot(mode = ControlMode.Mouse)
}

@Preview(name = "键盘页 · 横屏", widthDp = 800, heightDp = 360, showBackground = true)
@Composable
private fun PreviewKeyboardPage() {
    ControlRoot(mode = ControlMode.Keyboard)
}

@Preview(name = "键盘页 · 补全开启", widthDp = 800, heightDp = 360, showBackground = true)
@Composable
private fun PreviewKeyboardWithSuggestions() {
    ControlRoot(mode = ControlMode.Keyboard, initialSuggestionsEnabled = true)
}

@Preview(name = "设置页 · 横屏", widthDp = 800, heightDp = 360, showBackground = true)
@Composable
private fun PreviewSettingsPage() {
    Box(modifier = Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(UiBgTop, UiBgBottom)))) {
        SettingsScreen(language = "zh", onLanguageChange = {}, onBack = {})
    }
}
