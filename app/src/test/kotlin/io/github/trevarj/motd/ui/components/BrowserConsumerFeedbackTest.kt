package io.github.trevarj.motd.ui.components

import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import io.github.trevarj.motd.R
import io.github.trevarj.motd.ui.chat.NickProfileDetails
import io.github.trevarj.motd.ui.imageviewer.VideoViewerScreen
import io.github.trevarj.motd.ui.theme.MotdTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS-w360dp-h640dp")
class BrowserConsumerFeedbackTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun profileHomepageFailureStaysInTheProfileCard() {
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                NickProfileDetails(
                    profile = emptyMap(),
                    profileColor = null,
                    homepage = "https://example.test/",
                    whois = null,
                    presence = null,
                )
            }
        }

        val homepage = compose.onNodeWithTag("nick_profile_homepage")
        homepage.performClick()
        compose.onNodeWithText(text(R.string.chat_link_no_browser)).assertIsDisplayed()
        homepage.assertHasClickAction()
    }

    @Test
    fun videoFallbackShowsBrowserFailureWithoutLeavingTheViewer() {
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                VideoViewerScreen("https://example.test/video.mp4", networkId = null, onBack = {})
            }
        }

        compose.onNodeWithText(text(R.string.chat_link_open_browser)).performClick()
        compose.onNodeWithText(text(R.string.chat_link_no_browser)).assertIsDisplayed()
        compose.onNodeWithTag("video_viewer_failed").assertIsDisplayed()
    }

    private fun text(id: Int) = RuntimeEnvironment.getApplication().getString(id)
}
