package io.github.trevarj.motd.ui.saved

import android.Manifest
import android.content.ClipboardManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import io.github.trevarj.motd.R
import io.github.trevarj.motd.UiDispatcherResetRule
import io.github.trevarj.motd.audio.ActiveVoiceRecording
import io.github.trevarj.motd.audio.AudioActivityTracker
import io.github.trevarj.motd.audio.AudioAttachment
import io.github.trevarj.motd.audio.AudioCacheStatus
import io.github.trevarj.motd.audio.AudioPlaybackController
import io.github.trevarj.motd.audio.AudioPlaybackRequest
import io.github.trevarj.motd.audio.AudioPlaybackState
import io.github.trevarj.motd.audio.AudioWaveform
import io.github.trevarj.motd.audio.CompletedVoiceRecording
import io.github.trevarj.motd.audio.VoicePrefs
import io.github.trevarj.motd.audio.VoiceRecorder
import io.github.trevarj.motd.audio.VoiceRecordingProfile
import io.github.trevarj.motd.data.db.MotdDatabase
import io.github.trevarj.motd.data.saved.SavedMessage
import io.github.trevarj.motd.data.saved.SavedMessageSource
import io.github.trevarj.motd.data.saved.SavedNote
import io.github.trevarj.motd.data.saved.SavedNotesRepository
import io.github.trevarj.motd.data.saved.SavedVoiceNotesRepository
import io.github.trevarj.motd.di.AppClock
import io.github.trevarj.motd.irc.format.IrcTextStyle
import io.github.trevarj.motd.irc.format.parseIrcFormatting
import io.github.trevarj.motd.ui.theme.MotdTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.net.URI

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp")
class SavedMessagesScreenTest {
    @get:Rule(order = 1)
    val uiDispatcher = UiDispatcherResetRule()

    @get:Rule
    val compose = createComposeRule()

    private val clock = AppClock { 1_701_000_000_000L }
    private val store = ViewModelStore()
    private lateinit var db: MotdDatabase
    private lateinit var scope: CoroutineScope
    private lateinit var notes: SavedNotesViewModel
    private var mounted by mutableStateOf(true)

    @Before
    fun setUp() {
        db =
            Room
                .inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), MotdDatabase::class.java)
                .allowMainThreadQueries()
                .setQueryExecutor { it.run() }
                .setTransactionExecutor { it.run() }
                .build()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        openNotes()
    }

    private fun openNotes() {
        notes = SavedNotesViewModel(SavedNotesRepository(db, clock, scope))
        store.put("notes", notes)
    }

    @After
    fun tearDown() {
        compose.runOnIdle { mounted = false }
        compose.waitForIdle()
        store.clear()
        scope.cancel()
        db.close()
    }

    @Test
    fun createsCopiesEditsAndDeletesMultilineLocalNotes() {
        val context = RuntimeEnvironment.getApplication()
        compose.setContent {
            if (mounted) {
                MotdTheme(dynamicColor = false) {
                    SavedMessagesContent(emptyList(), notes, {}, { error("A local note has no chat source") }, { null }, {})
                }
            }
        }

        val field = compose.onNodeWithTag("chat_composer_field")
        val save = compose.onNodeWithTag("chat_composer_send")
        field.assertIsDisplayed().assertIsEnabled().performTextReplacement(" \n ")
        save.assertContentDescriptionEquals(context.getString(R.string.action_save)).assertIsNotEnabled()
        val initial = "/join #literal\nBuy tea and coffee"
        field.performTextReplacement("")
        field.performTextInput("/join #literal")
        field.performKeyInput {
            keyDown(Key.Enter)
            keyUp(Key.Enter)
        }
        field.performTextInput("Buy tea and coffee")
        field.assertTextEquals(initial)
        compose.onNodeWithTag("saved_messages_empty").assertIsDisplayed()
        save.assertIsEnabled().performClick()
        save.assertIsNotEnabled()
        val saved = runBlocking { notes.notes.first().single() }
        assertEquals(initial, saved.text)
        compose.onNodeWithText(initial).assertIsDisplayed()
        compose.onNodeWithTag("saved_note_copy_${saved.id}").performClick()
        compose.runOnIdle {
            val clipboard = context.getSystemService(ClipboardManager::class.java)
            assertEquals(
                initial,
                clipboard.primaryClip
                    ?.getItemAt(0)
                    ?.text
                    ?.toString(),
            )
        }

        val edit = compose.onNodeWithTag("saved_note_edit_${saved.id}")
        field.performTextReplacement("Unfinished")
        edit.assertIsNotEnabled()
        field.assertTextEquals("Unfinished").performTextReplacement("")
        edit.assertIsEnabled().performClick()
        field.assertIsFocused().assertTextEquals(initial).performTextReplacement("Discard this")
        compose.onNodeWithTag("saved_note_cancel_edit").performClick()
        compose.onNodeWithText(initial).assertIsDisplayed()
        save.assertIsNotEnabled()

        val revised = "Buy tea\nBring the flask"
        edit.performClick()
        field.assertTextEquals(initial).performTextReplacement(revised)
        save.performClick()
        compose.onNodeWithTag("saved_note_${saved.id}").assertIsDisplayed()
        compose.onNodeWithText(revised).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.saved_notes_edited)).assertIsDisplayed()
        compose.onNodeWithText(initial).assertDoesNotExist()
        val delete = compose.onNodeWithTag("saved_note_delete_${saved.id}")
        delete.performClick()
        compose.onNodeWithTag("saved_note_cancel_delete").performClick()
        compose.onNodeWithText(revised).assertIsDisplayed()
        delete.performClick()
        compose.onNodeWithTag("saved_note_confirm_delete").performClick()
        compose.onNodeWithTag("saved_messages_empty").assertIsDisplayed()
        compose.onNodeWithText(revised).assertDoesNotExist()
        field.assertIsDisplayed()
    }

    @Test
    fun sharedToolsCanFormatLiteralSlashTextAndNotebookKeepsThatFormatting() {
        compose.setContent {
            if (mounted) {
                MotdTheme(dynamicColor = false) {
                    SavedMessagesContent(emptyList(), notes, {}, {}, { null }, {})
                }
            }
        }
        val text = "/join #literal"
        val editor = compose.onNodeWithTag("chat_composer_field")
        val tools = compose.onNodeWithTag("chat_composer_tools")
        tools.performClick()
        compose.onNodeWithTag("chat_composer_emoji").performClick()
        compose.onNodeWithTag("chat_composer_emoji_panel").assertIsDisplayed()
        editor.performClick().performTextInput(text)
        editor.performSemanticsAction(SemanticsActions.SetSelection) { it(0, text.length, false) }
        tools.performClick()
        compose
            .onNodeWithTag("chat_format_bold")
            .performScrollTo()
            .assertIsEnabled()
            .performClick()
        compose.onNodeWithTag("chat_composer_send").performClick()
        val note = runBlocking { notes.notes.first().single() }
        val formatting = parseIrcFormatting(note.text)
        assertEquals(text, formatting.visibleText)
        assertTrue(
            formatting.runs
                .single()
                .state
                .enabled(IrcTextStyle.BOLD),
        )
        compose.onNodeWithText(text).assertIsDisplayed()
    }

    @Test
    fun sameSendButtonSavesAReviewedVoiceNoteWithoutTouchingTheTextDraft() {
        val context = RuntimeEnvironment.getApplication()
        shadowOf(context).grantPermissions(Manifest.permission.RECORD_AUDIO)
        val audio = File.createTempFile("voice-review", ".ogg", context.cacheDir)
        val playback = NotebookPlayback()
        val repository = SavedVoiceNotesRepository(context, db, clock, Dispatchers.Unconfined)
        val voice =
            SavedVoiceNotesViewModel(
                repository,
                object : VoiceRecorder {
                    override fun start(
                        profile: VoiceRecordingProfile,
                        nowMs: Long,
                    ): ActiveVoiceRecording {
                        audio.writeText("audio example")
                        return ActiveVoiceRecording(audio, nowMs, "audio/ogg", ".ogg")
                    }

                    override fun currentAmplitude(): Int? = null

                    override fun stop(nowMs: Long): CompletedVoiceRecording = CompletedVoiceRecording(audio, 2_500, "audio/ogg", ".ogg", audio.length())

                    override fun cancel() {
                        audio.delete()
                    }
                },
                VoicePrefs(context),
                AudioActivityTracker(),
                playback,
            )
        store.put("voice", voice)
        compose.setContent {
            if (mounted) {
                MotdTheme(dynamicColor = false) {
                    SavedMessagesContent(emptyList(), notes, {}, {}, { null }, {}, voiceViewModel = voice)
                }
            }
        }

        compose.onNodeWithTag("chat_composer_voice").performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithTag("voice_stop_locked").performClick()
        compose.onNodeWithTag("voice_preview_panel").assertIsDisplayed()
        compose.onNodeWithTag("voice_destination").assertDoesNotExist()
        compose.onNodeWithTag("voice_send").assertDoesNotExist()
        val send = compose.onNodeWithTag("chat_composer_send")
        send.assertIsEnabled()
        assertTrue(runBlocking { repository.notes.first().isEmpty() })

        val draft = "Keep this draft"
        compose.onNodeWithTag("chat_composer_field").performTextReplacement(draft)
        send.performClick()
        compose.waitUntil(5_000) { !voice.state.value.sending }
        assertNull(voice.state.value.error)
        assertNull("The reviewed recording should be cleared only after local save", voice.state.value.staged)
        val saved = runBlocking { repository.notes.first().single() }
        val localFile = File(URI(repository.attachment(saved).url))
        assertEquals("audio example", localFile.readText())
        compose.onNodeWithTag("chat_composer_field").assertTextEquals(draft)
        compose.onNodeWithTag("audio_player_toggle").performClick()
        compose.runOnIdle {
            assertEquals(repository.attachment(saved).playbackId, playback.state.value.activeId)
        }
        compose.onNodeWithTag("audio_player").performSemanticsAction(SemanticsActions.OnLongClick)
        compose.onNodeWithTag("saved_note_confirm_delete").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("saved_voice_note_${saved.id}").fetchSemanticsNodes().isEmpty() }
        assertTrue(!localFile.exists())
        assertNull(playback.state.value.activeId)
    }

    @Test
    fun longPressingSaveSchedulesLiteralLocalTextAndListsItSeparately() {
        compose.setContent {
            if (mounted) {
                MotdTheme(dynamicColor = false) {
                    SavedMessagesContent(emptyList(), notes, {}, {}, { null }, {})
                }
            }
        }
        val text = "/join #not-a-command"
        compose.onNodeWithTag("chat_composer_field").performTextReplacement(text)
        compose.onNodeWithTag("chat_composer_send").performSemanticsAction(SemanticsActions.OnLongClick)
        compose.onNodeWithTag("scheduled_sheet").assertIsDisplayed()
        compose.onNodeWithTag("scheduled_when_connected").assertDoesNotExist()
        compose.onNodeWithTag("scheduled_confirm").performClick()
        compose.onNodeWithTag("saved_messages_empty").assertIsDisplayed()
        compose.onNodeWithTag("chat_composer_send").assertIsNotEnabled()
        compose.onNodeWithTag("saved_notes_scheduled").performClick()
        compose.onNodeWithText(text).assertIsDisplayed()
    }

    private class NotebookPlayback : AudioPlaybackController {
        override val state = MutableStateFlow(AudioPlaybackState())
        override val waveforms = MutableStateFlow<Map<String, AudioWaveform>>(emptyMap())
        override val cacheStatuses = MutableStateFlow<Map<String, AudioCacheStatus>>(emptyMap())

        override fun play(
            request: AudioPlaybackRequest,
            speed: Float,
        ) {
            assertNull(request.networkId)
            state.value = AudioPlaybackState(activeId = request.attachment.playbackId)
        }

        override fun toggle(request: AudioPlaybackRequest) = play(request)

        override fun inspectCache(attachment: AudioAttachment) = Unit

        override fun toggleActive() = Unit

        override fun pause() = Unit

        override fun dismiss(itemId: String) {
            if (state.value.activeId == itemId) state.value = AudioPlaybackState()
        }

        override fun cancelLoading() = Unit

        override fun retryActive() = Unit

        override fun seekTo(
            itemId: String,
            positionMs: Long,
        ) = Unit

        override fun setSpeed(
            itemId: String,
            speed: Float,
        ) = Unit
    }

    @Test
    fun failedSaveLeavesTheDraftAndSaveButtonAccessible() {
        val context = RuntimeEnvironment.getApplication()
        db.openHelper.writableDatabase.execSQL(
            """CREATE TRIGGER reject_note BEFORE INSERT ON saved_notes
               BEGIN SELECT RAISE(ABORT, 'forced insert failure'); END""",
        )
        compose.setContent {
            if (mounted) {
                MotdTheme(dynamicColor = false) {
                    SavedMessagesContent(emptyList(), notes, {}, {}, { null }, {})
                }
            }
        }
        val field = compose.onNodeWithTag("chat_composer_field")
        val save = compose.onNodeWithTag("chat_composer_send")
        field.performTextReplacement("A note worth keeping")
        save.performClick()
        val error = compose.onNodeWithText(context.getString(R.string.saved_notes_save_failed)).assertIsDisplayed()
        field.assertTextEquals("A note worth keeping")
        assertTrue(error.fetchSemanticsNode().boundsInRoot.bottom <= field.fetchSemanticsNode().boundsInRoot.top)
        db.openHelper.writableDatabase.execSQL("DROP TRIGGER reject_note")
        save.assertIsEnabled().performClick()
        compose.onNodeWithTag("saved_messages_empty").assertDoesNotExist()
        compose.onNodeWithText("A note worth keeping").assertIsDisplayed()
    }

    @Test
    fun restoresAnUnfinishedEditAndKeepsTheOriginalSaveOrder() {
        val note = SavedNote("41", "Train times", clock.nowMillis() - 100, null)
        runBlocking { db.savedNotesDao().insert(note) }
        val snapshot = SavedMessage(41L, "Anna", "Platform 4", clock.nowMillis() - 50, note.createdAt - 100, "Example", "#travel", 1L, 5L)
        compose.setContent {
            if (mounted) {
                MotdTheme(dynamicColor = false) {
                    SavedMessagesContent(listOf(snapshot), notes, {}, {}, { null }, {})
                }
            }
        }

        val field = compose.onNodeWithTag("chat_composer_field")
        compose.onNodeWithTag("saved_note_edit_41").performClick()
        field.performTextReplacement("Train at 09:12")
        compose.runOnIdle { mounted = false }
        compose.waitForIdle()
        compose.runOnIdle {
            openNotes()
            mounted = true
        }
        field.assertTextEquals("Train at 09:12")
        compose.onNodeWithTag("saved_note_cancel_edit").assertIsDisplayed()
        compose.onNodeWithTag("chat_composer_send").performClick()
        compose.onNodeWithText("Train at 09:12").assertIsDisplayed()
        val noteBounds = compose.onNodeWithTag("saved_note_41").fetchSemanticsNode().boundsInRoot
        val snapshotBounds = compose.onNodeWithTag("saved_message_41").fetchSemanticsNode().boundsInRoot
        assertTrue(noteBounds.bottom <= snapshotBounds.top)
        assertTrue(snapshotBounds.bottom <= field.fetchSemanticsNode().boundsInRoot.top)
    }

    @Test
    fun sourceSearchKeepsIdenticalNamesSeparateAndTracksLiveSavesRedactionsAndRejoins() {
        val context = RuntimeEnvironment.getApplication()
        val first = SavedMessage(1L, "Anna", "Private preview", 40L, 10L, "Straße", "#travel", 1L, 5L)
        val second = first.copy(id = 2L, networkId = 2L, text = "Other network", savedAt = 30L)
        val third = first.copy(id = 3L, roomId = 6L, text = "Other room", savedAt = 20L)
        var messages by mutableStateOf(listOf(first, second, third))
        compose.setContent {
            if (mounted) {
                MotdTheme(dynamicColor = false) {
                    SavedMessagesContent(messages, notes, {}, {}, { null }, { id -> messages = messages.filterNot { it.id == id } })
                }
            }
        }

        val filter = compose.onNodeWithTag("saved_messages_filter")
        val field = compose.onNodeWithTag("chat_composer_field")
        field.performTextReplacement("Keep this draft")
        filter.performClick()
        val search = compose.onNodeWithTag("saved_sources_search")
        search.performTextReplacement("Private preview")
        compose.onNodeWithText(context.getString(R.string.saved_messages_no_sources)).assertIsDisplayed()
        search.performTextReplacement(" STRASSE ")
        compose.onNodeWithTag("saved_source_room_2_5").assertIsDisplayed()
        compose.onNodeWithTag("saved_source_room_1_6").assertIsDisplayed()
        compose.onNodeWithTag("saved_source_room_1_5").performClick()
        compose.onNodeWithTag("saved_message_1").assertIsDisplayed()
        compose.onNodeWithTag("saved_message_2").assertDoesNotExist()
        compose.onNodeWithTag("saved_message_3").assertDoesNotExist()
        field.assertTextEquals("Keep this draft")

        val rejoined = first.copy(roomId = 7L, text = null)
        compose.runOnIdle { messages = listOf(rejoined, second, third) }
        compose.onNodeWithText(context.getString(R.string.saved_messages_redacted), useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("Private preview", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("saved_message_2").assertDoesNotExist()
        compose.runOnIdle { messages = listOf(rejoined.copy(id = 4L, text = "New save", savedAt = 50L)) + messages }
        compose.onNodeWithTag("saved_message_4").assertIsDisplayed()
        compose.onNodeWithTag("saved_message_remove_4").performClick()
        compose.onNodeWithTag("saved_message_1").performClick()
        compose.onNodeWithText(context.getString(R.string.saved_messages_source_unavailable)).assertIsDisplayed()
        compose.onNodeWithTag("saved_message_remove_1").performClick()
        compose.onNodeWithTag("saved_message_2").assertIsDisplayed()
        compose.onNodeWithTag("saved_message_3").assertIsDisplayed()
    }

    @Test
    fun switchingSourcesKeepsTheAllTimelineAtTheSameSavedItem() {
        val messages =
            List(30) { index ->
                SavedMessage(index.toLong(), "Anna", "Snapshot $index", 40L - index, 10L, "Example", "#travel", 1L, 5L)
            }
        compose.setContent {
            if (mounted) {
                MotdTheme(dynamicColor = false) {
                    SavedMessagesContent(messages, notes, {}, {}, { null }, {})
                }
            }
        }

        val draft = compose.onNodeWithTag("chat_composer_field")
        draft.performTextReplacement("Unfinished note")
        compose.onNodeWithTag("saved_messages_list").performScrollToIndex(15)
        val anchor = compose.onNodeWithTag("saved_message_15")
        val before = anchor.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val filter = compose.onNodeWithTag("saved_messages_filter")
        filter.performClick()
        compose.onNodeWithTag("saved_source_notes").performClick()
        anchor.assertDoesNotExist()
        draft.assertTextEquals("Unfinished note")
        filter.performClick()
        compose.onNodeWithTag("saved_source_all").performClick()
        assertEquals(before, anchor.assertIsDisplayed().fetchSemanticsNode().boundsInRoot)
        draft.assertTextEquals("Unfinished note")
    }

    @Test
    fun writingFromAChatFilterShowsMyNotesAndReturningToAllKeepsTheMixedTimeline() {
        val message = SavedMessage(1L, "Anna", "Saved copy", 40L, 10L, "Example", "#travel", 1L, 5L)
        compose.setContent {
            if (mounted) {
                MotdTheme(dynamicColor = false) {
                    SavedMessagesContent(listOf(message), notes, {}, {}, { null }, {})
                }
            }
        }

        val filter = compose.onNodeWithTag("saved_messages_filter")
        filter.performClick()
        compose.onNodeWithTag("saved_sources_search").performTextReplacement("TRAVEL")
        compose.onNodeWithTag("saved_source_room_1_5").performClick()
        compose.onNodeWithTag("chat_composer_field").performTextReplacement("Local note")
        compose.onNodeWithTag("chat_composer_send").performClick()
        compose.onNodeWithText("Local note").assertIsDisplayed()
        compose.onNodeWithTag("saved_message_1").assertDoesNotExist()
        filter.performClick()
        compose.onNodeWithTag("saved_source_notes").assertIsSelected()
        compose.onNodeWithTag("saved_source_all").performClick()
        compose.onNodeWithText("Local note").assertIsDisplayed()
        compose.onNodeWithTag("saved_message_1").assertIsDisplayed()
    }

    @Test
    fun displaysEmptyPreviewsAndRedactionsAndUsesCanonicalIdsForActions() {
        val context = RuntimeEnvironment.getApplication()
        val readable =
            SavedMessage(
                id = 41L,
                sender = "Anna",
                text = "Saved preview https://example.com",
                savedAt = 1_701_000_000_000L,
                serverTime = 1_700_000_000_000L,
                networkName = "Example IRC",
                conversationName = "#motd",
                networkId = 1L,
                roomId = 5L,
            )
        val redacted = readable.copy(id = 42L, text = null, conversationName = "#help", roomId = 6L)
        var messages by mutableStateOf(emptyList<SavedMessage>())
        var removedId: Long? = null
        var resolvedId: Long? = null
        var opened: SavedMessageSource? = null
        val source = SavedMessageSource(5L, 123L, "canonical", readable.serverTime)
        compose.setContent {
            if (!mounted) return@setContent
            MotdTheme(dynamicColor = false) {
                SavedMessagesContent(
                    messages = messages,
                    notesViewModel = notes,
                    onBack = {},
                    onOpenSource = { opened = it },
                    resolveSource = {
                        resolvedId = it
                        if (it == readable.id) source else null
                    },
                    onRemove = { id ->
                        removedId = id
                        messages = messages.filterNot { it.id == id }
                    },
                )
            }
        }

        compose.onNodeWithText(context.getString(R.string.saved_messages_empty_title)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.saved_notes_empty_hint)).assertIsDisplayed()
        compose.runOnIdle { messages = listOf(readable, redacted) }
        compose.onNodeWithTag("saved_messages_empty").assertDoesNotExist()
        compose.onNodeWithText(readable.text.orEmpty(), useUnmergedTree = true).assertIsDisplayed()
        compose
            .onNodeWithText(context.getString(R.string.saved_messages_conversation, redacted.networkName, redacted.conversationName))
            .assertExists()
        compose.onNodeWithText(context.getString(R.string.saved_messages_redacted), useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("saved_message_41").performClick()
        compose.runOnIdle {
            assertEquals(41L, resolvedId)
            assertEquals(source, opened)
            resolvedId = null
            opened = null
        }
        compose
            .onNodeWithTag("saved_message_remove_41")
            .assertContentDescriptionEquals(context.getString(R.string.saved_messages_remove))
            .performClick()
        compose.onNodeWithTag("saved_message_41").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(41L, removedId)
            assertNull(resolvedId)
        }

        compose.onNodeWithTag("saved_message_42").performClick()
        compose.onNodeWithText(context.getString(R.string.saved_messages_source_unavailable)).assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(42L, resolvedId)
            assertNull(opened)
        }
    }
}
