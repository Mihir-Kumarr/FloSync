package com.flosync.smarthome.ui.calibration

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoMode
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Height
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.flosync.smarthome.R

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
        val sensorBottomInt = uiState.sensorToBottom.toIntOrNull() ?: 0
        val usableHeightInt = uiState.usableHeight.toIntOrNull() ?: 0
        val clearanceCm = (sensorBottomInt - usableHeightInt).coerceAtLeast(0)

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
                // 1. Tank Measurement Diagram Card
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "Tank Measurement Guide",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.align(Alignment.Start)
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        TankIllustration()
                    }
                }

                // 2. Standardized Sonar Calibration Card (Sensor-to-Bottom & Usable Height)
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
                        SectionHeaderRow(
                            icon = Icons.Filled.Height,
                            title = "Sonar Calibration",
                            subtitle = "Standardized tank geometry synced with Hub EEPROM"
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            OutlinedTextField(
                                value = uiState.sensorToBottom,
                                onValueChange = { viewModel.onEvent(CalibrationEvent.OnSensorToBottomChange(it)) },
                                label = { Text("Sensor to Bottom") },
                                suffix = { Text("cm") },
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("calibration_sensor_to_bottom_input")
                            )
                            OutlinedTextField(
                                value = uiState.usableHeight,
                                onValueChange = { viewModel.onEvent(CalibrationEvent.OnUsableHeightChange(it)) },
                                label = { Text("Usable Height") },
                                suffix = { Text("cm") },
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("calibration_usable_height_input")
                            )
                        }

                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Full-tank top clearance",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                                Text(
                                    text = "$clearanceCm cm",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                            }
                        }

                        OutlinedTextField(
                            value = uiState.tankCapacity,
                            onValueChange = { viewModel.onEvent(CalibrationEvent.OnTankCapacityChange(it)) },
                            label = { Text("Total Tank Capacity") },
                            leadingIcon = { Icon(Icons.Filled.WaterDrop, contentDescription = null) },
                            suffix = { Text("Liters") },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("calibration_capacity_input")
                        )
                    }
                }

                // 3. Automation Thresholds Card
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
                        SectionHeaderRow(
                            icon = Icons.Filled.AutoMode,
                            title = "Automation Thresholds",
                            subtitle = "Used when Auto-Mode is active on Dashboard"
                        )

                        ConfigSlider(
                            label = "Start Pump Below",
                            value = uiState.minWaterLevel,
                            onValueChange = { viewModel.onEvent(CalibrationEvent.OnMinLevelChange(it)) },
                            range = 0f..100f
                        )

                        ConfigSlider(
                            label = "Stop Pump At",
                            value = uiState.maxWaterLevel,
                            onValueChange = { viewModel.onEvent(CalibrationEvent.OnMaxLevelChange(it)) },
                            range = 0f..100f
                        )
                    }
                }

                // 4. Configurable Dry Run Protection Card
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
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Box(modifier = Modifier.weight(1f)) {
                                SectionHeaderRow(
                                    icon = Icons.Filled.Shield,
                                    title = "Dry Run Protection",
                                    subtitle = "Stop pump if water level fails to rise"
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Switch(
                                checked = uiState.dryRunEnabled,
                                onCheckedChange = { viewModel.onEvent(CalibrationEvent.OnDryRunEnabledChange(it)) },
                                modifier = Modifier.testTag("dry_run_enabled_switch")
                            )
                        }

                        AnimatedVisibility(visible = uiState.dryRunEnabled) {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    OutlinedTextField(
                                        value = uiState.dryRunTimeoutSec,
                                        onValueChange = { viewModel.onEvent(CalibrationEvent.OnDryRunTimeoutChange(it)) },
                                        label = { Text("Check Window") },
                                        suffix = { Text("sec") },
                                        singleLine = true,
                                        shape = RoundedCornerShape(14.dp),
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("dry_run_timeout_input")
                                    )
                                    OutlinedTextField(
                                        value = uiState.dryRunMinRisePct,
                                        onValueChange = { viewModel.onEvent(CalibrationEvent.OnDryRunMinRiseChange(it)) },
                                        label = { Text("Min Rise") },
                                        suffix = { Text("%") },
                                        singleLine = true,
                                        shape = RoundedCornerShape(14.dp),
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("dry_run_min_rise_input")
                                    )
                                }

                                OutlinedTextField(
                                    value = uiState.dryRunRetryCooldownSec,
                                    onValueChange = { viewModel.onEvent(CalibrationEvent.OnDryRunCooldownChange(it)) },
                                    label = { Text("Auto-Retry Cooldown") },
                                    suffix = { Text("sec") },
                                    supportingText = {
                                        Text(
                                            "If water rises less than ${uiState.dryRunMinRisePct.ifBlank { "2" }}% in ${uiState.dryRunTimeoutSec.ifBlank { "60" }}s, pump stops, waits ${uiState.dryRunRetryCooldownSec.ifBlank { "300" }}s, retries once, then locks in Fault if still dry."
                                        )
                                    },
                                    singleLine = true,
                                    shape = RoundedCornerShape(14.dp),
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("dry_run_cooldown_input")
                                )
                            }
                        }
                    }
                }

                Button(
                    onClick = { viewModel.onEvent(CalibrationEvent.SaveChanges) },
                    enabled = !uiState.isSaving,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("save_calibration_button")
                ) {
                    if (uiState.isSaving) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            color = MaterialTheme.colorScheme.onPrimary,
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Save & Sync to Hub", style = MaterialTheme.typography.labelLarge)
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun SectionHeaderRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(20.dp)
            )
        }
        Column {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun TankIllustration() {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest
    ) {
        Image(
            painter = painterResource(id = R.drawable.tank),
            contentDescription = "Tank Calibration Diagram",
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 210.dp)
                .padding(12.dp),
            contentScale = ContentScale.Fit
        )
    }
}

@Composable
fun ConfigSlider(
    label: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    range: ClosedFloatingPointRange<Float>
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Surface(
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.secondaryContainer
            ) {
                Text(
                    text = "${value.toInt()}%",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                )
            }
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            steps = 99
        )
    }
}