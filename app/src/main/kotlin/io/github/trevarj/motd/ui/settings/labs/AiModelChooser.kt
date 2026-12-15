package io.github.trevarj.motd.ui.settings.labs

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.trevarj.motd.R
import io.github.trevarj.motd.ai.AiEnglishFastArtifact
import io.github.trevarj.motd.ai.AiFeature
import io.github.trevarj.motd.ai.AiModelArtifact
import io.github.trevarj.motd.ai.AiModelFormat
import io.github.trevarj.motd.ai.AiModelRecord
import io.github.trevarj.motd.ai.TranscriptionSettings
import io.github.trevarj.motd.ai.WhisperCatalogModel
import io.github.trevarj.motd.ai.WhisperCatalogState
import io.github.trevarj.motd.ai.WhisperFit
import io.github.trevarj.motd.ui.settings.RadioRow
import io.github.trevarj.motd.ui.settings.SettingsActionRow
import io.github.trevarj.motd.ui.settings.SettingsDivider
import io.github.trevarj.motd.ui.settings.SettingsGroup
import io.github.trevarj.motd.ui.settings.SettingsNavigationRow
import io.github.trevarj.motd.ui.theme.readableForeground
import io.github.trevarj.motd.ui.components.EffectModalBottomSheet as ModalBottomSheet
import io.github.trevarj.motd.ui.components.EmojiText as Text
import io.github.trevarj.motd.ui.theme.UiIcon as Icon

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AiModelChooser(
    state: AiLabsUiState,
    feature: AiFeature,
    onAssignModel: (AiFeature, String, Boolean) -> Unit,
    onDownload: () -> Unit,
    onDownloadEnglishFast: () -> Unit,
    onLoadWhisperCatalog: (Boolean) -> Unit,
    onReviewWhisper: (WhisperCatalogModel) -> Unit,
    onImport: () -> Unit,
    onUpdateTranscriptionSettings: (String, TranscriptionSettings) -> Unit,
    onDismiss: () -> Unit,
) {
    val tag = feature.tag()
    val tool = state.feature(feature)
    val installed = tool.compatibleModels
    var candidateId by rememberSaveable {
        val preferred = if (feature == AiFeature.DICTATION) installed.firstOrNull { it.format == AiModelFormat.TINYASR_ENGLISH } else null
        mutableStateOf((tool.assignedModel ?: preferred ?: installed.singleOrNull())?.id)
    }
    val selected = installed.firstOrNull { it.id == candidateId }
    val whisper = feature == AiFeature.TRANSCRIPTION && installed.none { it.id == AiModelArtifact.WhisperBase.sha256 }
    val tiny = feature != AiFeature.TEXT_TOOLS && installed.none { it.format == AiModelFormat.TINYASR_ENGLISH }
    val nemotron = feature == AiFeature.DICTATION && installed.none { it.format == AiModelFormat.NEMOTRON_GGUF }
    val qwen = feature == AiFeature.TEXT_TOOLS && installed.isEmpty()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("${tag}_model_sheet"),
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.ai_setup_file, feature.title(), stringResource(R.string.ai_choose_active_model)), style = MaterialTheme.typography.titleMedium)
            if (installed.isNotEmpty()) {
                SettingsGroup(title = stringResource(R.string.palette_catalog_installed), modifier = Modifier.testTag("${tag}_installed")) {
                    Column(Modifier.selectableGroup()) {
                        installed.forEach { model ->
                            val item = state.models.first { it.record.id == model.id }
                            RadioRow(
                                label = model.modelName(),
                                subtitle = item.chooserSummary(tool),
                                selected = model == selected,
                                enabled = true,
                                onClick = { candidateId = model.id },
                                modifier = Modifier.testTag("${tag}_model_option_${model.id}"),
                            )
                        }
                    }
                    if (selected != null) {
                        if (selected !in tool.selectableModels) {
                            val item = state.models.first { it.record.id == selected.id }
                            item.settings?.let { settings ->
                                VoicePreferences(feature, selected, settings, item.assignments.any { it != feature }) {
                                    onUpdateTranscriptionSettings(selected.id, it)
                                }
                            }
                        } else {
                            if (tool.replacesTranscriptModel(selected)) TranscriptWarning()
                            if (selected != tool.assignedModel) {
                                SettingsActionRow(
                                    title = stringResource(if (tool.enabled) R.string.ai_switch_model else R.string.ai_use_model),
                                    modifier = Modifier.testTag("${tag}_model_confirm"),
                                    onClick = {
                                        onDismiss()
                                        onAssignModel(feature, selected.id, false)
                                    },
                                )
                            }
                            if (!tool.enabled) {
                                SettingsActionRow(
                                    title = stringResource(R.string.ai_use_and_enable),
                                    modifier = Modifier.testTag("${tag}_use_and_enable"),
                                    onClick = {
                                        onDismiss()
                                        onAssignModel(feature, selected.id, true)
                                    },
                                )
                            }
                        }
                    }
                }
            }
            if (whisper || tiny || nemotron || qwen) {
                SettingsGroup(title = stringResource(R.string.ai_available), modifier = Modifier.testTag("${tag}_available")) {
                    if (whisper || qwen) {
                        val artifact = if (whisper) AiModelArtifact.WhisperBase else AiModelArtifact.Qwen
                        DownloadRow(
                            name = stringResource(if (whisper) R.string.ai_whisper_base else R.string.ai_qwen),
                            role = stringResource(if (whisper) R.string.ai_metadata_multilingual else R.string.ai_text_tools),
                            sizeBytes = artifact.sizeBytes,
                            tag = if (whisper) "ai_recommended_transcription_download" else "ai_download_text_model",
                        ) {
                            onDismiss()
                            onDownload()
                        }
                    }
                    if (whisper && tiny) SettingsDivider()
                    if (tiny) {
                        EnglishFastDownloadRow("${tag}_english_fast_download") {
                            onDismiss()
                            onDownloadEnglishFast()
                        }
                    }
                    if (nemotron) {
                        if (tiny) SettingsDivider()
                        DownloadRow(
                            name = stringResource(R.string.ai_nemotron),
                            role = stringResource(R.string.ai_nemotron_summary),
                            sizeBytes = AiModelArtifact.Nemotron.sizeBytes,
                            tag = "${tag}_nemotron_download",
                        ) {
                            onDismiss()
                            onDownload()
                        }
                    }
                }
            }
            if (feature == AiFeature.TRANSCRIPTION) {
                LaunchedEffect(Unit) { onLoadWhisperCatalog(false) }
                state.whisperCatalog?.let { catalog ->
                    WhisperCatalogRows(catalog, installed, onRefresh = { onLoadWhisperCatalog(true) }) {
                        onDismiss()
                        onReviewWhisper(it)
                    }
                }
            }
            if (feature == AiFeature.TRANSCRIPTION || qwen) {
                SettingsNavigationRow(
                    title = stringResource(if (qwen) R.string.ai_import_text_model else R.string.ai_import_model),
                    summary = stringResource(if (qwen) R.string.ai_import_text_model_summary else R.string.ai_import_model_summary),
                    modifier = Modifier.testTag(if (qwen) "ai_import_text_model" else "ai_import_model"),
                    onClick = {
                        onDismiss()
                        onImport()
                    },
                )
            }
            SettingsActionRow(title = stringResource(R.string.action_cancel), modifier = Modifier.testTag("${tag}_model_cancel"), onClick = onDismiss)
        }
    }
}

@Composable
private fun WhisperCatalogRows(
    catalog: WhisperCatalogState,
    installed: List<AiModelRecord>,
    onRefresh: () -> Unit,
    onDownload: (WhisperCatalogModel) -> Unit,
) {
    SettingsGroup(title = stringResource(R.string.ai_link_openai_whisper), modifier = Modifier.testTag("ai_whisper_catalog")) {
        catalog.models.forEach { model ->
            if (installed.none { it.id == model.sha256 }) {
                DownloadRow(
                    name = model.displayName,
                    role = stringResource(R.string.ai_metadata_multilingual),
                    sizeBytes = model.bytes,
                    tag = "ai_whisper_download_${model.file}",
                    fit = catalog.device.fit(model),
                ) { onDownload(model) }
                SettingsDivider()
            }
        }
        SettingsActionRow(
            title = stringResource(R.string.action_refresh),
            summary = stringResource(R.string.ai_catalog_disclosure),
            enabled = catalog.refresh != WhisperCatalogState.Refresh.REFRESHING,
            modifier = Modifier.testTag("ai_whisper_refresh"),
            onClick = onRefresh,
        )
        when (catalog.refresh) {
            WhisperCatalogState.Refresh.OFFLINE -> {
                Unit
            }

            WhisperCatalogState.Refresh.REFRESHING -> {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }

            WhisperCatalogState.Refresh.VERIFIED,
            WhisperCatalogState.Refresh.FAILED,
            -> {
                val verified = catalog.refresh == WhisperCatalogState.Refresh.VERIFIED
                Text(
                    text = stringResource(if (verified) R.string.ai_catalog_verified else R.string.ai_catalog_failed),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp).testTag("ai_whisper_refresh_status"),
                )
            }
        }
    }
}

@Composable
internal fun EnglishFastDownloadRow(
    tag: String,
    onClick: () -> Unit,
) {
    DownloadRow(
        name = stringResource(R.string.ai_english_fast),
        role = stringResource(R.string.ai_english_only),
        sizeBytes = AiEnglishFastArtifact.Pinned.parts.sumOf { it.packedBytes },
        tag = tag,
        onClick = onClick,
    )
}

@Composable
private fun DownloadRow(
    name: String,
    role: String,
    sizeBytes: Long,
    tag: String,
    fit: WhisperFit = WhisperFit.READY,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    ListItem(
        headlineContent = { Text(name) },
        supportingContent = {
            val note =
                when (fit) {
                    WhisperFit.READY -> null
                    WhisperFit.MAY_BE_SLOW -> R.string.ai_catalog_slow
                    WhisperFit.UNSUPPORTED_ABI -> R.string.ai_error_unsupported_architecture
                    WhisperFit.LOW_MEMORY -> R.string.ai_error_native_out_of_memory
                    WhisperFit.LOW_STORAGE -> R.string.ai_error_insufficient_space
                }
            Column {
                Text(stringResource(R.string.ai_setup_file, role, formatModelBytes(sizeBytes)), style = MaterialTheme.typography.bodySmall)
                if (note != null) Text(stringResource(note), style = MaterialTheme.typography.bodySmall)
            }
        },
        trailingContent = {
            if (fit.available) {
                val ink = scheme.readableForeground(scheme.primary)
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Filled.Download, null, tint = ink)
                    Text(stringResource(R.string.ai_download), style = MaterialTheme.typography.labelSmall, color = ink)
                }
            }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.testTag(tag).clickable(enabled = fit.available, role = Role.Button, onClickLabel = stringResource(R.string.ai_download), onClick = onClick),
    )
}

@Composable
internal fun AiModelRecord.modelName(): String =
    when {
        format == AiModelFormat.TINYASR_ENGLISH -> stringResource(R.string.ai_english_fast)
        format == AiModelFormat.NEMOTRON_GGUF -> stringResource(R.string.ai_nemotron)
        format == AiModelFormat.QWEN35_GGUF -> stringResource(R.string.ai_qwen)
        id == AiModelArtifact.WhisperBase.sha256 -> stringResource(R.string.ai_whisper_base)
        else -> displayName
    }

@Composable
private fun AiModelUiState.chooserSummary(tool: AiFeatureUiState): String {
    val role =
        when {
            record.format == AiModelFormat.QWEN35_GGUF -> R.string.ai_text_tools
            record.format == AiModelFormat.NEMOTRON_GGUF -> R.string.ai_nemotron_summary
            record.metadata.isMultilingual == false -> R.string.ai_english_only
            else -> R.string.ai_metadata_multilingual
        }
    var summary = stringResource(R.string.ai_setup_file, stringResource(role), formatModelBytes(record.sizeBytes))
    if (record !in tool.selectableModels) {
        summary = stringResource(R.string.ai_setup_file, summary, stringResource(R.string.ai_review_settings))
    } else if (tool.enabled && tool.assignedModel == record) {
        summary = stringResource(R.string.ai_setup_file, summary, stringResource(R.string.ai_in_use))
    }
    val owners = if (tool.enabled) assignments - tool.feature else assignments
    if (owners.isNotEmpty()) summary = stringResource(R.string.ai_setup_file, summary, owners.assignmentText())
    return summary
}

@Composable
internal fun Set<AiFeature>.assignmentText(): String = stringResource(R.string.ai_model_assigned_to, map { it.title() }.joinToString())

internal fun AiFeatureUiState.replacesTranscriptModel(model: AiModelRecord): Boolean = feature == AiFeature.TRANSCRIPTION && assignedModel != null && assignedModel.id != model.id

@Composable
internal fun TranscriptWarning() {
    Text(
        stringResource(R.string.ai_transcript_warning),
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.padding(16.dp).testTag("ai_transcript_warning"),
    )
}
