package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val LightColorScheme = lightColorScheme(
    primary = IndigoPrimary,
    onPrimary = PureWhite,
    primaryContainer = LavenderContainer,
    onPrimaryContainer = OnLavenderContainer,
    secondary = SkySecondary,
    onSecondary = PureWhite,
    secondaryContainer = SkyContainer,
    onSecondaryContainer = OnSkyContainer,
    tertiary = EmeraldTertiary,
    onTertiary = PureWhite,
    tertiaryContainer = EmeraldContainer,
    onTertiaryContainer = OnEmeraldContainer,
    error = RoseError,
    onError = PureWhite,
    errorContainer = RoseContainer,
    onErrorContainer = OnRoseContainer,
    background = SoftLavenderSurface,
    onBackground = InkPrimary,
    surface = PureWhite,
    onSurface = InkPrimary,
    surfaceVariant = SoftLavenderContainer,
    onSurfaceVariant = InkSecondary,
    surfaceContainerLowest = PureWhite,
    surfaceContainerLow = SoftLavenderSurface,
    surfaceContainer = SoftLavenderContainer,
    surfaceContainerHigh = SoftLavenderContainerHigh,
    surfaceContainerHighest = SoftLavenderBorder,
    outline = SoftLavenderBorder,
    outlineVariant = Color(0xFFECE8FC)
)

private val DarkColorScheme = darkColorScheme(
    primary = LavenderDarkPrimary,
    onPrimary = Color(0xFF1A1554),
    primaryContainer = LavenderDarkContainer,
    onPrimaryContainer = Color(0xFFE5E2FF),
    secondary = Color(0xFF7DD3FC),
    onSecondary = Color(0xFF082F49),
    secondaryContainer = Color(0xFF0C4A6E),
    onSecondaryContainer = Color(0xFFE0F2FE),
    tertiary = Color(0xFF6EE7B7),
    onTertiary = Color(0xFF064E3B),
    tertiaryContainer = Color(0xFF065F46),
    onTertiaryContainer = Color(0xFFD1FAE5),
    error = Color(0xFFFB7185),
    onError = Color(0xFF4C0519),
    errorContainer = Color(0xFF881337),
    onErrorContainer = Color(0xFFFFE4E6),
    background = MidnightBg,
    onBackground = DarkInkPrimary,
    surface = MidnightSurface,
    onSurface = DarkInkPrimary,
    surfaceVariant = MidnightContainer,
    onSurfaceVariant = DarkInkSecondary,
    surfaceContainerLowest = MidnightBg,
    surfaceContainerLow = MidnightSurface,
    surfaceContainer = MidnightContainer,
    surfaceContainerHigh = MidnightContainerHigh,
    surfaceContainerHighest = MidnightBorder,
    outline = MidnightBorder,
    outlineVariant = Color(0xFF2E284D)
)

val StudyMateShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun MyApplicationTheme(
    darkTheme: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = StudyMateTypography,
        shapes = StudyMateShapes,
        content = content
    )
}
