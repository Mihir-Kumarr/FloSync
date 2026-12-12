package com.flosync.smarthome.ui.onboarding

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.flosync.smarthome.ui.common.AppBackground
import com.flosync.smarthome.ui.common.ConnectionLayoutCard
import com.flosync.smarthome.ui.common.MotorTypeSelectorCards

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HubOnboardingScreen(
    onOnboardingComplete: () -> Unit,
    onNavigateBackToSignIn: () -> Unit,
    viewModel: HubOnboardingViewModel = viewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var showQrScanner by remember { mutableStateOf(false) }
    var scanningHomeWifiQr by remember { mutableStateOf(false) }

    val wifiPanelLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        viewModel.onEvent(HubOnboardingEvent.WifiPanelResultReturned)
    }

    LaunchedEffect(uiState.requestEnableWifiPanel) {
        if (uiState.requestEnableWifiPanel) {
            wifiPanelLauncher.launch(viewModel.createEnableWifiIntent())
        }
    }

    LaunchedEffect(uiState.isOnboardingComplete) {
        if (uiState.isOnboardingComplete) {
            onOnboardingComplete()
        }
    }

    val handleBack: () -> Unit = {
        if (showQrScanner) {
            showQrScanner = false
        } else if (uiState.currentStep == OnboardingStep.SCAN_QR) {
            onNavigateBackToSignIn()
        } else {
            viewModel.onEvent(HubOnboardingEvent.GoBackStep)
        }
    }

    BackHandler(onBack = handleBack)

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            showQrScanner = true
        } else {
            viewModel.onEvent(
                HubOnboardingEvent.QrScanFailed(
                    "Camera permission is required to scan the QR code. Allow Camera access or enter Wi-Fi details manually."
                )
            )
        }
    }

    val launchQrScanner: (Boolean) -> Unit = { isHomeWifi ->
        scanningHomeWifiQr = isHomeWifi
        viewModel.onEvent(HubOnboardingEvent.ClearError)
        // Warm up Wi-Fi early on legacy Android if turned off
        if (!isHomeWifi && !viewModel.isPhoneWifiEnabled()) {
            viewModel.tryEnablePhoneWifiDirectly()
        }
        val hasCameraPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        if (hasCameraPermission) {
            showQrScanner = true
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AppBackground {
        Scaffold(
            containerColor = androidx.compose.ui.graphics.Color.Transparent,
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = when (uiState.currentStep) {
                                OnboardingStep.SCAN_QR -> "Set Up FloSync Hub"
                                OnboardingStep.CONNECTING_AP -> "Connecting to Hub"
                                OnboardingStep.SELECT_WIFI -> "Connect Home Wi-Fi"
                                OnboardingStep.ACCOUNT_DETAILS -> "Finish Your Account"
                            },
                            fontWeight = FontWeight.SemiBold
                        )
                    },
                    navigationIcon = {
                        IconButton(
                            onClick = handleBack,
                            modifier = Modifier.testTag("onboarding_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back"
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = androidx.compose.ui.graphics.Color.Transparent
                    )
                )
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 480.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    StepProgressHeader(currentStep = uiState.currentStep)

                    Spacer(modifier = Modifier.height(16.dp))

                    AnimatedVisibility(visible = uiState.error != null) {
                        uiState.error?.let { errText ->
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 14.dp),
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.errorContainer,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.35f))
                            ) {
                                Row(
                                    modifier = Modifier.padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.ErrorOutline,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                    Text(
                                        text = errText,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }

                    AnimatedContent(
                        targetState = uiState.currentStep,
                        transitionSpec = {
                            fadeIn(tween(220)) togetherWith fadeOut(tween(150))
                        },
                        label = "onboarding_step_content"
                    ) { step ->
                        when (step) {
                            OnboardingStep.SCAN_QR -> ScanQrStep(
                                uiState = uiState,
                                onScanQrClick = { launchQrScanner(false) },
                                onEvent = viewModel::onEvent
                            )
                            OnboardingStep.CONNECTING_AP -> ConnectingApStep(
                                uiState = uiState,
                                onOpenWifiSettings = {
                                    context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
                                },
                                onEvent = viewModel::onEvent
                            )
                            OnboardingStep.SELECT_WIFI -> SelectWifiStep(
                                uiState = uiState,
                                onScanHomeWifiQr = { launchQrScanner(true) },
                                onEvent = viewModel::onEvent
                            )
                            OnboardingStep.ACCOUNT_DETAILS -> AccountDetailsStep(
                                uiState = uiState,
                                onEvent = viewModel::onEvent
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(24.dp))
                }
            }
        }
        }

        if (showQrScanner) {
            QrScannerOverlay(
                onQrCodeScanned = { raw ->
                    showQrScanner = false
                    if (scanningHomeWifiQr) {
                        viewModel.onEvent(HubOnboardingEvent.HomeWifiQrScanned(raw))
                    } else {
                        viewModel.onEvent(HubOnboardingEvent.QrScanned(raw))
                    }
                },
                onCameraError = { errMsg ->
                    showQrScanner = false
                    viewModel.onEvent(HubOnboardingEvent.QrScanFailed(errMsg))
                },
                onDismiss = {
                    showQrScanner = false
                }
            )
        }
    }
}

@Composable
private fun StepProgressHeader(currentStep: OnboardingStep) {
    val activeIndex = when (currentStep) {
        OnboardingStep.SCAN_QR -> 0
        OnboardingStep.CONNECTING_AP -> 1
        OnboardingStep.SELECT_WIFI -> 2
        OnboardingStep.ACCOUNT_DETAILS -> 3
    }
    val labels = listOf("Scan QR", "Connect", "Wi-Fi", "Account")

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        labels.forEachIndexed { idx, label ->
            val isCompleted = idx < activeIndex
            val isCurrent = idx == activeIndex
            val barColor = when {
                isCompleted || isCurrent -> MaterialTheme.colorScheme.primary
                else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
            }
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(barColor)
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                    color = if (isCurrent || isCompleted) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
        }
    }
}

@Composable
private fun ScanQrStep(
    uiState: HubOnboardingUiState,
    onScanQrClick: () -> Unit,
    onEvent: (HubOnboardingEvent) -> Unit
) {
    var showManualAp by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
            tonalElevation = 1.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(88.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.QrCodeScanner,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(44.dp)
                    )
                }

                Text(
                    text = "Scan Hub Setup QR",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )

                Text(
                    text = "Power on your FloSync Hub and scan the Wi-Fi QR code printed on the device label. We'll automatically connect to the Hub, fetch its serial number, and help you pick your home Wi-Fi.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )

                Button(
                    onClick = onScanQrClick,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .testTag("onboarding_scan_qr_button"),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.QrCodeScanner,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "Scan Device QR Code",
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }

        // Manual AP entry fallback
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showManualAp = !showManualAp }
                        .padding(horizontal = 18.dp, vertical = 14.dp)
                        .testTag("onboarding_toggle_manual_ap"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Can't scan? Enter Hub Wi-Fi manually",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Icon(
                        imageVector = if (showManualAp) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                AnimatedVisibility(visible = showManualAp) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 18.dp, end = 18.dp, bottom = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        OnboardingTextField(
                            value = uiState.hubApSsid,
                            onValueChange = { onEvent(HubOnboardingEvent.ManualApSsidChanged(it)) },
                            label = "Hub AP Name (e.g. FloSync-000036)",
                            leadingIcon = Icons.Filled.Router,
                            testTag = "onboarding_manual_ap_ssid"
                        )
                        OnboardingTextField(
                            value = uiState.hubApPassword,
                            onValueChange = { onEvent(HubOnboardingEvent.ManualApPasswordChanged(it)) },
                            label = "Hub AP Password",
                            leadingIcon = Icons.Filled.Lock,
                            isPassword = true,
                            testTag = "onboarding_manual_ap_pass"
                        )
                        FilledTonalButton(
                            onClick = { onEvent(HubOnboardingEvent.ConnectWithManualAp) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("onboarding_manual_ap_connect_button"),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text("Connect to Hub")
                        }
                    }
                }
            }
        }

        TextButton(
            onClick = { onEvent(HubOnboardingEvent.SkipQrToManualAccount) },
            modifier = Modifier.testTag("onboarding_skip_to_account_button")
        ) {
            Text(
                text = "Hub already connected to Wi-Fi? Enter serial manually",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
private fun ConnectingApStep(
    uiState: HubOnboardingUiState,
    onOpenWifiSettings: () -> Unit,
    onEvent: (HubOnboardingEvent) -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (uiState.needsManualWifiJoinOnLegacyAndroid) {
                Icon(
                    imageVector = Icons.Filled.Wifi,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(48.dp)
                )
                Text(
                    text = "Join Hub Wi-Fi",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Connect your phone to \"${uiState.hubApSsid}\" (Password: ${uiState.hubApPassword}) in Wi-Fi Settings, then return here and tap Continue.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                OutlinedButton(
                    onClick = onOpenWifiSettings,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("onboarding_open_wifi_settings_button"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text("Open Wi-Fi Settings")
                }
                Button(
                    onClick = { onEvent(HubOnboardingEvent.ContinueAfterManualWifiJoin) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("onboarding_legacy_continue_button"),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Text("I'm Connected — Continue")
                }
            } else if (uiState.error == null) {
                CircularProgressIndicator(
                    modifier = Modifier.size(52.dp),
                    strokeWidth = 4.dp
                )
                Text(
                    text = uiState.hubApSsid.ifBlank { "FloSync Hub" },
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = uiState.statusMessage.ifBlank { "Connecting to your FloSync Hub…" },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            } else {
                Icon(
                    imageVector = Icons.Filled.Wifi,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(48.dp)
                )
                Text(
                    text = "Connection Interrupted",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Make sure the Hub is powered on and broadcasting \"${uiState.hubApSsid}\" (hold Hub button 10s if it needs a fresh AP reset).",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Button(
                    onClick = { onEvent(HubOnboardingEvent.RetryApConnection) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("onboarding_retry_ap_button"),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Text("Retry Connection")
                }
            }
        }
    }
}

@Composable
private fun SelectWifiStep(
    uiState: HubOnboardingUiState,
    onScanHomeWifiQr: () -> Unit,
    onEvent: (HubOnboardingEvent) -> Unit
) {
    val selectedDetails = remember(uiState.selectedHomeSsid, uiState.availableNetworkDetails, uiState.useCustomWifiSsid) {
        if (uiState.useCustomWifiSsid) null
        else uiState.availableNetworkDetails.firstOrNull { it.ssid == uiState.selectedHomeSsid }
    }
    val isSelectedOpen = selectedDetails?.isOpen == true

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Verified Hub identity pill
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f))
        ) {
            Row(
                modifier = Modifier.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.CheckCircle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(28.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Hub Detected: ${uiState.deviceId.ifBlank { "FloSync Hub" }}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Text(
                        text = "Serial: ${uiState.serialNumber}" +
                            if (uiState.firmwareVersion.isNotBlank()) " • v${uiState.firmwareVersion}" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                    )
                }
            }
        }

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Select Home Wi-Fi (2.4 GHz)",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Choose the Wi-Fi network your Hub should connect to.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = { onEvent(HubOnboardingEvent.RefreshWifiScan) },
                        enabled = !uiState.isScanningNetworks && !uiState.isSavingWifi,
                        modifier = Modifier.testTag("onboarding_refresh_wifi_button")
                    ) {
                        if (uiState.isScanningNetworks) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Filled.Refresh,
                                contentDescription = "Rescan Wi-Fi networks"
                            )
                        }
                    }
                }

                if (uiState.availableNetworks.isNotEmpty() && !uiState.useCustomWifiSsid) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        uiState.availableNetworks.forEach { ssid ->
                            val selected = ssid == uiState.selectedHomeSsid
                            val netDetail = uiState.availableNetworkDetails.firstOrNull { it.ssid == ssid }
                            val isOpen = netDetail?.isOpen == true
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { onEvent(HubOnboardingEvent.SelectWifiSsid(ssid)) }
                                    .testTag("onboarding_wifi_option_$ssid"),
                                shape = RoundedCornerShape(14.dp),
                                color = if (selected) {
                                    MaterialTheme.colorScheme.secondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surface
                                },
                                border = BorderStroke(
                                    width = if (selected) 1.5.dp else 1.dp,
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                                    }
                                )
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Wifi,
                                        contentDescription = null,
                                        tint = if (selected) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        }
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = ssid,
                                            style = MaterialTheme.typography.bodyLarge,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                        )
                                        if (isOpen) {
                                            Text(
                                                text = "Open network (no password)",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }
                                    if (!isOpen) {
                                        Icon(
                                            imageVector = Icons.Filled.Lock,
                                            contentDescription = "Password protected",
                                            modifier = Modifier.size(16.dp),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                                        )
                                    }
                                    RadioButton(
                                        selected = selected,
                                        onClick = { onEvent(HubOnboardingEvent.SelectWifiSsid(ssid)) }
                                    )
                                }
                            }
                        }
                    }
                }

                if (uiState.useCustomWifiSsid || uiState.availableNetworks.isEmpty()) {
                    OnboardingTextField(
                        value = uiState.customHomeSsid,
                        onValueChange = { onEvent(HubOnboardingEvent.CustomWifiSsidChanged(it)) },
                        label = "Home Wi-Fi Name (SSID)",
                        leadingIcon = Icons.Filled.Wifi,
                        testTag = "onboarding_custom_wifi_ssid"
                    )
                }

                if (uiState.availableNetworks.isNotEmpty()) {
                    TextButton(
                        onClick = {
                            onEvent(HubOnboardingEvent.ToggleCustomWifiInput(!uiState.useCustomWifiSsid))
                        },
                        modifier = Modifier
                            .align(Alignment.End)
                            .testTag("onboarding_toggle_custom_wifi")
                    ) {
                        Text(
                            text = if (uiState.useCustomWifiSsid) "Choose from scanned list" else "Enter hidden Wi-Fi manually"
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OnboardingTextField(
                        value = uiState.homeWifiPassword,
                        onValueChange = { onEvent(HubOnboardingEvent.HomeWifiPasswordChanged(it)) },
                        label = if (isSelectedOpen) "Wi-Fi Password (Optional — Open Network)" else "Home Wi-Fi Password",
                        leadingIcon = Icons.Filled.Lock,
                        isPassword = true,
                        testTag = "onboarding_home_wifi_password"
                    )

                    uiState.passwordAutoFetchedHint?.let { hint ->
                        Text(
                            text = hint,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 6.dp)
                        )
                    }

                    OutlinedButton(
                        onClick = onScanHomeWifiQr,
                        enabled = !uiState.isSavingWifi,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .testTag("onboarding_scan_home_wifi_qr_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.QrCodeScanner,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Scan Router / Share Wi-Fi QR to Auto-Fill Password",
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }

                Button(
                    onClick = { onEvent(HubOnboardingEvent.SaveWifiAndContinue) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .testTag("onboarding_save_wifi_button"),
                    enabled = !uiState.isSavingWifi,
                    shape = RoundedCornerShape(16.dp)
                ) {
                    if (uiState.isSavingWifi) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            color = MaterialTheme.colorScheme.onPrimary,
                            strokeWidth = 2.5.dp
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text("Saving to Hub…")
                    } else {
                        Text(
                            text = "Save Wi-Fi & Continue",
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AccountDetailsStep(
    uiState: HubOnboardingUiState,
    onEvent: (HubOnboardingEvent) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        if (uiState.serialLockedFromHub) {
            HubCloudStatusCard(
                serial = uiState.serialNumber,
                homeSsid = uiState.selectedHomeSsid,
                status = uiState.hubCloudStatus,
                onRecheck = { onEvent(HubOnboardingEvent.RecheckHubOnline) }
            )
        }

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = "Your Details",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Enter your name, phone number, email, and a password to finish linking your Hub.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (!uiState.serialLockedFromHub) {
                    OnboardingTextField(
                        value = uiState.serialNumber,
                        onValueChange = { onEvent(HubOnboardingEvent.ManualSerialChanged(it)) },
                        label = "Hub Serial Number",
                        leadingIcon = Icons.Filled.Router,
                        testTag = "onboarding_manual_serial_input"
                    )
                }

                OnboardingTextField(
                    value = uiState.fullName,
                    onValueChange = { onEvent(HubOnboardingEvent.FullNameChanged(it)) },
                    label = "Full Name",
                    leadingIcon = Icons.Filled.Person,
                    testTag = "onboarding_fullname_input"
                )

                OnboardingTextField(
                    value = uiState.phoneNumber,
                    onValueChange = { onEvent(HubOnboardingEvent.PhoneNumberChanged(it)) },
                    label = "Phone Number",
                    leadingIcon = Icons.Filled.Phone,
                    keyboardType = KeyboardType.Phone,
                    testTag = "onboarding_phone_input"
                )

                OnboardingTextField(
                    value = uiState.email,
                    onValueChange = { onEvent(HubOnboardingEvent.EmailChanged(it)) },
                    label = "Email Address",
                    leadingIcon = Icons.Filled.Email,
                    keyboardType = KeyboardType.Email,
                    testTag = "onboarding_email_input"
                )

                OnboardingTextField(
                    value = uiState.password,
                    onValueChange = { onEvent(HubOnboardingEvent.PasswordChanged(it)) },
                    label = "Create Password (min 6 chars)",
                    leadingIcon = Icons.Filled.Lock,
                    isPassword = true,
                    testTag = "onboarding_password_input"
                )

                Spacer(modifier = Modifier.height(6.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                Spacer(modifier = Modifier.height(2.dp))

                Text(
                    text = "Select Your Motor Type",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Choose the motor unit wired to this FloSync Hub so the relays drive your starter safely. You can change this later in Hub Settings.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                MotorTypeSelectorCards(
                    selectedType = uiState.selectedMotorType,
                    onSelectType = { onEvent(HubOnboardingEvent.SelectMotorType(it)) },
                    enabled = !uiState.isSubmittingAccount,
                    testTagPrefix = "onboarding_motor_type"
                )

                Spacer(modifier = Modifier.height(4.dp))

                Button(
                    onClick = { onEvent(HubOnboardingEvent.CompleteOnboarding) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .testTag("onboarding_complete_button"),
                    enabled = !uiState.isSubmittingAccount &&
                        uiState.hubCloudStatus != HubCloudStatus.ALREADY_CLAIMED,
                    shape = RoundedCornerShape(16.dp)
                ) {
                    if (uiState.isSubmittingAccount) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            color = MaterialTheme.colorScheme.onPrimary,
                            strokeWidth = 2.5.dp
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text("Linking Hub & Creating Account…")
                    } else {
                        Text(
                            text = "Complete Setup",
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }
        }

        ConnectionLayoutCard(
            title = "Connection Layout",
            subtitle = "Verify Variant A (Standard Motor) or Variant B (Submersible) wiring — tap to zoom",
            testTag = "onboarding_connection_layout_card"
        )
    }
}

@Composable
private fun HubCloudStatusCard(
    serial: String,
    homeSsid: String,
    status: HubCloudStatus,
    onRecheck: () -> Unit
) {
    val containerColor = when (status) {
        HubCloudStatus.READY_TO_CLAIM -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.75f)
        HubCloudStatus.ALREADY_CLAIMED -> MaterialTheme.colorScheme.errorContainer
        else -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f)
    }
    val contentColor = when (status) {
        HubCloudStatus.READY_TO_CLAIM -> MaterialTheme.colorScheme.onPrimaryContainer
        HubCloudStatus.ALREADY_CLAIMED -> MaterialTheme.colorScheme.onErrorContainer
        else -> MaterialTheme.colorScheme.onSecondaryContainer
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = containerColor
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            when (status) {
                HubCloudStatus.READY_TO_CLAIM -> {
                    Icon(
                        imageVector = Icons.Filled.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(26.dp)
                    )
                }
                HubCloudStatus.ALREADY_CLAIMED -> {
                    Icon(
                        imageVector = Icons.Filled.ErrorOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(26.dp)
                    )
                }
                else -> {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        strokeWidth = 2.5.dp,
                        color = contentColor
                    )
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = when (status) {
                        HubCloudStatus.READY_TO_CLAIM -> "Hub $serial is online & ready!"
                        HubCloudStatus.ALREADY_CLAIMED -> "Hub $serial is already registered"
                        else -> "Connecting Hub $serial to Wi-Fi…"
                    },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = contentColor
                )
                Text(
                    text = when (status) {
                        HubCloudStatus.READY_TO_CLAIM -> "Fill in your details below to finish onboarding."
                        HubCloudStatus.ALREADY_CLAIMED -> "Go back and Sign In with the registered account."
                        else -> "Joining \"${homeSsid.ifBlank { "Wi-Fi" }}\" in the background. You can enter your details now."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = contentColor.copy(alpha = 0.85f)
                )
            }

            if (status == HubCloudStatus.WAITING_FOR_HUB) {
                IconButton(
                    onClick = onRecheck,
                    modifier = Modifier.testTag("onboarding_recheck_hub_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = "Recheck Hub status",
                        tint = contentColor
                    )
                }
            }
        }
    }
}

@Composable
private fun OnboardingTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    leadingIcon: ImageVector,
    isPassword: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
    testTag: String
) {
    var passwordVisible by remember { mutableStateOf(false) }

    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag),
        label = { Text(label) },
        leadingIcon = {
            Icon(imageVector = leadingIcon, contentDescription = null)
        },
        trailingIcon = if (isPassword) {
            {
                IconButton(onClick = { passwordVisible = !passwordVisible }) {
                    Icon(
                        imageVector = if (passwordVisible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                        contentDescription = if (passwordVisible) "Hide password" else "Show password"
                    )
                }
            }
        } else null,
        shape = RoundedCornerShape(16.dp),
        singleLine = true,
        visualTransformation = if (isPassword && !passwordVisible) {
            PasswordVisualTransformation()
        } else {
            VisualTransformation.None
        },
        keyboardOptions = KeyboardOptions(
            keyboardType = if (isPassword) KeyboardType.Password else keyboardType
        )
    )
}
