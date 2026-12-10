package com.liuqingxue.bedcc.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 键盘槽位编辑页。
 *
 * 与使用中的键盘共用同一套布局数据，区别只有两个：
 *   - 所有槽位都可点（不只是空槽）
 *   - 点击不发送按键，而是打开选择器
 *
 * 这样「使用时看到的形状」和「编辑时看到的形状」永远一致，
 * 不存在编辑完回到控制页发现位置对不上的情况。
 */
@Composable
internal fun KeyEditorScreen(
    store: SettingsStore,
    onBack: () -> Unit,
    onBackToControl: () -> Unit,
    /** 从控制页点空槽位进来时，直接打开这个槽位的选择器 */
    initialSlot: String? = null,
) {
    var slots by remember { mutableStateOf(store.slotConfig) }
    var editingSlot by remember { mutableStateOf(initialSlot) }

    // 系统返回键：先关弹窗，没弹窗就回设置页。
    // 不拦截的话系统会 finish() 整个 Activity，看起来就像「直接退出应用」。
    BackHandler {
        if (editingSlot != null) editingSlot = null else onBack()
    }

    val layout = remember(slots) { buildKeyboard(slots) }
    val colorRules = store.colorRules
    val hapticsEnabled = store.hapticsEnabled
    remember(layout) { layout.validateInDebug() }

    // 编辑页不发送任何按键，给一个空实现
    val sink = NoopSink
    val state = remember { KeyboardState() }
    val locks = store.modifierLocks

    CompositionLocalProvider(
        LocalColorRules provides colorRules,
        LocalHaptics provides hapticsEnabled,
    ) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(UiBgTop, UiBgBottom))),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            EditorHeader(
                onBack = onBack,
                onBackToControl = onBackToControl,
                onReset = {
                    // 写空配置而不是写一份 DefaultSlots 快照。
                    // 快照会把「当下的默认值」固化下来，之后程序再改默认值时
                    // 这份旧快照会压在上面，用户永远看不到新默认值。
                    slots = SlotConfig()
                    store.saveSlotConfig(SlotConfig())
                },
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(start = 8.dp, end = 8.dp, top = 2.dp, bottom = 8.dp),
            ) {
                KeyGrid(
                    layout = layout,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                ) { pos, cellModifier ->
                    KeyCell(
                        spec = pos.spec,
                        state = state,
                        modifierLocks = locks,
                        altTextSize = 10f,
                        longPressMs = 350f,
                        sink = sink,
                        onOpenSettings = {},
                        modifier = cellModifier.fillMaxSize(),
                        lShapeBottomRatio = pos.lShapeBottomRatio,
                        slotId = pos.slotId,
                        editing = true,
                        onSlotClick = { editingSlot = it },
                        // 只有数字、字母、右侧槽位开放副键；其余键滑动无效
                        onDirectionEdit = if (supportsDirectionSlots(pos.spec, pos.slotId)) {
                            { keyLabel, dir -> editingSlot = Slots.direction(keyLabel, dir) }
                        } else {
                            { _, _ -> }
                        },
                    )
                }

                Spacer(Modifier.width(8.dp))

                Column(modifier = Modifier.width(110.dp).fillMaxHeight()) {
                    var slotIndex = 0
                    FunctionColumn.forEach { row ->
                        Row(modifier = Modifier.fillMaxWidth().weight(1f)) {
                            row.forEach { spec ->
                                val slotId = Slots.sideColumn(slotIndex)
                                KeyCell(
                                    spec = slots.toSpec(slotId),
                                    state = state,
                                    modifierLocks = locks,
                                    altTextSize = 10f,
                                    longPressMs = 350f,
                                    sink = sink,
                                    onOpenSettings = {},
                                    modifier = Modifier.weight(spec.weight).fillMaxHeight(),
                                    slotId = slotId,
                                    editing = true,
                                    onSlotClick = { editingSlot = it },
                                    onDirectionEdit = { _, dir ->
                                        editingSlot = Slots.direction(slotId, dir)
                                    },
                                )
                                slotIndex++
                            }
                        }
                    }
                }
            }
        }

        editingSlot?.let { slot ->
            KeyPickerDialog(
                slotId = slot,
                current = slots[slot],
                onConfirm = { binding ->
                    val next = slots.withBinding(slot, binding)
                    slots = next
                    store.saveSlotConfig(next)
                    editingSlot = null
                },
                onDismiss = { editingSlot = null },
            )
        }
    }
    }
}

@Composable
private fun EditorHeader(
    onBack: () -> Unit,
    onBackToControl: () -> Unit,
    onReset: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HeaderButton("← 设置", onBack)
        Spacer(Modifier.width(8.dp))
        HeaderButton("← 控制", onBackToControl)
        Spacer(Modifier.width(12.dp))
        Text(
            text = "点格子改主键，向某个方向滑改那个方向的副键",
            color = UiTextDim,
            fontSize = 12.sp,
        )
        Spacer(Modifier.weight(1f))
        HeaderButton("恢复默认", onReset)
    }
}

@Composable
private fun HeaderButton(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(9.dp))
            .background(UiSurface)
            .clickable(onClick = onClick)
            .padding(horizontal = 15.dp, vertical = 8.dp),
    ) {
        Text(text = label, color = UiText, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}
