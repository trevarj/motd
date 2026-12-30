package io.github.trevarj.motd

import android.Manifest
import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.navigation.compose.rememberNavController
import dagger.hilt.android.AndroidEntryPoint
import io.github.trevarj.motd.audio.NetworkMediaHttp
import io.github.trevarj.motd.avatar.AvatarConfig
import io.github.trevarj.motd.avatar.AvatarPrefs
import io.github.trevarj.motd.avatar.AvatarRecord
import io.github.trevarj.motd.avatar.AvatarStore
import io.github.trevarj.motd.data.db.MotdDatabase
import io.github.trevarj.motd.data.emoji.EmojiSequenceCatalog
import io.github.trevarj.motd.data.emoji.EmojiSetStore
import io.github.trevarj.motd.data.fonts.CustomFontStore
import io.github.trevarj.motd.data.prefs.AppearanceConfig
import io.github.trevarj.motd.data.prefs.AppearancePrefs
import io.github.trevarj.motd.data.prefs.ContentPreviewConfig
import io.github.trevarj.motd.data.prefs.ContentPreviewPrefs
import io.github.trevarj.motd.data.prefs.DataStoreSettingsRepository
import io.github.trevarj.motd.data.prefs.PaletteMode
import io.github.trevarj.motd.data.prefs.Settings
import io.github.trevarj.motd.data.prefs.customPalette
import io.github.trevarj.motd.data.prefs.paletteSelection
import io.github.trevarj.motd.data.prefs.resolveWallpaper
import io.github.trevarj.motd.di.ForegroundBufferTrackerImpl
import io.github.trevarj.motd.di.NotificationPermissionStatus
import io.github.trevarj.motd.diagnostics.DiagnosticLogger
import io.github.trevarj.motd.dickord.DickordLabsPrefs
import io.github.trevarj.motd.dickord.LocalDickordLabsEnabled
import io.github.trevarj.motd.gesture.radial.GestureOrbHost
import io.github.trevarj.motd.invite.JoinInviteCodec
import io.github.trevarj.motd.profile.IrcProfileRepository
import io.github.trevarj.motd.service.ConnectionManagerImpl
import io.github.trevarj.motd.service.DeliveryMode
import io.github.trevarj.motd.service.IrcForegroundService
import io.github.trevarj.motd.service.MotdNotifications
import io.github.trevarj.motd.service.startForegroundSafely
import io.github.trevarj.motd.ui.chat.LocalChatWindowActive
import io.github.trevarj.motd.ui.chat.PreloadWallpaperPatternTile
import io.github.trevarj.motd.ui.components.CertPromptViewModel
import io.github.trevarj.motd.ui.components.CertTrustDialog
import io.github.trevarj.motd.ui.components.EmojiSnackbar
import io.github.trevarj.motd.ui.components.EmojiSnackbarHost
import io.github.trevarj.motd.ui.components.LocalAutomaticRemoteMedia
import io.github.trevarj.motd.ui.components.LocalLiberaLogoNetworks
import io.github.trevarj.motd.ui.components.LocalNetworkMediaHttp
import io.github.trevarj.motd.ui.components.LocalRemoteAvatars
import io.github.trevarj.motd.ui.components.LocalRevealSameColorIrcText
import io.github.trevarj.motd.ui.components.LocalTransientFeedback
import io.github.trevarj.motd.ui.components.LocalWindowFeedback
import io.github.trevarj.motd.ui.components.RemoteAvatarState
import io.github.trevarj.motd.ui.components.RemoteMediaNetwork
import io.github.trevarj.motd.ui.components.RemoteMediaNetworkMonitor
import io.github.trevarj.motd.ui.components.SurfaceBackdropRoot
import io.github.trevarj.motd.ui.components.WindowFeedback
import io.github.trevarj.motd.ui.components.automaticRemoteMediaAllowed
import io.github.trevarj.motd.ui.components.observeLiberaLogoNetworks
import io.github.trevarj.motd.ui.components.rememberFeedbackReporter
import io.github.trevarj.motd.ui.nav.ChatRoute
import io.github.trevarj.motd.ui.nav.MotdNavGraph
import io.github.trevarj.motd.ui.nav.NotificationTarget
import io.github.trevarj.motd.ui.profile.LocalIrcProfileRepository
import io.github.trevarj.motd.ui.profile.LocalProfileDisplayNameFirst
import io.github.trevarj.motd.ui.share.PaletteIntentIntake
import io.github.trevarj.motd.ui.share.PendingShareStore
import io.github.trevarj.motd.ui.share.ShareDestinations
import io.github.trevarj.motd.ui.splash.SplashOverlayRequest
import io.github.trevarj.motd.ui.splash.StartupSplashGate
import io.github.trevarj.motd.ui.splash.shouldShowStartupSplash
import io.github.trevarj.motd.ui.theme.MotdTheme
import io.github.trevarj.motd.ui.theme.SystemBarThemeHost
import io.github.trevarj.motd.ui.theme.TimestampConfig
import io.github.trevarj.motd.ui.theme.rememberEmojiRenderer
import io.github.trevarj.motd.ui.theme.resolvedMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.IOException
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity :
    ComponentActivity(),
    SystemBarThemeHost {
    @Inject lateinit var settingsRepository: DataStoreSettingsRepository

    @Inject internal lateinit var motdWindow: MotdWindow

    @Inject lateinit var notifications: MotdNotifications

    @Inject lateinit var db: MotdDatabase

    @Inject lateinit var connectionManager: ConnectionManagerImpl

    @Inject lateinit var foregroundBufferTracker: ForegroundBufferTrackerImpl

    @Inject lateinit var notificationPermission: NotificationPermissionStatus

    @Inject lateinit var pendingShareStore: PendingShareStore

    @Inject lateinit var shareDestinations: ShareDestinations

    @Inject lateinit var diagnostics: DiagnosticLogger

    // POST_NOTIFICATIONS is a delivery concern: report its result immediately to Settings state.
    private val requestNotifications =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            notificationPermission.onPermissionResult(it)
        }

    // Latest notification-tap deep-link target. Seeded from the launch intent (cold start) and
    // updated by onNewIntent (warm start); the nav graph consumes it and clears it after routing.
    private var notificationTarget by mutableStateOf<NotificationTarget?>(null)
    private var notificationSource by mutableStateOf<Intent?>(null)
    private val historyOpenOwner = Any()

    // Keep the launch classification even when routing consumes and clears an intent.
    private var launcherStartup by mutableStateOf(false)

    private val incomingIntake: PaletteIntentIntake by viewModels()

    // The platform splash owns Android 12+ until its exit callback. Keep its exact measured icon
    // canvas for the Compose handoff instead of assuming the system's 288dp outer canvas.
    private var startupSplashLoading by mutableStateOf(true)
    private var startupSplashOverlay by mutableStateOf<SplashOverlayRequest?>(null)
    private var removeStartupPlatformSplash: (() -> Unit)? = null
    private var startupSplashIconSizePx: Int? = null
    private var startupSplashIconLocation: IntOffset? = null
    private var startupSplashPlaying = false
    private var startupSplashFinished = false

    private val rootUiState by lazy { motdWindow.observeUiState(lifecycleScope) }
    private var chatWindowActive by mutableStateOf(Build.VERSION.SDK_INT < Build.VERSION_CODES.Q)

    override fun onCreate(savedInstanceState: Bundle?) {
        // Swap the launch/splash theme for the app theme before drawing Compose content.
        setTheme(R.style.Theme_Motd)
        super.onCreate(savedInstanceState)
        val launchTarget = parseNotificationTarget(intent)
        if (savedInstanceState == null && launchTarget != null) {
            foregroundBufferTracker.setHistoryOpenTarget(historyOpenOwner, launchTarget.bufferId)
        }
        applyRecentsPrivacy(settingsRepository)
        enableEdgeToEdge()
        configureStartupSplash(isFirstActivityCreation = savedInstanceState == null)

        requestPostNotificationsIfNeeded()
        maybeStartForegroundService()
        launcherStartup = savedInstanceState == null && intent.isLauncherEntry()
        notificationTarget = launchTarget
        notificationSource = intent.takeIf { launchTarget != null }
        incomingIntake.receive(intent, restoring = savedInstanceState != null)
        acceptInvitationFrom(intent)

        setContent {
            // Theme changes can replace the MaterialTheme subtree. Keep navigation above that
            // boundary so applying a palette never resets the user to the start destination.
            val navController = rememberNavController()
            val uiState by rootUiState.collectAsStateWithLifecycle()
            StartupSplashGate(
                request = startupSplashOverlay,
                loading = startupSplashLoading,
                rootReady = uiState.rootReady,
                onShown = ::removePlatformSplashForOverlay,
                onFinished = ::finishStartupSplash,
            ) {
                motdWindow.Content(
                    uiState = uiState,
                    chatWindowActive = chatWindowActive,
                    overlays = {
                        CertTrustDialogHost()
                        io.github.trevarj.motd.moderation
                            .PostingTermsHost()
                        GestureOrbHost(navController)
                    },
                ) {
                    val appearance = uiState.appearance
                    val wallpaper =
                        remember(appearance.wallpaper, appearance.wallpaperLibrary, appearance.wallpaperLibraryReadError) {
                            resolveWallpaper(appearance)
                        }
                    PreloadWallpaperPatternTile(wallpaper)
                    val notificationIntent = notificationSource
                    MotdNavGraph(
                        appearance = appearance,
                        appContentVisible = !startupSplashLoading && startupSplashOverlay == null,
                        launcherStartupReady = launcherStartup && uiState.rootReady,
                        navController = navController,
                        notificationTarget = notificationTarget,
                        notificationSource = notificationIntent,
                        isNotificationTargetCurrent = { notificationIntent != null && notificationSource === notificationIntent && intent === notificationIntent },
                        onNotificationTargetHandled = { consumeNotificationTarget(notificationIntent) },
                        incomingIntake = incomingIntake,
                        pendingShareStore = pendingShareStore,
                        shareDestinations = shareDestinations,
                        onIncomingConsumed = ::consumeIncomingIntent,
                        onOpenAsBubble = notifications::openConversationBubble,
                    )
                }
            }
        }
    }

    override fun onTopResumedActivityChanged(isTopResumedActivity: Boolean) {
        super.onTopResumedActivityChanged(isTopResumedActivity)
        chatWindowActive = isTopResumedActivity
    }

    private fun configureStartupSplash(isFirstActivityCreation: Boolean) {
        if (!shouldShowStartupSplash(isFirstActivityCreation, areSystemAnimatorsEnabled())) {
            finishStartupSplash()
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            splashScreen.setOnExitAnimationListener { splashView ->
                if (startupSplashFinished) {
                    splashView.remove()
                    return@setOnExitAnimationListener
                }
                removeStartupPlatformSplash = splashView::remove
                splashView.iconView?.takeIf { it.width > 0 }?.let { icon ->
                    startupSplashIconSizePx = icon.width
                    val location = IntArray(2)
                    icon.getLocationInWindow(location)
                    startupSplashIconLocation = IntOffset(location[0], location[1])
                }
                startStartupSplash()
            }
        } else {
            startStartupSplash()
        }
    }

    private fun startStartupSplash() {
        if (startupSplashFinished) return
        if (!areSystemAnimatorsEnabled()) {
            finishStartupSplash()
            return
        }
        if (startupSplashPlaying) return
        startupSplashPlaying = true
        val sizeDp = startupSplashIconSizePx?.let { px -> px / resources.displayMetrics.density }?.dp ?: 180.dp
        startupSplashOverlay = SplashOverlayRequest(sizeDp, startupSplashIconLocation)
        startupSplashLoading = false
    }

    private fun removePlatformSplashForOverlay() {
        removeStartupPlatformSplash?.invoke()
        removeStartupPlatformSplash = null
    }

    private fun finishStartupSplash() {
        startupSplashFinished = true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) splashScreen.clearOnExitAnimationListener()
        removeStartupPlatformSplash?.invoke()
        removeStartupPlatformSplash = null
        startupSplashOverlay = null
        startupSplashLoading = false
    }

    private fun areSystemAnimatorsEnabled(): Boolean = ValueAnimator.areAnimatorsEnabled()

    /** Warm start: the running activity is re-delivered the tapped notification's content intent. */
    override fun onNewIntent(intent: Intent) {
        foregroundBufferTracker.setHistoryOpenTarget(historyOpenOwner, null)
        super.onNewIntent(intent)
        setIntent(intent)
        launcherStartup = launcherStartup && intent.isLauncherEntry()
        notificationTarget = null
        notificationSource = null
        warmNotificationEntry(
            intent,
            onTarget = {
                notificationTarget = it
                notificationSource = intent
            },
            // The manager reconnects stale actors and skips the pass for any connection that never
            // died, so repeated taps do not storm the wire. The tapped buffer is named so it is
            // reconciled first rather than behind whatever the checkpoint decides.
            onCheckpointHistory = { bufferId ->
                lifecycleScope.launch { connectionManager.checkpointHistory(bufferId) }
            },
        )
        if (intent.action == Intent.ACTION_SEND || intent.action == Intent.ACTION_SEND_MULTIPLE) {
            pendingShareStore.consume()
        }
        incomingIntake.receive(intent)
        acceptInvitationFrom(intent)
    }

    override fun onResume() {
        super.onResume()
        notificationPermission.refresh()
    }

    override fun onStop() {
        foregroundBufferTracker.setHistoryOpenTarget(historyOpenOwner, null)
        super.onStop()
    }

    override fun onDestroy() {
        foregroundBufferTracker.setHistoryOpenTarget(historyOpenOwner, null)
        super.onDestroy()
    }

    /** Prevent recreation from replaying a notification whose navigation was already consumed. */
    private fun consumeNotificationTarget(source: Intent?) {
        if (source == null || notificationSource !== source) return
        notificationTarget = null
        notificationSource = null
        consumeIncomingIntent(source)
    }

    private fun consumeIncomingIntent(source: Intent) {
        if (intent === source) {
            setIntent(Intent(this, MainActivity::class.java).setAction(Intent.ACTION_MAIN))
        }
    }

    private fun acceptInvitationFrom(intent: Intent?) {
        if (intent?.action != MotdNotifications.ACTION_ACCEPT_INVITE) return
        val messageId = intent.getLongExtra(MotdNotifications.EXTRA_INVITE_MESSAGE_ID, -1L)
        if (messageId >= 0) lifecycleScope.launch { connectionManager.acceptInvite(messageId) }
    }

    /** Make at most one automatic POST_NOTIFICATIONS request; later denial routes to Settings. */
    private fun requestPostNotificationsIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val rationaleAvailable = shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)
        if (notificationPermission.shouldRequestAutomatically(rationaleAvailable)) {
            notificationPermission.markRequestLaunched()
            requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    /**
     * Start the persistent-socket foreground service when delivery mode is PERSISTENT_SOCKET and
     * at least one auto-connect network exists. Under UNIFIED_PUSH the socket stays
     * down and pushes drive delivery, so we skip it.
     */
    private fun maybeStartForegroundService() {
        lifecycleScope.launch {
            val persistent =
                settingsRepository.settings.first().deliveryMode == DeliveryMode.PERSISTENT_SOCKET
            val hasNetworks = db.networkDao().connectable().isNotEmpty()
            if (ConnectionManagerImpl.shouldRunService(persistent, hasNetworks)) {
                // Two suspension points precede this call, so the activity may already be
                // backgrounded by the time it runs — and Android 12+ answers a background start
                // with ForegroundServiceStartNotAllowedException. Losing the keeper here is
                // recoverable (the next foreground re-arms it); crashing on it is not.
                startForegroundSafely(diagnostics, source = "activity") {
                    ContextCompat.startForegroundService(
                        this@MainActivity,
                        Intent(this@MainActivity, IrcForegroundService::class.java),
                    )
                }
            }
        }
    }
}

internal fun ComponentActivity.applyRecentsPrivacy(settingsRepository: DataStoreSettingsRepository) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        setRecentsScreenshotEnabled(false)
        lifecycleScope.launch {
            settingsRepository.hideRecentsPreviews
                .retryRecentsPreferenceReads()
                .collect { hide -> setRecentsScreenshotEnabled(!hide) }
        }
    }
}

internal fun openConversationInMotdIntent(
    context: Context,
    route: ChatRoute,
): Intent =
    Intent(context, MainActivity::class.java)
        .setAction(MotdNotifications.ACTION_OPEN_BUFFER)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        .putExtra(MotdNotifications.EXTRA_BUFFER_ID, route.bufferId)
        .putExtra(MotdNotifications.EXTRA_JUMP_MSGID, route.jumpToMsgid)
        .putExtra(MotdNotifications.EXTRA_JUMP_TIME, route.jumpToTime)
        .apply { route.jumpToEventId?.let { putExtra(MotdNotifications.EXTRA_EVENT_ID, it) } }

internal fun Flow<Boolean>.retryRecentsPreferenceReads(): Flow<Boolean> =
    retryWhen { cause, _ ->
        if (cause !is IOException) return@retryWhen false
        emit(true)
        delay(1_000)
        true
    }.catch { emit(true) }
        .distinctUntilChanged()

private fun Intent.isLauncherEntry(): Boolean = action == Intent.ACTION_MAIN && hasCategory(Intent.CATEGORY_LAUNCHER)

/** Null means unrelated intent; empty means matching motd invite with invalid untrusted data. */
internal fun parseJoinInvitePayload(intent: Intent?): String? {
    if (intent?.action != Intent.ACTION_VIEW || intent.data?.scheme != "motd" || intent.data?.host != "invite") return null
    return runCatching { JoinInviteCodec.encode(JoinInviteCodec.parse(intent.data.toString())) }.getOrDefault("")
}

/**
 * Extract the deep-jump target from a notification content intent, or null when the intent isn't
 * one (e.g. a plain launcher launch). The msgid is optional — a null/missing msgid still opens the
 * buffer and the AROUND fallback handles a not-yet-cached target.
 */
internal fun parseNotificationTarget(intent: Intent?): NotificationTarget? {
    if (intent?.action != MotdNotifications.ACTION_OPEN_BUFFER &&
        intent?.action != MotdNotifications.ACTION_ACCEPT_INVITE
    ) {
        return null
    }
    val bufferId = intent.getLongExtra(MotdNotifications.EXTRA_BUFFER_ID, -1L)
    if (bufferId < 0) return null
    return NotificationTarget(
        bufferId = bufferId,
        jumpToMsgid = intent.getStringExtra(MotdNotifications.EXTRA_JUMP_MSGID),
        jumpToTime = intent.getLongExtra(MotdNotifications.EXTRA_JUMP_TIME, 0L),
        jumpToEventId =
            intent
                .getLongExtra(MotdNotifications.EXTRA_EVENT_ID, -1L)
                .takeIf { it >= 0L },
    )
}

/**
 * Warm-start entry decision for a re-delivered intent.
 *
 * A notification content intent is both a deep jump and a history checkpoint: it is the one
 * foreground entry ProcessLifecycleOwner never reports (the process was already foregrounded), so
 * nothing else on this path re-checks what the server accepted while the process sat idle. Every
 * other warm intent — a share, a plain launcher relaunch — is neither.
 *
 * The checkpoint is handed the TAPPED buffer, not just told to run: the one conversation the user
 * is opening is the one that has to be current, and it must not be discovered somewhere inside a
 * network-wide pass (or skipped entirely by a checkpoint that decides the socket never died).
 *
 * Hoisted out of [MainActivity.onNewIntent] because that call site is only reachable with an
 * instrumented activity, while the pairing itself is what the checkpoint depends on.
 */
internal fun warmNotificationEntry(
    intent: Intent?,
    onTarget: (NotificationTarget) -> Unit,
    onCheckpointHistory: (bufferId: Long) -> Unit,
) {
    val target = parseNotificationTarget(intent) ?: return
    onTarget(target)
    onCheckpointHistory(target.bufferId)
}

internal data class MainActivityUiState(
    val settings: Settings = Settings(),
    val appearance: AppearanceConfig = AppearanceConfig(),
    val avatarConfig: AvatarConfig = AvatarConfig(),
    val avatarRecords: List<AvatarRecord> = emptyList(),
    val contentPreviews: ContentPreviewConfig =
        ContentPreviewConfig(
            showImages = false,
            showLinkPreviews = false,
            autoLoadOnUnmetered = false,
            autoLoadOnMetered = false,
        ),
    val rootReady: Boolean = false,
)

internal class MotdWindow
    @Inject
    constructor(
        private val settingsRepository: DataStoreSettingsRepository,
        private val appearancePrefs: AppearancePrefs,
        private val avatarPrefs: AvatarPrefs,
        private val avatarStore: AvatarStore,
        private val contentPreviewPrefs: ContentPreviewPrefs,
        private val remoteMediaNetworkMonitor: RemoteMediaNetworkMonitor,
        private val networkMediaHttp: NetworkMediaHttp,
        private val customFontStore: CustomFontStore,
        private val emojiSetStore: EmojiSetStore,
        private val emojiSequenceCatalog: EmojiSequenceCatalog,
        private val db: MotdDatabase,
        private val connectionManager: ConnectionManagerImpl,
        private val ircProfileRepository: IrcProfileRepository,
        private val dickordLabsPrefs: DickordLabsPrefs,
    ) {
        fun observeUiState(scope: CoroutineScope) =
            combine(
                settingsRepository.settings,
                appearancePrefs.config,
                avatarPrefs.config,
                avatarStore.records,
                contentPreviewPrefs.config,
            ) { settings, appearance, avatarConfig, avatarRecords, contentPreviews ->
                MainActivityUiState(settings, appearance, avatarConfig, avatarRecords, contentPreviews, rootReady = true)
            }.stateIn(
                scope = scope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = MainActivityUiState(),
            )

        private val liberaLogoNetworks by lazy {
            observeLiberaLogoNetworks(
                db.networkDao().observeAll(),
                connectionManager.connectionActivity,
                connectionManager.activeRouteOwners,
            )
        }

        @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
        @Composable
        fun Content(
            uiState: MainActivityUiState,
            chatWindowActive: Boolean,
            overlays: @Composable () -> Unit,
            content: @Composable () -> Unit,
        ) {
            val dickordEnabled by dickordLabsPrefs.enabled.collectAsStateWithLifecycle(initialValue = false)
            val remoteMediaNetwork by
                remoteMediaNetworkMonitor.network.collectAsStateWithLifecycle(initialValue = RemoteMediaNetwork.UNAVAILABLE)
            val automaticRemoteMedia = automaticRemoteMediaAllowed(remoteMediaNetwork, uiState.contentPreviews)
            val settings = uiState.settings
            val appearance = uiState.appearance
            val paletteSelection = appearance.paletteSelection
            val paletteMode = paletteSelection.resolvedMode(isSystemInDarkTheme())
            val paletteChoice = paletteSelection.choiceFor(paletteMode == PaletteMode.DARK)
            val customPalette = appearance.customPalette(paletteChoice)
            // A same-name re-import only changes the revision, not the persisted font name.
            val fontRevision by customFontStore.revision.collectAsStateWithLifecycle()
            val customFontFile = remember(appearance.customFontName, fontRevision) { customFontStore.installedFile() }
            val emojiRevision by emojiSetStore.revision.collectAsStateWithLifecycle()
            val emojiRenderer =
                rememberEmojiRenderer(appearance.emojiSetId, emojiRevision, emojiSetStore, emojiSequenceCatalog)
            MotdTheme(
                themePreset = paletteChoice.builtin,
                trueBlack = appearance.trueBlack,
                dynamicColor = settings.dynamicColor,
                paletteMode = paletteMode,
                customPalette = customPalette,
                useThemeTextColors = appearance.useThemeTextColors,
                adjustPaletteReadability = appearance.adjustPaletteReadability,
                layoutDensity = settings.layoutDensity,
                compactNickBrackets = settings.compactNickBrackets,
                nickColorsEnabled = settings.nickColorsEnabled,
                nickMentionStyle = settings.nickMentionStyle,
                nickColorPalette = settings.nickColorPalette,
                nickColorOverrides = settings.nickColorOverrides,
                avatarStyle = settings.avatarStyle,
                uiFontScalePercent = appearance.uiFontScalePercent,
                fontChoice = appearance.fontChoice,
                customFontFile = customFontFile,
                emojiRenderer = emojiRenderer,
                emojiSequenceCatalog = emojiSequenceCatalog,
                timestampConfig = TimestampConfig(appearance.showTimestamps, appearance.timeFormat, appearance.customTimeFormatPattern),
                messageSpacing = appearance.messageSpacing,
                eventPillStyle = appearance.eventPillStyle,
                bubbleCornerStyle = appearance.bubbleCornerStyle,
                twoLineMessageBorders = appearance.twoLineMessageBorders,
                inputCornerStyle = appearance.inputCornerStyle,
                avatarShape = appearance.avatarShape,
                chatCardCornerStyle = appearance.chatCardCornerStyle,
                mediaCornerStyle = appearance.mediaCornerStyle,
                uiIconSet = appearance.uiIconSet,
                chatShadowsEnabled = appearance.chatShadowsEnabled,
                nicknameBackgroundsEnabled = appearance.nicknameBackgroundsEnabled,
                messageBackgroundOpacityPercent = appearance.messageBackgroundOpacityPercent,
                messageBackgroundBlur = appearance.messageBackgroundBlur,
                surfaceEffects = appearance.surfaceEffects,
                sentBubbleColor = appearance.sentBubbleColor,
                receivedBubbleColor = appearance.receivedBubbleColor,
                badgePresentation = appearance.badgePresentation,
                unreadBadgeColor = appearance.unreadBadgeColor,
                mentionBadgeColor = appearance.mentionBadgeColor,
                mutedUnreadBadgeColor = appearance.mutedUnreadBadgeColor,
            ) {
                val liberaLogoNetworkIds by liberaLogoNetworks.collectAsStateWithLifecycle(initialValue = emptySet())
                val feedback = remember { WindowFeedback() }
                val reportFeedback = rememberFeedbackReporter { feedback.host }
                CompositionLocalProvider(
                    LocalWindowFeedback provides feedback,
                    LocalTransientFeedback provides reportFeedback,
                    LocalChatWindowActive provides chatWindowActive,
                    LocalDickordLabsEnabled provides dickordEnabled,
                    LocalAutomaticRemoteMedia provides automaticRemoteMedia,
                    LocalLiberaLogoNetworks provides liberaLogoNetworkIds,
                    LocalNetworkMediaHttp provides networkMediaHttp,
                    LocalIrcProfileRepository provides ircProfileRepository,
                    LocalProfileDisplayNameFirst provides settings.profileDisplayNameFirst,
                    LocalRevealSameColorIrcText provides settings.revealSameColorIrcText,
                    LocalRemoteAvatars provides
                        RemoteAvatarState(
                            enabled = uiState.avatarConfig.showSharedAvatars && uiState.contentPreviews.showImages,
                            records = uiState.avatarRecords,
                        ),
                ) {
                    // Consume IME insets once for all destinations and expose test tags to UI Automator.
                    Surface(
                        modifier = Modifier.fillMaxSize().imePadding().semantics { testTagsAsResourceId = true },
                        color = MaterialTheme.colorScheme.background,
                    ) {
                        SurfaceBackdropRoot(
                            content = {
                                Column(Modifier.fillMaxSize()) {
                                    EmojiSnackbarHost(feedback.fallback) { data ->
                                        EmojiSnackbar(
                                            data,
                                            modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
                                        )
                                    }
                                    Box(Modifier.weight(1f)) { content() }
                                }
                            },
                            overlays = overlays,
                        )
                    }
                }
            }
        }
    }

/** Collects the ConnectionManager's cert prompts and shows the dialog for the first pending one. */
@Composable
internal fun CertTrustDialogHost(viewModel: CertPromptViewModel = hiltViewModel()) {
    val prompts by viewModel.certPrompts.collectAsStateWithLifecycle()
    val prompt = prompts.firstOrNull() ?: return
    CertTrustDialog(
        prompt = prompt,
        onTrust = { viewModel.trust(prompt) },
        onCancel = { viewModel.dismiss(prompt) },
    )
}
