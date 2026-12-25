package com.saber.android.core.designsystem

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * Curated Notewise-inspired Material 3 color palette with cool light surface ladder
 * and True OLED dark surfaces.
 */
object SaberPalette {
    // Brand Cobalt
    val CobaltPrimaryLight = Color(0xFF358DF1)
    val CobaltOnPrimaryLight = Color(0xFFFFFFFF)
    val CobaltPrimaryContainerLight = Color(0xFFEBF3FF)
    val CobaltOnPrimaryContainerLight = Color(0xFF1155B2)

    val CobaltPrimaryDark = Color(0xFF5D9EFF)
    val CobaltOnPrimaryDark = Color(0xFF002B75)
    val CobaltPrimaryContainerDark = Color(0xFF1F365A)
    val CobaltOnPrimaryContainerDark = Color(0xFFA9C4FF)

    // Secondary & Tertiary
    val SecondaryLight = Color(0xFF00639C)
    val SecondaryContainerLight = Color(0xFFC4E0FF)
    val SecondaryDark = Color(0xFF9CCBFB)
    val SecondaryContainerDark = Color(0xFF0F4A73)

    val TertiaryLight = Color(0xFFB90063)
    val TertiaryContainerLight = Color(0xFFFFD9E2)
    val TertiaryDark = Color(0xFFFFB1C8)
    val TertiaryContainerDark = Color(0xFF8E004A)

    // Light Cool Surface Ladder
    val LightBackground = Color(0xFFFFFFFF)
    val LightSurface = Color(0xFFFFFFFF)
    val LightSurfaceLowest = Color(0xFFFFFFFF)
    val LightSurfaceLow = Color(0xFFF4F4F9)
    val LightSurfaceContainer = Color(0xFFEEEDF4)
    val LightSurfaceHigh = Color(0xFFEDF5FF)
    val LightSurfaceHighest = Color(0xFFE6F0FD)
    val LightOnSurface = Color(0xFF1B1B1F)
    val LightOnSurfaceVariant = Color(0xFF45464F)
    val LightOutline = Color(0xFF757680)
    val LightOutlineVariant = Color(0xFFE8E8F0)

    // Dark & True OLED Surface Ladder
    val DarkBackground = Color(0xFF121418)
    val OledBackground = Color(0xFF000000)
    val DarkSurface = Color(0xFF181B20)
    val DarkSurfaceLowest = Color(0xFF14171C)
    val DarkSurfaceLow = Color(0xFF1E2229)
    val DarkSurfaceContainer = Color(0xFF252B35)
    val DarkSurfaceHigh = Color(0xFF2E3542)
    val DarkSurfaceHighest = Color(0xFF394252)
    val DarkOnSurface = Color(0xFFE4E5EC)
    val DarkOnSurfaceVariant = Color(0xFFC1C4D0)
    val DarkOutline = Color(0xFF8C909E)
    val DarkOutlineVariant = Color(0xFF303744)

    // Semantic
    val ErrorLight = Color(0xFFE53838)
    val ErrorDark = Color(0xFFFFB4AB)
    val ActiveGreen = Color(0xFF3FE359)
    val BookmarkRed = Color(0xFFC53939)

    // Sticky Note Pastels (Light / Dark)
    val StickyYellowLight = Color(0xFFFFF3B0)
    val StickyYellowDark = Color(0xFF4C451F)
    val StickyBlueLight = Color(0xFFD4F1FF)
    val StickyBlueDark = Color(0xFF214A50)
    val StickyGreenLight = Color(0xFFE2F7B0)
    val StickyGreenDark = Color(0xFF3E491E)
    val StickyPinkLight = Color(0xFFFFD6E6)
    val StickyPinkDark = Color(0xFF673547)
    val StickyPurpleLight = Color(0xFFE4E2FF)
    val StickyPurpleDark = Color(0xFF3F3E78)
    val StickyOrangeLight = Color(0xFFFFD4BC)
    val StickyOrangeDark = Color(0xFF623B28)
}

@Immutable
data class SaberExtendedColors(
    val pillBackground: Color,
    val pillBorder: Color,
    val canvasSurround: Color,
    val subtleDivider: Color,
    val selectionAccent: Color,
    val activeStatusGreen: Color,
    val bookmarkAccent: Color,
    val stickyNotePalette: List<Color>,
)

val LightExtendedColors = SaberExtendedColors(
    pillBackground = Color(0xF5FFFFFF),
    pillBorder = Color(0xFFE3E7F0),
    canvasSurround = Color(0xFFF0F2F7),
    subtleDivider = Color(0xFFECEEF4),
    selectionAccent = Color(0xFF358DF1),
    activeStatusGreen = SaberPalette.ActiveGreen,
    bookmarkAccent = SaberPalette.BookmarkRed,
    stickyNotePalette = listOf(
        SaberPalette.StickyYellowLight,
        SaberPalette.StickyBlueLight,
        SaberPalette.StickyGreenLight,
        SaberPalette.StickyPinkLight,
        SaberPalette.StickyPurpleLight,
        SaberPalette.StickyOrangeLight,
    ),
)

val DarkExtendedColors = SaberExtendedColors(
    pillBackground = Color(0xEB222730),
    pillBorder = Color(0x33FFFFFF),
    canvasSurround = Color(0xFF0A0C0F),
    subtleDivider = Color(0xFF282E38),
    selectionAccent = Color(0xFF5D9EFF),
    activeStatusGreen = SaberPalette.ActiveGreen,
    bookmarkAccent = Color(0xFFFF6B6B),
    stickyNotePalette = listOf(
        SaberPalette.StickyYellowDark,
        SaberPalette.StickyBlueDark,
        SaberPalette.StickyGreenDark,
        SaberPalette.StickyPinkDark,
        SaberPalette.StickyPurpleDark,
        SaberPalette.StickyOrangeDark,
    ),
)

val OledExtendedColors = DarkExtendedColors.copy(
    pillBackground = Color(0xEB181B21),
    canvasSurround = Color(0xFF000000),
)

val LocalSaberExtendedColors = staticCompositionLocalOf { LightExtendedColors }

object SaberRadius {
    val Sm = 10.dp
    val Md = 16.dp
    val Lg = 22.dp
    val Pill = 999.dp
}

object SaberSpacing {
    val Xs = 4.dp
    val Sm = 8.dp
    val Md = 12.dp
    val Lg = 16.dp
    val Xl = 24.dp
}

object SaberMotion {
    fun <T> standardSpring() = spring<T>(
        dampingRatio = 0.82f,
        stiffness = 480f,
    )

    fun <T> bouncySpring() = spring<T>(
        dampingRatio = 0.72f,
        stiffness = 420f,
    )

    fun <T> quickSnapSpring() = spring<T>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = 700f,
    )
}
