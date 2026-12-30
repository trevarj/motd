package io.github.trevarj.motd.ui.settings.labs

import android.app.Application
import android.text.format.Formatter
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import io.github.trevarj.motd.R
import io.github.trevarj.motd.UiDispatcherResetRule
import io.github.trevarj.motd.ai.translation.GoogleLanguagePackState
import io.github.trevarj.motd.ai.translation.GoogleTranslationSettings
import io.github.trevarj.motd.ai.translation.TRANSLATION_PACK_LICENSE
import io.github.trevarj.motd.ai.translation.TRANSLATION_PACK_SOURCE
import io.github.trevarj.motd.ai.translation.TranslationBadge
import io.github.trevarj.motd.ai.translation.TranslationBenchmarkResult
import io.github.trevarj.motd.ai.translation.TranslationDirection
import io.github.trevarj.motd.ai.translation.TranslationDownload
import io.github.trevarj.motd.ai.translation.TranslationLoadState
import io.github.trevarj.motd.ai.translation.TranslationPack
import io.github.trevarj.motd.ai.translation.TranslationSampleLength
import io.github.trevarj.motd.ai.translation.TranslationSettings
import io.github.trevarj.motd.ui.theme.MotdTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TranslationSettingsScreenUiTest {
    @get:Rule(order = 1)
    val uiDispatcher = UiDispatcherResetRule()

    @get:Rule
    val compose = createComposeRule()

    private val toSpanish = TranslationDirection("en", "es")
    private val toEnglish = TranslationDirection("es", "en")
    private val packs = listOf(TranslationPack(toSpanish, 31_000_000L, "1"), TranslationPack(toEnglish, 29_000_000L, "1"))

    @Test
    fun onDeviceProviderSeparatesLanguageDefaultsFromExplicitDownloads() {
        val google = GoogleTranslationSettings(setOf("en", "pt", "ru"), TranslationBadge(android.R.drawable.ic_dialog_info))
        val state = TranslationSettingsUiState(settings = TranslationSettings(google = google), googlePacks = GoogleLanguagePackState(installed = emptySet()))
        val actions = mutableListOf<TranslationSettingsAction>()
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                TranslationSettingsContent(state, packs, supported = false, onBack = {}, onAction = { actions += it })
            }
        }
        compose.onNodeWithTag("ai_translation_enabled_row").assertDoesNotExist()
        compose.onNodeWithTag("ai_translation_drafts").performScrollTo().performClick()
        compose.onNodeWithTag("ai_language_other").assertDoesNotExist()
        compose.onNodeWithTag("ai_language_pt").performScrollTo().performClick()
        compose.onNodeWithTag("ai_translation_add_languages").performScrollTo().performClick()
        compose.onNodeWithTag("ai_language_en").assertDoesNotExist()
        compose.onNodeWithTag("ai_language_search").performTextReplacement("Русский")
        compose.onNodeWithTag("ai_language_ru").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(listOf(TranslationSettingsAction.CheckGooglePacks, TranslationSettingsAction.SetGoogleTarget("pt", true)), actions)
        }
        compose.onNodeWithTag("ai_translation_confirm_download").performClick()
        compose.runOnIdle { assertEquals(TranslationSettingsAction.ChangeGooglePack("ru", remove = false), actions.last()) }
        compose.onNodeWithTag("ai_translation_provider").performScrollTo().performClick()
        compose.onNodeWithTag("ai_translation_provider_google").assertIsSelected()
        compose.onNodeWithTag("ai_translation_provider_motd").performClick()
        compose.runOnIdle { assertEquals(TranslationSettingsAction.SelectGoogle(false), actions.last()) }
    }

    @Test
    fun settingsFailureExposesOnlyRetryUntilPreferencesAreAvailable() {
        val actions = mutableListOf<TranslationSettingsAction>()
        val failed = TranslationSettingsUiState(settings = TranslationSettings(loadState = TranslationLoadState.FAILED))
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                TranslationSettingsContent(failed, packs, supported = true, onBack = {}, onAction = { actions += it })
            }
        }
        compose.onNodeWithTag("ai_translation_provider").assertDoesNotExist()
        compose.onNodeWithTag("ai_translation_enabled_row").assertDoesNotExist()
        compose.onNodeWithTag("ai_translation_add_languages").assertDoesNotExist()
        compose.onNodeWithTag("ai_translation_load_retry").performClick()
        compose.runOnIdle { assertEquals(listOf(TranslationSettingsAction.RetryLoad), actions) }
    }

    @Test
    fun inactiveGooglePacksCanBeRemovedFromTranslationAndManageModelsWithoutSwitchingProviders() {
        val google = GoogleTranslationSettings(setOf("en", "ru"), TranslationBadge(android.R.drawable.ic_dialog_info), selected = false)
        val state = TranslationSettingsUiState(settings = TranslationSettings(google = google), googlePacks = GoogleLanguagePackState(installed = setOf("ru")))
        val actions = mutableListOf<TranslationSettingsAction>()
        var library by mutableStateOf(false)
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                if (library) {
                    AiModelLibraryContent(
                        state = AiLabsUiState(),
                        onBack = {},
                        onDelete = { error("Not an AI editing model") },
                        onReviewEnglishFast = { error("Unexpected speech download") },
                        onConfirmSetup = {},
                        onCancelSetup = {},
                        onAssignModel = { _, _, _ -> error("Unexpected assignment") },
                        translationState = state,
                        onTranslationAction = { actions += it },
                    )
                } else {
                    TranslationSettingsContent(state, packs, supported = true, onBack = {}, onAction = { actions += it })
                }
            }
        }
        compose.onNodeWithTag("ai_translation_enabled_row").assertExists()
        compose.onNodeWithTag("ai_translation_google_pack_ru_remove").performScrollTo().performClick()
        compose.onNodeWithTag("ai_translation_confirm_remove_cancel").performClick()
        compose.runOnIdle {
            assertEquals(listOf(TranslationSettingsAction.CheckGooglePacks), actions)
            library = true
        }
        compose.onNodeWithTag("ai_model_library_empty").assertDoesNotExist()
        val disclosure = ApplicationProvider.getApplicationContext<Application>().getString(R.string.ai_translation_google_disclosure)
        compose.onNodeWithText(disclosure).assertExists()
        compose.onNodeWithTag("ai_translation_google_pack_ru_remove").performScrollTo().performClick()
        compose.onNodeWithTag("ai_translation_confirm_remove").performClick()
        compose.runOnIdle {
            assertEquals(
                listOf(TranslationSettingsAction.ChangeGooglePack("ru", remove = true)),
                actions.filterNot { it == TranslationSettingsAction.CheckGooglePacks },
            )
        }
    }

    @Test
    fun directionsRequireDownloadReviewAndInstallationDoesNotEnableTranslation() {
        var state by mutableStateOf(TranslationSettingsUiState())
        val actions = mutableListOf<TranslationSettingsAction>()
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                TranslationSettingsContent(state, packs, supported = true, onBack = {}, onAction = { action ->
                    actions += action
                    if (action is TranslationSettingsAction.Install) {
                        state = state.copy(settings = state.settings.copy(installed = action.directions.toSet()))
                    }
                })
            }
        }
        compose.onNodeWithTag("ai_translation_enabled_row").assertIsNotEnabled()
        compose.onNodeWithTag("ai_translation_add_languages").performScrollTo().performClick()
        compose.onNodeWithTag("ai_translation_review_download").assertIsNotEnabled()
        compose.onNodeWithTag("ai_translation_choice_en-es").performClick()
        compose.onNodeWithTag("ai_translation_choice_es-en").performClick()
        compose.onNodeWithTag("ai_translation_review_download").performClick()
        val context = ApplicationProvider.getApplicationContext<Application>()
        val total = Formatter.formatFileSize(context, 60_000_000L)
        compose.onNodeWithText(context.getString(R.string.ai_translation_settings_download_total, total)).assertExists()
        compose.onNodeWithText(context.getString(R.string.ai_translation_settings_download_source, TRANSLATION_PACK_SOURCE)).assertExists()
        compose.onNodeWithText(context.getString(R.string.ai_translation_settings_download_license, TRANSLATION_PACK_LICENSE)).assertExists()
        compose.runOnIdle { assertTrue(actions.isEmpty()) }
        compose.onNodeWithTag("ai_translation_confirm_download").performClick()
        compose.onNodeWithTag("ai_translation_pack_en-es").assertExists()
        compose.onNodeWithTag("ai_translation_pack_es-en").assertExists()
        compose.onNodeWithTag("ai_translation_enabled_row").assertIsOff()
        compose.runOnIdle { assertEquals(listOf(TranslationSettingsAction.Install(listOf(toSpanish, toEnglish))), actions) }
    }

    @Test
    fun findingDifferentLanguagesNeverPreselectsOrDownloadsDirections() {
        val toPortuguese = TranslationDirection("en", "pt")
        val toRussian = TranslationDirection("en", "ru")
        val fromRussian = TranslationDirection("ru", "en")
        val available = packs + listOf(toPortuguese, toRussian, fromRussian).map { TranslationPack(it, 37_000_000L, "2.1") }
        val actions = mutableListOf<TranslationSettingsAction>()
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                TranslationSettingsContent(TranslationSettingsUiState(), available, supported = true, onBack = {}, onAction = { actions += it })
            }
        }
        compose.onNodeWithText("No Languages Installed").assertExists()
        compose.onNodeWithTag("ai_translation_add_languages").performScrollTo().performClick()
        val search = compose.onNodeWithTag("ai_translation_pack_search")
        val review = compose.onNodeWithTag("ai_translation_review_download")
        search.performTextReplacement("Русский")
        compose.onNodeWithTag("ai_translation_choice_en-pt").assertDoesNotExist()
        compose.onNodeWithTag("ai_translation_choice_ru-en").assertIsOff()
        val russian = compose.onNodeWithTag("ai_translation_choice_en-ru")
        russian.assertIsOff()
        review.assertIsNotEnabled()
        russian.performScrollTo().performClick()

        search.performTextReplacement("pt")
        russian.assertDoesNotExist()
        val portuguese = compose.onNodeWithTag("ai_translation_choice_en-pt")
        portuguese.assertIsOff()
        portuguese.performScrollTo().performClick()
        review.performClick()
        compose.runOnIdle { assertTrue(actions.isEmpty()) }
        compose.onNodeWithTag("ai_translation_confirm_download").performClick()
        compose.runOnIdle { assertEquals(listOf(TranslationSettingsAction.Install(listOf(toPortuguese, toRussian))), actions) }
    }

    @Test
    fun incomingCanBeTurnedOffWithoutChangingDraftsAndProgressCanBeCancelled() {
        var state by mutableStateOf(
            TranslationSettingsUiState(
                settings = TranslationSettings(enabled = true, incoming = toEnglish, drafts = toEnglish, installed = setOf(toEnglish)),
                download = TranslationDownload(toSpanish, 10_000_000L, 31_000_000L),
                pending = setOf(toSpanish),
                installing = toSpanish,
            ),
        )
        val actions = mutableListOf<TranslationSettingsAction>()
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                TranslationSettingsContent(state, packs, supported = true, onBack = {}, onAction = { action ->
                    actions += action
                    when (action) {
                        is TranslationSettingsAction.CancelInstall -> {
                            state =
                                state.copy(
                                    download = null,
                                    pending = emptySet(),
                                    installing = null,
                                )
                        }

                        is TranslationSettingsAction.SetScope -> {
                            if (action.forDraft) {
                                state = state.copy(settings = state.settings.copy(drafts = action.direction))
                            } else {
                                state = state.copy(settings = state.settings.copy(incoming = action.direction))
                            }
                        }

                        else -> {
                            error("Unexpected action $action")
                        }
                    }
                })
            }
        }
        compose.onNodeWithTag("ai_translation_pack_en-es_progress").assertExists()
        compose.onNodeWithTag("ai_translation_pack_en-es_cancel").performScrollTo().performClick()
        compose.onNodeWithTag("ai_translation_pack_en-es_progress").assertDoesNotExist()
        compose.onNodeWithTag("ai_translation_incoming").performScrollTo().performClick()
        compose.onNodeWithTag("ai_translation_incoming_en-es").assertDoesNotExist()
        compose.onNodeWithTag("ai_translation_incoming_off").performClick()
        compose.onNodeWithTag("ai_translation_incoming").assertTextContains("Off")
        compose.onNodeWithTag("ai_translation_drafts").performScrollTo().performClick()
        compose.onNodeWithTag("ai_translation_drafts_es-en").assertIsSelected()
        compose.runOnIdle {
            assertEquals(listOf(TranslationSettingsAction.CancelInstall(toSpanish), TranslationSettingsAction.SetScope(null, forDraft = false)), actions)
        }
    }

    @Test
    fun benchmarkShowsOnlyMeasuredTimingsForTheSelectedDirectionAndCanBeCancelled() {
        var state by mutableStateOf(
            TranslationSettingsUiState(settings = TranslationSettings(installed = setOf(toSpanish, toEnglish))),
        )
        val actions = mutableListOf<TranslationSettingsAction>()
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                TranslationSettingsContent(state, packs, supported = true, onBack = {}, onAction = { action ->
                    actions += action
                    when (action) {
                        is TranslationSettingsAction.Benchmark -> state = state.copy(benchmarking = action.direction)
                        TranslationSettingsAction.CancelBenchmark -> state = state.copy(benchmarking = null)
                        else -> error("Unexpected action $action")
                    }
                })
            }
        }
        compose.onNodeWithTag("ai_translation_benchmarks").performScrollTo().performClick()
        compose.onNodeWithText("No Results Yet").assertExists()
        compose.onNodeWithTag("ai_translation_run_benchmark").performScrollTo().performClick()
        compose.onNodeWithTag("ai_translation_benchmark_running").assertExists()
        compose.onNodeWithTag("ai_translation_cancel_benchmark").performScrollTo().performClick()
        compose.onNodeWithText("No Results Yet").assertExists()
        compose.onNodeWithTag("ai_translation_run_benchmark").performScrollTo().performClick()
        compose.runOnIdle {
            state =
                state.copy(
                    benchmarking = null,
                    benchmarks =
                        mapOf(
                            toSpanish to
                                listOf(
                                    TranslationBenchmarkResult(TranslationSampleLength.SHORT, null, 8, 12),
                                    TranslationBenchmarkResult(TranslationSampleLength.MEDIUM, 27, 16, 20),
                                ),
                        ),
                )
        }
        compose.onNodeWithText("Repeat: p50 8 ms · p95 12 ms").assertExists()
        compose.onNodeWithText("First translation: 27 ms").assertExists()
        compose.onNodeWithText("First translation: 0 ms").assertDoesNotExist()
        compose.onNodeWithTag("ai_translation_benchmark_direction").performScrollTo().performClick()
        compose.onNodeWithTag("ai_translation_benchmark_es-en").performClick()
        compose.onNodeWithText("Repeat: p50 8 ms · p95 12 ms").assertDoesNotExist()
        compose.onNodeWithText("No Results Yet").assertExists()
        compose.runOnIdle {
            assertEquals(
                listOf(TranslationSettingsAction.Benchmark(toSpanish), TranslationSettingsAction.CancelBenchmark, TranslationSettingsAction.Benchmark(toSpanish)),
                actions,
            )
        }
    }
}
