package com.flosync.smarthome.ui.dashboard

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flosync.smarthome.R
import com.flosync.smarthome.ui.theme.LocalFloSyncColors
import kotlin.math.PI
import kotlin.math.sin

@Composable
fun FluidTankGaugeCard(
    progress: Int,
    tankCapacity: Int,
    isMotorOn: Boolean,
    sensorStatus: String,
    isHubOnline: Boolean = true,
    dryRunEnabled: Boolean = true,
    dryRunState: String = "IDLE",
    estimatedMinutesToFull: Int? = null,
    modifier: Modifier = Modifier
) {
    val isPastLevel = !isHubOnline
    val isSensorOnline = isHubOnline && sensorStatus.equals("online", ignoreCase = true)
    val isSensorFault = isHubOnline && sensorStatus.equals("fault", ignoreCase = true)
    val isLivePumping = isHubOnline && isMotorOn
    val clampedPercent = progress.coerceIn(0, 100)
    val currentVolume = ((clampedPercent / 100f) * tankCapacity).toInt()
    val volumeText = "$currentVolume / $tankCapacity L"

    val semanticColors = LocalFloSyncColors.current
    val colorScheme = MaterialTheme.colorScheme

    val animatedProgress = remember { Animatable(0f) }
    LaunchedEffect(clampedPercent, isSensorOnline, isPastLevel) {
        animatedProgress.animateTo(
            targetValue = if (isSensorOnline || isPastLevel) clampedPercent / 100f else 0f,
            animationSpec = spring(
                dampingRatio = 0.72f,
                stiffness = Spring.StiffnessLow
            )
        )
    }

    val infiniteTransition = rememberInfiniteTransition(label = "tank_wave_transition")
    val wavePhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (isLivePumping) 1900 else 4200,
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "wave_phase"
    )
    val bubblePhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "bubble_phase"
    )

    val borderColor by animateColorAsState(
        targetValue = when {
            isPastLevel -> colorScheme.outlineVariant.copy(alpha = 0.45f)
            isSensorFault || dryRunState.equals("FAULT", ignoreCase = true) ->
                colorScheme.error.copy(alpha = 0.6f)
            isLivePumping -> colorScheme.primary.copy(alpha = 0.55f)
            else -> colorScheme.outlineVariant.copy(alpha = 0.45f)
        },
        animationSpec = tween(400),
        label = "gauge_card_border"
    )

    val levelTag = when {
        isPastLevel -> "Past Level"
        isSensorFault -> "Sensor Fault"
        !isSensorOnline -> "Offline"
        clampedPercent >= 85 -> "Full"
        clampedPercent <= 20 -> "Low"
        else -> "Optimal"
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("fluid_tank_gauge_card"),
        shape = RoundedCornerShape(28.dp),
        color = colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, borderColor),
        tonalElevation = 1.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                if (isPastLevel) colorScheme.surfaceContainerHighest
                                else colorScheme.primaryContainer
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.WaterDrop,
                            contentDescription = null,
                            tint = if (isPastLevel) colorScheme.onSurfaceVariant else colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Column {
                        Text(
                            text = if (isPastLevel) "Past Water Level" else stringResource(R.string.dashboard_water_level),
                            style = MaterialTheme.typography.titleSmall,
                            color = colorScheme.onSurface
                        )
                        Text(
                            text = when {
                                isPastLevel -> "Last recorded • $volumeText"
                                isSensorOnline -> volumeText
                                isSensorFault -> "Wired Sonar Fault"
                                else -> "Sensor Offline"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = colorScheme.onSurfaceVariant
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(50),
                    color = when {
                        isPastLevel -> colorScheme.surfaceContainerHighest
                        isSensorFault -> semanticColors.offlineContainer
                        !isSensorOnline -> colorScheme.surfaceContainerHighest
                        clampedPercent <= 20 -> semanticColors.offlineContainer
                        else -> colorScheme.secondaryContainer
                    }
                ) {
                    Text(
                        text = levelTag,
                        style = MaterialTheme.typography.labelMedium,
                        color = when {
                            isPastLevel -> colorScheme.onSurfaceVariant
                            isSensorFault -> semanticColors.onOfflineContainer
                            !isSensorOnline -> colorScheme.onSurfaceVariant
                            clampedPercent <= 20 -> semanticColors.onOfflineContainer
                            else -> colorScheme.onSecondaryContainer
                        },
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(236.dp),
                contentAlignment = Alignment.Center
            ) {
                val trackColor = colorScheme.surfaceContainerHighest
                val tankInnerBg = colorScheme.surfaceContainer
                val ringPrimary = if (isPastLevel) colorScheme.outline.copy(alpha = 0.55f) else colorScheme.primary
                val ringSecondary = if (isPastLevel) colorScheme.outlineVariant else semanticColors.waterWaveTop
                val waveTop = semanticColors.waterWaveTop
                val waveBottom = semanticColors.waterWaveBottom
                val waveBack = semanticColors.waterWaveBack
                val mutedPastTop = colorScheme.outline.copy(alpha = 0.36f)
                val mutedPastBottom = colorScheme.outline.copy(alpha = 0.52f)

                Canvas(modifier = Modifier.fillMaxSize()) {
                    val outerRadius = size.minDimension * 0.45f
                    val center = this.size.center
                    val ringStroke = 10.dp.toPx()

                    drawCircle(
                        color = trackColor,
                        radius = outerRadius,
                        center = center,
                        style = Stroke(width = ringStroke)
                    )

                    val sweepAngle = 360f * animatedProgress.value
                    if (sweepAngle > 0.5f) {
                        drawArc(
                            brush = Brush.sweepGradient(
                                colors = listOf(ringSecondary, ringPrimary, ringSecondary)
                            ),
                            startAngle = -90f,
                            sweepAngle = sweepAngle,
                            useCenter = false,
                            topLeft = Offset(center.x - outerRadius, center.y - outerRadius),
                            size = Size(outerRadius * 2f, outerRadius * 2f),
                            style = Stroke(width = ringStroke, cap = StrokeCap.Round)
                        )
                    }

                    val fluidRadius = outerRadius - ringStroke - 6.dp.toPx()
                    drawCircle(
                        color = tankInnerBg,
                        radius = fluidRadius,
                        center = center
                    )

                    val tankRect = Rect(
                        left = center.x - fluidRadius,
                        top = center.y - fluidRadius,
                        right = center.x + fluidRadius,
                        bottom = center.y + fluidRadius
                    )
                    val fluidClipPath = Path().apply { addOval(tankRect) }

                    clipPath(fluidClipPath) {
                        val tankBottom = center.y + fluidRadius
                        val tankTop = center.y - fluidRadius
                        val fillY = tankBottom - (animatedProgress.value * (tankBottom - tankTop))
                        val amplitude = when {
                            isPastLevel -> 1.5.dp.toPx()
                            isLivePumping -> 11.dp.toPx()
                            else -> 6.dp.toPx()
                        }
                        val effectivePhase = if (isPastLevel) 0f else wavePhase
                        val wavelength = (fluidRadius * 2f).coerceAtLeast(1f)
                        val startX = center.x - fluidRadius
                        val endX = center.x + fluidRadius
                        val stepPx = 4f

                        val backWavePath = Path().apply {
                            moveTo(startX, tankBottom)
                            var x = startX
                            while (x <= endX) {
                                val normalized = (x - startX) / wavelength
                                val y = fillY - 3.dp.toPx() +
                                    sin((normalized * 2.0 * PI * 1.15) - effectivePhase + 1.2).toFloat() * (amplitude * 0.85f)
                                lineTo(x, y)
                                x += stepPx
                            }
                            lineTo(endX, tankBottom)
                            close()
                        }

                        drawPath(
                            path = backWavePath,
                            color = when {
                                isSensorOnline -> waveBack.copy(alpha = 0.42f)
                                isPastLevel -> mutedPastTop.copy(alpha = 0.25f)
                                else -> Color.Gray.copy(alpha = 0.18f)
                            }
                        )

                        val frontWavePath = Path().apply {
                            moveTo(startX, tankBottom)
                            var x = startX
                            while (x <= endX) {
                                val normalized = (x - startX) / wavelength
                                val y = fillY +
                                    sin((normalized * 2.0 * PI * 1.35) + effectivePhase).toFloat() * amplitude
                                lineTo(x, y)
                                x += stepPx
                            }
                            lineTo(endX, tankBottom)
                            close()
                        }

                        when {
                            isSensorOnline -> {
                                drawPath(
                                    path = frontWavePath,
                                    brush = Brush.verticalGradient(
                                        colors = listOf(waveTop.copy(alpha = 0.88f), waveBottom.copy(alpha = 0.96f)),
                                        startY = fillY - amplitude,
                                        endY = tankBottom
                                    )
                                )

                                // Rising micro-bubbles when motor is actively pumping
                                if (isLivePumping && animatedProgress.value > 0.12f) {
                                    val waterHeight = (tankBottom - fillY).coerceAtLeast(1f)
                                    val bubbleSeeds = listOf(
                                        Triple(0.20f, 0.00f, 3.2f),
                                        Triple(0.38f, 0.31f, 2.4f),
                                        Triple(0.55f, 0.62f, 3.8f),
                                        Triple(0.72f, 0.18f, 2.6f),
                                        Triple(0.83f, 0.77f, 2.2f),
                                        Triple(0.46f, 0.48f, 2.8f)
                                    )
                                    bubbleSeeds.forEach { (xFrac, offset, radiusDp) ->
                                        val t = (bubblePhase + offset) % 1f
                                        val bx = startX + (wavelength * xFrac) +
                                            sin((t * 2.0 * PI) + offset * 6.0).toFloat() * 5.dp.toPx()
                                        val by = tankBottom - (t * waterHeight * 0.92f)
                                        val fadeAlpha = (1f - t).coerceIn(0.15f, 0.55f)
                                        if (by > fillY + 6.dp.toPx()) {
                                            drawCircle(
                                                color = Color.White.copy(alpha = fadeAlpha),
                                                radius = radiusDp.dp.toPx(),
                                                center = Offset(bx, by)
                                            )
                                        }
                                    }
                                }
                            }
                            isPastLevel -> {
                                drawPath(
                                    path = frontWavePath,
                                    brush = Brush.verticalGradient(
                                        colors = listOf(mutedPastTop, mutedPastBottom),
                                        startY = fillY - amplitude,
                                        endY = tankBottom
                                    )
                                )
                            }
                            else -> {
                                drawPath(
                                    path = frontWavePath,
                                    color = Color.Gray.copy(alpha = 0.25f)
                                )
                            }
                        }
                    }
                }

                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = colorScheme.surfaceContainerLowest.copy(alpha = 0.88f),
                    border = BorderStroke(1.dp, colorScheme.outlineVariant.copy(alpha = 0.35f))
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = if (isSensorOnline || isPastLevel) "$clampedPercent%" else "--%",
                            style = MaterialTheme.typography.displayMedium.copy(
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (-0.5).sp
                            ),
                            color = if (isSensorOnline) colorScheme.onSurface else colorScheme.onSurfaceVariant
                        )

                        when {
                            isPastLevel -> {
                                Text(
                                    text = volumeText,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = colorScheme.onSurfaceVariant
                                )
                                Surface(
                                    modifier = Modifier.padding(top = 6.dp),
                                    shape = RoundedCornerShape(50),
                                    color = colorScheme.surfaceContainerHighest
                                ) {
                                    Text(
                                        text = "PAST LEVEL • HUB OFFLINE",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontWeight = FontWeight.SemiBold,
                                            letterSpacing = 0.4.sp
                                        ),
                                        color = colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                                    )
                                }
                            }
                            isSensorOnline -> {
                                Text(
                                    text = volumeText,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = colorScheme.primary
                                )
                            }
                            else -> {
                                Text(
                                    text = if (isSensorFault) "Sensor Fault" else "Sensor Offline",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (isSensorFault) colorScheme.error else colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        AnimatedVisibility(
                            visible = isLivePumping,
                            enter = fadeIn(tween(300)) + scaleIn(tween(300)),
                            exit = fadeOut(tween(250)) + scaleOut(tween(250))
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Surface(
                                    modifier = Modifier.padding(top = 6.dp),
                                    shape = RoundedCornerShape(50),
                                    color = semanticColors.onlineContainer
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(7.dp)
                                                .clip(CircleShape)
                                                .background(semanticColors.online)
                                        )
                                        Text(
                                            text = stringResource(R.string.dashboard_pumping_active),
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontWeight = FontWeight.Bold,
                                                letterSpacing = 0.8.sp
                                            ),
                                            color = semanticColors.onOnlineContainer
                                        )
                                    }
                                }

                                if (isSensorOnline && estimatedMinutesToFull != null && estimatedMinutesToFull > 0) {
                                    Text(
                                        text = "Est. full in ~$estimatedMinutesToFull min",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colorScheme.primary,
                                        modifier = Modifier.testTag("tank_eta_label")
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (dryRunEnabled) {
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Shield,
                        contentDescription = null,
                        tint = if (!isPastLevel && dryRunState.equals("MONITORING", ignoreCase = true)) {
                            colorScheme.primary
                        } else {
                            colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = when {
                            isPastLevel -> "Hub offline — displaying last recorded level"
                            dryRunState.equals("MONITORING", ignoreCase = true) -> "Dry-run protection actively monitoring flow"
                            dryRunState.equals("COOLDOWN", ignoreCase = true) -> "Dry-run cooldown active — auto-retry scheduled"
                            dryRunState.equals("FAULT", ignoreCase = true) -> "Dry-run protection tripped — pump locked"
                            else -> "Dry-run protection armed"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (!isPastLevel && dryRunState.equals("FAULT", ignoreCase = true)) {
                            colorScheme.error
                        } else {
                            colorScheme.onSurfaceVariant
                        }
                    )
                }
            }
        }
    }
}
