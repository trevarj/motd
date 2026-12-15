package io.github.trevarj.motd.ui.settings.bouncer

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.GroupAdd
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import io.github.trevarj.motd.R
import io.github.trevarj.motd.bouncer.ChannelCommandFields
import io.github.trevarj.motd.data.db.BouncerTranscriptRow
import io.github.trevarj.motd.ui.components.popupEffectSurface
import io.github.trevarj.motd.ui.settings.SettingsActionRow
import io.github.trevarj.motd.ui.settings.SettingsDivider
import io.github.trevarj.motd.ui.settings.SettingsGroup
import io.github.trevarj.motd.ui.settings.SettingsNavigationRow
import io.github.trevarj.motd.ui.theme.UiDropdownTrailingIcon
import io.github.trevarj.motd.ui.theme.readableForeground
import io.github.trevarj.motd.ui.theme.readableOutlinedTextFieldColors
import io.github.trevarj.motd.ui.theme.readableTextButtonColors
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import io.github.trevarj.motd.ui.components.EmojiOutlinedTextField as OutlinedTextField
import io.github.trevarj.motd.ui.components.EmojiText as Text
import io.github.trevarj.motd.ui.theme.UiIcon as Icon

@Composable
fun ChannelsPanel(
    state: BouncerNetworksUiState,
    connected: Boolean,
    callbacks: BouncerControlCallbacks,
) {
    val networks = state.selectableNetworks
    val enabled = state.guidedCommandsEnabled(connected)
    val supports = state.capabilities::supports
    var statusNetwork by remember(state.root?.id) { mutableStateOf<BouncerNetRow?>(null) }
    val refreshTarget = networks.currentTarget(statusNetwork)
    var showStatus by remember { mutableStateOf(false) }
    var operation by remember(enabled, state.capabilities, state.root?.id) { mutableStateOf<ChannelOperation?>(null) }
    var deletion by remember(enabled, state.capabilities, state.root?.id) { mutableStateOf<ChannelTarget?>(null) }
    val deleteTarget = deletion
    val canDelete = enabled && supports(ChannelOperation.DELETE.command) && networks.currentTarget(deleteTarget?.network) != null
    LaunchedEffect(canDelete) { if (!canDelete) deletion = null }

    PanelDirectory("bouncer_channels_panel") {
        SettingsGroup {
            SettingsNavigationRow(
                title = stringResource(R.string.bouncer_channels_configured),
                summary = stringResource(R.string.bouncer_channel_status_latest),
                icon = Icons.Outlined.Forum,
                onClick = { showStatus = true },
            )
            SettingsDivider(afterLeadingIcon = true)
            Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                IrcNetworkPicker(
                    networks = networks,
                    selected = refreshTarget,
                    onSelected = { statusNetwork = it },
                    enabled = enabled && supports("channel status"),
                    tag = "bouncer_channel_status_network",
                )
            }
            SettingsActionRow(
                title = stringResource(R.string.action_refresh),
                summary = stringResource(R.string.bouncer_channels_help),
                enabled = enabled && supports("channel status") && refreshTarget != null,
                onClick = { refreshTarget?.let { callbacks.onChannelStatus(it.name) } },
            )
        }
        SettingsGroup(title = stringResource(R.string.bouncer_channel_editor)) {
            ChannelOperation.entries.forEach { action ->
                SettingsNavigationRow(
                    title = stringResource(action.title),
                    summary = stringResource(action.summary),
                    icon =
                        when (action) {
                            ChannelOperation.CREATE -> Icons.Outlined.AddCircleOutline
                            ChannelOperation.UPDATE -> Icons.Outlined.Tune
                            ChannelOperation.DELETE -> Icons.Outlined.Delete
                        },
                    enabled = enabled && networks.isNotEmpty() && supports(action.command),
                    onClick = { operation = action },
                )
            }
        }
    }

    if (showStatus) {
        ChannelStatusDialog(state.channels, onDismiss = { showStatus = false })
    }
    operation?.let { action ->
        ChannelCommandDialog(
            operation = action,
            networks = networks,
            onDismiss = { operation = null },
            onSubmit = { target, fields ->
                operation = null
                when (action) {
                    ChannelOperation.CREATE -> callbacks.onCreateChannel(target.channel, target.network.name, fields)
                    ChannelOperation.UPDATE -> callbacks.onUpdateChannel(target.channel, target.network.name, fields)
                    ChannelOperation.DELETE -> deletion = target
                }
            },
        )
    }
    if (deleteTarget != null && canDelete) {
        ConfirmDialog(
            title = stringResource(R.string.bouncer_channel_delete_title),
            message = stringResource(R.string.bouncer_channel_delete_message, deleteTarget.channel, deleteTarget.network.name),
            destructive = true,
            confirmLabel = R.string.action_delete,
            onDismiss = { deletion = null },
            onConfirm = {
                deletion = null
                callbacks.onDeleteChannel(deleteTarget.channel, deleteTarget.network.name)
            },
        )
    }
}

private enum class ChannelOperation(
    val command: String,
    val title: Int,
    val summary: Int,
    val action: Int,
) {
    CREATE("channel create", R.string.bouncer_channel_add_title, R.string.bouncer_channel_add_summary, R.string.bouncer_add),
    UPDATE("channel update", R.string.bouncer_channel_edit_title, R.string.bouncer_channel_edit_summary, R.string.action_save),
    DELETE("channel delete", R.string.bouncer_channel_remove_label, R.string.bouncer_channel_remove_summary, R.string.action_continue),
}

private data class ChannelTarget(
    val channel: String,
    val network: BouncerNetRow,
)

@Composable
private fun ChannelStatusDialog(
    channels: List<BouncerChannelRow>,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.bouncer_channels_configured)) },
        text = {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 440.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item {
                    Text(
                        stringResource(R.string.bouncer_channel_status_latest),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (channels.isEmpty()) {
                    item { Text(stringResource(R.string.bouncer_channels_empty)) }
                } else {
                    items(channels) { row ->
                        SettingsGroup {
                            Column(Modifier.fillMaxWidth().padding(12.dp)) {
                                Text(row.name, fontWeight = FontWeight.Medium)
                                Text(
                                    if (row.detached) {
                                        "${row.status} · ${stringResource(R.string.bouncer_channel_detached)}"
                                    } else {
                                        row.status
                                    },
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(colors = readableTextButtonColors(), onClick = onDismiss) { Text(stringResource(R.string.action_dismiss)) }
        },
    )
}

@Composable
private fun ChannelCommandDialog(
    operation: ChannelOperation,
    networks: List<BouncerNetRow>,
    onDismiss: () -> Unit,
    onSubmit: (ChannelTarget, ChannelCommandFields) -> Unit,
) {
    var network by remember { mutableStateOf<BouncerNetRow?>(null) }
    var channel by remember { mutableStateOf("") }
    var detached by remember { mutableStateOf<Boolean?>(null) }
    var relayDetached by remember { mutableStateOf("") }
    var reattachOn by remember { mutableStateOf("") }
    var detachAfter by remember { mutableStateOf("") }
    var detachOn by remember { mutableStateOf("") }
    val selectedNetwork = networks.currentTarget(network)
    val targetName = channel.trim()
    val validChannel = targetName.isNotEmpty() && targetName.none { it.isWhitespace() || it in "/," }
    val hasChanges =
        detached != null || relayDetached.isNotBlank() || reattachOn.isNotBlank() || detachAfter.isNotBlank() || detachOn.isNotBlank()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(operation.title)) },
        text = {
            Column(
                Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                IrcNetworkPicker(networks, selectedNetwork, onSelected = { network = it }, tag = "bouncer_channel_command_network")
                PanelTextField(channel, { channel = it }, R.string.new_sheet_channel_hint) {
                    Text(stringResource(R.string.new_sheet_channel_guidance))
                }
                if (operation != ChannelOperation.DELETE) {
                    TriStateField(stringResource(R.string.bouncer_channel_detached), detached) { detached = it }
                    FilterField(relayDetached, { relayDetached = it }, R.string.bouncer_channel_relay_detached)
                    FilterField(reattachOn, { reattachOn = it }, R.string.bouncer_channel_reattach_on)
                    PanelTextField(detachAfter, { detachAfter = it }, R.string.bouncer_channel_detach_after) {
                        Text(stringResource(R.string.bouncer_channel_duration_help))
                    }
                    FilterField(detachOn, { detachOn = it }, R.string.bouncer_channel_detach_on)
                }
            }
        },
        confirmButton = {
            TextButton(
                colors = readableTextButtonColors(),
                enabled = selectedNetwork != null && validChannel && (operation != ChannelOperation.UPDATE || hasChanges),
                onClick = {
                    selectedNetwork?.let {
                        onSubmit(
                            ChannelTarget(targetName, it),
                            ChannelCommandFields(
                                detached = detached,
                                relayDetached = relayDetached.trim().takeIf(String::isNotEmpty),
                                reattachOn = reattachOn.trim().takeIf(String::isNotEmpty),
                                detachAfter = detachAfter.trim().takeIf(String::isNotEmpty),
                                detachOn = detachOn.trim().takeIf(String::isNotEmpty),
                            ),
                        )
                    }
                },
            ) { Text(stringResource(operation.action)) }
        },
        dismissButton = { PanelCancelButton(onDismiss) },
    )
}

@Composable
fun AccountPanel(
    state: BouncerNetworksUiState,
    connected: Boolean,
    callbacks: BouncerControlCallbacks,
) {
    val networks = state.selectableNetworks
    val enabled = state.guidedCommandsEnabled(connected)
    val supports = state.capabilities::supports
    var network by remember(state.root?.id) { mutableStateOf<BouncerNetRow?>(null) }
    val target = networks.currentTarget(network)
    var showIdentity by remember(enabled, state.capabilities, state.root?.id) { mutableStateOf(false) }
    var authAction by remember(enabled, state.capabilities, state.root?.id) { mutableStateOf<UpstreamAuthAction?>(null) }
    val pending = authAction
    val authTarget = networks.currentTarget(pending?.network)
    LaunchedEffect(authTarget) { if (authTarget == null) authAction = null }

    fun canRun(path: String) = enabled && target != null && supports(path)

    PanelDirectory("bouncer_account_panel") {
        SettingsGroup {
            SettingsNavigationRow(
                title = stringResource(R.string.bouncer_account_identity),
                summary = stringResource(R.string.bouncer_account_identity_help),
                icon = Icons.Outlined.PersonOutline,
                enabled = enabled && supports("user update"),
                onClick = { showIdentity = true },
            )
        }
        SettingsGroup(title = stringResource(R.string.bouncer_account_upstream_auth)) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                IrcNetworkPicker(networks, target, onSelected = { network = it })
            }
            SettingsActionRow(
                title = stringResource(R.string.bouncer_status),
                enabled = canRun("sasl status"),
                onClick = { target?.let { callbacks.onSaslStatus(it.name) } },
            )
        }
        SettingsGroup {
            SettingsNavigationRow(
                title = stringResource(R.string.bouncer_sasl_password_title),
                summary = stringResource(R.string.bouncer_sasl_password_summary),
                icon = Icons.Outlined.Lock,
                enabled = canRun("sasl set-plain"),
                onClick = { target?.let { authAction = UpstreamAuthAction(it, AuthOperation.PASSWORD) } },
            )
        }
        SettingsGroup {
            SettingsNavigationRow(
                title = stringResource(R.string.bouncer_certfp_title),
                summary = stringResource(R.string.bouncer_certfp_help),
                icon = Icons.Outlined.Security,
                enabled = canRun("certfp generate"),
                onClick = { target?.let { authAction = UpstreamAuthAction(it, AuthOperation.CERTIFICATE) } },
            )
            SettingsActionRow(
                title = stringResource(R.string.bouncer_certfp_show),
                enabled = canRun("certfp fingerprint"),
                onClick = { target?.let { callbacks.onShowCertFp(it.name) } },
            )
        }
        SettingsGroup {
            SettingsNavigationRow(
                title = stringResource(R.string.bouncer_sasl_reset_label),
                icon = Icons.Outlined.Delete,
                enabled = canRun("sasl reset"),
                onClick = { target?.let { authAction = UpstreamAuthAction(it, AuthOperation.RESET) } },
            )
        }
    }
    if (showIdentity) {
        FallbackIdentityDialog(
            onDismiss = { showIdentity = false },
            onSubmit = { nick, realName ->
                showIdentity = false
                callbacks.onUpdateAccount(nick, realName)
            },
        )
    }
    if (authTarget != null) {
        val name = authTarget.name
        when (pending?.operation) {
            AuthOperation.PASSWORD -> {
                SaslPlainDialog(
                    network = name,
                    onDismiss = { authAction = null },
                    onSubmit = { username, password ->
                        authAction = null
                        callbacks.onSetSaslPlain(name, username, password)
                    },
                )
            }

            AuthOperation.CERTIFICATE -> {
                CertificateDialog(
                    network = name,
                    onDismiss = { authAction = null },
                    onSubmit = { keyType ->
                        authAction = null
                        callbacks.onGenerateCertFp(name, keyType)
                    },
                )
            }

            AuthOperation.RESET -> {
                ConfirmDialog(
                    title = stringResource(R.string.bouncer_sasl_reset_title),
                    message = stringResource(R.string.bouncer_sasl_reset_message, name),
                    destructive = true,
                    onDismiss = { authAction = null },
                    onConfirm = {
                        authAction = null
                        callbacks.onResetSasl(name)
                    },
                )
            }

            null -> {
                Unit
            }
        }
    }
}

private enum class AuthOperation { PASSWORD, CERTIFICATE, RESET }

private data class UpstreamAuthAction(
    val network: BouncerNetRow,
    val operation: AuthOperation,
)

@Composable
private fun FallbackIdentityDialog(
    onDismiss: () -> Unit,
    onSubmit: (String?, String?) -> Unit,
) {
    var nick by remember { mutableStateOf("") }
    var realName by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.bouncer_account_identity)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.bouncer_account_identity_help))
                PanelTextField(nick, { nick = it }, R.string.bouncer_field_nick)
                PanelTextField(realName, { realName = it }, R.string.onboarding_field_realname)
            }
        },
        confirmButton = {
            TextButton(
                colors = readableTextButtonColors(),
                enabled = nick.isNotBlank() || realName.isNotBlank(),
                onClick = { onSubmit(nick.trim().takeIf(String::isNotEmpty), realName.trim().takeIf(String::isNotEmpty)) },
            ) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = { PanelCancelButton(onDismiss) },
    )
}

private val certKeyTypes = listOf("ed25519", "ecdsa", "rsa")

@Composable
private fun CertificateDialog(
    network: String,
    onDismiss: () -> Unit,
    onSubmit: (String) -> Unit,
) {
    var keyType by remember { mutableStateOf(certKeyTypes.first()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.bouncer_certfp_generate_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.bouncer_certfp_generate_message, network))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    certKeyTypes.forEach { type ->
                        FilterChip(selected = keyType == type, onClick = { keyType = type }, label = { Text(type) })
                    }
                }
            }
        },
        confirmButton = {
            TextButton(colors = readableTextButtonColors(), onClick = { onSubmit(keyType) }) {
                Text(stringResource(R.string.bouncer_certfp_generate))
            }
        },
        dismissButton = { PanelCancelButton(onDismiss) },
    )
}

@Composable
fun AdminPanel(
    state: BouncerNetworksUiState,
    connected: Boolean,
    callbacks: BouncerControlCallbacks,
) {
    val administrator = connected && state.capabilities.verified && state.capabilities.administrator
    val enabled = administrator && !state.commandBusy
    var dialog by remember(enabled, state.capabilities, state.root?.id) { mutableStateOf<AdminDialog?>(null) }

    fun canRun(command: String) = enabled && state.capabilities.supports(command)

    PanelDirectory("bouncer_admin_panel") {
        if (!administrator) {
            Text(stringResource(R.string.bouncer_admin_unavailable))
        } else {
            SettingsGroup(title = stringResource(R.string.bouncer_admin_users)) {
                SettingsActionRow(
                    title = stringResource(R.string.bouncer_status),
                    summary = stringResource(R.string.bouncer_admin_users_help),
                    enabled = canRun("user status"),
                    onClick = { callbacks.onUserStatus(null) },
                )
                SettingsNavigationRow(
                    title = stringResource(R.string.bouncer_user_create),
                    icon = Icons.Outlined.GroupAdd,
                    enabled = canRun("user create"),
                    onClick = { dialog = AdminDialog.CREATE_USER },
                )
                SettingsNavigationRow(
                    title = stringResource(R.string.bouncer_user_update_title),
                    icon = Icons.Outlined.Edit,
                    enabled = canRun("user update"),
                    onClick = { dialog = AdminDialog.UPDATE_USER },
                )
            }
            SettingsGroup(title = stringResource(R.string.bouncer_admin_server)) {
                SettingsActionRow(
                    title = stringResource(R.string.bouncer_status),
                    summary = stringResource(R.string.bouncer_admin_server_help),
                    enabled = canRun("server status"),
                    onClick = callbacks.onServerStatus,
                )
                SettingsNavigationRow(
                    title = stringResource(R.string.bouncer_server_notice),
                    icon = Icons.Outlined.Notifications,
                    enabled = canRun("server notice"),
                    onClick = { dialog = AdminDialog.SERVER_NOTICE },
                )
            }
            SettingsGroup {
                SettingsNavigationRow(
                    title = stringResource(R.string.bouncer_admin_advanced),
                    summary = stringResource(R.string.bouncer_admin_advanced_summary),
                    icon = Icons.Outlined.Tune,
                    enabled = canRun("user run") || canRun("user delete") || canRun("server debug"),
                    onClick = { dialog = AdminDialog.ADVANCED },
                )
            }
        }
    }
    when (dialog) {
        AdminDialog.ADVANCED -> {
            AlertDialog(
                onDismissRequest = { dialog = null },
                title = { Text(stringResource(R.string.bouncer_admin_advanced)) },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        SettingsActionRow(
                            title = stringResource(R.string.bouncer_user_run),
                            enabled = canRun("user run"),
                            onClick = { dialog = AdminDialog.RUN_AS_USER },
                        )
                        SettingsActionRow(
                            title = stringResource(R.string.bouncer_user_delete_title),
                            destructive = true,
                            enabled = canRun("user delete"),
                            onClick = { dialog = AdminDialog.DELETE_USER },
                        )
                        SettingsActionRow(
                            title = stringResource(R.string.bouncer_debug_enable),
                            enabled = canRun("server debug"),
                            onClick = { dialog = AdminDialog.ENABLE_DEBUG },
                        )
                        SettingsActionRow(
                            title = stringResource(R.string.bouncer_debug_disable),
                            enabled = canRun("server debug"),
                            onClick = {
                                dialog = null
                                callbacks.onServerDebug(false)
                            },
                        )
                    }
                },
                confirmButton = {
                    TextButton(colors = readableTextButtonColors(), onClick = { dialog = null }) { Text(stringResource(R.string.action_dismiss)) }
                },
            )
        }

        AdminDialog.CREATE_USER -> {
            UserCreateDialog(
                onDismiss = { dialog = null },
                onSubmit = { username, password, admin, userEnabled ->
                    dialog = null
                    callbacks.onCreateUser(username, password, admin, userEnabled)
                },
            )
        }

        AdminDialog.UPDATE_USER -> {
            UserUpdateDialog(
                currentUsername = state.root?.username.orEmpty(),
                administrator = true,
                onDismiss = { dialog = null },
                onSubmit = { username, fields ->
                    dialog = null
                    callbacks.onUpdateUser(username, fields)
                },
            )
        }

        AdminDialog.DELETE_USER -> {
            TypedUserDeleteDialog(
                onDismiss = { dialog = null },
                onSubmit = { username ->
                    dialog = null
                    callbacks.onRequestUserDeletion(username)
                },
            )
        }

        AdminDialog.RUN_AS_USER -> {
            TextCommandDialog(
                title = stringResource(R.string.bouncer_user_run_title),
                firstLabel = stringResource(R.string.onboarding_field_username),
                secondLabel = stringResource(R.string.bouncer_console_command),
                onDismiss = { dialog = null },
                onSubmit = { username, command ->
                    dialog = null
                    callbacks.onRunAsUser(username, command)
                },
            )
        }

        AdminDialog.SERVER_NOTICE -> {
            TextCommandDialog(
                title = stringResource(R.string.bouncer_server_notice_title),
                firstLabel = stringResource(R.string.bouncer_server_notice_message),
                warning = stringResource(R.string.bouncer_server_notice_warning),
                onDismiss = { dialog = null },
                onSubmit = { message, _ ->
                    dialog = null
                    callbacks.onServerNotice(message)
                },
            )
        }

        AdminDialog.ENABLE_DEBUG -> {
            ConfirmDialog(
                title = stringResource(R.string.bouncer_debug_enable_title),
                message = stringResource(R.string.bouncer_debug_enable_warning),
                destructive = true,
                onDismiss = { dialog = null },
                onConfirm = {
                    dialog = null
                    callbacks.onServerDebug(true)
                },
            )
        }

        null -> {
            Unit
        }
    }
}

@Composable
fun ConsolePanel(
    state: BouncerNetworksUiState,
    connected: Boolean,
    callbacks: BouncerControlCallbacks,
) {
    var command by remember { mutableStateOf("") }
    val suggestions =
        remember(state.capabilities.commandPaths, command) {
            bouncerCommandSuggestions(state.capabilities.commandPaths, command)
        }
    val canSend = connected && command.isNotBlank() && !state.commandBusy
    val send = {
        if (canSend) {
            callbacks.onSubmitConsole(command)
            command = ""
        }
    }
    Column(
        Modifier.fillMaxSize().padding(12.dp).testTag("bouncer_console_panel"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth().weight(1f),
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Column {
                Row(
                    Modifier.padding(start = 16.dp, top = 12.dp, end = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Outlined.Terminal,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.readableForeground(MaterialTheme.colorScheme.primary, minimumContrast = 3.0),
                    )
                    Text(stringResource(R.string.bouncer_console_output), style = MaterialTheme.typography.titleSmall)
                }
                ConsoleTranscript(state.transcript, Modifier.fillMaxWidth().weight(1f))
            }
        }
        SettingsGroup {
            Column(Modifier.padding(12.dp)) {
                if (suggestions.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        suggestions.take(3).forEach { suggestion ->
                            FilterChip(
                                selected = false,
                                onClick = { command = suggestion },
                                label = { Text(suggestion, maxLines = 1) },
                            )
                        }
                    }
                }
                OutlinedTextField(
                    colors = readableOutlinedTextFieldColors(),
                    value = command,
                    onValueChange = { if ('\r' !in it && '\n' !in it) command = it },
                    label = { Text(stringResource(R.string.bouncer_console_command)) },
                    supportingText = {
                        Text(
                            if (state.capabilities.verified) {
                                stringResource(R.string.bouncer_console_help)
                            } else {
                                stringResource(R.string.bouncer_console_unverified)
                            },
                        )
                    },
                    trailingIcon = {
                        IconButton(onClick = send, enabled = canSend) {
                            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = stringResource(R.string.action_send))
                        }
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { send() }),
                    singleLine = true,
                    modifier =
                        Modifier.fillMaxWidth().testTag("bouncer_console_input").onPreviewKeyEvent {
                            if (it.key != Key.Enter && it.key != Key.NumPadEnter) return@onPreviewKeyEvent false
                            if (it.type == KeyEventType.KeyUp) send()
                            true
                        },
                )
            }
        }
    }
}

@Composable
private fun ConsoleTranscript(
    rows: List<BouncerTranscriptRow>,
    modifier: Modifier,
) {
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var previous by remember { mutableStateOf(rows) }
    var pending by remember { mutableStateOf<Long?>(null) }
    var visible by remember { mutableStateOf(false) }
    val wasParked = remember(rows) { list.canScrollForward || list.isScrollInProgress }
    LaunchedEffect(rows) {
        pending = pendingConsoleOutput(previous, rows, pending, wasParked)
        previous = rows
        val target = pending
        if (target != null) {
            val index = rows.indexOfLast { it.id == target }
            withFrameNanos { }
            snapshotFlow { list.isScrollInProgress }.first { !it }
            visible = list.hasOutputBelow(index)
            if (visible) snapshotFlow { list.hasOutputBelow(index) }.first { !it }
        }
        pending = null
        visible = false
    }
    Box(modifier) {
        LazyColumn(
            state = list,
            modifier = Modifier.fillMaxSize().testTag("bouncer_console_transcript"),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (rows.isEmpty()) {
                item { Text(stringResource(R.string.bouncer_console_empty)) }
            }
            items(rows, key = { it.id }) { entry ->
                Surface(
                    color =
                        if (entry.isSelf) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainer
                        },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text(
                            entry.sender,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(entry.text, fontFamily = FontFamily.Monospace)
                    }
                }
            }
        }
        if (visible && rows.isNotEmpty() && !list.isScrollInProgress && list.canScrollForward) {
            Button(
                modifier =
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 12.dp)
                        .semantics { liveRegion = LiveRegionMode.Polite }
                        .testTag("bouncer_console_new_output"),
                onClick = {
                    scope.launch {
                        list.scrollToItem(rows.lastIndex)
                        val layout = list.layoutInfo
                        val last = layout.visibleItemsInfo.last()
                        val remaining = last.offset + last.size + layout.afterContentPadding - layout.viewportEndOffset
                        if (remaining > 0) list.scrollBy(remaining.toFloat())
                    }
                },
            ) {
                Text(stringResource(R.string.bouncer_console_new_output))
                val animate = scope.coroutineContext[MotionDurationScale]?.scaleFactor != 0f
                val alpha = remember(animate) { Animatable(if (animate) 0f else 1f) }
                LaunchedEffect(alpha) { if (animate) alpha.animateTo(1f, tween(120)) }
                Icon(
                    Icons.Filled.ArrowDownward,
                    contentDescription = null,
                    modifier = Modifier.padding(start = 4.dp).size(18.dp).graphicsLayer { this.alpha = alpha.value },
                )
            }
        }
    }
}

private fun LazyListState.hasOutputBelow(index: Int): Boolean {
    val last = layoutInfo.visibleItemsInfo.lastOrNull() ?: return false
    return canScrollForward &&
        (index > last.index || (index == last.index && last.offset + last.size > layoutInfo.viewportEndOffset))
}

private fun pendingConsoleOutput(
    previous: List<BouncerTranscriptRow>,
    rows: List<BouncerTranscriptRow>,
    pending: Long?,
    wasParked: Boolean,
): Long? {
    if (!wasParked && pending == null) return null
    val previousMaxId = previous.maxOfOrNull { it.id } ?: return null
    val target =
        rows.lastOrNull { row ->
            row.id == pending || (wasParked && row.id > previousMaxId && row.live && !row.isSelf)
        } ?: return null
    if (target.id == pending) return pending
    val previousIds = previous.mapTo(HashSet()) { it.id }
    return target.id.takeIf { rows.any { it.id in previousIds } }
}

private fun BouncerNetworksUiState.guidedCommandsEnabled(connected: Boolean): Boolean = connected && capabilities.verified && !commandBusy

private val BouncerNetworksUiState.selectableNetworks: List<BouncerNetRow>
    get() = if (listingLoaded && !listingFailed) rows else emptyList()

private fun List<BouncerNetRow>.currentTarget(selected: BouncerNetRow?): BouncerNetRow? =
    selected?.let { target ->
        firstOrNull { it.netId == target.netId && it.name == target.name && it.listingToken === target.listingToken }
    }

@Composable
private fun PanelDirectory(
    tag: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        Modifier
            .fillMaxSize()
            .testTag(tag)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun IrcNetworkPicker(
    networks: List<BouncerNetRow>,
    selected: BouncerNetRow?,
    onSelected: (BouncerNetRow) -> Unit,
    enabled: Boolean = true,
    tag: String = "bouncer_upstream_network",
) {
    var expanded by remember { mutableStateOf(false) }
    val canChoose = enabled && networks.isNotEmpty()
    val open = expanded && canChoose
    LaunchedEffect(canChoose) { if (!canChoose) expanded = false }
    ExposedDropdownMenuBox(expanded = open, onExpandedChange = { expanded = it }) {
        OutlinedTextField(
            colors = readableOutlinedTextFieldColors(),
            value = selected?.name.orEmpty(),
            onValueChange = {},
            label = { Text(stringResource(R.string.bouncer_choose_irc_network)) },
            trailingIcon = { UiDropdownTrailingIcon(open) },
            readOnly = true,
            enabled = canChoose,
            singleLine = true,
            modifier =
                Modifier
                    .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable, enabled = canChoose)
                    .fillMaxWidth()
                    .testTag(tag),
        )
        ExposedDropdownMenu(
            expanded = open,
            onDismissRequest = { expanded = false },
            containerColor = Color.Transparent,
            modifier = Modifier.popupEffectSurface(MaterialTheme.colorScheme.surfaceContainerLow),
        ) {
            networks.forEach { row ->
                val isSelected = row.netId == selected?.netId
                DropdownMenuItem(
                    text = { Text(row.name) },
                    trailingIcon = if (isSelected) ({ Icon(Icons.Filled.Check, contentDescription = null) }) else null,
                    modifier =
                        Modifier.semantics {
                            role = Role.RadioButton
                            this.selected = isSelected
                        },
                    onClick = {
                        expanded = false
                        onSelected(row)
                    },
                )
            }
        }
    }
}

@Composable
private fun PanelTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: Int,
    supportingText: (@Composable () -> Unit)? = null,
) {
    OutlinedTextField(
        colors = readableOutlinedTextFieldColors(),
        value = value,
        onValueChange = { if ('\r' !in it && '\n' !in it) onValueChange(it) },
        label = { Text(stringResource(label)) },
        supportingText = supportingText,
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun FilterField(
    value: String,
    onValueChange: (String) -> Unit,
    label: Int,
) {
    PanelTextField(value, onValueChange, label) { Text(stringResource(R.string.bouncer_channel_filter_help)) }
}

@Composable
private fun PanelCancelButton(onDismiss: () -> Unit) {
    TextButton(colors = readableTextButtonColors(), onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
}

@Composable
private fun ConfirmDialog(
    title: String,
    message: String,
    destructive: Boolean,
    confirmLabel: Int = R.string.action_continue,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = {
            TextButton(colors = readableTextButtonColors(), onClick = onConfirm) {
                Text(
                    stringResource(confirmLabel),
                    color = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                )
            }
        },
        dismissButton = { PanelCancelButton(onDismiss) },
    )
}

private enum class AdminDialog { ADVANCED, CREATE_USER, UPDATE_USER, DELETE_USER, RUN_AS_USER, SERVER_NOTICE, ENABLE_DEBUG }
