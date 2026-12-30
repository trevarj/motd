package io.github.trevarj.motd.ai.translation

import dagger.BindsOptionalOf
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

@Module
@InstallIn(SingletonComponent::class)
internal interface OptionalTranslationModule {
    @BindsOptionalOf
    fun googleTranslation(): GoogleTranslation
}

internal interface GoogleTranslation {
    val languages: Set<String>

    val badge: TranslationBadge

    suspend fun identify(text: String): String?

    suspend fun downloaded(): Set<String>

    suspend fun download(language: String)

    suspend fun remove(language: String)

    suspend fun translate(
        direction: TranslationDirection,
        text: String,
    ): String
}

internal enum class LanguagePackOperation { DOWNLOADING, REMOVING, DOWNLOAD_FAILED, REMOVE_FAILED }

internal data class GoogleLanguagePackState(
    val installed: Set<String>? = null,
    val operations: Map<String, LanguagePackOperation> = emptyMap(),
    val checkFailed: Boolean = false,
)

internal class GoogleLanguagePacks(
    private val engine: GoogleTranslation,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
    private val onRemoval: () -> Unit,
) {
    private val mutableState = MutableStateFlow(GoogleLanguagePackState())
    val state = mutableState.asStateFlow()
    private val reads = Mutex()

    private class Pending(
        val remove: Boolean,
        val task: Deferred<Boolean>,
    )

    private val pending = mutableMapOf<String, Pending>()

    suspend fun refresh(): Set<String>? =
        withContext(io) {
            reads.withLock {
                val installed =
                    try {
                        val reported = engine.downloaded()
                        if ("en" in reported) reported - "en" else reported
                    } catch (_: Exception) {
                        currentCoroutineContext().ensureActive()
                        mutableState.update { it.copy(checkFailed = true) }
                        return@withLock null
                    }
                mutableState.update { state ->
                    state.copy(
                        installed = installed,
                        checkFailed = false,
                        operations =
                            state.operations.filterNot { (language, operation) ->
                                operation == LanguagePackOperation.DOWNLOAD_FAILED && language in installed ||
                                    operation == LanguagePackOperation.REMOVE_FAILED && language !in installed
                            },
                    )
                }
                synchronized(this@GoogleLanguagePacks) {
                    if (pending.isEmpty()) installed else installed - pending.keys
                }
            }
        }

    // ML Kit owns the transfer and provides no cancellation token. Only the language, never
    // the message or draft awaiting it, may outlive the requesting screen.
    @Synchronized
    fun change(
        language: String,
        remove: Boolean,
    ): Deferred<Boolean> {
        require(language != "en" && language in engine.languages)
        val previous = pending[language]
        if (previous != null && previous.remove == remove) return previous.task
        val operation = if (remove) LanguagePackOperation.REMOVING else LanguagePackOperation.DOWNLOADING
        mutableState.update { it.copy(operations = it.operations + (language to operation)) }
        if (remove) onRemoval()
        val task =
            scope.async(io, start = CoroutineStart.LAZY) {
                previous?.task?.join()
                val success =
                    try {
                        if (remove) engine.remove(language) else engine.download(language)
                        true
                    } catch (_: Exception) {
                        currentCoroutineContext().ensureActive()
                        false
                    }
                reads.withLock {
                    synchronized(this@GoogleLanguagePacks) {
                        val latest = pending[language]?.task === coroutineContext.job
                        if (latest) pending.remove(language)
                        mutableState.update {
                            val installed =
                                when {
                                    !success -> it.installed
                                    remove -> it.installed.orEmpty() - language
                                    else -> it.installed.orEmpty() + language
                                }
                            val operations =
                                when {
                                    !latest -> it.operations
                                    success -> it.operations - language
                                    remove -> it.operations + (language to LanguagePackOperation.REMOVE_FAILED)
                                    else -> it.operations + (language to LanguagePackOperation.DOWNLOAD_FAILED)
                                }
                            it.copy(installed = installed, operations = operations)
                        }
                    }
                }
                success
            }
        pending[language] = Pending(remove, task)
        task.start()
        return task
    }
}
