package com.flosync.smarthome.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BrightnessAuto
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.flosync.smarthome.R
import com.flosync.smarthome.alerts.AlertPreferences
import com.flosync.smarthome.alerts.AlertsScreen
import com.flosync.smarthome.alerts.FloSyncAlertNotifier
import com.flosync.smarthome.alerts.HubStatusAlertWorker
import com.flosync.smarthome.ui.account.AccountScreen
import com.flosync.smarthome.ui.analytics.AnalyticsScreen
import com.flosync.smarthome.ui.calibration.CalibrationScreen
import com.flosync.smarthome.ui.common.AppBackground
import com.flosync.smarthome.ui.common.FloSyncBrandLockup
import com.flosync.smarthome.ui.dashboard.DashboardScreen
import com.flosync.smarthome.ui.localcontrol.LocalControlScreen
import com.flosync.smarthome.ui.logs.LogsScreen
import com.flosync.smarthome.ui.navigation.DrawerNavItem
import com.flosync.smarthome.ui.schedule.ScheduleScreen
import com.flosync.smarthome.ui.settings.SettingsScreen
import com.flosync.smarthome.ui.smartconfig.SmartConfigScreen
import com.flosync.smarthome.ui.theme.ThemeMode
import com.flosync.smarthome.ui.users.UsersScreen
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    onLogout: () -> Unit,
    onOpenQrWifiChange: () -> Unit = {},
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    onThemeModeChange: (ThemeMode) -> Unit = {},
    mainViewModel: MainViewModel = viewModel()
) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination

    LaunchedEffect(Unit) {
        FloSyncAlertNotifier.ensureChannels(context)
        HubStatusAlertWorker.schedule(context)
    }

    val userName by mainViewModel.userName.collectAsState()
    val userEmail by mainViewModel.userEmail.collectAsState()

    val monitorItems = listOf(
        DrawerNavItem.Dashboard,
        DrawerNavItem.Analytics,
        DrawerNavItem.Scheduler,
        DrawerNavItem.Alerts,
        DrawerNavItem.Logs
    )
    val hardwareItems = listOf(
        DrawerNavItem.LocalControl,
        DrawerNavItem.Settings,
        DrawerNavItem.DeviceCalibration,
        DrawerNavItem.Users,
        DrawerNavItem.Account,
        DrawerNavItem.SmartConfig
    )
    val allItems = monitorItems + hardwareItems
    val activeItem = allItems.firstOrNull { item ->
        currentDestination?.hierarchy?.any { it.route == item.route } == true
    } ?: DrawerNavItem.Dashboard

    fun navigateTo(item: DrawerNavItem) {
        scope.launch { drawerState.close() }
        navController.navigate(item.route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                drawerShape = RoundedCornerShape(topEnd = 28.dp, bottomEnd = 28.dp),
                modifier = Modifier.widthIn(max = 328.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 12.dp)
                ) {
                    DrawerHeader(userName = userName, userEmail = userEmail)

                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                    )

                    DrawerSectionLabel(title = stringResource(R.string.drawer_section_monitor))
                    monitorItems.forEach { item ->
                        val selected = activeItem.route == item.route
                        NavigationDrawerItem(
                            icon = {
                                Icon(
                                    imageVector = if (selected) item.icon else item.unselectedIcon,
                                    contentDescription = item.title
                                )
                            },
                            label = {
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.labelLarge
                                )
                            },
                            selected = selected,
                            onClick = { navigateTo(item) },
                            modifier = Modifier
                                .padding(NavigationDrawerItemDefaults.ItemPadding)
                                .testTag("drawer_item_${item.route}"),
                            colors = NavigationDrawerItemDefaults.colors(
                                selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                                selectedIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                selectedTextColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                unselectedContainerColor = Color.Transparent
                            )
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    DrawerSectionLabel(title = stringResource(R.string.drawer_section_hardware))
                    hardwareItems.forEach { item ->
                        val selected = activeItem.route == item.route
                        NavigationDrawerItem(
                            icon = {
                                Icon(
                                    imageVector = if (selected) item.icon else item.unselectedIcon,
                                    contentDescription = item.title
                                )
                            },
                            label = {
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.labelLarge
                                )
                            },
                            selected = selected,
                            onClick = { navigateTo(item) },
                            modifier = Modifier
                                .padding(NavigationDrawerItemDefaults.ItemPadding)
                                .testTag("drawer_item_${item.route}"),
                            colors = NavigationDrawerItemDefaults.colors(
                                selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                                selectedIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                selectedTextColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                unselectedContainerColor = Color.Transparent
                            )
                        )
                    }

                    Spacer(modifier = Modifier.weight(1f, fill = true))
                    Spacer(modifier = Modifier.height(16.dp))

                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                    )

                    ThemeModeSelectorCard(
                        selectedMode = themeMode,
                        onModeSelected = onThemeModeChange
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    NavigationDrawerItem(
                        icon = {
                            Icon(
                                imageVector = DrawerNavItem.Logout.icon,
                                contentDescription = DrawerNavItem.Logout.title
                            )
                        },
                        label = {
                            Text(
                                text = DrawerNavItem.Logout.title,
                                style = MaterialTheme.typography.labelLarge
                            )
                        },
                        selected = false,
                        onClick = {
                            scope.launch { drawerState.close() }
                            HubStatusAlertWorker.cancel(context)
                            AlertPreferences(context).clearSnapshot()
                            onLogout()
                        },
                        modifier = Modifier
                            .padding(NavigationDrawerItemDefaults.ItemPadding)
                            .testTag("drawer_item_logout"),
                        colors = NavigationDrawerItemDefaults.colors(
                            unselectedContainerColor = Color.Transparent,
                            unselectedIconColor = MaterialTheme.colorScheme.error,
                            unselectedTextColor = MaterialTheme.colorScheme.error
                        )
                    )

                    Text(
                        text = stringResource(R.string.app_version_label),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .padding(top = 8.dp, bottom = 4.dp)
                            .align(Alignment.CenterHorizontally)
                    )
                }
            }
        }
    ) {
        AppBackground {
            Scaffold(
                containerColor = Color.Transparent,
                contentWindowInsets = WindowInsets.safeDrawing,
                topBar = {
                    TopAppBar(
                        title = {
                            if (activeItem == DrawerNavItem.Dashboard) {
                                FloSyncBrandLockup(
                                    iconSize = 32.dp,
                                    fontSize = 22.sp,
                                    spacing = 10.dp
                                )
                            } else {
                                Text(
                                    text = activeItem.title,
                                    style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        },
                        navigationIcon = {
                            IconButton(
                                onClick = { scope.launch { drawerState.open() } },
                                modifier = Modifier.testTag("open_drawer_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Menu,
                                    contentDescription = stringResource(R.string.cd_open_navigation_drawer)
                                )
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = Color.Transparent,
                            scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainerLow
                        )
                    )
                }
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    NavHost(
                        navController = navController,
                        startDestination = DrawerNavItem.Dashboard.route
                    ) {
                        composable(DrawerNavItem.Dashboard.route) {
                            DashboardScreen(
                                onNavigateToSettings = {
                                    navController.navigate(DrawerNavItem.Settings.route) {
                                        launchSingleTop = true
                                    }
                                },
                                onNavigateToLocalControl = {
                                    navController.navigate(DrawerNavItem.LocalControl.route) {
                                        launchSingleTop = true
                                    }
                                },
                                onNavigateToAlerts = {
                                    navController.navigate(DrawerNavItem.Alerts.route) {
                                        launchSingleTop = true
                                    }
                                }
                            )
                        }
                        composable(DrawerNavItem.Analytics.route) { AnalyticsScreen() }
                        composable(DrawerNavItem.Scheduler.route) { ScheduleScreen() }
                        composable(DrawerNavItem.Alerts.route) { AlertsScreen() }
                        composable(DrawerNavItem.Logs.route) { LogsScreen() }
                        composable(DrawerNavItem.LocalControl.route) { LocalControlScreen() }
                        composable(DrawerNavItem.Users.route) { UsersScreen() }
                        composable(DrawerNavItem.Settings.route) {
                            SettingsScreen(onOpenQrWifiChange = onOpenQrWifiChange)
                        }
                        composable(DrawerNavItem.DeviceCalibration.route) { CalibrationScreen() }
                        composable(DrawerNavItem.Account.route) {
                            AccountScreen(onProfileUpdated = { mainViewModel.refreshUserProfile() })
                        }
                        composable(DrawerNavItem.SmartConfig.route) { SmartConfigScreen() }
                    }
                }
            }
        }
    }
}

@Composable
private fun DrawerSectionLabel(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 24.dp, vertical = 6.dp)
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ThemeModeSelectorCard(
    selectedMode: ThemeMode,
    onModeSelected: (ThemeMode) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.drawer_appearance_title),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = selectedMode.label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        val modes = ThemeMode.entries
        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("theme_mode_segmented_row")
        ) {
            modes.forEachIndexed { index, mode ->
                val icon = when (mode) {
                    ThemeMode.SYSTEM -> Icons.Filled.BrightnessAuto
                    ThemeMode.LIGHT -> Icons.Filled.LightMode
                    ThemeMode.DARK -> Icons.Filled.DarkMode
                }
                SegmentedButton(
                    selected = selectedMode == mode,
                    onClick = { onModeSelected(mode) },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = modes.size),
                    icon = {},
                    modifier = Modifier.testTag("theme_mode_${mode.name.lowercase()}"),
                    colors = SegmentedButtonDefaults.colors(
                        activeContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        activeContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        inactiveContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        inactiveContentColor = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = mode.label,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = mode.label,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun DrawerHeader(userName: String, userEmail: String) {
    val displayName = userName.ifBlank { "FloSync User" }
    val initials = displayName
        .split(" ")
        .filter { it.isNotBlank() }
        .take(2)
        .joinToString("") { it.first().uppercaseChar().toString() }
        .ifBlank { "FS" }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 12.dp)
    ) {
        FloSyncBrandLockup(
            iconSize = 36.dp,
            fontSize = 24.sp,
            spacing = 10.dp
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = stringResource(R.string.drawer_brand_tagline),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(modifier = Modifier.height(18.dp))

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.tertiaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = initials,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                    fontWeight = FontWeight.Bold
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = displayName,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (userEmail.isNotBlank()) {
                    Text(
                        text = userEmail,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
