package io.github.trevarj.motd.ui.settings

import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lan
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.trevarj.motd.R
import io.github.trevarj.motd.data.db.DccDirection
import io.github.trevarj.motd.data.db.DccTransferEntity
import io.github.trevarj.motd.data.db.DccTransferProtocol
import io.github.trevarj.motd.data.db.DccTransferState
import io.github.trevarj.motd.dcc.DccTransferController
import io.github.trevarj.motd.ui.components.DccDownloadMenu
import io.github.trevarj.motd.ui.theme.UiIcon
import io.github.trevarj.motd.ui.theme.readableTextButtonColors
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject
import io.github.trevarj.motd.ui.components.EmojiText as Text

@Composable
fun DirectConnectionsScreen(
    onBack: () -> Unit = {},
    viewModel: DirectConnectionsViewModel = hiltViewModel(),
) {
    val transfers by viewModel.transfers.collectAsStateWithLifecycle()
    DirectConnectionsContent(
        transfers = transfers,
        onBack = onBack,
        onRemove = viewModel::remove,
        onSaveToDownloads = viewModel::saveToDownloads,
    )
}

@Composable
fun DirectConnectionsContent(
    transfers: List<DccTransferEntity>,
    onBack: () -> Unit,
    onRemove: (Long) -> Unit,
    onSaveToDownloads: suspend (Long) -> Unit,
) {
    SettingsScaffold(title = stringResource(R.string.settings_direct_connections), onBack = onBack) {
        SettingsGroup {
            ListItem(
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                leadingContent = { UiIcon(Icons.Outlined.Security, contentDescription = null) },
                headlineContent = { Text(stringResource(R.string.settings_direct_connections_disclosure)) },
                supportingContent = { Text(stringResource(R.string.settings_direct_connections_disclosure_desc)) },
                modifier = Modifier.testTag("settings_direct_connections_disclosure"),
            )
            SettingsDivider(afterLeadingIcon = true)
            ListItem(
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                leadingContent = { UiIcon(Icons.Outlined.Lan, contentDescription = null) },
                headlineContent = { Text(stringResource(R.string.settings_direct_connections_mode)) },
                supportingContent = { Text(stringResource(R.string.settings_direct_connections_mode_desc)) },
            )
        }
        SettingsGroup(title = stringResource(R.string.settings_direct_connections_recent)) {
            if (transfers.isEmpty()) {
                ListItem(
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    headlineContent = { Text(stringResource(R.string.settings_direct_connections_empty)) },
                    supportingContent = { Text(stringResource(R.string.settings_direct_connections_empty_desc)) },
                )
            } else {
                transfers.forEachIndexed { index, transfer ->
                    if (index != 0) SettingsDivider()
                    DirectConnectionTransferRow(transfer, onRemove, onSaveToDownloads)
                }
            }
        }
    }
}

@Composable
private fun DirectConnectionTransferRow(
    transfer: DccTransferEntity,
    onRemove: (Long) -> Unit,
    onSaveToDownloads: suspend (Long) -> Unit,
) {
    val direction =
        if (transfer.direction == DccDirection.INCOMING) {
            stringResource(R.string.dcc_direction_incoming)
        } else {
            stringResource(R.string.dcc_direction_outgoing)
        }
    val protocol =
        stringResource(
            if (transfer.protocol == DccTransferProtocol.SEND) R.string.dcc_protocol_send else R.string.dcc_protocol_ssend,
        )
    val state =
        stringResource(
            when (transfer.state) {
                DccTransferState.OFFERED -> R.string.dcc_state_offered
                DccTransferState.ACCEPTING -> R.string.dcc_state_accepting
                DccTransferState.ACTIVE -> R.string.dcc_state_active
                DccTransferState.PARTIAL -> R.string.dcc_state_partial
                DccTransferState.COMPLETED -> R.string.dcc_state_completed
                DccTransferState.FAILED -> R.string.dcc_state_failed
                DccTransferState.REJECTED -> R.string.dcc_state_rejected
                DccTransferState.EXPIRED -> R.string.dcc_state_expired
                DccTransferState.REMOVED -> R.string.dcc_state_removed
            },
        )
    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        headlineContent = { Text(transfer.displayFilename) },
        supportingContent = {
            Text(stringResource(R.string.settings_direct_transfer_summary, direction, protocol, state))
        },
        trailingContent = {
            Row {
                if (transfer.state in TERMINAL_TRANSFER_STATES) {
                    TextButton(colors = readableTextButtonColors(), onClick = { onRemove(transfer.id) }) {
                        Text(stringResource(R.string.dcc_remove_record))
                    }
                }
                DccDownloadMenu(transfer, onSaveToDownloads)
            }
        },
        modifier = Modifier.testTag("settings_direct_transfer_${transfer.id}"),
    )
}

@HiltViewModel
class DirectConnectionsViewModel
    @Inject
    constructor(
        private val controller: DccTransferController,
    ) : ViewModel() {
        val transfers: StateFlow<List<DccTransferEntity>> =
            controller
                .observeAll()
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

        fun remove(transferId: Long) {
            viewModelScope.launch { controller.removeRecord(transferId) }
        }

        suspend fun saveToDownloads(transferId: Long) {
            controller.saveToDownloads(transferId)
        }
    }

private val TERMINAL_TRANSFER_STATES =
    setOf(
        DccTransferState.COMPLETED,
        DccTransferState.FAILED,
        DccTransferState.REJECTED,
        DccTransferState.EXPIRED,
        DccTransferState.REMOVED,
    )
