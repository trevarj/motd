package io.github.trevarj.motd.ui.settings.labs

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.core.app.ActivityOptionsCompat
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.core.app.ApplicationProvider
import io.github.trevarj.motd.R
import io.github.trevarj.motd.UiDispatcherResetRule
import io.github.trevarj.motd.ai.AiFeature
import io.github.trevarj.motd.ai.AiFeatureAssignment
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
import io.github.trevarj.motd.ai.AiSetupPreview
import io.github.trevarj.motd.ai.AiTranscriptionSettingsRecord
import io.github.trevarj.motd.ai.AiTranslationTarget
import io.github.trevarj.motd.ai.NEMOTRON_METADATA
import io.github.trevarj.motd.ai.TranscriptionSettings
import io.github.trevarj.motd.ai.WhisperCatalogState
import io.github.trevarj.motd.ai.WhisperDevice
import io.github.trevarj.motd.ai.aiTranslationTargets
import io.github.trevarj.motd.ai.decodeWhisperCatalog
import io.github.trevarj.motd.ui.ai.AiTranslationTargetPicker
import io.github.trevarj.motd.ui.nav.SettingsTarget
import io.github.trevarj.motd.ui.theme.MotdTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.File
import java.io.InputStream

@RunWith(RobolectricTestRunner::class)
class AiLabsScreenUiTest {
    @get:Rule(order = 1)
    val uiDispatcher = UiDispatcherResetRule()

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun languagePickerExposesSelectedStateAndDispatchesOnlyTheChosenLanguage() {
        val english = aiTranslationTargets.first { it.code == "en" }
        val french = aiTranslationTargets.first { it.code == "fr" }
        var selected by mutableStateOf(english)
        val choices = mutableListOf<String>()
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                AiTranslationTargetPicker(selected, {
                    selected = it
                    choices += it.code
                }, {})
            }
        }
        compose.onNodeWithTag("ai_language_en").assertIsSelected()
        compose
            .onNodeWithTag("ai_language_fr")
            .performScrollTo()
            .performClick()
            .assertIsSelected()
        compose.onNodeWithTag("ai_language_en").assertIsNotSelected()
        compose.runOnIdle {
            assertEquals(listOf("fr"), choices)
            assertEquals(french, selected)
        }
    }

    @Test
    fun textSetupStylesAndTargetPersistWithoutImplicitEnable() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val directory = File(context.cacheDir, "text-ui-${System.nanoTime()}").apply { mkdirs() }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val store = PreferenceDataStoreFactory.create(scope = scope, produceFile = { File(directory, "state.preferences_pb") })
        val model = AiModelRecord(AiModelArtifact.Qwen.sha256, "Qwen", AiModelArtifact.Qwen.sizeBytes, AiModelFormat.QWEN35_GGUF, setOf(AiModelCapability.TEXT_TOOLS), AiModelMetadata("qwen35", "Q4_K_M", maximumContextTokens = 4096, textTemplateId = "qwen35-nonthinking-v1"), 1)
        runBlocking { store.edit { it[stringPreferencesKey("state_v1")] = Json.encodeToString(AiLabsState(models = listOf(model))) } }

        fun createRepository() =
            AiLabsRepository(
                store,
                File(directory, "models").apply { mkdirs() },
                object : AiModelSource {
                    override fun metadata(uri: Uri) = AiModelSourceMetadata()

                    override fun open(uri: Uri): InputStream = error("never download implicitly")
                },
                object : AiLabsRuntimeBoundary {
                    override suspend fun inspect(
                        modelId: String,
                        modelFile: File,
                        capability: AiModelCapability,
                    ) = model.metadata

                    override suspend fun unloadForDeletion(modelId: String) = Unit

                    override suspend fun cancelTextTools(unload: Boolean) = Unit
                },
                scope,
                availableBytes = { Long.MAX_VALUE },
                allocateBytes = { _, _ -> },
            )
        var repository by mutableStateOf(createRepository())
        var library by mutableStateOf(false)
        var translation by mutableStateOf(false)
        var editing by mutableStateOf(true)
        compose.setContent {
            val raw by repository.state.collectAsState()
            MotdTheme {
                if (library) {
                    AiModelLibraryContent(
                        deriveAiLabsUiState(raw, null, false),
                        onBack = { library = false },
                        onDelete = {},
                        onReviewEnglishFast = { error("Unexpected transcription setup") },
                        onConfirmSetup = { error("Unexpected transcription setup") },
                        onCancelSetup = { error("Unexpected transcription setup") },
                        onAssignModel = { _, _, _ -> error("Unexpected transcription setup") },
                    )
                } else if (translation) {
                    TranslationSettingsContent(
                        state = TranslationSettingsUiState(),
                        packs = emptyList(),
                        supported = false,
                        onBack = { translation = false },
                        onAction = {},
                        legacyDefaults = {
                            QwenTranslationDefaults(raw.readTranslationTarget, raw.writeTranslationTarget) { target, forDraft ->
                                runBlocking { repository.setTranslationTarget(target, forDraft).getOrThrow() }
                            }
                        },
                    )
                } else {
                    AiLabsContent(
                        deriveAiLabsUiState(raw, null, false),
                        onBack = {},
                        onOpenModelLibrary = { library = true },
                        onFeatureEnabled = { feature, enabled -> runBlocking { repository.setFeatureEnabled(feature, enabled).getOrThrow() } },
                        onAssignModel = { feature, id, enable -> runBlocking { repository.assignModel(feature, id, enable).getOrThrow() } },
                        onUpdateTranscriptionSettings = { _, _ -> },
                        onClearCaches = {},
                        onReviewEnglishFast = { error("Unexpected transcription setup") },
                        onLoadWhisperCatalog = { error("Not a voice chooser") },
                        onReviewWhisper = { error("Unexpected download") },
                        target = SettingsTarget.AI_TEXT_TOOLS.takeIf { editing },
                        onUpsertCustomStyle = { runBlocking { repository.upsertCustomStyle(it).getOrThrow() } },
                        onDeleteCustomStyle = { runBlocking { repository.deleteCustomStyle(it).getOrThrow() } },
                        onOpenTranslation = { translation = true },
                    )
                }
            }
        }
        try {
            compose.waitUntil(5_000) {
                runBlocking {
                    repository
                        .textToolsConfiguration()!!
                        .state.models
                        .isNotEmpty()
                }
            }
            compose.onNodeWithTag("ai_text_tools_switch_row", useUnmergedTree = true).performScrollTo().assertIsOff()
            compose.onNodeWithTag("ai_text_tools_model", useUnmergedTree = true).performScrollTo().performClick()
            compose.onNodeWithTag("ai_text_tools_use_and_enable", useUnmergedTree = true).assertExists()
            compose.onNodeWithTag("ai_text_tools_model_cancel").performScrollTo().performClick()
            compose.onNode(hasTestTag("ai_manage_styles") and hasAnyAncestor(hasTestTag("ai_writing")), useUnmergedTree = true).assertExists()
            compose.onNodeWithTag("ai_read_translation_target", useUnmergedTree = true).assertDoesNotExist()
            compose.onNodeWithTag("ai_write_translation_target", useUnmergedTree = true).assertDoesNotExist()
            compose.onNodeWithTag("ai_cache_transcripts_row").assertDoesNotExist()
            compose.onNodeWithTag("ai_text_tools_advanced", useUnmergedTree = true).assertDoesNotExist()
            compose.onNodeWithTag("ai_manage_styles", useUnmergedTree = true).performScrollTo().performClick()
            compose.onNodeWithTag("ai_style_add").performClick()
            compose.onNodeWithTag("ai_style_name").performTextReplacement("Warm")
            compose.onNodeWithTag("ai_style_instruction").performTextReplacement("Be warmer.\\nKeep facts.")
            compose.onNodeWithTag("ai_style_save").performClick()
            compose.waitUntil(5_000) { repository.state.value.customStyles.size == 1 }
            val styleId =
                repository.state.value.customStyles
                    .single()
                    .id
            compose.onNodeWithTag("ai_style_edit_$styleId").performClick()
            compose.onNodeWithTag("ai_style_name").performTextReplacement("Warmer")
            compose.onNodeWithTag("ai_style_save").performClick()
            compose.runOnIdle {
                assertEquals(
                    styleId,
                    repository.state.value.customStyles
                        .single()
                        .id,
                )
            }
            compose.runOnIdle { library = true }
            compose.onNodeWithTag("ai_manage_styles", useUnmergedTree = true).assertDoesNotExist()
            compose.onNodeWithTag("ai_write_translation_target", useUnmergedTree = true).assertDoesNotExist()
            compose.runOnIdle {
                library = false
                editing = false
            }
            compose.onNodeWithTag("ai_translation_settings").performScrollTo().performClick()
            compose.onNodeWithTag("ai_read_translation_target", useUnmergedTree = true).performScrollTo().performClick()
            compose.onNodeWithTag("ai_language_fr").performScrollTo().performClick()
            compose.waitUntil(5_000) {
                repository.state.value.readTranslationTarget
                    ?.code == "fr"
            }
            compose.onNodeWithTag("ai_write_translation_target", useUnmergedTree = true).performScrollTo().performClick()
            compose.onNodeWithTag("ai_language_other").performScrollTo().performClick()
            compose.onNodeWithTag("ai_language_other_name").performTextReplacement("x")
            compose.onNodeWithTag("ai_language_other_save").assertIsNotEnabled()
            compose.onNodeWithTag("ai_language_other_name").performTextReplacement("Welsh (Cymraeg)")
            compose.onNodeWithTag("ai_language_other_save").performClick()
            compose.waitUntil(5_000) {
                repository.state.value.writeTranslationTarget
                    ?.code == "other"
            }
            compose.runOnIdle { repository = createRepository() }
            compose.waitUntil(5_000) { repository.state.value.customStyles.size == 1 }
            compose.runOnIdle {
                assertEquals(
                    styleId,
                    repository.state.value.customStyles
                        .single()
                        .id,
                )
                assertEquals(
                    "Warmer",
                    repository.state.value.customStyles
                        .single()
                        .name,
                )
                assertEquals(AiTranslationTarget("other", "Welsh (Cymraeg)"), repository.state.value.writeTranslationTarget)
                assertEquals(AiTranslationTarget("fr", "French"), repository.state.value.readTranslationTarget)
                assertTrue(
                    repository.state.value.enabledFeatures
                        .isEmpty(),
                )
            }
            compose.runOnIdle {
                translation = false
                editing = true
            }
            compose.onNodeWithTag("ai_manage_styles", useUnmergedTree = true).performScrollTo().performClick()
            compose.onNodeWithTag("ai_style_delete_$styleId").performClick()
            compose.waitUntil(5_000) {
                repository.state.value.customStyles
                    .isEmpty()
            }
            assertEquals(1, repository.state.value.models.size)
        } finally {
            scope.cancel()
            directory.deleteRecursively()
        }
    }

    @Test
    fun labsParentOpensCombinedAiWithIndependentDefaultOffSetup() {
        var opened by mutableStateOf(false)
        var libraryOpens = 0
        var setup by mutableStateOf<AiSetup?>(null)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val feed = context.assets.open("whisper-catalog.json").use { decodeWhisperCatalog(it.readBytes()) }
        val model = feed.models.minBy { it.bytes }
        val device = WhisperDevice(listOf("arm64-v8a"), 2L shl 30, Long.MAX_VALUE)
        var catalog by mutableStateOf<WhisperCatalogState?>(null)
        val catalogLoads = mutableListOf<Boolean>()
        val enableRequests = mutableListOf<AiFeature>()
        compose.setContent {
            MotdTheme {
                if (opened) {
                    AiLabsContent(
                        state = deriveAiLabsUiState(AiLabsState(), null, false, setup, catalog),
                        onBack = { opened = false },
                        onOpenModelLibrary = { libraryOpens++ },
                        onFeatureEnabled = { feature, _ -> enableRequests += feature },
                        onAssignModel = { feature, _, _ -> enableRequests += feature },
                        onReviewSetup = { feature, uri -> setup = AiSetup.Review(feature, uri, AiSetupPreview("model", 100, 200, 4)) },
                        onConfirmSetup = { error("No download before consent") },
                        onCancelSetup = { setup = null },
                        onUpdateTranscriptionSettings = { _, _ -> },
                        onClearCaches = {},
                        onReviewEnglishFast = { error("Whisper is the default") },
                        onLoadWhisperCatalog = { refresh ->
                            catalogLoads += refresh
                            val status = if (refresh) WhisperCatalogState.Refresh.FAILED else WhisperCatalogState.Refresh.OFFLINE
                            catalog = WhisperCatalogState(feed.revision, feed.models, device, status)
                        },
                        onReviewWhisper = {
                            setup = AiSetup.Review(AiFeature.TRANSCRIPTION, null, AiSetupPreview(it.file, it.bytes, Long.MAX_VALUE, 4), whisper = it)
                        },
                        target = SettingsTarget.AI,
                    )
                } else {
                    LabsContent(
                        state = LabsUiState(),
                        onBack = {},
                        onGesturesChanged = {},
                        onDickordChanged = {},
                        onVoiceInvitesChanged = {},
                        onOpenAi = { opened = true },
                        target = SettingsTarget.AI,
                    )
                }
            }
        }

        compose.onNodeWithTag("settings_target_highlight_AI", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("labs_ai", useUnmergedTree = true).performClick()
        compose.onNodeWithTag("screen_ai_labs", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("ai_model_library", useUnmergedTree = true).performScrollTo().performClick()
        assertEquals(1, libraryOpens)
        compose.onNodeWithTag("ai_manage_styles").assertDoesNotExist()
        compose.onNodeWithTag("ai_cache_transcripts_row").assertDoesNotExist()
        compose
            .onNodeWithTag("ai_dictation_switch_row")
            .performScrollTo()
            .assertIsOff()
            .performClick()
        compose.onNodeWithTag("ai_dictation_english_fast_download").assertExists()
        compose.onNodeWithTag("ai_dictation_nemotron_download").assertExists()
        compose.onNodeWithTag("ai_recommended_transcription_download").assertDoesNotExist()
        compose.onNodeWithTag("ai_whisper_catalog").assertDoesNotExist()
        compose.onNodeWithTag("ai_import_model").assertDoesNotExist()
        compose.onNodeWithTag("ai_dictation_nemotron_download").performScrollTo().performClick()
        compose.onNodeWithText(context.getString(R.string.ai_download_disclosure, AiModelArtifact.Nemotron.repository)).assertExists()
        compose.onNodeWithTag("ai_nemotron_license").assertExists()
        compose.onNodeWithTag("ai_dictation_nemotron_download_cancel").performClick()
        compose.onNodeWithTag("ai_dictation_settings").performScrollTo().performClick()
        compose.onNodeWithTag("screen_ai_dictation", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("ai_transcription_switch_row").assertDoesNotExist()
        compose.onNodeWithTag("ai_dictation_switch_row").assertIsOff()
        compose.onNodeWithTag("settings_back").performClick()
        compose.onNodeWithTag("ai_transcription_switch_row", useUnmergedTree = true).performScrollTo().performClick()
        compose.onNodeWithTag("ai_dictation_nemotron_download").assertDoesNotExist()
        compose.onNodeWithTag("ai_whisper_refresh").performScrollTo().performClick()
        compose.onNodeWithText(context.getString(R.string.ai_catalog_failed)).assertExists()
        assertEquals(listOf(false, true), catalogLoads)
        compose.onNodeWithTag("ai_whisper_download_${feed.models.maxBy { it.bytes }.file}").assertIsNotEnabled()
        compose.onNodeWithTag("ai_whisper_download_${model.file}").performScrollTo().performClick()
        compose.onNodeWithText(model.displayName).assertExists()
        compose.onNodeWithText(context.getString(R.string.ai_download_disclosure, model.artifact.repository)).assertExists()
        compose.onNodeWithTag("ai_whisper_license").assertExists()
        compose.onNodeWithTag("ai_transcription_download_cancel").performClick()
        compose
            .onNodeWithTag("ai_transcription_switch_row", useUnmergedTree = true)
            .performScrollTo()
            .assertIsOff()
            .performClick()
        compose.onNodeWithTag("ai_recommended_transcription_download").performScrollTo().performClick()
        compose.onNodeWithTag("ai_transcription_download_confirm").assertExists()
        compose.onNodeWithTag("ai_transcription_download_cancel").performClick()
        compose.onNodeWithTag("ai_text_tools_switch_row").performScrollTo().performClick()
        compose.onNodeWithTag("ai_whisper_catalog").assertDoesNotExist()
        compose.onNodeWithTag("ai_download_text_model", useUnmergedTree = true).performScrollTo().performClick()
        compose.onNodeWithTag("ai_text_tools_download_confirm").assertExists()
        compose.onNodeWithTag("ai_text_tools_download_cancel").performClick()
        compose.onNodeWithTag("ai_transcription_switch_row", useUnmergedTree = true).performScrollTo().assertIsOff()
        compose.onNodeWithTag("ai_text_tools_switch_row", useUnmergedTree = true).performScrollTo().assertIsOff()
        assertTrue(enableRequests.isEmpty())
    }

    @Test
    fun `Labs parent exposes the anchored Dickord switch`() {
        var changed: Boolean? = null
        compose.setContent {
            MotdTheme {
                LabsContent(
                    state = LabsUiState(dickordEnabled = true),
                    onBack = {},
                    onGesturesChanged = {},
                    onDickordChanged = { changed = it },
                    onVoiceInvitesChanged = {},
                    target = SettingsTarget.DICKORD,
                )
            }
        }

        compose
            .onNodeWithTag("labs_dickord_switch_row", useUnmergedTree = true)
            .performScrollTo()
            .assertIsOn()
            .performClick()
        compose.onNodeWithTag("settings_target_highlight_DICKORD", useUnmergedTree = true).assertExists()
        assertEquals(false, changed)
    }

    @Test
    fun `Dickord project link is available with the mode off or on without changing Labs`() {
        val application = ApplicationProvider.getApplicationContext<Context>() as Application
        var enabled by mutableStateOf(false)
        var toggleRequests = 0
        compose.setContent {
            MotdTheme {
                LabsContent(
                    state = LabsUiState(dickordEnabled = enabled),
                    onBack = {},
                    onGesturesChanged = { toggleRequests++ },
                    onGlobalFeedChanged = { toggleRequests++ },
                    onDickordChanged = { toggleRequests++ },
                    onEbooksChanged = { toggleRequests++ },
                    onVoiceInvitesChanged = { toggleRequests++ },
                    target = SettingsTarget.DICKORD,
                )
            }
        }

        listOf(false, true).forEach { modeEnabled ->
            compose.runOnIdle { enabled = modeEnabled }
            compose.onNodeWithTag("labs_dickord_project", useUnmergedTree = true).performScrollTo().performClick()
            val intent = shadowOf(application).nextStartedActivity
            assertEquals(Intent.ACTION_VIEW, intent.action)
            assertEquals("https://github.com/trevarj/dickord", intent.dataString)
            val toggle = compose.onNodeWithTag("labs_dickord_switch_row", useUnmergedTree = true).performScrollTo()
            if (modeEnabled) toggle.assertIsOn() else toggle.assertIsOff()
            assertEquals(0, toggleRequests)
        }
    }

    @Test
    fun `voice invites search highlights the Labs switch and it starts off`() {
        var state by mutableStateOf(LabsUiState())
        compose.setContent {
            MotdTheme {
                LabsContent(
                    state = state,
                    onBack = {},
                    onGesturesChanged = {},
                    onDickordChanged = {},
                    onVoiceInvitesChanged = { state = state.copy(voiceInvitesEnabled = it) },
                    target = SettingsTarget.VOICE_INVITES,
                )
            }
        }

        compose.onNodeWithTag("settings_target_highlight_VOICE_INVITES", useUnmergedTree = true).assertExists()
        val toggle = compose.onNodeWithTag("labs_voice_invites").performScrollTo()
        toggle.assertIsOff().performClick()
        toggle.assertIsOn().performClick()
        toggle.assertIsOff()
    }

    @Test
    fun `voice setup selects a model before enabling and rejects invalid settings`() {
        val transcription = model('c')
        var raw by mutableStateOf(
            AiLabsState(
                models = listOf(transcription),
                transcriptionSettings = listOf(AiTranscriptionSettingsRecord(transcription.id, TranscriptionSettings(cpuThreads = 1))),
            ),
        )
        var clearingCaches by mutableStateOf(false)
        val saves = mutableListOf<TranscriptionSettings>()
        compose.setContent {
            MotdTheme {
                AiLabsContent(
                    state = deriveAiLabsUiState(raw, null, clearingCaches),
                    onBack = {},
                    onOpenModelLibrary = {},
                    onFeatureEnabled = { feature, enabled -> raw = raw.copy(enabledFeatures = if (enabled) setOf(feature) else emptySet()) },
                    onAssignModel = { feature, id, enable ->
                        raw = raw.copy(assignments = listOf(AiFeatureAssignment(feature, id)), enabledFeatures = if (enable) setOf(feature) else raw.enabledFeatures)
                    },
                    onUpdateTranscriptionSettings = { id, settings ->
                        saves += settings
                        raw = raw.copy(transcriptionSettings = listOf(AiTranscriptionSettingsRecord(id, settings)))
                    },
                    onClearCaches = { clearingCaches = true },
                    onLoadWhisperCatalog = { assertTrue(!it) },
                    onReviewWhisper = { error("Unexpected download") },
                    onReviewEnglishFast = { error("Unexpected download") },
                    target = SettingsTarget.AI_TRANSCRIPTION,
                )
            }
        }

        compose.onNodeWithTag("ai_briefs_group", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("ai_semantic_search_group", useUnmergedTree = true).assertDoesNotExist()
        compose
            .onNodeWithTag("ai_transcription_switch_row", useUnmergedTree = true)
            .performScrollTo()
            .assertIsOff()
            .performClick()
        compose.onNodeWithTag("ai_transcription_model_sheet", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("ai_transcription_model_option_${transcription.id}", useUnmergedTree = true).performClick()
        assertTrue(raw.enabledFeatures.isEmpty())
        assertTrue(raw.assignments.isEmpty())
        compose.onNodeWithTag("ai_transcription_model_confirm", useUnmergedTree = true).performClick()
        compose.onNodeWithTag("ai_transcription_model_sheet", useUnmergedTree = true).assertDoesNotExist()
        assertEquals(transcription.id, raw.assignments.single().modelId)
        compose
            .onNodeWithTag("ai_transcription_switch_row", useUnmergedTree = true)
            .assertIsOff()
            .performClick()
            .assertIsOn()
        compose.onNodeWithTag("settings_target_highlight_AI_TRANSCRIPTION", useUnmergedTree = true).assertExists()

        compose.onNodeWithTag("ai_transcription_advanced", useUnmergedTree = true).performScrollTo().performClick()
        compose.onNodeWithTag("ai_transcription_cpu_threads", useUnmergedTree = true).performScrollTo().performTextReplacement("0")
        compose.onNodeWithTag("ai_transcription_settings_save", useUnmergedTree = true).performScrollTo().performClick()
        compose.onNodeWithTag("ai_transcription_settings_error", useUnmergedTree = true).assertExists()
        assertTrue(saves.isEmpty())
        compose.onNodeWithTag("ai_transcription_cpu_threads", useUnmergedTree = true).performScrollTo().performTextReplacement("1")
        compose.onNodeWithTag("ai_transcription_initial_prompt", useUnmergedTree = true).performScrollTo().performTextReplacement("IRC")
        compose.onNodeWithTag("ai_transcription_advanced", useUnmergedTree = true).performScrollTo().performClick()
        compose.onNodeWithTag("ai_transcription_settings_save", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("ai_transcription_language", useUnmergedTree = true).performScrollTo().performClick()
        compose.onNodeWithTag("ai_transcription_language_auto").assertIsSelected()
        compose.onNodeWithTag("ai_transcription_language_search").performTextReplacement("de")
        compose.onNodeWithTag("ai_transcription_language_de").performClick()
        assertEquals("de", saves.single().language)
        compose.onNodeWithTag("ai_transcription_advanced", useUnmergedTree = true).performScrollTo().performClick()
        compose.onNodeWithTag("ai_transcription_settings_save", useUnmergedTree = true).performScrollTo().performClick()
        assertEquals(TranscriptionSettings("de", "IRC", 1), saves.last())
        compose.onNodeWithTag("ai_transcription_settings_error", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("ai_transcription_settings_reset", useUnmergedTree = true).performScrollTo().performClick()
        assertEquals(TranscriptionSettings.defaults(transcription.metadata), saves.last())

        compose
            .onNodeWithTag("ai_clear_caches", useUnmergedTree = true)
            .performScrollTo()
            .performClick()
            .assertIsNotEnabled()
    }

    @Test
    fun `an English only model cannot request an unsupported language`() {
        val speech = model('b').let { it.copy(metadata = it.metadata.copy(isMultilingual = false)) }
        val raw = AiLabsState(models = listOf(speech), transcriptionSettings = listOf(AiTranscriptionSettingsRecord(speech.id, TranscriptionSettings())))
        compose.setContent {
            MotdTheme {
                AiLabsContent(
                    state = deriveAiLabsUiState(raw, null, false),
                    onBack = {},
                    onOpenModelLibrary = {},
                    onFeatureEnabled = { _, _ -> error("feature must stay off") },
                    onAssignModel = { _, _, _ -> error("feature must stay off") },
                    target = SettingsTarget.AI_TRANSCRIPTION,
                    onUpdateTranscriptionSettings = { _, _ -> error("no language selection") },
                    onLoadWhisperCatalog = { assertTrue(!it) },
                    onReviewWhisper = { error("Unexpected download") },
                    onClearCaches = {},
                    onReviewEnglishFast = { error("Unexpected download") },
                )
            }
        }
        compose.onNodeWithTag("ai_transcription_language", useUnmergedTree = true).performScrollTo().assertHasNoClickAction()
        compose.onNodeWithText(ApplicationProvider.getApplicationContext<Context>().getString(R.string.ai_english_only)).assertExists()
        compose.onNodeWithTag("ai_transcription_language_sheet", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun `file selection requires import consent and installation needs separate activation`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val imported = mutableListOf<Uri>()
        var setup by mutableStateOf<AiSetup?>(null)
        var raw by mutableStateOf(AiLabsState())
        val speech = model('a')
        var lastRequestCode = 0
        var launchedIntent: Intent? = null
        val registry =
            object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(
                    requestCode: Int,
                    contract: ActivityResultContract<I, O>,
                    input: I,
                    options: ActivityOptionsCompat?,
                ) {
                    lastRequestCode = requestCode
                    launchedIntent = contract.createIntent(context, input)
                }
            }
        val owner =
            object : ActivityResultRegistryOwner {
                override val activityResultRegistry = registry
            }
        compose.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) {
                MotdTheme {
                    AiLabsContent(
                        state = deriveAiLabsUiState(raw, null, false, setup),
                        onBack = {},
                        onOpenModelLibrary = {},
                        onFeatureEnabled = { _, _ -> error("Unexpected activation") },
                        target = SettingsTarget.AI_TRANSCRIPTION,
                        onAssignModel = { feature, id, enable ->
                            assertTrue(enable)
                            raw = raw.copy(assignments = listOf(AiFeatureAssignment(feature, id)), enabledFeatures = setOf(feature))
                            setup = null
                        },
                        onUpdateTranscriptionSettings = { _, _ -> },
                        onClearCaches = {},
                        onReviewEnglishFast = { error("Unexpected download") },
                        onLoadWhisperCatalog = { assertTrue(!it) },
                        onReviewWhisper = { error("Unexpected download") },
                        onReviewSetup = { feature, uri -> setup = AiSetup.Review(feature, uri, AiSetupPreview("voice.bin", 100, 200, 4)) },
                        onCancelSetup = { setup = null },
                        onConfirmSetup = {
                            val review = setup as AiSetup.Review
                            imported += checkNotNull(review.uri)
                            raw = raw.copy(models = listOf(speech), transcriptionSettings = listOf(AiTranscriptionSettingsRecord(speech.id, TranscriptionSettings())))
                            setup = AiSetup.Installed(review.feature, speech)
                        },
                    )
                }
            }
        }

        compose.onNodeWithTag("ai_transcription_model").performScrollTo().performClick()
        compose.onNodeWithTag("ai_import_model", useUnmergedTree = true).performScrollTo().performClick()
        compose.onNodeWithTag("ai_import_role_sheet", useUnmergedTree = true).assertDoesNotExist()
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, launchedIntent?.action)
        compose.runOnIdle { registry.dispatchResult(lastRequestCode, Activity.RESULT_CANCELED, null) }
        assertTrue(imported.isEmpty())

        val uri = Uri.parse("content://models/whisper.bin")
        compose.onNodeWithTag("ai_transcription_model").performScrollTo().performClick()
        compose.onNodeWithTag("ai_import_model", useUnmergedTree = true).performScrollTo().performClick()
        compose.runOnIdle { registry.dispatchResult(lastRequestCode, Activity.RESULT_OK, Intent().setData(uri)) }
        assertTrue(imported.isEmpty())
        compose.onNodeWithTag("ai_transcription_import_confirm").performClick()
        assertEquals(listOf(uri), imported)
        assertTrue(raw.enabledFeatures.isEmpty())
        compose.onNodeWithTag("ai_setup_use_and_enable").performClick()
        compose.onNodeWithTag("ai_transcription_switch_row", useUnmergedTree = true).assertIsOn()
        assertEquals(speech.id, raw.assignments.single().modelId)
    }

    @Test
    fun `insufficient space blocks confirmation and active setup offers cancellation`() {
        var setup by mutableStateOf<AiSetup?>(AiSetup.Review(AiFeature.TRANSCRIPTION, null, AiSetupPreview("model", 100, 103, 4)))
        var openedLibrary = false
        compose.setContent {
            MotdTheme {
                AiLabsContent(
                    state = AiLabsUiState(setup = setup, importProgress = AiImportProgress(25, 100)),
                    onBack = {},
                    onOpenModelLibrary = { openedLibrary = true },
                    onFeatureEnabled = { _, _ -> },
                    onAssignModel = { _, _, _ -> },
                    onUpdateTranscriptionSettings = { _, _ -> },
                    onClearCaches = {},
                    onReviewEnglishFast = { error("Unexpected download") },
                    onLoadWhisperCatalog = { assertTrue(!it) },
                    onReviewWhisper = { error("Unexpected download") },
                    onConfirmSetup = { error("not enough space") },
                    onCancelSetup = { setup = null },
                )
            }
        }
        compose.onNodeWithTag("ai_transcription_download_confirm").assertIsNotEnabled()
        compose.onNodeWithTag("ai_setup_manage_models").performScrollTo().performClick()
        assertTrue(openedLibrary)
        compose.onNodeWithTag("ai_transcription_download_confirm").assertDoesNotExist()
        compose.runOnIdle { setup = AiSetup.Installing(AiFeature.TRANSCRIPTION) }
        compose.onNodeWithTag("ai_import_progress", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("ai_setup_cancel").performClick()
        compose.onNodeWithTag("ai_import_progress", useUnmergedTree = true).assertDoesNotExist()
    }

    private fun sharedSpeechState(): AiLabsState {
        val tiny =
            model('d').copy(
                format = AiModelFormat.TINYASR_ENGLISH,
                metadata = AiModelMetadata("tinyasr", "q4", maximumAudioSeconds = 900, maximumCpuThreads = 4, isMultilingual = false),
            )
        val owners = setOf(AiFeature.DICTATION, AiFeature.TRANSCRIPTION)
        return AiLabsState(
            models = listOf(tiny),
            assignments = owners.map { AiFeatureAssignment(it, tiny.id) },
            enabledFeatures = owners,
            transcriptionSettings = listOf(AiTranscriptionSettingsRecord(tiny.id, TranscriptionSettings(language = "en", cpuThreads = 1))),
        )
    }

    @Test
    fun sharedModelCountsOnceAndDictationDoesNotOwnTranscriptsOrWhisperControls() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        var raw by mutableStateOf(sharedSpeechState())
        compose.setContent {
            MotdTheme {
                AiLabsContent(
                    state = deriveAiLabsUiState(raw, null, false),
                    onBack = {},
                    onOpenModelLibrary = {},
                    onFeatureEnabled = { feature, enabled ->
                        raw = raw.copy(enabledFeatures = if (enabled) raw.enabledFeatures + feature else raw.enabledFeatures - feature)
                    },
                    onAssignModel = { _, _, _ -> error("The shared model is already selected") },
                    onUpdateTranscriptionSettings = { _, _ -> error("No edits requested") },
                    onClearCaches = { error("Dictation must not clear transcripts") },
                    onReviewEnglishFast = { error("Already installed") },
                    onLoadWhisperCatalog = { error("Not a voice chooser") },
                    onReviewWhisper = { error("Unexpected download") },
                )
            }
        }
        compose.onNode(hasTestTag("ai_model_library") and hasText(context.getString(R.string.ai_installed_count, 1), substring = true)).assertExists()
        compose
            .onNodeWithTag("ai_dictation_switch_row")
            .assertIsOn()
            .performClick()
            .assertIsOff()
        compose.onNodeWithTag("ai_transcription_switch_row").assertIsOn()
        compose.onNodeWithTag("ai_dictation_settings").performScrollTo().performClick()
        compose
            .onNodeWithTag("ai_dictation_switch_row")
            .assertIsOff()
            .performClick()
            .assertIsOn()
        compose.onNodeWithTag("ai_dictation_language").assertHasNoClickAction()
        compose.onNodeWithTag("ai_dictation_cpu_threads").assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.ai_shared_threads)).performScrollTo().performClick()
        compose.onNodeWithTag("ai_dictation_cpu_threads").assertExists()
        compose.onNodeWithTag("ai_transcription_initial_prompt").assertDoesNotExist()
        compose.onNodeWithTag("ai_cache_transcripts_row").assertDoesNotExist()
        compose.onNodeWithTag("ai_clear_caches").assertDoesNotExist()
        compose.onNodeWithTag("ai_dictation_model").performScrollTo().performClick()
        compose.onNodeWithTag("ai_dictation_english_fast_download").assertDoesNotExist()
        compose.onNodeWithTag("ai_dictation_nemotron_download").assertExists()
        compose.onNodeWithTag("ai_import_model").assertDoesNotExist()
        compose.onNodeWithTag("ai_dictation_model_cancel").performScrollTo().performClick()
        compose.onNodeWithTag("settings_back").performClick()
        compose.onNodeWithTag("ai_transcription_switch_row").assertIsOn()
        compose.onNodeWithTag("ai_dictation_switch_row").assertIsOn()
    }

    @Test
    fun nemotronLanguagesPreserveRegionalChoicesWithoutWhisperPromptsOrVoiceCacheControls() {
        val pack = AiModelArtifact.Nemotron
        val model = AiModelRecord(pack.sha256, pack.fileName, pack.sizeBytes, AiModelFormat.NEMOTRON_GGUF, setOf(AiModelCapability.DICTATION), NEMOTRON_METADATA, 1)
        var settings by mutableStateOf(TranscriptionSettings(cpuThreads = 1))
        compose.setContent {
            val raw =
                AiLabsState(
                    models = listOf(model),
                    assignments = listOf(AiFeatureAssignment(AiFeature.DICTATION, model.id)),
                    enabledFeatures = setOf(AiFeature.DICTATION),
                    transcriptionSettings = listOf(AiTranscriptionSettingsRecord(model.id, settings)),
                )
            MotdTheme {
                AiLabsContent(
                    state = deriveAiLabsUiState(raw, null, false),
                    target = SettingsTarget.AI_DICTATION,
                    onBack = {},
                    onOpenModelLibrary = {},
                    onFeatureEnabled = { _, _ -> error("Already enabled") },
                    onAssignModel = { _, _, _ -> error("Already assigned") },
                    onUpdateTranscriptionSettings = { id, next ->
                        assertEquals(model.id, id)
                        settings = next
                    },
                    onClearCaches = { error("Dictation must not clear transcripts") },
                    onReviewEnglishFast = { error("Unexpected download") },
                    onLoadWhisperCatalog = { error("Not a voice chooser") },
                    onReviewWhisper = { error("Unexpected download") },
                )
            }
        }
        compose.onNodeWithTag("ai_dictation_language").performScrollTo().performClick()
        compose.onNodeWithTag("ai_dictation_language_auto").assertIsSelected()
        compose.onNodeWithTag("ai_dictation_language_search").performTextReplacement("es-")
        compose.onNodeWithTag("ai_dictation_language_es-ES").assertExists()
        compose.onNodeWithTag("ai_dictation_language_es-US").performClick()
        compose.runOnIdle { assertEquals("es-US", settings.language) }
        compose.onNodeWithTag("ai_cache_transcripts_row").assertDoesNotExist()
        compose.onNodeWithTag("ai_dictation_advanced").performScrollTo().performClick()
        compose.onNodeWithTag("ai_transcription_initial_prompt").assertDoesNotExist()
        compose.onNodeWithTag("ai_dictation_settings_reset").performScrollTo().performClick()
        compose.runOnIdle { assertEquals("auto", settings.language) }
    }

    @Test
    fun `library shows model details and requires confirmation before deletion`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val state = deriveAiLabsUiState(sharedSpeechState(), null, false)
        val speech = state.models.single().record
        var deleted: String? = null
        compose.setContent {
            MotdTheme {
                AiModelLibraryContent(
                    state = state,
                    onBack = {},
                    onDelete = { deleted = it },
                    onReviewEnglishFast = { error("Unexpected download") },
                    onConfirmSetup = { error("Unexpected setup") },
                    onCancelSetup = { error("Unexpected setup") },
                    onAssignModel = { _, _, _ -> error("Unexpected setup") },
                )
            }
        }

        compose.onNodeWithTag("ai_model_${speech.id}_assignments", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("ai_model_${speech.id}_delete", useUnmergedTree = true).performScrollTo().performClick()
        for (owner in listOf(R.string.ai_dictation, R.string.ai_transcription)) {
            compose.onNode(hasTestTag("ai_delete_assignments") and hasText(context.getString(owner), substring = true), useUnmergedTree = true).assertExists()
        }
        compose.onNodeWithTag("ai_transcript_warning").assertExists()
        compose.onNodeWithTag("ai_delete_cancel", useUnmergedTree = true).performClick()
        assertEquals(null, deleted)
        compose.onNodeWithTag("ai_delete_dialog", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("ai_model_${speech.id}_delete", useUnmergedTree = true).performScrollTo().performClick()
        compose.onNodeWithTag("ai_delete_confirm", useUnmergedTree = true).performClick()
        assertEquals(speech.id, deleted)
    }

    @Test
    fun `model information links open only approved addresses without starting setup`() {
        val application = ApplicationProvider.getApplicationContext<Context>() as Application
        compose.setContent {
            MotdTheme {
                AiModelLibraryContent(
                    state = deriveAiLabsUiState(AiLabsState(), null, false),
                    onBack = {},
                    onDelete = {},
                    onReviewEnglishFast = { error("External model links must not start setup") },
                    onConfirmSetup = { error("Unexpected setup") },
                    onCancelSetup = { error("Unexpected setup") },
                    onAssignModel = { _, _, _ -> error("Unexpected setup") },
                )
            }
        }
        val expected =
            listOf(
                "ai_link_whisper_cpp" to "https://huggingface.co/ggerganov/whisper.cpp/tree/main",
                "ai_link_openai_whisper" to "https://github.com/openai/whisper",
                "ai_link_qwen" to "https://huggingface.co/Qwen/Qwen3.5-2B",
                "ai_link_qwen_gguf" to "https://huggingface.co/unsloth/Qwen3.5-2B-GGUF",
            )

        expected.forEach { (tag, url) ->
            compose.onNodeWithTag(tag, useUnmergedTree = true).performScrollTo().performClick()
            val intent = shadowOf(application).nextStartedActivity
            assertEquals(Intent.ACTION_VIEW, intent.action)
            assertEquals(url, intent.dataString)
            compose.onNodeWithTag("ai_text_tools_download_confirm", useUnmergedTree = true).assertDoesNotExist()
            compose.onNodeWithTag("ai_model_library_empty", useUnmergedTree = true).assertExists()
        }
    }

    @Test
    fun `English Fast reviews both downloads and can replace Whisper and switch back`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val transcription = AiFeature.TRANSCRIPTION
        val whisper = model('a')
        val tiny =
            model('b').copy(
                id = "226f266c092be2a3eb6ec049807e1fe92a3f39dc49fd6d1c6eb101773405892f",
                displayName = "TinyASR",
                format = AiModelFormat.TINYASR_ENGLISH,
                metadata = whisper.metadata.copy(architecture = "tinyasr", isMultilingual = false, maximumCpuThreads = 4),
                sizeBytes = 40_461_808L,
            )
        val whisperSettings = TranscriptionSettings(language = "de", initialPrompt = "IRC", cpuThreads = 1)
        val tinySettings = TranscriptionSettings(language = "en", cpuThreads = 1)
        var raw by mutableStateOf(
            AiLabsState(
                models = listOf(whisper),
                assignments = listOf(AiFeatureAssignment(transcription, whisper.id)),
                enabledFeatures = setOf(transcription),
                transcriptionSettings = listOf(AiTranscriptionSettingsRecord(whisper.id, whisperSettings)),
            ),
        )
        var setup by mutableStateOf<AiSetup?>(null)
        var library by mutableStateOf(false)
        val review: () -> Unit = {
            setup = AiSetup.Review(transcription, null, AiSetupPreview(tiny.displayName, tiny.sizeBytes, Long.MAX_VALUE, 4), englishFast = true)
        }
        val confirm: () -> Unit = {
            raw = raw.copy(models = raw.models + tiny, transcriptionSettings = raw.transcriptionSettings + AiTranscriptionSettingsRecord(tiny.id, tinySettings))
            setup = AiSetup.Installed(transcription, tiny)
        }
        val assign: (AiFeature, String, Boolean) -> Unit = { feature, id, enable ->
            assertTrue(!enable)
            raw = raw.copy(assignments = listOf(AiFeatureAssignment(feature, id)))
            setup = null
        }
        compose.setContent {
            val state = deriveAiLabsUiState(raw, null, false, setup)
            MotdTheme {
                if (library) {
                    AiModelLibraryContent(
                        state = state,
                        onBack = { library = false },
                        onDelete = { error("Unexpected deletion") },
                        onReviewEnglishFast = review,
                        onConfirmSetup = confirm,
                        onCancelSetup = { setup = null },
                        onAssignModel = assign,
                    )
                } else {
                    AiLabsContent(
                        state = state,
                        onBack = {},
                        onOpenModelLibrary = { library = true },
                        onFeatureEnabled = { _, _ -> error("Switching models does not toggle the feature") },
                        onAssignModel = assign,
                        onUpdateTranscriptionSettings = { _, _ -> error("Values above four threads must not save") },
                        onClearCaches = {},
                        onReviewEnglishFast = { review() },
                        onLoadWhisperCatalog = { assertTrue(!it) },
                        onReviewWhisper = { error("Unexpected download") },
                        onConfirmSetup = confirm,
                        onCancelSetup = { setup = null },
                    )
                }
            }
        }

        compose.onNodeWithTag("ai_transcription_settings").performScrollTo().performClick()
        compose.onNodeWithTag("ai_transcription_model").performScrollTo().performClick()
        compose.onNodeWithTag("ai_transcription_english_fast_download", useUnmergedTree = true).performScrollTo().performClick()
        compose.onNodeWithTag("ai_transcription_english_fast_download_cancel").performClick()
        compose.onNodeWithTag("settings_back").performClick()
        assertEquals(listOf(whisper), raw.models)
        compose.onNodeWithTag("ai_model_library", useUnmergedTree = true).performScrollTo().performClick()
        compose.onNodeWithTag("ai_library_english_fast_download", useUnmergedTree = true).performScrollTo().performClick()
        compose
            .onNode(
                hasText(context.getString(R.string.ai_english_fast_summary)) and
                    hasAnyAncestor(hasTestTag("ai_transcription_english_fast_download_dialog")),
            ).assertExists()
        for ((file, bytes) in listOf("en-ru-uk.tzf.gz" to 33_400_935L, "silero_vad.onnx.gz" to 1_936_861L)) {
            val size = context.getString(R.string.settings_ai_model_bytes, bytes)
            compose.onNodeWithText(context.getString(R.string.ai_setup_file, file, size)).assertExists()
        }
        compose.onNodeWithTag("ai_transcription_english_fast_download_confirm").performClick()
        assertEquals(whisper.id, raw.assignments.single().modelId)

        compose.onNodeWithTag("ai_transcript_warning").assertExists()
        compose.onNodeWithTag("ai_setup_switch_model").performClick()
        compose.onNodeWithTag("settings_back").performClick()
        compose.onNodeWithTag("ai_transcription_settings").performScrollTo().performClick()
        assertEquals(tiny.id, raw.assignments.single().modelId)
        compose.onNodeWithTag("ai_transcription_switch_row", useUnmergedTree = true).assertIsOn()
        compose.onNodeWithTag("ai_transcription_language", useUnmergedTree = true).performScrollTo().assertHasNoClickAction()
        compose.onNodeWithTag("ai_transcription_advanced", useUnmergedTree = true).performScrollTo().performClick()
        compose.onNodeWithTag("ai_transcription_initial_prompt", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("ai_transcription_cpu_threads", useUnmergedTree = true).performScrollTo().performTextReplacement("5")
        compose.onNodeWithTag("ai_transcription_settings_save", useUnmergedTree = true).performScrollTo().performClick()
        compose.onNodeWithTag("ai_transcription_settings_error", useUnmergedTree = true).assertExists()

        compose.onNodeWithTag("ai_transcription_model", useUnmergedTree = true).performScrollTo().performClick()
        compose.onNodeWithTag("ai_transcription_model_option_${whisper.id}", useUnmergedTree = true).performClick()
        compose.onNodeWithTag("ai_transcription_model_confirm", useUnmergedTree = true).performClick()
        assertEquals(whisper.id, raw.assignments.single().modelId)
        compose.onNodeWithTag("ai_transcription_language", useUnmergedTree = true).performScrollTo().performClick()
        compose.onNodeWithTag("ai_transcription_language_sheet", useUnmergedTree = true).assertExists()
    }

    private fun model(idCharacter: Char) =
        AiModelRecord(
            id = idCharacter.toString().repeat(64),
            displayName = "Whisper model",
            sizeBytes = 1_024,
            format = AiModelFormat.WHISPER_GGML,
            capabilities = setOf(AiModelCapability.TRANSCRIPTION),
            metadata = AiModelMetadata(architecture = "whisper", quantization = "q4", maximumAudioSeconds = 900, maximumCpuThreads = 1),
            importedAtEpochMillis = 1,
        )
}
