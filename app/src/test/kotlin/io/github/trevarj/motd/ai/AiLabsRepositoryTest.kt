package io.github.trevarj.motd.ai

import android.net.Uri
import android.os.CancellationSignal
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.trevarj.motd.ai.nemotron.nemotronLocales
import io.github.trevarj.motd.ui.chat.dictationConfiguration
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.GZIPOutputStream

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class AiLabsRepositoryTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private val names = AtomicInteger()

    @Test
    fun `defaults are disabled and transient progress is never persisted`() =
        runTest {
            val fixture = fixture()
            assertEquals(AiLabsState(), fixture.repository.state.first())

            val progress = mutableListOf<Long>()
            val model =
                fixture.repository
                    .importModel(fixture.source.add(whisper(1), "tiny.bin"), AiModelCapability.TRANSCRIPTION) { copied, _ ->
                        progress += copied
                    }.getOrThrow()

            val state =
                fixture.repository.state.first {
                    it.models.any { record -> record.id == model.id } && it.importState is AiImportState.Idle
                }
            assertTrue(state.enabledFeatures.isEmpty())
            assertTrue(progress.first() == 0L && progress.last() == whisper(1).size.toLong())
            assertTrue(state.importState is AiImportState.Idle)
            val persisted = fixture.store.data.first()[stringPreferencesKey("state_v1")]
            assertNotNull(persisted)
            assertFalse(persisted!!.contains("importState"))
        }

    @Test
    fun `recommended voice checks space before download and verifies size and digest before inspection`() =
        runTest {
            val expected = whisper(14)
            val artifact = AiModelArtifact("https://huggingface.co/test/voice.bin", expected.size.toLong(), expected.sha256())
            var response = whisper(15)
            var requests = 0
            val fixture =
                fixture(voiceArtifact = artifact) { url, _ ->
                    assertEquals(artifact.url, url)
                    requests++
                    ByteArrayInputStream(response)
                }
            var inspections = 0
            fixture.runtime.onInspect = { _, _ -> inspections++ }
            val voice = AiModelCapability.TRANSCRIPTION
            fixture.space.bytes = expected.size + 3L
            val preview = fixture.repository.previewSetup(voice, null).getOrThrow()
            assertFalse(preview.hasSpace)
            assertEquals(AiLabsFailureKind.INSUFFICIENT_SPACE, fixture.repository.downloadRecommendedModel(voice).failureKind())
            assertEquals(0, requests)
            fixture.space.bytes++
            assertTrue(
                fixture.repository
                    .previewSetup(voice, null)
                    .getOrThrow()
                    .hasSpace,
            )
            assertEquals(0, requests)
            for (invalid in listOf(whisper(15), expected.copyOf(8), expected.copyOf(20))) {
                response = invalid
                assertEquals(AiLabsFailureKind.CHECKSUM_MISMATCH, fixture.repository.downloadRecommendedModel(voice).failureKind())
            }
            assertEquals(0, inspections)
            assertTrue(fixture.modelFiles().isEmpty())
            assertTrue(fixture.temporaryFiles().isEmpty())
            response = expected
            val installed = fixture.repository.downloadRecommendedModel(voice).getOrThrow()
            assertEquals(expected.sha256(), installed.id)
            assertEquals(1, inspections)
            val state = fixture.repository.state.first { it.models.isNotEmpty() }
            assertTrue(state.enabledFeatures.isEmpty())
            assertTrue(state.assignments.isEmpty())
            assertNotNull(state.transcriptionSettingsFor(installed.id))
            assertTrue(fixture.repository.importModel(fixture.source.add(whisper(15)), voice).isSuccess)
        }

    @Test
    fun `catalog Whisper checks the selected pin and native metadata without replacing active voice`() =
        runTest {
            val bytes = whisper(29)
            val model = WhisperCatalogModel("ggml-tiny-q5_1.bin", "a".repeat(40), bytes.size.toLong(), bytes.sha256(), 1536, 3072)
            var response = whisper(28)
            val requests = mutableListOf<String>()
            val fixture =
                fixture { url, _ ->
                    requests += url
                    ByteArrayInputStream(response)
                }
            val repo = fixture.repository
            val voice = AiFeature.TRANSCRIPTION
            val active = repo.importModel(fixture.source.add(whisper(27)), voice.requiredCapability).getOrThrow()
            repo.assignModel(voice, active.id, enable = true).getOrThrow()
            val preview = repo.previewSetup(voice.requiredCapability, null, model).getOrThrow()
            assertEquals(model.file, preview.displayName)
            assertEquals(bytes.size.toLong(), preview.sizeBytes)
            assertTrue(requests.isEmpty())

            var probes = 0
            fixture.runtime.onInspect = { file, capability ->
                assertEquals(voice.requiredCapability, capability)
                assertTrue(bytes.contentEquals(file.readBytes()))
                probes++
            }
            assertEquals(AiLabsFailureKind.CHECKSUM_MISMATCH, repo.downloadWhisperModel(model).failureKind())
            assertEquals(0, probes)
            response = bytes
            assertEquals(AiLabsFailureKind.UNSUPPORTED_ARCHITECTURE, repo.downloadWhisperModel(model).failureKind())
            assertFalse(repo.modelFile(model.sha256).exists())
            fixture.runtime.transcriptionMetadata = AiModelMetadata(architecture = "tiny", quantization = "q5_1", isMultilingual = true)
            val added = repo.downloadWhisperModel(model).getOrThrow()
            assertEquals(2, probes)
            assertEquals(setOf("https://huggingface.co/ggerganov/whisper.cpp/resolve/${model.commit}/${model.file}"), requests.toSet())
            assertEquals(model.sha256, added.id)
            assertEquals(model.displayName, added.displayName)
            val installed = repo.textToolsConfiguration()!!.state
            assertTrue(installed.isModelReadyFor(added, voice))
            assertFalse(installed.isModelReadyFor(added, AiFeature.DICTATION))
            assertEquals(active.id, installed.assignedModelId(voice))
            assertEquals(setOf(voice), installed.enabledFeatures)
            assertTrue(fixture.temporaryFiles().isEmpty())
        }

    @Test
    fun `Nemotron is an authenticated opt-in dictation pack independent of shared TinyASR`() =
        runTest {
            val bytes = gguf(67)
            val pack = AiModelArtifact.Nemotron.copy(sizeBytes = bytes.size.toLong(), sha256 = bytes.sha256())
            val (english, responses) = englishFastDownload(byteArrayOf(0x54, 0x5a, 0x46, 0x01), byteArrayOf(0x02, 0x03))
            var response = gguf(66)
            var requests = 0
            val fixture =
                fixture(nemotronArtifact = pack, englishFastArtifact = english) { url, _ ->
                    if (url == pack.url) {
                        requests++
                        ByteArrayInputStream(response)
                    } else {
                        ByteArrayInputStream(responses.getValue(url))
                    }
                }
            val repo = fixture.repository
            val dictate = AiFeature.DICTATION
            val voice = AiFeature.TRANSCRIPTION
            fixture.runtime.transcriptionMetadata = englishFastMetadata()
            val tiny = repo.downloadEnglishFastModel().getOrThrow()
            repo.assignModel(voice, tiny.id, enable = true).getOrThrow()
            repo.assignModel(dictate, tiny.id, enable = true).getOrThrow()
            val prior = repo.textToolsConfiguration()!!.state

            val capability = AiModelCapability.DICTATION
            fixture.space.bytes = pack.sizeBytes + 3
            val preview = repo.previewSetup(capability, null).getOrThrow()
            assertEquals(pack.fileName, preview.displayName)
            assertFalse(preview.hasSpace)
            assertEquals(AiLabsFailureKind.INSUFFICIENT_SPACE, repo.downloadRecommendedModel(capability).failureKind())
            assertEquals(0, requests)
            fixture.space.bytes = Long.MAX_VALUE
            assertEquals(AiLabsFailureKind.UNSUPPORTED_ROLE, repo.importModel(fixture.source.add(bytes), capability).failureKind())
            assertEquals(AiLabsFailureKind.UNSUPPORTED_ROLE, repo.importModel(fixture.source.add(bytes), voice.requiredCapability).failureKind())
            val probes = mutableListOf<AiModelCapability>()
            fixture.runtime.onInspect = { _, role -> probes += role }
            assertEquals(AiLabsFailureKind.CHECKSUM_MISMATCH, repo.downloadRecommendedModel(capability).failureKind())
            assertTrue(probes.isEmpty())
            response = bytes
            assertEquals(AiLabsFailureKind.UNSUPPORTED_ARCHITECTURE, repo.downloadRecommendedModel(capability).failureKind())
            assertFalse(repo.modelFile(pack.sha256).exists())
            fixture.runtime.transcriptionMetadata = NEMOTRON_METADATA
            val installed = repo.downloadRecommendedModel(capability).getOrThrow()
            assertEquals(listOf(capability, capability), probes)
            assertEquals(pack.sha256, installed.id)
            assertEquals(AiModelFormat.NEMOTRON_GGUF, installed.format)
            assertTrue(fixture.temporaryFiles().isEmpty())
            val downloaded = repo.textToolsConfiguration()!!.state
            assertEquals(prior.assignments, downloaded.assignments)
            assertEquals(prior.enabledFeatures, downloaded.enabledFeatures)
            assertEquals("auto", downloaded.transcriptionSettingsFor(installed.id)?.language)
            assertEquals(AiLabsFailureKind.MODEL_NOT_READY, repo.assignModel(voice, installed.id).failureKind())
            assertEquals(AiLabsFailureKind.MODEL_NOT_READY, repo.assignModel(AiFeature.TEXT_TOOLS, installed.id).failureKind())

            repo.assignModel(dictate, installed.id).getOrThrow()
            repo.updateTranscriptionSettings(installed.id, TranscriptionSettings(language = " es-us ", cpuThreads = 8)).getOrThrow()
            for (code in listOf("es", "el-GR", "lt-LT", "lv-LV", "mt-MT", "sl-SI", "he-IL", "th-TH", "nn-NO")) {
                assertEquals(AiLabsFailureKind.INVALID_SETTINGS, repo.updateTranscriptionSettings(installed.id, TranscriptionSettings(language = code)).failureKind())
            }
            assertEquals(AiLabsFailureKind.INVALID_SETTINGS, repo.updateTranscriptionSettings(installed.id, TranscriptionSettings(initialPrompt = "hint")).failureKind())
            repo.reconcile().getOrThrow()
            val selected = repo.textToolsConfiguration()!!.state
            assertEquals(tiny.id, selected.assignedModelId(voice))
            assertEquals(prior.transcriptionSettingsFor(tiny.id), selected.transcriptionSettingsFor(tiny.id))
            val configuration = checkNotNull(selected.dictationConfiguration())
            assertEquals(installed.id, configuration.modelId)
            assertEquals(capability, configuration.capability)
            assertEquals(TranscriptionSettings(language = "es-US", cpuThreads = 4), configuration.settings)
            repo.assignModel(dictate, tiny.id).getOrThrow()
            assertEquals(prior.dictationConfiguration(), repo.textToolsConfiguration()!!.state.dictationConfiguration())
            repo.assignModel(dictate, installed.id).getOrThrow()
            assertEquals(configuration, repo.textToolsConfiguration()!!.state.dictationConfiguration())
            repo.deleteModel(installed.id).getOrThrow()
            val remaining = repo.textToolsConfiguration()!!.state
            assertEquals(setOf(voice), remaining.enabledFeatures)
            assertEquals(tiny.id, remaining.assignedModelId(voice))
            assertNull(remaining.dictationConfiguration())
            assertNull(remaining.transcriptionSettingsFor(installed.id))
        }

    @Test
    fun `Nemotron locale prompts cover both published tiers without accepting Whisper-only choices`() {
        val prompts =
            """
            en-US en-GB es-US es-ES fr-FR fr-CA it-IT pt-BR pt-PT nl-NL de-DE tr-TR ru-RU ar-AR hi-IN ja-JP ko-KR vi-VN uk-UA
            pl-PL sv-SE cs-CZ nb-NO da-DK bg-BG fi-FI hr-HR sk-SK zh-CN hu-HU ro-RO et-EE
            """.trimIndent().split(Regex("\\s+")).toSet()
        assertEquals(prompts, nemotronLocales)
        for (code in prompts + "auto") {
            val settings = TranscriptionSettings(language = code.lowercase())
            assertEquals(code, settings.normalizedLanguage(NEMOTRON_METADATA))
            assertEquals(code, settings.clampedTo(NEMOTRON_METADATA).language)
        }
        assertNull(TranscriptionSettings(language = "en-US").normalizedLanguage(AiModelMetadata("whisper", "q5", isMultilingual = true)))
    }

    @Test
    fun `English Fast verifies both parts and persists a fixed English model selectable alongside Whisper`() =
        runTest {
            val speech = byteArrayOf(0x54, 0x5a, 0x46, 0x01, 0x14, 0x15)
            val vad = byteArrayOf(0x01, 0x02, 0x03, 0x04)
            val expected = speech + vad
            val (artifact, responses) = englishFastDownload(speech, vad)
            val requests = mutableListOf<String>()
            val fixture =
                fixture(englishFastArtifact = artifact) { url, _ ->
                    requests += url
                    ByteArrayInputStream(responses.getValue(url))
                }
            val repo = fixture.repository
            val voice = AiFeature.TRANSCRIPTION
            fixture.runtime.transcriptionMetadata = englishFastMetadata()
            fixture.runtime.onInspect = { file, _ -> assertEquals(expected.toList(), file.readBytes().toList()) }

            fixture.space.bytes = expected.size + 3L
            val preview = repo.previewEnglishFastDownload().getOrThrow()
            assertFalse(preview.hasSpace)
            assertEquals(expected.size.toLong(), preview.sizeBytes)
            assertEquals(AiModelArtifact.WhisperBase.fileName, repo.previewSetup(voice.requiredCapability, null).getOrThrow().displayName)
            assertEquals(AiLabsFailureKind.INSUFFICIENT_SPACE, repo.downloadEnglishFastModel().failureKind())
            assertTrue(requests.isEmpty())
            fixture.space.bytes++

            val model = repo.downloadEnglishFastModel().getOrThrow()
            assertEquals(artifact.parts.map { it.url }, requests)
            assertEquals(AiModelFormat.TINYASR_ENGLISH, model.format)
            assertEquals(englishFastMetadata(), model.metadata)
            assertEquals(expected.sha256(), model.id)
            assertEquals(expected.toList(), repo.modelFile(model.id).readBytes().toList())
            assertTrue(fixture.temporaryFiles().isEmpty())
            val installed = repo.textToolsConfiguration()!!.state
            assertNull(installed.assignedModelId(voice))
            assertEquals(TranscriptionSettings(language = "en", cpuThreads = 4), installed.transcriptionSettingsFor(model.id))

            repo.assignModel(voice, model.id, enable = true).getOrThrow()
            val incompatibleSettings =
                listOf(
                    TranscriptionSettings(),
                    TranscriptionSettings(language = "uk"),
                    TranscriptionSettings(language = "en", initialPrompt = " "),
                )
            for (candidate in incompatibleSettings) {
                assertEquals(AiLabsFailureKind.INVALID_SETTINGS, repo.updateTranscriptionSettings(model.id, candidate).failureKind())
            }
            repo.updateTranscriptionSettings(model.id, TranscriptionSettings(language = " EN ", cpuThreads = 20)).getOrThrow()
            assertEquals(TranscriptionSettings(language = "en", cpuThreads = 4), repo.textToolsConfiguration()!!.state.transcriptionSettingsFor(model.id))

            fixture.runtime.transcriptionMetadata = null
            fixture.runtime.onInspect = { _, _ -> }
            fixture.runtime.isMultilingual = false
            fixture.space.bytes = Long.MAX_VALUE
            val whisperModel = repo.importModel(fixture.source.add(whisper(51)), voice.requiredCapability).getOrThrow()
            repo.assignModel(voice, whisperModel.id, enable = true).getOrThrow()
            val whisperSettings = repo.textToolsConfiguration()!!.state.transcriptionSettingsFor(whisperModel.id)
            assertEquals("auto", whisperSettings?.language)
            repo.assignModel(voice, model.id, enable = true).getOrThrow()
            repo.reconcile().getOrThrow()
            val active = repo.textToolsConfiguration()!!.state
            assertEquals(model.id, active.assignedModelId(voice))
            assertTrue(voice in active.enabledFeatures)

            val unapproved = model.copy(id = "f".repeat(64))
            fixture.store.edit { it[stringPreferencesKey("state_v1")] = Json.encodeToString(active.copy(models = active.models + unapproved)) }
            val restoredModels = repo.textToolsConfiguration()!!.state.models
            assertEquals(setOf(model.id, whisperModel.id), restoredModels.map { it.id }.toSet())
            repo.deleteModel(model.id).getOrThrow()
            val remaining = repo.textToolsConfiguration()!!.state
            assertEquals(listOf(whisperModel), remaining.models)
            assertFalse(voice in remaining.enabledFeatures)
            assertFalse(repo.modelFile(model.id).exists())
        }

    @Test
    fun `legacy dictation migrates only effective access and remains independent across edits`() =
        runTest {
            val voice = AiFeature.TRANSCRIPTION
            val dictate = AiFeature.DICTATION
            val (artifact, responses) = englishFastDownload(byteArrayOf(0x54, 0x5a, 0x46, 0x01), byteArrayOf(0x02, 0x03))
            val seed = fixture(englishFastArtifact = artifact) { url, _ -> ByteArrayInputStream(responses.getValue(url)) }
            val whisper = seed.repository.importModel(seed.source.add(whisper(41)), voice.requiredCapability).getOrThrow()
            seed.repository.assignModel(voice, whisper.id, enable = true).getOrThrow()
            seed.runtime.transcriptionMetadata = englishFastMetadata()
            val tiny = seed.repository.downloadEnglishFastModel().getOrThrow()
            val legacy = seed.repository.textToolsConfiguration()!!.state
            assertEquals(setOf(voice), legacy.enabledFeatures)
            assertNull(legacy.assignedModelId(dictate))

            suspend fun migrate(state: AiLabsState): AiLabsRepository {
                val restored = fixture(englishFastArtifact = artifact)
                restored.store.edit { it[stringPreferencesKey("state_v1")] = Json.encodeToString(state) }
                return restored.repository
            }

            val off = migrate(legacy.copy(enabledFeatures = emptySet()))
            off.setFeatureEnabled(voice, true).getOrThrow()
            assertEquals(setOf(voice), off.textToolsConfiguration()!!.state.enabledFeatures)
            val bad = AiTranscriptionSettingsRecord(tiny.id, TranscriptionSettings(language = "de"))
            assertEquals(setOf(voice), migrate(legacy.copy(transcriptionSettings = listOf(bad))).textToolsConfiguration()!!.state.enabledFeatures)
            assertEquals(setOf(voice), migrate(legacy.copy(models = listOf(whisper))).textToolsConfiguration()!!.state.enabledFeatures)

            val repo = migrate(legacy)
            val migrated = repo.state.first { voice in it.enabledFeatures }
            assertEquals(setOf(voice, dictate), migrated.enabledFeatures)
            assertEquals(whisper.id, migrated.assignedModelId(voice))
            assertEquals(tiny.id, migrated.assignedModelId(dictate))
            assertEquals(AiLabsFailureKind.MODEL_NOT_READY, repo.assignModel(dictate, whisper.id).failureKind())
            repo.setFeatureEnabled(dictate, false).getOrThrow()
            assertEquals(setOf(voice), repo.textToolsConfiguration()!!.state.enabledFeatures)
            repo.assignModel(voice, tiny.id).getOrThrow()
            val shared = repo.textToolsConfiguration()!!.state
            assertEquals(setOf(voice), shared.enabledFeatures)
            assertEquals(tiny.id, shared.assignedModelId(dictate))
            assertEquals(tiny.id, shared.assignedModelId(voice))
            repo.setFeatureEnabled(dictate, true).getOrThrow()
            repo.setFeatureEnabled(voice, false).getOrThrow()
            repo.assignModel(voice, whisper.id).getOrThrow()
            val independent = repo.textToolsConfiguration()!!.state
            assertEquals(setOf(dictate), independent.enabledFeatures)
            assertEquals(tiny.id, independent.assignedModelId(dictate))
            assertEquals(whisper.id, independent.assignedModelId(voice))
            repo.assignModel(voice, tiny.id, enable = true).getOrThrow()
            repo.deleteModel(tiny.id).getOrThrow()
            val removed = repo.textToolsConfiguration()!!.state
            assertTrue(removed.assignments.isEmpty())
            assertTrue(removed.enabledFeatures.isEmpty())
            assertEquals(listOf(whisper), removed.models)
        }

    @Test
    fun `English Fast rejects changed digest and part bounds before committing any files`() =
        runTest {
            val speech = byteArrayOf(0x54, 0x5a, 0x46, 0x01, 0x14, 0x15)
            val vad = byteArrayOf(0x01, 0x02, 0x03, 0x04)
            val (correctArtifact, correctResponses) = englishFastDownload(speech, vad)
            val wrongDigest = correctArtifact.copy(integrity = correctArtifact.integrity.copy(sha256 = "f".repeat(64)))
            val second = correctArtifact.parts.last()
            val trailingBytes = correctResponses + (second.url to (correctResponses.getValue(second.url) + byteArrayOf(0)))
            val oversizedPart = correctArtifact.copy(parts = listOf(correctArtifact.parts.first(), second.copy(unpackedBytes = second.unpackedBytes - 1)))
            for ((artifact, responses) in listOf(wrongDigest to correctResponses, correctArtifact to trailingBytes, oversizedPart to correctResponses)) {
                val fixture = fixture(englishFastArtifact = artifact) { url, _ -> ByteArrayInputStream(responses.getValue(url)) }
                var inspections = 0
                fixture.runtime.onInspect = { _, _ -> inspections++ }

                assertEquals(AiLabsFailureKind.CHECKSUM_MISMATCH, fixture.repository.downloadEnglishFastModel().failureKind())
                assertEquals(0, inspections)
                assertTrue(fixture.diskSnapshot().isEmpty())
                assertTrue(
                    fixture.repository
                        .textToolsConfiguration()!!
                        .state.models
                        .isEmpty(),
                )
            }

            val fixture =
                fixture(englishFastArtifact = correctArtifact) { url, _ ->
                    ByteArrayInputStream(correctResponses.getValue(url))
                }
            assertEquals(AiLabsFailureKind.UNSUPPORTED_ARCHITECTURE, fixture.repository.downloadEnglishFastModel().failureKind())
            assertTrue(fixture.diskSnapshot().isEmpty())
            fixture.runtime.transcriptionMetadata = englishFastMetadata()
            fixture.store.failUpdates = true
            assertEquals(AiLabsFailureKind.PERSISTENCE, fixture.repository.downloadEnglishFastModel().failureKind())
            assertTrue(fixture.diskSnapshot().isEmpty())
        }

    @Test
    fun `raw GitHub URLs outside the exact English Fast pins are rejected before connecting`() {
        val pinned =
            AiEnglishFastArtifact.Pinned.parts
                .first()
                .url
        val attemptedHosts = mutableListOf<String>()
        val forbidden =
            listOf(
                "$pinned?raw=1",
                pinned.replace("70ba462fabf7683f1da0252f8223a94396aca4f6", "main"),
                pinned.replace("raw.githubusercontent.com", "raw.githubusercontent.com.example.org"),
                pinned.replace("https://", "http://"),
            )
        for (url in forbidden) {
            val result = runCatching { openModelDownload(url, onHop = { attemptedHosts += it }).close() }
            assertEquals(AiLabsFailureKind.NETWORK, result.failureKind())
        }
        assertTrue(attemptedHosts.isEmpty())
    }

    @Test
    fun `translation attachments reject wrong hosts and paths before connecting`() {
        val attemptedHosts = mutableListOf<String>()
        val host = "firefox-settings-attachments.cdn.mozilla.net"
        val forbidden =
            listOf(
                "https://$host.example.org/main-workspace/translations-models/model.bin",
                "https://$host/main-workspace/other/model.bin",
                "http://$host/main-workspace/translations-models/model.bin",
                "https://huggingface.co/main-workspace/translations-models/model.bin",
            )
        for (url in forbidden) {
            val result = runCatching { openModelDownload(url, mozillaAttachment = true, onHop = { attemptedHosts += it }).close() }
            assertEquals(AiLabsFailureKind.NETWORK, result.failureKind())
        }
        assertTrue(attemptedHosts.isEmpty())
    }

    @Test
    fun `cancelling English Fast while opening the second gzip body removes the staged concatenation`() =
        runTest {
            val (artifact, responses) = englishFastDownload(byteArrayOf(0x54, 0x5a, 0x46, 0x01), byteArrayOf(0x02, 0x03))
            val blocked = BlockingInputStream()
            val signal = AtomicReference<CancellationSignal>()
            val fixture =
                fixture(ioDispatcher = Dispatchers.IO, englishFastArtifact = artifact) { url, cancellationSignal ->
                    if (url == artifact.parts.last().url) {
                        signal.set(cancellationSignal)
                        blocked
                    } else {
                        ByteArrayInputStream(responses.getValue(url))
                    }
                }
            val request = launch(start = CoroutineStart.UNDISPATCHED) { fixture.repository.downloadEnglishFastModel().getOrThrow() }

            assertTrue(blocked.awaitRead())
            assertEquals(artifact.parts.first().unpackedBytes, fixture.temporaryFiles().single().length())
            request.cancelAndJoin()

            assertTrue(blocked.closed.get())
            assertTrue(signal.get().isCanceled)
            assertTrue(fixture.diskSnapshot().isEmpty())
            assertTrue(
                fixture.repository
                    .textToolsConfiguration()!!
                    .state.models
                    .isEmpty(),
            )
        }

    @Test
    fun `use and enable validates before committing both fields and keeps settings when switching`() =
        runTest {
            val fixture = fixture()
            val repo = fixture.repository
            val feature = AiFeature.TRANSCRIPTION
            val first = repo.importModel(fixture.source.add(whisper(17)), feature.requiredCapability).getOrThrow()
            val other = repo.importModel(fixture.source.add(whisper(18)), feature.requiredCapability).getOrThrow()
            val hints = TranscriptionSettings(language = "de", initialPrompt = "Server", cpuThreads = 1)
            repo.updateTranscriptionSettings(first.id, hints).getOrThrow()
            assertEquals(AiLabsFailureKind.MODEL_NOT_READY, repo.assignModel(AiFeature.TEXT_TOOLS, first.id, enable = true).failureKind())
            fixture.store.failUpdates = true
            assertEquals(AiLabsFailureKind.PERSISTENCE, repo.assignModel(feature, first.id, enable = true).failureKind())
            fixture.store.failUpdates = false
            val untouched = repo.textToolsConfiguration()!!.state
            assertNull(untouched.assignedModelId(feature))
            assertTrue(untouched.enabledFeatures.isEmpty())
            var writes = 0
            fixture.store.beforeUpdate = { writes++ }
            repo.assignModel(feature, first.id, enable = true).getOrThrow()
            assertEquals(1, writes)
            assertEquals(setOf(feature), repo.textToolsConfiguration()!!.state.enabledFeatures)
            repo.assignModel(feature, other.id, enable = true).getOrThrow()
            assertEquals(other.id, repo.textToolsConfiguration()!!.state.assignedModelId(feature))
            repo.assignModel(feature, first.id, enable = true).getOrThrow()
            val restored = repo.textToolsConfiguration()!!.state
            assertEquals(first.id, restored.assignedModelId(feature))
            assertEquals(hints, restored.transcriptionSettingsFor(first.id))
            assertEquals(setOf(feature), restored.enabledFeatures)
        }

    @Test
    fun `legacy blank instructions remain editable without allowing a new blank style`() =
        runTest {
            val fixture = fixture()
            val style = AiCustomStyle("00000000-0000-0000-0000-000000000027", "Legacy", " \t ")
            fixture.store.edit { it[stringPreferencesKey("state_v1")] = Json.encodeToString(AiLabsState(customStyles = listOf(style))) }
            val repo = fixture.repository
            repo.setCacheTranscripts(false).getOrThrow()
            assertEquals(listOf(style), repo.textToolsConfiguration()!!.state.customStyles)
            assertEquals(AiLabsFailureKind.INVALID_SETTINGS, repo.upsertCustomStyle(style).failureKind())
            val fixed = style.copy(instruction = "Stay brief.", favorite = true)
            repo.upsertCustomStyle(fixed).getOrThrow()
            assertEquals(listOf(fixed), repo.textToolsConfiguration()!!.state.customStyles)
        }

    @Test
    fun `Whisper imports keep app-owned weights and voice settings`() =
        runTest {
            val fixture = fixture(now = 1_234L)
            val speech =
                fixture.repository
                    .importModel(fixture.source.add(whisper(3), "speech.bin"), AiModelCapability.TRANSCRIPTION)
                    .getOrThrow()

            assertEquals(AiModelFormat.WHISPER_GGML, speech.format)
            assertEquals(1_234L, speech.importedAtEpochMillis)
            val state = fixture.repository.state.first { it.models.size == 1 }
            assertNotNull(state.transcriptionSettingsFor(speech.id))
            assertTrue(whisper(3).contentEquals(fixture.repository.modelFile(speech.id).readBytes()))
            assertTrue(fixture.temporaryFiles().isEmpty())
        }

    @Test
    fun `same SHA is physically deduplicated without resetting voice settings or assignment`() =
        runTest {
            val fixture = fixture()
            val uri = fixture.source.add(whisper(4), "speech.bin")
            val first = fixture.repository.importModel(uri, AiModelCapability.TRANSCRIPTION).getOrThrow()
            val settings = TranscriptionSettings(language = "ja", initialPrompt = "IRC", cpuThreads = 1)
            fixture.repository.updateTranscriptionSettings(first.id, settings).getOrThrow()
            fixture.repository.assignModel(AiFeature.TRANSCRIPTION, first.id).getOrThrow()
            fixture.repository.setFeatureEnabled(AiFeature.TRANSCRIPTION, true).getOrThrow()

            val duplicate = fixture.repository.importModel(uri, AiModelCapability.TRANSCRIPTION).getOrThrow()
            val state = fixture.repository.state.first { AiFeature.TRANSCRIPTION in it.enabledFeatures }
            assertEquals(first.id, duplicate.id)
            assertEquals(listOf(first.id), state.models.map { it.id })
            assertEquals(first.id, state.assignedModelId(AiFeature.TRANSCRIPTION))
            assertEquals(settings, state.transcriptionSettingsFor(first.id))
            assertEquals(1, fixture.modelFiles().size)
            assertTrue(whisper(4).contentEquals(fixture.repository.modelFile(first.id).readBytes()))
        }

    @Test
    fun `failed oversized out-of-space cancelled and persistence-failed imports are atomic`() =
        runTest {
            val fixture = fixture(maximumBytes = 24)
            val baseline =
                fixture.repository
                    .importModel(fixture.source.add(whisper(5), "kept.bin"), AiModelCapability.TRANSCRIPTION)
                    .getOrThrow()
            val committedState =
                fixture.repository.state.first {
                    it.models.singleOrNull()?.id == baseline.id && it.importState is AiImportState.Idle
                }
            val committedFiles = fixture.diskSnapshot()

            fixture.runtime.inspectFailure = AiRuntimeException(AiRuntimeFailure.CORRUPT_MODEL)
            assertEquals(
                AiLabsFailureKind.CORRUPT_MODEL,
                fixture.repository
                    .importModel(fixture.source.add(whisper(6), "bad.bin"), AiModelCapability.TRANSCRIPTION)
                    .failureKind(),
            )
            fixture.runtime.inspectFailure = null
            fixture.assertUnchanged(committedState, committedFiles)

            assertEquals(
                AiLabsFailureKind.TOO_LARGE,
                fixture.repository
                    .importModel(fixture.source.add(whisper(7, 40), "huge.bin"), AiModelCapability.TRANSCRIPTION)
                    .failureKind(),
            )
            fixture.assertUnchanged(committedState, committedFiles)

            fixture.space.bytes = 3
            assertEquals(
                AiLabsFailureKind.INSUFFICIENT_SPACE,
                fixture.repository
                    .importModel(fixture.source.add(whisper(8), "no-space.bin"), AiModelCapability.TRANSCRIPTION)
                    .failureKind(),
            )
            fixture.space.bytes = Long.MAX_VALUE
            fixture.assertUnchanged(committedState, committedFiles)

            fixture.store.failUpdates = true
            assertEquals(
                AiLabsFailureKind.PERSISTENCE,
                fixture.repository
                    .importModel(fixture.source.add(whisper(9), "store-fails.bin"), AiModelCapability.TRANSCRIPTION)
                    .failureKind(),
            )
            fixture.store.failUpdates = false
            fixture.assertUnchanged(committedState, committedFiles)

            lateinit var request: kotlinx.coroutines.Job
            request =
                launch(start = CoroutineStart.LAZY) {
                    fixture.repository.importModel(
                        fixture.source.add(whisper(10, 20), "cancel.bin"),
                        AiModelCapability.TRANSCRIPTION,
                    ) { copied, _ ->
                        if (copied > 0) request.cancel()
                    }
                }
            request.start()
            request.join()
            assertTrue(request.isCancelled)
            fixture.assertUnchanged(committedState, committedFiles)
            assertTrue(fixture.temporaryFiles().isEmpty())
        }

    @Test
    fun `reclaimed storage is rechecked and losing it mid-import preserves installed models`() =
        runTest {
            val fixture = fixture()
            fixture.space.bytes = 3
            fixture.space.allocate = { required -> fixture.space.bytes = required + 12 }
            val baseline =
                fixture.repository
                    .importModel(fixture.source.add(whisper(27)), AiModelCapability.TRANSCRIPTION)
                    .getOrThrow()
            val committedState =
                fixture.repository.state.first {
                    it.models.singleOrNull()?.id == baseline.id && it.importState is AiImportState.Idle
                }
            val committedFiles = fixture.diskSnapshot()
            assertTrue(whisper(27).contentEquals(fixture.repository.modelFile(baseline.id).readBytes()))

            // Another writer can consume the reclaimed space before our next physical check.
            fixture.space.allocate = {}
            assertEquals(
                AiLabsFailureKind.INSUFFICIENT_SPACE,
                fixture.repository
                    .importModel(fixture.source.add(whisper(28)), AiModelCapability.TRANSCRIPTION) { copied, _ ->
                        if (copied > 0) fixture.space.bytes = 4
                    }.failureKind(),
            )
            fixture.assertUnchanged(committedState, committedFiles)
        }

    @Test
    fun `provider permission open and read failures have safe distinct kinds`() =
        runTest {
            val fixture = fixture()
            val denied = fixture.source.add { throw SecurityException("secret uri") }
            val missing = fixture.source.add { throw FileNotFoundException("secret path") }
            val unreadable =
                fixture.source.add {
                    object : InputStream() {
                        override fun read(): Int = throw IOException("secret provider")
                    }
                }

            assertEquals(
                AiLabsFailureKind.SOURCE_PERMISSION,
                fixture.repository.importModel(denied, AiModelCapability.TRANSCRIPTION).failureKind(),
            )
            assertEquals(
                AiLabsFailureKind.SOURCE_OPEN,
                fixture.repository.importModel(missing, AiModelCapability.TRANSCRIPTION).failureKind(),
            )
            assertEquals(
                AiLabsFailureKind.SOURCE_READ,
                fixture.repository.importModel(unreadable, AiModelCapability.TRANSCRIPTION).failureKind(),
            )
            assertTrue(
                fixture.modelDirectory
                    .listFiles()
                    .orEmpty()
                    .isEmpty(),
            )
        }

    @Test
    fun `cancelling a blocked provider read closes it and releases the mutation lock`() =
        runTest {
            val fixture = fixture(ioDispatcher = Dispatchers.IO)
            val blocked = BlockingInputStream()
            val request =
                launch(start = CoroutineStart.UNDISPATCHED) {
                    fixture.repository
                        .importModel(fixture.source.add { blocked }, AiModelCapability.TRANSCRIPTION)
                        .getOrThrow()
                }

            assertTrue(blocked.awaitRead())
            assertEquals(1, fixture.temporaryFiles().size)
            request.cancelAndJoin()

            assertTrue(blocked.closed.get())
            assertTrue(fixture.source.openWasCancelled)
            assertTrue(fixture.temporaryFiles().isEmpty())
            val imported =
                withContext(Dispatchers.IO) {
                    withTimeout(5_000) {
                        fixture.repository
                            .importModel(fixture.source.add(whisper(20)), AiModelCapability.TRANSCRIPTION)
                            .getOrThrow()
                    }
                }
            assertTrue(fixture.repository.modelFile(imported.id).isFile)
        }

    @Test
    fun `enable requires a compatible assignment and import or assignment never enables`() =
        runTest {
            val fixture = fixture()
            assertEquals(
                AiLabsFailureKind.MODEL_NOT_READY,
                fixture.repository.setFeatureEnabled(AiFeature.TRANSCRIPTION, true).failureKind(),
            )
            val model =
                fixture.repository
                    .importModel(fixture.source.add(whisper(11)), AiModelCapability.TRANSCRIPTION)
                    .getOrThrow()
            assertTrue(
                fixture.repository.state
                    .first { it.models.isNotEmpty() }
                    .enabledFeatures
                    .isEmpty(),
            )
            fixture.repository.assignModel(AiFeature.TRANSCRIPTION, model.id).getOrThrow()
            assertTrue(
                fixture.repository.state
                    .first { it.assignments.isNotEmpty() }
                    .enabledFeatures
                    .isEmpty(),
            )
            fixture.repository.setFeatureEnabled(AiFeature.TRANSCRIPTION, true).getOrThrow()
            assertEquals(
                setOf(AiFeature.TRANSCRIPTION),
                fixture.repository.state
                    .first { it.enabledFeatures.isNotEmpty() }
                    .enabledFeatures,
            )
            fixture.repository.setFeatureEnabled(AiFeature.TRANSCRIPTION, false).getOrThrow()
            assertTrue(
                fixture.repository.state
                    .first { it.enabledFeatures.isEmpty() }
                    .enabledFeatures
                    .isEmpty(),
            )
        }

    @Test
    fun `transcription settings normalize and invalid language or prompt is never ready`() =
        runTest {
            val fixture = fixture()
            val model =
                fixture.repository
                    .importModel(fixture.source.add(whisper(21)), AiModelCapability.TRANSCRIPTION)
                    .getOrThrow()

            fixture.repository.updateTranscriptionSettings(model.id, TranscriptionSettings(language = " YUE ", cpuThreads = 1)).getOrThrow()
            fixture.repository.state.first {
                it.transcriptionSettingsFor(model.id)?.language == "yue"
            }
            fixture.repository.assignModel(AiFeature.TRANSCRIPTION, model.id).getOrThrow()
            fixture.repository.setFeatureEnabled(AiFeature.TRANSCRIPTION, true).getOrThrow()
            val maximumPrompt = "é".repeat(32_768)
            fixture.repository.updateTranscriptionSettings(model.id, TranscriptionSettings(language = "yue", initialPrompt = maximumPrompt, cpuThreads = 1)).getOrThrow()
            val promptReady =
                fixture.repository.state.first {
                    it.transcriptionSettingsFor(model.id)?.initialPrompt == maximumPrompt
                }
            assertTrue(promptReady.isModelReadyFor(model, AiModelCapability.TRANSCRIPTION))

            listOf(
                TranscriptionSettings(language = "not-a-language", cpuThreads = 1),
                TranscriptionSettings(language = "yue", initialPrompt = "embedded\u0000nul", cpuThreads = 1),
                TranscriptionSettings(language = "yue", initialPrompt = "$maximumPrompt!", cpuThreads = 1),
            ).forEach { invalidSettings ->
                assertEquals(
                    AiLabsFailureKind.INVALID_SETTINGS,
                    fixture.repository
                        .updateTranscriptionSettings(model.id, invalidSettings)
                        .failureKind(),
                )
                assertFalse(invalidSettings.isRuntimeCompatible(model.metadata))
            }

            val invalid =
                fixture.repository.state
                    .first { AiFeature.TRANSCRIPTION in it.enabledFeatures }
                    .copy(
                        transcriptionSettings =
                            listOf(
                                AiTranscriptionSettingsRecord(
                                    model.id,
                                    TranscriptionSettings(language = "yue", initialPrompt = "embedded\u0000nul", cpuThreads = 1),
                                ),
                            ),
                    )
            fixture.store.edit {
                it[stringPreferencesKey("state_v1")] = Json.encodeToString(invalid)
            }
            val notReady =
                fixture.repository.state.first {
                    it.transcriptionSettingsFor(model.id)?.initialPrompt == "embedded\u0000nul" &&
                        it.assignments.isEmpty()
                }
            assertFalse(AiFeature.TRANSCRIPTION in notReady.enabledFeatures)
            assertFalse(notReady.isModelReadyFor(model, AiModelCapability.TRANSCRIPTION))
            assertEquals(
                AiLabsFailureKind.MODEL_NOT_READY,
                fixture.repository.assignModel(AiFeature.TRANSCRIPTION, model.id).failureKind(),
            )

            val monolingual = fixture()
            monolingual.runtime.isMultilingual = false
            val english =
                monolingual.repository
                    .importModel(monolingual.source.add(whisper(22)), AiModelCapability.TRANSCRIPTION)
                    .getOrThrow()
            assertEquals(
                AiLabsFailureKind.INVALID_SETTINGS,
                monolingual.repository.updateTranscriptionSettings(english.id, TranscriptionSettings(language = "fr", cpuThreads = 1)).failureKind(),
            )
            monolingual.repository.updateTranscriptionSettings(english.id, TranscriptionSettings(language = " AUTO ", cpuThreads = 1)).getOrThrow()
            val automatic =
                monolingual.repository.state.first {
                    it.transcriptionSettingsFor(english.id)?.language == "auto"
                }
            assertTrue(automatic.isModelReadyFor(english, AiModelCapability.TRANSCRIPTION))
        }

    @Test
    fun `delete unloads first clears linked voice settings and preserves other imports`() =
        runTest {
            val fixture = fixture()
            val selected = fixture.repository.importModel(fixture.source.add(whisper(12)), AiModelCapability.TRANSCRIPTION).getOrThrow()
            val other = fixture.repository.importModel(fixture.source.add(whisper(13)), AiModelCapability.TRANSCRIPTION).getOrThrow()
            fixture.repository.assignModel(AiFeature.TRANSCRIPTION, selected.id).getOrThrow()
            fixture.repository.setFeatureEnabled(AiFeature.TRANSCRIPTION, true).getOrThrow()

            val selectedFile = fixture.repository.modelFile(selected.id)
            fixture.runtime.onUnload = { id -> if (id == selected.id) assertTrue(selectedFile.exists()) }
            fixture.repository.deleteModel(selected.id).getOrThrow()
            val state = fixture.repository.state.first { it.models.map { model -> model.id } == listOf(other.id) }
            assertFalse(selectedFile.exists())
            assertTrue(state.enabledFeatures.isEmpty())
            assertTrue(state.assignments.isEmpty())
            assertEquals(listOf(other.id), state.transcriptionSettings.map { it.modelId })
            assertTrue(fixture.repository.modelFile(other.id).exists())

            fixture.runtime.unloadFailure = IOException()
            assertEquals(AiLabsFailureKind.DELETION, fixture.repository.deleteModel(other.id).failureKind())
            assertTrue(fixture.repository.modelFile(other.id).exists())
            assertEquals(state, fixture.repository.state.first { it.models.size == 1 })
        }

    @Test
    fun `public state clamps persisted voice settings to model runtime limits`() =
        runTest {
            val fixture = fixture(availableProcessors = 8)
            val model = fixture.repository.importModel(fixture.source.add(whisper(15)), AiModelCapability.TRANSCRIPTION).getOrThrow()
            val current = fixture.repository.state.first { it.models.singleOrNull()?.id == model.id }
            fixture.store.edit {
                it[stringPreferencesKey("state_v1")] =
                    Json.encodeToString(
                        current.copy(
                            transcriptionSettings =
                                listOf(
                                    AiTranscriptionSettingsRecord(
                                        model.id,
                                        TranscriptionSettings(language = " FR ", initialPrompt = "IRC", cpuThreads = 99),
                                    ),
                                ),
                        ),
                    )
            }

            val clamped =
                fixture.repository.state.first {
                    it.transcriptionSettingsFor(model.id)?.language == "fr"
                }
            assertEquals(
                TranscriptionSettings(language = "fr", initialPrompt = "IRC", cpuThreads = 2),
                clamped.transcriptionSettingsFor(model.id),
            )
        }

    @Test
    fun `reconcile removes invalid voice files and temporaries but retains unregistered weights`() =
        runTest {
            val fixture = fixture()
            val missing = fixture.repository.importModel(fixture.source.add(whisper(16)), AiModelCapability.TRANSCRIPTION).getOrThrow()
            val corrupt = fixture.repository.importModel(fixture.source.add(whisper(17)), AiModelCapability.TRANSCRIPTION).getOrThrow()
            val kept = fixture.repository.importModel(fixture.source.add(whisper(18)), AiModelCapability.TRANSCRIPTION).getOrThrow()
            fixture.repository.assignModel(AiFeature.TRANSCRIPTION, kept.id).getOrThrow()
            fixture.repository.setFeatureEnabled(AiFeature.TRANSCRIPTION, true).getOrThrow()

            assertTrue(fixture.repository.modelFile(missing.id).delete())
            fixture.repository.modelFile(corrupt.id).writeBytes(ByteArray(corrupt.sizeBytes.toInt()))
            val orphanBytes = gguf(19)
            File(fixture.modelDirectory, "${orphanBytes.sha256()}.model").writeBytes(orphanBytes)
            File(fixture.modelDirectory, ".import-dead.tmp").writeText("partial")
            File(fixture.modelDirectory, "not-a-model").writeText("orphan")

            fixture.repository.reconcile().getOrThrow()
            val state = fixture.repository.state.first { it.models.map(AiModelRecord::id) == listOf(kept.id) }
            assertEquals(setOf(AiFeature.TRANSCRIPTION), state.enabledFeatures)
            assertEquals(listOf(AiFeature.TRANSCRIPTION), state.assignments.map { it.feature })
            assertEquals(
                setOf("${kept.id}.model", "${orphanBytes.sha256()}.model"),
                fixture.modelDirectory
                    .listFiles()
                    .orEmpty()
                    .mapTo(mutableSetOf()) { it.name },
            )
        }

    @Test
    fun `corrupt or empty preferences never delete unregistered model weights`() =
        runTest {
            val fixture = fixture()
            val model =
                fixture.repository
                    .importModel(fixture.source.add(whisper(23)), AiModelCapability.TRANSCRIPTION)
                    .getOrThrow()
            fixture.repository.state.first { it.models.singleOrNull()?.id == model.id }
            val orphanBytes = gguf(24)
            File(fixture.modelDirectory, "${orphanBytes.sha256()}.model").writeBytes(orphanBytes)
            val before = fixture.diskSnapshot()

            fixture.store.edit {
                it[stringPreferencesKey("state_v1")] = "{not valid JSON"
            }
            assertEquals(AiLabsState(), fixture.repository.state.first { it.models.isEmpty() })
            assertEquals(AiLabsFailureKind.PERSISTENCE, fixture.repository.reconcile().failureKind())
            assertEquals(before, fixture.diskSnapshot())
            assertEquals(
                "{not valid JSON",
                fixture.store.data.first()[stringPreferencesKey("state_v1")],
            )

            fixture.store.edit {
                it[stringPreferencesKey("state_v1")] = Json.encodeToString(AiLabsState())
            }
            fixture.repository.reconcile().getOrThrow()
            assertEquals(before, fixture.diskSnapshot())
        }

    @Test
    fun `legacy mixed Labs state preserves current features Android voice profile and retired model data`() =
        runTest {
            val textBytes = gguf(27)
            val artifact = AiModelArtifact("https://huggingface.co/test", textBytes.size.toLong(), textBytes.sha256())
            val fixture = fixture(textArtifact = artifact)
            val textModel =
                fixture.repository.importModel(fixture.source.add(textBytes), AiModelCapability.TEXT_TOOLS).getOrThrow()
            val context =
                androidx.test.core.app.ApplicationProvider
                    .getApplicationContext<android.content.Context>()
            val androidPrefs =
                io.github.trevarj.motd.audio
                    .ReadAloudPrefs(context)
            val originalProfile = androidPrefs.systemConfig.first()
            val androidProfile =
                io.github.trevarj.motd.audio
                    .ReadAloudConfig("installed-en-US", 1.2f, .8f, 650)
            androidPrefs.replaceSystem(androidProfile)
            try {
                val voiceBytes = whisper(25)
                val retiredBytes = gguf(26)
                val voiceId = voiceBytes.sha256()
                val retiredId = retiredBytes.sha256()
                val retiredSpeechId = "e".repeat(64)
                val retiredDirectory = fixture.repository.modelFile(retiredSpeechId).apply { mkdirs() }
                retiredDirectory.resolve("model.int8.onnx").writeBytes(byteArrayOf(9, 8, 7))
                File(fixture.modelDirectory, ".delete-${"f".repeat(64)}.tmp").apply {
                    mkdirs()
                    resolve("voices.bin").writeBytes(byteArrayOf(6, 5, 4))
                }
                File(fixture.modelDirectory, ".import-retired.tmp").apply {
                    mkdirs()
                    resolve("tokens.txt").writeText("retired pronunciation")
                }
                fixture.repository.modelFile(voiceId).writeBytes(voiceBytes)
                fixture.repository.modelFile(retiredId).writeBytes(retiredBytes)
                val before = fixture.diskSnapshot()
                fixture.store.edit {
                    it[stringPreferencesKey("state_v1")] =
                        """
                        {
                          "enabledFeatures": ["BRIEFS", "SEMANTIC_SEARCH", "READ_ALOUD", "TRANSCRIPTION", "TEXT_TOOLS"],
                          "models": [
                            ${Json.encodeToString(textModel)},
                            {
                              "id": "$retiredSpeechId", "displayName": "Kokoro English", "sizeBytes": 149000000,
                              "format": "KOKORO_ONNX", "capabilities": ["SPEECH_SYNTHESIS"],
                              "metadata": {"architecture": "kokoro", "quantization": "int8", "sampleRateHz": 24000, "voiceCount": 54},
                              "importedAtEpochMillis": 1000
                            },
                            {
                              "id": "$retiredId", "displayName": "Retired text model", "sizeBytes": ${retiredBytes.size},
                              "format": "GGUF", "capabilities": ["GENERATION", "EMBEDDING"],
                              "metadata": {
                                "architecture": "legacy", "quantization": "Q4", "maximumContextTokens": 2048,
                                "embeddingDimensions": 64, "requiresPromptTemplate": true
                              },
                              "importedAtEpochMillis": 1000
                            },
                            {
                              "id": "$voiceId", "displayName": "Whisper Japanese", "sizeBytes": ${voiceBytes.size},
                              "format": "WHISPER_GGML", "capabilities": ["TRANSCRIPTION"],
                              "metadata": {
                                "architecture": "whisper", "quantization": "F16", "maximumAudioSeconds": 900,
                                "maximumCpuThreads": 2, "isMultilingual": true
                              },
                              "importedAtEpochMillis": 2000
                            }
                          ],
                          "assignments": [
                            {"feature": "READ_ALOUD", "modelId": "$retiredSpeechId"},
                            {"feature": "TEXT_TOOLS", "modelId": "${textModel.id}"},
                            {"feature": "BRIEFS", "modelId": "$retiredId"},
                            {"feature": "SEMANTIC_SEARCH", "modelId": "$retiredId"},
                            {"feature": "TRANSCRIPTION", "modelId": "$voiceId"}
                          ],
                          "generationSettings": [{"modelId": "$retiredId", "settings": {"promptTemplateOverride": "{messages}"}}],
                          "embeddingSettings": [{"modelId": "$retiredId", "settings": {"dimensions": 64}}],
                          "readAloudConfig": {"voice": "26", "rate": 0.7, "gapMs": 1000},
                          "customStyles": [{"id": "00000000-0000-0000-0000-000000000027", "name": "Friendly", "instruction": "Use a friendly tone."}],
                          "translationTarget": {"code": "fr", "name": "French"},
                          "transcriptionSettings": [
                            {"modelId": "$voiceId", "settings": {"language": "ja", "initialPrompt": "nicknames", "cpuThreads": 1}}
                          ]
                        }
                        """.trimIndent()
                }

                val migrated = fixture.repository.state.first { it.models.size == 2 && it.transcriptionSettingsFor(voiceId)?.language == "ja" }
                assertEquals(setOf(AiFeature.TRANSCRIPTION, AiFeature.TEXT_TOOLS), migrated.enabledFeatures)
                assertEquals(voiceId, migrated.assignedModelId(AiFeature.TRANSCRIPTION))
                assertEquals(
                    TranscriptionSettings(language = "ja", initialPrompt = "nicknames", cpuThreads = 1),
                    migrated.transcriptionSettingsFor(voiceId),
                )
                val migratedVoice = migrated.models.single { it.id == voiceId }
                assertEquals("Whisper Japanese", migratedVoice.displayName)
                assertEquals(2000L, migratedVoice.importedAtEpochMillis)
                assertEquals(textModel, migrated.models.single { it.id == textModel.id })
                assertEquals(textModel.id, migrated.assignedModelId(AiFeature.TEXT_TOOLS))
                assertEquals(listOf(AiCustomStyle("00000000-0000-0000-0000-000000000027", "Friendly", "Use a friendly tone.")), migrated.customStyles)
                assertEquals(AiTranslationTarget("fr", "French"), migrated.writeTranslationTarget)
                assertNull(migrated.readTranslationTarget)
                assertTrue(migrated.cacheTranscripts)

                fixture.repository.reconcile().getOrThrow()
                val persisted = fixture.store.data.first()[stringPreferencesKey("state_v1")]!!
                assertEquals(migrated, Json.decodeFromString<AiLabsState>(persisted))
                fixture.repository.reconcile().getOrThrow()
                assertEquals(before, fixture.diskSnapshot())
                assertEquals(androidProfile, androidPrefs.systemConfig.first())
                assertTrue(retiredDirectory.isDirectory)
            } finally {
                androidPrefs.replaceSystem(originalProfile)
            }
        }

    @Test
    fun textToolsRestartPreservesVoiceStylesAndTarget() =
        runTest {
            val bytes = gguf(42)
            val artifact = AiModelArtifact("https://huggingface.co/test", bytes.size.toLong(), bytes.sha256())
            val fixture = fixture(textArtifact = artifact)
            val voice = fixture.repository.importModel(fixture.source.add(whisper(41)), AiModelCapability.TRANSCRIPTION).getOrThrow()
            fixture.repository.updateTranscriptionSettings(voice.id, TranscriptionSettings(language = "ja", cpuThreads = 1)).getOrThrow()
            fixture.repository.assignModel(AiFeature.TRANSCRIPTION, voice.id).getOrThrow()
            fixture.repository.setFeatureEnabled(AiFeature.TRANSCRIPTION, true).getOrThrow()
            val text = fixture.repository.importModel(fixture.source.add(bytes), AiModelCapability.TEXT_TOOLS).getOrThrow()
            val style =
                AiCustomStyle(
                    java.util.UUID
                        .randomUUID()
                        .toString(),
                    "Warm",
                    "Be warm.\nKeep facts.",
                    favorite = true,
                )
            val target = AiTranslationTarget("ja", "Japanese")
            fixture.repository.upsertCustomStyle(style).getOrThrow()
            fixture.repository.setTranslationTarget(target).getOrThrow()
            val readTarget = AiTranslationTarget("fr", "French")
            fixture.repository.setTranslationTarget(readTarget, forDraft = false).getOrThrow()
            fixture.repository.setCacheTranscripts(false).getOrThrow()
            fixture.repository.assignModel(AiFeature.TEXT_TOOLS, text.id).getOrThrow()
            fixture.repository.setFeatureEnabled(AiFeature.TEXT_TOOLS, true).getOrThrow()
            val retiredBytes = gguf(99)
            val retiredId = retiredBytes.sha256()
            val retiredFile = fixture.repository.modelFile(retiredId).apply { writeBytes(retiredBytes) }
            val committed = fixture.repository.textToolsConfiguration()!!.state
            val mixed = Json.parseToJsonElement(Json.encodeToString(committed)) as kotlinx.serialization.json.JsonObject
            val records = mixed["models"] as kotlinx.serialization.json.JsonArray
            val retired = Json.parseToJsonElement(Json.encodeToString(text.copy(id = retiredId))) as kotlinx.serialization.json.JsonObject
            val retiredRecord =
                kotlinx.serialization.json.JsonObject(
                    retired.toMutableMap().apply {
                        put("format", kotlinx.serialization.json.JsonPrimitive("GGUF"))
                        put("capabilities", kotlinx.serialization.json.JsonArray(listOf(kotlinx.serialization.json.JsonPrimitive("GENERATION"))))
                    },
                )
            val seeded =
                kotlinx.serialization.json.JsonObject(
                    mixed.toMutableMap().apply {
                        put("models", kotlinx.serialization.json.JsonArray(records + retiredRecord))
                        put(
                            "customStyles",
                            kotlinx.serialization.json.JsonArray(
                                (mixed["customStyles"] as kotlinx.serialization.json.JsonArray) + kotlinx.serialization.json.JsonObject(emptyMap()),
                            ),
                        )
                        put("generationSettings", kotlinx.serialization.json.JsonArray(emptyList()))
                        put("embeddingSettings", kotlinx.serialization.json.JsonArray(emptyList()))
                    },
                )
            fixture.store.edit { it[stringPreferencesKey("state_v1")] = seeded.toString() }
            val restarted =
                AiLabsRepository(
                    fixture.store,
                    fixture.modelDirectory,
                    fixture.source,
                    fixture.runtime,
                    backgroundScope,
                    ioDispatcher = StandardTestDispatcher(testScheduler),
                    availableBytes = { Long.MAX_VALUE },
                    allocateBytes = { _, _ -> },
                    freeSpaceReserveBytes = 4,
                    textArtifact = artifact,
                )
            restarted.reconcile().getOrThrow()
            val state = restarted.textToolsConfiguration()!!.state
            assertEquals(setOf(AiFeature.TRANSCRIPTION, AiFeature.TEXT_TOOLS), state.enabledFeatures)
            assertEquals("ja", state.transcriptionSettingsFor(voice.id)?.language)
            assertEquals(listOf(style), state.customStyles)
            assertEquals(target, state.writeTranslationTarget)
            assertEquals(readTarget, state.readTranslationTarget)
            assertFalse(state.cacheTranscripts)
            assertTrue(state.isModelReadyFor(text, AiModelCapability.TEXT_TOOLS))
            assertNull(state.transcriptionSettingsFor(text.id))
            assertEquals(setOf(voice.id, text.id), state.models.map { it.id }.toSet())
            assertTrue(retiredBytes.contentEquals(retiredFile.readBytes()))
        }

    @Test
    fun textDisableAndDeleteRetainCustomStyles() =
        runTest {
            val bytes = gguf(43)
            val fixture = fixture(textArtifact = AiModelArtifact("https://huggingface.co/test", bytes.size.toLong(), bytes.sha256()))
            val text = fixture.repository.importModel(fixture.source.add(bytes), AiModelCapability.TEXT_TOOLS).getOrThrow()
            val style =
                AiCustomStyle(
                    java.util.UUID
                        .randomUUID()
                        .toString(),
                    "Same",
                    "Keep it short",
                )
            val target = AiTranslationTarget("fr", "French")
            fixture.repository.upsertCustomStyle(style).getOrThrow()
            fixture.repository.setTranslationTarget(target).getOrThrow()
            fixture.repository.assignModel(AiFeature.TEXT_TOOLS, text.id).getOrThrow()
            fixture.repository.setFeatureEnabled(AiFeature.TEXT_TOOLS, true).getOrThrow()
            val version = fixture.repository.textToolsConfiguration()!!.version
            val entered = kotlinx.coroutines.CompletableDeferred<Unit>()
            val release = kotlinx.coroutines.CompletableDeferred<Unit>()
            fixture.store.beforeUpdate = {
                entered.complete(Unit)
                release.await()
            }
            val saving = launch { fixture.repository.setTranslationTarget(AiTranslationTarget("en", "English")).getOrThrow() }
            entered.await()
            assertFalse(fixture.repository.isTextToolsVersionCurrent(version))
            assertFalse(fixture.repository.applyIfTextToolsVersion(version) { error("pending apply") })
            val queued = launch { fixture.repository.setTranslationTarget(target).getOrThrow() }
            runCurrent()
            release.complete(Unit)
            saving.join()
            queued.join()
            fixture.store.beforeUpdate = {}
            assertFalse(fixture.repository.isTextToolsVersionCurrent(version))
            assertEquals(
                target,
                fixture.repository
                    .textToolsConfiguration()!!
                    .state.writeTranslationTarget,
            )
            fixture.repository.setFeatureEnabled(AiFeature.TEXT_TOOLS, false).getOrThrow()
            assertFalse(fixture.repository.applyIfTextToolsVersion(version) { error("stale apply") })
            fixture.repository.deleteModel(text.id).getOrThrow()
            val state = fixture.repository.textToolsConfiguration()!!.state
            assertTrue(state.models.isEmpty())
            assertTrue(state.assignments.isEmpty())
            assertEquals(listOf(style), state.customStyles)
            assertEquals(target, state.writeTranslationTarget)
        }

    @Test
    fun textChecksumFailureAndCancellationKeepInstalledModel() =
        runTest {
            val bytes = gguf(44)
            val fixture = fixture(textArtifact = AiModelArtifact("https://huggingface.co/test", bytes.size.toLong(), bytes.sha256()))
            val model = fixture.repository.importModel(fixture.source.add(bytes), AiModelCapability.TEXT_TOOLS).getOrThrow()
            val snapshot = fixture.diskSnapshot()
            for (bad in listOf(gguf(45), bytes.copyOf(8), bytes + byteArrayOf(0), "<html>login</html>".toByteArray())) {
                assertEquals(
                    AiLabsFailureKind.CHECKSUM_MISMATCH,
                    fixture.repository.importModel(fixture.source.add(bad), AiModelCapability.TEXT_TOOLS).failureKind(),
                )
                assertEquals(snapshot, fixture.diskSnapshot())
            }
            fixture.runtime.inspectFailure = AiRuntimeException(AiRuntimeFailure.CORRUPT_MODEL)
            assertEquals(
                AiLabsFailureKind.CORRUPT_MODEL,
                fixture.repository.importModel(fixture.source.add(bytes), AiModelCapability.TEXT_TOOLS).failureKind(),
            )
            fixture.runtime.inspectFailure = null
            fixture.store.failUpdates = true
            assertEquals(
                AiLabsFailureKind.PERSISTENCE,
                fixture.repository.importModel(fixture.source.add(bytes), AiModelCapability.TEXT_TOOLS).failureKind(),
            )
            fixture.store.failUpdates = false
            lateinit var request: kotlinx.coroutines.Job
            request =
                launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
                    fixture.repository.importModel(fixture.source.add(bytes), AiModelCapability.TEXT_TOOLS) { copied, _ ->
                        if (copied > 0) request.cancel()
                    }
                }
            request.start()
            request.join()
            assertTrue(request.isCancelled)
            assertEquals(snapshot, fixture.diskSnapshot())
            assertTrue(fixture.temporaryFiles().isEmpty())
            assertTrue(
                fixture.repository
                    .textToolsConfiguration()!!
                    .state
                    .isModelReadyFor(model, AiModelCapability.TEXT_TOOLS),
            )
            val blocking =
                fixture(
                    ioDispatcher = Dispatchers.IO,
                    textArtifact = AiModelArtifact("https://huggingface.co/test", bytes.size.toLong(), bytes.sha256()),
                )
            val kept = blocking.repository.importModel(blocking.source.add(bytes), AiModelCapability.TEXT_TOOLS).getOrThrow()
            val blocked = BlockingInputStream()
            val reader =
                launch(start = CoroutineStart.UNDISPATCHED) {
                    blocking.repository.importModel(blocking.source.add { blocked }, AiModelCapability.TEXT_TOOLS).getOrThrow()
                }
            assertTrue(blocked.awaitRead())
            reader.cancelAndJoin()
            assertTrue(blocked.closed.get())
            assertTrue(blocking.source.openWasCancelled)
            assertTrue(blocking.temporaryFiles().isEmpty())
            assertTrue(bytes.contentEquals(blocking.repository.modelFile(kept.id).readBytes()))
            val committing = fixture(textArtifact = AiModelArtifact("https://huggingface.co/test", bytes.size.toLong(), bytes.sha256()))
            val voice = committing.repository.importModel(committing.source.add(whisper(46)), AiModelCapability.TRANSCRIPTION).getOrThrow()
            committing.store.failUpdates = true
            assertEquals(
                AiLabsFailureKind.PERSISTENCE,
                committing.repository.importModel(committing.source.add(bytes), AiModelCapability.TEXT_TOOLS).failureKind(),
            )
            assertEquals(listOf(voice.id), committing.modelFiles().map { it.name.removeSuffix(".model") })
            committing.store.failUpdates = false
            val entered = kotlinx.coroutines.CompletableDeferred<Unit>()
            val release = kotlinx.coroutines.CompletableDeferred<Unit>()
            committing.store.beforeUpdate = {
                entered.complete(Unit)
                release.await()
            }
            val late =
                launch {
                    committing.repository.importModel(committing.source.add(bytes), AiModelCapability.TEXT_TOOLS).getOrThrow()
                }
            entered.await()
            late.cancel()
            release.complete(Unit)
            late.join()
            committing.store.beforeUpdate = {}
            val committed = committing.repository.textToolsConfiguration()!!.state
            assertTrue(committed.models.any { it.id == bytes.sha256() })
            assertTrue(bytes.contentEquals(committing.repository.modelFile(bytes.sha256()).readBytes()))
            assertTrue(committing.temporaryFiles().isEmpty())
        }

    private fun TestScope.fixture(
        now: Long = 9_876L,
        maximumBytes: Long = 128L,
        availableProcessors: Int = 8,
        ioDispatcher: CoroutineDispatcher = StandardTestDispatcher(testScheduler),
        textArtifact: AiModelArtifact = AiModelArtifact.Qwen,
        voiceArtifact: AiModelArtifact = AiModelArtifact.WhisperBase,
        nemotronArtifact: AiModelArtifact = AiModelArtifact.Nemotron,
        englishFastArtifact: AiEnglishFastArtifact = AiEnglishFastArtifact.Pinned,
        openDownload: (String, CancellationSignal) -> InputStream = { _, _ -> error("Unexpected download") },
    ): Fixture {
        val root = temporaryFolder.newFolder("repository-${names.incrementAndGet()}")
        val delegate =
            PreferenceDataStoreFactory.create(
                scope = backgroundScope,
                produceFile = { File(root, "state.preferences_pb") },
            )
        val store = FailingDataStore(delegate)
        val source = FakeSource()
        val runtime = FakeRuntime()
        val directory = File(root, "no-backup-ai-models")
        val space = Space(Long.MAX_VALUE)
        val repository =
            AiLabsRepository(
                store = store,
                modelDirectory = directory,
                source = source,
                runtime = runtime,
                scope = backgroundScope,
                ioDispatcher = ioDispatcher,
                now = { now },
                availableProcessors = availableProcessors,
                availableBytes = { space.bytes },
                allocateBytes = { _, required -> space.allocate(required) },
                maximumModelBytes = maximumBytes,
                freeSpaceReserveBytes = 4,
                copyBufferBytes = 4,
                textArtifact = textArtifact,
                voiceArtifact = voiceArtifact,
                nemotronArtifact = nemotronArtifact,
                openDownload = openDownload,
                englishFastArtifact = englishFastArtifact,
            )
        return Fixture(repository, store, source, runtime, directory, space)
    }

    private class Fixture(
        val repository: AiLabsRepository,
        val store: FailingDataStore,
        val source: FakeSource,
        val runtime: FakeRuntime,
        val modelDirectory: File,
        val space: Space,
    ) {
        fun modelFiles(): List<File> = modelDirectory.listFiles().orEmpty().filter { it.name.endsWith(".model") }

        fun temporaryFiles(): List<File> = modelDirectory.listFiles().orEmpty().filter { it.name.endsWith(".tmp") }

        fun diskSnapshot(): Map<String, List<Byte>> =
            modelDirectory.walkTopDown().filter { it.isFile }.associate {
                it.relativeTo(modelDirectory).path to it.readBytes().toList()
            }

        suspend fun assertUnchanged(
            expectedState: AiLabsState,
            expectedFiles: Map<String, List<Byte>>,
        ) {
            assertEquals(expectedState, repository.state.first { it.importState is AiImportState.Idle })
            assertEquals(expectedFiles, diskSnapshot())
        }
    }

    private class Space(
        var bytes: Long,
    ) {
        var allocate: (Long) -> Unit = { throw IOException("no reclaimable space") }
    }

    private class FailingDataStore(
        private val delegate: DataStore<Preferences>,
    ) : DataStore<Preferences> {
        var failUpdates = false
        var beforeUpdate: suspend () -> Unit = {}

        override val data = delegate.data

        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
            beforeUpdate()
            if (failUpdates) throw IOException("injected")
            return delegate.updateData(transform)
        }
    }

    private class FakeSource : AiModelSource {
        private val entries = mutableMapOf<Uri, Entry>()
        private var next = 0
        private val latestOpenCancellationSignal = AtomicReference<CancellationSignal?>()

        val openWasCancelled: Boolean
            get() = latestOpenCancellationSignal.get()?.isCanceled == true

        fun add(
            bytes: ByteArray,
            displayName: String? = null,
        ): Uri = add(displayName, bytes.size.toLong()) { ByteArrayInputStream(bytes) }

        fun add(open: () -> InputStream): Uri = add(null, null, open)

        private fun add(
            displayName: String?,
            size: Long?,
            open: () -> InputStream,
        ): Uri {
            val uri = Uri.parse("content://ai-model-test/${next++}")
            entries[uri] = Entry(AiModelSourceMetadata(displayName, size, "application/octet-stream"), open)
            return uri
        }

        override fun metadata(uri: Uri): AiModelSourceMetadata = entries.getValue(uri).metadata

        override fun open(uri: Uri): InputStream = entries.getValue(uri).open()

        override fun open(
            uri: Uri,
            cancellationSignal: CancellationSignal,
        ): InputStream {
            latestOpenCancellationSignal.set(cancellationSignal)
            return open(uri)
        }

        private data class Entry(
            val metadata: AiModelSourceMetadata,
            val open: () -> InputStream,
        )
    }

    private class BlockingInputStream : InputStream() {
        private val started = CountDownLatch(1)
        private val released = CountDownLatch(1)
        val closed = AtomicBoolean()

        override fun read(): Int {
            started.countDown()
            try {
                released.await()
            } catch (failure: InterruptedException) {
                Thread.currentThread().interrupt()
                throw IOException(failure)
            }
            throw IOException("closed")
        }

        override fun close() {
            closed.set(true)
            released.countDown()
        }

        fun awaitRead(): Boolean = started.await(5, TimeUnit.SECONDS)
    }

    private class FakeRuntime : AiLabsRuntimeBoundary {
        var inspectFailure: Throwable? = null
        var onInspect: suspend (File, AiModelCapability) -> Unit = { _, _ -> }
        var isMultilingual = true
        var transcriptionMetadata: AiModelMetadata? = null
        var unloadFailure: Throwable? = null
        var onUnload: (String) -> Unit = {}

        override suspend fun inspect(
            modelId: String,
            modelFile: File,
            capability: AiModelCapability,
        ): AiModelMetadata {
            onInspect(modelFile, capability)
            inspectFailure?.let { throw it }
            if (capability == AiModelCapability.TEXT_TOOLS) {
                return AiModelMetadata(
                    architecture = "qwen35",
                    quantization = "Q4_K_M",
                    maximumCpuThreads = 2,
                    maximumContextTokens = 4096,
                    textTemplateId = "qwen35-nonthinking-v1",
                )
            }
            return transcriptionMetadata ?: AiModelMetadata(
                architecture = "fake-whisper",
                quantization = "F16",
                maximumAudioSeconds = 900,
                maximumCpuThreads = 2,
                isMultilingual = isMultilingual,
            )
        }

        override suspend fun unloadForDeletion(modelId: String) {
            unloadFailure?.let { throw it }
            onUnload(modelId)
        }

        override suspend fun cancelTextTools(unload: Boolean) {}
    }

    private fun Result<*>.failureKind(): AiLabsFailureKind = (exceptionOrNull() as AiLabsException).kind

    private fun englishFastMetadata(): AiModelMetadata =
        AiModelMetadata(
            architecture = TINYASR_ARCHITECTURE,
            quantization = "Q8",
            maximumAudioSeconds = 90,
            maximumCpuThreads = 4,
            isMultilingual = false,
        )

    private fun englishFastDownload(
        speech: ByteArray,
        vad: ByteArray,
    ): Pair<AiEnglishFastArtifact, Map<String, ByteArray>> {
        val responses = mutableMapOf<String, ByteArray>()
        val parts =
            AiEnglishFastArtifact.Pinned.parts.zip(listOf(speech, vad)) { part, plain ->
                val output = ByteArrayOutputStream()
                GZIPOutputStream(output).use { it.write(plain) }
                val gzip = output.toByteArray()
                responses[part.url] = gzip
                part.copy(packedBytes = gzip.size.toLong(), unpackedBytes = plain.size.toLong())
            }
        val model = speech + vad
        return AiEnglishFastArtifact(AiModelIntegrity(model.size.toLong(), model.sha256()), parts) to responses
    }

    private fun gguf(
        marker: Int,
        size: Int = 12,
    ): ByteArray = ByteArray(size) { index -> if (index < 4) byteArrayOf(0x47, 0x47, 0x55, 0x46)[index] else marker.toByte() }

    private fun whisper(
        marker: Int,
        size: Int = 12,
    ): ByteArray = ByteArray(size) { index -> if (index < 4) byteArrayOf(0x6c, 0x6d, 0x67, 0x67)[index] else marker.toByte() }

    private fun ByteArray.sha256(): String = MessageDigest.getInstance("SHA-256").digest(this).joinToString("") { "%02x".format(it) }
}
