package io.github.trevarj.motd.data.saved

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.github.trevarj.motd.audio.AudioWaveform
import io.github.trevarj.motd.audio.CompletedVoiceRecording
import io.github.trevarj.motd.data.db.MotdDatabase
import io.github.trevarj.motd.di.AppClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.IOException
import java.net.URI

@RunWith(RobolectricTestRunner::class)
class SavedVoiceNotesRepositoryTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private var db: MotdDatabase? = null
    private var audioDirectory: File? = null

    @Before
    fun setUp() {
        openDb()
    }

    @After
    fun tearDown() {
        db?.close()
        context.deleteDatabase(DB_NAME)
        audioDirectory?.deleteRecursively()
    }

    @Test
    fun savedAudioAndPlaybackMetadataSurviveDatabaseAndRepositoryReopen() =
        runTest {
            val recording = recording()
            val originalBytes = recording.file.readBytes()
            val repository = repository()
            val saved = repository.save(recording)
            val savedFile = audioFile(repository, saved)
            assertEquals(context.noBackupFilesDir.canonicalFile, savedFile.parentFile.parentFile.canonicalFile)
            assertArrayEquals(originalBytes, recording.file.readBytes())
            // The capture owner is free to remove its staged recording immediately.
            assertTrue(recording.file.delete())

            db?.close()
            openDb()
            val reopened = repository()
            val restored = reopened.notes.first().single()
            val attachment = reopened.attachment(restored)
            assertEquals(saved.id, restored.id)
            assertEquals(1234L, restored.createdAt)
            assertEquals("ogg", savedFile.extension)
            assertEquals(recording.durationMs, attachment.durationMs)
            assertEquals(recording.mimeType, attachment.mimeType)
            assertEquals(originalBytes.size.toLong(), attachment.sizeBytes)
            assertEquals(recording.waveform, attachment.waveform)
            assertTrue(attachment.voice)
            assertArrayEquals(originalBytes, audioFile(reopened, restored).readBytes())

            reopened.delete(restored)
            assertTrue(reopened.notes.first().isEmpty())
            assertFalse(savedFile.exists())
        }

    @Test
    fun failedPublicationLeavesNoNewMediaAndDoesNotConsumeTheRecording() =
        runTest {
            val repository = repository()
            val existing = repository.save(recording())
            val existingFile = audioFile(repository, existing)
            val next = recording(extension = ".m4a", mimeType = "audio/mp4")
            val bytes = next.file.readBytes()
            assertTrue(runCatching { repository.save(next.copy(extension = "../outside")) }.exceptionOrNull() is IllegalArgumentException)
            assertTrue(runCatching { repository.save(next.copy(file = temporaryFolder.newFile())) }.exceptionOrNull() is IOException)

            checkNotNull(db).openHelper.writableDatabase.execSQL(
                """CREATE TRIGGER reject_voice_note BEFORE INSERT ON saved_voice_notes
                    BEGIN SELECT RAISE(ABORT, 'reject voice note'); END""",
            )
            val failure = runCatching { repository.save(next) }.exceptionOrNull()
            assertTrue(failure?.message.orEmpty().contains("reject voice note"))
            assertEquals(listOf(existing), repository.notes.first())
            assertEquals(listOf(existingFile.name), existingFile.parentFile.list()?.toList())
            assertArrayEquals(bytes, next.file.readBytes())
        }

    @Test
    fun failedUnlinkPreservesTheNoteAndAllowsDeletionToBeRetried() =
        runTest {
            val repository = repository()
            val saved = repository.save(recording())
            val audioFile = audioFile(repository, saved)
            val bytes = audioFile.readBytes()
            assertTrue(audioFile.delete())
            assertTrue(audioFile.mkdir())
            File(audioFile, "occupied").writeText("blocks unlink")

            assertTrue(runCatching { repository.delete(saved) }.exceptionOrNull() is IOException)
            assertEquals(listOf(saved), repository.notes.first())

            assertTrue(audioFile.deleteRecursively())
            audioFile.writeBytes(bytes)
            repository.delete(saved)
            assertTrue(repository.notes.first().isEmpty())
            assertFalse(audioFile.exists())
        }

    private fun openDb() {
        db = Room.databaseBuilder(context, MotdDatabase::class.java, DB_NAME).allowMainThreadQueries().build()
    }

    private fun repository(): SavedVoiceNotesRepository = SavedVoiceNotesRepository(context, checkNotNull(db), AppClock { 1234L }, Dispatchers.IO)

    private fun audioFile(
        repository: SavedVoiceNotesRepository,
        note: SavedVoiceNote,
    ): File = File(URI(repository.attachment(note).url)).also { audioDirectory = it.parentFile }

    private fun recording(
        extension: String = ".OGG",
        mimeType: String = "audio/ogg",
    ): CompletedVoiceRecording {
        val data = byteArrayOf(123, 14, 8, 92)
        val file = temporaryFolder.newFile().also { it.writeBytes(data) }
        return CompletedVoiceRecording(file, 2350L, mimeType, extension, data.size.toLong(), AudioWaveform(listOf(0, 15, 2, 31)))
    }

    private companion object {
        const val DB_NAME = "saved-voice-notes-test.db"
    }
}
