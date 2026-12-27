package io.github.trevarj.motd.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Rect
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
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsEnabled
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
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.AnnotatedString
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
import io.github.trevarj.motd.ui.components.ComposerReply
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
    fun pendingAndAcceptedBubblesKeepReadableInkAndAnEvenEdgeInBothDirections() {
        val travel = SendTravel()
        val message = "Meet at six?"
        var row by mutableStateOf<SendTravelTicket?>(null)
        var pending by mutableStateOf(true)
        var direction by mutableStateOf(LayoutDirection.Ltr)
        var following by mutableStateOf(true)
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides direction, LocalDensity provides Density(2f)) {
                MotdTheme(dynamicColor = false, layoutDensity = LayoutDensity.COMFORTABLE, syncSystemBars = false) {
                    MaterialTheme(colorScheme = darkColorScheme(primary = Color.White, primaryContainer = Color.Black)) {
                        SendTravelHost(travel, Modifier.size(200.dp, 220.dp).background(Color.Black)) {
                            row?.let { ticket ->
                                MessageBubble(
                                    sender = "me",
                                    text = message,
                                    timeMs = 0L,
                                    formattedTime = "6:21",
                                    isSelf = true,
                                    pending = pending,
                                    kind = MessageKind.PRIVMSG,
                                    showSender = false,
                                    modifier = Modifier.offset(y = 24.dp).testTag(ticket.key),
                                    containerModifier = Modifier.travelModifier(ticket, messageId = 1L).testTag("bubble"),
                                )
                            }
                            Box(
                                Modifier
                                    .align(Alignment.BottomCenter)
                                    .size(184.dp, 72.dp)
                                    .testTag("field")
                                    .onGloballyPositioned { travel.fieldBounds = it.boundsInWindow() },
                            )
                        }
                    }
                }
            }
        }
        val field = compose.onNodeWithTag("field").fetchSemanticsNode().boundsInRoot
        compose.mainClock.autoAdvance = false
        val bubble = compose.onNodeWithTag("bubble", useUnmergedTree = true)
        val body = compose.onNodeWithText(message, useUnmergedTree = true)

        fun claim(
            label: String,
            late: Boolean = false,
        ) {
            val key = SemanticIdentity.pendingKey(label)
            compose.runOnIdle {
                travel.arm(label, { 0 }) { following }
                if (late) ShadowSystemClock.advanceBy(Duration.ofMillis(510))
                pending = true
                row = checkNotNull(travel.ticketFor(key))
            }
            val claimed = compose.onAllNodesWithTag(key, useUnmergedTree = true)
            compose.mainClock.advanceTimeUntil(1_000) { claimed.fetchSemanticsNodes().isNotEmpty() }
        }

        fun readableBubble(): Rect {
            val bounds = bubble.fetchSemanticsNode().boundsInRoot
            val text = body.fetchSemanticsNode().boundsInRoot.translate(-bounds.topLeft)
            val image = bubble.captureToImage().asAndroidBitmap()
            val fill = image.getPixel(image.width / 2, image.height - 4)
            assertTrue("The backing travels with the message", fill != Color.Black.toArgb())
            val edge = image.width / 4 until image.width * 3 / 4
            assertTrue("The top edge keeps the same fill as the bottom", (2..7).all { y -> edge.all { x -> image.getPixel(x, y) == fill } })
            val inkColumns =
                (text.left.toInt() until text.right.toInt()).count { x ->
                    (text.top.toInt() until text.bottom.toInt()).any { y -> (image.getPixel(x, y) and 255) > 160 }
                }
            assertTrue("Bright text spans the moving body", inkColumns > text.width / 4)
            return bounds
        }

        fun flight(label: String): Rect {
            claim(label)
            val start = bubble.fetchSemanticsNode().boundsInRoot
            assertEquals(field.center.y, start.center.y, 1f)
            compose.mainClock.advanceTimeBy(64)
            val queued = readableBubble()
            compose.runOnIdle { pending = false }
            compose.mainClock.advanceTimeBy(64)
            val accepted = readableBubble()
            assertTrue("Acceptance continues the same ascent", start.top > queued.top && queued.top > accepted.top)
            assertTrue("The bubble follows the outgoing edge", if (direction == LayoutDirection.Ltr) accepted.right > queued.right else accepted.left < queued.left)
            return accepted
        }

        val moving = flight("normal")
        compose.mainClock.advanceTimeBy(120)
        assertTrue("The bubble finishes above the composer", readableBubble().top < moving.top)

        compose.runOnIdle { direction = LayoutDirection.Rtl }
        val mirrored = flight("queued")
        compose.runOnIdle { following = false }
        compose.mainClock.advanceTimeByFrame()
        val inline = readableBubble()
        assertTrue("Leaving the live edge places the message inline", inline.top < mirrored.top)
        compose.runOnIdle { following = true }
        compose.mainClock.advanceTimeByFrame()
        assertEquals(inline, bubble.fetchSemanticsNode().boundsInRoot)

        claim("expired", late = true)
        assertEquals(inline, bubble.fetchSemanticsNode().boundsInRoot)
        compose.runOnIdle { scale.scaleFactor = 0f }
        claim("motion-off")
        assertEquals(inline, bubble.fetchSemanticsNode().boundsInRoot)
    }

    @Test
    fun clearedEditorBridgesTheMeasuredLineUntilTheRealBodyClaimsItOrTimesOut() {
        val travel = SendTravel()
        var draft by mutableStateOf(TextFieldValue("First departure"))
        var submitted = ""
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
                                    text = submitted,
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
                                        submitted = draft.text
                                        travel.arm((++submission).toString(), { 0 }) { true }
                                        draft = TextFieldValue()
                                    },
                                    enabled = true,
                                    placeholder = placeholder,
                                    showEmojiTool = true,
                                    onAttachment = {},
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

        fun rightmostInk(): Int {
            val image = field.captureToImage().asAndroidBitmap()
            return (image.width - 1 downTo 0).first { x -> (0 until image.height).any { y -> (image.getPixel(x, y) and 255) > 100 } }
        }

        fun submit() {
            val before = rightmostInk()
            val editor = field.fetchSemanticsNode().boundsInRoot
            compose.onNodeWithTag("chat_composer_send").assertIsEnabled().performClick()
            compose.mainClock.advanceTimeBy(160)
            val cleared = field.fetchSemanticsNode().boundsInRoot
            assertTrue("The attachment reclaims only trailing space", cleared.left == editor.left && cleared.right < editor.right)
            field.assertIsFocused().assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
            compose.onNodeWithText(placeholder, useUnmergedTree = true).assertExists()
            compose.onNodeWithText(submitted, useUnmergedTree = true).assertDoesNotExist()
            assertEquals("The submitted line stays in place without a second editor or row", before.toFloat(), rightmostInk().toFloat(), 3f)
        }

        fun launch() {
            submit()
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
        field.performTextInput("Second departure")
        compose.mainClock.advanceTimeBy(80)
        launch()
        field.performTextInput("My next draft")
        compose.mainClock.advanceTimeByFrame()
        assertTrue("New typing paints even during overlap", overlaps() && leadingInk())
        compose.runOnIdle { assertEquals("My next draft", draft.text) }

        compose.mainClock.advanceTimeBy(240)
        submit()
        val held = rightmostInk()
        compose.mainClock.advanceTimeBy(128)
        val placeholderEdge = rightmostInk()
        assertTrue("An unclaimed line yields back to the placeholder", placeholderEdge < held)
        field.performTextInput("Still writable")
        compose.mainClock.advanceTimeByFrame()
        compose.runOnIdle { assertEquals("Still writable", draft.text) }
        submit()
        field.performTextInput("Next")
        compose.mainClock.advanceTimeByFrame()
        assertTrue("Typing replaces the held line immediately", rightmostInk() < held)
        compose.runOnIdle { assertEquals("Next", draft.text) }

        val multiline = "A multiline\ndeparture"
        field.performTextReplacement(multiline)
        compose.mainClock.advanceTimeBy(64)
        compose.onNodeWithTag("chat_composer_send").assertIsEnabled().performClick()
        compose.mainClock.advanceTimeBy(96)
        compose.runOnIdle { assertEquals(multiline, submitted) }
        assertEquals("Incompatible wrapping falls back to the empty editor", placeholderEdge, rightmostInk())

        field.performTextInput("A longer message")
        compose.mainClock.advanceTimeBy(64)
        submit()
        compose.runOnIdle {
            scale.scaleFactor = 0f
            Snapshot.sendApplyNotifications()
        }
        compose.mainClock.advanceTimeByFrame()
        assertEquals("Disabling motion restores the placeholder on the next frame", placeholderEdge, rightmostInk())
    }

    @Test
    fun replyExitClearsBeforeLandingWithoutChangingTheFlightOrEditorAnchor() {
        val travel = SendTravel()
        val reply = ComposerReply("alice", "Earlier question")
        var visible by mutableStateOf(true)
        var draft by mutableStateOf(TextFieldValue("Answer"))
        var row by mutableStateOf<SendTravelTicket?>(null)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                MotdTheme(dynamicColor = false, syncSystemBars = false) {
                    SendTravelHost(travel, Modifier.size(360.dp, 300.dp)) {
                        Column(Modifier.align(Alignment.BottomCenter)) {
                            row?.let { ticket ->
                                Box(
                                    Modifier
                                        .align(Alignment.End)
                                        .travelModifier(ticket, messageId = 1L)
                                        .size(140.dp, 48.dp)
                                        .background(Color.Blue)
                                        .testTag("bubble"),
                                )
                            }
                            Composer(
                                value = draft,
                                onValueChange = { draft = it },
                                onSend = {
                                    travel.arm("answer", { 0 }) { true }
                                    row = checkNotNull(travel.ticketFor(SemanticIdentity.pendingKey("answer")))
                                    draft = TextFieldValue()
                                    visible = false
                                },
                                enabled = true,
                                reply = reply,
                                replyVisible = visible,
                                onFieldPositioned = { travel.fieldBounds = it },
                            )
                        }
                    }
                }
            }
        }
        val field = compose.onNodeWithTag("chat_composer_field")
        val editor = field.fetchSemanticsNode().boundsInRoot
        val bubble = compose.onNodeWithTag("bubble", useUnmergedTree = true)
        val originalHeight = compose.runOnIdle { travel.replyHeightPx }
        compose.mainClock.autoAdvance = false

        fun launch() {
            compose.onNodeWithTag("chat_composer_send").assertIsEnabled().performClick()
            val bubbles = compose.onAllNodesWithTag("bubble", useUnmergedTree = true)
            compose.mainClock.advanceTimeUntil(500) { bubbles.fetchSemanticsNodes().isNotEmpty() }
        }

        launch()
        val start = bubble.fetchSemanticsNode().boundsInRoot
        assertEquals(editor.center.y, start.center.y, 1f)
        compose.mainClock.advanceTimeBy(80)
        val moving = bubble.fetchSemanticsNode().boundsInRoot
        compose.runOnIdle { assertTrue(travel.replyHeightPx in 1 until originalHeight) }
        assertEquals(editor, field.fetchSemanticsNode().boundsInRoot)
        compose.mainClock.advanceTimeBy(96)
        compose.runOnIdle {
            assertEquals("There must be no strip compensation left to drop at landing", 0, travel.replyHeightPx)
            assertTrue(row?.finished == false)
        }
        compose.mainClock.advanceTimeBy(96)
        val landed = bubble.fetchSemanticsNode().boundsInRoot
        val fraction = (moving.width - start.width) / (landed.width - start.width)
        assertTrue(fraction > 0f && fraction < 1f)
        assertEquals("Ascent and scale use the same path despite strip collapse", start.center.y + fraction * (landed.center.y - start.center.y), moving.center.y, 1f)
        assertEquals(editor, field.fetchSemanticsNode().boundsInRoot)

        compose.mainClock.autoAdvance = true
        compose.runOnIdle {
            row = null
            visible = true
        }
        field.performTextInput("Next")
        bubble.assertDoesNotExist()
        compose.runOnIdle { assertEquals(originalHeight, travel.replyHeightPx) }
        compose.mainClock.autoAdvance = false
        launch()
        compose.mainClock.advanceTimeBy(48)
        compose.runOnIdle {
            row = null
            Snapshot.sendApplyNotifications()
        }
        compose.mainClock.advanceTimeBy(128)
        bubble.assertDoesNotExist()
        compose.runOnIdle { assertEquals("Losing the row does not restart the exit on a different clock", 0, travel.replyHeightPx) }
        assertEquals(editor, field.fetchSemanticsNode().boundsInRoot)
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
    fun tallBubbleTravelsFromTheKeyboardEdgeAtFractionalScale() {
        val travel = SendTravel()
        var arrived by mutableStateOf(false)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                // A 76px body scales to a fractional height. Reconstructing its fitted bottom
                // from the center can put it a fraction of a pixel beyond this viewport.
                SendTravelHost(travel, Modifier.size(200.dp, 377.dp)) {
                    if (arrived) {
                        val ticket = checkNotNull(travel.ticketFor(SemanticIdentity.pendingKey("tall")))
                        Box(Modifier.offset(y = 250.dp).travelModifier(ticket, messageId = 1L)) {
                            Box(Modifier.size(120.dp, 76.dp).testTag("bubble"))
                        }
                    }
                    Box(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .size(180.dp, 32.dp)
                            .testTag("field")
                            .onGloballyPositioned { travel.fieldBounds = it.boundsInWindow() },
                    )
                }
            }
        }
        val field = compose.onNodeWithTag("field").fetchSemanticsNode().boundsInRoot
        compose.mainClock.autoAdvance = false
        compose.runOnIdle {
            travel.arm("tall", { 0 }) { true }
            arrived = true
        }
        val bubbles = compose.onAllNodesWithTag("bubble")
        compose.mainClock.advanceTimeUntil(1_000) { bubbles.fetchSemanticsNodes().isNotEmpty() }
        val bubble = compose.onNodeWithTag("bubble")
        val start = bubble.fetchSemanticsNode().boundsInRoot
        assertEquals("The whole reply fits just above the IME", field.bottom, start.bottom, 1f)
        compose.mainClock.advanceTimeBy(64)
        val moving = bubble.fetchSemanticsNode().boundsInRoot
        compose.mainClock.advanceTimeBy(240)
        val landed = bubble.fetchSemanticsNode().boundsInRoot
        assertTrue("The bubble moves up and into the timeline", start.top > moving.top && moving.top > landed.top && landed.bottom < field.top)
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
