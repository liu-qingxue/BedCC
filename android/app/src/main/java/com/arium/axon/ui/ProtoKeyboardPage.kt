package com.arium.axon.ui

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
fun ProtoKeyboardPage(
    state: ProtoKeyboardState,
    modifierLocks: ModifierLockConfig,
    altTextSize: Float,
    longPressMs: Float,
    suggestionsEnabled: Boolean,
    keepKeySize: Boolean,
    sink: ProtoSink,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val hasBottomArea = suggestionsEnabled || keepKeySize

    Column(modifier = modifier.fillMaxSize()) {
        // ---- 键盘主体 ----
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(
                    start = 8.dp,
                    end = 8.dp,
                    top = 4.dp,
                    bottom = if (hasBottomArea) 2.dp else 8.dp,
                ),
        ) {
            Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                KeyboardRows.forEach { (specs, rowWeight) ->
                    Row(modifier = Modifier.fillMaxWidth().weight(rowWeight)) {
                        specs.forEach { spec ->
                            KeyCell(spec, state, modifierLocks, altTextSize, longPressMs, sink, onOpenSettings)
                        }
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            Column(modifier = Modifier.width(122.dp).fillMaxHeight()) {
                FunctionColumn.forEach { row ->
                    Row(modifier = Modifier.fillMaxWidth().weight(1f)) {
                        row.forEach { spec ->
                            KeyCell(spec, state, modifierLocks, altTextSize, longPressMs, sink, onOpenSettings)
                        }
                    }
                }
            }
        }

        // ---- 底部补全区 ----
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
                    .padding(start = 8.dp, end = 8.dp, bottom = 8.dp),
            )
            keepKeySize -> Spacer(Modifier.height(SuggestionBarHeight + 8.dp).fillMaxWidth())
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
                    .background(ProtoSurface)
                    .border(1.dp, ProtoBorder, RoundedCornerShape(9.dp))
                    .clickable { onPick(label) }
                    .padding(horizontal = 14.dp, vertical = 7.dp),
            ) {
                Text(
                    text = label,
                    color = ProtoText,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                )
            }
        }
    }
}
