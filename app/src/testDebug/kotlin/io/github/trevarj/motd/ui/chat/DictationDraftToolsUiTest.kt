package io.github.trevarj.motd.ui.chat

import android.Manifest
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import io.github.trevarj.motd.UiDispatcherResetRule
import io.github.trevarj.motd.ai.text.TextOperation
import io.github.trevarj.motd.ai.translation.TranslationSettings
import io.github.trevarj.motd.audio.VoiceInputMode
import io.github.trevarj.motd.data.db.BufferEntity
import io.github.trevarj.motd.data.db.BufferType
import io.github.trevarj.motd.data.db.MessageEntity
import io.github.trevarj.motd.irc.event.IrcClientState
import io.github.trevarj.motd.ui.components.ComposerAiTools
import io.github.trevarj.motd.ui.theme.MotdTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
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
@Config(qualifiers = "en-w320dp-h740dp")
class DictationDraftToolsUiTest {
    @get:Rule(order = 1)
    val uiDispatcher = UiDispatcherResetRule()

    @get:Rule
    val compose = createComposeRule()

    private val field get() = compose.onNodeWithTag("chat_composer_field")
    private val plus get() = compose.onNodeWithTag("chat_composer_tools")
    private val aiTools get() = compose.onNodeWithTag("chat_composer_toolbar_ai")
    private val aiBack get() = compose.onNodeWithTag("chat_composer_ai_back")
    private val translate get() = compose.onNodeWithTag("chat_composer_ai_translate")
    private val fix get() = compose.onNodeWithTag("chat_composer_ai_fix")
    private val rewrite get() = compose.onNodeWithTag("chat_composer_ai_rewrite")
    private val dictationState = MutableStateFlow<DictationState>(DictationState.Idle)
    private val speechAvailable = MutableStateFlow(true)
    private var draft by mutableStateOf(ComposerDraftState("Before", hydrated = true, revision = 1))
    private val room = BufferEntity(id = 1, networkId = 1, name = "#room", displayName = "#room", type = BufferType.CHANNEL, joined = true)
    private var translationEnabled by mutableStateOf(true)
    private var editingEnabled by mutableStateOf(true)
    private var offerEnabled by mutableStateOf(true)
    private val opened = mutableListOf<Pair<TextOperation, String>>()
    private val sent = mutableListOf<String>()

    @Test
    fun handwrittenDraftToolsStayInTheRailAndPreserveTheFocusedEditor() {
        speechAvailable.value = false
        offerEnabled = false
        translationEnabled = false
        draft = draft.copy(text = "")
        showChat()
        field.performClick()
        showImeInsets()
        plus.performClick()
        aiTools.assertDoesNotExist()
        plus.performClick()

        field.performTextInput("A written draft")
        val fieldBefore = field.getUnclippedBoundsInRoot()
        aiTools.assertDoesNotExist()
        plus.performClick()
        aiTools.assertIsDisplayed().assertHeightIsAtLeast(48.dp).performClick()
        aiBack.assertIsDisplayed().assertWidthIsAtLeast(48.dp)
        translate.assertDoesNotExist()
        fix.assertIsDisplayed()
        field.assertTextEquals("A written draft").assertIsFocused()
        assertEquals(fieldBefore, field.getUnclippedBoundsInRoot())
        assertTrue(rewrite.getUnclippedBoundsInRoot().bottom <= fieldBefore.top)
        aiBack.performClick()
        aiTools.assertIsDisplayed()
        rewrite.assertDoesNotExist()
        aiTools.performClick()
        rewrite.assertIsDisplayed().performClick()
        field.assertTextEquals("A written draft").assertIsFocused()
        assertEquals(fieldBefore, field.getUnclippedBoundsInRoot())
        compose.runOnIdle {
            assertEquals(listOf(TextOperation.FORMAL to "A written draft"), opened)
            assertTrue(sent.isEmpty())
            editingEnabled = false
        }
        aiTools.assertDoesNotExist()
        rewrite.assertDoesNotExist()
    }

    @Test
    fun acceptedDictationOffersTheRailOnceWithoutRunningOrSendingAnything() {
        showChat()
        field.performClick()
        showImeInsets()
        val inputRow = compose.onNodeWithTag("chat_composer_input_row")
        val inputBottom = inputRow.getUnclippedBoundsInRoot().bottom
        startDictation()
        aiBack.assertDoesNotExist()
        finishDictation("spoken words")

        val text = "Before spoken words"
        field.assertTextEquals(text).assertIsFocused()
        assertEquals(inputBottom, inputRow.getUnclippedBoundsInRoot().bottom)
        translate.assertIsDisplayed()
        fix.assertIsDisplayed()
        compose.runOnIdle {
            assertTrue(opened.isEmpty())
            assertTrue(sent.isEmpty())
        }
        rewrite.assertIsDisplayed().performClick()
        aiBack.assertDoesNotExist()
        field.assertTextEquals(text).assertIsFocused()
        compose.runOnIdle {
            assertEquals(listOf(TextOperation.FORMAL to text), opened)
            editingEnabled = false
            translationEnabled = false
        }
        compose.runOnIdle { translationEnabled = true }
        aiBack.assertDoesNotExist()
        startDictation()
        finishDictation("again")
        translate.assertIsDisplayed().performClick()
        compose.runOnIdle {
            assertEquals(listOf(TextOperation.FORMAL to text, TextOperation.TRANSLATE to "$text again"), opened)
            assertTrue(sent.isEmpty())
        }
    }

    @Test
    fun cancelAndOptOutLeaveDictatedTextAccessibleOnlyThroughPlus() {
        editingEnabled = false
        showChat()
        startDictation()
        finishDictation("first")
        translate.assertIsDisplayed()
        plus.performClick()
        startDictation()
        compose.onNodeWithTag("composer_voice_discard").performClick()
        aiBack.assertDoesNotExist()
        field.assertTextEquals("Before first")

        compose.runOnIdle { offerEnabled = false }
        startDictation()
        finishDictation("second")
        aiBack.assertDoesNotExist()
        field.assertTextEquals("Before first second")
        plus.performClick()
        aiTools.performClick()
        fix.assertDoesNotExist()
        rewrite.assertDoesNotExist()
        translate.assertIsDisplayed().performClick()
        field.performTextReplacement(" ")
        aiTools.assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(listOf(TextOperation.TRANSLATE to "Before first second"), opened)
            assertTrue(sent.isEmpty())
        }
    }

    private fun showChat() {
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.RECORD_AUDIO)
        val pages = flowOf(PagingData.empty<MessageEntity>())
        compose.setContent {
            val items = pages.collectAsLazyPagingItems()
            MotdTheme(dynamicColor = false) {
                ChatContent(
                    state = ChatState(buffer = room, connState = IrcClientState.Ready("me", emptySet(), emptyMap())),
                    items = items,
                    composerEnabled = true,
                    onBack = {},
                    onOpenChannelInfo = {},
                    onOpenSearch = {},
                    onOpenMedia = { _, _ -> },
                    onOpenPalette = { _, _ -> },
                    nickNormalizer = { it.lowercase() },
                    onSubmit = { text, _ -> sent += text },
                    onTyping = {},
                    onSetReply = {},
                    onReact = { _, _ -> },
                    onRetry = {},
                    loadPreview = { _, _ -> null },
                    composerDraft = draft,
                    onDraftChanged = { draft = draft.copy(text = it, revision = draft.revision + 1) },
                    composerAiTools =
                        if (translationEnabled || editingEnabled) {
                            ComposerAiTools(
                                translate = if (translationEnabled) ({ opened += TextOperation.TRANSLATE to draft.text }) else null,
                                fix = if (editingEnabled) ({ opened += TextOperation.CORRECT to draft.text }) else null,
                                rewrite = if (editingEnabled) ({ opened += TextOperation.FORMAL to draft.text }) else null,
                            )
                        } else {
                            null
                        },
                    translationSettings = TranslationSettings(showToolsAfterDictation = offerEnabled),
                    dictation =
                        ChatDictationUi(
                            available = speechAvailable,
                            foreground = true,
                            state = dictationState,
                            start = { dictationState.value = DictationState.Listening("", "") },
                            stop = { dictationState.value = DictationState.Finishing("") },
                            cancel = { dictationState.value = DictationState.Idle },
                            consumeResult = { dictationState.value = DictationState.Idle },
                            lastVoiceInputMode = VoiceInputMode.DICTATION,
                        ),
                    entryState = EntryPositionState.Settled,
                    viewportReadEnabled = false,
                )
            }
        }
    }

    private fun showImeInsets() {
        val view = (field.fetchSemanticsNode().root as ViewRootForTest).view
        val density = compose.density.density
        compose.runOnIdle {
            ViewCompat.dispatchApplyWindowInsets(
                view,
                WindowInsetsCompat
                    .Builder()
                    .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, (220 * density).toInt()))
                    .setVisible(WindowInsetsCompat.Type.ime(), true)
                    .build(),
            )
        }
    }

    private fun startDictation() {
        compose.onNodeWithTag("chat_composer_voice").performSemanticsAction(SemanticsActions.OnClick)
    }

    private fun finishDictation(text: String) {
        compose.runOnIdle { dictationState.value = DictationState.Finished(text) }
    }
}
