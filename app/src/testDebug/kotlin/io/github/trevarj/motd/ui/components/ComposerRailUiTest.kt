package io.github.trevarj.motd.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.PlatformTextInputInterceptor
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.platform.PlatformTextInputSession
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTouchHeightIsEqualTo
import androidx.compose.ui.test.assertTouchWidthIsEqualTo
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import io.github.trevarj.motd.UiDispatcherResetRule
import io.github.trevarj.motd.data.prefs.ComposerStyle
import io.github.trevarj.motd.data.prefs.UiIconSet
import io.github.trevarj.motd.irc.format.IRC_BOLD
import io.github.trevarj.motd.irc.format.parseIrcFormatting
import io.github.trevarj.motd.ui.theme.MotdTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs
import kotlin.math.roundToInt

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-w320dp-h640dp")
class ComposerRailUiTest {
    @get:Rule(order = 1)
    val dispatcher = UiDispatcherResetRule()

    @get:Rule
    val compose = createComposeRule()

    private val field get() = compose.onNodeWithTag("chat_composer_field")
    private val tools get() = compose.onNodeWithTag("chat_composer_tools")
    private val rail get() = compose.onNodeWithTag("chat_composer_format_toolbar")
    private val ai get() = compose.onNodeWithTag("chat_composer_toolbar_ai")
    private val back get() = compose.onNodeWithTag("chat_composer_ai_back")
    private val expand get() = compose.onNodeWithTag("chat_composer_format_expand")

    @Test
    fun railShowsScrollPositionOnlyWhenToolsOverflow() {
        var formatting by mutableStateOf(true)
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                    Composer(
                        value = TextFieldValue("Meet me"),
                        onValueChange = {},
                        onSend = {},
                        enabled = true,
                        ircFormattingEnabled = true,
                        showFormattingTools = formatting,
                        onCallInvite = {},
                        onAttachment = {},
                        onUploadDraft = {},
                    )
                }
            }
        }
        tools.performClick()

        fun contrastAtEnds(): Pair<Float, Float> {
            val pill = compose.onNodeWithTag("chat_composer_pill")
            val input = compose.onNodeWithTag("chat_composer_input_row")
            val seam = (input.fetchSemanticsNode().boundsInRoot.top - pill.fetchSemanticsNode().boundsInRoot.top).roundToInt()
            val pixels = pill.captureToImage().toPixelMap()
            val line = seam - with(compose.density) { 2.dp.roundToPx() }
            val below = seam - 1

            fun contrast(x: Int): Float {
                val ink = pixels[x, line]
                val base = pixels[x, below]
                return abs(ink.red - base.red) + abs(ink.green - base.green) + abs(ink.blue - base.blue)
            }

            return contrast(pixels.width / 8) to contrast(pixels.width * 7 / 8)
        }

        val (leftStart, rightStart) = contrastAtEnds()
        assertTrue("The thumb starts at the left of the overflowing rail", leftStart > rightStart + 0.05f)
        compose.onNodeWithTag("chat_composer_upload_draft").performScrollTo()
        val (leftEnd, rightEnd) = contrastAtEnds()
        assertTrue("The thumb follows the scroll to the right", rightEnd > leftEnd + 0.05f)

        compose.runOnIdle { formatting = false }
        val (leftFit, rightFit) = contrastAtEnds()
        assertEquals(0f, leftFit, 0.01f)
        assertEquals(0f, rightFit, 0.01f)
    }

    @Test
    fun serviceSlotAndInputSessionSurviveSuggestionsCaptureAndScrolledAiRoundTrip() {
        val original = TextFieldValue("Meet me", TextRange(0, 4))
        var draft by mutableStateOf(original)
        var autocomplete by mutableStateOf(emptyList<String>())
        var listening by mutableStateOf(false)
        var inputSessions = 0
        val calls = mutableListOf<String>()
        compose.setContent {
            InterceptPlatformTextInput(
                interceptor =
                    object : PlatformTextInputInterceptor {
                        override suspend fun interceptStartInputMethod(
                            request: PlatformTextInputMethodRequest,
                            nextHandler: PlatformTextInputSession,
                        ): Nothing {
                            inputSessions++
                            return nextHandler.startInputMethod(request)
                        }
                    },
            ) {
                MotdTheme(dynamicColor = false, uiIconSet = UiIconSet.LUCIDE) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                        Composer(
                            modifier = Modifier.width(320.dp).testTag("rail_host"),
                            value = draft,
                            onValueChange = { draft = it },
                            onSend = { calls += "send" },
                            enabled = true,
                            imeHeightPx = 200,
                            ircFormattingEnabled = true,
                            onCallInvite = { calls += "invite" },
                            onAttachment = { calls += "attach" },
                            autocomplete = autocomplete,
                            dictation = ComposerDictationActions({ false }, {}, {}, listening, false),
                            leadingAction = { Box(Modifier.size(48.dp).testTag("grid")) },
                            aiTools = ComposerAiTools({ calls += "translate" }, { calls += "fix" }, { calls += "rewrite" }),
                        )
                    }
                }
            }
        }
        compose.onNodeWithTag("rail_host").assertWidthIsEqualTo(320.dp)
        field.performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        val editor = field.assertIsFocused().assertWidthIsEqualTo(96.dp).fetchSemanticsNode()
        val editorBounds = editor.boundsInRoot
        val mic = compose.onNodeWithTag("chat_composer_voice")
        val send = compose.onNodeWithTag("chat_composer_send")
        val grid = compose.onNodeWithTag("grid")
        val micBounds = mic.fetchSemanticsNode().boundsInRoot
        val sendBounds = send.fetchSemanticsNode().boundsInRoot
        val toolsBounds = tools.fetchSemanticsNode().boundsInRoot
        val gridBounds = grid.assertTouchWidthIsEqualTo(48.dp).fetchSemanticsNode().boundsInRoot
        assertEquals(sendBounds.center.y, gridBounds.center.y, 0.5f)
        assertEquals(micBounds.left, editorBounds.right, 0.5f)

        fun assertInputUnchanged() {
            val current = field.assertIsFocused().fetchSemanticsNode()
            assertEquals(editor.id, current.id)
            assertEquals(editorBounds, current.boundsInRoot)
            assertEquals(micBounds, mic.fetchSemanticsNode().boundsInRoot)
            assertEquals(sendBounds, send.fetchSemanticsNode().boundsInRoot)
            assertEquals(toolsBounds, tools.fetchSemanticsNode().boundsInRoot)
            assertEquals(original.selection, current.config[SemanticsProperties.TextSelectionRange])
            compose.runOnIdle {
                assertEquals(1, inputSessions)
                assertEquals(original, draft)
            }
        }

        compose.runOnIdle { autocomplete = listOf("Meeting") }
        grid.assertDoesNotExist()
        assertInputUnchanged()
        compose.runOnIdle {
            autocomplete = emptyList()
            listening = true
        }
        grid.assertDoesNotExist()
        assertEquals(editorBounds, field.fetchSemanticsNode().boundsInRoot)
        compose.runOnIdle { listening = false }
        assertEquals(gridBounds, grid.fetchSemanticsNode().boundsInRoot)
        assertInputUnchanged()
        tools.performClick()
        grid.assertDoesNotExist()
        assertInputUnchanged()
        compose.onNodeWithTag("chat_composer_upload_draft").performScrollTo()
        ai
            .performScrollTo()
            .assertTouchHeightIsEqualTo(48.dp)
            .assertTouchWidthIsEqualTo(48.dp)
            .assertContentDescriptionEquals("AI Tools")
        val originalRail = rail.fetchSemanticsNode().boundsInRoot
        val originalButton = ai.fetchSemanticsNode().boundsInRoot

        fun scrollOffset() = rail.fetchSemanticsNode().config[SemanticsProperties.HorizontalScrollAxisRange].value()
        val offset = scrollOffset()
        assertTrue("Back must restore an actual non-zero offset", offset > 0f)
        ai.performTouchInput { click() }
        compose.onAllNodesWithTag("chat_composer_format_toolbar").assertCountEquals(1)
        compose.onNodeWithTag("chat_format_bold").assertDoesNotExist()
        assertEquals(0f, scrollOffset(), 0f)
        assertEquals(originalRail, rail.fetchSemanticsNode().boundsInRoot)
        back.assertIsDisplayed().assertTouchWidthIsEqualTo(48.dp)
        compose.onNodeWithTag("chat_composer_ai_rewrite").performScrollTo().assertTouchHeightIsEqualTo(48.dp)
        assertInputUnchanged()
        back.performScrollTo().performTouchInput { click() }
        assertEquals(offset, scrollOffset(), 0f)
        assertEquals(originalButton, ai.fetchSemanticsNode().boundsInRoot)
        assertInputUnchanged()
        compose.runOnIdle { assertTrue(calls.isEmpty()) }
        ai.performClick()
        compose.onNodeWithTag("chat_composer_ai_fix").performScrollTo().performTouchInput { click() }
        compose.runOnIdle { assertEquals(listOf("fix"), calls) }
        assertInputUnchanged()
        compose
            .onNodeWithTag("chat_format_bold")
            .performScrollTo()
            .performTouchInput { click() }
            .assertIsSelected()
        compose.runOnIdle {
            val result = parseIrcFormatting(draft.text)
            assertTrue(result.stateAtVisible(0).bold && !result.stateAtVisible(4).bold)
        }
    }

    @Test
    fun acceptedOffersAreConsumedOnceAndStalePagesNeverResurface() {
        var draft by mutableStateOf(TextFieldValue())
        var offer by mutableStateOf<Any?>(null)
        var enabled by mutableStateOf(true)
        var listening by mutableStateOf(false)
        var style by mutableStateOf(ComposerStyle.COMPACT)
        val calls = mutableListOf<String>()
        val translate = ComposerAiTools(translate = { calls += "translate" })
        var available by mutableStateOf<ComposerAiTools?>(translate)
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                Composer(
                    value = draft,
                    onValueChange = { draft = it },
                    onSend = { calls += "send" },
                    enabled = enabled,
                    composerStyle = style,
                    dictation = ComposerDictationActions({ false }, {}, {}, listening, false),
                    aiTools = available,
                    offerAiTools = offer,
                )
            }
        }
        field.performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        tools.performClick()
        ai.assertDoesNotExist()
        tools.performClick()
        val accepted = TextFieldValue("Accepted speech", TextRange(8))
        val first = Any()
        compose.runOnIdle {
            draft = accepted
            offer = first
        }
        field.assertIsFocused()
        back.assertIsDisplayed()
        compose.onNodeWithTag("chat_composer_ai_fix").assertDoesNotExist()
        compose.onNodeWithTag("chat_composer_ai_rewrite").assertDoesNotExist()
        back.performClick()
        ai.assertIsDisplayed()
        tools.performClick()
        compose.runOnIdle {
            offer = null
            available = null
        }
        rail.assertDoesNotExist()
        compose.runOnIdle {
            offer = first
            available = translate
        }
        rail.assertDoesNotExist()
        compose.runOnIdle { offer = Any() }
        back.assertIsDisplayed()
        compose.runOnIdle { listening = true }
        back.assertDoesNotExist()
        compose.runOnIdle { listening = false }
        rail.assertDoesNotExist()
        compose.runOnIdle { style = ComposerStyle.LARGE }
        tools.assertDoesNotExist()
        ai.performClick()
        back.assertIsDisplayed()
        compose.runOnIdle { enabled = false }
        back.assertDoesNotExist()
        compose.runOnIdle { enabled = true }
        ai.performClick()
        compose.runOnIdle { draft = TextFieldValue(" ") }
        back.assertDoesNotExist()
        ai.assertDoesNotExist()
        compose.runOnIdle {
            draft = accepted
            available = ComposerAiTools()
            offer = Any()
        }
        ai.assertDoesNotExist()
        compose.runOnIdle { available = translate }
        ai.assertIsDisplayed()
        compose.runOnIdle { assertTrue(calls.isEmpty()) }
        ai.performClick()
        compose.onNodeWithTag("chat_composer_ai_translate").performClick()
        compose.runOnIdle {
            assertEquals(listOf("translate"), calls)
            assertEquals(accepted, draft)
        }
    }

    @Test
    @Config(qualifiers = "en-w320dp-h891dp")
    fun collapsingDraftThatFitsOnlyWhenExpandedPreservesFarEndScroll() {
        val draft = TextFieldValue("one\ntwo\nthree\nfour\nfive\nsix\nseven")
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                Composer(
                    value = draft,
                    onValueChange = {},
                    onSend = {},
                    enabled = true,
                    ircFormattingEnabled = true,
                    onUploadDraft = {},
                )
            }
        }
        tools.performClick()
        val upload = compose.onNodeWithTag("chat_composer_upload_draft")
        upload.performScrollTo()
        val position =
            expand
                .assertIsDisplayed()
                .fetchSemanticsNode()
                .boundsInRoot.left
        expand.performClick().assertIsSelected()
        assertEquals(position, expand.fetchSemanticsNode().boundsInRoot.left, 0.5f)
        expand.performClick().assertIsNotSelected()
        assertEquals(position, expand.fetchSemanticsNode().boundsInRoot.left, 0.5f)
        upload.assertIsDisplayed()
    }

    @Test
    fun expandFollowsRenderedOverflowThroughSoftWrappingFontChangesAndEditsWhileExpanded() {
        val text = "WWWW ".repeat(10).trimEnd()
        val styled = TextFieldValue("$IRC_BOLD$text$IRC_BOLD", TextRange(1, 5))
        var draft by mutableStateOf(styled)
        var width by mutableStateOf(320.dp)
        var fontScale by mutableStateOf(1f)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                MotdTheme(dynamicColor = false) {
                    Composer(
                        modifier = Modifier.width(width),
                        value = draft,
                        onValueChange = { draft = it },
                        onSend = {},
                        enabled = true,
                        ircFormattingEnabled = true,
                    )
                }
            }
        }

        fun layout(): TextLayoutResult {
            val results = mutableListOf<TextLayoutResult>()
            field.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
            return results.single()
        }
        tools.performClick()
        assertTrue(layout().lineCount in 2..5)
        expand.assertDoesNotExist()
        compose.runOnIdle { width = 200.dp }
        assertTrue(layout().lineCount > 6)
        expand.performScrollTo().assertIsDisplayed()
        compose.runOnIdle { width = 320.dp }
        expand.assertDoesNotExist()
        compose.runOnIdle { fontScale = 2f }
        expand.performScrollTo().performClick().assertIsSelected()
        compose.runOnIdle {
            assertEquals(styled, draft)
            draft = TextFieldValue("ok", TextRange(1))
        }
        expand.assertIsSelected().performClick()
        expand.assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(TextRange(1), draft.selection)
            fontScale = 1f
            draft = TextFieldValue("one\ntwo\nthree\nfour\nfive\nsix\nseven")
        }
        expand.performScrollTo().assertIsNotSelected()
        compose.runOnIdle { draft = TextFieldValue() }
        expand.assertDoesNotExist()
    }
}
