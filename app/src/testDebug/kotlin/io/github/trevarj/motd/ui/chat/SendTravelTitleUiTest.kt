package io.github.trevarj.motd.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.trevarj.motd.UiDispatcherResetRule
import io.github.trevarj.motd.data.sync.SemanticIdentity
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
@Config(sdk = [35], qualifiers = "w411dp-h891dp")
class SendTravelTitleUiTest {
    @get:Rule(order = 0)
    val dispatcher = UiDispatcherResetRule()

    @get:Rule(order = 1)
    val compose = createComposeRule()

    @Test
    fun bubbleLandingBehindTitlePaintsInlineWithoutTravel() {
        val travel = SendTravel()
        var titleHeightPx = 0
        var destinationTop by mutableStateOf<Dp?>(null)
        compose.setContent {
            SendTravelHost(travel, Modifier.size(180.dp, 128.dp)) {
                destinationTop?.let { top ->
                    val ticket = checkNotNull(travel.ticketFor(SemanticIdentity.pendingKey(top.toString())))
                    Box(Modifier.offset(y = top).then(ticket.travelModifier(messageId = 1L))) {
                        Box(Modifier.size(80.dp, 24.dp).background(Color.Blue).testTag("bubble_$top"))
                    }
                }
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(32.dp)
                        .background(Color.Gray)
                        .onGloballyPositioned { travel.fieldBounds = it.boundsInWindow() },
                )
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .background(Color.Black)
                        .onSizeChanged { titleHeightPx = it.height },
                )
            }
        }
        compose.mainClock.autoAdvance = false

        fun sendTo(top: Dp): SemanticsNodeInteraction {
            compose.runOnIdle {
                travel.arm(top.toString(), { titleHeightPx }) { true }
                destinationTop = top
            }
            val sent = compose.onAllNodesWithTag("bubble_$top", useUnmergedTree = true)
            compose.mainClock.advanceTimeUntil(1_000) { sent.fetchSemanticsNodes().isNotEmpty() }
            return compose.onNodeWithTag("bubble_$top", useUnmergedTree = true)
        }

        // The row fits above the composer in both cases; only its first placement crosses the title.
        val occluded = sendTo(40.dp)
        val occludedAtStart = occluded.getUnclippedBoundsInRoot()
        compose.mainClock.advanceTimeBy(240)
        assertEquals(occludedAtStart, occluded.getUnclippedBoundsInRoot())

        val clear = sendTo(64.dp)
        val clearAtStart = clear.getUnclippedBoundsInRoot()
        compose.mainClock.advanceTimeBy(240)
        assertTrue("An unobscured row still travels up from the composer", clearAtStart.top > clear.getUnclippedBoundsInRoot().top)
    }
}
