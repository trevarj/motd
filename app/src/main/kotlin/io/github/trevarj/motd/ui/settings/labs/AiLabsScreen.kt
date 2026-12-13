package io.github.trevarj.motd.ui.settings.labs

import android.net.Uri
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.trevarj.motd.R
import io.github.trevarj.motd.ai.AiCustomStyle
import io.github.trevarj.motd.ai.AiFeature
import io.github.trevarj.motd.ai.AiModelArtifact
import io.github.trevarj.motd.ai.AiModelFormat
import io.github.trevarj.motd.ai.AiModelRecord
import io.github.trevarj.motd.ai.AiTranslationTarget
import io.github.trevarj.motd.ai.TranscriptionSettings
import io.github.trevarj.motd.ai.WHISPER_LANGUAGE_CODES
import io.github.trevarj.motd.ui.ai.AiCustomStylesSheet
import io.github.trevarj.motd.ui.ai.AiTranslationTargetPicker
import io.github.trevarj.motd.ui.ai.deviceTranslationTarget
import io.github.trevarj.motd.ui.ai.displayName
import io.github.trevarj.motd.ui.nav.SettingsTarget
import io.github.trevarj.motd.ui.settings.PersistentStatusNotice
import io.github.trevarj.motd.ui.settings.RadioRow
import io.github.trevarj.motd.ui.settings.SettingsActionRow
import io.github.trevarj.motd.ui.settings.SettingsDivider
import io.github.trevarj.motd.ui.settings.SettingsGroup
import io.github.trevarj.motd.ui.settings.SettingsNavigationRow
import io.github.trevarj.motd.ui.settings.SettingsScaffold
import io.github.trevarj.motd.ui.settings.SettingsValueRow
import io.github.trevarj.motd.ui.settings.SwitchRow
import io.github.trevarj.motd.ui.settings.disclosureClip
import io.github.trevarj.motd.ui.settings.settingsSearchKey
import io.github.trevarj.motd.ui.theme.readableOutlinedTextFieldColors
import java.text.Collator
import java.util.Locale
import io.github.trevarj.motd.ui.components.EffectModalBottomSheet as ModalBottomSheet
import io.github.trevarj.motd.ui.components.EmojiOutlinedTextField as OutlinedTextField
import io.github.trevarj.motd.ui.components.EmojiText as Text
import io.github.trevarj.motd.ui.settings.SettingsTarget as SettingsTargetAnchor

private val MODEL_MIME_TYPES = arrayOf("application/octet-stream", "*/*")

@Composable
fun AiLabsScreen(
    onBack: () -> Unit = {},
    onOpenModelLibrary: () -> Unit = {},
    target: SettingsTarget? = null,
    viewModel: AiLabsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    AiLabsContent(
        state = state,
        onBack = onBack,
        onOpenModelLibrary = onOpenModelLibrary,
        onFeatureEnabled = viewModel::setFeatureEnabled,
        onUseAndEnable = viewModel::useAndEnable,
        onReviewSetup = viewModel::reviewSetup,
        onReviewEnglishFast = viewModel::reviewEnglishFastDownload,
        onConfirmSetup = viewModel::confirmSetup,
        onCancelSetup = viewModel::cancelSetup,
        onUpdateTranscriptionSettings = viewModel::updateTranscriptionSettings,
        onCacheTranscripts = viewModel::setCacheTranscripts,
        onClearCaches = viewModel::clearCaches,
        onDismissStatus = viewModel::dismissStatus,
        target = target,
        onUpsertCustomStyle = viewModel::upsertCustomStyle,
        onDeleteCustomStyle = viewModel::deleteCustomStyle,
        onTranslationTarget = viewModel::setTranslationTarget,
    )
}

@Composable
internal fun AiLabsContent(
    state: AiLabsUiState,
    onBack: () -> Unit,
    onOpenModelLibrary: () -> Unit,
    onFeatureEnabled: (AiFeature, Boolean) -> Unit,
    onUseAndEnable: (AiFeature, String) -> Unit,
    onUpdateTranscriptionSettings: (String, TranscriptionSettings) -> Unit,
    onClearCaches: () -> Unit,
    onReviewEnglishFast: () -> Unit,
    onReviewSetup: (AiFeature, Uri?) -> Unit = { _, _ -> },
    onConfirmSetup: () -> Unit = {},
    onCancelSetup: () -> Unit = {},
    onCacheTranscripts: (Boolean) -> Unit = {},
    onDismissStatus: () -> Unit = {},
    target: SettingsTarget? = null,
    onUpsertCustomStyle: (AiCustomStyle) -> Unit = {},
    onDeleteCustomStyle: (String) -> Unit = {},
    onTranslationTarget: (AiTranslationTarget, Boolean) -> Unit = { _, _ -> },
) {
    var importFeature by rememberSaveable { mutableStateOf<AiFeature?>(null) }
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            val feature = importFeature
            importFeature = null
            if (feature != null && uri != null) onReviewSetup(feature, uri)
        }
    var managingStyles by rememberSaveable { mutableStateOf(false) }
    var pickingForDraft by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val locale = LocalLocale.current.platformLocale
    val deviceTarget = deviceTranslationTarget()
    val readTarget = state.readTranslationTarget ?: deviceTarget
    val writeTarget = state.writeTranslationTarget ?: deviceTarget
    val scroll = rememberScrollState()
    LaunchedEffect(state.status, managingStyles) {
        if (state.status?.error == true && !managingStyles) scroll.scrollTo(0)
    }
    SettingsScaffold(
        title = stringResource(R.string.ai_labs_title),
        onBack = onBack,
        modifier = Modifier.testTag("screen_ai_labs"),
        scrollState = scroll,
        status = {
            state.status?.let {
                PersistentStatusNotice(
                    text = stringResource(it.message),
                    error = it.error,
                    onDismiss = onDismissStatus,
                    modifier = Modifier.testTag("ai_status"),
                )
            }
        },
    ) {
        PersistentStatusNotice(
            text = stringResource(R.string.ai_local_disclosure),
            modifier = Modifier.testTag("ai_local_disclosure"),
        )
        AiFeature.entries.forEach { feature ->
            key(feature) {
                AiFeatureSection(
                    featureState = state.feature(feature),
                    models = state.models,
                    requestedTarget = target,
                    onDownload = { onReviewSetup(feature, null) },
                    onDownloadEnglishFast = onReviewEnglishFast,
                    onImport = {
                        importFeature = feature
                        picker.launch(MODEL_MIME_TYPES)
                    },
                    onFeatureEnabled = { onFeatureEnabled(feature, it) },
                    onUseAndEnable = { onUseAndEnable(feature, it) },
                    onUpdateTranscriptionSettings = onUpdateTranscriptionSettings,
                )
            }
        }
        SettingsGroup(title = stringResource(R.string.ai_text_preferences)) {
            SettingsNavigationRow(
                title = stringResource(R.string.ai_read_in),
                summary = stringResource(R.string.ai_read_in_summary),
                value = readTarget.displayName(locale),
                modifier = Modifier.testTag("ai_read_translation_target"),
                onClick = { pickingForDraft = false },
            )
            SettingsDivider()
            SettingsNavigationRow(
                title = stringResource(R.string.ai_write_in),
                summary = stringResource(R.string.ai_write_in_summary),
                value = writeTarget.displayName(locale),
                modifier = Modifier.testTag("ai_write_translation_target"),
                onClick = { pickingForDraft = true },
            )
            SettingsDivider()
            SettingsNavigationRow(
                title = stringResource(R.string.ai_text_custom_styles),
                value = state.customStyles.size.toString(),
                modifier = Modifier.testTag("ai_manage_styles"),
                onClick = {
                    onDismissStatus()
                    managingStyles = true
                },
            )
        }
        SettingsGroup(title = stringResource(R.string.ai_storage_section)) {
            SwitchRow(
                title = stringResource(R.string.ai_cache_transcripts),
                subtitle = stringResource(R.string.ai_cache_transcripts_summary),
                checked = state.cacheTranscripts,
                onCheckedChange = onCacheTranscripts,
                switchTag = "ai_cache_transcripts",
            )
            SettingsDivider()
            SettingsActionRow(
                title = stringResource(if (state.clearingCaches) R.string.ai_clearing_caches else R.string.ai_clear_caches),
                summary = stringResource(R.string.ai_clear_caches_summary),
                enabled = !state.clearingCaches,
                modifier = Modifier.testTag("ai_clear_caches"),
                onClick = onClearCaches,
            )
        }
        SettingsTargetAnchor(target?.name, SettingsTarget.AI_MODELS.name) { modifier ->
            SettingsGroup(title = stringResource(R.string.ai_advanced_settings), modifier = modifier) {
                SettingsNavigationRow(
                    title = stringResource(R.string.ai_model_library),
                    summary = stringResource(R.string.ai_model_library_summary),
                    value = pluralStringResource(R.plurals.ai_model_count, state.models.size, state.models.size),
                    modifier = Modifier.testTag("ai_model_library"),
                    onClick = onOpenModelLibrary,
                )
            }
        }
    }
    state.setup?.let {
        AiSetupDialog(it, state, onConfirmSetup, onCancelSetup, onUseAndEnable)
    }
    pickingForDraft?.let { forDraft ->
        AiTranslationTargetPicker(if (forDraft) writeTarget else readTarget, {
            onTranslationTarget(it, forDraft)
            pickingForDraft = null
        }, { pickingForDraft = null })
    }
    if (managingStyles) {
        AiCustomStylesSheet(
            state.customStyles,
            onUpsertCustomStyle,
            onDeleteCustomStyle,
            { managingStyles = false },
            error = state.status?.takeIf { it.error }?.let { stringResource(it.message) },
        )
    }
}

@Composable
private fun AiFeatureSection(
    featureState: AiFeatureUiState,
    models: List<AiModelUiState>,
    requestedTarget: SettingsTarget?,
    onDownload: () -> Unit,
    onDownloadEnglishFast: () -> Unit,
    onImport: () -> Unit,
    onFeatureEnabled: (Boolean) -> Unit,
    onUseAndEnable: (String) -> Unit,
    onUpdateTranscriptionSettings: (String, TranscriptionSettings) -> Unit,
) {
    val feature = featureState.feature
    val voice = feature == AiFeature.TRANSCRIPTION
    val tag = feature.tag()
    val target = if (voice) SettingsTarget.AI_TRANSCRIPTION else SettingsTarget.AI_TEXT_TOOLS
    val artifact = if (voice) AiModelArtifact.WhisperBase else AiModelArtifact.Qwen
    val installed = featureState.compatibleModels
    var choosing by rememberSaveable { mutableStateOf(false) }
    var candidateId by rememberSaveable(featureState.assignedModel?.id) { mutableStateOf<String?>(null) }
    val model =
        installed.firstOrNull { it.id == candidateId }
            ?: featureState.assignedModel
            ?: featureState.selectableModels.lastOrNull { it.format != AiModelFormat.TINYASR_ENGLISH }
            ?: featureState.selectableModels.lastOrNull()
            ?: installed.lastOrNull()
    val active = featureState.enabled && model == featureState.assignedModel
    val ready = model != null && model in featureState.selectableModels
    val summary = stringResource(if (voice) R.string.ai_transcription_summary else R.string.ai_text_tools_summary)
    SettingsGroup(modifier = Modifier.testTag("${tag}_group")) {
        SettingsTargetAnchor(requestedTarget?.name, target.name) { modifier ->
            Box(modifier) {
                SwitchRow(
                    title = stringResource(if (voice) R.string.ai_transcription else R.string.ai_text_tools),
                    subtitle = if (featureState.enabled) stringResource(R.string.ai_using_model, featureState.assignedModel!!.displayName) else summary,
                    checked = featureState.enabled,
                    onCheckedChange = { enable ->
                        when {
                            !enable -> onFeatureEnabled(false)
                            model == null -> onDownload()
                            featureState.ready && model == featureState.assignedModel -> onFeatureEnabled(true)
                            else -> choosing = true
                        }
                    },
                    switchTag = "${tag}_switch",
                )
            }
        }
        SettingsDivider()
        if (model != null) {
            SettingsNavigationRow(
                title = model.displayName,
                summary = stringResource(if (ready) R.string.ai_active_model_ready else R.string.ai_model_setup_required),
                modifier = Modifier.testTag("${tag}_model"),
                onClick = { choosing = true },
            )
            if (!active && ready) {
                SettingsActionRow(
                    title = stringResource(R.string.ai_use_and_enable),
                    modifier = Modifier.testTag("${tag}_use_and_enable"),
                    onClick = { onUseAndEnable(model.id) },
                )
            }
            if (voice) {
                models.firstOrNull { it.record.id == model.id }?.settings?.let { settings ->
                    VoicePreferences(model, settings) { onUpdateTranscriptionSettings(model.id, it) }
                }
            }
        }
        if (installed.none { it.id == artifact.sha256 }) {
            SettingsActionRow(
                title = stringResource(if (voice) R.string.ai_download_voice_model else R.string.ai_download_text_model),
                summary = stringResource(R.string.ai_recommended_source, formatModelBytes(artifact.sizeBytes), artifact.repository),
                modifier = Modifier.testTag(if (voice) "ai_recommended_transcription_download" else "ai_download_text_model"),
                onClick = onDownload,
            )
        }
        if (voice && installed.none { it.format == AiModelFormat.TINYASR_ENGLISH }) {
            EnglishFastDownloadRow("ai_transcription_english_fast_download", onDownloadEnglishFast)
        }
        if (voice || installed.isEmpty()) {
            SettingsActionRow(
                title = stringResource(if (voice) R.string.ai_import_model else R.string.ai_import_text_model),
                summary = stringResource(if (voice) R.string.ai_import_model_summary else R.string.ai_import_text_model_summary),
                modifier = Modifier.testTag(if (voice) "ai_import_model" else "ai_import_text_model"),
                onClick = onImport,
            )
        }
    }
    if (choosing && model != null) {
        ModelSelectionSheet(
            featureState = featureState,
            selected = model,
            onSelect = { candidateId = it },
            onUseAndEnable = onUseAndEnable,
            onDismiss = { choosing = false },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModelSelectionSheet(
    featureState: AiFeatureUiState,
    selected: AiModelRecord,
    onSelect: (String) -> Unit,
    onUseAndEnable: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val tag = featureState.feature.tag()
    ModalBottomSheet(onDismissRequest = onDismiss, modifier = Modifier.testTag("${tag}_model_sheet")) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            Text(stringResource(R.string.ai_choose_active_model), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(16.dp))
            Column(Modifier.selectableGroup()) {
                featureState.compatibleModels.forEach { model ->
                    RadioRow(
                        label = model.displayName,
                        subtitle =
                            if (model.format == AiModelFormat.TINYASR_ENGLISH) {
                                stringResource(R.string.ai_english_fast_summary)
                            } else {
                                modelMetadataSummary(model)
                            },
                        selected = selected.id == model.id,
                        enabled = true,
                        onClick = { onSelect(model.id) },
                        modifier = Modifier.testTag("${tag}_model_option_${model.id}"),
                    )
                }
            }
            SettingsDivider()
            if (selected !in featureState.selectableModels) {
                SettingsActionRow(title = stringResource(R.string.ai_model_setup_required), onClick = onDismiss)
            } else if (featureState.enabled && selected == featureState.assignedModel) {
                SettingsActionRow(title = stringResource(R.string.action_ok), onClick = onDismiss)
            } else {
                SettingsActionRow(
                    title = stringResource(R.string.ai_use_and_enable),
                    modifier = Modifier.testTag("${tag}_model_confirm"),
                    onClick = {
                        onUseAndEnable(selected.id)
                        onDismiss()
                    },
                )
            }
        }
    }
}

@Composable
private fun VoicePreferences(
    model: AiModelRecord,
    settings: TranscriptionSettings,
    onSave: (TranscriptionSettings) -> Unit,
) {
    val englishFast = model.format == AiModelFormat.TINYASR_ENGLISH
    var picking by rememberSaveable(model.id) { mutableStateOf(false) }
    var expanded by rememberSaveable(model.id) { mutableStateOf(false) }
    SettingsDivider()
    if (englishFast || model.metadata.isMultilingual == false) {
        SettingsValueRow(
            title = stringResource(R.string.ai_transcription_language),
            value = stringResource(R.string.ai_english_only),
            modifier = Modifier.testTag("ai_transcription_language"),
        )
    } else {
        SettingsNavigationRow(
            title = stringResource(R.string.ai_transcription_language),
            value =
                if (settings.language == "auto") {
                    stringResource(R.string.ai_language_auto)
                } else {
                    whisperLanguageName(settings.language, LocalLocale.current.platformLocale)
                },
            modifier = Modifier.testTag("ai_transcription_language"),
            onClick = { picking = true },
        )
        if (picking) {
            VoiceLanguagePicker(settings.language, { code ->
                picking = false
                onSave(settings.copy(language = code))
            }, { picking = false })
        }
    }
    SettingsNavigationRow(
        title = stringResource(R.string.ai_advanced_settings),
        summary = stringResource(if (englishFast) R.string.ai_cpu_threads else R.string.ai_advanced_settings_summary),
        value = stringResource(if (expanded) R.string.ai_hide else R.string.ai_show),
        modifier = Modifier.testTag("ai_transcription_advanced"),
        onClick = { expanded = !expanded },
    )
    val drafts = key(model.id, settings.cpuThreads, settings.initialPrompt) { rememberSaveableStateHolder() }
    val reveal = Modifier.disclosureClip(expanded)
    if (expanded) {
        Box(reveal) {
            drafts.SaveableStateProvider(model.id) { AdvancedVoiceSettings(model, settings, onSave) }
        }
    }
}

private fun whisperLanguageName(
    code: String,
    locale: Locale,
): String {
    // Whisper uses the deprecated Javanese code; keep its native value for inference only.
    val language = Locale.forLanguageTag(if (code == "jw") "jv" else code)
    val name = language.getDisplayLanguage(locale)
    return if (name == language.language) language.getDisplayLanguage(Locale.ENGLISH) else name
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VoiceLanguagePicker(
    selected: String,
    onSelected: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val locale = LocalLocale.current.platformLocale
    val auto = stringResource(R.string.ai_language_auto)
    var query by rememberSaveable { mutableStateOf("") }
    val choices =
        remember(locale, auto) {
            val collator = Collator.getInstance(locale)
            listOf("auto" to auto) + WHISPER_LANGUAGE_CODES.map { it to whisperLanguageName(it, locale) }.sortedWith { a, b -> collator.compare(a.second, b.second) }
        }
    val searchKeys = remember(choices, locale) { choices.associate { (code, name) -> code to name.settingsSearchKey(locale) } }
    val results =
        remember(searchKeys, query) {
            val search = query.trim().settingsSearchKey(locale)
            if (search.isEmpty()) choices else choices.filter { (code, _) -> searchKeys.getValue(code).contains(search) || code.startsWith(search) }
        }
    ModalBottomSheet(onDismissRequest = onDismiss, modifier = Modifier.testTag("ai_transcription_language_sheet")) {
        OutlinedTextField(
            colors = readableOutlinedTextFieldColors(),
            value = query,
            onValueChange = { query = it },
            label = { Text(stringResource(R.string.ai_search_languages)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(16.dp).testTag("ai_transcription_language_search"),
        )
        if (results.isEmpty()) Text(stringResource(R.string.ai_no_languages), modifier = Modifier.padding(16.dp))
        LazyColumn(Modifier.fillMaxWidth().selectableGroup()) {
            items(results, key = { it.first }) { (code, name) ->
                RadioRow(
                    label = name,
                    selected = code == selected,
                    enabled = true,
                    onClick = { onSelected(code) },
                    modifier = Modifier.testTag("ai_transcription_language_$code"),
                )
            }
        }
    }
}

@Composable
private fun AdvancedVoiceSettings(
    model: AiModelRecord,
    settings: TranscriptionSettings,
    onSave: (TranscriptionSettings) -> Unit,
) {
    val englishFast = model.format == AiModelFormat.TINYASR_ENGLISH
    var prompt by rememberSaveable { mutableStateOf(settings.initialPrompt) }
    var threads by rememberSaveable { mutableStateOf(settings.cpuThreads.toString()) }
    var error by rememberSaveable { mutableStateOf(false) }
    val maximum = minOf(Runtime.getRuntime().availableProcessors().coerceAtLeast(1), model.metadata.maximumCpuThreads ?: Int.MAX_VALUE)
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).testTag("ai_transcription_settings"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (!englishFast) {
            OutlinedTextField(
                colors = readableOutlinedTextFieldColors(),
                value = prompt,
                onValueChange = { prompt = it },
                label = { Text(stringResource(R.string.ai_initial_prompt)) },
                supportingText = { Text(stringResource(R.string.ai_initial_prompt_summary)) },
                minLines = 2,
                singleLine = false,
                modifier = Modifier.fillMaxWidth().testTag("ai_transcription_initial_prompt"),
            )
        }
        OutlinedTextField(
            colors = readableOutlinedTextFieldColors(),
            value = threads,
            onValueChange = { threads = it },
            label = { Text(stringResource(R.string.ai_cpu_threads)) },
            supportingText = { Text(stringResource(R.string.ai_metadata_cpu_threads, maximum)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth().testTag("ai_transcription_cpu_threads"),
        )
        if (error) {
            PersistentStatusNotice(text = stringResource(R.string.ai_error_threads_range), error = true, modifier = Modifier.testTag("ai_transcription_settings_error"))
        }
        SettingsActionRow(
            title = stringResource(R.string.action_save),
            modifier = Modifier.testTag("ai_transcription_settings_save"),
            onClick = {
                val count = threads.toIntOrNull()
                if (count == null || count !in 1..maximum) {
                    error = true
                } else {
                    error = false
                    onSave(
                        if (englishFast) {
                            TranscriptionSettings(language = "en", cpuThreads = count)
                        } else {
                            settings.copy(initialPrompt = prompt, cpuThreads = count)
                        },
                    )
                }
            },
        )
        SettingsActionRow(
            title = stringResource(R.string.action_reset),
            summary = if (englishFast) null else stringResource(R.string.ai_voice_reset_summary),
            modifier = Modifier.testTag("ai_transcription_settings_reset"),
            onClick = {
                val defaults = TranscriptionSettings.defaults(model.metadata)
                threads = defaults.cpuThreads.toString()
                prompt = defaults.initialPrompt
                error = false
                onSave(if (englishFast) defaults.copy(language = "en") else defaults)
            },
        )
    }
}

internal fun AiFeature.tag(): String =
    when (this) {
        AiFeature.TRANSCRIPTION -> "ai_transcription"
        AiFeature.TEXT_TOOLS -> "ai_text_tools"
    }

@Composable
internal fun modelMetadataSummary(model: AiModelRecord): String = stringResource(R.string.settings_ai_model_summary, model.format.name, model.metadata.architecture, model.metadata.quantization, formatModelBytes(model.sizeBytes))

@Composable
internal fun formatModelBytes(bytes: Long): String = Formatter.formatFileSize(LocalContext.current, bytes)
