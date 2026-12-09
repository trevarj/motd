package io.github.trevarj.motd.ui.settings.labs

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.trevarj.motd.R
import io.github.trevarj.motd.ai.AiCustomStyle
import io.github.trevarj.motd.ai.AiModelCapability
import io.github.trevarj.motd.ai.AiModelRecord
import io.github.trevarj.motd.ai.AiTranslationTarget
import io.github.trevarj.motd.ai.TranscriptionSettings
import io.github.trevarj.motd.ui.ai.AiCustomStylesSheet
import io.github.trevarj.motd.ui.ai.AiTranslationTargetPicker
import io.github.trevarj.motd.ui.ai.defaultTranslationTarget
import io.github.trevarj.motd.ui.settings.PersistentStatusNotice
import io.github.trevarj.motd.ui.settings.SettingsActionRow
import io.github.trevarj.motd.ui.settings.SettingsDivider
import io.github.trevarj.motd.ui.settings.SettingsGroup
import io.github.trevarj.motd.ui.settings.SettingsNavigationRow
import io.github.trevarj.motd.ui.settings.SettingsScaffold
import io.github.trevarj.motd.ui.theme.readableTextButtonColors
import java.text.DateFormat
import java.util.Date
import io.github.trevarj.motd.ui.components.EmojiText as Text

private val MODEL_MIME_TYPES = arrayOf("application/octet-stream", "*/*")

@Composable
fun AiModelLibraryScreen(
    onBack: () -> Unit = {},
    viewModel: AiLabsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    AiModelLibraryContent(
        state = state,
        onBack = onBack,
        onImport = viewModel::importModel,
        onUpdateTranscriptionSettings = viewModel::updateTranscriptionSettings,
        onDelete = viewModel::deleteModel,
        onDismissStatus = viewModel::dismissStatus,
        onDownloadTextModel = viewModel::downloadTextModel,
        onCancelSetup = viewModel::cancelSetup,
        onUpsertCustomStyle = viewModel::upsertCustomStyle,
        onDeleteCustomStyle = viewModel::deleteCustomStyle,
        onTranslationTarget = viewModel::setTranslationTarget,
    )
}

@Composable
internal fun AiModelLibraryContent(
    state: AiLabsUiState,
    onBack: () -> Unit,
    onImport: (Uri, AiModelCapability) -> Unit,
    onUpdateTranscriptionSettings: (String, TranscriptionSettings) -> Unit,
    onDelete: (String) -> Unit,
    onDismissStatus: () -> Unit = {},
    onDownloadTextModel: () -> Unit = {},
    onCancelSetup: () -> Unit = {},
    onUpsertCustomStyle: (AiCustomStyle) -> Unit = {},
    onDeleteCustomStyle: (String) -> Unit = {},
    onTranslationTarget: (AiTranslationTarget) -> Unit = {},
) {
    var pendingDelete by rememberSaveable { mutableStateOf<String?>(null) }
    var importCapability by rememberSaveable { mutableStateOf(AiModelCapability.TRANSCRIPTION) }
    var confirmDownload by rememberSaveable { mutableStateOf(false) }
    var managingStyles by rememberSaveable { mutableStateOf(false) }
    var pickingTarget by rememberSaveable { mutableStateOf(false) }
    val effectiveTarget = state.translationTarget ?: defaultTranslationTarget(LocalLocale.current.platformLocale)
    val context = LocalContext.current
    val modelLicenseUrl = stringResource(R.string.ai_text_model_license_url)
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) onImport(uri, importCapability)
        }

    SettingsScaffold(
        title = stringResource(R.string.ai_model_library),
        onBack = onBack,
        modifier = Modifier.testTag("screen_ai_model_library"),
        status = {
            state.status?.let { status ->
                PersistentStatusNotice(
                    text = stringResource(status.message),
                    error = status.error,
                    onDismiss = onDismissStatus,
                    modifier = Modifier.testTag("ai_library_status"),
                )
            }
        },
    ) {
        PersistentStatusNotice(
            text = stringResource(R.string.ai_model_responsibility),
            modifier = Modifier.testTag("ai_model_responsibility"),
        )
        SettingsGroup {
            SettingsActionRow(
                title = stringResource(R.string.ai_import_model),
                summary = stringResource(R.string.ai_import_model_summary),
                enabled = !state.importing,
                modifier = Modifier.testTag("ai_import_model"),
                onClick = {
                    importCapability = AiModelCapability.TRANSCRIPTION
                    picker.launch(MODEL_MIME_TYPES)
                },
            )
            SettingsActionRow(
                title = stringResource(R.string.ai_import_text_model),
                summary = stringResource(R.string.ai_import_text_model_summary),
                enabled = !state.importing,
                modifier = Modifier.testTag("ai_import_text_model"),
                onClick = {
                    importCapability = AiModelCapability.TEXT_TOOLS
                    picker.launch(MODEL_MIME_TYPES)
                },
            )
            SettingsActionRow(
                title = stringResource(R.string.ai_download_text_model),
                enabled = !state.importing,
                modifier = Modifier.testTag("ai_download_text_model"),
                onClick = { confirmDownload = true },
            )
            state.importProgress?.let { progress ->
                SettingsDivider()
                Column(Modifier.fillMaxWidth().padding(16.dp).testTag("ai_import_progress")) {
                    progress.fraction?.let {
                        LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth())
                    } ?: LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Text(
                        text =
                            progress.totalBytes?.let {
                                stringResource(R.string.ai_import_progress_of, formatModelBytes(progress.bytesCopied), formatModelBytes(it))
                            } ?: stringResource(R.string.ai_import_progress_unknown, formatModelBytes(progress.bytesCopied)),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                    TextButton(colors = readableTextButtonColors(), onClick = onCancelSetup, modifier = Modifier.testTag("ai_setup_cancel")) {
                        Text(stringResource(R.string.action_cancel))
                    }
                }
            }
        }
        if (state.models.isEmpty()) {
            SettingsGroup {
                Text(
                    text = stringResource(R.string.ai_model_library_empty),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp).testTag("ai_model_library_empty"),
                )
            }
        } else {
            state.models.forEach { model ->
                key(model.record.id) {
                    AiModelCard(
                        modelState = model,
                        onUpdateTranscriptionSettings = onUpdateTranscriptionSettings,
                        onDelete = { pendingDelete = model.record.id },
                    )
                }
            }
        }
        SettingsGroup(title = stringResource(R.string.ai_text_preferences)) {
            SettingsNavigationRow(
                title = stringResource(R.string.ai_text_translation_language),
                value = effectiveTarget.name,
                modifier = Modifier.testTag("ai_translation_target"),
                onClick = { pickingTarget = true },
            )
            SettingsNavigationRow(
                title = stringResource(R.string.ai_text_custom_styles),
                value = state.customStyles.size.toString(),
                modifier = Modifier.testTag("ai_manage_styles"),
                onClick = { managingStyles = true },
            )
        }
        RecommendedModels()
    }

    if (pickingTarget) {
        AiTranslationTargetPicker(effectiveTarget, {
            onTranslationTarget(it)
            pickingTarget = false
        }, { pickingTarget = false })
    }
    if (managingStyles) AiCustomStylesSheet(state.customStyles, onUpsertCustomStyle, onDeleteCustomStyle, { managingStyles = false })

    if (confirmDownload) {
        AlertDialog(
            onDismissRequest = { confirmDownload = false },
            title = { Text(stringResource(R.string.ai_download_text_model)) },
            text = {
                Column {
                    Text(stringResource(R.string.ai_text_download_disclosure))
                    TextButton(colors = readableTextButtonColors(), onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, modelLicenseUrl.toUri())) }, modifier = Modifier.testTag("ai_text_model_license")) {
                        Text(stringResource(R.string.ai_text_model_license))
                    }
                }
            },
            confirmButton = {
                TextButton(colors = readableTextButtonColors(), onClick = {
                    confirmDownload = false
                    onDownloadTextModel()
                }, modifier = Modifier.testTag("ai_download_text_confirm")) {
                    Text(stringResource(R.string.ai_download_text_model))
                }
            },
            dismissButton = { TextButton(colors = readableTextButtonColors(), onClick = { confirmDownload = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }

    pendingDelete?.let { modelId ->
        val model = state.models.firstOrNull { it.record.id == modelId }?.record
        if (model != null) {
            AlertDialog(
                onDismissRequest = { pendingDelete = null },
                modifier = Modifier.semantics { testTagsAsResourceId = true }.testTag("ai_delete_dialog"),
                title = { Text(stringResource(R.string.ai_delete_model_title)) },
                text = { Text(stringResource(R.string.ai_delete_model_message, model.displayName)) },
                confirmButton = {
                    TextButton(
                        colors = readableTextButtonColors(),
                        onClick = {
                            pendingDelete = null
                            onDelete(modelId)
                        },
                        modifier = Modifier.testTag("ai_delete_confirm"),
                    ) { Text(stringResource(R.string.action_delete)) }
                },
                dismissButton = {
                    TextButton(colors = readableTextButtonColors(), onClick = { pendingDelete = null }, modifier = Modifier.testTag("ai_delete_cancel")) {
                        Text(stringResource(R.string.action_cancel))
                    }
                },
            )
        }
    }
}

@Composable
private fun AiModelCard(
    modelState: AiModelUiState,
    onUpdateTranscriptionSettings: (String, TranscriptionSettings) -> Unit,
    onDelete: () -> Unit,
) {
    val model = modelState.record
    var expanded by rememberSaveable(model.id) { mutableStateOf(false) }
    val locale = LocalLocale.current.platformLocale
    val imported =
        remember(model.importedAtEpochMillis, locale) {
            DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, locale).format(Date(model.importedAtEpochMillis))
        }
    SettingsGroup(title = model.displayName, modifier = Modifier.testTag("ai_model_${model.id}")) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(modelMetadataSummary(model), style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.ai_model_imported_at, imported), style = MaterialTheme.typography.bodyMedium, fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)
            SelectionContainer {
                Text(stringResource(R.string.ai_model_sha256, model.id), style = MaterialTheme.typography.bodySmall)
            }
            Text(detailedMetadata(model), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            CapabilityBadges(model)
            Text(
                text =
                    if (modelState.assignments.isEmpty()) {
                        stringResource(R.string.ai_model_not_assigned)
                    } else {
                        stringResource(
                            R.string.ai_model_assigned_to,
                            modelState.assignments
                                .map { feature ->
                                    stringResource(
                                        when (feature) {
                                            io.github.trevarj.motd.ai.AiFeature.TRANSCRIPTION -> R.string.ai_transcription
                                            io.github.trevarj.motd.ai.AiFeature.TEXT_TOOLS -> R.string.ai_text_tools
                                        },
                                    )
                                }.joinToString(),
                        )
                    },
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.testTag("ai_model_${model.id}_assignments"),
            )
        }
        modelState.settings?.let { settings ->
            SettingsDivider()
            SettingsNavigationRow(
                title = stringResource(R.string.ai_transcription_settings),
                summary = stringResource(R.string.ai_transcription_settings_summary, settings.language, settings.cpuThreads),
                value = if (expanded) stringResource(R.string.ai_hide) else stringResource(R.string.ai_show),
                modifier = Modifier.testTag("ai_model_${model.id}_transcription_advanced"),
                onClick = { expanded = !expanded },
            )
            ModelDetails(expanded, model.id, settings) {
                TranscriptionSettingsEditor(
                    model = model,
                    settings = settings,
                    tag = "ai_model_${model.id}_transcription",
                    onSave = { onUpdateTranscriptionSettings(model.id, it) },
                )
            }
        }
        SettingsDivider()
        SettingsActionRow(
            title = stringResource(R.string.ai_delete_model),
            summary = stringResource(R.string.ai_delete_model_summary),
            destructive = true,
            modifier = Modifier.testTag("ai_model_${model.id}_delete"),
            onClick = onDelete,
        )
    }
}

@Composable
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
private fun CapabilityBadges(model: AiModelRecord) {
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.testTag("ai_model_${model.id}_capabilities")) {
        model.capabilities.forEach { capability ->
            io.github.trevarj.motd.ui.components.MetadataPill(
                stringResource(
                    when (capability) {
                        AiModelCapability.TRANSCRIPTION -> R.string.ai_role_transcription
                        AiModelCapability.TEXT_TOOLS -> R.string.ai_text_tools
                    },
                ),
                modifier = Modifier.testTag("ai_model_${model.id}_capability_${capability.tag()}"),
            )
        }
    }
}

@Composable
private fun RecommendedModels() {
    val context = LocalContext.current
    SettingsGroup(title = stringResource(R.string.ai_recommended_transcription)) {
        ExternalModelLink(R.string.ai_link_whisper_cpp, R.string.ai_link_whisper_cpp_summary, R.string.ai_url_whisper_cpp_models, "ai_link_whisper_cpp") { context.startActivity(Intent(Intent.ACTION_VIEW, it.toUri())) }
        SettingsDivider()
        ExternalModelLink(R.string.ai_link_openai_whisper, R.string.ai_link_openai_whisper_summary, R.string.ai_url_openai_whisper, "ai_link_openai_whisper") { context.startActivity(Intent(Intent.ACTION_VIEW, it.toUri())) }
    }
    SettingsGroup(title = stringResource(R.string.ai_text_model_information)) {
        ExternalModelLink(R.string.ai_link_qwen, R.string.ai_link_qwen_summary, R.string.ai_url_qwen, "ai_link_qwen") { context.startActivity(Intent(Intent.ACTION_VIEW, it.toUri())) }
        SettingsDivider()
        ExternalModelLink(R.string.ai_link_qwen_gguf, R.string.ai_link_qwen_gguf_summary, R.string.ai_url_qwen_gguf, "ai_link_qwen_gguf") { context.startActivity(Intent(Intent.ACTION_VIEW, it.toUri())) }
    }
}

@Composable
private fun ExternalModelLink(
    @StringRes title: Int,
    @StringRes summary: Int,
    @StringRes url: Int,
    tag: String,
    open: (String) -> Unit,
) {
    val address = stringResource(url)
    SettingsNavigationRow(
        title = stringResource(title),
        summary = stringResource(summary),
        modifier = Modifier.testTag(tag),
        onClick = { open(address) },
    )
}

@Composable
private fun detailedMetadata(model: AiModelRecord): String {
    val parts = mutableListOf<String>()
    val audioSeconds = model.metadata.maximumAudioSeconds
    val cpuThreads = model.metadata.maximumCpuThreads
    if (audioSeconds != null) parts += pluralStringResource(R.plurals.ai_metadata_audio_seconds, audioSeconds, audioSeconds)
    if (cpuThreads != null) parts += stringResource(R.string.ai_metadata_cpu_threads, cpuThreads)
    val multilingual = model.metadata.isMultilingual
    if (multilingual != null) parts += stringResource(if (multilingual) R.string.ai_metadata_multilingual else R.string.ai_metadata_single_language)
    val contextTokens = model.metadata.maximumContextTokens
    if (contextTokens != null) parts += pluralStringResource(R.plurals.settings_ai_model_context_tokens, contextTokens, contextTokens)
    model.metadata.textTemplateId?.let { parts += it }
    return parts.joinToString(stringResource(R.string.settings_ai_model_metadata_separator))
}

private fun AiModelCapability.tag(): String = name.lowercase()
