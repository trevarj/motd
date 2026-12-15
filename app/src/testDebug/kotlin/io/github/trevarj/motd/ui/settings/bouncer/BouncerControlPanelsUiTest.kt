package io.github.trevarj.motd.ui.settings.bouncer

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import io.github.trevarj.motd.R
import io.github.trevarj.motd.UiDispatcherResetRule
import io.github.trevarj.motd.bouncer.BouncerServCapabilities
import io.github.trevarj.motd.ui.theme.MotdTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp")
class BouncerControlPanelsUiTest {
    @get:Rule(order = 1)
    val uiDispatcher = UiDispatcherResetRule()

    @get:Rule val compose = createComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val first = network("1", "Libera")
    private val second = network("2", "OFTC")

    @Test
    fun channelStatusRequiresExplicitNetworkAndIsReadOnly() {
        val refreshed = mutableListOf<String>()
        val state = networks("channel status").copy(channels = listOf(BouncerChannelRow("#cached", "joined", false)))
        val callbacks = BouncerControlCallbacks(onChannelStatus = { refreshed.add(it) })
        compose.setContent { MotdTheme(dynamicColor = false) { ChannelsPanel(state, connected = true, callbacks = callbacks) } }

        text(R.string.action_refresh).assertIsNotEnabled()
        chooseNetwork("bouncer_channel_status_network", first)
        text(R.string.action_refresh).assertIsEnabled().performClick()
        text(R.string.bouncer_channels_configured).performClick()
        compose.onNodeWithText("#cached").assertIsDisplayed().assertHasNoClickAction()
        text(R.string.action_dismiss).performClick()
        compose.runOnIdle { assertEquals(listOf(first.name), refreshed) }
    }

    @Test
    fun upstreamActionsRequireSelectionAndConfirmationCannotRetargetAfterListingChanges() {
        var state by mutableStateOf(networks("sasl reset", "certfp fingerprint"))
        val fingerprints = mutableListOf<String>()
        val resets = mutableListOf<String>()
        val callbacks = BouncerControlCallbacks(onShowCertFp = { fingerprints.add(it) }, onResetSasl = { resets.add(it) })
        compose.setContent { MotdTheme(dynamicColor = false) { AccountPanel(state, connected = true, callbacks = callbacks) } }

        text(R.string.bouncer_certfp_show).assertIsNotEnabled()
        chooseNetwork("bouncer_upstream_network", second)
        text(R.string.bouncer_sasl_password_title).assertIsNotEnabled()
        text(R.string.bouncer_certfp_show).performScrollTo().assertIsEnabled().performClick()
        text(R.string.bouncer_sasl_reset_label).performScrollTo().performClick()
        compose.onNodeWithText(context.getString(R.string.bouncer_sasl_reset_message, second.name)).assertIsDisplayed()
        compose.runOnIdle { state = state.copy(rows = listOf(first)) }
        text(R.string.bouncer_sasl_reset_title).assertDoesNotExist()
        text(R.string.bouncer_sasl_reset_label).assertIsNotEnabled()

        chooseNetwork("bouncer_upstream_network", first)
        text(R.string.bouncer_sasl_reset_label).performScrollTo().performClick()
        compose.onNodeWithText(context.getString(R.string.bouncer_sasl_reset_message, first.name)).assertIsDisplayed()
        text(R.string.action_continue).performClick()
        compose.runOnIdle {
            assertEquals(listOf(second.name), fingerprints)
            assertEquals(listOf(first.name), resets)
        }
    }

    @Test
    fun administrationRequiresVerifiedCapabilitiesAndAnIdleConnectionThroughConfirmation() {
        val supported = BouncerServCapabilities(setOf("server status", "server debug"), verified = false)
        var state by mutableStateOf(BouncerNetworksUiState(capabilities = supported))
        val debug = mutableListOf<Boolean>()
        val callbacks = BouncerControlCallbacks(onServerDebug = { debug.add(it) })
        compose.setContent { MotdTheme(dynamicColor = false) { AdminPanel(state, connected = true, callbacks = callbacks) } }

        text(R.string.bouncer_admin_unavailable).assertIsDisplayed()
        compose.runOnIdle { state = state.copy(capabilities = supported.copy(verified = true), commandBusy = true) }
        text(R.string.bouncer_admin_advanced).assertIsNotEnabled()
        compose.runOnIdle { state = state.copy(commandBusy = false) }
        text(R.string.bouncer_admin_advanced).performScrollTo().performClick()
        text(R.string.bouncer_user_delete_title).assertIsNotEnabled()
        text(R.string.bouncer_debug_enable).performClick()
        text(R.string.bouncer_debug_enable_warning).assertIsDisplayed()
        compose.runOnIdle { state = state.copy(commandBusy = true) }
        text(R.string.bouncer_debug_enable_warning).assertDoesNotExist()
        compose.runOnIdle {
            assertTrue(debug.isEmpty())
            state = state.copy(commandBusy = false)
        }
        text(R.string.bouncer_admin_advanced).performScrollTo().performClick()
        text(R.string.bouncer_debug_enable).performClick()
        text(R.string.action_continue).performClick()
        compose.runOnIdle { assertEquals(listOf(true), debug) }
    }

    @Test
    fun consoleHardwareEnterImeAndSendShareTheBusyAndBlankGuards() {
        var busy by mutableStateOf(true)
        val commands = mutableListOf<String>()
        val callbacks = BouncerControlCallbacks(onSubmitConsole = { commands.add(it) })
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                ConsolePanel(BouncerNetworksUiState(commandBusy = busy), connected = true, callbacks = callbacks)
            }
        }
        val input = compose.onNodeWithTag("bouncer_console_input")
        val send = compose.onNodeWithContentDescription(context.getString(R.string.action_send))
        input.performTextInput("network status")
        input.performKeyInput {
            keyDown(Key.Enter)
            keyUp(Key.Enter)
        }
        input.assertTextContains("network status")
        send.assertIsNotEnabled()
        compose.runOnIdle {
            assertTrue(commands.isEmpty())
            busy = false
        }
        input.performKeyInput {
            keyDown(Key.Enter)
            keyUp(Key.Enter)
        }
        send.assertIsNotEnabled()
        input.performTextInput("user status")
        input.performImeAction()
        input.performTextInput("help")
        send.assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(listOf("network status", "user status", "help"), commands) }
    }

    private fun text(id: Int) = compose.onNodeWithText(context.getString(id))

    private fun chooseNetwork(
        tag: String,
        network: BouncerNetRow,
    ) {
        compose.onNodeWithTag(tag).performScrollTo().performClick()
        compose.onNodeWithText(network.name).performClick()
    }

    private fun networks(vararg commands: String) =
        BouncerNetworksUiState(
            rows = listOf(first, second),
            listingLoaded = true,
            capabilities = BouncerServCapabilities(commands.toSet(), verified = true),
        )

    private fun network(
        id: String,
        name: String,
    ) = BouncerNetRow(
        netId = id,
        name = name,
        host = null,
        bouncerState = null,
        childNetworkId = null,
        shownInMotd = false,
    )
}
