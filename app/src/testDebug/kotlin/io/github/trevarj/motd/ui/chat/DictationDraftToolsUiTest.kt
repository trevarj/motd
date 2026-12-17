package io.github.trevarj.motd.ui.chat

import android.Manifest
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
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
import io.github.trevarj.motd.audio.VoiceInputMode
import io.github.trevarj.motd.data.db.BufferEntity
import io.github.trevarj.motd.data.db.BufferType
import io.github.trevarj.motd.data.db.MessageEntity
import io.github.trevarj.motd.data.db.MessageKind
import io.github.trevarj.motd.irc.event.IrcClientState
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
    private val primary get() = compose.onNodeWithTag("dictation_tools_primary")
    private val overflow get() = compose.onNodeWithTag("dictation_tools_overflow")
    private val wand get() = compose.onNodeWithTag("chat_composer_ai")
    private val dictationState = MutableStateFlow<DictationState>(DictationState.Idle)
    private val speechAvailable = MutableStateFlow(true)
    private var draft by mutableStateOf(ComposerDraftState("Before", hydrated = true, revision = 1))
    private var room by mutableStateOf(
        BufferEntity(id = 1, networkId = 1, name = "#room", displayName = "#room", type = BufferType.CHANNEL, joined = true),
    )
    private var translationEnabled by mutableStateOf(true)
    private var editingEnabled by mutableStateOf(true)
    private var offerEnabled by mutableStateOf(true)
    private var lastTool by mutableStateOf<DictationDraftTool?>(null)
    private val opened = mutableListOf<Pair<DictationDraftTool, String>>()
    private val sent = mutableListOf<String>()

    @Test
    fun handwrittenDraftUsesTheSameSplitPillWithoutDictationOrAWand() {
        speechAvailable.value = false
        offerEnabled = false
        translationEnabled = false
        lastTool = DictationDraftTool.Translate
        draft = draft.copy(text = "")
        showChat()
        primary.assertDoesNotExist()
        field.performClick().performTextInput("A written draft")
        showImeInsets()
        primary.assertTextEquals("Fix").assertHeightIsAtLeast(48.dp)
        overflow.assertIsDisplayed().assertWidthIsAtLeast(48.dp)
        assertTrue(primary.getUnclippedBoundsInRoot().bottom <= field.getUnclippedBoundsInRoot().top)
        wand.assertDoesNotExist()
        compose.onAllNodesWithTag("dictation_tools_primary").assertCountEquals(1)

        overflow.performClick()
        field.assertIsFocused()
        alternate(DictationDraftTool.Translate).assertDoesNotExist()
        alternate(DictationDraftTool.Rewrite).performClick()
        primary.assertTextEquals("Rewrite").performClick()
        field.assertTextEquals("A written draft").assertIsFocused()
        compose.runOnIdle {
            assertEquals(List(2) { DictationDraftTool.Rewrite to "A written draft" }, opened)
            assertTrue(sent.isEmpty())
            editingEnabled = false
        }
        primary.assertDoesNotExist()
        compose.runOnIdle { editingEnabled = true }
        primary.assertTextEquals("Rewrite")
        field.performTextReplacement(" ")
        primary.assertDoesNotExist()
    }

    @Test
    fun acceptedDictationOffersOneSplitPillAndRunsOnlyTheTappedTool() {
        showChat()
        field.performClick()
        showImeInsets()
        startDictation()
        primary.assertDoesNotExist()
        finishDictation("spoken words")

        val text = "Before spoken words"
        field.assertTextEquals(text).assertIsFocused()
        primary
            .assertIsDisplayed()
            .assertTextEquals("Translate")
            .assertHeightIsAtLeast(48.dp)
            .assertWidthIsAtLeast(48.dp)
        overflow.assertIsDisplayed().assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
        assertTrue(primary.getUnclippedBoundsInRoot().bottom <= field.getUnclippedBoundsInRoot().top)
        wand.assertDoesNotExist()
        compose.runOnIdle {
            assertTrue(opened.isEmpty())
            assertTrue(sent.isEmpty())
        }

        overflow.performClick()
        field.assertIsFocused()
        alternate(DictationDraftTool.Translate).assertDoesNotExist()
        alternate(DictationDraftTool.Fix).assertIsDisplayed()
        alternate(DictationDraftTool.Rewrite).assertIsDisplayed().performClick()
        primary.assertDoesNotExist()
        field.assertTextEquals(text).assertIsFocused()
        compose.runOnIdle { assertEquals(listOf(DictationDraftTool.Rewrite to text), opened) }

        startDictation()
        finishDictation("again")
        primary.assertTextEquals("Rewrite").performClick()
        primary.assertDoesNotExist()
        field.assertTextEquals("$text again")
        compose.runOnIdle {
            assertEquals(listOf(DictationDraftTool.Rewrite to text, DictationDraftTool.Rewrite to "$text again"), opened)
            assertTrue(sent.isEmpty())
        }
    }

    @Test
    fun dictationOfferCanBeDismissedAndRespectsTheSettingAndAvailableTools() {
        editingEnabled = false
        lastTool = DictationDraftTool.Rewrite
        showChat()
        startDictation()
        finishDictation(" ")
        primary.assertTextEquals("Translate")
        field.assertTextEquals("Before")

        startDictation()
        finishDictation("first")
        primary.assertTextEquals("Translate")
        overflow.performClick()
        alternate(DictationDraftTool.Fix).assertDoesNotExist()
        alternate(DictationDraftTool.Rewrite).assertDoesNotExist()
        compose.onNodeWithTag("dictation_tools_dismiss").performClick()
        primary.assertDoesNotExist()
        field.assertTextEquals("Before first")

        startDictation()
        finishDictation("second")
        primary.assertIsDisplayed()
        startDictation()
        primary.assertDoesNotExist()
        compose.onNodeWithTag("composer_voice_discard").performClick()
        primary.assertTextEquals("Translate")
        field.assertTextEquals("Before first second")

        startDictation()
        finishDictation("third")
        primary.assertIsDisplayed()
        field.performTextInput(" edited")
        primary.assertTextEquals("Translate")

        startDictation()
        finishDictation("fourth")
        primary.assertIsDisplayed()
        compose.runOnIdle {
            val reply =
                MessageEntity(
                    id = 100,
                    bufferId = room.id,
                    msgid = "reply-context",
                    serverTime = 0,
                    sender = "alex",
                    kind = MessageKind.PRIVMSG,
                    text = "reply context",
                    dedupKey = "reply-context",
                    timelineOrder = 1,
                )
            draft = draft.copy(replyTo = reply, revision = draft.revision + 1)
        }
        primary.assertTextEquals("Translate")

        startDictation()
        finishDictation("fifth")
        primary.assertIsDisplayed()
        compose.runOnIdle {
            room = room.copy(id = 2, name = "#elsewhere", displayName = "#elsewhere")
            draft = draft.copy(replyTo = null, revision = draft.revision + 1)
        }
        primary.assertTextEquals("Translate")

        startDictation()
        finishDictation("last")
        primary.assertIsDisplayed()
        compose.onNodeWithTag("chat_composer_send").performClick()
        primary.assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(1, sent.size)
            assertTrue(opened.isEmpty())
            offerEnabled = false
        }
        startDictation()
        finishDictation("not offered")
        primary.assertDoesNotExist()
        field.performTextInput(" edited")
        primary.assertTextEquals("Translate")

        compose.runOnIdle {
            translationEnabled = false
            editingEnabled = true
            offerEnabled = true
            lastTool = DictationDraftTool.Translate
        }
        primary.assertTextEquals("Fix")
        startDictation()
        finishDictation("editing only")
        primary.assertTextEquals("Fix")
        overflow.performClick()
        alternate(DictationDraftTool.Translate).assertDoesNotExist()
        alternate(DictationDraftTool.Rewrite).assertIsDisplayed()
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
                    draftToolSettings =
                        DictationDraftToolSettings(
                            translationEnabled = translationEnabled,
                            editingEnabled = editingEnabled,
                            showAfterDictation = offerEnabled,
                            lastUsed = lastTool,
                            onToolUsed = { lastTool = it },
                            onOpenTool = { opened += it to draft.text },
                            onOpenMenu = {},
                        ),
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

    private fun alternate(tool: DictationDraftTool) = compose.onNodeWithTag("dictation_tools_${tool.name}")

    private fun startDictation() {
        compose.onNodeWithTag("chat_composer_voice").performSemanticsAction(SemanticsActions.OnClick)
    }

    private fun finishDictation(text: String) {
        compose.runOnIdle { dictationState.value = DictationState.Finished(text) }
    }
}
