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
    capsMode: CapsMode,
    onCapsModeChange: (CapsMode) -> Unit,
    tempCaps: Boolean,
    onTempCapsChange: (Boolean) -> Unit,
    modifierMode: ModifierMode,
    onModifierModeChange: (ModifierMode) -> Unit,
    altTextSize: Float,
    onAltTextSizeChange: (Float) -> Unit,
    longPressMs: Float,
    onLongPressMsChange: (Float) -> Unit,
    suggestionsEnabled: Boolean,
    onSuggestionsEnabledChange: (Boolean) -> Unit,
    keepKeySize: Boolean,
    onKeepKeySizeChange: (Boolean) -> Unit,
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
                    Spacer(Modifier.height(8.dp))
                    ProtoSegmented(
                        options = listOf(
                            "一次性" to (modifierMode == ModifierMode.OneShot),
                            "锁定" to (modifierMode == ModifierMode.Lock),
                        ),
                        onSelect = { index ->
                            onModifierModeChange(
                                if (index == 0) ModifierMode.OneShot else ModifierMode.Lock,
                            )
                        },
                    )
                    Spacer(Modifier.height(6.dp))
                    ProtoHint(
                        if (modifierMode == ModifierMode.OneShot) {
                            "Shift / Ctrl / Alt 点一次只影响下一个键，发完自动复位"
                        } else {
                            "Shift / Ctrl / Alt 点一次一直保持，直到再次点击"
                        },
                    )
                }

                Spacer(Modifier.height(10.dp))

                ProtoSettingCard {
                    Text(
                        text = "CAP 键行为",
                        color = ProtoText,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Spacer(Modifier.height(8.dp))
                    ProtoSegmented(
                        options = listOf(
                            "真实 CAP" to (capsMode == CapsMode.Real),
                            "虚拟 CAP" to (capsMode == CapsMode.Virtual),
                        ),
                        onSelect = { index ->
                            onCapsModeChange(if (index == 0) CapsMode.Real else CapsMode.Virtual)
                        },
                    )
                    Spacer(Modifier.height(6.dp))
                    ProtoHint(
                        if (capsMode == CapsMode.Real) {
                            "发真实的 CapsLock 给电脑，由系统切换大小写"
                        } else {
                            "前端自己记住大小写，直接发大写字母，电脑无需响应"
                        },
                    )

                    // 临时 CAP 只在虚拟模式下有意义
                    if (capsMode == CapsMode.Virtual) {
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(text = "临时 CAP", color = ProtoText, fontSize = 13.sp)
                                ProtoHint("按一次 CAP 只影响下一个字母，随后自动关闭")
                            }
                            Spacer(Modifier.width(10.dp))
                            Switch(checked = tempCaps, onCheckedChange = onTempCapsChange)
                        }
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
            }
        }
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
