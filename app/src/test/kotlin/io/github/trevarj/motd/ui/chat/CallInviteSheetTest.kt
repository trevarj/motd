package io.github.trevarj.motd.ui.chat

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import io.github.trevarj.motd.call.CallProvider
import io.github.trevarj.motd.irc.proto.IrcIdentityRules
import io.github.trevarj.motd.ui.theme.MotdTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS-w390dp-h800dp")
class CallInviteSheetTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun partialFailureRetriesOnlyTheNickNotAcceptedForSending() {
        val attempts = mutableListOf<Triple<String, String, List<String>>>()
        val showing = mutableStateOf(true)
        val exactLink = "https://meet.google.com/abc-defg-hij?authuser=1#room"
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                if (showing.value) {
                    CallInviteSheet(
                        conversation = "#lounge",
                        channel = true,
                        network = "Test IRC",
                        canSend = true,
                        memberNicks = listOf("anna", "bob", "me"),
                        selfNick = "me",
                        identityRules = IrcIdentityRules(),
                        providerBases = emptyMap(),
                        initialUrl = "",
                        initialNote = "Join when ready",
                        initialNick = "anna",
                        onDismiss = { showing.value = false },
                        onSend = { url, note, nicks ->
                            attempts += Triple(url, note, nicks.toList())
                            if (attempts.size == 1) CallInviteResult(accepted = 1, failed = listOf("bob")) else CallInviteResult(accepted = 1)
                        },
                    )
                }
            }
        }

        val send = compose.onNodeWithTag("call_invite_send")
        send.assertTextEquals("Send invite to anna").assertIsNotEnabled()
        compose.onNodeWithTag("call_invite_url").performTextReplacement(exactLink)
        compose.onNodeWithTag("call_invite_fields").performScrollToNode(hasText("bob"))
        compose.onNodeWithText("bob").performClick()
        send.assertTextEquals("Send invite to 2 nicks by DM").performClick()
        compose.onNodeWithText("1 invite queued. Only the nicks that couldn’t be queued remain selected.").assertIsDisplayed()
        send.assertTextEquals("Send invite to bob").performClick()
        send.assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(
                listOf(Triple(exactLink, "Join when ready", listOf("anna", "bob")), Triple(exactLink, "Join when ready", listOf("bob"))),
                attempts,
            )
        }
    }

    @Test
    fun launchingProviderOrRoomThenCancellingDoesNotSend() {
        val opened = mutableListOf<String>()
        val uriHandler =
            object : UriHandler {
                override fun openUri(uri: String) {
                    opened += uri
                }
            }
        val showing = mutableStateOf(true)
        val base = "https://calls.example.org/video/"
        val roomLink = "${base}guest-room?guest=true"
        var sends = 0
        compose.setContent {
            CompositionLocalProvider(LocalUriHandler provides uriHandler) {
                MotdTheme(dynamicColor = false) {
                    if (showing.value) {
                        CallInviteSheet(
                            conversation = "#lounge",
                            channel = true,
                            network = "Test IRC",
                            canSend = true,
                            memberNicks = emptyList(),
                            selfNick = "me",
                            identityRules = IrcIdentityRules(),
                            providerBases = mapOf(CallProvider.JITSI to base),
                            initialUrl = "",
                            initialNote = "",
                            initialNick = null,
                            onDismiss = { showing.value = false },
                            onSend = { _, _, _ ->
                                sends++
                                CallInviteResult(accepted = 1)
                            },
                        )
                    }
                }
            }
        }

        compose.onNodeWithTag("call_invite_send").assertTextEquals("Post invite to #lounge").assertIsNotEnabled()
        compose.onNodeWithText("Google Meet").assertDoesNotExist()
        compose.onNodeWithText("Choose provider…").performClick()
        compose.onNodeWithText("Google Meet").assertIsDisplayed()
        compose.onNodeWithText("Mumble").assertIsNotEnabled()
        compose.onNodeWithText("Nextcloud Talk").assertIsNotEnabled()
        compose.onNodeWithText("Element Call").assertIsNotEnabled()
        compose.runOnIdle { assertEquals(emptyList<String>(), opened) }
        compose.onNodeWithText("Jitsi Meet").performClick()
        compose.onNodeWithText("Google Meet").assertDoesNotExist()
        compose.onNodeWithTag("call_invite_url").performTextReplacement(roomLink)
        compose.onNodeWithText("Open room (calls.example.org)").performClick()
        compose.onNodeWithTag("call_invite_cancel").performClick()
        compose.onNodeWithTag("call_invite_send").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(listOf(base, roomLink), opened)
            assertEquals(0, sends)
        }
    }

    @Test
    fun unconfirmedDirectMessageCannotBeRetriedFromTheSheet() {
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                CallInviteSheet(
                    conversation = "bob",
                    channel = false,
                    network = "Test IRC",
                    canSend = true,
                    memberNicks = emptyList(),
                    selfNick = "me",
                    identityRules = IrcIdentityRules(),
                    providerBases = emptyMap(),
                    initialUrl = "https://meet.google.com/abc-defg-hij",
                    initialNote = "",
                    initialNick = null,
                    onDismiss = {},
                    onSend = { _, _, nicks ->
                        assertEquals(emptyList<String>(), nicks)
                        CallInviteResult(uncertain = true)
                    },
                )
            }
        }

        val send = compose.onNodeWithTag("call_invite_send")
        send.assertTextEquals("Send invite to bob").performClick()
        compose.onNodeWithText("Couldn’t confirm which invites were queued. Check the conversations before trying again.").assertIsDisplayed()
        send.assertIsNotEnabled()
        compose.onNodeWithTag("call_invite_cancel").assertTextEquals("Close")
    }
}
