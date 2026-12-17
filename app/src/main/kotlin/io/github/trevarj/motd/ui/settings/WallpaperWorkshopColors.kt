@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package io.github.trevarj.motd.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.trevarj.motd.R
import io.github.trevarj.motd.data.prefs.WallpaperGradient
import io.github.trevarj.motd.data.prefs.WallpaperGradientStop
import io.github.trevarj.motd.data.prefs.WallpaperPattern
import io.github.trevarj.motd.data.prefs.WallpaperTexture
import io.github.trevarj.motd.data.prefs.colorAt
import io.github.trevarj.motd.ui.chat.ChatWallpaperBackground
import io.github.trevarj.motd.ui.chat.WallpaperColorDialog
import io.github.trevarj.motd.ui.chat.wallpaperColorHex
import kotlin.random.Random
import io.github.trevarj.motd.ui.components.EmojiText as Text
import io.github.trevarj.motd.ui.theme.UiIcon as Icon

private const val BACKGROUND = "background"
private const val DEFAULT_INK = "ink"
private const val STOP_PREFIX = "stop:"

@Composable
internal fun WorkshopColorControls(
    state: WallpaperWorkshopUiState,
    pattern: WallpaperPattern,
    viewModel: WallpaperWorkshopViewModel,
    edit: (String) -> Unit,
) {
    val enabled = !state.busy
    val colors = MaterialTheme.colorScheme
    val theme = stringResource(R.string.wallpaper_workshop_theme)
    WorkshopHeading(stringResource(R.string.wallpaper_workshop_background))
    FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        WorkshopChoiceChip(pattern.background == null && pattern.gradient == null, theme, Modifier.testTag("wallpaper_background_theme"), enabled) {
            viewModel.updatePattern { it.copy(background = null, gradient = null) }
        }
        WorkshopChoiceChip(
            selected = pattern.background != null,
            label = stringResource(R.string.wallpaper_workshop_custom),
            modifier = Modifier.testTag("wallpaper_background_custom"),
            enabled = enabled,
        ) { edit(BACKGROUND) }
        WorkshopChoiceChip(
            selected = pattern.gradient != null,
            label = stringResource(R.string.wallpaper_editor_gradient),
            modifier = Modifier.testTag("wallpaper_background_gradient"),
            enabled = enabled,
        ) {
            if (pattern.gradient == null) {
                val start = pattern.background ?: colors.primaryContainer.toArgb()
                val end = colors.tertiaryContainer.toArgb().takeUnless { it == start } ?: colors.onTertiaryContainer.toArgb()
                val gradient = WallpaperGradient(listOf(WallpaperGradientStop(0, start), WallpaperGradientStop(100, end)), angle = 90)
                viewModel.updatePattern { it.copy(background = null, gradient = gradient) }
            }
        }
    }
    pattern.background?.let { color ->
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ColorSwatch(color)
            Text(wallpaperColorHex(color))
        }
    }
    pattern.gradient?.let { WorkshopGradientControls(it, enabled, viewModel, edit) }

    WorkshopHeading(stringResource(R.string.wallpaper_workshop_default_ink))
    SettingsGroup(Modifier.selectableGroup()) {
        RadioRow(
            label = theme,
            selected = pattern.ink == null && !pattern.adaptiveInk,
            enabled = enabled,
            onClick = { viewModel.updatePattern { it.copy(ink = null, adaptiveInk = false) } },
            modifier = Modifier.testTag("wallpaper_ink_theme"),
        )
        RadioRow(
            label = stringResource(R.string.wallpaper_workshop_fixed),
            selected = pattern.ink != null,
            enabled = enabled,
            onClick = { edit(DEFAULT_INK) },
            modifier = Modifier.testTag("wallpaper_default_ink"),
            subtitle = pattern.ink?.let(::wallpaperColorHex),
        )
        RadioRow(
            label = stringResource(R.string.wallpaper_editor_blend),
            selected = pattern.adaptiveInk,
            enabled = enabled,
            onClick = { viewModel.updatePattern { it.copy(ink = null, adaptiveInk = true) } },
            modifier = Modifier.testTag("wallpaper_ink_blend"),
        )
    }
    WorkshopSlider(R.string.settings_wallpaper_intensity, pattern.intensity, 0..100, "wallpaper_intensity", enabled, viewModel) { value ->
        viewModel.updatePattern { it.copy(intensity = value) }
    }
    Text(stringResource(R.string.wallpaper_editor_intensity_hint), style = MaterialTheme.typography.bodySmall)
    WorkshopHeading(stringResource(R.string.wallpaper_workshop_texture))
    FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (texture in WallpaperTexture.entries) {
            val label =
                when (texture) {
                    WallpaperTexture.NONE -> R.string.settings_wallpaper_none
                    WallpaperTexture.SPECKS -> R.string.wallpaper_workshop_texture_specks
                    WallpaperTexture.COMIC_PAPER -> R.string.wallpaper_workshop_texture_comic_paper
                    WallpaperTexture.GRAIN -> R.string.wallpaper_workshop_texture_grain
                    WallpaperTexture.LINEN -> R.string.wallpaper_workshop_texture_linen
                    WallpaperTexture.SCANLINE -> R.string.wallpaper_workshop_texture_scanline
                    WallpaperTexture.STARS -> R.string.wallpaper_workshop_texture_stars
                }
            WorkshopChoiceChip(pattern.texture == texture, stringResource(label), Modifier.testTag("wallpaper_texture_${texture.name.lowercase()}"), enabled) {
                viewModel.updatePattern { it.copy(texture = texture) }
            }
        }
    }
    for (icon in pattern.icons) {
        SettingsNavigationRow(
            title = stringResource(R.string.wallpaper_workshop_icon_ink, workshopIconName(state, icon.assetId)),
            value = icon.ink?.let(::wallpaperColorHex) ?: stringResource(R.string.wallpaper_workshop_use_design_ink),
            enabled = enabled,
        ) { edit(icon.assetId) }
    }
}

@Composable
private fun ColorSwatch(color: Int) {
    Box(Modifier.size(28.dp).background(Color(color), CircleShape).border(1.dp, MaterialTheme.colorScheme.outline, CircleShape))
}

@Composable
private fun WorkshopGradientControls(
    gradient: WallpaperGradient,
    enabled: Boolean,
    viewModel: WallpaperWorkshopViewModel,
    edit: (String) -> Unit,
) {
    fun change(value: WallpaperGradient) = viewModel.updatePattern { it.copy(gradient = value) }

    val stops = gradient.stops
    val ramp =
        remember(stops) {
            Brush.horizontalGradient(*Array(stops.size) { i -> stops[i].position / 100f to Color(stops[i].color) })
        }
    Box(
        Modifier
            .fillMaxWidth()
            .height(24.dp)
            .background(ramp, MaterialTheme.shapes.small)
            .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.small),
    )
    SettingsGroup {
        for ((index, stop) in stops.withIndex()) {
            val number = index + 1
            val interior = index > 0 && index < stops.lastIndex
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier
                        .weight(1f)
                        .clickable(enabled = enabled, role = Role.Button) { edit("$STOP_PREFIX$index") }
                        .testTag("wallpaper_gradient_stop_$number")
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ColorSwatch(stop.color)
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.wallpaper_editor_gradient_stop, number))
                        Text(wallpaperColorHex(stop.color), style = MaterialTheme.typography.bodySmall)
                    }
                    Text(stringResource(R.string.settings_wallpaper_color_percent, stop.position))
                    Icon(Icons.Outlined.Edit, null, Modifier.size(18.dp))
                }
                if (interior) {
                    IconButton(
                        onClick = { change(gradient.copy(stops = stops.toMutableList().apply { removeAt(index) })) },
                        enabled = enabled,
                        modifier = Modifier.testTag("wallpaper_gradient_remove_$number"),
                    ) { Icon(Icons.Filled.Close, stringResource(R.string.wallpaper_editor_gradient_remove, number)) }
                }
            }
            if (interior) {
                val range = (stops[index - 1].position + 1) until stops[index + 1].position
                if (range.first < range.last) {
                    Column(Modifier.padding(horizontal = 16.dp)) {
                        WorkshopSlider(R.string.wallpaper_editor_gradient_position, stop.position, range, "wallpaper_gradient_position_$number", enabled, viewModel, step = 1) {
                            change(gradient.withStop(index, stop.copy(position = it)))
                        }
                    }
                }
            }
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(
            onClick = { change(gradient.addStop()) },
            enabled = enabled && stops.size < 4,
            modifier = Modifier.heightIn(min = 48.dp).testTag("wallpaper_gradient_add"),
        ) { Text(stringResource(R.string.wallpaper_editor_gradient_add)) }
        OutlinedButton(
            onClick = { change(gradient.reverseStops()) },
            enabled = enabled,
            modifier = Modifier.heightIn(min = 48.dp).testTag("wallpaper_gradient_reverse"),
        ) { Text(stringResource(R.string.wallpaper_editor_gradient_reverse)) }
        OutlinedButton(
            onClick = { change(gradient.shuffleColors()) },
            enabled = enabled && stops.any { it.color != stops.first().color },
            modifier = Modifier.heightIn(min = 48.dp).testTag("wallpaper_gradient_shuffle"),
        ) { Text(stringResource(R.string.wallpaper_editor_gradient_shuffle)) }
    }
    WorkshopSlider(R.string.wallpaper_editor_gradient_angle, gradient.angle, -180..180, "wallpaper_gradient_angle", enabled, viewModel, degrees = true, step = 0) {
        change(gradient.copy(angle = it))
    }
}

private fun WallpaperGradient.withStop(
    index: Int,
    stop: WallpaperGradientStop,
): WallpaperGradient = copy(stops = stops.toMutableList().apply { this[index] = stop })

internal fun WallpaperGradient.addStop(): WallpaperGradient {
    val right = (1..stops.lastIndex).maxBy { stops[it].position - stops[it - 1].position }
    val position = (stops[right - 1].position + stops[right].position) / 2
    val stop = WallpaperGradientStop(position, colorAt(position))
    return copy(stops = stops.toMutableList().apply { add(right, stop) })
}

internal fun WallpaperGradient.reverseStops(): WallpaperGradient = copy(stops = stops.asReversed().map { it.copy(position = 100 - it.position) })

internal fun WallpaperGradient.shuffleColors(random: Random = Random.Default): WallpaperGradient {
    val shuffled = stops.shuffled(random)
    // Duplicate colors can make a permutation look unchanged. Rotate once instead of retrying at random.
    val offset = if (stops.indices.all { stops[it].color == shuffled[it].color }) 1 else 0
    return copy(stops = stops.mapIndexed { i, stop -> stop.copy(color = shuffled[(i + offset) % stops.size].color) })
}

@Composable
internal fun WorkshopDraftColorDialog(
    state: WallpaperWorkshopUiState,
    pattern: WallpaperPattern,
    target: String,
    viewModel: WallpaperWorkshopViewModel,
    onDismiss: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val index = if (target.startsWith(STOP_PREFIX)) target.substring(STOP_PREFIX.length).toInt() else null
    val stop = index?.let { pattern.gradient?.stops?.getOrNull(it) ?: return }
    val icon = pattern.icons.firstOrNull { it.assetId == target }
    if (target != BACKGROUND && target != DEFAULT_INK && stop == null && icon == null) return
    val label =
        when {
            target == BACKGROUND -> stringResource(R.string.wallpaper_workshop_background)
            target == DEFAULT_INK -> stringResource(R.string.wallpaper_workshop_default_ink)
            index != null -> stringResource(R.string.wallpaper_editor_gradient_stop, index + 1)
            else -> stringResource(R.string.wallpaper_workshop_icon_ink, workshopIconName(state, target))
        }
    val defaultLabel =
        when {
            stop != null -> R.string.action_reset
            icon != null -> R.string.wallpaper_workshop_use_design_ink
            else -> R.string.wallpaper_workshop_theme
        }
    val defaultColor =
        when {
            target == BACKGROUND -> colors.background.toArgb()
            target == DEFAULT_INK -> colors.onSurfaceVariant.toArgb()
            stop != null -> stop.color
            else -> pattern.ink ?: colors.onSurfaceVariant.toArgb()
        }
    val value =
        when (target) {
            BACKGROUND -> {
                pattern.background ?: pattern.gradient
                    ?.stops
                    ?.first()
                    ?.color ?: defaultColor
            }

            DEFAULT_INK -> {
                pattern.ink ?: defaultColor
            }

            else -> {
                stop?.color ?: icon?.ink
            }
        }

    fun WallpaperPattern.withColor(color: Int?) =
        when {
            target == BACKGROUND -> copy(background = color, gradient = null)
            target == DEFAULT_INK -> copy(ink = color, adaptiveInk = false)
            index != null && stop != null -> copy(gradient = checkNotNull(gradient).withStop(index, stop.copy(color = color ?: stop.color)))
            else -> copy(icons = icons.map { if (it.assetId == target) it.copy(ink = color) else it })
        }
    WallpaperColorDialog(
        label = label,
        defaultLabel = stringResource(defaultLabel),
        defaultColor = defaultColor,
        value = value,
        onApply = { color ->
            viewModel.updatePattern { it.withColor(color) }
            onDismiss()
        },
        onDismiss = onDismiss,
    ) { color, modifier ->
        Box(modifier.clip(MaterialTheme.shapes.large).background(colors.background)) {
            var pending by remember { mutableStateOf(false) }
            ChatWallpaperBackground(
                state.renderSpec.copy(pattern = pattern.withColor(color)),
                Modifier.matchParentSize(),
                animate = false,
                onRenderPending = { pending = it },
            )
            if (pending) WorkshopPending("wallpaper_color")
        }
    }
}
