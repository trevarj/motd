package io.github.trevarj.motd.ui.chat

import android.Manifest
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDecoration
import io.github.trevarj.motd.R
import io.github.trevarj.motd.UiDispatcherResetRule
import io.github.trevarj.motd.audio.VoiceInputMode
import io.github.trevarj.motd.ui.components.Composer
import io.github.trevarj.motd.ui.theme.MotdTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp")
class ComposerDictationUiTest {
    @get:Rule(order = 1)
    val uiDispatcher = UiDispatcherResetRule()

    @get:Rule
    val compose: ComposeContentTestRule = createComposeRule()

    @Test
    fun voiceSwitchKeepsCaptureUntilReleaseAndCannotStartAfterCancelOrBackground() {
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.RECORD_AUDIO)
        val available = MutableStateFlow(true)
        val state = MutableStateFlow<DictationState>(DictationState.Idle)
        val foreground = mutableStateOf(true)
        val recording = mutableStateOf<VoiceRecordingUi?>(null)
        val draft = TextFieldValue("Keep this draft")
        var released = CompletableDeferred<Unit>()
        var starts = 0
        var accepted = false
        compose.setContent {
            MotdTheme {
                val scope = rememberCoroutineScope()
                val projection =
                    rememberDictationProjection(
                        bufferId = 1L,
                        dictation =
                            ChatDictationUi(
                                available = available,
                                foreground = foreground.value,
                                state = state,
                                start = { state.value = DictationState.Listening("", "discard me") },
                                stop = { error("Switch finished dictation") },
                                cancel = { state.value = DictationState.Idle },
                                consumeResult = {},
                            ),
                        value = draft,
                        eligible = true,
                        snackbar = remember { SnackbarHostState() },
                        onSwitchToVoiceRecording = {
                            val capture =
                                scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                    withContext(NonCancellable) { released.await() }
                                }
                            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                releaseDictationForVoice(state, capture) {
                                    assertTrue(capture.isCompleted)
                                    starts++
                                    if (accepted) recording.value = VoiceRecordingUi(0, locked = true)
                                }
                            }
                        },
                        onCommit = { error("Switch committed dictation") },
                    )
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                    Composer(
                        value = draft,
                        onValueChange = { error("Switch edited the draft") },
                        onSend = { error("Switch sent the draft") },
                        enabled = true,
                        voiceEnabled = true,
                        voiceInputMode = VoiceInputMode.DICTATION,
                        voiceRecording = recording.value,
                        showEmojiTool = false,
                        showFormattingTools = false,
                        dictation = projection.actions,
                    )
                }
            }
        }
        val field = compose.onNodeWithTag("chat_composer_field")
        val send = compose.onNodeWithTag("chat_composer_send")
        val panel = compose.onNodeWithTag("voice_recording_panel")
        val lock = compose.onNodeWithTag("composer_voice_lock")
        val alternate = compose.onNodeWithTag("composer_voice_switch")

        fun switch() {
            released = CompletableDeferred()
            compose.onNodeWithTag("chat_composer_voice").performSemanticsAction(SemanticsActions.OnClick)
            val stop = compose.onNodeWithTag("composer_dictation_stop")
            val grip = stop.fetchSemanticsNode().boundsInRoot
            val raisedLock = lock.fetchSemanticsNode().boundsInRoot
            val raisedSwitch = alternate.fetchSemanticsNode().boundsInRoot
            alternate.performClick()
            compose.mainClock.advanceTimeBy(320)
            assertEquals(grip, stop.assertIsNotEnabled().fetchSemanticsNode().boundsInRoot)
            lock.assertIsDisplayed().assertIsNotEnabled().assertHasNoClickAction()
            alternate.assertIsDisplayed().assertIsNotEnabled().assertHasNoClickAction()
            assertEquals(raisedLock, lock.fetchSemanticsNode().boundsInRoot)
            assertEquals(raisedSwitch, alternate.fetchSemanticsNode().boundsInRoot)
            compose.onNodeWithTag("composer_dictation_listening_hint").assertDoesNotExist()
            compose.onNodeWithTag("composer_dictation_preview").assertDoesNotExist()
            send.assertDoesNotExist()
            panel.assertDoesNotExist()
            compose.runOnIdle { assertTrue(state.value is DictationState.Releasing) }
        }

        fun release() {
            compose.runOnIdle { released.complete(Unit) }
            compose.waitForIdle()
        }

        try {
            switch()
            compose.onNodeWithTag("composer_voice_discard").performClick()
            release()
            field.assertTextEquals(draft.text)
            assertEquals(0, starts)
            switch()
            compose.runOnIdle { foreground.value = false }
            send.assertExists()
            release()
            assertEquals(0, starts)
            compose.runOnIdle { foreground.value = true }
            switch()
            release()
            assertEquals(1, starts)
            field.assertTextEquals(draft.text)
            panel.assertDoesNotExist()
            accepted = true
            switch()
            compose.mainClock.autoAdvance = false
            release()
            compose.runOnIdle { Snapshot.sendApplyNotifications() }
            compose.mainClock.advanceTimeBy(48)
            panel.assertIsDisplayed()
            send.assertDoesNotExist()
            val first = alternate.assertIsDisplayed().captureToImage().asAndroidBitmap()
            val raised = lock.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            compose.mainClock.advanceTimeBy(240)
            assertTrue(first.sameAs(alternate.captureToImage().asAndroidBitmap()))
            assertEquals(raised, lock.fetchSemanticsNode().boundsInRoot)
            assertEquals(2, starts)
        } finally {
            released.complete(Unit)
        }
    }

    @Test
    fun partialWordsAreVisibleButOnlyFinishedTextChangesTheDraft() {
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.RECORD_AUDIO)
        val available = MutableStateFlow(true)
        val state = MutableStateFlow<DictationState>(DictationState.Idle)
        val original = TextFieldValue("\u0002before\u0002oldafter", TextRange(11, 8))
        val draft = mutableStateOf(original)
        val commits = mutableListOf<String>()
        var sends = 0
        var switches = 0
        var acceptsStart = false
        var stops = 0
        var textOrigin = Offset.Unspecified
        var editorOrigin = Offset.Unspecified
        val listening = RuntimeEnvironment.getApplication().getString(R.string.composer_dictation_listening)
        val dictation =
            ChatDictationUi(
                available = available,
                foreground = true,
                state = state,
                start = { if (acceptsStart) state.value = DictationState.Listening("", "") },
                stop = {
                    stops++
                    state.value = DictationState.Finishing("new ways")
                },
                cancel = { state.value = DictationState.Idle },
                consumeResult = { state.value = DictationState.Idle },
            )
        compose.setContent {
            MotdTheme {
                val projection =
                    rememberDictationProjection(
                        bufferId = 1L,
                        dictation = dictation,
                        value = draft.value,
                        eligible = true,
                        snackbar = remember { SnackbarHostState() },
                        onSwitchToVoiceRecording = {
                            assertTrue(state.value is DictationState.Listening)
                            state.value = DictationState.Idle
                            switches++
                        },
                        onCommit = {
                            commits += it.text
                            draft.value = it
                        },
                    )
                Composer(
                    value = draft.value,
                    onValueChange = { if (!projection.active) draft.value = it },
                    onSend = { sends++ },
                    enabled = true,
                    ircFormattingEnabled = true,
                    onFieldTextPositioned = { textOrigin = it },
                    onFieldPositioned = { editorOrigin = it.topLeft },
                    dictation = projection.actions,
                )
            }
        }
        val dictate = compose.onNodeWithTag("chat_composer_voice")
        val field = compose.onNodeWithTag("chat_composer_field")
        val preview = compose.onNodeWithTag("composer_dictation_preview")
        val hint = compose.onNodeWithTag("composer_dictation_listening_hint")
        val discard = compose.onNodeWithTag("composer_voice_discard")

        fun assertProvisional(expected: String?) {
            val layouts = mutableListOf<TextLayoutResult>()
            preview.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val text = layouts.single().layoutInput.text
            assertTrue(text.spanStyles.any { it.item.fontWeight == FontWeight.Bold && text.text.substring(it.start, it.end) == "before" })
            val provisional = text.spanStyles.filter { it.item.brush is ShaderBrush || it.item.textDecoration == TextDecoration.Underline }
            assertEquals(listOfNotNull(expected), provisional.map { text.text.substring(it.start, it.end) })
        }

        val held = compose.onNodeWithTag("composer_voice_hold")
        dictate.performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(1_000)
        held.assertDoesNotExist()
        dictate.performTouchInput { up() }
        compose.runOnIdle {
            assertEquals(0, stops)
            assertEquals(original, draft.value)
            acceptsStart = true
        }
        dictate.performSemanticsAction(SemanticsActions.OnClick)
        hint.assertIsDisplayed().assertTextEquals("before $listening after")
        val hintLayouts = mutableListOf<TextLayoutResult>()
        hint.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(hintLayouts) }
        val hinted = hintLayouts.single().layoutInput.text
        assertTrue(hinted.spanStyles.any { it.item.fontWeight == FontWeight.Bold && hinted.text.substring(it.start, it.end) == "before" })

        compose.runOnIdle { state.value = DictationState.Listening("", " new") }
        hint.assertDoesNotExist()
        preview.assertTextEquals("before new after")
        compose.runOnIdle { state.value = DictationState.Listening("", "  ") }
        hint.assertDoesNotExist()
        preview.assertDoesNotExist()

        compose.runOnIdle { state.value = DictationState.Listening("  new", " café\n\uD801\uDC37 words  ") }
        preview.assertTextEquals("before new café\n\uD801\uDC37 words after")
        assertProvisional("café\n\uD801\uDC37 words")
        compose.runOnIdle { state.value = DictationState.Listening("  new café\n\uD801\uDC37", " words  ") }
        assertProvisional("words")
        compose.runOnIdle { state.value = DictationState.Listening("  new café\n\uD801\uDC37 words", "") }
        assertProvisional(null)
        compose.runOnIdle { assertEquals(original, draft.value) }
        discard.performClick()
        field.assertTextEquals("beforeoldafter")
        dictate.performSemanticsAction(SemanticsActions.OnClick)
        hint.assertTextEquals("before $listening after")
        compose.runOnIdle { state.value = DictationState.Listening("discarded", " words") }
        compose.onNodeWithTag("composer_voice_switch").performClick()
        field.assertTextEquals("beforeoldafter")
        compose.runOnIdle {
            assertEquals(1, switches)
            assertEquals(original, draft.value)
            assertTrue(commits.isEmpty())
        }
        dictate.performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(1_000)
        held.assertExists()
        compose.runOnIdle { state.value = DictationState.Listening("new", " ways") }
        preview.assertTextEquals("before new ways after")
        assertProvisional("ways")
        held.performTouchInput { up() }
        hint.assertDoesNotExist()
        assertProvisional(null)
        compose.runOnIdle {
            assertEquals(1, stops)
            assertEquals(original, draft.value)
            assertTrue(commits.isEmpty())
        }
        compose.runOnIdle { state.value = DictationState.Finished("new phrase") }
        field.assertTextEquals("before new phrase after")
        preview.assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(listOf("\u0002before\u0002 new phrase after"), commits)
            assertEquals(0, sends)
            draft.value = TextFieldValue()
        }
        val emptyFieldInset = compose.runOnIdle { textOrigin - editorOrigin }
        dictate.performSemanticsAction(SemanticsActions.OnClick)
        hint.assertIsDisplayed().assertTextEquals(listening)
        compose.runOnIdle { assertEquals(emptyFieldInset, textOrigin - editorOrigin) }
        compose.runOnIdle { state.value = DictationState.Listening("", "first") }
        hint.assertDoesNotExist()
        preview.assertTextEquals("first")
        compose.runOnIdle { state.value = DictationState.Listening("", "") }
        preview.assertDoesNotExist()
        hint.assertDoesNotExist()
        discard.performClick()
        field.assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
        compose.runOnIdle { assertEquals(TextFieldValue(), draft.value) }
    }
}
