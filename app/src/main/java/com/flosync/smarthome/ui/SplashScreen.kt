package com.flosync.smarthome.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.flosync.smarthome.ui.dashboard.PremiumBackgroundGradient
import com.flosync.smarthome.ui.theme.BlueGlow
import com.flosync.smarthome.ui.theme.CyanGlow

@Composable
fun SplashScreen(isLoading: Boolean, onLoadingComplete: () -> Unit) {
    val alpha = remember { Animatable(0f) }
    val scale = remember { Animatable(0.8f) }

    // This effect runs whenever the `isLoading` state changes.
    LaunchedEffect(key1 = isLoading) {
        // Animate the logo's appearance
        alpha.animateTo(1f, animationSpec = tween(1000))
        scale.animateTo(1f, animationSpec = tween(1000))

        // If loading is finished, trigger the navigation.
        if (!isLoading) {
            onLoadingComplete()
        }
    }

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        PremiumBackgroundGradient()
        Text(
            modifier = Modifier
                .alpha(alpha.value)
                .graphicsLayer {
                    scaleX = scale.value
                    scaleY = scale.value
                },
            text = "FloSync",
            style = TextStyle(
                brush = Brush.linearGradient(colors = listOf(CyanGlow, BlueGlow)),
                fontSize = 60.sp,
                fontWeight = FontWeight.Bold
            )
        )
    }
}
