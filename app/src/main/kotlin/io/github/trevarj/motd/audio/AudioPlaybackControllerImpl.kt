package io.github.trevarj.motd.audio

import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.trevarj.motd.R
import io.github.trevarj.motd.data.db.MotdDatabase
import io.github.trevarj.motd.di.ApplicationScope
import io.github.trevarj.motd.di.IoDispatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.LinkedHashMap
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AudioPlaybackControllerImpl
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val inputMaterializer: AudioInputMaterializer,
        private val cacheStore: AudioCacheStore,
        private val mediaCache: AudioMediaCache,
        private val waveformRepository: AudioWaveformRepository,
        private val waveformAnalyzer: AudioWaveformAnalyzer,
        private val db: MotdDatabase,
        @ApplicationScope private val applicationScope: CoroutineScope,
        @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    ) : AudioPlaybackController {
        private val _state = MutableStateFlow(AudioPlaybackState())
        override val state: StateFlow<AudioPlaybackState> = _state.asStateFlow()
        override val waveforms: StateFlow<Map<String, AudioWaveform>> = waveformRepository.waveforms
        private val _cacheStatuses = MutableStateFlow<Map<String, AudioCacheStatus>>(emptyMap())
        override val cacheStatuses: StateFlow<Map<String, AudioCacheStatus>> = _cacheStatuses.asStateFlow()
        private var controller: MediaController? = null
        private val controllerReady = CompletableDeferred<MediaController>()
        private var activeLease: LocalAudioLease? = null
        private var playJob: Job? = null
        private var activeRequest: AudioPlaybackRequest? = null
        private var generation = 0L
        private var playerGeneration = 0L
        private val positionPoller =
            AudioPositionPoller(applicationScope, POSITION_POLL_MS) {
                withContext(Dispatchers.Main.immediate) {
                    if (_state.value.activeId != null) controller?.let(::updateState)
                }
                updateDownloadProgress()
            }

        init {
            val token = SessionToken(context, ComponentName(context, AudioPlaybackService::class.java))
            val future = MediaController.Builder(context, token).buildAsync()
            future.addListener(
                {
                    runCatching { future.get() }
                        .onSuccess { mediaController ->
                            controller =
                                mediaController.also { connected ->
                                    connected.addListener(
                                        object : Player.Listener {
                                            override fun onPlaybackStateChanged(playbackState: Int) = updateState(connected)

                                            override fun onIsPlayingChanged(isPlaying: Boolean) = updateState(connected)

                                            override fun onPlayerError(error: PlaybackException) {
                                                if (playerGeneration != generation || connected.currentMediaItem?.mediaId != _state.value.activeId) return
                                                connected.stop()
                                                connected.clearMediaItems()
                                                cleanupInput()
                                                _state.value =
                                                    _state.value.copy(
                                                        loading = false,
                                                        loadingFraction = null,
                                                        playing = false,
                                                        canSeek = false,
                                                        error = context.getString(R.string.audio_player_failed),
                                                        downloadFailure = null,
                                                    )
                                                syncPositionPolling()
                                            }
                                        },
                                    )
                                    updateState(connected)
                                }
                            controllerReady.complete(mediaController)
                        }.onFailure { error ->
                            controllerReady.completeExceptionally(error)
                            _state.value =
                                _state.value.copy(
                                    loading = false,
                                    canSeek = false,
                                    error = context.getString(R.string.audio_player_service_unavailable),
                                    downloadFailure = null,
                                )
                            syncPositionPolling()
                        }
                },
                ContextCompat.getMainExecutor(context),
            )
        }

        override fun play(
            request: AudioPlaybackRequest,
            speed: Float,
        ) = startPlayback(request, speed, downloadFailure = null)

        private fun startPlayback(
            request: AudioPlaybackRequest,
            speed: Float,
            downloadFailure: AudioInputFailureKind?,
        ) {
            val session = ++generation
            playJob?.cancel()
            activeRequest = request
            val attachment = request.attachment
            inspectCache(attachment)
            _state.value =
                AudioPlaybackState(
                    activeId = attachment.playbackId,
                    title = attachment.title,
                    url = attachment.displayUrl,
                    loading = true,
                    speed = speed,
                    attachment = attachment,
                    origin = request.origin,
                    waveform = attachment.waveform ?: waveformRepository.waveforms.value[attachment.playbackId],
                    networkId = request.networkId,
                    downloadFailure = downloadFailure,
                )
            syncPositionPolling()
            playJob =
                applicationScope.launch {
                    var pendingLease: LocalAudioLease? = null
                    var handedOff = false
                    try {
                        if (attachment.waveform == null) {
                            waveformRepository.load(attachment.playbackId)?.let { waveform ->
                                if (session == generation) _state.value = _state.value.copy(waveform = waveform)
                            }
                        }
                        val networkName =
                            request.origin?.networkId?.let { networkId ->
                                withContext(ioDispatcher) { db.networkDao().byId(networkId)?.name }
                            }
                        if (session == generation) _state.value = _state.value.copy(networkName = networkName)
                        pendingLease =
                            inputMaterializer.materialize(request) { received, total ->
                                if (session == generation) {
                                    val fraction =
                                        total
                                            ?.takeIf { it > 0L }
                                            ?.let { (received.toFloat() / it).coerceIn(0f, 1f) }
                                    _state.value = _state.value.copy(loading = true, loadingFraction = fraction, canSeek = false)
                                }
                            }
                        if (session != generation) throw CancellationException("Playback was replaced.")
                        if (attachment.encrypted) putCacheStatus(attachment.playbackId, AudioCacheStatus.CACHED)
                        withContext(Dispatchers.Main.immediate) {
                            if (session != generation) throw CancellationException("Playback was replaced.")
                            val mediaController = controller ?: controllerReady.await()
                            if (session != generation) throw CancellationException("Playback was replaced.")
                            val lease = checkNotNull(pendingLease)
                            val item =
                                MediaItem
                                    .Builder()
                                    .setMediaId(attachment.playbackId)
                                    .setUri(lease.file.toUri())
                                    .setMediaMetadata(mediaMetadata(request, networkName))
                                    .build()
                            activeLease =
                                handoffAudioLease(activeLease, lease) {
                                    mediaController.stop()
                                    mediaController.clearMediaItems()
                                }
                            pendingLease = null
                            handedOff = true
                            mediaController.setMediaItem(item)
                            playerGeneration = session
                            mediaController.prepare()
                            mediaController.playbackParameters = PlaybackParameters(speed)
                            mediaController.play()
                            updateState(mediaController)
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        if (session == generation) {
                            if (handedOff) {
                                withContext(Dispatchers.Main.immediate) {
                                    if (session != generation) return@withContext
                                    val failedLease = activeLease
                                    closeAudioLeaseAfterPlayerRelease(failedLease) {
                                        controller?.run {
                                            stop()
                                            clearMediaItems()
                                        }
                                    }
                                    if (activeLease === failedLease) activeLease = null
                                }
                            }
                            if (session != generation) return@launch
                            val inputError = error as? AudioInputException
                            val message =
                                inputError?.httpStatus?.let { context.getString(R.string.chat_media_failure_http, it) }
                                    ?: context.getString(inputError?.kind?.playbackErrorRes ?: R.string.audio_player_failed)
                            _state.value =
                                _state.value.copy(
                                    loading = false,
                                    loadingFraction = null,
                                    playing = false,
                                    canSeek = false,
                                    error = message,
                                    downloadFailure = inputError?.takeIf { it.retryableDownload }?.kind,
                                )
                            syncPositionPolling()
                        }
                    } finally {
                        pendingLease?.close()
                    }
                }
        }

        override fun toggle(request: AudioPlaybackRequest) {
            val current = state.value
            if (
                current.activeId != request.attachment.playbackId ||
                (current.downloadFailure != null && !current.isFrom(request.networkId, request.origin))
            ) {
                play(request)
                return
            }
            when {
                current.loading -> cancelLoading()
                current.error != null -> retryActive()
                else -> toggleActive()
            }
        }

        override fun inspectCache(attachment: AudioAttachment) {
            val playbackId = attachment.playbackId
            if (_cacheStatuses.value[playbackId] == AudioCacheStatus.CACHED) return
            applicationScope.launch(ioDispatcher) {
                val status =
                    if (attachment.encrypted) {
                        val cachedBytes =
                            cacheStore
                                .ciphertextFile(attachment.url.substringBefore('#'))
                                .takeIf { it.isFile }
                                ?.length()
                                ?: 0L
                        if (cachedBytes > 0L) {
                            AudioCacheStatus.CACHED
                        } else {
                            AudioCacheStatus.NOT_CACHED
                        }
                    } else if (attachment.url.startsWith("http", ignoreCase = true)) {
                        mediaCache.status(attachment.url)
                    } else {
                        AudioCacheStatus.CACHED
                    }
                putCacheStatus(playbackId, status)
            }
        }

        override fun pause() {
            applicationScope.launch(Dispatchers.Main.immediate) {
                controller?.pause()
                controller?.let(::updateState)
            }
        }

        override fun dismiss(itemId: String) {
            if (state.value.activeId != itemId) return
            val requestToAnalyze = activeRequest
            val session = ++generation
            positionPoller.stop()
            playJob?.cancel()
            playJob = null
            activeRequest = null
            applicationScope.launch(Dispatchers.Main.immediate) {
                if (session != generation) return@launch
                controller?.run {
                    stop()
                    clearMediaItems()
                }
                cleanupInput()
                _state.value = AudioPlaybackState()
            }
            requestToAnalyze?.let(::analyzeCachedAudio)
            requestToAnalyze?.attachment?.let(::inspectCache)
        }

        override fun cancelLoading() {
            val current = state.value
            if (!current.loading || current.activeId == null) return
            val session = ++generation
            positionPoller.stop()
            playJob?.cancel()
            playJob = null
            applicationScope.launch(Dispatchers.Main.immediate) {
                if (session != generation) return@launch
                controller?.run {
                    stop()
                    clearMediaItems()
                }
                cleanupInput()
                _state.value =
                    current.copy(
                        loading = false,
                        loadingFraction = null,
                        playing = false,
                        canSeek = false,
                        positionMs = 0,
                        bufferedMs = 0,
                        error = null,
                        downloadFailure = null,
                    )
            }
        }

        override fun retryActive() {
            val request = activeRequest ?: return
            val current = state.value
            startPlayback(request, current.speed, current.downloadFailure)
        }

        override fun toggleActive() {
            val current = state.value
            if (current.loading) {
                cancelLoading()
                return
            }
            if (current.error != null || controller?.currentMediaItem == null) {
                retryActive()
                return
            }
            applicationScope.launch(Dispatchers.Main.immediate) {
                val mediaController = controller ?: return@launch
                if (mediaController.isPlaying) mediaController.pause() else mediaController.play()
                updateState(mediaController)
            }
        }

        override fun seekTo(
            itemId: String,
            positionMs: Long,
        ) {
            applicationScope.launch(Dispatchers.Main.immediate) {
                val mediaController = controller ?: return@launch
                if (state.value.activeId != itemId || state.value.loading) return@launch
                val duration = state.value.durationMs
                mediaController.seekTo(
                    positionMs.coerceAtLeast(0).let { value ->
                        if (duration == null) value else value.coerceAtMost(duration)
                    },
                )
                updateState(mediaController)
            }
        }

        override fun setSpeed(
            itemId: String,
            speed: Float,
        ) {
            applicationScope.launch(Dispatchers.Main.immediate) {
                val mediaController = controller ?: return@launch
                if (state.value.activeId != itemId) return@launch
                mediaController.playbackParameters = PlaybackParameters(speed)
                updateState(mediaController)
            }
        }

        private fun mediaMetadata(
            request: AudioPlaybackRequest,
            networkName: String?,
        ): MediaMetadata {
            val origin = request.origin
            val attachment = request.attachment
            // Staged file previews carry their own review title; remote voice messages use app copy.
            val title =
                if (attachment.voice && !attachment.url.startsWith("file:", ignoreCase = true)) {
                    context.getText(R.string.voice_message_title)
                } else {
                    attachment.title
                }
            val extras =
                Bundle().apply {
                    origin?.let {
                        putLong(EXTRA_BUFFER_ID, it.bufferId)
                        putLong(EXTRA_EVENT_ID, it.eventId)
                        putString(EXTRA_MSGID, it.msgid)
                        putLong(EXTRA_SERVER_TIME, it.serverTime)
                    }
                }
            return MediaMetadata
                .Builder()
                .setTitle(title)
                .setArtist(origin?.contextLabel(context, networkName))
                .setExtras(extras)
                .build()
        }

        private fun updateState(mediaController: MediaController) {
            val current = _state.value
            if (current.activeId == null || playerGeneration != generation) return
            val mediaId = mediaController.currentMediaItem?.mediaId
            if (mediaId == null) {
                _state.value = projectAudioPlaybackState(current, mediaController)
                return
            }
            // A newly requested encrypted item can spend time downloading while the controller still
            // references the previous item. Ignore those stale callbacks so they cannot clear the new
            // request's download state or progress.
            if (mediaId != current.activeId) return
            if (mediaController.playbackState == Player.STATE_ENDED) {
                dismiss(mediaId)
                return
            }
            _state.value = projectAudioPlaybackState(current, mediaController)
            syncPositionPolling()
        }

        private fun syncPositionPolling() {
            val current = _state.value
            if (current.activeId != null && (current.loading || current.playing)) {
                positionPoller.start()
            } else {
                positionPoller.stop()
            }
        }

        private suspend fun updateDownloadProgress() {
            val snapshot = _state.value
            val attachment = snapshot.attachment ?: return
            if (!snapshot.loading || attachment.encrypted ||
                !attachment.url.startsWith("http", ignoreCase = true)
            ) {
                return
            }

            val fraction = mediaCache.downloadFraction(attachment.url) ?: return
            _state.update { current ->
                if (current.activeId == snapshot.activeId && current.loading) {
                    current.copy(loadingFraction = fraction)
                } else {
                    current
                }
            }
        }

        private fun cleanupInput() {
            activeLease?.close()
            activeLease = null
        }

        private fun analyzeCachedAudio(request: AudioPlaybackRequest) {
            val attachment = request.attachment
            if (attachment.encrypted || attachment.waveform != null ||
                !attachment.url.startsWith("http", ignoreCase = true)
            ) {
                return
            }
            applicationScope.launch(ioDispatcher) {
                val local = cacheStore.inputLease()
                try {
                    if (!mediaCache.copyIfComplete(attachment.url.substringBefore('#'), local.file)) return@launch
                    val waveform = waveformAnalyzer.analyze(local.file) ?: return@launch
                    waveformRepository.put(attachment.playbackId, waveform)
                } finally {
                    local.close()
                }
            }
        }

        private fun putCacheStatus(
            playbackId: String,
            status: AudioCacheStatus,
        ) {
            _cacheStatuses.value =
                LinkedHashMap(_cacheStatuses.value).apply {
                    remove(playbackId)
                    put(playbackId, status)
                    while (size > MAX_CACHE_STATUS_ENTRIES) {
                        remove(keys.first())
                    }
                }
        }

        private companion object {
            const val POSITION_POLL_MS = 250L
            const val MAX_CACHE_STATUS_ENTRIES = 256
            const val EXTRA_BUFFER_ID = "motd.audio.buffer_id"
            const val EXTRA_EVENT_ID = "motd.audio.event_id"
            const val EXTRA_MSGID = "motd.audio.msgid"
            const val EXTRA_SERVER_TIME = "motd.audio.server_time"
        }
    }

internal fun projectAudioPlaybackState(
    current: AudioPlaybackState,
    player: Player,
): AudioPlaybackState {
    if (player.mediaItemCount == 0) return if (current.canSeek) current.copy(canSeek = false) else current
    val duration = player.duration.takeIf { it >= 0 }
    val playbackState = player.playbackState
    val loading =
        playbackState == Player.STATE_BUFFERING ||
            (playbackState == Player.STATE_IDLE && player.playerError == null && current.loading && current.downloadFailure != null)
    return current.copy(
        loading = loading,
        canSeek = playbackState == Player.STATE_READY && duration != null && duration > 0 && player.playerError == null,
        // Byte progress is sampled from the cache separately. Preserve it across the
        // frequent MediaController position updates while buffering.
        loadingFraction = current.loadingFraction.takeIf { loading },
        playing = player.isPlaying,
        positionMs = player.currentPosition.coerceAtLeast(0L),
        durationMs = duration ?: current.attachment?.durationMs,
        bufferedMs = player.bufferedPosition.coerceAtLeast(0L),
        speed = player.playbackParameters.speed,
        error = null,
        downloadFailure = current.downloadFailure.takeIf { loading },
    )
}

internal fun closeAudioLeaseAfterPlayerRelease(
    current: LocalAudioLease?,
    releasePlayer: () -> Unit,
) {
    releasePlayer()
    current?.close()
}

internal fun handoffAudioLease(
    current: LocalAudioLease?,
    replacement: LocalAudioLease,
    releasePlayer: () -> Unit,
): LocalAudioLease {
    closeAudioLeaseAfterPlayerRelease(current, releasePlayer)
    return replacement
}

internal class AudioPositionPoller(
    private val scope: CoroutineScope,
    private val intervalMs: Long,
    private val tick: suspend () -> Unit,
) {
    private var job: Job? = null
    val isRunning: Boolean get() = job?.isActive == true

    fun start() {
        if (isRunning) return
        job =
            scope.launch {
                while (true) {
                    tick()
                    delay(intervalMs)
                }
            }
    }

    fun stop() {
        job?.cancel()
        job = null
    }
}

fun AudioPlaybackOrigin.contextLabel(
    context: Context,
    networkName: String? = null,
    includeNetwork: Boolean = false,
): String {
    val actor = if (isSelf) context.getString(R.string.notification_projection_you) else sender
    val conversationLabel = if (directMessage && !isSelf) context.getString(R.string.system_audio_direct_message) else conversation
    return if (includeNetwork && !networkName.isNullOrBlank()) {
        context.getString(R.string.system_audio_origin_on_network, actor, conversationLabel, networkName)
    } else {
        context.getString(R.string.system_audio_origin, actor, conversationLabel)
    }
}

private val AudioInputFailureKind.playbackErrorRes: Int
    get() =
        when (this) {
            AudioInputFailureKind.UNSUPPORTED_SCHEME -> R.string.audio_input_scheme
            AudioInputFailureKind.FILE_UNAVAILABLE -> R.string.audio_input_file
            AudioInputFailureKind.EXPIRED -> R.string.audio_input_expired
            AudioInputFailureKind.MISSING_ENCRYPTION_KEY -> R.string.audio_input_missing_key
            AudioInputFailureKind.INVALID_ENCRYPTION_KEY -> R.string.audio_input_invalid_key
            AudioInputFailureKind.AUTHENTICATION_FAILED -> R.string.audio_input_authentication
            AudioInputFailureKind.ROUTE_UNAVAILABLE -> R.string.audio_input_route
            AudioInputFailureKind.TLS_FAILED -> R.string.audio_input_tls
            AudioInputFailureKind.HTTP_AUTHENTICATION_FAILED -> R.string.audio_input_host_authentication
            AudioInputFailureKind.HTTP_FAILED -> R.string.audio_input_http
            AudioInputFailureKind.READ_FAILED -> R.string.audio_input_read
            AudioInputFailureKind.TOO_LARGE -> R.string.audio_input_too_large
        }
