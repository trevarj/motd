package io.github.trevarj.motd.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.database.Cursor
import android.os.Build
import android.os.CancellationSignal
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.SupportSQLiteProgram
import androidx.sqlite.db.SupportSQLiteQuery
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import io.github.trevarj.motd.ConversationBubbleActivity
import io.github.trevarj.motd.MainActivity
import io.github.trevarj.motd.R
import io.github.trevarj.motd.bubbleRoomId
import io.github.trevarj.motd.data.db.BufferEntity
import io.github.trevarj.motd.data.db.BufferType
import io.github.trevarj.motd.data.db.MessageEntity
import io.github.trevarj.motd.data.db.MessageKind
import io.github.trevarj.motd.data.db.MotdDatabase
import io.github.trevarj.motd.data.db.NetworkEntity
import io.github.trevarj.motd.data.db.NetworkIgnoreEntity
import io.github.trevarj.motd.data.db.NetworkRole
import io.github.trevarj.motd.data.db.TimelineAnchor
import io.github.trevarj.motd.data.db.alertsAsMention
import io.github.trevarj.motd.data.db.suppressesHighlight
import io.github.trevarj.motd.data.prefs.DataStoreSettingsRepository
import io.github.trevarj.motd.data.prefs.FoolPreferences
import io.github.trevarj.motd.data.prefs.KeywordHighlightRule
import io.github.trevarj.motd.data.prefs.KeywordMatch
import io.github.trevarj.motd.data.prefs.SettingsRepository
import io.github.trevarj.motd.data.repo.SUPPRESS_HIGHLIGHT
import io.github.trevarj.motd.data.repo.SUPPRESS_NOTIFICATIONS
import io.github.trevarj.motd.data.sync.BufferStore
import io.github.trevarj.motd.data.sync.CanonicalTimelineStore
import io.github.trevarj.motd.data.sync.ChatSoundPlayer
import io.github.trevarj.motd.data.sync.EventProcessor
import io.github.trevarj.motd.data.sync.MessageNotifier
import io.github.trevarj.motd.data.sync.TypingTrackerImpl
import io.github.trevarj.motd.data.visibility.ActivityFilter
import io.github.trevarj.motd.data.visibility.MessageVisibilitySpec
import io.github.trevarj.motd.data.visibility.globalFeedPagingQuery
import io.github.trevarj.motd.di.AppClock
import io.github.trevarj.motd.di.ForegroundBufferTrackerImpl
import io.github.trevarj.motd.diagnostics.DiagnosticLogger
import io.github.trevarj.motd.dickord.DickordLabsPrefs
import io.github.trevarj.motd.irc.event.IrcEvent
import io.github.trevarj.motd.irc.event.MessageContext
import io.github.trevarj.motd.irc.event.ServerTimeSource
import io.github.trevarj.motd.irc.proto.Prefix
import io.github.trevarj.motd.testing.NoopConnectionManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowNotificationManager
import org.robolectric.shadows.ShadowShortcutManager
import org.robolectric.shadows.ShadowSystemClock
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import io.github.trevarj.motd.data.prefs.Settings as AppSettings

internal val unusedConnections = dagger.Lazy<ConnectionManager> { error("Away suppression is disabled in this fixture") }

/**
 * Pins the channel-governed alerting contract for message/mention notifications:
 *
 * - the first eligible new body after 30 seconds of quiet requests an alert through its channel;
 *   further eligible bodies update silently and extend that window (sound/DND remain user-governed);
 * - a crash-recovery repost from [MotdNotifications.recoverCanonicalNotifications] never
 *   re-alerts for state the user may already have been alerted about;
 * - an identity-upgrade re-post of an already-notified body (transient msgid-less push followed
 *   by the durable canonical row) never re-alerts either.
 */
@RunWith(RobolectricTestRunner::class)
class MotdNotificationsAlertingTest {
    private lateinit var db: MotdDatabase
    private lateinit var repo: DataStoreSettingsRepository
    private lateinit var notifications: MotdNotifications
    private var networkId: Long = 0
    private var dmBufferId: Long = 0

    @Volatile private var beforeQuery: ((String, List<Any?>) -> Unit)? = null

    @Volatile private var beforeDatabaseQuery: (() -> Unit)? = null

    @Volatile private var beforeBoundDatabaseQuery: ((SupportSQLiteQuery) -> Unit)? = null

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() =
        runTest {
            context
                .getSharedPreferences("notification_alert_windows", Context.MODE_PRIVATE)
                .edit()
                .clear()
                .commit()
            Settings.Global.putInt(context.contentResolver, Settings.Global.BOOT_COUNT, 10)
            openDatabase()
        }

    private suspend fun openDatabase(immediate: Boolean = false) {
        db =
            Room
                .inMemoryDatabaseBuilder(context, MotdDatabase::class.java)
                .allowMainThreadQueries()
                .apply {
                    // Only the real-time race schedules need reads to finish before the caller resumes.
                    // Inline transactions can otherwise block runTest's queued background initializers.
                    if (immediate) {
                        setQueryExecutor(Executor(Runnable::run))
                        setTransactionExecutor(Executor(Runnable::run))
                        setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
                    }
                }.openHelperFactory(
                    object : SupportSQLiteOpenHelper.Factory {
                        override fun create(configuration: SupportSQLiteOpenHelper.Configuration): SupportSQLiteOpenHelper {
                            val helper = FrameworkSQLiteOpenHelperFactory().create(configuration)
                            return object : SupportSQLiteOpenHelper by helper {
                                override val writableDatabase: SupportSQLiteDatabase
                                    get() = interceptQueries(helper.writableDatabase)
                                override val readableDatabase: SupportSQLiteDatabase
                                    get() = interceptQueries(helper.readableDatabase)
                            }
                        }
                    },
                ).setQueryCallback(
                    { sql, args -> beforeQuery?.invoke(sql, args) },
                    Executor(Runnable::run),
                ).build()
        networkId =
            db.networkDao().insert(
                NetworkEntity(
                    name = "libera",
                    role = NetworkRole.DIRECT,
                    host = "irc.libera.chat",
                    port = 6697,
                    nick = "me",
                    username = "me",
                    realname = "Me",
                ),
            )
        dmBufferId =
            db.bufferDao().insert(
                BufferEntity(
                    networkId = networkId,
                    name = "alert-peer",
                    displayName = "alert-peer",
                    type = BufferType.QUERY,
                ),
            )
        shadowOf(context as android.app.Application)
            .grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        repo = DataStoreSettingsRepository(context)
        notifications = MotdNotifications(context, db, ForegroundBufferTrackerImpl(), repo, unusedConnections)
    }

    @After
    fun tearDown() =
        runTest {
            repo.setFool("alert-fool", false)
            repo.setFool("stable-account", false)
            repo.setFool("earlier-fool", false)
            repo.setFool("disabled-mention-sender", false)
            db.close()
        }

    private fun interceptQueries(database: SupportSQLiteDatabase): SupportSQLiteDatabase =
        object : SupportSQLiteDatabase by database {
            override fun query(query: SupportSQLiteQuery): Cursor = query(query, null)

            override fun query(
                query: SupportSQLiteQuery,
                cancellationSignal: CancellationSignal?,
            ): Cursor {
                beforeDatabaseQuery?.invoke()
                beforeBoundDatabaseQuery?.invoke(query)
                return if (cancellationSignal == null) database.query(query) else database.query(query, cancellationSignal)
            }
        }

    private suspend fun resetImmediateFixture() {
        db.close()
        openDatabase(immediate = true)
        val snapshot = repo.settings.first()
        notifications =
            MotdNotifications(
                context,
                db,
                ForegroundBufferTrackerImpl(),
                object : SettingsRepository by repo {
                    override val settings = flowOf(snapshot)
                },
                unusedConnections,
                object : DickordLabsPrefs() {
                    override val enabled = flowOf(false)
                },
            )
    }

    private fun pauseCanonicalRead(eventId: Long): Pair<CountDownLatch, CountDownLatch> {
        val pauseOnce = AtomicBoolean(true)
        val paused = CountDownLatch(1)
        val release = CountDownLatch(1)
        beforeBoundDatabaseQuery = { query ->
            if (query.sql.contains("SELECT * FROM messages WHERE id = COALESCE")) {
                var readsEvent = false
                query.bindTo(
                    object : SupportSQLiteProgram {
                        override fun bindNull(index: Int) = Unit

                        override fun bindLong(
                            index: Int,
                            value: Long,
                        ) {
                            if (value == eventId) readsEvent = true
                        }

                        override fun bindDouble(
                            index: Int,
                            value: Double,
                        ) = Unit

                        override fun bindString(
                            index: Int,
                            value: String,
                        ) = Unit

                        override fun bindBlob(
                            index: Int,
                            value: ByteArray,
                        ) = Unit

                        override fun clearBindings() = Unit

                        override fun close() = Unit
                    },
                )
                if (readsEvent && pauseOnce.compareAndSet(true, false)) {
                    paused.countDown()
                    // Pause before SQLite acquires a read connection, not inside the underlying read.
                    check(release.await(20, TimeUnit.SECONDS)) { "Recovery read was not released" }
                }
            }
        }
        return paused to release
    }

    private fun chat(
        nick: String,
        text: String,
        msgid: String? = null,
        serverTime: Long = 1_000,
    ) = IrcEvent.ChatMessage(
        ctx =
            MessageContext(
                msgid = msgid,
                serverTime = serverTime,
                account = null,
                batchId = null,
                label = null,
            ),
        kind = IrcEvent.ChatKind.PRIVMSG,
        source = Prefix(nick),
        target = "me",
        text = text,
        isSelf = false,
        replyToMsgid = null,
    )

    private fun postedNotifications() =
        shadowOf(context.getSystemService(android.app.NotificationManager::class.java))
            .activeNotifications

    private fun lane(tag: String?) = postedNotifications().single { it.tag == tag }.notification

    private fun bodies(notification: android.app.Notification) =
        NotificationCompat.MessagingStyle
            .extractMessagingStyleFromNotification(notification)
            ?.messages
            ?.map { it.text.toString() }
            .orEmpty()

    private suspend fun TestScope.allSettings(): NotificationSettingsImpl =
        NotificationSettingsImpl(backgroundScope, AppClock { 0L }, onExpired = {}).also {
            it.setServer(networkId, NotificationMode.ALL)
        }

    private suspend fun channel(
        name: String = "#chan",
        displayName: String = name,
    ): Long =
        db.bufferDao().insert(
            BufferEntity(networkId = networkId, name = name, displayName = displayName, type = BufferType.CHANNEL),
        )

    private fun assertLaneAnchor(
        notification: android.app.Notification,
        event: MessageEntity,
    ) {
        val read = shadowOf(notification.actions.single { it.title.toString() == "Mark read" }.actionIntent).savedIntent
        assertEquals(event.serverTime, read.getLongExtra(NotificationActionService.EXTRA_UP_TO_TIME, -1))
        assertEquals(event.id, read.getLongExtra(NotificationActionService.EXTRA_UP_TO_EVENT_ID, -1))
        val open = shadowOf(notification.contentIntent).savedIntent
        assertEquals(event.serverTime, open.getLongExtra(MotdNotifications.EXTRA_JUMP_TIME, -1))
        assertEquals(event.id, open.getLongExtra(MotdNotifications.EXTRA_EVENT_ID, -1))
        assertEquals(event.msgid, open.getStringExtra(MotdNotifications.EXTRA_JUMP_MSGID))
    }

    private fun assertMessageActions(
        notification: Notification,
        bufferId: Long,
        tag: String?,
        automotiveMessaging: Boolean,
    ) {
        assertEquals(!automotiveMessaging, notification.flags and Notification.FLAG_LOCAL_ONLY != 0)
        assertEquals(listOf("Reply", "Mark read", "Mute for 1 hour"), notification.actions.map { it.title.toString() })
        val reply = requireNotNull(NotificationCompat.getAction(notification, 0))
        val read = requireNotNull(NotificationCompat.getAction(notification, 1))
        val mute = requireNotNull(NotificationCompat.getAction(notification, 2))
        assertEquals(NotificationCompat.Action.SEMANTIC_ACTION_MUTE, mute.semanticAction)
        assertFalse(mute.showsUserInterface)
        assertEquals(
            if (automotiveMessaging) NotificationCompat.Action.SEMANTIC_ACTION_REPLY else NotificationCompat.Action.SEMANTIC_ACTION_NONE,
            reply.semanticAction,
        )
        assertEquals(
            if (automotiveMessaging) NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ else NotificationCompat.Action.SEMANTIC_ACTION_NONE,
            read.semanticAction,
        )
        assertEquals(!automotiveMessaging, reply.showsUserInterface)
        assertEquals(!automotiveMessaging, read.showsUserInterface)
        val input = requireNotNull(reply.remoteInputs).single()
        assertEquals(NotificationActionService.KEY_REPLY, input.resultKey)
        assertTrue(input.allowFreeFormInput)
        assertTrue(read.remoteInputs.isNullOrEmpty())
        val replyPending = shadowOf(reply.actionIntent)
        val readPending = shadowOf(read.actionIntent)
        val mutePending = shadowOf(mute.actionIntent)
        assertTrue(mutePending.flags and PendingIntent.FLAG_IMMUTABLE != 0)
        assertTrue(replyPending.flags and PendingIntent.FLAG_MUTABLE != 0)
        assertFalse(replyPending.flags and PendingIntent.FLAG_IMMUTABLE != 0)
        assertTrue(readPending.flags and PendingIntent.FLAG_IMMUTABLE != 0)
        val lane = tag ?: "default"
        for ((pending, action, suffix) in listOf(
            Triple(replyPending, NotificationActionService.ACTION_REPLY, "reply"),
            Triple(readPending, NotificationActionService.ACTION_MARK_READ, "read"),
            Triple(mutePending, NotificationActionService.ACTION_MUTE, "mute"),
        )) {
            assertTrue(pending.isService)
            val intent = pending.savedIntent
            assertEquals(NotificationActionService::class.java.name, intent.component?.className)
            assertEquals(action, intent.action)
            assertEquals(bufferId, intent.getLongExtra(NotificationActionService.EXTRA_BUFFER_ID, -1))
            assertEquals("motd://notification/$bufferId/$lane/$suffix", intent.dataString)
        }
        val openPending = shadowOf(notification.contentIntent)
        assertTrue(openPending.flags and PendingIntent.FLAG_IMMUTABLE != 0)
        val open = openPending.savedIntent
        assertEquals(MainActivity::class.java.name, open.component?.className)
        assertEquals(MotdNotifications.ACTION_OPEN_BUFFER, open.action)
        assertEquals(bufferId, open.getLongExtra(MotdNotifications.EXTRA_BUFFER_ID, -1))
        assertEquals("motd://notification/$bufferId/$lane/open", open.dataString)
    }

    /** NotificationCompat implements setSilent(true) as the "silent" group + summary-only alerts. */
    private fun assertSilent(notification: android.app.Notification) {
        assertEquals("silent", notification.group)
        assertEquals(NotificationCompat.GROUP_ALERT_SUMMARY, notification.groupAlertBehavior)
    }

    private fun assertAlerting(notification: android.app.Notification) {
        assertNull(notification.group)
        assertEquals(NotificationCompat.GROUP_ALERT_ALL, notification.groupAlertBehavior)
    }

    private fun assertBubble(
        notification: Notification,
        bufferId: Long,
        expanded: Boolean = false,
        suppressed: Boolean = false,
    ) {
        val metadata = requireNotNull(notification.bubbleMetadata)
        assertEquals(expanded, metadata.autoExpandBubble)
        assertEquals(suppressed, metadata.isNotificationSuppressed)
        val pending = shadowOf(requireNotNull(metadata.intent))
        assertTrue(pending.flags and PendingIntent.FLAG_MUTABLE != 0)
        assertFalse(pending.flags and PendingIntent.FLAG_IMMUTABLE != 0)
        assertEquals(ConversationBubbleActivity::class.java.name, pending.savedIntent.component?.className)
        assertEquals(bufferId, bubbleRoomId(pending.savedIntent))
    }

    @Test
    @Config(sdk = [30])
    fun previewChangesRetireOldRowsAndProjectRestoredAndIncomingMessages() =
        runTest {
            val preview = MutableStateFlow(NotificationPreview.FULL)
            notifications = MotdNotifications(context, db, ForegroundBufferTrackerImpl(), withPreview(preview), unusedConnections, applicationScope = backgroundScope)
            val processor = EventProcessor(db, TypingTrackerImpl(), notifications)
            processor.onRegistered(networkId, "me", emptyMap())
            processor.process(networkId, chat("alert-peer", "private history", "projection-history"))
            val full = lane(null)
            val shortcutId = requireNotNull(full.shortcutId)
            val shortcuts = context.getSystemService(ShortcutManager::class.java)
            val shortcut = shortcuts.dynamicShortcuts.single { it.id == shortcutId }
            assertEquals("alert-peer", shortcut.shortLabel.toString())
            assertEquals(dmBufferId, shortcut.intent!!.getLongExtra(MotdNotifications.EXTRA_BUFFER_ID, -1L))
            assertEquals(Notification.VISIBILITY_PRIVATE, full.visibility)
            assertEquals(Notification.VISIBILITY_PUBLIC, full.publicVersion.visibility)
            assertEquals(context.getString(R.string.notification_projection_message), full.publicVersion.extras.getString(Notification.EXTRA_TEXT))
            assertTrue(full.publicVersion.actions.isNullOrEmpty())
            assertNull(full.publicVersion.shortcutId)
            assertTrue(bodies(full.publicVersion).isEmpty())
            assertEquals(listOf("private history"), bodies(full))
            assertBubble(full, dmBufferId)
            full.flags = full.flags or Notification.FLAG_BUBBLE

            preview.value = NotificationPreview.IDENTITY
            testScheduler.runCurrent()
            assertTrue(postedNotifications().isEmpty())
            processor.process(networkId, chat("alert-peer", "private current", "projection-current", 2_000))
            val identity = lane(null)
            val replacement = context.getString(R.string.notification_projection_message)
            assertEquals(listOf(replacement, replacement), bodies(identity))
            assertEquals("libera", identity.extras.getCharSequence(Notification.EXTRA_SUB_TEXT).toString())
            assertEquals(shortcutId, identity.shortcutId)
            assertBubble(identity, dmBufferId)
            val identityStyle = requireNotNull(NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(identity))
            assertTrue(identityStyle.messages.all { it.person?.name?.toString() == "alert-peer" })
            assertTrue(identityStyle.messages.all { it.person?.icon != null })

            val systemNotifications = context.getSystemService(NotificationManager::class.java)
            val conversationChannel =
                NotificationChannel("quiet-conversation", "Quiet", NotificationManager.IMPORTANCE_LOW).apply {
                    setConversationId(MotdNotifications.CHANNEL_MESSAGES, shortcutId)
                }
            systemNotifications.createNotificationChannel(conversationChannel)

            preview.value = NotificationPreview.GENERIC
            testScheduler.runCurrent()
            assertTrue(postedNotifications().isEmpty())
            assertTrue(shortcuts.dynamicShortcuts.none { it.id == shortcutId })
            processor.process(networkId, chat("alert-peer", "private next", "projection-next", 3_000))
            val generic = lane(null)
            assertEquals(listOf(replacement, replacement, replacement), bodies(generic))
            assertNull(generic.extras.getCharSequence(Notification.EXTRA_SUB_TEXT))
            assertNull(generic.shortcutId)
            assertNull(generic.bubbleMetadata)
            assertFalse(notifications.openConversationBubble(dmBufferId))
            assertEquals(conversationChannel.id, generic.channelId)
            assertEquals(NotificationManager.IMPORTANCE_LOW, systemNotifications.getNotificationChannel(generic.channelId).importance)
            val genericStyle = requireNotNull(NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(generic))
            assertEquals(replacement, genericStyle.conversationTitle.toString())
            assertTrue(genericStyle.messages.all { it.person?.name?.toString() == context.getString(R.string.notification_projection_sender) })
            assertTrue(genericStyle.messages.all { it.person?.key == null && it.person?.icon == null })
            assertMessageActions(generic, dmBufferId, null, automotiveMessaging = false)
        }

    @Test
    @Config(sdk = [30])
    fun genericPreviewRetiresBridgeCapableCardsOnRecreationButKeepsPhoneOnlyCardsAndTestAlerts() =
        runTest {
            val preview = MutableStateFlow(NotificationPreview.FULL)
            val settings = withPreview(preview)
            notifications = MotdNotifications(context, db, ForegroundBufferTrackerImpl(), settings, unusedConnections)
            notifications.onIncoming(networkId, dmBufferId, BufferType.QUERY, false, chat("alert-peer", "old DM"))
            val stale = lane(null).clone()
            assertMessageActions(stale, dmBufferId, null, automotiveMessaging = true)
            // Model an older Generic card with the current service intents but automotive actions.
            stale.extras.putString("motd.notificationPreview", NotificationPreview.GENERIC.name)

            preview.value = NotificationPreview.GENERIC
            val channelId = channel()
            notifications.onIncoming(networkId, channelId, BufferType.CHANNEL, true, chat("alert-peer", "me: ping").copy(target = "#chan"))
            val mention = lane("channel_mentions")
            assertEquals(MotdNotifications.CHANNEL_MENTIONS, mention.channelId)
            assertEquals(listOf(context.getString(R.string.notification_projection_message)), bodies(mention))
            assertMessageActions(mention, channelId, "channel_mentions", automotiveMessaging = false)
            assertEquals(TestAlertResult.SENT, notifications.postTestAlert(TestAlertCategory.MESSAGES))
            val testAlert = postedNotifications().single { it.tag != "channel_mentions" }
            context.getSystemService(NotificationManager::class.java).notify(MotdNotifications.messageNotificationId(dmBufferId), stale)
            assertEquals(3, postedNotifications().size)

            notifications = MotdNotifications(context, db, ForegroundBufferTrackerImpl(), settings, unusedConnections, applicationScope = backgroundScope)
            testScheduler.runCurrent()

            assertEquals(
                setOf("channel_mentions" to MotdNotifications.messageNotificationId(channelId), testAlert.tag to testAlert.id),
                postedNotifications().map { it.tag to it.id }.toSet(),
            )
        }

    @Test
    @Config(sdk = [30, 34], shadows = [PartialShortcutUpdates::class])
    fun recentShareTargetsPublishWithoutCardsAndRetireWhenArchived() =
        runBlocking {
            val dao = db.bufferDao()
            val room = requireNotNull(dao.directShareRoom(dmBufferId))
            val ineligible =
                listOf(
                    room.copy(archived = true),
                    room.copy(dismissed = true),
                    room.copy(pendingCloseAt = 123),
                    room.copy(redirectToRoomId = dmBufferId),
                    room.copy(type = BufferType.SERVER),
                ).mapIndexed { index, candidate ->
                    dao.insert(candidate.copy(id = 0, name = "hidden$index", displayName = "hidden$index"))
                }
            ineligible.forEach { assertNull(dao.directShareRoom(it)) }
            val shortcuts = context.getSystemService(ShortcutManager::class.java)
            val id = "motd:chat:$dmBufferId"
            val legacy =
                ShortcutInfo
                    .Builder(context, id)
                    .setShortLabel(room.displayName)
                    .setLongLabel(context.getString(R.string.notification_projection_shortcut_on_network, room.displayName, "libera"))
                    .setIntent(Intent(context, MainActivity::class.java).setAction(MotdNotifications.ACTION_OPEN_BUFFER))
                    .build()
            shortcuts.addDynamicShortcuts(listOf(legacy))
            assertFalse(context.isPublishedDirectShareTarget(dmBufferId))
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                notifications =
                    MotdNotifications(
                        context,
                        db,
                        ForegroundBufferTrackerImpl(),
                        withPreview(MutableStateFlow(NotificationPreview.FULL)),
                        unusedConnections,
                        applicationScope = scope,
                    )
                withTimeout(10_000) {
                    while (!context.isPublishedDirectShareTarget(dmBufferId)) delay(10)
                }
                assertEquals(listOf(id), shortcuts.dynamicShortcuts.map { it.id })
                assertTrue(postedNotifications().isEmpty())
                assertTrue(shortcuts.requestPinShortcut(shortcuts.dynamicShortcuts.single(), null))
                val newer =
                    (1..4).map { n ->
                        dao.insert(room.copy(id = 0, name = "new$n", displayName = "new$n"))
                    }
                withTimeout(10_000) {
                    while (context.isPublishedDirectShareTarget(dmBufferId) || newer.any { !context.isPublishedDirectShareTarget(it) }) delay(10)
                }
                val retained = shortcuts.pinnedShortcuts.single { it.id == id }
                assertEquals(room.displayName, retained.shortLabel)
                assertEquals(dmBufferId, retained.intent!!.getLongExtra(MotdNotifications.EXTRA_BUFFER_ID, -1))
                dao.update(room.copy(archived = true))
                val genericLabel = context.getString(R.string.notification_projection_message)
                val retired =
                    withTimeout(10_000) {
                        var pinned = shortcuts.pinnedShortcuts.single { it.id == id }
                        while (pinned.shortLabel.toString() != genericLabel) {
                            delay(10)
                            pinned = shortcuts.pinnedShortcuts.single { it.id == id }
                        }
                        pinned
                    }
                assertEquals(Intent.ACTION_MAIN, retired.intent?.action)
                assertFalse("io.github.trevarj.motd.category.SHARE_CHAT" in retired.categories.orEmpty())
            } finally {
                scope.coroutineContext.job.cancelAndJoin()
            }
        }

    @Test
    @Config(sdk = [26, 29])
    fun olderAndroidKeepsOrdinaryNotificationsWithoutPinnableChatLabels() =
        runTest {
            notifications.onIncoming(networkId, dmBufferId, BufferType.QUERY, false, chat("alert-peer", "message"))
            val notification = lane(null)
            assertEquals(listOf("message"), bodies(notification))
            assertNull(notification.shortcutId)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) assertNull(notification.bubbleMetadata)
            assertFalse(notifications.openConversationBubble(dmBufferId))
            assertFalse(context.isPublishedDirectShareTarget(dmBufferId))
            assertTrue(context.getSystemService(ShortcutManager::class.java).dynamicShortcuts.isEmpty())
        }

    @Test
    @Config(sdk = [30], shadows = [UnpublishedShortcutManager::class])
    fun unpublishedShortcutsFallBackToRegularMessageCards() =
        runTest {
            notifications.onIncoming(networkId, dmBufferId, BufferType.QUERY, false, chat("alert-peer", "message"))

            val posted = lane(null)
            assertNull(posted.shortcutId)
            assertNull(posted.bubbleMetadata)
            assertMessageActions(posted, dmBufferId, null, automotiveMessaging = true)
        }

    @Implements(ShortcutManager::class)
    class UnpublishedShortcutManager : ShadowShortcutManager() {
        @Implementation
        override fun pushDynamicShortcut(shortcut: ShortcutInfo) = Unit
    }

    @Test
    fun shareSuggestionsBoundAndRankByRetainedActivity() =
        runTest {
            val dao = db.bufferDao()
            val room = requireNotNull(dao.directShareRoom(dmBufferId))
            val laterIds =
                (1..5).map { n ->
                    dao.insert(room.copy(id = 0, name = "other$n", displayName = "other$n"))
                }
            db.messageDao().insertAll(
                listOf(
                    MessageEntity(
                        bufferId = room.id,
                        msgid = "recent",
                        serverTime = 500,
                        sender = room.displayName,
                        kind = MessageKind.PRIVMSG,
                        text = "hello",
                        dedupKey = "recent",
                    ),
                ),
            )
            assertEquals(listOf(room.id) + laterIds.takeLast(3).asReversed(), dao.observeDirectShareRooms().first().map { it.id })
        }

    @Test
    @Config(sdk = [30], shadows = [RateLimitedShortcutManager::class])
    fun genericPreviewAnonymizesPinnedShortcutWhenUpdatesAreThrottled() =
        runTest {
            val shortcuts = context.getSystemService(ShortcutManager::class.java)
            val old =
                ShortcutInfo
                    .Builder(context, "motd:chat:$dmBufferId")
                    .setShortLabel("private peer")
                    .setLongLabel("private peer on private network")
                    .setCategories(setOf("io.github.trevarj.motd.category.SHARE_CHAT"))
                    .setIntent(Intent(context, MainActivity::class.java).setAction(MotdNotifications.ACTION_OPEN_BUFFER))
                    .build()
            assertTrue(shortcuts.requestPinShortcut(old, null))
            notifications =
                MotdNotifications(
                    context,
                    db,
                    ForegroundBufferTrackerImpl(),
                    withPreview(MutableStateFlow(NotificationPreview.GENERIC)),
                    unusedConnections,
                    applicationScope = backgroundScope,
                )
            testScheduler.runCurrent()

            val pinned = shortcuts.pinnedShortcuts.single()
            val genericLabel = context.getString(R.string.notification_projection_message)
            assertEquals(genericLabel, pinned.shortLabel.toString())
            assertEquals(genericLabel, pinned.longLabel.toString())
            assertEquals(Intent.ACTION_MAIN, pinned.intent?.action)
            assertFalse("io.github.trevarj.motd.category.SHARE_CHAT" in pinned.categories.orEmpty())
        }

    @Implements(ShortcutManager::class)
    class PartialShortcutUpdates : ShadowShortcutManager() {
        @Implementation
        override fun updateShortcuts(shortcutInfoList: MutableList<ShortcutInfo>): Boolean {
            if (shortcutInfoList.any { it.shortLabel != null }) return super.updateShortcuts(shortcutInfoList)
            val published = dynamicShortcuts
            for (update in shortcutInfoList) {
                val shortcut = published.firstOrNull { it.id == update.id } ?: continue
                ReflectionHelpers.callInstanceMethod<Unit>(
                    shortcut,
                    "copyNonNullFieldsFrom",
                    ClassParameter.from(ShortcutInfo::class.java, update),
                )
            }
            return true
        }
    }

    @Implements(ShortcutManager::class)
    class RateLimitedShortcutManager : ShadowShortcutManager() {
        @Implementation
        override fun updateShortcuts(shortcutInfoList: MutableList<ShortcutInfo>): Boolean = false
    }

    @Test
    fun previewObserverClearsPrivateCardsOnReadFailureAndResubscribes() =
        runTest {
            val values = MutableStateFlow(NotificationPreview.FULL)
            val firstSubscription = AtomicBoolean(true)
            val interruptObserver = CompletableDeferred<Unit>()
            val settings =
                object : SettingsRepository by repo {
                    override val notificationPreview =
                        flow {
                            if (firstSubscription.getAndSet(false)) {
                                emit(values.value)
                                interruptObserver.await()
                                error("interrupted settings observer")
                            }
                            emitAll(values)
                        }
                }
            notifications = MotdNotifications(context, db, ForegroundBufferTrackerImpl(), settings, unusedConnections, applicationScope = backgroundScope)
            testScheduler.runCurrent()
            val processor = EventProcessor(db, TypingTrackerImpl(), notifications)
            processor.onRegistered(networkId, "me", emptyMap())
            processor.process(networkId, chat("alert-peer", "private first", "observer-first"))
            assertEquals(listOf("private first"), bodies(lane(null)))

            interruptObserver.complete(Unit)
            testScheduler.runCurrent()
            assertTrue(postedNotifications().isEmpty())

            testScheduler.advanceTimeBy(1_001)
            testScheduler.runCurrent()
            processor.process(networkId, chat("alert-peer", "private second", "observer-second", 2_000))
            assertTrue("private second" in bodies(lane(null)))

            values.value = NotificationPreview.GENERIC
            testScheduler.runCurrent()
            assertTrue(postedNotifications().isEmpty())
        }

    private fun withSettings(values: MutableStateFlow<AppSettings>): SettingsRepository =
        object : SettingsRepository by repo {
            override val settings = values
        }

    private fun withPreview(preview: MutableStateFlow<NotificationPreview>): SettingsRepository =
        object : SettingsRepository by repo {
            override val notificationPreview = preview
        }

    @Test
    fun notificationMuteClearsBothLanesWithoutReadingAndRejectsAnInFlightWatchedMention() =
        runTest {
            val id = channel()
            val settings = allSettings().also { it.startWatch(id, null) }
            val staged = CompletableDeferred<Unit>()
            val resume = CompletableDeferred<Unit>()
            var pause = false
            val gated =
                object : SettingsRepository by repo {
                    override val settings =
                        flow {
                            if (pause) {
                                staged.complete(Unit)
                                resume.await()
                            }
                            emit(repo.settings.first())
                        }
                }
            notifications = MotdNotifications(context, db, ForegroundBufferTrackerImpl(), gated, unusedConnections)
            val processor = EventProcessor(db, TypingTrackerImpl(), notifications, notificationSettings = settings)
            processor.onRegistered(networkId, "me", emptyMap())
            processor.process(networkId, chat("peer", "ordinary", "ordinary").copy(target = "#chan"))
            processor.process(networkId, chat("peer", "me: first", "first", 2_000).copy(target = "#chan"))
            assertEquals(2, postedNotifications().size)
            val before = requireNotNull(db.bufferDao().observeById(id))
            val message = chat("peer", "me: racing", "racing", 3_000).copy(target = "#chan")
            pause = true
            val posting =
                async {
                    db.withTransaction {
                        processor.process(networkId, message)
                        assertEquals(listOf("me: first"), bodies(lane("channel_mentions")))
                        assertEquals(listOf("ordinary"), bodies(lane(null)))
                    }
                }
            staged.await()
            val muting = async(start = CoroutineStart.UNDISPATCHED) { notifications.muteForOneHour(id) }
            resume.complete(Unit)
            posting.await()
            muting.await()
            val after = requireNotNull(db.bufferDao().observeById(id))
            assertTrue(requireNotNull(after.notificationMuteUntil) > System.currentTimeMillis())
            assertEquals(before.localReadAnchorTime, after.localReadAnchorTime)
            assertEquals(before.localReadAnchorEventId, after.localReadAnchorEventId)
            assertEquals(before.localUnreadFloorTime, after.localUnreadFloorTime)
            assertEquals(before.readMarkerTime, after.readMarkerTime)
            assertEquals(before.muted, after.muted)
            assertTrue(requireNotNull(db.messageDao().byMsgid(id, "racing")).notificationWatched)
            assertTrue(postedNotifications().isEmpty())
        }

    @Test
    fun failedMuteLeavesTheCardAndReleasesItsPresentationGate() =
        runTest {
            val live = EventProcessor(db, TypingTrackerImpl(), notifications)
            live.onRegistered(networkId, "me", emptyMap())
            live.process(networkId, chat("alert-peer", "first", "first"))
            val original = lane(null)
            db.openHelper.writableDatabase.execSQL(
                """CREATE TRIGGER reject_mute BEFORE UPDATE OF notificationMuteUntil ON buffers
                   BEGIN SELECT RAISE(ABORT, 'rejected mute'); END""",
            )
            assertTrue(runCatching { notifications.muteForOneHour(dmBufferId) }.isFailure)
            db.openHelper.writableDatabase.execSQL("DROP TRIGGER reject_mute")
            assertNull(db.bufferDao().observeById(dmBufferId)?.notificationMuteUntil)
            assertSame(original, lane(null))
            live.process(networkId, chat("alert-peer", "next", "next", 2_000))
            assertEquals(listOf("first", "next"), bodies(lane(null)))
        }

    @Test
    fun narrowingPreviewWhileCanonicalReadIsSuspendedCannotPostOldProjection() =
        runBlocking {
            resetImmediateFixture()
            val preview = MutableStateFlow(NotificationPreview.FULL)
            notifications = MotdNotifications(context, db, ForegroundBufferTrackerImpl(), withPreview(preview), unusedConnections)
            val incoming = chat("alert-peer", "private staged body", "projection-race")
            val recorder = EventProcessor(db, TypingTrackerImpl(), interruptedNotifier)
            recorder.onRegistered(networkId, "me", emptyMap())
            recorder.process(networkId, incoming)
            val event = requireNotNull(db.messageDao().byMsgid(dmBufferId, "projection-race"))
            val (paused, release) = pauseCanonicalRead(event.id)
            val recovery = async(Dispatchers.Default) { notifications.recoverCanonicalNotifications() }
            try {
                assertTrue(paused.await(10, TimeUnit.SECONDS))
                preview.value = NotificationPreview.GENERIC
                release.countDown()
                withTimeout(10_000) { recovery.await() }
                val posted = lane(null)
                assertEquals(listOf(context.getString(R.string.notification_projection_message)), bodies(posted))
                assertNull(posted.shortcutId)
                assertSilent(posted)
            } finally {
                beforeBoundDatabaseQuery = null
                release.countDown()
                recovery.cancel()
                recovery.join()
            }
        }

    @Test
    @Config(sdk = [30])
    fun ordinaryAndMentionLanesShareAConversationButOnlyMentionsBridge() =
        runTest {
            val channelId = channel()
            val processor = EventProcessor(db, TypingTrackerImpl(), notifications, notificationSettings = allSettings())
            processor.onRegistered(networkId, "me", emptyMap())
            processor.process(networkId, chat("alert-peer", "ordinary", "shortcut-ordinary").copy(target = "#chan"))
            processor.process(networkId, chat("alert-peer", "me: mention", "shortcut-mention", 2_000).copy(target = "#chan"))
            val ordinary = lane(null)
            val mention = lane("channel_mentions")
            assertEquals(requireNotNull(ordinary.shortcutId), mention.shortcutId)
            assertBubble(ordinary, channelId)
            assertNull(mention.bubbleMetadata)
            assertMessageActions(ordinary, channelId, null, automotiveMessaging = false)
            assertMessageActions(mention, channelId, "channel_mentions", automotiveMessaging = true)
        }

    @Test
    @Config(sdk = [30])
    fun mentionLaneBubblesOnItsOwnAndKeepsTheBubbleWhenAnOrdinaryCardArrives() =
        runTest {
            val channelId = channel()
            val processor = EventProcessor(db, TypingTrackerImpl(), notifications, notificationSettings = allSettings())
            processor.onRegistered(networkId, "me", emptyMap())
            processor.process(networkId, chat("alert-peer", "me: mention", "mention-first").copy(target = "#chan"))
            val mention = lane("channel_mentions")
            assertBubble(mention, channelId)
            mention.flags = mention.flags or Notification.FLAG_BUBBLE

            processor.process(networkId, chat("alert-peer", "ordinary", "ordinary-next", 2_000).copy(target = "#chan"))

            assertSame(mention, lane("channel_mentions"))
            val ordinary = lane(null)
            assertNull(ordinary.bubbleMetadata)
            assertEquals(mention.shortcutId, ordinary.shortcutId)
            assertMessageActions(mention, channelId, "channel_mentions", automotiveMessaging = true)
            assertMessageActions(ordinary, channelId, null, automotiveMessaging = false)
        }

    @Test
    @Config(sdk = [30])
    fun readOfAnActualBubbleKeepsItsLaneButRemovesMessageContentAndActions() =
        runTest {
            val processor = EventProcessor(db, TypingTrackerImpl(), notifications)
            processor.onRegistered(networkId, "me", emptyMap())
            processor.process(networkId, chat("alert-peer", "private body", "bubble-read"))
            val event = requireNotNull(db.messageDao().byMsgid(dmBufferId, "bubble-read"))
            val row = postedNotifications().single()
            row.notification.flags = row.notification.flags or Notification.FLAG_BUBBLE
            notifications = MotdNotifications(context, db, ForegroundBufferTrackerImpl(), repo, unusedConnections)

            notifications.onRead(dmBufferId, TimelineAnchor(event.serverTime, event.id, event.timelineOrder))

            val kept = postedNotifications().single()
            assertEquals(row.id, kept.id)
            assertEquals(row.tag, kept.tag)
            assertEquals(row.notification.channelId, kept.notification.channelId)
            assertEquals(row.notification.shortcutId, kept.notification.shortcutId)
            assertBubble(kept.notification, dmBufferId, suppressed = true)
            assertSilent(kept.notification)
            assertTrue(bodies(kept.notification).isEmpty())
            assertNull(kept.notification.extras.getLongArray("motd.notificationEventIds"))
            assertTrue(kept.notification.actions.isNullOrEmpty())
            assertFalse(shadowOf(kept.notification.contentIntent).savedIntent.hasExtra(MotdNotifications.EXTRA_EVENT_ID))
        }

    @Test
    @Config(sdk = [30])
    fun readingABubbleDoesNotKeepItAfterItsNetworkIsHidden() =
        runTest {
            val processor = EventProcessor(db, TypingTrackerImpl(), notifications)
            processor.onRegistered(networkId, "me", emptyMap())
            processor.process(networkId, chat("alert-peer", "private body", "hidden-bubble"))
            val event = requireNotNull(db.messageDao().byMsgid(dmBufferId, "hidden-bubble"))
            val notification = lane(null)
            notification.flags = notification.flags or Notification.FLAG_BUBBLE
            val network = requireNotNull(db.networkDao().byId(networkId))
            db.networkDao().update(network.copy(hiddenLocally = true))

            notifications.onRead(dmBufferId, TimelineAnchor(event.serverTime, event.id, event.timelineOrder))

            assertTrue(postedNotifications().isEmpty())
        }

    @Test
    @Config(sdk = [30], shadows = [BubbleTestNotificationManager::class])
    fun explicitBubbleOpeningSuppressesAnExistingRowOrCreatesANeutralAnchor() =
        runTest {
            val roomId = channel()
            val native = context.getSystemService(NotificationManager::class.java)
            val platform = Shadow.extract<BubbleTestNotificationManager>(native)
            platform.setNotificationsEnabled(false)
            assertFalse(notifications.openConversationBubble(roomId))
            assertTrue(postedNotifications().isEmpty())
            platform.setNotificationsEnabled(true)
            val messages = native.getNotificationChannel(MotdNotifications.CHANNEL_MESSAGES)
            native.deleteNotificationChannel(messages.id)
            assertFalse(notifications.openConversationBubble(roomId))
            assertTrue(postedNotifications().isEmpty())
            native.createNotificationChannel(messages)
            assertTrue(notifications.openConversationBubble(roomId))

            val anchor = lane(null)
            assertBubble(anchor, roomId, expanded = true, suppressed = true)
            assertSilent(anchor)
            assertTrue(bodies(anchor).isEmpty())
            assertTrue(anchor.actions.isNullOrEmpty())
            assertEquals(MotdNotifications.messageNotificationId(roomId), postedNotifications().single().id)

            native.cancel(MotdNotifications.messageNotificationId(roomId))
            notifications.onIncoming(networkId, roomId, BufferType.CHANNEL, true, chat("alert-peer", "me: ping").copy(target = "#chan"))
            val mention = lane("channel_mentions")
            assertBubble(mention, roomId)
            assertTrue(notifications.openConversationBubble(roomId))
            assertEquals(listOf("channel_mentions"), postedNotifications().map { it.tag })
            val opened = lane("channel_mentions")
            assertEquals(mention.channelId, opened.channelId)
            assertEquals(listOf("me: ping"), bodies(opened))
            assertBubble(opened, roomId, expanded = true, suppressed = true)
            assertSilent(opened)
            assertTrue(opened.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0)
            assertMessageActions(opened, roomId, "channel_mentions", automotiveMessaging = true)
        }

    @Test
    @Config(sdk = [30], shadows = [BubbleTestNotificationManager::class])
    fun systemRejectionDoesNotLeaveTheAnchorInTheShade() =
        runTest {
            val native = context.getSystemService(NotificationManager::class.java)
            Shadow.extract<BubbleTestNotificationManager>(native).allowBubbles = false

            assertFalse(notifications.openConversationBubble(dmBufferId))
            assertTrue(postedNotifications().isEmpty())
        }

    @Implements(NotificationManager::class)
    class BubbleTestNotificationManager : ShadowNotificationManager() {
        var allowBubbles = true

        @Implementation
        protected fun areBubblesAllowed(): Boolean = true

        @Implementation
        override fun notify(
            tag: String?,
            id: Int,
            notification: Notification,
        ) {
            if (allowBubbles && notification.bubbleMetadata?.autoExpandBubble == true) {
                notification.flags = notification.flags or Notification.FLAG_BUBBLE
            }
            super.notify(tag, id, notification)
        }
    }

    @Test
    fun recoveryUsesPersistedKeywordLanesAfterRuleChanges() =
        runTest {
            val channelId = channel()
            val recorder = EventProcessor(db, TypingTrackerImpl(), interruptedNotifier, notificationSettings = allSettings(), settingsRepository = repo)
            recorder.onRegistered(networkId, "me", emptyMap())
            val original = repo.keywordHighlightRules.first()
            try {
                repo.setKeywordHighlightRules(listOf(KeywordHighlightRule("silent", false), KeywordHighlightRule("alert", true)))
                recorder.process(networkId, chat("peer", "project silent", "silent-recovery").copy(target = "#chan"))
                recorder.processPush(networkId, chat("peer", "project alert", "alert-recovery", 2_000).copy(target = "#chan"))

                repo.setKeywordHighlightRules(listOf(KeywordHighlightRule("silent", true), KeywordHighlightRule("alert", false)))
                notifications.recoverCanonicalNotifications()

                val ordinary = lane(null)
                val mention = lane("channel_mentions")
                assertEquals(listOf("project silent"), bodies(ordinary))
                assertEquals(listOf("project alert"), bodies(mention))
                assertSilent(ordinary)
                assertSilent(mention)
                for (msgid in listOf("silent-recovery", "alert-recovery")) {
                    val row = requireNotNull(db.messageDao().byMsgid(channelId, msgid))
                    assertTrue(row.notificationHandled)
                    assertFalse(row.notificationClaimed)
                }
            } finally {
                repo.setKeywordHighlightRules(original)
            }
        }

    @Test
    fun coalescenceOnlyRetiresDowngradedEventFromSurvivingMentionCard() =
        runTest {
            val winnerId = channel()
            val loserId = channel("#older")
            val live = EventProcessor(db, TypingTrackerImpl(), notifications, notificationSettings = allSettings(), settingsRepository = repo)
            live.onRegistered(networkId, "me", emptyMap())
            val original = repo.keywordHighlightRules.first()
            try {
                val message = chat("peer", "project keyword", serverTime = 2_000).copy(target = "#chan")
                val tagged = message.copy(ctx = message.ctx.copy(serverTimeSource = ServerTimeSource.TAG))
                repo.setKeywordHighlightRules(listOf(KeywordHighlightRule("keyword", false)))
                live.process(networkId, IrcEvent.HistoryBatch("#older", listOf(tagged.copy(target = "#older"))))
                repo.setKeywordHighlightRules(listOf(KeywordHighlightRule("keyword", true)))
                live.process(networkId, chat("peer", "me: already read", "read-mention", 1_250).copy(target = "#chan"))
                live.process(networkId, chat("peer", "regular", "ordinary", 1_400).copy(target = "#chan"))
                live.process(networkId, chat("peer", "me: healthy mention", "healthy", 1_500).copy(target = "#chan"))
                live.process(networkId, chat("disabled-mention-sender", "me: opted out", "disabled", 1_750).copy(target = "#chan"))
                live.process(networkId, tagged)
                val ordinary = lane(null)
                assertEquals(
                    listOf("me: already read", "me: healthy mention", "me: opted out", "project keyword"),
                    bodies(lane("channel_mentions")),
                )
                val read = requireNotNull(db.messageDao().byMsgid(winnerId, "read-mention"))
                val winner = requireNotNull(db.bufferDao().observeById(winnerId))
                db.bufferDao().update(winner.copy(localReadAnchorTime = read.serverTime, localReadAnchorEventId = read.id))
                notifications.onRead(winnerId, TimelineAnchor(read.serverTime, read.id, read.timelineOrder))
                repo.setFool("disabled-mention-sender", true)
                repo.setFoolPreferences("disabled-mention-sender", FoolPreferences(notifyMentions = false))

                notifications = MotdNotifications(context, db, ForegroundBufferTrackerImpl(), repo, unusedConnections)
                BufferStore(db, notifier = notifications).mergeRooms(winnerId, loserId)

                assertSame(ordinary, lane(null))
                val retained = lane("channel_mentions")
                assertEquals(listOf("me: healthy mention"), bodies(retained))
                assertSilent(retained)
                assertLaneAnchor(retained, requireNotNull(db.messageDao().byMsgid(winnerId, "healthy")))
            } finally {
                repo.setKeywordHighlightRules(original)
            }
        }

    @Test
    fun queryDowngradeRebuildsTheNullTagCardWithoutTouchingAnOrdinaryChannelCard() =
        runTest {
            val channelId = channel()
            val otherQuery =
                db.bufferDao().insert(
                    BufferEntity(networkId = networkId, name = "older-peer", displayName = "older-peer", type = BufferType.QUERY),
                )
            val live = EventProcessor(db, TypingTrackerImpl(), notifications, notificationSettings = allSettings(), settingsRepository = repo)
            live.onRegistered(networkId, "me", emptyMap())
            val original = repo.keywordHighlightRules.first()
            try {
                val body = chat("alert-peer", "project keyword", serverTime = 2_000)
                repo.setKeywordHighlightRules(listOf(KeywordHighlightRule("keyword", false)))
                live.process(networkId, IrcEvent.HistoryBatch("older-peer", listOf(body)))
                repo.setKeywordHighlightRules(listOf(KeywordHighlightRule("keyword", true)))
                live.process(networkId, chat("regular-peer", "regular", "independent-ordinary").copy(target = "#chan"))
                live.process(networkId, body)

                fun card(bufferId: Long) = postedNotifications().single { it.id == MotdNotifications.messageNotificationId(bufferId) && it.tag == null }.notification

                val ordinary = card(channelId)
                assertEquals(MotdNotifications.CHANNEL_MENTIONS, card(dmBufferId).extras.getString("motd.messageChannel"))
                notifications = MotdNotifications(context, db, ForegroundBufferTrackerImpl(), repo, unusedConnections)
                BufferStore(db, notifier = notifications).mergeRooms(dmBufferId, otherQuery)

                assertSame(ordinary, card(channelId))
                val query = card(dmBufferId)
                assertEquals(listOf("project keyword"), bodies(query))
                assertEquals(MotdNotifications.CHANNEL_MESSAGES, query.extras.getString("motd.messageChannel"))
                assertSilent(query)
            } finally {
                repo.setKeywordHighlightRules(original)
            }
        }

    @Test
    fun watchedKeywordLossRetiresAnIneligibleCardEvenWhenADirectMentionSurvives() =
        runTest {
            val channelId = channel()
            val settings = allSettings()
            val live = EventProcessor(db, TypingTrackerImpl(), notifications, notificationSettings = settings, settingsRepository = repo)
            live.onRegistered(networkId, "me", emptyMap())
            val original = repo.keywordHighlightRules.first()
            try {
                live.process(networkId, chat("me", "parent", "watched-parent").copy(target = "#chan", isSelf = true))
                live.process(networkId, chat("peer", "regular", "watched-ordinary", 1_500).copy(target = "#chan"))
                val ordinary = lane(null)
                settings.setChannel(channelId, NotificationMode.OFF)
                settings.startWatch(channelId, null)
                val earlier =
                    chat("peer", "project keyword", "watched-canonical", 80_000).copy(target = "#chan", replyToMsgid = "watched-parent")
                repo.setKeywordHighlightRules(listOf(KeywordHighlightRule("keyword", false)))
                live.process(networkId, IrcEvent.HistoryBatch("#chan", listOf(earlier)))
                repo.setKeywordHighlightRules(listOf(KeywordHighlightRule("keyword", true)))
                live.processPush(
                    networkId,
                    earlier.copy(
                        ctx = earlier.ctx.copy(msgid = null, serverTime = 150_000, serverTimeSource = ServerTimeSource.LOCAL),
                        replyToMsgid = null,
                    ),
                )
                assertEquals(listOf("project keyword"), bodies(lane("channel_mentions")))

                live.process(networkId, IrcEvent.HistoryBatch("#chan", listOf(earlier)))

                val canonical = requireNotNull(db.messageDao().byMsgid(channelId, "watched-canonical"))
                assertTrue(canonical.directMention)
                assertEquals(KeywordMatch.SILENT, canonical.keywordMatch)
                assertFalse(canonical.notificationEligible)
                assertFalse(canonical.notificationWatched)
                assertSame(ordinary, postedNotifications().single().notification)
            } finally {
                repo.setKeywordHighlightRules(original)
            }
        }

    @Test
    fun redirectedRecoveryCandidateIsNotPostedOrHandledAfterKeywordDowngrade() =
        runBlocking {
            resetImmediateFixture()
            val winnerId = channel()
            val loserId = channel("#newer")
            val recorder = EventProcessor(db, TypingTrackerImpl(), interruptedNotifier, settingsRepository = repo)
            recorder.onRegistered(networkId, "me", emptyMap())
            val message = chat("peer", "project keyword", serverTime = 2_000).copy(target = "#chan")
            val tagged = message.copy(ctx = message.ctx.copy(serverTimeSource = ServerTimeSource.TAG))
            val original = repo.keywordHighlightRules.first()
            try {
                repo.setKeywordHighlightRules(listOf(KeywordHighlightRule("keyword", false)))
                recorder.process(networkId, IrcEvent.HistoryBatch("#chan", listOf(tagged)))
                val first = db.canonicalTimelineDao().eventsForRoom(winnerId).single()
                repo.setKeywordHighlightRules(listOf(KeywordHighlightRule("keyword", true)))
                recorder.processPush(networkId, tagged.copy(target = "#newer"))
                val candidate = db.canonicalTimelineDao().eventsForRoom(loserId).single()
                val (paused, release) = pauseCanonicalRead(candidate.id)
                val recovery = async(Dispatchers.Default) { notifications.recoverCanonicalNotifications() }
                try {
                    assertTrue(paused.await(10, TimeUnit.SECONDS))
                    CanonicalTimelineStore(db).moveEventsToRoom(networkId, loserId, winnerId)
                    release.countDown()
                    withTimeout(10_000) { recovery.await() }

                    val canonical = requireNotNull(db.messageDao().byCanonicalId(candidate.id))
                    assertEquals(first.id, canonical.id)
                    assertEquals(KeywordMatch.SILENT, canonical.keywordMatch)
                    assertFalse(canonical.notificationEligible)
                    assertFalse(canonical.notificationHandled)
                    assertFalse(canonical.notificationClaimed)
                    assertTrue(postedNotifications().isEmpty())
                } finally {
                    beforeBoundDatabaseQuery = null
                    release.countDown()
                    recovery.cancel()
                    recovery.join()
                }
            } finally {
                repo.setKeywordHighlightRules(original)
            }
        }

    @Test
    fun redactionRetiresAffectedAndroidRowAfterRecreationWithoutRestoringTheBody() =
        runTest {
            val channelId = channel()
            val settings = allSettings()
            val live = EventProcessor(db, TypingTrackerImpl(), notifications, notificationSettings = settings)
            live.onRegistered(networkId, "me", emptyMap())
            val original = chat("alert-peer", "private original", "redacted-notification").copy(target = "#chan")
            live.process(networkId, original)
            live.process(networkId, chat("alert-peer", "me: unaffected", "unaffected-notification", 2_000).copy(target = "#chan"))
            assertEquals(listOf(original.text), bodies(lane(null)))
            val mention = lane("channel_mentions")

            notifications = MotdNotifications(context, db, ForegroundBufferTrackerImpl(), repo, unusedConnections)
            val recreated = EventProcessor(db, TypingTrackerImpl(), notifications, notificationSettings = settings)
            recreated.onRegistered(networkId, "me", emptyMap())
            recreated.process(
                networkId,
                IrcEvent.MessageRedacted(original.ctx.copy(msgid = null, serverTime = 3_000), Prefix("oper"), "#chan", "redacted-notification", null),
            )
            val redacted = requireNotNull(db.messageDao().byMsgid(channelId, "redacted-notification"))
            assertEquals(MessageKind.REDACTED, redacted.kind)
            assertSame(mention, postedNotifications().single().notification)
            notifications.onCanonicalIncoming(networkId, channelId, BufferType.CHANNEL, false, redacted.id, original, refreshOnly = false)
            assertSame(mention, postedNotifications().single().notification)

            recreated.process(networkId, chat("alert-peer", "new ordinary", "redaction-next", 4_000).copy(target = "#chan"))
            assertEquals(listOf("new ordinary"), bodies(lane(null)))
        }

    @Test
    fun offersAndInvitationsAlertLiveAndRecoverSilentlyWithPrivatePreviews() =
        runTest {
            val preview = MutableStateFlow(NotificationPreview.GENERIC)
            notifications = MotdNotifications(context, db, ForegroundBufferTrackerImpl(), withPreview(preview), unusedConnections)
            val live = EventProcessor(db, TypingTrackerImpl(), notifications)
            live.onRegistered(networkId, "me", emptyMap())
            val ctx = chat("alert-peer", "").ctx
            val invite = IrcEvent.Invited(ctx.copy(msgid = "live-invite"), "private-inviter", "me", "#private-channel")
            val offer =
                IrcEvent.DccSend(
                    ctx = ctx.copy(msgid = "live-offer", serverTime = 2_000),
                    source = Prefix("private-sender"),
                    target = "me",
                    offer =
                        IrcEvent.DccSendOffer(
                            protocol = IrcEvent.DccFileProtocol.SEND,
                            filename = "private-file.txt",
                            endpoint = IrcEvent.DccEndpoint("192.0.2.10", 49_152, IrcEvent.DccAddressKind.IPV4_DOTTED),
                            sizeBytes = 1_024,
                            token = null,
                        ),
                )
            live.process(networkId, invite)
            live.process(networkId, offer)
            val inviteNotification = postedNotifications().single { it.notification.channelId == MotdNotifications.CHANNEL_INVITATIONS }.notification
            val offerNotification = postedNotifications().single { it.notification.channelId == MotdNotifications.CHANNEL_TRANSFERS }.notification
            for ((notification, title) in listOf(
                inviteNotification to R.string.notification_projection_invitation,
                offerNotification to R.string.notification_projection_offer,
            )) {
                assertAlerting(notification)
                assertEquals(context.getString(title), notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
                assertNull(notification.extras.getCharSequence(Notification.EXTRA_TEXT))
                assertNull(notification.extras.getCharSequence(Notification.EXTRA_BIG_TEXT))
                assertNull(notification.extras.getCharSequence(Notification.EXTRA_SUB_TEXT))
                assertTrue(notification.publicVersion.actions.isNullOrEmpty())
            }
            assertEquals(
                listOf(R.string.notification_projection_join, R.string.notification_projection_dismiss).map(context::getString),
                inviteNotification.actions.map { it.title.toString() },
            )
            assertEquals(
                context.getString(R.string.notification_projection_open_to_save),
                offerNotification.actions
                    .single()
                    .title
                    .toString(),
            )
            val postedOfferId = postedNotifications().single { it.notification.channelId == MotdNotifications.CHANNEL_TRANSFERS }.id
            val legacyInviteCollision = ((postedOfferId and 0x0fffffff) or 0x10000000).toLong()
            notifications.onInvitationResolved(legacyInviteCollision)
            assertSame(offerNotification, postedNotifications().single { it.id == postedOfferId }.notification)
            val invitedRoom = requireNotNull(db.bufferDao().byName(networkId, "#private-channel"))
            notifications.watchEnded(invitedRoom.id)
            val watch = postedNotifications().single { it.id == MotdNotifications.watchEndedNotificationId(invitedRoom.id) }.notification
            assertSilent(watch)
            assertEquals(context.getString(R.string.notification_projection_watch_ended), watch.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
            context.getSystemService(android.app.NotificationManager::class.java).cancelAll()

            val interrupted =
                EventProcessor(
                    db,
                    TypingTrackerImpl(),
                    object : MessageNotifier by MessageNotifier.Noop {
                        override suspend fun onInvitation(
                            networkId: Long,
                            bufferId: Long,
                            messageId: Long,
                        ) {
                            error("interrupted invitation")
                        }

                        override suspend fun onDccTransferOffer(
                            networkId: Long,
                            bufferId: Long,
                            messageId: Long,
                            silent: Boolean,
                        ) {
                            error("interrupted file offer")
                        }
                    },
                )
            interrupted.onRegistered(networkId, "me", emptyMap())
            interrupted.process(networkId, invite.copy(ctx = ctx.copy(msgid = "recovered-invite", serverTime = 3_000)))
            interrupted.process(networkId, offer.copy(ctx = ctx.copy(msgid = "recovered-offer", serverTime = 4_000)))
            preview.value = NotificationPreview.FULL
            notifications.recoverCanonicalNotifications()
            assertEquals(
                setOf(MotdNotifications.CHANNEL_INVITATIONS, MotdNotifications.CHANNEL_TRANSFERS),
                postedNotifications().map { it.notification.channelId }.toSet(),
            )
            postedNotifications().forEach { assertSilent(it.notification) }
            val recoveredInvite = postedNotifications().single { it.notification.channelId == MotdNotifications.CHANNEL_INVITATIONS }.notification
            val recoveredOffer = postedNotifications().single { it.notification.channelId == MotdNotifications.CHANNEL_TRANSFERS }.notification
            assertEquals(
                context.getString(R.string.system_invitation_body, "private-inviter", "#private-channel"),
                recoveredInvite.extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString(),
            )
            assertEquals(
                context.getString(
                    R.string.system_transfer_offer_body_with_size,
                    "private-file.txt",
                    context.getString(R.string.system_transfer_size_kib, 1),
                ),
                recoveredOffer.extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString(),
            )
        }

    @Test
    fun eligibleBodies_slideQuietWindowToExactThirtySecondBoundary() =
        runTest {
            val processor = EventProcessor(db, TypingTrackerImpl(), notifications)
            processor.onRegistered(networkId, "me", emptyMap())
            processor.process(networkId, chat("alert-peer", "first", "quiet-first"))
            assertAlerting(lane(null))
            ShadowSystemClock.advanceBy(Duration.ofSeconds(20))
            processor.process(networkId, chat("alert-peer", "burst", "quiet-burst", 2_000))
            assertSilent(lane(null))
            ShadowSystemClock.advanceBy(Duration.ofMillis(29_999))
            processor.process(networkId, chat("alert-peer", "still burst", "quiet-last", 3_000))
            assertSilent(lane(null))
            ShadowSystemClock.advanceBy(Duration.ofSeconds(30))
            processor.process(networkId, chat("alert-peer", "rearmed", "quiet-next", 4_000))
            assertAlerting(lane(null))
            assertEquals(listOf("first", "burst", "still burst", "rearmed"), bodies(lane(null)))
        }

    @Test
    fun fullBufferIds_haveIndependentWindowsEvenWithSameNotificationId() =
        runTest {
            val otherId = dmBufferId + (1L shl 60)
            db.bufferDao().insert(
                BufferEntity(id = otherId, networkId = networkId, name = "other-peer", displayName = "other-peer", type = BufferType.QUERY),
            )
            notifications.onIncoming(networkId, dmBufferId, BufferType.QUERY, false, chat("alert-peer", "first"))
            assertAlerting(lane(null))
            notifications.onIncoming(networkId, otherId, BufferType.QUERY, false, chat("other-peer", "other"))
            assertAlerting(lane(null))
            notifications.onIncoming(networkId, dmBufferId, BufferType.QUERY, false, chat("alert-peer", "burst"))
            assertSilent(lane(null))
        }

    @Test
    fun localQuietHoursRespectBoundariesWithoutUpdatingTheCardOrCooldown() =
        runTest {
            val values = MutableStateFlow(repo.settings.first().copy(quietHoursEnabled = true, quietHoursStartMinute = 22 * 60, quietHoursEndMinute = 7 * 60))
            var now = 0L
            notifications = MotdNotifications(context, db, ForegroundBufferTrackerImpl(), withSettings(values), unusedConnections, clock = AppClock { now })

            suspend fun arrival(
                hour: Int,
                minute: Int,
                text: String,
            ) {
                now =
                    LocalDate
                        .of(2025, 1, 15)
                        .atTime(hour, minute)
                        .atZone(ZoneId.systemDefault())
                        .toInstant()
                        .toEpochMilli()
                notifications.onIncoming(networkId, dmBufferId, BufferType.QUERY, false, chat("alert-peer", text))
            }

            arrival(21, 59, "before")
            val before = lane(null)
            assertAlerting(before)
            ShadowSystemClock.advanceBy(Duration.ofSeconds(20))
            arrival(22, 0, "start")
            arrival(0, 0, "midnight")
            arrival(6, 59, "last minute")
            assertSame(before, lane(null))
            ShadowSystemClock.advanceBy(Duration.ofSeconds(10))
            arrival(7, 0, "end")
            val end = lane(null)
            assertEquals("end", bodies(end).last())
            assertAlerting(end)

            values.value = values.value.copy(quietHoursStartMinute = 7 * 60, quietHoursEndMinute = 8 * 60)
            arrival(7, 0, "daytime start")
            assertSame(end, lane(null))
            arrival(8, 0, "daytime end")
            assertEquals("daytime end", bodies(lane(null)).last())
            values.value = values.value.copy(quietHoursStartMinute = 8 * 60)
            arrival(8, 0, "equal endpoints")
            assertEquals("equal endpoints", bodies(lane(null)).last())
        }

    @Test
    fun confirmedAwaySuppressesWatchedPushAndClaimedRecoveryOnlyForItsNetwork() =
        runTest {
            val channelId = mutedChannel()
            val watch = allSettings()
            watch.startWatch(channelId, null)
            val connections =
                object : NoopConnectionManager() {
                    override val selfAwayStates = MutableStateFlow(mapOf<Long, String?>(networkId to null))
                }
            val values = MutableStateFlow(repo.settings.first().copy(suppressAlertsWhileAway = true))
            notifications = MotdNotifications(context, db, ForegroundBufferTrackerImpl(), withSettings(values), { connections })
            val live = EventProcessor(db, TypingTrackerImpl(), notifications, notificationSettings = watch)
            live.onRegistered(networkId, "me", emptyMap())
            val push = chat("alert-peer", "me: watched", "away-push").copy(target = "#chan")
            live.processPush(networkId, push)
            val stored = requireNotNull(db.messageDao().byMsgid(channelId, "away-push"))
            assertTrue(stored.notificationHandled && stored.notificationEligible && stored.notificationWatched && stored.alertsAsMention)
            assertTrue(postedNotifications().isEmpty())

            val interrupted = EventProcessor(db, TypingTrackerImpl(), interruptedNotifier)
            interrupted.onRegistered(networkId, "me", emptyMap())
            interrupted.process(networkId, chat("alert-peer", "missed", "away-recovery"))
            val claimed = requireNotNull(db.messageDao().byMsgid(dmBufferId, "away-recovery"))
            assertTrue(claimed.notificationEligible && !claimed.notificationHandled)
            notifications.recoverCanonicalNotifications()
            assertEquals(true, db.messageDao().byId(claimed.id)?.notificationHandled)
            assertTrue(postedNotifications().isEmpty())

            connections.selfAwayStates.value = mapOf(networkId + 1 to "away elsewhere")
            notifications.recoverCanonicalNotifications()
            assertTrue(postedNotifications().isEmpty())
            live.process(networkId, chat("alert-peer", "me: back", "back-live", 2_000).copy(target = "#chan"))
            assertAlerting(lane("channel_mentions"))
        }

    @Test
    fun duplicateRecoveryAndFilteredBodies_doNotExtendQuietWindow() =
        runTest {
            val processor = EventProcessor(db, TypingTrackerImpl(), notifications)
            processor.onRegistered(networkId, "me", emptyMap())
            val first = chat("alert-peer", "first", "nonextending-first")
            processor.process(networkId, first)
            val firstPosted = lane(null)
            ShadowSystemClock.advanceBy(Duration.ofSeconds(20))
            processor.process(networkId, first)
            val event = requireNotNull(db.messageDao().byMsgid(dmBufferId, "nonextending-first"))
            notifications.onCanonicalIncoming(networkId, dmBufferId, BufferType.QUERY, false, event.id, first, watched = false, refreshOnly = true)
            assertSame(firstPosted, lane(null))
            notifications.onCanonicalIncoming(networkId, dmBufferId, BufferType.QUERY, false, event.id, first, watched = false, refreshOnly = false)
            assertSilent(lane(null))
            val interrupted = EventProcessor(db, TypingTrackerImpl(), interruptedNotifier)
            interrupted.onRegistered(networkId, "me", emptyMap())
            interrupted.process(networkId, chat("alert-peer", "recovered", "nonextending-recovered", 1_500))
            notifications.recoverCanonicalNotifications()
            assertSilent(lane(null))
            repo.setFool("alert-fool", true)
            val filtered = chat("alert-peer", "filtered", "filtered", 2_000)
            processor.process(networkId, filtered.copy(ctx = filtered.ctx.copy(account = "alert-fool")))
            ShadowSystemClock.advanceBy(Duration.ofSeconds(10))
            processor.process(networkId, chat("alert-peer", "rearmed", "nonextending-next", 3_000))
            assertAlerting(lane(null))
        }

    @Test
    @org.robolectric.annotation.Config(sdk = [33])
    fun deniedPermission_doesNotConsumeOrExtendQuietWindow() =
        runTest {
            val app = shadowOf(context as android.app.Application)
            app.denyPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
            notifications.onIncoming(networkId, dmBufferId, BufferType.QUERY, false, chat("alert-peer", "denied first"))
            app.grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
            notifications.onIncoming(networkId, dmBufferId, BufferType.QUERY, false, chat("alert-peer", "allowed first"))
            assertAlerting(lane(null))
            ShadowSystemClock.advanceBy(Duration.ofSeconds(20))
            app.denyPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
            notifications.onIncoming(networkId, dmBufferId, BufferType.QUERY, false, chat("alert-peer", "denied burst"))
            ShadowSystemClock.advanceBy(Duration.ofSeconds(10))
            app.grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
            notifications.onIncoming(networkId, dmBufferId, BufferType.QUERY, false, chat("alert-peer", "rearmed"))
            assertAlerting(lane(null))
        }

    @Test
    fun readDismissalAndNotifierRecreation_preserveWindowButRebootResetsIt() =
        runTest {
            var processor = EventProcessor(db, TypingTrackerImpl(), notifications)
            processor.onRegistered(networkId, "me", emptyMap())
            processor.process(networkId, chat("alert-peer", "first", "lifecycle-first"))
            val first = requireNotNull(db.messageDao().byMsgid(dmBufferId, "lifecycle-first"))
            notifications.onRead(dmBufferId, TimelineAnchor(first.serverTime, first.id, first.timelineOrder))
            context.getSystemService(android.app.NotificationManager::class.java).cancelAll()
            ShadowSystemClock.advanceBy(Duration.ofSeconds(10))
            processor.process(networkId, chat("alert-peer", "after read", "lifecycle-read", 1_500))
            assertSilent(lane(null))
            context.getSystemService(android.app.NotificationManager::class.java).cancelAll()
            notifications = MotdNotifications(context, db, ForegroundBufferTrackerImpl(), repo, unusedConnections)
            processor = EventProcessor(db, TypingTrackerImpl(), notifications)
            processor.onRegistered(networkId, "me", emptyMap())
            processor.process(networkId, chat("alert-peer", "after restart", "lifecycle-next", 2_000))
            assertSilent(lane(null))
            Settings.Global.putInt(context.contentResolver, Settings.Global.BOOT_COUNT, 11)
            notifications = MotdNotifications(context, db, ForegroundBufferTrackerImpl(), repo, unusedConnections)
            notifications.onIncoming(networkId, dmBufferId, BufferType.QUERY, false, chat("alert-peer", "after reboot", "lifecycle-reboot", 3_000))
            assertAlerting(lane(null))
        }

    @Test
    fun roomMerge_carriesNewestWindowAndRemovesLoserAcrossRecreation() =
        runTest {
            val loserId =
                db.bufferDao().insert(
                    BufferEntity(networkId = networkId, name = "loser", displayName = "loser", type = BufferType.QUERY),
                )
            notifications.onIncoming(networkId, dmBufferId, BufferType.QUERY, false, chat("alert-peer", "winner"))
            ShadowSystemClock.advanceBy(Duration.ofSeconds(20))
            notifications.onIncoming(networkId, loserId, BufferType.QUERY, false, chat("loser", "latest"))
            notifications.onRoomsMerged(dmBufferId, loserId)
            notifications = MotdNotifications(context, db, ForegroundBufferTrackerImpl(), repo, unusedConnections)
            ShadowSystemClock.advanceBy(Duration.ofSeconds(10))
            notifications.onIncoming(networkId, dmBufferId, BufferType.QUERY, false, chat("alert-peer", "merged"))
            assertSilent(postedNotifications().single { it.id == MotdNotifications.messageNotificationId(dmBufferId) }.notification)
            notifications.onIncoming(networkId, loserId, BufferType.QUERY, false, chat("loser", "new loser"))
            assertAlerting(postedNotifications().single { it.id == MotdNotifications.messageNotificationId(loserId) }.notification)
        }

    @Test
    fun unavailableBootIdentity_ignoresDiskButKeepsInMemoryWindow() =
        runTest {
            notifications.onIncoming(networkId, dmBufferId, BufferType.QUERY, false, chat("alert-peer", "persisted"))
            Settings.Global.putString(context.contentResolver, Settings.Global.BOOT_COUNT, null)
            notifications = MotdNotifications(context, db, ForegroundBufferTrackerImpl(), repo, unusedConnections)
            notifications.onIncoming(networkId, dmBufferId, BufferType.QUERY, false, chat("alert-peer", "without boot"))
            assertAlerting(lane(null))
            notifications.onIncoming(networkId, dmBufferId, BufferType.QUERY, false, chat("alert-peer", "in memory"))
            assertSilent(lane(null))
        }

    private suspend fun mutedChannel(name: String = "#chan"): Long =
        db.bufferDao().insert(
            BufferEntity(
                networkId = networkId,
                name = name,
                displayName = name,
                type = BufferType.CHANNEL,
                muted = true,
            ),
        )

    private val interruptedNotifier =
        object : MessageNotifier {
            override suspend fun onIncoming(
                networkId: Long,
                bufferId: Long,
                type: BufferType,
                hasMention: Boolean,
                message: IrcEvent.ChatMessage,
            ) {
                error("simulated interrupted presentation")
            }
        }

    @Test
    fun pushFirstWatchedMention_onMutedChannel_alertsOnlyOnce() =
        runTest {
            val channelId = mutedChannel()
            val watch = NotificationSettingsImpl(backgroundScope, AppClock { 0L }, onExpired = {})
            watch.startWatch(channelId, null)
            val processor = EventProcessor(db, TypingTrackerImpl(), notifications, notificationSettings = watch)
            processor.onRegistered(networkId, "me", emptyMap())
            val message = chat("alert-peer", "me: watched ping", msgid = "watched-push").copy(target = "#chan")

            processor.processPush(networkId, message)

            val posted = postedNotifications().single().notification
            assertEquals(MotdNotifications.CHANNEL_MENTIONS, posted.channelId)
            assertAlerting(posted)
            val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(posted)
            assertEquals(listOf(message.text), style?.messages?.map { it.text.toString() })

            // A dismissed push must not reappear when its live duplicate arrives.
            context.getSystemService(android.app.NotificationManager::class.java).cancelAll()
            processor.process(networkId, message)
            assertEquals(0, postedNotifications().size)
        }

    @Test
    fun interruptedWatchedMessages_afterWatchEnds_restoreHistoryAndRecoverSilentlyOnce() =
        runTest {
            val channelId = mutedChannel()
            val watch = NotificationSettingsImpl(backgroundScope, AppClock { 0L }, onExpired = {})
            watch.startWatch(channelId, null)
            val live = EventProcessor(db, TypingTrackerImpl(), notifications, notificationSettings = watch)
            live.onRegistered(networkId, "me", emptyMap())
            live.process(
                networkId,
                chat("alert-peer", "already presented", "watch-first").copy(target = "#chan"),
            )
            assertAlerting(postedNotifications().single().notification)

            val interrupted = EventProcessor(db, TypingTrackerImpl(), interruptedNotifier, notificationSettings = watch)
            interrupted.onRegistered(networkId, "me", emptyMap())
            interrupted.process(
                networkId,
                chat("alert-peer", "ordinary interrupted", "watch-ordinary", 2_000).copy(target = "#chan"),
            )
            interrupted.process(
                networkId,
                chat("alert-peer", "waves", "watch-action", 3_000).copy(target = "#chan", kind = IrcEvent.ChatKind.ACTION),
            )
            interrupted.processPush(
                networkId,
                chat("alert-peer", "me: interrupted mention", "watch-mention", 4_000).copy(target = "#chan"),
            )
            watch.stopWatch(channelId)
            notifications = MotdNotifications(context, db, ForegroundBufferTrackerImpl(), repo, unusedConnections)

            notifications.recoverCanonicalNotifications()

            assertEquals(setOf(null, "channel_mentions"), postedNotifications().map { it.tag }.toSet())
            postedNotifications().forEach { assertSilent(it.notification) }
            assertEquals(
                listOf("already presented", "ordinary interrupted", "waves"),
                bodies(lane(null)),
            )
            assertEquals(listOf("me: interrupted mention"), bodies(lane("channel_mentions")))
            assertMessageActions(lane(null), channelId, null, automotiveMessaging = false)
            assertMessageActions(lane("channel_mentions"), channelId, "channel_mentions", automotiveMessaging = true)
            assertLaneAnchor(lane(null), requireNotNull(db.messageDao().byMsgid(channelId, "watch-action")))
            assertLaneAnchor(lane("channel_mentions"), requireNotNull(db.messageDao().byMsgid(channelId, "watch-mention")))
            context.getSystemService(android.app.NotificationManager::class.java).cancelAll()
            notifications.recoverCanonicalNotifications()
            live.process(
                networkId,
                chat("alert-peer", "me: interrupted mention", "watch-mention", 4_000).copy(target = "#chan"),
            )
            assertEquals(0, postedNotifications().size)
        }

    @Test
    fun selectiveHighlightsAndNotificationSuppressionStayIndependentAcrossLivePushAndRecovery() =
        runTest {
            val channelId = mutedChannel()
            val watch = NotificationSettingsImpl(backgroundScope, AppClock { 0L }, onExpired = {})
            watch.startWatch(channelId, null)
            for ((nick, flags) in listOf("quiet" to SUPPRESS_NOTIFICATIONS, "plain" to SUPPRESS_HIGHLIGHT)) {
                db.networkIgnoreDao().upsert(
                    NetworkIgnoreEntity(
                        networkId = networkId,
                        pattern = "$nick!*@*",
                        createdAt = 1,
                        dropMessages = false,
                        suppressedSignals = flags,
                    ),
                )
            }
            val settings =
                object : SettingsRepository by repo {
                    override val keywordHighlightRules = flowOf(listOf(KeywordHighlightRule("project", alerts = true)))
                }
            val audible = mutableListOf<String>()
            val sounds =
                object : ChatSoundPlayer by ChatSoundPlayer.Noop {
                    override suspend fun onCanonicalIncoming(
                        bufferId: Long,
                        type: BufferType,
                        message: IrcEvent.ChatMessage,
                        canonical: MessageEntity,
                    ) {
                        audible += canonical.sender
                    }
                }
            val live =
                EventProcessor(
                    db,
                    TypingTrackerImpl(),
                    notifications,
                    chatSoundPlayer = sounds,
                    notificationSettings = watch,
                    settingsRepository = settings,
                )
            live.onRegistered(networkId, "me", emptyMap())
            val quietLive = chat("quiet", "me: project without alert", "quiet-live").copy(target = "#chan")
            live.process(networkId, quietLive)
            live.processPush(networkId, chat("quiet", "me: silent push", "quiet-push", 2_000).copy(target = "#chan"))
            assertTrue(postedNotifications().isEmpty())
            assertTrue(audible.isEmpty())

            val plainLive = chat("plain", "me: project without highlight", "plain-live", 3_000).copy(target = "#chan")
            live.process(networkId, plainLive)
            assertEquals(listOf("plain"), audible)
            assertEquals(listOf(plainLive.text), bodies(lane("channel_mentions")))

            val quietRow = requireNotNull(db.messageDao().byMsgid(channelId, "quiet-live"))
            val plainRow = requireNotNull(db.messageDao().byMsgid(channelId, "plain-live"))
            assertTrue(quietRow.hasMention)
            assertEquals("me", quietRow.highlightNick)
            assertFalse(plainRow.hasMention)
            assertTrue(plainRow.suppressesHighlight)
            assertEquals("me", plainRow.highlightNick)
            assertEquals("rfc1459", plainRow.highlightCaseMapping)
            assertTrue(plainRow.directMention && plainRow.alertsAsMention)
            assertEquals(KeywordMatch.ALERT, plainRow.keywordMatch)
            for (filter in ActivityFilter.entries) {
                val activity = db.messageDao().globalFeedPage(globalFeedPagingQuery(MessageVisibilitySpec(), activityFilter = filter))
                assertEquals(filter != ActivityFilter.REACTIONS, activity.any { it.message.id == quietRow.id })
                assertTrue(activity.none { it.message.id == plainRow.id })
            }

            val interrupted = EventProcessor(db, TypingTrackerImpl(), interruptedNotifier, notificationSettings = watch, settingsRepository = settings)
            interrupted.onRegistered(networkId, "me", emptyMap())
            val plainPush = chat("plain", "me: recovered project", "plain-push", 4_000).copy(target = "#chan")
            interrupted.processPush(networkId, plainPush)
            watch.stopWatch(channelId)
            notifications = MotdNotifications(context, db, ForegroundBufferTrackerImpl(), repo, unusedConnections)
            notifications.recoverCanonicalNotifications()
            val recovered = lane("channel_mentions")
            assertSilent(recovered)
            assertEquals(listOf(plainLive.text, plainPush.text), bodies(recovered))
        }

    @Test
    fun coalescenceRetiresOnlyTheSuppressedBodyFromTheOrdinaryCard() =
        runTest {
            val winnerId = channel()
            val loserId = channel("#older")
            val ruleId =
                db.networkIgnoreDao().upsert(
                    NetworkIgnoreEntity(
                        networkId = networkId,
                        pattern = "peer!*@*",
                        createdAt = 1,
                        dropMessages = false,
                        suppressedSignals = SUPPRESS_NOTIFICATIONS,
                    ),
                )
            val live = EventProcessor(db, TypingTrackerImpl(), notifications, notificationSettings = allSettings())
            val history = EventProcessor(db, TypingTrackerImpl(), MessageNotifier.Noop)
            live.onRegistered(networkId, "me", emptyMap())
            history.onRegistered(networkId, "me", emptyMap())
            val copy = chat("peer", "late duplicate", serverTime = 2_000).copy(target = "#chan")
            val tagged = copy.copy(ctx = copy.ctx.copy(serverTimeSource = ServerTimeSource.TAG))
            history.process(networkId, IrcEvent.HistoryBatch("#older", listOf(tagged.copy(target = "#older"))))
            db.networkIgnoreDao().setEnabled(ruleId, false)
            live.process(networkId, chat("other", "keep ordinary", "keep", 1_000).copy(target = "#chan"))
            live.process(networkId, tagged)
            live.process(networkId, chat("other", "me: keep the other lane", "keep-mention", 3_000).copy(target = "#chan"))
            assertEquals(listOf("keep ordinary", "late duplicate"), bodies(lane(null)))
            val mentionCard = lane("channel_mentions")

            BufferStore(db, notifier = notifications).mergeRooms(winnerId, loserId)

            assertEquals(listOf("keep ordinary"), bodies(lane(null)))
            assertSilent(lane(null))
            assertSame(mentionCard, lane("channel_mentions"))
            val merged = db.canonicalTimelineDao().eventsForRoom(winnerId).single { it.text == "late duplicate" }
            assertEquals(SUPPRESS_NOTIFICATIONS, merged.suppressedSignals)
        }

    @Test
    fun watchedRecovery_survivesHistoryIdentityUpgradeAndRoomCoalescence() =
        runTest {
            val winnerId = mutedChannel("#renamed")
            val channelId = mutedChannel()
            val watch = NotificationSettingsImpl(backgroundScope, AppClock { 0L }, onExpired = {})
            val processor = EventProcessor(db, TypingTrackerImpl(), interruptedNotifier, notificationSettings = watch)
            processor.onRegistered(networkId, "me", emptyMap())
            val message = chat("alert-peer", "survives coalescence").copy(target = "#chan")
            processor.process(
                networkId,
                IrcEvent.HistoryBatch("#renamed", listOf(message.copy(target = "#renamed"))),
            )
            watch.startWatch(channelId, null)
            processor.process(networkId, message)
            watch.stopWatch(channelId)
            processor.process(
                networkId,
                IrcEvent.HistoryBatch(
                    "#chan",
                    listOf(message.copy(ctx = message.ctx.copy(msgid = "upgraded-watch"))),
                ),
            )
            BufferStore(db).mergeRooms(winnerId, channelId)

            notifications.recoverCanonicalNotifications()

            assertEquals(1, db.messageDao().countForBuffer(winnerId))
            val recovered = postedNotifications().single().notification
            assertSilent(recovered)
            val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(recovered)
            assertEquals(listOf(message.text), style?.messages?.map { it.text.toString() })
            context.getSystemService(android.app.NotificationManager::class.java).cancelAll()
            notifications.recoverCanonicalNotifications()
            assertEquals(0, postedNotifications().size)
        }

    @Test
    fun inheritedAll_recoveryRestoresContextSilentlyOnceWithoutBypassingMute() =
        runTest {
            val channelId =
                db.bufferDao().insert(
                    BufferEntity(networkId = networkId, name = "#all", displayName = "#all", type = BufferType.CHANNEL),
                )
            val mutedId = mutedChannel("#muted")
            val settings = NotificationSettingsImpl(backgroundScope, AppClock { 0L }, onExpired = {})
            settings.setServer(networkId, NotificationMode.ALL)
            val live = EventProcessor(db, TypingTrackerImpl(), notifications, notificationSettings = settings)
            live.onRegistered(networkId, "me", emptyMap())
            live.process(
                networkId,
                IrcEvent.HistoryBatch("#all", listOf(chat("alert-peer", "history context", "all-history").copy(target = "#all"))),
            )
            live.process(networkId, chat("alert-peer", "first all", "all-first", 2_000).copy(target = "#all"))
            live.process(networkId, chat("alert-peer", "muted first", "all-muted-first", 2_000).copy(target = "#muted"))
            assertEquals(1, postedNotifications().size)
            assertAlerting(postedNotifications().single().notification)

            val interrupted = EventProcessor(db, TypingTrackerImpl(), interruptedNotifier, notificationSettings = settings)
            interrupted.onRegistered(networkId, "me", emptyMap())
            interrupted.process(networkId, chat("alert-peer", "interrupted all", "all-interrupted", 3_000).copy(target = "#all"))
            interrupted.process(networkId, chat("alert-peer", "muted interrupted", "all-muted", 3_000).copy(target = "#muted"))
            settings.setServer(networkId, NotificationMode.OFF)
            notifications = MotdNotifications(context, db, ForegroundBufferTrackerImpl(), repo, unusedConnections)

            notifications.recoverCanonicalNotifications()

            val recovered = postedNotifications().single().notification
            assertSilent(recovered)
            val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(recovered)
            assertEquals(listOf("history context", "first all", "interrupted all"), style?.messages?.map { it.text.toString() })
            val unmuted = requireNotNull(db.messageDao().byMsgid(channelId, "all-interrupted"))
            val muted = requireNotNull(db.messageDao().byMsgid(mutedId, "all-muted"))
            assertEquals(true, unmuted.notificationEligible)
            assertEquals(true, unmuted.notificationHandled)
            assertEquals(false, unmuted.notificationWatched)
            assertEquals(true, muted.notificationEligible)
            assertEquals(true, muted.notificationHandled)
            assertEquals(false, muted.notificationWatched)
            context.getSystemService(android.app.NotificationManager::class.java).cancelAll()
            notifications.recoverCanonicalNotifications()
            assertEquals(0, postedNotifications().size)
        }

    @Test
    fun currentWatch_doesNotMakeEarlierMessagesOrPlaybackRecoverable() =
        runTest {
            val channelId = mutedChannel()
            val watch = NotificationSettingsImpl(backgroundScope, AppClock { 0L }, onExpired = {})
            val processor = EventProcessor(db, TypingTrackerImpl(), interruptedNotifier, notificationSettings = watch)
            processor.onRegistered(networkId, "me", emptyMap())
            processor.process(
                networkId,
                chat("alert-peer", "before watch", "unwatched-live").copy(target = "#chan"),
            )
            processor.processPush(
                networkId,
                chat("alert-peer", "me: before watch", "unwatched-mention").copy(target = "#chan"),
            )
            watch.startWatch(channelId, null)
            processor.processPush(
                networkId,
                chat("alert-peer", "pushed ordinary", "watched-push-ordinary").copy(target = "#chan"),
            )
            processor.process(
                networkId,
                IrcEvent.HistoryBatch(
                    "#chan",
                    listOf(chat("alert-peer", "historical", "watched-history").copy(target = "#chan")),
                ),
            )
            processor.process(
                networkId,
                IrcEvent.PlaybackBatch(
                    source = IrcEvent.PlaybackSource.ZNC_PLAYBACK,
                    target = "#chan",
                    items =
                        listOf(
                            IrcEvent.PlaybackItem.from(
                                chat("alert-peer", "replayed", "watched-replay").copy(target = "#chan"),
                                ordinal = 0,
                            ),
                        ),
                ),
            )
            processor.process(
                networkId,
                chat("alert-peer", "notice", "watched-notice").copy(target = "#chan", kind = IrcEvent.ChatKind.NOTICE),
            )
            processor.process(
                networkId,
                chat("me", "me: self", "watched-self").copy(target = "#chan", isSelf = true),
            )

            notifications.recoverCanonicalNotifications()

            assertEquals(0, postedNotifications().size)
        }

    @Test
    fun firstPresentation_ofDm_alertsThroughMessagesChannel() =
        runTest {
            notifications.onIncoming(
                networkId = networkId,
                bufferId = dmBufferId,
                type = BufferType.QUERY,
                hasMention = false,
                message = chat("alert-peer", "hello"),
            )

            val posted = postedNotifications().single().notification
            assertEquals(MotdNotifications.CHANNEL_MESSAGES, posted.channelId)
            assertAlerting(posted)
            assertEquals(listOf("hello"), bodies(posted))
            assertMessageActions(posted, dmBufferId, null, automotiveMessaging = true)
        }

    @Test
    fun outOfOrderDmKeepsNewest25BodiesAndAnchorsInWarmAndRecreatedNotifier() =
        runTest {
            for (recreate in listOf(false, true)) {
                context.getSystemService(NotificationManager::class.java).cancelAll()
                val nick = "order-$recreate"
                val bufferId = db.bufferDao().insert(BufferEntity(networkId = networkId, name = nick, displayName = nick, type = BufferType.QUERY))

                fun row(
                    text: String,
                    time: Long,
                    order: Long = 0,
                ) = MessageEntity(
                    bufferId = bufferId,
                    msgid = text,
                    serverTime = time,
                    sender = nick,
                    kind = MessageKind.PRIVMSG,
                    text = text,
                    dedupKey = text,
                    timelineOrder = order,
                    notificationEligible = true,
                )

                suspend fun post(event: MessageEntity) {
                    notifications.onCanonicalIncoming(
                        networkId,
                        bufferId,
                        BufferType.QUERY,
                        false,
                        event.id,
                        chat(nick, event.text, event.msgid, event.serverTime),
                        refreshOnly = false,
                    )
                }

                fun recreateNotifier() {
                    notifications = MotdNotifications(context, db, ForegroundBufferTrackerImpl(), repo, unusedConnections)
                }

                fun assertCard(expected: List<MessageEntity>) {
                    val posted = lane(null)
                    assertEquals("recreate=$recreate", expected.map { it.text }, bodies(posted))
                    assertEquals(expected.map { it.id }, posted.extras.getLongArray("motd.notificationEventIds")?.toList())
                    assertLaneAnchor(posted, expected.last())
                }

                suspend fun insert(events: List<MessageEntity>): List<MessageEntity> = db.messageDao().insertAll(events).zip(events) { id, event -> event.copy(id = id) }

                val history = insert(List(22) { row("history $it", 1_000L + it) })
                val (firstId, earlierOrder, latest) =
                    insert(
                        listOf(
                            row("first ID at order 20", 2_000, 20),
                            row("later ID at order 10", 2_000, 10),
                            row("second ID at order 20", 2_000, 20),
                        ),
                    )
                recreateNotifier()
                post(latest)
                assertCard(history + listOf(earlierOrder, firstId, latest))

                val middleOrder = insert(listOf(row("new ID at order 15", 2_000, 15))).single()
                if (recreate) recreateNotifier()
                post(middleOrder)
                val retained = history.drop(1) + listOf(earlierOrder, middleOrder, firstId, latest)
                assertCard(retained)

                val older = insert(listOf(row("too old for the card", 500))).single()
                if (recreate) recreateNotifier()
                post(older)
                assertCard(retained)
            }
        }

    @Test
    fun firstPresentation_ofMention_alertsThroughMentionsChannel() =
        runTest {
            val channelId = channel(name = "#internal-alias", displayName = "#room")

            notifications.onIncoming(
                networkId = networkId,
                bufferId = channelId,
                type = BufferType.CHANNEL,
                hasMention = true,
                message = chat("alert-peer", "me: ping").copy(target = "#room"),
            )

            val posted = postedNotifications().single().notification
            assertEquals(MotdNotifications.CHANNEL_MENTIONS, posted.channelId)
            assertEquals(
                "#room",
                NotificationCompat.MessagingStyle
                    .extractMessagingStyleFromNotification(posted)
                    ?.conversationTitle
                    .toString(),
            )
            assertMessageActions(posted, channelId, "channel_mentions", automotiveMessaging = true)
            assertAlerting(posted)
        }

    /**
     * A recovery repost re-presents canonical state whose claim/present/complete cycle was
     * interrupted after an unknown amount of presentation work: the user may already have been
     * alerted, so the repost must stay silent.
     */
    @Test
    fun recoveryRepost_staysSilent() =
        runTest {
            val processor = EventProcessor(db, TypingTrackerImpl(), interruptedNotifier)
            processor.onRegistered(networkId, "me", emptyMap())
            processor.process(networkId, chat("alert-peer", "recover me", msgid = "recover-alert"))
            assertEquals(0, postedNotifications().size)
            val row = requireNotNull(db.messageDao().byMsgid(dmBufferId, "recover-alert"))
            assertEquals(false, row.notificationHandled)

            notifications.recoverCanonicalNotifications()

            val posted = postedNotifications().single().notification
            assertSilent(posted)
            assertEquals(true, db.messageDao().byId(row.id)?.notificationHandled)
        }

    @Test
    fun startupRecoveryRacingLiveMessage_keepsBothBodiesAndCanonicalAnchors() =
        runBlocking {
            resetImmediateFixture()
            val live = EventProcessor(db, TypingTrackerImpl(), notifications)
            live.onRegistered(networkId, "me", emptyMap())
            live.process(networkId, chat("alert-peer", "race A", "race-a", 1_000))
            val a = requireNotNull(db.messageDao().byMsgid(dmBufferId, "race-a"))
            val interrupted = EventProcessor(db, TypingTrackerImpl(), interruptedNotifier)
            interrupted.onRegistered(networkId, "me", emptyMap())
            interrupted.process(networkId, chat("alert-peer", "race B", "race-b", 2_000))
            assertFalse(requireNotNull(db.messageDao().byMsgid(dmBufferId, "race-b")).notificationHandled)

            val (paused, release) = pauseCanonicalRead(a.id)
            val recovery = async(Dispatchers.Default) { notifications.recoverCanonicalNotifications() }
            try {
                assertTrue("Recovery must suspend after taking its cached-A snapshot", paused.await(10, TimeUnit.SECONDS))
                // Direct Room executors and constant preference flows run live C before recovery
                // resumes. Recovery must retry against C's committed history, not overwrite it.
                val incoming =
                    async(start = CoroutineStart.UNDISPATCHED) {
                        live.process(networkId, chat("alert-peer", "race C", "race-c", 3_000))
                    }
                release.countDown()
                withTimeout(20_000) {
                    recovery.await()
                    incoming.await()
                }
                val b = requireNotNull(db.messageDao().byMsgid(dmBufferId, "race-b"))
                val c = requireNotNull(db.messageDao().byMsgid(dmBufferId, "race-c"))
                val posted = lane(null)
                assertEquals(listOf("race A", "race B", "race C"), bodies(posted))
                assertEquals(
                    listOf(a.id, b.id, c.id),
                    posted.extras.getLongArray("motd.notificationEventIds")?.toList(),
                )
                assertLaneAnchor(posted, c)
                assertTrue(b.notificationHandled)
                assertTrue(c.notificationHandled)
            } finally {
                beforeBoundDatabaseQuery = null
                release.countDown()
                recovery.cancel()
                recovery.join()
            }
        }

    @Test
    fun historicalReplyParentEnrichment_finishesInsideTransactionWhileRecoveryReadIsPaused() =
        runBlocking {
            val settingsScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                resetImmediateFixture()
                val channelId = channel()
                val settings = NotificationSettingsImpl(settingsScope, AppClock { 0L }, onExpired = {})
                settings.setServer(networkId, NotificationMode.ALL)
                val processor = EventProcessor(db, TypingTrackerImpl(), notifications, notificationSettings = settings)
                processor.onRegistered(networkId, "me", emptyMap())
                processor.process(networkId, chat("me", "my parent", "self-parent", 500).copy(target = "#chan", isSelf = true))
                processor.process(networkId, chat("alert-peer", "race A", "race-a", 1_000).copy(target = "#chan"))
                val toPromote = chat("alert-peer", "reply without literal nick", "promoted", 2_000).copy(target = "#chan")
                processor.process(networkId, toPromote)
                processor.process(networkId, chat("alert-peer", "me: later", "later", 3_000).copy(target = "#chan"))
                val a = requireNotNull(db.messageDao().byMsgid(channelId, "race-a"))
                val later = requireNotNull(db.messageDao().byMsgid(channelId, "later"))
                val interrupted = EventProcessor(db, TypingTrackerImpl(), interruptedNotifier, notificationSettings = settings)
                interrupted.onRegistered(networkId, "me", emptyMap())
                interrupted.process(networkId, chat("alert-peer", "race B", "race-b", 4_000).copy(target = "#chan"))
                val (paused, release) = pauseCanonicalRead(a.id)
                val historical =
                    async(Dispatchers.Default, start = CoroutineStart.LAZY) {
                        processor.process(
                            networkId,
                            IrcEvent.HistoryBatch("#chan", listOf(toPromote.copy(replyToMsgid = "self-parent"))),
                        )
                    }
                val recovery = async(Dispatchers.Default) { notifications.recoverCanonicalNotifications() }
                try {
                    assertTrue("Recovery must pause before its cached-A SQLite read", paused.await(10, TimeUnit.SECONDS))
                    // HistoryBatch owns Room's outer TRUNCATE transaction while the real Enriched
                    // refresh moves this body between lanes. Its progress must not depend on recovery.
                    withTimeout(5_000) {
                        historical.start()
                        historical.await()
                    }
                    assertEquals(1L, release.count)
                    assertEquals(listOf("race A"), bodies(lane(null)))
                    assertEquals(listOf(toPromote.text, "me: later"), bodies(lane("channel_mentions")))
                    assertLaneAnchor(lane(null), a)
                    assertLaneAnchor(lane("channel_mentions"), later)
                    processor.process(networkId, chat("alert-peer", "race C", "race-c", 5_000).copy(target = "#chan"))
                    val c = requireNotNull(db.messageDao().byMsgid(channelId, "race-c"))
                    val capturedRead = lane(null).actions.single { it.title.toString() == "Mark read" }.actionIntent
                    release.countDown()
                    withTimeout(10_000) { recovery.await() }
                    val b = requireNotNull(db.messageDao().byMsgid(channelId, "race-b"))
                    val promoted = requireNotNull(db.messageDao().byMsgid(channelId, "promoted"))
                    assertEquals(listOf("race A", "race B", "race C"), bodies(lane(null)))
                    assertEquals(listOf(a.id, b.id, c.id), lane(null).extras.getLongArray("motd.notificationEventIds")?.toList())
                    assertEquals(listOf(toPromote.text, "me: later"), bodies(lane("channel_mentions")))
                    assertEquals(listOf(promoted.id, later.id), lane("channel_mentions").extras.getLongArray("motd.notificationEventIds")?.toList())
                    assertLaneAnchor(lane(null), c)
                    assertLaneAnchor(lane("channel_mentions"), later)
                    val read = shadowOf(capturedRead).savedIntent
                    assertEquals(c.serverTime, read.getLongExtra(NotificationActionService.EXTRA_UP_TO_TIME, -1))
                    assertEquals(c.id, read.getLongExtra(NotificationActionService.EXTRA_UP_TO_EVENT_ID, -1))
                    assertTrue(b.notificationHandled)
                    assertTrue(promoted.hasMention)
                } finally {
                    beforeBoundDatabaseQuery = null
                    historical.cancel()
                    release.countDown()
                    historical.join()
                    recovery.cancel()
                    recovery.join()
                }
            } finally {
                settingsScope.cancel()
            }
        }

    /**
     * A transient msgid-less push alerts once; when reconnect supplies the durable canonical row
     * for the same body, the identity-upgrade re-post must not alert a second time.
     */
    @Test
    fun identityUpgradeRepost_ofAlreadyNotifiedBody_staysSilent() =
        runTest {
            val message = chat("alert-peer", "promoted later", serverTime = 2_000)
            notifications.onIncoming(
                networkId = networkId,
                bufferId = dmBufferId,
                type = BufferType.QUERY,
                hasMention = false,
                message = message,
            )
            assertAlerting(postedNotifications().single().notification)

            val eventId =
                db
                    .messageDao()
                    .insertAll(
                        listOf(
                            MessageEntity(
                                bufferId = dmBufferId,
                                msgid = "durable-promotion",
                                serverTime = message.ctx.serverTime,
                                sender = "alert-peer",
                                kind = MessageKind.PRIVMSG,
                                text = message.text,
                                dedupKey = "durable-promotion",
                            ),
                        ),
                    ).single()
            notifications.onCanonicalIncoming(
                networkId = networkId,
                bufferId = dmBufferId,
                type = BufferType.QUERY,
                hasMention = false,
                eventId = eventId,
                message = message.copy(ctx = message.ctx.copy(msgid = "durable-promotion")),
                refreshOnly = false,
            )

            val reposted = postedNotifications().single().notification
            assertSilent(reposted)
            val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(reposted)
            assertEquals(listOf("promoted later"), style?.messages?.map { it.text.toString() })
        }

    @Test
    fun allChannel_arrivalsOnlyUpdateTheirDisjointLane() =
        runTest {
            val channelId = channel()
            val settings = allSettings()
            val processor = EventProcessor(db, TypingTrackerImpl(), notifications, notificationSettings = settings)
            processor.onRegistered(networkId, "me", emptyMap())
            processor.process(networkId, chat("alert-peer", "before", "before", 1_000).copy(target = "#chan"))
            assertAlerting(lane(null))
            processor.process(networkId, chat("alert-peer", "me: ping", "mention", 2_000).copy(target = "#chan"))
            val firstMention = lane("channel_mentions")
            assertSilent(firstMention)
            assertEquals(listOf("before"), bodies(lane(null)))
            processor.process(networkId, chat("alert-peer", "after", "after", 3_000).copy(target = "#chan"))
            assertSame(firstMention, lane("channel_mentions"))
            assertSilent(lane(null))
            assertEquals(listOf("before", "after"), bodies(lane(null)))
            val ordinary = lane(null)
            processor.process(networkId, chat("alert-peer", "me: again", "again", 4_000).copy(target = "#chan"))
            assertSame(ordinary, lane(null))
            assertEquals(listOf("me: ping", "me: again"), bodies(lane("channel_mentions")))
            assertSilent(lane("channel_mentions"))
            assertEquals(
                setOf(null to MotdNotifications.messageNotificationId(channelId), "channel_mentions" to MotdNotifications.messageNotificationId(channelId)),
                postedNotifications().map { it.tag to it.id }.toSet(),
            )
            assertMessageActions(lane(null), channelId, null, automotiveMessaging = false)
            assertMessageActions(lane("channel_mentions"), channelId, "channel_mentions", automotiveMessaging = true)
            assertLaneAnchor(lane(null), requireNotNull(db.messageDao().byMsgid(channelId, "after")))
            assertLaneAnchor(lane("channel_mentions"), requireNotNull(db.messageDao().byMsgid(channelId, "again")))
        }

    @Test
    fun recreatedMentionLane_restoresEarlierMentionBeyondOrdinaryHistoryLimit() =
        runTest {
            val channelId = channel()
            val settings = allSettings()
            val processor = EventProcessor(db, TypingTrackerImpl(), notifications, notificationSettings = settings)
            processor.onRegistered(networkId, "me", emptyMap())
            processor.process(networkId, chat("alert-peer", "me: early", "early", 1_000).copy(target = "#chan"))
            repeat(30) { index ->
                processor.process(networkId, chat("alert-peer", "ordinary $index", "ordinary-$index", 2_000L + index).copy(target = "#chan"))
            }
            notifications = MotdNotifications(context, db, ForegroundBufferTrackerImpl(), repo, unusedConnections)
            val recreated = EventProcessor(db, TypingTrackerImpl(), notifications, notificationSettings = settings)
            recreated.onRegistered(networkId, "me", emptyMap())
            recreated.process(networkId, chat("alert-peer", "me: newest", "newest", 4_000).copy(target = "#chan"))
            assertEquals(listOf("me: early", "me: newest"), bodies(lane("channel_mentions")))
            assertEquals((5..29).map { "ordinary $it" }, bodies(lane(null)))
            assertEquals(
                channelId,
                shadowOf(lane("channel_mentions").contentIntent).savedIntent.getLongExtra(MotdNotifications.EXTRA_BUFFER_ID, -1),
            )
        }

    @Test
    fun unhandledHistoricalContext_firstAdmittedMentionMovesOutOfOrdinaryLane() = runTest { assertHistoricalContextPromotion(recreate = false) }

    @Test
    fun unhandledHistoricalContext_afterNotifierRecreationFirstAdmittedMentionMovesOutOfOrdinaryLane() = runTest { assertHistoricalContextPromotion(recreate = true) }

    private suspend fun TestScope.assertHistoricalContextPromotion(recreate: Boolean) {
        val channelId = channel()
        val settings = allSettings()
        var processor = EventProcessor(db, TypingTrackerImpl(), notifications, notificationSettings = settings)
        processor.onRegistered(networkId, "me", emptyMap())
        processor.process(networkId, chat("me", "parent", "self-parent", 500).copy(target = "#chan", isSelf = true))
        val historical = chat("alert-peer", "historical reply", "historical", 1_000).copy(target = "#chan")
        processor.process(networkId, IrcEvent.HistoryBatch("#chan", listOf(historical)))
        val unresolved = requireNotNull(db.messageDao().byMsgid(channelId, "historical"))
        assertEquals(false, unresolved.notificationHandled)
        assertEquals(false, unresolved.notificationEligibilityResolved)
        processor.process(networkId, chat("alert-peer", "later ordinary", "later", 2_000).copy(target = "#chan"))
        assertEquals(listOf(historical.text, "later ordinary"), bodies(lane(null)))
        assertEquals(false, db.messageDao().byMsgid(channelId, "historical")?.notificationHandled)
        if (recreate) {
            notifications = MotdNotifications(context, db, ForegroundBufferTrackerImpl(), repo, unusedConnections)
            processor = EventProcessor(db, TypingTrackerImpl(), notifications, notificationSettings = settings)
            processor.onRegistered(networkId, "me", emptyMap())
        }

        processor.process(networkId, historical.copy(replyToMsgid = "self-parent"))

        val promoted = requireNotNull(db.messageDao().byMsgid(channelId, "historical"))
        val later = requireNotNull(db.messageDao().byMsgid(channelId, "later"))
        assertEquals(listOf("later ordinary"), bodies(lane(null)))
        assertEquals(listOf(historical.text), bodies(lane("channel_mentions")))
        assertSilent(lane(null))
        assertSilent(lane("channel_mentions"))
        assertLaneAnchor(lane(null), later)
        assertLaneAnchor(lane("channel_mentions"), promoted)
        assertEquals(true, promoted.hasMention)
        assertEquals(true, promoted.notificationHandled)
        assertEquals(true, promoted.notificationEligible)
        assertEquals(true, promoted.notificationEligibilityResolved)
        assertEquals(false, promoted.notificationClaimed)
        val ordinary = lane(null)
        val mentions = lane("channel_mentions")
        processor.process(networkId, historical.copy(replyToMsgid = "self-parent"))
        assertSame(ordinary, lane(null))
        assertSame(mentions, lane("channel_mentions"))
    }

    @Test
    fun liveReplyParentEnrichment_movesLatestOrdinaryBodySilentlyAndRegeneratesAnchors() = runTest { assertReplyParentPromotion(recreate = false) }

    @Test
    fun historicalReplyParentEnrichment_afterNotifierRecreation_movesBodySilentlyAndRegeneratesAnchors() = runTest { assertReplyParentPromotion(recreate = true) }

    private suspend fun TestScope.assertReplyParentPromotion(recreate: Boolean) {
        val channelId = channel()
        val settings = allSettings()
        var processor = EventProcessor(db, TypingTrackerImpl(), notifications, notificationSettings = settings)
        processor.onRegistered(networkId, "me", emptyMap())
        processor.process(networkId, chat("me", "my parent", "self-parent", 500).copy(target = "#chan", isSelf = true))
        processor.process(networkId, chat("alert-peer", "older ordinary", "older", 1_000).copy(target = "#chan"))
        val toPromote = chat("alert-peer", "reply without literal nick", "promoted", 2_000).copy(target = "#chan")
        processor.process(networkId, toPromote)
        processor.process(networkId, chat("alert-peer", "me: later", serverTime = 3_000).copy(target = "#chan"))
        val older = requireNotNull(db.messageDao().byMsgid(channelId, "older"))
        val later = db.messageDao().historyRowsForMerge(channelId).single { it.text == "me: later" }
        val capturedMentionRead = lane("channel_mentions").actions.single { it.title.toString() == "Mark read" }.actionIntent
        if (recreate) {
            notifications = MotdNotifications(context, db, ForegroundBufferTrackerImpl(), repo, unusedConnections)
            processor = EventProcessor(db, TypingTrackerImpl(), notifications, notificationSettings = settings)
            processor.onRegistered(networkId, "me", emptyMap())
        }
        val enriched = toPromote.copy(replyToMsgid = "self-parent")
        processor.process(networkId, if (recreate) IrcEvent.HistoryBatch("#chan", listOf(enriched)) else enriched)

        assertEquals(listOf("older ordinary"), bodies(lane(null)))
        assertEquals(listOf(toPromote.text, "me: later"), bodies(lane("channel_mentions")))
        postedNotifications().forEach { assertSilent(it.notification) }
        assertLaneAnchor(lane(null), older)
        assertLaneAnchor(lane("channel_mentions"), later)
        val savedRead = shadowOf(capturedMentionRead).savedIntent
        assertEquals(later.serverTime, savedRead.getLongExtra(NotificationActionService.EXTRA_UP_TO_TIME, -1))
        assertEquals(later.id, savedRead.getLongExtra(NotificationActionService.EXTRA_UP_TO_EVENT_ID, -1))
        assertMessageActions(lane("channel_mentions"), channelId, "channel_mentions", automotiveMessaging = true)
        assertEquals(listOf(older.id), lane(null).extras.getLongArray("motd.notificationEventIds")?.toList())
        val promoted = requireNotNull(db.messageDao().byMsgid(channelId, "promoted"))
        assertEquals(true, promoted.hasMention)
        assertEquals(true, promoted.notificationHandled)
        assertEquals(true, promoted.notificationEligible)
        assertEquals(false, promoted.notificationClaimed)
        assertEquals(1, (bodies(lane(null)) + bodies(lane("channel_mentions"))).count { it == toPromote.text })
        val ordinary = lane(null)
        val mentions = lane("channel_mentions")
        processor.process(networkId, IrcEvent.HistoryBatch("#chan", listOf(enriched.copy(ctx = enriched.ctx.copy(account = "enriched-account")))))
        assertSame(ordinary, lane(null))
        assertSame(mentions, lane("channel_mentions"))
    }

    @Test
    fun dismissedOrdinaryRow_enrichmentDoesNotResurrectFromMemoryOrDatabase() =
        runTest {
            val channelId = channel()
            val settings = allSettings()
            var processor = EventProcessor(db, TypingTrackerImpl(), notifications, notificationSettings = settings)
            processor.onRegistered(networkId, "me", emptyMap())
            processor.process(networkId, chat("me", "parent", "self-parent", 500).copy(target = "#chan", isSelf = true))
            val incoming = chat("alert-peer", "dismissed reply", "dismissed", 1_000).copy(target = "#chan")
            processor.process(networkId, incoming)
            context.getSystemService(android.app.NotificationManager::class.java).cancel(MotdNotifications.messageNotificationId(channelId))
            processor.process(networkId, incoming.copy(replyToMsgid = "self-parent"))
            assertEquals(0, postedNotifications().size)
            notifications = MotdNotifications(context, db, ForegroundBufferTrackerImpl(), repo, unusedConnections)
            processor = EventProcessor(db, TypingTrackerImpl(), notifications, notificationSettings = settings)
            processor.onRegistered(networkId, "me", emptyMap())
            processor.process(networkId, IrcEvent.HistoryBatch("#chan", listOf(incoming.copy(replyToMsgid = "self-parent", ctx = incoming.ctx.copy(account = "extra")))))
            assertEquals(0, postedNotifications().size)
        }

    @Test
    @Config(sdk = [30])
    fun promotionOfOnlyOrdinaryBody_cancelsOrdinaryRowWithoutDuplicatingMention() = runTest { assertOrdinaryPromotion(bubbled = false) }

    @Test
    @Config(sdk = [30])
    fun promotionOfOnlyOrdinaryBody_keepsAnActiveBubbleOnTheOrdinaryLane() = runTest { assertOrdinaryPromotion(bubbled = true) }

    private suspend fun TestScope.assertOrdinaryPromotion(bubbled: Boolean) {
        val channelId = channel()
        val settings = allSettings()
        val values = MutableStateFlow(repo.settings.first())
        notifications = MotdNotifications(context, db, ForegroundBufferTrackerImpl(), withSettings(values), unusedConnections)
        val processor = EventProcessor(db, TypingTrackerImpl(), notifications, notificationSettings = settings)
        processor.onRegistered(networkId, "me", emptyMap())
        processor.process(networkId, chat("me", "parent", "self-parent", 500).copy(target = "#chan", isSelf = true))
        val incoming = chat("alert-peer", "only ordinary", "only", 1_000).copy(target = "#chan")
        processor.process(networkId, incoming)
        val ordinary = lane(null)
        if (bubbled) ordinary.flags = ordinary.flags or Notification.FLAG_BUBBLE
        // Active-card refresh and read cleanup must not consult the new-arrival away gate.
        values.value = values.value.copy(suppressAlertsWhileAway = true)
        processor.process(networkId, incoming.copy(replyToMsgid = "self-parent"))
        val mention = lane("channel_mentions")
        if (bubbled) {
            val kept = lane(null)
            assertEquals(ordinary.channelId, kept.channelId)
            assertBubble(kept, channelId, suppressed = true)
            assertSilent(kept)
            assertTrue(bodies(kept).isEmpty())
            assertNull(kept.extras.getLongArray("motd.notificationEventIds"))
            assertNull(mention.bubbleMetadata)
        } else {
            assertEquals(listOf("channel_mentions"), postedNotifications().map { it.tag })
            assertBubble(mention, channelId)
        }
        assertEquals(listOf(incoming.text), bodies(mention))
        assertSilent(mention)
        val promoted = requireNotNull(db.messageDao().byMsgid(channelId, "only"))
        assertLaneAnchor(mention, promoted)
        notifications.onRead(channelId, TimelineAnchor(promoted.serverTime, promoted.id, promoted.timelineOrder))
        assertEquals(if (bubbled) listOf(null) else emptyList(), postedNotifications().map { it.tag })
    }

    @Test
    fun promotionWithUnresolvableRemainingAnchor_rebuildsBothLanesSilently() = runTest { assertUnresolvableRemainingAnchor(recreate = false) }

    @Test
    fun recreatedPromotionWithUnresolvableRemainingAnchor_rebuildsBothLanesSilently() = runTest { assertUnresolvableRemainingAnchor(recreate = true) }

    private suspend fun TestScope.assertUnresolvableRemainingAnchor(recreate: Boolean) {
        val channelId = channel()
        val settings = allSettings()
        val failures = mutableListOf<String>()
        val diagnostics =
            object : DiagnosticLogger by DiagnosticLogger.Noop {
                override fun record(
                    component: String,
                    event: String,
                    fields: () -> Map<String, Any?>,
                ) {
                    if (component == "notifications") failures += event
                }
            }
        var processor = EventProcessor(db, TypingTrackerImpl(), notifications, notificationSettings = settings, diagnostics = diagnostics)
        processor.onRegistered(networkId, "me", emptyMap())
        processor.process(networkId, chat("me", "parent", "self-parent", 500).copy(target = "#chan", isSelf = true))
        processor.process(networkId, chat("alert-peer", "remaining ordinary", "remaining", 1_000).copy(target = "#chan"))
        val incoming = chat("alert-peer", "promote", "promote", 2_000).copy(target = "#chan")
        processor.process(networkId, incoming)
        processor.process(networkId, chat("alert-peer", "me: existing", "existing", 3_000).copy(target = "#chan"))
        val existing = requireNotNull(db.messageDao().byMsgid(channelId, "existing"))
        db.messageDao().deleteById(requireNotNull(db.messageDao().byMsgid(channelId, "remaining")).id)
        if (recreate) {
            notifications = MotdNotifications(context, db, ForegroundBufferTrackerImpl(), repo, unusedConnections)
            processor = EventProcessor(db, TypingTrackerImpl(), notifications, notificationSettings = settings, diagnostics = diagnostics)
            processor.onRegistered(networkId, "me", emptyMap())
        }

        processor.process(networkId, incoming.copy(replyToMsgid = "self-parent"))

        assertEquals(listOf("channel_mentions"), postedNotifications().map { it.tag })
        assertEquals(listOf("promote", "me: existing"), bodies(lane("channel_mentions")))
        assertLaneAnchor(lane("channel_mentions"), existing)
        assertSilent(lane("channel_mentions"))
        assertFalse("refresh_failed" in failures)
    }

    @Test
    fun promotionWithFailedMentionRestoration_preservesPostedRowsAndActionAnchors() = runTest { assertPromotionStagingFailure(cancelled = false) }

    @Test
    fun promotionCancelledWhileResolvingMentionAnchor_preservesPostedRowsAndActionAnchors() = runTest { assertPromotionStagingFailure(cancelled = true) }

    private suspend fun TestScope.assertPromotionStagingFailure(cancelled: Boolean) {
        val channelId = channel()
        val settings = allSettings()
        val failures = mutableListOf<String>()
        val diagnostics =
            object : DiagnosticLogger by DiagnosticLogger.Noop {
                override fun record(
                    component: String,
                    event: String,
                    fields: () -> Map<String, Any?>,
                ) {
                    if (component == "notifications") failures += event
                }
            }
        var processor = EventProcessor(db, TypingTrackerImpl(), notifications, notificationSettings = settings, diagnostics = diagnostics)
        processor.onRegistered(networkId, "me", emptyMap())
        processor.process(networkId, chat("me", "parent", "self-parent", 500).copy(target = "#chan", isSelf = true))
        processor.process(networkId, chat("alert-peer", "remaining ordinary", "remaining", 1_000).copy(target = "#chan"))
        val incoming = chat("alert-peer", "promote", "promote", 2_000).copy(target = "#chan")
        processor.process(networkId, incoming)
        processor.process(networkId, chat("alert-peer", "me: existing", "existing", 3_000).copy(target = "#chan"))
        val ordinary = lane(null)
        val mentions = lane("channel_mentions")
        val promoted = requireNotNull(db.messageDao().byMsgid(channelId, "promote"))
        val existing = requireNotNull(db.messageDao().byMsgid(channelId, "existing"))
        notifications = MotdNotifications(context, db, ForegroundBufferTrackerImpl(), repo, unusedConnections)
        processor = EventProcessor(db, TypingTrackerImpl(), notifications, notificationSettings = settings, diagnostics = diagnostics)
        processor.onRegistered(networkId, "me", emptyMap())
        var restoringMentions = false
        var injected = false
        val processing =
            async(start = CoroutineStart.LAZY) {
                processor.process(networkId, IrcEvent.HistoryBatch("#chan", listOf(incoming.copy(replyToMsgid = "self-parent"))))
            }
        beforeQuery = { sql, args ->
            if (sql.contains("(directMention = 1 OR keywordMatch IS 'ALERT') = ?") && (args[args.lastIndex - 1] as? Number)?.toInt() == 1) {
                restoringMentions = true
                if (!cancelled) {
                    // QueryCallback observes in a separate coroutine; fail the actual Room read.
                    beforeDatabaseQuery = {
                        beforeDatabaseQuery = null
                        injected = true
                        error("simulated mention restoration failure")
                    }
                }
            }
            if (cancelled && restoringMentions && sql.contains("SELECT * FROM messages WHERE id = COALESCE")) {
                injected = true
                processing.cancel(CancellationException("cancelled during mention anchor lookup"))
            }
        }
        var cancellationPropagated = false
        try {
            processing.start()
            processing.await()
        } catch (error: CancellationException) {
            cancellationPropagated = true
        } finally {
            processing.join()
            beforeQuery = null
            beforeDatabaseQuery = null
        }

        assertTrue("Fault must occur after the ordinary rebuild", injected)
        assertEquals(cancelled, cancellationPropagated)
        assertSame(ordinary, lane(null))
        assertSame(mentions, lane("channel_mentions"))
        assertEquals(listOf("remaining ordinary", "promote"), bodies(ordinary))
        assertEquals(listOf("me: existing"), bodies(mentions))
        assertLaneAnchor(ordinary, promoted)
        assertLaneAnchor(mentions, existing)
        if (!cancelled) assertTrue("refresh_failed" in failures)
        val enriched = requireNotNull(db.messageDao().byMsgid(channelId, "promote"))
        assertEquals(true, enriched.notificationHandled)
        assertEquals(false, enriched.notificationClaimed)
    }

    @Test
    fun promotionWithFallbackBody_rebuildsUnknownIdentityWithoutAligningShorterEventExtras() =
        runTest {
            val channelId = channel()
            val settings = allSettings()
            val processor = EventProcessor(db, TypingTrackerImpl(), notifications, notificationSettings = settings)
            processor.onRegistered(networkId, "me", emptyMap())
            processor.process(networkId, chat("me", "parent", "self-parent", 500).copy(target = "#chan", isSelf = true))
            processor.process(networkId, chat("alert-peer", "canonical ordinary", serverTime = 1_000).copy(target = "#chan"))
            val incoming = chat("alert-peer", "promote", "promote", 2_000).copy(target = "#chan")
            processor.process(networkId, incoming)
            notifications.onIncoming(networkId, channelId, BufferType.CHANNEL, false, chat("alert-peer", "fallback ordinary", serverTime = 1_500).copy(target = "#chan"))
            assertEquals(listOf("canonical ordinary", "fallback ordinary", "promote"), bodies(lane(null)))
            assertEquals(2, lane(null).extras.getLongArray("motd.notificationEventIds")?.size)

            processor.process(networkId, incoming.copy(replyToMsgid = "self-parent"))

            assertEquals(listOf("canonical ordinary"), bodies(lane(null)))
            assertEquals(listOf("promote"), bodies(lane("channel_mentions")))
            val older = db.messageDao().historyRowsForMerge(channelId).single { it.text == "canonical ordinary" }
            assertLaneAnchor(lane(null), older)
            assertEquals(listOf(older.id), lane(null).extras.getLongArray("motd.notificationEventIds")?.toList())
            postedNotifications().forEach { assertSilent(it.notification) }
        }

    @Test
    fun refreshOnly_preservesForegroundReadMuteFoolAndRoomSuppression() =
        runTest {
            for (suppression in listOf("foreground", "read", "mute", "fool", "dismissed", "closing", "missing")) {
                context.getSystemService(android.app.NotificationManager::class.java).cancelAll()
                val channelId = channel("#$suppression")
                val settings = allSettings()
                val tracker = ForegroundBufferTrackerImpl()
                notifications = MotdNotifications(context, db, tracker, repo, unusedConnections)
                val processor = EventProcessor(db, TypingTrackerImpl(), notifications, notificationSettings = settings)
                processor.onRegistered(networkId, "me", emptyMap())
                val incoming = chat("suppressed-peer", "ordinary $suppression", suppression, 1_000).copy(target = "#$suppression")
                processor.process(networkId, incoming)
                val ordinary = lane(null)
                val event = requireNotNull(db.messageDao().byMsgid(channelId, suppression))
                db.messageDao().update(event.copy(hasMention = true, directMention = true))
                val buffer = requireNotNull(db.bufferDao().observeById(channelId))
                when (suppression) {
                    "foreground" -> tracker.set(tracker, channelId)
                    "read" -> db.bufferDao().update(buffer.copy(localReadAnchorTime = event.serverTime, localReadAnchorEventId = event.id))
                    "mute" -> db.bufferDao().update(buffer.copy(muted = true))
                    "fool" -> repo.setFool("suppressed-peer", true)
                    "dismissed" -> db.bufferDao().update(buffer.copy(dismissed = true))
                    "closing" -> db.bufferDao().update(buffer.copy(pendingCloseAt = 1_001))
                    "missing" -> db.bufferDao().deleteBuffer(channelId)
                }

                notifications.onCanonicalIncoming(
                    networkId,
                    channelId,
                    BufferType.CHANNEL,
                    true,
                    event.id,
                    incoming,
                    watched = false,
                    refreshOnly = true,
                )

                assertEquals(listOf(null), postedNotifications().map { it.tag })
                assertSame(ordinary, lane(null))
                assertEquals(listOf(incoming.text), bodies(lane(null)))
                repo.setFool("suppressed-peer", false)
            }
        }

    @Test
    fun watchedReplyEnrichment_afterWatchEndsStillUsesFrozenMuteBypass() =
        runTest {
            val channelId = mutedChannel()
            val watch = NotificationSettingsImpl(backgroundScope, AppClock { 0L }, onExpired = {})
            watch.startWatch(channelId, null)
            val processor = EventProcessor(db, TypingTrackerImpl(), notifications, notificationSettings = watch)
            processor.onRegistered(networkId, "me", emptyMap())
            processor.process(networkId, chat("me", "parent", "self-parent", 500).copy(target = "#chan", isSelf = true))
            val incoming = chat("alert-peer", "watched reply", "watched", 1_000).copy(target = "#chan")
            processor.process(networkId, incoming)
            watch.stopWatch(channelId)

            processor.process(networkId, IrcEvent.HistoryBatch("#chan", listOf(incoming.copy(replyToMsgid = "self-parent"))))

            assertEquals(listOf("channel_mentions"), postedNotifications().map { it.tag })
            assertEquals(listOf(incoming.text), bodies(lane("channel_mentions")))
            assertSilent(lane("channel_mentions"))
            assertEquals(true, db.messageDao().byMsgid(channelId, "watched")?.notificationWatched)
        }

    @Test
    fun recreatedPromotion_rebuildsRemainingOrdinaryHistoryAboveReadFloorAndExcludesFools() = runTest { assertPromotionFiltersCurrentPermissions(recreate = true) }

    @Test
    fun cachedPromotion_filtersRemainingOrdinaryHistoryAboveReadFloorEvenWhenFoolMentionsEnabled() = runTest { assertPromotionFiltersCurrentPermissions(recreate = false) }

    private suspend fun TestScope.assertPromotionFiltersCurrentPermissions(recreate: Boolean) {
        val channelId = channel()
        val settings = allSettings()
        var processor = EventProcessor(db, TypingTrackerImpl(), notifications, notificationSettings = settings)
        processor.onRegistered(networkId, "me", emptyMap())
        processor.process(networkId, chat("me", "parent", "self-parent", 500).copy(target = "#chan", isSelf = true))
        processor.process(networkId, chat("alert-peer", "read ordinary", "read", 1_000).copy(target = "#chan"))
        processor.process(networkId, chat("earlier-fool", "hidden ordinary", "hidden", 1_500).copy(target = "#chan"))
        processor.process(networkId, chat("alert-peer", "remaining ordinary", "remaining", 2_000).copy(target = "#chan"))
        val incoming = chat("alert-peer", "promote", "promote", 3_000).copy(target = "#chan")
        processor.process(networkId, incoming)
        val read = requireNotNull(db.messageDao().byMsgid(channelId, "read"))
        val remaining = requireNotNull(db.messageDao().byMsgid(channelId, "remaining"))
        val buffer = requireNotNull(db.bufferDao().observeById(channelId))
        db.bufferDao().update(buffer.copy(localReadAnchorTime = read.serverTime, localReadAnchorEventId = read.id))
        repo.setFool("earlier-fool", true)
        repo.setFoolPreferences("earlier-fool", FoolPreferences(notifyMentions = true))
        if (recreate) {
            notifications = MotdNotifications(context, db, ForegroundBufferTrackerImpl(), repo, unusedConnections)
            processor = EventProcessor(db, TypingTrackerImpl(), notifications, notificationSettings = settings)
            processor.onRegistered(networkId, "me", emptyMap())
        }

        processor.process(networkId, IrcEvent.HistoryBatch("#chan", listOf(incoming.copy(replyToMsgid = "self-parent"))))

        assertEquals(listOf("remaining ordinary"), bodies(lane(null)))
        assertEquals(listOf("promote"), bodies(lane("channel_mentions")))
        assertLaneAnchor(lane(null), remaining)
        assertEquals(listOf(remaining.id), lane(null).extras.getLongArray("motd.notificationEventIds")?.toList())
        postedNotifications().forEach { assertSilent(it.notification) }
        repo.setFool("earlier-fool", false)
    }

    @Test
    fun cachedMentionUpdate_removesDisabledFoolOnlyOnNextUpdate_andKeepsDuplicateSilent() = runTest { assertCurrentFoolBodies(recreate = false) }

    @Test
    fun recreatedMentionLane_restoresAllowedFoolThenRemovesDisabledFoolOnNextRebuild() = runTest { assertCurrentFoolBodies(recreate = true) }

    private suspend fun TestScope.assertCurrentFoolBodies(recreate: Boolean) {
        val channelId = channel()
        val settings = allSettings()
        repo.setFool("alert-fool", true)
        repo.setFoolPreferences("alert-fool", FoolPreferences(notifyMentions = true))
        var processor = EventProcessor(db, TypingTrackerImpl(), notifications, notificationSettings = settings)
        processor.onRegistered(networkId, "me", emptyMap())
        val first = chat("alert-fool", "me: opted-in fool", "fool-first", 1_000).copy(target = "#chan")
        processor.processPush(networkId, first)
        val firstPosted = lane("channel_mentions")
        assertAlerting(firstPosted)
        processor.process(networkId, first)
        assertSame(firstPosted, lane("channel_mentions"))
        if (recreate) {
            notifications = MotdNotifications(context, db, ForegroundBufferTrackerImpl(), repo, unusedConnections)
            processor = EventProcessor(db, TypingTrackerImpl(), notifications, notificationSettings = settings)
            processor.onRegistered(networkId, "me", emptyMap())
        }
        processor.process(networkId, chat("alert-peer", "me: normal", "normal", 2_000).copy(target = "#chan"))
        assertEquals(listOf(first.text, "me: normal"), bodies(lane("channel_mentions")))
        val beforeEdit = lane("channel_mentions")
        repo.setFoolPreferences("alert-fool", FoolPreferences())
        assertSame(beforeEdit, lane("channel_mentions"))
        if (recreate) {
            notifications = MotdNotifications(context, db, ForegroundBufferTrackerImpl(), repo, unusedConnections)
            processor = EventProcessor(db, TypingTrackerImpl(), notifications, notificationSettings = settings)
            processor.onRegistered(networkId, "me", emptyMap())
        }
        processor.process(networkId, chat("alert-peer", "me: latest", "latest", 3_000).copy(target = "#chan"))
        val updated = lane("channel_mentions")
        assertEquals(listOf("me: normal", "me: latest"), bodies(updated))
        val latest = requireNotNull(db.messageDao().byMsgid(channelId, "latest"))
        assertLaneAnchor(updated, latest)
        assertSilent(updated)
        assertEquals(
            listOf(requireNotNull(db.messageDao().byMsgid(channelId, "normal")).id, latest.id),
            updated.extras.getLongArray("motd.notificationEventIds")?.toList(),
        )
    }

    @Test
    fun cachedDmUpdate_rechecksCanonicalAccountEnrichmentAndDirectMessagePermission() = runTest { assertCurrentDmPermissions(recreate = false) }

    @Test
    fun recreatedDmLane_restoresAllowedFoolAndRechecksMentionedDmCategoryAfterDisabling() = runTest { assertCurrentDmPermissions(recreate = true) }

    private suspend fun TestScope.assertCurrentDmPermissions(recreate: Boolean) {
        repo.setFool("stable-account", true)
        repo.setFoolPreferences("stable-account", FoolPreferences(notifyDirectMessages = true))
        var processor = EventProcessor(db, TypingTrackerImpl(), notifications)
        processor.onRegistered(networkId, "me", emptyMap())
        val first = chat("alert-peer", "old identity", "identity-first").copy(ctx = chat("alert-peer", "", "identity-first").ctx.copy(account = "stable-account"))
        processor.process(networkId, first)
        if (recreate) {
            notifications = MotdNotifications(context, db, ForegroundBufferTrackerImpl(), repo, unusedConnections)
            processor = EventProcessor(db, TypingTrackerImpl(), notifications)
            processor.onRegistered(networkId, "me", emptyMap())
        }
        processor.process(networkId, chat("alert-peer", "me: retained DM", "identity-second", 2_000))
        assertEquals(listOf(first.text, "me: retained DM"), bodies(lane(null)))
        val second = requireNotNull(db.messageDao().byMsgid(dmBufferId, "identity-second"))
        db.messageDao().update(second.copy(senderAccount = "stable-account"))
        val beforeEdit = lane(null)
        repo.setFoolPreferences("stable-account", FoolPreferences(notifyMentions = true))
        assertSame(beforeEdit, lane(null))
        if (recreate) {
            notifications = MotdNotifications(context, db, ForegroundBufferTrackerImpl(), repo, unusedConnections)
            processor = EventProcessor(db, TypingTrackerImpl(), notifications)
            processor.onRegistered(networkId, "me", emptyMap())
        }

        processor.process(networkId, chat("alert-peer", "new normal DM", "identity-third", 3_000))

        assertEquals(listOf("new normal DM"), bodies(lane(null)))
        assertLaneAnchor(lane(null), requireNotNull(db.messageDao().byMsgid(dmBufferId, "identity-third")))
        assertSilent(lane(null))
    }

    @Test
    fun recovery_rebuildsOnlyCurrentlyAllowedFoolBodiesSilently() =
        runTest {
            val channelId = channel()
            repo.setFool("alert-fool", true)
            repo.setFoolPreferences("alert-fool", FoolPreferences(notifyMentions = true))
            val processor = EventProcessor(db, TypingTrackerImpl(), interruptedNotifier)
            processor.onRegistered(networkId, "me", emptyMap())
            processor.processPush(networkId, chat("alert-fool", "me: recover opted-in", "recover-fool").copy(target = "#chan"))
            assertFalse(requireNotNull(db.messageDao().byMsgid(channelId, "recover-fool")).notificationHandled)
            notifications.recoverCanonicalNotifications()
            assertEquals(listOf("me: recover opted-in"), bodies(lane("channel_mentions")))
            assertSilent(lane("channel_mentions"))
            processor.processPush(networkId, chat("alert-fool", "me: disabled before recovery", "recover-disabled", 2_000).copy(target = "#chan"))
            repo.setFoolPreferences("alert-fool", FoolPreferences())
            notifications.recoverCanonicalNotifications()
            assertTrue(requireNotNull(db.messageDao().byMsgid(channelId, "recover-disabled")).notificationHandled)
            val beforeUpdate = lane("channel_mentions")
            val live = EventProcessor(db, TypingTrackerImpl(), notifications)
            live.onRegistered(networkId, "me", emptyMap())
            live.process(networkId, chat("alert-peer", "me: retained", "recover-normal", 3_000).copy(target = "#chan"))
            assertEquals(listOf("me: recover opted-in"), bodies(beforeUpdate))
            assertEquals(listOf("me: retained"), bodies(lane("channel_mentions")))
        }

    @Test
    fun serverMessagesKeepPhoneButtonsButStayLocalOnlyWithoutAutomotiveActions() =
        runTest {
            val serverId =
                db.bufferDao().insert(
                    BufferEntity(networkId = networkId, name = "*server*", displayName = "libera", type = BufferType.SERVER),
                )
            notifications.onIncoming(networkId, serverId, BufferType.SERVER, false, chat("server", "server notice"))

            val posted = postedNotifications().single().notification
            assertEquals(listOf("server notice"), bodies(posted))
            assertMessageActions(posted, serverId, null, automotiveMessaging = false)
            repo.setFool("alert-fool", true)
            repo.setFoolPreferences("alert-fool", FoolPreferences(notifyMentions = true, notifyDirectMessages = true))
            notifications.onIncoming(networkId, serverId, BufferType.SERVER, true, chat("alert-fool", "server remains silenced"))
            assertSame(posted, postedNotifications().single().notification)
        }

    @Test
    fun recreatedReadThroughMentionPreservesNewerOrdinary_thenLaterMarkerClearsBothLanes() =
        runTest {
            val channelId = channel()
            val settings = allSettings()
            var processor = EventProcessor(db, TypingTrackerImpl(), notifications, notificationSettings = settings)
            processor.onRegistered(networkId, "me", emptyMap())
            processor.process(networkId, chat("alert-peer", "before", "before", 1_000).copy(target = "#chan"))
            processor.process(networkId, chat("alert-peer", "me: mention", "mention", 2_000).copy(target = "#chan"))
            val capturedRead = lane("channel_mentions").actions.single { it.title.toString() == "Mark read" }.actionIntent
            processor.process(networkId, chat("alert-peer", "after", "after", 3_000).copy(target = "#chan"))
            val mention = requireNotNull(db.messageDao().byMsgid(channelId, "mention"))
            val after = requireNotNull(db.messageDao().byMsgid(channelId, "after"))
            val savedRead = shadowOf(capturedRead).savedIntent
            assertEquals(mention.id, savedRead.getLongExtra(NotificationActionService.EXTRA_UP_TO_EVENT_ID, -1))
            assertEquals(mention.serverTime, savedRead.getLongExtra(NotificationActionService.EXTRA_UP_TO_TIME, -1))
            assertLaneAnchor(lane(null), after)
            notifications = MotdNotifications(context, db, ForegroundBufferTrackerImpl(), repo, unusedConnections)
            val buffer = requireNotNull(db.bufferDao().observeById(channelId))
            db.bufferDao().update(buffer.copy(localReadAnchorTime = mention.serverTime, localReadAnchorEventId = mention.id))

            notifications.onRead(channelId, TimelineAnchor(mention.serverTime, mention.id, mention.timelineOrder))

            assertEquals(listOf(null), postedNotifications().map { it.tag })
            assertEquals(listOf("before", "after"), bodies(lane(null)))
            assertLaneAnchor(lane(null), after)
            processor = EventProcessor(db, TypingTrackerImpl(), notifications, notificationSettings = settings)
            processor.onRegistered(networkId, "me", emptyMap())
            processor.process(networkId, chat("alert-peer", "me: next", "next", 3_500).copy(target = "#chan"))
            processor.process(networkId, chat("alert-peer", "latest ordinary", "latest", 4_000).copy(target = "#chan"))
            val latest = requireNotNull(db.messageDao().byMsgid(channelId, "latest"))
            assertEquals(setOf(null, "channel_mentions"), postedNotifications().map { it.tag }.toSet())

            notifications.onRead(channelId, TimelineAnchor(latest.serverTime, latest.id, latest.timelineOrder))

            assertEquals(0, postedNotifications().size)
        }

    @Test
    fun emptyOrUnresolvableDefaultLaneDoesNotAbortCoveredMentionCleanup() =
        runTest {
            for (defaultLane in listOf("absent", "fallback", "deleted")) {
                context.getSystemService(android.app.NotificationManager::class.java).cancelAll()
                val channelId = channel("#$defaultLane")
                notifications = MotdNotifications(context, db, ForegroundBufferTrackerImpl(), repo, unusedConnections)
                val settings = allSettings()
                val processor = EventProcessor(db, TypingTrackerImpl(), notifications, notificationSettings = settings)
                processor.onRegistered(networkId, "me", emptyMap())
                if (defaultLane == "fallback") {
                    notifications.onIncoming(
                        networkId,
                        channelId,
                        BufferType.CHANNEL,
                        false,
                        chat("alert-peer", "fallback ordinary", serverTime = 1_000).copy(target = "#$defaultLane"),
                    )
                } else if (defaultLane == "deleted") {
                    processor.process(networkId, chat("alert-peer", "deleted ordinary", "deleted", 1_000).copy(target = "#$defaultLane"))
                    db.messageDao().deleteById(requireNotNull(db.messageDao().byMsgid(channelId, "deleted")).id)
                }
                processor.process(networkId, chat("alert-peer", "me: read me", "read-$defaultLane", 2_000).copy(target = "#$defaultLane"))
                val mention = requireNotNull(db.messageDao().byMsgid(channelId, "read-$defaultLane"))

                notifications.onRead(channelId, TimelineAnchor(mention.serverTime, mention.id, mention.timelineOrder))

                assertEquals(if (defaultLane == "absent") emptyList<String?>() else listOf(null), postedNotifications().map { it.tag })
                if (defaultLane != "absent") assertEquals(listOf("$defaultLane ordinary"), bodies(lane(null)))
            }
        }
}
