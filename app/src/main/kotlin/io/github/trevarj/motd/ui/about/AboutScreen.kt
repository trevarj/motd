package io.github.trevarj.motd.ui.about

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.PersistableBundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Gavel
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.trevarj.motd.BuildConfig
import io.github.trevarj.motd.R
import io.github.trevarj.motd.attachment.AttachmentBackend
import io.github.trevarj.motd.ui.components.MetadataPill
import io.github.trevarj.motd.ui.nav.SettingsTarget
import io.github.trevarj.motd.ui.settings.PersistentStatusNotice
import io.github.trevarj.motd.ui.settings.SettingsDivider
import io.github.trevarj.motd.ui.settings.SettingsGroup
import io.github.trevarj.motd.ui.settings.SettingsNavigationRow
import io.github.trevarj.motd.ui.settings.SettingsScaffold
import io.github.trevarj.motd.ui.settings.SwitchRow
import io.github.trevarj.motd.ui.settings.attachmentBackendLabel
import io.github.trevarj.motd.ui.theme.MotdTheme
import io.github.trevarj.motd.ui.theme.ceramicLogoColorMatrix
import io.github.trevarj.motd.ui.theme.readableForeground
import io.github.trevarj.motd.ui.theme.readableTextButtonColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import io.github.trevarj.motd.ui.components.EmojiText as Text
import io.github.trevarj.motd.ui.settings.SettingsTarget as SettingsTargetAnchor
import io.github.trevarj.motd.ui.theme.UiIcon as Icon

@Composable
internal fun AboutScreen(
    releaseUpdates: ReleaseUpdateViewModel,
    onBack: () -> Unit = {},
    target: SettingsTarget? = null,
    onOpenCommunity: () -> Unit = {},
    viewModel: AboutViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val state by viewModel.state.collectAsStateWithLifecycle()
    val update by releaseUpdates.state.collectAsStateWithLifecycle()
    val play = releaseUpdates.play
    val updateLauncher =
        play?.let {
            rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult(), it::onResult)
        }
    val createDiagnosticDocument =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
            uri?.let(viewModel::export)
        }
    AboutContent(
        state = state,
        target = target,
        onBack = onBack,
        onOpenCommunity = onOpenCommunity,
        onDiagnosticLoggingChanged = viewModel::setDiagnosticLoggingEnabled,
        onExportDiagnostics = { createDiagnosticDocument.launch("motd-diagnostics-${System.currentTimeMillis()}.txt") },
        onPrepareDiagnosticUpload = viewModel::prepareDiagnosticUpload,
        onConfirmDiagnosticUpload = viewModel::confirmDiagnosticUpload,
        onCancelDiagnosticUpload = viewModel::cancelDiagnosticUpload,
        update = update,
        onCheckForUpdates = releaseUpdates::checkForUpdates,
        onDownloadUpdate = { play?.download(requireNotNull(updateLauncher)) },
        onInstallUpdate = { play?.install() },
        onViewRelease = { version ->
            context.startActivity(Intent(Intent.ACTION_VIEW, "https://github.com/trevarj/motd/releases/tag/v$version".toUri()))
        },
    )
}

@Composable
internal fun AboutContent(
    state: AboutDiagnosticsUiState,
    target: SettingsTarget? = null,
    onBack: () -> Unit,
    onDiagnosticLoggingChanged: (Boolean) -> Unit,
    onExportDiagnostics: () -> Unit,
    onOpenCommunity: () -> Unit = {},
    onPrepareDiagnosticUpload: () -> Unit = {},
    onConfirmDiagnosticUpload: (Long?) -> Unit = {},
    onCancelDiagnosticUpload: () -> Unit = {},
    update: ReleaseUpdateUiState = if (BuildConfig.MOTD_PLAY) PlayUpdate.Checking else GitHubUpdate(),
    onCheckForUpdates: () -> Unit = {},
    onDownloadUpdate: () -> Unit = {},
    onInstallUpdate: () -> Unit = {},
    onViewRelease: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val buildLabel = remember(context) { aboutBuildLabel(appVersion(context), BuildConfig.MOTD_SOURCE_COMMIT) }
    val licenseUrl = stringResource(R.string.about_license_url)
    val githubUrl = stringResource(R.string.settings_github_url)
    var showEmojiNotices by rememberSaveable { mutableStateOf(false) }
    val upload = state.upload
    val uploadBusy = upload == DiagnosticUploadState.Preparing || upload == DiagnosticUploadState.Uploading
    val diagnosticsBusy = state.exporting || uploadBusy || upload is DiagnosticUploadState.Review
    SettingsScaffold(
        title = stringResource(R.string.about_title),
        onBack = onBack,
        modifier = Modifier.testTag("screen_about"),
    ) {
        SettingsGroup {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Image(
                        painter = painterResource(R.drawable.motd_logo_mark),
                        contentDescription = null,
                        colorFilter =
                            ColorFilter.colorMatrix(
                                ColorMatrix(ceramicLogoColorMatrix(MaterialTheme.colorScheme.onSurface.toArgb())),
                            ),
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.size(34.dp),
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        SelectionContainer { MetadataPill(buildLabel) }
                    }
                }
                AboutDetail(stringResource(R.string.about_blurb))
            }
            SettingsDivider(afterLeadingIcon = true)
            when (update) {
                is GitHubUpdate -> AboutReleaseRow(update, onCheckForUpdates, onViewRelease)
                is PlayUpdate -> AboutPlayUpdateRow(update, onCheckForUpdates, onDownloadUpdate, onInstallUpdate)
            }
        }
        SettingsGroup(title = stringResource(R.string.about_support_section)) {
            SettingsNavigationRow(
                title = stringResource(R.string.community_title),
                icon = Icons.Outlined.Forum,
                summary = stringResource(R.string.community_channel),
                modifier = Modifier.testTag("about_community"),
                onClick = onOpenCommunity,
            )
            SettingsDivider(afterLeadingIcon = true)
            SettingsTargetAnchor(
                if (target == SettingsTarget.ABOUT) SettingsTarget.DIAGNOSTICS.name else target?.name,
                SettingsTarget.DIAGNOSTICS.name,
            ) { targetModifier ->
                Column(targetModifier.fillMaxWidth()) {
                    SwitchRow(
                        title = stringResource(R.string.about_diagnostic_logging),
                        subtitle = stringResource(R.string.about_diagnostic_logging_summary),
                        checked = state.enabled,
                        onCheckedChange = onDiagnosticLoggingChanged,
                        switchTag = "about_diagnostic_logging_switch",
                        icon = Icons.Outlined.Info,
                    )
                    SettingsDivider(afterLeadingIcon = true)
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = onExportDiagnostics,
                            enabled = !diagnosticsBusy,
                            modifier = Modifier.testTag("about_export_diagnostics"),
                        ) {
                            Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.about_export_diagnostics))
                        }
                        AboutDetail(stringResource(R.string.about_export_diagnostics_summary))
                        if (state.exporting) {
                            LinearProgressIndicator(Modifier.fillMaxWidth().testTag("about_export_diagnostics_progress"))
                        }
                        state.exportResult?.let { result ->
                            PersistentStatusNotice(
                                text =
                                    stringResource(
                                        if (result == ExportResult.SUCCESS) {
                                            R.string.about_export_diagnostics_success
                                        } else {
                                            R.string.about_export_diagnostics_failure
                                        },
                                    ),
                                error = result == ExportResult.FAILURE,
                            )
                        }
                        OutlinedButton(
                            onClick = onPrepareDiagnosticUpload,
                            enabled = !diagnosticsBusy,
                            modifier = Modifier.testTag("about_upload_diagnostics"),
                        ) {
                            Text(stringResource(R.string.about_upload_diagnostics))
                        }
                        DiagnosticUploadStatus(upload, onCancelDiagnosticUpload)
                    }
                }
            }
        }
        SettingsGroup(title = stringResource(R.string.about_project_section)) {
            SettingsTargetAnchor(target?.name, SettingsTarget.PROJECT.name) { targetModifier ->
                AboutExternalLink(
                    title = stringResource(R.string.settings_github),
                    summary = githubUrl,
                    icon = Icons.Filled.Code,
                    modifier = targetModifier.testTag("about_github"),
                    onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, githubUrl.toUri())) },
                )
            }
            SettingsDivider(afterLeadingIcon = true)
            SettingsTargetAnchor(target?.name, SettingsTarget.LICENSE.name) { targetModifier ->
                AboutExternalLink(
                    title = stringResource(R.string.about_license),
                    summary = stringResource(R.string.about_license_gpl),
                    icon = Icons.Filled.Gavel,
                    modifier = targetModifier.testTag("about_license"),
                    onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, licenseUrl.toUri())) },
                )
            }
            SettingsDivider(afterLeadingIcon = true)
            AboutExternalLink(
                title = stringResource(R.string.about_privacy_policy),
                summary = "trevs.site",
                icon = Icons.Outlined.Info,
                modifier = Modifier.testTag("about_privacy_policy"),
                onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, "https://trevs.site/motd/privacy.html".toUri())) },
            )
            SettingsDivider(afterLeadingIcon = true)
            SettingsNavigationRow(
                title = stringResource(R.string.about_emoji_notices),
                icon = Icons.Outlined.Description,
                summary = stringResource(R.string.about_emoji_notices_summary),
                modifier = Modifier.testTag("about_emoji_notices"),
                onClick = { showEmojiNotices = true },
            )
            SettingsDivider()
            AboutDetail(
                stringResource(R.string.about_legal_notice),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            )
        }
        SettingsGroup(title = stringResource(R.string.about_donations_section)) {
            AboutDetail(
                stringResource(R.string.about_donations_summary),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            )
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DonationButton(
                    R.drawable.ic_donation_bitcoin,
                    stringResource(R.string.about_donation_bitcoin),
                    stringResource(R.string.about_donation_bitcoin_address),
                    stringResource(R.string.about_donation_copy_address, stringResource(R.string.about_donation_bitcoin)),
                    "about_donate_bitcoin",
                    Modifier.weight(1f),
                )
                DonationButton(
                    R.drawable.ic_donation_ethereum,
                    stringResource(R.string.about_donation_ethereum),
                    stringResource(R.string.about_donation_ethereum_address),
                    stringResource(R.string.about_donation_copy_address, stringResource(R.string.about_donation_ethereum)),
                    "about_donate_ethereum",
                    Modifier.weight(1f),
                )
            }
            Row(
                Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DonationButton(
                    R.drawable.ic_donation_monero,
                    stringResource(R.string.about_donation_monero),
                    stringResource(R.string.about_donation_monero_address),
                    stringResource(R.string.about_donation_copy_address, stringResource(R.string.about_donation_monero)),
                    "about_donate_monero",
                    Modifier.weight(1f),
                )
                DonationButton(
                    R.drawable.ic_donation_paypal,
                    stringResource(R.string.about_donation_paypal),
                    stringResource(R.string.about_donation_paypal_url),
                    stringResource(R.string.about_donation_open_paypal),
                    "about_donate_paypal",
                    Modifier.weight(1f),
                    openUrl = true,
                )
            }
        }
    }
    if (showEmojiNotices) {
        EmojiNoticesDialog(onDismiss = { showEmojiNotices = false })
    }
    if (upload is DiagnosticUploadState.Review) {
        DiagnosticUploadReviewDialog(upload, onConfirmDiagnosticUpload, onCancelDiagnosticUpload)
    }
}

@Composable
private fun AboutReleaseRow(
    update: GitHubUpdate,
    onCheck: () -> Unit,
    onViewRelease: (String) -> Unit,
) {
    val version = update.availableVersion
    val status =
        when {
            update.checking -> R.string.about_update_checking
            update.failed -> R.string.about_update_failed
            version != null -> null
            update.hasChecked -> R.string.about_update_current
            else -> R.string.about_update_check_summary
        }
    val scheme = MaterialTheme.colorScheme
    ListItem(
        headlineContent = {
            Text(
                stringResource(if (version == null) R.string.about_update_check else R.string.about_update_available),
                fontWeight = FontWeight.Medium,
            )
        },
        supportingContent = {
            Column {
                version?.let { AboutDetail(it) }
                status?.let {
                    AboutDetail(stringResource(it), Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                }
                if (version != null) {
                    TextButton(
                        onClick = { onViewRelease(version) },
                        colors = readableTextButtonColors(),
                        contentPadding = PaddingValues(horizontal = 0.dp),
                        modifier = Modifier.testTag("about_update_view_release"),
                    ) { Text(stringResource(R.string.about_update_view_release)) }
                }
            }
        },
        leadingContent = {
            Icon(
                if (version == null) Icons.Outlined.Refresh else Icons.Outlined.ArrowUpward,
                contentDescription = null,
                tint = scheme.readableForeground(scheme.primary, minimumContrast = 3.0),
            )
        },
        trailingContent =
            when {
                update.checking -> {
                    {
                        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        }
                    }
                }

                version != null -> {
                    {
                        IconButton(onClick = onCheck, modifier = Modifier.testTag("about_update_refresh")) {
                            Icon(Icons.Outlined.Refresh, stringResource(R.string.about_update_check))
                        }
                    }
                }

                else -> {
                    null
                }
            },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier =
            if (version == null) {
                Modifier.testTag("about_update_check").clickable(enabled = !update.checking, role = Role.Button, onClick = onCheck)
            } else {
                Modifier.testTag("about_update_result")
            },
    )
}

@Composable
private fun AboutPlayUpdateRow(
    update: PlayUpdate,
    onCheck: () -> Unit,
    onDownload: () -> Unit,
    onInstall: () -> Unit,
) {
    val title = update.title
    val summary =
        when (update) {
            PlayUpdate.Checking -> R.string.about_update_checking
            PlayUpdate.Current -> R.string.about_update_current
            PlayUpdate.Unavailable -> R.string.about_update_play_unavailable
            PlayUpdate.CheckFailed -> R.string.about_update_failed
            is PlayUpdate.Interrupted -> update.message
            is PlayUpdate.Available -> update.previousAttempt?.message ?: R.string.about_update_play_summary
            is PlayUpdate.Downloading -> R.string.about_update_play_summary
            PlayUpdate.Ready, PlayUpdate.Installing -> null
        }
    val scheme = MaterialTheme.colorScheme
    ListItem(
        headlineContent = {
            Text(
                stringResource(title ?: R.string.about_update_check),
                fontWeight = FontWeight.Medium,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        },
        supportingContent = {
            Column {
                summary?.let { AboutDetail(stringResource(it), Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
                when (update) {
                    is PlayUpdate.Available, PlayUpdate.Ready -> {
                        val ready = update == PlayUpdate.Ready
                        TextButton(
                            onClick = if (ready) onInstall else onDownload,
                            colors = readableTextButtonColors(),
                            contentPadding = PaddingValues(horizontal = 0.dp),
                            modifier = Modifier.testTag(if (ready) "about_update_play_restart" else "about_update_play_download"),
                        ) {
                            Text(stringResource(if (ready) R.string.about_update_play_restart else R.string.about_update_play_download))
                        }
                    }

                    is PlayUpdate.Downloading -> {
                        val modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp).testTag("about_update_play_progress")
                        val fraction = update.progress
                        if (fraction == null) {
                            LinearProgressIndicator(modifier)
                        } else {
                            LinearProgressIndicator(progress = { fraction }, modifier = modifier)
                        }
                    }

                    PlayUpdate.Checking, PlayUpdate.Installing -> {
                        LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp))
                    }

                    else -> {}
                }
            }
        },
        leadingContent = {
            Icon(
                if (title == null) Icons.Outlined.Refresh else Icons.Outlined.ArrowUpward,
                contentDescription = null,
                tint = scheme.readableForeground(scheme.primary, minimumContrast = 3.0),
            )
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier =
            if (title == null) {
                Modifier.testTag("about_update_check").clickable(enabled = update.canCheck, role = Role.Button, onClick = onCheck)
            } else {
                Modifier.testTag("about_update_result")
            },
    )
}

@Composable
private fun DiagnosticUploadStatus(
    upload: DiagnosticUploadState,
    onCancel: () -> Unit,
) {
    when (upload) {
        DiagnosticUploadState.Idle, is DiagnosticUploadState.Review -> {
            Unit
        }

        DiagnosticUploadState.Preparing, DiagnosticUploadState.Uploading -> {
            if (upload == DiagnosticUploadState.Uploading) {
                AboutDetail(stringResource(R.string.upload_uploading))
            }
            LinearProgressIndicator(Modifier.fillMaxWidth().testTag("about_upload_diagnostics_progress"))
            TextButton(
                onClick = onCancel,
                colors = readableTextButtonColors(),
                modifier = Modifier.testTag("about_upload_diagnostics_cancel"),
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        }

        is DiagnosticUploadState.Uploaded -> {
            val context = LocalContext.current
            val clipLabel = stringResource(R.string.about_upload_diagnostics)
            PersistentStatusNotice(text = stringResource(R.string.about_upload_diagnostics_success))
            TextButton(
                onClick = {
                    val clip = ClipData.newPlainText(clipLabel, upload.url)
                    clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
                    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(clip)
                },
                colors = readableTextButtonColors(),
                modifier = Modifier.testTag("about_upload_diagnostics_copy"),
            ) {
                Text(stringResource(R.string.upload_copy_link))
            }
        }

        DiagnosticUploadState.Failed -> {
            PersistentStatusNotice(text = stringResource(R.string.about_upload_diagnostics_failure), error = true)
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun DiagnosticUploadReviewDialog(
    review: DiagnosticUploadState.Review,
    onConfirm: (Long?) -> Unit,
    onCancel: () -> Unit,
) {
    val isSoju = review.backend == AttachmentBackend.SOJU_FILEHOST
    val available = review.available && (!isSoju || review.sojuNetworks.isNotEmpty())
    var selectedNetworkId by remember(review) { mutableStateOf<Long?>(null) }
    AlertDialog(
        onDismissRequest = onCancel,
        modifier = Modifier.semantics { testTagsAsResourceId = true }.testTag("about_upload_diagnostics_dialog"),
        title = { Text(stringResource(R.string.about_upload_diagnostics)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(attachmentBackendLabel(review.backend), fontWeight = FontWeight.Medium)
                if (available) {
                    if (!isSoju) review.authority?.let { Text(it) }
                    Text(stringResource(R.string.about_upload_diagnostics_consent))
                    if (review.backend == AttachmentBackend.TERMBIN) {
                        Text(stringResource(R.string.settings_upload_termbin_warning))
                    }
                    if (isSoju) {
                        Column(Modifier.selectableGroup()) {
                            review.sojuNetworks.forEach { network ->
                                val selected = selectedNetworkId == network.id
                                Row(
                                    modifier =
                                        Modifier
                                            .fillMaxWidth()
                                            .testTag("about_upload_diagnostics_network_${network.id}")
                                            .selectable(
                                                selected = selected,
                                                role = Role.RadioButton,
                                                onClick = { selectedNetworkId = network.id },
                                            ).padding(vertical = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    RadioButton(selected = selected, onClick = null)
                                    Column {
                                        Text(network.label)
                                        AboutDetail(network.authority)
                                    }
                                }
                            }
                        }
                    }
                } else {
                    Text(
                        stringResource(
                            when (review.backend) {
                                AttachmentBackend.SOJU_FILEHOST -> R.string.about_upload_diagnostics_soju_unavailable
                                AttachmentBackend.CUSTOM_0X0 -> R.string.upload_custom_unavailable
                                else -> R.string.about_upload_diagnostics_failure
                            },
                        ),
                    )
                }
            }
        },
        confirmButton = {
            if (available) {
                TextButton(
                    onClick = { onConfirm(selectedNetworkId) },
                    enabled = !isSoju || selectedNetworkId != null,
                    colors = readableTextButtonColors(),
                    modifier = Modifier.testTag("about_upload_diagnostics_confirm"),
                ) {
                    Text(stringResource(R.string.upload_action))
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onCancel,
                colors = readableTextButtonColors(),
                modifier = Modifier.testTag("about_upload_diagnostics_cancel"),
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

@Composable
private fun AboutDetail(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text,
        modifier = modifier,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun AboutExternalLink(
    title: String,
    summary: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    ListItem(
        headlineContent = { Text(title, fontWeight = FontWeight.Medium) },
        supportingContent = { AboutDetail(summary) },
        leadingContent = {
            val scheme = MaterialTheme.colorScheme
            Icon(icon, contentDescription = null, tint = scheme.readableForeground(scheme.primary, minimumContrast = 3.0))
        },
        trailingContent = { Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick),
    )
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun EmojiNoticesDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val errorText = stringResource(R.string.about_emoji_notices_error)
    val notices by produceState<String?>(initialValue = null, context) {
        value =
            withContext(Dispatchers.IO) {
                try {
                    context.assets
                        .open("emoji/attribution.txt")
                        .bufferedReader()
                        .use { it.readText() }
                } catch (_: IOException) {
                    errorText
                }
            }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.semantics { testTagsAsResourceId = true }.testTag("about_emoji_notices_dialog"),
        title = { Text(stringResource(R.string.about_emoji_notices)) },
        text = {
            SelectionContainer {
                Text(
                    notices ?: stringResource(R.string.about_emoji_notices_loading),
                    modifier = Modifier.verticalScroll(rememberScrollState()).testTag("about_emoji_notices_text"),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
        confirmButton = {
            TextButton(colors = readableTextButtonColors(), onClick = onDismiss, modifier = Modifier.testTag("about_emoji_notices_dismiss")) {
                Text(stringResource(R.string.action_dismiss))
            }
        },
    )
}

@Composable
private fun DonationButton(
    @DrawableRes icon: Int,
    label: String,
    value: String,
    contentDescription: String,
    tag: String,
    modifier: Modifier,
    openUrl: Boolean = false,
) {
    val context = LocalContext.current
    OutlinedButton(
        onClick = {
            if (openUrl) {
                context.startActivity(Intent(Intent.ACTION_VIEW, value.toUri()))
            } else {
                context
                    .getSystemService(ClipboardManager::class.java)
                    ?.setPrimaryClip(ClipData.newPlainText(label, value))
            }
        },
        modifier = modifier.semantics { this.contentDescription = contentDescription }.testTag(tag),
        contentPadding = PaddingValues(horizontal = 8.dp),
    ) {
        Image(painterResource(icon), contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(4.dp))
        Text(label, style = MaterialTheme.typography.bodySmall)
    }
}

internal fun appVersion(context: android.content.Context): String = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "?" }.getOrDefault("?")

internal fun aboutBuildLabel(
    version: String,
    sourceCommit: String,
): String = "$version ($sourceCommit)"

@androidx.compose.ui.tooling.preview.Preview
@Composable
private fun AboutScreenPreview() {
    MotdTheme {
        AboutContent(AboutDiagnosticsUiState(), onBack = {}, onDiagnosticLoggingChanged = {}, onExportDiagnostics = {})
    }
}
