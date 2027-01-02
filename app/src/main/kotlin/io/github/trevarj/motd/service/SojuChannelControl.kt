package io.github.trevarj.motd.service

import io.github.trevarj.motd.bouncer.BouncerServClient
import io.github.trevarj.motd.bouncer.BouncerServCommands
import io.github.trevarj.motd.bouncer.BouncerServResult
import io.github.trevarj.motd.bouncer.ChannelCommandFields
import io.github.trevarj.motd.bouncer.parseAvailableCommandPaths
import io.github.trevarj.motd.data.db.NetworkEntity
import io.github.trevarj.motd.data.db.NetworkRole
import io.github.trevarj.motd.irc.client.IrcClient
import io.github.trevarj.motd.irc.event.IrcClientState

/** A saved bouncer role alone doesn't prove which server or upstream is on this socket. */
internal fun ConnectionManager.sojuChannelClient(row: NetworkEntity?): IrcClient? {
    if (row?.role != NetworkRole.BOUNCER_CHILD || row.hiddenLocally) return null
    val id = row.bouncerNetId?.takeUnless { it.isBlank() || it == "*" } ?: return null
    val child = clientFor(row.id) ?: return null
    val ready = child.state.value as? IrcClientState.Ready ?: return null
    if (child.serviceIdentity.value?.version != "soju" || ready.isupport["BOUNCER_NETID"] != id) return null
    val root = row.parentId?.let(::clientFor) ?: return null
    val rootReady = root.state.value as? IrcClientState.Ready ?: return null
    if ("BOUNCER_NETID" in rootReady.isupport || root.serviceIdentity.value?.version != "soju") return null
    val name = root.bouncerNetworks.value[id]?.get("name") ?: return null
    if (name.isBlank() || name.any(Char::isISOControl)) return null
    return child
}

// On the root soju splits channel/network at the FIRST slash. Never let a channel select a different network.
internal fun IrcClient.canAddressSojuChannel(channel: String): Boolean =
    channel.length > 1 && isupport.isChannel(channel) &&
        channel.none {
            it == '/' || it == ',' || it.isWhitespace() || it.isISOControl()
        }

/** Update only an existing saved channel. In particular Attach must not JOIN a channel that was actually left. */
internal suspend fun ConnectionManager.updateSojuChannel(
    service: BouncerServClient,
    row: NetworkEntity,
    root: NetworkEntity,
    channel: String,
    detached: Boolean,
): Boolean {
    if (root.role != NetworkRole.BOUNCER_ROOT || root.id != row.parentId) return false
    val child = sojuChannelClient(row) ?: return false
    if (!child.canAddressSojuChannel(channel)) return false
    val bouncer = clientFor(root.id) ?: return false
    val session = bouncer.serviceIdentity.value
    val network = bouncer.bouncerNetworks.value[row.bouncerNetId]?.get("name") ?: return false
    val rootRoute = networkFingerprint(root)
    val childRoute = networkFingerprint(row, root)

    fun current(): Boolean =
        readyClientForRoute(root.id, rootRoute) === bouncer && readyClientForRoute(row.id, childRoute) === child &&
            sojuChannelClient(row) === child && bouncer.serviceIdentity.value === session &&
            bouncer.bouncerNetworks.value[row.bouncerNetId]?.get("name") == network

    val command = BouncerServCommands.channelUpdate(channel, network, ChannelCommandFields(detached = detached))
    val help = service.execute(root.id, BouncerServCommands.help("channel"), ::current) as? BouncerServResult.Success ?: return false
    if ("channel update" !in parseAvailableCommandPaths(help.replies, "channel")) return false
    val result = service.execute(root.id, command, ::current) as? BouncerServResult.Success ?: return false
    // Only the reflected self-PART/JOIN changes membership. Never synthesize a detached flag or archive a room.
    return current() && result.replies.none { it.startsWith("error:", ignoreCase = true) }
}
