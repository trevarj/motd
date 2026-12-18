package io.github.trevarj.motd

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertRangeInfoEquals
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import io.github.trevarj.motd.attachment.PasteBackendConfig
import io.github.trevarj.motd.audio.AudioPlaybackState
import io.github.trevarj.motd.audio.AudioWaveform
import io.github.trevarj.motd.audio.VoiceSendProgress
import io.github.trevarj.motd.ui.chat.StagedVoiceMessage
import io.github.trevarj.motd.ui.chat.VoiceComposerPanel
import io.github.trevarj.motd.ui.chat.VoiceLevelTrace
import io.github.trevarj.motd.ui.chat.VoiceMessageError
import io.github.trevarj.motd.ui.chat.VoiceMessageUiState
import io.github.trevarj.motd.ui.chat.VoiceRecordingUi
import io.github.trevarj.motd.ui.components.Composer
import io.github.trevarj.motd.ui.components.ComposerDictationActions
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
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(image), Size(64f, 36f)) {
            with(trace) { draw(Color.Red) }
        }
        return image.asAndroidBitmap()
    }

    private fun preview(context: Context) =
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

    @Test fun accessibleActivationStartsLockedAtTheMicAndStopOpensOnlyReview() {
        val state = mutableStateOf(VoiceMessageUiState())
        val staged = preview(ApplicationProvider.getApplicationContext())
        var starts = 0
        var stops = 0
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                    Column {
                        VoiceComposerPanel(
                            state = state.value,
                            playbackState = AudioPlaybackState(),
                            onDelete = {},
                            onSend = { error("Stop must not send the recording") },
                            onPreview = {},
                            onPreviewSeek = { _, _ -> },
                            onToggleEncryption = {},
                            onDestinationSelected = {},
                            onErrorDismissed = {},
                        )
                        Composer(
                            value = TextFieldValue(),
                            onValueChange = { error("Recording edited the draft") },
                            onSend = { error("Recording sent the draft") },
                            enabled = true,
                            voiceEnabled = state.value.staged == null,
                            voiceRecording = state.value.recording,
                            onVoiceAccessibilityStart = {
                                starts++
                                state.value = VoiceMessageUiState(recording = VoiceRecordingUi(elapsedMs = 8_000, locked = true))
                            },
                            onVoiceHoldStop = {
                                stops++
                                state.value = VoiceMessageUiState(staged = staged)
                            },
                            dictation = ComposerDictationActions({ error("Started dictation") }, {}, {}, false, false),
                        )
                    }
                }
            }
        }
        val mic = compose.onNodeWithTag("chat_composer_voice")
        val bounds = mic.fetchSemanticsNode().boundsInRoot
        mic.performSemanticsAction(SemanticsActions.OnClick)
        val panel = compose.onNodeWithTag("voice_recording_panel")
        panel
            .assertIsDisplayed()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
            .assertContentDescriptionEquals("Recording locked. Cancel recording or stop and review.")
        compose.onNodeWithTag("voice_preview_panel").assertDoesNotExist()
        val stop = compose.onNodeWithTag("voice_stop_locked").assertHasClickAction()
        assertEquals(bounds, stop.fetchSemanticsNode().boundsInRoot)
        compose
            .onNodeWithTag("composer_voice_lock")
            .assertHasNoClickAction()
            .assertContentDescriptionEquals("Recording locked")
            .performTouchInput { click() }
        panel.assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(1, starts)
            assertEquals(0, stops)
        }
        stop.performTouchInput { click() }
        panel.assertDoesNotExist()
        compose.onNodeWithTag("voice_preview_panel").assertIsDisplayed()
        compose.onNodeWithTag("voice_destination").assertHasClickAction()
        compose.runOnIdle { assertEquals(1, stops) }
    }

    @Test fun stagedReview_seeksPlayingPreviewAndResetsForUnrelatedAudio() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val staged = preview(context)
        val playback = mutableStateOf(AudioPlaybackState())
        var seek: Pair<String, Long>? = null
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                VoiceComposerPanel(
                    state = VoiceMessageUiState(staged = staged),
                    playbackState = playback.value,
                    onDelete = {},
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

        compose.onNodeWithTag("voice_preview_panel").assert(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, context.getString(R.string.voice_review_title)))
        val actions = compose.onNodeWithTag("voice_preview_actions").getUnclippedBoundsInRoot()
        val transport = compose.onNodeWithTag("voice_preview_transport").getUnclippedBoundsInRoot()
        val delete = compose.onNodeWithTag("voice_delete").getUnclippedBoundsInRoot()
        val send = compose.onNodeWithTag("voice_send").getUnclippedBoundsInRoot()
        assertTrue(delete.right < actions.left && delete.bottom <= actions.bottom)
        assertTrue(send.top >= actions.top && send.bottom <= actions.bottom)
        assertTrue(actions.bottom < transport.top)
        compose.onNodeWithText("Standard audio link").assertIsDisplayed()
        val play = compose.onNodeWithTag("voice_preview_play")
        val scrubber = compose.onNodeWithTag("voice_preview_scrubber")
        play.performClick()
        play.assertContentDescriptionEquals(context.getString(R.string.voice_review_pause))
        compose.onNodeWithText("0:06 / 0:08").assertIsDisplayed()
        assertTrue(play.getUnclippedBoundsInRoot().right <= scrubber.getUnclippedBoundsInRoot().left)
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

    @Test fun reviewDragCommitsOnlyItsEndpointEvenWhenSeekingTriggersBuffering() {
        val staged = preview(ApplicationProvider.getApplicationContext()).copy(waveform = AudioWaveform(listOf(4, 25, 16, 31, 0)))
        val ready = AudioPlaybackState(activeId = "voice:${staged.file.toURI()}", canSeek = true, positionMs = 1_000)
        val playback = mutableStateOf(ready)
        val seeks = mutableListOf<Long>()
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                VoiceComposerPanel(
                    state = VoiceMessageUiState(staged = staged),
                    playbackState = playback.value,
                    onDelete = {},
                    onSend = { error("Scrubbing sent voice") },
                    onPreview = { error("Scrubbing toggled playback") },
                    onPreviewSeek = { _, position ->
                        seeks += position
                        playback.value = ready.copy(loading = true, canSeek = false)
                    },
                    onToggleEncryption = {},
                    onDestinationSelected = {},
                    onErrorDismissed = {},
                )
            }
        }

        val track = compose.onNodeWithTag("voice_preview_scrubber")
        val paused = track.captureToImage().asAndroidBitmap()
        track.performTouchInput { down(Offset(width * 0.25f, center.y)) }
        track.performTouchInput { moveTo(Offset(width * 0.75f, center.y)) }
        compose.runOnIdle { assertTrue(seeks.isEmpty()) }
        assertFalse(paused.sameAs(track.captureToImage().asAndroidBitmap()))
        val clock = compose.onNodeWithTag("voice_preview_time")
        clock.assertTextEquals("0:06 / 0:08")
        track.performTouchInput { cancel() }
        clock.assertTextEquals("0:01 / 0:08")
        compose.runOnIdle { assertTrue(seeks.isEmpty()) }
        assertTrue(paused.sameAs(track.captureToImage().asAndroidBitmap()))

        track.performTouchInput { down(Offset(width * 0.25f, center.y)) }
        track.performTouchInput { moveTo(center) }
        track.performTouchInput { moveTo(Offset(width * 0.75f, center.y)) }
        compose.runOnIdle { assertTrue(seeks.isEmpty()) }
        track.performTouchInput { up() }
        track.assertIsNotEnabled()
        compose.runOnIdle {
            assertEquals(listOf(6_000L), seeks)
            playback.value = ready
        }
        track.performTouchInput { click(Offset(width * 0.5f, center.y)) }
        compose.runOnIdle {
            assertEquals(listOf(6_000L, 4_000L), seeks)
            playback.value = ready.copy(durationMs = 800_800L)
        }
        val original = track.getUnclippedBoundsInRoot()
        track.performTouchInput { down(Offset(width * 0.25f, center.y)) }
        clock.assertTextEquals("3:20 / 13:20")
        track.performTouchInput { moveTo(Offset(width * 0.75f, center.y)) }
        clock.assertTextEquals("10:00 / 13:20")
        assertEquals(original, track.getUnclippedBoundsInRoot())
        track.performTouchInput { cancel() }
        clock.assertTextEquals("0:01 / 13:20")
        compose.runOnIdle { assertEquals(listOf(6_000L, 4_000L), seeks) }
    }

    @Test fun stagedWaveformSettlesOnceWithoutMovingPlaybackOrReplayingOnEncryptionChange() {
        val staged = preview(ApplicationProvider.getApplicationContext()).copy(waveform = AudioWaveform(listOf(4, 25, 16, 31, 8)))
        val state = mutableStateOf(VoiceMessageUiState())
        compose.mainClock.autoAdvance = false
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                VoiceComposerPanel(
                    state = state.value,
                    playbackState = AudioPlaybackState(),
                    onDelete = {},
                    onSend = { error("Review sent voice") },
                    onPreview = { error("Review started playback") },
                    onPreviewSeek = { _, _ -> error("Review moved the playback cursor") },
                    onToggleEncryption = {},
                    onDestinationSelected = {},
                    onErrorDismissed = {},
                )
            }
        }
        compose.runOnIdle {
            state.value = VoiceMessageUiState(staged = staged)
            Snapshot.sendApplyNotifications()
        }
        compose.mainClock.advanceTimeBy(304)
        val track = compose.onNodeWithTag("voice_preview_scrubber")
        val rest = ProgressBarRangeInfo(0f, 0f..1f)
        val entering =
            track
                .assertRangeInfoEquals(rest)
                .assertIsNotEnabled()
                .captureToImage()
                .asAndroidBitmap()
        compose.mainClock.advanceTimeBy(480)
        val settled = track.assertRangeInfoEquals(rest).captureToImage().asAndroidBitmap()
        assertFalse(entering.sameAs(settled))
        compose.runOnIdle {
            state.value = state.value.copy(staged = staged.copy(encrypted = true))
            Snapshot.sendApplyNotifications()
        }
        compose.mainClock.advanceTimeBy(304)
        compose.onNodeWithText("Encrypted upload").assertIsDisplayed()
        assertTrue(settled.sameAs(track.assertRangeInfoEquals(rest).captureToImage().asAndroidBitmap()))
        compose.onNodeWithTag("voice_send").assertIsEnabled()
    }

    @Test fun narrowRtlReviewKeepsTargetsSeparateAndGatesSendingUntilFailureRecovery() {
        val staged =
            preview(ApplicationProvider.getApplicationContext()).copy(
                destination = PasteBackendConfig(),
                encrypted = true,
                waveform = AudioWaveform(listOf(0, 25, 16, 31, 0)),
            )
        val state = mutableStateOf(VoiceMessageUiState(staged = staged))
        val playback = mutableStateOf(AudioPlaybackState(activeId = "voice:${staged.file.toURI()}", loading = true))
        var toggles = 0
        var sends = 0
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                CompositionLocalProvider(
                    LocalLayoutDirection provides LayoutDirection.Rtl,
                    LocalDensity provides Density(LocalDensity.current.density, 1.8f),
                ) {
                    Column(Modifier.width(300.dp)) {
                        VoiceComposerPanel(
                            state = state.value,
                            playbackState = playback.value,
                            onDelete = { error("Unintended delete") },
                            onSend = {
                                sends++
                                state.value = state.value.copy(sending = true, progress = VoiceSendProgress.Uploading(5, 20))
                            },
                            onPreview = { toggles++ },
                            onPreviewSeek = { _, _ -> error("Unprepared media must not seek") },
                            onToggleEncryption = {},
                            onDestinationSelected = {},
                            onErrorDismissed = {},
                        )
                    }
                }
            }
        }
        val controls = listOf("voice_delete", "voice_destination", "voice_send", "voice_preview_play", "voice_preview_scrubber")
        val (delete, options, send, play, scrubber) =
            controls.map {
                compose
                    .onNodeWithTag(it)
                    .assertIsDisplayed()
                    .assertHeightIsAtLeast(48.dp)
                    .assertWidthIsAtLeast(48.dp)
                    .getUnclippedBoundsInRoot()
            }
        assertTrue(delete.left > options.right)
        assertTrue(options.bottom <= send.top)
        assertTrue(send.bottom < play.top && play.left >= scrubber.right)
        compose.onNodeWithText("CrafterBin").assertIsDisplayed()
        compose.onNodeWithText("Encrypted upload").assertIsDisplayed()
        val toggle = compose.onNodeWithTag("voice_preview_play")
        toggle.assertContentDescriptionEquals("Cancel audio loading").performClick()
        compose.onNodeWithTag("voice_preview_scrubber").assertIsNotEnabled().assert(SemanticsMatcher.keyNotDefined(SemanticsActions.SetProgress))
        compose.runOnIdle {
            assertEquals(1, toggles)
            playback.value = playback.value.copy(loading = false, error = "Preview failed")
        }
        compose.onNodeWithText("Preview failed").assertIsDisplayed()
        toggle.assertContentDescriptionEquals("Retry voice preview").performClick()
        compose.runOnIdle {
            assertEquals(2, toggles)
            assertEquals(0, sends)
            playback.value = playback.value.copy(error = null, canSeek = true)
        }
        compose.onNodeWithTag("voice_preview_scrubber").assertIsEnabled()
        compose.onNodeWithTag("voice_send").performClick()
        compose.onNodeWithTag("voice_send_progress").assertRangeInfoEquals(ProgressBarRangeInfo(0.25f, 0f..1f))
        controls.forEach { compose.onNodeWithTag(it).assertIsNotEnabled().performTouchInput { click() } }
        compose.runOnIdle {
            assertEquals(1, sends)
            assertEquals(2, toggles)
            state.value = VoiceMessageUiState(staged = staged, error = VoiceMessageError.Raw("Upload failed"))
        }
        compose.onNode(isDialog()).assertDoesNotExist()
        compose.onNodeWithText("Upload failed").assertIsDisplayed()
        compose.onNodeWithTag("voice_send").assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(2, sends) }
    }

    @Test fun reviewingAndDiscardingLeaveTheFocusedDraftAndKeyboardInPlace() {
        val staged = preview(ApplicationProvider.getApplicationContext())
        val state = mutableStateOf(VoiceMessageUiState())
        val draft = mutableStateOf(TextFieldValue("Keep these notes"))
        var hides = 0
        val keyboard =
            object : SoftwareKeyboardController {
                override fun show() = Unit

                override fun hide() {
                    hides++
                }
            }
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                CompositionLocalProvider(LocalSoftwareKeyboardController provides keyboard) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                        Column {
                            VoiceComposerPanel(
                                state = state.value,
                                playbackState = AudioPlaybackState(),
                                onDelete = { state.value = VoiceMessageUiState() },
                                onSend = { error("Review sent voice") },
                                onPreview = {},
                                onPreviewSeek = { _, _ -> },
                                onToggleEncryption = {},
                                onDestinationSelected = {},
                                onErrorDismissed = {},
                            )
                            Composer(
                                value = draft.value,
                                onValueChange = { draft.value = it },
                                onSend = { error("Review sent the draft") },
                                enabled = true,
                                imeHeightPx = 240,
                            )
                        }
                    }
                }
            }
        }
        val field = compose.onNodeWithTag("chat_composer_field")
        field.performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        val initial = field.assertIsFocused().getUnclippedBoundsInRoot()
        val initialHides = compose.runOnIdle { hides }
        compose.runOnIdle { state.value = VoiceMessageUiState(staged = staged) }
        compose.onNode(isDialog()).assertDoesNotExist()
        assertTrue(compose.onNodeWithTag("voice_preview_transport").getUnclippedBoundsInRoot().bottom < initial.top)
        compose.onNodeWithTag("voice_preview_play").performTouchInput { click() }
        assertEquals(initial, field.assertIsFocused().assertTextEquals("Keep these notes").getUnclippedBoundsInRoot())
        compose.onNodeWithTag("voice_delete").performTouchInput { click() }
        compose.onNodeWithTag("voice_preview_panel").assertDoesNotExist()
        assertEquals(initial, field.assertIsFocused().assertTextEquals("Keep these notes").getUnclippedBoundsInRoot())
        compose.runOnIdle { assertEquals(initialHides, hides) }
    }
}
