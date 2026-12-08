package io.github.trevarj.motd.ui.chat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.trevarj.motd.UiDispatcherResetRule
import io.github.trevarj.motd.data.db.MessageKind
import io.github.trevarj.motd.data.prefs.LayoutDensity
import io.github.trevarj.motd.data.sync.LiveMentionArrivals
import io.github.trevarj.motd.ui.components.LocalTwoLineMentionShimmer
import io.github.trevarj.motd.ui.components.MessageBubble
import io.github.trevarj.motd.ui.theme.MotdTheme
import kotlinx.coroutines.flow.MutableSharedFlow
import org.junit.Assert.assertFalse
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
@Config(sdk = [35], qualifiers = "w411dp-h891dp")
class LiveMentionShimmerUiTest {
    private val motionScale =
        object : MotionDurationScale {
            override var scaleFactor by mutableFloatStateOf(1f)
        }

    @get:Rule(order = 0)
    val dispatcher = UiDispatcherResetRule()

    @get:Rule(order = 1)
    val compose = createComposeRule(effectContext = motionScale)

    @Test
    fun liveMentionShimmersOnlyWhileVisibleAndFollowingWithMotionEnabled() {
        val arrivals = MutableSharedFlow<LiveMentionArrivals.Arrival>(extraBufferCapacity = 1)
        var following by mutableStateOf(true)
        var visible by mutableStateOf(false)
        var drawnProgress: (() -> Float)? = null
        val owner =
            object : LifecycleOwner {
                override val lifecycle = LifecycleRegistry(this)
            }
        compose.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                val shimmers = rememberMentionShimmers(arrivals, 1, arrivals, { following }, { visible })
                val progress = shimmers.values.singleOrNull()
                SideEffect { drawnProgress = progress }
                MotdTheme(layoutDensity = LayoutDensity.TWO_LINE, dynamicColor = false, syncSystemBars = false) {
                    Box(Modifier.width(280.dp).testTag("mention")) {
                        CompositionLocalProvider(LocalTwoLineMentionShimmer provides progress) {
                            MessageBubble(
                                sender = "alice",
                                text = "Hey, me",
                                timeMs = 0,
                                formattedTime = "12:34",
                                isSelf = false,
                                kind = MessageKind.PRIVMSG,
                                showSender = true,
                                hasMention = true,
                            )
                        }
                    }
                }
            }
        }
        compose.runOnIdle { owner.lifecycle.currentState = Lifecycle.State.RESUMED }
        compose.waitUntil(5_000) { arrivals.subscriptionCount.value == 1 }
        compose.mainClock.autoAdvance = false
        val row = compose.onNodeWithTag("mention")
        val resting = row.captureToImage().asAndroidBitmap()

        fun arrive(
            id: Long,
            bufferId: Long = 1,
        ) {
            compose.runOnIdle { check(arrivals.tryEmit(LiveMentionArrivals.Arrival(bufferId, id))) }
        }

        fun assertResting() {
            assertTrue(resting.sameAs(row.captureToImage().asAndroidBitmap()))
        }

        fun assertSweeping() {
            repeat(40) {
                compose.mainClock.advanceTimeByFrame()
                val progress = compose.runOnIdle { drawnProgress?.invoke() }
                if (progress != null && progress in 0.25f..0.70f) {
                    assertFalse("a mid-sweep frame differs from the static row", resting.sameAs(row.captureToImage().asAndroidBitmap()))
                    return
                }
            }
            fail("the live mention never reached the middle of its sweep")
        }

        arrive(7)
        compose.mainClock.advanceTimeBy(64)
        assertResting()
        compose.runOnIdle { visible = true }
        assertSweeping()
        compose.mainClock.advanceTimeBy(480)
        assertResting()

        arrive(7)
        compose.mainClock.advanceTimeBy(240)
        assertResting()

        arrive(8, bufferId = 2)
        compose.mainClock.advanceTimeBy(240)
        assertResting()

        compose.runOnIdle { visible = false }
        arrive(9)
        compose.mainClock.advanceTimeBy(64)
        compose.runOnIdle { following = false }
        compose.mainClock.advanceTimeBy(64)
        compose.runOnIdle {
            following = true
            visible = true
        }
        compose.mainClock.advanceTimeBy(240)
        assertResting()

        arrive(10)
        assertSweeping()
        compose.runOnIdle {
            owner.lifecycle.currentState = Lifecycle.State.STARTED
            check(arrivals.tryEmit(LiveMentionArrivals.Arrival(1, 11)))
            owner.lifecycle.currentState = Lifecycle.State.RESUMED
        }
        compose.mainClock.advanceTimeBy(144)
        assertResting()

        compose.runOnIdle { motionScale.scaleFactor = 0f }
        arrive(12)
        compose.mainClock.advanceTimeBy(240)
        assertResting()
    }
}
