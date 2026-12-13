package io.github.trevarj.motd

import android.content.Context
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertRangeInfoEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import io.github.trevarj.motd.audio.AudioPlaybackState
import io.github.trevarj.motd.audio.AudioWaveform
import io.github.trevarj.motd.ui.chat.StagedVoiceMessage
import io.github.trevarj.motd.ui.chat.VoiceComposerPanel
import io.github.trevarj.motd.ui.chat.VoiceLevelTrace
import io.github.trevarj.motd.ui.chat.VoiceMessageUiState
import io.github.trevarj.motd.ui.chat.VoiceRecordingUi
import io.github.trevarj.motd.ui.theme.MotdTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp")
class VoiceRecordingPanelUiTest {
    @get:Rule(order = 1)
    val uiDispatcher = UiDispatcherResetRule()

    @get:Rule val compose = createComposeRule()

    @Test fun measuredCrestScrollsAndReturnsToSilenceWithAStationaryReducedMotionGauge() {
        val trace = VoiceLevelTrace()
        val idle = paint(trace)
        val firstCrest = VoiceLevelTrace()
        assertTrue(firstCrest.sample(32_767, 50_000_000L, animate = true))
        val firstFrame = paint(firstCrest)
        assertFalse(idle.sameAs(firstFrame))
        for (x in 0 until 32) {
            for (y in 0 until 36) {
                assertEquals(idle.getPixel(x, y), firstFrame.getPixel(x, y))
            }
        }

        assertFalse(trace.sample(0, 0L, animate = true))
        assertTrue(trace.sample(32_767, 50_000_000L, animate = true))
        assertTrue(trace.sample(0, 100_000_000L, animate = true))
        val burst = paint(trace)
        assertFalse(idle.sameAs(burst))
        assertTrue(trace.advance(500_000_000L, animate = true))
        assertFalse(burst.sameAs(paint(trace)))
        assertFalse(trace.advance(1_250_000_000L, animate = true))
        assertTrue(idle.sameAs(paint(trace)))

        assertFalse(trace.sample(16_384, 1_300_000_000L, animate = false))
        val gauge = paint(trace)
        assertFalse(idle.sameAs(gauge))
        assertFalse(trace.advance(1_600_000_000L, animate = false))
        assertTrue(gauge.sameAs(paint(trace)))
        assertFalse(trace.sample(0, 1_650_000_000L, animate = false))
        assertTrue(idle.sameAs(paint(trace)))
    }

    private fun paint(trace: VoiceLevelTrace): android.graphics.Bitmap {
        val image = ImageBitmap(64, 36)
        val fill = Brush.horizontalGradient(listOf(Color.Transparent, Color.Red))
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(image), Size(64f, 36f)) {
            with(trace) { draw(Color.Red, fill) }
        }
        return image.asAndroidBitmap()
    }

    @Test fun locking_keeps_the_recording_panel_height_stable() {
        val locked = mutableStateOf(false)
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                VoiceComposerPanel(
                    state =
                        VoiceMessageUiState(
                            recording = VoiceRecordingUi(elapsedMs = 1_000, locked = locked.value),
                        ),
                    playbackState = AudioPlaybackState(),
                    onDelete = {},
                    onCancelRecording = {},
                    onStopRecording = {},
                    onSend = {},
                    onPreview = { _ -> },
                    onPreviewSeek = { _, _ -> },
                    onToggleEncryption = {},
                    onDestinationSelected = { _ -> },
                    onErrorDismissed = {},
                )
            }
        }

        val unlockedHeight = panelHeight()
        compose.runOnIdle { locked.value = true }

        assertEquals(unlockedHeight, panelHeight())
    }

    @Test fun lockedRecording_announcesAndExposesCancelAndStopActions() {
        var cancelled = 0
        var stopped = 0
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                VoiceComposerPanel(
                    state = VoiceMessageUiState(recording = VoiceRecordingUi(elapsedMs = 1_000, locked = true)),
                    playbackState = AudioPlaybackState(),
                    onDelete = {},
                    onCancelRecording = { cancelled++ },
                    onStopRecording = { stopped++ },
                    onSend = {},
                    onPreview = { _ -> },
                    onPreviewSeek = { _, _ -> },
                    onToggleEncryption = {},
                    onDestinationSelected = { _ -> },
                    onErrorDismissed = {},
                )
            }
        }

        compose
            .onNodeWithTag("voice_recording_panel")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
            .assert(
                SemanticsMatcher.expectValue(
                    SemanticsProperties.ContentDescription,
                    listOf("Recording locked. Cancel recording or stop and review."),
                ),
            )
        compose.onNodeWithTag("voice_cancel_locked").assertHasClickAction().performClick()
        compose.onNodeWithTag("voice_stop_locked").assertHasClickAction().performClick()
        compose.runOnIdle {
            assertEquals(1, cancelled)
            assertEquals(1, stopped)
        }
    }

    @Test fun lockedCaptureOffersAnIconToSwitchButDoesNotDuplicateTheHeldControls() {
        val recording = mutableStateOf<VoiceRecordingUi?>(VoiceRecordingUi(elapsedMs = 1_000, locked = false))
        val dictationAvailable = mutableStateOf(false)
        val holdControlsVisible = mutableStateOf(false)
        val unexpectedActions = mutableListOf<String>()
        var switches = 0
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                VoiceComposerPanel(
                    state = VoiceMessageUiState(recording = recording.value),
                    playbackState = AudioPlaybackState(),
                    onDelete = { unexpectedActions += "delete staged" },
                    onCancelRecording = { unexpectedActions += "cancel" },
                    onStopRecording = { unexpectedActions += "stop" },
                    onSend = { unexpectedActions += "send" },
                    onPreview = {},
                    onPreviewSeek = { _, _ -> },
                    onToggleEncryption = {},
                    onDestinationSelected = {},
                    onErrorDismissed = {},
                    showRecordingControls = !holdControlsVisible.value,
                    onSwitchToDictation =
                        if (dictationAvailable.value) {
                            {
                                switches++
                                recording.value = null
                            }
                        } else {
                            null
                        },
                )
            }
        }

        val panel = compose.onNodeWithTag("voice_recording_panel")
        val switch = compose.onNodeWithTag("voice_switch_to_dictation")
        switch.assertDoesNotExist()
        compose.runOnIdle {
            dictationAvailable.value = true
            holdControlsVisible.value = true
        }
        panel.assertDoesNotExist()
        compose.runOnIdle {
            recording.value = VoiceRecordingUi(elapsedMs = 1_250, locked = true)
            holdControlsVisible.value = false
        }
        switch.assertIsDisplayed().assertContentDescriptionEquals("Discard recording and dictate").performClick()
        switch.assertDoesNotExist()
        compose.onNodeWithTag("voice_preview_panel").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(1, switches)
            assertTrue(unexpectedActions.isEmpty())
        }
    }

    @Test fun stagedReview_seeksPlayingPreviewAndResetsForUnrelatedAudio() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val staged =
            StagedVoiceMessage(
                file = File(context.cacheDir, "review.ogg"),
                durationMs = 8_000,
                mimeType = "audio/ogg",
                extension = "ogg",
                sizeBytes = 1,
                encrypted = false,
                destination = null,
                waveform = AudioWaveform.EMPTY,
            )
        val playback = mutableStateOf(AudioPlaybackState())
        var seek: Pair<String, Long>? = null
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                VoiceComposerPanel(
                    state = VoiceMessageUiState(staged = staged),
                    playbackState = playback.value,
                    onDelete = {},
                    onCancelRecording = {},
                    onStopRecording = {},
                    onSend = { error("Preview actions must not send") },
                    onPreview = { preview ->
                        assertEquals(staged.file.toURI().toString(), preview.url)
                        playback.value =
                            AudioPlaybackState(
                                activeId = preview.playbackId,
                                playing = true,
                                canSeek = true,
                                positionMs = 6_000,
                                durationMs = staged.durationMs,
                            )
                    },
                    onPreviewSeek = { preview, position -> seek = preview.playbackId to position },
                    onToggleEncryption = {},
                    onDestinationSelected = {},
                    onErrorDismissed = {},
                )
            }
        }

        compose.onNodeWithText(context.getString(R.string.voice_review_title)).assertIsDisplayed()
        val play = compose.onNodeWithTag("voice_preview_play")
        val scrubber = compose.onNodeWithTag("voice_preview_scrubber")
        play.performClick()
        play.assertContentDescriptionEquals(context.getString(R.string.voice_review_pause))
        scrubber
            .assertRangeInfoEquals(ProgressBarRangeInfo(0.75f, 0f..1f))
            .performSemanticsAction(SemanticsActions.SetProgress) { it(0.25f) }
        compose.runOnIdle {
            assertEquals(playback.value.activeId to 2_000L, seek)
            playback.value = playback.value.copy(activeId = "other-audio")
        }
        play.assertContentDescriptionEquals(context.getString(R.string.voice_review_play))
        scrubber.assertRangeInfoEquals(ProgressBarRangeInfo(0f, 0f..1f)).assertIsNotEnabled()
    }

    private fun panelHeight() =
        compose
            .onNodeWithTag("voice_recording_panel")
            .getUnclippedBoundsInRoot()
            .let { it.bottom - it.top }
}
