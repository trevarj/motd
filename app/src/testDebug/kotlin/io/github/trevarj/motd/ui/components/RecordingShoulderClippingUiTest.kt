package io.github.trevarj.motd.ui.components

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTouchHeightIsEqualTo
import androidx.compose.ui.test.assertTouchWidthIsEqualTo
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.trevarj.motd.UiDispatcherResetRule
import io.github.trevarj.motd.data.prefs.ComposerStyle
import io.github.trevarj.motd.ui.chat.VoiceRecordingUi
import io.github.trevarj.motd.ui.theme.MotdTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-w360dp-h800dp")
class RecordingShoulderClippingUiTest {
    @get:Rule(order = 1)
    val uiDispatcher = UiDispatcherResetRule()

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun imeResizeDuringHoldKeepsTheEntireLockedSwitchTappableInBothModes() {
        var imeHeight by mutableStateOf(0.dp)
        var recording by mutableStateOf<VoiceRecordingUi?>(null)
        var listening by mutableStateOf(false)
        val original = TextFieldValue("First draft line\nSecond draft line")
        var draft by mutableStateOf(original)
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    Column(Modifier.fillMaxWidth().height(264.dp)) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .clipToBounds()
                                .testTag("capture_viewport"),
                        ) {
                            ComposerBottomHost(
                                modifier = Modifier.fillMaxWidth().align(Alignment.BottomCenter),
                                topPadding = PaddingValues(top = 48.dp),
                            ) {
                                Composer(
                                    value = draft,
                                    onValueChange = { draft = it },
                                    enabled = true,
                                    composerStyle = ComposerStyle.LARGE,
                                    voiceEnabled = true,
                                    onSend = { error("Capture must not send the draft") },
                                    voiceRecording = recording,
                                    onVoiceHoldStart = { recording = VoiceRecordingUi(elapsedMs = 0, locked = false) },
                                    onVoiceLock = { recording = checkNotNull(recording).copy(locked = true) },
                                    onVoiceHoldStop = { error("Capture must stay locked until switched") },
                                    onVoiceHoldCancel = { error("Capture must not hit discard") },
                                    dictation =
                                        ComposerDictationActions(
                                            onStart = {
                                                recording = null
                                                listening = true
                                                true
                                            },
                                            onStop = { error("Capture must not hit stop") },
                                            onCancel = { error("Capture must not hit discard") },
                                            listening = listening,
                                            finishing = false,
                                            onSwitchToVoice = {
                                                listening = false
                                                recording = VoiceRecordingUi(elapsedMs = 0, locked = true)
                                            },
                                        ),
                                )
                            }
                            Spacer(
                                Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .background(MaterialTheme.colorScheme.surface)
                                    .testTag("capture_header"),
                            )
                        }
                        Spacer(Modifier.fillMaxWidth().height(imeHeight).testTag("capture_ime"))
                    }
                }
            }
        }

        val root = compose.onRoot()
        val mic = bounds("chat_composer_voice")
        root.performTouchInput { down(mic.center) }
        compose.mainClock.advanceTimeBy(1_000)
        val raised = bounds("composer_voice_switch")
        assertTrue(raised.bottom < bounds("composer_voice_grip").top)
        val raisedGlyph = upperSwitchGlyph()
        assertTrue(raisedGlyph.distinct().size > 1)

        compose.runOnIdle { imeHeight = 160.dp }
        val lock = bounds("composer_voice_lock")
        val grip = bounds("composer_voice_grip")
        assertEquals(mic.center.x, grip.center.x, 1f)
        root.performTouchInput { moveTo(lock.center) }
        compose.onNodeWithTag("composer_voice_lock").assertIsSelected()
        root.performTouchInput { up() }

        val ime = bounds("capture_ime")
        assertEquals(raisedGlyph, upperSwitchGlyph())
        tapFullSwitch("voice_stop_locked", ime)
        compose.runOnIdle { assertTrue(listening) }
        tapFullSwitch("composer_dictation_stop", ime)
        compose.runOnIdle {
            assertNotNull(recording)
            assertTrue(checkNotNull(recording).locked)
            assertEquals(original, draft)
        }
    }

    @Test
    fun lockingCompactRecordingKeepsTheWholeModeBadge() {
        var recording by mutableStateOf(VoiceRecordingUi(elapsedMs = 0, locked = false))
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                Box(Modifier.fillMaxWidth().height(220.dp), contentAlignment = Alignment.BottomCenter) {
                    Composer(
                        value = TextFieldValue(),
                        onValueChange = {},
                        onSend = {},
                        enabled = true,
                        voiceEnabled = true,
                        voiceRecording = recording,
                        composerStyle = ComposerStyle.COMPACT,
                        dictation = ComposerDictationActions({ false }, {}, {}, false, false),
                    )
                }
            }
        }

        val switch = compose.onNodeWithTag("composer_voice_switch").assertHasNoClickAction()
        val unlocked = switch.captureToImage().asAndroidBitmap()
        compose.runOnIdle { recording = recording.copy(locked = true) }
        val locked =
            switch
                .assertHasClickAction()
                .assertTouchWidthIsEqualTo(48.dp)
                .assertTouchHeightIsEqualTo(48.dp)
                .captureToImage()
                .asAndroidBitmap()

        val beforeLock = outwardBadgeInk(unlocked)
        val afterLock = outwardBadgeInk(locked)
        assertTrue("Expected outward badge arc ink before locking, found $beforeLock pixels", beforeLock >= 4)
        assertTrue("Lock clipped the badge arc: $beforeLock ink pixels became $afterLock", afterLock >= beforeLock - 1)
    }

    private fun outwardBadgeInk(image: Bitmap): Int {
        val centerX = image.width / 2
        val face = image.getPixel(centerX, image.height * 4 / 5)

        fun contrast(pixel: Int): Int =
            maxOf(
                abs(Color.red(pixel) - Color.red(face)),
                abs(Color.green(pixel) - Color.green(face)),
                abs(Color.blue(pixel) - Color.blue(face)),
            )

        val micContrast = (image.height / 4..image.height / 2).maxOf { contrast(image.getPixel(centerX, it)) }
        val inkThreshold = maxOf(48, micContrast / 3)
        var count = 0
        for (y in image.height * 3 / 4 until image.height * 9 / 10) {
            for (x in image.width * 3 / 4 until image.width * 9 / 10) {
                if (contrast(image.getPixel(x, y)) >= inkThreshold) count++
            }
        }
        return count
    }

    private fun bounds(tag: String): Rect = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot

    private fun upperSwitchGlyph(): List<Int> {
        val image = compose.onNodeWithTag("composer_voice_switch").captureToImage().asAndroidBitmap()
        return (image.height / 6..image.height / 2).map { image.getPixel(image.width / 2, it) }
    }

    private fun tapFullSwitch(
        stopTag: String,
        ime: Rect,
    ) {
        val switch =
            compose
                .onNodeWithTag("composer_voice_switch")
                .assertHasClickAction()
                .assertTouchWidthIsEqualTo(48.dp)
                .assertTouchHeightIsEqualTo(48.dp)
        val pad = switch.fetchSemanticsNode().boundsInRoot
        val viewport = bounds("capture_viewport")
        val discard = bounds("composer_voice_discard")
        val lock = bounds("composer_voice_lock")
        val stop = bounds(stopTag)
        assertEquals(ime, bounds("capture_ime"))
        assertEquals(stop.width, pad.width, 1f)
        assertEquals(stop.height, pad.height, 1f)
        assertEquals(stop.center.y, pad.center.y, 1f)
        val headerBottom = bounds("capture_header").bottom
        assertTrue("$stopTag switch $pad must fit between header $headerBottom and IME ${ime.top}", pad.top >= headerBottom && pad.bottom <= ime.top)
        assertTrue(pad.left >= viewport.left && pad.right <= viewport.right)
        assertTrue(listOf(discard, lock, stop).none { it.overlaps(pad) })
        switch.performTouchInput { click(Offset(center.x, height * 0.1f)) }
    }
}
