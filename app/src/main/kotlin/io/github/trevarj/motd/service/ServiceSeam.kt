package io.github.trevarj.motd.service

import io.github.trevarj.motd.data.db.BufferEntity
import io.github.trevarj.motd.data.db.BufferType
import io.github.trevarj.motd.data.db.ComposerDraftEntity
import io.github.trevarj.motd.data.db.MessageEntity
import io.github.trevarj.motd.data.db.TimelineAnchor
import io.github.trevarj.motd.data.db.TimelineEventId
import io.github.trevarj.motd.irc.client.HistoryAvailability
import io.github.trevarj.motd.irc.client.IrcClient
import io.github.trevarj.motd.irc.event.IrcClientState
import io.github.trevarj.motd.irc.event.IrcEvent
import io.github.trevarj.motd.irc.event.joinRejectionChannel
import io.github.trevarj.motd.irc.ext.SearchRequest
import io.github.trevarj.motd.irc.ext.SearchResultMessage
import io.github.trevarj.motd.irc.proto.IrcIdentityRules
import io.github.trevarj.motd.irc.proto.IrcMessage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class DeliveryMode { PERSISTENT_SOCKET, UNIFIED_PUSH }

data class SingleLineDestination(
    val type: BufferType,
    val target: String,
)

/** Only ordinary editor submits carry this ownership token. Other callers require immediate wire outcomes. */
data class ComposerSubmission(
    val room: BufferEntity,
    val draft: ComposerDraftEntity,
    /** Called with the same-room canonical parent before the outgoing row can reach Paging. */
    val onReplyResolved: ((MessageEntity) -> Unit)? = null,
)

enum class SendRejectionReason {
    POSTING_TERMS_REQUIRED,
    BUFFER_NOT_FOUND,
    INVALID_CONTENT,
    UNSUPPORTED_BUFFER,
    EVENT_NOT_RETRYABLE,
    PERSISTENCE_FAILED,
    NOT_IN_CHANNEL,
    CONNECTION_UNAVAILABLE,
}

enum class ImmediateWireAcceptance {
    ACCEPTED,
    QUEUED,
    DISCONNECTED,
    FAILED,
}

private val acceptedWireOutcome: Deferred<ImmediateWireAcceptance> =
    CompletableDeferred(ImmediateWireAcceptance.ACCEPTED)

sealed interface SendAcceptance {
    data class Accepted(
        val eventIds: List<TimelineEventId>,
        /** Durable acceptance precedes the ordered transport attempt; Room owns delivery state. */
        val wireOutcome: Deferred<ImmediateWireAcceptance> = acceptedWireOutcome,
        val committedRows: List<MessageEntity> = emptyList(),
    ) : SendAcceptance

    data class Rejected(
        val reason: SendRejectionReason,
    ) : SendAcceptance
}

enum class RosterLoadState { NOT_LOADED, LOADING, LOADED, FAILED }

enum class PresenceState { UNKNOWN, ONLINE, OFFLINE }

data class PresenceKey(
    val networkId: Long,
    val normalizedNick: String,
)

/** Ephemeral, target-keyed server rejection for a browser-initiated JOIN. */
enum class ChannelJoinRejectionKind { INVITE_ONLY, BAD_KEY, ACCOUNT_REQUIRED, OTHER }

sealed interface ChannelJoinOutcome {
    data class Rejected(
        val networkId: Long,
        val channel: String,
        val reason: String,
        val code: String,
        val kind: ChannelJoinRejectionKind,
        /** Exact wire label or a conservatively attributed untagged JOIN request. */
        val requestId: String? = null,
    ) : ChannelJoinOutcome
}

/** Extracts target-keyed JOIN failures while keeping other server failures inert. */
internal fun channelJoinOutcome(
    networkId: Long,
    event: IrcEvent,
    identityRules: IrcIdentityRules,
): ChannelJoinOutcome.Rejected? {
    val channel = event.joinRejectionChannel(identityRules) ?: return null
    val (reason, code, requestId) =
        when (event) {
            is IrcEvent.ServerError -> {
                Triple(event.text.ifBlank { event.code }, event.code, event.ctx?.label ?: event.unlabeledJoinRequestId)
            }

            is IrcEvent.StandardReply -> {
                Triple(event.description.ifBlank { event.code }, event.code, event.ctx.label ?: event.unlabeledJoinRequestId)
            }

            else -> {
                return null
            }
        }
    val kind =
        when {
            code == "473" -> {
                ChannelJoinRejectionKind.INVITE_ONLY
            }

            code == "475" || code.equals("BAD_KEY", ignoreCase = true) || code.equals("BAD_CHANNEL_KEY", ignoreCase = true) -> {
                ChannelJoinRejectionKind.BAD_KEY
            }

            code == "477" || code.contains("ACCOUNT_REQUIRED", ignoreCase = true) -> {
                ChannelJoinRejectionKind.ACCOUNT_REQUIRED
            }

            else -> {
                ChannelJoinRejectionKind.OTHER
            }
        }
    return ChannelJoinOutcome.Rejected(networkId, channel, reason, code, kind, requestId)
}

internal fun rosterStateAfterNames(explicitRefreshInFlight: Boolean): RosterLoadState = if (explicitRefreshInFlight) RosterLoadState.LOADING else RosterLoadState.LOADED

internal fun rosterStateAfterExplicitRefresh(completed: Boolean): RosterLoadState = if (completed) RosterLoadState.LOADED else RosterLoadState.FAILED

data class ConnectionActivitySnapshot(
    val states: Map<Long, IrcClientState> = emptyMap(),
    val progressing: Map<Long, Boolean> = emptyMap(),
    val initializationComplete: Boolean = true,
    val historyCatchUpPending: Set<Long> = emptySet(),
)

/**
 * A pending TOFU cert-trust decision surfaced to the UI. Published when a TLS handshake
 * hit an untrusted (self-signed / bare-IP / changed) leaf certificate. [changed] = true means a
 * previously-pinned cert now differs (possible MITM or rotation) and warrants a warning.
 */
data class CertPrompt(
    val networkId: Long,
    val host: String,
    val port: Int,
    val sha256: String, // lowercase hex of the presented leaf cert
    val subject: String,
    val issuer: String,
    val notBefore: Long, // epoch ms
    val notAfter: Long, // epoch ms
    val changed: Boolean,
)

interface ConnectionManager {
    /** Connection state per network row id. */
    val connectionStates: StateFlow<Map<Long, IrcClientState>>

    /** Atomically published connection state, actor liveness, and initial-reconcile readiness. */
    val connectionActivity: StateFlow<ConnectionActivitySnapshot>
    val rosterStates: StateFlow<Map<Long, RosterLoadState>>
    val presenceStates: StateFlow<Map<PresenceKey, PresenceState>>

    /** Latest PING/PONG round-trip latency (ms) per network id; null = unknown/disconnected (#34). */
    val lagStates: StateFlow<Map<Long, Long?>>
    val channelJoinOutcomes: Flow<ChannelJoinOutcome>

    /**
     * Our own server-confirmed away state per network id.
     *
     * A present key means the server told us we are away; the value is the away message when this
     * device is the one that set it, and null otherwise (306 RPL_NOWAWAY carries no message, so an
     * away set from another bouncer client is only known as "away"). Keys are authoritative,
     * values are best effort. Never updated optimistically.
     */
    val selfAwayStates: StateFlow<Map<Long, String?>>

    /** Live client for a connected network, null otherwise. */
    fun clientFor(networkId: Long): IrcClient?

    suspend fun nickAliases(
        networkId: Long,
        nick: String,
        account: String?,
    ): List<String>

    fun readyClientForRoute(
        networkId: Long,
        expectedFingerprint: String,
    ): IrcClient? = null

    /** Gates specialized content writers that own a protocol transaction outside the composer. */
    fun canPostUserContent(prompt: Boolean = true): Boolean = true

    /** Start/stop the whole subsystem (invoked by service / delivery-mode changes). */
    suspend fun startAll()

    suspend fun stopAll()

    suspend fun connect(networkId: Long)

    suspend fun withAccountRegistration(
        networkId: Long,
        block: suspend (dial: suspend (nick: String?) -> IrcClient) -> Unit,
    )

    suspend fun disconnect(networkId: Long)

    /**
     * Re-drive the wanted set and revive any actor that died/parked in the background (Doze/network
     * drop leaves it terminally Failed with a completed job). Used by app-foreground and device-wake
     * checkpoints. Ready actors receive one watchdog-style
     * liveness probe and are only restarted when the probe times out; healthy/connecting/retrying/
     * cert-parked actors otherwise remain untouched. Requests are conflated, so repeated lifecycle
     * callbacks cannot storm reconnects.
     */
    suspend fun reconnectStale()

    /**
     * Run one history checkpoint over the connected networks, exactly as a process foreground does.
     *
     * A notification tapped while the app is ALREADY foregrounded is re-delivered to the running
     * activity through `onNewIntent`, and no ProcessLifecycleOwner ON_START fires for it, so the
     * ordinary foreground verification never runs for that entry. A burst of taps cannot storm the
     * wire: the VERIFICATION half is skipped entirely for any connection that has stayed Ready
     * since its own catch-up converged, while the reconnect half is bounded by conflation --
     * probeReady coalesces on the registry's pending flag and the actor coalesces again on its own,
     * and reconcile is idempotent.
     *
     * "Exactly as a process foreground does" includes [reconnectStale]: the checkpoint paints
     * waiting badges on networks that are not Ready, and this entry has no other way to wake an
     * actor sitting out an exponential backoff behind them.
     *
     * [focusBufferId] is the buffer a notification tap is opening. It is reconciled FIRST and on
     * its own single-buffer request, so the conversation the user is looking at converges without
     * waiting for whatever the network-wide checkpoint decides to do; a request-level permit
     * interleaves it with any pass already on the wire.
     */
    suspend fun checkpointHistory(focusBufferId: Long? = null)

    /**
     * Re-run one network's discovery pass over the last [lookbackMs] (null: everything), the way its
     * first sync did: chats active in that window are found and seeded with their latest page, and
     * older messages keep loading as the user scrolls. Ignores the stored watermark for this pass.
     */
    suspend fun resyncHistory(
        networkId: Long,
        lookbackMs: Long?,
    ): HistoryResyncState = HistoryResyncState.Failed("unavailable")

    /**
     * Accepted means every chunk is durable, not necessarily written to the wire. [singleRowLabel]
     * identifies the local row only when the send plans one chat chunk outside the bouncer console.
     */
    suspend fun sendMessage(
        bufferId: Long,
        text: String,
        replyToEventId: TimelineEventId? = null,
        channelContext: String? = null,
        singleRowLabel: String? = null,
        singleLineDestination: SingleLineDestination? = null,
        composer: ComposerSubmission? = null,
    ): SendAcceptance

    /** Withdraw only an unclaimed attempt, optionally transferring it to an empty editor atomically. */
    suspend fun cancelQueuedMessage(
        row: MessageEntity,
        edit: ComposerDraftEntity? = null,
    ): Boolean

    /** Prepare the current connection before accepting a notification reply into the timeline. */
    suspend fun sendNotificationReply(
        bufferId: Long,
        text: String,
    ): SendAcceptance

    /** Retry the same durable row with a new attempt label. */
    suspend fun retryMessage(eventId: TimelineEventId): SendAcceptance

    suspend fun sendTyping(
        bufferId: Long,
        state: String,
    )

    suspend fun sendReact(
        bufferId: Long,
        msgid: String,
        emoji: String,
    )

    /** Ask the server to redact one canonical message. True means the transport accepted REDACT. */
    suspend fun redactMessage(
        bufferId: Long,
        msgid: String,
    ): Boolean = false

    /** Send a composer command, returning whether the wire accepted it. */
    suspend fun sendCommand(
        networkId: Long,
        originBufferId: Long,
        message: IrcMessage,
        channelContext: String? = null,
    ): Boolean = clientFor(networkId)?.sendIfConnected(message) == true

    /**
     * JOIN [channel], optionally with [key]. Both stay in their comma-joined wire form so a
     * multi-channel `/join #a,#b key-a,key-b` keeps JOIN's positional channel/key pairing.
     * Set [rememberKey] to false to send a supplied key without replacing the saved key.
     */
    suspend fun joinChannel(
        networkId: Long,
        channel: String,
        key: String? = null,
        rememberKey: Boolean = true,
    ): Boolean

    /** An exact single-channel JOIN, without persisting the key; [requestId] owns only rejections. */
    suspend fun joinChannelForRejection(
        networkId: Long,
        expectedClient: IrcClient,
        channel: String,
        key: String?,
        requestId: String,
    ): Boolean = clientFor(networkId) === expectedClient && expectedClient.sendJoinForRejection(channel, key, requestId)

    /** Write one IRC INVITE for a canonical joined channel. True means the live transport accepted it. */
    suspend fun inviteToChannel(
        bufferId: Long,
        nick: String,
    ): Boolean = false

    /** Atomically claim a persisted invitation, connect if needed, then send exactly one JOIN. */
    suspend fun acceptInvite(messageId: Long)

    /** Resolve a persisted invitation without joining. */
    suspend fun dismissInvite(messageId: Long)

    /** Explicit lazy roster refresh; duplicate callers share the same in-flight request. */
    suspend fun requestMembers(
        bufferId: Long,
        force: Boolean = false,
    )

    /** Change the saved channel on Soju, independently of local archive and normal JOIN/PART. */
    suspend fun setSojuChannelDetached(
        bufferId: Long,
        channel: String?,
        detached: Boolean,
    ): Boolean

    /** Part the buffer's channel; [reason] (from `/part <reason>`) becomes the PART trailing param. */
    suspend fun partChannel(
        bufferId: Long,
        reason: String? = null,
    )

    /**
     * PART seam used by durable channel-close requests. Returns true only when the connection
     * boundary confirms that the write reached its live transport.
     */
    suspend fun partChannelForClose(
        bufferId: Long,
        reason: String? = null,
    ): Boolean

    /**
     * Write a channel TOPIC command. True means the live transport accepted the write; it does
     * not mean the server authorized or echoed the change. Room is updated only by the IRC echo.
     */
    suspend fun setChannelTopic(
        bufferId: Long,
        topic: String,
    ): Boolean

    /**
     * Write an AWAY command. A null/blank [message] is "back". [selfAwayStates] only moves when the
     * server confirms with 305/306, so a write that never reaches the wire cannot desync the state.
     */
    suspend fun setAway(
        networkId: Long,
        message: String? = null,
    )

    /** True when this network's live client can run a server-side soju SEARCH right now. */
    fun serverSearchAvailable(networkId: Long): Boolean = clientFor(networkId)?.searchAvailable == true

    /**
     * History paging capability of this network's live client right now, or
     * [HistoryAvailability.NegotiatingOrOffline] when there is no client to ask.
     *
     * Derived accessor over [clientFor], exactly like [serverSearchAvailable] above, and for the
     * same reason: the answer lives in the client's registration/CAP/ISUPPORT state, which a caller
     * outside the service layer has no business reaching through a protocol object to read. Having
     * it on the seam is also what lets a lightweight fake model "history is negotiated and ready"
     * without standing up a transport and driving a full registration.
     */
    fun historyAvailabilityFor(networkId: Long): HistoryAvailability = clientFor(networkId)?.historyAvailability ?: HistoryAvailability.NegotiatingOrOffline

    /**
     * Run one server-side SEARCH, or return null when the network has no live client.
     *
     * Results are transient protocol data: they are deliberately NOT routed through
     * [io.github.trevarj.motd.data.sync.EventProcessor] and never persisted, because a hit says
     * nothing about which intervals of history this device holds. Context comes from the existing
     * CHATHISTORY AROUND jump path instead.
     */
    suspend fun searchMessages(
        networkId: Long,
        request: SearchRequest,
    ): List<SearchResultMessage>? = clientFor(networkId)?.search(request)

    /** Find-or-create a QUERY buffer for a DM (name Isupport-normalized); returns bufferId. */
    suspend fun ensureQueryBuffer(
        networkId: Long,
        nick: String,
    ): Long

    /** Find-or-create the per-network SERVER buffer (name "*", displayName = network name);
     *  returns bufferId. UI entry for the server-messages timeline. */
    suspend fun ensureServerBuffer(networkId: Long): Long

    /** Advance the exact local anchor; wire MARKREAD uses an authoritative boundary at/before it. */
    suspend fun markRead(
        bufferId: Long,
        anchor: TimelineAnchor,
    )

    suspend fun markReadFromViewport(
        bufferId: Long,
        anchor: TimelineAnchor,
    ) = markRead(bufferId, anchor)

    /** Re-evaluate push-mode socket teardown after per-network endpoint changes.
     *  No-op unless deliveryMode == UNIFIED_PUSH. Called by MotdPushReceiver.onNewEndpoint. */
    suspend fun evaluatePushMode()

    // -- TOFU cert trust --

    /** Pending cert-trust prompts (deduped by networkId). Observed by the global dialog host. */
    val certPrompts: StateFlow<List<CertPrompt>>

    /** Trust: pin the leaf SHA-256, drop the prompt, and reconnect that network. */
    suspend fun trustCert(prompt: CertPrompt)

    /** Dismiss: drop the prompt; the network stays disconnected until manually reconnected. */
    fun dismissCertPrompt(prompt: CertPrompt)
}

/** Sole IRC→Room write path. Implemented by EventProcessor (WP5); ConnectionManager delegates
 *  its pending-send insert here; push (WP9) feeds decrypted lines through it. WP1 stub-binds. */
interface IrcEventSink {
    suspend fun process(
        networkId: Long,
        event: io.github.trevarj.motd.irc.event.IrcEvent,
    )

    /** Persist a push-delivered event without treating it as live IRC session state. */
    suspend fun processPush(
        networkId: Long,
        event: io.github.trevarj.motd.irc.event.IrcEvent,
    )

    /** Persist one completed protocol page together with its exact primary-message boundaries. */
    suspend fun persistHistoryPage(
        networkId: Long,
        request: io.github.trevarj.motd.irc.client.ChatHistoryRequest,
        response: io.github.trevarj.motd.irc.client.ChatHistoryResponse.Messages,
        expectedRoomId: Long? = null,
    ): Long
}

/** In-memory typing state. Written by EventProcessor (WP5), read by ChatViewModel (WP7). */
interface TypingTracker {
    fun typingNicks(bufferId: Long): StateFlow<List<String>>
}

/** Tracks the chat visible to the user and, separately, a cold launch target for catch-up ordering. */
interface ForegroundBufferTracker {
    val foregroundBufferId: StateFlow<Long?>
    val historyOpenTargetId: Long? get() = null

    fun set(
        owner: Any,
        bufferId: Long?,
    )

    fun isOwner(owner: Any): Boolean
}

/** Nothing is ever visible: the default for fixtures and headless collaborators. */
object NoopForegroundBufferTracker : ForegroundBufferTracker {
    override val foregroundBufferId: StateFlow<Long?> = MutableStateFlow(null)

    override fun set(
        owner: Any,
        bufferId: Long?,
    ) = Unit

    override fun isOwner(owner: Any): Boolean = false
}

/**
 * Whether the app itself is on screen, independent of which destination happens to be composed.
 *
 * Navigation composes exactly one destination on a phone, so a screen's own lifecycle says nothing
 * about whether the user is still inside the app: opening a chat disposes the chat list. A pane
 * whose data must be TRUE on the frame it is composed again therefore has to hold its observation
 * against the process rather than against itself; this is that gate. Owned by the process
 * lifecycle (WP1 impl), read by ViewModels (WP7).
 */
interface AppVisibility {
    val onScreen: StateFlow<Boolean>
}

/** Always on screen: the default for fixtures and headless collaborators. */
object AlwaysOnScreen : AppVisibility {
    override val onScreen: StateFlow<Boolean> = MutableStateFlow(true)
}
