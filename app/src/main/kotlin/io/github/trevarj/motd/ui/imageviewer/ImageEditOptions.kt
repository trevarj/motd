package io.github.trevarj.motd.ui.imageviewer

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import io.github.trevarj.motd.R
import io.github.trevarj.motd.ui.components.EffectDropdownMenu
import io.github.trevarj.motd.ui.theme.MotdShapes
import io.github.trevarj.motd.ui.theme.readableTextButtonColors
import io.github.trevarj.motd.ui.theme.revealOnChange
import io.github.trevarj.motd.ui.components.EmojiOutlinedTextField as OutlinedTextField
import io.github.trevarj.motd.ui.components.EmojiText as Text
import io.github.trevarj.motd.ui.theme.UiIcon as Icon

/** Draft field edits are transactional, so typing a four-digit coordinate or
 * nudging several sides still costs just one Undo. */
private class PixelField(
    val label: Int,
    val tag: String,
    initial: Int,
    val limits: IntRange,
) {
    var text by mutableStateOf(initial.toString())
    val value get() = text.toIntOrNull()?.takeIf { it in limits }
}

private class GeometryFields(
    item: Region,
    private val frame: EditFrame,
) {
    private val arrow = item.arrow
    private val b = item.bounds
    private val first = if (arrow) item.start else b.topLeft
    private val second = if (arrow) item.end else IntOffset(b.width, b.height)

    private fun axis(
        value: Int,
        edge: Int,
    ) = minOf(value, 0)..maxOf(value, if (arrow) edge else edge - 1)

    val x = PixelField(if (arrow) R.string.image_edit_start_x else R.string.image_edit_left, "x", first.x, axis(first.x, frame.width))
    val y = PixelField(if (arrow) R.string.image_edit_start_y else R.string.image_edit_top, "y", first.y, axis(first.y, frame.height))
    val w =
        if (arrow) {
            PixelField(R.string.image_edit_end_x, "end_x", second.x, axis(second.x, frame.width))
        } else {
            PixelField(R.string.image_edit_width, "width", second.x, 1..maxOf(b.width, frame.width))
        }
    val h =
        if (arrow) {
            PixelField(R.string.image_edit_end_y, "end_y", second.y, axis(second.y, frame.height))
        } else {
            PixelField(R.string.image_edit_height, "height", second.y, 1..maxOf(b.height, frame.height))
        }

    fun proposed(item: Region): Region? {
        val a = IntOffset(x.value ?: return null, y.value ?: return null)
        val d = IntOffset(w.value ?: return null, h.value ?: return null)
        if (arrow) return if (a == d) null else item.copy(start = a, end = d)
        val rect = IntRect(a, a + d)
        if (rect.right > maxOf(b.right, frame.width) || rect.bottom > maxOf(b.bottom, frame.height)) return null
        if (!rect.overlaps(frame.bounds)) return null
        return item.resize(rect)
    }

    fun keepInside() {
        val left = x.value ?: return
        val top = y.value ?: return
        if (arrow) return
        w.value?.let { if (left + it > maxOf(frame.width, b.right)) w.text = (maxOf(frame.width, b.right) - left).toString() }
        h.value?.let { if (top + it > maxOf(frame.height, b.bottom)) h.text = (maxOf(frame.height, b.bottom) - top).toString() }
    }
}

@Composable
private fun PixelControl(
    field: PixelField,
    onChange: () -> Unit = {},
) {
    val label = stringResource(field.label)
    val n = field.value

    fun update(value: String) {
        field.text = value
        onChange()
    }
    Text(label, style = MaterialTheme.typography.labelLarge)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        StepButton(label, false, n != null && n > field.limits.first) { update((checkNotNull(n) - 1).toString()) }
        OutlinedTextField(
            value = field.text,
            onValueChange = { value ->
                if (value.length <= 6 && (value.isEmpty() || value.toIntOrNull() != null || value == "-")) update(value)
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            textStyle = MaterialTheme.typography.bodyLarge.copy(textAlign = TextAlign.Center, textDirection = TextDirection.Ltr),
            singleLine = true,
            isError = n == null,
            modifier = Modifier.weight(1f).semantics { contentDescription = label }.testTag("image_edit_${field.tag}"),
        )
        StepButton(label, true, n != null && n < field.limits.last) { update((checkNotNull(n) + 1).toString()) }
    }
}

@Composable
internal fun EditOptions(
    doc: EditDocument,
    viewport: EditorViewport,
    modifier: Modifier,
    onDismiss: () -> Unit,
) {
    val tool = doc.tool
    val crop = tool == EditTool.CROP
    val ink = tool == EditTool.DRAW || tool == EditTool.SHAPES
    val frame = doc.page.frame
    val indices =
        remember(doc.page) {
            doc.page.marks.indices
                .filter { (doc.page.marks[it] as? Region)?.tool == tool }
        }
    val item = if (crop) doc.newRegion(doc.crop.topLeft, doc.crop.bottomRight) else doc.region
    val geometry = remember(item) { item?.let { GeometryFields(it, frame) } }
    val proposed = if (item != null) geometry?.proposed(item) else null
    var color by remember(item) { mutableStateOf(doc.pen.color) }
    val penWidth = remember(item) { PixelField(R.string.image_edit_line_width, "line_width", doc.pen.width, 1..doc.maxWidth) }
    val strength = remember(item) { PixelField(R.string.image_edit_strength, "strength", doc.strength, 1..BLUR_LEVELS) }
    val valid = (item == null || proposed != null) && (!ink || penWidth.value != null) && (tool != EditTool.BLUR || strength.value != null)

    fun updateStyle() {
        if (ink) doc.pen = Pen(color, checkNotNull(penWidth.value))
        if (tool == EditTool.BLUR) doc.strength = checkNotNull(strength.value)
    }

    fun apply() {
        updateStyle()
        if (proposed != null) {
            when (tool) {
                EditTool.CROP -> doc.crop = proposed.bounds
                EditTool.SHAPES -> doc.place(proposed.copy(pen = doc.pen), doc.selected)
                EditTool.BLUR -> doc.place(proposed.copy(strength = doc.strength), doc.selected)
                else -> doc.place(proposed, doc.selected)
            }
        }
        onDismiss()
    }
    // Keep this modal in the editor window. The scroll viewport and numeric fields
    // get one bounded measure instead of a second, wrap-content window whose size
    // depends on the very text layouts and insets it constrains.
    val title = "${stringResource(tool.label)} · ${stringResource(R.string.image_edit_adjust)}"
    Box(
        Modifier.fillMaxSize().semantics { testTagsAsResourceId = true },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .matchParentSize()
                .pointerInput(onDismiss) { detectTapGestures { onDismiss() } },
        )
        Surface(
            shape = MotdShapes.bubble,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier =
                modifier
                    .safeDrawingPadding()
                    .padding(16.dp)
                    .widthIn(max = 480.dp)
                    .heightIn(max = 640.dp)
                    .fillMaxWidth()
                    .semantics { paneTitle = title }
                    .testTag("image_edit_options"),
        ) {
            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                Text(title, style = MaterialTheme.typography.titleLarge)
                Column(
                    Modifier
                        .weight(1f, fill = false)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 12.dp)
                        .revealOnChange(doc.selected),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (!crop && tool != EditTool.DRAW) {
                        if (indices.isNotEmpty()) {
                            var expanded by remember { mutableStateOf(false) }
                            Column {
                                TextButton(onClick = { expanded = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                                    val number = indices.indexOf(doc.selected) + 1
                                    Text(if (number == 0) stringResource(tool.label) else stringResource(tool.numberLabel, number))
                                    Icon(Icons.Filled.ExpandMore, null)
                                }
                                EffectDropdownMenu(expanded, { expanded = false }) {
                                    indices.forEachIndexed { order, index ->
                                        DropdownMenuItem(
                                            text = { Text(stringResource(tool.numberLabel, order + 1)) },
                                            enabled = expanded,
                                            onClick = {
                                                if (expanded) {
                                                    expanded = false
                                                    doc.select(index)
                                                }
                                            },
                                        )
                                    }
                                }
                            }
                        }
                        TextButton(
                            onClick = {
                                updateStyle()
                                doc.addCentered()
                                onDismiss()
                            },
                            enabled = !doc.full && valid,
                            modifier = Modifier.heightIn(min = 48.dp).testTag("image_edit_options_add"),
                        ) {
                            Icon(Icons.Filled.Add, null)
                            Text(stringResource(tool.addLabel))
                        }
                    }
                    if (ink) {
                        Swatches(color) { color = it }
                        PixelControl(penWidth)
                    }
                    if (tool == EditTool.BLUR) {
                        Text(stringResource(R.string.image_edit_blur_hint), style = MaterialTheme.typography.bodySmall)
                        PixelControl(strength)
                    }
                    if (geometry != null) {
                        PixelControl(geometry.x, geometry::keepInside)
                        PixelControl(geometry.y, geometry::keepInside)
                        PixelControl(geometry.w)
                        PixelControl(geometry.h)
                        if (!crop) {
                            TextButton(
                                onClick = {
                                    doc.remove()
                                    onDismiss()
                                },
                                modifier = Modifier.heightIn(min = 48.dp).testTag("image_edit_options_delete"),
                            ) {
                                Icon(Icons.Filled.Delete, null)
                                Text(stringResource(R.string.action_delete))
                            }
                        }
                    }
                    EditorZoom(viewport)
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onDismiss, colors = readableTextButtonColors(), modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.action_cancel))
                    }
                    Button(onClick = ::apply, enabled = valid, modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("image_edit_options_apply")) {
                        Text(stringResource(R.string.action_ok))
                    }
                }
            }
        }
    }
}
