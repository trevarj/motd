package io.github.trevarj.motd.ui.settings

import android.text.format.DateFormat
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.trevarj.motd.R
import io.github.trevarj.motd.service.ChannelWatchDuration
import io.github.trevarj.motd.service.DeliveryMode
import io.github.trevarj.motd.service.NotificationMode
import io.github.trevarj.motd.service.NotificationPreview
import io.github.trevarj.motd.ui.components.ChannelNotificationSheet
import io.github.trevarj.motd.ui.components.LocalTimeDialog
import io.github.trevarj.motd.ui.components.label
import io.github.trevarj.motd.ui.components.notificationIcon
import io.github.trevarj.motd.ui.components.summary
import io.github.trevarj.motd.ui.nav.SettingsTarget
import io.github.trevarj.motd.ui.theme.UiIcon
import io.github.trevarj.motd.ui.theme.readableForeground
import io.github.trevarj.motd.ui.theme.uiIcon
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.DecimalStyle
import io.github.trevarj.motd.ui.components.EmojiText as Text

@Composable
fun NotificationSettingsScreen(
    onBack: () -> Unit = {},
    target: SettingsTarget? = null,
    viewModel: NotificationSettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    NotificationSettingsContent(
        state = state,
        onBack = onBack,
        onGlobal = viewModel::setGlobal,
        onPreview = viewModel::setPreview,
        onQuietHours = viewModel::setQuietHoursEnabled,
        onQuietStart = viewModel::setQuietHoursStartMinute,
        onQuietEnd = viewModel::setQuietHoursEndMinute,
        onMuteWhileAway = viewModel::setSuppressAlertsWhileAway,
        onServer = viewModel::setServer,
        onChannel = viewModel::setChannel,
        onStartWatch = { bufferId, duration -> viewModel.startWatch(bufferId, duration.millis) },
        onStopWatch = viewModel::stopWatch,
        onRetry = viewModel::retryLoad,
        onDismissError = viewModel::dismissError,
        target = target,
    )
}

@Composable
fun NotificationSettingsContent(
    state: NotificationSettingsUiState,
    onBack: () -> Unit,
    onGlobal: (NotificationMode) -> Unit,
    onPreview: (NotificationPreview) -> Unit,
    onQuietHours: (Boolean) -> Unit,
    onQuietStart: (Int) -> Unit,
    onQuietEnd: (Int) -> Unit,
    onMuteWhileAway: (Boolean) -> Unit,
    onServer: (Long, NotificationMode?) -> Unit,
    onChannel: (Long, NotificationMode?) -> Unit,
    onStartWatch: (Long, ChannelWatchDuration) -> Unit,
    onStopWatch: (Long) -> Unit,
    onRetry: () -> Unit,
    onDismissError: () -> Unit,
    target: SettingsTarget? = null,
) {
    var expandedNetwork by rememberSaveable { mutableStateOf<Long?>(null) }
    var globalPicker by remember { mutableStateOf(false) }
    var previewPicker by rememberSaveable { mutableStateOf(false) }
    var editingStart by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var serverPicker by remember { mutableStateOf<Long?>(null) }
    var channelPicker by remember { mutableStateOf<Long?>(null) }
    val available = !state.loading && !state.unavailable
    val listState = rememberLazyListState()
    val policyItems =
        remember(state.loading, state.unavailable, state.deliveryMode) {
            NotificationPolicyItem.entries.filter {
                when (it) {
                    NotificationPolicyItem.LOADING -> state.loading
                    NotificationPolicyItem.UNAVAILABLE -> state.unavailable
                    NotificationPolicyItem.PUSH_DISCLOSURE -> state.deliveryMode == DeliveryMode.UNIFIED_PUSH
                    else -> true
                }
            }
        }
    val targetIndex = if (available && target != null) policyItems.indexOfFirst { it.target == target } else -1
    var targetScrolled by rememberSaveable(target) { mutableStateOf(false) }
    LaunchedEffect(target, targetIndex) {
        if (targetIndex >= 0 && !targetScrolled) {
            listState.scrollToItem(targetIndex)
            targetScrolled = true
        }
    }
    val requestedTarget = if (available && targetScrolled) target?.name else null
    val snackbarHostState = remember { SnackbarHostState() }
    val saveFailure = stringResource(R.string.notification_settings_save_failed)
    LaunchedEffect(state.saveError, saveFailure) {
        if (state.saveError) {
            snackbarHostState.showSnackbar(saveFailure, withDismissAction = true, duration = SnackbarDuration.Long)
            onDismissError()
        }
    }
    SettingsScaffold(
        title = stringResource(R.string.settings_notifications),
        onBack = onBack,
        modifier = Modifier.testTag("screen_notification_settings"),
        snackbarHostState = snackbarHostState,
        scroll = false,
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().testTag("notification_settings_list"),
            state = listState,
        ) {
            items(policyItems, key = { it.name }) { item ->
                val modifier = Modifier.padding(bottom = 8.dp)
                when (item) {
                    NotificationPolicyItem.LOADING -> {
                        CircularProgressIndicator(modifier.testTag("notification_settings_loading"))
                    }

                    NotificationPolicyItem.UNAVAILABLE -> {
                        Box(modifier) {
                            PersistentStatusNotice(
                                text = stringResource(R.string.notification_settings_unavailable),
                                error = true,
                                actionLabel = stringResource(R.string.notification_settings_retry),
                                onAction = onRetry,
                            )
                        }
                    }

                    NotificationPolicyItem.GLOBAL -> {
                        GlobalNotificationsCard(
                            state = state,
                            enabled = available,
                            requestedTarget = requestedTarget,
                            onPreview = { previewPicker = true },
                            onGlobal = { globalPicker = true },
                            modifier = modifier,
                        )
                    }

                    NotificationPolicyItem.QUIET -> {
                        QuietHoursCard(
                            state = state,
                            enabled = available,
                            requestedTarget = requestedTarget,
                            onQuietHours = onQuietHours,
                            onEditTime = { editingStart = it },
                            modifier = modifier,
                        )
                    }

                    NotificationPolicyItem.AWAY -> {
                        SettingsGroup(modifier = modifier, title = stringResource(R.string.settings_presence_kind_away)) {
                            SettingsTarget(requestedTarget, SettingsTarget.NOTIFICATION_MUTE_WHILE_AWAY.name) { targetModifier ->
                                Box(targetModifier) {
                                    SwitchRow(
                                        title = stringResource(R.string.notification_mute_while_away),
                                        subtitle = stringResource(R.string.notification_mute_while_away_summary),
                                        checked = state.suppressAlertsWhileAway,
                                        onCheckedChange = onMuteWhileAway,
                                        enabled = available,
                                        icon = uiIcon(Icons.Outlined.NotificationsOff),
                                        modifier = Modifier.testTag("notification_mute_while_away"),
                                    )
                                }
                            }
                        }
                    }

                    NotificationPolicyItem.PUSH_DISCLOSURE -> {
                        Box(modifier) {
                            PersistentStatusNotice(text = stringResource(R.string.notification_unified_push_disclosure))
                        }
                    }
                }
            }
            notificationNetworkDirectory(
                networks = state.networks,
                expandedNetwork = expandedNetwork,
                global = state.global,
                enabled = available,
                onExpand = { expandedNetwork = if (expandedNetwork == it) null else it },
                onServer = { serverPicker = it },
                onChannel = { channelPicker = it },
            )
        }
    }
    if (available && state.quietHoursEnabled) {
        editingStart?.let { start ->
            LocalTimeDialog(
                initial = (if (start) state.quietHoursStartMinute else state.quietHoursEndMinute).asLocalTime(),
                tagPrefix = "notification_time",
                onDismiss = { editingStart = null },
                onConfirm = { hour, minute ->
                    if (start) onQuietStart(hour * 60 + minute) else onQuietEnd(hour * 60 + minute)
                    editingStart = null
                },
            )
        }
    }
    if (available && previewPicker) {
        SingleChoiceSheet(
            title = stringResource(R.string.notification_preview_title),
            selected = state.preview,
            options = NotificationPreview.entries.map { ChoiceOption(it, it.label(), tag = "notification_preview_${it.name.lowercase()}") },
            onSelect = onPreview,
            onDismiss = { previewPicker = false },
            tag = "notification_preview_sheet",
            footer = { PersistentStatusNotice(text = stringResource(R.string.notification_preview_system_privacy)) },
        )
    }
    if (available && globalPicker) {
        SingleChoiceSheet(
            title = stringResource(R.string.notification_global_default),
            selected = state.global,
            options = NotificationMode.entries.map { ChoiceOption(it, it.label(), tag = "notification_mode_${it.name.lowercase()}") },
            onSelect = onGlobal,
            onDismiss = { globalPicker = false },
            tag = "notification_global_sheet",
        )
    }
    val selectedServer = serverPicker?.let { networkId -> state.networks.firstOrNull { it.networkId == networkId } }
    if (available && selectedServer != null) {
        SingleChoiceSheet<NotificationMode?>(
            title = stringResource(R.string.notification_server_default),
            selected = selectedServer.serverOverride,
            options =
                listOf(ChoiceOption<NotificationMode?>(null, stringResource(R.string.notification_use_global, state.global.label()), tag = "notification_mode_inherit")) +
                    NotificationMode.entries.map { ChoiceOption<NotificationMode?>(it, it.label(), tag = "notification_mode_${it.name.lowercase()}") },
            onSelect = { onServer(selectedServer.networkId, it) },
            onDismiss = { serverPicker = null },
            tag = "notification_server_sheet",
        )
    }
    val selectedChannel =
        channelPicker?.let { bufferId ->
            state.networks.firstNotNullOfOrNull { network -> network.channels.firstOrNull { it.bufferId == bufferId } }
        }
    if (selectedChannel != null) {
        ChannelNotificationSheet(
            presentation = selectedChannel.notification,
            onMode = { onChannel(selectedChannel.bufferId, it) },
            onStart = { onStartWatch(selectedChannel.bufferId, it) },
            onStop = { onStopWatch(selectedChannel.bufferId) },
            onDismiss = { channelPicker = null },
            tagPrefix = "notification",
        )
    }
}

private enum class NotificationPolicyItem(
    val target: SettingsTarget? = null,
) {
    LOADING,
    UNAVAILABLE,
    GLOBAL(SettingsTarget.NOTIFICATIONS),
    QUIET(SettingsTarget.NOTIFICATION_QUIET_HOURS),
    AWAY(SettingsTarget.NOTIFICATION_MUTE_WHILE_AWAY),
    PUSH_DISCLOSURE,
}

@Composable
private fun GlobalNotificationsCard(
    state: NotificationSettingsUiState,
    enabled: Boolean,
    requestedTarget: String?,
    onPreview: () -> Unit,
    onGlobal: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SettingsGroup(modifier = modifier) {
        SettingsNavigationRow(
            title = stringResource(R.string.notification_preview_title),
            icon = uiIcon(Icons.Outlined.Visibility),
            summary = state.preview.label(),
            enabled = enabled,
            modifier = Modifier.testTag("notification_preview"),
            onClick = onPreview,
        )
        SettingsDivider(afterLeadingIcon = true)
        SettingsTarget(requestedTarget, SettingsTarget.NOTIFICATIONS.name) { targetModifier ->
            Box(targetModifier) {
                SettingsNavigationRow(
                    title = stringResource(R.string.notification_global_default),
                    icon = uiIcon(if (enabled && state.global == NotificationMode.OFF) Icons.Outlined.NotificationsOff else Icons.Outlined.Notifications),
                    summary =
                        when {
                            state.loading -> stringResource(R.string.notification_settings_loading)
                            state.unavailable -> stringResource(R.string.notification_settings_unavailable_short)
                            else -> state.global.label()
                        },
                    enabled = enabled,
                    modifier = Modifier.testTag("notification_global"),
                    onClick = onGlobal,
                )
            }
        }
    }
}

@Composable
private fun QuietHoursCard(
    state: NotificationSettingsUiState,
    enabled: Boolean,
    requestedTarget: String?,
    onQuietHours: (Boolean) -> Unit,
    onEditTime: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val locale = LocalConfiguration.current.locales[0]
    val is24Hour = DateFormat.is24HourFormat(LocalContext.current)
    val formatter =
        remember(locale, is24Hour) {
            DateTimeFormatter
                .ofPattern(DateFormat.getBestDateTimePattern(locale, if (is24Hour) "Hm" else "hm"), locale)
                .withDecimalStyle(DecimalStyle.of(locale))
        }
    SettingsGroup(modifier = modifier, title = stringResource(R.string.notification_quiet_group)) {
        SettingsTarget(requestedTarget, SettingsTarget.NOTIFICATION_QUIET_HOURS.name) { targetModifier ->
            Box(targetModifier) {
                SwitchRow(
                    title = stringResource(R.string.notification_quiet_hours),
                    subtitle = stringResource(R.string.notification_quiet_hours_summary),
                    checked = state.quietHoursEnabled,
                    onCheckedChange = onQuietHours,
                    enabled = enabled,
                    icon = uiIcon(Icons.Filled.Schedule),
                    modifier = Modifier.testTag("notification_quiet_hours"),
                )
            }
        }
        SettingsDivider()
        SettingsNavigationRow(
            title = stringResource(R.string.notification_quiet_start),
            summary = formatter.format(state.quietHoursStartMinute.asLocalTime()),
            enabled = enabled && state.quietHoursEnabled,
            modifier = Modifier.testTag("notification_quiet_start"),
            onClick = { onEditTime(true) },
        )
        SettingsNavigationRow(
            title = stringResource(R.string.notification_quiet_end),
            summary = formatter.format(state.quietHoursEndMinute.asLocalTime()),
            enabled = enabled && state.quietHoursEnabled,
            modifier = Modifier.testTag("notification_quiet_end"),
            onClick = { onEditTime(false) },
        )
    }
}

private fun LazyListScope.notificationNetworkDirectory(
    networks: List<NetworkNotificationUi>,
    expandedNetwork: Long?,
    global: NotificationMode,
    enabled: Boolean,
    onExpand: (Long) -> Unit,
    onServer: (Long) -> Unit,
    onChannel: (Long) -> Unit,
) {
    if (networks.isEmpty()) return
    item(key = "network_directory") {
        SectionHeader(stringResource(R.string.settings_networks))
    }
    // Adjacent surfaces form one card without composing all of an expanded network's channels in one item.
    networks.forEachIndexed { index, network ->
        val expanded = expandedNetwork == network.networkId
        val lastNetwork = index == networks.lastIndex
        item(key = "server_${network.networkId}") {
            NotificationDirectoryRow(
                first = index == 0,
                last = lastNetwork && !expanded,
                showDivider = !lastNetwork && !expanded,
            ) {
                NetworkExpansionRow(network, expanded, enabled, onClick = { onExpand(network.networkId) })
            }
        }
        if (expanded) {
            item(key = "server_default_${network.networkId}") {
                NotificationDirectoryRow {
                    SettingsNavigationRow(
                        title = stringResource(R.string.notification_server_default),
                        icon =
                            uiIcon(
                                if (enabled && network.effectiveMode == NotificationMode.OFF) {
                                    Icons.Outlined.NotificationsOff
                                } else {
                                    Icons.Outlined.Notifications
                                },
                            ),
                        summary = network.serverOverride?.label() ?: stringResource(R.string.notification_use_global, global.label()),
                        enabled = enabled,
                        modifier = Modifier.padding(start = 16.dp).testTag("notification_server_default_${network.networkId}"),
                        onClick = { onServer(network.networkId) },
                    )
                }
            }
            if (network.channels.isEmpty()) {
                item(key = "empty_${network.networkId}") {
                    NotificationDirectoryRow(last = lastNetwork, showDivider = !lastNetwork) {
                        Text(
                            stringResource(R.string.notification_no_channels),
                            modifier = Modifier.padding(horizontal = 32.dp, vertical = 12.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            itemsIndexed(network.channels, key = { _, channel -> "channel_${channel.bufferId}" }) { channelIndex, channel ->
                val lastChannel = channelIndex == network.channels.lastIndex
                NotificationDirectoryRow(last = lastNetwork && lastChannel, showDivider = !lastNetwork && lastChannel) {
                    SettingsNavigationRow(
                        title = channel.name,
                        icon = uiIcon(channel.notification.notificationIcon()),
                        summary = channel.notification.summary(),
                        enabled = enabled,
                        modifier = Modifier.padding(start = 32.dp).testTag("notification_channel_${channel.bufferId}"),
                        onClick = { onChannel(channel.bufferId) },
                    )
                }
            }
        }
    }
}

@Composable
private fun NotificationDirectoryRow(
    first: Boolean = false,
    last: Boolean = false,
    showDivider: Boolean = false,
    content: @Composable () -> Unit,
) {
    val shape = MaterialTheme.shapes.medium
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape =
            when {
                first && last -> shape
                first -> remember(shape) { shape.copy(bottomStart = CornerSize(0.dp), bottomEnd = CornerSize(0.dp)) }
                last -> remember(shape) { shape.copy(topStart = CornerSize(0.dp), topEnd = CornerSize(0.dp)) }
                else -> RectangleShape
            },
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column {
            content()
            if (showDivider) SettingsDivider(afterLeadingIcon = true)
        }
    }
}

@Composable
private fun NetworkExpansionRow(
    network: NetworkNotificationUi,
    expanded: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val expansion = stringResource(if (expanded) R.string.system_event_expanded else R.string.system_event_collapsed)
    val colors = ListItemDefaults.colors(containerColor = Color.Transparent)
    val scheme = MaterialTheme.colorScheme
    ListItem(
        headlineContent = { Text(network.name, fontWeight = FontWeight.Medium) },
        supportingContent = {
            Text(
                stringResource(
                    R.string.notification_server_summary,
                    network.effectiveMode.label(),
                    pluralStringResource(R.plurals.notification_channel_overrides, network.channelOverrideCount, network.channelOverrideCount),
                    pluralStringResource(R.plurals.notification_active_watches, network.activeWatchCount, network.activeWatchCount),
                ),
                style = MaterialTheme.typography.bodySmall,
            )
        },
        leadingContent = {
            UiIcon(
                if (enabled && network.activeWatchCount > 0) Icons.Outlined.NotificationsActive else Icons.Outlined.Dns,
                contentDescription = null,
                tint = if (enabled) scheme.readableForeground(scheme.primary, minimumContrast = 3.0) else colors.disabledLeadingIconColor,
            )
        },
        trailingContent = { UiIcon(if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, contentDescription = null) },
        colors =
            if (enabled) {
                colors
            } else {
                colors.copy(headlineColor = colors.disabledHeadlineColor, trailingIconColor = colors.disabledTrailingIconColor)
            },
        modifier =
            Modifier
                .testTag("notification_server_${network.networkId}")
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                .semantics { stateDescription = expansion },
    )
}

private fun Int.asLocalTime(): LocalTime = LocalTime.of(this / 60, this % 60)

@Composable
private fun NotificationPreview.label(): String =
    stringResource(
        when (this) {
            NotificationPreview.FULL -> R.string.notification_preview_full
            NotificationPreview.IDENTITY -> R.string.notification_preview_identity
            NotificationPreview.GENERIC -> R.string.notification_preview_generic
        },
    )
