package io.github.trevarj.motd.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.github.trevarj.motd.UiDispatcherResetRule
import io.github.trevarj.motd.data.db.MessageKind
import io.github.trevarj.motd.data.prefs.AvatarStyle
import io.github.trevarj.motd.data.prefs.LayoutDensity
import io.github.trevarj.motd.data.sync.SemanticIdentity
import io.github.trevarj.motd.ui.components.MessageBubble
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
                    Box(Modifier.offset(y = top).travelModifier(ticket, messageId = 1L)) {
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

    @Test
    fun delayedRowLeavesTheMovedComposerAfterKeyboardDismissal() {
        val travel = SendTravel()
        var dismissed by mutableStateOf(false)
        var arrived by mutableStateOf(false)
        compose.setContent {
            SendTravelHost(travel, Modifier.size(200.dp, if (dismissed) 320.dp else 160.dp)) {
                if (arrived) {
                    val ticket = checkNotNull(travel.ticketFor(SemanticIdentity.pendingKey("delayed")))
                    Box(Modifier.offset(y = 216.dp).travelModifier(ticket, messageId = 1L)) {
                        Box(Modifier.size(80.dp, 24.dp).background(Color.Blue).testTag("bubble"))
                    }
                }
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .offset { IntOffset(0, if (dismissed) (-24).dp.roundToPx() else 0) }
                        .size(180.dp, if (dismissed) 32.dp else 48.dp)
                        .testTag("field")
                        .onGloballyPositioned { travel.fieldBounds = it.boundsInWindow() },
                )
            }
        }
        val field = compose.onNodeWithTag("field")
        val submitted = field.fetchSemanticsNode().boundsInRoot
        compose.mainClock.autoAdvance = false
        compose.runOnIdle {
            travel.arm("delayed", { 0 }) { true }
            dismissed = true
        }
        // Wait for the field's real placement before admitting the durable row.
        compose.mainClock.advanceTimeUntil(1_000) { field.fetchSemanticsNode().boundsInRoot.bottom > submitted.bottom }
        val moved = field.fetchSemanticsNode().boundsInRoot
        compose.runOnIdle { arrived = true }
        val bubbles = compose.onAllNodesWithTag("bubble")
        compose.mainClock.advanceTimeUntil(1_000) { bubbles.fetchSemanticsNodes().isNotEmpty() }
        val bubble = compose.onNodeWithTag("bubble")
        val start = bubble.fetchSemanticsNode().boundsInRoot
        assertEquals("Departure follows the field bottom with the original draft height", moved.bottom - submitted.height / 2f, start.center.y, 1f)
        compose.mainClock.advanceTimeBy(240)
        assertTrue("Travel still goes up to the row", bubble.fetchSemanticsNode().boundsInRoot.bottom < start.top)
    }

    @Test
    fun twoLineBubbleTravelsFromComposerAndSettlesInOriginalRow() {
        val travel = SendTravel()
        val body = "Hello!"
        val sender = "alice"
        val time = "12:34"
        val canvas = Color.Magenta
        var sent by mutableStateOf(false)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                MotdTheme(layoutDensity = LayoutDensity.TWO_LINE, avatarStyle = AvatarStyle.INITIALS, syncSystemBars = false) {
                    SendTravelHost(travel, Modifier.size(280.dp, 216.dp).background(canvas).testTag("viewport")) {
                        key(sent) {
                            val container =
                                if (sent) {
                                    val ticket = checkNotNull(travel.ticketFor(SemanticIdentity.pendingKey(body)))
                                    Modifier.travelModifier(ticket, messageId = 1L)
                                } else {
                                    Modifier
                                }
                            MessageBubble(
                                sender = sender,
                                text = body,
                                timeMs = 0L,
                                formattedTime = time,
                                isSelf = true,
                                kind = MessageKind.PRIVMSG,
                                showSender = true,
                                modifier = Modifier.width(220.dp).offset(y = 24.dp),
                                containerModifier = container,
                            )
                        }
                        Box(
                            Modifier
                                .align(Alignment.BottomEnd)
                                // Leave room below the editor for the scaled Two-line backing's padded ends.
                                .offset(y = (-12).dp)
                                .size(208.dp, 48.dp)
                                .background(canvas)
                                .border(1.dp, Color.Gray)
                                .testTag("composer")
                                .onGloballyPositioned { travel.fieldBounds = it.boundsInWindow() },
                        )
                    }
                }
            }
        }

        val viewport = compose.onNodeWithTag("viewport")
        val viewportBounds = viewport.getUnclippedBoundsInRoot()
        val field = compose.onNodeWithTag("composer").getUnclippedBoundsInRoot()
        val content = listOf(body, sender, time).map { compose.onNodeWithText(it, useUnmergedTree = true) }
        val original = content.map { it.getUnclippedBoundsInRoot() }
        val target = original.first()
        assertEquals("Two-line body starts under its nick, not at the outgoing right edge", viewportBounds.left + 38.dp, target.left)
        assertEquals(original[1].left, target.left)
        assertTrue(target.top > original[1].top)

        val baseline = viewport.captureToImage().asAndroidBitmap()
        // The middle of the viewport at body height samples backing away from the text and corners.
        val sampleX = baseline.width / 2
        val targetY = (target.top - viewportBounds.top).value.toInt() + 2
        val backing = baseline.getPixel(sampleX, targetY)
        assertTrue("The original row has visible backing", backing != canvas.toArgb())

        compose.mainClock.autoAdvance = false
        compose.runOnIdle {
            travel.arm(body, { 0 }) { true }
            sent = true
        }
        val message = content.first()
        compose.mainClock.advanceTimeUntil(1_000) { message.getUnclippedBoundsInRoot().left > target.left }
        val start = message.getUnclippedBoundsInRoot()
        assertTrue("The message starts inside the composer", start.left in field.left..field.right && start.top in field.top..field.bottom)
        val departure = viewport.captureToImage().asAndroidBitmap()
        val startY = (start.top - viewportBounds.top).value.toInt() + 2
        assertEquals("The composer covers the starting position", canvas.toArgb(), baseline.getPixel(sampleX, startY))
        assertEquals("Backing moves with the message", backing, departure.getPixel(sampleX, startY))
        assertEquals("Backing does not remain at the target", canvas.toArgb(), departure.getPixel(sampleX, targetY))

        compose.mainClock.advanceTimeBy(48)
        val moving = message.getUnclippedBoundsInRoot()
        assertTrue("The body moves up and left toward its row", moving.top > target.top && moving.top < start.top && moving.left > target.left && moving.left < start.left)

        compose.mainClock.advanceTimeBy(240)
        assertEquals("Body, nick, and time return to their original placement", original, content.map { it.getUnclippedBoundsInRoot() })
        assertTrue("The settled row renders the original content and backing", baseline.sameAs(viewport.captureToImage().asAndroidBitmap()))
    }
}
