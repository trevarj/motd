@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package io.github.trevarj.motd.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.trevarj.motd.R
import io.github.trevarj.motd.data.prefs.PaletteMode
import io.github.trevarj.motd.data.prefs.WallpaperRenderSpec
import io.github.trevarj.motd.ui.chat.ChatWallpaperBackground
import io.github.trevarj.motd.ui.chat.WallpaperIconPacking
import io.github.trevarj.motd.ui.chat.rememberWallpaperPhotoLoaded
import io.github.trevarj.motd.ui.chat.wallpaperNeedsReadableBacking
import io.github.trevarj.motd.ui.chat.wallpaperPackingReport
import io.github.trevarj.motd.ui.chat.wallpaperPatternPeriodDp
import io.github.trevarj.motd.ui.chat.wallpaperPatternTileKey
import io.github.trevarj.motd.ui.components.ChatLayoutSample
import java.io.File
import io.github.trevarj.motd.ui.components.EmojiText as Text

@Composable
internal fun WorkshopExpandedPreview(
    state: WallpaperWorkshopUiState,
    viewModel: WallpaperWorkshopViewModel,
) {
    // These are inspection tools, not design mutations. Both versions use the very same viewport.
    var showOriginal by rememberSaveable { mutableStateOf(false) }
    var fit by rememberSaveable { mutableStateOf(true) }
    var centered by rememberSaveable { mutableStateOf(true) }
    var guides by rememberSaveable { mutableStateOf(true) }
    val original = if (state.importPreview) null else state.originalSpec
    val spec = if (original != null && showOriginal) original else state.renderSpec
    val canRepeat = spec.pattern != null && spec.selection.localImageName == null
    val mode = if (!canRepeat && state.previewMode == WallpaperWorkshopPreviewMode.REPEAT) WallpaperWorkshopPreviewMode.CHAT else state.previewMode
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val viewport = maxHeight
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                if (state.importPreview) WorkshopImportActions(state, viewModel)
                WorkshopProofChoices(state, viewModel, mode, canRepeat)
                if (original != null) {
                    val saved = state.draft?.baseline != null
                    val comparison = stringResource(R.string.wallpaper_proof_compare)
                    Row(
                        Modifier.fillMaxWidth().selectableGroup().semantics { contentDescription = comparison },
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        WorkshopChoiceChip(
                            showOriginal,
                            stringResource(if (saved) R.string.wallpaper_proof_saved else R.string.ai_text_original),
                            Modifier.weight(1f).testTag(if (saved) "wallpaper_preview_saved" else "wallpaper_preview_original"),
                        ) { showOriginal = true }
                        WorkshopChoiceChip(!showOriginal, stringResource(R.string.gesture_draft_label), Modifier.weight(1f).testTag("wallpaper_preview_draft")) {
                            showOriginal = false
                        }
                    }
                }
                if (mode == WallpaperWorkshopPreviewMode.REPEAT) {
                    FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        WorkshopChoiceChip(fit, stringResource(R.string.wallpaper_proof_fit), Modifier.testTag("wallpaper_preview_fit")) { fit = true }
                        WorkshopChoiceChip(!fit, stringResource(R.string.wallpaper_proof_phone), Modifier.testTag("wallpaper_preview_phone")) { fit = false }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        WorkshopChoiceChip(centered, stringResource(R.string.wallpaper_proof_offset), Modifier.testTag("wallpaper_preview_offset")) { centered = !centered }
                        WorkshopChoiceChip(guides, stringResource(R.string.wallpaper_proof_guides), Modifier.testTag("wallpaper_preview_guides")) { guides = !guides }
                    }
                    Text(stringResource(R.string.wallpaper_proof_repeat_hint), style = MaterialTheme.typography.bodySmall)
                }
                if (state.missingAssets.isNotEmpty()) WorkshopWarning(R.string.wallpaper_workshop_missing_assets)
            }
            // Scroll the controls out of the way to inspect a full viewport. Keep large-font rows reachable.
            WorkshopProofSample(
                state = state,
                font = viewModel.customFontFile,
                spec = spec,
                mode = mode,
                tagPrefix = "wallpaper_preview",
                modifier = Modifier.fillMaxWidth().then(if (mode == WallpaperWorkshopPreviewMode.CHAT) Modifier.heightIn(min = viewport) else Modifier.height(viewport)),
                theme = state.previewTheme,
                fit = fit,
                centered = centered,
                guides = guides,
            )
            if (mode == WallpaperWorkshopPreviewMode.REPEAT && !spec.pattern?.icons.isNullOrEmpty()) {
                WorkshopPlacementCounts(state, spec)
            }
        }
    }
}

@Composable
private fun WorkshopProofChoices(
    state: WallpaperWorkshopUiState,
    viewModel: WallpaperWorkshopViewModel,
    selected: WallpaperWorkshopPreviewMode,
    canRepeat: Boolean,
) {
    val view = stringResource(R.string.wallpaper_workshop_preview_mode)
    val palette = stringResource(R.string.wallpaper_workshop_preview_theme)
    FlowRow(Modifier.selectableGroup().semantics { contentDescription = view }, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (mode in WallpaperWorkshopPreviewMode.entries) {
            if (mode == WallpaperWorkshopPreviewMode.REPEAT && !canRepeat) continue
            val label =
                when (mode) {
                    WallpaperWorkshopPreviewMode.CHAT -> R.string.wallpaper_workshop_preview_chat
                    WallpaperWorkshopPreviewMode.WALLPAPER -> R.string.wallpaper_workshop_preview_wallpaper
                    WallpaperWorkshopPreviewMode.REPEAT -> R.string.wallpaper_proof_repeat
                }
            WorkshopChoiceChip(selected == mode, stringResource(label), Modifier.testTag("wallpaper_preview_${mode.name.lowercase()}")) { viewModel.setPreviewMode(mode) }
        }
    }
    FlowRow(Modifier.selectableGroup().semantics { contentDescription = palette }, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (theme in WallpaperWorkshopPreviewTheme.entries) {
            val label =
                when (theme) {
                    WallpaperWorkshopPreviewTheme.CURRENT -> R.string.wallpaper_workshop_preview_current
                    WallpaperWorkshopPreviewTheme.LIGHT -> R.string.wallpaper_workshop_preview_light
                    WallpaperWorkshopPreviewTheme.DARK -> R.string.wallpaper_workshop_preview_dark
                }
            WorkshopChoiceChip(state.previewTheme == theme, stringResource(label), Modifier.testTag("wallpaper_preview_${theme.name.lowercase()}")) {
                viewModel.setPreviewTheme(theme)
            }
        }
    }
}

@Composable
private fun WorkshopImportActions(
    state: WallpaperWorkshopUiState,
    viewModel: WallpaperWorkshopViewModel,
) {
    val draft = state.draft ?: return
    WorkshopHeading(draft.name)
    Text(stringResource(R.string.wallpaper_proof_import_hint), style = MaterialTheme.typography.bodyMedium)
    Text(workshopTarget(state), style = MaterialTheme.typography.labelLarge)
    if (state.roomId != null && state.room == null) WorkshopWarning(R.string.wallpaper_workshop_target_unavailable)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = viewModel::editImport, enabled = !state.busy, modifier = Modifier.heightIn(min = 48.dp).testTag("wallpaper_import_edit")) {
            Text(stringResource(R.string.action_edit))
        }
        OutlinedButton(onClick = viewModel::save, enabled = state.canSave, modifier = Modifier.heightIn(min = 48.dp).testTag("wallpaper_import_save")) {
            Text(stringResource(R.string.wallpaper_editor_save_copy))
        }
        WorkshopApply(state, "wallpaper_import_apply", viewModel::apply)
    }
}

@Composable
internal fun WorkshopEditorPreview(
    state: WallpaperWorkshopUiState,
    font: File?,
    chat: Boolean,
    modifier: Modifier,
) {
    WorkshopProofSample(
        state = state,
        font = font,
        spec = state.renderSpec,
        mode = if (chat) WallpaperWorkshopPreviewMode.CHAT else WallpaperWorkshopPreviewMode.WALLPAPER,
        tagPrefix = "wallpaper_editor",
        modifier = modifier,
        short = true,
    )
}

@Composable
internal fun WorkshopProofSample(
    state: WallpaperWorkshopUiState,
    font: File?,
    spec: WallpaperRenderSpec,
    mode: WallpaperWorkshopPreviewMode,
    tagPrefix: String,
    modifier: Modifier,
    theme: WallpaperWorkshopPreviewTheme = WallpaperWorkshopPreviewTheme.CURRENT,
    short: Boolean = false,
    fit: Boolean = false,
    centered: Boolean = false,
    guides: Boolean = false,
) {
    val appearance = remember(state.appearance, state.room) { state.previewAppearance }
    val settings = remember(state.settings, state.room) { state.previewSettings }
    val paletteMode =
        when (theme) {
            WallpaperWorkshopPreviewTheme.CURRENT -> null
            WallpaperWorkshopPreviewTheme.LIGHT -> PaletteMode.LIGHT
            WallpaperWorkshopPreviewTheme.DARK -> PaletteMode.DARK
        }
    AppearanceChatPreviewTheme(settings, appearance, font, previewPaletteMode = paletteMode) {
        val photo = rememberWallpaperPhotoLoaded(spec)
        val backing = if (short && mode == WallpaperWorkshopPreviewMode.WALLPAPER) false else wallpaperNeedsReadableBacking(spec, photo.value)
        var pending by remember(mode) { mutableStateOf(false) }
        val renderPending: (Boolean) -> Unit = remember(mode) { { pending = it } }
        val canvas = MaterialTheme.colorScheme.surface
        Box(modifier.background(canvas).testTag("${tagPrefix}_artwork"), propagateMinConstraints = true) {
            when (mode) {
                WallpaperWorkshopPreviewMode.CHAT -> {
                    ChatLayoutSample(
                        wallpaper = spec,
                        conversationFontScalePercent = appearance.conversationFontScalePercent,
                        tagPrefix = "${tagPrefix}_sample",
                        modifier = Modifier.fillMaxWidth(),
                        short = short,
                        canvasColor = canvas,
                        photoLoaded = photo,
                        readableBacking = backing,
                        onRenderPending = renderPending,
                    )
                }

                WallpaperWorkshopPreviewMode.WALLPAPER -> {
                    ChatWallpaperBackground(spec, Modifier.fillMaxSize(), photoLoaded = photo, onRenderPending = renderPending)
                }

                WallpaperWorkshopPreviewMode.REPEAT -> {
                    WorkshopRepeat(spec, fit, centered, guides, renderPending)
                }
            }
            if (pending) WorkshopPending(tagPrefix)
        }
        if (!short && backing) {
            Surface(Modifier.fillMaxWidth().testTag("${tagPrefix}_backing"), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                Text(
                    stringResource(R.string.wallpaper_proof_backing),
                    Modifier.padding(16.dp).semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

@Composable
internal fun BoxScope.WorkshopPending(tagPrefix: String) {
    Box(Modifier.matchParentSize().padding(8.dp), contentAlignment = Alignment.TopStart) {
        Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Text(
                stringResource(R.string.wallpaper_proof_pending),
                Modifier.padding(horizontal = 10.dp, vertical = 4.dp).testTag("${tagPrefix}_pending").semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.labelMedium,
            )
        }
    }
}

@Composable
private fun WorkshopRepeat(
    spec: WallpaperRenderSpec,
    fit: Boolean,
    centered: Boolean,
    guides: Boolean,
    renderPending: (Boolean) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current.density
        val edgePx = minOf(constraints.maxWidth, constraints.maxHeight).coerceAtLeast(1)
        val periodDp = if (fit) edgePx / (3f * density) else wallpaperPatternPeriodDp(spec.pattern)
        val origin = if (centered) Offset(constraints.maxWidth / 2f, constraints.maxHeight / 2f) else Offset.Zero
        ChatWallpaperBackground(
            spec,
            Modifier.matchParentSize(),
            tilePeriodDp = periodDp,
            tileOffsetPx = origin,
            onRenderPending = renderPending,
        )
        if (guides) {
            Box(Modifier.matchParentSize().testTag("wallpaper_preview_seams").seamGuides(periodDp * density, origin))
        }
    }
}

private fun Modifier.seamGuides(
    periodPx: Float,
    origin: Offset,
): Modifier =
    drawWithCache {
        val dash = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))
        val dark = Color.Black.copy(alpha = 0.65f)
        val halo = 3.dp.toPx()
        val line = 1.dp.toPx()
        onDrawBehind {
            fun guide(
                start: Offset,
                end: Offset,
            ) {
                drawLine(dark, start, end, halo, pathEffect = dash)
                drawLine(Color.White, start, end, line, pathEffect = dash)
            }

            var x = origin.x % periodPx
            while (x < size.width) {
                guide(Offset(x, 0f), Offset(x, size.height))
                x += periodPx
            }
            var y = origin.y % periodPx
            while (y < size.height) {
                guide(Offset(0f, y), Offset(size.width, y))
                y += periodPx
            }
        }
    }

@Composable
private fun WorkshopPlacementCounts(
    state: WallpaperWorkshopUiState,
    spec: WallpaperRenderSpec,
) {
    val pattern = spec.pattern ?: return
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        WorkshopChoiceChip(expanded, stringResource(R.string.wallpaper_proof_counts), Modifier.testTag("wallpaper_preview_counts")) { expanded = !expanded }
        if (!expanded) return@Column
        val context = LocalContext.current.applicationContext
        val tileKey = remember(pattern) { wallpaperPatternTileKey(pattern, Color.Black, wallpaperPatternPeriodDp(pattern)) }
        // Packing is independent of palette, resolution and repeat phase. Reuse the renderer's geometry cache.
        val report =
            key(tileKey.geometry, spec.imports) {
                val result by produceState<List<WallpaperIconPacking>?>(null) { value = wallpaperPackingReport(context, tileKey, spec.imports) }
                result
            }
        when {
            report == null -> {
                Text(stringResource(R.string.wallpaper_proof_pending))
            }

            report.isEmpty() -> {
                WorkshopWarning(R.string.wallpaper_workshop_missing_assets)
            }

            else -> {
                Text(stringResource(R.string.wallpaper_proof_counts_hint), style = MaterialTheme.typography.bodySmall)
                report.forEachIndexed { index, counts ->
                    val id = pattern.icons[index].assetId
                    val name = spec.imports.firstOrNull { it.id == id }?.name ?: workshopIconName(state, id)
                    SettingsValueRow(
                        title = name,
                        value = stringResource(R.string.wallpaper_proof_placements, counts.anchors, counts.medium, counts.fillers),
                        compactValue = false,
                    )
                }
            }
        }
    }
}
