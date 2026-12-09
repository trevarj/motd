package io.github.trevarj.motd.ui.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import io.github.trevarj.motd.R
import io.github.trevarj.motd.UiDispatcherResetRule
import io.github.trevarj.motd.attachment.AttachmentBackend
import io.github.trevarj.motd.attachment.PasteBackendConfig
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
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                SettingsScaffold(title = "Privacy", onBack = {}) {
                    SecuritySettingsContent(
                        state = state,
                        onOpenDirectConnections = {},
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
                        onShowSharedAvatars = {},
                        onVoiceEncryptionDefault = {},
                        onUpdateUploads = {},
                    )
                }
            }
        }

        compose.onNodeWithTag("settings_switch_send_typing_indicators_row").assertIsDisplayed()
        compose.onNodeWithTag("settings_switch_show_typing_indicators_row").assertIsDisplayed()
        compose
            .onNodeWithTag("settings_upload_privacy_unavailable")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        compose.runOnIdle { assertTrue(uploadsOpened) }
    }

    @Test
    fun eligibleProviderShowsPrivacyControls() {
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                SecuritySettingsContent(
                    state = SecuritySettingsUiState(uploads = PasteBackendConfig().copy(backend = AttachmentBackend.CRAFTERBIN)),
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
                    onShowSharedAvatars = {},
                    onVoiceEncryptionDefault = {},
                    onUpdateUploads = {},
                )
            }
        }

        compose.onNodeWithTag("settings_upload_secret", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("settings_upload_expiry").assertIsDisplayed()
    }

    @Test
    fun remoteContentSwitchesRenderWithTheirConfiguredStates() {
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
            MotdTheme(dynamicColor = false) {
                SecuritySettingsContent(
                    state = SecuritySettingsUiState(contentPreviews = previews),
                    voiceInvitesEnabled = voiceInvitesEnabled,
                    onOpenDirectConnections = {},
                    onOpenUploads = {},
                    onHideRecentsPreviews = {},
                    onSendTypingIndicators = {},
                    onShowTypingIndicators = {},
                    onShowImages = {},
                    onShowLinkPreviews = {},
                    onShowCallCards = { previews = previews.copy(showCallCards = it) },
                    onSetCallProviderBase = { _, _ -> },
                    onAutoLoadOnUnmetered = {},
                    onAutoLoadOnMetered = {},
                    onShowSharedAvatars = {},
                    onVoiceEncryptionDefault = {},
                    onUpdateUploads = {},
                )
            }
        }

        compose.onNodeWithTag("settings_switch_show_images_row").assertIsOn()
        compose.onNodeWithTag("settings_switch_auto_media_unmetered_row").assertIsOff()
        compose.onNodeWithTag("settings_switch_auto_media_metered_row").assertIsOn()
        compose.onNodeWithTag("settings_switch_show_link_previews_row").assertIsOn()
        compose.onNodeWithTag("settings_switch_show_shared_avatars_row").assertIsOn()
        compose.onNodeWithTag("settings_switch_voice_encryption_row").assertIsOff()

        val cards = compose.onNodeWithTag("settings_switch_show_call_cards_row")
        val providers = compose.onNodeWithText(RuntimeEnvironment.getApplication().getString(R.string.settings_call_providers))
        cards.assertDoesNotExist()
        providers.assertDoesNotExist()

        compose.runOnIdle { voiceInvitesEnabled = true }
        providers.assertExists()
        cards.assertIsOff().performClick().assertIsOn()

        compose.runOnIdle { voiceInvitesEnabled = false }
        cards.assertDoesNotExist()
        providers.assertDoesNotExist()
        compose.onNodeWithTag("settings_switch_show_link_previews_row").assertIsOn()

        compose.runOnIdle { voiceInvitesEnabled = true }
        cards.assertIsOn()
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
                SettingsScaffold(title = resources.getString(R.string.settings_security), onBack = {}) {
                    SecuritySettingsContent(
                        state = state,
                        target = searchTarget?.target ?: SettingsTarget.HIDE_RECENTS_PREVIEWS,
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
                        onShowSharedAvatars = {},
                        onVoiceEncryptionDefault = {},
                        onUpdateUploads = {},
                    )
                }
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
