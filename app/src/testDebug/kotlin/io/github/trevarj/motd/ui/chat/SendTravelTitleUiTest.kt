package io.github.trevarj.motd.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTouchHeightIsEqualTo
import androidx.compose.ui.test.assertTouchWidthIsEqualTo
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.trevarj.motd.UiDispatcherResetRule
import io.github.trevarj.motd.data.db.MessageKind
import io.github.trevarj.motd.data.prefs.AvatarStyle
import io.github.trevarj.motd.data.prefs.LayoutDensity
import io.github.trevarj.motd.data.sync.SemanticIdentity
import io.github.trevarj.motd.ui.components.Composer
import io.github.trevarj.motd.ui.components.MessageBubble
import io.github.trevarj.motd.ui.theme.MotdTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp")
class SendTravelTitleUiTest {
    private val scale =
        object : MotionDurationScale {
            override var scaleFactor by mutableFloatStateOf(1f)
        }

    @get:Rule(order = 0)
    val dispatcher = UiDispatcherResetRule()

    @get:Rule(order = 1)
    val compose = createComposeRule(effectContext = scale)

    @Test
    fun cancellingSendReleasesTheFaceWithoutSendingOrShrinkingTheTarget() {
        var draft by mutableStateOf(TextFieldValue("Keep this"))
        var sends = 0
        compose.setContent {
            MotdTheme(dynamicColor = false, syncSystemBars = false) {
                MaterialTheme(colorScheme = darkColorScheme(primary = Color.White, onPrimary = Color.Black, secondaryContainer = Color.Black)) {
                    Composer(value = draft, onValueChange = { draft = it }, onSend = { sends++ }, enabled = true)
                }
            }
        }
        compose.mainClock.autoAdvance = false
        val send = compose.onNodeWithTag("chat_composer_send")

        fun faceInset(): Int {
            val face = send.captureToImage().asAndroidBitmap()
            return (0 until face.width / 3).first { (face.getPixel(it, face.height / 2) and 255) > 180 }
        }

        val resting = faceInset()
        send.performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(144)
        send.assertTouchHeightIsEqualTo(48.dp).assertTouchWidthIsEqualTo(48.dp)
        assertTrue("The face compresses inside the original hit target", faceInset() > resting)
        send.performTouchInput { cancel() }
        compose.mainClock.advanceTimeBy(480)
        assertEquals(resting, faceInset())
        compose.runOnIdle { scale.scaleFactor = 0f }
        compose.mainClock.advanceTimeByFrame()
        send.performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(144)
        assertEquals("Reduced motion keeps the full face", resting, faceInset())
        send.performTouchInput { cancel() }
        compose.runOnIdle {
            assertEquals(0, sends)
            assertEquals("Keep this", draft.text)
        }
    }

    @Test
    fun pendingLightMirrorsWithinTheMovingRowAndDropsWithItsClaim() {
        val travel = SendTravel()
        var row by mutableStateOf<SendTravelTicket?>(null)
        var direction by mutableStateOf(LayoutDirection.Ltr)
        var following by mutableStateOf(true)
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides direction, LocalDensity provides Density(2f)) {
                MaterialTheme(colorScheme = darkColorScheme(primary = Color.White, primaryContainer = Color.Black)) {
                    SendTravelHost(travel, Modifier.size(192.dp, 160.dp).background(Color.Black).testTag("viewport")) {
                        row?.let { ticket ->
                            Box(Modifier.offset(12.dp, 28.dp).travelModifier(ticket, messageId = 1L)) {
                                Box(Modifier.size(140.dp, 36.dp).background(Color.Black).testTag("row"))
                            }
                        }
                        Box(
                            Modifier
                                .align(Alignment.BottomCenter)
                                .size(180.dp, 44.dp)
                                .onGloballyPositioned { travel.fieldBounds = it.boundsInWindow() },
                        )
                    }
                }
            }
        }
        compose.mainClock.autoAdvance = false
        val viewport = compose.onNodeWithTag("viewport")

        fun claim(
            label: String,
            late: Boolean = false,
        ) {
            compose.runOnIdle {
                travel.arm(label, { 0 }) { following }
                if (late) ShadowSystemClock.advanceBy(Duration.ofMillis(510))
                row = checkNotNull(travel.ticketFor(SemanticIdentity.pendingKey(label)))
            }
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
            compose.mainClock.advanceTimeBy(64)
        }

        fun light(): Offset? {
            val image = viewport.captureToImage().asAndroidBitmap()
            val pixels = IntArray(image.width * image.height)
            image.getPixels(pixels, 0, image.width, 0, 0, image.width, image.height)
            val index = pixels.indices.maxBy { pixels[it] and 255 }
            if ((pixels[index] and 255) < 32) return null
            return viewport.fetchSemanticsNode().boundsInRoot.topLeft + Offset((index % image.width).toFloat(), (index / image.width).toFloat())
        }

        fun assertOnEdge(leading: Boolean) {
            val crest = checkNotNull(light())
            val bounds = compose.onNodeWithTag("row").fetchSemanticsNode().boundsInRoot
            assertTrue("The accent rides the top edge, not the body", crest.y in bounds.top - 1f..bounds.top + bounds.height / 6f)
            assertEquals(leading == (direction == LayoutDirection.Ltr), crest.x < bounds.center.x)
        }

        claim("normal")
        assertOnEdge(leading = true)
        compose.mainClock.advanceTimeBy(80)
        assertOnEdge(leading = false)
        compose.mainClock.advanceTimeBy(120)
        assertNull(light())

        compose.runOnIdle { direction = LayoutDirection.Rtl }
        claim("queued")
        assertOnEdge(leading = true)
        compose.mainClock.advanceTimeBy(80)
        assertOnEdge(leading = false)
        compose.runOnIdle { following = false }
        compose.mainClock.advanceTimeByFrame()
        assertNull(light())
        compose.runOnIdle { following = true }
        compose.mainClock.advanceTimeByFrame()
        assertNull(light())

        claim("expired", late = true)
        assertNull(light())
        compose.runOnIdle { scale.scaleFactor = 0f }
        claim("motion-off")
        assertNull(light())
    }

    @Test
    fun emptyFocusedFieldYieldsOnlyWhileTheClaimedBubbleOverlapsIt() {
        val travel = SendTravel()
        var draft by mutableStateOf(TextFieldValue("First"))
        var submission = 0
        var row by mutableStateOf<SendTravelTicket?>(null)
        val placeholder = "Message"
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                MotdTheme(dynamicColor = false, layoutDensity = LayoutDensity.COMFORTABLE, syncSystemBars = false) {
                    MaterialTheme(colorScheme = darkColorScheme(primary = Color.White, secondaryContainer = Color.Black)) {
                        SendTravelHost(travel, Modifier.size(360.dp, 240.dp)) {
                            row?.let { ticket ->
                                MessageBubble(
                                    sender = "me",
                                    text = "Outgoing",
                                    timeMs = 0L,
                                    formattedTime = "6:21",
                                    isSelf = true,
                                    pending = true,
                                    kind = MessageKind.PRIVMSG,
                                    showSender = false,
                                    modifier = Modifier.offset(y = 100.dp),
                                    containerModifier = Modifier.travelModifier(ticket, messageId = submission.toLong()).testTag("bubble"),
                                )
                            }
                            Box(Modifier.align(Alignment.BottomCenter)) {
                                Composer(
                                    value = draft,
                                    onValueChange = { draft = it },
                                    onSend = {
                                        row = null
                                        travel.arm((++submission).toString(), { 0 }) { true }
                                        draft = TextFieldValue()
                                    },
                                    enabled = true,
                                    placeholder = placeholder,
                                    onFieldPositioned = { travel.fieldBounds = it },
                                )
                            }
                        }
                    }
                }
            }
        }
        val field = compose.onNodeWithTag("chat_composer_field")
        val bubble = compose.onNodeWithTag("bubble", useUnmergedTree = true)
        field.performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        compose.mainClock.autoAdvance = false

        fun leadingInk(): Boolean {
            val image = field.captureToImage().asAndroidBitmap()
            return (0 until 10).any { x -> (0 until image.height).any { y -> (image.getPixel(x, y) and 255) > 100 } }
        }

        fun overlaps(): Boolean = bubble.fetchSemanticsNode().boundsInRoot.overlaps(field.fetchSemanticsNode().boundsInRoot)

        fun launch() {
            compose.onNodeWithTag("chat_composer_send").performClick()
            compose.mainClock.advanceTimeBy(80)
            field.assertIsFocused()
            compose.onNodeWithText(placeholder, useUnmergedTree = true).assertExists()
            assertTrue("Waiting for a durable row must not blank the field", leadingInk())
            compose.runOnIdle { row = checkNotNull(travel.ticketFor(SemanticIdentity.pendingKey(submission.toString()))) }
            val bubbles = compose.onAllNodesWithTag("bubble", useUnmergedTree = true)
            compose.mainClock.advanceTimeUntil(1_000) { bubbles.fetchSemanticsNodes().isNotEmpty() }
            assertTrue(overlaps())
            assertTrue("Neither the caret nor a partial placeholder should peek beside the bubble", !leadingInk())
            field.assertIsFocused()
            compose.onNodeWithText(placeholder, useUnmergedTree = true).assertExists()
        }

        launch()
        compose.mainClock.advanceTimeUntil(500) { !overlaps() }
        assertTrue("Restore the decoration on clearance, before landing", leadingInk() && row?.finished == false)
        compose.mainClock.advanceTimeBy(240)
        field.performTextInput("Second")
        compose.mainClock.advanceTimeBy(80)
        launch()
        field.performTextInput("My next draft")
        compose.mainClock.advanceTimeByFrame()
        assertTrue("New typing paints even during overlap", overlaps() && leadingInk())
        compose.runOnIdle { assertEquals("My next draft", draft.text) }
    }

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
