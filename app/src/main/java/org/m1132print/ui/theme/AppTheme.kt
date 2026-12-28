package org.m1132print

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Neutral palette with one blue accent. Surfaces get progressively higher containers instead of every block
 * being an elevated card, which is what made the old screen look like five equal boxes.
 */
private val LightScheme = lightColorScheme(
    primary = Color(0xFF345AC3),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDAE3FF),
    onPrimaryContainer = Color(0xFF17377D),
    secondary = Color(0xFF565E71),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFDCE2F5),
    onSecondaryContainer = Color(0xFF131C2B),
    tertiary = Color(0xFF8A5A00),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFDEA8),
    onTertiaryContainer = Color(0xFF2C1A00),
    background = Color(0xFFF8F9FF),
    onBackground = Color(0xFF202532),
    surface = Color.White,
    onSurface = Color(0xFF202532),
    surfaceVariant = Color(0xFFE7EBF3),
    onSurfaceVariant = Color(0xFF5C6472),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF7F8FC),
    surfaceContainer = Color(0xFFEDF0F9),
    surfaceContainerHigh = Color(0xFFEAEDF5),
    surfaceContainerHighest = Color(0xFFE4E8F0),
    outline = Color(0xFF8B93A3),
    outlineVariant = Color(0xFFD9DEE9),
    error = Color(0xFFB3261E),
    onError = Color.White,
    errorContainer = Color(0xFFF9DEDC),
    onErrorContainer = Color(0xFF410E0B),
)

private val DarkScheme = darkColorScheme(
    primary = Color(0xFFB2C5FF),
    onPrimary = Color(0xFF0B2559),
    primaryContainer = Color(0xFF27457F),
    onPrimaryContainer = Color(0xFFDCE4FA),
    secondary = Color(0xFFC0C7DA),
    onSecondary = Color(0xFF2A3040),
    secondaryContainer = Color(0xFF3C4354),
    onSecondaryContainer = Color(0xFFDCE2F5),
    tertiary = Color(0xFFF0C36B),
    onTertiary = Color(0xFF452B00),
    tertiaryContainer = Color(0xFF634000),
    onTertiaryContainer = Color(0xFFFFDEA8),
    background = Color(0xFF11141B),
    onBackground = Color(0xFFE3E6EE),
    surface = Color(0xFF1C202A),
    onSurface = Color(0xFFE3E6EE),
    surfaceVariant = Color(0xFF3A4150),
    onSurfaceVariant = Color(0xFFBAC3D4),
    surfaceContainerLowest = Color(0xFF0D1015),
    surfaceContainerLow = Color(0xFF181C23),
    surfaceContainer = Color(0xFF252A35),
    surfaceContainerHigh = Color(0xFF262C36),
    surfaceContainerHighest = Color(0xFF313846),
    outline = Color(0xFF8B93A3),
    outlineVariant = Color(0xFF3A4150),
    error = Color(0xFFF2B8B5),
    onError = Color(0xFF601410),
    errorContainer = Color(0xFF8C1D18),
    onErrorContainer = Color(0xFFF9DEDC),
)

/** Screen 20–22 sp, block 16 sp, body 14–16 sp, caption 12 sp — a deliberately short type scale. */
private val AppTypography = Typography(
    headlineSmall = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold),
    titleLarge = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Medium),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 13.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
)

/** App-wide Material 3 theme. Dynamic colour on Android 12+ is a later option, not enabled yet. */
@Composable
internal fun AppTheme(content: @Composable () -> Unit) {
    val colors = if (isSystemInDarkTheme()) DarkScheme else LightScheme
    MaterialTheme(colorScheme = colors, typography = AppTypography, content = content)
}
