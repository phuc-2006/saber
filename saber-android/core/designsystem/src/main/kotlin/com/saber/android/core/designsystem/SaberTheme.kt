package com.saber.android.core.designsystem

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private val SaberLightColorScheme = lightColorScheme(
    primary = SaberPalette.CobaltPrimaryLight,
    onPrimary = SaberPalette.CobaltOnPrimaryLight,
    primaryContainer = SaberPalette.CobaltPrimaryContainerLight,
    onPrimaryContainer = SaberPalette.CobaltOnPrimaryContainerLight,
    secondary = SaberPalette.SecondaryLight,
    secondaryContainer = SaberPalette.SecondaryContainerLight,
    tertiary = SaberPalette.TertiaryLight,
    tertiaryContainer = SaberPalette.TertiaryContainerLight,
    background = SaberPalette.LightBackground,
    onBackground = SaberPalette.LightOnSurface,
    surface = SaberPalette.LightSurface,
    onSurface = SaberPalette.LightOnSurface,
    surfaceVariant = SaberPalette.LightSurfaceHigh,
    onSurfaceVariant = SaberPalette.LightOnSurfaceVariant,
    surfaceContainerLowest = SaberPalette.LightSurfaceLowest,
    surfaceContainerLow = SaberPalette.LightSurfaceLow,
    surfaceContainer = SaberPalette.LightSurfaceContainer,
    surfaceContainerHigh = SaberPalette.LightSurfaceHigh,
    surfaceContainerHighest = SaberPalette.LightSurfaceHighest,
    outline = SaberPalette.LightOutline,
    outlineVariant = SaberPalette.LightOutlineVariant,
    error = SaberPalette.ErrorLight,
)

private val SaberDarkColorScheme = darkColorScheme(
    primary = SaberPalette.CobaltPrimaryDark,
    onPrimary = SaberPalette.CobaltOnPrimaryDark,
    primaryContainer = SaberPalette.CobaltPrimaryContainerDark,
    onPrimaryContainer = SaberPalette.CobaltOnPrimaryContainerDark,
    secondary = SaberPalette.SecondaryDark,
    secondaryContainer = SaberPalette.SecondaryContainerDark,
    tertiary = SaberPalette.TertiaryDark,
    tertiaryContainer = SaberPalette.TertiaryContainerDark,
    background = SaberPalette.DarkBackground,
    onBackground = SaberPalette.DarkOnSurface,
    surface = SaberPalette.DarkSurface,
    onSurface = SaberPalette.DarkOnSurface,
    surfaceVariant = SaberPalette.DarkSurfaceHigh,
    onSurfaceVariant = SaberPalette.DarkOnSurfaceVariant,
    surfaceContainerLowest = SaberPalette.DarkSurfaceLowest,
    surfaceContainerLow = SaberPalette.DarkSurfaceLow,
    surfaceContainer = SaberPalette.DarkSurfaceContainer,
    surfaceContainerHigh = SaberPalette.DarkSurfaceHigh,
    surfaceContainerHighest = SaberPalette.DarkSurfaceHighest,
    outline = SaberPalette.DarkOutline,
    outlineVariant = SaberPalette.DarkOutlineVariant,
    error = SaberPalette.ErrorDark,
)

private val SaberOledColorScheme = SaberDarkColorScheme.copy(
    background = SaberPalette.OledBackground,
    surface = SaberPalette.OledBackground,
    surfaceContainerLowest = Color(0xFF0A0B0E),
)

private fun Color(argb: Long) = androidx.compose.ui.graphics.Color(argb)

val SaberTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 30.sp,
        lineHeight = 36.sp,
        letterSpacing = (-0.5).sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.Medium,
        fontSize = 24.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.25).sp,
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp,
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 18.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontFeatureSettings = "tnum",
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        fontFeatureSettings = "tnum",
    ),
)

@Composable
fun SaberTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    oledDark: Boolean = false,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val useDark = darkTheme || oledDark
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val base = if (useDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            if (oledDark) base.copy(background = SaberPalette.OledBackground, surface = SaberPalette.OledBackground) else base
        }
        oledDark -> SaberOledColorScheme
        darkTheme -> SaberDarkColorScheme
        else -> SaberLightColorScheme
    }

    val extendedColors = when {
        oledDark -> OledExtendedColors
        darkTheme -> DarkExtendedColors
        else -> LightExtendedColors
    }

    CompositionLocalProvider(LocalSaberExtendedColors provides extendedColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = SaberTypography,
            content = content,
        )
    }
}

object SaberThemeExtras {
    val colors: SaberExtendedColors
        @Composable get() = LocalSaberExtendedColors.current
}
