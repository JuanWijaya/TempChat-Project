package com.tempchat.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Immutable
data class TempChatExtendedColors(
    val ambientPeach: Color,
    val ambientLavender: Color,
    val obsidianSurface: Color,
    val onObsidianSurface: Color,
    val obsidianMuted: Color,
    val softIconSurface: Color,
)

private val LightExtendedColors = TempChatExtendedColors(
    ambientPeach = Color(0xFFFFE4D6),
    ambientLavender = Color(0xFFE2D9FF),
    obsidianSurface = Color(0xFF151426),
    onObsidianSurface = Color(0xFFFFFFFF),
    obsidianMuted = Color(0xFF7B7A94),
    softIconSurface = Color(0xFFF1EEFC),
)

private val DarkExtendedColors = TempChatExtendedColors(
    ambientPeach = Color(0xFF3A1E3D),
    ambientLavender = Color(0xFF342266),
    obsidianSurface = Color(0xFF151228),
    onObsidianSurface = Color(0xFFFFFFFF),
    obsidianMuted = Color(0xFFA39DC4),
    softIconSurface = Color(0xFF473585),
)

val LocalTempChatColors = staticCompositionLocalOf { LightExtendedColors }

private val LightColorScheme = lightColorScheme(
    primary = Color(0xFF6B4CE6),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFEDE8FF),
    onPrimaryContainer = Color(0xFF211456),
    secondary = Color(0xFF151426),
    onSecondary = Color(0xFFFFFFFF),
    background = Color(0xFFF6F5FA),
    onBackground = Color(0xFF171824),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF171824),
    surfaceVariant = Color(0xFFECEAF5),
    onSurfaceVariant = Color(0xFF5D6175),
    outline = Color(0xFFE3E1EE),
    error = Color(0xFFC62828),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFDEAEA),
    onErrorContainer = Color(0xFF4E0E0E),
)

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFFC7B8FF),
    onPrimary = Color(0xFF1B1042),
    primaryContainer = Color(0xFF4C3694),
    onPrimaryContainer = Color(0xFFFFFFFF),
    secondary = Color(0xFF151228),
    onSecondary = Color(0xFFFFFFFF),
    background = Color(0xFF0D0B18),
    onBackground = Color(0xFFF6F4FF),
    surface = Color(0xFF332466),
    onSurface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFF41307A),
    onSurfaceVariant = Color(0xFFD6CFF2),
    outline = Color(0xFF6B57B0),
    error = Color(0xFFFF8A96),
    onError = Color(0xFF3D060E),
    errorContainer = Color(0xFF5E1B24),
    onErrorContainer = Color(0xFFFFDADE),
)

private val TempChatTypography = Typography(
    headlineLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 30.sp,
        lineHeight = 36.sp,
        letterSpacing = (-0.4).sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 24.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.2).sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 17.sp,
        lineHeight = 23.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 18.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
)

private val TempChatShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
)

object TempChatThemeTokens {
    val extended: TempChatExtendedColors
        @Composable
        get() = LocalTempChatColors.current
}

@Composable
fun TempChatTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val extendedColors = if (darkTheme) DarkExtendedColors else LightExtendedColors
    CompositionLocalProvider(LocalTempChatColors provides extendedColors) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme,
            typography = TempChatTypography,
            shapes = TempChatShapes,
            content = content,
        )
    }
}
