package io.github.trevarj.motd.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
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
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.trevarj.motd.UiDispatcherResetRule
import io.github.trevarj.motd.data.prefs.ComfortableBubbleColor
import io.github.trevarj.motd.data.prefs.ComfortableBubbleColorRole
import io.github.trevarj.motd.data.prefs.ComposerStyle
import io.github.trevarj.motd.data.prefs.EffectSurface
import io.github.trevarj.motd.data.prefs.SurfaceEffect
import io.github.trevarj.motd.data.prefs.SurfaceEffects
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
    private val ribbon get() = compose.onNodeWithTag("chat_composer_tools_ribbon")
    private val earlier get() = compose.onNodeWithTag("chat_composer_tools_earlier")
    private val later get() = compose.onNodeWithTag("chat_composer_tools_later")
    private val ai get() = compose.onNodeWithTag("chat_composer_toolbar_ai")
    private val back get() = compose.onNodeWithTag("chat_composer_ai_back")
    private val expand get() = compose.onNodeWithTag("chat_composer_format_expand")

    @Test
    fun ribbonScrollsInBothDirectionsAndOnlyShowsAvailableControls() {
        var formatting by mutableStateOf(true)
        var invites = 0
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
                        onCallInvite = { invites++ },
                        onAttachment = {},
                        onUploadDraft = {},
                    )
                }
            }
        }
        tools.performClick()

        fun scrollRange() = rail.fetchSemanticsNode().config[SemanticsProperties.HorizontalScrollAxisRange]

        fun reachEdge(tag: String) {
            repeat(8) {
                val matches = compose.onAllNodesWithTag(tag)
                if (matches.fetchSemanticsNodes().isEmpty()) return
                compose.onNodeWithTag(tag).performClick()
            }
            error("The ribbon did not reach its edge")
        }

        val full = ribbon.fetchSemanticsNode().boundsInRoot
        val initialViewport = rail.fetchSemanticsNode().boundsInRoot
        val invite = compose.onNodeWithTag("chat_composer_call_invite")
        val attachment = compose.onNodeWithTag("chat_composer_attachment")
        val pixelsPerDp = compose.density.density
        earlier.assertDoesNotExist()
        later.assertIsDisplayed().assertTouchWidthIsEqualTo(48.dp)
        assertEquals(full.left, initialViewport.left, 1f)
        assertEquals(8 * pixelsPerDp, invite.fetchSemanticsNode().boundsInRoot.left - full.left, 1f)
        assertTrue(later.fetchSemanticsNode().boundsInRoot.left >= initialViewport.right)

        fun attachmentCenterX(): Float {
            val node = attachment.fetchSemanticsNode()
            return node.boundsInRoot.center.x
        }

        val before = attachmentCenterX()
        rail.performSemanticsAction(SemanticsActions.ScrollBy) { it(16 * pixelsPerDp, 0f) }
        earlier.assertIsDisplayed()
        assertEquals(before - scrollRange().value(), attachmentCenterX(), 1f)
        earlier.performTouchInput { click() }
        assertEquals(0f, scrollRange().value(), 0f)
        compose.runOnIdle { assertEquals(0, invites) }
        rail.performTouchInput { swipeLeft() }
        assertTrue(scrollRange().value() > 0f)
        assertEquals(full, ribbon.fetchSemanticsNode().boundsInRoot)
        reachEdge("chat_composer_tools_later")
        assertEquals(scrollRange().maxValue(), scrollRange().value(), 0f)
        val finalViewport = rail.fetchSemanticsNode().boundsInRoot
        earlier.assertIsDisplayed()
        assertTrue(earlier.fetchSemanticsNode().boundsInRoot.right <= finalViewport.left)
        assertEquals(full.right, finalViewport.right, 1f)
        later.assertDoesNotExist()
        val upload = compose.onNodeWithTag("chat_composer_upload_draft").assertIsDisplayed()
        assertEquals(8 * pixelsPerDp, full.right - upload.fetchSemanticsNode().boundsInRoot.right, 1f)

        reachEdge("chat_composer_tools_earlier")
        assertEquals(0f, scrollRange().value(), 0f)
        assertEquals(initialViewport, rail.fetchSemanticsNode().boundsInRoot)
        earlier.assertDoesNotExist()
        later.assertIsDisplayed()

        compose.runOnIdle { formatting = false }
        val fitted = ribbon.fetchSemanticsNode().boundsInRoot
        assertTrue(fitted.width < full.width)
        assertEquals(full.left, fitted.left, 0.5f)
        earlier.assertDoesNotExist()
        later.assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "en-w393dp-h720dp")
    fun theRibbonAndShortAiPageStaySeparateFromTheEditorInEitherDirection() {
        var direction by mutableStateOf(LayoutDirection.Ltr)
        var style by mutableStateOf(ComposerStyle.COMFORTABLE)
        compose.setContent {
            MotdTheme(
                dynamicColor = false,
                receivedBubbleColor = ComfortableBubbleColor(ComfortableBubbleColorRole.CUSTOM, Color.Blue.toArgb()),
                surfaceEffects = SurfaceEffects(surfaces = mapOf(EffectSurface.INPUT_BAR to SurfaceEffect(60, 0))),
            ) {
                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                    Box(Modifier.fillMaxSize().background(Color.White), contentAlignment = Alignment.BottomCenter) {
                        ComposerBottomHost(Modifier, PaddingValues(0.dp)) {
                            Composer(
                                value = TextFieldValue("Meet me"),
                                onValueChange = {},
                                onSend = {},
                                enabled = true,
                                composerStyle = style,
                                ircFormattingEnabled = true,
                                leadingAction = if (style == ComposerStyle.COMPACT) ({ Box(Modifier.size(48.dp)) }) else null,
                                aiTools = ComposerAiTools(translate = {}),
                            )
                        }
                    }
                }
            }
        }

        fun assertDetached(short: Boolean) {
            val pill = compose.onNodeWithTag("chat_composer_pill").fetchSemanticsNode().boundsInRoot
            val band = ribbon.fetchSemanticsNode().boundsInRoot
            val dp = compose.density.density
            assertEquals(68 * dp, band.height, 1f)
            assertEquals(8 * dp, pill.top - band.bottom, 1f)
            if (direction == LayoutDirection.Ltr) {
                assertEquals(4 * dp, band.left - pill.left, 1f)
            } else {
                assertEquals(4 * dp, pill.right - band.right, 1f)
            }
            if (short) {
                assertTrue(band.width < pill.width * 0.7f)
                later.assertDoesNotExist()
            } else {
                assertEquals(pill.width - 8 * dp, band.width, 1f)
                val visibleTools = rail.fetchSemanticsNode().boundsInRoot
                val next = later.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
                if (direction == LayoutDirection.Ltr) {
                    assertTrue(next.left >= visibleTools.right)
                } else {
                    assertTrue(next.right <= visibleTools.left)
                }
            }
            val pixels = compose.onRoot().captureToImage().toPixelMap()
            val x = band.center.x.roundToInt()
            val middle = ((band.bottom + pill.top) / 2f).roundToInt()
            assertEquals(Color.White, pixels[x, middle])
            val tint = pixels[x, (band.top + 4 * dp).roundToInt()]
            assertTrue(tint.blue > tint.red && tint.red > 0.1f)
        }

        for (rtl in listOf(false, true)) {
            compose.runOnIdle {
                direction = if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr
                style = if (rtl) ComposerStyle.COMPACT else ComposerStyle.COMFORTABLE
            }
            tools.performSemanticsAction(SemanticsActions.OnClick)
            assertDetached(short = false)
            ai.performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
            assertDetached(short = true)
            back.performSemanticsAction(SemanticsActions.OnClick)
            assertDetached(short = false)
            tools.performSemanticsAction(SemanticsActions.OnClick)
        }
    }

    @Test
    fun floatingToolsFollowTheChatRegionAndReleaseOldTargetsOnResizeAndCapture() {
        var width by mutableStateOf(320.dp)
        var direction by mutableStateOf(LayoutDirection.Ltr)
        var listening by mutableStateOf(false)
        var outside = 0
        var invites = 0
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                        Box(Modifier.fillMaxSize().clickable { outside++ })
                        ComposerBottomHost(Modifier.width(width).testTag("region"), PaddingValues(0.dp)) {
                            Composer(
                                value = TextFieldValue("Meet me"),
                                onValueChange = {},
                                onSend = {},
                                enabled = true,
                                onCallInvite = { invites++ },
                                dictation = ComposerDictationActions({ false }, {}, {}, listening, false),
                            )
                        }
                    }
                }
            }
        }
        val host = compose.onNodeWithTag("region")
        val closed = host.fetchSemanticsNode().boundsInRoot
        tools.performTouchInput { click() }
        val invite = compose.onNodeWithTag("chat_composer_call_invite")
        val oldTarget =
            invite
                .assertIsDisplayed()
                .fetchSemanticsNode()
                .boundsInRoot.center
        assertEquals(closed, host.fetchSemanticsNode().boundsInRoot)
        compose.runOnIdle {
            width = 216.dp
            direction = LayoutDirection.Rtl
        }
        val resized = ribbon.fetchSemanticsNode().boundsInRoot
        val region = host.fetchSemanticsNode().boundsInRoot
        val pill = compose.onNodeWithTag("chat_composer_pill").fetchSemanticsNode().boundsInRoot
        assertEquals(4 * compose.density.density, pill.right - resized.right, 1f)
        assertTrue(resized.bottom <= region.top && resized.left > oldTarget.x)
        assertTrue(
            invite
                .fetchSemanticsNode()
                .boundsInRoot.center.x > resized.center.x,
        )
        compose.onRoot().performTouchInput { click(oldTarget) }
        compose.runOnIdle {
            assertEquals(1, outside)
            assertEquals(0, invites)
        }
        invite.performTouchInput { click() }
        compose.runOnIdle { assertEquals(1, invites) }
        tools.performClick()
        rail.assertIsDisplayed()
        compose.runOnIdle { listening = true }
        rail.assertDoesNotExist()
        compose.runOnIdle { listening = false }
        rail.assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "en-w640dp-h320dp-land")
    fun aShortWindowKeepsReplyAndLongDraftReachableAndCaptureRetiresExpansion() {
        var listening by mutableStateOf(false)
        var cancels = 0
        val value = TextFieldValue("A long line\n".repeat(12), TextRange(4))
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                Box(Modifier.width(360.dp).height(248.dp).testTag("viewport"), contentAlignment = Alignment.BottomCenter) {
                    ComposerBottomHost(Modifier.testTag("region"), PaddingValues(top = 40.dp)) {
                        Composer(
                            value = value,
                            onValueChange = {},
                            onSend = {},
                            enabled = true,
                            ircFormattingEnabled = true,
                            reply = ComposerReply("alex", "Original"),
                            onCancelReply = { cancels++ },
                            dictation = ComposerDictationActions({ false }, {}, {}, listening, false),
                        )
                    }
                }
            }
        }
        val host = compose.onNodeWithTag("region")
        val closed = host.fetchSemanticsNode().boundsInRoot
        val text = field.fetchSemanticsNode().boundsInRoot
        tools.performClick()
        assertEquals(closed, host.fetchSemanticsNode().boundsInRoot)
        assertEquals(text, field.fetchSemanticsNode().boundsInRoot)
        val cancel = compose.onNodeWithContentDescription("Cancel reply").assertIsDisplayed()
        val button = cancel.fetchSemanticsNode().boundsInRoot
        val viewport = compose.onNodeWithTag("viewport").fetchSemanticsNode().boundsInRoot
        assertTrue(button.top >= viewport.top + 40 * compose.density.density)
        assertTrue(button.bottom <= rail.fetchSemanticsNode().boundsInRoot.top)
        cancel.performTouchInput { click() }
        compose.runOnIdle { assertEquals(1, cancels) }
        expand.performScrollTo().performClick().assertIsSelected()
        compose.runOnIdle { listening = true }
        rail.assertDoesNotExist()
        compose.runOnIdle { listening = false }
        rail.assertDoesNotExist()
        tools.assertIsNotSelected().performClick()
        expand.performScrollTo().assertIsNotSelected()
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
                        ComposerBottomHost(Modifier.width(320.dp).testTag("rail_host"), PaddingValues(0.dp)) {
                            Composer(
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
        }
        val host = compose.onNodeWithTag("rail_host").assertWidthIsEqualTo(320.dp)
        val closed = host.fetchSemanticsNode().boundsInRoot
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
            assertEquals(closed, host.fetchSemanticsNode().boundsInRoot)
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
        val originalRail = ribbon.fetchSemanticsNode().boundsInRoot
        val originalButton = ai.fetchSemanticsNode().boundsInRoot

        fun scrollOffset() = rail.fetchSemanticsNode().config[SemanticsProperties.HorizontalScrollAxisRange].value()
        val offset = scrollOffset()
        assertTrue("Back must restore an actual non-zero offset", offset > 0f)
        ai.performTouchInput { click() }
        compose.onAllNodesWithTag("chat_composer_format_toolbar").assertCountEquals(1)
        compose.onNodeWithTag("chat_format_bold").assertDoesNotExist()
        assertEquals(0f, scrollOffset(), 0f)
        assertEquals(originalRail, ribbon.fetchSemanticsNode().boundsInRoot)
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
        val fitted = ribbon.fetchSemanticsNode().boundsInRoot
        val pill = compose.onNodeWithTag("chat_composer_pill").fetchSemanticsNode().boundsInRoot
        assertTrue(fitted.width < pill.width)
        assertEquals(4 * compose.density.density, fitted.left - pill.left, 1f)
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
