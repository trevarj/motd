package io.github.trevarj.motd.service

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.test.core.app.ApplicationProvider
import dagger.Lazy
import io.github.trevarj.motd.avatar.AvatarCoordinator
import io.github.trevarj.motd.avatar.AvatarDatabase
import io.github.trevarj.motd.avatar.AvatarPrefsImpl
import io.github.trevarj.motd.avatar.AvatarStoreImpl
import io.github.trevarj.motd.avatar.LocalAvatarStore
import io.github.trevarj.motd.avatar.METADATA_V3_CAP
import io.github.trevarj.motd.bouncer.BouncerServClientImpl
import io.github.trevarj.motd.bouncer.ConnectionBouncerServSessionProvider
import io.github.trevarj.motd.data.db.BufferEntity
import io.github.trevarj.motd.data.db.BufferType
import io.github.trevarj.motd.data.db.ComposerDelivery
import io.github.trevarj.motd.data.db.ComposerDraftEntity
import io.github.trevarj.motd.data.db.MessageEntity
import io.github.trevarj.motd.data.db.MessageKind
import io.github.trevarj.motd.data.db.MotdDatabase
import io.github.trevarj.motd.data.db.NetworkEntity
import io.github.trevarj.motd.data.db.NetworkRole
import io.github.trevarj.motd.data.db.ScheduledMessageEntity
import io.github.trevarj.motd.data.db.ircTarget
import io.github.trevarj.motd.data.prefs.BouncerKindPrefsImpl
import io.github.trevarj.motd.data.prefs.DataStoreSettingsRepository
import io.github.trevarj.motd.data.prefs.InviteEnrollmentStore
import io.github.trevarj.motd.data.prefs.ReplyPrefsImpl
import io.github.trevarj.motd.data.sync.ChatSoundPlayer
import io.github.trevarj.motd.data.sync.EventProcessor
import io.github.trevarj.motd.data.sync.HistoryGapFillCoordinator
import io.github.trevarj.motd.data.sync.HistoryPageLoader
import io.github.trevarj.motd.data.sync.HistoryPruner
import io.github.trevarj.motd.data.sync.MessageNotifier
import io.github.trevarj.motd.data.sync.OutgoingEventPlan
import io.github.trevarj.motd.data.sync.TypingTrackerImpl
import io.github.trevarj.motd.di.AppClock
import io.github.trevarj.motd.diagnostics.DiagnosticLogger
import io.github.trevarj.motd.irc.client.IrcClient
import io.github.trevarj.motd.irc.client.IrcClientConfig
import io.github.trevarj.motd.irc.event.IrcClientState
import io.github.trevarj.motd.irc.event.IrcEvent
import io.github.trevarj.motd.irc.proto.IrcMessage
import io.github.trevarj.motd.irc.transport.IrcTransport
import io.github.trevarj.motd.irc.transport.OkioLineTransport
import io.github.trevarj.motd.irc.transport.TransportFactory
import io.github.trevarj.motd.push.NoopPushHealthStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.consumeAsFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.CoroutineContext

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class NotificationReplyReadinessTest {
    @Test
    fun alreadyReadyJoinedChannelSubmitsOnceWithoutReplacingIt() =
        runTest {
            val transport = RecordingTransport()
            val client = newClient(transport)
            ready(client, transport)
            transport.feed(":me!user@host JOIN #ROOM")
            runCurrent()
            val buffer =
                BufferEntity(
                    networkId = 1,
                    name = "#internal-alias",
                    displayName = "#room",
                    type = BufferType.CHANNEL,
                    joined = true,
                )
            val snapshots = MutableStateFlow(snapshot(client))
            var starts = 0
            val result =
                sendNotificationReplyWhenReady(
                    1,
                    buffer.type,
                    buffer.ircTarget,
                    snapshots,
                    start = { starts++ },
                    reconnect = { error("a Ready channel must await its normal JOIN, not reconnect") },
                    submit = { prepared ->
                        assertSame(client, prepared)
                        send(prepared, buffer.ircTarget, "public voice reply")
                    },
                )

            assertEquals(SendAcceptance.Accepted(emptyList()), result)
            assertEquals(1, starts)
            assertEquals(listOf("PRIVMSG #room :public voice reply"), transport.messages())
        }

    @Test
    fun delayedSelfJoinWaitsWithoutSubmittingOrReconnectingEarly() =
        runTest {
            val transport = RecordingTransport()
            val client = newClient(transport)
            ready(client, transport)
            val snapshots = MutableStateFlow(snapshot(client))
            val reply =
                async {
                    sendNotificationReplyWhenReady(
                        1,
                        BufferType.CHANNEL,
                        "#room",
                        snapshots,
                        start = {},
                        reconnect = { error("the current client is Ready") },
                        submit = { send(it, "#room", "after join") },
                    )
                }
            transport.feed(":peer!user@host JOIN #room")
            runCurrent()
            advanceTimeBy(4_000)
            runCurrent()
            assertFalse(reply.isCompleted)
            assertEquals(emptyList<String>(), transport.messages())

            transport.feed(":me!user@host JOIN #room")
            runCurrent()

            assertEquals(SendAcceptance.Accepted(emptyList()), reply.await())
            assertEquals(listOf("PRIVMSG #room :after join"), transport.messages())
        }

    @Test
    fun rememberedRoomMembershipDoesNotQualifyTheCurrentSocket() =
        runTest {
            val room = BufferEntity(networkId = 1, name = "#room", displayName = "#room", type = BufferType.CHANNEL, joined = true)
            val transport = RecordingTransport()
            val client = newClient(transport)
            ready(client, transport)
            val reply =
                async {
                    sendNotificationReplyWhenReady(
                        1,
                        room.type,
                        room.ircTarget,
                        MutableStateFlow(snapshot(client)),
                        start = {},
                        reconnect = { error("Ready is not a reconnect trigger") },
                        submit = { send(it, room.ircTarget, "must not be queued") },
                    )
                }
            runCurrent()
            advanceTimeBy(4_999)
            runCurrent()
            assertFalse(reply.isCompleted)
            advanceTimeBy(1)
            runCurrent()

            assertEquals(SendAcceptance.Rejected(SendRejectionReason.CONNECTION_UNAVAILABLE), reply.await())
            transport.feed(":me!user@host JOIN #room")
            runCurrent()
            assertEquals(emptyList<String>(), transport.messages())
        }

    @Test
    fun replacingAnEqualReadyStateSwitchesMembershipObservationToTheExactClient() =
        runTest {
            val oldTransport = RecordingTransport()
            val oldClient = newClient(oldTransport)
            ready(oldClient, oldTransport)
            val newTransport = RecordingTransport()
            val newClient = newClient(newTransport)
            ready(newClient, newTransport)
            val snapshots = MutableStateFlow(snapshot(oldClient))
            val waiter = async { awaitNotificationReplyClient(1, BufferType.CHANNEL, "#room", snapshots) }
            runCurrent()
            // The state-only projection stays unchanged; physical connection identity does not.
            snapshots.value = snapshots.value.copy(actors = snapshot(newClient, generation = 2).actors)
            runCurrent()
            oldTransport.feed(":me!user@host JOIN #room")
            runCurrent()
            assertFalse(waiter.isCompleted)

            newTransport.feed(":me!user@host JOIN #ROOM")
            runCurrent()

            assertSame(newClient, waiter.await())
        }

    @Test
    fun disconnectedReplyRequestsOneReconnectButNeverSubmitsAfterItsDeadline() =
        runTest {
            val transport = RecordingTransport()
            val client = newClient(transport)
            val snapshots = MutableStateFlow(snapshot(client))
            val reconnects = mutableListOf<Long>()
            val reply =
                async {
                    sendNotificationReplyWhenReady(
                        1,
                        BufferType.CHANNEL,
                        "#room",
                        snapshots,
                        start = {},
                        reconnect = { reconnects += it },
                        submit = { send(it, "#room", "expired voice reply") },
                    )
                }
            runCurrent()
            assertEquals(listOf(1L), reconnects)
            advanceTimeBy(5_000)
            runCurrent()
            assertEquals(SendAcceptance.Rejected(SendRejectionReason.CONNECTION_UNAVAILABLE), reply.await())

            ready(client, transport)
            transport.feed(":me!user@host JOIN #room")
            runCurrent()
            assertEquals(emptyList<String>(), transport.messages())
            assertEquals(listOf(1L), reconnects)
        }

    @Test
    fun registryStartupAndReconnectPrecedeAQuerySendWithoutRequiringChannelMembership() =
        runTest {
            val transport = RecordingTransport()
            val client = newClient(transport)
            val snapshots = MutableStateFlow(ConnectionRegistrySnapshot())
            val reconnects = mutableListOf<Long>()
            val reply =
                async {
                    sendNotificationReplyWhenReady(
                        1,
                        BufferType.QUERY,
                        "alice",
                        snapshots,
                        start = { snapshots.value = snapshot(client) },
                        reconnect = { reconnects += it },
                        submit = { send(it, "alice", "private voice reply") },
                    )
                }
            runCurrent()
            assertEquals(listOf(1L), reconnects)
            assertFalse(reply.isCompleted)
            ready(client, transport)
            runCurrent()

            assertEquals(SendAcceptance.Accepted(emptyList()), reply.await())
            assertTrue(client.joinedChannels.value.isEmpty())
            assertEquals(listOf("PRIVMSG alice :private voice reply"), transport.messages())
        }

    @Test
    fun submissionIsNotCancelledByTheReadinessDeadline() =
        runTest {
            val transport = RecordingTransport()
            val client = newClient(transport)
            ready(client, transport)
            val reply =
                async {
                    sendNotificationReplyWhenReady(
                        1,
                        BufferType.QUERY,
                        "alice",
                        MutableStateFlow(snapshot(client)),
                        start = {},
                        reconnect = { error("already Ready") },
                        submit = {
                            delay(6_000)
                            send(it, "alice", "slow write")
                        },
                    )
                }
            runCurrent()
            advanceTimeBy(5_000)
            runCurrent()
            assertFalse(reply.isCompleted)
            advanceTimeBy(1_000)
            runCurrent()

            assertEquals(SendAcceptance.Accepted(emptyList()), reply.await())
            assertEquals(listOf("PRIVMSG alice :slow write"), transport.messages())
        }

    @Test
    fun startupAndReconnectExceptionsRejectWithoutSubmitting() =
        runTest {
            val snapshots = MutableStateFlow(ConnectionRegistrySnapshot())
            assertEquals(
                SendAcceptance.Rejected(SendRejectionReason.CONNECTION_UNAVAILABLE),
                sendNotificationReplyWhenReady(
                    1,
                    BufferType.QUERY,
                    "alice",
                    snapshots,
                    start = { error("startup failed") },
                    reconnect = { error("must not reconnect after failed startup") },
                    submit = { error("must not persist") },
                ),
            )
            assertEquals(
                SendAcceptance.Rejected(SendRejectionReason.CONNECTION_UNAVAILABLE),
                sendNotificationReplyWhenReady(
                    1,
                    BufferType.QUERY,
                    "alice",
                    snapshots,
                    start = {},
                    reconnect = { error("reconnect failed") },
                    submit = { error("must not persist") },
                ),
            )
        }

    @Test
    fun startupConsumesTheSameFiveSecondReadinessWindow() =
        runTest {
            var reconnects = 0
            val reply =
                async {
                    sendNotificationReplyWhenReady(
                        1,
                        BufferType.QUERY,
                        "alice",
                        MutableStateFlow(ConnectionRegistrySnapshot()),
                        start = { delay(6_000) },
                        reconnect = { reconnects++ },
                        submit = { error("startup timed out") },
                    )
                }
            runCurrent()
            advanceTimeBy(5_000)
            runCurrent()

            assertEquals(SendAcceptance.Rejected(SendRejectionReason.CONNECTION_UNAVAILABLE), reply.await())
            assertEquals(0, reconnects)
        }

    @Test
    fun externalCancellationPropagatesAndLeavesNoLateSubmission() =
        runTest {
            val snapshots = MutableStateFlow(ConnectionRegistrySnapshot())
            var propagated = false
            var returned = false
            val reply =
                launch {
                    try {
                        sendNotificationReplyWhenReady(
                            1,
                            BufferType.QUERY,
                            "alice",
                            snapshots,
                            start = {},
                            reconnect = {},
                            submit = { error("cancelled operation must not submit") },
                        )
                        returned = true
                    } catch (cancelled: CancellationException) {
                        propagated = true
                        throw cancelled
                    }
                }
            runCurrent()
            reply.cancelAndJoin()
            assertTrue(propagated)
            assertFalse(returned)

            val transport = RecordingTransport()
            val client = newClient(transport)
            ready(client, transport)
            snapshots.value = snapshot(client)
            runCurrent()
            assertEquals(emptyList<String>(), transport.messages())
        }

    @Test
    fun overlappingRepliesProtectOnlyTheirOwnNetworkUntilTheFinalRelease() {
        val inFlight = ConcurrentHashMap<Long, Int>()
        val suspended = setOf(1L, 2L)
        retainNotificationReplyNetwork(inFlight, 1)
        retainNotificationReplyNetwork(inFlight, 1)
        assertEquals(setOf(2L), notificationReplySuspensions(suspended, inFlight))

        releaseNotificationReplyNetwork(inFlight, 1)
        assertEquals(setOf(2L), notificationReplySuspensions(suspended, inFlight))
        releaseNotificationReplyNetwork(inFlight, 1)
        assertEquals(suspended, notificationReplySuspensions(suspended, inFlight))
        assertFalse(inFlight.containsKey(1L))
    }

    @Test
    fun managerPreflightRejectsInvalidAndClosingRoomsBeforePreparingOrPersisting() =
        runBlocking {
            val fixture = managerFixture()
            try {
                val channel = fixture.room(BufferType.CHANNEL)
                val server = fixture.room(BufferType.SERVER, "server")
                assertEquals(
                    SendAcceptance.Rejected(SendRejectionReason.BUFFER_NOT_FOUND),
                    fixture.manager.sendNotificationReply(Long.MAX_VALUE, "voice reply"),
                )
                assertEquals(
                    SendAcceptance.Rejected(SendRejectionReason.INVALID_CONTENT),
                    fixture.manager.sendNotificationReply(channel.id, " \n "),
                )
                assertEquals(
                    SendAcceptance.Rejected(SendRejectionReason.UNSUPPORTED_BUFFER),
                    fixture.manager.sendNotificationReply(server.id, "voice reply"),
                )
                fixture.db.bufferDao().setJoined(channel.id, false)
                assertEquals(
                    SendAcceptance.Rejected(SendRejectionReason.NOT_IN_CHANNEL),
                    fixture.manager.sendNotificationReply(channel.id, "voice reply"),
                )
                fixture.db.bufferDao().update(channel.copy(pendingCloseAt = 1))
                assertEquals(
                    SendAcceptance.Rejected(SendRejectionReason.NOT_IN_CHANNEL),
                    fixture.manager.sendNotificationReply(channel.id, "voice reply"),
                )
                assertTrue(fixture.peer.connections.isEmpty())
                assertFalse(fixture.db.messageDao().hasStoredChat(channel.id))
                assertFalse(fixture.db.messageDao().hasStoredChat(server.id))
            } finally {
                fixture.close()
            }
        }

    @Test
    fun transientJoinKeyReachesTransportWithoutChangingRememberedKeys() =
        runBlocking {
            val fixture = managerFixture()
            try {
                val (_, connection) = startNetwork(fixture)
                val networkId = fixture.networkId
                val store = fixture.enrollmentStore
                val savedChannel = "#saved"
                val newChannel = "#unsaved"
                store.putChannelKey(networkId, savedChannel, "saved-key")

                assertTrue(fixture.manager.joinChannel(networkId, savedChannel, "retry-key", rememberKey = false))
                assertEquals("JOIN #saved retry-key", connection.awaitLine { it.startsWith("JOIN ") })
                assertEquals("saved-key", store.channelKey(networkId, savedChannel))

                assertTrue(fixture.manager.joinChannel(networkId, newChannel, "retry-key", rememberKey = false))
                assertEquals("JOIN #unsaved retry-key", connection.awaitLine { it.startsWith("JOIN ") })
                assertEquals(null, store.channelKey(networkId, newChannel))

                assertTrue(fixture.manager.joinChannel(networkId, savedChannel, rememberKey = false))
                assertEquals("JOIN #saved saved-key", connection.awaitLine { it.startsWith("JOIN ") })

                assertTrue(fixture.manager.joinChannel(networkId, savedChannel, "replacement-key"))
                assertEquals("JOIN #saved replacement-key", connection.awaitLine { it.startsWith("JOIN ") })
                assertEquals("replacement-key", store.channelKey(networkId, savedChannel))
            } finally {
                fixture.close()
            }
        }

    @Test
    fun channelClosingWhileWaitingForItsJoinIsRejectedByTheManagerBeforePersistence() =
        runBlocking {
            val fixture = managerFixture()
            try {
                val room = fixture.room(BufferType.CHANNEL)
                val (client, connection) = startNetwork(fixture)
                val reply =
                    async(start = CoroutineStart.UNDISPATCHED) {
                        fixture.manager.sendNotificationReply(room.id, "voice reply while closing")
                    }
                assertTrue(client.joinedChannels.value.isEmpty())
                assertFalse(reply.isCompleted)
                fixture.db.bufferDao().markPendingClose(room.id, 1)
                connection.feed(":me!user@host JOIN #room")

                assertEquals(SendAcceptance.Rejected(SendRejectionReason.NOT_IN_CHANNEL), reply.await())
                assertFalse(fixture.db.messageDao().hasStoredChat(room.id))
                connection.barrier()
                assertEquals(emptyList<String>(), connection.messages())
            } finally {
                fixture.close()
            }
        }

    @Test
    fun managerRetriesAnExplicitlyFailedSendWithoutCreatingAnotherRow() =
        runBlocking {
            val fixture = managerFixture()
            try {
                val room = fixture.room(BufferType.QUERY, "alice")
                val accepted = fixture.manager.sendMessage(room.id, "retry this row") as SendAcceptance.Accepted
                assertEquals(ImmediateWireAcceptance.DISCONNECTED, accepted.wireOutcome.await())
                val original =
                    fixture.db
                        .messageDao()
                        .byIds(accepted.eventIds)
                        .single()
                assertTrue(original.failed)
                val (_, connection) = startNetwork(fixture)
                val retried = fixture.manager.retryMessage(original.id) as SendAcceptance.Accepted
                assertEquals(accepted.eventIds, retried.eventIds)
                assertEquals(ImmediateWireAcceptance.ACCEPTED, retried.wireOutcome.await())
                val current =
                    fixture.db
                        .messageDao()
                        .byIds(accepted.eventIds)
                        .single()
                assertFalse(current.failed)
                assertTrue(original.pendingLabel != current.pendingLabel)
                assertEquals(1, fixture.db.messageDao().countForBuffer(room.id))
                connection.awaitLine { it == "PRIVMSG alice :retry this row" }
                assertEquals(listOf("PRIVMSG alice :retry this row"), connection.messages())
            } finally {
                fixture.close()
            }
        }

    private suspend fun ManagerFixture.enqueue(
        room: BufferEntity,
        text: String,
    ): MessageEntity {
        val draft = ComposerDraftEntity(room.id, text, updatedAt = 42)
        db.composerDraftDao().upsert(draft)
        val accepted = manager.sendMessage(room.id, text, composer = ComposerSubmission(room, draft)) as SendAcceptance.Accepted
        assertEquals(ImmediateWireAcceptance.QUEUED, accepted.wireOutcome.await())
        assertNull(db.composerDraftDao().byRoom(room.id))
        return accepted.committedRows.single()
    }

    private suspend fun ManagerFixture.awaitRow(
        id: Long,
        matches: (MessageEntity) -> Boolean,
    ): MessageEntity =
        withTimeout(10_000) {
            db
                .messageDao()
                .observeRawMessage(SimpleSQLiteQuery("SELECT * FROM messages WHERE id = ?", arrayOf(id)))
                .first { it != null && matches(it) }!!
        }

    @Test
    fun composerRestartExpiresBehindABlockedWireAndOnlyManualRetryRenewsTheAttempt() =
        runBlocking {
            val now = 1_000_000L
            val fixture = managerFixture(clock = AppClock { now })
            var wireLock: Mutex? = null
            try {
                val room = fixture.room(BufferType.QUERY, "alice")
                var admittedAt = now - 90_000
                val previous = EventProcessor(fixture.db, TypingTrackerImpl(), MessageNotifier.Noop, clock = AppClock { admittedAt })

                suspend fun persist(
                    label: String,
                    text: String,
                ): MessageEntity =
                    previous
                        .persistOutgoingPlan(
                            room.id,
                            "me",
                            listOf(OutgoingEventPlan(label, text, MessageKind.PRIVMSG)),
                            null,
                            null,
                            composerDraft = ComposerDraftEntity(room.id, text, updatedAt = admittedAt),
                        ).single()

                val stale = persist("motd-expired", "old message")
                admittedAt = now - 1_000
                val fresh = persist("motd-fresh", "fresh message")
                val draft = ComposerDraftEntity(room.id, "newer draft", updatedAt = now)
                fixture.db.composerDraftDao().upsert(draft)
                wireLock = fixture.holdWireLock()
                val (_, connection) = startNetwork(fixture)
                val failed = fixture.awaitRow(stale.id) { it.failed }
                assertEquals(ComposerDelivery.BLOCKED, failed.composerDelivery)
                assertTrue(isGenericRetryEligible(room, failed))
                assertEquals(fresh, fixture.db.messageDao().byId(fresh.id))

                wireLock.unlock()
                wireLock = null
                connection.awaitLine { it == "PRIVMSG alice :fresh message" }
                fixture.awaitRow(fresh.id) { it.pendingLabel == null }
                connection.barrier()
                assertEquals(listOf("PRIVMSG alice :fresh message"), connection.messages())

                val retry = fixture.manager.retryMessage(stale.id) as SendAcceptance.Accepted
                val attempt = retry.committedRows.single()
                assertEquals(stale.id, attempt.id)
                assertEquals(stale.serverTime, attempt.serverTime)
                assertTrue(stale.pendingLabel != attempt.pendingLabel)
                assertEquals(now + 90_000, attempt.composerDeadline)
                connection.awaitLine { it == "PRIVMSG alice :old message" }
                val sent = fixture.awaitRow(stale.id) { it.pendingLabel == null }
                assertNull(sent.composerDeadline)
                assertFalse(sent.failed)
                assertEquals(listOf("PRIVMSG alice :fresh message", "PRIVMSG alice :old message"), connection.messages())
                assertEquals(draft, fixture.db.composerDraftDao().byRoom(room.id))
            } finally {
                wireLock?.unlock()
                fixture.close()
            }
        }

    @Test
    fun composerRestartDrainsInOrderAfterSelfJoinWithoutAnotherSubmit() =
        runBlocking {
            val fixture = managerFixture()
            try {
                val room = fixture.room(BufferType.CHANNEL)
                // A former process committed two rows. Neither admission nor a VM is alive at startup.
                val previous = EventProcessor(fixture.db, TypingTrackerImpl(), MessageNotifier.Noop)
                val queued =
                    previous.persistOutgoingPlan(
                        room.id,
                        "oldNick",
                        listOf(
                            OutgoingEventPlan("motd-first", "first offline", MessageKind.PRIVMSG),
                            OutgoingEventPlan("motd-second", "second offline", MessageKind.PRIVMSG),
                        ),
                        null,
                        null,
                        composerDraft = ComposerDraftEntity(room.id, "first offline\nsecond offline", updatedAt = 1),
                    )
                val (_, connection) = startNetwork(fixture, "batch message-tags server-time labeled-response echo-message")
                connection.feed(":alice!u@host JOIN #room")
                connection.barrier()
                assertTrue(connection.messages().isEmpty())
                assertEquals(queued, fixture.db.messageDao().byIds(queued.map { it.id }))

                connection.feed(":me!u@host JOIN #room")
                for (row in queued) {
                    val message = IrcMessage.parse(connection.awaitLine { IrcMessage.parse(it).command == "PRIVMSG" })
                    assertEquals(listOf(room.ircTarget, row.text), message.params)
                    assertEquals(row.pendingLabel, message.tags["label"])
                    assertFalse(fixture.manager.cancelQueuedMessage(row))
                    val msgid = "confirmed-${row.id}"
                    connection.feed("@label=${row.pendingLabel};msgid=$msgid :me!u@host PRIVMSG #room :${row.text}")
                    val confirmed = fixture.awaitRow(row.id) { it.msgid == msgid }
                    assertNull(confirmed.pendingLabel)
                    assertNull(confirmed.composerDelivery)
                    assertFalse(confirmed.failed)
                }
                connection.barrier()
                assertEquals(2, connection.messages().size)
            } finally {
                fixture.close()
            }
        }

    @Test
    fun composerUsesNotificationReplyReconnectWithoutResumingScheduledSends() =
        runBlocking {
            val fixture = managerFixture()
            try {
                val room = fixture.room(BufferType.CHANNEL)
                startNetwork(fixture)
                fixture.manager.disconnect(fixture.networkId)

                val reply = async { fixture.manager.sendNotificationReply(room.id, "notification reply") }
                val connection = fixture.peer.accept()
                withTimeout(10_000) {
                    fixture.manager.connectionStates.first { it[fixture.networkId] is IrcClientState.Registering }
                }
                ready(checkNotNull(fixture.manager.clientFor(fixture.networkId)), connection)
                connection.feed(":me!u@host JOIN #room")
                val accepted = reply.await() as SendAcceptance.Accepted
                assertEquals(ImmediateWireAcceptance.ACCEPTED, accepted.wireOutcome.await())
                connection.awaitLine { it == "PRIVMSG #room :notification reply" }

                val timed =
                    ScheduledMessageEntity(
                        bufferId = room.id,
                        networkId = room.networkId,
                        networkName = "reply fixture",
                        target = room.ircTarget,
                        membershipCycle = room.membershipCycle,
                        text = "scheduled message",
                        dueAt = null,
                        zoneId = null,
                    )
                assertEquals(ScheduledReadiness.PAUSED, fixture.manager.scheduledReadiness(timed))
                val message = fixture.enqueue(room, "bubble reply")
                connection.awaitLine { it == "PRIVMSG #room :bubble reply" }
                val confirmed = fixture.awaitRow(message.id) { it.pendingLabel == null }
                assertFalse(confirmed.failed)
                assertEquals(ScheduledReadiness.PAUSED, fixture.manager.scheduledReadiness(timed))
                assertEquals(listOf("PRIVMSG #room :notification reply", "PRIVMSG #room :bubble reply"), connection.messages())
                assertEquals(2, fixture.peer.connections.size)
            } finally {
                fixture.close()
            }
        }

    @Test
    fun composerManualPauseAllowsWithdrawalAndProtectsANewerDraft() =
        runBlocking {
            val fixture = managerFixture()
            try {
                val room = fixture.room(BufferType.QUERY, "alice")
                startNetwork(fixture)
                fixture.manager.disconnect(fixture.networkId)
                val cancel = fixture.enqueue(room, "cancel this")
                val edit = fixture.enqueue(room, "edit this")
                val keep = fixture.enqueue(room, "send this")
                assertTrue(fixture.manager.cancelQueuedMessage(cancel))
                assertNull(fixture.db.messageDao().byId(cancel.id))
                val draft = ComposerDraftEntity(room.id, edit.text, updatedAt = 100)
                val newer = draft.copy(text = "newer", updatedAt = 101)
                fixture.db.composerDraftDao().upsert(newer)
                assertFalse(fixture.manager.cancelQueuedMessage(edit, draft))
                assertEquals(newer, fixture.db.composerDraftDao().byRoom(room.id))
                assertEquals(edit, fixture.db.messageDao().byId(edit.id))
                fixture.db.composerDraftDao().delete(room.id)
                assertTrue(fixture.manager.cancelQueuedMessage(edit, draft))
                assertEquals(draft, fixture.db.composerDraftDao().byRoom(room.id))
                assertNull(fixture.db.messageDao().byId(edit.id))
                assertNull(fixture.manager.clientFor(fixture.networkId))
                assertEquals(1, fixture.peer.connections.size)

                fixture.manager.connect(fixture.networkId)
                val connection = fixture.peer.accept()
                val client =
                    withTimeout(10_000) {
                        fixture.manager.connectionStates.first { it[fixture.networkId] is IrcClientState.Registering }
                        checkNotNull(fixture.manager.clientFor(fixture.networkId))
                    }
                ready(client, connection)
                connection.awaitLine { it == "PRIVMSG alice :send this" }
                fixture.awaitRow(keep.id) { it.pendingLabel == null }
                connection.barrier()
                assertEquals(listOf("PRIVMSG alice :send this"), connection.messages())
                assertEquals(draft, fixture.db.composerDraftDao().byRoom(room.id))
            } finally {
                fixture.close()
            }
        }

    @Test
    fun composerClaimRevalidatesMembershipAndTargetAfterWaitingForTheWire() =
        runBlocking {
            val fixture = managerFixture()
            var wireLock: Mutex? = null
            try {
                val channel = fixture.room(BufferType.CHANNEL)
                val query = fixture.room(BufferType.QUERY, "alice")
                val (client, connection) = startNetwork(fixture)
                connection.feed(":me!u@host JOIN #room")
                withTimeout(10_000) { client.joinedChannels.first { "#room" in it } }
                wireLock = fixture.holdWireLock()
                val first = fixture.enqueue(channel, "do not send after part")
                val second = fixture.enqueue(query, "do not redirect")
                val cancel = fixture.enqueue(query, "still cancelable")
                assertTrue(fixture.manager.cancelQueuedMessage(cancel))
                fixture.db.bufferDao().update(query.copy(name = "bob", displayName = "bob"))
                connection.feed(":me!u@host PART #room :leaving")
                fixture.awaitRow(first.id) { it.failed }
                wireLock.unlock()
                wireLock = null
                assertEquals(ComposerDelivery.BLOCKED, fixture.awaitRow(second.id) { it.failed }.composerDelivery)
                assertTrue(fixture.manager.retryMessage(second.id) is SendAcceptance.Rejected)
                connection.barrier()
                assertTrue(connection.messages().isEmpty())
            } finally {
                wireLock?.unlock()
                fixture.close()
            }
        }

    @Test
    fun composerSocketFailureAfterFlushRequiresManualRetryOrLateEcho() =
        runBlocking {
            val fixture = managerFixture()
            try {
                val room = fixture.room(BufferType.QUERY, "alice")
                val caps = "batch message-tags server-time labeled-response echo-message"
                val (_, connection) = startNetwork(fixture, caps)
                val first = fixture.enqueue(room, "possibly delivered")
                val wire = connection.awaitLine { " PRIVMSG alice " in it }
                // The peer has the entire line but drops the real socket before echoing it.
                connection.close()
                val uncertain = fixture.awaitRow(first.id) { it.failed }
                assertEquals(ComposerDelivery.UNCERTAIN, uncertain.composerDelivery)
                assertFalse(fixture.manager.cancelQueuedMessage(first))

                val replacement = fixture.peer.accept()
                withTimeout(10_000) {
                    fixture.manager.connectionStates.first { it[fixture.networkId] is IrcClientState.Registering }
                }
                ready(checkNotNull(fixture.manager.clientFor(fixture.networkId)), replacement, caps)
                val next = fixture.enqueue(room, "second message")
                val secondWire = replacement.awaitLine { " PRIVMSG alice " in it }
                assertEquals(next.pendingLabel, IrcMessage.parse(secondWire).tags["label"])
                replacement.feed("@label=${first.pendingLabel};msgid=late :me!u@host PRIVMSG alice :${first.text}")
                val confirmed = fixture.awaitRow(first.id) { it.msgid == "late" }
                assertNull(confirmed.composerDelivery)
                assertFalse(confirmed.failed)
                val nextAfterLateEcho = fixture.db.messageDao().byId(next.id)
                assertEquals(ComposerDelivery.SENDING, nextAfterLateEcho?.composerDelivery)
                replacement.feed("@label=${next.pendingLabel};msgid=second :me!u@host PRIVMSG alice :${next.text}")
                fixture.awaitRow(next.id) { it.msgid == "second" }
                replacement.barrier()
                assertEquals(listOf(wire), connection.messages())
                assertEquals(listOf(secondWire), replacement.messages())
                assertEquals(2, fixture.db.messageDao().countForBuffer(room.id))
            } finally {
                fixture.close()
            }
        }

    @Test
    fun composerAcceptsDurablyBeforeRegistrationAndConfirmsTheSameRowAfterSelfJoin() =
        runBlocking {
            val fixture = managerFixture()
            try {
                val room = fixture.room(BufferType.CHANNEL)
                val (client, connection) = startRegisteringNetwork(fixture)
                val text = "composer send during registration"
                val accepted =
                    withTimeout(5_000) {
                        fixture.manager.sendMessage(room.id, text) as SendAcceptance.Accepted
                    }
                val pending =
                    fixture.db
                        .messageDao()
                        .byIds(accepted.eventIds)
                        .single()
                val label = checkNotNull(pending.pendingLabel)
                assertEquals(pending.id, accepted.committedRows.single().id)
                assertEquals(label, accepted.committedRows.single().pendingLabel)
                assertEquals(text, pending.text)
                assertFalse(pending.failed)
                assertFalse(accepted.wireOutcome.isCompleted)
                assertEquals(emptyList<String>(), connection.messages())

                ready(client, connection, "batch message-tags server-time labeled-response echo-message")
                connection.barrier()
                assertFalse(accepted.wireOutcome.isCompleted)
                assertEquals(emptyList<String>(), connection.messages())

                connection.feed(":me!user@host JOIN #room")
                val line = connection.awaitLine { IrcMessage.parse(it).command == "PRIVMSG" }
                val message = IrcMessage.parse(line)
                assertEquals(listOf("#room", text), message.params)
                assertEquals(label, message.tags["label"])
                assertEquals(ImmediateWireAcceptance.ACCEPTED, withTimeout(5_000) { accepted.wireOutcome.await() })
                connection.feed("@label=$label;msgid=startup-echo :me!user@host PRIVMSG #room :$text")

                val confirmed =
                    withTimeout(5_000) {
                        fixture.db
                            .messageDao()
                            .observeRawMessage(
                                SimpleSQLiteQuery("SELECT * FROM messages WHERE id = ? AND msgid = 'startup-echo'", arrayOf<Any>(pending.id)),
                            ).first { it != null }!!
                    }
                assertNull(confirmed.pendingLabel)
                assertFalse(confirmed.failed)
                connection.barrier()
                assertEquals(listOf(line), connection.messages())
            } finally {
                fixture.close()
            }
        }

    @Test
    fun queuedComposerSendUsesTheSameClientWhenRegistrationFinishesBeforeItsWireTurn() =
        runBlocking {
            val fixture = managerFixture()
            var wireLock: Mutex? = null
            try {
                val room = fixture.room(BufferType.QUERY, "alice")
                val (client, connection) = startRegisteringNetwork(fixture)
                wireLock = fixture.holdWireLock()
                val accepted = fixture.manager.sendMessage(room.id, "queued composer send") as SendAcceptance.Accepted
                assertFalse(accepted.wireOutcome.isCompleted)
                ready(client, connection)

                wireLock.unlock()
                wireLock = null
                assertEquals(ImmediateWireAcceptance.ACCEPTED, withTimeout(5_000) { accepted.wireOutcome.await() })
                connection.awaitLine { it == "PRIVMSG alice :queued composer send" }
                val confirmed =
                    fixture.db
                        .messageDao()
                        .byIds(accepted.eventIds)
                        .single()
                assertFalse(confirmed.failed)
                assertNull(confirmed.pendingLabel)
                connection.barrier()
                assertEquals(listOf("PRIVMSG alice :queued composer send"), connection.messages())
            } finally {
                wireLock?.unlock()
                fixture.close()
            }
        }

    @Test
    fun disconnectDuringRegistrationFailsTheAcceptedComposerRowWithoutSending() =
        runBlocking {
            val fixture = managerFixture()
            try {
                val room = fixture.room(BufferType.QUERY, "alice")
                val (_, connection) = startRegisteringNetwork(fixture)
                val accepted = fixture.manager.sendMessage(room.id, "disconnect before registration") as SendAcceptance.Accepted
                val pending = accepted.committedRows.single()
                assertFalse(pending.failed)
                assertFalse(accepted.wireOutcome.isCompleted)

                fixture.manager.disconnect(fixture.networkId)
                assertEquals(ImmediateWireAcceptance.DISCONNECTED, withTimeout(5_000) { accepted.wireOutcome.await() })
                val failed =
                    fixture.db
                        .messageDao()
                        .byIds(accepted.eventIds)
                        .single()
                assertEquals(pending.id, failed.id)
                assertTrue(failed.failed)
                assertEquals(1, fixture.db.messageDao().countForBuffer(room.id))
                assertEquals(emptyList<String>(), connection.messages())
            } finally {
                fixture.close()
            }
        }

    @Test
    fun managerReturnsDurableNotificationIdsBeforeAnotherSendsWireLockIsReleased() =
        runBlocking {
            val fixture = managerFixture()
            var wireLock: Mutex? = null
            try {
                val room = fixture.room(BufferType.QUERY, "alice")
                val (_, connection) = startNetwork(fixture)
                wireLock = fixture.holdWireLock()
                val first =
                    async(start = CoroutineStart.UNDISPATCHED) {
                        fixture.manager.sendMessage(room.id, "first composer send")
                    }
                awaitStoredText(fixture, room.id, "first composer send")
                val notificationAcceptance = CompletableDeferred<SendAcceptance>()
                val notification =
                    launch(start = CoroutineStart.UNDISPATCHED) {
                        notificationAcceptance.complete(fixture.manager.sendNotificationReply(room.id, "voice reply"))
                    }
                awaitStoredText(fixture, room.id, "voice reply")
                val accepted =
                    kotlinx.coroutines.withTimeout(5_000) {
                        notificationAcceptance.await() as SendAcceptance.Accepted
                    }
                assertFalse(accepted.wireOutcome.isCompleted)
                assertTrue(first.isCompleted)
                assertEquals(2, fixture.db.messageDao().countForBuffer(room.id))
                assertEquals(emptyList<String>(), connection.messages())
                notification.cancel()
                assertTrue(notificationAcceptance.isCompleted)

                wireLock.unlock()
                wireLock = null
                first.await()
                notification.join()
                val durable =
                    fixture.db
                        .messageDao()
                        .byIds(accepted.eventIds)
                        .single()
                assertEquals(room.id, durable.bufferId)
                assertEquals("voice reply", durable.text)
                assertEquals(ImmediateWireAcceptance.ACCEPTED, accepted.wireOutcome.await())
                connection.awaitLine { it == "PRIVMSG alice :voice reply" }
                assertEquals(
                    listOf("PRIVMSG alice :first composer send", "PRIVMSG alice :voice reply"),
                    connection.messages(),
                )
            } finally {
                wireLock?.unlock()
                fixture.close()
            }
        }

    @Test
    fun unlabeledMetadataSyncAndClearRouteToTheOriginAndApplyOnlyExplicitValues() =
        runTest {
            val fixture = managerFixture(roomContext = StandardTestDispatcher(testScheduler))
            try {
                // This fixture uses a real socket; Room still runs on the test scheduler.
                withContext(Dispatchers.Default) {
                    val origin = fixture.room(BufferType.QUERY, "origin")
                    val (_, connection) = startNetwork(fixture, "batch $METADATA_V3_CAP")
                    val networkId = fixture.networkId
                    val avatars = fixture.avatars.avatarDao().observeAll()
                    val cached = "https://example.com/cached.png"
                    val fresh = "https://example.com/fresh.png"
                    connection.feed(":srv 761 me #chat avatar * :$cached")
                    connection.feed(":srv 761 me me avatar * :$cached")
                    withTimeout(10_000) { avatars.first { it.map { avatar -> avatar.nick }.toSet() == setOf("#chat", "me") } }

                    connection.feed(":srv BATCH +old metadata #chat")
                    connection.feed("@batch=old :srv 761 me Eve avatar * :$cached")
                    connection.barrier()
                    fixture.manager.sendCommand(networkId, origin.id, IrcMessage.parse("METADATA #chat SYNC"), channelContext = null)
                    connection.awaitLine { it == "METADATA #chat SYNC" }
                    connection.feed(":srv BATCH -old")
                    connection.feed(":srv BATCH +sync metadata #chat")
                    connection.feed("@batch=sync :srv 761 me Alice avatar * :$fresh")
                    connection.feed(":srv BATCH -sync")
                    awaitStoredText(fixture, origin.id, "Alice avatar * $fresh")
                    val synced = withTimeout(10_000) { avatars.first { list -> list.any { it.url == fresh } } }
                    assertEquals(mapOf("#chat" to cached, "alice" to fresh, "me" to cached), synced.associate { it.nick to it.url })

                    fixture.manager.sendCommand(networkId, origin.id, IrcMessage.parse("METADATA * CLEAR"), channelContext = null)
                    connection.awaitLine { it == "METADATA * CLEAR" }
                    connection.feed(":srv BATCH +clear metadata me")
                    connection.feed("@batch=clear :srv 766 me me avatar :Key not set")
                    connection.feed(":srv BATCH -clear")
                    awaitStoredText(fixture, origin.id, "me avatar Key not set")
                    val cleared = withTimeout(10_000) { avatars.first { list -> list.none { it.nick == "me" } } }
                    assertEquals(setOf("#chat", "alice"), cleared.map { it.nick }.toSet())
                }
            } finally {
                fixture.close()
            }
        }

    @Test
    fun liveNickRegainRequiresAnAcceptedWatchOnTheSameFallbackConnection() =
        runBlocking {
            val holdingEvents = CompletableDeferred<Unit>()
            val releaseEvents = CompletableDeferred<Unit>()
            val notifier =
                object : MessageNotifier {
                    override suspend fun onIncoming(
                        networkId: Long,
                        bufferId: Long,
                        type: BufferType,
                        hasMention: Boolean,
                        message: IrcEvent.ChatMessage,
                    ) {
                        if (message.text == "hold the old rejection") {
                            holdingEvents.complete(Unit)
                            releaseEvents.await()
                        }
                    }
                }
            val fixture = managerFixture(notifier)
            try {
                val room = fixture.room(BufferType.CHANNEL, "#room")
                fixture.room(BufferType.QUERY, "bob")
                val id = fixture.networkId
                val networks = fixture.db.networkDao()
                fixture.manager.startAll()
                val peer = fixture.peer.accept()
                peer.awaitLine { it == "CAP LS 302" }
                peer.feed(":srv CAP * LS :batch")
                peer.awaitLine { it == "NICK me" }
                peer.awaitLine { it.startsWith("CAP REQ ") }
                peer.feed(":srv 433 * me :Nickname in use")
                peer.awaitLine { it == "NICK me_" }
                peer.feed(":srv CAP me_ ACK :batch")
                peer.feed(":srv 001 me_ :Welcome")
                peer.feed(":srv 005 me_ MONITOR=1 :supported")
                peer.awaitLine { it == "MONITOR S" }

                suspend fun optIn(enabled: Boolean) {
                    networks.update(checkNotNull(networks.byId(id)).copy(autoRegainPreferredNick = enabled))
                    peer.awaitLine { it == if (enabled) "MONITOR + me" else "MONITOR + bob" }
                }

                suspend fun offlineWithoutWrite(marker: String) {
                    peer.feed(":srv 731 me_ :me")
                    peer.feed(":alice!a@host PRIVMSG #room :$marker")
                    awaitStoredText(fixture, room.id, marker)
                    peer.barrier()
                    assertEquals(1, peer.preferredNickWrites())
                }

                optIn(true)
                optIn(false)
                offlineWithoutWrite("disabled watch")
                optIn(true)
                peer.feed(":srv 005 me_ -MONITOR :removed")
                peer.feed(":srv 731 me_ :me")
                peer.feed(":srv 005 me_ MONITOR=1 :restored")
                peer.awaitLine { it == "MONITOR C" }
                peer.awaitLine { it == "MONITOR + me" }
                peer.awaitLine { it == "MONITOR S" }
                assertEquals(1, peer.preferredNickWrites())
                peer.feed(":srv 734 me_ 1 me :Monitor list is full")
                offlineWithoutWrite("rejected watch")
                peer.feed(":srv 005 me_ MONITOR=2 :supported")
                peer.awaitLine { it == "MONITOR + me,bob" }
                peer.feed(":bob!u@host PRIVMSG me_ :hold the old rejection")
                withTimeout(10_000) { holdingEvents.await() }
                peer.feed(":srv 734 me_ 2 me :Older watch rejected")
                peer.feed(":srv 734 me_ 2 me :Duplicate older rejection")
                peer.barrier()
                networks.update(checkNotNull(networks.byId(id)).copy(autoRegainPreferredNick = false))
                peer.awaitLine { it == "MONITOR - me" }
                optIn(true)
                releaseEvents.complete(Unit)
                peer.feed(":srv 730 me_ :me!u@host")
                peer.feed(":srv 731 me_ :me")
                peer.awaitLine { it == "NICK me" }
                peer.feed(":me_!u@host NICK :me")
                peer.awaitLine { it == "MONITOR - me" }
                assertEquals(2, peer.preferredNickWrites())
                assertEquals(1, fixture.peer.connections.size)
            } finally {
                releaseEvents.complete(Unit)
                fixture.close()
            }
        }

    @Test
    fun startedManagerStillWaitsForTheReplacementSocketToBecomeReadyBeforePersistence() =
        runBlocking {
            val fixture = managerFixture()
            try {
                val room = fixture.room(BufferType.QUERY, "alice")
                fixture.manager.startAll()
                fixture.peer.accept()
                withTimeout(10_000) {
                    fixture.manager.connectionStates.first { it[fixture.networkId] is IrcClientState.Registering }
                }
                val reply =
                    async(start = CoroutineStart.UNDISPATCHED) {
                        fixture.manager.sendNotificationReply(room.id, "wait for registration")
                    }
                val replacement = fixture.peer.accept()
                val client = checkNotNull(fixture.manager.clientFor(fixture.networkId))
                assertFalse(reply.isCompleted)
                assertFalse(fixture.db.messageDao().hasStoredChat(room.id))
                assertEquals(emptyList<String>(), replacement.messages())

                ready(client, replacement)
                val accepted = reply.await() as SendAcceptance.Accepted
                assertEquals(
                    "wait for registration",
                    fixture.db
                        .messageDao()
                        .byIds(accepted.eventIds)
                        .single()
                        .text,
                )
                replacement.awaitLine { it == "PRIVMSG alice :wait for registration" }
                assertEquals(listOf("PRIVMSG alice :wait for registration"), replacement.messages())
            } finally {
                fixture.close()
            }
        }

    @Test
    fun unresolvedBouncerRootsFailBeforeDial() =
        runBlocking {
            val fixture = managerFixture()
            try {
                val dao = fixture.db.networkDao()
                val direct = checkNotNull(dao.byId(fixture.networkId))
                dao.update(direct.copy(autoConnect = false))
                val child =
                    direct.copy(
                        id = 0,
                        name = "dangling-root child",
                        role = NetworkRole.BOUNCER_CHILD,
                        parentId = 99L,
                        bouncerNetId = "1",
                        clientCertAlias = "must-not-use-child-alias",
                    )
                // Cover auto-start and deliberate connect, with both a dangling ID and a real
                // parent row whose role does not identify it as a bouncer root.
                val dangling = dao.insert(child)
                val wrongRole = dao.insert(child.copy(name = "wrong-role child", parentId = direct.id, autoConnect = false))
                fixture.manager.startAll()
                fixture.manager.connect(wrongRole)
                val failures =
                    withTimeout(10_000) {
                        fixture.manager.connectionStates.first { it[dangling] is IrcClientState.Failed && it[wrongRole] is IrcClientState.Failed }
                    }
                for (id in listOf(dangling, wrongRole)) {
                    assertEquals(IrcClientState.Failed("connect failed: bouncer child requires its bouncer root", fatal = true), failures[id])
                    assertNull(fixture.manager.clientFor(id))
                }
                assertNull(withTimeoutOrNull(250) { fixture.peer.accept() })
            } finally {
                fixture.close()
            }
        }

    @Test
    fun hiddenBouncerChildDisconnectsAndOnlyDialsAgainWhenShown() =
        runBlocking {
            val fixture = managerFixture()
            try {
                val dao = fixture.db.networkDao()
                val root = checkNotNull(dao.byId(fixture.networkId))
                dao.update(root.copy(role = NetworkRole.BOUNCER_ROOT, autoConnect = false))
                val childId = dao.insert(root.copy(id = 0, role = NetworkRole.BOUNCER_CHILD, parentId = root.id, bouncerNetId = "42"))
                fixture.manager.startAll()
                fixture.peer.accept()
                withTimeout(10_000) { fixture.manager.connectionStates.first { it[childId] is IrcClientState.Registering } }
                val originalClient = checkNotNull(fixture.manager.clientFor(childId))

                dao.setBouncerChildHidden(childId, true)
                withTimeout(10_000) { fixture.manager.connectionStates.first { childId !in it } }
                fixture.manager.connect(childId)
                fixture.manager.withScheduledConnection(childId) {}
                assertNull(withTimeoutOrNull(250) { fixture.peer.accept() })

                dao.setBouncerChildHidden(childId, false)
                fixture.peer.accept()
                withTimeout(10_000) { fixture.manager.connectionStates.first { it[childId] is IrcClientState.Registering } }
                assertTrue(originalClient !== checkNotNull(fixture.manager.clientFor(childId)))
            } finally {
                fixture.close()
            }
        }

    @Test
    fun closingWhileNotificationPersistenceWaitsForTheRealNetworkSequencerRejectsBeforeInsertion() =
        runBlocking {
            val incomingHeld = CompletableDeferred<Unit>()
            val releaseIncoming = CompletableDeferred<Unit>()
            val persistenceRequested = CompletableDeferred<Unit>()
            val armed = AtomicBoolean(false)
            var roomId = 0L
            val notifier =
                object : MessageNotifier {
                    override suspend fun onIncoming(
                        networkId: Long,
                        bufferId: Long,
                        type: BufferType,
                        hasMention: Boolean,
                        message: IrcEvent.ChatMessage,
                    ) {
                        incomingHeld.complete(Unit)
                        releaseIncoming.await()
                    }
                }
            val fixture =
                managerFixture(notifier) { sql, args ->
                    if (armed.get() && sql == "SELECT * FROM buffers WHERE id = ?" && args.singleOrNull() == roomId) {
                        persistenceRequested.complete(Unit)
                    }
                }
            try {
                val room = fixture.room(BufferType.CHANNEL)
                roomId = room.id
                val (client, connection) = startNetwork(fixture)
                connection.feed(":me!user@host JOIN #room")
                withTimeout(10_000) { client.joinedChannels.first { it.contains("#room") } }
                connection.feed(":alice!user@host PRIVMSG #room :me: holding the network sequencer")
                withTimeout(10_000) { incomingHeld.await() }
                armed.set(true)
                val reply =
                    async(start = CoroutineStart.UNDISPATCHED) {
                        fixture.manager.sendNotificationReply(room.id, "must not send after close")
                    }
                withTimeout(10_000) { persistenceRequested.await() }
                assertFalse(reply.isCompleted)
                fixture.db.bufferDao().markPendingClose(room.id, 1)
                releaseIncoming.complete(Unit)

                assertEquals(SendAcceptance.Rejected(SendRejectionReason.NOT_IN_CHANNEL), reply.await())
                assertEquals(
                    0,
                    fixture.db.messageDao().rawCount(
                        SimpleSQLiteQuery(
                            "SELECT COUNT(*) FROM messages WHERE bufferId = ? AND isSelf = 1 AND kind IN ('PRIVMSG', 'NOTICE', 'ACTION')",
                            arrayOf(room.id),
                        ),
                    ),
                )
                connection.barrier()
                assertEquals(emptyList<String>(), connection.messages())
            } finally {
                releaseIncoming.complete(Unit)
                fixture.close()
            }
        }

    private fun snapshot(
        client: IrcClient,
        generation: Long = 1,
    ) = ConnectionRegistrySnapshot(
        started = true,
        actors = mapOf(1L to ConnectionActorSnapshot(IrcClientConnection(client), true, "fixture", generation)),
        states = mapOf(1L to client.state.value),
    )

    private fun TestScope.newClient(transport: RecordingTransport) =
        IrcClient(
            IrcClientConfig("irc.example", 6697, true, "me", "me", "Me"),
            TransportFactory { _, _, _, _, _ -> transport },
            backgroundScope,
        )

    private suspend fun TestScope.ready(
        client: IrcClient,
        transport: RecordingTransport,
    ) {
        if (client.state.value == IrcClientState.Disconnected) client.start()
        runCurrent()
        val caps = "batch message-tags server-time"
        transport.feed(":srv CAP * LS :$caps")
        runCurrent()
        transport.feed(":srv CAP me ACK :$caps")
        transport.feed(":srv 005 me CHANTYPES=# CASEMAPPING=rfc1459 :supported")
        transport.feed(":srv 001 me :Welcome")
        runCurrent()
        check(client.state.value is IrcClientState.Ready)
    }

    private suspend fun send(
        client: IrcClient,
        target: String,
        text: String,
    ): SendAcceptance {
        assertTrue(client.sendMessage(target, text, replyToMsgid = null, label = "notification-readiness"))
        return SendAcceptance.Accepted(emptyList())
    }

    private suspend fun startNetwork(
        fixture: ManagerFixture,
        caps: String = "batch message-tags server-time",
    ): Pair<IrcClient, RecordingPeerConnection> =
        withTimeout(10_000) {
            val (client, connection) = startRegisteringNetwork(fixture)
            ready(client, connection, caps)
            fixture.manager.connectionStates.first { it[fixture.networkId] is IrcClientState.Ready }
            client to connection
        }

    private suspend fun startRegisteringNetwork(fixture: ManagerFixture): Pair<IrcClient, RecordingPeerConnection> =
        withTimeout(10_000) {
            fixture.manager.startAll()
            val connection = fixture.peer.accept()
            fixture.manager.connectionStates.first { it[fixture.networkId] is IrcClientState.Registering }
            checkNotNull(fixture.manager.clientFor(fixture.networkId)) to connection
        }

    private suspend fun ready(
        client: IrcClient,
        connection: RecordingPeerConnection,
        caps: String = "batch message-tags server-time",
    ) {
        connection.feed(":srv CAP * LS :$caps")
        connection.awaitLine { it.startsWith("CAP REQ ") }
        connection.feed(":srv CAP me ACK :$caps")
        connection.feed(":srv 005 me CHANTYPES=# CASEMAPPING=rfc1459 :supported")
        connection.feed(":srv 001 me :Welcome")
        withTimeout(10_000) { client.state.first { it is IrcClientState.Ready } }
    }

    private suspend fun awaitStoredText(
        fixture: ManagerFixture,
        roomId: Long,
        text: String,
    ): MessageEntity =
        withTimeout(10_000) {
            fixture.db
                .messageDao()
                .observeRawMessage(
                    SimpleSQLiteQuery("SELECT * FROM messages WHERE bufferId = ? AND text = ? LIMIT 1", arrayOf<Any>(roomId, text)),
                ).first { it != null }!!
        }

    private suspend fun managerFixture(
        notifier: MessageNotifier = MessageNotifier.Noop,
        roomContext: CoroutineContext? = null,
        clock: AppClock = AppClock(System::currentTimeMillis),
        onQuery: (String, List<Any?>) -> Unit = { _, _ -> },
    ): ManagerFixture {
        val context: Context = ApplicationProvider.getApplicationContext()
        // Native manager tests use real I/O time; only the isolated readiness helpers use virtual time.
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val peer = LocalIrcPeer()
        val db =
            Room
                .inMemoryDatabaseBuilder(context, MotdDatabase::class.java)
                .allowMainThreadQueries()
                .apply {
                    if (roomContext != null) {
                        setQueryCoroutineContext(roomContext)
                    } else {
                        setQueryExecutor { it.run() }
                        setTransactionExecutor { it.run() }
                    }
                }.setQueryCallback(onQuery, Executor(Runnable::run))
                .build()
        val avatars =
            Room
                .inMemoryDatabaseBuilder(context, AvatarDatabase::class.java)
                .allowMainThreadQueries()
                .apply {
                    if (roomContext != null) {
                        setQueryCoroutineContext(roomContext)
                    } else {
                        setQueryExecutor { it.run() }
                        setTransactionExecutor { it.run() }
                    }
                }.build()
        val networkId =
            db.networkDao().insert(
                NetworkEntity(
                    name = "reply fixture",
                    role = NetworkRole.DIRECT,
                    host = "127.0.0.1",
                    port = peer.port,
                    tls = false,
                    nick = "me",
                    username = "me",
                    realname = "Me",
                ),
            )
        val settings = DataStoreSettingsRepository(context)
        settings.setDeliveryMode(DeliveryMode.PERSISTENT_SOCKET)
        val processor = EventProcessor(db, TypingTrackerImpl(scope, clock), notifier, clock = clock)
        val loader = HistoryPageLoader(processor)
        val enrollmentStore = InviteEnrollmentStore(context)
        lateinit var manager: ConnectionManagerImpl
        val avatarCoordinator =
            AvatarCoordinator(
                AvatarPrefsImpl(context),
                AvatarStoreImpl(avatars.avatarDao()),
                db.userDao(),
                db.bufferDao(),
                db.memberDao(),
                LocalAvatarStore(context),
                Lazy { manager },
                scope,
            )
        manager =
            ConnectionManagerImpl(
                appContext = context,
                db = db,
                eventProcessor = processor,
                settings = settings,
                bouncerKindPrefs = BouncerKindPrefsImpl(context),
                pushPrefs = settings,
                replyPrefs = ReplyPrefsImpl(context),
                certStore = settings,
                inviteEnrollmentStore = enrollmentStore,
                baseTransportFactory = TransportFactory { host, port, tls, _, proxy -> OkioLineTransport(host, port, tls, proxy = proxy) },
                localSocksProvider = LocalSocksProvider(context, DiagnosticLogger.Noop),
                historyResyncCoordinator = HistoryResyncCoordinator(db, processor, scope = scope, settingsRepository = settings),
                readMarkerRepository = ReadMarkerRepository(db),
                messageNotifier = notifier,
                chatSoundPlayer = ChatSoundPlayer.Noop,
                avatarCoordinator = avatarCoordinator,
                profiles =
                    io.github.trevarj.motd.profile
                        .IrcProfileRepository(db, Lazy { manager }, avatarCoordinator),
                pushHealthStore = NoopPushHealthStore,
                diagnostics = DiagnosticLogger.Noop,
                scope = scope,
                bouncerServ = Lazy { BouncerServClientImpl(ConnectionBouncerServSessionProvider(manager)) },
                historyGapFillCoordinator =
                    Lazy {
                        HistoryGapFillCoordinator(
                            manager,
                            db.bufferDao(),
                            db.messageDao(),
                            db.historyCursorDao(),
                            db.historyGapDao(),
                            loader,
                            DiagnosticLogger.Noop,
                            settings,
                            HistoryPruner.Noop,
                        )
                    },
            )
        return ManagerFixture(db, avatars, manager, networkId, peer, scope, enrollmentStore)
    }

    private class ManagerFixture(
        val db: MotdDatabase,
        val avatars: AvatarDatabase,
        val manager: ConnectionManagerImpl,
        val networkId: Long,
        val peer: LocalIrcPeer,
        private val scope: CoroutineScope,
        val enrollmentStore: InviteEnrollmentStore,
    ) {
        suspend fun room(
            type: BufferType,
            target: String = "#room",
        ): BufferEntity {
            val room = BufferEntity(networkId = networkId, name = target, displayName = target, type = type, joined = true)
            return room.copy(id = db.bufferDao().insert(room))
        }

        @Suppress("UNCHECKED_CAST")
        suspend fun holdWireLock(): Mutex {
            // Hold the actual production lock without adding a test-only manager API.
            val field = ConnectionManagerImpl::class.java.getDeclaredField("sendLocks").apply { isAccessible = true }
            val locks = field.get(manager) as ConcurrentHashMap<Long, Mutex>
            return locks.computeIfAbsent(networkId) { Mutex() }.also { it.lock() }
        }

        suspend fun close() =
            withContext(NonCancellable) {
                // Close the peer first so native socket reads cannot outlive actor shutdown.
                peer.close()
                try {
                    manager.stopAll()
                } finally {
                    scope.coroutineContext.job.cancelAndJoin()
                    db.close()
                    avatars.close()
                }
            }
    }

    private class RecordingTransport : IrcTransport {
        override val isSecure = true

        private val inbound = Channel<String>(Channel.UNLIMITED)
        private val sent = mutableListOf<String>()

        override suspend fun connect() = Unit

        override val incoming = inbound.consumeAsFlow()

        override suspend fun send(line: String) {
            sent += line
        }

        override suspend fun close() {
            inbound.close()
        }

        suspend fun feed(line: String) {
            inbound.send(line)
        }

        fun messages(): List<String> = sent.filter { it.startsWith("PRIVMSG ") }
    }

    private class LocalIrcPeer : AutoCloseable {
        private val listener = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        private val accepted = Channel<RecordingPeerConnection>(Channel.UNLIMITED)
        val connections = ConcurrentLinkedQueue<RecordingPeerConnection>()
        val port: Int get() = listener.localPort
        private val accepting =
            Thread {
                while (true) {
                    val socket = runCatching { listener.accept() }.getOrNull() ?: break
                    val connection = RecordingPeerConnection(socket)
                    connections.add(connection)
                    accepted.trySend(connection)
                }
            }.apply {
                isDaemon = true
                start()
            }

        suspend fun accept(): RecordingPeerConnection = withTimeout(10_000) { accepted.receive() }

        override fun close() {
            listener.close()
            accepting.join(1_000)
            connections.forEach(RecordingPeerConnection::close)
            accepted.close()
        }
    }

    private class RecordingPeerConnection(
        private val socket: Socket,
    ) : AutoCloseable {
        private val output = socket.getOutputStream().bufferedWriter(Charsets.UTF_8)
        private val lines = Channel<String>(Channel.UNLIMITED)
        private val recorded = ConcurrentLinkedQueue<String>()
        private val reading =
            Thread {
                val input = runCatching { socket.getInputStream().bufferedReader(Charsets.UTF_8) }.getOrNull()
                if (input == null) {
                    lines.close()
                    return@Thread
                }
                while (true) {
                    val line = runCatching { input.readLine() }.getOrNull() ?: break
                    recorded.add(line)
                    lines.trySend(line)
                }
                lines.close()
            }.apply {
                isDaemon = true
                start()
            }

        fun feed(line: String) {
            synchronized(output) {
                output.write(line)
                output.write("\r\n")
                output.flush()
            }
        }

        suspend fun awaitLine(matches: (String) -> Boolean): String =
            withTimeout(10_000) {
                var line: String
                do {
                    line = lines.receive()
                } while (!matches(line))
                line
            }

        suspend fun barrier() {
            feed(":srv PING :notification-test-barrier")
            awaitLine {
                val message = IrcMessage.parse(it)
                message.command == "PONG" && message.params.lastOrNull() == "notification-test-barrier"
            }
        }

        fun messages(): List<String> =
            recorded.filter { line ->
                val command = if (line.startsWith('@')) line.substringAfter(' ') else line
                command.startsWith("PRIVMSG ")
            }

        fun preferredNickWrites(): Int = recorded.count { it == "NICK me" }

        override fun close() {
            socket.close()
            reading.join(1_000)
        }
    }
}
