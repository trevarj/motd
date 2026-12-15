package io.github.trevarj.motd.ui.settings.bouncer

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.trevarj.motd.R
import io.github.trevarj.motd.bouncer.ChannelCommandFields
import io.github.trevarj.motd.bouncer.NetworkCommandFields
import io.github.trevarj.motd.bouncer.UserCommandFields
import io.github.trevarj.motd.irc.event.IrcClientState
import io.github.trevarj.motd.ui.nav.BouncerPanel
import io.github.trevarj.motd.ui.settings.NetworkStatusCard
import io.github.trevarj.motd.ui.settings.SettingsDivider
import io.github.trevarj.motd.ui.settings.SettingsGroup
import io.github.trevarj.motd.ui.settings.SettingsScaffold
import io.github.trevarj.motd.ui.settings.SettingsTarget
import io.github.trevarj.motd.ui.settings.text
import io.github.trevarj.motd.ui.theme.LocalMotdSemanticColors
import io.github.trevarj.motd.ui.theme.MotdTheme
import io.github.trevarj.motd.ui.theme.readableTextButtonColors
import io.github.trevarj.motd.ui.components.EffectDropdownMenu as DropdownMenu
import io.github.trevarj.motd.ui.components.EmojiText as Text
import io.github.trevarj.motd.ui.theme.UiIcon as Icon

data class BouncerControlCallbacks(
    val onConnect: () -> Unit = {},
    val onDisconnect: () -> Unit = {},
    val onRefresh: () -> Unit = {},
    val onProbe: () -> Unit = {},
    val onOpenChild: (Long) -> Unit = {},
    val onClearFeedback: () -> Unit = {},
    val onSetNetworkShown: (BouncerNetRow, Boolean) -> Unit = { _, _ -> },
    val onSetAllShown: (Boolean) -> Unit = {},
    val onCreateNetwork: (NetworkCommandFields) -> Unit = {},
    val onUpdateNetwork: (BouncerNetRow, NetworkCommandFields) -> Unit = { _, _ -> },
    val onDeleteNetwork: (BouncerNetRow) -> Unit = {},
    val onChannelStatus: (String) -> Unit = {},
    val onCreateChannel: (String, String, ChannelCommandFields) -> Unit = { _, _, _ -> },
    val onUpdateChannel: (String, String, ChannelCommandFields) -> Unit = { _, _, _ -> },
    val onDeleteChannel: (String, String) -> Unit = { _, _ -> },
    val onUpdateAccount: (String?, String?) -> Unit = { _, _ -> },
    val onSaslStatus: (String) -> Unit = {},
    val onSetSaslPlain: (String, String, String) -> Unit = { _, _, _ -> },
    val onResetSasl: (String) -> Unit = {},
    val onGenerateCertFp: (String, String) -> Unit = { _, _ -> },
    val onShowCertFp: (String) -> Unit = {},
    val onUserStatus: (String?) -> Unit = {},
    val onCreateUser: (String, String, Boolean, Boolean) -> Unit = { _, _, _, _ -> },
    val onUpdateUser: (String?, UserCommandFields) -> Unit = { _, _ -> },
    val onRequestUserDeletion: (String) -> Unit = {},
    val onConfirmUserDeletion: () -> Unit = {},
    val onCancelUserDeletion: () -> Unit = {},
    val onRunAsUser: (String, String) -> Unit = { _, _ -> },
    val onServerStatus: () -> Unit = {},
    val onServerNotice: (String) -> Unit = {},
    val onServerDebug: (Boolean) -> Unit = {},
    val onSubmitConsole: (String) -> Unit = {},
)

@Composable
fun BouncerNetworksScreen(
    rootNetworkId: Long,
    importAllByDefault: Boolean = false,
    panel: BouncerPanel = BouncerPanel.NETWORKS,
    highlightPanel: Boolean = false,
    onBack: () -> Unit = {},
    onOpenChild: (Long) -> Unit = {},
    viewModel: BouncerNetworksViewModel = hiltViewModel(),
) {
    LaunchedEffect(rootNetworkId, importAllByDefault) { viewModel.init(rootNetworkId, importAllByDefault) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    BouncerNetworksContent(
        state = state,
        onBack = onBack,
        panel = panel,
        highlightPanel = highlightPanel,
        callbacks =
            BouncerControlCallbacks(
                onConnect = viewModel::connect,
                onDisconnect = viewModel::disconnect,
                onRefresh = viewModel::refresh,
                onProbe = viewModel::probeCapabilities,
                onOpenChild = onOpenChild,
                onClearFeedback = viewModel::clearFeedback,
                onSetNetworkShown = viewModel::setNetworkShown,
                onSetAllShown = viewModel::setAllShown,
                onCreateNetwork = viewModel::createNetwork,
                onUpdateNetwork = viewModel::updateNetwork,
                onDeleteNetwork = viewModel::deleteFromBouncer,
                onChannelStatus = viewModel::channelStatus,
                onCreateChannel = viewModel::createChannel,
                onUpdateChannel = viewModel::updateChannel,
                onDeleteChannel = viewModel::deleteChannel,
                onUpdateAccount = viewModel::updateAccount,
                onSaslStatus = viewModel::saslStatus,
                onSetSaslPlain = viewModel::setSaslPlain,
                onResetSasl = viewModel::resetSasl,
                onGenerateCertFp = viewModel::generateCertFp,
                onShowCertFp = viewModel::showCertFp,
                onUserStatus = viewModel::userStatus,
                onCreateUser = viewModel::createUser,
                onUpdateUser = viewModel::updateUser,
                onRequestUserDeletion = viewModel::requestUserDeletion,
                onConfirmUserDeletion = viewModel::confirmUserDeletion,
                onCancelUserDeletion = viewModel::cancelUserDeletion,
                onRunAsUser = viewModel::runAsUser,
                onServerStatus = viewModel::serverStatus,
                onServerNotice = viewModel::sendServerNotice,
                onServerDebug = viewModel::setServerDebug,
                onSubmitConsole = viewModel::submitConsole,
            ),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BouncerNetworksContent(
    state: BouncerNetworksUiState,
    onBack: () -> Unit,
    callbacks: BouncerControlCallbacks,
    panel: BouncerPanel = BouncerPanel.NETWORKS,
    highlightPanel: Boolean = false,
) {
    val ready = state.rootState is IrcClientState.Ready
    BackHandler(onBack = onBack)
    val title =
        when (panel) {
            BouncerPanel.NETWORKS -> R.string.bouncer_tab_networks
            BouncerPanel.CHANNELS -> R.string.bouncer_tab_channels
            BouncerPanel.UPSTREAM_SIGN_IN -> R.string.bouncer_upstream_sign_in
            BouncerPanel.ADMIN -> R.string.bouncer_tab_admin
            BouncerPanel.CONSOLE -> R.string.bouncer_tab_console
        }
    SettingsScaffold(
        title = stringResource(title),
        onBack = onBack,
        scroll = false,
        pagePadding = false,
        topActions = {
            IconButton(onClick = callbacks.onRefresh, enabled = ready && !state.loading) {
                Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.action_refresh))
            }
        },
    ) {
        Column(Modifier.fillMaxSize()) {
            if (state.loading || state.probing || state.commandBusy) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            if (state.notice != null || state.error != null) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    state.notice?.let { Text(it.text(), modifier = Modifier.testTag("bouncer_command_notice")) }
                    state.error?.let { Text(it.text(), color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("bouncer_command_error")) }
                    TextButton(colors = readableTextButtonColors(), onClick = callbacks.onClearFeedback) { Text(stringResource(R.string.action_dismiss)) }
                }
            }
            SettingsTarget(if (highlightPanel) panel.name else null, panel.name) { modifier ->
                Column(modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    ConnectionAndCapabilityHeader(state, callbacks)
                }
            }
            Box(Modifier.fillMaxWidth().weight(1f)) {
                when (panel) {
                    BouncerPanel.NETWORKS -> {
                        NetworksPanel(state, ready, callbacks)
                    }

                    BouncerPanel.CHANNELS -> {
                        ChannelsPanel(state, ready, callbacks)
                    }

                    BouncerPanel.UPSTREAM_SIGN_IN -> {
                        AccountPanel(state, ready, callbacks)
                    }

                    BouncerPanel.ADMIN -> {
                        if (state.canAdminister) {
                            AdminPanel(state, ready, callbacks)
                        } else {
                            Text(stringResource(R.string.bouncer_admin_unavailable), Modifier.padding(16.dp))
                        }
                    }

                    BouncerPanel.CONSOLE -> {
                        ConsolePanel(state, ready, callbacks)
                    }
                }
            }
        }
    }
    state.pendingUserDeletion?.takeIf { panel == BouncerPanel.ADMIN && state.canAdminister }?.let { pending ->
        AlertDialog(
            onDismissRequest = callbacks.onCancelUserDeletion,
            title = { Text(stringResource(R.string.bouncer_user_delete_final_title)) },
            text = { Text(stringResource(R.string.bouncer_user_delete_final_message, pending.username)) },
            confirmButton = {
                TextButton(
                    colors = readableTextButtonColors(),
                    onClick = callbacks.onConfirmUserDeletion,
                    enabled = state.canDeleteUser,
                ) {
                    Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(colors = readableTextButtonColors(), onClick = callbacks.onCancelUserDeletion) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun ConnectionAndCapabilityHeader(
    state: BouncerNetworksUiState,
    callbacks: BouncerControlCallbacks,
) {
    val scope =
        state.root?.name?.let { stringResource(R.string.settings_network_soju_suffix, it) }
            ?: stringResource(R.string.bouncer_kind_soju)
    SettingsGroup { NetworkStatusCard(state.rootState, scope, callbacks.onConnect, callbacks.onDisconnect) }
    if (state.rootState is IrcClientState.Ready) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(if (state.capabilities.verified) R.string.bouncer_commands_verified else R.string.bouncer_commands_unverified),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!state.capabilities.verified) {
                TextButton(colors = readableTextButtonColors(), onClick = callbacks.onProbe, enabled = !state.probing) {
                    Text(stringResource(R.string.bouncer_probe_again))
                }
            }
        }
    }
}

@Composable
internal fun bouncerNetworkListingSummary(state: BouncerNetworksUiState): String =
    when {
        state.loading -> {
            stringResource(R.string.bouncer_overview_loading)
        }

        state.listingFailed -> {
            stringResource(R.string.bouncer_overview_listing_failed)
        }

        state.rows.isEmpty() && state.rootState !is IrcClientState.Ready -> {
            stringResource(R.string.bouncer_overview_connect_to_load)
        }

        state.rows.isEmpty() && state.listingLoaded -> {
            stringResource(R.string.bouncer_overview_no_networks)
        }

        state.rows.isEmpty() -> {
            stringResource(R.string.bouncer_overview_loading)
        }

        else -> {
            val count =
                pluralStringResource(
                    R.plurals.bouncer_overview_counts,
                    state.rows.size,
                    state.rows.size,
                    state.rows.count { it.shownInMotd },
                )
            if (state.listingLoaded && state.rootState is IrcClientState.Ready) count else stringResource(R.string.bouncer_overview_last_loaded, count)
        }
    }

@Composable
private fun NetworksPanel(
    state: BouncerNetworksUiState,
    enabled: Boolean,
    callbacks: BouncerControlCallbacks,
) {
    var showCreate by remember { mutableStateOf(false) }
    var editRow by remember { mutableStateOf<BouncerNetRow?>(null) }
    val canEditRemote = enabled && state.listingLoaded && !state.listingFailed && !state.commandBusy
    val canCreate = enabled && state.capabilities.supports("network create") && !state.commandBusy
    LaunchedEffect(canCreate) { if (!canCreate) showCreate = false }
    LaunchedEffect(canEditRemote, state.rows) {
        val editing = editRow
        if (editing != null && (!canEditRemote || editing !in state.rows)) editRow = null
    }
    val shape = MaterialTheme.shapes.medium
    val topShape = remember(shape) { shape.copy(bottomStart = CornerSize(0.dp), bottomEnd = CornerSize(0.dp)) }
    val bottomShape = remember(shape) { shape.copy(topStart = CornerSize(0.dp), topEnd = CornerSize(0.dp)) }
    LazyColumn(
        modifier = Modifier.fillMaxSize().testTag("bouncer_networks_panel"),
        contentPadding = PaddingValues(16.dp),
    ) {
        item {
            Text(
                stringResource(R.string.bouncer_networks_help),
                modifier = Modifier.padding(bottom = 12.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (state.rows.isEmpty()) {
            item {
                Text(
                    bouncerNetworkListingSummary(state),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (state.listingFailed) {
                    TextButton(colors = readableTextButtonColors(), onClick = callbacks.onRefresh, enabled = enabled && !state.loading) {
                        Text(stringResource(R.string.action_refresh))
                    }
                }
            }
        }
        if (state.rows.isNotEmpty()) {
            item {
                val allShown = state.rows.all { it.shownInMotd }
                val count =
                    pluralStringResource(
                        R.plurals.bouncer_overview_counts,
                        state.rows.size,
                        state.rows.size,
                        state.rows.count { it.shownInMotd },
                    )
                if (state.loading || state.listingFailed) {
                    Text(bouncerNetworkListingSummary(state))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (enabled && state.listingLoaded && !state.listingFailed) count else stringResource(R.string.bouncer_overview_last_loaded, count),
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        colors = readableTextButtonColors(),
                        onClick = { callbacks.onSetAllShown(!allShown) },
                        enabled = enabled && !state.commandBusy,
                        modifier = Modifier.testTag("bouncer_toggle_all"),
                    ) {
                        Text(stringResource(if (allShown) R.string.bouncer_hide_all_in_motd else R.string.bouncer_show_all_in_motd))
                    }
                }
                if (state.listingFailed) {
                    TextButton(colors = readableTextButtonColors(), onClick = callbacks.onRefresh, enabled = enabled && !state.loading) {
                        Text(stringResource(R.string.action_refresh))
                    }
                }
            }
        }
        itemsIndexed(state.rows, key = { _, row -> row.netId }) { index, row ->
            val first = index == 0
            val last = index == state.rows.lastIndex
            BouncerRow(
                row = row,
                shape =
                    when {
                        first && last -> shape
                        first -> topShape
                        last -> bottomShape
                        else -> RectangleShape
                    },
                showDivider = !last,
                visibilityEditable = enabled && !state.commandBusy,
                remoteActionsEnabled = canEditRemote,
                onOpenChild = callbacks.onOpenChild,
                onSetNetworkShown = callbacks.onSetNetworkShown,
                onEdit = { editRow = it },
                onDeleteFromBouncer = callbacks.onDeleteNetwork,
            )
        }
        item {
            Button(
                onClick = { showCreate = true },
                enabled = canCreate,
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp).testTag("bouncer_add_network"),
            ) {
                Icon(Icons.Filled.Add, contentDescription = null)
                Text(stringResource(R.string.bouncer_add_to_bouncer), Modifier.padding(start = 8.dp))
            }
        }
    }
    if (showCreate && canCreate) {
        NetworkEditorDialog(
            existingName = null,
            onDismiss = { showCreate = false },
            onSubmit = { fields ->
                showCreate = false
                callbacks.onCreateNetwork(fields)
            },
        )
    }
    editRow?.takeIf { canEditRemote && it in state.rows }?.let { row ->
        NetworkEditorDialog(
            existingName = row.name,
            onDismiss = { editRow = null },
            onSubmit = { fields ->
                editRow = null
                callbacks.onUpdateNetwork(row, fields)
            },
        )
    }
}

@Composable
private fun BouncerRow(
    row: BouncerNetRow,
    shape: Shape,
    showDivider: Boolean,
    visibilityEditable: Boolean,
    remoteActionsEnabled: Boolean,
    onOpenChild: (Long) -> Unit,
    onSetNetworkShown: (BouncerNetRow, Boolean) -> Unit,
    onEdit: (BouncerNetRow) -> Unit,
    onDeleteFromBouncer: (BouncerNetRow) -> Unit,
) {
    var menuOpen by remember(row, remoteActionsEnabled) { mutableStateOf(false) }
    var showDeleteConfirm by remember(row, remoteActionsEnabled) { mutableStateOf(false) }
    val showInMotdLabel = stringResource(R.string.bouncer_show_in_motd)
    val childId = row.childNetworkId?.takeIf { row.shownInMotd }
    val status =
        when (row.bouncerState) {
            "connected" -> stringResource(R.string.network_settings_status_connected)
            "connecting" -> stringResource(R.string.network_settings_status_connecting)
            "disconnected" -> stringResource(R.string.network_settings_status_disconnected)
            else -> null
        }
    val upstream =
        status?.let { stringResource(R.string.bouncer_upstream_state, it) }
            ?: stringResource(R.string.bouncer_upstream_state_unknown)
    Surface(shape = shape, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column {
            BouncerRowContents(
                row = row,
                childId = childId,
                upstream = upstream,
                showInMotdLabel = showInMotdLabel,
                visibilityEditable = visibilityEditable,
                onOpenChild = onOpenChild,
                onSetNetworkShown = onSetNetworkShown,
                actions = {
                    Box {
                        IconButton(onClick = { menuOpen = true }, enabled = remoteActionsEnabled, modifier = Modifier.testTag("bouncer_menu_${row.netId}")) {
                            Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.action_more))
                        }
                        DropdownMenu(expanded = menuOpen && remoteActionsEnabled, onDismissRequest = { menuOpen = false }, containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.bouncer_edit_on_soju)) },
                                leadingIcon = { Icon(Icons.Outlined.Edit, contentDescription = null) },
                                onClick = {
                                    menuOpen = false
                                    onEdit(row)
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.bouncer_delete_from_bouncer), color = MaterialTheme.colorScheme.error) },
                                leadingIcon = { Icon(Icons.Outlined.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                                onClick = {
                                    menuOpen = false
                                    showDeleteConfirm = true
                                },
                            )
                        }
                    }
                },
            )
            if (showDivider) SettingsDivider(afterLeadingIcon = true)
        }
    }
    if (showDeleteConfirm && remoteActionsEnabled) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text(stringResource(R.string.bouncer_delete_confirm_title)) },
            text = { Text(stringResource(R.string.bouncer_delete_confirm_message, row.name)) },
            confirmButton = {
                TextButton(colors = readableTextButtonColors(), onClick = {
                    showDeleteConfirm = false
                    onDeleteFromBouncer(row)
                }) {
                    Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(colors = readableTextButtonColors(), onClick = { showDeleteConfirm = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun BouncerRowContents(
    row: BouncerNetRow,
    childId: Long?,
    upstream: String,
    showInMotdLabel: String,
    visibilityEditable: Boolean,
    onOpenChild: (Long) -> Unit,
    onSetNetworkShown: (BouncerNetRow, Boolean) -> Unit,
    actions: @Composable () -> Unit,
) {
    ListItem(
        modifier =
            Modifier.testTag("bouncer_row_${row.netId}").then(
                if (childId != null) Modifier.clickable { onOpenChild(childId) } else Modifier,
            ),
        headlineContent = { Text(row.name) },
        supportingContent = {
            Text(row.host?.let { stringResource(R.string.settings_network_supporting_status, it, upstream) } ?: upstream)
        },
        leadingContent = {
            Box(
                Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(bouncerStateColor(row.bouncerState)),
            )
        },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(
                    checked = row.shownInMotd,
                    onCheckedChange = { shown -> onSetNetworkShown(row, shown) },
                    enabled = visibilityEditable,
                    modifier =
                        Modifier.testTag("bouncer_switch_${row.netId}").semantics {
                            contentDescription = showInMotdLabel
                        },
                )
                actions()
            }
        },
        colors =
            androidx.compose.material3.ListItemDefaults
                .colors(containerColor = Color.Transparent),
    )
}

@Composable
private fun bouncerStateColor(state: String?): Color {
    val semanticColors = LocalMotdSemanticColors.current
    return when (state) {
        "connected" -> semanticColors.success
        "connecting" -> semanticColors.warning
        else -> MaterialTheme.colorScheme.outlineVariant
    }
}

@Preview
@Composable
private fun BouncerNetworksReadyPreview() {
    MotdTheme {
        BouncerNetworksContent(
            state =
                BouncerNetworksUiState(
                    rootState = IrcClientState.Ready("me", emptySet(), emptyMap()),
                    capabilities =
                        io.github.trevarj.motd.bouncer.BouncerServCapabilities(
                            setOf("network create", "network update", "server status"),
                            verified = true,
                        ),
                    rows =
                        listOf(
                            BouncerNetRow("1", "Libera", "irc.libera.chat", "connected", childNetworkId = 5, shownInMotd = true),
                            BouncerNetRow("2", "OFTC", "irc.oftc.net", "disconnected", childNetworkId = null, shownInMotd = false),
                        ),
                ),
            onBack = {},
            callbacks = BouncerControlCallbacks(),
        )
    }
}
