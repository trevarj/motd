package io.github.trevarj.motd.ui.chat

import android.content.Context
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import androidx.navigation.compose.ComposeNavigator
import androidx.navigation.compose.composable
import androidx.navigation.createGraph
import androidx.paging.PagingData
import androidx.paging.PagingSource
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.github.trevarj.motd.attachment.AttachmentSource
import io.github.trevarj.motd.attachment.MetadataNotSupportedException
import io.github.trevarj.motd.attachment.PreparedUpload
import io.github.trevarj.motd.audio.AudioAttachment
import io.github.trevarj.motd.audio.AudioMetadata
import io.github.trevarj.motd.audio.AudioMetadataRepository
import io.github.trevarj.motd.audio.AudioPlaybackController
import io.github.trevarj.motd.audio.AudioPlaybackState
import io.github.trevarj.motd.audio.ReadAloudController
import io.github.trevarj.motd.avatar.LocalAvatarStore
import io.github.trevarj.motd.data.db.BufferEntity
import io.github.trevarj.motd.data.db.BufferType
import io.github.trevarj.motd.data.db.ChatListRow
import io.github.trevarj.motd.data.db.DccAddressKind
import io.github.trevarj.motd.data.db.DccDirection
import io.github.trevarj.motd.data.db.DccTransferEntity
import io.github.trevarj.motd.data.db.DccTransferProtocol
import io.github.trevarj.motd.data.db.DccTransferState
import io.github.trevarj.motd.data.db.EventRedirectEntity
import io.github.trevarj.motd.data.db.HistoryGapEntity
import io.github.trevarj.motd.data.db.JoinedChannelRow
import io.github.trevarj.motd.data.db.MemberEntity
import io.github.trevarj.motd.data.db.MessageEntity
import io.github.trevarj.motd.data.db.MessageKind
import io.github.trevarj.motd.data.db.MotdDatabase
import io.github.trevarj.motd.data.db.MuteBacklogSuppression
import io.github.trevarj.motd.data.db.NetworkEntity
import io.github.trevarj.motd.data.db.NetworkIdentityDao
import io.github.trevarj.motd.data.db.NetworkIdentityEntity
import io.github.trevarj.motd.data.db.NetworkRole
import io.github.trevarj.motd.data.db.ReactionEntity
import io.github.trevarj.motd.data.db.TimelineAnchor
import io.github.trevarj.motd.data.db.UserEntity
import io.github.trevarj.motd.data.db.ircTarget
import io.github.trevarj.motd.data.notes.NickNoteKey
import io.github.trevarj.motd.data.notes.NickNoteKind
import io.github.trevarj.motd.data.prefs.AvatarStyle
import io.github.trevarj.motd.data.prefs.ChatWallpaper
import io.github.trevarj.motd.data.prefs.CompactNickBrackets
import io.github.trevarj.motd.data.prefs.EbooksLabsPrefs
import io.github.trevarj.motd.data.prefs.FakeContentPreviewPrefs
import io.github.trevarj.motd.data.prefs.FoolAccountStore
import io.github.trevarj.motd.data.prefs.FoolPreferences
import io.github.trevarj.motd.data.prefs.FoolsMode
import io.github.trevarj.motd.data.prefs.HistorySyncMode
import io.github.trevarj.motd.data.prefs.LayoutDensity
import io.github.trevarj.motd.data.prefs.NickColorPalette
import io.github.trevarj.motd.data.prefs.PresenceMode
import io.github.trevarj.motd.data.prefs.ReplyConfig
import io.github.trevarj.motd.data.prefs.ReplyPrefs
import io.github.trevarj.motd.data.prefs.Settings
import io.github.trevarj.motd.data.prefs.SettingsRepository
import io.github.trevarj.motd.data.prefs.ThemeMode
import io.github.trevarj.motd.data.repo.BufferRepository
import io.github.trevarj.motd.data.repo.BufferRepositoryImpl
import io.github.trevarj.motd.data.repo.ChatHistoryMediatorFactory
import io.github.trevarj.motd.data.repo.LinkPreview
import io.github.trevarj.motd.data.repo.LinkPreviewRepository
import io.github.trevarj.motd.data.repo.MESSAGE_PAGING_CONFIG
import io.github.trevarj.motd.data.repo.MessageRepository
import io.github.trevarj.motd.data.repo.MessageRepositoryImpl
import io.github.trevarj.motd.data.repo.NetworkIgnoreCache
import io.github.trevarj.motd.data.repo.NetworkIgnoreRepositoryImpl
import io.github.trevarj.motd.data.repo.ViewportRefreshAnchor
import io.github.trevarj.motd.data.sync.EventProcessor
import io.github.trevarj.motd.data.sync.GapFillProgress
import io.github.trevarj.motd.data.sync.HistoryGapFillCoordinator
import io.github.trevarj.motd.data.sync.HistoryGapFiller
import io.github.trevarj.motd.data.sync.HistoryPageLoader
import io.github.trevarj.motd.data.sync.HistoryPruner
import io.github.trevarj.motd.data.sync.NoopHistoryGapFiller
import io.github.trevarj.motd.data.sync.TypingTrackerImpl
import io.github.trevarj.motd.data.visibility.MessageVisibilityReader
import io.github.trevarj.motd.data.visibility.MessageVisibilitySpec
import io.github.trevarj.motd.data.visibility.messagePagingQuery
import io.github.trevarj.motd.dcc.DccSendUnavailableException
import io.github.trevarj.motd.dcc.DccTransferController
import io.github.trevarj.motd.dcc.PreparedDccSend
import io.github.trevarj.motd.di.AppClock
import io.github.trevarj.motd.diagnostics.DiagnosticLogger
import io.github.trevarj.motd.irc.client.ChatHistoryRequest
import io.github.trevarj.motd.irc.client.ChatHistoryResponse
import io.github.trevarj.motd.irc.client.HistoryAvailability
import io.github.trevarj.motd.irc.client.HistoryReferenceType
import io.github.trevarj.motd.irc.client.IrcClient
import io.github.trevarj.motd.irc.client.IrcClientConfig
import io.github.trevarj.motd.irc.event.IrcClientState
import io.github.trevarj.motd.irc.proto.IrcIdentityRules
import io.github.trevarj.motd.irc.proto.IrcMessage
import io.github.trevarj.motd.irc.transport.IrcTransport
import io.github.trevarj.motd.irc.transport.TransportFactory
import io.github.trevarj.motd.service.CertPrompt
import io.github.trevarj.motd.service.ChannelWatchDuration
import io.github.trevarj.motd.service.ConnectionManager
import io.github.trevarj.motd.service.DeliveryMode
import io.github.trevarj.motd.service.ForegroundBufferTracker
import io.github.trevarj.motd.service.HistoryResyncController
import io.github.trevarj.motd.service.HistoryResyncCoordinator
import io.github.trevarj.motd.service.HistoryResyncState
import io.github.trevarj.motd.service.HistorySyncStatus
import io.github.trevarj.motd.service.ImmediateWireAcceptance
import io.github.trevarj.motd.service.NotificationMode
import io.github.trevarj.motd.service.NotificationScope
import io.github.trevarj.motd.service.NotificationSettings
import io.github.trevarj.motd.service.NotificationSettingsImpl
import io.github.trevarj.motd.service.PresenceKey
import io.github.trevarj.motd.service.PresenceState
import io.github.trevarj.motd.service.RosterLoadState
import io.github.trevarj.motd.service.SendRejectionReason
import io.github.trevarj.motd.service.SingleLineDestination
import io.github.trevarj.motd.service.TypingTracker
import io.github.trevarj.motd.testing.NoopConnectionManager
import io.github.trevarj.motd.testing.ReadAloudHarness
import io.github.trevarj.motd.ui.components.ReplyPreviewData
import io.github.trevarj.motd.ui.components.ReplyPreviewState
import io.github.trevarj.motd.ui.nav.ChatListRoute
import io.github.trevarj.motd.ui.nav.ChatRoute
import io.github.trevarj.motd.ui.nav.observeDccSendVisit
import io.github.trevarj.motd.ui.share.PendingShare
import io.github.trevarj.motd.ui.share.PendingShareStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.consumeAsFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import java.io.File

internal class ProfileTestAccountStore(
    private val settings: MutableStateFlow<Settings>,
) : FoolAccountStore {
    var gate: CompletableDeferred<Unit>? = null
    var writes = 0

    override suspend fun setFoolAccount(
        networkId: Long,
        account: String,
        enabled: Boolean,
    ) {
        writes++
        gate?.await()
        val accounts = settings.value.foolAccounts[networkId].orEmpty()
        save(networkId, if (enabled) accounts + (account to (accounts[account] ?: FoolPreferences())) else accounts - account)
    }

    override suspend fun updateFoolAccount(
        networkId: Long,
        account: String,
        transform: (FoolPreferences) -> FoolPreferences,
    ) {
        val accounts = settings.value.foolAccounts[networkId] ?: return
        val current = accounts[account] ?: return
        save(networkId, accounts + (account to transform(current)))
    }

    private fun save(
        networkId: Long,
        accounts: Map<String, FoolPreferences>,
    ) {
        val all = settings.value.foolAccounts
        settings.value = settings.value.copy(foolAccounts = if (accounts.isEmpty()) all - networkId else all + (networkId to accounts))
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class ChatViewModelTest {
    companion object {
        /** Shared real translation owner; callers own the ViewModelStore, dependency scope and Room. */
        @OptIn(androidx.paging.ExperimentalPagingApi::class)
        internal fun externalTranslationFixture(
            db: MotdDatabase,
            buffer: BufferEntity,
            scope: CoroutineScope,
            savedStateHandle: SavedStateHandle = SavedStateHandle(mapOf("bufferId" to buffer.id)),
            buffers: BufferRepository = FakeBufferRepository(buffer),
            connectionStates: Map<Long, IrcClientState>? = null,
            onSendMessage: ((Long, String, Long?, String?) -> Unit)? = null,
            pendingShares: PendingShareStore = PendingShareStore(),
            sendGate: CompletableDeferred<Unit>? = null,
            immediateWireAcceptance: ImmediateWireAcceptance = ImmediateWireAcceptance.ACCEPTED,
            sendRejection: SendRejectionReason? = null,
            settings: SettingsRepository = FakeSettingsRepository(),
            messages: MessageRepository? = null,
            scrollPositions: ChatScrollPositionStore = ChatScrollPositionStore(),
            dccTransfers: DccTransferController = FakeDccTransferController(),
        ): ChatViewModel {
            val foreground = FakeForegroundBufferTracker()
            val processor = EventProcessor(db, TypingTrackerImpl(), io.github.trevarj.motd.data.sync.MessageNotifier.Noop)
            return ChatViewModel(
                savedStateHandle = savedStateHandle,
                callPrefs =
                    io.github.trevarj.motd.call
                        .CallPrefs(ApplicationProvider.getApplicationContext()),
                ioDispatcher = Dispatchers.Main,
                messageRepository =
                    messages ?: MessageRepositoryImpl(
                        bufferDao = db.bufferDao(),
                        networkIdentityDao = db.networkIdentityDao(),
                        db = db,
                        reactionDao = db.reactionDao(),
                        mediatorFactory = ChatHistoryMediatorFactory { _, _, _ -> error("fixture supplies its Paging rows") },
                        historyGapDao = db.historyGapDao(),
                    ),
                bufferRepository = buffers,
                networkDao = db.networkDao(),
                networkIdentityDao = db.networkIdentityDao(),
                networkIgnoreRepository = NetworkIgnoreRepositoryImpl(db, db.networkIgnoreDao(), db.bufferDao(), NetworkIgnoreCache(db.networkIgnoreDao())),
                dccTransferDao = db.dccTransferDao(),
                dccTransferController = dccTransfers,
                connectionManager =
                    FakeConnectionManager(
                        buffer.networkId,
                        onSendMessage = onSendMessage,
                        sendGate = sendGate,
                        immediateWireAcceptance = immediateWireAcceptance,
                        sendRejection = sendRejection,
                    ).apply {
                        connectionStates?.let {
                            this.connectionStates.value = it
                            this.connectionActivity.value = this.connectionActivity.value.copy(states = it)
                        }
                    },
                typingTracker = FakeTypingTracker(),
                foregroundBufferTracker = foreground,
                linkPreviewRepository =
                    object : LinkPreviewRepository {
                        override suspend fun preview(
                            url: String,
                            networkId: Long?,
                        ): LinkPreview? = null
                    },
                audioMetadataRepository = FakeAudioMetadataRepository(),
                audioPlaybackController = FakeAudioPlaybackController(),
                draftStore = ComposerDraftStore(db),
                pendingShareStore = pendingShares,
                scrollPositionStore = scrollPositions,
                historyPageLoader = HistoryPageLoader(processor),
                settingsRepository = settings,
                foolAccountStore = if (settings is FakeSettingsRepository) settings.accountStore else settings as FoolAccountStore,
                replyPrefs = FakeReplyPrefs(),
                ebooksLabsPrefs = FakeEbooksLabsPrefs(),
                visibilityReader = MessageVisibilityReader(db),
                historyResyncCoordinator = HistoryResyncCoordinator(db = db, processor = processor, scope = scope, settingsRepository = settings),
                userDao = db.userDao(),
                contentPreviewPrefs = FakeContentPreviewPrefs(),
                readAloudController =
                    ReadAloudHarness(ApplicationProvider.getApplicationContext(), db, scope, foreground, settings).controller,
            )
        }

        internal fun roomBuffers(db: MotdDatabase) =
            BufferRepositoryImpl(
                bufferDao = db.bufferDao(),
                memberDao = db.memberDao(),
                messageDao = db.messageDao(),
                settings = FakeSettingsRepository(),
                visibilityReader = MessageVisibilityReader(db),
                localAvatarStore = LocalAvatarStore(ApplicationProvider.getApplicationContext()),
                bufferStore =
                    io.github.trevarj.motd.data.sync
                        .BufferStore(db),
            )
    }

    @get:Rule val temporary = TemporaryFolder()

    private val dispatcher = StandardTestDispatcher()
    private lateinit var db: MotdDatabase
    private lateinit var network: NetworkEntity
    private lateinit var channel: BufferEntity
    private lateinit var query: BufferEntity
    private lateinit var processor: EventProcessor

    @Volatile
    private var beforeUnreadMetadataQuery: (() -> Unit)? = null

    @Before
    fun setUp() =
        runTest {
            Dispatchers.setMain(dispatcher)
            val context = ApplicationProvider.getApplicationContext<Context>()
            db =
                Room
                    .inMemoryDatabaseBuilder(context, MotdDatabase::class.java)
                    .allowMainThreadQueries()
                    // Room work runs on the calling thread, never a pool thread. A DAO call from a runTest
                    // body must not really suspend: while the body waits on a pool thread, the scheduler
                    // is idle and advances virtual time, which fires pending timers such as the 8s entry
                    // catch-up bound mid-arrangement — a machine-speed race that only lost on CI runners.
                    .setQueryExecutor { it.run() }
                    .setTransactionExecutor { it.run() }
                    .setQueryCallback(
                        { sql, _ ->
                            beforeUnreadMetadataQuery?.let { callback ->
                                if (sql.contains(" AS unreadCount", ignoreCase = true)) callback()
                            }
                        },
                        Runnable::run,
                    ).build()
            network =
                NetworkEntity(
                    name = "test",
                    role = NetworkRole.DIRECT,
                    host = "irc.example",
                    port = 6697,
                    nick = "me",
                    username = "me",
                    realname = "Me",
                ).let { it.copy(id = db.networkDao().insert(it)) }
            channel =
                BufferEntity(
                    networkId = network.id,
                    name = "#room",
                    displayName = "#room",
                    type = BufferType.CHANNEL,
                ).let { it.copy(id = db.bufferDao().insert(it)) }
            query =
                BufferEntity(
                    networkId = network.id,
                    name = "alice",
                    displayName = "alice",
                    type = BufferType.QUERY,
                ).let { it.copy(id = db.bufferDao().insert(it)) }
            processor = EventProcessor(db, TypingTrackerImpl(), io.github.trevarj.motd.data.sync.MessageNotifier.Noop)
        }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    @Test
    fun dccOriginalConsentIsBoundToOneAttemptAndNeverOfferedForOtherFailures() =
        runTest(dispatcher) {
            val calls = mutableListOf<Triple<Long, Uri, Boolean>>()
            val staged = temporary.newFile()
            var failure: Exception? = MetadataNotSupportedException()
            val controller =
                FakeDccTransferController { bufferId, uri, allowOriginal ->
                    calls += Triple(bufferId, uri, allowOriginal)
                    failure?.let { throw it }
                    stagedReview(query, staged)
                }
            val vm = externalTranslationFixture(db, query, backgroundScope, dccTransfers = controller)
            val first = Uri.parse("content://files/first")
            val second = Uri.parse("content://files/second")
            try {
                runCurrent()
                vm.sendDccFile(first)
                runCurrent()
                val consent = requireNotNull(vm.dccSendFailure.value)
                assertTrue(consent.canSendOriginal)
                assertNull(vm.dccSendReview.value)
                failure = null
                vm.sendDccOriginal(consent)
                vm.sendDccOriginal(consent)
                runCurrent()
                assertEquals(listOf(Triple(query.id, first, false), Triple(query.id, first, true)), calls)
                assertNull(vm.dccSendFailure.value)
                val review = requireNotNull(vm.dccSendReview.value)
                assertEquals("staged.bin", review.filename)
                assertEquals(staged.length(), review.sizeBytes)
                assertEquals(query.displayName, review.peerNick)
                assertEquals(network.name, review.networkName)
                assertTrue(staged.exists())
                assertTrue(controller.sent.isEmpty())
                vm.confirmDccSend(review)
                vm.confirmDccSend(review)
                runCurrent()
                assertEquals(listOf(review), controller.sent)
                assertNull(vm.dccSendReview.value)
                assertFalse(staged.exists())

                failure = MetadataNotSupportedException()
                vm.sendDccFile(second)
                runCurrent()
                val nextConsent = requireNotNull(vm.dccSendFailure.value)
                vm.sendDccOriginal(consent)
                runCurrent()
                assertEquals(3, calls.size)
                assertEquals(Triple(query.id, second, false), calls.last())
                assertSame(nextConsent, vm.dccSendFailure.value)

                failure = IllegalStateException("Cannot prepare file")
                vm.sendDccOriginal(nextConsent)
                runCurrent()
                val error = requireNotNull(vm.dccSendFailure.value)
                assertFalse(error.canSendOriginal)
                assertNull(error.message)
                assertNull(vm.dccSendReview.value)
                vm.sendDccOriginal(error)
                runCurrent()
                assertEquals(4, calls.size)
                vm.dismissDccSendFailure(error)
                assertNull(vm.dccSendFailure.value)

                vm.sendDccFile(first)
                runCurrent()
                assertFalse(requireNotNull(vm.dccSendFailure.value).canSendOriginal)
                assertEquals(Triple(query.id, first, false), calls.last())

                failure = CancellationException("Cancelled")
                vm.sendDccFile(second)
                runCurrent()
                assertNull(vm.dccSendFailure.value)
            } finally {
                vm.viewModelScope.cancel()
            }
        }

    @Test
    fun dccReviewClosesOnDismissReplacementAndQueryChange() =
        runTest(dispatcher) {
            val files = List(3) { temporary.newFile() }
            val staged = files.iterator()
            val buffers = FakeBufferRepository(query)
            val controller = FakeDccTransferController { _, _, _ -> stagedReview(query, staged.next()) }
            val vm = externalTranslationFixture(db, query, backgroundScope, buffers = buffers, dccTransfers = controller)
            val source = Uri.parse("content://files/generated")
            try {
                runCurrent()
                vm.sendDccFile(source)
                runCurrent()
                val dismissed = requireNotNull(vm.dccSendReview.value)
                vm.dismissDccSendReview(dismissed)
                assertFalse(files[0].exists())
                assertNull(vm.dccSendReview.value)

                vm.sendDccFile(source)
                runCurrent()
                val replaced = requireNotNull(vm.dccSendReview.value)
                vm.sendDccFile(source)
                runCurrent()
                val active = requireNotNull(vm.dccSendReview.value)
                assertEquals(1, temporary.root.list()?.size)
                vm.dismissDccSendReview(replaced)
                assertSame(active, vm.dccSendReview.value)
                vm.confirmDccSend(dismissed)
                vm.confirmDccSend(replaced)
                assertTrue(controller.sent.isEmpty())

                buffers.update(query.copy(name = "bob", displayName = "Bob"))
                runCurrent()
                vm.confirmDccSend(active)
                assertTrue(controller.sent.isEmpty())
                assertNull(vm.dccSendReview.value)
                assertEquals(0, temporary.root.list()?.size)
            } finally {
                vm.viewModelScope.cancel()
            }
        }

    @Test
    fun dccOriginalConsentCannotMoveToAnotherQuery() =
        runTest(dispatcher) {
            val buffers = FakeBufferRepository(query)
            val calls = mutableListOf<Pair<Long, Boolean>>()
            val controller =
                FakeDccTransferController { id, _, allowOriginal ->
                    calls += id to allowOriginal
                    throw MetadataNotSupportedException()
                }
            val vm = externalTranslationFixture(db, query, backgroundScope, buffers = buffers, dccTransfers = controller)
            try {
                runCurrent()
                vm.sendDccFile(Uri.parse("content://files/generated"))
                runCurrent()
                val consent = requireNotNull(vm.dccSendFailure.value)
                buffers.update(query.copy(id = query.id + 1, name = "bob", displayName = "Bob"))
                runCurrent()
                vm.sendDccOriginal(consent)
                runCurrent()
                assertEquals(listOf(query.id to false), calls)
                assertNull(vm.dccSendFailure.value)
                assertNull(vm.dccSendReview.value)
                assertTrue(controller.sent.isEmpty())
            } finally {
                vm.viewModelScope.cancel()
            }
        }

    @Test
    fun dccCancelledPreparationDiscardsLateResultAndViewModelClearingClosesReview() =
        runTest(dispatcher) {
            val late = temporary.newFile()
            val active = temporary.newFile()
            val first = Uri.parse("content://files/first")
            val second = Uri.parse("content://files/second")
            val release = CompletableDeferred<Unit>()
            val controller =
                FakeDccTransferController { _, uri, _ ->
                    if (uri == first) {
                        withContext(NonCancellable) { release.await() }
                        stagedReview(query, late)
                    } else {
                        stagedReview(query, active)
                    }
                }
            val store = ViewModelStore()
            val factory =
                object : ViewModelProvider.Factory {
                    @Suppress("UNCHECKED_CAST")
                    override fun <T : ViewModel> create(modelClass: Class<T>): T = externalTranslationFixture(db, query, backgroundScope, dccTransfers = controller) as T
                }
            val vm = ViewModelProvider(store, factory)[ChatViewModel::class.java]
            try {
                runCurrent()
                vm.sendDccFile(first)
                runCurrent()
                assertTrue(vm.preparingDccSend.value)
                assertNull(vm.dccSendReview.value)
                vm.sendDccFile(second)
                runCurrent()
                val current = requireNotNull(vm.dccSendReview.value)
                assertFalse(vm.preparingDccSend.value)

                release.complete(Unit)
                runCurrent()
                assertFalse(late.exists())
                assertTrue(active.exists())
                assertSame(current, vm.dccSendReview.value)
                assertTrue(controller.sent.isEmpty())
            } finally {
                release.complete(Unit)
                store.clear()
            }
            assertFalse(active.exists())
            assertNull(vm.dccSendReview.value)
        }

    @Test
    fun dccPreparationConsentAndReviewSurviveRotationOfTheSameQueryVisit() =
        runTest(dispatcher) {
            val file = temporary.newFile()
            val source = Uri.parse("content://files/generated")
            val finishPreparation = CompletableDeferred<Unit>()
            val controller =
                FakeDccTransferController { _, _, allowOriginal ->
                    if (!allowOriginal) throw MetadataNotSupportedException()
                    finishPreparation.await()
                    stagedReview(query, file)
                }
            val host = Robolectric.buildActivity(ComponentActivity::class.java).setup()
            val factory =
                object : ViewModelProvider.Factory {
                    @Suppress("UNCHECKED_CAST")
                    override fun <T : ViewModel> create(modelClass: Class<T>): T = externalTranslationFixture(db, query, backgroundScope, dccTransfers = controller) as T
                }

            fun navigation(saved: Bundle? = null) =
                NavHostController(host.get()).apply {
                    setLifecycleOwner(host.get())
                    setViewModelStore(host.get().viewModelStore)
                    navigatorProvider.addNavigator(ComposeNavigator())
                    restoreState(saved)
                    graph =
                        createGraph(startDestination = ChatListRoute) {
                            composable<ChatListRoute> {}
                            composable<ChatRoute> {}
                        }
                }
            var nav = navigation()
            nav.navigate(ChatRoute(query.id))
            val entry = checkNotNull(nav.currentBackStackEntry)
            val vm = ViewModelProvider(entry, factory)[ChatViewModel::class.java]
            var detach = observeDccSendVisit(nav, entry, host.get(), vm::clearDccSendAttempt)

            fun rotate() {
                val saved = nav.saveState()
                val oldActivity = host.get()
                val rotated = Configuration(oldActivity.resources.configuration)
                rotated.orientation =
                    if (rotated.orientation == Configuration.ORIENTATION_LANDSCAPE) {
                        Configuration.ORIENTATION_PORTRAIT
                    } else {
                        Configuration.ORIENTATION_LANDSCAPE
                    }
                vm.onPause() // The screen's foreground gate also pauses during recreation.
                host.configurationChange(rotated)
                assertTrue(host.get() !== oldActivity)
                detach()
                nav = navigation(saved)
                val restored = checkNotNull(nav.currentBackStackEntry)
                assertEquals(entry.id, restored.id)
                assertSame(vm, ViewModelProvider(restored, factory)[ChatViewModel::class.java])
                detach = observeDccSendVisit(nav, restored, host.get(), vm::clearDccSendAttempt)
                vm.onResume()
            }

            try {
                vm.onResume()
                runCurrent()
                vm.sendDccFile(source)
                runCurrent()
                val consent = requireNotNull(vm.dccSendFailure.value)
                assertTrue(consent.canSendOriginal)
                rotate()
                assertSame(consent, vm.dccSendFailure.value)

                vm.sendDccOriginal(consent)
                runCurrent()
                rotate()
                assertTrue(vm.preparingDccSend.value)
                assertNull(vm.dccSendReview.value)

                finishPreparation.complete(Unit)
                runCurrent()
                val review = requireNotNull(vm.dccSendReview.value)
                rotate()
                assertSame(review, vm.dccSendReview.value)
                assertTrue(file.exists())

                nav.navigate(ChatRoute(query.id + 1))
                assertNull(vm.dccSendReview.value)
                assertFalse(file.exists())
                vm.confirmDccSend(review)
                assertTrue(controller.sent.isEmpty())

                assertTrue(nav.popBackStack())
                vm.sendDccFile(source)
                runCurrent()
                assertTrue(requireNotNull(vm.dccSendFailure.value).canSendOriginal)
                host.pause().stop()
                assertNull(vm.dccSendFailure.value)
            } finally {
                detach()
                host.close()
            }
        }

    @Test
    fun dccConfirmFailureShowsOnlySafeValidationReason() =
        runTest(dispatcher) {
            val file = temporary.newFile()
            val controller = FakeDccTransferController { _, _, _ -> stagedReview(query, file) }
            val vm = externalTranslationFixture(db, query, backgroundScope, dccTransfers = controller)
            try {
                runCurrent()
                for (reason in listOf(IllegalStateException("private resolver detail"), DccSendUnavailableException("Query changed"))) {
                    vm.sendDccFile(Uri.parse("content://files/generated"))
                    runCurrent()
                    controller.sendFailure = reason
                    vm.confirmDccSend(requireNotNull(vm.dccSendReview.value))
                    runCurrent()
                    val error = requireNotNull(vm.dccSendFailure.value)
                    assertEquals((reason as? DccSendUnavailableException)?.message, error.message)
                    assertFalse(error.canSendOriginal)
                    assertNull(vm.dccSendReview.value)
                    assertFalse(file.exists())
                }
            } finally {
                vm.viewModelScope.cancel()
            }
        }

    private fun DccTransferController.stagedReview(
        room: BufferEntity,
        file: File,
    ): PreparedDccSend {
        file.writeText("generated fixture")
        val source = AttachmentSource.LocalFile(file, "staged.bin", "application/octet-stream")
        return PreparedDccSend(
            bufferId = room.id,
            networkId = room.networkId,
            filename = source.name,
            sizeBytes = file.length(),
            peerNick = room.displayName,
            networkName = network.name,
            normalizedPeer = room.name,
            owner = this,
            upload = PreparedUpload(source, file),
            requireCurrentTarget = { error("Fake owns confirmation") },
        )
    }

    @Test
    fun forwardPayloadQuotesEveryPhysicalLineWithOptionalSender() {
        val source = message(channel.id, "Hello\nworld", "historical", "alice")
        assertEquals("> alice: Hello\n> alice: world", forwardMessageText(source, includeSender = true))
        assertEquals("> Hello\n> world", forwardMessageText(source, includeSender = false))

        val blankLines = source.copy(text = "\n Hello \n\nalice: world\n")
        assertEquals(
            "> alice: \n> alice:  Hello \n> alice: \n> alice: alice: world\n> alice: ",
            forwardMessageText(blankLines, includeSender = true),
        )
        assertEquals(
            "> \n>  Hello \n> \n> alice: world\n> ",
            forwardMessageText(blankLines, includeSender = false),
        )
    }

    @Test
    fun forwardPayloadCleansControlsAndKeepsPlainUnicodeContent() {
        val source =
            message(
                channel.id,
                "\u0000\u0002Hello\u0002\t\u000304red\u000f\u0007\u001b\u007f\r\n" +
                    "/me waves\r/join #other\n/raw PRIVMSG #other :hello\n" +
                    "\u0001ACTION 🦑 👍🏽 👩🏽‍💻 e\u0301\u0001\n`alice` **literal**",
                null,
                "\u0002al\u0002\r\nice\t\u0000\u007f",
            ).copy(ircFormattedText = "\u0002Different rendering payload\u0002")
        val expected = "Hello red\n/me waves\n/join #other\n/raw PRIVMSG #other :hello\nACTION 🦑 👍🏽 👩🏽‍💻 e\u0301\n`alice` **literal**"
        assertEquals("> " + expected.replace("\n", "\n> "), forwardMessageText(source, includeSender = false))
        assertEquals("> al ice : " + expected.replace("\n", "\n> al ice : "), forwardMessageText(source, includeSender = true))
        assertTrue(canForwardMessage(source, BufferType.CHANNEL))

        val otherControls = (0..31).filterNot { it == 9 || it == 10 || it == 13 }.joinToString("") { it.toChar().toString() } + "\u007f"
        assertEquals("> ab", forwardMessageText(source.copy(text = "a${otherControls}b"), includeSender = false))
        assertEquals("> a\n> \n> b", forwardMessageText(source.copy(text = "a\r\r\nb"), includeSender = false))
        assertEquals("> al ice: Hello", forwardMessageText(source.copy(text = "Hello", sender = "al\rice"), includeSender = true))

        val attachment = source.copy(kind = MessageKind.ACTION, text = "[voice 0:12 audio/ogg] https://example.org/voice.ogg", sender = "alice")
        assertEquals("> alice: [voice 0:12 audio/ogg] https://example.org/voice.ogg", forwardMessageText(attachment, includeSender = true))
    }

    @Test
    fun forwardEligibilityRequiresConversationKindAndCleanVisibleContent() {
        val source = message(channel.id, "Saved conversation", "historical", "alice", id = 42)
        val conversationKinds = listOf(MessageKind.PRIVMSG, MessageKind.NOTICE, MessageKind.ACTION)
        val availableSources =
            listOf(
                source,
                source.copy(msgid = null),
                source.copy(msgid = null, isSelf = true, pendingLabel = "pending"),
                source.copy(msgid = null, isSelf = true, failed = true),
                source.copy(text = "[voice 0:12 audio/ogg] https://example.org/voice.ogg"),
            )
        for (bufferType in listOf(BufferType.CHANNEL, BufferType.QUERY)) {
            for (kind in conversationKinds) {
                for (available in availableSources) {
                    assertTrue("$bufferType $kind $available", canForwardMessage(available.copy(kind = kind), bufferType))
                }
            }
        }
        for (kind in MessageKind.entries.filterNot { it in conversationKinds }) {
            assertFalse(kind.name, canForwardMessage(source.copy(kind = kind), BufferType.CHANNEL))
        }
        assertFalse(canForwardMessage(source, BufferType.SERVER))
        assertFalse(canForwardMessage(source, null))

        val controls = (0..31).joinToString("") { it.toChar().toString() } + "\u007f"
        for (blank in listOf("", " \t\r\n", "\u000304\u0002\u000f", controls)) {
            assertFalse("blank body: $blank", canForwardMessage(source.copy(text = blank), BufferType.CHANNEL))
            assertFalse("blank sender: $blank", canForwardMessage(source.copy(sender = blank), BufferType.CHANNEL))
        }
        assertFalse(canForwardMessage(source.copy(text = "", ircFormattedText = "Nonblank rendering payload"), BufferType.CHANNEL))
    }

    @Test
    fun voiceInviteSendsOnlyToSelectedQueriesAndRetriesOnlyRejectedRecipients() =
        runTest {
            db.bufferDao().setJoined(channel.id, true)
            val manager =
                FakeConnectionManager(network.id).apply {
                    callInviteQueryBuffers = mapOf("Alice" to query.id, "Bob" to 987L)
                    rejectSingleLineIn = 987L
                }
            val prefs =
                io.github.trevarj.motd.call
                    .CallPrefs(ApplicationProvider.getApplicationContext())
            prefs.setEnabled(false)
            val vm = viewModel(channel, manager, messages = seamRepository(), buffers = roomBuffers(), callPrefs = prefs)
            try {
                vm.state.first { it.buffer?.joined == true }
                val url = "https://zoom.us/j/1234?pwd=a%2Bb"
                assertEquals(0, vm.sendCallInvite(url, "Come talk", listOf("Alice")).accepted)
                assertTrue(manager.messageAttempts.isEmpty())
                prefs.setEnabled(true)
                val result = vm.sendCallInvite(url, "Come talk\nif free", listOf("Alice", "ALICE", "Bob", "#not-a-nick", "me"))
                assertEquals(1, result.accepted)
                assertEquals(listOf("Bob", "#not-a-nick", "me"), result.failed)
                assertEquals(listOf(query.id, 987L), manager.messageAttempts.map { it.bufferId })
                assertEquals(listOf("Call link: $url Come talk if free"), manager.messages.map { it.text })

                manager.rejectSingleLineIn = null
                val retry = vm.sendCallInvite(url, "Come talk if free", result.failed)
                assertEquals(1, retry.accepted)
                assertEquals(listOf(query.id, 987L), manager.messages.map { it.bufferId })
            } finally {
                prefs.setEnabled(false)
                vm.viewModelScope.cancel()
            }
        }

    @Test
    fun forwardPreviewUsesOptionalSenderAndNeverTouchesDrafts() =
        runTest {
            val source = seedTranslationSource().copy(text = "Hello\nworld")
            db.messageDao().update(source)
            val targetReply = seedTranslationSource(id = 89, roomId = query.id)
            val drafts = ComposerDraftStore(db)
            drafts.saveDraft(channel.id, "Unsent source\nwith reply", source.id)
            drafts.saveDraft(query.id, "Unsent destination\nwith reply", targetReply.id)
            val shares = PendingShareStore()
            val pending = PendingShare.Text("Untouched payload")
            shares.set(pending)
            val manager = FakeConnectionManager(network.id)
            val vm = viewModel(channel, manager, messages = seamRepository(), buffers = roomBuffers(), drafts = drafts, shares = shares)
            try {
                backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect() }
                vm.composerDraft.first { it.hydrated }
                vm.state.first { it.replyTo?.id == source.id }
                vm.openForward(source)
                val target = vm.forwardTargets.first { it.any { row -> row.bufferId == query.id } }.single { it.bufferId == query.id }
                val composer = vm.composerDraft.value
                val sourceDraft = drafts.loadDraft(channel.id)
                val destinationDraft = drafts.loadDraft(query.id)

                assertTrue(requireNotNull(vm.forwardState.value).includeSender)
                vm.openForward(targetReply)
                assertEquals(source, vm.forwardState.value?.source)
                vm.selectForwardDestination(target)
                vm.setForwardIncludeSender(false)
                assertEquals("> Hello\n> world", forwardMessageText(source, requireNotNull(vm.forwardState.value).includeSender))
                vm.changeForwardDestination()
                assertNull(vm.forwardState.value?.destination)
                vm.selectForwardDestination(target)
                vm.dismissForward()
                assertNull(vm.forwardState.value)
                assertTrue(manager.messageAttempts.isEmpty())

                for ((include, expected) in listOf(true to "> alice: Hello\n> alice: world", false to "> Hello\n> world")) {
                    vm.openForward(source)
                    assertTrue(requireNotNull(vm.forwardState.value).includeSender)
                    vm.selectForwardDestination(target)
                    vm.setForwardIncludeSender(include)
                    assertEquals(expected, forwardMessageText(source, requireNotNull(vm.forwardState.value).includeSender))
                    vm.confirmForward()
                    assertTrue(requireNotNull(vm.forwardState.value).sending)
                    runCurrent()
                    assertNull(vm.forwardState.value)
                    assertEquals(SentMessage(query.id, expected, null, null), manager.messages.last())
                    assertEquals(composer, vm.composerDraft.value)
                    assertEquals(source, vm.state.value.replyTo)
                    assertEquals(sourceDraft, drafts.loadDraft(channel.id))
                    assertEquals(destinationDraft, drafts.loadDraft(query.id))
                    assertEquals(pending, shares.peek())
                    assertEquals(source, db.messageDao().byCanonicalId(source.id))
                    assertEquals(targetReply, db.messageDao().byCanonicalId(targetReply.id))
                }
                assertEquals(2, manager.messageAttempts.size)
                assertTrue(manager.sentLines.isEmpty())
                assertTrue(manager.commandOrigins.isEmpty())
            } finally {
                vm.viewModelScope.cancel()
            }
        }

    @Test
    fun forwardTargetsFollowSheetLifetimeAndReopenWithFreshDestinations() =
        runTest {
            val source = seedTranslationSource()
            val rows = roomBuffers().observeChatList().first()
            val sourceRow = rows.single { it.bufferId == channel.id }
            val queryRow = rows.single { it.bufferId == query.id }
            val channelTarget = sourceRow.copy(bufferId = query.id + 1, displayName = "#destination")
            val remoteTarget = queryRow.copy(bufferId = query.id + 2, networkId = network.id + 1, displayName = "remote")
            val archived = queryRow.copy(bufferId = query.id + 3, archived = true)
            val server = sourceRow.copy(bufferId = query.id + 4, type = BufferType.SERVER)
            val buffers =
                FakeBufferRepository(channel).apply {
                    chatList.value = listOf(sourceRow, channelTarget, archived, queryRow, remoteTarget, server)
                }
            val ready = IrcClientState.Ready("me", emptySet(), emptyMap())
            val manager = FakeConnectionManager(network.id)
            val vm = viewModel(channel, manager, buffers = buffers)
            val observed = mutableListOf<List<ChatListRow>>()
            try {
                // ChatScreen collects this even while the forwarding sheet is closed.
                val collector =
                    backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                        vm.forwardTargets.collect { observed += it }
                    }
                vm.state.first { it.buffer != null }
                runCurrent()
                assertEquals(emptyList<ChatListRow>(), observed.last())
                assertEquals(0, buffers.chatList.subscriptionCount.value)

                vm.openForward(source)
                runCurrent()
                assertEquals(listOf(channelTarget, queryRow), observed.last())
                assertEquals(1, buffers.chatList.subscriptionCount.value)
                manager.connectionStates.value = mapOf(network.id to ready, remoteTarget.networkId to ready)
                runCurrent()
                assertEquals(listOf(channelTarget, queryRow, remoteTarget), observed.last())

                // Queue a changed list before dismissal; no stale targets may survive closing.
                buffers.chatList.value = listOf(queryRow.copy(displayName = "stale"))
                vm.dismissForward()
                runCurrent()
                assertNull(vm.forwardState.value)
                assertEquals(emptyList<ChatListRow>(), observed.last())
                assertEquals(0, buffers.chatList.subscriptionCount.value)

                val renamed = queryRow.copy(displayName = "renamed")
                val freshRemote = remoteTarget.copy(displayName = "fresh remote")
                buffers.chatList.value = listOf(renamed, channelTarget.copy(archived = true), freshRemote)
                manager.connectionStates.value = mapOf(network.id to IrcClientState.Disconnected, remoteTarget.networkId to ready)
                runCurrent()
                assertEquals(emptyList<ChatListRow>(), observed.last())
                assertEquals(0, buffers.chatList.subscriptionCount.value)
                assertTrue(collector.isActive)

                vm.openForward(source)
                runCurrent()
                assertEquals(listOf(freshRemote), observed.last())
                assertEquals(1, buffers.chatList.subscriptionCount.value)
                manager.connectionStates.value = mapOf(network.id to ready, remoteTarget.networkId to ready)
                runCurrent()
                assertEquals(listOf(renamed, freshRemote), observed.last())

                vm.dismissForward()
                runCurrent()
                assertEquals(emptyList<ChatListRow>(), observed.last())
                assertEquals(0, buffers.chatList.subscriptionCount.value)
                assertTrue(manager.messageAttempts.isEmpty())
            } finally {
                vm.viewModelScope.cancel()
            }
        }

    @Test
    fun forwardTargetsKeepChatOrderAndSendSameNamedCrossNetworkChatsById() =
        runTest {
            val otherNetwork = network.copy(id = 0, name = "other").let { it.copy(id = db.networkDao().insert(it)) }
            val otherQuery = query.copy(id = 0, networkId = otherNetwork.id).let { it.copy(id = db.bufferDao().insert(it)) }
            val agent =
                channel
                    .copy(
                        id = 0,
                        networkId = otherNetwork.id,
                        name = "#agent",
                        displayName = "#agent",
                        joined = true,
                    ).let { it.copy(id = db.bufferDao().insert(it)) }
            for (excluded in listOf(
                channel.copy(id = 0, name = "*", displayName = "server", type = BufferType.SERVER),
                channel.copy(id = 0, name = "#archived", displayName = "#archived", archived = true),
                channel.copy(id = 0, name = "#closing", displayName = "#closing", pendingCloseAt = 1),
                query.copy(id = 0, name = "dismissed", displayName = "dismissed", dismissed = true),
                query.copy(id = 0, name = "redirect", displayName = "redirect", redirectToRoomId = query.id),
            )) {
                db.bufferDao().insert(excluded)
            }
            val source = seedTranslationSource()
            val buffers = roomBuffers()
            val shares = PendingShareStore()
            val pending = PendingShare.Text("Unrelated text")
            shares.set(pending)
            val manager = FakeConnectionManager(network.id)
            val ready = IrcClientState.Ready("destinationNick", emptySet(), emptyMap())
            manager.connectionStates.value = mapOf(network.id to ready, otherNetwork.id to ready)
            val vm = viewModel(channel, manager, messages = seamRepository(), buffers = buffers, shares = shares)
            try {
                vm.state.first { it.buffer != null }
                vm.openForward(source)
                val targets = vm.forwardTargets.first { it.size == 3 }
                val expectedIds =
                    buffers
                        .observeChatList()
                        .first()
                        .filter { it.bufferId in setOf(query.id, otherQuery.id, agent.id) }
                        .map { it.bufferId }
                assertEquals(expectedIds, targets.map { it.bufferId })
                assertEquals(2, targets.count { it.displayName == "alice" })
                assertEquals(listOf(network.name, otherNetwork.name).toSet(), targets.filter { it.displayName == "alice" }.map { it.networkName }.toSet())

                // An offline source is still readable; only the destination's connection admits send.
                manager.connectionStates.value = mapOf(network.id to IrcClientState.Disconnected, otherNetwork.id to ready)
                vm.forwardTargets.first { it.size == 2 }
                vm.selectForwardDestination(targets.single { it.bufferId == otherQuery.id })
                vm.confirmForward()
                runCurrent()
                assertNull(vm.forwardState.value)
                manager.connectionStates.value = mapOf(network.id to ready, otherNetwork.id to ready)
                for (id in listOf(query.id, agent.id)) {
                    vm.openForward(source)
                    vm.forwardTargets.first { it.size == 3 }
                    vm.selectForwardDestination(targets.single { it.bufferId == id })
                    vm.confirmForward()
                    runCurrent()
                    assertNull(vm.forwardState.value)
                }
                assertEquals(listOf(otherQuery.id, query.id, agent.id), manager.messages.map { it.bufferId })
                assertTrue(manager.messages.all { it.text == forwardMessageText(source, true) && it.replyTo == null && it.channelContext == null })
                assertEquals(pending, shares.peek())
                assertTrue(manager.joins.isEmpty())
                assertTrue(manager.commandOrigins.isEmpty())
            } finally {
                vm.viewModelScope.cancel()
            }
        }

    @Test
    fun forwardChangedDeletedRedactedOrWrongRoomSourceRequiresReopening() =
        runTest {
            val source = seedTranslationSource()
            val manager = FakeConnectionManager(network.id)
            val vm = viewModel(channel, manager, messages = seamRepository(), buffers = roomBuffers())
            try {
                vm.state.first { it.buffer != null }
                for (changed in listOf(
                    source.copy(text = "Changed text"),
                    source.copy(sender = "mallory"),
                    source.copy(kind = MessageKind.NOTICE),
                    source.copy(kind = MessageKind.REDACTED),
                    source.copy(text = ""),
                    source.copy(bufferId = query.id),
                    null,
                )) {
                    vm.openForward(source)
                    val target = vm.forwardTargets.first { it.isNotEmpty() }.single()
                    vm.selectForwardDestination(target)
                    if (changed == null) db.messageDao().deleteById(source.id) else db.messageDao().update(changed)
                    vm.confirmForward()
                    runCurrent()
                    val invalid = requireNotNull(vm.forwardState.value)
                    assertEquals(MessageForwardError.SOURCE_UNAVAILABLE, invalid.error)
                    assertEquals(source, invalid.source)
                    assertFalse(invalid.sending)
                    vm.confirmForward()
                    vm.changeForwardDestination()
                    vm.selectForwardDestination(target)
                    vm.setForwardIncludeSender(false)
                    vm.openForward(source.copy(text = "A new request"))
                    assertTrue(vm.forwardState.value === invalid)
                    assertTrue(manager.messageAttempts.isEmpty())
                    vm.dismissForward()
                    db.messageDao().deleteById(source.id)
                    db.messageDao().insertAll(listOf(source))
                }
            } finally {
                vm.viewModelScope.cancel()
            }
        }

    @Test
    fun forwardCanonicalEventAndRoomMergeWithUnchangedContentKeepsReviewedPayload() =
        runTest {
            val source = seedTranslationSource()
            val winnerRoom = channel.copy(id = 0, name = "#winner", displayName = "#winner").let { it.copy(id = db.bufferDao().insert(it)) }
            val winner = source.copy(id = 89, bufferId = winnerRoom.id, dedupKey = "winner", msgid = "winner")
            db.messageDao().insertAll(listOf(winner))
            val manager = FakeConnectionManager(network.id)
            val vm = viewModel(channel, manager, messages = seamRepository(), buffers = roomBuffers())
            try {
                vm.state.first { it.buffer?.id == channel.id }
                vm.openForward(source)
                val target = vm.forwardTargets.first { it.any { row -> row.bufferId == query.id } }.single { it.bufferId == query.id }
                vm.selectForwardDestination(target)
                db.bufferDao().update(channel.copy(redirectToRoomId = winnerRoom.id))
                db.canonicalTimelineDao().upsertEventRedirect(EventRedirectEntity(source.id, winner.id))
                db.messageDao().deleteById(source.id)
                vm.state.first { it.buffer?.id == winnerRoom.id }
                vm.forwardTargets.first { it.none { row -> row.bufferId == winnerRoom.id } }
                vm.confirmForward()
                runCurrent()
                assertNull(vm.forwardState.value)
                assertEquals(listOf(SentMessage(query.id, forwardMessageText(source, true), null, null)), manager.messages)
            } finally {
                vm.viewModelScope.cancel()
            }
        }

    @Test
    fun forwardRevalidatesDestinationMembershipAndConnectionBeforeEveryAttempt() =
        runTest {
            val destination =
                channel
                    .copy(id = 0, name = "#destination", displayName = "#destination")
                    .let { it.copy(id = db.bufferDao().insert(it)) }
            val source = seedTranslationSource()
            val manager = FakeConnectionManager(network.id)
            val vm = viewModel(channel, manager, messages = seamRepository(), buffers = roomBuffers())
            try {
                vm.state.first { it.buffer != null }
                vm.openForward(source)
                val target = vm.forwardTargets.first { it.any { row -> row.bufferId == destination.id } }.single { it.bufferId == destination.id }
                vm.selectForwardDestination(target)
                vm.confirmForward()
                runCurrent()
                assertEquals(MessageForwardError.TARGET_UNAVAILABLE, vm.forwardState.value?.error)
                assertEquals(target, vm.forwardState.value?.destination)
                assertTrue(manager.messageAttempts.isEmpty())
                db.bufferDao().update(destination.copy(joined = true))
                manager.publishState(network.id, IrcClientState.Disconnected)
                vm.confirmForward()
                runCurrent()
                assertEquals(MessageForwardError.TARGET_UNAVAILABLE, vm.forwardState.value?.error)
                assertTrue(manager.messageAttempts.isEmpty())
                manager.publishState(network.id, IrcClientState.Ready("me", emptySet(), emptyMap()))
                vm.confirmForward()
                runCurrent()
                assertNull(vm.forwardState.value)
                assertEquals(listOf(SentMessage(destination.id, forwardMessageText(source, true), null, null)), manager.messages)
                assertTrue(manager.joins.isEmpty())
            } finally {
                vm.viewModelScope.cancel()
            }
        }

    @Test
    fun forwardDestinationLifecycleOrReviewedIdentityChangeInvalidatesSelection() =
        runTest {
            val source = seedTranslationSource()
            val otherNetwork = network.copy(id = 0, name = "other").let { it.copy(id = db.networkDao().insert(it)) }
            val manager = FakeConnectionManager(network.id)
            manager.connectionStates.value = mapOf(network.id to IrcClientState.Ready("me", emptySet(), emptyMap()), otherNetwork.id to IrcClientState.Ready("me", emptySet(), emptyMap()))
            val vm = viewModel(channel, manager, messages = seamRepository(), buffers = roomBuffers())
            try {
                vm.state.first { it.buffer != null }
                for (changed in listOf(
                    query.copy(archived = true),
                    query.copy(dismissed = true),
                    query.copy(pendingCloseAt = 1),
                    query.copy(type = BufferType.SERVER),
                    query.copy(networkId = otherNetwork.id),
                    query.copy(displayName = "Renamed chat"),
                    query.copy(redirectToRoomId = channel.id),
                )) {
                    vm.openForward(source)
                    val target = vm.forwardTargets.first { it.any { row -> row.bufferId == query.id } }.single { it.bufferId == query.id }
                    vm.selectForwardDestination(target)
                    db.bufferDao().update(changed)
                    vm.confirmForward()
                    runCurrent()
                    assertEquals(MessageForwardError.TARGET_UNAVAILABLE, vm.forwardState.value?.error)
                    assertNull(vm.forwardState.value?.destination)
                    assertFalse(requireNotNull(vm.forwardState.value).sending)
                    assertTrue(manager.messageAttempts.isEmpty())
                    vm.dismissForward()
                    db.bufferDao().update(query)
                }
                vm.openForward(source)
                val target = vm.forwardTargets.first { it.any { row -> row.bufferId == query.id } }.single { it.bufferId == query.id }
                vm.selectForwardDestination(target)
                db.networkDao().update(network.copy(name = "Renamed network"))
                vm.confirmForward()
                runCurrent()
                assertEquals(MessageForwardError.TARGET_UNAVAILABLE, vm.forwardState.value?.error)
                assertNull(vm.forwardState.value?.destination)
                assertTrue(manager.messageAttempts.isEmpty())
                vm.dismissForward()
                db.networkDao().update(network)
                vm.openForward(source)
                val restoredTarget =
                    vm.forwardTargets
                        .first { rows -> rows.any { it.bufferId == query.id && it.networkName == network.name } }
                        .single { it.bufferId == query.id }
                vm.selectForwardDestination(restoredTarget)
                db.bufferDao().deleteBufferRow(query.id)
                vm.confirmForward()
                runCurrent()
                assertEquals(MessageForwardError.TARGET_UNAVAILABLE, vm.forwardState.value?.error)
                assertNull(vm.forwardState.value?.destination)
                assertTrue(manager.messageAttempts.isEmpty())
            } finally {
                vm.viewModelScope.cancel()
            }
        }

    @Test
    fun forwardSourceRoomIsNeverADestination() =
        runTest {
            val source = seedTranslationSource()
            val manager = FakeConnectionManager(network.id)
            val buffers = roomBuffers()
            val vm = viewModel(channel, manager, messages = seamRepository(), buffers = buffers)
            try {
                vm.state.first { it.buffer != null }
                val sourceRow = buffers.observeChatList().first().single { it.bufferId == channel.id }
                vm.openForward(source)
                vm.selectForwardDestination(sourceRow)
                vm.confirmForward()
                runCurrent()
                assertEquals(MessageForwardError.TARGET_UNAVAILABLE, vm.forwardState.value?.error)
                assertTrue(manager.messageAttempts.isEmpty())
            } finally {
                vm.viewModelScope.cancel()
            }
        }

    @Test
    fun forwardHeldSendAdmitsOneConfirmationAndIgnoresEveryMutationAndDismissal() =
        runTest {
            val source = seedTranslationSource()
            val gate = CompletableDeferred<Unit>()
            val manager = FakeConnectionManager(network.id, sendGate = gate)
            val vm = viewModel(channel, manager, messages = seamRepository(), buffers = roomBuffers())
            try {
                vm.state.first { it.buffer != null }
                vm.openForward(source)
                val target = vm.forwardTargets.first { it.isNotEmpty() }.single()
                vm.selectForwardDestination(target)
                vm.confirmForward()
                val admitted = requireNotNull(vm.forwardState.value)
                assertTrue(admitted.sending)
                vm.confirmForward()
                vm.dismissForward()
                vm.changeForwardDestination()
                vm.selectForwardDestination(target.copy(displayName = "Changed"))
                vm.setForwardIncludeSender(false)
                vm.openForward(source.copy(text = "Different request"))
                assertTrue(vm.forwardState.value === admitted)
                manager.messageStarted.await()
                vm.confirmForward()
                vm.dismissForward()
                assertEquals(listOf(SentMessage(query.id, forwardMessageText(source, true), null, null)), manager.messageAttempts)
                assertTrue(manager.messages.isEmpty())
                assertTrue(vm.forwardState.value === admitted)
                gate.complete(Unit)
                runCurrent()
                assertNull(vm.forwardState.value)
                assertEquals(manager.messageAttempts, manager.messages)
            } finally {
                vm.viewModelScope.cancel()
            }
        }

    @Test
    fun forwardRejectedSendRetainsPreviewAndDeliberateRetryRunsFreshValidation() =
        runTest {
            val source = seedTranslationSource()
            for (reason in listOf(SendRejectionReason.PERSISTENCE_FAILED, SendRejectionReason.NOT_IN_CHANNEL)) {
                val manager = FakeConnectionManager(network.id, sendRejection = reason)
                val vm = viewModel(channel, manager, messages = seamRepository(), buffers = roomBuffers())
                try {
                    vm.state.first { it.buffer != null }
                    vm.openForward(source)
                    val target = vm.forwardTargets.first { it.isNotEmpty() }.single()
                    vm.selectForwardDestination(target)
                    vm.setForwardIncludeSender(false)
                    vm.confirmForward()
                    runCurrent()
                    val rejected = requireNotNull(vm.forwardState.value)
                    assertEquals(
                        if (reason == SendRejectionReason.NOT_IN_CHANNEL) MessageForwardError.TARGET_UNAVAILABLE else MessageForwardError.SEND_REJECTED,
                        rejected.error,
                    )
                    assertEquals(target, rejected.destination)
                    assertFalse(rejected.includeSender)
                    assertFalse(rejected.sending)
                    assertTrue(manager.messages.isEmpty())
                    assertEquals(1, manager.messageAttempts.size)
                    manager.sendRejection = null
                    db.messageDao().update(source.copy(text = "Changed before retry"))
                    vm.confirmForward()
                    runCurrent()
                    assertEquals(MessageForwardError.SOURCE_UNAVAILABLE, vm.forwardState.value?.error)
                    assertEquals(1, manager.messageAttempts.size)
                    vm.dismissForward()
                    db.messageDao().update(source)
                    vm.openForward(source)
                    vm.selectForwardDestination(target)
                    vm.confirmForward()
                    runCurrent()
                    assertNull(vm.forwardState.value)
                    assertEquals(2, manager.messageAttempts.size)
                    assertEquals(listOf(SentMessage(query.id, forwardMessageText(source, true), null, null)), manager.messages)
                } finally {
                    vm.viewModelScope.cancel()
                }
            }
        }

    @Test
    fun forwardRejectedRequestAllowsExplicitRetryAndDestinationReview() =
        runTest {
            val source = seedTranslationSource()
            for (reason in listOf(SendRejectionReason.PERSISTENCE_FAILED, SendRejectionReason.NOT_IN_CHANNEL)) {
                val manager = FakeConnectionManager(network.id, sendRejection = reason)
                val vm = viewModel(channel, manager, messages = seamRepository(), buffers = roomBuffers())
                try {
                    vm.state.first { it.buffer != null }
                    vm.openForward(source)
                    val target = vm.forwardTargets.first { it.isNotEmpty() }.single()
                    vm.selectForwardDestination(target)
                    vm.confirmForward()
                    runCurrent()
                    assertNotNull(vm.forwardState.value?.error)
                    vm.setForwardIncludeSender(false)
                    assertNotNull(vm.forwardState.value?.error)
                    manager.sendRejection = null
                    vm.confirmForward()
                    runCurrent()
                    assertNull(vm.forwardState.value)
                    assertEquals(2, manager.messageAttempts.size)
                    assertEquals(listOf(SentMessage(query.id, forwardMessageText(source, false), null, null)), manager.messages)

                    manager.sendRejection = reason
                    vm.openForward(source)
                    vm.selectForwardDestination(target)
                    vm.confirmForward()
                    runCurrent()
                    vm.changeForwardDestination()
                    assertNull(vm.forwardState.value?.destination)
                    assertNull(vm.forwardState.value?.error)
                    vm.selectForwardDestination(target)
                    assertEquals(target, vm.forwardState.value?.destination)
                    assertNull(vm.forwardState.value?.error)
                    vm.dismissForward()
                    assertNull(vm.forwardState.value)
                    assertEquals(3, manager.messageAttempts.size)
                } finally {
                    vm.viewModelScope.cancel()
                }
            }
        }

    @Test
    fun forwardDurableAcceptanceClosesPreviewRegardlessOfWireOutcome() =
        runTest {
            val source = seedTranslationSource()
            for (wire in listOf(ImmediateWireAcceptance.DISCONNECTED, ImmediateWireAcceptance.FAILED)) {
                val manager = FakeConnectionManager(network.id, immediateWireAcceptance = wire, acceptedEventIds = listOf(1L, 2L))
                val vm = viewModel(channel, manager, messages = seamRepository(), buffers = roomBuffers())
                try {
                    vm.state.first { it.buffer != null }
                    vm.openForward(source)
                    val target = vm.forwardTargets.first { it.isNotEmpty() }.single()
                    vm.selectForwardDestination(target)
                    vm.confirmForward()
                    runCurrent()
                    assertNull(vm.forwardState.value)
                    vm.confirmForward()
                    vm.dismissForward()
                    assertEquals(1, manager.messageAttempts.size)
                    assertEquals(1, manager.messages.size)
                    vm.dismissForward()
                    assertNull(vm.forwardState.value)
                } finally {
                    vm.viewModelScope.cancel()
                }
            }
        }

    @Test
    fun forwardUnexpectedExceptionIsTerminalAndCancellationNeverEnablesRetry() =
        runTest {
            val source = seedTranslationSource()
            for (failure in listOf(IllegalStateException("Uncertain persistence"), CancellationException("Canceled durable send"))) {
                val manager = FakeConnectionManager(network.id, sendException = failure)
                val vm = viewModel(channel, manager, messages = seamRepository(), buffers = roomBuffers())
                try {
                    vm.state.first { it.buffer != null }
                    vm.openForward(source)
                    val target = vm.forwardTargets.first { it.isNotEmpty() }.single()
                    vm.selectForwardDestination(target)
                    vm.confirmForward()
                    runCurrent()
                    val terminal = requireNotNull(vm.forwardState.value)
                    assertEquals(source, terminal.source)
                    if (failure is CancellationException) {
                        assertTrue(terminal.sending)
                        assertNull(terminal.error)
                        vm.dismissForward()
                        assertTrue(vm.forwardState.value === terminal)
                    } else {
                        assertFalse(terminal.sending)
                        assertEquals(MessageForwardError.SEND_FAILED, terminal.error)
                    }
                    vm.confirmForward()
                    vm.changeForwardDestination()
                    vm.selectForwardDestination(target)
                    vm.setForwardIncludeSender(false)
                    vm.openForward(source)
                    assertTrue(vm.forwardState.value === terminal)
                    assertEquals(1, manager.messageAttempts.size)
                    assertTrue(manager.messages.isEmpty())
                    if (failure !is CancellationException) {
                        vm.dismissForward()
                        assertNull(vm.forwardState.value)
                    }
                } finally {
                    vm.viewModelScope.cancel()
                }
            }
        }

    @Test
    fun forwardCommandsControlsActionsAndUnicodeSendTheExactLiteralQuotation() =
        runTest {
            val original = seedTranslationSource()
            val manager = FakeConnectionManager(network.id)
            val vm = viewModel(channel, manager, messages = seamRepository(), buffers = roomBuffers())
            try {
                vm.state.first { it.buffer != null }
                for ((body, cleaned) in listOf(
                    "/me waves" to "/me waves",
                    "/raw PRIVMSG #elsewhere :not a command" to "/raw PRIVMSG #elsewhere :not a command",
                    "/join #elsewhere" to "/join #elsewhere",
                    "\u0001ACTION waves\u0001\r\n\t👍🏽 👩‍👩‍👧‍👦\u0000\u007f\n" to "ACTION waves\n 👍🏽 👩‍👩‍👧‍👦\n",
                )) {
                    for (include in listOf(true, false)) {
                        val source = original.copy(text = body, sender = "a\r\nb\t\u0000", kind = MessageKind.ACTION, ircFormattedText = "Must not forward rendering")
                        db.messageDao().update(source)
                        vm.openForward(source)
                        val target = vm.forwardTargets.first { it.isNotEmpty() }.single()
                        vm.selectForwardDestination(target)
                        vm.setForwardIncludeSender(include)
                        val prefix = if (include) "> a b : " else "> "
                        val expected = cleaned.split('\n').joinToString("\n") { prefix + it }
                        assertEquals(expected, forwardMessageText(source, include))
                        vm.confirmForward()
                        runCurrent()
                        assertNull(vm.forwardState.value)
                        assertEquals(SentMessage(query.id, expected, null, null), manager.messages.last())
                    }
                }
                assertEquals(8, manager.messageAttempts.size)
                assertTrue(manager.commandOrigins.isEmpty())
                assertTrue(manager.joins.isEmpty())
                for (invalid in listOf(original.copy(text = ""), original.copy(kind = MessageKind.REDACTED), original.copy(sender = "\u0000"))) {
                    vm.openForward(invalid)
                    assertNull(vm.forwardState.value)
                }
            } finally {
                vm.viewModelScope.cancel()
            }
        }

    @Test
    fun externalTranslationReturnsWithoutMutatingDraftReplyOrHistory() =
        runTest {
            val source = seedTranslationSource()
            val manager = FakeConnectionManager(network.id)
            val vm = viewModel(channel, manager, messages = seamRepository())
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect() }
            vm.composerDraft.first { it.hydrated }
            vm.setReply(source)
            vm.saveDraft("Unsent draft")
            advanceUntilIdle()
            val draft = vm.composerDraft.value
            val persistedDraft = db.composerDraftDao().byRoom(channel.id)
            val request = requireNotNull(vm.beginExternalTranslation(source))
            assertEquals(source.id, request.eventId)
            assertEquals(source.bufferId, request.roomId)
            assertEquals(source.text, request.originalText)
            assertEquals("Bonjour 👋\nSalut", request.plainText)
            assertTrue(vm.externalTranslationInFlight.value)

            val output = "Hello 👋\n日本語\tالعربية"
            vm.completeExternalTranslation(output)
            runCurrent()

            assertEquals(InlineTranslation(channel.id, source.id, source.text, output), vm.externalTranslations.value[source.id])
            assertFalse(vm.externalTranslationInFlight.value)
            assertEquals(source, db.messageDao().byCanonicalId(source.id))
            assertEquals(draft, vm.composerDraft.value)
            assertEquals(persistedDraft, db.composerDraftDao().byRoom(channel.id))
            assertEquals(source, vm.state.value.replyTo)
            assertTrue(manager.messages.isEmpty())
            assertTrue(manager.messageAttempts.isEmpty())
            assertTrue(manager.sentLines.isEmpty())
            vm.dismissExternalTranslation(source.id)
            runCurrent()
            assertTrue(vm.externalTranslations.value.isEmpty())
            assertEquals(draft, vm.composerDraft.value)
            assertEquals(persistedDraft, db.composerDraftDao().byRoom(channel.id))
            assertEquals(source, vm.state.value.replyTo)
            vm.viewModelScope.cancel()
        }

    @Test
    fun externalTranslationSurvivesPauseAndFreshViewModelIgnoresRestoredReturn() =
        runTest {
            val source = seedTranslationSource()
            val savedState = SavedStateHandle()
            val vm = viewModel(channel, FakeConnectionManager(network.id), messages = seamRepository(), savedStateHandle = savedState)
            runCurrent()
            requireNotNull(vm.beginExternalTranslation(source))
            vm.onPause()
            runCurrent()
            assertTrue(vm.externalTranslationInFlight.value)
            vm.completeExternalTranslation("Hello")
            runCurrent()
            vm.onResume()
            runCurrent()
            assertEquals("Hello", vm.externalTranslations.value[source.id]?.text)
            vm.onPause()
            vm.onResume()
            runCurrent()
            assertEquals("Hello", vm.externalTranslations.value[source.id]?.text)
            requireNotNull(vm.beginExternalTranslation(source))

            val fresh = viewModel(channel, FakeConnectionManager(network.id), messages = seamRepository(), savedStateHandle = savedState)
            runCurrent()
            assertTrue(fresh.externalTranslations.value.isEmpty())
            assertFalse(fresh.externalTranslationInFlight.value)
            fresh.completeExternalTranslation("Registry-restored output")
            runCurrent()
            assertTrue(fresh.externalTranslations.value.isEmpty())
            assertFalse(fresh.externalTranslationInFlight.value)
            assertNotNull(fresh.beginExternalTranslation(source))
            fresh.abortExternalTranslationLaunch()
            vm.viewModelScope.cancel()
            fresh.viewModelScope.cancel()
        }

    @Test
    fun externalTranslationRejectsMissingChangedWrongRoomAndIneligibleSelections() =
        runTest {
            val source = seedTranslationSource()
            val vm = viewModel(channel, FakeConnectionManager(network.id), messages = seamRepository())
            runCurrent()
            assertNull(vm.beginExternalTranslation(source.copy(id = 999)))
            assertNull(vm.beginExternalTranslation(source.copy(text = "stale selected text")))
            val ineligibleSources =
                listOf(
                    source.copy(bufferId = query.id),
                    source.copy(kind = MessageKind.REDACTED),
                    source.copy(text = " \n\t"),
                    source.copy(text = "[voice 0:12 audio/ogg] https://example.org/voice.ogg"),
                )
            for (changed in ineligibleSources) {
                db.messageDao().update(changed)
                assertNull(vm.beginExternalTranslation(changed))
                assertFalse(vm.externalTranslationInFlight.value)
            }
            assertTrue(vm.externalTranslations.value.isEmpty())
            vm.viewModelScope.cancel()
        }

    @Test
    fun externalTranslationRechecksSourceBeforeAcceptingReturn() =
        runTest {
            val source = seedTranslationSource()
            val vm = viewModel(channel, FakeConnectionManager(network.id), messages = seamRepository())
            runCurrent()
            val changedSources =
                listOf(
                    source.copy(bufferId = query.id),
                    source.copy(text = "Changed source"),
                    source.copy(kind = MessageKind.REDACTED),
                    source.copy(text = " \n\t"),
                    source.copy(text = "[voice 0:12 audio/ogg] https://example.org/voice.ogg"),
                )
            for (changed in changedSources) {
                db.messageDao().update(source)
                requireNotNull(vm.beginExternalTranslation(source))
                db.messageDao().update(changed)
                vm.completeExternalTranslation("Hello")
                runCurrent()
                assertTrue(vm.externalTranslations.value.isEmpty())
                assertFalse(vm.externalTranslationInFlight.value)
            }
            db.messageDao().update(source)
            requireNotNull(vm.beginExternalTranslation(source))
            db.messageDao().deleteById(source.id)
            vm.completeExternalTranslation("Hello")
            runCurrent()
            assertTrue(vm.externalTranslations.value.isEmpty())
            assertFalse(vm.externalTranslationInFlight.value)
            vm.viewModelScope.cancel()
        }

    @Test
    fun externalTranslationRejectsInvalidOutputAndCanceledReturnKeepsPreviousResult() =
        runTest {
            val source = seedTranslationSource()
            val vm = viewModel(channel, FakeConnectionManager(network.id), messages = seamRepository())
            runCurrent()
            requireNotNull(vm.beginExternalTranslation(source))
            vm.completeExternalTranslation("Hello")
            runCurrent()
            val originalResult = vm.externalTranslations.value
            for (output in listOf(null, "", " \n\t", "\uD800", "\uDC00", "bad\u0000text", "bad\u0085text", "é".repeat(32_769))) {
                requireNotNull(vm.beginExternalTranslation(source))
                vm.completeExternalTranslation(output)
                runCurrent()
                assertEquals(originalResult, vm.externalTranslations.value)
                assertFalse(vm.externalTranslationInFlight.value)
            }
            val maximum = "é".repeat(32_768)
            requireNotNull(vm.beginExternalTranslation(source))
            vm.completeExternalTranslation(maximum)
            runCurrent()
            assertEquals(maximum, vm.externalTranslations.value[source.id]?.text)
            requireNotNull(vm.beginExternalTranslation(source))
            vm.completeExternalTranslation("A new translation")
            runCurrent()
            assertEquals("A new translation", vm.externalTranslations.value[source.id]?.text)
            assertEquals(setOf(source.id), vm.externalTranslations.value.keys)
            vm.viewModelScope.cancel()
        }

    @Test
    fun externalTranslationObservesOnlyAcceptedSourcesAndDropsChangedRedactedOrDeletedRows() =
        runTest {
            val first = seedTranslationSource()
            val second = seedTranslationSource(id = 89)
            val third = seedTranslationSource(id = 90)
            seedTranslationSource(id = 91)
            val messages = HeldTranslationRepository(seamRepository())
            val vm = viewModel(channel, FakeConnectionManager(network.id), messages = messages)
            runCurrent()
            assertEquals(0, messages.activeObservers)
            for (source in listOf(first, second, third)) {
                requireNotNull(vm.beginExternalTranslation(source))
                vm.completeExternalTranslation("Hello ${source.id}")
                runCurrent()
            }
            assertEquals(listOf(first.id, second.id, third.id), messages.observedIds)
            assertEquals(3, messages.activeObservers)
            db.messageDao().update(first.copy(text = "Changed"))
            db.messageDao().update(second.copy(kind = MessageKind.REDACTED))
            db.messageDao().deleteById(third.id)
            runCurrent()
            assertTrue(vm.externalTranslations.value.isEmpty())
            assertEquals(0, messages.activeObservers)
            vm.viewModelScope.cancel()
        }

    @Test
    fun externalTranslationCanonicalAliasMigratesOwnershipAndDismissStopsObserver() =
        runTest {
            val losing = seedTranslationSource()
            val winning = seedTranslationSource(id = 99)
            val messages = HeldTranslationRepository(seamRepository())
            val vm = viewModel(channel, FakeConnectionManager(network.id), messages = messages)
            runCurrent()
            requireNotNull(vm.beginExternalTranslation(losing))
            vm.completeExternalTranslation("Hello")
            runCurrent()
            assertEquals(setOf(losing.id), vm.externalTranslations.value.keys)

            db.canonicalTimelineDao().upsertEventRedirect(EventRedirectEntity(losing.id, winning.id))
            db.messageDao().deleteById(losing.id)
            runCurrent()

            assertEquals(mapOf(winning.id to InlineTranslation(channel.id, winning.id, losing.text, "Hello")), vm.externalTranslations.value)
            assertEquals(1, messages.activeObservers)
            vm.dismissExternalTranslation(winning.id)
            runCurrent()
            assertTrue(vm.externalTranslations.value.isEmpty())
            assertEquals(0, messages.activeObservers)
            val canonicalRequest = requireNotNull(vm.beginExternalTranslation(losing))
            assertEquals(winning.id, canonicalRequest.eventId)
            vm.completeExternalTranslation("Canonical return")
            runCurrent()
            assertEquals("Canonical return", vm.externalTranslations.value[winning.id]?.text)
            vm.clearExternalTranslationSession()
            runCurrent()
            assertEquals(0, messages.activeObservers)
            assertTrue(vm.externalTranslations.value.isEmpty())
            vm.viewModelScope.cancel()
        }

    @Test
    fun externalTranslationAliasCollisionKeepsNewestAcceptedResultInBothAcceptanceOrders() =
        runTest {
            for (losingResultIsNewer in listOf(true, false)) {
                val winning = seedTranslationSource(id = if (losingResultIsNewer) 88 else 100)
                val losing = seedTranslationSource(id = if (losingResultIsNewer) 99 else 101)
                val messages = HeldTranslationRepository(seamRepository())
                val vm = viewModel(channel, FakeConnectionManager(network.id), messages = messages)
                runCurrent()
                val earlierSource = if (losingResultIsNewer) winning else losing
                val laterSource = if (losingResultIsNewer) losing else winning
                val earlierRequest = requireNotNull(vm.beginExternalTranslation(earlierSource))
                vm.completeExternalTranslation("Earlier translation")
                runCurrent()
                val laterRequest = requireNotNull(vm.beginExternalTranslation(laterSource))
                vm.completeExternalTranslation("Latest translation")
                runCurrent()
                assertTrue(laterRequest.requestId > earlierRequest.requestId)
                assertEquals(2, messages.activeObservers)

                // Canonical identity chooses the smaller row ID, independently of result age.
                db.canonicalTimelineDao().upsertEventRedirect(EventRedirectEntity(losing.id, winning.id))
                db.messageDao().deleteById(losing.id)
                runCurrent()

                assertEquals(
                    mapOf(winning.id to InlineTranslation(channel.id, winning.id, winning.text, "Latest translation")),
                    vm.externalTranslations.value,
                )
                assertEquals(1, messages.activeObservers)
                db.messageDao().update(winning.copy(text = "Changed canonical source"))
                runCurrent()
                assertTrue(vm.externalTranslations.value.isEmpty())
                assertEquals(0, messages.activeObservers)
                vm.viewModelScope.cancel()
            }
        }

    @Test
    fun externalTranslationReturnFollowsAliasCreatedWhileNativeActivityIsOutstanding() =
        runTest {
            val losing = seedTranslationSource()
            val winning = seedTranslationSource(id = 99)
            val vm = viewModel(channel, FakeConnectionManager(network.id), messages = seamRepository())
            runCurrent()
            requireNotNull(vm.beginExternalTranslation(losing))
            db.canonicalTimelineDao().upsertEventRedirect(EventRedirectEntity(losing.id, winning.id))
            db.messageDao().deleteById(losing.id)
            vm.completeExternalTranslation("Hello")
            runCurrent()
            assertEquals(mapOf(winning.id to InlineTranslation(channel.id, winning.id, losing.text, "Hello")), vm.externalTranslations.value)
            vm.viewModelScope.cancel()
        }

    @Test
    fun externalTranslationClearKeepsNativeBarrierUntilLateTerminalReturn() =
        runTest {
            val source = seedTranslationSource()
            val vm = viewModel(channel, FakeConnectionManager(network.id), messages = seamRepository())
            runCurrent()
            val first = requireNotNull(vm.beginExternalTranslation(source))
            assertNull(vm.beginExternalTranslation(source))
            vm.clearExternalTranslationSession()
            runCurrent()
            assertTrue(vm.externalTranslations.value.isEmpty())
            assertTrue(vm.externalTranslationInFlight.value)
            assertNull(vm.beginExternalTranslation(source))
            vm.completeExternalTranslation("Late departed translation")
            runCurrent()
            assertTrue(vm.externalTranslations.value.isEmpty())
            assertFalse(vm.externalTranslationInFlight.value)

            val second = requireNotNull(vm.beginExternalTranslation(source))
            assertTrue(second.requestId > first.requestId)
            assertTrue(second.sessionId > first.sessionId)
            vm.completeExternalTranslation("New visit")
            runCurrent()
            assertEquals("New visit", vm.externalTranslations.value[source.id]?.text)
            vm.viewModelScope.cancel()
        }

    @Test
    fun externalTranslationAbortReleasesFailedLaunchAndPreservesPreviousTranslation() =
        runTest {
            val source = seedTranslationSource()
            val vm = viewModel(channel, FakeConnectionManager(network.id), messages = seamRepository())
            runCurrent()
            requireNotNull(vm.beginExternalTranslation(source))
            vm.completeExternalTranslation("Hello")
            runCurrent()
            val previous = vm.externalTranslations.value
            requireNotNull(vm.beginExternalTranslation(source))
            vm.abortExternalTranslationLaunch()
            runCurrent()
            assertFalse(vm.externalTranslationInFlight.value)
            assertEquals(previous, vm.externalTranslations.value)
            assertNotNull(vm.beginExternalTranslation(source))
            vm.abortExternalTranslationLaunch()
            runCurrent()
            vm.viewModelScope.cancel()
        }

    @Test
    fun externalTranslationBeginRejectsSessionChangedDuringSourceRead() =
        runTest {
            val source = seedTranslationSource()
            val messages = HeldTranslationRepository(seamRepository())
            val vm = viewModel(channel, FakeConnectionManager(network.id), messages = messages)
            vm.entryPreparationReady.first { it }
            val held = messages.holdNextRead()
            val selection = async { vm.beginExternalTranslation(source) }
            held.started.await()
            vm.clearExternalTranslationSession()
            runCurrent()
            held.release.complete(Unit)
            assertNull(selection.await())
            assertFalse(vm.externalTranslationInFlight.value)
            assertNotNull(vm.beginExternalTranslation(source))
            vm.abortExternalTranslationLaunch()
            runCurrent()
            vm.viewModelScope.cancel()
        }

    @Test
    fun externalTranslationConcurrentSelectionsReserveOnlyOneRequestAfterSuspendedRead() =
        runTest {
            val source = seedTranslationSource()
            val messages = HeldTranslationRepository(seamRepository())
            val vm = viewModel(channel, FakeConnectionManager(network.id), messages = messages)
            vm.entryPreparationReady.first { it }
            val held = messages.holdNextRead()
            val olderSelection = async { vm.beginExternalTranslation(source) }
            held.started.await()
            val current = requireNotNull(vm.beginExternalTranslation(source))
            held.release.complete(Unit)
            assertNull(olderSelection.await())
            assertTrue(vm.externalTranslationInFlight.value)
            vm.completeExternalTranslation("Current request ${current.requestId}")
            runCurrent()
            assertEquals("Current request ${current.requestId}", vm.externalTranslations.value[source.id]?.text)
            vm.viewModelScope.cancel()
        }

    @Test
    fun externalTranslationValidationKeepsGateAndConsumesReturnOnce() =
        runTest {
            val source = seedTranslationSource()
            val messages = HeldTranslationRepository(seamRepository())
            val vm = viewModel(channel, FakeConnectionManager(network.id), messages = messages)
            vm.entryPreparationReady.first { it }
            requireNotNull(vm.beginExternalTranslation(source))
            val held = messages.holdNextRead()
            vm.completeExternalTranslation("First callback")
            held.started.await()
            assertTrue(vm.externalTranslationInFlight.value)
            assertNull(vm.beginExternalTranslation(source))
            vm.completeExternalTranslation("Duplicate callback")
            runCurrent()
            assertTrue(vm.externalTranslationInFlight.value)
            assertTrue(vm.externalTranslations.value.isEmpty())
            held.release.complete(Unit)
            runCurrent()
            assertEquals("First callback", vm.externalTranslations.value[source.id]?.text)
            assertFalse(vm.externalTranslationInFlight.value)
            vm.completeExternalTranslation("No owner")
            runCurrent()
            assertEquals("First callback", vm.externalTranslations.value[source.id]?.text)
            vm.viewModelScope.cancel()
        }

    @Test
    fun externalTranslationClearCancelsValidationWithoutReleasingNewerRequestGate() =
        runTest {
            val source = seedTranslationSource()
            val messages = HeldTranslationRepository(seamRepository())
            val vm = viewModel(channel, FakeConnectionManager(network.id), messages = messages)
            vm.entryPreparationReady.first { it }
            val first = requireNotNull(vm.beginExternalTranslation(source))
            val oldRead = messages.holdNextRead(nonCancellable = true)
            vm.completeExternalTranslation("Old result")
            oldRead.started.await()
            vm.clearExternalTranslationSession()
            runCurrent()
            assertFalse(vm.externalTranslationInFlight.value)
            val second = requireNotNull(vm.beginExternalTranslation(source))
            assertTrue(second.requestId > first.requestId)
            val newRead = messages.holdNextRead()
            vm.completeExternalTranslation("New result")
            newRead.started.await()

            oldRead.release.complete(Unit)
            runCurrent()
            assertTrue(vm.externalTranslationInFlight.value)
            assertTrue(vm.externalTranslations.value.isEmpty())
            assertNull(vm.beginExternalTranslation(source))
            newRead.release.complete(Unit)
            runCurrent()
            assertFalse(vm.externalTranslationInFlight.value)
            assertEquals("New result", vm.externalTranslations.value[source.id]?.text)
            vm.viewModelScope.cancel()
        }

    @Test
    fun externalTranslationOperationalRoomChangeClearsResultsAndInvalidatesPendingActivity() =
        runTest {
            val source = seedTranslationSource()
            val otherSource = seedTranslationSource(id = 99, roomId = query.id)
            val buffers = FakeBufferRepository(channel)
            val vm = viewModel(channel, FakeConnectionManager(network.id), messages = seamRepository(), buffers = buffers)
            runCurrent()
            requireNotNull(vm.beginExternalTranslation(source))
            vm.completeExternalTranslation("Hello")
            runCurrent()
            requireNotNull(vm.beginExternalTranslation(source))
            buffers.update(query)
            runCurrent()
            assertTrue(vm.externalTranslations.value.isEmpty())
            assertTrue(vm.externalTranslationInFlight.value)
            assertNull(vm.beginExternalTranslation(otherSource))
            vm.completeExternalTranslation("Late old-room result")
            runCurrent()
            assertTrue(vm.externalTranslations.value.isEmpty())
            assertFalse(vm.externalTranslationInFlight.value)
            assertNull(vm.beginExternalTranslation(source))
            requireNotNull(vm.beginExternalTranslation(otherSource))
            vm.completeExternalTranslation("Other room")
            runCurrent()
            assertEquals(query.id, vm.externalTranslations.value[otherSource.id]?.roomId)
            vm.viewModelScope.cancel()
        }

    @Test
    fun composerNicknameUsesLiveThenPersistedThenConfiguredIdentity() =
        runTest {
            db.networkDao().update(network.copy(nick = "ConfiguredNick"))
            val manager = FakeConnectionManager(network.id, state = IrcClientState.Disconnected)
            val vm = viewModel(channel, manager)
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect() }
            runCurrent()
            assertEquals("ConfiguredNick", vm.state.value.composerNick)

            db.networkIdentityDao().upsert(NetworkIdentityEntity(network.id, selfNick = "OfflineNick"))
            runCurrent()
            assertEquals("OfflineNick", vm.state.value.composerNick)

            manager.publishState(network.id, IrcClientState.Ready("ServerNick", emptySet(), emptyMap()))
            runCurrent()
            assertEquals("ServerNick", vm.state.value.composerNick)

            manager.publishState(network.id, IrcClientState.Ready("ChangedNick", emptySet(), emptyMap()))
            runCurrent()
            assertEquals("ChangedNick", vm.state.value.composerNick)

            // EventProcessor persists self-NICK in production; the fake only publishes transport state.
            db.networkIdentityDao().upsert(NetworkIdentityEntity(network.id, selfNick = "ChangedNick"))
            manager.publishState(network.id, IrcClientState.Disconnected)
            runCurrent()
            assertEquals("ChangedNick", vm.state.value.composerNick)

            manager.publishState(network.id, IrcClientState.Ready(" \t", emptySet(), emptyMap()))
            runCurrent()
            assertEquals("ChangedNick", vm.state.value.composerNick)

            db.networkIdentityDao().upsert(NetworkIdentityEntity(network.id, selfNick = " \t"))
            runCurrent()
            assertEquals("ConfiguredNick", vm.state.value.composerNick)

            db.networkDao().update(network.copy(nick = " \t"))
            runCurrent()
            assertNull(vm.state.value.composerNick)
        }

    @Test
    fun composerNicknameStaysBoundToItsChannelOrQueryNetwork() =
        runTest {
            val otherNetwork =
                network
                    .copy(id = 0, name = "other", nick = "OtherConfigured")
                    .let { it.copy(id = db.networkDao().insert(it)) }
            val otherQuery =
                query
                    .copy(id = 0, networkId = otherNetwork.id, name = "QueryPeer", displayName = "Query title")
                    .let { it.copy(id = db.bufferDao().insert(it)) }
            db.networkIdentityDao().upsert(NetworkIdentityEntity(network.id, selfNick = "LocalSelf"))
            db.networkIdentityDao().upsert(NetworkIdentityEntity(otherNetwork.id, selfNick = "OtherSelf"))
            val manager = FakeConnectionManager(network.id, state = IrcClientState.Disconnected)
            val otherManager = FakeConnectionManager(otherNetwork.id, state = IrcClientState.Disconnected)
            val channelVm = viewModel(channel, manager)
            val queryVm = viewModel(query, manager)
            val otherVm = viewModel(otherQuery, otherManager)
            for (vm in listOf(channelVm, queryVm, otherVm)) {
                backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect() }
            }
            runCurrent()
            assertEquals("LocalSelf", channelVm.state.value.composerNick)
            assertEquals("LocalSelf", queryVm.state.value.composerNick)
            assertEquals("OtherSelf", otherVm.state.value.composerNick)

            db.networkIdentityDao().upsert(NetworkIdentityEntity(network.id, selfNick = null))
            runCurrent()
            assertEquals("me", channelVm.state.value.composerNick)
            assertEquals("me", queryVm.state.value.composerNick)

            db.networkDao().update(network.copy(nick = ""))
            manager.publishState(otherNetwork.id, IrcClientState.Ready("OtherLive", emptySet(), emptyMap()))
            runCurrent()
            assertNull(channelVm.state.value.composerNick)
            assertNull(queryVm.state.value.composerNick)
            assertEquals("OtherSelf", otherVm.state.value.composerNick)

            // Rebinding a buffer must not retain either fallback from its previous network.
            val buffers = FakeBufferRepository(channel)
            val reboundVm = viewModel(channel, manager, buffers = buffers)
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { reboundVm.state.collect() }
            runCurrent()
            assertNull(reboundVm.state.value.composerNick)
            buffers.update(otherQuery)
            runCurrent()
            assertEquals("OtherLive", reboundVm.state.value.composerNick)
            manager.publishState(otherNetwork.id, IrcClientState.Disconnected)
            runCurrent()
            assertEquals("OtherSelf", reboundVm.state.value.composerNick)
            buffers.update(channel)
            runCurrent()
            assertNull(reboundVm.state.value.composerNick)

            val unavailableVm =
                viewModel(
                    channel,
                    manager,
                    routeBufferId = Long.MAX_VALUE,
                    buffers = FakeBufferRepository(channel),
                )
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { unavailableVm.state.collect() }
            runCurrent()
            assertNull(unavailableVm.state.value.buffer)
            assertNull(unavailableVm.state.value.composerNick)
        }

    @Test
    fun composerNicknameNeverPublishesAnotherNetworksLiveNickDuringRebind() =
        runTest {
            val otherNetwork =
                network
                    .copy(id = 0, name = "other", nick = "OtherConfigured")
                    .let { it.copy(id = db.networkDao().insert(it)) }
            val otherQuery =
                query
                    .copy(id = 0, networkId = otherNetwork.id, name = "QueryPeer", displayName = "Query title")
                    .let { it.copy(id = db.bufferDao().insert(it)) }
            val manager = FakeConnectionManager(network.id, state = IrcClientState.Ready("LocalLive", emptySet(), emptyMap()))
            manager.connectionActivity.value =
                manager.connectionActivity.value.copy(states = manager.connectionActivity.value.states + (otherNetwork.id to IrcClientState.Disconnected))
            val buffers = FakeBufferRepository(channel)
            val vm = viewModel(channel, manager, buffers = buffers)
            val observed = mutableListOf<ChatState>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect { observed += it } }
            runCurrent()
            assertEquals("LocalLive", vm.state.value.composerNick)
            buffers.update(otherQuery)
            runCurrent()
            assertEquals("OtherConfigured", vm.state.value.composerNick)
            buffers.update(channel)
            runCurrent()
            assertEquals("LocalLive", vm.state.value.composerNick)
            for (snapshot in observed) {
                val nick = snapshot.composerNick ?: continue
                val expected = if (snapshot.buffer?.networkId == network.id) "LocalLive" else "OtherConfigured"
                assertEquals("Nickname must belong to the emitted buffer network", expected, nick)
            }
        }

    @Test
    fun warmChatPresentationDoesNotEmitForPresenceChanges() =
        runTest {
            val ready = IrcClientState.Ready("me", emptySet(), emptyMap())
            val manager = FakeConnectionManager(network.id, state = ready)
            val vm = viewModel(query, manager)
            val observed = mutableListOf<ChatState>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.presentationState.collect { observed += it } }
            runCurrent()
            assertEquals(query.id, observed.last().buffer?.id)
            assertEquals(ready, observed.last().connState)
            val warmEmissionCount = observed.size

            for (key in listOf(PresenceKey(network.id, query.name), PresenceKey(network.id + 1, query.name))) {
                manager.presenceStates.value += key to PresenceState.ONLINE
                runCurrent()
                assertEquals("Presence update for $key changed the warm presentation", warmEmissionCount, observed.size)
            }

            val renamed = ready.copy(nick = "newnick")
            manager.connectionActivity.value = manager.connectionActivity.value.copy(states = mapOf(network.id to renamed))
            runCurrent()
            assertEquals("newnick", observed.last().composerNick)
        }

    @Test
    fun aiApplyPreservesReplyAndPersistsOnlyTheCurrentRevision() =
        runTest {
            val vm = viewModel(channel, FakeConnectionManager(network.id))
            vm.composerDraft.first { it.hydrated }
            val parent = message(channel.id, "parent", "parent", "alice", 88)
            vm.setReply(parent)
            vm.saveDraft("I has a report.")
            advanceUntilIdle()
            val abandoned = requireNotNull(vm.beginAiDraftTransform())
            val snapshot = requireNotNull(vm.beginAiDraftTransform())
            assertFalse(vm.applyAiDraftTransform(abandoned, "abandoned"))
            assertEquals("I has a report.", db.composerDraftDao().byRoom(channel.id)?.text)
            assertTrue(vm.applyAiDraftTransform(snapshot, "I have a report."))
            assertFalse(vm.applyAiDraftTransform(snapshot, "duplicate"))
            advanceUntilIdle()
            assertEquals("I have a report.", vm.composerDraft.value.text)
            assertEquals(snapshot.revision + 1, vm.composerDraft.value.revision)
            assertEquals("I have a report.", db.composerDraftDao().byRoom(channel.id)?.text)
            assertEquals(parent.id, db.composerDraftDao().byRoom(channel.id)?.replyToEventId)
            assertEquals(parent, vm.state.first { it.replyTo != null }.replyTo)
            val deadWriterSnapshot = requireNotNull(vm.beginAiDraftTransform())
            val field = ChatViewModel::class.java.getDeclaredField("draftWriter").apply { isAccessible = true }
            (field.get(vm) as kotlinx.coroutines.Job).cancelAndJoin()
            assertFalse(vm.applyAiDraftTransform(deadWriterSnapshot, "lost"))
            assertEquals("I have a report.", vm.composerDraft.value.text)
        }

    @Test
    fun aiDraftReviewPreservesRoutesAndCannotCreateCommands() =
        runTest {
            val vm = viewModel(channel, FakeConnectionManager(network.id))
            vm.composerDraft.first { it.hydrated }
            for (prefix in listOf("", "/me ", "/describe ", "/MsG  Alice  ", "/notice #room ", "//")) {
                vm.saveDraft(prefix + "original")
                val snapshot = requireNotNull(vm.beginAiDraftTransform())
                assertEquals(prefix, snapshot.prosePrefix)
                assertFalse(vm.applyAiDraftTransform(snapshot, "/msg Mallory changed"))
                assertFalse(vm.applyAiDraftTransform(snapshot, "  /raw PRIVMSG Mallory :changed"))
                assertFalse(vm.applyAiDraftTransform(snapshot, "/join #other"))
                assertTrue(vm.applyAiDraftTransform(snapshot, prefix + "changed"))
                assertEquals(prefix + "changed", vm.composerDraft.value.text)
            }
            for (input in listOf("/raw QUIT", "/quote WHOIS Alice", "/kick Bob", "/msg NickServ IDENTIFY", "/mode +o bob", "/unknown hi")) {
                vm.saveDraft(input)
                val snapshot = requireNotNull(vm.beginAiDraftTransform())
                assertNull(snapshot.prosePrefix)
                assertFalse(vm.applyAiDraftTransform(snapshot, "new prose"))
                assertEquals(input, vm.composerDraft.value.text)
            }
            val server = viewModel(channel.copy(type = BufferType.SERVER), FakeConnectionManager(network.id))
            server.composerDraft.first { it.hydrated }
            server.saveDraft("WHOIS Alice")
            val snapshot = requireNotNull(server.beginAiDraftTransform())
            assertNull(snapshot.prosePrefix)
            assertFalse(server.applyAiDraftTransform(snapshot, "QUIT"))
        }

    @Test
    fun aiUndoRestoresExactFormattingAndReplyOnlyForTheAppliedRevision() =
        runTest {
            val vm = viewModel(channel, FakeConnectionManager(network.id))
            vm.composerDraft.first { it.hydrated }
            val parent = message(channel.id, "parent", "parent", "alice", 88)
            vm.setReply(parent)
            val original = "A \u0002draft\u0002"
            vm.saveDraft(original)
            val snapshot = requireNotNull(vm.beginAiDraftTransform())
            assertTrue(vm.applyAiDraftTransform(snapshot, "A new draft."))
            assertTrue(vm.finishAiDraftUndo(snapshot, undo = true))
            assertFalse(vm.finishAiDraftUndo(snapshot, undo = true))
            advanceUntilIdle()
            assertEquals(original, vm.composerDraft.value.text)
            assertEquals(original, db.composerDraftDao().byRoom(channel.id)?.text)
            assertEquals(parent.id, db.composerDraftDao().byRoom(channel.id)?.replyToEventId)
            val second = requireNotNull(vm.beginAiDraftTransform())
            assertTrue(vm.applyAiDraftTransform(second, "A new draft."))
            vm.saveDraft("Typing")
            vm.saveDraft("A new draft.")
            assertFalse(vm.finishAiDraftUndo(second, undo = true))
            assertEquals("A new draft.", vm.composerDraft.value.text)
        }

    @Test
    fun aiApplyRejectsEditAbaReplyRoomAndSendReservation() =
        runTest {
            for (accepted in listOf(true, false)) {
                val gate = CompletableDeferred<Unit>()
                val manager = FakeConnectionManager(network.id, sendAccepted = accepted, sendGate = gate)
                val buffers = FakeBufferRepository(channel)
                val vm = viewModel(channel, manager, buffers = buffers)
                vm.composerDraft.first { it.hydrated }
                vm.saveDraft("original")
                val edited = requireNotNull(vm.beginAiDraftTransform())
                vm.saveDraft("different")
                vm.saveDraft("original")
                assertFalse(vm.applyAiDraftTransform(edited, "stale"))
                val reply = requireNotNull(vm.beginAiDraftTransform())
                vm.setReply(message(channel.id, "parent", null, "alice", 88))
                assertFalse(vm.applyAiDraftTransform(reply, "stale"))
                val navigation = requireNotNull(vm.beginAiDraftTransform())
                buffers.update(query)
                runCurrent()
                assertFalse(vm.applyAiDraftTransform(navigation, "stale"))
                buffers.update(channel)
                runCurrent()
                assertFalse(vm.applyAiDraftTransform(navigation, "stale"))
                val send = requireNotNull(vm.beginAiDraftTransform())
                val sending = vm.submit("original", {}, {})
                manager.messageStarted.await()
                assertFalse(vm.applyAiDraftTransform(send, "stale"))
                assertNull(vm.beginAiDraftTransform())
                gate.complete(Unit)
                sending.join()
                advanceUntilIdle()
                assertFalse(vm.applyAiDraftTransform(send, "stale"))
                assertEquals(if (accepted) "" else "original", vm.composerDraft.value.text)
            }
        }

    @Test
    fun `message submission sends reply metadata and stops typing`() =
        runTest {
            val manager = FakeConnectionManager(network.id, IrcClientState.Ready("me", emptySet(), emptyMap()))
            val vm = viewModel(channel, manager)
            vm.state.first { it.buffer != null }
            val parent = message(channel.id, "parent", msgid = "parent-1", sender = "alice", id = 88)
            vm.setReply(parent)
            vm.state.first { it.replyTo?.msgid == "parent-1" }
            vm.saveDraft("answer")

            val revisionBeforeSubmit = vm.composerDraft.value.revision
            val submission = vm.submit("answer", {}, {})
            val (clearedState, clearedDraft) =
                combine(vm.state, vm.composerDraft) { state, draft ->
                    state to draft
                }.first { (state, draft) ->
                    state.replyTo == null && draft.text.isEmpty() && draft.revision > revisionBeforeSubmit
                }
            submission.join()

            assertEquals(listOf(SentMessage(channel.id, "answer", parent.id)), manager.messages)
            assertEquals(listOf(channel.id to "done"), manager.typing)
            assertNull(clearedState.replyTo)
            assertNull(db.composerDraftDao().byRoom(channel.id))
            assertEquals("", clearedDraft.text)
        }

    @Test
    fun `ebooks helper requires enabled Highway network and canonical channel`() =
        runTest {
            val highway =
                network
                    .copy(
                        id = 0,
                        name = "Highway",
                        host = "IRC.IRCHIGHWAY.NET",
                    ).let { it.copy(id = db.networkDao().insert(it)) }
            val ebooks =
                channel
                    .copy(
                        id = 0,
                        networkId = highway.id,
                        name = "#ebooks",
                        displayName = "#EBOOKS",
                    ).let { it.copy(id = db.bufferDao().insert(it)) }
            val buffers = FakeBufferRepository(ebooks)
            val prefs = FakeEbooksLabsPrefs()
            val vm = viewModel(ebooks, FakeConnectionManager(highway.id), buffers = buffers, ebooksPrefs = prefs)

            assertNull(vm.ebooksHelperRoomId.value)
            vm.state.first { it.buffer?.id == ebooks.id }
            prefs.setEnabled(true)
            assertEquals(ebooks.id, vm.ebooksHelperRoomId.first { it == ebooks.id })

            // A similarly named network cannot make a room on a different host eligible.
            val ineligible =
                listOf(
                    ebooks.copy(networkId = network.id),
                    ebooks.copy(type = BufferType.QUERY),
                    ebooks.copy(name = "#other", displayName = "#other"),
                    ebooks.copy(networkId = Long.MAX_VALUE),
                )
            for (other in ineligible) {
                buffers.update(other)
                assertNull(vm.ebooksHelperRoomId.first { it == null })
                buffers.update(ebooks)
                assertEquals(ebooks.id, vm.ebooksHelperRoomId.first { it == ebooks.id })
            }

            db.networkDao().update(highway.copy(host = "irc.other.net"))
            assertNull(vm.ebooksHelperRoomId.first { it == null })
            db.networkDao().update(highway)
            assertEquals(ebooks.id, vm.ebooksHelperRoomId.first { it == ebooks.id })

            prefs.setEnabled(false)
            assertNull(vm.ebooksHelperRoomId.first { it == null })
        }

    @Test
    fun `ebooks network offers include incoming only and clear on eligibility loss`() =
        runTest {
            val highway =
                network
                    .copy(id = 0, name = "Highway", host = "irc.irchighway.net")
                    .let { it.copy(id = db.networkDao().insert(it)) }
            val ebooks =
                channel
                    .copy(id = 0, networkId = highway.id, name = "#ebooks", displayName = "#ebooks")
                    .let { it.copy(id = db.bufferDao().insert(it)) }
            val buffers = FakeBufferRepository(ebooks)
            val prefs = FakeEbooksLabsPrefs()
            val vm = viewModel(ebooks, FakeConnectionManager(highway.id), buffers = buffers, ebooksPrefs = prefs)
            assertEquals(emptyList<DccTransferEntity>(), vm.ebooksDccOffers.value)
            prefs.setEnabled(true)
            vm.ebooksHelperRoomId.first { it == ebooks.id }

            val offer =
                DccTransferEntity(
                    networkId = highway.id,
                    timelineEventId = null,
                    offerKey = "search-zip",
                    direction = DccDirection.INCOMING,
                    protocol = DccTransferProtocol.SEND,
                    peerNick = "searchbot",
                    normalizedPeer = "searchbot",
                    filename = "results.zip",
                    displayFilename = "results.zip",
                    address = "203.0.113.1",
                    addressKind = DccAddressKind.IPV4_DOTTED,
                    port = 9000,
                    sizeBytes = 123,
                    token = null,
                    state = DccTransferState.OFFERED,
                    createdAt = 1,
                    expiresAt = null,
                    updatedAt = 1,
                )
            val id = db.dccTransferDao().insertIgnore(offer)
            assertEquals(listOf(id), vm.ebooksDccOffers.first { it.size == 1 }.map { it.id })
            db.dccTransferDao().insertIgnore(offer.copy(id = 0, offerKey = "outbound", direction = DccDirection.OUTGOING))
            db.dccTransferDao().insertIgnore(offer.copy(id = 0, offerKey = "removed", state = DccTransferState.REMOVED))
            db.dccTransferDao().insertIgnore(offer.copy(id = 0, networkId = network.id, offerKey = "other-network"))
            db.dccTransferDao().update(offer.copy(id = id, state = DccTransferState.ACTIVE, bytesTransferred = 42))
            assertEquals(
                listOf(id),
                vm.ebooksDccOffers.first { it.singleOrNull()?.state == DccTransferState.ACTIVE }.map { it.id },
            )
            db.dccTransferDao().update(offer.copy(id = id, state = DccTransferState.COMPLETED, destinationUri = "content://saved/results"))
            val completed = vm.ebooksDccOffers.first { it.singleOrNull()?.state == DccTransferState.COMPLETED }
            assertEquals("content://saved/results", completed.single().destinationUri)

            buffers.update(ebooks.copy(networkId = network.id))
            vm.ebooksHelperRoomId.first { it == null }
            assertEquals(emptyList<DccTransferEntity>(), vm.ebooksDccOffers.first { it.isEmpty() })
            buffers.update(ebooks.copy(type = BufferType.QUERY))
            assertEquals(emptyList<DccTransferEntity>(), vm.ebooksDccOffers.value)
            buffers.update(ebooks)
            vm.ebooksHelperRoomId.first { it == ebooks.id }
            vm.ebooksDccOffers.first { it.singleOrNull()?.id == id }
            prefs.setEnabled(false)
            vm.ebooksHelperRoomId.first { it == null }
            assertEquals(emptyList<DccTransferEntity>(), vm.ebooksDccOffers.first { it.isEmpty() })
        }

    @Test
    fun `a send split across rows clears its draft once accepted`() =
        runTest {
            val manager = FakeConnectionManager(network.id, acceptedEventIds = listOf(1L, 2L))
            val vm = viewModel(channel, manager)
            vm.state.first { it.buffer != null }
            vm.saveDraft("two\nlines")

            vm.submit("two\nlines", {}, {}).join()

            assertEquals(listOf(SentMessage(channel.id, "two\nlines", null)), manager.messages)
            assertEquals("", vm.composerDraft.value.text)
        }

    @Test
    fun `an emote reaches the send pipeline unchanged`() =
        runTest {
            val manager = FakeConnectionManager(network.id)
            val vm = viewModel(channel, manager)
            vm.state.first { it.buffer != null }
            vm.saveDraft("/me waves")

            vm.submit("/me waves", {}, {}).join()

            assertEquals(listOf(SentMessage(channel.id, "/me waves", null)), manager.messages)
        }

    @Test
    fun `a rejected send republishes the retained draft`() =
        runTest {
            val manager = FakeConnectionManager(network.id, sendAccepted = false)
            val vm = viewModel(channel, manager)
            vm.state.first { it.buffer != null }
            vm.saveDraft("answer")
            val revisionBefore = vm.composerDraft.value.revision

            vm.submit("answer", {}, {}).join()

            // The composer emptied on the tap, so a rejection has to hand the text back explicitly.
            assertEquals("answer", vm.composerDraft.value.text)
            assertTrue(vm.composerDraft.value.revision > revisionBefore)
            assertEquals(io.github.trevarj.motd.R.string.chat_send_rejected, vm.composerDraft.value.errorRes)
            assertTrue(vm.uiEvents.value.isEmpty())
        }

    @Test
    fun `a submission the draft no longer matches is reported instead of dropped`() =
        runTest {
            val manager = FakeConnectionManager(network.id)
            val vm = viewModel(channel, manager)
            vm.state.first { it.buffer != null }
            vm.saveDraft("answer")
            val revisionBefore = vm.composerDraft.value.revision

            // A stale callback: the text offered no longer matches the draft this ViewModel holds.
            vm.submit("something else", {}, {}).join()

            assertTrue(manager.messages.isEmpty())
            assertEquals("answer", vm.composerDraft.value.text)
            assertTrue(vm.composerDraft.value.revision > revisionBefore)
            assertEquals(
                ChatUiEvent.SendDropped,
                vm.uiEvents.value
                    .single()
                    .value,
            )
        }

    @Test
    fun `send rejection retains draft text and reply`() =
        runTest {
            val manager = FakeConnectionManager(network.id, sendAccepted = false)
            val vm = viewModel(channel, manager)
            vm.state.first { it.buffer != null }
            val parent = message(channel.id, "parent", msgid = "parent-1", sender = "alice", id = 88)
            vm.setReply(parent)
            vm.saveDraft("answer")

            val submission = vm.submit("answer", {}, {})
            submission.join()

            assertEquals("answer", db.composerDraftDao().byRoom(channel.id)?.text)
            assertEquals(88L, db.composerDraftDao().byRoom(channel.id)?.replyToEventId)
            assertEquals(parent, vm.state.first { it.replyTo?.id == parent.id }.replyTo)
            assertEquals("answer", vm.composerDraft.value.text)
        }

    @Test
    fun `parted channel exposes parted state and surfaces not-in-channel rejection`() =
        runTest {
            val parted =
                BufferEntity(
                    networkId = network.id,
                    name = "#left",
                    displayName = "#left",
                    type = BufferType.CHANNEL,
                    joined = false,
                ).let { it.copy(id = db.bufferDao().insert(it)) }
            val manager =
                FakeConnectionManager(
                    network.id,
                    sendRejection = io.github.trevarj.motd.service.SendRejectionReason.NOT_IN_CHANNEL,
                )
            val vm = viewModel(parted, manager)
            vm.state.first { it.buffer != null }

            assertTrue(vm.state.value.parted)

            vm.saveDraft("hello?")
            vm.submit("hello?", {}, {}).join()

            assertTrue(manager.messages.isEmpty())
            assertEquals(
                ChatUiEvent.NotInChannel,
                vm.uiEvents.value
                    .single()
                    .value,
            )
        }

    @Test
    fun `retry while not in channel surfaces not-in-channel rejection`() =
        runTest {
            val parted =
                BufferEntity(
                    networkId = network.id,
                    name = "#left",
                    displayName = "#left",
                    type = BufferType.CHANNEL,
                    joined = false,
                ).let { it.copy(id = db.bufferDao().insert(it)) }
            val manager =
                FakeConnectionManager(
                    network.id,
                    retryRejection = io.github.trevarj.motd.service.SendRejectionReason.NOT_IN_CHANNEL,
                )
            val messages = FakeMessageRepository()
            val vm = viewModel(parted, manager, messages = messages)
            vm.state.first { it.buffer != null }
            val failed = message(parted.id, "try again", null, "me", id = 77).copy(failed = true)

            vm.retry(failed)
            advanceUntilIdle()

            assertEquals(
                ChatUiEvent.NotInChannel,
                vm.uiEvents.value
                    .single()
                    .value,
            )
        }

    @Test
    fun `rapid duplicate submits of an unchanged draft send only once`() =
        runTest {
            val sendGate = CompletableDeferred<Unit>()
            val manager = FakeConnectionManager(network.id, sendGate = sendGate)
            val vm = viewModel(channel, manager)
            vm.state.first { it.buffer != null }
            val link = "https://crafterbin.example/paste"
            vm.saveDraft(link)

            val first = vm.submit(link, {}, {}, singleRowLabel = "first-label")
            runCurrent()
            manager.messageStarted.await()

            val second = vm.submit(link, {}, {}, singleRowLabel = "duplicate-label")
            val third = vm.submit(link, {}, {})
            runCurrent()

            // The fake records accepted messages only after sendGate; count admission while held.
            assertEquals(listOf(SentMessage(channel.id, link, null)), manager.messageAttempts)
            assertEquals("first-label", manager.lastSingleRowLabel)

            sendGate.complete(Unit)
            advanceUntilIdle()
            first.join()
            second.join()
            third.join()

            assertEquals(listOf(SentMessage(channel.id, link, null)), manager.messages)

            // A callback held by Compose until after the accepted draft clear is stale, not a new edit.
            val staleCallback = vm.submit(link, {}, {})
            advanceUntilIdle()
            staleCallback.join()

            assertEquals(listOf(SentMessage(channel.id, link, null)), manager.messages)
            assertEquals("", vm.composerDraft.value.text)
        }

    @Test
    fun `edit as draft leaves a queued send alone when the editor holds text or only a reply`() =
        runTest {
            val vm = viewModel(channel, FakeConnectionManager(network.id))
            vm.state.first { it.buffer != null }
            vm.composerDraft.first { it.hydrated }
            val row =
                message(channel.id, "queued", null, "me", id = 77).copy(
                    pendingLabel = "motd-queued",
                    composerDelivery = io.github.trevarj.motd.data.db.ComposerDelivery.QUEUED,
                )
            vm.saveDraft("newer")
            vm.withdrawQueued(row, edit = true).join()
            assertEquals("newer", vm.composerDraft.value.text)
            assertEquals(io.github.trevarj.motd.R.string.chat_preserve_draft, vm.composerDraft.value.errorRes)
            vm.saveDraft("")
            val parent = message(channel.id, "parent", "parent", "alice", 88)
            vm.setReply(parent)
            vm.withdrawQueued(row, edit = true).join()
            assertEquals(parent, vm.composerDraft.value.replyTo)
            assertEquals(io.github.trevarj.motd.R.string.chat_preserve_draft, vm.composerDraft.value.errorRes)
        }

    @Test
    fun newDraftEditDetachesTheReplyReservedByAnOlderSend() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            val manager = FakeConnectionManager(network.id, sendGate = gate)
            val vm = viewModel(channel, manager)
            vm.state.first { it.buffer != null }
            val parent = message(channel.id, "parent", "parent", "alice", 88)
            vm.setReply(parent)
            vm.saveDraft("reply")

            val submission = vm.submit("reply", {}, {})
            manager.messageStarted.await()
            assertEquals(listOf(SentMessage(channel.id, "reply", parent.id)), manager.messageAttempts)

            vm.saveDraft("new draft")
            assertNull(vm.composerDraft.value.replyTo)
            gate.complete(Unit)
            submission.join()

            val saved = requireNotNull(db.composerDraftDao().byRoom(channel.id))
            assertEquals("new draft", saved.text)
            assertNull(saved.replyToEventId)
            vm.submit("new draft", {}, {}).join()
            assertEquals(listOf(SentMessage(channel.id, "reply", parent.id), SentMessage(channel.id, "new draft", null)), manager.messages)
        }

    @Test
    fun `accepted draft clears before wire completion`() =
        runTest {
            val wireOutcome = CompletableDeferred<ImmediateWireAcceptance>()
            val manager = FakeConnectionManager(network.id, wireOutcome = wireOutcome)
            val vm = viewModel(channel, manager)
            vm.state.first { it.buffer != null }
            vm.saveDraft("accepted")

            vm.submit("accepted", {}, {}).join()

            assertFalse(wireOutcome.isCompleted)
            assertEquals("", vm.composerDraft.value.text)
            assertNull(db.composerDraftDao().byRoom(channel.id))
            vm.saveDraft("new draft")
            wireOutcome.complete(ImmediateWireAcceptance.FAILED)
            advanceUntilIdle()

            assertEquals("new draft", vm.composerDraft.value.text)
            assertEquals("new draft", db.composerDraftDao().byRoom(channel.id)?.text)
            assertEquals(1, manager.messageAttempts.size)
        }

    @Test
    fun `accepted draft clears locally when a newer persisted draft wins compare and clear`() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            val manager = FakeConnectionManager(network.id, sendGate = gate)
            val vm = viewModel(channel, manager)
            vm.state.first { it.buffer != null }
            vm.saveDraft("accepted")
            val saved = db.composerDraftDao().observe(channel.id).first { it?.text == "accepted" }
            val submission = vm.submit("accepted", {}, {})
            manager.messageStarted.await()
            assertEquals(saved, db.composerDraftDao().byRoom(channel.id))
            val external = ComposerDraftStore(db).saveDraft(channel.id, "accepted", null)

            gate.complete(Unit)
            submission.join()

            assertEquals("", vm.composerDraft.value.text)
            assertEquals(external, db.composerDraftDao().byRoom(channel.id))
            val recreated = viewModel(channel, FakeConnectionManager(network.id))
            assertEquals("accepted", recreated.composerDraft.first { it.hydrated }.text)
        }

    @Test
    fun `unpersistable draft is rejected before submission and retains text and reply`() =
        runTest {
            val manager = FakeConnectionManager(network.id)
            val vm = viewModel(channel, manager)
            vm.state.first { it.buffer != null }
            vm.composerDraft.first { it.hydrated }
            val parent = message(channel.id, "parent", "parent", "alice", 88)
            vm.setReply(parent)
            vm.saveDraft("not submitted")
            db.composerDraftDao().observe(channel.id).first { it?.text == "not submitted" }
            db.bufferDao().update(channel.copy(dismissed = true))

            vm.submit("not submitted", {}, {}).join()

            assertTrue(manager.messageAttempts.isEmpty())
            assertEquals("not submitted", vm.composerDraft.value.text)
            assertEquals(parent, vm.state.first { it.replyTo != null }.replyTo)
            assertEquals(io.github.trevarj.motd.R.string.chat_send_rejected, vm.composerDraft.value.errorRes)
            assertTrue(vm.uiEvents.value.isEmpty())
        }

    @Test
    fun `cancellation after durable acceptance cannot retain the accepted draft`() =
        runTest {
            for (cancelViewModel in listOf(false, true)) {
                lateinit var vm: ChatViewModel
                lateinit var submission: kotlinx.coroutines.Job
                val manager =
                    FakeConnectionManager(
                        network.id,
                        onAccepted = {
                            if (cancelViewModel) vm.viewModelScope.cancel() else submission.cancel()
                        },
                    )
                vm = viewModel(channel, manager)
                vm.state.first { it.buffer != null }
                vm.saveDraft("accepted")
                submission = vm.submit("accepted", {}, {})
                submission.join()
                advanceUntilIdle()

                assertEquals(1, manager.messages.size)
                assertEquals("", vm.composerDraft.value.text)
                assertNull(db.composerDraftDao().byRoom(channel.id))
                val recreated = viewModel(channel, FakeConnectionManager(network.id))
                assertEquals("", recreated.composerDraft.first { it.hydrated }.text)
                vm.viewModelScope.cancel()
                recreated.viewModelScope.cancel()
            }
        }

    @Test
    fun `canceling the writer during accepted clear handoff still removes its draft`() =
        runTest {
            lateinit var vm: ChatViewModel
            val manager =
                FakeConnectionManager(network.id, onAccepted = {
                    // Queue cancellation ahead of the writer resuming from the Channel receive.
                    launch(dispatcher) { vm.viewModelScope.cancel() }
                })
            vm = viewModel(channel, manager)
            vm.state.first { it.buffer != null }
            vm.saveDraft("accepted")
            vm.submit("accepted", {}, {}).join()

            assertEquals(1, manager.messages.size)
            assertEquals("", vm.composerDraft.value.text)
            assertNull(db.composerDraftDao().byRoom(channel.id))
        }

    @Test
    fun `surface handoff restores the latest text and reply without resurrecting a sent draft`() =
        runTest {
            val firstParent = message(channel.id, "first", "parent-1", "alice", 88)
            val secondParent = message(channel.id, "second", "parent-2", "bob", 89)
            val messages = FakeMessageRepository(listOf(firstParent, secondParent))
            val drafts = ComposerDraftStore(db)
            val foreground = FakeForegroundBufferTracker()
            val manager = FakeConnectionManager(network.id)
            val main = viewModel(channel, manager, messages = messages, drafts = drafts, foreground = foreground)
            val bubble = viewModel(channel, manager, messages = messages, drafts = drafts, foreground = foreground)
            main.composerDraft.first { it.hydrated }
            bubble.composerDraft.first { it.hydrated }

            main.onResume()
            main.setReply(firstParent, checkRoster = false)
            main.saveDraft("from main")
            bubble.onResume()
            main.markRead(TimelineAnchor(serverTime = 500, eventId = 5))
            main.onPause()
            val bubbleDraft = bubble.composerDraft.first { it.hydrated }
            assertEquals("from main", bubbleDraft.text)
            assertEquals(firstParent, bubbleDraft.replyTo)
            assertEquals(ReplyPreviewData("alice", "first"), bubble.replyPreview(ReplyTarget(firstParent.msgid, firstParent.id)).value)
            assertEquals(channel.id, foreground.foregroundBufferId.value)
            assertTrue(manager.readMarkers.isEmpty())

            bubble.setReply(secondParent, checkRoster = false)
            bubble.saveDraft("")
            bubble.onPause()
            main.onResume()
            val mainDraft = main.composerDraft.first { it.hydrated }
            assertEquals("", mainDraft.text)
            assertEquals(secondParent, mainDraft.replyTo)

            main.saveDraft("sent")
            main.submit("sent", {}, {}).join()
            // The receiving surface never called setReply. Its first row needs the quote before
            // a Room collector starts, including after the accepted draft has been consumed.
            assertEquals(ReplyPreviewData("bob", "second"), main.replyPreview(ReplyTarget(secondParent.msgid, secondParent.id)).value)
            main.onPause()
            bubble.onResume()
            val restored = bubble.composerDraft.first { it.hydrated }
            assertEquals("", restored.text)
            assertNull(restored.replyTo)
            assertEquals(listOf(SentMessage(channel.id, "sent", secondParent.id)), manager.messages)
            assertNull(drafts.loadDraft(channel.id))
            bubble.onPause()
            bubble.markRead(TimelineAnchor(serverTime = 600, eventId = 6))
            assertTrue(manager.readMarkers.isEmpty())
            assertNull(foreground.foregroundBufferId.value)
        }

    @Test
    fun `collapsing a bubble persists an edit already handed to its canceled writer`() =
        runTest {
            val drafts = ComposerDraftStore(db)
            val foreground = FakeForegroundBufferTracker()
            val manager = FakeConnectionManager(network.id)
            val main = viewModel(channel, manager, drafts = drafts, foreground = foreground)
            val bubble = viewModel(channel, manager, drafts = drafts, foreground = foreground)
            main.composerDraft.first { it.hydrated }
            bubble.composerDraft.first { it.hydrated }
            bubble.onResume()
            runCurrent()

            bubble.saveDraft("not yet written")
            bubble.onPause()
            bubble.viewModelScope.cancel()
            main.onResume()

            assertEquals("not yet written", main.composerDraft.first { it.hydrated }.text)
            assertEquals("not yet written", drafts.loadDraft(channel.id)?.text)
        }

    @Test
    fun `surface handoff waits for acceptance or cancellation of a pending send`() =
        runTest {
            for (accepted in listOf(true, false)) {
                val gate = CompletableDeferred<Unit>()
                val drafts = ComposerDraftStore(db)
                val foreground = FakeForegroundBufferTracker()
                val manager = FakeConnectionManager(network.id, sendGate = gate)
                val main = viewModel(channel, manager, drafts = drafts, foreground = foreground)
                val bubble = viewModel(channel, manager, drafts = drafts, foreground = foreground)
                main.composerDraft.first { it.hydrated }
                bubble.composerDraft.first { it.hydrated }
                bubble.onResume()
                bubble.saveDraft("in flight")
                val submission = bubble.submit("in flight", {}, {})
                manager.messageStarted.await()

                bubble.onPause()
                main.onResume()
                runCurrent()
                assertFalse(main.composerDraft.value.hydrated)
                if (accepted) gate.complete(Unit) else submission.cancel()

                assertEquals(if (accepted) "" else "in flight", main.composerDraft.first { it.hydrated }.text)
                assertEquals(if (accepted) 1 else 0, manager.messages.size)
                main.onPause()
                main.viewModelScope.cancel()
                bubble.viewModelScope.cancel()
            }
        }

    @Test
    fun `prefills pushed at the open chat arrive as ordered typed gestures`() =
        runTest {
            // The gesture orb inserts into the visible conversation without navigating: delivery rides
            // composerPrefills alone, so this chain must work with the screen already collecting.
            val drafts = ComposerDraftStore(db)
            val vm = viewModel(channel, FakeConnectionManager(network.id), drafts = drafts)
            advanceUntilIdle()

            val received = mutableListOf<List<ComposerPrefill>>()
            val collector =
                launch(start = CoroutineStart.UNDISPATCHED) {
                    vm.composerPrefills.collect { received += it }
                }
            val requests = listOf(ComposerPrefill("alice", isNickname = true), ComposerPrefill("on my way "))
            requests.forEach { drafts.push(channel.id, it) }
            runCurrent()
            collector.cancel()

            assertEquals(listOf(requests), received)
            // Delivered means consumed: entry hydration later must not append it a second time.
            assertEquals(null, drafts.consume(channel.id))
        }

    @Test
    fun `prefill accepted before hydration stays queued for the hydrated composer`() =
        runTest {
            val drafts = ComposerDraftStore(db)
            drafts.saveDraft(channel.id, "existing draft", null)
            val vm = viewModel(channel, FakeConnectionManager(network.id), drafts = drafts)
            val shared = ComposerPrefill("new text")
            drafts.push(channel.id, shared)
            assertEquals("existing draft", vm.composerDraft.first { it.hydrated }.text)
            assertEquals(listOf(shared), vm.composerPrefills.first())
            assertNull(vm.consumePrefill())
            assertEquals("existing draft", drafts.loadDraft(channel.id)?.text)
        }

    @Test
    fun `late hydration keeps fresh text and restores persisted reply`() =
        runTest {
            val parent = message(channel.id, "parent", msgid = "parent-1", sender = "alice", id = 88)
            ComposerDraftStore(db).saveDraft(channel.id, "old text", parent.id)
            val messages = FakeMessageRepository(listOf(parent))
            val vm = viewModel(channel, FakeConnectionManager(network.id), messages = messages)

            vm.saveDraft("fresh text")
            advanceUntilIdle()

            assertEquals("fresh text", vm.composerDraft.value.text)
            assertEquals(parent, vm.state.first { it.replyTo != null }.replyTo)
            assertEquals("fresh text", db.composerDraftDao().byRoom(channel.id)?.text)
            assertEquals(parent.id, db.composerDraftDao().byRoom(channel.id)?.replyToEventId)

            val recreated =
                viewModel(
                    channel,
                    FakeConnectionManager(network.id),
                    messages = messages,
                )
            assertEquals("fresh text", recreated.composerDraft.first { it.hydrated }.text)
            assertEquals(parent, recreated.state.first { it.replyTo != null }.replyTo)
        }

    @Test
    fun `same text retyped after submit is not cleared and survives recreation`() =
        runTest {
            val sendGate = CompletableDeferred<Unit>()
            val manager = FakeConnectionManager(network.id, sendGate = sendGate)
            val vm = viewModel(channel, manager)
            vm.state.first { it.buffer != null }
            vm.saveDraft("answer")

            vm.submit("answer", {}, {})
            manager.messageStarted.await()
            vm.saveDraft("answer")
            sendGate.complete(Unit)
            manager.typingSent.await()

            assertEquals("answer", vm.composerDraft.value.text)
            assertEquals("answer", db.composerDraftDao().byRoom(channel.id)?.text)

            val recreated = viewModel(channel, FakeConnectionManager(network.id))
            val restored = recreated.composerDraft.first { it.hydrated }
            assertEquals("answer", restored.text)
        }

    @Test
    fun quoteSendsOnlyOnConfirmationToTheSameRoomAsPlainLines() =
        runTest {
            val manager = FakeConnectionManager(network.id)
            val vm = viewModel(channel, manager)
            vm.state.first { it.buffer != null }
            vm.composerDraft.first { it.hydrated }
            val draft = "Previously typed"
            vm.saveDraft(draft)
            val quote = appendMessageQuote(TextFieldValue(draft), "/msg bob no\r\n/me waves\n\tcode()").text
            assertFalse(vm.saveQuote(query.id, draft, quote))
            assertFalse(vm.saveQuote(channel.id, "stale", quote))
            assertEquals(draft, vm.composerDraft.value.text)
            assertTrue(vm.saveQuote(channel.id, draft, quote))
            assertEquals("$draft\n> /msg bob no\n> /me waves\n> \tcode()\n", vm.composerDraft.value.text)
            assertTrue(manager.messageAttempts.isEmpty())
            vm.submit(quote, { error("A quotation must not open another room") }).join()
            assertEquals(listOf(SentMessage(channel.id, quote.trimEnd(), null)), manager.messages)
            assertTrue(manager.commandOrigins.isEmpty())
        }

    @Test
    fun orderedShareLinksWaitForTheOwningDraftAndPreserveItsContents() =
        runTest {
            val drafts = ComposerDraftStore(db)
            drafts.saveDraft(channel.id, "First line\nSecond line", null)
            val manager = FakeConnectionManager(network.id)
            val vm = viewModel(channel, manager)
            val links = listOf("https://files.example/first", "https://files.example/second")

            assertFalse(vm.appendSharedLinks(channel.id, links))
            vm.state.first { it.buffer != null }
            vm.composerDraft.first { it.hydrated }
            assertFalse(vm.appendSharedLinks(channel.id + 1, links))
            drafts.saveDraft(channel.id, "First line\nEdit from a newer entry", null)
            assertTrue(vm.appendSharedLinks(channel.id, links))
            val expected = "First line\nEdit from a newer entry\nhttps://files.example/first\nhttps://files.example/second"
            assertEquals(expected, vm.composerDraft.value.text)
            assertEquals(expected, drafts.loadDraft(channel.id)?.text)
            db.bufferDao().update(channel.copy(dismissed = true))
            assertFalse(vm.appendSharedLinks(channel.id, listOf("https://files.example/third")))
            assertEquals(expected, vm.composerDraft.value.text)
            assertTrue(manager.messageAttempts.isEmpty())
        }

    @Test
    fun `rejected photo album can be rewritten as separate links without sending or dropping its reply`() =
        runTest {
            val manager = FakeConnectionManager(network.id, sendRejection = SendRejectionReason.INVALID_CONTENT)
            val drafts = ComposerDraftStore(db)
            val parent = message(channel.id, "parent", "photo-parent", "alice", 88)
            val vm = viewModel(channel, manager, messages = FakeMessageRepository(listOf(parent)), drafts = drafts)
            vm.state.first { it.buffer != null }
            vm.composerDraft.first { it.hydrated }
            vm.setReply(parent)
            val caption = "Café 😀"
            vm.saveDraft(caption)
            val photos = listOf("https://example.org/first.jpg", "https://example.org/second.png?x=1")
            val album = "$caption ${photos.joinToString(" ")}"

            assertTrue(vm.appendSharedLinks(channel.id, photos, asAlbum = true))
            assertEquals(album, drafts.loadDraft(channel.id)?.text)
            assertEquals(parent.id, drafts.loadDraft(channel.id)?.replyToEventId)
            assertTrue(manager.messageAttempts.isEmpty())

            vm.submit(album, {}, {}).join()
            assertTrue(manager.messages.isEmpty())
            assertEquals(album, vm.composerDraft.value.text)
            val event =
                vm.uiEvents.value
                    .map { it.value }
                    .filterIsInstance<ChatUiEvent.PhotoAlbumRejected>()
                    .single()
            assertEquals(SingleLineDestination(channel.type, channel.ircTarget), manager.lastSingleLineDestination)
            vm.separatePhotoAlbum(event)
            val separate = "$caption\n${photos.joinToString("\n")}"
            assertEquals(separate, vm.composerDraft.value.text)
            val reply = vm.composerDraft.value.replyTo
            assertEquals(parent.id, reply?.id)
            assertEquals(1, manager.messageAttempts.size)

            manager.sendRejection = null
            vm.submit(separate, {}, {}).join()
            assertEquals(listOf(SentMessage(channel.id, separate, parent.id)), manager.messages)
            assertNull(manager.lastSingleLineDestination)
        }

    @Test
    fun `photo album rejection cannot rewrite a newer draft with the same text`() =
        runTest {
            val manager = FakeConnectionManager(network.id, sendRejection = SendRejectionReason.INVALID_CONTENT)
            val vm = viewModel(channel, manager)
            vm.state.first { it.buffer != null }
            val album = "https://example.org/first.jpg https://example.org/second.png"
            vm.saveDraft(album)
            vm.submit(album, {}, {}).join()
            val event =
                vm.uiEvents.value
                    .map { it.value }
                    .filterIsInstance<ChatUiEvent.PhotoAlbumRejected>()
                    .single()

            vm.saveDraft("another draft")
            vm.saveDraft(album)
            vm.separatePhotoAlbum(event)
            assertEquals(album, vm.composerDraft.value.text)
        }

    @Test
    fun `mention nicks resolve from the cached roster without an authoritative roster load`() =
        runTest {
            db.memberDao().insertAll(
                listOf(
                    MemberEntity(channel.id, "Alice"),
                    MemberEntity(channel.id, "bob", prefixes = "@"),
                ),
            )
            val vm =
                viewModel(
                    channel,
                    FakeConnectionManager(network.id),
                    buffers =
                        BufferRepositoryImpl(
                            bufferDao = db.bufferDao(),
                            memberDao = db.memberDao(),
                            messageDao = db.messageDao(),
                            settings = FakeSettingsRepository(),
                            visibilityReader = MessageVisibilityReader(db),
                            localAvatarStore = LocalAvatarStore(ApplicationProvider.getApplicationContext()),
                            bufferStore =
                                io.github.trevarj.motd.data.sync
                                    .BufferStore(db),
                        ),
                )

            // Mention coloring must not wait for ensureMembersObserved() or a LOADED roster: neither has
            // happened here, yet the locally cached nicks are already resolvable.
            assertEquals(setOf("alice", "bob"), vm.knownNicks.first { it.isNotEmpty() })
            assertTrue(vm.memberNicks.value.isEmpty())
        }

    @Test
    fun `channel sender prefixes track authoritative roster identity order and preference`() =
        runTest {
            val settings = FakeSettingsRepository()
            val buffers =
                FakeBufferRepository(channel.copy(joined = true)).apply {
                    members.value = listOf(MemberEntity(channel.id, "Nick[", prefixes = "@+"), MemberEntity(channel.id, "plain"))
                }
            val manager =
                FakeConnectionManager(network.id, IrcClientState.Ready("me", emptySet(), mapOf("PREFIX" to "(vo)+@", "CASEMAPPING" to "rfc1459")))
            val vm = viewModel(channel, manager, buffers = buffers, settings = settings)
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.channelSenderPrefixes.collect() }
            vm.state.first { it.buffer != null }
            runCurrent()
            assertEquals(0, buffers.memberObservations)
            assertTrue(manager.memberRequests.isEmpty())

            settings.setShowChannelPrefixes(true)
            buffers.members.subscriptionCount.first { it > 0 }
            assertTrue(vm.channelSenderPrefixes.value.isEmpty())
            manager.rosterStates.value = mapOf(channel.id to RosterLoadState.LOADED)
            assertEquals(mapOf("nick{" to '+'), vm.channelSenderPrefixes.first { it.isNotEmpty() })
            assertEquals(listOf(channel.id), manager.memberRequests)

            buffers.members.value = listOf(MemberEntity(channel.id, "Nick[", prefixes = "@"))
            assertEquals(mapOf("nick{" to '@'), vm.channelSenderPrefixes.first { it["nick{"] == '@' })
            manager.rosterStates.value = mapOf(channel.id to RosterLoadState.NOT_LOADED)
            vm.channelSenderPrefixes.first { it.isEmpty() }
            manager.rosterStates.value = mapOf(channel.id to RosterLoadState.LOADED)
            vm.channelSenderPrefixes.first { it.isNotEmpty() }
            buffers.members.value = listOf(MemberEntity(channel.id, "Nick[", prefixes = "@+"))
            vm.channelSenderPrefixes.first { it["nick{"] == '+' }

            manager.connectionActivity.value =
                manager.connectionActivity.value.copy(
                    states = mapOf(network.id to IrcClientState.Ready("me", emptySet(), mapOf("PREFIX" to "(ov)@+", "CASEMAPPING" to "ascii"))),
                )
            assertEquals(mapOf("nick[" to '@'), vm.channelSenderPrefixes.first { "nick[" in it })
            buffers.members.value = emptyList()
            vm.channelSenderPrefixes.first { it.isEmpty() }
            buffers.members.value = listOf(MemberEntity(channel.id, "Nick[", prefixes = "+"))
            vm.channelSenderPrefixes.first { it.isNotEmpty() }
            val ready = manager.connectionActivity.value.states
            manager.connectionActivity.value = manager.connectionActivity.value.copy(states = mapOf(network.id to IrcClientState.Disconnected))
            vm.channelSenderPrefixes.first { it.isEmpty() }
            buffers.members.subscriptionCount.first { it == 0 }
            manager.connectionActivity.value = manager.connectionActivity.value.copy(states = ready)
            vm.channelSenderPrefixes.first { it.isNotEmpty() }
            settings.setShowChannelPrefixes(false)
            vm.channelSenderPrefixes.first { it.isEmpty() }
            buffers.members.subscriptionCount.first { it == 0 }
            assertEquals(listOf(channel.id, channel.id), manager.memberRequests)
        }

    @Test
    fun `channel sender prefixes never request query or server membership`() =
        runTest {
            for (room in listOf(query, channel.copy(type = BufferType.SERVER))) {
                val settings = FakeSettingsRepository().apply { setShowChannelPrefixes(true) }
                val buffers = FakeBufferRepository(room)
                val manager = FakeConnectionManager(network.id)
                val vm = viewModel(room, manager, buffers = buffers, settings = settings)
                backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.channelSenderPrefixes.collect() }
                vm.state.first { it.buffer != null }
                runCurrent()
                assertTrue(vm.channelSenderPrefixes.value.isEmpty())
                assertEquals(0, buffers.memberObservations)
                assertTrue(manager.memberRequests.isEmpty())
            }
        }

    @Test
    fun `channel sender prefixes refresh after invalidation and same room rejoin without request loops`() =
        runTest {
            val room = channel.copy(joined = true)
            val buffers =
                FakeBufferRepository(room).apply {
                    members.value = listOf(MemberEntity(room.id, "alice", prefixes = "@"))
                }
            val settings = FakeSettingsRepository().apply { setShowChannelPrefixes(true) }
            val manager =
                FakeConnectionManager(network.id).apply {
                    rosterStates.value = mapOf(room.id to RosterLoadState.NOT_LOADED)
                    memberRequestGate = CompletableDeferred()
                }
            val vm = viewModel(room, manager, buffers = buffers, settings = settings)
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.channelSenderPrefixes.collect() }
            assertEquals(room.id, manager.memberRequestEvents.receive())

            manager.rosterStates.value = mapOf(room.id to RosterLoadState.LOADING)
            runCurrent()
            manager.rosterStates.value = mapOf(room.id to RosterLoadState.LOADED)
            vm.channelSenderPrefixes.first { it["alice"] == '@' }
            runCurrent()
            manager.rosterStates.value = mapOf(room.id to RosterLoadState.NOT_LOADED)
            assertEquals(room.id, manager.memberRequestEvents.receive())
            vm.channelSenderPrefixes.first { it.isEmpty() }
            manager.rosterStates.value = mapOf(room.id to RosterLoadState.LOADING)
            runCurrent()
            manager.rosterStates.value = mapOf(room.id to RosterLoadState.FAILED)
            runCurrent()
            manager.memberRequestGate?.complete(Unit)
            runCurrent()
            assertTrue(manager.memberRequestEvents.tryReceive().isFailure)
            assertEquals(2, manager.memberRequests.size)

            buffers.update(room.copy(joined = false))
            buffers.members.subscriptionCount.first { it == 0 }
            manager.rosterStates.value = mapOf(room.id to RosterLoadState.NOT_LOADED)
            runCurrent()
            assertTrue(manager.memberRequestEvents.tryReceive().isFailure)
            buffers.update(room)
            assertEquals(room.id, manager.memberRequestEvents.receive())
            manager.rosterStates.value = mapOf(room.id to RosterLoadState.LOADED)
            vm.channelSenderPrefixes.first { it["alice"] == '@' }
            runCurrent()
            assertEquals(3, manager.memberRequests.size)
            assertTrue(manager.memberRequestEvents.tryReceive().isFailure)
        }

    @Test
    fun `conversation layout inherits global then persists and clears an override`() =
        runTest {
            val settings = FakeSettingsRepository()
            val buffers = FakeBufferRepository(channel)
            val vm =
                viewModel(
                    channel,
                    FakeConnectionManager(network.id),
                    buffers = buffers,
                    settings = settings,
                )
            vm.state.first { it.buffer != null }

            settings.settings.value = Settings(layoutDensity = LayoutDensity.COMPACT)
            assertEquals(
                LayoutDensity.COMPACT,
                vm.state
                    .first { it.conversationLayout.global == LayoutDensity.COMPACT }
                    .conversationLayout.effective,
            )

            vm.setConversationLayoutOverride(LayoutDensity.TWO_LINE)
            advanceUntilIdle()
            assertEquals(listOf(channel.id to LayoutDensity.TWO_LINE), buffers.layoutWrites)
            assertEquals(
                LayoutDensity.TWO_LINE,
                vm.state
                    .first { it.conversationLayout.override == LayoutDensity.TWO_LINE }
                    .conversationLayout.effective,
            )

            settings.settings.value = Settings(layoutDensity = LayoutDensity.COMFORTABLE)
            assertEquals(
                LayoutDensity.TWO_LINE,
                vm.state
                    .first { it.conversationLayout.global == LayoutDensity.COMFORTABLE }
                    .conversationLayout.effective,
            )

            vm.setConversationLayoutOverride(null)
            advanceUntilIdle()
            assertEquals(
                LayoutDensity.COMFORTABLE,
                vm.state
                    .first { it.conversationLayout.override == null }
                    .conversationLayout.effective,
            )
        }

    @Test
    fun twoLineBorderOverridePersistsFalseAndReturnsToInheritance() =
        runTest {
            val buffers = FakeBufferRepository(channel)
            val vm = viewModel(channel, FakeConnectionManager(network.id), buffers = buffers)
            val initial = vm.state.first { it.buffer != null }
            assertNull(initial.conversationLayout.twoLineMessageBordersOverride)

            vm.setTwoLineMessageBordersOverride(false).join()
            val disabled = vm.state.first { it.conversationLayout.twoLineMessageBordersOverride == false }
            assertEquals(channel.id, disabled.buffer?.id)
            assertEquals(false, disabled.buffer?.twoLineMessageBordersOverride)

            vm.setTwoLineMessageBordersOverride(null).join()
            val inherited = vm.state.first { it.buffer != null && it.conversationLayout.twoLineMessageBordersOverride == null }
            assertNull(inherited.buffer?.twoLineMessageBordersOverride)
        }

    @Test
    fun `server layout defaults to two-line until explicitly overridden`() =
        runTest {
            val server = channel.copy(name = "*", displayName = "test", type = BufferType.SERVER)
            val settings =
                FakeSettingsRepository().apply {
                    this.settings.value = Settings(layoutDensity = LayoutDensity.COMPACT)
                }
            val buffers = FakeBufferRepository(server)
            val vm =
                viewModel(
                    server,
                    FakeConnectionManager(network.id),
                    buffers = buffers,
                    settings = settings,
                )

            assertEquals(
                LayoutDensity.TWO_LINE,
                vm.state
                    .first {
                        it.buffer?.type == BufferType.SERVER &&
                            it.conversationLayout.bufferDefault == LayoutDensity.TWO_LINE
                    }.conversationLayout.effective,
            )

            vm.setConversationLayoutOverride(LayoutDensity.COMFORTABLE)
            assertEquals(
                LayoutDensity.COMFORTABLE,
                vm.state
                    .first { it.conversationLayout.override == LayoutDensity.COMFORTABLE }
                    .conversationLayout.effective,
            )

            vm.setConversationLayoutOverride(null)
            assertEquals(
                LayoutDensity.TWO_LINE,
                vm.state
                    .first {
                        it.buffer?.type == BufferType.SERVER &&
                            it.conversationLayout.override == null &&
                            it.conversationLayout.bufferDefault == LayoutDensity.TWO_LINE
                    }.conversationLayout.effective,
            )
        }

    @Test
    fun `conversation layout write failure is surfaced without optimistic state`() =
        runTest {
            val buffers = FakeBufferRepository(channel).apply { layoutWriteResult = false }
            val vm = viewModel(channel, FakeConnectionManager(network.id), buffers = buffers)
            vm.state.first { it.buffer != null }

            vm.setConversationLayoutOverride(LayoutDensity.COMPACT)
            advanceUntilIdle()

            assertEquals(listOf(channel.id to LayoutDensity.COMPACT), buffers.layoutWrites)
            assertNull(vm.state.value.conversationLayout.override)
            assertEquals(
                ChatUiEvent.ConversationLayoutWriteFailed,
                vm.uiEvents
                    .first()
                    .single()
                    .value,
            )
        }

    @Test
    fun `conversation layouts write to canonical buffers independently`() =
        runTest {
            val redirectedChannel = FakeBufferRepository(channel, routeId = query.id)
            val queryBuffers = FakeBufferRepository(query)
            val channelVm =
                viewModel(
                    channel,
                    FakeConnectionManager(network.id),
                    routeBufferId = query.id,
                    buffers = redirectedChannel,
                )
            val queryVm = viewModel(query, FakeConnectionManager(network.id), buffers = queryBuffers)
            channelVm.state.first { it.buffer?.id == channel.id }
            queryVm.state.first { it.buffer?.id == query.id }

            channelVm.setConversationLayoutOverride(LayoutDensity.COMPACT)
            queryVm.setConversationLayoutOverride(LayoutDensity.TWO_LINE)
            advanceUntilIdle()

            assertEquals(listOf(channel.id to LayoutDensity.COMPACT), redirectedChannel.layoutWrites)
            assertEquals(listOf(query.id to LayoutDensity.TWO_LINE), queryBuffers.layoutWrites)
            assertEquals(LayoutDensity.COMPACT, channelVm.state.value.conversationLayout.effective)
            assertEquals(LayoutDensity.TWO_LINE, queryVm.state.value.conversationLayout.effective)
        }

    @Test
    fun `compact brackets inherit global independently and persist canonical room override`() =
        runTest {
            val settings = FakeSettingsRepository()
            val buffers = FakeBufferRepository(channel, routeId = query.id)
            val vm = viewModel(channel, FakeConnectionManager(network.id), routeBufferId = query.id, buffers = buffers, settings = settings)
            vm.state.first { it.buffer?.id == channel.id }
            settings.setCompactNickBrackets(CompactNickBrackets.SQUARE)
            vm.setCompactNickBracketsOverride(CompactNickBrackets.ROUND).join()
            val explicit = vm.state.first { it.conversationLayout.compactNickBracketsOverride == CompactNickBrackets.ROUND }
            assertEquals(CompactNickBrackets.ROUND, explicit.conversationLayout.effectiveCompactNickBrackets(settings.settings.value.compactNickBrackets))
            assertEquals(listOf(channel.id to CompactNickBrackets.ROUND), buffers.bracketWrites)
            assertNull(explicit.conversationLayout.override)
            settings.setCompactNickBrackets(CompactNickBrackets.ANGLE)
            assertEquals(
                CompactNickBrackets.ROUND,
                vm.state.value.conversationLayout
                    .effectiveCompactNickBrackets(CompactNickBrackets.ANGLE),
            )
            vm.setCompactNickBracketsOverride(null).join()
            val inherited = vm.state.first { it.conversationLayout.compactNickBracketsOverride == null }
            assertEquals(CompactNickBrackets.ANGLE, inherited.conversationLayout.effectiveCompactNickBrackets(settings.settings.value.compactNickBrackets))
        }

    @Test
    fun `compact bracket rejection and exceptions surface without optimistic state while cancellation propagates`() =
        runTest {
            val buffers = FakeBufferRepository(channel).apply { bracketWriteResult = false }
            val vm = viewModel(channel, FakeConnectionManager(network.id), buffers = buffers)
            vm.state.first { it.buffer != null }
            for (failure in listOf(null, IllegalStateException("write failed"))) {
                buffers.bracketWriteFailure = failure
                vm.setCompactNickBracketsOverride(CompactNickBrackets.SQUARE).join()
                assertNull(vm.state.value.conversationLayout.compactNickBracketsOverride)
                val event = vm.uiEvents.first { it.isNotEmpty() }.single()
                assertEquals(ChatUiEvent.ConversationLayoutWriteFailed, event.value)
                vm.acknowledgeUiEvent(event.id)
            }
            buffers.bracketWriteFailure = CancellationException("leaving")
            val canceled = vm.setCompactNickBracketsOverride(null)
            canceled.join()
            assertTrue(canceled.isCancelled)
            assertTrue(vm.uiEvents.value.isEmpty())
        }

    @Test
    fun `conversation opacity repository clamps persists and clears only its room`() =
        runTest {
            val repository =
                BufferRepositoryImpl(
                    bufferDao = db.bufferDao(),
                    memberDao = db.memberDao(),
                    messageDao = db.messageDao(),
                    settings = FakeSettingsRepository(),
                    visibilityReader = MessageVisibilityReader(db),
                    localAvatarStore = LocalAvatarStore(ApplicationProvider.getApplicationContext()),
                    bufferStore =
                        io.github.trevarj.motd.data.sync
                            .BufferStore(db),
                )
            for ((input, expected) in listOf(-1 to 0, 37 to 37, 101 to 100)) {
                assertTrue(repository.setMessageBackgroundOpacityOverride(channel.id, input))
                assertEquals(expected, db.bufferDao().observeById(channel.id)?.messageBackgroundOpacityOverride)
                assertNull(db.bufferDao().observeById(query.id)?.messageBackgroundOpacityOverride)
            }
            assertTrue(repository.setMessageBackgroundOpacityOverride(channel.id, null))
            assertNull(db.bufferDao().observeById(channel.id)?.messageBackgroundOpacityOverride)
            assertFalse(repository.setMessageBackgroundOpacityOverride(-1, 37))
        }

    @Test
    fun `conversation opacity uses canonical room state and resets independently of density`() =
        runTest {
            val buffers = FakeBufferRepository(channel, routeId = query.id)
            val other = FakeBufferRepository(query)
            val vm = viewModel(channel, FakeConnectionManager(network.id), routeBufferId = query.id, buffers = buffers)
            val otherVm = viewModel(query, FakeConnectionManager(network.id), buffers = other)
            vm.state.first { it.buffer?.id == channel.id }
            otherVm.state.first { it.buffer != null }
            vm.setConversationMessageBackgroundOpacityOverride(37)
            vm.state.first { it.conversationLayout.messageBackgroundOpacityOverride == 37 }
            vm.setConversationLayoutOverride(LayoutDensity.COMPACT)
            vm.state.first { it.conversationLayout.override == LayoutDensity.COMPACT }
            vm.setConversationLayoutOverride(null)
            vm.state.first { it.conversationLayout.override == null }
            assertEquals(
                37,
                vm.state.value.conversationLayout
                    .effectiveMessageBackgroundOpacity(100),
            )
            assertNull(otherVm.state.value.conversationLayout.messageBackgroundOpacityOverride)
            vm.setConversationMessageBackgroundOpacityOverride(null)
            vm.state.first { it.conversationLayout.messageBackgroundOpacityOverride == null }
            assertEquals(
                73,
                vm.state.value.conversationLayout
                    .effectiveMessageBackgroundOpacity(73),
            )
            assertEquals(listOf(channel.id to 37, channel.id to null), buffers.opacityWrites)
            assertTrue(other.opacityWrites.isEmpty())
        }

    @Test
    fun `conversation opacity rejected and throwing writes leave accepted state unchanged`() =
        runTest {
            val buffers = FakeBufferRepository(channel.copy(messageBackgroundOpacityOverride = 37)).apply { opacityWriteResult = false }
            val vm = viewModel(channel, FakeConnectionManager(network.id), buffers = buffers)
            vm.state.first { it.conversationLayout.messageBackgroundOpacityOverride == 37 }
            vm.setConversationMessageBackgroundOpacityOverride(0)
            advanceUntilIdle()
            assertEquals(37, vm.state.value.conversationLayout.messageBackgroundOpacityOverride)
            val firstFailure = vm.uiEvents.first().single()
            assertEquals(ChatUiEvent.ConversationLayoutWriteFailed, firstFailure.value)
            vm.acknowledgeUiEvent(firstFailure.id)
            buffers.opacityWriteFailure = IllegalStateException("write failed")
            vm.setConversationMessageBackgroundOpacityOverride(null)
            advanceUntilIdle()
            assertEquals(37, vm.state.value.conversationLayout.messageBackgroundOpacityOverride)
            assertEquals(
                ChatUiEvent.ConversationLayoutWriteFailed,
                vm.uiEvents
                    .first { it.isNotEmpty() }
                    .single()
                    .value,
            )
        }

    @Test
    fun `conversation blur repository clamps persists and clears only blur`() =
        runTest {
            val repository =
                BufferRepositoryImpl(
                    bufferDao = db.bufferDao(),
                    memberDao = db.memberDao(),
                    messageDao = db.messageDao(),
                    settings = FakeSettingsRepository(),
                    visibilityReader = MessageVisibilityReader(db),
                    localAvatarStore = LocalAvatarStore(ApplicationProvider.getApplicationContext()),
                    bufferStore =
                        io.github.trevarj.motd.data.sync
                            .BufferStore(db),
                )
            db.bufferDao().setMessageBackgroundOpacityOverride(channel.id, 0)
            for ((input, expected) in listOf(-1 to 0, 63 to 63, 101 to 100)) {
                assertTrue(repository.setMessageBackgroundBlurOverride(channel.id, input))
                assertEquals(expected, db.bufferDao().observeById(channel.id)?.messageBackgroundBlurOverride)
                assertEquals(0, db.bufferDao().observeById(channel.id)?.messageBackgroundOpacityOverride)
                assertNull(db.bufferDao().observeById(query.id)?.messageBackgroundBlurOverride)
            }
            assertTrue(repository.setMessageBackgroundBlurOverride(channel.id, null))
            assertNull(db.bufferDao().observeById(channel.id)?.messageBackgroundBlurOverride)
            assertFalse(repository.setMessageBackgroundBlurOverride(-1, 63))
        }

    @Test
    fun `conversation blur waits for Room then resets independently using the captured canonical id`() =
        runTest {
            val initial = channel.copy(messageBackgroundOpacityOverride = 0)
            val buffers = FakeBufferRepository(initial, routeId = query.id).apply { emitBlurWrites = false }
            val vm = viewModel(channel, FakeConnectionManager(network.id), routeBufferId = query.id, buffers = buffers)
            vm.state.first { it.buffer?.id == channel.id }
            vm.setConversationMessageBackgroundBlurOverride(63).join()
            assertNull(vm.state.value.conversationLayout.messageBackgroundBlurOverride)
            buffers.update(initial.copy(messageBackgroundBlurOverride = 63))
            vm.state.first { it.conversationLayout.messageBackgroundBlurOverride == 63 }
            vm.setConversationLayoutOverride(LayoutDensity.COMPACT).join()
            vm.state.first { it.conversationLayout.override == LayoutDensity.COMPACT }
            assertEquals(
                63,
                vm.state.value.conversationLayout
                    .effectiveMessageBackgroundBlur(0),
            )
            assertEquals(
                0,
                vm.state.value.conversationLayout
                    .effectiveMessageBackgroundOpacity(100),
            )
            buffers.emitBlurWrites = true
            vm.setConversationMessageBackgroundBlurOverride(0).join()
            vm.state.first { it.conversationLayout.messageBackgroundBlurOverride == 0 }
            vm.setConversationMessageBackgroundBlurOverride(null).join()
            vm.state.first { it.conversationLayout.messageBackgroundBlurOverride == null }
            assertEquals(
                41,
                vm.state.value.conversationLayout
                    .effectiveMessageBackgroundBlur(41),
            )
            val captured = vm.setConversationMessageBackgroundBlurOverride(37)
            buffers.update(initial.copy(id = query.id))
            captured.join()
            assertEquals(listOf(channel.id to 63, channel.id to 0, channel.id to null, channel.id to 37), buffers.blurWrites)
        }

    @Test
    fun `conversation blur rejected throwing and canceled writes preserve accepted state`() =
        runTest {
            val buffers = FakeBufferRepository(channel.copy(messageBackgroundBlurOverride = 63)).apply { blurWriteResult = false }
            val vm = viewModel(channel, FakeConnectionManager(network.id), buffers = buffers)
            vm.state.first { it.conversationLayout.messageBackgroundBlurOverride == 63 }
            for (failure in listOf(null, IllegalStateException("write failed"))) {
                buffers.blurWriteFailure = failure
                vm.setConversationMessageBackgroundBlurOverride(0).join()
                assertEquals(63, vm.state.value.conversationLayout.messageBackgroundBlurOverride)
                val event = vm.uiEvents.first { it.isNotEmpty() }.single()
                assertEquals(ChatUiEvent.ConversationLayoutWriteFailed, event.value)
                vm.acknowledgeUiEvent(event.id)
            }
            buffers.blurWriteFailure = CancellationException("leaving")
            val canceled = vm.setConversationMessageBackgroundBlurOverride(null)
            canceled.join()
            assertTrue(canceled.isCancelled)
            assertEquals(63, vm.state.value.conversationLayout.messageBackgroundBlurOverride)
            assertTrue(vm.uiEvents.value.isEmpty())
        }

    @Test
    fun `presence mode inherits global then persists and clears an override`() =
        runTest {
            val settings = FakeSettingsRepository()
            val buffers = FakeBufferRepository(channel)
            val vm =
                viewModel(
                    channel,
                    FakeConnectionManager(network.id),
                    buffers = buffers,
                    settings = settings,
                )
            vm.state.first { it.buffer != null }

            settings.settings.value = Settings(presenceMode = PresenceMode.SMART)
            assertEquals(
                PresenceMode.SMART,
                vm.state
                    .first { it.conversationPresence.global == PresenceMode.SMART }
                    .conversationPresence.effective,
            )

            vm.setPresenceModeOverride(PresenceMode.ALL)
            advanceUntilIdle()
            assertEquals(listOf(channel.id to PresenceMode.ALL), buffers.presenceWrites)
            assertEquals(
                PresenceMode.ALL,
                vm.state
                    .first { it.conversationPresence.override == PresenceMode.ALL }
                    .conversationPresence.effective,
            )

            // A global change must not disturb a conversation that has made its own choice.
            settings.settings.value = Settings(presenceMode = PresenceMode.HIDDEN)
            assertEquals(
                PresenceMode.ALL,
                vm.state
                    .first { it.conversationPresence.global == PresenceMode.HIDDEN }
                    .conversationPresence.effective,
            )

            vm.setPresenceModeOverride(null)
            advanceUntilIdle()
            assertEquals(
                PresenceMode.HIDDEN,
                vm.state
                    .first { it.conversationPresence.override == null }
                    .conversationPresence.effective,
            )
        }

    @Test
    fun `presence mode write failure is surfaced without optimistic state`() =
        runTest {
            val buffers = FakeBufferRepository(channel).apply { presenceWriteResult = false }
            val vm = viewModel(channel, FakeConnectionManager(network.id), buffers = buffers)
            vm.state.first { it.buffer != null }

            vm.setPresenceModeOverride(PresenceMode.HIDDEN)
            advanceUntilIdle()

            assertEquals(listOf(channel.id to PresenceMode.HIDDEN), buffers.presenceWrites)
            assertNull(vm.state.value.conversationPresence.override)
            assertEquals(
                ChatUiEvent.PresenceModeWriteFailed,
                vm.uiEvents
                    .first()
                    .single()
                    .value,
            )
        }

    @Test
    fun `custom presence snapshots global kinds then keeps an independent chat selection`() =
        runTest {
            val settings =
                FakeSettingsRepository().apply {
                    this.settings.value = Settings(presenceMode = PresenceMode.CUSTOM, customPresenceKinds = setOf(MessageKind.JOIN, MessageKind.QUIT))
                }
            val buffers = FakeBufferRepository(channel)
            val vm = viewModel(channel, FakeConnectionManager(network.id), buffers = buffers, settings = settings)
            vm.state.first { it.buffer != null }

            vm.setPresenceModeOverride(PresenceMode.CUSTOM)
            advanceUntilIdle()
            assertEquals(setOf(MessageKind.JOIN, MessageKind.QUIT), vm.state.value.conversationPresence.overrideCustomKinds)

            vm.togglePresenceCustomKind(MessageKind.QUIT)
            advanceUntilIdle()
            assertEquals(
                setOf(MessageKind.JOIN),
                vm.state
                    .first { it.conversationPresence.overrideCustomKinds == setOf(MessageKind.JOIN) }
                    .conversationPresence.effectiveCustomKinds,
            )

            settings.settings.value = Settings(presenceMode = PresenceMode.CUSTOM, customPresenceKinds = setOf(MessageKind.PART))
            assertEquals(
                setOf(MessageKind.JOIN),
                vm.state
                    .first { it.conversationPresence.globalCustomKinds == setOf(MessageKind.PART) }
                    .conversationPresence.effectiveCustomKinds,
            )
            vm.setPresenceModeOverride(null)
            assertEquals(
                setOf(MessageKind.PART),
                vm.state
                    .first { it.conversationPresence.override == null }
                    .conversationPresence.effectiveCustomKinds,
            )
            vm.setPresenceModeOverride(PresenceMode.CUSTOM)
            assertEquals(
                setOf(MessageKind.JOIN),
                vm.state
                    .first { it.conversationPresence.override == PresenceMode.CUSTOM }
                    .conversationPresence.effectiveCustomKinds,
            )
        }

    @Test
    fun `history sync inherits global then persists and clears an explicit override`() =
        runTest {
            val settings = FakeSettingsRepository()
            val buffers = FakeBufferRepository(channel)
            val vm =
                viewModel(
                    channel,
                    FakeConnectionManager(network.id),
                    buffers = buffers,
                    settings = settings,
                )
            vm.state.first { it.buffer != null }

            settings.settings.value = Settings(historySyncMode = HistorySyncMode.AGGRESSIVE)
            assertEquals(
                HistorySyncMode.AGGRESSIVE,
                vm.state
                    .first { it.conversationHistorySync.global == HistorySyncMode.AGGRESSIVE }
                    .conversationHistorySync.effective,
            )

            vm.setHistorySyncModeOverride(HistorySyncMode.BALANCED)
            advanceUntilIdle()
            assertEquals(listOf(channel.id to HistorySyncMode.BALANCED), buffers.historySyncWrites)
            assertEquals(
                HistorySyncMode.BALANCED,
                vm.state
                    .first { it.conversationHistorySync.override != null }
                    .conversationHistorySync.effective,
            )

            settings.settings.value = Settings(historySyncMode = HistorySyncMode.LAZY)
            assertEquals(
                HistorySyncMode.BALANCED,
                vm.state
                    .first { it.conversationHistorySync.global == HistorySyncMode.LAZY }
                    .conversationHistorySync.effective,
            )

            vm.setHistorySyncModeOverride(null)
            advanceUntilIdle()
            assertEquals(
                HistorySyncMode.LAZY,
                vm.state
                    .first { it.conversationHistorySync.override == null }
                    .conversationHistorySync.effective,
            )
        }

    @Test
    fun `history sync write failure uses canonical id without optimistic state`() =
        runTest {
            val buffers = FakeBufferRepository(channel, routeId = query.id).apply { historySyncWriteResult = false }
            val vm =
                viewModel(
                    channel,
                    FakeConnectionManager(network.id),
                    routeBufferId = query.id,
                    buffers = buffers,
                )
            vm.state.first { it.buffer?.id == channel.id }

            vm.setHistorySyncModeOverride(HistorySyncMode.LAZY)
            advanceUntilIdle()

            assertEquals(listOf(channel.id to HistorySyncMode.LAZY), buffers.historySyncWrites)
            assertNull(vm.state.value.conversationHistorySync.override)
            assertEquals(
                ChatUiEvent.HistorySyncModeWriteFailed,
                vm.uiEvents
                    .first()
                    .single()
                    .value,
            )
        }

    @Test
    fun historicalQuoteWaitsForRoomThenTracksLateArrivalAndRedaction() =
        runTest(dispatcher) {
            val retained = message(channel.id, "retained", "first", "alice", 41)
            val late = message(channel.id, "late", "second", "bob", 42)
            val otherRoom = message(query.id, "not this room", late.msgid, "bob", 43).copy(dedupKey = "other-room")
            val dao = db.messageDao()
            dao.insertAll(listOf(retained, otherRoom))
            val release = CompletableDeferred<Unit>()
            val messages =
                object : MessageRepository by FakeMessageRepository() {
                    override fun observeReplyTarget(
                        bufferId: Long,
                        eventId: Long?,
                        msgid: String?,
                    ): Flow<MessageEntity?> =
                        flow {
                            release.await()
                            emitAll(dao.observeReplyTarget(bufferId, eventId, msgid))
                        }
                }
            val vm = viewModel(channel, FakeConnectionManager(network.id), messages = messages)
            try {
                vm.entryPreparationReady.first { it }
                val existing = vm.replyPreview(ReplyTarget(retained.msgid, retained.id))
                val missing = vm.replyPreview(ReplyTarget(msgid = late.msgid))
                val seen = mutableListOf<ReplyPreviewState>()
                backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { existing.collect { seen += it } }
                backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { missing.collect() }
                runCurrent()
                assertEquals(listOf(ReplyPreviewState.Loading), seen)
                assertEquals(ReplyPreviewState.Loading, missing.value)

                release.complete(Unit)
                runCurrent()
                assertEquals(listOf(ReplyPreviewState.Loading, ReplyPreviewData("alice", "retained")), seen)
                assertEquals(ReplyPreviewState.Unavailable, missing.value)

                dao.insertAll(listOf(late))
                runCurrent()
                assertEquals(ReplyPreviewData("bob", "late"), missing.value)
                dao.update(late.copy(kind = MessageKind.REDACTED, text = "Message deleted"))
                runCurrent()
                assertEquals(ReplyPreviewData("bob", "Message deleted"), missing.value)
                dao.deleteById(late.id)
                runCurrent()
                assertEquals(ReplyPreviewState.Unavailable, missing.value)
            } finally {
                vm.viewModelScope.cancel()
            }
        }

    @Test
    fun `selecting reply primes its preview before the parent has a server msgid`() =
        runTest {
            val manager = FakeConnectionManager(network.id)
            val vm = viewModel(channel, manager)
            vm.state.first { it.buffer != null }
            val parent = message(channel.id, "original text", msgid = null, sender = "alice", id = 41)
            val target = ReplyTarget(eventId = parent.id)
            assertEquals(ReplyPreviewState.Loading, vm.replyPreview(target).value)

            vm.setReply(parent)

            assertEquals(ReplyPreviewData("alice", "original text"), vm.replyPreview(target).value)
        }

    @Test
    fun `first outgoing quote uses the promoted or redacted parent rather than the selected snapshot`() =
        runTest {
            val parent = message(channel.id, "before edit", msgid = null, sender = "alice", id = 41)
            val manager = FakeConnectionManager(network.id)
            val vm = viewModel(channel, manager)
            vm.state.first { it.buffer != null }
            vm.composerDraft.first { it.hydrated }
            val promoted = parent.copy(msgid = "confirmed", text = "after edit")
            val target = ReplyTarget(promoted.msgid, promoted.id)

            vm.setReply(parent)
            vm.saveDraft("first")
            manager.resolvedReply = promoted
            vm.submit("first", {}, {}).join()
            assertEquals(ReplyPreviewData("alice", "after edit"), vm.replyPreview(target).value)

            vm.setReply(promoted)
            vm.saveDraft("second")
            manager.resolvedReply = promoted.copy(kind = MessageKind.REDACTED, text = "Message deleted")
            vm.submit("second", {}, {}).join()
            assertEquals(ReplyPreviewData("alice", "Message deleted"), vm.replyPreview(target).value)
        }

    @Test
    fun `reply warns when loaded channel roster excludes sender without clearing selection`() =
        runTest {
            val manager = FakeConnectionManager(network.id).apply { rosterStates.value = mapOf(channel.id to RosterLoadState.LOADED) }
            val buffers = FakeBufferRepository(channel)
            val prefs = FakeReplyPrefs(ReplyConfig(visibleChannelPrefix = true))
            val vm = viewModel(channel, manager, buffers = buffers, replyPrefs = prefs)
            vm.state.first { it.buffer != null }
            vm.replyConfig.first { it.visibleChannelPrefix }
            val parent = message(channel.id, "parent", msgid = "parent-1", sender = "alice", id = 88)

            vm.setReply(parent)
            runCurrent()

            val state = vm.state.first { it.replyTo?.id == parent.id && it.replySenderNotInChannel }
            assertEquals(parent, state.replyTo)

            buffers.memberNicks.value = listOf("ALICE")
            vm.setReply(parent)
            runCurrent()

            assertFalse(vm.state.value.replySenderNotInChannel)
            assertTrue(manager.memberRequests.isEmpty())
        }

    @Test
    fun `reply without roster check keeps its draft and skips member lookup`() =
        runTest {
            val manager =
                FakeConnectionManager(network.id).apply {
                    rosterStates.value = mapOf(channel.id to RosterLoadState.LOADED)
                }
            val buffers = FakeBufferRepository(channel)
            val vm =
                viewModel(
                    channel,
                    manager,
                    buffers = buffers,
                    replyPrefs = FakeReplyPrefs(ReplyConfig(visibleChannelPrefix = true)),
                )
            vm.state.first { it.buffer != null }
            vm.composerDraft.first { it.hydrated }
            vm.replyConfig.first { it.visibleChannelPrefix }
            val memberNickObservations = buffers.memberNickObservations
            val parent = message(channel.id, "parent", msgid = "parent-1", sender = "Alice/discord", id = 88)
            vm.saveDraft("answer")

            vm.setReply(parent, checkRoster = false)
            advanceUntilIdle()

            val state = vm.state.value
            assertEquals(parent, state.replyTo)
            assertFalse(state.replySenderNotInChannel)
            assertEquals(
                ReplyPreviewData("Alice/discord", "parent"),
                vm.replyPreview(ReplyTarget(msgid = "parent-1", eventId = 88)).value,
            )
            assertEquals("answer", db.composerDraftDao().byRoom(channel.id)?.text)
            assertEquals(parent.id, db.composerDraftDao().byRoom(channel.id)?.replyToEventId)
            assertEquals(memberNickObservations, buffers.memberNickObservations)
        }

    @Test
    fun `reply does not warn for unknown or non-loaded roster or later roster load`() =
        runTest {
            val manager = FakeConnectionManager(network.id)
            val vm =
                viewModel(
                    channel,
                    manager,
                    replyPrefs = FakeReplyPrefs(ReplyConfig(visibleChannelPrefix = true)),
                )
            vm.state.first { it.buffer != null }
            vm.replyConfig.first { it.visibleChannelPrefix }

            val parent = message(channel.id, "parent", msgid = "parent-1", sender = "alice", id = 88)
            vm.setReply(parent)
            runCurrent()
            manager.rosterStates.value = mapOf(channel.id to RosterLoadState.NOT_LOADED)
            vm.setReply(parent)
            runCurrent()
            manager.rosterStates.value = mapOf(channel.id to RosterLoadState.LOADED)
            runCurrent()

            assertFalse(vm.state.value.replySenderNotInChannel)
            assertTrue(manager.memberRequests.isEmpty())
        }

    @Test
    fun `reply does not warn when prefix disabled or buffer is query or message is self`() =
        runTest {
            val channelManager = FakeConnectionManager(network.id).apply { rosterStates.value = mapOf(channel.id to RosterLoadState.LOADED) }
            val disabled = viewModel(channel, channelManager)
            disabled.state.first { it.buffer != null }
            disabled.setReply(message(channel.id, "parent", msgid = "parent-1", sender = "alice", id = 88))

            val queryManager = FakeConnectionManager(network.id).apply { rosterStates.value = mapOf(query.id to RosterLoadState.LOADED) }
            val queryVm =
                viewModel(
                    query,
                    queryManager,
                    replyPrefs = FakeReplyPrefs(ReplyConfig(visibleChannelPrefix = true)),
                )
            queryVm.state.first { it.buffer != null }
            queryVm.replyConfig.first { it.visibleChannelPrefix }
            queryVm.setReply(message(query.id, "parent", msgid = "parent-2", sender = "alice", id = 89))

            val selfVm =
                viewModel(
                    channel,
                    channelManager,
                    replyPrefs = FakeReplyPrefs(ReplyConfig(visibleChannelPrefix = true)),
                )
            selfVm.state.first { it.buffer != null }
            selfVm.replyConfig.first { it.visibleChannelPrefix }
            selfVm.setReply(
                message(channel.id, "parent", msgid = "parent-3", sender = "me", id = 90).copy(isSelf = true),
            )
            runCurrent()

            assertFalse(disabled.state.value.replySenderNotInChannel)
            assertFalse(queryVm.state.value.replySenderNotInChannel)
            assertFalse(selfVm.state.value.replySenderNotInChannel)
        }

    @Test
    fun `cancel and replacement clear and suppress stale reply warning`() =
        runTest {
            val manager = FakeConnectionManager(network.id).apply { rosterStates.value = mapOf(channel.id to RosterLoadState.LOADED) }
            val buffers = FakeBufferRepository(channel).apply { memberNicks.value = listOf("bob") }
            val vm =
                viewModel(
                    channel,
                    manager,
                    buffers = buffers,
                    replyPrefs = FakeReplyPrefs(ReplyConfig(visibleChannelPrefix = true)),
                )
            vm.state.first { it.buffer != null }
            vm.replyConfig.first { it.visibleChannelPrefix }
            val absent = message(channel.id, "old", msgid = "parent-1", sender = "alice", id = 88)
            val present = message(channel.id, "new", msgid = "parent-2", sender = "bob", id = 89)

            vm.setReply(absent)
            runCurrent()
            assertTrue(vm.state.value.replySenderNotInChannel)
            vm.setReply(null)
            runCurrent()
            assertFalse(vm.state.value.replySenderNotInChannel)

            vm.setReply(absent)
            vm.setReply(null)
            runCurrent()
            assertFalse(vm.state.value.replySenderNotInChannel)

            vm.setReply(absent)
            vm.setReply(present)
            runCurrent()

            val state = vm.state.first { it.replyTo?.id == present.id }
            assertEquals(present, state.replyTo)
            assertFalse(state.replySenderNotInChannel)
        }

    @Test
    fun `msg from a channel sends only to the query without channel context`() =
        runTest {
            val manager = FakeConnectionManager(network.id)
            val vm = viewModel(channel, manager)
            vm.state.first { it.buffer != null }
            val opened = CompletableDeferred<Long>()
            vm.saveDraft("/msg alice hello there")

            vm.submit("/msg alice hello there", { opened.complete(it) }, singleRowLabel = "unused-label")
            val openedBuffer = opened.await()

            assertEquals(listOf(SentMessage(query.id, "hello there", replyTo = null)), manager.messages)
            assertNull(manager.lastSingleRowLabel)
            assertEquals(query.id, openedBuffer)
        }

    @Test
    fun `canceled accepted msg clears its draft without opening the query`() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            lateinit var submission: kotlinx.coroutines.Job
            val manager = FakeConnectionManager(network.id, sendGate = gate, onAccepted = { submission.cancel() })
            val vm = viewModel(channel, manager)
            vm.state.first { it.buffer != null }
            val raw = "/msg alice hello"
            vm.saveDraft(raw)
            val opened = CompletableDeferred<Long>()
            submission = vm.submit(raw, { opened.complete(it) })
            manager.messageStarted.await()
            gate.complete(Unit)
            submission.join()

            assertEquals(listOf(SentMessage(query.id, "hello", replyTo = null)), manager.messages)
            assertFalse(opened.isCompleted)
            assertEquals("", vm.composerDraft.value.text)
            assertNull(db.composerDraftDao().byRoom(channel.id))
        }

    @Test
    fun `moderation commands are ignored outside channel buffers`() =
        runTest {
            val manager = FakeConnectionManager(network.id)
            val vm = viewModel(query, manager)
            vm.state.first { it.buffer != null }

            vm.submit("/kick alice", {}, {})
            vm.submit("/ban alice", {}, {})
            vm.submit("/op", {}, {})
            vm.submit("/deop alice", {}, {})
            advanceUntilIdle()

            assertTrue(manager.commandOrigins.isEmpty())
        }

    @Test
    fun `channel commands use wire target instead of collision-safe internal name`() =
        runTest {
            val transport = RecordingTransport()
            val client = testClient(transport)
            client.start()
            // Advancing virtual time here would fire the client's watchdog and close the transport.
            runCurrent()
            transport.sent.clear()
            val collisionRoom =
                channel.copy(
                    name = "#room\u0000account:stable",
                    displayName = "!WireRoom",
                )
            val vm =
                viewModel(
                    collisionRoom,
                    FakeConnectionManager(network.id, client = client),
                )
            vm.state.first { it.buffer != null }

            vm.submit("/topic reviewed topic", {}, {})
            vm.setMemberMode("alice", 'o', grant = true)
            vm.kick("bob", "reason")
            vm.ban("carol")
            runCurrent()

            val commands = transport.sent.map { IrcMessage.parse(it) }
            assertEquals(listOf("TOPIC", "MODE", "KICK", "MODE"), commands.map { it.command })
            assertTrue(commands.all { it.params.firstOrNull() == "!WireRoom" })
            assertTrue(transport.sent.none { '\u0000' in it })
            client.stop()
            runCurrent()
        }

    @Test
    fun `join opens its first channel after the buffer appears`() =
        runTest {
            val manager = FakeConnectionManager(network.id)
            val buffers = FakeBufferRepository(channel)
            val opened = mutableListOf<Long>()
            val vm = viewModel(channel, manager, buffers = buffers)
            vm.state.first { it.buffer != null }

            vm.submit("/join #new,#other", opened::add)
            runCurrent()
            assertTrue(opened.isEmpty())
            buffers.chatList.value =
                listOf(
                    ChatListRow(
                        bufferId = 42,
                        networkId = network.id,
                        networkName = network.name,
                        displayName = "#new",
                        type = BufferType.CHANNEL,
                        pinned = false,
                        muted = false,
                        lastMessageText = null,
                        lastMessageSender = null,
                        lastMessageTime = null,
                        unreadCount = 0,
                        mentionCount = 0,
                    ),
                )
            runCurrent()

            assertEquals(listOf(Triple(network.id, "#new,#other", null)), manager.joins)
            assertEquals(listOf(42L), opened)
        }

    /** #51: the composer's new first-class commands, checked on the wire rather than at the parser. */
    @Test
    fun `new slash commands reach the wire with buffer-derived targets`() =
        runTest {
            val transport = RecordingTransport()
            val client = testClient(transport)
            client.start()
            runCurrent()
            transport.sent.clear()
            val manager = FakeConnectionManager(network.id, client = client)
            val vm = viewModel(channel, manager)
            vm.state.first { it.buffer != null }

            vm.submit("/mode +m", {}, {})
            vm.submit("/mode #other +o alice", {}, {})
            vm.submit("/notice #chan heads up", {}, {})
            vm.submit("/invite bob", {}, {})
            vm.submit("/knock #secret let me in", {}, {})
            vm.submit("/setname Ada Lovelace", {}, {})
            vm.submit("/motd", {}, {})
            vm.submit("/raw LINKS", {}, {})
            runCurrent()

            val sent = transport.sent.map { IrcMessage.parse(it) }
            assertEquals(
                listOf("MODE", "MODE", "NOTICE", "INVITE", "KNOCK", "SETNAME", "MOTD", "LINKS"),
                sent.map { it.command },
            )
            // An omitted target resolves to this conversation; an explicit one is respected.
            assertEquals(listOf(channel.ircTarget, "+m"), sent[0].params)
            assertEquals(listOf("#other", "+o", "alice"), sent[1].params)
            assertEquals(listOf("#chan", "heads up"), sent[2].params)
            assertEquals(listOf("bob", channel.ircTarget), sent[3].params)
            assertEquals(listOf("#secret", "let me in"), sent[4].params)
            assertEquals(listOf("Ada Lovelace"), sent[5].params)
            assertEquals(emptyList<String>(), sent[6].params)
            assertTrue(manager.commandOrigins.all { it.first == channel.id })
            assertEquals(sent.map { it.command }, manager.commandOrigins.map { it.second.command })

            client.stop()
            runCurrent()
        }

    @Test
    fun `operator commands use services for self grant and MODE for revocation or other nicks`() =
        runTest {
            val manager = FakeConnectionManager(network.id, state = IrcClientState.Ready("LiveNick", emptySet(), emptyMap()))
            val room = channel.copy(name = "#chan\u0000collision", displayName = "#WireChan")
            val vm = viewModel(room, manager)
            vm.state.first { it.buffer != null }

            listOf("/op", "/op livenick", "/deop", "/op alice", "/deop bob").forEach { vm.submit(it, {}, {}).join() }

            assertEquals(
                listOf(
                    "PRIVMSG ChanServ :OP #WireChan",
                    "PRIVMSG ChanServ :OP #WireChan",
                    "MODE #WireChan -o LiveNick",
                    "MODE #WireChan +o alice",
                    "MODE #WireChan -o bob",
                ),
                manager.commandOrigins.map { (_, message) -> message.serialize() },
            )
        }

    @Test
    fun `outgoing invite reports replay-safe chat feedback`() =
        runTest {
            val manager = FakeConnectionManager(network.id, inviteAccepted = true)
            val vm = viewModel(channel, manager)
            vm.state.first { it.buffer != null }
            var accepted: Boolean? = null
            val destination = JoinedChannelRow(channel.id, network.id, channel.displayName)

            vm.inviteToChannel(destination, "alice") { accepted = it }.join()

            assertEquals(listOf(channel.id to "alice"), manager.invites)
            assertEquals(true, accepted)
            assertEquals(
                ChatUiEvent.InviteRequestSent("alice", channel.displayName),
                vm.uiEvents.value
                    .single()
                    .value,
            )
        }

    @Test
    fun `whois remains sheet only instead of using command feedback path`() =
        runTest {
            val manager = FakeConnectionManager(network.id)
            val vm = viewModel(channel, manager)
            vm.state.first { it.buffer != null }

            vm.submit("/whois alice", {}, {})
            advanceUntilIdle()

            assertEquals("alice", vm.nickSheet.value?.nick)
            assertTrue(manager.commandOrigins.isEmpty())
        }

    @Test
    fun reopened_nick_sheet_waits_for_prior_unlabeled_whois_to_finish() =
        runTest {
            val transport = RecordingTransport()
            val client = testClient(transport)
            client.start()
            runCurrent()
            transport.feed(":srv CAP * LS :message-tags")
            transport.feed(":srv CAP me ACK :message-tags")
            transport.feed(":srv 001 me :Welcome")
            runCurrent()
            assertTrue(client.state.value is IrcClientState.Ready)

            val vm = viewModel(channel, FakeConnectionManager(network.id, client = client))
            vm.state.first { it.buffer != null }
            vm.openNickSheet("alice")
            runCurrent()
            assertEquals(1, transport.sent.count { it == "WHOIS alice" })

            vm.dismissNickSheet()
            vm.openNickSheet("alice")
            runCurrent()
            assertEquals(1, transport.sent.count { it == "WHOIS alice" })

            transport.feed(":srv 335 me alice :old bot result")
            transport.feed(":srv 318 me alice :End of WHOIS")
            runCurrent()
            assertEquals(2, transport.sent.count { it == "WHOIS alice" })
            assertNull(vm.nickSheet.value?.whois)

            transport.feed(":srv 311 me alice user host * :Fresh identity")
            transport.feed(":srv 335 me alice :fresh bot result")
            transport.feed(":srv 318 me alice :End of WHOIS")
            runCurrent()
            assertEquals(
                "Fresh identity",
                vm.nickSheet.value
                    ?.details
                    ?.realname,
            )
            assertEquals(
                true,
                vm.nickSheet.value
                    ?.details
                    ?.isBot,
            )

            client.stop()
            runCurrent()
            assertNull(vm.nickSheet.value?.whois)
        }

    @Test
    fun `profile follows a verified account across NICK and never adds either nickname`() =
        runTest {
            val transport = RecordingTransport()
            val client = testClient(transport)
            client.start()
            runCurrent()
            transport.feed(":srv CAP * LS :message-tags account-tag")
            transport.feed(":srv CAP me ACK :message-tags account-tag")
            transport.feed(":srv 001 me :Welcome")
            runCurrent()
            val manager = FakeConnectionManager(network.id, state = client.state.value, client = client)
            val gate = CompletableDeferred<Unit>()
            val settings = FakeSettingsRepository().apply { accountStore.gate = gate }
            val vm = viewModel(channel, manager, settings = settings)
            vm.state.first { it.buffer != null }
            db.userDao().upsert(UserEntity(networkId = network.id, nick = "before", account = "wrong"))
            val account = NickFoolTarget.Account("LoginID", network.id)

            suspend fun openProfile(nick: String): NickFoolState {
                vm.openNickSheet(nick)
                runCurrent()
                assertEquals("WHOIS $nick", transport.sent.last { it.startsWith("WHOIS ") })
                transport.feed(":srv 330 me $nick LoginID :is logged in as")
                runCurrent()
                assertNull(vm.nickSheet.value?.fool)
                transport.feed(":srv 318 me $nick :End of WHOIS")
                return checkNotNull(vm.nickSheet.first { it?.fool != null }?.fool)
            }

            try {
                val add = openProfile("Before")
                assertEquals(account, add.target)
                assertNull(add.preferences)
                vm.toggleFool(add)
                vm.toggleFool(add)
                val pendingState = vm.nickSheet.value?.fool
                assertTrue(pendingState?.saving == true)
                assertEquals(1, settings.accountStore.writes)
                gate.complete(Unit)
                val member = checkNotNull(vm.nickSheet.first { it?.fool?.run { preferences != null && !saving } == true }?.fool)
                assertEquals(mapOf(network.id to mapOf("LoginID" to FoolPreferences())), settings.settings.value.foolAccounts)
                vm.editFool(member)
                vm.updateFoolPreferences(member.target) { it.copy(visibility = FoolsMode.HIDE) }
                vm.updateFoolPreferences(member.target) { it.copy(notifyMentions = true) }
                val saved = FoolPreferences(FoolsMode.HIDE, notifyMentions = true)
                vm.nickSheet.first { it?.fool?.preferences == saved }

                transport.feed(":Before!u@host NICK :After")
                val remove = openProfile("After")
                assertEquals(account, remove.target)
                assertEquals(saved, remove.preferences)
                vm.toggleFool(member)
                vm.updateFoolPreferences(member.target) { FoolPreferences() }
                val accountPreferences = settings.settings.value.foolAccounts[network.id]
                assertEquals(saved, accountPreferences?.get("LoginID"))
                manager.replaceClient(null)
                vm.toggleFool(remove)
                assertEquals(1, settings.accountStore.writes)
                manager.replaceClient(client)
                vm.toggleFool(openProfile("After"))
                vm.nickSheet.first { it?.fool?.run { preferences == null && !saving } == true }
                val current = settings.settings.value
                assertTrue(current.foolAccounts.isEmpty())
                assertTrue(settings.foolMutations.isEmpty())
            } finally {
                vm.dismissNickSheet()
                client.stop()
            }
        }

    @Test
    fun `mismatched and incomplete WHOIS never promote cached profile accounts to fools`() =
        runTest {
            val transport = RecordingTransport()
            val client = testClient(transport)
            client.start()
            runCurrent()
            transport.feed(":srv CAP * LS :message-tags batch labeled-response account-tag")
            transport.feed(":srv CAP me ACK :message-tags batch labeled-response account-tag")
            transport.feed(":srv 001 me :Welcome")
            runCurrent()
            val settings = FakeSettingsRepository()
            val vm = viewModel(channel, FakeConnectionManager(network.id, state = client.state.value, client = client), settings = settings)
            vm.state.first { it.buffer != null }
            db.userDao().upsert(UserEntity(networkId = network.id, nick = "alice", account = "cached"))
            try {
                for (response in listOf("330 me other OtherLogin :logged in", "330 me alice * :not logged in", "330 me alice LoginID :logged in")) {
                    vm.openNickSheet("Alice")
                    vm.nickSheet.first { it?.cached?.account == "cached" }
                    assertNull(vm.nickSheet.value?.fool)
                    val request = IrcMessage.parse(transport.sent.last { it.endsWith("WHOIS Alice") })
                    val label = checkNotNull(request.tags["label"])
                    transport.feed("@label=$label :srv BATCH +reply labeled-response")
                    transport.feed("@batch=reply :srv $response")
                    if ("LoginID" !in response) transport.feed("@batch=reply :srv 318 me alice :End of WHOIS")
                    transport.feed(":srv BATCH -reply")
                    val fallback = checkNotNull(vm.nickSheet.first { it?.fool != null }?.fool)
                    assertTrue(fallback.target is NickFoolTarget.Nickname)
                    vm.toggleFool(fallback)
                }
                assertEquals(listOf("Alice", "Alice", "Alice"), settings.foolMutations.map { it.nick })
                val current = settings.settings.value
                assertTrue(current.foolAccounts.isEmpty())
            } finally {
                vm.dismissNickSheet()
                client.stop()
            }
        }

    @Test
    fun private_note_uses_fresh_labeled_whois_for_the_current_nick_sheet() =
        runTest {
            val nick = "[Alice]"
            val requests = Channel<String>(Channel.UNLIMITED)
            val transport =
                RecordingTransport { line ->
                    val message = IrcMessage.parse(line)
                    if (message.command == "WHOIS") requests.send(requireNotNull(message.tags["label"]))
                }

            suspend fun reply(
                label: String,
                vararg numerics: String,
            ) {
                transport.feed("@label=$label :srv BATCH +reply labeled-response")
                for (numeric in numerics) transport.feed("@batch=reply :srv $numeric")
                transport.feed(":srv BATCH -reply")
            }

            val client = testClient(transport)
            client.start()
            runCurrent()
            transport.feed(":srv CAP * LS :message-tags batch labeled-response")
            transport.feed(":srv CAP me ACK :message-tags batch labeled-response")
            transport.feed(":srv 001 me :Welcome")
            runCurrent()
            assertTrue(client.hasCap("labeled-response"))

            val persistedNick = IrcIdentityRules().normalize(nick)
            db.networkIdentityDao().upsert(NetworkIdentityEntity(network.id, caseMapping = "rfc1459"))
            db.userDao().upsert(UserEntity(networkId = network.id, nick = persistedNick, account = "cachedAccount"))
            val vm = viewModel(channel, FakeConnectionManager(network.id, client = client))
            vm.state.first { it.buffer != null }
            vm.openNickSheet(nick)
            vm.nickSheet.first { it?.cached?.account == "cachedAccount" }
            val end = "318 me [ALICE] :End of WHOIS"
            reply(requests.receive(), "330 me [ALICE] profileAccount :is logged in as", end)
            vm.nickSheet.first { it?.whois?.account == "profileAccount" }
            val resolved = vm.nickSheet.first { it?.fool != null }?.fool
            assertTrue(resolved?.target is NickFoolTarget.Nickname)
            transport.feed(":srv 005 me CASEMAPPING=ascii :are supported by this server")
            runCurrent()

            val current = async { vm.privateNoteTarget(nick) }
            val currentLabel = requests.receive()
            assertFalse(current.isCompleted)
            reply(currentLabel, "330 me [ALICE] newAccount :is logged in as", end)
            assertEquals(NickNoteKey(network.id, NickNoteKind.ACCOUNT, "newAccount"), current.await()?.key)

            val nicknameKey = NickNoteKey(network.id, NickNoteKind.NICKNAME, "[alice]")
            for (numerics in listOf(
                arrayOf("330 me {ALICE} wrongNick :is logged in as", end),
                arrayOf("330 me [ALICE] missingEnd :is logged in as", "318 me {ALICE} :End of WHOIS"),
                arrayOf("330 me [ALICE] :invalid account", end),
                arrayOf("330 me [ALICE] * :is logged in as", end),
                arrayOf("330 me [ALICE] rejected :is logged in as", "401 me [ALICE] :No such nick", end),
                emptyArray(),
            )) {
                val unverified = async { vm.privateNoteTarget(nick) }
                reply(requests.receive(), *numerics)
                assertEquals(nicknameKey, unverified.await()?.key)
            }
            assertNull(vm.privateNoteTarget("[alice]"))

            val timedOut = async { vm.privateNoteTarget(nick) }
            requests.receive()
            assertEquals(nicknameKey, timedOut.await()?.key)

            val previous = async { vm.privateNoteTarget(nick) }
            val previousLabel = requests.receive()
            vm.dismissNickSheet()
            vm.openNickSheet(nick)
            reply(previousLabel, "330 me [ALICE] previousSession :is logged in as", end)
            assertNull(previous.await())
            reply(requests.receive(), end)

            var cancelledCallerContinued = false
            val cancelled =
                launch {
                    vm.privateNoteTarget(nick)
                    cancelledCallerContinued = true
                }
            requests.receive()
            cancelled.cancelAndJoin()
            assertFalse(cancelledCallerContinued)

            val disconnected = async { vm.privateNoteTarget(nick) }
            requests.receive()
            db.networkIdentityDao().upsert(NetworkIdentityEntity(network.id, caseMapping = "ascii"))
            client.stop()
            assertEquals(nicknameKey, disconnected.await()?.key)
            assertEquals(nicknameKey, vm.privateNoteTarget(nick)?.key)
        }

    @Test
    fun `nick sheet without IRC details keeps raw identity and cancels cached lookup`() =
        runTest {
            val manager = FakeConnectionManager(network.id, state = IrcClientState.Disconnected)
            val buffers = FakeBufferRepository(channel)
            val vm = viewModel(channel, manager, buffers = buffers)
            vm.state.first { it.buffer != null }
            val rawNick = "Alice/discord"
            db.userDao().upsert(
                UserEntity(
                    networkId = network.id,
                    nick = IrcIdentityRules().normalize(rawNick),
                    account = "old",
                ),
            )
            vm.openNickSheet(rawNick)
            vm.nickSheet.first { it?.cached?.account == "old" }
            runCurrent()
            val clientRequests = manager.clientForCalls
            val memberRequests = manager.memberRequests.size
            val memberObservations = buffers.memberObservations

            vm.openNickSheet(rawNick, loadIrcDetails = false)

            assertEquals(rawNick, vm.nickSheet.value?.nick)
            assertNull(vm.nickSheet.value?.cached)
            assertEquals(clientRequests, manager.clientForCalls)
            db.userDao().upsert(
                UserEntity(
                    networkId = network.id,
                    nick = IrcIdentityRules().normalize(rawNick),
                    account = "new",
                ),
            )
            advanceUntilIdle()
            val relay = checkNotNull(vm.nickSheet.value)
            assertEquals(rawNick, relay.nick)
            assertNull(relay.cached)
            assertNull(relay.whois)
            assertTrue(relay.fool?.target is NickFoolTarget.Nickname)
            assertEquals(clientRequests, manager.clientForCalls)
            assertEquals(memberRequests, manager.memberRequests.size)
            assertEquals(memberObservations, buffers.memberObservations)
            assertNull(vm.privateNoteTarget(rawNick))
            assertFalse(isPrivateNoteNick("#channel", IrcIdentityRules()))
        }

    @Test
    fun `ctcp wraps its request in the delimiter`() =
        runTest {
            val transport = RecordingTransport()
            val client = testClient(transport)
            client.start()
            runCurrent()
            transport.sent.clear()
            val vm = viewModel(channel, FakeConnectionManager(network.id, client = client))
            vm.state.first { it.buffer != null }

            vm.submit("/ctcp alice PING 12345", {}, {})
            runCurrent()

            val sent = IrcMessage.parse(transport.sent.single())
            assertEquals("PRIVMSG", sent.command)
            assertEquals(listOf("alice", "PING 12345"), sent.params)

            client.stop()
            runCurrent()
        }

    /** Regression for the dropped-key bug: `/join #chan key` must carry the key to JOIN. */
    @Test
    fun `join forwards channel keys to the connection manager`() =
        runTest {
            val manager = FakeConnectionManager(network.id)
            val vm = viewModel(channel, manager)
            vm.state.first { it.buffer != null }

            vm.submit("/join #keyed hunter2", {}, {})
            vm.submit("/join #a,#b key-a,key-b", {}, {})
            vm.submit("/join #plain", {}, {})
            advanceUntilIdle()

            assertEquals(
                listOf(
                    Triple(network.id, "#keyed", "hunter2"),
                    Triple(network.id, "#a,#b", "key-a,key-b"),
                    Triple(network.id, "#plain", null),
                ),
                manager.joins,
            )
        }

    @Test
    fun sojuCommandsNeverBecomeRawOrMembershipCommandsOnDirectChats() =
        runTest {
            val manager = FakeConnectionManager(network.id)
            val vm = viewModel(channel, manager)
            vm.state.first { it.buffer != null }

            vm.submit("/detach", {}).join()
            vm.submit("/attach #room", {}).join()

            assertTrue(manager.commandOrigins.isEmpty())
            assertTrue(manager.parts.isEmpty())
            assertTrue(manager.joins.isEmpty())
            assertTrue(vm.uiEvents.value.any { it.value == ChatUiEvent.InvalidCommand })
        }

    @Test
    fun `part sends detach and free-text reasons and honors advertised channel targets`() =
        runTest {
            val transport = RecordingTransport()
            val client = testClient(transport)
            client.start()
            try {
                runCurrent()
                val ready = IrcClientState.Ready("me", emptySet(), mapOf("CHANTYPES" to "#+!"))
                val manager = FakeConnectionManager(network.id, state = ready, client = client)
                val vm = viewModel(channel, manager)
                vm.state.first { it.buffer != null }
                transport.sent.clear()

                listOf(
                    "/part",
                    "/part detach",
                    "/part :detach",
                    "/part #other :detach",
                    "/part +other detach",
                    "/leave !other,+other",
                    "/part see you later",
                    "/part &other is not a channel here",
                    "/part :+other is a reason",
                ).forEach { vm.submit(it, {}).join() }

                assertEquals(
                    listOf(
                        "PART #room",
                        "PART #room detach",
                        "PART #room detach",
                        "PART #other detach",
                        "PART +other detach",
                        "PART !other,+other",
                        "PART #room :see you later",
                        "PART #room :&other is not a channel here",
                        "PART #room :+other is a reason",
                    ),
                    transport.sent,
                )
            } finally {
                client.stop()
                runCurrent()
            }
        }

    @Test
    fun `part in a query stays a no-op while the server buffer sends raw PART`() =
        runTest {
            val server =
                BufferEntity(
                    networkId = network.id,
                    name = "*",
                    displayName = "test",
                    type = BufferType.SERVER,
                ).let { it.copy(id = db.bufferDao().insert(it)) }
            val transport = RecordingTransport()
            val client = testClient(transport)
            client.start()
            try {
                runCurrent()
                val manager = FakeConnectionManager(network.id, client = client)
                val queryVm = viewModel(query, manager)
                val serverVm = viewModel(server, manager)
                queryVm.state.first { it.buffer != null }
                serverVm.state.first { it.buffer != null }
                serverVm.composerDraft.first { it.hydrated }
                transport.sent.clear()

                queryVm.submit("/part detach", {}).join()
                queryVm.submit("/part #room :detach", {}).join()
                val raw = "/part #room :see you"
                serverVm.saveDraft(raw)
                serverVm.submit(raw, {}).join()

                assertEquals(listOf("PART #room :see you"), transport.sent)
            } finally {
                client.stop()
                runCurrent()
            }
        }

    @Test
    fun `hop parts the current channel then rejoins it`() =
        runTest {
            val manager = FakeConnectionManager(network.id)
            val vm = viewModel(channel, manager)
            vm.state.first { it.buffer != null }

            vm.submit("/hop brb", {}, {})
            advanceUntilIdle()

            assertEquals(listOf(channel.id to "brb"), manager.parts)
            assertEquals(listOf(Triple(network.id, channel.ircTarget, null)), manager.joins)
        }

    @Test
    fun `hop outside a channel does nothing`() =
        runTest {
            val manager = FakeConnectionManager(network.id)
            val vm = viewModel(query, manager)
            vm.state.first { it.buffer != null }

            vm.submit("/hop", {}, {})
            advanceUntilIdle()

            assertTrue(manager.parts.isEmpty())
            assertTrue(manager.joins.isEmpty())
        }

    @Test
    fun `server buffer invalid raw command surfaces snackbar without sending`() =
        runTest {
            val server =
                BufferEntity(
                    networkId = network.id,
                    name = "*",
                    displayName = "test",
                    type = BufferType.SERVER,
                ).let { it.copy(id = db.bufferDao().insert(it)) }
            val manager = FakeConnectionManager(network.id)
            val vm = viewModel(server, manager)
            vm.state.first { it.buffer != null }

            vm.submit("/", {}, {})
            advanceUntilIdle()

            assertEquals(
                ChatUiEvent.InvalidCommand,
                vm.uiEvents.value
                    .single()
                    .value,
            )
            assertTrue(manager.sentLines.isEmpty())
        }

    @Test
    fun `server buffer keeps refused raw WHOIS draft and clears it after retry`() =
        runTest {
            val server =
                BufferEntity(
                    networkId = network.id,
                    name = "*",
                    displayName = "test",
                    type = BufferType.SERVER,
                ).let { it.copy(id = db.bufferDao().insert(it)) }
            val transport = RecordingTransport()
            val client = testClient(transport)
            client.start()
            try {
                runCurrent()
                transport.feed(":srv CAP * LS :")
                transport.feed(":srv 001 me :Welcome")
                client.state.first { it is IrcClientState.Ready }
                val vm = viewModel(server, FakeConnectionManager(network.id, client = client))
                vm.state.first { it.buffer != null }
                vm.composerDraft.first { it.hydrated }
                val command = "WHOIS alice"
                assertTrue(client.sendIfConnected(IrcMessage.parse(command)))
                vm.saveDraft(command)

                vm.submit(command, {}, {}).join()
                assertEquals(command, vm.composerDraft.value.text)
                assertEquals(
                    ChatUiEvent.SendDropped,
                    vm.uiEvents.value
                        .single()
                        .value,
                )
                assertEquals(1, transport.sent.count { it == command })

                transport.feed(":srv 318 me alice :End of WHOIS")
                runCurrent()
                vm.submit(command, {}, {}).join()
                assertEquals("", vm.composerDraft.value.text)
                assertEquals(2, transport.sent.count { it == command })
            } finally {
                client.stop()
                runCurrent()
            }
        }

    /**
     * Search can open the console, and the SERVER raw-send branch put its text on the wire as an IRC
     * command — `sasl set-plain ... <secret>` unredacted. It is a PRIVMSG surface like any chat.
     */
    @Test
    fun `bouncer console composer sends a message instead of a raw wire line`() =
        runTest {
            db.networkDao().update(network.copy(role = NetworkRole.BOUNCER_ROOT))
            val console =
                BufferEntity(
                    networkId = network.id,
                    name = "bouncerserv",
                    displayName = "BouncerServ",
                    type = BufferType.SERVER,
                ).let { it.copy(id = db.bufferDao().insert(it)) }
            val manager = FakeConnectionManager(network.id)
            val vm = viewModel(console, manager)
            vm.state.first { it.buffer != null }
            val command = "network status"
            vm.saveDraft(command)

            vm.submit(command, {}, {}).join()

            assertTrue(manager.sentLines.isEmpty())
            assertEquals(listOf(SentMessage(console.id, command, null)), manager.messages)
        }

    /** soju answers CHATHISTORY for the console, so its transcript is fetchable after a reinstall. */
    @Test
    fun `bouncer console reports history as available`() =
        runTest {
            val console =
                BufferEntity(
                    networkId = network.id,
                    name = "bouncerserv",
                    displayName = "BouncerServ",
                    type = BufferType.SERVER,
                ).let { it.copy(id = db.bufferDao().insert(it)) }
            val ready =
                HistoryAvailability.Ready(
                    setOf(HistoryReferenceType.TIMESTAMP),
                    50,
                )
            val vm =
                viewModel(
                    console,
                    FakeConnectionManager(network.id, client = testClient(), historyAvailability = ready),
                )
            vm.state.first { it.buffer != null }

            assertEquals(ready, vm.historyAvailability.first { it != HistoryAvailability.NegotiatingOrOffline })
        }

    @Test
    fun `visible ready chat does not launch redundant history reconciliation`() =
        runTest {
            val history = FakeHistoryResyncController()
            val manager = FakeConnectionManager(network.id, client = testClient())
            val vm = viewModel(channel, manager, history)
            vm.state.first { it.buffer != null }

            vm.onResume()
            vm.onResume()
            advanceUntilIdle()

            assertTrue(history.reconciledBuffers.isEmpty())
        }

    @Test
    fun `entry readiness distinguishes active catchup from settled or offline startup`() {
        val ready =
            io.github.trevarj.motd.service.ConnectionActivitySnapshot(
                states = mapOf(network.id to IrcClientState.Ready("me", emptySet(), emptyMap())),
            )
        val catchingUp = ready.copy(historyCatchUpPending = setOf(network.id))
        val connecting =
            io.github.trevarj.motd.service.ConnectionActivitySnapshot(
                states = mapOf(network.id to IrcClientState.Connecting),
            )
        val retrying =
            io.github.trevarj.motd.service.ConnectionActivitySnapshot(
                states = mapOf(network.id to IrcClientState.Failed("retry", fatal = false)),
                progressing = mapOf(network.id to true),
            )
        val terminal =
            io.github.trevarj.motd.service.ConnectionActivitySnapshot(
                states = mapOf(network.id to IrcClientState.Failed("fatal", fatal = true)),
            )
        val offline =
            io.github.trevarj.motd.service.ConnectionActivitySnapshot(
                initializationComplete = true,
            )

        assertFalse(entryHistoryReady(catchingUp, network.id))
        assertTrue(entryHistoryReady(ready, network.id))
        assertFalse(entryHistoryReady(connecting, network.id))
        assertFalse(entryHistoryReady(retrying, network.id))
        assertTrue(entryHistoryReady(terminal, network.id))
        assertTrue(entryHistoryReady(offline, network.id))
    }

    @Test
    fun `viewport read marker advances only while chat destination is resumed`() =
        runTest {
            val manager = FakeConnectionManager(network.id)
            val vm = viewModel(channel, manager)
            vm.state.first { it.buffer != null }
            val anchor = TimelineAnchor(serverTime = 500, eventId = 5)

            vm.markRead(anchor)
            advanceUntilIdle()
            vm.onResume()
            vm.markRead(anchor)
            advanceUntilIdle()
            vm.onPause()
            vm.markRead(TimelineAnchor(serverTime = 600, eventId = 6))
            advanceUntilIdle()

            assertEquals(listOf(channel.id to anchor), manager.readMarkers)
        }

    @Test
    fun `leaving the chat does not cancel a read marker waiting for the writer`() =
        runTest {
            val manager = FakeConnectionManager(network.id).apply { markReadGate = CompletableDeferred() }
            val vm = viewModel(channel, manager)
            vm.state.first { it.buffer != null }
            vm.onResume()
            val anchor = TimelineAnchor(serverTime = 500, eventId = 5)

            vm.markRead(anchor)
            vm.onPause()
            vm.viewModelScope.cancel()
            checkNotNull(manager.markReadGate).complete(Unit)
            advanceUntilIdle()

            assertEquals(listOf(channel.id to anchor), manager.readMarkers)
        }

    @Test
    fun `timeline history status follows the current buffer`() =
        runTest {
            val history = FakeHistoryResyncController()
            val vm = viewModel(channel, FakeConnectionManager(network.id), history)
            val collector =
                backgroundScope.launch(StandardTestDispatcher(testScheduler)) {
                    vm.historySyncStatus.collect()
                }
            runCurrent()

            history.setSyncStatus(HistorySyncStatus.Partial("fixture"))
            runCurrent()

            assertEquals(HistorySyncStatus.Partial("fixture"), vm.historySyncStatus.value)
            collector.cancel()
        }

    @Test
    fun `manual history retry reconciles the current buffer through the coordinator`() =
        runTest {
            val history = FakeHistoryResyncController()
            val manager = FakeConnectionManager(network.id, client = testClient())
            val vm = viewModel(channel, manager, history)
            vm.state.first { it.buffer != null }

            vm.retryHistorySync()
            advanceUntilIdle()

            // The ordinary reconciliation entry point, so a tap collapses onto any in-flight pass
            // instead of opening a bespoke fetch beside it.
            assertEquals(listOf(channel.id), history.reconciledBuffers)
            assertEquals(listOf(channel.id), history.reconciledStatusOwners)
            assertTrue(history.pendingReconciledBuffers.isEmpty())
        }

    @Test
    fun `redirected history retry publishes to the canonical status consumer not the stale route`() =
        runTest {
            val canonical = channel.copy(id = 42)
            val history = FakeHistoryResyncController()
            val manager = FakeConnectionManager(network.id, client = testClient())
            val vm = viewModel(canonical, manager, history, routeBufferId = channel.id)
            val collector = backgroundScope.launch(StandardTestDispatcher(testScheduler)) { vm.historySyncStatus.collect() }
            try {
                vm.state.first { it.buffer?.id == canonical.id }
                runCurrent()
                history.setSyncStatus(HistorySyncStatus.Partial("canonical cause"))
                runCurrent()
                assertEquals(HistorySyncStatus.Partial("canonical cause"), vm.historySyncStatus.value)
                assertEquals(canonical.id, history.observedStatusOwners.last())
                vm.retryHistorySync()
                runCurrent()
                assertEquals(listOf(canonical.id), history.reconciledBuffers)
                assertEquals(listOf(canonical.id), history.reconciledStatusOwners)
            } finally {
                collector.cancel()
                vm.viewModelScope.cancel()
            }
        }

    @Test
    fun `manual history retry no-ops without a resolved buffer or a live client`() =
        runTest {
            val history = FakeHistoryResyncController()
            // Route points at a buffer the repository does not know: nothing to reconcile.
            val unresolved =
                viewModel(
                    channel,
                    FakeConnectionManager(network.id, client = testClient()),
                    history,
                    routeBufferId = channel.id + 999,
                    buffers = FakeBufferRepository(channel),
                )
            unresolved.retryHistorySync()
            advanceUntilIdle()

            assertTrue(history.reconciledBuffers.isEmpty())

            // Buffer resolved but the network has no socket: clientFor returns null.
            val offline = viewModel(channel, FakeConnectionManager(network.id), history)
            offline.state.first { it.buffer != null }
            offline.retryHistorySync()
            advanceUntilIdle()

            assertTrue(history.reconciledBuffers.isEmpty())
        }

    @Test
    fun `server buffer never performs automatic history reconciliation`() =
        runTest {
            val server =
                BufferEntity(
                    networkId = network.id,
                    name = "*",
                    displayName = "test",
                    type = BufferType.SERVER,
                ).let { it.copy(id = db.bufferDao().insert(it)) }
            val history = FakeHistoryResyncController()
            val manager = FakeConnectionManager(network.id, client = testClient())
            val vm = viewModel(server, manager, history)
            vm.state.first { it.buffer != null }

            vm.onResume()
            advanceUntilIdle()

            assertTrue(history.reconciledBuffers.isEmpty())
        }

    @Test
    fun `ready server buffer with a read anchor does not wait for ineligible history preparation`() =
        runTest {
            val server =
                BufferEntity(
                    networkId = network.id,
                    name = "*",
                    displayName = "test",
                    type = BufferType.SERVER,
                    localReadAnchorTime = 100,
                    localReadAnchorEventId = 10,
                ).let { it.copy(id = db.bufferDao().insert(it)) }
            val history = FakeHistoryResyncController()
            val vm =
                viewModel(
                    server,
                    FakeConnectionManager(network.id, client = testClient()),
                    history,
                )
            vm.state.first { it.buffer != null }
            vm.onResume()

            val target = checkNotNull(vm.initialTarget.first { it != null })

            assertEquals(100L, target.serverTime)
            assertTrue(history.reconciledBuffers.isEmpty())
        }

    @Test
    fun `stale redirect route uses canonical foreground buffer id`() =
        runTest {
            val canonical = channel.copy(id = 42)
            val foreground = FakeForegroundBufferTracker()
            val manager = FakeConnectionManager(network.id)
            val vm =
                viewModel(
                    buffer = canonical,
                    manager = manager,
                    routeBufferId = channel.id,
                    foreground = foreground,
                )
            vm.state.first { it.buffer != null }

            vm.onResume()
            advanceUntilIdle()

            assertEquals(canonical.id, foreground.foregroundBufferId.value)

            vm.onPause()
            advanceUntilIdle()

            assertEquals(null, foreground.foregroundBufferId.value)
        }

    @Test
    fun `read aloud toggle uses canonical room and leaving never reenables a session`() =
        runTest {
            val canonical = channel.copy(id = 42, name = "#canonical-reader")
            db.bufferDao().insert(canonical)
            val foreground = FakeForegroundBufferTracker()
            val reader = ReadAloudHarness(ApplicationProvider.getApplicationContext(), db, backgroundScope, foreground)
            val buffers = FakeBufferRepository(canonical, channel.id)
            val vm =
                viewModel(
                    canonical,
                    FakeConnectionManager(network.id),
                    routeBufferId = channel.id,
                    foreground = foreground,
                    buffers = buffers,
                    reader = reader.controller,
                )
            vm.state.first { it.buffer?.id == canonical.id }
            vm.onResume()
            runCurrent()
            vm.toggleReadAloud()
            runCurrent()
            assertTrue(vm.readAloudState.value.enabled)
            assertEquals(canonical.id, vm.readAloudState.value.roomId)
            vm.onPause()
            assertFalse(vm.readAloudState.value.enabled)
            vm.onResume()
            runCurrent()
            assertFalse(vm.readAloudState.value.enabled)
            vm.toggleReadAloud()
            runCurrent()
            buffers.update(query)
            runCurrent()
            assertFalse(vm.readAloudState.value.enabled)
        }

    @Test
    fun `stale redirect route edits canonical channel policy and watch without changing its sibling`() =
        runTest {
            val canonical = channel.copy(id = 42, muted = true)
            val clock = AppClock { testScheduler.currentTime }
            val notificationSettings =
                NotificationSettingsImpl(
                    scope = backgroundScope,
                    clock = clock,
                    onExpired = {},
                )
            val vm =
                viewModel(
                    buffer = canonical,
                    manager = FakeConnectionManager(network.id),
                    routeBufferId = channel.id,
                    notificationSettings = notificationSettings,
                    clock = clock,
                )
            vm.state.first { it.buffer != null }
            backgroundScope.launch { vm.channelNotifications.collect() }
            notificationSettings.setServer(canonical.networkId, NotificationMode.ALL)
            notificationSettings.startWatch(99, null)
            val sibling = notificationSettings.resolve(canonical.networkId, 99)

            vm.setChannelNotificationMode(NotificationMode.OFF).join()
            vm.startWatch(ChannelWatchDuration.FOREVER).join()
            runCurrent()

            val watched = vm.channelNotifications.value
            assertEquals(NotificationMode.OFF, notificationSettings.resolve(canonical.networkId, canonical.id)?.mode)
            assertEquals(NotificationMode.OFF, watched.mode)
            assertEquals(NotificationMode.OFF, watched.channelOverride)
            assertEquals(NotificationScope.CHANNEL, watched.source)
            assertEquals(NotificationMode.ALL, watched.parentMode)
            assertEquals(canonical.id, watched.watch?.bufferId)
            assertTrue(watched.muted)
            assertNull(notificationSettings.resolve(canonical.networkId, channel.id)?.watch)
            assertEquals(NotificationScope.SERVER, notificationSettings.resolve(canonical.networkId, channel.id)?.source)

            vm.stopWatch().join()
            runCurrent()
            assertNull(vm.channelNotifications.value.watch)
            assertEquals(NotificationMode.OFF, vm.channelNotifications.value.mode)
            assertEquals(sibling, notificationSettings.resolve(canonical.networkId, 99))

            vm.setChannelNotificationMode(null).join()
            runCurrent()
            assertEquals(NotificationMode.ALL, vm.channelNotifications.value.mode)
            assertEquals(NotificationScope.SERVER, vm.channelNotifications.value.source)
            assertNull(vm.channelNotifications.value.channelOverride)
            assertTrue(vm.channelNotifications.value.muted)
            assertEquals(sibling, notificationSettings.resolve(canonical.networkId, 99))
            assertTrue(vm.uiEvents.value.isEmpty())
        }

    @Test
    fun `failed expiry save does not leave the chat watch indicator active`() =
        runTest {
            val clock = AppClock { testScheduler.currentTime }
            var failSave = false
            val settings =
                NotificationSettingsImpl(
                    scope = backgroundScope,
                    clock = clock,
                    onExpired = {},
                    save = { if (failSave) throw java.io.IOException("disk full") },
                )
            val vm =
                viewModel(
                    buffer = channel,
                    manager = FakeConnectionManager(network.id),
                    notificationSettings = settings,
                    clock = clock,
                )
            vm.state.first { it.buffer != null }
            backgroundScope.launch { vm.channelNotifications.collect() }
            vm.startWatch(ChannelWatchDuration.MIN_15)
            runCurrent()
            assertEquals(
                channel.id,
                vm.channelNotifications.value.watch
                    ?.bufferId,
            )
            assertEquals(15, vm.channelNotifications.value.minutesLeft)
            val persisted = settings.state.value
            failSave = true

            advanceTimeBy(checkNotNull(ChannelWatchDuration.MIN_15.millis))
            runCurrent()

            assertEquals(persisted, settings.state.value)
            assertNull(vm.channelNotifications.value.watch)
            assertEquals(NotificationMode.MENTIONS, vm.channelNotifications.value.mode)
        }

    @Test
    fun `failed notification writes queue feedback and preserve the known policy and sibling watches`() =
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
            notificationSettings.setChannel(channel.id, NotificationMode.OFF)
            notificationSettings.startWatch(channel.id, null)
            notificationSettings.startWatch(99, null)
            val vm =
                viewModel(
                    channel,
                    FakeConnectionManager(network.id),
                    notificationSettings = notificationSettings,
                    clock = clock,
                )
            vm.state.first { it.buffer != null }
            backgroundScope.launch { vm.channelNotifications.collect() }
            runCurrent()
            val before = vm.channelNotifications.value
            val persisted = notificationSettings.state.value
            failSave = true

            vm.setChannelNotificationMode(NotificationMode.ALL).join()
            vm.startWatch(ChannelWatchDuration.MIN_15).join()
            vm.stopWatch().join()
            runCurrent()

            assertEquals(persisted, notificationSettings.state.value)
            assertEquals(before, vm.channelNotifications.value)
            assertEquals(List(3) { ChatUiEvent.NotificationSettingsWriteFailed }, vm.uiEvents.value.map { it.value })
            val first = vm.uiEvents.value.first()
            vm.acknowledgeUiEvent(first.id)
            assertEquals(List(2) { ChatUiEvent.NotificationSettingsWriteFailed }, vm.uiEvents.value.map { it.value })
        }

    @Test
    fun `notification exceptions report failure but cancellation does not enqueue feedback`() =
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
            val vm = viewModel(channel, FakeConnectionManager(network.id), notificationSettings = notificationSettings)
            vm.state.first { it.buffer != null }
            vm.setChannelNotificationMode(NotificationMode.OFF).join()
            assertEquals(listOf(ChatUiEvent.NotificationSettingsWriteFailed), vm.uiEvents.value.map { it.value })

            failure = CancellationException("leaving screen")
            val start = vm.startWatch(ChannelWatchDuration.FOREVER)
            start.join()
            val stop = vm.stopWatch()
            stop.join()
            assertTrue(start.isCancelled)
            assertTrue(stop.isCancelled)
            assertEquals(listOf(ChatUiEvent.NotificationSettingsWriteFailed), vm.uiEvents.value.map { it.value })
        }

    @Test
    fun `reaction uses urgent history reconciliation to promote the msgid`() =
        runTest {
            val messages = FakeMessageRepository()
            val history =
                FakeHistoryResyncController { attempt ->
                    if (attempt == 1) messages.msgid.value = "server-parent"
                }
            val manager =
                FakeConnectionManager(
                    networkId = network.id,
                    state = IrcClientState.Ready("me", setOf("message-tags"), emptyMap()),
                    client = testClient(),
                )
            val vm = viewModel(channel, manager, history, messages)
            vm.state.first { it.buffer != null }
            val pending =
                message(
                    bufferId = channel.id,
                    text = "pending parent",
                    msgid = null,
                    sender = "me",
                    id = 42,
                )

            vm.react(pending, "👍")
            advanceUntilIdle()

            assertEquals(listOf(channel.id), history.pendingReconciledBuffers)
            assertTrue(history.reconciledBuffers.isEmpty())
            assertEquals(listOf(SentReaction(channel.id, "server-parent", "👍")), manager.reactions)
        }

    @Test
    fun `reaction allows urgent history to finish a serialized wire wait`() =
        runTest {
            val messages = FakeMessageRepository()
            val history =
                FakeHistoryResyncController { attempt ->
                    if (attempt == 1) {
                        delay(35_000)
                        messages.msgid.value = "delayed-server-parent"
                    }
                }
            val manager =
                FakeConnectionManager(
                    networkId = network.id,
                    state = IrcClientState.Ready("me", setOf("message-tags"), emptyMap()),
                    client = testClient(),
                )
            val vm = viewModel(channel, manager, history, messages)
            vm.state.first { it.buffer != null }

            vm.react(
                message(
                    bufferId = channel.id,
                    text = "pending behind history",
                    msgid = null,
                    sender = "me",
                    id = 44,
                ),
                "👍",
            )
            advanceUntilIdle()

            assertEquals(listOf(channel.id), history.pendingReconciledBuffers)
            assertEquals(
                listOf(SentReaction(channel.id, "delayed-server-parent", "👍")),
                manager.reactions,
            )
        }

    @Test
    fun `reaction uses fast msgid without waiting for slow history`() =
        runTest {
            val messages =
                FakeMessageRepository().apply {
                    msgid.value = "fast-server-parent"
                }
            val history =
                FakeHistoryResyncController {
                    awaitCancellation()
                }
            val manager =
                FakeConnectionManager(
                    networkId = network.id,
                    state = IrcClientState.Ready("me", setOf("message-tags"), emptyMap()),
                    client = testClient(),
                )
            val vm = viewModel(channel, manager, history, messages)
            vm.state.first { it.buffer != null }

            vm.react(
                message(
                    bufferId = channel.id,
                    text = "fast parent",
                    msgid = null,
                    sender = "me",
                    id = 43,
                ),
                "👍",
            )
            advanceUntilIdle()

            assertEquals(
                listOf(SentReaction(channel.id, "fast-server-parent", "👍")),
                manager.reactions,
            )
        }

    @Test
    fun `reaction failures enqueue typed replay-safe events`() =
        runTest {
            val blocked = viewModel(channel, FakeConnectionManager(network.id))
            blocked.state.first { it.buffer != null }
            blocked.react(message(channel.id, "confirmed", "m1", "alice"), "👍")
            advanceUntilIdle()
            assertEquals(
                ChatUiEvent.ReactionBlocked,
                blocked.uiEvents.value
                    .single()
                    .value,
            )

            val unconfirmed =
                viewModel(
                    channel,
                    FakeConnectionManager(
                        networkId = network.id,
                        state = IrcClientState.Ready("me", setOf("message-tags"), emptyMap()),
                    ),
                )
            unconfirmed.state.first { it.buffer != null }
            unconfirmed.react(message(channel.id, "pending", null, "me", id = 91), "👍")
            advanceUntilIdle()
            assertEquals(
                ChatUiEvent.ReactionTargetUnavailable,
                unconfirmed.uiEvents.value
                    .single()
                    .value,
            )

            val sendFailure =
                viewModel(
                    channel,
                    FakeConnectionManager(
                        networkId = network.id,
                        state = IrcClientState.Ready("me", setOf("message-tags"), emptyMap()),
                        reactionError = true,
                    ),
                )
            sendFailure.state.first { it.buffer != null }
            sendFailure.react(message(channel.id, "confirmed", "m2", "alice"), "👍")
            advanceUntilIdle()
            assertEquals(
                ChatUiEvent.ReactionSendFailed,
                sendFailure.uiEvents.value
                    .single()
                    .value,
            )
        }

    @Test
    fun `redaction sends canonical target and reports rejected writes`() =
        runTest {
            val acceptedManager = FakeConnectionManager(network.id, redactionAccepted = true)
            val accepted = viewModel(channel, acceptedManager)
            accepted.state.first { it.buffer != null }
            accepted.redact(message(channel.id, "delete me", "m1", "alice"))
            advanceUntilIdle()
            assertEquals(listOf(channel.id to "m1"), acceptedManager.redactions)

            val rejected = viewModel(channel, FakeConnectionManager(network.id))
            rejected.state.first { it.buffer != null }
            rejected.redact(message(channel.id, "keep me", "m2", "alice"))
            advanceUntilIdle()
            assertEquals(
                ChatUiEvent.RedactionSendFailed,
                rejected.uiEvents.value
                    .single()
                    .value,
            )
        }

    @Test
    fun `retry preserves failed row when no replacement is accepted`() =
        runTest {
            val messages = FakeMessageRepository()
            val manager = FakeConnectionManager(network.id, retryAccepted = false)
            val vm = viewModel(channel, manager, messages = messages)
            vm.state.first { it.buffer != null }
            val failed = message(channel.id, "try again", null, "me", id = 77).copy(failed = true)

            vm.retry(failed)
            advanceUntilIdle()

            assertTrue(messages.deletedIds.isEmpty())
            assertTrue(manager.messages.isEmpty())
            assertEquals(
                ChatUiEvent.SendRejected,
                vm.uiEvents.value
                    .single()
                    .value,
            )
        }

    @Test
    fun retainedLinksPageThroughEmptyBatchAndDropConcealedOrDeletedRows() =
        runTest(dispatcher) {
            val url = "https://example.test/repeated"
            val actionUrl = "ircs://irc.example/room"
            val repeat = message(channel.id, "$url `https://example.test/code` $url", null, "alice", 101).copy(timelineOrder = 5, normalizedActor = "alice")
            val dimmed =
                message(channel.id, actionUrl, null, "dimmed", 170)
                    .copy(timelineOrder = 4, kind = MessageKind.ACTION, normalizedActor = "dimmed")
            val concealed =
                listOf("blurred", "collapsed", "hidden", "renamed").mapIndexed { index, sender ->
                    message(channel.id, "https://example.test/$sender", null, sender, 171L + index)
                        .copy(timelineOrder = index.toLong(), normalizedActor = sender, senderAccount = "LoginID".takeIf { sender == "renamed" })
                }
            val newer =
                List(64) { index ->
                    message(channel.id, "ordinary text", null, "alice", 200L + index)
                        .copy(timelineOrder = 10L + index)
                }
            db.messageDao().insertAll(
                newer + concealed + listOf(repeat, dimmed, message(query.id, "https://example.test/other", null, "bob", 500)),
            )
            val settings =
                FakeSettingsRepository().apply {
                    this.settings.value =
                        Settings(
                            fools = setOf("dimmed", "blurred", "collapsed", "hidden"),
                            foolAccounts = mapOf(network.id to mapOf("LoginID" to FoolPreferences(FoolsMode.BLUR))),
                            foolPreferences =
                                mapOf(
                                    "blurred" to FoolPreferences(FoolsMode.BLUR),
                                    "collapsed" to FoolPreferences(FoolsMode.COLLAPSE),
                                    "hidden" to FoolPreferences(FoolsMode.HIDE),
                                ),
                        )
                }
            val buffers = FakeBufferRepository(channel)
            val vm = viewModel(channel, FakeConnectionManager(network.id), settings = settings, buffers = buffers)
            try {
                vm.state.first { it.buffer != null }
                assertNull(vm.conversationLinks.value)
                vm.openConversationLinks()
                val first = vm.conversationLinks.filterNotNull().first { !it.loading }
                assertTrue(first.hasMore)
                assertTrue(first.occurrences.isEmpty())
                runCurrent()
                assertEquals(first, vm.conversationLinks.value)

                vm.loadOlderConversationLinks()
                val older = vm.conversationLinks.filterNotNull().first { !it.loading && !it.hasMore }
                assertEquals(listOf(url, url, actionUrl), older.occurrences.map { it.url })
                assertEquals(listOf(101L to 0, 101L to 1, 170L to 0), older.occurrences.map { it.eventId to it.urlIndex })

                val selected = older.occurrences[1]
                val observed = mutableListOf<ConversationLinksState>()
                backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                    vm.conversationLinks.filterNotNull().collect { observed += it }
                }
                db.messageDao().insertAll(listOf(message(query.id, "https://example.test/unrelated", null, "bob", 501)))
                val fresh = message(channel.id, "https://example.test/fresh", null, "bob", 300).copy(timelineOrder = 100)
                val backfill = message(channel.id, "https://example.test/backfill", null, "bob", 301).copy(timelineOrder = -1)
                db.messageDao().insertAll(
                    listOf(
                        message(channel.id, "more ordinary text", null, "bob", 302).copy(timelineOrder = 101),
                        fresh,
                        backfill,
                    ),
                )
                val refreshed = vm.conversationLinks.filterNotNull().first { it.occurrences.firstOrNull()?.eventId == fresh.id }
                assertTrue(refreshed.hasMore)
                assertTrue(observed.isNotEmpty())
                assertTrue(observed.all { selected in it.occurrences })
                assertEquals(listOf(fresh.id, repeat.id, repeat.id, dimmed.id), refreshed.occurrences.map { it.eventId })

                db.messageDao().update(repeat.copy(ircFormattedText = "$url `$url`"))
                val edited = vm.conversationLinks.filterNotNull().first { selected !in it.occurrences }
                assertEquals(listOf(fresh.id to 0, repeat.id to 0, dimmed.id to 0), edited.occurrences.map { it.eventId to it.urlIndex })

                settings.settings.value =
                    settings.settings.value.copy(
                        fools = settings.settings.value.fools + "alice",
                        foolPreferences = settings.settings.value.foolPreferences + ("alice" to FoolPreferences(FoolsMode.COLLAPSE)),
                    )
                val filtered = vm.conversationLinks.filterNotNull().first { state -> state.occurrences.none { it.eventId == repeat.id } }
                assertEquals(listOf(fresh.id, dimmed.id), filtered.occurrences.map { it.eventId })

                db.messageDao().deleteById(dimmed.id)
                val afterDelete = vm.conversationLinks.filterNotNull().first { state -> state.occurrences.none { it.eventId == dimmed.id } }
                assertEquals(listOf(fresh.id), afterDelete.occurrences.map { it.eventId })
                assertTrue(afterDelete.hasMore)
                vm.loadOlderConversationLinks()
                val exhausted = vm.conversationLinks.filterNotNull().first { !it.loading && !it.hasMore }
                assertEquals(listOf(fresh.id, backfill.id), exhausted.occurrences.map { it.eventId })

                buffers.update(query)
                vm.conversationLinks.first { it == null }
                vm.loadOlderConversationLinks()
                assertNull(vm.conversationLinks.value)
            } finally {
                vm.viewModelScope.cancel()
            }
        }

    @Test
    fun replyReturnTracksCanonicalEventAndPixelOffsetAcrossInsertAndCoalescence() =
        runTest(dispatcher) {
            val parent = message(channel.id, "parent", null, "alice", 31).copy(serverTime = 100)
            val origin = message(channel.id, "same", null, "alice", 42).copy(serverTime = 200)
            val winner = message(channel.id, "same", "merged", "alice", 52).copy(serverTime = 250)
            db.messageDao().insertAll(listOf(origin, parent))
            val manager = FakeConnectionManager(network.id, state = IrcClientState.Disconnected)
            val vm = viewModel(channel, manager, messages = seamRepository())
            try {
                vm.state.first { it.buffer != null }
                vm.onInitialPositionHandled()
                val calls = manager.clientForCalls
                val before = ChatReturnAnchor(channel.id, origin.id, 37)
                vm.jumpToRepliedMessage(ReplyTarget(eventId = parent.id), before)
                val target = vm.jumpTarget.filterNotNull().first()
                assertNull(vm.returnAnchor.first())
                vm.onJumpHandled(target.requestToken)
                assertEquals(before, vm.returnAnchor.first())
                db.messageDao().insertAll(listOf(winner, message(channel.id, "new", null, "bob", 61).copy(serverTime = 300)))
                db.canonicalTimelineDao().upsertEventRedirect(EventRedirectEntity(origin.id, winner.id))
                db.messageDao().deleteById(origin.id)
                val canonical = vm.returnAnchor.filterNotNull().first()
                assertEquals(before.copy(eventId = winner.id), canonical)
                vm.returnToPosition(canonical)
                val back = vm.jumpTarget.filterNotNull().first()
                assertEquals(1, back.index)
                assertEquals(winner.id, back.expectedEventId)
                assertEquals(37, back.offset)
                assertTrue(positionTargetMatches(back, winner))
                assertFalse(positionTargetMatches(back, origin))
                vm.onJumpHandled(back.requestToken)
                assertNull(vm.returnAnchor.first())
                assertEquals(calls, manager.clientForCalls)
            } finally {
                vm.viewModelScope.cancel()
            }
        }

    @Test
    fun prunedOriginAndRoomChangesCannotReturnToAnotherEvent() =
        runTest(dispatcher) {
            val parent = message(channel.id, "parent", null, "alice", 31)
            val origin = message(channel.id, "repeat", null, "alice", 42)
            val sibling = message(channel.id, "repeat", null, "alice", 43)
            db.messageDao().insertAll(listOf(origin, sibling, parent))
            val buffers = FakeBufferRepository(channel)
            val vm = viewModel(channel, FakeConnectionManager(network.id), messages = seamRepository(), buffers = buffers)
            try {
                vm.state.first { it.buffer != null }
                vm.onInitialPositionHandled()

                suspend fun jumpFrom(id: Long): ChatReturnAnchor {
                    val before = ChatReturnAnchor(channel.id, id, 11)
                    vm.jumpToRepliedMessage(ReplyTarget(eventId = parent.id), before)
                    vm.onJumpHandled(
                        vm.jumpTarget
                            .filterNotNull()
                            .first()
                            .requestToken,
                    )
                    assertEquals(before, vm.returnAnchor.first())
                    return before
                }
                val first = jumpFrom(origin.id)
                db.messageDao().deleteById(origin.id)
                assertNull(vm.returnAnchor.first())
                vm.returnToPosition(first)
                assertFalse(vm.hasPendingJump)
                val second = jumpFrom(sibling.id)
                buffers.update(query)
                vm.state.first { it.buffer?.id == query.id }
                assertNull(vm.returnAnchor.first())
                vm.returnToPosition(second)
                assertFalse(vm.hasPendingJump)
            } finally {
                vm.viewModelScope.cancel()
            }
        }

    @Test
    fun galleryJumpsAcrossSourceKindsAndDateWithoutRequestingHistory() =
        runTest(dispatcher) {
            val date = java.time.LocalDate.of(2026, 3, 8)
            val start = date.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
            val photo = message(channel.id, "https://files.test/photo.png https://files.test/manual.pdf", null, "alice", 31).copy(serverTime = start, timelineOrder = 20)
            val voice = message(channel.id, "[voice 0:05 audio/ogg] https://files.test/recording", null, "alice", 42).copy(serverTime = start, timelineOrder = 10)
            val dcc = message(channel.id, "DCC file offer", null, "alice", 52).copy(serverTime = start, kind = MessageKind.DCC_TRANSFER)
            db.messageDao().insertAll(listOf(photo, voice, dcc))
            val offer =
                DccTransferEntity(
                    networkId = network.id,
                    timelineEventId = dcc.id,
                    offerKey = "fixture",
                    direction = DccDirection.INCOMING,
                    protocol = DccTransferProtocol.SEND,
                    peerNick = "alice",
                    normalizedPeer = "alice",
                    filename = "../secret/report.csv",
                    displayFilename = "report.csv",
                    address = "192.0.2.1",
                    addressKind = DccAddressKind.IPV4_DOTTED,
                    port = 9000,
                    sizeBytes = 120,
                    token = "private",
                    state = DccTransferState.OFFERED,
                    createdAt = 1,
                    expiresAt = null,
                    updatedAt = 1,
                )
            db.dccTransferDao().insertIgnore(offer)
            db.dccTransferDao().insertIgnore(offer.copy(timelineEventId = null, offerKey = "orphan", displayFilename = "orphan.csv"))
            val fallback = FakeMessageRepository()
            val messages =
                object : MessageRepository by fallback {
                    override fun observeReplyTarget(
                        bufferId: Long,
                        eventId: Long?,
                        msgid: String?,
                    ) = db.messageDao().observeReplyTarget(bufferId, eventId, msgid)
                }
            val manager = FakeConnectionManager(network.id, state = IrcClientState.Disconnected)
            val vm = viewModel(channel, manager, messages = messages)
            try {
                vm.state.first { it.buffer != null }
                vm.onInitialPositionHandled()
                val calls = manager.clientForCalls
                for ((event, index, kind) in listOf(Triple(photo, 0, GalleryKind.MEDIA), Triple(photo, 1, GalleryKind.FILES), Triple(dcc, 0, GalleryKind.FILES), Triple(voice, 0, GalleryKind.MEDIA))) {
                    vm.openConversationLinks()
                    val rows =
                        vm.conversationLinks
                            .filterNotNull()
                            .first { !it.loading }
                            .occurrences
                    assertEquals(4, rows.size)
                    val occurrence = rows.single { it.eventId == event.id && it.urlIndex == index }
                    assertEquals(kind, occurrence.kind)
                    if (event == dcc) {
                        assertNull(occurrence.url)
                        assertEquals("report.csv", occurrence.displayFilename)
                    }
                    val origin = ChatReturnAnchor(channel.id, if (event == voice) photo.id else voice.id, 23)
                    vm.jumpToConversationLink(occurrence, origin)
                    val target = vm.jumpTarget.filterNotNull().first()
                    assertEquals(event.id, target.highlightEventId)
                    assertTrue(positionTargetMatches(target, event))
                    vm.onJumpHandled(target.requestToken)
                    assertEquals(origin, vm.returnAnchor.first())
                }
                vm.openConversationLinks()
                vm.conversationLinks.filterNotNull().first { state -> state.occurrences.any { it.eventId == dcc.id } }
                db.messageDao().update(dcc.copy(kind = MessageKind.REDACTED))
                assertEquals("report.csv", db.dccTransferDao().observeDisplayFilename(dcc.id).first())
                val refreshed = vm.conversationLinks.filterNotNull().first { state -> !state.loading && state.occurrences.none { it.eventId == dcc.id } }
                assertEquals(3, refreshed.occurrences.size)
                vm.closeConversationLinks()
                val dateOrigin = ChatReturnAnchor(channel.id, photo.id, 41)
                vm.jumpToDate(date, dateOrigin)
                val target = vm.jumpTarget.filterNotNull().first()
                assertEquals(voice.id, target.highlightEventId)
                assertFalse(positionTargetMatches(target, photo))
                vm.onJumpHandled(target.requestToken)
                assertEquals(dateOrigin, vm.returnAnchor.first())
                vm.jumpToDate(date.minusDays(1), ChatReturnAnchor(channel.id, voice.id, 0))
                assertEquals(
                    ChatUiEvent.NoRetainedMessagesOnDate,
                    vm.uiEvents
                        .first { it.isNotEmpty() }
                        .single()
                        .value,
                )
                assertNull(vm.jumpTarget.value)
                assertEquals(dateOrigin, vm.returnAnchor.first())
                assertEquals(calls, manager.clientForCalls)
                assertTrue(fallback.requestedMsgids.isEmpty())
            } finally {
                vm.viewModelScope.cancel()
            }
        }

    @Test
    fun retainedLinkJumpUsesExactLocalEventAndNoWireFallback() =
        runTest(dispatcher) {
            val url = "https://example.test/repeated"
            val local = message(channel.id, "$url $url", null, "alice", 28).copy(timelineOrder = 10)
            val remoteId = message(channel.id, url, "server-msgid", "alice", 18).copy(timelineOrder = 20)
            db.messageDao().insertAll(listOf(local, remoteId))
            val manager = FakeConnectionManager(network.id, state = IrcClientState.Disconnected)
            val fallback = FakeMessageRepository()
            val exactReads = mutableListOf<Pair<Long?, String?>>()
            val messages =
                object : MessageRepository by fallback {
                    override fun observeReplyTarget(
                        bufferId: Long,
                        eventId: Long?,
                        msgid: String?,
                    ): Flow<MessageEntity?> {
                        assertEquals(channel.id, bufferId)
                        exactReads += eventId to msgid
                        return db.messageDao().observeReplyTarget(bufferId, eventId, msgid)
                    }
                }
            val vm = viewModel(channel, manager, messages = messages)
            try {
                vm.state.first { it.buffer != null }
                vm.onInitialPositionHandled()
                vm.openConversationLinks()
                val first = vm.conversationLinks.filterNotNull().first { !it.loading }
                val clientCalls = manager.clientForCalls
                vm.jumpToConversationLink(first.occurrences.single { it.eventId == local.id && it.urlIndex == 1 })
                assertNull(vm.conversationLinks.value)
                val target = vm.jumpTarget.filterNotNull().first()
                assertEquals(local.id, target.expectedEventId)
                assertEquals(local.id, target.highlightEventId)
                assertNull(target.expectedMsgid)
                assertEquals(1, target.index)
                assertTrue(positionTargetMatches(target, local))
                assertFalse(positionTargetMatches(target, local.copy(bufferId = query.id)))
                assertFalse(positionTargetMatches(target, local.copy(text = url)))
                vm.onJumpHandled(target.requestToken)

                vm.openConversationLinks()
                val second = vm.conversationLinks.filterNotNull().first { !it.loading }
                vm.jumpToConversationLink(second.occurrences.single { it.eventId == remoteId.id })
                val pending = vm.jumpTarget.filterNotNull().first()
                vm.reresolveJumpOnce(pending.requestToken)
                db.messageDao().update(remoteId.copy(kind = MessageKind.REDACTED))
                val events = vm.uiEvents.first { it.isNotEmpty() }
                val event = events.single().value
                assertEquals(ChatUiEvent.ConversationLinkUnavailable, event)
                assertFalse(event.hasRetryAction())
                assertNull(vm.jumpTarget.value)
                assertEquals(EntryPositionState.Settled, vm.entryState.value)
                assertTrue(fallback.requestedMsgids.isEmpty())
                assertTrue(exactReads.all { it.second == null })
                assertEquals(setOf(local.id, remoteId.id), exactReads.map { it.first }.toSet())
                assertEquals(clientCalls, manager.clientForCalls)
            } finally {
                vm.viewModelScope.cancel()
            }
        }

    @Test
    fun removedRetainedLinkReturnsOwnershipToUnpublishedEntry() =
        runTest(dispatcher) {
            retainedLinkJumpReturnsOwnershipToEntry(pause = false)
        }

    @Test
    fun pausingRetainedLinkJumpReturnsOwnershipToUnpublishedEntry() =
        runTest(dispatcher) {
            retainedLinkJumpReturnsOwnershipToEntry(pause = true)
        }

    @Test
    fun removedRetainedLinkRestoresPublishedEntryAfterIgnoringItsStaleCallbacks() =
        runTest(dispatcher) {
            retainedLinkJumpReturnsOwnershipToEntry(pause = false, entryPublished = true)
        }

    @Test
    fun completedRetainedLinkKeepsOwnershipAfterStaleInitialCallbacks() =
        runTest(dispatcher) {
            retainedLinkJumpReturnsOwnershipToEntry(pause = false, entryPublished = true, completesJump = true)
        }

    private suspend fun retainedLinkJumpReturnsOwnershipToEntry(
        pause: Boolean,
        entryPublished: Boolean = false,
        completesJump: Boolean = false,
    ) {
        val unread = message(channel.id, "first unread", "first", "alice", 28).copy(serverTime = 10, timelineOrder = 10)
        val link = message(channel.id, "https://example.test/link", null, "alice", 29).copy(serverTime = 20, timelineOrder = 20)
        db.messageDao().insertAll(listOf(unread, link))
        val entryCountStarted = CompletableDeferred<Unit>()
        val releaseEntryCount = CompletableDeferred<Unit>()
        val repository = FakeMessageRepository(events = listOf(unread), counts = MessageVisibilityReader(db))
        val messages =
            object : MessageRepository by repository {
                override suspend fun countNewerThan(
                    bufferId: Long,
                    serverTime: Long,
                    id: Long,
                    visibility: MessageVisibilitySpec,
                ): Int {
                    entryCountStarted.complete(Unit)
                    releaseEntryCount.await()
                    return repository.countNewerThan(bufferId, serverTime, id, visibility)
                }

                override fun observeReplyTarget(
                    bufferId: Long,
                    eventId: Long?,
                    msgid: String?,
                ): Flow<MessageEntity?> = db.messageDao().observeReplyTarget(bufferId, eventId, msgid)
            }
        val vm = viewModel(channel, FakeConnectionManager(network.id, state = IrcClientState.Disconnected), messages = messages)
        try {
            vm.state.first { it.buffer != null }
            vm.onResume()
            entryCountStarted.await()
            vm.openConversationLinks()
            val occurrence =
                vm.conversationLinks
                    .filterNotNull()
                    .first { !it.loading }
                    .occurrences
                    .single()
            val published =
                if (entryPublished) {
                    releaseEntryCount.complete(Unit)
                    vm.initialTarget
                        .filterNotNull()
                        .first()
                        .also { assertEquals(unread.id, it.expectedEventId) }
                } else {
                    assertFalse(vm.entryPreparationReady.value)
                    assertNull(vm.initialTarget.value)
                    null
                }
            assertEquals(EntryPositionState.Pending, vm.entryState.value)

            vm.jumpToConversationLink(occurrence)
            val explicitTarget = vm.jumpTarget.filterNotNull().first()
            assertEquals(link.id, explicitTarget.expectedEventId)
            assertNull(vm.initialTarget.value)
            if (published != null) {
                vm.onInitialPositionHandled()
                vm.onInitialPositionUnresolved()
                vm.reresolveInitialOnce(published).join()
                assertNull(vm.initialTarget.value)
                assertEquals(EntryPositionState.Pending, vm.entryState.value)
            }
            if (completesJump) {
                vm.onJumpHandled(checkNotNull(explicitTarget.requestToken))
                assertEquals(EntryPositionState.Settled, vm.entryState.value)
                vm.reresolveInitialOnce(checkNotNull(published)).join()
                assertNull(vm.initialTarget.value)
                assertNull(vm.jumpTarget.value)
                assertTrue(vm.uiEvents.value.isEmpty())
                return
            }
            if (pause) {
                vm.onPause()
                vm.onResume()
            } else {
                db.messageDao().deleteById(link.id)
                val events = vm.uiEvents.first { it.isNotEmpty() }
                assertEquals(ChatUiEvent.ConversationLinkUnavailable, events.single().value)
            }
            assertNull(vm.jumpTarget.value)
            assertEquals(EntryPositionState.Pending, vm.entryState.value)

            releaseEntryCount.complete(Unit)
            val target = vm.initialTarget.filterNotNull().first()
            assertEquals(unread.id, target.expectedEventId)
            assertEquals(if (pause) 1 else 0, target.index)
            assertTrue(vm.entryPreparationReady.value)
            assertEquals(EntryPositionState.Pending, vm.entryState.value)
            vm.onInitialPositionHandled()
            assertEquals(EntryPositionState.Settled, vm.entryState.value)
            if (pause) assertTrue(vm.uiEvents.value.isEmpty())
        } finally {
            vm.viewModelScope.cancel()
            releaseEntryCount.complete(Unit)
        }
    }

    @Test
    fun `reply jump failure queues exact retry and retry reissues opaque msgid`() =
        runTest {
            val messages = FakeMessageRepository()
            val vm = viewModel(channel, FakeConnectionManager(network.id), messages = messages)
            vm.state.first { it.buffer != null }
            vm.onInitialPositionHandled()
            val exact = "MiXeD/opaque=Reply"

            vm.jumpToRepliedMessage(ReplyTarget(msgid = exact))
            advanceUntilIdle()

            val queued = vm.uiEvents.value.single()
            val failure = queued.value as ChatUiEvent.ReplyJumpUnavailable
            assertEquals(exact, failure.request.msgid)
            vm.acknowledgeUiEvent(queued.id)
            assertTrue(vm.uiEvents.value.isEmpty())

            messages.resolvedByMsgid = message(channel.id, "parent", exact, "alice", id = 90)
            vm.retryReplyJump(failure.request)
            advanceUntilIdle()

            assertEquals(listOf(exact, exact), messages.requestedMsgids)
            assertEquals(exact, vm.jumpTarget.value?.expectedMsgid)
            assertEquals(90L, vm.jumpTarget.value?.expectedEventId)
        }

    @Test
    fun `local reply jump retries its event without a server msgid`() =
        runTest {
            val messages = FakeMessageRepository()
            val vm = viewModel(channel, FakeConnectionManager(network.id), messages = messages)
            vm.state.first { it.buffer != null }
            vm.onInitialPositionHandled()
            val target = ReplyTarget(eventId = 90)

            vm.jumpToRepliedMessage(target)
            advanceUntilIdle()
            val queued = vm.uiEvents.value.single()
            val failure = queued.value as ChatUiEvent.ReplyJumpUnavailable
            assertEquals(target, failure.request)
            vm.acknowledgeUiEvent(queued.id)

            messages.resolvedById = message(channel.id, "parent", msgid = null, sender = "alice", id = 90)
            vm.retryReplyJump(failure.request)
            advanceUntilIdle()

            assertEquals(90L, vm.jumpTarget.value?.expectedEventId)
            assertNull(vm.jumpTarget.value?.expectedMsgid)
            assertTrue(messages.requestedMsgids.isEmpty())
        }

    @Test
    fun `newer reply jump supersedes older target and ignores stale acknowledgment`() =
        runTest {
            val messages = FakeMessageRepository()
            val vm = viewModel(channel, FakeConnectionManager(network.id), messages = messages)
            vm.state.first { it.buffer != null }
            vm.onInitialPositionHandled()
            messages.resolvedByMsgid = message(channel.id, "first", "first", "alice", id = 90)

            vm.jumpToRepliedMessage(ReplyTarget(msgid = "first"))
            advanceUntilIdle()
            val first = vm.jumpTarget.value!!

            messages.resolvedByMsgid = message(channel.id, "second", "second", "alice", id = 91)
            vm.jumpToRepliedMessage(ReplyTarget(msgid = "second"))
            advanceUntilIdle()
            val second = vm.jumpTarget.value!!

            assertTrue(second.requestToken > first.requestToken)
            assertEquals("second", second.expectedMsgid)
            vm.onJumpHandled(first.requestToken)
            assertEquals(second, vm.jumpTarget.value)
            vm.onJumpHandled(second.requestToken)
            assertNull(vm.jumpTarget.value)
        }

    @Test
    fun `rapid reply taps cancel an in-flight older resolve`() =
        runTest {
            val messages = FakeMessageRepository().apply { blockedMsgid = "slow" }
            val vm = viewModel(channel, FakeConnectionManager(network.id), messages = messages)
            vm.state.first { it.buffer != null }
            vm.onInitialPositionHandled()

            vm.jumpToRepliedMessage(ReplyTarget(msgid = "slow"))
            advanceUntilIdle()
            assertTrue(messages.blockedResolutionStarted.isCompleted)

            messages.resolvedByMsgid = message(channel.id, "newer", "fast", "alice", id = 92)
            vm.jumpToRepliedMessage(ReplyTarget(msgid = "fast"))
            advanceUntilIdle()

            assertEquals("fast", vm.jumpTarget.value?.expectedMsgid)
            assertTrue(vm.uiEvents.value.isEmpty())
        }

    @Test
    fun `persisted current identity keeps account reaction ownership while disconnected`() =
        runTest {
            db.networkIdentityDao().upsert(NetworkIdentityEntity(network.id, selfNick = "newNick"))
            db.userDao().upsert(
                UserEntity(
                    networkId = network.id,
                    nick = IrcIdentityRules().normalize("newNick"),
                    account = "stable-account",
                ),
            )
            val messages =
                FakeMessageRepository().apply {
                    reactionRows =
                        listOf(
                            ReactionEntity(
                                bufferId = channel.id,
                                targetMsgid = "target",
                                actorKey = "account:stable-account",
                                sender = "oldNick",
                                emoji = "👍",
                                serverTime = 1,
                            ),
                        )
                }
            val vm =
                viewModel(
                    channel,
                    FakeConnectionManager(network.id, state = IrcClientState.Disconnected),
                    messages = messages,
                )
            vm.setVisibleMsgids(listOf("target"))

            val chips = vm.reactionChips.first { it["target"]?.singleOrNull()?.mine == true }
            assertTrue(chips.getValue("target").single().mine)
        }

    @Test
    fun `social toggles use rules-aware atomic preference mutation`() =
        runTest {
            val settings = FakeSettingsRepository()
            settings.settings.value = Settings(friends = setOf("Nick[", "nick{"))
            val vm =
                viewModel(
                    channel,
                    FakeConnectionManager(network.id),
                    settings = settings,
                )
            vm.state.first { it.buffer != null }

            vm.openNickSheet("NICK{")
            vm.toggleFool(checkNotNull(vm.nickSheet.first { it?.fool != null }?.fool))
            advanceUntilIdle()

            val mutation = settings.foolMutations.single()
            assertEquals("NICK{", mutation.nick)
            assertTrue(mutation.enabled)
            assertTrue(mutation.rules.normalize("Nick[") == mutation.rules.normalize("nick{"))
            assertFalse(settings.legacyFoolMutationCalled)
        }

    @Test
    fun `recovered unread gap positions entry at oldest unread while preserving divider boundary`() =
        runTest {
            val markerId =
                db
                    .messageDao()
                    .insertAll(
                        listOf(
                            message(channel.id, "marker", null, "alice").copy(
                                serverTime = 100,
                                dedupKey = "marker",
                            ),
                        ),
                    ).single()
            val historyIds =
                db.messageDao().insertAll(
                    (1..513).map { ordinal ->
                        message(channel.id, "history-$ordinal", null, "alice").copy(
                            serverTime = 100L + ordinal,
                            dedupKey = "history-$ordinal",
                        )
                    },
                )
            db.messageDao().insertAll(
                (1..3).map { ordinal ->
                    message(channel.id, "live-$ordinal", "live-$ordinal", "alice").copy(
                        serverTime = 1_000L + ordinal,
                        dedupKey = "live-$ordinal",
                    )
                },
            )
            val vm =
                viewModel(
                    channel.copy(
                        localReadAnchorTime = 100,
                        localReadAnchorEventId = markerId,
                    ),
                    FakeConnectionManager(network.id),
                    messages =
                        FakeMessageRepository(
                            events = listOf(checkNotNull(db.messageDao().byCanonicalId(historyIds.first()))),
                            newerCount = 515,
                        ),
                )

            vm.state.first { it.buffer != null }
            val divider = vm.unreadEntrySnapshot.first { it != null }
            val target = checkNotNull(vm.initialTarget.first { it != null })

            assertEquals(101L, divider?.marker?.serverTime)
            assertEquals(historyIds.first() - 1L, divider?.marker?.eventId)
            // Entry lands on the oldest unread row (history-1, with 515 rows newer than it): the first
            // unseen message tops the viewport and the rest of the unread continues below it.
            assertEquals(515, target.index)
            assertEquals(historyIds.first(), target.expectedEventId)
            assertNull(target.expectedMsgid)
            assertFalse(target.fromSavedPosition)
            // The marker target must displace an already-bottom conversation so entry actually scrolls.
            assertTrue(target.forceScrollOnEntry)
            // ChatScreen realizes the top placement from this flag: first unread tops the viewport.
            assertTrue(target.placeAtTop)
        }

    @Test
    fun `frozen divider boundary survives process death and is never re-derived`() =
        runTest {
            val markerId =
                db
                    .messageDao()
                    .insertAll(
                        listOf(
                            message(channel.id, "marker", null, "alice").copy(
                                serverTime = 100,
                                dedupKey = "marker",
                            ),
                        ),
                    ).single()
            val unreadIds =
                db.messageDao().insertAll(
                    (1..3).map { ordinal ->
                        message(channel.id, "unread-$ordinal", null, "alice").copy(
                            serverTime = 100L + ordinal,
                            dedupKey = "unread-$ordinal",
                        )
                    },
                )
            val entered = channel.copy(localReadAnchorTime = 100, localReadAnchorEventId = markerId)
            // The visit's back-stack entry (and its SavedStateHandle) outlives the process; the
            // ViewModel does not.
            val visit = SavedStateHandle()
            val first = viewModel(entered, FakeConnectionManager(network.id), savedStateHandle = visit)
            first.state.first { it.buffer != null }
            val frozen = checkNotNull(first.unreadEntrySnapshot.first { it != null })
            assertEquals(101L, frozen.marker.serverTime)
            assertEquals(unreadIds.first() - 1L, frozen.marker.eventId)
            // Await the durable flag: the snapshot flow can emit before the persist lands.
            visit.getStateFlow("unread_entry_snapshot_computed", false).first { it }
            assertEquals(101L, visit.get<Long>("unread_entry_snapshot_time"))

            // Process death. The durable marker has meanwhile advanced past every unread row, so a
            // re-derivation would place the divider at what is unread NOW — nowhere — and the user
            // would come back with no idea where they had stopped reading.
            val read = channel.copy(localReadAnchorTime = 103, localReadAnchorEventId = unreadIds.last())
            val restored = viewModel(read, FakeConnectionManager(network.id), savedStateHandle = visit)
            restored.state.first { it.buffer != null }
            advanceUntilIdle()
            assertEquals(frozen, restored.unreadEntrySnapshot.value)

            // A deliberate re-entry pops the destination, so the next visit starts from a fresh handle
            // and freezes again — here, the absence of a boundary, recorded as durable state.
            val reentry = SavedStateHandle()
            val reentered = viewModel(read, FakeConnectionManager(network.id), savedStateHandle = reentry)
            reentered.state.first { it.buffer != null }
            advanceUntilIdle()
            assertNull(reentered.unreadEntrySnapshot.value)
            // The freeze persists off the test scheduler, so await the durable flag rather than
            // reading it straight after advanceUntilIdle: on a loaded machine it has not landed yet.
            reentry.getStateFlow("unread_entry_snapshot_computed", false).first { it }
            assertEquals(0L, reentry.get<Long>("unread_entry_snapshot_time"))

            // ...and that frozen absence survives process death too: messages arriving after entry
            // belong below the divider this visit never had, not above a newly invented one.
            db.messageDao().insertAll(
                listOf(
                    message(channel.id, "after-entry", null, "alice").copy(
                        serverTime = 200,
                        dedupKey = "after-entry",
                    ),
                ),
            )
            val restoredAbsence =
                viewModel(read, FakeConnectionManager(network.id), savedStateHandle = reentry)
            restoredAbsence.state.first { it.buffer != null }
            advanceUntilIdle()
            assertNull(restoredAbsence.unreadEntrySnapshot.value)
        }

    @Test
    fun `unread entry publishes canonical room metadata while the full chat list is withheld`() =
        runTest {
            val (entered, unread) = seedContextUnread()
            val nextId =
                db
                    .messageDao()
                    .insertAll(
                        listOf(message(channel.id, "third unread", "third", "bob").copy(serverTime = 103)),
                    ).single()
            db.bufferDao().update(entered)
            db.roomAliasDao().markRedirect(query.id, entered.id)
            db.historyGapDao().insert(
                HistoryGapEntity(
                    roomId = entered.id,
                    olderMsgid = null,
                    olderServerTime = 101,
                    newerMsgid = null,
                    newerServerTime = 102,
                ),
            )
            val settings =
                FakeSettingsRepository().apply {
                    this.settings.value = Settings(fools = setOf("alice"), foolsMode = FoolsMode.HIDE)
                }
            val buffers =
                object : BufferRepository by FakeBufferRepository(entered, query.id) {
                    override fun observeChatList(): Flow<List<ChatListRow>> = flow { awaitCancellation() }
                }
            var fullListEmitted = false
            backgroundScope.launch { buffers.observeChatList().collect { fullListEmitted = true } }
            val manager = FakeConnectionManager(network.id)
            val vm =
                viewModel(
                    entered,
                    manager,
                    routeBufferId = query.id,
                    buffers = buffers,
                    settings = settings,
                    messages = FakeMessageRepository(events = unread + checkNotNull(db.messageDao().byId(nextId)), newerCount = 1),
                )

            val target = checkNotNull(vm.initialTarget.first { it != null })
            val snapshot = checkNotNull(vm.unreadEntrySnapshot.value)
            assertFalse(fullListEmitted)
            assertEquals(unread[1].id, target.expectedEventId)
            assertEquals(1, target.index)
            assertEquals(unread[1].id - 1, snapshot.marker.eventId)
            assertEquals(2, snapshot.loadedCount)
            assertTrue(snapshot.lowerBound)
            assertEquals(EntryPositionState.Pending, vm.entryState.value)
            assertTrue(manager.readMarkers.isEmpty())
        }

    @Test
    fun `cold ready entry anchors immediately from at-rest data`() =
        runTest {
            // Entry does not wait for the network's history catch-up. `historyCatchUpPending` is held
            // across catch-up's whole retry loop, and waiting on it kept the screen's follow/FAB/read
            // machinery disarmed for a documented 42-second dead window — on a room whose read anchor
            // was in Room the entire time. A room with durable content is positioned from that anchor
            // on the frame it opens.
            val markerId =
                db
                    .messageDao()
                    .insertAll(
                        listOf(message(channel.id, "marker", "marker", "alice").copy(serverTime = 100)),
                    ).single()
            val manager =
                FakeConnectionManager(
                    networkId = network.id,
                    state = IrcClientState.Ready("me", emptySet(), emptyMap()),
                    client = testClient(),
                    historyPending = setOf(network.id),
                )
            val vm =
                viewModel(
                    channel.copy(localReadAnchorTime = 100, localReadAnchorEventId = markerId),
                    manager,
                    messages = FakeMessageRepository(),
                )
            vm.state.first { it.buffer != null }

            val entered = checkNotNull(vm.initialTarget.first { it != null })
            assertEquals(100L, entered.serverTime)
            // ...and the wait it used to perform is provably not what published it: catch-up for this
            // network is still pending.
            assertTrue(network.id in manager.connectionActivity.value.historyCatchUpPending)
        }

    @Test
    fun `history catch-up corrects an entry placement still in flight exactly once`() =
        runTest {
            // The correction that replaces the wait. Entry is published from the read anchor
            // immediately; while the screen is still materializing and placing that target, catch-up
            // lands unread history the at-rest resolution could not see, so the anchor is re-resolved
            // ONCE and the position (and the divider frozen with it) follow it.
            val markerId =
                db
                    .messageDao()
                    .insertAll(
                        listOf(message(channel.id, "marker", "marker", "alice").copy(serverTime = 100)),
                    ).single()
            val manager =
                FakeConnectionManager(
                    networkId = network.id,
                    state = IrcClientState.Ready("me", emptySet(), emptyMap()),
                    client = testClient(),
                    historyPending = setOf(network.id),
                )
            val messages = FakeMessageRepository()
            val enteredRoom = channel.copy(localReadAnchorTime = 100, localReadAnchorEventId = markerId)
            db.bufferDao().update(enteredRoom)
            val buffers =
                object : BufferRepository by FakeBufferRepository(enteredRoom) {
                    override fun observeChatList(): Flow<List<ChatListRow>> = flow { awaitCancellation() }
                }
            val vm =
                viewModel(
                    enteredRoom,
                    manager,
                    messages = messages,
                    buffers = buffers,
                )
            vm.state.first { it.buffer != null }
            val entered = checkNotNull(vm.initialTarget.first { it != null })
            assertNull("nothing was unread at rest, so no divider was frozen", entered.expectedEventId)
            assertNull(vm.unreadEntrySnapshot.value)

            // Catch-up delivers the unread backlog only now, before the screen has settled the entry.
            val caughtUpId =
                db
                    .messageDao()
                    .insertAll(
                        listOf(message(channel.id, "caught up", "m101", "alice").copy(serverTime = 101)),
                    ).single()
            db.messageDao().insertAll(
                listOf(message(channel.id, "recent unread", "m900", "alice").copy(serverTime = 900)),
            )
            messages.resolvedById = checkNotNull(db.messageDao().byCanonicalId(caughtUpId))
            manager.finishHistoryCatchUp(network.id)

            // Await the real IO result; a virtual-time deadline can expire before that worker runs.
            val repaired = checkNotNull(vm.initialTarget.first { it?.expectedEventId != null })
            assertEquals(caughtUpId, repaired.expectedEventId)
            assertEquals(101L, repaired.serverTime)
            assertTrue(repaired.placeAtTop)
            // The divider this visit froze as an absence is refined onto the same row the corrected
            // position lands on — one boundary, one anchor — because it has not been shown yet.
            assertEquals(
                caughtUpId - 1L,
                vm.unreadEntrySnapshot.value
                    ?.marker
                    ?.eventId,
            )
            assertEquals(2, vm.unreadEntrySnapshot.value?.loadedCount)

            // EXACTLY once: the correction is a single-shot arm, so a later catch-up edge is inert.
            vm.onInitialPositionHandled()
            manager.finishHistoryCatchUp(network.id)
            advanceUntilIdle()
            assertNull(vm.initialTarget.value)
        }

    @Test
    fun `a placed entry and its shown divider are never corrected by late catch-up`() =
        runTest {
            // The other half of the contract, and the one the frozen-boundary invariant depends on.
            // Something WAS unread at rest, so entry resolved a real divider and the screen placed it.
            // Once it has, the position is on screen and the divider has been SHOWN: both are outcomes
            // the reader has already seen, and history arriving afterwards — catch-up or a gap fill
            // across its seam — belongs below that boundary rather than redrawing it somewhere else
            // under them. (A bottom entry that froze NO divider has produced no such outcome; that case
            // stays correctable, pinned by the test below.)
            val markerId =
                db
                    .messageDao()
                    .insertAll(
                        listOf(message(channel.id, "marker", "marker", "alice").copy(serverTime = 100)),
                    ).single()
            val unreadId =
                db
                    .messageDao()
                    .insertAll(
                        listOf(message(channel.id, "at-rest unread", "m150", "alice").copy(serverTime = 150)),
                    ).single()
            val manager =
                FakeConnectionManager(
                    networkId = network.id,
                    state = IrcClientState.Ready("me", emptySet(), emptyMap()),
                    client = testClient(),
                    historyPending = setOf(network.id),
                )
            val messages =
                FakeMessageRepository(
                    events = listOf(checkNotNull(db.messageDao().byCanonicalId(unreadId))),
                )
            val vm =
                viewModel(
                    channel.copy(localReadAnchorTime = 100, localReadAnchorEventId = markerId),
                    manager,
                    messages = messages,
                )
            vm.state.first { it.buffer != null }
            val entered = checkNotNull(vm.initialTarget.first { it != null })
            assertEquals(unreadId, entered.expectedEventId)
            assertEquals(
                unreadId - 1L,
                vm.unreadEntrySnapshot.value
                    ?.marker
                    ?.eventId,
            )
            vm.onInitialPositionHandled()

            // Catch-up lands an unread row OLDER than the shown divider — the exact input that would
            // have moved the boundary while the placement was still in flight.
            val caughtUpId =
                db
                    .messageDao()
                    .insertAll(
                        listOf(message(channel.id, "caught up", "m101", "alice").copy(serverTime = 101)),
                    ).single()
            messages.resolvedById = checkNotNull(db.messageDao().byCanonicalId(caughtUpId))
            manager.finishHistoryCatchUp(network.id)
            advanceUntilIdle()

            assertNull("a placed entry is an outcome, not a placement in flight", vm.initialTarget.value)
            assertEquals(
                "the frozen boundary is not re-derived once it has been shown",
                unreadId - 1L,
                vm.unreadEntrySnapshot.value
                    ?.marker
                    ?.eventId,
            )
            assertEquals(EntryPositionState.Settled, vm.entryState.value)
        }

    @Test
    fun `settling a shown unread entry during correction metadata IO preserves its divider and viewport`() =
        runTest {
            val markerId =
                db
                    .messageDao()
                    .insertAll(
                        listOf(message(channel.id, "marker", "marker", "alice").copy(serverTime = 100)),
                    ).single()
            val unreadId =
                db
                    .messageDao()
                    .insertAll(
                        listOf(message(channel.id, "at-rest unread", "m150", "alice").copy(serverTime = 150)),
                    ).single()
            val enteredRoom = channel.copy(localReadAnchorTime = 100, localReadAnchorEventId = markerId)
            db.bufferDao().update(enteredRoom)
            val manager =
                FakeConnectionManager(
                    networkId = network.id,
                    state = IrcClientState.Ready("me", emptySet(), emptyMap()),
                    client = testClient(),
                    historyPending = setOf(network.id),
                )
            val repository = FakeMessageRepository(events = listOf(checkNotNull(db.messageDao().byCanonicalId(unreadId))))
            val captureCorrection =
                java.util.concurrent.atomic
                    .AtomicBoolean()
            val correctionJob = CompletableDeferred<kotlinx.coroutines.Job>()
            val messages =
                object : MessageRepository by repository {
                    override suspend fun countNewerThan(
                        bufferId: Long,
                        serverTime: Long,
                        id: Long,
                        visibility: MessageVisibilitySpec,
                    ): Int {
                        if (captureCorrection.get()) {
                            // resolveEntryAnchors' withContext(IO) is the direct child of the repair.
                            val resolution = checkNotNull(kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job])
                            correctionJob.complete(checkNotNull(resolution.parent))
                        }
                        return repository.countNewerThan(bufferId, serverTime, id, visibility)
                    }
                }
            val vm = viewModel(enteredRoom, manager, messages = messages)
            vm.state.first { it.buffer != null }
            val entered = checkNotNull(vm.initialTarget.first { it != null })
            vm.entryPreparationReady.first { it }
            val shownSnapshot = checkNotNull(vm.unreadEntrySnapshot.value)
            assertEquals(unreadId, entered.expectedEventId)
            val caughtUpId =
                db
                    .messageDao()
                    .insertAll(
                        listOf(message(channel.id, "caught up", "m101", "alice").copy(serverTime = 101)),
                    ).single()
            repository.resolvedById = checkNotNull(db.messageDao().byCanonicalId(caughtUpId))
            val metadataEntered = CompletableDeferred<Unit>()
            val releaseMetadata = CompletableDeferred<Unit>()
            try {
                captureCorrection.set(true)
                beforeUnreadMetadataQuery = {
                    beforeUnreadMetadataQuery = null
                    metadataEntered.complete(Unit)
                    runBlocking { releaseMetadata.await() }
                }
                manager.finishHistoryCatchUp(network.id)
                metadataEntered.await()
                val repairing = correctionJob.await()
                assertSame(vm.viewModelScope.coroutineContext[kotlinx.coroutines.Job], repairing.parent)
                assertEquals(EntryPositionState.Pending, vm.entryState.value)
                // No new user intent: the normal placement callback settles the already-shown row.
                vm.onInitialPositionHandled()
                releaseMetadata.complete(Unit)
                repairing.join()
                assertNull(vm.initialTarget.value)
                assertSame("late metadata must not replace the divider that was just placed", shownSnapshot, vm.unreadEntrySnapshot.value)
                assertEquals(EntryPositionState.Settled, vm.entryState.value)
                assertTrue(manager.readMarkers.isEmpty())
            } finally {
                beforeUnreadMetadataQuery = null
                releaseMetadata.complete(Unit)
            }
        }

    @Test
    fun `late catch-up still corrects a settled bottom entry that froze no divider`() =
        runTest {
            // The gap between the two contracts above. Nothing was unread at rest, so entry resolved
            // the read-marker fallback at the live bottom and froze the divider as ABSENT; the screen
            // settles that identity-less target in milliseconds, long before catch-up lands the unread
            // backlog. Nothing was SHOWN that a correction could yank — no divider, no chosen row — so
            // the one owed correction survives the settled latch: the republished target and the
            // refined boundary land on the first unread row, exactly as they would have had the screen
            // still been placing.
            val markerId =
                db
                    .messageDao()
                    .insertAll(
                        listOf(message(channel.id, "marker", "marker", "alice").copy(serverTime = 100)),
                    ).single()
            val manager =
                FakeConnectionManager(
                    networkId = network.id,
                    state = IrcClientState.Ready("me", emptySet(), emptyMap()),
                    client = testClient(),
                    historyPending = setOf(network.id),
                )
            val messages = FakeMessageRepository()
            val vm =
                viewModel(
                    channel.copy(localReadAnchorTime = 100, localReadAnchorEventId = markerId),
                    manager,
                    messages = messages,
                )
            vm.state.first { it.buffer != null }
            val entered = checkNotNull(vm.initialTarget.first { it != null })
            assertNull(entered.expectedEventId)
            assertNull(vm.unreadEntrySnapshot.value)
            runCurrent()
            // While that correction is live the settled-at-bottom viewport must not mark read: it
            // would acknowledge the arriving backlog before the re-resolve, leaving the correction
            // nothing unread to land on and erasing the divider for the next visit too.
            assertTrue(vm.viewportReadHold.value)
            vm.onInitialPositionHandled()
            assertEquals(EntryPositionState.Settled, vm.entryState.value)

            val caughtUpId =
                db
                    .messageDao()
                    .insertAll(
                        listOf(message(channel.id, "caught up", "m101", "alice").copy(serverTime = 101)),
                    ).single()
            messages.resolvedById = checkNotNull(db.messageDao().byCanonicalId(caughtUpId))
            manager.finishHistoryCatchUp(network.id)

            val repaired = checkNotNull(vm.initialTarget.first { it?.expectedEventId != null })
            assertEquals(caughtUpId, repaired.expectedEventId)
            assertEquals(101L, repaired.serverTime)
            assertTrue(repaired.placeAtTop)
            // The boundary this visit froze as an absence is refined onto the corrected row.
            assertEquals(
                caughtUpId - 1L,
                vm.unreadEntrySnapshot.value
                    ?.marker
                    ?.eventId,
            )
            // The settled latch never downgrades; the correction republishes through it instead.
            assertEquals(EntryPositionState.Settled, vm.entryState.value)
            // The hold outlives the republish — releasing on publish would let the still-bottom
            // viewport acknowledge the backlog in the frames before the corrected position lands —
            // and is released the moment the screen consumes the target.
            assertTrue(vm.viewportReadHold.value)
            vm.onInitialPositionHandled()
            runCurrent()
            assertFalse(vm.viewportReadHold.value)
        }

    @Test
    fun `the viewport read hold expires with the correction window`() =
        runTest {
            // The bound that keeps the hold from reintroducing the 42-second dead window: a struggling
            // catch-up retires the correction at ENTRY_HISTORY_READY_TIMEOUT_MS, and the hold is
            // released with it — the at-rest bottom entry stands and read advancement re-arms.
            val markerId =
                db
                    .messageDao()
                    .insertAll(
                        listOf(message(channel.id, "marker", "marker", "alice").copy(serverTime = 100)),
                    ).single()
            val manager =
                FakeConnectionManager(
                    networkId = network.id,
                    state = IrcClientState.Ready("me", emptySet(), emptyMap()),
                    client = testClient(),
                    historyPending = setOf(network.id),
                )
            val vm =
                viewModel(
                    channel.copy(localReadAnchorTime = 100, localReadAnchorEventId = markerId),
                    manager,
                    messages = FakeMessageRepository(),
                )
            vm.state.first { it.buffer != null }
            checkNotNull(vm.initialTarget.first { it != null })
            runCurrent()
            assertTrue(vm.viewportReadHold.value)
            vm.onInitialPositionHandled()

            advanceTimeBy(ENTRY_HISTORY_READY_TIMEOUT_MS + 1)
            advanceUntilIdle()

            assertFalse(vm.viewportReadHold.value)
            assertNull(vm.initialTarget.value)
            assertNull(vm.unreadEntrySnapshot.value)
        }

    @Test
    fun `a reader who has moved the viewport is never corrected by late catch-up`() =
        runTest {
            // A drag before the screen finished placing entry: the reader took the viewport over, so the
            // correction stands down even though entry is still Pending. Read-marker correctness
            // converges through ordinary marker advancement instead of by yanking them somewhere they
            // did not ask to be.
            val markerId =
                db
                    .messageDao()
                    .insertAll(
                        listOf(message(channel.id, "marker", "marker", "alice").copy(serverTime = 100)),
                    ).single()
            val manager =
                FakeConnectionManager(
                    networkId = network.id,
                    state = IrcClientState.Ready("me", emptySet(), emptyMap()),
                    client = testClient(),
                    historyPending = setOf(network.id),
                )
            val messages = FakeMessageRepository()
            val vm =
                viewModel(
                    channel.copy(localReadAnchorTime = 100, localReadAnchorEventId = markerId),
                    manager,
                    messages = messages,
                )
            vm.state.first { it.buffer != null }
            val entered = checkNotNull(vm.initialTarget.first { it != null })
            vm.onTimelineInteraction()

            val caughtUpId =
                db
                    .messageDao()
                    .insertAll(
                        listOf(message(channel.id, "caught up", "m101", "alice").copy(serverTime = 101)),
                    ).single()
            messages.resolvedById = checkNotNull(db.messageDao().byCanonicalId(caughtUpId))
            manager.finishHistoryCatchUp(network.id)
            advanceUntilIdle()

            assertEquals("a viewport the reader is driving is not entry's to move", entered, vm.initialTarget.value)
            assertEquals(EntryPositionState.Pending, vm.entryState.value)
            assertNull(vm.unreadEntrySnapshot.value)
        }

    @Test
    fun `at-rest entry stands when history catch-up overruns its window`() =
        runTest {
            // The catch-up gate holds `historyCatchUpPending` across its WHOLE retry loop (exponential
            // backoff up to 30s per attempt). Entry never waits on that, and the correction it arms is
            // bounded by the same window: once the bound expires the at-rest position is final, which is
            // exactly how an offline network already enters.
            val markerId =
                db
                    .messageDao()
                    .insertAll(
                        listOf(message(channel.id, "marker", "marker", "alice").copy(serverTime = 100)),
                    ).single()
            val unreadId =
                db
                    .messageDao()
                    .insertAll(
                        listOf(message(channel.id, "local unread", "m200", "alice").copy(serverTime = 200)),
                    ).single()
            val manager =
                FakeConnectionManager(
                    networkId = network.id,
                    state = IrcClientState.Ready("me", emptySet(), emptyMap()),
                    client = testClient(),
                    historyPending = setOf(network.id),
                )
            val messages = FakeMessageRepository()
            messages.resolvedById = checkNotNull(db.messageDao().byCanonicalId(unreadId))
            val vm =
                viewModel(
                    channel.copy(localReadAnchorTime = 100, localReadAnchorEventId = markerId),
                    manager,
                    messages = messages,
                )
            vm.state.first { it.buffer != null }

            // The locally known first unread row, without waiting for anything.
            val target = checkNotNull(vm.initialTarget.first { it != null })
            assertEquals(unreadId, target.expectedEventId)
            assertEquals(200L, target.serverTime)

            // The correction's bound expires with catch-up still pending, and entry deliberately stays
            // un-settled and untouched here so nothing but that bound can be what retires it.
            advanceTimeBy(ENTRY_HISTORY_READY_TIMEOUT_MS + 1)
            advanceUntilIdle()
            assertEquals(target, vm.initialTarget.value)

            // Catch-up completing after the bound lands an OLDER unread row — the exact input that
            // would have moved the anchor inside the window — and must now change nothing.
            val lateId =
                db
                    .messageDao()
                    .insertAll(
                        listOf(message(channel.id, "caught up late", "m150", "alice").copy(serverTime = 150)),
                    ).single()
            messages.resolvedById = checkNotNull(db.messageDao().byCanonicalId(lateId))
            manager.finishHistoryCatchUp(network.id)
            advanceUntilIdle()
            assertEquals(target, vm.initialTarget.value)
        }

    @Test
    fun `an empty room still waits for history catch-up before entry`() =
        runTest {
            // The only remaining wait, and the only room it is right for: no stored anchor, no saved
            // viewport, not one retained row. There is genuinely nothing to position in, and the reader
            // is looking at the empty-timeline spinner either way.
            val manager =
                FakeConnectionManager(
                    networkId = network.id,
                    state = IrcClientState.Ready("me", emptySet(), emptyMap()),
                    client = testClient(),
                    historyPending = setOf(network.id),
                )
            val vm = viewModel(channel, manager, messages = FakeMessageRepository())
            vm.state.first { it.buffer != null }
            runCurrent()

            assertNull(vm.initialTarget.value)

            db.messageDao().insertAll(
                listOf(message(channel.id, "first", "m1", "alice").copy(serverTime = 100)),
            )
            manager.finishHistoryCatchUp(network.id)

            val target = checkNotNull(vm.initialTarget.first { it != null })
            assertEquals(0, target.index)
        }

    @Test
    fun `synthetic mute floor fallback uses positional entry without impossible identity`() =
        runTest {
            val messages = FakeMessageRepository(newerCount = 1)
            val vm =
                viewModel(
                    channel.copy(localUnreadFloorTime = 100),
                    FakeConnectionManager(network.id),
                    messages = messages,
                )
            vm.state.first { it.buffer != null }

            val target = checkNotNull(vm.initialTarget.first { it != null })
            assertNull(target.expectedEventId)
            assertNull(target.expectedMsgid)
            assertEquals(100L, target.serverTime)
            assertTrue(target.placeAtTop)
            assertEquals(0, materializableTargetIndex(target.index, 1, hasExactIdentity = false))
        }

    @Test
    fun `hidden marker fallback uses positional entry without impossible identity`() =
        runTest {
            val markerId =
                db
                    .messageDao()
                    .insertAll(
                        listOf(
                            message(channel.id, "hidden marker", "marker", "alice").copy(
                                serverTime = 100,
                                dedupKey = "marker",
                            ),
                        ),
                    ).single()
            val settings =
                FakeSettingsRepository().apply {
                    this.settings.value =
                        Settings(
                            fools = setOf("alice"),
                            foolsMode = FoolsMode.HIDE,
                        )
                }
            val vm =
                viewModel(
                    channel.copy(localReadAnchorTime = 100, localReadAnchorEventId = markerId),
                    FakeConnectionManager(network.id),
                    messages = FakeMessageRepository(newerCount = 1),
                    settings = settings,
                )
            vm.state.first { it.buffer != null }

            val target = checkNotNull(vm.initialTarget.first { it != null })
            assertNull(target.expectedEventId)
            assertNull(target.expectedMsgid)
            assertEquals(100L, target.serverTime)
            assertEquals(0, materializableTargetIndex(target.index, 1, hasExactIdentity = false))
        }

    @Test
    fun `initial re-resolution preserves first unread top placement`() =
        runTest {
            val id =
                db
                    .messageDao()
                    .insertAll(
                        listOf(
                            message(channel.id, "target", "target", "alice").copy(
                                serverTime = 200,
                                dedupKey = "target",
                            ),
                        ),
                    ).single()
            val targetRow = checkNotNull(db.messageDao().byCanonicalId(id))
            val vm =
                viewModel(
                    channel,
                    FakeConnectionManager(network.id),
                    messages = FakeMessageRepository(events = listOf(targetRow)),
                )
            vm.state.first { it.buffer != null }

            vm
                .reresolveInitialOnce(
                    ChatPositionTarget(
                        index = 99,
                        offset = 19,
                        expectedEventId = id,
                        expectedMsgid = "target",
                        serverTime = 200,
                        forceScrollOnEntry = true,
                        placeAtTop = true,
                    ),
                ).join()

            val repaired = checkNotNull(vm.initialTarget.value)
            assertTrue(repaired.forceScrollOnEntry)
            assertTrue(repaired.placeAtTop)
            assertEquals(19, repaired.offset)
        }

    @Test
    fun `pending unread entry repairs to current visible unread without revealing hidden fools`() =
        runTest {
            val (entered, unread) = seedContextUnread()
            val settings =
                FakeSettingsRepository().apply {
                    this.settings.value = Settings(fools = setOf("alice"), foolsMode = FoolsMode.DIMMED)
                }
            val messages = FakeMessageRepository(events = unread, counts = MessageVisibilityReader(db))
            val vm = viewModel(entered, FakeConnectionManager(network.id), messages = messages, settings = settings)
            val initial = checkNotNull(vm.initialTarget.first { it != null })
            assertEquals(unread.first().id, initial.expectedEventId)
            assertEquals(EntryPositionState.Pending, vm.entryState.value)

            settings.settings.value = settings.settings.value.copy(foolsMode = FoolsMode.HIDE)
            vm.reresolveInitialOnce(initial).join()

            val repaired = checkNotNull(vm.initialTarget.value)
            assertFalse(vm.hiddenFoolsRevealed.value)
            assertEquals(unread.last().id, repaired.expectedEventId)
            assertEquals(0, repaired.index)
            assertTrue(repaired.forceScrollOnEntry)
            assertTrue(repaired.placeAtTop)
            assertFalse(repaired.fromSavedPosition)
            assertEquals(0, repaired.offset)
            val spec = checkNotNull(repaired.requiredVisibilitySpec)
            assertFalse(spec.revealHiddenFools)
            assertEquals(FoolsMode.HIDE, spec.foolsMode)
            assertEquals(spec, messages.lastCountVisibility)
            assertEquals(spec, vm.messageGeneration.first { it?.spec == spec }?.spec)
            assertEquals(EntryPositionState.Pending, vm.entryState.value)
        }

    @Test
    fun `pending saved entry repairs hidden anchor behind viewport and drops only its obsolete offset`() =
        runTest {
            val rows =
                listOf(
                    message(channel.id, "visible older", "older", "bob").copy(serverTime = 100, dedupKey = "older"),
                    message(channel.id, "saved fool", "saved", "alice").copy(serverTime = 200, dedupKey = "saved"),
                    message(channel.id, "visible newest", "newest", "bob").copy(serverTime = 300, dedupKey = "newest"),
                )
            val ids = db.messageDao().insertAll(rows)
            val saved =
                ChatScrollPosition(
                    index = 1,
                    offset = 37,
                    msgid = "saved",
                    serverTime = 200,
                    rowId = ids[1],
                )
            val positions = ChatScrollPositionStore().apply { put(channel.id, saved) }
            val settings =
                FakeSettingsRepository().apply {
                    this.settings.value = Settings(fools = setOf("alice"), foolsMode = FoolsMode.DIMMED)
                }
            val messages =
                FakeMessageRepository(
                    events = ids.map { checkNotNull(db.messageDao().byId(it)) },
                    counts = MessageVisibilityReader(db),
                )
            val entered = channel.copy(localReadAnchorTime = 300, localReadAnchorEventId = ids.last())
            val vm =
                viewModel(
                    entered,
                    FakeConnectionManager(network.id),
                    messages = messages,
                    settings = settings,
                    scrollPositions = positions,
                )
            val initial = checkNotNull(vm.initialTarget.first { it != null })
            assertEquals(ids[1], initial.expectedEventId)
            assertEquals(37, initial.offset)
            assertTrue(initial.fromSavedPosition)

            settings.settings.value = settings.settings.value.copy(foolsMode = FoolsMode.HIDE)
            vm.reresolveInitialOnce(initial).join()

            val repaired = checkNotNull(vm.initialTarget.value)
            assertFalse(vm.hiddenFoolsRevealed.value)
            assertEquals(ids.first(), repaired.expectedEventId)
            assertEquals("older", repaired.expectedMsgid)
            assertEquals(1, repaired.index)
            assertEquals(0, repaired.offset)
            assertTrue(repaired.fromSavedPosition)
            assertFalse(repaired.placeAtTop)
            assertFalse(checkNotNull(repaired.requiredVisibilitySpec).revealHiddenFools)
            assertEquals(saved, positions.get(channel.id))
        }

    @Test
    fun `ordinary unresolved entry remains read gated without a message error`() =
        runTest {
            val vm = viewModel(channel, FakeConnectionManager(network.id))
            vm.state.first { it.buffer != null }

            vm.onInitialPositionUnresolved()

            assertEquals(
                EntryPositionState.Unresolved(messageUnavailable = false),
                vm.entryState.value,
            )
        }

    @Test
    fun `settled entry never downgrades to unresolved`() =
        runTest {
            val vm = viewModel(channel, FakeConnectionManager(network.id))
            vm.state.first { it.buffer != null }

            vm.onInitialPositionHandled()
            assertEquals(EntryPositionState.Settled, vm.entryState.value)

            // A late unresolved signal (ordinary or explicit-jump failure) must not clear the gate open.
            vm.onInitialPositionUnresolved()
            assertEquals(EntryPositionState.Settled, vm.entryState.value)
        }

    @Test
    fun `reply jump failure after concurrent entry settlement still reports unavailable`() =
        runTest {
            val vm = viewModel(channel, FakeConnectionManager(network.id))
            vm.state.first { it.buffer != null }

            // The tap lands while entry is Pending, so the jump would settle entry; entry then settles
            // on its own before the resolve completes NotFound.
            vm.jumpToRepliedMessage(ReplyTarget(msgid = "missing"))
            vm.onInitialPositionHandled()
            advanceUntilIdle()

            assertEquals(EntryPositionState.Settled, vm.entryState.value)
            val failure =
                vm.uiEvents.value
                    .single()
                    .value as ChatUiEvent.ReplyJumpUnavailable
            assertEquals("missing", failure.request.msgid)
        }

    @Test
    fun `message-unavailable failure never degrades to an ordinary unresolved entry`() =
        runTest {
            val handle = SavedStateHandle()
            val vm =
                viewModel(
                    channel,
                    FakeConnectionManager(network.id),
                    jumpToMsgid = "missing-message",
                    savedStateHandle = handle,
                )
            advanceUntilIdle()
            assertEquals(
                EntryPositionState.Unresolved(messageUnavailable = true),
                vm.entryState.value,
            )

            // A later ordinary unresolved signal must not clear the durable message-unavailable report;
            // live state stays consistent with the persisted SavedState keys.
            vm.onInitialPositionUnresolved()
            assertEquals(
                EntryPositionState.Unresolved(messageUnavailable = true),
                vm.entryState.value,
            )
            assertTrue(handle.get<Boolean>("entry_position_unresolved") == true)
            assertTrue(handle.get<Boolean>("entry_message_unavailable") == true)
            assertFalse(handle.get<Boolean>("entry_position_settled") == true)
        }

    @Test
    fun `entry state restores from persisted SavedState keys after process death`() =
        runTest {
            val settled =
                viewModel(
                    channel,
                    FakeConnectionManager(network.id),
                    restoredState = mapOf("entry_position_settled" to true),
                )
            assertEquals(EntryPositionState.Settled, settled.entryState.value)

            val unavailable =
                viewModel(
                    channel,
                    FakeConnectionManager(network.id),
                    restoredState =
                        mapOf(
                            "entry_position_unresolved" to true,
                            "entry_message_unavailable" to true,
                        ),
                )
            assertEquals(
                EntryPositionState.Unresolved(messageUnavailable = true),
                unavailable.entryState.value,
            )

            // Settled wins even when an unresolved flag is also persisted (no downgrade on restore).
            val both =
                viewModel(
                    channel,
                    FakeConnectionManager(network.id),
                    restoredState =
                        mapOf(
                            "entry_position_settled" to true,
                            "entry_position_unresolved" to true,
                        ),
                )
            assertEquals(EntryPositionState.Settled, both.entryState.value)
        }

    @Test
    fun `mention FAB re-resolves its exact row against the live timeline`() =
        runTest {
            val mention =
                message(channel.id, "hello me", "mention", "alice", id = 42).copy(
                    serverTime = 500,
                    timelineOrder = 42,
                )
            val messages = FakeMessageRepository(events = listOf(mention), newerCount = 3)
            val vm =
                viewModel(
                    channel.copy(localUnreadFloorTime = 100),
                    FakeConnectionManager(network.id),
                    messages = messages,
                )
            vm.state.first { it.buffer != null }
            vm.initialTarget.first { it != null }

            vm.focusRecentMention(
                ChatPositionTarget(
                    index = 17,
                    expectedEventId = mention.id,
                    expectedMsgid = mention.msgid,
                    serverTime = mention.serverTime,
                ),
            )
            advanceUntilIdle()

            val target = checkNotNull(vm.jumpTarget.value)
            assertEquals(3, target.index)
            assertEquals(mention.id, target.expectedEventId)
            assertEquals(mention.msgid, target.expectedMsgid)
        }

    @Test
    fun `exact jump reveals a hidden account when the nick fool list is empty`() =
        runTest {
            val hidden = message(channel.id, "hidden body", "hidden", "renamed", id = 42).copy(senderAccount = "Stable")
            val settings = FakeSettingsRepository()
            settings.settings.value = Settings(foolAccounts = mapOf(network.id to mapOf("Stable" to FoolPreferences(FoolsMode.HIDE))))
            val messages = FakeMessageRepository(events = listOf(hidden), newerCount = 3)
            val vm = viewModel(channel, FakeConnectionManager(network.id), messages = messages, settings = settings, jumpToEventId = hidden.id)
            val target = checkNotNull(vm.jumpTarget.first { it != null })
            assertEquals(3, target.index)
            assertTrue(vm.hiddenFoolsRevealed.value)
            assertEquals(settings.settings.value.foolAccounts, target.requiredVisibilitySpec?.foolAccounts)
            assertEquals(target.requiredVisibilitySpec, messages.lastCountVisibility)
        }

    @Test
    fun `Hidden exact jump reveals before counting and carries its paging spec without persisting`() =
        runTest {
            val hidden = message(channel.id, "hidden body", "hidden", "bot", id = 42).copy(normalizedActor = "bot")
            val settings =
                FakeSettingsRepository().apply {
                    this.settings.value =
                        Settings(
                            fools = setOf("bot"),
                            foolPreferences =
                                mapOf(
                                    "bot" to
                                        io.github.trevarj.motd.data.prefs
                                            .FoolPreferences(FoolsMode.HIDE, notifyMentions = true),
                                ),
                        )
                }
            val saved = settings.settings.value
            val messages = FakeMessageRepository(events = listOf(hidden), newerCount = 3)
            val vm =
                viewModel(
                    channel,
                    FakeConnectionManager(network.id),
                    messages = messages,
                    settings = settings,
                    jumpToEventId = hidden.id,
                )
            val target = checkNotNull(vm.jumpTarget.first { it != null })
            assertEquals(3, target.index)
            assertTrue(vm.hiddenFoolsRevealed.value)
            assertTrue(checkNotNull(target.requiredVisibilitySpec).revealHiddenFools)
            assertEquals(target.requiredVisibilitySpec, messages.lastCountVisibility)
            assertEquals(target.requiredVisibilitySpec, vm.messageGeneration.first { it?.spec == target.requiredVisibilitySpec }?.spec)
            assertEquals(saved, settings.settings.value)
        }

    @Test
    fun `live connection without ISUPPORT yet keeps the persisted identity rules`() =
        runTest {
            db.networkIdentityDao().upsert(NetworkIdentityEntity(network.id, caseMapping = "ascii", chanTypes = "#"))
            val persisted =
                io.github.trevarj.motd.irc.proto.IrcIdentityRules
                    .from("ascii", "#")
            val vm = viewModel(channel, FakeConnectionManager(network.id, client = testClient()))

            // The screen hides messages unless these rules equal the paging entry's persisted rules.
            val rules =
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    kotlinx.coroutines.withTimeoutOrNull(5_000) { vm.identityRules.first { it == persisted } }
                }
            assertEquals(persisted, rules)
        }

    @Test
    fun explicitIdentityRemovalsOverrideStalePersistedRules() =
        runTest {
            val stale = NetworkIdentityEntity(network.id, caseMapping = "ascii", chanTypes = "+!")
            db.networkIdentityDao().upsert(stale)
            val manager = FakeConnectionManager(network.id)
            val vm = viewModel(channel, manager)

            suspend fun awaitRules(expected: IrcIdentityRules) {
                val actual =
                    withContext(Dispatchers.Default) {
                        withTimeoutOrNull(5_000) { vm.identityRules.first { it == expected } }
                    }
                assertEquals(expected, actual)
            }

            awaitRules(IrcIdentityRules.from("ascii", "+!"))

            // Keep Room deliberately unchanged: the live removal must defeat the old fallback.
            manager.publishState(
                network.id,
                IrcClientState.Ready("me", emptySet(), emptyMap(), removedIsupport = setOf("CHANTYPES")),
            )
            awaitRules(IrcIdentityRules.from("ascii", null))
            assertTrue(vm.identityRules.value.isChannel("#room"))
            assertFalse(vm.identityRules.value.isChannel("+room"))
            assertEquals("nick[", vm.identityRules.value.normalize("Nick["))

            manager.publishState(
                network.id,
                IrcClientState.Ready("me", emptySet(), emptyMap(), removedIsupport = setOf("CASEMAPPING", "CHANTYPES")),
            )
            awaitRules(IrcIdentityRules())
            assertEquals("nick{|}^", vm.identityRules.value.normalize("Nick[\\]~"))
            assertEquals(stale, db.networkIdentityDao().byNetwork(network.id))

            manager.publishState(
                network.id,
                IrcClientState.Ready("me", emptySet(), mapOf("CASEMAPPING" to "ascii", "CHANTYPES" to "+!")),
            )
            awaitRules(IrcIdentityRules.from("ascii", "+!"))
        }

    @Test
    fun `cold ASCII Hidden bracket nick jump loads persisted rules before delayed identity observation`() =
        runTest {
            db.networkIdentityDao().upsert(NetworkIdentityEntity(network.id, caseMapping = "ascii"))
            val hidden =
                message(channel.id, "ASCII hidden body", "ascii-hidden", "bot[", id = 42)
                    .copy(normalizedActor = "bot[", serverTime = 1_000, timelineOrder = 42)
            val newer =
                message(channel.id, "ordinary body", "ordinary", "alice", id = 43)
                    .copy(normalizedActor = "alice", serverTime = 2_000, timelineOrder = 43)
            db.messageDao().insertAll(listOf(hidden, newer))
            val settings =
                FakeSettingsRepository().apply {
                    this.settings.value =
                        Settings(fools = setOf("bot["), foolPreferences = mapOf("bot[" to FoolPreferences(FoolsMode.HIDE)))
                }
            val saved = settings.settings.value
            val observationStarted = CompletableDeferred<Unit>()
            val releaseObservation = CompletableDeferred<Unit>()
            val identities = db.networkIdentityDao()
            val delayedIdentities =
                object : NetworkIdentityDao by identities {
                    override fun observe(networkId: Long): Flow<NetworkIdentityEntity?> =
                        flow {
                            observationStarted.complete(Unit)
                            releaseObservation.await()
                            emitAll(identities.observe(networkId))
                        }
                }
            val messages = FakeMessageRepository(events = listOf(hidden, newer), counts = MessageVisibilityReader(db))
            val vm =
                viewModel(
                    channel,
                    FakeConnectionManager(network.id, state = IrcClientState.Disconnected),
                    messages = messages,
                    settings = settings,
                    jumpToEventId = hidden.id,
                    identities = delayedIdentities,
                )
            val target = checkNotNull(vm.jumpTarget.first { it != null })
            observationStarted.await()
            assertFalse(releaseObservation.isCompleted)
            assertEquals("bot{", vm.identityRules.value.normalize("bot["))
            assertEquals(hidden.id, target.expectedEventId)
            assertEquals(1, target.index)
            assertTrue(vm.hiddenFoolsRevealed.value)
            val spec = checkNotNull(target.requiredVisibilitySpec)
            assertTrue(spec.revealHiddenFools)
            assertEquals(spec, messages.lastCountVisibility)
            val page =
                db.messageDao().pagingSource(messagePagingQuery(channel.id, spec)).load(
                    PagingSource.LoadParams.Refresh(key = 0, loadSize = 20, placeholdersEnabled = true),
                ) as PagingSource.LoadResult.Page<Int, MessageEntity>
            assertEquals(listOf(newer.id, hidden.id), page.data.map { it.id })
            assertEquals(spec, vm.messageGeneration.first { it?.spec == spec }?.spec)
            assertEquals(saved, settings.settings.value)
            releaseObservation.complete(Unit)
        }

    @Test
    fun `profile fool editor writes equivalent configured keys with independent notifications`() =
        runTest {
            val settings = FakeSettingsRepository().apply { this.settings.value = Settings(fools = setOf("Nick[")) }
            val vm = viewModel(channel, FakeConnectionManager(network.id), settings = settings)
            vm.state.first { it.buffer != null }
            val preferences =
                io.github.trevarj.motd.data.prefs
                    .FoolPreferences(FoolsMode.COLLAPSE, notifyMentions = true)
            vm.openNickSheet("NICK{")
            val fool = checkNotNull(vm.nickSheet.first { it?.fool != null }?.fool)
            vm.editFool(fool)
            vm.updateFoolPreferences(fool.target) { preferences }
            advanceUntilIdle()
            assertEquals(mapOf("Nick[" to preferences), settings.settings.value.foolPreferences)
            vm.updateFoolPreferences(fool.target) { it.copy(visibility = null, notifyMentions = false, notifyDirectMessages = true) }
            advanceUntilIdle()
            assertEquals(
                io.github.trevarj.motd.data.prefs
                    .FoolPreferences(notifyDirectMessages = true),
                settings.settings.value.foolPreferences["Nick["],
            )
        }

    @Test
    fun `profile fool controls serialize rapid distinct changes while writes and settings emissions are delayed`() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            val settings =
                FakeSettingsRepository().apply {
                    this.settings.value = Settings(fools = setOf("Nick[", "nick{"))
                    foolWriteGate = gate
                }
            val vm = viewModel(channel, FakeConnectionManager(network.id), settings = settings)
            vm.state.first { it.buffer != null }

            vm.openNickSheet("NICK{")
            val fool = checkNotNull(vm.nickSheet.first { it?.fool != null }?.fool)
            vm.editFool(fool)
            vm.updateFoolPreferences(fool.target) { it.copy(notifyMentions = true) }
            vm.updateFoolPreferences(fool.target) { it.copy(notifyDirectMessages = true) }
            vm.updateFoolPreferences(fool.target) { it.copy(visibility = FoolsMode.COLLAPSE) }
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

    @Test
    fun `a deep jump publishes a global index and the newest escape abandons it`() =
        runTest {
            // The deep jump lands in the ONE unbounded timeline: its index is the repository's global
            // count of strictly-newer rows, and no narrower generation is created around it. That is
            // what keeps index 0 of the presented list the room's newest row, which the viewport
            // mark-read gate now depends on entirely.
            val mention =
                message(channel.id, "hello me", "mention", "alice", id = 42).copy(
                    serverTime = 500,
                    timelineOrder = 42,
                )
            val messages = FakeMessageRepository(events = listOf(mention), newerCount = 17)
            val vm =
                viewModel(
                    channel.copy(localUnreadFloorTime = 100),
                    FakeConnectionManager(network.id),
                    messages = messages,
                    jumpToTime = mention.serverTime,
                    jumpToEventId = mention.id,
                )
            vm.state.first { it.buffer != null }

            val target = checkNotNull(vm.jumpTarget.first { it != null })
            assertEquals(17, target.index)
            assertEquals(mention.id, target.expectedEventId)
            assertEquals(EntryPositionState.Pending, vm.entryState.value)

            // The newest FAB abandons the pending jump outright and releases the read gate, so the
            // screen's own scroll-to-newest is not fought by a one-shot positioning operation.
            vm.jumpToNewest()
            runCurrent()

            assertNull(vm.jumpTarget.value)
            assertNull(vm.initialTarget.value)
            assertEquals(EntryPositionState.Settled, vm.entryState.value)
        }

    @Test
    fun `missing entry message jump reports the unavailable target`() =
        runTest {
            val vm =
                viewModel(
                    channel,
                    FakeConnectionManager(network.id),
                    jumpToMsgid = "missing-message",
                )

            advanceUntilIdle()

            assertEquals(
                EntryPositionState.Unresolved(messageUnavailable = true),
                vm.entryState.value,
            )
        }

    @Test
    fun prunedSavedMessageFetchesExactSourceBeforeChatUiObservesState() =
        runTest {
            val target = channel.ircTarget
            val transport =
                RecordingTransport { line ->
                    if (line == "CHATHISTORY AROUND $target msgid=saved-remote 100") {
                        feed(":srv BATCH +saved chathistory $target")
                        feed("@batch=saved;msgid=saved-remote;time=2026-07-20T09:00:00.000Z :alice!u@host PRIVMSG $target :Restored source")
                        feed(":srv BATCH -saved")
                    }
                }
            val client = testClient(transport)
            client.start()
            try {
                runCurrent()
                val caps = "batch message-tags server-time draft/chathistory"
                transport.feed(":srv CAP * LS :$caps")
                runCurrent()
                transport.feed(":srv CAP me ACK :$caps")
                transport.feed(":srv 005 me CHATHISTORY=100 MSGREFTYPES=msgid :supported")
                transport.feed(":srv 001 me :Welcome")
                runCurrent()
                val vm =
                    viewModel(
                        channel,
                        FakeConnectionManager(network.id, client = client),
                        messages = seamRepository(),
                        jumpToMsgid = "saved-remote",
                    )

                val (jump) =
                    combine(vm.jumpTarget, vm.entryState, ::Pair)
                        .first { (position, entry) -> position != null || entry is EntryPositionState.Unresolved }
                val restored = db.messageDao().byMsgid(channel.id, "saved-remote")
                assertEquals("Restored source", restored?.text)
                assertEquals(restored?.id, checkNotNull(jump).expectedEventId)
            } finally {
                client.stop()
            }
        }

    @Test
    fun `coalesced saved viewport follows canonical event and retains pixel offset`() =
        runTest {
            val winnerId =
                db
                    .messageDao()
                    .insertAll(
                        listOf(message(channel.id, "history", "server-id", "alice").copy(serverTime = 500)),
                    ).single()
            val loserId =
                db
                    .messageDao()
                    .insertAll(
                        listOf(message(channel.id, "live", null, "alice").copy(serverTime = 200)),
                    ).single()
            val positions =
                ChatScrollPositionStore().apply {
                    put(
                        channel.id,
                        ChatScrollPosition(
                            index = 1,
                            offset = 37,
                            msgid = null,
                            serverTime = 200,
                            rowId = loserId,
                        ),
                    )
                }
            val vm =
                viewModel(
                    channel,
                    FakeConnectionManager(network.id),
                    scrollPositions = positions,
                )
            vm.state.first { it.buffer != null }
            vm.onResume()
            val restored = vm.initialTarget.first { it != null }
            assertEquals(1, restored?.index)
            assertEquals(37, restored?.offset)
            assertEquals(loserId, restored?.expectedEventId)
            assertTrue(restored?.fromSavedPosition == true)
            vm.onInitialPositionHandled()
            vm.saveScrollPosition(checkNotNull(positions.get(channel.id)))
            assertEquals(null, vm.initialTarget.value)

            db.canonicalTimelineDao().upsertEventRedirect(EventRedirectEntity(loserId, winnerId))
            db.messageDao().deleteById(loserId)

            val redirected = vm.initialTarget.first { it != null }
            assertEquals(0, redirected?.index)
            assertEquals(37, redirected?.offset)
            assertEquals(winnerId, redirected?.expectedEventId)
            assertTrue(redirected?.fromSavedPosition == true)
            assertEquals(winnerId, positions.get(channel.id)?.rowId)
            assertEquals(500L, positions.get(channel.id)?.serverTime)
            assertEquals(37, positions.get(channel.id)?.offset)
        }

    @Test
    fun `leaving at the bottom still enters at the divider when unread arrived while away`() =
        runTest {
            // The most common flow there is: read to the bottom, leave, messages arrive, tap the room
            // again. The park says where the reader STOPPED, which is a different question from what
            // they have not seen, so it cannot outrank the divider: entering at the newest row buries
            // the "N new messages" divider somewhere above the viewport, and the reader has to scroll
            // BACKWARDS past the new messages to find out what they missed.
            //
            // Same shape as the divider-entry case above, which resolves the unread anchor to index
            // 515 — so this asserts the divider survives a park, not merely that both agree.
            val markerId =
                db
                    .messageDao()
                    .insertAll(
                        listOf(message(channel.id, "marker", null, "alice").copy(serverTime = 100, dedupKey = "marker")),
                    ).single()
            val historyIds =
                db.messageDao().insertAll(
                    (1..513).map { ordinal ->
                        message(channel.id, "history-$ordinal", null, "alice").copy(
                            serverTime = 100L + ordinal,
                            dedupKey = "history-$ordinal",
                        )
                    },
                )
            db.messageDao().insertAll(
                (1..3).map { ordinal ->
                    message(channel.id, "live-$ordinal", "live-$ordinal", "alice").copy(
                        serverTime = 1_000L + ordinal,
                        dedupKey = "live-$ordinal",
                    )
                },
            )
            // The reader was following the conversation when they navigated away, which clears the
            // saved viewport and records the park.
            val positions =
                ChatScrollPositionStore().apply {
                    recordFurthestDisplayed(channel.id, TimelineAnchor(100, markerId, markerId))
                    markParkedAtBottom(channel.id)
                }

            val vm =
                viewModel(
                    channel.copy(localReadAnchorTime = 100, localReadAnchorEventId = markerId),
                    FakeConnectionManager(network.id),
                    messages =
                        FakeMessageRepository(
                            events = listOf(checkNotNull(db.messageDao().byCanonicalId(historyIds.first()))),
                            newerCount = 515,
                        ),
                    scrollPositions = positions,
                )
            vm.state.first { it.buffer != null }

            val target = checkNotNull(vm.initialTarget.first { it != null })
            // The oldest unread row, with the frozen divider drawn above it, at the top of the window.
            assertEquals(515, target.index)
            assertEquals(historyIds.first(), target.expectedEventId)
            assertTrue(target.placeAtTop)
            assertTrue(target.forceScrollOnEntry)
            assertFalse(target.fromSavedPosition)
            // The entry target and the frozen divider name the same row: the divider is drawn on the
            // first row NEWER than its marker, and that marker is this row minus one.
            val divider = checkNotNull(vm.unreadEntrySnapshot.first { it != null })
            assertEquals(historyIds.first() - 1L, divider.marker.eventId)
        }

    @Test
    fun `leaving at the bottom returns to the bottom when nothing is unread`() =
        runTest {
            // The other half of the rule, and the whole reason the park is recorded at all: a follower
            // who left a caught-up room comes back to the newest row rather than to the read marker.
            // Absence of a saved viewport cannot carry that on its own — it is also what a room nobody
            // has opened looks like, and that one falls back to the marker.
            val ids = seedFiveRows()
            val positions =
                ChatScrollPositionStore().apply {
                    recordFurthestDisplayed(channel.id, TimelineAnchor(100, ids.first(), ids.first()))
                    markParkedAtBottom(channel.id)
                }

            val vm =
                viewModel(
                    channel.copy(localReadAnchorTime = 500, localReadAnchorEventId = ids.last()),
                    FakeConnectionManager(network.id),
                    messages = realCounts(),
                    scrollPositions = positions,
                )
            vm.state.first { it.buffer != null }

            val target = checkNotNull(vm.initialTarget.first { it != null })
            assertEquals(0, target.index)
            assertFalse("the newest row is a position, not a divider placement", target.placeAtTop)
            assertNull(vm.unreadEntrySnapshot.value)
        }

    @Test
    fun `a never-read room with stored rows enters at the divider its badge promises`() =
        runTest {
            // The chat-list cue COALESCEs a missing read anchor to time zero and counts every visible
            // row, so a room that has never been read shows "N new messages" — while entry used to
            // skip unread resolution entirely without a marker and silently park at the bottom with no
            // divider. The epoch anchor closes that split: first open of a room someone else has
            // written to lands at the oldest unread row like any other unread entry.
            val ids =
                db.messageDao().insertAll(
                    (1..3).map { ordinal ->
                        message(channel.id, "unread-$ordinal", "m$ordinal", "alice").copy(
                            serverTime = 100L * ordinal,
                            dedupKey = "unread-$ordinal",
                        )
                    },
                )
            val vm =
                viewModel(
                    channel,
                    FakeConnectionManager(network.id),
                    messages =
                        FakeMessageRepository(
                            events = listOf(checkNotNull(db.messageDao().byCanonicalId(ids.first()))),
                            counts = MessageVisibilityReader(db),
                        ),
                )
            vm.state.first { it.buffer != null }

            val target = checkNotNull(vm.initialTarget.first { it != null })
            assertEquals(2, target.index)
            assertEquals(ids.first(), target.expectedEventId)
            assertEquals(100L, target.serverTime)
            assertTrue(target.placeAtTop)
            val divider = checkNotNull(vm.unreadEntrySnapshot.first { it != null })
            assertEquals(ids.first() - 1L, divider.marker.eventId)
        }

    @Test
    fun `an unread incoming file offer anchors the divider like any chat row`() =
        runTest {
            // The chat-list cue counts payload-bearing DCC_TRANSFER rows, so a parked room whose only
            // unread is a file offer shows a badge — and the unread anchor must resolve the same row,
            // or the follower enters at the bottom with no divider under a badge that promised one.
            val markerId =
                db
                    .messageDao()
                    .insertAll(
                        listOf(message(channel.id, "marker", "marker", "alice").copy(serverTime = 100)),
                    ).single()
            val offerId =
                db
                    .messageDao()
                    .insertAll(
                        listOf(
                            message(channel.id, "offer", "offer-1", "alice").copy(
                                serverTime = 200,
                                kind = MessageKind.DCC_TRANSFER,
                                eventPayload = "payload-v1",
                            ),
                        ),
                    ).single()
            val positions = ChatScrollPositionStore().apply { markParkedAtBottom(channel.id) }
            val vm =
                viewModel(
                    channel.copy(localReadAnchorTime = 100, localReadAnchorEventId = markerId),
                    FakeConnectionManager(network.id),
                    messages =
                        FakeMessageRepository(
                            events = listOf(checkNotNull(db.messageDao().byCanonicalId(offerId))),
                            counts = MessageVisibilityReader(db),
                        ),
                    scrollPositions = positions,
                )
            vm.state.first { it.buffer != null }

            val target = checkNotNull(vm.initialTarget.first { it != null })
            assertEquals(offerId, target.expectedEventId)
            assertTrue(target.placeAtTop)
            val divider = checkNotNull(vm.unreadEntrySnapshot.first { it != null })
            assertEquals(offerId - 1L, divider.marker.eventId)
        }

    @Test
    fun `sending abandons the entry position and its post-catch-up correction`() =
        runTest {
            // At the live end, a send abandons the one-shot positioning just as the newest FAB does,
            // so the echoed row can follow immediately even when catch-up has not finished.
            val markerId =
                db
                    .messageDao()
                    .insertAll(
                        listOf(message(channel.id, "marker", null, "alice").copy(serverTime = 100, dedupKey = "marker")),
                    ).single()
            db.messageDao().insertAll(
                (1..5).map { ordinal ->
                    message(channel.id, "unread-$ordinal", "unread-$ordinal", "alice").copy(
                        serverTime = 1_000L + ordinal,
                        dedupKey = "unread-$ordinal",
                    )
                },
            )
            val manager = FakeConnectionManager(network.id, historyPending = setOf(network.id))
            val vm =
                viewModel(
                    channel.copy(localReadAnchorTime = 100, localReadAnchorEventId = markerId),
                    manager,
                )
            vm.state.first { it.buffer != null }
            // Entry is published from at-rest data even though catch-up is still running.
            checkNotNull(vm.initialTarget.first { it != null })
            assertEquals(EntryPositionState.Pending, vm.entryState.value)

            vm.saveDraft("hello there")
            vm.submit("hello there", {}, {}).join()

            // The author is at the live bottom now; entry settles so the follow machinery arms and
            // the echoed row is classified as a live arrival instead of landing above a dead gate.
            assertEquals(EntryPositionState.Settled, vm.entryState.value)
            assertNull(vm.initialTarget.value)
            assertEquals(listOf(SentMessage(channel.id, "hello there", null)), manager.messages)

            // Catch-up delivering older unread afterwards must not fire the correction and yank the
            // viewport away from the message that was just sent.
            db.messageDao().insertAll(
                listOf(message(channel.id, "caught up", "m101", "alice").copy(serverTime = 101)),
            )
            manager.finishHistoryCatchUp(network.id)
            advanceUntilIdle()
            assertNull(vm.initialTarget.value)
        }

    @Test
    fun `sending from history preserves the pending entry and its post-catch-up correction`() =
        runTest {
            val rows = seedFiveRows()
            val enteredRoom = channel.copy(localReadAnchorTime = 100, localReadAnchorEventId = rows.first())
            db.bufferDao().update(enteredRoom)
            val buffers =
                object : BufferRepository by FakeBufferRepository(enteredRoom) {
                    override fun observeChatList(): Flow<List<ChatListRow>> = flow { awaitCancellation() }
                }
            val manager = FakeConnectionManager(network.id, client = testClient(), historyPending = setOf(network.id))
            val messages = FakeMessageRepository(events = listOf(checkNotNull(db.messageDao().byCanonicalId(rows[1]))))
            val vm = viewModel(enteredRoom, manager, messages = messages, buffers = buffers)
            vm.state.first { it.buffer != null }
            val target = checkNotNull(vm.initialTarget.first { it != null })
            val intent = vm.entryPositionIntent.value
            assertEquals(rows[1], target.expectedEventId)
            assertEquals(EntryPositionState.Pending, vm.entryState.value)

            vm.saveDraft("hello there")
            vm.submit("hello there", {}, followNewest = false).join()

            assertEquals(listOf(SentMessage(channel.id, "hello there", null)), manager.messages)
            assertEquals(EntryPositionState.Pending, vm.entryState.value)
            assertEquals(target, vm.initialTarget.value)
            assertEquals(intent, vm.entryPositionIntent.value)

            val caughtUpId =
                db
                    .messageDao()
                    .insertAll(
                        listOf(message(channel.id, "caught up", "m101", "alice").copy(serverTime = 101)),
                    ).single()
            messages.resolvedById = checkNotNull(db.messageDao().byCanonicalId(caughtUpId))
            manager.finishHistoryCatchUp(network.id)
            vm.initialTarget.first { it?.expectedEventId == caughtUpId }
        }

    /** Five rows, oldest first, at serverTime 100..500. Index 0 is the newest. */
    private suspend fun seedFiveRows(): List<Long> =
        db.messageDao().insertAll(
            (1..5).map { ordinal ->
                message(channel.id, "row$ordinal", "m$ordinal", "alice").copy(
                    serverTime = 100L * ordinal,
                    dedupKey = "row$ordinal",
                )
            },
        )

    /**
     * A parked viewport, and optionally the deepest row this process displayed in the room.
     * [displayed] is `(rowId, serverTime)`, the same shape the screen reports after a measure pass.
     */
    private fun savedAt(
        rowId: Long,
        msgid: String,
        serverTime: Long,
        offset: Int = 0,
        displayed: Pair<Long, Long>? = null,
    ) = ChatScrollPositionStore().apply {
        put(
            channel.id,
            ChatScrollPosition(
                index = 0,
                offset = offset,
                msgid = msgid,
                serverTime = serverTime,
                rowId = rowId,
            ),
        )
        displayed?.let { (id, time) ->
            recordFurthestDisplayed(channel.id, TimelineAnchor(time, id, id))
        }
    }

    /** Counts every entry index from the one real database, the way the shipped repository does. */
    private fun realCounts() = FakeMessageRepository(counts = MessageVisibilityReader(db))

    @Test
    fun `a fully read room reopens at the saved viewport rather than the read marker`() =
        runTest {
            // The reported defect, at the level that decides it. Enter, scroll up, back out, re-enter:
            // the room is fully read, so it has no unread anchor and the saved viewport is the ONLY
            // statement of where the reader was. Entry used to divert to the read marker whenever the
            // room had a read anchor at all — which is every room anyone has ever opened — so the saved
            // position was resolved only for rooms that had never been read, and the restore silently
            // never happened.
            val ids = seedFiveRows()
            val parked = ids.first()
            val vm =
                viewModel(
                    channel.copy(localReadAnchorTime = 500, localReadAnchorEventId = ids.last()),
                    FakeConnectionManager(network.id),
                    scrollPositions = savedAt(parked, "m1", serverTime = 100, offset = 12, displayed = parked to 100L),
                )
            vm.state.first { it.buffer != null }

            val target = checkNotNull(vm.initialTarget.first { it != null })
            assertTrue("a fully-read room must reopen where the reader parked", target.fromSavedPosition)
            assertEquals(4, target.index)
            assertEquals(12, target.offset)
            assertEquals(parked, target.expectedEventId)
        }

    @Test
    fun `a viewport parked deeper than the unread boundary survives new messages`() =
        runTest {
            // Unread arrived while the reader was away, but they had parked FURTHER back in history
            // than where the unread starts. Entering at the unread row would drag them forward, out of
            // the history they were reading, and past nothing they had not already chosen to skip: the
            // unread run stays below the restored viewport, in their forward scroll direction.
            val ids = seedFiveRows()
            val parked = ids.first()
            val vm =
                viewModel(
                    channel.copy(localReadAnchorTime = 400, localReadAnchorEventId = ids[3]),
                    FakeConnectionManager(network.id),
                    // The unread boundary is the newest row (index 0); the parked viewport is four deep.
                    // Counted from the same database as the saved viewport, so the comparison the rule makes
                    // is between two indices in one domain rather than against a constant.
                    messages = realCounts(),
                    scrollPositions = savedAt(parked, "m1", serverTime = 100),
                )
            vm.state.first { it.buffer != null }

            val target = checkNotNull(vm.initialTarget.first { it != null })
            assertTrue("the deeper of the two anchors wins", target.fromSavedPosition)
            assertEquals(4, target.index)
            assertEquals(parked, target.expectedEventId)
        }

    @Test
    fun `unread older than the saved viewport still opens at the first unread row`() =
        runTest {
            // The other side of the same rule, and the one the required E2E reopen depends on: a
            // backfill landed unread history OLDER than where the reader parked. Restoring the parked
            // viewport would leave that unread run above them, unseen and unreachable without scrolling
            // backwards, so the first unread row keeps the entry and its top placement.
            val ids = seedFiveRows()
            val vm =
                viewModel(
                    channel.copy(localReadAnchorTime = 100, localReadAnchorEventId = ids.first()),
                    FakeConnectionManager(network.id),
                    // The unread boundary is three rows deep; the parked viewport is one. Both counted from
                    // the one database, so this pins depths rather than a constant against a real index.
                    messages = realCounts(),
                    scrollPositions = savedAt(ids[3], "m4", serverTime = 400),
                )
            vm.state.first { it.buffer != null }

            val target = checkNotNull(vm.initialTarget.first { it != null })
            assertFalse("unread deeper than the park must not be skipped past", target.fromSavedPosition)
            assertEquals(3, target.index)
            assertTrue(target.placeAtTop)
        }

    @Test
    fun `a reader working forward through unread reopens where they got to`() =
        runTest {
            // The case the deeper-of rule cannot reach on its own. The reader ENTERED at the unread
            // divider three rows back, read forward, and left one row from the bottom. The read marker
            // did not move — advancing it needs the effective bottom (shouldMarkReadFromViewport) — so
            // the first unread row is still the divider they started from, and depth alone would send
            // them straight back to it on every reopen until they once reached the bottom.
            //
            // This is the SAME shape as the test above: park newer than first-unread. What separates
            // them is the watermark, which says the reader already had that divider row on screen.
            val ids = seedFiveRows()
            val vm =
                viewModel(
                    channel.copy(localReadAnchorTime = 100, localReadAnchorEventId = ids.first()),
                    FakeConnectionManager(network.id),
                    messages = realCounts(),
                    scrollPositions =
                        savedAt(
                            ids[3],
                            "m4",
                            serverTime = 400,
                            // Entered at the divider (index 3) and worked forward to index 1.
                            displayed = ids[1] to 200L,
                        ),
                )
            vm.state.first { it.buffer != null }

            val target = checkNotNull(vm.initialTarget.first { it != null })
            assertTrue("200 rows of reading must not be reset", target.fromSavedPosition)
            assertEquals(1, target.index)
            assertEquals(ids[3], target.expectedEventId)
        }

    @Test
    fun `unread the reader has never displayed still wins over the park`() =
        runTest {
            // The required E2E reopen, in miniature, and the boundary of the watermark rule: the unread
            // run reaches ONE row deeper than anything that has been on screen, so it is genuinely
            // unseen history above the viewport and must keep the entry and its top placement. The park
            // and the read marker are identical to the test above; only the watermark differs.
            val ids = seedFiveRows()
            val vm =
                viewModel(
                    channel.copy(localReadAnchorTime = 100, localReadAnchorEventId = ids.first()),
                    FakeConnectionManager(network.id),
                    messages = realCounts(),
                    scrollPositions =
                        savedAt(
                            ids[3],
                            "m4",
                            serverTime = 400,
                            // Displayed down to index 2; the first unread row sits at 3.
                            displayed = ids[2] to 300L,
                        ),
                )
            vm.state.first { it.buffer != null }

            val target = checkNotNull(vm.initialTarget.first { it != null })
            assertFalse("unseen unread history must not be stranded above the viewport", target.fromSavedPosition)
            assertEquals(3, target.index)
            assertTrue(target.placeAtTop)
        }

    @Test
    fun `a deep forward reader materializes the exact saved viewport`() =
        runTest {
            // A forward reader restores the park, not the deeper unread boundary. Both candidates
            // are beyond the newest load; the chosen row and its pixel offset must survive paging.
            val ids =
                db.messageDao().insertAll(
                    (1..700).map { ordinal ->
                        message(channel.id, "row$ordinal", "m$ordinal", "alice").copy(
                            serverTime = ordinal.toLong(),
                            dedupKey = "row$ordinal",
                        )
                    },
                )
            val messages = realCounts()
            val vm =
                viewModel(
                    channel.copy(localReadAnchorTime = 1, localReadAnchorEventId = ids.first()),
                    FakeConnectionManager(network.id),
                    messages = messages,
                    scrollPositions =
                        savedAt(
                            ids[20],
                            "m21",
                            serverTime = 21,
                            offset = 37,
                            // Entered at the first unread row (index 698) and read forward to the park (679).
                            displayed = ids[1] to 2L,
                        ),
                )
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.messageGeneration.filterNotNull().collectLatest { it.pages.collect { } } }

            assertEquals(ViewportRefreshAnchor.Parked(ids[20]), messages.firstViewportAnchor.await())
            val target = checkNotNull(vm.initialTarget.first { it != null })
            assertEquals(679, target.index)
            assertEquals(ids[20], target.expectedEventId)
            assertEquals("m21", target.expectedMsgid)
            assertEquals(37, target.offset)
            assertTrue(target.fromSavedPosition)
            assertFalse(target.placeAtTop)
            val spec = checkNotNull(vm.messageGeneration.first { it != null }).spec
            val page =
                db.messageDao().pagingSource(messagePagingQuery(channel.id, spec)).load(
                    PagingSource.LoadParams.Refresh(
                        key = messages.firstInitialKey.await(),
                        loadSize = MESSAGE_PAGING_CONFIG.initialLoadSize,
                        placeholdersEnabled = true,
                    ),
                ) as PagingSource.LoadResult.Page<Int, MessageEntity>
            val localTargetIndex = target.index - page.itemsBefore
            assertEquals(ids[20], page.data[localTargetIndex].id)
            assertEquals(ids[21], page.data[localTargetIndex - 1].id)
            assertEquals(ids[19], page.data[localTargetIndex + 1].id)
        }

    @OptIn(androidx.paging.ExperimentalPagingApi::class)
    @Test
    fun `retained native pages preserve a fresh saved target and offset for each visit`() =
        runTest {
            val ids =
                db.messageDao().insertAll(
                    (1..900).map { ordinal ->
                        message(channel.id, "row$ordinal", "m$ordinal", "alice").copy(
                            serverTime = ordinal.toLong(),
                            dedupKey = "row$ordinal",
                        )
                    },
                )
            val repository =
                MessageRepositoryImpl(
                    db.bufferDao(),
                    db.networkIdentityDao(),
                    db,
                    db.reactionDao(),
                    ChatHistoryMediatorFactory { _, _, _ ->
                        object : androidx.paging.RemoteMediator<Int, MessageEntity>() {
                            override suspend fun initialize(): InitializeAction = InitializeAction.SKIP_INITIAL_REFRESH

                            override suspend fun load(
                                loadType: androidx.paging.LoadType,
                                state: androidx.paging.PagingState<Int, MessageEntity>,
                            ): MediatorResult = MediatorResult.Success(true)
                        }
                    },
                    db.historyGapDao(),
                    ioDispatcher = UnconfinedTestDispatcher(testScheduler),
                )
            val settings = FakeSettingsRepository()
            val owner = CoroutineScope(SupervisorJob() + UnconfinedTestDispatcher(testScheduler))
            val cache =
                io.github.trevarj.motd.data.repo
                    .ChatPageCache(repository, db, UnconfinedTestDispatcher(testScheduler))
            cache.start(
                owner,
                object : io.github.trevarj.motd.service.AppVisibility {
                    override val onScreen = MutableStateFlow(true)
                },
                settings.settings,
            )
            var firstPages: Flow<PagingData<MessageEntity>>? = null
            try {
                for (offset in listOf(71, 93)) {
                    val positions = savedAt(ids[713], "m714", serverTime = 714, offset = offset)
                    val vm =
                        viewModel(
                            channel.copy(localReadAnchorTime = 900, localReadAnchorEventId = ids.last()),
                            FakeConnectionManager(network.id),
                            messages = repository,
                            settings = settings,
                            scrollPositions = positions,
                        )
                    val presenter =
                        object : androidx.paging.PagingDataPresenter<MessageEntity>(UnconfinedTestDispatcher(testScheduler)) {
                            override suspend fun presentPagingDataEvent(event: androidx.paging.PagingDataEvent<MessageEntity>) = Unit
                        }
                    var generation: ChatPagingGeneration? = null
                    val collection =
                        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                            vm.retainedMessageGenerations(cache).collectLatest {
                                generation = it
                                it.pages.collectLatest(presenter::collectFrom)
                            }
                        }
                    val target = checkNotNull(vm.initialTarget.first { it != null })
                    val idle =
                        presenter.loadStateFlow.filterNotNull().first {
                            it.refresh is androidx.paging.LoadState.NotLoading &&
                                it.prepend is androidx.paging.LoadState.NotLoading &&
                                it.append is androidx.paging.LoadState.NotLoading
                        }

                    fun targetSnapshot(): Pair<androidx.paging.ItemSnapshotList<MessageEntity>, MessageEntity>? {
                        val snapshot = presenter.snapshot()
                        return snapshot.getOrNull(target.index)?.let { snapshot to it }
                    }

                    val materializedTarget = CompletableDeferred<Pair<androidx.paging.ItemSnapshotList<MessageEntity>, MessageEntity>>()
                    val targetListener: () -> Unit = {
                        val targetSnapshot = targetSnapshot()
                        if (targetSnapshot != null) materializedTarget.complete(targetSnapshot)
                    }
                    presenter.addOnPagesUpdatedListener(targetListener)
                    val (snapshot, targetMessage) =
                        try {
                            targetSnapshot() ?: materializedTarget.await()
                        } finally {
                            presenter.removeOnPagesUpdatedListener(targetListener)
                        }
                    val current = checkNotNull(generation)
                    val nativeSlot = checkNotNull(current.lease).entry
                    nativeSlot.presented(nativeSlot.attachPresenter(), snapshot, idle)
                    assertEquals(186, target.index)
                    assertEquals(offset, target.offset)
                    assertEquals(ids[713], target.expectedEventId)
                    assertEquals("m714", target.expectedMsgid)
                    assertTrue(target.fromSavedPosition)
                    assertTrue(positionTargetMatches(target, targetMessage))
                    assertEquals(EntryPositionState.Pending, vm.entryState.value)
                    assertNull(vm.unreadEntrySnapshot.value)
                    if (firstPages == null) firstPages = current.pages else assertTrue(firstPages === current.pages)
                    vm.onInitialPositionHandled()
                    vm.saveScrollPosition(
                        ChatScrollPosition(index = 186, offset = offset, msgid = "m714", serverTime = 714, rowId = ids[713]),
                    )
                    collection.cancelAndJoin()
                    // A newer visit changed the room-wide park while this entry was covered.
                    positions.markParkedAtBottom(channel.id)
                    val resumed = CompletableDeferred<ChatPagingGeneration>()
                    val resumedCollection =
                        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                            vm.retainedMessageGenerations(cache).collect { resumed.complete(it) }
                        }
                    val adopted = resumed.await()
                    val restored = checkNotNull(vm.initialTarget.first { it != null })
                    assertEquals("covered visits restore their own row, not another visit's bottom", ids[713], restored.expectedEventId)
                    assertEquals(186, restored.index)
                    assertEquals(offset, restored.offset)
                    assertTrue(adopted.pages === current.pages)
                    assertEquals("this is the same visit, not a new frozen unread snapshot", EntryPositionState.Settled, vm.entryState.value)
                    vm.onInitialPositionHandled()
                    resumedCollection.cancelAndJoin()
                    // The second visit must not depend on a coroutine or callback in the first VM.
                    vm.viewModelScope.cancel()
                }
            } finally {
                checkNotNull(owner.coroutineContext[kotlinx.coroutines.Job]).cancelAndJoin()
            }
        }

    // --- the timeline's history rule: demand -> gate -> SeamLoadingRule -> HistoryGapFiller -------
    //
    // Models the store geometry the `unreadHistoryEntersAtMarkerAndRemainsCanonical` E2E journey
    // reaches just before it opens the room: a read marker, the 49-row reconnect catch-up island
    // above it, and the recoverable gap between them, one row below the parked viewport.
    //
    // This wiring had no coverage at any level below that journey. Everything DOWNSTREAM of
    // `HistoryGapFiller.fillGap` is pinned by `RecentPagingAppendReproTest`, and `SeamLoadingRule`
    // and `seamsWithinPrefetch` are pinned as pure functions by `ChatModelsTest` — but no ViewModel
    // test ever passed a `gapFiller`, so every one of them ran against `NoopHistoryGapFiller` and
    // could not have observed a fill being requested at all.

    /** The one seam a fill can be observed at: records what the timeline's rule decided to load. */
    private class RecordingGapFiller : HistoryGapFiller {
        override val fillsInFlight = MutableStateFlow<Set<Long>>(emptySet())
        val requests = mutableListOf<Pair<Long, Long>>()

        override suspend fun fillGap(
            roomId: Long,
            gapId: Long,
            automatic: Boolean,
        ): GapFillProgress {
            requests += roomId to gapId
            return GapFillProgress.MOVED
        }

        override suspend fun drainGaps(
            roomId: Long,
            client: IrcClient,
            isCurrent: () -> Boolean,
        ): GapFillProgress = error("The timeline only requests named gaps")
    }

    /** Rows are newest-first on screen, so index 0 is the newest catch-up row. */
    private data class SeamFixture(
        val markerId: Long,
        val oldestCatchUpId: Long,
        val gapId: Long,
    )

    /**
     * 50 already-read rows, 49 catch-up rows above them, and the catch-up gap between the two
     * islands. The gap is hand-inserted rather than driven through `persistHistoryPageResult`
     * because the production writer's shape is already pinned by `ReconnectGapPresentationTest` and
     * `RecentPagingAppendReproTest`; what is under test here starts at the seam the store publishes.
     * Both edges carry an eventId and no msgid, which is what soju's `MSGREFTYPES=timestamp` wire
     * leaves behind (the journal's `boundary_has_msgid=false`).
     */
    private suspend fun seedCatchUpSeam(): SeamFixture {
        val readIds =
            db.messageDao().insertAll(
                (1..50).map { ordinal ->
                    message(channel.id, "read-$ordinal", null, "alice")
                        .copy(serverTime = ordinal.toLong(), dedupKey = "read-$ordinal")
                },
            )
        val catchUpIds =
            db.messageDao().insertAll(
                (212..260).map { ordinal ->
                    message(channel.id, "row$ordinal", null, "alice")
                        .copy(serverTime = ordinal.toLong(), dedupKey = "row$ordinal")
                },
            )
        val gapId =
            db.historyGapDao().insert(
                HistoryGapEntity(
                    roomId = channel.id,
                    olderMsgid = null,
                    olderServerTime = 50,
                    olderEventId = readIds.last(),
                    newerMsgid = null,
                    newerServerTime = 212,
                    newerEventId = catchUpIds.first(),
                    recoverable = true,
                ),
            )
        return SeamFixture(readIds.last(), catchUpIds.first(), gapId)
    }

    /**
     * The window the fixture's viewport is looking at, newest first, exactly as Paging presents it.
     *
     * Loaded straight from the DAO rather than through the Pager: what the seam cases need from it
     * is the IDENTITY of the row at a given index, which is what the rule now measures depth in.
     */
    private suspend fun seamWindow(): List<MessageEntity> =
        (
            db
                .messageDao()
                .pagingSource(
                    messagePagingQuery(channel.id, MessageVisibilitySpec()),
                ).load(
                    PagingSource.LoadParams.Refresh(key = null, loadSize = 200, placeholdersEnabled = false),
                ) as PagingSource.LoadResult.Page<Int, MessageEntity>
        ).data

    /** The room the fixture entered: read up to the marker, so entry parks at the first unread. */
    private fun enteredAtMarker(fixture: SeamFixture) = channel.copy(localReadAnchorTime = 50, localReadAnchorEventId = fixture.markerId)

    /** A real repository, because `FakeMessageRepository` publishes no seams and never could. */
    @OptIn(androidx.paging.ExperimentalPagingApi::class)
    private fun seamRepository() =
        MessageRepositoryImpl(
            bufferDao = db.bufferDao(),
            networkIdentityDao = db.networkIdentityDao(),
            db = db,
            reactionDao = db.reactionDao(),
            mediatorFactory = ChatHistoryMediatorFactory { _, _, _ -> error("paging is not exercised here") },
            historyGapDao = db.historyGapDao(),
        )

    private fun roomBuffers() = roomBuffers(db)

    /** A live network whose CHATHISTORY negotiation finished: the gate's `historyReady` input. */
    private fun readyHistoryManager() =
        FakeConnectionManager(
            network.id,
            historyAvailability = HistoryAvailability.Ready(setOf(HistoryReferenceType.TIMESTAMP), 100),
        )

    @Test
    fun `the opened unread viewport reports the catch-up seam`() =
        runTest {
            // The negative control for everything below: with the whole window materialized and no
            // placeholders, the demand FUNCTION cannot abstain at this geometry. If this ever fails the
            // fixture was seeded wrong and the wiring assertions below mean nothing.
            val fixture = seedCatchUpSeam()
            val window = seamWindow()
            val seams = seamRepository().observeTimelineSeams(channel.id, MessageVisibilitySpec()).first()

            assertEquals("both islands are materialized", 99, window.size)
            assertEquals(
                "the seam sits directly above the oldest catch-up row",
                48,
                window.indexOfFirst { it.id == fixture.oldestCatchUpId },
            )
            assertEquals(fixture.gapId, seams.single().gapId)
            assertTrue("the catch-up gap is still fillable", seams.single().recoverable)

            // The journal's own viewport: `after_index=39`, seam one row below the visible end.
            assertEquals(
                setOf(fixture.gapId),
                seamsWithinPrefetch(
                    firstVisibleIndex = 39,
                    lastVisibleIndex = 49,
                    itemCount = window.size,
                    peek = { window.getOrNull(it) },
                    seams = seams,
                ),
            )
        }

    @Test
    fun `opening at the unread marker requests a gap-directed fill`() =
        runTest {
            val fixture = seedCatchUpSeam()
            val window = seamWindow()
            val filler = RecordingGapFiller()
            val vm =
                viewModel(
                    enteredAtMarker(fixture),
                    readyHistoryManager(),
                    messages = seamRepository(),
                    gapFiller = filler,
                )
            vm.state.first { it.buffer != null }
            // The screen's side of entry, collapsed to its two observable effects: the room is on
            // screen, and the one-shot entry placement finished.
            vm.onResume()
            // Entry reads run on IO; draining the test scheduler does not await their result.
            val target = checkNotNull(vm.initialTarget.first { it != null })
            assertEquals(fixture.oldestCatchUpId, target.expectedEventId)
            vm.onInitialPositionHandled()
            advanceUntilIdle()

            vm.setSeamPrefetch(window[39].timelineAnchor(), olderEdgeIndex = 49, gapIds = setOf(fixture.gapId))
            advanceUntilIdle()

            assertEquals(listOf(channel.id to fixture.gapId), filler.requests)
        }

    @Test
    fun `Lazy rejects queued viewport history at the wire but a tap still fills`() =
        runTest {
            val fixture = seedCatchUpSeam()
            val window = seamWindow()
            val settings = FakeSettingsRepository()
            val manager = readyHistoryManager()
            val loader = HistoryPageLoader(processor)
            val coordinator =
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
            val requests = mutableListOf<ChatHistoryRequest>()
            val emptyPage =
                ChatHistoryResponse.Messages(
                    events = emptyList(),
                    oldest = null,
                    newest = null,
                    endOfHistory = true,
                    primaryMessageCount = 0,
                )
            val source =
                object : HistoryGapFillCoordinator.HistorySource {
                    override suspend fun availability() = HistoryAvailability.Ready(setOf(HistoryReferenceType.TIMESTAMP), 100)

                    override suspend fun chathistory(req: ChatHistoryRequest): ChatHistoryResponse {
                        requests += req
                        return emptyPage
                    }
                }
            val filler =
                object : HistoryGapFiller {
                    override val fillsInFlight = coordinator.fillsInFlight

                    override suspend fun fillGap(
                        roomId: Long,
                        gapId: Long,
                        automatic: Boolean,
                    ) = coordinator.fill(roomId, HistoryGapFillCoordinator.GapSelection.ById(gapId), source, automatic = automatic).progress

                    override suspend fun drainGaps(
                        roomId: Long,
                        client: IrcClient,
                        isCurrent: () -> Boolean,
                    ) = coordinator.drainGaps(roomId, source, isCurrent)
                }
            val vm =
                viewModel(
                    enteredAtMarker(fixture),
                    manager,
                    settings = settings,
                    messages = seamRepository(),
                    gapFiller = filler,
                )
            vm.state.first { it.buffer != null }
            vm.onResume()
            vm.onInitialPositionHandled()
            advanceUntilIdle()

            val manualRoom =
                db.bufferDao().insert(
                    BufferEntity(networkId = network.id, name = "#wire-holder", displayName = "#wire-holder", type = BufferType.CHANNEL),
                )
            val wireEntered = CompletableDeferred<Unit>()
            val releaseWire = CompletableDeferred<Unit>()
            val holder =
                launch {
                    loader.loadPage(
                        network.id,
                        manualRoom,
                        "#wire-holder",
                        HistoryPageLoader.Direction.LATEST,
                        object : HistoryPageLoader.HistorySource by source {
                            override suspend fun chathistory(req: ChatHistoryRequest): ChatHistoryResponse {
                                wireEntered.complete(Unit)
                                releaseWire.await()
                                return emptyPage
                            }
                        },
                    )
                }
            try {
                wireEntered.await()
                vm.setSeamPrefetch(window[39].timelineAnchor(), olderEdgeIndex = 49, gapIds = setOf(fixture.gapId))
                runCurrent()
                assertEquals(setOf(fixture.gapId), coordinator.fillsInFlight.value)

                settings.setHistorySyncMode(HistorySyncMode.LAZY)
                runCurrent()
                releaseWire.complete(Unit)
                holder.join()
                advanceUntilIdle()

                assertTrue(requests.isEmpty())
                assertFalse(fixture.gapId in vm.timelineSeams.value.failed)
                assertTrue(
                    db
                        .historyGapDao()
                        .forRoom(channel.id)
                        .single()
                        .recoverable,
                )
                vm.fillGap(fixture.gapId)
                advanceUntilIdle()
                assertEquals(listOf(channel.ircTarget), requests.map { it.target })
            } finally {
                holder.cancelAndJoin()
                vm.onPause()
            }
        }

    @Test
    fun `the opened unread viewport takes exactly one quantum while it stands still`() =
        runTest {
            // The required E2E's run-2 failure, below E2E. The journey settled on 262 rows against an
            // exact 199 because the rule granted two more quanta to a viewport nobody touched: the OLDER
            // edge re-measured (the seam's divider entered its loading state, then 50 rows landed under
            // the fold) and the gap's demand blinked out and back as its own fill receded it. Every
            // report below carries the SAME newest visible row, which is the whole point.
            val fixture = seedCatchUpSeam()
            val window = seamWindow()
            val filler = RecordingGapFiller()
            val vm =
                viewModel(
                    enteredAtMarker(fixture),
                    readyHistoryManager(),
                    messages = seamRepository(),
                    gapFiller = filler,
                )
            vm.state.first { it.buffer != null }
            vm.onResume()
            vm.onInitialPositionHandled()
            advanceUntilIdle()
            val parked = window[39].timelineAnchor()

            vm.setSeamPrefetch(parked, olderEdgeIndex = 49, gapIds = setOf(fixture.gapId))
            advanceUntilIdle()
            vm.setSeamPrefetch(parked, olderEdgeIndex = 50, gapIds = setOf(fixture.gapId))
            advanceUntilIdle()
            vm.setSeamPrefetch(parked, olderEdgeIndex = 51, gapIds = emptySet())
            advanceUntilIdle()
            vm.setSeamPrefetch(parked, olderEdgeIndex = 50, gapIds = setOf(fixture.gapId))
            advanceUntilIdle()

            assertEquals(listOf(channel.id to fixture.gapId), filler.requests)
        }

    @Test
    fun `a reader who scrolls deeper gets a second quantum`() =
        runTest {
            // The other side of the same rule, and the one over-tightening would break: the E2E closes
            // the rest of its gap with deliberate scrolls, so a viewport that really did move to an
            // older row must load again without a tap.
            val fixture = seedCatchUpSeam()
            val window = seamWindow()
            val filler = RecordingGapFiller()
            val vm =
                viewModel(
                    enteredAtMarker(fixture),
                    readyHistoryManager(),
                    messages = seamRepository(),
                    gapFiller = filler,
                )
            vm.state.first { it.buffer != null }
            vm.onResume()
            vm.onInitialPositionHandled()
            advanceUntilIdle()

            vm.setSeamPrefetch(window[39].timelineAnchor(), olderEdgeIndex = 49, gapIds = setOf(fixture.gapId))
            advanceUntilIdle()
            vm.setSeamPrefetch(window[44].timelineAnchor(), olderEdgeIndex = 54, gapIds = setOf(fixture.gapId))
            advanceUntilIdle()

            assertEquals(
                listOf(channel.id to fixture.gapId, channel.id to fixture.gapId),
                filler.requests,
            )
        }

    @Test
    fun `a pending entry never starts a fill`() =
        runTest {
            // The gate's whole purpose: a fetch started while the one-shot entry placement is still
            // moving the viewport would page against a list that is about to be re-placed underneath it.
            val fixture = seedCatchUpSeam()
            val window = seamWindow()
            val filler = RecordingGapFiller()
            val vm =
                viewModel(
                    enteredAtMarker(fixture),
                    readyHistoryManager(),
                    messages = seamRepository(),
                    gapFiller = filler,
                )
            vm.state.first { it.buffer != null }
            vm.onResume()
            advanceUntilIdle()

            vm.setSeamPrefetch(window[39].timelineAnchor(), olderEdgeIndex = 49, gapIds = setOf(fixture.gapId))
            advanceUntilIdle()

            assertTrue("entry has not settled", vm.entryState.value is EntryPositionState.Pending)
            assertEquals(emptyList<Pair<Long, Long>>(), filler.requests)
        }

    @Test
    fun `demand reported before entry settles is not lost`() =
        runTest {
            // The demand signal is EDGE-triggered on the screen: a viewport that never moves again
            // reports once. If the gate were closed at that instant and the retained demand were not
            // re-evaluated when it opens, the seam would never load however long the reader waits —
            // which is exactly the terminal state the E2E journey reported, with a recoverable gap in
            // reach and not one `gap_fill_*` record in the app's journal.
            val fixture = seedCatchUpSeam()
            val window = seamWindow()
            val filler = RecordingGapFiller()
            val vm =
                viewModel(
                    enteredAtMarker(fixture),
                    readyHistoryManager(),
                    messages = seamRepository(),
                    gapFiller = filler,
                )
            vm.state.first { it.buffer != null }
            vm.onResume()
            advanceUntilIdle()

            vm.setSeamPrefetch(window[39].timelineAnchor(), olderEdgeIndex = 49, gapIds = setOf(fixture.gapId))
            advanceUntilIdle()
            assertEquals(emptyList<Pair<Long, Long>>(), filler.requests)

            // No second demand report: the gate opening is the only new fact.
            vm.onInitialPositionHandled()
            advanceUntilIdle()

            assertEquals(listOf(channel.id to fixture.gapId), filler.requests)
        }

    private suspend fun seedContextUnread(): Pair<BufferEntity, List<MessageEntity>> {
        val markerId =
            db
                .messageDao()
                .insertAll(
                    listOf(
                        message(channel.id, "marker", null, "alice").copy(
                            serverTime = 100,
                            dedupKey = "context-marker",
                        ),
                    ),
                ).single()
        val unreadIds =
            db.messageDao().insertAll(
                listOf(
                    message(channel.id, "first unread", null, "alice").copy(
                        serverTime = 101,
                        dedupKey = "context-unread-1",
                    ),
                    message(channel.id, "second unread", null, "bob").copy(
                        serverTime = 102,
                        dedupKey = "context-unread-2",
                    ),
                ),
            )
        val unread = unreadIds.map { checkNotNull(db.messageDao().byCanonicalId(it)) }
        return channel.copy(localReadAnchorTime = 100, localReadAnchorEventId = markerId) to unread
    }

    private suspend fun seedTranslationSource(
        id: Long = 88,
        roomId: Long = channel.id,
    ): MessageEntity {
        val source = message(roomId, "\u0002Bonjour\u0002 👋\nSalut", "translation-$id", "alice", id)
        db.messageDao().insertAll(listOf(source))
        return requireNotNull(db.messageDao().byCanonicalId(id))
    }

    /** Hold real canonical reads at the suspend boundary, including cancellation-resistant returns. */
    private class HeldTranslationRepository(
        private val delegate: MessageRepository,
    ) : MessageRepository by delegate {
        class HeldRead(
            val nonCancellable: Boolean,
            val started: CompletableDeferred<Unit> = CompletableDeferred(),
            val release: CompletableDeferred<Unit> = CompletableDeferred(),
        )

        private var nextRead: HeldRead? = null
        val observedIds = mutableListOf<Long?>()
        var activeObservers = 0
            private set

        fun holdNextRead(nonCancellable: Boolean = false): HeldRead =
            HeldRead(nonCancellable).also {
                check(nextRead == null)
                nextRead = it
            }

        override suspend fun byId(id: Long): MessageEntity? {
            val held = nextRead
            nextRead = null
            val source = delegate.byId(id)
            if (held != null) {
                held.started.complete(Unit)
                if (held.nonCancellable) withContext(NonCancellable) { held.release.await() } else held.release.await()
            }
            return source
        }

        override fun observeReplyTarget(
            bufferId: Long,
            eventId: Long?,
            msgid: String?,
        ): Flow<MessageEntity?> =
            flow {
                observedIds += eventId
                ++activeObservers
                try {
                    emitAll(delegate.observeReplyTarget(bufferId, eventId, msgid))
                } finally {
                    --activeObservers
                }
            }
    }

    private fun viewModel(
        buffer: BufferEntity,
        manager: FakeConnectionManager,
        history: HistoryResyncController =
            HistoryResyncCoordinator(
                db = db,
                processor = processor,
                scope = CoroutineScope(Dispatchers.Unconfined),
                settingsRepository = FakeSettingsRepository(),
            ),
        messages: MessageRepository = FakeMessageRepository(),
        routeBufferId: Long = buffer.id,
        foreground: FakeForegroundBufferTracker = FakeForegroundBufferTracker(),
        scrollPositions: ChatScrollPositionStore = ChatScrollPositionStore(),
        settings: FakeSettingsRepository = FakeSettingsRepository(),
        buffers: BufferRepository = FakeBufferRepository(buffer, routeBufferId),
        jumpToMsgid: String? = null,
        jumpToTime: Long = 0,
        jumpToEventId: Long? = null,
        restoredState: Map<String, Any> = emptyMap(),
        // Injectable so a test can observe the write-through entry-position keys after transitions.
        savedStateHandle: SavedStateHandle = SavedStateHandle(),
        // The seam the timeline's history rule ends at. The production default is a Noop, so a test
        // that wants to observe a fill at all has to hand one in.
        gapFiller: HistoryGapFiller = NoopHistoryGapFiller,
        // Injectable so a test can push prefills at the exact store instance the VM listens to.
        drafts: ComposerDraftStore = ComposerDraftStore(db),
        replyPrefs: ReplyPrefs = FakeReplyPrefs(),
        ebooksPrefs: EbooksLabsPrefs = FakeEbooksLabsPrefs(),
        shares: PendingShareStore = PendingShareStore(),
        notificationSettings: NotificationSettings = NotificationSettings.Noop,
        clock: AppClock = AppClock(System::currentTimeMillis),
        reader: ReadAloudController? = null,
        callPrefs: io.github.trevarj.motd.call.CallPrefs =
            io.github.trevarj.motd.call
                .CallPrefs(ApplicationProvider.getApplicationContext()),
        identities: NetworkIdentityDao = db.networkIdentityDao(),
    ): ChatViewModel {
        val routeState = mutableMapOf<String, Any>("bufferId" to routeBufferId)
        jumpToMsgid?.let { routeState["jumpToMsgid"] = it }
        if (jumpToTime > 0) routeState["jumpToTime"] = jumpToTime
        jumpToEventId?.let { routeState["jumpToEventId"] = it }
        routeState.putAll(restoredState)
        routeState.forEach { (key, value) -> savedStateHandle[key] = value }
        return ChatViewModel(
            savedStateHandle = savedStateHandle,
            callPrefs = callPrefs,
            ioDispatcher = dispatcher,
            messageRepository = messages,
            bufferRepository = buffers,
            networkDao = db.networkDao(),
            networkIdentityDao = identities,
            networkIgnoreRepository = NetworkIgnoreRepositoryImpl(db, db.networkIgnoreDao(), db.bufferDao(), NetworkIgnoreCache(db.networkIgnoreDao())),
            dccTransferDao = db.dccTransferDao(),
            dccTransferController = FakeDccTransferController(),
            connectionManager = manager,
            typingTracker = FakeTypingTracker(),
            foregroundBufferTracker = foreground,
            linkPreviewRepository =
                object : LinkPreviewRepository {
                    override suspend fun preview(
                        url: String,
                        networkId: Long?,
                    ): LinkPreview? = null
                },
            draftStore = drafts,
            pendingShareStore = shares,
            scrollPositionStore = scrollPositions,
            historyPageLoader = HistoryPageLoader(processor),
            settingsRepository = settings,
            foolAccountStore = settings.accountStore,
            replyPrefs = replyPrefs,
            ebooksLabsPrefs = ebooksPrefs,
            visibilityReader = MessageVisibilityReader(db),
            historyResyncCoordinator = history,
            userDao = db.userDao(),
            contentPreviewPrefs = FakeContentPreviewPrefs(),
            audioMetadataRepository = FakeAudioMetadataRepository(),
            audioPlaybackController = FakeAudioPlaybackController(),
            gapFiller = gapFiller,
            notificationSettings = notificationSettings,
            clock = clock,
            readAloudController =
                reader ?: ReadAloudHarness(
                    ApplicationProvider.getApplicationContext(),
                    db,
                    CoroutineScope(SupervisorJob() + dispatcher),
                    foreground,
                    settings,
                ).controller,
        )
    }

    private fun testClient(transport: IrcTransport? = null) =
        IrcClient(
            config = IrcClientConfig("irc.example", 6697, true, "me", "me", "Me"),
            factory = TransportFactory { _, _, _, _, _ -> transport ?: error("transport is not used") },
            scope = CoroutineScope(SupervisorJob() + dispatcher),
        )

    private fun message(
        bufferId: Long,
        text: String,
        msgid: String?,
        sender: String,
        id: Long = 0,
    ) = MessageEntity(
        id = id,
        bufferId = bufferId,
        msgid = msgid,
        serverTime = 1,
        sender = sender,
        kind = MessageKind.PRIVMSG,
        text = text,
        dedupKey = msgid ?: "pending:$id",
    )

    private data class SentMessage(
        val bufferId: Long,
        val text: String,
        val replyTo: Long?,
        val channelContext: String? = null,
    )

    private data class SentReaction(
        val bufferId: Long,
        val msgid: String,
        val emoji: String,
    )

    private class FakeDccTransferController(
        private val onPrepareSend: suspend FakeDccTransferController.(Long, Uri, Boolean) -> PreparedDccSend = { _, _, _ ->
            error("DCC preparation must be set up by the test")
        },
    ) : DccTransferController {
        val sent = mutableListOf<PreparedDccSend>()
        var sendFailure: Exception? = null

        override fun observeAll(): Flow<List<DccTransferEntity>> = flowOf(emptyList())

        override fun observeForNetwork(networkId: Long): Flow<List<DccTransferEntity>> = flowOf(emptyList())

        override suspend fun acceptIncoming(
            transferId: Long,
            destinationUri: Uri,
            allowPrivateEndpoint: Boolean,
        ) = Unit

        override suspend fun reject(transferId: Long) = Unit

        override suspend fun removeRecord(transferId: Long) = Unit

        override suspend fun saveToDownloads(transferId: Long) = Unit

        override suspend fun prepareSend(
            bufferId: Long,
            sourceUri: Uri,
            allowOriginalMetadata: Boolean,
        ): PreparedDccSend = onPrepareSend(bufferId, sourceUri, allowOriginalMetadata)

        override suspend fun sendPrepared(prepared: PreparedDccSend) {
            sent += prepared
            sendFailure?.let { throw it }
        }
    }

    private class FakeConnectionManager(
        networkId: Long,
        state: IrcClientState = IrcClientState.Ready("me", emptySet(), emptyMap()),
        client: IrcClient? = null,
        private val retryAccepted: Boolean = true,
        private val sendAccepted: Boolean = true,
        private val sendGate: CompletableDeferred<Unit>? = null,
        private val reactionError: Boolean = false,
        private val redactionAccepted: Boolean = false,
        private val acceptedEventIds: List<Long> = listOf(1L),
        var sendRejection: io.github.trevarj.motd.service.SendRejectionReason? = null,
        private val retryRejection: io.github.trevarj.motd.service.SendRejectionReason? = null,
        private val inviteAccepted: Boolean = false,
        private val immediateWireAcceptance: ImmediateWireAcceptance = ImmediateWireAcceptance.ACCEPTED,
        private val wireOutcome: CompletableDeferred<ImmediateWireAcceptance> = CompletableDeferred(immediateWireAcceptance),
        private val onAccepted: (() -> Unit)? = null,
        private val sendException: Exception? = null,
        private val onSendMessage: ((Long, String, Long?, String?) -> Unit)? = null,
        historyPending: Set<Long> = emptySet(),
        /**
         * What a negotiated CHATHISTORY wire would report. Defaults to the pre-registration answer
         * so a fake that models nothing keeps the history gate closed, exactly as the real accessor
         * does for a network with no live client.
         */
        private val historyAvailability: HistoryAvailability = HistoryAvailability.NegotiatingOrOffline,
    ) : NoopConnectionManager() {
        private var currentClient: IrcClient? = client
        var resolvedReply: MessageEntity? = null
        var lastSingleRowLabel: String? = null
            private set
        var lastSingleLineDestination: SingleLineDestination? = null
            private set
        override val connectionStates = MutableStateFlow(mapOf(networkId to state))
        override val connectionActivity =
            MutableStateFlow(
                io.github.trevarj.motd.service.ConnectionActivitySnapshot(
                    states = mapOf(networkId to state),
                    progressing = if (client != null) mapOf(networkId to true) else emptyMap(),
                    historyCatchUpPending = historyPending,
                ),
            )
        override val rosterStates = MutableStateFlow<Map<Long, RosterLoadState>>(emptyMap())
        override val presenceStates = MutableStateFlow<Map<PresenceKey, PresenceState>>(emptyMap())
        val messages = mutableListOf<SentMessage>()
        val reactions = mutableListOf<SentReaction>()
        val redactions = mutableListOf<Pair<Long, String>>()
        val typing = mutableListOf<Pair<Long, String>>()
        val sentLines = mutableListOf<String>()
        val commandOrigins = mutableListOf<Pair<Long, IrcMessage>>()
        val joins = mutableListOf<Triple<Long, String, String?>>()
        val parts = mutableListOf<Pair<Long, String?>>()
        val invites = mutableListOf<Pair<Long, String>>()
        val readMarkers = mutableListOf<Pair<Long, TimelineAnchor>>()

        /** Holds markRead as a busy database writer would. */
        var markReadGate: CompletableDeferred<Unit>? = null
        val messageStarted = CompletableDeferred<Unit>()
        val messageAttempts = mutableListOf<SentMessage>()
        var callInviteQueryBuffers: Map<String, Long> = emptyMap()
        var rejectSingleLineIn: Long? = null
        val typingSent = CompletableDeferred<Unit>()
        val memberRequests = mutableListOf<Long>()
        val memberRequestEvents = Channel<Long>(Channel.UNLIMITED)
        var memberRequestGate: CompletableDeferred<Unit>? = null
        var clientForCalls = 0

        fun replaceClient(client: IrcClient?) {
            currentClient = client
        }

        fun finishHistoryCatchUp(networkId: Long) {
            connectionActivity.value =
                connectionActivity.value.copy(
                    historyCatchUpPending = connectionActivity.value.historyCatchUpPending - networkId,
                )
        }

        fun publishState(
            networkId: Long,
            state: IrcClientState,
            progressing: Boolean = connectionActivity.value.progressing[networkId] == true,
            initialized: Boolean = true,
        ) {
            connectionStates.value = mapOf(networkId to state)
            connectionActivity.value =
                io.github.trevarj.motd.service.ConnectionActivitySnapshot(
                    states = mapOf(networkId to state),
                    progressing = if (progressing) mapOf(networkId to true) else emptyMap(),
                    initializationComplete = initialized,
                )
        }

        override fun clientFor(networkId: Long): IrcClient? {
            clientForCalls += 1
            return currentClient
        }

        override fun historyAvailabilityFor(networkId: Long): HistoryAvailability = historyAvailability

        override suspend fun sendMessage(
            bufferId: Long,
            text: String,
            replyToEventId: Long?,
            channelContext: String?,
            singleRowLabel: String?,
            singleLineDestination: io.github.trevarj.motd.service.SingleLineDestination?,
            composer: io.github.trevarj.motd.service.ComposerSubmission?,
        ): io.github.trevarj.motd.service.SendAcceptance {
            lastSingleRowLabel = singleRowLabel
            lastSingleLineDestination = singleLineDestination
            messageAttempts += SentMessage(bufferId, text, replyToEventId, channelContext)
            onSendMessage?.invoke(bufferId, text, replyToEventId, channelContext)
            if (singleLineDestination != null && bufferId == rejectSingleLineIn) {
                return io.github.trevarj.motd.service.SendAcceptance.Rejected(
                    io.github.trevarj.motd.service.SendRejectionReason.PERSISTENCE_FAILED,
                )
            }
            messageStarted.complete(Unit)
            sendGate?.await()
            sendException?.let { throw it }
            sendRejection?.let {
                return io.github.trevarj.motd.service.SendAcceptance
                    .Rejected(it)
            }
            if (!sendAccepted) {
                return io.github.trevarj.motd.service.SendAcceptance.Rejected(
                    io.github.trevarj.motd.service.SendRejectionReason.PERSISTENCE_FAILED,
                )
            }
            if (replyToEventId != null) resolvedReply?.let { composer?.onReplyResolved?.invoke(it) }
            messages += SentMessage(bufferId, text, replyToEventId, channelContext)
            onAccepted?.invoke()
            return io.github.trevarj.motd.service.SendAcceptance.Accepted(
                eventIds = acceptedEventIds,
                wireOutcome = wireOutcome,
            )
        }

        override suspend fun retryMessage(eventId: Long): io.github.trevarj.motd.service.SendAcceptance =
            retryRejection?.let {
                io.github.trevarj.motd.service.SendAcceptance
                    .Rejected(it)
            } ?: if (retryAccepted) {
                io.github.trevarj.motd.service.SendAcceptance
                    .Accepted(listOf(eventId))
            } else {
                io.github.trevarj.motd.service.SendAcceptance.Rejected(
                    io.github.trevarj.motd.service.SendRejectionReason.EVENT_NOT_RETRYABLE,
                )
            }

        override suspend fun sendTyping(
            bufferId: Long,
            state: String,
        ) {
            typing += bufferId to state
            typingSent.complete(Unit)
        }

        override suspend fun sendReact(
            bufferId: Long,
            msgid: String,
            emoji: String,
        ) {
            if (reactionError) error("reaction rejected")
            reactions += SentReaction(bufferId, msgid, emoji)
        }

        override suspend fun redactMessage(
            bufferId: Long,
            msgid: String,
        ): Boolean {
            if (redactionAccepted) redactions += bufferId to msgid
            return redactionAccepted
        }

        override suspend fun sendCommand(
            networkId: Long,
            originBufferId: Long,
            message: IrcMessage,
            channelContext: String?,
        ): Boolean {
            commandOrigins += originBufferId to message
            return when (message.command) {
                "JOIN" -> {
                    joinChannel(networkId, message.params.firstOrNull().orEmpty(), message.params.getOrNull(1))
                }

                "PART" -> {
                    partChannel(originBufferId, message.params.getOrNull(1))
                    currentClient?.sendIfConnected(message) ?: true
                }

                else -> {
                    currentClient?.sendIfConnected(message) ?: true
                }
            }
        }

        override suspend fun joinChannel(
            networkId: Long,
            channel: String,
            key: String?,
            rememberKey: Boolean,
        ): Boolean {
            joins += Triple(networkId, channel, key)
            return true
        }

        override suspend fun partChannel(
            bufferId: Long,
            reason: String?,
        ) {
            parts += bufferId to reason
        }

        override suspend fun inviteToChannel(
            bufferId: Long,
            nick: String,
        ): Boolean {
            invites += bufferId to nick
            return inviteAccepted
        }

        override suspend fun ensureQueryBuffer(
            networkId: Long,
            nick: String,
        ): Long = callInviteQueryBuffers[nick] ?: 2L

        override suspend fun ensureServerBuffer(networkId: Long): Long = 3L

        override suspend fun markRead(
            bufferId: Long,
            anchor: TimelineAnchor,
        ) {
            markReadGate?.await()
            readMarkers += bufferId to anchor
        }

        override suspend fun requestMembers(
            bufferId: Long,
            force: Boolean,
        ) {
            memberRequests += bufferId
            memberRequestEvents.send(bufferId)
            memberRequestGate?.await()
        }
    }

    private class FakeHistoryResyncController(
        private val onReconcile: suspend (Int) -> Unit = {},
    ) : HistoryResyncController {
        private val bufferStatus = MutableStateFlow<HistorySyncStatus>(HistorySyncStatus.Idle)
        val reconciledBuffers = mutableListOf<Long>()
        val reconciledStatusOwners = mutableListOf<Long>()
        val observedStatusOwners = mutableListOf<Long>()
        val pendingReconciledBuffers = mutableListOf<Long>()

        override fun syncStatus(bufferId: Long): Flow<HistorySyncStatus> {
            observedStatusOwners += bufferId
            return bufferStatus
        }

        fun setSyncStatus(status: HistorySyncStatus) {
            bufferStatus.value = status
        }

        override suspend fun reconcileBuffer(
            buffer: BufferEntity,
            client: IrcClient,
            statusOwnerId: Long,
            preserveUnread: Boolean,
            isCurrent: () -> Boolean,
        ): HistoryResyncState {
            check(isCurrent())
            reconciledBuffers += buffer.id
            reconciledStatusOwners += statusOwnerId
            onReconcile(reconciledBuffers.size)
            return HistoryResyncState.UpToDate
        }

        override suspend fun reconcilePendingMessage(
            buffer: BufferEntity,
            client: IrcClient,
            isCurrent: () -> Boolean,
        ): HistoryResyncState {
            check(isCurrent())
            pendingReconciledBuffers += buffer.id
            onReconcile(pendingReconciledBuffers.size)
            return HistoryResyncState.UpToDate
        }
    }

    private class FakeBufferRepository(
        private val current: BufferEntity,
        private val routeId: Long = current.id,
    ) : BufferRepository {
        private val buffer = MutableStateFlow(current)
        val chatList = MutableStateFlow<List<ChatListRow>>(emptyList())
        val layoutWrites = mutableListOf<Pair<Long, LayoutDensity?>>()
        var layoutWriteResult = true
        val bracketWrites = mutableListOf<Pair<Long, CompactNickBrackets?>>()
        var bracketWriteResult = true
        var bracketWriteFailure: Exception? = null
        val opacityWrites = mutableListOf<Pair<Long, Int?>>()
        var opacityWriteResult = true
        var opacityWriteFailure: Exception? = null
        val blurWrites = mutableListOf<Pair<Long, Int?>>()
        var blurWriteResult = true
        var blurWriteFailure: Exception? = null
        var emitBlurWrites = true
        val presenceWrites = mutableListOf<Pair<Long, PresenceMode?>>()
        var presenceWriteResult = true
        val historySyncWrites = mutableListOf<Pair<Long, HistorySyncMode?>>()
        var historySyncWriteResult = true
        val memberNicks = MutableStateFlow<List<String>>(emptyList())
        val members = MutableStateFlow<List<MemberEntity>>(emptyList())
        var memberObservations = 0
        var memberNickObservations = 0

        fun update(value: BufferEntity) {
            buffer.value = value
        }

        override fun observeChatList(): Flow<List<ChatListRow>> = chatList

        override fun observeBuffer(id: Long): Flow<BufferEntity?> = buffer.takeIf { id == routeId || id == current.id } ?: flowOf(null)

        override fun observeMembers(bufferId: Long): Flow<List<MemberEntity>> {
            memberObservations += 1
            return members
        }

        override fun observeMemberNicks(bufferId: Long): Flow<List<String>> {
            memberNickObservations += 1
            return memberNicks
        }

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
        ): Boolean {
            layoutWrites += id to layout
            if (layoutWriteResult) buffer.value = buffer.value.copy(layoutDensityOverride = layout)
            return layoutWriteResult
        }

        override suspend fun setCompactNickBracketsOverride(
            id: Long,
            brackets: CompactNickBrackets?,
        ): Boolean {
            bracketWrites += id to brackets
            bracketWriteFailure?.let { throw it }
            if (bracketWriteResult) buffer.value = buffer.value.copy(compactNickBracketsOverride = brackets)
            return bracketWriteResult
        }

        override suspend fun setMessageBackgroundOpacityOverride(
            id: Long,
            percent: Int?,
        ): Boolean {
            opacityWrites += id to percent
            opacityWriteFailure?.let { throw it }
            if (opacityWriteResult) buffer.value = buffer.value.copy(messageBackgroundOpacityOverride = percent)
            return opacityWriteResult
        }

        override suspend fun setMessageBackgroundBlurOverride(
            id: Long,
            intensity: Int?,
        ): Boolean {
            blurWrites += id to intensity
            blurWriteFailure?.let { throw it }
            if (blurWriteResult && emitBlurWrites) buffer.value = buffer.value.copy(messageBackgroundBlurOverride = intensity)
            return blurWriteResult
        }

        override suspend fun setTwoLineMessageBordersOverride(
            id: Long,
            enabled: Boolean?,
        ): Boolean {
            if (buffer.value.id != id) return false
            buffer.value = buffer.value.copy(twoLineMessageBordersOverride = enabled)
            return true
        }

        override suspend fun setPresenceModeOverride(
            id: Long,
            mode: PresenceMode?,
        ): Boolean {
            presenceWrites += id to mode
            if (presenceWriteResult) buffer.value = buffer.value.copy(presenceModeOverride = mode)
            return presenceWriteResult
        }

        override suspend fun setPresenceFilterOverride(
            id: Long,
            mode: PresenceMode?,
            customKinds: Set<MessageKind>?,
        ): Boolean {
            presenceWrites += id to mode
            if (presenceWriteResult) buffer.value = buffer.value.copy(presenceModeOverride = mode, presenceCustomKindsOverride = if (mode == PresenceMode.CUSTOM) buffer.value.presenceCustomKindsOverride ?: customKinds else buffer.value.presenceCustomKindsOverride)
            return presenceWriteResult
        }

        override suspend fun togglePresenceCustomKind(
            id: Long,
            kind: MessageKind,
            globalKinds: Set<MessageKind>,
        ): Boolean {
            if (!presenceWriteResult) return false
            val currentKinds = buffer.value.presenceCustomKindsOverride ?: globalKinds
            buffer.value = buffer.value.copy(presenceModeOverride = PresenceMode.CUSTOM, presenceCustomKindsOverride = if (kind in currentKinds) currentKinds - kind else currentKinds + kind)
            return true
        }

        override suspend fun setHistorySyncModeOverride(
            id: Long,
            mode: HistorySyncMode?,
        ): Boolean {
            historySyncWrites += id to mode
            if (!historySyncWriteResult || (id != routeId && id != current.id) || buffer.value.type == BufferType.SERVER) return false
            buffer.value = buffer.value.copy(historySyncModeOverride = mode)
            return true
        }

        override suspend fun deleteBuffer(id: Long) = Unit
    }

    private class FakeMessageRepository(
        private val events: List<MessageEntity> = emptyList(),
        private val newerCount: Int = 0,
        /**
         * Real timeline counts, from the same database the ViewModel resolves the saved viewport
         * and the displayed watermark against. Entry compares all three, so a constant here models
         * two coordinate systems — the incoherence
         * [io.github.trevarj.motd.data.repo.MessageRepositoryPagingTest] pins against. Tests that
         * only need "some index" keep the constant.
         */
        private val counts: MessageVisibilityReader? = null,
    ) : MessageRepository {
        val msgid = MutableStateFlow<String?>(null)
        val deletedIds = mutableListOf<Long>()
        val requestedMsgids = mutableListOf<String>()
        var resolvedByMsgid: MessageEntity? = null
        var resolvedById: MessageEntity? = null
        var lastCountVisibility: MessageVisibilitySpec? = null
        var reactionRows: List<ReactionEntity> = emptyList()
        var blockedMsgid: String? = null
        val blockedResolutionStarted = CompletableDeferred<Unit>()
        private val blockedResolutionRelease = CompletableDeferred<Unit>()

        /** The Pager initial key of the first generation the ViewModel created. */
        val firstInitialKey = CompletableDeferred<Int?>()
        val firstViewportAnchor = CompletableDeferred<ViewportRefreshAnchor?>()

        override fun messages(
            bufferId: Long,
            visibility: MessageVisibilitySpec,
        ): Flow<PagingData<MessageEntity>> = flowOf(PagingData.empty())

        override fun messages(
            bufferId: Long,
            visibility: MessageVisibilitySpec,
            initialKey: Int?,
        ): Flow<PagingData<MessageEntity>> {
            firstInitialKey.complete(initialKey)
            return flowOf(PagingData.empty())
        }

        override fun messages(
            bufferId: Long,
            visibility: MessageVisibilitySpec,
            initialKey: Int?,
            viewport: StateFlow<ViewportRefreshAnchor?>,
        ): Flow<PagingData<MessageEntity>> {
            firstViewportAnchor.complete(viewport.value)
            return messages(bufferId, visibility, initialKey)
        }

        override fun reactions(
            bufferId: Long,
            msgids: List<String>,
        ): Flow<List<ReactionEntity>> = flowOf(reactionRows.filter { it.bufferId == bufferId && it.targetMsgid in msgids })

        override suspend fun byId(id: Long): MessageEntity? = resolvedById?.takeIf { it.id == id } ?: events.firstOrNull { it.id == id }

        override suspend fun byMsgid(
            bufferId: Long,
            msgid: String,
        ): MessageEntity? {
            requestedMsgids += msgid
            if (msgid == blockedMsgid) {
                blockedResolutionStarted.complete(Unit)
                blockedResolutionRelease.await()
            }
            return resolvedByMsgid?.takeIf { it.bufferId == bufferId && it.msgid == msgid }
        }

        override fun observeReplyTarget(
            bufferId: Long,
            eventId: Long?,
            msgid: String?,
        ): Flow<MessageEntity?> =
            flowOf(
                (resolvedById ?: events.firstOrNull { it.id == eventId })
                    ?.takeIf { it.id == eventId && it.bufferId == bufferId }
                    ?: (resolvedByMsgid ?: events.firstOrNull { msgid != null && it.msgid == msgid })
                        ?.takeIf { msgid != null && it.msgid == msgid && it.bufferId == bufferId },
            )

        override suspend fun awaitMsgid(
            id: Long,
            timeoutMs: Long,
        ): String? = withTimeoutOrNull(timeoutMs) { msgid.filterNotNull().first() }

        override suspend fun countNewerThan(
            bufferId: Long,
            serverTime: Long,
            id: Long,
            visibility: MessageVisibilitySpec,
        ): Int {
            lastCountVisibility = visibility
            return counts?.countTimelineNewer(bufferId, serverTime, id, visibility) ?: newerCount
        }

        override suspend fun deleteMessage(id: Long) {
            deletedIds += id
        }
    }

    private class RecordingTransport(
        private val onSend: suspend RecordingTransport.(String) -> Unit = {},
    ) : IrcTransport {
        override val isSecure: Boolean = true
        private val inbound = Channel<String>(Channel.UNLIMITED)
        val sent = mutableListOf<String>()

        suspend fun feed(line: String) {
            inbound.send(line)
        }

        override suspend fun connect() = Unit

        override val incoming: Flow<String> = inbound.consumeAsFlow()

        override suspend fun send(line: String) {
            sent += line
            onSend(line)
        }

        override suspend fun close() {
            inbound.close()
        }
    }

    private class FakeTypingTracker : TypingTracker {
        override fun typingNicks(bufferId: Long): StateFlow<List<String>> = MutableStateFlow(emptyList())
    }

    private class FakeForegroundBufferTracker : ForegroundBufferTracker {
        override val foregroundBufferId = MutableStateFlow<Long?>(null)
        private var owner: Any? = null

        override fun isOwner(owner: Any): Boolean = this.owner === owner

        override fun set(
            owner: Any,
            bufferId: Long?,
        ) {
            if (bufferId == null && !isOwner(owner)) return
            this.owner = owner.takeIf { bufferId != null }
            foregroundBufferId.value = bufferId
        }
    }

    private class FakeSettingsRepository : SettingsRepository {
        override val settings = MutableStateFlow(Settings())
        val accountStore = ProfileTestAccountStore(settings)
        var foolWriteGate: CompletableDeferred<Unit>? = null
        val foolWrites = mutableListOf<FoolPreferences>()

        data class SocialMutation(
            val nick: String,
            val enabled: Boolean,
            val rules: IrcIdentityRules,
        )

        val foolMutations = mutableListOf<SocialMutation>()
        var legacyFoolMutationCalled = false

        override suspend fun setThemeMode(m: ThemeMode) = Unit

        override suspend fun setDynamicColor(enabled: Boolean) = Unit

        override suspend fun setDeliveryMode(m: DeliveryMode) = Unit

        override suspend fun setNotificationPreview(preview: io.github.trevarj.motd.service.NotificationPreview) = Unit

        override suspend fun setLayoutDensity(d: LayoutDensity) = Unit

        override suspend fun setCompactNickBrackets(value: CompactNickBrackets) {
            settings.value = settings.value.copy(compactNickBrackets = value)
        }

        override suspend fun setNickMentionStyle(value: io.github.trevarj.motd.data.prefs.NickMentionStyle) {
            settings.value = settings.value.copy(nickMentionStyle = value)
        }

        override suspend fun setTypingIndicatorPlacement(placement: io.github.trevarj.motd.data.prefs.TypingIndicatorPlacement) {
            settings.value = settings.value.copy(typingIndicatorPlacement = placement)
        }

        override suspend fun setNickColorsEnabled(enabled: Boolean) = Unit

        override suspend fun setShowChannelPrefixes(enabled: Boolean) {
            settings.value = settings.value.copy(showChannelPrefixes = enabled)
        }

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
        ) {
            legacyFoolMutationCalled = true
        }

        override suspend fun setFool(
            nick: String,
            isFool: Boolean,
            identityRules: IrcIdentityRules,
        ) {
            foolMutations += SocialMutation(nick, isFool, identityRules)
        }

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

    private class FakeEbooksLabsPrefs(
        initial: Boolean = false,
    ) : EbooksLabsPrefs(ApplicationProvider.getApplicationContext()) {
        override val enabled = MutableStateFlow(initial)

        override suspend fun setEnabled(enabled: Boolean) {
            this.enabled.value = enabled
        }
    }

    private class FakeReplyPrefs(
        initial: ReplyConfig = ReplyConfig(),
    ) : ReplyPrefs {
        override val config = MutableStateFlow(initial)

        override suspend fun setVisibleChannelPrefix(enabled: Boolean) = Unit

        override suspend fun setSwipeToReplyEnabled(enabled: Boolean) {
            config.value = config.value.copy(swipeToReplyEnabled = enabled)
        }
    }

    private class FakeAudioMetadataRepository : AudioMetadataRepository {
        override suspend fun metadata(
            url: String,
            networkId: Long?,
        ): AudioMetadata? = null
    }

    private class FakeAudioPlaybackController : AudioPlaybackController {
        override val state = MutableStateFlow(AudioPlaybackState())
        override val waveforms = MutableStateFlow<Map<String, io.github.trevarj.motd.audio.AudioWaveform>>(emptyMap())
        override val cacheStatuses = MutableStateFlow<Map<String, io.github.trevarj.motd.audio.AudioCacheStatus>>(emptyMap())

        override fun play(
            request: io.github.trevarj.motd.audio.AudioPlaybackRequest,
            speed: Float,
        ) = Unit

        override fun toggle(request: io.github.trevarj.motd.audio.AudioPlaybackRequest) = Unit

        override fun inspectCache(attachment: AudioAttachment) = Unit

        override fun toggleActive() = Unit

        override fun pause() = Unit

        override fun dismiss(itemId: String) = Unit

        override fun cancelLoading() = Unit

        override fun retryActive() = Unit

        override fun seekTo(
            itemId: String,
            positionMs: Long,
        ) = Unit

        override fun setSpeed(
            itemId: String,
            speed: Float,
        ) = Unit
    }
}
