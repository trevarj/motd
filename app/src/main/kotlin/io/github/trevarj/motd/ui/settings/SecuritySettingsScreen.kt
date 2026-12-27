package io.github.trevarj.motd.ui.settings

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.trevarj.motd.R
import io.github.trevarj.motd.attachment.AttachmentBackend
import io.github.trevarj.motd.attachment.AttachmentPrefs
import io.github.trevarj.motd.attachment.LITTERBOX_EXPIRIES
import io.github.trevarj.motd.attachment.PasteBackendConfig
import io.github.trevarj.motd.audio.VoiceConfig
import io.github.trevarj.motd.audio.VoicePrefs
import io.github.trevarj.motd.avatar.AvatarConfig
import io.github.trevarj.motd.avatar.AvatarController
import io.github.trevarj.motd.avatar.AvatarPrefs
import io.github.trevarj.motd.call.CallPrefs
import io.github.trevarj.motd.call.CallProvider
import io.github.trevarj.motd.call.configurableCallProviders
import io.github.trevarj.motd.call.validCallProviderBase
import io.github.trevarj.motd.data.prefs.CHANNEL_AUTO_LOAD_MB_CHOICES
import io.github.trevarj.motd.data.prefs.ChannelAutoLoad
import io.github.trevarj.motd.data.prefs.ContentPreviewConfig
import io.github.trevarj.motd.data.prefs.ContentPreviewPrefs
import io.github.trevarj.motd.data.prefs.DataStoreSettingsRepository
import io.github.trevarj.motd.data.prefs.Settings
import io.github.trevarj.motd.ui.nav.SettingsTarget
import io.github.trevarj.motd.ui.theme.UiDropdownTrailingIcon
import io.github.trevarj.motd.ui.theme.readableOutlinedTextFieldColors
import io.github.trevarj.motd.ui.theme.readableTextButtonColors
import io.github.trevarj.motd.ui.theme.revealOnChange
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject
import io.github.trevarj.motd.ui.components.EmojiOutlinedTextField as OutlinedTextField
import io.github.trevarj.motd.ui.components.EmojiText as Text

data class SecuritySettingsUiState(
    val settings: Settings = Settings(),
    val contentPreviews: ContentPreviewConfig = ContentPreviewConfig(),
    val voice: VoiceConfig = VoiceConfig(),
    val avatars: AvatarConfig = AvatarConfig(),
    val uploads: PasteBackendConfig = PasteBackendConfig(),
)

@HiltViewModel
class SecuritySettingsViewModel
    @Inject
    constructor(
        private val settingsRepository: DataStoreSettingsRepository,
        private val contentPreviewPrefs: ContentPreviewPrefs,
        private val voicePrefs: VoicePrefs,
        private val avatarPrefs: AvatarPrefs,
        private val avatarController: AvatarController,
        private val attachmentPrefs: AttachmentPrefs,
        private val callPrefs: CallPrefs,
    ) : ViewModel() {
        val state =
            combine(
                settingsRepository.settings,
                contentPreviewPrefs.config,
                voicePrefs.config,
                avatarPrefs.config,
                attachmentPrefs.config,
                ::SecuritySettingsUiState,
            ).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SecuritySettingsUiState())

        internal val voiceInvitesEnabled = callPrefs.enabled

        internal val callProviderBases =
            callPrefs.providerBases.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

        fun setHideRecentsPreviews(value: Boolean) = launch { settingsRepository.setHideRecentsPreviews(value) }

        fun setSendTypingIndicators(value: Boolean) = launch { settingsRepository.setSendTypingIndicators(value) }

        fun setShowTypingIndicators(value: Boolean) = launch { settingsRepository.setShowTypingIndicators(value) }

        fun setShowImages(value: Boolean) = launch { contentPreviewPrefs.setShowImages(value) }

        fun setShowLinkPreviews(value: Boolean) = launch { contentPreviewPrefs.setShowLinkPreviews(value) }

        fun setShowCallCards(value: Boolean) = launch { contentPreviewPrefs.setShowCallCards(value) }

        internal fun setCallProviderBase(
            provider: CallProvider,
            base: String?,
        ) = launch { callPrefs.setProviderBase(provider, base) }

        fun setAutoLoadOnUnmetered(value: Boolean) = launch { contentPreviewPrefs.setAutoLoadOnUnmetered(value) }

        fun setAutoLoadOnMetered(value: Boolean) = launch { contentPreviewPrefs.setAutoLoadOnMetered(value) }

        fun updateChannelAutoLoad(transform: (ChannelAutoLoad) -> ChannelAutoLoad) = launch { contentPreviewPrefs.updateChannelAutoLoad(transform) }

        fun setShowSharedAvatars(value: Boolean) = launch { avatarController.setShowSharedAvatars(value) }

        fun setVoiceEncryptionDefault(value: Boolean) = launch { voicePrefs.setEncryptionDefault(value) }

        fun updateUploads(transform: (PasteBackendConfig) -> PasteBackendConfig) = launch { attachmentPrefs.updateConfig(transform) }

        private fun launch(block: suspend () -> Unit) = viewModelScope.launch { block() }
    }

@Composable
fun SecuritySettingsScreen(
    onBack: () -> Unit,
    onOpenDirectConnections: () -> Unit,
    onOpenUploads: () -> Unit,
    target: SettingsTarget? = null,
    viewModel: SecuritySettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val voiceInvitesEnabled by viewModel.voiceInvitesEnabled.collectAsStateWithLifecycle(initialValue = false)
    val callProviderBases by viewModel.callProviderBases.collectAsStateWithLifecycle()
    SecuritySettingsContent(
        state = state,
        voiceInvitesEnabled = voiceInvitesEnabled,
        callProviderBases = callProviderBases,
        target = target,
        onBack = onBack,
        onOpenDirectConnections = onOpenDirectConnections,
        onOpenUploads = onOpenUploads,
        onHideRecentsPreviews = viewModel::setHideRecentsPreviews,
        onSendTypingIndicators = viewModel::setSendTypingIndicators,
        onShowTypingIndicators = viewModel::setShowTypingIndicators,
        onShowImages = viewModel::setShowImages,
        onShowLinkPreviews = viewModel::setShowLinkPreviews,
        onShowCallCards = viewModel::setShowCallCards,
        onSetCallProviderBase = viewModel::setCallProviderBase,
        onAutoLoadOnUnmetered = viewModel::setAutoLoadOnUnmetered,
        onAutoLoadOnMetered = viewModel::setAutoLoadOnMetered,
        onUpdateChannelAutoLoad = viewModel::updateChannelAutoLoad,
        onShowSharedAvatars = viewModel::setShowSharedAvatars,
        onVoiceEncryptionDefault = viewModel::setVoiceEncryptionDefault,
        onUpdateUploads = viewModel::updateUploads,
    )
}

private enum class SecuritySection(
    val title: Int,
) {
    REMOTE_CONTENT(R.string.settings_remote_content_section),
    TRANSFERS(R.string.settings_upload_privacy),
}

private fun SettingsTarget?.securitySection(): SecuritySection? =
    when (this) {
        SettingsTarget.IMAGES,
        SettingsTarget.MEDIA_UNMETERED,
        SettingsTarget.MEDIA_METERED,
        SettingsTarget.CHANNEL_AUTO_LOAD,
        SettingsTarget.LINK_PREVIEWS,
        SettingsTarget.CALL_CARDS,
        SettingsTarget.SHARED_AVATARS,
        SettingsTarget.CALL_PROVIDERS,
        -> SecuritySection.REMOTE_CONTENT

        SettingsTarget.UPLOAD_PRIVACY -> SecuritySection.TRANSFERS

        else -> null
    }

@Composable
internal fun SecuritySettingsContent(
    state: SecuritySettingsUiState,
    target: SettingsTarget? = null,
    voiceInvitesEnabled: Boolean = false,
    callProviderBases: Map<CallProvider, String> = emptyMap(),
    onBack: () -> Unit,
    onOpenDirectConnections: () -> Unit,
    onOpenUploads: () -> Unit,
    onHideRecentsPreviews: (Boolean) -> Unit,
    onSendTypingIndicators: (Boolean) -> Unit,
    onShowTypingIndicators: (Boolean) -> Unit,
    onShowImages: (Boolean) -> Unit,
    onShowLinkPreviews: (Boolean) -> Unit,
    onShowCallCards: (Boolean) -> Unit,
    onSetCallProviderBase: (CallProvider, String?) -> Unit,
    onAutoLoadOnUnmetered: (Boolean) -> Unit,
    onAutoLoadOnMetered: (Boolean) -> Unit,
    onUpdateChannelAutoLoad: ((ChannelAutoLoad) -> ChannelAutoLoad) -> Unit,
    onShowSharedAvatars: (Boolean) -> Unit,
    onVoiceEncryptionDefault: (Boolean) -> Unit,
    onUpdateUploads: ((PasteBackendConfig) -> PasteBackendConfig) -> Unit,
) {
    val linkedSection = target.securitySection()
    var openedSection by rememberSaveable { mutableStateOf<SecuritySection?>(null) }
    val section = linkedSection ?: openedSection
    val landingScroll = rememberScrollState()
    val scroll = if (section == null) landingScroll else key(section) { rememberScrollState() }

    fun back() {
        if (linkedSection == null && openedSection != null) {
            openedSection = null
        } else {
            onBack()
        }
    }

    BackHandler(enabled = linkedSection == null && openedSection != null, onBack = ::back)

    SettingsScaffold(
        title = stringResource(section?.title ?: R.string.settings_security),
        onBack = ::back,
        modifier = Modifier.testTag("screen_security_settings"),
        scrollState = scroll,
    ) {
        when (section) {
            null -> {
                SecurityLandingSettings(
                    state = state,
                    target = target,
                    onOpenDirectConnections = onOpenDirectConnections,
                    onOpenUploads = onOpenUploads,
                    onOpenSection = { openedSection = it },
                    onHideRecentsPreviews = onHideRecentsPreviews,
                    onSendTypingIndicators = onSendTypingIndicators,
                    onShowTypingIndicators = onShowTypingIndicators,
                    onVoiceEncryptionDefault = onVoiceEncryptionDefault,
                )
            }

            SecuritySection.REMOTE_CONTENT -> {
                RemoteContentSettings(
                    previews = state.contentPreviews,
                    showSharedAvatars = state.avatars.showSharedAvatars,
                    voiceInvitesEnabled = voiceInvitesEnabled,
                    callProviderBases = callProviderBases,
                    target = target,
                    onShowImages = onShowImages,
                    onShowLinkPreviews = onShowLinkPreviews,
                    onShowCallCards = onShowCallCards,
                    onSetCallProviderBase = onSetCallProviderBase,
                    onAutoLoadOnUnmetered = onAutoLoadOnUnmetered,
                    onAutoLoadOnMetered = onAutoLoadOnMetered,
                    onUpdateChannelAutoLoad = onUpdateChannelAutoLoad,
                    onShowSharedAvatars = onShowSharedAvatars,
                )
            }

            SecuritySection.TRANSFERS -> {
                UploadPrivacyControls(
                    config = state.uploads,
                    target = target,
                    onUpdate = onUpdateUploads,
                    onOpenUploads = onOpenUploads,
                )
            }
        }
    }
}

@Composable
private fun SecurityLandingSettings(
    state: SecuritySettingsUiState,
    target: SettingsTarget?,
    onOpenDirectConnections: () -> Unit,
    onOpenUploads: () -> Unit,
    onOpenSection: (SecuritySection) -> Unit,
    onHideRecentsPreviews: (Boolean) -> Unit,
    onSendTypingIndicators: (Boolean) -> Unit,
    onShowTypingIndicators: (Boolean) -> Unit,
    onVoiceEncryptionDefault: (Boolean) -> Unit,
) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        SettingsGroup(title = stringResource(R.string.settings_device_privacy_section)) {
            SwitchRow(
                title = stringResource(R.string.settings_hide_recents_previews),
                subtitle = stringResource(R.string.settings_hide_recents_previews_desc),
                checked = state.settings.hideRecentsPreviews,
                onCheckedChange = onHideRecentsPreviews,
                icon = Icons.Outlined.VisibilityOff,
                switchTag = "settings_switch_hide_recents_previews",
                requestedTarget = target?.name,
                targetName = SettingsTarget.HIDE_RECENTS_PREVIEWS.name,
            )
        }
    }
    SettingsGroup(title = stringResource(R.string.settings_typing_section)) {
        SwitchRow(
            title = stringResource(R.string.settings_send_typing_indicators),
            subtitle = stringResource(R.string.settings_send_typing_indicators_desc),
            checked = state.settings.sendTypingIndicators,
            onCheckedChange = onSendTypingIndicators,
            switchTag = "settings_switch_send_typing_indicators",
            requestedTarget = target?.name,
            targetName = SettingsTarget.SEND_TYPING.name,
        )
        SettingsDivider()
        SwitchRow(
            title = stringResource(R.string.settings_show_typing_indicators),
            subtitle = stringResource(R.string.settings_show_typing_indicators_desc),
            checked = state.settings.showTypingIndicators,
            onCheckedChange = onShowTypingIndicators,
            switchTag = "settings_switch_show_typing_indicators",
            requestedTarget = target?.name,
            targetName = SettingsTarget.SHOW_TYPING.name,
        )
    }
    SettingsGroup {
        SettingsNavigationRow(
            icon = Icons.Outlined.Image,
            title = stringResource(R.string.settings_remote_content_section),
            summary =
                stringResource(
                    if (state.contentPreviews.showImages) R.string.settings_show_images_desc else R.string.settings_media_disabled_explanation,
                ),
            modifier = Modifier.testTag("security_settings_remote_content"),
            onClick = { onOpenSection(SecuritySection.REMOTE_CONTENT) },
        )
    }
    SettingsGroup(title = stringResource(R.string.settings_transfers_section)) {
        if (backendHasPrivacyControls(state.uploads.backend)) {
            SettingsNavigationRow(
                icon = Icons.Outlined.CloudUpload,
                title = stringResource(R.string.settings_upload_privacy),
                value = attachmentBackendLabel(state.uploads.backend),
                modifier = Modifier.testTag("security_settings_transfers"),
                onClick = { onOpenSection(SecuritySection.TRANSFERS) },
            )
        } else {
            UploadPrivacyUnavailableRow(state.uploads.backend, target, onOpenUploads)
        }
        SettingsDivider(afterLeadingIcon = true)
        SettingsNavigationRow(
            icon = Icons.Outlined.AttachFile,
            title = stringResource(R.string.settings_direct_connections),
            summary = stringResource(R.string.settings_direct_connections_summary),
            modifier = Modifier.testTag("settings_direct_connections"),
            requestedTarget = target?.name,
            targetName = SettingsTarget.DIRECT_CONNECTIONS.name,
            onClick = onOpenDirectConnections,
        )
    }
    SettingsGroup(title = stringResource(R.string.settings_voice_section)) {
        SwitchRow(
            title = stringResource(R.string.settings_voice_encryption),
            subtitle = stringResource(R.string.settings_voice_encryption_desc),
            checked = state.voice.encryptionDefault,
            onCheckedChange = onVoiceEncryptionDefault,
            icon = Icons.Outlined.Lock,
            switchTag = "settings_switch_voice_encryption",
            requestedTarget = target?.name,
            targetName = SettingsTarget.VOICE_ENCRYPTION.name,
        )
    }
}

@Composable
private fun RemoteContentSettings(
    previews: ContentPreviewConfig,
    showSharedAvatars: Boolean,
    voiceInvitesEnabled: Boolean,
    callProviderBases: Map<CallProvider, String>,
    target: SettingsTarget?,
    onShowImages: (Boolean) -> Unit,
    onShowLinkPreviews: (Boolean) -> Unit,
    onShowCallCards: (Boolean) -> Unit,
    onSetCallProviderBase: (CallProvider, String?) -> Unit,
    onAutoLoadOnUnmetered: (Boolean) -> Unit,
    onAutoLoadOnMetered: (Boolean) -> Unit,
    onUpdateChannelAutoLoad: ((ChannelAutoLoad) -> ChannelAutoLoad) -> Unit,
    onShowSharedAvatars: (Boolean) -> Unit,
) {
    SettingsGroup {
        SwitchRow(
            title = stringResource(R.string.settings_show_images),
            subtitle = stringResource(R.string.settings_show_images_desc),
            checked = previews.showImages,
            onCheckedChange = onShowImages,
            switchTag = "settings_switch_show_images",
            requestedTarget = target?.name,
            targetName = SettingsTarget.IMAGES.name,
        )
        SettingsDivider()
        SwitchRow(
            title = stringResource(R.string.settings_auto_media_unmetered),
            subtitle = stringResource(R.string.settings_auto_media_unmetered_desc),
            checked = previews.autoLoadOnUnmetered,
            onCheckedChange = onAutoLoadOnUnmetered,
            switchTag = "settings_switch_auto_media_unmetered",
            enabled = previews.showImages,
            disabledExplanation = stringResource(R.string.settings_media_disabled_explanation),
            requestedTarget = target?.name,
            targetName = SettingsTarget.MEDIA_UNMETERED.name,
        )
        SettingsDivider()
        SwitchRow(
            title = stringResource(R.string.settings_auto_media_metered),
            subtitle = stringResource(R.string.settings_auto_media_metered_desc),
            checked = previews.autoLoadOnMetered,
            onCheckedChange = onAutoLoadOnMetered,
            switchTag = "settings_switch_auto_media_metered",
            enabled = previews.showImages,
            disabledExplanation = stringResource(R.string.settings_media_disabled_explanation),
            requestedTarget = target?.name,
            targetName = SettingsTarget.MEDIA_METERED.name,
        )
    }
    ChannelAutoLoadControls(previews.channelAutoLoad, previews.showImages, target, onUpdateChannelAutoLoad)
    SettingsGroup {
        SwitchRow(
            title = stringResource(R.string.settings_show_link_previews),
            subtitle = stringResource(R.string.settings_show_link_previews_desc),
            checked = previews.showLinkPreviews,
            onCheckedChange = onShowLinkPreviews,
            switchTag = "settings_switch_show_link_previews",
            requestedTarget = target?.name,
            targetName = SettingsTarget.LINK_PREVIEWS.name,
        )
        if (voiceInvitesEnabled) {
            SettingsDivider()
            SwitchRow(
                title = stringResource(R.string.settings_show_call_cards),
                subtitle = stringResource(R.string.settings_show_call_cards_desc),
                checked = previews.showCallCards,
                onCheckedChange = onShowCallCards,
                switchTag = "settings_switch_show_call_cards",
                requestedTarget = target?.name,
                targetName = SettingsTarget.CALL_CARDS.name,
            )
        }
        SettingsDivider()
        SwitchRow(
            title = stringResource(R.string.settings_show_shared_avatars),
            subtitle = stringResource(R.string.settings_show_shared_avatars_desc),
            checked = showSharedAvatars,
            onCheckedChange = onShowSharedAvatars,
            switchTag = "settings_switch_show_shared_avatars",
            requestedTarget = target?.name,
            targetName = SettingsTarget.SHARED_AVATARS.name,
        )
    }
    if (voiceInvitesEnabled) {
        CallProviderControls(callProviderBases, target, onSetCallProviderBase)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChannelAutoLoadControls(
    budget: ChannelAutoLoad,
    showImages: Boolean,
    target: SettingsTarget?,
    onUpdate: ((ChannelAutoLoad) -> ChannelAutoLoad) -> Unit,
) {
    val enabled = showImages && budget.enabled
    var choosingLimit by rememberSaveable(enabled) { mutableStateOf(false) }
    val limitLabel = stringResource(R.string.settings_channel_limit)
    SettingsGroup {
        SwitchRow(
            title = stringResource(R.string.settings_channel_auto_load),
            subtitle = stringResource(R.string.settings_channel_auto_load_desc),
            checked = budget.enabled,
            onCheckedChange = { value -> onUpdate { it.copy(enabled = value) } },
            switchTag = "settings_switch_channel_auto_load",
            enabled = showImages,
            disabledExplanation = stringResource(R.string.settings_media_disabled_explanation),
            requestedTarget = target?.name,
            targetName = SettingsTarget.CHANNEL_AUTO_LOAD.name,
        )
        SettingsDivider()
        FlowRow(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            ChannelMediaSwitch(stringResource(R.string.settings_channel_images), budget.images, enabled) { value ->
                onUpdate { it.copy(images = value) }
            }
            ChannelMediaSwitch(stringResource(R.string.settings_channel_videos), budget.videos, enabled) { value ->
                onUpdate { it.copy(videos = value) }
            }
        }
        SettingsDivider()
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("settings_channel_limit")
                    .clickable(enabled = enabled, role = Role.Button) { choosingLimit = true }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(limitLabel, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
            val limit = Modifier.revealOnChange(choosingLimit)
            Text(stringResource(R.string.settings_channel_limit_mb, budget.limitMb), modifier = limit)
            UiDropdownTrailingIcon(choosingLimit, modifier = limit)
        }
    }
    if (enabled && choosingLimit) {
        SingleChoiceSheet(
            title = limitLabel,
            selected = budget.limitMb,
            options =
                CHANNEL_AUTO_LOAD_MB_CHOICES.map { mb ->
                    ChoiceOption(mb, stringResource(R.string.settings_channel_limit_mb, mb), tag = "settings_channel_limit_$mb")
                },
            onSelect = { value -> onUpdate { it.copy(limitMb = value) } },
            onDismiss = { choosingLimit = false },
            tag = "settings_channel_limit_sheet",
        )
    }
}

@Composable
private fun ChannelMediaSwitch(
    label: String,
    checked: Boolean,
    enabled: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier =
            Modifier
                .heightIn(min = 48.dp)
                .toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
        Text(label, color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun CallProviderControls(
    bases: Map<CallProvider, String>,
    target: SettingsTarget?,
    onSetBase: (CallProvider, String?) -> Unit,
) {
    var editing by rememberSaveable { mutableStateOf<CallProvider?>(null) }
    SettingsTarget(target?.name, SettingsTarget.CALL_PROVIDERS.name) { modifier ->
        SettingsGroup(modifier = modifier, title = stringResource(R.string.settings_call_providers)) {
            configurableCallProviders.forEachIndexed { index, provider ->
                if (index != 0) SettingsDivider(afterLeadingIcon = true)
                SettingsNavigationRow(
                    icon = Icons.Outlined.Link,
                    title = callProviderTitle(provider),
                    value = bases[provider] ?: stringResource(R.string.settings_call_provider_unset),
                    onClick = { editing = provider },
                )
            }
        }
    }

    editing?.let { provider ->
        CallProviderBaseDialog(
            provider = provider,
            initialBase = bases[provider].orEmpty(),
            onSave = { base ->
                onSetBase(provider, base)
                editing = null
            },
            onDismiss = { editing = null },
        )
    }
}

@Composable
private fun callProviderTitle(provider: CallProvider): String = if (provider == CallProvider.LIVEKIT) stringResource(R.string.settings_call_provider_livekit) else provider.label

@Composable
private fun CallProviderBaseDialog(
    provider: CallProvider,
    initialBase: String,
    onSave: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by rememberSaveable(provider, initialBase) { mutableStateOf(initialBase) }
    val base = text.trim()
    val valid = base.isEmpty() || validCallProviderBase(base)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(callProviderTitle(provider)) },
        text = {
            OutlinedTextField(
                colors = readableOutlinedTextFieldColors(),
                value = text,
                onValueChange = { text = it },
                label = { Text(stringResource(R.string.settings_call_provider_base)) },
                supportingText = {
                    Text(
                        stringResource(
                            when {
                                !valid -> R.string.settings_call_provider_invalid
                                provider == CallProvider.LIVEKIT -> R.string.settings_call_provider_livekit_desc
                                else -> R.string.settings_call_provider_base_desc
                            },
                        ),
                    )
                },
                isError = !valid,
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                colors = readableTextButtonColors(),
                onClick = { onSave(base.ifEmpty { null }) },
                enabled = valid,
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(colors = readableTextButtonColors(), onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

@Composable
private fun UploadPrivacyUnavailableRow(
    backend: AttachmentBackend,
    target: SettingsTarget?,
    onOpenUploads: () -> Unit,
) {
    SettingsNavigationRow(
        icon = Icons.Outlined.CloudUpload,
        title = stringResource(R.string.settings_upload_privacy),
        summary = stringResource(R.string.settings_upload_privacy_unavailable),
        value = attachmentBackendLabel(backend),
        modifier = Modifier.testTag("settings_upload_privacy_unavailable"),
        requestedTarget = target?.name,
        targetName = SettingsTarget.UPLOAD_PRIVACY.name,
        onClick = onOpenUploads,
    )
}

@Composable
private fun UploadPrivacyControls(
    config: PasteBackendConfig,
    target: SettingsTarget?,
    onUpdate: ((PasteBackendConfig) -> PasteBackendConfig) -> Unit,
    onOpenUploads: () -> Unit,
) {
    if (!backendHasPrivacyControls(config.backend)) {
        SettingsGroup { UploadPrivacyUnavailableRow(config.backend, target, onOpenUploads) }
        return
    }
    SettingsGroup(title = attachmentBackendLabel(config.backend)) {
        SettingsTarget(target?.name, SettingsTarget.UPLOAD_PRIVACY.name) { targetModifier ->
            Column(modifier = targetModifier) {
                if (config.backend == AttachmentBackend.LITTERBOX) {
                    Column(Modifier.selectableGroup()) {
                        LITTERBOX_EXPIRIES.forEachIndexed { index, expiry ->
                            if (index != 0) SettingsDivider(afterLeadingIcon = true)
                            RadioRow(
                                label = litterboxExpiryLabel(expiry),
                                subtitle = stringResource(R.string.settings_upload_litterbox_expiry_desc),
                                selected = config.litterboxExpiry == expiry,
                                enabled = true,
                                onClick = { onUpdate { it.copy(litterboxExpiry = expiry) } },
                            )
                        }
                    }
                } else {
                    SwitchRow(
                        title = stringResource(R.string.settings_upload_secret),
                        subtitle = stringResource(R.string.settings_upload_secret_desc),
                        checked = config.secretUrl,
                        onCheckedChange = { value -> onUpdate { it.copy(secretUrl = value) } },
                        switchTag = "settings_upload_secret",
                    )
                    val expiryDays = uploadExpiryWholeDays(config.expiry)
                    OutlinedTextField(
                        colors = readableOutlinedTextFieldColors(),
                        value = expiryDays?.let { pluralStringResource(R.plurals.settings_upload_expiry_days, it, it) } ?: config.expiry.orEmpty(),
                        onValueChange = { value -> onUpdate { it.copy(expiry = uploadExpiryHours(value)) } },
                        label = { Text(stringResource(R.string.settings_upload_expiry)) },
                        supportingText = { Text(stringResource(R.string.settings_upload_expiry_desc)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).testTag("settings_upload_expiry"),
                    )
                }
            }
        }
    }
}
