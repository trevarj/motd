package io.github.trevarj.motd.ui.chat

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import coil.EventListener
import coil.request.ImageRequest
import io.github.trevarj.motd.R
import io.github.trevarj.motd.UiDispatcherResetRule
import io.github.trevarj.motd.audio.AudioMetadata
import io.github.trevarj.motd.audio.AudioPlaybackOrigin
import io.github.trevarj.motd.audio.AudioPlaybackRequest
import io.github.trevarj.motd.audio.NetworkMediaHttp
import io.github.trevarj.motd.audio.parseAudioAttachments
import io.github.trevarj.motd.data.db.MessageEntity
import io.github.trevarj.motd.data.db.MessageKind
import io.github.trevarj.motd.data.prefs.FoolsMode
import io.github.trevarj.motd.data.prefs.LayoutDensity
import io.github.trevarj.motd.data.prefs.TimeFormat
import io.github.trevarj.motd.data.prefs.UiIconSet
import io.github.trevarj.motd.data.repo.CachedLinkPreview
import io.github.trevarj.motd.data.repo.LinkPreview
import io.github.trevarj.motd.data.repo.LinkPreviewKind
import io.github.trevarj.motd.data.repo.RetryableLinkPreviewException
import io.github.trevarj.motd.data.visibility.MessageVisibilityPolicy
import io.github.trevarj.motd.data.visibility.MessageVisibilitySpec
import io.github.trevarj.motd.ui.components.LinkActionsSheet
import io.github.trevarj.motd.ui.components.LocalAutomaticRemoteMedia
import io.github.trevarj.motd.ui.components.LocalNetworkMediaHttp
import io.github.trevarj.motd.ui.components.LocalOpenIrcChannelLink
import io.github.trevarj.motd.ui.components.RoutedInlineMediaFixture
import io.github.trevarj.motd.ui.components.solidMediaResponse
import io.github.trevarj.motd.ui.imageviewer.LocalOpenPhotoAlbum
import io.github.trevarj.motd.ui.theme.MotdTheme
import io.github.trevarj.motd.ui.theme.TimestampConfig
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch

@RunWith(RobolectricTestRunner::class)
class RemoteMediaTimelineTest {
    @get:Rule(order = 1)
    val uiDispatcher = UiDispatcherResetRule()

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun localCallCardOpensExactInviteAndOptOutStillDoesNotProbeTheNetwork() {
        val url = "https://voice.example.test/room?pass=one%2Ftwo#secret!"
        val showCards = mutableStateOf(true)
        val density = mutableStateOf(LayoutDensity.COMFORTABLE)
        val opened = mutableListOf<String>()
        var metadataRequests = 0
        var headRequests = 0
        render(
            automatic = true,
            text = "Call link: $url",
            layoutDensity = { density.value },
            showCallCards = { showCards.value },
            iconSet = UiIconSet.LUCIDE,
            loadPreview = { _, _ ->
                metadataRequests++
                null
            },
            loadAudioMetadata = { _, _ ->
                headRequests++
                null
            },
            onOpenLink = { opened += it },
        )

        awaitTag("call_link_card")
        val card = compose.onNodeWithTag("call_link_card")
        card.assertIsDisplayed().performClick()
        compose.onNodeWithText(url, substring = true).assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(listOf(url), opened)
            density.value = LayoutDensity.COMPACT
        }
        card.assertIsDisplayed()
        compose.runOnIdle { showCards.value = false }
        card.assertDoesNotExist()
        compose.onNodeWithText(url, substring = true).assertExists()
        compose.runOnIdle {
            assertEquals(0, metadataRequests)
            assertEquals(0, headRequests)
        }
    }

    @Test
    fun missingCallHandlerKeepsClipboardUntilExplicitCopy() {
        val url = "mumble://voice.example.test:64738/Channel%20Name"
        val context = RuntimeEnvironment.getApplication()
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        clipboard.setPrimaryClip(ClipData.newPlainText("existing", "untouched"))
        render(
            automatic = true,
            text = url,
            loadPreview = { _, _ -> error("Call links must not fetch previews") },
            onOpenLink = { throw ActivityNotFoundException() },
        )

        awaitTag("call_link_card")
        compose.onNodeWithTag("call_link_card").performClick()
        val copy = compose.onNodeWithText(context.getString(R.string.call_card_copy))
        copy.assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(
                "untouched",
                clipboard.primaryClip
                    ?.getItemAt(0)
                    ?.text
                    ?.toString(),
            )
        }
        copy.performClick()
        compose.runOnIdle {
            assertEquals(
                url,
                clipboard.primaryClip
                    ?.getItemAt(0)
                    ?.text
                    ?.toString(),
            )
            assertTrue(clipboard.primaryClipDescription?.extras?.getBoolean("android.content.extra.IS_SENSITIVE") == true)
        }
    }

    @Test
    fun manualLinkPreviewWaitsForTapLoadsOnceThenOpens() {
        val result = CompletableDeferred<LinkPreview?>()
        val url = "$LINK/${UUID.randomUUID()}"
        var loads = 0
        var opens = 0
        render(
            automatic = false,
            text = url,
            loadPreview = { _, _ ->
                loads++
                result.await()
            },
            onOpenLink = { opens++ },
        )

        awaitTag("link_preview_awaiting")
        compose.onNodeWithTag("link_preview_awaiting", useUnmergedTree = true).performTouchInput { longClick() }
        assertCopiedLink(url)
        assertEquals(0, loads)
        compose.onNodeWithTag("link_preview_awaiting", useUnmergedTree = true).performTouchInput { click() }
        compose.waitUntil(10_000) { loads == 1 }
        awaitTag("link_preview_loading")
        compose.onNodeWithTag("link_preview_loading", useUnmergedTree = true).performTouchInput { longClick() }
        assertCopiedLink(url)
        result.complete(PREVIEW.copy(url = url))
        compose.onNodeWithText("Example preview").assertIsDisplayed().performTouchInput { click() }

        compose.runOnIdle {
            assertEquals(1, loads)
            assertEquals(1, opens)
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w411dp-h891dp")
    fun bodyAndCardHoldCopyTheirOwnExactUrlInEveryLayout() {
        val first = "https://example.test/article?ref=one%2Ftwo#details"
        val second = "https://github.com/owner/repo?tab=docs%2Fapi#readme"
        val text = "First $first and $second"
        val density = mutableStateOf(LayoutDensity.COMFORTABLE)
        val shortTaps = mutableListOf<String>()
        val rowHolds = mutableListOf<MessageEntity>()
        val uriHandler =
            object : UriHandler {
                override fun openUri(uri: String) {
                    shortTaps += uri
                }
            }
        render(
            automatic = false,
            text = text,
            layoutDensity = { density.value },
            cachedPreview = { _, _ -> CachedLinkPreview(PREVIEW.copy(url = "https://redirected.test/article")) },
            loadPreview = { _, _ -> null },
            onOpenLink = shortTaps::add,
            onLongPress = rowHolds::add,
            uriHandler = uriHandler,
        )

        for (layout in LayoutDensity.entries) {
            compose.runOnIdle { density.value = layout }
            val body = compose.onNodeWithText(text, substring = true, useUnmergedTree = true)
            val layouts = mutableListOf<TextLayoutResult>()
            body.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val result = layouts.single()
            val bodyText = result.layoutInput.text.text
            val glyph = result.getBoundingBox(bodyText.indexOf(second) + 2)
            val point = Offset(glyph.left + glyph.width * 0.75f, glyph.center.y)
            val card = compose.onNodeWithText("Example preview")
            card.assertIsDisplayed()

            body.performTouchInput { longClick(point) }
            assertCopiedLink(second)
            card.performTouchInput { longClick() }
            assertCopiedLink(first)
            body.performTouchInput { click(point) }
            card.performTouchInput { click() }

            compose.runOnIdle {
                assertEquals(listOf(second, first), shortTaps)
                assertTrue(rowHolds.isEmpty())
                shortTaps.clear()
            }
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w411dp-h891dp")
    fun nonWebBodyTapAndHoldUseOnlyTheirOwnActions() {
        val gemini = "GeMiNi://Host.test/a%2Fb#Anchor"
        val irc = "IRCS://chat.test/%23motd"
        val text = "$gemini $irc intent:https://files.test/nested"
        val app = RuntimeEnvironment.getApplication()
        val appShadow = shadowOf(app)
        val packageShadow = shadowOf(app.packageManager)
        val handler = ComponentName("test.gemini", "test.gemini.OpenLink")
        packageShadow.addActivityIfNotPresent(handler)
        packageShadow.addIntentFilterForActivity(
            handler,
            IntentFilter(Intent.ACTION_VIEW).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                addCategory(Intent.CATEGORY_BROWSABLE)
                addDataScheme("gemini")
            },
        )
        val openedIrc = mutableListOf<IrcChannelLink>()
        var networkLoads = 0
        render(
            automatic = true,
            text = text,
            loadPreview = { _, _ ->
                networkLoads++
                null
            },
            loadAudioMetadata = { _, _ ->
                networkLoads++
                null
            },
            openIrcLink = openedIrc::add,
        )
        val body = compose.onNodeWithText(text, substring = true, useUnmergedTree = true)
        val layouts = mutableListOf<TextLayoutResult>()
        body.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val result = layouts.single()
        val bodyText = result.layoutInput.text.text

        fun at(url: String): Offset {
            val glyph = result.getBoundingBox(bodyText.indexOf(url) + 2)
            return Offset(glyph.left + glyph.width * 0.75f, glyph.center.y)
        }

        body.performTouchInput { click(at(gemini)) }
        val view = requireNotNull(appShadow.nextStartedActivity)
        assertEquals(Intent.ACTION_VIEW, view.action)
        assertEquals(setOf(Intent.CATEGORY_BROWSABLE), view.categories)
        assertEquals("gemini://Host.test/a%2Fb#Anchor", view.dataString)
        assertNull(view.component)

        body.performTouchInput { longClick(at(gemini)) }
        compose.onNodeWithTag("link_action_open_browser").assertDoesNotExist()
        assertCopiedLink(gemini)
        body.performTouchInput { longClick(at(gemini)) }
        compose.onNodeWithTag("link_action_open_with").performClick()
        val chooser = requireNotNull(appShadow.nextStartedActivity)
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        val choice = requireNotNull(IntentCompat.getParcelableExtra(chooser, Intent.EXTRA_INTENT, Intent::class.java))
        assertEquals(view.action, choice.action)
        assertEquals(view.categories, choice.categories)
        assertEquals(view.dataString, choice.dataString)
        assertNull(choice.component)

        body.performTouchInput { click(at(irc)) }
        assertEquals(listOf(IrcChannelLink("chat.test", 6697, true, "#motd")), openedIrc)
        body.performTouchInput { longClick(at(irc)) }
        compose.onNodeWithTag("link_action_open_with").assertDoesNotExist()
        compose.onNodeWithTag("link_action_open_browser").assertDoesNotExist()
        compose.onNodeWithTag("link_action_join_channel").performClick()
        compose.runOnIdle {
            assertEquals(List(2) { IrcChannelLink("chat.test", 6697, true, "#motd") }, openedIrc)
            assertNull(appShadow.nextStartedActivity)
            assertEquals(0, networkLoads)
        }
    }

    @Test
    fun openBrowserBypassesAppLinkAndNeverFallsBackToIt() {
        val url = "https://github.com/owner/repo?ref=docs%2Fapi#readme"
        val app = RuntimeEnvironment.getApplication()
        val packageShadow = shadowOf(app.packageManager)
        val appShadow = shadowOf(app)

        fun registerHandler(
            name: String,
            host: String? = null,
        ): ComponentName {
            val component = ComponentName(name, "$name.OpenLink")
            packageShadow.addActivityIfNotPresent(component)
            packageShadow.addIntentFilterForActivity(
                component,
                IntentFilter(Intent.ACTION_VIEW).apply {
                    addCategory(Intent.CATEGORY_DEFAULT)
                    addCategory(Intent.CATEGORY_BROWSABLE)
                    addDataScheme("https")
                    if (host != null) addDataAuthority(host, null)
                },
            )
            return component
        }

        val github = registerHandler("test.github", "github.com")
        val showing = mutableStateOf(true)
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                if (showing.value) LinkActionsSheet(listOf(url)) { showing.value = false }
            }
        }

        compose.onNodeWithTag("link_action_open_default").performClick()
        val implicit = requireNotNull(appShadow.nextStartedActivity)
        assertEquals(Intent.ACTION_VIEW, implicit.action)
        assertEquals(url, implicit.dataString)
        assertNull(implicit.component)
        assertEquals(github.packageName, implicit.resolveActivity(app.packageManager)?.packageName)

        compose.runOnIdle { showing.value = true }
        compose.onNodeWithTag("link_action_open_browser").performClick()
        assertNull(appShadow.nextStartedActivity)
        compose.onNodeWithText(app.getString(R.string.chat_link_no_browser)).assertIsDisplayed()

        val browser = registerHandler("test.browser")
        compose.onNodeWithTag("link_action_open_browser").performClick()
        val explicit = requireNotNull(appShadow.nextStartedActivity)
        assertEquals(Intent.ACTION_VIEW, explicit.action)
        assertEquals(url, explicit.dataString)
        assertEquals(browser, explicit.component)
        compose.onNodeWithTag("link_action_open_browser").assertDoesNotExist()

        val otherBrowser = registerHandler("test.otherbrowser")
        packageShadow.setShouldShowActivityChooser(true)
        compose.runOnIdle { showing.value = true }
        compose.onNodeWithTag("link_action_open_browser").performClick()
        val chooser = requireNotNull(appShadow.nextStartedActivity)
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        val first = requireNotNull(IntentCompat.getParcelableExtra(chooser, Intent.EXTRA_INTENT, Intent::class.java))
        val alternatives = requireNotNull(IntentCompat.getParcelableArrayExtra(chooser, Intent.EXTRA_ALTERNATE_INTENTS, Intent::class.java))
        val candidates = listOf(first) + alternatives.filterIsInstance<Intent>()
        assertEquals(2, candidates.size)
        assertEquals(setOf(browser, otherBrowser), candidates.map { it.component }.toSet())
        for (candidate in candidates) {
            assertEquals(Intent.ACTION_VIEW, candidate.action)
            assertEquals(url, candidate.dataString)
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun mimeConfirmedImageWithVideoSuffixOpensAsAnImageInsteadOfInBrowser() {
        RoutedInlineMediaFixture().use { fixture ->
            fixture.server.enqueue(solidMediaResponse())
            val original = "http://media.invalid/${UUID.randomUUID()}"
            val resolved = "$original/photo.mp4"
            val openedMedia = mutableListOf<Pair<String, Boolean>>()
            val openedLinks = mutableListOf<String>()
            render(
                automatic = true,
                networkId = fixture.networkId,
                networkMediaHttp = fixture.http,
                text = original,
                loadPreview = { _, _ ->
                    PREVIEW.copy(url = resolved, imageUrl = resolved, description = "IMAGE/PNG")
                },
                onOpenMedia = { url, isVideo -> openedMedia.add(url to isVideo) },
                onOpenLink = openedLinks::add,
            )

            awaitTag("link_preview_thumbnail")
            compose.onNodeWithTag("link_preview_thumbnail", useUnmergedTree = true).performTouchInput { click() }
            compose.runOnIdle {
                assertEquals(listOf(resolved to false), openedMedia)
                assertEquals(emptyList<String>(), openedLinks)
            }
        }
    }

    @Test
    fun extensionlessDirectVideoLabelsPlayAndOpensTheOriginalChatUrl() {
        val original = "$LINK/${UUID.randomUUID()}?from=chat%2Fcard#video"
        val openedMedia = mutableListOf<Pair<String, Boolean>>()
        val openedLinks = mutableListOf<String>()
        var loads = 0
        render(
            automatic = false,
            text = original,
            loadPreview = { url, _ ->
                assertEquals(original, url)
                loads++
                PREVIEW.copy(url = url, kind = LinkPreviewKind.VIDEO, isDirectVideo = true)
            },
            onOpenMedia = { url, isVideo -> openedMedia.add(url to isVideo) },
            onOpenLink = openedLinks::add,
        )

        awaitTag("link_preview_awaiting")
        compose.runOnIdle { assertEquals(0, loads) }
        compose.onNodeWithTag("link_preview_awaiting", useUnmergedTree = true).performTouchInput { click() }
        awaitTag("link_preview_video_thumbnail")
        compose.runOnIdle {
            assertEquals(1, loads)
            assertTrue(openedMedia.isEmpty())
            assertTrue(openedLinks.isEmpty())
        }
        val card = compose.onNodeWithText("Example preview")
        assertEquals(
            RuntimeEnvironment.getApplication().getString(R.string.chat_video_play),
            card.fetchSemanticsNode().config[SemanticsActions.OnClick].label,
        )
        card.performClick()
        compose.runOnIdle {
            assertEquals(listOf(original to true), openedMedia)
            assertTrue(openedLinks.isEmpty())
        }
    }

    @Test
    fun webVideoPreviewKeepsItsUnlabeledLinkAction() {
        val original = "$LINK/${UUID.randomUUID()}"
        val openedLinks = mutableListOf<String>()
        render(
            automatic = true,
            text = original,
            loadPreview = { _, _ -> PREVIEW.copy(kind = LinkPreviewKind.VIDEO) },
            onOpenLink = openedLinks::add,
        )

        awaitTag("link_preview_video_thumbnail")
        val card = compose.onNodeWithText("Example preview")
        assertNull(card.fetchSemanticsNode().config[SemanticsActions.OnClick].label)
        card.performClick()
        compose.runOnIdle { assertEquals(listOf(original), openedLinks) }
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp")
    fun delayedPreviewKeepsHistoryAnchoredDuringScrollAndPromotesOnReentry() {
        val state = LazyListState()
        val ready = mutableStateOf(false)
        val url = "$LINK/${UUID.randomUUID()}"
        val neighbor = "Earlier message above the preview"
        val excerpt = "This article has a distinct excerpt that would move the previous message."
        val response = CompletableDeferred<LinkPreview>()
        val result = PREVIEW.copy(url = url, description = excerpt)
        var cached: CachedLinkPreview? = null
        var requests = 0
        render(
            automatic = true,
            listState = state,
            richContentReady = { ready.value },
            rows =
                history { index ->
                    when (index) {
                        11 -> url
                        12 -> neighbor
                        else -> "Message $index"
                    }
                },
            cachedPreview = { _, _ -> cached },
            loadPreview = { _, _ ->
                requests++
                response.await().also { cached = CachedLinkPreview(it) }
            },
        )
        compose.onNodeWithText("Message 0", useUnmergedTree = true).assertIsDisplayed()
        compose.runOnIdle {
            runBlocking { state.scrollToItem(10) }
            ready.value = true
        }
        awaitTag("link_preview_loading")
        val before = compose.onNodeWithTag("link_preview_loading", true).fetchSemanticsNode().boundsInRoot
        val previous = compose.onNodeWithText(neighbor, useUnmergedTree = true)
        val position = previous.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val finish = CompletableDeferred<Unit>()
        val scroll =
            compose.runOnIdle {
                assertTrue(state.firstVisibleItemIndex > 0)
                CoroutineScope(Dispatchers.Main.immediate).launch { state.scroll { finish.await() } }
            }
        try {
            compose.waitUntil { state.isScrollInProgress }
            compose.runOnIdle { response.complete(result) }
            awaitTag("link_preview_expand")
            compose.onNodeWithText(result.title!!).assertIsDisplayed()
            compose.onNodeWithText(excerpt).assertDoesNotExist()
            compose.onNodeWithTag("link_preview_glint", true).assertDoesNotExist()
            assertEquals(before, compose.onNodeWithTag("link_preview_strip", true).fetchSemanticsNode().boundsInRoot)
            assertEquals(position, previous.fetchSemanticsNode().boundsInRoot)
            compose.runOnIdle { finish.complete(Unit) }
            compose.waitUntil { !state.isScrollInProgress }
            assertEquals(position, previous.fetchSemanticsNode().boundsInRoot)
        } finally {
            scroll.cancel()
        }
        compose.runOnIdle { runBlocking { state.scrollToItem(44) } }
        previous.assertDoesNotExist()
        compose.runOnIdle { runBlocking { state.scrollToItem(10) } }
        compose.onNodeWithText(excerpt, useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("link_preview_expand", true).assertDoesNotExist()
        compose.onNodeWithTag("link_preview_thumbnail", true).assertDoesNotExist()
        assertEquals(1, requests)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp")
    fun lookaheadWarmsOnlyThreeOlderLinksAndNeverRequestsOccludedOrScrollingRows() {
        val state = LazyListState()
        val ready = mutableStateOf(false)
        val prefix = "$LINK/${UUID.randomUUID()}"
        val rows = history { index -> "$prefix/$index" }
        val lookups = ConcurrentLinkedQueue<Pair<String, Long?>>()
        val downloads = mutableListOf<String>()
        val probes = mutableListOf<String>()
        val top = 144.dp
        render(
            automatic = true,
            listState = state,
            rows = rows,
            topContentPadding = top,
            richContentReady = { ready.value },
            cachedPreview = { url, network ->
                lookups.add(url to network)
                null
            },
            loadPreview = { url, _ ->
                downloads.add(url)
                null
            },
            loadAudioMetadata = { url, _ ->
                probes.add(url)
                null
            },
        )
        awaitTag("link_preview_pending")
        val visible =
            compose.runOnIdle {
                val layout = state.layoutInfo
                val end = layout.viewportEndOffset - with(compose.density) { top.roundToPx() }
                val readable = layout.visibleItemsInfo.filter { it.offset < end }
                assertTrue(readable.size >= 3 && readable.size < layout.visibleItemsInfo.size)
                readable.map { rows[it.index].text }
            }
        val older = rows.drop(visible.size).take(4).map { it.text }
        val finish = CompletableDeferred<Unit>()
        val scroll =
            compose.runOnIdle {
                CoroutineScope(Dispatchers.Main.immediate).launch { state.scroll { finish.await() } }
            }
        try {
            compose.waitUntil { state.isScrollInProgress }
            compose.runOnIdle {
                lookups.clear()
                ready.value = true
            }
            compose.waitUntil(10_000) {
                compose.waitForIdle()
                lookups.contains(older[2] to 1L)
            }
            compose.runOnIdle {
                assertEquals(older.take(3), lookups.map { it.first })
                assertTrue(lookups.all { it.second == 1L })
                assertEquals(older[2], MessageUrlCache.get(older[2])?.linkUrl)
                assertTrue(downloads.isEmpty() && probes.isEmpty())
                finish.complete(Unit)
            }
            compose.waitUntil(10_000) {
                compose.waitForIdle()
                downloads.size >= visible.size && probes.size >= visible.size
            }
            compose.runOnIdle {
                assertEquals(visible.sorted(), downloads.sorted())
                assertEquals(visible.sorted(), probes.sorted())
            }
        } finally {
            scroll.cancel()
        }
    }

    @Test
    fun automaticPreviewWaitsForSelectionAndConcealmentToEnd() {
        val selected = mutableStateOf<Long?>(null)
        val blurred = mutableStateOf(setOf("alice"))
        val downloads = mutableListOf<String>()
        val probes = mutableListOf<String>()
        render(
            automatic = true,
            selectionMessageId = { selected.value },
            blurredFools = { blurred.value },
            loadPreview = { url, _ ->
                downloads += url
                PREVIEW
            },
            loadAudioMetadata = { url, _ ->
                probes += url
                null
            },
        )
        compose.runOnIdle {
            assertTrue(downloads.isEmpty() && probes.isEmpty())
            selected.value = 1L
            blurred.value = emptySet()
        }
        compose.runOnIdle {
            assertTrue(downloads.isEmpty() && probes.isEmpty())
            selected.value = null
        }
        awaitTag("link_preview_strip")
        compose.runOnIdle {
            assertEquals(listOf(LINK), downloads)
            assertEquals(listOf(LINK), probes)
        }
        compose.onNodeWithText("Example preview").assertIsDisplayed()
        compose.onNodeWithTag("link_preview_expand", true).assertDoesNotExist()
        compose.onNodeWithTag("link_preview_thumbnail", true).assertDoesNotExist()
    }

    @Test
    fun automaticLinkPreviewLoadsOnce() {
        var loads = 0
        render(
            automatic = true,
            loadPreview = { _, _ ->
                loads++
                PREVIEW
            },
        )
        compose.waitUntil(10_000) { loads == 1 }
        compose.onNodeWithText("Example preview").assertIsDisplayed()
        assertEquals(1, loads)
    }

    @Test
    fun cachedLinkPreviewDoesNotFetch() {
        var loads = 0
        render(
            automatic = false,
            cachedPreview = { _, _ -> CachedLinkPreview(PREVIEW) },
            loadPreview = { _, _ ->
                loads++
                PREVIEW
            },
        )
        compose.onNodeWithText("Example preview").assertIsDisplayed()
        assertEquals(0, loads)
    }

    @Test
    fun cachedNegativePreviewDoesNotFetchAndOpensOriginalLink() {
        var loads = 0
        var opens = 0
        render(
            automatic = false,
            cachedPreview = { _, _ -> CachedLinkPreview(null) },
            loadPreview = { _, _ ->
                loads++
                PREVIEW
            },
            onOpenLink = { opens++ },
        )

        awaitTag("link_preview_unavailable")
        assertEquals(0, loads)
        compose.onNodeWithTag("link_preview_unavailable", useUnmergedTree = true).performClick()
        compose.runOnIdle { assertEquals(1, opens) }
    }

    @Test
    fun failedPreviewTapRetriesAndThenRendersSuccess() {
        var loads = 0
        render(
            automatic = true,
            loadPreview = { _, _ ->
                loads++
                if (loads == 1) throw RetryableLinkPreviewException("http_status", 503)
                PREVIEW
            },
        )

        awaitTag("link_preview_failed")
        assertEquals(1, loads)
        compose.onNodeWithTag("link_preview_failed", useUnmergedTree = true).performTouchInput { click() }
        compose.waitUntil(10_000) { loads == 2 }
        compose.onNodeWithText("Example preview").assertIsDisplayed()
    }

    @Test
    fun coldImageUsesSelectedRouteWithoutDirectPermissionOrGrantingSiblingLink() {
        RoutedInlineMediaFixture().use { fixture ->
            fixture.server.enqueue(imageResponse())
            val url = "http://media.invalid/${UUID.randomUUID()}.png"
            val showImages = mutableStateOf(false)
            var linkLoads = 0
            val openedImages = mutableListOf<String>()
            render(
                automatic = false,
                networkId = fixture.networkId,
                networkMediaHttp = fixture.http,
                text = "$url $LINK/${UUID.randomUUID()}",
                showImages = { showImages.value },
                onOpenMedia = { openedUrl, _ -> openedImages.add(openedUrl) },
                loadPreview = { _, _ ->
                    linkLoads++
                    PREVIEW
                },
            )

            // The sibling card proves the cold URL discovery completed while images were gated.
            awaitTag("link_preview_awaiting")
            compose.onNodeWithTag("inline_media_awaiting", useUnmergedTree = true).assertDoesNotExist()
            assertEquals(0, fixture.server.requestCount)
            compose.runOnIdle { showImages.value = true }
            awaitTag("inline_media_awaiting")
            assertEquals(0, fixture.server.requestCount)
            assertEquals(emptyList<Long>(), fixture.selectedNetworks.toList())
            compose.onNodeWithTag("inline_media_awaiting", useUnmergedTree = true).assertIsDisplayed().performTouchInput { click() }
            awaitTag("inline_media_loaded")
            compose.onNodeWithTag("media_origin_caption", useUnmergedTree = true).assertIsDisplayed().assertTextContains("media.invalid")
            compose.runOnIdle { assertEquals(emptyList<String>(), openedImages) }
            compose.onNodeWithTag("inline_media_loaded", useUnmergedTree = true).assertIsDisplayed().performTouchInput { click() }

            compose.runOnIdle {
                assertEquals(listOf(url), openedImages)
                assertEquals(1, fixture.server.requestCount)
                assertEquals(listOf(fixture.networkId), fixture.selectedNetworks.toList())
                assertEquals(0, linkLoads)
            }
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w411dp-h891dp")
    fun albumKeepsCaptionBelowTilesAndConsentScopedToOnePhoto() {
        RoutedInlineMediaFixture().use { fixture ->
            fixture.server.enqueue(MockResponse().setResponseCode(503))
            fixture.server.enqueue(imageResponse())
            val prefix = "http://media.invalid/${UUID.randomUUID()}"
            val urls = List(3) { "$prefix/$it.png" }
            val caption = "A day outside"
            val raw = "$caption ${urls.joinToString(" ")}"
            val density = mutableStateOf(LayoutDensity.COMFORTABLE)
            val showImages = mutableStateOf(true)
            val selecting = mutableStateOf(false)
            val fools = mutableStateOf(emptySet<String>())
            val opened = mutableListOf<Int?>()
            val longPressed = mutableListOf<MessageEntity>()
            render(
                automatic = false,
                networkId = fixture.networkId,
                networkMediaHttp = fixture.http,
                text = raw,
                showImages = { showImages.value },
                layoutDensity = { density.value },
                selectionMessageId = { if (selecting.value) 1L else null },
                blurredFools = { fools.value },
                onLongPress = longPressed::add,
                loadPreview = { _, _ -> error("Album URLs must not request metadata") },
                openAlbum = { ordered, network, index, automatic ->
                    assertEquals(urls, ordered)
                    assertEquals(fixture.networkId, network)
                    assertEquals(false, automatic)
                    opened += index
                },
            )

            awaitTag("photo-album")
            val first = compose.onNodeWithTag("photo-album-tile-0", useUnmergedTree = true)
            val second = compose.onNodeWithTag("photo-album-tile-1", useUnmergedTree = true)
            val third = compose.onNodeWithTag("photo-album-tile-2", useUnmergedTree = true)
            for (layout in LayoutDensity.entries) {
                compose.runOnIdle { density.value = layout }
                val firstBounds = first.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
                val secondBounds = second.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
                val thirdBounds = third.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
                val body = compose.onNodeWithText(caption, useUnmergedTree = true).assertIsDisplayed()
                assertTrue(thirdBounds.bottom <= body.fetchSemanticsNode().boundsInRoot.top)
                if (layout == LayoutDensity.COMPACT) {
                    assertEquals(firstBounds.top, thirdBounds.top)
                    assertEquals(firstBounds.width, firstBounds.height)
                } else {
                    assertEquals(firstBounds.top, secondBounds.top)
                    assertEquals(firstBounds.bottom, thirdBounds.bottom)
                    assertEquals(secondBounds.left, thirdBounds.left)
                }
                urls.forEach { compose.onNodeWithText(it, substring = true, useUnmergedTree = true).assertDoesNotExist() }
            }

            compose.onNodeWithTag("photo-album-overview", useUnmergedTree = true).performClick()
            second.performTouchInput { longClick() }
            compose.runOnIdle {
                assertEquals(listOf<Int?>(null), opened)
                assertEquals(raw, longPressed.single().text)
                assertEquals(0, fixture.server.requestCount)
            }
            second.performClick()
            awaitTag("inline_media_failed")
            val failedCard = compose.onNodeWithTag("inline_media_failed", useUnmergedTree = true)
            assertTrue(second.fetchSemanticsNode().boundsInRoot.top >= first.fetchSemanticsNode().boundsInRoot.bottom)
            failedCard.performClick()
            awaitTag("inline_media_loaded")
            second.performClick()
            compose.runOnIdle {
                assertEquals(listOf(null, 1), opened)
                assertEquals(2, fixture.server.requestCount)
                selecting.value = true
            }
            compose.onNodeWithTag("photo-album", useUnmergedTree = true).assertDoesNotExist()
            urls.forEach { compose.onNodeWithText(it, substring = true, useUnmergedTree = true).assertIsDisplayed() }

            compose.runOnIdle {
                selecting.value = false
                fools.value = setOf("alice")
            }
            compose.onNodeWithTag("chat_fool_reveal_m1", useUnmergedTree = true).assertIsDisplayed()
            compose.onNodeWithTag("photo-album", useUnmergedTree = true).assertDoesNotExist()
            compose.onNodeWithText("media.invalid", useUnmergedTree = true).assertDoesNotExist()
            compose.onNodeWithTag("inline_media_loaded", useUnmergedTree = true).assertDoesNotExist()

            compose.runOnIdle {
                fools.value = emptySet()
                showImages.value = false
            }
            compose.onNodeWithTag("photo-album", useUnmergedTree = true).assertDoesNotExist()
            urls.forEach { compose.onNodeWithText(it, substring = true, useUnmergedTree = true).assertIsDisplayed() }
            assertEquals(urls[1], fixture.server.takeRequest().path)
            assertEquals(urls[1], fixture.server.takeRequest().path)
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w411dp-h891dp")
    fun automaticImagesAfterArticleLoadBothAndOpenTheirOwnViewer() {
        RoutedInlineMediaFixture().use { fixture ->
            fixture.server.enqueue(imageResponse())
            fixture.server.enqueue(imageResponse())
            val prefix = "http://media.invalid/${UUID.randomUUID()}"
            val images = listOf("$prefix/one.png", "$prefix/two.webp")
            val openedImages = mutableListOf<String>()
            render(
                automatic = true,
                networkId = fixture.networkId,
                networkMediaHttp = fixture.http,
                text = "$LINK/article ${images.joinToString(" ")}",
                loadPreview = { _, _ -> null },
                onOpenMedia = { openedUrl, _ -> openedImages.add(openedUrl) },
            )

            compose.waitUntil(10_000) {
                compose.onAllNodesWithTag("inline_media_loaded", useUnmergedTree = true).fetchSemanticsNodes().size == 2
            }
            val loaded = compose.onAllNodesWithTag("inline_media_loaded", useUnmergedTree = true)
            images.indices.forEach { index ->
                loaded[index].assertIsDisplayed().performTouchInput { click() }
            }
            compose.runOnIdle {
                assertEquals(images, openedImages)
                assertEquals(2, fixture.server.requestCount)
                assertEquals(listOf(fixture.networkId, fixture.networkId), fixture.selectedNetworks.toList())
            }
            val requestedUrls = List(2) { checkNotNull(fixture.server.takeRequest().path) }
            assertEquals(images.toSet(), requestedUrls.toSet())
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w411dp-h891dp")
    fun mediaOriginPreservesTextAndPrivacyAcrossLayouts() {
        RoutedInlineMediaFixture().use { fixture ->
            fixture.server.enqueue(MockResponse().setResponseCode(503))
            fixture.server.enqueue(imageResponse())
            fixture.server.enqueue(imageResponse())
            val url = "http://media.invalid/a-long-attachment-name-${UUID.randomUUID()}.png?token=keep%2Fexact#original"
            val second = "http://media.invalid/second-${UUID.randomUUID()}.webp"
            val images = listOf(url, second)
            val text = "Before the attachment $url then $second after the attachment"
            val density = mutableStateOf(LayoutDensity.COMFORTABLE)
            val kind = mutableStateOf(MessageKind.PRIVMSG)
            val showImages = mutableStateOf(true)
            val opened = mutableListOf<String>()
            val openedImages = mutableListOf<String>()
            val longPressed = mutableListOf<MessageEntity>()
            render(
                automatic = false,
                networkId = fixture.networkId,
                networkMediaHttp = fixture.http,
                text = text,
                showImages = { showImages.value },
                layoutDensity = { density.value },
                messageKind = { kind.value },
                onLongPress = longPressed::add,
                onOpenMedia = { openedUrl, _ -> openedImages.add(openedUrl) },
                uriHandler =
                    object : UriHandler {
                        override fun openUri(uri: String) {
                            opened.add(uri)
                        }
                    },
                loadPreview = { _, _ -> null },
            )

            for (layout in LayoutDensity.entries) {
                for (messageKind in listOf(MessageKind.PRIVMSG, MessageKind.NOTICE, MessageKind.ACTION)) {
                    compose.runOnIdle {
                        density.value = layout
                        kind.value = messageKind
                        showImages.value = true
                    }
                    awaitTag("inline_media_awaiting", count = 2)
                    val media = compose.onAllNodesWithTag("inline_media_awaiting", useUnmergedTree = true)
                    val captions = compose.onAllNodesWithTag("media_origin_caption", useUnmergedTree = true)
                    val prose = compose.onNodeWithText("Before the attachment", substring = true, useUnmergedTree = true)
                    prose
                        .assertIsDisplayed()
                        .assertTextContains("after the attachment", substring = true)
                    for (index in images.indices) {
                        compose.onNodeWithText(images[index], substring = true, useUnmergedTree = true).assertDoesNotExist()
                        val preview = media[index].assertIsDisplayed()
                        val caption = captions[index].assertIsDisplayed().assertTextContains("media.invalid")
                        val preceding = if (index == 0) prose else captions[index - 1]
                        assertTrue(preceding.fetchSemanticsNode().boundsInRoot.bottom <= preview.fetchSemanticsNode().boundsInRoot.top)
                        assertTrue(preview.fetchSemanticsNode().boundsInRoot.bottom <= caption.fetchSemanticsNode().boundsInRoot.top)

                        caption.performTouchInput { click() }
                        compose.runOnIdle {
                            assertEquals(images[index], opened.last())
                            assertEquals(0, fixture.server.requestCount)
                            assertEquals(emptyList<Long>(), fixture.selectedNetworks.toList())
                            assertEquals(emptyList<String>(), openedImages)
                        }
                        if (messageKind == MessageKind.PRIVMSG) {
                            caption.performTouchInput { longClick() }
                            assertCopiedLink(images[index])
                        }
                        preview.assertIsDisplayed()
                    }
                    prose.performTouchInput { longClick() }
                    compose.runOnIdle { assertEquals(message(text).copy(kind = messageKind), longPressed.last()) }

                    compose.runOnIdle { showImages.value = false }
                    for (image in images) {
                        compose.onNodeWithText(image, substring = true, useUnmergedTree = true).assertIsDisplayed()
                    }
                    assertTrue(captions.fetchSemanticsNodes().isEmpty())
                    assertTrue(media.fetchSemanticsNodes().isEmpty())
                }
            }

            compose.runOnIdle { showImages.value = true }
            awaitTag("inline_media_awaiting", count = 2)
            compose.onAllNodesWithTag("inline_media_awaiting", useUnmergedTree = true)[0].performTouchInput { click() }
            awaitTag("inline_media_failed")
            compose.onNodeWithTag("inline_media_awaiting", useUnmergedTree = true).assertIsDisplayed()
            assertEquals(1, fixture.server.requestCount)
            assertEquals(url, fixture.server.takeRequest().path)

            compose.onNodeWithTag("inline_media_failed", useUnmergedTree = true).performTouchInput { click() }
            awaitTag("inline_media_loaded")
            compose.onNodeWithTag("inline_media_awaiting", useUnmergedTree = true).assertIsDisplayed()
            assertEquals(2, fixture.server.requestCount)
            assertEquals(url, fixture.server.takeRequest().path)
            compose.onNodeWithTag("inline_media_loaded", useUnmergedTree = true).performTouchInput { click() }
            compose.runOnIdle { assertEquals(listOf(url), openedImages) }

            compose.onNodeWithTag("inline_media_awaiting", useUnmergedTree = true).performTouchInput { click() }
            awaitTag("inline_media_loaded", count = 2)
            compose.onAllNodesWithTag("inline_media_loaded", useUnmergedTree = true)[1].performTouchInput { click() }
            compose.runOnIdle {
                assertEquals(images, openedImages)
                assertEquals(3, fixture.server.requestCount)
                assertEquals(List(3) { fixture.networkId }, fixture.selectedNetworks.toList())
            }
            assertEquals(second, fixture.server.takeRequest().path)
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w411dp-h891dp")
    fun cachedThumbnailUnderTheToolbarDoesNotStartUntilTheRowIsReadable() {
        val image = "http://media.invalid/${UUID.randomUUID()}.png"
        val starts = mutableListOf<Any>()
        val listener =
            object : EventListener {
                override fun onStart(request: ImageRequest) {
                    if (request.data == image) starts += request.data
                }
            }
        RoutedInlineMediaFixture(listener).use { fixture ->
            fixture.server.enqueue(solidMediaResponse())
            val state = LazyListState()
            val toolbar = 560.dp
            val preview = PREVIEW.copy(imageUrl = image)
            render(
                automatic = true,
                listState = state,
                networkId = fixture.networkId,
                networkMediaHttp = fixture.http,
                topContentPadding = toolbar,
                rows =
                    history { index ->
                        when (index) {
                            0 -> List(20) { "A long message" }.joinToString("\n")
                            1 -> LINK
                            else -> "Message $index"
                        }
                    },
                cachedPreview = { _, _ -> CachedLinkPreview(preview) },
                loadPreview = { _, _ -> error("Cached metadata must not be requested") },
            )
            compose.onNodeWithTag("link_preview_strip", true).assertExists()
            compose.runOnIdle {
                val layout = state.layoutInfo
                val row = layout.visibleItemsInfo.single { it.index == 1 }
                assertTrue(row.offset >= layout.viewportEndOffset - with(compose.density) { toolbar.roundToPx() })
                assertTrue(starts.isEmpty())
                assertEquals(0, fixture.server.requestCount)
                runBlocking { state.scrollToItem(1) }
            }
            awaitTag("link_preview_thumbnail")
            compose.runOnIdle {
                assertEquals(listOf(image), starts)
                assertEquals(1, fixture.server.requestCount)
            }
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w411dp-h891dp")
    fun cachedExcerptKeepsItsHeightWhenTheThumbnailFinishes() {
        RoutedInlineMediaFixture().use { fixture ->
            val release = CountDownLatch(1)
            val response = solidMediaResponse()
            fixture.server.dispatcher =
                object : Dispatcher() {
                    override fun dispatch(request: RecordedRequest): MockResponse {
                        release.await()
                        return response
                    }
                }
            val excerpt = "A real excerpt that wraps differently when a photo arrives beside the text."
            val preview = PREVIEW.copy(description = excerpt, imageUrl = "http://media.invalid/${UUID.randomUUID()}.png")
            render(
                automatic = true,
                networkId = fixture.networkId,
                networkMediaHttp = fixture.http,
                previousSameSenderMessage = true,
                cachedPreview = { _, _ -> CachedLinkPreview(preview) },
                loadPreview = { _, _ -> error("Warm metadata must not be fetched again") },
            )
            val card = compose.onNodeWithTag("link_preview_full", true)
            val body = compose.onNodeWithText(excerpt, useUnmergedTree = true)
            val previous = compose.onNodeWithText("Previous message", useUnmergedTree = true)
            val before =
                try {
                    compose.waitUntil(10_000) { fixture.server.requestCount == 1 }
                    compose.onNodeWithTag("link_preview_thumbnail", true).assertDoesNotExist()
                    Triple(card.fetchSemanticsNode().boundsInRoot, previous.fetchSemanticsNode().boundsInRoot, body.fetchSemanticsNode().boundsInRoot.left)
                } finally {
                    release.countDown()
                }
            awaitTag("link_preview_thumbnail")
            assertEquals(before.first, card.fetchSemanticsNode().boundsInRoot)
            assertEquals(before.second, previous.fetchSemanticsNode().boundsInRoot)
            assertTrue(before.third < body.fetchSemanticsNode().boundsInRoot.left)
            compose.onNodeWithTag("link_preview_expand", true).assertDoesNotExist()
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun linkThumbnailWaitsForConsentThenUsesTheSelectedRoute() {
        RoutedInlineMediaFixture().use { fixture ->
            fixture.server.enqueue(solidMediaResponse())
            val thumbnail = "http://media.invalid/${UUID.randomUUID()}.png"
            var linkLoads = 0
            val opened = mutableListOf<String>()
            render(
                automatic = false,
                networkId = fixture.networkId,
                networkMediaHttp = fixture.http,
                onOpenLink = opened::add,
                loadPreview = { _, networkId ->
                    assertEquals(fixture.networkId, networkId)
                    linkLoads++
                    PREVIEW.copy(imageUrl = thumbnail)
                },
            )

            awaitTag("link_preview_awaiting")
            assertEquals(0, linkLoads)
            assertEquals(0, fixture.server.requestCount)
            val awaiting = compose.onNodeWithTag("link_preview_awaiting", useUnmergedTree = true)
            val bounds = awaiting.fetchSemanticsNode().boundsInRoot
            awaiting.performTouchInput { click() }
            awaitTag("link_preview_thumbnail")
            val image = compose.onNodeWithTag("link_preview_thumbnail", true)
            val small = image.fetchSemanticsNode().boundsInRoot
            assertEquals(bounds, compose.onNodeWithTag("link_preview_strip", true).fetchSemanticsNode().boundsInRoot)
            compose.onNodeWithTag("link_preview_expand", true).assertHeightIsAtLeast(48.dp).performClick()
            compose.onNodeWithTag("link_preview_full", true).assertIsDisplayed()
            assertTrue(image.fetchSemanticsNode().boundsInRoot.height > small.height)
            assertTrue(opened.isEmpty())
            compose.onNodeWithText("Example preview").performClick()
            compose.runOnIdle { assertEquals(listOf(LINK), opened) }
            compose.waitUntil(10_000) { fixture.server.requestCount == 1 }
            assertEquals(1, linkLoads)
            assertEquals(listOf(fixture.networkId), fixture.selectedNetworks.toList())
        }
    }

    @Test
    fun extensionlessAudioProbeWaitsForAutomaticPolicyOrLinkTap() {
        val probes = mutableListOf<String>()
        render(
            automatic = false,
            text = "$LINK $LINK/sibling",
            loadPreview = { _, _ -> null },
            loadAudioMetadata = { url, _ ->
                probes += url
                AudioMetadata(url, "audio/ogg", 12)
            },
        )

        awaitTag("link_preview_awaiting")
        assertTrue(probes.isEmpty())
        compose.onNodeWithTag("link_preview_awaiting", useUnmergedTree = true).performTouchInput { click() }
        awaitTag("audio_player")
        compose.runOnIdle { assertEquals(listOf(LINK), probes) }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w411dp-h891dp")
    fun coldVideoTileLongPressDoesNotOpenAndTapDoesNotDownloadThumbnail() {
        RoutedInlineMediaFixture().use { fixture ->
            fixture.server.enqueue(imageResponse())
            val url = "http://media.invalid/${UUID.randomUUID()}.mp4"
            val opened = mutableListOf<Pair<String, Boolean>>()
            val held = mutableListOf<MessageEntity>()
            render(
                automatic = false,
                networkId = fixture.networkId,
                networkMediaHttp = fixture.http,
                loadPreview = { _, _ -> null },
                text = url,
                onOpenMedia = { openedUrl, isVideo -> opened.add(openedUrl to isVideo) },
                onLongPress = held::add,
            )
            awaitTag("inline_media_awaiting")
            val tile = compose.onNodeWithTag("inline_video_preview", useUnmergedTree = true)
            tile.performTouchInput { longClick() }
            compose.runOnIdle {
                assertEquals(url, held.single().text)
                assertTrue(opened.isEmpty())
                assertEquals(0, fixture.server.requestCount)
            }
            tile.performTouchInput { click() }
            compose.runOnIdle {
                assertEquals(listOf(url to true), opened)
                assertEquals(1, held.size)
                assertEquals(0, fixture.server.requestCount)
                assertTrue(fixture.selectedNetworks.isEmpty())
            }
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w411dp-h891dp")
    fun standaloneAudioFootersMirrorAndKeepPerAttachmentActionsWhenSendTimeIsHidden() {
        val text = "https://example.test/first.ogg https://example.test/second.ogg"
        val layoutDirection = mutableStateOf(LayoutDirection.Ltr)
        val showTime = mutableStateOf(true)
        val requests = mutableListOf<Pair<AudioPlaybackRequest, Boolean>>()
        render(
            automatic = false,
            text = text,
            loadPreview = { _, _ -> null },
            hideInlineAudioLinks = true,
            onVoiceTranscribe = { request, force -> requests += request to force },
            timestampConfig = { TimestampConfig(show = showTime.value, format = TimeFormat.CUSTOM, customPattern = "'sent' SSS") },
            layoutDirection = { layoutDirection.value },
            serverTime = 123,
        )

        awaitTag(TRANSCRIBE_ACTION, count = 2)
        val first = audioPlayer("first.ogg")
        val second = audioPlayer("second.ogg")
        assertAudioFooter(first)
        inPlayer(second, AUDIO_SEND_TIME).assertDoesNotExist()
        compose.onAllNodesWithTag(AUDIO_SEND_TIME, useUnmergedTree = true).assertCountEquals(1)

        compose.runOnIdle { layoutDirection.value = LayoutDirection.Rtl }
        assertAudioFooter(first, rtl = true)
        compose.runOnIdle { showTime.value = false }
        compose.onNodeWithText("sent 123", useUnmergedTree = true).assertDoesNotExist()
        compose.onAllNodesWithTag(AUDIO_SEND_TIME, useUnmergedTree = true).assertCountEquals(0)
        inPlayer(second, TRANSCRIBE_ACTION).assertIsDisplayed().performTouchInput { click() }
        compose.onNodeWithTag(TRANSCRIBE_CHOOSER, useUnmergedTree = true).assertDoesNotExist()
        compose.runOnIdle {
            val origin = AudioPlaybackOrigin(1, 1, "#media", "alice", false, false, 1, "m1", 123)
            assertEquals(listOf(AudioPlaybackRequest(parseAudioAttachments(text)[1], 1, origin) to false), requests)
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w411dp-h891dp")
    fun replyAudioFooterOwnsTheOriginalSendTimeInEveryDensityAndActionLayout() {
        val text = "https://example.test/recording.ogg"
        val density = mutableStateOf(LayoutDensity.COMFORTABLE)
        val kind = mutableStateOf(MessageKind.PRIVMSG)
        val selection = mutableStateOf<Long?>(null)
        val requests = mutableListOf<Pair<AudioPlaybackRequest, Boolean>>()
        render(
            automatic = false,
            text = text,
            layoutDensity = { density.value },
            messageKind = { kind.value },
            selectionMessageId = { selection.value },
            loadPreview = { _, _ -> null },
            hideInlineAudioLinks = true,
            replyToMsgid = "original",
            previousSameSenderMessage = true,
            onVoiceTranscribe = { request, force -> requests += request to force },
            timestampConfig = { TimestampConfig(format = TimeFormat.CUSTOM, customPattern = "'sent' SSS") },
            serverTime = 123,
        )

        for (layout in LayoutDensity.entries) {
            for (messageKind in listOf(MessageKind.PRIVMSG, MessageKind.ACTION)) {
                compose.runOnIdle {
                    density.value = layout
                    kind.value = messageKind
                }
                awaitTag(TRANSCRIBE_ACTION)
                assertAudioFooter(audioPlayer("recording.ogg"))
                compose.onAllNodes(hasText("sent 123"), useUnmergedTree = true).assertCountEquals(1)
            }
        }
        inPlayer(audioPlayer("recording.ogg"), TRANSCRIBE_ACTION).performClick()
        compose.onNodeWithTag(TRANSCRIBE_CHOOSER, useUnmergedTree = true).assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(listOf(parseAudioAttachments(text).single() to false), requests.map { (request, force) -> request.attachment to force })
            selection.value = 1L
        }
        compose.onNodeWithTag(TRANSCRIBE_ACTION, useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w411dp-h891dp")
    fun captionedAudioStartsOnlyTheChosenPlayersTranscriptionWithoutDuplicateMetadataOrChooser() {
        val text =
            "Field recordings https://example.test/first.ogg https://example.test/music.mp3 " +
                "https://example.test/third.ogg http://example.test/fourth.ogg"
        val requests = mutableListOf<Pair<AudioPlaybackRequest, Boolean>>()
        val plays = mutableListOf<AudioPlaybackRequest>()
        render(
            automatic = false,
            text = text,
            loadPreview = { _, _ -> null },
            hideInlineAudioLinks = true,
            onAudioToggle = { plays += it },
            onVoiceTranscribe = { request, force -> requests += request to force },
            timestampConfig = { TimestampConfig(format = TimeFormat.CUSTOM, customPattern = "'sent' SSS") },
            serverTime = 123,
        )
        awaitTag(TRANSCRIBE_ACTION, count = 2)
        compose.onNodeWithText("Field recordings").assertIsDisplayed()
        assertAudioFooter(audioPlayer("first.ogg"))
        compose.onAllNodes(hasText("sent 123"), useUnmergedTree = true).assertCountEquals(1)
        val music = audioPlayer("music.mp3")
        inPlayer(music, TRANSCRIBE_ACTION).assertDoesNotExist()
        inPlayer(music, "audio_player_toggle").performTouchInput { click() }
        inPlayer(audioPlayer("third.ogg"), TRANSCRIBE_ACTION).assertIsDisplayed()
        val fourth = audioPlayer("fourth.ogg")
        compose.onNode(fourth, useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("audio_player_expand").assertIsDisplayed().performTouchInput { click() }
        awaitTag("audio_player", count = 4)
        compose.onAllNodesWithTag(TRANSCRIBE_ACTION, useUnmergedTree = true).assertCountEquals(3)
        compose.onAllNodes(hasText("sent 123"), useUnmergedTree = true).assertCountEquals(1)
        val action = inPlayer(fourth, TRANSCRIBE_ACTION).assertIsDisplayed()
        action.performTouchInput { click() }
        val confirm = hasTestTag("audio_transcription_http_confirm")
        compose.onNode(confirm).assertIsDisplayed()
        compose.onNodeWithTag(TRANSCRIBE_CHOOSER, useUnmergedTree = true).assertDoesNotExist()
        compose.onNode(hasAnyAncestor(confirm) and hasText("Cancel")).performClick()
        compose.runOnIdle { assertTrue(requests.isEmpty()) }

        action.performTouchInput { click() }
        compose.onNode(hasAnyAncestor(confirm) and hasText("Transcribe")).performClick()
        compose.onNode(confirm).assertDoesNotExist()
        compose.onNodeWithText("fourth.ogg", useUnmergedTree = true).assertIsDisplayed()
        compose.runOnIdle {
            val attachments = parseAudioAttachments(text)
            val origin = AudioPlaybackOrigin(1, 1, "#media", "alice", false, false, 1, "m1", 123)
            assertEquals(listOf(AudioPlaybackRequest(attachments[1], 1, origin)), plays)
            assertEquals(listOf(AudioPlaybackRequest(attachments[3], 1, origin) to false), requests)
        }
    }

    private fun audioPlayer(title: String) = hasTestTag("audio_player") and hasAnyDescendant(hasText(title)) and hasAnyDescendant(hasTestTag("audio_player_toggle"))

    private fun inPlayer(
        player: SemanticsMatcher,
        tag: String,
    ) = compose.onNode(hasTestTag(tag) and hasAnyAncestor(player), useUnmergedTree = true)

    private fun assertAudioFooter(
        player: SemanticsMatcher,
        rtl: Boolean = false,
    ) {
        val rail = compose.onNode(player, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val play = inPlayer(player, "audio_player_toggle_face").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val seek = inPlayer(player, "audio_player_scrubber").fetchSemanticsNode().boundsInRoot
        val elapsed = inPlayer(player, "audio_player_time").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val action = inPlayer(player, TRANSCRIBE_ACTION).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val mark = inPlayer(player, "audio_transcription_mark").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val send = inPlayer(player, AUDIO_SEND_TIME).assertTextEquals("sent 123").fetchSemanticsNode().boundsInRoot
        assertEquals(rail.center.y, play.center.y, 1f)
        assertTrue(play.top < seek.bottom && play.bottom > seek.top)
        assertTrue(if (rtl) play.left >= seek.right else play.right <= seek.left)
        assertTrue(seek.width >= with(compose.density) { 48.dp.roundToPx() })
        assertTrue(seek.bottom <= minOf(elapsed.top, send.top, action.top))
        assertTrue(if (rtl) elapsed.right == seek.right else elapsed.left == seek.left)
        assertEquals(if (rtl) send.left else send.right, if (rtl) seek.left else seek.right, 1f)
        assertEquals(mark.center.y, elapsed.center.y, 1f)
        val markGap = if (rtl) elapsed.left - mark.right else mark.left - elapsed.right
        assertEquals(with(compose.density) { 4.dp.toPx() }, markGap, 1f)
        if (send.top < action.bottom) {
            assertTrue(if (rtl) send.right <= action.left else send.left >= action.right)
            assertEquals(mark.center.y, send.center.y, 1f)
        }
        val endInset = if (rtl) send.left - rail.left else rail.right - send.right
        assertEquals(with(compose.density) { 12.dp.toPx() }, endInset, 1f)
        assertTrue(send.bottom <= rail.bottom)
    }

    private fun history(text: (Int) -> String) =
        List(64) { index ->
            message(text(index)).copy(id = index + 1L, msgid = "m$index", dedupKey = "history-$index", timelineOrder = 64L - index)
        }

    private fun render(
        automatic: Boolean,
        listState: LazyListState? = null,
        rows: List<MessageEntity>? = null,
        richContentReady: () -> Boolean = { true },
        topContentPadding: Dp = 0.dp,
        networkId: Long = 1L,
        networkMediaHttp: NetworkMediaHttp? = null,
        cachedPreview: (String, Long?) -> CachedLinkPreview? = { _, _ -> null },
        loadPreview: suspend (String, Long?) -> LinkPreview?,
        loadAudioMetadata: suspend (String, Long?) -> AudioMetadata? = { _, _ -> null },
        onOpenLink: (String) -> Unit = {},
        text: String = LINK,
        showImages: () -> Boolean = { true },
        onOpenMedia: (String, Boolean) -> Unit = { _, _ -> },
        layoutDensity: () -> LayoutDensity = { LayoutDensity.COMFORTABLE },
        messageKind: () -> MessageKind = { MessageKind.PRIVMSG },
        onLongPress: (MessageEntity) -> Unit = {},
        uriHandler: UriHandler? = null,
        openIrcLink: ((IrcChannelLink) -> Unit)? = null,
        showCallCards: () -> Boolean = { true },
        selectionMessageId: () -> Long? = { null },
        blurredFools: () -> Set<String> = { emptySet() },
        openAlbum: (List<String>, Long?, Int?, Boolean) -> Unit = { _, _, _, _ -> },
        hideInlineAudioLinks: Boolean = false,
        replyToMsgid: String? = null,
        previousSameSenderMessage: Boolean = false,
        serverTime: Long = 1L,
        onAudioToggle: (AudioPlaybackRequest) -> Unit = {},
        onVoiceTranscribe: ((AudioPlaybackRequest, Boolean) -> Unit)? = null,
        timestampConfig: () -> TimestampConfig = { TimestampConfig() },
        layoutDirection: (() -> LayoutDirection)? = null,
        iconSet: UiIconSet = UiIconSet.MATERIAL,
    ) {
        val initialMessage = message(text).copy(replyToMsgid = replyToMsgid, serverTime = serverTime)
        compose.setContent {
            val kind = messageKind()
            val pages =
                remember(kind) {
                    val current = initialMessage.copy(kind = kind)
                    val messages =
                        if (previousSameSenderMessage) {
                            listOf(
                                current,
                                message("Previous message").copy(id = 2L, msgid = "original", dedupKey = "previous", timelineOrder = 0),
                            )
                        } else {
                            listOf(current)
                        }
                    flowOf(PagingData.from(rows ?: messages))
                }
            MotdTheme(dynamicColor = false, layoutDensity = layoutDensity(), timestampConfig = timestampConfig(), uiIconSet = iconSet) {
                CompositionLocalProvider(
                    LocalLayoutDirection provides (layoutDirection?.invoke() ?: LocalLayoutDirection.current),
                    LocalAutomaticRemoteMedia provides automatic,
                    LocalCallCardOptions provides CallCardOptions(enabled = showCallCards()),
                    LocalNetworkMediaHttp provides networkMediaHttp,
                    LocalOpenIrcChannelLink provides openIrcLink,
                    LocalOpenPhotoAlbum provides openAlbum,
                    LocalUriHandler provides (uriHandler ?: LocalUriHandler.current),
                ) {
                    val fools = blurredFools()
                    MessageList(
                        onOpenPalette = { _, _ -> },
                        items = pages.collectAsLazyPagingItems(),
                        listState = listState ?: rememberLazyListState(),
                        topContentPadding = topContentPadding,
                        selectionMessageId = selectionMessageId(),
                        foolPolicy =
                            remember(fools, networkId) {
                                MessageVisibilityPolicy(MessageVisibilitySpec(fools = fools, foolsMode = FoolsMode.BLUR), networkId = networkId)
                            },
                        networkId = networkId,
                        bufferId = initialMessage.bufferId,
                        conversationName = "#media",
                        hideInlineAudioLinks = hideInlineAudioLinks,
                        onAudioToggle = onAudioToggle,
                        voiceTranscriptionEnabled = onVoiceTranscribe != null,
                        voiceTranscriptionReady = onVoiceTranscribe != null,
                        onVoiceTranscribe = onVoiceTranscribe,
                        readMarkerTime = null,
                        onLongPress = onLongPress,
                        onReply = {},
                        onReact = { _, _ -> },
                        onOpenMedia = onOpenMedia,
                        onRetry = {},
                        loadPreview = loadPreview,
                        richContentReady = richContentReady(),
                        showImages = showImages(),
                        showLinkPreviews = true,
                        onOpenLink = onOpenLink,
                        cachedPreview = cachedPreview,
                        loadAudioMetadata = loadAudioMetadata,
                    )
                }
            }
        }
    }

    private fun assertCopiedLink(expected: String) {
        compose.onNodeWithTag("link_action_sheet").assertIsDisplayed()
        compose.onNodeWithTag("link_action_copy").performClick()
        compose.onNodeWithTag("link_action_sheet").assertDoesNotExist()
        compose.runOnIdle {
            val clipboard = RuntimeEnvironment.getApplication().getSystemService(ClipboardManager::class.java)
            val clip = clipboard.primaryClip
            assertEquals(expected, clip?.getItemAt(0)?.text?.toString())
        }
    }

    private fun awaitTag(
        tag: String,
        count: Int = 1,
    ) {
        compose.waitUntil(10_000) {
            compose.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().size >= count
        }
    }

    private fun imageResponse(): MockResponse =
        MockResponse()
            .setHeader("Content-Type", "image/png")
            .setBody(
                Buffer().write(
                    Base64.getDecoder().decode(
                        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=",
                    ),
                ),
            )

    private fun message(text: String) =
        MessageEntity(
            id = 1,
            bufferId = 1,
            msgid = "m1",
            serverTime = 1,
            sender = "alice",
            kind = MessageKind.PRIVMSG,
            text = text,
            isSelf = false,
            dedupKey = "remote-media-test",
            timelineOrder = 1,
        )

    private companion object {
        const val LINK = "https://example.test/audio"
        const val AUDIO_SEND_TIME = "audio_message_send_time"
        const val TRANSCRIBE_ACTION = "audio_transcription_action"
        const val TRANSCRIBE_CHOOSER = "audio_transcription_attachment_chooser"
        val PREVIEW = LinkPreview(LINK, "Example preview", null, null, "example.test")
    }
}
