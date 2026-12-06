package io.github.trevarj.motd.ui.nav

import android.content.Context
import android.net.Uri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.ComposeNavigator
import androidx.navigation.compose.composable
import androidx.navigation.createGraph
import androidx.navigation.toRoute
import androidx.test.core.app.ApplicationProvider
import io.github.trevarj.motd.data.prefs.decodePalette
import io.github.trevarj.motd.data.prefs.encodePalette
import io.github.trevarj.motd.ui.share.PendingShare
import io.github.trevarj.motd.ui.share.PendingShareStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class NavGraphTest {
    private val chatRouteName = requireNotNull(ChatRoute::class.qualifiedName)

    @Test
    fun `palette snapshot routes restore and return to the original chat draft`() {
        fun controller() =
            NavHostController(ApplicationProvider.getApplicationContext<Context>()).apply {
                setLifecycleOwner(ResumedOwner())
                setViewModelStore(ViewModelStore())
                navigatorProvider.addNavigator(ComposeNavigator())
            }

        fun NavHostController.installGraph() {
            graph =
                createGraph(startDestination = ChatListRoute) {
                    composable<ChatListRoute> {}
                    composable<ChatRoute> {}
                    composable<PaletteHubRoute> {}
                    composable<PaletteEditorRoute> {}
                    composable<PalettePreviewRoute> {}
                }
        }
        val document = decodePalette(requireNotNull(javaClass.getResourceAsStream("/palettes/duplicate-last-valid.motd-palette.json")).use { it.readBytes() })
        val snapshot = encodePalette(document).decodeToString()
        val original = controller().apply { installGraph() }
        original.navigate(ChatRoute(42))
        original.currentBackStackEntry!!.savedStateHandle["draft"] = "unsent composer"
        val preview = PalettePreviewRoute(snapshot, "https://example.org/theme.motd-palette.json")
        original.navigate(preview)
        val restored =
            controller().apply {
                restoreState(original.saveState())
                installGraph()
            }
        assertEquals(preview, restored.currentBackStackEntry!!.toRoute<PalettePreviewRoute>())
        assertNull(restored.currentBackStackEntry!!.toRoute<PalettePreviewRoute>().catalogId)
        assertNull(restored.currentBackStackEntry!!.toRoute<PalettePreviewRoute>().targetInstalledId)
        assertEquals(
            document,
            decodePalette(
                restored.currentBackStackEntry!!
                    .toRoute<PalettePreviewRoute>()
                    .paletteJson
                    .encodeToByteArray(),
            ),
        )
        assertTrue(restored.popBackStack())
        assertEquals(ChatRoute(42), restored.currentBackStackEntry!!.toRoute<ChatRoute>())
        assertEquals("unsent composer", restored.currentBackStackEntry!!.savedStateHandle.get<String>("draft"))
        restored.navigate(PaletteHubRoute)
        restored.navigate(PaletteEditorRoute(snapshot, document.id))
        assertEquals(document.id, restored.currentBackStackEntry!!.toRoute<PaletteEditorRoute>().editingInstalledId)
        assertTrue(restored.popBackStack())
        assertEquals(PaletteHubRoute, restored.currentBackStackEntry!!.toRoute<PaletteHubRoute>())
    }

    @Test
    fun `chat destination patterns use the drawer style transition`() {
        assertTrue(isChatRoutePattern(chatRouteName))
        assertTrue(isChatRoutePattern("$chatRouteName/{bufferId}"))
        assertTrue(isChatRoutePattern("$chatRouteName?bufferId={bufferId}"))
    }

    @Test
    fun `other and missing destinations retain the shared axis transition`() {
        assertFalse(isChatRoutePattern(ChatListRoute::class.qualifiedName))
        assertFalse(isChatRoutePattern("${ChatRoute::class.qualifiedName}Extra/{bufferId}"))
        assertFalse(isChatRoutePattern(null))
    }

    @Test
    fun `voice settings destinations preserve typed targets and model library route`() {
        val controller =
            NavHostController(ApplicationProvider.getApplicationContext<Context>()).apply {
                setLifecycleOwner(ResumedOwner())
                setViewModelStore(ViewModelStore())
                navigatorProvider.addNavigator(ComposeNavigator())
                graph =
                    createGraph(startDestination = SettingsRoute()) {
                        composable<SettingsRoute> {}
                        composable<AiLabsRoute> {}
                        composable<AiModelLibraryRoute> {}
                    }
            }

        controller.navigate(AiLabsRoute(SettingsTarget.AI_TRANSCRIPTION))
        assertEquals(SettingsTarget.AI_TRANSCRIPTION, controller.currentBackStackEntry!!.toRoute<AiLabsRoute>().target)
        controller.navigate(AiModelLibraryRoute)
        assertEquals(AiModelLibraryRoute, controller.currentBackStackEntry!!.toRoute<AiModelLibraryRoute>())
    }

    @Test
    fun `chat sound overview and cue editor preserve typed back navigation`() {
        val controller =
            NavHostController(ApplicationProvider.getApplicationContext<Context>()).apply {
                setLifecycleOwner(ResumedOwner())
                setViewModelStore(ViewModelStore())
                navigatorProvider.addNavigator(ComposeNavigator())
                graph =
                    createGraph(startDestination = ChatSettingsRoute()) {
                        composable<ChatSettingsRoute> {}
                        composable<ChatSoundSettingsRoute> {}
                        composable<ChatSoundCueEditorRoute> {}
                    }
            }

        controller.navigate(ChatSoundSettingsRoute)
        assertEquals(ChatSoundSettingsRoute, controller.currentBackStackEntry!!.toRoute<ChatSoundSettingsRoute>())
        controller.navigate(ChatSoundCueEditorRoute(ChatSoundCue.RECEIVE))
        assertEquals(ChatSoundCue.RECEIVE, controller.currentBackStackEntry!!.toRoute<ChatSoundCueEditorRoute>().cue)
        assertTrue(controller.popBackStack())
        assertEquals(ChatSoundSettingsRoute, controller.currentBackStackEntry!!.toRoute<ChatSoundSettingsRoute>())
    }

    @Test
    fun `both media viewers restore their URL and network and ignore repeat taps from chat`() {
        fun controller() =
            NavHostController(ApplicationProvider.getApplicationContext<Context>()).apply {
                setLifecycleOwner(ResumedOwner())
                setViewModelStore(ViewModelStore())
                navigatorProvider.addNavigator(ComposeNavigator())
            }

        fun NavHostController.installGraph() {
            graph =
                createGraph(startDestination = ChatListRoute) {
                    composable<ChatListRoute> {}
                    composable<ImageViewerRoute> {}
                    composable<VideoViewerRoute> {}
                }
        }

        fun restored(original: NavHostController) =
            controller().apply {
                restoreState(original.saveState())
                installGraph()
            }

        val original = controller().apply { installGraph() }
        val origin = requireNotNull(original.currentBackStackEntry)
        val url = "https://irc.trevs.site:9443/upload/user/account/123%20media.mp4?x=1&y=2"
        original.openMediaViewer(origin, url, networkId = 42, isVideo = false)
        original.openMediaViewer(origin, url, networkId = 42, isVideo = true)

        val imageViewer = restored(original)
        assertTrue(imageViewer.currentDestination!!.hasRoute<ImageViewerRoute>())
        assertEquals(ImageViewerRoute(url, 42), imageViewer.currentBackStackEntry!!.toRoute<ImageViewerRoute>())
        assertTrue(imageViewer.popBackStack())
        assertEquals(ChatListRoute, imageViewer.currentBackStackEntry!!.toRoute<ChatListRoute>())

        imageViewer.openMediaViewer(requireNotNull(imageViewer.currentBackStackEntry), url, networkId = 42, isVideo = true)
        val videoViewer = restored(imageViewer)
        assertTrue(videoViewer.currentDestination!!.hasRoute<VideoViewerRoute>())
        assertEquals(VideoViewerRoute(url, 42), videoViewer.currentBackStackEntry!!.toRoute<VideoViewerRoute>())
    }

    @Test
    fun `opening another chat pushes its route and keeps the previous chat for back`() {
        val controller =
            NavHostController(ApplicationProvider.getApplicationContext<Context>()).apply {
                setLifecycleOwner(ResumedOwner())
                setViewModelStore(ViewModelStore())
                navigatorProvider.addNavigator(ComposeNavigator())
                graph =
                    createGraph(startDestination = ChatListRoute) {
                        composable<ChatListRoute> {}
                        composable<ChatRoute> {}
                    }
            }

        controller.navigate(ChatRoute(5))
        controller.openChat(ChatRoute(7), replaceCurrentChat = false)

        val chatIds =
            controller.currentBackStack.value.mapNotNull { entry ->
                entry
                    .takeIf { isChatRoutePattern(it.destination.route) }
                    ?.toRoute<ChatRoute>()
                    ?.bufferId
            }
        assertEquals(listOf(5L, 7L), chatIds)
    }

    @Test
    fun `share completion replaces the previous chat for same and different destinations`() {
        for (destination in listOf(5L, 7L)) {
            val controller =
                NavHostController(ApplicationProvider.getApplicationContext<Context>()).apply {
                    setLifecycleOwner(ResumedOwner())
                    setViewModelStore(ViewModelStore())
                    navigatorProvider.addNavigator(ComposeNavigator())
                    graph =
                        createGraph(startDestination = ChatListRoute) {
                            composable<ChatListRoute> {}
                            composable<ChatRoute> {}
                            composable<SharePickerRoute> {}
                        }
                }
            controller.navigate(ChatRoute(5))
            controller.currentBackStackEntry!!.savedStateHandle["draft"] = "unsent original"
            controller.navigate(SharePickerRoute)
            controller.completeShareNavigation(destination)
            assertEquals(destination, controller.currentBackStackEntry!!.toRoute<ChatRoute>().bufferId)
            assertNull(controller.currentBackStackEntry!!.savedStateHandle.get<String>("draft"))
            assertTrue(controller.popBackStack())
            assertEquals(ChatListRoute, controller.currentBackStackEntry!!.toRoute<ChatListRoute>())
        }
    }

    @Test
    fun `direct share wakes an existing destination and preserves unrelated screens on back`() {
        val controller = portalController()
        val shares = PendingShareStore()
        controller.navigate(ChatRoute(5))
        val owner = controller.currentBackStackEntry!!
        owner.savedStateHandle["draft"] = "keep me"
        val file = PendingShare.File(Uri.parse("content://files/1"), "image/png")
        repeat(2) {
            assertTrue(shares.assignAttachment(5, file))
            controller.completeShareNavigation(5, shares)
            assertEquals(owner, controller.currentBackStackEntry)
            assertEquals("keep me", owner.savedStateHandle.get<String>("draft"))
            assertEquals(it + 1L, owner.savedStateHandle.get<Long>("sharedAttachmentRevision"))
            assertEquals(file, shares.consumeAttachment(5)?.share)
        }
        controller.navigate(SearchRoute())
        controller.completeShareNavigation(7, shares)
        assertTrue(controller.popBackStack())
        assertEquals(SearchRoute(), controller.currentBackStackEntry!!.toRoute<SearchRoute>())
    }

    @Test
    fun `replacement request over portal preserves portal and earlier chat with all jump fields`() {
        val controller = portalController()
        val earlier = ChatRoute(5)
        val target =
            ChatRoute(
                bufferId = 7,
                jumpToMsgid = "msgid-7",
                jumpToTime = 1_725_000_000_000,
                jumpToEventId = 77,
            )

        controller.navigate(earlier)
        controller.navigate(DickordPortalRoute)
        controller.openChat(target, replaceCurrentChat = true)

        assertEquals(target, controller.currentBackStackEntry!!.toRoute<ChatRoute>())
        assertTrue(controller.popBackStack())
        assertEquals(DickordPortalRoute, controller.currentBackStackEntry!!.toRoute<DickordPortalRoute>())
        assertTrue(controller.popBackStack())
        assertEquals(earlier, controller.currentBackStackEntry!!.toRoute<ChatRoute>())
    }

    @Test
    fun `share completion over portal preserves portal and earlier chat`() {
        val controller = portalController()
        controller.navigate(ChatRoute(5))
        controller.navigate(DickordPortalRoute)
        controller.navigate(SharePickerRoute)

        controller.completeShareNavigation(bufferId = 7)

        assertEquals(7L, controller.currentBackStackEntry!!.toRoute<ChatRoute>().bufferId)
        assertTrue(controller.popBackStack())
        assertEquals(DickordPortalRoute, controller.currentBackStackEntry!!.toRoute<DickordPortalRoute>())
        assertTrue(controller.popBackStack())
        assertEquals(5L, controller.currentBackStackEntry!!.toRoute<ChatRoute>().bufferId)
    }

    @Test
    fun `portal chat returns to its immediately preceding navigator`() {
        val controller = portalController()
        controller.navigate(DickordPortalRoute)
        controller.openChat(ChatRoute(7), replaceCurrentChat = false)

        controller.openDickordNavigator()

        assertEquals(DickordPortalRoute, controller.currentBackStackEntry!!.toRoute<DickordPortalRoute>())
        assertTrue(controller.popBackStack())
        assertEquals(ChatListRoute, controller.currentBackStackEntry!!.toRoute<ChatListRoute>())
    }

    @Test
    fun `returning after wide portal chat replacement leaves no removed detail on back stack`() {
        val controller = portalController()
        controller.navigate(ChatRoute(5))
        controller.navigate(DickordPortalRoute)
        controller.openChat(ChatRoute(7), replaceCurrentChat = false)
        controller.openChat(ChatRoute(9), replaceCurrentChat = true)

        controller.openDickordNavigator()

        assertEquals(DickordPortalRoute, controller.currentBackStackEntry!!.toRoute<DickordPortalRoute>())
        val remainingChatIds =
            controller.currentBackStack.value.mapNotNull { entry ->
                entry.takeIf { isChatRoutePattern(it.destination.route) }?.toRoute<ChatRoute>()?.bufferId
            }
        assertEquals(listOf(5L), remainingChatIds)
        assertTrue(controller.popBackStack())
        assertEquals(5L, controller.currentBackStackEntry!!.toRoute<ChatRoute>().bufferId)
    }

    @Test
    fun `opening navigator replaces only current chat across an unrelated source`() {
        val controller = portalController()
        controller.navigate(ChatRoute(5))
        controller.navigate(SearchRoute())
        controller.navigate(ChatRoute(7, jumpToMsgid = "search-hit", jumpToTime = 99, jumpToEventId = 11))

        controller.openDickordNavigator()

        assertEquals(DickordPortalRoute, controller.currentBackStackEntry!!.toRoute<DickordPortalRoute>())
        assertTrue(controller.popBackStack())
        assertEquals(SearchRoute(), controller.currentBackStackEntry!!.toRoute<SearchRoute>())
        assertTrue(controller.popBackStack())
        assertEquals(5L, controller.currentBackStackEntry!!.toRoute<ChatRoute>().bufferId)
    }

    @Test
    fun `disabled portal restoration returns to chat list root`() {
        val controller = portalController()
        controller.navigate(ChatRoute(5))
        controller.navigate(DickordPortalRoute)

        controller.returnToChatList()

        assertEquals(ChatListRoute, controller.currentBackStackEntry!!.toRoute<ChatListRoute>())
        assertFalse(controller.popBackStack())
    }

    @Test
    fun `search jump keeps every target field and returns to search`() {
        val controller = portalController()
        val target = ChatRoute(7, jumpToMsgid = "search-hit", jumpToTime = 99, jumpToEventId = 11)
        controller.navigate(SearchRoute())

        controller.navigate(target)

        assertEquals(target, controller.currentBackStackEntry!!.toRoute<ChatRoute>())
        assertTrue(controller.popBackStack())
        assertEquals(SearchRoute(), controller.currentBackStackEntry!!.toRoute<SearchRoute>())
    }

    private fun portalController() =
        NavHostController(ApplicationProvider.getApplicationContext<Context>()).apply {
            setLifecycleOwner(ResumedOwner())
            setViewModelStore(ViewModelStore())
            navigatorProvider.addNavigator(ComposeNavigator())
            graph =
                createGraph(startDestination = ChatListRoute) {
                    composable<ChatListRoute> {}
                    composable<ChatRoute> {}
                    composable<DickordPortalRoute> {}
                    composable<SearchRoute> {}
                    composable<SharePickerRoute> {}
                }
        }

    private class ResumedOwner : LifecycleOwner {
        private val registry = LifecycleRegistry(this).apply { currentState = Lifecycle.State.RESUMED }
        override val lifecycle: Lifecycle = registry
    }
}
