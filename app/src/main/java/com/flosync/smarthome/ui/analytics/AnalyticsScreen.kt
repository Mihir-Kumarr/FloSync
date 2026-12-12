package com.flosync.smarthome.ui.analytics

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Loop
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AnalyticsScreen(
    analyticsViewModel: AnalyticsViewModel = viewModel()
) {
    val uiState by analyticsViewModel.uiState.collectAsState()
    val haptic = LocalHapticFeedback.current
    var showPowerConfigDialog by remember { mutableStateOf(false) }

    if (showPowerConfigDialog) {
        PowerSettingsDialog(
            initialWattage = uiState.motorWattageWatts,
            initialRate = uiState.electricityRatePerKwh,
            initialCurrency = uiState.currencySymbol,
            onDismiss = { showPowerConfigDialog = false },
            onSave = { watts, rate, currency ->
                showPowerConfigDialog = false
                analyticsViewModel.onEvent(
                    AnalyticsEvent.UpdatePowerConfig(watts, rate, currency)
                )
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
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 1. Range Selector & Motor Power Chip
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SingleChoiceSegmentedButtonRow(
                        modifier = Modifier.testTag("analytics_range_toggle")
                    ) {
                        listOf(7, 14).forEachIndexed { idx, days ->
                            SegmentedButton(
                                selected = uiState.rangeDays == days,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    analyticsViewModel.onEvent(AnalyticsEvent.SelectRange(days))
                                },
                                shape = SegmentedButtonDefaults.itemShape(idx, 2),
                                modifier = Modifier.testTag("analytics_range_${days}d")
                            ) {
                                Text("${days}D", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }

                    AssistChip(
                        onClick = { showPowerConfigDialog = true },
                        label = {
                            Text(
                                text = "${uiState.motorWattageWatts}W • ${uiState.currencySymbol}${
                                    String.format(Locale.getDefault(), "%.1f", uiState.electricityRatePerKwh)
                                }/kWh",
                                style = MaterialTheme.typography.labelMedium
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Filled.Tune,
                                contentDescription = "Configure motor wattage and tariff",
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        modifier = Modifier.testTag("analytics_power_config_chip")
                    )
                }
            }

            // 2. 2x2 Summary KPI Bento Grid
            item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        KpiMetricCard(
                            icon = Icons.Filled.WaterDrop,
                            label = "Water Pumped",
                            value = "${formatNumber(uiState.totalLiters)} L",
                            subtitle = "Last ${uiState.rangeDays} days",
                            accentPrimary = true,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        )
                        KpiMetricCard(
                            icon = Icons.Filled.Bolt,
                            label = "Est. Energy & Cost",
                            value = "${uiState.currencySymbol}${String.format(Locale.getDefault(), "%.2f", uiState.totalCost)}",
                            subtitle = "${String.format(Locale.getDefault(), "%.2f", uiState.totalEnergyKwh)} kWh",
                            accentPrimary = false,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        KpiMetricCard(
                            icon = Icons.Filled.Schedule,
                            label = "Motor Run Time",
                            value = formatRunHours(uiState.totalRunSeconds),
                            subtitle = "Avg ${
                                if (uiState.totalFillCycles > 0) formatRunHours(uiState.totalRunSeconds / uiState.totalFillCycles)
                                else "0m"
                            } / fill",
                            accentPrimary = false,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        )
                        KpiMetricCard(
                            icon = Icons.Filled.Loop,
                            label = "Fill Cycles",
                            value = "${uiState.totalFillCycles}",
                            subtitle = "Tank ${uiState.tankCapacity} L",
                            accentPrimary = false,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        )
                    }
                }
            }

            // 3. Interactive Daily Bar Chart Card
            item {
                DailyUsageChartCard(
                    points = uiState.dailyPoints,
                    selectedDayIndex = uiState.selectedDayIndex,
                    metric = uiState.selectedMetric,
                    currencySymbol = uiState.currencySymbol,
                    onMetricChange = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        analyticsViewModel.onEvent(AnalyticsEvent.SelectMetric(it))
                    },
                    onSelectDay = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        analyticsViewModel.onEvent(AnalyticsEvent.SelectDay(it))
                    }
                )
            }

            // 4. Recent Fill Sessions or Friendly Empty State
            item {
                Text(
                    text = "Recorded Fill Sessions",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                )
            }

            if (!uiState.hasAnyData) {
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(24.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.BarChart,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                            Text(
                                text = "No Fill History Recorded Yet",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "FloSync automatically records water pumped, run duration, and estimated energy cost each time your pump completes a cycle — no firmware update required.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            } else {
                items(uiState.recentSessions, key = { it.id }) { session ->
                    SessionHistoryRow(
                        session = session,
                        wattageWatts = uiState.motorWattageWatts,
                        ratePerKwh = uiState.electricityRatePerKwh,
                        currencySymbol = uiState.currencySymbol
                    )
                }
            }
        }
    }
}

@Composable
private fun KpiMetricCard(
    icon: ImageVector,
    label: String,
    value: String,
    subtitle: String,
    accentPrimary: Boolean,
    modifier: Modifier = Modifier
) {
    val colorScheme = MaterialTheme.colorScheme
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(22.dp),
        color = if (accentPrimary) colorScheme.primaryContainer.copy(alpha = 0.6f) else colorScheme.surfaceContainerLow,
        border = BorderStroke(
            1.dp,
            if (accentPrimary) colorScheme.primary.copy(alpha = 0.3f) else colorScheme.outlineVariant.copy(alpha = 0.35f)
        )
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
                    .clip(RoundedCornerShape(11.dp))
                    .background(if (accentPrimary) colorScheme.primary else colorScheme.secondaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (accentPrimary) colorScheme.onPrimary else colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(19.dp)
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            Column {
                Text(
                    text = value,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = colorScheme.onSurfaceVariant
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = colorScheme.primary
                )
            }
        }
    }
}

@Composable
private fun DailyUsageChartCard(
    points: List<DailyUsagePoint>,
    selectedDayIndex: Int,
    metric: AnalyticsChartMetric,
    currencySymbol: String,
    onMetricChange: (AnalyticsChartMetric) -> Unit,
    onSelectDay: (Int) -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val selectedPoint = points.getOrNull(selectedDayIndex)
    val maxVal = remember(points, metric) {
        val raw = when (metric) {
            AnalyticsChartMetric.WATER -> points.maxOfOrNull { it.litersPumped.toDouble() } ?: 0.0
            AnalyticsChartMetric.ENERGY -> points.maxOfOrNull { it.energyKwh } ?: 0.0
        }
        raw.coerceAtLeast(1.0)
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
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Daily Usage Trend",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = colorScheme.onSurface
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AnalyticsChartMetric.entries.forEach { m ->
                        FilterChip(
                            selected = metric == m,
                            onClick = { onMetricChange(m) },
                            label = { Text(m.label, style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.testTag("analytics_metric_${m.name.lowercase()}")
                        )
                    }
                }
            }

            if (selectedPoint != null) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = selectedPoint.fullDateLabel,
                                style = MaterialTheme.typography.labelMedium,
                                color = colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "${formatNumber(selectedPoint.litersPumped)} L • ${formatRunHours(selectedPoint.runSeconds)}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = colorScheme.onSurface
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = "${String.format(Locale.getDefault(), "%.2f", selectedPoint.energyKwh)} kWh",
                                style = MaterialTheme.typography.labelMedium,
                                color = colorScheme.primary,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "$currencySymbol${String.format(Locale.getDefault(), "%.2f", selectedPoint.cost)} (${selectedPoint.fillCycles} fills)",
                                style = MaterialTheme.typography.labelSmall,
                                color = colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Interactive Bar Columns
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(168.dp),
                horizontalArrangement = Arrangement.spacedBy(if (points.size > 7) 4.dp else 8.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                points.forEachIndexed { index, point ->
                    val rawVal = when (metric) {
                        AnalyticsChartMetric.WATER -> point.litersPumped.toDouble()
                        AnalyticsChartMetric.ENERGY -> point.energyKwh
                    }
                    val targetFraction = (rawVal / maxVal).toFloat().coerceIn(0f, 1f)
                    val animatedFraction by animateFloatAsState(
                        targetValue = if (rawVal > 0.0) targetFraction.coerceAtLeast(0.08f) else 0.03f,
                        animationSpec = tween(420),
                        label = "analytics_bar_$index"
                    )
                    val isSelected = index == selectedDayIndex

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onSelectDay(index) }
                            .padding(vertical = 2.dp)
                            .testTag("analytics_bar_$index"),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Bottom
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            contentAlignment = Alignment.BottomCenter
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(if (points.size > 7) 0.78f else 0.65f)
                                    .fillMaxHeight(animatedFraction)
                                    .clip(RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp, bottomStart = 4.dp, bottomEnd = 4.dp))
                                    .background(
                                        if (isSelected) {
                                            Brush.verticalGradient(
                                                listOf(colorScheme.primary, colorScheme.tertiary)
                                            )
                                        } else {
                                            Brush.verticalGradient(
                                                listOf(
                                                    colorScheme.primary.copy(alpha = 0.42f),
                                                    colorScheme.primary.copy(alpha = 0.22f)
                                                )
                                            )
                                        }
                                    )
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = point.dayLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                            color = if (isSelected) colorScheme.primary else colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SessionHistoryRow(
    session: RecordedFillSession,
    wattageWatts: Int,
    ratePerKwh: Double,
    currencySymbol: String
) {
    val colorScheme = MaterialTheme.colorScheme
    val fmt = remember { SimpleDateFormat("MMM d, hh:mm a", Locale.getDefault()) }
    val kwh = (session.durationSec / 3600.0) * (wattageWatts / 1000.0)
    val cost = kwh * ratePerKwh

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, colorScheme.outlineVariant.copy(alpha = 0.3f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.WaterDrop,
                    contentDescription = null,
                    tint = colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(20.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "+${formatNumber(session.litersPumped)} L (${session.startLevel}% → ${session.endLevel}%)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = colorScheme.onSurface
                )
                Text(
                    text = "${fmt.format(Date(session.timestampMs))} • ${session.source}",
                    style = MaterialTheme.typography.bodySmall,
                    color = colorScheme.onSurfaceVariant
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = formatRunHours(session.durationSec),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = colorScheme.primary
                )
                Text(
                    text = "$currencySymbol${String.format(Locale.getDefault(), "%.2f", cost)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun PowerSettingsDialog(
    initialWattage: Int,
    initialRate: Double,
    initialCurrency: String,
    onDismiss: () -> Unit,
    onSave: (Int, Double, String) -> Unit
) {
    var wattageText by remember { mutableStateOf(initialWattage.toString()) }
    var rateText by remember { mutableStateOf(String.format(Locale.US, "%.2f", initialRate)) }
    var currencyText by remember { mutableStateOf(initialCurrency) }

    val presets = listOf(
        "0.5 HP" to 370,
        "1 HP" to 750,
        "1.5 HP" to 1100,
        "2 HP" to 1500
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Motor Power & Tariff", style = MaterialTheme.typography.headlineSmall) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Used to estimate electricity usage (kWh) and cost from pump run time.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    presets.forEach { (label, watts) ->
                        FilterChip(
                            selected = wattageText.toIntOrNull() == watts,
                            onClick = { wattageText = watts.toString() },
                            label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                OutlinedTextField(
                    value = wattageText,
                    onValueChange = { wattageText = it.filter { ch -> ch.isDigit() }.take(5) },
                    label = { Text("Motor Wattage (W)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("analytics_wattage_input")
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = currencyText,
                        onValueChange = { currencyText = it.take(3) },
                        label = { Text("Currency") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(0.35f)
                    )
                    OutlinedTextField(
                        value = rateText,
                        onValueChange = { rateText = it.filter { ch -> ch.isDigit() || ch == '.' }.take(6) },
                        label = { Text("Rate per kWh") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(0.65f)
                            .testTag("analytics_rate_input")
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val watts = wattageText.toIntOrNull()?.coerceIn(100, 10_000) ?: 750
                    val rate = rateText.toDoubleOrNull()?.coerceIn(0.0, 500.0) ?: 8.0
                    onSave(watts, rate, currencyText.trim().ifBlank { "₹" })
                },
                modifier = Modifier.testTag("analytics_save_power_button")
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

private fun formatRunHours(totalSeconds: Long): String {
    val safe = totalSeconds.coerceAtLeast(0L)
    val hrs = safe / 3600
    val mins = (safe % 3600) / 60
    val secs = safe % 60
    return when {
        hrs > 0 -> "${hrs}h ${mins}m"
        mins > 0 -> "${mins}m ${secs}s"
        else -> "${secs}s"
    }
}

private fun formatNumber(value: Int): String = String.format(Locale.getDefault(), "%,d", value)
