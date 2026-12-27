package io.github.trevarj.motd.ui.imageviewer

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.outlined.BlurOn
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material.icons.outlined.Crop
import androidx.compose.material.icons.outlined.CropSquare
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.NorthEast
import androidx.compose.material.icons.outlined.PanTool
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Rotate90DegreesCw
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.trevarj.motd.R
import io.github.trevarj.motd.ui.components.EffectDropdownMenu
import io.github.trevarj.motd.ui.components.PressIconButton
import io.github.trevarj.motd.ui.components.pressClickable
import io.github.trevarj.motd.ui.theme.MotdMotion
import io.github.trevarj.motd.ui.theme.MotdShapes
import io.github.trevarj.motd.ui.theme.readableTextButtonColors
import io.github.trevarj.motd.ui.theme.revealOnChange
import kotlin.math.roundToInt
import io.github.trevarj.motd.ui.components.EmojiText as Text
import io.github.trevarj.motd.ui.theme.UiIcon as Icon

internal val EditTool.label get() =
    when (this) {
        EditTool.PAN -> R.string.image_edit_pan
        EditTool.CROP -> R.string.image_edit_crop
        EditTool.COVER -> R.string.image_edit_cover
        EditTool.DRAW -> R.string.image_edit_draw
        EditTool.SHAPES -> R.string.image_edit_shapes
        EditTool.BLUR -> R.string.image_edit_blur
    }

private val EditTool.icon get() =
    when (this) {
        EditTool.PAN -> Icons.Outlined.PanTool
        EditTool.CROP -> Icons.Outlined.Crop
        EditTool.COVER -> Icons.Outlined.VisibilityOff
        EditTool.DRAW -> Icons.Outlined.Edit
        EditTool.SHAPES -> Icons.Outlined.Category
        EditTool.BLUR -> Icons.Outlined.BlurOn
    }

internal val EditTool.numberLabel get() =
    when (this) {
        EditTool.COVER -> R.string.image_edit_cover_number
        EditTool.BLUR -> R.string.image_edit_blur_number
        else -> R.string.image_edit_shape_number
    }

internal val EditTool.addLabel get() =
    when (this) {
        EditTool.COVER -> R.string.image_edit_add_cover
        EditTool.BLUR -> R.string.image_edit_add_blur
        else -> R.string.image_edit_add_shape
    }

private val moreTools = listOf(EditTool.DRAW, EditTool.SHAPES, EditTool.BLUR)

@Composable
internal fun ImageEditTools(
    doc: EditDocument,
    viewport: EditorViewport,
    transparent: Boolean,
    compact: Boolean,
    onOptions: () -> Unit,
) {
    var switchAfterCrop by remember { mutableStateOf<EditTool?>(null) }
    val margin = with(LocalDensity.current) { 16.dp.toPx() }
    val mode = doc.tool
    val selected = doc.region
    val hint =
        when {
            mode == EditTool.BLUR -> {
                stringResource(R.string.image_edit_blur_hint)
            }

            mode == EditTool.CROP -> {
                stringResource(R.string.image_edit_crop_hint)
            }

            mode == EditTool.PAN -> {
                val frame = doc.page.frame
                val size = stringResource(R.string.image_edit_dimensions, frame.width, frame.height)
                if (transparent) "$size · ${stringResource(R.string.image_edit_background)}" else size
            }

            doc.full -> {
                stringResource(R.string.image_edit_limit)
            }

            selected != null -> {
                val index = (0..doc.selected).count { (doc.page.marks[it] as? Region)?.tool == mode }
                val size = stringResource(R.string.image_edit_dimensions, selected.bounds.width, selected.bounds.height)
                "${stringResource(mode.numberLabel, index)} · $size"
            }

            mode == EditTool.COVER -> {
                stringResource(R.string.image_edit_cover_hint)
            }

            mode == EditTool.DRAW -> {
                "${stringResource(R.string.image_edit_draw_hint)} · ${stringResource(R.string.image_edit_line_width)} ${doc.pen.width}"
            }

            doc.figure == Figure.ARROW -> {
                stringResource(R.string.image_edit_arrow_hint)
            }

            else -> {
                stringResource(R.string.image_edit_shapes_hint)
            }
        }

    fun choose(next: EditTool) {
        if (doc.cropping && mode != next) switchAfterCrop = next else doc.choose(next)
    }
    val primary: @Composable RowScope.() -> Unit = {
        ToolCell(EditTool.PAN.icon, stringResource(EditTool.PAN.label), "pan", mode == EditTool.PAN) { choose(EditTool.PAN) }
        ToolCell(EditTool.CROP.icon, stringResource(EditTool.CROP.label), "crop", mode == EditTool.CROP) { choose(EditTool.CROP) }
        ToolCell(EditTool.COVER.icon, stringResource(EditTool.COVER.label), "cover", mode == EditTool.COVER) { choose(EditTool.COVER) }
    }
    val more: @Composable RowScope.() -> Unit = {
        val rotate = stringResource(R.string.image_edit_rotate)
        ToolCell(Icons.Outlined.Rotate90DegreesCw, stringResource(R.string.image_edit_rotate_short), "rotate", chosen = null, description = rotate) {
            doc.rotate()
            viewport.reframe(doc.page.frame, margin)
        }
        var expanded by remember { mutableStateOf(false) }
        val advanced = mode in moreTools
        val label = stringResource(R.string.image_edit_more)
        Box(Modifier.weight(1f)) {
            Row {
                ToolCell(
                    if (advanced) mode.icon else Icons.Outlined.MoreHoriz,
                    label,
                    "more",
                    advanced,
                    modifier = Modifier.revealOnChange(mode.takeIf { advanced }),
                    description = if (advanced) "$label · ${stringResource(mode.label)}" else null,
                ) { expanded = true }
            }
            EffectDropdownMenu(expanded, { expanded = false }, shape = MotdShapes.bubble, modifier = Modifier.widthIn(min = 200.dp)) {
                for (tool in moreTools) {
                    DropdownMenuItem(
                        text = { Text(stringResource(tool.label)) },
                        leadingIcon = { Icon(tool.icon, null) },
                        trailingIcon = { if (tool == mode) Icon(Icons.Filled.Check, null) },
                        enabled = expanded,
                        onClick = {
                            if (expanded) {
                                expanded = false
                                choose(tool)
                            }
                        },
                        modifier = Modifier.heightIn(min = 56.dp).testTag("image_edit_${tool.name.lowercase()}"),
                    )
                }
            }
        }
    }
    val hintText: @Composable () -> Unit = {
        Box(Modifier.fillMaxWidth().heightIn(min = 42.dp).revealOnChange(mode), contentAlignment = Alignment.Center) {
            Text(
                if (mode == EditTool.BLUR && doc.full) "$hint ${stringResource(R.string.image_edit_limit)}" else hint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }
    val choices: @Composable () -> Unit = {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 64.dp).revealOnChange(mode),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            when (mode) {
                EditTool.PAN -> {
                    EditorZoom(viewport)
                }

                EditTool.CROP -> {
                    TextButton(onClick = { doc.choose(EditTool.PAN) }, colors = readableTextButtonColors(), modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.action_cancel))
                    }
                    Text(
                        stringResource(R.string.image_edit_dimensions, doc.crop.width, doc.crop.height),
                        style = MaterialTheme.typography.labelLarge,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1.3f),
                    )
                    TextButton(onClick = onOptions, colors = readableTextButtonColors(), modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("image_edit_adjust")) {
                        Text(stringResource(R.string.image_edit_adjust))
                    }
                }

                EditTool.DRAW -> {
                    Swatches(doc.pen.color) { doc.pen = doc.pen.copy(color = it) }
                    if (!compact) {
                        val label = stringResource(R.string.image_edit_line_width)
                        Slider(
                            value = doc.pen.width.toFloat(),
                            onValueChange = { doc.pen = doc.pen.copy(width = it.roundToInt()) },
                            valueRange = 1f..doc.maxWidth.toFloat(),
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).semantics { contentDescription = label },
                        )
                    }
                    OptionButton(onOptions)
                }

                EditTool.COVER, EditTool.SHAPES -> {
                    for (figure in Figure.entries) {
                        if (figure == Figure.ARROW && mode == EditTool.COVER) continue
                        val icon =
                            when (figure) {
                                Figure.RECTANGLE -> Icons.Outlined.CropSquare
                                Figure.OVAL -> Icons.Outlined.Circle
                                Figure.ARROW -> Icons.Outlined.NorthEast
                            }
                        val label =
                            when (figure) {
                                Figure.RECTANGLE -> R.string.image_edit_rectangle
                                Figure.OVAL -> R.string.image_edit_oval
                                Figure.ARROW -> R.string.image_edit_arrow
                            }
                        ToolCell(icon, stringResource(label), figure.name.lowercase(), doc.figure == figure) {
                            doc.select(-1)
                            if (mode == EditTool.COVER) doc.cover = figure else doc.shape = figure
                        }
                    }
                    if (mode == EditTool.COVER) AddRegionButton(doc)
                    OptionButton(onOptions)
                    if (mode == EditTool.COVER || !compact) RemoveRegionButton(doc)
                }

                EditTool.BLUR -> {
                    val strength = stringResource(R.string.image_edit_strength)
                    StepButton(strength, false, doc.strength > 1) { doc.changeStrength(doc.strength - 1) }
                    Text(
                        "$strength ${doc.strength}",
                        modifier = Modifier.weight(1f).revealOnChange(doc.strength),
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.labelLarge,
                    )
                    StepButton(strength, true, doc.strength < BLUR_LEVELS) { doc.changeStrength(doc.strength + 1) }
                    AddRegionButton(doc)
                    OptionButton(onOptions)
                    RemoveRegionButton(doc)
                }
            }
        }
    }
    if (compact) {
        Row(Modifier.fillMaxWidth()) { primary() }
        Row(Modifier.fillMaxWidth()) { more() }
        hintText()
        choices()
    } else {
        hintText()
        choices()
        Row(Modifier.fillMaxWidth()) {
            primary()
            more()
        }
    }
    switchAfterCrop?.let { target ->
        AlertDialog(
            onDismissRequest = { switchAfterCrop = null },
            title = { Text(stringResource(R.string.image_edit_apply_crop)) },
            confirmButton = {
                TextButton(onClick = {
                    doc.applyCrop()
                    viewport.reframe(doc.page.frame, margin)
                    doc.choose(target)
                    switchAfterCrop = null
                }) { Text(stringResource(R.string.image_edit_apply_crop)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    doc.choose(target)
                    switchAfterCrop = null
                }) { Text(stringResource(R.string.image_edit_discard)) }
            },
        )
    }
}

private fun EditDocument.changeStrength(level: Int) {
    strength = level
    region?.let { place(it.copy(strength = level), selected) }
}

@Composable
private fun RowScope.ToolCell(
    icon: ImageVector,
    label: String,
    tag: String,
    chosen: Boolean?,
    modifier: Modifier = Modifier,
    description: String? = null,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val selection by animateFloatAsState(if (chosen == true) 1f else 0f, MotdMotion.microFadeIn)
    val textColor = if (chosen == true) colors.onSecondaryContainer else colors.onSurface
    Column(
        Modifier
            .weight(1f)
            .heightIn(min = 64.dp)
            .clip(MotdShapes.card)
            .drawBehind { drawRect(colors.secondaryContainer, alpha = selection) }
            .pressClickable(role = Role.Button, onClick = onClick)
            .semantics {
                if (chosen != null) selected = chosen
                if (description != null) contentDescription = description
            }.testTag("image_edit_$tag")
            .padding(horizontal = 2.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, null, modifier.size(24.dp), textColor)
            if (chosen == true) {
                Icon(
                    Icons.Filled.Check,
                    null,
                    Modifier
                        .align(Alignment.BottomEnd)
                        .graphicsLayer { alpha = selection }
                        .background(colors.secondaryContainer, CircleShape)
                        .size(12.dp),
                    textColor,
                )
            }
        }
        Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = if (chosen == true) FontWeight.Bold else FontWeight.Medium, color = textColor, textAlign = TextAlign.Center)
    }
}

@Composable
internal fun EditorZoom(viewport: EditorViewport) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        PressIconButton({ viewport.zoom(0.67f) }, Modifier.size(48.dp).testTag("image_edit_zoom_out"), enabled = viewport.canZoomOut) { face ->
            Icon(Icons.Outlined.Remove, stringResource(R.string.image_edit_zoom_out), face)
        }
        TextButton(onClick = viewport::fit, colors = readableTextButtonColors(), modifier = Modifier.heightIn(min = 48.dp).testTag("image_edit_fit")) {
            Text(stringResource(R.string.image_edit_fit))
        }
        PressIconButton({ viewport.zoom(1.5f) }, Modifier.size(48.dp).testTag("image_edit_zoom_in"), enabled = viewport.canZoomIn) { face ->
            Icon(Icons.Filled.Add, stringResource(R.string.image_edit_zoom_in), face)
        }
    }
}

@Composable
private fun OptionButton(onClick: () -> Unit) {
    PressIconButton(onClick, Modifier.size(48.dp).testTag("image_edit_adjust")) { face ->
        Icon(Icons.Outlined.Tune, stringResource(R.string.image_edit_settings), face)
    }
}

@Composable
internal fun AddRegionButton(doc: EditDocument) {
    val name = if (doc.tool == EditTool.SHAPES) "shape" else doc.tool.name.lowercase()
    PressIconButton(doc::addCentered, Modifier.size(48.dp).testTag("image_edit_add_$name"), enabled = !doc.full) { face ->
        Icon(Icons.Filled.Add, stringResource(doc.tool.addLabel), face)
    }
}

@Composable
internal fun RemoveRegionButton(doc: EditDocument) {
    PressIconButton(doc::remove, Modifier.size(48.dp).testTag("image_edit_delete"), enabled = doc.region != null) { face ->
        Icon(Icons.Filled.Delete, stringResource(R.string.action_delete), face)
    }
}

@Composable
internal fun StepButton(
    label: String,
    increment: Boolean,
    enabled: Boolean,
    onStep: () -> Unit,
) {
    PressIconButton(onStep, Modifier.size(48.dp), enabled = enabled) { face ->
        val description = if (increment) R.string.image_edit_increase else R.string.image_edit_decrease
        Icon(if (increment) Icons.Filled.Add else Icons.Outlined.Remove, stringResource(description, label), face)
    }
}

@Composable
internal fun Swatches(
    selectedColor: InkColor,
    onSelect: (InkColor) -> Unit,
) {
    Row {
        for (ink in InkColor.entries) {
            val label =
                when (ink) {
                    InkColor.BLACK -> R.string.image_edit_black
                    InkColor.WHITE -> R.string.image_edit_white
                    InkColor.RED -> R.string.image_edit_red
                    InkColor.BLUE -> R.string.image_edit_blue
                }
            val name = stringResource(label)
            val checked = selectedColor == ink
            val selection by animateFloatAsState(if (checked) 1f else 0f, MotdMotion.microFadeIn)
            Box(
                Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .selectable(checked, role = Role.RadioButton, onClick = { onSelect(ink) })
                    .semantics { contentDescription = name }
                    .testTag("image_edit_${ink.name.lowercase()}"),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .size(34.dp)
                        .graphicsLayer {
                            scaleX = (28f + 6f * selection) / 34f
                            scaleY = scaleX
                        }.background(Color(ink.argb), CircleShape)
                        .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (checked) Icon(Icons.Filled.Check, null, Modifier.graphicsLayer { alpha = selection }, if (ink == InkColor.WHITE) Color.Black else Color.White)
                }
            }
        }
    }
}
