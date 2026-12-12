package com.flosync.smarthome.ui.localcontrol

import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoMode
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.WifiTethering
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.flosync.smarthome.ui.dashboard.FluidTankGaugeCard
import com.flosync.smarthome.ui.onboarding.HubApFullStatus
import com.flosync.smarthome.ui.onboarding.QrScannerOverlay
import com.flosync.smarthome.ui.theme.LocalFloSyncColors

@Composable
fun LocalControlScreen(
    localControlViewModel: LocalControlViewModel = viewModel()
) {
    val uiState by localControlViewModel.uiState.collectAsState()
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current

    var showScanner by remember { mutableStateOf(false) }
    var showApPassword by remember { mutableStateOf(false) }

    val wifiPanelLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        localControlViewModel.onEvent(LocalControlEvent.WifiPanelResultReturned)
    }

    LaunchedEffect(uiState.requestEnableWifiPanel) {
        if (uiState.requestEnableWifiPanel) {
            wifiPanelLauncher.launch(localControlViewModel.createEnableWifiIntent())
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            showScanner = true
        } else {
            Toast.makeText(context, "Camera permission is required to scan the Hub QR code.", Toast.LENGTH_LONG).show()
        }
    }

    LaunchedEffect(uiState.error) {
        uiState.error?.let {
            Toast.makeText(context, it, Toast.LENGTH_LONG).show()
            localControlViewModel.onEvent(LocalControlEvent.ClearMessages)
        }
    }
    LaunchedEffect(uiState.successMessage) {
        uiState.successMessage?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            localControlViewModel.onEvent(LocalControlEvent.ClearMessages)
        }
    }

    if (showScanner) {
        QrScannerOverlay(
            onQrCodeScanned = { raw ->
                showScanner = false
                localControlViewModel.onEvent(LocalControlEvent.QrScanned(raw))
            },
            onCameraError = { err ->
                showScanner = false
                Toast.makeText(context, err, Toast.LENGTH_LONG).show()
            },
            onDismiss = { showScanner = false }
        )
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
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (!uiState.isConnected || uiState.hubStatus == null) {
                LocalConnectCard(
                    uiState = uiState,
                    showApPassword = showApPassword,
                    onTogglePasswordVisibility = { showApPassword = !showApPassword },
                    onScanQr = {
                        val granted = ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.CAMERA
                        ) == PackageManager.PERMISSION_GRANTED
                        if (granted) showScanner = true
                        else cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                    },
                    onEvent = localControlViewModel::onEvent
                )
            } else {
                LocalLiveControlsContent(
                    status = uiState.hubStatus!!,
                    isSendingCommand = uiState.isSendingCommand,
                    onToggleMotor = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        localControlViewModel.onEvent(LocalControlEvent.ToggleMotor)
                    },
                    onToggleAuto = { auto ->
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        localControlViewModel.onEvent(LocalControlEvent.SetAutoMode(auto))
                    },
                    onClearFault = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        localControlViewModel.onEvent(LocalControlEvent.ClearFault)
                    },
                    onDisconnect = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        localControlViewModel.onEvent(LocalControlEvent.Disconnect)
                    }
                )
            }
        }
    }
}

@Composable
private fun LocalConnectCard(
    uiState: LocalControlUiState,
    showApPassword: Boolean,
    onTogglePasswordVisibility: () -> Unit,
    onScanQr: () -> Unit,
    onEvent: (LocalControlEvent) -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = colorScheme.primaryContainer.copy(alpha = 0.65f),
        border = BorderStroke(1.dp, colorScheme.primary.copy(alpha = 0.25f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(colorScheme.primary),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.WifiTethering,
                    contentDescription = null,
                    tint = colorScheme.onPrimary,
                    modifier = Modifier.size(26.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Offline Local Control (192.168.4.1)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = colorScheme.onPrimaryContainer
                )
                Text(
                    text = "Control your pump and read live water levels directly over the Hub's Wi-Fi hotspot — even when your home internet is down.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colorScheme.onPrimaryContainer.copy(alpha = 0.88f)
                )
            }
        }
    }

    Button(
        onClick = onScanQr,
        enabled = !uiState.isConnecting,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp)
            .testTag("local_control_scan_qr_button")
    ) {
        Icon(Icons.Filled.QrCodeScanner, contentDescription = null, modifier = Modifier.size(20.dp))
        Spacer(modifier = Modifier.width(10.dp))
        Text("Scan Hub QR to Connect Locally", style = MaterialTheme.typography.labelLarge)
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, colorScheme.outlineVariant.copy(alpha = 0.35f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Or Connect with Hub Hotspot Credentials",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )

            OutlinedTextField(
                value = uiState.apSsid,
                onValueChange = { onEvent(LocalControlEvent.ApSsidChanged(it)) },
                label = { Text("Hub AP SSID (e.g., FloSync-000036)") },
                leadingIcon = { Icon(Icons.Filled.Wifi, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("local_control_ap_ssid_input")
            )

            OutlinedTextField(
                value = uiState.apPassword,
                onValueChange = { onEvent(LocalControlEvent.ApPasswordChanged(it)) },
                label = { Text("Hub AP Password") },
                leadingIcon = { Icon(Icons.Filled.Lock, contentDescription = null) },
                trailingIcon = {
                    IconButton(onClick = onTogglePasswordVisibility) {
                        Icon(
                            imageVector = if (showApPassword) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                            contentDescription = "Toggle password visibility"
                        )
                    }
                },
                visualTransformation = if (showApPassword) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("local_control_ap_pass_input")
            )

            if (uiState.isConnecting) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                    Text(
                        text = uiState.statusMessage.ifBlank { "Connecting..." },
                        style = MaterialTheme.typography.bodyMedium,
                        color = colorScheme.primary
                    )
                }
            }

            if (uiState.supportsAutoApSwitch) {
                FilledTonalButton(
                    onClick = { onEvent(LocalControlEvent.ConnectToHubAp) },
                    enabled = !uiState.isConnecting && uiState.apSsid.isNotBlank(),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("local_control_connect_button")
                ) {
                    Text("Connect Directly to Hub AP", style = MaterialTheme.typography.labelLarge)
                }
            }

            TextButton(
                onClick = { onEvent(LocalControlEvent.ConnectAlreadyOnHubAp) },
                enabled = !uiState.isConnecting,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("local_control_already_connected_button")
            ) {
                Text("Already joined Hub Wi-Fi in Settings? Open Controls")
            }
        }
    }
}

@Composable
private fun LocalLiveControlsContent(
    status: HubApFullStatus,
    isSendingCommand: Boolean,
    onToggleMotor: () -> Unit,
    onToggleAuto: (Boolean) -> Unit,
    onClearFault: () -> Unit,
    onDisconnect: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val semanticColors = LocalFloSyncColors.current

    // Connected Banner
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = semanticColors.onlineContainer,
        border = BorderStroke(1.dp, semanticColors.online.copy(alpha = 0.35f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Filled.Router,
                    contentDescription = null,
                    tint = semanticColors.onOnlineContainer
                )
                Column {
                    Text(
                        text = "Direct Local AP • ${status.deviceId.ifBlank { status.serialNumber }}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = semanticColors.onOnlineContainer
                    )
                    Text(
                        text = "192.168.4.1 • Live polling active",
                        style = MaterialTheme.typography.labelSmall,
                        color = semanticColors.onOnlineContainer.copy(alpha = 0.85f)
                    )
                }
            }
            FilledTonalButton(
                onClick = onDisconnect,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.testTag("local_control_disconnect_button")
            ) {
                Icon(Icons.Filled.LinkOff, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Disconnect")
            }
        }
    }

    // Active Fault Banner
    if (status.isFault || status.dryRunState.equals("COOLDOWN", ignoreCase = true)) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            color = colorScheme.errorContainer
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Filled.ErrorOutline, contentDescription = null, tint = colorScheme.onErrorContainer)
                    Text(
                        text = if (status.isFault) "Fault Active (${status.faultReason})" else "Dry-Run Cooldown Active",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = colorScheme.onErrorContainer
                    )
                }
                Button(
                    onClick = onClearFault,
                    enabled = !isSendingCommand,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colorScheme.error,
                        contentColor = colorScheme.onError
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.testTag("local_control_clear_fault_button")
                ) {
                    Text("Clear Fault on Hub")
                }
            }
        }
    }

    // Live Water Gauge
    FluidTankGaugeCard(
        progress = status.waterLevel,
        tankCapacity = status.tankCapacity,
        isMotorOn = status.isMotorOn,
        sensorStatus = status.sensorStatus,
        dryRunEnabled = true,
        dryRunState = status.dryRunState
    )

    // Primary Motor Control Button
    Button(
        onClick = onToggleMotor,
        enabled = !isSendingCommand && !status.isFault,
        shape = RoundedCornerShape(18.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (status.isMotorOn) colorScheme.error else colorScheme.primary,
            contentColor = if (status.isMotorOn) colorScheme.onError else colorScheme.onPrimary
        ),
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .testTag("local_control_motor_button")
    ) {
        Icon(Icons.Filled.PowerSettingsNew, contentDescription = null, modifier = Modifier.size(22.dp))
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = if (status.isMotorOn) "Stop Pump (Local)" else "Start Pump (Local)",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold
        )
    }

    // Auto / Manual Mode Switch Card
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .clickable(enabled = !isSendingCommand) { onToggleAuto(!status.isAutoMode) },
        shape = RoundedCornerShape(22.dp),
        color = colorScheme.surfaceContainerLow,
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
                    .size(42.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (status.isAutoMode) colorScheme.tertiaryContainer else colorScheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.AutoMode,
                    contentDescription = null,
                    tint = if (status.isAutoMode) colorScheme.onTertiaryContainer else colorScheme.onSurfaceVariant
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Auto-Mode",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = if (status.isAutoMode) "Automatic level filling active" else "Manual control mode",
                    style = MaterialTheme.typography.bodySmall,
                    color = colorScheme.onSurfaceVariant
                )
            }
            Switch(
                checked = status.isAutoMode,
                onCheckedChange = onToggleAuto,
                enabled = !isSendingCommand,
                modifier = Modifier.testTag("local_control_auto_switch")
            )
        }
    }

    // Local Telemetry Strip
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, colorScheme.outlineVariant.copy(alpha = 0.35f))
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("Local Hub Diagnostics", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                LocalStatPill(
                    label = "Sonar Distance",
                    value = if (status.distanceCm >= 0) "${status.distanceCm} cm" else "N/A",
                    modifier = Modifier.weight(1f)
                )
                LocalStatPill(
                    label = "Firmware",
                    value = status.firmwareVersion.ifBlank { "Unknown" },
                    modifier = Modifier.weight(1f)
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                LocalStatPill(
                    label = "Serial",
                    value = status.serialNumber.ifBlank { "--" },
                    modifier = Modifier.weight(1f)
                )
                LocalStatPill(
                    label = "Home Wi-Fi",
                    value = status.wifiSsid.ifBlank { "Disconnected" },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun LocalStatPill(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        }
    }
}
