package io.github.trevarj.motd.ui.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import io.github.trevarj.motd.UiDispatcherResetRule
import io.github.trevarj.motd.ui.settings.bouncer.BouncerControlCallbacks
import io.github.trevarj.motd.ui.settings.bouncer.BouncerNetworksContent
import io.github.trevarj.motd.ui.settings.bouncer.BouncerNetworksUiState
import io.github.trevarj.motd.ui.theme.MotdTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp")
class BouncerControlMotionUiTest {
    @get:Rule(order = 1)
    val uiDispatcher = UiDispatcherResetRule()

    private var scale = 1f

    @OptIn(ExperimentalTestApi::class)
    @get:Rule
    val compose =
        createComposeRule(
            object : MotionDurationScale {
                override val scaleFactor get() = scale
            },
        )

    @Test fun forwardAndBackMoveOnlyTheIncomingPage() = exerciseNavigation()

    @Test fun disabledMotionShowsBothPagesAtRestImmediately() {
        scale = 0f
        exerciseNavigation()
    }

    private fun exerciseNavigation() {
        var state by mutableStateOf(BouncerNetworksUiState(notice = SettingsMessage.Raw("Network updated")))
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                BouncerNetworksContent(state, {}, BouncerControlCallbacks(onSelectTab = { state = state.copy(selectedTab = it) }))
            }
        }
        val root = compose.onRoot()
        val overview = compose.onNodeWithTag("bouncer_overview")
        val networks = compose.onNodeWithTag("bouncer_networks_panel")
        val open = compose.onNodeWithTag("bouncer_overview_networks")
        val back = compose.onNodeWithTag("settings_back")
        val notice = compose.onNodeWithTag("bouncer_command_notice")
        val connect = compose.onNodeWithText("Connect")

        fun SemanticsNodeInteraction.origin(): Offset {
            val node = fetchSemanticsNode()
            return compose.runOnIdle { node.layoutInfo.coordinates.localToRoot(Offset.Zero) }
        }

        root.captureToImage()
        val backAtRest = back.origin()
        val overviewAtRest = open.origin()
        val noticeAtRest = notice.origin()
        val overviewHeader = connect.origin()
        open.performClick()
        root.captureToImage()
        val networksAtRest = networks.origin()
        val detailHeader = connect.origin()
        back.performClick()
        overview.assertIsDisplayed()

        fun navigate(forward: Boolean) {
            val incoming = if (forward) networks else open
            val outgoing = if (forward) overview else networks
            val resting = if (forward) networksAtRest else overviewAtRest
            (if (forward) open else back).performSemanticsAction(SemanticsActions.OnClick) { click ->
                assertTrue(click())
                Snapshot.sendApplyNotifications()
            }
            val offsets = mutableListOf<Float>()
            repeat(10) {
                compose.mainClock.advanceTimeByFrame()
                root.captureToImage()
                assertEquals(backAtRest, back.origin())
                assertEquals(noticeAtRest, notice.origin())
                if (incoming.isDisplayed()) {
                    outgoing.assertDoesNotExist()
                    assertEquals(if (forward) detailHeader else overviewHeader, connect.origin())
                    val position = incoming.origin()
                    val dx = position.x - resting.x
                    if (scale == 0f) {
                        assertEquals(resting, position)
                        return
                    }
                    offsets += dx
                    if ((forward && dx > 0f) || (!forward && dx < 0f)) return
                }
            }
            fail("Expected visible ${if (forward) "forward" else "back"} navigation; offsets: $offsets px")
        }

        compose.mainClock.autoAdvance = false
        navigate(forward = true)
        navigate(forward = false)
        compose.mainClock.autoAdvance = true
        root.captureToImage()
        assertEquals(overviewAtRest, open.origin())
    }
}
