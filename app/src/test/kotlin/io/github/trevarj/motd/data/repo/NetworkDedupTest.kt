package io.github.trevarj.motd.data.repo

import io.github.trevarj.motd.data.db.NetworkDao
import io.github.trevarj.motd.data.db.NetworkEntity
import io.github.trevarj.motd.data.db.NetworkRole
import io.github.trevarj.motd.data.prefs.BouncerKindPrefs
import io.github.trevarj.motd.data.prefs.InviteEnrollmentCleanup
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Duplicate-connection prevention: adding the same server twice must not
 * insert a second [NetworkEntity] (which would spawn a second actor/socket). Covers the
 * per-role identity key and the idempotent soju-child import.
 */
class NetworkDedupTest {
    /** In-memory NetworkDao: only the methods addNetwork touches are backed; rest throw. */
    private class InMemoryNetworkDao : NetworkDao {
        val rows = LinkedHashMap<Long, NetworkEntity>()
        private var nextId = 1L

        override suspend fun insert(n: NetworkEntity): Long {
            val id = nextId++
            rows[id] = n.copy(id = id)
            return id
        }

        override suspend fun allNow(): List<NetworkEntity> {
            yield()
            return rows.values.toList()
        }

        override suspend fun names(): List<String> = rows.values.map(NetworkEntity::name).distinct()

        override suspend fun byId(id: Long): NetworkEntity? = rows[id]

        override fun observeById(id: Long): Flow<NetworkEntity?> = flowOf(rows[id])

        override suspend fun childrenOf(rootId: Long): List<NetworkEntity> = rows.values.filter { it.parentId == rootId }

        override suspend fun localTreeIds(id: Long): List<Long> =
            rows.values
                .filter { it.id == id || it.parentId == id }
                .map { it.id }

        override suspend fun deleteMembersForNetworks(networkIds: List<Long>) = Unit

        override suspend fun deleteReactionsForNetworks(networkIds: List<Long>) = Unit

        override suspend fun deleteUsersForNetworks(networkIds: List<Long>) = Unit

        override suspend fun deletePendingChatPlacements(
            indexedPattern: String,
            legacyPattern: String,
        ) = Unit

        override suspend fun deleteNetworkRows(networkIds: List<Long>) {
            networkIds.forEach(rows::remove)
        }

        override suspend fun maxOrdering(): Int = rows.values.maxOfOrNull { it.ordering } ?: -1

        override suspend fun idsInOrder(): List<Long> =
            rows.values
                .sortedWith(compareBy(NetworkEntity::ordering, NetworkEntity::id))
                .map { it.id }

        override suspend fun setServerIconUrl(
            id: Long,
            url: String?,
        ) {
            rows[id]?.let { rows[id] = it.copy(serverIconUrl = url) }
        }

        override suspend fun routePrivateNoticesToServer(id: Long): Boolean? = rows[id]?.routePrivateNoticesToServer

        override suspend fun updateNetworkFlags(
            id: Long,
            autoRegainPreferredNick: Boolean?,
            routePrivateNoticesToServer: Boolean?,
        ) {
            val current = rows[id] ?: return
            rows[id] =
                current.copy(
                    autoRegainPreferredNick = autoRegainPreferredNick ?: current.autoRegainPreferredNick,
                    routePrivateNoticesToServer = routePrivateNoticesToServer ?: current.routePrivateNoticesToServer,
                )
        }

        override suspend fun setBouncerChildHidden(
            id: Long,
            hidden: Boolean,
        ) {
            val current = rows[id] ?: return
            if (current.role == NetworkRole.BOUNCER_CHILD) {
                rows[id] = current.copy(hiddenLocally = hidden)
            }
        }

        override suspend fun setOrdering(
            id: Long,
            ordering: Int,
        ) {
            rows[id]?.let { rows[id] = it.copy(ordering = ordering) }
        }

        override fun observeAll(): Flow<List<NetworkEntity>> = flowOf(rows.values.toList())

        override fun observeVisible(): Flow<List<NetworkEntity>> = flowOf(rows.values.filterNot { it.hiddenLocally })

        override suspend fun connectable(): List<NetworkEntity> = rows.values.filter { it.autoConnect && !it.hiddenLocally }

        override suspend fun update(n: NetworkEntity) {
            rows[n.id] = n
        }

        override suspend fun bouncerChildId(
            rootId: Long,
            netId: String,
        ): Long? = error("Unexpected bouncer notification during local network editing")

        override suspend fun updateBouncerConnection(
            rootId: Long,
            netId: String,
            host: String?,
            port: Int?,
            nick: String?,
            bouncerNetworkName: String?,
        ): Int = error("Unexpected bouncer notification during local network editing")
    }

    private class RecordingEnrollmentCleanup : InviteEnrollmentCleanup {
        val cleared = mutableListOf<Long>()

        override suspend fun clearNetwork(networkId: Long) {
            cleared += networkId
        }
    }

    private class RecordingBouncerKinds : BouncerKindPrefs {
        override val zncNetworkIds: Flow<Set<Long>> = flowOf(emptySet())
        val cleared = mutableListOf<Long>()

        override suspend fun markZnc(networkId: Long) = Unit

        override suspend fun clear(networkId: Long) {
            cleared += networkId
        }
    }

    private fun direct(
        host: String,
        port: Int = 6697,
        nick: String = "motd",
    ) = NetworkEntity(
        name = host,
        role = NetworkRole.DIRECT,
        host = host,
        port = port,
        nick = nick,
        username = nick,
        realname = nick,
    )

    private fun root(
        host: String,
        saslUser: String?,
    ) = NetworkEntity(
        name = host,
        role = NetworkRole.BOUNCER_ROOT,
        host = host,
        port = 6697,
        nick = "motd",
        username = "motd",
        realname = "motd",
        saslMechanism = "PLAIN",
        saslUser = saslUser,
    )

    private fun child(
        parentId: Long,
        netId: String,
        host: String = "irc.child.org",
    ) = NetworkEntity(
        name = netId,
        role = NetworkRole.BOUNCER_CHILD,
        parentId = parentId,
        bouncerNetId = netId,
        host = host,
        port = 6697,
        nick = "motd",
        username = "motd",
        realname = "motd",
    )

    @Test
    fun `adding the same direct server twice returns the existing id and no second row`() =
        runBlocking {
            val dao = InMemoryNetworkDao()
            val repo = NetworkRepositoryImpl(dao)
            val first = repo.addNetwork(direct("irc.libera.chat"))
            val second = repo.addNetwork(direct("irc.libera.chat"))
            assertEquals(first, second)
            assertEquals(1, dao.rows.size)
        }

    @Test
    fun `required new network rejects an equivalent identity without replacing its TLS settings`() =
        runBlocking {
            val dao = InMemoryNetworkDao()
            val repo = NetworkRepositoryImpl(dao)
            val existing = direct("irc.libera.chat").copy(tls = false)
            val id = repo.addNetwork(existing)

            val failure = runCatching { repo.addNetwork(existing.copy(tls = true), requireNew = true) }.exceptionOrNull()

            assertTrue(failure is NetworkAlreadyExistsException)
            assertEquals(listOf(existing.copy(id = id)), dao.rows.values.toList())
        }

    @Test
    fun `concurrent equivalent adds serialize to one network row`() =
        runTest {
            val dao = InMemoryNetworkDao()
            val repo = NetworkRepositoryImpl(dao)

            val ids = List(20) { async { repo.addNetwork(direct("irc.libera.chat")) } }.awaitAll()

            assertEquals(1, ids.toSet().size)
            assertEquals(1, dao.rows.size)
        }

    @Test
    fun `host normalization dedups trailing-dot and case variants`() =
        runBlocking {
            val dao = InMemoryNetworkDao()
            val repo = NetworkRepositoryImpl(dao)
            val a = repo.addNetwork(direct("irc.libera.chat"))
            val b = repo.addNetwork(direct("IRC.Libera.Chat."))
            assertEquals(a, b)
            assertEquals(1, dao.rows.size)
        }

    @Test
    fun `different nick on the same server is a distinct network`() =
        runBlocking {
            val dao = InMemoryNetworkDao()
            val repo = NetworkRepositoryImpl(dao)
            repo.addNetwork(direct("irc.libera.chat", nick = "alice"))
            repo.addNetwork(direct("irc.libera.chat", nick = "bob"))
            assertEquals(2, dao.rows.size)
        }

    @Test
    fun `different ZNC network selectors on one endpoint stay distinct`() =
        runBlocking {
            val dao = InMemoryNetworkDao()
            val repo = NetworkRepositoryImpl(dao)
            val seed = direct("znc.example.org").copy(saslMechanism = "PLAIN", saslUser = "motd/libera")
            repo.addNetwork(seed)
            repo.addNetwork(seed.copy(name = "oftc", saslUser = "motd/oftc"))
            assertEquals(2, dao.rows.size)
        }

    @Test
    fun `same ZNC selector deduplicates`() =
        runBlocking {
            val dao = InMemoryNetworkDao()
            val repo = NetworkRepositoryImpl(dao)
            val seed = direct("znc.example.org").copy(saslMechanism = "PLAIN", saslUser = "motd/libera")
            val first = repo.addNetwork(seed)
            val second = repo.addNetwork(seed.copy(name = "renamed"))
            assertEquals(first, second)
            assertEquals(1, dao.rows.size)
        }

    @Test
    fun `different SASL accounts on one endpoint stay distinct`() =
        runBlocking {
            val dao = InMemoryNetworkDao()
            val repo = NetworkRepositoryImpl(dao)
            val seed = direct("relay.example.org").copy(saslMechanism = "PLAIN", saslUser = "alice")
            repo.addNetwork(seed)
            repo.addNetwork(seed.copy(name = "bob", saslUser = "bob"))
            assertEquals(2, dao.rows.size)
        }

    @Test
    fun `different USER identities on one endpoint stay distinct`() =
        runBlocking {
            val dao = InMemoryNetworkDao()
            val repo = NetworkRepositoryImpl(dao)
            val seed = direct("relay.example.org").copy(username = "alice")
            repo.addNetwork(seed)
            repo.addNetwork(seed.copy(name = "bob", username = "bob"))
            assertEquals(2, dao.rows.size)
        }

    @Test
    fun `plain server password does not crash or affect identity`() =
        runBlocking {
            val dao = InMemoryNetworkDao()
            val repo = NetworkRepositoryImpl(dao)
            val seed = direct("irc.example.org").copy(serverPassword = "old-secret")
            val first = repo.addNetwork(seed)
            val second = repo.addNetwork(seed.copy(serverPassword = "new-secret"))
            assertEquals(first, second)
            assertEquals(1, dao.rows.size)
            repo.addNetwork(direct("irc.other.org"))
            assertEquals(2, dao.rows.size)
        }

    @Test
    fun `different WeeChat relay selectors on one endpoint stay distinct`() =
        runBlocking {
            val dao = InMemoryNetworkDao()
            val repo = NetworkRepositoryImpl(dao)
            val seed = direct("myweechat.0bin.xyz", port = 1343).copy(serverPassword = "01_ptirc:secret")
            repo.addNetwork(seed)
            repo.addNetwork(seed.copy(name = "02_libera", serverPassword = "02_libera:secret"))
            assertEquals(2, dao.rows.size)
        }

    @Test
    fun `same WeeChat relay selector deduplicates without using its password`() =
        runBlocking {
            val dao = InMemoryNetworkDao()
            val repo = NetworkRepositoryImpl(dao)
            val seed = direct("myweechat.0bin.xyz", port = 1343).copy(serverPassword = "01_ptirc:old-secret")
            val first = repo.addNetwork(seed)
            val second = repo.addNetwork(seed.copy(name = "renamed", serverPassword = "01_ptirc:new:secret"))
            assertEquals(first, second)
            assertEquals(1, dao.rows.size)
        }

    @Test
    fun `different CLoak network selectors on one endpoint stay distinct`() =
        runBlocking {
            val dao = InMemoryNetworkDao()
            val repo = NetworkRepositoryImpl(dao)
            val seed = direct("cloak.example.org").copy(serverPassword = "motd/libera:secret")
            repo.addNetwork(seed)
            repo.addNetwork(seed.copy(name = "oftc", serverPassword = "motd/oftc:secret"))
            assertEquals(2, dao.rows.size)
        }

    @Test
    fun `same CLoak selector deduplicates without using its password`() =
        runBlocking {
            val dao = InMemoryNetworkDao()
            val repo = NetworkRepositoryImpl(dao)
            val seed = direct("cloak.example.org").copy(serverPassword = "motd/libera:old-secret")
            val first = repo.addNetwork(seed)
            val second = repo.addNetwork(seed.copy(name = "renamed", serverPassword = "motd/libera:new-secret"))
            assertEquals(first, second)
            assertEquals(1, dao.rows.size)
        }

    @Test
    fun `different port is a distinct network`() =
        runBlocking {
            val dao = InMemoryNetworkDao()
            val repo = NetworkRepositoryImpl(dao)
            repo.addNetwork(direct("irc.libera.chat", port = 6697))
            repo.addNetwork(direct("irc.libera.chat", port = 6667))
            assertEquals(2, dao.rows.size)
        }

    @Test
    fun `same bouncer account added twice reuses the root`() =
        runBlocking {
            val dao = InMemoryNetworkDao()
            val repo = NetworkRepositoryImpl(dao)
            val a = repo.addNetwork(root("bnc.example.org", saslUser = "acct"))
            val b = repo.addNetwork(root("bnc.example.org", saslUser = "acct"))
            assertEquals(a, b)
            assertEquals(1, dao.rows.size)
            // A different soju login on the same host is a distinct root.
            repo.addNetwork(root("bnc.example.org", saslUser = "other"))
            assertEquals(2, dao.rows.size)
        }

    @Test
    fun `bouncer child import is idempotent per (parent, netId)`() =
        runBlocking {
            val dao = InMemoryNetworkDao()
            val repo = NetworkRepositoryImpl(dao)
            val rootId = repo.addNetwork(root("bnc.example.org", saslUser = "acct"))
            val first = repo.addNetwork(child(rootId, netId = "42"))
            val second = repo.addNetwork(child(rootId, netId = "42", host = "different.host"))
            assertEquals(first, second)
            assertEquals(2, dao.rows.size) // root + one child
            // A different netId under the same root is a distinct child.
            repo.addNetwork(child(rootId, netId = "43"))
            assertEquals(3, dao.rows.size)
        }

    @Test
    fun `child netId collision across different roots stays distinct`() =
        runBlocking {
            val dao = InMemoryNetworkDao()
            val repo = NetworkRepositoryImpl(dao)
            val root1 = repo.addNetwork(root("bnc1.example.org", saslUser = "a"))
            val root2 = repo.addNetwork(root("bnc2.example.org", saslUser = "b"))
            repo.addNetwork(child(root1, netId = "1"))
            repo.addNetwork(child(root2, netId = "1"))
            assertEquals(4, dao.rows.size) // two roots + two children
        }

    @Test
    fun `deleting a bouncer root deletes every local child and clears their classifications`() =
        runBlocking {
            val dao = InMemoryNetworkDao()
            val kinds = RecordingBouncerKinds()
            val enrollment = RecordingEnrollmentCleanup()
            val repo = NetworkRepositoryImpl(dao, kinds, enrollment)
            val rootId = repo.addNetwork(root("bnc.example.org", saslUser = "acct"))
            val childOne = repo.addNetwork(child(rootId, netId = "1"))
            val childTwo = repo.addNetwork(child(rootId, netId = "2"))
            val unrelated = repo.addNetwork(direct("irc.example.org"))

            repo.deleteNetwork(rootId)

            assertEquals(setOf(unrelated), dao.rows.keys)
            assertEquals(setOf(rootId, childOne, childTwo), kinds.cleared.toSet())
            assertEquals(setOf(rootId, childOne, childTwo), enrollment.cleared.toSet())
        }
}
