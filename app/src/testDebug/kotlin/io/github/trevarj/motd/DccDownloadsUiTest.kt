package io.github.trevarj.motd

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import io.github.trevarj.motd.data.db.DccAddressKind
import io.github.trevarj.motd.data.db.DccDirection
import io.github.trevarj.motd.data.db.DccTransferEntity
import io.github.trevarj.motd.data.db.DccTransferProtocol
import io.github.trevarj.motd.data.db.DccTransferState
import io.github.trevarj.motd.ui.components.EmojiSnackbarHost
import io.github.trevarj.motd.ui.components.LocalTransientFeedback
import io.github.trevarj.motd.ui.components.rememberFeedbackReporter
import io.github.trevarj.motd.ui.settings.DirectConnectionsContent
import io.github.trevarj.motd.ui.theme.MotdTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class DccDownloadsUiTest {
    @get:Rule(order = 1)
    val uiDispatcher = UiDispatcherResetRule()

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun directConnections_exportsOnlyCompletedIncomingFilesAndReportsSuccessOrFailure() {
        val received = transfer()
        val calls = mutableListOf<Long>()
        val snackbar = SnackbarHostState()
        var fail = false
        compose.setContent {
            MotdTheme {
                CompositionLocalProvider(LocalTransientFeedback provides rememberFeedbackReporter { snackbar }) {
                    Column {
                        EmojiSnackbarHost(snackbar)
                        Box(Modifier.weight(1f)) {
                            DirectConnectionsContent(
                                transfers =
                                    listOf(
                                        received,
                                        received.copy(id = 2, direction = DccDirection.OUTGOING),
                                        received.copy(id = 3, state = DccTransferState.FAILED),
                                        received.copy(id = 4, state = DccTransferState.ACTIVE),
                                        received.copy(id = 5, destinationUri = null),
                                    ),
                                onBack = {},
                                onRemove = {},
                                onSaveToDownloads = { id ->
                                    calls += id
                                    if (fail) throw IOException("retained file unavailable")
                                },
                            )
                        }
                    }
                }
            }
        }
        val resources = RuntimeEnvironment.getApplication().resources
        compose.onNodeWithTag("settings_direct_connections_disclosure").assertIsDisplayed()
        compose.onNodeWithText(resources.getString(R.string.settings_direct_connections_disclosure_desc)).assertIsDisplayed()
        compose.onNodeWithText(resources.getString(R.string.settings_direct_connections_mode_desc)).assertIsDisplayed()
        (2..5).forEach { compose.onNodeWithTag("dcc_download_menu_$it").assertDoesNotExist() }
        compose
            .onNodeWithTag("dcc_download_menu_1")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        compose.onNodeWithTag("dcc_save_to_downloads_1").assertIsDisplayed().performClick()
        compose.onNodeWithText(resources.getString(R.string.dcc_saved_to_downloads)).assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(listOf(1L), calls)
            requireNotNull(snackbar.currentSnackbarData).dismiss()
            fail = true
        }
        compose.onNodeWithTag("dcc_download_menu_1").performClick()
        compose.onNodeWithTag("dcc_save_to_downloads_1").performClick()
        compose.onNodeWithText(resources.getString(R.string.dcc_save_to_downloads_failed)).assertIsDisplayed()
        compose.runOnIdle { assertEquals(listOf(1L, 1L), calls) }
    }

    private fun transfer() =
        DccTransferEntity(
            id = 1,
            networkId = 1,
            timelineEventId = null,
            offerKey = "fixture",
            direction = DccDirection.INCOMING,
            protocol = DccTransferProtocol.SEND,
            peerNick = "books_bot",
            normalizedPeer = "books_bot",
            filename = "Search results.zip",
            displayFilename = "Search results.zip",
            address = "8.8.8.8",
            addressKind = DccAddressKind.IPV4_DOTTED,
            port = 5000,
            sizeBytes = 100,
            token = null,
            state = DccTransferState.COMPLETED,
            bytesTransferred = 100,
            destinationUri = "file:///private/ebooks-results/1.zip",
            createdAt = 1,
            expiresAt = null,
            completedAt = 2,
            updatedAt = 2,
        )
}
