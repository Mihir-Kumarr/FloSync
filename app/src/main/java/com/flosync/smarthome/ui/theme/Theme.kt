package com.flosync.smarthome.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

@Immutable
data class FloSyncSemanticColors(
    val online: Color,
    val onlineContainer: Color,
    val onOnlineContainer: Color,
    val offline: Color,
    val offlineContainer: Color,
    val onOfflineContainer: Color,
    val waterWaveTop: Color,
    val waterWaveBottom: Color,
    val waterWaveBack: Color
)

private val LightSemanticColors = FloSyncSemanticColors(
    online = StatusOnlineLight,
    onlineContainer = StatusOnlineContainerLight,
    onOnlineContainer = StatusOnOnlineContainerLight,
    offline = StatusOfflineLight,
    offlineContainer = StatusOfflineContainerLight,
    onOfflineContainer = StatusOnOfflineContainerLight,
    waterWaveTop = WaterWaveTopLight,
    waterWaveBottom = WaterWaveBottomLight,
    waterWaveBack = WaterWaveBackLight
)

private val DarkSemanticColors = FloSyncSemanticColors(
    online = StatusOnlineDark,
    onlineContainer = StatusOnlineContainerDark,
    onOnlineContainer = StatusOnOnlineContainerDark,
    offline = StatusOfflineDark,
    offlineContainer = StatusOfflineContainerDark,
    onOfflineContainer = StatusOnOfflineContainerDark,
    waterWaveTop = WaterWaveTopDark,
    waterWaveBottom = WaterWaveBottomDark,
    waterWaveBack = WaterWaveBackDark
)

val LocalIsDarkTheme = staticCompositionLocalOf { false }
val LocalFloSyncColors = staticCompositionLocalOf { LightSemanticColors }

private val DarkColorScheme = darkColorScheme(
    primary = AquaDarkPrimary,
    onPrimary = AquaDarkOnPrimary,
    primaryContainer = AquaDarkPrimaryContainer,
    onPrimaryContainer = AquaDarkOnPrimaryContainer,
    secondary = AquaDarkSecondary,
    onSecondary = AquaDarkOnSecondary,
    secondaryContainer = AquaDarkSecondaryContainer,
    onSecondaryContainer = AquaDarkOnSecondaryContainer,
    tertiary = AquaDarkTertiary,
    onTertiary = AquaDarkOnTertiary,
    tertiaryContainer = AquaDarkTertiaryContainer,
    onTertiaryContainer = AquaDarkOnTertiaryContainer,
    error = AquaDarkError,
    onError = AquaDarkOnError,
    errorContainer = AquaDarkErrorContainer,
    onErrorContainer = AquaDarkOnErrorContainer,
    background = AquaDarkBackground,
    onBackground = AquaDarkOnBackground,
    surface = AquaDarkSurface,
    onSurface = AquaDarkOnSurface,
    surfaceVariant = AquaDarkSurfaceVariant,
    onSurfaceVariant = AquaDarkOnSurfaceVariant,
    outline = AquaDarkOutline,
    outlineVariant = AquaDarkOutlineVariant,
    surfaceContainerLowest = AquaDarkSurfaceContainerLowest,
    surfaceContainerLow = AquaDarkSurfaceContainerLow,
    surfaceContainer = AquaDarkSurfaceContainer,
    surfaceContainerHigh = AquaDarkSurfaceContainerHigh,
    surfaceContainerHighest = AquaDarkSurfaceContainerHighest
)

private val LightColorScheme = lightColorScheme(
    primary = AquaLightPrimary,
    onPrimary = AquaLightOnPrimary,
    primaryContainer = AquaLightPrimaryContainer,
    onPrimaryContainer = AquaLightOnPrimaryContainer,
    secondary = AquaLightSecondary,
    onSecondary = AquaLightOnSecondary,
    secondaryContainer = AquaLightSecondaryContainer,
    onSecondaryContainer = AquaLightOnSecondaryContainer,
    tertiary = AquaLightTertiary,
    onTertiary = AquaLightOnTertiary,
    tertiaryContainer = AquaLightTertiaryContainer,
    onTertiaryContainer = AquaLightOnTertiaryContainer,
    error = AquaLightError,
    onError = AquaLightOnError,
    errorContainer = AquaLightErrorContainer,
    onErrorContainer = AquaLightOnErrorContainer,
    background = AquaLightBackground,
    onBackground = AquaLightOnBackground,
    surface = AquaLightSurface,
    onSurface = AquaLightOnSurface,
    surfaceVariant = AquaLightSurfaceVariant,
    onSurfaceVariant = AquaLightOnSurfaceVariant,
    outline = AquaLightOutline,
    outlineVariant = AquaLightOutlineVariant,
    surfaceContainerLowest = AquaLightSurfaceContainerLowest,
    surfaceContainerLow = AquaLightSurfaceContainerLow,
    surfaceContainer = AquaLightSurfaceContainer,
    surfaceContainerHigh = AquaLightSurfaceContainerHigh,
    surfaceContainerHighest = AquaLightSurfaceContainerHighest
)

val FloSyncShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun FloSyncTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    val semanticColors = if (darkTheme) DarkSemanticColors else LightSemanticColors

    CompositionLocalProvider(
        LocalIsDarkTheme provides darkTheme,
        LocalFloSyncColors provides semanticColors
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            shapes = FloSyncShapes,
            content = content
        )
    }
}