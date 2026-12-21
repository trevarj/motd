package io.github.trevarj.motd.ui.imageviewer

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import io.github.trevarj.motd.R
import io.github.trevarj.motd.audio.NetworkMediaHttp
import io.github.trevarj.motd.audio.NetworkMediaRoute
import io.github.trevarj.motd.data.db.NetworkEntity
import io.github.trevarj.motd.data.db.NetworkRole
import io.github.trevarj.motd.data.repo.LinkPreviewFetchPolicy
import io.github.trevarj.motd.ui.components.LocalNetworkMediaHttp
import io.github.trevarj.motd.ui.theme.MotdTheme
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS-w360dp-h640dp")
class VideoViewerSourceFailureTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun httpFailureRetriesThroughTheSourceCardAndInvalidVideoIsAPlaybackError() {
        MockWebServer().use { server ->
            val finishRetry = CountDownLatch(1)
            val attempts = AtomicInteger()
            server.dispatcher =
                object : Dispatcher() {
                    override fun dispatch(request: RecordedRequest): MockResponse =
                        if (attempts.getAndIncrement() == 0) {
                            MockResponse().setResponseCode(416).setHeader("Content-Range", "bytes */42")
                        } else {
                            check(finishRetry.await(10, TimeUnit.SECONDS))
                            MockResponse().setHeader("Content-Type", "video/mp4").setBody("not a supported video".repeat(128))
                        }
                }
            val route =
                NetworkMediaRoute(
                    networkId = 42,
                    endpoint =
                        NetworkEntity(
                            name = "test",
                            host = "irc.example.test",
                            port = 6697,
                            role = NetworkRole.DIRECT,
                            nick = "nick",
                            username = "user",
                            realname = "real",
                        ),
                    proxy = null,
                    proxyError = null,
                    authorizationHeader = null,
                )
            val http = NetworkMediaHttp({ id -> route.takeIf { it.networkId == id } }, LinkPreviewFetchPolicy(enforceDestinationPolicy = false))
            val source = server.url("/video.mp4")
            try {
                compose.setContent {
                    MotdTheme(dynamicColor = false) {
                        CompositionLocalProvider(LocalNetworkMediaHttp provides http) {
                            VideoViewerScreen(source.toString(), networkId = route.networkId, onBack = {})
                        }
                    }
                }

                val sourceTag = "video_viewer_source"
                val card = compose.onNodeWithTag(sourceTag)
                compose.waitUntil(5_000) { compose.onAllNodes(hasTestTag(sourceTag)).fetchSemanticsNodes().isNotEmpty() }
                card.assertIsDisplayed().assertHasClickAction()
                compose.onNodeWithText("${source.host}:${source.port}", useUnmergedTree = true).assertIsDisplayed()
                val failedBounds = card.getUnclippedBoundsInRoot()
                assertEquals(1, server.requestCount)

                card.performClick()
                val progress = SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo.Indeterminate)
                val inCard = hasTestTag(sourceTag) or hasAnyAncestor(hasTestTag(sourceTag))
                compose.onNode(progress and inCard, useUnmergedTree = true).assertIsDisplayed()
                assertEquals(failedBounds, card.getUnclippedBoundsInRoot())
                compose.waitUntil(5_000) { server.requestCount == 2 }

                finishRetry.countDown()
                val playbackError = RuntimeEnvironment.getApplication().getString(R.string.video_viewer_failed)
                compose.waitUntil(5_000) { compose.onAllNodes(hasText(playbackError)).fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithText(playbackError).assertIsDisplayed()
                card.assertDoesNotExist()
                assertEquals(2, server.requestCount)
            } finally {
                finishRetry.countDown()
            }
        }
    }
}
