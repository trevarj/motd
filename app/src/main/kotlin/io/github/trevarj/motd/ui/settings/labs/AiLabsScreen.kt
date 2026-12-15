package io.github.trevarj.motd.ui.settings.labs

import android.net.Uri
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.outlined.Folder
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.trevarj.motd.R
import io.github.trevarj.motd.ai.AiCustomStyle
import io.github.trevarj.motd.ai.AiFeature
import io.github.trevarj.motd.ai.AiModelFormat
import io.github.trevarj.motd.ai.AiModelRecord
import io.github.trevarj.motd.ai.AiTranslationTarget
import io.github.trevarj.motd.ai.TranscriptionSettings
import io.github.trevarj.motd.ai.WHISPER_LANGUAGE_CODES
import io.github.trevarj.motd.ai.WhisperCatalogModel
import io.github.trevarj.motd.ai.nemotron.nemotronLocales
import io.github.trevarj.motd.audio.VoiceInputMode
import io.github.trevarj.motd.ui.ai.AiCustomStylesSheet
import io.github.trevarj.motd.ui.ai.AiTranslationTargetPicker
import io.github.trevarj.motd.ui.ai.deviceTranslationTarget
import io.github.trevarj.motd.ui.ai.displayName
import io.github.trevarj.motd.ui.components.AudioTranscriptionMark
import io.github.trevarj.motd.ui.components.ComposerMicGlyph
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
import io.github.trevarj.motd.ui.theme.readableForeground
import io.github.trevarj.motd.ui.theme.readableOutlinedTextFieldColors
import java.text.Collator
import java.util.Locale
import io.github.trevarj.motd.ui.components.EffectModalBottomSheet as ModalBottomSheet
import io.github.trevarj.motd.ui.components.EmojiOutlinedTextField as OutlinedTextField
import io.github.trevarj.motd.ui.components.EmojiText as Text
import io.github.trevarj.motd.ui.settings.SettingsTarget as SettingsTargetAnchor
import io.github.trevarj.motd.ui.theme.UiIcon as Icon

private val MODEL_MIME_TYPES = arrayOf("application/octet-stream", "*/*")

@Composable
fun AiLabsScreen(
    onBack: () -> Unit = {},
    onOpenModelLibrary: () -> Unit = {},
    target: SettingsTarget? = null,
    viewModel: AiLabsViewModel = hiltViewModel(),
) {
    if (target == SettingsTarget.AI_MODELS) {
        AiModelLibraryScreen(onBack, viewModel)
        return
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    AiLabsContent(
        state = state,
        onBack = onBack,
        onOpenModelLibrary = onOpenModelLibrary,
        onFeatureEnabled = viewModel::setFeatureEnabled,
        onAssignModel = viewModel::assignModel,
        onRetrySetup = viewModel::retrySetup,
        onReviewSetup = viewModel::reviewSetup,
        onReviewEnglishFast = viewModel::reviewEnglishFastDownload,
        onLoadWhisperCatalog = viewModel::loadWhisperCatalog,
        onReviewWhisper = viewModel::reviewWhisper,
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
    onAssignModel: (AiFeature, String, Boolean) -> Unit,
    onUpdateTranscriptionSettings: (String, TranscriptionSettings) -> Unit,
    onClearCaches: () -> Unit,
    onReviewEnglishFast: (AiFeature) -> Unit,
    onLoadWhisperCatalog: (Boolean) -> Unit,
    onReviewWhisper: (WhisperCatalogModel) -> Unit,
    onReviewSetup: (AiFeature, Uri?) -> Unit = { _, _ -> },
    onRetrySetup: () -> Unit = {},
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
    val linkedFeature =
        when (target) {
            SettingsTarget.AI_DICTATION -> AiFeature.DICTATION
            SettingsTarget.AI_TRANSCRIPTION -> AiFeature.TRANSCRIPTION
            SettingsTarget.AI_TEXT_TOOLS -> AiFeature.TEXT_TOOLS
            else -> null
        }
    var openedFeature by rememberSaveable { mutableStateOf<AiFeature?>(null) }
    var choosing by rememberSaveable { mutableStateOf<AiFeature?>(null) }
    val current = linkedFeature ?: openedFeature
    val overviewScroll = rememberScrollState()
    val scroll = if (current == null) overviewScroll else rememberScrollState()

    fun back() {
        if (openedFeature == null) {
            onBack()
        } else {
            onDismissStatus()
            openedFeature = null
        }
    }

    BackHandler(enabled = openedFeature != null, onBack = ::back)
    LaunchedEffect(state.status) {
        if (state.status?.error == true) scroll.scrollTo(0)
    }
    SettingsScaffold(
        title = if (current == null) stringResource(R.string.ai_labs_title) else current.title(),
        onBack = ::back,
        modifier = Modifier.testTag(if (current == null) "screen_ai_labs" else "screen_${current.tag()}"),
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
        if (current == null) {
            Text(
                stringResource(R.string.ai_local_disclosure),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp).testTag("ai_local_disclosure"),
            )
        }
        AiFeature.entries.forEach { feature ->
            if (current != null && current != feature) return@forEach
            key(feature) {
                val tool = state.feature(feature)
                val tag = feature.tag()
                SettingsGroup(modifier = Modifier.testTag("${tag}_group")) {
                    val toggle: @Composable () -> Unit = {
                        SwitchRow(
                            title = feature.title(),
                            subtitle = stringResource(feature.description(detail = current != null)),
                            checked = tool.enabled,
                            switchTag = "${tag}_switch",
                            leadingContent = { FeatureIcon(feature) },
                            onCheckedChange = { enable ->
                                if (enable && !tool.ready) choosing = feature else onFeatureEnabled(feature, enable)
                            },
                        )
                    }
                    if (linkedFeature != null && target != null) {
                        SettingsTargetAnchor(target.name, target.name) { modifier -> Box(modifier) { toggle() } }
                    } else {
                        toggle()
                    }
                    if (current == null) {
                        SettingsDivider(afterLeadingIcon = true)
                        SettingsNavigationRow(
                            title = stringResource(R.string.ai_model_settings),
                            summary = tool.modelStatus(state),
                            modifier = Modifier.padding(start = 40.dp).testTag("${tag}_settings"),
                            onClick = {
                                onDismissStatus()
                                openedFeature = feature
                            },
                        )
                    }
                }
            }
        }
        if (current == null) {
            SettingsGroup {
                SettingsNavigationRow(
                    title = stringResource(R.string.ai_model_library),
                    summary =
                        stringResource(
                            R.string.ai_setup_file,
                            stringResource(R.string.ai_installed_count, state.models.size),
                            formatModelBytes(state.models.sumOf { it.record.sizeBytes }),
                        ),
                    icon = Icons.Outlined.Folder,
                    modifier = Modifier.testTag("ai_model_library"),
                    onClick = onOpenModelLibrary,
                )
            }
        } else {
            val tool = state.feature(current)
            val model = tool.assignedModel ?: tool.compatibleModels.singleOrNull()
            SettingsGroup {
                SettingsNavigationRow(
                    title = stringResource(R.string.ai_model),
                    summary = tool.modelStatus(state, detail = true),
                    modifier = Modifier.testTag("${current.tag()}_model"),
                    onClick = { choosing = current },
                )
                if (current != AiFeature.TEXT_TOOLS && model != null) {
                    state.models.firstOrNull { it.record.id == model.id }?.let { item ->
                        item.settings?.let { settings ->
                            VoicePreferences(current, model, settings, item.assignments.any { it != current }) {
                                onUpdateTranscriptionSettings(model.id, it)
                            }
                        }
                    }
                }
            }
            when (current) {
                AiFeature.DICTATION -> Unit
                AiFeature.TRANSCRIPTION -> SavedTranscripts(state, onCacheTranscripts, onClearCaches)
                AiFeature.TEXT_TOOLS -> EditingPreferences(state, onDismissStatus, onUpsertCustomStyle, onDeleteCustomStyle, onTranslationTarget)
            }
        }
    }
    choosing?.let { feature ->
        AiModelChooser(
            state = state,
            feature = feature,
            onAssignModel = onAssignModel,
            onDownload = { onReviewSetup(feature, null) },
            onDownloadEnglishFast = { onReviewEnglishFast(feature) },
            onLoadWhisperCatalog = onLoadWhisperCatalog,
            onReviewWhisper = onReviewWhisper,
            onImport = {
                importFeature = feature
                picker.launch(MODEL_MIME_TYPES)
            },
            onUpdateTranscriptionSettings = onUpdateTranscriptionSettings,
            onDismiss = { choosing = null },
        )
    }
    state.setup?.let {
        AiSetupDialog(it, state, onConfirmSetup, onCancelSetup, onAssignModel, onRetrySetup, onOpenModelLibrary)
    }
}

@Composable
private fun FeatureIcon(feature: AiFeature) {
    val scheme = MaterialTheme.colorScheme
    val ink = scheme.readableForeground(scheme.primary, minimumContrast = 3.0)
    val modifier = Modifier.size(24.dp)
    when (feature) {
        AiFeature.DICTATION -> {
            Box(modifier) {
                ComposerMicGlyph(VoiceInputMode.DICTATION, null, ink, Modifier.requiredSize(32.dp), scheme.surfaceContainerLow)
            }
        }

        AiFeature.TRANSCRIPTION -> {
            AudioTranscriptionMark(ink, modifier)
        }

        AiFeature.TEXT_TOOLS -> {
            Icon(Icons.Filled.AutoFixHigh, null, modifier, ink)
        }
    }
}

@Composable
internal fun AiFeature.title(): String =
    stringResource(
        when (this) {
            AiFeature.DICTATION -> R.string.ai_dictation
            AiFeature.TRANSCRIPTION -> R.string.ai_transcription
            AiFeature.TEXT_TOOLS -> R.string.ai_text_tools
        },
    )

@StringRes
private fun AiFeature.description(detail: Boolean): Int =
    when (this) {
        AiFeature.DICTATION -> if (detail) R.string.ai_dictation_instruction else R.string.ai_dictation_summary
        AiFeature.TRANSCRIPTION -> R.string.ai_transcription_summary
        AiFeature.TEXT_TOOLS -> R.string.ai_text_tools_summary
    }

@Composable
private fun AiFeatureUiState.modelStatus(
    state: AiLabsUiState,
    detail: Boolean = false,
): String {
    if (assignedModel == null) {
        if (compatibleModels.isNotEmpty() && selectableModels.isEmpty()) return stringResource(R.string.ai_review_settings)
        if (!detail) return stringResource(R.string.ai_choose_active_model)
        val recommendation =
            when (feature) {
                AiFeature.DICTATION -> {
                    if (compatibleModels.size > 1) return stringResource(R.string.ai_choose_active_model)
                    compatibleModels.firstOrNull()?.modelName()
                        ?: stringResource(R.string.ai_setup_file, stringResource(R.string.ai_english_fast), stringResource(R.string.ai_nemotron))
                }

                AiFeature.TRANSCRIPTION -> {
                    if (compatibleModels.size > 1) return stringResource(R.string.ai_choose_active_model)
                    compatibleModels.firstOrNull()?.modelName() ?: stringResource(R.string.ai_whisper_base)
                }

                AiFeature.TEXT_TOOLS -> {
                    stringResource(R.string.ai_qwen)
                }
            }
        return stringResource(R.string.ai_setup_file, stringResource(R.string.ai_choose_active_model), recommendation)
    }
    val name = assignedModel.modelName()
    if (!ready) return stringResource(R.string.ai_setup_file, name, stringResource(R.string.ai_review_settings))
    if (feature == AiFeature.TEXT_TOOLS) return name
    val code =
        state.models
            .firstOrNull { it.record.id == assignedModel.id }
            ?.settings
            ?.language
    val language =
        when {
            assignedModel.metadata.isMultilingual == false -> stringResource(R.string.ai_english_only)
            code == null || code == "auto" -> stringResource(R.string.ai_language_auto)
            else -> speechLanguageName(code, LocalLocale.current.platformLocale)
        }
    return stringResource(R.string.ai_setup_file, name, language)
}

@Composable
private fun SavedTranscripts(
    state: AiLabsUiState,
    onCacheTranscripts: (Boolean) -> Unit,
    onClearCaches: () -> Unit,
) {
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
}

@Composable
private fun EditingPreferences(
    state: AiLabsUiState,
    onDismissStatus: () -> Unit,
    onUpsertCustomStyle: (AiCustomStyle) -> Unit,
    onDeleteCustomStyle: (String) -> Unit,
    onTranslationTarget: (AiTranslationTarget, Boolean) -> Unit,
) {
    var managingStyles by rememberSaveable { mutableStateOf(false) }
    var pickingForDraft by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val locale = LocalLocale.current.platformLocale
    val deviceTarget = deviceTranslationTarget()
    val readTarget = state.readTranslationTarget ?: deviceTarget
    val writeTarget = state.writeTranslationTarget ?: deviceTarget
    SettingsGroup(title = stringResource(R.string.ai_writing), modifier = Modifier.testTag("ai_writing")) {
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
    SettingsGroup(title = stringResource(R.string.chat_translation_label), modifier = Modifier.testTag("ai_translation")) {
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
internal fun VoicePreferences(
    feature: AiFeature,
    model: AiModelRecord,
    settings: TranscriptionSettings,
    shared: Boolean,
    onSave: (TranscriptionSettings) -> Unit,
) {
    val englishFast = model.format == AiModelFormat.TINYASR_ENGLISH
    val tag = feature.tag()
    var picking by rememberSaveable(model.id) { mutableStateOf(false) }
    var expanded by rememberSaveable(model.id) { mutableStateOf(false) }
    SettingsDivider()
    if (englishFast || model.metadata.isMultilingual == false) {
        SettingsValueRow(
            title = stringResource(R.string.ai_transcription_language),
            value = stringResource(R.string.ai_english_only),
            modifier = Modifier.testTag("${tag}_language"),
        )
    } else {
        SettingsNavigationRow(
            title = stringResource(R.string.ai_transcription_language),
            value =
                if (settings.language == "auto") {
                    stringResource(R.string.ai_language_auto)
                } else {
                    speechLanguageName(settings.language, LocalLocale.current.platformLocale)
                },
            modifier = Modifier.testTag("${tag}_language"),
            onClick = { picking = true },
        )
        if (picking) {
            VoiceLanguagePicker(feature, settings.language, { code ->
                picking = false
                onSave(settings.copy(language = code))
            }, { picking = false })
        }
    }
    SettingsNavigationRow(
        title = stringResource(R.string.ai_advanced_settings),
        summary =
            stringResource(
                when {
                    shared -> R.string.ai_shared_threads
                    model.format != AiModelFormat.WHISPER_GGML -> R.string.ai_cpu_threads
                    else -> R.string.ai_advanced_settings_summary
                },
            ),
        value = stringResource(if (expanded) R.string.ai_hide else R.string.ai_show),
        modifier = Modifier.testTag("${tag}_advanced"),
        onClick = { expanded = !expanded },
    )
    val drafts = key(model.id, settings.cpuThreads, settings.initialPrompt) { rememberSaveableStateHolder() }
    val reveal = Modifier.disclosureClip(expanded)
    if (expanded) {
        Box(reveal) {
            drafts.SaveableStateProvider(model.id) { AdvancedVoiceSettings(tag, model, settings, onSave) }
        }
    }
}

private fun speechLanguageName(
    code: String,
    locale: Locale,
): String {
    // Whisper uses the deprecated Javanese code; keep its native value for inference only.
    val language = Locale.forLanguageTag(if (code == "jw") "jv" else code)
    // ar-AR is NVIDIA's Arabic prompt, not Arabic as spoken in Argentina.
    if (language.country.isNotEmpty() && code != "ar-AR") return language.getDisplayName(locale)
    val name = language.getDisplayLanguage(locale)
    return if (name == language.language) language.getDisplayLanguage(Locale.ENGLISH) else name
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VoiceLanguagePicker(
    feature: AiFeature,
    selected: String,
    onSelected: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val locale = LocalLocale.current.platformLocale
    val auto = stringResource(R.string.ai_language_auto)
    val tag = feature.tag()
    val codes = if (feature == AiFeature.DICTATION) nemotronLocales else WHISPER_LANGUAGE_CODES
    var query by rememberSaveable { mutableStateOf("") }
    val choices =
        remember(locale, auto, codes) {
            val collator = Collator.getInstance(locale)
            listOf("auto" to auto) + codes.map { it to speechLanguageName(it, locale) }.sortedWith { a, b -> collator.compare(a.second, b.second) }
        }
    val searchKeys = remember(choices, locale) { choices.associate { (code, name) -> code to name.settingsSearchKey(locale) } }
    val results =
        remember(searchKeys, query) {
            val search = query.trim().settingsSearchKey(locale)
            if (search.isEmpty()) choices else choices.filter { (code, _) -> searchKeys.getValue(code).contains(search) || code.startsWith(search, ignoreCase = true) }
        }
    ModalBottomSheet(onDismissRequest = onDismiss, modifier = Modifier.testTag("${tag}_language_sheet")) {
        OutlinedTextField(
            colors = readableOutlinedTextFieldColors(),
            value = query,
            onValueChange = { query = it },
            label = { Text(stringResource(R.string.ai_search_languages)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(16.dp).testTag("${tag}_language_search"),
        )
        if (results.isEmpty()) Text(stringResource(R.string.ai_no_languages), modifier = Modifier.padding(16.dp))
        LazyColumn(Modifier.fillMaxWidth().selectableGroup()) {
            items(results, key = { it.first }) { (code, name) ->
                RadioRow(
                    label = name,
                    selected = code == selected,
                    enabled = true,
                    onClick = { onSelected(code) },
                    modifier = Modifier.testTag("${tag}_language_$code"),
                )
            }
        }
    }
}

@Composable
private fun AdvancedVoiceSettings(
    tag: String,
    model: AiModelRecord,
    settings: TranscriptionSettings,
    onSave: (TranscriptionSettings) -> Unit,
) {
    val whisper = model.format == AiModelFormat.WHISPER_GGML
    var prompt by rememberSaveable { mutableStateOf(settings.initialPrompt) }
    var threads by rememberSaveable { mutableStateOf(settings.cpuThreads.toString()) }
    var error by rememberSaveable { mutableStateOf(false) }
    val maximum = minOf(Runtime.getRuntime().availableProcessors().coerceAtLeast(1), model.metadata.maximumCpuThreads ?: Int.MAX_VALUE)
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).testTag("${tag}_settings_editor"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (whisper) {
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
            modifier = Modifier.fillMaxWidth().testTag("${tag}_cpu_threads"),
        )
        if (error) {
            PersistentStatusNotice(text = stringResource(R.string.ai_error_threads_range), error = true, modifier = Modifier.testTag("${tag}_settings_error"))
        }
        SettingsActionRow(
            title = stringResource(R.string.action_save),
            modifier = Modifier.testTag("${tag}_settings_save"),
            onClick = {
                val count = threads.toIntOrNull()
                if (count == null || count !in 1..maximum) {
                    error = true
                } else {
                    error = false
                    val language = if (model.format == AiModelFormat.TINYASR_ENGLISH) "en" else settings.language
                    onSave(TranscriptionSettings(language = language, initialPrompt = if (whisper) prompt else "", cpuThreads = count))
                }
            },
        )
        SettingsActionRow(
            title = stringResource(R.string.action_reset),
            summary = if (whisper) stringResource(R.string.ai_voice_reset_summary) else null,
            modifier = Modifier.testTag("${tag}_settings_reset"),
            onClick = {
                val defaults = TranscriptionSettings.defaults(model.metadata)
                threads = defaults.cpuThreads.toString()
                prompt = defaults.initialPrompt
                error = false
                onSave(defaults)
            },
        )
    }
}

internal fun AiFeature.tag(): String =
    when (this) {
        AiFeature.DICTATION -> "ai_dictation"
        AiFeature.TRANSCRIPTION -> "ai_transcription"
        AiFeature.TEXT_TOOLS -> "ai_text_tools"
    }

@Composable
internal fun modelMetadataSummary(model: AiModelRecord): String = stringResource(R.string.settings_ai_model_summary, model.format.name, model.metadata.architecture, model.metadata.quantization, formatModelBytes(model.sizeBytes))

@Composable
internal fun formatModelBytes(bytes: Long): String = Formatter.formatFileSize(LocalContext.current, bytes)
