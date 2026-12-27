package io.github.trevarj.motd.ui.chatlist

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.trevarj.motd.R
import io.github.trevarj.motd.data.db.ChatPeekRow
import io.github.trevarj.motd.data.db.MessageKind
import io.github.trevarj.motd.data.prefs.SettingsRepository
import io.github.trevarj.motd.data.visibility.ChatPeekReader
import io.github.trevarj.motd.data.visibility.MessageVisibilitySpec
import io.github.trevarj.motd.ui.theme.SheetSystemBars
import io.github.trevarj.motd.ui.theme.readableForeground
import io.github.trevarj.motd.ui.theme.readableTextButtonColors
import io.github.trevarj.motd.ui.theme.revealOnChange
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject
import io.github.trevarj.motd.ui.components.EffectModalBottomSheet as ModalBottomSheet
import io.github.trevarj.motd.ui.components.EmojiText as Text

@HiltViewModel
internal class ChatPeekViewModel
    @Inject
    constructor(
        private val reader: ChatPeekReader,
        private val settings: SettingsRepository,
    ) : ViewModel() {
        // Cold by design: closing the sheet drops both the Room observer and the excerpt.
        @OptIn(ExperimentalCoroutinesApi::class)
        fun observe(bufferId: Long): Flow<List<ChatPeekRow>> =
            settings.settings
                .map { MessageVisibilitySpec.from(it) }
                .distinctUntilChanged()
                .flatMapLatest { reader.observe(bufferId, it) }
                .flowOn(Dispatchers.Default)
    }

@Composable
internal fun ChatPeekSheet(
    bufferId: Long,
    onDismiss: () -> Unit,
    onOpenBuffer: (Long) -> Unit,
) {
    val viewModel = hiltViewModel<ChatPeekViewModel>()
    ChatPeekSheet(bufferId, remember(viewModel, bufferId) { viewModel.observe(bufferId) }, onDismiss, onOpenBuffer)
}

@Composable
internal fun ChatPeekSheet(
    bufferId: Long,
    preview: Flow<List<ChatPeekRow>>,
    onDismiss: () -> Unit,
    onOpenBuffer: (Long) -> Unit,
) {
    // Never carry the previous room's text, scroll position or Open target into a new request.
    key(bufferId) {
        val rows by preview.collectAsStateWithLifecycle(initialValue = null)
        if (rows?.isEmpty() == true) {
            LaunchedEffect(Unit) { onDismiss() }
        } else {
            ChatPeekDialog(rows, onDismiss, onOpenBuffer)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ChatPeekDialog(
    rows: List<ChatPeekRow>?,
    onDismiss: () -> Unit,
    onOpenBuffer: (Long) -> Unit,
) {
    val header = rows?.firstOrNull()
    val colors = MaterialTheme.colorScheme
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var closing by remember { mutableStateOf(false) }

    // The request owns both the animation and its action. Replacing or removing this
    // room cancels the hide without launching an obsolete destination.
    fun closeThen(action: () -> Unit) {
        if (closing) return
        closing = true
        scope.launch {
            try {
                sheet.hide()
                action()
            } finally {
                closing = false
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheet,
        sheetGesturesEnabled = !closing,
        containerColor = colors.surfaceContainerLow,
        contentColor = colors.onSurface,
        modifier = Modifier.testTag("chat_peek_sheet"),
    ) {
        SheetSystemBars()
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 12.dp)) {
            Column(
                Modifier
                    .weight(1f, fill = false)
                    .fillMaxWidth()
                    .revealOnChange(header != null)
                    .verticalScroll(rememberScrollState()),
            ) {
                Text(
                    header?.displayName ?: stringResource(R.string.chat_peek),
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics { heading() },
                )
                if (header != null) {
                    Text(header.networkName, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(
                    stringResource(R.string.chat_peek_local),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
                if (header?.historyPartial == true) {
                    Text(stringResource(R.string.chat_history_partial_chip), style = MaterialTheme.typography.labelMedium)
                }
                when {
                    header == null -> {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }

                    header.text == null -> {
                        Text(stringResource(R.string.chat_peek_empty), modifier = Modifier.padding(vertical = 16.dp))
                    }

                    else -> {
                        val formatTime = rememberRelativeChatTimeFormatter()
                        for (row in rows.orEmpty()) ChatPeekLine(row, formatTime)
                    }
                }
            }
            FlowRow(
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            ) {
                TextButton(
                    onClick = { closeThen(onDismiss) },
                    enabled = !closing,
                    colors = readableTextButtonColors(),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("chat_peek_dismiss"),
                ) { Text(stringResource(R.string.action_dismiss)) }
                Button(
                    onClick = { header?.let { closeThen { onOpenBuffer(it.roomId) } } },
                    enabled = header != null && !closing,
                    modifier = Modifier.heightIn(min = 48.dp).testTag("chat_peek_open"),
                ) { Text(stringResource(R.string.network_activity_open_chat)) }
            }
        }
    }
}

@Composable
private fun ChatPeekLine(
    row: ChatPeekRow,
    formatTime: (Long) -> String,
) {
    val colors = MaterialTheme.colorScheme
    val sender =
        when (row.kind) {
            MessageKind.ACTION -> "* ${row.sender}"
            MessageKind.NOTICE -> "-${row.sender}-"
            else -> row.sender.orEmpty()
        }
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp).semantics(mergeDescendants = true) {}) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                sender,
                style = MaterialTheme.typography.labelLarge,
                color = colors.readableForeground(colors.primary, colors.surfaceContainerLow),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            row.serverTime?.takeIf { it > 0 }?.let {
                Text(formatTime(it), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            }
        }
        Text(row.text.orEmpty(), style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
