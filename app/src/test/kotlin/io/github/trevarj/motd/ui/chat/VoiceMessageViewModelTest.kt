package io.github.trevarj.motd.ui.chat

import android.content.Context
import android.os.SystemClock
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import io.github.trevarj.motd.R
import io.github.trevarj.motd.ai.AiExecutionUnavailableException
import io.github.trevarj.motd.ai.AiFeature
import io.github.trevarj.motd.ai.AiFeatureAssignment
import io.github.trevarj.motd.ai.AiLabsState
import io.github.trevarj.motd.ai.AiModelCapability
import io.github.trevarj.motd.ai.AiModelFormat
import io.github.trevarj.motd.ai.AiModelMetadata
import io.github.trevarj.motd.ai.AiModelRecord
import io.github.trevarj.motd.ai.AiRuntimeException
import io.github.trevarj.motd.ai.AiRuntimeFailure
import io.github.trevarj.motd.ai.AiTranscriptionRequest
import io.github.trevarj.motd.ai.AiTranscriptionSettingsRecord
import io.github.trevarj.motd.ai.MAX_TRANSCRIPT_BYTES
import io.github.trevarj.motd.ai.TranscriptionSettings
import io.github.trevarj.motd.audio.ActiveVoiceRecording
import io.github.trevarj.motd.audio.AudioActivityTracker
import io.github.trevarj.motd.audio.AudioAttachment
import io.github.trevarj.motd.audio.AudioCacheStatus
import io.github.trevarj.motd.audio.AudioInputException
import io.github.trevarj.motd.audio.AudioInputFailureKind
import io.github.trevarj.motd.audio.AudioPlaybackController
import io.github.trevarj.motd.audio.AudioPlaybackOrigin
import io.github.trevarj.motd.audio.AudioPlaybackRequest
import io.github.trevarj.motd.audio.AudioPlaybackState
import io.github.trevarj.motd.audio.AudioWaveform
import io.github.trevarj.motd.audio.CompletedVoiceRecording
import io.github.trevarj.motd.audio.LocalAudioLease
import io.github.trevarj.motd.audio.LocalPcmAudioLease
import io.github.trevarj.motd.audio.PcmAudioException
import io.github.trevarj.motd.audio.PcmAudioFailureKind
import io.github.trevarj.motd.audio.VoiceConfig
import io.github.trevarj.motd.audio.VoiceInputMode
import io.github.trevarj.motd.audio.VoiceMessageSender
import io.github.trevarj.motd.audio.VoicePrefs
import io.github.trevarj.motd.audio.VoiceRecorder
import io.github.trevarj.motd.audio.VoiceRecordingProfile
import io.github.trevarj.motd.audio.VoiceSendProgress
import io.github.trevarj.motd.audio.VoiceSendRequest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.IOException
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class VoiceMessageViewModelTest {
    private val viewModels = ViewModelStore()
    private val viewModelJobs = mutableListOf<Job>()

    @Test
    fun `reader is stopped before recording starts even when microphone startup fails`() =
        voiceTest {
            val tracker = AudioActivityTracker()
            var speechActive = true
            tracker.stopIncomingReading = { speechActive = false }
            val recorder =
                object : VoiceRecorder by FakeRecorder {
                    override fun start(
                        profile: VoiceRecordingProfile,
                        nowMs: Long,
                    ): ActiveVoiceRecording {
                        assertFalse("Speech overlapped recorder startup before the recording flag", speechActive)
                        assertFalse(tracker.recording.value)
                        throw IOException("microphone busy")
                    }
                }
            val vm = fixture(Harness(), recorder = recorder, activityTracker = tracker)
            vm.startRecording(false)
            assertFalse(speechActive)
            assertFalse(tracker.recording.value)
            assertNull(vm.state.value.recording)
            assertNotNull(vm.state.value.error)
        }

    @Test
    fun `cancelling after a failed start cannot interrupt another capture session`() =
        voiceTest {
            val recorder = RecordingRecorder()
            val tracker = AudioActivityTracker()
            val owner = fixture(Harness(), recorder = recorder, activityTracker = tracker)
            val another = fixture(Harness(), recorder = recorder, activityTracker = tracker)

            owner.startRecording(locked = true)
            another.startRecording(locked = true)
            assertNotNull(another.state.value.error)
            assertNull(another.state.value.recording)
            another.cancelRecording()

            assertTrue(tracker.recording.value)
            owner.stopRecording()
            assertTrue(requireNotNull(owner.state.value.staged).file.exists())
            assertFalse(tracker.recording.value)
        }

    @Test
    fun `successful voice capture remembers its mode without replacing an earlier mode on a microphone failure`() =
        voiceTest {
            val prefs = VoicePrefs(ApplicationProvider.getApplicationContext<Context>())
            prefs.rememberInputMode(VoiceInputMode.DICTATION)
            val unavailable =
                object : VoiceRecorder by FakeRecorder {
                    override fun start(
                        profile: VoiceRecordingProfile,
                        nowMs: Long,
                    ): ActiveVoiceRecording = throw IOException("microphone busy")
                }
            val failed = fixture(Harness(), recorder = unavailable)
            failed.startRecording(locked = true)
            runCurrent()
            assertNull(failed.state.value.recording)
            assertEquals(VoiceInputMode.DICTATION, prefs.lastInputMode.first())

            val opened = fixture(Harness(), recorder = RecordingRecorder())
            opened.startRecording(locked = true)
            assertTrue(requireNotNull(opened.state.value.recording).locked)
            assertEquals(VoiceInputMode.MESSAGE, prefs.lastInputMode.first { it == VoiceInputMode.MESSAGE })
            opened.cancelRecording()
        }

    @Test
    fun `live peaks stay local to the recording across lock and timer changes`() =
        voiceTest {
            var reads = 0
            val samples = listOf(12_000, 0, null, 24_000)
            val recorder =
                object : VoiceRecorder by RecordingRecorder() {
                    override fun currentAmplitude(): Int? = samples[reads++]
                }
            val vm = fixture(Harness(), recorder = recorder)
            vm.startRecording(locked = false)
            val initial = vm.state.value
            val signal = requireNotNull(initial.recording).amplitudes
            val levels = mutableListOf<Int>()
            backgroundScope.launch { signal.toList(levels) }
            advanceTimeBy(150)
            runCurrent()
            assertEquals(listOf(12_000, 0, 0), levels)
            assertSame(initial, vm.state.value)

            vm.lockRecording()
            assertTrue(requireNotNull(vm.state.value.recording).locked)
            assertSame(signal, requireNotNull(vm.state.value.recording).amplitudes)
            SystemClock.sleep(1_000)
            advanceTimeBy(50)
            runCurrent()
            val timed = requireNotNull(vm.state.value.recording)
            assertEquals(1_000L, timed.elapsedMs)
            assertTrue(timed.locked)
            assertSame(signal, timed.amplitudes)
            assertEquals(listOf(12_000, 0, 0, 24_000), levels)

            vm.cancelRecording()
            advanceTimeBy(250)
            runCurrent()
            assertEquals(4, reads)
            assertEquals(4, levels.size)
            vm.startRecording(locked = true)
            assertNotSame(signal, requireNotNull(vm.state.value.recording).amplitudes)
            vm.cancelRecording()
        }

    @Test
    fun `send is busy before preparation reports progress and ignores duplicate sends`() =
        voiceTest {
            val preparing = CompletableDeferred<Unit>()
            val releasePreparation = CompletableDeferred<Unit>()
            var sends = 0
            var uploads = 0
            var messages = 0
            val sender =
                object : VoiceMessageSender {
                    override fun send(request: VoiceSendRequest): Flow<VoiceSendProgress> =
                        flow {
                            sends++
                            preparing.complete(Unit)
                            releasePreparation.await()
                            uploads++
                            emit(VoiceSendProgress.Uploading(1, 1))
                            messages++
                            emit(VoiceSendProgress.Complete("https://files.test/voice.ogg"))
                        }
                }
            val vm = fixture(Harness(), recorder = RecordingRecorder(), sender = sender)
            vm.startRecording(locked = true)
            vm.stopRecording()
            val staged = requireNotNull(vm.state.value.staged)

            vm.send()
            assertTrue(vm.state.value.sending)
            assertNull(vm.state.value.progress)
            assertEquals(0, sends)
            vm.send()
            runCurrent()

            assertTrue(preparing.isCompleted)
            assertTrue(vm.state.value.sending)
            assertNull(vm.state.value.progress)
            assertTrue(staged.file.exists())
            vm.send()
            runCurrent()
            assertEquals(1, sends)
            assertEquals(0, uploads)
            assertEquals(0, messages)

            releasePreparation.complete(Unit)
            runCurrent()

            assertEquals(1, uploads)
            assertEquals(1, messages)
            assertTrue(vm.state.value.uploadAccepted)
            assertFalse(vm.state.value.sending)
            assertNull(vm.state.value.progress)
            assertNull(vm.state.value.staged)
            assertFalse(staged.file.exists())
        }

    @Test
    fun `delete cancels queued and preparing sends before removing the recording`() =
        voiceTest {
            for (startPreparation in listOf(false, true)) {
                val releasePreparation = CompletableDeferred<Unit>()
                var owner: Job? = null
                var sends = 0
                var uploads = 0
                var messages = 0
                var cleanedUp = false
                lateinit var source: File
                val playback =
                    object : AudioPlaybackController by FakePlaybackController() {
                        override fun dismiss(itemId: String) {
                            if (startPreparation) assertTrue(requireNotNull(owner).isCancelled)
                            assertTrue("Cancellation must precede source removal", source.exists())
                        }
                    }
                val sender =
                    object : VoiceMessageSender {
                        override fun send(request: VoiceSendRequest): Flow<VoiceSendProgress> =
                            flow {
                                sends++
                                owner = currentCoroutineContext()[Job]
                                try {
                                    releasePreparation.await()
                                    uploads++
                                    emit(VoiceSendProgress.Uploading(1, 1))
                                    messages++
                                    emit(VoiceSendProgress.Complete("https://files.test/voice.ogg"))
                                } finally {
                                    cleanedUp = true
                                }
                            }
                    }
                val vm = fixture(Harness(), recorder = RecordingRecorder(), sender = sender, playback = playback)
                vm.startRecording(locked = true)
                vm.stopRecording()
                source = requireNotNull(vm.state.value.staged).file
                vm.send()
                if (startPreparation) runCurrent()
                assertTrue(vm.state.value.sending)
                assertNull(vm.state.value.progress)
                assertEquals(if (startPreparation) 1 else 0, sends)

                vm.deleteStaged()
                assertFalse(vm.state.value.uploadAccepted)
                assertFalse(source.exists())
                assertNull(vm.state.value.staged)
                assertFalse(vm.state.value.sending)
                assertNull(vm.state.value.progress)
                releasePreparation.complete(Unit)
                runCurrent()

                assertEquals(if (startPreparation) 1 else 0, sends)
                assertEquals(startPreparation, cleanedUp)
                assertEquals(0, uploads)
                assertEquals(0, messages)
                assertNull(vm.state.value.error)
            }
        }

    @Test
    fun `cancelled send cleanup cannot clear a newer recordings send state`() =
        voiceTest {
            val cleanupStarted = CompletableDeferred<Unit>()
            val releaseCleanup = CompletableDeferred<Unit>()
            val releaseNewUpload = CompletableDeferred<Unit>()
            var sends = 0
            val sender =
                object : VoiceMessageSender {
                    override fun send(request: VoiceSendRequest): Flow<VoiceSendProgress> =
                        flow {
                            sends++
                            if (sends == 1) {
                                try {
                                    awaitCancellation()
                                } finally {
                                    withContext(NonCancellable) {
                                        cleanupStarted.complete(Unit)
                                        releaseCleanup.await()
                                        throw IOException("Cancelled preparation failed")
                                    }
                                }
                            } else {
                                emit(VoiceSendProgress.Uploading(5, 10))
                                releaseNewUpload.await()
                                emit(VoiceSendProgress.Complete("https://files.test/new.ogg"))
                            }
                        }
                }
            val vm = fixture(Harness(), recorder = RecordingRecorder(), sender = sender)
            vm.startRecording(locked = true)
            vm.stopRecording()
            vm.send()
            runCurrent()
            assertEquals(1, sends)
            vm.deleteStaged()
            runCurrent()
            assertTrue(cleanupStarted.isCompleted)

            vm.startRecording(locked = true)
            vm.stopRecording()
            val staged = requireNotNull(vm.state.value.staged)
            vm.send()
            runCurrent()
            assertEquals(2, sends)
            assertTrue(vm.state.value.sending)
            assertEquals(VoiceSendProgress.Uploading(5, 10), vm.state.value.progress)

            releaseCleanup.complete(Unit)
            runCurrent()

            assertTrue(vm.state.value.sending)
            assertEquals(VoiceSendProgress.Uploading(5, 10), vm.state.value.progress)
            assertEquals(staged, vm.state.value.staged)
            assertTrue(staged.file.exists())
            assertNull(vm.state.value.error)
            releaseNewUpload.complete(Unit)
            runCurrent()
            assertFalse(vm.state.value.sending)
            assertNull(vm.state.value.staged)
            assertFalse(staged.file.exists())
        }

    @Test
    fun `preparation failure clears send busy and keeps the recording retryable`() =
        voiceTest {
            val releasePreparation = CompletableDeferred<Unit>()
            var sends = 0
            val sender =
                object : VoiceMessageSender {
                    override fun send(request: VoiceSendRequest): Flow<VoiceSendProgress> =
                        flow {
                            sends++
                            if (sends == 1) {
                                releasePreparation.await()
                                throw IOException("Preparation failed")
                            }
                            emit(VoiceSendProgress.Complete("https://files.test/retry.ogg"))
                        }
                }
            val vm = fixture(Harness(), recorder = RecordingRecorder(), sender = sender)
            vm.startRecording(locked = true)
            vm.stopRecording()
            val staged = requireNotNull(vm.state.value.staged)
            vm.send()
            runCurrent()
            assertEquals(1, sends)
            assertTrue(vm.state.value.sending)
            assertNull(vm.state.value.progress)

            releasePreparation.complete(Unit)
            runCurrent()

            assertFalse(vm.state.value.sending)
            assertNull(vm.state.value.progress)
            assertEquals(VoiceMessageError.Raw("Preparation failed"), vm.state.value.error)
            assertFalse(vm.state.value.uploadAccepted)
            assertEquals(staged, vm.state.value.staged)
            assertTrue(staged.file.exists())
            vm.send()
            assertTrue(vm.state.value.sending)
            assertNull(vm.state.value.error)
            runCurrent()
            assertEquals(2, sends)
            assertFalse(vm.state.value.sending)
            assertNull(vm.state.value.staged)
            assertFalse(staged.file.exists())
        }

    @Test
    fun `last upload byte cannot signal acceptance when IRC rejects the message`() =
        voiceTest {
            val response = CompletableDeferred<Unit>()
            val sender =
                object : VoiceMessageSender {
                    override fun send(request: VoiceSendRequest): Flow<VoiceSendProgress> =
                        flow {
                            emit(VoiceSendProgress.Uploading(20, 20))
                            response.await()
                            throw IOException("Rejected")
                        }
                }
            val vm = fixture(Harness(), recorder = RecordingRecorder(), sender = sender)
            vm.startRecording(locked = true)
            vm.stopRecording()
            val staged = requireNotNull(vm.state.value.staged)
            vm.send()
            runCurrent()
            assertEquals(VoiceSendProgress.Uploading(20, 20), vm.state.value.progress)
            assertFalse(vm.state.value.uploadAccepted)
            assertTrue(vm.state.value.sending)
            response.complete(Unit)
            runCurrent()
            assertEquals(VoiceMessageError.Raw("Rejected"), vm.state.value.error)
            assertEquals(staged, vm.state.value.staged)
            assertFalse(vm.state.value.uploadAccepted)
            assertFalse(vm.state.value.sending)
            vm.deleteStaged()
        }

    @Test
    fun `recording locks and sends with the configured encryption default`() =
        voiceTest {
            val sent = mutableListOf<VoiceSendRequest>()
            val sender =
                object : VoiceMessageSender {
                    override fun send(request: VoiceSendRequest): Flow<VoiceSendProgress> =
                        flow {
                            sent += request
                            emit(VoiceSendProgress.Complete("https://files.test/voice.ogg"))
                        }
                }
            val vm =
                fixture(
                    Harness(),
                    recorder = RecordingRecorder().apply { completedDurationMs = 900_999L },
                    sender = sender,
                    config = VoiceConfig(encryptionDefault = true),
                )

            vm.startRecording(locked = false)
            assertEquals(
                false,
                vm.state.value.recording
                    ?.locked,
            )
            vm.lockRecording()
            assertEquals(
                true,
                vm.state.value.recording
                    ?.locked,
            )
            vm.stopRecording()
            val note = requireNotNull(vm.state.value.staged)
            assertTrue(note.encrypted)
            vm.send()
            runCurrent()

            assertTrue(sent.single().encrypt)
            assertTrue(vm.state.value.uploadAccepted)
            assertNull(vm.state.value.staged)
            assertFalse(note.file.exists())
            vm.startRecording(locked = true)
            assertFalse(vm.state.value.uploadAccepted)
            vm.stopRecording()
            assertEquals(
                true,
                vm.state.value.staged
                    ?.encrypted,
            )
            vm.deleteStaged()
        }

    @Test
    fun `ordinary notes retain encryption preferences and full duration when sent`() =
        voiceTest {
            for ((encrypted, durationMs) in listOf(true to 1_000L, false to 901_000L)) {
                val sent = mutableListOf<VoiceSendRequest>()
                val sender =
                    object : VoiceMessageSender {
                        override fun send(request: VoiceSendRequest): Flow<VoiceSendProgress> =
                            flow {
                                sent += request
                                emit(VoiceSendProgress.Complete("https://files.test/voice.ogg"))
                            }
                    }
                val vm =
                    fixture(
                        Harness(),
                        recorder = RecordingRecorder().apply { completedDurationMs = durationMs },
                        sender = sender,
                        config = VoiceConfig(encryptionDefault = encrypted),
                    )
                vm.startRecording(locked = true)
                vm.stopRecording()
                val original = requireNotNull(vm.state.value.staged)

                vm.send()
                runCurrent()
                assertNull(vm.state.value.error)
                assertNull(vm.state.value.staged)
                assertEquals(1, sent.size)
                assertEquals(encrypted, sent.single().encrypt)
                assertEquals(durationMs, sent.single().durationMs)
                assertFalse(original.file.exists())
            }
        }

    @Test
    fun `recording auto stops at thirty minutes`() =
        voiceTest {
            val recorder = RecordingRecorder()
            val vm = fixture(Harness(), recorder = recorder, config = VoiceConfig(encryptionDefault = true))

            recorder.ageMs = 29 * 60_000L
            vm.startRecording(locked = true)
            recordingTick()
            assertNotNull(vm.state.value.recording)
            vm.cancelRecording()

            recorder.ageMs = 30 * 60_000L
            vm.startRecording(locked = true)
            recordingTick()
            assertNull(vm.state.value.recording)
            assertEquals(
                true,
                vm.state.value.staged
                    ?.encrypted,
            )
            vm.deleteStaged()
        }

    @Test
    fun `failed recording start can be retried with normal encryption and duration`() =
        voiceTest {
            val recorder = RecordingRecorder().apply { startFailure = IOException("Microphone unavailable") }
            val vm = fixture(Harness(), recorder = recorder, config = VoiceConfig(encryptionDefault = true))
            vm.startRecording(locked = true)
            assertNull(vm.state.value.recording)
            assertNotNull(vm.state.value.error)

            recorder.startFailure = null
            recorder.ageMs = 15 * 60_000L
            vm.startRecording(locked = true)
            recordingTick()
            assertNotNull(vm.state.value.recording)
            vm.stopRecording()
            assertEquals(
                true,
                vm.state.value.staged
                    ?.encrypted,
            )
            vm.deleteStaged()
        }

    @Test
    fun `cancel and too short stop allow another recording with normal encryption and duration`() =
        voiceTest {
            val recorder = RecordingRecorder()
            val vm = fixture(Harness(), recorder = recorder, config = VoiceConfig(encryptionDefault = true))
            for (cancel in listOf(true, false)) {
                recorder.ageMs = 0L
                vm.startRecording(locked = true)
                if (cancel) {
                    vm.cancelRecording()
                } else {
                    recorder.tooShort = true
                    vm.stopRecording()
                    recorder.tooShort = false
                }
                assertNull(vm.state.value.recording)
                assertNull(vm.state.value.staged)

                recorder.ageMs = 15 * 60_000L
                vm.startRecording(locked = true)
                recordingTick()
                assertNotNull(vm.state.value.recording)
                vm.stopRecording()
                assertEquals(
                    true,
                    vm.state.value.staged
                        ?.encrypted,
                )
                vm.deleteStaged()
            }
        }

    @Test
    fun `duplicate starts cannot change an active recording policy or replace a staged note`() =
        voiceTest {
            val recorder = RecordingRecorder().apply { ageMs = 15 * 60_000L }
            val vm = fixture(Harness(), recorder = recorder, config = VoiceConfig(encryptionDefault = true))
            vm.startRecording(locked = false)
            vm.startRecording(locked = true)
            recordingTick()
            assertEquals(
                false,
                vm.state.value.recording
                    ?.locked,
            )
            vm.stopRecording()
            val original = requireNotNull(vm.state.value.staged)
            assertTrue(original.encrypted)

            vm.startRecording(locked = true)
            assertNull(vm.state.value.recording)
            assertEquals(original, vm.state.value.staged)
            assertTrue(original.file.exists())
            vm.deleteStaged()
        }

    @Test
    fun `permission denial stays visible and granted recording stages on destination pause`() =
        voiceTest {
            val vm = fixture(Harness(), recorder = RecordingRecorder(), config = VoiceConfig(encryptionDefault = true))
            val permission =
                VoiceRecordingPermissionGate(
                    permissionGranted = { false },
                    onStart = vm::startRecording,
                    onDenied = vm::recordingPermissionDenied,
                )
            assertTrue(permission.start(locked = true))
            assertNull(vm.state.value.recording)
            permission.onPermissionResult(false)
            assertEquals(VoiceMessageError.Localized(R.string.voice_record_permission_denied), vm.state.value.error)
            assertNull(vm.state.value.recording)
            vm.clearError()

            assertTrue(permission.start(locked = true))
            permission.onPermissionResult(true)
            assertEquals(
                true,
                vm.state.value.recording
                    ?.locked,
            )
            val lifecycle =
                ChatForegroundLifecycleGate(
                    onResume = {},
                    onPause = vm::stopForBackground,
                )
            lifecycle.sync(true)
            lifecycle.onEvent(Lifecycle.Event.ON_PAUSE)
            val staged = requireNotNull(vm.state.value.staged)
            assertNull(vm.state.value.recording)
            assertTrue(staged.encrypted)
            lifecycle.onEvent(Lifecycle.Event.ON_STOP)
            lifecycle.dispose()
            assertEquals(staged, vm.state.value.staged)
            vm.deleteStaged()

            vm.startRecording(locked = true)
            vm.stopRecording()
            assertEquals(
                true,
                vm.state.value.staged
                    ?.encrypted,
            )
            vm.deleteStaged()
        }

    @Test
    fun `staged preview follows playback state and rejects a deleted recordings controls`() =
        voiceTest {
            val playback = FakePlaybackController()
            val vm = fixture(Harness(), recorder = RecordingRecorder(), playback = playback)
            vm.startRecording(locked = true)
            vm.stopRecording()
            val oldPreview = preview(requireNotNull(vm.state.value.staged))
            vm.toggleStagedPreview(oldPreview)
            assertTrue(vm.playbackState.value.playing)
            vm.seekStagedPreview(oldPreview, 500L)
            assertEquals(500L, vm.playbackState.value.positionMs)
            vm.deleteStaged()
            assertNull(vm.playbackState.value.activeId)

            vm.startRecording(locked = true)
            vm.stopRecording()
            val newPreview = preview(requireNotNull(vm.state.value.staged))
            vm.toggleStagedPreview(newPreview)
            vm.toggleStagedPreview(oldPreview)
            vm.seekStagedPreview(oldPreview, 900L)
            assertEquals(newPreview.playbackId, vm.playbackState.value.activeId)
            assertTrue(vm.playbackState.value.playing)
            assertEquals(0L, vm.playbackState.value.positionMs)
            vm.toggleStagedPreview(newPreview)
            assertFalse(vm.playbackState.value.playing)
            vm.deleteStaged()
        }

    @Test
    fun `linked OGG reaches transcription without voice metadata`() =
        voiceTest {
            val harness = Harness()
            val vm = fixture(harness)
            val attachment = AudioAttachment(url = "https://files.test/song.ogg")
            val request = request(attachment.url).copy(attachment = attachment)

            vm.transcribe(request)
            advanceUntilIdle()

            assertEquals(listOf(request), harness.materializedRequests)
            assertEquals(1, harness.nativeCalls)
            assertEquals(
                VoiceTranscriptState.Ready("transcribed", cached = false),
                vm.state.value.transcripts[attachment.playbackId],
            )
            assertTrue(harness.createdFiles.none(File::exists))
        }

    @Test
    fun `ordinary non OGG audio is rejected before materialization`() =
        voiceTest {
            val harness = Harness()
            val vm = fixture(harness)
            val attachment = AudioAttachment(url = "https://files.test/song.mp3")

            vm.transcribe(request(attachment.url).copy(attachment = attachment))
            advanceUntilIdle()

            assertEquals(
                VoiceTranscriptState.Failed(VoiceTranscriptFailureKind.INVALID_AUDIO),
                vm.state.value.transcripts[attachment.playbackId],
            )
            assertTrue(harness.materializedRequests.isEmpty())
            assertEquals(0, harness.nativeCalls)
        }

    @Test
    fun `known over limit media is rejected before fetching while an exact limit is accepted`() =
        voiceTest {
            val harness = Harness()
            val vm = fixture(harness)
            val note = request("https://files.test/long.opus")
            val exact = note.attachment.copy(durationMs = 900_000L, sizeBytes = 100L * 1024 * 1024)
            vm.transcribe(note.copy(attachment = exact.copy(durationMs = 900_001L)))
            advanceUntilIdle()
            assertEquals(
                VoiceTranscriptState.Failed(VoiceTranscriptFailureKind.AUDIO_TOO_LONG),
                vm.state.value.transcripts[exact.playbackId],
            )
            vm.transcribe(note.copy(attachment = exact.copy(sizeBytes = 100L * 1024 * 1024 + 1)))
            advanceUntilIdle()
            assertEquals(
                VoiceTranscriptState.Failed(VoiceTranscriptFailureKind.INPUT_TOO_LARGE),
                vm.state.value.transcripts[exact.playbackId],
            )
            assertTrue(harness.materializedRequests.isEmpty())
            vm.transcribe(note.copy(attachment = exact))
            advanceUntilIdle()
            assertEquals(listOf(note.copy(attachment = exact)), harness.materializedRequests)
            assertEquals(VoiceTranscriptState.Ready("transcribed", cached = false), vm.state.value.transcripts[exact.playbackId])
        }

    @Test
    fun `encrypted notes keep their request identity but cannot reuse or replace matching cleartext transcripts`() =
        voiceTest {
            val harness = Harness().apply { cachedText = "already local" }
            val vm = fixture(harness)
            val received = request("https://files.test/received.opus", eventId = 11, isSelf = false)
            val self = request("https://files.test/sent.opus#motd-key=stored", eventId = 12, isSelf = true)

            vm.transcribe(received)
            vm.transcribe(self)
            advanceUntilIdle()

            assertEquals(listOf(received, self), harness.materializedRequests)
            assertEquals(1, harness.cacheGets)
            assertEquals(1, harness.nativeCalls)
            assertTrue(harness.writtenTranscripts.isEmpty())
            assertEquals("already local", harness.cachedText)
            assertEquals(
                VoiceTranscriptState.Ready("already local", cached = true),
                vm.state.value.transcripts
                    .getValue(received.attachment.playbackId),
            )
            assertEquals(
                VoiceTranscriptState.Ready("transcribed", cached = false),
                vm.state.value.transcripts
                    .getValue(self.attachment.playbackId),
            )
            assertTrue(harness.createdFiles.none(File::exists))
        }

    @Test
    fun `an English Fast assignment does not reuse Whisper transcripts for the same English audio`() =
        voiceTest {
            val settings = TranscriptionSettings(language = "en", cpuThreads = 1)
            val whisper = readyLabs(settings = settings)
            val tinyAsr = readyLabs(modelId = "b".repeat(64), settings = settings, format = AiModelFormat.TINYASR_ENGLISH)
            val harness =
                Harness().apply {
                    labs.value = whisper
                    cacheValue = { key -> writtenTranscripts.lastOrNull { it.first == key }?.second }
                    transcriber = { modelId, _, _, _, _ ->
                        if (modelId == whisper.models.single().id) "Whisper result" else "English Fast result"
                    }
                }
            val vm = fixture(harness)
            val note = request("https://files.test/english.opus")
            val playbackId = note.attachment.playbackId

            vm.transcribe(note)
            advanceUntilIdle()
            assertEquals(VoiceTranscriptState.Ready("Whisper result", cached = false), vm.state.value.transcripts[playbackId])

            harness.labs.value = tinyAsr
            runCurrent()
            vm.transcribe(note)
            advanceUntilIdle()
            assertEquals(VoiceTranscriptState.Ready("English Fast result", cached = false), vm.state.value.transcripts[playbackId])

            harness.labs.value = whisper
            runCurrent()
            vm.transcribe(note)
            advanceUntilIdle()
            assertEquals(VoiceTranscriptState.Ready("Whisper result", cached = true), vm.state.value.transcripts[playbackId])
            assertEquals(2, harness.nativeCalls)
        }

    @Test
    fun `opting out bypasses reads writes and forced blank removal while retaining in memory results`() =
        voiceTest {
            val harness =
                Harness().apply {
                    labs.value = readyLabs().copy(cacheTranscripts = false)
                    cachedText = "prior"
                }
            val vm = fixture(harness)
            val note = request("https://files.test/uncached.opus")
            vm.transcribe(note)
            advanceUntilIdle()
            assertEquals(VoiceTranscriptState.Ready("transcribed", cached = false), vm.state.value.transcripts[note.attachment.playbackId])
            harness.transcriber = { _, _, _, _, _ -> "" }
            vm.transcribe(note, force = true)
            advanceUntilIdle()
            assertEquals(VoiceTranscriptState.Ready("", cached = false), vm.state.value.transcripts[note.attachment.playbackId])
            assertEquals(0, harness.cacheGets)
            assertTrue(harness.writtenTranscripts.isEmpty())
            assertTrue(harness.removedCacheKeys.isEmpty())
            assertEquals("prior", harness.cachedText)
            assertTrue(harness.createdFiles.none(File::exists))
        }

    @Test
    fun `preparing waiting and transcribing can each cancel and close owned files`() =
        voiceTest {
            for (phase in Phase.entries) {
                val harness = Harness()
                var nativeCancelled = false
                when (phase) {
                    Phase.PREPARING -> {
                        harness.decoder = { awaitCancellation() }
                    }

                    Phase.WAITING -> {
                        harness.transcriber = { _, _, _, _, _ ->
                            try {
                                awaitCancellation()
                            } finally {
                                nativeCancelled = true
                            }
                        }
                    }

                    Phase.TRANSCRIBING -> {
                        harness.transcriber = { _, _, _, _, progress ->
                            progress(41)
                            try {
                                awaitCancellation()
                            } finally {
                                nativeCancelled = true
                            }
                        }
                    }
                }
                val vm = fixture(harness)
                val request = request("https://files.test/${phase.name.lowercase()}.opus")

                vm.transcribe(request)
                runCurrent()

                val state =
                    vm.state.value.transcripts
                        .getValue(request.attachment.playbackId)
                when (phase) {
                    Phase.PREPARING -> assertTrue(state is VoiceTranscriptState.Preparing)
                    Phase.WAITING -> assertEquals(VoiceTranscriptState.Waiting, state)
                    Phase.TRANSCRIBING -> assertEquals(VoiceTranscriptState.Transcribing(41), state)
                }
                vm.cancelTranscription(request.attachment.playbackId)
                runCurrent()

                assertNull(vm.state.value.transcripts[request.attachment.playbackId])
                assertTrue(harness.createdFiles.none(File::exists))
                if (phase != Phase.PREPARING) assertTrue(nativeCancelled)
            }
        }

    @Test
    fun `forced blank success removes the prior cached transcript`() =
        voiceTest {
            val harness = Harness().apply { cachedText = "stale" }
            harness.transcriber = { _, _, _, _, progress ->
                progress(100)
                ""
            }
            val vm = fixture(harness)
            val request = request("https://files.test/retry.opus")

            vm.transcribe(request, force = true)
            advanceUntilIdle()

            assertEquals(0, harness.cacheGets)
            assertEquals(1, harness.removedCacheKeys.size)
            assertNull(harness.cachedText)
            assertEquals(
                VoiceTranscriptState.Ready("", cached = false),
                vm.state.value.transcripts[request.attachment.playbackId],
            )
            assertTrue(harness.writtenTranscripts.isEmpty())
            assertTrue(harness.createdFiles.none(File::exists))
        }

    @Test
    fun `transcript limit accepts exact bytes and rejects multibyte overflow before cache or Ready`() =
        voiceTest {
            val exact = "a".repeat(MAX_TRANSCRIPT_BYTES)
            val exactHarness = Harness().apply { transcriber = { _, _, _, _, _ -> exact } }
            val exactVm = fixture(exactHarness)
            val exactRequest = request("https://files.test/exact.opus")

            exactVm.transcribe(exactRequest)
            advanceUntilIdle()

            assertEquals(
                VoiceTranscriptState.Ready(exact, cached = false),
                exactVm.state.value.transcripts[exactRequest.attachment.playbackId],
            )
            assertEquals(exact, exactHarness.cachedText)

            val overflow = "€".repeat(MAX_TRANSCRIPT_BYTES / 3) + "é"
            assertEquals(MAX_TRANSCRIPT_BYTES + 1, overflow.toByteArray(Charsets.UTF_8).size)
            assertTrue(overflow.length < MAX_TRANSCRIPT_BYTES)
            val overflowHarness = Harness().apply { transcriber = { _, _, _, _, _ -> overflow } }
            val overflowVm = fixture(overflowHarness)
            val overflowRequest = request("https://files.test/overflow.opus")

            overflowVm.transcribe(overflowRequest)
            advanceUntilIdle()

            assertEquals(
                VoiceTranscriptState.Failed(VoiceTranscriptFailureKind.INFERENCE_FAILED),
                overflowVm.state.value.transcripts[overflowRequest.attachment.playbackId],
            )
            assertNull(overflowHarness.cachedText)
            assertTrue(overflowHarness.writtenTranscripts.isEmpty())
            assertTrue(overflowHarness.removedCacheKeys.isEmpty())
            assertTrue((exactHarness.createdFiles + overflowHarness.createdFiles).none(File::exists))
        }

    @Test
    fun `forced nonblank success keeps prior cache while running then replaces it`() =
        voiceTest {
            val release = CompletableDeferred<Unit>()
            val harness = Harness().apply { cachedText = "prior" }
            harness.transcriber = { _, _, _, _, _ ->
                release.await()
                "replacement"
            }
            val vm = fixture(harness)
            val request = request("https://files.test/replace.opus")

            vm.transcribe(request, force = true)
            runCurrent()

            assertEquals(
                VoiceTranscriptState.Waiting,
                vm.state.value.transcripts[request.attachment.playbackId],
            )
            assertEquals("prior", harness.cachedText)
            assertEquals(0, harness.cacheGets)
            assertTrue(harness.removedCacheKeys.isEmpty())

            release.complete(Unit)
            advanceUntilIdle()

            assertEquals("replacement", harness.cachedText)
            assertEquals(
                VoiceTranscriptState.Ready("replacement", cached = false),
                vm.state.value.transcripts[request.attachment.playbackId],
            )
            assertTrue(harness.createdFiles.none(File::exists))
        }

    @Test
    fun `forced failure and cancellation preserve the prior cached transcript`() =
        voiceTest {
            val failedHarness = Harness().apply { cachedText = "prior failure" }
            failedHarness.transcriber = { _, _, _, _, _ ->
                throw AiRuntimeException(AiRuntimeFailure.INFERENCE)
            }
            val failedVm = fixture(failedHarness)
            val failedRequest = request("https://files.test/forced-failure.opus")

            failedVm.transcribe(failedRequest, force = true)
            advanceUntilIdle()

            assertEquals("prior failure", failedHarness.cachedText)
            assertEquals(0, failedHarness.cacheGets)
            assertTrue(failedHarness.removedCacheKeys.isEmpty())
            assertEquals(
                VoiceTranscriptState.Failed(VoiceTranscriptFailureKind.INFERENCE_FAILED),
                failedVm.state.value.transcripts[failedRequest.attachment.playbackId],
            )

            failedVm.transcribe(failedRequest)
            advanceUntilIdle()
            assertEquals(
                VoiceTranscriptState.Ready("prior failure", cached = true),
                failedVm.state.value.transcripts[failedRequest.attachment.playbackId],
            )
            assertEquals(1, failedHarness.cacheGets)

            val cancelledHarness = Harness().apply { cachedText = "prior cancellation" }
            cancelledHarness.transcriber = { _, _, _, _, progress ->
                progress(20)
                awaitCancellation()
            }
            val cancelledVm = fixture(cancelledHarness)
            val cancelledRequest = request("https://files.test/forced-cancel.opus")

            cancelledVm.transcribe(cancelledRequest, force = true)
            runCurrent()
            assertEquals(
                VoiceTranscriptState.Transcribing(20),
                cancelledVm.state.value.transcripts[cancelledRequest.attachment.playbackId],
            )
            assertEquals("prior cancellation", cancelledHarness.cachedText)

            cancelledVm.cancelTranscription(cancelledRequest.attachment.playbackId)
            runCurrent()

            assertNull(cancelledVm.state.value.transcripts[cancelledRequest.attachment.playbackId])
            assertEquals("prior cancellation", cancelledHarness.cachedText)
            assertEquals(0, cancelledHarness.cacheGets)
            assertTrue(cancelledHarness.removedCacheKeys.isEmpty())

            cancelledVm.transcribe(cancelledRequest)
            advanceUntilIdle()
            assertEquals(
                VoiceTranscriptState.Ready("prior cancellation", cached = true),
                cancelledVm.state.value.transcripts[cancelledRequest.attachment.playbackId],
            )
            assertEquals(1, cancelledHarness.cacheGets)
            assertTrue((failedHarness.createdFiles + cancelledHarness.createdFiles).none(File::exists))
        }

    @Test
    fun `a cache read failure falls back to local inference and closes leases`() =
        voiceTest {
            val harness = Harness().apply { cacheFailure = IOException("private path must not escape") }
            val vm = fixture(harness)
            val request = request("https://files.test/cache.opus")

            vm.transcribe(request)
            advanceUntilIdle()

            assertEquals(
                VoiceTranscriptState.Ready("transcribed", cached = false),
                vm.state.value.transcripts[request.attachment.playbackId],
            )
            assertEquals("transcribed", harness.cachedText)
            assertTrue(harness.createdFiles.none(File::exists))
        }

    @Test
    fun `cache writes and removals can fail without losing the fresh result or leaking audio`() =
        voiceTest {
            val harness =
                Harness().apply {
                    cachedText = "prior"
                    cacheMutationFailure = IOException("private cache path")
                }
            val vm = fixture(harness)
            val note = request("https://files.test/storage-full.opus")
            for (text in listOf("fresh transcript", "")) {
                harness.transcriber = { _, _, _, _, _ -> text }
                vm.transcribe(note, force = true)
                advanceUntilIdle()
                assertEquals(
                    VoiceTranscriptState.Ready(text, cached = false, cacheUnavailable = true),
                    vm.state.value.transcripts[note.attachment.playbackId],
                )
                assertEquals("prior", harness.cachedText)
                assertTrue(harness.createdFiles.none(File::exists))
            }
        }

    @Test
    fun `superseded non cooperative completion cannot replace newer result`() =
        voiceTest {
            val harness = Harness()
            val firstStarted = CompletableDeferred<Unit>()
            val releaseFirst = CompletableDeferred<Unit>()
            harness.transcriber = { _, _, _, _, _ ->
                if (harness.nativeCalls == 1) {
                    firstStarted.complete(Unit)
                    withContext(NonCancellable) { releaseFirst.await() }
                    "obsolete"
                } else {
                    "newest"
                }
            }
            val vm = fixture(harness)
            val request = request("https://files.test/same.opus")

            vm.transcribe(request)
            runCurrent()
            assertTrue(firstStarted.isCompleted)
            vm.transcribe(request)
            runCurrent()
            assertEquals(
                VoiceTranscriptState.Ready("newest", cached = false),
                vm.state.value.transcripts[request.attachment.playbackId],
            )

            releaseFirst.complete(Unit)
            advanceUntilIdle()
            assertEquals(
                VoiceTranscriptState.Ready("newest", cached = false),
                vm.state.value.transcripts[request.attachment.playbackId],
            )
            assertTrue(harness.createdFiles.none(File::exists))
        }

    @Test
    fun `background feature model and settings changes cancel all independent requests`() =
        voiceTest {
            val mutations: List<(Harness, VoiceMessageViewModel) -> Unit> =
                listOf(
                    { _, vm -> vm.stopForBackground() },
                    { harness, _ -> harness.labs.value = readyLabs(enabled = false) },
                    { harness, _ -> harness.labs.value = readyLabs().copy(cacheTranscripts = false) },
                    { harness, _ -> harness.labs.value = readyLabs(modelId = "b".repeat(64)) },
                    {
                        harness,
                        _,
                        ->
                        harness.labs.value = readyLabs(settings = TranscriptionSettings(language = "en", cpuThreads = 1))
                    },
                )
            mutations.forEachIndexed { index, mutate ->
                val harness = Harness()
                var cancelled = 0
                harness.transcriber = { _, _, _, _, progress ->
                    progress(20)
                    try {
                        awaitCancellation()
                    } finally {
                        cancelled++
                    }
                }
                val vm = fixture(harness)
                val first = request("https://files.test/$index-a.opus", eventId = index * 2L)
                val second = request("https://files.test/$index-b.opus", eventId = index * 2L + 1, isSelf = true)
                vm.transcribe(first)
                vm.transcribe(second)
                runCurrent()
                assertEquals(2, vm.state.value.transcripts.size)

                mutate(harness, vm)
                runCurrent()

                assertTrue(
                    vm.state.value.transcripts
                        .isEmpty(),
                )
                assertEquals(2, cancelled)
                assertTrue(harness.createdFiles.none(File::exists))
            }
        }

    @Test
    fun `all materializer decoder and runtime failures map to content free kinds`() {
        val inputExpected =
            mapOf(
                AudioInputFailureKind.UNSUPPORTED_SCHEME to VoiceTranscriptFailureKind.UNSUPPORTED_SCHEME,
                AudioInputFailureKind.FILE_UNAVAILABLE to VoiceTranscriptFailureKind.FILE_UNAVAILABLE,
                AudioInputFailureKind.EXPIRED to VoiceTranscriptFailureKind.EXPIRED,
                AudioInputFailureKind.MISSING_ENCRYPTION_KEY to VoiceTranscriptFailureKind.MISSING_ENCRYPTION_KEY,
                AudioInputFailureKind.INVALID_ENCRYPTION_KEY to VoiceTranscriptFailureKind.INVALID_ENCRYPTION_KEY,
                AudioInputFailureKind.AUTHENTICATION_FAILED to VoiceTranscriptFailureKind.AUTHENTICATION_FAILED,
                AudioInputFailureKind.ROUTE_UNAVAILABLE to VoiceTranscriptFailureKind.ROUTE_UNAVAILABLE,
                AudioInputFailureKind.TLS_FAILED to VoiceTranscriptFailureKind.TLS_FAILED,
                AudioInputFailureKind.HTTP_AUTHENTICATION_FAILED to VoiceTranscriptFailureKind.HTTP_AUTHENTICATION_FAILED,
                AudioInputFailureKind.HTTP_FAILED to VoiceTranscriptFailureKind.HTTP_FAILED,
                AudioInputFailureKind.READ_FAILED to VoiceTranscriptFailureKind.READ_FAILED,
                AudioInputFailureKind.TOO_LARGE to VoiceTranscriptFailureKind.INPUT_TOO_LARGE,
            )
        assertEquals(
            inputExpected,
            AudioInputFailureKind.entries.associateWith { voiceTranscriptFailure(AudioInputException(it)) },
        )
        assertEquals(
            mapOf(
                PcmAudioFailureKind.NO_AUDIO to VoiceTranscriptFailureKind.NO_AUDIO,
                PcmAudioFailureKind.UNSUPPORTED_CODEC to VoiceTranscriptFailureKind.UNSUPPORTED_CODEC,
                PcmAudioFailureKind.TOO_LONG to VoiceTranscriptFailureKind.AUDIO_TOO_LONG,
                PcmAudioFailureKind.DECODE_FAILED to VoiceTranscriptFailureKind.DECODE_FAILED,
            ),
            PcmAudioFailureKind.entries.associateWith { voiceTranscriptFailure(PcmAudioException(it)) },
        )
        assertEquals(
            mapOf(
                AiRuntimeFailure.MODEL_OPEN to VoiceTranscriptFailureKind.MODEL_OPEN,
                AiRuntimeFailure.INVALID_FORMAT to VoiceTranscriptFailureKind.INVALID_MODEL_FORMAT,
                AiRuntimeFailure.TRUNCATED_MODEL to VoiceTranscriptFailureKind.TRUNCATED_MODEL,
                AiRuntimeFailure.CORRUPT_MODEL to VoiceTranscriptFailureKind.CORRUPT_MODEL,
                AiRuntimeFailure.UNSUPPORTED_ARCHITECTURE to VoiceTranscriptFailureKind.UNSUPPORTED_MODEL_ARCHITECTURE,
                AiRuntimeFailure.INVALID_REQUEST to VoiceTranscriptFailureKind.INVALID_REQUEST,
                AiRuntimeFailure.OUT_OF_MEMORY to VoiceTranscriptFailureKind.OUT_OF_MEMORY,
                AiRuntimeFailure.INVALID_AUDIO to VoiceTranscriptFailureKind.INVALID_AUDIO,
                AiRuntimeFailure.NO_MODEL_LOADED to VoiceTranscriptFailureKind.NO_MODEL_LOADED,
                AiRuntimeFailure.INFERENCE to VoiceTranscriptFailureKind.INFERENCE_FAILED,
                AiRuntimeFailure.NATIVE to VoiceTranscriptFailureKind.NATIVE_FAILURE,
                AiRuntimeFailure.UNSUPPORTED_TEMPLATE to VoiceTranscriptFailureKind.NATIVE_FAILURE,
                AiRuntimeFailure.INPUT_TOO_LONG to VoiceTranscriptFailureKind.NATIVE_FAILURE,
                AiRuntimeFailure.INVALID_OUTPUT to VoiceTranscriptFailureKind.NATIVE_FAILURE,
                AiRuntimeFailure.NO_TEXT to VoiceTranscriptFailureKind.NATIVE_FAILURE,
            ),
            AiRuntimeFailure.entries.associateWith { voiceTranscriptFailure(AiRuntimeException(it)) },
        )
        assertEquals(
            VoiceTranscriptFailureKind.FEATURE_UNAVAILABLE,
            voiceTranscriptFailure(AiExecutionUnavailableException()),
        )
        val mappedKinds =
            AudioInputFailureKind.entries.map {
                voiceTranscriptFailure(AudioInputException(it))
            } +
                PcmAudioFailureKind.entries.map {
                    voiceTranscriptFailure(PcmAudioException(it))
                } +
                AiRuntimeFailure.entries.map {
                    voiceTranscriptFailure(AiRuntimeException(it))
                } +
                VoiceTranscriptFailureKind.FEATURE_UNAVAILABLE
        assertEquals(VoiceTranscriptFailureKind.entries.toSet(), mappedKinds.toSet())
        assertEquals(50, preparationProgress(5, 10))
        assertEquals(0, preparationProgress(5, null))
    }

    private fun voiceTest(block: suspend TestScope.() -> Unit) {
        runTest {
            Dispatchers.setMain(StandardTestDispatcher(testScheduler))
            try {
                block()
            } finally {
                try {
                    viewModels.clear()
                    viewModelJobs.joinAll()
                } finally {
                    Dispatchers.resetMain()
                }
            }
        }
    }

    private suspend fun TestScope.fixture(
        harness: Harness,
        recorder: VoiceRecorder = FakeRecorder,
        sender: VoiceMessageSender = FakeSender,
        playback: AudioPlaybackController = FakePlaybackController(),
        config: VoiceConfig = VoiceConfig(),
        activityTracker: AudioActivityTracker = AudioActivityTracker(),
    ): VoiceMessageViewModel {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = VoicePrefs(context)
        prefs.replace(config)
        val vm =
            VoiceMessageViewModel(
                savedStateHandle = SavedStateHandle(mapOf("bufferId" to 9L)),
                recorder = recorder,
                sender = sender,
                prefs = prefs,
                activityTracker = activityTracker,
                playbackController = playback,
                transcriptionCalls = harness.calls(),
            )
        viewModels.put(viewModelJobs.size.toString(), vm)
        viewModelJobs += vm.viewModelScope.coroutineContext.job
        runCurrent()
        vm.state.first { it.config == config }
        return vm
    }

    private fun TestScope.recordingTick() {
        runCurrent()
        advanceTimeBy(250L)
        runCurrent()
    }

    private fun preview(staged: StagedVoiceMessage) =
        AudioAttachment(
            url = staged.file.toURI().toString(),
            title = "Voice message",
            mimeType = staged.mimeType,
            durationMs = staged.durationMs,
            voice = true,
        )

    private fun request(
        url: String,
        eventId: Long = 1,
        isSelf: Boolean = false,
    ): AudioPlaybackRequest =
        AudioPlaybackRequest(
            attachment =
                AudioAttachment(
                    url = url,
                    title = "voice.opus",
                    mimeType = "audio/ogg",
                    voice = true,
                    encrypted = "motd-key=" in url,
                ),
            networkId = 7,
            origin =
                AudioPlaybackOrigin(
                    bufferId = 9,
                    networkId = 7,
                    conversation = "#voice",
                    sender = if (isSelf) "me" else "alice",
                    isSelf = isSelf,
                    directMessage = false,
                    eventId = eventId,
                    msgid = "msg-$eventId",
                    serverTime = eventId,
                ),
        )

    private class Harness {
        val root =
            File(
                ApplicationProvider.getApplicationContext<Context>().cacheDir,
                "voice-vm-${UUID.randomUUID()}",
            ).apply { mkdirs() }
        val labs = MutableStateFlow(readyLabs())
        val materializedRequests = mutableListOf<AudioPlaybackRequest>()
        val createdFiles = mutableListOf<File>()
        val removedCacheKeys = mutableListOf<String>()
        val writtenTranscripts = mutableListOf<Pair<String, String>>()
        var cacheGets = 0
        var cachedText: String? = null
        var cacheValue: (String) -> String? = { cachedText }
        var cacheFailure: Exception? = null
        var cacheMutationFailure: Exception? = null
        var nativeCalls = 0
        var decoder: suspend (File) -> LocalPcmAudioLease = { newPcmLease() }
        var transcriber:
            suspend (String, File, File, AiTranscriptionRequest, (Int) -> Unit) -> String =
            { _, _, _, _, progress ->
                progress(100)
                "transcribed"
            }

        fun calls() =
            VoiceTranscriptionCalls(
                labsState = labs,
                modelFile = { File(root, "$it.model") },
                materialize = { request, progress ->
                    materializedRequests += request
                    progress(50, 100)
                    newAudioLease()
                },
                decode = { decoder(it) },
                cacheGet = {
                    cacheGets++
                    cacheFailure?.let { throw it }
                    cacheValue(it)
                },
                cachePut = { key, text ->
                    cacheMutationFailure?.let { throw it }
                    writtenTranscripts += key to text
                    cachedText = text
                },
                cacheRemove = { key ->
                    cacheMutationFailure?.let { throw it }
                    removedCacheKeys += key
                    cachedText = null
                },
                transcribe = { modelId, modelFile, pcmWav, request, progress ->
                    nativeCalls++
                    transcriber(modelId, modelFile, pcmWav, request, progress)
                },
            )

        private fun newAudioLease(): LocalAudioLease {
            val file = File.createTempFile("input-", ".opus", root).apply { writeText("audio") }
            createdFiles += file
            return LocalAudioLease(file, owned = true)
        }

        private fun newPcmLease(): LocalPcmAudioLease {
            val file = File.createTempFile("pcm-", ".wav", root).apply { writeText("pcm") }
            createdFiles += file
            return LocalPcmAudioLease(file, "c".repeat(64), durationMillis = 1_000)
        }
    }

    private enum class Phase { PREPARING, WAITING, TRANSCRIBING }

    private class RecordingRecorder : VoiceRecorder {
        var ageMs = 0L
        var startFailure: Exception? = null
        var tooShort = false
        var completedDurationMs: Long? = null
        private var active: ActiveVoiceRecording? = null

        override fun start(
            profile: VoiceRecordingProfile,
            nowMs: Long,
        ): ActiveVoiceRecording {
            startFailure?.let { throw it }
            check(active == null) { "Microphone busy" }
            return ActiveVoiceRecording(
                file =
                    File
                        .createTempFile(
                            "voice-recording-",
                            ".ogg",
                            ApplicationProvider.getApplicationContext<Context>().cacheDir,
                        ).apply { writeText("audio") },
                startedAtMs = nowMs - ageMs,
                mimeType = "audio/ogg",
                extension = "ogg",
            ).also { active = it }
        }

        override fun currentAmplitude(): Int = 10

        override fun stop(nowMs: Long): CompletedVoiceRecording? {
            val recording = active ?: return null
            active = null
            if (tooShort) {
                recording.file.delete()
                return null
            }
            return CompletedVoiceRecording(
                file = recording.file,
                durationMs = completedDurationMs ?: (nowMs - recording.startedAtMs).coerceAtLeast(1_000L),
                mimeType = recording.mimeType,
                extension = recording.extension,
                sizeBytes = recording.file.length(),
            )
        }

        override fun cancel() {
            active?.file?.delete()
            active = null
        }
    }

    private object FakeRecorder : VoiceRecorder {
        override fun start(
            profile: VoiceRecordingProfile,
            nowMs: Long,
        ): ActiveVoiceRecording = error("unused")

        override fun currentAmplitude(): Int? = null

        override fun stop(nowMs: Long): CompletedVoiceRecording? = null

        override fun cancel() = Unit
    }

    private object FakeSender : VoiceMessageSender {
        override fun send(request: VoiceSendRequest): Flow<VoiceSendProgress> = emptyFlow()
    }

    private class FakePlaybackController : AudioPlaybackController {
        override val state = MutableStateFlow(AudioPlaybackState())
        override val waveforms: StateFlow<Map<String, AudioWaveform>> = MutableStateFlow(emptyMap())
        override val cacheStatuses: StateFlow<Map<String, AudioCacheStatus>> = MutableStateFlow(emptyMap())

        override fun play(
            request: AudioPlaybackRequest,
            speed: Float,
        ) = Unit

        override fun toggle(request: AudioPlaybackRequest) {
            val attachment = request.attachment
            state.value =
                if (state.value.activeId == attachment.playbackId) {
                    state.value.copy(playing = !state.value.playing)
                } else {
                    AudioPlaybackState(activeId = attachment.playbackId, attachment = attachment, playing = true)
                }
        }

        override fun inspectCache(attachment: AudioAttachment) = Unit

        override fun toggleActive() = Unit

        override fun pause() {
            state.value = state.value.copy(playing = false)
        }

        override fun dismiss(itemId: String) {
            if (state.value.activeId == itemId) state.value = AudioPlaybackState()
        }

        override fun cancelLoading() = Unit

        override fun retryActive() = Unit

        override fun seekTo(
            itemId: String,
            positionMs: Long,
        ) {
            if (state.value.activeId == itemId) state.value = state.value.copy(positionMs = positionMs)
        }

        override fun setSpeed(
            itemId: String,
            speed: Float,
        ) = Unit
    }

    companion object {
        private fun readyLabs(
            enabled: Boolean = true,
            modelId: String = "a".repeat(64),
            settings: TranscriptionSettings = TranscriptionSettings(cpuThreads = 1),
            format: AiModelFormat = AiModelFormat.WHISPER_GGML,
        ): AiLabsState {
            val englishFast = format == AiModelFormat.TINYASR_ENGLISH
            val model =
                AiModelRecord(
                    id = modelId,
                    displayName = if (englishFast) "TinyASR" else "Whisper",
                    sizeBytes = 1,
                    format = format,
                    capabilities = setOf(AiModelCapability.TRANSCRIPTION),
                    metadata =
                        AiModelMetadata(
                            architecture = if (englishFast) "tinyasr" else "whisper",
                            quantization = if (englishFast) "int4" else "q5",
                            maximumAudioSeconds = 900,
                            maximumCpuThreads = 4,
                            isMultilingual = !englishFast,
                        ),
                    importedAtEpochMillis = 0,
                )
            return AiLabsState(
                enabledFeatures = if (enabled) setOf(AiFeature.TRANSCRIPTION) else emptySet(),
                models = listOf(model),
                assignments = listOf(AiFeatureAssignment(AiFeature.TRANSCRIPTION, modelId)),
                transcriptionSettings = listOf(AiTranscriptionSettingsRecord(modelId, settings)),
            )
        }
    }
}
