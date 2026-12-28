package com.ljyh.mei.ui.theme

import androidx.annotation.StringRes
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.datastore.preferences.core.Preferences
import com.ljyh.mei.R
import com.ljyh.mei.constants.AccentColorKey
import com.ljyh.mei.constants.DiyBackgroundColorKey
import com.ljyh.mei.constants.DiyContentColorKey
import com.ljyh.mei.constants.DiyPlayerAccentColorKey
import com.ljyh.mei.constants.DiySecondaryContentColorKey
import com.ljyh.mei.constants.DiySurfaceColorKey
import com.ljyh.mei.constants.DiyThemeEnabledKey
import com.ljyh.mei.utils.color.ColorExtractionUtils
import io.github.neoruaa.glasmio.core.GlassColors

@Immutable
data class ThemeDiyConfig(
    val enabled: Boolean = false,
    val accentColor: Color? = null,
    val backgroundColor: Color? = null,
    val surfaceColor: Color? = null,
    val contentColor: Color? = null,
    val secondaryContentColor: Color? = null,
    val playerAccentColor: Color? = null,
) {
    val hasAnyCustomColor: Boolean
        get() = accentColor != null ||
            backgroundColor != null ||
            surfaceColor != null ||
            contentColor != null ||
            secondaryContentColor != null ||
            playerAccentColor != null

    val effectivePlayerAccent: Color?
        get() = if (enabled) playerAccentColor ?: accentColor else null

    fun applyToColorScheme(base: ColorScheme, isDark: Boolean): ColorScheme {
        if (!enabled) return base
        val resolvedAccent = accentColor ?: base.primary
        val resolvedOnAccent = if (accentColor != null) {
            ColorExtractionUtils.accentContentColor(resolvedAccent)
        } else {
            base.onPrimary
        }
        val resolvedBg = backgroundColor ?: base.background
        val resolvedSurface = surfaceColor ?: base.surface
        val resolvedContent = contentColor ?: base.onBackground
        val resolvedSecondary = secondaryContentColor ?: base.onSurfaceVariant
        val containerHigh = if (surfaceColor != null) {
            shiftSurfaceBrightness(resolvedSurface, if (isDark) 0.08f else -0.04f)
        } else {
            base.surfaceContainerHigh
        }
        val containerHighest = if (surfaceColor != null) {
            shiftSurfaceBrightness(resolvedSurface, if (isDark) 0.14f else -0.08f)
        } else {
            base.surfaceContainerHighest
        }
        return base.copy(
            primary = resolvedAccent,
            onPrimary = resolvedOnAccent,
            primaryContainer = resolvedAccent.copy(alpha = if (isDark) 0.26f else 0.16f),
            background = resolvedBg,
            onBackground = resolvedContent,
            surface = resolvedSurface,
            onSurface = resolvedContent,
            surfaceVariant = surfaceColor ?: backgroundColor ?: base.surfaceVariant,
            onSurfaceVariant = resolvedSecondary,
            surfaceDim = backgroundColor ?: base.surfaceDim,
            surfaceBright = containerHigh,
            surfaceContainerLowest = backgroundColor ?: base.surfaceContainerLowest,
            surfaceContainerLow = resolvedSurface,
            surfaceContainer = resolvedSurface,
            surfaceContainerHigh = containerHigh,
            surfaceContainerHighest = containerHighest,
        )
    }

    fun applyToGlassColors(base: GlassColors): GlassColors {
        if (!enabled) return base
        val resolvedAccent = accentColor ?: base.accent
        val resolvedContent = contentColor ?: base.content
        val resolvedSecondary = secondaryContentColor ?: if (contentColor != null) {
            contentColor.copy(alpha = if (base.isDark) 0.70f else 0.60f)
        } else {
            base.secondaryContent
        }
        val resolvedTertiary = if (secondaryContentColor != null || contentColor != null) {
            resolvedSecondary.copy(alpha = 0.45f)
        } else {
            base.tertiaryContent
        }
        val resolvedGroupedBg = backgroundColor ?: base.groupedBackground
        val resolvedElevatedBg = surfaceColor ?: base.elevatedBackground
        val resolvedContainer = surfaceColor?.copy(alpha = if (base.isDark) 0.62f else 0.72f) ?: base.container
        return base.copy(
            accent = resolvedAccent,
            content = resolvedContent,
            secondaryContent = resolvedSecondary,
            tertiaryContent = resolvedTertiary,
            container = resolvedContainer,
            prominentContainer = resolvedAccent.copy(alpha = if (base.isDark) 0.76f else 0.84f),
            groupedBackground = resolvedGroupedBg,
            elevatedBackground = resolvedElevatedBg,
        )
    }

    companion object {
        val Disabled = ThemeDiyConfig(enabled = false)

        fun fromPreferences(preferences: Preferences?): ThemeDiyConfig {
            if (preferences == null) return Disabled
            val enabled = preferences[DiyThemeEnabledKey] == true
            return ThemeDiyConfig(
                enabled = enabled,
                accentColor = preferences[AccentColorKey]?.let { Color(it.toInt()) },
                backgroundColor = preferences[DiyBackgroundColorKey]?.let { Color(it.toInt()) },
                surfaceColor = preferences[DiySurfaceColorKey]?.let { Color(it.toInt()) },
                contentColor = preferences[DiyContentColorKey]?.let { Color(it.toInt()) },
                secondaryContentColor = preferences[DiySecondaryContentColorKey]?.let { Color(it.toInt()) },
                playerAccentColor = preferences[DiyPlayerAccentColorKey]?.let { Color(it.toInt()) },
            )
        }
    }
}

val LocalThemeDiyConfig = androidx.compose.runtime.staticCompositionLocalOf { ThemeDiyConfig.Disabled }

@Immutable
data class ThemeDiyPreset(
    val id: String,
    @param:StringRes val nameRes: Int,
    val accent: Color,
    val lightBackground: Color,
    val lightSurface: Color,
    val lightContent: Color,
    val lightSecondary: Color,
    val darkBackground: Color,
    val darkSurface: Color,
    val darkContent: Color,
    val darkSecondary: Color,
    val playerAccent: Color = accent,
) {
    fun previewBackground(isDark: Boolean): Color = if (isDark) darkBackground else lightBackground
    fun previewSurface(isDark: Boolean): Color = if (isDark) darkSurface else lightSurface
    fun previewContent(isDark: Boolean): Color = if (isDark) darkContent else lightContent
    fun previewSecondary(isDark: Boolean): Color = if (isDark) darkSecondary else lightSecondary
}

val ThemeDiyPresets: List<ThemeDiyPreset> = listOf(
    ThemeDiyPreset(
        id = "coral",
        nameRes = R.string.theme_diy_preset_coral,
        accent = Color(0xFFFF3B30),
        lightBackground = Color(0xFFF6F2F2),
        lightSurface = Color(0xFFFFFFFF),
        lightContent = Color(0xFF1A1212),
        lightSecondary = Color(0xFF705858),
        darkBackground = Color(0xFF0E0909),
        darkSurface = Color(0xFF1F1616),
        darkContent = Color(0xFFFFFFFF),
        darkSecondary = Color(0xB8F5DADA),
    ),
    ThemeDiyPreset(
        id = "sakura",
        nameRes = R.string.theme_diy_preset_sakura,
        accent = Color(0xFFE85D88),
        lightBackground = Color(0xFFFDF2F6),
        lightSurface = Color(0xFFFFFFFF),
        lightContent = Color(0xFF2B131C),
        lightSecondary = Color(0xFF835567),
        darkBackground = Color(0xFF140B10),
        darkSurface = Color(0xFF24151D),
        darkContent = Color(0xFFFFF5F8),
        darkSecondary = Color(0xB8F3C9D8),
    ),
    ThemeDiyPreset(
        id = "aurora",
        nameRes = R.string.theme_diy_preset_aurora,
        accent = Color(0xFF0FA99D),
        lightBackground = Color(0xFFF0F8F7),
        lightSurface = Color(0xFFFFFFFF),
        lightContent = Color(0xFF0D2422),
        lightSecondary = Color(0xFF4B7370),
        darkBackground = Color(0xFF071314),
        darkSurface = Color(0xFF112426),
        darkContent = Color(0xFFF2FFFD),
        darkSecondary = Color(0xB8BCE5E1),
    ),
    ThemeDiyPreset(
        id = "violet",
        nameRes = R.string.theme_diy_preset_violet,
        accent = Color(0xFF8B5CF6),
        lightBackground = Color(0xFFF5F2FD),
        lightSurface = Color(0xFFFFFFFF),
        lightContent = Color(0xFF1D1533),
        lightSecondary = Color(0xFF635685),
        darkBackground = Color(0xFF0D0A18),
        darkSurface = Color(0xFF1B1530),
        darkContent = Color(0xFFF8F5FF),
        darkSecondary = Color(0xB8D6CCF5),
    ),
    ThemeDiyPreset(
        id = "amber",
        nameRes = R.string.theme_diy_preset_amber,
        accent = Color(0xFFE68A00),
        lightBackground = Color(0xFFFBF7EF),
        lightSurface = Color(0xFFFFFFFF),
        lightContent = Color(0xFF261C0D),
        lightSecondary = Color(0xFF7A6646),
        darkBackground = Color(0xFF130F08),
        darkSurface = Color(0xFF241D11),
        darkContent = Color(0xFFFFFAF0),
        darkSecondary = Color(0xB8EFE0C2),
    ),
    ThemeDiyPreset(
        id = "forest",
        nameRes = R.string.theme_diy_preset_forest,
        accent = Color(0xFF2E9E5B),
        lightBackground = Color(0xFFF1F8F3),
        lightSurface = Color(0xFFFFFFFF),
        lightContent = Color(0xFF112418),
        lightSecondary = Color(0xFF4F735C),
        darkBackground = Color(0xFF09140D),
        darkSurface = Color(0xFF14261B),
        darkContent = Color(0xFFF3FFF7),
        darkSecondary = Color(0xB8C3E6CF),
    ),
    ThemeDiyPreset(
        id = "ocean",
        nameRes = R.string.theme_diy_preset_ocean,
        accent = Color(0xFF2F7CF6),
        lightBackground = Color(0xFFF1F5FC),
        lightSurface = Color(0xFFFFFFFF),
        lightContent = Color(0xFF101C33),
        lightSecondary = Color(0xFF51658A),
        darkBackground = Color(0xFF070F1C),
        darkSurface = Color(0xFF121F36),
        darkContent = Color(0xFFF2F7FF),
        darkSecondary = Color(0xB8C4D8F8),
    ),
    ThemeDiyPreset(
        id = "paper",
        nameRes = R.string.theme_diy_preset_paper,
        accent = Color(0xFFB55D3C),
        lightBackground = Color(0xFFF6F1E7),
        lightSurface = Color(0xFFFFFBF4),
        lightContent = Color(0xFF2C241B),
        lightSecondary = Color(0xFF7B6D5C),
        darkBackground = Color(0xFF181410),
        darkSurface = Color(0xFF26201A),
        darkContent = Color(0xFFF7EFE4),
        darkSecondary = Color(0xB8DDD0BF),
    ),
)

fun Color.toPreferenceArgb(): Long = toArgb().toLong() and 0xFFFFFFFFL

fun formatHexColor(color: Color, includeAlpha: Boolean = false): String {
    val argb = color.toArgb()
    return if (includeAlpha) {
        String.format("#%08X", argb)
    } else {
        String.format("#%06X", argb and 0x00FFFFFF)
    }
}

fun parseHexColor(raw: String): Color? {
    val cleaned = raw.trim().removePrefix("#").removePrefix("0x").removePrefix("0X")
    if (cleaned.length != 6 && cleaned.length != 8) return null
    val parsed = cleaned.toLongOrNull(16) ?: return null
    val argb = if (cleaned.length == 6) {
        (0xFF000000L or parsed).toInt()
    } else {
        parsed.toInt()
    }
    return Color(argb)
}

private fun shiftSurfaceBrightness(color: Color, delta: Float): Color {
    return Color(
        red = (color.red + delta).coerceIn(0f, 1f),
        green = (color.green + delta).coerceIn(0f, 1f),
        blue = (color.blue + delta).coerceIn(0f, 1f),
        alpha = color.alpha,
    )
}
