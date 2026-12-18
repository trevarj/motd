package io.github.trevarj.motd.ui.chatlist

import android.graphics.Color
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.trevarj.motd.UiDispatcherResetRule
import io.github.trevarj.motd.data.db.BufferType
import io.github.trevarj.motd.data.db.ChatListRow
import io.github.trevarj.motd.data.prefs.ColorThemePreset
import io.github.trevarj.motd.data.prefs.LayoutDensity
import io.github.trevarj.motd.ui.theme.MotdTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp")
class ChatListArchiveShelfUiTest {
    private val scale = mutableFloatStateOf(1f)
    private val layoutDensity = mutableStateOf(LayoutDensity.COMFORTABLE)
    private val motion =
        object : MotionDurationScale {
            override val scaleFactor get() = scale.floatValue
        }

    @get:Rule(order = 1)
    val dispatcher = UiDispatcherResetRule()

    @get:Rule val compose = createComposeRule(effectContext = motion)

    private val folder get() = compose.onNodeWithTag("chatlist_archived_folder")
    private val rows get() = compose.onNodeWithTag("chatlist_rows")
    private val firstRow get() = compose.onNodeWithTag("chatlist_row_1").getUnclippedBoundsInRoot()

    @Test
    fun accessibilityRevealDuringEarlyReleaseOwnsTheRowAfterSettle() {
        showList()
        val initial = firstRow
        rows.performTouchInput {
            down(center)
            moveBy(Offset(0f, 24.dp.toPx()))
            moveBy(Offset(0f, 24.dp.toPx()))
        }
        advance(32)
        val pulled = firstRow
        assertTrue(pulled.top > initial.top)
        rows.performTouchInput { up() }
        advance(64)
        assertTrue(firstRow.top > initial.top && firstRow.top < pulled.top)
        reveal()
        val open = folder.assertIsDisplayed().getUnclippedBoundsInRoot()
        assertEquals(initial.top, open.top)
        advance(400)
        assertEquals(open, folder.assertIsDisplayed().getUnclippedBoundsInRoot())
        assertEquals(open.bottom + 4.dp, firstRow.top)
        compose.onNodeWithTag("chatlist_archive_announcement").assertTextEquals("Archived chats revealed")
    }

    @Test
    fun reversingAScrollRestoresTheSameShelfAndZeroScaleLeavesTheCardFlatAndClickable() {
        showList()
        val initial = firstRow
        reveal()
        val open = firstRow
        val full = edgeContrast()
        rows.performTouchInput {
            down(center)
            moveBy(Offset(0f, -20.dp.toPx()))
            moveBy(Offset(0f, -16.dp.toPx()))
        }
        advance(32)
        assertTrue(firstRow.top > initial.top && firstRow.top < open.top)
        val partial = edgeContrast()
        assertTrue("Partial edge $partial should be quieter than full edge $full", partial in 1 until full)
        rows.performTouchInput { moveBy(Offset(0f, 36.dp.toPx())) }
        advance(32)
        assertEquals(open, firstRow)
        assertEquals(full, edgeContrast())
        rows.performTouchInput { up() }
        compose.runOnIdle {
            scale.floatValue = 0f
            Snapshot.sendApplyNotifications()
        }
        advance(32)
        assertEquals(open, firstRow)
        assertEquals(0, edgeContrast())
        compose.mainClock.autoAdvance = true
        folder.performClick()
        compose.onNodeWithTag("chatlist_row_99").assertIsDisplayed()
    }

    @Test
    fun completedHoldAccentsTheShelfOnceWithoutReplayingOnLiftOrRemeasurement() {
        showList()
        holdUntilRevealed()
        advance(80)
        val crest = edgeContrast()
        advance(320)
        val settled = edgeContrast()
        assertTrue("The ceramic edge should focus on confirmation: $crest vs $settled", crest > settled && settled > 0)
        val slot = folder.getUnclippedBoundsInRoot()
        val row = firstRow
        val resting = folder.captureToImage().asAndroidBitmap()
        rows.performTouchInput { up() }
        advance(96)
        assertEquals(slot, folder.getUnclippedBoundsInRoot())
        assertEquals(row, firstRow)
        assertTrue("Lifting after confirmation must not launch a second pop", resting.sameAs(folder.captureToImage().asAndroidBitmap()))
        compose.runOnIdle {
            layoutDensity.value = LayoutDensity.COMPACT
            Snapshot.sendApplyNotifications()
        }
        advance(96)
        val compact = folder.getUnclippedBoundsInRoot()
        assertTrue(compact.bottom - compact.top < slot.bottom - slot.top)
        assertEquals(slot.top, compact.top)
        assertEquals(compact.bottom + 4.dp, firstRow.top)
        val resized = folder.captureToImage().asAndroidBitmap()
        advance(320)
        assertTrue("Remeasurement must not replay the landing", resized.sameAs(folder.captureToImage().asAndroidBitmap()))
    }

    @Test
    fun zeroScaleHoldShowsTheFinalFlatFolderImmediately() {
        scale.floatValue = 0f
        showList()
        val top = firstRow.top
        holdUntilRevealed()
        val slot = folder.getUnclippedBoundsInRoot()
        assertEquals(top, slot.top)
        assertEquals(slot.bottom + 4.dp, firstRow.top)
        assertEquals(0, edgeContrast())
        val resting = folder.captureToImage().asAndroidBitmap()
        rows.performTouchInput { up() }
        advance(96)
        assertTrue(resting.sameAs(folder.captureToImage().asAndroidBitmap()))
        advance(320)
        assertTrue(resting.sameAs(folder.captureToImage().asAndroidBitmap()))
    }

    private fun holdUntilRevealed() {
        val height = firstRow.let { it.bottom - it.top }
        rows.performTouchInput {
            down(center)
            moveBy(Offset(0f, height.toPx()))
            moveBy(Offset(0f, height.toPx()))
        }
        advance(32)
        compose.runOnUiThread { ShadowSystemClock.advanceBy(Duration.ofMillis(ArchiveFolderPull.HoldMillis)) }
        advance(ArchiveFolderPull.HoldMillis + 32)
        folder.assertIsDisplayed()
    }

    private fun edgeContrast(): Int {
        val image = folder.captureToImage().asAndroidBitmap()
        val band = with(compose.density) { 8.dp.roundToPx() }
        val x = image.width / 2
        val flat = Color.green(image.getPixel(x, image.height - band))
        return (image.height - band until image.height).sumOf { y -> abs(Color.green(image.getPixel(x, y)) - flat) }
    }

    private fun reveal() {
        val target = compose.onNodeWithTag("chatlist_archive_pull_target").fetchSemanticsNode()
        val action = target.config[SemanticsActions.CustomActions].single { it.label == "Reveal archived chats" }
        compose.runOnIdle {
            assertTrue(action.action())
            Snapshot.sendApplyNotifications()
        }
        advance(32)
    }

    private fun advance(ms: Long) {
        compose.mainClock.advanceTimeBy(ms)
        compose.waitForIdle()
    }

    private fun showList() {
        val chat =
            ChatListRow(
                bufferId = 1,
                networkId = 1,
                networkName = "network",
                displayName = "iris",
                type = BufferType.QUERY,
                pinned = false,
                muted = false,
                lastMessageText = "Meet by the lake?",
                lastMessageSender = "iris",
                lastMessageTime = 1,
                unreadCount = 0,
                mentionCount = 0,
            )
        val state =
            ChatListState(
                rows = (1L..20L).map { chat.copy(bufferId = it) },
                archivedRows = listOf(chat.copy(bufferId = 99, archived = true)),
                loading = false,
                seasonalWordmarksEnabled = false,
            )
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MotdTheme(themePreset = ColorThemePreset.DARK, dynamicColor = false, layoutDensity = layoutDensity.value) {
                    ChatListContent(
                        state = state,
                        onOpenBuffer = {},
                        onOpenSettings = {},
                        onOpenSearch = {},
                        onSetPinned = { _, _ -> },
                        onSetMuted = { _, _ -> },
                        onJoinChannel = { _, _, _ -> },
                        onMessageUser = { _, _ -> },
                    )
                }
            }
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
    }
}
