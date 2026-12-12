package com.flosync.smarthome.ui.settings

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoMode
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.ElectricBolt
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.WifiPassword
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.flosync.smarthome.ui.common.ConnectionLayoutCard
import com.flosync.smarthome.ui.common.MotorTypeChangeCautionDialog
import com.flosync.smarthome.ui.common.MotorTypeSelectorCards
import com.flosync.smarthome.ui.common.MotorUnitType
import com.flosync.smarthome.ui.theme.LocalFloSyncColors

@Composable
fun SettingsScreen(
    onOpenQrWifiChange: () -> Unit = {},
    settingsViewModel: SettingsViewModel = viewModel()
) {
    val uiState by settingsViewModel.uiState.collectAsState()
    val context = LocalContext.current
    var showRebootConfirmDialog by remember { mutableStateOf(false) }
    var showOtaConfirmDialog by remember { mutableStateOf(false) }
    var pendingMotorTypeChange by remember { mutableStateOf<MotorUnitType?>(null) }

    val semanticColors = LocalFloSyncColors.current
    val isSensorOnline = uiState.sensorStatus.equals("online", ignoreCase = true)
    val hasActiveAlert = uiState.fault ||
        uiState.dryRunState.equals("FAULT", ignoreCase = true) ||
        uiState.dryRunState.equals("COOLDOWN", ignoreCase = true)

    LaunchedEffect(uiState.error) {
        uiState.error?.let {
            Toast.makeText(context, it, Toast.LENGTH_LONG).show()
            settingsViewModel.onEvent(SettingsEvent.ClearMessages)
        }
    }
    LaunchedEffect(uiState.successMessage) {
        uiState.successMessage?.let {
            Toast.makeText(context, it, Toast.LENGTH_LONG).show()
            settingsViewModel.onEvent(SettingsEvent.ClearMessages)
        }
    }

    pendingMotorTypeChange?.let { targetType ->
        MotorTypeChangeCautionDialog(
            targetType = targetType,
            onConfirm = {
                pendingMotorTypeChange = null
                settingsViewModel.onEvent(SettingsEvent.UpdateMotorType(targetType))
            },
            onDismiss = { pendingMotorTypeChange = null }
        )
    }

    if (showRebootConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showRebootConfirmDialog = false },
            icon = {
                Icon(
                    imageVector = Icons.Filled.Refresh,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error
                )
            },
            title = { Text("Reboot FloSync Hub?", style = MaterialTheme.typography.headlineSmall) },
            text = {
                Text(
                    text = "Your Hub will restart and reconnect to Wi-Fi automatically. Live readings will pause for a few seconds.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showRebootConfirmDialog = false
                        settingsViewModel.onEvent(SettingsEvent.RebootHub)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier.testTag("confirm_diagnostics_reboot_button")
                ) {
                    Text("Reboot")
                }
            },
            dismissButton = {
                TextButton(onClick = { showRebootConfirmDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showOtaConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showOtaConfirmDialog = false },
            icon = {
                Icon(
                    imageVector = Icons.Filled.CloudDownload,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
            },
            title = {
                Text(
                    "Install Firmware ${uiState.latestReleaseVersion}?",
                    style = MaterialTheme.typography.headlineSmall
                )
            },
            text = {
                Text(
                    text = "Your Hub will safely stop the pump, free memory, verify the firmware image, and restart automatically. All Wi-Fi, calibration, and schedule settings are preserved. Do not unplug power while updating.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showOtaConfirmDialog = false
                        settingsViewModel.onEvent(SettingsEvent.InstallLatestUpdate)
                    },
                    modifier = Modifier.testTag("confirm_url_ota_button")
                ) {
                    Text("Install Update")
                }
            },
            dismissButton = {
                TextButton(onClick = { showOtaConfirmDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (uiState.isLoading) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 1. Hub Identity Card
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Hub Hardware Info",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Text(
                                text = "Single-Hub Wired",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                    DiagnosticDetailRow(Icons.Filled.Router, "Hub Serial Number", uiState.hubSerial.ifBlank { "Unavailable" })
                    DiagnosticDetailRow(Icons.Filled.Memory, "Factory Device ID", uiState.deviceId)
                    DiagnosticDetailRow(Icons.Filled.Build, "Hardware / Firmware", "${uiState.hardwareRevision}  •  ${uiState.firmwareVersion}")
                    DiagnosticDetailRow(Icons.Filled.ElectricBolt, "Configured Motor Unit", "${uiState.motorType.title} (${uiState.motorType.variantLabel})")
                    DiagnosticDetailRow(Icons.Filled.Wifi, "Home Wi-Fi / Fallback AP", "${uiState.wifiSsid}  •  ${uiState.apSsid}")
                }
            }

            // 2. Wired Ultrasonic Sensor Diagnostics Card
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Sensors,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "Wired Sonar Sensor",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }

                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (isSensorOnline) semanticColors.onlineContainer else semanticColors.offlineContainer
                        ) {
                            Text(
                                text = uiState.sensorStatus,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (isSensorOnline) semanticColors.onOnlineContainer else semanticColors.onOfflineContainer,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        val estimatedLiters = (uiState.waterLevel * uiState.tankCapacity) / 100
                        MiniTelemetryPill(
                            label = "Calculated Fill",
                            value = "${uiState.waterLevel}%",
                            modifier = Modifier.weight(1f)
                        )
                        MiniTelemetryPill(
                            label = "Est. Tank Volume",
                            value = "$estimatedLiters / ${uiState.tankCapacity} L",
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // 3. Dry Run & Fault Diagnostics Card
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                color = if (hasActiveAlert) {
                    MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLow
                },
                border = BorderStroke(
                    1.dp,
                    if (hasActiveAlert) {
                        MaterialTheme.colorScheme.error.copy(alpha = 0.35f)
                    } else {
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                    }
                )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Shield,
                                contentDescription = null,
                                tint = if (hasActiveAlert) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "Protection & Fault Status",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }

                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (uiState.dryRunEnabled) semanticColors.onlineContainer else MaterialTheme.colorScheme.surfaceContainerHighest
                        ) {
                            Text(
                                text = if (uiState.dryRunEnabled) "Dry-Run Armed" else "Dry-Run Off",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (uiState.dryRunEnabled) semanticColors.onOnlineContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        MiniTelemetryPill(
                            label = "Dry-Run State",
                            value = uiState.dryRunState,
                            modifier = Modifier.weight(1f)
                        )
                        MiniTelemetryPill(
                            label = "Fault Reason",
                            value = if (uiState.fault) uiState.faultReason else "None",
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Button(
                        onClick = { settingsViewModel.onEvent(SettingsEvent.ClearFault) },
                        enabled = hasActiveAlert,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("diagnostics_clear_fault_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (hasActiveAlert) "Clear Active Fault / Cooldown" else "No Active Faults",
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }

            // 4. Auto-Mode Fail-Safe Timer Card
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.AutoMode,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "Auto-Mode Fail-Safe",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (uiState.autoResumeMinutes > 0) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHighest
                            }
                        ) {
                            val badgeLabel = when {
                                uiState.autoResumeMinutes == 0 -> "Off"
                                uiState.autoResumeMinutes >= 60 -> "After ${uiState.autoResumeMinutes / 60}h"
                                else -> "After ${uiState.autoResumeMinutes}m"
                            }
                            Text(
                                text = badgeLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (uiState.autoResumeMinutes > 0) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }

                    Text(
                        text = "Manual motor toggles never disable Auto Mode. If Auto Mode is switched off manually, the Hub will automatically re-enable it after this timeout.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    val timerOptions = listOf(
                        30 to "30m",
                        60 to "1h",
                        120 to "2h",
                        240 to "4h",
                        480 to "8h",
                        0 to "Off"
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        timerOptions.chunked(3).forEach { rowItems ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                rowItems.forEach { (minutes, label) ->
                                    FilterChip(
                                        selected = uiState.autoResumeMinutes == minutes,
                                        onClick = {
                                            settingsViewModel.onEvent(
                                                SettingsEvent.UpdateAutoResumeMinutes(minutes)
                                            )
                                        },
                                        label = {
                                            Text(
                                                text = label,
                                                style = MaterialTheme.typography.labelMedium,
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("auto_resume_chip_$minutes")
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 4b. Motor Unit Type Card (Changeable with Safety Caution)
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.ElectricBolt,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "Motor Unit Type",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Text(
                                text = if (uiState.motorType == MotorUnitType.SUBMERSIBLE) "Variant B" else "Variant A",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.WarningAmber,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Caution: Only change this if your Hub's physical wiring matches the selected motor variant.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }

                    MotorTypeSelectorCards(
                        selectedType = uiState.motorType,
                        onSelectType = { chosen ->
                            if (chosen != uiState.motorType) {
                                pendingMotorTypeChange = chosen
                            }
                        },
                        testTagPrefix = "settings_motor_type"
                    )
                }
            }

            // 4c. Connection Layout Wiring Diagram Card
            ConnectionLayoutCard(
                title = "Connection Layout",
                subtitle = "Reference wiring for Variant A (Standard Motor) & Variant B (Submersible) — tap to zoom",
                testTag = "settings_connection_layout_card"
            )

            // 5. Maintenance & Remote OTA Card
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Firmware & Maintenance",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        val isOtaError = uiState.otaStatus.startsWith("FAILED", ignoreCase = true)
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = when {
                                isOtaError -> MaterialTheme.colorScheme.errorContainer
                                uiState.isOtaUpdating -> MaterialTheme.colorScheme.tertiaryContainer
                                uiState.isUpdateAvailable -> MaterialTheme.colorScheme.primaryContainer
                                else -> semanticColors.onlineContainer
                            }
                        ) {
                            Text(
                                text = when {
                                    uiState.isOtaUpdating -> "Updating..."
                                    isOtaError -> "Last OTA Failed"
                                    uiState.isUpdateAvailable -> "Update Available"
                                    else -> "Up to Date"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = when {
                                    isOtaError -> MaterialTheme.colorScheme.onErrorContainer
                                    uiState.isOtaUpdating -> MaterialTheme.colorScheme.onTertiaryContainer
                                    uiState.isUpdateAvailable -> MaterialTheme.colorScheme.onPrimaryContainer
                                    else -> semanticColors.onOnlineContainer
                                },
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }

                    // Automatic Cloud Firmware Release Check (/firmware_releases/latest)
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            MiniTelemetryPill(
                                label = "Installed",
                                value = uiState.firmwareVersion,
                                modifier = Modifier.weight(1f)
                            )
                            MiniTelemetryPill(
                                label = "Latest Release",
                                value = uiState.latestReleaseVersion.ifBlank { "Checking..." },
                                modifier = Modifier.weight(1f)
                            )
                        }

                        if (uiState.isUpdateAvailable && uiState.latestReleaseNotes.isNotBlank()) {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                            ) {
                                Text(
                                    text = "What's new: ${uiState.latestReleaseNotes}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }

                        if (uiState.otaStatus.isNotBlank() && uiState.otaStatus != "IDLE") {
                            Text(
                                text = "Hub OTA Status: ${uiState.otaStatus}",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (uiState.otaStatus.startsWith("FAILED", ignoreCase = true)) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.primary
                                }
                            )
                        }

                        Button(
                            onClick = { showOtaConfirmDialog = true },
                            enabled = !uiState.isOtaUpdating && uiState.isUpdateAvailable,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("trigger_url_ota_button")
                        ) {
                            if (uiState.isOtaUpdating) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Flashing Firmware...", style = MaterialTheme.typography.labelLarge)
                            } else {
                                Icon(
                                    imageVector = if (uiState.isUpdateAvailable) Icons.Filled.CloudDownload else Icons.Filled.CheckCircle,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = if (uiState.isUpdateAvailable) {
                                        "Install Update (${uiState.latestReleaseVersion})"
                                    } else {
                                        "Firmware is Up to Date"
                                    },
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.secondaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.SystemUpdate,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Enable Local Arduino OTA (LAN)",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Allows wireless flashing from Arduino IDE on the same Wi-Fi",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = uiState.otaEnabled,
                            onCheckedChange = { settingsViewModel.onEvent(SettingsEvent.ToggleOta(it)) },
                            modifier = Modifier.testTag("ota_enabled_switch")
                        )
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                    OutlinedButton(
                        onClick = onOpenQrWifiChange,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("diagnostics_qr_wifi_change_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.WifiPassword,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Update Hub Wi-Fi via QR", style = MaterialTheme.typography.labelLarge)
                    }

                    FilledTonalButton(
                        onClick = { showRebootConfirmDialog = true },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("diagnostics_reboot_hub_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Reboot Hub Controller", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@Composable
private fun DiagnosticDetailRow(
    icon: ImageVector,
    label: String,
    value: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(19.dp)
            )
        }
        Column {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun MiniTelemetryPill(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}
