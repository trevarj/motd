package io.github.trevarj.motd.data.saved

import android.content.Context
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.withTransaction
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.trevarj.motd.R
import io.github.trevarj.motd.audio.AudioAttachment
import io.github.trevarj.motd.audio.AudioWaveform
import io.github.trevarj.motd.audio.CompletedVoiceRecording
import io.github.trevarj.motd.data.db.MotdDatabase
import io.github.trevarj.motd.di.AppClock
import io.github.trevarj.motd.di.IoDispatcher
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Entity(tableName = "saved_voice_notes", indices = [Index(value = ["createdAt"])])
internal data class SavedVoiceNote(
    @PrimaryKey val id: String,
    val createdAt: Long,
    val extension: String,
    val durationMs: Long,
    val mimeType: String,
    val sizeBytes: Long,
    val waveformEncoded: String?,
)

@Dao
internal interface SavedVoiceNotesDao {
    @Query("SELECT * FROM saved_voice_notes ORDER BY createdAt DESC, id DESC")
    fun observe(): Flow<List<SavedVoiceNote>>

    @Insert
    suspend fun insert(note: SavedVoiceNote)

    @Query("DELETE FROM saved_voice_notes WHERE id = :id")
    suspend fun delete(id: String): Int
}

@Singleton
internal class SavedVoiceNotesRepository
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val db: MotdDatabase,
        private val clock: AppClock,
        @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    ) {
        private val dao = db.savedVoiceNotesDao()
        private val directory = File(context.noBackupFilesDir, "saved-voice-notes")

        val notes: Flow<List<SavedVoiceNote>> = dao.observe()

        suspend fun save(recording: CompletedVoiceRecording): SavedVoiceNote {
            currentCoroutineContext().ensureActive()
            val extension = "." + recording.extension.removePrefix(".").lowercase(Locale.ROOT)
            require(SAFE_EXTENSION.matches(extension)) { "Invalid voice recording extension" }
            // Once started, finish or roll back publication even if the notebook leaves composition.
            return withContext(NonCancellable) {
                withContext(ioDispatcher) {
                    val id = UUID.randomUUID().toString()
                    val createdAt = clock.nowMillis()
                    val target = File(directory, id + extension).toPath()
                    Files.createDirectories(directory.toPath())
                    val staging = Files.createTempFile(directory.toPath(), "$id-", ".part")
                    var published = false
                    try {
                        val size =
                            recording.file.inputStream().use { input ->
                                staging.toFile().outputStream().use { output ->
                                    input.copyTo(output).also { output.fd.sync() }
                                }
                            }
                        if (size == 0L) throw IOException("Voice recording is empty")
                        val note =
                            SavedVoiceNote(
                                id = id,
                                createdAt = createdAt,
                                extension = extension,
                                durationMs = recording.durationMs,
                                mimeType = recording.mimeType,
                                sizeBytes = size,
                                waveformEncoded = recording.waveform.encode(),
                            )
                        Files.move(staging, target, StandardCopyOption.ATOMIC_MOVE)
                        published = true
                        dao.insert(note)
                        note
                    } catch (failure: Throwable) {
                        runCatching { Files.deleteIfExists(if (published) target else staging) }
                            .exceptionOrNull()
                            ?.let(failure::addSuppressed)
                        throw failure
                    }
                }
            }
        }

        fun attachment(note: SavedVoiceNote): AudioAttachment =
            AudioAttachment(
                url = media(note).toURI().toASCIIString(),
                title = context.getString(R.string.voice_message_title),
                mimeType = note.mimeType,
                durationMs = note.durationMs,
                sizeBytes = note.sizeBytes,
                voice = true,
                waveform = note.waveformEncoded?.let(AudioWaveform::decode),
            )

        suspend fun delete(note: SavedVoiceNote) {
            currentCoroutineContext().ensureActive()
            withContext(NonCancellable) {
                // If unlinking fails, roll back the row deletion so the user can retry. If the file
                // is already missing, the stale row can still be removed.
                db.withTransaction<Unit> {
                    if (dao.delete(note.id) != 0) {
                        withContext(ioDispatcher) { Files.deleteIfExists(media(note).toPath()) }
                    }
                }
            }
        }

        private fun media(note: SavedVoiceNote): File = File(directory, note.id + note.extension)

        private companion object {
            val SAFE_EXTENSION = Regex("\\.[a-z0-9]{1,8}")
        }
    }
