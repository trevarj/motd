package io.github.trevarj.motd.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertRangeInfoEquals
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertTouchHeightIsEqualTo
import androidx.compose.ui.test.assertTouchWidthIsEqualTo
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import io.github.trevarj.motd.R
import io.github.trevarj.motd.UiDispatcherResetRule
import io.github.trevarj.motd.data.prefs.ComposerStyle
import io.github.trevarj.motd.ui.chat.VoiceRecordingUi
import io.github.trevarj.motd.ui.chat.insertDictation
import io.github.trevarj.motd.ui.theme.MotdTheme
import kotlinx.coroutines.flow.MutableSharedFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp")
class ComposerMotionUiTest {
    private val scale =
        object : MotionDurationScale {
            override var scaleFactor by mutableFloatStateOf(1f)
        }

    @get:Rule(order = 0)
    val dispatcher = UiDispatcherResetRule()

    @get:Rule(order = 1)
    val compose = createComposeRule(effectContext = scale)

    private var draft by mutableStateOf(TextFieldValue())
    private val sent = mutableListOf<String>()
    private var recordings = 0

    private fun mount() {
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                Box(Modifier.fillMaxSize().testTag("motion_scene"), contentAlignment = Alignment.BottomCenter) {
                    ComposerBottomHost(Modifier.testTag("motion_host"), PaddingValues(0.dp)) {
                        Composer(
                            value = draft,
                            onValueChange = { draft = it },
                            onSend = {
                                sent += draft.text
                                draft = TextFieldValue()
                            },
                            enabled = true,
                            voiceEnabled = true,
                            onVoiceAccessibilityStart = { recordings++ },
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
    }

    @Test
    fun midTurnTapSendsAndTheReturningTargetImmediatelyOwnsVoice() {
        mount()
        val voice = compose.onNodeWithTag("chat_composer_voice")
        val send = compose.onNodeWithTag("chat_composer_send")
        val bounds = voice.fetchSemanticsNode().boundsInRoot
        val resources = RuntimeEnvironment.getApplication().resources
        compose.onNodeWithTag("chat_composer_field").performTextInput("hello")
        compose.mainClock.advanceTimeBy(64)

        voice.assertDoesNotExist()
        send
            .assertContentDescriptionEquals(resources.getString(R.string.chat_composer_send))
            .assertTouchWidthIsEqualTo(48.dp)
            .assertTouchHeightIsEqualTo(48.dp)
        assertEquals(bounds, send.fetchSemanticsNode().boundsInRoot)
        send.performTouchInput { click() }
        compose.mainClock.advanceTimeBy(48)

        send.assertDoesNotExist()
        voice.assertContentDescriptionEquals(resources.getString(R.string.voice_record))
        assertEquals(bounds, voice.fetchSemanticsNode().boundsInRoot)
        voice.performTouchInput { click() }
        compose.runOnIdle {
            assertEquals(listOf("hello"), sent)
            assertEquals(0, recordings)
        }
        voice.performSemanticsAction(SemanticsActions.OnClick)
        compose.runOnIdle { assertEquals(1, recordings) }
    }

    @Test
    fun editingTheSameSendIntentDoesNotReplayTheFaceTurn() {
        mount()
        val field = compose.onNodeWithTag("chat_composer_field")
        val send = compose.onNodeWithTag("chat_composer_send")
        field.performTextInput("one")
        compose.mainClock.advanceTimeBy(64)
        val turning = send.captureToImage().asAndroidBitmap()
        compose.mainClock.advanceTimeBy(200)
        val settled = send.captureToImage().asAndroidBitmap()
        assertFalse(turning.sameAs(settled))
        field.performTextInput(" more")
        compose.mainClock.advanceTimeBy(64)
        assertTrue(settled.sameAs(send.captureToImage().asAndroidBitmap()))
    }

    @Test
    fun togglingToolsKeepsTheWholePillStationaryAndPreservesSelection() {
        val selection = TextFieldValue("keep this", TextRange(0, 4))
        draft = selection
        mount()
        val toggle = compose.onNodeWithTag("chat_composer_tools")
        val pill = compose.onNodeWithTag("chat_composer_pill")
        val field = compose.onNodeWithTag("chat_composer_field")
        field.performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        compose.mainClock.advanceTimeBy(64)
        val editor = field.assertIsFocused().fetchSemanticsNode()
        val bounds = editor.boundsInRoot
        val closed = pill.fetchSemanticsNode().boundsInRoot
        val host = compose.onNodeWithTag("motion_host")
        val inset = host.fetchSemanticsNode().boundsInRoot
        val send = compose.onNodeWithTag("chat_composer_send")
        val sendBounds = send.fetchSemanticsNode().boundsInRoot
        val plus = toggle.fetchSemanticsNode().boundsInRoot
        val rail = compose.onNodeWithTag("chat_composer_format_toolbar")
        val scene = compose.onNodeWithTag("motion_scene")
        val baseline = scene.captureToImage().asAndroidBitmap()
        val dp = compose.density.density

        fun paintedHeight(): Int {
            val current = scene.captureToImage().asAndroidBitmap()
            val x = plus.center.x.toInt()
            return ((closed.top - 68 * dp).toInt() until closed.top.toInt()).count { y ->
                baseline.getPixel(x, y) != current.getPixel(x, y)
            }
        }

        fun assertEditorFixed() {
            val current = field.assertIsFocused().fetchSemanticsNode()
            assertEquals(editor.id, current.id)
            assertEquals(bounds, current.boundsInRoot)
            assertEquals(selection.selection, current.config[SemanticsProperties.TextSelectionRange])
            assertEquals(plus, toggle.fetchSemanticsNode().boundsInRoot)
            assertEquals(closed, pill.fetchSemanticsNode().boundsInRoot)
            assertEquals(sendBounds, send.fetchSemanticsNode().boundsInRoot)
            assertEquals(inset, host.fetchSemanticsNode().boundsInRoot)
            compose.runOnIdle { assertEquals(selection, draft) }
        }

        toggle.performClick()
        compose.mainClock.advanceTimeBy(96)
        toggle.assertIsSelected()
        val hitBand = rail.fetchSemanticsNode().boundsInRoot
        val rising = paintedHeight()
        assertTrue("The shoulder rises from the seat rather than popping in", rising > 0 && rising < 67 * dp)
        assertEditorFixed()
        toggle.performClick()
        compose.mainClock.advanceTimeBy(32)
        toggle.assertIsNotSelected()
        rail.assertDoesNotExist()
        val reversing = paintedHeight()
        compose.mainClock.advanceTimeBy(32)
        val returning = paintedHeight()
        assertTrue("The retiring surface moves down while its controls are absent", returning in 1 until reversing)
        assertEditorFixed()
        toggle.performClick()
        compose.mainClock.advanceTimeByFrame()
        assertEquals(hitBand, rail.fetchSemanticsNode().boundsInRoot)
        assertTrue("A reversal must not restart at either endpoint", paintedHeight() in 1 until reversing)
        compose.mainClock.advanceTimeBy(256)
        val settled = rail.fetchSemanticsNode().boundsInRoot
        assertEquals(hitBand, settled)
        assertEquals(closed.left, settled.left, 0.5f)
        assertEquals(8 * dp, closed.top - settled.bottom, 1f)
        assertTrue(paintedHeight() >= 67 * dp)
        assertEditorFixed()
        toggle.performClick()
        compose.mainClock.advanceTimeBy(240)
        assertEquals(0, paintedHeight())
        assertEditorFixed()
    }

    @Test
    fun closingToolsRetiresTheirPhysicalHitTargetsImmediately() {
        var invites = 0
        var outside = 0
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                    Box(Modifier.fillMaxSize().clickable { outside++ })
                    ComposerBottomHost(Modifier, PaddingValues(0.dp)) {
                        Composer(
                            value = TextFieldValue("draft"),
                            onValueChange = {},
                            onSend = {},
                            enabled = true,
                            onCallInvite = { invites++ },
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        val toggle = compose.onNodeWithTag("chat_composer_tools")
        val invite = compose.onNodeWithTag("chat_composer_call_invite", useUnmergedTree = true)
        toggle.performClick()
        compose.mainClock.advanceTimeBy(256)
        val target = invite.fetchSemanticsNode().boundsInRoot.center
        toggle.performClick()
        compose.mainClock.advanceTimeByFrame()
        invite.assertDoesNotExist()
        compose.onRoot().performTouchInput { click(target) }
        compose.runOnIdle {
            assertEquals(0, invites)
            assertEquals(1, outside)
        }
        toggle.performClick()
        compose.mainClock.advanceTimeByFrame()
        invite.performTouchInput { click() }
        compose.runOnIdle { assertEquals(1, invites) }
    }

    private fun mountDictation() {
        var finishing by mutableStateOf(false)
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                Composer(
                    value = draft,
                    onValueChange = { draft = it },
                    onSend = {},
                    enabled = true,
                    composerStyle = ComposerStyle.LARGE,
                    dictation = ComposerDictationActions({ false }, { finishing = true }, {}, !finishing, finishing),
                )
            }
        }
    }

    private fun hasListeningGlyphShimmer(): Boolean {
        val layouts = mutableListOf<TextLayoutResult>()
        compose
            .onNodeWithTag("composer_dictation_listening_hint")
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(layouts)) }
        return layouts
            .single()
            .layoutInput
            .text
            .spanStyles
            .any { it.item.brush is ShaderBrush }
    }

    @Test
    fun listeningLightGivesWayToProgressInTheStopSlot() {
        mountDictation()
        val resources = RuntimeEnvironment.getApplication().resources
        val hint = compose.onNodeWithTag("composer_dictation_listening_hint")
        val panel = compose.onNodeWithTag("composer_dictation_panel")
        val stop = compose.onNodeWithTag("composer_dictation_stop")
        val cancel = compose.onNodeWithTag("composer_voice_discard")
        val listening = resources.getString(R.string.composer_dictation_listening)
        hint.assertTextEquals(listening).assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.LiveRegion))
        panel.assertContentDescriptionEquals(listening)
        assertEquals(LiveRegionMode.Polite, panel.fetchSemanticsNode().config[SemanticsProperties.LiveRegion])
        val stopBounds = stop.fetchSemanticsNode().boundsInRoot
        val cancelBounds = cancel.fetchSemanticsNode().boundsInRoot
        assertTrue(hasListeningGlyphShimmer())

        stop.performClick()
        val finishing = resources.getString(R.string.composer_dictation_finishing)
        hint.assertDoesNotExist()
        compose.onNodeWithText(finishing).assertDoesNotExist()
        panel.assertContentDescriptionEquals(finishing)
        assertEquals(LiveRegionMode.Polite, panel.fetchSemanticsNode().config[SemanticsProperties.LiveRegion])
        stop.assertIsNotEnabled().assertHasNoClickAction().assertRangeInfoEquals(ProgressBarRangeInfo.Indeterminate)
        assertEquals(stopBounds, stop.fetchSemanticsNode().boundsInRoot)
        assertEquals(cancelBounds, cancel.fetchSemanticsNode().boundsInRoot)
    }

    @Test
    fun listeningLightDoesNotAnimateWhenTheSystemDisablesMotion() {
        scale.scaleFactor = 0f
        mountDictation()
        compose
            .onNodeWithTag("composer_dictation_listening_hint")
            .assertTextEquals(RuntimeEnvironment.getApplication().resources.getString(R.string.composer_dictation_listening))
        assertFalse(hasListeningGlyphShimmer())
    }

    @Test
    fun lockedCaptureBreathesInsideAFixedRedTargetAndSettlesWithReducedMotion() {
        compose.mainClock.autoAdvance = false
        mountDictation()
        compose.mainClock.advanceTimeBy(200)
        val lock = compose.onNodeWithTag("composer_voice_lock").assertIsSelected().assertHasNoClickAction()
        val bounds = lock.fetchSemanticsNode().boundsInRoot
        val before = lock.captureToImage().asAndroidBitmap()
        compose.mainClock.advanceTimeBy(480)
        assertFalse(before.sameAs(lock.captureToImage().asAndroidBitmap()))
        compose.runOnIdle { scale.scaleFactor = 0f }
        compose.mainClock.advanceTimeBy(64)
        val still = lock.captureToImage().asAndroidBitmap()
        assertTrue(
            (0 until still.height).any { y ->
                (0 until still.width).any { x ->
                    val color = still.getColor(x, y)
                    color.red() > maxOf(color.green(), color.blue()) + 0.15f
                }
            },
        )
        compose.mainClock.advanceTimeBy(600)
        assertEquals(bounds, lock.fetchSemanticsNode().boundsInRoot)
        assertTrue(still.sameAs(lock.captureToImage().asAndroidBitmap()))
        compose.onNodeWithTag("composer_dictation_stop").performTouchInput { click() }
        compose.mainClock.advanceTimeBy(64)
        lock.assertDoesNotExist()
    }

    private var cancellations = 0

    private fun mountSpokenPreview() {
        val original = "mine          old"
        draft = TextFieldValue(original, TextRange(original.length, original.length - 3))
        var listening by mutableStateOf(false)
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                    Composer(
                        value = draft,
                        onValueChange = { draft = it },
                        onSend = { sent += draft.text },
                        enabled = true,
                        dictation =
                            ComposerDictationActions(
                                onStart = {
                                    listening = true
                                    true
                                },
                                onStop = { error("Discard must not finalize speech") },
                                onCancel = {
                                    cancellations++
                                    listening = false
                                },
                                listening = listening,
                                finishing = false,
                                provisionalText = "words",
                                preview = if (listening) draft.insertDictation("new words") else null,
                            ),
                    )
                }
            }
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
    }

    private fun startDictating() {
        compose.mainClock.autoAdvance = true
        compose.onNodeWithTag("chat_composer_voice").performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithTag("composer_dictation_preview").assertTextEquals("mine          new words")
        compose.mainClock.autoAdvance = false
    }

    @Test
    fun lockedDiscardBreaksUpOnlySpokenInkAndRestoresTheDraftImmediately() {
        mountSpokenPreview()
        val field = compose.onNodeWithTag("chat_composer_field")
        val original = draft
        val before = field.captureToImage().asAndroidBitmap()
        val left = field.fetchSemanticsNode().boundsInRoot.left
        startDictating()
        val preview = compose.onNodeWithTag("composer_dictation_preview")
        val layouts = mutableListOf<TextLayoutResult>()
        preview.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(layouts)) }
        val typedEnd = (preview.fetchSemanticsNode().boundsInRoot.left - left + layouts.single().getBoundingBox(3).right).toInt()
        val trash = compose.onNodeWithTag("composer_voice_discard")
        val bounds = trash.fetchSemanticsNode().boundsInRoot
        val resting = trash.captureToImage().asAndroidBitmap()
        trash.performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(180)
        assertFalse(resting.sameAs(trash.captureToImage().asAndroidBitmap()))
        assertEquals(bounds, trash.fetchSemanticsNode().boundsInRoot)
        trash.performTouchInput { up() }
        compose.runOnIdle {
            assertEquals(1, cancellations)
            assertEquals(original, draft)
            assertTrue(sent.isEmpty())
        }
        compose.mainClock.advanceTimeBy(96)
        preview.assertDoesNotExist()
        field.assertTextEquals(original.text)
        val breaking = field.captureToImage().asAndroidBitmap()
        assertFalse(before.sameAs(breaking))
        for (y in 0 until before.height) {
            for (x in 0 until typedEnd) assertEquals(before.getPixel(x, y), breaking.getPixel(x, y))
        }
        compose.mainClock.advanceTimeBy(96)
        assertFalse(breaking.sameAs(field.captureToImage().asAndroidBitmap()))
        compose.mainClock.advanceTimeBy(320)
        assertTrue(before.sameAs(field.captureToImage().asAndroidBitmap()))
    }

    @Test
    fun lockedDiscardBreaksUpTheLiveEdgeWithoutStagingVoice() {
        val peaks = MutableSharedFlow<Int>(extraBufferCapacity = 1)
        var recording by mutableStateOf<VoiceRecordingUi?>(null)
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                    Composer(
                        value = draft,
                        onValueChange = { draft = it },
                        onSend = { sent += draft.text },
                        enabled = true,
                        voiceEnabled = true,
                        voiceRecording = recording,
                        onVoiceAccessibilityStart = { recording = VoiceRecordingUi(1200L, locked = true, amplitudes = peaks) },
                        onVoiceHoldStop = { error("Discard must not stage voice") },
                        onVoiceHoldCancel = {
                            cancellations++
                            recording = null
                        },
                        placeholder = "",
                    )
                }
            }
        }
        val field = compose.onNodeWithTag("chat_composer_field")
        val before = field.captureToImage().asAndroidBitmap()
        compose.onNodeWithTag("chat_composer_voice").performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithTag("composer_voice_lock").assertIsSelected()
        val trash = compose.onNodeWithTag("composer_voice_discard")
        val bounds = trash.fetchSemanticsNode().boundsInRoot
        val resting = trash.captureToImage().asAndroidBitmap()
        compose.mainClock.autoAdvance = false
        trash.performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(160)
        assertEquals(bounds, trash.fetchSemanticsNode().boundsInRoot)
        assertFalse(resting.sameAs(trash.captureToImage().asAndroidBitmap()))
        compose.runOnIdle { assertTrue(peaks.tryEmit(32767)) }
        compose.mainClock.advanceTimeBy(32)
        trash.performTouchInput { up() }
        compose.runOnIdle {
            assertEquals(1, cancellations)
            assertEquals(null, recording)
            assertTrue(sent.isEmpty())
        }
        compose.mainClock.advanceTimeBy(96)
        compose.onNodeWithTag("voice_recording_panel").assertDoesNotExist()
        val breaking = field.captureToImage().asAndroidBitmap()
        assertFalse(before.sameAs(breaking))
        compose.mainClock.advanceTimeBy(400)
        assertTrue(before.sameAs(field.captureToImage().asAndroidBitmap()))
    }

    @Test
    fun reducedMotionDropsDiscardInkImmediately() {
        scale.scaleFactor = 0f
        mountSpokenPreview()
        val original = draft
        val field = compose.onNodeWithTag("chat_composer_field")
        val trash = compose.onNodeWithTag("composer_voice_discard")
        startDictating()
        trash.performTouchInput { click() }
        compose.runOnIdle { assertEquals(1, cancellations) }
        compose.mainClock.advanceTimeBy(96)
        compose.onNodeWithTag("composer_dictation_preview").assertDoesNotExist()
        field.assertTextEquals(original.text)
        val restored = field.captureToImage().asAndroidBitmap()
        compose.mainClock.advanceTimeBy(400)
        assertTrue(restored.sameAs(field.captureToImage().asAndroidBitmap()))
        compose.runOnIdle {
            assertEquals(original, draft)
            scale.scaleFactor = 1f
        }
        compose.mainClock.advanceTimeByFrame()
        startDictating()
        trash.performTouchInput { click() }
        compose.runOnIdle { assertEquals(2, cancellations) }
        compose.mainClock.advanceTimeBy(96)
        assertFalse(restored.sameAs(field.captureToImage().asAndroidBitmap()))
        compose.runOnIdle { scale.scaleFactor = 0f }
        compose.mainClock.advanceTimeBy(48)
        assertTrue(restored.sameAs(field.captureToImage().asAndroidBitmap()))
        compose.runOnIdle {
            assertEquals(original, draft)
            assertEquals(2, cancellations)
        }
    }

    @Test
    fun zeroScaleShowsTheSettledFaceAndFullTrayOnTheirFirstFrame() {
        scale.scaleFactor = 0f
        mount()
        val send = compose.onNodeWithTag("chat_composer_send")
        val mic = compose.onNodeWithTag("chat_composer_voice").captureToImage().asAndroidBitmap()
        compose.onNodeWithTag("chat_composer_field").performTextInput("x")
        compose.mainClock.advanceTimeByFrame()
        val firstFace = send.captureToImage().asAndroidBitmap()
        assertFalse(mic.sameAs(firstFace))
        compose.mainClock.advanceTimeBy(240)
        assertTrue("The first send frame must already be settled", firstFace.sameAs(send.captureToImage().asAndroidBitmap()))
        val pill = compose.onNodeWithTag("chat_composer_pill")
        val closed = pill.fetchSemanticsNode().boundsInRoot
        val toggle = compose.onNodeWithTag("chat_composer_tools")
        toggle.performClick()
        compose.mainClock.advanceTimeByFrame()
        val rail = compose.onNodeWithTag("chat_composer_format_toolbar")
        val firstOpen = rail.fetchSemanticsNode().boundsInRoot
        val firstInk = rail.captureToImage().asAndroidBitmap()
        assertEquals(closed.left, firstOpen.left, 0.5f)
        assertEquals(8 * compose.density.density, closed.top - firstOpen.bottom, 1f)
        assertEquals(closed, pill.fetchSemanticsNode().boundsInRoot)
        compose.mainClock.advanceTimeBy(240)
        assertEquals(firstOpen, rail.fetchSemanticsNode().boundsInRoot)
        assertTrue(firstInk.sameAs(rail.captureToImage().asAndroidBitmap()))
        toggle.performClick()
        compose.mainClock.advanceTimeByFrame()
        rail.assertDoesNotExist()
        assertEquals(closed, pill.fetchSemanticsNode().boundsInRoot)
    }
}
