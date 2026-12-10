package com.liuqingxue.bedcc.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import android.content.Context
import com.liuqingxue.bedcc.network.BluetoothClient
import com.liuqingxue.bedcc.network.InputClient
import com.liuqingxue.bedcc.network.UdpClient
import com.liuqingxue.bedcc.network.WebSocketClient

/**
 * 把 ControlRoot 接到真实的 InputClient。
 *
 * 通道选择与原 TouchpadScreen 保持一致：
 * Wi-Fi 直连（非本机、非蓝牙）时鼠标移动和滚动走 UDP，其余全部走 WebSocket。
 */
@Composable
fun ControlScreen(
    client: InputClient,
    onDisconnect: () -> Unit,
    onOpenSettings: () -> Unit,
    mode: ControlMode,
    onModeChange: (ControlMode) -> Unit,
    onEditSlot: (String) -> Unit,
    onEditDirection: (String, SwipeDir) -> Unit,
    modifier: Modifier = Modifier,
) {
    val serverIp = client.getServerIp()
    val context = LocalContext.current
    val isLocal = serverIp == "127.0.0.1" || serverIp == "localhost"
    val isBluetooth = client is BluetoothClient
    // USB（回环）与蓝牙没有 UDP；其余情况端口与服务端实际监听的一致
    val udpPort = if (client is WebSocketClient) client.getUdpPort() else 0
    val useUdp = !isLocal && !isBluetooth && serverIp.isNotEmpty() && udpPort > 0

    val udpClient = remember(serverIp, udpPort, useUdp) {
        if (useUdp) UdpClient(serverIp, udpPort) else null
    }
    DisposableEffect(udpClient) {
        onDispose {
            udpClient?.close()
            // 断连前释放所有可能的按下状态，避免电脑端修饰键或鼠标键卡住
            listOf("Shift_L", "Control_L", "Alt_L", "Super_L", "CapsLock").forEach {
                client.sendKeyEvent(it, false)
            }
            listOf("left", "right", "middle").forEach {
                client.sendButton(it, false)
            }
        }
    }

    val sink = remember(client, udpClient) { ClientSink(client, udpClient) }
    val store = remember(context) { SettingsStore(context) }

    // 语言和启动页共用 axon_prefs，切换后重建 Activity 生效
    val appPrefs = remember(context) {
        context.getSharedPreferences("axon_prefs", Context.MODE_PRIVATE)
    }
    var language by remember { mutableStateOf(appPrefs.getString("language", "zh") ?: "zh") }

    ControlRoot(
        sink = sink,
        onDisconnect = onDisconnect,
        store = store,
        language = language,
        onLanguageChange = { lang ->
            appPrefs.edit().putString("language", lang).apply()
            language = lang
            context.findActivity()?.recreate()
        },
        modifier = modifier,
        onOpenSettings = onOpenSettings,
        mode = mode,
        onModeChange = onModeChange,
        onEditSlot = onEditSlot,
        onEditDirection = onEditDirection,
    )
}
