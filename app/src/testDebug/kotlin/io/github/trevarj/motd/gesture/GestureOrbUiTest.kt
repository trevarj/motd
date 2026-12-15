package io.github.trevarj.motd.gesture

import android.content.res.Configuration
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.down
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.up
import androidx.compose.ui.unit.LayoutDirection
import io.github.trevarj.motd.UiDispatcherResetRule
import io.github.trevarj.motd.data.prefs.AppearanceConfig
import io.github.trevarj.motd.data.prefs.ColorThemePreset
import io.github.trevarj.motd.data.prefs.InstalledPalette
import io.github.trevarj.motd.data.prefs.PaletteChoice
import io.github.trevarj.motd.data.prefs.PaletteColors
import io.github.trevarj.motd.data.prefs.PaletteDocument
import io.github.trevarj.motd.data.prefs.PaletteMode
import io.github.trevarj.motd.gesture.radial.GESTURE_MENU_SCRIM_TAG
import io.github.trevarj.motd.gesture.radial.GESTURE_ORB_TAG
import io.github.trevarj.motd.gesture.radial.GESTURE_PALETTE_TAG
import io.github.trevarj.motd.gesture.radial.GestureMenuPreview
import io.github.trevarj.motd.gesture.radial.GestureOrbSurface
import io.github.trevarj.motd.gesture.radial.OrbPlacement
import io.github.trevarj.motd.gesture.radial.RadialEntry
import io.github.trevarj.motd.gesture.radial.gestureAccent
import io.github.trevarj.motd.gesture.radial.gestureMenuSliceTag
import io.github.trevarj.motd.ui.settings.labs.GESTURE_EDITOR_ACTION_SHEET_TAG
import io.github.trevarj.motd.ui.settings.labs.GestureEditorCallbacks
import io.github.trevarj.motd.ui.settings.labs.GestureEditorUiState
import io.github.trevarj.motd.ui.settings.labs.GestureMenuEditorContent
import io.github.trevarj.motd.ui.settings.labs.GestureNodeKind
import io.github.trevarj.motd.ui.settings.labs.IconPickerDialog
import io.github.trevarj.motd.ui.settings.labs.gestureEditorRows
import io.github.trevarj.motd.ui.theme.MotdTheme
import io.github.trevarj.motd.ui.theme.themeIdentityPalette
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp")
class GestureOrbUiTest {
    @get:Rule(order = 1)
    val uiDispatcher = UiDispatcherResetRule()

    @get:Rule
    val compose = createComposeRule()

    private val menu =
        RadialEntry(
            id = "root",
            label = "Menu",
            icon = GestureIcon.MENU,
            children =
                listOf(
                    RadialEntry("jump", "Chats", GestureIcon.CHAT, action = GestureAction.OpenChatList),
                    RadialEntry(
                        id = "tools",
                        label = "Tools",
                        icon = GestureIcon.FOLDER,
                        children =
                            listOf(
                                RadialEntry("search", "Search", GestureIcon.SEARCH, action = GestureAction.OpenSearch),
                                RadialEntry("people", "People", GestureIcon.FOLDER, isBranch = true),
                            ),
                    ),
                ),
        )

    private var backDispatcher: OnBackPressedDispatcher? = null

    private fun setSurface(
        enabled: Boolean = true,
        accessible: Boolean = false,
        executed: MutableList<GestureAction> = mutableListOf(),
        direction: LayoutDirection = LayoutDirection.Ltr,
        resolveMenu: suspend () -> RadialEntry = { menu },
    ) {
        compose.setContent {
            backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            MotdTheme(dynamicColor = false) {
                var placement by remember { mutableStateOf(OrbPlacement()) }
                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                    GestureOrbSurface(
                        enabled = enabled,
                        placement = placement,
                        accent = androidx.compose.material3.MaterialTheme.colorScheme.primary,
                        resolveMenu = resolveMenu,
                        onExecute = { executed += it },
                        onPlacementChange = { placement = it },
                        accessible = accessible,
                    )
                }
            }
        }
    }

    @Test
    fun accentFollowsIndependentActiveSlotInForcedAndSystemModes() {
        val colors =
            PaletteColors(
                primary = "#336699",
                secondary = "#663399",
                tertiary = "#996633",
                background = "#101010",
                surface = "#202020",
                surfaceContainer = "#303030",
                onBackground = "#FFFFFF",
                onSurface = "#FFFFFF",
                onSurfaceVariant = "#CCCCCC",
                outlineVariant = "#888888",
                nicknameColors = listOf("#EEAA44"),
            )
        val appearance =
            mutableStateOf(
                AppearanceConfig(
                    lightPalette = PaletteChoice(ColorThemePreset.GRUVBOX_LIGHT),
                    darkPalette = PaletteChoice(installedId = "orb-dark"),
                    customPalettes = listOf(InstalledPalette(PaletteDocument("orb-dark", "Orb", 1, dark = colors))),
                ),
            )
        val osDark = mutableStateOf(false)
        var accent = Color.Unspecified
        compose.setContent {
            val configuration =
                Configuration(LocalConfiguration.current).apply {
                    uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                        if (osDark.value) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
                }
            CompositionLocalProvider(LocalConfiguration provides configuration) {
                MotdTheme(dynamicColor = false) {
                    val current = gestureAccent(appearance.value)
                    SideEffect { accent = current }
                }
            }
        }
        for (mode in PaletteMode.entries) {
            for (systemDark in listOf(false, true)) {
                compose.runOnUiThread {
                    appearance.value = appearance.value.copy(paletteMode = mode)
                    osDark.value = systemDark
                }
                compose.waitForIdle()
                val dark = mode == PaletteMode.DARK || (mode == PaletteMode.SYSTEM && systemDark)
                assertEquals(
                    if (dark) Color(0xFFEEAA44) else themeIdentityPalette(ColorThemePreset.GRUVBOX_LIGHT).first(),
                    accent,
                )
            }
        }
    }

    @Test
    fun labOff_showsNoOrbAtAll() {
        setSurface(enabled = false)

        assertEquals(0, compose.onAllNodesWithTag(GESTURE_ORB_TAG).fetchSemanticsNodes().size)
    }

    @Test
    fun labOn_docksTheOrbAtTheScreenEdge() {
        setSurface()

        compose.onNodeWithTag(GESTURE_ORB_TAG).assertIsDisplayed()
    }

    @Test
    fun previewInspectsEmptyDraftSubmenusAndFictionalProvidersWithoutLeaving() {
        val root = mutableStateOf(GestureNode.Submenu("root", "Menu"))
        var dismissals = 0
        compose.setContent {
            MotdTheme(dynamicColor = false) { GestureMenuPreview(root.value) { dismissals++ } }
        }
        compose.onNodeWithText("This draft has no entries.", substring = true).assertExists()
        compose.runOnIdle {
            root.value =
                GestureNode.Submenu(
                    "root",
                    "Menu",
                    children =
                        listOf(
                            GestureNode.Submenu("tools", "Tools", children = listOf(GestureNode.Leaf("search", "Search", action = GestureAction.OpenSearch))),
                            GestureNode.Provider("people", "People", kind = GestureProviderKind.FRIENDS, limit = 2),
                        ),
                )
        }
        compose.onNodeWithTag("gesture_preview_inspect_tools").performScrollTo().performClick()
        compose.onNodeWithTag("gesture_preview_inspect_search").performScrollTo().performClick()
        compose.onNodeWithText("Inspecting: Search", substring = true).assertExists()
        compose.onNodeWithText("Back").performScrollTo().performClick()
        compose.onNodeWithTag("gesture_preview_inspect_people").performScrollTo().performClick()
        compose.onNodeWithTag("gesture_preview_inspect_people-example-1").performScrollTo().performClick()
        compose.onNodeWithText("Inspecting: Example 2", substring = true).assertExists()
        compose.onNodeWithTag("gesture_menu_preview").assertIsDisplayed()
        compose.runOnIdle { assertEquals(0, dismissals) }
    }

    @Test
    fun iconPickerUsesActualSelectedStateAndOneChoiceCallback() {
        val selected = mutableStateOf(GestureIcon.MENU)
        val choices = mutableListOf<GestureIcon>()
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                IconPickerDialog(selected.value, {
                    selected.value = it
                    choices += it
                }, {})
            }
        }
        compose.onNodeWithTag("gesture_editor_icon_menu").assertIsSelected()
        compose
            .onNodeWithTag("gesture_editor_icon_star")
            .performScrollTo()
            .performClick()
            .assertIsSelected()
        compose.onNodeWithTag("gesture_editor_icon_menu").assertIsNotSelected()
        compose.runOnIdle { assertEquals(listOf(GestureIcon.STAR), choices) }
    }

    @Test
    fun emptyNestedRingAddsAnEditableActionWithoutOpeningOverflow() {
        var menuConfig by mutableStateOf(
            GestureMenuConfig(
                root =
                    GestureNode.Submenu(
                        id = "root",
                        label = "Main ring",
                        children = listOf(GestureNode.Submenu(id = "tools", label = "Tools")),
                    ),
            ),
        )
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                GestureMenuEditorContent(
                    state = GestureEditorUiState(loaded = true, rows = gestureEditorRows(menuConfig)),
                    onBack = {},
                    callbacks =
                        GestureEditorCallbacks(
                            onAddChild = { parentId, kind ->
                                assertEquals(GestureNodeKind.LEAF, kind)
                                menuConfig =
                                    menuConfig.addChild(
                                        parentId,
                                        GestureNode.Leaf(id = "new", label = "New shortcut", action = GestureAction.OpenChatList),
                                    )
                            },
                        ),
                )
            }
        }

        val addAction = compose.onNodeWithTag("gesture_editor_add_action_tools")
        addAction.assertIsDisplayed().performClick()
        addAction.assertDoesNotExist()
        compose.onNodeWithText("New shortcut").performClick()
        compose.onNodeWithTag(GESTURE_EDITOR_ACTION_SHEET_TAG, useUnmergedTree = true).assertExists()
    }

    @Test
    fun holdingTheOrb_opensTheRingButReleaseDoesNotOpenThePalette() {
        val executed = mutableListOf<GestureAction>()
        setSurface(executed = executed)
        holdOrb()

        compose.onNodeWithTag(GESTURE_MENU_SCRIM_TAG).assertIsDisplayed()
        compose.onNodeWithTag(gestureMenuSliceTag("jump"), useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag(gestureMenuSliceTag("tools"), useUnmergedTree = true).assertIsDisplayed()

        compose.onNodeWithTag(GESTURE_ORB_TAG).performTouchInput { up() }
        compose.onNodeWithTag(GESTURE_PALETTE_TAG).assertDoesNotExist()
        compose.runOnIdle { assertEquals(emptyList<GestureAction>(), executed) }
    }

    @Test
    fun draggingBeforeTheHold_repositionsTheOrbOnEitherPhysicalSideInRtlWithoutOpeningAMenu() {
        setSurface(direction = LayoutDirection.Rtl)
        val orb = compose.onNodeWithTag(GESTURE_ORB_TAG)
        val right = orb.fetchSemanticsNode().boundsInRoot
        assertTrue(right.left > right.width)
        orb.performTouchInput {
            down(center)
            moveTo(Offset(1f - right.left, center.y))
            up()
        }
        val left = orb.fetchSemanticsNode().boundsInRoot
        assertEquals(0f, left.left, 1f)

        orb.performTouchInput {
            down(center)
            moveTo(Offset(right.right - 1f - left.left, center.y))
            up()
        }
        assertEquals(right.right, orb.fetchSemanticsNode().boundsInRoot.right, 1f)
        compose.onNodeWithTag(GESTURE_PALETTE_TAG).assertDoesNotExist()
        compose.onNodeWithTag(GESTURE_MENU_SCRIM_TAG).assertDoesNotExist()
    }

    @Test
    fun tappingTheInnerSideOfTheOrb_opensTheAnchoredPaletteAndNavigatesEmptyBranches() {
        val executed = mutableListOf<GestureAction>()
        setSurface(executed = executed)

        compose.onNodeWithTag(GESTURE_ORB_TAG).performTouchInput { click(Offset(2f, center.y)) }
        compose.onNodeWithTag(GESTURE_PALETTE_TAG).assertIsDisplayed()
        compose.onNodeWithTag(GESTURE_MENU_SCRIM_TAG).assertDoesNotExist()
        compose.onNodeWithTag(gestureMenuSliceTag("tools")).performClick()
        compose.onNodeWithTag(gestureMenuSliceTag("people")).performClick()
        compose.onNodeWithText("No shortcuts available").assertIsDisplayed()
        compose.onNodeWithContentDescription("Up one level").performClick()
        compose.onNodeWithTag(gestureMenuSliceTag("search")).assertIsDisplayed()
        compose.onNodeWithContentDescription("Close").performClick()
        compose.onNodeWithTag(GESTURE_PALETTE_TAG).assertDoesNotExist()
        compose.runOnIdle { assertEquals(emptyList<GestureAction>(), executed) }
    }

    @Test
    fun releasingOverAnAction_executesItOnceWithoutOpeningThePalette() {
        val executed = mutableListOf<GestureAction>()
        setSurface(executed = executed)
        holdOrb()
        focusJumpSlice()

        compose.onNodeWithTag(GESTURE_ORB_TAG).performTouchInput { up() }
        compose.onNodeWithTag(GESTURE_PALETTE_TAG).assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf(GestureAction.OpenChatList), executed) }
    }

    @Test
    fun cancelledPointer_doesNotExecuteTheFocusedAction() {
        val executed = mutableListOf<GestureAction>()
        setSurface(executed = executed)
        holdOrb()

        focusJumpSlice()
        compose.onNodeWithTag(GESTURE_ORB_TAG).performTouchInput { cancel() }

        compose.onNodeWithTag(GESTURE_MENU_SCRIM_TAG).assertDoesNotExist()
        compose.onNodeWithTag(GESTURE_PALETTE_TAG).assertDoesNotExist()
        compose.runOnIdle { assertEquals(emptyList<GestureAction>(), executed) }
    }

    @Test
    fun backWhileTheRingIsOpen_closesItWithoutExecuting() {
        val executed = mutableListOf<GestureAction>()
        setSurface(executed = executed)

        holdOrb()

        // A back racing an open ring (3-button nav, or an edge swipe past the exclusion rect) must
        // only dismiss the menu; navigating underneath the finger is how the blank-screen race began.
        compose.runOnUiThread { backDispatcher!!.onBackPressed() }
        compose.waitUntil(WAIT_MILLIS) {
            compose.onAllNodesWithTag(GESTURE_MENU_SCRIM_TAG).fetchSemanticsNodes().isEmpty()
        }
        compose.onNodeWithTag(GESTURE_ORB_TAG).performTouchInput { up() }

        assertEquals(emptyList<GestureAction>(), executed)
    }

    @Test
    fun touchExploration_usesTheSamePaletteWithoutCapturingAHold() {
        val executed = mutableListOf<GestureAction>()
        setSurface(accessible = true, executed = executed)
        val orb = compose.onNodeWithTag(GESTURE_ORB_TAG)
        orb.performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(1_000)
        compose.onNodeWithTag(GESTURE_MENU_SCRIM_TAG).assertDoesNotExist()
        orb.performTouchInput { cancel() }

        orb.performClick()
        compose.onNodeWithTag(GESTURE_PALETTE_TAG).assertIsDisplayed()
        compose.onNodeWithTag(gestureMenuSliceTag("jump")).performClick()
        compose.onNodeWithTag(GESTURE_PALETTE_TAG).assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf(GestureAction.OpenChatList), executed) }
    }

    @Test
    fun markAllRead_runsOnlyAfterExplicitConfirmation() {
        val executed = mutableListOf<GestureAction>()
        val markRead = RadialEntry("read", "Mark all as read", GestureIcon.MENU, action = GestureAction.MarkAllRead)
        setSurface(executed = executed, resolveMenu = { menu.copy(children = listOf(markRead)) })

        val orb = compose.onNodeWithTag(GESTURE_ORB_TAG)
        val entry = compose.onNodeWithTag(gestureMenuSliceTag("read"))
        orb.performClick()
        entry.performClick()
        compose.onNodeWithText("Mark all as read?", ignoreCase = true).assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle { assertEquals(emptyList<GestureAction>(), executed) }

        orb.performClick()
        entry.performClick()
        compose.onNodeWithText("Mark all as read").performClick()
        compose.runOnIdle { assertEquals(listOf(GestureAction.MarkAllRead), executed) }
    }

    @Test
    fun dismissedPalette_ignoresItsLateSnapshotAfterReopening() {
        val late = CompletableDeferred<RadialEntry>()
        var reads = 0
        setSurface(resolveMenu = {
            if (++reads == 1) withContext(NonCancellable) { late.await() } else menu
        })

        val orb = compose.onNodeWithTag(GESTURE_ORB_TAG)
        orb.performClick()
        compose.onNodeWithContentDescription("Close").assertIsDisplayed()
        compose.runOnIdle { assertEquals(1, reads) }
        compose.onNodeWithContentDescription("Close").performClick()
        orb.performClick()
        compose.onNodeWithTag(gestureMenuSliceTag("jump")).assertIsDisplayed()

        compose.runOnIdle { late.complete(menu.copy(label = "Stale", children = emptyList())) }
        compose.onNodeWithTag(gestureMenuSliceTag("jump")).assertIsDisplayed()
        compose.onNodeWithText("Stale").assertDoesNotExist()
        compose.runOnIdle { assertEquals(2, reads) }
    }

    private fun focusJumpSlice() {
        val orb = compose.onNodeWithTag(GESTURE_ORB_TAG)
        val origin = orb.fetchSemanticsNode().boundsInRoot.topLeft
        val target =
            compose
                .onNodeWithTag(gestureMenuSliceTag("jump"), useUnmergedTree = true)
                .fetchSemanticsNode()
                .boundsInRoot.center
        orb.performTouchInput { moveTo(target - origin) }
        compose.onNodeWithText("Release to run").assertIsDisplayed()
    }

    private fun holdOrb() {
        compose.onNodeWithTag(GESTURE_ORB_TAG).performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitUntil(WAIT_MILLIS) {
            compose.onAllNodesWithTag(gestureMenuSliceTag("jump"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private companion object {
        const val WAIT_MILLIS = 5_000L
    }
}
