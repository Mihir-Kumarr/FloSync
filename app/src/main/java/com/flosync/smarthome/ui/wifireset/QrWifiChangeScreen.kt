package com.flosync.smarthome.ui.wifireset

import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.flosync.smarthome.ui.common.AppBackground
import com.flosync.smarthome.ui.onboarding.QrScannerOverlay

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun QrWifiChangeScreen(
    onNavigateBack: () -> Unit,
    viewModel: QrWifiChangeViewModel = viewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current

    var showScanner by remember { mutableStateOf(false) }
    var scanningHomeWifiQr by remember { mutableStateOf(false) }
    var showOwnerPassword by remember { mutableStateOf(false) }
    var showWifiPassword by remember { mutableStateOf(false) }

    val wifiPanelLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        viewModel.onEvent(QrWifiChangeEvent.WifiPanelResultReturned)
    }

    LaunchedEffect(uiState.requestEnableWifiPanel) {
        if (uiState.requestEnableWifiPanel) {
            wifiPanelLauncher.launch(viewModel.createEnableWifiIntent())
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) showScanner = true
        else Toast.makeText(context, "Camera permission is required to scan the QR code.", Toast.LENGTH_LONG).show()
    }

    LaunchedEffect(uiState.error) {
        uiState.error?.let {
            Toast.makeText(context, it, Toast.LENGTH_LONG).show()
            viewModel.onEvent(QrWifiChangeEvent.ClearMessages)
        }
    }
    LaunchedEffect(uiState.infoMessage) {
        uiState.infoMessage?.let {
            Toast.makeText(context, it, Toast.LENGTH_LONG).show()
            viewModel.onEvent(QrWifiChangeEvent.ClearMessages)
        }
    }

    if (showScanner) {
        QrScannerOverlay(
            onQrCodeScanned = { raw ->
                showScanner = false
                if (scanningHomeWifiQr) {
                    viewModel.onEvent(QrWifiChangeEvent.HomeWifiQrScanned(raw))
                } else {
                    viewModel.onEvent(QrWifiChangeEvent.QrScanned(raw))
                }
            },
            onCameraError = { err ->
                showScanner = false
                Toast.makeText(context, err, Toast.LENGTH_LONG).show()
            },
            onDismiss = { showScanner = false }
        )
        return
    }

    val stepIndex = when (uiState.step) {
        QrWifiChangeStep.SCAN_HUB_QR -> 1
        QrWifiChangeStep.VERIFY_OWNER -> 2
        QrWifiChangeStep.UPDATE_WIFI -> 3
        QrWifiChangeStep.SUCCESS -> 4
    }

    AppBackground {
        Scaffold(
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = {
                TopAppBar(
                    title = { Text("Change Hub Wi-Fi", style = MaterialTheme.typography.titleLarge) },
                    navigationIcon = {
                        IconButton(
                            onClick = onNavigateBack,
                            modifier = Modifier.testTag("qr_wifi_back_button")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent)
                )
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.TopCenter
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 520.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    LinearProgressIndicator(
                        progress = { stepIndex / 4f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(50))
                    )

                    if (uiState.isBusy) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            Row(
                                modifier = Modifier.padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                                Text(
                                    text = uiState.busyMessage.ifBlank { "Working..." },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                            }
                        }
                    }

                    when (uiState.step) {
                        QrWifiChangeStep.SCAN_HUB_QR -> {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(24.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                            ) {
                                Column(
                                    modifier = Modifier.padding(20.dp),
                                    verticalArrangement = Arrangement.spacedBy(14.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(64.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.primaryContainer),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Security,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                            modifier = Modifier.size(32.dp)
                                        )
                                    }
                                    Text(
                                        text = "Owner-Verified Wi-Fi Update",
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Bold,
                                        textAlign = TextAlign.Center
                                    )
                                    Text(
                                        text = "Scan the Hub QR code to update its home Wi-Fi name or password. You'll confirm the Hub owner's FloSync account password first—no paid OTP service needed.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center
                                    )

                                    Button(
                                        onClick = {
                                            scanningHomeWifiQr = false
                                            val granted = ContextCompat.checkSelfPermission(
                                                context,
                                                Manifest.permission.CAMERA
                                            ) == PackageManager.PERMISSION_GRANTED
                                            if (granted) showScanner = true
                                            else cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                        },
                                        enabled = !uiState.isBusy,
                                        shape = RoundedCornerShape(16.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(52.dp)
                                            .testTag("qr_wifi_scan_button")
                                    ) {
                                        Icon(Icons.Filled.QrCodeScanner, contentDescription = null)
                                        Spacer(modifier = Modifier.width(10.dp))
                                        Text("Scan Hub QR Code", style = MaterialTheme.typography.labelLarge)
                                    }

                                    if (uiState.hasLinkedSignedInHub) {
                                        FilledTonalButton(
                                            onClick = { viewModel.onEvent(QrWifiChangeEvent.UseLinkedHub) },
                                            enabled = !uiState.isBusy,
                                            shape = RoundedCornerShape(16.dp),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(48.dp)
                                                .testTag("qr_wifi_use_linked_hub_button")
                                        ) {
                                            Icon(Icons.Filled.Router, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text("Use My Linked Hub (${uiState.linkedHubSerial})")
                                        }
                                    }
                                }
                            }
                        }

                        QrWifiChangeStep.VERIFY_OWNER -> {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(24.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                            ) {
                                Column(
                                    modifier = Modifier.padding(20.dp),
                                    verticalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(46.dp)
                                                .clip(RoundedCornerShape(14.dp))
                                                .background(MaterialTheme.colorScheme.primaryContainer),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.VerifiedUser,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onPrimaryContainer
                                            )
                                        }
                                        Column {
                                            Text(
                                                text = "Confirm Hub Owner",
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Text(
                                                text = "Hub ${uiState.hubSerial} • Owner: ${uiState.maskedOwnerEmail}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.primary,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }

                                    Text(
                                        text = if (uiState.isSignedInAsHubOwner) {
                                            "Confirm your FloSync account password to unlock Wi-Fi credential updates for this Hub."
                                        } else {
                                            "Enter the registered Hub owner's email (${uiState.maskedOwnerEmail}) and FloSync account password to unlock Wi-Fi updates. Your account will not remain signed in on this phone."
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )

                                    OutlinedTextField(
                                        value = uiState.ownerEmailInput,
                                        onValueChange = { viewModel.onEvent(QrWifiChangeEvent.OwnerEmailChanged(it)) },
                                        enabled = !uiState.isSignedInAsHubOwner && !uiState.isBusy,
                                        label = { Text("Registered Owner Email") },
                                        leadingIcon = { Icon(Icons.Filled.Email, contentDescription = null) },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                                        singleLine = true,
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("qr_wifi_owner_email_input")
                                    )

                                    OutlinedTextField(
                                        value = uiState.ownerPasswordInput,
                                        onValueChange = { viewModel.onEvent(QrWifiChangeEvent.OwnerPasswordChanged(it)) },
                                        enabled = !uiState.isBusy,
                                        label = { Text("FloSync Account Password") },
                                        leadingIcon = { Icon(Icons.Filled.Lock, contentDescription = null) },
                                        trailingIcon = {
                                            IconButton(onClick = { showOwnerPassword = !showOwnerPassword }) {
                                                Icon(
                                                    imageVector = if (showOwnerPassword) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                                    contentDescription = "Toggle password visibility"
                                                )
                                            }
                                        },
                                        visualTransformation = if (showOwnerPassword) VisualTransformation.None else PasswordVisualTransformation(),
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                        singleLine = true,
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("qr_wifi_owner_password_input")
                                    )

                                    Button(
                                        onClick = { viewModel.onEvent(QrWifiChangeEvent.VerifyOwnerAccount) },
                                        enabled = !uiState.isBusy && uiState.ownerEmailInput.isNotBlank() && uiState.ownerPasswordInput.isNotBlank(),
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(50.dp)
                                            .testTag("qr_wifi_verify_owner_button")
                                    ) {
                                        Text("Verify Owner & Unlock Wi-Fi", style = MaterialTheme.typography.labelLarge)
                                    }

                                    TextButton(
                                        onClick = { viewModel.onEvent(QrWifiChangeEvent.SendAccountPasswordReset) },
                                        enabled = !uiState.isBusy,
                                        modifier = Modifier
                                            .align(Alignment.CenterHorizontally)
                                            .testTag("qr_wifi_forgot_account_password_button")
                                    ) {
                                        Text("Forgot FloSync password? Send free reset email")
                                    }
                                }
                            }
                        }

                        QrWifiChangeStep.UPDATE_WIFI -> {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(24.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                            ) {
                                Column(
                                    modifier = Modifier.padding(20.dp),
                                    verticalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    Text(
                                        text = "Set New Hub Wi-Fi",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "Owner verified for Hub ${uiState.hubSerial}. Choose a 2.4 GHz network and enter its new Wi-Fi password.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )

                                    if (uiState.availableNetworks.isNotEmpty()) {
                                        Text(
                                            text = "Nearby 2.4 GHz Networks",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            uiState.availableNetworks.forEach { ssid ->
                                                FilterChip(
                                                    selected = uiState.targetWifiSsid == ssid,
                                                    onClick = { viewModel.onEvent(QrWifiChangeEvent.SelectNetwork(ssid)) },
                                                    label = { Text(ssid) }
                                                )
                                            }
                                        }
                                    }

                                    OutlinedTextField(
                                        value = uiState.targetWifiSsid,
                                        onValueChange = { viewModel.onEvent(QrWifiChangeEvent.WifiSsidChanged(it)) },
                                        label = { Text("Home 2.4 GHz Wi-Fi Name (SSID)") },
                                        leadingIcon = { Icon(Icons.Filled.Wifi, contentDescription = null) },
                                        singleLine = true,
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("qr_wifi_new_ssid_input")
                                    )

                                    OutlinedTextField(
                                        value = uiState.targetWifiPassword,
                                        onValueChange = { viewModel.onEvent(QrWifiChangeEvent.WifiPasswordChanged(it)) },
                                        label = { Text("Wi-Fi Password") },
                                        leadingIcon = { Icon(Icons.Filled.Lock, contentDescription = null) },
                                        trailingIcon = {
                                            IconButton(onClick = { showWifiPassword = !showWifiPassword }) {
                                                Icon(
                                                    imageVector = if (showWifiPassword) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                                    contentDescription = "Toggle password visibility"
                                                )
                                            }
                                        },
                                        visualTransformation = if (showWifiPassword) VisualTransformation.None else PasswordVisualTransformation(),
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                        singleLine = true,
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("qr_wifi_new_pass_input")
                                    )

                                    OutlinedButton(
                                        onClick = {
                                            scanningHomeWifiQr = true
                                            val granted = ContextCompat.checkSelfPermission(
                                                context,
                                                Manifest.permission.CAMERA
                                            ) == PackageManager.PERMISSION_GRANTED
                                            if (granted) showScanner = true
                                            else cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                        },
                                        enabled = !uiState.isBusy,
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(44.dp)
                                            .testTag("qr_wifi_scan_home_wifi_qr_button")
                                    ) {
                                        Icon(Icons.Filled.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Scan Router / Share Wi-Fi QR to Auto-Fill", style = MaterialTheme.typography.labelMedium)
                                    }

                                    Button(
                                        onClick = { viewModel.onEvent(QrWifiChangeEvent.SubmitNewWifi) },
                                        enabled = !uiState.isBusy && uiState.targetWifiSsid.isNotBlank(),
                                        shape = RoundedCornerShape(16.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(52.dp)
                                            .testTag("qr_wifi_submit_button")
                                    ) {
                                        Text("Save New Wi-Fi to Hub", style = MaterialTheme.typography.labelLarge)
                                    }
                                }
                            }
                        }

                        QrWifiChangeStep.SUCCESS -> {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(24.dp),
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                            ) {
                                Column(
                                    modifier = Modifier.padding(24.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.CheckCircle,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(56.dp)
                                    )
                                    Text(
                                        text = "Hub Wi-Fi Updated!",
                                        style = MaterialTheme.typography.headlineSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "Hub ${uiState.hubSerial} is now reconnecting to \"${uiState.targetWifiSsid}\". Your account ownership, calibration, and schedules remain unchanged.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        textAlign = TextAlign.Center
                                    )
                                    Button(
                                        onClick = onNavigateBack,
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(50.dp)
                                            .testTag("qr_wifi_done_button")
                                    ) {
                                        Text("Done", style = MaterialTheme.typography.labelLarge)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
