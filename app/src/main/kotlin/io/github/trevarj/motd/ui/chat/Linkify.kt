package io.github.trevarj.motd.ui.chat

import io.github.trevarj.motd.audio.AudioAttachment
import io.github.trevarj.motd.audio.extensionlessAudioCandidates
import io.github.trevarj.motd.audio.isImmediateAudioUrl
import io.github.trevarj.motd.audio.parseAudioAttachments
import io.github.trevarj.motd.call.CALL_LINK_PREFIX
import io.github.trevarj.motd.call.CallLink
import io.github.trevarj.motd.call.CallProvider
import io.github.trevarj.motd.call.recognizeCallLink
import io.github.trevarj.motd.data.repo.LinkPreview
import io.github.trevarj.motd.data.repo.LinkPreviewKind
import io.github.trevarj.motd.data.repo.paletteLinkTarget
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
    internal val albumUrls: List<String> = emptyList(),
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

    class Classification(
        val providerBases: Map<CallProvider, String>,
        val calls: Map<String, CallLink>,
        val urls: MessageUrls,
        val headCandidates: List<String>,
    )

    private val entries =
        object : LinkedHashMap<String, Classification>(MAX_ENTRIES, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Classification>?): Boolean = size > MAX_ENTRIES
        }

    fun resolve(
        text: String,
        providerBases: Map<CallProvider, String>,
    ): Classification {
        synchronized(this) { entries[text] }?.let { if (it.providerBases == providerBases) return it }
        val calls = detectedCallLinks(text, providerBases)
        return put(text, messageUrls(text, calls), providerBases, calls)
    }

    @Synchronized
    fun get(text: String): MessageUrls? = entries[text]?.urls

    fun put(
        text: String,
        urls: MessageUrls,
        providerBases: Map<CallProvider, String> = emptyMap(),
        calls: Map<String, CallLink> = emptyMap(),
    ): Classification {
        val candidates = extensionlessAudioCandidates(text).filterNot { it in calls || paletteLinkTarget(it) != null }
        val entry = Classification(providerBases, calls, urls, candidates)
        synchronized(this) { entries[text] = entry }
        return entry
    }

    @Synchronized
    internal fun clearForTest() {
        entries.clear()
    }
}

/** All http(s) URLs in [text], in order of appearance. */
fun extractUrls(text: String): List<String> = plainBodyUrls(text).filter(String::isHttpLink).toList()

/** Link occurrences in the rendered conversation body, without preview or media resolution. */
internal fun conversationBodyLinks(text: String): List<String> {
    if (':' !in text) return emptyList()
    val visibleText = if (containsIrcFormatting(text)) plainIrcText(text) else text
    return plainBodyUrls(visibleText).filter { chatLinkKind(it) != null }.toList()
}

private fun plainBodySegments(text: String): Sequence<InlineTextSegment.Plain> = parseInlineCode(text).asSequence().filterIsInstance<InlineTextSegment.Plain>()

private fun plainBodyUrls(text: String): Sequence<String> = plainBodySegments(text).flatMap { (segment) -> uriTokens(segment).map { bodyUriUrl(segment, it) } }

internal fun detectedCallLinks(
    text: String,
    providerBases: Map<CallProvider, String>,
): Map<String, CallLink> {
    var calls: MutableMap<String, CallLink>? = null
    for ((index, part) in parseInlineCode(text).withIndex()) {
        val segment = (part as? InlineTextSegment.Plain)?.text ?: continue
        for (token in uriTokens(segment)) {
            val url = bodyUriUrl(segment, token)
            if (!url.canBeCallUrl()) continue
            val explicit =
                hasExplicitCallPrefix(segment, token.range.first) &&
                    (index == 0 || segment.lastIndexOf('\n', token.range.first - 1) >= 0)
            val call = recognizeCallLink(url, providerBases, explicit) ?: continue
            (calls ?: mutableMapOf<String, CallLink>().also { calls = it }).putIfAbsent(url, call)
        }
    }
    return calls.orEmpty()
}

private fun String.canBeCallUrl(): Boolean = startsWith("https://", ignoreCase = true) || startsWith("mumble://", ignoreCase = true)

private fun hasExplicitCallPrefix(
    text: String,
    urlStart: Int,
): Boolean {
    val prefixStart = urlStart - CALL_LINK_PREFIX.length
    if (prefixStart < 0 || !text.startsWith(CALL_LINK_PREFIX, prefixStart)) return false
    var before = prefixStart - 1
    while (before >= 0 && text[before] != '\n' && text[before].isWhitespace()) before--
    return before < 0 || text[before] == '\n'
}

/** Leave invite wire tokens and standalone query strings/fragments intact. */
internal fun bodyUriUrl(
    text: String,
    token: MatchGroup,
): String {
    val raw = token.value
    val trimmed = trimUrl(raw)
    if (trimmed == raw || !raw.canBeCallUrl()) return trimmed
    if (hasExplicitCallPrefix(text, token.range.first)) return raw
    if ('?' !in raw && '#' !in raw) return trimmed
    val start = text.lastIndexOf('\n', token.range.first - 1) + 1
    val end = text.indexOf('\n', token.range.last + 1).let { if (it == -1) text.length else it }
    if (!(start until token.range.first).all { text[it].isWhitespace() } || !(token.range.last + 1 until end).all { text[it].isWhitespace() }) {
        return trimmed
    }
    return try {
        URI(raw)
        raw
    } catch (_: URISyntaxException) {
        trimmed
    }
}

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

        "mumble" -> {
            if (recognizeCallLink(url) != null) ChatLinkKind.EXTERNAL else null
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

internal fun photoAlbumUrls(text: String): List<String> {
    val photos = mutableListOf<String>()
    var end = text.indexOfLast { !it.isWhitespace() } + 1
    while (end > 0) {
        var start = end
        while (start > 0 && !text[start - 1].isWhitespace()) start--
        val url = text.substring(start, end)
        if (!url.isHttpLink() || !isImageUrl(url) || !hasServerAuthority(url)) break
        photos.add(url)
        end = start
        while (end > 0 && (text[end - 1] == ' ' || text[end - 1] == '\t')) end--
    }
    if (photos.size < 2) return emptyList()
    photos.reverse()
    val bodyUrls = plainBodyUrls(text).iterator()
    return if (photos.all { bodyUrls.hasNext() && bodyUrls.next() == it } && !bodyUrls.hasNext()) photos else emptyList()
}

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

/** Resolve rich-content URLs in one pass. */
fun messageUrls(text: String): MessageUrls = messageUrls(text, emptyMap())

internal fun messageUrls(
    text: String,
    callLinks: Map<String, CallLink>,
): MessageUrls {
    val media = mutableListOf<String>()
    var link: String? = null
    // WebM can carry either format. An explicit video suffix belongs to the inline video preview,
    // rather than creating competing audio and video controls for the same attachment.
    val audio = parseAudioAttachments(text).filterNot { it.displayUrl in callLinks || isVideoUrl(it.displayUrl) }
    val audioUrls = audio.asSequence().map { it.displayUrl }.toSet()
    for (url in plainBodyUrls(text)) {
        if (url in callLinks) {
            if (link == null) link = url
        } else if (!url.isHttpLink()) {
            continue
        } else if (isImageUrl(url) || isVideoUrl(url)) {
            media.add(url)
        } else if (link == null && url !in audioUrls && !isImmediateAudioUrl(url)) {
            link = url
        }
    }
    return if (media.isEmpty() && link == null && audio.isEmpty()) {
        MessageUrls.Empty
    } else {
        val album = if (media.size >= 2 && link == null && audio.isEmpty() && photoAlbumUrls(text) == media) media else emptyList()
        MessageUrls(media, link, audio, album)
    }
}
