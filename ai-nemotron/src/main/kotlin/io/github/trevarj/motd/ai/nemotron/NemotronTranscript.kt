package io.github.trevarj.motd.ai.nemotron

import io.github.trevarj.motd.ai.whisper.DictationUpdate
import io.github.trevarj.motd.ai.whisper.WhisperTranscriptionException
import java.nio.charset.CharacterCodingException

internal class NemotronTranscript {
    private var visible = DictationUpdate("", "")
    val committed: String get() = visible.committed

    // Snapshots replace, rather than append to, the provisional suffix. The
    // native final uses full_text even if that revises a previously stable word.
    fun accept(
        packet: ByteArray?,
        final: Boolean = false,
    ): DictationUpdate? {
        if (packet == null && !final) return null
        if (packet == null || packet.size !in 4..(4 + 1_048_576)) invalidPacket()
        var length = 0
        for (i in 0..3) length = (length shl 8) or (packet[i].toInt() and 255)
        if (length !in 0..(packet.size - 4) || (final && length != packet.size - 4)) invalidPacket()
        val update =
            try {
                DictationUpdate(
                    packet.decodeToString(4, 4 + length, throwOnInvalidSequence = true),
                    packet.decodeToString(4 + length, packet.size, throwOnInvalidSequence = true),
                )
            } catch (_: CharacterCodingException) {
                invalidPacket()
            }
        if (update == visible) return null
        visible = update
        return update
    }

    private fun invalidPacket(): Nothing = throw WhisperTranscriptionException("Invalid dictation text snapshot")
}
