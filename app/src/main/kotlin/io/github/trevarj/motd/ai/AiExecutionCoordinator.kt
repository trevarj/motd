package io.github.trevarj.motd.ai

import io.github.trevarj.motd.ai.translate.NativeTranslationRuntime
import io.github.trevarj.motd.ai.whisper.DictationUpdate
import io.github.trevarj.motd.audio.PcmCaptureSession
import io.github.trevarj.motd.di.ApplicationScope
import io.github.trevarj.motd.di.DefaultDispatcher
import io.github.trevarj.motd.service.AppVisibility
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

class AiExecutionUnavailableException : CancellationException("AI execution is unavailable while the app is backgrounded")

/**
 * Owns the app's single native-model residency and serializes all local inference.
 *
 * The background path releases the small registration lock before it waits for child cleanup or
 * the execution mutex. That lets it reject and cancel both the active request and mutex waiters
 * without reversing the lock order.
 */
@Singleton
class AiExecutionCoordinator
    @Inject
    constructor(
        private val speechRuntime: SpeechModelRuntime,
        private val textRuntime: TextModelRuntime,
        private val appVisibility: AppVisibility,
        @DefaultDispatcher private val unloadDispatcher: CoroutineDispatcher,
        @ApplicationScope private val applicationScope: CoroutineScope,
    ) {
        private val executionMutex = Mutex()
        private val registryLock = Any()
        private val started = AtomicBoolean(false)

        private data class Operation(
            val job: Job,
            val modelId: String?,
            val capability: AiModelCapability?,
        )

        private val operations = mutableSetOf<Operation>()

        private var acceptingOperations = false
        private var residentModelId: String? = null

        @Volatile private var residentCapability: AiModelCapability? = null
        private var residentReady = false
        private var compactTranslationResident = false

        fun start() {
            if (!started.compareAndSet(false, true)) return
            synchronized(registryLock) {
                acceptingOperations = appVisibility.onScreen.value
            }
            applicationScope.launch {
                appVisibility.onScreen.collect { onScreen ->
                    if (onScreen) {
                        synchronized(registryLock) { acceptingOperations = true }
                    } else {
                        moveToBackground()
                    }
                }
            }
        }

        suspend fun inspect(
            modelId: String,
            modelFile: File,
            capability: AiModelCapability,
        ): AiModelMetadata {
            requireModelId(modelId)
            return withRegisteredExecution(modelId, capability) {
                unloadResident()
                residentModelId = modelId
                residentCapability = capability
                residentReady = false
                var operationFailure: Throwable? = null
                try {
                    val metadata =
                        when (capability) {
                            AiModelCapability.DICTATION,
                            AiModelCapability.TRANSCRIPTION,
                            -> speechRuntime.inspect(modelFile, capability)

                            AiModelCapability.TEXT_TOOLS -> textRuntime.inspect(modelFile)
                        }
                    currentCoroutineContext().ensureActive()
                    metadata
                } catch (failure: Throwable) {
                    operationFailure = failure
                    throw failure
                } finally {
                    try {
                        unloadResident()
                    } catch (cleanupFailure: Throwable) {
                        operationFailure?.addSuppressed(cleanupFailure) ?: throw cleanupFailure
                    }
                }
            }
        }

        suspend fun transcribe(
            modelId: String,
            modelFile: File,
            capability: AiModelCapability,
            pcmWav: File,
            request: AiTranscriptionRequest,
            onProgress: (Int) -> Unit,
        ): String {
            requireModelId(modelId)
            return withRegisteredExecution(modelId, capability) {
                ensureResident(modelId, modelFile, capability)
                val operation = currentCoroutineContext()[Job]!!
                val result =
                    speechRuntime.transcribe(pcmWav, request) { progress ->
                        if (operation.isActive) onProgress(progress)
                    }
                currentCoroutineContext().ensureActive()
                result
            }
        }

        internal suspend fun dictate(
            modelId: String,
            modelFile: File,
            capability: AiModelCapability,
            settings: TranscriptionSettings,
            isAuthorized: () -> Boolean,
            capture: suspend (emit: (ShortArray) -> Unit) -> Unit,
            onUpdate: (DictationUpdate) -> Unit,
        ): String {
            requireModelId(modelId)
            require(capability != AiModelCapability.TEXT_TOOLS)
            return withRegisteredOperation(modelId, capability, isAuthorized) {
                coroutineScope {
                    val audio = PcmCaptureSession(this, capture)
                    executionMutex.withLock {
                        currentCoroutineContext().ensureActive()
                        if (!isAuthorized()) throw CancellationException("Dictation configuration changed")
                        ensureResident(modelId, modelFile, capability, tinyAsrOnly = capability == AiModelCapability.TRANSCRIPTION, onLoadFailure = audio::cancelAndJoin)
                        try {
                            if (!isAuthorized()) throw CancellationException("Dictation configuration changed")
                            val operation = currentCoroutineContext()[Job]!!
                            val result =
                                speechRuntime.dictate(audio.chunks, settings) { update ->
                                    if (operation.isActive) onUpdate(update)
                                }
                            currentCoroutineContext().ensureActive()
                            result
                        } finally {
                            // A model switch or unload cannot overtake the stream and mic cleanup.
                            audio.cancelAndJoin()
                        }
                    }
                }
            }
        }

        suspend fun transform(
            modelId: String,
            modelFile: File,
            request: io.github.trevarj.motd.ai.text.TextTransformRequest,
            isAuthorized: () -> Boolean,
        ): io.github.trevarj.motd.ai.text.TextTransformResult {
            requireModelId(modelId)
            return withRegisteredExecution(modelId, AiModelCapability.TEXT_TOOLS, isAuthorized) {
                ensureResident(modelId, modelFile, AiModelCapability.TEXT_TOOLS)
                if (!isAuthorized()) throw CancellationException("Text configuration changed")
                val result = textRuntime.transform(request)
                currentCoroutineContext().ensureActive()
                result
            }
        }

        internal suspend fun <T> withCompactTranslation(
            isAuthorized: () -> Boolean,
            block: suspend () -> T,
        ): T =
            withRegisteredExecution(null, null, isAuthorized) {
                if (!compactTranslationResident) {
                    unloadResident()
                    compactTranslationResident = true
                }
                block()
            }

        internal suspend fun releaseCompactTranslation() {
            drain({ it.capability == null }) { trimCompactTranslation() }
        }

        suspend fun cancelTextTools(unload: Boolean = false) {
            drain({ it.capability == AiModelCapability.TEXT_TOOLS }) {
                if (unload && residentCapability == AiModelCapability.TEXT_TOOLS) unloadResident()
            }
        }

        /** Must complete before the caller removes the matching model file. */
        suspend fun unloadForDeletion(modelId: String) {
            requireModelId(modelId)
            drain({ it.modelId == modelId }) {
                if (residentModelId == modelId) unloadResident()
            }
        }

        private suspend fun drain(
            matches: (Operation) -> Boolean,
            cleanup: suspend () -> Unit,
        ) {
            val self = currentCoroutineContext()[Job]
            withContext(NonCancellable) {
                val registered = synchronized(registryLock) { operations.filter(matches).map { it.job }.filter { it !== self } }
                registered.forEach { it.cancel(CancellationException("AI execution cancelled")) }
                registered.joinAll()
                executionMutex.withLock { cleanup() }
            }
        }

        private suspend fun moveToBackground() {
            synchronized(registryLock) { acceptingOperations = false }
            drain({ true }) { unloadResident() }
        }

        private suspend fun ensureResident(
            modelId: String,
            modelFile: File,
            capability: AiModelCapability,
            tinyAsrOnly: Boolean = false,
            onLoadFailure: suspend () -> Unit = {},
        ) {
            if (residentModelId == modelId && residentCapability == capability && residentReady) return
            unloadResident()
            // Record partial loads so cancellation always unloads the native model.
            residentModelId = modelId
            residentCapability = capability
            residentReady = false
            try {
                when (capability) {
                    AiModelCapability.DICTATION,
                    AiModelCapability.TRANSCRIPTION,
                    -> speechRuntime.load(modelFile, capability, tinyAsrOnly)

                    AiModelCapability.TEXT_TOOLS -> textRuntime.load(modelFile)
                }
                residentReady = true
                currentCoroutineContext().ensureActive()
            } catch (failure: Throwable) {
                residentReady = false
                try {
                    onLoadFailure()
                    unloadResident()
                } catch (cleanupFailure: Throwable) {
                    failure.addSuppressed(cleanupFailure)
                }
                throw failure
            }
        }

        private suspend fun trimCompactTranslation() {
            if (!compactTranslationResident) return
            withContext(NonCancellable + unloadDispatcher) {
                NativeTranslationRuntime.trim()
                compactTranslationResident = false
            }
        }

        private suspend fun unloadResident() {
            trimCompactTranslation()
            if (residentModelId == null) return
            withContext(NonCancellable + unloadDispatcher) {
                when (residentCapability) {
                    AiModelCapability.DICTATION,
                    AiModelCapability.TRANSCRIPTION,
                    -> speechRuntime.unload()

                    AiModelCapability.TEXT_TOOLS -> textRuntime.unload()

                    null -> Unit
                }
                residentModelId = null
                residentCapability = null
                residentReady = false
            }
        }

        private suspend fun <T> withRegisteredExecution(
            modelId: String?,
            capability: AiModelCapability?,
            isAuthorized: () -> Boolean = { true },
            block: suspend () -> T,
        ): T =
            withRegisteredOperation(modelId, capability, isAuthorized) {
                executionMutex.withLock {
                    currentCoroutineContext().ensureActive()
                    if (!isAuthorized()) throw CancellationException("Text configuration changed")
                    block()
                }
            }

        private suspend fun <T> withRegisteredOperation(
            modelId: String?,
            capability: AiModelCapability?,
            isAuthorized: () -> Boolean,
            block: suspend () -> T,
        ): T =
            coroutineScope {
                val operation = async(start = CoroutineStart.LAZY) { block() }
                val accepted =
                    synchronized(registryLock) {
                        if (!appVisibility.onScreen.value) acceptingOperations = false
                        if (!acceptingOperations || !isAuthorized()) {
                            false
                        } else {
                            operations += Operation(operation, modelId, capability)
                            true
                        }
                    }
                if (!accepted) {
                    val rejection = AiExecutionUnavailableException()
                    operation.cancel(rejection)
                    throw rejection
                }
                operation.invokeOnCompletion {
                    synchronized(registryLock) { operations.removeAll { it.job === operation } }
                }
                operation.start()
                operation.await()
            }

        private fun requireModelId(modelId: String) {
            require(isValidAiModelId(modelId)) { "Model ID must be a lowercase SHA-256" }
        }
    }
