package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val StudioDarkColorScheme = darkColorScheme(
    primary = ElectricBlue,
    onPrimary = TextPrimary,
    primaryContainer = ElectricBlueContainer,
    onPrimaryContainer = ElectricBlueBright,
    secondary = StudioViolet,
    onSecondary = TextPrimary,
    secondaryContainer = StudioVioletContainer,
    onSecondaryContainer = StudioVioletBright,
    tertiary = StatusEmerald,
    onTertiary = ObsidianBackground,
    tertiaryContainer = StatusEmeraldContainer,
    onTertiaryContainer = StatusEmerald,
    background = ObsidianBackground,
    onBackground = TextPrimary,
    surface = SurfaceLayer1,
    onSurface = TextPrimary,
    surfaceVariant = SurfaceLayer2,
    onSurfaceVariant = TextSecondary,
    surfaceContainerLowest = ObsidianBackground,
    surfaceContainerLow = SurfaceLayer1,
    surfaceContainer = SurfaceLayer2,
    surfaceContainerHigh = SurfaceLayer3,
    surfaceContainerHighest = SurfaceLayer3,
    outline = BorderHairline,
    outlineVariant = BorderHairline,
    error = StatusCoral,
    onError = TextPrimary,
    errorContainer = StatusCoralContainer,
    onErrorContainer = StatusCoral
)

val StudioShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun CrosspostWarriorTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = StudioDarkColorScheme,
        typography = AppTypography,
        shapes = StudioShapes,
        content = content
    )
}
