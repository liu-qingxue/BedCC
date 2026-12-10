package com.liuqingxue.bedcc.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.sp
import com.liuqingxue.bedcc.R

/**
 * 退出确认对话框。仅在「返回键行为」设为「每次询问」时出现。
 * 默认行为可在设置页里改成固定动作，那样就不会再弹出。
 */
@Composable
internal fun ExitDialog(
    rememberChecked: Boolean,
    onRememberChange: (Boolean) -> Unit,
    onBackground: () -> Unit,
    onQuit: () -> Unit,
    onCancel: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.72f))
            .clickable(onClick = onCancel),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .width(460.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(UiSurface)
                .border(1.dp, UiBorder, RoundedCornerShape(18.dp))
                .clickable { /* 吞掉点击，避免穿透遮罩 */ }
                .padding(horizontal = 22.dp, vertical = 20.dp),
        ) {
            Text(
                text = stringResource(R.string.exit_title),
                color = UiText,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.exit_message),
                color = UiTextDim,
                fontSize = 12.sp,
            )
            Spacer(Modifier.height(18.dp))

            Row {
                DialogButton(
                    label = stringResource(R.string.exit_background),
                    primary = false,
                    modifier = Modifier.weight(1f),
                    onClick = onBackground,
                )
                Spacer(Modifier.width(10.dp))
                DialogButton(
                    label = stringResource(R.string.exit_quit),
                    primary = true,
                    modifier = Modifier.weight(1f),
                    onClick = onQuit,
                )
            }

            Spacer(Modifier.height(10.dp))

            // 记住本次选择：勾选后会把动作写进设置，下次不再询问
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onRememberChange(!rememberChecked) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(checked = rememberChecked, onCheckedChange = onRememberChange)
                Text(
                    text = stringResource(R.string.exit_remember),
                    color = UiTextDim,
                    fontSize = 12.sp,
                )
            }

            Spacer(Modifier.height(6.dp))
            Box(
                modifier = Modifier
                    .align(Alignment.End)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onCancel)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text(text = stringResource(R.string.action_cancel), color = UiTextDim, fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun DialogButton(
    label: String,
    primary: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(
                if (primary) {
                    Brush.horizontalGradient(listOf(UiAccent, UiAccent2))
                } else {
                    Brush.horizontalGradient(listOf(UiKeyModifier, UiKeyModifier))
                },
            )
            .clickable(onClick = onClick)
            .padding(vertical = 11.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = UiText,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}
