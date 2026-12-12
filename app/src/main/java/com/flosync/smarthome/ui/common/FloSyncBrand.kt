package com.flosync.smarthome.ui.common

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flosync.smarthome.R
import com.flosync.smarthome.ui.theme.DisplayFontFamily

private val LogoTextGradient = listOf(
    Color(0xFF20C9DF),
    Color(0xFF2394E8),
    Color(0xFF1458D4)
)

/**
 * FloSync graphic emblem matching the exact Android package launcher icon.
 */
@Composable
fun FloSyncLogoMark(
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    cornerRadius: Dp = size * 0.24f
) {
    Image(
        painter = painterResource(id = R.drawable.flosync_app_logo),
        contentDescription = "FloSync Logo",
        contentScale = ContentScale.Crop,
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(cornerRadius))
    )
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
