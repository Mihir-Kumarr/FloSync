package com.flosync.smarthome.ui.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.WifiTethering
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Router
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.WifiTethering
import androidx.compose.ui.graphics.vector.ImageVector

sealed class DrawerNavItem(
    val route: String,
    val icon: ImageVector,
    val unselectedIcon: ImageVector,
    val title: String
) {
    object Dashboard : DrawerNavItem(
        route = "dashboard",
        icon = Icons.Filled.Dashboard,
        unselectedIcon = Icons.Outlined.Dashboard,
        title = "Dashboard"
    )

    object Scheduler : DrawerNavItem(
        route = "scheduler",
        icon = Icons.Filled.Schedule,
        unselectedIcon = Icons.Outlined.Schedule,
        title = "Timer & Scheduler"
    )

    object Logs : DrawerNavItem(
        route = "logs",
        icon = Icons.AutoMirrored.Filled.ReceiptLong,
        unselectedIcon = Icons.AutoMirrored.Outlined.ReceiptLong,
        title = "Activity Logs"
    )

    object Users : DrawerNavItem(
        route = "users",
        icon = Icons.Filled.Group,
        unselectedIcon = Icons.Outlined.Group,
        title = "User Management"
    )

    object Settings : DrawerNavItem(
        route = "settings",
        icon = Icons.Filled.Router,
        unselectedIcon = Icons.Outlined.Router,
        title = "Hub Diagnostics"
    )

    object DeviceCalibration : DrawerNavItem(
        route = "calibration",
        icon = Icons.Filled.Tune,
        unselectedIcon = Icons.Outlined.Tune,
        title = "Calibration & Safety"
    )

    object SmartConfig : DrawerNavItem(
        route = "smart_config",
        icon = Icons.Filled.WifiTethering,
        unselectedIcon = Icons.Outlined.WifiTethering,
        title = "SmartConfig Setup"
    )

    object Logout : DrawerNavItem(
        route = "logout",
        icon = Icons.AutoMirrored.Filled.Logout,
        unselectedIcon = Icons.AutoMirrored.Filled.Logout,
        title = "Logout"
    )
}
