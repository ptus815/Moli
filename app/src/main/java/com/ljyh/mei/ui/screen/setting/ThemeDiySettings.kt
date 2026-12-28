package com.ljyh.mei.ui.screen.setting

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import com.kyant.capsule.ContinuousRoundedRectangle
import com.ljyh.mei.R
import com.ljyh.mei.constants.AccentColorKey
import com.ljyh.mei.constants.DefaultAccentColorArgb
import com.ljyh.mei.constants.DiyBackgroundColorKey
import com.ljyh.mei.constants.DiyContentColorKey
import com.ljyh.mei.constants.DiyPlayerAccentColorKey
import com.ljyh.mei.constants.DiySecondaryContentColorKey
import com.ljyh.mei.constants.DiySurfaceColorKey
import com.ljyh.mei.constants.DiyThemeEnabledKey
import com.ljyh.mei.constants.ThemeColorMode
import com.ljyh.mei.constants.ThemeColorModeKey
import com.ljyh.mei.ui.local.LocalAppPreferences
import com.ljyh.mei.ui.local.LocalNavController
import com.ljyh.mei.ui.local.LocalPlayerAwareWindowInsets
import com.ljyh.mei.ui.navigation.MeiloXPinnedListPage
import com.ljyh.mei.ui.theme.ThemeDiyConfig
import com.ljyh.mei.ui.theme.ThemeDiyPreset
import com.ljyh.mei.ui.theme.ThemeDiyPresets
import com.ljyh.mei.ui.theme.formatHexColor
import com.ljyh.mei.ui.theme.parseHexColor
import com.ljyh.mei.ui.theme.toPreferenceArgb
import com.ljyh.mei.utils.dataStore
import io.github.neoruaa.glasmio.core.IosTypography
import io.github.neoruaa.glasmio.core.LocalGlassColors
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.ui.GlasmioCard
import io.github.neoruaa.glasmio.ui.GlasmioColorPicker
import io.github.neoruaa.glasmio.ui.GlasmioColorPickerLabels
import io.github.neoruaa.glasmio.ui.GlasmioListRow
import kotlinx.coroutines.launch

private enum class DiyColorSlot(
    @param:StringRes val titleRes: Int,
    val symbol: String,
    val key: Preferences.Key<Long>,
) {
    Accent(R.string.theme_diy_accent_color, "paintpalette.fill", AccentColorKey),
    Background(R.string.theme_diy_background_color, "rectangle.fill", DiyBackgroundColorKey),
    Surface(R.string.theme_diy_surface_color, "square.stack.fill", DiySurfaceColorKey),
    Content(R.string.theme_diy_content_color, "textformat", DiyContentColorKey),
    SecondaryContent(R.string.theme_diy_secondary_content_color, "textformat.alt", DiySecondaryContentColorKey),
    PlayerAccent(R.string.theme_diy_player_accent_color, "play.circle.fill", DiyPlayerAccentColorKey),
}

@Composable
fun ThemeDiySettings() {
    val navController = LocalNavController.current
    val insets = LocalPlayerAwareWindowInsets.current.asPaddingValues()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val preferences = LocalAppPreferences.current
    val glassColors = LocalGlassColors.current
    val isDark = glassColors.isDark
    val diyConfig = remember(preferences) { ThemeDiyConfig.fromPreferences(preferences) }

    var editingSlot by remember { mutableStateOf<DiyColorSlot?>(null) }
    var hexDialogSlot by remember { mutableStateOf<DiyColorSlot?>(null) }

    fun slotCurrentColor(slot: DiyColorSlot): Color? = when (slot) {
        DiyColorSlot.Accent -> diyConfig.accentColor
        DiyColorSlot.Background -> diyConfig.backgroundColor
        DiyColorSlot.Surface -> diyConfig.surfaceColor
        DiyColorSlot.Content -> diyConfig.contentColor
        DiyColorSlot.SecondaryContent -> diyConfig.secondaryContentColor
        DiyColorSlot.PlayerAccent -> diyConfig.playerAccentColor
    }

    fun slotFallbackColor(slot: DiyColorSlot): Color = when (slot) {
        DiyColorSlot.Accent -> Color(DefaultAccentColorArgb.toInt())
        DiyColorSlot.Background -> glassColors.groupedBackground
        DiyColorSlot.Surface -> glassColors.elevatedBackground
        DiyColorSlot.Content -> glassColors.content
        DiyColorSlot.SecondaryContent -> glassColors.secondaryContent
        DiyColorSlot.PlayerAccent -> diyConfig.accentColor ?: glassColors.accent
    }

    fun updateSlotColor(slot: DiyColorSlot, color: Color) {
        scope.launch {
            context.dataStore.edit { prefs ->
                prefs[slot.key] = color.toPreferenceArgb()
                prefs[DiyThemeEnabledKey] = true
                if (slot == DiyColorSlot.Accent) {
                    prefs[ThemeColorModeKey] = ThemeColorMode.Custom.name
                }
            }
        }
    }

    fun clearSlotColor(slot: DiyColorSlot) {
        scope.launch {
            context.dataStore.edit { prefs ->
                prefs.remove(slot.key)
            }
        }
    }

    fun applyPreset(preset: ThemeDiyPreset) {
        scope.launch {
            context.dataStore.edit { prefs ->
                prefs[DiyThemeEnabledKey] = true
                prefs[ThemeColorModeKey] = ThemeColorMode.Custom.name
                prefs[AccentColorKey] = preset.accent.toPreferenceArgb()
                prefs[DiyBackgroundColorKey] = preset.previewBackground(isDark).toPreferenceArgb()
                prefs[DiySurfaceColorKey] = preset.previewSurface(isDark).toPreferenceArgb()
                prefs[DiyContentColorKey] = preset.previewContent(isDark).toPreferenceArgb()
                prefs[DiySecondaryContentColorKey] = preset.previewSecondary(isDark).toPreferenceArgb()
                prefs[DiyPlayerAccentColorKey] = preset.playerAccent.toPreferenceArgb()
            }
        }
    }

    fun resetAllColors() {
        scope.launch {
            context.dataStore.edit { prefs ->
                prefs[DiyThemeEnabledKey] = false
                prefs.remove(DiyBackgroundColorKey)
                prefs.remove(DiySurfaceColorKey)
                prefs.remove(DiyContentColorKey)
                prefs.remove(DiySecondaryContentColorKey)
                prefs.remove(DiyPlayerAccentColorKey)
                prefs.remove(AccentColorKey)
                prefs[ThemeColorModeKey] = ThemeColorMode.Default.name
            }
        }
    }

    MeiloXPinnedListPage(
        title = stringResource(R.string.appearance_theme_diy),
        onNavigateBack = navController::navigateUp,
        bottomPadding = insets.calculateBottomPadding(),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item("preview") {
            ThemeDiyPreviewCard(
                config = diyConfig,
                fallbackAccent = glassColors.accent,
                fallbackBackground = glassColors.groupedBackground,
                fallbackSurface = glassColors.elevatedBackground,
                fallbackContent = glassColors.content,
                fallbackSecondary = glassColors.secondaryContent,
            )
        }

        item("enable") {
            SettingsGroup(stringResource(R.string.appearance_theme)) {
                SettingsToggleRow(
                    title = stringResource(R.string.theme_diy_enable),
                    description = stringResource(R.string.theme_diy_enable_description),
                    symbol = "paintbrush.fill",
                    checked = diyConfig.enabled,
                    onCheckedChange = { enabled ->
                        scope.launch {
                            context.dataStore.edit { prefs ->
                                prefs[DiyThemeEnabledKey] = enabled
                            }
                        }
                    },
                )
            }
        }

        item("presets") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = stringResource(R.string.theme_diy_presets),
                    style = IosTypography.footnote,
                    color = glassColors.secondaryContent,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(ThemeDiyPresets, key = { it.id }) { preset ->
                        ThemePresetChip(
                            preset = preset,
                            isDark = isDark,
                            selected = diyConfig.enabled &&
                                diyConfig.accentColor == preset.accent &&
                                diyConfig.backgroundColor == preset.previewBackground(isDark),
                            onClick = { applyPreset(preset) },
                        )
                    }
                }
            }
        }

        item("slots") {
            SettingsGroup(stringResource(R.string.theme_diy_colors)) {
                DiyColorSlot.entries.forEachIndexed { index, slot ->
                    val current = slotCurrentColor(slot)
                    val displayColor = current ?: slotFallbackColor(slot)
                    val subtitle = current?.let { formatHexColor(it) }
                        ?: stringResource(R.string.theme_diy_default_value)
                    GlasmioListRow(
                        title = stringResource(slot.titleRes),
                        subtitle = subtitle,
                        systemName = slot.symbol,
                        showTopSeparator = index > 0,
                        showDisclosure = false,
                        onClick = { editingSlot = slot },
                        trailing = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .clip(ContinuousRoundedRectangle(8.dp))
                                        .background(glassColors.content.copy(alpha = 0.08f))
                                        .clickable { hexDialogSlot = slot }
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                ) {
                                    Text(
                                        text = "HEX",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = glassColors.secondaryContent,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                                if (current != null) {
                                    Box(
                                        modifier = Modifier
                                            .clip(ContinuousRoundedRectangle(8.dp))
                                            .background(glassColors.content.copy(alpha = 0.08f))
                                            .clickable { clearSlotColor(slot) }
                                            .padding(horizontal = 8.dp, vertical = 4.dp),
                                    ) {
                                        Text(
                                            text = stringResource(R.string.theme_diy_reset_item),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = glassColors.secondaryContent,
                                        )
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .size(26.dp)
                                        .clip(CircleShape)
                                        .background(displayColor)
                                        .border(
                                            width = 1.5.dp,
                                            color = glassColors.content.copy(alpha = 0.25f),
                                            shape = CircleShape,
                                        )
                                        .clickable { editingSlot = slot },
                                )
                            }
                        },
                    )
                }
            }
        }

        item("reset") {
            SettingsGroupedList {
                GlasmioListRow(
                    title = stringResource(R.string.theme_diy_reset_all),
                    systemName = "arrow.counterclockwise",
                    showTopSeparator = false,
                    showDisclosure = false,
                    onClick = ::resetAllColors,
                )
            }
        }
    }

    val activePickerSlot = editingSlot
    GlasmioColorPicker(
        visible = activePickerSlot != null,
        selectedColor = activePickerSlot?.let { slotCurrentColor(it) ?: slotFallbackColor(it) }
            ?: Color(DefaultAccentColorArgb.toInt()),
        onColorSelected = { selected ->
            activePickerSlot?.let { updateSlotColor(it, selected) }
        },
        onDismiss = { editingSlot = null },
        title = activePickerSlot?.let { stringResource(it.titleRes) }
            ?: stringResource(R.string.appearance_theme_color),
        labels = GlasmioColorPickerLabels(
            grid = stringResource(R.string.color_picker_grid),
            spectrum = stringResource(R.string.color_picker_spectrum),
            sliders = stringResource(R.string.color_picker_sliders),
            opacity = stringResource(R.string.color_picker_opacity),
        ),
    )

    hexDialogSlot?.let { slot ->
        HexColorInputDialog(
            title = stringResource(slot.titleRes),
            initialHex = formatHexColor(slotCurrentColor(slot) ?: slotFallbackColor(slot)),
            onConfirm = { parsed ->
                updateSlotColor(slot, parsed)
                hexDialogSlot = null
            },
            onDismiss = { hexDialogSlot = null },
        )
    }
}

@Composable
private fun ThemeDiyPreviewCard(
    config: ThemeDiyConfig,
    fallbackAccent: Color,
    fallbackBackground: Color,
    fallbackSurface: Color,
    fallbackContent: Color,
    fallbackSecondary: Color,
) {
    val bg = if (config.enabled) config.backgroundColor ?: fallbackBackground else fallbackBackground
    val surface = if (config.enabled) config.surfaceColor ?: fallbackSurface else fallbackSurface
    val accent = if (config.enabled) config.accentColor ?: fallbackAccent else fallbackAccent
    val content = if (config.enabled) config.contentColor ?: fallbackContent else fallbackContent
    val secondary = if (config.enabled) config.secondaryContentColor ?: fallbackSecondary else fallbackSecondary
    val playerAccent = if (config.enabled) config.playerAccentColor ?: accent else accent

    GlasmioCard(Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(bg)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = stringResource(R.string.theme_diy_preview),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = content,
                    )
                    Text(
                        text = stringResource(R.string.appearance_theme_diy_description),
                        style = MaterialTheme.typography.bodySmall,
                        color = secondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(ContinuousRoundedRectangle(14.dp))
                        .background(accent)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = "DIY",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(ContinuousRoundedRectangle(14.dp))
                    .background(surface)
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(ContinuousRoundedRectangle(10.dp))
                        .background(playerAccent.copy(alpha = 0.22f)),
                    contentAlignment = Alignment.Center,
                ) {
                    SfIcon("music.note", null, size = 20.dp, tint = playerAccent)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = content,
                    )
                    Text(
                        text = formatHexColor(accent),
                        style = MaterialTheme.typography.bodySmall,
                        color = secondary,
                    )
                }
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(playerAccent),
                    contentAlignment = Alignment.Center,
                ) {
                    SfIcon("play.fill", null, size = 14.dp, tint = Color.White)
                }
            }
        }
    }
}

@Composable
private fun ThemePresetChip(
    preset: ThemeDiyPreset,
    isDark: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val bg = preset.previewBackground(isDark)
    val surface = preset.previewSurface(isDark)
    val content = preset.previewContent(isDark)
    Column(
        modifier = Modifier
            .width(92.dp)
            .clip(ContinuousRoundedRectangle(16.dp))
            .background(bg)
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) preset.accent else content.copy(alpha = 0.14f),
                shape = ContinuousRoundedRectangle(16.dp),
            )
            .clickable(onClick = onClick)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(18.dp).clip(CircleShape).background(preset.accent))
            Box(
                Modifier
                    .size(14.dp)
                    .clip(CircleShape)
                    .background(surface)
                    .border(1.dp, content.copy(alpha = 0.2f), CircleShape),
            )
        }
        Text(
            text = stringResource(preset.nameRes),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = content,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun HexColorInputDialog(
    title: String,
    initialHex: String,
    onConfirm: (Color) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by remember(initialHex) { mutableStateOf(initialHex) }
    val parsed = remember(text) { parseHexColor(text) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = "$title · ${stringResource(R.string.theme_diy_hex_input)}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(parsed ?: Color.Transparent)
                            .border(1.5.dp, MaterialTheme.colorScheme.outline, CircleShape),
                    )
                    OutlinedTextField(
                        value = text,
                        onValueChange = { if (it.length <= 10) text = it },
                        singleLine = true,
                        placeholder = { Text(stringResource(R.string.theme_diy_hex_hint)) },
                        isError = text.isNotBlank() && parsed == null,
                        modifier = Modifier.weight(1f),
                    )
                }
                if (text.isNotBlank() && parsed == null) {
                    Text(
                        text = stringResource(R.string.theme_diy_hex_invalid),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = parsed != null,
                onClick = { parsed?.let(onConfirm) },
            ) {
                Text(stringResource(android.R.string.ok))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}
