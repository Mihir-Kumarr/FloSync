package com.flosync.smarthome.ui.common

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flosync.smarthome.ui.theme.DisplayFontFamily

private val LogoBadgeGradient = listOf(
    Color(0xFF1CC5DC),
    Color(0xFF168BD2),
    Color(0xFF0752B8)
)

private val LogoTextGradient = listOf(
    Color(0xFF20C9DF),
    Color(0xFF2394E8),
    Color(0xFF1458D4)
)

/**
 * Original FloSync graphic emblem: rounded blue-cyan gradient badge with a
 * crisp white water drop and dual sonar wave arcs above it.
 */
@Composable
fun FloSyncLogoMark(
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    cornerRadius: Dp = size * 0.28f
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(cornerRadius))
            .background(
                brush = Brush.linearGradient(
                    colors = LogoBadgeGradient,
                    start = Offset(Float.POSITIVE_INFINITY, 0f),
                    end = Offset(0f, Float.POSITIVE_INFINITY)
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .padding(size * 0.14f)
        ) {
            val w = this.size.width
            val h = this.size.height
            val scaleX = w / 48f
            val scaleY = h / 48f
            val strokePx = (w * 0.068f).coerceAtLeast(1.8f)
            val strokeStyle = Stroke(
                width = strokePx,
                cap = StrokeCap.Round,
                join = StrokeJoin.Round
            )

            // Outer sonar wave arc: M12 14 Q24 3 36 14
            val outerWave = Path().apply {
                moveTo(12f * scaleX, 14f * scaleY)
                quadraticTo(24f * scaleX, 3.5f * scaleY, 36f * scaleX, 14f * scaleY)
            }
            drawPath(path = outerWave, color = Color.White, style = strokeStyle)

            // Inner sonar wave arc: M16.5 19 Q24 12 31.5 19
            val innerWave = Path().apply {
                moveTo(16.5f * scaleX, 19f * scaleY)
                quadraticTo(24f * scaleX, 12f * scaleY, 31.5f * scaleX, 19f * scaleY)
            }
            drawPath(path = innerWave, color = Color.White, style = strokeStyle)

            // Water droplet outline matching the FloSync launcher/web emblem
            val dropPath = Path().apply {
                moveTo(24f * scaleX, 20.5f * scaleY)
                cubicTo(
                    21f * scaleX, 26f * scaleY,
                    15f * scaleX, 31f * scaleY,
                    15f * scaleX, 36.2f * scaleY
                )
                cubicTo(
                    15f * scaleX, 41.4f * scaleY,
                    19.1f * scaleX, 45.2f * scaleY,
                    24f * scaleX, 45.2f * scaleY
                )
                cubicTo(
                    28.9f * scaleX, 45.2f * scaleY,
                    33f * scaleX, 41.4f * scaleY,
                    33f * scaleX, 36.2f * scaleY
                )
                cubicTo(
                    33f * scaleX, 31f * scaleY,
                    27f * scaleX, 26f * scaleY,
                    24f * scaleX, 20.5f * scaleY
                )
                close()
            }
            drawPath(path = dropPath, color = Color.White, style = strokeStyle)
        }
    }
}

/**
 * Original FloSync cyan-to-blue gradient text wordmark.
 */
@Composable
fun FloSyncWordmark(
    modifier: Modifier = Modifier,
    fontSize: TextUnit = 24.sp
) {
    Text(
        text = "FloSync",
        modifier = modifier,
        style = TextStyle(
            fontFamily = DisplayFontFamily,
            brush = Brush.linearGradient(colors = LogoTextGradient),
            fontWeight = FontWeight.ExtraBold,
            fontSize = fontSize,
            letterSpacing = (-0.4).sp
        )
    )
}

/**
 * Horizontal graphic emblem + gradient text lockup for Top Bar and Drawer Header.
 */
@Composable
fun FloSyncBrandLockup(
    modifier: Modifier = Modifier,
    iconSize: Dp = 32.dp,
    fontSize: TextUnit = 22.sp,
    spacing: Dp = 10.dp
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing)
    ) {
        FloSyncLogoMark(size = iconSize)
        FloSyncWordmark(fontSize = fontSize)
    }
}
