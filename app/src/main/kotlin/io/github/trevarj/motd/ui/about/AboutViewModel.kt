package io.github.trevarj.motd.ui.about

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.trevarj.motd.attachment.AttachmentBackend
import io.github.trevarj.motd.attachment.AttachmentPrefs
import io.github.trevarj.motd.attachment.AttachmentSource
import io.github.trevarj.motd.attachment.AttachmentUploadContext
import io.github.trevarj.motd.attachment.AttachmentUploader
import io.github.trevarj.motd.attachment.PasteBackendConfig
import io.github.trevarj.motd.attachment.SOJU_FILEHOST_TOKEN
import io.github.trevarj.motd.attachment.UploadProgress
import io.github.trevarj.motd.attachment.advertisedSojuFileHostUrl
import io.github.trevarj.motd.attachment.httpsUploadUri
import io.github.trevarj.motd.attachment.normalizedConfig
import io.github.trevarj.motd.data.repo.NetworkRepository
import io.github.trevarj.motd.di.IoDispatcher
import io.github.trevarj.motd.diagnostics.DiagnosticLogger
import io.github.trevarj.motd.irc.event.IrcClientState
import io.github.trevarj.motd.service.ConnectionManager
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.URI
import javax.inject.Inject

data class AboutDiagnosticsUiState(
    val enabled: Boolean = false,
    val exporting: Boolean = false,
    val exportResult: ExportResult? = null,
    val upload: DiagnosticUploadState = DiagnosticUploadState.Idle,
)

enum class ExportResult { SUCCESS, FAILURE }

sealed interface DiagnosticUploadState {
    data object Idle : DiagnosticUploadState

    data object Preparing : DiagnosticUploadState

    data class Review(
        val backend: AttachmentBackend,
        val authority: String? = null,
        val sojuNetworks: List<DiagnosticUploadNetwork> = emptyList(),
        val available: Boolean = true,
    ) : DiagnosticUploadState

    data object Uploading : DiagnosticUploadState

    data class Uploaded(
        val url: String,
    ) : DiagnosticUploadState

    data object Failed : DiagnosticUploadState
}

data class DiagnosticUploadNetwork(
    val id: Long,
    val label: String,
    val authority: String,
)

@HiltViewModel
class AboutViewModel
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val diagnosticLogger: DiagnosticLogger,
        @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
        private val attachmentPrefs: AttachmentPrefs,
        private val attachmentUploader: AttachmentUploader,
        private val networkRepository: NetworkRepository,
        private val connectionManager: ConnectionManager,
    ) : ViewModel() {
        private val diagnosticsState = MutableStateFlow(AboutDiagnosticsUiState())
        private var pendingUpload: PendingUpload? = null
        private var uploadJob: Job? = null

        val state: StateFlow<AboutDiagnosticsUiState> =
            combine(
                diagnosticLogger.enabled,
                diagnosticsState,
            ) { enabled, diagnostics -> diagnostics.copy(enabled = enabled) }
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AboutDiagnosticsUiState())

        fun setDiagnosticLoggingEnabled(enabled: Boolean) {
            diagnosticLogger.setEnabled(enabled)
            diagnosticsState.update { it.copy(exportResult = null) }
        }

        fun export(uri: Uri) {
            if (diagnosticsState.value.exporting) return
            diagnosticsState.update { it.copy(exporting = true, exportResult = null) }
            viewModelScope.launch {
                var result: ExportResult? = null
                try {
                    val completed =
                        try {
                            withContext(ioDispatcher) {
                                val output =
                                    context.contentResolver.openOutputStream(uri, "wt")
                                        ?: throw IOException("Unable to open the selected document")
                                output.use { diagnosticLogger.exportTo(it) }
                            }
                            ExportResult.SUCCESS
                        } catch (_: IOException) {
                            ExportResult.FAILURE
                        } catch (_: SecurityException) {
                            ExportResult.FAILURE
                        }
                    ensureActive()
                    result = completed
                    diagnosticLogger.record("diagnostics", "export_finished") {
                        mapOf("success" to (completed == ExportResult.SUCCESS))
                    }
                } finally {
                    diagnosticsState.update { it.copy(exporting = false, exportResult = result) }
                }
            }
        }

        fun prepareDiagnosticUpload() {
            when (diagnosticsState.value.upload) {
                DiagnosticUploadState.Preparing, is DiagnosticUploadState.Review, DiagnosticUploadState.Uploading -> return
                else -> Unit
            }
            launchUploadStep(DiagnosticUploadState.Preparing) {
                val configured = attachmentPrefs.config.first()
                val config = normalizedConfig(configured)
                val backend = config.backend
                if (backend == AttachmentBackend.SOJU_FILEHOST) {
                    val networks = networkRepository.observeNetworks().first()
                    val connections = connectionManager.connectionStates.value
                    val expectedEndpoints = mutableMapOf<Long, String>()
                    val choices =
                        networks.mapNotNull { network ->
                            val ready = connections[network.id] as? IrcClientState.Ready ?: return@mapNotNull null
                            val url = advertisedSojuFileHostUrl(ready.isupport) ?: return@mapNotNull null
                            expectedEndpoints[network.id] = ready.isupport.getValue(SOJU_FILEHOST_TOKEN).trim()
                            DiagnosticUploadNetwork(network.id, network.name, URI.create(url).authority)
                        }
                    ensureActive()
                    if (choices.isNotEmpty()) pendingUpload = PendingUpload(config, expectedEndpoints)
                    setUploadState(DiagnosticUploadState.Review(backend, sojuNetworks = choices, available = choices.isNotEmpty()))
                } else {
                    val authority =
                        when {
                            backend == AttachmentBackend.TERMBIN -> null
                            backend == AttachmentBackend.CUSTOM_0X0 && httpsUploadUri(configured.customEndpoint) == null -> null
                            else -> httpsUploadUri(config.endpoint)?.authority
                        }
                    val available = backend == AttachmentBackend.TERMBIN || authority != null
                    ensureActive()
                    if (available) pendingUpload = PendingUpload(config)
                    setUploadState(DiagnosticUploadState.Review(backend, authority, available = available))
                }
            }
        }

        fun confirmDiagnosticUpload(networkId: Long?) {
            val pending = pendingUpload ?: return
            val uploadContext =
                if (pending.config.backend == AttachmentBackend.SOJU_FILEHOST) {
                    val selectedId = networkId ?: return
                    val expected = pending.expectedSojuEndpoints[selectedId] ?: return
                    AttachmentUploadContext(selectedId, expectedSojuFileHostUrl = expected)
                } else {
                    AttachmentUploadContext()
                }
            pendingUpload = null
            launchUploadStep(DiagnosticUploadState.Uploading) {
                val completed =
                    withContext(ioDispatcher) {
                        val file = File.createTempFile("motd-diagnostics-", ".txt", context.cacheDir)
                        try {
                            file.outputStream().use { diagnosticLogger.exportTo(it) }
                            ensureActive()
                            val source =
                                if (pending.config.backend == AttachmentBackend.TERMBIN) {
                                    if (file.length() > pending.config.sizeLimitBytes) throw IOException("Diagnostic log exceeds the upload limit")
                                    AttachmentSource.Text(file.readText(), DIAGNOSTIC_UPLOAD_NAME)
                                } else {
                                    AttachmentSource.LocalFile(file, DIAGNOSTIC_UPLOAD_NAME, "text/plain")
                                }
                            attachmentUploader
                                .upload(source, pending.config.copy(stripMetadata = false), uploadContext)
                                .filterIsInstance<UploadProgress.Complete>()
                                .firstOrNull()
                        } finally {
                            file.delete()
                        }
                    }
                ensureActive()
                setUploadState(completed?.let { DiagnosticUploadState.Uploaded(it.record.url) } ?: DiagnosticUploadState.Failed)
            }
        }

        fun cancelDiagnosticUpload() {
            val job = uploadJob
            uploadJob = null
            pendingUpload = null
            job?.cancel()
            setUploadState(DiagnosticUploadState.Idle)
        }

        private fun setUploadState(upload: DiagnosticUploadState) {
            diagnosticsState.update { it.copy(upload = upload) }
        }

        private fun launchUploadStep(
            activeState: DiagnosticUploadState,
            step: suspend CoroutineScope.() -> Unit,
        ) {
            val job =
                viewModelScope.launch(start = CoroutineStart.LAZY) {
                    try {
                        step()
                    } catch (_: IOException) {
                        ensureActive()
                        setUploadState(DiagnosticUploadState.Failed)
                    } finally {
                        if (uploadJob === coroutineContext[Job]) {
                            uploadJob = null
                            if (diagnosticsState.value.upload == activeState) setUploadState(DiagnosticUploadState.Idle)
                        }
                    }
                }
            uploadJob = job
            setUploadState(activeState)
            job.start()
        }

        private data class PendingUpload(
            val config: PasteBackendConfig,
            val expectedSojuEndpoints: Map<Long, String> = emptyMap(),
        )

        private companion object {
            const val DIAGNOSTIC_UPLOAD_NAME = "motd-diagnostics.txt"
        }
    }
