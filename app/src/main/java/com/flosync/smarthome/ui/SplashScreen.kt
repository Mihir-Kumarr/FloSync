package com.flosync.smarthome.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flosync.smarthome.R
import com.flosync.smarthome.ui.common.AppBackground
import com.flosync.smarthome.ui.common.FloSyncLogoMark
import com.flosync.smarthome.ui.common.FloSyncWordmark
import kotlinx.coroutines.launch

@Composable
fun SplashScreen(isLoading: Boolean, onLoadingComplete: () -> Unit) {
    val alpha = remember { Animatable(0f) }
    val scale = remember { Animatable(0.86f) }

    LaunchedEffect(key1 = isLoading) {
        val alphaJob = launch {
            alpha.animateTo(1f, animationSpec = tween(700, easing = FastOutSlowInEasing))
        }
        val scaleJob = launch {
            scale.animateTo(1f, animationSpec = tween(700, easing = FastOutSlowInEasing))
        }
        alphaJob.join()
        scaleJob.join()

        if (!isLoading) {
            onLoadingComplete()
        }
    }

    AppBackground {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .alpha(alpha.value)
                    .graphicsLayer {
                        scaleX = scale.value
                        scaleY = scale.value
                    }
            ) {
                FloSyncLogoMark(size = 88.dp)

                Spacer(modifier = Modifier.height(18.dp))

                FloSyncWordmark(fontSize = 48.sp)

                Spacer(modifier = Modifier.height(6.dp))

                Text(
                    text = stringResource(R.string.drawer_brand_tagline),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
