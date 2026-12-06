package io.github.trevarj.motd.ui.share

import android.content.Intent
import android.net.Uri
import android.os.Build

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

internal fun Intent.streamExtra(): Uri? =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
    } else {
        @Suppress("DEPRECATION")
        getParcelableExtra(Intent.EXTRA_STREAM)
    }
