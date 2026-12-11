package io.github.trevarj.motd.ui.settings.bouncer

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.github.trevarj.motd.R
import io.github.trevarj.motd.bouncer.BouncerServCapabilities
import io.github.trevarj.motd.bouncer.BouncerServClient
import io.github.trevarj.motd.bouncer.BouncerServClientImpl
import io.github.trevarj.motd.bouncer.BouncerServCommand
import io.github.trevarj.motd.bouncer.BouncerServResult
import io.github.trevarj.motd.bouncer.ConnectionBouncerServSessionProvider
import io.github.trevarj.motd.data.db.BufferEntity
import io.github.trevarj.motd.data.db.BufferType
import io.github.trevarj.motd.data.db.MotdDatabase
import io.github.trevarj.motd.data.db.NetworkEntity
import io.github.trevarj.motd.data.db.NetworkRole
import io.github.trevarj.motd.data.repo.ChatFolderRepository
import io.github.trevarj.motd.data.repo.NetworkRepository
import io.github.trevarj.motd.data.repo.NetworkRepositoryImpl
import io.github.trevarj.motd.data.sync.EventProcessor
import io.github.trevarj.motd.data.sync.MessageNotifier
import io.github.trevarj.motd.data.sync.TypingTrackerImpl
import io.github.trevarj.motd.irc.client.EventMapper
import io.github.trevarj.motd.irc.client.IrcClient
import io.github.trevarj.motd.irc.client.IrcClientConfig
import io.github.trevarj.motd.irc.event.IrcClientState
import io.github.trevarj.motd.irc.proto.IrcMessage
import io.github.trevarj.motd.irc.proto.Isupport
import io.github.trevarj.motd.irc.transport.IrcTransport
import io.github.trevarj.motd.irc.transport.TransportFactory
import io.github.trevarj.motd.testing.NoopConnectionManager
import io.github.trevarj.motd.ui.settings.SettingsMessage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.consumeAsFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class BouncerNetworksViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private lateinit var database: MotdDatabase

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        database =
            Room
                .inMemoryDatabaseBuilder(
                    ApplicationProvider.getApplicationContext<Context>(),
                    MotdDatabase::class.java,
                ).allowMainThreadQueries()
                .build()
    }

    @After
    fun tearDown() {
        database.close()
        Dispatchers.resetMain()
    }

    @Test
    fun `late root lookup cannot overwrite a ready connection state`() =
        runTest(dispatcher) {
            val root = rootNetwork()
            val lookupStarted = CompletableDeferred<Unit>()
            val releaseLookup = CompletableDeferred<Unit>()
            val repository =
                object : NetworkRepository {
                    override fun observeNetworks() = flowOf(listOf(root))

                    override suspend fun addNetwork(
                        n: NetworkEntity,
                        requireNew: Boolean,
                    ) = error("unused")

                    override suspend fun updateNetwork(n: NetworkEntity) = error("unused")

                    override suspend fun deleteNetwork(id: Long) = error("unused")

                    override suspend fun reorderNetworks(orderedIds: List<Long>) = error("unused")

                    override suspend fun networkById(id: Long): NetworkEntity {
                        lookupStarted.complete(Unit)
                        releaseLookup.await()
                        return root
                    }

                    override suspend fun childrenOf(rootId: Long) = emptyList<NetworkEntity>()
                }
            val ready = IrcClientState.Ready("motd", emptySet(), emptyMap())
            val connections = FakeConnectionManager(mapOf(root.id to ready))
            val viewModel =
                BouncerNetworksViewModel(
                    networkRepository = repository,
                    connectionManager = connections,
                    bouncerServ = FakeBouncerServClient,
                    messageDao = database.messageDao(),
                )

            viewModel.init(root.id)
            runCurrent()
            assertTrue(lookupStarted.isCompleted)
            assertTrue(viewModel.state.value.rootState is IrcClientState.Ready)

            releaseLookup.complete(Unit)
            runCurrent()

            assertEquals(root, viewModel.state.value.root)
            assertTrue(viewModel.state.value.rootState is IrcClientState.Ready)
        }

    @Test
    fun `losing administrator capability returns admin detail to overview`() =
        runTest(dispatcher) {
            val root = rootNetwork()
            val repository =
                object : NetworkRepository {
                    override fun observeNetworks() = flowOf(listOf(root))

                    override suspend fun addNetwork(
                        n: NetworkEntity,
                        requireNew: Boolean,
                    ) = error("unused")

                    override suspend fun updateNetwork(n: NetworkEntity) = error("unused")

                    override suspend fun deleteNetwork(id: Long) = error("unused")

                    override suspend fun reorderNetworks(orderedIds: List<Long>) = error("unused")

                    override suspend fun networkById(id: Long) = root

                    override suspend fun childrenOf(rootId: Long) = emptyList<NetworkEntity>()
                }
            var capabilities = BouncerServCapabilities(setOf("server status"), verified = true)
            val serv =
                object : BouncerServClient by FakeBouncerServClient {
                    override suspend fun probe(rootNetworkId: Long) = capabilities
                }
            val viewModel =
                BouncerNetworksViewModel(
                    networkRepository = repository,
                    connectionManager =
                        FakeConnectionManager(
                            mapOf(root.id to IrcClientState.Ready("motd", emptySet(), emptyMap())),
                        ),
                    bouncerServ = serv,
                    messageDao = database.messageDao(),
                )

            viewModel.init(root.id)
            runCurrent()
            assertTrue(viewModel.state.value.capabilities.administrator)
            viewModel.selectTab(BouncerControlTab.ADMIN)
            capabilities = BouncerServCapabilities(setOf("network create"), verified = true)
            viewModel.probeCapabilities()
            runCurrent()

            assertEquals(BouncerControlTab.OVERVIEW, viewModel.state.value.selectedTab)
            assertTrue(!viewModel.state.value.capabilities.administrator)
        }

    @Test
    fun `soju deletion only removes the exact mirror after a current structured acknowledgement`() =
        runTest(dispatcher) {
            val root = rootNetwork()
            val child = root.copy(id = 2L, role = NetworkRole.BOUNCER_CHILD, parentId = root.id, bouncerNetId = "42", hiddenLocally = true)
            val other = child.copy(id = 3L, bouncerNetId = "43", hiddenLocally = false)
            val children = mutableListOf(child, other)
            var storedRoot: NetworkEntity? = root
            val repository =
                object : NetworkRepository {
                    override fun observeNetworks() = flowOf(listOf(root))

                    override suspend fun addNetwork(
                        n: NetworkEntity,
                        requireNew: Boolean,
                    ) = error("unused")

                    override suspend fun updateNetwork(n: NetworkEntity) = error("unused")

                    override suspend fun deleteNetwork(id: Long) {
                        children.removeAll { it.id == id }
                    }

                    override suspend fun reorderNetworks(orderedIds: List<Long>) = error("unused")

                    override suspend fun networkById(id: Long) = storedRoot

                    override suspend fun childrenOf(rootId: Long) = children.filter { it.parentId == rootId }
                }
            val transport = SojuTransport()
            val client = readyClient(transport)
            val connections = FakeConnectionManager(mapOf(root.id to client.state.value))
            connections.client = client
            val service = BouncerServClientImpl(ConnectionBouncerServSessionProvider(connections))
            val viewModel =
                BouncerNetworksViewModel(
                    networkRepository = repository,
                    connectionManager = connections,
                    bouncerServ =
                        object : BouncerServClient by service {
                            override suspend fun probe(rootNetworkId: Long) = BouncerServCapabilities()
                        },
                    messageDao = database.messageDao(),
                )
            viewModel.init(root.id)
            runCurrent()
            advanceTimeBy(5_001)
            runCurrent()
            val row =
                viewModel.state.value.rows
                    .single()
            assertEquals(child.id, row.childNetworkId)
            assertEquals(false, row.shownInMotd)

            storedRoot = null
            viewModel.deleteFromBouncer(row)
            runCurrent()
            assertEquals(emptyList<String>(), transport.deletions)
            assertEquals(listOf(child, other), children)
            storedRoot = root

            viewModel.deleteFromBouncer(row)
            runCurrent()
            transport.feed(":soju FAIL BOUNCER INVALID_NETID DELNETWORK 42 :Invalid network ID")
            runCurrent()
            val rejection = viewModel.state.value.error as SettingsMessage.Resource
            assertEquals(R.string.bouncer_delete_rejected, rejection.id)
            assertTrue(rejection.argument.orEmpty().contains("rejected"))
            assertEquals(listOf(child, other), children)

            viewModel.deleteFromBouncer(row)
            runCurrent()
            transport.feed(":BouncerServ!service@soju PRIVMSG motd :error: could not delete network")
            transport.feed(":BouncerServ!service@soju PRIVMSG motd :deleted network \"OFTC\"")
            transport.feed(":soju BOUNCER DELNETWORK 43")
            transport.feed("@draft/chathistory-context=1 :soju BOUNCER DELNETWORK 42")
            transport.feed(":soju BOUNCER NETWORK 42 name=OFTC")
            runCurrent()
            assertTrue(viewModel.state.value.commandBusy)
            advanceTimeBy(5_001)
            runCurrent()
            assertEquals(SettingsMessage.Resource(R.string.bouncer_delete_unconfirmed), viewModel.state.value.error)
            assertEquals(listOf(child, other), children)

            viewModel.deleteFromBouncer(row)
            runCurrent()
            val replacement = SojuTransport()
            connections.client = readyClient(replacement)
            transport.feed(":soju BOUNCER DELNETWORK 42")
            runCurrent()
            assertEquals(SettingsMessage.Resource(R.string.bouncer_delete_disconnected), viewModel.state.value.error)
            assertEquals(listOf(child, other), children)

            viewModel.deleteFromBouncer(row)
            runCurrent()
            assertEquals(emptyList<String>(), replacement.deletions)
            assertEquals(listOf(child, other), children)

            viewModel.refresh()
            runCurrent()
            advanceTimeBy(5_001)
            runCurrent()
            val currentRow =
                viewModel.state.value.rows
                    .single()
            assertTrue(row != currentRow)
            viewModel.deleteFromBouncer(row)
            runCurrent()
            assertEquals(emptyList<String>(), replacement.deletions)

            replacement.failListing = true
            viewModel.refresh()
            runCurrent()
            assertTrue(viewModel.state.value.listingFailed)
            viewModel.deleteFromBouncer(currentRow)
            runCurrent()
            assertEquals(emptyList<String>(), replacement.deletions)
            assertEquals(listOf(child, other), children)

            replacement.failListing = false
            viewModel.refresh()
            runCurrent()
            advanceTimeBy(5_001)
            runCurrent()
            replacement.acknowledgeDeletion = true
            viewModel.deleteFromBouncer(
                viewModel.state.value.rows
                    .single(),
            )
            runCurrent()
            assertEquals(listOf("42"), replacement.deletions)
            assertEquals(listOf(other), children)
            assertEquals(SettingsMessage.Resource(R.string.bouncer_delete_completed), viewModel.state.value.notice)
        }

    @Test
    fun `local visibility keeps network ids chats and folder assignments`() =
        runTest(dispatcher) {
            val networkDao = database.networkDao()
            val root = rootNetwork()
            networkDao.insert(root)
            val firstId =
                networkDao.insert(
                    root.copy(
                        id = 0,
                        role = NetworkRole.BOUNCER_CHILD,
                        parentId = root.id,
                        bouncerNetId = "42",
                        hiddenLocally = true,
                        autoConnect = false,
                    ),
                )
            val repository = NetworkRepositoryImpl(networkDao)
            val transport = SojuTransport()
            val client = readyClient(transport)
            transport.feed(":soju BOUNCER NETWORK 43 name=Libera")
            runCurrent()
            val connections = FakeConnectionManager(emptyMap()).apply { this.client = client }
            val viewModel = BouncerNetworksViewModel(repository, connections, FakeBouncerServClient, database.messageDao())
            viewModel.init(root.id, importAllByDefault = true)
            viewModel.state.first { it.root != null }
            connections.connectionStates.value = mapOf(root.id to client.state.value)
            val loaded = viewModel.state.first { it.listingLoaded }
            val initialRows = loaded.rows.associateBy { it.netId }
            assertEquals(firstId, initialRows.getValue("42").childNetworkId)
            assertEquals(false, initialRows.getValue("42").shownInMotd)
            val secondId = checkNotNull(initialRows.getValue("43").childNetworkId)
            val childIds = mapOf("42" to firstId, "43" to secondId)

            val buffers = database.bufferDao()
            val channelId =
                buffers.insert(BufferEntity(networkId = firstId, name = "#room", displayName = "#room", type = BufferType.CHANNEL, joined = true))
            val dmId = buffers.insert(BufferEntity(networkId = secondId, name = "alice", displayName = "Alice", type = BufferType.QUERY))
            val folders = ChatFolderRepository(database)
            val channelFolder = folders.create("Channels")
            val dmFolder = folders.create("DMs")
            folders.assign(listOf(channelId), channelFolder)
            folders.assign(listOf(dmId), dmFolder)
            val assignments = mapOf(channelId to channelFolder, dmId to dmFolder)
            val chatNetworks = mapOf(channelId to firstId, dmId to secondId)

            suspend fun assertVisibility(vararg visibleIds: Long) {
                val visible = visibleIds.toSet()
                val rows = viewModel.state.value.rows
                assertEquals(childIds, rows.associate { it.netId to it.childNetworkId })
                assertEquals(visible, rows.filter { it.shownInMotd }.map { it.childNetworkId }.toSet())
                val networks = repository.observeNetworks().first()
                assertEquals(visible + root.id, networks.map { it.id }.toSet())
                assertEquals(assignments.filterKeys { chatNetworks.getValue(it) in visible }, buffers.observeChatList().first().associate { it.bufferId to it.folderId })
                assertEquals(channelFolder, buffers.observeById(channelId)?.folderId)
                assertEquals(dmFolder, buffers.observeById(dmId)?.folderId)
            }

            fun firstRow(): BouncerNetRow {
                val rows = viewModel.state.value.rows
                return rows.single { it.netId == "42" }
            }

            assertVisibility(secondId)
            viewModel.setNetworkShown(firstRow(), true).join()
            assertVisibility(firstId, secondId)
            viewModel.setNetworkShown(firstRow(), false).join()
            assertVisibility(secondId)
            viewModel.refresh().join()
            assertVisibility(secondId)
            viewModel.setNetworkShown(firstRow(), true).join()
            assertVisibility(firstId, secondId)
            viewModel.setAllShown(false).join()
            assertVisibility()
            viewModel.setAllShown(true).join()
            assertVisibility(firstId, secondId)
            assertEquals(false, repository.networkById(firstId)?.autoConnect)
            assertEquals(true, repository.networkById(secondId)?.autoConnect)
        }

    @Test
    fun `only an exact deletion notification removes stored child history`() =
        runTest(dispatcher) {
            val rootId = database.networkDao().insert(rootNetwork())
            val childId =
                database.networkDao().insert(
                    rootNetwork().copy(id = 0, role = NetworkRole.BOUNCER_CHILD, parentId = rootId, bouncerNetId = "42"),
                )
            val bufferId = database.bufferDao().insert(BufferEntity(networkId = childId, name = "#room", displayName = "#room", type = BufferType.CHANNEL))
            val processor = EventProcessor(database, TypingTrackerImpl(), MessageNotifier.Noop)
            processor.onRegistered(childId, "motd", mapOf("CHANTYPES" to "#"))
            val mapper = EventMapper({ "motd" }, { Isupport() })
            processor.process(childId, checkNotNull(mapper.map(IrcMessage.parse(":alice!user@host PRIVMSG #room :retained history"))))
            assertEquals(1, database.messageDao().countForBuffer(bufferId))
            NetworkRepositoryImpl(database.networkDao()).setBouncerChildShown(childId, shown = false)

            val malformed =
                listOf(
                    ":soju BOUNCER NETWORK 42",
                    ":soju BOUNCER NETWORK 42 :",
                    ":soju BOUNCER NETWORK 42 : ",
                    ":soju BOUNCER NETWORK 42 ;;;",
                    ":soju BOUNCER NETWORK 42 * unexpected",
                )
            for (wire in malformed) {
                processor.process(rootId, checkNotNull(mapper.map(IrcMessage.parse(wire))))
                val storedChild =
                    database
                        .networkDao()
                        .childrenOf(rootId)
                        .single()
                assertEquals(childId, storedChild.id)
                assertEquals(1, database.messageDao().countForBuffer(bufferId))
            }

            processor.process(rootId, checkNotNull(mapper.map(IrcMessage.parse(":soju BOUNCER NETWORK 42 *"))))
            assertTrue(database.networkDao().childrenOf(rootId).isEmpty())
            assertEquals(0, database.messageDao().countForBuffer(bufferId))
        }

    private suspend fun TestScope.readyClient(transport: SojuTransport): IrcClient {
        val client =
            IrcClient(
                IrcClientConfig("irc.example", 6697, true, "motd", "motd", "motd"),
                TransportFactory { _, _, _, _, _ -> transport },
                backgroundScope,
            )
        client.start()
        runCurrent()
        transport.feed(":soju CAP * LS :batch message-tags server-time")
        runCurrent()
        transport.feed(":soju CAP motd ACK :batch message-tags server-time")
        transport.feed(":soju 005 motd CHANTYPES=# :supported")
        transport.feed(":soju 001 motd :Welcome")
        transport.feed(":soju BOUNCER NETWORK 42 name=OFTC")
        runCurrent()
        check(client.state.value is IrcClientState.Ready)
        return client
    }

    private class SojuTransport : IrcTransport {
        override val isSecure = true
        private val inbound = Channel<String>(Channel.UNLIMITED)
        override val incoming = inbound.consumeAsFlow()
        val deletions = mutableListOf<String>()
        var failListing = false
        var acknowledgeDeletion = false

        override suspend fun connect() = Unit

        override suspend fun send(line: String) {
            val message = IrcMessage.parse(line)
            when {
                message.command == "PING" -> {
                    feed(":soju PONG soju :${message.params.last()}")
                }

                message.command == "BOUNCER" && message.params == listOf("LISTNETWORKS") && failListing -> {
                    throw IOException("LIST write failed")
                }

                message.command == "BOUNCER" && message.params.firstOrNull() == "DELNETWORK" -> {
                    val id = message.params[1]
                    deletions += id
                    if (acknowledgeDeletion) feed("BOUNCER DELNETWORK $id")
                }
            }
        }

        override suspend fun close() {
            inbound.close()
        }

        suspend fun feed(line: String) {
            inbound.send(line)
        }
    }

    private class FakeConnectionManager(
        initial: Map<Long, IrcClientState>,
    ) : NoopConnectionManager() {
        override val connectionStates = MutableStateFlow(initial)
        var client: IrcClient? = null

        override fun clientFor(networkId: Long) = client

        override suspend fun ensureQueryBuffer(
            networkId: Long,
            nick: String,
        ) = 0L

        override suspend fun ensureServerBuffer(networkId: Long) = 0L
    }

    private object FakeBouncerServClient : BouncerServClient {
        override suspend fun execute(
            rootNetworkId: Long,
            command: BouncerServCommand,
        ) = BouncerServResult.Success(command.display, emptyList())

        override suspend fun deleteNetwork(
            rootNetworkId: Long,
            netId: String,
            expectedSession: Any,
            listingIsCurrent: () -> Boolean,
        ) = error("unused")

        override suspend fun probe(rootNetworkId: Long) =
            BouncerServCapabilities(
                commandPaths = setOf("network create", "server status"),
                verified = true,
            )
    }

    private fun rootNetwork() =
        NetworkEntity(
            id = 1L,
            name = "Local soju",
            role = NetworkRole.BOUNCER_ROOT,
            host = "127.0.0.1",
            port = 6697,
            tls = true,
            nick = "motd",
            username = "motd",
            realname = "motd",
        )
}
