package com.example.ui.theme

import android.os.Build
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
data class TelemetryColors(
    val batteryOptimal: Color = AppleGreen,
    val batteryMedium: Color = AppleAmber,
    val batteryCritical: Color = AppleRed,
    val signalCyan: Color = AppleBlue,
    val laserViolet: Color = ApplePurple,
    val cardBorder: Color = AppleDarkOutlineVariant,
    val cardElevated: Color = AppleDarkContainerHigh,
    val glassHighlight: Color = Color(0x14FFFFFF),
)

val LocalTelemetryColors = staticCompositionLocalOf { TelemetryColors() }

private val NexusDarkColorScheme = darkColorScheme(
    primary = AppleBlue,
    onPrimary = OnAppleBlue,
    primaryContainer = AppleBlueContainer,
    onPrimaryContainer = OnAppleBlueContainer,
    secondary = AppleGreen,
    onSecondary = OnAppleGreen,
    secondaryContainer = AppleGreenContainer,
    onSecondaryContainer = OnAppleGreenContainer,
    tertiary = ApplePurple,
    onTertiary = OnApplePurple,
    tertiaryContainer = ApplePurpleContainer,
    onTertiaryContainer = OnApplePurpleContainer,
    error = AppleRed,
    onError = OnAppleRed,
    errorContainer = AppleRedContainer,
    onErrorContainer = OnAppleRedContainer,
    background = AppleDarkBackground,
    onBackground = TextPrimaryDark,
    surface = AppleDarkSurface,
    onSurface = TextPrimaryDark,
    surfaceVariant = AppleDarkSurfaceVariant,
    onSurfaceVariant = TextSecondaryDark,
    surfaceContainerLowest = AppleDarkBackground,
    surfaceContainerLow = AppleDarkContainerLow,
    surfaceContainer = AppleDarkContainer,
    surfaceContainerHigh = AppleDarkContainerHigh,
    surfaceContainerHighest = AppleDarkContainerHighest,
    outline = AppleDarkOutline,
    outlineVariant = AppleDarkOutlineVariant,
)

private val NexusLightColorScheme = lightColorScheme(
    primary = AppleBlueLight,
    onPrimary = Color.White,
    primaryContainer = AppleBlueLightContainer,
    onPrimaryContainer = Color(0xFF002D62),
    secondary = AppleGreenLight,
    onSecondary = Color.White,
    secondaryContainer = AppleGreenLightContainer,
    onSecondaryContainer = Color(0xFF003314),
    tertiary = ApplePurpleLight,
    onTertiary = Color.White,
    error = Color(0xFFFF3B30),
    onError = Color.White,
    background = StudioLightBackground,
    onBackground = TextPrimaryLight,
    surface = StudioLightSurface,
    onSurface = TextPrimaryLight,
    surfaceVariant = StudioLightSurfaceVariant,
    onSurfaceVariant = TextSecondaryLight,
    surfaceContainerLowest = StudioLightSurface,
    surfaceContainerLow = Color(0xFFF9F9FB),
    surfaceContainer = StudioLightSurface,
    surfaceContainerHigh = Color(0xFFEFEFF4),
    surfaceContainerHighest = Color(0xFFE5E5EA),
    outline = StudioLightOutline,
    outlineVariant = StudioLightOutline,
)

val NexusShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

@Composable
fun NexusHidTheme(
    darkTheme: Boolean = true,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> NexusDarkColorScheme
        else -> NexusLightColorScheme
    }

    val telemetryColors = if (darkTheme) {
        TelemetryColors()
    } else {
        TelemetryColors(
            batteryOptimal = AppleGreenLight,
            batteryMedium = Color(0xFFD97706),
            batteryCritical = Color(0xFFDC2626),
            signalCyan = AppleBlueLight,
            laserViolet = ApplePurpleLight,
            cardBorder = StudioLightOutline,
            cardElevated = StudioLightSurfaceVariant,
            glassHighlight = Color(0x1F000000),
        )
    }

    CompositionLocalProvider(LocalTelemetryColors provides telemetryColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = NexusTypography,
            shapes = NexusShapes,
            content = content,
        )
    }
}
