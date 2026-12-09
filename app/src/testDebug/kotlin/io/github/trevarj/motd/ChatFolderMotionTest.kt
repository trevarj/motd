package io.github.trevarj.motd

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.LayoutDirection
import io.github.trevarj.motd.data.db.ChatFolderEntity
import io.github.trevarj.motd.ui.chatlist.FolderTabStrip
import io.github.trevarj.motd.ui.chatlist.PresentedChatFolder
import io.github.trevarj.motd.ui.chatlist.summarizeFolder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.roundToInt

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp")
class ChatFolderMotionTest {
    private val scale =
        object : MotionDurationScale {
            override var scaleFactor = 1f
        }

    @get:Rule(order = 1)
    val uiDispatcher = UiDispatcherResetRule()

    @get:Rule val compose = createComposeRule(scale)

    private val mentions = mutableStateOf(0)

    @Test
    fun rtlBackingTravelsResizesAndReversesWithoutQueuing() {
        showStrip()
        val all = assertSettled("all")
        select("7")
        compose.mainClock.advanceTimeBy(64)
        val folder = pillEdges("7")
        val moving = paintedEdges()
        assertTrue(moving.first in (folder.first + 1) until all.first)
        assertTrue(moving.last - moving.first in (all.last - all.first + 1) until (folder.last - folder.first))

        select("all")
        val reversed = paintedEdges()
        assertTrue(reversed.first in (folder.first + 1) until all.first)
        compose.mainClock.advanceTimeBy(64)
        assertTrue(paintedEdges().first in (reversed.first + 1) until all.first)
        compose.mainClock.advanceTimeBy(240)
        assertSettled("all")

        select("7")
        compose.mainClock.advanceTimeBy(48)
        assertTrue(paintedEdges().first in (folder.first + 1) until all.first)
        compose.runOnIdle {
            mentions.value = 123
            Snapshot.sendApplyNotifications()
        }
        compose.mainClock.advanceTimeByFrame()
        val resized = assertSettled("7")
        assertTrue(resized.last - resized.first > folder.last - folder.first)
    }

    @Test
    fun zeroScalePaintsTheAcceptedTabOnItsFirstFrame() {
        scale.scaleFactor = 0f
        showStrip()
        assertSettled("all")
        select("7")
        assertSettled("7")
    }

    private fun showStrip() {
        val selected = mutableStateOf<Long?>(null)
        val empty = summarizeFolder(emptyList())
        val entity = ChatFolderEntity(id = 7, displayName = "Engineering", normalizedName = "engineering")
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MaterialTheme(colorScheme = lightColorScheme(secondaryContainer = Color.Magenta)) {
                    FolderTabStrip(
                        folders = listOf(PresentedChatFolder(entity, emptyList(), empty.copy(mentionCount = mentions.value), false)),
                        allSummary = empty,
                        showAllTab = true,
                        dickordSummary = null,
                        activityEnabled = false,
                        mentionsCount = 0,
                        mentionsIncomplete = false,
                        selectedFolderId = selected.value,
                        onSelect = { selected.value = it },
                        onOpenDickord = {},
                        onOpenActivity = {},
                    )
                }
            }
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
    }

    private fun select(key: String) {
        val tab = compose.onNodeWithTag("chatlist_folder_tab_$key")
        tab.performSemanticsAction(SemanticsActions.OnClick) { click ->
            assertTrue(click())
            Snapshot.sendApplyNotifications()
        }
        compose.mainClock.advanceTimeByFrame()
        tab.assertIsSelected()
    }

    private fun assertSettled(key: String): IntRange {
        val target = pillEdges(key)
        val paint = paintedEdges()
        assertEquals(target.first.toFloat(), paint.first.toFloat(), 1f)
        assertEquals(target.last.toFloat(), paint.last.toFloat(), 1f)
        return target
    }

    private fun pillEdges(key: String): IntRange {
        val capsule = compose.onNodeWithTag("chatlist_folder_capsule").fetchSemanticsNode().boundsInRoot
        val pill = compose.onNodeWithTag("chatlist_folder_tab_pill_$key", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        return (pill.left - capsule.left).roundToInt() until (pill.right - capsule.left).roundToInt()
    }

    private fun paintedEdges(): IntRange {
        val bitmap = compose.onNodeWithTag("chatlist_folder_capsule").captureToImage().asAndroidBitmap()
        val xs = 0 until bitmap.width
        val painted = { x: Int -> bitmap.getPixel(x, bitmap.height / 2) == Color.Magenta.toArgb() }
        return xs.first(painted)..xs.last(painted)
    }
}
