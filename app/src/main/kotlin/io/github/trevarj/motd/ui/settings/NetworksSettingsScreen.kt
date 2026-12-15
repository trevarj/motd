package io.github.trevarj.motd.ui.settings

import android.text.BidiFormatter
import android.text.TextDirectionHeuristics
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Lan
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.trevarj.motd.R
import io.github.trevarj.motd.data.db.NetworkEntity
import io.github.trevarj.motd.data.db.NetworkRole
import io.github.trevarj.motd.irc.event.IrcClientState
import io.github.trevarj.motd.ui.nav.SettingsTarget
import io.github.trevarj.motd.ui.theme.MotdTheme
import io.github.trevarj.motd.ui.theme.readableForeground
import java.net.URI
import java.net.URISyntaxException
import io.github.trevarj.motd.ui.components.EmojiText as Text
import io.github.trevarj.motd.ui.theme.UiIcon as Icon

/** Directory of saved network connections and bouncer accounts. */
@Composable
fun NetworksSettingsScreen(
    onBack: () -> Unit = {},
    onOpenNetwork: (Long) -> Unit = {},
    onOpenAddNetwork: () -> Unit = {},
    onScanInvite: () -> Unit = {},
    onOpenSojuNetworks: (Long) -> Unit,
    target: SettingsTarget? = null,
    viewModel: NetworksSettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    NetworksSettingsContent(
        networks = state.networks,
        zncNetworkIds = state.zncNetworkIds,
        connectionStates = state.connectionStates,
        target = target,
        onBack = onBack,
        onOpenNetwork = onOpenNetwork,
        onOpenAddNetwork = onOpenAddNetwork,
        onScanInvite = onScanInvite,
        onOpenSojuNetworks = onOpenSojuNetworks,
    )
}

@Composable
fun NetworksSettingsContent(
    networks: List<NetworkEntity>,
    zncNetworkIds: Set<Long> = emptySet(),
    connectionStates: Map<Long, IrcClientState> = emptyMap(),
    target: SettingsTarget? = null,
    onBack: () -> Unit,
    onOpenNetwork: (Long) -> Unit,
    onOpenAddNetwork: () -> Unit,
    onScanInvite: () -> Unit = {},
    onOpenSojuNetworks: (Long) -> Unit,
) {
    val addLabel = stringResource(R.string.add_network_title)
    val scanLabel = stringResource(R.string.invite_scan_title)
    val organized = remember(networks, zncNetworkIds) { organizeNetworks(networks, zncNetworkIds) }
    SettingsScaffold(
        title = stringResource(R.string.settings_networks),
        onBack = onBack,
        topActions = {
            if (networks.isNotEmpty()) {
                SettingsTarget(target?.name, SettingsTarget.NETWORKS.name) { targetModifier ->
                    Box(targetModifier) {
                        IconButton(onClick = onOpenAddNetwork, modifier = Modifier.testTag("settings_add_network")) {
                            Icon(Icons.Filled.Add, contentDescription = addLabel)
                        }
                    }
                }
                IconButton(onClick = onScanInvite, modifier = Modifier.testTag("settings_scan_invite")) {
                    Icon(Icons.Filled.QrCodeScanner, contentDescription = scanLabel)
                }
            }
        },
    ) {
        if (networks.isEmpty()) {
            SettingsGroup {
                ListItem(
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    headlineContent = { Text(stringResource(R.string.settings_networks_empty_title)) },
                    supportingContent = { Text(stringResource(R.string.settings_networks_empty_message)) },
                    modifier = Modifier.testTag("settings_networks_empty"),
                )
            }
            SettingsTarget(target?.name, SettingsTarget.NETWORKS.name) { targetModifier ->
                Box(targetModifier) {
                    FilledTonalButton(
                        onClick = onOpenAddNetwork,
                        modifier = Modifier.fillMaxWidth().testTag("settings_add_network"),
                    ) {
                        Text(addLabel)
                    }
                }
            }
            FilledTonalButton(onClick = onScanInvite, modifier = Modifier.fillMaxWidth().testTag("settings_scan_invite")) {
                Text(scanLabel)
            }
        }
        organized.bouncerRoots.forEachIndexed { index, root ->
            key(root.id) {
                SettingsGroup(title = if (index == 0) stringResource(R.string.settings_bouncers_section) else null) {
                    val soju = root.role == NetworkRole.BOUNCER_ROOT
                    NetworkRow(root, connectionStates[root.id], onOpenNetwork, znc = !soju)
                    if (soju) {
                        SojuFamilyRows(
                            root,
                            organized.childrenByRoot[root.id].orEmpty(),
                            connectionStates,
                            onOpenNetwork,
                            onOpenSojuNetworks,
                        )
                    }
                }
            }
        }
        if (organized.direct.isNotEmpty()) {
            SettingsGroup(title = stringResource(R.string.settings_direct_networks_section)) {
                organized.direct.forEachIndexed { index, network ->
                    if (index > 0) SettingsDivider()
                    NetworkRow(network, connectionStates[network.id], onOpenNetwork)
                }
            }
        }
        if (organized.orphanChildren.isNotEmpty()) {
            SettingsGroup(title = stringResource(R.string.settings_managed_networks_section)) {
                organized.orphanChildren.forEachIndexed { index, network ->
                    if (index > 0) SettingsDivider()
                    NetworkRow(network, connectionStates[network.id], onOpenNetwork)
                }
            }
        }
    }
}

@Composable
private fun SojuFamilyRows(
    root: NetworkEntity,
    children: List<NetworkEntity>,
    connectionStates: Map<Long, IrcClientState>,
    onOpenNetwork: (Long) -> Unit,
    onOpenSojuNetworks: (Long) -> Unit,
) {
    val attention = children.count { connectionStates[it.id] is IrcClientState.Failed }
    // A user choice wins over subsequent transport changes and survives recreation.
    var expansionOverride by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val expanded = children.isNotEmpty() && (expansionOverride ?: (attention > 0))
    val count = pluralStringResource(R.plurals.settings_networks_saved_count, children.size, children.size)
    val actionLabel =
        stringResource(
            if (expanded) R.string.settings_networks_hide_saved else R.string.settings_networks_show_saved,
            directoryName(root),
        )
    val expansionState =
        stringResource(if (expanded) R.string.onboarding_disclosure_expanded else R.string.onboarding_disclosure_collapsed)

    SettingsDivider()
    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = {
            val colors = MaterialTheme.colorScheme
            Icon(
                Icons.Outlined.Lan,
                contentDescription = null,
                tint = colors.readableForeground(colors.primary, colors.surfaceContainerLow, minimumContrast = 3.0),
            )
        },
        headlineContent = { Text(count) },
        supportingContent =
            if (attention > 0) {
                {
                    val colors = MaterialTheme.colorScheme
                    Text(
                        pluralStringResource(R.plurals.settings_networks_attention_count, attention, attention),
                        color = colors.readableForeground(colors.error, colors.surfaceContainerLow),
                    )
                }
            } else {
                null
            },
        trailingContent =
            if (children.isNotEmpty()) {
                { Icon(if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, contentDescription = null) }
            } else {
                null
            },
        modifier =
            Modifier
                .testTag("settings_network_disclosure_${root.id}")
                .then(
                    if (children.isEmpty()) {
                        Modifier
                    } else {
                        Modifier
                            .clickable(role = Role.Button, onClickLabel = actionLabel) { expansionOverride = !expanded }
                            .semantics { stateDescription = expansionState }
                    },
                ),
    )
    SettingsDivider()
    SettingsNavigationRow(
        title = stringResource(R.string.settings_networks_manage_soju),
        icon = Icons.Outlined.Tune,
        modifier = Modifier.testTag("settings_network_manage_soju_${root.id}"),
        onClick = { onOpenSojuNetworks(root.id) },
    )
    if (expanded) {
        children.forEach { child ->
            SettingsDivider()
            NetworkRow(
                child,
                connectionStates[child.id],
                onOpenNetwork,
                modifier = Modifier.padding(start = 20.dp),
                parentHost = root.host,
            )
        }
    }
}

@Composable
private fun NetworkRow(
    network: NetworkEntity,
    connectionState: IrcClientState?,
    onOpenNetwork: (Long) -> Unit,
    modifier: Modifier = Modifier,
    znc: Boolean = false,
    parentHost: String? = null,
) {
    val managed = network.role == NetworkRole.BOUNCER_CHILD
    val soju = network.role == NetworkRole.BOUNCER_ROOT
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val endpoint =
        remember(network.role, network.host, network.port, network.wsUrl, parentHost, rtl) {
            directoryEndpoint(network, parentHost)?.let {
                BidiFormatter.getInstance(rtl).unicodeWrap(it, TextDirectionHeuristics.LTR)
            }
        }
    val context =
        when {
            soju && endpoint != null -> stringResource(R.string.settings_network_soju_suffix, endpoint)
            znc && endpoint != null -> stringResource(R.string.settings_network_znc_suffix, endpoint)
            soju -> stringResource(R.string.bouncer_kind_soju)
            znc -> stringResource(R.string.bouncer_kind_znc)
            else -> endpoint
        }
    val status = networkConnectionLabel(connectionState)
    SettingsNavigationRow(
        title = directoryName(network),
        icon =
            when {
                managed -> Icons.Outlined.Lan
                soju || znc -> Icons.Outlined.Dns
                else -> Icons.Outlined.Language
            },
        summary = if (context == null) status else stringResource(R.string.settings_network_supporting_status, context, status),
        value =
            if (managed) {
                stringResource(if (network.hiddenLocally) R.string.settings_networks_hidden else R.string.bouncer_show_in_motd)
            } else {
                null
            },
        modifier = modifier.testTag("settings_network_row_${network.id}"),
        onClick = { onOpenNetwork(network.id) },
    )
}

@Composable
private fun directoryName(network: NetworkEntity): String {
    val name = network.name.trim()
    // A bouncer can use its advertised endpoint as the default display name.
    return when {
        "://" in name || ("@" in name && name == network.host.trim()) -> {
            directoryAuthority(name) ?: stringResource(R.string.settings_networks)
        }

        name.isNotEmpty() -> {
            name
        }

        else -> {
            directoryEndpoint(network, parentHost = null) ?: stringResource(R.string.settings_networks)
        }
    }
}

private fun directoryEndpoint(
    network: NetworkEntity,
    parentHost: String?,
): String? =
    when {
        network.role == NetworkRole.BOUNCER_CHILD -> {
            // Soju mirrors can inherit the account host and port; neither describes the upstream.
            network.host.takeUnless { it.equals(parentHost, ignoreCase = true) }?.let(::directoryAuthority)
        }

        network.wsUrl != null -> {
            directoryAuthority(network.wsUrl)
        }

        else -> {
            directoryAuthority(network.host, network.port)
        }
    }

private fun directoryAuthority(
    raw: String,
    defaultPort: Int? = null,
): String? {
    val value = raw.trim()
    val uri =
        try {
            when {
                "://" in value -> URI(value)
                value.count { it == ':' } > 1 && '[' !in value && '@' !in value -> URI("irc://[$value]")
                else -> URI("irc://$value")
            }
        } catch (_: URISyntaxException) {
            return null
        }
    val host = uri.host ?: return null
    val port = uri.port.takeIf { it in 1..65535 } ?: defaultPort
    return if (port == null) host else "$host:$port"
}

@Composable
private fun networkConnectionLabel(state: IrcClientState?): String =
    stringResource(
        when (state) {
            is IrcClientState.Ready -> R.string.network_settings_status_connected
            IrcClientState.Connecting, IrcClientState.Registering -> R.string.network_settings_status_connecting
            is IrcClientState.Failed -> R.string.network_settings_status_attention
            IrcClientState.Disconnected, null -> R.string.network_settings_status_disconnected
        },
    )

internal data class OrganizedNetworks(
    val bouncerRoots: List<NetworkEntity>,
    val direct: List<NetworkEntity>,
    val childrenByRoot: Map<Long, List<NetworkEntity>>,
    val orphanChildren: List<NetworkEntity>,
)

internal fun organizeNetworks(
    networks: List<NetworkEntity>,
    zncNetworkIds: Set<Long> = emptySet(),
): OrganizedNetworks {
    val byName = compareBy<NetworkEntity> { it.name.lowercase() }
    val sojuRoots = networks.filter { it.role == NetworkRole.BOUNCER_ROOT }
    val roots =
        (sojuRoots + networks.filter { it.role == NetworkRole.DIRECT && it.id in zncNetworkIds })
            .sortedWith(byName)
    val rootIds = sojuRoots.mapTo(mutableSetOf()) { it.id }
    val children = networks.filter { it.role == NetworkRole.BOUNCER_CHILD }
    return OrganizedNetworks(
        bouncerRoots = roots,
        direct = networks.filter { it.role == NetworkRole.DIRECT && it.id !in zncNetworkIds }.sortedWith(byName),
        childrenByRoot =
            children
                .filter { it.parentId in rootIds }
                .groupBy { it.parentId!! }
                .mapValues { (_, rows) -> rows.sortedWith(byName) },
        orphanChildren = children.filter { it.parentId !in rootIds }.sortedWith(byName),
    )
}

@Preview
@Composable
private fun NetworksSettingsPreview() {
    MotdTheme {
        NetworksSettingsContent(
            networks =
                listOf(
                    NetworkEntity(
                        id = 1,
                        name = "Libera",
                        role = NetworkRole.DIRECT,
                        host = "irc.libera.chat",
                        port = 6697,
                        nick = "me",
                        username = "me",
                        realname = "Me",
                    ),
                ),
            onBack = {},
            onOpenNetwork = {},
            onOpenAddNetwork = {},
            onOpenSojuNetworks = {},
        )
    }
}
