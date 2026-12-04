package com.flosync.smarthome.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.flosync.smarthome.ui.theme.LocalIsDarkTheme

@Composable
fun AppBackground(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val isDark = LocalIsDarkTheme.current
    val backgroundColor = MaterialTheme.colorScheme.background
    val primaryAccent = MaterialTheme.colorScheme.primary
    val tertiaryAccent = MaterialTheme.colorScheme.tertiary

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(backgroundColor)
            .drawBehind {
                val primaryAlpha = if (isDark) 0.10f else 0.08f
                val secondaryAlpha = if (isDark) 0.07f else 0.05f

                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(primaryAccent.copy(alpha = primaryAlpha), Color.Transparent),
                        center = Offset(size.width * 0.15f, size.height * 0.08f),
                        radius = size.maxDimension * 0.55f
                    ),
                    radius = size.maxDimension * 0.55f,
                    center = Offset(size.width * 0.15f, size.height * 0.08f)
                )

                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(tertiaryAccent.copy(alpha = secondaryAlpha), Color.Transparent),
                        center = Offset(size.width * 0.90f, size.height * 0.88f),
                        radius = size.maxDimension * 0.45f
                    ),
                    radius = size.maxDimension * 0.45f,
                    center = Offset(size.width * 0.90f, size.height * 0.88f)
                )
            }
    ) {
        content()
    }
}
