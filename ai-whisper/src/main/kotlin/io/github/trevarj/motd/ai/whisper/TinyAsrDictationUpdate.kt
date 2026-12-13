package io.github.trevarj.motd.ai.whisper

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.nio.charset.CharacterCodingException

/** Committed text and its provisional continuation, formatted to be concatenated without a separator. */
public data class TinyAsrDictationUpdate(
    val committed: String,
    val partial: String,
) {
    /** The whole transcript, including the provisional text. */
    public val text: String get() = committed + partial
}

private const val MAX_TEXT_LENGTH = 1_048_576

internal class TinyAsrDictationTranscript {
    private val committedWords = StringBuilder()
    private val partialWords = StringBuilder()
    private var partial = ""

    var committed: String = ""
        private set

    /** Applies a batch in order, then publishes at most one snapshot of the visible change. */
    fun accept(
        events: ByteArray?,
        finishing: Boolean = false,
    ): TinyAsrDictationUpdate? {
        var committedChanged = false
        var partialChanged = false
        if (events != null) {
            parseTinyAsrJson(events) { batch ->
                for (entry in batch) {
                    val event = entry.jsonObject
                    when (val type = event.requiredString("type")) {
                        "commit", "replace" -> {
                            if (type == "replace") committedWords.clear()
                            committedWords.appendTinyAsrWords(requireNotNull(event["words"]).jsonArray)
                            committedChanged = true
                            partialWords.clear()
                            partialChanged = true
                        }

                        "partial" -> {
                            partialWords.clear()
                            partialWords.appendTinyAsrWords(requireNotNull(event["open"]).jsonArray, committedWords.length)
                            partialWords.appendTinyAsrWords(requireNotNull(event["tail"]).jsonArray, committedWords.length)
                            partialChanged = true
                        }

                        "language", "eou" -> {
                            continue
                        }

                        else -> {
                            throw IllegalArgumentException("Unknown TinyASR event: $type")
                        }
                    }
                }
            }
        }
        if (finishing && partialWords.isNotEmpty()) {
            partialWords.clear()
            partialChanged = true
        }
        val updateCommitted = committedChanged && !committedWords.contentEquals(committed)
        val updatePartial = partialChanged && !partialWords.contentEquals(partial)
        if (!updateCommitted && !updatePartial) return null
        if (updateCommitted) committed = committedWords.toString()
        if (updatePartial) partial = partialWords.toString()
        return TinyAsrDictationUpdate(committed, partial)
    }
}

internal inline fun parseTinyAsrJson(
    piece: ByteArray,
    block: (JsonArray) -> Unit,
) {
    try {
        block(Json.parseToJsonElement(piece.decodeToString(throwOnInvalidSequence = true)).jsonArray)
    } catch (_: IllegalArgumentException) {
        throw WhisperTranscriptionException("TinyASR returned invalid transcript JSON")
    } catch (_: CharacterCodingException) {
        throw WhisperTranscriptionException("TinyASR returned invalid transcript UTF-8")
    }
}

internal fun StringBuilder.appendTinyAsrWords(
    words: JsonArray,
    precedingLength: Int = 0,
) {
    for (entry in words) {
        val word = entry.jsonObject
        val text = word.requiredString("text")
        if (text.isEmpty()) continue
        val lengthSoFar = precedingLength + length
        val separator = if (lengthSoFar != 0 && word["join"]?.jsonPrimitive?.boolean != true) 1 else 0
        if (text.length > MAX_TEXT_LENGTH - lengthSoFar - separator) {
            throw WhisperTranscriptionException("TinyASR transcript exceeds limit")
        }
        if (separator != 0) append(' ')
        append(text)
    }
}

private fun JsonObject.requiredString(key: String): String {
    val primitive = requireNotNull(get(key)).jsonPrimitive
    require(primitive.isString)
    return primitive.content
}
