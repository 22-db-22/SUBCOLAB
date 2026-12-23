package com.subcolab.android.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.subcolab.android.model.ThemeMode
import com.subcolab.android.model.UiStyle

@Immutable
data class SubcolabStyleTokens(
    val uiStyle: UiStyle = UiStyle.CURRENT,
    val cardCornerDp: Dp = 14.dp,
    val chipCornerDp: Dp = 10.dp,
    val sheetCornerDp: Dp = 24.dp,
    val borderWidthDp: Dp = 1.dp,
    val isGlass: Boolean = false,
    val isIndustrial: Boolean = false,
    val isMinimal: Boolean = false,
    val useTechnicalLabels: Boolean = false,
    val accentGradientAlpha: Float = 0.14f,
    val rimHighlightAlpha: Float = 0f,
)

private val CurrentStyleTokens = SubcolabStyleTokens(
    uiStyle = UiStyle.CURRENT,
    cardCornerDp = 14.dp,
    chipCornerDp = 10.dp,
    sheetCornerDp = 24.dp,
    borderWidthDp = 1.dp,
    accentGradientAlpha = 0.14f,
)

private val IndustrialStyleTokens = SubcolabStyleTokens(
    uiStyle = UiStyle.INDUSTRIAL_CYBERPUNK,
    cardCornerDp = 3.dp,
    chipCornerDp = 2.dp,
    sheetCornerDp = 4.dp,
    borderWidthDp = 1.25.dp,
    isIndustrial = true,
    useTechnicalLabels = true,
    accentGradientAlpha = 0.08f,
)

private val LiquidGlassStyleTokens = SubcolabStyleTokens(
    uiStyle = UiStyle.LIQUID_GLASS,
    cardCornerDp = 22.dp,
    chipCornerDp = 18.dp,
    sheetCornerDp = 28.dp,
    borderWidthDp = 1.dp,
    isGlass = true,
    accentGradientAlpha = 0.22f,
    rimHighlightAlpha = 0.26f,
)

private val MinimalStyleTokens = SubcolabStyleTokens(
    uiStyle = UiStyle.MINIMAL,
    cardCornerDp = 10.dp,
    chipCornerDp = 8.dp,
    sheetCornerDp = 20.dp,
    borderWidthDp = 0.5.dp,
    isMinimal = true,
    accentGradientAlpha = 0.06f,
)

@Immutable
data class SubcolabPalette(
    val creamBg: Color,
    val cardSurface: Color,
    val cardSurfaceAlt: Color,
    val warmBorder: Color,
    val sagePrimary: Color,
    val sageContainer: Color,
    val skyAccent: Color,
    val skyContainer: Color,
    val skyTextStrong: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val successGreen: Color,
    val dangerRed: Color,
    val accentGeneral: Color,
    val accentVideos: Color,
    val accentPodcasts: Color,
    val accentAudio: Color,
    val accentRecent: Color,
    val accentFolders: Color,
    val accentPlaylists: Color,
    val accentArtists: Color,
    val accentFfmpeg: Color,
)

private val LightPalette = SubcolabPalette(
    creamBg = Color(0xFFFAF7F0),
    cardSurface = Color(0xFFFFFFFF),
    cardSurfaceAlt = Color(0xFFF1ECE1),
    warmBorder = Color(0xFFE2DCCD),
    sagePrimary = Color(0xFF2E7D5B),
    sageContainer = Color(0xFFDCEFE5),
    skyAccent = Color(0xFF5B9BD5),
    skyContainer = Color(0xFFDDF0FB),
    skyTextStrong = Color(0xFF2B6CB0),
    textPrimary = Color(0xFF1C2621),
    textSecondary = Color(0xFF5A6860),
    successGreen = Color(0xFF16A34A),
    dangerRed = Color(0xFFDC2626),
    accentGeneral = Color(0xFFB45309),
    accentVideos = Color(0xFF0284C7),
    accentPodcasts = Color(0xFF7C3AED),
    accentAudio = Color(0xFF2E7D5B),
    accentRecent = Color(0xFF0D9488),
    accentFolders = Color(0xFFD97706),
    accentPlaylists = Color(0xFF2563EB),
    accentArtists = Color(0xFFDB2777),
    accentFfmpeg = Color(0xFFEA580C),
)

private val DarkPalette = SubcolabPalette(
    creamBg = Color(0xFF0B0F17),
    cardSurface = Color(0xFF131A26),
    cardSurfaceAlt = Color(0xFF1B2434),
    warmBorder = Color(0xFF283449),
    sagePrimary = Color(0xFF2563EB),
    sageContainer = Color(0xFF172554),
    skyAccent = Color(0xFF38BDF8),
    skyContainer = Color(0xFF0C2A3E),
    skyTextStrong = Color(0xFF60A5FA),
    textPrimary = Color(0xFFF8FAFC),
    textSecondary = Color(0xFF94A3B8),
    successGreen = Color(0xFF34D399),
    dangerRed = Color(0xFFF87171),
    accentGeneral = Color(0xFFFBBF24),
    accentVideos = Color(0xFF38BDF8),
    accentPodcasts = Color(0xFFA78BFA),
    accentAudio = Color(0xFF34D399),
    accentRecent = Color(0xFF2DD4BF),
    accentFolders = Color(0xFFF59E0B),
    accentPlaylists = Color(0xFF60A5FA),
    accentArtists = Color(0xFFF472B6),
    accentFfmpeg = Color(0xFFFB923C),
)

private val SoftDarkPalette = SubcolabPalette(
    creamBg = Color(0xFF1E222A),
    cardSurface = Color(0xFF272C36),
    cardSurfaceAlt = Color(0xFF313744),
    warmBorder = Color(0xFF3E4656),
    sagePrimary = Color(0xFF5B93F5),
    sageContainer = Color(0xFF25344E),
    skyAccent = Color(0xFF5B93F5),
    skyContainer = Color(0xFF233046),
    skyTextStrong = Color(0xFF8AB4F8),
    textPrimary = Color(0xFFE2E6EE),
    textSecondary = Color(0xFFA6B0C0),
    successGreen = Color(0xFF4ADE80),
    dangerRed = Color(0xFFE14D67),
    accentGeneral = Color(0xFFF5C451),
    accentVideos = Color(0xFF64B5F6),
    accentPodcasts = Color(0xFFB39DDB),
    accentAudio = Color(0xFF5ED49D),
    accentRecent = Color(0xFF4DD0E1),
    accentFolders = Color(0xFFFFB74D),
    accentPlaylists = Color(0xFF7AA7FA),
    accentArtists = Color(0xFFF08CAE),
    accentFfmpeg = Color(0xFFF49D60),
)

// Industrial Cyberpunk / Mecha / Cassette-Futurism palettes (flat modular surfaces, stark ink borders)
private val IndustrialLightPalette = SubcolabPalette(
    creamBg = Color(0xFFECE7DA),
    cardSurface = Color(0xFFF5F1E6),
    cardSurfaceAlt = Color(0xFFE1DAC9),
    warmBorder = Color(0xFF0E1013),
    sagePrimary = Color(0xFFF2541B),
    sageContainer = Color(0xFFFAD8CA),
    skyAccent = Color(0xFF3E5C76),
    skyContainer = Color(0xFFD6DFE8),
    skyTextStrong = Color(0xFF162038),
    textPrimary = Color(0xFF0E1013),
    textSecondary = Color(0xFF4A4E54),
    successGreen = Color(0xFF6E7D4A),
    dangerRed = Color(0xFFE11D2E),
    accentGeneral = Color(0xFFF2541B),
    accentVideos = Color(0xFF3E5C76),
    accentPodcasts = Color(0xFFE11D2E),
    accentAudio = Color(0xFF8A9666),
    accentRecent = Color(0xFF5E6A75),
    accentFolders = Color(0xFFF2541B),
    accentPlaylists = Color(0xFF3E5C76),
    accentArtists = Color(0xFFC96A7D),
    accentFfmpeg = Color(0xFFE11D2E),
)

private val IndustrialDarkPalette = SubcolabPalette(
    creamBg = Color(0xFF11151E),
    cardSurface = Color(0xFF162038),
    cardSurfaceAlt = Color(0xFF1D2944),
    warmBorder = Color(0xFF3A4252),
    sagePrimary = Color(0xFFF2541B),
    sageContainer = Color(0xFF3B1E14),
    skyAccent = Color(0xFF8F96A0),
    skyContainer = Color(0xFF232C3F),
    skyTextStrong = Color(0xFFECE7DA),
    textPrimary = Color(0xFFECE7DA),
    textSecondary = Color(0xFF8F96A0),
    successGreen = Color(0xFF8A9666),
    dangerRed = Color(0xFFE11D2E),
    accentGeneral = Color(0xFFF2541B),
    accentVideos = Color(0xFF8F96A0),
    accentPodcasts = Color(0xFFE11D2E),
    accentAudio = Color(0xFF8A9666),
    accentRecent = Color(0xFF9EA8B3),
    accentFolders = Color(0xFFF2541B),
    accentPlaylists = Color(0xFF7FA1C3),
    accentArtists = Color(0xFFF4B6C2),
    accentFfmpeg = Color(0xFFE11D2E),
)

// Liquid Glass palettes (pure-Compose translucent layered surfaces + crisp rim borders, zero GPU blur stalls)
private val LiquidGlassLightPalette = LightPalette.copy(
    creamBg = Color(0xFFF2F5FA),
    cardSurface = Color(0xCCFFFFFF),
    cardSurfaceAlt = Color(0xB8E8EEF8),
    warmBorder = Color(0x99FFFFFF),
    sagePrimary = Color(0xFF2563EB),
    sageContainer = Color(0xFFDCEAFE),
    accentAudio = Color(0xFF0EA5E9),
)

private val LiquidGlassDarkPalette = DarkPalette.copy(
    creamBg = Color(0xFF0A0F1A),
    cardSurface = Color(0xB8182235),
    cardSurfaceAlt = Color(0xA624324B),
    warmBorder = Color(0x47FFFFFF),
    sagePrimary = Color(0xFF5FA8FF),
    sageContainer = Color(0xFF1A355C),
    accentAudio = Color(0xFF4CD9A4),
)

// Minimal palettes (OLED true-black in dark mode, restrained single-color active accents, subtle hairlines)
private val MinimalLightPalette = LightPalette.copy(
    creamBg = Color(0xFFFFFFFF),
    cardSurface = Color(0xFFF9FAFB),
    cardSurfaceAlt = Color(0xFFF3F4F6),
    warmBorder = Color(0xFFE5E7EB),
    sagePrimary = Color(0xFF111827),
    sageContainer = Color(0xFFE5E7EB),
    skyAccent = Color(0xFF374151),
    skyContainer = Color(0xFFF3F4F6),
    skyTextStrong = Color(0xFF111827),
    accentGeneral = Color(0xFF374151),
    accentVideos = Color(0xFF2563EB),
    accentPodcasts = Color(0xFF6D28D9),
    accentAudio = Color(0xFF111827),
    accentRecent = Color(0xFF374151),
    accentFolders = Color(0xFF4B5563),
    accentPlaylists = Color(0xFF1F2937),
    accentArtists = Color(0xFF4B5563),
    accentFfmpeg = Color(0xFF374151),
)

private val MinimalDarkPalette = DarkPalette.copy(
    creamBg = Color(0xFF000000),
    cardSurface = Color(0xFF0A0A0C),
    cardSurfaceAlt = Color(0xFF141418),
    warmBorder = Color(0xFF232329),
    sagePrimary = Color(0xFFE5E7EB),
    sageContainer = Color(0xFF22222A),
    skyAccent = Color(0xFF9CA3AF),
    skyContainer = Color(0xFF18181D),
    skyTextStrong = Color(0xFFF9FAFB),
    textPrimary = Color(0xFFF5F5F7),
    textSecondary = Color(0xFF8E8E93),
    accentGeneral = Color(0xFFD4D4D8),
    accentVideos = Color(0xFF60A5FA),
    accentPodcasts = Color(0xFFA78BFA),
    accentAudio = Color(0xFFE5E7EB),
    accentRecent = Color(0xFFD4D4D8),
    accentFolders = Color(0xFFA1A1AA),
    accentPlaylists = Color(0xFFE4E4E7),
    accentArtists = Color(0xFFD4D4D8),
    accentFfmpeg = Color(0xFFA1A1AA),
)

private val LocalSubcolabPalette = staticCompositionLocalOf { SoftDarkPalette }
val LocalUiStyle = staticCompositionLocalOf { UiStyle.CURRENT }
val LocalSubcolabStyle = staticCompositionLocalOf { CurrentStyleTokens }

object SubcolabColors {
    val CreamBg: Color @Composable @ReadOnlyComposable get() = LocalSubcolabPalette.current.creamBg
    val CardSurface: Color @Composable @ReadOnlyComposable get() = LocalSubcolabPalette.current.cardSurface
    val CardSurfaceAlt: Color @Composable @ReadOnlyComposable get() = LocalSubcolabPalette.current.cardSurfaceAlt
    val WarmBorder: Color @Composable @ReadOnlyComposable get() = LocalSubcolabPalette.current.warmBorder

    val SagePrimary: Color @Composable @ReadOnlyComposable get() = LocalSubcolabPalette.current.sagePrimary
    val SageContainer: Color @Composable @ReadOnlyComposable get() = LocalSubcolabPalette.current.sageContainer
    val SkyAccent: Color @Composable @ReadOnlyComposable get() = LocalSubcolabPalette.current.skyAccent
    val SkyContainer: Color @Composable @ReadOnlyComposable get() = LocalSubcolabPalette.current.skyContainer
    val SkyTextStrong: Color @Composable @ReadOnlyComposable get() = LocalSubcolabPalette.current.skyTextStrong

    val TextPrimary: Color @Composable @ReadOnlyComposable get() = LocalSubcolabPalette.current.textPrimary
    val TextSecondary: Color @Composable @ReadOnlyComposable get() = LocalSubcolabPalette.current.textSecondary
    val SuccessGreen: Color @Composable @ReadOnlyComposable get() = LocalSubcolabPalette.current.successGreen
    val DangerRed: Color @Composable @ReadOnlyComposable get() = LocalSubcolabPalette.current.dangerRed

    val AccentGeneral: Color @Composable @ReadOnlyComposable get() = LocalSubcolabPalette.current.accentGeneral
    val AccentVideos: Color @Composable @ReadOnlyComposable get() = LocalSubcolabPalette.current.accentVideos
    val AccentPodcasts: Color @Composable @ReadOnlyComposable get() = LocalSubcolabPalette.current.accentPodcasts
    val AccentAudio: Color @Composable @ReadOnlyComposable get() = LocalSubcolabPalette.current.accentAudio
    val AccentRecent: Color @Composable @ReadOnlyComposable get() = LocalSubcolabPalette.current.accentRecent
    val AccentFolders: Color @Composable @ReadOnlyComposable get() = LocalSubcolabPalette.current.accentFolders
    val AccentPlaylists: Color @Composable @ReadOnlyComposable get() = LocalSubcolabPalette.current.accentPlaylists
    val AccentArtists: Color @Composable @ReadOnlyComposable get() = LocalSubcolabPalette.current.accentArtists
    val AccentFfmpeg: Color @Composable @ReadOnlyComposable get() = LocalSubcolabPalette.current.accentFfmpeg

    // Cinema Player Exception (always cinema-black + high-contrast yellow subtitles regardless of Light/Dark mode)
    val CinemaBackground = Color(0xFF000000)
    val CinemaSubtitleYellow = Color(0xFFFFFF00)
    val CinemaSkyBlue = Color(0xFF7CC4FA)

    // Preserved semantic aliases so all screens adapt seamlessly to Light & Dark mode
    val Obsidian: Color @Composable @ReadOnlyComposable get() = CreamBg
    val SurfaceDark: Color @Composable @ReadOnlyComposable get() = CardSurface
    val SurfaceElevated: Color @Composable @ReadOnlyComposable get() = CardSurfaceAlt
    val BorderSubtle: Color @Composable @ReadOnlyComposable get() = WarmBorder
    val SubtitleYellow: Color @Composable @ReadOnlyComposable get() = SagePrimary
    val SubtitleYellowDark: Color @Composable @ReadOnlyComposable get() = SageContainer
    val GpuCyan: Color @Composable @ReadOnlyComposable get() = SkyAccent
    val GpuCyanDark: Color @Composable @ReadOnlyComposable get() = SkyContainer
}

private fun buildColorScheme(palette: SubcolabPalette, isDark: Boolean) = if (isDark) {
    darkColorScheme(
        primary = palette.sagePrimary,
        onPrimary = if (palette === MinimalDarkPalette) Color(0xFF0A0A0C) else Color(0xFFFFFFFF),
        primaryContainer = palette.sageContainer,
        onPrimaryContainer = palette.skyTextStrong,
        secondary = palette.skyAccent,
        onSecondary = Color(0xFF0E1726),
        secondaryContainer = palette.skyContainer,
        onSecondaryContainer = palette.skyTextStrong,
        tertiary = palette.successGreen,
        onTertiary = Color(0xFF0B2418),
        background = palette.creamBg,
        onBackground = palette.textPrimary,
        surface = palette.cardSurface,
        onSurface = palette.textPrimary,
        surfaceVariant = palette.cardSurfaceAlt,
        onSurfaceVariant = palette.textSecondary,
        outline = palette.warmBorder,
        error = palette.dangerRed,
        onError = Color(0xFFFFFFFF),
    )
} else {
    lightColorScheme(
        primary = palette.sagePrimary,
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = palette.sageContainer,
        onPrimaryContainer = palette.sagePrimary,
        secondary = palette.skyAccent,
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = palette.skyContainer,
        onSecondaryContainer = palette.skyTextStrong,
        tertiary = palette.successGreen,
        onTertiary = Color(0xFFFFFFFF),
        background = palette.creamBg,
        onBackground = palette.textPrimary,
        surface = palette.cardSurface,
        onSurface = palette.textPrimary,
        surfaceVariant = palette.cardSurfaceAlt,
        onSurfaceVariant = palette.textSecondary,
        outline = palette.warmBorder,
        error = palette.dangerRed,
        onError = Color(0xFFFFFFFF),
    )
}

private fun buildTypography(palette: SubcolabPalette): Typography = Typography(
    headlineMedium = TextStyle(
        fontSize = 24.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.3).sp,
        color = palette.textPrimary,
    ),
    titleLarge = TextStyle(
        fontSize = 19.sp,
        fontWeight = FontWeight.SemiBold,
        color = palette.textPrimary,
    ),
    titleMedium = TextStyle(
        fontSize = 15.sp,
        fontWeight = FontWeight.SemiBold,
        color = palette.textPrimary,
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        color = palette.textPrimary,
    ),
    bodySmall = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        color = palette.textSecondary,
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.3.sp,
    ),
)

@Composable
fun isSubcolabDarkTheme(themeMode: ThemeMode): Boolean = when (themeMode) {
    ThemeMode.SOFT_DARK -> true
    ThemeMode.DARK -> true
    ThemeMode.LIGHT -> false
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
}

fun resolveSubcolabStyleTokens(uiStyle: UiStyle): SubcolabStyleTokens = when (uiStyle) {
    UiStyle.CURRENT -> CurrentStyleTokens
    UiStyle.INDUSTRIAL_CYBERPUNK -> IndustrialStyleTokens
    UiStyle.LIQUID_GLASS -> LiquidGlassStyleTokens
    UiStyle.MINIMAL -> MinimalStyleTokens
}

@Composable
fun SubcolabTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    uiStyle: UiStyle = UiStyle.CURRENT,
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val isDark = when (themeMode) {
        ThemeMode.SOFT_DARK -> true
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> systemDark
    }
    val palette = when (uiStyle) {
        UiStyle.CURRENT -> when (themeMode) {
            ThemeMode.SOFT_DARK -> SoftDarkPalette
            ThemeMode.LIGHT -> LightPalette
            ThemeMode.DARK -> DarkPalette
            ThemeMode.SYSTEM -> if (systemDark) DarkPalette else LightPalette
        }
        UiStyle.INDUSTRIAL_CYBERPUNK -> if (isDark) IndustrialDarkPalette else IndustrialLightPalette
        UiStyle.LIQUID_GLASS -> if (isDark) LiquidGlassDarkPalette else LiquidGlassLightPalette
        UiStyle.MINIMAL -> if (isDark) MinimalDarkPalette else MinimalLightPalette
    }
    val styleTokens = resolveSubcolabStyleTokens(uiStyle)
    val colorScheme = buildColorScheme(palette, isDark)

    CompositionLocalProvider(
        LocalSubcolabPalette provides palette,
        LocalUiStyle provides uiStyle,
        LocalSubcolabStyle provides styleTokens,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = buildTypography(palette),
            content = content,
        )
    }
}
