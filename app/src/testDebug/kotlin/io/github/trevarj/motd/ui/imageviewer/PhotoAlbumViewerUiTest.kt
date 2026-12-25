package io.github.trevarj.motd.ui.imageviewer

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import io.github.trevarj.motd.UiDispatcherResetRule
import io.github.trevarj.motd.data.prefs.UiIconSet
import io.github.trevarj.motd.ui.components.LocalAutomaticRemoteMedia
import io.github.trevarj.motd.ui.components.LocalNetworkMediaHttp
import io.github.trevarj.motd.ui.components.RoutedInlineMediaFixture
import io.github.trevarj.motd.ui.components.solidMediaResponse
import io.github.trevarj.motd.ui.nav.ChatListRoute
import io.github.trevarj.motd.ui.nav.MotdRouteHost
import io.github.trevarj.motd.ui.nav.PhotoAlbumViewerRoute
import io.github.trevarj.motd.ui.theme.MotdTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp")
class PhotoAlbumViewerUiTest {
    @get:Rule(order = 1)
    val uiDispatcher = UiDispatcherResetRule()

    @get:Rule val compose = createComposeRule()

    @Test fun album_restores_signed_urls_and_selected_page_without_fetching_other_photos() {
        RoutedInlineMediaFixture().use { fixture ->
            fixture.server.enqueue(solidMediaResponse())
            val route =
                PhotoAlbumViewerRoute(
                    urls =
                        listOf(
                            "http://one.invalid/album-test-1.png?signature=a%2Fb+z&tag=first",
                            "http://two.invalid/album-test-2.png?signature=b%2B%252F+q&tag=second",
                            "http://three.invalid/album-test-3.png?signature=c%26h%3Dx&tag=third",
                        ),
                    networkId = fixture.networkId,
                    initialIndex = null,
                    automaticRemoteMedia = true,
                )
            val automaticRemoteMedia = mutableStateOf(true)
            val restoration = StateRestorationTester(compose)
            lateinit var navController: NavHostController
            restoration.setContent {
                navController = rememberNavController()
                MotdTheme(dynamicColor = false, uiIconSet = UiIconSet.LUCIDE) {
                    CompositionLocalProvider(
                        LocalAutomaticRemoteMedia provides automaticRemoteMedia.value,
                        LocalNetworkMediaHttp provides fixture.http,
                    ) {
                        MotdRouteHost(navController) {
                            composable<ChatListRoute> {}
                            composable<PhotoAlbumViewerRoute> { entry ->
                                val album = entry.toRoute<PhotoAlbumViewerRoute>()
                                PhotoAlbumViewerScreen(album.urls, album.networkId, album.initialIndex, album.automaticRemoteMedia) {
                                    navController.popBackStack()
                                }
                            }
                        }
                    }
                }
            }
            compose.runOnIdle { navController.navigate(route) }
            compose.onNodeWithTag("photo-album-overview-photo-0").assertIsDisplayed()
            assertEquals(0, fixture.server.requestCount)
            compose.runOnIdle { automaticRemoteMedia.value = false }
            compose.onNodeWithTag("photo-album-overview-photo-0").performClick()
            compose.onNodeWithTag("photo-album-viewer-position").assertTextEquals("1 of 3")
            compose.onNodeWithText("Load from one.invalid").assertIsDisplayed()
            compose.onNodeWithTag("photo-album-viewer-next").performClick()
            compose.onNodeWithTag("photo-album-viewer-position").assertTextEquals("2 of 3")
            compose.onNodeWithText("Load from two.invalid").assertIsDisplayed()

            restoration.emulateSavedInstanceStateRestore()
            compose.runOnIdle { assertEquals(route, navController.currentBackStackEntry?.toRoute<PhotoAlbumViewerRoute>()) }
            compose.onNodeWithTag("photo-album-viewer-position").assertTextEquals("2 of 3")
            assertEquals(0, fixture.server.requestCount)
            compose.onNodeWithText("Load from two.invalid").performClick()
            compose.waitUntil(5_000) { fixture.server.requestCount == 1 }
            val request = requireNotNull(fixture.server.takeRequest(1, TimeUnit.SECONDS))
            assertEquals("/album-test-2.png", request.requestUrl?.encodedPath)
            assertEquals("signature=b%2B%252F+q&tag=second", request.requestUrl?.encodedQuery)
            assertEquals(listOf(fixture.networkId), fixture.selectedNetworks.toList())
            compose.onNodeWithTag("photo-album-viewer-previous").performClick()
            compose.onNodeWithTag("photo-album-viewer-position").assertTextEquals("1 of 3")
            compose.onNodeWithContentDescription("Back").performClick()
            compose.onNodeWithTag("photo-album-overview-photo-0").assertIsDisplayed()
        }
    }
}
