package io.github.trevarj.motd.diagnostics

import android.content.Context
import android.os.Build
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.trevarj.motd.BuildConfig
import io.github.trevarj.motd.di.IoDispatcher
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.io.OutputStream
import java.security.MessageDigest
import java.time.Instant
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Opt-in, app-owned diagnostic journal.
 *
 * Call sites provide only classification and identity metadata. Message bodies, nicks, hosts,
 * accounts, endpoints, credentials, and other user data must never be passed as fields. Values
 * needed for correlation can be represented with [fingerprint], which produces a short one-way
 * digest. Known sensitive field names are omitted as defense in depth. The journal is bounded to
 * two 512 KiB files and is excluded from Android backup.
 */
interface DiagnosticLogger {
    val enabled: StateFlow<Boolean>

    fun setEnabled(enabled: Boolean)

    fun record(
        component: String,
        event: String,
        fields: () -> Map<String, Any?> = { emptyMap() },
    )

    fun fingerprint(value: String?): String?

    suspend fun exportTo(output: OutputStream)

    object Noop : DiagnosticLogger {
        override val enabled: StateFlow<Boolean> = MutableStateFlow(false)

        override fun setEnabled(enabled: Boolean) = Unit

        override fun record(
            component: String,
            event: String,
            fields: () -> Map<String, Any?>,
        ) = Unit

        override fun fingerprint(value: String?): String? = diagnosticFingerprint(value)

        override suspend fun exportTo(output: OutputStream) = Unit
    }
}

@Singleton
class FileDiagnosticLogger
    @Inject
    constructor(
        @ApplicationContext context: Context,
        @IoDispatcher ioDispatcher: CoroutineDispatcher,
    ) : DiagnosticLogger {
        private val appContext = context.applicationContext
        private val preferences = appContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        private val directory = File(appContext.filesDir, DIRECTORY)
        private val currentFile = File(directory, CURRENT_FILE)
        private val previousFile = File(directory, PREVIOUS_FILE)
        private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
        private val wake = Channel<Unit>(Channel.CONFLATED)
        private val pendingLock = Any()
        private val pending = ArrayDeque<Command>()
        private var pendingAppends = 0
        private val droppedAppends = AtomicLong(0)
        private val sequence = AtomicLong(0)
        private val _enabled = MutableStateFlow(preferences.getBoolean(ENABLED, false))

        @Volatile
        internal var historyBenchmarkLandmarks =
            BuildConfig.BUILD_TYPE == "historybench" && preferences.getBoolean(HISTORY_BENCHMARK_LANDMARKS, false)
            private set

        internal var maxFileBytes: Long = MAX_FILE_BYTES
        internal var maxPendingAppends: Int = MAX_PENDING_APPENDS
        internal val pendingAppendCount: Int get() = synchronized(pendingLock) { pendingAppends }

        override val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

        init {
            scope.launch {
                for (ignored in wake) {
                    while (true) {
                        val command = pollCommand()
                        if (command is Command.Append) {
                            append(command.line)
                            continue
                        }
                        when (command) {
                            null -> {
                                val dropped = flushDroppedAppends()
                                if (dropped == 0L) break
                            }

                            Command.Clear -> {
                                clearFiles()
                            }

                            is Command.Export -> {
                                flushDroppedAppends()
                                runCatching { exportFiles(command.output) }
                                    .fold(command.done::complete) { command.done.completeExceptionally(it) }
                            }

                            is Command.Append -> {
                                error("handled above")
                            }
                        }
                    }
                }
            }
        }

        override fun setEnabled(enabled: Boolean) {
            if (_enabled.value == enabled) return
            if (enabled) {
                // A newly enabled trace starts from a clean boundary so an exported report cannot
                // accidentally contain an older diagnostic session.
                enqueueControl(Command.Clear)
                preferences.edit { putBoolean(ENABLED, true) }
                _enabled.value = true
                record("diagnostics", "enabled")
            } else {
                record("diagnostics", "disabled")
                _enabled.value = false
                preferences.edit { putBoolean(ENABLED, false) }
            }
        }

        internal fun enableHistoryBenchmarkDiagnostics(landmarksOnly: Boolean) {
            check(BuildConfig.BUILD_TYPE == "historybench")
            historyBenchmarkLandmarks = landmarksOnly
            setEnabled(true)
            check(
                preferences
                    .edit()
                    .putBoolean(ENABLED, true)
                    .putBoolean(HISTORY_BENCHMARK_LANDMARKS, landmarksOnly)
                    .commit(),
            ) {
                "Could not persist history benchmark diagnostics"
            }
        }

        override fun record(
            component: String,
            event: String,
            fields: () -> Map<String, Any?>,
        ) {
            if (!_enabled.value) return
            if (BuildConfig.BUILD_TYPE == "historybench" && historyBenchmarkLandmarks && !isHistoryBenchmarkLandmark(component, event)) return
            val line =
                formatDiagnosticLine(
                    timestamp = Instant.now().toString(),
                    sequence = sequence.incrementAndGet(),
                    component = component,
                    event = event,
                    fields = fields(),
                )
            enqueueAppend(line)
        }

        override fun fingerprint(value: String?): String? = diagnosticFingerprint(value)

        override suspend fun exportTo(output: OutputStream) {
            val done = CompletableDeferred<Unit>()
            enqueueControl(Command.Export(output, done))
            done.await()
        }

        private fun enqueueAppend(line: String) {
            val accepted =
                synchronized(pendingLock) {
                    if (pendingAppends >= maxPendingAppends) {
                        false
                    } else {
                        pending.addLast(Command.Append(line))
                        pendingAppends++
                        true
                    }
                }
            if (!accepted) droppedAppends.incrementAndGet()
            wake.trySend(Unit)
        }

        private fun enqueueControl(command: Command) {
            synchronized(pendingLock) { pending.addLast(command) }
            wake.trySend(Unit)
        }

        private fun pollCommand(): Command? =
            synchronized(pendingLock) {
                pending.removeFirstOrNull()?.also { if (it is Command.Append) pendingAppends-- }
            }

        private fun flushDroppedAppends(): Long =
            droppedAppends.getAndSet(0).also { count ->
                if (count > 0) append(droppedLine(count))
            }

        private fun droppedLine(count: Long): String =
            formatDiagnosticLine(
                timestamp = Instant.now().toString(),
                sequence = sequence.incrementAndGet(),
                component = "diagnostics",
                event = "events_dropped",
                fields = mapOf("count" to count),
            )

        private fun append(line: String) {
            directory.mkdirs()
            val bytes = (line + '\n').toByteArray(Charsets.UTF_8)
            if (currentFile.length() + bytes.size > maxFileBytes) {
                previousFile.delete()
                if (!currentFile.renameTo(previousFile)) currentFile.delete()
            }
            currentFile.appendBytes(bytes)
        }

        private fun clearFiles() {
            currentFile.delete()
            previousFile.delete()
        }

        private fun exportFiles(output: OutputStream) {
            val writer = output.bufferedWriter(Charsets.UTF_8)
            writer.appendLine("# motd diagnostic log")
            writer.appendLine("# app=${BuildConfig.VERSION_NAME} build=${BuildConfig.BUILD_TYPE} sdk=${Build.VERSION.SDK_INT}")
            writer.appendLine("# Generated ${Instant.now()}; message bodies and user identifiers are not recorded.")
            if (!previousFile.exists() && !currentFile.exists()) writer.appendLine("# No diagnostic events captured.")
            listOf(previousFile, currentFile).filter(File::exists).forEach { file ->
                file.forEachLine(Charsets.UTF_8, writer::appendLine)
            }
            writer.flush()
        }

        private sealed interface Command {
            data class Append(
                val line: String,
            ) : Command

            data object Clear : Command

            data class Export(
                val output: OutputStream,
                val done: CompletableDeferred<Unit>,
            ) : Command
        }

        private companion object {
            const val PREFERENCES = "diagnostic_logging"
            const val ENABLED = "enabled"
            const val HISTORY_BENCHMARK_LANDMARKS = "history_benchmark_landmarks"
            const val DIRECTORY = "diagnostics"
            const val CURRENT_FILE = "motd-diagnostics.log"
            const val PREVIOUS_FILE = "motd-diagnostics.log.1"
            const val MAX_FILE_BYTES = 512L * 1024L
            const val MAX_PENDING_APPENDS = 512

            fun isHistoryBenchmarkLandmark(
                component: String,
                event: String,
            ): Boolean {
                if (component == "history") {
                    return when (event) {
                        "network_sync_started",
                        "network_sync_finished",
                        "batch_started",
                        "batch_finished",
                        "latest_wire_finished",
                        "page_transaction_committed",
                        "catch_up_wave_two_started",
                        "overflow_request_started",
                        "catch_up_finished",
                        "catch_up_incomplete",
                        "catch_up_failed",
                        "target_history_refused",
                        "target_history_timed_out",
                        -> true

                        else -> false
                    }
                }
                return when (component) {
                    "app" -> event == "process_started"
                    "connections" -> event == "state_changed"
                    "diagnostics" -> event == "enabled" || event == "disabled"
                    else -> false
                }
            }
        }
    }

internal fun diagnosticFingerprint(value: String?): String? {
    if (value == null) return null
    val bytes = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
    return bytes.take(8).joinToString("") { "%02x".format(it) }
}

internal fun formatDiagnosticLine(
    timestamp: String,
    sequence: Long,
    component: String,
    event: String,
    fields: Map<String, Any?>,
): String =
    buildString {
        append(timestamp)
        append(" seq=").append(sequence)
        append(" component=").append(sanitizeDiagnosticValue(component))
        append(" event=").append(sanitizeDiagnosticValue(event))
        fields.toSortedMap().forEach { (key, value) ->
            if (value != null) {
                append(' ')
                append(sanitizeDiagnosticValue(key))
                append('=')
                append(
                    if (key.lowercase() in SENSITIVE_FIELD_NAMES) {
                        "[omitted]"
                    } else {
                        sanitizeDiagnosticValue(value.toString())
                    },
                )
            }
        }
    }

private fun sanitizeDiagnosticValue(value: String): String =
    value
        .replace(Regex("[\\r\\n\\t ]+"), "_")
        .take(256)

private val SENSITIVE_FIELD_NAMES =
    setOf(
        "account",
        "body",
        "credential",
        "endpoint",
        "host",
        "message",
        "nick",
        "password",
        "reason",
        "sender",
        "text",
        "token",
    )
