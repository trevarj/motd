package io.github.trevarj.motd.data.saved

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import androidx.room.withTransaction
import io.github.trevarj.motd.data.db.MotdDatabase
import io.github.trevarj.motd.di.AppClock
import io.github.trevarj.motd.di.ApplicationScope
import io.github.trevarj.motd.irc.format.plainIrcText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

internal const val SAVED_NOTE_MAX_LENGTH = 16384
private const val DRAFT_DELAY_MS = 300L

@Entity(tableName = "saved_notes", indices = [Index(value = ["createdAt"])])
internal data class SavedNote(
    @PrimaryKey val id: String,
    val text: String,
    val createdAt: Long,
    val editedAt: Long?,
    val scheduledAt: Long? = null,
    val scheduledZoneId: String? = null,
)

internal enum class SavedNoteScheduleResult { Saved, DraftChanged, EntryChanged, Past }

internal data class SavedNoteDraft(
    val text: String = "",
    val editingId: String? = null,
)

@Entity(tableName = "saved_note_draft")
internal class SavedNoteDraftEntity(
    @Embedded val draft: SavedNoteDraft,
    @PrimaryKey val id: Int = 1,
)

@Dao
internal interface SavedNotesDao {
    @Query("SELECT * FROM saved_notes WHERE scheduledAt IS NULL ORDER BY createdAt DESC")
    fun observe(): Flow<List<SavedNote>>

    @Query("SELECT * FROM saved_notes WHERE scheduledAt IS NOT NULL ORDER BY scheduledAt, createdAt")
    fun observeScheduled(): Flow<List<SavedNote>>

    @Query("SELECT MIN(scheduledAt) FROM saved_notes")
    fun observeNextSchedule(): Flow<Long?>

    @Query("UPDATE saved_notes SET createdAt = scheduledAt, scheduledAt = NULL, scheduledZoneId = NULL WHERE scheduledAt <= :now")
    suspend fun materializeDue(now: Long)

    @Query("SELECT MAX(createdAt) FROM saved_notes WHERE scheduledAt IS NULL")
    suspend fun latestCreation(): Long?

    @Insert
    suspend fun insert(note: SavedNote)

    @Query(
        """UPDATE saved_notes SET text = :text,
           editedAt = CASE WHEN text = :text THEN editedAt ELSE MAX(:now, COALESCE(editedAt, createdAt) + 1) END
           WHERE id = :id AND scheduledAt IS NULL""",
    )
    suspend fun edit(
        id: String,
        text: String,
        now: Long,
    ): Int

    @Query("DELETE FROM saved_notes WHERE id = :id AND scheduledAt IS NULL")
    suspend fun delete(id: String)

    @Query(
        """UPDATE saved_notes SET text = :text, scheduledAt = :dueAt, scheduledZoneId = :zoneId
           WHERE id = :id AND text = :expectedText AND scheduledAt = :expectedTime AND scheduledZoneId IS :expectedZone
           AND scheduledAt > :now""",
    )
    suspend fun reviseSchedule(
        id: String,
        expectedText: String,
        expectedTime: Long,
        expectedZone: String?,
        text: String,
        dueAt: Long,
        zoneId: String,
        now: Long,
    ): Int

    @Query(
        """DELETE FROM saved_notes
           WHERE id = :id AND text = :expectedText AND scheduledAt = :expectedTime AND scheduledZoneId IS :expectedZone
           AND scheduledAt > :now""",
    )
    suspend fun cancelSchedule(
        id: String,
        expectedText: String,
        expectedTime: Long,
        expectedZone: String?,
        now: Long,
    ): Int

    @Query("SELECT text, editingId FROM saved_note_draft WHERE id = 1")
    suspend fun draft(): SavedNoteDraft?

    @Upsert
    suspend fun upsertDraft(entity: SavedNoteDraftEntity)

    @Query("DELETE FROM saved_note_draft WHERE id = 1")
    suspend fun clearDraft()
}

private val EMPTY_DRAFT = SavedNoteDraft()

@Singleton
internal class SavedNotesRepository
    @Inject
    constructor(
        private val db: MotdDatabase,
        private val clock: AppClock,
        @ApplicationScope private val scope: CoroutineScope,
    ) {
        private val dao = db.savedNotesDao()
        private val writes = Mutex()
        private val current = MutableStateFlow<SavedNoteDraft?>(null)
        private var stored = EMPTY_DRAFT
        private var debounce: Job? = null

        val notes: Flow<List<SavedNote>> = dao.observe().onStart { materializeDue() }.distinctUntilChanged()
        val scheduled: Flow<List<SavedNote>> = dao.observeScheduled().onStart { materializeDue() }.distinctUntilChanged()
        val draft: StateFlow<SavedNoteDraft?> = current.asStateFlow()

        private suspend fun materializeDue() = write { dao.materializeDue(clock.nowMillis()) }

        suspend fun trackDueSchedules() {
            dao.observeNextSchedule().distinctUntilChanged().collectLatest { next ->
                if (next == null) return@collectLatest
                while (true) {
                    val remaining = next - clock.nowMillis()
                    if (remaining <= 0) {
                        val applied =
                            write {
                                val now = clock.nowMillis()
                                if (next > now) return@write false
                                dao.materializeDue(now)
                                true
                            }
                        if (applied) break
                    } else {
                        delay(remaining)
                    }
                }
            }
        }

        init {
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                writes.withLock {
                    stored = dao.draft() ?: EMPTY_DRAFT
                    current.compareAndSet(null, stored)
                }
            }
        }

        @Synchronized
        fun replaceDraft(draft: SavedNoteDraft) {
            val next = draft.bounded()
            if (next == current.value) return
            current.value = next
            debounce?.cancel()
            debounce =
                scope.launch {
                    delay(DRAFT_DELAY_MS)
                    persistDraft()
                }
        }

        @Synchronized
        fun flushDraft() {
            debounce?.cancel()
            scope.launch { persistDraft() }
        }

        private suspend fun persistDraft() =
            write {
                val latest = current.value ?: return@write
                writeDraft(latest)
                stored = latest
            }

        private suspend fun writeDraft(next: SavedNoteDraft) {
            if (next == stored) return
            if (next == EMPTY_DRAFT) dao.clearDraft() else dao.upsertDraft(SavedNoteDraftEntity(next))
        }

        suspend fun save(onSaved: (String) -> Unit = {}): Boolean {
            val submitted = current.value ?: return false
            if (submitted.text.isBlank()) return false
            val savedId =
                write {
                    if (current.value !== submitted) return@write null
                    val id =
                        db.withTransaction {
                            val now = clock.nowMillis()
                            val target = submitted.editingId
                            val id = target ?: UUID.randomUUID().toString()
                            if (target == null) {
                                val createdAt = dao.latestCreation()?.let { maxOf(now, it + 1) } ?: now
                                dao.insert(SavedNote(id, submitted.text, createdAt, null))
                            } else if (dao.edit(target, submitted.text, now) == 0) {
                                return@withTransaction null
                            }
                            writeDraft(EMPTY_DRAFT)
                            id
                        } ?: return@write null
                    stored = EMPTY_DRAFT
                    current.compareAndSet(submitted, EMPTY_DRAFT)
                    id
                } ?: return false
            onSaved(savedId)
            return true
        }

        suspend fun scheduleDraft(
            submitted: SavedNoteDraft,
            dueAt: Long,
            zoneId: String,
        ): SavedNoteScheduleResult =
            write {
                if (current.value !== submitted || submitted.editingId != null || plainIrcText(submitted.text).isBlank()) {
                    return@write SavedNoteScheduleResult.DraftChanged
                }
                val remaining =
                    db.withTransaction {
                        val now = clock.nowMillis()
                        if (dueAt <= now) return@withTransaction null
                        dao.insert(SavedNote(UUID.randomUUID().toString(), submitted.text, now, null, dueAt, zoneId))
                        val latest = checkNotNull(current.value)
                        val remaining = if (latest === submitted) EMPTY_DRAFT else latest
                        writeDraft(remaining)
                        remaining
                    } ?: return@write SavedNoteScheduleResult.Past
                stored = remaining
                if (remaining == EMPTY_DRAFT) current.compareAndSet(submitted, EMPTY_DRAFT)
                SavedNoteScheduleResult.Saved
            }

        suspend fun reviseScheduled(
            expected: SavedNote,
            text: String,
            dueAt: Long,
            zoneId: String,
        ): SavedNoteScheduleResult =
            write {
                val expectedTime = checkNotNull(expected.scheduledAt)
                val now = clock.nowMillis()
                if (dueAt <= now) return@write SavedNoteScheduleResult.Past
                if (plainIrcText(text).isBlank() || text.length > SAVED_NOTE_MAX_LENGTH ||
                    dao.reviseSchedule(expected.id, expected.text, expectedTime, expected.scheduledZoneId, text, dueAt, zoneId, now) == 0
                ) {
                    return@write SavedNoteScheduleResult.EntryChanged
                }
                SavedNoteScheduleResult.Saved
            }

        suspend fun cancelScheduled(expected: SavedNote): SavedNoteScheduleResult =
            write {
                val expectedTime = checkNotNull(expected.scheduledAt)
                if (dao.cancelSchedule(expected.id, expected.text, expectedTime, expected.scheduledZoneId, clock.nowMillis()) == 0) {
                    SavedNoteScheduleResult.EntryChanged
                } else {
                    SavedNoteScheduleResult.Saved
                }
            }

        suspend fun delete(id: String) =
            write {
                val remaining = checkNotNull(current.value).unlessEditing(id)
                db.withTransaction {
                    dao.delete(id)
                    writeDraft(remaining)
                }
                stored = remaining
                current.update { it?.unlessEditing(id) }
            }

        private suspend fun <T> write(block: suspend () -> T): T = writes.withLock { withContext(NonCancellable) { block() } }
    }

private fun SavedNoteDraft.unlessEditing(id: String): SavedNoteDraft = if (editingId == id) EMPTY_DRAFT else this

private fun SavedNoteDraft.bounded(): SavedNoteDraft {
    if (text.length <= SAVED_NOTE_MAX_LENGTH) return this
    val end = if (text[SAVED_NOTE_MAX_LENGTH - 1].isHighSurrogate()) SAVED_NOTE_MAX_LENGTH - 1 else SAVED_NOTE_MAX_LENGTH
    return copy(text = text.substring(0, end))
}
