package com.flosync.smarthome.ui.dashboard

import android.os.Build
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoMode
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.WifiTethering
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.flosync.smarthome.R
import com.flosync.smarthome.alerts.FloSyncAlertNotifier
import com.flosync.smarthome.ui.schedule.formatTimerClock
import com.flosync.smarthome.ui.theme.FloSyncTheme
import com.flosync.smarthome.ui.theme.LocalFloSyncColors
import java.util.Locale

@Composable
fun DashboardScreen(
    dashboardViewModel: DashboardViewModel = viewModel(),
    onNavigateToSettings: () -> Unit,
    onNavigateToLocalControl: () -> Unit = {},
    onNavigateToAlerts: () -> Unit = {}
) {
    val uiState by dashboardViewModel.uiState.collectAsState()
    val haptic = LocalHapticFeedback.current
    var showResetConfirmDialog by remember { mutableStateOf(false) }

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

    if (showResetConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showResetConfirmDialog = false },
            icon = {
                Icon(
                    imageVector = Icons.Filled.Refresh,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error
                )
            },
            title = {
                Text(
                    text = stringResource(R.string.dashboard_reset_dialog_title),
                    style = MaterialTheme.typography.headlineSmall
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.dashboard_reset_dialog_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        showResetConfirmDialog = false
                        dashboardViewModel.onEvent(DashboardEvent.ResetDevice)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier.testTag("confirm_reset_hub_button")
                ) {
                    Text(stringResource(R.string.dashboard_reset_confirm))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showResetConfirmDialog = false },
                    modifier = Modifier.testTag("cancel_reset_hub_button")
                ) {
                    Text(stringResource(R.string.dashboard_cancel))
                }
            }
        )
    }

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        BentoDashboardContent(
            uiState = uiState,
            onEvent = dashboardViewModel::onEvent,
            onRequestReset = { showResetConfirmDialog = true },
            onOpenDiagnostics = onNavigateToSettings,
            onOpenLocalControl = onNavigateToLocalControl,
            onOpenAlerts = onNavigateToAlerts
        )
    }
}

@Composable
private fun BentoDashboardContent(
    uiState: DashboardUiState,
    onEvent: (DashboardEvent) -> Unit,
    onRequestReset: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onOpenLocalControl: () -> Unit = {},
    onOpenAlerts: () -> Unit = {}
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val isCooldown = uiState.dryRunState.equals("COOLDOWN", ignoreCase = true)
    val isFaultActive = uiState.fault || uiState.dryRunState.equals("FAULT", ignoreCase = true)
    val isHubOffline = uiState.hubStatus.equals("Offline", ignoreCase = true)
    val showAlertsPrompt = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        !FloSyncAlertNotifier.hasNotificationPermission(context)

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 600.dp),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Compact Connectivity Status Strip (Single-Hub + Wired Sensor)
        item {
            ConnectivityStatusStrip(
                ownerName = uiState.ownerName,
                hubStatus = uiState.hubStatus,
                sensorStatus = uiState.sensorStatus
            )
        }

        // 1b. Inline Offline Local AP Control CTA when Hub is Offline
        item {
            AnimatedVisibility(
                visible = isHubOffline,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .clickable(onClick = onOpenLocalControl)
                        .testTag("dashboard_offline_local_ap_banner"),
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.85f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.35f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.WifiTethering,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Hub Offline? Control Locally",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                            Text(
                                text = "Connect directly via Hub AP (192.168.4.1) without internet",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f)
                            )
                        }
                        FilledTonalButton(
                            onClick = onOpenLocalControl,
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("Open")
                        }
                    }
                }
            }
        }

        // 1c. Compact Notification Enable Banner on Android 13+ when not yet granted
        if (showAlertsPrompt) {
            item {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .clickable(onClick = onOpenAlerts)
                        .testTag("dashboard_enable_alerts_banner"),
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.NotificationsActive,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "Enable real-time tank, fault & pump alerts",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "Set Up",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        // 2. Animated Dry Run Cooldown / Fault Protection Alert Banner
        item {
            AnimatedVisibility(
                visible = isFaultActive || isCooldown,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                ProtectionAlertBanner(
                    isFault = isFaultActive,
                    isCooldown = isCooldown,
                    faultReason = uiState.faultReason,
                    cooldownRemainingSec = uiState.dryRunCooldownRemaining,
                    onClearFault = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onEvent(DashboardEvent.ClearFault)
                    }
                )
            }
        }

        // 2b. Active Countdown Motor Timer Banner
        item {
            AnimatedVisibility(
                visible = uiState.timerActive,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Timer,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Motor Timer Active",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = "Auto stops in ${formatTimerClock(uiState.timerRemainingSec)}",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        FilledTonalButton(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onEvent(DashboardEvent.CancelTimer)
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.testTag("dashboard_cancel_timer_button")
                        ) {
                            Text("Cancel")
                        }
                    }
                }
            }
        }

        // 2c. Automatic Firmware Update Available Banner (from /firmware_releases/latest)
        item {
            AnimatedVisibility(
                visible = uiState.isFirmwareUpdateAvailable,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .clickable(onClick = onOpenDiagnostics)
                        .testTag("dashboard_firmware_update_banner"),
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.85f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.SystemUpdate,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Firmware Update Available",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Text(
                                text = "${uiState.installedFirmwareVersion} → ${uiState.latestFirmwareVersion}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f)
                            )
                        }
                        FilledTonalButton(
                            onClick = onOpenDiagnostics,
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("Update")
                        }
                    }
                }
            }
        }

        // 3. Hero Fluid Tank Gauge Card
        item {
            FluidTankGaugeCard(
                progress = uiState.waterLevel,
                tankCapacity = uiState.tankCapacity,
                isMotorOn = uiState.isMotorOn,
                sensorStatus = if (isHubOffline) "Offline" else uiState.sensorStatus,
                isHubOnline = !isHubOffline,
                dryRunEnabled = uiState.dryRunEnabled,
                dryRunState = uiState.dryRunState,
                estimatedMinutesToFull = uiState.estimatedMinutesToFull
            )
        }

        // 4. Asymmetric Bento Row 1: Primary Pump Control + Last Run Telemetry
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                PumpPowerBentoCard(
                    isMotorOn = uiState.isMotorOn,
                    hubStatus = uiState.hubStatus,
                    isFaultLocked = isFaultActive,
                    onToggleMotor = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onEvent(DashboardEvent.ToggleMotorState)
                    },
                    modifier = Modifier
                        .weight(1.25f)
                        .fillMaxHeight()
                )
                LastRunBentoCard(
                    lastRunDuration = uiState.lastRunDuration,
                    isMotorOn = uiState.isMotorOn,
                    isAutoMode = uiState.isAutoMode,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
            }
        }

        // 5. Full-Width Automation Mode Toggle Tile
        item {
            AutoModeBentoCard(
                isAutoMode = uiState.isAutoMode,
                autoResumeRemainingMin = uiState.autoResumeRemainingMin,
                autoResumeMinutes = uiState.autoResumeMinutes,
                onToggleAutoMode = { enabled ->
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onEvent(DashboardEvent.SetAutoMode(enabled))
                }
            )
        }

        // 6. Bento Row 2: Hub Wi-Fi Shortcut + System Health & Reset
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                HubWifiBentoCard(
                    ssid = uiState.hubWifiSsid,
                    onClick = { onEvent(DashboardEvent.ToggleWifiSheet) },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
                SystemHealthBentoCard(
                    hubStatus = uiState.hubStatus,
                    sensorStatus = uiState.sensorStatus,
                    isFault = isFaultActive,
                    onOpenDiagnostics = onOpenDiagnostics,
                    onRequestReset = onRequestReset,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
            }
        }
    }
}

@Composable
private fun ProtectionAlertBanner(
    isFault: Boolean,
    isCooldown: Boolean,
    faultReason: String,
    cooldownRemainingSec: Int,
    onClearFault: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val containerColor = if (isFault) colorScheme.errorContainer else colorScheme.tertiaryContainer
    val contentColor = if (isFault) colorScheme.onErrorContainer else colorScheme.onTertiaryContainer

    val title = when {
        isFault && faultReason.equals("DRY_RUN", ignoreCase = true) ->
            "Dry Run Fault — Pump Locked"
        isFault && faultReason.equals("SENSOR", ignoreCase = true) ->
            "Wired Sonar Sensor Fault"
        isFault -> "System Protection Fault"
        isCooldown -> "Dry Run Detected — Retrying"
        else -> ""
    }

    val message = when {
        isFault && faultReason.equals("DRY_RUN", ignoreCase = true) ->
            "Water level did not rise even after the automatic retry. Check water supply, then clear the fault to resume."
        isFault && faultReason.equals("SENSOR", ignoreCase = true) ->
            "Ultrasonic sensor readings are out of range. Inspect sensor wiring on the Hub."
        isCooldown -> {
            val timeText = if (cooldownRemainingSec > 0) " in ${formatDuration(cooldownRemainingSec.toLong())}" else " soon"
            "Pump paused due to low water rise. Hub will automatically retry once$timeText."
        }
        else -> "Check Hub Diagnostics for more details."
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("dry_run_alert_banner"),
        shape = RoundedCornerShape(24.dp),
        color = containerColor,
        border = BorderStroke(1.dp, contentColor.copy(alpha = 0.2f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = if (isFault) Icons.Filled.ErrorOutline else Icons.Filled.HourglassTop,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(22.dp)
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = contentColor
                )
            }

            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = contentColor.copy(alpha = 0.9f)
            )

            Button(
                onClick = onClearFault,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isFault) colorScheme.error else colorScheme.tertiary,
                    contentColor = if (isFault) colorScheme.onError else colorScheme.onTertiary
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .height(40.dp)
                    .testTag("clear_fault_button")
            ) {
                Text(
                    text = if (isFault) "Clear Fault" else "Cancel Retry & Reset",
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    }
}

@Composable
private fun ConnectivityStatusStrip(
    ownerName: String,
    hubStatus: String,
    sensorStatus: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = if (ownerName.isNotBlank()) "Hello, ${ownerName.substringBefore(" ")}" else "Smart Pump Hub",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "Wired Single-Hub Telemetry",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatusPillChip(label = "Hub", status = hubStatus)
            StatusPillChip(label = "Sensor", status = sensorStatus)
        }
    }
}

@Composable
private fun StatusPillChip(label: String, status: String) {
    val isOnline = status.equals("online", ignoreCase = true)
    val semanticColors = LocalFloSyncColors.current

    val containerColor = if (isOnline) semanticColors.onlineContainer else semanticColors.offlineContainer
    val contentColor = if (isOnline) semanticColors.onOnlineContainer else semanticColors.onOfflineContainer
    val dotColor = if (isOnline) semanticColors.online else semanticColors.offline

    val pulseTransition = rememberInfiniteTransition(label = "status_dot_$label")
    val dotScale by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = if (isOnline) 1.25f else 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1600, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "dot_scale_$label"
    )

    Surface(
        shape = RoundedCornerShape(50),
        color = containerColor
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .scale(dotScale)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = contentColor,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun PumpPowerBentoCard(
    isMotorOn: Boolean,
    hubStatus: String,
    isFaultLocked: Boolean,
    onToggleMotor: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isHubOnline = hubStatus.equals("online", ignoreCase = true)
    val context = LocalContext.current
    val offlineToastText = stringResource(R.string.dashboard_hub_offline_toast)
    val colorScheme = MaterialTheme.colorScheme
    val semanticColors = LocalFloSyncColors.current

    val cardContainer by animateColorAsState(
        targetValue = when {
            isFaultLocked -> colorScheme.errorContainer
            !isHubOnline -> colorScheme.surfaceContainerHigh
            isMotorOn -> semanticColors.onlineContainer
            else -> colorScheme.primaryContainer
        },
        animationSpec = tween(300),
        label = "pump_card_bg"
    )

    val cardOnContainer by animateColorAsState(
        targetValue = when {
            isFaultLocked -> colorScheme.onErrorContainer
            !isHubOnline -> colorScheme.onSurfaceVariant
            isMotorOn -> semanticColors.onOnlineContainer
            else -> colorScheme.onPrimaryContainer
        },
        animationSpec = tween(300),
        label = "pump_card_fg"
    )

    val buttonColor by animateColorAsState(
        targetValue = when {
            !isHubOnline || isFaultLocked -> colorScheme.outline.copy(alpha = 0.45f)
            isMotorOn -> colorScheme.error
            else -> colorScheme.primary
        },
        animationSpec = tween(300),
        label = "pump_btn_color"
    )

    val buttonContentColor = when {
        !isHubOnline || isFaultLocked -> colorScheme.onSurfaceVariant
        isMotorOn -> colorScheme.onError
        else -> colorScheme.onPrimary
    }

    val buttonScale by animateFloatAsState(
        targetValue = if (isMotorOn) 1.03f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "pump_btn_scale"
    )

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(24.dp),
        color = cardContainer,
        tonalElevation = 1.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.dashboard_pump_control),
                    style = MaterialTheme.typography.titleSmall,
                    color = cardOnContainer
                )
                Icon(
                    imageVector = when {
                        isFaultLocked -> Icons.Filled.Warning
                        isMotorOn -> Icons.Filled.PlayArrow
                        else -> Icons.Filled.Pause
                    },
                    contentDescription = null,
                    tint = cardOnContainer,
                    modifier = Modifier.size(18.dp)
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = when {
                    isFaultLocked -> "Fault Locked"
                    !isHubOnline -> "Hub Offline"
                    isMotorOn -> "Running"
                    else -> "Standby"
                },
                style = MaterialTheme.typography.headlineSmall,
                color = cardOnContainer
            )

            Spacer(modifier = Modifier.height(14.dp))

            Button(
                onClick = {
                    when {
                        isFaultLocked -> Toast.makeText(
                            context,
                            "Clear the active fault above before starting the pump.",
                            Toast.LENGTH_SHORT
                        ).show()
                        isHubOnline -> onToggleMotor()
                        else -> Toast.makeText(context, offlineToastText, Toast.LENGTH_SHORT).show()
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .scale(buttonScale)
                    .testTag("pump_power_button"),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = buttonColor,
                    contentColor = buttonContentColor
                ),
                contentPadding = PaddingValues(horizontal = 12.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.PowerSettingsNew,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (isMotorOn) {
                        stringResource(R.string.dashboard_stop_pump)
                    } else {
                        stringResource(R.string.dashboard_start_pump)
                    },
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun LastRunBentoCard(
    lastRunDuration: Long,
    isMotorOn: Boolean,
    isAutoMode: Boolean,
    modifier: Modifier = Modifier
) {
    val colorScheme = MaterialTheme.colorScheme

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(24.dp),
        color = colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, colorScheme.outlineVariant.copy(alpha = 0.35f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(colorScheme.secondaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.Timer,
                    contentDescription = null,
                    tint = colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(20.dp)
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            Column {
                Text(
                    text = formatDuration(lastRunDuration),
                    style = MaterialTheme.typography.titleLarge,
                    color = colorScheme.onSurface,
                    maxLines = 1
                )
                Text(
                    text = stringResource(R.string.dashboard_last_run),
                    style = MaterialTheme.typography.bodySmall,
                    color = colorScheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Surface(
                shape = RoundedCornerShape(50),
                color = colorScheme.surfaceContainerHighest
            ) {
                Text(
                    text = if (isAutoMode) "Auto" else if (isMotorOn) "Manual Run" else "Manual",
                    style = MaterialTheme.typography.labelSmall,
                    color = colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun AutoModeBentoCard(
    isAutoMode: Boolean,
    autoResumeRemainingMin: Int,
    autoResumeMinutes: Int,
    onToggleAutoMode: (Boolean) -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val containerColor by animateColorAsState(
        targetValue = if (isAutoMode) {
            colorScheme.tertiaryContainer.copy(alpha = 0.72f)
        } else {
            colorScheme.surfaceContainer
        },
        animationSpec = tween(250),
        label = "auto_mode_bg"
    )

    val subtitle = when {
        isAutoMode -> stringResource(R.string.dashboard_auto_mode_on_desc)
        autoResumeRemainingMin > 0 -> {
            val h = autoResumeRemainingMin / 60
            val m = autoResumeRemainingMin % 60
            val formatted = when {
                h > 0 && m > 0 -> "${h}h ${m}m"
                h > 0 -> "${h}h"
                else -> "${m}m"
            }
            "Manual mode • Auto resumes in $formatted"
        }
        autoResumeMinutes > 0 -> "Manual mode • Auto-resume timer armed"
        else -> stringResource(R.string.dashboard_auto_mode_off_desc)
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .clickable { onToggleAutoMode(!isAutoMode) }
            .testTag("auto_mode_card"),
        shape = RoundedCornerShape(24.dp),
        color = containerColor,
        border = BorderStroke(1.dp, colorScheme.outlineVariant.copy(alpha = 0.35f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                        if (isAutoMode) colorScheme.tertiary else colorScheme.surfaceContainerHighest
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.AutoMode,
                    contentDescription = null,
                    tint = if (isAutoMode) colorScheme.onTertiary else colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp)
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.dashboard_auto_mode_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = colorScheme.onSurface
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (!isAutoMode && autoResumeRemainingMin > 0) {
                        colorScheme.primary
                    } else {
                        colorScheme.onSurfaceVariant
                    }
                )
            }

            Switch(
                checked = isAutoMode,
                onCheckedChange = onToggleAutoMode,
                modifier = Modifier.testTag("auto_mode_switch")
            )
        }
    }
}

@Composable
private fun HubWifiBentoCard(
    ssid: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colorScheme = MaterialTheme.colorScheme

    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(24.dp))
            .clickable(onClick = onClick)
            .testTag("hub_wifi_card"),
        shape = RoundedCornerShape(24.dp),
        color = colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, colorScheme.outlineVariant.copy(alpha = 0.35f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.Wifi,
                    contentDescription = stringResource(R.string.dashboard_hub_wifi),
                    tint = colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(20.dp)
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            Column {
                Text(
                    text = ssid.ifBlank { "Not Connected" },
                    style = MaterialTheme.typography.titleMedium,
                    color = colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = stringResource(R.string.dashboard_hub_wifi),
                    style = MaterialTheme.typography.bodySmall,
                    color = colorScheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = stringResource(R.string.dashboard_tap_to_configure),
                style = MaterialTheme.typography.labelMedium,
                color = colorScheme.primary
            )
        }
    }
}

@Composable
private fun SystemHealthBentoCard(
    hubStatus: String,
    sensorStatus: String,
    isFault: Boolean,
    onOpenDiagnostics: () -> Unit,
    onRequestReset: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isHealthy = !isFault &&
        hubStatus.equals("online", ignoreCase = true) &&
        sensorStatus.equals("online", ignoreCase = true)
    val colorScheme = MaterialTheme.colorScheme
    val semanticColors = LocalFloSyncColors.current

    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(24.dp))
            .clickable(onClick = onOpenDiagnostics),
        shape = RoundedCornerShape(24.dp),
        color = colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, colorScheme.outlineVariant.copy(alpha = 0.35f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (isHealthy) semanticColors.onlineContainer else semanticColors.offlineContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isHealthy) Icons.Filled.CheckCircle else Icons.Filled.Warning,
                    contentDescription = null,
                    tint = if (isHealthy) semanticColors.onOnlineContainer else semanticColors.onOfflineContainer,
                    modifier = Modifier.size(20.dp)
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            Column {
                Text(
                    text = when {
                        isFault -> "Fault Active"
                        isHealthy -> "Healthy"
                        else -> "Check Hub"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = colorScheme.onSurface,
                    maxLines = 1
                )
                Text(
                    text = "Tap for Diagnostics",
                    style = MaterialTheme.typography.bodySmall,
                    color = colorScheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            FilledTonalButton(
                onClick = onRequestReset,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 40.dp)
                    .testTag("reset_hub_button"),
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.dashboard_reset_hub),
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1
                )
            }
        }
    }
}

fun formatDuration(totalSeconds: Long): String {
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return String.format(Locale.getDefault(), "%02dm %02ds", minutes, seconds)
}

@Preview(showBackground = true, device = "spec:width=411dp,height=891dp")
@Composable
fun DashboardScreenPreviewLight() {
    FloSyncTheme(darkTheme = false, dynamicColor = false) {
        BentoDashboardContent(
            uiState = DashboardUiState(
                hubStatus = "Online",
                sensorStatus = "Online",
                waterLevel = 68,
                isMotorOn = true,
                isAutoMode = true,
                ownerName = "Mihir Kumar",
                lastRunDuration = 258,
                hubWifiSsid = "Home_Fiber_2.4G",
                tankCapacity = 1000,
                dryRunEnabled = true,
                dryRunState = "MONITORING"
            ),
            onEvent = {},
            onRequestReset = {},
            onOpenDiagnostics = {}
        )
    }
}