package com.liuqingxue.bedcc
import android.content.Context
import android.content.pm.ActivityInfo
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import android.content.res.Configuration
import java.util.Locale
import com.liuqingxue.bedcc.network.AppUpdater
import com.liuqingxue.bedcc.network.AuthKeys
import com.liuqingxue.bedcc.network.AuthStore
import com.liuqingxue.bedcc.network.BluetoothClient
import com.liuqingxue.bedcc.network.InputClient
import com.liuqingxue.bedcc.network.WebSocketClient
import com.liuqingxue.bedcc.theme.AxonTheme
import com.liuqingxue.bedcc.ui.ConnectScreen
import com.liuqingxue.bedcc.ui.ConnectingScreen
import com.liuqingxue.bedcc.ui.ControlMode
import com.liuqingxue.bedcc.ui.KeyEditorScreen
import com.liuqingxue.bedcc.ui.SettingsStore
import com.liuqingxue.bedcc.ui.Slots
import com.liuqingxue.bedcc.ui.ControlScreen
import com.liuqingxue.bedcc.ui.QrScannerScreen
import com.liuqingxue.bedcc.ui.SettingsScreen
import com.liuqingxue.bedcc.ui.StartScreen
import com.liuqingxue.bedcc.ui.UiBgBottom
import com.liuqingxue.bedcc.ui.UiBgTop
/** USB 自动扫描的端口范围 */
private const val USB_FIRST = 6969
private const val USB_LAST = 6978

/** 自动连接的阶段 */
private enum class AutoStage { None, Usb, Wifi }

enum class AppScreen {
    /** 启动时自动连接中的过渡页，避免先闪一下欢迎页 */
    Connecting,
    Start,
    Connect,
    Scan,
    Control,
    Settings,
    /** 键盘槽位编辑页：只显示键盘，点任意槽位即可改绑 */
    KeyEditor
}

/** Normalises a stored / system language tag to "es", "en" or "zh". */
private fun normalizeLanguageCode(raw: String?): String {
    val tag = (raw ?: "").trim().lowercase()
    return when {
        tag.startsWith("zh") -> "zh"
        tag.startsWith("en") -> "en"
        tag.startsWith("es") -> "es"
        else -> "es"
    }
}

/**
 * Locale for a language code. Chinese must be Locale.SIMPLIFIED_CHINESE
 * (zh-Hans-CN), not a bare Locale("zh"): a bare "zh" locale did not match
 * the values-zh resources reliably, and the old ES<->EN-only toggle could
 * never return to Chinese at all (issue #11).
 */
private fun localeForLanguage(code: String): Locale = when (normalizeLanguageCode(code)) {
    "zh" -> Locale.SIMPLIFIED_CHINESE
    "en" -> Locale.ENGLISH
    else -> Locale("es")
}

class MainActivity : ComponentActivity(), WebSocketClient.WebSocketConnectionListener, BluetoothClient.ConnectionListener {
    private lateinit var authKeys: AuthKeys
    private lateinit var authStore: AuthStore
    private var webSocketClient: WebSocketClient? = null
    private var bluetoothClient: BluetoothClient? = null
    private var activeClient: InputClient? = null
    private var currentScreen by mutableStateOf(AppScreen.Start)
    private var connectionError by mutableStateOf("")
    /// 服务端端口：Wi-Fi 与 USB 共用，来源是设置
    private var serverPort by mutableStateOf(6969)
    /// 设置页从控制页进入（横屏）还是从首页进入（竖屏）
    private var settingsFromControl by mutableStateOf(false)
    // 控制页停在鼠标页还是键盘页。必须放在 Activity 上：
    // 从设置页返回时整棵 ControlScreen 会重建，放在里面的 remember 会丢。
    private var controlMode by mutableStateOf(ControlMode.Mouse)
    // 从控制页点空槽位进编辑页时，记下要直接打开哪个槽位
    private var pendingSlot by mutableStateOf<String?>(null)
    /// USB 端口自动扫描队列；非空且正在扫描时，连接失败会继续试下一个
    private var usbPortQueue = mutableListOf<Int>()
    private var usbScanning = false
    /// 本次连接是不是 USB 发起的：失败时要给可操作的指引，而不是 OkHttp 原文
    private var usbAttempt = false
    /// 自动连接走到哪一步。None = 非自动流程，失败就停在连接页
    private var autoStage = AutoStage.None
    override fun attachBaseContext(newBase: Context) {
        val prefs = newBase.getSharedPreferences("axon_prefs", MODE_PRIVATE)
        val stored = prefs.getString("language", null)
        val lang = normalizeLanguageCode(stored ?: Locale.getDefault().toLanguageTag())
        val locale = localeForLanguage(lang)
        Locale.setDefault(locale)
        val config = Configuration(newBase.resources.configuration)
        config.setLocale(locale)
        val context = newBase.createConfigurationContext(config)
        super.attachBaseContext(context)
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 首帧之前就定好方向。否则系统会沿用上次的方向（比如上次在控制页是横屏）
        // 先画一帧，再由 LaunchedEffect 翻转 —— 那一下就是用户看到的横屏黑屏。
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        authKeys = AuthKeys(this)
        authStore = AuthStore(this)
        val initialSettings = com.liuqingxue.bedcc.ui.SettingsStore(this)
        serverPort = initialSettings.serverPort
        // 开自动连接时先进「连接中」，避免先渲染欢迎页再跳走
        currentScreen = if (initialSettings.autoConnect) AppScreen.Connecting else AppScreen.Start
        webSocketClient = WebSocketClient(this, authKeys, authStore)
        bluetoothClient = BluetoothClient(this)
        enableEdgeToEdge()
        setContent {
            // 方向既看页面，也看来源：设置页从控制页进来时跟着横屏，
            // 从首页进来时保持竖屏 —— 同一个页面不应写死一个方向
            LaunchedEffect(currentScreen, settingsFromControl) {
                requestedOrientation = when (currentScreen) {
                    AppScreen.Control -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    AppScreen.Settings -> if (settingsFromControl) {
                        ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    } else {
                        ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                    }
                    AppScreen.KeyEditor -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    else -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                }
            }
            // 控制页进入沉浸式：隐藏状态栏，把那条高度让给按键区。
            // 首页/设置页保持原样，不然用户找不到系统时间的参照。
            DisposableEffect(currentScreen) {
                val controller = WindowInsetsControllerCompat(window, window.decorView)
                if (currentScreen == AppScreen.Control) {
                    controller.hide(WindowInsetsCompat.Type.statusBars())
                    // 从顶边下拉仍能临时唤出，不把用户困死
                    controller.systemBarsBehavior =
                        WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                } else {
                    controller.show(WindowInsetsCompat.Type.statusBars())
                }
                onDispose { controller.show(WindowInsetsCompat.Type.statusBars()) }
            }
            val prefs = remember { getSharedPreferences("axon_prefs", MODE_PRIVATE) }
            // 启动即尝试自动连接：开关在设置里，默认开。
            // 放在 setContent 内，保证 UI 已就位再切页。
            LaunchedEffect(Unit) {
                if (currentScreen == AppScreen.Connecting) {
                    startAutoConnect()
                }
            }
            // One updater for the whole launch: its cached check result is
            // what keeps the automatic check to once per launch even if the
            // user leaves the Start screen and comes back.
            val appUpdater = remember { AppUpdater(applicationContext) }
            var currentLanguage by remember {
                mutableStateOf(normalizeLanguageCode(prefs.getString("language", null)))
            }
            AxonTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    // 过渡期间两页都是半透明，父容器颜色会透出来；
                    // 用主题浅色就会闪一下白，因此直接用暗底
                    color = UiBgBottom
                ) {
                    Crossfade(targetState = currentScreen, label = "screenTransition") { screen ->
                        when (screen) {
                            AppScreen.Connecting -> {
                                ConnectingScreen()
                            }
                            AppScreen.Start -> {
                                StartScreen(
                                    onStart = {
                                        currentScreen = AppScreen.Connect
                                    },
                                    currentLanguage = currentLanguage,
                                    onSelectLanguage = { selected ->
                                        // Any of ES / EN / ZH can be selected
                                        // directly, so Chinese can always be
                                        // reached again (#11).
                                        val newLang = normalizeLanguageCode(selected)
                                        currentLanguage = newLang
                                        prefs.edit().putString("language", newLang).apply()
                                        recreate()
                                    },
                                    onOpenSettings = {
                                        settingsFromControl = false
                                        currentScreen = AppScreen.Settings
                                    },
                                    updater = appUpdater
                                )
                            }
                            AppScreen.Connect -> {
                                ConnectScreen(
                                    onConnect = { url, pairCode ->
                                        connectionError = ""
                                        usbAttempt = false
                                        activeClient = webSocketClient
                                        webSocketClient?.connect(url, pairCode)
                                    },
                                    onConnectUsb = { port -> connectUsb(port) },
                                    authStore = authStore,
                                    serverPort = serverPort,
                                    onServerPortChange = { serverPort = it },
                                    onConnectBluetooth = { mac ->
                                        connectionError = ""
                                        activeClient = bluetoothClient
                                        bluetoothClient?.connect(mac)
                                    },
                                    onScanQr = {
                                        currentScreen = AppScreen.Scan
                                    },
                                    onBack = {
                                        currentScreen = AppScreen.Start
                                    },
                                    errorMessage = connectionError
                                )
                            }
                            AppScreen.Scan -> {
                                QrScannerScreen(
                                    onQrDetected = { url ->
                                        currentScreen = AppScreen.Connect
                                        connectionError = ""
                                        usbAttempt = false
                                        activeClient = webSocketClient
                                        connectFromQr(url)
                                    },
                                    onBack = {
                                        currentScreen = AppScreen.Connect
                                    }
                                )
                            }
                            AppScreen.Control -> {
                                activeClient?.let { client ->
                                    ControlScreen(
                                        client = client,
                                        onDisconnect = {
                                            client.disconnect()
                                            currentScreen = AppScreen.Start
                                        },
                                        onOpenSettings = {
                                            settingsFromControl = true
                                            currentScreen = AppScreen.Settings
                                        },
                                        mode = controlMode,
                                        onModeChange = { controlMode = it },
                                        onEditSlot = { slot ->
                                            pendingSlot = slot
                                            currentScreen = AppScreen.KeyEditor
                                        },
                                        onEditDirection = { keyLabel, dir ->
                                            pendingSlot = Slots.direction(keyLabel, dir)
                                            currentScreen = AppScreen.KeyEditor
                                        },
                                    )
                                }
                            }
                            AppScreen.KeyEditor -> {
                                KeyEditorScreen(
                                    store = remember { SettingsStore(applicationContext) },
                                    onBack = {
                                        pendingSlot = null
                                        currentScreen = AppScreen.Settings
                                    },
                                    onBackToControl = {
                                        pendingSlot = null
                                        currentScreen = AppScreen.Control
                                    },
                                    initialSlot = pendingSlot,
                                )
                            }
                            AppScreen.Settings -> {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(
                                            androidx.compose.ui.graphics.Brush.verticalGradient(
                                                listOf(UiBgTop, UiBgBottom)
                                            )
                                        )
                                ) {
                                    SettingsScreen(
                                        language = currentLanguage,
                                        onLanguageChange = { selected ->
                                            val newLang = normalizeLanguageCode(selected)
                                            currentLanguage = newLang
                                            prefs.edit().putString("language", newLang).apply()
                                            recreate()
                                        },
                                        onBack = {
                                            // 回到进入设置前那个页面。不能用 activeClient 判断：
                                            // 从首页进设置时后台可能还有连接，那会错跳回控制页。
                                            currentScreen = if (settingsFromControl) {
                                                AppScreen.Control
                                            } else {
                                                AppScreen.Start
                                            }
                                        },
                                        onOpenKeyEditor = {
                                            currentScreen = AppScreen.KeyEditor
                                        },
                                        onDisconnect = activeClient?.let { client ->
                                            {
                                                client.disconnect()
                                                activeClient = null
                                                currentScreen = AppScreen.Start
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    /**
     * USB 连接。
     *
     * USB 走 adb reverse 转发，手机连回环地址，没有 IP 可填，
     * 但端口必须与服务端一致。手动指定则直接用；
     * 未指定时从记住的端口开始逐个试 —— 回环被拒是即时的，试满也很快。
     */
    private fun connectUsb(port: Int?) {
        connectionError = ""
        activeClient = webSocketClient
        usbAttempt = true

        if (port != null) {
            usbScanning = false
            usbPortQueue.clear()
            webSocketClient?.connect("ws://127.0.0.1:$port/ws", null)
            return
        }

        // 优先试设置里的端口，再按顺序扫一段
        usbPortQueue = buildList {
            add(serverPort)
            for (p in USB_FIRST..USB_LAST) if (p != serverPort) add(p)
        }.toMutableList()
        usbScanning = true
        tryNextUsbPort()
    }

    private fun tryNextUsbPort() {
        val port = usbPortQueue.removeFirstOrNull()
        if (port == null) {
            usbScanning = false
            if (autoStage == AutoStage.Usb) {
                // 自动连接：USB 全线失败，交给下一步决定
                nextAutoStage()
            } else {
                currentScreen = AppScreen.Connect
                connectionError = getString(R.string.usb_connect_failed)
            }
            return
        }
        activeClient = webSocketClient
        webSocketClient?.connect("ws://127.0.0.1:$port/ws", null)
    }

    /**
     * 启动时的自动连接。
     *
     * USB 不需要配对（能插上线就已经是物理授权），所以先试它；
     * Wi-Fi 则必须有配对过才能试 —— 服务端会要求密钥签名。
     * 两者都失败就安静地回到首页，不弹错误。
     */
    private fun startAutoConnect() {
        autoStage = AutoStage.Usb
        connectUsb(serverPort)
    }

    /** USB 失败后：能试 Wi-Fi 就试，否则回首页 */
    private fun nextAutoStage() {
        val target = authStore.lastAddress
        if (authStore.paired && target.isNotEmpty()) {
            autoStage = AutoStage.Wifi
            activeClient = webSocketClient
            webSocketClient?.connect("ws://$target:$serverPort/ws", null)
        } else {
            autoStage = AutoStage.None
            currentScreen = AppScreen.Start
        }
    }

    /**
     * 解析二维码内容并直接发起连接。
     *
     * 支持 bedcc://IP:端口?udp=&code=&pk= 与本项目早期的 http:// 形式。
     * pk 是电脑公钥，必须存下来 —— 之后每次连接都靠它识别对面是否被冒充。
     */
    private fun connectFromQr(raw: String) {
        try {
            val uri = java.net.URI(raw)
            val host = uri.host ?: throw IllegalArgumentException("缺少主机")
            val port = if (uri.port > 0) uri.port else 6969
            val params = uri.rawQuery
                ?.split("&")
                ?.mapNotNull {
                    val idx = it.indexOf('=')
                    if (idx <= 0) null else it.substring(0, idx) to it.substring(idx + 1)
                }
                ?.toMap()
                ?: emptyMap()

            params["pk"]?.takeIf { it.isNotEmpty() }?.let { authStore.hostKey = it }
            authStore.lastAddress = host
            serverPort = port

            webSocketClient?.connect("ws://$host:$port/ws", params["code"])
        } catch (e: Exception) {
            connectionError = "二维码格式不正确：${e.message}"
            currentScreen = AppScreen.Connect
        }
    }

    override fun onConnected() {
        runOnUiThread {
            usbScanning = false
            usbAttempt = false
            autoStage = AutoStage.None
            usbPortQueue.clear()
            currentScreen = AppScreen.Control
            connectionError = ""
        }
    }
    override fun onDisconnected() {
        runOnUiThread {
            currentScreen = AppScreen.Connect
        }
    }

    /**
     * 两端版本不一致：不断开，只提醒该更新哪一边。
     * 总是提示版本较低的那一方去更新。
     */
    override fun onVersionMismatch(serverVersion: String, serverIsNewer: Boolean) {
        runOnUiThread {
            val text = if (serverIsNewer) {
                getString(R.string.version_server_newer, serverVersion)
            } else {
                getString(R.string.version_app_newer, serverVersion)
            }
            android.widget.Toast.makeText(this, text, android.widget.Toast.LENGTH_LONG).show()
        }
    }
    override fun onError(message: String) {
        runOnUiThread {
            // 扫描期间失败是预期内的：换个端口继续，不要弹错误
            if (usbScanning) {
                tryNextUsbPort()
                return@runOnUiThread
            }
            when (autoStage) {
                AutoStage.Usb -> nextAutoStage()
                // WiFi 也失败：静默回首页，不糊用户一脸报错
                AutoStage.Wifi -> {
                    autoStage = AutoStage.None
                    currentScreen = AppScreen.Start
                }
                AutoStage.None -> {
                    currentScreen = AppScreen.Connect
                    // USB 失败（即使手动指定了端口）统一给同一段可操作指引
                    connectionError = if (usbAttempt) {
                        getString(R.string.usb_connect_failed)
                    } else {
                        message
                    }
                }
            }
        }
    }
    override fun onDestroy() {
        super.onDestroy()
        webSocketClient?.disconnect()
        bluetoothClient?.disconnect()
    }
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (currentScreen == AppScreen.Control) {
            when (event.keyCode) {
                android.view.KeyEvent.KEYCODE_VOLUME_UP -> {
                    if (event.action == android.view.KeyEvent.ACTION_DOWN) {
                        android.util.Log.d("AxonKeys", "Volume UP pressed! Sending volumeup to activeClient")
                        activeClient?.sendKey("volumeup")
                    }
                    return true
                }
                android.view.KeyEvent.KEYCODE_VOLUME_DOWN -> {
                    if (event.action == android.view.KeyEvent.ACTION_DOWN) {
                        android.util.Log.d("AxonKeys", "Volume DOWN pressed! Sending volumedown to activeClient")
                        activeClient?.sendKey("volumedown")
                    }
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }
}
