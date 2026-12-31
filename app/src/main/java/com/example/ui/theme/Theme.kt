package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val OfficeLightColorScheme = lightColorScheme(
    primary = OfficeBlue,
    onPrimary = Color.White,
    primaryContainer = OfficeBlueContainer,
    onPrimaryContainer = OfficeBlueOnContainer,
    secondary = OfficeEmerald,
    onSecondary = Color.White,
    secondaryContainer = OfficeEmeraldContainer,
    onSecondaryContainer = OfficeEmeraldOnContainer,
    tertiary = OfficeAmber,
    onTertiary = Color.White,
    tertiaryContainer = OfficeAmberContainer,
    onTertiaryContainer = OfficeAmberOnContainer,
    background = LightBackground,
    onBackground = LightOnSurface,
    surface = LightSurface,
    onSurface = LightOnSurface,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightOnSurfaceVariant,
    outline = LightOutline,
    error = OfficeRed,
    onError = Color.White
)

private val OfficeDarkColorScheme = darkColorScheme(
    primary = Color(0xFF7FA6FF),
    onPrimary = Color(0xFF002469),
    primaryContainer = Color(0xFF17387D),
    onPrimaryContainer = Color(0xFFDCE6FF),
    secondary = Color(0xFF5CD69C),
    onSecondary = Color(0xFF003820),
    secondaryContainer = Color(0xFF0B5233),
    onSecondaryContainer = Color(0xFFD3F3E2),
    tertiary = Color(0xFFFFB95D),
    onTertiary = Color(0xFF472500),
    tertiaryContainer = Color(0xFF653800),
    onTertiaryContainer = Color(0xFFFEF0D6),
    background = DarkBackground,
    onBackground = DarkOnSurface,
    surface = DarkSurface,
    onSurface = DarkOnSurface,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkOnSurfaceVariant,
    outline = DarkOutline,
    error = Color(0xFFF87171),
    onError = Color(0xFF450A0A)
)

val OfficeShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun OfficeTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) OfficeDarkColorScheme else OfficeLightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = OfficeTypography,
        shapes = OfficeShapes,
        content = content
    )
}
