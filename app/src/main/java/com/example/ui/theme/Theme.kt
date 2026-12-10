package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val VoicePilotDarkColorScheme = darkColorScheme(
    primary = ElectricTeal,
    onPrimary = OnElectricTeal,
    primaryContainer = ElectricTealContainer,
    onPrimaryContainer = ElectricTeal,
    secondary = SignalAmber,
    onSecondary = OnSignalAmber,
    secondaryContainer = SignalAmberContainer,
    onSecondaryContainer = SignalAmber,
    tertiary = EmeraldSuccess,
    onTertiary = OnElectricTeal,
    tertiaryContainer = EmeraldSuccessContainer,
    onTertiaryContainer = EmeraldSuccess,
    error = CoralCrimson,
    onError = OnCoralCrimson,
    errorContainer = CoralCrimsonContainer,
    onErrorContainer = CoralCrimson,
    background = CockpitBgDark,
    onBackground = TextPrimaryDark,
    surface = CockpitSurfaceDark,
    onSurface = TextPrimaryDark,
    surfaceVariant = CockpitSurfaceVariantDark,
    onSurfaceVariant = TextSecondaryDark,
    outline = CockpitOutlineDark
)

private val VoicePilotLightColorScheme = lightColorScheme(
    primary = DeepTealPrimary,
    onPrimary = CockpitSurfaceLight,
    primaryContainer = DeepTealContainer,
    onPrimaryContainer = DeepTealPrimary,
    secondary = DeepAmberSecondary,
    onSecondary = CockpitSurfaceLight,
    secondaryContainer = DeepAmberContainer,
    onSecondaryContainer = DeepAmberSecondary,
    tertiary = DeepTealPrimary,
    onTertiary = CockpitSurfaceLight,
    error = DeepCrimsonError,
    onError = CockpitSurfaceLight,
    errorContainer = DeepCrimsonContainer,
    onErrorContainer = DeepCrimsonError,
    background = CockpitBgLight,
    onBackground = TextPrimaryLight,
    surface = CockpitSurfaceLight,
    onSurface = TextPrimaryLight,
    surfaceVariant = CockpitSurfaceVariantLight,
    onSurfaceVariant = TextSecondaryLight,
    outline = CockpitOutlineLight
)

val VoicePilotShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun VoicePilotTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) VoicePilotDarkColorScheme else VoicePilotLightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = VoicePilotTypography,
        shapes = VoicePilotShapes,
        content = content
    )
}
