package io.github.trevarj.motd.ui.settings

import android.os.Build
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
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
import io.github.trevarj.motd.data.prefs.ContentPreviewConfig
import io.github.trevarj.motd.data.prefs.ContentPreviewPrefs
import io.github.trevarj.motd.data.prefs.DataStoreSettingsRepository
import io.github.trevarj.motd.data.prefs.Settings
import io.github.trevarj.motd.ui.nav.SettingsTarget
import io.github.trevarj.motd.ui.theme.readableForeground
import io.github.trevarj.motd.ui.theme.readableOutlinedTextFieldColors
import io.github.trevarj.motd.ui.theme.readableTextButtonColors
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
    SettingsScaffold(
        title = stringResource(R.string.settings_security),
        onBack = onBack,
        modifier = Modifier.testTag("screen_security_settings"),
    ) {
        SecuritySettingsContent(
            state = state,
            voiceInvitesEnabled = voiceInvitesEnabled,
            callProviderBases = callProviderBases,
            target = target,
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
            onShowSharedAvatars = viewModel::setShowSharedAvatars,
            onVoiceEncryptionDefault = viewModel::setVoiceEncryptionDefault,
            onUpdateUploads = viewModel::updateUploads,
        )
    }
}

@Composable
internal fun SecuritySettingsContent(
    state: SecuritySettingsUiState,
    target: SettingsTarget? = null,
    voiceInvitesEnabled: Boolean = false,
    callProviderBases: Map<CallProvider, String> = emptyMap(),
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
    onShowSharedAvatars: (Boolean) -> Unit,
    onVoiceEncryptionDefault: (Boolean) -> Unit,
    onUpdateUploads: ((PasteBackendConfig) -> PasteBackendConfig) -> Unit,
) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        SettingsGroup(title = stringResource(R.string.settings_device_privacy_section)) {
            SwitchRow(
                title = stringResource(R.string.settings_hide_recents_previews),
                subtitle = stringResource(R.string.settings_hide_recents_previews_desc),
                checked = state.settings.hideRecentsPreviews,
                onCheckedChange = onHideRecentsPreviews,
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
        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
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
    SettingsGroup(title = stringResource(R.string.settings_remote_content_section)) {
        SwitchRow(
            title = stringResource(R.string.settings_show_images),
            subtitle = stringResource(R.string.settings_show_images_desc),
            checked = state.contentPreviews.showImages,
            onCheckedChange = onShowImages,
            switchTag = "settings_switch_show_images",
            requestedTarget = target?.name,
            targetName = SettingsTarget.IMAGES.name,
        )
        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
        SwitchRow(
            title = stringResource(R.string.settings_auto_media_unmetered),
            subtitle = stringResource(R.string.settings_auto_media_unmetered_desc),
            checked = state.contentPreviews.autoLoadOnUnmetered,
            onCheckedChange = onAutoLoadOnUnmetered,
            switchTag = "settings_switch_auto_media_unmetered",
            enabled = state.contentPreviews.showImages,
            disabledExplanation = stringResource(R.string.settings_media_disabled_explanation),
            requestedTarget = target?.name,
            targetName = SettingsTarget.MEDIA_UNMETERED.name,
        )
        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
        SwitchRow(
            title = stringResource(R.string.settings_auto_media_metered),
            subtitle = stringResource(R.string.settings_auto_media_metered_desc),
            checked = state.contentPreviews.autoLoadOnMetered,
            onCheckedChange = onAutoLoadOnMetered,
            switchTag = "settings_switch_auto_media_metered",
            enabled = state.contentPreviews.showImages,
            disabledExplanation = stringResource(R.string.settings_media_disabled_explanation),
            requestedTarget = target?.name,
            targetName = SettingsTarget.MEDIA_METERED.name,
        )
        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
        SwitchRow(
            title = stringResource(R.string.settings_show_link_previews),
            subtitle = stringResource(R.string.settings_show_link_previews_desc),
            checked = state.contentPreviews.showLinkPreviews,
            onCheckedChange = onShowLinkPreviews,
            switchTag = "settings_switch_show_link_previews",
            requestedTarget = target?.name,
            targetName = SettingsTarget.LINK_PREVIEWS.name,
        )
        if (voiceInvitesEnabled) {
            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
            SwitchRow(
                title = stringResource(R.string.settings_show_call_cards),
                subtitle = stringResource(R.string.settings_show_call_cards_desc),
                checked = state.contentPreviews.showCallCards,
                onCheckedChange = onShowCallCards,
                switchTag = "settings_switch_show_call_cards",
                requestedTarget = target?.name,
                targetName = SettingsTarget.CALL_CARDS.name,
            )
        }
        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
        SwitchRow(
            title = stringResource(R.string.settings_show_shared_avatars),
            subtitle = stringResource(R.string.settings_show_shared_avatars_desc),
            checked = state.avatars.showSharedAvatars,
            onCheckedChange = onShowSharedAvatars,
            switchTag = "settings_switch_show_shared_avatars",
            requestedTarget = target?.name,
            targetName = SettingsTarget.SHARED_AVATARS.name,
        )
        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
        SwitchRow(
            title = stringResource(R.string.settings_voice_encryption),
            subtitle = stringResource(R.string.settings_voice_encryption_desc),
            checked = state.voice.encryptionDefault,
            onCheckedChange = onVoiceEncryptionDefault,
            switchTag = "settings_switch_voice_encryption",
            requestedTarget = target?.name,
            targetName = SettingsTarget.VOICE_ENCRYPTION.name,
        )
    }
    SettingsGroup(title = stringResource(R.string.settings_transfers_section)) {
        UploadPrivacyControls(
            config = state.uploads,
            target = target,
            onUpdate = onUpdateUploads,
            onOpenUploads = onOpenUploads,
        )
        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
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
    if (voiceInvitesEnabled) {
        CallProviderControls(callProviderBases, target, onSetCallProviderBase)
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
                if (index != 0) HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                SettingsNavigationRow(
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
internal fun UploadPrivacyControls(
    config: PasteBackendConfig,
    target: SettingsTarget?,
    onUpdate: ((PasteBackendConfig) -> PasteBackendConfig) -> Unit,
    onOpenUploads: () -> Unit,
) {
    if (!backendHasPrivacyControls(config.backend)) {
        SettingsNavigationRow(
            title = stringResource(R.string.settings_upload_privacy),
            summary = stringResource(R.string.settings_upload_privacy_unavailable),
            modifier = Modifier.testTag("settings_upload_privacy_unavailable"),
            requestedTarget = target?.name,
            targetName = SettingsTarget.UPLOAD_PRIVACY.name,
            onClick = onOpenUploads,
        )
        return
    }
    SettingsTarget(target?.name, SettingsTarget.UPLOAD_PRIVACY.name) { targetModifier ->
        Column(modifier = targetModifier) {
            Text(
                text = stringResource(R.string.settings_upload_privacy),
                style = androidx.compose.material3.MaterialTheme.typography.titleMedium,
                color =
                    androidx.compose.material3.MaterialTheme.colorScheme
                        .readableForeground(androidx.compose.material3.MaterialTheme.colorScheme.primary),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            )
            when (config.backend) {
                AttachmentBackend.CRAFTERBIN, AttachmentBackend.ZERO_X_ZERO, AttachmentBackend.CUSTOM_0X0 -> {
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

                AttachmentBackend.LITTERBOX -> {
                    Column(Modifier.selectableGroup()) {
                        LITTERBOX_EXPIRIES.forEach { expiry ->
                            RadioRow(
                                label = litterboxExpiryLabel(expiry),
                                subtitle = stringResource(R.string.settings_upload_litterbox_expiry_desc),
                                selected = config.litterboxExpiry == expiry,
                                enabled = true,
                                onClick = { onUpdate { it.copy(litterboxExpiry = expiry) } },
                            )
                        }
                    }
                }

                else -> {
                    // Providers without privacy controls link back to Uploads above.
                }
            }
        }
    }
}
