package io.github.trevarj.motd.ui.settings.bouncer

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import io.github.trevarj.motd.UiDispatcherResetRule
import io.github.trevarj.motd.data.db.BouncerTranscriptRow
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
class BouncerConsoleOutputUiTest {
    @get:Rule(order = 1)
    val uiDispatcher = UiDispatcherResetRule()

    @get:Rule val compose = createComposeRule()

    private val transcript get() = compose.onNodeWithTag("bouncer_console_transcript")
    private val cue get() = compose.onNodeWithTag("bouncer_console_new_output")
    private val field get() = compose.onNodeWithTag("bouncer_console_input")
    private var rows by mutableStateOf(emptyList<BouncerTranscriptRow>())
    private val submissions = mutableListOf<String>()

    @Test
    fun parkedBurstKeepsAnchorAndDraftUntilTappedThenRevealsWholeLastLine() {
        showConsole()
        field.performTextInput("unsent command")
        transcript.performScrollToIndex(40)
        val anchor = compose.onNodeWithText("reply 42")
        val anchorBounds = anchor.assertIsDisplayed().getUnclippedBoundsInRoot()
        val fieldBounds = field.getUnclippedBoundsInRoot()
        val viewport = transcript.getUnclippedBoundsInRoot()
        val lastReply = (1..80).joinToString("\n") { "response line $it" }

        append(row(101))
        cue.assertIsDisplayed()
        append(row(102), row(103, text = lastReply))
        compose.onAllNodesWithTag("bouncer_console_new_output").assertCountEquals(1)
        assertEquals(anchorBounds, anchor.getUnclippedBoundsInRoot())
        assertEquals(viewport, transcript.getUnclippedBoundsInRoot())
        assertEquals(fieldBounds, field.getUnclippedBoundsInRoot())
        assertTrue(cue.getUnclippedBoundsInRoot().bottom <= fieldBounds.top)

        cue.performClick()
        cue.assertDoesNotExist()
        val reply = compose.onNodeWithText(lastReply).assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue("Reply must be taller than the viewport", reply.bottom - reply.top > viewport.bottom - viewport.top)
        assertTrue("Last line must fit above the field", reply.bottom <= viewport.bottom)
        val range = transcript.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange]
        compose.runOnIdle { assertEquals(range.maxValue(), range.value(), 0f) }
        field.assertTextContains("unsent command")
        assertTrue(submissions.isEmpty())
    }

    @Test
    fun parkedLiveReplyBeforeItsTrailingCommandShowsCueWithoutMovingTheReader() {
        showConsole()
        transcript.performScrollToIndex(40)
        val anchor = compose.onNodeWithText("reply 42")
        val bounds = anchor.assertIsDisplayed().getUnclippedBoundsInRoot()
        val command =
            row(68_862, text = "network status").copy(sender = "me", isSelf = true, serverTime = 1_796_836_081_269L)
        append(command)
        cue.assertDoesNotExist()

        val reply = row(68_863).copy(serverTime = 1_796_836_080_901L)
        append(reply)
        cue.assertIsDisplayed()
        assertEquals(bounds, anchor.getUnclippedBoundsInRoot())
        cue.performClick()
        compose.onNodeWithText(reply.text).assertIsDisplayed()
        compose.onNodeWithText(command.text).assertIsDisplayed()
        cue.assertDoesNotExist()
    }

    @Test
    fun liveAppendDuringHeldDragWaitsUntilTheReaderSettles() {
        showConsole()
        transcript.performScrollToIndex(40)
        transcript.performTouchInput {
            down(center)
            moveBy(Offset(0f, height * 0.25f))
        }
        append(row(101))
        cue.assertDoesNotExist()
        transcript.performTouchInput {
            advanceEventTime(200)
            up()
        }
        cue.assertIsDisplayed()
    }

    @Test
    fun initialRowsAndLiveAppendWhileAtEndDoNotShowCue() {
        showConsole()
        cue.assertDoesNotExist()
        transcript.performScrollToIndex(rows.lastIndex)
        compose.onNodeWithText("reply 100").assertIsDisplayed()
        append(row(101))
        cue.assertDoesNotExist()
    }

    @Test
    fun parkedHistoryAndReplacementDoNotShowCueAndManualEndClearsIt() {
        showConsole()
        transcript.performScrollToIndex(40)
        append(row(101, live = false))
        cue.assertDoesNotExist()
        compose.runOnIdle { rows = (201..300).map { row(it) } }
        cue.assertDoesNotExist()

        transcript.performScrollToIndex(40)
        append(row(301))
        cue.assertIsDisplayed()
        transcript.performScrollToIndex(rows.lastIndex)
        compose.onNodeWithText("reply 301").assertIsDisplayed()
        cue.assertDoesNotExist()
    }

    private fun showConsole() {
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                ConsolePanel(
                    state = BouncerNetworksUiState(transcript = rows),
                    connected = true,
                    callbacks = BouncerControlCallbacks(onSubmitConsole = { submissions.add(it) }),
                )
            }
        }
        compose.runOnIdle { rows = (1..100).map { row(it) } }
        compose.waitForIdle()
    }

    private fun append(vararg appended: BouncerTranscriptRow) {
        compose.runOnIdle { rows = (rows + appended).sortedBy { it.serverTime }.takeLast(100) }
    }

    private fun row(
        id: Int,
        text: String = "reply $id",
        live: Boolean = true,
    ) = BouncerTranscriptRow(
        id = id.toLong(),
        sender = "BouncerServ",
        text = text,
        serverTime = id.toLong(),
        isSelf = false,
        live = live,
    )
}
