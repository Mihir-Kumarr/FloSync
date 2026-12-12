package com.flosync.smarthome.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.flosync.smarthome.ui.MainScreen
import com.flosync.smarthome.ui.MainViewModel
import com.flosync.smarthome.ui.SplashScreen
import com.flosync.smarthome.ui.auth.AuthScreen
import com.flosync.smarthome.ui.onboarding.HubOnboardingScreen
import com.flosync.smarthome.ui.theme.ThemeMode
import com.flosync.smarthome.ui.wifireset.QrWifiChangeScreen
import com.google.firebase.auth.FirebaseAuth

object Routes {
    const val SPLASH_SCREEN = "splash_screen"
    const val AUTH_SCREEN = "auth_screen"
    const val HUB_ONBOARDING = "hub_onboarding"
    const val QR_WIFI_CHANGE = "qr_wifi_change"
    const val MAIN_SCREEN = "main_screen"
}

@Composable
fun AppNavigation(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    onThemeModeChange: (ThemeMode) -> Unit = {}
) {
    val navController = rememberNavController()
    val mainViewModel: MainViewModel = viewModel()
    val isLoading by mainViewModel.isLoading.collectAsState()
    val isLoggedIn by mainViewModel.isLoggedIn.collectAsState()

    NavHost(
        navController = navController,
        startDestination = Routes.SPLASH_SCREEN
    ) {
        composable(Routes.SPLASH_SCREEN) {
            SplashScreen(
                isLoading = isLoading,
                onLoadingComplete = {
                    val destination = if (isLoggedIn) Routes.MAIN_SCREEN else Routes.AUTH_SCREEN
                    navController.navigate(destination) {
                        popUpTo(Routes.SPLASH_SCREEN) { inclusive = true }
                    }
                }
            )
        }
        composable(Routes.AUTH_SCREEN) {
            AuthScreen(
                onAuthSuccess = {
                    navController.navigate(Routes.MAIN_SCREEN) {
                        popUpTo(Routes.AUTH_SCREEN) { inclusive = true }
                    }
                },
                onStartHubOnboarding = {
                    navController.navigate(Routes.HUB_ONBOARDING)
                },
                onStartQrWifiChange = {
                    navController.navigate(Routes.QR_WIFI_CHANGE)
                }
            )
        }
        composable(Routes.HUB_ONBOARDING) {
            HubOnboardingScreen(
                onOnboardingComplete = {
                    navController.navigate(Routes.MAIN_SCREEN) {
                        popUpTo(Routes.AUTH_SCREEN) { inclusive = true }
                    }
                },
                onNavigateBackToSignIn = {
                    navController.popBackStack()
                }
            )
        }
        composable(Routes.QR_WIFI_CHANGE) {
            QrWifiChangeScreen(
                onNavigateBack = {
                    navController.popBackStack()
                }
            )
        }
        composable(Routes.MAIN_SCREEN) {
            MainScreen(
                themeMode = themeMode,
                onThemeModeChange = onThemeModeChange,
                onOpenQrWifiChange = {
                    navController.navigate(Routes.QR_WIFI_CHANGE)
                },
                onLogout = {
                    FirebaseAuth.getInstance().signOut()
                    navController.navigate(Routes.AUTH_SCREEN) {
                        popUpTo(Routes.MAIN_SCREEN) { inclusive = true }
                    }
                }
            )
        }
    }
}
