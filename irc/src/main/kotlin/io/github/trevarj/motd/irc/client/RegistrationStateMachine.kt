package io.github.trevarj.motd.irc.client

import io.github.trevarj.motd.irc.event.IrcEvent
import io.github.trevarj.motd.irc.proto.IrcMessage
import io.github.trevarj.motd.irc.proto.Isupport

internal fun IrcMessage.isLiveNickReply(): Boolean = "batch" !in tags && "draft/chathistory-context" !in tags && source?.user == null && source?.host == null

internal fun IrcMessage.addressesNick(
    nick: String,
    isupport: Isupport,
): Boolean {
    val recipient = params.firstOrNull() ?: return false
    return recipient == "*" || isupport.normalize(recipient) == isupport.normalize(nick)
}

/**
 * Drives IRC registration, including the plaintext CAP LS probe before identifying to the server.
 * [start] returns opening lines; [onMessage] returns [Action]s for each inbound message.
 *
 * The client is responsible for actually sending [Action.Send] lines, applying [Action.SetNick],
 * and reacting to the terminal [Action.Complete] / [Action.Fail].
 */
internal class RegistrationStateMachine(
    private val config: IrcClientConfig,
    private val claimNickRecovery: () -> Boolean = { true },
    private val holdForAccountRegistration: Boolean = false,
    private val secureTransport: Boolean = config.tls,
) {
    sealed interface Action {
        data class Send(
            val line: String,
        ) : Action

        /** Our nick changed (initial, or after a 433 retry) — client must update self-nick. */
        data class SetNick(
            val nick: String,
        ) : Action

        /**
         * Send once the connection proves it is flowing again after registration — the first
         * post-Complete server line — or after [delayMs] at the latest. The ceiling exists for the
         * soju child fallback: the post-BIND capability mutation can stall the welcome burst on the
         * embedded transport, and these deferred feature REQs must not be interleaved with that
         * mutation window. A line arriving after Complete is proof the stall did not happen (or has
         * cleared), so the client sends immediately then instead of blindly waiting the ceiling.
         */
        data class SendDeferred(
            val line: String,
            val delayMs: Long,
        ) : Action

        data class Emit(
            val event: IrcEvent,
        ) : Action

        /** Registration succeeded. */
        data class Complete(
            val nick: String,
            val ackedCaps: Set<String>,
            val isupport: Isupport,
            /** Soju child fallback: the stalled welcome burst requires protocol-default CHANTYPES. */
            val assumeDefaultTargetClassification: Boolean = false,
            /** Capabilities requested after Ready whose ACK/NAK decision is still outstanding. */
            val deferredCaps: Set<String> = emptySet(),
            val registrationFallbackNick: String? = null,
        ) : Action {
            val caps = CapNegotiator.usableCaps(ackedCaps)
        }

        /** Registration failed terminally. */
        data class Fail(
            val reason: String,
            val fatal: Boolean,
            val canRegisterAccount: Boolean = false,
        ) : Action
    }

    private enum class Phase { INIT, CAP_LS, CAP_REQ, SASL, ACCOUNT, BIND, CAP_END, WELCOME, DONE, FAILED }

    private var phase = Phase.INIT
    private var nick = config.nick
    private var nickTries = 0
    private var plaintextOpening: List<Action>? = null
    private var partialLs = false
    val awaitingPlaintextDecision: Boolean
        get() = plaintextOpening != null
    val awaitingCapabilityList: Boolean
        get() = phase == Phase.CAP_LS

    // Advertised caps from CAP LS: name -> value ("" when valueless).
    private val advertised = LinkedHashMap<String, String>()

    // ACKed caps, encoded as "name=value" when the LS carried a value.
    private val acked = LinkedHashSet<String>()
    private var requestedBatches = 0
    private var ackedBatches = 0
    private val postWelcomeCapReqs = ArrayList<String>()
    private var batchNew = false
    private var labeledResponseNew = false
    private var metadataNew = false

    private val isupport = Isupport()
    private val externalBindId = config.bouncerNetId?.takeIf { config.sasl == SaslMechanism.EXTERNAL }
    private var externalBindWelcome: IrcMessage? = null
    private var sasl: SaslAuthenticator? = null
    var saslLoggedIn = false
        private set
    private var preAwayAttempted = false
    private var preAwayRejected = false
    var accountOffer: AccountRegistrationOffer? = null
        private set
    val accountRegistrationEnabled: Boolean
        get() = hasAcked(ACCOUNT_REGISTRATION_CAP)
    val caseMapping
        get() = isupport.identityRules.caseMapping

    fun finishAccountRegistration(authenticated: Boolean): List<Action> {
        if (phase != Phase.ACCOUNT) return emptyList()
        if (authenticated) saslLoggedIn = true
        return endRegistration()
    }

    /** On plaintext, send only CAP LS until the complete list has been checked for STS. */
    fun start(): List<Action> {
        val bouncerNetId = config.bouncerNetId
        if (bouncerNetId != null && (bouncerNetId.toLongOrNull() ?: 0) <= 0) {
            return fail("invalid bouncer network ID", fatal = true)
        }
        if (config.sasl == SaslMechanism.NONE && !config.nickServPassword.isNullOrEmpty()) {
            runCatching {
                nickServIdentifyLine(config)
                nickServRecoveryLines(config)
            }.onFailure {
                return fail("invalid NickServ configuration", fatal = true)
            }
        }
        val actions = mutableListOf<Action>(Action.SetNick(nick))
        config.serverPassword?.takeIf { it.isNotEmpty() }?.let { password ->
            val passLine =
                runCatching {
                    IrcMessage(command = "PASS", params = listOf(password)).serialize()
                }.getOrElse {
                    return fail("invalid server password", fatal = true)
                }
            actions += Action.Send(passLine)
        }
        val capLs = Action.Send("CAP LS 302")
        actions += Action.Send("NICK $nick")
        if (secureTransport) actions += capLs
        actions += Action.Send("USER ${config.username} 0 * :${config.realname}")
        phase = Phase.CAP_LS
        if (!secureTransport) {
            plaintextOpening = actions
            return listOf(capLs)
        }
        return actions
    }

    fun onMessage(msg: IrcMessage): List<Action> {
        if (awaitingPlaintextDecision && msg.command !in PLAINTEXT_PROBE_COMMANDS) return emptyList()
        return when (msg.command) {
            "CAP" -> {
                onCap(msg)
            }

            "421" -> {
                onUnknownCommand(msg)
            }

            "AUTHENTICATE" -> {
                onSasl(msg)
            }

            "900", "901", "902", "903", "904", "905", "906", "907", "908" -> {
                if (msg.addressesNick(nick, isupport)) onSasl(msg) else emptyList()
            }

            "464" -> {
                val sojuSelectionFailed =
                    phase == Phase.WELCOME && config.sasl != SaslMechanism.NONE &&
                        isBouncerChildRegistration() && "soju.im/bouncer-networks" in advertised
                fail(
                    if (sojuSelectionFailed) "Soju could not select the upstream network" else "server password rejected",
                    fatal = true,
                )
            }

            "432", "433", "436" -> {
                onNickError(msg)
            }

            "001" -> {
                onWelcome(msg)
            }

            "005" -> {
                onIsupport(msg)
            }

            "FAIL" -> {
                if (phase == Phase.SASL && msg.params.firstOrNull().equals("AUTHENTICATE", ignoreCase = true)) onSasl(msg) else onFail(msg)
            }

            "376", "422" -> {
                val welcome = externalBindWelcome
                if (welcome != null && msg.isFromExternalBindWelcome(welcome)) {
                    fail("server did not confirm bouncer network binding", fatal = true)
                } else {
                    emptyList()
                }
            }

            "PING" -> {
                listOf(Action.Send("PONG ${msg.params.firstOrNull().orEmpty()}"))
            }

            "ERROR" -> {
                fail("server ERROR: ${msg.params.lastOrNull().orEmpty()}", fatal = false)
            }

            else -> {
                emptyList()
            }
        }
    }

    fun acceptsCap(msg: IrcMessage): Boolean = msg.isLiveCapReply(nick, isupport, allowWildcard = true)

    private fun onUnknownCommand(msg: IrcMessage): List<Action> {
        // A legacy server can explicitly reject CAP. Once it starts an LS transcript, a
        // numeric cannot stand in for the final fragment or discard an advertised STS policy.
        val opening = plaintextOpening ?: return emptyList()
        if (phase != Phase.CAP_LS || partialLs || msg.params.size != 3 ||
            !msg.params[1].equals("CAP", ignoreCase = true) || !msg.isLiveNickReply() || !msg.addressesNick(nick, isupport)
        ) {
            return emptyList()
        }
        if (config.sasl != SaslMechanism.NONE) return fail("SASL required but server did not offer it", fatal = true)
        if (config.bouncerNetId != null) return fail("server did not allow bouncer network binding", fatal = true)
        plaintextOpening = null
        phase = Phase.WELCOME
        return opening
    }

    private fun onCap(msg: IrcMessage): List<Action> {
        if (!acceptsCap(msg)) return emptyList()
        if (awaitingPlaintextDecision && msg.params[1] != "LS") return emptyList()
        val caps = msg.params.last()
        if (caps.isNotBlank() && caps.split(' ').all { it.isEmpty() || it.capabilityName() == STS_CAP } && msg.params[1] != "LS") {
            return emptyList()
        }
        // params: <nick|*> <subcommand> [*] :<caps>
        val sub = msg.params.getOrNull(1) ?: return emptyList()
        return when (sub) {
            "LS" -> onCapLs(msg)
            "ACK" -> onCapAck(msg)
            "NAK" -> onCapNak(msg)
            "DEL", "NEW" -> onCapChangedBeforeWelcome(msg)
            else -> emptyList()
        }
    }

    private fun onCapLs(msg: IrcMessage): List<Action> {
        if (phase != Phase.CAP_LS) return emptyList()
        parseAdvertised(msg.params.last())
        if (msg.params.size == 4) {
            partialLs = true
            return emptyList()
        }

        unsupportedSaslReason()?.let { return fail(it, fatal = true) }
        val opening = plaintextOpening.orEmpty()
        plaintextOpening = null

        // Full LS received: compute request set and send REQs.
        phase = Phase.CAP_REQ
        batchNew = false
        labeledResponseNew = false
        val desired = CapNegotiator.requestSet(advertised.keys, config.extraCaps)
        val req =
            if (isBouncerChildRegistration()) {
                // soju mutates the capability set when a downstream selects a bouncer network.
                // Requesting the full feature set before network selection can leave Android's embedded
                // transport stuck before welcome. Keep ordinary features deferred, but negotiate the
                // replay-safety barrier now so soju does not deliver its legacy backlog as live traffic.
                val preBind =
                    buildList {
                        add("sasl")
                        if (config.bouncerNetId != null) add("soju.im/bouncer-networks")
                        add("draft/chathistory")
                        add("batch")
                        add("message-tags")
                        addAll(SERVER_TIME_ALIASES)
                        // soju emits VAPID in the welcome 005 only when Web Push is already enabled.
                        add("soju.im/webpush")
                    }.filterTo(linkedSetOf()) { it in desired }
                postWelcomeCapReqs.clear()
                postWelcomeCapReqs.addAll(deferredFeatureCaps(desired - preBind))
                preBind
            } else {
                desired
            }
        if (req.isEmpty()) return opening + advanceAfterCaps()
        val batches = CapNegotiator.batches(req)
        requestedBatches = batches.size
        return opening + batches.map { Action.Send("CAP REQ :$it") }
    }

    private fun onCapAck(msg: IrcMessage): List<Action> {
        val caps =
            msg.params
                .last()
                .split(' ')
                .filter { it.isNotEmpty() }
        for (c in caps) recordAcked(c)
        if (phase == Phase.SASL && !hasAcked("sasl")) return fail("SASL capability disabled during registration", fatal = true)
        if (phase == Phase.ACCOUNT && !accountRegistrationEnabled) return endRegistration()
        ackedBatches++
        return maybeAfterReq()
    }

    private fun onCapNak(msg: IrcMessage): List<Action> {
        // A NAK batch still counts toward completion; we just don't record those caps.
        ackedBatches++
        return maybeAfterReq()
    }

    private fun maybeAfterReq(): List<Action> {
        if (phase != Phase.CAP_REQ || ackedBatches < requestedBatches) return emptyList()
        return advanceAfterCaps()
    }

    /** After all CAP REQ/ACK: optionally SASL, else BIND, else CAP END. */
    private fun advanceAfterCaps(): List<Action> {
        // SASL required but cap absent → fatal (never fall back to cleartext).
        if (config.sasl != SaslMechanism.NONE) {
            if (!hasAcked("sasl")) {
                return fail("SASL required but server did not offer it", fatal = true)
            }
            unsupportedSaslReason()?.let { return fail(it, fatal = true) }
            phase = Phase.SASL
            val authenticator = SaslAuthenticator(config.sasl, config.saslUser, config.saslPassword)
            sasl = authenticator
            return listOf(Action.Send(authenticator.begin()))
        }
        return afterSasl()
    }

    private fun unsupportedSaslReason(): String? {
        val mechanisms = advertised["sasl"] ?: return null
        if (config.sasl == SaslMechanism.NONE || config.sasl.isAdvertisedBy(mechanisms)) return null
        return "Server does not advertise SASL ${config.sasl}"
    }

    private fun onSasl(msg: IrcMessage): List<Action> {
        if (!msg.isLiveNickReply()) return emptyList()
        when (msg.command) {
            "900" -> saslLoggedIn = true
            "901" -> saslLoggedIn = false
        }
        val s = sasl ?: return emptyList()
        return when (val step = s.onMessage(msg)) {
            is SaslAuthenticator.Step.Send -> {
                step.lines.map { Action.Send(it) }
            }

            SaslAuthenticator.Step.Done -> {
                sasl = null
                saslLoggedIn = true
                afterSasl()
            }

            is SaslAuthenticator.Step.Failed -> {
                fail(step.reason, fatal = true)
            }

            SaslAuthenticator.Step.Ignore -> {
                emptyList()
            }
        }
    }

    /** After SASL (or when none): BOUNCER BIND before CAP END, then CAP END. */
    private fun afterSasl(): List<Action> {
        if (holdForAccountRegistration && secureTransport && !saslLoggedIn && !isBouncerChildRegistration()) {
            val policy = accountRegistrationPolicy(acked)
            if (policy?.beforeConnect == true) {
                phase = Phase.ACCOUNT
                accountOffer = AccountRegistrationOffer(nick, policy)
                return emptyList()
            }
        }
        return endRegistration()
    }

    private fun endRegistration(): List<Action> {
        accountOffer = null
        val actions = mutableListOf<Action>()
        if (config.bouncerNetId != null) {
            if (!hasAcked("soju.im/bouncer-networks")) return fail("server did not allow bouncer network binding", fatal = true)
            phase = Phase.BIND
            actions.add(Action.Send("BOUNCER BIND ${config.bouncerNetId}"))
        }
        initialAwayLine()?.takeIf { hasAcked("draft/pre-away") }?.let { line ->
            preAwayAttempted = true
            actions.add(Action.Send(line))
        }
        phase = Phase.CAP_END
        actions.add(Action.Send("CAP END"))
        phase = Phase.WELCOME
        return actions
    }

    private fun onNickError(msg: IrcMessage): List<Action> {
        if (phase == Phase.INIT || phase == Phase.DONE || phase == Phase.FAILED) return emptyList()
        if (!msg.isLiveNickReply() || !msg.addressesNick(nick, isupport)) return emptyList()
        val rejected = msg.params.getOrNull(1) ?: return emptyList()
        if (isupport.normalize(rejected) != isupport.normalize(nick)) return emptyList()
        if (nickTries >= 3) {
            return fail("nick unavailable after retries: $nick", fatal = false)
        }
        nickTries++
        nick += "_"
        accountOffer = accountOffer?.copy(nick = nick)
        return listOf(Action.SetNick(nick), Action.Send("NICK $nick"))
    }

    private fun onWelcome(msg: IrcMessage): List<Action> {
        if (phase == Phase.ACCOUNT || phase == Phase.DONE || phase == Phase.FAILED || !msg.isLiveNickReply()) return emptyList()
        if (config.sasl != SaslMechanism.NONE && phase != Phase.WELCOME) {
            return fail("SASL required but server completed registration before authentication", fatal = true)
        }
        if (externalBindId != null) {
            // Only a live, server-prefixed welcome can open the binding confirmation window.
            if (externalBindWelcome == null && msg.source != null && "label" !in msg.tags &&
                !msg.params.firstOrNull().isNullOrBlank() && msg.params.first() != "*"
            ) {
                externalBindWelcome = msg
            }
            return emptyList()
        }
        return completeWelcome(msg)
    }

    private fun completeWelcome(msg: IrcMessage): List<Action> {
        externalBindWelcome = null
        // 001 <nick> :Welcome — server's canonical nick wins.
        val fallback =
            msg.params.firstOrNull()?.takeIf {
                nickTries > 0 && isupport.normalize(it) == isupport.normalize(nick) &&
                    isupport.normalize(it) != isupport.normalize(config.nick)
            }
        nick = msg.params.firstOrNull() ?: nick
        accountOffer = null
        phase = Phase.DONE
        val actions = mutableListOf<Action>(Action.SetNick(nick))
        if (config.sasl == SaslMechanism.NONE && !config.nickServPassword.isNullOrEmpty()) {
            actions += Action.Send(nickServIdentifyLine(config))
            val preferredUnavailable = isupport.normalize(nick) != isupport.normalize(config.nick)
            if (preferredUnavailable && config.nickServRecoveryCommands.isNotEmpty() && claimNickRecovery()) {
                actions += nickServRecoveryLines(config).map(Action::Send)
            }
        }
        val deferredCaps = deferredCaps()
        actions +=
            Action.Complete(
                nick,
                acked.toSet(),
                isupport,
                deferredCaps = deferredCaps,
                registrationFallbackNick = fallback,
            )
        val fallbackAwayLine = initialAwayLine()
        if (fallbackAwayLine != null && (!preAwayAttempted || preAwayRejected)) {
            actions.add(Action.Send(fallbackAwayLine))
        }
        for (cap in deferredCaps.sorted()) {
            actions.add(Action.Send("CAP REQ :$cap"))
        }
        return actions
    }

    private fun onFail(msg: IrcMessage): List<Action> {
        if (!msg.isLiveNickReply() || msg.isAccountRegistrationReply()) return emptyList()
        if (msg.params.size == 3 && msg.params[0] == "*" && msg.params[1].equals("ACCOUNT_REQUIRED", ignoreCase = true)) {
            val advertisedPolicy = advertised[ACCOUNT_REGISTRATION_CAP]
            val pendingBeforeConnect =
                phase == Phase.CAP_REQ && advertisedPolicy?.split(',')?.any { it.substringBefore('=') == "before-connect" } == true
            val canRegister =
                secureTransport && !isBouncerChildRegistration() &&
                    (accountRegistrationPolicy(acked)?.beforeConnect == true || pendingBeforeConnect)
            return fail("ACCOUNT_REQUIRED: an account is required to connect", fatal = true, canRegisterAccount = canRegister)
        }
        if (preAwayAttempted && phase == Phase.WELCOME && msg.params.firstOrNull()?.equals("AWAY", ignoreCase = true) == true) {
            preAwayRejected = true
            val code = msg.params.getOrNull(1) ?: "FAIL"
            return listOf(
                Action.Emit(
                    IrcEvent.StandardReply(
                        ctx =
                            io.github.trevarj.motd.irc.event.MessageContext(
                                msgid = msg.tags["msgid"]?.takeIf(String::isNotEmpty),
                                serverTime = System.currentTimeMillis(),
                                account = msg.tags["account"],
                                batchId = msg.tags["batch"],
                                label = msg.tags["label"],
                                serverTimeSource = io.github.trevarj.motd.irc.event.ServerTimeSource.LOCAL,
                            ),
                        severity = IrcEvent.StandardReplySeverity.FAIL,
                        commandName = "AWAY",
                        code = code,
                        context = if (msg.params.size <= 3) emptyList() else msg.params.subList(2, msg.params.lastIndex),
                        description = msg.params.lastOrNull().orEmpty(),
                    ),
                ),
            )
        }
        return fail(
            msg.params
                .drop(1)
                .joinToString(" ")
                .ifBlank { "registration failed" },
            fatal = true,
        )
    }

    private fun initialAwayLine(): String? {
        val message = config.initialAwayMessage?.takeIf { it.isNotBlank() } ?: return null
        return runCatching {
            IrcMessage(command = "AWAY", params = listOf(message)).serialize()
        }.getOrNull()
    }

    /**
     * soju emits CAP DEL/NEW immediately after a bouncer-network child is selected. On Android's
     * embedded libbox path the final welcome burst can stall after this mutation even though soju
     * has completed registration server-side. For bouncer children only, the mutation after CAP END
     * is sufficient proof that SASL and network selection succeeded; mark the child Ready so the
     * app can use the live socket. Ordinary IRC connections still require 001.
     * EXTERNAL children instead require the network ID in the welcome's ISUPPORT.
     */
    private fun onCapChangedBeforeWelcome(msg: IrcMessage): List<Action> {
        val subcommand = msg.params.getOrNull(1)
        val tokens =
            msg.params
                .lastOrNull()
                ?.split(' ')
                ?.filter { it.isNotEmpty() }
                .orEmpty()
        val names = tokens.mapNotNullTo(linkedSetOf()) { it.capabilityName().takeUnless { name -> name == STS_CAP } }
        when (subcommand) {
            "NEW" -> {
                parseAdvertised(tokens.joinToString(" "))
                if ("sasl" in names && phase == Phase.SASL) {
                    unsupportedSaslReason()?.let { return fail(it, fatal = true) }
                }
                if ("sasl" in names && hasAcked("sasl")) {
                    acked.removeAll { it.substringBefore('=') == "sasl" }
                    recordAcked("sasl")
                }
                if (ACCOUNT_REGISTRATION_CAP in names && accountRegistrationEnabled) {
                    acked.removeAll { it.substringBefore('=') == ACCOUNT_REGISTRATION_CAP }
                    recordAcked(ACCOUNT_REGISTRATION_CAP)
                    if (phase == Phase.ACCOUNT) {
                        val policy = accountRegistrationPolicy(acked)
                        if (policy?.beforeConnect != true) return endRegistration()
                        accountOffer = AccountRegistrationOffer(nick, policy)
                    }
                }
                if ("batch" in names) batchNew = true
                if ("labeled-response" in names) labeledResponseNew = true
                for (alias in METADATA_CAP_ALIASES) {
                    if (alias !in names) continue
                    metadataNew = true
                    if (hasAcked(alias)) {
                        acked.removeAll { it.substringBefore('=') == alias }
                        recordAcked(alias)
                    }
                }
                if (phase != Phase.WELCOME || !isBouncerChildRegistration()) return emptyList()
                val newlyDesired =
                    CapNegotiator.runtimeRequestSet(
                        names,
                        acked,
                        config.extraCaps,
                    )
                postWelcomeCapReqs.addAll(deferredFeatureCaps(newlyDesired))
            }

            "DEL" -> {
                if ("sasl" in names) {
                    if (phase == Phase.SASL) return fail("SASL capability withdrawn during registration", fatal = true)
                    saslLoggedIn = false
                }
                names.forEach(advertised::remove)
                acked.removeAll { it.substringBefore('=') in names }
                postWelcomeCapReqs.removeAll { it in names }
                if (phase == Phase.ACCOUNT && !accountRegistrationEnabled) return endRegistration()
            }
        }
        if (phase != Phase.WELCOME || !isBouncerChildRegistration() || externalBindId != null) return emptyList()

        phase = Phase.DONE
        val deferredCaps = deferredCaps()
        val actions =
            mutableListOf<Action>(
                Action.SetNick(nick),
                Action.Complete(
                    nick,
                    acked.toSet(),
                    isupport,
                    assumeDefaultTargetClassification = true,
                    deferredCaps = deferredCaps,
                ),
            )
        // Soju can remove capabilities while BOUNCER BIND selects the upstream network. Request
        // each deferred capability separately so one stale capability can be NAKed without also
        // rejecting unrelated features such as draft/read-marker.
        for (cap in deferredCaps.sorted()) {
            actions.add(Action.SendDeferred("CAP REQ :$cap", FALLBACK_FEATURE_CAP_DELAY_MS))
        }
        return actions
    }

    private fun IrcMessage.isFromExternalBindWelcome(welcome: IrcMessage): Boolean =
        source == welcome.source &&
            "label" !in tags &&
            isLiveNickReply() &&
            addressesNick(welcome.params.first(), isupport)

    private fun onIsupport(msg: IrcMessage): List<Action> {
        val welcome = externalBindWelcome
        if (externalBindId != null) {
            if (welcome == null || !msg.isFromExternalBindWelcome(welcome)) return emptyList()
        } else if (!msg.isLiveNickReply() || !msg.addressesNick(nick, isupport)) {
            return emptyList()
        }
        // params: <nick> <token...> :are supported... — drop first (nick) and last (text).
        val tokens = msg.params.drop(1).dropLast(1)
        isupport.update(tokens)
        if (welcome != null) {
            val confirmedId = isupport["BOUNCER_NETID"] ?: return emptyList()
            if (confirmedId.toLongOrNull() != externalBindId?.toLongOrNull()) {
                return fail("server confirmed the wrong bouncer network ID", fatal = true)
            }
            return completeWelcome(welcome)
        }
        return emptyList()
    }

    private fun fail(
        reason: String,
        fatal: Boolean,
        canRegisterAccount: Boolean = false,
    ): List<Action> {
        phase = Phase.FAILED
        sasl = null
        externalBindWelcome = null
        accountOffer = null
        return listOf(Action.Fail(reason, fatal, canRegisterAccount))
    }

    // -- cap bookkeeping --

    private fun parseAdvertised(capsText: String) {
        for (token in capsText.split(' ')) {
            if (token.isEmpty() || token.capabilityName() == STS_CAP) continue
            val eq = token.indexOf('=')
            if (eq < 0) advertised[token] = "" else advertised[token.substring(0, eq)] = token.substring(eq + 1)
        }
    }

    /** Record an ACKed cap, encoding its LS value as `name=value` when present. */
    private fun recordAcked(cap: String) {
        val normalized = cap.removePrefix("-").removePrefix("=").removePrefix("~")
        if (normalized.substringBefore('=') == STS_CAP) return
        val name = normalized.substringBefore('=').let { if (it == "sasl" || it == ACCOUNT_REGISTRATION_CAP) it else normalized }
        if (cap.startsWith('-')) {
            acked.removeAll { it.substringBefore('=') == name }
            return
        }
        if (name == ACCOUNT_REGISTRATION_CAP && name !in advertised) return
        val value = advertised[name]
        if (!value.isNullOrEmpty()) acked.add("$name=$value") else acked.add(name)
    }

    private fun hasAcked(name: String): Boolean = acked.any { it == name || it.startsWith("$name=") }

    private fun isBouncerChildRegistration(): Boolean = config.bouncerNetId != null || config.saslUser?.contains('/') == true

    private fun deferredCaps(): Set<String> =
        buildSet {
            addAll(postWelcomeCapReqs)
            if ((isBouncerChildRegistration() || labeledResponseNew) &&
                CapNegotiator.wantsLabeledResponse(advertised.keys, acked)
            ) {
                add("labeled-response")
            } else if (batchNew && "batch" in advertised && !hasAcked("batch")) {
                add("batch")
            }
            if (isBouncerChildRegistration() || metadataNew || batchNew) {
                val metadata =
                    CapNegotiator.runtimeRequestSet(advertised.keys, acked, config.extraCaps).firstOrNull { it in METADATA_CAP_ALIASES }
                if (metadata != null) {
                    add(if (metadata == "metadata-notify" || hasAcked("batch")) metadata else "batch")
                }
            }
        }

    private fun deferredFeatureCaps(caps: Set<String>): Set<String> =
        caps -
            buildSet {
                add("cap-notify")
                add("labeled-response")
                addAll(METADATA_CAP_ALIASES)
                add("sasl") // The live SASL handler also checks the mechanism advertisement.
                // Slash-auth children are already bound by their SASL authcid and must not BOUNCER BIND.
                if (config.bouncerNetId == null) add("soju.im/bouncer-networks")
            }

    companion object {
        const val FALLBACK_FEATURE_CAP_DELAY_MS = 1_000L
        private val PLAINTEXT_PROBE_COMMANDS = setOf("CAP", "421", "PING", "ERROR")
    }
}

private val NICKSERV_COMMAND = Regex("[A-Za-z][A-Za-z0-9-]*")

internal fun nickServIdentifyLine(config: IrcClientConfig): String {
    val password = config.validNickServPassword()
    val body =
        when (config.nickServIdentifySyntax) {
            NickServIdentifySyntax.NICK_PASSWORD -> "IDENTIFY ${config.nick} $password"
            NickServIdentifySyntax.PASSWORD_NICK -> "IDENTIFY $password ${config.nick}"
            NickServIdentifySyntax.PASSWORD_ONLY -> "IDENTIFY $password"
        }
    return nickServMessage(body)
}

/** Recovery service commands followed by the explicit preferred-nick request. */
internal fun nickServRecoveryLines(config: IrcClientConfig): List<String> {
    if (config.nickServRecoveryCommands.isEmpty()) return emptyList()
    val password = config.validNickServPassword()
    return config.nickServRecoveryCommands.map { command ->
        require(NICKSERV_COMMAND.matches(command)) { "invalid NickServ recovery command" }
        nickServMessage("${command.uppercase()} ${config.nick} $password")
    } + IrcMessage(command = "NICK", params = listOf(config.nick)).serialize()
}

private fun IrcClientConfig.validNickServPassword(): String {
    val password = requireNotNull(nickServPassword) { "missing NickServ password" }
    require(password.isNotEmpty() && password.none(Char::isWhitespace)) {
        "invalid NickServ password"
    }
    return password
}

private fun nickServMessage(body: String): String = IrcMessage(command = "PRIVMSG", params = listOf("NickServ", body)).serialize()
