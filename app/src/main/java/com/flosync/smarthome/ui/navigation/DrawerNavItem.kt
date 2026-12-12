package com.flosync.smarthome.ui.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.ManageAccounts
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SettingsRemote
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.WifiTethering
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.ManageAccounts
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Router
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.SettingsRemote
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

    object Analytics : DrawerNavItem(
        route = "analytics",
        icon = Icons.Filled.BarChart,
        unselectedIcon = Icons.Outlined.BarChart,
        title = "Usage Analytics"
    )

    object Scheduler : DrawerNavItem(
        route = "scheduler",
        icon = Icons.Filled.Schedule,
        unselectedIcon = Icons.Outlined.Schedule,
        title = "Timer & Scheduler"
    )

    object Alerts : DrawerNavItem(
        route = "alerts",
        icon = Icons.Filled.NotificationsActive,
        unselectedIcon = Icons.Outlined.NotificationsActive,
        title = "Alerts & Notifications"
    )

    object Logs : DrawerNavItem(
        route = "logs",
        icon = Icons.AutoMirrored.Filled.ReceiptLong,
        unselectedIcon = Icons.AutoMirrored.Outlined.ReceiptLong,
        title = "Activity Logs"
    )

    object LocalControl : DrawerNavItem(
        route = "local_control",
        icon = Icons.Filled.SettingsRemote,
        unselectedIcon = Icons.Outlined.SettingsRemote,
        title = "Offline Local Control"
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

    object Users : DrawerNavItem(
        route = "users",
        icon = Icons.Filled.Group,
        unselectedIcon = Icons.Outlined.Group,
        title = "User Management"
    )

    object Account : DrawerNavItem(
        route = "account",
        icon = Icons.Filled.ManageAccounts,
        unselectedIcon = Icons.Outlined.ManageAccounts,
        title = "Account & Profile"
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
