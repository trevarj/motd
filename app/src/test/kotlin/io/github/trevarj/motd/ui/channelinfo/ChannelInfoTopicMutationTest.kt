package io.github.trevarj.motd.ui.channelinfo

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.github.trevarj.motd.call.CallPrefs
import io.github.trevarj.motd.data.db.BufferEntity
import io.github.trevarj.motd.data.db.BufferType
import io.github.trevarj.motd.data.db.ChatListRow
import io.github.trevarj.motd.data.db.JoinedChannelRow
import io.github.trevarj.motd.data.db.MemberEntity
import io.github.trevarj.motd.data.db.MotdDatabase
import io.github.trevarj.motd.data.db.MuteBacklogSuppression
import io.github.trevarj.motd.data.prefs.AvatarStyle
import io.github.trevarj.motd.data.prefs.ChatWallpaper
import io.github.trevarj.motd.data.prefs.FoolPreferences
import io.github.trevarj.motd.data.prefs.FoolsMode
import io.github.trevarj.motd.data.prefs.HistorySyncMode
import io.github.trevarj.motd.data.prefs.LayoutDensity
import io.github.trevarj.motd.data.prefs.NickColorPalette
import io.github.trevarj.motd.data.prefs.PresenceMode
import io.github.trevarj.motd.data.prefs.Settings
import io.github.trevarj.motd.data.prefs.SettingsRepository
import io.github.trevarj.motd.data.prefs.ThemeMode
import io.github.trevarj.motd.data.repo.BufferRepository
import io.github.trevarj.motd.data.repo.NetworkIgnoreCache
import io.github.trevarj.motd.data.repo.NetworkIgnoreRepositoryImpl
import io.github.trevarj.motd.di.AppClock
import io.github.trevarj.motd.irc.client.ChannelBanEntry
import io.github.trevarj.motd.irc.client.IrcClient
import io.github.trevarj.motd.irc.client.IrcClientConfig
import io.github.trevarj.motd.irc.event.IrcClientState
import io.github.trevarj.motd.irc.transport.IrcTransport
import io.github.trevarj.motd.irc.transport.TransportFactory
import io.github.trevarj.motd.service.CertPrompt
import io.github.trevarj.motd.service.ChannelWatchDuration
import io.github.trevarj.motd.service.ConnectionManager
import io.github.trevarj.motd.service.DeliveryMode
import io.github.trevarj.motd.service.NotificationMode
import io.github.trevarj.motd.service.NotificationScope
import io.github.trevarj.motd.service.NotificationSettings
import io.github.trevarj.motd.service.NotificationSettingsImpl
import io.github.trevarj.motd.service.RosterLoadState
import io.github.trevarj.motd.service.SendAcceptance
import io.github.trevarj.motd.testing.NoopConnectionManager
import io.github.trevarj.motd.ui.chat.ComposerDraftStore
import io.github.trevarj.motd.ui.chat.ComposerPrefill
import io.github.trevarj.motd.ui.chat.NickFoolTarget
import io.github.trevarj.motd.ui.chat.ProfileTestAccountStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.consumeAsFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class ChannelInfoTopicMutationTest {
    private val dispatcher = StandardTestDispatcher()
    private lateinit var database: MotdDatabase

    @Before fun setUp() {
        Dispatchers.setMain(dispatcher)
        database =
            Room
                .inMemoryDatabaseBuilder(
                    ApplicationProvider.getApplicationContext(),
                    MotdDatabase::class.java,
                ).allowMainThreadQueries()
                .setQueryExecutor { it.run() }
                .setTransactionExecutor { it.run() }
                .build()
    }

    @After fun tearDown() {
        database.close()
        Dispatchers.resetMain()
    }

    @Test
    fun `mention queues raw nickname gestures before returning to chat`() =
        runTest {
            val drafts = ComposerDraftStore(database)
            val viewModel = viewModel(FakeConnectionManager(), drafts = drafts)
            viewModel.init(BUFFER_ID)
            viewModel.state.first { it.buffer != null }

            viewModel.mentionMember("alice") {
                assertEquals(listOf(ComposerPrefill("alice", isNickname = true)), drafts.consume(BUFFER_ID))
            }
            viewModel.mentionMember("bob") {}
            viewModel.mentionMember("bob") {}

            assertEquals(
                listOf(ComposerPrefill("bob", isNickname = true), ComposerPrefill("bob", isNickname = true)),
                drafts.consume(BUFFER_ID),
            )
            assertNull(drafts.consume(BUFFER_ID))
        }

    @Test
    fun `voice invite hands off the selected nick once and only while enabled`() =
        runTest {
            val drafts = ComposerDraftStore(database)
            val callPrefs = CallPrefs(ApplicationProvider.getApplicationContext())
            callPrefs.setEnabled(false)
            val buffers = FakeBufferRepository(BufferEntity(BUFFER_ID, 1, "#room", "#room", BufferType.CHANNEL, joined = true))
            val viewModel = viewModel(FakeConnectionManager(), buffers = buffers, drafts = drafts, callPrefs = callPrefs)
            viewModel.init(BUFFER_ID)
            viewModel.state.first { it.buffer?.joined == true }

            viewModel.startCallInvite("alice") { error("Disabled voice invites must not open chat") }
            assertNull(drafts.consume(BUFFER_ID))

            callPrefs.setEnabled(true)
            val navigated = mutableListOf<Long>()
            viewModel.startCallInvite("alice") { bufferId ->
                navigated += bufferId
                assertEquals(listOf(ComposerPrefill("", callInvite = true, callInviteNick = "alice")), drafts.consume(bufferId))
            }
            assertEquals(listOf(BUFFER_ID), navigated)
            assertNull(drafts.consume(BUFFER_ID))

            callPrefs.setEnabled(false)
            viewModel.startCallInvite("alice") { error("Disabled voice invites must not open chat") }
            assertNull(drafts.consume(BUFFER_ID))
        }

    @Test
    fun `missing client and rejected write preserve a retryable failure`() =
        runTest {
            val manager = FakeConnectionManager(accepted = false)
            val viewModel = viewModel(manager)
            viewModel.init(BUFFER_ID)

            viewModel.setTopic("draft survives")
            advanceUntilIdle()

            assertEquals(1, manager.attempts.size)
            assertEquals(BUFFER_ID to "draft survives", manager.attempts.single())
            assertEquals(TopicMutationState.Failed, viewModel.topicMutation.value)
        }

    @Test
    fun `write exception becomes retryable failure`() =
        runTest {
            val manager = FakeConnectionManager(failure = IllegalStateException("socket closed"))
            val viewModel = viewModel(manager)
            viewModel.init(BUFFER_ID)

            viewModel.setTopic("keep this text")
            advanceUntilIdle()

            assertEquals(TopicMutationState.Failed, viewModel.topicMutation.value)
        }

    @Test
    fun `accepted write is exposed before the server topic echo`() =
        runTest {
            val manager = FakeConnectionManager(accepted = true)
            val viewModel = viewModel(manager)
            viewModel.init(BUFFER_ID)

            viewModel.setTopic("sent, not yet echoed")
            advanceUntilIdle()

            assertEquals(TopicMutationState.Accepted, viewModel.topicMutation.value)
            assertEquals(listOf(BUFFER_ID to "sent, not yet echoed"), manager.attempts)
        }

    @Test
    fun `duplicate submit is ignored while the first write is pending`() =
        runTest {
            val gate = CompletableDeferred<Boolean>()
            val manager = FakeConnectionManager(gate = gate)
            val viewModel = viewModel(manager)
            viewModel.init(BUFFER_ID)

            viewModel.setTopic("first draft")
            runCurrent()
            viewModel.setTopic("second draft")

            assertEquals(TopicMutationState.Submitting, viewModel.topicMutation.value)
            assertEquals(listOf(BUFFER_ID to "first draft"), manager.attempts)
            gate.complete(true)
            advanceUntilIdle()
            assertEquals(TopicMutationState.Accepted, viewModel.topicMutation.value)
        }

    @Test
    fun `active bans use the canonical live joined room without requiring op`() =
        runTest {
            val wire = BanTransport()
            val client = readyBanClient(wire)
            val manager = banManager(client)
            val buffers = banBuffers()
            val viewModel = viewModel(manager, buffers = buffers)
            viewModel.init(BUFFER_ID)
            viewModel.openBanList()
            runCurrent()
            assertEquals(ChannelBanSheetState.Unavailable, viewModel.banList.value)
            assertTrue(wire.modes.isEmpty())

            wire.feed(":me!ident@host JOIN :+iN{rOOM}")
            runCurrent()
            manager.states.value = mapOf(OTHER_NETWORK_ID to client.state.value)
            viewModel.refreshBanList()
            runCurrent()
            assertEquals(ChannelBanSheetState.Unavailable, viewModel.banList.value)
            assertTrue(wire.modes.isEmpty())

            manager.states.value = mapOf(BAN_NETWORK_ID to client.state.value)
            viewModel.refreshBanList()
            runCurrent()
            assertEquals(listOf("MODE +iN{rOOM} +b"), wire.modes)
            wire.banList(BAN_ENTRY.mask)
            runCurrent()
            assertEquals(ChannelBanSheetState.Ready(listOf(BAN_ENTRY)), viewModel.banList.value)

            viewModel.removeActiveBan(BAN_ENTRY.mask)
            runCurrent()
            assertEquals(listOf("MODE +iN{rOOM} +b"), wire.modes)
            viewModel.closeBanList()
        }

    @Test
    fun `active ban removal rechecks op and waits for a fresh list of exact masks`() =
        runTest {
            val wire = BanTransport()
            val client = readyBanClient(wire)
            wire.feed(":me!ident@host JOIN :+In[Room]")
            runCurrent()
            val buffers = banBuffers("!")
            val rosters = MutableStateFlow<Map<Long, RosterLoadState>>(emptyMap())
            val viewModel = viewModel(banManager(client, rosters), buffers = buffers)
            viewModel.init(BUFFER_ID)
            viewModel.openBanList()
            runCurrent()
            wire.banList(BAN_ENTRY.mask)
            runCurrent()
            val ready = ChannelBanSheetState.Ready(listOf(BAN_ENTRY))
            assertEquals(ready, viewModel.banList.value)

            viewModel.removeActiveBan(BAN_ENTRY.mask.lowercase())
            viewModel.removeActiveBan(" ${BAN_ENTRY.mask}")
            assertEquals(ready, viewModel.banList.value)

            viewModel.removeActiveBan(BAN_ENTRY.mask)
            runCurrent()
            assertEquals(ready.copy(removalFailed = true), viewModel.banList.value)
            assertEquals(listOf("MODE +In[Room] +b"), wire.modes)

            rosters.value = mapOf(CANONICAL_BAN_ID to RosterLoadState.LOADED)
            buffers.members.value = listOf(MemberEntity(CANONICAL_BAN_ID, "ME", "+"))
            viewModel.removeActiveBan(BAN_ENTRY.mask)
            runCurrent()
            assertEquals(ready.copy(removalFailed = true), viewModel.banList.value)
            assertEquals(listOf("MODE +In[Room] +b"), wire.modes)

            buffers.members.value = listOf(MemberEntity(CANONICAL_BAN_ID, "ME", "!"))
            wire.rejectRemoval = true
            viewModel.removeActiveBan(BAN_ENTRY.mask)
            viewModel.removeActiveBan(BAN_ENTRY.mask)
            viewModel.refreshBanList()
            runCurrent()
            val list = "MODE +In[Room] +b"
            val remove = "MODE +In[Room] -b ${BAN_ENTRY.mask}"
            assertEquals(listOf(list, remove, list), wire.modes)
            assertEquals(ready.copy(removingMask = BAN_ENTRY.mask), viewModel.banList.value)
            wire.banList(BAN_ENTRY.mask)
            runCurrent()
            assertEquals(ready.copy(removalFailed = true), viewModel.banList.value)

            wire.rejectRemoval = false
            viewModel.removeActiveBan(BAN_ENTRY.mask)
            runCurrent()
            assertEquals(listOf(list, remove, list, remove, list), wire.modes)
            assertEquals(ready.copy(removingMask = BAN_ENTRY.mask), viewModel.banList.value)
            wire.banList()
            runCurrent()
            assertEquals(ChannelBanSheetState.Ready(emptyList()), viewModel.banList.value)
            viewModel.closeBanList()
        }

    @Test
    fun `active bans discard replies after leaving the route or losing the live socket`() =
        runTest {
            val wire = BanTransport()
            val client = readyBanClient(wire)
            wire.feed(":me!ident@host JOIN :+In[Room]")
            runCurrent()
            val manager = banManager(client)
            val viewModel = viewModel(manager, buffers = banBuffers("!"))
            viewModel.init(BUFFER_ID)
            viewModel.openBanList()
            runCurrent()
            assertEquals(ChannelBanSheetState.Loading, viewModel.banList.value)
            viewModel.init(CANONICAL_BAN_ID)
            wire.banList(BAN_ENTRY.mask)
            runCurrent()
            assertEquals(ChannelBanSheetState.Closed, viewModel.banList.value)

            viewModel.openBanList()
            runCurrent()
            wire.banList(BAN_ENTRY.mask)
            runCurrent()
            assertEquals(ChannelBanSheetState.Ready(listOf(BAN_ENTRY)), viewModel.banList.value)
            viewModel.refreshBanList()
            runCurrent()
            assertEquals(ChannelBanSheetState.Loading, viewModel.banList.value)
            client.stop()
            runCurrent()
            assertEquals(ChannelBanSheetState.Unavailable, viewModel.banList.value)
            viewModel.removeActiveBan(BAN_ENTRY.mask)
            runCurrent()
            assertEquals(List(3) { "MODE +In[Room] +b" }, wire.modes)
            viewModel.closeBanList()
        }

    @Test
    fun `accepted invite publishes replay-safe feedback until acknowledged`() =
        runTest {
            val manager = FakeConnectionManager(inviteAccepted = true)
            val viewModel = viewModel(manager)
            var result: Boolean? = null

            viewModel.invite(JoinedChannelRow(BUFFER_ID, 1, "#room"), "alice") { result = it }
            advanceUntilIdle()

            assertEquals(listOf(BUFFER_ID to "alice"), manager.inviteAttempts)
            assertEquals(true, result)
            val pending = viewModel.inviteFeedback.value!!
            assertEquals(ChannelToolEvent.InviteRequestSent("alice", "#room"), pending.event)
            viewModel.acknowledgeInviteFeedback(pending.id)
            assertEquals(null, viewModel.inviteFeedback.value)
        }

    @Test
    fun `rejected invite publishes failure and keeps picker open`() =
        runTest {
            val manager = FakeConnectionManager(inviteAccepted = false)
            val viewModel = viewModel(manager)
            var result: Boolean? = null

            viewModel.invite(JoinedChannelRow(BUFFER_ID, 1, "#room"), "alice") { result = it }
            advanceUntilIdle()

            assertEquals(false, result)
            assertEquals(ChannelToolEvent.InviteSendFailed, viewModel.inviteFeedback.value?.event)
        }

    @Test
    fun `missing buffer does not emit leave navigation`() =
        runTest {
            val viewModel = viewModel(FakeConnectionManager(partAccepted = true))
            val events = mutableListOf<ChannelInfoOperationEvent>()
            val collector = backgroundScope.launch { viewModel.operationEvents.collect(events::add) }
            runCurrent()

            viewModel.part()
            advanceUntilIdle()

            assertEquals(LeaveMutationState.Failed, viewModel.leaveMutation.value)
            assertTrue(events.isEmpty())
            collector.cancelAndJoin()
        }

    @Test
    fun `missing client does not emit leave navigation`() =
        runTest {
            assertRejectedLeaveDoesNotNavigate(FakeConnectionManager(partAccepted = false))
        }

    @Test
    fun `non ready client does not emit leave navigation`() =
        runTest {
            assertRejectedLeaveDoesNotNavigate(FakeConnectionManager(partAccepted = false))
        }

    @Test
    fun `rejected PART write does not emit leave navigation`() =
        runTest {
            assertRejectedLeaveDoesNotNavigate(FakeConnectionManager(partAccepted = false))
        }

    @Test
    fun `throwing PART write does not emit leave navigation`() =
        runTest {
            assertRejectedLeaveDoesNotNavigate(FakeConnectionManager(partFailure = IllegalStateException("socket closed")))
        }

    @Test
    fun `accepted PART emits navigation exactly once`() =
        runTest {
            val manager = FakeConnectionManager(partAccepted = true)
            val viewModel = viewModel(manager)
            viewModel.init(BUFFER_ID)
            val events = mutableListOf<ChannelInfoOperationEvent>()
            val collector = backgroundScope.launch { viewModel.operationEvents.collect(events::add) }
            runCurrent()

            viewModel.part()
            viewModel.part()
            advanceUntilIdle()

            assertEquals(listOf(BUFFER_ID), manager.partAttempts)
            assertEquals(listOf(ChannelInfoOperationEvent.LeaveAccepted), events)
            assertEquals(LeaveMutationState.Idle, viewModel.leaveMutation.value)
            collector.cancelAndJoin()
        }

    @Test
    fun `stale redirect route edits canonical channel policy and watch without changing its sibling`() =
        runTest {
            val clock = AppClock { testScheduler.currentTime }
            val notificationSettings =
                NotificationSettingsImpl(
                    scope = backgroundScope,
                    clock = clock,
                    onExpired = {},
                )
            val canonical = BufferEntity(BUFFER_ID, 1, "#room", "#room", BufferType.CHANNEL, muted = true)
            val viewModel =
                viewModel(
                    manager = FakeConnectionManager(),
                    buffers = FakeBufferRepository(canonical),
                    notificationSettings = notificationSettings,
                    clock = clock,
                )
            viewModel.init(42)
            viewModel.state.first { it.buffer != null }
            backgroundScope.launch { viewModel.notificationSummary.collect() }
            notificationSettings.setServer(canonical.networkId, NotificationMode.ALL)
            notificationSettings.startWatch(99, null)
            val sibling = notificationSettings.resolve(canonical.networkId, 99)

            viewModel.setChannelNotificationMode(NotificationMode.OFF).join()
            viewModel.startWatch(ChannelWatchDuration.FOREVER).join()
            runCurrent()

            val watched = viewModel.notificationSummary.value
            assertEquals(NotificationMode.OFF, notificationSettings.resolve(canonical.networkId, canonical.id)?.mode)
            assertEquals(NotificationMode.OFF, watched.mode)
            assertEquals(NotificationMode.OFF, watched.channelOverride)
            assertEquals(NotificationScope.CHANNEL, watched.source)
            assertEquals(NotificationMode.ALL, watched.parentMode)
            assertEquals(canonical.id, watched.watch?.bufferId)
            assertTrue(watched.muted)
            assertNull(notificationSettings.resolve(canonical.networkId, 42)?.watch)
            assertEquals(NotificationScope.SERVER, notificationSettings.resolve(canonical.networkId, 42)?.source)

            viewModel.stopWatch().join()
            runCurrent()
            assertNull(viewModel.notificationSummary.value.watch)
            assertEquals(NotificationMode.OFF, viewModel.notificationSummary.value.mode)
            assertEquals(sibling, notificationSettings.resolve(canonical.networkId, 99))

            viewModel.setChannelNotificationMode(null).join()
            runCurrent()
            assertEquals(NotificationMode.ALL, viewModel.notificationSummary.value.mode)
            assertEquals(NotificationScope.SERVER, viewModel.notificationSummary.value.source)
            assertNull(viewModel.notificationSummary.value.channelOverride)
            assertTrue(viewModel.notificationSummary.value.muted)
            assertEquals(sibling, notificationSettings.resolve(canonical.networkId, 99))
        }

    @Test
    fun `failed notification writes report feedback without changing known policy or sibling watches`() =
        runTest {
            val clock = AppClock { testScheduler.currentTime }
            var failSave = false
            val notificationSettings =
                NotificationSettingsImpl(
                    scope = backgroundScope,
                    clock = clock,
                    onExpired = {},
                    save = { if (failSave) throw java.io.IOException("disk full") },
                )
            notificationSettings.setChannel(BUFFER_ID, NotificationMode.OFF)
            notificationSettings.startWatch(BUFFER_ID, null)
            notificationSettings.startWatch(99, null)
            val viewModel = viewModel(FakeConnectionManager(partAccepted = true), notificationSettings = notificationSettings, clock = clock)
            viewModel.init(BUFFER_ID)
            viewModel.state.first { it.buffer != null }
            backgroundScope.launch { viewModel.notificationSummary.collect() }
            val events = mutableListOf<ChannelInfoOperationEvent>()
            backgroundScope.launch { viewModel.operationEvents.collect(events::add) }
            runCurrent()
            val before = viewModel.notificationSummary.value
            val persisted = notificationSettings.state.value
            failSave = true

            viewModel.setChannelNotificationMode(NotificationMode.ALL).join()
            viewModel.startWatch(ChannelWatchDuration.MIN_15).join()
            viewModel.stopWatch().join()
            runCurrent()

            assertEquals(persisted, notificationSettings.state.value)
            assertEquals(before, viewModel.notificationSummary.value)
            assertEquals(List(3) { ChannelInfoOperationEvent.NotificationSettingsWriteFailed }, events)

            viewModel.part()
            runCurrent()
            assertEquals(
                List(3) { ChannelInfoOperationEvent.NotificationSettingsWriteFailed } + ChannelInfoOperationEvent.LeaveAccepted,
                events,
            )
        }

    @Test
    fun `notification exceptions report failure but cancellation emits no feedback`() =
        runTest {
            var failure: Exception = java.io.IOException("failed write")
            val notificationSettings =
                object : NotificationSettings by NotificationSettings.Noop {
                    override suspend fun setChannel(
                        bufferId: Long,
                        mode: NotificationMode?,
                    ): Boolean = throw failure

                    override suspend fun startWatch(
                        bufferId: Long,
                        durationMs: Long?,
                    ): Boolean = throw failure

                    override suspend fun stopWatch(bufferId: Long): Boolean = throw failure
                }
            val viewModel = viewModel(FakeConnectionManager(), notificationSettings = notificationSettings)
            viewModel.init(BUFFER_ID)
            viewModel.state.first { it.buffer != null }
            val events = mutableListOf<ChannelInfoOperationEvent>()
            backgroundScope.launch { viewModel.operationEvents.collect(events::add) }
            runCurrent()
            viewModel.setChannelNotificationMode(NotificationMode.OFF).join()
            runCurrent()
            assertEquals(listOf(ChannelInfoOperationEvent.NotificationSettingsWriteFailed), events)

            failure = CancellationException("leaving screen")
            val start = viewModel.startWatch(ChannelWatchDuration.FOREVER)
            start.join()
            val stop = viewModel.stopWatch()
            stop.join()
            runCurrent()
            assertTrue(start.isCancelled)
            assertTrue(stop.isCancelled)
            assertEquals(listOf(ChannelInfoOperationEvent.NotificationSettingsWriteFailed), events)
        }

    @Test
    fun `finite watch countdown expires back to policy and mute even when cleanup cannot save`() =
        runTest {
            val clock = AppClock { testScheduler.currentTime }
            var failSave = false
            val notificationSettings =
                NotificationSettingsImpl(
                    scope = backgroundScope,
                    clock = clock,
                    onExpired = {},
                    save = { if (failSave) throw java.io.IOException("disk full") },
                )
            val canonical = BufferEntity(BUFFER_ID, 1, "#room", "#room", BufferType.CHANNEL, muted = true)
            val viewModel =
                viewModel(
                    FakeConnectionManager(),
                    buffers = FakeBufferRepository(canonical),
                    notificationSettings = notificationSettings,
                    clock = clock,
                )
            viewModel.init(BUFFER_ID)
            viewModel.state.first { it.buffer != null }
            backgroundScope.launch { viewModel.notificationSummary.collect() }
            viewModel.setChannelNotificationMode(NotificationMode.OFF).join()
            viewModel.startWatch(ChannelWatchDuration.MIN_15).join()
            runCurrent()
            assertEquals(15, viewModel.notificationSummary.value.minutesLeft)
            val persisted = notificationSettings.state.value
            failSave = true

            advanceTimeBy(60_000)
            runCurrent()
            assertEquals(14, viewModel.notificationSummary.value.minutesLeft)
            advanceTimeBy(14 * 60_000L)
            runCurrent()

            assertEquals(persisted, notificationSettings.state.value)
            assertNull(viewModel.notificationSummary.value.watch)
            assertEquals(NotificationMode.OFF, viewModel.notificationSummary.value.mode)
            assertEquals(NotificationScope.CHANNEL, viewModel.notificationSummary.value.source)
            assertTrue(viewModel.notificationSummary.value.muted)
        }

    @Test
    fun `channel profile edits and removes the verified local account before the overlapping legacy nickname`() =
        runTest {
            val wire = BanTransport()
            val client = readyBanClient(wire, accountTag = true)
            val settings = FakeSettingsRepository()
            val remote = mapOf("Stable" to FoolPreferences(FoolsMode.HIDE))
            val local = FoolPreferences(FoolsMode.COLLAPSE)
            settings.settings.value =
                Settings(
                    fools = setOf("renamed"),
                    foolPreferences = mapOf("renamed" to FoolPreferences(FoolsMode.BLUR)),
                    foolAccounts = mapOf(BAN_NETWORK_ID to mapOf("Stable" to local), OTHER_NETWORK_ID to remote),
                )
            val vm = viewModel(banManager(client), buffers = banBuffers(), settings = settings)
            vm.init(BUFFER_ID)
            vm.state.first { it.buffer?.id == CANONICAL_BAN_ID }

            suspend fun openProfile() {
                vm.openNickSheet("Renamed")
                runCurrent()
                assertNull(vm.nickSheet.value?.fool)
                wire.feed(":srv 330 me RENAMED Stable :is logged in as")
                wire.feed(":srv 318 me RENAMED :End of WHOIS")
            }

            try {
                openProfile()
                val member = checkNotNull(vm.nickSheet.first { it?.fool != null }?.fool)
                assertEquals(NickFoolTarget.Account("Stable", BAN_NETWORK_ID), member.target)
                assertEquals(local, member.preferences)
                vm.editFool(member)
                vm.updateFoolPreferences(member.target) { it.copy(notifyDirectMessages = true) }
                val edited = local.copy(notifyDirectMessages = true)
                vm.nickSheet.first { it?.fool?.preferences == edited }
                val accountPreferences = settings.settings.value.foolAccounts[BAN_NETWORK_ID]
                assertEquals(edited, accountPreferences?.get("Stable"))
                openProfile()
                val remove = checkNotNull(vm.nickSheet.first { it?.fool != null }?.fool)
                vm.toggleFool(remove)
                val nickname = checkNotNull(vm.nickSheet.first { it?.fool?.target is NickFoolTarget.Nickname }?.fool)
                assertEquals("Renamed", nickname.target.name)
                assertEquals(FoolPreferences(FoolsMode.BLUR), nickname.preferences)
                assertEquals(mapOf(OTHER_NETWORK_ID to remote), settings.settings.value.foolAccounts)
                assertEquals(setOf("renamed"), settings.settings.value.fools)
            } finally {
                vm.dismissNickSheet()
                client.stop()
            }
        }

    @Test
    fun `fool controls serialize rapid distinct changes while writes and settings emissions are delayed`() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            val settings =
                FakeSettingsRepository().apply {
                    this.settings.value = Settings(fools = setOf("Nick[", "nick{"))
                    foolWriteGate = gate
                }
            val viewModel = viewModel(FakeConnectionManager(), settings = settings)
            viewModel.init(BUFFER_ID)
            viewModel.state.first { it.buffer != null }

            viewModel.openNickSheet("NICK{")
            val fool = checkNotNull(viewModel.nickSheet.first { it?.fool != null }?.fool)
            viewModel.editFool(fool)
            viewModel.updateFoolPreferences(fool.target) { it.copy(notifyMentions = true) }
            viewModel.updateFoolPreferences(fool.target) { it.copy(notifyDirectMessages = true) }
            viewModel.updateFoolPreferences(fool.target) { it.copy(visibility = FoolsMode.COLLAPSE) }
            runCurrent()
            assertEquals(listOf(FoolPreferences(notifyMentions = true)), settings.foolWrites)
            assertTrue(
                settings.settings.value.foolPreferences
                    .isEmpty(),
            )

            gate.complete(Unit)
            advanceUntilIdle()
            val saved = FoolPreferences(FoolsMode.COLLAPSE, notifyMentions = true, notifyDirectMessages = true)
            assertEquals(mapOf("Nick[" to saved, "nick{" to saved), settings.settings.value.foolPreferences)
            assertEquals(
                listOf(FoolPreferences(notifyMentions = true), FoolPreferences(notifyMentions = true, notifyDirectMessages = true), saved),
                settings.foolWrites,
            )
        }

    private suspend fun TestScope.assertRejectedLeaveDoesNotNavigate(manager: FakeConnectionManager) {
        val viewModel = viewModel(manager)
        viewModel.init(BUFFER_ID)
        val events = mutableListOf<ChannelInfoOperationEvent>()
        val collector = backgroundScope.launch { viewModel.operationEvents.collect(events::add) }
        runCurrent()

        viewModel.part()
        advanceUntilIdle()

        assertEquals(listOf(BUFFER_ID), manager.partAttempts)
        assertEquals(LeaveMutationState.Failed, viewModel.leaveMutation.value)
        assertTrue(events.isEmpty())
        collector.cancelAndJoin()
    }

    private fun viewModel(
        manager: ConnectionManager,
        buffers: BufferRepository = FakeBufferRepository(),
        notificationSettings: NotificationSettings = NotificationSettings.Noop,
        clock: AppClock = AppClock(System::currentTimeMillis),
        settings: FakeSettingsRepository = FakeSettingsRepository(),
        drafts: ComposerDraftStore = ComposerDraftStore(database),
        callPrefs: CallPrefs = CallPrefs(ApplicationProvider.getApplicationContext()),
    ) = ChannelInfoViewModel(
        bufferRepository = buffers,
        connectionManager = manager,
        draftStore = drafts,
        settingsRepository = settings,
        foolAccountStore = ProfileTestAccountStore(settings.settings),
        userDao = database.userDao(),
        networkIdentityDao = database.networkIdentityDao(),
        networkDao = database.networkDao(),
        networkIgnoreRepository =
            NetworkIgnoreRepositoryImpl(database, database.networkIgnoreDao(), database.bufferDao(), NetworkIgnoreCache(database.networkIgnoreDao())),
        callPrefs = callPrefs,
        notificationSettings = notificationSettings,
        clock = clock,
    )

    private fun banManager(
        client: IrcClient,
        rosters: StateFlow<Map<Long, RosterLoadState>> = MutableStateFlow(mapOf(CANONICAL_BAN_ID to RosterLoadState.LOADED)),
    ) = object : NoopConnectionManager(mapOf(BAN_NETWORK_ID to client.state.value)) {
        override val rosterStates: StateFlow<Map<Long, RosterLoadState>> = rosters

        override fun clientFor(networkId: Long): IrcClient? = client.takeIf { networkId == BAN_NETWORK_ID }
    }

    private fun banBuffers(prefixes: String = "") =
        FakeBufferRepository(
            buffer = BufferEntity(CANONICAL_BAN_ID, BAN_NETWORK_ID, "internal-room-key", "+In[Room]", BufferType.CHANNEL, joined = true),
            members = MutableStateFlow(listOf(MemberEntity(CANONICAL_BAN_ID, "ME", prefixes))),
        )

    private suspend fun TestScope.readyBanClient(
        wire: BanTransport,
        accountTag: Boolean = false,
    ): IrcClient {
        val client =
            IrcClient(
                IrcClientConfig("irc.example", 6697, true, "me", "me", "Me"),
                TransportFactory { _, _, _, _, _ -> wire },
                backgroundScope,
            )
        client.start()
        runCurrent()
        val caps = if (accountTag) "batch message-tags server-time account-tag" else "batch message-tags server-time"
        wire.feed(":srv CAP * LS :$caps")
        runCurrent()
        wire.feed(":srv CAP me ACK :$caps")
        wire.feed(":srv 005 me CHANTYPES=+ CASEMAPPING=rfc1459 PREFIX=(ov)!+ :supported")
        wire.feed(":srv 001 me :Welcome")
        runCurrent()
        check(client.state.value is IrcClientState.Ready)
        return client
    }

    private class BanTransport : IrcTransport {
        override val isSecure: Boolean = true
        private val inbound = Channel<String>(Channel.UNLIMITED)
        val modes = mutableListOf<String>()
        var rejectRemoval = false

        override suspend fun connect() = Unit

        override val incoming = inbound.consumeAsFlow()

        override suspend fun send(line: String) {
            if (!line.startsWith("MODE ")) return
            modes += line
            check(!rejectRemoval || " -b " !in line)
        }

        override suspend fun close() {
            inbound.close()
        }

        suspend fun feed(line: String) {
            inbound.send(line)
        }

        suspend fun banList(mask: String? = null) {
            if (mask != null) feed(":srv 367 me +IN{ROOM} $mask setter 123")
            feed(":srv 368 me +IN{ROOM} :End of channel ban list")
        }
    }

    private class FakeBufferRepository(
        private val buffer: BufferEntity = BufferEntity(BUFFER_ID, 1, "#room", "#room", BufferType.CHANNEL),
        val members: MutableStateFlow<List<MemberEntity>> = MutableStateFlow(emptyList()),
    ) : BufferRepository {
        override fun observeChatList(): Flow<List<ChatListRow>> = flowOf(emptyList())

        override fun observeBuffer(id: Long): Flow<BufferEntity?> = flowOf(buffer)

        override fun observeMembers(bufferId: Long): Flow<List<MemberEntity>> = members

        override suspend fun setPinned(
            id: Long,
            pinned: Boolean,
        ) = Unit

        override suspend fun setAnchored(
            id: Long,
            anchored: Boolean,
        ) = Unit

        override suspend fun reorderAnchored(orderedIds: List<Long>) = Unit

        override suspend fun setMuted(
            id: Long,
            muted: Boolean,
        ): MuteBacklogSuppression? = null

        override suspend fun setLayoutDensityOverride(
            id: Long,
            layout: LayoutDensity?,
        ): Boolean = true

        override suspend fun setCompactNickBracketsOverride(
            id: Long,
            brackets: io.github.trevarj.motd.data.prefs.CompactNickBrackets?,
        ): Boolean = true

        override suspend fun setMessageBackgroundOpacityOverride(
            id: Long,
            percent: Int?,
        ): Boolean = true

        override suspend fun setMessageBackgroundBlurOverride(
            id: Long,
            intensity: Int?,
        ): Boolean = true

        override suspend fun setTwoLineMessageBordersOverride(
            id: Long,
            enabled: Boolean?,
        ): Boolean = true

        override suspend fun setPresenceModeOverride(
            id: Long,
            mode: PresenceMode?,
        ): Boolean = true

        override suspend fun setHistorySyncModeOverride(
            id: Long,
            mode: HistorySyncMode?,
        ): Boolean = error("Unexpected history sync mode override write")

        override suspend fun deleteBuffer(id: Long) = Unit
    }

    private class FakeConnectionManager(
        private val accepted: Boolean = false,
        private val failure: Throwable? = null,
        private val gate: CompletableDeferred<Boolean>? = null,
        private val partAccepted: Boolean = false,
        private val partFailure: Throwable? = null,
        private val inviteAccepted: Boolean = false,
    ) : NoopConnectionManager() {
        val attempts = mutableListOf<Pair<Long, String>>()

        val partAttempts = mutableListOf<Long>()
        val inviteAttempts = mutableListOf<Pair<Long, String>>()

        override suspend fun inviteToChannel(
            bufferId: Long,
            nick: String,
        ): Boolean {
            inviteAttempts += bufferId to nick
            return inviteAccepted
        }

        override suspend fun partChannelForClose(
            bufferId: Long,
            reason: String?,
        ): Boolean {
            partAttempts += bufferId
            partFailure?.let { throw it }
            return partAccepted
        }

        override suspend fun setChannelTopic(
            bufferId: Long,
            topic: String,
        ): Boolean {
            attempts += bufferId to topic
            failure?.let { throw it }
            return gate?.await() ?: accepted
        }

        override suspend fun ensureQueryBuffer(
            networkId: Long,
            nick: String,
        ): Long = 0

        override suspend fun ensureServerBuffer(networkId: Long): Long = 0
    }

    private class FakeSettingsRepository : SettingsRepository {
        override val settings = MutableStateFlow(Settings())
        var foolWriteGate: CompletableDeferred<Unit>? = null
        val foolWrites = mutableListOf<FoolPreferences>()

        override suspend fun setThemeMode(m: ThemeMode) = Unit

        override suspend fun setDynamicColor(enabled: Boolean) = Unit

        override suspend fun setDeliveryMode(m: DeliveryMode) = Unit

        override suspend fun setNotificationPreview(preview: io.github.trevarj.motd.service.NotificationPreview) = Unit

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
            foolWrites += preferences
            foolWriteGate?.await()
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

        override suspend fun setChatWallpaper(w: ChatWallpaper) = Unit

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

    private companion object {
        const val BUFFER_ID = 1L
        const val CANONICAL_BAN_ID = 8L
        const val BAN_NETWORK_ID = 2L
        const val OTHER_NETWORK_ID = 3L
        val BAN_ENTRY = ChannelBanEntry(mask = "Mixed!*@Host.Example", setter = "setter", setAtEpochSeconds = 123)
    }
}
