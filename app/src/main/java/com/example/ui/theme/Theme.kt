package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val ClinicLightColorScheme = lightColorScheme(
    primary = RoyalBlue,
    onPrimary = Color.White,
    primaryContainer = RoyalBlueSoft,
    onPrimaryContainer = DeepIndigo,
    secondary = InkDark,
    onSecondary = Color.White,
    secondaryContainer = ClinicalSurfaceAlt,
    onSecondaryContainer = InkDark,
    tertiary = AmberWaiting,
    onTertiary = InkDark,
    tertiaryContainer = AmberSoft,
    onTertiaryContainer = AmberDark,
    background = ClinicalCanvas,
    onBackground = InkDark,
    surface = ClinicalSurface,
    onSurface = InkDark,
    surfaceVariant = ClinicalSurfaceAlt,
    onSurfaceVariant = SlateMuted,
    outline = ClinicalBorder,
    error = CrimsonNoShow,
    onError = Color.White,
    errorContainer = CrimsonSoft,
    onErrorContainer = CrimsonDark
)

val ClinicShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun ClinicQueueTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = ClinicLightColorScheme,
        typography = ClinicTypography,
        shapes = ClinicShapes,
        content = content
    )
}
