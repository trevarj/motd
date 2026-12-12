package io.github.trevarj.motd.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
) {
    if (isVideoUrl(url)) {
        InlineVideoPreview(url, networkId, LocalAutomaticRemoteMedia.current, modifier, { onOpenMedia(url, true) }, onLongPress)
    } else {
        InlineImagePreview(url, networkId, modifier, { onOpenMedia(url, false) }, onLongPress)
    }
}

@Composable
internal fun InlineImagePreview(
    url: String,
    networkId: Long?,
    modifier: Modifier,
    onImageClick: () -> Unit,
    onLongPress: () -> Unit,
    photoDescription: String? = null,
) {
    var consent by rememberSaveable(url, networkId) { mutableStateOf(false) }
    val networkAllowed = LocalAutomaticRemoteMedia.current || consent
    var state by remember(url, networkId) { mutableStateOf(RemoteMediaLoadState.AWAITING) }
    var retry by rememberSaveable(url, networkId) { mutableIntStateOf(0) }
    RemoteMediaImage(
        url = url,
        networkId = networkId,
        videoFrame = false,
        networkAllowed = networkAllowed,
        retry = retry,
        state = state,
        onState = { state = it },
        thumbnail = photoDescription != null,
        modifier =
            modifier.remoteMediaClicks(
                state = state,
                loadedLabel = stringResource(R.string.chat_image_open),
                onLoaded = onImageClick,
                requestNetwork = { consent = true },
                retry = { retry++ },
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
) {
    var state by remember(url, networkId) { mutableStateOf(RemoteMediaLoadState.AWAITING) }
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
            retry = 0,
            state = state,
            onState = { state = it },
            modifier = Modifier.fillMaxSize(),
        )
        Icon(
            imageVector = Icons.Filled.PlayCircle,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.background(MaterialTheme.colorScheme.surface.copy(alpha = 0.56f)),
        )
    }
}

@Composable
private fun RemoteMediaImage(
    url: String,
    networkId: Long?,
    videoFrame: Boolean,
    networkAllowed: Boolean,
    retry: Int,
    state: RemoteMediaLoadState,
    onState: (RemoteMediaLoadState) -> Unit,
    modifier: Modifier,
    thumbnail: Boolean = false,
) {
    val context = LocalContext.current
    val request =
        remember(context, url, networkId, videoFrame, networkAllowed, retry) {
            ImageRequest
                .Builder(context)
                .routedRemoteMediaData(url, networkId, networkAllowed, retry)
                .apply {
                    if (videoFrame) videoFrameMillis(0)
                }.build()
        }
    val stateTag = Modifier.testTag("inline_media_${state.name.lowercase()}")
    Box(modifier = if (thumbnail) modifier else modifier.then(stateTag), contentAlignment = Alignment.Center) {
        AsyncImage(
            model = request,
            contentDescription = null,
            contentScale = if (thumbnail || videoFrame) ContentScale.Crop else ContentScale.FillWidth,
            onLoading = {
                onState(
                    if (networkAllowed) {
                        RemoteMediaLoadState.LOADING
                    } else {
                        RemoteMediaLoadState.AWAITING
                    },
                )
            },
            onSuccess = { onState(RemoteMediaLoadState.LOADED) },
            onError = {
                onState(
                    if (networkAllowed) {
                        RemoteMediaLoadState.FAILED
                    } else {
                        RemoteMediaLoadState.AWAITING
                    },
                )
            },
            modifier = Modifier.fillMaxSize().then(if (thumbnail) stateTag else Modifier),
        )
        if (videoFrame) return@Box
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
                CircularProgressIndicator(if (thumbnail) progress.size(24.dp) else progress)
            }

            RemoteMediaLoadState.FAILED -> {
                if (thumbnail) {
                    Icon(Icons.Filled.Refresh, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface)
                } else {
                    MediaStatus(stringResource(R.string.chat_remote_media_failed))
                }
            }

            RemoteMediaLoadState.LOADED -> {}
        }
    }
}

@Composable
private fun MediaStatus(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurface,
        modifier =
            Modifier
                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.86f))
                .padding(8.dp),
    )
}

@Composable
private fun Modifier.remoteMediaClicks(
    state: RemoteMediaLoadState,
    loadedLabel: String,
    onLoaded: () -> Unit,
    requestNetwork: () -> Unit,
    retry: () -> Unit,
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
            RemoteMediaLoadState.LOADING -> ({})
            RemoteMediaLoadState.LOADED -> onLoaded
            RemoteMediaLoadState.FAILED -> retry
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
