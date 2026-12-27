package io.github.trevarj.motd.search

import io.github.trevarj.motd.data.db.SearchContentCandidate
import io.github.trevarj.motd.data.visibility.MessageVisibilityPolicy
import io.github.trevarj.motd.ui.chat.GalleryKind
import io.github.trevarj.motd.ui.chat.allowsConversationLink
import io.github.trevarj.motd.ui.chat.conversationBodyLinks
import io.github.trevarj.motd.ui.chat.conversationLinkBody
import io.github.trevarj.motd.ui.chat.galleryKind
import io.github.trevarj.motd.ui.chat.isImageUrl
import io.github.trevarj.motd.ui.chat.isVideoUrl
import io.github.trevarj.motd.ui.chat.messageUrls
import java.net.URI
import java.net.URISyntaxException

enum class SearchContentKind { IMAGES, FILES, LINKS, VIDEO, AUDIO, VOICE }

/** A result is a message, not one row per URL. Only direct images need a cache lookup key. */
data class SearchContentMatch(
    val title: String?,
    val caption: String? = null,
    val durationMs: Long? = null,
    val imageUrl: String? = null,
)

/** Use the gallery's local evidence, never MIME probes, link crawls or ephemeral preview metadata. */
internal fun SearchContentCandidate.matchContent(
    kind: SearchContentKind,
    policy: MessageVisibilityPolicy,
): SearchContentMatch? {
    val row = hit.message
    if (!policy.allowsConversationLink(row)) return null
    if (displayFilename != null) return SearchContentMatch(displayFilename)
    val body = row.conversationLinkBody()
    val urls = conversationBodyLinks(body)
    if (urls.isEmpty()) return null
    // The optional client tag isn't part of retained events. The validated voice fallback also
    // works through bouncers and on servers that strip message tags. An unmarked Ogg is audio.
    val audio = if (row.text.contains("[voice", ignoreCase = true)) messageUrls(row.text).audio else emptyList()
    for (url in urls) {
        val voice = audio.firstOrNull { it.voice && it.displayUrl == url }
        val actual =
            when (galleryKind(url, voice != null, preview = null)) {
                GalleryKind.FILES -> {
                    SearchContentKind.FILES
                }

                GalleryKind.LINKS -> {
                    SearchContentKind.LINKS
                }

                GalleryKind.MEDIA -> {
                    when {
                        voice != null -> SearchContentKind.VOICE
                        isImageUrl(url) -> SearchContentKind.IMAGES
                        isVideoUrl(url) -> SearchContentKind.VIDEO
                        else -> SearchContentKind.AUDIO
                    }
                }
            }
        if (actual != kind) continue
        val uri =
            try {
                URI(url)
            } catch (_: URISyntaxException) {
                null
            }
        // Never put credentials, signed query parameters, invitation paths or voice keys in
        // the title, caption or accessibility tree. An opaque link uses just the host.
        val title =
            when (kind) {
                SearchContentKind.VOICE -> null
                SearchContentKind.LINKS -> uri?.host
                else -> uri?.path?.substringAfterLast('/')?.takeIf(String::isNotBlank) ?: uri?.host
            }
        val prefix = row.text.substringBefore("://", "")
        val boundary = prefix.indexOfLast(Char::isWhitespace)
        val marker = prefix.indexOf("[voice", ignoreCase = true)
        val end = if (marker >= 0) marker else boundary
        val caption = if (end > 0) prefix.substring(0, end).trim().ifBlank { null } else null
        return SearchContentMatch(title, caption, voice?.durationMs, url.takeIf { kind == SearchContentKind.IMAGES })
    }
    return null
}
