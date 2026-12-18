package io.github.trevarj.motd.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import io.github.trevarj.motd.data.prefs.ComposerStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ComposerPanelTest {
    private val dock = VoiceGestureGeometry(Density(1f), LayoutDirection.Ltr, span = 320, topSpace = 600)

    @Test
    fun `stationary mic presses keep the accidental touch guard and longer accessibility delay`() {
        assertEquals(500L, voiceRecordHoldDelay(longPressTimeoutMillis = 300L))
        assertEquals(700L, voiceRecordHoldDelay(longPressTimeoutMillis = 700L))
    }

    @Test
    fun `discard only arms inside the round touch target even without an alternate mode`() {
        for (alternate in listOf(false, true)) {
            for (offset in listOf(Offset(-72f, 0f), Offset(-135f, 0f), Offset(-142f, 18f), Offset(-185f, 0f), Offset(-160f, -25f))) {
                assertEquals(VoiceGestureTarget.NONE, dock.target(offset, alternate))
            }
            assertEquals(VoiceGestureTarget.CANCEL, dock.target(Offset(-137f, 0f), alternate))
            assertEquals(VoiceGestureTarget.CANCEL, dock.target(Offset(-160f, -23f), alternate))
        }
    }

    @Test
    fun `during the morph the cap moves its hit area and hidden upper actions cannot arm`() {
        assertEquals(VoiceGestureTarget.NONE, dock.target(Offset(-160f, 0f), true, progress = 0.25f))
        assertEquals(VoiceGestureTarget.CANCEL, dock.target(Offset(-255f, 0f), true, progress = 0.25f))
        assertEquals(VoiceGestureTarget.NONE, dock.target(Offset(0f, -24f), true, progress = 0.25f))
        assertEquals(VoiceGestureTarget.NONE, dock.target(Offset(-255f, 0f), true))
    }

    @Test
    fun `upper pads leave a neutral approach gap and overshoot`() {
        for (offset in listOf(Offset(-72f, -43f), Offset(-47f, -94f), Offset(0f, -119f), Offset(-94f, -119f), Offset(-76f, -76f))) {
            assertEquals(VoiceGestureTarget.NONE, dock.target(offset, canSwitch = true))
        }
        assertEquals(VoiceGestureTarget.SWITCH, dock.target(Offset(-94f, -94f), canSwitch = true))
        assertEquals(VoiceGestureTarget.NONE, dock.target(Offset(-94f, -94f), canSwitch = false))
        assertEquals(VoiceGestureTarget.LOCK, dock.target(Offset(0f, -94f), canSwitch = true))
    }

    @Test
    fun `narrow rtl dock moves trash and upper pads with their hit areas at display density`() {
        val rtl = VoiceGestureGeometry(Density(2f), LayoutDirection.Rtl, span = 360, topSpace = 224)
        assertEquals(VoiceGestureTarget.SWITCH, rtl.target(Offset(172f, -172f), canSwitch = true))
        assertEquals(VoiceGestureTarget.CANCEL, rtl.target(Offset(292f, 0f), canSwitch = true))
        assertEquals(VoiceGestureTarget.NONE, rtl.target(Offset(342f, 0f), canSwitch = true))
        assertEquals(VoiceGestureTarget.NONE, rtl.target(Offset(-292f, 0f), canSwitch = true))
        assertEquals(VoiceGestureTarget.LOCK, rtl.target(Offset(0f, -172f), canSwitch = true))
    }

    @Test
    fun `dictation keeps the measured tools target clear of a multiline editor during reveal`() {
        val corner = VoiceGestureGeometry(Density(1f), LayoutDirection.Ltr, span = 276, topSpace = 500, editorHeight = 100, toolsCenter = 36)
        for (progress in listOf(0f, 0.5f, 1f)) {
            assertEquals(VoiceGestureTarget.CANCEL, corner.target(Offset(-240f, 0f), true, progress))
            assertEquals(VoiceGestureTarget.NONE, corner.target(Offset(-160f, 0f), true, progress))
        }
        assertEquals(VoiceGestureTarget.NONE, corner.target(Offset(-94f, -94f), true, 0.5f))
        assertEquals(VoiceGestureTarget.SWITCH, corner.target(Offset(-94f, -142f), true))
        assertEquals(VoiceGestureTarget.LOCK, corner.target(Offset(0f, -142f), true))
    }

    @Test
    fun `rtl without tools lifts discard out of text and keeps it separate from switch`() {
        val corner = VoiceGestureGeometry(Density(2f), LayoutDirection.Rtl, span = 320, topSpace = 700, editorHeight = 104)
        assertEquals(VoiceGestureTarget.NONE, corner.target(Offset(252f, 0f), true))
        assertEquals(VoiceGestureTarget.CANCEL, corner.target(Offset(252f, -188f), true))
        assertEquals(VoiceGestureTarget.SWITCH, corner.target(Offset(156f, -188f), true))
        assertEquals(VoiceGestureTarget.NONE, corner.target(Offset(156f, -188f), false))
        assertEquals(VoiceGestureTarget.LOCK, corner.target(Offset(0f, -188f), true))
    }

    @Test
    fun `multiline dictation shortens its rise before the upper pad reaches the header`() {
        val g = VoiceGestureGeometry(Density(1f), LayoutDirection.Ltr, span = 276, topSpace = 124, editorHeight = 100, toolsCenter = 36)
        assertEquals(VoiceGestureTarget.SWITCH, g.target(Offset(-50f, -98f), canSwitch = true))
        assertEquals(VoiceGestureTarget.SWITCH, g.target(Offset(-50f, -121f), canSwitch = true))
        assertEquals(VoiceGestureTarget.NONE, g.target(Offset(-50f, -123f), canSwitch = true))
    }

    @Test
    fun `short headroom seats complete targets beside the active grip in both directions`() {
        for (style in ComposerStyle.entries) {
            for (direction in LayoutDirection.entries) {
                val g = VoiceGestureGeometry(Density(1f), direction, span = 135, topSpace = 72, style = style, editorHeight = 75, endGap = 83)
                val start = if (direction == LayoutDirection.Ltr) -1f else 1f
                for ((target, x) in listOf(
                    VoiceGestureTarget.LOCK to -48f,
                    VoiceGestureTarget.SWITCH to 48f,
                    VoiceGestureTarget.CANCEL to 101f,
                )) {
                    assertEquals(target, g.target(Offset(x * start, 0f), canSwitch = true))
                    assertEquals(target, g.target(Offset(x * start, -23f), canSwitch = true))
                    assertEquals(VoiceGestureTarget.NONE, g.target(Offset(x * start, -25f), canSwitch = true))
                }
                assertEquals(VoiceGestureTarget.NONE, g.target(Offset(48f * start, 0f), canSwitch = true, progress = 0.25f))
            }
        }
    }

    @Test
    fun `narrow dictation without tools keeps the switch active and moves discard out of its row`() {
        val g = VoiceGestureGeometry(Density(1f), LayoutDirection.Ltr, span = 120, topSpace = 220, editorHeight = 70)
        assertEquals(VoiceGestureTarget.SWITCH, g.target(Offset(-60f, -112f), canSwitch = true))
        assertEquals(VoiceGestureTarget.NONE, g.target(Offset(-60f, -112f), canSwitch = false))
        assertEquals(VoiceGestureTarget.CANCEL, g.target(Offset(-86f, 0f), canSwitch = true))
        assertEquals(VoiceGestureTarget.NONE, g.target(Offset(-86f, -112f), canSwitch = true))
    }

    @Test
    fun autocomplete_popup_is_placed_above_the_composer_without_layout_height() {
        assertEquals(
            IntOffset(12, 456),
            autocompletePopupPosition(
                anchorBounds = IntRect(left = 12, top = 600, right = 412, bottom = 668),
                popupContentSize = IntSize(width = 400, height = 144),
                layoutDirection = LayoutDirection.Ltr,
            ),
        )
        assertEquals(
            IntOffset(92, 456),
            autocompletePopupPosition(
                anchorBounds = IntRect(left = 12, top = 600, right = 412, bottom = 668),
                popupContentSize = IntSize(width = 320, height = 144),
                layoutDirection = LayoutDirection.Rtl,
            ),
        )
    }

    @Test fun emojiTakesPriorityOverAutocomplete() {
        assertEquals(ComposerPanel.EMOJI, composerPanel(showEmoji = true, hasAutocomplete = true))
    }

    @Test fun autocompleteShowsWhenEmojiIsClosed() {
        assertEquals(ComposerPanel.AUTOCOMPLETE, composerPanel(showEmoji = false, hasAutocomplete = true))
    }

    @Test fun noPanelWhenBothAreClosed() {
        assertEquals(ComposerPanel.NONE, composerPanel(showEmoji = false, hasAutocomplete = false))
    }

    @Test
    fun composerToolsFollowEnabledCapabilities() {
        assertTrue(composerToolsAvailable(showEmojiTool = true, showFormattingTools = false, ircFormattingEnabled = false))
        assertTrue(composerToolsAvailable(showEmojiTool = false, showFormattingTools = true, ircFormattingEnabled = true))
        assertFalse(composerToolsAvailable(showEmojiTool = false, showFormattingTools = true, ircFormattingEnabled = false))
        assertFalse(composerToolsAvailable(showEmojiTool = false, showFormattingTools = false, ircFormattingEnabled = true))
    }

    @Test
    fun composerToolsPlusRotatesIntoClose() {
        assertEquals(0f, composerToolsRotation(0f))
        assertEquals(22.5f, composerToolsRotation(0.5f))
        assertEquals(45f, composerToolsRotation(1f))
    }

    @Test
    fun `emoji query follows the token at the cursor`() {
        assertEquals(
            EmojiQuery(6, 12, "smile"),
            activeEmojiQuery(TextFieldValue("hello :smile", selection = TextRange(12))),
        )
        assertEquals(null, activeEmojiQuery(TextFieldValue("hello:smile", selection = TextRange(11))))
    }

    @Test
    fun `emoji selection replaces only the active query`() {
        val value = TextFieldValue("hello :smile world", selection = TextRange(12))

        assertEquals("hello 😄 world", replaceEmojiQuery(value, EmojiQuery(6, 12, "smile"), "😄").text)
    }

    @Test
    fun `emoji picker captures a visible ime and restores it when dismissed`() {
        val session =
            openEmojiPickerSession(
                imeHeightPx = 320,
                lastVisibleImeHeightPx = 320,
                inputFocused = true,
                compactPickerHeightPx = 250,
            )

        assertEquals(
            EmojiPickerSession(
                capturedImeHeightPx = 320,
                restoresKeyboard = true,
                phase = EmojiPickerPhase.OPEN,
            ),
            session,
        )
        assertEquals(
            session.copy(phase = EmojiPickerPhase.RESTORING_IME),
            closeEmojiPickerSession(session),
        )
    }

    @Test
    fun `reopening during ime restoration preserves the captured keyboard height`() {
        val session =
            openEmojiPickerSession(
                imeHeightPx = 320,
                lastVisibleImeHeightPx = 320,
                inputFocused = true,
                compactPickerHeightPx = 250,
            )
        val restoringSession = closeEmojiPickerSession(session)!!

        assertEquals(session, reopenEmojiPickerSession(restoringSession))
    }

    @Test
    fun `emoji picker opened without an ime uses compact panel and does not restore keyboard`() {
        val session =
            openEmojiPickerSession(
                imeHeightPx = 0,
                lastVisibleImeHeightPx = 320,
                inputFocused = false,
                compactPickerHeightPx = 250,
            )

        assertEquals(
            EmojiPickerSession(capturedImeHeightPx = 250, restoresKeyboard = false),
            session,
        )
        assertEquals(null, closeEmojiPickerSession(session))
    }

    @Test
    fun `tap-time inset race still restores the last visible keyboard`() {
        assertEquals(
            EmojiPickerSession(capturedImeHeightPx = 320, restoresKeyboard = true),
            openEmojiPickerSession(
                imeHeightPx = 0,
                lastVisibleImeHeightPx = 320,
                inputFocused = true,
                compactPickerHeightPx = 250,
            ),
        )
    }

    @Test
    fun `ime replacement height keeps the composer row at the captured keyboard position`() {
        val capturedImeHeightPx = 320

        listOf(320, 240, 160, 80, 0).forEach { currentImeHeightPx ->
            val replacementHeightPx = emojiPickerReplacementHeight(capturedImeHeightPx, currentImeHeightPx)

            assertEquals(capturedImeHeightPx, currentImeHeightPx + replacementHeightPx)
        }
    }

    @Test
    fun `ime replacement height never becomes negative`() {
        assertEquals(0, emojiPickerReplacementHeight(capturedImeHeightPx = 320, currentImeHeightPx = 400))
        assertEquals(0, emojiPickerReplacementHeight(capturedImeHeightPx = -1, currentImeHeightPx = 0))
    }

    @Test
    fun `ime content height ignores the separately consumed navigation bar inset`() {
        assertEquals(320, imeContentHeightPx(imeBottomPx = 380, navigationBarsBottomPx = 60))
        assertEquals(0, imeContentHeightPx(imeBottomPx = 40, navigationBarsBottomPx = 60))
    }

    @Test
    fun `ime inset tracker only remembers a height the keyboard actually rested at`() {
        val tracker = ImeInsetTracker(settledFrameCount = 3)

        // Mid-animation samples are not resting positions, however tall they get.
        listOf(0, 220, 640, 885).forEach { tracker.update(it) }
        assertEquals(885, tracker.currentImeHeightPx)
        assertEquals(0, tracker.lastVisibleImeHeightPx)

        tracker.settleAt(885)
        assertEquals(885, tracker.lastVisibleImeHeightPx)

        // A keyboard switch that settles shorter replaces the remembered height instead of keeping
        // the stale maximum that used to leave the panel with residual height.
        listOf(600, 400).forEach { tracker.update(it) }
        tracker.settleAt(720)
        assertEquals(720, tracker.lastVisibleImeHeightPx)

        // Hiding the keyboard never overwrites the last visible resting height.
        tracker.settleAt(0)
        assertEquals(720, tracker.lastVisibleImeHeightPx)
        assertEquals(0, tracker.currentImeHeightPx)
    }

    @Test
    fun `ime inset tracker reports a new settle generation per resting position`() {
        val tracker = ImeInsetTracker(settledFrameCount = 3)
        val start = tracker.settleGeneration

        tracker.update(400)
        tracker.update(400)
        assertEquals(false, tracker.settled)
        assertEquals(start, tracker.settleGeneration)

        tracker.update(400)
        assertEquals(true, tracker.settled)
        assertEquals(start + 1, tracker.settleGeneration)

        // Holding still does not keep bumping the generation; only the next settle does.
        repeat(4) { tracker.update(400) }
        assertEquals(start + 1, tracker.settleGeneration)
        tracker.settleAt(0)
        assertEquals(start + 2, tracker.settleGeneration)
    }

    @Test
    fun `panel height complements the ime across a full hide and restore including a shorter keyboard`() {
        val tracker = ImeInsetTracker(settledFrameCount = 3)
        tracker.settleAt(320)
        val session =
            openEmojiPickerSession(
                imeHeightPx = tracker.currentImeHeightPx,
                lastVisibleImeHeightPx = tracker.lastVisibleImeHeightPx,
                inputFocused = true,
                compactPickerHeightPx = 250,
            )

        // Hide, then restore to a shorter keyboard: every frame must still add up to the captured
        // height, which is what keeps the message-list viewport from resizing.
        listOf(320, 240, 120, 0, 90, 200, 280).forEach { currentImeHeightPx ->
            tracker.update(currentImeHeightPx)
            assertEquals(
                session.capturedImeHeightPx,
                currentImeHeightPx +
                    emojiPickerReplacementHeight(
                        session.capturedImeHeightPx,
                        currentImeHeightPx,
                    ),
            )
        }
    }

    private fun ImeInsetTracker.settleAt(heightPx: Int) {
        repeat(4) { update(heightPx) }
    }
}
