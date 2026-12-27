package io.github.trevarj.motd.ui.settings

import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import io.github.trevarj.motd.R
import io.github.trevarj.motd.UiDispatcherResetRule
import io.github.trevarj.motd.attachment.AttachmentBackend
import io.github.trevarj.motd.attachment.PasteBackendConfig
import io.github.trevarj.motd.call.CallProvider
import io.github.trevarj.motd.data.prefs.ChannelAutoLoad
import io.github.trevarj.motd.data.prefs.ContentPreviewConfig
import io.github.trevarj.motd.ui.nav.SettingsTarget
import io.github.trevarj.motd.ui.theme.MotdTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SecuritySettingsScreenTest {
    @get:Rule(order = 1)
    val uiDispatcher = UiDispatcherResetRule()

    @get:Rule val compose = createComposeRule()

    @Test
    fun typingSwitchesAreIndependentAndUnavailableProviderLinksToUploads() {
        var state by mutableStateOf(
            SecuritySettingsUiState(uploads = PasteBackendConfig().copy(backend = AttachmentBackend.CATBOX)),
        )
        var uploadsOpened = false
        var directOpened = false
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                SecuritySettingsContent(
                    state = state,
                    onBack = {},
                    onOpenDirectConnections = { directOpened = true },
                    onOpenUploads = { uploadsOpened = true },
                    onHideRecentsPreviews = {},
                    onSendTypingIndicators = { state = state.copy(settings = state.settings.copy(sendTypingIndicators = it)) },
                    onShowTypingIndicators = { state = state.copy(settings = state.settings.copy(showTypingIndicators = it)) },
                    onShowImages = {},
                    onShowLinkPreviews = {},
                    onShowCallCards = {},
                    onSetCallProviderBase = { _, _ -> },
                    onAutoLoadOnUnmetered = {},
                    onAutoLoadOnMetered = {},
                    onUpdateChannelAutoLoad = {},
                    onShowSharedAvatars = {},
                    onVoiceEncryptionDefault = {},
                    onUpdateUploads = {},
                )
            }
        }

        val send = compose.onNodeWithTag("settings_switch_send_typing_indicators_row")
        val show = compose.onNodeWithTag("settings_switch_show_typing_indicators_row")
        send
            .assertIsDisplayed()
            .assertIsOn()
            .performClick()
            .assertIsOff()
        show
            .assertIsDisplayed()
            .assertIsOn()
            .performClick()
            .assertIsOff()
        send.assertIsOff()

        compose.onNodeWithTag("settings_direct_connections").performScrollTo().performClick()
        compose.onNodeWithTag("security_settings_transfers").assertDoesNotExist()
        compose
            .onNodeWithTag("settings_upload_privacy_unavailable")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        compose.runOnIdle {
            assertTrue(directOpened)
            assertTrue(uploadsOpened)
        }
    }

    @Test
    fun uploadPrivacyPanelFollowsProviderAndSearchBackExitsToCaller() {
        val resources = RuntimeEnvironment.getApplication().resources
        var uploads by mutableStateOf(PasteBackendConfig(backend = AttachmentBackend.CRAFTERBIN))
        var target by mutableStateOf<SettingsTarget?>(null)
        var exits = 0
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                SecuritySettingsContent(
                    state = SecuritySettingsUiState(uploads = uploads),
                    target = target,
                    onBack = { exits++ },
                    onOpenDirectConnections = {},
                    onOpenUploads = {},
                    onHideRecentsPreviews = {},
                    onSendTypingIndicators = {},
                    onShowTypingIndicators = {},
                    onShowImages = {},
                    onShowLinkPreviews = {},
                    onShowCallCards = {},
                    onSetCallProviderBase = { _, _ -> },
                    onAutoLoadOnUnmetered = {},
                    onAutoLoadOnMetered = {},
                    onUpdateChannelAutoLoad = {},
                    onShowSharedAvatars = {},
                    onVoiceEncryptionDefault = {},
                    onUpdateUploads = { uploads = it(uploads) },
                )
            }
        }

        val entry = compose.onNodeWithTag("security_settings_transfers")
        val secret = compose.onNodeWithTag("settings_upload_secret_row")
        val expiry = compose.onNodeWithTag("settings_upload_expiry")
        secret.assertDoesNotExist()
        entry.performScrollTo().assertTextContains(resources.getString(R.string.upload_backend_crafterbin)).performClick()
        secret
            .assertIsDisplayed()
            .assertIsOn()
            .performClick()
            .assertIsOff()
        expiry.performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("settings_back").performClick()
        entry.assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(0, exits)
            uploads = uploads.copy(backend = AttachmentBackend.LITTERBOX)
            target = SettingsTarget.UPLOAD_PRIVACY
        }

        entry.assertDoesNotExist()
        compose.onNodeWithTag("settings_target_highlight_UPLOAD_PRIVACY", useUnmergedTree = true).assertIsDisplayed()
        secret.assertDoesNotExist()
        expiry.assertDoesNotExist()
        val twelveHours = resources.getQuantityString(R.plurals.settings_upload_expiry_hours, 12, 12)
        compose
            .onNodeWithText(twelveHours)
            .performScrollTo()
            .performClick()
            .assertIsSelected()
        compose.runOnIdle { assertEquals("12h", uploads.litterboxExpiry) }
        compose.onNodeWithTag("settings_back").performClick()
        compose.runOnIdle { assertEquals(1, exits) }
    }

    @Test
    fun remoteContentPreservesLoadingDependenciesAndVoiceInviteGate() {
        val resources = RuntimeEnvironment.getApplication().resources
        lateinit var backDispatcher: OnBackPressedDispatcher
        var voiceInvitesEnabled by mutableStateOf(false)
        var previews by mutableStateOf(
            ContentPreviewConfig(
                showImages = true,
                autoLoadOnUnmetered = false,
                autoLoadOnMetered = true,
                showLinkPreviews = true,
                showCallCards = false,
            ),
        )
        compose.setContent {
            backDispatcher = requireNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            MotdTheme(dynamicColor = false) {
                SecuritySettingsContent(
                    state = SecuritySettingsUiState(contentPreviews = previews),
                    voiceInvitesEnabled = voiceInvitesEnabled,
                    onBack = {},
                    onOpenDirectConnections = {},
                    onOpenUploads = {},
                    onHideRecentsPreviews = {},
                    onSendTypingIndicators = {},
                    onShowTypingIndicators = {},
                    onShowImages = { previews = previews.copy(showImages = it) },
                    onShowLinkPreviews = {},
                    onShowCallCards = { previews = previews.copy(showCallCards = it) },
                    onSetCallProviderBase = { _, _ -> },
                    onAutoLoadOnUnmetered = {},
                    onAutoLoadOnMetered = {},
                    onUpdateChannelAutoLoad = {},
                    onShowSharedAvatars = {},
                    onVoiceEncryptionDefault = {},
                    onUpdateUploads = {},
                )
            }
        }

        val entry = compose.onNodeWithTag("security_settings_remote_content")
        val images = compose.onNodeWithTag("settings_switch_show_images_row")
        val unmetered = compose.onNodeWithTag("settings_switch_auto_media_unmetered_row")
        val metered = compose.onNodeWithTag("settings_switch_auto_media_metered_row")
        val disabled = resources.getString(R.string.settings_media_disabled_explanation)

        compose.onNodeWithTag("settings_switch_voice_encryption_row").performScrollTo().assertIsOff()
        images.assertDoesNotExist()
        entry.performScrollTo().performClick()
        unmetered.assertIsOff()
        metered.assertIsOn()
        images.assertIsOn().performClick()
        unmetered.assertIsNotEnabled().assertTextContains(disabled)
        metered.assertIsNotEnabled().assertTextContains(disabled)
        images.performClick()
        metered.assertIsOn()
        compose.onNodeWithTag("settings_switch_show_link_previews_row").assertIsOn()
        compose.onNodeWithTag("settings_switch_show_shared_avatars_row").assertIsOn()

        val cards = compose.onNodeWithTag("settings_switch_show_call_cards_row")
        val providers = compose.onNodeWithText(resources.getString(R.string.settings_call_providers))
        cards.assertDoesNotExist()
        providers.assertDoesNotExist()

        compose.runOnIdle { voiceInvitesEnabled = true }
        providers.assertExists()
        cards
            .performScrollTo()
            .assertIsOff()
            .performClick()
            .assertIsOn()

        compose.runOnIdle { voiceInvitesEnabled = false }
        cards.assertDoesNotExist()
        providers.assertDoesNotExist()
        compose.onNodeWithTag("settings_switch_show_link_previews_row").assertIsOn()

        compose.runOnIdle { voiceInvitesEnabled = true }
        cards.assertIsOn()

        compose.runOnIdle { backDispatcher.onBackPressed() }
        entry.assertIsDisplayed()
        images.assertDoesNotExist()
    }

    @Test
    fun channelSearchTargetEditsOnlyChannelDownloadsAndRetainsDisabledChoices() {
        val resources = RuntimeEnvironment.getApplication().resources
        val initial = ContentPreviewConfig(autoLoadOnMetered = false, showLinkPreviews = false)
        var previews by mutableStateOf(initial)
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                SecuritySettingsContent(
                    state = SecuritySettingsUiState(contentPreviews = previews),
                    target = SettingsTarget.CHANNEL_AUTO_LOAD,
                    onBack = {},
                    onOpenDirectConnections = {},
                    onOpenUploads = {},
                    onHideRecentsPreviews = {},
                    onSendTypingIndicators = {},
                    onShowTypingIndicators = {},
                    onShowImages = { previews = previews.copy(showImages = it) },
                    onShowLinkPreviews = {},
                    onShowCallCards = {},
                    onSetCallProviderBase = { _, _ -> },
                    onAutoLoadOnUnmetered = {},
                    onAutoLoadOnMetered = {},
                    onUpdateChannelAutoLoad = { previews = previews.copy(channelAutoLoad = it(previews.channelAutoLoad)) },
                    onShowSharedAvatars = {},
                    onVoiceEncryptionDefault = {},
                    onUpdateUploads = {},
                )
            }
        }

        val master = compose.onNodeWithTag("settings_target_highlight_CHANNEL_AUTO_LOAD", useUnmergedTree = true)
        val images = compose.onNodeWithText(resources.getString(R.string.settings_channel_images))
        val videos = compose.onNodeWithText(resources.getString(R.string.settings_channel_videos))
        val limit = compose.onNodeWithTag("settings_channel_limit")
        master.assertIsDisplayed()
        images.assertIsOn().assertIsNotEnabled()
        videos.assertIsOff().assertIsNotEnabled()
        limit.assertIsNotEnabled().assertTextContains(resources.getString(R.string.settings_channel_limit_mb, 5))
        master.assertIsOff().performClick()
        images.performScrollTo().performClick().assertIsOff()
        videos.performScrollTo().performClick().assertIsOn()
        limit.performScrollTo().performClick()
        val options = compose.onNodeWithTag("settings_channel_limit_sheet_options")
        options.performScrollToNode(hasTestTag("settings_channel_limit_5"))
        compose.onNodeWithTag("settings_channel_limit_5").assertIsSelected()
        options.performScrollToNode(hasTestTag("settings_channel_limit_25"))
        compose.onNodeWithTag("settings_channel_limit_25").performClick()
        master.performScrollTo().performClick().assertIsOff()
        limit.assertIsNotEnabled().assertTextContains(resources.getString(R.string.settings_channel_limit_mb, 25))
        val saved = ChannelAutoLoad(images = false, videos = true, limitMb = 25)
        compose.runOnIdle { assertEquals(initial.copy(channelAutoLoad = saved), previews) }
        master.performClick()
        val show = compose.onNodeWithTag("settings_switch_show_images_row")
        show.performScrollTo().performClick()
        master.assertIsNotEnabled()
        videos.assertIsNotEnabled().assertIsOn()
        show.performClick()
        compose.runOnIdle { assertEquals(initial.copy(channelAutoLoad = saved.copy(enabled = true)), previews) }
    }

    @Test
    fun providerSearchTargetRevealsOnlyGatedControlsAndPreservesValidatedEditing() {
        val resources = RuntimeEnvironment.getApplication().resources
        var voiceInvitesEnabled by mutableStateOf(false)
        var bases by mutableStateOf(mapOf(CallProvider.LIVEKIT to "https://calls.example.org/guest"))
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                SecuritySettingsContent(
                    state = SecuritySettingsUiState(),
                    target = SettingsTarget.CALL_PROVIDERS,
                    voiceInvitesEnabled = voiceInvitesEnabled,
                    callProviderBases = bases,
                    onBack = {},
                    onOpenDirectConnections = {},
                    onOpenUploads = {},
                    onHideRecentsPreviews = {},
                    onSendTypingIndicators = {},
                    onShowTypingIndicators = {},
                    onShowImages = {},
                    onShowLinkPreviews = {},
                    onShowCallCards = {},
                    onSetCallProviderBase = { provider, base ->
                        bases = if (base == null) bases - provider else bases + (provider to base)
                    },
                    onAutoLoadOnUnmetered = {},
                    onAutoLoadOnMetered = {},
                    onUpdateChannelAutoLoad = {},
                    onShowSharedAvatars = {},
                    onVoiceEncryptionDefault = {},
                    onUpdateUploads = {},
                )
            }
        }

        val highlight = compose.onNodeWithTag("settings_target_highlight_CALL_PROVIDERS", useUnmergedTree = true)
        val provider = compose.onNodeWithText(resources.getString(R.string.settings_call_provider_livekit))
        highlight.assertDoesNotExist()
        provider.assertDoesNotExist()

        compose.runOnIdle { voiceInvitesEnabled = true }
        highlight.assertIsDisplayed()
        provider.performScrollTo().assertTextContains("https://calls.example.org/guest").performClick()
        val field = compose.onNode(hasSetTextAction())
        val save = compose.onNodeWithText(resources.getString(R.string.action_save))
        field.performTextReplacement("wss://calls.example.org")
        save.assertIsNotEnabled()
        field.performTextReplacement("  https://new.example.org/guest  ")
        save.performClick()
        provider.assertTextContains("https://new.example.org/guest").performClick()
        field.performTextReplacement("")
        save.performClick()
        provider.assertTextContains(resources.getString(R.string.settings_call_provider_unset))
        compose.runOnIdle { assertTrue(bases.isEmpty()) }
    }

    @Test
    @Config(sdk = [32, 33])
    fun recentsPrivacySearchAndToggleStartAtAndroid13() {
        val supported = RuntimeEnvironment.getApiLevel() == 33
        val resources = RuntimeEnvironment.getApplication().resources
        val entries =
            buildSettingsSearchEntries(
                networks = emptyList(),
                resolve = resources::getString,
                networkTitle = { network, section -> resources.getString(R.string.settings_search_network_title, network, section) },
            )
        val recents = SettingsSearchDestination.Page(SettingsSearchPage.SECURITY, SettingsTarget.HIDE_RECENTS_PREVIEWS)
        for (query in listOf("Recents", "task switcher", "privacy")) {
            assertEquals(supported, searchSettings(query, entries).any { it.destination == recents })
        }
        val searchTarget =
            searchSettings("task switcher", entries)
                .map { it.destination }
                .filterIsInstance<SettingsSearchDestination.Page>()
                .singleOrNull { it.page == SettingsSearchPage.SECURITY }

        var state by mutableStateOf(SecuritySettingsUiState())
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                SecuritySettingsContent(
                    state = state,
                    target = searchTarget?.target ?: SettingsTarget.HIDE_RECENTS_PREVIEWS,
                    onBack = {},
                    onOpenDirectConnections = {},
                    onOpenUploads = {},
                    onHideRecentsPreviews = { state = state.copy(settings = state.settings.copy(hideRecentsPreviews = it)) },
                    onSendTypingIndicators = {},
                    onShowTypingIndicators = {},
                    onShowImages = {},
                    onShowLinkPreviews = {},
                    onShowCallCards = {},
                    onSetCallProviderBase = { _, _ -> },
                    onAutoLoadOnUnmetered = {},
                    onAutoLoadOnMetered = {},
                    onUpdateChannelAutoLoad = {},
                    onShowSharedAvatars = {},
                    onVoiceEncryptionDefault = {},
                    onUpdateUploads = {},
                )
            }
        }

        val group = compose.onNodeWithText(resources.getString(R.string.settings_device_privacy_section))
        val toggle = compose.onNodeWithTag("settings_target_highlight_HIDE_RECENTS_PREVIEWS", useUnmergedTree = true)
        if (supported) {
            assertEquals(recents, searchTarget)
            group.assertIsDisplayed()
            toggle.assertIsDisplayed().assertIsOff().performClick()
            toggle.assertIsOn().performClick()
            toggle.assertIsOff()
        } else {
            group.assertDoesNotExist()
            toggle.assertDoesNotExist()
            compose.onNodeWithTag("settings_switch_hide_recents_previews_row").assertDoesNotExist()
        }
    }
}
