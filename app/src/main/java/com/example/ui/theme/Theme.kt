package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

enum class CampusThemeMode(
    val key: String,
    val label: String,
    val emoji: String,
    val description: String
) {
    MIDNIGHT("midnight", "Midnight", "🌙", "Deep obsidian slate with electric indigo"),
    OCEAN("ocean", "Ocean", "🌊", "Abyssal navy with luminous sky cyan"),
    FOREST("forest", "Forest", "🌲", "Deep woodland slate with emerald glow");

    fun next(): CampusThemeMode {
        val all = entries
        return all[(ordinal + 1) % all.size]
    }

    companion object {
        fun fromKey(key: String?): CampusThemeMode =
            entries.firstOrNull { it.key == key } ?: MIDNIGHT
    }
}

enum class CampusBrightnessMode(
    val key: String,
    val label: String
) {
    SYSTEM("system", "System"),
    DARK("dark", "Dark"),
    LIGHT("light", "Light");

    companion object {
        fun fromKey(key: String?): CampusBrightnessMode =
            entries.firstOrNull { it.key == key } ?: DARK
    }
}

@Immutable
data class CampusPalette(
    val mode: CampusThemeMode,
    val isDark: Boolean,
    val sidebarBg: Color,
    val surfaceElevated: Color,
    val surfaceCard: Color,
    val borderSubtle: Color,
    val accentSoft: Color,
    val onlineGreen: Color,
    val inactiveAmber: Color,
    val studyingAmber: Color,
    val awaySlate: Color,
    val offlineGray: Color,
    val dangerRose: Color,
    val celebrationViolet: Color,
    val codeBackground: Color,
    val codeText: Color,
    val mentionBackground: Color,
    val mentionText: Color
)

private val MidnightDarkScheme: ColorScheme = darkColorScheme(
    primary = Color(0xFF6366F1),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFF312E81),
    onPrimaryContainer = Color(0xFFE0E7FF),
    secondary = Color(0xFF818CF8),
    onSecondary = Color(0xFF0F172A),
    secondaryContainer = Color(0xFF1E293B),
    onSecondaryContainer = Color(0xFFCBD5E1),
    tertiary = Color(0xFF22D3EE),
    onTertiary = Color(0xFF082F49),
    background = Color(0xFF020617),
    onBackground = Color(0xFFF1F5F9),
    surface = Color(0xFF0F172A),
    onSurface = Color(0xFFF1F5F9),
    surfaceVariant = Color(0xFF1E293B),
    onSurfaceVariant = Color(0xFF94A3B8),
    outline = Color(0xFF334155),
    outlineVariant = Color(0xFF1E293B),
    error = Color(0xFFF43F5E),
    onError = Color(0xFFFFFFFF)
)

private val MidnightLightScheme: ColorScheme = lightColorScheme(
    primary = Color(0xFF4F46E5),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE0E7FF),
    onPrimaryContainer = Color(0xFF1E1B4B),
    secondary = Color(0xFF6366F1),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFEEF2FF),
    onSecondaryContainer = Color(0xFF312E81),
    tertiary = Color(0xFF0891B2),
    onTertiary = Color(0xFFFFFFFF),
    background = Color(0xFFF8FAFC),
    onBackground = Color(0xFF0F172A),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFF1F5F9),
    onSurfaceVariant = Color(0xFF475569),
    outline = Color(0xFFCBD5E1),
    outlineVariant = Color(0xFFE2E8F0),
    error = Color(0xFFE11D48),
    onError = Color(0xFFFFFFFF)
)

private val OceanDarkScheme: ColorScheme = darkColorScheme(
    primary = Color(0xFF38BDF8),
    onPrimary = Color(0xFF031326),
    primaryContainer = Color(0xFF0C4A6E),
    onPrimaryContainer = Color(0xFFE0F2FE),
    secondary = Color(0xFF0284C7),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFF0D325E),
    onSecondaryContainer = Color(0xFFBAE6FD),
    tertiary = Color(0xFF2DD4BF),
    onTertiary = Color(0xFF042F2E),
    background = Color(0xFF031326),
    onBackground = Color(0xFFF0F9FF),
    surface = Color(0xFF071F3D),
    onSurface = Color(0xFFF0F9FF),
    surfaceVariant = Color(0xFF0D325E),
    onSurfaceVariant = Color(0xFF7DD3FC),
    outline = Color(0xFF1E4E8C),
    outlineVariant = Color(0xFF0D325E),
    error = Color(0xFFFB7185),
    onError = Color(0xFFFFFFFF)
)

private val OceanLightScheme: ColorScheme = lightColorScheme(
    primary = Color(0xFF0284C7),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE0F2FE),
    onPrimaryContainer = Color(0xFF0C4A6E),
    secondary = Color(0xFF0EA5E9),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFF0F9FF),
    onSecondaryContainer = Color(0xFF075985),
    tertiary = Color(0xFF0D9488),
    onTertiary = Color(0xFFFFFFFF),
    background = Color(0xFFF0F9FF),
    onBackground = Color(0xFF082F49),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF082F49),
    surfaceVariant = Color(0xFFE0F2FE),
    onSurfaceVariant = Color(0xFF0369A1),
    outline = Color(0xFFBAE6FD),
    outlineVariant = Color(0xFFE0F2FE),
    error = Color(0xFFE11D48),
    onError = Color(0xFFFFFFFF)
)

private val ForestDarkScheme: ColorScheme = darkColorScheme(
    primary = Color(0xFF34D399),
    onPrimary = Color(0xFF051910),
    primaryContainer = Color(0xFF065F46),
    onPrimaryContainer = Color(0xFFD1FAE5),
    secondary = Color(0xFF10B981),
    onSecondary = Color(0xFF022C22),
    secondaryContainer = Color(0xFF12422B),
    onSecondaryContainer = Color(0xFFA7F3D0),
    tertiary = Color(0xFFFBBF24),
    onTertiary = Color(0xFF451A03),
    background = Color(0xFF051910),
    onBackground = Color(0xFFECFDF5),
    surface = Color(0xFF0A291B),
    onSurface = Color(0xFFECFDF5),
    surfaceVariant = Color(0xFF12422B),
    onSurfaceVariant = Color(0xFF6EE7B7),
    outline = Color(0xFF1B613E),
    outlineVariant = Color(0xFF12422B),
    error = Color(0xFFFB7185),
    onError = Color(0xFFFFFFFF)
)

private val ForestLightScheme: ColorScheme = lightColorScheme(
    primary = Color(0xFF059669),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD1FAE5),
    onPrimaryContainer = Color(0xFF064E3B),
    secondary = Color(0xFF10B981),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFECFDF5),
    onSecondaryContainer = Color(0xFF065F46),
    tertiary = Color(0xFFD97706),
    onTertiary = Color(0xFFFFFFFF),
    background = Color(0xFFF0FDF4),
    onBackground = Color(0xFF052E16),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF052E16),
    surfaceVariant = Color(0xFFDCFCE7),
    onSurfaceVariant = Color(0xFF047857),
    outline = Color(0xFFA7F3D0),
    outlineVariant = Color(0xFFD1FAE5),
    error = Color(0xFFE11D48),
    onError = Color(0xFFFFFFFF)
)

private fun paletteFor(mode: CampusThemeMode, isDark: Boolean): CampusPalette {
    if (!isDark) {
        return when (mode) {
            CampusThemeMode.MIDNIGHT -> CampusPalette(
                mode = mode,
                isDark = false,
                sidebarBg = Color(0xFFF1F5F9),
                surfaceElevated = Color(0xFFFFFFFF),
                surfaceCard = Color(0xFFF8FAFC),
                borderSubtle = Color(0xFFE2E8F0),
                accentSoft = Color(0x1F4F46E5),
                onlineGreen = Color(0xFF059669),
                inactiveAmber = Color(0xFFD97706),
                studyingAmber = Color(0xFFB45309),
                awaySlate = Color(0xFF64748B),
                offlineGray = Color(0xFF94A3B8),
                dangerRose = Color(0xFFE11D48),
                celebrationViolet = Color(0xFF9333EA),
                codeBackground = Color(0xFFF1F5F9),
                codeText = Color(0xFF1E293B),
                mentionBackground = Color(0x244F46E5),
                mentionText = Color(0xFF4338CA)
            )
            CampusThemeMode.OCEAN -> CampusPalette(
                mode = mode,
                isDark = false,
                sidebarBg = Color(0xFFE0F2FE),
                surfaceElevated = Color(0xFFFFFFFF),
                surfaceCard = Color(0xFFF0F9FF),
                borderSubtle = Color(0xFFBAE6FD),
                accentSoft = Color(0x1F0284C7),
                onlineGreen = Color(0xFF0D9488),
                inactiveAmber = Color(0xFFD97706),
                studyingAmber = Color(0xFFB45309),
                awaySlate = Color(0xFF64748B),
                offlineGray = Color(0xFF94A3B8),
                dangerRose = Color(0xFFE11D48),
                celebrationViolet = Color(0xFF7C3AED),
                codeBackground = Color(0xFFE0F2FE),
                codeText = Color(0xFF0C4A6E),
                mentionBackground = Color(0x240284C7),
                mentionText = Color(0xFF0369A1)
            )
            CampusThemeMode.FOREST -> CampusPalette(
                mode = mode,
                isDark = false,
                sidebarBg = Color(0xFFDCFCE7),
                surfaceElevated = Color(0xFFFFFFFF),
                surfaceCard = Color(0xFFF0FDF4),
                borderSubtle = Color(0xFFA7F3D0),
                accentSoft = Color(0x1F059669),
                onlineGreen = Color(0xFF059669),
                inactiveAmber = Color(0xFFD97706),
                studyingAmber = Color(0xFFB45309),
                awaySlate = Color(0xFF64748B),
                offlineGray = Color(0xFF94A3B8),
                dangerRose = Color(0xFFE11D48),
                celebrationViolet = Color(0xFF7C3AED),
                codeBackground = Color(0xFFDCFCE7),
                codeText = Color(0xFF064E3B),
                mentionBackground = Color(0x24059669),
                mentionText = Color(0xFF047857)
            )
        }
    }

    return when (mode) {
        CampusThemeMode.MIDNIGHT -> CampusPalette(
            mode = mode,
            isDark = true,
            sidebarBg = Color(0xFF0B1120),
            surfaceElevated = Color(0xFF162033),
            surfaceCard = Color(0xFF1E293B),
            borderSubtle = Color(0xFF1E293B),
            accentSoft = Color(0x296366F1),
            onlineGreen = Color(0xFF10B981),
            inactiveAmber = Color(0xFFFBBF24),
            studyingAmber = Color(0xFFF59E0B),
            awaySlate = Color(0xFF94A3B8),
            offlineGray = Color(0xFF475569),
            dangerRose = Color(0xFFF43F5E),
            celebrationViolet = Color(0xFFA855F7),
            codeBackground = Color(0xFF0B1221),
            codeText = Color(0xFF7DD3FC),
            mentionBackground = Color(0x386366F1),
            mentionText = Color(0xFFA5B4FC)
        )

        CampusThemeMode.OCEAN -> CampusPalette(
            mode = mode,
            isDark = true,
            sidebarBg = Color(0xFF051830),
            surfaceElevated = Color(0xFF0A274A),
            surfaceCard = Color(0xFF0D325E),
            borderSubtle = Color(0xFF16437A),
            accentSoft = Color(0x2938BDF8),
            onlineGreen = Color(0xFF2DD4BF),
            inactiveAmber = Color(0xFFFBBF24),
            studyingAmber = Color(0xFFF59E0B),
            awaySlate = Color(0xFF94A3B8),
            offlineGray = Color(0xFF475569),
            dangerRose = Color(0xFFFB7185),
            celebrationViolet = Color(0xFFC084FC),
            codeBackground = Color(0xFF031326),
            codeText = Color(0xFF67E8F9),
            mentionBackground = Color(0x3838BDF8),
            mentionText = Color(0xFFBAE6FD)
        )

        CampusThemeMode.FOREST -> CampusPalette(
            mode = mode,
            isDark = true,
            sidebarBg = Color(0xFF072115),
            surfaceElevated = Color(0xFF0E3523),
            surfaceCard = Color(0xFF12422B),
            borderSubtle = Color(0xFF1A5A3A),
            accentSoft = Color(0x2934D399),
            onlineGreen = Color(0xFF34D399),
            inactiveAmber = Color(0xFFFBBF24),
            studyingAmber = Color(0xFFF59E0B),
            awaySlate = Color(0xFF6EE7B7).copy(alpha = 0.6f),
            offlineGray = Color(0xFF475569),
            dangerRose = Color(0xFFFB7185),
            celebrationViolet = Color(0xFFA78BFA),
            codeBackground = Color(0xFF04140D),
            codeText = Color(0xFF6EE7B7),
            mentionBackground = Color(0x3834D399),
            mentionText = Color(0xFFA7F3D0)
        )
    }
}

val LocalCampusPalette = staticCompositionLocalOf { paletteFor(CampusThemeMode.MIDNIGHT, true) }

private val AppShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(26.dp)
)

@Composable
fun resolveIsDark(brightnessMode: CampusBrightnessMode): Boolean = when (brightnessMode) {
    CampusBrightnessMode.DARK -> true
    CampusBrightnessMode.LIGHT -> false
    CampusBrightnessMode.SYSTEM -> isSystemInDarkTheme()
}

@Composable
fun CampusConnectTheme(
    themeMode: CampusThemeMode = CampusThemeMode.MIDNIGHT,
    brightnessMode: CampusBrightnessMode = CampusBrightnessMode.DARK,
    content: @Composable () -> Unit
) {
    val isDark = resolveIsDark(brightnessMode)
    val colorScheme = when (themeMode) {
        CampusThemeMode.MIDNIGHT -> if (isDark) MidnightDarkScheme else MidnightLightScheme
        CampusThemeMode.OCEAN -> if (isDark) OceanDarkScheme else OceanLightScheme
        CampusThemeMode.FOREST -> if (isDark) ForestDarkScheme else ForestLightScheme
    }
    val palette = paletteFor(themeMode, isDark)

    CompositionLocalProvider(LocalCampusPalette provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = AppTypography,
            shapes = AppShapes,
            content = content
        )
    }
}
