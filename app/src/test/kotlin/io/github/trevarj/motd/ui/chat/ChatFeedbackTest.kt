package io.github.trevarj.motd.ui.chat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.TextField
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import io.github.trevarj.motd.ui.components.ToolsRise
import io.github.trevarj.motd.ui.theme.MotdTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS-w640dp-h440dp")
class ChatFeedbackTest {
    @get:Rule val compose = createComposeRule()

    private val host = SnackbarHostState()
    private val request = mutableStateOf(false)
    private val paneHeight = mutableStateOf(280.dp)
    private var result: SnackbarResult? = null

    @Test
    fun wrappedFailureKeepsTheEditorFocusedAndClearAndItsActionReachable() {
        showPane {
            host.showSnackbar(
                message = "This photo album could not be sent. Put the separate links back in the draft to try again.",
                actionLabel = "Separate links",
                duration = SnackbarDuration.Indefinite,
            )
        }
        val editor = compose.onNodeWithTag("draft")
        editor.performClick().assertIsFocused()
        val before = editor.getUnclippedBoundsInRoot()

        compose.runOnIdle { request.value = true }
        compose.onNodeWithText("Separate links").performScrollTo().assertIsDisplayed()
        val notice = compose.onNodeWithTag("chat_feedback_host").getUnclippedBoundsInRoot()
        editor.assertIsFocused()
        assertEquals(before, editor.getUnclippedBoundsInRoot())
        assertTrue(notice.left >= before.left && notice.right <= before.right)
        assertTrue(notice.bottom <= before.top - ToolsRise)
        compose.onNodeWithText("Separate links").performClick()
        compose.runOnIdle { assertEquals(SnackbarResult.ActionPerformed, result) }
    }

    @Test
    fun undoWaitsForUsableSpaceInsteadOfExpiringBehindTheEditor() {
        paneHeight.value = 140.dp
        showPane { host.showSnackbar(DraftUndoNotice("Undo")) }
        compose.runOnIdle { request.value = true }
        val undo = compose.onNodeWithTag("chat_feedback_undo")
        undo.assertDoesNotExist()
        compose.mainClock.advanceTimeBy(12_000)
        compose.runOnIdle {
            assertNull(result)
            paneHeight.value = 280.dp
        }
        undo.assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(SnackbarResult.ActionPerformed, result) }
    }

    private fun showPane(feedback: suspend () -> SnackbarResult) {
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                LaunchedEffect(request.value) {
                    if (request.value) result = feedback()
                }
                Box(Modifier.fillMaxSize()) {
                    Box(Modifier.align(Alignment.TopEnd).width(212.dp).height(paneHeight.value)) {
                        TimelineTopOverlays(
                            modifier = Modifier.padding(timelineOverlayPadding(PaddingValues(top = 44.dp), PaddingValues(bottom = 64.dp))),
                            audioPlayer = {},
                            historyFailure = {},
                            staleChip = {},
                            feedback = { TimelineFeedbackHost(host) },
                        )
                        TextField(
                            value = "Unsent draft",
                            onValueChange = {},
                            modifier =
                                Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth()
                                    .height(64.dp)
                                    .testTag("draft"),
                        )
                    }
                }
            }
        }
    }
}
