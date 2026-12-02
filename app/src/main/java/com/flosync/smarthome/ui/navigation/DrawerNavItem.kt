package com.flosync.smarthome.ui.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.ui.graphics.vector.ImageVector

sealed class DrawerNavItem(val route: String, val icon: ImageVector, val title: String) {
    object Dashboard : DrawerNavItem("dashboard", Icons.Default.Dashboard, "Dashboard")
    object Logs : DrawerNavItem("logs", Icons.Default.List, "Logs")
    object Users : DrawerNavItem("users", Icons.Default.People, "User Management")
    object Settings : DrawerNavItem("settings", Icons.Default.Settings, "Device Pairing")
    object DeviceCalibration : DrawerNavItem("calibration", Icons.Default.Tune, "Device Calibration")
    // --- NEW: A single, clear route for SmartConfig ---
    object SmartConfig : DrawerNavItem("smart_config", Icons.Default.WifiTethering, "SmartConfig Setup")
    object Logout : DrawerNavItem("logout", Icons.Default.Logout, "Logout")
}
