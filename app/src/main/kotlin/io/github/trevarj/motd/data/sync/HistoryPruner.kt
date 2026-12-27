package io.github.trevarj.motd.data.sync

import io.github.trevarj.motd.data.db.MotdDatabase
import io.github.trevarj.motd.data.prefs.HistoryPolicy
import io.github.trevarj.motd.data.prefs.HistoryRetention
import io.github.trevarj.motd.data.prefs.MAX_CUSTOM_RETENTION_ROWS
import io.github.trevarj.motd.data.prefs.MIN_CUSTOM_RETENTION_ROWS
import io.github.trevarj.motd.data.prefs.SettingsRepository
import io.github.trevarj.motd.data.prefs.historyPolicy
import io.github.trevarj.motd.di.ApplicationScope
import io.github.trevarj.motd.di.IoDispatcher
import io.github.trevarj.motd.diagnostics.DiagnosticLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** Trims locally retained history to the configured [HistoryRetention]. */
interface HistoryPruner {
    /** Prune one network's rooms (null: every network) off the caller's thread. */
    fun schedule(networkId: Long?)

    object Noop : HistoryPruner {
        override fun schedule(networkId: Long?) = Unit
    }
}

enum class HistoryAction { APPLY, COMPACT, AUTOMATIC }

enum class HistoryPhase { SAVING, PRUNING, REWRITING, CHECKPOINTING }

data class HistoryProgress(
    val action: HistoryAction,
    val phase: HistoryPhase,
    val removed: Long = 0,
)

data class HistoryResult(
    val action: HistoryAction,
    val removed: Long,
    val beforeBytes: Long?,
    val afterBytes: Long?,
    val rewritten: Boolean,
    val failure: HistoryPhase?,
    val networkId: Long?,
)

data class HistoryMaintenance(
    val progress: HistoryProgress? = null,
    val result: HistoryResult? = null,
    val failedDraft: HistoryPolicy? = null,
    val revision: Long = 0,
)

data class HistoryMeasurement(
    val bytes: Long?,
    val profile: DatabaseProfile?,
)

@Singleton
class HistoryPrunerImpl
    @Inject
    constructor(
        db: MotdDatabase,
        private val settingsRepository: SettingsRepository,
        @param:ApplicationScope private val scope: CoroutineScope,
        private val diagnostics: DiagnosticLogger = DiagnosticLogger.Noop,
        @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    ) : HistoryPruner {
        private val storage = HistoryStorage(db)
        private val state = MutableStateFlow(HistoryMaintenance())
        val maintenance = state.asStateFlow()

        private val gate = Any()
        private val pending = linkedSetOf<Long?>()
        private var expectedChange: HistoryPolicy? = null

        private data class Request(
            val action: HistoryAction,
            val networkId: Long? = null,
            val draft: HistoryPolicy? = null,
            val retry: HistoryResult? = null,
        ) {
            val initial =
                HistoryProgress(
                    action,
                    retry?.failure ?: if (draft == null) HistoryPhase.PRUNING else HistoryPhase.SAVING,
                    retry?.removed ?: 0,
                )
        }

        /** A tightened retention takes effect immediately instead of at the next reconnect sync. */
        fun start() {
            settingsRepository.settings
                .map { it.historyPolicy }
                .distinctUntilChanged { a, b -> a.channelRows == b.channelRows && a.queryRows == b.queryRows }
                .drop(1)
                .onEach { policy ->
                    val applied =
                        synchronized(gate) {
                            val expected = expectedChange
                            expectedChange = null
                            expected == policy
                        }
                    if (!applied) schedule(null)
                }.launchIn(scope)
        }

        override fun schedule(networkId: Long?) {
            submit(Request(HistoryAction.AUTOMATIC, networkId))
        }

        fun applyLimits(policy: HistoryPolicy): Boolean {
            if (policy.retention == HistoryRetention.CUSTOM && policy.customRows !in MIN_CUSTOM_RETENTION_ROWS..MAX_CUSTOM_RETENTION_ROWS) return false
            return submit(Request(HistoryAction.APPLY, draft = policy))
        }

        fun compact(): Boolean = submit(Request(HistoryAction.COMPACT))

        fun retry(result: HistoryResult): Boolean {
            if (result.failure == null || result.failure == HistoryPhase.SAVING) return false
            return submit(Request(result.action, result.networkId, retry = result))
        }

        fun dismiss(result: HistoryResult) {
            synchronized(gate) {
                val current = state.value
                if (current.progress == null && current.result === result) {
                    state.value = current.copy(result = null, failedDraft = null)
                }
            }
        }

        private fun submit(request: Request): Boolean {
            synchronized(gate) {
                val current = state.value
                if (request.retry != null && request.retry !== current.result) return false
                if (current.progress != null) {
                    if (request.action == HistoryAction.AUTOMATIC && request.retry == null && null !in pending) {
                        if (request.networkId == null) pending.clear()
                        pending.add(request.networkId)
                    }
                    return false
                }
                state.value = current.copy(progress = request.initial)
            }
            scope.launch(ioDispatcher) {
                var next: Request? = request
                while (next != null) {
                    val active = next
                    val result = execute(active)
                    next = finish(active, result)
                }
            }
            return true
        }

        private fun finish(
            request: Request,
            result: HistoryResult,
        ): Request? =
            synchronized(gate) {
                val next = if (pending.isEmpty()) null else Request(HistoryAction.AUTOMATIC, pending.first().also { pending.remove(it) })
                val current = state.value
                val silent = result.action == HistoryAction.AUTOMATIC && result.failure == null && result.removed == 0L && request.retry == null
                if (result.failure == HistoryPhase.SAVING) expectedChange = null
                state.value =
                    HistoryMaintenance(
                        progress = next?.initial,
                        result = if (silent) current.result else result,
                        failedDraft =
                            when {
                                result.failure == HistoryPhase.SAVING -> request.draft
                                request.draft != null -> null
                                else -> current.failedDraft
                            },
                        revision = current.revision + 1,
                    )
                next
            }

        private suspend fun execute(request: Request): HistoryResult {
            var progress = request.initial
            val before = if (request.retry != null) request.retry.beforeBytes else measureBytes()

            fun publish(updated: HistoryProgress) {
                progress = updated
                state.value = state.value.copy(progress = updated)
            }

            var failure: HistoryPhase? = null
            try {
                request.draft?.let { policy ->
                    synchronized(gate) { expectedChange = policy }
                    settingsRepository.setHistoryRetention(policy)
                    publish(progress.copy(phase = HistoryPhase.PRUNING))
                }
                if (progress.phase == HistoryPhase.PRUNING) {
                    val settings = settingsRepository.settings.first()
                    val policy = settings.historyPolicy
                    storage.prune(request.networkId, policy.channelRows, policy.queryRows) { count ->
                        publish(progress.copy(removed = progress.removed + count))
                    }
                    if (progress.removed > 0) {
                        diagnostics.record("history", "pruned") { mapOf("network_id" to request.networkId, "rows" to progress.removed) }
                    }
                    val rewrite =
                        request.action == HistoryAction.COMPACT ||
                            (progress.removed > 0 && settings.autoCompactMb > 0 && storage.reclaimableBytes() >= settings.autoCompactMb * 1_000_000L)
                    if (rewrite) {
                        publish(progress.copy(phase = HistoryPhase.REWRITING))
                    } else if (progress.removed > 0) {
                        storage.releasePages()
                    }
                }
                if (progress.phase == HistoryPhase.REWRITING) {
                    storage.rewrite()
                    publish(progress.copy(phase = HistoryPhase.CHECKPOINTING))
                }
                if (progress.phase == HistoryPhase.CHECKPOINTING) storage.checkpoint()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                failure = progress.phase
                diagnostics.record("history", "maintenance_failed") { mapOf("phase" to progress.phase.name, "error" to error.javaClass.simpleName) }
            }
            val after = measureBytes()
            val rewritten = progress.phase == HistoryPhase.CHECKPOINTING
            if (rewritten && failure == null) {
                diagnostics.record("history", "database_compacted") {
                    mapOf("before_bytes" to before, "after_bytes" to after, "automatic" to (request.action != HistoryAction.COMPACT))
                }
            }
            return HistoryResult(request.action, progress.removed, before, after, rewritten, failure, request.networkId)
        }

        private fun measureBytes(): Long? =
            try {
                storage.fileBytes()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                diagnostics.record("history", "size_failed") { mapOf("error" to error.javaClass.simpleName) }
                null
            }

        suspend fun measure(): HistoryMeasurement =
            withContext(ioDispatcher) {
                val profile =
                    try {
                        storage.profile()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        diagnostics.record("history", "profile_failed") { mapOf("error" to error.javaClass.simpleName) }
                        null
                    }
                HistoryMeasurement(measureBytes(), profile)
            }
    }
