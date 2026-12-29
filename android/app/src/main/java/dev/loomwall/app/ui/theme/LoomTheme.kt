package dev.loomwall.app.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

data class LoomPalette(
    val id: String,
    val name: String,
    val subtitle: String,
    val isDark: Boolean,
    val bg: Color,
    val surface: Color,
    val surfaceHigh: Color,
    val divider: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val accent: Color,
    val onAccent: Color,
    val navBg: Color,
    val ambientDefault: Color,
)

object LoomThemes {
    val Obsidian = LoomPalette(
        id = "obsidian",
        name = "曜石",
        subtitle = "纯黑画廊 · 随封面晕染",
        isDark = true,
        bg = Color(0xFF09090B),
        surface = Color(0xFF141417),
        surfaceHigh = Color(0xFF1E1E22),
        divider = Color(0x18FFFFFF),
        textPrimary = Color(0xFFF5F5F7),
        textSecondary = Color(0xFF9C9CA4),
        textTertiary = Color(0xFF63636B),
        accent = Color(0xFFFFFFFF),
        onAccent = Color(0xFF0A0A0C),
        navBg = Color(0xE80C0C0E),
        ambientDefault = Color(0xFF3A4154),
    )

    val Daylight = LoomPalette(
        id = "daylight",
        name = "素白",
        subtitle = "干净日光 · 墨黑对照",
        isDark = false,
        bg = Color(0xFFF5F5F7),
        surface = Color(0xFFFFFFFF),
        surfaceHigh = Color(0xFFEBEBF0),
        divider = Color(0x14000000),
        textPrimary = Color(0xFF111113),
        textSecondary = Color(0xFF5D5D66),
        textTertiary = Color(0xFF8E8E98),
        accent = Color(0xFF111113),
        onAccent = Color(0xFFFFFFFF),
        navBg = Color(0xEEF8F8FA),
        ambientDefault = Color(0xFFB4BED4),
    )

    val WarmStone = LoomPalette(
        id = "stone",
        name = "暖岩",
        subtitle = "低饱和胶片 · 柔和奶油",
        isDark = true,
        bg = Color(0xFF131210),
        surface = Color(0xFF1D1B18),
        surfaceHigh = Color(0xFF282521),
        divider = Color(0x1CEFE8DC),
        textPrimary = Color(0xFFF0EAE0),
        textSecondary = Color(0xFFA89F92),
        textTertiary = Color(0xFF71695E),
        accent = Color(0xFFEAE1D2),
        onAccent = Color(0xFF161412),
        navBg = Color(0xEB151412),
        ambientDefault = Color(0xFF5A4E3E),
    )

    val Crimson = LoomPalette(
        id = "crimson",
        name = "绯点",
        subtitle = "哑光炭黑 · 朱红克制",
        isDark = true,
        bg = Color(0xFF0C0C0D),
        surface = Color(0xFF161618),
        surfaceHigh = Color(0xFF212124),
        divider = Color(0x18FFFFFF),
        textPrimary = Color(0xFFF7F7F8),
        textSecondary = Color(0xFF9A9AA1),
        textTertiary = Color(0xFF5F5F66),
        accent = Color(0xFFE0343A),
        onAccent = Color(0xFFFFFFFF),
        navBg = Color(0xEE0D0D0F),
        ambientDefault = Color(0xFF5A2528),
    )

    val All = listOf(Obsidian, Daylight, WarmStone, Crimson)

    fun byId(id: String?): LoomPalette = All.firstOrNull { it.id == id } ?: Obsidian
}

private val LocalLoomPalette = staticCompositionLocalOf { LoomThemes.Obsidian }

val LoomColors: LoomPalette
    @Composable
    @ReadOnlyComposable
    get() = LocalLoomPalette.current

@Composable
fun LoomTheme(
    palette: LoomPalette = LoomThemes.Obsidian,
    content: @Composable () -> Unit,
) {
    val anim = tween<Color>(durationMillis = 280)
    val smooth = palette.copy(
        bg = animateColorAsState(palette.bg, anim, label = "bg").value,
        surface = animateColorAsState(palette.surface, anim, label = "surface").value,
        surfaceHigh = animateColorAsState(palette.surfaceHigh, anim, label = "surfaceHigh").value,
        textPrimary = animateColorAsState(palette.textPrimary, anim, label = "textPrimary").value,
        textSecondary = animateColorAsState(palette.textSecondary, anim, label = "textSecondary").value,
        accent = animateColorAsState(palette.accent, anim, label = "accent").value,
        onAccent = animateColorAsState(palette.onAccent, anim, label = "onAccent").value,
        navBg = animateColorAsState(palette.navBg, anim, label = "navBg").value,
    )

    val scheme = if (smooth.isDark) {
        darkColorScheme(
            primary = smooth.accent,
            onPrimary = smooth.onAccent,
            background = smooth.bg,
            onBackground = smooth.textPrimary,
            surface = smooth.surface,
            onSurface = smooth.textPrimary,
            surfaceVariant = smooth.surfaceHigh,
            onSurfaceVariant = smooth.textSecondary,
            outline = smooth.divider,
        )
    } else {
        lightColorScheme(
            primary = smooth.accent,
            onPrimary = smooth.onAccent,
            background = smooth.bg,
            onBackground = smooth.textPrimary,
            surface = smooth.surface,
            onSurface = smooth.textPrimary,
            surfaceVariant = smooth.surfaceHigh,
            onSurfaceVariant = smooth.textSecondary,
            outline = smooth.divider,
        )
    }

    CompositionLocalProvider(LocalLoomPalette provides smooth) {
        MaterialTheme(
            colorScheme = scheme,
            content = content,
        )
    }
}
