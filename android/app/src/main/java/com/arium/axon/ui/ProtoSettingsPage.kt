package com.arium.axon.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 设置页：与鼠标页、键盘页同级，独占整屏。
 * 横屏下分两列，所有修改即时生效，没有保存按钮。
 */
@Composable
fun ProtoSettingsPage(
    sensitivity: Float,
    onSensitivityChange: (Float) -> Unit,
    modifierLocks: ModifierLockConfig,
    onModifierLocksChange: (ModifierLockConfig) -> Unit,
    altTextSize: Float,
    onAltTextSizeChange: (Float) -> Unit,
    longPressMs: Float,
    onLongPressMsChange: (Float) -> Unit,
    suggestionsEnabled: Boolean,
    onSuggestionsEnabledChange: (Boolean) -> Unit,
    keepKeySize: Boolean,
    onKeepKeySizeChange: (Boolean) -> Unit,
    modifierDrag: Boolean,
    onModifierDragChange: (Boolean) -> Unit,
    exitBehavior: ExitChoice?,
    onExitBehaviorChange: (ExitChoice?) -> Unit,
    language: String,
    onLanguageChange: (String) -> Unit,
    onDisconnect: (() -> Unit)? = null,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 10.dp),
    ) {
        // 页头
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(ProtoSurface.copy(alpha = 0.90f))
                    .border(1.dp, ProtoBorder, CircleShape)
                    .clickable(onClick = onBack)
                    .padding(horizontal = 11.dp, vertical = 6.dp),
            ) {
                Text(text = "←", color = ProtoText, fontSize = 14.sp)
            }
            Spacer(Modifier.width(12.dp))
            Text(
                text = "设置",
                color = ProtoText,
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
                    Text(text = "断开连接", color = ProtoText, fontSize = 12.sp)
                }
            }
        }
        Spacer(Modifier.height(10.dp))

        Row(modifier = Modifier.fillMaxWidth().weight(1f)) {
            // ---- 左列：指针 + 按键手感 ----
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState()),
            ) {
                ProtoSettingCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(text = "指针灵敏度", color = ProtoText, fontSize = 13.sp)
                        Spacer(Modifier.weight(1f))
                        Text(
                            text = "%.2fx".format(sensitivity),
                            color = ProtoAccent,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Slider(
                        value = sensitivity,
                        onValueChange = onSensitivityChange,
                        valueRange = 0.2f..3.0f,
                    )
                    ProtoHint("触摸位移乘以该系数后发给电脑，实时生效")
                }

                Spacer(Modifier.height(10.dp))

                ProtoSettingCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(text = "副字符大小", color = ProtoText, fontSize = 13.sp)
                        Spacer(Modifier.weight(1f))
                        Text(
                            text = "%.0fsp".format(altTextSize),
                            color = ProtoAccent,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Slider(
                        value = altTextSize,
                        onValueChange = onAltTextSizeChange,
                        valueRange = 7f..18f,
                    )
                    ProtoHint("键面左上角 Shift 字符的字号")

                    Spacer(Modifier.height(8.dp))

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(text = "长按阈值", color = ProtoText, fontSize = 13.sp)
                        Spacer(Modifier.weight(1f))
                        Text(
                            text = "%.0f ms".format(longPressMs),
                            color = ProtoAccent,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Slider(
                        value = longPressMs,
                        onValueChange = onLongPressMsChange,
                        valueRange = 150f..800f,
                    )
                    ProtoHint("修饰键按住多久算长按（生效到松手）")
                }

                Spacer(Modifier.height(10.dp))

                // ---- 语言（和启动页共用同一份存储）----
                ProtoSettingCard {
                    Text(
                        text = "语言",
                        color = ProtoText,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Spacer(Modifier.height(8.dp))
                    ProtoSegmented(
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
            }

            Spacer(Modifier.width(12.dp))

            // ---- 右列：修饰键 + CAP ----
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState()),
            ) {
                ProtoSettingCard {
                    Text(
                        text = "修饰键行为",
                        color = ProtoText,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    ProtoHint("开 = 锁定（点一下一直保持）；关 = 一次性（只影响下一个键）")
                    Spacer(Modifier.height(4.dp))
                    ModifierLockRow("Shift", modifierLocks.shift) {
                        onModifierLocksChange(modifierLocks.copy(shift = it))
                    }
                    ModifierLockRow("Ctrl", modifierLocks.ctrl) {
                        onModifierLocksChange(modifierLocks.copy(ctrl = it))
                    }
                    ModifierLockRow("Alt", modifierLocks.alt) {
                        onModifierLocksChange(modifierLocks.copy(alt = it))
                    }
                    ModifierLockRow("Win", modifierLocks.win) {
                        onModifierLocksChange(modifierLocks.copy(win = it))
                    }

                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(text = "修饰键触发拖动", color = ProtoText, fontSize = 13.sp)
                            ProtoHint("激活 Ctrl / Shift / Alt 时，触摸板滑动自动按住左键")
                        }
                        Spacer(Modifier.width(10.dp))
                        Switch(
                            checked = modifierDrag,
                            onCheckedChange = onModifierDragChange,
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))

                // ---- 按键补全 ----
                ProtoSettingCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(text = "按键补全", color = ProtoText, fontSize = 13.sp)
                            ProtoHint("按修饰键时在键盘下方提示常用组合键")
                        }
                        Spacer(Modifier.width(10.dp))
                        Switch(
                            checked = suggestionsEnabled,
                            onCheckedChange = onSuggestionsEnabledChange,
                        )
                    }

                    if (!suggestionsEnabled) {
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(text = "保持按键尺寸", color = ProtoText, fontSize = 13.sp)
                                ProtoHint("关闭补全时保留下方占位，按键不会被拉长")
                            }
                            Spacer(Modifier.width(10.dp))
                            Switch(
                                checked = keepKeySize,
                                onCheckedChange = onKeepKeySizeChange,
                            )
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                // ---- 返回键行为 ----
                ProtoSettingCard {
                    Text(
                        text = "返回键行为",
                        color = ProtoText,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Spacer(Modifier.height(8.dp))
                    ProtoSegmented(
                        options = listOf(
                            "退后台" to (exitBehavior == ExitChoice.Background),
                            "断开退出" to (exitBehavior == ExitChoice.Quit),
                            "每次询问" to (exitBehavior == null),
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
                    ProtoHint("在鼠标 / 键盘页按手机返回键时的动作")
                }
            }
        }
    }
}

@Composable
private fun ModifierLockRow(label: String, locked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            color = ProtoText,
            fontSize = 13.sp,
            modifier = Modifier.weight(1f),
        )
        Switch(checked = locked, onCheckedChange = onChange)
    }
}

@Composable
private fun ProtoSettingCard(content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(ProtoSurface)
            .border(1.dp, ProtoBorder, RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        content = content,
    )
}

@Composable
private fun ProtoHint(text: String) {
    Text(
        text = text,
        color = ProtoTextDim.copy(alpha = 0.70f),
        fontSize = 11.sp,
    )
}

/** 两段式选择器：点哪段选哪个 */
@Composable
private fun ProtoSegmented(
    options: List<Pair<String, Boolean>>,
    onSelect: (Int) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(ProtoPlate)
            .border(1.dp, ProtoBorder, RoundedCornerShape(10.dp))
            .padding(3.dp),
    ) {
        options.forEachIndexed { index, (label, selected) ->
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(
                        if (selected) {
                            Brush.horizontalGradient(listOf(ProtoAccent, ProtoAccent2))
                        } else {
                            Brush.horizontalGradient(listOf(Color.Transparent, Color.Transparent))
                        },
                    )
                    .clickable { onSelect(index) }
                    .padding(vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    color = if (selected) ProtoText else ProtoTextDim,
                    fontSize = 12.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                )
            }
        }
    }
}
