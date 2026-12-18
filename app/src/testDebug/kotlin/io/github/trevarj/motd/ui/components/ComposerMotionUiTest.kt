package io.github.trevarj.motd.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalLayoutDirection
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
import androidx.compose.ui.unit.LayoutDirection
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
        val stop = compose.onNodeWithTag("composer_dictation_stop")
        compose.mainClock.autoAdvance = false
        stop.performTouchInput { click() }
        compose.mainClock.advanceTimeBy(48)
        stop.assertIsNotEnabled().assertHasNoClickAction().assertRangeInfoEquals(ProgressBarRangeInfo.Indeterminate)
        val still = frame()
        compose.mainClock.advanceTimeBy(240)
        assertTrue(still.sameAs(frame()))
    }

    @Test
    fun alreadyLockedCaptureKeepsAFixedRedTargetWithAndWithoutMotion() {
        compose.mainClock.autoAdvance = false
        mountDictation()
        compose.mainClock.advanceTimeBy(200)
        val lock = compose.onNodeWithTag("composer_voice_lock").assertIsSelected().assertHasNoClickAction()
        val bounds = lock.fetchSemanticsNode().boundsInRoot
        val before = lock.captureToImage().asAndroidBitmap()
        compose.mainClock.advanceTimeBy(480)
        assertTrue(before.sameAs(lock.captureToImage().asAndroidBitmap()))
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

    @Test
    fun committedLockSeatsOnceWithoutMovingTheSwitchOrChangingItsTarget() {
        var recording by mutableStateOf<VoiceRecordingUi?>(null)
        var requests = 0
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                    Composer(
                        value = draft,
                        onValueChange = { draft = it },
                        onSend = { error("Lock must not send") },
                        enabled = true,
                        composerStyle = ComposerStyle.COMPACT,
                        voiceEnabled = true,
                        voiceRecording = recording,
                        onVoiceHoldStart = { recording = VoiceRecordingUi(1200L, locked = false) },
                        onVoiceLock = { requests++ },
                        dictation = ComposerDictationActions({ false }, {}, {}, false, false),
                    )
                }
            }
        }
        compose.onNodeWithTag("chat_composer_voice").performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(1_000)
        val lock = compose.onNodeWithTag("composer_voice_lock").assertIsNotSelected()
        val bounds = lock.fetchSemanticsNode().boundsInRoot
        val switch = compose.onNodeWithTag("composer_voice_switch")
        val alternate = switch.fetchSemanticsNode().boundsInRoot
        val root = compose.onRoot()
        root.performTouchInput { moveTo(bounds.center) }
        lock.assertIsSelected()
        compose.mainClock.autoAdvance = false
        root.performTouchInput { up() }
        compose.runOnIdle {
            assertEquals(1, requests)
            Snapshot.sendApplyNotifications()
        }
        compose.mainClock.advanceTimeBy(208)
        val open = lock.assertIsNotSelected().captureToImage().asAndroidBitmap()
        compose.mainClock.advanceTimeBy(112)
        assertTrue(open.sameAs(lock.captureToImage().asAndroidBitmap()))
        compose.runOnIdle {
            assertEquals(1, requests)
            recording = checkNotNull(recording).copy(locked = true)
            Snapshot.sendApplyNotifications()
        }
        compose.mainClock.advanceTimeBy(48)
        lock
            .assertIsSelected()
            .assertHasNoClickAction()
            .assertTouchWidthIsEqualTo(48.dp)
            .assertTouchHeightIsEqualTo(48.dp)
        assertEquals(bounds, lock.fetchSemanticsNode().boundsInRoot)
        val swing = lock.captureToImage().asAndroidBitmap()
        val other = switch.captureToImage().asAndroidBitmap()
        compose.mainClock.advanceTimeBy(64)
        val seat = lock.captureToImage().asAndroidBitmap()
        assertFalse(swing.sameAs(seat))
        assertTrue(other.sameAs(switch.captureToImage().asAndroidBitmap()))
        compose.mainClock.advanceTimeBy(176)
        val settled = lock.captureToImage().asAndroidBitmap()
        assertFalse(seat.sameAs(settled))
        assertFalse(open.sameAs(settled))
        compose.runOnIdle { recording = checkNotNull(recording).copy(elapsedMs = 3200L) }
        compose.mainClock.advanceTimeBy(640)
        assertTrue(settled.sameAs(lock.captureToImage().asAndroidBitmap()))
        assertEquals(bounds, lock.fetchSemanticsNode().boundsInRoot)
        assertEquals(alternate, switch.fetchSemanticsNode().boundsInRoot)
        compose.runOnIdle { assertEquals(1, requests) }
    }

    private var cancellations = 0
    private var stops = 0

    private fun frame() = compose.onRoot().captureToImage().asAndroidBitmap()

    // Compare the painted ring around a measured face, excluding the progress indicator,
    // the returning glyph, or any other content that legitimately changes independently.
    private fun changes(
        before: Bitmap,
        after: Bitmap,
        center: Offset,
        innerDp: Int,
        outerDp: Int,
    ): Int {
        val inner = with(compose.density) { innerDp.dp.toPx() }
        val outer = with(compose.density) { outerDp.dp.toPx() }
        var count = 0
        for (y in maxOf(0, (center.y - outer).toInt())..minOf(before.height - 1, (center.y + outer).toInt())) {
            for (x in maxOf(0, (center.x - outer).toInt())..minOf(before.width - 1, (center.x + outer).toInt())) {
                val distance = (Offset(x + 0.5f, y + 0.5f) - center).getDistanceSquared()
                if (distance in inner * inner..outer * outer && before.getPixel(x, y) != after.getPixel(x, y)) count++
            }
        }
        return count
    }

    private fun mountSpokenPreview() {
        val original = "mine          old"
        draft = TextFieldValue(original, TextRange(original.length, original.length - 3))
        var listening by mutableStateOf(false)
        var finishing by mutableStateOf(false)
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
                                onStop = {
                                    stops++
                                    listening = false
                                    finishing = true
                                },
                                onCancel = {
                                    cancellations++
                                    listening = false
                                    finishing = false
                                },
                                listening = listening,
                                finishing = finishing,
                                provisionalText = "words",
                                preview = if (listening || finishing) draft.insertDictation("new words") else null,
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
            assertEquals(0, stops)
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
    fun stopConvergesOnTheTypedDraftMicWhileProgressIsAlreadyInItsSlot() {
        mountSpokenPreview()
        val mic = compose.onNodeWithTag("chat_composer_voice").fetchSemanticsNode().boundsInRoot
        compose.onNodeWithTag("chat_composer_send").assertExists()
        startDictating()
        val stop = compose.onNodeWithTag("composer_dictation_stop")
        assertEquals(mic, stop.fetchSemanticsNode().boundsInRoot)
        stop.performSemanticsAction(SemanticsActions.OnClick)
        compose.runOnIdle {
            assertEquals(1, stops)
            Snapshot.sendApplyNotifications()
        }
        compose.mainClock.advanceTimeBy(48)
        stop.assertIsNotEnabled().assertHasNoClickAction().assertRangeInfoEquals(ProgressBarRangeInfo.Indeterminate)
        assertEquals(mic, stop.fetchSemanticsNode().boundsInRoot)
        val approaching = frame()
        compose.mainClock.advanceTimeBy(128)
        val braking = frame()
        compose.mainClock.advanceTimeBy(96)
        val settled = frame()
        assertTrue(changes(approaching, settled, mic.center, 26, 40) > 0)
        assertEquals(0, changes(braking, settled, mic.center, 25, 40))
        assertTrue(changes(braking, settled, mic.center, 14, 22) > 0)
        compose.mainClock.advanceTimeBy(240)
        assertEquals(0, changes(settled, frame(), mic.center, 14, 40))
        compose.runOnIdle {
            assertEquals(1, stops)
            assertEquals(0, cancellations)
            assertTrue(sent.isEmpty())
        }
    }

    @Test
    fun discardingDuringFinishingReplacesTheBrakeWithOnlyTheSpokenFold() {
        mountSpokenPreview()
        val original = draft
        val before = frame()
        startDictating()
        val stop = compose.onNodeWithTag("composer_dictation_stop")
        val grip = stop.fetchSemanticsNode().boundsInRoot.center
        val trash = compose.onNodeWithTag("composer_voice_discard")
        val origin = trash.fetchSemanticsNode().boundsInRoot.center
        val preview = compose.onNodeWithTag("composer_dictation_preview")
        val layouts = mutableListOf<TextLayoutResult>()
        preview.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(layouts)) }
        val layout = layouts.single()
        val spoken = preview.fetchSemanticsNode().boundsInRoot.topLeft + layout.getBoundingBox(layout.layoutInput.text.lastIndex - 2).center
        stop.performTouchInput { click() }
        compose.mainClock.advanceTimeBy(48)
        stop.assertIsNotEnabled()
        trash.performSemanticsAction(SemanticsActions.OnClick)
        compose.runOnIdle {
            assertEquals(1, cancellations)
            Snapshot.sendApplyNotifications()
        }
        compose.mainClock.advanceTimeBy(48)
        compose.onNodeWithTag("chat_composer_field").assertTextEquals(original.text)
        val near = frame()
        assertTrue(changes(before, near, spoken, 0, 18) > 0)
        assertEquals(0, changes(before, near, origin, 0, 23))
        assertEquals(0, changes(before, near, grip, 13, 35))
        compose.mainClock.advanceTimeBy(144)
        val far = frame()
        val lifted = spoken - Offset(14f, 35f) * compose.density.density
        assertTrue(changes(before, far, lifted, 0, 24) > 0)
        assertEquals(0, changes(before, far, origin, 0, 19))
        compose.mainClock.advanceTimeBy(208)
        assertTrue(before.sameAs(frame()))
        compose.runOnIdle {
            assertEquals(original, draft)
            assertEquals(1, stops)
            assertEquals(1, cancellations)
            assertTrue(sent.isEmpty())
        }
    }

    @Test
    fun releasingVoiceBrakesAtTheGripEvenWhenReviewRemovesTheMic() {
        var recording by mutableStateOf<VoiceRecordingUi?>(null)
        var reviewing by mutableStateOf(false)
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                    Composer(
                        value = draft,
                        onValueChange = { draft = it },
                        onSend = { sent += draft.text },
                        enabled = true,
                        voiceEnabled = !reviewing,
                        voiceRecording = recording,
                        onVoiceHoldStart = { recording = VoiceRecordingUi(1200L, locked = false) },
                        onVoiceHoldStop = {
                            stops++
                            recording = null
                            reviewing = true
                        },
                        onVoiceHoldCancel = { error("Backtracking is not a discard") },
                        placeholder = "",
                    )
                }
            }
        }
        val mic = compose.onNodeWithTag("chat_composer_voice")
        val grip = mic.fetchSemanticsNode().boundsInRoot.center
        mic.performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(1_000)
        val trash = compose.onNodeWithTag("composer_voice_discard")
        val target = trash.fetchSemanticsNode().boundsInRoot.center
        val root = compose.onRoot()
        root.performTouchInput { moveTo(target) }
        trash.assertIsSelected()
        root.performTouchInput { moveTo(grip) }
        trash.assertIsNotSelected()
        compose.mainClock.autoAdvance = false
        root.performTouchInput { up() }
        compose.runOnIdle {
            assertTrue(reviewing)
            assertEquals(1, stops)
            assertTrue(sent.isEmpty())
        }
        compose.mainClock.advanceTimeBy(48)
        mic.assertDoesNotExist()
        val approaching = frame()
        compose.mainClock.advanceTimeBy(256)
        val settled = frame()
        assertTrue(changes(approaching, settled, grip, 26, 40) > 0)
        assertEquals(0, changes(approaching, settled, target, 0, 40))
    }

    @Test
    fun lockedDiscardBreaksUpTheLiveEdgeWithoutStagingVoice() {
        discardLiveEdge(LayoutDirection.Ltr)
    }

    @Test
    fun rtlDiscardLiftsTheWaveformFromTheTrashSideFirst() {
        discardLiveEdge(LayoutDirection.Rtl)
    }

    private fun discardLiveEdge(direction: LayoutDirection) {
        val peaks = MutableSharedFlow<Int>(extraBufferCapacity = 1)
        var recording by mutableStateOf<VoiceRecordingUi?>(null)
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides direction) {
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
        val wave = compose.onNodeWithTag("composer_voice_edge").fetchSemanticsNode().boundsInRoot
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
        val breaking = frame()
        compose.mainClock.advanceTimeBy(112)
        val curling = frame()
        compose.mainClock.advanceTimeBy(288)
        assertTrue(before.sameAs(field.captureToImage().asAndroidBitmap()))
        val settled = frame()
        val ltr = direction == LayoutDirection.Ltr
        val dp = compose.density.density

        fun paint(
            image: Bitmap,
            start: Float,
            end: Float,
            minLift: Int,
            maxLift: Int,
        ): Int {
            var count = 0
            for (row in (wave.bottom - maxLift * dp).toInt() until (wave.bottom - minLift * dp).toInt()) {
                for (column in (wave.width * start).toInt() until (wave.width * end).toInt()) {
                    val x = if (ltr) wave.left.toInt() + column else wave.right.toInt() - 1 - column
                    if (image.getPixel(x, row) != settled.getPixel(x, row)) count++
                }
            }
            return count
        }

        assertTrue("The recorded crest is still attached", paint(breaking, 0.64f, 1f, 4, 14) > 0)
        assertTrue("The leading edge curls above the source", paint(breaking, -0.36f, 0.46f, 16, 54) > 0)
        assertEquals("The trailing edge has not lifted", 0, paint(breaking, 0.64f, 1f, 16, 54))
        assertTrue("The curl travels to the far end", paint(curling, 0.48f, 1f, 16, 54) > 0)
        assertEquals("The leading baseline has cleared", 0, paint(curling, 0f, 0.4f, 0, 4))
        compose.mainClock.advanceTimeBy(224)
        assertTrue(settled.sameAs(frame()))
    }

    @Test
    fun reducedMotionDropsDiscardInkImmediately() {
        scale.scaleFactor = 0f
        mountSpokenPreview()
        val original = draft
        val before = frame()
        val field = compose.onNodeWithTag("chat_composer_field")
        val trash = compose.onNodeWithTag("composer_voice_discard")
        startDictating()
        trash.performTouchInput { click() }
        compose.runOnIdle { assertEquals(1, cancellations) }
        compose.mainClock.advanceTimeBy(96)
        compose.onNodeWithTag("composer_dictation_preview").assertDoesNotExist()
        field.assertTextEquals(original.text)
        val restored = field.captureToImage().asAndroidBitmap()
        assertTrue(before.sameAs(frame()))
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
