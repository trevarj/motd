package io.github.trevarj.motd.moderation

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.annotation.StringRes
import androidx.core.net.toUri
import io.github.trevarj.motd.R
import io.github.trevarj.motd.data.db.BufferEntity
import io.github.trevarj.motd.data.db.BufferType
import io.github.trevarj.motd.data.db.MessageEntity
import io.github.trevarj.motd.data.db.MessageKind
import io.github.trevarj.motd.data.db.MotdDatabase
import io.github.trevarj.motd.data.db.NetworkEntity
import io.github.trevarj.motd.data.db.NetworkRole
import io.github.trevarj.motd.data.db.identityRules
import io.github.trevarj.motd.data.db.ircTarget
import io.github.trevarj.motd.data.repo.NetworkIgnoreRepositoryImpl
import io.github.trevarj.motd.data.repo.UserBlockTarget
import io.github.trevarj.motd.data.repo.confirmedBlockAccount
import io.github.trevarj.motd.data.repo.isExactIgnoreNick
import io.github.trevarj.motd.irc.event.IrcClientState
import io.github.trevarj.motd.irc.proto.IrcIdentityRules
import io.github.trevarj.motd.service.ConnectionManager
import io.github.trevarj.motd.service.networkFingerprint
import org.json.JSONArray
import java.io.FileNotFoundException
import java.time.Instant
import java.util.Locale

internal data class ReportSubject(
    val room: BufferEntity,
    val nick: String,
    val message: ReportMessage? = null,
)

internal data class ReportMessage(
    val time: Long,
    val id: String?,
    val excerpt: String,
)

internal fun MessageEntity.canReportMessage(room: BufferEntity): Boolean =
    bufferId == room.id && !isSelf && room.type in setOf(BufferType.CHANNEL, BufferType.QUERY) &&
        kind in setOf(MessageKind.PRIVMSG, MessageKind.NOTICE, MessageKind.ACTION)

internal enum class ReportReason(
    @param:StringRes val label: Int,
) {
    HARASSMENT(R.string.moderation_reason_harassment),
    HATE(R.string.moderation_reason_hate),
    THREAT(R.string.moderation_reason_threat),
    SEXUAL(R.string.moderation_reason_sexual),
    SPAM(R.string.moderation_reason_spam_or_scams),
    CHANNEL_STAFF(R.string.moderation_reason_channel_staff),
    NETWORK_WIDE(R.string.moderation_reason_network_wide),
    OTHER(R.string.moderation_reason_other),
}

internal data class OperatorRoute(
    val network: String,
    val upstream: HostPort,
    val bouncer: HostPort?,
    val channel: String?,
    val email: String,
    val documentation: String,
)

internal data class HostPort(
    val host: String,
    val port: Int,
)

internal fun operatorRoute(
    routes: List<OperatorRoute>,
    upstream: HostPort,
    bouncer: HostPort?,
    channel: String?,
    rules: IrcIdentityRules,
    reason: ReportReason,
): OperatorRoute? {
    // Channel abuse goes only to an explicitly authorized moderator for that channel. Complaints
    // about moderators and network-wide/DM abuse go only to network staff.
    val scope = channel.takeUnless { reason == ReportReason.CHANNEL_STAFF || reason == ReportReason.NETWORK_WIDE }
    return routes.singleOrNull { route ->
        route.upstream == upstream && route.bouncer == bouncer && route.channel?.let(rules::normalize) == scope?.let(rules::normalize)
    }
}

private val EMAIL_ADDRESS = Regex("[A-Za-z0-9._+%-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")
private val DNS_NAME = Regex("[a-z0-9-]+(?:\\.[a-z0-9-]+)+")

private fun hostPort(
    host: String,
    port: Int,
): HostPort? =
    host
        .lowercase(Locale.ROOT)
        .takeIf(DNS_NAME::matches)
        ?.takeIf { port in 1..65535 }
        ?.let { HostPort(it, port) }

/** Release-owned, packaged configuration only. No IRC reply, display name or imported setting can add a recipient. */
internal fun parseOperatorRoutes(json: String): List<OperatorRoute> {
    val array = JSONArray(json)
    return List(array.length()) { index ->
        val entry = array.getJSONObject(index)
        val upstream = requireNotNull(hostPort(entry.getString("host"), entry.getInt("port")))
        val bouncer = entry.optJSONObject("bouncer")?.let { requireNotNull(hostPort(it.getString("host"), it.getInt("port"))) }
        val email = entry.getString("email").also { require(EMAIL_ADDRESS.matches(it)) }
        val documentation =
            entry.getString("documentation").also {
                val uri = Uri.parse(it)
                require(uri.scheme == "https" && !uri.host.isNullOrBlank() && uri.userInfo == null)
            }
        val channel =
            if (entry.isNull("channel")) {
                null
            } else {
                entry.getString("channel").also {
                    require(it.isNotBlank() && it.none { c -> c.isISOControl() || c.isWhitespace() || c == ',' })
                }
            }
        OperatorRoute(entry.getString("network").also { require(it.isNotBlank() && it.none(Char::isISOControl)) }, upstream, bouncer, channel, email, documentation)
    }
}

private val EVIDENCE_SENSITIVE = Regex("(?i)(?:\\b[\\w+.-]+://\\S+|\\b[A-Z0-9._%+-]+@[A-Z0-9.-]+|\\b(?:[0-9]{1,3}\\.){3}[0-9]{1,3}\\b|\\b[0-9a-f]{0,4}(?::[0-9a-f]{0,4}){2,}\\b)")
private const val MAX_EXCERPT = 500

/** Start with one selected row, remove links/address-like text and never auto-include even that excerpt. */
internal fun initialReportExcerpt(text: String): String =
    EVIDENCE_SENSITIVE
        .replace(text.take(MAX_EXCERPT), "[…]")
        .filterNot { it.isISOControl() && it != '\n' && it != '\t' }

internal fun reportBody(
    subject: ReportSubject,
    route: OperatorRoute,
    reason: String,
    includeExcerpt: Boolean,
    excerpt: String,
): String =
    buildString {
        appendLine("Network: ${route.network}")
        appendLine("Target: ${subject.room.ircTarget.safeMetadata()}")
        appendLine("User: ${subject.nick.safeMetadata()}")
        appendLine("Reason: $reason")
        subject.message?.let { message ->
            appendLine("Time (UTC): ${Instant.ofEpochMilli(message.time)}")
            message.id?.takeIf(String::isNotBlank)?.let { appendLine("Message ID: ${it.safeMetadata()}") }
            if (includeExcerpt && excerpt.isNotBlank()) appendLine("Reviewed excerpt:\n${initialReportExcerpt(excerpt)}")
        }
    }

private fun String.safeMetadata(): String = filterNot(Char::isISOControl).take(200)

internal fun operatorDraft(
    route: OperatorRoute,
    body: String,
): Intent =
    Intent(
        Intent.ACTION_SENDTO,
        "mailto:${Uri.encode(route.email, "@")}?subject=${Uri.encode("IRC moderation report")}&body=${Uri.encode(body)}".toUri(),
    )

internal class ModerationActions(
    private val context: Context,
    private val db: MotdDatabase,
    private val connections: ConnectionManager,
    private val ignores: NetworkIgnoreRepositoryImpl,
) {
    private val routes by lazy {
        try {
            parseOperatorRoutes(
                context.assets
                    .open("moderation-routes.json")
                    .bufferedReader()
                    .use { it.readText() },
            )
        } catch (_: FileNotFoundException) {
            emptyList()
        } catch (_: org.json.JSONException) {
            emptyList()
        } catch (_: IllegalArgumentException) {
            emptyList()
        }
    }

    private fun tlsEndpoint(row: NetworkEntity): HostPort? = if (row.hiddenLocally || !row.tls || row.wsUrl != null) null else hostPort(row.host, row.port)

    suspend fun route(
        subject: ReportSubject,
        reason: ReportReason,
    ): OperatorRoute? {
        if (routes.isEmpty()) return null
        val room = db.bufferDao().rawById(subject.room.id) ?: return null
        if (room.networkId != subject.room.networkId || room.ircTarget != subject.room.ircTarget || room.type != subject.room.type ||
            room.redirectToRoomId != null || room.pendingCloseAt != null || room.type == BufferType.SERVER
        ) {
            return null
        }
        val row = db.networkDao().byId(room.networkId)?.takeUnless { it.hiddenLocally } ?: return null
        val root = row.parentId?.let { db.networkDao().byId(it) }
        val client = connections.readyClientForRoute(row.id, networkFingerprint(row, root)) ?: return null
        val ready = client.state.value as? IrcClientState.Ready ?: return null
        if (!client.isSecureTransport) return null
        val bouncer: HostPort?
        val upstream: HostPort
        when (row.role) {
            NetworkRole.DIRECT -> {
                if (root != null || row.bouncerNetId != null || ready.isupport["BOUNCER_NETID"] != null) return null
                upstream = tlsEndpoint(row) ?: return null
                bouncer = null
            }

            NetworkRole.BOUNCER_CHILD -> {
                if (root?.role != NetworkRole.BOUNCER_ROOT) return null
                bouncer = tlsEndpoint(root) ?: return null
                val upstreamId = row.bouncerNetId?.takeIf { it.isNotBlank() && it != "*" } ?: return null
                if (client.serviceIdentity.value?.version != "soju" || ready.isupport["BOUNCER_NETID"] != upstreamId) return null
                val rootClient = connections.readyClientForRoute(root.id, networkFingerprint(root)) ?: return null
                if (!rootClient.isSecureTransport || rootClient.serviceIdentity.value?.version != "soju") return null
                val attrs = rootClient.bouncerNetworks.value[upstreamId] ?: return null
                if (attrs["state"] != "connected" || attrs["tls"] != "1") return null
                val host = attrs["host"] ?: return null
                val port = attrs["port"]?.let { it.toIntOrNull() ?: return null } ?: 6697
                upstream = hostPort(host, port) ?: return null
            }

            NetworkRole.BOUNCER_ROOT -> {
                return null
            }
        }
        val rules = client.isupport.identityRules
        return operatorRoute(routes, upstream, bouncer, room.ircTarget.takeIf { room.type == BufferType.CHANNEL }, rules, reason)
    }

    suspend fun blockTarget(
        room: BufferEntity,
        nick: String,
        account: String?,
    ): UserBlockTarget? {
        if (room.type == BufferType.SERVER) return null
        val row = db.networkDao().byId(room.networkId)?.takeUnless { it.hiddenLocally || it.role == NetworkRole.BOUNCER_ROOT } ?: return null
        if (row.role == NetworkRole.BOUNCER_CHILD && (row.parentId == null || row.bouncerNetId.isNullOrBlank() || row.bouncerNetId == "*")) return null
        val persisted = db.networkIdentityDao().byNetwork(room.networkId)
        val rules = persisted?.identityRules ?: IrcIdentityRules()
        val self = (connections.clientFor(room.networkId)?.state?.value as? IrcClientState.Ready)?.nick ?: persisted?.selfNick ?: row.nick
        if (!isExactIgnoreNick(nick, rules) || rules.normalize(nick) == rules.normalize(self)) return null
        val scope = db.networkIgnoreDao().blockScope(room.networkId) ?: return null
        return UserBlockTarget(room.networkId, nick, confirmedBlockAccount(account), rules.normalize(nick), scope)
    }

    fun blockRules(networkId: Long) = ignores.observeIgnores(networkId)

    suspend fun setBlocked(
        target: UserBlockTarget,
        blocked: Boolean,
    ): Boolean = ignores.setUserBlocked(target, blocked).isSuccess
}
