package io.github.trevarj.motd

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import coil.EventListener
import coil.request.CachePolicy
import coil.request.ErrorResult
import coil.request.ImageRequest
import io.github.trevarj.motd.data.db.MessageKind
import io.github.trevarj.motd.data.prefs.ChannelAutoLoad
import io.github.trevarj.motd.data.prefs.ColorThemePreset
import io.github.trevarj.motd.data.prefs.LayoutDensity
import io.github.trevarj.motd.data.prefs.UiCornerStyle
import io.github.trevarj.motd.data.prefs.decodePalette
import io.github.trevarj.motd.data.repo.LinkPreview
import io.github.trevarj.motd.data.repo.LinkPreviewKind
import io.github.trevarj.motd.ui.components.LinkPreviewActions
import io.github.trevarj.motd.ui.components.LinkPreviewCard
import io.github.trevarj.motd.ui.components.LinkPreviewTransitionKey
import io.github.trevarj.motd.ui.components.LocalAutomaticRemoteMedia
import io.github.trevarj.motd.ui.components.LocalChannelAutoLoad
import io.github.trevarj.motd.ui.components.LocalLinkMediaConsent
import io.github.trevarj.motd.ui.components.LocalLinkPreviewActions
import io.github.trevarj.motd.ui.components.LocalNetworkMediaHttp
import io.github.trevarj.motd.ui.components.MESSAGE_TEXT_CONTRAST
import io.github.trevarj.motd.ui.components.MessageBubble
import io.github.trevarj.motd.ui.components.RemoteMediaConsent
import io.github.trevarj.motd.ui.components.RoutedInlineMediaFixture
import io.github.trevarj.motd.ui.components.assertMediaCornerPixels
import io.github.trevarj.motd.ui.components.solidMediaResponse
import io.github.trevarj.motd.ui.theme.LocalLottieMotionEnabled
import io.github.trevarj.motd.ui.theme.MotdTheme
import io.github.trevarj.motd.ui.theme.contrastRatio
import kotlinx.coroutines.CompletableDeferred
import okhttp3.mockwebserver.MockResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.UUID
import kotlin.math.roundToInt

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp")
class LinkPreviewCardUiTest {
    @get:Rule(order = 1)
    val uiDispatcher = UiDispatcherResetRule()

    @get:Rule val compose = createComposeRule()

    @Test fun paletteCardRendersAuthoredModesAndInkWithoutRequestingItsRemoteImage() {
        RoutedInlineMediaFixture().use { fixture ->
            val paired = decodePalette(javaClass.getResourceAsStream("/palettes/duplicate-last-valid.motd-palette.json")!!.use { it.readBytes() })
            val document = mutableStateOf(paired)
            compose.setContent {
                MotdTheme(dynamicColor = false) {
                    CompositionLocalProvider(LocalAutomaticRemoteMedia provides true, LocalNetworkMediaHttp provides fixture.http) {
                        Box(Modifier.width(320.dp)) {
                            LinkPreviewCard(
                                LinkPreview(
                                    url = "https://example.test/palette.motd-palette.json",
                                    title = "Ignored metadata",
                                    description = "Not a metadata card",
                                    imageUrl = "http://media.invalid/palette-must-not-load.png",
                                    siteName = null,
                                    kind = LinkPreviewKind.PALETTE,
                                    palette = document.value,
                                ),
                                loading = false,
                                networkId = fixture.networkId,
                                onClick = {},
                            )
                        }
                    }
                }
            }
            for ((name, palette) in listOf("paired" to paired, "light" to paired.copy(dark = null), "dark" to paired.copy(light = null))) {
                compose.runOnIdle { document.value = palette }
                compose.onNodeWithText(palette.name, useUnmergedTree = true).assertIsDisplayed()
                compose.onNodeWithText("Preview palette", useUnmergedTree = true).assertIsDisplayed()
                for ((mode, colors) in listOf("light" to palette.light, "dark" to palette.dark)) {
                    val sample = compose.onNodeWithTag("link_preview_palette_$mode", useUnmergedTree = true)
                    if (colors == null) {
                        sample.assertDoesNotExist()
                    } else {
                        sample.assertIsDisplayed()
                        val label = if (mode == "light") "Light" else "Dark"
                        compose.onNodeWithContentDescription("$label onSurface ${colors.onSurface}", useUnmergedTree = true).assertIsDisplayed()
                        val bitmap = sample.captureToImage().asAndroidBitmap()
                        assertTrue("$mode authored background", bitmapHasColor(bitmap, android.graphics.Color.parseColor(colors.background)))
                        assertTrue("$mode authored ink swatch", bitmapHasColor(bitmap, android.graphics.Color.parseColor(colors.onSurface)))
                    }
                }
                compose.onNodeWithTag("link_preview_thumbnail", useUnmergedTree = true).assertDoesNotExist()
                compose.onNodeWithText("Not a metadata card", useUnmergedTree = true).assertDoesNotExist()
                compose.onNodeWithText("Apply", useUnmergedTree = true).assertDoesNotExist()
                val card = compose.onNodeWithTag("link_preview_palette")
                card.assertHasClickAction()
                val png = File("build/reports/palettes/link-card-$name.png").apply { parentFile!!.mkdirs() }
                png.outputStream().use { card.captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
            assertEquals("Native palette cards must not load image metadata", 0, fixture.server.requestCount)
        }
    }

    @Test fun nativePaletteMiniatureUsesAuthoredInkUntilReadabilityIsEnabled() {
        val fixture = decodePalette(javaClass.getResourceAsStream("/palettes/duplicate-last-valid.motd-palette.json")!!.use { it.readBytes() })
        val colors = requireNotNull(fixture.light).copy(background = "#FFFFFF", surface = "#FFFFFF", onSurface = "#EEEEEE")
        val document = fixture.copy(light = colors, dark = null)
        val adjust = mutableStateOf(false)
        compose.setContent {
            MotdTheme(dynamicColor = false, useThemeTextColors = true, adjustPaletteReadability = adjust.value) {
                Box(Modifier.width(320.dp)) {
                    LinkPreviewCard(
                        LinkPreview("https://example.test/p.motd-palette.json", null, null, null, null, LinkPreviewKind.PALETTE, palette = document),
                        loading = false,
                        onClick = {},
                    )
                }
            }
        }

        fun sampleInk(): Color {
            val results = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText("Hello!", useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
            return results
                .single()
                .layoutInput.style.color
        }
        assertEquals(Color(0xFFEEEEEE), sampleInk())
        for (enabled in listOf(false, true)) {
            compose.runOnIdle { adjust.value = enabled }
            val image = compose.onNodeWithTag("link_preview_palette").captureToImage().asAndroidBitmap()
            val png = File("build/reports/palettes/link-card-readability-$enabled.png").apply { parentFile!!.mkdirs() }
            png.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        assertTrue(
            io.github.trevarj.motd.ui.theme
                .contrastRatio(sampleInk(), Color.White) >= 4.5f,
        )
        compose.onNodeWithContentDescription("Light onSurface #EEEEEE", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test fun everySharedMessageLayoutAndActionKeepsTheNativePaletteCardWithoutInlineImages() {
        val palette = decodePalette(javaClass.getResourceAsStream("/palettes/duplicate-last-valid.motd-palette.json")!!.use { it.readBytes() })
        val layout = mutableStateOf(LayoutDensity.COMFORTABLE)
        val kind = mutableStateOf(MessageKind.PRIVMSG)
        val preview = LinkPreview("https://example.test/p.motd-palette.json", null, null, null, null, LinkPreviewKind.PALETTE, palette = palette)
        compose.setContent {
            MotdTheme(dynamicColor = false, layoutDensity = layout.value) {
                CompositionLocalProvider(LocalAutomaticRemoteMedia provides false) {
                    Box(Modifier.width(360.dp)) {
                        MessageBubble(
                            sender = "alice",
                            text = preview.url,
                            timeMs = 0,
                            formattedTime = "12:00",
                            isSelf = false,
                            kind = kind.value,
                            showSender = true,
                            mediaUrls = emptyList(),
                            linkPreview = preview,
                            linkPreviewResolved = true,
                        )
                    }
                }
            }
        }
        for (density in LayoutDensity.entries) {
            for (messageKind in listOf(MessageKind.PRIVMSG, MessageKind.ACTION)) {
                compose.runOnIdle {
                    layout.value = density
                    kind.value = messageKind
                }
                compose.onNodeWithTag("link_preview_palette").assertIsDisplayed()
                compose.onNodeWithTag("link_preview_palette_light", useUnmergedTree = true).assertIsDisplayed()
                compose.onNodeWithTag("link_preview_palette_dark", useUnmergedTree = true).assertIsDisplayed()
            }
        }
    }

    private fun bitmapHasColor(
        bitmap: Bitmap,
        color: Int,
    ): Boolean {
        for (y in 0 until bitmap.height) {
            for (x in 0 until bitmap.width) {
                if (bitmap.getPixel(x, y) == color) return true
            }
        }
        return false
    }

    @Test fun mediaCornerPresetsClipEveryStateAndDecodedThumbnailsAndRestoreDefault() {
        RoutedInlineMediaFixture().use { fixture ->
            fixture.server.enqueue(solidMediaResponse())
            val state = mutableStateOf(LinkPreviewTransitionKey.AVAILABLE)
            val kind = mutableStateOf(LinkPreviewKind.WEB)
            val corners = mutableStateOf(UiCornerStyle.DEFAULT)
            val fill = Color(0xFFCCDDEE)
            var pixelsPerDp = 1f
            compose.setContent {
                pixelsPerDp = LocalDensity.current.density
                MotdTheme(dynamicColor = false, mediaCornerStyle = corners.value) {
                    val scheme = MaterialTheme.colorScheme
                    MaterialTheme(colorScheme = scheme.copy(surfaceContainerHighest = fill)) {
                        CompositionLocalProvider(
                            LocalLottieMotionEnabled provides false,
                            LocalAutomaticRemoteMedia provides true,
                            LocalNetworkMediaHttp provides fixture.http,
                        ) {
                            Box(Modifier.width(340.dp).background(Color.Cyan).padding(16.dp)) {
                                LinkPreviewCard(
                                    preview =
                                        if (state.value == LinkPreviewTransitionKey.AVAILABLE) {
                                            LinkPreview(
                                                "https://media.invalid/article",
                                                "Title",
                                                "Description",
                                                "http://media.invalid/link-mask.png",
                                                "media.invalid",
                                                kind.value,
                                            )
                                        } else {
                                            null
                                        },
                                    loading = state.value == LinkPreviewTransitionKey.LOADING,
                                    awaiting = state.value == LinkPreviewTransitionKey.AWAITING,
                                    failed = state.value == LinkPreviewTransitionKey.FAILED,
                                    networkId = fixture.networkId,
                                    onClick = {},
                                    modifier = Modifier.testTag("shape_card"),
                                )
                            }
                        }
                    }
                }
            }
            for (
            (renderState, previewKind) in
            LinkPreviewTransitionKey.entries.map { it to LinkPreviewKind.WEB } +
                (LinkPreviewTransitionKey.AVAILABLE to LinkPreviewKind.VIDEO)
            ) {
                compose.runOnIdle {
                    state.value = renderState
                    kind.value = previewKind
                    corners.value = UiCornerStyle.DEFAULT
                }
                val tag = if (previewKind == LinkPreviewKind.VIDEO) "link_preview_video_thumbnail" else "link_preview_thumbnail"
                val thumbnail = if (renderState == LinkPreviewTransitionKey.AVAILABLE) compose.onNodeWithTag(tag, useUnmergedTree = true) else null
                if (thumbnail != null) {
                    compose.waitUntil(10_000) {
                        if (compose.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isEmpty()) return@waitUntil false
                        val pixels = thumbnail.captureToImage().asAndroidBitmap()
                        pixels.getPixel(pixels.width / 2, (2 * pixelsPerDp).roundToInt()) == Color.Magenta.toArgb()
                    }
                }
                val card = compose.onNodeWithTag("shape_card", useUnmergedTree = true)
                val baseline = card.captureToImage().asAndroidBitmap()
                val bounds = card.fetchSemanticsNode().boundsInRoot
                for (preset in UiCornerStyle.entries + UiCornerStyle.DEFAULT) {
                    compose.runOnIdle { corners.value = preset }
                    val label = "$renderState $previewKind $preset"
                    val radius =
                        when (preset) {
                            UiCornerStyle.DEFAULT -> 12
                            UiCornerStyle.SQUARE -> 0
                            UiCornerStyle.SOFT -> 8
                            UiCornerStyle.ROUNDED -> 24
                        }
                    val thumbnailRadius = if (preset == UiCornerStyle.DEFAULT) 8 else radius
                    val pixels = card.captureToImage().asAndroidBitmap()
                    assertMediaCornerPixels(pixels, radius * pixelsPerDp, fill, pixelsPerDp, "$label card")
                    if (thumbnail != null) {
                        assertMediaCornerPixels(thumbnail.captureToImage().asAndroidBitmap(), thumbnailRadius * pixelsPerDp, Color.Magenta, pixelsPerDp, "$label loaded thumbnail")
                    }
                    assertEquals("$label unchanged bounds", bounds, card.fetchSemanticsNode().boundsInRoot)
                    if (preset == UiCornerStyle.DEFAULT) assertTrue("$label restored pixels", baseline.sameAs(pixels))
                }
            }
            assertTrue("thumbnail must really load through the controlled route", fixture.server.requestCount > 0)
            assertTrue(fixture.selectedNetworks.all { it == fixture.networkId })
        }
    }

    @Test fun titlesDescriptionsAndTextExcerptsFollowTextColorChoiceWhileSiteAndFailureStaySemantic() {
        val preset = mutableStateOf(ColorThemePreset.AYU_LIGHT)
        val kind = mutableStateOf(LinkPreviewKind.TEXT)
        val contrastingFill = mutableStateOf(false)
        val urlTitle = mutableStateOf(false)
        val failed = mutableStateOf(false)
        val useThemeTextColors = mutableStateOf(false)
        val url = "https://example.test/note"
        var fill = Color.Unspecified
        var siteInk = Color.Unspecified
        var errorInk = Color.Unspecified
        var paletteReadingInk = Color.Unspecified
        var failedLabel = ""
        compose.setContent {
            MotdTheme(dynamicColor = false, themePreset = preset.value, useThemeTextColors = useThemeTextColors.value, adjustPaletteReadability = true) {
                val scheme = MaterialTheme.colorScheme
                paletteReadingInk = scheme.onBackground
                val cardColor =
                    if (contrastingFill.value) {
                        if (preset.value == ColorThemePreset.AYU_LIGHT) Color(0xFF182836) else Color(0xFFF4E3D1)
                    } else {
                        scheme.surfaceContainerHighest
                    }
                fill = cardColor.compositeOver(scheme.background)
                siteInk = scheme.primary
                errorInk = scheme.error
                failedLabel =
                    androidx.compose.ui.res
                        .stringResource(R.string.chat_link_preview_failed)
                MaterialTheme(colorScheme = scheme.copy(surfaceContainerHighest = cardColor)) {
                    LinkPreviewCard(
                        preview =
                            if (failed.value) {
                                null
                            } else {
                                LinkPreview(url, if (urlTitle.value) null else "Reading title", "Reading description\nsecond line", null, "example.test", kind.value)
                            },
                        loading = false,
                        failed = failed.value,
                        onClick = {},
                    )
                }
            }
        }

        fun layoutOf(text: String): TextLayoutResult {
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(text, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            return layouts.single()
        }
        for (theme in listOf(ColorThemePreset.AYU_LIGHT, ColorThemePreset.AYU_DARK)) {
            for (themed in listOf(false, true)) {
                for (previewKind in LinkPreviewKind.entries.filter { it != LinkPreviewKind.PALETTE }) {
                    for (contrasting in listOf(false, true)) {
                        compose.runOnIdle {
                            preset.value = theme
                            useThemeTextColors.value = themed
                            kind.value = previewKind
                            contrastingFill.value = contrasting
                            urlTitle.value = previewKind == LinkPreviewKind.FILE
                            failed.value = false
                        }
                        compose.waitForIdle()
                        val seed =
                            when {
                                themed -> paletteReadingInk
                                theme == ColorThemePreset.AYU_LIGHT -> Color(0xFF171717)
                                else -> Color(0xFFF5F5F5)
                            }
                        val title = layoutOf(if (previewKind == LinkPreviewKind.FILE) url else "Reading title")
                        val description = layoutOf("Reading description\nsecond line")
                        val label = "$theme themed=$themed $previewKind contrastingFill=$contrasting"
                        val titleInk = title.layoutInput.style.color
                        assertTrue("$label readable title", contrastRatio(titleInk, fill) >= MESSAGE_TEXT_CONTRAST)
                        assertEquals("$label shared reading ink", titleInk, description.layoutInput.style.color)
                        if (contrastRatio(seed, fill) >= MESSAGE_TEXT_CONTRAST) {
                            assertEquals("$label preserves legible selected text mode", seed, titleInk)
                        }
                        val metadataInk = layoutOf("example.test").layoutInput.style.color
                        assertTrue("$label readable site metadata", contrastRatio(metadataInk, fill) >= 4.5)
                        if (contrastRatio(siteInk, fill) >= 4.5) {
                            assertEquals("$label preserves legible site accent", siteInk, metadataInk)
                        }
                        assertEquals("$label text excerpt font", if (previewKind == LinkPreviewKind.TEXT) FontFamily.Monospace else FontFamily.Default, description.layoutInput.style.fontFamily)
                        if (previewKind == LinkPreviewKind.TEXT) compose.onNodeWithTag("link_preview_text_body", useUnmergedTree = true).assertIsDisplayed()
                    }
                }
                compose.runOnIdle { failed.value = true }
                assertEquals("$theme themed=$themed failure status", errorInk, layoutOf(failedLabel).layoutInput.style.color)
            }
        }
    }

    @Test fun duplicateMetadataAndFailedDecodesNeverReserveAnImageOrExpand() {
        val url = "https://example.test/guide"
        val image = "http://media.invalid/${UUID.randomUUID()}.png"
        val failed = CompletableDeferred<Unit>()
        val listener =
            object : EventListener {
                override fun onError(
                    request: ImageRequest,
                    result: ErrorResult,
                ) {
                    if (request.data == image && request.networkCachePolicy == CachePolicy.ENABLED) failed.complete(Unit)
                }
            }
        RoutedInlineMediaFixture(listener).use { fixture ->
            fixture.server.enqueue(MockResponse().setHeader("Content-Type", "image/png").setBody("not an image"))
            val title = "Example guide"
            val base = LinkPreview(url, title, null, null, "Example site")
            val preview = mutableStateOf(base)
            val automatic = mutableStateOf(false)
            compose.setContent {
                MotdTheme(dynamicColor = false) {
                    CompositionLocalProvider(LocalAutomaticRemoteMedia provides automatic.value, LocalNetworkMediaHttp provides fixture.http) {
                        Box(Modifier.width(320.dp)) {
                            LinkPreviewCard(preview.value, loading = false, networkId = fixture.networkId, onClick = {})
                        }
                    }
                }
            }
            val strip = compose.onNodeWithTag("link_preview_strip", useUnmergedTree = true)
            val baseline = strip.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            val headline = compose.onNodeWithText(title, useUnmergedTree = true)
            val start = headline.fetchSemanticsNode().boundsInRoot.left
            for (description in listOf("", "  example   GUIDE  ", "Example site", "example.test", url, "image/png")) {
                compose.runOnIdle { preview.value = base.copy(description = description, imageUrl = image) }
                assertEquals(baseline, strip.fetchSemanticsNode().boundsInRoot)
                assertEquals(start, headline.fetchSemanticsNode().boundsInRoot.left, 0f)
                compose.onNodeWithTag("link_preview_thumbnail", true).assertDoesNotExist()
                compose.onNodeWithTag("link_preview_expand", true).assertDoesNotExist()
            }
            compose.runOnIdle {
                assertEquals(0, fixture.server.requestCount)
                automatic.value = true
            }
            compose.waitUntil(10_000) {
                compose.waitForIdle()
                failed.isCompleted
            }
            assertEquals(1, fixture.server.requestCount)
            compose.onNodeWithTag("link_preview_thumbnail", true).assertDoesNotExist()
            compose.onNodeWithTag("link_preview_expand", true).assertDoesNotExist()
            assertEquals(baseline, strip.fetchSemanticsNode().boundsInRoot)
            assertEquals(start, headline.fetchSemanticsNode().boundsInRoot.left, 0f)
            val excerpt = "A useful article excerpt"
            compose.runOnIdle { preview.value = base.copy(description = excerpt, imageUrl = image) }
            val body = compose.onNodeWithText(excerpt, useUnmergedTree = true).assertIsDisplayed()
            compose.onNodeWithTag("link_preview_full", true).assertIsDisplayed()
            val bodyStart = body.fetchSemanticsNode().boundsInRoot.left
            compose.runOnIdle { preview.value = base.copy(description = excerpt) }
            assertEquals(bodyStart, body.fetchSemanticsNode().boundsInRoot.left, 0f)
        }
    }

    @Test fun deniedThumbnailHasAnIndependentManualActionWithoutOpeningTheArticle() {
        RoutedInlineMediaFixture().use { fixture ->
            val image = "http://media.invalid/${UUID.randomUUID()}.png"
            val article = mutableStateOf(LinkPreview("https://article.invalid/story", "Headline", null, image, "Article"))
            val ready = mutableStateOf(true)
            val canRequest = mutableStateOf(true)
            var opens = 0
            var pageGrants = 0
            fixture.server.enqueue(solidMediaResponse())
            compose.setContent {
                MotdTheme(dynamicColor = false) {
                    CompositionLocalProvider(
                        LocalAutomaticRemoteMedia provides false,
                        LocalChannelAutoLoad provides ChannelAutoLoad(enabled = true, images = false),
                        LocalLinkMediaConsent provides RemoteMediaConsent(grant = { pageGrants++ }),
                        LocalLinkPreviewActions provides LinkPreviewActions(article.value.url, null, { true }, ready, false, canRequest.value),
                        LocalNetworkMediaHttp provides fixture.http,
                    ) {
                        LinkPreviewCard(article.value, loading = false, networkId = fixture.networkId, onClick = { opens++ })
                    }
                }
            }
            compose.waitUntil(10_000) { compose.onAllNodesWithTag("link_preview_load_thumbnail").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Channel auto-load is off for this media", useUnmergedTree = true).assertExists()
            assertTrue(fixture.selectedNetworks.isEmpty())
            compose.runOnIdle { canRequest.value = false }
            compose.onNodeWithTag("link_preview_load_thumbnail").assertDoesNotExist()
            compose.runOnIdle { canRequest.value = true }
            compose.onNodeWithTag("link_preview_load_thumbnail").performClick()
            compose.waitUntil(10_000) { compose.onAllNodesWithTag("link_preview_thumbnail", true).fetchSemanticsNodes().isNotEmpty() }
            compose.runOnIdle { article.value = article.value.copy(imageUrl = "$image?replacement") }
            compose.waitUntil(10_000) { compose.onAllNodesWithTag("link_preview_load_thumbnail").fetchSemanticsNodes().isNotEmpty() }
            compose.runOnIdle {
                assertEquals(0, pageGrants)
                assertEquals(0, opens)
                assertEquals(listOf(fixture.networkId), fixture.selectedNetworks.toList())
                assertEquals(1, fixture.server.requestCount)
            }
        }
    }

    @Test fun loadingGlintPausesWhileScrollingAndExpansionReplacesTheStripAction() {
        val url = "https://example.test/article"
        val ready = mutableStateOf(true)
        val article = mutableStateOf<LinkPreview?>(null)
        var opens = 0
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                CompositionLocalProvider(
                    LocalLinkPreviewActions provides LinkPreviewActions(url, null, { true }, ready, true, true),
                ) {
                    Box(Modifier.width(320.dp)) {
                        LinkPreviewCard(article.value, loading = article.value == null, onClick = { opens++ }, modifier = Modifier.testTag("preview"))
                    }
                }
            }
        }
        val card = compose.onNodeWithTag("preview", true)
        val glint = compose.onNodeWithTag("link_preview_glint", true)
        val bounds = card.fetchSemanticsNode().boundsInRoot
        glint.assertIsDisplayed()
        compose.runOnIdle { ready.value = false }
        glint.assertDoesNotExist()
        compose.onNodeWithTag("link_preview_loading", true).assertIsDisplayed()
        compose.runOnIdle { ready.value = true }
        glint.assertIsDisplayed()
        compose.mainClock.autoAdvance = false
        try {
            compose.runOnIdle {
                article.value = LinkPreview(url, "Headline", "A distinct article excerpt", null, "Example")
                Snapshot.sendApplyNotifications()
            }
            compose.mainClock.advanceTimeBy(48)
            glint.assertDoesNotExist()
            compose.onNodeWithTag("link_preview_loading", true).assertDoesNotExist()
            assertEquals(bounds, card.fetchSemanticsNode().boundsInRoot)
            compose.onNodeWithTag("link_preview_expand").performClick()
            compose.mainClock.advanceTimeBy(48)
            compose.onNodeWithTag("link_preview_expand", true).assertDoesNotExist()
            compose.onNodeWithTag("link_preview_strip", true).assertDoesNotExist()
            compose.onNodeWithText("A distinct article excerpt", useUnmergedTree = true).assertIsDisplayed()
            assertEquals(0, opens)
            compose.onNodeWithText("Headline").performClick()
            compose.runOnIdle { assertEquals(1, opens) }
        } finally {
            compose.mainClock.autoAdvance = true
        }
    }

    @Test fun loadingGlintOnlyRepaintsTheReservedStripAndHonorsReducedMotion() {
        val motion = mutableStateOf(true)
        val loading = mutableStateOf(false)
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                CompositionLocalProvider(LocalLottieMotionEnabled provides motion.value) {
                    Box(Modifier.width(320.dp)) {
                        LinkPreviewCard(null, loading.value, onClick = {}, modifier = Modifier.testTag("preview"))
                    }
                }
            }
        }
        val card = compose.onNodeWithTag("preview", useUnmergedTree = true)
        val glint = compose.onNodeWithTag("link_preview_glint", useUnmergedTree = true)
        val bounds = card.fetchSemanticsNode().boundsInRoot
        compose.mainClock.autoAdvance = false
        try {
            compose.runOnIdle {
                loading.value = true
                Snapshot.sendApplyNotifications()
            }
            compose.mainClock.advanceTimeBy(64)
            glint.assertIsDisplayed()
            compose.mainClock.advanceTimeBy(620)
            val first = card.captureToImage().asAndroidBitmap()
            compose.mainClock.advanceTimeBy(620)
            assertFalse(first.sameAs(card.captureToImage().asAndroidBitmap()))
            assertEquals(bounds, card.fetchSemanticsNode().boundsInRoot)
            compose.runOnIdle {
                motion.value = false
                Snapshot.sendApplyNotifications()
            }
            compose.mainClock.advanceTimeBy(64)
            glint.assertDoesNotExist()
            compose.onNodeWithTag("link_preview_loading", true).assertIsDisplayed()
            val still = card.captureToImage().asAndroidBitmap()
            compose.mainClock.advanceTimeBy(620)
            assertTrue(still.sameAs(card.captureToImage().asAndroidBitmap()))
            compose.runOnIdle {
                motion.value = true
                loading.value = false
                Snapshot.sendApplyNotifications()
            }
            compose.mainClock.advanceTimeBy(64)
            glint.assertDoesNotExist()
            compose.onNodeWithTag("link_preview_unavailable", true).assertIsDisplayed()
            assertEquals(bounds, card.fetchSemanticsNode().boundsInRoot)
        } finally {
            compose.mainClock.autoAdvance = true
        }
    }

    @Test fun text_preview_exposes_a_dedicated_body() {
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                LinkPreviewCard(
                    preview = LinkPreview("https://example.test/note.txt", "note.txt", "line one\nline two", null, "example.test", LinkPreviewKind.TEXT),
                    loading = false,
                    onClick = {},
                )
            }
        }
        compose.onNodeWithTag("link_preview_text_body", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test fun awaiting_preview_fetches_once_on_tap() {
        var requests = 0
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                LinkPreviewCard(
                    preview = null,
                    loading = false,
                    awaiting = true,
                    onClick = { requests++ },
                )
            }
        }

        compose
            .onNodeWithTag("link_preview_awaiting")
            .assertHasClickAction()
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.ContentDescription))
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Text))
            .performTouchInput { click() }
        assertEquals(1, requests)
    }

    @Test fun loading_preview_is_not_clickable() {
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                LinkPreviewCard(preview = null, loading = true, onClick = {})
            }
        }

        compose.onNodeWithTag("link_preview_awaiting").assertDoesNotExist()
        compose.onNodeWithTag("link_preview_loading").assertIsDisplayed().assertHasNoClickAction()
    }

    @Test fun failedPreviewExposesStableRetryAction() {
        var retries = 0
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                LinkPreviewCard(preview = null, loading = false, failed = true, onClick = { retries++ })
            }
        }

        compose.onNodeWithTag("link_preview_failed").assertIsDisplayed().performTouchInput { click() }
        assertEquals(1, retries)
    }

    @Test fun wikipedia_preview_exposes_its_article_extract() {
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                LinkPreviewCard(
                    preview =
                        LinkPreview(
                            "https://en.wikipedia.org/wiki/Alan_Turing",
                            "Alan Turing",
                            "Alan Turing was an English mathematician and computer scientist.",
                            "https://upload.wikimedia.org/turing.jpg",
                            "Wikipedia",
                            LinkPreviewKind.WIKIPEDIA,
                        ),
                    loading = false,
                    onClick = {},
                )
            }
        }
        compose.onNodeWithTag("link_preview_wikipedia_body", useUnmergedTree = true).assertIsDisplayed()
    }
}
