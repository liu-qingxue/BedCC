package com.liuqingxue.bedcc.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.liuqingxue.bedcc.R
import androidx.activity.compose.BackHandler

/**
 * 设置页。
 *
 * 所有设置都是全局的 —— 与是否已连接无关，因此它是独立页面，
 * 首页和控制页都跳到这里，不嵌在任何一个页面的状态里。
 *
 * 状态在这里自管理：进来时从 SettingsStore 读，任一改动立刻落盘，
 * 控制页下次进入时重新读取即可看到最新值。没有保存按钮。
 *
 * @param onDisconnect 非空时在页头显示「断开连接」；从首页进入时传 null
 */
@Composable
fun SettingsScreen(
    language: String,
    onLanguageChange: (String) -> Unit,
    onBack: () -> Unit,
    onDisconnect: (() -> Unit)? = null,
    onOpenKeyEditor: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val store = remember { SettingsStore(context) }

    var sensitivity by remember { mutableFloatStateOf(store.sensitivity) }
    var modifierLocks by remember { mutableStateOf(store.modifierLocks) }
    var altTextSize by remember { mutableFloatStateOf(store.altTextSize) }
    var longPressMs by remember { mutableFloatStateOf(store.longPressMs) }
    var suggestionsEnabled by remember { mutableStateOf(store.suggestionsEnabled) }
    var keepKeySize by remember { mutableStateOf(store.keepKeySize) }
    var exitBehavior by remember { mutableStateOf(store.exitBehavior) }
    var serverPort by remember { mutableIntStateOf(store.serverPort) }
    var autoConnect by remember { mutableStateOf(store.autoConnect) }
    var checkUpdates by remember { mutableStateOf(store.checkUpdates) }
    var colorRules by remember { mutableStateOf(store.colorRules) }

    // 任一设置变化就整体落盘；首次进入也会执行一次，值相同，无害
    LaunchedEffect(
        sensitivity, modifierLocks, altTextSize, longPressMs,
        suggestionsEnabled, keepKeySize, exitBehavior, serverPort,
        autoConnect,
        checkUpdates,
    ) {
        store.save(
            sensitivity = sensitivity,
            modifierLocks = modifierLocks,
            altTextSize = altTextSize,
            longPressMs = longPressMs,
            suggestionsEnabled = suggestionsEnabled,
            keepKeySize = keepKeySize,
            exitBehavior = exitBehavior,
            serverPort = serverPort,
            autoConnect = autoConnect,
            checkUpdates = checkUpdates,
        )
    }

    // 系统返回键：本页是独立路由，不拦就会直接退出 Activity
    BackHandler { onBack() }

    Column(
        modifier = modifier
            .fillMaxSize()
            // 避开状态栏与手势区，否则左上角返回按钮的点击会被系统吃掉
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 10.dp),
    ) {
        SettingsHeader(onBack = onBack, onDisconnect = onDisconnect)
        Spacer(Modifier.height(10.dp))

        // 宽屏两列、窄屏单列；竖屏下两列会挤成一条缝
        BoxWithConstraints(modifier = Modifier.fillMaxWidth().weight(1f)) {
            val twoColumns = maxWidth >= 600.dp
            if (twoColumns) {
                Row(modifier = Modifier.fillMaxSize()) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState()),
                    ) {
                        LeftColumn(
                            sensitivity = sensitivity,
                            onSensitivityChange = { sensitivity = it },
                            altTextSize = altTextSize,
                            onAltTextSizeChange = { altTextSize = it },
                            longPressMs = longPressMs,
                            onLongPressMsChange = { longPressMs = it },
                            language = language,
                            onLanguageChange = onLanguageChange,
                            serverPort = serverPort,
                            onServerPortChange = { serverPort = it },
                            autoConnect = autoConnect,
                            onAutoConnectChange = { autoConnect = it },
                            checkUpdates = checkUpdates,
                            onCheckUpdatesChange = { checkUpdates = it },
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState()),
                    ) {
                        RightColumn(
                            modifierLocks = modifierLocks,
                            onModifierLocksChange = { modifierLocks = it },
                            suggestionsEnabled = suggestionsEnabled,
                            onSuggestionsEnabledChange = { suggestionsEnabled = it },
                            keepKeySize = keepKeySize,
                            onKeepKeySizeChange = { keepKeySize = it },
                            exitBehavior = exitBehavior,
                            onOpenKeyEditor = onOpenKeyEditor,
                            colorRules = colorRules,
                            onColorRulesChange = {
                                colorRules = it
                                store.saveColorRules(it)
                            },
                            onExitBehaviorChange = { exitBehavior = it },
                        )
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                ) {
                    LeftColumn(
                        sensitivity = sensitivity,
                        onSensitivityChange = { sensitivity = it },
                        altTextSize = altTextSize,
                        onAltTextSizeChange = { altTextSize = it },
                        longPressMs = longPressMs,
                        onLongPressMsChange = { longPressMs = it },
                        language = language,
                        onLanguageChange = onLanguageChange,
                        serverPort = serverPort,
                        onServerPortChange = { serverPort = it },
                        autoConnect = autoConnect,
                        onAutoConnectChange = { autoConnect = it },
                        checkUpdates = checkUpdates,
                        onCheckUpdatesChange = { checkUpdates = it },
                    )
                    Spacer(Modifier.height(10.dp))
                    RightColumn(
                        modifierLocks = modifierLocks,
                        onModifierLocksChange = { modifierLocks = it },
                        suggestionsEnabled = suggestionsEnabled,
                        onSuggestionsEnabledChange = { suggestionsEnabled = it },
                        keepKeySize = keepKeySize,
                        onKeepKeySizeChange = { keepKeySize = it },
                        exitBehavior = exitBehavior,
                        onExitBehaviorChange = { exitBehavior = it },
                        onOpenKeyEditor = onOpenKeyEditor,
                        colorRules = colorRules,
                        onColorRulesChange = {
                            colorRules = it
                            store.saveColorRules(it)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsHeader(onBack: () -> Unit, onDisconnect: (() -> Unit)?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .background(UiSurface.copy(alpha = 0.90f))
                .border(1.dp, UiBorder, CircleShape)
                .clickable(onClick = onBack)
                .padding(horizontal = 11.dp, vertical = 6.dp),
        ) {
            Text(text = "←", color = UiText, fontSize = 14.sp)
        }
        Spacer(Modifier.width(12.dp))
        Text(
            text = stringResource(R.string.settings_title),
            color = UiText,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.weight(1f))
        if (onDisconnect != null) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xFF7F1D1D))
                    .border(1.dp, Color(0xFFB91C1C), RoundedCornerShape(8.dp))
                    .clickable(onClick = onDisconnect)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text(
                    text = stringResource(R.string.settings_disconnect),
                    color = UiText,
                    fontSize = 12.sp,
                )
            }
        }
    }
}
