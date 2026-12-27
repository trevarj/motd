package io.github.trevarj.motd.ui.imageviewer

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.trevarj.motd.R
import io.github.trevarj.motd.ui.chat.formatBytes
import io.github.trevarj.motd.ui.components.PressIconButton
import io.github.trevarj.motd.ui.components.pressFeedback
import io.github.trevarj.motd.ui.theme.MotdMotion
import io.github.trevarj.motd.ui.theme.MotdShapes
import io.github.trevarj.motd.ui.theme.readableTextButtonColors
import io.github.trevarj.motd.ui.theme.revealOnChange
import io.github.trevarj.motd.ui.components.EmojiText as Text
import io.github.trevarj.motd.ui.theme.UiIcon as Icon

@Composable
internal fun ImageEditorDialog(
    session: ImageEditorSession,
    onExit: (accept: Boolean) -> Unit,
) {
    var discard by remember(session) { mutableStateOf(false) }
    var options by remember(session) { mutableStateOf(false) }
    var retry by remember(session) { mutableIntStateOf(0) }
    var exiting by remember(session) { mutableStateOf<Boolean?>(null) }
    val doc = session.document
    val result = session.result
    val viewport =
        key(session, result) {
            val scope = rememberCoroutineScope()
            remember { EditorViewport(scope) }
        }

    fun back() {
        when {
            exiting != null || viewport.interruptContact() -> return
            options -> options = false
            result != null || session.rendering -> session.resumeEditing()
            doc?.tool == EditTool.CROP -> doc.choose(EditTool.PAN)
            doc?.dirty == true -> discard = true
            else -> exiting = false
        }
    }
    Dialog(
        onDismissRequest = ::back,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, dismissOnClickOutside = false),
    ) {
        LocalReviewSystemBars()
        val motion = rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor != 0f
        val chrome = remember(session) { Animatable(if (motion) 0f else 1f) }
        LaunchedEffect(session, exiting) {
            val accept = exiting
            if (accept == null) {
                if (motion) chrome.animateTo(1f, MotdMotion.navigationFade)
            } else {
                if (motion) chrome.animateTo(0f, MotdMotion.microFadeOut)
                onExit(accept)
            }
        }
        // Only chrome fades. Never crossfade a mask, composite the original under a
        // result, or let the confirmation sheet supply the dialog's backdrop.
        val stage =
            when {
                result != null -> R.string.image_edit_review_title
                session.rendering -> R.string.image_edit_working
                else -> R.string.image_edit_title
            }
        val fade = Modifier.graphicsLayer { alpha = chrome.value }.revealOnChange(stage)
        val optionsFace = Modifier.revealOnChange(options)
        val dim = if (motion) animateFloatAsState(if (options) 0.55f else 0f, MotdMotion.microFadeIn) else null
        val scrim = MaterialTheme.colorScheme.scrim
        val image = result?.image ?: session.image
        val error = session.error
        Column(
            Modifier
                .fillMaxSize()
                .background(Color.Black)
                // The scrim alone can outlast dismissal. Never retain editable
                // fields, callbacks or focus while Options closes.
                .drawWithContent {
                    drawContent()
                    val opacity = dim?.value ?: if (options) 0.55f else 0f
                    if (opacity > 0f) drawRect(scrim, alpha = opacity)
                }
                // Only the foreground number panel follows the IME. Resizing the
                // canvas under it would discard the user's zoom and pan.
                .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))
                .then(if (options || exiting != null) Modifier.clearAndSetSemantics { }.focusProperties { canFocus = false }.blockEditorInput() else Modifier)
                .semantics { testTagsAsResourceId = true }
                .testTag("image_editor"),
        ) {
            Surface(modifier = fade, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    PressIconButton(onClick = ::back, modifier = Modifier.size(48.dp).testTag("image_edit_back")) { face ->
                        if (result != null) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back), face)
                        } else {
                            Icon(Icons.Filled.Close, stringResource(R.string.action_cancel), face)
                        }
                    }
                    Text(
                        stringResource(if (result != null) R.string.image_edit_review_title else R.string.image_edit_title),
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.weight(1f).padding(horizontal = 8.dp).semantics { heading() },
                    )
                    if (result == null && doc != null && !session.rendering) {
                        EditorUndo(doc, viewport)
                    }
                }
            }
            if (image == null || doc == null || session.rendering) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .then(fade)
                        .verticalScroll(rememberScrollState())
                        .padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (error == null && motion) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    Text(
                        stringResource(error ?: R.string.image_edit_working),
                        color = Color.White,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                    Button(onClick = ::back, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.action_cancel)) }
                }
            } else {
                key(result) {
                    EditorWorkspace(
                        session,
                        image,
                        doc,
                        result,
                        viewport,
                        fade,
                        exiting == null,
                        retry,
                        onOptions = { options = true },
                        onAccept = { exiting = true },
                    )
                }
            }
        }
        if (options && doc != null) {
            EditOptions(doc, viewport, optionsFace) { options = false }
        }
        if (error != null && doc != null) {
            AlertDialog(
                onDismissRequest = session::resumeEditing,
                text = { Text(stringResource(error)) },
                confirmButton = {
                    TextButton(onClick = {
                        session.resumeEditing()
                        if (session.effectFailed) retry++ else session.review()
                    }, colors = readableTextButtonColors()) { Text(stringResource(R.string.upload_retry)) }
                },
                dismissButton = {
                    TextButton(onClick = session::resumeEditing, colors = readableTextButtonColors()) { Text(stringResource(R.string.image_edit_keep)) }
                },
            )
        }
        if (discard) {
            AlertDialog(
                onDismissRequest = { discard = false },
                title = { Text(stringResource(R.string.image_edit_discard_title)) },
                confirmButton = {
                    TextButton(onClick = { discard = false }, colors = readableTextButtonColors()) { Text(stringResource(R.string.image_edit_keep)) }
                },
                dismissButton = {
                    TextButton(onClick = {
                        discard = false
                        exiting = false
                    }, modifier = Modifier.testTag("image_edit_discard")) {
                        Text(stringResource(R.string.image_edit_discard), color = MaterialTheme.colorScheme.error)
                    }
                },
            )
        }
    }
}

private fun Modifier.blockEditorInput() =
    onPreviewKeyEvent { it.key != Key.Back && it.key != Key.Escape }.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
        }
    }

@Composable
private fun EditorUndo(
    doc: EditDocument,
    viewport: EditorViewport,
) {
    val margin = with(LocalDensity.current) { 16.dp.toPx() }
    val enabled = !viewport.drawing && (doc.canUndo || doc.cropping)
    val interactions = remember { MutableInteractionSource() }
    TextButton(
        enabled = enabled,
        interactionSource = interactions,
        colors = readableTextButtonColors(),
        onClick = {
            doc.undo()
            viewport.reframe(doc.page.frame, margin)
        },
        modifier = Modifier.widthIn(max = 144.dp).heightIn(min = 48.dp).testTag("image_edit_undo"),
    ) { Text(stringResource(R.string.image_edit_undo), modifier = Modifier.pressFeedback(interactions, enabled)) }
}

@Composable
private fun EditorWorkspace(
    session: ImageEditorSession,
    image: EditorImage,
    doc: EditDocument,
    result: EditedImage?,
    viewport: EditorViewport,
    modifier: Modifier,
    active: Boolean,
    retry: Int,
    onOptions: () -> Unit,
    onAccept: () -> Unit,
) {
    val margin = with(LocalDensity.current) { 16.dp.toPx() }
    val frame = doc.page.frame
    val blurInput = remember(doc.page) { BlurInput(frame, doc.page.covers) }
    val extra = doc.strength.takeIf { doc.tool == EditTool.BLUR }
    val levels = remember(doc.page, extra) { doc.page.blurLevels(extra) }
    val layers = session.layers?.takeIf { it.input == blurInput }
    val pending = result == null && levels.isNotEmpty() && layers?.images?.keys?.containsAll(levels) != true
    if (result == null) {
        LaunchedEffect(blurInput, levels, retry) { session.updateBlurs(blurInput, levels) }
    }
    val dimensions = stringResource(R.string.image_edit_dimensions, frame.width, frame.height)
    val count = stringResource(R.string.image_edit_cover_count, doc.page.covers.size)
    val mode = stringResource(if (result == null) doc.tool.label else R.string.image_edit_review_title)
    val description = "$mode · $dimensions · $count"

    @Composable
    fun WorkspaceCanvas(modifier: Modifier) {
        Box(modifier) {
            ImageEditCanvas(image, viewport, if (result == null) doc else null, layers, description, Modifier.fillMaxSize())
            if (pending) {
                Text(
                    stringResource(if (session.effectFailed) R.string.image_edit_failed else R.string.image_edit_working),
                    color = Color.White,
                    modifier = Modifier.align(Alignment.TopCenter).background(Color.Black, MotdShapes.tag).padding(6.dp),
                )
            }
        }
    }

    @Composable
    fun WorkspaceDock(
        modifier: Modifier,
        compact: Boolean,
    ) {
        val dock = if (viewport.drawing) modifier.blockEditorInput() else modifier
        Surface(dock, shape = MotdShapes.bubble, color = MaterialTheme.colorScheme.surfaceContainerLow) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (result != null) {
                        Text("$dimensions · ${formatBytes(checkNotNull(result.snapshot.source.size))}", style = MaterialTheme.typography.titleSmall)
                        Text(count, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                        Text(stringResource(R.string.image_edit_edited), style = MaterialTheme.typography.bodySmall)
                        EditorZoom(viewport)
                    } else {
                        ImageEditTools(doc, viewport, image.bitmap.hasAlpha(), compact, onOptions)
                    }
                }
                val crop = doc.tool == EditTool.CROP && result == null
                Button(
                    onClick = {
                        when {
                            result != null -> {
                                onAccept()
                            }

                            crop -> {
                                doc.applyCrop()
                                viewport.reframe(doc.page.frame, margin)
                            }

                            else -> {
                                session.review()
                            }
                        }
                    },
                    enabled = active && !viewport.drawing && (result != null || if (crop) doc.cropping else doc.dirty),
                    modifier =
                        Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag(
                            when {
                                result != null -> "image_edit_use_copy"
                                crop -> "image_edit_apply_crop"
                                else -> "image_edit_review"
                            },
                        ),
                ) {
                    Text(
                        stringResource(
                            when {
                                result != null -> R.string.image_edit_use_copy
                                crop -> R.string.image_edit_apply_crop
                                else -> R.string.image_edit_review
                            },
                        ),
                        modifier = Modifier.revealOnChange(crop),
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = maxWidth
        val height = maxHeight
        val scale = LocalDensity.current.fontScale
        val compact = width < 350.dp || scale > 1.18f
        if (height < 410.dp && width >= 600.dp) {
            Row(Modifier.fillMaxSize()) {
                WorkspaceCanvas(Modifier.weight(1f).fillMaxHeight())
                WorkspaceDock(Modifier.width(minOf(380.dp, width * 0.53f)).fillMaxHeight().then(modifier), true)
            }
        } else {
            val desired =
                when {
                    result != null -> 200.dp * scale.coerceAtLeast(1f)
                    compact -> 332.dp * scale.coerceIn(1f, 1.45f)
                    else -> 252.dp
                }
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                WorkspaceCanvas(Modifier.weight(1f).fillMaxWidth())
                val available = maxOf(height * 0.53f, minOf(148.dp, height * 0.75f))
                WorkspaceDock(
                    Modifier
                        .widthIn(max = 620.dp)
                        .fillMaxWidth()
                        .height(minOf(desired, available))
                        .then(modifier),
                    compact,
                )
            }
        }
    }
}
