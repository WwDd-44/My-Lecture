package org.signbridge.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Deep teal primary, warm white surfaces, mint accents. Fixed (no dynamic colour) so the
// demo looks the same on every device. Text/background pairs meet WCAG AA contrast.
private val LightColors = lightColorScheme(
    primary = Color(0xFF0B5D56),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFCDEFE6),
    onPrimaryContainer = Color(0xFF00201C),
    secondary = Color(0xFF3F6560),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFDDF4EC),
    onSecondaryContainer = Color(0xFF0E2A26),
    tertiary = Color(0xFF7A5200),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFE8C2),
    onTertiaryContainer = Color(0xFF2A1800),
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFCE4E1),
    onErrorContainer = Color(0xFF410E0B),
    background = Color(0xFFFBF8F3),
    onBackground = Color(0xFF1B1C1A),
    surface = Color(0xFFFBF8F3),
    onSurface = Color(0xFF1B1C1A),
    surfaceVariant = Color(0xFFE6EEEA),
    onSurfaceVariant = Color(0xFF3F4946),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFFDF9),
    surfaceContainer = Color(0xFFF5F2EC),
    surfaceContainerHigh = Color(0xFFEFECE6),
    surfaceContainerHighest = Color(0xFFE9E6E0),
    outline = Color(0xFF6F7975),
    outlineVariant = Color(0xFFC9D3CF),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF8CD5C8),
    onPrimary = Color(0xFF00382F),
    primaryContainer = Color(0xFF0B5D56),
    onPrimaryContainer = Color(0xFFCDEFE6),
    secondary = Color(0xFFB2CCC6),
    onSecondary = Color(0xFF1D3531),
    secondaryContainer = Color(0xFF2A4A45),
    onSecondaryContainer = Color(0xFFDDF4EC),
    tertiary = Color(0xFFF2BF63),
    onTertiary = Color(0xFF412D00),
    tertiaryContainer = Color(0xFF5C4100),
    onTertiaryContainer = Color(0xFFFFE8C2),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF8C1D18),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF121413),
    onBackground = Color(0xFFE3E3DF),
    surface = Color(0xFF121413),
    onSurface = Color(0xFFE3E3DF),
    surfaceVariant = Color(0xFF3F4946),
    onSurfaceVariant = Color(0xFFBFC9C5),
    surfaceContainerLowest = Color(0xFF0D0F0E),
    surfaceContainerLow = Color(0xFF1A1C1B),
    surfaceContainer = Color(0xFF1E201F),
    surfaceContainerHigh = Color(0xFF282A29),
    surfaceContainerHighest = Color(0xFF333534),
    outline = Color(0xFF89938F),
    outlineVariant = Color(0xFF3F4946),
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

// Slightly larger line heights than the defaults: Arabic diacritics and descenders need room.
private val base = Typography()
private val AppTypography = Typography(
    headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
    titleLarge = base.titleLarge.copy(fontWeight = FontWeight.SemiBold, lineHeight = 32.sp),
    titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold, lineHeight = 26.sp),
    titleSmall = base.titleSmall.copy(fontWeight = FontWeight.SemiBold, lineHeight = 22.sp),
    bodyLarge = base.bodyLarge.copy(lineHeight = 26.sp),
    bodyMedium = base.bodyMedium.copy(lineHeight = 22.sp),
    bodySmall = base.bodySmall.copy(lineHeight = 19.sp),
    labelLarge = base.labelLarge.copy(fontWeight = FontWeight.SemiBold),
    labelMedium = base.labelMedium.copy(lineHeight = 18.sp),
    labelSmall = base.labelSmall.copy(lineHeight = 17.sp),
)

/** Text style for the editable transcript: large and easy to correct. */
val TranscriptTextStyle: TextStyle @Composable get() = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Normal)

/** Arabic-first theme. The layout is always right-to-left, regardless of the device language. */
@Composable
fun SignBridgeTheme(content: @Composable () -> Unit) {
    val colors = if (isSystemInDarkTheme()) DarkColors else LightColors
    MaterialTheme(colorScheme = colors, typography = AppTypography, shapes = AppShapes) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl, content = content)
    }
}
