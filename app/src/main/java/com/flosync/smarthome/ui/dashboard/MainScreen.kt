package com.flosync.smarthome.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.flosync.smarthome.ui.calibration.CalibrationScreen
import com.flosync.smarthome.ui.common.AppBackground
import com.flosync.smarthome.ui.dashboard.DashboardScreen
import com.flosync.smarthome.ui.logs.LogsScreen
import com.flosync.smarthome.ui.navigation.DrawerNavItem
import com.flosync.smarthome.ui.settings.SettingsScreen
import com.flosync.smarthome.ui.smartconfig.SmartConfigScreen
import com.flosync.smarthome.ui.theme.BlueGlow
import com.flosync.smarthome.ui.theme.CyanGlow
import com.flosync.smarthome.ui.users.UsersScreen
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    onLogout: () -> Unit,
    mainViewModel: MainViewModel = viewModel()
) {
    val navController = rememberNavController()
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination

    val userName by mainViewModel.userName.collectAsState()
    val userEmail by mainViewModel.userEmail.collectAsState()

    AppBackground {
        ModalNavigationDrawer(
            drawerState = drawerState,
            drawerContent = {
                ModalDrawerSheet {
                    DrawerHeader(userName = userName, userEmail = userEmail)
                    Divider(modifier = Modifier.padding(vertical = 8.dp))

                    val drawerItems = listOf(
                        DrawerNavItem.Dashboard,
                        DrawerNavItem.Logs,
                        DrawerNavItem.Users,
                        DrawerNavItem.Settings,
                        DrawerNavItem.DeviceCalibration,
                        DrawerNavItem.SmartConfig // Updated item
                    )
                    drawerItems.forEach { item ->
                        NavigationDrawerItem(
                            icon = { Icon(item.icon, contentDescription = null) },
                            label = { Text(item.title) },
                            selected = currentDestination?.hierarchy?.any { it.route == item.route } == true,
                            onClick = {
                                scope.launch { drawerState.close() }
                                navController.navigate(item.route) {
                                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            }
                        )
                    }

                    Spacer(modifier = Modifier.weight(1f))
                    NavigationDrawerItem(
                        icon = { Icon(DrawerNavItem.Logout.icon, contentDescription = null) },
                        label = { Text(DrawerNavItem.Logout.title) },
                        selected = false,
                        onClick = {
                            scope.launch { drawerState.close() }
                            onLogout()
                        }
                    )
                    Text(
                        text = "Version 1.0.0",
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(16.dp).align(Alignment.CenterHorizontally)
                    )
                }
            }
        ) {
            Scaffold(
                topBar = {
                    TopAppBar(
                        title = { GradientTitle() },
                        navigationIcon = {
                            IconButton(onClick = { scope.launch { drawerState.open() } }) {
                                Icon(Icons.Filled.Menu, contentDescription = "Open Navigation Drawer")
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f)
                        )
                    )
                },
            ) { innerPadding ->
                Box(modifier = Modifier.padding(innerPadding)) {
                    NavHost(navController, startDestination = DrawerNavItem.Dashboard.route) {
                        composable(DrawerNavItem.Dashboard.route) {
                            DashboardScreen(
                                onNavigateToSettings = {
                                    navController.navigate(DrawerNavItem.Settings.route) { launchSingleTop = true }
                                }
                            )
                        }
                        composable(DrawerNavItem.Logs.route) { LogsScreen() }
                        composable(DrawerNavItem.Users.route) { UsersScreen() }
                        composable(DrawerNavItem.Settings.route) { SettingsScreen() }
                        composable(DrawerNavItem.DeviceCalibration.route) { CalibrationScreen() }
                        // --- UPDATED: Route to the new, single screen ---
                        composable(DrawerNavItem.SmartConfig.route) { SmartConfigScreen() }
                    }
                }
            }
        }
    }
}

@Composable
fun DrawerHeader(userName: String, userEmail: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp)
    ) {
        GradientTitle(fontSize = MaterialTheme.typography.headlineSmall.fontSize)
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = userName,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = userEmail,
            style = MaterialTheme.typography.bodyMedium
        )
    }
}

@Composable
fun GradientTitle(fontSize: androidx.compose.ui.unit.TextUnit = MaterialTheme.typography.titleLarge.fontSize) {
    val gradientColors = listOf(CyanGlow, BlueGlow)
    Text(
        text = "FloSync",
        style = TextStyle(
            brush = Brush.linearGradient(colors = gradientColors),
            fontWeight = FontWeight.Bold,
            fontSize = fontSize
        )
    )
}
