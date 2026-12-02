package com.flosync.smarthome.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.flosync.smarthome.ui.theme.BlueGlow
import com.flosync.smarthome.ui.theme.CyanGlow

@Composable
fun AppBackground(content: @Composable () -> Unit) {
    val backgroundColor = MaterialTheme.colorScheme.background
    val gradientColor = if (isSystemInDarkTheme()) CyanGlow else BlueGlow

    val gradientBrush = Brush.radialGradient(
        colors = listOf(gradientColor.copy(alpha = 0.1f), Color.Transparent),
        center = Offset(0f, 0f),
        radius = 800f
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(backgroundColor)
            .drawBehind {
                // Draw a subtle geometric pattern
                for (i in 0..size.width.toInt() step 100) {
                    drawLine(
                        color = Color.Gray.copy(alpha = 0.05f),
                        start = Offset(i.toFloat(), 0f),
                        end = Offset(i.toFloat(), size.height)
                    )
                }
                for (i in 0..size.height.toInt() step 100) {
                    drawLine(
                        color = Color.Gray.copy(alpha = 0.05f),
                        start = Offset(0f, i.toFloat()),
                        end = Offset(size.width, i.toFloat())
                    )
                }
            }
            .background(brush = gradientBrush)
    ) {
        content()
    }
}
