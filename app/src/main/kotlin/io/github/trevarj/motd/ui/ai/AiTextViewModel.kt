package io.github.trevarj.motd.ui.ai

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.trevarj.motd.ai.AiCustomStyle
import io.github.trevarj.motd.ai.AiExecutionCoordinator
import io.github.trevarj.motd.ai.AiFeature
import io.github.trevarj.motd.ai.AiLabsRepository
import io.github.trevarj.motd.ai.AiLabsState
import io.github.trevarj.motd.ai.AiModelCapability
import io.github.trevarj.motd.ai.AiRuntimeException
import io.github.trevarj.motd.ai.AiRuntimeFailure
import io.github.trevarj.motd.ai.AiTranslationTarget
import io.github.trevarj.motd.ai.TextToolsConfiguration
import io.github.trevarj.motd.ai.aiTranslationTargets
import io.github.trevarj.motd.ai.assignedModelId
import io.github.trevarj.motd.ai.defaultAiCpuThreads
import io.github.trevarj.motd.ai.isModelReadyFor
import io.github.trevarj.motd.ai.isValid
import io.github.trevarj.motd.ai.isValidAiText
import io.github.trevarj.motd.ai.text.TextOperation
import io.github.trevarj.motd.ai.text.TextTermination
import io.github.trevarj.motd.ai.text.TextTransformRequest
import io.github.trevarj.motd.ai.text.TextTransformResult
import io.github.trevarj.motd.ai.translation.TranslationDirection
import io.github.trevarj.motd.ai.translation.TranslationLease
import io.github.trevarj.motd.ai.translation.TranslationRepository
import io.github.trevarj.motd.audio.isCanonicalVoiceFallback
import io.github.trevarj.motd.data.db.MessageEntity
import io.github.trevarj.motd.data.db.MessageKind
import io.github.trevarj.motd.data.repo.MessageRepository
import io.github.trevarj.motd.irc.format.plainIrcText
import io.github.trevarj.motd.ui.chat.DictationDraftTool
import io.github.trevarj.motd.ui.chat.aiProsePrefix
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.IOException
import javax.inject.Inject

data class AiComposerDraftSnapshot(
    val requestId: Long,
    val roomId: Long,
    val revision: Long,
    val text: String,
    val replyToEventId: Long?,
    // Empty for an ordinary message, null for a preview-only command or room.
    val prosePrefix: String? = "",
) {
    internal fun canApply(text: String): Boolean = prosePrefix != null && text.isNotBlank() && text.isValidAiText(65_536) && aiProsePrefix(text) == prosePrefix
}

sealed interface AiTextSource {
    data class Composer(
        val draft: AiComposerDraftSnapshot,
    ) : AiTextSource

    data class StoredMessage(
        val roomId: Long,
        val eventId: Long,
        val msgid: String?,
        val text: String,
    ) : AiTextSource

    data class TransientMessage(
        val key: String,
        val text: String,
        val roomId: Long? = null,
        val msgid: String? = null,
    ) : AiTextSource
}

data class AiTextAction(
    val operation: TextOperation,
    val customStyleId: String? = null,
    val translationTarget: AiTranslationTarget? = null,
    val direction: TranslationDirection? = null,
)

sealed interface AiTextUiState {
    data object Closed : AiTextUiState

    data object DraftUnavailable : AiTextUiState

    data class Choosing(
        val source: AiTextSource,
        val styleSaveFailed: Boolean = false,
        val initialOperation: TextOperation? = null,
    ) : AiTextUiState

    data class Running(
        val requestId: Long,
        val source: AiTextSource,
        val action: AiTextAction,
    ) : AiTextUiState

    data class Result(
        val requestId: Long,
        val source: AiTextSource,
        val original: String,
        val result: TextTransformResult,
        val configurationVersion: Long,
        val action: AiTextAction,
    ) : AiTextUiState {
        val complete = result.termination == TextTermination.EOG
        val unchanged = complete && action.operation == TextOperation.CORRECT && result.text == original
        val canApply = complete && !unchanged && source is AiTextSource.Composer && source.draft.canApply(result.text)
    }

    data class Failed(
        val source: AiTextSource?,
        val failure: AiRuntimeFailure,
    ) : AiTextUiState
}

internal fun aiTextEligibility(message: MessageEntity): Boolean = message.kind != MessageKind.REDACTED && plainIrcText(message.text).isNotBlank() && !isCanonicalVoiceFallback(message.text)

internal fun AiTextSource.body(): String =
    when (this) {
        is AiTextSource.Composer -> plainIrcText(draft.text)
        is AiTextSource.StoredMessage -> text
        is AiTextSource.TransientMessage -> text
    }

fun AiTextUiState.source(): AiTextSource? =
    when (this) {
        AiTextUiState.Closed, AiTextUiState.DraftUnavailable -> null
        is AiTextUiState.Choosing -> source
        is AiTextUiState.Running -> source
        is AiTextUiState.Result -> source
        is AiTextUiState.Failed -> source
    }

@HiltViewModel
class AiTextViewModel
    @Inject
    constructor(
        private val repository: AiLabsRepository,
        private val coordinator: AiExecutionCoordinator,
        private val messages: MessageRepository,
        private val translation: TranslationRepository,
    ) : ViewModel() {
        private val mutableState = MutableStateFlow<AiTextUiState>(AiTextUiState.Closed)
        val state: StateFlow<AiTextUiState> = mutableState.asStateFlow()
        val labsState: StateFlow<AiLabsState> = repository.state
        val translationState = translation.state
        val editingAvailable =
            labsState.map { it.editingReady() }.stateIn(viewModelScope, SharingStarted.Eagerly, labsState.value.editingReady())
        val translationAvailable = translationAvailable(forDraft = false)
        val draftTranslationAvailable = translationAvailable(forDraft = true)
        private var token = 0L
        private var lease = 0L
        private var request: Job? = null
        private var observer: Job? = null
        private var source: AiTextSource? = null
        private var generatedVersion: Long? = null
        private var generatedTranslation: TranslationLease? = null
        private var legacyTranslationVersion: Long? = null

        init {
            viewModelScope.launch {
                repository.textToolsVersion.collect { version ->
                    if (generatedVersion?.let { it != version } == true) close()
                }
            }
            viewModelScope.launch {
                translation.version.collect { version ->
                    if (generatedTranslation?.let { it.version != version } == true ||
                        legacyTranslationVersion?.let { it != version } == true
                    ) {
                        close()
                    }
                }
            }
            viewModelScope.launch {
                combine(editingAvailable, translationAvailable, draftTranslationAvailable, ::Triple).collect { (editing, incoming, drafts) ->
                    when (source) {
                        is AiTextSource.Composer -> if (!editing && !drafts) close()
                        is AiTextSource.StoredMessage, is AiTextSource.TransientMessage -> if (!incoming) close()
                        null -> Unit
                    }
                }
            }
        }

        private fun AiLabsState.editingReady(): Boolean {
            val model = models.firstOrNull { it.id == assignedModelId(AiFeature.TEXT_TOOLS) }
            return AiFeature.TEXT_TOOLS in enabledFeatures && model != null && isModelReadyFor(model, AiModelCapability.TEXT_TOOLS)
        }

        private fun translationAvailable(forDraft: Boolean): StateFlow<Boolean> =
            combine(editingAvailable, translationState) { editing, settings ->
                if (settings.enabled) settings.available(forDraft) else editing
            }.stateIn(
                viewModelScope,
                SharingStarted.Eagerly,
                if (translationState.value.enabled) translationState.value.available(forDraft) else editingAvailable.value,
            )

        fun rememberDraftTool(tool: String) {
            viewModelScope.launch {
                try {
                    translation.rememberDraftTool(tool)
                } catch (_: IOException) {
                    Unit
                }
            }
        }

        private fun replace(
            next: AiTextSource?,
            initialOperation: TextOperation? = null,
        ) {
            token++
            lease++
            source = next
            generatedVersion = null
            generatedTranslation = null
            legacyTranslationVersion = null
            mutableState.value = next?.let { AiTextUiState.Choosing(it, initialOperation = initialOperation) } ?: AiTextUiState.Closed
            request?.cancel()
            observer?.cancel()
            observer = null
        }

        fun openComposer(
            snapshot: AiComposerDraftSnapshot,
            initialOperation: TextOperation? = null,
        ) {
            val operation = initialOperation ?: if (!editingAvailable.value) TextOperation.TRANSLATE else null
            replace(AiTextSource.Composer(snapshot), operation)
            when (operation) {
                TextOperation.CORRECT -> generate(AiTextAction(operation))
                TextOperation.TRANSLATE -> if (initialOperation != null && translationState.value.available(forDraft = true)) generate(AiTextAction(operation))
                else -> Unit
            }
        }

        fun openStoredMessage(
            roomId: Long,
            eventId: Long,
        ) {
            replace(null)
            val selectedToken = lease
            observer =
                viewModelScope.launch {
                    val initial = messages.byId(eventId)
                    if (lease != selectedToken) return@launch
                    if (initial == null) {
                        mutableState.value = AiTextUiState.Failed(null, AiRuntimeFailure.NO_TEXT)
                        return@launch
                    }
                    var frozen: String? = null
                    messages.observeReplyTarget(roomId, eventId, initial.msgid).collect { row ->
                        if (lease != selectedToken) return@collect
                        if (row == null || row.kind == MessageKind.REDACTED) {
                            close()
                            return@collect
                        }
                        if (!aiTextEligibility(row)) {
                            if (frozen != null) {
                                close()
                            } else {
                                lease++
                                mutableState.value = AiTextUiState.Failed(null, AiRuntimeFailure.NO_TEXT)
                                observer?.cancel()
                            }
                            return@collect
                        }
                        if (frozen != null && row.text != frozen) {
                            close()
                            return@collect
                        }
                        if (frozen == null) {
                            frozen = row.text
                            source = AiTextSource.StoredMessage(roomId, row.id, row.msgid, row.text)
                            mutableState.value = AiTextUiState.Choosing(source!!)
                        }
                    }
                }
        }

        fun openTransientMessage(next: AiTextSource.TransientMessage) {
            replace(next)
            if (plainIrcText(next.text).isBlank() || isCanonicalVoiceFallback(next.text)) {
                mutableState.value = AiTextUiState.Failed(next, AiRuntimeFailure.NO_TEXT)
                return
            }
            val room = next.roomId ?: return
            val msgid = next.msgid ?: return
            val selectedToken = lease
            observer =
                viewModelScope.launch {
                    var seenLocalMatch = false
                    messages.observeReplyTarget(room, null, msgid).collect { row ->
                        if (lease != selectedToken) return@collect
                        if (row == null) {
                            if (seenLocalMatch) close()
                        } else {
                            seenLocalMatch = true
                            if (!aiTextEligibility(row) || row.text != next.text) close()
                        }
                    }
                }
        }

        fun updateTransientMessage(
            key: String,
            text: String?,
        ) {
            val selected = source as? AiTextSource.TransientMessage ?: return
            if (selected.key == key && selected.text != text) close()
        }

        fun changeAction() {
            val current = mutableState.value
            if (current !is AiTextUiState.Result && current !is AiTextUiState.Failed) return
            val selected = source ?: return
            generatedVersion = null
            val operation =
                (current as? AiTextUiState.Result)?.action?.operation
                    ?: if (generatedTranslation != null) TextOperation.TRANSLATE else null
            generatedTranslation = null
            legacyTranslationVersion = null
            mutableState.value = AiTextUiState.Choosing(selected, initialOperation = operation.takeUnless { it == TextOperation.CORRECT })
        }

        private suspend fun transform(
            configuration: TextToolsConfiguration,
            request: TextTransformRequest,
        ): TextTransformResult {
            val labs = configuration.state
            val model = labs.models.firstOrNull { it.id == labs.assignedModelId(AiFeature.TEXT_TOOLS) }
            if (AiFeature.TEXT_TOOLS !in labs.enabledFeatures || model == null || !labs.isModelReadyFor(model, AiModelCapability.TEXT_TOOLS)) {
                throw AiRuntimeException(AiRuntimeFailure.NO_MODEL_LOADED)
            }
            return coordinator.transform(model.id, repository.modelFile(model.id), request) { repository.isTextToolsVersionCurrent(configuration.version) }
        }

        internal suspend fun previewStyle(
            style: AiCustomStyle,
            sample: String,
        ): TextTransformResult {
            if (!style.isValid()) throw AiRuntimeException(AiRuntimeFailure.INVALID_REQUEST)
            val configuration = repository.textToolsConfiguration() ?: throw AiRuntimeException(AiRuntimeFailure.NO_MODEL_LOADED)
            val result = transform(configuration, TextTransformRequest(TextOperation.CUSTOM, sample, style.instruction, cpuThreads = defaultAiCpuThreads()))
            if (!repository.isTextToolsVersionCurrent(configuration.version)) throw CancellationException()
            return result
        }

        fun generate(action: AiTextAction) {
            val selected = (mutableState.value as? AiTextUiState.Choosing)?.source ?: return
            if (selected !is AiTextSource.Composer && action.operation != TextOperation.TRANSLATE) {
                mutableState.value = AiTextUiState.Failed(selected, AiRuntimeFailure.INVALID_REQUEST)
                return
            }
            val selectedToken = ++token
            val previous = request
            val forDraft = selected is AiTextSource.Composer
            if (forDraft) {
                val tool =
                    when (action.operation) {
                        TextOperation.CORRECT -> DictationDraftTool.Fix
                        TextOperation.TRANSLATE -> DictationDraftTool.Translate
                        else -> DictationDraftTool.Rewrite
                    }
                rememberDraftTool(tool.name)
            }
            val translating = action.operation == TextOperation.TRANSLATE
            val policyVersion = translation.version.value
            val dedicated = translating && translationState.value.enabled
            val legacyVersion = if (translating && !dedicated) policyVersion else null
            legacyTranslationVersion = legacyVersion
            generatedVersion = if (dedicated) null else repository.textToolsVersion.value
            val localLease = if (dedicated) translation.lease(forDraft, action.direction) else null
            generatedTranslation = localLease
            val resolved =
                localLease?.let { lease ->
                    action.copy(
                        direction = lease.direction,
                        translationTarget = aiTranslationTargets.first { it.code == lease.direction.target },
                    )
                } ?: action
            mutableState.value = AiTextUiState.Running(selectedToken, selected, resolved)
            request =
                viewModelScope.launch {
                    previous?.cancelAndJoin()
                    try {
                        if (token != selectedToken || source != selected) return@launch
                        val original = selected.body()
                        val prefix = (selected as? AiTextSource.Composer)?.draft?.prosePrefix.orEmpty()
                        val body = if (prefix.isEmpty()) original else original.substring(prefix.length)
                        if (dedicated) {
                            val lease = localLease ?: throw AiRuntimeException(AiRuntimeFailure.NO_MODEL_LOADED)
                            if (!body.isValidAiText(65_536)) throw AiRuntimeException(AiRuntimeFailure.INPUT_TOO_LONG)
                            if (body.isBlank()) throw AiRuntimeException(AiRuntimeFailure.NO_TEXT)
                            val text = prefix + translation.translate(lease, body)
                            if (!text.isValidAiText(65_536)) throw AiRuntimeException(AiRuntimeFailure.INVALID_OUTPUT)
                            translation.applyIfCurrent(lease) {
                                if (token != selectedToken || source != selected) {
                                    false
                                } else {
                                    val result = TextTransformResult(text, TextTermination.EOG)
                                    mutableState.value = AiTextUiState.Result(selectedToken, selected, original, result, lease.version, resolved)
                                    true
                                }
                            }
                            return@launch
                        }
                        val configuration = repository.textToolsConfiguration() ?: throw AiRuntimeException(AiRuntimeFailure.NO_MODEL_LOADED)
                        if (token != selectedToken || source != selected) return@launch
                        generatedVersion = configuration.version
                        val labs = configuration.state
                        val instruction =
                            if (action.operation == TextOperation.CUSTOM) {
                                labs.customStyles.firstOrNull { it.id == action.customStyleId && it.isValid() }?.instruction
                                    ?: throw AiRuntimeException(AiRuntimeFailure.INVALID_REQUEST)
                            } else {
                                ""
                            }
                        val target =
                            if (action.operation == TextOperation.TRANSLATE) {
                                val default = if (selected is AiTextSource.Composer) labs.writeTranslationTarget else labs.readTranslationTarget
                                (action.translationTarget ?: default)?.takeIf { it.isValid() } ?: throw AiRuntimeException(AiRuntimeFailure.INVALID_REQUEST)
                            } else {
                                null
                            }
                        val generated = transform(configuration, TextTransformRequest(action.operation, body, instruction, target?.name.orEmpty(), defaultAiCpuThreads()))
                        val result = if (prefix.isEmpty()) generated else generated.copy(text = prefix + generated.text)
                        val resolvedAction = if (target == action.translationTarget) action else action.copy(translationTarget = target)
                        val review = AiTextUiState.Result(selectedToken, selected, original, result, configuration.version, resolvedAction)
                        val publish = {
                            repository.applyIfTextToolsVersion(configuration.version) {
                                if (token != selectedToken || source != selected) {
                                    false
                                } else {
                                    mutableState.value = review
                                    true
                                }
                            }
                        }
                        if (legacyVersion == null) publish() else translation.applyIfLegacyCurrent(legacyVersion, publish)
                    } catch (cancelled: CancellationException) {
                        if (token == selectedToken) mutableState.value = AiTextUiState.Choosing(selected)
                    } catch (failure: Throwable) {
                        if (token == selectedToken) mutableState.value = AiTextUiState.Failed(selected, (failure as? AiRuntimeException)?.failure ?: AiRuntimeFailure.NATIVE)
                    }
                }
        }

        fun applyComposerResult(apply: (AiComposerDraftSnapshot, String) -> Boolean): Boolean {
            val result = mutableState.value as? AiTextUiState.Result ?: return false
            val composer = result.source as? AiTextSource.Composer ?: return false
            if (!result.canApply) return false
            val direction = result.action.direction
            val commit = { apply(composer.draft, result.result.text) }
            val legacyVersion = legacyTranslationVersion
            val applied =
                when {
                    direction != null -> translation.applyIfCurrent(TranslationLease(direction, result.configurationVersion), commit)
                    legacyVersion != null -> translation.applyIfLegacyCurrent(legacyVersion) { repository.applyIfTextToolsVersion(result.configurationVersion, commit) }
                    else -> repository.applyIfTextToolsVersion(result.configurationVersion, commit)
                }
            if (applied) close() else showDraftUnavailable()
            return applied
        }

        fun showDraftUnavailable() {
            replace(null)
            mutableState.value = AiTextUiState.DraftUnavailable
        }

        fun upsertCustomStyle(style: AiCustomStyle) = editStyles { repository.upsertCustomStyle(style) }

        fun deleteCustomStyle(styleId: String) = editStyles { repository.deleteCustomStyle(styleId) }

        private fun editStyles(edit: suspend () -> Result<Unit>) {
            val current = mutableState.value as? AiTextUiState.Choosing ?: return
            val selectedLease = lease
            mutableState.value = current.copy(styleSaveFailed = false)
            viewModelScope.launch {
                if (edit().isFailure && selectedLease == lease && mutableState.value is AiTextUiState.Choosing) {
                    mutableState.value = current.copy(styleSaveFailed = true)
                }
            }
        }

        fun close() = replace(null)
    }
