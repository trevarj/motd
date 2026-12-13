package io.github.trevarj.motd

import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.PlatformTextInputInterceptor
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.platform.PlatformTextInputSession
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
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
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.trevarj.motd.audio.VoiceInputMode
import io.github.trevarj.motd.data.prefs.ComposerStyle
import io.github.trevarj.motd.ui.components.Composer
import io.github.trevarj.motd.ui.components.ComposerDictationActions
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
@Config(qualifiers = "en-w360dp-h800dp")
class ComposerDictationUiTest {
    @get:Rule(order = 1)
    val uiDispatcher = UiDispatcherResetRule()

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun oneMicTapsTheRememberedModeOffersAnAccessibleAlternativeAndKeepsDictationNextToSend() {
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
                    dictation = if (ready.value) ComposerDictationActions({ starts++ }, {}, {}, false, false) else null,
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
            mic.assertContentDescriptionEquals("Record voice message").performTouchInput { click() }
            alternate("Dictate")
            compose.runOnIdle { mode = VoiceInputMode.DICTATION }
            mic.assertContentDescriptionEquals("Dictate").performTouchInput { click() }
            alternate("Record voice message")

            compose.runOnIdle {
                mode = VoiceInputMode.MESSAGE
                draft.value = TextFieldValue("Existing draft")
            }
            compose.onAllNodesWithTag("chat_composer_voice").assertCountEquals(1)
            mic.assertContentDescriptionEquals("Dictate").assert(noAlternate).performClick()
            compose.onNodeWithTag("chat_composer_send").assertIsDisplayed().performClick()
        }
        compose.runOnIdle {
            assertEquals(3 * ComposerStyle.entries.size, starts)
            assertEquals(2 * ComposerStyle.entries.size, voiceStarts)
            assertEquals(ComposerStyle.entries.size, sends)
        }
    }

    private val events = mutableListOf<String>()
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

    private fun mountHold(
        mode: VoiceInputMode,
        model: Boolean = true,
        voice: Boolean = true,
        rtl: Boolean = false,
        draft: String = "",
    ) {
        var recording by mutableStateOf(false)
        var listening by mutableStateOf(false)
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                    Box(Modifier.fillMaxSize().testTag("touch_host"), contentAlignment = Alignment.BottomCenter) {
                        if (mounted) {
                            Composer(
                                modifier = Modifier.padding(bottom = bottomInset, end = sideInset),
                                value = TextFieldValue(draft),
                                composerStyle = style,
                                onValueChange = { events += "edit" },
                                onSend = { events += "send" },
                                enabled = enabled,
                                voiceInputMode = mode,
                                voiceEnabled = voice && !listening,
                                voiceRecording = recording,
                                onVoiceGestureHeldChange = { events += if (it) "held" else "released" },
                                onVoiceHoldStart = {
                                    recording = true
                                    events += "record"
                                },
                                onVoiceHoldStop = {
                                    recording = false
                                    events += "stage"
                                },
                                onVoiceHoldCancel = {
                                    recording = false
                                    events += "discard"
                                },
                                onVoiceLock = { events += "lock" },
                                onVoiceAccessibilityStart = { events += "tap" },
                                dictation =
                                    if (model) {
                                        ComposerDictationActions(
                                            onStart = {
                                                recording = false
                                                listening = true
                                                events += "dictate"
                                            },
                                            onStop = {
                                                listening = false
                                                events += "finish"
                                            },
                                            onCancel = {
                                                listening = false
                                                events += "cancel"
                                            },
                                            listening = listening,
                                            finishing = false,
                                            preview = if (listening) TextFieldValue("$draft provisional") else null,
                                            onSwitchToVoice =
                                                if (listening && voice) {
                                                    {
                                                        listening = false
                                                        recording = true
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
        compose.onNodeWithTag("composer_dictation_status").assertDoesNotExist()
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
        compose.runOnIdle { assertEquals(listOf("held", "record"), events) }
        release()
        compose.runOnIdle { assertEquals(listOf("held", "record", "released", "discard"), events) }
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
        compose.runOnIdle { assertEquals(listOf("held", "record", "released", "stage"), events) }
    }

    @Test
    fun lockArmsAboveTheGripAndCanBeLeftBeforeRelease() {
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
        touch.performTouchInput { moveTo(upper) }
        lock.assertIsSelected()
        touch.performTouchInput { moveTo(origin) }
        lock.assertIsNotSelected()
        touch.performTouchInput { moveTo(upper) }
        lock.assertIsSelected()
        compose.runOnIdle { assertEquals(listOf("held", "record"), events) }
        release()
        compose.runOnIdle { assertEquals(listOf("held", "record", "released", "lock"), events) }
    }

    @Test
    @Config(qualifiers = "en-w260dp-h700dp")
    fun narrowRtlComposerKeepsFullSizePadsAndCancelsDictationOnlyOnTrashRelease() {
        mountHold(VoiceInputMode.DICTATION, rtl = true, draft = "Keep this")
        val origin = hold()
        val trash = discard.assertWidthIsEqualTo(48.dp).fetchSemanticsNode().boundsInRoot
        val alternate = switch.assertWidthIsEqualTo(48.dp).fetchSemanticsNode().boundsInRoot
        val upper = lock.assertWidthIsEqualTo(48.dp).fetchSemanticsNode().boundsInRoot
        assertTrue(trash.center.x > alternate.center.x && alternate.left > upper.right)
        assertEquals(origin.y, trash.center.y, 1f)
        touch.performTouchInput { moveTo(trash.center) }
        discard.assertIsSelected()
        compose.runOnIdle { assertEquals(listOf("held", "dictate"), events) }
        release()
        compose.onNodeWithTag("chat_composer_field").assertTextEquals("Keep this")
        compose.runOnIdle { assertEquals(listOf("held", "dictate", "released", "cancel"), events) }
    }

    @Test
    fun releaseOnTheOtherMicStartsHandsFreeDictationWithoutStagingVoice() {
        mountHold(VoiceInputMode.MESSAGE)
        enterSwitch(hold())
        compose.runOnIdle { assertEquals(listOf("held", "record"), events) }
        release()
        compose.onNodeWithTag("composer_dictation_status").assertIsDisplayed()
        compose.runOnIdle { assertEquals(listOf("held", "record", "released", "dictate"), events) }
        compose.onNodeWithTag("composer_dictation_switch_voice").performClick()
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
        compose.onNodeWithTag("chat_composer_field").assertTextEquals("Keep this")
        compose.runOnIdle { assertEquals(listOf("held", "dictate", "released", "switch to voice"), events) }
    }

    @Test
    fun backtrackingDisarmsAndSimpleReleaseStopsOnlyTheHeldMode() {
        mountHold(VoiceInputMode.DICTATION)
        val center = hold()
        enterSwitch(center)
        touch.performTouchInput { moveTo(center) }
        switch.assertIsNotSelected()
        release()
        compose.runOnIdle { assertEquals(listOf("held", "dictate", "released", "finish"), events) }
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
        compose.runOnIdle { assertEquals(listOf("held", "record", "released", "stage"), events) }
    }

    @Test
    fun voiceWithoutAModelKeepsTheTapGuardAndBothAxisGestures() {
        mountHold(VoiceInputMode.DICTATION, model = false)
        mic.performTouchInput { click() }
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
            compose.onNodeWithTag("composer_voice_hold").assertDoesNotExist()
            touch.performTouchInput { up() }
        }
        mic.performTouchInput { click() }
        compose.runOnIdle {
            assertEquals(
                listOf("held", "record", "released", "stage", "held", "record", "released", "discard", "held", "record", "released", "lock", "stage"),
                events,
            )
            enabled = false
        }
        mic.assertIsNotEnabled().performTouchInput { click() }
        compose.runOnIdle { assertEquals("stage", events.last()) }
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
        compose.onNodeWithTag("composer_dictation_status").assertIsDisplayed()
        compose.onNodeWithTag("composer_dictation_switch_voice").assertDoesNotExist()
        compose.onNodeWithTag("composer_dictation_stop").performClick()
        compose.runOnIdle {
            assertEquals(
                listOf("held", "dictate", "released", "finish", "held", "dictate", "released", "cancel", "held", "dictate", "released", "finish"),
                events,
            )
        }
    }

    @Test
    fun disposingWithTheOtherModeArmedCancelsInsteadOfSwitching() {
        mountHold(VoiceInputMode.MESSAGE)
        enterSwitch(hold())
        compose.runOnIdle { mounted = false }
        compose.runOnIdle { assertEquals(listOf("held", "record", "released", "discard"), events) }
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
                touch.performTouchInput { moveTo(bounds.center) }
                control.assertIsSelected().assertWidthIsEqualTo(48.dp)
                touch.performTouchInput { moveTo(bounds.topLeft + Offset(2.dp.toPx(), 2.dp.toPx())) }
                control.assertIsNotSelected()
            }
            touch.performTouchInput { moveTo(center) }
            release()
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
                            onStart = { listening.value = true },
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
        val cancel = compose.onNodeWithTag("composer_dictation_cancel")
        val readOnly = SemanticsMatcher.keyNotDefined(SemanticsActions.SetText)
        field.assert(!readOnly)
        tools.performClick()
        upload.assertExists()

        compose.onNodeWithTag("chat_composer_voice").performClick()
        compose.onNodeWithText("Listening…").assertIsDisplayed()
        compose.runOnIdle { preview.value = TextFieldValue("Keep new suffix", TextRange(8)) }
        val projection = compose.onNodeWithTag("composer_dictation_preview")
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
        compose.onNodeWithText("Finishing dictation…").assertIsDisplayed()
        projection.assertTextEquals(longTranscript).assert(readOnly)
        stop.assertIsNotEnabled()
        cancel.assertIsEnabled().performClick()

        projection.assertDoesNotExist()
        field.assertTextEquals("Keep this suffix").assert(!readOnly)
        compose.runOnIdle { assertEquals(emptyList<TextFieldValue>(), edits) }
        field.performTextReplacement("Still editable")
        compose.runOnIdle { assertEquals("Still editable", edits.last().text) }
    }

    @Test
    fun imeSeesTheSameDraftAndSelectionUntilAnAcceptedStop() {
        var listening by mutableStateOf(false)
        var finishing by mutableStateOf(false)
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
                        value = draft,
                        onValueChange = {
                            edits += it
                            draft = it
                        },
                        onSend = { events += "send" },
                        enabled = true,
                        onImageContent = { _, _ ->
                            events += "attachment"
                            true
                        },
                        dictation =
                            ComposerDictationActions(
                                onStart = { listening = true },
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
                                preview = TextFieldValue("Keep speech suffix", TextRange(11)),
                                provisionalText = "speech",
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

        fun assertFrozen() {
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
        mic.performClick()
        assertFrozen()
        compose.onNodeWithTag("composer_dictation_cancel").performClick()
        field.assertIsFocused().assertTextEquals("Keep this suffix")
        mic.performClick()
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
