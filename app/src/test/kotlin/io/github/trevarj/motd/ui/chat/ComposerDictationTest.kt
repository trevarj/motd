package io.github.trevarj.motd.ui.chat

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import io.github.trevarj.motd.ai.AiFeature
import io.github.trevarj.motd.ai.AiFeatureAssignment
import io.github.trevarj.motd.ai.AiLabsState
import io.github.trevarj.motd.ai.AiModelCapability
import io.github.trevarj.motd.ai.AiModelFormat
import io.github.trevarj.motd.ai.AiModelMetadata
import io.github.trevarj.motd.ai.AiModelRecord
import io.github.trevarj.motd.ai.AiTranscriptionSettingsRecord
import io.github.trevarj.motd.ai.TranscriptionSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ComposerDictationTest {
    @Test
    fun dictationUsesItsOwnReadyEnglishFastAssignmentRegardlessOfTranscription() {
        val englishFast =
            AiModelRecord(
                id = "a".repeat(64),
                displayName = "English Fast",
                sizeBytes = 1,
                format = AiModelFormat.TINYASR_ENGLISH,
                capabilities = setOf(AiModelCapability.TRANSCRIPTION),
                metadata =
                    AiModelMetadata(
                        architecture = "tinyasr",
                        quantization = "int4",
                        maximumAudioSeconds = 900,
                        maximumCpuThreads = 4,
                        isMultilingual = false,
                    ),
                importedAtEpochMillis = 0,
            )
        val whisper =
            englishFast.copy(
                id = "b".repeat(64),
                displayName = "Whisper",
                format = AiModelFormat.WHISPER_GGML,
                metadata = AiModelMetadata(architecture = "whisper", quantization = "q5"),
            )
        val installed =
            AiLabsState(
                models = listOf(whisper, englishFast),
                assignments = listOf(AiFeatureAssignment(AiFeature.TRANSCRIPTION, whisper.id)),
                transcriptionSettings = listOf(AiTranscriptionSettingsRecord(englishFast.id, TranscriptionSettings(language = "en", cpuThreads = 2))),
            )
        assertNull(installed.dictationConfiguration())
        assertNull(installed.copy(enabledFeatures = setOf(AiFeature.TEXT_TOOLS)).dictationConfiguration())
        assertNull(installed.copy(enabledFeatures = setOf(AiFeature.TRANSCRIPTION)).dictationConfiguration())
        assertNull(installed.copy(enabledFeatures = setOf(AiFeature.DICTATION)).dictationConfiguration())
        val enabled =
            installed.copy(
                assignments = installed.assignments + AiFeatureAssignment(AiFeature.DICTATION, englishFast.id),
                enabledFeatures = setOf(AiFeature.DICTATION),
            )
        assertEquals(DictationConfiguration(englishFast.id, AiModelCapability.TRANSCRIPTION, TranscriptionSettings(language = "en", cpuThreads = 2)), enabled.dictationConfiguration())
        assertEquals(enabled.dictationConfiguration(), enabled.copy(enabledFeatures = enabled.enabledFeatures + AiFeature.TRANSCRIPTION).dictationConfiguration())
        assertNull(enabled.copy(assignments = listOf(AiFeatureAssignment(AiFeature.DICTATION, whisper.id))).dictationConfiguration())
        assertNull(enabled.copy(models = listOf(whisper)).dictationConfiguration())
        assertNull(enabled.copy(transcriptionSettings = emptyList()).dictationConfiguration())
    }

    @Test
    fun replacesReversedSelectionAndPreservesSuffix() {
        val draft = TextFieldValue("hello old text again", selection = TextRange(14, 6))
        val updated = draft.insertDictation("new words")
        assertEquals("hello new words again", updated.text)
        assertEquals(TextRange(15), updated.selection)
    }

    @Test
    fun joinsAroundPunctuationAndDoesNotSplitTheExistingDraft() {
        val draft = TextFieldValue("hello!", selection = TextRange(5))
        val updated = draft.insertDictation("world")
        assertEquals("hello world!", updated.text)
        assertEquals(TextRange(11), updated.selection)
    }

    @Test
    fun blankHypothesisDoesNotDeleteSelectedText() {
        val draft = TextFieldValue("keep this", selection = TextRange(9, 0))
        assertEquals(draft, draft.insertDictation(" \n"))
    }

    @Test
    fun replacingProvisionalWordsAlwaysUsesTheOriginalDraft() {
        val draft = TextFieldValue("before after", selection = TextRange(7))
        assertEquals("before the red after", draft.insertDictation("the red").text)
        assertEquals("before the right after", draft.insertDictation("the right").text)
        assertEquals("before the right answer after", draft.insertDictation(" the right answer ").text)
    }
}
