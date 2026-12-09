package io.github.trevarj.motd.ui.invite

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.trevarj.motd.R
import io.github.trevarj.motd.data.db.NetworkEntity
import io.github.trevarj.motd.data.db.NetworkRole
import io.github.trevarj.motd.data.prefs.AccountEnrollmentDraft
import io.github.trevarj.motd.data.prefs.AccountEnrollmentPhase
import io.github.trevarj.motd.data.prefs.AccountEnrollmentProvider
import io.github.trevarj.motd.data.prefs.InviteEnrollmentStore
import io.github.trevarj.motd.data.repo.NetworkRepository
import io.github.trevarj.motd.irc.client.AccountRegistrationPolicy
import io.github.trevarj.motd.irc.client.AccountRegistrationResult
import io.github.trevarj.motd.irc.client.IrcClient
import io.github.trevarj.motd.irc.client.IrcCommandException
import io.github.trevarj.motd.irc.client.NickServIdentifySyntax
import io.github.trevarj.motd.irc.client.SaslMechanism
import io.github.trevarj.motd.irc.event.IrcClientState
import io.github.trevarj.motd.irc.event.IrcEvent
import io.github.trevarj.motd.service.ConnectionManager
import io.github.trevarj.motd.service.isDirectLiberaEndpoint
import io.github.trevarj.motd.service.isDirectOftcEndpoint
import io.github.trevarj.motd.ui.settings.sanitizeNickInput
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.net.URI
import javax.inject.Inject

private const val ACCOUNT_READY_TIMEOUT_MS = 30_000L
private const val NICKSERV_REPLY_TIMEOUT_MS = 15_000L

enum class AccountSetupPhase { CONNECTING, FORM, SUBMITTING, VERIFY, ACTIVATING, SUCCESS, FAILED, UNSUPPORTED }

data class AccountSetupUiState(
    val phase: AccountSetupPhase = AccountSetupPhase.FORM,
    val network: NetworkEntity? = null,
    val provider: AccountEnrollmentProvider? = null,
    val account: String = "",
    val email: String = "",
    val password: String = "",
    val emailRequired: Boolean = false,
    val verification: String = "",
    val serverMessage: String? = null,
    val verificationUrl: String? = null,
    val error: InviteMessage? = null,
    val needsReconnect: Boolean = false,
)

@HiltViewModel
class AccountSetupViewModel
    @Inject
    constructor(
        private val networks: NetworkRepository,
        private val connections: ConnectionManager,
        private val enrollment: InviteEnrollmentStore,
    ) : ViewModel() {
        private val _state = MutableStateFlow(AccountSetupUiState(phase = AccountSetupPhase.CONNECTING))
        val state: StateFlow<AccountSetupUiState> = _state.asStateFlow()
        private var networkId: Long = 0
        private var initialized = false
        private var completionConsumed = false
        private var operation: Job? = null
        private var session: Job? = null
        private var dial: CompletableDeferred<suspend (String?) -> IrcClient>? = null
        private var client: IrcClient? = null

        fun init(networkId: Long) {
            if (initialized && this.networkId == networkId) return
            if (initialized) leave()
            initialized = true
            completionConsumed = false
            this.networkId = networkId
            _state.value = AccountSetupUiState(phase = AccountSetupPhase.CONNECTING)
            loadSetup()
        }

        internal fun consumeCompletion(networkId: Long): Boolean {
            if (!initialized || this.networkId != networkId || completionConsumed || _state.value.phase != AccountSetupPhase.SUCCESS) return false
            completionConsumed = true
            return true
        }

        fun leave() {
            initialized = false
            operation?.cancel()
            session?.cancel()
            dial = null
            client = null
        }

        private fun launchOperation(block: suspend () -> Unit) {
            operation = viewModelScope.launch { block() }
        }

        private fun loadSetup(
            retry: Boolean = false,
            redial: Boolean = false,
        ) {
            val previous = _state.value
            _state.value = previous.copy(phase = AccountSetupPhase.CONNECTING, error = null, needsReconnect = false)
            launchOperation {
                try {
                    if (dial == null) session?.join()
                    val network = networks.networkById(networkId)
                    val draft = enrollment.accountDraft(networkId)
                    val resumingActivation = draft?.phase == AccountEnrollmentPhase.ACTIVATING
                    if (network == null || network.role != NetworkRole.DIRECT ||
                        (network.saslMechanism != SaslMechanism.NONE.name && !resumingActivation)
                    ) {
                        _state.value =
                            AccountSetupUiState(
                                phase = AccountSetupPhase.UNSUPPORTED,
                                error = InviteMessage.Resource(R.string.account_setup_error_unsupported_network),
                            )
                        return@launchOperation
                    }
                    _state.value = _state.value.copy(network = network)
                    val knownProvider = draft?.provider ?: accountEnrollmentProvider(network, hasIrcv3Registration = false)
                    val requiresEarlyEnrollment = (connections.connectionStates.value[networkId] as? IrcClientState.Failed)?.canRegisterAccount == true
                    if (!resumingActivation || draft?.provider == AccountEnrollmentProvider.OFTC) {
                        val nick = draft?.nick?.takeUnless { it == network.nick }
                        if ((knownProvider == AccountEnrollmentProvider.LIBERA || knownProvider == AccountEnrollmentProvider.OFTC) &&
                            (draft != null || !requiresEarlyEnrollment)
                        ) {
                            prepareNickServClient(network, redial = redial, nick = nick)
                        } else {
                            prepareClient(redial = redial, nick = nick)
                        }
                    }
                    val policy = registrationPolicy()
                    val provider = draft?.provider ?: accountEnrollmentProvider(network, policy != null)
                    if (provider == null || provider == AccountEnrollmentProvider.IRCV3 && policy == null && !resumingActivation) {
                        releaseSession()
                        _state.value =
                            AccountSetupUiState(
                                phase = AccountSetupPhase.UNSUPPORTED,
                                network = network,
                                error = InviteMessage.Resource(R.string.account_setup_error_no_registration),
                            )
                        return@launchOperation
                    }
                    _state.value =
                        AccountSetupUiState(
                            phase =
                                when (draft?.phase) {
                                    AccountEnrollmentPhase.ACTIVATING -> AccountSetupPhase.ACTIVATING
                                    AccountEnrollmentPhase.AWAITING_VERIFICATION -> AccountSetupPhase.VERIFY
                                    else -> AccountSetupPhase.FORM
                                },
                            network = network,
                            provider = provider,
                            account = (if (retry && previous.provider != null) previous.account else draft?.account) ?: currentNick() ?: network.nick,
                            email = if (retry && previous.provider != null) previous.email else draft?.email.orEmpty(),
                            password = if (retry && previous.provider != null) previous.password else draft?.password.orEmpty(),
                            emailRequired = provider != AccountEnrollmentProvider.IRCV3 || policy?.emailRequired == true,
                            verification = if (retry) previous.verification else "",
                            verificationUrl = draft?.verificationUrl,
                        )
                    if (resumingActivation) activate(requireNotNull(draft))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    fail(error.inviteMessage(R.string.account_setup_error_connect), needsReconnect = true)
                }
            }
        }

        private suspend fun prepareClient(
            redial: Boolean = false,
            nick: String? = null,
        ) {
            val ready = connections.clientFor(networkId)?.takeIf { it.state.value is IrcClientState.Ready }
            val current =
                if (!redial && nick == null && ready != null && dial == null) {
                    ready
                } else {
                    val dialer =
                        dial ?: CompletableDeferred<suspend (String?) -> IrcClient>().also { pending ->
                            dial = pending
                            session =
                                viewModelScope.launch {
                                    try {
                                        connections.withAccountRegistration(networkId) {
                                            pending.complete(it)
                                            awaitCancellation()
                                        }
                                    } catch (cancelled: CancellationException) {
                                        pending.cancel(cancelled)
                                        throw cancelled
                                    } catch (error: Exception) {
                                        pending.completeExceptionally(error)
                                    }
                                }
                        }
                    dialer.await().invoke(nick)
                }
            client = current
            val (state, offer) =
                withTimeoutOrNull(ACCOUNT_READY_TIMEOUT_MS) {
                    combine(current.state, current.preRegistrationAccount, ::Pair).first { (state, offer) ->
                        offer != null || state is IrcClientState.Ready || state is IrcClientState.Failed || state is IrcClientState.Disconnected
                    }
                } ?: throw InviteMessageException(R.string.account_setup_error_connection_timeout)
            if (state is IrcClientState.Failed) error(state.reason)
            if (offer == null && state !is IrcClientState.Ready) throw InviteMessageException(R.string.account_setup_error_connection_closed)
            if (!current.isSecureTransport) throw InviteMessageException(R.string.account_setup_error_insecure)
        }

        private suspend fun prepareNickServClient(
            network: NetworkEntity,
            redial: Boolean = false,
            nick: String? = null,
        ) {
            val ready = connections.clientFor(networkId)?.takeIf { it.state.value is IrcClientState.Ready }
            val current =
                if (!redial && nick == null && ready != null) {
                    ready
                } else {
                    if (nick != null) networks.updateNetwork(network.copy(nick = nick, username = nick))
                    connections.connect(networkId)
                    connections.startAll()
                    val state =
                        withTimeoutOrNull(ACCOUNT_READY_TIMEOUT_MS) {
                            connections.connectionStates
                                .map { it[networkId] }
                                .first { it is IrcClientState.Ready || it is IrcClientState.Failed }
                        } ?: throw InviteMessageException(R.string.account_setup_error_connection_timeout)
                    if (state is IrcClientState.Failed) error(state.reason)
                    connections.clientFor(networkId) ?: throw InviteMessageException(R.string.account_setup_error_connection_unavailable)
                }
            client = current
            if (!current.isSecureTransport) throw InviteMessageException(R.string.account_setup_error_insecure)
        }

        private suspend fun releaseSession() {
            session?.cancelAndJoin()
            session = null
            dial = null
            client = null
        }

        private fun registrationPolicy(): AccountRegistrationPolicy? = client?.let { it.preRegistrationAccount.value?.policy ?: it.accountRegistrationPolicy }

        private fun currentNick(): String? = client?.let { it.preRegistrationAccount.value?.nick ?: (it.state.value as? IrcClientState.Ready)?.nick }

        fun editAccount(value: String) {
            _state.value = _state.value.copy(account = value, error = null)
        }

        fun editEmail(value: String) {
            _state.value = _state.value.copy(email = value, error = null)
        }

        fun editPassword(value: String) {
            _state.value = _state.value.copy(password = value, error = null)
        }

        fun editVerification(value: String) {
            _state.value = _state.value.copy(verification = value, error = null)
        }

        fun submit() {
            val state = _state.value
            if (state.needsReconnect || state.phase != AccountSetupPhase.FORM && state.phase != AccountSetupPhase.FAILED) return
            val provider = state.provider ?: return
            val password = state.password
            val policy = if (provider == AccountEnrollmentProvider.IRCV3) registrationPolicy() else null
            val account =
                if (policy?.customAccountName == true) {
                    state.account.trim().takeIf {
                        it.isNotEmpty() && it != "*" && !it.startsWith(':') && it.toByteArray(Charsets.UTF_8).size <= 300 &&
                            it.none { char -> char.isWhitespace() || char.isISOControl() }
                    }
                } else {
                    sanitizeNickInput(state.account)?.takeUnless { it == "*" || it.startsWith(':') || it.any(Char::isISOControl) }
                }
            if (account == null || provider == AccountEnrollmentProvider.OFTC && account.length < 2) {
                fail(InviteMessage.Resource(R.string.account_setup_error_account_name))
                return
            }
            val email = state.email.trim().takeIf(String::isNotEmpty)
            if ((state.emailRequired || email != null) && !validEmail(email)) {
                fail(InviteMessage.Resource(R.string.account_setup_error_email))
                return
            }
            if (provider == AccountEnrollmentProvider.IRCV3 && policy == null) {
                fail(InviteMessage.Resource(R.string.account_setup_error_registration_unavailable), needsReconnect = true)
                return
            }
            accountPasswordError(password, provider, policy)?.let {
                fail(InviteMessage.Resource(it))
                return
            }
            _state.value = state.copy(phase = AccountSetupPhase.SUBMITTING, error = null)
            launchOperation {
                try {
                    if (policy?.customAccountName != true && currentNick() != account) {
                        if (provider == AccountEnrollmentProvider.IRCV3) {
                            prepareClient(redial = true, nick = account)
                        } else {
                            val network = networks.networkById(networkId) ?: throw InviteMessageException(R.string.invite_error_network_missing)
                            prepareNickServClient(network, redial = true, nick = account)
                        }
                    }
                    val nick = currentNick() ?: throw InviteMessageException(R.string.account_setup_error_connection_unavailable)
                    val effectiveAccount = if (policy?.customAccountName == true) account else nick
                    val existingDraft = enrollment.accountDraft(networkId)
                    val recovered =
                        existingDraft?.takeIf {
                            it.phase == AccountEnrollmentPhase.PREPARED && it.provider == provider && it.account == effectiveAccount &&
                                it.email == email && it.password == password
                        }
                    val draft =
                        (recovered ?: AccountEnrollmentDraft(networkId, provider, effectiveAccount, email, password))
                            .copy(nick = nick.takeIf { provider == AccountEnrollmentProvider.IRCV3 || it != state.network?.nick })
                    enrollment.putAccountDraft(draft)
                    _state.value = _state.value.copy(account = effectiveAccount)
                    when (provider) {
                        AccountEnrollmentProvider.IRCV3 -> registerIrcv3(draft, resumed = recovered != null)
                        AccountEnrollmentProvider.LIBERA -> registerLibera(draft, resumed = recovered != null)
                        AccountEnrollmentProvider.OFTC -> registerOftc(draft, resumed = recovered != null)
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: IrcCommandException) {
                    fail(InviteMessage.Raw(error.message ?: error.code))
                } catch (error: Exception) {
                    fail(error.inviteMessage(R.string.account_setup_error_registration_failed), needsReconnect = true)
                }
            }
        }

        fun verify() {
            val state = _state.value
            if (state.phase != AccountSetupPhase.VERIFY || state.needsReconnect) return
            val raw = state.verification
            _state.value = state.copy(phase = AccountSetupPhase.SUBMITTING, error = null)
            launchOperation {
                val draft =
                    enrollment.accountDraft(networkId) ?: run {
                        fail(InviteMessage.Resource(R.string.account_setup_error_registration_expired))
                        return@launchOperation
                    }
                val code =
                    if (draft.provider == AccountEnrollmentProvider.OFTC) {
                        null
                    } else {
                        parseVerification(raw, draft) ?: run {
                            _state.value =
                                _state.value.copy(
                                    phase = AccountSetupPhase.VERIFY,
                                    error = InviteMessage.Resource(R.string.account_setup_error_verification_code),
                                )
                            return@launchOperation
                        }
                    }
                try {
                    when (draft.provider) {
                        AccountEnrollmentProvider.IRCV3 -> {
                            val result = requireSetupClient().verifyAccount(draft.account, requireNotNull(code))
                            if (result is AccountRegistrationResult.Success) {
                                activate(draft.copy(account = result.account))
                            } else {
                                _state.value =
                                    _state.value.copy(
                                        phase = AccountSetupPhase.VERIFY,
                                        error = InviteMessage.Raw((result as AccountRegistrationResult.VerificationRequired).message),
                                    )
                            }
                        }

                        AccountEnrollmentProvider.LIBERA -> {
                            val response = sendNickServ("VERIFY REGISTER ${draft.account} ${requireNotNull(code)}")
                            if (liberaVerificationSucceeded(response)) {
                                _state.value = _state.value.copy(serverMessage = response)
                                activate(draft)
                            } else {
                                _state.value = _state.value.copy(phase = AccountSetupPhase.VERIFY, serverMessage = null, error = InviteMessage.Raw(response))
                            }
                        }

                        AccountEnrollmentProvider.OFTC -> {
                            activateOftc(draft)
                        }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: IrcCommandException) {
                    _state.value = _state.value.copy(phase = AccountSetupPhase.VERIFY, error = InviteMessage.Raw(error.message ?: error.code))
                } catch (error: Exception) {
                    _state.value =
                        _state.value.copy(
                            phase = AccountSetupPhase.VERIFY,
                            error = error.inviteMessage(R.string.account_setup_error_verification_failed),
                            needsReconnect = true,
                        )
                }
            }
        }

        fun requestOftcVerification() {
            val state = _state.value
            if (state.phase != AccountSetupPhase.VERIFY || state.needsReconnect) return
            _state.value = state.copy(phase = AccountSetupPhase.SUBMITTING, error = null)
            launchOperation {
                val draft = enrollment.accountDraft(networkId)?.takeIf { it.provider == AccountEnrollmentProvider.OFTC }
                if (draft == null) {
                    fail(InviteMessage.Resource(R.string.account_setup_error_registration_expired))
                    return@launchOperation
                }
                try {
                    val identify = sendNickServ("IDENTIFY ${draft.password} ${draft.account}")
                    if (nickServRejected(identify)) {
                        _state.value = _state.value.copy(phase = AccountSetupPhase.VERIFY, error = InviteMessage.Raw(identify))
                        return@launchOperation
                    }
                    val response = sendNickServ("REVERIFY")
                    val url = parseOftcVerificationUrl(response)
                    val pending = draft.copy(phase = AccountEnrollmentPhase.AWAITING_VERIFICATION, verificationUrl = url ?: draft.verificationUrl)
                    enrollment.putAccountDraft(pending)
                    _state.value =
                        _state.value.copy(
                            phase = AccountSetupPhase.VERIFY,
                            serverMessage = response,
                            verificationUrl = pending.verificationUrl,
                            error = if (url == null) InviteMessage.Resource(R.string.account_setup_error_find_link) else null,
                        )
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    _state.value =
                        _state.value.copy(
                            phase = AccountSetupPhase.VERIFY,
                            error = error.inviteMessage(R.string.account_setup_error_request_link),
                            needsReconnect = true,
                        )
                }
            }
        }

        fun retry() {
            val state = _state.value
            if (state.phase == AccountSetupPhase.FAILED || state.phase == AccountSetupPhase.VERIFY && state.needsReconnect) {
                if (session?.isCompleted == true) dial = null
                loadSetup(retry = true, redial = dial != null || state.needsReconnect && client != null)
            }
        }

        fun dismissReminder() {
            viewModelScope.launch { enrollment.setAccountReminder(networkId, false) }
        }

        private suspend fun registerIrcv3(
            draft: AccountEnrollmentDraft,
            resumed: Boolean,
        ) {
            val client = requireSetupClient()
            val nick = currentNick() ?: throw InviteMessageException(R.string.account_setup_error_connection_unavailable)
            val argument = if (draft.account == nick) "*" else draft.account
            val result =
                try {
                    client.registerAccount(argument, draft.email, draft.password)
                } catch (error: IrcCommandException) {
                    if (!resumed || error.code != "ACCOUNT_EXISTS") throw error
                    activate(draft)
                    return
                }
            when (result) {
                is AccountRegistrationResult.Success -> {
                    _state.value = _state.value.copy(serverMessage = result.message)
                    activate(draft.copy(account = result.account))
                }

                is AccountRegistrationResult.VerificationRequired -> {
                    val pending = draft.copy(account = result.account, phase = AccountEnrollmentPhase.AWAITING_VERIFICATION)
                    enrollment.putAccountDraft(pending)
                    _state.value = _state.value.copy(phase = AccountSetupPhase.VERIFY, account = result.account, serverMessage = result.message)
                }
            }
        }

        private suspend fun registerLibera(
            draft: AccountEnrollmentDraft,
            resumed: Boolean,
        ) {
            val response = sendNickServ("REGISTER ${draft.password} ${draft.email}")
            val alreadyRegistered = response.contains("already registered", ignoreCase = true)
            if (!liberaRegistrationAccepted(response) && !(resumed && alreadyRegistered)) {
                fail(InviteMessage.Raw(response))
                return
            }
            val pending = draft.copy(phase = AccountEnrollmentPhase.AWAITING_VERIFICATION)
            enrollment.putAccountDraft(pending)
            _state.value = _state.value.copy(phase = AccountSetupPhase.VERIFY, serverMessage = response)
        }

        private suspend fun registerOftc(
            draft: AccountEnrollmentDraft,
            resumed: Boolean,
        ) {
            val response = sendNickServ("REGISTER ${draft.password} ${draft.email}")
            val rejected = response.contains("already registered", ignoreCase = true) || response.contains("cannot be registered", ignoreCase = true)
            if (rejected && !resumed) {
                fail(InviteMessage.Raw(response))
                return
            }
            val url = parseOftcVerificationUrl(response)
            val pending = draft.copy(phase = AccountEnrollmentPhase.AWAITING_VERIFICATION, verificationUrl = url)
            enrollment.putAccountDraft(pending)
            _state.value =
                _state.value.copy(
                    phase = AccountSetupPhase.VERIFY,
                    serverMessage = response,
                    verificationUrl = url,
                    error = if (url == null) InviteMessage.Resource(R.string.account_setup_error_find_link) else null,
                )
        }

        private suspend fun sendNickServ(body: String): String =
            coroutineScope {
                val client = requireSetupClient()
                val responses = Channel<String>(Channel.UNLIMITED)
                val collector =
                    launch(start = CoroutineStart.UNDISPATCHED) {
                        client.broadcastEvents
                            .filter {
                                it is IrcEvent.ChatMessage &&
                                    it.source.nick.equals("NickServ", ignoreCase = true)
                            }.map { (it as IrcEvent.ChatMessage).text }
                            .collect { responses.trySend(it) }
                    }
                val disconnect =
                    launch(start = CoroutineStart.UNDISPATCHED) {
                        client.state.first { it !is IrcClientState.Ready }
                        responses.close(InviteMessageException(R.string.account_setup_error_connection_unavailable))
                    }
                try {
                    if (!client.sendSensitivePrivmsg("NickServ", body)) throw InviteMessageException(R.string.account_setup_error_connection_unavailable)
                    val first =
                        withTimeoutOrNull(NICKSERV_REPLY_TIMEOUT_MS) { responses.receive() }
                            ?: throw InviteMessageException(R.string.account_setup_error_nickserv_timeout)
                    buildList {
                        add(first)
                        while (true) add(withTimeoutOrNull(400L) { responses.receive() } ?: break)
                    }.joinToString("\n")
                } finally {
                    collector.cancel()
                    disconnect.cancel()
                }
            }

        private suspend fun activate(draft: AccountEnrollmentDraft) {
            if (draft.provider == AccountEnrollmentProvider.OFTC) {
                activateOftc(draft)
            } else {
                activateSasl(draft)
            }
        }

        private suspend fun activateOftc(draft: AccountEnrollmentDraft) {
            _state.value = _state.value.copy(phase = AccountSetupPhase.ACTIVATING, error = null)
            val identify = sendNickServ("IDENTIFY ${draft.password} ${draft.account}")
            if (nickServRejected(identify)) {
                _state.value = _state.value.copy(phase = AccountSetupPhase.VERIFY, error = InviteMessage.Raw(identify))
                return
            }
            val info = sendNickServ("INFO ${draft.account}")
            if (!oftcAccountVerified(info)) {
                _state.value =
                    _state.value.copy(
                        phase = AccountSetupPhase.VERIFY,
                        serverMessage = info,
                        error = InviteMessage.Resource(R.string.account_setup_error_oftc_unverified),
                    )
                return
            }
            val network = networks.networkById(networkId) ?: throw InviteMessageException(R.string.invite_error_network_missing)
            val activated = activateOftcNetwork(network, draft)
            networks.updateNetwork(activated)
            enrollment.clearAccountDraft(networkId)
            enrollment.setAccountReminder(networkId, false)
            _state.value = _state.value.copy(phase = AccountSetupPhase.SUCCESS, network = activated)
        }

        private suspend fun activateSasl(draft: AccountEnrollmentDraft) {
            val network = networks.networkById(networkId) ?: throw InviteMessageException(R.string.invite_error_network_missing)
            val guestNetwork =
                network.copy(
                    saslMechanism = SaslMechanism.NONE.name,
                    saslUser = null,
                    saslPassword = null,
                )
            enrollment.putAccountDraft(draft.copy(phase = AccountEnrollmentPhase.ACTIVATING))
            _state.value = _state.value.copy(phase = AccountSetupPhase.ACTIVATING, error = null)
            val nick = draft.nick ?: draft.account
            val activated =
                network.copy(
                    nick = nick,
                    username = if (draft.provider == AccountEnrollmentProvider.LIBERA && nick != network.nick) nick else network.username,
                    saslMechanism = SaslMechanism.PLAIN.name,
                    saslUser = draft.account,
                    saslPassword = draft.password,
                    nickServPassword = null,
                    nickServRecoveryEnabled = false,
                )
            networks.updateNetwork(activated)
            connections.connect(networkId)
            releaseSession()
            connections.startAll()
            val result =
                withTimeoutOrNull(ACCOUNT_READY_TIMEOUT_MS) {
                    connections.connectionStates
                        .map { it[networkId] }
                        .first { it is IrcClientState.Ready || it is IrcClientState.Failed }
                }
            if (result is IrcClientState.Ready) {
                enrollment.clearAccountDraft(networkId)
                enrollment.setAccountReminder(networkId, false)
                _state.value = _state.value.copy(phase = AccountSetupPhase.SUCCESS, network = activated)
            } else {
                networks.updateNetwork(guestNetwork)
                connections.connect(networkId)
                val reason = (result as? IrcClientState.Failed)?.reason
                if (reason?.contains("SASL", ignoreCase = true) == true) {
                    enrollment.putAccountDraft(draft.copy(phase = AccountEnrollmentPhase.AWAITING_VERIFICATION))
                    _state.value = _state.value.copy(phase = AccountSetupPhase.VERIFY, error = InviteMessage.Raw(reason), needsReconnect = true)
                } else {
                    val message = reason?.let { InviteMessage.Raw(it) } ?: InviteMessage.Resource(R.string.account_setup_error_login_timeout)
                    fail(message, needsReconnect = true)
                }
            }
        }

        private fun requireSetupClient(): IrcClient = client?.takeIf { it.isSecureTransport } ?: throw InviteMessageException(R.string.account_setup_error_secure_connection_unavailable)

        private fun fail(
            message: InviteMessage,
            needsReconnect: Boolean = false,
        ) {
            _state.value = _state.value.copy(phase = AccountSetupPhase.FAILED, error = message, needsReconnect = needsReconnect)
        }
    }

internal fun accountEnrollmentProvider(
    network: NetworkEntity,
    hasIrcv3Registration: Boolean,
): AccountEnrollmentProvider? =
    when {
        hasIrcv3Registration -> AccountEnrollmentProvider.IRCV3
        network.isDirectLiberaEndpoint() -> AccountEnrollmentProvider.LIBERA
        network.isDirectOftcEndpoint() -> AccountEnrollmentProvider.OFTC
        else -> null
    }

internal fun activateOftcNetwork(
    network: NetworkEntity,
    draft: AccountEnrollmentDraft,
): NetworkEntity =
    network.copy(
        nick = draft.account,
        username = if (draft.account != network.nick) draft.account else network.username,
        saslMechanism = SaslMechanism.NONE.name,
        saslUser = null,
        saslPassword = null,
        nickServPassword = draft.password,
        nickServIdentifySyntax = NickServIdentifySyntax.PASSWORD_NICK.name,
        nickServRecoveryEnabled = true,
        nickServRecoverySequence = "REGAIN",
    )

internal fun validEmail(value: String?): Boolean = value != null && value.length <= 254 && '@' in value && !value.startsWith(':') && value.none { it.isWhitespace() || it.isISOControl() }

@StringRes
internal fun accountPasswordError(
    password: String,
    provider: AccountEnrollmentProvider,
    policy: AccountRegistrationPolicy?,
): Int? {
    if (password.isEmpty()) return R.string.account_setup_error_choose_password
    if (password.any(Char::isISOControl)) return R.string.account_setup_error_password_control
    if (provider != AccountEnrollmentProvider.IRCV3 && password.any(Char::isWhitespace)) return R.string.account_setup_error_nickserv_password_space
    val bytes = password.toByteArray(Charsets.UTF_8).size
    if (bytes > 300) return R.string.account_setup_error_password_byte_limit
    if (provider == AccountEnrollmentProvider.IRCV3) {
        if (policy?.minPasswordLength?.let { bytes < it } == true) return R.string.account_setup_error_password_server_min
        if (policy?.maxPasswordLength?.let { bytes > it } == true) return R.string.account_setup_error_password_server_max
    }
    return null
}

internal fun parseOftcVerificationUrl(response: String): String? =
    Regex("https://[^\\s<>\\\"']+")
        .findAll(response)
        .map { it.value.trimEnd('.', ',', ')', ']') }
        .firstOrNull { candidate ->
            runCatching { URI(candidate) }
                .getOrNull()
                ?.let { uri ->
                    uri.scheme.equals("https", ignoreCase = true) &&
                        uri.userInfo == null &&
                        uri.host?.let { host -> host.equals("oftc.net", true) || host.endsWith(".oftc.net", true) } == true
                } == true
        }

internal fun oftcAccountVerified(response: String): Boolean = !response.contains("unverified", ignoreCase = true) && Regex("\\bverified\\b", RegexOption.IGNORE_CASE).containsMatchIn(response)

internal fun liberaRegistrationAccepted(response: String): Boolean =
    !nickServRejected(response) &&
        (
            response.contains("activation instructions", ignoreCase = true) ||
                response.contains("verification command", ignoreCase = true) ||
                response.contains("complete registration", ignoreCase = true)
        )

internal fun liberaVerificationSucceeded(response: String): Boolean =
    !nickServRejected(response) &&
        (
            response.contains("has now been verified", ignoreCase = true) ||
                response.contains("already verified", ignoreCase = true) ||
                response.contains("verification successful", ignoreCase = true)
        )

internal fun nickServRejected(response: String): Boolean =
    response.contains("did not answer", ignoreCase = true) ||
        listOf("incorrect", "invalid password", "not registered", "not identified", "does not exist", "failed")
            .any { response.contains(it, ignoreCase = true) }

internal fun parseVerification(
    raw: String,
    draft: AccountEnrollmentDraft,
): String? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty() || trimmed.any(Char::isISOControl)) return null

    fun code(value: String): String? =
        value.takeIf {
            it.isNotEmpty() && it.toByteArray(Charsets.UTF_8).size <= 300 && it.none(Char::isWhitespace) &&
                (draft.provider != AccountEnrollmentProvider.IRCV3 || it != "*" && !it.startsWith(':'))
        }
    if (trimmed.none(Char::isWhitespace)) return code(trimmed)
    val parts = trimmed.removePrefix("/").split(Regex("\\s+"))
    if (draft.provider == AccountEnrollmentProvider.IRCV3) {
        val target = parts.getOrNull(1)
        if (parts.size != 3 || !parts[0].equals("VERIFY", true) ||
            (target != draft.account && !(target == "*" && draft.nick == draft.account))
        ) {
            return null
        }
        return code(parts[2])
    }
    val command =
        when {
            parts.size == 6 && parts[0].equals("msg", true) && parts[1].equals("NickServ", true) -> parts.drop(2)
            parts.size == 4 -> parts
            else -> return null
        }
    if (!command[0].equals("VERIFY", true) || !command[1].equals("REGISTER", true) || command[2] != draft.account) return null
    return code(command[3])
}
