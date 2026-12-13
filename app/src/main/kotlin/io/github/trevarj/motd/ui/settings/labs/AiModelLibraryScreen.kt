package io.github.trevarj.motd.ui.settings.labs

import android.content.Intent
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import io.github.trevarj.motd.ai.AiEnglishFastArtifact
import io.github.trevarj.motd.ai.AiFeature
import io.github.trevarj.motd.ai.AiModelArtifact
import io.github.trevarj.motd.ai.AiModelCapability
import io.github.trevarj.motd.ai.AiModelFormat
import io.github.trevarj.motd.ai.AiModelRecord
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

@Composable
internal fun AiSetupDialog(
    setup: AiSetup,
    state: AiLabsUiState,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    onUseAndEnable: (AiFeature, String) -> Unit,
) {
    val dialog = Modifier.semantics { testTagsAsResourceId = true }
    when (setup) {
        is AiSetup.Review -> {
            val voice = setup.feature == AiFeature.TRANSCRIPTION
            val download = setup.uri == null
            val action =
                when {
                    setup.englishFast -> "english_fast_download"
                    download -> "download"
                    else -> "import"
                }
            val tag = "${setup.feature.tag()}_$action"
            val title =
                when {
                    setup.englishFast -> R.string.ai_english_fast
                    download && voice -> R.string.ai_download_voice_model
                    download -> R.string.ai_download_text_model
                    voice -> R.string.ai_import_model
                    else -> R.string.ai_import_text_model
                }
            AlertDialog(
                onDismissRequest = onCancel,
                modifier = dialog.testTag("${tag}_dialog"),
                title = { Text(stringResource(title)) },
                text = { SetupDisclosure(setup) },
                confirmButton = {
                    TextButton(
                        colors = readableTextButtonColors(),
                        onClick = onConfirm,
                        enabled = setup.preview?.hasSpace == true,
                        modifier = Modifier.testTag("${tag}_confirm"),
                    ) { Text(stringResource(if (download) R.string.ai_download else R.string.ai_import)) }
                },
                dismissButton = {
                    TextButton(colors = readableTextButtonColors(), onClick = onCancel, modifier = Modifier.testTag("${tag}_cancel")) {
                        Text(stringResource(R.string.action_cancel))
                    }
                },
            )
        }

        is AiSetup.Installing -> {
            val progress = state.importProgress
            val fraction = progress?.fraction
            AlertDialog(
                onDismissRequest = onCancel,
                modifier = dialog.testTag("ai_import_progress"),
                title = {
                    val title =
                        when {
                            setup.englishFast -> R.string.ai_english_fast
                            setup.feature == AiFeature.TRANSCRIPTION -> R.string.ai_transcription
                            else -> R.string.ai_text_tools
                        }
                    Text(stringResource(title))
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (fraction == null || fraction >= 1f) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        } else {
                            LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
                        }
                        val copied = formatModelBytes(progress?.bytesCopied ?: 0L)
                        Text(
                            when {
                                fraction == 1f -> stringResource(R.string.ai_verifying_model)
                                progress?.totalBytes != null -> stringResource(R.string.ai_import_progress_of, copied, formatModelBytes(progress.totalBytes))
                                else -> stringResource(R.string.ai_import_progress_unknown, copied)
                            },
                        )
                    }
                },
                confirmButton = {
                    TextButton(colors = readableTextButtonColors(), onClick = onCancel, modifier = Modifier.testTag("ai_setup_cancel")) {
                        Text(stringResource(R.string.action_cancel))
                    }
                },
            )
        }

        is AiSetup.Installed -> {
            val canEnable = setup.model in state.feature(setup.feature).selectableModels
            AlertDialog(
                onDismissRequest = onCancel,
                modifier = dialog.testTag("ai_setup_installed"),
                title = { Text(stringResource(R.string.ai_model_imported)) },
                text = {
                    Text(stringResource(R.string.ai_installed_model, setup.model.displayName, stringResource(if (setup.feature == AiFeature.TRANSCRIPTION) R.string.ai_transcription else R.string.ai_text_tools)))
                },
                confirmButton = {
                    TextButton(
                        colors = readableTextButtonColors(),
                        onClick = { onUseAndEnable(setup.feature, setup.model.id) },
                        enabled = canEnable,
                        modifier = Modifier.testTag("ai_setup_use_and_enable"),
                    ) { Text(stringResource(R.string.ai_use_and_enable)) }
                },
                dismissButton = {
                    TextButton(colors = readableTextButtonColors(), onClick = onCancel, modifier = Modifier.testTag("ai_setup_not_now")) {
                        Text(stringResource(R.string.ai_not_now))
                    }
                },
            )
        }
    }
}

@Composable
private fun SetupDisclosure(setup: AiSetup.Review) {
    val preview = setup.preview
    if (preview == null) {
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        return
    }
    val voice = setup.feature == AiFeature.TRANSCRIPTION
    val download = setup.uri == null
    val context = LocalContext.current
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val size = preview.sizeBytes?.let { formatModelBytes(it) } ?: stringResource(R.string.ai_unknown_size)
        if (setup.englishFast) {
            val artifact = AiEnglishFastArtifact.Pinned
            Text(stringResource(R.string.ai_english_fast_summary))
            artifact.parts.forEach { part ->
                Text(
                    stringResource(R.string.ai_setup_file, part.fileName, stringResource(R.string.settings_ai_model_bytes, part.packedBytes)),
                    style = MaterialTheme.typography.titleSmall,
                )
            }
            Text(
                stringResource(
                    R.string.ai_english_fast_disclosure,
                    formatModelBytes(artifact.parts.sumOf { it.packedBytes.toLong() }),
                    size,
                    artifact.repository,
                ),
            )
        } else {
            Text(stringResource(R.string.ai_setup_file, preview.displayName, size), style = MaterialTheme.typography.titleSmall)
            if (download) {
                val source = if (voice) AiModelArtifact.WhisperBase else AiModelArtifact.Qwen
                Text(stringResource(R.string.ai_download_disclosure, source.repository))
            } else {
                Text(stringResource(R.string.ai_import_disclosure))
                if (!voice) Text(stringResource(R.string.ai_import_text_model_summary))
            }
        }
        if (!setup.englishFast && (download || !voice)) {
            val license = stringResource(if (voice) R.string.ai_whisper_license_url else R.string.ai_text_model_license_url)
            TextButton(
                colors = readableTextButtonColors(),
                onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, license.toUri())) },
                modifier = Modifier.testTag(if (voice) "ai_whisper_license" else "ai_text_model_license"),
            ) { Text(stringResource(if (voice) R.string.ai_whisper_license else R.string.ai_text_model_license)) }
        }
        val reserve = stringResource(R.string.settings_ai_model_mebibytes, preview.reserveBytes / (1024L * 1024L))
        Text(stringResource(R.string.ai_setup_space, formatModelBytes(preview.availableBytes), reserve))
        if (!preview.hasSpace) {
            PersistentStatusNotice(text = stringResource(R.string.ai_error_insufficient_space), error = true)
        }
    }
}

@Composable
fun AiModelLibraryScreen(
    onBack: () -> Unit = {},
    viewModel: AiLabsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    AiModelLibraryContent(
        state = state,
        onBack = onBack,
        onDelete = viewModel::deleteModel,
        onReviewEnglishFast = viewModel::reviewEnglishFastDownload,
        onConfirmSetup = viewModel::confirmSetup,
        onCancelSetup = viewModel::cancelSetup,
        onUseAndEnable = viewModel::useAndEnable,
        onDismissStatus = viewModel::dismissStatus,
    )
}

@Composable
internal fun AiModelLibraryContent(
    state: AiLabsUiState,
    onBack: () -> Unit,
    onDelete: (String) -> Unit,
    onReviewEnglishFast: () -> Unit,
    onConfirmSetup: () -> Unit,
    onCancelSetup: () -> Unit,
    onUseAndEnable: (AiFeature, String) -> Unit,
    onDismissStatus: () -> Unit = {},
) {
    var pendingDelete by rememberSaveable { mutableStateOf<String?>(null) }
    val scroll = rememberScrollState()
    LaunchedEffect(state.status) {
        if (state.status?.error == true) scroll.scrollTo(0)
    }
    SettingsScaffold(
        title = stringResource(R.string.ai_model_library),
        onBack = onBack,
        modifier = Modifier.testTag("screen_ai_model_library"),
        scrollState = scroll,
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
                        onDelete = { pendingDelete = model.record.id },
                    )
                }
            }
        }
        RecommendedModels(state.models.none { it.record.format == AiModelFormat.TINYASR_ENGLISH }, onReviewEnglishFast)
    }

    state.setup?.let { AiSetupDialog(it, state, onConfirmSetup, onCancelSetup, onUseAndEnable) }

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
    onDelete: () -> Unit,
) {
    val model = modelState.record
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
            if (model.format == AiModelFormat.TINYASR_ENGLISH) {
                Text(stringResource(R.string.ai_english_fast_summary), style = MaterialTheme.typography.bodySmall)
            }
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
                                            AiFeature.TRANSCRIPTION -> R.string.ai_transcription
                                            AiFeature.TEXT_TOOLS -> R.string.ai_text_tools
                                        },
                                    )
                                }.joinToString(),
                        )
                    },
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.testTag("ai_model_${model.id}_assignments"),
            )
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
private fun RecommendedModels(
    showEnglishFast: Boolean,
    onReviewEnglishFast: () -> Unit,
) {
    val context = LocalContext.current
    SettingsGroup(title = stringResource(R.string.ai_recommended_transcription)) {
        ExternalModelLink(R.string.ai_link_whisper_cpp, R.string.ai_link_whisper_cpp_summary, R.string.ai_url_whisper_cpp_models, "ai_link_whisper_cpp") { context.startActivity(Intent(Intent.ACTION_VIEW, it.toUri())) }
        SettingsDivider()
        ExternalModelLink(R.string.ai_link_openai_whisper, R.string.ai_link_openai_whisper_summary, R.string.ai_url_openai_whisper, "ai_link_openai_whisper") { context.startActivity(Intent(Intent.ACTION_VIEW, it.toUri())) }
        if (showEnglishFast) {
            SettingsDivider()
            EnglishFastDownloadRow("ai_library_english_fast_download", onReviewEnglishFast)
        }
    }
    SettingsGroup(title = stringResource(R.string.ai_text_model_information)) {
        ExternalModelLink(R.string.ai_link_qwen, R.string.ai_link_qwen_summary, R.string.ai_url_qwen, "ai_link_qwen") { context.startActivity(Intent(Intent.ACTION_VIEW, it.toUri())) }
        SettingsDivider()
        ExternalModelLink(R.string.ai_link_qwen_gguf, R.string.ai_link_qwen_gguf_summary, R.string.ai_url_qwen_gguf, "ai_link_qwen_gguf") { context.startActivity(Intent(Intent.ACTION_VIEW, it.toUri())) }
    }
}

@Composable
internal fun EnglishFastDownloadRow(
    tag: String,
    onClick: () -> Unit,
) {
    SettingsActionRow(
        title = stringResource(R.string.ai_english_fast),
        summary = stringResource(R.string.ai_english_fast_summary),
        modifier = Modifier.testTag(tag),
        onClick = onClick,
    )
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
