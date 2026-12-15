package io.github.trevarj.motd.ui.settings.labs

import android.net.Uri
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.trevarj.motd.R
import io.github.trevarj.motd.ai.AiCustomStyle
import io.github.trevarj.motd.ai.AiDerivedCacheCleaner
import io.github.trevarj.motd.ai.AiFeature
import io.github.trevarj.motd.ai.AiImportState
import io.github.trevarj.motd.ai.AiLabsException
import io.github.trevarj.motd.ai.AiLabsFailureKind
import io.github.trevarj.motd.ai.AiLabsRepository
import io.github.trevarj.motd.ai.AiLabsState
import io.github.trevarj.motd.ai.AiModelCapability
import io.github.trevarj.motd.ai.AiModelRecord
import io.github.trevarj.motd.ai.AiSetupPreview
import io.github.trevarj.motd.ai.AiTranslationTarget
import io.github.trevarj.motd.ai.TranscriptionSettings
import io.github.trevarj.motd.ai.WhisperCatalog
import io.github.trevarj.motd.ai.WhisperCatalogModel
import io.github.trevarj.motd.ai.WhisperCatalogState
import io.github.trevarj.motd.ai.assignedModelId
import io.github.trevarj.motd.ai.isModelReadyFor
import io.github.trevarj.motd.ai.requiredCapability
import io.github.trevarj.motd.ai.supports
import io.github.trevarj.motd.ai.transcriptionSettingsFor
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

internal data class AiImportProgress(
    val bytesCopied: Long,
    val totalBytes: Long?,
) {
    val fraction: Float?
        get() = totalBytes?.takeIf { it > 0 }?.let { (bytesCopied.toDouble() / it).coerceIn(0.0, 1.0).toFloat() }
}

internal data class AiFeatureUiState(
    val feature: AiFeature,
    val enabled: Boolean,
    val ready: Boolean,
    val assignedModel: AiModelRecord?,
    val compatibleModels: List<AiModelRecord>,
    val selectableModels: List<AiModelRecord>,
)

internal sealed interface AiSetup {
    data class Review(
        val feature: AiFeature,
        val uri: Uri?,
        val preview: AiSetupPreview? = null,
        val englishFast: Boolean = false,
        val whisper: WhisperCatalogModel? = null,
    ) : AiSetup

    data class Installing(
        val feature: AiFeature,
        val englishFast: Boolean = false,
    ) : AiSetup

    data class Failed(
        val review: Review,
        @StringRes val message: Int,
    ) : AiSetup

    data class Installed(
        val feature: AiFeature,
        val model: AiModelRecord,
    ) : AiSetup
}

internal data class AiModelUiState(
    val record: AiModelRecord,
    val assignments: Set<AiFeature>,
    val settings: TranscriptionSettings?,
)

internal data class AiLabsStatus(
    @StringRes val message: Int,
    val error: Boolean,
)

internal data class AiLabsUiState(
    val features: Map<AiFeature, AiFeatureUiState> = emptyMap(),
    val models: List<AiModelUiState> = emptyList(),
    val importProgress: AiImportProgress? = null,
    val clearingCaches: Boolean = false,
    val status: AiLabsStatus? = null,
    val customStyles: List<AiCustomStyle> = emptyList(),
    val readTranslationTarget: AiTranslationTarget? = null,
    val writeTranslationTarget: AiTranslationTarget? = null,
    val cacheTranscripts: Boolean = true,
    val setup: AiSetup? = null,
    val whisperCatalog: WhisperCatalogState? = null,
) {
    fun feature(feature: AiFeature): AiFeatureUiState = features[feature] ?: AiFeatureUiState(feature, false, false, null, emptyList(), emptyList())
}

internal class AiLabsCalls(
    val persistedState: StateFlow<AiLabsState>,
    val setFeatureEnabled: suspend (AiFeature, Boolean) -> Result<Unit>,
    val importModel: suspend (Uri, AiModelCapability) -> Result<AiModelRecord>,
    val assignModel: suspend (AiFeature, String, Boolean) -> Result<Unit>,
    val updateTranscriptionSettings: suspend (String, TranscriptionSettings) -> Result<Unit>,
    val deleteModel: suspend (String) -> Result<Unit>,
    val clearCaches: suspend () -> Result<Unit>,
    val previewSetup: suspend (AiModelCapability, Uri?, WhisperCatalogModel?) -> Result<AiSetupPreview>,
    val downloadModel: suspend (AiModelCapability, WhisperCatalogModel?) -> Result<AiModelRecord>,
    val loadWhisperCatalog: suspend (Boolean) -> WhisperCatalogState,
    val setCacheTranscripts: suspend (Boolean) -> Result<Unit>,
    val upsertCustomStyle: suspend (AiCustomStyle) -> Result<Unit>,
    val deleteCustomStyle: suspend (String) -> Result<Unit>,
    val setTranslationTarget: suspend (AiTranslationTarget, Boolean) -> Result<Unit>,
    val previewEnglishFastDownload: suspend () -> Result<AiSetupPreview>,
    val downloadEnglishFastModel: suspend () -> Result<AiModelRecord>,
) {
    @Inject
    constructor(
        repository: AiLabsRepository,
        cacheCleaner: AiDerivedCacheCleaner,
        catalog: WhisperCatalog,
    ) : this(
        persistedState = repository.state,
        setFeatureEnabled = repository::setFeatureEnabled,
        importModel = { uri, capability -> repository.importModel(uri, capability) },
        assignModel = repository::assignModel,
        updateTranscriptionSettings = repository::updateTranscriptionSettings,
        deleteModel = repository::deleteModel,
        clearCaches = cacheCleaner::clear,
        previewSetup = repository::previewSetup,
        downloadModel = { capability, whisper ->
            if (whisper == null) repository.downloadRecommendedModel(capability) else repository.downloadWhisperModel(whisper)
        },
        loadWhisperCatalog = catalog::load,
        setCacheTranscripts = repository::setCacheTranscripts,
        upsertCustomStyle = repository::upsertCustomStyle,
        deleteCustomStyle = repository::deleteCustomStyle,
        setTranslationTarget = repository::setTranslationTarget,
        previewEnglishFastDownload = repository::previewEnglishFastDownload,
        downloadEnglishFastModel = { repository.downloadEnglishFastModel() },
    )
}

@HiltViewModel
class AiLabsViewModel
    @Inject
    internal constructor(
        private val calls: AiLabsCalls,
    ) : ViewModel() {
        private val status = MutableStateFlow<AiLabsStatus?>(null)
        private val clearingCaches = MutableStateFlow(false)
        private val setup = MutableStateFlow<AiSetup?>(null)
        private val whisperCatalog = MutableStateFlow<WhisperCatalogState?>(null)
        private var catalogJob: Job? = null
        private var setupJob: Job? = null

        internal val state: StateFlow<AiLabsUiState> =
            combine(calls.persistedState, status, clearingCaches, setup, whisperCatalog, ::deriveAiLabsUiState)
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), deriveAiLabsUiState(AiLabsState(), null, false))

        internal fun loadWhisperCatalog(refresh: Boolean) {
            if (catalogJob?.isActive == true) return
            if (refresh) whisperCatalog.value = whisperCatalog.value?.copy(refresh = WhisperCatalogState.Refresh.REFRESHING)
            catalogJob = viewModelScope.launch { whisperCatalog.value = calls.loadWhisperCatalog(refresh) }
        }

        internal fun reviewWhisper(model: WhisperCatalogModel) {
            val catalog = whisperCatalog.value ?: return
            if (model !in catalog.models || !catalog.device.fit(model).available) return
            reviewSetup(AiSetup.Review(AiFeature.TRANSCRIPTION, null, whisper = model))
        }

        fun setFeatureEnabled(
            feature: AiFeature,
            enabled: Boolean,
        ) = mutate {
            calls
                .setFeatureEnabled(feature, enabled)
                .andClearTranscripts(clear = !enabled && feature == AiFeature.TRANSCRIPTION)
        }

        fun reviewSetup(
            feature: AiFeature,
            uri: Uri?,
        ) = reviewSetup(AiSetup.Review(feature, uri))

        fun reviewEnglishFastDownload(feature: AiFeature) = reviewSetup(AiSetup.Review(feature, null, englishFast = true))

        private fun reviewSetup(review: AiSetup.Review) {
            if (setup.value != null || setupJob?.isActive == true) return
            status.value = null
            setup.value = review
            setupJob =
                viewModelScope.launch {
                    val result =
                        if (review.englishFast) {
                            calls.previewEnglishFastDownload()
                        } else {
                            calls.previewSetup(review.feature.requiredCapability, review.uri, review.whisper)
                        }
                    ensureActive()
                    result.fold(
                        onSuccess = { setup.value = review.copy(preview = it) },
                        onFailure = { setup.value = AiSetup.Failed(review, it.aiLabsMessage()) },
                    )
                }
        }

        fun confirmSetup() {
            val review = setup.value as? AiSetup.Review ?: return
            if (review.preview?.hasSpace != true) return
            val capability = review.feature.requiredCapability
            setup.value = AiSetup.Installing(review.feature, review.englishFast)
            setupJob =
                viewModelScope.launch {
                    val result =
                        when {
                            review.englishFast -> calls.downloadEnglishFastModel()
                            review.uri == null -> calls.downloadModel(capability, review.whisper)
                            else -> calls.importModel(review.uri, capability)
                        }
                    ensureActive()
                    result.fold(
                        onSuccess = { setup.value = AiSetup.Installed(review.feature, it) },
                        onFailure = { setup.value = AiSetup.Failed(review, it.aiLabsMessage()) },
                    )
                }
        }

        fun retrySetup() {
            val failure = setup.value as? AiSetup.Failed ?: return
            setup.value = null
            reviewSetup(failure.review.copy(preview = null))
        }

        fun cancelSetup() {
            setupJob?.cancel()
            setup.value = null
        }

        fun setCacheTranscripts(enabled: Boolean) =
            mutate {
                calls.setCacheTranscripts(enabled).andClearTranscripts(clear = !enabled)
            }

        fun upsertCustomStyle(style: AiCustomStyle) = mutate(R.string.ai_settings_saved) { calls.upsertCustomStyle(style) }

        fun deleteCustomStyle(styleId: String) = mutate(R.string.ai_settings_saved) { calls.deleteCustomStyle(styleId) }

        fun setTranslationTarget(
            target: AiTranslationTarget,
            forDraft: Boolean,
        ) = mutate(R.string.ai_settings_saved) { calls.setTranslationTarget(target, forDraft) }

        fun assignModel(
            feature: AiFeature,
            modelId: String,
            enable: Boolean,
        ) = mutate(if (enable) R.string.ai_model_assigned else R.string.ai_settings_saved) {
            setup.value = null
            val replaced =
                calls.persistedState.value
                    .assignedModelId(feature)
                    ?.let { it != modelId } == true
            calls
                .assignModel(feature, modelId, enable)
                .andClearTranscripts(clear = replaced && feature == AiFeature.TRANSCRIPTION)
        }

        fun updateTranscriptionSettings(
            modelId: String,
            settings: TranscriptionSettings,
        ) = mutate(R.string.ai_settings_saved) { calls.updateTranscriptionSettings(modelId, settings) }

        fun deleteModel(modelId: String) =
            mutate(R.string.ai_model_deleted) {
                val speech =
                    calls.persistedState.value.models
                        .firstOrNull { it.id == modelId }
                        ?.capabilities
                        ?.contains(AiModelCapability.TRANSCRIPTION) == true
                calls.deleteModel(modelId).andClearTranscripts(clear = speech)
            }

        fun clearCaches() {
            if (clearingCaches.value) return
            status.value = null
            viewModelScope.launch {
                clearingCaches.value = true
                val result = calls.clearCaches()
                clearingCaches.value = false
                status.value =
                    result.fold(
                        onSuccess = { AiLabsStatus(R.string.ai_caches_cleared, error = false) },
                        onFailure = { AiLabsStatus(R.string.ai_error_cache_clear, error = true) },
                    )
            }
        }

        fun dismissStatus() {
            status.value = null
        }

        private suspend fun Result<Unit>.andClearTranscripts(clear: Boolean): Result<Unit> = if (isSuccess && clear) calls.clearCaches() else this

        private fun mutate(
            @StringRes successMessage: Int? = null,
            operation: suspend () -> Result<Unit>,
        ): Job {
            status.value = null
            return viewModelScope.launch {
                val result = operation()
                status.value =
                    result.fold(
                        onSuccess = { successMessage?.let { AiLabsStatus(it, error = false) } },
                        onFailure = { AiLabsStatus(it.aiLabsMessage(), error = true) },
                    )
            }
        }
    }

internal fun deriveAiLabsUiState(
    persisted: AiLabsState,
    status: AiLabsStatus?,
    clearingCaches: Boolean,
    setup: AiSetup? = null,
    whisperCatalog: WhisperCatalogState? = null,
): AiLabsUiState {
    val featureStates =
        AiFeature.entries.associateWith { feature ->
            val compatible = persisted.models.filter { it.supports(feature) }
            val assigned = persisted.assignedModelId(feature)?.let { id -> compatible.firstOrNull { it.id == id } }
            val selectable = compatible.filter { persisted.isModelReadyFor(it, feature) }
            val ready = assigned != null && assigned in selectable
            AiFeatureUiState(
                feature = feature,
                enabled = feature in persisted.enabledFeatures && ready,
                ready = ready,
                assignedModel = assigned,
                compatibleModels = compatible,
                selectableModels = selectable,
            )
        }
    val modelStates =
        persisted.models.map { model ->
            AiModelUiState(
                record = model,
                assignments = persisted.assignments.filter { it.modelId == model.id }.mapTo(linkedSetOf()) { it.feature },
                settings = persisted.transcriptionSettingsFor(model.id),
            )
        }
    val progress =
        (persisted.importState as? AiImportState.Importing)?.let {
            AiImportProgress(it.bytesCopied, it.totalBytes)
        }
    return AiLabsUiState(
        features = featureStates,
        models = modelStates,
        importProgress = progress,
        clearingCaches = clearingCaches,
        status = status,
        customStyles = persisted.customStyles,
        readTranslationTarget = persisted.readTranslationTarget,
        writeTranslationTarget = persisted.writeTranslationTarget,
        cacheTranscripts = persisted.cacheTranscripts,
        setup = setup,
        whisperCatalog = whisperCatalog,
    )
}

@StringRes
internal fun Throwable.aiLabsMessage(): Int = ((this as? AiLabsException)?.kind ?: AiLabsFailureKind.INTERNAL).messageResource()

@StringRes
internal fun AiLabsFailureKind.messageResource(): Int =
    when (this) {
        AiLabsFailureKind.SOURCE_PERMISSION -> R.string.ai_error_source_permission
        AiLabsFailureKind.SOURCE_OPEN -> R.string.ai_error_source_open
        AiLabsFailureKind.SOURCE_READ -> R.string.ai_error_source_read
        AiLabsFailureKind.STORAGE_WRITE -> R.string.ai_error_storage_write
        AiLabsFailureKind.TOO_LARGE -> R.string.ai_error_too_large
        AiLabsFailureKind.INSUFFICIENT_SPACE -> R.string.ai_error_insufficient_space
        AiLabsFailureKind.TRUNCATED_MODEL -> R.string.ai_error_truncated_model
        AiLabsFailureKind.INVALID_FORMAT -> R.string.ai_error_invalid_format
        AiLabsFailureKind.CORRUPT_MODEL -> R.string.ai_error_corrupt_model
        AiLabsFailureKind.UNSUPPORTED_ROLE -> R.string.ai_error_unsupported_role
        AiLabsFailureKind.UNSUPPORTED_ARCHITECTURE -> R.string.ai_error_unsupported_architecture
        AiLabsFailureKind.NATIVE_OUT_OF_MEMORY -> R.string.ai_error_native_out_of_memory
        AiLabsFailureKind.RUNTIME_FAILURE -> R.string.ai_error_runtime
        AiLabsFailureKind.ATOMIC_INSTALL -> R.string.ai_error_atomic_install
        AiLabsFailureKind.DELETION -> R.string.ai_error_deletion
        AiLabsFailureKind.MODEL_NOT_FOUND -> R.string.ai_error_model_not_found
        AiLabsFailureKind.MODEL_NOT_READY -> R.string.ai_error_model_not_ready
        AiLabsFailureKind.INVALID_SETTINGS -> R.string.ai_error_invalid_settings
        AiLabsFailureKind.PERSISTENCE -> R.string.ai_error_persistence
        AiLabsFailureKind.NETWORK -> R.string.ai_error_network
        AiLabsFailureKind.CHECKSUM_MISMATCH -> R.string.ai_error_checksum_mismatch
        AiLabsFailureKind.INTERNAL -> R.string.ai_error_internal
    }
