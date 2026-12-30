package io.github.trevarj.motd.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FormatColorText
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.PeopleOutline
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.trevarj.motd.R
import io.github.trevarj.motd.audio.ReadAloudSelection
import io.github.trevarj.motd.audio.ReadAloudState
import io.github.trevarj.motd.audio.ReadAloudVoices
import io.github.trevarj.motd.audio.VoiceConfig
import io.github.trevarj.motd.audio.VoiceRecordingQuality
import io.github.trevarj.motd.avatar.AvatarConfig
import io.github.trevarj.motd.data.prefs.AUTO_AWAY_MINUTE_CHOICES
import io.github.trevarj.motd.data.prefs.ChatListSwipeAction
import io.github.trevarj.motd.data.prefs.ContentPreviewConfig
import io.github.trevarj.motd.data.prefs.FoolsMode
import io.github.trevarj.motd.data.prefs.KeywordHighlightRule
import io.github.trevarj.motd.data.prefs.MentionsPlacement
import io.github.trevarj.motd.data.prefs.NicknameTapAction
import io.github.trevarj.motd.data.prefs.PresenceMode
import io.github.trevarj.motd.data.prefs.ReplyConfig
import io.github.trevarj.motd.data.prefs.Settings
import io.github.trevarj.motd.service.autoAwayText
import io.github.trevarj.motd.ui.chat.PresenceKindChoices
import io.github.trevarj.motd.ui.chat.presenceModeDescription
import io.github.trevarj.motd.ui.chat.presenceModeLabel
import io.github.trevarj.motd.ui.chatlist.ChatListSwipeExample
import io.github.trevarj.motd.ui.chatlist.MentionsPlacementExample
import io.github.trevarj.motd.ui.components.DeletedMessageExample
import io.github.trevarj.motd.ui.components.FoolVisibilityExample
import io.github.trevarj.motd.ui.components.PresenceExample
import io.github.trevarj.motd.ui.components.ReadAloudVoiceOptions
import io.github.trevarj.motd.ui.components.ReplyPrefixExample
import io.github.trevarj.motd.ui.nav.SettingsTarget
import io.github.trevarj.motd.ui.theme.MotdTheme
import io.github.trevarj.motd.ui.theme.readableOutlinedTextFieldColors
import io.github.trevarj.motd.ui.theme.readableTextButtonColors
import io.github.trevarj.motd.ui.components.EmojiOutlinedTextField as OutlinedTextField
import io.github.trevarj.motd.ui.components.EmojiText as Text

/** Device preferences for conversations, the composer, audio, and people. */
@Composable
fun ChatSettingsScreen(
    onBack: () -> Unit = {},
    onOpenFriends: () -> Unit = {},
    onOpenFools: () -> Unit = {},
    onOpenDirectConnections: () -> Unit = {},
    onOpenChatSounds: () -> Unit = {},
    target: SettingsTarget? = null,
    viewModel: ChatSettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val readerConfig by viewModel.readAloudConfig.collectAsStateWithLifecycle()
    val readerState by viewModel.readAloudState.collectAsStateWithLifecycle()
    val readerVoices by viewModel.readAloudVoices.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val audioCacheCleared = stringResource(R.string.settings_audio_cache_cleared)
    val audioCacheClearFailed = stringResource(R.string.settings_audio_cache_clear_failed)
    LaunchedEffect(viewModel, audioCacheCleared, audioCacheClearFailed) {
        viewModel.audioCacheClearEvents.collect { event ->
            val message =
                when (event) {
                    AudioCacheClearEvent.CLEARED -> audioCacheCleared
                    AudioCacheClearEvent.FAILED -> audioCacheClearFailed
                }
            snackbarHostState.showSnackbar(message)
        }
    }
    ChatSettingsContent(
        settings = state.settings,
        reply = state.reply,
        contentPreviews = state.contentPreviews,
        voice = state.voice,
        avatars = state.avatars,
        onBack = onBack,
        onOpenFriends = onOpenFriends,
        onOpenFools = onOpenFools,
        onOpenDirectConnections = onOpenDirectConnections,
        onOpenChatSounds = onOpenChatSounds,
        onPresenceMode = viewModel::setPresenceMode,
        onCustomPresenceKind = viewModel::toggleCustomPresenceKind,
        onShowModeChanges = viewModel::setShowModeChanges,
        onShowRedactedMessages = viewModel::setShowRedactedMessages,
        onRevealSameColorIrcText = viewModel::setRevealSameColorIrcText,
        onChatListMessagesOnly = viewModel::setChatListMessagesOnly,
        onChatListSwipeAction = viewModel::setChatListSwipeAction,
        onMentionsEnabled = viewModel::setMentionsEnabled,
        onMentionsPlacement = viewModel::setMentionsPlacement,
        onAutoAwayEnabled = viewModel::setAutoAwayEnabled,
        onAutoAwayMinutes = viewModel::setAutoAwayMinutes,
        onAutoAwayMessage = viewModel::setAutoAwayMessage,
        onFoolsMode = viewModel::setFoolsMode,
        onShowComposerEmoji = viewModel::setShowComposerEmoji,
        onShowComposerFormattingTools = viewModel::setShowComposerFormattingTools,
        onShowVoiceMessageButton = viewModel::setShowVoiceMessageButton,
        onNicknameTapAction = viewModel::setNicknameTapAction,
        onProfileDisplayNameFirst = viewModel::setProfileDisplayNameFirst,
        onChatSoundsEnabled = viewModel::setChatSoundsEnabled,
        onVisibleReplyPrefix = viewModel::setVisibleReplyPrefix,
        onSwipeToReplyEnabled = viewModel::setSwipeToReplyEnabled,
        onShowImages = viewModel::setShowImages,
        onShowLinkPreviews = viewModel::setShowLinkPreviews,
        onAutoLoadOnUnmetered = viewModel::setAutoLoadOnUnmetered,
        onAutoLoadOnMetered = viewModel::setAutoLoadOnMetered,
        onShowSharedAvatars = viewModel::setShowSharedAvatars,
        onVoiceEncryptionDefault = viewModel::setVoiceEncryptionDefault,
        onVoiceQuality = viewModel::setVoiceQuality,
        onVoiceNoiseReduction = viewModel::setVoiceNoiseReduction,
        onClearAudioCache = viewModel::clearAudioCache,
        readerConfig = readerConfig,
        readerState = readerState,
        readerVoices = readerVoices,
        onOpenReadAloudOptions = viewModel::openReadAloudOptions,
        onSaveReadAloudOptions = viewModel::saveReadAloudOptions,
        onPreviewReadAloud = viewModel::previewReadAloud,
        onStopReadAloudPreview = viewModel::stopReadAloudPreview,
        target = target,
        snackbarHostState = snackbarHostState,
        onEditKeywordHighlightRule = viewModel::editKeywordHighlightRule,
    )
}

@Composable
fun ChatSettingsContent(
    settings: Settings,
    reply: ReplyConfig,
    contentPreviews: ContentPreviewConfig,
    voice: VoiceConfig,
    avatars: AvatarConfig,
    onBack: () -> Unit,
    onOpenFriends: () -> Unit,
    onOpenFools: () -> Unit,
    onOpenDirectConnections: () -> Unit,
    onOpenChatSounds: () -> Unit = {},
    onPresenceMode: (PresenceMode) -> Unit,
    onCustomPresenceKind: (io.github.trevarj.motd.data.db.MessageKind) -> Unit = {},
    onShowModeChanges: (Boolean) -> Unit = {},
    onShowRedactedMessages: (Boolean) -> Unit,
    onRevealSameColorIrcText: (Boolean) -> Unit,
    onChatListMessagesOnly: (Boolean) -> Unit,
    onChatListSwipeAction: (ChatListSwipeAction) -> Unit,
    onMentionsEnabled: (Boolean) -> Unit = {},
    onMentionsPlacement: (MentionsPlacement) -> Unit = {},
    onAutoAwayEnabled: (Boolean) -> Unit,
    onAutoAwayMinutes: (Int) -> Unit,
    onAutoAwayMessage: (String) -> Unit,
    onFoolsMode: (FoolsMode) -> Unit,
    onShowComposerEmoji: (Boolean) -> Unit,
    onShowComposerFormattingTools: (Boolean) -> Unit,
    onShowVoiceMessageButton: (Boolean) -> Unit,
    onNicknameTapAction: (NicknameTapAction) -> Unit,
    onProfileDisplayNameFirst: (Boolean) -> Unit,
    onChatSoundsEnabled: (Boolean) -> Unit,
    onVisibleReplyPrefix: (Boolean) -> Unit,
    onSwipeToReplyEnabled: (Boolean) -> Unit,
    onShowImages: (Boolean) -> Unit,
    onShowLinkPreviews: (Boolean) -> Unit,
    onAutoLoadOnUnmetered: (Boolean) -> Unit,
    onAutoLoadOnMetered: (Boolean) -> Unit,
    onShowSharedAvatars: (Boolean) -> Unit,
    onVoiceEncryptionDefault: (Boolean) -> Unit,
    onVoiceQuality: (VoiceRecordingQuality) -> Unit,
    onVoiceNoiseReduction: (Boolean) -> Unit,
    onClearAudioCache: () -> Unit,
    readerConfig: ReadAloudSelection,
    readerState: ReadAloudState,
    readerVoices: ReadAloudVoices,
    onOpenReadAloudOptions: () -> Unit,
    onSaveReadAloudOptions: (ReadAloudSelection) -> Unit,
    onPreviewReadAloud: (ReadAloudSelection) -> Unit,
    onStopReadAloudPreview: () -> Unit,
    target: SettingsTarget? = null,
    snackbarHostState: SnackbarHostState? = null,
    onEditKeywordHighlightRule: (suspend (KeywordHighlightRule?, KeywordHighlightRule?) -> Boolean)? = null,
) {
    var qualitySheetOpen by remember { mutableStateOf(false) }
    var presenceSheetOpen by remember { mutableStateOf(false) }
    var swipeSheetOpen by remember { mutableStateOf(false) }
    var mentionsPlacementSheetOpen by remember { mutableStateOf(false) }
    var nicknameTapSheetOpen by remember { mutableStateOf(false) }
    var awayDelaySheetOpen by remember { mutableStateOf(false) }
    var foolsSheetOpen by remember { mutableStateOf(false) }
    var awayMessageDialogOpen by remember { mutableStateOf(false) }
    var readAloudOptionsOpen by remember { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, onStopReadAloudPreview) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) onStopReadAloudPreview()
            }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            onStopReadAloudPreview()
        }
    }
    val linkedSection = target.chatSection()
    var openedSection by rememberSaveable { mutableStateOf<ChatSection?>(null) }
    val section = linkedSection ?: openedSection
    val directoryScroll = rememberScrollState()
    val scroll = if (section == null) directoryScroll else rememberScrollState()

    fun back() {
        if (linkedSection == null && openedSection != null) {
            openedSection = null
        } else {
            onBack()
        }
    }

    BackHandler(enabled = linkedSection == null && openedSection != null, onBack = ::back)

    var keywordHighlightsOpen by rememberSaveable { mutableStateOf(false) }
    if (keywordHighlightsOpen && onEditKeywordHighlightRule != null) {
        val close = { keywordHighlightsOpen = false }
        BackHandler(onBack = close)
        KeywordHighlightSettings(settings.keywordHighlightRules, onBack = close, onEdit = onEditKeywordHighlightRule)
        return
    }

    val defaultAwayMessage = stringResource(R.string.auto_away_default_message)
    SettingsScaffold(
        title = stringResource(section?.title ?: R.string.settings_chat),
        modifier = Modifier.testTag("screen_chat_settings"),
        onBack = ::back,
        snackbarHostState = snackbarHostState,
        scrollState = scroll,
    ) {
        when (section) {
            null -> {
                Text(
                    stringResource(R.string.settings_chat_summary),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
                SettingsGroup {
                    ChatSection.entries.forEach { entry ->
                        if (entry != ChatSection.CONVERSATION) SettingsDivider(afterLeadingIcon = true)
                        SettingsNavigationRow(
                            title = stringResource(entry.title),
                            summary = stringResource(entry.statusLabel),
                            value =
                                when (entry) {
                                    ChatSection.CONVERSATION -> stringResource(presenceModeLabel(settings.presenceMode))
                                    ChatSection.COMPOSER -> nicknameTapActionLabel(settings.nicknameTapAction)
                                    ChatSection.VOICE_AUDIO -> voiceQualityLabel(voice.quality)
                                    ChatSection.PEOPLE -> stringResource(foolVisibilityLabel(settings.foolsMode))
                                },
                            icon = entry.icon,
                            modifier = Modifier.testTag(entry.tag),
                            onClick = { openedSection = entry },
                        )
                    }
                }
                Text(stringResource(R.string.settings_device_preferences_scope), style = MaterialTheme.typography.bodySmall)
            }

            ChatSection.CONVERSATION -> {
                SettingsGroup(title = stringResource(R.string.settings_events_section)) {
                    SettingsTarget(
                        if (target == SettingsTarget.CHAT) SettingsTarget.PRESENCE.name else target?.name,
                        SettingsTarget.PRESENCE.name,
                    ) { targetModifier ->
                        Box(modifier = targetModifier) {
                            SettingsNavigationRow(
                                title = stringResource(R.string.settings_presence_title),
                                value = stringResource(presenceModeLabel(settings.presenceMode)),
                                modifier = Modifier.testTag("settings_presence_picker"),
                                onClick = { presenceSheetOpen = true },
                            )
                        }
                    }
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    SwitchRow(
                        title = stringResource(R.string.settings_show_mode_changes),
                        subtitle = stringResource(R.string.settings_show_mode_changes_desc),
                        checked = settings.showModeChanges,
                        onCheckedChange = onShowModeChanges,
                        switchTag = "settings_switch_show_mode_changes",
                        requestedTarget = target?.name,
                        targetName = SettingsTarget.MODE_CHANGES.name,
                    )
                }

                SettingsGroup(title = stringResource(R.string.settings_appearance)) {
                    SwitchRow(
                        title = stringResource(R.string.settings_profile_display_name_first),
                        subtitle = stringResource(R.string.settings_profile_display_name_first_summary),
                        checked = settings.profileDisplayNameFirst,
                        onCheckedChange = onProfileDisplayNameFirst,
                        switchTag = "settings_profile_display_name_first",
                        requestedTarget = target?.name,
                        targetName = SettingsTarget.PROFILE_DISPLAY_NAME_FIRST.name,
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    SwitchRow(
                        title = stringResource(R.string.settings_show_redacted_messages),
                        subtitle = stringResource(R.string.settings_show_redacted_messages_desc),
                        checked = settings.showRedactedMessages,
                        onCheckedChange = onShowRedactedMessages,
                        switchTag = "settings_switch_show_redacted_messages",
                        requestedTarget = target?.name,
                        targetName = SettingsTarget.DELETED_MESSAGES.name,
                    )
                    DeletedMessageExample(settings.showRedactedMessages, Modifier.padding(horizontal = 16.dp))
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    SwitchRow(
                        title = stringResource(R.string.settings_reveal_same_color_irc_text),
                        subtitle = stringResource(R.string.settings_reveal_same_color_irc_text_desc),
                        checked = settings.revealSameColorIrcText,
                        onCheckedChange = onRevealSameColorIrcText,
                        switchTag = "settings_switch_reveal_same_color_irc_text",
                        requestedTarget = target?.name,
                        targetName = SettingsTarget.REVEAL_SAME_COLOR_IRC_TEXT.name,
                    )
                }

                SettingsGroup(title = stringResource(R.string.settings_appearance_chat_list_section)) {
                    SwitchRow(
                        title = stringResource(R.string.settings_chat_list_messages_only),
                        subtitle = stringResource(R.string.settings_chat_list_messages_only_desc),
                        checked = settings.chatListMessagesOnly,
                        onCheckedChange = onChatListMessagesOnly,
                        switchTag = "settings_switch_chat_list_messages_only",
                        requestedTarget = target?.name,
                        targetName = SettingsTarget.CHAT_LIST_MESSAGES_ONLY.name,
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    SettingsNavigationRow(
                        title = stringResource(R.string.settings_chat_list_swipe),
                        summary = stringResource(R.string.settings_chat_list_swipe_desc),
                        value = chatListSwipeActionLabel(settings.chatListSwipeAction),
                        modifier = Modifier.testTag("settings_chat_list_swipe_picker"),
                        requestedTarget = target?.name,
                        targetName = SettingsTarget.CHAT_LIST_SWIPE.name,
                        onClick = { swipeSheetOpen = true },
                    )
                }

                SettingsGroup {
                    SwitchRow(
                        title = stringResource(R.string.activity_title),
                        subtitle = stringResource(R.string.settings_mentions_desc),
                        checked = settings.mentionsEnabled,
                        onCheckedChange = onMentionsEnabled,
                        switchTag = "settings_mentions_switch",
                        requestedTarget = target?.name,
                        targetName = SettingsTarget.MENTIONS.name,
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    SettingsNavigationRow(
                        title = stringResource(R.string.settings_mentions_location),
                        value = mentionsPlacementLabel(settings.mentionsPlacement),
                        modifier = Modifier.testTag("settings_mentions_location_picker"),
                        enabled = settings.mentionsEnabled,
                        requestedTarget = target?.name,
                        targetName = SettingsTarget.MENTIONS_LOCATION.name,
                        onClick = { mentionsPlacementSheetOpen = true },
                    )
                    if (onEditKeywordHighlightRule != null) {
                        SettingsDivider()
                        SettingsNavigationRow(
                            title = stringResource(R.string.settings_keyword_highlights),
                            icon = Icons.Filled.FormatColorText,
                            summary = stringResource(R.string.settings_keyword_highlights_summary),
                            modifier = Modifier.testTag("keyword_highlight_settings"),
                            requestedTarget = target?.name,
                            targetName = SettingsTarget.KEYWORD_HIGHLIGHTS.name,
                            onClick = { keywordHighlightsOpen = true },
                        )
                    }
                }

                SettingsGroup(title = stringResource(R.string.settings_auto_away_section)) {
                    SwitchRow(
                        title = stringResource(R.string.settings_auto_away),
                        subtitle = stringResource(R.string.settings_auto_away_desc),
                        checked = settings.autoAwayEnabled,
                        onCheckedChange = onAutoAwayEnabled,
                        switchTag = "settings_auto_away_switch",
                        requestedTarget = target?.name,
                        targetName = SettingsTarget.AUTO_AWAY.name,
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    SettingsNavigationRow(
                        title = stringResource(R.string.settings_auto_away_delay),
                        value = pluralStringResource(R.plurals.settings_auto_away_minutes, settings.autoAwayMinutes, settings.autoAwayMinutes),
                        summary =
                            if (settings.autoAwayEnabled) {
                                null
                            } else {
                                stringResource(R.string.settings_auto_away_disabled_explanation)
                            },
                        modifier = Modifier.testTag("settings_auto_away_delay"),
                        enabled = settings.autoAwayEnabled,
                        requestedTarget = target?.name,
                        targetName = SettingsTarget.AUTO_AWAY_DELAY.name,
                        onClick = { awayDelaySheetOpen = true },
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    SettingsNavigationRow(
                        title = stringResource(R.string.settings_auto_away_message_title),
                        value = autoAwayText(settings.autoAwayMessage, defaultAwayMessage),
                        enabled = settings.autoAwayEnabled,
                        summary = if (settings.autoAwayEnabled) null else stringResource(R.string.settings_auto_away_disabled_explanation),
                        modifier = Modifier.testTag("settings_auto_away_message"),
                        requestedTarget = target?.name,
                        targetName = SettingsTarget.AWAY_MESSAGE.name,
                        onClick = { awayMessageDialogOpen = true },
                    )
                }
            }

            ChatSection.COMPOSER -> {
                SettingsGroup {
                    SwitchRow(
                        title = stringResource(R.string.settings_composer_emoji),
                        subtitle = stringResource(R.string.settings_composer_emoji_desc),
                        checked = settings.showComposerEmoji,
                        onCheckedChange = onShowComposerEmoji,
                        switchTag = "settings_switch_composer_emoji",
                        requestedTarget = target?.name,
                        targetName = SettingsTarget.COMPOSER_EMOJI.name,
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    SwitchRow(
                        title = stringResource(R.string.settings_composer_formatting_tools),
                        subtitle = stringResource(R.string.settings_composer_formatting_tools_desc),
                        checked = settings.showComposerFormattingTools,
                        onCheckedChange = onShowComposerFormattingTools,
                        switchTag = "settings_switch_composer_formatting_tools",
                        requestedTarget = target?.name,
                        targetName = SettingsTarget.COMPOSER_FORMATTING.name,
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    SwitchRow(
                        title = stringResource(R.string.settings_voice_message_button),
                        subtitle = stringResource(R.string.settings_voice_message_button_desc),
                        checked = settings.showVoiceMessageButton,
                        onCheckedChange = onShowVoiceMessageButton,
                        switchTag = "settings_switch_voice_message_button",
                        requestedTarget = target?.name,
                        targetName = SettingsTarget.VOICE_MESSAGE_BUTTON.name,
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    SettingsNavigationRow(
                        title = stringResource(R.string.settings_nickname_tap_action),
                        value = nicknameTapActionLabel(settings.nicknameTapAction),
                        summary = stringResource(R.string.settings_nickname_tap_action_desc),
                        modifier = Modifier.testTag("settings_nickname_tap_action"),
                        requestedTarget = target?.name,
                        targetName = SettingsTarget.NICKNAME_TAP_ACTION.name,
                        onClick = { nicknameTapSheetOpen = true },
                    )
                }

                SettingsGroup(title = stringResource(R.string.backup_settings_replies)) {
                    SwitchRow(
                        title = stringResource(R.string.settings_reply_prefix),
                        subtitle = stringResource(R.string.settings_reply_prefix_desc),
                        checked = reply.visibleChannelPrefix,
                        onCheckedChange = onVisibleReplyPrefix,
                        switchTag = "settings_switch_reply_prefix",
                        requestedTarget = target?.name,
                        targetName = SettingsTarget.REPLY_PREFIX.name,
                    )
                    ReplyPrefixExample(reply.visibleChannelPrefix, Modifier.padding(horizontal = 16.dp))
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    SwitchRow(
                        title = stringResource(R.string.settings_swipe_to_reply),
                        subtitle = stringResource(R.string.settings_swipe_to_reply_desc),
                        checked = reply.swipeToReplyEnabled,
                        onCheckedChange = onSwipeToReplyEnabled,
                        switchTag = "settings_switch_swipe_to_reply",
                        requestedTarget = target?.name,
                        targetName = SettingsTarget.SWIPE_TO_REPLY.name,
                    )
                }
            }

            ChatSection.VOICE_AUDIO -> {
                SettingsGroup {
                    SettingsNavigationRow(
                        title = stringResource(R.string.read_aloud_title),
                        summary = stringResource(R.string.read_aloud_settings_summary),
                        value = stringResource(R.string.read_aloud_rate, (readerConfig.options.rate * 100).toInt()),
                        modifier = Modifier.testTag("settings_read_aloud_options"),
                        requestedTarget = target?.name,
                        targetName = SettingsTarget.READ_ALOUD.name,
                        onClick = {
                            onOpenReadAloudOptions()
                            readAloudOptionsOpen = true
                        },
                    )
                }

                SettingsGroup(title = stringResource(R.string.settings_voice_section)) {
                    SettingsNavigationRow(
                        title = stringResource(R.string.settings_voice_quality),
                        value = voiceQualityLabel(voice.quality),
                        summary = voiceQualityDescription(voice.quality),
                        modifier = Modifier.testTag("settings_voice_quality"),
                        requestedTarget = target?.name,
                        targetName = SettingsTarget.VOICE_QUALITY.name,
                        onClick = { qualitySheetOpen = true },
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    SwitchRow(
                        title = stringResource(R.string.settings_voice_noise_reduction),
                        subtitle = stringResource(R.string.settings_voice_noise_reduction_desc),
                        checked = voice.noiseReduction,
                        onCheckedChange = onVoiceNoiseReduction,
                        switchTag = "settings_switch_voice_noise_reduction",
                        requestedTarget = target?.name,
                        targetName = SettingsTarget.VOICE_NOISE_REDUCTION.name,
                    )
                }

                SettingsGroup(title = stringResource(R.string.settings_chat_sounds_playback)) {
                    SwitchRow(
                        title = stringResource(R.string.settings_chat_sounds),
                        subtitle = stringResource(R.string.settings_chat_sounds_desc),
                        checked = settings.chatSoundsEnabled,
                        onCheckedChange = onChatSoundsEnabled,
                        switchTag = "settings_switch_chat_sounds",
                        requestedTarget = target?.name,
                        targetName = SettingsTarget.CHAT_SOUNDS.name,
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    SettingsNavigationRow(
                        title = stringResource(R.string.settings_chat_sounds_configure),
                        summary = stringResource(R.string.settings_chat_sounds_configure_desc),
                        modifier = Modifier.testTag("settings_chat_sounds_configure"),
                        onClick = onOpenChatSounds,
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    SettingsTarget(target?.name, SettingsTarget.AUDIO_CACHE.name) { targetModifier ->
                        SettingsActionRow(
                            title = stringResource(R.string.settings_clear_audio_cache),
                            summary = stringResource(R.string.settings_clear_audio_cache_desc),
                            modifier = targetModifier.testTag("settings_clear_audio_cache"),
                            onClick = onClearAudioCache,
                        )
                    }
                }
            }

            ChatSection.PEOPLE -> {
                SettingsGroup {
                    SettingsNavigationRow(
                        icon = Icons.Outlined.PersonOutline,
                        title = stringResource(R.string.settings_friends),
                        value = pluralStringResource(R.plurals.settings_nick_count, settings.friends.size, settings.friends.size),
                        modifier = Modifier.testTag("settings_friends"),
                        requestedTarget = target?.name,
                        targetName = SettingsTarget.FRIENDS.name,
                        onClick = onOpenFriends,
                    )
                    SettingsNavigationRow(
                        icon = Icons.Outlined.Block,
                        title = stringResource(R.string.settings_fools),
                        value = formatSettingsCount(settings.fools.size + settings.foolAccounts.values.sumOf { it.size }),
                        modifier = Modifier.testTag("settings_fools"),
                        requestedTarget = target?.name,
                        targetName = SettingsTarget.FOOLS.name,
                        onClick = onOpenFools,
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    SettingsNavigationRow(
                        title = stringResource(R.string.settings_fools_mode),
                        summary = stringResource(R.string.settings_fools_mode_desc),
                        value = stringResource(foolVisibilityLabel(settings.foolsMode)),
                        modifier = Modifier.testTag("settings_fools_mode_picker"),
                        requestedTarget = target?.name,
                        targetName = SettingsTarget.FOOLS_MODE.name,
                        onClick = { foolsSheetOpen = true },
                    )
                }
            }
        }
    }
    if (readAloudOptionsOpen) {
        ReadAloudVoiceOptions(
            config = readerConfig,
            voices = readerVoices,
            onSave = onSaveReadAloudOptions,
            onPreview = onPreviewReadAloud,
            onDismiss = {
                readAloudOptionsOpen = false
                onStopReadAloudPreview()
            },
            onStopPreview = onStopReadAloudPreview,
            onReloadVoices = onOpenReadAloudOptions,
            previewing = readerState.previewing,
            error = readerState.error,
        )
    }
    if (awayMessageDialogOpen) {
        AutoAwayMessageDialog(
            initial = settings.autoAwayMessage,
            placeholder = defaultAwayMessage,
            onSave = {
                onAutoAwayMessage(it)
                awayMessageDialogOpen = false
            },
            onDismiss = { awayMessageDialogOpen = false },
        )
    }
    if (nicknameTapSheetOpen) {
        SingleChoiceSheet(
            title = stringResource(R.string.settings_nickname_tap_action),
            selected = settings.nicknameTapAction,
            options =
                NicknameTapAction.entries.map { action ->
                    ChoiceOption(
                        action,
                        nicknameTapActionLabel(action),
                        tag = "settings_nickname_tap_${action.name.lowercase()}",
                    )
                },
            onSelect = onNicknameTapAction,
            onDismiss = { nicknameTapSheetOpen = false },
            tag = "settings_nickname_tap_sheet",
        )
    }
    if (presenceSheetOpen) {
        SingleChoiceSheet(
            title = stringResource(R.string.settings_presence_title),
            selected = settings.presenceMode,
            options =
                PresenceMode.entries.map { mode ->
                    ChoiceOption(
                        mode,
                        stringResource(presenceModeLabel(mode)),
                        stringResource(presenceModeDescription(mode)),
                        "settings_presence_mode_${mode.name.lowercase()}",
                    )
                },
            onSelect = onPresenceMode,
            onDismiss = { presenceSheetOpen = false },
            tag = "settings_presence_sheet",
            dismissOnSelect = false,
            preview = { PresenceExample(settings.presenceMode, settings.customPresenceKinds) },
            footer = {
                if (settings.presenceMode == PresenceMode.CUSTOM) {
                    PresenceKindChoices(settings.customPresenceKinds, onCustomPresenceKind, "settings_presence_custom")
                }
            },
        )
    }
    if (swipeSheetOpen) {
        SingleChoiceSheet(
            title = stringResource(R.string.settings_chat_list_swipe),
            selected = settings.chatListSwipeAction,
            options =
                ChatListSwipeAction.entries.map { action ->
                    ChoiceOption(
                        action,
                        chatListSwipeActionLabel(action),
                        tag = "settings_chat_list_swipe_${action.name.lowercase()}",
                    )
                },
            onSelect = onChatListSwipeAction,
            onDismiss = { swipeSheetOpen = false },
            tag = "settings_chat_list_swipe_sheet",
            dismissOnSelect = false,
            preview = { ChatListSwipeExample(settings.chatListSwipeAction) },
        )
    }
    if (mentionsPlacementSheetOpen) {
        SingleChoiceSheet(
            title = stringResource(R.string.settings_mentions_location),
            selected = settings.mentionsPlacement,
            options =
                MentionsPlacement.entries.map { placement ->
                    ChoiceOption(
                        placement,
                        mentionsPlacementLabel(placement),
                        tag = "settings_mentions_location_${placement.name.lowercase()}",
                    )
                },
            onSelect = onMentionsPlacement,
            onDismiss = { mentionsPlacementSheetOpen = false },
            tag = "settings_mentions_location_sheet",
            dismissOnSelect = false,
            preview = { MentionsPlacementExample(settings.mentionsPlacement) },
        )
    }
    if (awayDelaySheetOpen) {
        SingleChoiceSheet(
            title = stringResource(R.string.settings_auto_away_delay),
            selected = settings.autoAwayMinutes,
            options =
                AUTO_AWAY_MINUTE_CHOICES.map { minutes ->
                    ChoiceOption(
                        minutes,
                        pluralStringResource(R.plurals.settings_auto_away_minutes, minutes, minutes),
                        tag = "settings_auto_away_minutes_$minutes",
                    )
                },
            onSelect = onAutoAwayMinutes,
            onDismiss = { awayDelaySheetOpen = false },
            tag = "settings_auto_away_delay_sheet",
        )
    }
    if (foolsSheetOpen) {
        SingleChoiceSheet(
            title = stringResource(R.string.settings_fools_mode),
            selected = settings.foolsMode,
            options =
                listOf(
                    ChoiceOption(FoolsMode.DIMMED, stringResource(R.string.settings_fools_dimmed), stringResource(R.string.settings_fools_dimmed_desc), "settings_fools_mode_dimmed"),
                    ChoiceOption(FoolsMode.BLUR, stringResource(R.string.settings_fools_blur), stringResource(R.string.settings_fools_blur_desc), "settings_fools_mode_blur"),
                    ChoiceOption(FoolsMode.COLLAPSE, stringResource(R.string.settings_fools_collapse), stringResource(R.string.settings_fools_collapse_desc), "settings_fools_mode_collapse"),
                    ChoiceOption(FoolsMode.HIDE, stringResource(R.string.settings_fools_hide), stringResource(R.string.settings_fools_hide_desc), "settings_fools_mode_hide"),
                ),
            onSelect = onFoolsMode,
            onDismiss = { foolsSheetOpen = false },
            tag = "settings_fools_mode_sheet",
            dismissOnSelect = false,
            preview = {
                Text(stringResource(R.string.settings_fool_global_scope))
                FoolVisibilityExample(settings.foolsMode)
            },
        )
    }
    if (qualitySheetOpen) {
        SingleChoiceSheet(
            title = stringResource(R.string.settings_voice_quality),
            selected = voice.quality,
            options = VoiceRecordingQuality.entries.map { ChoiceOption(it, voiceQualityLabel(it), voiceQualityDescription(it), "settings_voice_quality_${it.name.lowercase()}") },
            onSelect = onVoiceQuality,
            onDismiss = { qualitySheetOpen = false },
            tag = "settings_voice_quality_sheet",
        )
    }
}

private enum class ChatSection(
    val title: Int,
    val icon: ImageVector,
    val tag: String,
    val statusLabel: Int,
) {
    CONVERSATION(R.string.settings_conversation_section, Icons.Outlined.Forum, "chat_settings_conversation", R.string.settings_presence_title),
    COMPOSER(R.string.settings_composer_section, Icons.Outlined.Edit, "chat_settings_composer", R.string.settings_nickname_tap_action),
    VOICE_AUDIO(R.string.settings_voice_audio_section, Icons.Outlined.Mic, "chat_settings_voice_audio", R.string.settings_voice_quality),
    PEOPLE(R.string.settings_people, Icons.Outlined.PeopleOutline, "chat_settings_people", R.string.settings_fools_mode),
}

private fun SettingsTarget?.chatSection(): ChatSection? =
    when (this) {
        SettingsTarget.CHAT,
        SettingsTarget.PRESENCE,
        SettingsTarget.MODE_CHANGES,
        SettingsTarget.PROFILE_DISPLAY_NAME_FIRST,
        SettingsTarget.DELETED_MESSAGES,
        SettingsTarget.REVEAL_SAME_COLOR_IRC_TEXT,
        SettingsTarget.CHAT_LIST_MESSAGES_ONLY,
        SettingsTarget.CHAT_LIST_SWIPE,
        SettingsTarget.MENTIONS,
        SettingsTarget.MENTIONS_LOCATION,
        SettingsTarget.KEYWORD_HIGHLIGHTS,
        SettingsTarget.AUTO_AWAY,
        SettingsTarget.AUTO_AWAY_DELAY,
        SettingsTarget.AWAY_MESSAGE,
        -> ChatSection.CONVERSATION

        SettingsTarget.COMPOSER_EMOJI,
        SettingsTarget.COMPOSER_FORMATTING,
        SettingsTarget.VOICE_MESSAGE_BUTTON,
        SettingsTarget.NICKNAME_TAP_ACTION,
        SettingsTarget.REPLY_PREFIX,
        SettingsTarget.SWIPE_TO_REPLY,
        -> ChatSection.COMPOSER

        SettingsTarget.READ_ALOUD,
        SettingsTarget.VOICE_QUALITY,
        SettingsTarget.VOICE_NOISE_REDUCTION,
        SettingsTarget.CHAT_SOUNDS,
        SettingsTarget.AUDIO_CACHE,
        -> ChatSection.VOICE_AUDIO

        SettingsTarget.FRIENDS,
        SettingsTarget.FOOLS,
        SettingsTarget.FOOLS_MODE,
        -> ChatSection.PEOPLE

        else -> null
    }

@Composable
private fun nicknameTapActionLabel(action: NicknameTapAction): String =
    stringResource(
        when (action) {
            NicknameTapAction.MENTION -> R.string.settings_nickname_tap_mention
            NicknameTapAction.USER_MENU -> R.string.settings_nickname_tap_user_menu
        },
    )

@Composable
private fun chatListSwipeActionLabel(action: ChatListSwipeAction): String =
    stringResource(
        when (action) {
            ChatListSwipeAction.ARCHIVE -> R.string.chatlist_archive
            ChatListSwipeAction.MARK_READ -> R.string.chatlist_mark_read
            ChatListSwipeAction.MUTE -> R.string.settings_chat_list_swipe_mute
            ChatListSwipeAction.PIN -> R.string.settings_chat_list_swipe_pin
            ChatListSwipeAction.DELETE -> R.string.action_delete
            ChatListSwipeAction.NONE -> R.string.settings_chat_list_swipe_none
        },
    )

@Composable
private fun mentionsPlacementLabel(placement: MentionsPlacement): String =
    stringResource(
        when (placement) {
            MentionsPlacement.DRAWER -> R.string.settings_mentions_drawer
            MentionsPlacement.CHAT_LIST -> R.string.settings_mentions_chat_list
            MentionsPlacement.FOLDER_TAB -> R.string.settings_mentions_folder_tab
        },
    )

@Composable
private fun voiceQualityLabel(quality: VoiceRecordingQuality): String =
    stringResource(
        when (quality) {
            VoiceRecordingQuality.DATA_SAVER -> R.string.settings_voice_quality_data_saver
            VoiceRecordingQuality.BALANCED -> R.string.settings_voice_quality_balanced
            VoiceRecordingQuality.HIGH -> R.string.settings_voice_quality_high
        },
    )

@Composable
private fun voiceQualityDescription(quality: VoiceRecordingQuality): String =
    stringResource(
        when (quality) {
            VoiceRecordingQuality.DATA_SAVER -> R.string.settings_voice_quality_data_saver_desc
            VoiceRecordingQuality.BALANCED -> R.string.settings_voice_quality_balanced_desc
            VoiceRecordingQuality.HIGH -> R.string.settings_voice_quality_high_desc
        },
    )

/** Blank keeps the localized default, which the field advertises as its placeholder. */
@Composable
private fun AutoAwayMessageDialog(
    initial: String,
    placeholder: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_auto_away_message_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    colors = readableOutlinedTextFieldColors(),
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    placeholder = { Text(placeholder) },
                    supportingText = { Text(stringResource(R.string.settings_auto_away_message_hint)) },
                    modifier = Modifier.fillMaxWidth().testTag("settings_auto_away_message_field"),
                )
            }
        },
        confirmButton = {
            TextButton(
                colors = readableTextButtonColors(),
                onClick = { onSave(text) },
                modifier = Modifier.testTag("settings_auto_away_message_save"),
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(colors = readableTextButtonColors(), onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
        modifier = Modifier.testTag("settings_auto_away_message_dialog"),
    )
}

@Preview
@Composable
private fun ChatSettingsPreview() {
    MotdTheme {
        ChatSettingsContent(
            settings = Settings(friends = setOf("alice"), fools = setOf("bob", "carol")),
            reply = ReplyConfig(),
            contentPreviews = ContentPreviewConfig(),
            voice = VoiceConfig(),
            avatars = AvatarConfig(),
            onBack = {},
            onOpenFriends = {},
            onOpenFools = {},
            onOpenDirectConnections = {},
            onPresenceMode = {},
            onShowRedactedMessages = {},
            onRevealSameColorIrcText = {},
            onChatListMessagesOnly = {},
            onChatListSwipeAction = {},
            onAutoAwayEnabled = {},
            onAutoAwayMinutes = {},
            onAutoAwayMessage = {},
            onFoolsMode = {},
            onShowComposerEmoji = {},
            onShowComposerFormattingTools = {},
            onShowVoiceMessageButton = {},
            onNicknameTapAction = {},
            onProfileDisplayNameFirst = {},
            onChatSoundsEnabled = {},
            onVisibleReplyPrefix = {},
            onSwipeToReplyEnabled = {},
            onShowImages = {},
            onShowLinkPreviews = {},
            onAutoLoadOnUnmetered = {},
            onAutoLoadOnMetered = {},
            onShowSharedAvatars = {},
            onVoiceEncryptionDefault = {},
            onClearAudioCache = {},
            onVoiceQuality = {},
            onVoiceNoiseReduction = {},
            readerConfig = ReadAloudSelection(),
            readerState = ReadAloudState(),
            readerVoices = ReadAloudVoices(),
            onOpenReadAloudOptions = {},
            onSaveReadAloudOptions = {},
            onPreviewReadAloud = {},
            onStopReadAloudPreview = {},
        )
    }
}
