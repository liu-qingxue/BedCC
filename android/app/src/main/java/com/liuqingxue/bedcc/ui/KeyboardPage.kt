package com.liuqingxue.bedcc.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 补全区的固定高度，开启与占位共用，保证按键尺寸不跳变 */
private val SuggestionBarHeight = 52.dp

/** 阶段一占位数据，将来由「最近常用组合」生成 */
private val DefaultSuggestions = listOf(
    "Ctrl+C", "Ctrl+V", "Ctrl+X", "Ctrl+A", "Ctrl+Z", "Ctrl+S", "Alt+Tab", "F12",
)

@Composable
internal fun KeyboardPage(
    state: KeyboardState,
    modifierLocks: ModifierLockConfig,
    altTextSize: Float,
    longPressMs: Float,
    suggestionsEnabled: Boolean,
    keepKeySize: Boolean,
    sink: ControlSink,
    onOpenSettings: () -> Unit,
    layout: KeyboardLayout,
    slots: SlotConfig,
    modifier: Modifier = Modifier,
    editing: Boolean = false,
    onSlotClick: (String) -> Unit = {},
    /** 控制页点空槽位时，带着槽位 id 跳到编辑页 */
    onEditSlot: (String) -> Unit = onSlotClick,
    onDirectionEdit: (String, SwipeDir) -> Unit = { _, _ -> },
    /** 控制页滑到空方向：带着键名与方向跳编辑页 */
    onEmptyDirection: (String, SwipeDir) -> Unit = { _, _ -> },
) {
    val hasBottomArea = suggestionsEnabled || keepKeySize

    Column(modifier = modifier.fillMaxSize()) {
        // ---- 顶部补全区 ----
        // 三条分支：开启补全 / 关闭但占位 / 关闭且不占位（按键拉长）
        when {
            suggestionsEnabled -> SuggestionBar(
                items = DefaultSuggestions,
                onPick = { label ->
                    // 占位：整串先当键名发出，第三阶段由后端拆解为组合
                    sink.key(label, true)
                    sink.key(label, false)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(SuggestionBarHeight)
                    .padding(start = 8.dp, end = 8.dp, top = 6.dp),
            )
            keepKeySize -> Spacer(Modifier.height(SuggestionBarHeight + 6.dp).fillMaxWidth())
        }

        // ---- 键盘主体：左侧网格 + 右侧槽位区 ----
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(start = 8.dp, end = 8.dp, top = 2.dp, bottom = 4.dp),
        ) {
            KeyGrid(
                layout = layout,
                modifier = Modifier.weight(1f).fillMaxHeight(),
            ) { pos, cellModifier ->
                KeyCell(
                    spec = pos.spec,
                    state = state,
                    modifierLocks = modifierLocks,
                    altTextSize = altTextSize,
                    longPressMs = longPressMs,
                    sink = sink,
                    onOpenSettings = onOpenSettings,
                    modifier = cellModifier.fillMaxSize(),
                    lShapeBottomRatio = pos.lShapeBottomRatio,
                    slotId = pos.slotId,
                    editing = editing,
                    onSlotClick = onEditSlot,
                    onDirectionEdit = onDirectionEdit,
                    onEmptyDirection = onEmptyDirection,
                )
            }

            Spacer(Modifier.width(8.dp))

            // 右侧槽位区：4 行 × 2 列（阶段二改成可配置）
            Column(modifier = Modifier.width(110.dp).fillMaxHeight()) {
                var slotIndex = 0
                FunctionColumn.forEach { row ->
                    Row(modifier = Modifier.fillMaxWidth().weight(1f)) {
                        row.forEach { spec ->
                            val slotId = Slots.sideColumn(slotIndex)
                            KeyCell(
                                // 右侧格子同样走配置，不能直接用 FunctionColumn 的静态键
                                spec = slots.toSpec(slotId),
                                state = state,
                                modifierLocks = modifierLocks,
                                altTextSize = altTextSize,
                                longPressMs = longPressMs,
                                sink = sink,
                                onOpenSettings = onOpenSettings,
                                modifier = Modifier.weight(spec.weight).fillMaxHeight(),
                                slotId = slotId,
                                editing = editing,
                                onSlotClick = onSlotClick,
                                onDirectionEdit = onDirectionEdit,
                                onEmptyDirection = onEmptyDirection,
                            )
                            slotIndex++
                        }
                    }
                }
            }
        }
    }
}

/** 横向可滚动的补全条，从左到右排列 */
@Composable
private fun SuggestionBar(
    items: List<String>,
    onPick: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEach { label ->
            Box(
                modifier = Modifier
                    .padding(end = 6.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(UiSurface)
                    .border(1.dp, UiBorder, RoundedCornerShape(9.dp))
                    .clickable { onPick(label) }
                    .padding(horizontal = 14.dp, vertical = 7.dp),
            ) {
                Text(
                    text = label,
                    color = UiText,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                )
            }
        }
    }
}
