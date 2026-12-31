package com.linkpulse.app.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** Exact AMOLED color tokens matching ui-reference/code 1.html & code 2.html */
object LinkPulseColors {
    val StatusConnected = Color(0xFF2DD4BF)
    val StatusWarning = Color(0xFFFFB873)

    val Primary = Color(0xFF4CD7F6)
    val Accent = Color(0xFF06B6D4)
    val OnPrimary = Color(0xFF003640)

    val Surface = Color(0xFF0E1416)
    val SurfaceContainerLowest = Color(0xFF090F11)
    val SurfaceContainerLow = Color(0xFF171D1E)
    val SurfaceContainer = Color(0xFF1B2122)
    val SurfaceContainerHigh = Color(0xFF252B2D)
    val SurfaceContainerHighest = Color(0xFF303638)

    val OnSurface = Color(0xFFDEE3E6)
    val OnSurfaceVariant = Color(0xFFBCC9CD)
    val OutlineVariant = Color(0xFF3D494C)
}

private val LinkPulseDarkScheme = darkColorScheme(
    primary = LinkPulseColors.Primary,
    onPrimary = LinkPulseColors.OnPrimary,
    secondary = LinkPulseColors.Accent,
    background = LinkPulseColors.Surface,
    onBackground = LinkPulseColors.OnSurface,
    surface = LinkPulseColors.Surface,
    onSurface = LinkPulseColors.OnSurface,
    surfaceVariant = LinkPulseColors.SurfaceContainerHigh,
    onSurfaceVariant = LinkPulseColors.OnSurfaceVariant,
    outlineVariant = LinkPulseColors.OutlineVariant,
)

private val LinkPulseTypography = Typography(
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        lineHeight = 24.sp,
        color = LinkPulseColors.OnSurface
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        color = LinkPulseColors.OnSurface
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        color = LinkPulseColors.OnSurface
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        color = LinkPulseColors.OnSurfaceVariant
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        color = LinkPulseColors.OnSurfaceVariant
    )
)

@Composable
fun LinkPulseTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = LinkPulseDarkScheme,
        typography = LinkPulseTypography,
        content = content
    )
}
