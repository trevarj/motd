package io.github.trevarj.motd.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.request.videoFrameMillis
import io.github.trevarj.motd.R
import io.github.trevarj.motd.ui.chat.isVideoUrl
import io.github.trevarj.motd.ui.theme.revealOnChange
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.URI
import io.github.trevarj.motd.ui.components.EmojiText as Text
import io.github.trevarj.motd.ui.theme.UiIcon as Icon

internal enum class RemoteMediaLoadState {
    AWAITING,
    LOADING,
    LOADED,
    FAILED,
}

internal fun mediaOriginLabel(url: String): String? {
    // Reject malformed authorities rather than letting HttpUrl repair them for display.
    if (runCatching { URI(url).rawAuthority }.getOrNull().isNullOrEmpty()) return null
    val parsed = url.toHttpUrlOrNull() ?: return null
    val host = if (':' in parsed.host) "[${parsed.host}]" else parsed.host
    val defaultPort = if (parsed.scheme == "https") 443 else 80
    return if (parsed.port == defaultPort) host else "$host:${parsed.port}"
}

@Composable
internal fun MediaOriginCaption(
    url: String,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    val origin = remember(url) { mediaOriginLabel(url) } ?: return
    val linksEnabled =
        LocalChatLinksEnabled.current && LocalMessageSelection.current == null && !LocalFoolBodyConcealment.current.concealed
    val captionModifier = modifier.padding(top = 4.dp).testTag("media_origin_caption")
    if (!linksEnabled) {
        Text(origin, captionModifier, color = color, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
        return
    }
    val caption =
        remember(url, origin, color) {
            buildAnnotatedString {
                withLink(LinkAnnotation.Url(url, styles = TextLinkStyles(SpanStyle(color = color, textDecoration = TextDecoration.None)))) {
                    append(origin)
                }
            }
        }
    FoolBodyText(
        text = caption,
        modifier = captionModifier,
        style = MaterialTheme.typography.bodySmall,
        color = color,
        maxLines = 1,
        overflow = TextOverflow.MiddleEllipsis,
        concealment = FoolBodyConcealment(),
    )
}

/** Inline media shared by every chat density, with cache-only first load when auto-load is off. */
@Composable
internal fun InlineMediaPreview(
    url: String,
    networkId: Long?,
    modifier: Modifier,
    onOpenMedia: (url: String, isVideo: Boolean) -> Unit,
    onLongPress: () -> Unit,
    sourceModifier: Modifier = Modifier,
    originColor: Color? = null,
) {
    Column(sourceModifier) {
        if (isVideoUrl(url)) {
            InlineVideoPreview(url, networkId, LocalAutomaticRemoteMedia.current, modifier, { onOpenMedia(url, true) }, onLongPress, originColor)
        } else {
            val load = rememberInlineImageLoad(url, networkId)
            InlineImagePreview(url, networkId, modifier, { onOpenMedia(url, false) }, onLongPress, load)
            if (!load.compact && originColor != null) MediaOriginCaption(url, color = originColor)
        }
    }
}

internal class InlineImageLoad(
    private val consent: MutableState<Boolean>,
) {
    var state by mutableStateOf(RemoteMediaLoadState.AWAITING)
        private set
    var attempt by mutableIntStateOf(0)
        private set
    var retrying by mutableStateOf(false)
        private set
    var failure by mutableStateOf<RemoteMediaFailureReason?>(null)
        private set

    val networkConsent: Boolean get() = consent.value
    val compact: Boolean get() = retrying || state == RemoteMediaLoadState.FAILED

    fun allowNetwork() {
        consent.value = true
        if (failure?.channelRestriction == true) {
            failure = null
            state = RemoteMediaLoadState.LOADING
        }
    }

    fun retry() {
        allowNetwork()
        retrying = true
        state = RemoteMediaLoadState.LOADING
        attempt++
    }

    fun update(
        next: RemoteMediaLoadState,
        reason: RemoteMediaFailureReason?,
    ) {
        state = next
        failure = reason
        if (next != RemoteMediaLoadState.LOADING) retrying = false
    }
}

@Composable
internal fun rememberInlineImageLoad(
    url: String,
    networkId: Long?,
): InlineImageLoad {
    val consent = rememberSaveable(url, networkId) { mutableStateOf(false) }
    return remember(consent, LocalChannelAutoLoad.current) { InlineImageLoad(consent) }
}

@Composable
internal fun InlineImagePreview(
    url: String,
    networkId: Long?,
    modifier: Modifier,
    onImageClick: () -> Unit,
    onLongPress: () -> Unit,
    load: InlineImageLoad,
    photoDescription: String? = null,
) {
    val networkAllowed = LocalAutomaticRemoteMedia.current || load.networkConsent
    // Consent survives recycling; only a request made in this composition gets a reveal.
    val alreadyGranted = remember(load) { load.networkConsent }
    val reveal =
        if (load.networkConsent && (!alreadyGranted || load.attempt > 0) && mediaMotionEnabled()) {
            key(load) { Modifier.revealOnChange(load.state == RemoteMediaLoadState.LOADED) }
        } else {
            Modifier
        }
    if (load.compact) {
        Box(modifier = if (photoDescription != null) modifier else Modifier) {
            val restriction = load.failure?.takeIf { it.channelRestriction }
            if (restriction != null) {
                ChannelMediaSourceCard(
                    url = url,
                    title = restriction.label(),
                    icon = Icons.Outlined.Image,
                    modifier = Modifier.testTag("inline_media_restricted"),
                    onLongPress = onLongPress,
                    onLoad = load::allowNetwork,
                )
                return@Box
            }
            RemoteMediaSourceCard(
                url = url,
                icon = Icons.Outlined.Image,
                modifier = Modifier.testTag(if (load.retrying) "inline_media_retrying" else "inline_media_failed"),
                loading = load.retrying,
                reason = load.failure?.label(),
                onLongPress = onLongPress,
                onRetry = load::retry,
            )
            if (load.retrying) {
                RemoteMediaImage(
                    url = url,
                    networkId = networkId,
                    videoFrame = false,
                    networkAllowed = networkAllowed,
                    manual = true,
                    retry = load.attempt,
                    state = load.state,
                    onState = load::update,
                    modifier = Modifier.matchParentSize().alpha(0f),
                    thumbnail = true,
                    showStatus = false,
                )
            }
        }
        return
    }

    RemoteMediaImage(
        url = url,
        networkId = networkId,
        videoFrame = false,
        networkAllowed = networkAllowed,
        manual = load.networkConsent,
        retry = load.attempt,
        state = load.state,
        onState = load::update,
        thumbnail = photoDescription != null,
        modifier =
            modifier.then(reveal).remoteMediaClicks(
                state = load.state,
                loadedLabel = stringResource(R.string.chat_image_open),
                onLoaded = onImageClick,
                requestNetwork = load::allowNetwork,
                onLongPress = onLongPress,
                description = photoDescription,
            ),
    )
}

@Composable
private fun InlineVideoPreview(
    url: String,
    networkId: Long?,
    networkAllowed: Boolean,
    modifier: Modifier,
    onVideoClick: () -> Unit,
    onLongPress: () -> Unit,
    originColor: Color?,
) {
    val rule = LocalChannelAutoLoad.current
    var state by remember(url, networkId, rule) { mutableStateOf(RemoteMediaLoadState.AWAITING) }
    var restriction by remember(url, networkId, rule) { mutableStateOf<RemoteMediaFailureReason?>(null) }
    if (state == RemoteMediaLoadState.FAILED) {
        RemoteVideoSourceCard(
            url = url,
            modifier = Modifier.testTag("inline_video_preview"),
            onLongPress = onLongPress,
            onPlay = onVideoClick,
            restriction = restriction?.label(),
        )
        return
    }

    val playLabel = stringResource(R.string.chat_video_play)
    Box(
        contentAlignment = Alignment.Center,
        modifier =
            modifier
                .testTag("inline_video_preview")
                .combinedClickable(
                    onClick = onVideoClick,
                    onClickLabel = playLabel,
                    onLongClick = onLongPress,
                ).semantics { contentDescription = playLabel },
    ) {
        RemoteMediaImage(
            url = url,
            networkId = networkId,
            videoFrame = true,
            networkAllowed = networkAllowed,
            manual = false,
            retry = 0,
            state = state,
            onState = { next, failure ->
                state = next
                restriction = failure?.takeIf { it.channelRestriction }
            },
            modifier = Modifier.fillMaxSize(),
        )
        Icon(
            imageVector = Icons.Filled.PlayCircle,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.background(MaterialTheme.colorScheme.surface.copy(alpha = 0.56f)),
        )
    }
    if (originColor != null) MediaOriginCaption(url, color = originColor)
}

@Composable
private fun RemoteMediaImage(
    url: String,
    networkId: Long?,
    videoFrame: Boolean,
    networkAllowed: Boolean,
    manual: Boolean,
    retry: Int,
    state: RemoteMediaLoadState,
    onState: (RemoteMediaLoadState, RemoteMediaFailureReason?) -> Unit,
    modifier: Modifier,
    thumbnail: Boolean = false,
    showStatus: Boolean = true,
) {
    val context = LocalContext.current
    val rule = if (manual) null else LocalChannelAutoLoad.current
    val typeBlocked = if (videoFrame) rule?.videos == false else rule?.images == false
    val canFetch = networkAllowed && !typeBlocked
    val automatic = if (canFetch && !manual) rememberAutomaticMediaRequest(url, networkId, rule) else null
    val request =
        remember(context, url, networkId, videoFrame, canFetch, typeBlocked, retry, automatic) {
            ImageRequest
                .Builder(context)
                .routedRemoteMediaData(url, networkId, canFetch, retry, automatic)
                .apply {
                    if (videoFrame) videoFrameMillis(0)
                    if (typeBlocked) setParameter("channel-type-blocked", true, memoryCacheKey = null)
                }.build()
        }
    val stateTag = if (showStatus) Modifier.testTag("inline_media_${state.name.lowercase()}") else Modifier
    Box(modifier = if (thumbnail) modifier else modifier.then(stateTag), contentAlignment = Alignment.Center) {
        AsyncImage(
            model = request,
            contentDescription = null,
            contentScale = if (thumbnail || videoFrame) ContentScale.Crop else ContentScale.FillWidth,
            onLoading = {
                onState(
                    if (canFetch) {
                        RemoteMediaLoadState.LOADING
                    } else {
                        RemoteMediaLoadState.AWAITING
                    },
                    null,
                )
            },
            onSuccess = { onState(RemoteMediaLoadState.LOADED, null) },
            onError = {
                when {
                    canFetch -> onState(RemoteMediaLoadState.FAILED, remoteMediaFailureReason(it.result.throwable))
                    typeBlocked -> onState(RemoteMediaLoadState.FAILED, RemoteMediaFailureReason(R.string.chat_channel_media_manual))
                    else -> onState(RemoteMediaLoadState.AWAITING, null)
                }
            },
            modifier = Modifier.fillMaxSize().then(if (thumbnail) stateTag else Modifier),
        )
        if (videoFrame || !showStatus) return@Box
        when (state) {
            RemoteMediaLoadState.AWAITING -> {
                Icon(
                    imageVector = Icons.Outlined.Download,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier =
                        Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.86f))
                            .padding(8.dp),
                )
            }

            RemoteMediaLoadState.LOADING -> {
                val progress = Modifier.testTag("inline_media_progress")
                MediaLoadProgress(if (thumbnail) progress.size(24.dp) else progress)
            }

            RemoteMediaLoadState.FAILED, RemoteMediaLoadState.LOADED -> {}
        }
    }
}

@Composable
private fun Modifier.remoteMediaClicks(
    state: RemoteMediaLoadState,
    loadedLabel: String,
    onLoaded: () -> Unit,
    requestNetwork: () -> Unit,
    onLongPress: () -> Unit,
    description: String? = null,
): Modifier {
    val clickLabel =
        when (state) {
            RemoteMediaLoadState.AWAITING -> stringResource(R.string.chat_remote_media_download)
            RemoteMediaLoadState.LOADING -> stringResource(R.string.chat_remote_media_loading)
            RemoteMediaLoadState.LOADED -> loadedLabel
            RemoteMediaLoadState.FAILED -> stringResource(R.string.chat_remote_media_retry)
        }
    val click =
        when (state) {
            RemoteMediaLoadState.AWAITING -> requestNetwork
            RemoteMediaLoadState.LOADING, RemoteMediaLoadState.FAILED -> ({})
            RemoteMediaLoadState.LOADED -> onLoaded
        }
    return combinedClickable(
        enabled = state != RemoteMediaLoadState.LOADING,
        onClick = click,
        onClickLabel = clickLabel,
        onLongClick = onLongPress,
    ).semantics {
        contentDescription = description ?: clickLabel
        if (description != null && state == RemoteMediaLoadState.LOADING) stateDescription = clickLabel
    }
}
