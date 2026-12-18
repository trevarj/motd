package io.github.trevarj.motd.ui.components

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.PlatformTextInputInterceptor
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.platform.PlatformTextInputSession
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.input.TextFieldValue
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.trevarj.motd.UiDispatcherResetRule
import io.github.trevarj.motd.ui.theme.MotdTheme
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
@Config(sdk = [35], qualifiers = "en-w411dp-h891dp")
class ComposerImeRestoreTest {
    @get:Rule(order = 1)
    val uiDispatcher = UiDispatcherResetRule()

    @get:Rule
    val compose = createComposeRule()

    private val imeHeightPx = mutableStateOf<Int?>(null)
    private val ircFormattingEnabled = mutableStateOf(false)
    private val windowFocused = mutableStateOf(true)
    private val lifecycleOwner =
        object : LifecycleOwner {
            override val lifecycle = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
        }
    private var inputSessions = 0
    private var focusClears = 0
    private var keyboardShows = 0
    private var keyboardHides = 0
    private var originalInputSessions = 0
    private var originalKeyboardShows = 0

    @Test
    fun dismissedFloatingKeyboardStaysHiddenUntilEditorIsTappedAgain() {
        setComposerContent()
        val field = compose.onNodeWithTag("chat_composer_field").performClick().assertIsFocused()

        dispatchImeInsets(visible = true, heightPx = 0)
        field.assertIsFocused()
        compose.runOnIdle {
            assertEquals(1, inputSessions)
            originalInputSessions = inputSessions
            originalKeyboardShows = keyboardShows
        }

        dispatchImeInsets(visible = false, heightPx = 0)
        field.assertIsNotFocused().assertTextEquals("draft")
        compose.mainClock.advanceTimeBy(15_000)
        compose.runOnIdle { ircFormattingEnabled.value = true }
        field.assertIsNotFocused().assertTextEquals("draft")
        compose.runOnIdle {
            assertEquals(1, focusClears)
            assertEquals(originalInputSessions, inputSessions)
            assertEquals(originalKeyboardShows, keyboardShows)
        }

        field.performTouchInput { click() }.assertIsFocused().assertTextEquals("draft")
        compose.runOnIdle { assertEquals(originalInputSessions + 1, inputSessions) }
    }

    @Test
    fun switchingAppsPreservesTheEditorSessionButBackStillDismissesIt() {
        setComposerContent()
        val field = compose.onNodeWithTag("chat_composer_field").performClick().assertIsFocused()
        dispatchImeInsets(visible = true, heightPx = 0)
        compose.runOnIdle {
            originalInputSessions = inputSessions
            originalKeyboardShows = keyboardShows
            windowFocused.value = false
        }

        dispatchImeInsets(visible = false, heightPx = 0)
        field.assertIsFocused().assertTextEquals("draft")
        compose.runOnIdle { windowFocused.value = true }
        field.assertIsFocused()
        dispatchImeInsets(visible = true, heightPx = 0)

        compose.mainClock.autoAdvance = false
        compose.runOnIdle {
            lifecycleOwner.lifecycle.currentState = Lifecycle.State.STARTED
            windowFocused.value = false
        }
        dispatchImeInsets(visible = false, heightPx = 0)
        advanceFrames(2)
        dispatchImeInsets(visible = true, heightPx = 0)
        advanceFrames(2)
        compose.runOnIdle {
            windowFocused.value = true
            lifecycleOwner.lifecycle.currentState = Lifecycle.State.RESUMED
        }
        dispatchImeInsets(visible = false, heightPx = 0)
        compose.mainClock.advanceTimeBy(160)
        field.assertIsFocused().assertTextEquals("draft")
        dispatchImeInsets(visible = true, heightPx = 0)
        compose.mainClock.advanceTimeBy(500)
        compose.runOnIdle {
            assertEquals(0, focusClears)
            assertEquals(originalInputSessions, inputSessions)
            assertEquals(originalKeyboardShows, keyboardShows)
        }

        compose.runOnIdle {
            lifecycleOwner.lifecycle.currentState = Lifecycle.State.STARTED
            lifecycleOwner.lifecycle.currentState = Lifecycle.State.RESUMED
        }
        dispatchImeInsets(visible = false, heightPx = 0)
        compose.mainClock.advanceTimeBy(700)
        field.assertIsNotFocused().assertTextEquals("draft")
    }

    @Test
    fun returnRestoresTheKeyboardWhenAndroidLeavesItHidden() {
        setComposerContent()
        val field = compose.onNodeWithTag("chat_composer_field").performClick().assertIsFocused()
        dispatchImeInsets(visible = true, heightPx = 0)
        compose.mainClock.autoAdvance = false
        compose.runOnIdle {
            originalInputSessions = inputSessions
            originalKeyboardShows = keyboardShows
            lifecycleOwner.lifecycle.currentState = Lifecycle.State.STARTED
            windowFocused.value = false
        }
        dispatchImeInsets(visible = false, heightPx = 0)
        advanceFrames(2)
        compose.runOnIdle { lifecycleOwner.lifecycle.currentState = Lifecycle.State.RESUMED }
        advanceFrames(2)
        compose.mainClock.advanceTimeBy(700)
        compose.runOnIdle {
            assertEquals(originalKeyboardShows, keyboardShows)
            windowFocused.value = true
        }
        advanceFrames(2)
        compose.mainClock.advanceTimeBy(700)
        field.assertIsFocused().assertTextEquals("draft")
        compose.runOnIdle {
            assertEquals(originalKeyboardShows + 1, keyboardShows)
            assertEquals(originalInputSessions, inputSessions)
        }

        dispatchImeInsets(visible = true, heightPx = 0)
        advanceFrames(2)
        dispatchImeInsets(visible = false, heightPx = 0)
        advanceFrames(2)
        field.assertIsNotFocused().assertTextEquals("draft")
        compose.mainClock.advanceTimeBy(700)
        compose.runOnIdle { assertEquals(originalKeyboardShows + 1, keyboardShows) }
    }

    @Test
    fun activatingTheEditorSupersedesAnUnsettledHideAfterReturn() {
        setComposerContent()
        val field = compose.onNodeWithTag("chat_composer_field").performClick().assertIsFocused()
        dispatchImeInsets(visible = true, heightPx = 0)
        compose.mainClock.autoAdvance = false
        compose.runOnIdle {
            lifecycleOwner.lifecycle.currentState = Lifecycle.State.STARTED
            lifecycleOwner.lifecycle.currentState = Lifecycle.State.RESUMED
        }
        dispatchImeInsets(visible = false, heightPx = 0)
        field.performSemanticsAction(SemanticsActions.OnClick)
        compose.mainClock.advanceTimeBy(700)
        field.assertIsFocused().assertTextEquals("draft")
        compose.runOnIdle { assertEquals(0, focusClears) }
    }

    @Test
    fun slowOpeningKeepsFocusAndTheExistingInputConnection() {
        openPickerOverFocusedKeyboard()
        beginRestore()

        // A slow keyboard can take substantially longer than six frames to report any inset.
        advanceFrames(12)
        assertRestoreRequests(retries = 0)
        assertEquals(320, panelHeight())
        compose.onNodeWithTag("chat_composer_field").assertIsFocused()

        listOf(40, 80, 120, 160, 200, 240, 280).forEach { height ->
            val previousPanelHeight = panelHeight()
            compose.runOnIdle {
                imeHeightPx.value = height
                Snapshot.sendApplyNotifications()
            }
            advanceFrames(1)
            compose.waitUntil(timeoutMillis = 5_000) { panelHeight() != previousPanelHeight }
            assertEquals(320, height + panelHeight())
            assertRestoreRequests(retries = 0)
        }
        compose.mainClock.advanceTimeBy(400)
        assertEquals(0, panelHeight())
        assertRestoreRequests(retries = 0)
        compose.onNodeWithTag("chat_composer_field").assertIsFocused()
    }

    @Test
    fun dismissingVisibleImeDuringPickerRestoreCancelsRetry() {
        openPickerOverFocusedKeyboard()
        beginRestore()
        assertRestoreRequests(retries = 0)

        dispatchImeInsets(visible = true, heightPx = 0)
        advanceFrames(2)
        assertEquals(320, panelHeight())
        dispatchImeInsets(visible = false, heightPx = 0)
        advanceFrames(2)

        val field = compose.onNodeWithTag("chat_composer_field")
        field.assertIsNotFocused().assertTextEquals("draft")
        assertEquals(0, panelHeight())
        compose.mainClock.advanceTimeBy(3_500)
        field.assertIsNotFocused().assertTextEquals("draft")
        assertEquals(0, panelHeight())
        compose.runOnIdle {
            assertEquals(1, focusClears)
            assertEquals(originalInputSessions, inputSessions)
            assertEquals(originalKeyboardShows + 1, keyboardShows)
        }
    }

    @Test
    fun fastPickerRoundTripDoesNotConsumeTheNextImeDismissal() {
        openPickerOverFocusedKeyboard(reportImeHidden = false)
        beginRestore()
        compose.mainClock.advanceTimeBy(400)
        assertRestoreRequests(retries = 0)
        val field = compose.onNodeWithTag("chat_composer_field").assertIsFocused()

        compose.runOnIdle { imeHeightPx.value = 0 }
        dispatchImeInsets(visible = false, heightPx = 0)
        advanceFrames(2)

        field.assertIsNotFocused().assertTextEquals("draft")
        assertEquals(0, panelHeight())
        compose.runOnIdle {
            assertEquals(1, focusClears)
            assertEquals(originalInputSessions, inputSessions)
            assertEquals(originalKeyboardShows + 1, keyboardShows)
        }
    }

    @Test
    fun zeroInsetRetriesFocusOnlyAfterTheTimeoutAndCanStillRestore() {
        openPickerOverFocusedKeyboard()
        beginRestore()

        compose.mainClock.advanceTimeBy(1_400)
        assertRestoreRequests(retries = 0)
        compose.onNodeWithTag("chat_composer_field").assertIsFocused()
        assertEquals(320, panelHeight())

        compose.mainClock.advanceTimeBy(200)
        assertRestoreRequests(retries = 1)
        compose.onNodeWithTag("chat_composer_field").assertIsFocused()
        compose.runOnIdle { imeHeightPx.value = 200 }
        // Observe rendered frames, not only virtual time: Android measure/layout is not clock-driven.
        var previousPanelHeight = 320
        val residualHeights = mutableSetOf<Int>()
        for (frame in 1..60) {
            compose.mainClock.advanceTimeByFrame()
            val height = panelHeight()
            assertTrue("The restoring panel must not grow", height in 0..previousPanelHeight)
            previousPanelHeight = height
            if (height in 1..119) residualHeights += height
            assertRestoreRequests(retries = 1)
            compose.onNodeWithTag("chat_composer_field").assertIsFocused()
            if (height == 0) break
        }
        assertTrue("The residual strip must animate after the keyboard arrives", residualHeights.size >= 2)
        assertEquals(0, panelHeight())
        assertRestoreRequests(retries = 1)
    }

    @Test
    fun refusedKeyboardReopensTheCapturedPickerAfterOneRetry() {
        openPickerOverFocusedKeyboard()
        beginRestore()

        compose.mainClock.advanceTimeBy(1_400)
        assertRestoreRequests(retries = 0)
        compose.mainClock.advanceTimeBy(200)
        assertRestoreRequests(retries = 1)
        compose.mainClock.advanceTimeBy(1_600)

        assertEquals(320, panelHeight())
        compose.onNodeWithContentDescription("Close emoji picker").assertExists()
        compose.onNodeWithTag("chat_composer_emoji_picker").assertIsDisplayed()
        compose.mainClock.advanceTimeBy(2_000)
        assertRestoreRequests(retries = 1)
        assertEquals(320, panelHeight())
    }

    @Test
    fun reopeningDuringRestoreCancelsThePendingFocusRetry() {
        openPickerOverFocusedKeyboard()
        beginRestore()
        compose.mainClock.advanceTimeBy(200)
        compose.onNodeWithTag("chat_composer_emoji").performSemanticsAction(SemanticsActions.OnClick)
        advanceFrames(1)

        compose.mainClock.advanceTimeBy(3_500)
        assertEquals(320, panelHeight())
        assertRestoreRequests(retries = 0)
        compose.onNodeWithContentDescription("Close emoji picker").assertExists()
        compose.onNodeWithTag("chat_composer_field").assertIsFocused()

        // A fresh dismissal still restores normally; the cancelled attempt cannot remove its panel.
        beginRestore()
        compose.runOnIdle { imeHeightPx.value = 280 }
        compose.mainClock.advanceTimeBy(400)
        assertEquals(0, panelHeight())
        compose.runOnIdle {
            assertEquals(0, focusClears)
            assertEquals(originalInputSessions, inputSessions)
            assertEquals(originalKeyboardShows + 2, keyboardShows)
        }
    }

    @Test
    fun shorterKeyboardContinuouslyReleasesTheResidualViewport() {
        openPickerOverFocusedKeyboard()
        beginRestore()
        compose.runOnIdle {
            imeHeightPx.value = 120
            Snapshot.sendApplyNotifications()
        }
        advanceFrames(1)
        compose.waitUntil(timeoutMillis = 5_000) { panelHeight() != 320 }
        assertEquals(320, 120 + panelHeight())

        val viewportHeights = mutableListOf(120 + panelHeight())
        for (frame in 1..60) {
            advanceFrames(1)
            val height = panelHeight()
            viewportHeights += 120 + height
            if (height == 0) break
        }
        assertTrue(
            "The viewport must shrink continuously: $viewportHeights",
            viewportHeights.zipWithNext().all { (before, after) -> after <= before },
        )
        assertTrue("The residual strip must animate, not disappear in one jump", viewportHeights.filter { it in 121..319 }.distinct().size >= 2)
        assertEquals(120, viewportHeights.last())
        assertRestoreRequests(retries = 0)
    }

    @Test
    fun dictationFromAClosedKeyboardNeverStartsInputEvenWhenThePreviewIsTapped() {
        setComposerContent(withDictation = true)
        val field = compose.onNodeWithTag("chat_composer_field")
        compose.onNodeWithTag("chat_composer_voice").performSemanticsAction(SemanticsActions.OnClick)
        field.assertIsNotFocused().performTouchInput { click() }
        compose.onNodeWithTag("composer_dictation_stop").performClick()
        field.assertIsNotFocused()
        compose.onNodeWithTag("composer_voice_discard").performClick()
        field.assertIsNotFocused().assertTextEquals("draft")
        compose.runOnIdle {
            assertEquals(0, inputSessions)
            assertEquals(0, keyboardShows)
            assertEquals(0, keyboardHides)
            assertEquals(0, focusClears)
        }
    }

    @Test
    fun dictationKeepsTheOpenKeyboardAndRespectsDismissalDuringFinishing() {
        setComposerContent(withDictation = true)
        val field = compose.onNodeWithTag("chat_composer_field").performClick().assertIsFocused()
        dispatchImeInsets(visible = true, heightPx = 320)
        val shows = compose.runOnIdle { keyboardShows }
        val hides = compose.runOnIdle { keyboardHides }
        val mic = compose.onNodeWithTag("chat_composer_voice")
        val identity = field.fetchSemanticsNode().id
        mic.performSemanticsAction(SemanticsActions.OnClick)
        field.assertIsFocused()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("composer_voice_discard").performClick()
        compose.mainClock.advanceTimeBy(64)
        field.assertIsFocused().assertTextEquals("draft")
        assertEquals(identity, field.fetchSemanticsNode().id)
        mic.performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(1_000)
        compose.onNodeWithTag("composer_voice_hold").performTouchInput { up() }
        compose.mainClock.advanceTimeBy(64)
        compose.onNodeWithTag("composer_dictation_preview").assertTextEquals("draft speaking")
        field.assertIsFocused()
        assertEquals(identity, field.fetchSemanticsNode().id)
        compose.mainClock.autoAdvance = true
        compose.runOnIdle {
            assertEquals(1, inputSessions)
            assertEquals(shows, keyboardShows)
            assertEquals(hides, keyboardHides)
            assertEquals(0, focusClears)
        }

        dispatchImeInsets(visible = false, heightPx = 0)
        field.assertIsNotFocused()
        compose.onNodeWithTag("composer_voice_discard").performClick()
        compose.mainClock.advanceTimeBy(2_000)
        field.assertIsNotFocused().assertTextEquals("draft")
        compose.runOnIdle {
            assertEquals(1, inputSessions)
            assertEquals(shows, keyboardShows)
            assertEquals(1, focusClears)
        }
    }

    private fun setComposerContent(withDictation: Boolean = false) {
        val listening = mutableStateOf(false)
        val finishing = mutableStateOf(false)
        val keyboard =
            object : SoftwareKeyboardController {
                override fun show() {
                    keyboardShows++
                }

                override fun hide() {
                    keyboardHides++
                }
            }
        val inputInterceptor =
            object : PlatformTextInputInterceptor {
                override suspend fun interceptStartInputMethod(
                    request: PlatformTextInputMethodRequest,
                    nextHandler: PlatformTextInputSession,
                ): Nothing {
                    inputSessions++
                    return nextHandler.startInputMethod(request)
                }
            }
        compose.setContent {
            val delegate = LocalFocusManager.current
            val windowInfo = LocalWindowInfo.current
            val testWindowInfo =
                remember(windowInfo) {
                    object : WindowInfo by windowInfo {
                        override val isWindowFocused: Boolean get() = windowFocused.value
                    }
                }
            val focusManager =
                remember(delegate) {
                    object : FocusManager by delegate {
                        override fun clearFocus(force: Boolean) {
                            focusClears++
                            delegate.clearFocus(force)
                        }
                    }
                }
            InterceptPlatformTextInput(interceptor = inputInterceptor) {
                CompositionLocalProvider(
                    LocalFocusManager provides focusManager,
                    LocalSoftwareKeyboardController provides keyboard,
                    LocalWindowInfo provides testWindowInfo,
                    LocalLifecycleOwner provides lifecycleOwner,
                ) {
                    MotdTheme(dynamicColor = false) {
                        Composer(
                            value = TextFieldValue("draft"),
                            onValueChange = {},
                            onSend = {},
                            enabled = true,
                            imeHeightPx = imeHeightPx.value,
                            ircFormattingEnabled = ircFormattingEnabled.value,
                            dictation =
                                if (withDictation) {
                                    ComposerDictationActions(
                                        onStart = {
                                            listening.value = true
                                            true
                                        },
                                        onStop = {
                                            listening.value = false
                                            finishing.value = true
                                        },
                                        onCancel = {
                                            listening.value = false
                                            finishing.value = false
                                        },
                                        listening = listening.value,
                                        finishing = finishing.value,
                                        preview = TextFieldValue("draft speaking"),
                                    )
                                } else {
                                    null
                                },
                        )
                    }
                }
            }
        }
    }

    private fun openPickerOverFocusedKeyboard(reportImeHidden: Boolean = true) {
        imeHeightPx.value = 320
        setComposerContent()
        compose.onNodeWithTag("chat_composer_field").performClick().assertIsFocused()
        dispatchImeInsets(visible = true, heightPx = 320)
        compose.onNodeWithTag("chat_composer_tools").performClick()
        compose.onNodeWithTag("chat_composer_emoji").performClick()
        if (reportImeHidden) {
            compose.runOnIdle { imeHeightPx.value = 0 }
            dispatchImeInsets(visible = false, heightPx = 0)
            assertEquals(320, panelHeight())
        }
        compose.runOnIdle {
            assertEquals(1, inputSessions)
            assertEquals(0, focusClears)
            assertTrue(keyboardHides > 0)
            originalInputSessions = inputSessions
            originalKeyboardShows = keyboardShows
        }
        compose.mainClock.autoAdvance = false
    }

    private fun dispatchImeInsets(
        visible: Boolean,
        heightPx: Int,
    ) {
        val root = compose.onNodeWithTag("chat_composer_field").fetchSemanticsNode().root as ViewRootForTest
        compose.runOnIdle {
            ViewCompat.dispatchApplyWindowInsets(
                root.view,
                WindowInsetsCompat
                    .Builder()
                    .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, heightPx))
                    .setVisible(WindowInsetsCompat.Type.ime(), visible)
                    .build(),
            )
        }
        compose.waitForIdle()
    }

    private fun beginRestore() {
        compose.onNodeWithTag("chat_composer_tools").performSemanticsAction(SemanticsActions.OnClick)
        advanceFrames(3)
    }

    private fun advanceFrames(count: Int) {
        repeat(count) {
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
        }
    }

    private fun panelHeight(): Int =
        compose
            .onNodeWithTag("chat_composer_emoji_panel")
            .fetchSemanticsNode()
            .size.height

    private fun assertRestoreRequests(retries: Int) {
        compose.runOnIdle {
            assertEquals("Only a timed-out zero inset may clear focus", retries, focusClears)
            assertEquals(originalInputSessions + retries, inputSessions)
            assertEquals(originalKeyboardShows + 1 + retries, keyboardShows)
        }
    }
}
