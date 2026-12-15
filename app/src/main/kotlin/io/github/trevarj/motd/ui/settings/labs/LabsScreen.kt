package io.github.trevarj.motd.ui.settings.labs

import android.content.Intent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.DynamicFeed
import androidx.compose.material.icons.outlined.Lan
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.trevarj.motd.R
import io.github.trevarj.motd.ui.nav.SettingsTarget
import io.github.trevarj.motd.ui.settings.SettingsDivider
import io.github.trevarj.motd.ui.settings.SettingsGroup
import io.github.trevarj.motd.ui.settings.SettingsNavigationRow
import io.github.trevarj.motd.ui.settings.SettingsScaffold
import io.github.trevarj.motd.ui.settings.SwitchRow
import io.github.trevarj.motd.ui.theme.MotdTheme
import io.github.trevarj.motd.ui.components.EmojiText as Text
import io.github.trevarj.motd.ui.settings.SettingsTarget as SettingsTargetAnchor

/**
 * Labs category: experimental features, each behind its own switch. Lab flags live in their own
 * stores and are excluded from configuration backup, so enabling a lab is always a local decision.
 */
@Composable
fun LabsScreen(
    onBack: () -> Unit = {},
    onOpenGestureMenu: () -> Unit = {},
    onOpenAi: () -> Unit = {},
    target: SettingsTarget? = null,
    viewModel: LabsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LabsContent(
        state = state,
        onBack = onBack,
        onGesturesChanged = viewModel::setGesturesEnabled,
        onGlobalFeedChanged = viewModel::setGlobalFeedEnabled,
        onDickordChanged = viewModel::setDickordEnabled,
        onEbooksChanged = viewModel::setEbooksEnabled,
        onVoiceInvitesChanged = viewModel::setVoiceInvitesEnabled,
        onOpenGestureMenu = onOpenGestureMenu,
        onOpenAi = onOpenAi,
        target = target,
    )
}

@Composable
fun LabsContent(
    state: LabsUiState,
    onBack: () -> Unit,
    onGesturesChanged: (Boolean) -> Unit,
    onGlobalFeedChanged: (Boolean) -> Unit = {},
    onDickordChanged: (Boolean) -> Unit,
    onEbooksChanged: (Boolean) -> Unit = {},
    onVoiceInvitesChanged: (Boolean) -> Unit,
    onOpenGestureMenu: () -> Unit = {},
    onOpenAi: () -> Unit = {},
    target: SettingsTarget? = null,
) {
    val context = LocalContext.current
    val dickordUrl = stringResource(R.string.labs_dickord_url)
    SettingsScaffold(
        title = stringResource(R.string.settings_labs),
        onBack = onBack,
        modifier = Modifier.testTag("screen_labs"),
    ) {
        Text(
            text = stringResource(R.string.labs_intro),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        SettingsGroup(title = stringResource(R.string.settings_chat)) {
            LabTarget(target, SettingsTarget.AI) {
                SettingsNavigationRow(
                    title = stringResource(R.string.labs_ai),
                    icon = Icons.Outlined.AutoAwesome,
                    summary = stringResource(R.string.labs_ai_desc),
                    modifier = Modifier.testTag("labs_ai"),
                    onClick = onOpenAi,
                )
            }
            SettingsDivider(afterLeadingIcon = true)
            LabTarget(target, SettingsTarget.VOICE_INVITES) {
                SwitchRow(
                    title = stringResource(R.string.labs_voice_invites),
                    subtitle = stringResource(R.string.labs_voice_invites_desc),
                    checked = state.voiceInvitesEnabled,
                    onCheckedChange = onVoiceInvitesChanged,
                    modifier = Modifier.testTag("labs_voice_invites"),
                    icon = Icons.Outlined.RecordVoiceOver,
                )
            }
            SettingsDivider(afterLeadingIcon = true)
            LabTarget(target, SettingsTarget.GLOBAL_FEED) {
                SwitchRow(
                    title = stringResource(R.string.labs_global_feed),
                    subtitle = stringResource(R.string.labs_global_feed_desc),
                    checked = state.globalFeedEnabled,
                    onCheckedChange = onGlobalFeedChanged,
                    switchTag = "labs_global_feed_switch",
                    icon = Icons.Outlined.DynamicFeed,
                )
            }
            SettingsDivider(afterLeadingIcon = true)
            SwitchRow(
                title = stringResource(R.string.labs_ebooks),
                subtitle = stringResource(R.string.labs_ebooks_desc),
                checked = state.ebooksEnabled,
                onCheckedChange = onEbooksChanged,
                switchTag = "labs_ebooks_switch",
                icon = Icons.Outlined.Search,
            )
        }
        SettingsGroup(title = stringResource(R.string.labs_dickord_section)) {
            LabTarget(target, SettingsTarget.DICKORD) {
                SwitchRow(
                    title = stringResource(R.string.labs_dickord),
                    subtitle = stringResource(R.string.labs_dickord_desc),
                    checked = state.dickordEnabled,
                    onCheckedChange = onDickordChanged,
                    switchTag = "labs_dickord_switch",
                    icon = Icons.Outlined.Lan,
                )
                SettingsDivider(afterLeadingIcon = true)
                SettingsNavigationRow(
                    title = stringResource(R.string.labs_dickord_project),
                    icon = Icons.AutoMirrored.Outlined.OpenInNew,
                    summary = dickordUrl,
                    modifier = Modifier.testTag("labs_dickord_project"),
                    onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, dickordUrl.toUri())) },
                )
            }
        }
        SettingsGroup(title = stringResource(R.string.labs_gestures_section)) {
            LabTarget(if (target == SettingsTarget.LABS) SettingsTarget.GESTURES else target, SettingsTarget.GESTURES) {
                SwitchRow(
                    title = stringResource(R.string.labs_gestures),
                    subtitle = stringResource(R.string.labs_gestures_desc),
                    checked = state.gesturesEnabled,
                    onCheckedChange = onGesturesChanged,
                    switchTag = "labs_gestures_switch",
                    icon = Icons.Outlined.Apps,
                )
                SettingsDivider(afterLeadingIcon = true)
                // The authored menu survives the lab being off, so editing remains available.
                SettingsNavigationRow(
                    title = stringResource(R.string.labs_gestures_configure),
                    icon = Icons.Outlined.Tune,
                    summary = stringResource(R.string.labs_gestures_configure_desc),
                    modifier = Modifier.testTag("labs_gestures_configure"),
                    onClick = onOpenGestureMenu,
                )
            }
        }
    }
}

@Composable
private fun LabTarget(
    requested: SettingsTarget?,
    anchor: SettingsTarget,
    content: @Composable () -> Unit,
) {
    SettingsTargetAnchor(requested?.name, anchor.name) { targetModifier ->
        // Keep the search highlight and the actionable row tags on separate semantics nodes.
        Column(modifier = targetModifier, content = { content() })
    }
}

@Preview
@Composable
private fun LabsScreenPreview() {
    MotdTheme {
        LabsContent(
            state = LabsUiState(gesturesEnabled = true),
            onBack = {},
            onGesturesChanged = {},
            onGlobalFeedChanged = {},
            onDickordChanged = {},
            onEbooksChanged = {},
            onVoiceInvitesChanged = {},
        )
    }
}
