package io.github.trevarj.motd.ui.search

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.test.core.app.ApplicationProvider
import io.github.trevarj.motd.R
import io.github.trevarj.motd.UiDispatcherResetRule
import io.github.trevarj.motd.ai.text.TextTermination
import io.github.trevarj.motd.ai.text.TextTransformResult
import io.github.trevarj.motd.data.CalendarDays
import io.github.trevarj.motd.data.db.BufferType
import io.github.trevarj.motd.data.db.ChatListRow
import io.github.trevarj.motd.data.db.MessageEntity
import io.github.trevarj.motd.data.db.MessageKind
import io.github.trevarj.motd.data.db.SearchHit
import io.github.trevarj.motd.data.prefs.ColorThemePreset
import io.github.trevarj.motd.data.prefs.TimeFormat
import io.github.trevarj.motd.data.repo.SearchCoverage
import io.github.trevarj.motd.dickord.LocalDickordLabsEnabled
import io.github.trevarj.motd.irc.ext.SearchResultKind
import io.github.trevarj.motd.search.SearchContentKind
import io.github.trevarj.motd.search.SearchContentMatch
import io.github.trevarj.motd.ui.ai.AiTextSheet
import io.github.trevarj.motd.ui.ai.AiTextSource
import io.github.trevarj.motd.ui.ai.AiTextUiState
import io.github.trevarj.motd.ui.ai.source
import io.github.trevarj.motd.ui.components.MESSAGE_TEXT_CONTRAST
import io.github.trevarj.motd.ui.theme.LocalMotdSemanticColors
import io.github.trevarj.motd.ui.theme.LocalNickColors
import io.github.trevarj.motd.ui.theme.MotdTheme
import io.github.trevarj.motd.ui.theme.TimestampConfig
import io.github.trevarj.motd.ui.theme.contrastRatio
import io.github.trevarj.motd.ui.theme.ensureContrast
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp")
class SearchScreenUiTest {
    @get:Rule(order = 1)
    val uiDispatcher = UiDispatcherResetRule()

    @get:Rule val compose = createComposeRule()

    @Test
    @Config(qualifiers = "w320dp-h700dp")
    fun dateOnlyServerSubmitIsVisibleWithoutScrollingTheDateChips() {
        val date = java.time.LocalDate.of(2026, 3, 8)
        var submits = 0
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                SearchContent(
                    SearchUiState(scope = SearchScope.SERVER, dates = CalendarDays(date, date), hasBufferScope = true, serverSearchAvailable = true),
                    {},
                    {},
                    {},
                    {},
                    onServerSearchSubmit = { submits++ },
                )
            }
        }
        compose.onNodeWithTag("search_server_submit").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(1, submits) }
    }

    @Test
    @Config(qualifiers = "en-rGB-w411dp-h891dp")
    fun typedDateFilterCanBeAppliedAndClearedWithAnEmptyQuery() {
        var dates by mutableStateOf(CalendarDays())
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                SearchContent(SearchUiState(dates = dates), {}, {}, {}, {}, onFiltersChange = { _, selected, _ -> dates = selected })
            }
        }
        compose.onNodeWithTag("search_filter").performClick()
        compose.onNodeWithTag("search_from_date").performScrollTo().performClick()
        compose.onNodeWithText("Select Date").assertIsDisplayed()
        compose.onNodeWithContentDescription("Switch to text input mode").performClick()
        compose
            .onNode(
                hasSetTextAction() and !hasTestTag("search_field") and !hasTestTag("search_filter_sender") and
                    !hasTestTag("search_filter_network") and !hasTestTag("search_filter_chat"),
            ).performClick()
            .performTextReplacement("12122029")
        compose.onNodeWithTag("date_picker_confirm").performClick()
        compose.runOnIdle { assertEquals(CalendarDays(), dates) }
        compose.onNodeWithTag("search_filter_apply").performClick()
        compose.runOnIdle { assertEquals(CalendarDays(from = LocalDate.of(2029, 12, 12)), dates) }
        compose.onNodeWithTag("search_filter").performClick()
        compose.onNodeWithTag("search_from_date").performScrollTo().performClick()
        compose.onNodeWithTag("date_picker_clear").performClick()
        compose.onNodeWithTag("search_filter_apply").performClick()
        compose.runOnIdle { assertEquals(CalendarDays(), dates) }
    }

    @Test
    @Config(qualifiers = "w320dp-h700dp")
    fun clearingAQuickFilterRestoresItsRailPositionWithoutOverlappingActions() {
        var kind by mutableStateOf<SearchContentKind?>(null)
        compose.setContent {
            MotdTheme {
                SearchContent(SearchUiState(contentKind = kind), {}, {}, {}, {}, onFiltersChange = { _, _, next -> kind = next })
            }
        }
        val last = compose.onNodeWithTag("search_quick_${SearchContentKind.entries.last().name.lowercase()}")
        val before =
            last
                .performScrollTo()
                .assertIsDisplayed()
                .fetchSemanticsNode()
                .boundsInRoot
        compose.mainClock.autoAdvance = false
        last.performClick()
        repeat(2) { compose.mainClock.advanceTimeByFrame() }
        last.assertDoesNotExist()
        val clear = compose.onNodeWithTag("search_kind_clear")
        clear.assertIsDisplayed().performClick()
        repeat(2) { compose.mainClock.advanceTimeByFrame() }
        clear.assertDoesNotExist()
        assertEquals(before, last.assertIsDisplayed().fetchSemanticsNode().boundsInRoot)
        compose.mainClock.autoAdvance = true
        assertEquals(before, last.fetchSemanticsNode().boundsInRoot)
    }

    @Test
    fun fileSearchKeepsTokensPrivateAndOpensTheExactRowWithoutText() {
        val message = hit(9L, null, "https://example.invalid/release.pdf?token=private#secret")
        var state by mutableStateOf(SearchUiState(hasBufferScope = true, scope = SearchScope.CURRENT, serverSearchAvailable = true))
        var opened: SearchHit? = null
        compose.setContent {
            MotdTheme {
                SearchContent(
                    state,
                    {},
                    {},
                    {},
                    { opened = it },
                    onFiltersChange = { _, _, kind ->
                        state =
                            state.copy(
                                contentKind = kind,
                                groups = listOf(group(message)),
                                content = mapOf(9L to SearchContentMatch("release.pdf")),
                            )
                    },
                )
            }
        }
        compose.onNodeWithTag("search_quick_files").performScrollTo().performClick()
        compose.onNodeWithText("release.pdf").assertIsDisplayed()
        compose.onAllNodesWithText("private", substring = true, useUnmergedTree = true).assertCountEquals(0)
        compose.onNodeWithTag("search_result_9").performClick()
        compose.runOnIdle { assertEquals(message, opened) }
        compose.onNodeWithTag("search_scope").performClick()
        compose.onNodeWithTag("search_scope_server").assertIsNotEnabled()
    }

    @Test
    fun filterEditorPreservesSearchWordsAndQuotedNamesAndCombinesSenders() {
        var query = ""
        var kind: SearchContentKind? = null
        compose.setContent {
            MotdTheme {
                SearchContent(
                    SearchUiState(rawQuery = "release from:alice"),
                    {},
                    {},
                    {},
                    {},
                    onFiltersChange = { value, _, selected ->
                        query = value
                        kind = selected
                    },
                )
            }
        }
        compose.onNodeWithTag("search_filter").performClick()
        compose.onNodeWithTag("search_kind_images").performClick()
        compose.onNodeWithTag("search_filter_sender").performTextReplacement("alice bob")
        compose.onNodeWithTag("search_filter_network").performTextReplacement("Work \"IRC\"")
        compose.onNodeWithTag("search_filter_chat").performTextReplacement("#design")
        compose.onNodeWithTag("search_filter_apply").performClick()
        compose.runOnIdle {
            assertEquals(SearchContentKind.IMAGES, kind)
            val parsed = parseSearchQuery(query)
            assertEquals("release", parsed.text)
            assertEquals("Work \"IRC\"", parsed.filters.network)
            assertEquals("#design", parsed.filters.room)
            assertEquals(listOf("alice", "bob"), parsed.filters.senders)
        }
    }

    @Test
    fun accountOnlyServerFoolStaysConcealedOnlyOnItsNetwork() {
        var opens = 0
        val networkId = mutableStateOf(1L)
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                SearchContent(
                    state =
                        SearchUiState(
                            rawQuery = "Secret",
                            scope = SearchScope.SERVER,
                            visibility =
                                io.github.trevarj.motd.data.visibility.MessageVisibilitySpec(
                                    foolAccounts =
                                        mapOf(
                                            1L to
                                                mapOf(
                                                    "account-owner" to
                                                        io.github.trevarj.motd.data.prefs
                                                            .FoolPreferences(io.github.trevarj.motd.data.prefs.FoolsMode.BLUR),
                                                ),
                                        ),
                                ),
                            server =
                                ServerSearchState.Results(
                                    listOf(ServerHitUi(1, "different-nick", "Secret account preview", SearchResultKind.PRIVMSG, 1000L, "account-hit", senderAccount = "account-owner")),
                                    false,
                                    1,
                                    networkId = networkId.value,
                                ),
                        ),
                    onQueryChange = {},
                    onScopeChange = {},
                    onBack = {},
                    onOpenHit = {},
                    onOpenServerHit = { opens++ },
                )
            }
        }
        compose.onNodeWithText("Secret account preview").assertDoesNotExist()
        compose.runOnIdle { networkId.value = 2L }
        compose.onNodeWithText("Secret account preview", useUnmergedTree = true).assertIsDisplayed()
        compose.runOnIdle { networkId.value = 1L }
        compose.onNodeWithTag("search_result_account-hit_reveal", useUnmergedTree = true).assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(0, opens) }
        compose.onNodeWithText("Secret account preview", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("search_result_account-hit").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(1, opens) }
    }

    @Test
    fun blurLocalAndServerBodiesRequireRevealWhileAuthorNavigationStaysNative() {
        val server = mutableStateOf(false)
        var opens = 0
        val local = hit(1, "blur", "Secret preview")
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                SearchContent(
                    state =
                        SearchUiState(
                            rawQuery = "Secret",
                            scope = if (server.value) SearchScope.SERVER else SearchScope.ALL,
                            groups = listOf(group(local.copy(message = local.message.copy(normalizedActor = "alice")))),
                            visibility =
                                io.github.trevarj.motd.data.visibility
                                    .MessageVisibilitySpec(fools = setOf("alice"), foolsMode = io.github.trevarj.motd.data.prefs.FoolsMode.BLUR),
                            server = ServerSearchState.Results(listOf(ServerHitUi(1, "alice", "Secret preview", SearchResultKind.PRIVMSG, 1000L, "blur")), false, 1, networkId = 1),
                        ),
                    onQueryChange = {},
                    onScopeChange = {},
                    onBack = {},
                    onOpenHit = { opens++ },
                    onOpenServerHit = { opens++ },
                )
            }
        }
        for (remote in listOf(false, true)) {
            compose.runOnIdle { server.value = remote }
            compose.onNodeWithText("alice", useUnmergedTree = true).assertIsDisplayed().performTouchInput { click() }
            compose.runOnIdle { assertEquals(1, opens) }
            compose.onNodeWithText("Secret preview", useUnmergedTree = true).assertDoesNotExist()
            compose.onNodeWithTag("search_result_blur_reveal", useUnmergedTree = true).assertIsDisplayed().performTouchInput { click() }
            compose.runOnIdle { assertEquals(1, opens) }
            compose.onNodeWithText("Secret preview", useUnmergedTree = true).assertIsDisplayed()
            compose.onNodeWithTag("search_result_blur").assertIsDisplayed().performClick()
            compose.runOnIdle {
                assertEquals(2, opens)
                opens = 0
            }
        }
    }

    @Test
    fun concealedSearchParentAccessibilityHoldAndKeyboardRevealBeforeReadingActions() {
        val remote = mutableStateOf(false)
        val id = mutableStateOf(1L)
        val body = "Secret complete message beyond the three-line preview.\nSecond paragraph.\nThird.\nFourth."
        var opens = 0
        val translated = mutableListOf<String>()
        lateinit var inputMode: InputModeManager
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                inputMode = LocalInputModeManager.current
                val local = hit(id.value, "blur-${id.value}", body)
                SearchContent(
                    state =
                        SearchUiState(
                            rawQuery = "Secret",
                            scope = if (remote.value) SearchScope.SERVER else SearchScope.ALL,
                            groups = listOf(group(local.copy(message = local.message.copy(normalizedActor = "alice")))),
                            visibility =
                                io.github.trevarj.motd.data.visibility
                                    .MessageVisibilitySpec(fools = setOf("alice"), foolsMode = io.github.trevarj.motd.data.prefs.FoolsMode.BLUR),
                            server =
                                ServerSearchState.Results(listOf(ServerHitUi(1, "alice", body, SearchResultKind.PRIVMSG, 1000L, "blur-${id.value}")), false, id.value, networkId = 1),
                        ),
                    onQueryChange = {},
                    onScopeChange = {},
                    onBack = {},
                    onOpenHit = { opens++ },
                    onOpenServerHit = { opens++ },
                    onTranslateLocalHit = { translated += it.message.text },
                    onTranslateServerHit = { hit, _, _ -> translated += hit.text },
                )
            }
        }
        for (server in listOf(false, true)) {
            for (activation in listOf("accessibility", "hold", "keyboard")) {
                compose.runOnIdle {
                    remote.value = server
                    id.value++
                    opens = 0
                    translated.clear()
                    inputMode.requestInputMode(InputMode.Keyboard)
                }
                val row = compose.onNodeWithTag("search_result_blur-${id.value}")
                compose.onNodeWithText(body, useUnmergedTree = true).assertDoesNotExist()

                fun activate() {
                    when (activation) {
                        "accessibility" -> {
                            row.performClick()
                        }

                        "hold" -> {
                            row.performSemanticsAction(SemanticsActions.OnLongClick)
                        }

                        else -> {
                            row.performSemanticsAction(SemanticsActions.RequestFocus) { it() }
                            compose.onRoot().performKeyInput {
                                keyDown(Key.Enter)
                                keyUp(Key.Enter)
                            }
                        }
                    }
                }
                activate()
                compose.runOnIdle {
                    assertEquals(0, opens)
                    assertTrue(translated.isEmpty())
                }
                compose.onNodeWithText(body, useUnmergedTree = true).assertIsDisplayed()
                activate()
                compose.runOnIdle {
                    if (activation == "hold") {
                        assertEquals(listOf(body), translated)
                        assertEquals(0, opens)
                    } else {
                        assertEquals(1, opens)
                        assertTrue(translated.isEmpty())
                    }
                }
            }
        }
    }

    @Test
    fun blankCoverageNoticeRemainsHonestWhileCoverageLoads() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val initial = SearchUiState(hasBufferScope = true, scope = SearchScope.CURRENT)
        var state by mutableStateOf(initial)
        var queryChanges = 0
        var searchSubmissions = 0
        compose.setContent {
            MotdTheme {
                SearchContent(
                    state,
                    onQueryChange = { queryChanges++ },
                    onScopeChange = {},
                    onBack = {},
                    onOpenHit = {},
                    onServerSearchSubmit = { searchSubmissions++ },
                )
            }
        }

        val transitions =
            listOf(
                initial to R.string.search_coverage_partial,
                initial.copy(coverage = SearchCoverage.BufferPartial(2, false)) to R.string.search_coverage_partial,
                initial.copy(coverage = SearchCoverage.BufferComplete) to null,
                initial.copy(scope = SearchScope.ALL, coverage = SearchCoverage.BufferComplete) to R.string.search_coverage_all,
                initial.copy(scope = SearchScope.ALL, coverage = SearchCoverage.DeviceOnly) to R.string.search_coverage_all,
            )
        for ((next, notice) in transitions) {
            compose.runOnIdle { state = next }
            if (notice == null) {
                compose.onNodeWithTag("search_coverage_notice").assertDoesNotExist()
            } else {
                compose.onNodeWithTag("search_coverage_notice").assertIsDisplayed().assertTextEquals(context.getString(notice))
            }
            compose.onNodeWithTag("search_field").assert(
                SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")),
            )
            compose.runOnIdle {
                assertEquals(0, queryChanges)
                assertEquals(0, searchSubmissions)
            }
        }
    }

    @Test
    fun filterHelpAndServerFallbackExposeTheExactLocalHit() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val query = "on:\"Work IRC\" from:alice from:bob"
        val first = hit(71, null, "duplicate body")
        val selected = hit(72, null, "duplicate body")
        var state by mutableStateOf(SearchUiState(scope = SearchScope.SERVER, hasBufferScope = true, serverSearchAvailable = true))
        val opened = mutableListOf<SearchHit>()
        var serverSubmissions = 0
        compose.setContent {
            MotdTheme {
                SearchContent(
                    state,
                    onQueryChange = { raw ->
                        state = state.copy(rawQuery = raw, groups = if (raw == query) groupHits(listOf(first, selected)) else emptyList())
                    },
                    onScopeChange = {},
                    onBack = {},
                    onOpenHit = { opened += it },
                    onServerSearchSubmit = { serverSubmissions++ },
                )
            }
        }

        compose.onNodeWithContentDescription(context.getString(R.string.search_filter_help)).assertIsDisplayed().performClick()
        val examples = compose.onNodeWithText("on:\"Work IRC\"", substring = true).assertIsDisplayed()
        examples.assertTextEquals(context.getString(R.string.search_filter_help_examples))
        compose.onNodeWithText(context.getString(R.string.action_ok)).performClick()

        val field = compose.onNodeWithTag("search_field")
        field.performClick().performTextInput(query)
        compose.onNodeWithTag("search_coverage_notice").assertTextEquals(context.getString(R.string.search_filters_local))
        compose.onNodeWithText(context.getString(R.string.search_server_prompt_title)).assertDoesNotExist()
        field.performImeAction()

        compose.onNodeWithTag("search_result_72").assertIsDisplayed().performClick()
        compose.runOnIdle {
            assertEquals(0, serverSubmissions)
            assertEquals(listOf(selected), opened)
        }
    }

    @Test
    @Config(qualifiers = "w320dp-h360dp", fontScale = 2f)
    fun filterHelpScrollsAtLargeFontInAShortWindow() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        compose.setContent {
            MotdTheme {
                SearchContent(
                    state = SearchUiState(),
                    onQueryChange = {},
                    onScopeChange = {},
                    onBack = {},
                    onOpenHit = {},
                )
            }
        }

        compose.onNodeWithContentDescription(context.getString(R.string.search_filter_help)).performClick()
        val body = compose.onNodeWithTag("search_filter_help_body")
        val scroll = body.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange]
        assertTrue(scroll.maxValue() > 0f)
        val before = scroll.value()
        val usage = compose.onNodeWithText(context.getString(R.string.search_filter_help_usage))
        usage.performScrollTo().assertIsDisplayed()
        assertTrue(scroll.value() > before)
        val layouts = mutableListOf<TextLayoutResult>()
        usage.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val layout = layouts.single()
        assertEquals(2f, layout.layoutInput.density.fontScale, 0f)
        compose.onNodeWithText(context.getString(R.string.action_ok)).assertIsDisplayed().performClick()
    }

    @Test
    fun authoredSearchProseRemainsExactUntilAdjustmentEnabled() {
        val adjust = mutableStateOf(false)
        val authored = Color(0xFFEEEEEE)
        var fill = Color.Unspecified
        compose.setContent {
            MotdTheme(dynamicColor = false, adjustPaletteReadability = adjust.value, useThemeTextColors = true) {
                val scheme =
                    MaterialTheme.colorScheme.copy(
                        background = Color.White,
                        surfaceContainerLow = Color.White,
                        onBackground = authored,
                        onSurface = authored,
                    )
                fill = scheme.surfaceContainerLow
                MaterialTheme(colorScheme = scheme) {
                    SearchContent(
                        state = SearchUiState(rawQuery = "Reading", groups = listOf(group(hit(1, "authored", "Reading prose")))),
                        onQueryChange = {},
                        onScopeChange = {},
                        onBack = {},
                        onOpenHit = {},
                    )
                }
            }
        }

        fun ink(): Color {
            val layouts = mutableListOf<TextLayoutResult>()
            compose
                .onNodeWithText("Reading prose", useUnmergedTree = true)
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            return layouts
                .single()
                .layoutInput.style.color
        }
        assertEquals(authored, ink())
        compose.runOnIdle { adjust.value = true }
        assertEquals(ensureContrast(authored, listOf(fill), MESSAGE_TEXT_CONTRAST), ink())
        assertTrue(contrastRatio(ink(), fill) >= MESSAGE_TEXT_CONTRAST - 0.00001)
        compose.runOnIdle { adjust.value = false }
        assertEquals(authored, ink())
    }

    @Test
    fun snippetsUseNeutralInkOnRowAndHighlightWithoutChangingSenderOrTimestamp() {
        val preset = mutableStateOf(ColorThemePreset.AYU_LIGHT)
        val server = mutableStateOf(false)
        val contrastingHighlight = mutableStateOf(false)
        val text = "Reading matched MATCHED prose"
        var fill = Color.Unspecified
        var highlight = Color.Unspecified
        var senderInk = Color.Unspecified
        var timestampInk = Color.Unspecified
        compose.setContent {
            MotdTheme(
                dynamicColor = false,
                themePreset = preset.value,
                adjustPaletteReadability = true,
                timestampConfig = TimestampConfig(format = TimeFormat.CUSTOM, customPattern = "'Search time'"),
            ) {
                val scheme = MaterialTheme.colorScheme
                val semantic = LocalMotdSemanticColors.current
                fill = scheme.surfaceContainerLow.compositeOver(scheme.background)
                highlight =
                    if (contrastingHighlight.value) {
                        if (preset.value == ColorThemePreset.AYU_LIGHT) Color(0xFF182836) else Color(0xFFF4E3D1)
                    } else {
                        semantic.warningContainer
                    }
                senderInk = LocalNickColors.current.nick("alice", scheme.onSurfaceVariant)
                timestampInk = scheme.onSurfaceVariant
                CompositionLocalProvider(LocalMotdSemanticColors provides semantic.copy(warningContainer = highlight)) {
                    SearchContent(
                        state =
                            SearchUiState(
                                rawQuery = "matched",
                                scope = if (server.value) SearchScope.SERVER else SearchScope.ALL,
                                groups = listOf(group(hit(1, "neutral", text))),
                                server = ServerSearchState.Results(listOf(ServerHitUi(1, "alice", text, SearchResultKind.PRIVMSG, 1000, null)), false, 1, networkId = 1),
                            ),
                        onQueryChange = {},
                        onScopeChange = {},
                        onBack = {},
                        onOpenHit = {},
                    )
                }
            }
        }

        fun layoutOf(value: String): TextLayoutResult {
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(value, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            return layouts.single()
        }
        for (theme in listOf(ColorThemePreset.AYU_LIGHT, ColorThemePreset.AYU_DARK)) {
            val seed = if (theme == ColorThemePreset.AYU_LIGHT) Color(0xFF171717) else Color(0xFFF5F5F5)
            for (serverHit in listOf(false, true)) {
                for (contrasting in listOf(false, true)) {
                    compose.runOnIdle {
                        preset.value = theme
                        server.value = serverHit
                        contrastingHighlight.value = contrasting
                    }
                    val layout = layoutOf(text)
                    val label = "$theme server=$serverHit contrastingHighlight=$contrasting"
                    assertEquals("$label prose", ensureContrast(seed, listOf(fill), MESSAGE_TEXT_CONTRAST), layout.layoutInput.style.color)
                    val spans =
                        layout.layoutInput.text.spanStyles
                            .filter { it.item.background != Color.Unspecified }
                    assertEquals("$label all case-insensitive hits", listOf(8, 16), spans.map { it.start })
                    val highlightFill = highlight.compositeOver(fill)
                    for (span in spans) {
                        assertEquals("$label highlight background", highlight, span.item.background)
                        assertEquals("$label highlight ink", ensureContrast(seed, listOf(highlightFill), MESSAGE_TEXT_CONTRAST), span.item.color)
                        assertEquals("$label highlight emphasis", FontWeight.Bold, span.item.fontWeight)
                        assertTrue("$label highlight contrast", contrastRatio(span.item.color, highlightFill) >= 4.5)
                    }
                    assertEquals("$label sender", senderInk, layoutOf("alice").layoutInput.style.color)
                    assertEquals("$label timestamp", timestampInk, layoutOf("Search time").layoutInput.style.color)
                }
            }
        }
    }

    @Test
    fun localAndTransientServerHoldsUseFullSelectedText() {
        val fullText = "The report is ready.\nSecond paragraph.\nThird line.\nFourth line beyond the row preview."
        val local = hit(42, "local", fullText)
        val server = ServerHitUi(7, "nick", fullText, SearchResultKind.PRIVMSG, 123, null)
        var state by mutableStateOf(SearchUiState(rawQuery = "report", groups = listOf(group(local))))
        var ai by mutableStateOf<AiTextUiState>(AiTextUiState.Closed)
        var opened: Long? = null
        compose.setContent {
            LaunchedEffect(state, ai.source()) {
                val selected = ai.source() as? AiTextSource.TransientMessage ?: return@LaunchedEffect
                if (state.serverTranslationBody(selected.key) != selected.text) ai = AiTextUiState.Closed
            }
            MotdTheme {
                SearchContent(
                    state,
                    onQueryChange = {
                        state = state.copy(rawQuery = it, server = ServerSearchState.Idle)
                        ai = AiTextUiState.Closed
                    },
                    onScopeChange = {},
                    onBack = {},
                    onOpenHit = { opened = it.message.id },
                    onTranslateLocalHit = { ai = AiTextUiState.Choosing(AiTextSource.StoredMessage(it.message.bufferId, it.message.id, it.message.msgid, it.message.text)) },
                    onTranslateServerHit = { hit, generation, index -> ai = AiTextUiState.Choosing(AiTextSource.TransientMessage("server-search:$generation:$index", hit.text, hit.bufferId, hit.msgid)) },
                )
                AiTextSheet(ai, null, onGenerate = {
                    val source = (ai as AiTextUiState.Choosing).source
                    ai = AiTextUiState.Result(1, source, fullText, TextTransformResult("Le rapport est prêt.", TextTermination.EOG), 1, it)
                }, onChange = { ai = AiTextUiState.Choosing(checkNotNull(ai.source())) }, onDismiss = { ai = AiTextUiState.Closed }, onOpenSetup = {})
            }
        }
        compose.onNodeWithTag("search_result_local").performClick()
        compose.runOnIdle { assertEquals(42L, opened) }
        compose.onNodeWithTag("search_result_local").performSemanticsAction(SemanticsActions.OnLongClick)
        compose.onNodeWithTag("ai_text_source").assertTextEquals(fullText)
        compose.onNodeWithTag("ai_text_translate").performClick()
        compose.onNodeWithText("Le rapport est prêt.").assertIsDisplayed()
        compose.onNodeWithTag("ai_text_apply").assertDoesNotExist()
        compose.onNodeWithTag("ai_text_close").performClick()
        compose.runOnIdle { state = state.copy(scope = SearchScope.SERVER, server = ServerSearchState.Results(listOf(server), false, 9, networkId = 1)) }
        compose.onNodeWithTag("search_result_123").performSemanticsAction(SemanticsActions.OnLongClick)
        compose.onNodeWithTag("ai_text_source").assertTextEquals(fullText)
        compose.runOnIdle { assertEquals("server-search:9:0", ((ai as AiTextUiState.Choosing).source as AiTextSource.TransientMessage).key) }
        compose.onNodeWithTag("ai_text_translate").performClick()
        compose.onNodeWithText("Le rapport est prêt.").assertIsDisplayed()
        compose.onNodeWithTag("ai_text_apply").assertDoesNotExist()
        compose.onNodeWithTag("ai_text_back").performClick()
        compose.onNodeWithTag("ai_text_source").assertTextEquals(fullText)
        compose.onNodeWithTag("ai_text_translate").performClick()
        // Even identical replacement text belongs to a different server response lease.
        compose.runOnIdle { state = state.copy(server = ServerSearchState.Results(listOf(server), false, 10, networkId = 1)) }
        compose.onNodeWithTag("ai_text_sheet").assertDoesNotExist()
        compose.onNodeWithTag("search_field").performTextClearance()
        compose.onNodeWithTag("search_field").performTextInput("replacement")
        compose.onNodeWithTag("search_result_123").assertDoesNotExist()
    }

    @Test
    fun localQueryChange_hidesStaleExternalRowsUntilMatchingResultsArrive() {
        var state by mutableStateOf(
            SearchUiState(
                rawQuery = "alpha",
                groups = listOf(group(hit(1, "alpha", "alpha-only result"))),
            ),
        )
        compose.setContent {
            MotdTheme {
                // Keep this callback intentionally inert so the external state remains alpha.
                SearchContent(state, onQueryChange = {}, onScopeChange = {}, onBack = {}, onOpenHit = {})
            }
        }

        compose.onAllNodesWithTag("search_result_alpha").assertCountEquals(1)
        val field = compose.onNodeWithTag("search_field")
        field.performTextClearance()
        field.performTextInput("beta")

        field.assertTextEquals("beta")
        compose.onAllNodesWithTag("search_loading").assertCountEquals(1)
        compose.onAllNodesWithTag("search_results").assertCountEquals(0)
        compose.onAllNodesWithTag("search_result_alpha").assertCountEquals(0)

        compose.runOnIdle {
            state =
                SearchUiState(
                    rawQuery = "beta",
                    groups = listOf(group(hit(2, "beta", "beta-only result"))),
                )
        }

        compose.onAllNodesWithTag("search_loading").assertCountEquals(0)
        compose.onAllNodesWithTag("search_result_alpha").assertCountEquals(0)
        compose.onAllNodesWithTag("search_result_beta").assertCountEquals(1)
        compose.onAllNodesWithText("beta-only result").assertCountEquals(1)
    }

    @Test
    fun sixthChatMatchOffersSheetAndOpensAnOffscreenMatchById() {
        val matches =
            (1L..20L).map { id ->
                bufferMatch("#kotlin-$id").copy(bufferId = id, networkName = if (id == 20L) "OFTC" else "Libera")
            }
        var state by mutableStateOf(SearchUiState(rawQuery = "kotlin", bufferMatches = matches.take(5)))
        var requested = false
        var opened: Long? = null
        compose.setContent {
            MotdTheme {
                SearchContent(
                    state = state,
                    onQueryChange = {},
                    onScopeChange = {},
                    onBack = {},
                    onOpenHit = {},
                    onOpenBufferMatch = {
                        assertTrue(!requested)
                        opened = it
                    },
                    onBufferMatchesExpandedChange = { requested = it },
                )
            }
        }

        val seeAll = compose.onNodeWithTag("search_buffer_matches_see_all")
        val sheet = compose.onNodeWithTag("search_buffer_matches_sheet")
        seeAll.assertDoesNotExist()
        sheet.assertDoesNotExist()
        compose.onNodeWithTag("search_buffer_matches").performScrollToIndex(4)
        compose.onNodeWithTag("search_buffer_match_5").assertIsDisplayed()

        compose.runOnIdle { state = state.copy(bufferMatches = matches.take(6)) }
        compose.onNodeWithTag("search_buffer_match_6").assertDoesNotExist()
        seeAll.assertIsDisplayed().performClick()
        sheet.assertIsDisplayed()
        compose.onNodeWithTag("search_buffer_matches_loading").assertIsDisplayed()
        compose.onNodeWithTag("search_buffer_matches_list").assertDoesNotExist()
        compose.runOnIdle {
            assertTrue(requested)
            state = state.copy(bufferMatches = matches, bufferMatchesExpanded = true)
        }

        val lastRow = compose.onNodeWithTag("search_buffer_match_sheet_row_20")
        lastRow.assertDoesNotExist()
        compose.onNodeWithTag("search_buffer_matches_list").performScrollToIndex(matches.lastIndex)
        compose.onNodeWithText("OFTC").assertIsDisplayed()
        compose.onNodeWithText("#kotlin-20").assertIsDisplayed()
        lastRow.performClick()
        sheet.assertDoesNotExist()
        compose.runOnIdle { assertEquals(20L, opened) }
    }

    @Test
    fun dismissMatchingChatsPreservesQueryAndMessageHitAfterLiveRemoval() {
        val preview = (1L..6L).map { id -> bufferMatch("#kotlin-$id").copy(bufferId = id) }
        var state by mutableStateOf(
            SearchUiState(
                rawQuery = "kotlin",
                bufferMatches = preview,
                groups = listOf(group(hit(1, "kotlin", "a kotlin message"))),
            ),
        )
        var requested = false
        compose.setContent {
            MotdTheme {
                SearchContent(
                    state = state,
                    onQueryChange = {},
                    onScopeChange = {},
                    onBack = {},
                    onOpenHit = {},
                    onBufferMatchesExpandedChange = { requested = it },
                )
            }
        }

        compose.onNodeWithTag("search_buffer_matches_see_all").performClick()
        compose.runOnIdle {
            assertTrue(requested)
            state = state.copy(bufferMatchesExpanded = true)
        }
        compose.onNodeWithTag("search_buffer_match_sheet_row_1").assertIsDisplayed()
        compose.runOnIdle { state = state.copy(bufferMatches = emptyList()) }
        compose.onNodeWithText("No matching chats").assertIsDisplayed()
        compose.onNodeWithTag("search_buffer_matches_close").performClick()

        compose.onNodeWithTag("search_buffer_matches_sheet").assertDoesNotExist()
        compose.onNodeWithTag("search_field").assertTextEquals("kotlin")
        compose.onNodeWithTag("search_result_kotlin").assertIsDisplayed()
        compose.runOnIdle { assertTrue(!requested) }
    }

    @Test
    fun dickordLabels_enabled_arePresentationOnly() {
        val rawHit =
            hit(
                id = 2,
                msgid = "dickord",
                text = "discord result",
                sender = "Alice/discord",
                bufferDisplayName = "#discord.me.chat.alice",
            )
        var opened: SearchHit? = null
        compose.setContent {
            CompositionLocalProvider(LocalDickordLabsEnabled provides true) {
                MotdTheme {
                    SearchContent(
                        state =
                            SearchUiState(
                                rawQuery = "discord",
                                bufferMatches = listOf(bufferMatch("#discord.me.chat.alice")),
                                groups = listOf(group(rawHit, "#discord.me.chat.alice")),
                            ),
                        onQueryChange = {},
                        onScopeChange = {},
                        onBack = {},
                        onOpenHit = { opened = it },
                    )
                }
            }
        }

        compose.onAllNodesWithText("#me.chat.alice").assertCountEquals(2)
        compose.onAllNodesWithText("Alice").assertCountEquals(1)
        compose.onAllNodesWithText("#discord.me.chat.alice").assertCountEquals(0)
        compose.onAllNodesWithText("Alice/discord").assertCountEquals(0)

        compose.onNodeWithTag("search_result_dickord").performClick()
        compose.runOnIdle { assertEquals("Alice/discord", opened?.message?.sender) }
    }

    @Test
    fun dickordLabels_disabled_remainRaw() {
        val rawHit =
            hit(
                id = 3,
                msgid = "dickord-disabled",
                text = "discord result",
                sender = "Alice/discord",
                bufferDisplayName = "#discord.me.chat.alice",
            )
        compose.setContent {
            MotdTheme {
                SearchContent(
                    state =
                        SearchUiState(
                            rawQuery = "discord",
                            bufferMatches = listOf(bufferMatch("#discord.me.chat.alice")),
                            groups = listOf(group(rawHit, "#discord.me.chat.alice")),
                        ),
                    onQueryChange = {},
                    onScopeChange = {},
                    onBack = {},
                    onOpenHit = {},
                )
            }
        }

        compose.onAllNodesWithText("#discord.me.chat.alice").assertCountEquals(2)
        compose.onAllNodesWithText("Alice/discord").assertCountEquals(1)
        compose.onAllNodesWithText("#me.chat.alice").assertCountEquals(0)
        compose.onAllNodesWithText("Alice").assertCountEquals(0)
    }

    private fun group(
        hit: SearchHit,
        bufferDisplayName: String = "#kotlin",
    ) = SearchGroup(
        bufferId = hit.message.bufferId,
        bufferDisplayName = bufferDisplayName,
        networkName = "Libera",
        bufferType = BufferType.CHANNEL,
        networkId = 1,
        avatarOverrideModel = null,
        hits = listOf(hit),
    )

    private fun hit(
        id: Long,
        msgid: String?,
        text: String,
        sender: String = "alice",
        bufferDisplayName: String = "#kotlin",
    ) = SearchHit(
        message =
            MessageEntity(
                id = id,
                bufferId = 1,
                serverTime = 1_000L,
                msgid = msgid,
                sender = sender,
                kind = MessageKind.PRIVMSG,
                text = text,
                dedupKey = "key-$id",
            ),
        bufferDisplayName = bufferDisplayName,
        networkName = "Libera",
        bufferType = BufferType.CHANNEL,
        networkId = 1,
    )

    private fun bufferMatch(displayName: String) =
        ChatListRow(
            bufferId = 1,
            networkId = 1,
            networkName = "Libera",
            displayName = displayName,
            type = BufferType.CHANNEL,
            pinned = false,
            muted = false,
            lastMessageText = null,
            lastMessageSender = null,
            lastMessageTime = null,
            unreadCount = 0,
            mentionCount = 0,
        )
}
