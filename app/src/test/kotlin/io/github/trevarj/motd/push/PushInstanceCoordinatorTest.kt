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
import io.github.trevarj.motd.irc.event.IrcClientState
import io.github.trevarj.motd.service.DeliveryMode
import io.github.trevarj.motd.testing.NoopConnectionManager
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PushInstanceCoordinatorTest {
    /** Records every UnifiedPush call in order; distributor state is configurable. */
    private class FakeUnifiedPushApi(
        private var installed: List<String> = listOf("dist.a"),
        private var acked: String? = null,
        override val embeddedDistributor: String? = null,
    ) : UnifiedPushApi {
        val registered = mutableListOf<String>()
        val keys = mutableMapOf<String, String?>()
        val unregistered = mutableListOf<String>()
        val saved = mutableListOf<String>()

        override fun getDistributors(): List<String> = installed

        override fun getSavedDistributor(): String? = acked

        override fun saveDistributor(distributor: String) {
            saved.add(distributor)
            acked = distributor
        }

        override fun removeDistributor() {
            acked = null
            keys.clear()
        }

        override fun registerApp(
            instance: String,
            vapid: String?,
        ) {
            checkNotNull(acked)
            registered.add(instance)
            keys[instance] = vapid
        }

        override fun unregisterApp(instance: String) {
            unregistered.add(instance)
            val registeredInstance = instance in keys
            keys.remove(instance)
            if (registeredInstance && keys.isEmpty()) acked = null
        }
    }

    private class FakePushPrefs(
        private val endpoints: MutableMap<Long, String> = mutableMapOf(),
    ) : PushPrefs {
        private val instances = mutableMapOf<Long, String>()
        var enableDefault: suspend () -> Boolean = { false }

        override suspend fun enablePushIfUnset(): Boolean = enableDefault()

        override suspend fun embeddedInstances() = instances.toMap()

        override suspend fun setEmbeddedInstance(
            networkId: Long,
            instance: String?,
        ) {
            if (instance == null) instances.remove(networkId) else instances[networkId] = instance
        }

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
        val failures = mutableMapOf<Long, String>()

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

        override suspend fun registered(
            networkId: Long,
            endpoint: String,
        ) = Unit

        override suspend fun probeDelivered(networkId: Long) = Unit

        override suspend fun messageDelivered(networkId: Long) = Unit

        override suspend fun failed(
            networkId: Long,
            code: String,
        ) {
            failures[networkId] = code
        }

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

    private fun TestScope.coordinator(
        up: UnifiedPushApi,
        prefs: PushPrefs = FakePushPrefs(),
        settings: FakeSettingsRepository = FakeSettingsRepository(DeliveryMode.UNIFIED_PUSH),
        health: PushHealthStore = NoopPushHealthStore,
        connections: NoopConnectionManager = NoopConnectionManager(),
        dao: FakeNetworkDao = FakeNetworkDao(emptyList()),
    ) = PushInstanceCoordinator(
        settings,
        dao,
        prefs,
        up,
        health,
        connections,
        WebPushRegistrar(prefs, connections, health, backgroundScope),
        backgroundScope,
    )

    private fun ready(
        vapid: String?,
        supportsWebPush: Boolean = true,
    ) = IrcClientState.Ready(
        nick = "me",
        caps = if (supportsWebPush) setOf("soju.im/webpush") else emptySet(),
        isupport = if (vapid != null) mapOf("VAPID" to vapid) else emptyMap(),
    )

    private fun key() = WebPushCrypto.encodeB64Url(WebPushCrypto.generateKeyMaterial().publicUncompressed)

    @Test
    fun freshPlayDefaultsOnlyAfterLiveChildNegotiatesValidVapid() =
        runTest {
            val up = FakeUnifiedPushApi(listOf("self"), embeddedDistributor = "self")
            val prefs = FakePushPrefs()
            val settings = FakeSettingsRepository(DeliveryMode.PERSISTENT_SOCKET)
            prefs.enableDefault = {
                settings.setDeliveryMode(DeliveryMode.UNIFIED_PUSH)
                true
            }
            val key = key()
            val connections = NoopConnectionManager(mapOf(1L to ready(key), 2L to ready(key, false)))
            val dao = FakeNetworkDao(listOf(net(1).copy(role = NetworkRole.BOUNCER_ROOT), net(2).copy(role = NetworkRole.BOUNCER_CHILD)))
            val coordinator = coordinator(up, prefs, settings, connections = connections, dao = dao)
            coordinator.start()
            runCurrent()
            for (missing in listOf(null, "not-a-key", "A".repeat(87))) {
                connections.states.value = mapOf(2L to ready(missing))
                runCurrent()
                assertEquals(DeliveryMode.PERSISTENT_SOCKET, settings.settings.value.deliveryMode)
                assertTrue(up.registered.isEmpty())
            }
            connections.states.value = mapOf(2L to ready("$key="))
            runCurrent()
            assertEquals(DeliveryMode.UNIFIED_PUSH, settings.settings.value.deliveryMode)
            assertEquals(mapOf(prefs.instanceFor(2) to key), up.keys)
        }

    @Test
    fun embeddedKeyRotationRejectsOldCallbacksAndDoesNotReregisterOtherBouncers() =
        runTest {
            val up = FakeUnifiedPushApi(listOf("self"), embeddedDistributor = "self")
            val prefs = FakePushPrefs()
            val first = key()
            val second = key()
            val connections = NoopConnectionManager(mapOf(1L to ready(first), 2L to ready(second)))
            val coordinator = coordinator(up, prefs, connections = connections, dao = FakeNetworkDao(listOf(net(1), net(2))))
            coordinator.start()
            runCurrent()
            val old = prefs.instanceFor(1)
            val other = prefs.instanceFor(2)
            assertEquals(mapOf(old to first, other to second), up.keys)
            coordinator.onNewEndpoint(old, "https://fcm.googleapis.com/fcm/send/old")
            coordinator.onNewEndpoint(other, "https://fcm.googleapis.com/fcm/send/other")
            val replacement = key()
            connections.states.value += 1L to ready(replacement)
            runCurrent()
            val current = prefs.instanceFor(1)
            assertTrue(old != current)
            assertEquals(listOf(old), up.unregistered)
            assertEquals(listOf(old, other, current), up.registered)
            assertEquals(replacement, up.keys[current])
            assertNull(prefs.endpointFor(1))
            coordinator.onNewEndpoint(current, "https://fcm.googleapis.com/fcm/send/new")
            coordinator.onNewEndpoint(old, "https://fcm.googleapis.com/fcm/send/stale")
            coordinator.onUnregistered(old)
            assertEquals("https://fcm.googleapis.com/fcm/send/new", prefs.endpointFor(1))
            assertEquals("https://fcm.googleapis.com/fcm/send/other", prefs.endpointFor(2))
        }

    @Test
    fun missingVapidAndMissingEndpointsStayOnSocketsWhileOtherSubscriptionsSurvive() =
        runTest {
            val up = FakeUnifiedPushApi(listOf("self"), embeddedDistributor = "self")
            val prefs = FakePushPrefs()
            val health = RecordingHealthStore()
            val connections = NoopConnectionManager(mapOf(1L to ready(null), 2L to ready(key()), 3L to ready(key())))
            val coordinator = coordinator(up, prefs, health = health, connections = connections, dao = FakeNetworkDao(listOf(net(1), net(2), net(3))))
            coordinator.start()
            runCurrent()
            assertEquals(setOf(prefs.instanceFor(2), prefs.instanceFor(3)), up.keys.keys)
            coordinator.onNewEndpoint(prefs.instanceFor(3), "https://fcm.googleapis.com/fcm/send/working")
            advanceTimeBy(45_001)
            assertEquals(mapOf(1L to "VAPID_REQUIRED", 2L to "ENDPOINT_TIMEOUT"), health.failures)
            assertEquals("https://fcm.googleapis.com/fcm/send/working", prefs.endpointFor(3))
        }

    @Test
    fun explicitExternalChoiceKeepsNumericInstancesAndNoVapidEvenOnPlay() =
        runTest {
            val up = FakeUnifiedPushApi(listOf("self", "external"), acked = "external", embeddedDistributor = "self")
            val prefs = FakePushPrefs(mutableMapOf(1L to "https://push.example/1"))
            val connections = NoopConnectionManager(mapOf(1L to ready(key())))
            coordinator(up, prefs, connections = connections).reconcile(DeliveryMode.UNIFIED_PUSH, setOf(1))
            assertTrue(up.saved.isEmpty())
            assertEquals(mapOf("1" to null), up.keys)
            assertEquals("https://push.example/1", prefs.endpointFor(1))
        }

    @Test
    fun changingDistributorReplacesItsSubscriptionsWithoutWaitingForAnUnregistrationBroadcast() =
        runTest {
            val up = FakeUnifiedPushApi(listOf("self", "external"), acked = "external", embeddedDistributor = "self")
            val prefs = FakePushPrefs(mutableMapOf(1L to "https://push.example/old"))
            val vapid = key()
            val connections = NoopConnectionManager(mapOf(1L to ready(vapid)))
            val coordinator = coordinator(up, prefs, connections = connections, dao = FakeNetworkDao(listOf(net(1))))
            coordinator.start()
            runCurrent()
            coordinator.select("self")
            val embedded = prefs.instanceFor(1)
            assertNull(prefs.endpointFor(1))
            assertEquals(mapOf(embedded to vapid), up.keys)
            coordinator.onNewEndpoint(embedded, "https://fcm.googleapis.com/fcm/send/new")
            coordinator.select("external")
            coordinator.onUnregistered(embedded)
            assertTrue(prefs.embeddedInstances().isEmpty())
            assertNull(prefs.endpointFor(1))
            assertEquals(mapOf("1" to null), up.keys)
        }

    @Test
    fun embeddedRegistrationRejectsRelayEndpointsAndRetainsTheDeliveryChoiceOnFailure() =
        runTest {
            val up = FakeUnifiedPushApi(listOf("self"), embeddedDistributor = "self")
            val prefs = FakePushPrefs()
            val health = RecordingHealthStore()
            val settings = FakeSettingsRepository(DeliveryMode.UNIFIED_PUSH)
            val connections = NoopConnectionManager(mapOf(1L to ready(key())))
            val coordinator = coordinator(up, prefs, settings, health, connections, FakeNetworkDao(listOf(net(1))))
            coordinator.start()
            runCurrent()
            val instance = prefs.instanceFor(1)
            coordinator.onNewEndpoint(instance, "https://relay.example/send/invalid")
            assertEquals("ENDPOINT_INVALID", health.failures[1])
            assertNull(prefs.endpointFor(1))
            coordinator.onFailure(instance, "DISTRIBUTOR_REGISTRATION_NETWORK")
            assertEquals("DISTRIBUTOR_REGISTRATION_NETWORK", health.failures[1])
            assertEquals(DeliveryMode.UNIFIED_PUSH, settings.settings.value.deliveryMode)
        }

    @Test
    fun coldProcessDoesNotRefreshEmbeddedEndpointsUntilAConnectionCanVerifyThem() =
        runTest {
            val up = FakeUnifiedPushApi(listOf("self"), acked = "self", embeddedDistributor = "self")
            val prefs = FakePushPrefs(mutableMapOf(1L to "https://fcm.googleapis.com/fcm/send/cold"))
            val instance = embeddedInstance(1L, key())
            prefs.setEmbeddedInstance(1L, instance)
            val coordinator = coordinator(up, prefs, dao = FakeNetworkDao(listOf(net(1))))
            coordinator.start()
            runCurrent()
            assertEquals(1L, coordinator.resolveInstance(instance))
            assertTrue(up.registered.isEmpty())
            assertTrue(up.unregistered.isEmpty())
            assertEquals("https://fcm.googleapis.com/fcm/send/cold", prefs.endpointFor(1))
        }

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
    fun socket_mode_clears_held_endpoints_without_a_distributor_callback() =
        runTest {
            val up = FakeUnifiedPushApi()
            val prefs = FakePushPrefs(mutableMapOf(3L to "https://e/3"))
            coordinator(up, prefs).reconcile(DeliveryMode.PERSISTENT_SOCKET, setOf(1L, 2L))

            assertTrue(up.registered.isEmpty())
            assertEquals(listOf("3"), up.unregistered)
            assertTrue(prefs.endpoints().isEmpty())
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

    @Test
    fun start_collects_and_reconciles_when_a_child_is_hidden() =
        runTest {
            val up = FakeUnifiedPushApi(acked = "dist.a")
            val settings = FakeSettingsRepository(DeliveryMode.UNIFIED_PUSH)
            val dao = FakeNetworkDao(listOf(net(1L), net(2L, autoConnect = false), net(9L).copy(role = NetworkRole.BOUNCER_CHILD)))
            val prefs = FakePushPrefs(mutableMapOf(9L to "https://e/9"))
            val coordinator = coordinator(up, prefs, settings, dao = dao)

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
