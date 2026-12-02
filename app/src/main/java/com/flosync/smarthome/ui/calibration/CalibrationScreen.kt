package com.flosync.smarthome.ui.calibration

import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.flosync.smarthome.R
import com.flosync.smarthome.ui.theme.FloSyncTheme

@Composable
fun CalibrationScreen(
    viewModel: CalibrationViewModel = viewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current

    LaunchedEffect(uiState.error) {
        uiState.error?.let {
            Toast.makeText(context, it, Toast.LENGTH_LONG).show()
            viewModel.onEvent(CalibrationEvent.ClearMessages)
        }
    }
    LaunchedEffect(uiState.successMessage) {
        uiState.successMessage?.let {
            Toast.makeText(context, it, Toast.LENGTH_LONG).show()
            viewModel.onEvent(CalibrationEvent.ClearMessages)
        }
    }

    if (uiState.isLoading) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
    } else {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("Device Calibration", style = MaterialTheme.typography.headlineSmall)
            Spacer(modifier = Modifier.height(24.dp))

            TankIllustration()

            Spacer(modifier = Modifier.height(24.dp))

            ConfigInputs(uiState = uiState, onEvent = viewModel::onEvent)

            Spacer(modifier = Modifier.height(24.dp))

            Button(
                onClick = { viewModel.onEvent(CalibrationEvent.SaveChanges) },
                enabled = !uiState.isSaving,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (uiState.isSaving) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp))
                } else {
                    Text("Save Configuration")
                }
            }
        }
    }
}

@Composable
fun TankIllustration() {
    Image(
        painter = painterResource(id = R.drawable.tank),
        contentDescription = "Tank Illustration",
        modifier = Modifier
            .fillMaxWidth(0.8f)
            .aspectRatio(4f / 3f),
        contentScale = ContentScale.Fit
    )
}

@Composable
fun ConfigInputs(uiState: CalibrationUiState, onEvent: (CalibrationEvent) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("Sonar Calibration", fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            OutlinedTextField(
                value = uiState.minDist,
                onValueChange = { onEvent(CalibrationEvent.OnMinDistChange(it)) },
                label = { Text("Full Dist (cm)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                value = uiState.maxDist,
                onValueChange = { onEvent(CalibrationEvent.OnMaxDistChange(it)) },
                label = { Text("Empty Dist (cm)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.weight(1f)
            )
        }

        // --- NEW: Tank Capacity Input ---
        OutlinedTextField(
            value = uiState.tankCapacity,
            onValueChange = { onEvent(CalibrationEvent.OnTankCapacityChange(it)) },
            label = { Text("Total Tank Capacity (Liters)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(modifier = Modifier.height(16.dp))
        Text("Automation Levels", fontWeight = FontWeight.Bold)
        ConfigSlider(
            label = "Motor ON Level (%)",
            value = uiState.minWaterLevel,
            onValueChange = { onEvent(CalibrationEvent.OnMinLevelChange(it)) },
            range = 0f..100f
        )
        ConfigSlider(
            label = "Motor OFF Level (%)",
            value = uiState.maxWaterLevel,
            onValueChange = { onEvent(CalibrationEvent.OnMaxLevelChange(it)) },
            range = 0f..100f
        )
    }
}

@Composable
fun ConfigSlider(label: String, value: Float, onValueChange: (Float) -> Unit, range: ClosedFloatingPointRange<Float>) {
    Column {
        Text("$label: ${value.toInt()}%")
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            steps = 99
        )
    }
}