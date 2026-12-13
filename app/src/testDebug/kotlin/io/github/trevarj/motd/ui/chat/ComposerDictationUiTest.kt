package io.github.trevarj.motd.ui.chat

import android.Manifest
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDecoration
import io.github.trevarj.motd.UiDispatcherResetRule
import io.github.trevarj.motd.ui.components.Composer
import io.github.trevarj.motd.ui.theme.MotdTheme
import kotlinx.coroutines.flow.MutableStateFlow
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
    fun partialWordsAreVisibleButOnlyFinishedTextChangesTheDraft() {
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.RECORD_AUDIO)
        val available = MutableStateFlow(true)
        val state = MutableStateFlow<DictationState>(DictationState.Idle)
        val original = TextFieldValue("\u0002before\u0002oldafter", TextRange(11, 8))
        val draft = mutableStateOf(original)
        val commits = mutableListOf<String>()
        var sends = 0
        var switches = 0
        val dictation =
            ChatDictationUi(
                available = available,
                foreground = true,
                state = state,
                start = { state.value = DictationState.Listening("", "") },
                stop = { state.value = DictationState.Finishing("new ways") },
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
                            assertEquals(DictationState.Idle, state.value)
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
                    dictation = projection.actions,
                )
            }
        }
        val dictate = compose.onNodeWithTag("chat_composer_voice")
        val field = compose.onNodeWithTag("chat_composer_field")
        val preview = compose.onNodeWithTag("composer_dictation_preview")

        fun assertProvisional(expected: String?) {
            val layouts = mutableListOf<TextLayoutResult>()
            preview.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val text = layouts.single().layoutInput.text
            assertTrue(text.spanStyles.any { it.item.fontWeight == FontWeight.Bold && text.text.substring(it.start, it.end) == "before" })
            val provisional = text.spanStyles.filter { it.item.brush is ShaderBrush || it.item.textDecoration == TextDecoration.Underline }
            assertEquals(listOfNotNull(expected), provisional.map { text.text.substring(it.start, it.end) })
        }

        dictate.performClick()
        compose.runOnIdle { state.value = DictationState.Listening("  new", " café\n\uD801\uDC37 words  ") }
        preview.assertTextEquals("before new café\n\uD801\uDC37 words after")
        assertProvisional("café\n\uD801\uDC37 words")
        compose.runOnIdle { state.value = DictationState.Listening("  new café\n\uD801\uDC37", " words  ") }
        assertProvisional("words")
        compose.runOnIdle { state.value = DictationState.Listening("  new café\n\uD801\uDC37 words", "") }
        assertProvisional(null)
        compose.runOnIdle { assertEquals(original, draft.value) }
        compose.onNodeWithTag("composer_dictation_cancel").performClick()
        field.assertTextEquals("beforeoldafter")
        dictate.performClick()
        compose.runOnIdle { state.value = DictationState.Listening("discarded", " words") }
        compose.onNodeWithTag("composer_dictation_switch_voice").performClick()
        field.assertTextEquals("beforeoldafter")
        compose.runOnIdle {
            assertEquals(1, switches)
            assertEquals(original, draft.value)
            assertTrue(commits.isEmpty())
        }
        dictate.performClick()
        compose.runOnIdle { state.value = DictationState.Listening("new", " ways") }
        preview.assertTextEquals("before new ways after")
        assertProvisional("ways")
        compose.onNodeWithTag("composer_dictation_stop").performClick()
        assertProvisional(null)
        compose.runOnIdle { state.value = DictationState.Finished("new phrase") }
        field.assertTextEquals("before new phrase after")
        preview.assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(listOf("\u0002before\u0002 new phrase after"), commits)
            assertEquals(0, sends)
        }
    }
}
