package io.github.trevarj.motd.ui.saved

import android.database.SQLException
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.trevarj.motd.R
import io.github.trevarj.motd.data.saved.SavedNote
import io.github.trevarj.motd.data.saved.SavedNoteDraft
import io.github.trevarj.motd.data.saved.SavedNoteScheduleResult
import io.github.trevarj.motd.data.saved.SavedNotesRepository
import io.github.trevarj.motd.irc.format.plainIrcText
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

internal sealed interface SavedNoteAction {
    data object Writing : SavedNoteAction

    class Added(
        val id: String,
    ) : SavedNoteAction

    class Failed(
        @StringRes val message: Int,
    ) : SavedNoteAction
}

@HiltViewModel
internal class SavedNotesViewModel
    @Inject
    constructor(
        private val repository: SavedNotesRepository,
    ) : ViewModel() {
        val notes = repository.notes
        val scheduled = repository.scheduled
        val draft = repository.draft
        private val _action = MutableStateFlow<SavedNoteAction?>(null)
        val action = _action.asStateFlow()

        fun changeText(text: String) {
            val current = draft.value ?: return
            if (_action.value != SavedNoteAction.Writing) repository.replaceDraft(current.copy(text = text))
        }

        fun edit(note: SavedNote) {
            val current = draft.value ?: return
            if (_action.value == SavedNoteAction.Writing || current.editingId != null || current.text.isNotEmpty()) return
            repository.replaceDraft(SavedNoteDraft(note.text, note.id))
        }

        fun cancelEdit() {
            if (_action.value != SavedNoteAction.Writing && draft.value?.editingId != null) {
                repository.replaceDraft(SavedNoteDraft())
            }
        }

        fun flushDraft() = repository.flushDraft()

        fun save() {
            val current = draft.value ?: return
            if (plainIrcText(current.text).isBlank()) return
            write(R.string.saved_notes_save_failed) {
                repository.save { id -> if (current.editingId == null) _action.value = SavedNoteAction.Added(id) }
            }
        }

        fun delete(id: String) {
            val current = draft.value ?: return
            if (current.editingId == id) return
            write(R.string.saved_notes_delete_failed) {
                repository.delete(id)
                true
            }
        }

        suspend fun trackDueSchedules() = repository.trackDueSchedules()

        suspend fun scheduleDraft(
            draft: SavedNoteDraft,
            dueAt: Long,
            zoneId: String,
        ): Int? =
            scheduleOperation(R.string.scheduled_save_failed) {
                repository.scheduleDraft(draft, dueAt, zoneId)
            }

        suspend fun reviseScheduled(
            note: SavedNote,
            text: String,
            dueAt: Long,
            zoneId: String,
        ): Int? =
            scheduleOperation(R.string.scheduled_update_failed) {
                repository.reviseScheduled(note, text, dueAt, zoneId)
            }

        suspend fun cancelScheduled(note: SavedNote): Int? =
            scheduleOperation(R.string.saved_notes_delete_failed) {
                repository.cancelScheduled(note)
            }

        private suspend fun scheduleOperation(
            @StringRes failure: Int,
            operation: suspend () -> SavedNoteScheduleResult,
        ): Int? =
            try {
                when (operation()) {
                    SavedNoteScheduleResult.Saved -> null
                    SavedNoteScheduleResult.DraftChanged -> R.string.scheduled_draft_changed
                    SavedNoteScheduleResult.EntryChanged -> failure
                    SavedNoteScheduleResult.Past -> R.string.scheduled_time_past
                }
            } catch (_: SQLException) {
                failure
            }

        fun handled(action: SavedNoteAction) {
            _action.compareAndSet(action, null)
        }

        private fun write(
            @StringRes failure: Int,
            operation: suspend () -> Boolean,
        ) {
            if (_action.value == SavedNoteAction.Writing) return
            _action.value = SavedNoteAction.Writing
            viewModelScope.launch {
                try {
                    if (!operation()) _action.value = SavedNoteAction.Failed(failure)
                } catch (_: SQLException) {
                    _action.value = SavedNoteAction.Failed(failure)
                } finally {
                    _action.compareAndSet(SavedNoteAction.Writing, null)
                }
            }
        }
    }
