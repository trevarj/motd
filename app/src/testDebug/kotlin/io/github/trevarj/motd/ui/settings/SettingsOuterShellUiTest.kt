package io.github.trevarj.motd.ui.settings

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.datastore.preferences.core.edit
import androidx.test.core.app.ApplicationProvider
import io.github.trevarj.motd.UiDispatcherResetRule
import io.github.trevarj.motd.bouncer.BouncerServCapabilities
import io.github.trevarj.motd.data.db.NetworkEntity
import io.github.trevarj.motd.data.db.NetworkRole
import io.github.trevarj.motd.data.prefs.DataStoreSettingsRepository
import io.github.trevarj.motd.data.prefs.FoolPreferences
import io.github.trevarj.motd.data.prefs.FoolsMode
import io.github.trevarj.motd.data.prefs.settingsDataStore
import io.github.trevarj.motd.irc.event.IrcClientState
import io.github.trevarj.motd.ui.nav.BouncerPanel
import io.github.trevarj.motd.ui.settings.addnetwork.AddNetworkContent
import io.github.trevarj.motd.ui.settings.addnetwork.AddNetworkUiState
import io.github.trevarj.motd.ui.settings.bouncer.BouncerControlCallbacks
import io.github.trevarj.motd.ui.settings.bouncer.BouncerNetRow
import io.github.trevarj.motd.ui.settings.bouncer.BouncerNetworksContent
import io.github.trevarj.motd.ui.settings.bouncer.BouncerNetworksUiState
import io.github.trevarj.motd.ui.settings.labs.GESTURE_EDITOR_SCREEN_TAG
import io.github.trevarj.motd.ui.settings.labs.GestureEditorCallbacks
import io.github.trevarj.motd.ui.settings.labs.GestureEditorUiState
import io.github.trevarj.motd.ui.settings.labs.GestureMenuEditorContent
import io.github.trevarj.motd.ui.theme.MotdTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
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
class SettingsOuterShellUiTest {
    @get:Rule(order = 1)
    val uiDispatcher = UiDispatcherResetRule()

    @get:Rule val compose = createComposeRule()

    @Test
    fun manage_nicks_uses_shared_settings_shell() {
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                ManageNicksContent(
                    state = ManageNicksUiState(kind = NickListKind.FRIENDS, nicks = listOf("managed")),
                    onBack = {},
                    onAdd = {},
                    onRemove = {},
                    onSetColor = { _, _ -> },
                    onUpdateFoolPreferences = { _, _ -> },
                    onRenameFool = { _, _ -> error("Friends must not offer fool renaming") },
                    onRemoveFoolAccount = { _, _ -> error("Friends must not offer fool accounts") },
                    onUpdateFoolAccount = { _, _, _ -> error("Friends must not offer fool accounts") },
                )
            }
        }

        assertSharedShell()
        compose.onNodeWithTag("manage_rename_managed").assertDoesNotExist()
    }

    @Test
    fun management_editor_persists_each_switch_and_live_inheritance_and_closes_on_removal() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = DataStoreSettingsRepository(context)
        runBlocking {
            context.settingsDataStore.edit { it.clear() }
            repo.setFoolsMode(FoolsMode.DIMMED)
            repo.setFool("managed", true)
        }
        val vm = ManageNicksViewModel(repo, repo, repo, ManageNicksTestNetworks())
        compose.setContent { MotdTheme(dynamicColor = false) { ManageNicksScreen(NickListKind.FOOLS, viewModel = vm) } }
        compose.onNodeWithTag("manage_nick_managed").performClick()
        compose.onNodeWithTag("fool_visibility_inherit").assertIsSelected()
        compose.onNodeWithTag("fool_notify_mentions").assertIsOff().performClick()
        awaitFoolPreferences(repo, FoolPreferences(notifyMentions = true))
        compose.onNodeWithTag("fool_notify_direct_messages").assertIsOff()
        compose.onNodeWithTag("fool_visibility_collapse").performClick()
        awaitFoolPreferences(repo, FoolPreferences(FoolsMode.COLLAPSE, notifyMentions = true))
        dismissFoolSettings()
        compose.onNodeWithTag("manage_nick_managed").performClick()
        compose.onNodeWithTag("fool_visibility_collapse").assertIsSelected()
        compose.onNodeWithTag("fool_notify_mentions").assertIsOn()
        compose.onNodeWithTag("fool_notify_direct_messages").assertIsOff().performClick()
        awaitFoolPreferences(repo, FoolPreferences(FoolsMode.COLLAPSE, notifyMentions = true, notifyDirectMessages = true))
        compose.onNodeWithTag("fool_notify_mentions").performClick()
        awaitFoolPreferences(repo, FoolPreferences(FoolsMode.COLLAPSE, notifyDirectMessages = true))
        compose.onNodeWithTag("fool_visibility_inherit").performClick()
        awaitFoolPreferences(repo, FoolPreferences(notifyDirectMessages = true))
        runBlocking { repo.setFoolsMode(FoolsMode.HIDE) }
        compose.onNodeWithText("Follow global (Hidden)").assertIsDisplayed()
        compose.onNodeWithTag("fool_visibility_inherit").assertIsSelected()
        dismissFoolSettings()
        compose.onNodeWithTag("manage_nick_managed").performClick()
        compose.onNodeWithTag("fool_notify_mentions").assertIsOff()
        compose.onNodeWithTag("fool_notify_direct_messages").assertIsOn()
        runBlocking { repo.setFool("managed", false) }
        compose.waitUntil(10_000) {
            compose.waitForIdle()
            compose.onAllNodesWithTag("fool_settings_sheet").fetchSemanticsNodes().isEmpty()
        }
        assertEquals(emptyMap<String, FoolPreferences>(), runBlocking { repo.settings.first() }.foolPreferences)
    }

    @Test
    fun fool_account_settings_show_network_and_only_edit_or_remove_the_selected_entry() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = DataStoreSettingsRepository(context)
        runBlocking {
            context.settingsDataStore.edit { it.clear() }
            repo.setFoolAccount(1, "shared", enabled = true)
            repo.setFoolAccount(2, "shared", enabled = true)
        }
        val vm = ManageNicksViewModel(repo, repo, repo, ManageNicksTestNetworks(1L to "First network", 2L to "Second network"))
        compose.setContent { MotdTheme(dynamicColor = false) { ManageNicksScreen(NickListKind.FOOLS, viewModel = vm) } }

        compose.onNodeWithTag("manage_fool_account:1:shared").assertIsDisplayed()
        compose.onNodeWithTag("manage_fool_account:2:shared").performClick()
        compose.onNodeWithTag("fool_notify_mentions").assertIsOff().performClick()
        compose.waitUntil(10_000) {
            compose.waitForIdle()
            val accounts = runBlocking { repo.settings.first() }.foolAccounts
            accounts[2L]?.get("shared")?.notifyMentions == true
        }
        compose
            .onNode(hasText("Network: Second network") and hasAnyAncestor(hasTestTag("fool_settings_sheet")))
            .assertIsDisplayed()
        val accounts = runBlocking { repo.settings.first() }.foolAccounts
        assertEquals(FoolPreferences(), accounts[1L]?.get("shared"))
        dismissFoolSettings()

        compose.onNodeWithTag("manage_remove_account:2:shared").performClick()
        compose.waitUntil(10_000) {
            compose.onAllNodesWithTag("manage_fool_account:2:shared").fetchSemanticsNodes().isEmpty()
        }
        compose.onNodeWithTag("manage_fool_account:1:shared").assertIsDisplayed()
    }

    private fun awaitFoolPreferences(
        repo: DataStoreSettingsRepository,
        expected: FoolPreferences,
    ) {
        compose.waitUntil(10_000) {
            compose.waitForIdle()
            runBlocking { repo.settings.first() }.foolPreferences["managed"] == expected
        }
    }

    private fun dismissFoolSettings() {
        val sheet = hasTestTag("fool_settings_sheet")
        compose
            .onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss) and (sheet or hasAnyAncestor(sheet)), useUnmergedTree = true)[0]
            .performSemanticsAction(SemanticsActions.Dismiss)
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("fool_settings_sheet").fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun add_network_uses_shared_settings_shell() {
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                AddNetworkContent(
                    state = AddNetworkUiState(),
                    onBack = {},
                    onSetKind = {},
                    onSetBouncerKind = {},
                    onSelectPreset = {},
                    onDisplayNameChange = {},
                    onServerChange = {},
                    onAuthChange = {},
                    onSojuLoginChange = {},
                    onZncLoginChange = {},
                    onSubmit = {},
                    onRetry = {},
                    onSaveAnyway = {},
                    onEditForm = {},
                    onAbandon = {},
                    onConfirmPlaintext = {},
                    onDismissPlaintext = {},
                )
            }
        }

        assertSharedShell()
        compose.onNodeWithText("Add Network").assertIsDisplayed()
    }

    @Test
    fun bouncer_networks_opens_directly_and_returns_to_its_caller() {
        var routeBack = false
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                BouncerNetworksContent(BouncerNetworksUiState(), { routeBack = true }, BouncerControlCallbacks())
            }
        }

        assertSharedShell()
        compose.onNodeWithTag("bouncer_networks_panel").assertIsDisplayed()
        compose.onNodeWithTag("network_settings_bouncer_networks").assertDoesNotExist()
        compose.onNodeWithTag("settings_back").performClick()
        compose.runOnIdle { assertEquals(true, routeBack) }
    }

    @Test
    fun soju_account_is_the_control_center_and_gates_administration() {
        val root =
            NetworkEntity(
                id = 1,
                name = "Home",
                role = NetworkRole.BOUNCER_ROOT,
                host = "soju.example",
                port = 6697,
                nick = "me",
                username = "me",
                realname = "Me",
            )
        val ready = IrcClientState.Ready("me", emptySet(), emptyMap())
        var bouncer by mutableStateOf(
            BouncerNetworksUiState(
                root = root,
                rootState = ready,
                rows =
                    listOf(
                        BouncerNetRow("1", "Libera", "irc.libera.chat", "connected", childNetworkId = 4, shownInMotd = true),
                        BouncerNetRow("2", "OFTC", "irc.oftc.net", "disconnected", childNetworkId = 5, shownInMotd = false),
                    ),
                listingLoaded = true,
                capabilities = BouncerServCapabilities(setOf("network create"), verified = true),
            ),
        )
        var panel by mutableStateOf<BouncerPanel?>(null)
        val state = NetworkSettingsUiState(entity = root, connState = ready, server = root.toServerForm(), auth = root.toAuthForm())
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                val openedPanel = panel
                if (openedPanel == null) {
                    NetworkSettingsContent(
                        state = state,
                        bouncerState = bouncer,
                        onBack = {},
                        onServerChange = {},
                        onAuthChange = {},
                        onSave = {},
                        onDelete = {},
                        onOpenBouncerNetworks = { panel = BouncerPanel.NETWORKS },
                        onOpenBouncerPanel = { panel = it },
                    )
                } else {
                    BouncerNetworksContent(bouncer, { panel = null }, BouncerControlCallbacks(), panel = openedPanel)
                }
            }
        }

        compose.onNodeWithText("Home").assertIsDisplayed()
        compose.onNodeWithText("Soju Control Center").assertIsDisplayed()
        compose.onNodeWithText("2 listed · 1 shown in motd").assertIsDisplayed()
        compose.onNodeWithTag("network_settings_bouncer_admin").assertDoesNotExist()
        compose.onNodeWithTag("network_settings_history").assertDoesNotExist()
        compose.onNodeWithTag("network_user_profile").assertDoesNotExist()
        compose.onNodeWithTag("network_settings_bouncer_networks").performClick()
        compose.onNodeWithTag("bouncer_networks_panel").assertIsDisplayed()
        compose.onNodeWithTag("settings_back").performClick()
        compose.onNodeWithTag("network_settings_bouncer_networks").assertIsDisplayed()

        compose.onNodeWithTag("network_settings_sign_in").performScrollTo().performClick()
        compose.onNodeWithText("Soju Sign-In").assertIsDisplayed()
        compose.onNodeWithTag("network_host_field").assertDoesNotExist()
        compose.onNodeWithTag("bouncer_account_panel").assertDoesNotExist()
        compose.onNodeWithTag("settings_back").performClick()
        compose.onNodeWithTag("network_settings_bouncer_upstream").performScrollTo().performClick()
        compose.onNodeWithTag("bouncer_account_panel").assertIsDisplayed()
        compose.onNodeWithTag("network_nick_field").assertDoesNotExist()
        compose.onNodeWithTag("settings_back").performClick()

        compose.runOnIdle {
            bouncer = bouncer.copy(capabilities = BouncerServCapabilities(setOf("server status"), verified = true))
        }
        compose.onNodeWithTag("network_settings_bouncer_admin").performScrollTo().performClick()
        compose.onNodeWithTag("bouncer_admin_panel").assertIsDisplayed()
        compose.runOnIdle { bouncer = bouncer.copy(capabilities = BouncerServCapabilities()) }
        compose.onNodeWithTag("bouncer_admin_panel").assertDoesNotExist()
        compose.onNodeWithText("Administration requires a connected Soju administrator account.").assertIsDisplayed()
        compose.onNodeWithTag("settings_back").performClick()
        compose.onNodeWithTag("network_settings_bouncer_admin").assertDoesNotExist()
    }

    @Test
    fun bouncer_networks_keeps_visibility_separate_from_upstream_state_and_delete() {
        var state by mutableStateOf(
            BouncerNetworksUiState(
                rootState = IrcClientState.Ready("me", emptySet(), emptyMap()),
                rows =
                    listOf(
                        BouncerNetRow("1", "Libera", "irc.libera.chat", "connected", childNetworkId = 4, shownInMotd = false),
                        BouncerNetRow("2", "OFTC", "irc.oftc.net", "disconnected", childNetworkId = 5, shownInMotd = true),
                    ),
                listingLoaded = true,
                capabilities = BouncerServCapabilities(setOf("network create", "network update"), verified = true),
            ),
        )
        var openedChild: Long? = null
        var deleted: String? = null
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                BouncerNetworksContent(
                    state,
                    {},
                    BouncerControlCallbacks(
                        onSetNetworkShown = { row, shown ->
                            state = state.copy(rows = state.rows.map { if (it.netId == row.netId) it.copy(shownInMotd = shown) else it })
                        },
                        onOpenChild = { openedChild = it },
                        onSetAllShown = { shown -> state = state.copy(rows = state.rows.map { it.copy(shownInMotd = shown) }) },
                        onDeleteNetwork = { deleted = it.netId },
                    ),
                )
            }
        }

        compose.onNodeWithText("Connected on Soju", substring = true).assertIsDisplayed()
        compose.onNodeWithTag("bouncer_switch_1").assertIsOff()
        compose
            .onNodeWithTag("bouncer_switch_2")
            .assertIsOn()
            .performClick()
            .assertIsOff()
        compose.onNodeWithText("Disconnected on Soju", substring = true).assertIsDisplayed()
        compose.onNodeWithTag("bouncer_switch_2").performClick().assertIsOn()
        compose.runOnIdle { assertEquals(null, openedChild) }
        compose.onNodeWithTag("bouncer_row_2").performClick()
        compose.runOnIdle {
            assertEquals(5L, openedChild)
            assertEquals(null, deleted)
        }

        compose.onNodeWithTag("bouncer_menu_2").performClick()
        compose.onNodeWithText("Edit on Soju").assertIsDisplayed()
        compose.onNodeWithText("Delete from Soju…").performClick()
        compose.onNodeWithText("This removes OFTC from Soju permanently.").assertIsDisplayed()
        compose.runOnIdle { assertEquals(null, deleted) }
        compose.onNodeWithText("Delete").performClick()
        compose.runOnIdle { assertEquals("2", deleted) }
        compose.onNodeWithTag("bouncer_switch_2").assertIsOn()
        compose.onNodeWithText("Show all").performClick()
        compose.onNodeWithTag("bouncer_switch_1").assertIsOn()
        compose.onNodeWithTag("bouncer_switch_2").assertIsOn()
        compose.onNodeWithText("Hide all").performClick()
        compose.onNodeWithTag("bouncer_switch_1").assertIsOff()
        compose.onNodeWithTag("bouncer_switch_2").assertIsOff()
    }

    @Test
    fun bouncer_networks_distinguishes_offline_loading_empty_and_stale_listings() {
        var state by mutableStateOf(BouncerNetworksUiState())
        var connectCount = 0
        var refreshCount = 0
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                BouncerNetworksContent(
                    state,
                    {},
                    BouncerControlCallbacks(
                        onRefresh = { refreshCount++ },
                        onConnect = { connectCount++ },
                        onClearFeedback = { state = state.copy(notice = null, error = null) },
                    ),
                )
            }
        }
        compose.onNodeWithText("Connect to load networks").assertIsDisplayed()
        compose.onNodeWithText("Connect").performClick()
        compose.runOnIdle { state = state.copy(rootState = IrcClientState.Failed("timeout", fatal = false)) }
        compose.onNodeWithText("Retry").performClick()
        compose.runOnIdle {
            assertEquals(2, connectCount)
            state = state.copy(rootState = IrcClientState.Ready("me", emptySet(), emptyMap()), loading = true)
        }
        compose.onNodeWithText("Loading networks…").assertIsDisplayed()
        compose.runOnIdle { state = state.copy(loading = false, listingLoaded = true) }
        compose.onNodeWithText("No networks yet. Add a network to get started.").assertIsDisplayed()
        compose.runOnIdle {
            state =
                state.copy(
                    listingFailed = true,
                    rows = listOf(BouncerNetRow("3", "Libera", null, "connected", childNetworkId = 4, shownInMotd = true)),
                    error = SettingsMessage.Raw("Listing failed"),
                )
        }
        compose.onNodeWithTag("bouncer_command_error").assertIsDisplayed()
        compose.onNodeWithText("Could not load networks").assertIsDisplayed()
        compose.onNodeWithText("Last loaded: 1 listed · 1 shown in motd").assertIsDisplayed()
        compose.onNodeWithText("Refresh").performClick()
        compose.runOnIdle { assertEquals(1, refreshCount) }
        compose.onNodeWithText("Dismiss").performClick()
        compose.onNodeWithTag("bouncer_command_error").assertDoesNotExist()
        compose.onNodeWithText("Could not load networks").assertIsDisplayed()
    }

    @Test
    fun gesture_editor_uses_shared_settings_shell_without_losing_actions() {
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                GestureMenuEditorContent(GestureEditorUiState(loaded = true), {}, GestureEditorCallbacks())
            }
        }

        assertSharedShell()
        compose.onNodeWithTag(GESTURE_EDITOR_SCREEN_TAG).assertIsDisplayed()
    }

    private fun assertSharedShell() {
        compose.onNodeWithTag("settings_back").assertIsDisplayed()
        compose.onNodeWithTag("settings_scroll").assertIsDisplayed()
    }
}
