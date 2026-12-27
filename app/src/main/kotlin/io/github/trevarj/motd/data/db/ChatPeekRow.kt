package io.github.trevarj.motd.data.db

/** An eligible room always has a header, even when the visible tail has no message. */
data class ChatPeekRow(
    val roomId: Long,
    val displayName: String,
    val networkName: String,
    val historyPartial: Boolean,
    val sender: String?,
    val kind: MessageKind?,
    val serverTime: Long?,
    val text: String?,
)
