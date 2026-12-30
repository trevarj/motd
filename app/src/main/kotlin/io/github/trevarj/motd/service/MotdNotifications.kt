package io.github.trevarj.motd.service

import android.Manifest
import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.service.notification.StatusBarNotification
import androidx.annotation.OptIn
import androidx.annotation.RequiresApi
import androidx.annotation.StringRes
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import androidx.core.content.LocusIdCompat
import androidx.core.content.edit
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.core.net.toUri
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.room.withTransaction
import dagger.Lazy
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.trevarj.motd.ConversationBubbleActivity
import io.github.trevarj.motd.MainActivity
import io.github.trevarj.motd.R
import io.github.trevarj.motd.avatar.notificationAvatarIcon
import io.github.trevarj.motd.data.db.BufferType
import io.github.trevarj.motd.data.db.MessageEntity
import io.github.trevarj.motd.data.db.MessageKind
import io.github.trevarj.motd.data.db.MotdDatabase
import io.github.trevarj.motd.data.db.NetworkEntity
import io.github.trevarj.motd.data.db.RoomEntity
import io.github.trevarj.motd.data.db.TimeProvenance
import io.github.trevarj.motd.data.db.TimelineAnchor
import io.github.trevarj.motd.data.db.alertsAsMention
import io.github.trevarj.motd.data.db.identityRules
import io.github.trevarj.motd.data.db.ircTarget
import io.github.trevarj.motd.data.db.suppressesNotifications
import io.github.trevarj.motd.data.prefs.AvatarStyle
import io.github.trevarj.motd.data.prefs.Settings
import io.github.trevarj.motd.data.prefs.SettingsRepository
import io.github.trevarj.motd.data.prefs.matchesConfiguredNick
import io.github.trevarj.motd.data.sync.InvitePayloadV1
import io.github.trevarj.motd.data.sync.MessageNotifier
import io.github.trevarj.motd.data.sync.NotificationClaimSession
import io.github.trevarj.motd.data.sync.ROOM_MERGE_PRESENTATION_PREFIX
import io.github.trevarj.motd.data.sync.parseRoomMergePresentationKey
import io.github.trevarj.motd.data.visibility.MessageVisibilityPolicy
import io.github.trevarj.motd.data.visibility.MessageVisibilitySpec
import io.github.trevarj.motd.di.AppClock
import io.github.trevarj.motd.di.ApplicationScope
import io.github.trevarj.motd.diagnostics.DiagnosticLogger
import io.github.trevarj.motd.dickord.DickordLabsPrefs
import io.github.trevarj.motd.dickord.dickordChannelLabel
import io.github.trevarj.motd.dickord.dickordNickLabel
import io.github.trevarj.motd.dickord.isDickordChannel
import io.github.trevarj.motd.irc.event.IrcEvent
import io.github.trevarj.motd.irc.event.MessageContext
import io.github.trevarj.motd.irc.event.ServerTimeSource
import io.github.trevarj.motd.irc.proto.IrcIdentityRules
import io.github.trevarj.motd.irc.proto.Prefix
import io.github.trevarj.motd.ui.share.CONVERSATION_SHORTCUT_PREFIX
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton
import android.provider.Settings as AndroidSettings

private const val SHARE_CATEGORY = "io.github.trevarj.motd.category.SHARE_CHAT"
private const val NOTIFICATION_CATEGORY = ShortcutInfo.SHORTCUT_CATEGORY_CONVERSATION

@RequiresApi(Build.VERSION_CODES.S)
internal fun NotificationManager.areAppBubblesEnabled(): Boolean = areBubblesEnabled() && bubblePreference != NotificationManager.BUBBLE_PREFERENCE_NONE

internal fun canBubbleConversation(
    room: RoomEntity?,
    network: NetworkEntity?,
    preview: NotificationPreview,
): Boolean =
    preview != NotificationPreview.GENERIC && room != null && room.id > 0 &&
        network != null && network.id == room.networkId && !network.hiddenLocally &&
        (room.type == BufferType.CHANNEL || room.type == BufferType.QUERY) &&
        !room.archived && !room.dismissed && room.redirectToRoomId == null && room.pendingCloseAt == null &&
        room.name.isNotBlank() && room.ircTarget.isNotEmpty() && room.ircTarget.none { it.isWhitespace() || it.isISOControl() || it == ',' }

internal fun Context.isPublishedDirectShareTarget(roomId: Long): Boolean {
    if (roomId <= 0 || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
    val id = "$CONVERSATION_SHORTCUT_PREFIX$roomId"
    return runCatching {
        getSystemService(ShortcutManager::class.java).dynamicShortcuts.any {
            it.id == id && it.isEnabled && SHARE_CATEGORY in it.categories.orEmpty() &&
                (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || !it.isExcludedFromSurfaces(ShortcutInfo.SURFACE_LAUNCHER))
        }
    }.getOrDefault(false)
}

/**
 * Buffer and sender suppression decision. Quiet hours and away state apply only to new cards.
 *
 * Precedence (highest first): already-read and foreground buffers suppress everything; an explicit
 * buffer mute wins unless the message qualified under a watch; sender category permission is required.
 * Notification policy eligibility is captured upstream by
 * [io.github.trevarj.motd.data.sync.incomingNotificationDecision].
 */
fun shouldPostNotification(
    foreground: Boolean,
    muted: Boolean,
    senderAllowsNotification: Boolean,
    alreadyRead: Boolean = false,
    watched: Boolean = false,
): Boolean = !alreadyRead && !foreground && !(muted && !watched) && senderAllowsNotification

private fun Settings.inQuietHours(clock: AppClock): Boolean {
    if (!quietHoursEnabled || quietHoursStartMinute == quietHoursEndMinute) return false
    val local = Instant.ofEpochMilli(clock.nowMillis()).atZone(ZoneId.systemDefault())
    val minute = local.hour * 60 + local.minute
    return if (quietHoursStartMinute < quietHoursEndMinute) {
        minute in quietHoursStartMinute until quietHoursEndMinute
    } else {
        minute >= quietHoursStartMinute || minute < quietHoursEndMinute
    }
}

internal enum class TestAlertCategory(
    val channelId: String,
) {
    MESSAGES(MotdNotifications.CHANNEL_MESSAGES),
    MENTIONS(MotdNotifications.CHANNEL_MENTIONS),
}

internal enum class TestAlertResult { SENT, APP_BLOCKED, CATEGORY_BLOCKED, UNAVAILABLE }

/**
 * MessagingStyle notifications. Owns the notification channels and applies the final
 * suppression rules that need Android state (muted buffer, foregrounded buffer) before posting.
 * Implements [MessageNotifier], the EventProcessor hook.
 */
@Singleton
class MotdNotifications
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val db: MotdDatabase,
        private val foregroundBufferTracker: ForegroundBufferTracker,
        private val settingsRepository: SettingsRepository,
        private val connections: Lazy<ConnectionManager>,
        private val dickordLabsPrefs: DickordLabsPrefs = DickordLabsPrefs(context),
        private val diagnostics: DiagnosticLogger = DiagnosticLogger.Noop,
        @param:ApplicationScope private val applicationScope: CoroutineScope? = null,
        private val clock: AppClock = AppClock(System::currentTimeMillis),
    ) : MessageNotifier {
        private val manager = NotificationManagerCompat.from(context)

        private fun suppressesNewAlerts(
            settings: Settings,
            networkId: Long,
        ): Boolean = settings.inQuietHours(clock) || (settings.suppressAlertsWhileAway && networkId in connections.get().selfAwayStates.value)

        private data class NotificationThreadKey(
            val bufferId: Long,
            val channelMentions: Boolean,
        ) {
            val tag: String?
                get() = if (channelMentions) CHANNEL_MENTION_TAG else null

            val id: Int
                get() = messageNotificationId(bufferId)
        }

        private data class BubblePost(
            val thread: NotificationThreadKey,
            val elapsedTime: Long,
        )

        private val history = HashMap<NotificationThreadKey, NotificationCompat.MessagingStyle>()
        private val historyKeys = HashMap<NotificationThreadKey, List<NotificationMessageKey>>()
        private val dickordBatches = HashMap<NotificationThreadKey, Boolean>()
        private val pendingBubblePosts = HashMap<Long, BubblePost>()
        private val alertWindowPrefs by lazy { context.getSharedPreferences("notification_alert_windows", Context.MODE_PRIVATE) }
        private val alertWindowBoot by lazy {
            runCatching { AndroidSettings.Global.getInt(context.contentResolver, AndroidSettings.Global.BOOT_COUNT) }.getOrNull()
        }
        private val lastEligiblePost by lazy {
            val boot = alertWindowBoot
            val prefs = alertWindowPrefs
            val stored = prefs.all
            val times = HashMap<Long, Long>()
            if (boot != null && stored["boot"] == boot) {
                stored.forEach { (key, value) ->
                    key.removePrefix("buffer:").toLongOrNull()?.let { id ->
                        if (key.startsWith("buffer:") && value is Long) times[id] = value
                    }
                }
            } else {
                prefs.edit {
                    clear()
                    if (boot != null) putInt("boot", boot)
                }
            }
            times
        }

        private fun pruneAlertWindows(now: Long) {
            var editor: SharedPreferences.Editor? = null
            val iterator = lastEligiblePost.iterator()
            while (iterator.hasNext()) {
                val (bufferId, time) = iterator.next()
                if (time > now || now - time >= ALERT_QUIET_WINDOW_MS) {
                    iterator.remove()
                    if (alertWindowBoot != null) {
                        if (editor == null) editor = alertWindowPrefs.edit()
                        editor.remove("buffer:$bufferId")
                    }
                }
            }
            editor?.apply()
        }

        private fun recordEligiblePost(
            bufferId: Long,
            now: Long,
        ) {
            lastEligiblePost[bufferId] = now
            if (alertWindowBoot != null) alertWindowPrefs.edit { putLong("buffer:$bufferId", now) }
        }

        // Guarded by history; no presentation lock may span a Room read inside playback's transaction.
        private var historyRevision = 0L

        private val pendingNotificationMutes = mutableListOf<Long>()
        private var currentPreview: NotificationPreview? = null
        private val shortcutRooms = HashMap<String, Job>()
        private var sharePublication: Job? = null
        private var recentShareIds = emptyList<String>()

        init {
            updateChannelNames(context, createMissing = true)
            applicationScope?.launch {
                settingsRepository.notificationPreview
                    .retryWhen { _, _ ->
                        synchronized(history) { applyPreview(NotificationPreview.GENERIC) }
                        delay(PREVIEW_RETRY_MS)
                        true
                    }.collect { previewSnapshot() }
            }
            applicationScope?.launch {
                retireLegacyMessageNotifications()
                // Only the v9→v10 migration writes this marker. Fresh/empty databases must not infer
                // that another process instance's notifications are obsolete.
                runCatching {
                    db.withTransaction {
                        if (db.appStateDao().contains(V10_NOTIFICATION_RESET) > 0) {
                            manager.activeNotifications
                                .filter { it.notification.baseChannelId in RESETTABLE_CHANNELS && !isTestAlert(it.tag, it.id) }
                                .forEach { manager.cancel(it.tag, it.id) }
                            db.appStateDao().delete(V10_NOTIFICATION_RESET)
                        }
                    }
                }
                retireCommittedRoomMerges()
                retireInvalidCanonicalCards()
                recoverCanonicalNotifications()
            }
        }

        private suspend fun readPreview(): NotificationPreview =
            try {
                settingsRepository.notificationPreview.first()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                NotificationPreview.GENERIC
            }

        private fun applyPreview(preview: NotificationPreview) {
            if (currentPreview == preview) return
            historyRevision++
            history.clear()
            historyKeys.clear()
            dickordBatches.clear()
            pendingBubblePosts.clear()
            manager.activeNotifications
                .filter {
                    if (isTestAlert(it.tag, it.id)) return@filter false
                    val notification = it.notification
                    val channel = notification.baseChannelId
                    if (channel !in RESETTABLE_CHANNELS) return@filter false
                    if (notification.extras.getString(EXTRA_PREVIEW) != preview.name) return@filter true
                    val chatCard = channel in MESSAGE_CHANNELS && !isWatchEndedNotificationId(it.id)
                    if (preview == NotificationPreview.GENERIC && chatCard && notification.flags and Notification.FLAG_LOCAL_ONLY == 0) return@filter true
                    (chatCard || channel == CHANNEL_SEND_FAILURES) && !notification.extras.getBoolean(EXTRA_SERVICE_ACTIONS) &&
                        !notification.actions.isNullOrEmpty()
                }.forEach { manager.cancel(it.tag, it.id) }
            sharePublication?.cancel()
            recentShareIds = emptyList()
            if (preview == NotificationPreview.GENERIC) {
                shortcutRooms.values.forEach { it.cancel() }
                shortcutRooms.clear()
                forgetConversationShortcuts(conversationShortcuts().map { it.id })
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                conversationShortcuts().forEach { watchShortcutRoom(it.id) }
                sharePublication =
                    applicationScope?.launch {
                        db.bufferDao().observeDirectShareRooms().distinctUntilChanged().collect { rooms ->
                            val ids = rooms.map { "$CONVERSATION_SHORTCUT_PREFIX${it.id}" }
                            val previous = conversationShortcuts().filter { it.id !in ids }
                            val retained =
                                previous
                                    .mapNotNull { shortcut ->
                                        val roomId = shortcut.id.removePrefix(CONVERSATION_SHORTCUT_PREFIX).toLongOrNull() ?: return@mapNotNull null
                                        db.bufferDao().directShareRoom(roomId)?.let { shortcut.id to it }
                                    }.toMap()
                            val style = optionalMetadata { settingsRepository.settings.first().avatarStyle } ?: Settings().avatarStyle
                            if (readPreview() != preview) return@collect
                            synchronized(history) {
                                if (sharePublication !== coroutineContext[Job] || currentPreview != preview) return@synchronized
                                recentShareIds = ids
                                val existing = conversationShortcuts()
                                forgetConversationShortcuts(previous.filter { it.id !in retained }.map { it.id }, stopWatching = false)
                                for (shortcut in existing) {
                                    val room = retained[shortcut.id] ?: continue
                                    if (SHARE_CATEGORY !in shortcut.categories.orEmpty()) continue
                                    publishShortcut(room.id, room.displayName, null, style, existing, shortcut.longLabel?.toString() ?: room.displayName)
                                    watchShortcutRoom(shortcut.id)
                                }
                                rooms.forEach { room ->
                                    publishShortcut(room.id, room.title, room.network.takeIf { it.isNotBlank() }, style, existing)
                                }
                                rankShareShortcuts(ids)
                            }
                        }
                    }
            }
            currentPreview = preview
        }

        private suspend fun previewSnapshot(): Pair<NotificationPreview, Long> {
            while (true) {
                val revision = synchronized(history) { historyRevision }
                val preview = readPreview()
                synchronized(history) {
                    if (historyRevision == revision) {
                        applyPreview(preview)
                        return preview to historyRevision
                    }
                }
            }
        }

        private inline fun <T> commitPreview(
            preview: NotificationPreview,
            revision: Long,
            block: () -> T,
        ): T? =
            synchronized(history) {
                if (currentPreview == preview && historyRevision == revision) block() else null
            }

        private fun previewBuilder(
            channel: String,
            preview: NotificationPreview,
            genericText: Int,
        ): NotificationCompat.Builder =
            NotificationCompat
                .Builder(context, channel)
                .setSmallIcon(R.drawable.ic_notification_motd)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(
                    NotificationCompat
                        .Builder(context, channel)
                        .setSmallIcon(R.drawable.ic_notification_motd)
                        .setContentTitle(context.getString(R.string.app_name))
                        .setContentText(context.getString(genericText))
                        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                        .build(),
                ).apply { extras.putString(EXTRA_PREVIEW, preview.name) }

        private inline fun NotificationPreview.showIdentity(value: () -> String?): String? = if (this == NotificationPreview.GENERIC) null else value()

        private suspend fun networkLabel(
            networkId: Long,
            preview: NotificationPreview,
        ): String? =
            preview.showIdentity {
                optionalMetadata {
                    db
                        .networkDao()
                        .byId(networkId)
                        ?.name
                        ?.takeIf { it.isNotBlank() }
                }
            }

        private inline fun <T> optionalMetadata(block: () -> T?): T? =
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }

        /**
         * Retire message notifications posted by a build that used the raw `bufferId` as the
         * notification id. The new code only ever cancels ids in the [messageNotificationId] namespace,
         * so an upgrade would otherwise strand those old notifications forever. A notification on a
         * message/mention channel whose id is outside the namespace and is not an explicit test
         * alert or watch-ended notice is legacy. The pinned status channel is not inspected.
         */
        internal fun retireLegacyMessageNotifications() {
            runCatching {
                manager.activeNotifications
                    .filter {
                        it.notification.baseChannelId in MESSAGE_CHANNELS &&
                            !isMessageNotificationId(it.id) &&
                            !isWatchEndedNotificationId(it.id) &&
                            !isTestAlert(it.tag, it.id)
                    }.forEach { legacy ->
                        manager.cancel(legacy.tag, legacy.id)
                        diagnostics.record("notifications", "legacy_message_id_retired") {
                            mapOf("notification_id" to legacy.id, "channel" to legacy.notification.channelId)
                        }
                    }
            }
        }

        private suspend fun retireCommittedRoomMerges() {
            val state = db.appStateDao()
            state.keysLike("$ROOM_MERGE_PRESENTATION_PREFIX%").forEach { key ->
                val (winnerId, loserId) =
                    parseRoomMergePresentationKey(key) ?: run {
                        state.delete(key)
                        return@forEach
                    }
                onRoomsMerged(winnerId, loserId)
                // BufferStore deletes the marker after notifying both settings and presentation.
            }
        }

        /** Rebuild interrupted chat/invitation presentation directly from canonical database state. */
        internal suspend fun recoverCanonicalNotifications() {
            val dao = db.canonicalTimelineDao()
            dao.releaseInterruptedNotificationClaims(NotificationClaimSession.owner, RECOVERY_WINDOW_MS, RECOVERY_SCAN_ROWS)
            val owner = NotificationClaimSession.owner
            for (candidate in dao.pendingNotifications(MAX_RECOVERY_NOTIFICATIONS, RECOVERY_WINDOW_MS, RECOVERY_SCAN_ROWS)) {
                if (dao.claimNotification(candidate.id, owner) != 1) continue
                var completed = false
                try {
                    while (true) {
                        val event = dao.claimedRecoveryEvent(candidate.id, owner) ?: break
                        postRecoveredNotification(event)
                        completed = dao.completeRecoveryNotification(event.id, event.bufferId, owner, event.alertsAsMention, event.notificationWatched) == 1
                        if (completed) break
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    diagnostics.record("notifications", "recovery_failed") {
                        mapOf("event_id" to candidate.id, "error" to error::class.simpleName)
                    }
                } finally {
                    if (!completed) withContext(NonCancellable) { dao.releaseRecoveryNotification(candidate.id, owner) }
                }
            }
        }

        private suspend fun postRecoveredNotification(event: MessageEntity) {
            val buffer = db.bufferDao().observeById(event.bufferId) ?: return
            when (event.kind) {
                MessageKind.PRIVMSG, MessageKind.NOTICE, MessageKind.ACTION -> {
                    postIncoming(
                        networkId = buffer.networkId,
                        bufferId = buffer.id,
                        type = buffer.type,
                        hasMention = event.alertsAsMention,
                        eventId = event.id,
                        // A claim may have been interrupted after posting; recovery must never alert again.
                        firstPresentation = false,
                        watched = event.notificationWatched,
                        recovering = true,
                        message =
                            IrcEvent.ChatMessage(
                                ctx =
                                    MessageContext(
                                        msgid = event.msgid,
                                        serverTime = event.serverTime,
                                        account = event.senderAccount,
                                        batchId = null,
                                        label = null,
                                        serverTimeSource =
                                            when (event.timeProvenance) {
                                                TimeProvenance.SERVER_TAG -> ServerTimeSource.TAG
                                                TimeProvenance.LOCAL_CLOCK -> ServerTimeSource.LOCAL
                                                TimeProvenance.UNKNOWN -> ServerTimeSource.UNKNOWN
                                            },
                                    ),
                                kind =
                                    when (event.kind) {
                                        MessageKind.PRIVMSG -> IrcEvent.ChatKind.PRIVMSG
                                        MessageKind.NOTICE -> IrcEvent.ChatKind.NOTICE
                                        else -> IrcEvent.ChatKind.ACTION
                                    },
                                source = Prefix(event.sender),
                                target = buffer.ircTarget,
                                text = event.text,
                                isSelf = false,
                                replyToMsgid = event.replyToMsgid,
                            ),
                    )
                }

                MessageKind.INVITE -> {
                    onRecoveredInvitation(buffer.networkId, buffer.id, event.id)
                }

                MessageKind.DCC_TRANSFER -> {
                    onDccTransferOffer(buffer.networkId, buffer.id, event.id, silent = true)
                }

                else -> {}
            }
        }

        internal fun postTestAlert(category: TestAlertCategory): TestAlertResult {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                return TestAlertResult.APP_BLOCKED
            }
            if (!manager.areNotificationsEnabled()) return TestAlertResult.APP_BLOCKED
            val nativeManager = context.getSystemService(NotificationManager::class.java) ?: return TestAlertResult.UNAVAILABLE
            val channel = nativeManager.getNotificationChannel(category.channelId) ?: return TestAlertResult.UNAVAILABLE
            if (channel.importance == NotificationManager.IMPORTANCE_NONE) return TestAlertResult.CATEGORY_BLOCKED
            val notification =
                NotificationCompat
                    .Builder(context, channel.id)
                    .setSmallIcon(R.drawable.ic_notification_motd)
                    .setContentTitle(context.getText(R.string.notification_local_test_title))
                    .setContentText(context.getText(R.string.notification_local_test_body))
                    .build()
            return try {
                nativeManager.cancel(TEST_ALERT_TAG, TEST_ALERT_ID)
                nativeManager.notify(TEST_ALERT_TAG, TEST_ALERT_ID, notification)
                TestAlertResult.SENT
            } catch (_: SecurityException) {
                TestAlertResult.APP_BLOCKED
            }
        }

        /**
         * Request expansion only for an explicit foreground action, on the existing lane when possible.
         * A room with no posted card gets a silent bubble anchor, not a synthetic unread message.
         */
        suspend fun openConversationBubble(bufferId: Long): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || !manager.areNotificationsEnabled() ||
                context.getSystemService(ActivityManager::class.java)?.isLowRamDevice == true ||
                (
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                )
            ) {
                return false
            }
            val nativeManager = context.getSystemService(NotificationManager::class.java) ?: return false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !nativeManager.areAppBubblesEnabled()) {
                return false
            }
            while (true) {
                val (preview, revision) = previewSnapshot()
                val ordinary = NotificationThreadKey(bufferId, false)
                val room = optionalMetadata { db.bufferDao().rawById(bufferId) } ?: return false
                val network = conversationNetwork(room.networkId, preview)
                if (!canBubbleConversation(room, network, preview)) return false
                val avatarStyle = optionalMetadata { settingsRepository.settings.first().avatarStyle } ?: Settings().avatarStyle
                if (readPreview() != preview) continue
                var requestedThread = ordinary
                var anchorOnly = false
                val posted =
                    commitPreview(preview, revision) {
                        val active = conversationCards(bufferId)
                        val existing =
                            active.firstOrNull { it.notification.isBubble }
                                ?: active.firstOrNull { it.notification.platformBubble != null }
                                ?: active.maxByOrNull { it.postTime }
                        val thread = if (existing?.tag == CHANNEL_MENTION_TAG) ordinary.copy(channelMentions = true) else ordinary
                        val channelId = existing?.notification?.channelId ?: messageChannelId(CHANNEL_MESSAGES, bufferId)
                        if (!nativeManager.canOpenBubbleOn(channelId)) return@commitPreview false
                        if (conversationShortcut(room, network, preview, avatarStyle) == null) return@commitPreview false
                        val metadata = bubbleMetadata(room, avatarStyle, existing?.notification, expand = true, suppress = true)
                        requestedThread = thread
                        anchorOnly = existing == null
                        val notification =
                            if (existing != null) {
                                Notification.Builder
                                    .recoverBuilder(context, existing.notification)
                                    .setOnlyAlertOnce(true)
                                    .setGroup("silent")
                                    .setGroupAlertBehavior(Notification.GROUP_ALERT_SUMMARY)
                                    .setBubbleMetadata(NotificationCompat.BubbleMetadata.toPlatform(metadata))
                                    .build()
                            } else {
                                buildBubbleAnchor(thread, room.type, channelId, CHANNEL_MESSAGES, preview, metadata, openToken = revision)
                            }
                        historyRevision++
                        optionalMetadata { postMessageNotification(thread, notification) } == true
                    }
                if (posted == null) continue
                if (!posted) return false
                // Android 11 does not expose the global setting, and ALL cannot distinguish a
                // conversation explicitly set to Off from one left at its default. Let Android
                // confirm the async post rather than leaving a visible anchor when it declined.
                var confirmed = false
                try {
                    confirmed =
                        withTimeoutOrNull(BUBBLE_CONFIRMATION_MS) {
                            while (conversationCards(bufferId).none { it.tag == requestedThread.tag && it.notification.isBubble }) {
                                delay(BUBBLE_CONFIRMATION_INTERVAL_MS)
                            }
                            true
                        } == true
                    return confirmed
                } finally {
                    if (anchorOnly && !confirmed) {
                        synchronized(history) {
                            val rejected =
                                conversationCards(bufferId).any {
                                    it.tag == requestedThread.tag && !it.notification.isBubble &&
                                        it.notification.extras.getLong(EXTRA_BUBBLE_OPEN_TOKEN, -1) == revision
                                }
                            if (rejected) {
                                historyRevision++
                                clearThread(requestedThread)
                            }
                        }
                    }
                }
            }
        }

        @RequiresApi(Build.VERSION_CODES.R)
        @Suppress("DEPRECATION") // Android 11 did not expose the full bubble preference.
        private fun NotificationManager.canOpenBubbleOn(channelId: String): Boolean {
            val channel = getNotificationChannel(channelId) ?: return false
            if (channel.importance == NotificationManager.IMPORTANCE_NONE ||
                channel.group?.let { getNotificationChannelGroup(it)?.isBlocked } == true
            ) {
                return false
            }
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                !channel.isDemoted &&
                    (
                        bubblePreference == NotificationManager.BUBBLE_PREFERENCE_ALL ||
                            (bubblePreference == NotificationManager.BUBBLE_PREFERENCE_SELECTED && channel.canBubble())
                    )
            } else {
                areBubblesAllowed() || channel.canBubble()
            }
        }

        // -- MessageNotifier (message/mention notifications) --

        override suspend fun onIncoming(
            networkId: Long,
            bufferId: Long,
            type: BufferType,
            hasMention: Boolean,
            message: IrcEvent.ChatMessage,
        ) = postIncoming(networkId, bufferId, type, hasMention, eventId = null, message, firstPresentation = true)

        override suspend fun onCanonicalIncoming(
            networkId: Long,
            bufferId: Long,
            type: BufferType,
            hasMention: Boolean,
            eventId: Long,
            message: IrcEvent.ChatMessage,
            watched: Boolean,
            refreshOnly: Boolean,
        ) = postIncoming(
            networkId,
            bufferId,
            type,
            hasMention,
            eventId,
            message,
            firstPresentation = !refreshOnly,
            watched = watched,
            refreshOnly = refreshOnly,
        )

        private suspend fun postIncoming(
            networkId: Long,
            bufferId: Long,
            type: BufferType,
            hasMention: Boolean,
            eventId: Long?,
            message: IrcEvent.ChatMessage,
            firstPresentation: Boolean,
            watched: Boolean = false,
            refreshOnly: Boolean = false,
            recovering: Boolean = false,
        ) {
            while (true) {
                val (preview, revision) = previewSnapshot()
                // Plain suspend reads: Room and DataStore dispatch off the main thread on their own.
                // Historical enrichment can call this inside Room's exclusive playback transaction.
                val buffer = db.bufferDao().observeById(bufferId)
                if (buffer != null && (buffer.id != bufferId || buffer.dismissed || buffer.pendingCloseAt != null)) return
                val muteUntil = buffer?.notificationMuteUntil
                if (muteUntil != null && System.currentTimeMillis() < muteUntil) return
                val canonicalEvent =
                    eventId?.let { id ->
                        db.messageDao().byCanonicalId(id)?.takeIf { event ->
                            buffer != null && db.bufferDao().canonicalId(event.bufferId) == buffer.id
                        }
                    }
                if (canonicalEvent != null && predatesMuteExpiry(canonicalEvent.id, muteUntil)) return
                if ((eventId != null && canonicalEvent == null) ||
                    canonicalEvent?.kind == MessageKind.REDACTED || canonicalEvent?.suppressesNotifications == true ||
                    (
                        eventId == null &&
                            message.ctx.msgid?.let { id ->
                                db.messageDao().byMsgid(bufferId, id)?.let { it.kind == MessageKind.REDACTED || it.suppressesNotifications }
                            } == true
                    )
                ) {
                    return
                }
                if (recovering) {
                    val ready = db.canonicalTimelineDao().claimedRecoveryEvent(checkNotNull(eventId), NotificationClaimSession.owner) ?: return
                    if (ready != canonicalEvent) continue
                }
                val canonicalEventId = canonicalEvent?.id
                val canonicalEventTime = canonicalEvent?.serverTime ?: message.ctx.serverTime
                val alertMention = canonicalEvent?.alertsAsMention ?: hasMention
                val thread = NotificationThreadKey(bufferId, type == BufferType.CHANNEL && alertMention)
                if (refreshOnly &&
                    (
                        !thread.channelMentions || canonicalEvent == null || canonicalEvent.isSelf ||
                            !canonicalEvent.notificationHandled || !canonicalEvent.notificationEligible ||
                            !canonicalEvent.notificationEligibilityResolved || buffer == null ||
                            buffer.dismissed || buffer.pendingCloseAt != null
                    )
                ) {
                    return
                }
                // One bounded DataStore read supplies both membership and category preferences.
                val settings = runCatching { settingsRepository.settings.first() }.getOrNull() ?: Settings()
                val identityRules =
                    db.networkIdentityDao().byNetwork(networkId)?.identityRules
                        ?: IrcIdentityRules()
                val foolPolicy =
                    MessageVisibilityPolicy(
                        MessageVisibilitySpec.from(settings),
                        identityRules,
                        networkId,
                    )

                // Only a watch bypasses buffer mute, never sender category permission or read/foreground.
                val foreground = foregroundBufferTracker.foregroundBufferId.value == bufferId
                val muted = buffer?.muted == true
                val bypassesMute = if (recovering) checkNotNull(canonicalEvent).notificationWatched else watched
                val senderIsFriend = identityRules.matchesConfiguredNick(message.source.nick, settings.friends)
                val senderIsFool =
                    foolPolicy.matchesFoolIdentity(
                        if (canonicalEvent != null) canonicalEvent.senderAccount else message.ctx.account,
                        canonicalEvent?.normalizedActor ?: identityRules.normalize(message.source.nick),
                    )
                val senderAllowsNotification =
                    if (type == BufferType.SERVER) {
                        !senderIsFool
                    } else {
                        foolPolicy.allowsNotification(
                            if (canonicalEvent != null) canonicalEvent.senderAccount else message.ctx.account,
                            canonicalEvent?.normalizedActor ?: identityRules.normalize(message.source.nick),
                            directMessage = type == BufferType.QUERY,
                            hasMention = alertMention,
                        )
                    }
                val incomingAnchor =
                    canonicalEvent?.let {
                        TimelineAnchor(it.serverTime, it.id, it.timelineOrder)
                    }
                        ?: TimelineAnchor(message.ctx.serverTime, 0L)
                val effectiveReadAnchor = buffer?.let { effectiveLocalReadAnchor(it) }
                val alreadyRead = effectiveReadAnchor?.let { incomingAnchor <= it } == true
                val decision =
                    shouldPostNotification(foreground, muted, senderAllowsNotification, alreadyRead, watched = bypassesMute) &&
                        (refreshOnly || !suppressesNewAlerts(settings, networkId))
                diagnostics.record("notifications", "message_evaluated") {
                    mapOf(
                        "network_id" to networkId,
                        "buffer_id" to bufferId,
                        "msgid_fp" to diagnostics.fingerprint(message.ctx.msgid),
                        "sender_fp" to diagnostics.fingerprint(message.source.nick),
                        "body_fp" to diagnostics.fingerprint(message.text),
                        "foreground" to foreground,
                        "muted" to muted,
                        "friend" to senderIsFriend,
                        "fool" to senderIsFool,
                        "already_read" to alreadyRead,
                        "watched" to bypassesMute,
                        "post" to decision,
                        "mention" to hasMention,
                    )
                }
                if (!decision) return

                val dickordEnabled = runCatching { dickordLabsPrefs.enabled.first() }.getOrDefault(false)
                // Stage the remaining ordinary row before touching either lane. A failed rebuild is not
                // an empty conversation: let the caller's notification error boundary report it.
                val promotedOrdinary =
                    if (thread.channelMentions && buffer != null && canonicalEvent != null &&
                        !buffer.dismissed && buffer.pendingCloseAt == null
                    ) {
                        stageOrdinaryPromotion(
                            buffer,
                            canonicalEvent,
                            effectiveReadAnchor,
                            foolPolicy,
                            settings,
                            identityRules,
                            dickordEnabled,
                            preview,
                        )
                    } else {
                        null
                    }
                if (refreshOnly && promotedOrdinary == null) {
                    if (synchronized(history) { historyRevision != revision }) continue
                    return
                }

                val channel = if (alertMention) CHANNEL_MENTIONS else CHANNEL_MESSAGES
                val title =
                    if (thread.channelMentions) buffer?.ircTarget ?: message.target else buffer?.displayName ?: message.target
                val dickordBatch =
                    synchronized(history) {
                        dickordBatches[thread] ?: (dickordEnabled && isDickordChannel(title))
                    }
                val networkEntity = conversationNetwork(networkId, preview)
                val network = networkEntity?.name?.takeIf { it.isNotBlank() }
                val cached =
                    synchronized(history) {
                        history[thread]?.let { style ->
                            style.messages.toList() to historyKeys[thread].orEmpty()
                        }
                    }
                val cachedRows =
                    cached?.let { (_, keys) ->
                        keys.map { key ->
                            key.eventId?.let { db.messageDao().byCanonicalId(it) }?.also { row ->
                                check(db.bufferDao().canonicalId(row.bufferId) == bufferId) { "Notification anchor belongs to another room" }
                            }
                        }
                    }
                val rebuild = cached == null || cached.first.size != cached.second.size || cachedRows.orEmpty().any { it == null }
                val restored =
                    if (rebuild) {
                        runCatching {
                            db.messageDao().recentNotifiable(
                                bufferId = bufferId,
                                afterTime = effectiveReadAnchor?.serverTime ?: Long.MIN_VALUE,
                                afterEventId = effectiveReadAnchor?.eventId ?: Long.MIN_VALUE,
                                excludeEventId = canonicalEventId ?: -1L,
                                limit = MAX_NOTIFICATION_MESSAGES,
                                hasMention = if (type == BufferType.CHANNEL) thread.channelMentions else null,
                            )
                        }.getOrElse { error ->
                            if (error is CancellationException || refreshOnly || promotedOrdinary != null || cached != null) throw error
                            emptyList()
                        }.filter { foolPolicy.allowsNotification(it, type) }
                            .asReversed()
                    } else {
                        emptyList()
                    }
                val bodies = mutableListOf<NotificationBody>()
                if (rebuild) {
                    restored.forEach { row ->
                        val key = NotificationMessageKey.from(row)
                        if (bodies.none { it.key.matches(key) }) bodies += NotificationBody(key)
                    }
                } else {
                    cachedRows.orEmpty().forEachIndexed { index, row ->
                        checkNotNull(row)
                        if (!row.suppressesNotifications && foolPolicy.allowsNotification(row, type) &&
                            !predatesMuteExpiry(row.id, muteUntil) &&
                            (type != BufferType.CHANNEL || row.alertsAsMention == thread.channelMentions) &&
                            (effectiveReadAnchor == null || TimelineAnchor(row.serverTime, row.id, row.timelineOrder) > effectiveReadAnchor)
                        ) {
                            val key = NotificationMessageKey.from(row)
                            if (bodies.none { it.key.matches(key) }) bodies += NotificationBody(key, checkNotNull(cached).first[index])
                        }
                    }
                }
                val key = canonicalEvent?.let(NotificationMessageKey::from) ?: NotificationMessageKey.from(message)
                val existingIndex = bodies.indexOfFirst { it.key.matches(key) }
                // Rebuilding unresolved transport bodies must not turn an identity upgrade/duplicate
                // into another first alert, even when that old body could not be retained.
                val addedNewBody = existingIndex < 0 && cached?.second.orEmpty().none { it.matches(key) }
                if (existingIndex >= 0) {
                    val existing = bodies[existingIndex]
                    bodies[existingIndex] = existing.copy(key = existing.key.withDurableIdentityFrom(key))
                    diagnostics.record("notifications", "message_deduplicated") {
                        mapOf(
                            "buffer_id" to bufferId,
                            "msgid_fp" to diagnostics.fingerprint(message.ctx.msgid),
                            "body_fp" to diagnostics.fingerprint(message.text),
                            "existing_index" to existingIndex,
                        )
                    }
                } else {
                    bodies += NotificationBody(key)
                }
                val style = chatStyle(preview, type, if (thread.channelMentions) title else dickordChannelLabel(title, dickordBatch))
                val keys = style.renderChatHistory(bodies, preview, networkId, dickordBatch, settings.avatarStyle, identityRules)
                val notificationEventIds = keys.mapNotNull { it.eventId }.distinct().toLongArray()
                val ordinaryEventIds =
                    promotedOrdinary
                        ?.takeIf { it.keys.isNotEmpty() }
                        ?.keys
                        ?.mapNotNull { it.eventId }
                        ?.distinct()
                        ?.toLongArray()
                val latestAnchor = resolveLatestNotificationAnchor(db, bufferId, notificationEventIds.toList())
                val latestEvent = latestAnchor?.let { db.messageDao().byCanonicalId(it.eventId) }
                if (readPreview() != preview) continue
                if (recovering &&
                    db.canonicalTimelineDao().claimedRecoveryEvent(checkNotNull(eventId), NotificationClaimSession.owner) != canonicalEvent
                ) {
                    continue
                }
                var requestedAlert = false
                val canPost =
                    commitPreview(preview, revision) {
                        if (bufferId in pendingNotificationMutes) return
                        val eligibleNewBody = firstPresentation && addedNewBody && key in keys
                        val now = SystemClock.elapsedRealtime()
                        if (eligibleNewBody) pruneAlertWindows(now)
                        requestedAlert = eligibleNewBody && lastEligiblePost[bufferId] == null
                        // FLAG_UPDATE_CURRENT mutates already-posted action anchors, so build only
                        // after validation and commit both lanes without another presentation interleaving.
                        val shortcutId = conversationShortcut(buffer, networkEntity, preview, settings.avatarStyle)
                        val ordinary = thread.copy(channelMentions = false)
                        val holder = shortcutId?.let { bubbleHolder(bufferId) }
                        val bubbleThread =
                            when {
                                promotedOrdinary?.keys?.isEmpty() == true && holder?.tag == null &&
                                    holder?.notification?.isBubble != true -> thread

                                holder != null -> thread.copy(channelMentions = holder.tag == CHANNEL_MENTION_TAG)

                                shortcutId != null -> pendingBubbleThread(bufferId) ?: thread

                                else -> thread
                            }
                        val bubble =
                            if (shortcutId != null && (bubbleThread == thread || promotedOrdinary?.keys?.isNotEmpty() == true)) {
                                bubbleMetadata(checkNotNull(buffer), settings.avatarStyle, holder?.notification)
                            } else {
                                null
                            }
                        val notification =
                            buildMessageNotification(
                                thread,
                                type,
                                channel,
                                style,
                                notificationEventIds,
                                if (latestEvent != null) latestEvent.msgid else message.ctx.msgid,
                                latestAnchor?.serverTime ?: canonicalEventTime,
                                latestAnchor?.eventId ?: canonicalEventId,
                                preview,
                                network,
                                shortcutId,
                                silent = !requestedAlert,
                                channelEventId = canonicalEventId.takeIf { type == BufferType.QUERY && alertMention },
                                bubble = bubble.takeIf { bubbleThread == thread },
                            )
                        val ordinaryNotification =
                            promotedOrdinary?.takeIf { it.keys.isNotEmpty() }?.let { staged ->
                                buildMessageNotification(
                                    ordinary,
                                    BufferType.CHANNEL,
                                    staged.channel,
                                    staged.style,
                                    checkNotNull(ordinaryEventIds),
                                    staged.msgid,
                                    staged.anchor.serverTime,
                                    staged.anchor.eventId.takeIf { it != 0L },
                                    preview,
                                    network,
                                    shortcutId,
                                    silent = true,
                                    bubble = bubble.takeIf { bubbleThread == ordinary },
                                )
                            }
                        historyRevision++
                        history[thread] = style
                        historyKeys[thread] = keys
                        dickordBatches[thread] = dickordBatch
                        promotedOrdinary?.let { staged ->
                            if (ordinaryNotification == null) {
                                val anchor =
                                    if (holder?.tag == CHANNEL_MENTION_TAG) {
                                        null
                                    } else {
                                        readBubbleAnchor(ordinary, holder?.notification, buffer, networkEntity, preview)
                                    }
                                clearThread(ordinary, anchor)
                            } else {
                                history[ordinary] = staged.style
                                historyKeys[ordinary] = staged.keys
                                dickordBatches[ordinary] = staged.dickordBatch
                                postMessageNotification(ordinary, ordinaryNotification)
                            }
                        }
                        postMessageNotification(thread, notification).also { posted ->
                            if (posted && eligibleNewBody) recordEligiblePost(bufferId, SystemClock.elapsedRealtime())
                        }
                    } ?: continue
                diagnostics.record("notifications", "message_post_finished") {
                    mapOf(
                        "buffer_id" to bufferId,
                        "msgid_fp" to diagnostics.fingerprint(message.ctx.msgid),
                        "body_fp" to diagnostics.fingerprint(message.text),
                        "permission" to canPost,
                        "alerted" to (canPost && requestedAlert),
                    )
                }
                return
            }
        }

        private fun buildMessageNotification(
            thread: NotificationThreadKey,
            type: BufferType,
            channel: String,
            style: NotificationCompat.MessagingStyle,
            notificationEventIds: LongArray,
            msgid: String?,
            canonicalEventTime: Long,
            canonicalEventId: Long?,
            preview: NotificationPreview,
            network: String?,
            shortcutId: String?,
            silent: Boolean,
            channelEventId: Long? = null,
            bubble: NotificationCompat.BubbleMetadata? = null,
        ): Notification {
            val bufferId = thread.bufferId
            val automotiveMessaging = preview != NotificationPreview.GENERIC && (type == BufferType.QUERY || thread.channelMentions)

            fun destination(action: String): Uri = "motd://notification/$bufferId/${if (thread.channelMentions) CHANNEL_MENTION_TAG else "default"}/$action".toUri()
            val replyIntent =
                PendingIntent.getService(
                    context,
                    bufferId.toInt(),
                    Intent(context, NotificationActionService::class.java)
                        .setAction(NotificationActionService.ACTION_REPLY)
                        .setData(destination("reply"))
                        .putExtra(NotificationActionService.EXTRA_BUFFER_ID, bufferId),
                    PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
            val replyLabel = context.getString(R.string.notification_projection_reply)
            val remoteInput = RemoteInput.Builder(NotificationActionService.KEY_REPLY).setLabel(replyLabel).build()
            val replyAction =
                NotificationCompat.Action
                    .Builder(
                        android.R.drawable.ic_menu_send,
                        replyLabel,
                        replyIntent,
                    ).addRemoteInput(remoteInput)
                    .setSemanticAction(
                        if (automotiveMessaging) NotificationCompat.Action.SEMANTIC_ACTION_REPLY else NotificationCompat.Action.SEMANTIC_ACTION_NONE,
                    ).setShowsUserInterface(!automotiveMessaging)
                    .build()

            val markReadIntent =
                PendingIntent.getService(
                    context,
                    -bufferId.toInt(),
                    Intent(context, NotificationActionService::class.java)
                        .setAction(NotificationActionService.ACTION_MARK_READ)
                        .setData(destination("read"))
                        .putExtra(NotificationActionService.EXTRA_BUFFER_ID, bufferId)
                        .putExtra(NotificationActionService.EXTRA_UP_TO_TIME, canonicalEventTime)
                        .putExtra(NotificationActionService.EXTRA_UP_TO_EVENT_ID, canonicalEventId ?: 0L),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
            val markReadAction =
                NotificationCompat.Action
                    .Builder(
                        android.R.drawable.ic_menu_view,
                        context.getString(R.string.notification_projection_mark_read),
                        markReadIntent,
                    ).setSemanticAction(
                        if (automotiveMessaging) NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ else NotificationCompat.Action.SEMANTIC_ACTION_NONE,
                    ).setShowsUserInterface(!automotiveMessaging)
                    .build()

            val muteIntent =
                PendingIntent.getService(
                    context,
                    bufferId.toInt(),
                    Intent(context, NotificationActionService::class.java)
                        .setAction(NotificationActionService.ACTION_MUTE)
                        .setData(destination("mute"))
                        .putExtra(NotificationActionService.EXTRA_BUFFER_ID, bufferId),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
            val muteAction =
                NotificationCompat.Action
                    .Builder(android.R.drawable.ic_lock_silent_mode, context.getString(R.string.notification_projection_mute_hour), muteIntent)
                    .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MUTE)
                    .setShowsUserInterface(false)
                    .build()

            // Open at this lane's latest represented anchor. The full buffer/lane URI keeps
            // PendingIntents independent even when their truncated request codes collide;
            // FLAG_UPDATE_CURRENT refreshes only this lane's deep-jump extras.
            val contentIntent =
                PendingIntent.getActivity(
                    context,
                    bufferId.toInt(),
                    Intent(context, MainActivity::class.java)
                        .setAction(ACTION_OPEN_BUFFER)
                        .setData(destination("open"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                        .putExtra(EXTRA_BUFFER_ID, bufferId)
                        .putExtra(EXTRA_JUMP_MSGID, msgid)
                        .putExtra(EXTRA_JUMP_TIME, canonicalEventTime)
                        .putExtra(EXTRA_EVENT_ID, canonicalEventId),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )

            return previewBuilder(messageChannelId(channel, bufferId), preview, R.string.notification_projection_message)
                .apply {
                    if (shortcutId != null) {
                        setShortcutId(shortcutId)
                        setLocusId(LocusIdCompat(shortcutId))
                    }
                }.setBubbleMetadata(bubble)
                .setSubText(network)
                .setStyle(style)
                .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setLocalOnly(!automotiveMessaging)
                .setSilent(silent)
                .setAutoCancel(true)
                .setContentIntent(contentIntent)
                .addExtras(
                    android.os.Bundle().apply {
                        putString(EXTRA_MESSAGE_CHANNEL, channel)
                        putLongArray(EXTRA_NOTIFICATION_EVENT_IDS, notificationEventIds)
                        if (channelEventId != null) putLong(EXTRA_NOTIFICATION_CHANNEL_EVENT_ID, channelEventId)
                        putBoolean(EXTRA_SERVICE_ACTIONS, true)
                    },
                ).addAction(replyAction)
                .addAction(markReadAction)
                .addAction(muteAction)
                .build()
        }

        private val Notification.baseChannelId: String
            get() = extras.getString(EXTRA_MESSAGE_CHANNEL) ?: channelId

        private val Notification.isBubble: Boolean
            get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && flags and Notification.FLAG_BUBBLE != 0

        private val Notification.platformBubble: Notification.BubbleMetadata?
            get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) bubbleMetadata else null

        private fun conversationCards(bufferId: Long): List<StatusBarNotification> {
            val id = messageNotificationId(bufferId)
            val shortcutId = "$CONVERSATION_SHORTCUT_PREFIX$bufferId"
            val cards =
                manager.activeNotifications.filter {
                    it.id == id && (it.tag == null || it.tag == CHANNEL_MENTION_TAG) &&
                        it.notification.shortcutId == shortcutId && it.notification.baseChannelId in MESSAGE_CHANNELS
                }
            synchronized(history) {
                val pending = pendingBubblePosts[bufferId] ?: return@synchronized
                if (cards.any { it.tag == pending.thread.tag && it.notification.platformBubble != null }) {
                    pendingBubblePosts.remove(bufferId)
                }
            }
            return cards
        }

        private fun bubbleHolder(bufferId: Long): StatusBarNotification? {
            val cards = conversationCards(bufferId)
            return cards.firstOrNull { it.notification.isBubble } ?: cards.firstOrNull { it.notification.platformBubble != null }
        }

        private fun pendingBubbleThread(bufferId: Long): NotificationThreadKey? {
            val now = SystemClock.elapsedRealtime()
            pendingBubblePosts.values.removeAll { now - it.elapsedTime >= BUBBLE_CONFIRMATION_MS }
            return pendingBubblePosts[bufferId]?.thread
        }

        private fun bubbleMetadata(
            room: RoomEntity,
            avatarStyle: AvatarStyle,
            previous: Notification? = null,
            expand: Boolean = false,
            suppress: Boolean = false,
        ): NotificationCompat.BubbleMetadata {
            val icon =
                NotificationCompat.BubbleMetadata.fromPlatform(previous?.platformBubble)?.icon
                    ?: notificationAvatarIcon(context, room.displayName, avatarStyle)
            val pendingIntent =
                PendingIntent.getActivity(
                    context,
                    0,
                    ConversationBubbleActivity.intent(context, room.id),
                    PendingIntent.FLAG_MUTABLE,
                )
            return NotificationCompat.BubbleMetadata
                .Builder(pendingIntent, icon)
                .setDesiredHeight(600)
                .setAutoExpandBubble(expand)
                .setSuppressNotification(suppress)
                .build()
        }

        private fun buildBubbleAnchor(
            thread: NotificationThreadKey,
            type: BufferType,
            channelId: String,
            baseChannelId: String,
            preview: NotificationPreview,
            metadata: NotificationCompat.BubbleMetadata,
            openToken: Long? = null,
        ): Notification {
            val label = context.getString(R.string.notification_projection_message)
            val shortcutId = "$CONVERSATION_SHORTCUT_PREFIX${thread.bufferId}"
            return previewBuilder(channelId, preview, R.string.notification_projection_message)
                .setShortcutId(shortcutId)
                .setLocusId(LocusIdCompat(shortcutId))
                .setStyle(chatStyle(preview, type, label))
                .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setContentIntent(openBufferPendingIntent(thread.bufferId, "motd://notification/bubble-anchor/${thread.bufferId}"))
                .setBubbleMetadata(metadata)
                .setLocalOnly(true)
                .setSilent(true)
                .apply {
                    extras.putString(EXTRA_MESSAGE_CHANNEL, baseChannelId)
                    if (openToken != null) extras.putLong(EXTRA_BUBBLE_OPEN_TOKEN, openToken)
                }.build()
        }

        private fun messageChannelId(
            parentChannel: String,
            bufferId: Long,
        ): String =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                context
                    .getSystemService(NotificationManager::class.java)
                    .getNotificationChannel(parentChannel, "$CONVERSATION_SHORTCUT_PREFIX$bufferId")
                    ?.id ?: parentChannel
            } else {
                parentChannel
            }

        private fun postMessageNotification(
            thread: NotificationThreadKey,
            notification: Notification,
        ): Boolean {
            // POST_NOTIFICATIONS is only a runtime permission on API 33+; below that it is granted
            // at install. Inlined here (not extracted) so lint's flow analysis recognizes the guard.
            val canPost =
                android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU ||
                    androidx.core.content.ContextCompat.checkSelfPermission(
                        context,
                        android.Manifest.permission.POST_NOTIFICATIONS,
                    ) == android.content.pm.PackageManager.PERMISSION_GRANTED
            if (canPost) {
                manager.notify(thread.tag, thread.id, notification)
                // The binder can return before Android exposes the new card. Reserve its lane
                // across that gap so a burst of ordinary messages and mentions cannot bubble twice.
                if (notification.platformBubble != null) {
                    pendingBubblePosts[thread.bufferId] = BubblePost(thread, SystemClock.elapsedRealtime())
                }
            }
            return canPost
        }

        private data class OrdinaryPromotion(
            val style: NotificationCompat.MessagingStyle,
            val keys: List<NotificationMessageKey>,
            val dickordBatch: Boolean,
            val channel: String,
            val msgid: String?,
            val anchor: TimelineAnchor,
        )

        private suspend fun stageOrdinaryPromotion(
            buffer: RoomEntity,
            promoted: MessageEntity,
            readFloor: TimelineAnchor?,
            foolPolicy: MessageVisibilityPolicy,
            settings: Settings,
            identityRules: IrcIdentityRules,
            dickordEnabled: Boolean,
            preview: NotificationPreview,
        ): OrdinaryPromotion? {
            val ordinary = NotificationThreadKey(buffer.id, false)
            // A cached body is not proof that the user still has its notification.
            val active =
                manager.activeNotifications.firstOrNull {
                    it.tag == null && it.id == messageNotificationId(buffer.id)
                } ?: return null
            val promotedKey = NotificationMessageKey.from(promoted)
            val cached =
                synchronized(history) {
                    history[ordinary]?.let { style ->
                        style.messages.toList() to historyKeys[ordinary].orEmpty()
                    }
                }
            val cachedMatch = cached?.second?.any { it.matches(promotedKey) } == true
            val activeEvents =
                if (cachedMatch) {
                    emptyList()
                } else {
                    (active.notification.extras.getLongArray(EXTRA_NOTIFICATION_EVENT_IDS) ?: longArrayOf())
                        .map { db.messageDao().byCanonicalId(it) }
                }
            if (!cachedMatch && activeEvents.none { it?.id == promoted.id }) return null

            val dickordBatch =
                synchronized(history) { dickordBatches[ordinary] }
                    ?: (dickordEnabled && isDickordChannel(buffer.displayName))
            val style = chatStyle(preview, BufferType.CHANNEL, dickordChannelLabel(buffer.displayName, dickordBatch))
            val bodies = mutableListOf<NotificationBody>()
            val cachedRows =
                if (cachedMatch) {
                    cached.second.map { key ->
                        key.eventId?.let { db.messageDao().byCanonicalId(it) }?.also { row ->
                            check(db.bufferDao().canonicalId(row.bufferId) == buffer.id) { "Notification anchor belongs to another room" }
                        }
                    }
                } else {
                    activeEvents.forEach { event ->
                        event?.let {
                            check(db.bufferDao().canonicalId(it.bufferId) == buffer.id) { "Notification anchor belongs to another room" }
                        }
                    }
                    null
                }
            if (cachedMatch && cached.first.size == cached.second.size && cachedRows.orEmpty().all { it != null }) {
                cachedRows.orEmpty().forEachIndexed { index, event ->
                    val row = checkNotNull(event)
                    if (row.id != promoted.id && !row.suppressesNotifications && !row.alertsAsMention &&
                        !predatesMuteExpiry(row.id, buffer.notificationMuteUntil) &&
                        foolPolicy.allowsNotification(row, BufferType.CHANNEL) &&
                        (readFloor == null || TimelineAnchor(row.serverTime, row.id, row.timelineOrder) > readFloor)
                    ) {
                        val key = NotificationMessageKey.from(row)
                        if (bodies.none { it.key.matches(key) }) bodies += NotificationBody(key, cached.first[index])
                    }
                }
            } else {
                // Missing canonical identities cannot be classified from a displayed Person.
                // Rebuild only an ordinary row which is still posted and represented this event.
                val rows =
                    db
                        .messageDao()
                        .recentNotifiable(
                            buffer.id,
                            readFloor?.serverTime ?: Long.MIN_VALUE,
                            readFloor?.eventId ?: Long.MIN_VALUE,
                            promoted.id,
                            MAX_NOTIFICATION_MESSAGES,
                            false,
                        ).filter { foolPolicy.allowsNotification(it, BufferType.CHANNEL) }
                        .asReversed()
                rows.forEach { row ->
                    val key = NotificationMessageKey.from(row)
                    if (bodies.none { it.key.matches(key) }) bodies += NotificationBody(key)
                }
            }
            val keys = style.renderChatHistory(bodies, preview, buffer.networkId, dickordBatch, settings.avatarStyle, identityRules)
            val latest = keys.lastOrNull()
            return OrdinaryPromotion(
                style,
                keys,
                dickordBatch,
                active.notification.baseChannelId,
                latest?.msgid,
                latest?.anchor ?: TimelineAnchor(promoted.serverTime, 0L),
            )
        }

        private fun MessageVisibilityPolicy.allowsNotification(
            message: MessageEntity,
            type: BufferType,
        ): Boolean =
            message.kind != MessageKind.REDACTED &&
                if (type == BufferType.SERVER) {
                    !isFool(message)
                } else {
                    allowsNotification(message.senderAccount, message.normalizedActor, type == BufferType.QUERY, message.alertsAsMention)
                }

        private fun chatStyle(
            preview: NotificationPreview,
            type: BufferType,
            title: String,
        ): NotificationCompat.MessagingStyle =
            NotificationCompat
                .MessagingStyle(Person.Builder().setName(context.getString(R.string.notification_projection_you)).build())
                .setConversationTitle(preview.showIdentity { title } ?: context.getString(R.string.notification_projection_message))
                .setGroupConversation(type == BufferType.CHANNEL)

        private fun NotificationCompat.MessagingStyle.renderChatHistory(
            bodies: MutableList<NotificationBody>,
            preview: NotificationPreview,
            networkId: Long,
            dickordBatch: Boolean,
            avatarStyle: AvatarStyle,
            identityRules: IrcIdentityRules,
        ): List<NotificationMessageKey> {
            bodies.sortBy { it.key.anchor }
            val start = (bodies.size - MAX_NOTIFICATION_MESSAGES).coerceAtLeast(0)
            return (start until bodies.size).map { index ->
                val (key, cached) = bodies[index]
                if (cached != null && cached.timestamp == key.anchor.serverTime) {
                    addCachedChatMessage(preview, cached)
                } else {
                    addChatMessage(preview, key, networkId, dickordBatch, avatarStyle, identityRules)
                }
                key
            }
        }

        private fun NotificationCompat.MessagingStyle.addChatMessage(
            preview: NotificationPreview,
            key: NotificationMessageKey,
            networkId: Long,
            dickordBatch: Boolean,
            avatarStyle: AvatarStyle,
            identityRules: IrcIdentityRules,
        ) {
            val person =
                if (preview == NotificationPreview.GENERIC) {
                    Person.Builder().setName(context.getString(R.string.notification_projection_sender)).build()
                } else {
                    notificationPerson(networkId, key.sender, dickordNickLabel(key.sender, dickordBatch), avatarStyle, identityRules)
                }
            val text = if (preview == NotificationPreview.FULL) key.text else context.getString(R.string.notification_projection_message)
            addMessage(text, key.anchor.serverTime, person)
        }

        private fun NotificationCompat.MessagingStyle.addCachedChatMessage(
            preview: NotificationPreview,
            message: NotificationCompat.MessagingStyle.Message,
        ) {
            if (preview == NotificationPreview.FULL) {
                addMessage(message)
            } else {
                val person =
                    if (preview == NotificationPreview.GENERIC) {
                        Person.Builder().setName(context.getString(R.string.notification_projection_sender)).build()
                    } else {
                        message.person
                    }
                addMessage(context.getString(R.string.notification_projection_message), message.timestamp, person)
            }
        }

        private fun notificationPerson(
            networkId: Long,
            name: String,
            displayName: String,
            style: AvatarStyle,
            identityRules: IrcIdentityRules,
        ): Person =
            Person
                .Builder()
                .setName(displayName)
                .setKey("irc:$networkId:${identityRules.normalize(name)}")
                .setIcon(notificationAvatarIcon(context, name, style))
                .build()

        private suspend fun conversationNetwork(
            networkId: Long,
            preview: NotificationPreview,
        ): NetworkEntity? = if (preview == NotificationPreview.GENERIC) null else optionalMetadata { db.networkDao().byId(networkId) }

        private fun conversationShortcut(
            buffer: RoomEntity?,
            network: NetworkEntity?,
            preview: NotificationPreview,
            avatarStyle: AvatarStyle,
        ): String? {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || !canBubbleConversation(buffer, network, preview)) return null
            checkNotNull(buffer)
            val shortcuts = optionalMetadata { conversationShortcuts() } ?: return null
            val active by lazy { manager.activeNotifications }
            val watched = shortcutRooms.iterator()
            while (watched.hasNext()) {
                val (watchedId, job) = watched.next()
                if (shortcuts.none { it.id == watchedId } && active.none { it.notification.shortcutId == watchedId }) {
                    watched.remove()
                    job.cancel()
                }
            }
            return publishShortcut(buffer.id, buffer.displayName, network?.name?.takeIf { it.isNotBlank() }, avatarStyle, shortcuts)
                ?.also(::watchShortcutRoom)
        }

        private fun publishShortcut(
            roomId: Long,
            title: String,
            network: String?,
            avatarStyle: AvatarStyle,
            shortcuts: List<ShortcutInfoCompat>,
            retainedLabel: String? = null,
        ): String? {
            val id = "$CONVERSATION_SHORTCUT_PREFIX$roomId"
            val longLabel = retainedLabel ?: shortcutLongLabel(title, network)
            val shareRank = recentShareIds.indexOf(id)
            val shareTarget = shareRank >= 0
            val existing = shortcuts.find { it.id == id && it.isDynamic && it.isEnabled }
            if (existing?.shortLabel?.toString() == title && existing.longLabel?.toString() == longLabel &&
                (existing.categories?.contains(SHARE_CATEGORY) == true) == shareTarget &&
                (!shareTarget || context.isPublishedDirectShareTarget(roomId))
            ) {
                return id
            }

            val icon = notificationAvatarIcon(context, title, avatarStyle)
            // Launcher-excluded shortcuts on Android 13+ are AppSearch-only and cannot be
            // resolved by notification ranking. Only recent share targets get the share category.
            val shortcut =
                ShortcutInfoCompat
                    .Builder(context, id)
                    .setIsConversation()
                    .setCategories(setOf(if (shareTarget) SHARE_CATEGORY else NOTIFICATION_CATEGORY))
                    .setRank(if (shareTarget) shareRank else 4)
                    .setShortLabel(title)
                    .setLongLabel(longLabel)
                    .setIcon(icon)
                    .setPerson(
                        Person
                            .Builder()
                            .setName(title)
                            .setKey(id)
                            .setIcon(icon)
                            .build(),
                    ).setIntent(openBufferIntent(roomId, "motd://notification/conversation/$roomId".toUri()))
                    .build()
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
            val published =
                optionalMetadata {
                    val manager = context.getSystemService(ShortcutManager::class.java)
                    val native = shortcut.toShortcutInfo()
                    if (retainedLabel != null && manager.updateShortcuts(listOf(native))) {
                        true
                    } else {
                        manager.pushDynamicShortcut(native)
                        manager.dynamicShortcuts.any {
                            it.id == id && it.isEnabled &&
                                it.shortLabel?.toString() == title && it.longLabel?.toString() == longLabel &&
                                (SHARE_CATEGORY in it.categories.orEmpty()) == shareTarget
                        }
                    }
                }
            return id.takeIf { published == true }
        }

        @RequiresApi(Build.VERSION_CODES.R)
        private fun rankShareShortcuts(ids: List<String>) {
            if (ids.size < 2) return
            optionalMetadata {
                val manager = context.getSystemService(ShortcutManager::class.java)
                val published = manager.dynamicShortcuts
                if (ids.indices.all { index -> published.firstOrNull { it.id == ids[index] }?.rank == index }) {
                    return@optionalMetadata true
                }
                manager.updateShortcuts(
                    ids.map { id ->
                        ShortcutInfo
                            .Builder(context, id)
                            .setRank(0)
                            .setLongLived(true)
                            .build()
                    },
                )
            }
        }

        private fun conversationShortcuts(): List<ShortcutInfoCompat> =
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                emptyList()
            } else {
                ShortcutManagerCompat
                    .getShortcuts(
                        context,
                        ShortcutManagerCompat.FLAG_MATCH_DYNAMIC or
                            ShortcutManagerCompat.FLAG_MATCH_CACHED or ShortcutManagerCompat.FLAG_MATCH_PINNED,
                    ).filter { it.id.startsWith(CONVERSATION_SHORTCUT_PREFIX) }
            }

        private fun shortcutLongLabel(
            title: String,
            network: String?,
        ): String = network?.let { context.getString(R.string.notification_projection_shortcut_on_network, title, it) } ?: title

        private fun forgetConversationShortcuts(
            ids: List<String>,
            stopWatching: Boolean = true,
        ) {
            if (ids.isEmpty() || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
            if (stopWatching) ids.forEach { shortcutRooms.remove(it)?.cancel() }
            val label = context.getString(R.string.notification_projection_message)
            val shortcutManager = context.getSystemService(ShortcutManager::class.java)
            val pinned = shortcutManager.pinnedShortcuts.filter { it.id in ids }
            if (pinned.isNotEmpty()) {
                val sanitized =
                    pinned.map {
                        ShortcutInfoCompat
                            .Builder(context, it.id)
                            .setShortLabel(label)
                            .setLongLabel(label)
                            .setCategories(setOf(NOTIFICATION_CATEGORY))
                            .setIcon(IconCompat.createWithResource(context, R.drawable.ic_notification_motd))
                            .setPerson(
                                Person
                                    .Builder()
                                    .setName(label)
                                    .setKey(it.id)
                                    .build(),
                            ).setIntent(Intent(context, MainActivity::class.java).setAction(Intent.ACTION_MAIN))
                            .build()
                    }
                if (!ShortcutManagerCompat.updateShortcuts(context, sanitized)) {
                    sanitized.forEach { shortcut ->
                        optionalMetadata { shortcutManager.pushDynamicShortcut(shortcut.toShortcutInfo()) }
                    }
                }
                val remaining =
                    shortcutManager.pinnedShortcuts
                        .filter {
                            it.id in ids && (
                                it.shortLabel.toString() != label || it.longLabel.toString() != label ||
                                    SHARE_CATEGORY in it.categories.orEmpty()
                            )
                        }.map { it.id }
                if (remaining.isNotEmpty()) ShortcutManagerCompat.disableShortcuts(context, remaining, label)
            }
            ShortcutManagerCompat.removeDynamicShortcuts(context, ids)
            ShortcutManagerCompat.removeLongLivedShortcuts(context, ids)
        }

        private fun watchShortcutRoom(id: String) {
            val scope = applicationScope ?: return
            if (id in shortcutRooms) return
            val bufferId = id.removePrefix(CONVERSATION_SHORTCUT_PREFIX).toLongOrNull() ?: return
            val job =
                scope.launch(start = CoroutineStart.LAZY) {
                    val networkId = db.bufferDao().rawById(bufferId)?.networkId
                    val room =
                        networkId?.let {
                            combine(db.bufferDao().observe(bufferId), db.networkDao().observeById(it)) { room, network ->
                                room to network
                            }.first { (room, network) ->
                                room?.id != bufferId || !canBubbleConversation(room, network, NotificationPreview.IDENTITY)
                            }.first
                        }
                    synchronized(history) {
                        if (shortcutRooms[id] !== coroutineContext[Job]) return@synchronized
                        historyRevision++
                        if (room?.id != bufferId || room.dismissed || room.pendingCloseAt != null) {
                            clearThread(NotificationThreadKey(bufferId, false))
                            clearThread(NotificationThreadKey(bufferId, true))
                        } else {
                            conversationCards(bufferId).forEach {
                                clearThread(NotificationThreadKey(bufferId, it.tag == CHANNEL_MENTION_TAG))
                            }
                        }
                        forgetConversationShortcuts(listOf(id))
                    }
                }
            shortcutRooms[id] = job
            job.start()
        }

        private fun clearThread(
            thread: NotificationThreadKey,
            bubbleAnchor: Notification? = null,
        ) {
            history.remove(thread)
            historyKeys.remove(thread)
            dickordBatches.remove(thread)
            if (bubbleAnchor != null && postMessageNotification(thread, bubbleAnchor)) return
            if (pendingBubblePosts[thread.bufferId]?.thread == thread) pendingBubblePosts.remove(thread.bufferId)
            manager.cancel(thread.tag, thread.id)
        }

        private fun readBubbleAnchor(
            thread: NotificationThreadKey,
            active: Notification?,
            room: RoomEntity?,
            network: NetworkEntity?,
            preview: NotificationPreview,
        ): Notification? {
            // FLAG_BUBBLE is proof of a real bubble, not just a notification with metadata.
            // Keep its key and channel but discard all message bodies, event anchors and actions.
            if (active?.isBubble != true || active.extras.getString(EXTRA_PREVIEW) != preview.name ||
                !canBubbleConversation(room, network, preview)
            ) {
                return null
            }
            val metadata = NotificationCompat.BubbleMetadata.fromPlatform(active.platformBubble) ?: return null
            val intent = metadata.intent ?: return null
            val icon = metadata.icon ?: return null
            val suppressed =
                NotificationCompat.BubbleMetadata
                    .Builder(intent, icon)
                    .setDesiredHeight(metadata.desiredHeight)
                    .setSuppressNotification(true)
                    .build()
            return buildBubbleAnchor(thread, checkNotNull(room).type, active.channelId, active.baseChannelId, preview, suppressed)
        }

        internal suspend fun muteForOneHour(bufferId: Long) =
            withContext(NonCancellable) {
                synchronized(history) { pendingNotificationMutes.add(bufferId) }
                var initialCanonicalId = bufferId
                var canonicalId = bufferId
                try {
                    val dao = db.bufferDao()
                    initialCanonicalId = dao.canonicalId(bufferId) ?: return@withContext
                    if (initialCanonicalId != bufferId) synchronized(history) { pendingNotificationMutes.add(initialCanonicalId) }
                    val committed =
                        db.withTransaction {
                            canonicalId = dao.canonicalId(bufferId) ?: return@withTransaction false
                            if (canonicalId != bufferId && canonicalId != initialCanonicalId) {
                                synchronized(history) { pendingNotificationMutes.add(canonicalId) }
                            }
                            dao.extendNotificationMute(canonicalId, System.currentTimeMillis() + 60 * 60 * 1000L)
                            true
                        }
                    if (committed) {
                        synchronized(history) {
                            historyRevision++
                            clearThread(NotificationThreadKey(canonicalId, false))
                            clearThread(NotificationThreadKey(canonicalId, true))
                        }
                    }
                } finally {
                    synchronized(history) {
                        pendingNotificationMutes.remove(bufferId)
                        if (initialCanonicalId != bufferId) pendingNotificationMutes.remove(initialCanonicalId)
                        if (canonicalId != bufferId && canonicalId != initialCanonicalId) pendingNotificationMutes.remove(canonicalId)
                    }
                }
            }

        private suspend fun predatesMuteExpiry(
            eventId: Long,
            muteUntil: Long?,
        ): Boolean = muteUntil != null && (db.messageDao().firstObservedAt(eventId) ?: Long.MIN_VALUE) < muteUntil

        override suspend fun onMessageRedacted(
            bufferId: Long,
            messageId: Long,
        ) {
            val event = db.messageDao().byCanonicalId(messageId)
            val canonicalId = event?.id ?: messageId
            val ids = (db.canonicalTimelineDao().losingEventIds(canonicalId) + canonicalId).toSet()
            synchronized(history) {
                historyRevision++
                historyKeys
                    .filter { (thread, keys) ->
                        keys.any { it.eventId in ids || (thread.bufferId == bufferId && event?.msgid != null && it.msgid == event.msgid) }
                    }.keys
                    .forEach(::clearThread)
                manager.activeNotifications
                    .filter { row ->
                        row.notification.baseChannelId in MESSAGE_CHANNELS &&
                            row.notification.extras
                                .getLongArray(EXTRA_NOTIFICATION_EVENT_IDS)
                                ?.any { it in ids } == true
                    }.forEach { manager.cancel(it.tag, it.id) }
            }
        }

        private suspend fun retireInvalidCanonicalCards() {
            val dao = db.messageDao()
            val ids = mutableSetOf<Long>()
            val mentionIds = mutableSetOf<Long>()
            for (entry in manager.activeNotifications) {
                val channel = entry.notification.baseChannelId
                if (channel !in MESSAGE_CHANNELS) continue
                val eventIds = entry.notification.extras.getLongArray(EXTRA_NOTIFICATION_EVENT_IDS) ?: continue
                for (eventId in eventIds) {
                    ids += eventId
                    if (channel == CHANNEL_MENTIONS) mentionIds += eventId
                }
            }
            val mentionRooms = mutableSetOf<Long>()
            val suppressedRooms = mutableSetOf<Long>()
            val checkedRooms = mutableSetOf<Long>()
            for (id in ids) {
                val event = dao.byCanonicalId(id) ?: continue
                if (checkedRooms.add(event.bufferId) && db.bufferDao().observeById(event.bufferId)?.notificationMuteUntil != null) {
                    suppressedRooms += event.bufferId
                }
                if (event.kind == MessageKind.REDACTED) {
                    onMessageRedacted(event.bufferId, event.id)
                } else if (event.suppressesNotifications) {
                    suppressedRooms += event.bufferId
                } else if (id in mentionIds) {
                    mentionRooms += event.bufferId
                }
            }
            suppressedRooms.forEach { onNotificationSuppressed(it) }
            mentionRooms.forEach { onMentionAlertChanged(it) }
        }

        override suspend fun onRead(
            bufferId: Long,
            anchor: TimelineAnchor,
        ) {
            // Invalidate a staged post even when it has not published any tracked IDs yet.
            synchronized(history) { historyRevision++ }
            for (thread in listOf(NotificationThreadKey(bufferId, false), NotificationThreadKey(bufferId, true))) {
                while (true) {
                    val (revision, inMemoryIds) =
                        synchronized(history) {
                            historyRevision to historyKeys[thread].orEmpty().mapNotNull { it.eventId }
                        }
                    val active = optionalMetadata { manager.activeNotifications.firstOrNull { it.id == thread.id && it.tag == thread.tag } }
                    val activeIds =
                        active
                            ?.notification
                            ?.extras
                            ?.getLongArray(EXTRA_NOTIFICATION_EVENT_IDS)
                            ?.toList()
                            .orEmpty()
                    val trackedIds = (inMemoryIds + activeIds).distinct()
                    if (trackedIds.isEmpty()) break
                    val latest = resolveLatestNotificationAnchor(db, bufferId, trackedIds)
                    val wasBubble = active?.notification?.isBubble == true
                    if (latest == null && !wasBubble) break
                    if (latest != null && !readMarkerCoversNotification(anchor, latest)) break
                    val room =
                        if (wasBubble && latest != null &&
                            activeIds.all { id ->
                                db.messageDao().byCanonicalId(id)?.let { it.kind != MessageKind.REDACTED && !it.suppressesNotifications } == true
                            }
                        ) {
                            db.bufferDao().rawById(bufferId)
                        } else {
                            null
                        }
                    val preview = if (room != null) readPreview() else NotificationPreview.GENERIC
                    val network = room?.let { conversationNetwork(it.networkId, preview) }
                    val cleared =
                        synchronized(history) {
                            if (historyRevision != revision) {
                                false
                            } else {
                                historyRevision++
                                val keepBubble =
                                    if (room != null && (currentPreview == null || preview == currentPreview)) {
                                        conversationCards(bufferId).firstOrNull { it.tag == thread.tag && it.postTime == active?.postTime }
                                    } else {
                                        null
                                    }
                                clearThread(thread, readBubbleAnchor(thread, keepBubble?.notification, room, network, preview))
                                true
                            }
                        }
                    if (!cleared) continue
                    diagnostics.record("notifications", "message_notification_cleared") {
                        mapOf(
                            "buffer_id" to bufferId,
                            "up_to_time" to anchor.serverTime,
                            "up_to_event_id" to anchor.eventId,
                        )
                    }
                    break
                }
            }
        }

        override suspend fun onRoomsMerged(
            winnerId: Long,
            loserId: Long,
        ) {
            synchronized(history) {
                historyRevision++
                pruneAlertWindows(SystemClock.elapsedRealtime())
                val loserTime = lastEligiblePost.remove(loserId)
                val winnerTime = lastEligiblePost[winnerId]
                if (loserTime != null && (winnerTime == null || loserTime > winnerTime)) {
                    recordEligiblePost(winnerId, loserTime)
                }
                if (alertWindowBoot != null) alertWindowPrefs.edit { remove("buffer:$loserId") }
                clearThread(NotificationThreadKey(loserId, false))
                clearThread(NotificationThreadKey(loserId, true))
                forgetConversationShortcuts(listOf("$CONVERSATION_SHORTCUT_PREFIX$loserId"))
            }
            onNotificationSuppressed(winnerId)
            onMentionAlertChanged(winnerId)
            diagnostics.record("notifications", "room_notification_retired") {
                mapOf("winner_id" to winnerId, "loser_id" to loserId)
            }
        }

        override suspend fun onMentionAlertChanged(bufferId: Long) {
            synchronized(history) { historyRevision++ }
            val room = db.bufferDao().observeById(bufferId) ?: return
            reconcileMessageCard(NotificationThreadKey(bufferId, room.type == BufferType.CHANNEL), suppressionOnly = false)
        }

        override suspend fun onNotificationSuppressed(bufferId: Long) {
            synchronized(history) { historyRevision++ }
            reconcileMessageCard(NotificationThreadKey(bufferId, false), suppressionOnly = true)
            reconcileMessageCard(NotificationThreadKey(bufferId, true), suppressionOnly = true)
        }

        private suspend fun reconcileMessageCard(
            thread: NotificationThreadKey,
            suppressionOnly: Boolean,
        ) {
            val bufferId = thread.bufferId
            while (true) {
                val (preview, revision) = previewSnapshot()
                val room =
                    db
                        .bufferDao()
                        .observeById(bufferId)
                        ?.takeIf { it.id == bufferId && (it.type != BufferType.SERVER || it.notificationMuteUntil != null) } ?: return
                if (thread.channelMentions && room.type != BufferType.CHANNEL) return
                val tag = if (thread.channelMentions) CHANNEL_MENTION_TAG else null
                val active =
                    manager.activeNotifications.firstOrNull {
                        it.id == messageNotificationId(bufferId) && it.tag == tag &&
                            (
                                it.notification.baseChannelId == CHANNEL_MENTIONS ||
                                    (suppressionOnly && it.notification.baseChannelId == CHANNEL_MESSAGES)
                            )
                    } ?: return
                val ids = active.notification.extras.getLongArray(EXTRA_NOTIFICATION_EVENT_IDS) ?: return
                val messages = db.messageDao()
                val muteUntil = room.notificationMuteUntil
                val muted = muteUntil != null && System.currentTimeMillis() < muteUntil
                var removedByMute = muted
                val rows =
                    ids.map { id ->
                        messages.byCanonicalId(id)?.takeIf { row ->
                            if (muted || predatesMuteExpiry(row.id, muteUntil)) {
                                removedByMute = true
                                false
                            } else {
                                row.bufferId == bufferId && row.kind != MessageKind.REDACTED
                            }
                        }
                    }
                val projected =
                    if (thread.channelMentions) {
                        null
                    } else {
                        val channelEventId = active.notification.extras.getLong(EXTRA_NOTIFICATION_CHANNEL_EVENT_ID)
                        rows.getOrNull(ids.indexOf(channelEventId))
                            ?: rows.filterNotNull().maxByOrNull { TimelineAnchor(it.serverTime, it.id, it.timelineOrder) }
                    }
                val needsRebuild =
                    if (suppressionOnly) {
                        rows.any { it?.suppressesNotifications == true }
                    } else {
                        rows.any { it != null && (!it.eligibleIn(room) || (thread.channelMentions && !it.alertsAsMention)) } ||
                            (!thread.channelMentions && projected?.alertsAsMention == false)
                    }
                if (!needsRebuild && !removedByMute) return

                fun cardStillActive(): Boolean = manager.activeNotifications.any { it.id == active.id && it.tag == active.tag && it.postTime == active.postTime }

                val settings =
                    try {
                        settingsRepository.settings.first()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        if (suppressionOnly) Settings() else null
                    }
                val identityRules = db.networkIdentityDao().byNetwork(room.networkId)?.identityRules ?: IrcIdentityRules()
                val policy = settings?.let { MessageVisibilityPolicy(MessageVisibilitySpec.from(it), identityRules, room.networkId) }
                val remaining =
                    if (policy == null) {
                        emptyList()
                    } else {
                        val readAnchor = effectiveLocalReadAnchor(room)
                        rows
                            .filterNotNull()
                            .filter { row ->
                                if (suppressionOnly) {
                                    !row.suppressesNotifications
                                } else {
                                    row.eligibleIn(room) &&
                                        (!thread.channelMentions || row.alertsAsMention) &&
                                        (readAnchor == null || TimelineAnchor(row.serverTime, row.id, row.timelineOrder) > readAnchor) &&
                                        policy.allowsNotification(row, room.type)
                                }
                            }.distinctBy { it.id }
                    }
                if (remaining.isEmpty()) {
                    val cleared =
                        commitPreview(preview, revision) {
                            if (bufferId in pendingNotificationMutes) return
                            if (cardStillActive()) {
                                historyRevision++
                                clearThread(thread)
                            }
                        }
                    if (cleared != null) return
                    continue
                }

                val avatarStyle = checkNotNull(settings).avatarStyle
                val dickordBatch =
                    synchronized(history) { dickordBatches[thread] }
                        ?: (dickordLabsPrefs.enabled.first() && isDickordChannel(room.displayName))
                val title = if (thread.channelMentions) room.ircTarget else dickordChannelLabel(room.displayName, dickordBatch)
                val style = chatStyle(preview, room.type, title)
                val bodies = remaining.mapTo(mutableListOf()) { NotificationBody(NotificationMessageKey.from(it)) }
                val keys = style.renderChatHistory(bodies, preview, room.networkId, dickordBatch, avatarStyle, identityRules)
                val latest = keys.last()
                val projection = remaining.firstOrNull { it.id == projected?.id } ?: remaining.first { it.id == latest.eventId }
                val channel =
                    if (thread.channelMentions || (room.type == BufferType.QUERY && projection.alertsAsMention)) {
                        CHANNEL_MENTIONS
                    } else {
                        CHANNEL_MESSAGES
                    }
                val networkEntity = conversationNetwork(room.networkId, preview)
                val network = networkEntity?.name?.takeIf { it.isNotBlank() }
                if (readPreview() != preview) continue
                val committed =
                    commitPreview(preview, revision) {
                        if (bufferId in pendingNotificationMutes) return
                        if (!cardStillActive()) {
                            return@commitPreview false
                        }
                        val shortcut = conversationShortcut(room, networkEntity, preview, avatarStyle)
                        val holder = shortcut?.let { bubbleHolder(bufferId) }
                        val owner = holder?.let { thread.copy(channelMentions = it.tag == CHANNEL_MENTION_TAG) } ?: pendingBubbleThread(bufferId)
                        val bubble =
                            if (shortcut != null && (owner == null || owner == thread)) {
                                bubbleMetadata(room, avatarStyle, holder?.notification)
                            } else {
                                null
                            }
                        val replacement =
                            buildMessageNotification(
                                thread,
                                room.type,
                                channel,
                                style,
                                keys.mapNotNull { it.eventId }.toLongArray(),
                                latest.msgid,
                                latest.anchor.serverTime,
                                latest.eventId,
                                preview,
                                network,
                                shortcut,
                                silent = true,
                                channelEventId = projection.id.takeIf { room.type == BufferType.QUERY && projection.alertsAsMention },
                                bubble = bubble,
                            )
                        historyRevision++
                        history[thread] = style
                        historyKeys[thread] = keys
                        dickordBatches[thread] = dickordBatch
                        if (channel != active.notification.baseChannelId && (!active.notification.isBubble || bubble == null)) {
                            manager.cancel(active.tag, active.id)
                        }
                        postMessageNotification(thread, replacement).also { posted ->
                            if (!posted) clearThread(thread)
                        }
                    }
                if (committed != null) return
            }
        }

        private fun MessageEntity.eligibleIn(room: RoomEntity): Boolean = !isSelf && !failed && !suppressesNotifications && notificationEligible && (!room.muted || notificationWatched)

        override suspend fun onInvitation(
            networkId: Long,
            bufferId: Long,
            messageId: Long,
        ) = postInvitation(networkId, bufferId, messageId, silent = false)

        override suspend fun onRecoveredInvitation(
            networkId: Long,
            bufferId: Long,
            messageId: Long,
        ) = postInvitation(networkId, bufferId, messageId, silent = true)

        private suspend fun postInvitation(
            networkId: Long,
            bufferId: Long,
            messageId: Long,
            silent: Boolean,
        ) {
            val message = db.messageDao().byCanonicalId(messageId) ?: return
            val buffer = db.bufferDao().observeById(bufferId) ?: return
            postAuxiliary(invitationNotificationId(message.id), networkId) { preview, network ->
                val destination = "motd://notification/invitation/${message.id}"
                val contentIntent = openBufferPendingIntent(buffer.id, "$destination/open", message)
                val dismissIntent =
                    PendingIntent.getBroadcast(
                        context,
                        0,
                        Intent(context, InviteReceiver::class.java)
                            .setAction(InviteReceiver.ACTION_DISMISS)
                            .setData("$destination/dismiss".toUri())
                            .putExtra(InviteReceiver.EXTRA_MESSAGE_ID, message.id),
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                    )
                val joinIntent =
                    PendingIntent.getActivity(
                        context,
                        0,
                        openBufferIntent(buffer.id, "$destination/join".toUri(), message)
                            .setAction(ACTION_ACCEPT_INVITE)
                            .putExtra(EXTRA_INVITE_MESSAGE_ID, message.id),
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                    )
                val title =
                    preview.showIdentity { context.getString(R.string.notification_projection_invitation_to, buffer.displayName) }
                        ?: context.getString(R.string.notification_projection_invitation)
                previewBuilder(CHANNEL_INVITATIONS, preview, R.string.notification_projection_invitation)
                    .setContentTitle(title)
                    .setContentText(
                        if (preview == NotificationPreview.IDENTITY) {
                            context.getString(R.string.notification_projection_invitation_from, message.sender)
                        } else {
                            null
                        },
                    ).setSubText(network)
                    .previewBody(preview) {
                        val payload = InvitePayloadV1.decode(message.eventPayload)
                        context.getString(
                            R.string.system_invitation_body,
                            message.sender.ifBlank { context.getString(R.string.system_invitation_unknown_sender) },
                            payload?.channel ?: buffer.displayName,
                        )
                    }.setContentIntent(contentIntent)
                    .setDeleteIntent(dismissIntent)
                    .setSilent(silent)
                    .setAutoCancel(true)
                    .addAction(android.R.drawable.ic_menu_add, context.getString(R.string.notification_projection_join), joinIntent)
                    .addAction(android.R.drawable.ic_menu_close_clear_cancel, context.getString(R.string.notification_projection_dismiss), dismissIntent)
                    .build()
            }
        }

        suspend fun watchEnded(bufferId: Long) {
            val buffer = db.bufferDao().observeById(bufferId) ?: return
            postAuxiliary(watchEndedNotificationId(buffer.id), buffer.networkId) { preview, network ->
                val text =
                    preview.showIdentity { context.getString(R.string.notification_watch_ended, buffer.displayName) }
                        ?: context.getString(R.string.notification_projection_watch_ended)
                previewBuilder(CHANNEL_MESSAGES, preview, R.string.notification_watch_ended_title)
                    .setContentTitle(context.getString(R.string.notification_watch_ended_title))
                    .setContentText(text)
                    .setSubText(network)
                    .setContentIntent(openBufferPendingIntent(buffer.id, "motd://notification/watch/${buffer.id}"))
                    .setLocalOnly(true)
                    .setSilent(true)
                    .setAutoCancel(true)
                    .build()
            }
        }

        override suspend fun onInvitationResolved(messageId: Long) {
            val dao = db.canonicalTimelineDao()
            val canonicalId = dao.canonicalEventId(messageId)
            val ids = dao.losingEventIds(canonicalId) + canonicalId
            synchronized(history) {
                manager.activeNotifications
                    .filter { row ->
                        if (row.notification.channelId != CHANNEL_INVITATIONS) return@filter false
                        val legacy = row.notification.extras.getString(EXTRA_PREVIEW) == null
                        ids.any { id -> row.id == if (legacy) legacyInvitationNotificationId(id) else invitationNotificationId(id) }
                    }.forEach { manager.cancel(it.tag, it.id) }
            }
        }

        override suspend fun onDccTransferOffer(
            networkId: Long,
            bufferId: Long,
            messageId: Long,
            silent: Boolean,
        ) {
            val message = db.messageDao().byCanonicalId(messageId) ?: return
            val buffer = db.bufferDao().observeById(bufferId) ?: return
            val foreground = foregroundBufferTracker.foregroundBufferId.value == buffer.id
            val incomingAnchor = TimelineAnchor(message.serverTime, message.id, message.timelineOrder)
            val alreadyRead = effectiveLocalReadAnchor(buffer)?.let { incomingAnchor <= it } == true
            if (foreground || buffer.muted || alreadyRead) return
            val transfer = message.eventKey?.let { db.dccTransferDao().byOfferKey(networkId, it) }

            val canPost =
                postAuxiliary(transferNotificationId(message.id), networkId) { preview, network ->
                    val contentIntent = openBufferPendingIntent(buffer.id, "motd://notification/transfer/${message.id}", message)
                    val title =
                        preview.showIdentity { context.getString(R.string.notification_projection_offer_from, message.sender) }
                            ?: context.getString(R.string.notification_projection_offer)
                    previewBuilder(CHANNEL_TRANSFERS, preview, R.string.notification_projection_offer)
                        .setContentTitle(title)
                        .setSubText(network)
                        .previewBody(preview) {
                            when {
                                transfer == null -> {
                                    message.text
                                }

                                transfer.sizeBytes == null -> {
                                    context.getString(R.string.system_transfer_offer_body, transfer.displayFilename)
                                }

                                else -> {
                                    context.getString(
                                        R.string.system_transfer_offer_body_with_size,
                                        transfer.displayFilename,
                                        transferSize(transfer.sizeBytes),
                                    )
                                }
                            }
                        }.setCategory(NotificationCompat.CATEGORY_STATUS)
                        .setSilent(silent)
                        .setAutoCancel(true)
                        .setContentIntent(contentIntent)
                        .addAction(android.R.drawable.ic_menu_save, context.getString(R.string.notification_projection_open_to_save), contentIntent)
                        .build()
                }
            diagnostics.record("notifications", "dcc_transfer_post_finished") {
                mapOf(
                    "network_id" to networkId,
                    "buffer_id" to bufferId,
                    "event_id" to message.id,
                    "permission" to canPost,
                )
            }
        }

        private fun transferSize(bytes: Long): String =
            when {
                bytes < 1024L -> context.getString(R.string.system_transfer_size_bytes, bytes)
                bytes < 1024L * 1024 -> context.getString(R.string.system_transfer_size_kib, bytes / 1024)
                bytes < 1024L * 1024 * 1024 -> context.getString(R.string.system_transfer_size_mib, bytes / (1024L * 1024))
                else -> context.getString(R.string.system_transfer_size_gib, bytes / (1024L * 1024 * 1024))
            }

        private inline fun NotificationCompat.Builder.previewBody(
            preview: NotificationPreview,
            body: () -> String,
        ): NotificationCompat.Builder {
            if (preview == NotificationPreview.FULL) {
                val text = body()
                setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
            }
            return this
        }

        private suspend fun postAuxiliary(
            id: Int,
            networkId: Long?,
            build: (NotificationPreview, String?) -> Notification,
        ): Boolean {
            while (true) {
                val (preview, revision) = previewSnapshot()
                val network = networkId?.let { networkLabel(it, preview) }
                if (networkId != null && preview != NotificationPreview.GENERIC && readPreview() != preview) continue
                val posted =
                    commitPreview(preview, revision) {
                        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU ||
                            androidx.core.content.ContextCompat.checkSelfPermission(
                                context,
                                android.Manifest.permission.POST_NOTIFICATIONS,
                            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                        ) {
                            manager.notify(id, build(preview, network))
                            true
                        } else {
                            false
                        }
                    }
                if (posted != null) return posted
            }
        }

        private fun openBufferIntent(
            bufferId: Long,
            destination: Uri,
            message: MessageEntity? = null,
        ): Intent =
            Intent(context, MainActivity::class.java)
                .setAction(ACTION_OPEN_BUFFER)
                .setData(destination)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra(EXTRA_BUFFER_ID, bufferId)
                .apply {
                    if (message != null) {
                        putExtra(EXTRA_JUMP_MSGID, message.msgid)
                        putExtra(EXTRA_JUMP_TIME, message.serverTime)
                        putExtra(EXTRA_EVENT_ID, message.id)
                    }
                }

        private fun openBufferPendingIntent(
            bufferId: Long,
            destination: String,
            message: MessageEntity? = null,
        ): PendingIntent =
            PendingIntent.getActivity(
                context,
                0,
                openBufferIntent(bufferId, destination.toUri(), message),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )

        // -- failed notification replies --

        /** A pre-persistence rejection can safely offer a text-based manual retry. */
        suspend fun onReplyFailed(
            bufferId: Long,
            text: String,
            reason: SendRejectionReason,
        ) = postReplyFailure(bufferId, text, context.getString(sendRejectionText(reason)), allowRetry = true)

        /** Durable rows may already have reached the server; require review instead of resending text. */
        suspend fun onReplyDeliveryUncertain(
            bufferId: Long,
            text: String,
        ) = postReplyFailure(
            bufferId,
            text,
            context.getString(R.string.notification_projection_send_unknown_explanation),
            allowRetry = false,
        )

        private suspend fun postReplyFailure(
            bufferId: Long,
            text: String,
            explanation: String,
            allowRetry: Boolean,
        ) {
            val buffer = optionalMetadata { db.bufferDao().observeById(bufferId) }
            val canPost =
                postAuxiliary(sendFailureNotificationId(bufferId), buffer?.networkId) { preview, network ->
                    val genericTitle =
                        if (allowRetry) R.string.notification_projection_send_failed else R.string.notification_projection_send_unknown
                    val title =
                        preview.showIdentity {
                            if (allowRetry) {
                                buffer?.displayName?.let { context.getString(R.string.notification_projection_send_failed_to, it) }
                            } else {
                                null
                            }
                        } ?: context.getString(genericTitle)
                    val destination = "motd://notification/send-failure/$bufferId"
                    val notification =
                        previewBuilder(CHANNEL_SEND_FAILURES, preview, genericTitle)
                            .setContentTitle(title)
                            .setSubText(network)
                            .setContentText(explanation)
                            .previewBody(preview) { "$explanation\n$text" }
                            .setCategory(NotificationCompat.CATEGORY_ERROR)
                            .setLocalOnly(true)
                            .setAutoCancel(true)
                            .setContentIntent(openBufferPendingIntent(bufferId, "$destination/open"))
                    if (allowRetry) {
                        notification.extras.putBoolean(EXTRA_SERVICE_ACTIONS, true)
                        val retryIntent =
                            PendingIntent.getService(
                                context,
                                0,
                                Intent(context, NotificationActionService::class.java)
                                    .setAction(NotificationActionService.ACTION_RETRY_REPLY)
                                    .setData("$destination/retry".toUri())
                                    .putExtra(NotificationActionService.EXTRA_BUFFER_ID, bufferId)
                                    .putExtra(NotificationActionService.EXTRA_REPLY_TEXT, text),
                                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                            )
                        notification.addAction(
                            NotificationCompat.Action
                                .Builder(android.R.drawable.ic_menu_send, context.getString(R.string.notification_projection_retry), retryIntent)
                                .setAuthenticationRequired(true)
                                .build(),
                        )
                    }
                    notification.build()
                }
            diagnostics.record("notifications", "reply_failure_post_finished") {
                mapOf(
                    "buffer_id" to bufferId,
                    "allow_retry" to allowRetry,
                    "body_fp" to diagnostics.fingerprint(text),
                    "permission" to canPost,
                )
            }
        }

        /** Retire the failure notice once the same text is accepted on the wire. */
        fun onReplyFailureResolved(bufferId: Long) {
            manager.cancel(sendFailureNotificationId(bufferId))
        }

        private suspend fun effectiveLocalReadAnchor(buffer: RoomEntity): TimelineAnchor? {
            val local =
                buffer.localReadAnchorTime?.let { serverTime ->
                    val eventId = buffer.localReadAnchorEventId ?: 0L
                    val event = db.messageDao().byCanonicalId(eventId)
                    TimelineAnchor(serverTime, event?.id ?: eventId, event?.timelineOrder ?: eventId)
                }
            val mute =
                buffer.localUnreadFloorTime?.let { serverTime ->
                    TimelineAnchor(serverTime, Long.MAX_VALUE, Long.MAX_VALUE)
                }
            return listOfNotNull(local, mute).maxOrNull()
        }

        companion object {
            internal const val CHANNEL_STATUS = "status"
            const val CHANNEL_MESSAGES = "messages"
            const val CHANNEL_MENTIONS = "mentions"
            const val CHANNEL_INVITATIONS = "invitations"
            const val CHANNEL_TRANSFERS = "transfers"
            const val CHANNEL_SEND_FAILURES = "send_failures"

            @OptIn(UnstableApi::class)
            internal fun updateChannelNames(
                context: Context,
                createMissing: Boolean = false,
            ) {
                val manager = context.getSystemService(NotificationManager::class.java) ?: return

                fun label(
                    id: String,
                    @StringRes nameRes: Int,
                    importance: Int? = NotificationManager.IMPORTANCE_HIGH,
                ) {
                    val name = context.getString(nameRes)
                    val existing = manager.getNotificationChannel(id)
                    if (existing != null) {
                        if (existing.name.toString() != name) {
                            // Resubmit the actual channel so a rename cannot reset its options.
                            existing.name = name
                            manager.createNotificationChannel(existing)
                        }
                    } else if (createMissing && importance != null) {
                        manager.createNotificationChannel(
                            NotificationChannel(id, name, importance).apply { if (id == CHANNEL_STATUS) setShowBadge(false) },
                        )
                    }
                }

                label(CHANNEL_STATUS, R.string.connection_notification_channel, NotificationManager.IMPORTANCE_LOW)
                label(CHANNEL_MESSAGES, R.string.system_channel_messages)
                label(CHANNEL_MENTIONS, R.string.system_channel_mentions)
                label(CHANNEL_INVITATIONS, R.string.system_channel_invitations)
                label(CHANNEL_TRANSFERS, R.string.system_channel_transfers)
                label(CHANNEL_SEND_FAILURES, R.string.system_channel_send_failures)
                label(DefaultMediaNotificationProvider.DEFAULT_CHANNEL_ID, R.string.system_channel_playback, importance = null)
            }

            private const val CHANNEL_MENTION_TAG = "channel_mentions"
            private const val MAX_NOTIFICATION_MESSAGES = 25
            private const val BUBBLE_CONFIRMATION_MS = 1_000L
            private const val BUBBLE_CONFIRMATION_INTERVAL_MS = 50L
            private const val EXTRA_BUBBLE_OPEN_TOKEN = "motd.bubbleOpenToken"
            private const val ALERT_QUIET_WINDOW_MS = 30_000L
            private const val PREVIEW_RETRY_MS = 1_000L
            private val MESSAGE_CHANNELS = setOf(CHANNEL_MESSAGES, CHANNEL_MENTIONS)
            private val RESETTABLE_CHANNELS =
                setOf(
                    CHANNEL_MESSAGES,
                    CHANNEL_MENTIONS,
                    CHANNEL_INVITATIONS,
                    CHANNEL_TRANSFERS,
                    CHANNEL_SEND_FAILURES,
                )
            private const val V10_NOTIFICATION_RESET = "v10_notification_reset"
            private const val EXTRA_MESSAGE_CHANNEL = "motd.messageChannel"
            private const val MAX_RECOVERY_NOTIFICATIONS = 200

            /** Recovery only re-presents events this close to the newest stored one; older ones are stale. */
            private const val RECOVERY_WINDOW_MS = 48L * 60 * 60 * 1000

            /** ...and never looks past this many of the newest events, however busy the last 48h were. */
            private const val RECOVERY_SCAN_ROWS = 5_000

            // Deep-link extras carried by a message notification's content intent (tap → open + jump).
            const val ACTION_OPEN_BUFFER = "io.github.trevarj.motd.OPEN_BUFFER"
            const val ACTION_ACCEPT_INVITE = "io.github.trevarj.motd.ACCEPT_INVITE"
            const val EXTRA_BUFFER_ID = "notif_buffer_id"
            const val EXTRA_JUMP_MSGID = "notif_jump_msgid"
            const val EXTRA_JUMP_TIME = "notif_jump_time"
            const val EXTRA_EVENT_ID = "notif_event_id"
            const val EXTRA_INVITE_MESSAGE_ID = "notif_invite_message_id"

            /**
             * Message notifications are keyed by buffer, and a raw `bufferId.toInt()` collided with
             * [IrcForegroundService.STATUS_ID]: the conversation that happens to own buffer id 1
             * overwrote and then cancelled the pinned foreground-service notification. Namespace the id
             * like the invitation/transfer ids so it can never alias the status id or either of those
             * ranges (invitations occupy `0x40000000..0x4fffffff`, transfers `0x50000000..0x5fffffff`).
             */
            internal fun messageNotificationId(bufferId: Long): Int = MESSAGE_ID_NAMESPACE or (bufferId xor (bufferId ushr 32)).toInt().and(0x0fffffff)

            /** True only for ids minted by [messageNotificationId]; used to retire legacy raw ids. */
            internal fun isMessageNotificationId(id: Int): Boolean = (id and NAMESPACE_MASK) == MESSAGE_ID_NAMESPACE

            internal fun invitationNotificationId(messageId: Long): Int = INVITATION_ID_NAMESPACE or (messageId xor (messageId ushr 32)).toInt().and(0x0fffffff)

            private fun legacyInvitationNotificationId(messageId: Long): Int = INVITATION_ID_NAMESPACE or (messageId xor (messageId ushr 32)).toInt().and(0x3fffffff)

            internal fun transferNotificationId(messageId: Long): Int = 0x50000000 or (messageId xor (messageId ushr 32)).toInt().and(0x0fffffff)

            /** Failure notices are keyed by buffer too, and must not alias any other range. */
            internal fun sendFailureNotificationId(bufferId: Long): Int = 0x20000000 or (bufferId xor (bufferId ushr 32)).toInt().and(0x0fffffff)

            internal fun watchEndedNotificationId(bufferId: Long): Int = WATCH_ENDED_NAMESPACE or (bufferId xor (bufferId ushr 32)).toInt().and(0x0fffffff)

            private fun isWatchEndedNotificationId(id: Int): Boolean = (id and NAMESPACE_MASK) == WATCH_ENDED_NAMESPACE

            private const val MESSAGE_ID_NAMESPACE = 0x10000000
            private const val NAMESPACE_MASK = -0x10000000 // 0xf0000000
            private const val WATCH_ENDED_NAMESPACE = 0x30000000
            private const val INVITATION_ID_NAMESPACE = 0x40000000
            private const val TEST_ALERT_TAG = "local_test_alert"
            private const val TEST_ALERT_ID = 0x60000001

            private fun isTestAlert(
                tag: String?,
                id: Int,
            ): Boolean = tag == TEST_ALERT_TAG && id == TEST_ALERT_ID
        }
    }

private fun sendRejectionText(reason: SendRejectionReason): Int =
    when (reason) {
        SendRejectionReason.POSTING_TERMS_REQUIRED -> R.string.posting_terms_required

        SendRejectionReason.NOT_IN_CHANNEL -> R.string.chat_not_in_channel

        SendRejectionReason.CONNECTION_UNAVAILABLE -> R.string.notification_projection_send_no_connection

        SendRejectionReason.BUFFER_NOT_FOUND -> R.string.notification_projection_send_no_chat

        SendRejectionReason.UNSUPPORTED_BUFFER -> R.string.notification_projection_send_unsupported

        SendRejectionReason.INVALID_CONTENT,
        SendRejectionReason.EVENT_NOT_RETRYABLE,
        SendRejectionReason.PERSISTENCE_FAILED,
        -> R.string.chat_send_rejected
    }

private data class NotificationBody(
    val key: NotificationMessageKey,
    val cached: NotificationCompat.MessagingStyle.Message? = null,
)

/** Stable identity for one notification entry, independent of live/push delivery provenance. */
private data class NotificationMessageKey(
    val anchor: TimelineAnchor,
    val msgid: String?,
    val sender: String,
    val text: String,
) {
    val eventId: Long?
        get() = anchor.eventId.takeUnless { it == 0L }

    /**
     * Prefer durable identity when both deliveries carry it. When either side is the original
     * msgid-less transport line, use the stable fingerprint so a later identity promotion aliases
     * the already-notified body. Two different non-null msgids remain distinct even if a sender
     * sends identical text in the same millisecond.
     */
    fun matches(other: NotificationMessageKey): Boolean =
        if (anchor.eventId != 0L && other.anchor.eventId != 0L) {
            anchor.eventId == other.anchor.eventId
        } else if (msgid != null && other.msgid != null) {
            msgid == other.msgid
        } else {
            anchor.serverTime == other.anchor.serverTime && sender == other.sender && text == other.text
        }

    fun withDurableIdentityFrom(other: NotificationMessageKey): NotificationMessageKey =
        copy(
            anchor = if (anchor.eventId == 0L && other.anchor.eventId != 0L) other.anchor else anchor,
            msgid = msgid ?: other.msgid,
        )

    companion object {
        fun from(message: IrcEvent.ChatMessage): NotificationMessageKey =
            NotificationMessageKey(
                anchor = TimelineAnchor(message.ctx.serverTime, 0L),
                msgid = message.ctx.msgid,
                sender = message.source.nick,
                text = message.text,
            )

        fun from(message: MessageEntity): NotificationMessageKey =
            NotificationMessageKey(
                anchor = TimelineAnchor(message.serverTime, message.id, message.timelineOrder),
                msgid = message.msgid,
                sender = message.sender,
                text = message.text,
            )
    }
}

internal fun readMarkerCoversNotification(
    marker: TimelineAnchor,
    latestNotified: TimelineAnchor,
): Boolean = marker >= latestNotified

internal suspend fun resolveLatestNotificationAnchor(
    db: MotdDatabase,
    bufferId: Long,
    eventIds: Collection<Long>,
): TimelineAnchor? {
    val canonicalRoomId = db.bufferDao().canonicalId(bufferId) ?: return null
    var latest: TimelineAnchor? = null
    for (eventId in eventIds) {
        val event = db.messageDao().byCanonicalId(eventId) ?: continue
        if (db.bufferDao().canonicalId(event.bufferId) != canonicalRoomId) continue
        val current = TimelineAnchor(event.serverTime, event.id, event.timelineOrder)
        if (latest == null || current > latest) latest = current
    }
    return latest
}

private const val EXTRA_NOTIFICATION_EVENT_IDS = "motd.notificationEventIds"
private const val EXTRA_NOTIFICATION_CHANNEL_EVENT_ID = "motd.notificationChannelEventId"

private const val EXTRA_PREVIEW = "motd.notificationPreview"
private const val EXTRA_SERVICE_ACTIONS = "motd.notificationServiceActions"
