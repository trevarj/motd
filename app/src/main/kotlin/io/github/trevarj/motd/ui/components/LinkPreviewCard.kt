package io.github.trevarj.motd.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.graphics.toColorInt
import androidx.core.net.toUri
import coil.compose.AsyncImagePainter
import coil.compose.rememberAsyncImagePainter
import coil.imageLoader
import coil.request.ImageRequest
import io.github.trevarj.motd.R
import io.github.trevarj.motd.data.prefs.PaletteColors
import io.github.trevarj.motd.data.prefs.PaletteDocument
import io.github.trevarj.motd.data.repo.LinkPreview
import io.github.trevarj.motd.data.repo.LinkPreviewKind
import io.github.trevarj.motd.data.repo.usefulPreviewText
import io.github.trevarj.motd.ui.chat.isHttpLink
import io.github.trevarj.motd.ui.chat.isVideoUrl
import io.github.trevarj.motd.ui.theme.LocalAdjustPaletteReadability
import io.github.trevarj.motd.ui.theme.LocalLottieMotionEnabled
import io.github.trevarj.motd.ui.theme.LocalMediaCornerStyle
import io.github.trevarj.motd.ui.theme.LocalUseThemeTextColors
import io.github.trevarj.motd.ui.theme.MotdTheme
import io.github.trevarj.motd.ui.theme.cornerRadius
import io.github.trevarj.motd.ui.theme.ensureContrast
import io.github.trevarj.motd.ui.theme.paletteColorScheme
import io.github.trevarj.motd.ui.theme.readableForeground
import io.github.trevarj.motd.ui.theme.readingInk
import io.github.trevarj.motd.ui.theme.revealOnChange
import io.github.trevarj.motd.ui.theme.toRawColorScheme
import kotlinx.coroutines.flow.first
import io.github.trevarj.motd.ui.components.EmojiText as Text
import io.github.trevarj.motd.ui.theme.UiIcon as Icon

internal data class LinkPreviewActions(
    val url: String,
    val onLoadingClick: (() -> Unit)?,
    val visible: () -> Boolean,
    val ready: State<Boolean>,
    val networkAllowed: Boolean,
    val canRequest: Boolean,
)

internal val LocalLinkPreviewActions = staticCompositionLocalOf<LinkPreviewActions?> { null }
internal val LocalLinkPreviewAwaiting = staticCompositionLocalOf { false }
internal val LocalLinkPreviewFailed = staticCompositionLocalOf { false }

internal fun shouldShowLinkPreview(
    preview: LinkPreview?,
    loading: Boolean,
    resolved: Boolean,
    awaiting: Boolean = false,
): Boolean = preview != null || loading || resolved || awaiting

internal sealed interface LinkPreviewRenderState {
    data object Awaiting : LinkPreviewRenderState

    data object Loading : LinkPreviewRenderState

    data class Available(
        val preview: LinkPreview,
    ) : LinkPreviewRenderState

    data object Failed : LinkPreviewRenderState

    data object Unavailable : LinkPreviewRenderState
}

internal enum class LinkPreviewTransitionKey {
    AWAITING,
    LOADING,
    AVAILABLE,
    FAILED,
    UNAVAILABLE,
}

internal fun resolveLinkPreviewRenderState(
    preview: LinkPreview?,
    loading: Boolean,
    awaiting: Boolean = false,
    failed: Boolean = false,
): LinkPreviewRenderState =
    when {
        loading -> LinkPreviewRenderState.Loading
        preview != null -> LinkPreviewRenderState.Available(preview)
        failed -> LinkPreviewRenderState.Failed
        awaiting -> LinkPreviewRenderState.Awaiting
        else -> LinkPreviewRenderState.Unavailable
    }

internal val LinkPreviewRenderState.transitionKey: LinkPreviewTransitionKey
    get() =
        when (this) {
            LinkPreviewRenderState.Awaiting -> LinkPreviewTransitionKey.AWAITING
            LinkPreviewRenderState.Loading -> LinkPreviewTransitionKey.LOADING
            is LinkPreviewRenderState.Available -> LinkPreviewTransitionKey.AVAILABLE
            LinkPreviewRenderState.Failed -> LinkPreviewTransitionKey.FAILED
            LinkPreviewRenderState.Unavailable -> LinkPreviewTransitionKey.UNAVAILABLE
        }

/** A timeline preview keeps its first visible footprint until expanded or scrolled away. */
@Composable
fun LinkPreviewCard(
    preview: LinkPreview?,
    loading: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    networkId: Long? = null,
    awaiting: Boolean = false,
    failed: Boolean = false,
) {
    val actions = LocalLinkPreviewActions.current
    val linksEnabled =
        actions == null ||
            (LocalChatLinksEnabled.current && LocalMessageSelection.current == null && !LocalFoolBodyConcealment.current.concealed)
    val url = actions?.url?.takeIf { linksEnabled && LocalMessageActionsEnabled.current && it.isHttpLink() }
    var showingLinkActions by remember(url) { mutableStateOf(false) }
    val onLongClick = if (url != null) ({ showingLinkActions = true }) else null
    val onShortClick = onClick.takeIf { linksEnabled }
    val renderState =
        resolveLinkPreviewRenderState(
            preview,
            loading,
            awaiting || LocalLinkPreviewAwaiting.current,
            failed || LocalLinkPreviewFailed.current,
        )
    val available = (renderState as? LinkPreviewRenderState.Available)?.preview
    val manual = LocalLinkMediaConsent.current.granted
    val networkAllowed = actions?.networkAllowed ?: (LocalAutomaticRemoteMedia.current || manual)
    val imageUrl = available?.imageUrl?.takeUnless { available.kind == LinkPreviewKind.PALETTE || available.kind == LinkPreviewKind.FILE }
    val rule = LocalChannelAutoLoad.current
    // A thumbnail can have a different host from the page. Loading it must neither
    // authorize a replacement URL nor wake up the page metadata or audio probes.
    val thumbnailGrant =
        if (rule != null && imageUrl != null) {
            key(networkId, actions?.url, imageUrl) { rememberSaveable { mutableStateOf(false) } }
        } else {
            null
        }
    val manualThumbnail = if (rule == null) manual else thumbnailGrant?.value == true
    val canRequest = actions?.canRequest != false && linksEnabled && LocalMessageActionsEnabled.current
    val blockedType = rule != null && imageUrl != null && !(if (isVideoUrl(imageUrl)) rule.videos else rule.images)
    val thumbnailAllowed = if (manualThumbnail && rule != null) canRequest else networkAllowed && !blockedType
    val painter = imageUrl?.let { key(it, networkId) { rememberThumbnail(it, networkId, actions, thumbnailAllowed, manualThumbnail) } }
    val error = (painter as? AsyncImagePainter)?.state as? AsyncImagePainter.State.Error
    val restriction =
        when {
            error == null || rule == null || manualThumbnail || !canRequest -> null
            blockedType -> stringResource(R.string.chat_channel_media_manual)
            !networkAllowed -> stringResource(R.string.chat_remote_media_download)
            else -> remoteMediaFailureReason(error.result.throwable).takeIf { it.channelRestriction }?.label()
        }
    val thumbnail = painter?.takeIf { it !is AsyncImagePainter || it.state is AsyncImagePainter.State.Success }
    val excerpt =
        remember(available, actions?.url) {
            available?.description?.takeIf {
                !it.trim().equals(actions?.url, ignoreCase = true) &&
                    usefulPreviewText(it, available.url, available.url.toUri().host, available.title, available.siteName) != null
            }
        }
    val rich = excerpt != null || thumbnail != null || available?.palette != null
    var expanded by remember(actions?.url, networkId) { mutableStateOf(rich) }
    val full = rich && (actions == null || expanded || (manual && available?.palette != null))
    if (rich && !full && actions != null) {
        LaunchedEffect(actions.visible) {
            snapshotFlow { actions.visible() }.first { !it }
            expanded = true
        }
    }
    val typography = MaterialTheme.typography
    val stripHeight =
        with(LocalDensity.current) {
            maxOf(48.dp, typography.labelSmall.lineHeight.toDp() + typography.bodyMedium.lineHeight.toDp() + 8.dp)
        }
    // A cached row or one promoted offscreen starts settled. Never animate the footprint
    // or retain the old tap target while revealing the newly available content.
    val ready by remember(actions?.ready, actions?.visible) {
        derivedStateOf { actions == null || (actions.ready.value && actions.visible()) }
    }
    val reveal =
        if (actions != null && ready && actions.canRequest && LocalLottieMotionEnabled.current) {
            key(actions.url, networkId) {
                val phase =
                    when {
                        full -> null
                        renderState == LinkPreviewRenderState.Awaiting && networkAllowed -> LinkPreviewTransitionKey.LOADING
                        else -> renderState.transitionKey
                    }
                Modifier.revealOnChange(phase)
            }
        } else {
            Modifier
        }
    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .then(if (full) Modifier else Modifier.height(stripHeight))
                .clip(RoundedCornerShape(LocalMediaCornerStyle.current.cornerRadius(12.dp)))
                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                .then(reveal),
        propagateMinConstraints = true,
    ) {
        when (renderState) {
            LinkPreviewRenderState.Awaiting -> {
                if (actions != null && networkAllowed) {
                    LinkPreviewSkeleton(actions.onLoadingClick, onLongClick, loading = false)
                } else {
                    LinkPreviewAwaiting(onShortClick, onLongClick)
                }
            }

            LinkPreviewRenderState.Loading -> {
                LinkPreviewSkeleton(actions?.onLoadingClick, onLongClick, loading = true)
            }

            is LinkPreviewRenderState.Available -> {
                if (full && renderState.preview.palette != null) {
                    PaletteLinkPreview(renderState.preview.palette, onShortClick, onLongClick)
                } else {
                    LinkPreviewContent(
                        renderState.preview,
                        excerpt,
                        thumbnail,
                        stripHeight.takeUnless { full },
                        onShortClick,
                        onLongClick,
                        onExpand = if (rich && !full && linksEnabled) ({ expanded = true }) else null,
                        restriction = restriction,
                        onLoadThumbnail = if (restriction != null && thumbnailGrant != null) ({ thumbnailGrant.value = true }) else null,
                    )
                }
            }

            LinkPreviewRenderState.Failed -> {
                LinkPreviewStatus(onShortClick, onLongClick, failed = true)
            }

            LinkPreviewRenderState.Unavailable -> {
                LinkPreviewStatus(onShortClick, onLongClick, failed = false)
            }
        }
        val fetchingImage = thumbnailAllowed && (painter as? AsyncImagePainter)?.state is AsyncImagePainter.State.Loading
        if (ready && ((renderState is LinkPreviewRenderState.Loading && actions?.networkAllowed != false) || fetchingImage)) {
            if (LocalLottieMotionEnabled.current) {
                LoadingGlint(Modifier.matchParentSize())
            } else if (fetchingImage) {
                Box(Modifier.matchParentSize(), contentAlignment = Alignment.BottomStart) {
                    Spacer(Modifier.fillMaxWidth().height(2.dp).background(MaterialTheme.colorScheme.primary))
                }
            }
        }
    }
    if (url != null && showingLinkActions) LinkActionsSheet(listOf(url), onDismiss = { showingLinkActions = false })
}

@Composable
private fun rememberThumbnail(
    imageUrl: String,
    networkId: Long?,
    actions: LinkPreviewActions?,
    networkAllowed: Boolean,
    manual: Boolean,
): Painter? {
    val context = LocalContext.current
    val pixels = with(LocalDensity.current) { 56.dp.roundToPx() }
    val automatic = if (networkAllowed && !manual) rememberAutomaticMediaRequest(imageUrl, networkId, LocalChannelAutoLoad.current) else null
    val request =
        remember(context, imageUrl, networkId, networkAllowed, pixels, automatic) {
            ImageRequest
                .Builder(context)
                .routedRemoteMediaData(imageUrl, networkId, networkAllowed, automatic = automatic)
                .size(pixels)
                .build()
        }
    val cached =
        remember(request) {
            request.memoryCacheKey
                ?.let { context.imageLoader.memoryCache?.get(it) }
                ?.bitmap
                ?.let { BitmapPainter(it.asImageBitmap()) }
        }
    if (cached != null) return cached
    if (actions != null) {
        var admitted by remember(request) { mutableStateOf(false) }
        LaunchedEffect(request, actions.ready, actions.visible) {
            snapshotFlow { actions.ready.value && actions.visible() }.first { it }
            admitted = true
        }
        if (!admitted) return null
    }
    return rememberAsyncImagePainter(request, contentScale = ContentScale.Crop)
}

@Composable
private fun LoadingGlint(modifier: Modifier) {
    val progress =
        rememberInfiniteTransition(label = "link_preview").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(durationMillis = 2200, easing = LinearEasing)),
            label = "link_preview_glint",
        )
    val ink = MaterialTheme.colorScheme.onSurface
    Spacer(
        modifier
            .testTag("link_preview_glint")
            .graphicsLayer()
            .drawWithCache {
                val band = Size(minOf(size.width, 80.dp.toPx()), size.height)
                val brush = Brush.horizontalGradient(listOf(Color.Transparent, ink.copy(alpha = 0.09f), Color.Transparent), endX = band.width)
                onDrawBehind {
                    val phase = if (layoutDirection == LayoutDirection.Ltr) progress.value else 1f - progress.value
                    translate(left = phase * (size.width + band.width) - band.width) {
                        drawRect(brush, size = band)
                    }
                }
            },
    )
}

@Composable
private fun Modifier.linkPreviewClicks(
    onClick: (() -> Unit)?,
    onLongClick: (() -> Unit)?,
    onClickLabel: String? = null,
): Modifier =
    when {
        onClick == null -> {
            this
        }

        onLongClick == null -> {
            clickable(onClickLabel = onClickLabel, onClick = onClick)
        }

        else -> {
            combinedClickable(
                onClickLabel = onClickLabel,
                onClick = onClick,
                onLongClickLabel = stringResource(R.string.chat_link_actions),
                onLongClick = onLongClick,
            )
        }
    }

@Composable
private fun LinkPreviewContent(
    preview: LinkPreview,
    excerpt: String?,
    thumbnail: Painter?,
    stripHeight: Dp?,
    onClick: (() -> Unit)?,
    onLongClick: (() -> Unit)?,
    onExpand: (() -> Unit)?,
    restriction: String?,
    onLoadThumbnail: (() -> Unit)?,
) {
    val scheme = MaterialTheme.colorScheme
    val fill = scheme.surfaceContainerHighest.compositeOver(scheme.background)
    val ink = if (LocalAdjustPaletteReadability.current) ensureContrast(readingInk(scheme), listOf(fill), MESSAGE_TEXT_CONTRAST) else readingInk(scheme)
    val full = stripHeight == null
    val title =
        remember(preview) {
            preview.palette?.name ?: preview.title?.takeIf { it.isNotBlank() }
                ?: if (preview.kind == LinkPreviewKind.FILE || preview.kind == LinkPreviewKind.TEXT) {
                    preview.url
                } else {
                    val uri = preview.url.toUri()
                    uri.lastPathSegment ?: uri.host ?: preview.siteName.orEmpty()
                }
        }
    val reserveLines = full && preview.imageUrl != null && excerpt != null
    Row(
        modifier = Modifier.fillMaxWidth().testTag(if (full) "link_preview_full" else "link_preview_strip"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier =
                Modifier
                    .weight(1f)
                    .then(if (stripHeight == null) Modifier.heightIn(min = LINK_PREVIEW_MIN_HEIGHT) else Modifier.height(stripHeight))
                    .linkPreviewClicks(onClick, onLongClick, onClickLabel = if (preview.isDirectVideo) stringResource(R.string.chat_video_play) else null)
                    .padding(horizontal = if (full) 8.dp else 10.dp, vertical = if (full) 8.dp else 0.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LinkPreviewLeading(preview.kind, thumbnail, if (full) 56.dp else 32.dp)
            Column {
                (restriction ?: preview.siteName?.takeUnless { it.isBlank() || it.equals(title, ignoreCase = true) })?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.readableForeground(scheme.primary, background = fill),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = ink,
                    maxLines = if (full && !reserveLines) 2 else 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (full && excerpt != null) {
                    val lines =
                        when (preview.kind) {
                            LinkPreviewKind.TEXT -> 4
                            LinkPreviewKind.WIKIPEDIA -> 3
                            else -> 2
                        }
                    Text(
                        text = excerpt,
                        style = MaterialTheme.typography.bodySmall,
                        color = ink,
                        fontFamily = if (preview.kind == LinkPreviewKind.TEXT) FontFamily.Monospace else FontFamily.Default,
                        minLines = if (reserveLines) lines else 1,
                        maxLines = lines,
                        overflow = TextOverflow.Ellipsis,
                        modifier =
                            when (preview.kind) {
                                LinkPreviewKind.TEXT -> Modifier.testTag("link_preview_text_body")
                                LinkPreviewKind.WIKIPEDIA -> Modifier.testTag("link_preview_wikipedia_body")
                                else -> Modifier
                            },
                    )
                }
            }
        }
        if (restriction != null && onLoadThumbnail != null) {
            IconButton(
                onClick = onLoadThumbnail,
                modifier = Modifier.size(48.dp).testTag("link_preview_load_thumbnail").semantics { stateDescription = restriction },
            ) {
                Icon(Icons.Outlined.Download, contentDescription = stringResource(R.string.chat_channel_media_load), tint = scheme.onSurfaceVariant)
            }
        }
        if (onExpand != null) {
            IconButton(onClick = onExpand, modifier = Modifier.size(48.dp).testTag("link_preview_expand")) {
                Icon(Icons.Filled.KeyboardArrowDown, contentDescription = stringResource(R.string.chat_link_preview_expand), tint = scheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun PaletteLinkPreview(
    palette: PaletteDocument,
    onClick: (() -> Unit)?,
    onLongClick: (() -> Unit)?,
) {
    val scheme = MaterialTheme.colorScheme
    val ink = if (LocalAdjustPaletteReadability.current) ensureContrast(readingInk(scheme), listOf(scheme.surfaceContainerHighest.compositeOver(scheme.background)), MESSAGE_TEXT_CONTRAST) else readingInk(scheme)
    val action = stringResource(R.string.palette_preview_action)
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(min = LINK_PREVIEW_MIN_HEIGHT)
            .testTag("link_preview_palette")
            .semantics { contentDescription = action }
            .linkPreviewClicks(onClick, onLongClick, action)
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(palette.name, color = ink, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            palette.light?.let { PaletteLinkSample(it, stringResource(R.string.palette_mode_light), "light", Modifier.weight(1f)) }
            palette.dark?.let { PaletteLinkSample(it, stringResource(R.string.palette_mode_dark), "dark", Modifier.weight(1f)) }
        }
        Text(action, color = ink, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun PaletteLinkSample(
    colors: PaletteColors,
    label: String,
    mode: String,
    modifier: Modifier,
) {
    val adjustReadability = LocalAdjustPaletteReadability.current
    val useThemeTextColors = LocalUseThemeTextColors.current
    val scheme =
        remember(colors, mode, adjustReadability, useThemeTextColors) {
            paletteColorScheme(colors.toRawColorScheme(mode == "dark"), mode == "dark", useThemeTextColors, adjustReadability)
        }
    val background = scheme.background
    val surface = scheme.surface
    val ink = scheme.onSurface
    val swatches =
        remember(colors) {
            listOf("primary" to colors.primary, "secondary" to colors.secondary, "tertiary" to colors.tertiary, "onSurface" to colors.onSurface)
        }
    Column(
        modifier
            .clip(RoundedCornerShape(6.dp))
            .background(background)
            .padding(6.dp)
            .testTag("link_preview_palette_$mode"),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(label, color = ink, style = MaterialTheme.typography.labelMedium)
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(4.dp))
                .background(surface)
                .padding(6.dp),
        ) {
            Text("motd", color = ink, style = MaterialTheme.typography.labelSmall, maxLines = 1)
            Text("Hello!", color = ink, style = MaterialTheme.typography.bodySmall, maxLines = 1)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            swatches.forEach { (role, hex) ->
                val color = remember(hex) { Color(hex.toColorInt()) }
                Box(
                    Modifier
                        .weight(1f)
                        .height(14.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(color)
                        .semantics { contentDescription = "$label $role $hex" },
                )
            }
        }
    }
}

@Composable
private fun LinkPreviewLeading(
    kind: LinkPreviewKind,
    thumbnail: Painter?,
    size: Dp,
) {
    val video = kind == LinkPreviewKind.VIDEO
    if (thumbnail == null && !video && kind != LinkPreviewKind.FILE) return
    val scheme = MaterialTheme.colorScheme
    val tag =
        when {
            video -> "link_preview_video_thumbnail"
            kind == LinkPreviewKind.FILE -> "link_preview_file"
            else -> "link_preview_thumbnail"
        }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(size).clip(RoundedCornerShape(LocalMediaCornerStyle.current.cornerRadius(8.dp))).testTag(tag),
    ) {
        if (thumbnail != null) {
            Image(painter = thumbnail, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        if (video || kind == LinkPreviewKind.FILE) {
            Icon(
                imageVector = if (video) Icons.Filled.PlayCircle else Icons.AutoMirrored.Outlined.InsertDriveFile,
                contentDescription = null,
                tint = if (thumbnail == null) scheme.onSurfaceVariant else scheme.onSurface,
                modifier = if (thumbnail == null) Modifier.fillMaxSize() else Modifier.background(scheme.surface.copy(alpha = 0.56f)),
            )
        }
    }
    Spacer(Modifier.width(10.dp))
}

@Composable
private fun LinkPreviewAwaiting(
    onClick: (() -> Unit)?,
    onLongClick: (() -> Unit)?,
) {
    val description = stringResource(R.string.chat_link_preview_download)
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .linkPreviewClicks(onClick, onLongClick, description)
                .semantics { contentDescription = description }
                .testTag("link_preview_awaiting")
                .padding(8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Outlined.Download, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun LinkPreviewSkeleton(
    onClick: (() -> Unit)?,
    onHold: (() -> Unit)?,
    loading: Boolean,
) {
    val description = stringResource(R.string.chat_link_preview_loading)
    val holdModifier =
        if (onHold != null) {
            val label = stringResource(R.string.chat_link_actions)
            val haptic = LocalHapticFeedback.current
            Modifier
                .semantics {
                    onLongClick(label) {
                        onHold()
                        true
                    }
                }.pointerInput(onClick, onHold, haptic) {
                    detectTapGestures(
                        onTap = { onClick?.invoke() },
                        onLongPress = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onHold()
                        },
                    )
                }
        } else {
            Modifier
        }
    val block = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.18f)
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .then(if (loading) Modifier.semantics { contentDescription = description }.testTag("link_preview_loading") else Modifier.testTag("link_preview_pending"))
                .then(holdModifier)
                .padding(horizontal = 10.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Spacer(
            Modifier
                .size(112.dp, 7.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(block),
        )
        Spacer(Modifier.height(6.dp))
        Spacer(
            Modifier
                .size(184.dp, 9.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(block),
        )
    }
}

@Composable
private fun LinkPreviewStatus(
    onClick: (() -> Unit)?,
    onLongClick: (() -> Unit)?,
    failed: Boolean,
) {
    val description = stringResource(if (failed) R.string.chat_link_preview_failed else R.string.chat_link_preview_unavailable)
    val ink = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .linkPreviewClicks(onClick, onLongClick, description)
                .semantics { contentDescription = description }
                .testTag(if (failed) "link_preview_failed" else "link_preview_unavailable")
                .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.Link, contentDescription = null, tint = ink, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(10.dp))
        Text(description, color = ink, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

private val LINK_PREVIEW_MIN_HEIGHT = 72.dp

@Preview
@Composable
private fun LinkPreviewCardPreview() {
    MotdTheme {
        LinkPreviewCard(
            preview =
                LinkPreview(
                    url = "https://example.com/article",
                    title = "A great article about Kotlin coroutines",
                    description = "Everything you need to know about structured concurrency.",
                    imageUrl = null,
                    siteName = "example.com",
                ),
            loading = false,
            onClick = {},
        )
    }
}

@Preview
@Composable
private fun LinkPreviewSkeletonPreview() {
    MotdTheme {
        LinkPreviewCard(preview = null, loading = true, onClick = {})
    }
}
