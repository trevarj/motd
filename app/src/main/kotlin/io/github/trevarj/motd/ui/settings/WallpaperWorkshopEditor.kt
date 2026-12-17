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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.trevarj.motd.R
import io.github.trevarj.motd.data.prefs.ChatWallpaperPreset
import io.github.trevarj.motd.data.prefs.MAX_WALLPAPER_SCALE
import io.github.trevarj.motd.data.prefs.MAX_WALLPAPER_STROKE_WEIGHT
import io.github.trevarj.motd.data.prefs.MIN_WALLPAPER_SCALE
import io.github.trevarj.motd.data.prefs.MIN_WALLPAPER_STROKE_WEIGHT
import io.github.trevarj.motd.data.prefs.WallpaperPattern
import io.github.trevarj.motd.data.prefs.WallpaperPatternLayout
import io.github.trevarj.motd.data.prefs.WallpaperRenderSpec
import io.github.trevarj.motd.data.prefs.WallpaperSelection
import io.github.trevarj.motd.data.prefs.WallpaperStarters
import io.github.trevarj.motd.data.prefs.effective
import io.github.trevarj.motd.data.prefs.isWallpaperName
import io.github.trevarj.motd.ui.chat.WallpaperPreview
import io.github.trevarj.motd.ui.theme.readableTextButtonColors
import kotlin.math.roundToInt
import io.github.trevarj.motd.ui.components.EmojiOutlinedTextField as OutlinedTextField
import io.github.trevarj.motd.ui.components.EmojiText as Text
import io.github.trevarj.motd.ui.theme.UiIcon as Icon

private val densityShortcuts =
    listOf(
        25 to R.string.wallpaper_editor_airy,
        60 to R.string.wallpaper_editor_balanced,
        100 to R.string.wallpaper_editor_dense,
    )
private val workshopLayouts =
    listOf(
        WallpaperPatternLayout.SCATTERED to R.string.wallpaper_workshop_layout_scattered,
        WallpaperPatternLayout.ROWS to R.string.wallpaper_workshop_layout_rows,
        WallpaperPatternLayout.DIAGONAL to R.string.wallpaper_workshop_layout_diagonal,
        WallpaperPatternLayout.WAVES to R.string.wallpaper_workshop_layout_waves,
        WallpaperPatternLayout.KALEIDOSCOPE to R.string.wallpaper_workshop_layout_kaleidoscope,
        WallpaperPatternLayout.ROTATION_ONLY to R.string.wallpaper_editor_rotation_only,
        WallpaperPatternLayout.FREESTYLE to R.string.wallpaper_editor_freestyle,
    ).chunked(2)

@Composable
internal fun WorkshopEditor(
    state: WallpaperWorkshopUiState,
    draft: WallpaperWorkshopDraft,
    viewModel: WallpaperWorkshopViewModel,
    wide: Boolean,
    short: Boolean,
) {
    val largeText = LocalDensity.current.fontScale >= 1.35f
    val scrollHero = short || largeText
    val tabs = rememberSaveableStateHolder()
    var colorTarget by rememberSaveable(draft.id) { mutableStateOf<String?>(null) }
    val nameField: @Composable () -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = draft.name,
                onValueChange = viewModel::setName,
                label = { Text(stringResource(R.string.wallpaper_workshop_name)) },
                isError = draft.name.any(Char::isISOControl) || !isWallpaperName(draft.name.trim()),
                enabled = !state.busy,
                singleLine = true,
                modifier = Modifier.weight(1f).testTag("wallpaper_editor_name"),
            )
            TextButton(
                onClick = viewModel::undo,
                enabled = state.canUndo,
                colors = readableTextButtonColors(),
                modifier = Modifier.heightIn(min = 48.dp).testTag("wallpaper_editor_undo"),
            ) { Text(stringResource(R.string.wallpaper_editor_undo)) }
        }
    }
    val hero: @Composable () -> Unit = {
        WorkshopHero(state, viewModel, draft.pattern.icons.isEmpty(), short)
    }
    val controls: @Composable (Modifier, Boolean) -> Unit = { modifier, includeHero ->
        Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!scrollHero) WorkshopTabs(state.tab, viewModel::setTab)
            tabs.SaveableStateProvider(state.tab.name) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .testTag("wallpaper_editor_controls")
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (includeHero) {
                        if (largeText) nameField()
                        hero()
                    }
                    if (scrollHero) WorkshopTabs(state.tab, viewModel::setTab)
                    if (state.missingAssets.isNotEmpty()) WorkshopWarning(R.string.wallpaper_workshop_missing_assets)
                    if (state.roomId != null && state.room == null) WorkshopWarning(R.string.wallpaper_workshop_target_unavailable)
                    if (state.conflicted) {
                        WorkshopWarning(R.string.wallpaper_workshop_conflict)
                    } else if (draft.baseline != null) {
                        WorkshopUsage(state)
                        OutlinedButton(
                            onClick = viewModel::save,
                            enabled = state.canSave && state.dirty,
                            modifier = Modifier.heightIn(min = 48.dp).testTag("wallpaper_editor_update"),
                        ) { Text(stringResource(R.string.wallpaper_editor_update_shared)) }
                    }
                    when (state.tab) {
                        WallpaperWorkshopTab.ICONS -> WorkshopIcons(state, draft.pattern, viewModel)
                        WallpaperWorkshopTab.PATTERN -> WorkshopPatternControls(draft.pattern, !state.busy, viewModel)
                        WallpaperWorkshopTab.COLOR -> WorkshopColorControls(state, draft.pattern, viewModel) { colorTarget = it }
                    }
                    if (short) WorkshopEditorActions(state, viewModel)
                }
            }
        }
    }
    Column(
        Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (wide) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(
                    Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    nameField()
                    hero()
                }
                controls(Modifier.weight(1f).fillMaxHeight(), false)
            }
        } else {
            if (!largeText) nameField()
            if (!scrollHero) hero()
            controls(Modifier.weight(1f).fillMaxWidth(), scrollHero)
        }
        if (!short) WorkshopEditorActions(state, viewModel)
    }
    if (state.picker != null) WorkshopIconPicker(state, state.picker, viewModel)
    state.iconDetail?.let { id ->
        draft.pattern.icons.firstOrNull { it.assetId == id }?.let { icon ->
            WorkshopIconDetails(state, icon, viewModel, onColor = { colorTarget = id })
        }
    }
    colorTarget?.let { target ->
        WorkshopDraftColorDialog(state, draft.pattern, target, viewModel, onDismiss = { colorTarget = null })
    }
}

@Composable
private fun WorkshopEditorActions(
    state: WallpaperWorkshopUiState,
    viewModel: WallpaperWorkshopViewModel,
) {
    if (state.applyCreatesCopy) {
        Text(stringResource(R.string.wallpaper_editor_apply_copy), style = MaterialTheme.typography.bodySmall)
    }
    val shared = state.draft?.baseline != null || state.conflicted
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
        OutlinedButton(
            onClick = if (shared) viewModel::saveCopy else viewModel::save,
            enabled = if (shared) state.canSaveCopy else state.canSave,
            modifier = Modifier.heightIn(min = 48.dp).testTag("wallpaper_editor_save"),
        ) { Text(stringResource(R.string.wallpaper_editor_save_copy)) }
        WorkshopApply(state, "wallpaper_editor_apply", viewModel::apply)
    }
}

@Composable
private fun WorkshopHero(
    state: WallpaperWorkshopUiState,
    viewModel: WallpaperWorkshopViewModel,
    empty: Boolean,
    short: Boolean,
) {
    val chat = state.previewMode == WallpaperWorkshopPreviewMode.CHAT
    val shape = MaterialTheme.shapes.large
    val preview = stringResource(R.string.wallpaper_proof_title)
    Box(
        Modifier
            .fillMaxWidth()
            .height(if (short) 112.dp else 180.dp)
            .clip(shape)
            .background(MaterialTheme.colorScheme.background)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            .clickable(enabled = !state.busy, onClickLabel = preview, role = Role.Button, onClick = viewModel::preview)
            .testTag("wallpaper_editor_preview"),
    ) {
        WorkshopEditorPreview(state, viewModel.customFontFile, chat, Modifier.matchParentSize())
        if (empty) {
            Surface(Modifier.align(Alignment.Center), shape = MaterialTheme.shapes.small) {
                Text(stringResource(R.string.wallpaper_workshop_add_to_start), Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
            }
        }
        Surface(
            modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp),
            shape = MaterialTheme.shapes.small,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) { Text(preview, Modifier.padding(horizontal = 10.dp, vertical = 4.dp)) }
    }
    FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        WorkshopChoiceChip(chat, stringResource(R.string.wallpaper_workshop_preview_chat), Modifier.testTag("wallpaper_editor_chat"), enabled = !state.busy) {
            viewModel.setPreviewMode(WallpaperWorkshopPreviewMode.CHAT)
        }
        WorkshopChoiceChip(!chat, stringResource(R.string.wallpaper_workshop_preview_wallpaper), Modifier.testTag("wallpaper_editor_wallpaper"), enabled = !state.busy) {
            viewModel.setPreviewMode(WallpaperWorkshopPreviewMode.WALLPAPER)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WorkshopTabs(
    tab: WallpaperWorkshopTab,
    select: (WallpaperWorkshopTab) -> Unit,
) {
    PrimaryTabRow(selectedTabIndex = tab.ordinal) {
        for ((value, label) in listOf(
            WallpaperWorkshopTab.ICONS to R.string.wallpaper_workshop_icons,
            WallpaperWorkshopTab.PATTERN to R.string.wallpaper_workshop_pattern,
            WallpaperWorkshopTab.COLOR to R.string.wallpaper_workshop_color,
        )) {
            Tab(
                selected = value == tab,
                onClick = { select(value) },
                text = { Text(stringResource(label)) },
                modifier = Modifier.heightIn(min = 48.dp).testTag("wallpaper_tab_${value.name.lowercase()}"),
            )
        }
    }
}

@Composable
private fun WorkshopIcons(
    state: WallpaperWorkshopUiState,
    pattern: WallpaperPattern,
    viewModel: WallpaperWorkshopViewModel,
) {
    Button(onClick = viewModel::openPicker, enabled = !state.busy, modifier = Modifier.heightIn(min = 48.dp).testTag("wallpaper_add_icons")) {
        Text(stringResource(R.string.wallpaper_workshop_add_icons))
    }
    WorkshopMotifGroup(state, pattern, viewModel, fillers = false)
    WorkshopMotifGroup(state, pattern, viewModel, fillers = true)
}

@Composable
private fun WorkshopMotifGroup(
    state: WallpaperWorkshopUiState,
    pattern: WallpaperPattern,
    viewModel: WallpaperWorkshopViewModel,
    fillers: Boolean,
) {
    if (pattern.icons.none { it.filler == fillers }) return
    WorkshopHeading(stringResource(if (fillers) R.string.wallpaper_editor_fillers else R.string.wallpaper_editor_leads))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (icon in pattern.icons) {
            if (icon.filler != fillers) continue
            val id = icon.assetId
            val tag = id.replace(':', '_')
            val name = workshopIconName(state, id)
            Row(verticalAlignment = Alignment.CenterVertically) {
                AssistChip(
                    onClick = { viewModel.editIcon(id) },
                    enabled = !state.busy,
                    modifier = Modifier.weight(1f, fill = false).heightIn(min = 48.dp).testTag("wallpaper_mix_$tag"),
                    label = { Text(name) },
                    leadingIcon = { WorkshopGlyph(id, state.imports, Modifier.size(22.dp), icon.ink ?: pattern.ink) },
                )
                IconButton(
                    onClick = { viewModel.removeIcon(id) },
                    enabled = !state.busy,
                    modifier = Modifier.testTag("wallpaper_remove_$tag"),
                ) {
                    Icon(Icons.Filled.Close, stringResource(R.string.wallpaper_workshop_remove_icon, name))
                }
            }
        }
    }
}

@Composable
private fun WorkshopPatternControls(
    pattern: WallpaperPattern,
    enabled: Boolean,
    viewModel: WallpaperWorkshopViewModel,
) {
    val fillers = pattern.icons.any { it.filler }
    val densityLabel = if (fillers) R.string.wallpaper_editor_filler_density else R.string.wallpaper_workshop_density
    WorkshopSlider(densityLabel, pattern.density, 0..100, "wallpaper_density", enabled, viewModel) { value ->
        viewModel.updatePattern { it.copy(density = value) }
    }
    Text(
        stringResource(if (fillers) R.string.wallpaper_workshop_density_hint else R.string.wallpaper_editor_lead_density_hint),
        style = MaterialTheme.typography.bodySmall,
    )
    FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((value, label) in densityShortcuts) {
            WorkshopChoiceChip(pattern.density == value, stringResource(label), Modifier.testTag("wallpaper_density_$value"), enabled) {
                viewModel.updatePattern { it.copy(density = value) }
            }
        }
    }
    WorkshopSlider(
        R.string.wallpaper_editor_line_thickness,
        pattern.strokeWeight,
        MIN_WALLPAPER_STROKE_WEIGHT..MAX_WALLPAPER_STROKE_WEIGHT,
        "wallpaper_stroke_weight",
        enabled,
        viewModel,
    ) { value ->
        viewModel.updatePattern { it.copy(strokeWeight = value) }
    }
    WorkshopHeading(stringResource(R.string.wallpaper_workshop_layout))
    val selectedLayout = pattern.layout.effective
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (layouts in workshopLayouts) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((layout, label) in layouts) {
                    OutlinedCard(
                        Modifier
                            .weight(1f)
                            .selectable(selectedLayout == layout, enabled, Role.RadioButton) {
                                if (selectedLayout != layout) viewModel.updatePattern { it.copy(layout = layout, freestyleTemplate = null) }
                            }.testTag("wallpaper_layout_${layout.name.lowercase()}"),
                    ) {
                        val sample =
                            remember(layout) {
                                val factory = WallpaperStarters.factory.pattern
                                val samplePattern = if (layout == factory.layout) factory else WallpaperStarters.classic.pattern.copy(layout = layout)
                                WallpaperRenderSpec(WallpaperSelection(ChatWallpaperPreset.PATTERN), samplePattern)
                            }
                        WallpaperPreview(sample, Modifier.fillMaxWidth().height(56.dp), artworkOnly = true)
                        Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (selectedLayout == layout) Icon(Icons.Filled.Check, null, Modifier.size(16.dp))
                            Text(stringResource(label))
                        }
                    }
                }
            }
        }
    }
    val shuffleLabel = stringResource(R.string.wallpaper_workshop_shuffle_description)
    OutlinedButton(
        enabled = enabled,
        onClick = viewModel::shuffle,
        modifier = Modifier.heightIn(min = 48.dp).testTag("wallpaper_shuffle_pattern").semantics { contentDescription = shuffleLabel },
    ) { Text(stringResource(R.string.wallpaper_workshop_shuffle)) }
    WorkshopSlider(R.string.wallpaper_workshop_size, pattern.size, MIN_WALLPAPER_SCALE..MAX_WALLPAPER_SCALE, "wallpaper_size", enabled, viewModel) { value ->
        viewModel.updatePattern { it.copy(size = value) }
    }
    WorkshopSlider(R.string.wallpaper_workshop_rotation, pattern.rotation, -180..180, "wallpaper_rotation", enabled, viewModel, degrees = true) { value ->
        viewModel.updatePattern { it.copy(rotation = value) }
    }
    WorkshopSlider(R.string.wallpaper_workshop_variation, pattern.variation, 0..180, "wallpaper_variation", enabled, viewModel, degrees = true) { value ->
        viewModel.updatePattern { it.copy(variation = value) }
    }
}

@Composable
internal fun WorkshopSlider(
    labelId: Int,
    value: Int,
    range: IntRange,
    tag: String,
    enabled: Boolean,
    viewModel: WallpaperWorkshopViewModel,
    degrees: Boolean = false,
    step: Int = 5,
    percent: Boolean = !degrees,
    update: (Int) -> Unit,
) {
    val label = stringResource(labelId)
    val formatted =
        when {
            degrees -> pluralStringResource(R.plurals.settings_wallpaper_color_degrees, kotlin.math.abs(value), value)
            percent -> stringResource(R.string.settings_wallpaper_color_percent, value)
            else -> value.toString()
        }
    val exact = if (range.first == MIN_WALLPAPER_SCALE && range.last == MAX_WALLPAPER_SCALE) rememberSaveable { mutableStateOf(false) } else null
    Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f))
            if (exact != null && !exact.value) {
                TextButton(
                    onClick = { exact.value = true },
                    enabled = enabled,
                    colors = readableTextButtonColors(),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("${tag}_exact").semantics { stateDescription = formatted },
                ) {
                    Text(formatted)
                    Icon(Icons.Outlined.Edit, stringResource(R.string.action_edit), Modifier.padding(start = 4.dp).size(18.dp))
                }
            } else {
                Text(formatted)
            }
        }
        if (exact?.value == true) {
            WorkshopScaleField(label, value, range, tag, enabled, onDismiss = { exact.value = false }, update = update)
        } else {
            Slider(
                value = value.toFloat(),
                onValueChange = { change -> viewModel.sliderChange(tag) { update(change.roundToInt()) } },
                onValueChangeFinished = viewModel::finishSliderChange,
                valueRange = range.first.toFloat()..range.last.toFloat(),
                steps = if (exact != null || step == 0) 0 else (range.last - range.first) / step - 1,
                enabled = enabled,
                modifier =
                    Modifier.heightIn(min = 48.dp).testTag(tag).semantics {
                        contentDescription = label
                        stateDescription = formatted
                    },
            )
        }
    }
}

@Composable
private fun WorkshopScaleField(
    label: String,
    value: Int,
    range: IntRange,
    tag: String,
    enabled: Boolean,
    onDismiss: () -> Unit,
    update: (Int) -> Unit,
) {
    var input by rememberSaveable { mutableStateOf(value.toString()) }
    val scale = input.toIntOrNull()?.takeIf { it in range }

    fun apply() {
        if (enabled && scale != null) {
            update(scale)
            onDismiss()
        }
    }
    OutlinedTextField(
        value = input,
        onValueChange = { input = it },
        modifier = Modifier.fillMaxWidth().testTag("${tag}_value"),
        label = { Text(label) },
        supportingText = { Text(stringResource(R.string.wallpaper_editor_scale_hint, range.first, range.last)) },
        enabled = enabled,
        isError = scale == null,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { apply() }),
    )
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        TextButton(colors = readableTextButtonColors(), onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        Button(onClick = ::apply, enabled = enabled && scale != null, modifier = Modifier.testTag("${tag}_apply")) {
            Text(stringResource(R.string.settings_wallpaper_color_apply))
        }
    }
}
