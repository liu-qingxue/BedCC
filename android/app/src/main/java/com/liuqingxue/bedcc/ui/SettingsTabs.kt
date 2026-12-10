package com.liuqingxue.bedcc.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 设置页的左侧分类。
 *
 * 设置项一多，一屏铺开就找不着东西。按用途分组，左侧只放分类名，
 * 右侧显示选中分类的详情 —— 和在编辑里翻页的节奏一致。
 */
internal enum class SettingsTab(val label: String) {
    Control("操作"),
    Keyboard("键盘"),
    Appearance("外观"),
    Connection("连接"),
    About("其它"),
}

/** 左侧分类列表 */
@Composable
internal fun SettingsTabRail(
    current: SettingsTab,
    onSelect: (SettingsTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        SettingsTab.entries.forEach { tab ->
            val selected = tab == current
            val shape = RoundedCornerShape(10.dp)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 2.dp)
                    .clip(shape)
                    .background(if (selected) UiAccent.copy(alpha = 0.16f) else UiPlate)
                    .border(
                        1.dp,
                        if (selected) UiAccent.copy(alpha = 0.5f) else UiBorder,
                        shape,
                    )
                    .clickable { onSelect(tab) }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(
                    text = tab.label,
                    color = if (selected) UiText else UiTextDim,
                    fontSize = 13.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                )
            }
        }
    }
}

/** 分类之间的分隔，保持和卡片间距一致 */
@Composable
internal fun TabGap() {
    Box(modifier = Modifier.height(10.dp).width(0.dp))
}
