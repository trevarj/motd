package io.github.trevarj.motd.ui.saved

import android.content.ClipData
import android.content.res.Resources
import android.icu.lang.UCharacter
import android.text.BidiFormatter
import android.view.View
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.trevarj.motd.R
import io.github.trevarj.motd.audio.VoiceInputMode
import io.github.trevarj.motd.data.prefs.AppearanceConfig
import io.github.trevarj.motd.data.prefs.Settings
import io.github.trevarj.motd.data.prefs.SettingsRepository
import io.github.trevarj.motd.data.saved.SAVED_NOTE_MAX_LENGTH
import io.github.trevarj.motd.data.saved.SavedMessage
import io.github.trevarj.motd.data.saved.SavedMessageSource
import io.github.trevarj.motd.data.saved.SavedMessagesRepository
import io.github.trevarj.motd.data.saved.SavedNote
import io.github.trevarj.motd.data.saved.SavedVoiceNote
import io.github.trevarj.motd.irc.format.plainIrcText
import io.github.trevarj.motd.ui.chat.DictationViewModel
import io.github.trevarj.motd.ui.chat.VoiceComposerPanel
import io.github.trevarj.motd.ui.components.AudioAttachmentPlayers
import io.github.trevarj.motd.ui.components.Composer
import io.github.trevarj.motd.ui.components.ComposerBottomHost
import io.github.trevarj.motd.ui.components.EmojiSnackbarHost
import io.github.trevarj.motd.ui.components.EmptyState
import io.github.trevarj.motd.ui.components.LocalRevealSameColorIrcText
import io.github.trevarj.motd.ui.components.MetadataPill
import io.github.trevarj.motd.ui.components.mircFormattedText
import io.github.trevarj.motd.ui.theme.SheetSystemBars
import io.github.trevarj.motd.ui.theme.readableForeground
import io.github.trevarj.motd.ui.theme.readableTextButtonColors
import io.github.trevarj.motd.ui.theme.revealOnChange
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import javax.inject.Inject
import io.github.trevarj.motd.ui.components.EmojiText as Text
import io.github.trevarj.motd.ui.theme.UiIcon as Icon

@HiltViewModel
internal class SavedMessagesViewModel
    @Inject
    constructor(
        private val repository: SavedMessagesRepository,
        settingsRepository: SettingsRepository,
    ) : ViewModel() {
        val messages = repository.observe()
        val settings = settingsRepository.settings

        fun observeSaved(eventId: Long): Flow<Boolean> = repository.observeSaved(eventId)

        fun setSaved(
            eventId: Long,
            saved: Boolean,
        ) {
            viewModelScope.launch { repository.setSaved(eventId, saved) }
        }

        fun remove(id: Long) {
            viewModelScope.launch { repository.remove(id) }
        }

        suspend fun resolveSource(id: Long): SavedMessageSource? = repository.resolveSource(id)
    }

@Composable
internal fun SavedMessagesScreen(
    onBack: () -> Unit,
    onOpenSource: (SavedMessageSource) -> Unit,
    appearance: AppearanceConfig,
    viewModel: SavedMessagesViewModel = hiltViewModel(),
    notesViewModel: SavedNotesViewModel = hiltViewModel(),
    voiceViewModel: SavedVoiceNotesViewModel = hiltViewModel(),
    dictationViewModel: DictationViewModel = hiltViewModel(),
) {
    val messages by viewModel.messages.collectAsStateWithLifecycle(initialValue = null)
    val settings by viewModel.settings.collectAsStateWithLifecycle(initialValue = Settings())
    SavedMessagesContent(
        messages,
        notesViewModel,
        onBack,
        onOpenSource,
        viewModel::resolveSource,
        viewModel::remove,
        appearance,
        settings,
        voiceViewModel,
        dictationViewModel,
    )
}

private const val ALL_SOURCES = "all"
private const val MY_NOTES = "notes"

private fun SavedMessage.sourceLabel(resources: Resources): String {
    val bidi = BidiFormatter.getInstance(resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL)
    return resources.getString(R.string.saved_messages_conversation, bidi.unicodeWrap(networkName), bidi.unicodeWrap(conversationName))
}

private sealed interface SavedEntry {
    val key: String
    val sourceKey get() = MY_NOTES

    class Note(
        val value: SavedNote,
    ) : SavedEntry {
        override val key get() = "note_${value.id}"
    }

    class Voice(
        val value: SavedVoiceNote,
    ) : SavedEntry {
        override val key get() = "voice_${value.id}"
    }

    class Message(
        val value: SavedMessage,
    ) : SavedEntry {
        override val key get() = "message_${value.id}"
        override val sourceKey get() = "room_${value.networkId}_${value.roomId}"
    }
}

private fun savedEntries(
    notes: List<SavedNote>,
    voices: List<SavedVoiceNote>,
    messages: List<SavedMessage>,
): List<SavedEntry> =
    buildList(notes.size + voices.size + messages.size) {
        var n = 0
        var v = 0
        var m = 0
        while (n < notes.size || v < voices.size || m < messages.size) {
            val note = notes.getOrNull(n)
            val voice = voices.getOrNull(v)
            val message = messages.getOrNull(m)
            val noteAt = note?.createdAt ?: Long.MIN_VALUE
            val voiceAt = voice?.createdAt ?: Long.MIN_VALUE
            val messageAt = message?.savedAt ?: Long.MIN_VALUE
            when {
                note != null && noteAt >= voiceAt && noteAt >= messageAt -> {
                    add(SavedEntry.Note(note))
                    n++
                }

                voice != null && voiceAt >= messageAt -> {
                    add(SavedEntry.Voice(voice))
                    v++
                }

                message != null -> {
                    add(SavedEntry.Message(message))
                    m++
                }
            }
        }
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SavedMessagesContent(
    messages: List<SavedMessage>?,
    notesViewModel: SavedNotesViewModel,
    onBack: () -> Unit,
    onOpenSource: (SavedMessageSource) -> Unit,
    resolveSource: suspend (Long) -> SavedMessageSource?,
    onRemove: (Long) -> Unit,
    appearance: AppearanceConfig = AppearanceConfig(),
    settings: Settings = Settings(),
    voiceViewModel: SavedVoiceNotesViewModel? = null,
    dictationViewModel: DictationViewModel? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val unavailable = stringResource(R.string.saved_messages_source_unavailable)
    val openSource by rememberUpdatedState(onOpenSource)
    var opening by remember { mutableStateOf<Job?>(null) }
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    var scheduleDraft by rememberSaveable { mutableStateOf<String?>(null) }
    var showScheduled by rememberSaveable { mutableStateOf(false) }
    var scrollToVoice by remember { mutableStateOf<String?>(null) }
    val notes by notesViewModel.notes.collectAsStateWithLifecycle(initialValue = null)
    val voices = if (voiceViewModel == null) emptyList() else voiceViewModel.notes.collectAsStateWithLifecycle(initialValue = null).value
    val voice = voiceViewModel?.state?.collectAsStateWithLifecycle()?.value
    val draft = notesViewModel.draft.collectAsStateWithLifecycle()
    val action by notesViewModel.action.collectAsStateWithLifecycle()
    val writing = action == SavedNoteAction.Writing
    val canEdit by remember(draft) { derivedStateOf { draft.value?.let { it.editingId == null && it.text.isEmpty() } == true } }
    val editingId by remember(draft) { derivedStateOf { draft.value?.editingId } }
    val hydrated by remember(draft) { derivedStateOf { draft.value != null } }
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val clipboard = LocalClipboard.current
    var showSources by rememberSaveable { mutableStateOf(false) }
    var source by rememberSaveable { mutableStateOf(ALL_SOURCES) }
    // Restores and canonical room redirects are not source selections.
    var sourceChange by remember { mutableIntStateOf(0) }
    val sourceReveal = Modifier.revealOnChange(sourceChange)

    fun selectSource(id: String) {
        if (source == id) return
        source = id
        sourceChange++
    }

    val allList = rememberLazyListState()
    val list = if (source == ALL_SOURCES) allList else key(source) { rememberLazyListState() }
    var headerHeight by remember { mutableIntStateOf(0) }
    var field by remember { mutableStateOf(TextFieldValue()) }
    val allEntries =
        remember(notes, voices, messages) {
            val loaded = notes
            if (loaded == null || voices == null || messages == null) null else savedEntries(loaded, voices, messages)
        }
    val entries =
        remember(allEntries, source) {
            if (source == ALL_SOURCES) allEntries else allEntries?.filter { it.sourceKey == source }
        }
    val filteringRoom = source != ALL_SOURCES && source != MY_NOTES
    val room = if (filteringRoom) (entries?.firstOrNull() as? SavedEntry.Message)?.value else null
    if (filteringRoom) {
        // Follow a redirect or rejoin by saved item identity; removing the last item clears the filter.
        var anchor by rememberSaveable(source) { mutableStateOf<Long?>(null) }
        LaunchedEffect(source, room?.id, allEntries != null) {
            if (room != null) {
                anchor = room.id
            } else if (allEntries != null) {
                source = allEntries.firstOrNull { it is SavedEntry.Message && it.value.id == anchor }?.sourceKey ?: ALL_SOURCES
            }
        }
    }
    val sourceLabel =
        when {
            room != null -> room.sourceLabel(LocalResources.current)
            source == MY_NOTES -> stringResource(R.string.saved_messages_my_notes)
            else -> stringResource(R.string.activity_filter_all)
        }
    LaunchedEffect(voiceViewModel) { voiceViewModel?.savedId?.collect { scrollToVoice = it } }
    LaunchedEffect(scrollToVoice, entries, source) {
        val id = scrollToVoice ?: return@LaunchedEffect
        if (filteringRoom) {
            selectSource(MY_NOTES)
            return@LaunchedEffect
        }
        val index = entries?.indexOfFirst { it is SavedEntry.Voice && it.value.id == id } ?: return@LaunchedEffect
        if (index >= 0) {
            list.scrollToItem(index)
            scrollToVoice = null
        }
    }
    LifecycleResumeEffect(notesViewModel) {
        onPauseOrDispose {
            opening?.cancel()
            notesViewModel.flushDraft()
        }
    }
    when (val pending = action) {
        is SavedNoteAction.Added -> {
            LaunchedEffect(pending, entries, source) {
                if (filteringRoom) {
                    selectSource(MY_NOTES)
                    return@LaunchedEffect
                }
                val index = entries?.indexOfFirst { it is SavedEntry.Note && it.value.id == pending.id } ?: return@LaunchedEffect
                if (index >= 0) {
                    list.scrollToItem(index)
                    notesViewModel.handled(pending)
                }
            }
        }

        is SavedNoteAction.Failed -> {
            val message = stringResource(pending.message)
            LaunchedEffect(pending) {
                snackbar.showSnackbar(message)
                notesViewModel.handled(pending)
            }
        }

        else -> {
            Unit
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize().imePadding().testTag("saved_messages"),
        containerColor = scheme.surfaceContainerLowest,
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal),
        topBar = {
            TopAppBar(
                modifier = Modifier.onSizeChanged { headerHeight = it.height },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = scheme.surfaceContainerLowest),
                title = {
                    Text(
                        if (source == ALL_SOURCES) stringResource(R.string.saved_messages_title) else sourceLabel,
                        modifier = sourceReveal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleLarge.copy(textDirection = TextDirection.Content),
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back))
                    }
                },
                actions = {
                    if (source != ALL_SOURCES || !messages.isNullOrEmpty()) {
                        IconButton(
                            onClick = {
                                opening?.cancel()
                                showSources = true
                            },
                            enabled = voice?.recording == null && !writing,
                            modifier = Modifier.testTag("saved_messages_filter").semantics { stateDescription = sourceLabel },
                        ) {
                            Icon(Icons.Outlined.Tune, stringResource(R.string.saved_messages_filter_source))
                        }
                    }
                    IconButton(
                        onClick = {
                            keyboard?.hide()
                            focusManager.clearFocus()
                            showScheduled = true
                        },
                        enabled = voice?.recording == null && !writing,
                        modifier = Modifier.testTag("saved_notes_scheduled"),
                    ) {
                        Icon(Icons.Outlined.DateRange, stringResource(R.string.scheduled_title))
                    }
                },
            )
        },
        snackbarHost = { EmojiSnackbarHost(snackbar) },
        bottomBar = {
            ComposerBottomHost(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                        .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom)),
                topPadding = PaddingValues(top = with(LocalDensity.current) { headerHeight.toDp() }),
            ) {
                if (editingId != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            stringResource(R.string.saved_notes_editing),
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        TextButton(
                            modifier = Modifier.testTag("saved_note_cancel_edit"),
                            enabled = !writing,
                            colors = readableTextButtonColors(),
                            onClick = notesViewModel::cancelEdit,
                        ) { Text(stringResource(R.string.action_cancel)) }
                    }
                }
                val text = draft.value?.text.orEmpty()
                val value = if (field.text == text) field else TextFieldValue(text, TextRange(text.length))
                val staged = voice?.staged != null
                val savingVoice = voice?.sending == true
                val ready = hydrated && !writing
                val voiceAllowed = voiceViewModel != null && settings.showVoiceMessageButton && editingId == null
                val capture =
                    voiceViewModel?.let {
                        rememberSavedNoteCapture(
                            voiceViewModel = it,
                            dictationViewModel = dictationViewModel,
                            voiceAllowed = voiceAllowed && ready && !staged && !showScheduled,
                            dictationAllowed = ready && !staged && !showScheduled && scheduleDraft == null,
                            value = value,
                            snackbar = snackbar,
                            noticeId = voice?.notice,
                            onCommit = { next ->
                                field = next
                                notesViewModel.changeText(next.text)
                            },
                        )
                    }
                val recording = voice?.recording
                val captureActive = capture?.dictation?.active == true || recording != null
                if (voiceViewModel != null && voice != null) {
                    val playback by voiceViewModel.playbackState.collectAsStateWithLifecycle()
                    VoiceComposerPanel(
                        state = voice,
                        playbackState = playback,
                        onDelete = voiceViewModel::deleteStaged,
                        onPreview = voiceViewModel::togglePlayback,
                        onPreviewSeek = voiceViewModel::seekPlayback,
                        onErrorDismissed = voiceViewModel::clearError,
                    )
                }
                Composer(
                    value = value,
                    onValueChange = {
                        field = it
                        if (it.text != text) notesViewModel.changeText(it.text)
                    },
                    onSend = { if (staged) voiceViewModel.saveStaged() else notesViewModel.save() },
                    onSchedule =
                        if (ready && !captureActive && !staged && editingId == null && plainIrcText(text).isNotBlank()) {
                            {
                                keyboard?.hide()
                                focusManager.clearFocus()
                                scheduleDraft = text
                            }
                        } else {
                            null
                        },
                    enabled = ready,
                    sendEnabled = !savingVoice && !captureActive,
                    hasStagedVoice = staged,
                    readOnly = !hydrated || writing,
                    placeholder = stringResource(R.string.saved_notes_placeholder),
                    sendDescription = stringResource(R.string.action_save),
                    showEmojiTool = settings.showComposerEmoji,
                    showFormattingTools = settings.showComposerFormattingTools,
                    ircFormattingEnabled = true,
                    commandContextIsChannel = null,
                    composerStyle = appearance.composerStyle,
                    caretTrailStyle = appearance.composerCaretTrailStyle.takeIf { appearance.composerCaretTrailEnabled },
                    dictation = capture?.dictation?.actions,
                    voiceInputMode = capture?.lastInputMode ?: VoiceInputMode.MESSAGE,
                    voiceEnabled = voiceAllowed && !staged && (text.isBlank() || capture?.dictation?.actions != null),
                    voiceRecording = recording,
                    onVoiceHoldStart = { capture?.startRecording?.invoke(false) },
                    onVoiceAccessibilityStart = { capture?.startRecording?.invoke(true) },
                    onVoiceHoldStop = { voiceViewModel?.stopRecording() },
                    onVoiceHoldCancel = { voiceViewModel?.cancelRecording() },
                    onVoiceLock = { voiceViewModel?.lockRecording() },
                    focusRequester = focus,
                    maxDraftLength = SAVED_NOTE_MAX_LENGTH,
                )
            }
        },
    ) { padding ->
        val timeline = Modifier.fillMaxSize().padding(padding).then(sourceReveal)
        if (entries?.isEmpty() == true) {
            BoxWithConstraints(timeline) {
                EmptyState(
                    icon = Icons.Outlined.Description,
                    title = stringResource(R.string.saved_messages_empty_title),
                    message = stringResource(R.string.saved_notes_empty_hint),
                    modifier = Modifier.verticalScroll(rememberScrollState()).heightIn(min = maxHeight).testTag("saved_messages_empty"),
                )
            }
        } else {
            val locale = LocalConfiguration.current.locales[0]
            val zone = ZoneId.systemDefault()
            val dateFormat =
                remember(locale, zone) {
                    DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(locale).withZone(zone)
                }
            LazyColumn(
                modifier = timeline.testTag("saved_messages_list"),
                state = list,
                reverseLayout = true,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.Bottom),
            ) {
                items(entries.orEmpty(), key = { it.key }, contentType = { it::class }) { entry ->
                    when (entry) {
                        is SavedEntry.Note -> {
                            val note = entry.value
                            SavedNoteRow(
                                note = note,
                                date = remember(note.createdAt, dateFormat) { dateFormat.format(Instant.ofEpochMilli(note.createdAt)) },
                                canEdit = canEdit && !writing,
                                canDelete = hydrated && !writing && editingId != note.id,
                                onCopy = { scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("note", plainIrcText(note.text)))) } },
                                onEdit = {
                                    notesViewModel.edit(note)
                                    focus.requestFocus()
                                    keyboard?.show()
                                },
                                onDelete = { deleting = entry.key },
                            )
                        }

                        is SavedEntry.Voice -> {
                            if (voiceViewModel != null) {
                                val note = entry.value
                                SavedVoiceRow(
                                    note = note,
                                    date = remember(note.createdAt, dateFormat) { dateFormat.format(Instant.ofEpochMilli(note.createdAt)) },
                                    viewModel = voiceViewModel,
                                    onDelete = { deleting = entry.key },
                                )
                            }
                        }

                        is SavedEntry.Message -> {
                            val message = entry.value
                            SavedMessageRow(
                                message = message,
                                date = remember(message.serverTime, dateFormat) { dateFormat.format(Instant.ofEpochMilli(message.serverTime)) },
                                onOpen = {
                                    opening?.cancel()
                                    opening =
                                        scope.launch {
                                            val target = resolveSource(message.id)
                                            if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@launch
                                            if (target == null) snackbar.showSnackbar(unavailable) else openSource(target)
                                        }
                                },
                                onRemove = { onRemove(message.id) },
                            )
                        }
                    }
                }
            }
        }
    }

    if (showSources) {
        SavedSourceSheet(
            entries = allEntries.orEmpty(),
            selected = source,
            onSelect = {
                selectSource(it)
                showSources = false
            },
            onDismiss = { showSources = false },
        )
    }
    SavedNoteSchedules(
        draft = scheduleDraft,
        showScheduled = showScheduled,
        viewModel = notesViewModel,
        onDismissDraft = { scheduleDraft = null },
        onDismissScheduled = { showScheduled = false },
    )
    deleting?.let { key ->
        val entry = entries?.firstOrNull { it.key == key }
        AlertDialog(
            modifier = Modifier.semantics { testTagsAsResourceId = true }.testTag("saved_note_delete_dialog"),
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.saved_notes_delete_title)) },
            text = { Text(stringResource(R.string.saved_notes_delete_body)) },
            confirmButton = {
                TextButton(
                    modifier = Modifier.testTag("saved_note_confirm_delete"),
                    colors = readableTextButtonColors(),
                    enabled = entry != null && hydrated && !writing,
                    onClick = {
                        deleting = null
                        when (entry) {
                            is SavedEntry.Note -> notesViewModel.delete(entry.value.id)
                            is SavedEntry.Voice -> voiceViewModel?.delete(entry.value)
                            else -> Unit
                        }
                    },
                ) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = {
                TextButton(
                    modifier = Modifier.testTag("saved_note_cancel_delete"),
                    colors = readableTextButtonColors(),
                    onClick = { deleting = null },
                ) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
}

private data class SavedSourceOption(
    val id: String,
    val label: String,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SavedSourceSheet(
    entries: List<SavedEntry>,
    selected: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val resources = LocalResources.current
    val title = stringResource(R.string.saved_messages_filter_source)
    var query by rememberSaveable { mutableStateOf("") }
    // Entries are newest first. Only the displayed source names are searchable, never snapshot text.
    val sources =
        remember(entries, LocalConfiguration.current) {
            buildList {
                add(SavedSourceOption(ALL_SOURCES, resources.getString(R.string.activity_filter_all)))
                add(SavedSourceOption(MY_NOTES, resources.getString(R.string.saved_messages_my_notes)))
                val seen = mutableSetOf<String>()
                for (entry in entries) {
                    if (entry !is SavedEntry.Message) continue
                    val id = entry.sourceKey
                    if (seen.add(id)) add(SavedSourceOption(id, entry.value.sourceLabel(resources)))
                }
            }
        }
    val visible =
        remember(sources, query) {
            val term = UCharacter.foldCase(query.trim(), true)
            if (term.isEmpty()) sources else sources.filter { UCharacter.foldCase(it.label, true).contains(term) }
        }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = scheme.surfaceContainerLow,
        contentColor = scheme.onSurface,
        modifier =
            Modifier
                .semantics {
                    testTagsAsResourceId = true
                    paneTitle = title
                }.testTag("saved_sources"),
    ) {
        SheetSystemBars()
        LazyColumn(
            modifier = Modifier.fillMaxWidth().imePadding().selectableGroup(),
            contentPadding = PaddingValues(bottom = 16.dp),
        ) {
            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).testTag("saved_sources_search"),
                    leadingIcon = { Icon(Icons.Outlined.Search, null) },
                    label = { Text(stringResource(R.string.saved_messages_search_sources)) },
                    singleLine = true,
                )
            }
            if (visible.isEmpty()) {
                item {
                    Text(
                        stringResource(R.string.saved_messages_no_sources),
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
            }
            items(visible, key = { it.id }) { (id, label) ->
                val active = selected == id
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .background(if (active) scheme.secondaryContainer else scheme.surfaceContainerLow)
                            .selectable(active, role = Role.RadioButton) { onSelect(id) }
                            .testTag("saved_source_$id")
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    RadioButton(selected = active, onClick = null)
                    Text(
                        label,
                        style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content),
                        color = if (active) scheme.onSecondaryContainer else scheme.onSurface,
                    )
                }
            }
        }
    }
}

@Composable
private fun SavedVoiceRow(
    note: SavedVoiceNote,
    date: String,
    viewModel: SavedVoiceNotesViewModel,
    onDelete: () -> Unit,
) {
    val attachments = remember(note, viewModel) { listOf(viewModel.attachment(note)) }
    val playback by viewModel.playbackState.collectAsStateWithLifecycle()
    AudioAttachmentPlayers(
        attachments = attachments,
        playbackState = playback,
        networkId = null,
        isSelf = true,
        onToggle = { attachment, _ -> viewModel.togglePlayback(attachment) },
        onSeek = viewModel::seekPlayback,
        modifier = Modifier.testTag("saved_voice_note_${note.id}"),
        formattedTime = date,
        onClick = { viewModel.togglePlayback(attachments.single()) },
        onLongClick = onDelete,
        onLongClickLabel = stringResource(R.string.action_delete),
        detailsEnabled = false,
    )
}

@Composable
private fun SavedNoteRow(
    note: SavedNote,
    date: String,
    canEdit: Boolean,
    canDelete: Boolean,
    onCopy: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val accent = scheme.readableForeground(scheme.primary, scheme.surfaceContainerLow)
    Surface(
        modifier = Modifier.fillMaxWidth().testTag("saved_note_${note.id}"),
        shape = MaterialTheme.shapes.large,
        color = scheme.surfaceContainerLow,
        border = BorderStroke(1.dp, scheme.outlineVariant),
    ) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Description, null, modifier = Modifier.size(20.dp), tint = accent)
                Text(
                    stringResource(R.string.saved_notes_label),
                    modifier = Modifier.weight(1f).padding(start = 8.dp),
                    style = MaterialTheme.typography.titleMedium,
                    color = accent,
                )
                IconButton(onClick = onCopy, modifier = Modifier.testTag("saved_note_copy_${note.id}")) {
                    Icon(Icons.Outlined.ContentCopy, stringResource(R.string.chat_action_copy))
                }
                IconButton(onClick = onEdit, enabled = canEdit, modifier = Modifier.testTag("saved_note_edit_${note.id}")) {
                    Icon(Icons.Outlined.Edit, stringResource(R.string.action_edit))
                }
                IconButton(onClick = onDelete, enabled = canDelete, modifier = Modifier.testTag("saved_note_delete_${note.id}")) {
                    Icon(Icons.Outlined.Delete, stringResource(R.string.action_delete))
                }
            }
            val revealSameColorIrcText = LocalRevealSameColorIrcText.current
            Text(
                text =
                    remember(note.text, scheme, revealSameColorIrcText) {
                        mircFormattedText(note.text, scheme.surfaceContainerLow, scheme.onSurface, revealSameColorIrcText = revealSameColorIrcText)
                    },
                modifier = Modifier.fillMaxWidth().padding(end = 8.dp, bottom = 8.dp),
                style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content),
            )
            Row(
                modifier = Modifier.padding(end = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(date, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                if (note.editedAt != null) MetadataPill(stringResource(R.string.saved_notes_edited))
            }
        }
    }
}

@Composable
private fun SavedMessageRow(
    message: SavedMessage,
    date: String,
    onOpen: () -> Unit,
    onRemove: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onOpen,
        modifier = Modifier.fillMaxWidth().testTag("saved_message_${message.id}"),
        shape = MaterialTheme.shapes.large,
        color = scheme.surfaceContainerLow,
        border = BorderStroke(1.dp, scheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(message.sender, style = MaterialTheme.typography.titleMedium)
                    Text(
                        message.sourceLabel(LocalResources.current),
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onRemove, modifier = Modifier.testTag("saved_message_remove_${message.id}")) {
                    Icon(Icons.Filled.Close, stringResource(R.string.saved_messages_remove))
                }
            }
            if (message.text == null) {
                Text(stringResource(R.string.saved_messages_redacted), color = scheme.onSurfaceVariant)
            } else {
                Text(message.text)
            }
            Text(date, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
        }
    }
}
