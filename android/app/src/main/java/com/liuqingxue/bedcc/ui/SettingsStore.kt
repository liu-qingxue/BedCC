package com.liuqingxue.bedcc.ui

import android.content.Context

/**
 * 设置持久化。用独立的 SharedPreferences 文件，不和语言偏好混在一起。
 *
 * 写入策略：ControlRoot 里用 LaunchedEffect 监听全部字段，任一变化就整体存一次。
 * 设置项不多，整体覆盖比逐字段判断简单且不易漏。
 */
class SettingsStore(context: Context) {
    private val prefs =
        context.getSharedPreferences("axon_proto_settings", Context.MODE_PRIVATE)

    val sensitivity: Float get() = prefs.getFloat(K_SENSITIVITY, 1.0f)

    /** 键盘槽位配置。改动由编辑页写入，这里只负责读写 */
    val slotConfig: SlotConfig
        get() = SlotCodec.decode(prefs.getString(K_SLOT_CONFIG, null))

    /** 修饰键颜色规则；空列表表示不上色 */
    val colorRules: ColorRuleSet
        get() = ColorRuleCodec.decode(prefs.getString(K_COLOR_RULES, null))

    /** 按键震动反馈 */
    val hapticsEnabled: Boolean get() = prefs.getBoolean(K_HAPTICS, true)

    val modifierLocks: ModifierLockConfig
        get() = ModifierLockConfig(
            shift = prefs.getBoolean(K_LOCK_SHIFT, false),
            ctrl = prefs.getBoolean(K_LOCK_CTRL, false),
            alt = prefs.getBoolean(K_LOCK_ALT, false),
            win = prefs.getBoolean(K_LOCK_WIN, false),
        )

    val altTextSize: Float get() = prefs.getFloat(K_ALT_TEXT_SIZE, 10f)

    val longPressMs: Float get() = prefs.getFloat(K_LONG_PRESS_MS, 350f)

    val suggestionsEnabled: Boolean get() = prefs.getBoolean(K_SUGGESTIONS, false)

    val keepKeySize: Boolean get() = prefs.getBoolean(K_KEEP_KEY_SIZE, true)

    /** 修饰键激活时，触摸板滑动是否自动按住左键拖动 */

    /** 启动时是否自动尝试连接已配对的电脑 */
    val autoConnect: Boolean get() = prefs.getBoolean(K_AUTO_CONNECT, true)

    /** 启动时是否检查 GitHub 上是否有新版本 */
    val checkUpdates: Boolean get() = prefs.getBoolean(K_CHECK_UPDATES, true)

    /**
     * 服务端端口。TCP 与 UDP 共用同一个号，Wi-Fi 与 USB 也共用 ——
     * 它是服务端的属性，不是某条链路的属性。
     */
    val serverPort: Int get() = prefs.getInt(K_SERVER_PORT, 6969)

    /** 返回键在控制页的行为；null = 每次询问 */
    val exitBehavior: ExitChoice?
        get() = when (prefs.getInt(K_EXIT_BEHAVIOR, 0)) {
            1 -> ExitChoice.Background
            2 -> ExitChoice.Quit
            else -> null
        }

    fun saveHaptics(enabled: Boolean) {
        prefs.edit().putBoolean(K_HAPTICS, enabled).apply()
    }

    fun saveColorRules(rules: ColorRuleSet) {
        prefs.edit().putString(K_COLOR_RULES, ColorRuleCodec.encode(rules)).apply()
    }

    /** 只写槽位配置，不触碰其它设置 */
    fun saveSlotConfig(config: SlotConfig) {
        prefs.edit().putString(K_SLOT_CONFIG, SlotCodec.encode(config)).apply()
    }

    fun save(
        sensitivity: Float,
        modifierLocks: ModifierLockConfig,
        altTextSize: Float,
        longPressMs: Float,
        suggestionsEnabled: Boolean,
        keepKeySize: Boolean,
        exitBehavior: ExitChoice?,
        serverPort: Int,
        autoConnect: Boolean,
        checkUpdates: Boolean,
    ) {
        prefs.edit()
            .putFloat(K_SENSITIVITY, sensitivity)
            .putBoolean(K_LOCK_SHIFT, modifierLocks.shift)
            .putBoolean(K_LOCK_CTRL, modifierLocks.ctrl)
            .putBoolean(K_LOCK_ALT, modifierLocks.alt)
            .putBoolean(K_LOCK_WIN, modifierLocks.win)
            .putFloat(K_ALT_TEXT_SIZE, altTextSize)
            .putFloat(K_LONG_PRESS_MS, longPressMs)
            .putBoolean(K_SUGGESTIONS, suggestionsEnabled)
            .putBoolean(K_KEEP_KEY_SIZE, keepKeySize)
            .putInt(K_SERVER_PORT, serverPort)
            .putBoolean(K_AUTO_CONNECT, autoConnect)
            .putBoolean(K_CHECK_UPDATES, checkUpdates)
            .putInt(
                K_EXIT_BEHAVIOR,
                when (exitBehavior) {
                    ExitChoice.Background -> 1
                    ExitChoice.Quit -> 2
                    null -> 0
                },
            )
            .apply()
    }

    /** 单独写入退出行为：控制页在退出弹窗里「记住选择」时用，
     *  不必为了一个字段而重写其他设置 */
    fun saveExitBehavior(choice: ExitChoice?) {
        prefs.edit().putInt(
            K_EXIT_BEHAVIOR,
            when (choice) {
                ExitChoice.Background -> 1
                ExitChoice.Quit -> 2
                null -> 0
            },
        ).apply()
    }

    private companion object {
        const val K_SENSITIVITY = "sensitivity"
        const val K_LOCK_SHIFT = "lock_shift"
        const val K_LOCK_CTRL = "lock_ctrl"
        const val K_LOCK_ALT = "lock_alt"
        const val K_LOCK_WIN = "lock_win"
        const val K_ALT_TEXT_SIZE = "alt_text_size"
        const val K_LONG_PRESS_MS = "long_press_ms"
        const val K_SUGGESTIONS = "suggestions_enabled"
        const val K_KEEP_KEY_SIZE = "keep_key_size"
        const val K_SLOT_CONFIG = "slot_config"
        const val K_COLOR_RULES = "color_rules"
        const val K_HAPTICS = "haptics_enabled"
        const val K_EXIT_BEHAVIOR = "exit_behavior"
        const val K_SERVER_PORT = "server_port"
        const val K_AUTO_CONNECT = "auto_connect"
        const val K_CHECK_UPDATES = "check_updates"
    }
}
