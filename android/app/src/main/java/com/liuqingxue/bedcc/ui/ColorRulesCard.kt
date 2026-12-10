package com.liuqingxue.bedcc.ui
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
/** 规则可选的颜色，点一下就在这些里面轮换 */
private val RulePalette = listOf(
    0xFF3B82F6, // 蓝
    0xFF10B981, // 绿
    0xFFF59E0B, // 橙
    0xFFEF4444, // 红
    0xFF8B5CF6, // 紫
    0xFFEC4899, // 粉
    0xFF06B6D4, // 青
    0xFF94A3B8, // 灰
)
/**
 * 修饰键颜色规则。
 *
 * 键面不再写修饰键文字，改由颜色表达。规则是用户自己加的列表：
 * 没有规则就不上色，命中哪条就用哪条的颜色，顺序即优先级。
 *
 * 每条规则的修饰键可以逐个点选切换 —— 不需要单独的新增对话框，
 * 点「+ 添加规则」先给一条空的（无修饰键），再点需要的键即可。
 */
@Composable
internal fun ColorRulesCard(
    rules: ColorRuleSet,
    onChange: (ColorRuleSet) -> Unit,
) {
    SettingsCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text("修饰键颜色", color = UiText, fontSize = 13.sp)
                SettingsHint("副键的修饰键用颜色区分。点色块换色，不添加规则则不上色")
            }
            Spacer(Modifier.width(10.dp))
            AddRuleButton {
                // 默认带 Ctrl，规则创建即有效；用户可以再改
                onChange(rules.plus(ColorRule(setOf("Control_L"), RulePalette.first())))
            }
        }
        if (rules.rules.isEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = "还没有规则。点「+」添加一条，再点修饰键调整要匹配的组合。",
                color = UiTextDim.copy(alpha = 0.7f),
                fontSize = 11.sp,
            )
        }
        rules.rules.forEachIndexed { index, rule ->
            Spacer(Modifier.height(8.dp))
            RuleRow(
                rule = rule,
                onToggleModifier = { key ->
                    val next = if (key in rule.modifiers) rule.modifiers - key
                    else rule.modifiers + key
                    // 至少留一个修饰键：空集合的规则没有意义，而且
                    // 「无修饰键」本身不该被上色
                    if (next.isNotEmpty()) {
                        onChange(rules.replacing(index, rule.copy(modifiers = next)))
                    }
                },
                onCycleColor = {
                    // 用原始 Long 比较：Color.value 是 Compose 内部打包后的值，
                    // 和传进去的 0xFF... 不相等，拿它做 indexOf 永远返回 -1
                    val current = RulePalette.indexOf(rule.color)
                    val nextIndex = ((current + 1).coerceAtLeast(0)) % RulePalette.size
                    onChange(rules.replacing(index, rule.copy(color = RulePalette[nextIndex])))
                },
                onRemove = { onChange(rules.removing(index)) },
            )
        }
    }
}
@Composable
private fun RuleRow(
    rule: ColorRule,
    onToggleModifier: (String) -> Unit,
    onCycleColor: () -> Unit,
    onRemove: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        AllModifiers.forEach { key ->
            ModifierChip(
                label = modifierDisplayName(key),
                selected = key in rule.modifiers,
                onClick = { onToggleModifier(key) },
            )
            Spacer(Modifier.width(4.dp))
        }
        Spacer(Modifier.weight(1f))
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color(rule.color))
                .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(8.dp))
                .clickable(onClick = onCycleColor),
        )
        Spacer(Modifier.width(8.dp))
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(UiSurface)
                .border(1.dp, UiBorder, RoundedCornerShape(8.dp))
                .clickable(onClick = onRemove),
            contentAlignment = Alignment.Center,
        ) {
            Text("×", color = UiTextDim, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }
    }
}
@Composable
private fun ModifierChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(7.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(if (selected) UiAccent.copy(alpha = 0.75f) else UiSurface)
            .border(1.dp, if (selected) UiAccent else UiBorder, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Text(
            text = label,
            color = UiText,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
        )
    }
}
@Composable
private fun AddRuleButton(onClick: () -> Unit) {
    val shape = RoundedCornerShape(9.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(UiAccent.copy(alpha = 0.8f))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text("+", color = UiText, fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}
