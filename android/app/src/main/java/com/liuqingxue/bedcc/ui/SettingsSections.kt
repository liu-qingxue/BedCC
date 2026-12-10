package com.liuqingxue.bedcc.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.liuqingxue.bedcc.R

/**
 * 设置页的两列内容。
 *
 * 宽屏时左右并排，窄屏时上下堆叠 —— 由 SettingsScreen 决定怎么摆。
 * 这里只负责渲染，状态由调用方持有。
 */

/** 左列：指针手感、副字符、长按、语言、端口 */
@Composable
internal fun LeftColumn(
    sensitivity: Float,
    onSensitivityChange: (Float) -> Unit,
    altTextSize: Float,
    onAltTextSizeChange: (Float) -> Unit,
    longPressMs: Float,
    onLongPressMsChange: (Float) -> Unit,
    language: String,
    onLanguageChange: (String) -> Unit,
    serverPort: Int,
    onServerPortChange: (Int) -> Unit,
    autoConnect: Boolean,
    onAutoConnectChange: (Boolean) -> Unit,
    checkUpdates: Boolean,
    onCheckUpdatesChange: (Boolean) -> Unit,
) {
    SettingsCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(text = stringResource(R.string.settings_sensitivity), color = UiText, fontSize = 13.sp)
            Spacer(Modifier.weight(1f))
            Text(
                text = "%.2fx".format(sensitivity),
                color = UiAccent,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        Slider(
            value = sensitivity,
            onValueChange = onSensitivityChange,
            valueRange = 0.2f..3.0f,
        )
        SettingsHint(stringResource(R.string.settings_sensitivity_hint))
    }

    Spacer(Modifier.height(10.dp))

    SettingsCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(text = stringResource(R.string.settings_alt_size), color = UiText, fontSize = 13.sp)
            Spacer(Modifier.weight(1f))
            Text(
                text = "%.0fsp".format(altTextSize),
                color = UiAccent,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        Slider(
            value = altTextSize,
            onValueChange = onAltTextSizeChange,
            valueRange = 7f..18f,
        )
        SettingsHint(stringResource(R.string.settings_alt_size_hint))

        Spacer(Modifier.height(8.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(text = stringResource(R.string.settings_longpress), color = UiText, fontSize = 13.sp)
            Spacer(Modifier.weight(1f))
            Text(
                text = "%.0f ms".format(longPressMs),
                color = UiAccent,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        Slider(
            value = longPressMs,
            onValueChange = onLongPressMsChange,
            valueRange = 150f..800f,
        )
        SettingsHint(stringResource(R.string.settings_longpress_hint))
    }

    Spacer(Modifier.height(10.dp))

    SettingsCard {
        Text(
            text = stringResource(R.string.settings_language),
            color = UiText,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
        )
        Spacer(Modifier.height(8.dp))
        SettingsSegmented(
            options = listOf(
                "中文" to (language == "zh"),
                "English" to (language == "en"),
                "Español" to (language == "es"),
            ),
            onSelect = { index ->
                onLanguageChange(
                    when (index) {
                        0 -> "zh"
                        1 -> "en"
                        else -> "es"
                    },
                )
            },
        )
    }

    Spacer(Modifier.height(10.dp))

    // 服务端端口：Wi-Fi 与 USB 共用，UDP 也是这个号
    SettingsCard {
        Text(
            text = stringResource(R.string.settings_server_port),
            color = UiText,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
        )
        Spacer(Modifier.height(8.dp))
        PortField(current = serverPort, onCommit = onServerPortChange)
        SettingsHint(stringResource(R.string.settings_server_port_hint))
    }

    Spacer(Modifier.height(10.dp))

    SettingsCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = stringResource(R.string.settings_auto_connect), color = UiText, fontSize = 13.sp)
                SettingsHint(stringResource(R.string.settings_auto_connect_hint))
            }
            Spacer(Modifier.width(10.dp))
            Switch(checked = autoConnect, onCheckedChange = onAutoConnectChange)
        }
    }

    Spacer(Modifier.height(10.dp))

    SettingsCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = stringResource(R.string.settings_check_updates), color = UiText, fontSize = 13.sp)
                SettingsHint(stringResource(R.string.settings_check_updates_hint))
            }
            Spacer(Modifier.width(10.dp))
            Switch(checked = checkUpdates, onCheckedChange = onCheckUpdatesChange)
        }
    }
}

/** 右列：修饰键、按键补全、返回键行为 */
@Composable
internal fun RightColumn(
    modifierLocks: ModifierLockConfig,
    onModifierLocksChange: (ModifierLockConfig) -> Unit,
    suggestionsEnabled: Boolean,
    onSuggestionsEnabledChange: (Boolean) -> Unit,
    keepKeySize: Boolean,
    onKeepKeySizeChange: (Boolean) -> Unit,
    exitBehavior: ExitChoice?,
    onExitBehaviorChange: (ExitChoice?) -> Unit,
    onOpenKeyEditor: () -> Unit,
    colorRules: ColorRuleSet,
    onColorRulesChange: (ColorRuleSet) -> Unit,
) {
    SettingsCard {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .clickable(onClick = onOpenKeyEditor)
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = "键盘布局", color = UiText, fontSize = 13.sp)
                SettingsHint("点格子改绑，空槽位可填新键，支持组合键")
            }
            Text(text = "编辑 →", color = UiAccent, fontSize = 13.sp)
        }
    }

    Spacer(Modifier.height(10.dp))

    ColorRulesCard(rules = colorRules, onChange = onColorRulesChange)

    Spacer(Modifier.height(10.dp))

    SettingsCard {
        Text(
            text = stringResource(R.string.settings_modifier_behavior),
            color = UiText,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
        )
        SettingsHint(stringResource(R.string.settings_modifier_hint))
        Spacer(Modifier.height(4.dp))
        SettingsSwitchRow("Shift", modifierLocks.shift) {
            onModifierLocksChange(modifierLocks.copy(shift = it))
        }
        SettingsSwitchRow("Ctrl", modifierLocks.ctrl) {
            onModifierLocksChange(modifierLocks.copy(ctrl = it))
        }
        SettingsSwitchRow("Alt", modifierLocks.alt) {
            onModifierLocksChange(modifierLocks.copy(alt = it))
        }
        SettingsSwitchRow("Win", modifierLocks.win) {
            onModifierLocksChange(modifierLocks.copy(win = it))
        }
    }

    Spacer(Modifier.height(10.dp))

    SettingsCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = stringResource(R.string.settings_completion), color = UiText, fontSize = 13.sp)
                SettingsHint(stringResource(R.string.settings_completion_hint))
            }
            Spacer(Modifier.width(10.dp))
            Switch(checked = suggestionsEnabled, onCheckedChange = onSuggestionsEnabledChange)
        }

        if (!suggestionsEnabled) {
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = stringResource(R.string.settings_keep_size), color = UiText, fontSize = 13.sp)
                    SettingsHint(stringResource(R.string.settings_keep_size_hint))
                }
                Spacer(Modifier.width(10.dp))
                Switch(checked = keepKeySize, onCheckedChange = onKeepKeySizeChange)
            }
        }
    }

    Spacer(Modifier.height(10.dp))

    SettingsCard {
        Text(
            text = stringResource(R.string.settings_back_behavior),
            color = UiText,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
        )
        Spacer(Modifier.height(8.dp))
        SettingsSegmented(
            options = listOf(
                stringResource(R.string.settings_back_background) to (exitBehavior == ExitChoice.Background),
                stringResource(R.string.settings_back_quit) to (exitBehavior == ExitChoice.Quit),
                stringResource(R.string.settings_back_ask) to (exitBehavior == null),
            ),
            onSelect = { index ->
                onExitBehaviorChange(
                    when (index) {
                        0 -> ExitChoice.Background
                        1 -> ExitChoice.Quit
                        else -> null
                    },
                )
            },
        )
        Spacer(Modifier.height(6.dp))
        SettingsHint(stringResource(R.string.settings_back_hint))
    }
}
