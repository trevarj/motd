package io.github.trevarj.motd.ui.chat

import androidx.compose.runtime.staticCompositionLocalOf
import io.github.trevarj.motd.call.CALL_LINK_PREFIX
import io.github.trevarj.motd.call.CallLink
import io.github.trevarj.motd.call.CallProvider
import io.github.trevarj.motd.data.repo.LinkPreview

internal data class CallCardOptions(
    val enabled: Boolean = false,
    val providerBases: Map<CallProvider, String> = emptyMap(),
)

internal val LocalCallCardOptions = staticCompositionLocalOf { CallCardOptions() }

internal fun MessageUrls.metadataPreviewUrl(callLinks: Map<String, CallLink>): String? = linkUrl?.takeUnless { it in callLinks }

internal fun MessageUrls.callPreview(
    callLinks: Map<String, CallLink>,
    enabled: Boolean,
): CallLink? = if (enabled) linkUrl?.let(callLinks::get) else null

internal fun CallLink.replacesBody(text: String): Boolean {
    val body = text.trim()
    return body == url ||
        (
            body.length == CALL_LINK_PREFIX.length + url.length &&
                body.startsWith(CALL_LINK_PREFIX) && body.regionMatches(CALL_LINK_PREFIX.length, url, 0, url.length)
        )
}

/** Pure request/render policy shared by every timeline density. */
internal fun MessageUrls.gated(
    showImages: Boolean,
    showLinkPreviews: Boolean,
): MessageUrls =
    MessageUrls(
        mediaUrls = if (showImages) mediaUrls else emptyList(),
        linkUrl = linkUrl.takeIf { showLinkPreviews },
        audio = audio,
        albumUrls = if (showImages) albumUrls else emptyList(),
    )

/** Link-card text remains visible when only thumbnail loading is disabled. */
internal fun LinkPreview.withImageGate(showImages: Boolean): LinkPreview = if (showImages) this else copy(imageUrl = null)
