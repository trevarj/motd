package io.github.trevarj.motd.ui.chat

import io.github.trevarj.motd.audio.AudioAttachment
import io.github.trevarj.motd.audio.isImmediateAudioUrl
import io.github.trevarj.motd.audio.parseAudioAttachments
import io.github.trevarj.motd.data.repo.LinkPreview
import io.github.trevarj.motd.data.repo.LinkPreviewKind
import io.github.trevarj.motd.irc.format.containsIrcFormatting
import io.github.trevarj.motd.irc.format.plainIrcText
import java.net.URI
import java.net.URISyntaxException
import java.util.LinkedHashMap

private val URI_TOKEN = Regex("""(?<![A-Za-z0-9+._-])[.+-]*([A-Za-z0-9_][A-Za-z0-9+._-]*:[^\s<>]+)""")
private val TELEGRAM_RESOLVE = Regex("""//resolve\?domain=[A-Za-z][A-Za-z0-9_]{0,31}(?:&profile|&post=([0-9]+))?""")

private val IMAGE_EXT = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif")
private val VIDEO_EXT = setOf("mp4", "webm", "m4v", "mov")

/** Ordered inline-media URLs, first previewable link, and audio links. */
data class MessageUrls(
    val mediaUrls: List<String>,
    val linkUrl: String?,
    val audio: List<AudioAttachment> = emptyList(),
) {
    companion object {
        val Empty = MessageUrls(mediaUrls = emptyList(), linkUrl = null, audio = emptyList())
    }
}

/**
 * Bounded process-lifetime parse cache. Lazy rows are routinely disposed and recreated while
 * scrolling or switching buffers, so retaining both positive and empty parses avoids repeating the
 * regex/code-segment walk before already-known rich content can be rendered.
 */
internal object MessageUrlCache {
    private const val MAX_ENTRIES = 512
    private val entries =
        object : LinkedHashMap<String, MessageUrls>(MAX_ENTRIES, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, MessageUrls>?): Boolean = size > MAX_ENTRIES
        }

    @Synchronized
    fun get(text: String): MessageUrls? = entries[text]

    @Synchronized
    fun put(
        text: String,
        urls: MessageUrls,
    ) {
        entries[text] = urls
    }

    @Synchronized
    internal fun clearForTest() {
        entries.clear()
    }
}

/** All http(s) URLs in [text], in order of appearance. */
fun extractUrls(text: String): List<String> =
    plainBodyUriTokens(text)
        .mapNotNull { match ->
            val token = match.value
            if (token.isHttpLink()) trimUrl(token).takeIf(String::isHttpLink) else null
        }.toList()

/** Link occurrences in the rendered conversation body, without preview or media resolution. */
internal fun conversationBodyLinks(text: String): List<String> {
    if (':' !in text) return emptyList()
    val visibleText = if (containsIrcFormatting(text)) plainIrcText(text) else text
    return plainBodyUriTokens(visibleText)
        .mapNotNull { trimUrl(it.value).takeIf { url -> chatLinkKind(url) != null } }
        .toList()
}

private fun plainBodyUriTokens(text: String): Sequence<MatchGroup> =
    parseInlineCode(text)
        .asSequence()
        .filterIsInstance<InlineTextSegment.Plain>()
        .flatMap { segment -> uriTokens(segment.text) }

internal fun uriTokens(text: String): Sequence<MatchGroup> = URI_TOKEN.findAll(text).mapNotNull { it.groups[1]?.takeIf { token -> "://" in token.value } }

internal fun String.isHttpLink(): Boolean =
    length > 8 && startsWith("https://", ignoreCase = true) ||
        length > 7 && startsWith("http://", ignoreCase = true)

internal enum class ChatLinkKind {
    WEB,
    EXTERNAL,
    IRC,
}

internal fun chatLinkKind(url: String): ChatLinkKind? {
    if (url.isHttpLink()) return ChatLinkKind.WEB
    return when (url.substringBefore(':').lowercase()) {
        "irc", "ircs" -> {
            if (parseIrcChannelLink(url) != null) ChatLinkKind.IRC else null
        }

        "gemini", "gopher", "ipfs", "ipns", "ftp", "ftps" -> {
            if (hasServerAuthority(url)) ChatLinkKind.EXTERNAL else null
        }

        "tg" -> {
            val match = TELEGRAM_RESOLVE.matchEntire(url.substringAfter(':')) ?: return null
            val post = match.groups[1]?.value
            if (post == null || (post.toIntOrNull() ?: 0) > 0) ChatLinkKind.EXTERNAL else null
        }

        else -> {
            null
        }
    }
}

private fun hasServerAuthority(url: String): Boolean {
    val uri =
        try {
            URI(url)
        } catch (_: URISyntaxException) {
            return false
        }
    return uri.host != null && uri.rawUserInfo == null && !uri.rawAuthority.endsWith(':') && (uri.port == -1 || uri.port in 1..65535)
}

/**
 * Trim trailing punctuation that commonly abuts a URL in prose. A closing `)` is only stripped when
 * the URL contains no matching `(` — otherwise Wikipedia-style paths like `…/Foo_(bar)` would break
 *. Brackets/braces get the same balance check.
 */
internal fun trimUrl(raw: String): String {
    var url = raw
    while (url.isNotEmpty()) {
        val last = url.last()
        val strip =
            when (last) {
                '.', ',', '!', '?' -> true
                ')' -> url.count { it == '(' } < url.count { it == ')' }
                ']' -> url.count { it == '[' } < url.count { it == ']' }
                '}' -> url.count { it == '{' } < url.count { it == '}' }
                else -> false
            }
        if (!strip) break
        url = url.dropLast(1)
    }
    return url
}

/** True when [url]'s path ends in a known image extension. */
fun isImageUrl(url: String): Boolean = urlExtension(url) in IMAGE_EXT

/** True when [url]'s path ends in a directly playable video extension. */
fun isVideoUrl(url: String): Boolean = urlExtension(url) in VIDEO_EXT

private fun urlExtension(url: String): String =
    try {
        URI(url)
            .path
            .orEmpty()
            .substringAfterLast('/')
            .substringAfterLast('.', "")
            .lowercase()
    } catch (_: URISyntaxException) {
        ""
    }

private val FILE_EXT = setOf("pdf", "txt", "md", "csv", "json", "xml", "zip", "7z", "rar", "tar", "gz", "xz", "bz2", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "odt", "ods", "epub", "apk", "iso", "log")

internal fun galleryKind(
    url: String,
    voice: Boolean,
    preview: LinkPreview?,
): GalleryKind {
    if (!url.isHttpLink()) return GalleryKind.LINKS
    val extension = urlExtension(url)
    return when {
        voice || extension in IMAGE_EXT || extension in VIDEO_EXT || isImmediateAudioUrl(url) || preview?.isDirectImage == true || preview?.isDirectVideo == true -> GalleryKind.MEDIA
        extension in FILE_EXT || preview?.kind == LinkPreviewKind.FILE || preview?.kind == LinkPreviewKind.TEXT -> GalleryKind.FILES
        else -> GalleryKind.LINKS
    }
}

/** First non-inline-media URL in [text], or null (used for the link preview card). */
fun firstLinkUrl(text: String): String? = messageUrls(text).linkUrl

/**
 * Resolve rich-content URLs in one pass. Chat rows call this off the UI thread once scrolling
 * is idle, avoiding separate regex walks for every row first composed during a fling.
 */
fun messageUrls(text: String): MessageUrls {
    val media = mutableListOf<String>()
    var link: String? = null
    // WebM can carry either format. An explicit video suffix belongs to the inline video preview,
    // rather than creating competing audio and video controls for the same attachment.
    val audio = parseAudioAttachments(text).filterNot { isVideoUrl(it.url) }
    val audioUrls = audio.asSequence().map { it.url }.toSet()
    for (url in extractUrls(text)) {
        if (isImageUrl(url) || isVideoUrl(url)) {
            media.add(url)
        } else if (link == null && url !in audioUrls && !isImmediateAudioUrl(url)) {
            link = url
        }
    }
    return if (media.isEmpty() && link == null && audio.isEmpty()) {
        MessageUrls.Empty
    } else {
        MessageUrls(media, link, audio)
    }
}
