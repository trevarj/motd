package io.github.trevarj.motd.ui.settings.labs

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.github.trevarj.motd.ai.AiDerivedCacheCleaner
import io.github.trevarj.motd.ai.AiFeature
import io.github.trevarj.motd.ai.AiFeatureAssignment
import io.github.trevarj.motd.ai.AiImportState
import io.github.trevarj.motd.ai.AiLabsState
import io.github.trevarj.motd.ai.AiModelCapability
import io.github.trevarj.motd.ai.AiModelFormat
import io.github.trevarj.motd.ai.AiModelMetadata
import io.github.trevarj.motd.ai.AiModelRecord
import io.github.trevarj.motd.ai.AiSetupPreview
import io.github.trevarj.motd.ai.AiTranscriptCache
import io.github.trevarj.motd.ai.AiTranscriptionSettingsRecord
import io.github.trevarj.motd.ai.NEMOTRON_METADATA
import io.github.trevarj.motd.ai.TranscriptionSettings
import io.github.trevarj.motd.ai.WhisperCatalogModel
import io.github.trevarj.motd.ai.WhisperCatalogState
import io.github.trevarj.motd.ai.WhisperDevice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class AiLabsViewModelTest {
    @Test
    fun `voice is unavailable until the assigned model has compatible recognition settings`() {
        val speech = model('a')
        val invalid =
            AiLabsState(
                enabledFeatures = setOf(AiFeature.TRANSCRIPTION),
                models = listOf(speech),
                assignments = listOf(AiFeatureAssignment(AiFeature.TRANSCRIPTION, speech.id)),
                transcriptionSettings = listOf(AiTranscriptionSettingsRecord(speech.id, TranscriptionSettings(language = "not-a-language"))),
            )
        val unavailable = deriveAiLabsUiState(invalid, null, false).feature(AiFeature.TRANSCRIPTION)
        assertFalse(unavailable.enabled)
        assertFalse(unavailable.ready)
        assertTrue(unavailable.selectableModels.isEmpty())

        val valid = invalid.copy(transcriptionSettings = listOf(AiTranscriptionSettingsRecord(speech.id, TranscriptionSettings(language = "en"))))
        val available = deriveAiLabsUiState(valid, null, false).feature(AiFeature.TRANSCRIPTION)
        assertTrue(available.enabled)
        assertTrue(available.ready)
        assertEquals(listOf(speech.id), available.selectableModels.map { it.id })
    }

    @Test
    fun `provider size estimates cannot put import progress outside its bounds`() {
        fun progress(
            copied: Long,
            total: Long?,
        ) = deriveAiLabsUiState(AiLabsState(importState = AiImportState.Importing(copied, total)), null, false).importProgress?.fraction

        assertEquals(0.25f, progress(25, 100))
        assertEquals(1f, progress(150, 100))
        assertEquals(0f, progress(-1, 100))
        assertNull(progress(25, 0))
        assertNull(progress(25, null))
    }

    @Test
    fun `preview cancel low storage and cancellation never install or enable without consent`() =
        withTestMain {
            val persisted = MutableStateFlow(AiLabsState())
            var available = 100L
            var transfers = 0
            var cancelled = false
            val vm =
                AiLabsViewModel(
                    calls(
                        persisted,
                        clearCaches = { Result.success(Unit) },
                        preview = { Result.success(AiSetupPreview("voice.bin", 100, available, 4)) },
                        download = {
                            transfers++
                            try {
                                awaitCancellation()
                            } finally {
                                cancelled = true
                            }
                        },
                    ),
                )
            backgroundScope.launch { vm.state.collect {} }
            val feature = AiFeature.TRANSCRIPTION
            vm.reviewSetup(feature, null)
            runCurrent()
            vm.confirmSetup()
            runCurrent()
            assertEquals(0, transfers)
            vm.cancelSetup()
            available = 104L
            vm.reviewSetup(feature, null)
            runCurrent()
            vm.cancelSetup()
            vm.confirmSetup()
            runCurrent()
            assertNull(vm.state.value.setup)
            assertEquals(0, transfers)
            vm.reviewSetup(feature, null)
            runCurrent()
            vm.confirmSetup()
            vm.confirmSetup()
            runCurrent()
            assertEquals(1, transfers)
            assertTrue(vm.state.value.setup is AiSetup.Installing)
            vm.cancelSetup()
            runCurrent()
            assertTrue(cancelled)
            assertNull(vm.state.value.setup)
        }

    @Test
    fun `catalog setup requires an available model and keeps the reviewed pin across refresh and retry`() =
        withTestMain {
            val voice = AiFeature.TRANSCRIPTION
            val active = model('a')
            val next = model('b')
            val persisted =
                MutableStateFlow(
                    AiLabsState(
                        models = listOf(active),
                        assignments = listOf(AiFeatureAssignment(voice, active.id)),
                        enabledFeatures = setOf(voice),
                        transcriptionSettings = listOf(AiTranscriptionSettingsRecord(active.id, TranscriptionSettings())),
                    ),
                )
            val tiny = WhisperCatalogModel("ggml-tiny-q5_1.bin", "1".repeat(40), next.sizeBytes, next.id, 1536, 3072)
            val small = tiny.copy(file = "ggml-small-q5_1.bin", sha256 = "c".repeat(64), minimumRamMiB = 3072)
            val device = WhisperDevice(listOf("arm64-v8a"), 2L shl 30, Long.MAX_VALUE)
            var transfers = 0
            val vm =
                AiLabsViewModel(
                    calls(
                        persisted,
                        clearCaches = { error("Installation must not invalidate transcripts") },
                        catalog = { refresh ->
                            if (refresh) WhisperCatalogState(2, listOf(small), device) else WhisperCatalogState(1, listOf(tiny, small), device)
                        },
                        preview = { selected ->
                            assertEquals(tiny, selected)
                            Result.success(AiSetupPreview(tiny.file, tiny.bytes, Long.MAX_VALUE, 4))
                        },
                        download = { selected ->
                            assertEquals(tiny, selected)
                            transfers++
                            if (transfers == 1) Result.failure(IOException("interrupted")) else Result.success(next)
                        },
                    ),
                )
            backgroundScope.launch { vm.state.collect {} }
            vm.loadWhisperCatalog(false)
            runCurrent()
            vm.reviewWhisper(small)
            runCurrent()
            assertNull(vm.state.value.setup)
            vm.reviewWhisper(tiny)
            runCurrent()
            assertEquals(tiny, (vm.state.value.setup as AiSetup.Review).whisper)
            assertEquals(0, transfers)
            vm.loadWhisperCatalog(true)
            runCurrent()
            vm.confirmSetup()
            runCurrent()
            assertTrue(vm.state.value.setup is AiSetup.Failed)
            vm.retrySetup()
            runCurrent()
            assertEquals(1, transfers)
            vm.confirmSetup()
            runCurrent()
            assertEquals(2, transfers)
            assertEquals(AiSetup.Installed(voice, next), vm.state.value.setup)
            assertEquals(
                active,
                vm.state.value
                    .feature(voice)
                    .assignedModel,
            )
            assertTrue(
                vm.state.value
                    .feature(voice)
                    .enabled,
            )
        }

    @Test
    fun `multilingual dictation install is reviewed separately and never clears voice transcripts`() =
        withTestMain {
            val pack =
                model('d').copy(
                    format = AiModelFormat.NEMOTRON_GGUF,
                    capabilities = setOf(AiModelCapability.DICTATION),
                    metadata = NEMOTRON_METADATA,
                )
            val voice = model('a')
            val persisted =
                MutableStateFlow(
                    AiLabsState(
                        models = listOf(voice),
                        assignments = listOf(AiFeatureAssignment(AiFeature.TRANSCRIPTION, voice.id)),
                        enabledFeatures = setOf(AiFeature.TRANSCRIPTION),
                        transcriptionSettings = listOf(AiTranscriptionSettingsRecord(voice.id, TranscriptionSettings())),
                    ),
                )
            var transfers = 0
            val vm =
                AiLabsViewModel(
                    calls(
                        persisted,
                        clearCaches = { error("Dictation must not invalidate saved transcripts") },
                        preview = { Result.success(AiSetupPreview(pack.displayName, pack.sizeBytes, Long.MAX_VALUE, 4)) },
                        download = {
                            transfers++
                            persisted.value =
                                persisted.value.copy(
                                    models = listOf(voice, pack),
                                    transcriptionSettings = persisted.value.transcriptionSettings + AiTranscriptionSettingsRecord(pack.id, TranscriptionSettings()),
                                )
                            Result.success(pack)
                        },
                    ),
                )
            backgroundScope.launch { vm.state.collect {} }
            vm.reviewSetup(AiFeature.DICTATION, null)
            runCurrent()
            assertFalse((vm.state.value.setup as AiSetup.Review).englishFast)
            assertEquals(0, transfers)
            vm.confirmSetup()
            runCurrent()
            assertEquals(1, transfers)
            assertEquals(AiSetup.Installed(AiFeature.DICTATION, pack), vm.state.value.setup)
            assertFalse(
                vm.state.value
                    .feature(AiFeature.DICTATION)
                    .enabled,
            )
            assertEquals(
                listOf(pack),
                vm.state.value
                    .feature(AiFeature.DICTATION)
                    .selectableModels,
            )
            assertEquals(
                listOf(voice),
                vm.state.value
                    .feature(AiFeature.TRANSCRIPTION)
                    .selectableModels,
            )
            vm.assignModel(AiFeature.DICTATION, pack.id, enable = true)
            vm.deleteModel(pack.id)
            runCurrent()
            assertNull(vm.state.value.setup)
            assertTrue(
                vm.state.value
                    .feature(AiFeature.TRANSCRIPTION)
                    .enabled,
            )
        }

    @Test
    fun `English Fast uses its own download only after consent and leaves Whisper assigned`() =
        withTestMain {
            val voice = AiFeature.TRANSCRIPTION
            val whisper = model('a')
            val tiny =
                model('b').copy(
                    displayName = "TinyASR",
                    format = AiModelFormat.TINYASR_ENGLISH,
                    metadata = AiModelMetadata(architecture = "tinyasr", quantization = "q4", isMultilingual = false, maximumCpuThreads = 4),
                )
            val assignment = AiFeatureAssignment(voice, whisper.id)
            val persisted = MutableStateFlow(AiLabsState(models = listOf(whisper), assignments = listOf(assignment), enabledFeatures = setOf(voice)))
            var transfers = 0
            val vm =
                AiLabsViewModel(
                    calls(
                        persisted,
                        clearCaches = { error("Installing an alternative must not clear transcripts") },
                        englishFastPreview = { Result.success(AiSetupPreview(tiny.displayName, tiny.sizeBytes, Long.MAX_VALUE, 4)) },
                        englishFastDownload = {
                            transfers++
                            persisted.value = persisted.value.copy(models = listOf(whisper, tiny))
                            Result.success(tiny)
                        },
                    ),
                )
            backgroundScope.launch { vm.state.collect {} }
            vm.reviewEnglishFastDownload(voice)
            runCurrent()
            assertEquals(0, transfers)
            vm.confirmSetup()
            runCurrent()
            assertEquals(AiSetup.Installed(voice, tiny), vm.state.value.setup)
            assertEquals(1, transfers)
            assertEquals(assignment, persisted.value.assignments.single())
        }

    @Test
    fun `retry rechecks Dictation space and requires fresh confirmation without enabling either tool`() =
        withTestMain {
            val persisted = MutableStateFlow(AiLabsState())
            var previews = 0
            var transfers = 0
            val vm =
                AiLabsViewModel(
                    calls(
                        persisted,
                        clearCaches = { error("No transcript invalidation during setup") },
                        englishFastPreview = {
                            previews++
                            Result.success(AiSetupPreview("TinyASR", 100, if (previews == 1) 104 else 103, 4))
                        },
                        englishFastDownload = {
                            transfers++
                            Result.failure(IOException("interrupted"))
                        },
                    ),
                )
            backgroundScope.launch { vm.state.collect {} }
            vm.reviewEnglishFastDownload(AiFeature.DICTATION)
            runCurrent()
            vm.confirmSetup()
            runCurrent()
            val failure = vm.state.value.setup as AiSetup.Failed
            assertEquals(AiFeature.DICTATION, failure.review.feature)
            vm.retrySetup()
            runCurrent()
            val review = vm.state.value.setup as AiSetup.Review
            assertFalse(review.preview!!.hasSpace)
            vm.confirmSetup()
            runCurrent()
            assertEquals(1, transfers)
            assertTrue(persisted.value.enabledFeatures.isEmpty())
        }

    @Test
    fun `clearing transcripts preserves imported models and settings`() =
        runTest {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val transcriptCache = AiTranscriptCache(context, Dispatchers.Unconfined)
            transcriptCache.clear()
            val transcriptKey =
                AiTranscriptCache.key(
                    "a".repeat(64),
                    "b".repeat(64),
                    TranscriptionSettings(language = "en", initialPrompt = "test", cpuThreads = 1),
                )
            transcriptCache.put(transcriptKey, "derived")
            val model =
                File(context.noBackupFilesDir, "ai-models/viewmodel-test.model").apply {
                    parentFile!!.mkdirs()
                    writeText("model")
                }
            val settings =
                File(context.filesDir, "datastore/ai_labs.preferences_pb").apply {
                    parentFile!!.mkdirs()
                    writeText("settings")
                }

            try {
                assertTrue(AiDerivedCacheCleaner(transcriptCache).clear().isSuccess)
                assertNull(transcriptCache.get(transcriptKey))
                assertEquals("model", model.readText())
                assertEquals("settings", settings.readText())
            } finally {
                model.delete()
                settings.delete()
                transcriptCache.clear()
            }
        }

    @Test
    fun `disable replacement delete and manual clear invalidate completed transcripts`() =
        withTestMain {
            val speech = model('a')
            val persisted =
                MutableStateFlow(
                    AiLabsState(
                        models = listOf(speech),
                        assignments = listOf(AiFeatureAssignment(AiFeature.TRANSCRIPTION, speech.id)),
                    ),
                )
            val cache = AiTranscriptCache(ApplicationProvider.getApplicationContext(), Dispatchers.Unconfined)
            val key = AiTranscriptCache.key(speech.id, "b".repeat(64), TranscriptionSettings(cpuThreads = 1))
            val vm = AiLabsViewModel(calls(persisted, AiDerivedCacheCleaner(cache)::clear))
            cache.put(key, "completed transcript")

            vm.setFeatureEnabled(AiFeature.TEXT_TOOLS, enabled = false)
            vm.assignModel(AiFeature.TEXT_TOOLS, "d".repeat(64), enable = true)
            vm.setFeatureEnabled(AiFeature.DICTATION, enabled = false)
            vm.assignModel(AiFeature.DICTATION, "e".repeat(64), enable = false)
            vm.deleteModel("d".repeat(64))
            vm.upsertCustomStyle(
                io.github.trevarj.motd.ai
                    .AiCustomStyle(
                        java.util.UUID
                            .randomUUID()
                            .toString(),
                        "Warm",
                        "Be warm",
                    ),
            )
            vm.setTranslationTarget(
                io.github.trevarj.motd.ai
                    .AiTranslationTarget("ja", "Japanese"),
                forDraft = true,
            )
            runCurrent()
            assertEquals("completed transcript", cache.get(key))
            vm.setFeatureEnabled(AiFeature.TRANSCRIPTION, enabled = true)
            vm.assignModel(AiFeature.TRANSCRIPTION, speech.id, enable = true)
            runCurrent()
            assertEquals("completed transcript", cache.get(key))

            vm.setFeatureEnabled(AiFeature.TRANSCRIPTION, enabled = false)
            runCurrent()
            assertNull(cache.get(key))

            cache.put(key, "completed transcript")
            vm.assignModel(AiFeature.TRANSCRIPTION, "c".repeat(64), enable = false)
            runCurrent()
            assertNull(cache.get(key))

            cache.put(key, "completed transcript")
            vm.deleteModel(speech.id)
            runCurrent()
            assertNull(cache.get(key))

            cache.put(key, "completed transcript")
            vm.setCacheTranscripts(false)
            runCurrent()
            assertNull(cache.get(key))

            cache.put(key, "completed transcript")
            vm.clearCaches()
            runCurrent()
            assertNull(cache.get(key))
        }

    @Test
    fun `failed configuration mutation preserves completed transcripts`() =
        withTestMain {
            val speech = model('a')
            val persisted =
                MutableStateFlow(
                    AiLabsState(
                        models = listOf(speech),
                        assignments = listOf(AiFeatureAssignment(AiFeature.TRANSCRIPTION, speech.id)),
                    ),
                )
            val cache = AiTranscriptCache(ApplicationProvider.getApplicationContext(), Dispatchers.Unconfined)
            val key = AiTranscriptCache.key(speech.id, "b".repeat(64), TranscriptionSettings(cpuThreads = 1))
            val failure = Result.failure<Unit>(IOException("settings write failed"))
            val vm = AiLabsViewModel(calls(persisted, AiDerivedCacheCleaner(cache)::clear, failure))
            cache.put(key, "completed transcript")
            try {
                vm.setFeatureEnabled(AiFeature.TRANSCRIPTION, enabled = false)
                vm.assignModel(AiFeature.TRANSCRIPTION, "c".repeat(64), enable = true)
                vm.setCacheTranscripts(false)
                vm.deleteModel(speech.id)
                runCurrent()

                assertEquals("completed transcript", cache.get(key))
            } finally {
                cache.clear()
            }
        }

    private fun withTestMain(block: suspend TestScope.() -> Unit) {
        runTest {
            Dispatchers.setMain(StandardTestDispatcher(testScheduler))
            try {
                block()
            } finally {
                Dispatchers.resetMain()
            }
        }
    }

    private fun calls(
        persisted: MutableStateFlow<AiLabsState>,
        clearCaches: suspend () -> Result<Unit>,
        mutationResult: Result<Unit> = Result.success(Unit),
        preview: suspend (WhisperCatalogModel?) -> Result<AiSetupPreview> = { error("Unexpected preview") },
        download: suspend (WhisperCatalogModel?) -> Result<AiModelRecord> = { error("Unexpected download") },
        catalog: suspend (Boolean) -> WhisperCatalogState = { error("Unexpected catalog access") },
        englishFastPreview: suspend () -> Result<AiSetupPreview> = { error("Unexpected English Fast preview") },
        englishFastDownload: suspend () -> Result<AiModelRecord> = { error("Unexpected English Fast download") },
    ) = AiLabsCalls(
        persistedState = persisted,
        setFeatureEnabled = { _, _ -> mutationResult },
        importModel = { _, _ -> Result.failure(IllegalStateException("unused")) },
        assignModel = { _, _, _ -> mutationResult },
        updateTranscriptionSettings = { _, _ -> mutationResult },
        deleteModel = { mutationResult },
        clearCaches = clearCaches,
        previewSetup = { _, _, whisper -> preview(whisper) },
        downloadModel = { _, whisper -> download(whisper) },
        loadWhisperCatalog = catalog,
        setCacheTranscripts = { mutationResult },
        upsertCustomStyle = { mutationResult },
        deleteCustomStyle = { mutationResult },
        setTranslationTarget = { _, _ -> mutationResult },
        previewEnglishFastDownload = englishFastPreview,
        downloadEnglishFastModel = englishFastDownload,
    )

    private fun model(idCharacter: Char) =
        AiModelRecord(
            id = idCharacter.toString().repeat(64),
            displayName = "Whisper model",
            sizeBytes = 1_024,
            format = AiModelFormat.WHISPER_GGML,
            capabilities = setOf(AiModelCapability.TRANSCRIPTION),
            metadata = AiModelMetadata(architecture = "whisper", quantization = "q4", maximumAudioSeconds = 900),
            importedAtEpochMillis = 1,
        )
}
