package com.liuqingxue.bedcc.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 槽位编辑弹窗。
 *
 * 一个键位 = 若干修饰键 + 一个主键。这样既能填单键（F5），
 * 也能填组合键（Ctrl+C），不需要两套界面。
 *
 * 结果显示在键面上时用 "Ctrl+C" 这种形式，服务端按序列依次执行。
 */
@Composable
internal fun KeyPickerDialog(
    slotId: String,
    current: KeyBinding?,
    onConfirm: (KeyBinding?) -> Unit,
    onDismiss: () -> Unit,
) {
    // 初始状态从现有绑定反推：修饰键部分能对上就点亮，主键选中
    var selectedMods by remember {
        mutableStateOf(
            current?.modifiers?.toSet() ?: emptySet()
        )
    }
    var selectedKey by remember { mutableStateOf(current?.primaryKey) }

    val preview = buildBindingPreview(selectedMods, selectedKey)

    DialogScaffold(onDismiss = onDismiss) {
        Text(
            text = "编辑槽位",
            color = UiText,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = slotDisplayName(slotId),
            color = UiTextDim,
            fontSize = 11.sp,
        )

        Spacer(Modifier.height(12.dp))

        // ---- 左：修饰键（固定不动）  右：主键（占满剩余高度）----
        // 横屏下高度紧张，固定内容竖排在左侧，主键区才能拿到全部高度。
        Row(modifier = Modifier.weight(1f)) {
            Column(
                modifier = Modifier
                    .width(96.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                Text("修饰键", color = UiTextDim, fontSize = 12.sp)
                Spacer(Modifier.height(6.dp))
                ModifierKeys.forEach { (label, key) ->
                    PickerChip(
                        label = label,
                        selected = key in selectedMods,
                        fullWidth = true,
                        onClick = {
                            selectedMods = if (key in selectedMods) selectedMods - key
                            else selectedMods + key
                        },
                    )
                    Spacer(Modifier.height(6.dp))
                }

            }

            Spacer(Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text("主键", color = UiTextDim, fontSize = 12.sp)
                Spacer(Modifier.height(6.dp))
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    PrimaryKeyGroups.forEach { (groupName, keys) ->
                        Text(
                            text = groupName,
                            color = UiTextDim.copy(alpha = 0.7f),
                            fontSize = 10.sp,
                            modifier = Modifier.padding(top = 4.dp, bottom = 4.dp),
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            keys.forEach { (label, key) ->
                                PickerChip(
                                    label = label,
                                    selected = key == selectedKey,
                                    onClick = { selectedKey = key },
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        // ---- 预览与操作 ----
        if (preview != null) {
            Text(
                text = "将发送：${preview.label}",
                color = UiAccent,
                fontSize = 12.sp,
            )
            Spacer(Modifier.height(10.dp))
        }

        Row(modifier = Modifier.fillMaxWidth()) {
            // 已有内容才提供清空；空槽位清空没有意义
            if (current != null) {
                PickerButton(
                    label = "清空",
                    primary = false,
                    onClick = { onConfirm(null) },
                )
                Spacer(Modifier.width(8.dp))
            }
            Spacer(Modifier.weight(1f))
            PickerButton(label = "取消", primary = false, onClick = onDismiss)
            Spacer(Modifier.width(8.dp))
            PickerButton(
                label = "确定",
                primary = true,
                enabled = preview != null,
                onClick = { preview?.let { onConfirm(it) } },
            )
        }
    }
}

/** 修饰键候选，顺序即执行顺序 */
private val ModifierKeys = listOf(
    "Ctrl" to "Control_L",
    "Shift" to "Shift_L",
    "Alt" to "Alt_L",
    "Win" to "Super_L",
)

/** 主键候选，按类别分组 */
private val PrimaryKeyGroups: List<Pair<String, List<Pair<String, String>>>> = listOf(
    "功能键" to (1..12).map { "F$it" to "F$it" },
    "编辑" to listOf(
        "Esc" to "Escape", "Tab" to "Tab", "Enter" to "Return",
        "⌫" to "BackSpace", "Del" to "Delete", "Ins" to "Insert",
        "Home" to "Home", "End" to "End", "PgUp" to "Prior", "PgDn" to "Next",
        "PrtSc" to "Print", "空格" to "space", "CAP" to "CapsLock",
    ),
    "方向" to listOf("↑" to "Up", "↓" to "Down", "←" to "Left", "→" to "Right"),
    "字母" to ('a'..'z').map { it.toString() to it.toString() },
    "数字" to ('0'..'9').map { it.toString() to it.toString() },
    "符号" to listOf(
        "`" to "Grave", "-" to "Minus", "=" to "Equal",
        "[" to "BracketLeft", "]" to "BracketRight", "\\" to "Backslash",
        ";" to "Semicolon", "'" to "Apostrophe",
        "," to "Comma", "." to "Dot", "/" to "Slash",
    ),
)

/** 根据选择生成绑定；没选主键就不生成 */
private fun buildBindingPreview(
    mods: Set<String>,
    primary: String?,
): KeyBinding? {
    if (primary == null) return null
    // 保持固定顺序，避免每次点选修饰键的先后影响序列
    val orderedMods = ModifierKeys.map { it.second }.filter { it in mods }
    val label = ModifierKeys
        .filter { it.second in mods }
        .map { it.first }
        .plus(displayLabelOf(primary))
        .joinToString("+")
    return KeyBinding(label = label, keys = orderedMods + primary)
}

/** 主键的内部名转成显示名 */
private fun displayLabelOf(key: String): String =
    PrimaryKeyGroups.asSequence()
        .flatMap { it.second.asSequence() }
        .firstOrNull { it.second == key }
        ?.first
        ?: key

@Composable
private fun PickerChip(
    label: String,
    selected: Boolean,
    fullWidth: Boolean = false,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .then(if (fullWidth) Modifier.fillMaxWidth() else Modifier)
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) UiAccent.copy(alpha = 0.75f) else UiSurface)
            .border(
                1.dp,
                if (selected) UiAccent else UiBorder,
                RoundedCornerShape(8.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        contentAlignment = if (fullWidth) Alignment.Center else Alignment.CenterStart,
    ) {
        Text(
            text = label,
            color = UiText,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
        )
    }
}

@Composable
private fun PickerButton(
    label: String,
    primary: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(9.dp))
            .background(
                when {
                    !enabled -> UiSurface.copy(alpha = 0.4f)
                    primary -> UiAccent.copy(alpha = 0.8f)
                    else -> UiSurface
                }
            )
            .border(1.dp, if (primary && enabled) UiAccent else UiBorder, RoundedCornerShape(9.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 9.dp),
    ) {
        Text(
            text = label,
            color = if (enabled) UiText else UiTextDim.copy(alpha = 0.5f),
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

/** 半透明遮罩 + 居中面板，点击遮罩关闭 */
@Composable
private fun DialogScaffold(
    onDismiss: () -> Unit,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(UiBgTop.copy(alpha = 0.92f), UiBgBottom.copy(alpha = 0.95f))))
            .clickable(onClick = onDismiss),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .width(560.dp)
                // 横屏高度只有 400dp 左右，不限高的话底部的操作按钮会被裁掉，
                // 表现就是「点了没反应」—— 其实是根本没点到
                .heightIn(max = 400.dp)
                // 内层吃掉点击，避免点到面板本身也关闭
                .clickable(enabled = false) {}
                .clip(RoundedCornerShape(16.dp))
                .background(UiPlate)
                .border(1.dp, UiBorder, RoundedCornerShape(16.dp))
                .padding(18.dp),
            content = content,
        )
    }
}

/** 槽位标识转成人能读的名字 */
internal fun slotDisplayName(slotId: String): String {
    // 方向副槽：q.up / 1.left
    if (slotId.contains('.')) {
        val key = slotId.substringBefore('.')
        val dir = slotId.substringAfter('.')
        val dirName = when (dir) {
            "up" -> "上滑"
            "down" -> "下滑"
            "left" -> "左滑"
            "right" -> "右滑"
            else -> dir
        }
        return "「$key」键的$dirName"
    }
    // F 行
    if (slotId.startsWith("f")) {
        val index = slotId.drop(1).toIntOrNull()
        if (index != null) return "F 行 第 ${index + 1} 格"
    }
    // 右侧槽位区
    if (slotId.startsWith("r")) {
        val index = slotId.drop(1).toIntOrNull()
        if (index != null) {
            val row = index / 2 + 1
            val col = index % 2 + 1
            return "右侧 第 $row 行 第 $col 列"
        }
    }
    return slotId
}
