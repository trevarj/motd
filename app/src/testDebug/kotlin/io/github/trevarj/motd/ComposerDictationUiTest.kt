package io.github.trevarj.motd

import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.PlatformTextInputInterceptor
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.platform.PlatformTextInputSession
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.trevarj.motd.audio.VoiceInputMode
import io.github.trevarj.motd.data.prefs.ComposerStyle
import io.github.trevarj.motd.ui.chat.VoiceRecordingUi
import io.github.trevarj.motd.ui.components.Composer
import io.github.trevarj.motd.ui.components.ComposerDictationActions
import io.github.trevarj.motd.ui.components.DictationRim
import io.github.trevarj.motd.ui.theme.MotdTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-w360dp-h800dp")
class ComposerDictationUiTest {
    @get:Rule(order = 1)
    val uiDispatcher = UiDispatcherResetRule()

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun oneMicOffersAccessibleActivationInEitherModeAndKeepsDictationNextToSend() {
        var mode by mutableStateOf(VoiceInputMode.DICTATION)
        val style = mutableStateOf(ComposerStyle.COMFORTABLE)
        val draft = mutableStateOf(TextFieldValue())
        val ready = mutableStateOf(false)
        var starts = 0
        var voiceStarts = 0
        var sends = 0
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                Composer(
                    value = draft.value,
                    onValueChange = { draft.value = it },
                    onSend = { sends++ },
                    enabled = true,
                    composerStyle = style.value,
                    voiceEnabled = draft.value.text.isBlank(),
                    voiceInputMode = mode,
                    onVoiceAccessibilityStart = { voiceStarts++ },
                    dictation =
                        if (ready.value) {
                            ComposerDictationActions(
                                onStart = {
                                    starts++
                                    true
                                },
                                onStop = {},
                                onCancel = {},
                                listening = false,
                                finishing = false,
                            )
                        } else {
                            null
                        },
                )
            }
        }

        val mic = compose.onNodeWithTag("chat_composer_voice")
        val noAlternate = SemanticsMatcher.keyNotDefined(SemanticsActions.CustomActions)
        mic.assertContentDescriptionEquals("Record voice message").assert(noAlternate)
        compose.runOnIdle { ready.value = true }

        fun alternate(label: String) {
            val action = mic.fetchSemanticsNode().config[SemanticsActions.CustomActions].single()
            assertEquals(label, action.label)
            compose.runOnIdle { assertTrue(action.action()) }
        }

        for (composerStyle in ComposerStyle.entries) {
            compose.runOnIdle {
                mode = VoiceInputMode.MESSAGE
                style.value = composerStyle
                draft.value = TextFieldValue()
            }
            compose.onAllNodesWithTag("chat_composer_voice").assertCountEquals(1)
            mic.assertContentDescriptionEquals("Record voice message").performSemanticsAction(SemanticsActions.OnClick)
            alternate("Dictate")
            compose.runOnIdle { mode = VoiceInputMode.DICTATION }
            mic.assertContentDescriptionEquals("Dictate").performSemanticsAction(SemanticsActions.OnClick)
            alternate("Record voice message")

            compose.runOnIdle {
                mode = VoiceInputMode.MESSAGE
                draft.value = TextFieldValue("Existing draft")
            }
            compose.onAllNodesWithTag("chat_composer_voice").assertCountEquals(1)
            mic.assertContentDescriptionEquals("Dictate").assert(noAlternate).performSemanticsAction(SemanticsActions.OnClick)
            compose.onNodeWithTag("chat_composer_send").assertIsDisplayed().performClick()
        }
        compose.runOnIdle {
            assertEquals(3 * ComposerStyle.entries.size, starts)
            assertEquals(2 * ComposerStyle.entries.size, voiceStarts)
            assertEquals(ComposerStyle.entries.size, sends)
        }
    }

    @Test
    fun dictationRimGlintTravelsAroundAllFourEdgesAndStopsWithReducedMotion() {
        var animated by mutableStateOf(true)
        val fill = Color(0xFF151B1E)
        val light = Color(0xFF9CDADF)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            Box(Modifier.size(180.dp, 54.dp).background(fill).testTag("recording_rim")) {
                DictationRim(20.dp, light, fill, animated)
            }
        }
        compose.mainClock.advanceTimeByFrame()
        val rim = compose.onNodeWithTag("recording_rim")
        val inset = with(compose.density) { 1.5.dp.toPx().toInt() }
        val frames =
            List(21) {
                val frame = rim.captureToImage().asAndroidBitmap()
                val x = frame.width / 2
                val y = frame.height / 2
                val edges =
                    listOf(
                        frame.getPixel(x, inset),
                        frame.getPixel(frame.width - 1 - inset, y),
                        frame.getPixel(x, frame.height - 1 - inset),
                        frame.getPixel(inset, y),
                    )
                compose.mainClock.advanceTimeBy(64)
                edges.map { (it ushr 8) and 255 }
            }
        for (edge in 0..3) {
            val brightness = frames.map { it[edge] }
            assertTrue("Edge $edge did not shimmer: $brightness", brightness.max() - brightness.min() > 25)
        }
        val resting = rim.captureToImage().asAndroidBitmap()
        compose.mainClock.advanceTimeBy(900)
        assertTrue(resting.sameAs(rim.captureToImage().asAndroidBitmap()))
        compose.runOnIdle {
            animated = false
            Snapshot.sendApplyNotifications()
        }
        compose.mainClock.advanceTimeBy(64)
        val still = rim.captureToImage().asAndroidBitmap()
        assertTrue("The stationary high-contrast outline was not installed", !resting.sameAs(still))
        compose.mainClock.advanceTimeBy(900)
        assertTrue(still.sameAs(rim.captureToImage().asAndroidBitmap()))
    }

    private val events = mutableListOf<String>()
    private val pulses = mutableListOf<HapticFeedbackType>()
    private val haptics =
        object : HapticFeedback {
            override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
                pulses += hapticFeedbackType
            }
        }
    private var mounted by mutableStateOf(true)
    private var enabled by mutableStateOf(true)
    private var bottomInset by mutableStateOf(120.dp)
    private var sideInset by mutableStateOf(0.dp)
    private var style by mutableStateOf(ComposerStyle.COMFORTABLE)
    private val touch get() = compose.onNodeWithTag("touch_host")
    private val switch get() = compose.onNodeWithTag("composer_voice_switch")
    private val discard get() = compose.onNodeWithTag("composer_voice_discard")
    private val lock get() = compose.onNodeWithTag("composer_voice_lock")
    private val mic get() = compose.onNodeWithTag("chat_composer_voice")
    private val stop get() = compose.onNodeWithTag("voice_stop_locked")
    private val dictateStop get() = compose.onNodeWithTag("composer_dictation_stop")
    private val tools get() = compose.onNodeWithTag("chat_composer_tools")
    private val editor get() = compose.onNodeWithTag("chat_composer_field")
    private val preview get() = compose.onNodeWithTag("composer_dictation_preview")
    private val listeningHint get() = compose.onNodeWithTag("composer_dictation_listening_hint")
    private var listening by mutableStateOf(false)
    private var finishing by mutableStateOf(false)
    private var partial by mutableStateOf("provisional")
    private var acceptStart = true
    private var textOrigin = Offset.Unspecified
    private var holdDelayMillis = 0L

    private fun mountHold(
        mode: VoiceInputMode,
        model: Boolean = true,
        voice: Boolean = true,
        rtl: Boolean = false,
        draft: String = "",
        showTools: Boolean = true,
        caret: Int = draft.length,
    ) {
        var recording by mutableStateOf<VoiceRecordingUi?>(null)
        compose.setContent {
            val platformHoldDelay = LocalViewConfiguration.current.longPressTimeoutMillis
            SideEffect { holdDelayMillis = maxOf(500L, platformHoldDelay) }
            MotdTheme(dynamicColor = false) {
                CompositionLocalProvider(
                    LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
                    LocalHapticFeedback provides haptics,
                ) {
                    Box(Modifier.fillMaxSize().testTag("touch_host"), contentAlignment = Alignment.BottomCenter) {
                        if (mounted) {
                            Composer(
                                modifier = Modifier.padding(bottom = bottomInset, end = sideInset),
                                value = TextFieldValue(draft, TextRange(caret)),
                                composerStyle = style,
                                showEmojiTool = showTools,
                                onFieldTextPositioned = { textOrigin = it },
                                onValueChange = { events += "edit" },
                                onSend = { events += "send" },
                                enabled = enabled,
                                voiceInputMode = mode,
                                voiceEnabled = voice && !listening,
                                voiceRecording = recording,
                                onVoiceHoldStart = {
                                    recording = VoiceRecordingUi(elapsedMs = 8_000, locked = false)
                                    events += "record"
                                },
                                onVoiceHoldStop = {
                                    recording = null
                                    events += "stage"
                                },
                                onVoiceHoldCancel = {
                                    recording = null
                                    events += "discard"
                                },
                                onVoiceLock = {
                                    recording = checkNotNull(recording).copy(elapsedMs = 9_000, locked = true)
                                    events += "lock"
                                },
                                onVoiceAccessibilityStart = {
                                    recording = VoiceRecordingUi(elapsedMs = 0, locked = true)
                                    events += "activate voice"
                                },
                                dictation =
                                    if (model) {
                                        ComposerDictationActions(
                                            onStart = {
                                                if (acceptStart) {
                                                    recording = null
                                                    listening = true
                                                    events += "dictate"
                                                }
                                                acceptStart
                                            },
                                            onStop = {
                                                listening = false
                                                events += "finish"
                                            },
                                            onCancel = {
                                                listening = false
                                                finishing = false
                                                events += "cancel"
                                            },
                                            listening = listening,
                                            finishing = finishing,
                                            provisionalText = partial,
                                            preview =
                                                if ((listening || finishing) && partial.isNotEmpty()) {
                                                    val projected = "$draft $partial".trimStart()
                                                    TextFieldValue(projected, TextRange(projected.length))
                                                } else {
                                                    null
                                                },
                                            onSwitchToVoice =
                                                if (listening && voice) {
                                                    {
                                                        listening = false
                                                        recording = VoiceRecordingUi(elapsedMs = 0, locked = true)
                                                        events += "switch to voice"
                                                    }
                                                } else {
                                                    null
                                                },
                                        )
                                    } else {
                                        null
                                    },
                            )
                        }
                    }
                }
            }
        }
    }

    private fun hold(): Offset {
        val center = mic.fetchSemanticsNode().boundsInRoot.center
        touch.performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(1_000)
        compose.onNodeWithTag("composer_voice_hold").assertIsDisplayed()
        val grip =
            compose
                .onNodeWithTag("composer_voice_grip")
                .assertIsDisplayed()
                .fetchSemanticsNode()
                .boundsInRoot
                .center
        assertTrue("Grip moved in $style: idle mic $center, held grip $grip", (grip - center).getDistance() <= 1f)
        return center
    }

    private fun enterSwitch(origin: Offset) {
        val target =
            switch
                .assertIsDisplayed()
                .assertIsNotSelected()
                .fetchSemanticsNode()
                .boundsInRoot
                .center
        assertTrue(target.y < origin.y)
        touch.performTouchInput {
            moveTo((origin + target) / 2f)
            moveTo(target)
        }
        switch.assertIsSelected()
    }

    private fun release() {
        touch.performTouchInput { up() }
        compose.onNodeWithTag("composer_voice_hold").assertDoesNotExist()
    }

    @Test
    fun microphoneShowsContactBeforeTheHoldAndClearsItOnReleaseOrCancel() {
        mountHold(VoiceInputMode.DICTATION)
        val center = mic.fetchSemanticsNode().boundsInRoot.center
        val idle = mic.captureToImage().asAndroidBitmap()
        val faceX = idle.width / 4
        val faceY = idle.height / 2
        for (cancelled in listOf(false, true)) {
            touch.performTouchInput { down(center) }
            compose.mainClock.advanceTimeBy(32)
            val pressed = mic.captureToImage().asAndroidBitmap()
            assertNotEquals(idle.getPixel(faceX, faceY), pressed.getPixel(faceX, faceY))
            assertEquals(idle.getPixel(1, 1), pressed.getPixel(1, 1))
            touch.performTouchInput { if (cancelled) cancel() else up() }
            compose.mainClock.advanceTimeBy(32)
            assertTrue(idle.sameAs(mic.captureToImage().asAndroidBitmap()))
        }
        compose.runOnIdle { assertTrue(events.isEmpty()) }
    }

    @Test
    fun physicalVoicePressWaitsThenRecordsUntilReleaseUnlessDraggedToLock() {
        assertPhysicalPress(VoiceInputMode.MESSAGE)
    }

    @Test
    fun physicalDictationPressWaitsThenListensUntilReleaseUnlessDraggedToLock() {
        assertPhysicalPress(VoiceInputMode.DICTATION)
    }

    private fun assertPhysicalPress(mode: VoiceInputMode) {
        mountHold(mode)
        val message = mode == VoiceInputMode.MESSAGE
        val started = if (message) "record" else "dictate"
        val ended = if (message) "stage" else "finish"
        val handsFreeStop = if (message) stop else dictateStop
        val origin = mic.fetchSemanticsNode().boundsInRoot.center

        touch.performTouchInput { click(origin) }
        mic.assertIsDisplayed()
        lock.assertDoesNotExist()
        compose.runOnIdle { assertTrue(events.isEmpty()) }

        touch.performTouchInput { down(origin) }
        compose.mainClock.advanceTimeBy(holdDelayMillis - 64)
        mic.assertIsDisplayed()
        lock.assertDoesNotExist()
        compose.runOnIdle { assertTrue(events.isEmpty()) }

        compose.mainClock.advanceTimeBy(128)
        compose.onNodeWithTag("composer_voice_hold").assertIsDisplayed()
        lock.assertIsNotSelected().assertHasNoClickAction()
        handsFreeStop.assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf(started), events) }

        release()
        mic.assertIsDisplayed()
        lock.assertDoesNotExist()
        handsFreeStop.assertDoesNotExist()
        val afterRelease = listOf(started, ended)
        compose.runOnIdle { assertEquals(afterRelease, events) }

        hold()
        touch.performTouchInput { moveTo(lock.fetchSemanticsNode().boundsInRoot.center) }
        lock.assertIsSelected().assertContentDescriptionEquals("Recording locked")
        handsFreeStop.assertHasClickAction()
        val locked = afterRelease + if (message) listOf(started, "lock") else listOf(started)
        compose.runOnIdle { assertEquals(locked, events) }
        touch.performTouchInput { moveTo(origin) }
        release()
        compose.runOnIdle { assertEquals(locked, events) }
        handsFreeStop.assertHasClickAction().performSemanticsAction(SemanticsActions.OnClick)
        compose.runOnIdle { assertEquals(locked + ended, events) }
    }

    @Test
    fun fastVoiceSlideLocksAsThePadReachesTheFingerBeforeLongPress() {
        assertFastSlide(VoiceInputMode.MESSAGE)
    }

    @Test
    fun fastDictationSlideLocksAsThePadReachesTheFingerBeforeLongPress() {
        assertFastSlide(VoiceInputMode.DICTATION)
    }

    private fun assertFastSlide(mode: VoiceInputMode) {
        mountHold(mode)
        val origin = mic.fetchSemanticsNode().boundsInRoot.center
        val voice = mode == VoiceInputMode.MESSAGE
        val activeStop = if (voice) stop else dictateStop
        val started = if (voice) listOf("record") else listOf("dictate")
        val locked = if (voice) started + "lock" else started
        compose.mainClock.autoAdvance = false
        touch.performTouchInput {
            down(origin)
            moveBy(Offset(0f, -94.dp.toPx()), delayMillis = 48)
        }
        compose.runOnIdle {
            assertEquals(started, events)
            Snapshot.sendApplyNotifications()
        }
        compose.mainClock.advanceTimeByFrame()
        lock.assertDoesNotExist()
        activeStop.assertDoesNotExist()
        compose.mainClock.advanceTimeBy(128)
        lock.assertIsSelected().assertContentDescriptionEquals("Recording locked")
        activeStop.assertHasClickAction()
        compose.runOnIdle { assertEquals(locked, events) }
        touch.performTouchInput {
            moveTo(origin)
            up()
        }
        compose.mainClock.advanceTimeBy(240)
        activeStop.assertHasClickAction()
        compose.runOnIdle {
            assertEquals(locked, events)
            assertEquals(listOf(HapticFeedbackType.LongPress), pulses)
        }
        activeStop.performSemanticsAction(SemanticsActions.OnClick)
        compose.runOnIdle { assertEquals(locked + if (voice) "stage" else "finish", events) }
    }

    @Test
    fun cancellingAnEarlySlideBeforeTheFirstListeningFrameDoesNotLeaveDictationRunning() {
        mountHold(VoiceInputMode.DICTATION)
        val origin = mic.fetchSemanticsNode().boundsInRoot.center
        touch.performTouchInput {
            down(origin)
            moveBy(Offset(0f, -94.dp.toPx()))
            cancel()
        }
        compose.mainClock.advanceTimeBy(600)
        mic.assertIsDisplayed()
        lock.assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf("dictate", "cancel"), events) }
    }

    @Test
    fun backingOutDuringRevealDoesNotLockWhenThePadArrives() {
        mountHold(VoiceInputMode.MESSAGE)
        val origin = mic.fetchSemanticsNode().boundsInRoot.center
        touch.performTouchInput {
            down(origin)
            moveBy(Offset(0f, -94.dp.toPx()))
            moveTo(origin)
        }
        compose.mainClock.advanceTimeBy(240)
        lock.assertIsNotSelected()
        release()
        compose.runOnIdle { assertEquals(listOf("record", "stage"), events) }
    }

    @Test
    fun keyboardAndDpadReleaseStartHandsFreeInTheRememberedMode() {
        mountHold(VoiceInputMode.DICTATION)
        for ((index, key) in listOf(Key.Enter, Key.DirectionCenter).withIndex()) {
            mic.performSemanticsAction(SemanticsActions.RequestFocus) { assertTrue(it()) }
            mic.assertIsFocused().performKeyInput { keyDown(key) }
            lock.assertDoesNotExist()
            compose.runOnIdle { assertEquals(index * 2, events.size) }

            touch.performKeyInput { keyUp(key) }
            lock.assertIsSelected().assertContentDescriptionEquals("Recording locked")
            dictateStop.assertHasClickAction().performSemanticsAction(SemanticsActions.OnClick)
        }
        compose.runOnIdle { assertEquals(listOf("dictate", "finish", "dictate", "finish"), events) }
    }

    @Test
    fun draggingAcrossTheRailOnlyArmsAtTrashAndDiscardsOnRelease() {
        mountHold(VoiceInputMode.MESSAGE)
        val origin = hold()
        val trash =
            discard
                .assertIsDisplayed()
                .assertIsNotSelected()
                .fetchSemanticsNode()
                .boundsInRoot
        assertEquals(origin.y, trash.center.y, 1f)
        assertTrue(trash.right < switch.fetchSemanticsNode().boundsInRoot.left)
        touch.performTouchInput { moveTo((origin + trash.center) / 2f) }
        discard.assertIsNotSelected()
        touch.performTouchInput { moveTo(trash.center) }
        discard.assertIsSelected()
        compose.runOnIdle { assertEquals(listOf("record"), events) }
        release()
        compose.runOnIdle { assertEquals(listOf("record", "discard"), events) }
    }

    @Test
    fun leavingTrashPastItsFarEdgeOrBackTowardTheMicStagesInsteadOfDiscarding() {
        mountHold(VoiceInputMode.MESSAGE)
        val origin = hold()
        val trash = discard.fetchSemanticsNode().boundsInRoot
        touch.performTouchInput { moveTo(trash.center) }
        discard.assertIsSelected()
        touch.performTouchInput { moveTo(Offset(trash.left - 8.dp.toPx(), trash.center.y)) }
        discard.assertIsNotSelected()
        touch.performTouchInput { moveTo(trash.center) }
        discard.assertIsSelected()
        touch.performTouchInput { moveTo(origin) }
        discard.assertIsNotSelected()
        release()
        compose.runOnIdle { assertEquals(listOf("record", "stage"), events) }
    }

    @Test
    fun crossingTheLockCommitsOnceAndTheOriginalFingerCannotSwitchDiscardOrStop() {
        mountHold(VoiceInputMode.MESSAGE)
        val origin = hold()
        val upper =
            lock
                .assertIsDisplayed()
                .fetchSemanticsNode()
                .boundsInRoot
                .center
        assertEquals(origin.x, upper.x, 1f)
        val alternate = switch.fetchSemanticsNode().boundsInRoot
        assertEquals(alternate.center.y, upper.y, 1f)
        val trash = discard.fetchSemanticsNode().boundsInRoot.center
        compose.runOnIdle { pulses.clear() }
        touch.performTouchInput { moveTo(upper) }
        lock.assertIsSelected()
        stop.assertHasClickAction()
        compose.runOnIdle { assertEquals(listOf("record", "lock"), events) }
        touch.performTouchInput {
            moveTo(origin)
            moveTo(upper)
            moveTo(alternate.center)
            moveTo(trash)
        }
        release()
        compose.runOnIdle {
            assertEquals(listOf("record", "lock"), events)
            assertEquals(listOf(HapticFeedbackType.LongPress), pulses)
        }
        switch.assertContentDescriptionEquals("Discard recording and dictate").performTouchInput { click() }
        dictateStop.assertHasClickAction()
        stop.assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf("record", "lock", "dictate"), events) }
    }

    @Test
    @Config(qualifiers = "en-w260dp-h700dp")
    fun narrowRtlComposerKeepsFullSizePadsAndCancelsDictationOnlyOnTrashRelease() {
        val draft = "שלום 👩‍👩‍👧‍👦"
        partial = ""
        mountHold(VoiceInputMode.DICTATION, rtl = true, draft = draft, caret = 0)
        val plus = tools.fetchSemanticsNode().boundsInRoot
        val field = editor.fetchSemanticsNode().boundsInRoot
        val origin = hold()
        val layouts = mutableListOf<TextLayoutResult>()
        listeningHint.assertTextEquals("Listening… $draft")
        listeningHint.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertEquals(ResolvedTextDirection.Rtl, layouts.single().getParagraphDirection(0))
        val trash = discard.assertWidthIsEqualTo(48.dp).fetchSemanticsNode().boundsInRoot
        assertEquals(plus, trash)
        assertEquals(field, editor.fetchSemanticsNode().boundsInRoot)
        assertTrue(!trash.overlaps(field))
        val alternate = switch.assertWidthIsEqualTo(48.dp).fetchSemanticsNode().boundsInRoot
        val upper = lock.assertWidthIsEqualTo(48.dp).fetchSemanticsNode().boundsInRoot
        assertTrue(trash.center.x > alternate.center.x && alternate.left > upper.right)
        assertEquals(origin.y, trash.center.y, 1f)
        touch.performTouchInput { moveTo(trash.center) }
        discard.assertIsSelected()
        compose.runOnIdle { assertEquals(listOf("dictate"), events) }
        release()
        editor.assertTextEquals(draft)
        compose.runOnIdle { assertEquals(listOf("dictate", "cancel"), events) }
    }

    @Test
    fun originalLineAndPadsStayPutThroughPartialLockAndAccessibleRestart() {
        partial = ""
        mountHold(VoiceInputMode.DICTATION, draft = "Meet me")
        editor.performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        val original = editor.assertIsFocused().fetchSemanticsNode()
        val field = original.boundsInRoot
        val start = textOrigin
        val plus = tools.fetchSemanticsNode().boundsInRoot
        val button = mic.fetchSemanticsNode().boundsInRoot
        compose.onNodeWithTag("chat_composer_send").assertHasClickAction()
        hold()
        listeningHint.assertIsDisplayed().assertTextEquals("Meet me Listening…")
        assertEquals(start, textOrigin)
        assertEquals(plus, discard.fetchSemanticsNode().boundsInRoot)
        compose.runOnIdle { partial = "at 6" }
        val upper = lock.assertHasNoClickAction().fetchSemanticsNode().boundsInRoot
        val other = switch.fetchSemanticsNode().boundsInRoot

        fun assertInPlace() {
            listeningHint.assertDoesNotExist()
            preview.assertTextEquals("Meet me at 6")
            val frozen = editor.assertIsFocused().fetchSemanticsNode()
            assertEquals(original.id, frozen.id)
            assertEquals(field, frozen.boundsInRoot)
            assertEquals(start, textOrigin)
            assertEquals(plus, discard.fetchSemanticsNode().boundsInRoot)
            assertEquals(upper, lock.fetchSemanticsNode().boundsInRoot)
            assertEquals(other, switch.fetchSemanticsNode().boundsInRoot)
            compose.onNodeWithTag("chat_composer_send").assertDoesNotExist()
            tools.assertDoesNotExist()
        }
        assertInPlace()
        touch.performTouchInput { moveTo(upper.center) }
        lock.assertHasNoClickAction().assertIsSelected().assertContentDescriptionEquals("Recording locked")
        assertInPlace()
        assertEquals(button, dictateStop.fetchSemanticsNode().boundsInRoot)
        touch.performTouchInput { cancel() }
        assertInPlace()
        dictateStop.assertHasClickAction()
        touch.performTouchInput { click(upper.center) }
        compose.runOnIdle { assertEquals(listOf("dictate"), events) }
        compose.mainClock.autoAdvance = false
        discard.performTouchInput { click() }
        compose.runOnIdle { Snapshot.sendApplyNotifications() }
        compose.mainClock.advanceTimeByFrame()
        editor.assertIsFocused().assertTextEquals("Meet me")
        assertEquals(original.id, editor.fetchSemanticsNode().id)
        assertEquals(field, editor.fetchSemanticsNode().boundsInRoot)
        assertEquals(button, mic.fetchSemanticsNode().boundsInRoot)
        tools.assertDoesNotExist()
        dictateStop.assertDoesNotExist()
        compose.mainClock.advanceTimeBy(240)
        assertEquals(start, textOrigin)
        assertEquals(field, editor.assertIsFocused().fetchSemanticsNode().boundsInRoot)
        mic.performSemanticsAction(SemanticsActions.OnClick)
        compose.mainClock.autoAdvance = true
        assertInPlace()
        assertEquals(button, dictateStop.fetchSemanticsNode().boundsInRoot)
        touch.performTouchInput { click(button.center) }
        compose.runOnIdle { assertEquals(listOf("dictate", "cancel", "dictate", "finish"), events) }
    }

    @Test
    fun noToolsKeepsRaisedTrashClearOfTheEditorAndOtherGestures() {
        partial = ""
        mountHold(VoiceInputMode.DICTATION, draft = "Keep\nmy draft", showTools = false, rtl = true)
        tools.assertDoesNotExist()
        val identity = editor.fetchSemanticsNode().id
        val field = editor.fetchSemanticsNode().boundsInRoot
        val original = touch.captureToImage().asAndroidBitmap()
        hold()
        val trash = discard.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue(trash.bottom <= field.top)
        assertTrue(trash.left >= switch.fetchSemanticsNode().boundsInRoot.right)
        assertEquals(field, editor.fetchSemanticsNode().boundsInRoot)
        touch.performTouchInput { moveTo(trash.center) }
        discard.assertIsSelected()
        compose.mainClock.autoAdvance = false
        touch.performTouchInput { up() }
        compose.runOnIdle {
            assertEquals(listOf("dictate", "cancel"), events)
            Snapshot.sendApplyNotifications()
        }
        compose.mainClock.advanceTimeByFrame()
        editor.assertTextEquals("Keep\nmy draft")
        assertEquals(identity, editor.fetchSemanticsNode().id)
        assertEquals(field, editor.fetchSemanticsNode().boundsInRoot)
        discard.assertDoesNotExist()
        lock.assertDoesNotExist()
        switch.assertDoesNotExist()
        dictateStop.assertDoesNotExist()
        compose.onNodeWithTag("chat_composer_send").assertDoesNotExist()
        val first = touch.captureToImage().asAndroidBitmap()
        compose.mainClock.advanceTimeBy(320)
        val open = touch.captureToImage().asAndroidBitmap()
        val before = IntArray(original.width)
        val after = IntArray(original.width)
        val lidTop = trash.top - trash.height / 4f
        var binPixels = 0
        var outsidePixels = 0
        for (y in 0 until original.height) {
            first.getPixels(before, 0, original.width, 0, y, original.width, 1)
            open.getPixels(after, 0, original.width, 0, y, original.width, 1)
            if (before.contentEquals(after)) continue
            for (x in before.indices) {
                if (before[x] == after[x]) continue
                if (x >= trash.left && x < trash.right && y >= lidTop && y < trash.bottom) binPixels++ else outsidePixels++
            }
        }
        assertTrue("Discard should animate the raised bin", binPixels > 0)
        assertEquals("An empty dictation has no ink to lift outside the bin", 0, outsidePixels)
        val shoulderX = field.center.x.toInt()
        val shoulderY = trash.center.y.toInt()
        assertNotEquals(original.getPixel(shoulderX, shoulderY), open.getPixel(shoulderX, shoulderY))
        compose.mainClock.advanceTimeBy(320)
        assertEquals(open.getPixel(shoulderX, shoulderY), touch.captureToImage().asAndroidBitmap().getPixel(shoulderX, shoulderY))
        compose.mainClock.advanceTimeBy(352)
        editor.assertTextEquals("Keep\nmy draft")
        assertEquals(identity, editor.fetchSemanticsNode().id)
        assertEquals(field, editor.fetchSemanticsNode().boundsInRoot)
        assertTrue(original.sameAs(touch.captureToImage().asAndroidBitmap()))
    }

    @Test
    fun changingWidthOrKeyboardPositionRetiresTheDiscardWithoutReplayingIt() {
        style = ComposerStyle.COMPACT
        mountHold(VoiceInputMode.DICTATION, draft = "Keep")
        val field = editor.fetchSemanticsNode().boundsInRoot
        val button = mic.fetchSemanticsNode().boundsInRoot
        val idle = touch.captureToImage().asAndroidBitmap()
        for (resize in listOf(true, false)) {
            compose.mainClock.autoAdvance = true
            hold()
            val bin = discard.fetchSemanticsNode().boundsInRoot.center
            touch.performTouchInput { moveTo(bin) }
            discard.assertIsSelected()
            compose.mainClock.autoAdvance = false
            touch.performTouchInput { up() }
            compose.mainClock.advanceTimeBy(112)
            tools.assertDoesNotExist()
            compose.runOnIdle {
                if (resize) sideInset = 24.dp else bottomInset = 44.dp
                Snapshot.sendApplyNotifications()
            }
            compose.mainClock.advanceTimeBy(64)
            tools.assertIsDisplayed()
            editor.assertTextEquals("Keep")
            val moved = mic.fetchSemanticsNode().boundsInRoot
            if (resize) {
                assertEquals(button.left - 24 * compose.density.density, moved.left, 1f)
            } else {
                assertEquals(button.top + 76 * compose.density.density, moved.top, 1f)
            }
            compose.runOnIdle {
                sideInset = 0.dp
                bottomInset = 120.dp
                Snapshot.sendApplyNotifications()
            }
            compose.mainClock.advanceTimeBy(64)
            assertEquals(button, mic.fetchSemanticsNode().boundsInRoot)
            assertEquals(field, editor.fetchSemanticsNode().boundsInRoot)
            assertTrue("Discard replayed after restoring resize=$resize", idle.sameAs(touch.captureToImage().asAndroidBitmap()))
        }
        compose.runOnIdle { assertEquals(listOf("dictate", "cancel", "dictate", "cancel"), events) }
    }

    @Test
    fun pointerCancellationOnArmedTrashCleansUpWithoutPaintingARelease() {
        mountHold(VoiceInputMode.DICTATION, draft = "Keep")
        val original = touch.captureToImage().asAndroidBitmap()
        hold()
        val trash = discard.fetchSemanticsNode().boundsInRoot
        touch.performTouchInput { moveTo(trash.center) }
        discard.assertIsSelected()
        compose.mainClock.autoAdvance = false
        touch.performTouchInput { cancel() }
        compose.runOnIdle {
            assertEquals(listOf("dictate", "cancel"), events)
            Snapshot.sendApplyNotifications()
        }
        compose.mainClock.advanceTimeBy(80)
        editor.assertTextEquals("Keep")
        assertTrue(original.sameAs(touch.captureToImage().asAndroidBitmap()))
    }

    @Test
    fun rejectedOrInterruptedCaptureCannotLeaveAStaleRelease() {
        acceptStart = false
        mountHold(VoiceInputMode.DICTATION)
        mic.performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(1_000)
        compose.onNodeWithTag("composer_voice_hold").assertDoesNotExist()
        touch.performTouchInput { up() }
        compose.runOnIdle {
            assertTrue(events.isEmpty())
            acceptStart = true
        }
        hold()
        compose.runOnIdle { listening = false }
        mic.assertIsDisplayed()
        release()
        hold()
        compose.runOnIdle {
            listening = false
            finishing = true
        }
        lock.assertDoesNotExist()
        switch.assertDoesNotExist()
        dictateStop.assertIsNotEnabled().assertHasNoClickAction()
        release()
        discard.performTouchInput { click() }
        compose.runOnIdle { assertEquals(listOf("dictate", "dictate", "cancel"), events) }
    }

    @Test
    fun releaseOnTheOtherMicStartsHandsFreeDictationWithoutStagingVoice() {
        mountHold(VoiceInputMode.MESSAGE)
        enterSwitch(hold())
        compose.runOnIdle { assertEquals(listOf("record"), events) }
        release()
        dictateStop.assertHasClickAction()
        compose.runOnIdle { assertEquals(listOf("record", "dictate"), events) }
        switch.performTouchInput { click() }
        compose.runOnIdle { assertEquals("switch to voice", events.last()) }
    }

    @Test
    fun heldDictationKeepsItsFingerAndMirrorsTheTargetWhileTheEditorMoves() {
        mountHold(VoiceInputMode.DICTATION, rtl = true, draft = "Keep this")
        val origin = hold()
        enterSwitch(origin)
        compose.runOnIdle {
            bottomInset = 0.dp
            sideInset = 84.dp
        }
        switch.assertIsNotSelected()
        val moved =
            compose
                .onNodeWithTag("composer_voice_grip")
                .fetchSemanticsNode()
                .boundsInRoot
                .center
        assertTrue(moved.y > origin.y && moved.x > origin.x)
        val alternate = switch.fetchSemanticsNode().boundsInRoot
        assertTrue(alternate.center.x > moved.x)
        enterSwitch(moved)
        release()
        stop.assertHasClickAction()
        discard.performTouchInput { click() }
        compose.onNodeWithTag("chat_composer_field").assertTextEquals("Keep this")
        compose.runOnIdle { assertEquals(listOf("dictate", "switch to voice", "discard"), events) }
    }

    @Test
    fun backtrackingDisarmsAndSimpleReleaseStopsOnlyTheHeldMode() {
        mountHold(VoiceInputMode.DICTATION)
        val center = hold()
        enterSwitch(center)
        touch.performTouchInput { moveTo(center) }
        switch.assertIsNotSelected()
        release()
        compose.runOnIdle { assertEquals(listOf("dictate", "finish"), events) }
    }

    @Test
    fun aSwipeBeforeTheHoldDoesNotBecomeATapOrStartEitherCapture() {
        mountHold(VoiceInputMode.MESSAGE)
        mic.performTouchInput {
            down(center)
            moveBy(Offset(-80.dp.toPx(), -80.dp.toPx()))
            up()
        }
        compose.runOnIdle { assertTrue(events.isEmpty()) }
    }

    @Test
    fun anOvershootDoesNotSwitchLockOrDiscard() {
        mountHold(VoiceInputMode.MESSAGE)
        val origin = hold()
        enterSwitch(origin)
        val target = switch.fetchSemanticsNode().boundsInRoot.center
        touch.performTouchInput { moveTo(target + (target - origin) / 2f) }
        release()
        compose.runOnIdle { assertEquals(listOf("record", "stage"), events) }
    }

    @Test
    fun overshootingTheLockWithoutAnInPadSampleDoesNotLock() {
        mountHold(VoiceInputMode.MESSAGE)
        hold()
        val pad = lock.fetchSemanticsNode().boundsInRoot
        touch.performTouchInput { moveTo(Offset(pad.center.x, pad.top - 4.dp.toPx())) }
        lock.assertIsNotSelected()
        release()
        compose.runOnIdle { assertEquals(listOf("record", "stage"), events) }
    }

    @Test
    @OptIn(ExperimentalTestApi::class)
    fun batchedMoveLocksOnARealInPadSampleEvenWhenTheLastPositionIsPastIt() {
        mountHold(VoiceInputMode.MESSAGE)
        hold()
        val pad = lock.fetchSemanticsNode().boundsInRoot
        touch.performTouchInput {
            updatePointerTo(0, Offset(pad.center.x, pad.top - 4.dp.toPx()))
            moveWithHistory(listOf(-8L), listOf(pad.center), delayMillis = 16)
        }
        stop.assertHasClickAction()
        compose.runOnIdle { assertEquals(listOf("record", "lock"), events) }
        release()
        compose.runOnIdle { assertEquals(listOf("record", "lock"), events) }
    }

    @Test
    fun liftingOverALockMovedUnderTheFingerByImeDismissalDoesNotLock() {
        mountHold(VoiceInputMode.DICTATION)
        val origin = hold()
        val pad = lock.fetchSemanticsNode().boundsInRoot.center
        compose.runOnIdle { bottomInset -= with(compose.density) { (origin.y - pad.y).toDp() } }
        assertTrue((lock.fetchSemanticsNode().boundsInRoot.center - origin).getDistance() <= 1f)
        release()
        compose.runOnIdle { assertEquals(listOf("dictate", "finish"), events) }
    }

    @Test
    fun voiceWithoutAModelIgnoresTapsLocksOnEntryAndDiscardsOnRelease() {
        mountHold(VoiceInputMode.DICTATION, model = false)
        mic.performTouchInput { click() }
        compose.runOnIdle { assertTrue(events.isEmpty()) }
        val origin = hold()
        switch.assertDoesNotExist()
        val upper =
            lock
                .assertIsDisplayed()
                .assertWidthIsEqualTo(48.dp)
                .fetchSemanticsNode()
                .boundsInRoot
                .center
        val trash =
            discard
                .assertIsDisplayed()
                .assertWidthIsEqualTo(48.dp)
                .fetchSemanticsNode()
                .boundsInRoot
                .center
        assertEquals(origin.x, upper.x, 1f)
        assertTrue(upper.y < origin.y)
        assertEquals(origin.y, trash.y, 1f)
        assertTrue(trash.x < origin.x)
        touch.performTouchInput { moveTo(Offset(origin.x - (origin.y - upper.y), upper.y)) }
        lock.assertIsNotSelected()
        discard.assertIsNotSelected()
        release()
        compose.runOnIdle { assertEquals(listOf("record", "stage"), events) }
        val grip = hold()
        touch.performTouchInput { moveTo(trash) }
        discard.assertIsSelected()
        touch.performTouchInput { moveTo(grip) }
        discard.assertIsNotSelected()
        touch.performTouchInput { moveTo(trash) }
        discard.assertIsSelected()
        compose.runOnIdle { assertEquals("record", events.last()) }
        release()
        hold()
        touch.performTouchInput { moveTo(upper) }
        lock.assertIsSelected()
        stop.assertHasClickAction()
        compose.runOnIdle { assertEquals("lock", events.last()) }
        release()
        switch.assertDoesNotExist()
        stop.performTouchInput { click() }
        compose.runOnIdle {
            assertEquals(listOf("record", "stage", "record", "discard", "record", "lock", "stage"), events)
            enabled = false
        }
        mic.assertIsNotEnabled().performTouchInput { click() }
        compose.runOnIdle { assertEquals("stage", events.last()) }
    }

    @Test
    fun recordingPinsAllCentersOnLockWithoutDictation() {
        assertPinnedRecording(model = false)
    }

    @Test
    @Config(qualifiers = "en-w260dp-h250dp")
    fun narrowRtlRecordingPinsAllCentersOnLockWithDictation() {
        assertPinnedRecording(model = true)
    }

    private fun assertPinnedRecording(model: Boolean) {
        val draft = if (model) "Keep this" else ""
        mountHold(VoiceInputMode.MESSAGE, model = model, rtl = model, draft = draft)
        hold()
        val grip = compose.onNodeWithTag("composer_voice_grip").fetchSemanticsNode().boundsInRoot
        val upper = lock.fetchSemanticsNode().boundsInRoot
        val trash = discard.fetchSemanticsNode().boundsInRoot
        val alternate = if (model) switch.fetchSemanticsNode().boundsInRoot else null
        if (!model) switch.assertDoesNotExist()
        lock.assertContentDescriptionEquals("Swipe up").assertIsNotSelected().assertHasNoClickAction()
        compose.onNodeWithTag("composer_voice_elapsed").assertTextEquals("00:08")
        val edge = compose.onNodeWithTag("composer_voice_edge").fetchSemanticsNode().boundsInRoot
        touch.performTouchInput { moveTo(upper.center) }
        compose.runOnIdle { assertEquals(listOf("record", "lock"), events) }
        lock.assertContentDescriptionEquals("Recording locked").assertIsSelected().assertHasNoClickAction()
        stop.assertHasClickAction().assertContentDescriptionEquals("Stop and review recording")
        discard.assertHasClickAction()
        compose.onNodeWithTag("composer_voice_elapsed").assertTextEquals("00:09")
        assertEquals(upper, lock.fetchSemanticsNode().boundsInRoot)
        assertEquals(trash, discard.fetchSemanticsNode().boundsInRoot)
        assertEquals(grip, stop.fetchSemanticsNode().boundsInRoot)
        assertEquals(edge, compose.onNodeWithTag("composer_voice_edge").fetchSemanticsNode().boundsInRoot)
        if (model) {
            switch.assertHasClickAction()
            assertEquals(alternate, switch.fetchSemanticsNode().boundsInRoot)
        } else {
            switch.assertDoesNotExist()
        }
        release()
        touch.performTouchInput { click(upper.center) }
        compose.runOnIdle { assertEquals(listOf("record", "lock"), events) }
        touch.performTouchInput { click(grip.center) }
        compose
            .onNodeWithTag("chat_composer_field")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString(draft)))
        compose.runOnIdle { assertEquals(listOf("record", "lock", "stage"), events) }
    }

    @Test
    fun dictationOnlySupportsSimpleReleaseDiscardAndLockWithoutOfferingVoice() {
        mountHold(VoiceInputMode.MESSAGE, voice = false)
        hold()
        switch.assertDoesNotExist()
        release()
        for (target in listOf(discard, lock)) {
            hold()
            val center =
                target
                    .assertIsDisplayed()
                    .fetchSemanticsNode()
                    .boundsInRoot
                    .center
            touch.performTouchInput { moveTo(center) }
            target.assertIsSelected()
            release()
        }
        dictateStop.assertHasClickAction()
        switch.assertDoesNotExist()
        compose.onNodeWithTag("composer_dictation_stop").performClick()
        compose.runOnIdle {
            assertEquals(
                listOf("dictate", "finish", "dictate", "cancel", "dictate", "finish"),
                events,
            )
        }
    }

    @Test
    fun disposingWithTheOtherModeArmedCancelsInsteadOfSwitching() {
        mountHold(VoiceInputMode.MESSAGE)
        enterSwitch(hold())
        compose.runOnIdle { mounted = false }
        compose.runOnIdle { assertEquals(listOf("record", "discard"), events) }
        touch.performTouchInput { cancel() }
    }

    @Test
    fun heldControlsUseTheMicTouchAreaAndPaintedCircleAcrossStyles() {
        mountHold(VoiceInputMode.DICTATION)
        for (choice in ComposerStyle.entries) {
            compose.runOnIdle { style = choice }
            val idle =
                mic
                    .assertWidthIsEqualTo(48.dp)
                    .assertHeightIsEqualTo(48.dp)
                    .fetchSemanticsNode()
                    .boundsInRoot
            val center = hold()
            val grip = compose.onNodeWithTag("composer_voice_grip")
            for (control in listOf(discard, switch, lock, grip)) {
                control.assertWidthIsEqualTo(48.dp).assertHeightIsEqualTo(48.dp)
            }
            val bitmap = touch.captureToImage().asAndroidBitmap()
            val x = center.x.toInt()
            val y = center.y.toInt()
            val edge = (idle.width * 23 / 48).toInt()
            val face = bitmap.getPixel(x - (idle.width * 17 / 48).toInt(), y)
            assertEquals(choice == ComposerStyle.LARGE, bitmap.getPixel(x - edge, y) == face)
            assertTrue(bitmap.getPixel(x - edge, y - edge) != face)
            for (control in listOf(discard, switch, lock)) {
                val bounds = control.fetchSemanticsNode().boundsInRoot
                touch.performTouchInput { moveTo(bounds.topLeft + Offset(2.dp.toPx(), 2.dp.toPx())) }
                control.assertIsNotSelected()
                touch.performTouchInput { moveTo(bounds.center) }
                control.assertIsSelected().assertWidthIsEqualTo(48.dp)
            }
            touch.performTouchInput { moveTo(center) }
            release()
            dictateStop.performSemanticsAction(SemanticsActions.OnClick)
        }
        compose.runOnIdle { assertEquals(ComposerStyle.entries.size, events.count { it == "finish" }) }
    }

    @Test
    fun liveDictationFreezesTheNativeDraftWhileThePreviewScrollsAndBlocksDraftActions() {
        val original = TextFieldValue("Keep \u0002\u0002this suffix", TextRange(7, 11))
        val preview = mutableStateOf<TextFieldValue?>(null)
        val listening = mutableStateOf(false)
        val finishing = mutableStateOf(false)
        val draftActions = mutableListOf<String>()
        val edits = mutableListOf<TextFieldValue>()
        var textTop = Float.NaN
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                Composer(
                    value = original,
                    onValueChange = { edits += it },
                    onSend = { draftActions += "send" },
                    onSchedule = { draftActions += "schedule" },
                    onUploadDraft = { draftActions += "upload" },
                    onFieldTextPositioned = { textTop = it.y },
                    enabled = true,
                    ircFormattingEnabled = true,
                    dictation =
                        ComposerDictationActions(
                            onStart = {
                                listening.value = true
                                true
                            },
                            onStop = {
                                listening.value = false
                                finishing.value = true
                            },
                            onCancel = {
                                listening.value = false
                                finishing.value = false
                                preview.value = null
                            },
                            listening = listening.value,
                            finishing = finishing.value,
                            preview = preview.value,
                        ),
                )
            }
        }

        val field = compose.onNodeWithTag("chat_composer_field")
        val send = compose.onNodeWithTag("chat_composer_send")
        val tools = compose.onNodeWithTag("chat_composer_tools")
        val upload = compose.onNodeWithTag("chat_composer_upload_draft")
        val stop = compose.onNodeWithTag("composer_dictation_stop")
        val cancel = discard
        val readOnly = SemanticsMatcher.keyNotDefined(SemanticsActions.SetText)
        field.assert(!readOnly)
        tools.performClick()
        upload.assertExists()

        compose.onNodeWithTag("chat_composer_voice").performSemanticsAction(SemanticsActions.OnClick)
        listeningHint.assertIsDisplayed().assertTextEquals("Keep Listening… suffix")
        compose.runOnIdle { preview.value = TextFieldValue("Keep new suffix", TextRange(8)) }
        val projection = compose.onNodeWithTag("composer_dictation_preview")
        listeningHint.assertDoesNotExist()
        projection.assertIsDisplayed().assertTextEquals("Keep new suffix").assert(readOnly)
        field.assert(readOnly).assert(SemanticsMatcher.keyNotDefined(SemanticsActions.SetSelection))
        send.assertDoesNotExist()
        tools.assertDoesNotExist()
        upload.assertDoesNotExist()
        val longTranscript = "Keep " + "more dictated words\n".repeat(12) + " suffix"
        val shortTextTop = compose.runOnIdle { textTop }
        compose.runOnIdle {
            assertEquals(emptyList<String>(), draftActions)
            assertEquals(emptyList<TextFieldValue>(), edits)
            preview.value = TextFieldValue(longTranscript, TextRange(longTranscript.indexOf(" suffix")))
        }
        projection.assertTextEquals(longTranscript)
        compose.runOnIdle { assertTrue("Dictation should scroll to the projected caret", textTop < shortTextTop) }
        stop.assertIsEnabled().performClick()
        listeningHint.assertDoesNotExist()
        projection.assertTextEquals(longTranscript).assert(readOnly)
        stop.assertIsNotEnabled().assertHasNoClickAction()
        cancel.assertIsEnabled().performClick()

        projection.assertDoesNotExist()
        field.assertTextEquals("Keep this suffix").assert(!readOnly)
        compose.runOnIdle { assertEquals(emptyList<TextFieldValue>(), edits) }
        field.performTextReplacement("Still editable")
        compose.runOnIdle { assertEquals("Still editable", edits.last().text) }
    }

    @Test
    fun imeSeesTheSameDraftAndSelectionUntilAnAcceptedStop() {
        var recording by mutableStateOf<VoiceRecordingUi?>(null)
        var listening by mutableStateOf(false)
        var finishing by mutableStateOf(false)
        var hasRecognizedWords by mutableStateOf(false)
        var draft by mutableStateOf(TextFieldValue("Keep this", TextRange(9)))
        val edits = mutableListOf<TextFieldValue>()
        lateinit var connection: InputConnection
        var sessions = 0
        var closes = 0
        val interceptor =
            object : PlatformTextInputInterceptor {
                override suspend fun interceptStartInputMethod(
                    request: PlatformTextInputMethodRequest,
                    nextHandler: PlatformTextInputSession,
                ): Nothing {
                    sessions++
                    connection = request.createInputConnection(EditorInfo())
                    try {
                        nextHandler.startInputMethod(request)
                    } finally {
                        closes++
                    }
                }
            }
        compose.setContent {
            InterceptPlatformTextInput(interceptor) {
                MotdTheme(dynamicColor = false) {
                    Composer(
                        modifier = Modifier.fillMaxSize().wrapContentHeight(Alignment.Bottom),
                        value = draft,
                        onValueChange = {
                            edits += it
                            draft = it
                        },
                        onSend = { events += "send" },
                        onSchedule = { events += "schedule" },
                        enabled = true,
                        voiceEnabled = true,
                        voiceInputMode = VoiceInputMode.DICTATION,
                        voiceRecording = recording,
                        onVoiceAccessibilityStart = { recording = VoiceRecordingUi(elapsedMs = 0, locked = true) },
                        onVoiceHoldCancel = { recording = null },
                        onImageContent = { _, _ ->
                            events += "attachment"
                            true
                        },
                        dictation =
                            ComposerDictationActions(
                                onStart = {
                                    listening = true
                                    true
                                },
                                onStop = {
                                    listening = false
                                    finishing = true
                                },
                                onCancel = {
                                    listening = false
                                    finishing = false
                                },
                                listening = listening,
                                finishing = finishing,
                                preview = if (hasRecognizedWords) TextFieldValue("Keep speech suffix", TextRange(11)) else null,
                                provisionalText = if (hasRecognizedWords) "speech" else "",
                            ),
                    )
                }
            }
        }
        val field = compose.onNodeWithTag("chat_composer_field")
        val identity = field.fetchSemanticsNode().id
        field.performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        field.assertIsFocused()
        // Seed an actual undo entry before freezing, not just an initial programmatic value.
        compose.runOnIdle {
            connection.commitText(" suffix", 1)
            connection.setSelection(5, 9)
        }
        field.assertTextEquals("Keep this suffix")
        compose.runOnIdle {
            assertEquals(TextRange(5, 9), draft.selection)
            edits.clear()
        }

        val voiceAction = mic.fetchSemanticsNode().config[SemanticsActions.CustomActions].single()
        compose.runOnIdle { assertTrue(voiceAction.action()) }
        listeningHint.assertDoesNotExist()
        stop.assertHasClickAction()
        compose.onNodeWithTag("chat_composer_send").assertDoesNotExist()
        compose.runOnIdle {
            connection.commitText("typed", 1)
            connection.setSelection(0, 0)
            connection.performEditorAction(EditorInfo.IME_ACTION_SEND)
            assertEquals("Keep ", connection.getTextBeforeCursor(100, 0).toString())
            assertEquals("this", connection.getSelectedText(0).toString())
            assertEquals(" suffix", connection.getTextAfterCursor(100, 0).toString())
            assertEquals(1, sessions)
            assertEquals(0, closes)
        }
        discard.performTouchInput { click() }
        listeningHint.assertDoesNotExist()
        field.assertIsFocused().assertTextEquals("Keep this suffix")
        assertEquals(identity, field.fetchSemanticsNode().id)

        fun assertFrozen() {
            listeningHint.assertDoesNotExist()
            compose.onNodeWithTag("composer_dictation_preview").assertTextEquals("Keep speech suffix")
            field.assertIsFocused()
            assertEquals(identity, field.fetchSemanticsNode().id)
            field.performTouchInput { click(topLeft) }
            field.performKeyInput {
                keyDown(Key.CtrlLeft)
                keyDown(Key.Z)
                keyUp(Key.Z)
                keyUp(Key.CtrlLeft)
            }
            compose.runOnIdle {
                connection.commitText("typed", 1)
                connection.setComposingText("composing", 1)
                connection.deleteSurroundingText(2, 1)
                connection.setSelection(0, 0)
                connection.performContextMenuAction(android.R.id.selectAll)
                connection.performEditorAction(EditorInfo.IME_ACTION_SEND)
                assertEquals("Keep ", connection.getTextBeforeCursor(100, 0).toString())
                assertEquals("this", connection.getSelectedText(0).toString())
                assertEquals(" suffix", connection.getTextAfterCursor(100, 0).toString())
                assertEquals(1, sessions)
                assertEquals(0, closes)
            }
        }
        mic.performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(1_000)
        compose.onNodeWithTag("composer_voice_hold").assertExists()
        listeningHint.assertTextEquals("Keep Listening… suffix")
        compose.runOnIdle { hasRecognizedWords = true }
        val upper = lock.fetchSemanticsNode().boundsInRoot.center
        val gripNode = compose.onNodeWithTag("composer_voice_grip")
        val grip = gripNode.fetchSemanticsNode().boundsInRoot.center
        gripNode.performTouchInput { moveBy(upper - grip) }
        lock.assertIsSelected()
        compose.runOnIdle {
            assertEquals("this", connection.getSelectedText(0).toString())
            assertEquals(1, sessions)
            assertEquals(0, closes)
        }
        lock.performTouchInput { up() }
        assertFrozen()
        discard.performClick()
        field.assertIsFocused().assertTextEquals("Keep this suffix")
        mic.performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithTag("composer_dictation_stop").performClick()
        assertFrozen()
        compose.runOnIdle {
            finishing = false
            draft = TextFieldValue("Keep final suffix", TextRange(10))
        }
        field.assertIsFocused().assertTextEquals("Keep final suffix")
        compose.runOnIdle {
            assertEquals("Keep final", connection.getTextBeforeCursor(100, 0).toString())
            assertEquals(1, sessions)
            assertEquals(0, closes)
            assertTrue(events.isEmpty())
            assertTrue(edits.isEmpty())
        }
    }
}
