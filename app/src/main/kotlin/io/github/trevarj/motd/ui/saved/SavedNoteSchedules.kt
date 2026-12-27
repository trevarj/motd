package io.github.trevarj.motd.ui.saved

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.trevarj.motd.R
import io.github.trevarj.motd.data.saved.SAVED_NOTE_MAX_LENGTH
import io.github.trevarj.motd.data.saved.SavedNote
import io.github.trevarj.motd.irc.format.plainIrcText
import io.github.trevarj.motd.ui.chat.ScheduleCancelDialog
import io.github.trevarj.motd.ui.chat.ScheduleEdit
import io.github.trevarj.motd.ui.chat.ScheduleMessageSheet
import io.github.trevarj.motd.ui.chat.scheduledTimeLabel
import io.github.trevarj.motd.ui.components.EffectModalBottomSheet
import io.github.trevarj.motd.ui.components.LocalRevealSameColorIrcText
import io.github.trevarj.motd.ui.components.mircFormattedText
import kotlinx.coroutines.launch
import io.github.trevarj.motd.ui.theme.UiIcon as Icon

@Composable
internal fun SavedNoteSchedules(
    draft: String?,
    showScheduled: Boolean,
    viewModel: SavedNotesViewModel,
    onDismissDraft: () -> Unit,
    onDismissScheduled: () -> Unit,
) {
    TrackDueNotes(viewModel)
    if (draft != null) {
        val submitted =
            remember(draft, viewModel) {
                viewModel.draft.value?.takeIf { it.editingId == null && it.text == draft }
            }
        ScheduleMessageSheet(
            target = stringResource(R.string.saved_messages_title),
            initialText = draft,
            onDismiss = onDismissDraft,
            onSave = { _, timing ->
                if (submitted == null) {
                    R.string.scheduled_draft_changed
                } else {
                    viewModel.scheduleDraft(submitted, checkNotNull(timing.dueAt), checkNotNull(timing.zoneId))
                }
            },
            onSaved = onDismissDraft,
            timedOnly = true,
            validateText = ::noteScheduleTextError,
        )
    } else if (showScheduled) {
        SavedNoteScheduleList(viewModel, onDismissScheduled)
    }
}

@Composable
private fun TrackDueNotes(viewModel: SavedNotesViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    LifecycleStartEffect(context, viewModel) {
        var timer = scope.launch { viewModel.trackDueSchedules() }
        val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(
                    context: Context,
                    intent: Intent,
                ) {
                    timer.cancel()
                    timer = scope.launch { viewModel.trackDueSchedules() }
                }
            }
        // ACTION_TIME_CHANGED is a protected system broadcast.
        context.registerReceiver(receiver, IntentFilter(Intent.ACTION_TIME_CHANGED))
        onStopOrDispose {
            context.unregisterReceiver(receiver)
            timer.cancel()
        }
    }
}

private fun noteScheduleTextError(text: String): Int? =
    when {
        text.length > SAVED_NOTE_MAX_LENGTH -> R.string.ai_error_input_too_long
        plainIrcText(text).isBlank() -> R.string.scheduled_text_required
        else -> null
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SavedNoteScheduleList(
    viewModel: SavedNotesViewModel,
    onDismiss: () -> Unit,
) {
    val notes by viewModel.scheduled.collectAsStateWithLifecycle(initialValue = null)
    var editing by remember { mutableStateOf<SavedNote?>(null) }
    var removing by remember { mutableStateOf<SavedNote?>(null) }
    var error by remember { mutableStateOf<Int?>(null) }
    val note = editing
    if (note != null) {
        key(note.id) {
            ScheduleMessageSheet(
                target = stringResource(R.string.saved_messages_title),
                initialText = note.text,
                editing = ScheduleEdit(note.scheduledAt, note.scheduledZoneId),
                onDismiss = { editing = null },
                onSave = { text, timing -> viewModel.reviseScheduled(note, text, checkNotNull(timing.dueAt), checkNotNull(timing.zoneId)) },
                onSaved = { editing = null },
                timedOnly = true,
                validateText = ::noteScheduleTextError,
            )
        }
    } else {
        EffectModalBottomSheet(
            modifier = Modifier.semantics { testTagsAsResourceId = true }.testTag("scheduled_list"),
            onDismissRequest = onDismiss,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            Text(
                stringResource(R.string.scheduled_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = 24.dp),
            )
            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 480.dp),
                contentPadding = PaddingValues(horizontal = 24.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (notes?.isEmpty() == true) {
                    item { Text(stringResource(R.string.scheduled_empty)) }
                }
                error?.let { reason ->
                    item { Text(stringResource(reason), color = MaterialTheme.colorScheme.error, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
                }
                items(notes.orEmpty(), key = { it.id }) { pending ->
                    SavedNoteScheduleRow(
                        pending,
                        onEdit = {
                            error = null
                            editing = pending
                        },
                        onCancel = {
                            error = null
                            removing = pending
                        },
                    )
                }
            }
        }
        removing?.let { pending ->
            ScheduleCancelDialog(
                onDismiss = { removing = null },
                onCancel = { viewModel.cancelScheduled(pending) },
                onCancelled = {
                    error = it
                    removing = null
                },
            )
        }
    }
}

@Composable
private fun SavedNoteScheduleRow(
    note: SavedNote,
    onEdit: () -> Unit,
    onCancel: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth().testTag("scheduled_message_${note.id}"),
        shape = MaterialTheme.shapes.large,
        color = scheme.surfaceContainerLow,
        border = BorderStroke(1.dp, scheme.outlineVariant),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    scheduledTimeLabel(checkNotNull(note.scheduledAt), note.scheduledZoneId),
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onEdit, modifier = Modifier.testTag("scheduled_edit_${note.id}")) {
                    Icon(Icons.Outlined.Edit, contentDescription = stringResource(R.string.scheduled_edit))
                }
                IconButton(onClick = onCancel, modifier = Modifier.testTag("scheduled_cancel_${note.id}")) {
                    Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.scheduled_cancel_message))
                }
            }
            Text(
                mircFormattedText(note.text, revealSameColorIrcText = LocalRevealSameColorIrcText.current),
                maxLines = 5,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
