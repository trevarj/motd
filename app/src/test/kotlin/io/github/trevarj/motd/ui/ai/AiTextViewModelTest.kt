package io.github.trevarj.motd.ui.ai

import android.content.Context
import android.net.Uri
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.github.trevarj.motd.ai.AiCustomStyle
import io.github.trevarj.motd.ai.AiExecutionCoordinator
import io.github.trevarj.motd.ai.AiFeature
import io.github.trevarj.motd.ai.AiFeatureAssignment
import io.github.trevarj.motd.ai.AiLabsException
import io.github.trevarj.motd.ai.AiLabsFailureKind
import io.github.trevarj.motd.ai.AiLabsRepository
import io.github.trevarj.motd.ai.AiLabsRuntimeBoundary
import io.github.trevarj.motd.ai.AiLabsState
import io.github.trevarj.motd.ai.AiModelArtifact
import io.github.trevarj.motd.ai.AiModelCapability
import io.github.trevarj.motd.ai.AiModelFormat
import io.github.trevarj.motd.ai.AiModelMetadata
import io.github.trevarj.motd.ai.AiModelRecord
import io.github.trevarj.motd.ai.AiModelSource
import io.github.trevarj.motd.ai.AiModelSourceMetadata
import io.github.trevarj.motd.ai.AiTranscriptionRequest
import io.github.trevarj.motd.ai.AiTranslationTarget
import io.github.trevarj.motd.ai.SpeechModelRuntime
import io.github.trevarj.motd.ai.TextModelRuntime
import io.github.trevarj.motd.ai.text.TextOperation
import io.github.trevarj.motd.ai.text.TextTermination
import io.github.trevarj.motd.ai.text.TextTransformRequest
import io.github.trevarj.motd.ai.text.TextTransformResult
import io.github.trevarj.motd.ai.translation.PinnedTranslationPack
import io.github.trevarj.motd.ai.translation.TranslationAsset
import io.github.trevarj.motd.ai.translation.TranslationDirection
import io.github.trevarj.motd.ai.translation.TranslationRepository
import io.github.trevarj.motd.ai.whisper.DictationUpdate
import io.github.trevarj.motd.data.db.BufferEntity
import io.github.trevarj.motd.data.db.BufferType
import io.github.trevarj.motd.data.db.MessageEntity
import io.github.trevarj.motd.data.db.MessageKind
import io.github.trevarj.motd.data.db.MotdDatabase
import io.github.trevarj.motd.data.db.NetworkEntity
import io.github.trevarj.motd.data.db.NetworkRole
import io.github.trevarj.motd.data.repo.ChatHistoryMediatorFactory
import io.github.trevarj.motd.data.repo.MessageRepositoryImpl
import io.github.trevarj.motd.service.AppVisibility
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.InputStream
import java.security.MessageDigest

@OptIn(ExperimentalCoroutinesApi::class, androidx.paging.ExperimentalPagingApi::class)
@RunWith(RobolectricTestRunner::class)
class AiTextViewModelTest {
    private class Store(
        initial: Preferences,
    ) : DataStore<Preferences> {
        val values = MutableStateFlow(initial)
        var entered: CompletableDeferred<Unit>? = null
        var release: CompletableDeferred<Unit>? = null
        override val data: Flow<Preferences> = values

        override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences {
            entered?.complete(Unit)
            release?.await()
            return transform(values.value).also { values.value = it }
        }
    }

    private class Text : TextModelRuntime {
        var entered = CompletableDeferred<Unit>()
        var release = CompletableDeferred<Unit>()
        var cleanup = CompletableDeferred<Unit>()
        var cleanupRelease = CompletableDeferred<Unit>()
        var blocked = true
        var output = TextTransformResult("Corrected result", TextTermination.EOG)
        val requests = mutableListOf<TextTransformRequest>()

        override suspend fun inspect(modelFile: File) = metadata()

        override suspend fun load(modelFile: File) = Unit

        override fun unload() = Unit

        override suspend fun transform(request: TextTransformRequest): TextTransformResult {
            requests += request
            entered.complete(Unit)
            if (blocked) {
                try {
                    release.await()
                } catch (_: kotlinx.coroutines.CancellationException) {
                    // A synchronous native worker can finish after its caller cancels.
                } finally {
                    withContext(NonCancellable) {
                        cleanup.complete(Unit)
                        cleanupRelease.await()
                    }
                }
            }
            return output
        }
    }

    private companion object {
        fun metadata() = AiModelMetadata("qwen35", "Q4_K_M", maximumContextTokens = 4096, textTemplateId = "qwen35-nonthinking-v1")

        val englishToSpanish = TranslationDirection("en", "es")
        val packBytes = "test-pack".encodeToByteArray()
    }

    private suspend fun TestScope.fixture(
        download: () -> ByteArray = { packBytes },
        infer: suspend (File, String) -> String = { _, _ -> error("no compact translation") },
        translationSupported: Boolean = true,
        tryAllocateBytes: (File, Long) -> Boolean = { _, _ -> true },
        translationStore: Store = Store(mutablePreferencesOf()),
    ): Fixture {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db =
            Room
                .inMemoryDatabaseBuilder(context, MotdDatabase::class.java)
                .allowMainThreadQueries()
                .setQueryExecutor { it.run() }
                .setTransactionExecutor { it.run() }
                .build()
        val network = db.networkDao().insert(NetworkEntity(name = "test", host = "irc.example", port = 6697, nick = "me", username = "me", realname = "Me", role = NetworkRole.DIRECT))
        val room = db.bufferDao().insert(BufferEntity(networkId = network, name = "#room", displayName = "#room", type = BufferType.CHANNEL))
        val model = AiModelRecord(AiModelArtifact.Qwen.sha256, "Qwen", AiModelArtifact.Qwen.sizeBytes, AiModelFormat.QWEN35_GGUF, setOf(AiModelCapability.TEXT_TOOLS), metadata(), 1)
        val initial = AiLabsState(enabledFeatures = setOf(AiFeature.TEXT_TOOLS), models = listOf(model), assignments = listOf(AiFeatureAssignment(AiFeature.TEXT_TOOLS, model.id)))
        val prefs = mutablePreferencesOf(stringPreferencesKey("state_v1") to Json.encodeToString(initial))
        val store = Store(prefs)
        val text = Text()
        val speech =
            object : SpeechModelRuntime {
                override suspend fun inspect(
                    modelFile: File,
                    capability: AiModelCapability,
                ) = error("speech")

                override suspend fun load(
                    modelFile: File,
                    capability: AiModelCapability,
                    tinyAsrOnly: Boolean,
                ) = Unit

                override suspend fun transcribe(
                    pcmWav: File,
                    request: AiTranscriptionRequest,
                    onProgress: (Int) -> Unit,
                ) = error("speech")

                override suspend fun dictate(
                    chunks: Flow<ShortArray>,
                    settings: io.github.trevarj.motd.ai.TranscriptionSettings,
                    onUpdate: (DictationUpdate) -> Unit,
                ) = error("speech")

                override fun unload() = Unit
            }
        val coordinator =
            AiExecutionCoordinator(
                speech,
                text,
                object : AppVisibility {
                    override val onScreen: StateFlow<Boolean> = MutableStateFlow(true)
                },
                dispatcher,
                backgroundScope,
            )
        coordinator.start()
        val directory = File(context.cacheDir, "text-vm-${System.nanoTime()}").apply { mkdirs() }
        File(directory, "${model.id}.model").writeBytes(byteArrayOf())
        val repository =
            AiLabsRepository(
                store,
                directory,
                object : AiModelSource {
                    override fun metadata(uri: Uri) = AiModelSourceMetadata()

                    override fun open(uri: Uri): InputStream = error("no download or import")
                },
                object : AiLabsRuntimeBoundary {
                    override suspend fun inspect(
                        modelId: String,
                        modelFile: File,
                        capability: AiModelCapability,
                    ) = metadata()

                    override suspend fun unloadForDeletion(modelId: String) = coordinator.unloadForDeletion(modelId)

                    override suspend fun cancelTextTools(unload: Boolean) = coordinator.cancelTextTools(unload)
                },
                backgroundScope,
                dispatcher,
                availableBytes = { Long.MAX_VALUE },
                allocateBytes = { _, _ -> },
            )
        val messages = MessageRepositoryImpl(db.bufferDao(), db.networkIdentityDao(), db, db.reactionDao(), ChatHistoryMediatorFactory { _, _, _ -> error("no paging") }, db.historyGapDao())
        val asset = TranslationAsset("model.bin", "test.bin", packBytes.size.toLong(), MessageDigest.getInstance("SHA-256").digest(packBytes).toHexString())
        val translation =
            TranslationRepository(
                translationStore,
                File(directory, "translation"),
                coordinator,
                backgroundScope,
                supported = translationSupported,
                tryAllocateBytes = tryAllocateBytes,
                io = dispatcher,
                catalog = listOf(PinnedTranslationPack(englishToSpanish, "test", listOf(asset))),
                open = { _, _ -> download().inputStream() },
                infer = infer,
            )
        val vm = AiTextViewModel(repository, coordinator, messages, translation)
        runCurrent()
        return Fixture(vm, repository, text, store, db, room, directory, translation)
    }

    private data class Fixture(
        val vm: AiTextViewModel,
        val repository: AiLabsRepository,
        val text: Text,
        val store: Store,
        val db: MotdDatabase,
        val room: Long,
        val directory: File,
        val translation: TranslationRepository,
    ) {
        fun dispose() {
            vm.close()
            db.close()
            directory.deleteRecursively()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun localeDefaultsRespectChineseScriptRegionAndFallback() {
        assertEquals(AiTranslationTarget("zh-Hant", "Chinese (Traditional)"), defaultTranslationTarget(java.util.Locale.forLanguageTag("zh-Hant-CN")))
        for (region in listOf("TW", "HK", "MO")) assertEquals("zh-Hant", defaultTranslationTarget(java.util.Locale("zh", region)).code)
        assertEquals("zh-Hans", defaultTranslationTarget(java.util.Locale.forLanguageTag("zh-Hans-CN")).code)
        assertEquals("fr", defaultTranslationTarget(java.util.Locale.CANADA_FRENCH).code)
        assertEquals("ur", defaultTranslationTarget(java.util.Locale.forLanguageTag("ur-PK")).code)
        assertEquals("en", defaultTranslationTarget(java.util.Locale("cy")).code)
    }

    @Test
    fun compactDraftTranslationDoesNotNeedEditingAndCannotApplyAfterItsDirectionChanges() =
        runTest {
            val f =
                fixture(infer = { _, text ->
                    assertEquals("We cannot go.", text)
                    "No podemos ir."
                })
            try {
                f.repository.setFeatureEnabled(AiFeature.TEXT_TOOLS, false).getOrThrow()
                f.translation.install(englishToSpanish)
                assertFalse(f.translation.state.value.enabled)
                f.translation.setScope(englishToSpanish, forDraft = true)
                f.translation.setEnabled(true)
                runCurrent()
                assertTrue(f.vm.draftTranslationAvailable.value)
                assertFalse(f.vm.translationAvailable.value)
                val draft = AiComposerDraftSnapshot(1, f.room, 7, "We cannot go.", null)
                f.vm.openComposer(draft, TextOperation.TRANSLATE)
                runCurrent()
                val preview = f.vm.state.value as AiTextUiState.Result
                assertEquals("No podemos ir.", preview.result.text)
                assertTrue(f.text.requests.isEmpty())
                assertTrue(f.vm.applyComposerResult { snapshot, result -> snapshot == draft && result == "No podemos ir." })
                f.vm.openComposer(draft, TextOperation.TRANSLATE)
                runCurrent()
                f.translation.setScope(null, forDraft = true)
                f.translation.setScope(englishToSpanish, forDraft = true)
                assertFalse(f.vm.applyComposerResult { _, _ -> error("stale translation cannot apply") })
                runCurrent()
                assertEquals(AiTextUiState.DraftUnavailable, f.vm.state.value)
            } finally {
                f.dispose()
            }
        }

    @Test
    fun packInstallRejectsInsufficientSpaceBeforeDownloadAndCanRetry() =
        runTest {
            val initial = mutablePreferencesOf()
            val translationStore = Store(initial)
            val packSize = packBytes.size.toLong()
            var available = packSize - 1
            var allocations = 0
            var downloads = 0
            val f =
                fixture(
                    download = {
                        downloads++
                        packBytes
                    },
                    tryAllocateBytes = { _, bytes ->
                        allocations++
                        bytes <= available
                    },
                    translationStore = translationStore,
                )
            try {
                assertEquals(0, allocations)
                assertEquals(0, downloads)
                val settings = f.translation.state.value
                val failure = runCatching { f.translation.install(englishToSpanish) }.exceptionOrNull() as AiLabsException
                assertEquals(AiLabsFailureKind.INSUFFICIENT_SPACE, failure.kind)
                assertEquals(0, downloads)
                assertEquals(settings, f.translation.state.value)
                assertNull(f.translation.download.value)
                assertTrue(File(f.directory, "translation").listFiles().orEmpty().isEmpty())

                available = packSize
                f.translation.install(englishToSpanish)
                assertEquals(1, downloads)
                assertEquals(settings.copy(installed = setOf(englishToSpanish)), f.translation.state.value)
                assertEquals(initial, translationStore.values.value)
            } finally {
                f.dispose()
            }
        }

    @Test
    fun unsupportedBuildCannotAllocateOrDownloadPacks() =
        runTest {
            val f =
                fixture(
                    translationSupported = false,
                    tryAllocateBytes = { _, _ -> throw AssertionError("unsupported build must not allocate storage") },
                    download = { throw AssertionError("unsupported build must not download packs") },
                )
            try {
                assertTrue(runCatching { f.translation.install(englishToSpanish) }.exceptionOrNull() is IllegalArgumentException)
                assertFalse(File(f.directory, "translation").exists())
            } finally {
                f.dispose()
            }
        }

    @Test
    fun corruptPackCannotBeEnabledAndLeavesNoPartialFiles() =
        runTest {
            val f = fixture(download = { "bad-model".encodeToByteArray() })
            try {
                assertTrue(runCatching { f.translation.install(englishToSpanish) }.isFailure)
                assertTrue(
                    f.translation.state.value.installed
                        .isEmpty(),
                )
                assertTrue(runCatching { f.translation.setEnabled(true) }.isFailure)
                assertFalse(f.translation.state.value.enabled)
                assertEquals(emptyList<File>(), File(f.directory, "translation").listFiles()?.toList())
            } finally {
                f.dispose()
            }
        }

    @Test
    fun cancelConfigAbaAndNewRequestExcludeLateResults() =
        runTest {
            val f = fixture()
            try {
                val source = AiComposerDraftSnapshot(1, f.room, 7, "original", 12)
                f.vm.openComposer(source)
                f.vm.generate(AiTextAction(TextOperation.CORRECT))
                f.text.entered.await()
                val mutation = launch { f.repository.setFeatureEnabled(AiFeature.TEXT_TOOLS, false).getOrThrow() }
                f.text.cleanup.await()
                assertEquals(AiTextUiState.Closed, f.vm.state.value)
                assertFalse(mutation.isCompleted)
                f.text.cleanupRelease.complete(Unit)
                mutation.join()
                f.repository.setFeatureEnabled(AiFeature.TEXT_TOOLS, true).getOrThrow()
                runCurrent()
                assertEquals(AiTextUiState.Closed, f.vm.state.value)
                f.text.blocked = false
                f.repository.setTranslationTarget(AiTranslationTarget("fr", "French")).getOrThrow()
                runCurrent()
                f.vm.openComposer(source.copy(requestId = 2))
                f.vm.generate(AiTextAction(TextOperation.TRANSLATE))
                f.vm.generate(AiTextAction(TextOperation.SILLY))
                runCurrent()
                assertEquals(2, f.text.requests.size)
                val result = f.vm.state.value as AiTextUiState.Result
                assertEquals(
                    "French",
                    f.text.requests
                        .last()
                        .targetLanguage,
                )
                f.store.entered = CompletableDeferred()
                f.store.release = CompletableDeferred()
                val delayedMutation = launch { f.repository.setTranslationTarget(AiTranslationTarget("en", "English")).getOrThrow() }
                f.store.entered!!.await()
                assertEquals(AiTranslationTarget("fr", "French"), f.repository.state.value.writeTranslationTarget)
                var staleApplied = false
                assertFalse(
                    f.repository.applyIfTextToolsVersion(result.configurationVersion) {
                        staleApplied = true
                        true
                    },
                )
                assertFalse(staleApplied)
                f.store.release!!.complete(Unit)
                delayedMutation.join()
                f.repository.setTranslationTarget(AiTranslationTarget("fr", "French")).getOrThrow()
                var applied = false
                assertFalse(
                    f.vm.applyComposerResult { _, _ ->
                        applied = true
                        true
                    },
                )
                assertFalse(applied)
                assertFalse(f.repository.isTextToolsVersionCurrent(result.configurationVersion))
                f.text.blocked = true
                f.text.entered = CompletableDeferred()
                f.text.release = CompletableDeferred()
                f.text.cleanup = CompletableDeferred()
                f.text.cleanupRelease = CompletableDeferred()
                f.vm.openComposer(source.copy(requestId = 3))
                f.vm.generate(AiTextAction(TextOperation.CORRECT))
                f.text.entered.await()
                f.vm.close()
                f.vm.openComposer(source.copy(requestId = 4))
                f.vm.generate(AiTextAction(TextOperation.CORRECT))
                f.text.cleanup.await()
                assertEquals(3, f.text.requests.size)
                assertTrue(f.vm.state.value is AiTextUiState.Running)
                f.text.blocked = false
                f.text.cleanupRelease.complete(Unit)
                runCurrent()
                assertEquals(4L, (((f.vm.state.value as AiTextUiState.Result).source as AiTextSource.Composer).draft.requestId))
            } finally {
                f.dispose()
            }
        }

    @Test
    fun oneOffTranslationKeepsReadAndWriteDefaultsAndOriginalLease() =
        runTest {
            val f = fixture()
            try {
                f.text.blocked = false
                val french = AiTranslationTarget("fr", "French")
                val japanese = AiTranslationTarget("ja", "Japanese")
                val english = AiTranslationTarget("en", "English")
                f.repository.setTranslationTarget(french).getOrThrow()
                f.repository.setTranslationTarget(japanese, forDraft = false).getOrThrow()
                runCurrent()
                val version = f.repository.textToolsVersion.value
                val message = AiTextSource.TransientMessage("row:1", "Two files.")
                f.vm.openTransientMessage(message)
                f.vm.generate(AiTextAction(TextOperation.TRANSLATE))
                runCurrent()
                assertEquals(japanese, (f.vm.state.value as AiTextUiState.Result).action.translationTarget)
                assertFalse(f.vm.applyComposerResult { _, _ -> error("read-only translation") })
                f.vm.changeAction()
                assertEquals(
                    message,
                    f.vm.state.value
                        .source(),
                )
                f.vm.generate(AiTextAction(TextOperation.TRANSLATE, translationTarget = english))
                runCurrent()
                assertEquals(english, (f.vm.state.value as AiTextUiState.Result).action.translationTarget)
                f.vm.openComposer(AiComposerDraftSnapshot(3, f.room, 7, "Write this", null))
                f.vm.generate(AiTextAction(TextOperation.TRANSLATE))
                runCurrent()
                assertEquals(listOf("Japanese", "English", "French"), f.text.requests.map { it.targetLanguage })
                assertEquals(version, f.repository.textToolsVersion.value)
                assertEquals(japanese, f.repository.state.value.readTranslationTarget)
                assertEquals(french, f.repository.state.value.writeTranslationTarget)
            } finally {
                f.dispose()
            }
        }

    @Test
    fun routeNeverEntersModelAndReviewRejectsUnchangedIncompleteAndStaleResults() =
        runTest {
            val f = fixture()
            try {
                f.text.blocked = false
                val original = AiComposerDraftSnapshot(1, f.room, 7, "/msg Alice hello", null, "/msg Alice ")
                f.vm.openComposer(original)
                f.text.output = TextTransformResult("hello", TextTermination.EOG)
                f.vm.generate(AiTextAction(TextOperation.CORRECT))
                runCurrent()
                assertEquals(
                    "hello",
                    f.text.requests
                        .single()
                        .text,
                )
                assertTrue((f.vm.state.value as AiTextUiState.Result).unchanged)
                assertFalse(f.vm.applyComposerResult { _, _ -> error("unchanged") })
                f.vm.changeAction()
                f.text.output = TextTransformResult("hello!", TextTermination.OUTPUT_LIMIT)
                f.vm.generate(AiTextAction(TextOperation.SILLY))
                runCurrent()
                assertFalse(f.vm.applyComposerResult { _, _ -> error("partial result") })
                f.vm.changeAction()
                f.text.output = TextTransformResult("hello!", TextTermination.EOG)
                f.vm.generate(AiTextAction(TextOperation.SILLY))
                runCurrent()
                assertFalse(
                    f.vm.applyComposerResult { snapshot, result ->
                        assertEquals(original, snapshot)
                        assertEquals("/msg Alice hello!", result)
                        false
                    },
                )
                assertEquals(AiTextUiState.DraftUnavailable, f.vm.state.value)
            } finally {
                f.dispose()
            }
        }

    @Test
    fun stylePreviewUsesOnlyExplicitSampleAndDoesNotSaveOrReplaceDraft() =
        runTest {
            val f = fixture()
            try {
                f.text.blocked = false
                val original = AiComposerDraftSnapshot(1, f.room, 7, "private text", null)
                f.vm.openComposer(original)
                val style = AiCustomStyle("00000000-0000-4000-8000-000000000001", "Warm", "Make it friendly.")
                f.vm.previewStyle(style, "sample")
                val request = f.text.requests.single()
                assertEquals(TextOperation.CUSTOM, request.operation)
                assertEquals("sample", request.text)
                assertEquals(style.instruction, request.instruction)
                assertTrue(request.targetLanguage.isEmpty())
                assertEquals(AiTextUiState.Choosing(AiTextSource.Composer(original)), f.vm.state.value)
                assertTrue(
                    f.repository.state.value.customStyles
                        .isEmpty(),
                )
            } finally {
                f.dispose()
            }
        }

    @Test
    fun literalReviewCatchesDroppedDuplicatesLinksChannelsAndCodeButNotProse() {
        assertTrue(changedTextLiterals("2 by 2", "2"))
        assertTrue(changedTextLiterals("visit https://host/old", "visit https://host/new"))
        assertTrue(changedTextLiterals("tell @sam in #room", "tell @sam in #other"))
        assertTrue(changedTextLiterals("use `old`", "use `new`"))
        assertFalse(changedTextLiterals("Meet @sam at 2:30.", "At 2:30, meet @sam!"))
    }

    @Test
    fun redactionClearsSourceResultAndBlocksTransientMsgid() =
        runTest {
            val f = fixture()
            try {
                val row = MessageEntity(bufferId = f.room, msgid = "m", serverTime = 1, sender = "alice", kind = MessageKind.PRIVMSG, text = "private original", dedupKey = "m")
                val id =
                    f.db
                        .messageDao()
                        .insertAll(listOf(row))
                        .single()
                f.vm.openStoredMessage(f.room, id)
                runCurrent()
                assertEquals("private original", (f.vm.state.value as AiTextUiState.Choosing).source.let { (it as AiTextSource.StoredMessage).text })
                f.vm.generate(AiTextAction(TextOperation.TRANSLATE, translationTarget = AiTranslationTarget("fr", "French")))
                f.text.entered.await()
                f.db.messageDao().update(row.copy(id = id, kind = MessageKind.REDACTED, text = "removed"))
                runCurrent()
                assertEquals(AiTextUiState.Closed, f.vm.state.value)
                f.text.cleanupRelease.complete(Unit)
                runCurrent()
                assertEquals(AiTextUiState.Closed, f.vm.state.value)
                f.vm.openTransientMessage(AiTextSource.TransientMessage("server-search:1:0", row.text, f.room, "m"))
                runCurrent()
                assertEquals(AiTextUiState.Closed, f.vm.state.value)
                f.vm.openTransientMessage(AiTextSource.TransientMessage("server-search:2:0", "snapshot", f.room, "unmatched"))
                runCurrent()
                assertTrue(f.vm.state.value is AiTextUiState.Choosing)
                f.text.blocked = false
                f.vm.generate(AiTextAction(TextOperation.TRANSLATE, translationTarget = AiTranslationTarget("fr", "French")))
                runCurrent()
                assertTrue(f.vm.state.value is AiTextUiState.Result)
                val match = row.copy(msgid = "unmatched", dedupKey = "unmatched", text = "snapshot")
                val matchId =
                    f.db
                        .messageDao()
                        .insertAll(listOf(match))
                        .single()
                runCurrent()
                f.db.messageDao().update(match.copy(id = matchId, kind = MessageKind.REDACTED, text = "removed"))
                runCurrent()
                assertEquals(AiTextUiState.Closed, f.vm.state.value)
            } finally {
                f.dispose()
            }
        }
}
