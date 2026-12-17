package io.github.trevarj.motd.ui.chat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import io.github.trevarj.motd.UiDispatcherResetRule
import io.github.trevarj.motd.irc.client.IrcService
import io.github.trevarj.motd.irc.client.ServiceNetwork
import io.github.trevarj.motd.service.OftcChannelSetting
import io.github.trevarj.motd.service.ServiceAccessRole
import io.github.trevarj.motd.service.ServiceMenu
import io.github.trevarj.motd.service.ServiceResult
import io.github.trevarj.motd.service.ServiceTask
import io.github.trevarj.motd.ui.components.Composer
import io.github.trevarj.motd.ui.theme.MotdTheme
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class ServiceGridTest {
    @get:Rule(order = 1)
    val uiDispatcher = UiDispatcherResetRule()

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun reviewAndExplicitSubmitKeepComposerFocusSelectionAndVoiceOwnership() {
        val tray = ServiceTray()
        val draft = mutableStateOf(TextFieldValue("Help with topics"))
        val recording = mutableStateOf<VoiceRecordingUi?>(null)
        val tasks = mutableListOf<ServiceTask>()
        val menu =
            ServiceMenu.Guided(2L, "Test network", ServiceNetwork.ERGO, IrcService.CHANNEL, "river", listOf("#Lantern"), Any()) {
                tasks.add(it)
                if (it is ServiceTask.Status) ServiceResult.NotRegistered else ServiceResult.Registered(listOf("Founder: river"))
            }
        compose.setContent {
            MotdTheme(dynamicColor = false, nickColorsEnabled = true) {
                Column(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f)) { tray.Overlay(menu, { error("Not a bouncer") }) }
                    Composer(
                        value = draft.value,
                        onValueChange = { draft.value = it },
                        onSend = { error("A guided action must not submit the draft") },
                        enabled = true,
                        voiceEnabled = true,
                        voiceRecording = recording.value,
                        leadingAction = { restore -> tray.Grid(restore) },
                    )
                }
            }
        }
        val field = compose.onNodeWithTag("chat_composer_field")
        field.performClick()
        field.performSemanticsAction(SemanticsActions.SetSelection) { it(3, 3, false) }
        compose.onNodeWithTag("chat_services_grid").performClick()
        compose.onNodeWithTag("chat_services_channel").performClick()
        compose.onNodeWithTag("chat_services_choose_#Lantern").performClick()
        compose.onNodeWithTag("chat_services_review").performClick()
        compose.onNodeWithTag("chat_services_register").assertIsDisplayed()
        field.assertIsFocused()
        compose.runOnIdle { assertTrue(tasks.single() is ServiceTask.Status) }
        compose.onNodeWithTag("chat_services_register").performClick()
        compose.onNodeWithTag("chat_services_settings").assertIsDisplayed()
        compose.runOnIdle { assertEquals("#Lantern", (tasks.last() as ServiceTask.Register).channel) }
        compose.onNodeWithTag("chat_services_close").performClick()
        field.assertIsFocused().assertTextEquals("Help with topics")
        assertEquals(TextRange(3), field.fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange])
        compose.onNodeWithTag("chat_services_grid").performClick()
        compose.runOnIdle { recording.value = VoiceRecordingUi(elapsedMs = 100L, locked = true) }
        compose.onAllNodesWithTag("chat_services_grid").assertCountEquals(0)
        compose.onAllNodesWithTag("chat_services_menu").assertCountEquals(0)
    }

    @Test
    @Config(sdk = [35], qualifiers = "en-w640dp-h320dp-land")
    fun shortRtlServiceCardKeepsItsViewportAcrossImeReviewAndResult() {
        val tray = ServiceTray()
        val draft = mutableStateOf(TextFieldValue("A separate draft"))
        val tasks = mutableListOf<ServiceTask>()
        val registration = CompletableDeferred<ServiceResult>()
        val menu =
            ServiceMenu.Guided(2L, "Test network", ServiceNetwork.OFTC, IrcService.CHANNEL, "river", listOf("#Lantern"), Any()) {
                tasks += it
                when (it) {
                    is ServiceTask.Status -> ServiceResult.NotRegistered
                    is ServiceTask.Register -> registration.await()
                    else -> error("Unexpected service task: $it")
                }
            }
        compose.setContent {
            MotdTheme(dynamicColor = false, nickColorsEnabled = true) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    Column(Modifier.widthIn(max = 320.dp).fillMaxSize().imePadding()) {
                        Box(Modifier.weight(1f)) { tray.Overlay(menu, { error("Not a bouncer") }) }
                        Composer(
                            value = draft.value,
                            onValueChange = { draft.value = it },
                            onSend = { error("A service action must not submit the draft") },
                            enabled = true,
                            leadingAction = { restore -> tray.Grid(restore) },
                        )
                    }
                }
            }
        }

        val field = compose.onNodeWithTag("chat_composer_field")
        val card = compose.onNodeWithTag("chat_services_menu")
        val close = compose.onNodeWithTag("chat_services_close")
        val grid = compose.onNodeWithTag("chat_services_grid")

        fun bodyAction(tag: String) = compose.onNodeWithTag("chat_services_$tag").performScrollTo().assertIsDisplayed()

        field.performClick()
        field.performSemanticsAction(SemanticsActions.SetSelection) { it(3, 3, false) }
        val originalField = field.getUnclippedBoundsInRoot()
        grid.performClick()
        assertSame(field.fetchSemanticsNode().root, card.fetchSemanticsNode().root)
        assertEquals(originalField, field.getUnclippedBoundsInRoot())
        field.assertIsFocused()
        val fullCard = card.getUnclippedBoundsInRoot()
        val bridge = compose.onNodeWithTag("chat_services_bridge").fetchSemanticsNode().boundsInRoot
        val gridBounds = grid.fetchSemanticsNode().boundsInRoot
        assertEquals(gridBounds.center.x, bridge.center.x, 1f)
        assertTrue(card.fetchSemanticsNode().boundsInRoot.bottom <= bridge.top && bridge.bottom <= gridBounds.top)

        val view = (field.fetchSemanticsNode().root as ViewRootForTest).view
        val imeHeight = with(compose.density) { 125.dp.roundToPx() }
        compose.runOnIdle {
            ViewCompat.dispatchApplyWindowInsets(
                view,
                WindowInsetsCompat
                    .Builder()
                    .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, imeHeight))
                    .setVisible(WindowInsetsCompat.Type.ime(), true)
                    .build(),
            )
        }

        val shortCard = card.getUnclippedBoundsInRoot()
        val shortField = field.getUnclippedBoundsInRoot()
        val pinnedClose = close.assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue(shortCard.bottom - shortCard.top < fullCard.bottom - fullCard.top)
        assertTrue(shortField.bottom < originalField.bottom)
        bodyAction("channel").performClick()
        bodyAction("choose_#Lantern").performClick()
        bodyAction("review").performClick()

        val description = compose.onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("chat_services_menu")))
        description.performScrollTo().assertIsDisplayed().performTextInput("A public help channel")
        assertEquals(pinnedClose, close.assertIsDisplayed().getUnclippedBoundsInRoot())
        bodyAction("description").performClick()
        assertEquals(shortCard, card.getUnclippedBoundsInRoot())
        compose.runOnIdle {
            assertEquals("#Lantern", (tasks.single() as ServiceTask.Status).channel)
        }

        bodyAction("register").performClick()
        assertEquals(shortCard, card.getUnclippedBoundsInRoot())
        compose.runOnIdle { registration.complete(ServiceResult.Registered(listOf("Founder: river"))) }
        compose.onNodeWithText("Founder: river").performScrollTo().assertIsDisplayed()
        assertEquals(shortCard, card.getUnclippedBoundsInRoot())
        assertEquals(pinnedClose, close.assertIsDisplayed().getUnclippedBoundsInRoot())
        compose.runOnIdle {
            val submitted = tasks.drop(1).single() as ServiceTask.Register
            assertEquals("#Lantern", submitted.channel)
            assertEquals("A public help channel", submitted.description)
        }

        close.performClick()
        card.assertDoesNotExist()
        assertEquals(shortField, field.getUnclippedBoundsInRoot())
        field.assertIsFocused().assertTextEquals("A separate draft")
        assertEquals(TextRange(3), field.fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange])
    }

    @Test
    fun myAccessRequiresSignInAndAJoinedChannelAndShowsOnlyDirectReadback() {
        val account = mutableStateOf<String?>(null)
        val session = Any()
        val tasks = mutableListOf<ServiceTask>()
        val tray = ServiceTray()
        compose.setContent {
            MaterialTheme {
                Column(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f)) {
                        val menu =
                            ServiceMenu.Guided(2L, "Test network", ServiceNetwork.ERGO, null, account.value, listOf("#Lantern"), session) {
                                tasks += it
                                ServiceResult.Access(role = ServiceAccessRole.FOUNDER_MODE)
                            }
                        tray.Overlay(menu, { error("Not a bouncer") })
                    }
                    tray.Grid()
                }
            }
        }
        click("grid")
        click("task")
        compose.onNodeWithTag("chat_services_my_access_task").assertDoesNotExist()
        compose.runOnIdle { account.value = "river" }
        click("task")
        click("my_access_task")
        compose.onNodeWithTag("chat_services_review").assertDoesNotExist()
        chooseLantern()
        click("review")
        compose.onNodeWithText("Private with ChanServ").assertIsDisplayed()
        compose.onNodeWithText("Role").assertTextEquals("Role", "Founder mode (not ownership)")
        compose.onNodeWithText("Access flags").assertDoesNotExist()
        assertReadOnly("access_result")
        compose.onNodeWithTag("chat_services_settings").assertDoesNotExist()
        compose.runOnIdle {
            assertTrue(tasks.single() is ServiceTask.MyAccess)
            assertEquals("#Lantern", tasks.single().channel)
        }
    }

    @Test
    fun liberaAccessShowsDirectFlagsInsteadOfInventingARole() {
        val menu =
            ServiceMenu.Guided(2L, "Libera.Chat", ServiceNetwork.LIBERA, IrcService.CHANNEL, "river", listOf("#Lantern"), Any()) {
                assertTrue(it is ServiceTask.MyAccess)
                ServiceResult.Access(flags = "+os")
            }
        showMenu(menu)
        click("grid")
        click("task")
        click("my_access_task")
        chooseLantern()
        click("review")
        compose.onNodeWithText("Access flags").assertTextEquals("Access flags", "+os")
        compose.onNodeWithText("Role").assertDoesNotExist()
        assertReadOnly("access_result")
    }

    @Test
    fun accountInfoDistinguishesUnreportedNamesFromExplicitlyNoFoundedChannels() {
        val tasks = mutableListOf<ServiceTask>()
        val channelCount = mutableStateOf<Int?>(0)
        val menu =
            ServiceMenu.Guided(2L, "Test network", ServiceNetwork.ERGO, null, "river", emptyList(), Any()) {
                tasks += it
                ServiceResult.AccountDetails(account = "river", registeredAt = "2024-06-08", founderChannelCount = channelCount.value)
            }
        showMenu(menu)
        click("grid")
        click("NickServ")
        click("account")
        compose.onNodeWithText("Registered on").assertTextEquals("Registered on", "2024-06-08")
        compose.onNodeWithText("Linked nicknames").assertTextEquals("Linked nicknames", "Not reported")
        compose.onNodeWithText("Founded channels").assertTextEquals("Founded channels", "None")
        assertReadOnly("account_details")
        compose.onNodeWithContentDescription("Back").performClick()
        compose.runOnIdle { channelCount.value = null }
        click("account")
        compose.onNodeWithText("Founded channels").assertTextEquals("Founded channels", "Not reported")
        compose.runOnIdle { assertEquals(listOf(ServiceTask.Account, ServiceTask.Account), tasks) }
    }

    @Test
    fun oftcAccountInfoShowsPrimaryAndLinkedNamesAndExplicitVerificationState() {
        val menu =
            ServiceMenu.Guided(2L, "Test network", ServiceNetwork.OFTC, IrcService.ACCOUNT, "river", emptyList(), Any()) {
                assertEquals(ServiceTask.Account, it)
                ServiceResult.AccountDetails(
                    account = "river",
                    primaryNick = "river",
                    linkedNicks = listOf("willow", "ash"),
                    verified = false,
                )
            }
        showMenu(menu)
        click("grid")
        click("account")
        compose.onNodeWithText("Primary nickname").assertTextEquals("Primary nickname", "river")
        compose.onNodeWithText("Linked nicknames").assertTextEquals("Linked nicknames", "willow\nash")
        compose.onNodeWithText("Verified").assertTextEquals("Verified", "No")
        assertReadOnly("account_details")
    }

    @Test
    fun signedInOftcSettingsShowOnOffAndUnknownWithoutEditControls() {
        val tasks = mutableListOf<ServiceTask>()
        val settings = mapOf(OftcChannelSetting.TOPIC_LOCK to true, OftcChannelSetting.PRIVATE to false)
        val menu =
            ServiceMenu.Guided(2L, "Test network", ServiceNetwork.OFTC, IrcService.CHANNEL, "river", listOf("#Lantern"), Any()) {
                tasks += it
                when (it) {
                    is ServiceTask.Status -> ServiceResult.Registered(emptyList(), oftcSettings = settings)
                    is ServiceTask.Settings -> ServiceResult.Settings(details = emptyList(), current = null, oftcSettings = settings)
                    else -> error("Not a read-only channel request")
                }
            }
        showMenu(menu)
        click("grid")
        click("task")
        click("status_task")
        chooseLantern()
        click("review")
        compose.onNodeWithTag("chat_services_oftc_settings").assertDoesNotExist()
        click("settings")
        compose.onNodeWithText("Topic lock").assertTextEquals("Topic lock", "On")
        compose.onNodeWithText("Private channel").assertTextEquals("Private channel", "Off")
        compose.onNodeWithText("Expire bans").assertTextEquals("Expire bans", "Not reported")
        assertReadOnly("oftc_settings")
        compose.onNodeWithTag("chat_services_apply").assertDoesNotExist()
        compose.onNodeWithTag("chat_services_change_on").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(listOf(ServiceTask.Status::class, ServiceTask.Settings::class), tasks.map { it::class })
            assertEquals(listOf("#Lantern", "#Lantern"), tasks.map { it.channel })
        }
    }

    @Test
    fun signedOutOftcStatusIncludesSettingsWithoutASecondRequest() {
        val tasks = mutableListOf<ServiceTask>()
        val menu =
            ServiceMenu.Guided(2L, "Test network", ServiceNetwork.OFTC, IrcService.CHANNEL, null, listOf("#Lantern"), Any()) {
                tasks += it
                ServiceResult.Registered(emptyList(), oftcSettings = mapOf(OftcChannelSetting.AUTO_VOICE to false))
            }
        showMenu(menu)
        click("grid")
        click("task")
        click("status_task")
        chooseLantern()
        click("review")
        compose.onNodeWithText("Automatic voice").assertTextEquals("Automatic voice", "Off")
        assertReadOnly("oftc_settings")
        compose.onNodeWithTag("chat_services_settings").assertDoesNotExist()
        compose.runOnIdle {
            assertTrue(tasks.single() is ServiceTask.Status)
            assertEquals("#Lantern", tasks.single().channel)
        }
    }

    private fun showMenu(menu: ServiceMenu.Guided) {
        val tray = ServiceTray()
        compose.setContent {
            MaterialTheme {
                Column(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f)) { tray.Overlay(menu, { error("Not a bouncer") }) }
                    tray.Grid()
                }
            }
        }
    }

    private fun click(tag: String) {
        compose.onNodeWithTag("chat_services_$tag").performClick()
    }

    private fun chooseLantern() {
        click("channel")
        click("choose_#Lantern")
    }

    private fun assertReadOnly(tag: String) {
        val card = hasTestTag("chat_services_$tag")
        compose.onNode(card).assertExists()
        compose.onAllNodes(hasAnyAncestor(card) and hasClickAction()).assertCountEquals(0)
    }

    @Test
    fun bouncerRowOpensOnlyItsOwnRootAndClosesBeforeNavigation() {
        val tray = ServiceTray()
        var opened: Long? = null
        compose.setContent {
            MaterialTheme {
                Column(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f)) { tray.Overlay(ServiceMenu.Soju(73L, "Home"), { opened = it }) }
                    tray.Grid()
                }
            }
        }
        compose.onNodeWithTag("chat_services_grid").performClick()
        compose.onAllNodesWithTag("chat_services_ChanServ").assertCountEquals(0)
        compose.onNodeWithTag("chat_services_bouncer").performClick()
        compose.onAllNodesWithTag("chat_services_menu").assertCountEquals(0)
        assertEquals(73L, opened)
    }
}
