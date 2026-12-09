package com.arium.axon
import android.content.Context
import android.content.pm.ActivityInfo
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import android.content.res.Configuration
import java.util.Locale
import com.arium.axon.network.AppUpdater
import com.arium.axon.network.AuthKeys
import com.arium.axon.network.AuthStore
import com.arium.axon.network.BluetoothClient
import com.arium.axon.network.InputClient
import com.arium.axon.network.WebSocketClient
import com.arium.axon.theme.AxonTheme
import com.arium.axon.ui.ConnectScreen
import com.arium.axon.ui.ControlScreen
import com.arium.axon.ui.QrScannerScreen
import com.arium.axon.ui.StartScreen
enum class AppScreen {
    Start,
    Connect,
    Scan,
    Control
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
        authKeys = AuthKeys(this)
        authStore = AuthStore(this)
        webSocketClient = WebSocketClient(this, authKeys, authStore)
        bluetoothClient = BluetoothClient(this)
        enableEdgeToEdge()
        setContent {
            // 方向按页面切：连接相关页面竖屏，控制页横屏（允许左右两个横屏方向）
            LaunchedEffect(currentScreen) {
                requestedOrientation = when (currentScreen) {
                    AppScreen.Control -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    else -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                }
            }
            val prefs = remember { getSharedPreferences("axon_prefs", MODE_PRIVATE) }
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
                    color = MaterialTheme.colorScheme.background
                ) {
                    Crossfade(targetState = currentScreen, label = "screenTransition") { screen ->
                        when (screen) {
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
                                    updater = appUpdater
                                )
                            }
                            AppScreen.Connect -> {
                                ConnectScreen(
                                    onConnect = { url, pairCode ->
                                        connectionError = ""
                                        activeClient = webSocketClient
                                        webSocketClient?.connect(url, pairCode)
                                    },
                                    authStore = authStore,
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
                                        }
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
     * 解析二维码内容并直接发起连接。
     *
     * 支持 axon://IP:端口?udp=&code=&pk= 与本项目早期的 http:// 形式。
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
            authStore.lastAddress = "$host:$port"

            webSocketClient?.connect("ws://$host:$port/ws", params["code"])
        } catch (e: Exception) {
            connectionError = "二维码格式不正确：${e.message}"
            currentScreen = AppScreen.Connect
        }
    }

    override fun onConnected() {
        runOnUiThread {
            currentScreen = AppScreen.Control
            connectionError = ""
        }
    }
    override fun onDisconnected() {
        runOnUiThread {
            currentScreen = AppScreen.Connect
        }
    }
    override fun onError(message: String) {
        runOnUiThread {
            currentScreen = AppScreen.Connect
            connectionError = message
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
