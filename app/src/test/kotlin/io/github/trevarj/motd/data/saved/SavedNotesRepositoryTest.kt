package io.github.trevarj.motd.data.saved

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.github.trevarj.motd.data.db.MotdDatabase
import io.github.trevarj.motd.data.db.inMemoryDb
import io.github.trevarj.motd.di.AppClock
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
class SavedNotesRepositoryTest {
    private lateinit var db: MotdDatabase

    @Before
    fun setUp() {
        db = inMemoryDb(directCommit = true)
    }

    @After
    fun tearDown() {
        db.close()
    }

    private suspend fun TestScope.openNotebook(
        clock: AppClock = AppClock { 1000L },
        database: MotdDatabase = db,
    ): SavedNotesRepository = SavedNotesRepository(database, clock, this).also { it.draft.filterNotNull().first() }

    @Test
    fun duplicateTextGetsDistinctIdsAndEditsKeepPositionAcrossClockRollback() =
        runTest {
            var now = 1000L
            val repository = openNotebook(AppClock { now })
            val text = "  /join #room\n\n  literal text  \n"
            repository.replaceDraft(SavedNoteDraft(text))
            var committed: String? = null
            assertTrue(repository.save { committed = it })
            val first = repository.notes.first().single()
            assertEquals(UUID.fromString(first.id).toString(), committed)
            assertEquals(SavedNote(first.id, text, now, null), first)
            assertFalse(repository.save())

            now = 500L
            repository.replaceDraft(SavedNoteDraft(text))
            assertTrue(repository.save())
            val second = repository.notes.first().first()
            assertNotEquals(first.id, second.id)
            assertTrue(second.createdAt > first.createdAt)
            repository.replaceDraft(SavedNoteDraft(text, first.id))
            assertTrue(repository.save())
            assertEquals(listOf(second, first), repository.notes.first())

            repository.replaceDraft(SavedNoteDraft("changed", first.id))
            assertTrue(repository.save())
            val edited = repository.notes.first().last()
            assertTrue(requireNotNull(edited.editedAt) > first.createdAt)
            repository.replaceDraft(SavedNoteDraft("revised", first.id))
            assertTrue(repository.save())
            val revised = repository.notes.first().last()
            assertTrue(requireNotNull(revised.editedAt) > requireNotNull(edited.editedAt))
            assertEquals(listOf(second, first.copy(text = "revised", editedAt = revised.editedAt)), repository.notes.first())
        }

    @Test
    fun debounceAndFlushRestoreLatestEditWithoutResurrectingASavedDraft() =
        runTest {
            val repository = openNotebook()
            repository.replaceDraft(SavedNoteDraft("original"))
            assertTrue(repository.save())
            val id =
                repository.notes
                    .first()
                    .single()
                    .id
            repository.replaceDraft(SavedNoteDraft("one", id))
            testScheduler.runCurrent()
            val next = SavedNoteDraft("two", id)
            repository.replaceDraft(next)
            testScheduler.runCurrent()
            assertEquals(next, repository.draft.value)
            assertNull(db.savedNotesDao().draft())
            testScheduler.advanceUntilIdle()
            assertEquals(next, db.savedNotesDao().draft())

            val latest = SavedNoteDraft("three", id)
            repository.replaceDraft(latest)
            repository.flushDraft()
            testScheduler.runCurrent()
            val reopened = openNotebook()
            assertEquals(latest, reopened.draft.value)
            reopened.replaceDraft(SavedNoteDraft("final", id))
            reopened.flushDraft()
            assertTrue(reopened.save())
            testScheduler.advanceUntilIdle()
            assertEquals(
                "final",
                reopened.notes
                    .first()
                    .single()
                    .text,
            )
            assertEquals(SavedNoteDraft(), openNotebook().draft.value)
        }

    @Test
    fun typingDuringCommitKeepsTheNewDraft() =
        runTest {
            lateinit var repository: SavedNotesRepository
            val replacement = SavedNoteDraft("next idea")
            repository =
                openNotebook(
                    AppClock {
                        repository.replaceDraft(replacement)
                        1000L
                    },
                )
            repository.replaceDraft(SavedNoteDraft("first idea"))
            assertTrue(repository.save())
            testScheduler.advanceUntilIdle()
            assertEquals(
                "first idea",
                repository.notes
                    .first()
                    .single()
                    .text,
            )
            assertEquals(replacement, repository.draft.value)
            assertEquals(replacement, openNotebook().draft.value)
        }

    @Test
    fun deletingOnlyRetiresMatchingEditsAndMissingTargetsAreNotRecreated() =
        runTest {
            val repository = openNotebook()
            repository.replaceDraft(SavedNoteDraft("first"))
            assertTrue(repository.save())
            repository.replaceDraft(SavedNoteDraft("second"))
            assertTrue(repository.save())
            val (second, first) = repository.notes.first()
            val edit = SavedNoteDraft("editing first", first.id)
            repository.replaceDraft(edit)
            repository.delete(second.id)
            assertEquals(edit, repository.draft.value)
            assertEquals(edit, openNotebook().draft.value)
            repository.replaceDraft(edit.copy(text = "still editing"))
            repository.delete(first.id)
            testScheduler.advanceUntilIdle()
            assertEquals(SavedNoteDraft(), repository.draft.value)
            assertNull(db.savedNotesDao().draft())

            repository.replaceDraft(edit)
            assertFalse(repository.save())
            assertTrue(repository.notes.first().isEmpty())
            assertEquals(edit, repository.draft.value)
        }

    @Test
    fun draftClearFailureRollsBackNoteAndAllowsRetry() =
        runTest {
            val repository = openNotebook()
            val pending = SavedNoteDraft("not lost")
            repository.replaceDraft(pending)
            testScheduler.advanceUntilIdle()
            val sqlite = db.openHelper.writableDatabase
            sqlite.execSQL(
                """CREATE TRIGGER reject_clear BEFORE DELETE ON saved_note_draft
                   BEGIN SELECT RAISE(ABORT, 'forced clear failure'); END""",
            )
            assertTrue(runCatching { repository.save() }.isFailure)
            assertTrue(repository.notes.first().isEmpty())
            assertEquals(pending, repository.draft.value)
            assertEquals(pending, openNotebook().draft.value)
            sqlite.execSQL("DROP TRIGGER reject_clear")
            assertTrue(repository.save())
            assertEquals(
                pending.text,
                repository.notes
                    .first()
                    .single()
                    .text,
            )
            assertNull(db.savedNotesDao().draft())
        }

    @Test
    fun activeScheduleMovesLiteralDraftToNotebookAtItsEffectiveTimeWithoutQueuingIrc() =
        runTest {
            val repository = openNotebook(AppClock { 1000L + testScheduler.currentTime })
            val text = "  /join #not-a-command\nSecond line  "
            repository.replaceDraft(SavedNoteDraft(text))
            assertEquals(
                SavedNoteScheduleResult.Saved,
                repository.scheduleDraft(checkNotNull(repository.draft.value), 2000L, "Europe/Paris"),
            )
            assertEquals(SavedNoteDraft(), repository.draft.value)
            val pending = repository.scheduled.first().single()
            assertEquals(2000L, pending.scheduledAt)
            assertEquals("Europe/Paris", pending.scheduledZoneId)

            val notebook = mutableListOf<List<SavedNote>>()
            val schedules = mutableListOf<List<SavedNote>>()
            backgroundScope.launch { repository.notes.toList(notebook) }
            backgroundScope.launch { repository.scheduled.toList(schedules) }
            backgroundScope.launch { repository.trackDueSchedules() }
            testScheduler.runCurrent()
            testScheduler.advanceTimeBy(999)
            testScheduler.runCurrent()
            assertEquals(listOf(emptyList<SavedNote>()), notebook)
            assertEquals(listOf(listOf(pending)), schedules)

            testScheduler.advanceTimeBy(1)
            testScheduler.runCurrent()
            assertEquals(listOf(pending.copy(createdAt = 2000L, scheduledAt = null, scheduledZoneId = null)), notebook.last())
            assertEquals(text, notebook.last().single().text)
            assertTrue(schedules.last().isEmpty())
            val ircQueue = db.scheduledMessageDao().observeAll().first()
            assertTrue(ircQueue.isEmpty())
        }

    @Test
    fun scheduleSurvivesDiskReopenAndAppearsOnceEvenIfNextOpenIsLate() =
        runTest {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val name = "notebook-schedule-${UUID.randomUUID()}"
            val builder =
                Room
                    .databaseBuilder(context, MotdDatabase::class.java, name)
                    .allowMainThreadQueries()
                    .setQueryExecutor(Runnable::run)
            var now = 1000L
            val clock = AppClock { now }
            val dueAt = 2000L

            suspend fun <T> openDisk(block: suspend (SavedNotesRepository) -> T): T {
                val database = builder.build()
                return try {
                    block(openNotebook(clock, database))
                } finally {
                    database.close()
                }
            }

            try {
                val id =
                    openDisk { repository ->
                        repository.replaceDraft(SavedNoteDraft("stored locally"))
                        repository.flushDraft()
                        testScheduler.advanceUntilIdle()
                        assertEquals(
                            SavedNoteScheduleResult.Saved,
                            repository.scheduleDraft(checkNotNull(repository.draft.value), dueAt, "UTC"),
                        )
                        repository.scheduled
                            .first()
                            .single()
                            .id
                    }
                val effective = SavedNote(id, "stored locally", dueAt, null)
                now = 3000L
                openDisk { repository ->
                    assertEquals(listOf(effective), repository.notes.first())
                    assertTrue(repository.scheduled.first().isEmpty())
                    assertEquals(SavedNoteDraft(), repository.draft.value)
                }
                now = 1500L
                openDisk { repository ->
                    assertEquals(listOf(effective), repository.notes.first())
                    assertTrue(repository.scheduled.first().isEmpty())
                }
            } finally {
                context.deleteDatabase(name)
            }
        }

    @Test
    fun reschedulingAndCancellingPendingNotesPreserveAnActiveNotebookEdit() =
        runTest {
            val repository = openNotebook()
            repository.replaceDraft(SavedNoteDraft("immediate"))
            assertTrue(repository.save())
            val immediate = repository.notes.first().single()
            val scheduled = SavedNoteDraft("pending")
            repository.replaceDraft(scheduled)
            assertEquals(SavedNoteScheduleResult.Saved, repository.scheduleDraft(scheduled, 2000L, "UTC"))
            val pending = repository.scheduled.first().single()

            val edit = SavedNoteDraft("under edit", immediate.id)
            repository.replaceDraft(edit)
            assertEquals(SavedNoteScheduleResult.DraftChanged, repository.scheduleDraft(edit, 3000L, "UTC"))
            assertEquals(SavedNoteScheduleResult.Saved, repository.reviseScheduled(pending, "/literal revised", 3000L, "Europe/Paris"))
            assertEquals(SavedNoteScheduleResult.EntryChanged, repository.cancelScheduled(pending))
            val revised = repository.scheduled.first().single()
            assertEquals(pending.copy(text = "/literal revised", scheduledAt = 3000L, scheduledZoneId = "Europe/Paris"), revised)
            assertEquals(SavedNoteScheduleResult.Saved, repository.cancelScheduled(revised))
            assertEquals(edit, repository.draft.value)
            assertEquals(listOf(immediate), repository.notes.first())
            assertTrue(repository.scheduled.first().isEmpty())
        }

    @Test
    fun failureToClearDraftRollsBackScheduleAndRetryCannotConsumeChangedText() =
        runTest {
            val repository = openNotebook()
            val submitted = SavedNoteDraft("keep this")
            repository.replaceDraft(submitted)
            testScheduler.advanceUntilIdle()
            val sqlite = db.openHelper.writableDatabase
            sqlite.execSQL(
                """CREATE TRIGGER reject_schedule_clear BEFORE DELETE ON saved_note_draft
                   BEGIN SELECT RAISE(ABORT, 'forced clear failure'); END""",
            )

            assertTrue(runCatching { repository.scheduleDraft(submitted, 2000L, "UTC") }.isFailure)
            assertTrue(repository.scheduled.first().isEmpty())
            assertEquals(submitted, openNotebook().draft.value)
            sqlite.execSQL("DROP TRIGGER reject_schedule_clear")

            val replacement = SavedNoteDraft("another idea")
            repository.replaceDraft(replacement)
            assertEquals(SavedNoteScheduleResult.DraftChanged, repository.scheduleDraft(submitted, 2000L, "UTC"))
            assertEquals(replacement, repository.draft.value)
            assertTrue(repository.scheduled.first().isEmpty())
        }

    @Test
    fun newDraftTypedDuringScheduleCommitIsKeptOnDisk() =
        runTest {
            lateinit var repository: SavedNotesRepository
            val submitted = SavedNoteDraft("schedule this")
            val replacement = SavedNoteDraft("keep this as a draft")
            repository =
                openNotebook(
                    AppClock {
                        repository.replaceDraft(replacement)
                        1000L
                    },
                )
            repository.replaceDraft(submitted)
            assertEquals(SavedNoteScheduleResult.Saved, repository.scheduleDraft(submitted, 2000L, "UTC"))
            assertEquals(replacement, openNotebook().draft.value)
            val scheduled = repository.scheduled.first().single()
            assertEquals(submitted.text, scheduled.text)
        }

    @Test
    fun rejectsBlankNotesAndBoundsDraftsWithoutSplittingSurrogates() =
        runTest {
            val repository = openNotebook()
            repository.replaceDraft(SavedNoteDraft(" \n\t"))
            assertFalse(repository.save())
            val pair = "\uD801\uDC37"
            val prefix = "a".repeat(SAVED_NOTE_MAX_LENGTH - 1)
            repository.replaceDraft(SavedNoteDraft(prefix + pair))
            assertEquals(prefix, repository.draft.value?.text)
            assertTrue(repository.save())
            assertEquals(
                prefix,
                repository.notes
                    .first()
                    .single()
                    .text,
            )
            val fits = prefix.dropLast(1) + pair
            repository.replaceDraft(SavedNoteDraft(fits + "more"))
            testScheduler.advanceUntilIdle()
            assertEquals(fits, openNotebook().draft.value?.text)
        }
}
