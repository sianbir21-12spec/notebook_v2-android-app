package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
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

@Immutable
data class CampusPalette(
    val mode: CampusThemeMode,
    val sidebarBg: Color,
    val surfaceElevated: Color,
    val surfaceCard: Color,
    val borderSubtle: Color,
    val accentSoft: Color,
    val onlineGreen: Color,
    val studyingAmber: Color,
    val awaySlate: Color,
    val dangerRose: Color,
    val celebrationViolet: Color,
    val codeBackground: Color,
    val codeText: Color,
    val mentionBackground: Color,
    val mentionText: Color
)

private val MidnightScheme: ColorScheme = darkColorScheme(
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

private val OceanScheme: ColorScheme = darkColorScheme(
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

private val ForestScheme: ColorScheme = darkColorScheme(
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

private fun paletteFor(mode: CampusThemeMode): CampusPalette = when (mode) {
    CampusThemeMode.MIDNIGHT -> CampusPalette(
        mode = mode,
        sidebarBg = Color(0xFF0B1120),
        surfaceElevated = Color(0xFF162033),
        surfaceCard = Color(0xFF1E293B),
        borderSubtle = Color(0xFF1E293B),
        accentSoft = Color(0x296366F1),
        onlineGreen = Color(0xFF10B981),
        studyingAmber = Color(0xFFF59E0B),
        awaySlate = Color(0xFF64748B),
        dangerRose = Color(0xFFF43F5E),
        celebrationViolet = Color(0xFFA855F7),
        codeBackground = Color(0xFF0B1221),
        codeText = Color(0xFF7DD3FC),
        mentionBackground = Color(0x386366F1),
        mentionText = Color(0xFFA5B4FC)
    )

    CampusThemeMode.OCEAN -> CampusPalette(
        mode = mode,
        sidebarBg = Color(0xFF051830),
        surfaceElevated = Color(0xFF0A274A),
        surfaceCard = Color(0xFF0D325E),
        borderSubtle = Color(0xFF16437A),
        accentSoft = Color(0x2938BDF8),
        onlineGreen = Color(0xFF2DD4BF),
        studyingAmber = Color(0xFFFBBF24),
        awaySlate = Color(0xFF64748B),
        dangerRose = Color(0xFFFB7185),
        celebrationViolet = Color(0xFFC084FC),
        codeBackground = Color(0xFF031326),
        codeText = Color(0xFF67E8F9),
        mentionBackground = Color(0x3838BDF8),
        mentionText = Color(0xFFBAE6FD)
    )

    CampusThemeMode.FOREST -> CampusPalette(
        mode = mode,
        sidebarBg = Color(0xFF072115),
        surfaceElevated = Color(0xFF0E3523),
        surfaceCard = Color(0xFF12422B),
        borderSubtle = Color(0xFF1A5A3A),
        accentSoft = Color(0x2934D399),
        onlineGreen = Color(0xFF34D399),
        studyingAmber = Color(0xFFFBBF24),
        awaySlate = Color(0xFF6EE7B7).copy(alpha = 0.55f),
        dangerRose = Color(0xFFFB7185),
        celebrationViolet = Color(0xFFA78BFA),
        codeBackground = Color(0xFF04140D),
        codeText = Color(0xFF6EE7B7),
        mentionBackground = Color(0x3834D399),
        mentionText = Color(0xFFA7F3D0)
    )
}

val LocalCampusPalette = staticCompositionLocalOf { paletteFor(CampusThemeMode.MIDNIGHT) }

private val AppShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(26.dp)
)

@Composable
fun CampusConnectTheme(
    themeMode: CampusThemeMode = CampusThemeMode.MIDNIGHT,
    content: @Composable () -> Unit
) {
    val colorScheme = when (themeMode) {
        CampusThemeMode.MIDNIGHT -> MidnightScheme
        CampusThemeMode.OCEAN -> OceanScheme
        CampusThemeMode.FOREST -> ForestScheme
    }
    val palette = paletteFor(themeMode)

    CompositionLocalProvider(LocalCampusPalette provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = AppTypography,
            shapes = AppShapes,
            content = content
        )
    }
}
