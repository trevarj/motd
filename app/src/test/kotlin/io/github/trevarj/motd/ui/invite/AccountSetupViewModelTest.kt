package io.github.trevarj.motd.ui.invite

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.lifecycle.viewModelScope
import io.github.trevarj.motd.data.db.NetworkEntity
import io.github.trevarj.motd.data.db.NetworkRole
import io.github.trevarj.motd.data.prefs.AccountEnrollmentDraft
import io.github.trevarj.motd.data.prefs.AccountEnrollmentPhase
import io.github.trevarj.motd.data.prefs.AccountEnrollmentProvider
import io.github.trevarj.motd.data.prefs.InviteEnrollmentStore
import io.github.trevarj.motd.data.repo.NetworkRepository
import io.github.trevarj.motd.irc.client.IrcClient
import io.github.trevarj.motd.irc.client.IrcClientConfig
import io.github.trevarj.motd.irc.event.IrcClientState
import io.github.trevarj.motd.irc.event.IrcEvent
import io.github.trevarj.motd.irc.transport.IrcTransport
import io.github.trevarj.motd.irc.transport.TransportFactory
import io.github.trevarj.motd.testing.NoopConnectionManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.consumeAsFlow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class AccountSetupViewModelTest {
    private lateinit var mainDispatcher: ExecutorCoroutineDispatcher

    @Before
    fun setUp() {
        mainDispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        Dispatchers.setMain(mainDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        mainDispatcher.close()
    }

    @Test
    fun chosenPasswordSurvivesRegistrationVerificationAndActivationForEveryProvider() =
        runTest {
            withContext(Dispatchers.Default) {
                AccountEnrollmentProvider.entries.forEach { provider ->
                    withFixture(provider) {
                        assertEquals("", vm.state.value.password)
                        vm.editEmail(EMAIL)
                        vm.editPassword(CHOSEN_PASSWORD)
                        vm.submit()

                        assertRegistration(CHOSEN_PASSWORD)
                        acceptRegistration()
                        awaitPhase(AccountSetupPhase.VERIFY)
                        assertEquals(CHOSEN_PASSWORD, enrollment.accountDraft(NETWORK_ID)?.password)
                        assertEquals(AccountEnrollmentPhase.AWAITING_VERIFICATION, enrollment.accountDraft(NETWORK_ID)?.phase)
                        completeVerification(CHOSEN_PASSWORD)
                        assertActivated(CHOSEN_PASSWORD)
                    }
                }
            }
        }

    @Test
    fun invalidPasswordsHaveNoSideEffectsEvenWithEditedNick() =
        runTest {
            withContext(Dispatchers.Default) {
                AccountEnrollmentProvider.entries.forEach { provider ->
                    listOf(null, AccountEnrollmentPhase.PREPARED).forEach { draftPhase ->
                        withFixture(provider, draftPhase) {
                            val originalDraft = enrollment.accountDraft(NETWORK_ID)
                            val originalNetwork = networks.rows.value.single()
                            val originalLines = transport.sent.toList()
                            val invalid =
                                listOf("", "bad\u0000password", "bad\npassword", "bad\tpassword", "a".repeat(301)) +
                                    if (provider == AccountEnrollmentProvider.IRCV3) listOf("abc", "é".repeat(33)) else listOf("two words", "two\u2003words")
                            vm.editAccount("another-nick")
                            vm.editEmail(EMAIL)
                            invalid.forEach { password ->
                                vm.editPassword(password)
                                assertNull(vm.state.value.error)
                                assertEquals(password, vm.state.value.password)
                                vm.submit()

                                assertEquals(AccountSetupPhase.FAILED, vm.state.value.phase)
                                assertNotNull(vm.state.value.error)
                                assertEquals(originalDraft, enrollment.accountDraft(NETWORK_ID))
                                assertEquals(originalNetwork, networks.rows.value.single())
                                assertTrue(networks.updates.isEmpty())
                                assertEquals(0, connections.connectCalls.get())
                                assertEquals(originalLines, transport.sent.toList())
                            }
                        }
                    }
                }
            }
        }

    @Test
    fun preparedDraftResumesUnchangedCredentialsForEveryProvider() =
        runTest {
            withContext(Dispatchers.Default) {
                AccountEnrollmentProvider.entries.forEach { provider ->
                    withFixture(provider, AccountEnrollmentPhase.PREPARED) {
                        assertEquals(OLD_GENERATED_PASSWORD, vm.state.value.password)
                        vm.submit()
                        assertRegistration(OLD_GENERATED_PASSWORD)
                        rejectAccountExists()
                        if (provider != AccountEnrollmentProvider.IRCV3) {
                            awaitPhase(AccountSetupPhase.VERIFY)
                            completeVerification(OLD_GENERATED_PASSWORD)
                        }
                        assertActivated(OLD_GENERATED_PASSWORD)
                    }
                }
            }
        }

    @Test
    fun editedPreparedPasswordDoesNotRecoverAccountExistsForEveryProvider() =
        runTest {
            withContext(Dispatchers.Default) {
                AccountEnrollmentProvider.entries.forEach { provider ->
                    withFixture(provider, AccountEnrollmentPhase.PREPARED) {
                        vm.editPassword(CHOSEN_PASSWORD)
                        vm.submit()
                        assertRegistration(CHOSEN_PASSWORD)
                        rejectAccountExists()
                        awaitPhase(AccountSetupPhase.FAILED)

                        assertEquals(CHOSEN_PASSWORD, enrollment.accountDraft(NETWORK_ID)?.password)
                        assertEquals(AccountEnrollmentPhase.PREPARED, enrollment.accountDraft(NETWORK_ID)?.phase)
                        assertTrue(networks.updates.isEmpty())
                        assertEquals(0, connections.connectCalls.get())
                        assertEquals(
                            "NONE",
                            networks.rows.value
                                .single()
                                .saslMechanism,
                        )
                        assertNull(
                            networks.rows.value
                                .single()
                                .nickServPassword,
                        )
                        assertEquals(1, registrationLines().size)
                    }
                }
            }
        }

    @Test
    fun awaitingVerificationRestoresGeneratedCredentialsWithoutRegisteringForEveryProvider() =
        runTest {
            withContext(Dispatchers.Default) {
                AccountEnrollmentProvider.entries.forEach { provider ->
                    withFixture(provider, AccountEnrollmentPhase.AWAITING_VERIFICATION) {
                        assertEquals(AccountSetupPhase.VERIFY, vm.state.value.phase)
                        assertEquals("alice", vm.state.value.account)
                        assertEquals(EMAIL, vm.state.value.email)
                        assertEquals(OLD_GENERATED_PASSWORD, vm.state.value.password)
                        assertTrue(registrationLines().isEmpty())
                        assertTrue(networks.updates.isEmpty())
                        assertEquals(0, connections.connectCalls.get())

                        completeVerification(OLD_GENERATED_PASSWORD)
                        assertActivated(OLD_GENERATED_PASSWORD)
                        assertTrue(registrationLines().isEmpty())
                    }
                }
            }
        }

    @Test
    fun activatingDraftRestoresSavedCredentialsWithoutRegisteringForEveryProvider() =
        runTest {
            withContext(Dispatchers.Default) {
                AccountEnrollmentProvider.entries.forEach { provider ->
                    withFixture(provider, AccountEnrollmentPhase.ACTIVATING) {
                        if (provider == AccountEnrollmentProvider.OFTC) confirmOftcVerification(OLD_GENERATED_PASSWORD)
                        assertActivated(OLD_GENERATED_PASSWORD)
                        assertEquals(OLD_GENERATED_PASSWORD, vm.state.value.password)
                        assertTrue(registrationLines().isEmpty())
                    }
                }
            }
        }

    @Test
    fun ircv3SubmissionPreservesLeadingAndTrailingPasswordSpaces() =
        runTest {
            withContext(Dispatchers.Default) {
                withFixture(AccountEnrollmentProvider.IRCV3) {
                    val password = "  $CHOSEN_PASSWORD  "
                    vm.editEmail(EMAIL)
                    vm.editPassword(password)
                    vm.submit()
                    assertRegistration(password)
                    acceptRegistration()
                    awaitPhase(AccountSetupPhase.VERIFY)
                    completeVerification(password)
                    assertActivated(password)
                }
            }
        }

    @Test
    fun earlyEnrollmentUsesOneClientAndPreservesCurrentNickForCustomAccount() =
        runTest {
            withContext(Dispatchers.Default) {
                withFixture(AccountEnrollmentProvider.IRCV3, early = true) {
                    assertEquals("alice", vm.state.value.account)
                    assertEquals(1, connections.dialCount.value)
                    assertEquals(0, connections.connectCalls.get())
                    assertTrue(transport.sent.none { it == "CAP END" })
                    vm.editAccount("custom.account")
                    vm.editEmail(EMAIL)
                    vm.editPassword(CHOSEN_PASSWORD)
                    vm.init(networkId)
                    assertEquals("custom.account", vm.state.value.account)
                    assertEquals(EMAIL, vm.state.value.email)
                    assertEquals(CHOSEN_PASSWORD, vm.state.value.password)
                    vm.submit()

                    assertEquals("REGISTER custom.account $EMAIL $CHOSEN_PASSWORD", transport.awaitCommand("REGISTER"))
                    transport.feed(":srv REGISTER VERIFICATION_REQUIRED custom.account :check email")
                    awaitPhase(AccountSetupPhase.VERIFY)
                    assertEquals("alice", enrollment.accountDraft(NETWORK_ID)?.nick)
                    vm.editVerification("test-code")
                    vm.init(networkId)
                    assertEquals("test-code", vm.state.value.verification)
                    assertEquals(false, vm.consumeCompletion(networkId))
                    vm.verify()
                    assertEquals("VERIFY custom.account test-code", transport.awaitCommand("VERIFY"))
                    assertTrue(transport.sent.none { it == "CAP END" })
                    assertEquals(1, connections.dialCount.value)
                    assertEquals(0, connections.connectCalls.get())
                    transport.feed(":srv VERIFY SUCCESS custom.account :done")

                    assertActivated(CHOSEN_PASSWORD, account = "custom.account")
                    vm.init(networkId)
                    assertEquals(false, vm.consumeCompletion(networkId + 1))
                    assertTrue(vm.consumeCompletion(networkId))
                    vm.init(networkId)
                    assertEquals(false, vm.consumeCompletion(networkId))
                    assertEquals(
                        "alice",
                        networks.rows.value
                            .single()
                            .username,
                    )
                    assertTrue(connections.released.value)
                }
            }
        }

    @Test
    fun retryAfterLostRegisterResponseDoesNotReplayDraftAndBackReleasesSetupConnection() =
        runTest {
            withContext(Dispatchers.Default) {
                withFixture(AccountEnrollmentProvider.IRCV3, early = true) {
                    vm.editEmail(EMAIL)
                    vm.editPassword(CHOSEN_PASSWORD)
                    vm.submit()
                    assertRegistration(CHOSEN_PASSWORD)
                    val firstTransport = transport
                    firstTransport.close()
                    awaitPhase(AccountSetupPhase.FAILED)
                    assertTrue(vm.state.value.needsReconnect)
                    vm.retry()
                    withTimeout(5_000) { connections.dialCount.first { it == 2 } }
                    negotiate(early = true)
                    awaitPhase(AccountSetupPhase.FORM)
                    assertEquals(CHOSEN_PASSWORD, vm.state.value.password)
                    assertEquals(AccountEnrollmentPhase.PREPARED, enrollment.accountDraft(NETWORK_ID)?.phase)
                    assertTrue(registrationLines().isEmpty())
                    assertEquals(0, connections.connectCalls.get())

                    vm.leave()
                    withTimeout(5_000) { connections.released.first { it } }
                    assertEquals(0, connections.connectCalls.get())
                }
            }
        }

    @Test
    fun oftcNicknameChangeUsesOrdinaryConnectionThatDeliversLateNickServNotice() =
        runTest {
            withContext(Dispatchers.Default) {
                withFixture(AccountEnrollmentProvider.OFTC) {
                    vm.editAccount("newnick")
                    vm.editEmail(EMAIL)
                    vm.editPassword(CHOSEN_PASSWORD)
                    vm.submit()
                    withTimeout(5_000) { connections.ordinaryDials.first { it == 1 } }
                    negotiate(early = false, nick = "newnick")

                    assertEquals("PRIVMSG NickServ :REGISTER $CHOSEN_PASSWORD $EMAIL", transport.awaitCommand("PRIVMSG NickServ :REGISTER"))
                    nickServReply("Registration accepted.", nick = "newnick")
                    awaitPhase(AccountSetupPhase.VERIFY)
                    assertNull(vm.state.value.verificationUrl)
                    assertEquals(
                        "newnick",
                        networks.rows.value
                            .single()
                            .nick,
                    )
                    assertEquals(0, connections.dialCount.value)

                    val notice = "Visit https://verify.oftc.net/account/token to continue."
                    nickServReply(notice, nick = "newnick")
                    val ordinary = requireNotNull(connections.clientFor(NETWORK_ID))
                    withTimeout(5_000) {
                        ordinary.criticalEvents
                            .receiveAsFlow()
                            .filterIsInstance<IrcEvent.ChatMessage>()
                            .first { it.text == notice }
                    }
                }
            }
        }

    @Test
    fun oftcReverifyDisconnectOffersRetryWithoutResendingCredentials() =
        runTest {
            withContext(Dispatchers.Default) {
                withFixture(AccountEnrollmentProvider.OFTC, AccountEnrollmentPhase.AWAITING_VERIFICATION) {
                    vm.requestOftcVerification()
                    transport.awaitCommand("PRIVMSG NickServ :IDENTIFY")
                    nickServReply("You are now identified for alice.")
                    assertEquals("PRIVMSG NickServ REVERIFY", transport.awaitCommand("PRIVMSG NickServ"))
                    transport.close()
                    awaitPhase(AccountSetupPhase.VERIFY)
                    assertTrue(vm.state.value.needsReconnect)

                    vm.retry()
                    withTimeout(5_000) { connections.ordinaryDials.first { it == 1 } }
                    negotiate(early = false)
                    awaitPhase(AccountSetupPhase.VERIFY)
                    assertEquals(false, vm.state.value.needsReconnect)
                    assertEquals(AccountEnrollmentPhase.AWAITING_VERIFICATION, enrollment.accountDraft(NETWORK_ID)?.phase)
                    assertTrue(transport.sent.none { it.startsWith("PRIVMSG NickServ ") })
                    assertEquals(0, connections.dialCount.value)
                }
            }
        }

    private suspend fun withFixture(
        provider: AccountEnrollmentProvider,
        draftPhase: AccountEnrollmentPhase? = null,
        early: Boolean = false,
        block: suspend Fixture.() -> Unit,
    ) {
        val fixture = Fixture(provider, draftPhase, early)
        try {
            fixture.start()
            fixture.block()
        } finally {
            fixture.close()
        }
    }

    private class Fixture(
        val provider: AccountEnrollmentProvider,
        private val draftPhase: AccountEnrollmentPhase?,
        private val early: Boolean,
    ) {
        val networkId = NETWORK_ID
        val enrollment =
            InviteEnrollmentStore.fromDataStore(
                object : DataStore<Preferences> {
                    private val lock = Mutex()
                    override val data = MutableStateFlow(emptyPreferences())

                    override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
                        lock.withLock {
                            transform(data.value).also { data.value = it }
                        }
                },
            )

        @Volatile
        var transport = RecordingTransport()
            private set

        private val clientScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        private val connectionScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        private val host =
            when (provider) {
                AccountEnrollmentProvider.IRCV3 -> "irc.example"
                AccountEnrollmentProvider.LIBERA -> "irc.libera.chat"
                AccountEnrollmentProvider.OFTC -> "irc.oftc.net"
            }
        val networks =
            FakeNetworks(
                NetworkEntity(
                    id = NETWORK_ID,
                    name = "Test network",
                    role = NetworkRole.DIRECT,
                    host = host,
                    port = 6697,
                    tls = true,
                    nick = "alice",
                    username = "alice",
                    realname = "Alice",
                    saslMechanism = if (draftPhase == AccountEnrollmentPhase.ACTIVATING && provider != AccountEnrollmentProvider.OFTC) "PLAIN" else "NONE",
                    saslUser = if (draftPhase == AccountEnrollmentPhase.ACTIVATING && provider != AccountEnrollmentProvider.OFTC) "alice" else null,
                    saslPassword = if (draftPhase == AccountEnrollmentPhase.ACTIVATING && provider != AccountEnrollmentProvider.OFTC) OLD_GENERATED_PASSWORD else null,
                ),
            )

        private fun buildClient(nick: String = "alice"): IrcClient {
            val socket = transport
            return IrcClient(
                IrcClientConfig(host, 6697, true, nick, "alice", "Alice"),
                TransportFactory { _, _, _, _, _ -> socket },
                clientScope,
                holdForAccountRegistration = early,
            )
        }

        private val client = buildClient()
        val connections =
            FakeConnections(client, networks, connectionScope, early) { nick ->
                transport = RecordingTransport()
                buildClient(nick ?: "alice")
            }
        val vm = AccountSetupViewModel(networks, connections, enrollment)

        suspend fun start() {
            enrollment.clearNetwork(NETWORK_ID)
            if (draftPhase != null) {
                enrollment.putAccountDraft(AccountEnrollmentDraft(NETWORK_ID, provider, "alice", EMAIL, OLD_GENERATED_PASSWORD, draftPhase))
            }
            if (early) {
                connections.states.value = mapOf(NETWORK_ID to IrcClientState.Failed("Account required", fatal = true, canRegisterAccount = true))
                vm.init(NETWORK_ID)
                withTimeout(5_000) { connections.dialCount.first { it == 1 } }
                negotiate(early = true)
                awaitPhase(AccountSetupPhase.FORM)
                return
            }
            client.start()
            negotiate(early = false)
            val ready = withTimeout(5_000) { client.state.first { it is IrcClientState.Ready } }
            connections.states.value = mapOf(NETWORK_ID to ready)
            vm.init(NETWORK_ID)
            withTimeout(5_000) { vm.state.first { it.provider != null } }
        }

        suspend fun negotiate(
            early: Boolean,
            nick: String = "alice",
        ) {
            transport.awaitCommand("CAP LS")
            val caps =
                "batch message-tags server-time" +
                    if (provider == AccountEnrollmentProvider.IRCV3) {
                        " draft/account-registration=email-required,min-password-length=4,max-password-length=64" +
                            (if (early) ",before-connect,custom-account-name" else "") + " standard-replies"
                    } else {
                        ""
                    }
            transport.feed(":srv CAP * LS :$caps")
            transport.awaitCommand("CAP REQ")
            transport.feed(":srv CAP $nick ACK :${caps.split(' ').joinToString(" ") { it.substringBefore('=') }}")
            if (!early) {
                transport.feed(":srv 005 $nick CHANTYPES=# CASEMAPPING=rfc1459 :supported")
                transport.feed(":srv 001 $nick :Welcome")
            }
        }

        suspend fun assertRegistration(password: String) {
            val expected =
                if (provider == AccountEnrollmentProvider.IRCV3) {
                    "REGISTER * $EMAIL ${if (' ' in password) ":" else ""}$password"
                } else {
                    "PRIVMSG NickServ :REGISTER $password $EMAIL"
                }
            assertEquals(expected, transport.awaitCommand(if (provider == AccountEnrollmentProvider.IRCV3) "REGISTER" else "PRIVMSG NickServ :REGISTER"))
            assertEquals(
                AccountEnrollmentDraft(NETWORK_ID, provider, "alice", EMAIL, password, nick = "alice".takeIf { provider == AccountEnrollmentProvider.IRCV3 }),
                enrollment.accountDraft(NETWORK_ID),
            )
        }

        suspend fun acceptRegistration() {
            when (provider) {
                AccountEnrollmentProvider.IRCV3 -> transport.feed(":srv REGISTER VERIFICATION_REQUIRED alice :check email")
                AccountEnrollmentProvider.LIBERA -> nickServReply("An email containing nickname activation instructions has been sent.")
                AccountEnrollmentProvider.OFTC -> nickServReply("Visit https://verify.oftc.net/account/token to continue.")
            }
        }

        suspend fun rejectAccountExists() {
            if (provider == AccountEnrollmentProvider.IRCV3) {
                transport.feed(":srv FAIL REGISTER ACCOUNT_EXISTS alice :already exists")
            } else {
                nickServReply("The nickname alice is already registered.")
            }
        }

        suspend fun completeVerification(password: String) {
            vm.editVerification("test-code")
            vm.verify()
            when (provider) {
                AccountEnrollmentProvider.IRCV3 -> {
                    assertEquals("VERIFY alice test-code", transport.awaitCommand("VERIFY"))
                    transport.feed(":srv VERIFY SUCCESS alice :done")
                }

                AccountEnrollmentProvider.LIBERA -> {
                    assertEquals("PRIVMSG NickServ :VERIFY REGISTER alice test-code", transport.awaitCommand("PRIVMSG NickServ :VERIFY"))
                    nickServReply("alice has now been verified.")
                }

                AccountEnrollmentProvider.OFTC -> {
                    confirmOftcVerification(password)
                }
            }
        }

        suspend fun confirmOftcVerification(password: String) {
            assertEquals("PRIVMSG NickServ :IDENTIFY $password alice", transport.awaitCommand("PRIVMSG NickServ :IDENTIFY"))
            nickServReply("You are now identified for alice.")
            assertEquals("PRIVMSG NickServ :INFO alice", transport.awaitCommand("PRIVMSG NickServ :INFO"))
            nickServReply("Email address: $EMAIL (verified)")
        }

        suspend fun assertActivated(
            password: String,
            account: String = "alice",
        ) {
            awaitPhase(AccountSetupPhase.SUCCESS)
            val network = networks.rows.value.single()
            assertEquals("alice", network.nick)
            if (provider == AccountEnrollmentProvider.OFTC) {
                assertEquals(password, network.nickServPassword)
                assertEquals("PASSWORD_NICK", network.nickServIdentifySyntax)
                assertEquals("NONE", network.saslMechanism)
                assertNull(network.saslPassword)
                assertEquals(0, connections.connectCalls.get())
            } else {
                assertEquals(password, network.saslPassword)
                assertEquals(account, network.saslUser)
                assertEquals("PLAIN", network.saslMechanism)
                assertNull(network.nickServPassword)
                assertEquals(1, connections.connectCalls.get())
            }
            assertNull(enrollment.accountDraft(NETWORK_ID))
        }

        fun registrationLines(): List<String> = transport.sent.filter { it.startsWith("REGISTER ") || it.startsWith("PRIVMSG NickServ :REGISTER ") }

        suspend fun awaitPhase(phase: AccountSetupPhase) {
            withTimeout(5_000) { vm.state.first { it.phase == phase } }
        }

        suspend fun nickServReply(
            text: String,
            nick: String = "alice",
        ) {
            transport.feed(":NickServ!service@localhost NOTICE $nick :$text")
        }

        fun close() {
            vm.viewModelScope.cancel()
            connectionScope.cancel()
            connections.clientFor(NETWORK_ID)?.stop()
            client.stop()
            clientScope.cancel()
        }
    }

    internal class FakeConnections(
        client: IrcClient,
        private val networks: FakeNetworks,
        private val scope: CoroutineScope,
        private val early: Boolean,
        private val newClient: (String?) -> IrcClient,
    ) : NoopConnectionManager() {
        val connectCalls = AtomicInteger()
        val dialCount = MutableStateFlow(0)
        val ordinaryDials = MutableStateFlow(0)
        val released = MutableStateFlow(false)
        private var ownedClient: IrcClient? = null

        @Volatile
        private var ordinaryClient = client.takeUnless { early }

        private var held = false
        private var deferredConnect = false

        override fun clientFor(networkId: Long): IrcClient? = ordinaryClient

        override suspend fun withAccountRegistration(
            networkId: Long,
            block: suspend (dial: suspend (nick: String?) -> IrcClient) -> Unit,
        ) {
            check(early)
            held = true
            try {
                block { nick ->
                    ownedClient?.stop()
                    newClient(nick).also {
                        ownedClient = it
                        it.start()
                        dialCount.update { count -> count + 1 }
                    }
                }
            } finally {
                ownedClient?.stop()
                ownedClient = null
                held = false
                released.value = true
                if (deferredConnect) connect(networkId)
            }
        }

        override suspend fun connect(networkId: Long) {
            if (held) {
                deferredConnect = true
                return
            }
            connectCalls.incrementAndGet()
            states.value = mapOf(networkId to IrcClientState.Connecting)
            val row = networks.rows.value.single()
            if (!early && row.saslMechanism == "NONE") {
                ordinaryClient?.stop()
                val next = newClient(row.nick)
                ordinaryClient = next
                next.start()
                scope.launch { next.state.collect { states.value = mapOf(networkId to it) } }
                ordinaryDials.update { it + 1 }
                return
            }
            // Queue Ready on the same dispatcher after activation begins waiting on Connecting.
            scope.launch {
                states.value =
                    mapOf(
                        networkId to
                            IrcClientState.Ready(
                                networks.rows.value
                                    .single()
                                    .nick,
                                emptySet(),
                                emptyMap(),
                            ),
                    )
            }
        }
    }

    internal class FakeNetworks(
        initial: NetworkEntity,
    ) : NetworkRepository {
        val rows = MutableStateFlow(listOf(initial))
        val updates = CopyOnWriteArrayList<NetworkEntity>()

        override fun observeNetworks(): Flow<List<NetworkEntity>> = rows

        override suspend fun addNetwork(
            n: NetworkEntity,
            requireNew: Boolean,
        ): Long = error("Unexpected network creation")

        override suspend fun updateNetwork(n: NetworkEntity) {
            updates += n
            rows.value = listOf(n)
        }

        override suspend fun deleteNetwork(id: Long) = error("Unexpected network deletion")

        override suspend fun reorderNetworks(orderedIds: List<Long>) = Unit

        override suspend fun networkById(id: Long): NetworkEntity? = rows.value.singleOrNull { it.id == id }

        override suspend fun childrenOf(rootId: Long): List<NetworkEntity> = emptyList()
    }

    internal class RecordingTransport : IrcTransport {
        private val inbound = Channel<String>(Channel.UNLIMITED)
        private val writes = Channel<String>(Channel.UNLIMITED)
        val sent = CopyOnWriteArrayList<String>()

        @Volatile
        private var connected = false

        override val isSecure: Boolean
            get() = connected

        override suspend fun connect() {
            connected = true
        }

        override val incoming = inbound.consumeAsFlow()

        override suspend fun send(line: String) {
            sent += line
            writes.send(line)
        }

        override suspend fun close() {
            connected = false
            inbound.close()
            writes.close()
        }

        suspend fun feed(line: String) {
            inbound.send(line)
        }

        suspend fun awaitCommand(command: String): String =
            withTimeout(5_000) {
                writes.receiveAsFlow().first { it == command || it.startsWith("$command ") }
            }
    }

    private companion object {
        const val NETWORK_ID = 42L
        const val EMAIL = "a@example.org"

        // Fake credentials used only with the local recording transport.
        const val CHOSEN_PASSWORD = "Chosen-Secret-42!"
        const val OLD_GENERATED_PASSWORD = "TZXQEkCWp2wy4K2hnVxMu7XDbIV9LWca"
    }
}
