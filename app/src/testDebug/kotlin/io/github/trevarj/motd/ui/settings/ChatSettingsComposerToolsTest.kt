package io.github.trevarj.motd.ui.settings

import android.content.Context
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.github.trevarj.motd.UiDispatcherResetRule
import io.github.trevarj.motd.audio.ReadAloudConfig
import io.github.trevarj.motd.audio.ReadAloudPrefs
import io.github.trevarj.motd.audio.ReadAloudSelection
import io.github.trevarj.motd.audio.ReadAloudState
import io.github.trevarj.motd.audio.ReadAloudVoice
import io.github.trevarj.motd.audio.ReadAloudVoices
import io.github.trevarj.motd.audio.VoiceConfig
import io.github.trevarj.motd.avatar.AvatarConfig
import io.github.trevarj.motd.data.db.MotdDatabase
import io.github.trevarj.motd.data.prefs.ChatListSwipeAction
import io.github.trevarj.motd.data.prefs.ContentPreviewConfig
import io.github.trevarj.motd.data.prefs.MentionsPlacement
import io.github.trevarj.motd.data.prefs.NicknameTapAction
import io.github.trevarj.motd.data.prefs.ReplyConfig
import io.github.trevarj.motd.data.prefs.Settings
import io.github.trevarj.motd.data.prefs.UiIconSet
import io.github.trevarj.motd.testing.ReadAloudHarness
import io.github.trevarj.motd.ui.nav.SettingsTarget
import io.github.trevarj.motd.ui.theme.MotdTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class ChatSettingsComposerToolsTest {
    @get:Rule(order = 1)
    val uiDispatcher = UiDispatcherResetRule()

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun composerAndReplySwitchesRenderAndDispatchIndependently() {
        var emoji: Boolean? = null
        var formatting: Boolean? = null
        var exits = 0
        lateinit var backDispatcher: OnBackPressedDispatcher
        val settings = mutableStateOf(Settings(showComposerEmoji = false, showComposerFormattingTools = true))
        val reply = mutableStateOf(ReplyConfig())
        compose.setContent {
            backDispatcher = requireNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            MotdTheme(dynamicColor = false, uiIconSet = UiIconSet.LUCIDE) {
                ChatSettingsContent(
                    settings = settings.value,
                    reply = reply.value,
                    contentPreviews = ContentPreviewConfig(),
                    voice = VoiceConfig(),
                    avatars = AvatarConfig(),
                    onBack = { exits++ },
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
                    onShowComposerEmoji = { emoji = it },
                    onShowComposerFormattingTools = { formatting = it },
                    onShowVoiceMessageButton = { settings.value = settings.value.copy(showVoiceMessageButton = it) },
                    onNicknameTapAction = { settings.value = settings.value.copy(nicknameTapAction = it) },
                    onProfileDisplayNameFirst = { settings.value = settings.value.copy(profileDisplayNameFirst = it) },
                    onChatSoundsEnabled = {},
                    onVisibleReplyPrefix = { reply.value = reply.value.copy(visibleChannelPrefix = it) },
                    onSwipeToReplyEnabled = { reply.value = reply.value.copy(swipeToReplyEnabled = it) },
                    onShowImages = {},
                    onShowLinkPreviews = {},
                    onAutoLoadOnUnmetered = {},
                    onAutoLoadOnMetered = {},
                    onShowSharedAvatars = {},
                    onVoiceEncryptionDefault = {},
                    onVoiceQuality = {},
                    onVoiceNoiseReduction = {},
                    onClearAudioCache = {},
                    readerConfig = ReadAloudSelection(),
                    readerState = ReadAloudState(),
                    readerVoices = ReadAloudVoices(),
                    onOpenReadAloudOptions = {},
                    onSaveReadAloudOptions = {},
                    onPreviewReadAloud = {},
                    onStopReadAloudPreview = {},
                    onEditKeywordHighlightRule = { _, _ -> true },
                )
            }
        }

        val conversation = compose.onNodeWithTag("chat_settings_conversation")
        conversation.performScrollTo().performClick()
        compose.onNodeWithTag("settings_presence_picker").assertIsDisplayed()
        compose.onNodeWithTag("settings_switch_direct_media_proxied", useUnmergedTree = true).assertDoesNotExist()
        val displayNamesFirst = compose.onNodeWithText("Display names first")
        displayNamesFirst.performScrollTo().assertIsOff().performClick()
        displayNamesFirst.assertIsOn().performClick()
        displayNamesFirst.assertIsOff()

        val keywords = compose.onNodeWithTag("keyword_highlight_settings")
        keywords.performScrollTo().performClick()
        compose.onNodeWithTag("keyword_highlight_add").assertIsDisplayed()
        compose.runOnIdle { backDispatcher.onBackPressed() }
        keywords.assertExists()
        compose.onNodeWithTag("settings_back").performClick()
        conversation.assertIsDisplayed()

        val composer = compose.onNodeWithTag("chat_settings_composer")
        composer.performScrollTo().performClick()
        compose
            .onNodeWithText("Emoji tool")
            .performScrollTo()
            .assertIsOff()
            .performClick()
        compose
            .onNodeWithText("Formatting tools")
            .performScrollTo()
            .assertIsOn()
            .performClick()
        compose
            .onNodeWithText("Show voice-message button")
            .performScrollTo()
            .assertIsOn()
            .performClick()
        compose.onNodeWithText("Show voice-message button").assertIsOff()
        compose.onNodeWithTag("settings_nickname_tap_action").performScrollTo().performClick()
        compose.onNodeWithTag("settings_nickname_tap_mention").assertIsSelected()
        compose.onNodeWithTag("settings_nickname_tap_user_menu").performClick()
        compose.runOnIdle { assertEquals(NicknameTapAction.USER_MENU, settings.value.nicknameTapAction) }
        compose.onNodeWithTag("settings_nickname_tap_action").performScrollTo().performClick()
        compose.onNodeWithTag("settings_nickname_tap_user_menu").assertIsSelected()
        compose.onNodeWithTag("settings_nickname_tap_mention").performClick()
        compose.runOnIdle { assertEquals(NicknameTapAction.MENTION, settings.value.nicknameTapAction) }
        compose
            .onNodeWithText("Visible reply prefix")
            .performScrollTo()
            .assertIsOff()
            .performClick()
        compose
            .onNodeWithText("Swipe to reply")
            .performScrollTo()
            .assertIsOn()
            .performClick()

        compose.onNodeWithText("Visible reply prefix").assertIsOn()
        compose.onNodeWithText("Swipe to reply").assertIsOff()
        compose.runOnIdle { backDispatcher.onBackPressed() }
        composer.assertIsDisplayed()
        compose.onNodeWithTag("settings_back").performClick()

        compose.runOnIdle {
            assertEquals(1, exits)
            assertEquals(true, emoji)
            assertEquals(false, formatting)
        }
    }

    @Test
    @Config(qualifiers = "w320dp-h360dp")
    fun chatSoundSettingsNavigationIsAvailableWithMasterOffAndBackRestoresDirectoryScroll() {
        var opened = false
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                ChatSettingsContent(
                    settings = Settings(chatSoundsEnabled = false),
                    reply = ReplyConfig(),
                    contentPreviews = ContentPreviewConfig(),
                    voice = VoiceConfig(),
                    avatars = AvatarConfig(),
                    onBack = {},
                    onOpenFriends = {},
                    onOpenFools = {},
                    onOpenDirectConnections = {},
                    onOpenChatSounds = { opened = true },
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
                    onVoiceQuality = {},
                    onVoiceNoiseReduction = {},
                    onClearAudioCache = {},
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
        val people = compose.onNodeWithTag("chat_settings_people")
        val startingTop = people.getUnclippedBoundsInRoot().top
        people.performScrollTo()
        val audio = compose.onNodeWithTag("chat_settings_voice_audio").performScrollTo()
        val scrolledTop = people.getUnclippedBoundsInRoot().top
        assertTrue(scrolledTop < startingTop)
        audio.performClick()
        compose.onNodeWithTag("settings_chat_sounds_configure").performScrollTo().performClick()
        compose.runOnIdle { assertTrue(opened) }
        compose.onNodeWithTag("settings_back").performClick()
        assertEquals(scrolledTop, people.getUnclippedBoundsInRoot().top)
    }

    @Test
    fun chatListPreviewSwitchAndSwipePickerDispatchIndependently() {
        val settings = mutableStateOf(Settings())
        val selections = mutableListOf<ChatListSwipeAction>()
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                ChatSettingsContent(
                    settings = settings.value,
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
                    onRevealSameColorIrcText = { settings.value = settings.value.copy(revealSameColorIrcText = it) },
                    onChatListMessagesOnly = { settings.value = settings.value.copy(chatListMessagesOnly = it) },
                    onChatListSwipeAction = {
                        selections += it
                        settings.value = settings.value.copy(chatListSwipeAction = it)
                    },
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
                    onVoiceQuality = {},
                    onVoiceNoiseReduction = {},
                    onClearAudioCache = {},
                    readerConfig = ReadAloudSelection(),
                    readerState = ReadAloudState(),
                    readerVoices = ReadAloudVoices(),
                    onOpenReadAloudOptions = {},
                    onSaveReadAloudOptions = {},
                    onPreviewReadAloud = {},
                    onStopReadAloudPreview = {},
                    target = SettingsTarget.CHAT_LIST_SWIPE,
                )
            }
        }

        compose.onNodeWithTag("settings_chat_list_swipe_picker").assertIsDisplayed()
        val previewSwitch = compose.onNodeWithTag("settings_switch_chat_list_messages_only_row").performScrollTo()
        previewSwitch.assertIsOn().performClick().assertIsOff()

        val revealSwitch = compose.onNodeWithTag("settings_switch_reveal_same_color_irc_text_row").performScrollTo()
        revealSwitch.assertIsOff().performClick().assertIsOn()
        previewSwitch
            .performScrollTo()
            .assertIsOff()
            .performClick()
            .assertIsOn()

        var selected = ChatListSwipeAction.ARCHIVE
        compose.onNodeWithTag("settings_chat_list_swipe_picker").performScrollTo().performClick()
        ChatListSwipeAction.entries.forEach { action ->
            val options = compose.onNodeWithTag("settings_chat_list_swipe_sheet_options")
            options.performScrollToNode(hasTestTag("settings_chat_list_swipe_${selected.name.lowercase()}"))
            compose.onNodeWithTag("settings_chat_list_swipe_${selected.name.lowercase()}").assertIsSelected()
            options.performScrollToNode(hasTestTag("settings_chat_list_swipe_${action.name.lowercase()}"))
            compose.onNodeWithTag("settings_chat_list_swipe_${action.name.lowercase()}").performClick().assertIsSelected()
            compose.onNodeWithTag("settings_chat_list_swipe_sheet").assertIsDisplayed()
            options.performScrollToNode(hasTestTag("swipe_example_${action.name.lowercase()}"))
            compose.onNodeWithTag("swipe_example_${action.name.lowercase()}").assertExists()
            selected = action
        }
        compose.runOnIdle { assertEquals(ChatListSwipeAction.entries.toList(), selections) }
    }

    @Test
    fun targetedMentionsPlacementRequiresEnabledMentionsAndBackExitsDirectly() {
        val settings = mutableStateOf(Settings(mentionsEnabled = false))
        var exits = 0
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                ChatSettingsContent(
                    settings = settings.value,
                    reply = ReplyConfig(),
                    contentPreviews = ContentPreviewConfig(),
                    voice = VoiceConfig(),
                    avatars = AvatarConfig(),
                    onBack = { exits++ },
                    onOpenFriends = {},
                    onOpenFools = {},
                    onOpenDirectConnections = {},
                    onPresenceMode = {},
                    onShowRedactedMessages = {},
                    onRevealSameColorIrcText = {},
                    onChatListMessagesOnly = {},
                    onChatListSwipeAction = {},
                    onMentionsEnabled = { settings.value = settings.value.copy(mentionsEnabled = it) },
                    onMentionsPlacement = { settings.value = settings.value.copy(mentionsPlacement = it) },
                    target = SettingsTarget.MENTIONS_LOCATION,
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
                    onVoiceQuality = {},
                    onVoiceNoiseReduction = {},
                    onClearAudioCache = {},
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

        compose
            .onNodeWithTag("settings_mentions_switch_row")
            .performScrollTo()
            .assertIsOff()
            .performClick()
        compose.onNodeWithTag("settings_mentions_location_picker").performScrollTo().performClick()
        compose.onNodeWithTag("settings_mentions_location_sheet_options").performScrollToNode(hasTestTag("settings_mentions_location_folder_tab"))
        compose.onNodeWithTag("settings_mentions_location_folder_tab").performClick().assertIsSelected()
        compose.onNodeWithTag("settings_mentions_location_sheet_options").performScrollToNode(hasTestTag("mentions_example_folder_tab"))
        compose.onNodeWithTag("mentions_example_folder_tab").assertExists()
        val sheet = hasTestTag("settings_mentions_location_sheet")
        compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss) and (sheet or hasAnyAncestor(sheet)), useUnmergedTree = true)[0].performSemanticsAction(SemanticsActions.Dismiss)
        compose.runOnIdle {
            assertEquals(true, settings.value.mentionsEnabled)
            assertEquals(MentionsPlacement.FOLDER_TAB, settings.value.mentionsPlacement)
        }

        compose
            .onNodeWithTag("settings_mentions_switch_row")
            .performScrollTo()
            .assertIsOn()
            .performClick()
        compose.onNodeWithTag("settings_mentions_location_picker").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithTag("settings_back").performClick()
        compose.runOnIdle {
            assertEquals(1, exits)
            assertEquals(MentionsPlacement.FOLDER_TAB, settings.value.mentionsPlacement)
        }
    }

    @Test
    fun installedVoiceSpeedAndPitchSaveAndPreviewFromOrdinarySettingsWithoutChatOptIn() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db =
            Room
                .inMemoryDatabaseBuilder(context, MotdDatabase::class.java)
                .allowMainThreadQueries()
                .setQueryExecutor { it.run() }
                .setTransactionExecutor { it.run() }
                .build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val reader = ReadAloudHarness(context, db, scope)
        val original = runBlocking { reader.prefs.systemConfig.first() }
        runBlocking { reader.prefs.replaceSystem(ReadAloudConfig()) }
        reader.synth.voices.value = ReadAloudVoices(listOf(ReadAloudVoice("installed-en-US", "Named offline voice", "en-US")))
        val owner =
            object : LifecycleOwner {
                override val lifecycle = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
            }
        val shown = mutableStateOf(true)
        compose.setContent {
            val config by reader.controller.config.collectAsState()
            val playback by reader.controller.state.collectAsState()
            val voices by reader.controller.voices.collectAsState()
            CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                MotdTheme(dynamicColor = false) {
                    if (shown.value) {
                        ChatSettingsContent(
                            settings = Settings(),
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
                            onVoiceQuality = {},
                            onVoiceNoiseReduction = {},
                            onClearAudioCache = {},
                            readerConfig = config,
                            readerState = playback,
                            readerVoices = voices,
                            onOpenReadAloudOptions = reader.controller::openVoiceOptions,
                            onSaveReadAloudOptions = reader.controller::saveVoiceOptions,
                            onPreviewReadAloud = { reader.controller.preview(null, it) },
                            onStopReadAloudPreview = reader.controller::stopPreview,
                            target = SettingsTarget.READ_ALOUD,
                        )
                    }
                }
            }
        }
        try {
            compose.onNodeWithTag("settings_read_aloud_options").performScrollTo().performClick()
            compose.onNodeWithTag("read_aloud_voice").performClick()
            compose.onNodeWithTag("read_aloud_voice_installed-en-US").performClick()
            compose.onNodeWithTag("read_aloud_rate").performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) { it(1.2f) }
            compose.onNodeWithTag("read_aloud_pitch").performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) { it(.8f) }
            compose.onNodeWithTag("read_aloud_gap").performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) { it(600f) }
            compose.onNodeWithTag("read_aloud_save").performScrollTo().performClick()
            compose.waitUntil(5_000) {
                compose.waitForIdle()
                reader.controller.config.value.options.voice == "installed-en-US"
            }
            val saved = runBlocking { ReadAloudPrefs(context).systemConfig.first() }
            assertEquals("installed-en-US", saved.voice)
            assertEquals(1.2f, saved.rate, .01f)
            assertEquals(.8f, saved.pitch, .01f)
            assertEquals(600, saved.gapMs)
            assertTrue(!reader.controller.state.value.enabled && reader.synth.utterances.isEmpty())
            compose.onNodeWithTag("settings_read_aloud_options").performScrollTo().performClick()
            compose
                .onNodeWithTag("read_aloud_rate")
                .performScrollTo()
                .assertContentDescriptionEquals(context.getString(io.github.trevarj.motd.R.string.read_aloud_rate_name))
                .assert(SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.StateDescription, context.getString(io.github.trevarj.motd.R.string.settings_font_size_percent, 120)))
            compose
                .onNodeWithTag("read_aloud_pitch")
                .performScrollTo()
                .assertContentDescriptionEquals(context.getString(io.github.trevarj.motd.R.string.read_aloud_pitch_name))
                .assert(SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.StateDescription, context.getString(io.github.trevarj.motd.R.string.settings_font_size_percent, 80)))
            compose
                .onNodeWithTag("read_aloud_gap")
                .performScrollTo()
                .assertContentDescriptionEquals(context.getString(io.github.trevarj.motd.R.string.read_aloud_gap_name))
                .assert(SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.StateDescription, context.getString(io.github.trevarj.motd.R.string.read_aloud_gap_value, 600)))
            compose.onNodeWithTag("read_aloud_voice").performScrollTo().performClick()
            compose.onNodeWithTag("read_aloud_voice_installed-en-US").assertIsSelected().performClick()
            compose.onNodeWithTag("read_aloud_preview").performScrollTo().performClick()
            compose.waitUntil(5_000) {
                compose.waitForIdle()
                reader.controller.state.value.previewing && reader.output.played.isNotEmpty()
            }
            assertEquals(
                saved,
                reader.synth.selections
                    .single()
                    .options,
            )
            assertTrue(!reader.controller.state.value.enabled && reader.controller.state.value.roomId == null)
            compose.runOnIdle { owner.lifecycle.currentState = Lifecycle.State.STARTED }
            compose.waitUntil(5_000) {
                compose.waitForIdle()
                !reader.controller.state.value.previewing && reader.output.played.none { it.exists() }
            }
            compose.runOnIdle { owner.lifecycle.currentState = Lifecycle.State.RESUMED }
            assertTrue(!reader.controller.state.value.previewing && !reader.controller.state.value.enabled)
            compose.onNodeWithTag("read_aloud_preview").performScrollTo().performClick()
            compose.waitUntil(5_000) { reader.controller.state.value.previewing }
            compose.runOnIdle { shown.value = false }
            compose.waitUntil(5_000) {
                compose.waitForIdle()
                !reader.controller.state.value.previewing && reader.output.played.none { it.exists() }
            }
        } finally {
            compose.runOnIdle {
                reader.controller.stop()
                scope.cancel()
            }
            runBlocking { reader.prefs.replaceSystem(original) }
            compose.waitForIdle()
            db.close()
        }
    }
}
