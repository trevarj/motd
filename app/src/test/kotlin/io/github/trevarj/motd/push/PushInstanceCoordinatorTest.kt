package io.github.trevarj.motd.push

import io.github.trevarj.motd.data.db.NetworkDao
import io.github.trevarj.motd.data.db.NetworkEntity
import io.github.trevarj.motd.data.db.NetworkRole
import io.github.trevarj.motd.data.prefs.AvatarStyle
import io.github.trevarj.motd.data.prefs.FoolsMode
import io.github.trevarj.motd.data.prefs.HistorySyncMode
import io.github.trevarj.motd.data.prefs.LayoutDensity
import io.github.trevarj.motd.data.prefs.NickColorPalette
import io.github.trevarj.motd.data.prefs.PresenceMode
import io.github.trevarj.motd.data.prefs.PushKeys
import io.github.trevarj.motd.data.prefs.PushPrefs
import io.github.trevarj.motd.data.prefs.Settings
import io.github.trevarj.motd.data.prefs.SettingsRepository
import io.github.trevarj.motd.data.prefs.ThemeMode
import io.github.trevarj.motd.service.DeliveryMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PushInstanceCoordinatorTest {
    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Records every UnifiedPush call in order; distributor state is configurable. */
    private class FakeUnifiedPushApi(
        private var installed: List<String> = listOf("dist.a"),
        private var acked: String? = null,
    ) : UnifiedPushApi {
        val registered = mutableListOf<String>()
        val unregistered = mutableListOf<String>()
        val saved = mutableListOf<String>()

        override fun getDistributors(): List<String> = installed

        override fun getAckDistributor(): String? = acked

        override fun saveDistributor(distributor: String) {
            saved.add(distributor)
            acked = distributor
        }

        override fun registerApp(instance: String) {
            registered.add(instance)
        }

        override fun unregisterApp(instance: String) {
            unregistered.add(instance)
        }
    }

    private class FakePushPrefs(
        private val endpoints: MutableMap<Long, String> = mutableMapOf(),
    ) : PushPrefs {
        override suspend fun endpoints(): Map<Long, String> = endpoints.toMap()

        override suspend fun endpointFor(networkId: Long): String? = endpoints[networkId]

        override suspend fun setEndpointFor(
            networkId: Long,
            endpoint: String?,
        ) {
            if (endpoint == null) endpoints.remove(networkId) else endpoints[networkId] = endpoint
        }

        override suspend fun clearEndpoints() {
            endpoints.clear()
        }

        override suspend fun keys(): PushKeys? = null

        override suspend fun setKeys(keys: PushKeys) = Unit
    }

    private class RecordingHealthStore : PushHealthStore {
        override val health: Flow<Map<Long, NetworkPushHealth>> = MutableStateFlow(emptyMap())
        val endpointRequests = mutableListOf<Long>()

        override suspend fun snapshot() = emptyMap<Long, NetworkPushHealth>()

        override suspend fun requestingEndpoint(networkId: Long) {
            endpointRequests += networkId
        }

        override suspend fun endpointReceived(
            networkId: Long,
            endpoint: String,
        ) = Unit

        override suspend fun waitingForServer(networkId: Long) = Unit

        override suspend fun capability(
            networkId: Long,
            supported: Boolean,
        ) = Unit

        override suspend fun verifying(networkId: Long) = Unit

        override suspend fun registered(networkId: Long) = Unit

        override suspend fun probeDelivered(networkId: Long) = Unit

        override suspend fun messageDelivered(networkId: Long) = Unit

        override suspend fun failed(
            networkId: Long,
            code: String,
        ) = Unit

        override suspend fun warning(
            networkId: Long,
            code: String,
        ) = Unit

        override suspend fun clear(networkId: Long) = Unit

        override suspend fun retain(networkIds: Set<Long>) = Unit
    }

    private class FakeSettingsRepository(
        mode: DeliveryMode,
    ) : SettingsRepository {
        override val settings = MutableStateFlow(Settings(ThemeMode.SYSTEM, true, mode))

        override suspend fun setThemeMode(m: ThemeMode) = Unit

        override suspend fun setDynamicColor(enabled: Boolean) = Unit

        override suspend fun setDeliveryMode(m: DeliveryMode) {
            settings.value = settings.value.copy(deliveryMode = m)
        }

        override suspend fun setNotificationPreview(preview: io.github.trevarj.motd.service.NotificationPreview) {
            settings.value = settings.value.copy(notificationPreview = preview)
        }

        // Round 4 members: unused by this test.
        override suspend fun setLayoutDensity(d: LayoutDensity) = Unit

        override suspend fun setCompactNickBrackets(value: io.github.trevarj.motd.data.prefs.CompactNickBrackets) {
            settings.value = settings.value.copy(compactNickBrackets = value)
        }

        override suspend fun setShowChannelPrefixes(enabled: Boolean) {
            settings.value = settings.value.copy(showChannelPrefixes = enabled)
        }

        override suspend fun setNickMentionStyle(value: io.github.trevarj.motd.data.prefs.NickMentionStyle) {
            settings.value = settings.value.copy(nickMentionStyle = value)
        }

        override suspend fun setTypingIndicatorPlacement(placement: io.github.trevarj.motd.data.prefs.TypingIndicatorPlacement) {
            settings.value = settings.value.copy(typingIndicatorPlacement = placement)
        }

        override suspend fun setNickColorsEnabled(enabled: Boolean) = Unit

        override suspend fun setNickColorPalette(p: NickColorPalette) = Unit

        override suspend fun setNickColorOverride(
            nick: String,
            hue: Int?,
        ) = Unit

        override suspend fun setFriend(
            nick: String,
            isFriend: Boolean,
        ) = Unit

        override suspend fun setFool(
            nick: String,
            isFool: Boolean,
        ) = Unit

        override suspend fun setFoolPreferences(
            nick: String,
            preferences: io.github.trevarj.motd.data.prefs.FoolPreferences,
            identityRules: io.github.trevarj.motd.irc.proto.IrcIdentityRules?,
        ) {
            val current = settings.value
            val keys =
                current.fools.filter {
                    identityRules?.normalize(it) == identityRules?.normalize(nick.trim()) && (
                        identityRules != null || it ==
                            io.github.trevarj.motd.data.prefs
                                .normalizeNick(nick)
                    )
                }
            settings.value =
                current.copy(
                    foolPreferences =
                        current.foolPreferences.toMutableMap().apply {
                            keys.forEach {
                                if (preferences ==
                                    io.github.trevarj.motd.data.prefs
                                        .FoolPreferences()
                                ) {
                                    remove(it)
                                } else {
                                    put(it, preferences)
                                }
                            }
                        },
                )
        }

        override suspend fun setFoolsMode(m: FoolsMode) = Unit

        override suspend fun setPresenceMode(m: PresenceMode) = Unit

        override suspend fun setAvatarStyle(style: AvatarStyle) = Unit

        override suspend fun setChatWallpaper(w: io.github.trevarj.motd.data.prefs.ChatWallpaper) = Unit

        override suspend fun setShowComposerEmoji(show: Boolean) = Unit

        override suspend fun setShowComposerFormattingTools(show: Boolean) = Unit

        override suspend fun setShowVoiceMessageButton(show: Boolean) = Unit

        override suspend fun setNicknameTapAction(action: io.github.trevarj.motd.data.prefs.NicknameTapAction) = Unit

        override suspend fun setProfileDisplayNameFirst(enabled: Boolean) {
            settings.value = settings.value.copy(profileDisplayNameFirst = enabled)
        }

        override suspend fun setChatSoundsEnabled(enabled: Boolean) = Unit

        override suspend fun setHistorySyncDepth(d: io.github.trevarj.motd.data.prefs.HistorySyncDepth) = Unit

        override suspend fun setHistorySyncMode(mode: HistorySyncMode) {
            settings.value = settings.value.copy(historySyncMode = mode)
        }

        override suspend fun setAutoAwayEnabled(enabled: Boolean) = Unit

        override suspend fun setAutoAwayMinutes(minutes: Int) = Unit

        override suspend fun setAutoAwayMessage(message: String) = Unit
    }

    private class FakeNetworkDao(
        nets: List<NetworkEntity>,
    ) : NetworkDao {
        val flow = MutableStateFlow(nets)

        override fun observeAll(): Flow<List<NetworkEntity>> = flow

        override fun observeVisible(): Flow<List<NetworkEntity>> = flow.map { nets -> nets.filterNot { it.hiddenLocally } }

        override suspend fun connectable(): List<NetworkEntity> = flow.value.filter { it.autoConnect && !it.hiddenLocally }

        override suspend fun byId(id: Long): NetworkEntity? = flow.value.firstOrNull { it.id == id }

        override fun observeById(id: Long): Flow<NetworkEntity?> = flow.map { nets -> nets.firstOrNull { it.id == id } }

        override suspend fun insert(n: NetworkEntity): Long = 0

        override suspend fun update(n: NetworkEntity) = Unit

        override suspend fun bouncerChildId(
            rootId: Long,
            netId: String,
        ): Long? = error("Unexpected bouncer notification during push registration")

        override suspend fun updateBouncerConnection(
            rootId: Long,
            netId: String,
            host: String?,
            port: Int?,
            nick: String?,
            bouncerNetworkName: String?,
        ): Int = error("Unexpected bouncer notification during push registration")

        override suspend fun childrenOf(rootId: Long): List<NetworkEntity> = emptyList()

        override suspend fun localTreeIds(id: Long): List<Long> =
            flow.value
                .filter { it.id == id || it.parentId == id }
                .map { it.id }

        override suspend fun deleteMembersForNetworks(networkIds: List<Long>) = Unit

        override suspend fun deleteReactionsForNetworks(networkIds: List<Long>) = Unit

        override suspend fun deleteUsersForNetworks(networkIds: List<Long>) = Unit

        override suspend fun deletePendingChatPlacements(
            indexedPattern: String,
            legacyPattern: String,
        ) = Unit

        override suspend fun deleteNetworkRows(networkIds: List<Long>) = Unit

        override suspend fun allNow(): List<NetworkEntity> = flow.value

        override suspend fun names(): List<String> = flow.value.map(NetworkEntity::name).distinct()

        override suspend fun maxOrdering(): Int = flow.value.maxOfOrNull { it.ordering } ?: -1

        override suspend fun idsInOrder(): List<Long> = flow.value.map { it.id }

        override suspend fun setServerIconUrl(
            id: Long,
            url: String?,
        ) = Unit

        override suspend fun routePrivateNoticesToServer(id: Long): Boolean? = byId(id)?.routePrivateNoticesToServer

        override suspend fun updateNetworkFlags(
            id: Long,
            autoRegainPreferredNick: Boolean?,
            routePrivateNoticesToServer: Boolean?,
        ) {
            flow.value =
                flow.value.map {
                    if (it.id != id) return@map it
                    it.copy(
                        autoRegainPreferredNick = autoRegainPreferredNick ?: it.autoRegainPreferredNick,
                        routePrivateNoticesToServer = routePrivateNoticesToServer ?: it.routePrivateNoticesToServer,
                    )
                }
        }

        override suspend fun setBouncerChildHidden(
            id: Long,
            hidden: Boolean,
        ) {
            flow.value =
                flow.value.map {
                    if (it.id == id && it.role == NetworkRole.BOUNCER_CHILD) it.copy(hiddenLocally = hidden) else it
                }
        }

        override suspend fun setOrdering(
            id: Long,
            ordering: Int,
        ) = Unit
    }

    private fun net(
        id: Long,
        autoConnect: Boolean = true,
    ) = NetworkEntity(
        id = id,
        name = "n$id",
        role = NetworkRole.DIRECT,
        host = "h",
        port = 6697,
        nick = "me",
        username = "me",
        realname = "me",
        autoConnect = autoConnect,
    )

    private fun coordinator(
        up: UnifiedPushApi,
        prefs: PushPrefs = FakePushPrefs(),
        mode: DeliveryMode = DeliveryMode.PERSISTENT_SOCKET,
        health: PushHealthStore = NoopPushHealthStore,
    ) = PushInstanceCoordinator(
        FakeSettingsRepository(mode),
        FakeNetworkDao(emptyList()),
        prefs,
        up,
        healthStore = health,
        scope = applicationScope,
    )

    @Test
    fun push_mode_registers_every_connectable_and_saves_distributor() =
        runTest {
            val up = FakeUnifiedPushApi(installed = listOf("dist.a"), acked = null)
            coordinator(up).reconcile(DeliveryMode.UNIFIED_PUSH, setOf(1L, 2L))

            assertEquals(listOf("dist.a"), up.saved) // auto-selected first distributor
            assertEquals(setOf("1", "2"), up.registered.toSet())
            assertTrue(up.unregistered.isEmpty())
        }

    @Test
    fun already_acked_distributor_is_not_resaved() =
        runTest {
            val up = FakeUnifiedPushApi(acked = "dist.a")
            coordinator(up).reconcile(DeliveryMode.UNIFIED_PUSH, setOf(1L))
            assertTrue(up.saved.isEmpty())
            assertEquals(listOf("1"), up.registered)
        }

    @Test
    fun missing_endpoint_is_recorded_while_waiting_for_distributor_callback() =
        runTest {
            val up = FakeUnifiedPushApi(acked = "dist.a")
            val health = RecordingHealthStore()

            coordinator(up, health = health).reconcile(DeliveryMode.UNIFIED_PUSH, setOf(7L))

            assertEquals(listOf(7L), health.endpointRequests)
            assertEquals(listOf("7"), up.registered)
        }

    @Test
    fun no_distributor_is_a_no_op() =
        runTest {
            val up = FakeUnifiedPushApi(installed = emptyList(), acked = null)
            coordinator(up).reconcile(DeliveryMode.UNIFIED_PUSH, setOf(1L, 2L))
            assertTrue(up.registered.isEmpty())
            assertTrue(up.unregistered.isEmpty())
            assertTrue(up.saved.isEmpty())
        }

    @Test
    fun multiple_distributors_wait_for_explicit_choice() =
        runTest {
            val up = FakeUnifiedPushApi(installed = listOf("dist.a", "dist.b"), acked = null)
            coordinator(up).reconcile(DeliveryMode.UNIFIED_PUSH, setOf(1L))

            assertTrue(up.saved.isEmpty())
            assertTrue(up.registered.isEmpty())
        }

    @Test
    fun socket_mode_unregisters_all_connectable_and_held_endpoints() =
        runTest {
            val up = FakeUnifiedPushApi()
            val prefs = FakePushPrefs(mutableMapOf(3L to "https://e/3"))
            coordinator(up, prefs).reconcile(DeliveryMode.PERSISTENT_SOCKET, setOf(1L, 2L))

            assertTrue(up.registered.isEmpty())
            // connectable {1,2} + held endpoint {3} all unregistered under socket mode.
            assertEquals(setOf("1", "2", "3"), up.unregistered.toSet())
        }

    @Test
    fun network_removed_under_push_unregisters_the_delta() =
        runTest {
            val up = FakeUnifiedPushApi(acked = "dist.a")
            // We hold an endpoint for a network no longer connectable.
            val prefs = FakePushPrefs(mutableMapOf(1L to "https://e/1", 9L to "https://e/9"))
            coordinator(up, prefs).reconcile(DeliveryMode.UNIFIED_PUSH, setOf(1L))

            assertEquals(listOf("1"), up.registered)
            // held {1,9} + connectable {1} - desired {1} = {9}
            assertEquals(setOf("9"), up.unregistered.toSet())
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun start_collects_and_reconciles_when_a_child_is_hidden() =
        runTest {
            val up = FakeUnifiedPushApi(acked = "dist.a")
            val settings = FakeSettingsRepository(DeliveryMode.UNIFIED_PUSH)
            val dao = FakeNetworkDao(listOf(net(1L), net(2L, autoConnect = false), net(9L).copy(role = NetworkRole.BOUNCER_CHILD)))
            val prefs = FakePushPrefs(mutableMapOf(9L to "https://e/9"))
            val coordinator = PushInstanceCoordinator(settings, dao, prefs, up, scope = backgroundScope)

            coordinator.start()
            coordinator.start()
            runCurrent()
            assertEquals(listOf("1", "9"), up.registered)
            assertTrue(up.unregistered.isEmpty())

            up.registered.clear()
            dao.setBouncerChildHidden(9L, hidden = true)
            runCurrent()
            assertEquals(listOf("1"), up.registered)
            assertEquals(listOf("9"), up.unregistered)
        }
}
