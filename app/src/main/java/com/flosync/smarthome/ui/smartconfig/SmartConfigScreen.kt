package com.flosync.smarthome.ui.smartconfig

import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel

@Composable
fun SmartConfigScreen(
    viewModel: SmartConfigViewModel = viewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current

    LaunchedEffect(uiState.error) {
        uiState.error?.let {
            Toast.makeText(context, it, Toast.LENGTH_LONG).show()
            viewModel.onEvent(SmartConfigEvent.ClearMessages)
        }
    }
    LaunchedEffect(uiState.successMessage) {
        uiState.successMessage?.let {
            Toast.makeText(context, it, Toast.LENGTH_LONG).show()
            viewModel.onEvent(SmartConfigEvent.ClearMessages)
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = Color.Transparent
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("SmartConfig Setup", style = MaterialTheme.typography.headlineSmall)
            Spacer(modifier = Modifier.height(16.dp))
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Step 1: Put your FloSync device into SmartConfig mode (e.g., by pressing its button).", fontWeight = FontWeight.Bold)
                    Text("Step 2: Ensure your phone is connected to your home Wi-Fi, or enter the Wi-Fi name manually below.", style = MaterialTheme.typography.bodyMedium)
                }
            }
            Spacer(modifier = Modifier.height(24.dp))

            // --- NEW: Manual SSID Input Field ---
            OutlinedTextField(
                value = uiState.manualSsid,
                onValueChange = { viewModel.onEvent(SmartConfigEvent.OnManualSsidChange(it)) },
                label = { Text("Wi-Fi Name (SSID)") },
                placeholder = { Text("Current: ${uiState.currentSsid}") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(16.dp))

            OutlinedTextField(
                value = uiState.password,
                onValueChange = { viewModel.onEvent(SmartConfigEvent.OnPasswordChange(it)) },
                label = { Text("Enter Wi-Fi Password") },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(24.dp))

            Button(
                onClick = { viewModel.onEvent(SmartConfigEvent.SendCredentials) },
                enabled = !uiState.isProvisioning,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (uiState.isProvisioning) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp))
                } else {
                    Text("Send Credentials")
                }
            }
        }
    }
}
