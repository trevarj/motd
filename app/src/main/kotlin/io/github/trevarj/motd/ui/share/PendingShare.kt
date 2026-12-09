package io.github.trevarj.motd.ui.share

import android.content.Intent
import android.net.Uri
import android.os.Build
import io.github.trevarj.motd.call.CALL_LINK_PREFIX
import io.github.trevarj.motd.call.CallProvider
import io.github.trevarj.motd.call.recognizeCallLink
import io.github.trevarj.motd.ui.chat.ComposerPrefill
import io.github.trevarj.motd.ui.chat.uriTokens

internal const val CONVERSATION_SHORTCUT_PREFIX = "motd:chat:"

internal fun directShareRoomId(shortcut: String?): Long? {
    if (shortcut == null || !shortcut.startsWith(CONVERSATION_SHORTCUT_PREFIX)) return null
    val suffix = shortcut.substring(CONVERSATION_SHORTCUT_PREFIX.length)
    if (suffix.isEmpty() || suffix[0] !in '1'..'9' || !suffix.all { it in '0'..'9' }) return null
    return suffix.toLongOrNull()
}

/** An inbound share payload waiting for the user to pick a destination buffer. */
sealed interface PendingShare {
    data class Text(
        val text: String,
    ) : PendingShare

    /** Keeps single SEND and SEND_MULTIPLE distinct even when the batch contains one file. */
    sealed interface Attachment : PendingShare

    data class File(
        val uri: Uri,
        val mimeType: String?,
    ) : Attachment

    data class Files(
        val files: List<File>,
    ) : Attachment
}

/**
 * Extract an ACTION_SEND payload. A stream wins over text unless the sender declared text/plain
 * and supplied real text — several apps attach both, with the stream as a redundant copy.
 */
fun parseSharedContent(intent: Intent?): PendingShare? {
    if (intent?.action != Intent.ACTION_SEND) return null
    val text = intent.getStringExtra(Intent.EXTRA_TEXT)?.takeIf { it.isNotBlank() }
    val stream = intent.streamExtra()
    if (stream != null && (intent.type != "text/plain" || text == null)) {
        return PendingShare.File(stream, intent.type)
    }
    return text?.let(PendingShare::Text)
}

internal data class SharedCallDraft(
    val url: String,
    val note: String,
)

internal fun callInviteFromSharedText(
    text: String,
    providerBases: Map<CallProvider, String> = emptyMap(),
): ComposerPrefill? = sharedCallDraft(text, providerBases)?.let { ComposerPrefill(text, callInvite = true) }

internal fun sharedCallDraft(
    text: String,
    providerBases: Map<CallProvider, String>,
): SharedCallDraft? {
    // ponytail: keep ambiguous backtick/markdown shares as ordinary text instead of parsing another code dialect.
    if ('`' in text) return null
    val tokens = uriTokens(text).iterator()
    if (!tokens.hasNext()) return null
    val token = tokens.next()
    if (tokens.hasNext()) return null

    var before = text.substring(0, token.range.first)
    var url = token.value
    var after = text.substring(token.range.last + 1)
    val closer =
        when (val opener = before.lastOrNull()) {
            '<' -> '>'
            '(' -> ')'
            '\'', '"' -> opener
            else -> null
        }
    if (closer == '>' && after.startsWith('>')) {
        before = before.dropLast(1)
        after = after.drop(1)
    } else if (closer != null && url.endsWith(closer)) {
        before = before.dropLast(1)
        url = url.dropLast(1)
    }

    // The app's HTTPS join-invite envelope is not a generic guest room, even with an explicit label.
    if (url.startsWith("https://github.com/trevarj/motd/releases/latest#motd-invite=", ignoreCase = true)) return null
    val lineStart = before.lastIndexOf('\n') + 1
    val explicit = before.substring(lineStart).trim().equals(CALL_LINK_PREFIX.trim(), ignoreCase = true)
    if (recognizeCallLink(url, providerBases, explicit) == null) return null
    val leadingNote = (if (explicit) before.substring(0, lineStart) else before).trim()
    val trailingNote = after.trim()
    val note =
        when {
            leadingNote.isEmpty() -> trailingNote
            trailingNote.isEmpty() -> leadingNote
            else -> "$leadingNote $trailingNote"
        }
    return SharedCallDraft(url, note)
}

internal fun Intent.streamExtra(): Uri? =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
    } else {
        @Suppress("DEPRECATION")
        getParcelableExtra(Intent.EXTRA_STREAM)
    }
