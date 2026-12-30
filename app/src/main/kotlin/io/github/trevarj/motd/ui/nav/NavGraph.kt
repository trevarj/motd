package io.github.trevarj.motd.ui.nav

import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.ReportDrawn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import io.github.trevarj.motd.data.prefs.AppearanceConfig
import io.github.trevarj.motd.data.prefs.encodePalette
import io.github.trevarj.motd.data.repo.ChatPageCache
import io.github.trevarj.motd.dickord.DickordPortalRowLookup
import io.github.trevarj.motd.dickord.DickordPortalScreen
import io.github.trevarj.motd.dickord.DickordPortalViewModel
import io.github.trevarj.motd.profile.ProfileTarget
import io.github.trevarj.motd.ui.about.AboutScreen
import io.github.trevarj.motd.ui.about.GitHubUpdate
import io.github.trevarj.motd.ui.about.PlayUpdate
import io.github.trevarj.motd.ui.about.ReleaseUpdateViewModel
import io.github.trevarj.motd.ui.channelinfo.ChannelInfoScreen
import io.github.trevarj.motd.ui.channellist.ChannelListScreen
import io.github.trevarj.motd.ui.chat.ChatForegroundLifecycleGate
import io.github.trevarj.motd.ui.chat.ChatPresentationHost
import io.github.trevarj.motd.ui.chat.ChatPresentationRegistry
import io.github.trevarj.motd.ui.chat.ChatScreen
import io.github.trevarj.motd.ui.chat.ChatViewModel
import io.github.trevarj.motd.ui.chat.ChatVisitActions
import io.github.trevarj.motd.ui.chat.IrcLinkDialog
import io.github.trevarj.motd.ui.chat.IrcLinkViewModel
import io.github.trevarj.motd.ui.chat.LocalChatVisitActions
import io.github.trevarj.motd.ui.chat.ScheduledMessagesScreen
import io.github.trevarj.motd.ui.chat.provideChatServices
import io.github.trevarj.motd.ui.chatlist.AutoGroupScreen
import io.github.trevarj.motd.ui.chatlist.ChatListScreen
import io.github.trevarj.motd.ui.chatlist.ChatListViewModel
import io.github.trevarj.motd.ui.chatlist.FolderEditorScreen
import io.github.trevarj.motd.ui.chatlist.ManageFoldersScreen
import io.github.trevarj.motd.ui.chatlist.isNormalChatListReady
import io.github.trevarj.motd.ui.chatlist.keyboardTarget
import io.github.trevarj.motd.ui.components.LocalOpenIrcChannelLink
import io.github.trevarj.motd.ui.feed.ActivityScreen
import io.github.trevarj.motd.ui.feed.GlobalFeedScreen
import io.github.trevarj.motd.ui.imageviewer.ImageViewerScreen
import io.github.trevarj.motd.ui.imageviewer.LocalOpenPhotoAlbum
import io.github.trevarj.motd.ui.imageviewer.PhotoAlbumViewerScreen
import io.github.trevarj.motd.ui.imageviewer.VideoViewerScreen
import io.github.trevarj.motd.ui.invite.AccountSetupScreen
import io.github.trevarj.motd.ui.invite.CreateContactInviteScreen
import io.github.trevarj.motd.ui.invite.CreateInviteScreen
import io.github.trevarj.motd.ui.invite.JoinInviteScreen
import io.github.trevarj.motd.ui.invite.QrInviteScannerScreen
import io.github.trevarj.motd.ui.onboarding.OnboardingScreen
import io.github.trevarj.motd.ui.profile.ProfileEditorScreen
import io.github.trevarj.motd.ui.saved.SavedMessagesScreen
import io.github.trevarj.motd.ui.search.SearchScreen
import io.github.trevarj.motd.ui.search.openLocalSearchHit
import io.github.trevarj.motd.ui.search.searchOrigin
import io.github.trevarj.motd.ui.settings.AppearanceSettingsScreen
import io.github.trevarj.motd.ui.settings.BackupRestoreScreen
import io.github.trevarj.motd.ui.settings.ChatSettingsScreen
import io.github.trevarj.motd.ui.settings.ChatSoundCueEditorScreen
import io.github.trevarj.motd.ui.settings.ChatSoundSettingsScreen
import io.github.trevarj.motd.ui.settings.DeliverySettingsScreen
import io.github.trevarj.motd.ui.settings.DirectConnectionsScreen
import io.github.trevarj.motd.ui.settings.HistorySettingsScreen
import io.github.trevarj.motd.ui.settings.ManageNicksScreen
import io.github.trevarj.motd.ui.settings.NetworkSettingsScreen
import io.github.trevarj.motd.ui.settings.NetworkToolsScreen
import io.github.trevarj.motd.ui.settings.NetworksSettingsScreen
import io.github.trevarj.motd.ui.settings.NickListKind
import io.github.trevarj.motd.ui.settings.NotificationSettingsScreen
import io.github.trevarj.motd.ui.settings.PaletteEditorScreen
import io.github.trevarj.motd.ui.settings.PaletteHubScreen
import io.github.trevarj.motd.ui.settings.PalettePreviewScreen
import io.github.trevarj.motd.ui.settings.SecuritySettingsScreen
import io.github.trevarj.motd.ui.settings.SettingsScreen
import io.github.trevarj.motd.ui.settings.SettingsSearchDestination
import io.github.trevarj.motd.ui.settings.SettingsSearchPage
import io.github.trevarj.motd.ui.settings.SurfaceEffectsSettingsScreen
import io.github.trevarj.motd.ui.settings.UploadsSettingsScreen
import io.github.trevarj.motd.ui.settings.WallpaperWorkshopScreen
import io.github.trevarj.motd.ui.settings.WallpaperWorkshopViewModel
import io.github.trevarj.motd.ui.settings.addnetwork.AddNetworkScreen
import io.github.trevarj.motd.ui.settings.addnetwork.AddNetworkViewModel
import io.github.trevarj.motd.ui.settings.bouncer.BouncerNetworksScreen
import io.github.trevarj.motd.ui.settings.bouncer.BouncerNetworksViewModel
import io.github.trevarj.motd.ui.settings.labs.AiLabsScreen
import io.github.trevarj.motd.ui.settings.labs.AiModelLibraryScreen
import io.github.trevarj.motd.ui.settings.labs.GestureMenuEditorScreen
import io.github.trevarj.motd.ui.settings.labs.LabsScreen
import io.github.trevarj.motd.ui.settings.openLanguageSettings
import io.github.trevarj.motd.ui.share.DirectShareTextReview
import io.github.trevarj.motd.ui.share.IncomingWallpaper
import io.github.trevarj.motd.ui.share.PaletteIntentIntake
import io.github.trevarj.motd.ui.share.PendingShareStore
import io.github.trevarj.motd.ui.share.ShareDestinations
import io.github.trevarj.motd.ui.share.SharePickerScreen
import io.github.trevarj.motd.ui.share.WALLPAPER_INTAKE_FINISHED
import io.github.trevarj.motd.ui.share.incomingContentNavigation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.reflect.typeOf

private data class WorkspaceHandoff(
    val entryId: String,
    val portal: Boolean,
    val animate: Boolean,
)

internal data class PinnedChatWindow(
    val bufferId: Long,
    val openInMotd: (ChatRoute) -> Unit,
)

/**
 * App navigation graph. Routes come from [Routes.kt] (frozen). Each destination is wired to its
 * screen composable; WP7/WP8 fill in their own screen bodies behind these signatures.
 */
@Composable
internal fun MotdNavGraph(
    appearance: AppearanceConfig,
    appContentVisible: Boolean = true,
    navController: NavHostController = rememberNavController(),
    // Notification-tap deep-link: open the buffer and jump to the message. Null when absent.
    notificationTarget: NotificationTarget? = null,
    onNotificationTargetHandled: () -> Unit = {},
    isNotificationTargetCurrent: () -> Boolean = { true },
    notificationSource: android.content.Intent? = null,
    incomingIntake: PaletteIntentIntake? = null,
    pendingShareStore: PendingShareStore? = null,
    shareDestinations: ShareDestinations? = null,
    onIncomingConsumed: (android.content.Intent) -> Unit = {},
    launcherStartupReady: Boolean = false,
    onOpenAsBubble: (suspend (Long) -> Boolean)? = null,
    pinnedChat: PinnedChatWindow? = null,
) {
    val incomingActive = incomingIntake?.active?.collectAsStateWithLifecycle()?.value == true
    val chatListVisible = appContentVisible && notificationTarget == null && !incomingActive
    // Route a notification tap to ChatRoute so the existing jump path (local resolve → CHATHISTORY
    // AROUND fallback) scrolls to and highlights the message. Runs for both cold start (target
    // seeded before first composition) and warm start (target updated by onNewIntent). Clearing the
    // target after navigating lets a subsequent identical tap re-trigger (null → value transition).
    LaunchedEffect(notificationTarget, notificationSource) {
        val target = notificationTarget ?: return@LaunchedEffect
        if (!isNotificationTargetCurrent()) return@LaunchedEffect
        // Replace an existing chat entry so a warm notification tap for the already-open buffer
        // receives a fresh route-scoped ViewModel and resolves the requested message. A
        // single-top navigation would retain the old ViewModel and silently ignore new jump args.
        // An active file review owns its old entry; keep it on Back while opening the jump fresh.
        navController.openChat(
            ChatRoute(
                target.bufferId,
                target.jumpToMsgid,
                target.jumpToTime,
                target.jumpToEventId,
            ),
            replaceCurrentChat = pendingShareStore?.hasActiveBatchReview != true,
        )
        onNotificationTargetHandled()
    }
    val directShareReview =
        if (incomingIntake != null && pendingShareStore != null) {
            incomingContentNavigation(incomingIntake, navController, pendingShareStore, onIncomingConsumed, shareDestinations)
        } else {
            null
        }
    val presentations = remember(navController) { ChatPresentationRegistry() }
    val listWidth = rememberSaveable { mutableFloatStateOf(CHAT_LIST_INITIAL_DP) }
    var pendingPane by remember(navController) { mutableStateOf<WorkspaceHandoff?>(null) }

    fun markSelection(
        portal: Boolean,
        animate: Boolean = true,
    ) {
        navController.currentBackStackEntry?.let { pendingPane = WorkspaceHandoff(it.id, portal, animate) }
    }

    fun openRelatedConversation(route: ChatRoute) {
        when {
            pinnedChat == null -> navController.navigate(route)
            route.bufferId != pinnedChat.bufferId -> pinnedChat.openInMotd(route)
            route == ChatRoute(pinnedChat.bufferId) -> navController.popBackStack<ChatRoute>(inclusive = false)
            else -> navController.navigate(route)
        }
    }

    MotdRouteHost(navController, startDestination = pinnedChat?.let { ChatRoute(it.bufferId) } ?: ChatListRoute) {
        if (pinnedChat == null) {
            composable<ChatListRoute> { entry ->
                val chatListViewModel: ChatListViewModel = hiltViewModel(entry)
                var openedDefault by rememberSaveable { mutableStateOf(false) }
                ChatWorkspace(
                    listWidth = listWidth,
                    listPane = { twoPane ->
                        ChatListPane(
                            navController = navController,
                            chatListEntry = entry,
                            viewModel = chatListViewModel,
                            appContentVisible = chatListVisible,
                            suppressOnboarding = incomingActive,
                            onChatOpened = { if (twoPane) markSelection(portal = false) },
                            onKeyboardNavigate = { action, hardware ->
                                navController
                                    .openKeyboardChat(entry, replaceCurrentChat = false, fromHardware = hardware) {
                                        chatListViewModel.keyboardTarget(action, null)
                                    }.also { if (it && twoPane) markSelection(portal = false) }
                            },
                            onDefaultBufferAvailable = { bufferId ->
                                if (twoPane && !openedDefault && navController.currentBackStackEntry == entry) {
                                    openedDefault = true
                                    // Rotation can make this a two-pane list while the sheet still owns the JOIN.
                                    val join = chatListViewModel.newConversationJoin.value
                                    if (!join.joining && join.openBufferId == null && join.error == null) {
                                        navController.openChat(ChatRoute(bufferId), replaceCurrentChat = false)
                                        markSelection(portal = false, animate = false)
                                    }
                                }
                            },
                        )
                    },
                )
            }
        }
        if (pinnedChat == null) {
            composable<DickordPortalRoute> { entry ->
                val chatListEntry =
                    remember(entry, navController) {
                        navController.getBackStackEntry(requireNotNull(ChatListRoute::class.qualifiedName))
                    }
                val portalViewModel: DickordPortalViewModel = hiltViewModel(chatListEntry)
                val chatListViewModel: ChatListViewModel = hiltViewModel(chatListEntry)
                val portalState by portalViewModel.state.collectAsStateWithLifecycle()
                DickordPortalDestinationActiveEffect(entry, portalState.enabled, portalViewModel)
                LaunchedEffect(portalState.loading, portalState.enabled) {
                    if (!portalState.loading && !portalState.enabled) navController.returnToChatList()
                }
                ChatWorkspace(
                    listWidth = listWidth,
                    listPane = { twoPane ->
                        DickordPortalPane(
                            navController = navController,
                            portalViewModel = portalViewModel,
                            chatListViewModel = chatListViewModel,
                            onChatOpened = { if (twoPane) markSelection(portal = true) },
                            onKeyboardNavigate = { action, hardware ->
                                navController
                                    .openKeyboardChat(entry, replaceCurrentChat = false, fromHardware = hardware) {
                                        if (chatListVisible) action.target(portalViewModel.state.value, null) else null
                                    }.also { if (it && twoPane) markSelection(portal = true) }
                            },
                        )
                    },
                )
            }
        }
        composable<ChatRoute> { entry ->
            val route = remember(entry) { entry.toRoute<ChatRoute>() }
            // Never instantiate a chat ViewModel for another room, even from restored routes.
            if (pinnedChat != null && route.bufferId != pinnedChat.bufferId) return@composable
            val chatViewModel: ChatViewModel = hiltViewModel(entry)
            val activity = LocalActivity.current as? ComponentActivity
            DisposableEffect(navController, entry, activity, chatViewModel) {
                val detach = observeDccSendVisit(navController, entry, activity, chatViewModel::clearDccSendAttempt)
                onDispose { detach() }
            }
            if (pinnedChat != null) {
                ChatRouteContent(
                    navController = navController,
                    entry = entry,
                    route = route,
                    chatViewModel = chatViewModel,
                    appearance = appearance,
                    showBack = route != ChatRoute(pinnedChat.bufferId),
                    onOpenChat = ::openRelatedConversation,
                    onOpenInMotd = { pinnedChat.openInMotd(route) },
                )
                return@composable
            }
            val handoff = remember(entry) { pendingPane?.takeIf { it.entryId == entry.id } }
            if (handoff != null) {
                SideEffect { if (pendingPane === handoff) pendingPane = null }
            }
            val chatListEntry =
                remember(entry, navController) {
                    navController.getBackStackEntry(requireNotNull(ChatListRoute::class.qualifiedName))
                }
            val portalViewModel: DickordPortalViewModel = hiltViewModel(chatListEntry)
            val chatListViewModel: ChatListViewModel = hiltViewModel(chatListEntry)
            val portalState by portalViewModel.state.collectAsStateWithLifecycle()
            val rowLookup by
                remember(portalViewModel, route.bufferId) {
                    portalViewModel.canonicalRow(route.bufferId)
                }.collectAsStateWithLifecycle(initialValue = DickordPortalRowLookup.Loading)
            val foundRow = rowLookup as? DickordPortalRowLookup.Found
            val portalOwned = portalState.enabled && foundRow?.portalConversation == true
            DickordPortalDestinationActiveEffect(entry, portalOwned, portalViewModel)

            LaunchedEffect(portalOwned, foundRow?.bufferId, foundRow?.archived) {
                if (portalOwned) portalViewModel.setShowArchived(checkNotNull(foundRow).archived)
            }
            val routeGroupKey =
                portalState.groups
                    .firstOrNull { group ->
                        group.conversations.any { it.row.bufferId == foundRow?.bufferId }
                    }?.key
            LaunchedEffect(portalOwned, routeGroupKey) {
                if (portalOwned && routeGroupKey != null) portalViewModel.selectGroup(routeGroupKey)
            }

            val resolving = portalState.loading || (portalState.enabled && rowLookup is DickordPortalRowLookup.Loading)
            if (resolving && handoff == null) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else {
                var listBlocksKeyboard by remember { mutableStateOf(false) }
                var detailBlocksKeyboard by remember { mutableStateOf(false) }
                var dualPane by remember { mutableStateOf(false) }
                val current = foundRow?.bufferId ?: route.bufferId
                val keyboardNavigate: ChatKeyboardNavigate = { action, hardware ->
                    navController
                        .openKeyboardChat(entry, replaceCurrentChat = true, fromHardware = hardware) {
                            when {
                                !chatListVisible || rowLookup is DickordPortalRowLookup.Loading || foundRow?.archived == true -> null
                                portalOwned -> action.target(portalViewModel.state.value, current)
                                else -> chatListViewModel.keyboardTarget(action, current)
                            }
                        }.also { if (it && dualPane) markSelection(portalOwned) }
                }
                ChatWorkspace(
                    listWidth = listWidth,
                    revealSelection = handoff?.animate == true,
                    onKeyboardNavigate = keyboardNavigate.takeIf { chatListVisible && !listBlocksKeyboard && !detailBlocksKeyboard && foundRow?.archived != true },
                    listPane = {
                        if (portalOwned || (resolving && handoff?.portal == true)) {
                            DickordPortalPane(
                                navController = navController,
                                portalViewModel = portalViewModel,
                                chatListViewModel = chatListViewModel,
                                selectedBufferId = current,
                                replaceCurrentChat = true,
                                onChatOpened = { markSelection(portal = true) },
                                onKeyboardNavigate = keyboardNavigate.takeUnless { detailBlocksKeyboard },
                                onDeleteSelectedConversation = {
                                    if (navController.currentBackStackEntry == entry) {
                                        navController.openDickordNavigator()
                                    }
                                },
                            )
                        } else {
                            ChatListPane(
                                navController = navController,
                                chatListEntry = chatListEntry,
                                viewModel = chatListViewModel,
                                selectedBufferId = current,
                                onKeyboardNavigate = keyboardNavigate.takeUnless { detailBlocksKeyboard },
                                onKeyboardBlockedChange = { listBlocksKeyboard = it },
                                replaceCurrentChat = true,
                                onChatOpened = { markSelection(portal = false) },
                            )
                        }
                    },
                    detailPane = { showBack ->
                        SideEffect { dualPane = !showBack }
                        ChatRouteContent(
                            navController = navController,
                            entry = entry,
                            route = route,
                            chatViewModel = chatViewModel,
                            appearance = appearance,
                            showBack = showBack,
                            directShareReview = directShareReview?.takeIf { it.room.id == route.bufferId },
                            pageCache = chatListViewModel.chatPageCache,
                            presentations = presentations,
                            onKeyboardNavigate = keyboardNavigate.takeIf { chatListVisible && !listBlocksKeyboard && foundRow?.archived != true },
                            onKeyboardBlockedChange = { detailBlocksKeyboard = it },
                            onOpenConversationList =
                                if (portalOwned && showBack) {
                                    { navController.openDickordNavigator() }
                                } else {
                                    null
                                },
                            onOpenAsBubble = onOpenAsBubble,
                            onOpenChat = { target ->
                                navController.openChat(target, replaceCurrentChat = !showBack)
                                if (!showBack) markSelection(portalOwned)
                            },
                        )
                    },
                )
            }
        }
        composable<ScheduledMessagesRoute> { entry ->
            ScheduledMessagesScreen(
                bufferId = entry.toRoute<ScheduledMessagesRoute>().bufferId,
                onBack = { navController.popBackStack() },
            )
        }
        composable<SavedMessagesRoute> { entry ->
            SavedMessagesScreen(
                onBack = { navController.popBackStack() },
                appearance = appearance,
                onOpenSource = { source ->
                    if (navController.currentBackStackEntry == entry) {
                        openRelatedConversation(
                            ChatRoute(
                                bufferId = source.bufferId,
                                jumpToMsgid = source.msgid,
                                jumpToTime = if (source.msgid == null) 0 else source.serverTime,
                                jumpToEventId = source.eventId,
                            ),
                        )
                    }
                },
            )
        }
        composable<OnboardingRoute> { entry ->
            // Finish lands on a fresh ChatList and clears onboarding (plus any duplicate
            // onboarding entries) from the backstack; a bare popBackStack could fall back to
            // the Welcome step instead of the chat list.
            OnboardingScreen(
                onDone = {
                    navController.navigate(ChatListRoute) {
                        popUpTo<ChatListRoute> { inclusive = true }
                        launchSingleTop = true
                    }
                },
                onScanInvite = { navController.navigate(QrInviteScannerRoute) },
                onOpenAccountSetup = { networkId ->
                    if (navController.currentBackStackEntry == entry) {
                        navController.navigate(AccountSetupRoute(networkId))
                    }
                },
            )
        }
        composable<QrInviteScannerRoute> {
            QrInviteScannerScreen(
                onBack = { navController.popBackStack() },
                onInvite = { payload ->
                    navController.navigate(JoinInviteRoute(payload)) {
                        popUpTo<QrInviteScannerRoute> { inclusive = true }
                    }
                },
            )
        }
        composable<JoinInviteRoute> { entry ->
            val route = entry.toRoute<JoinInviteRoute>()
            val accountComplete by entry.savedStateHandle.getStateFlow("account_setup_complete", false).collectAsStateWithLifecycle()
            JoinInviteScreen(
                payload = route.payload,
                accountSetupComplete = accountComplete,
                onAccountSetupCompleteHandled = { entry.savedStateHandle["account_setup_complete"] = false },
                onBack = { navController.popBackStack() },
                onOpenBuffer = { bufferId ->
                    if (pinnedChat != null) {
                        openRelatedConversation(ChatRoute(bufferId))
                    } else {
                        navController.navigate(ChatRoute(bufferId)) {
                            popUpTo<JoinInviteRoute> { inclusive = true }
                        }
                    }
                },
                onOpenAccountSetup = { networkId, channel ->
                    navController.navigate(AccountSetupRoute(networkId, channel))
                },
            )
        }
        composable<AccountSetupRoute> { entry ->
            val route = entry.toRoute<AccountSetupRoute>()
            AccountSetupScreen(
                networkId = route.networkId,
                onBack = { navController.popBackStack() },
                onComplete = {
                    if (route.returnChannel != null) {
                        navController.previousBackStackEntry?.savedStateHandle?.set("account_setup_complete", true)
                    }
                    navController.popBackStack()
                },
            )
        }
        composable<SettingsRoute> { entry ->
            SettingsScreen(
                onBack = { navController.popFrom(entry) },
                onOpenAppearance = { navController.navigate(AppearanceSettingsRoute()) },
                onOpenChat = { navController.navigate(ChatSettingsRoute()) },
                onOpenSecurity = { navController.navigate(SecuritySettingsRoute()) },
                onOpenDelivery = { navController.navigate(DeliverySettingsRoute()) },
                onOpenNotifications = { navController.navigate(NotificationSettingsRoute()) },
                onOpenHistory = { navController.navigate(HistorySettingsRoute()) },
                onOpenNetworks = { navController.navigate(NetworksSettingsRoute()) },
                onOpenUploads = { navController.navigate(UploadsSettingsRoute()) },
                onOpenBackupRestore = { navController.navigate(BackupRestoreRoute()) },
                onOpenLabs = { navController.navigate(LabsRoute()) },
                onOpenAbout = { navController.navigate(AboutRoute()) },
                onOpenSearchResult = { navController.openSettingsResult(it) },
            )
        }
        composable<AppearanceSettingsRoute> { entry ->
            val route = entry.toRoute<AppearanceSettingsRoute>()
            var openedEffectsTarget by rememberSaveable { mutableStateOf(false) }
            AppearanceSettingsScreen(
                target = if (openedEffectsTarget && route.target in listOf(SettingsTarget.SURFACE_EFFECTS, SettingsTarget.MESSAGE_BACKGROUND_OPACITY, SettingsTarget.MESSAGE_BACKGROUND_BLUR)) null else route.target,
                onBack = { navController.popBackStack() },
                onOpenNickColors = { navController.navigate(NickColorsRoute) },
                onOpenPalettes = { navController.navigate(PaletteHubRoute) },
                onOpenWallpaperWorkshop = { navController.navigate(WallpaperWorkshopRoute()) },
                onOpenSurfaceEffects = {
                    openedEffectsTarget = true
                    navController.navigate(SurfaceEffectsRoute(it))
                },
            )
        }
        composable<WallpaperWorkshopRoute> { entry ->
            val viewModel: WallpaperWorkshopViewModel = hiltViewModel(entry)
            val deliveryToken = entry.toRoute<WallpaperWorkshopRoute>().deliveryToken
            if (deliveryToken != null && incomingIntake != null) {
                val pending by incomingIntake.pending.collectAsStateWithLifecycle()
                LaunchedEffect(pending) {
                    val delivery = pending?.takeIf { it.token == deliveryToken } ?: return@LaunchedEffect
                    val document = (delivery.content as? IncomingWallpaper)?.document ?: return@LaunchedEffect
                    viewModel.uiState.first { it.loaded }
                    if (!incomingIntake.isCurrent(deliveryToken)) return@LaunchedEffect
                    viewModel.importDesign(document) {
                        incomingIntake.consume(deliveryToken)?.let { source ->
                            entry.savedStateHandle[WALLPAPER_INTAKE_FINISHED] = true
                            onIncomingConsumed(source)
                        }
                    }
                }
            }
            WallpaperWorkshopScreen(
                viewModel = viewModel,
                onBack = {
                    deliveryToken?.let { incomingIntake?.consume(it)?.let(onIncomingConsumed) }
                    navController.popBackStack()
                },
            )
        }
        composable<PaletteHubRoute> {
            PaletteHubScreen(
                onBack = { navController.popBackStack() },
                onEdit = { palette, editingId, target ->
                    navController.navigate(PaletteEditorRoute(encodePalette(palette).decodeToString(), editingId, target))
                },
                onPreview = { palette, sourceLink, catalogId, targetInstalledId, target ->
                    navController.navigate(PalettePreviewRoute(encodePalette(palette).decodeToString(), sourceLink, catalogId, targetInstalledId, target))
                },
            )
        }
        composable<PaletteEditorRoute> {
            PaletteEditorScreen(
                onBack = { navController.popBackStack() },
                onSaved = { navController.popBackStack() },
            )
        }
        composable<PalettePreviewRoute> {
            PalettePreviewScreen(
                onBack = { navController.popBackStack() },
                onInstalled = { navController.popBackStack() },
            )
        }
        composable<SurfaceEffectsRoute> { entry ->
            SurfaceEffectsSettingsScreen(onBack = { navController.popBackStack() }, target = entry.toRoute<SurfaceEffectsRoute>().target)
        }
        composable<ChatSettingsRoute> { entry ->
            val route = entry.toRoute<ChatSettingsRoute>()
            ChatSettingsScreen(
                target = route.target,
                onBack = { navController.popBackStack() },
                onOpenFriends = { navController.navigate(FriendsRoute) },
                onOpenFools = { navController.navigate(FoolsRoute) },
                onOpenDirectConnections = { navController.navigate(DirectConnectionsRoute) },
                onOpenChatSounds = { navController.navigate(ChatSoundSettingsRoute) },
            )
        }
        composable<SecuritySettingsRoute> { entry ->
            SecuritySettingsScreen(
                target = entry.toRoute<SecuritySettingsRoute>().target,
                onBack = { navController.popBackStack() },
                onOpenDirectConnections = { navController.navigate(DirectConnectionsRoute) },
                onOpenUploads = { navController.navigate(UploadsSettingsRoute()) },
            )
        }
        composable<ChatSoundSettingsRoute> {
            ChatSoundSettingsScreen(
                onBack = { navController.popBackStack() },
                onOpenCue = { cue -> navController.navigate(ChatSoundCueEditorRoute(cue)) },
            )
        }
        composable<ChatSoundCueEditorRoute> { entry ->
            ChatSoundCueEditorScreen(
                cue = entry.toRoute<ChatSoundCueEditorRoute>().cue,
                onBack = { navController.popBackStack() },
            )
        }
        composable<DirectConnectionsRoute> {
            DirectConnectionsScreen(onBack = { navController.popBackStack() })
        }
        composable<DeliverySettingsRoute> { entry ->
            DeliverySettingsScreen(
                target = entry.toRoute<DeliverySettingsRoute>().target,
                onBack = { navController.popBackStack() },
            )
        }
        composable<NotificationSettingsRoute> { entry ->
            NotificationSettingsScreen(
                target = entry.toRoute<NotificationSettingsRoute>().target,
                onBack = { navController.popBackStack() },
            )
        }
        composable<HistorySettingsRoute> { entry ->
            HistorySettingsScreen(
                target = entry.toRoute<HistorySettingsRoute>().target,
                onBack = { navController.popBackStack() },
            )
        }
        composable<UploadsSettingsRoute> { entry ->
            UploadsSettingsScreen(
                target = entry.toRoute<UploadsSettingsRoute>().target,
                onBack = { navController.popBackStack() },
            )
        }
        composable<NetworksSettingsRoute> { entry ->
            NetworksSettingsScreen(
                target = entry.toRoute<NetworksSettingsRoute>().target,
                onBack = { navController.popBackStack() },
                onOpenNetwork = { navController.navigate(NetworkSettingsRoute(it)) },
                onOpenSojuNetworks = { navController.navigate(BouncerNetworksRoute(it, panel = BouncerPanel.NETWORKS)) },
                onOpenAddNetwork = { navController.navigate(AddNetworkRoute()) },
                onScanInvite = { navController.navigate(QrInviteScannerRoute) },
            )
        }
        composable<BackupRestoreRoute> { entry ->
            BackupRestoreScreen(
                target = entry.toRoute<BackupRestoreRoute>().target,
                onBack = { navController.popBackStack() },
                onReviewNetworks = { navController.navigate(NetworksSettingsRoute()) },
            )
        }
        composable<ManageFoldersRoute> { entry ->
            val networkId = entry.toRoute<ManageFoldersRoute>().networkId
            ManageFoldersScreen(
                onBack = { navController.popBackStack() },
                onEdit = { navController.navigate(FolderEditorRoute(it)) },
                onAutoGroup = { navController.navigate(AutoGroupRoute(networkId)) },
            )
        }
        composable<FolderEditorRoute> { entry ->
            FolderEditorScreen(
                folderId = entry.toRoute<FolderEditorRoute>().folderId,
                onBack = { navController.popBackStack() },
            )
        }
        composable<AutoGroupRoute> { entry ->
            AutoGroupScreen(
                networkId = entry.toRoute<AutoGroupRoute>().networkId,
                onBack = { navController.popBackStack() },
            )
        }
        composable<LabsRoute>(typeMap = mapOf(typeOf<SettingsTarget?>() to SettingsTargetNavType)) { entry ->
            LabsScreen(
                target = entry.toRoute<LabsRoute>().target,
                onBack = { navController.popBackStack() },
                onOpenGestureMenu = { navController.navigate(GestureMenuEditorRoute) },
                onOpenAi = { navController.navigate(AiLabsRoute()) },
            )
        }
        composable<AiLabsRoute> { entry ->
            AiLabsScreen(
                target = entry.toRoute<AiLabsRoute>().target,
                onBack = { navController.popBackStack() },
                onOpenModelLibrary = { navController.navigate(AiModelLibraryRoute) },
            )
        }
        composable<AiModelLibraryRoute> {
            AiModelLibraryScreen(onBack = { navController.popBackStack() })
        }
        composable<GestureMenuEditorRoute> {
            GestureMenuEditorScreen(onBack = { navController.popBackStack() })
        }
        composable<FriendsRoute> {
            ManageNicksScreen(NickListKind.FRIENDS, onBack = { navController.popBackStack() })
        }
        composable<FoolsRoute> {
            ManageNicksScreen(NickListKind.FOOLS, onBack = { navController.popBackStack() })
        }
        composable<NickColorsRoute> {
            ManageNicksScreen(NickListKind.COLORS, onBack = { navController.popBackStack() })
        }
        composable<NetworkSettingsRoute> { entry ->
            val route = entry.toRoute<NetworkSettingsRoute>()
            NetworkSettingsScreen(
                networkId = route.networkId,
                target = route.target,
                onBack = { navController.popBackStack() },
                onOpenBouncerNetworks = { navController.navigate(BouncerNetworksRoute(it, panel = BouncerPanel.NETWORKS)) },
                onOpenBouncerPanel = { id, panel -> navController.navigate(BouncerNetworksRoute(id, panel = panel)) },
                onOpenParent = { navController.navigate(NetworkSettingsRoute(it)) },
                onOpenPushDelivery = { navController.navigate(DeliverySettingsRoute(SettingsTarget.UNIFIED_PUSH)) },
                onOpenBuffer = { openRelatedConversation(ChatRoute(it)) },
                onOpenNetworkTools = { navController.navigate(NetworkToolsRoute(it)) },
                onOpenAccountSetup = { navController.navigate(AccountSetupRoute(it)) },
                onOpenUserProfile = { navController.navigate(UserProfileRoute(it)) },
            )
        }
        composable<UserProfileRoute> { entry ->
            ProfileEditorScreen(
                target = ProfileTarget.Self(entry.toRoute<UserProfileRoute>().networkId),
                onBack = { navController.popBackStack() },
                onOpenNetworkSettings = { navController.navigate(NetworkSettingsRoute(it, NetworkSettingsTarget.TRUSTED_FILE_HOST)) },
            )
        }
        composable<ChannelProfileRoute> { entry ->
            ProfileEditorScreen(
                target = ProfileTarget.Channel(entry.toRoute<ChannelProfileRoute>().bufferId),
                onBack = { navController.popBackStack() },
                onOpenNetworkSettings = { navController.navigate(NetworkSettingsRoute(it, NetworkSettingsTarget.TRUSTED_FILE_HOST)) },
            )
        }
        composable<NetworkToolsRoute> { entry ->
            val route = entry.toRoute<NetworkToolsRoute>()
            NetworkToolsScreen(
                networkId = route.networkId,
                onBack = { navController.popBackStack() },
                highlightPrivacy = route.highlightPrivacy,
            )
        }
        composable<SearchRoute> { entry ->
            val route = entry.toRoute<SearchRoute>()
            if (pinnedChat != null) {
                SearchScreen(
                    bufferId = route.bufferId,
                    onBack = { navController.popFrom(entry) },
                    onOpenAiSetup = { navController.navigate(AiLabsRoute(SettingsTarget.AI_TRANSLATION)) },
                    onOpenHit = { bufferId, msgid, time, eventId ->
                        if (navController.currentBackStackEntry == entry) {
                            val hit = ChatRoute(bufferId, msgid, time, eventId)
                            if (bufferId == pinnedChat.bufferId && eventId != null) {
                                navController.openLocalSearchHit(entry, hit)
                            } else {
                                openRelatedConversation(hit)
                            }
                        }
                    },
                )
            } else {
                SearchScreen(
                    nav = navController,
                    entry = entry,
                    bufferId = route.bufferId,
                    onOpenAiSetup = { navController.navigate(AiLabsRoute(SettingsTarget.AI_TRANSLATION)) },
                )
            }
        }
        composable<GlobalFeedRoute> {
            GlobalFeedScreen(
                onBack = { navController.popBackStack() },
                onOpenAiSetup = { navController.navigate(AiLabsRoute(SettingsTarget.AI_TRANSLATION)) },
                // The search-hit deep-jump path: the canonical row id is identity, the time anchors.
                onOpenMessage = { bufferId, eventId, time ->
                    openRelatedConversation(ChatRoute(bufferId, jumpToTime = time, jumpToEventId = eventId))
                },
            )
        }
        composable<ActivityRoute> {
            ActivityScreen(
                onBack = { navController.popBackStack() },
                onOpenAiSetup = { navController.navigate(AiLabsRoute(SettingsTarget.AI_TRANSLATION)) },
                onOpenMessage = { bufferId, eventId, time ->
                    openRelatedConversation(ChatRoute(bufferId, jumpToTime = time, jumpToEventId = eventId))
                },
            )
        }
        composable<ChannelInfoRoute> { entry ->
            val route = entry.toRoute<ChannelInfoRoute>()
            val previous = navController.previousBackStackEntry
            ChannelInfoScreen(
                bufferId = route.bufferId,
                onBack = { navController.popBackStack() },
                // Member "Message" action opens the DM's QUERY buffer.
                onOpenBuffer = { openRelatedConversation(ChatRoute(it)) },
                returnToChat = previous?.destination?.hasRoute<ChatRoute>() == true && previous.toRoute<ChatRoute>().bufferId == route.bufferId,
                onCreateInvite = { navController.navigate(CreateInviteRoute(it)) },
                onOpenChannelProfile = { navController.navigate(ChannelProfileRoute(it)) },
                onOpenNetworkSettings = {
                    navController.navigate(NetworkSettingsRoute(it, NetworkSettingsTarget.TRUSTED_FILE_HOST))
                },
                onOpenNetworkTools = { navController.navigate(NetworkToolsRoute(it)) },
            )
        }
        composable<CreateInviteRoute> { entry ->
            val route = entry.toRoute<CreateInviteRoute>()
            CreateInviteScreen(
                bufferId = route.bufferId,
                onBack = { navController.popBackStack() },
            )
        }
        composable<CreateContactInviteRoute> { entry ->
            val route = entry.toRoute<CreateContactInviteRoute>()
            CreateContactInviteScreen(
                preferredNetworkId = route.preferredNetworkId,
                onBack = { navController.popBackStack() },
            )
        }
        composable<ImageViewerRoute> { entry ->
            val route = entry.toRoute<ImageViewerRoute>()
            ImageViewerScreen(
                url = route.url,
                networkId = route.networkId,
                onBack = { navController.popBackStack() },
            )
        }
        composable<PhotoAlbumViewerRoute> { entry ->
            val route = remember(entry) { entry.toRoute<PhotoAlbumViewerRoute>() }
            PhotoAlbumViewerScreen(
                urls = route.urls,
                networkId = route.networkId,
                initialIndex = route.initialIndex,
                automaticRemoteMedia = route.automaticRemoteMedia,
                onBack = {
                    if (navController.currentBackStackEntry == entry) navController.popBackStack()
                },
            )
        }
        composable<VideoViewerRoute> { entry ->
            val route = entry.toRoute<VideoViewerRoute>()
            VideoViewerScreen(
                url = route.url,
                networkId = route.networkId,
                onBack = {
                    if (navController.currentBackStackEntry == entry) navController.popBackStack()
                },
            )
        }
        composable<SharePickerRoute> {
            SharePickerScreen(
                // Leave the picker before opening the chat so back returns to the previous screen
                // rather than the (now empty) picker.
                onPicked = { bufferId ->
                    navController.completeShareNavigation(bufferId, pendingShareStore)
                },
                onCancel = { navController.popBackStack() },
            )
        }
        if (pinnedChat == null) {
            composable<AboutRoute> { entry ->
                val chatListEntry =
                    remember(entry, navController) {
                        navController.getBackStackEntry(requireNotNull(ChatListRoute::class.qualifiedName))
                    }
                val chatListViewModel: ChatListViewModel = hiltViewModel(chatListEntry)
                AboutScreen(
                    releaseUpdates = hiltViewModel(chatListEntry),
                    target = entry.toRoute<AboutRoute>().target,
                    onBack = { navController.popBackStack() },
                    onOpenCommunity = {
                        chatListViewModel.requestCommunity()
                        navController.returnToChatList()
                    },
                )
            }
        }
        // Round 5: app-shell / network-management destinations.
        composable<AddNetworkRoute> { entry ->
            val route = entry.toRoute<AddNetworkRoute>()
            val viewModel: AddNetworkViewModel = hiltViewModel(entry)
            LaunchedEffect(viewModel, route) {
                route.prefillHost?.let { viewModel.prefillEndpoint(it, route.prefillPort, route.prefillTls) }
            }
            AddNetworkScreen(
                onBack = { navController.popBackStack() },
                onScanInvite = { navController.navigate(QrInviteScannerRoute) },
                onOpenBouncerNetworks = { rootId, created ->
                    navController.navigate(BouncerNetworksRoute(rootId, importAllByDefault = created)) {
                        // The add-flow is replaced by the manager once the soju root exists.
                        popUpTo<AddNetworkRoute> { inclusive = true }
                    }
                },
                viewModel = viewModel,
            )
        }
        composable<BouncerNetworksRoute> { entry ->
            val route = entry.toRoute<BouncerNetworksRoute>()
            val accountEntry =
                remember(entry, navController) {
                    navController.previousBackStackEntry?.takeIf {
                        it.destination.hasRoute<NetworkSettingsRoute>() && it.toRoute<NetworkSettingsRoute>().networkId == route.rootNetworkId
                    }
                }
            val viewModel: BouncerNetworksViewModel = hiltViewModel(accountEntry ?: entry)
            BouncerNetworksScreen(
                rootNetworkId = route.rootNetworkId,
                importAllByDefault = route.importAllByDefault,
                panel = route.panel,
                highlightPanel = route.highlightPanel,
                onBack = { navController.popBackStack() },
                onOpenChild = { navController.navigate(NetworkSettingsRoute(it)) },
                viewModel = viewModel,
            )
        }
        composable<ChannelListRoute> { entry ->
            val route = entry.toRoute<ChannelListRoute>()
            ChannelListScreen(
                networkId = route.networkId,
                onBack = { navController.popBackStack() },
                onOpenChat = { bufferId ->
                    if (navController.currentBackStackEntry == entry) {
                        val target = ChatRoute(bufferId)
                        if (pinnedChat != null) openRelatedConversation(target) else navController.openChat(target, replaceCurrentChat = false)
                    }
                },
            )
        }
    }
    if (pinnedChat != null) return
    // The actual chat-list entry owns data; this root composition owns native presentation objects.
    // Neither the host nor this stable registry belongs to a disposable ChatRoute composition.
    val listEntry = currentChatListPresentationOwner(navController)
    var leftStartupChatList by remember(navController) { mutableStateOf(false) }
    if (listEntry != null) {
        val owner: ChatListViewModel = hiltViewModel(listEntry)
        hiltViewModel<ReleaseUpdateViewModel>(listEntry).play?.let { play ->
            LifecycleResumeEffect(play) {
                play.onResume()
                onPauseOrDispose { play.onPause() }
            }
        }
        if (!leftStartupChatList) {
            if (navController.currentBackStackEntry != listEntry) {
                // Returning from onboarding or another route is not the launcher startup.
                SideEffect { leftStartupChatList = true }
            } else if (launcherStartupReady && chatListVisible) {
                val listState by owner.state.collectAsStateWithLifecycle()
                if (listState.isNormalChatListReady && navController.currentBackStackEntry == listEntry) {
                    ReportDrawn()
                }
            }
        }
        owner.chatPageCache?.let { ChatPresentationHost(it, presentations) }
    }
}

@Composable
private fun ChatRouteContent(
    navController: NavHostController,
    entry: NavBackStackEntry,
    route: ChatRoute,
    chatViewModel: ChatViewModel,
    appearance: AppearanceConfig,
    showBack: Boolean,
    onOpenChat: (ChatRoute) -> Unit,
    directShareReview: DirectShareTextReview? = null,
    pageCache: ChatPageCache? = null,
    presentations: ChatPresentationRegistry? = null,
    onKeyboardNavigate: ChatKeyboardNavigate? = null,
    onKeyboardBlockedChange: (Boolean) -> Unit = {},
    onOpenConversationList: (() -> Unit)? = null,
    onOpenInMotd: (() -> Unit)? = null,
    onOpenAsBubble: (suspend (Long) -> Boolean)? = null,
) {
    ChatTranslationSessionEffect(navController, entry, chatViewModel::clearExternalTranslationSession)
    val visit = remember(chatViewModel) { ChatVisitActions(chatViewModel.returnAnchor, chatViewModel::returnToPosition, chatViewModel::saveQuote) }
    LaunchedEffect(entry, chatViewModel) {
        entry.searchOrigin?.let {
            chatViewModel.attachSearchOrigin(it)
            entry.searchOrigin = null
        }
    }
    val ircLinkViewModel: IrcLinkViewModel = hiltViewModel(entry)
    IrcLinkDialog(
        viewModel = ircLinkViewModel,
        onSetup = { link ->
            if (navController.currentBackStackEntry == entry) {
                navController.navigate(AddNetworkRoute(link.host, link.port, link.tls))
            }
        },
        onOpen = { bufferId ->
            if (navController.currentBackStackEntry == entry && bufferId != route.bufferId) {
                onOpenChat(ChatRoute(bufferId))
            }
        },
    )
    CompositionLocalProvider(
        LocalChatVisitActions provides visit,
        provideChatServices(chatViewModel) { rootId ->
            if (navController.currentBackStackEntry == entry) {
                navController.navigate(NetworkSettingsRoute(rootId))
            }
        },
        LocalOpenIrcChannelLink provides { link ->
            if (navController.currentBackStackEntry == entry) {
                ircLinkViewModel.review(link, route.bufferId)
            }
        },
        LocalOpenPhotoAlbum provides { urls, networkId, initialIndex, automaticRemoteMedia ->
            if (navController.currentBackStackEntry == entry) {
                navController.navigate(PhotoAlbumViewerRoute(urls, networkId, initialIndex, automaticRemoteMedia))
            }
        },
    ) {
        ChatScreen(
            bufferId = route.bufferId,
            directShareReview = directShareReview,
            sharedAttachmentRevision =
                entry.savedStateHandle
                    .getStateFlow("sharedAttachmentRevision", 0L)
                    .collectAsStateWithLifecycle()
                    .value,
            appearance = appearance,
            viewModel = chatViewModel,
            pageCache = pageCache,
            presentations = presentations,
            onBack = { navController.popFrom(entry) },
            showBack = showBack,
            onKeyboardNavigate = onKeyboardNavigate,
            onKeyboardBlockedChange = onKeyboardBlockedChange,
            onOpenConversationList = onOpenConversationList,
            onOpenInMotd = onOpenInMotd,
            onOpenAsBubble = onOpenAsBubble,
            onOpenChannelInfo = { navController.navigate(ChannelInfoRoute(it)) },
            onOpenUserProfile = { navController.navigate(UserProfileRoute(it)) },
            onOpenWallpaperWorkshop = { navController.navigate(WallpaperWorkshopRoute(it)) },
            onOpenSearch = { roomId ->
                if (navController.currentBackStackEntry === entry) {
                    val origin = visit.capture()?.takeIf { it.roomId == roomId }
                    navController.navigate(SearchRoute(roomId))
                    if (origin != null) navController.currentBackStackEntry?.searchOrigin = origin
                }
            },
            onOpenScheduledMessages = { navController.navigate(ScheduledMessagesRoute(it)) { launchSingleTop = true } },
            onOpenMedia = { url, networkId, isVideo -> navController.openMediaViewer(entry, url, networkId, isVideo) },
            onOpenPalette = { palette, sourceLink ->
                navController.navigate(PalettePreviewRoute(encodePalette(palette).decodeToString(), sourceLink = sourceLink))
            },
            onOpenBuffer = { onOpenChat(ChatRoute(it)) },
            onOpenAudioOrigin = { origin -> onOpenChat(ChatRoute(origin.bufferId, origin.msgid, origin.serverTime, origin.eventId)) },
            onOpenChannelList = { navController.navigate(ChannelListRoute(it)) },
            onOpenAccountSetup = { navController.navigate(AccountSetupRoute(it)) },
            onOpenAiSetup = { navController.navigate(AiLabsRoute()) },
            onOpenNetworkSettings = { navController.navigate(NetworkSettingsRoute(it, NetworkSettingsTarget.TRUSTED_FILE_HOST)) },
            onOpenNetworkTools = { navController.navigate(NetworkToolsRoute(it)) },
        )
    }
}

@Composable
internal fun currentChatListPresentationOwner(navController: NavHostController): NavBackStackEntry? {
    val visibleEntries by navController.visibleEntries.collectAsState()
    if (visibleEntries.isEmpty()) return null
    val currentEntry = navController.currentBackStackEntry ?: return null
    val listEntry = remember(navController, currentEntry) { navController.getBackStackEntry<ChatListRoute>() }
    val lifecycle by listEntry.lifecycle.currentStateFlow.collectAsState()
    return listEntry.takeIf { lifecycle.isAtLeast(Lifecycle.State.CREATED) }
}

internal fun NavController.popFrom(entry: NavBackStackEntry) {
    if (currentBackStackEntry === entry) popBackStack()
}

/** The entry owns DCC consent, not the detail pane or its resumed lifecycle. */
internal fun observeDccSendVisit(
    navController: NavController,
    entry: NavBackStackEntry,
    activity: ComponentActivity?,
    clearAttempt: () -> Unit,
): () -> Unit {
    val listener =
        NavController.OnDestinationChangedListener { controller, _, _ ->
            if (controller.currentBackStackEntry != entry) clearAttempt()
        }
    val observer =
        LifecycleEventObserver { _, event ->
            // The Activity also stops during rotation; that does not end the chat visit.
            if (event == Lifecycle.Event.ON_STOP && activity?.isChangingConfigurations == false) clearAttempt()
        }
    navController.addOnDestinationChangedListener(listener)
    activity?.lifecycle?.addObserver(observer)
    return {
        navController.removeOnDestinationChangedListener(listener)
        activity?.lifecycle?.removeObserver(observer)
    }
}

@Composable
internal fun ChatTranslationSessionEffect(
    navController: NavHostController,
    entry: NavBackStackEntry,
    onDeparture: () -> Unit,
) {
    val latestOnDeparture by rememberUpdatedState(onDeparture)
    DisposableEffect(navController, entry) {
        val listener =
            NavController.OnDestinationChangedListener { controller, _, _ ->
                if (controller.currentBackStackEntry != entry) latestOnDeparture()
            }
        navController.addOnDestinationChangedListener(listener)
        onDispose { navController.removeOnDestinationChangedListener(listener) }
    }
}

@Composable
private fun DickordPortalDestinationActiveEffect(
    entry: NavBackStackEntry,
    enabled: Boolean,
    viewModel: DickordPortalViewModel,
) {
    DisposableEffect(entry, enabled, viewModel) {
        val gate =
            ChatForegroundLifecycleGate(
                onResume = {
                    if (enabled) viewModel.setEntryActive(entry.id, true)
                },
                onPause = { viewModel.setEntryActive(entry.id, false) },
            )
        val observer = LifecycleEventObserver { _, event -> gate.onEvent(event) }
        entry.lifecycle.addObserver(observer)
        gate.sync(entry.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
        onDispose {
            entry.lifecycle.removeObserver(observer)
            gate.dispose()
        }
    }
}

@Composable
private fun DickordPortalPane(
    navController: NavHostController,
    portalViewModel: DickordPortalViewModel,
    chatListViewModel: ChatListViewModel,
    selectedBufferId: Long? = null,
    replaceCurrentChat: Boolean = false,
    onChatOpened: () -> Unit,
    onDeleteSelectedConversation: () -> Unit = {},
    onKeyboardNavigate: ChatKeyboardNavigate?,
) {
    DickordPortalScreen(
        viewModel = portalViewModel,
        selectedBufferId = selectedBufferId,
        onKeyboardNavigate = onKeyboardNavigate,
        onBack = navController::returnToChatList,
        onOpenConversation = {
            navController.openChat(ChatRoute(it), replaceCurrentChat)
            onChatOpened()
        },
        onConversationInfo = { navController.navigate(ChannelInfoRoute(it)) },
        onMarkRead = { chatListViewModel.markSelectedRead(listOf(it)) },
        onMarkAllRead = chatListViewModel::markDickordRead,
        onSetMuted = { bufferId, muted -> chatListViewModel.setMuted(bufferId, muted) },
        onSetPinned = { bufferId, pinned -> chatListViewModel.setPinned(bufferId, pinned) },
        onSetArchived = { bufferId, archived -> chatListViewModel.setArchived(bufferId, archived) },
        onDeleteConversation = { row ->
            // Close the canonical selected detail before pending-close hides its list projection.
            if (row.bufferId == selectedBufferId) onDeleteSelectedConversation()
            chatListViewModel.deleteBuffer(row)
        },
    )
}

@Composable
private fun ChatListPane(
    navController: NavHostController,
    chatListEntry: NavBackStackEntry,
    viewModel: ChatListViewModel,
    selectedBufferId: Long? = null,
    replaceCurrentChat: Boolean = false,
    onChatOpened: () -> Unit,
    suppressOnboarding: Boolean = false,
    appContentVisible: Boolean = true,
    onDefaultBufferAvailable: (Long) -> Unit = {},
    onKeyboardNavigate: ChatKeyboardNavigate?,
    onKeyboardBlockedChange: (Boolean) -> Unit = {},
) {
    val owner = LocalLifecycleOwner.current
    val currentEntry by navController.currentBackStackEntryAsState()
    val releaseUpdates: ReleaseUpdateViewModel = hiltViewModel(chatListEntry)
    val update by releaseUpdates.state.collectAsStateWithLifecycle()

    ChatListScreen(
        viewModel = viewModel,
        onKeyboardNavigate = onKeyboardNavigate,
        onKeyboardBlockedChange = onKeyboardBlockedChange,
        onOpenBuffer = {
            navController.openChat(ChatRoute(it), replaceCurrentChat)
            onChatOpened()
        },
        onOpenMessage = { bufferId, eventId, time ->
            navController.openChat(ChatRoute(bufferId, jumpToEventId = eventId, jumpToTime = time), replaceCurrentChat)
            onChatOpened()
        },
        onOpenAudioOrigin = { origin ->
            navController.openChat(
                ChatRoute(
                    bufferId = origin.bufferId,
                    jumpToMsgid = origin.msgid,
                    jumpToTime = origin.serverTime,
                    jumpToEventId = origin.eventId,
                ),
                replaceCurrentChat,
            )
            onChatOpened()
        },
        onOpenSettings = { navController.navigate(SettingsRoute()) },
        availableUpdateVersion = (update as? GitHubUpdate)?.availableVersion,
        playUpdateLabel = (update as? PlayUpdate)?.title,
        onOpenUpdate = { navController.navigate(AboutRoute()) { launchSingleTop = true } },
        onOpenScheduledMessages = { navController.navigate(ScheduledMessagesRoute()) { launchSingleTop = true } },
        onOpenSavedMessages = { navController.navigate(SavedMessagesRoute) { launchSingleTop = true } },
        onOpenSearch = { navController.navigate(SearchRoute()) },
        onOpenFeed = { navController.navigate(GlobalFeedRoute) },
        onOpenActivity = { navController.navigate(ActivityRoute) },
        onOpenDickord = {
            navController.navigate(DickordPortalRoute) { launchSingleTop = true }
        },
        onOpenManageFolders = { navController.navigate(ManageFoldersRoute(it)) },
        onOpenFolderEditor = { navController.navigate(FolderEditorRoute(it)) },
        onOpenOnboarding = { navController.navigate(OnboardingRoute) },
        onOpenNetworkSettings = { navController.navigate(NetworkSettingsRoute(it)) },
        onOpenBouncerSettings = { navController.navigate(NetworkSettingsRoute(it)) },
        onOpenAddNetwork = { navController.navigate(AddNetworkRoute()) },
        onCreateContactInvite = { navController.navigate(CreateContactInviteRoute(it)) },
        onScanInvite = { navController.navigate(QrInviteScannerRoute) },
        onOpenChannelList = { navController.navigate(ChannelListRoute(it)) },
        selectedBufferId = selectedBufferId,
        suppressOnboarding = suppressOnboarding,
        appContentVisible = appContentVisible,
        onDefaultBufferAvailable = onDefaultBufferAvailable,
        // Observe the committed entry for composition and check it synchronously for queued actions.
        newConversationSheetActive = { currentEntry == owner && navController.currentBackStackEntry == owner },
    )
}

internal inline fun NavHostController.openKeyboardChat(
    entry: NavBackStackEntry,
    replaceCurrentChat: Boolean,
    fromHardware: Boolean,
    target: () -> Long?,
): Boolean {
    if (currentBackStackEntry != entry || !entry.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return false
    val id = target() ?: return false
    openChat(ChatRoute(id), replaceCurrentChat)
    if (fromHardware) currentBackStackEntry?.savedStateHandle?.set(CHAT_KEYBOARD_FOCUS, true)
    return true
}

/**
 * Open [route], optionally replacing the chat already on the back stack.
 *
 * Internal rather than private because the gesture overlay performs its own chat jumps from outside
 * the graph, and a second copy of this would be a second set of rules for the same navigation.
 */
internal fun NavHostController.openChat(
    route: ChatRoute,
    replaceCurrentChat: Boolean,
) {
    val replace =
        replaceCurrentChat &&
            currentBackStackEntry?.let { isChatRoutePattern(it.destination.route) } == true
    navigate(route) {
        if (replace) popUpTo<ChatRoute> { inclusive = true }
    }
}

internal fun NavHostController.openDickordNavigator() {
    val currentIsChat =
        currentBackStackEntry?.let { isChatRoutePattern(it.destination.route) } == true
    val portalRouteName = DickordPortalRoute::class.qualifiedName
    if (currentIsChat && previousBackStackEntry?.destination?.route == portalRouteName) {
        popBackStack()
        return
    }
    navigate(DickordPortalRoute) {
        if (currentIsChat) popUpTo<ChatRoute> { inclusive = true }
    }
}

internal fun NavHostController.returnToChatList() {
    if (!popBackStack(requireNotNull(ChatListRoute::class.qualifiedName), inclusive = false)) {
        navigate(ChatListRoute) { launchSingleTop = true }
    }
}

internal fun NavHostController.completeShareNavigation(
    bufferId: Long,
    shares: PendingShareStore? = null,
) {
    val assigned = shares?.peekAttachment(bufferId)
    val fromPicker = currentDestination?.hasRoute<SharePickerRoute>() == true
    if (fromPicker) popBackStack()
    val current = currentBackStackEntry
    if (fromPicker || current?.destination?.hasRoute<ChatRoute>() != true || current.toRoute<ChatRoute>().bufferId != bufferId) {
        openChat(ChatRoute(bufferId), replaceCurrentChat = fromPicker)
    } else if (assigned != null) {
        val state = current.savedStateHandle
        state["sharedAttachmentRevision"] = (state.get<Long>("sharedAttachmentRevision") ?: 0L) + 1
    }
    if (assigned != null) {
        currentBackStackEntry?.lifecycleScope?.launch {
            try {
                assigned.transferred.await()
            } finally {
                shares.discardAttachment(bufferId, assigned)
            }
        }
    }
}

private fun NavHostController.openSettingsResult(destination: SettingsSearchDestination) {
    when (destination) {
        SettingsSearchDestination.Language -> {
            context.openLanguageSettings()
        }

        is SettingsSearchDestination.Network -> {
            val id = destination.networkId
            when (destination.target) {
                NetworkSettingsTarget.TOOLS -> navigate(NetworkToolsRoute(id, highlightPrivacy = true))
                NetworkSettingsTarget.SOJU_NETWORKS -> navigate(BouncerNetworksRoute(id, panel = BouncerPanel.NETWORKS, highlightPanel = true))
                NetworkSettingsTarget.SOJU_CHANNELS -> navigate(BouncerNetworksRoute(id, panel = BouncerPanel.CHANNELS, highlightPanel = true))
                NetworkSettingsTarget.UPSTREAM_SIGN_IN -> navigate(BouncerNetworksRoute(id, panel = BouncerPanel.UPSTREAM_SIGN_IN, highlightPanel = true))
                else -> navigate(NetworkSettingsRoute(id, destination.target))
            }
        }

        is SettingsSearchDestination.Page -> {
            val target = destination.target
            when (destination.page) {
                SettingsSearchPage.ROOT -> navigate(SettingsRoute(target))
                SettingsSearchPage.APPEARANCE -> openAppearanceSearchTarget(target)
                SettingsSearchPage.CHAT -> navigate(ChatSettingsRoute(target))
                SettingsSearchPage.SECURITY -> navigate(SecuritySettingsRoute(target))
                SettingsSearchPage.CHAT_SOUNDS -> navigate(ChatSoundSettingsRoute)
                SettingsSearchPage.DELIVERY -> navigate(DeliverySettingsRoute(target))
                SettingsSearchPage.NOTIFICATIONS -> navigate(NotificationSettingsRoute(target))
                SettingsSearchPage.HISTORY -> navigate(HistorySettingsRoute(target))
                SettingsSearchPage.UPLOADS -> navigate(UploadsSettingsRoute(target))
                SettingsSearchPage.NETWORKS -> navigate(NetworksSettingsRoute(target))
                SettingsSearchPage.BACKUP -> navigate(BackupRestoreRoute(target))
                SettingsSearchPage.LABS -> navigate(LabsRoute(target))
                SettingsSearchPage.AI_LABS -> if (target == SettingsTarget.AI_MODELS) navigate(AiModelLibraryRoute) else navigate(AiLabsRoute(target))
                SettingsSearchPage.ABOUT -> navigate(AboutRoute(target))
            }
        }
    }
}

private fun NavHostController.openAppearanceSearchTarget(target: SettingsTarget) {
    when (target) {
        SettingsTarget.SURFACE_EFFECTS,
        SettingsTarget.MESSAGE_BACKGROUND_OPACITY,
        SettingsTarget.MESSAGE_BACKGROUND_BLUR,
        -> navigate(SurfaceEffectsRoute(target))

        else -> navigate(AppearanceSettingsRoute(target))
    }
}

internal fun NavHostController.openMediaViewer(
    from: NavBackStackEntry,
    url: String,
    networkId: Long?,
    isVideo: Boolean,
) {
    if (currentBackStackEntry != from) return
    if (isVideo) {
        navigate(VideoViewerRoute(url, networkId))
    } else {
        navigate(ImageViewerRoute(url, networkId))
    }
}

internal fun isChatRoutePattern(route: String?): Boolean {
    val chatRouteName = ChatRoute::class.qualifiedName ?: return false
    return route == chatRouteName ||
        route?.startsWith("$chatRouteName/") == true ||
        route?.startsWith("$chatRouteName?") == true
}
