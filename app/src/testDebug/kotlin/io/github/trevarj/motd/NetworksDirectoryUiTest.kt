package io.github.trevarj.motd

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import io.github.trevarj.motd.data.db.NetworkEntity
import io.github.trevarj.motd.data.db.NetworkRole
import io.github.trevarj.motd.data.prefs.UiIconSet
import io.github.trevarj.motd.irc.event.IrcClientState
import io.github.trevarj.motd.ui.nav.SettingsTarget
import io.github.trevarj.motd.ui.settings.NetworksSettingsContent
import io.github.trevarj.motd.ui.theme.MotdTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp")
class NetworksDirectoryUiTest {
    @get:Rule(order = 1)
    val uiDispatcher = UiDispatcherResetRule()

    @get:Rule val compose = createComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val root = network(1, "Soju account", NetworkRole.BOUNCER_ROOT)
    private val child = network(2, "Attached IRC", NetworkRole.BOUNCER_CHILD, parentId = 1)
    private val disclosure get() = compose.onNodeWithTag("settings_network_disclosure_1")
    private val childRow get() = compose.onNodeWithTag("settings_network_row_2")

    @Test
    fun disconnectedSojuAccountCanOpenItsOwnSettingsChildSettingsAndManagerIndependently() {
        val opened = mutableListOf<Pair<String, Long>>()
        compose.setContent {
            MotdTheme {
                NetworksSettingsContent(
                    networks = listOf(root, child),
                    connectionStates = mapOf(child.id to IrcClientState.Connecting),
                    onBack = {},
                    onOpenNetwork = { opened += "network" to it },
                    onOpenSojuNetworks = { opened += "manager" to it },
                    onOpenAddNetwork = {},
                )
            }
        }

        childRow.assertDoesNotExist()
        disclosure.assertTextContains(context.resources.getQuantityString(R.plurals.settings_networks_saved_count, 1, 1))
        disclosure.assert(expansionState(R.string.onboarding_disclosure_collapsed))
        compose
            .onNodeWithTag("settings_network_row_1")
            .assertTextContains(context.getString(R.string.network_settings_status_disconnected), substring = true)
            .performClick()
        compose.onNodeWithTag("settings_network_manage_soju_1").performScrollTo().performClick()

        disclosure.performScrollTo().performClick()
        disclosure.assert(expansionState(R.string.onboarding_disclosure_expanded))
        childRow
            .assertTextContains(context.getString(R.string.network_settings_status_connecting), substring = true)
            .assertTextContains(context.getString(R.string.bouncer_show_in_motd))
            .performScrollTo()
            .performClick()
        disclosure.performScrollTo().performClick()
        childRow.assertDoesNotExist()

        compose.runOnIdle {
            assertEquals(listOf("network" to 1L, "manager" to 1L, "network" to 2L), opened)
        }
    }

    @Test
    fun onlyChildFailureOpensFamilyAutomaticallyAndManualCollapseSurvivesRecreation() {
        val failure = IrcClientState.Failed(failureDescription, fatal = true)
        var connections by mutableStateOf<Map<Long, IrcClientState>>(mapOf(root.id to failure))
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            MotdTheme {
                NetworksSettingsContent(
                    networks = listOf(root, child),
                    connectionStates = connections,
                    onBack = {},
                    onOpenNetwork = {},
                    onOpenSojuNetworks = {},
                    onOpenAddNetwork = {},
                )
            }
        }

        childRow.assertDoesNotExist()
        compose.runOnIdle { connections = mapOf(child.id to failure) }
        childRow.assertTextContains(context.getString(R.string.network_settings_status_attention), substring = true)
        compose.onNodeWithText(failureDescription, substring = true).assertDoesNotExist()
        val attention = context.resources.getQuantityString(R.plurals.settings_networks_attention_count, 1, 1)
        disclosure.assertTextContains(attention).performScrollTo().performClick()
        childRow.assertDoesNotExist()
        restoration.emulateSavedInstanceStateRestore()
        disclosure.assertTextContains(attention).assert(expansionState(R.string.onboarding_disclosure_collapsed))
        childRow.assertDoesNotExist()
    }

    @Test
    fun directoryActionsAppearOnceAndAddSearchTargetFollowsTheLayoutWithLucide() {
        val saved = network(3, "Direct IRC", NetworkRole.DIRECT).copy(wsUrl = "wss://sample-user:credential@irc.example.org:443/other")
        var networks by mutableStateOf(emptyList<NetworkEntity>())
        val actions = mutableListOf<String>()
        compose.setContent {
            MotdTheme(uiIconSet = UiIconSet.LUCIDE) {
                NetworksSettingsContent(
                    networks = networks,
                    target = SettingsTarget.NETWORKS,
                    onBack = {},
                    onOpenNetwork = {},
                    onOpenSojuNetworks = {},
                    onOpenAddNetwork = { actions += "add" },
                    onScanInvite = { actions += "scan" },
                )
            }
        }

        val add = compose.onNodeWithTag("settings_add_network")
        val scan = compose.onNodeWithTag("settings_scan_invite")
        val searchTarget = compose.onNodeWithTag("settings_target_highlight_NETWORKS")
        val addLabel = context.getString(R.string.add_network_title)
        val scanLabel = context.getString(R.string.invite_scan_title)
        compose.onAllNodesWithTag("settings_add_network").assertCountEquals(1)
        compose.onAllNodesWithTag("settings_scan_invite").assertCountEquals(1)
        searchTarget.assertExists()
        add.assertTextContains(addLabel).performClick()
        scan.assertTextContains(scanLabel).performClick()
        compose.runOnIdle { networks = listOf(saved) }

        compose.onAllNodesWithTag("settings_add_network").assertCountEquals(1)
        compose.onAllNodesWithTag("settings_scan_invite").assertCountEquals(1)
        searchTarget.assertExists()
        add.assertContentDescriptionEquals(addLabel).performClick()
        scan.assertContentDescriptionEquals(scanLabel).performClick()
        compose.onNodeWithTag("settings_network_row_3").assertTextContains("irc.example.org:443", substring = true)
        compose.onNodeWithText("sample-user", substring = true).assertDoesNotExist()
        compose.onNodeWithText("credential", substring = true).assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf("add", "scan", "add", "scan"), actions) }
    }

    private fun expansionState(label: Int): SemanticsMatcher = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, context.getString(label))

    private fun network(
        id: Long,
        name: String,
        role: NetworkRole,
        parentId: Long? = null,
    ) = NetworkEntity(
        id = id,
        name = name,
        role = role,
        parentId = parentId,
        host = "irc$id.example.org",
        port = 6697,
        nick = "me",
        username = "me",
        realname = "Me",
    )

    private companion object {
        const val failureDescription = "internal error that must not appear"
    }
}
