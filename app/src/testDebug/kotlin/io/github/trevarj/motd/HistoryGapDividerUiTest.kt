package io.github.trevarj.motd

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import io.github.trevarj.motd.data.prefs.ColorThemePreset
import io.github.trevarj.motd.data.prefs.WallpaperRenderSpec
import io.github.trevarj.motd.data.prefs.WallpaperSelection
import io.github.trevarj.motd.data.prefs.WallpaperStarters
import io.github.trevarj.motd.ui.chat.ChatWallpaperBackground
import io.github.trevarj.motd.ui.components.CHAT_GAP_DIVIDER_FAILED_TAG
import io.github.trevarj.motd.ui.components.CHAT_GAP_DIVIDER_IDLE_TAG
import io.github.trevarj.motd.ui.components.CHAT_GAP_DIVIDER_LOADING_TAG
import io.github.trevarj.motd.ui.components.CHAT_GAP_DIVIDER_TAG
import io.github.trevarj.motd.ui.components.CHAT_GAP_DIVIDER_UNRECOVERABLE_TAG
import io.github.trevarj.motd.ui.components.HistoryGapDivider
import io.github.trevarj.motd.ui.components.HistoryGapState
import io.github.trevarj.motd.ui.theme.MotdTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The seam divider's four presentation shapes, exercised as a plain component — no timeline, no
 * ViewModel. Loading, Idle, and Failed all share [CHAT_GAP_DIVIDER_TAG] on the root, which is what
 * lets E2E scroll to "the seam" without caring which shape composed; their inner variant tags are
 * only discoverable in the unmerged semantics tree, since the interactive/spinner nodes merge their
 * descendants for accessibility exactly as a real screen reader would see them.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp")
class HistoryGapDividerUiTest {
    @get:Rule(order = 1)
    val uiDispatcher = UiDispatcherResetRule()

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun loadingSharesTheRootTagAndTagsItsSpinner() {
        compose.setContent {
            MotdTheme {
                HistoryGapDivider(state = HistoryGapState.Loading, onLoad = {})
            }
        }

        compose.onNodeWithTag(CHAT_GAP_DIVIDER_TAG).assertIsDisplayed()
        compose.onNodeWithTag(CHAT_GAP_DIVIDER_LOADING_TAG, useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun loadingInkAndSpinnerAreIsolatedFromOppositeToneWallpaper() {
        val dark = mutableStateOf(true)
        val pattern = WallpaperStarters.classic.pattern.copy(intensity = 100)
        compose.setContent {
            MotdTheme(themePreset = if (dark.value) ColorThemePreset.DARK else ColorThemePreset.LIGHT, dynamicColor = false) {
                Box {
                    val backdrop = if (dark.value) Color.White else Color.Black
                    val doodles = if (dark.value) Color.Black else Color.White
                    val wallpaper = WallpaperRenderSpec(WallpaperSelection(), pattern.copy(background = backdrop.toArgb(), ink = doodles.toArgb()))
                    ChatWallpaperBackground(wallpaper, Modifier.matchParentSize(), animate = false)
                    HistoryGapDivider(state = HistoryGapState.Loading, onLoad = {})
                }
            }
        }

        for (night in listOf(true, false)) {
            compose.runOnIdle { dark.value = night }
            val divider = compose.onNodeWithTag(CHAT_GAP_DIVIDER_TAG)
            val bounds = divider.fetchSemanticsNode().boundsInRoot
            val spinner = compose.onNodeWithTag(CHAT_GAP_DIVIDER_LOADING_TAG, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            val pixels = divider.captureToImage().asAndroidBitmap()

            fun isBacked(
                x: Int,
                y: Int,
            ) = (Color(pixels.getPixel(x, y)).luminance() < .5f) == night

            val center = spinner.center - bounds.topLeft
            assertTrue("Wallpaper must not show through the loading ring", isBacked(center.x.toInt(), center.y.toInt()))
            val span = pixels.width / 3 until pixels.width * 2 / 3
            val lines = pixels.height * 2 / 5 until pixels.height * 3 / 5
            val backed = lines.sumOf { y -> span.count { x -> isBacked(x, y) } }
            assertTrue("The label needs its own reading surface", backed > lines.count() * span.count() / 2)
        }
    }

    @Test
    fun idleToLoadingPreservesMeasuredHeight() {
        val state = mutableStateOf<HistoryGapState>(HistoryGapState.Idle)
        compose.setContent {
            MotdTheme {
                HistoryGapDivider(
                    state = state.value,
                    onLoad = { state.value = HistoryGapState.Loading },
                )
            }
        }

        val divider = compose.onNodeWithTag(CHAT_GAP_DIVIDER_TAG)
        val idleHeight = divider.fetchSemanticsNode().boundsInRoot.height
        divider.performClick()
        divider.assertHasNoClickAction()
        compose.onNodeWithTag(CHAT_GAP_DIVIDER_LOADING_TAG, useUnmergedTree = true).assertIsDisplayed()
        assertEquals(
            "Starting a history load must preserve the seam height",
            idleHeight,
            divider.fetchSemanticsNode().boundsInRoot.height,
            0f,
        )
    }

    @Test
    fun idleOffersTheSameLoadTapAsFailedWithStableTagAndMinimumTouchHeight() {
        // Idle is the honest resting state — nothing is fetching this gap yet — but it must still
        // route a tap through the exact same callback ChatViewModel wires Failed's retry to.
        var loads = 0
        compose.setContent {
            MotdTheme {
                HistoryGapDivider(state = HistoryGapState.Idle, onLoad = { loads++ })
            }
        }

        compose
            .onNodeWithTag(CHAT_GAP_DIVIDER_TAG)
            .assertHeightIsAtLeast(48.dp)
            .assertHasClickAction()
            .performClick()
        assertEquals(1, loads)
        compose.onNodeWithTag(CHAT_GAP_DIVIDER_IDLE_TAG, useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun failedOffersARetryTapWithStableTagAndMinimumTouchHeight() {
        var retries = 0
        compose.setContent {
            MotdTheme {
                HistoryGapDivider(state = HistoryGapState.Failed, onLoad = { retries++ })
            }
        }

        compose
            .onNodeWithTag(CHAT_GAP_DIVIDER_TAG)
            .assertHeightIsAtLeast(48.dp)
            .assertHasClickAction()
            .performClick()
        assertEquals(1, retries)
        compose.onNodeWithTag(CHAT_GAP_DIVIDER_FAILED_TAG, useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun unrecoverableIsPermanentAndNonInteractiveUnderItsOwnTag() {
        var loads = 0
        compose.setContent {
            MotdTheme {
                HistoryGapDivider(state = HistoryGapState.Unrecoverable, onLoad = { loads++ })
            }
        }

        // Its own distinct root tag, never the shared recoverable one, and no tap to swallow.
        compose.onNodeWithTag(CHAT_GAP_DIVIDER_UNRECOVERABLE_TAG).assertHasNoClickAction()
        assertEquals(0, loads)
    }
}
