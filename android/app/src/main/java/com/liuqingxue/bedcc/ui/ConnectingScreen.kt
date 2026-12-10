package com.liuqingxue.bedcc.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.liuqingxue.bedcc.R

/**
 * 自动连接进行中的过渡页。
 *
 * 它的存在是为了让「启动」到「连上」之间不闪一下欢迎页：
 * 先停在这里，连上就进控制页，失败就静默退回欢迎页。
 */
@Composable
fun ConnectingScreen() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(UiBgTop, UiBgBottom))),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "BedCC",
                color = UiText,
                fontSize = 32.sp,
                fontWeight = FontWeight.ExtraBold,
            )
            Spacer(Modifier.height(28.dp))
            CircularProgressIndicator(color = UiAccent, strokeWidth = 3.dp)
            Spacer(Modifier.height(18.dp))
            Text(
                text = stringResource(R.string.connecting),
                color = UiTextDim,
                fontSize = 13.sp,
            )
        }
    }
}
