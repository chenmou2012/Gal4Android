package com.gal4mac.android

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

// 樱花粉 + 紫罗兰的固定配色；不用系统动态取色，保证各设备上外观一致。
private val LightColors = lightColorScheme(
    primary = Color(0xFFB4436C),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFFFD9E3),
    onPrimaryContainer = Color(0xFF3E0021),
    secondary = Color(0xFF7A5AA6),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFEDDCFF),
    onSecondaryContainer = Color(0xFF2D0F57),
    tertiary = Color(0xFF9A5B3F),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFDBCC),
    onTertiaryContainer = Color(0xFF3A1606),
    background = Color(0xFFFFF8F7),
    onBackground = Color(0xFF241A1D),
    surface = Color(0xFFFFF8F7),
    onSurface = Color(0xFF241A1D),
    surfaceVariant = Color(0xFFF3DDE2),
    onSurfaceVariant = Color(0xFF524347),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFF0F2),
    surfaceContainer = Color(0xFFFCEAED),
    surfaceContainerHigh = Color(0xFFF6E4E8),
    surfaceContainerHighest = Color(0xFFF0DEE2),
    outline = Color(0xFF847377),
    outlineVariant = Color(0xFFD6C1C6),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFFFB0CA),
    onPrimary = Color(0xFF5F1137),
    primaryContainer = Color(0xFF8E2B53),
    onPrimaryContainer = Color(0xFFFFD9E3),
    secondary = Color(0xFFD6BBFF),
    onSecondary = Color(0xFF432874),
    secondaryContainer = Color(0xFF5B408C),
    onSecondaryContainer = Color(0xFFEDDCFF),
    tertiary = Color(0xFFFFB693),
    onTertiary = Color(0xFF55210A),
    tertiaryContainer = Color(0xFF7A3E24),
    onTertiaryContainer = Color(0xFFFFDBCC),
    background = Color(0xFF1A1116),
    onBackground = Color(0xFFF0DEE3),
    surface = Color(0xFF1A1116),
    onSurface = Color(0xFFF0DEE3),
    surfaceVariant = Color(0xFF524347),
    onSurfaceVariant = Color(0xFFD6C1C6),
    surfaceContainerLowest = Color(0xFF140C10),
    surfaceContainerLow = Color(0xFF22181D),
    surfaceContainer = Color(0xFF271C21),
    surfaceContainerHigh = Color(0xFF32262B),
    surfaceContainerHighest = Color(0xFF3D3036),
    outline = Color(0xFF9F8C91),
    outlineVariant = Color(0xFF524347),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun Gal4AndroidTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors,
        shapes = AppShapes,
        content = content,
    )
}
