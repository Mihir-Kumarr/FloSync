package com.flosync.smarthome.ui.dashboard

import android.os.Build
import android.widget.Toast
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.flosync.smarthome.ui.theme.BlueGlow
import com.flosync.smarthome.ui.theme.CyanGlow
import com.flosync.smarthome.ui.theme.FloSyncTheme
import com.flosync.smarthome.ui.theme.IndigoGlow
import kotlin.math.*

@Composable
fun DashboardScreen(
    dashboardViewModel: DashboardViewModel = viewModel(),
    onNavigateToSettings: () -> Unit
) {
    val uiState by dashboardViewModel.uiState.collectAsState()

    if (uiState.isWifiSheetVisible) {
        WifiBottomSheet(
            networks = uiState.wifiNetworks,
            isScanning = uiState.isScanningWifi,
            onDismiss = { dashboardViewModel.onEvent(DashboardEvent.ToggleWifiSheet) },
            onScan = { dashboardViewModel.onEvent(DashboardEvent.ScanForWifiNetworks) },
            onConnect = { ssid, pass ->
                dashboardViewModel.onEvent(DashboardEvent.SubmitWifiCredentials(ssid, pass))
            }
        )
    }

    Box(modifier = Modifier.fillMaxSize()) {
        PremiumBackgroundGradient()
        AmbientLightingOrbs()

        if (uiState.isSonarPaired) {
            ModernFluidDashboard(uiState = uiState, onEvent = dashboardViewModel::onEvent)
        } else {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                PremiumPairPrompt(onNavigateToSettings = onNavigateToSettings)
            }
        }
    }
}

@Composable
fun ModernFluidDashboard(uiState: DashboardUiState, onEvent: (DashboardEvent) -> Unit) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            PremiumStatusHeader(uiState = uiState)
        }

        item {
            PremiumFluidGauge(
                progress = uiState.waterLevel,
                tankCapacity = uiState.tankCapacity, // Pass capacity
                isMotorOn = uiState.isMotorOn,
                sonarStatus = uiState.sonarStatus,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(300.dp)
            )
        }

        item {
            PremiumStatsRow(uiState = uiState)
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                PremiumStatCard(
                    title = "Hub Wi-Fi",
                    value = uiState.hubWifiSsid,
                    icon = Icons.Default.Wifi,
                    modifier = Modifier.weight(1f)
                )
                PremiumStatCard(
                    title = "System",
                    value = if (uiState.hubStatus == "Online" && uiState.sonarStatus == "Online") "Healthy" else "Check",
                    icon = Icons.Default.Info,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item {
            PremiumControlPanel(
                isMotorOn = uiState.isMotorOn,
                isAutoMode = uiState.isAutoMode,
                hubStatus = uiState.hubStatus,
                onEvent = onEvent
            )
        }
    }
}

@Composable
fun PremiumFluidGauge(
    progress: Int,
    tankCapacity: Int, // New parameter
    isMotorOn: Boolean,
    sonarStatus: String,
    modifier: Modifier = Modifier
) {
    val isSonarOnline = sonarStatus.lowercase() == "online"

    // --- NEW: Calculate Volume ---
    val currentVolume = (progress / 100f) * tankCapacity
    val volumeText = "${currentVolume.toInt()} / $tankCapacity L"

    val animatedProgress = remember { Animatable(0f) }
    val infiniteTransition = rememberInfiniteTransition(label = "fluid_animation")
    val waveOffset by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 2f * PI.toFloat(),
        animationSpec = infiniteRepeatable(tween(if (isMotorOn) 2000 else 4000, easing = LinearEasing), RepeatMode.Restart),
        label = "wave_offset"
    )

    LaunchedEffect(progress) {
        animatedProgress.animateTo(
            targetValue = progress / 100f,
            animationSpec = tween(durationMillis = 1500, easing = LinearEasing)
        )
    }

    val surfaceColor = MaterialTheme.colorScheme.surface
    val onSurfaceColor = MaterialTheme.colorScheme.onSurface
    val animatedGlowColor by animateColorAsState(
        targetValue = if (isMotorOn) BlueGlow else CyanGlow.copy(alpha = 0.3f),
        animationSpec = tween(durationMillis = 500),
        label = "glowAnimation"
    )

    PremiumGlassCard(
        modifier = modifier,
        glowColor = animatedGlowColor
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val radius = size.minDimension * 0.4f
                val center = this.size.center
                drawCircle(
                    color = surfaceColor.copy(alpha = 0.1f),
                    radius = radius,
                    center = center,
                    style = Stroke(width = 3.dp.toPx())
                )
                val sweepAngle = 360f * animatedProgress.value
                drawArc(
                    brush = if (isSonarOnline) Brush.sweepGradient(colors = listOf(CyanGlow, BlueGlow, IndigoGlow, CyanGlow)) else Brush.horizontalGradient(listOf(Color.Gray.copy(alpha = 0.3f), Color.Gray.copy(alpha = 0.3f))),
                    startAngle = -90f,
                    sweepAngle = sweepAngle,
                    useCenter = false,
                    topLeft = Offset(center.x - radius, center.y - radius),
                    size = androidx.compose.ui.geometry.Size(radius * 2, radius * 2),
                    style = Stroke(width = 8.dp.toPx(), cap = StrokeCap.Round)
                )
                val fluidRadius = radius * 0.8f
                val fluidPath = Path().apply {
                    addOval(androidx.compose.ui.geometry.Rect(center.x - fluidRadius, center.y - fluidRadius, center.x + fluidRadius, center.y + fluidRadius))
                }
                clipPath(fluidPath) {
                    val waveHeight = size.height * (1 - animatedProgress.value)
                    val wavePath = Path()
                    wavePath.moveTo(center.x - fluidRadius, size.height)
                    wavePath.lineTo(center.x - fluidRadius, waveHeight)
                    for (x in 0..(fluidRadius * 2).toInt()) {
                        val xPos = center.x - fluidRadius + x
                        val waveAmplitude = if (isMotorOn) 15f else 8f
                        val frequency = if (isMotorOn) 0.02f else 0.015f
                        val yOffset = sin((x * frequency) + waveOffset) * waveAmplitude
                        wavePath.lineTo(xPos, waveHeight + yOffset)
                    }
                    wavePath.lineTo(center.x + fluidRadius, size.height)
                    wavePath.close()

                    if (isSonarOnline) {
                        drawPath(
                            path = wavePath,
                            brush = Brush.verticalGradient(colors = listOf(BlueGlow.copy(alpha = 0.8f), CyanGlow.copy(alpha = 0.9f)))
                        )
                    } else {
                        drawPath(
                            path = wavePath,
                            color = Color.Gray.copy(alpha = 0.5f)
                        )
                    }
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = if (isSonarOnline) "$progress%" else "--%",
                    style = MaterialTheme.typography.displayLarge.copy(fontWeight = FontWeight.Black, fontSize = 48.sp, letterSpacing = 2.sp),
                    color = if (isSonarOnline) onSurfaceColor else Color.Gray.copy(alpha = 0.7f)
                )
                Text(
                    text = "Water Level",
                    style = MaterialTheme.typography.labelLarge,
                    color = onSurfaceColor.copy(alpha = 0.7f)
                )

                // --- NEW: Display calculated volume ---
                if (isSonarOnline) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = volumeText,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                if (!isSonarOnline) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Sonar Offline",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.Gray
                    )
                }

                AnimatedVisibility(
                    visible = isMotorOn,
                    enter = fadeIn(animationSpec = tween(500)),
                    exit = fadeOut(animationSpec = tween(500))
                ) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color.Black.copy(alpha = 0.3f))
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(modifier = Modifier.size(8.dp).background(Color(0xFF65F552), CircleShape))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "ACTIVE",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 1.sp),
                                color = Color(0xFF65F552)
                            )
                        }
                    }
                }
            }
        }
    }
}

// ... (Rest of the file is the same as before)
@Composable
fun PremiumBackgroundGradient() {
    val isDark = isSystemInDarkTheme()
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                brush = if (isDark) {
                    Brush.verticalGradient(
                        colors = listOf(Color(0xFF0A0A0F), Color(0xFF151520), Color(0xFF1A1A2E))
                    )
                } else {
                    Brush.verticalGradient(
                        colors = listOf(Color(0xFFF8FAFC), Color(0xFFF1F5F9), Color(0xFFE2E8F0))
                    )
                }
            )
    )
}

@Composable
fun AmbientLightingOrbs() {
    val infiniteTransition = rememberInfiniteTransition(label = "ambient_orbs")
    repeat(3) { index ->
        val offsetX by infiniteTransition.animateFloat(
            initialValue = 0.2f + (index * 0.3f),
            targetValue = 0.8f - (index * 0.2f),
            animationSpec = infiniteRepeatable(tween(8000 + (index * 2000), easing = LinearEasing), RepeatMode.Reverse),
            label = "orb_x_$index"
        )
        val offsetY by infiniteTransition.animateFloat(
            initialValue = 0.1f + (index * 0.2f),
            targetValue = 0.9f - (index * 0.1f),
            animationSpec = infiniteRepeatable(tween(10000 + (index * 1500), easing = LinearEasing), RepeatMode.Reverse),
            label = "orb_y_$index"
        )
        val colors = listOf(BlueGlow, CyanGlow, IndigoGlow)
        Canvas(modifier = Modifier.fillMaxSize()) {
            val orbSize = size.width * 0.4f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(colors[index].copy(alpha = 0.1f), Color.Transparent),
                    radius = orbSize
                ),
                radius = orbSize,
                center = Offset(x = size.width * offsetX, y = size.height * offsetY)
            )
        }
    }
}

@Composable
fun PremiumStatusHeader(uiState: DashboardUiState) {
    PremiumGlassCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "Smart Pump",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "System Control",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                PremiumStatusDot(status = uiState.hubStatus, label = "Hub")
                PremiumStatusDot(status = uiState.sonarStatus, label = "Sonar")
            }
        }
    }
}

@Composable
fun PremiumStatusDot(status: String, label: String) {
    val isOnline = status.lowercase() == "online"
    val statusColor = if (isOnline) Color(0xFF10B981) else Color(0xFFEF4444)
    val pulseAnimation = rememberInfiniteTransition(label = "pulse")
    val scale by pulseAnimation.animateFloat(
        initialValue = 1f,
        targetValue = if (isOnline) 1.2f else 1f,
        animationSpec = infiniteRepeatable(tween(2000, easing = LinearEasing), RepeatMode.Reverse),
        label = "pulse_scale"
    )
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(12.dp)
                .scale(scale)
                .background(brush = Brush.radialGradient(colors = listOf(statusColor, statusColor.copy(alpha = 0.3f))), shape = CircleShape)
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
        )
    }
}

@Composable
fun PremiumStatsRow(uiState: DashboardUiState) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        PremiumStatCard(
            title = "Last Run",
            value = formatDuration(uiState.lastRunDuration),
            icon = Icons.Default.Timer,
            modifier = Modifier.weight(1f)
        )
        PremiumStatCard(
            title = "Status",
            value = if (uiState.isMotorOn) "Running" else "Idle",
            icon = if (uiState.isMotorOn) Icons.Default.PlayArrow else Icons.Default.Pause,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
fun PremiumStatCard(
    title: String,
    value: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier = Modifier
) {
    PremiumGlassCard(modifier = modifier) {
        Column(
            modifier = Modifier
                .padding(12.dp)
                .fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = BlueGlow,
                modifier = Modifier.size(24.dp)
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
            )
        }
    }
}

@Composable
fun PremiumControlPanel(
    isMotorOn: Boolean,
    isAutoMode: Boolean,
    hubStatus: String,
    onEvent: (DashboardEvent) -> Unit
) {
    val isHubOnline = hubStatus.lowercase() == "online"
    val context = LocalContext.current

    PremiumGlassCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            PremiumIconButton(icon = Icons.Default.Schedule, contentDescription = "Schedule", onClick = { /* TODO */ })
            PremiumIconButton(
                icon = Icons.Default.AutoMode,
                contentDescription = "Auto-Mode",
                isToggled = isAutoMode,
                onClick = { onEvent(DashboardEvent.SetAutoMode(!isAutoMode)) }
            )
            PremiumPowerButton(
                isMotorOn = isMotorOn,
                enabled = isHubOnline,
                onClick = {
                    if (isHubOnline) {
                        onEvent(DashboardEvent.ToggleMotorState)
                    } else {
                        Toast.makeText(context, "Hub is offline.", Toast.LENGTH_SHORT).show()
                    }
                }
            )
            PremiumIconButton(icon = Icons.Default.Wifi, contentDescription = "Wi-Fi", onClick = { onEvent(DashboardEvent.ToggleWifiSheet) })
            PremiumIconButton(icon = Icons.Default.Refresh, contentDescription = "Reset", onClick = { onEvent(DashboardEvent.ResetDevice) })
        }
    }
}

@Composable
fun PremiumPowerButton(
    isMotorOn: Boolean,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val scale by animateFloatAsState(
        targetValue = if (isMotorOn) 1.1f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "power_button_scale"
    )
    val buttonColor by animateColorAsState(
        targetValue = if (isMotorOn) Color(0xFFEF4444) else Color(0xFF10B981),
        animationSpec = tween(300),
        label = "power_button_color"
    )
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier
            .size(72.dp)
            .scale(scale),
        shape = CircleShape,
        colors = ButtonDefaults.buttonColors(
            containerColor = buttonColor,
            disabledContainerColor = Color.Gray.copy(alpha = 0.5f)
        ),
        elevation = ButtonDefaults.buttonElevation(defaultElevation = 8.dp, pressedElevation = 2.dp)
    ) {
        Icon(
            Icons.Default.PowerSettingsNew,
            contentDescription = "Power",
            modifier = Modifier.size(32.dp),
            tint = Color.White
        )
    }
}

@Composable
fun PremiumIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    isToggled: Boolean = false,
    enabled: Boolean = true
) {
    val scale by animateFloatAsState(
        targetValue = if (isToggled) 1.1f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "icon_button_scale"
    )
    val tint = if (enabled) {
        if (isToggled) BlueGlow else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f)
    } else {
        Color.Gray.copy(alpha = 0.5f)
    }

    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier
            .size(56.dp)
            .scale(scale)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(24.dp)
        )
    }
}

@Composable
fun PremiumGlassCard(
    modifier: Modifier = Modifier,
    glowColor: Color = BlueGlow.copy(alpha = 0.1f),
    content: @Composable BoxScope.() -> Unit
) {
    val isDark = isSystemInDarkTheme()
    Box(modifier = modifier) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    shadowElevation = if (isDark) 8.dp.toPx() else 12.dp.toPx()
                    shape = RoundedCornerShape(24.dp)
                    clip = true
                }
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    color = if (isDark) Color.White.copy(alpha = 0.05f) else Color.White.copy(alpha = 0.7f),
                    shape = RoundedCornerShape(24.dp)
                )
                .border(
                    width = 1.dp,
                    color = if (isDark) Color.White.copy(alpha = 0.1f) else Color.White.copy(alpha = 0.5f),
                    shape = RoundedCornerShape(24.dp)
                ),
            content = content
        )
    }
}

@Composable
fun PremiumPairPrompt(onNavigateToSettings: () -> Unit) {
    PremiumGlassCard(
        modifier = Modifier
            .fillMaxWidth(0.85f)
            .aspectRatio(1f)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(80.dp)
                    .background(brush = Brush.radialGradient(colors = listOf(BlueGlow.copy(alpha = 0.2f), Color.Transparent)), shape = CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Default.Sensors,
                    contentDescription = "Sonar",
                    modifier = Modifier.size(40.dp),
                    tint = BlueGlow
                )
            }
            Spacer(modifier = Modifier.height(24.dp))
            Text(
                "Sonar Not Connected",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                "Connect your sonar device to monitor water levels and enable smart automation.",
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
            )
            Spacer(modifier = Modifier.height(24.dp))
            Button(
                onClick = onNavigateToSettings,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = BlueGlow)
            ) {
                Text(
                    "Connect Device",
                    modifier = Modifier.padding(vertical = 4.dp),
                    color = Color.White,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                )
            }
        }
    }
}

fun formatDuration(totalSeconds: Long): String {
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return String.format("%02dm %02ds", minutes, seconds)
}

@Preview(showBackground = true, device = "spec:width=411dp,height=891dp")
@Composable
fun DashboardScreenPreview() {
    FloSyncTheme(darkTheme = true) {
        DashboardScreen(onNavigateToSettings = {})
    }
}