package io.github.trevarj.motd.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import io.github.trevarj.motd.R
import io.github.trevarj.motd.UiDispatcherResetRule
import io.github.trevarj.motd.audio.AudioAttachment
import io.github.trevarj.motd.audio.AudioPlaybackState
import io.github.trevarj.motd.data.db.MessageKind
import io.github.trevarj.motd.data.prefs.AppearanceConfig
import io.github.trevarj.motd.data.prefs.AvatarShape
import io.github.trevarj.motd.data.prefs.AvatarStyle
import io.github.trevarj.motd.data.prefs.BubbleCornerStyle
import io.github.trevarj.motd.data.prefs.ChatWallpaperPreset
import io.github.trevarj.motd.data.prefs.ColorThemePreset
import io.github.trevarj.motd.data.prefs.ComfortableBubbleColor
import io.github.trevarj.motd.data.prefs.ComfortableBubbleColorRole
import io.github.trevarj.motd.data.prefs.CompactNickBrackets
import io.github.trevarj.motd.data.prefs.CustomWallpaperStore
import io.github.trevarj.motd.data.prefs.LayoutDensity
import io.github.trevarj.motd.data.prefs.MessageSpacing
import io.github.trevarj.motd.data.prefs.NickColorPalette
import io.github.trevarj.motd.data.prefs.NickMentionStyle
import io.github.trevarj.motd.data.prefs.SavedWallpaperDesign
import io.github.trevarj.motd.data.prefs.SurfaceEffects
import io.github.trevarj.motd.data.prefs.UiCornerStyle
import io.github.trevarj.motd.data.prefs.WallpaperLibrary
import io.github.trevarj.motd.data.prefs.WallpaperPatternRef
import io.github.trevarj.motd.data.prefs.WallpaperPatternRefKind
import io.github.trevarj.motd.data.prefs.WallpaperSelection
import io.github.trevarj.motd.data.prefs.WallpaperStarters
import io.github.trevarj.motd.data.prefs.resolveWallpaper
import io.github.trevarj.motd.ui.chat.ChatWallpaperBackground
import io.github.trevarj.motd.ui.chat.LocalWallpaperNeedsReadableBacking
import io.github.trevarj.motd.ui.theme.LocalLottieMotionEnabled
import io.github.trevarj.motd.ui.theme.LocalMotdSemanticColors
import io.github.trevarj.motd.ui.theme.LocalNickColors
import io.github.trevarj.motd.ui.theme.MotdTheme
import io.github.trevarj.motd.ui.theme.NickColorScheme
import io.github.trevarj.motd.ui.theme.TimestampConfig
import io.github.trevarj.motd.ui.theme.contrastRatio
import io.github.trevarj.motd.ui.theme.ensureContrast
import io.github.trevarj.motd.ui.theme.fixedThemeScheme
import io.github.trevarj.motd.ui.theme.semanticColors
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp")
class MessageBubbleFooterUiTest {
    @get:Rule(order = 1)
    val uiDispatcher = UiDispatcherResetRule()

    @get:Rule val compose = createComposeRule()

    @Test
    @Config(sdk = [35])
    fun nativeBlurCoversAllBackingsAndIntensitiesWithoutBlurringForegroundOrChangingOff() {
        data class Case(
            val density: LayoutDensity,
            val kind: MessageKind,
            val nick: Boolean,
            val opacity: Int = 0,
            val self: Boolean = false,
            val sender: Boolean = true,
            val intensities: List<Int> = listOf(75),
            val mention: Boolean = false,
        )
        val current = mutableStateOf(Case(LayoutDensity.COMFORTABLE, MessageKind.PRIVMSG, false))
        val blur = mutableStateOf(0)
        val invertedWallpaper = mutableStateOf(false)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                val row = current.value
                BlurSample(
                    row.density,
                    row.kind,
                    row.nick,
                    row.opacity,
                    blur.value,
                    showSender = row.sender,
                    isSelf = row.self,
                    invertWallpaper = { invertedWallpaper.value },
                    mention = row.mention,
                )
            }
        }
        val sample = compose.onNodeWithTag("blur_sample")
        val cases =
            LayoutDensity.entries.flatMap { density ->
                listOf(MessageKind.PRIVMSG, MessageKind.ACTION).flatMap { kind ->
                    listOf(false, true).map { nick -> Case(density, kind, nick) }
                } + Case(density, MessageKind.NOTICE, false)
            } +
                listOf(
                    Case(LayoutDensity.COMFORTABLE, MessageKind.PRIVMSG, false, sender = false),
                    Case(LayoutDensity.COMFORTABLE, MessageKind.PRIVMSG, false, self = true),
                    Case(LayoutDensity.COMFORTABLE, MessageKind.PRIVMSG, false, self = true, sender = false),
                    Case(LayoutDensity.COMFORTABLE, MessageKind.PRIVMSG, false, opacity = 37, intensities = listOf(25, 75, 100)),
                    Case(LayoutDensity.COMPACT, MessageKind.ACTION, true, opacity = 37),
                    Case(LayoutDensity.COMFORTABLE, MessageKind.PRIVMSG, false, opacity = 100),
                    Case(LayoutDensity.TWO_LINE, MessageKind.ACTION, false, opacity = 37),
                    Case(LayoutDensity.TWO_LINE, MessageKind.ACTION, false, opacity = 100),
                ) +
                listOf(0, 37, 100).map {
                    Case(LayoutDensity.TWO_LINE, MessageKind.ACTION, false, opacity = it, mention = true)
                }
        for (row in cases) {
            val label = row.toString()
            compose.runOnIdle {
                current.value = row
                blur.value = 0
                invertedWallpaper.value = false
            }
            val original = sample.captureToImage().asAndroidBitmap()
            // A near-solid antialiased pixel can round to the ink byte on one background.
            // Both opposite checker colors must paint that byte before treating it as solid ink.
            compose.runOnIdle { invertedWallpaper.value = true }
            val opposite = sample.captureToImage().asAndroidBitmap()
            compose.runOnIdle { invertedWallpaper.value = false }
            val parent = sample.fetchSemanticsNode().boundsInRoot
            val backing = compose.onNodeWithTag("blur_backing", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            val left = (backing.left - parent.left).toInt()
            val right = (backing.right - parent.left).toInt()
            val top = (backing.top - parent.top).toInt()
            val xs = (left + 24) until (right - 24)
            assertTrue("$label has a real painted sample band", !xs.isEmpty())

            fun assertActionGutters(image: Bitmap) {
                if (row.density != LayoutDensity.TWO_LINE || row.kind != MessageKind.ACTION) return
                val gutterXs = (left until left + 4) + (right - 4 until right)
                val bottom = (backing.bottom - parent.top).toInt()
                for (y in top until bottom) {
                    for (x in gutterXs) {
                        val wallpaper = if ((x / 32 + y / 32) % 2 == 0) Color.White else Color.Black
                        assertEquals("$label leaves the wallpaper visible at $x,$y", wallpaper.toArgb(), image.getPixel(x, y))
                    }
                }
            }
            assertActionGutters(original)

            fun edgeStep(image: Bitmap): Int {
                val values = xs.map { image.getPixel(it, top + 1) and 255 }
                // Low blur softens edges before the wide tiles lose their flat-color extrema.
                return values.zipWithNext().maxOf { (before, after) -> kotlin.math.abs(after - before) }
            }
            val body = compose.onNodeWithText("Reading wallpaper with crisp text", substring = true, useUnmergedTree = true)
            val text = body.textLayout()
            val ink = text.inkAt("Reading")
            val textBounds = body.fetchSemanticsNode().boundsInRoot
            val first = text.getBoundingBox(text.layoutInput.text.indexOf("Reading"))
            val glyphs =
                ((textBounds.left - parent.left + first.left).toInt() until (textBounds.left - parent.left + first.right).toInt()).flatMap { x ->
                    ((textBounds.top - parent.top + first.top).toInt() until (textBounds.top - parent.top + first.bottom).toInt()).mapNotNull { y ->
                        (x to y).takeIf { original.getPixel(x, y) == ink.toArgb() && opposite.getPixel(x, y) == ink.toArgb() }
                    }
                }
            assertTrue("$label contains background-invariant solid glyph pixels", glyphs.isNotEmpty())
            val edgeSteps = mutableListOf(edgeStep(original))
            for (intensity in row.intensities) {
                compose.runOnIdle { blur.value = intensity }
                val blurred = sample.captureToImage().asAndroidBitmap()
                assertActionGutters(blurred)
                edgeSteps += edgeStep(blurred)
                val changedGlyphs = glyphs.filter { (x, y) -> blurred.getPixel(x, y) != ink.toArgb() }
                val changedColors = changedGlyphs.take(3).map { (x, y) -> "$x,$y ${ink.toArgb().toUInt().toString(16)} -> ${blurred.getPixel(x, y).toUInt().toString(16)}" }
                assertTrue("$label blur=$intensity leaves solid glyphs sharp: $changedColors", changedGlyphs.isEmpty())
                assertEquals("$label never blurs the wallpaper outside a message", original.getPixel(4, 4), blurred.getPixel(4, 4))
                if (row.density == LayoutDensity.COMFORTABLE) {
                    assertEquals("$label retains the grouped outline", original.getPixel(left, top), blurred.getPixel(left, top))
                }
            }
            if (row.opacity < 100) {
                assertTrue("$label smooths wallpaper edges at zero/intermediate tint: $edgeSteps", edgeSteps[1] < edgeSteps[0] - 4)
                assertTrue("$label higher intensity cannot sharpen edges: $edgeSteps", edgeSteps.zipWithNext().all { (before, after) -> after <= before })
            }
            compose.runOnIdle { blur.value = 0 }
            assertTrue("$label blur Off restores exact baseline pixels", original.sameAs(sample.captureToImage().asAndroidBitmap()))
        }
    }

    @Test
    @Config(sdk = [35])
    fun blurTracksSourceFramesScrollAndLayerTranslationWithoutMovingWallpaperSamples() {
        val frame = mutableStateOf(0f)
        val translation = mutableStateOf(Offset.Zero)
        val viewportHeight = mutableStateOf(260)
        val scrolling = ScrollState(0)
        val blur = mutableStateOf(75)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                BlurSample(
                    LayoutDensity.COMPACT,
                    MessageKind.PRIVMSG,
                    false,
                    0,
                    blur.value,
                    frame = { frame.value },
                    translation = { translation.value },
                    scrolling = scrolling,
                    viewportHeight = viewportHeight.value,
                )
            }
        }
        val sample = compose.onNodeWithTag("blur_sample")

        fun band(): List<Int> {
            val image = sample.captureToImage().asAndroidBitmap()
            val parent = sample.fetchSemanticsNode().boundsInRoot
            val row = compose.onNodeWithTag("blur_backing", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            // Fixed screen-space points remain inside the backing before and after each motion.
            val y = 80
            assertTrue("sample remains inside the moving backing", y >= row.top - parent.top && y < row.bottom - parent.top)
            return (80 until 280).map { image.getPixel(it, y) }
        }
        val original = band()
        compose.runOnIdle { frame.value = 16f }
        val animated = band()
        assertTrue("draw-only wallpaper changes reach already-recorded consumers", original != animated)
        compose.runOnIdle { frame.value = 0f }
        assertEquals("source frame restoration", original, band())
        compose.runOnIdle { translation.value = Offset(0f, -2f) }
        assertEquals("graphicsLayer translation must not drag wallpaper", original, band())
        compose.runOnIdle { translation.value = Offset.Zero }
        compose.runOnIdle { runBlocking { scrolling.scrollTo(2) } }
        compose.runOnIdle { viewportHeight.value = 220 }
        assertEquals("IME viewport remeasurement must not drag wallpaper", original, band())
        compose.runOnIdle { viewportHeight.value = 260 }
        assertEquals("scroll placement must not drag wallpaper", original, band())
        compose.runOnIdle {
            runBlocking { scrolling.scrollTo(0) }
            blur.value = 0
        }
        val off = sample.captureToImage().asAndroidBitmap()
        compose.runOnIdle { blur.value = 75 }
        assertTrue("returning from Off reattaches live native layers", !off.sameAs(sample.captureToImage().asAndroidBitmap()))
    }

    @Test
    @Config(sdk = [30])
    fun preAndroid12RetainsUnblurredTintForAllLayoutsAndZeroOpacity() {
        val layout = mutableStateOf(LayoutDensity.COMFORTABLE)
        val blur = mutableStateOf(0)
        val opacity = mutableStateOf(0)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                BlurSample(layout.value, MessageKind.ACTION, true, opacity.value, blur.value, audio = true, viewportHeight = 360)
            }
        }
        for (density in LayoutDensity.entries) {
            for (percent in listOf(0, 37, 100)) {
                compose.runOnIdle {
                    layout.value = density
                    opacity.value = percent
                    blur.value = 0
                }
                val baseline = compose.onNodeWithTag("blur_sample").captureToImage().asAndroidBitmap()
                compose.runOnIdle { blur.value = 100 }
                assertTrue("$density opacity=$percent keeps the existing tint-only fallback", baseline.sameAs(compose.onNodeWithTag("blur_sample").captureToImage().asAndroidBitmap()))
            }
        }
    }

    @Test
    @Config(sdk = [35])
    fun nativeBlurPreservesTwoLineMentionBackingsAndAccentsWithoutBlurringReplies() {
        val layout = mutableStateOf(LayoutDensity.COMFORTABLE)
        val kind = mutableStateOf(MessageKind.PRIVMSG)
        val blur = mutableStateOf(0)
        val mention = mutableStateOf(true)
        val opacity = mutableStateOf(0)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                BlurSample(layout.value, kind.value, true, opacity.value, blur.value, mention = mention.value, reply = ReplyPreviewData("quoted", "Quoted reply"), viewportHeight = 360)
            }
        }
        for (density in LayoutDensity.entries) {
            val roles = listOf(MessageKind.PRIVMSG, MessageKind.NOTICE, MessageKind.ACTION)
            for ((messageKind, percent) in roles.flatMap { kind -> listOf(0, 37).map { kind to it } }) {
                compose.runOnIdle {
                    layout.value = density
                    kind.value = messageKind
                    mention.value = true
                    blur.value = 0
                    opacity.value = percent
                }
                val sample = compose.onNodeWithTag("blur_sample")
                val highlighted = sample.captureToImage().asAndroidBitmap()
                val reply = compose.onNodeWithText("Quoted reply", useUnmergedTree = true)
                val originalReply = reply.captureToImage().asAndroidBitmap()
                compose.runOnIdle { blur.value = 100 }
                val highlightedBlur = sample.captureToImage().asAndroidBitmap()
                val accentPixels =
                    if (density == LayoutDensity.TWO_LINE) {
                        val sampleBounds = sample.fetchSemanticsNode().boundsInRoot
                        val backingBounds = compose.onNodeWithTag("blur_backing", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
                        val top = (backingBounds.top - sampleBounds.top).toInt()
                        val bottom = (backingBounds.bottom - sampleBounds.top).toInt()
                        val middle = (top + bottom) / 2
                        listOf(5 to middle).also {
                            assertTrue("$messageKind mention has a rail distinct from its fill", highlighted.getPixel(5, middle) != highlighted.getPixel(7, middle))
                        }
                    } else {
                        val primary = requireNotNull(fixedThemeScheme(ColorThemePreset.AYU_LIGHT)).primary.toArgb()
                        buildList {
                            for (x in 0 until 3) {
                                for (y in 0 until highlighted.height) {
                                    if (highlighted.getPixel(x, y) == primary) add(x to y)
                                }
                            }
                        }.also { assertTrue("$density $messageKind mention has a primary leading rail", it.isNotEmpty()) }
                    }
                assertTrue("$density $messageKind mention accent stays sharp at opacity=$percent", accentPixels.all { (x, y) -> highlighted.getPixel(x, y) == highlightedBlur.getPixel(x, y) })
                if (density == LayoutDensity.TWO_LINE || messageKind == MessageKind.ACTION) {
                    assertTrue("$density $messageKind mention opacity=$percent samples wallpaper blur", !highlighted.sameAs(highlightedBlur))
                } else {
                    assertTrue("$density $messageKind incoming opaque mention remains exact", highlighted.sameAs(highlightedBlur))
                }
                assertTrue("$density $messageKind reply stays sharp and opaque", originalReply.sameAs(reply.captureToImage().asAndroidBitmap()))
                compose.runOnIdle {
                    mention.value = false
                    blur.value = 0
                }
                val ordinary = sample.captureToImage().asAndroidBitmap()
                assertTrue("$density $messageKind nonmention has no attention accent", accentPixels.all { (x, y) -> ordinary.getPixel(x, y) != highlighted.getPixel(x, y) })
                if (density == LayoutDensity.TWO_LINE) {
                    val sampleBounds = sample.fetchSemanticsNode().boundsInRoot
                    val backing = compose.onNodeWithTag("blur_backing", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
                    val top = (backing.top - sampleBounds.top).toInt()
                    val bottom = (backing.bottom - sampleBounds.top).toInt()
                    val railStart = (backing.left - sampleBounds.left).toInt() + 4
                    for (y in top.coerceAtLeast(0) until bottom.coerceAtMost(ordinary.height)) {
                        for (x in 0 until ordinary.width) {
                            if (x in railStart until railStart + 3 && y in top + 12 until bottom - 12) continue
                            val actual = highlighted.getPixel(x, y)
                            val expected = ordinary.getPixel(x, y)
                            if (actual == expected) continue
                            assertTrue(
                                "$messageKind mention keeps the ordinary backing at $x,$y",
                                (0..3).all { channel ->
                                    val shift = channel * 8
                                    kotlin.math.abs((actual ushr shift and 255) - (expected ushr shift and 255)) <= 1
                                },
                            )
                        }
                    }
                }
                val ordinaryReply = reply.captureToImage().asAndroidBitmap()
                if (density == LayoutDensity.COMPACT && messageKind == MessageKind.ACTION) {
                    val sampleBounds = sample.fetchSemanticsNode().boundsInRoot
                    val bounds = compose.onNodeWithTag("blur_backing", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
                    val y = (bounds.center.y - sampleBounds.top).toInt()
                    for (x in 0..2) assertEquals("ordinary Compact ACTION has no leading rail", ordinary.getPixel(7, y), ordinary.getPixel(x, y))
                }
                compose.runOnIdle { blur.value = 100 }
                assertTrue("$density $messageKind ordinary reply is independent of backing blur", ordinaryReply.sameAs(reply.captureToImage().asAndroidBitmap()))
            }
        }
    }

    @Test
    @Config(sdk = [35])
    fun presenceCapsulesAndCardsTintAndBlurTheWallpaperOnceAcrossExpansion() {
        val density = mutableStateOf(LayoutDensity.COMPACT)
        val group = mutableStateOf(false)
        val opacity = mutableStateOf(100)
        val blur = mutableStateOf(0)
        val readable = mutableStateOf(false)
        val lines = listOf("Mina joined the channel", "Leah left the channel")
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                BlurSample(
                    density.value,
                    MessageKind.JOIN,
                    nicknameBackgrounds = false,
                    opacity = opacity.value,
                    blur = blur.value,
                    showMessage = false,
                    readableBacking = readable.value,
                ) {
                    SystemEventPill(
                        summary = if (group.value) "1 joined · 1 left" else lines.first(),
                        lineCount = if (group.value) lines.size else 1,
                        loadLines = { lines },
                        contentKey = lines,
                        containerModifier = Modifier.testTag("event_container"),
                    )
                }
            }
        }

        fun checkSurface(tag: String) {
            val label = "${density.value} $tag"
            val surface = compose.onNodeWithTag(tag, useUnmergedTree = true)

            fun band(): List<Color> {
                val image = surface.captureToImage().asAndroidBitmap()
                return (16 until image.width - 16).map { Color(image.getPixel(it, 2)) }
            }

            val opaque = band()
            assertEquals("$label covers the wallpaper", 1, opaque.distinct().size)
            compose.runOnIdle { opacity.value = 0 }
            val wallpaper = band()
            assertEquals("$label clears to the wallpaper", setOf(Color.Black, Color.White), wallpaper.toSet())
            compose.runOnIdle { opacity.value = 37 }
            val tinted = band()
            for (i in tinted.indices) {
                val expected = opaque[i].copy(alpha = 0.37f).compositeOver(wallpaper[i])
                assertEquals("$label applies a single tint", expected.red, tinted[i].red, 0.01f)
            }
            compose.runOnIdle {
                opacity.value = 0
                blur.value = 100
            }
            val blurred = band()
            assertTrue("$label blurs even at zero tint", blurred.maxOf { it.red } - blurred.minOf { it.red } < 0.9f)
            compose.runOnIdle { readable.value = true }
            assertEquals("$label respects the wallpaper readability fallback", opaque, band())
            compose.runOnIdle {
                readable.value = false
                opacity.value = 100
                blur.value = 0
            }
        }

        val summary = compose.onNodeWithTag("chat_system_summary")
        for (layout in LayoutDensity.entries) {
            compose.runOnIdle {
                density.value = layout
                group.value = false
            }
            val card = layout == LayoutDensity.TWO_LINE
            checkSurface(if (card) "chat_presence_single_card" else "chat_presence_single")
            compose.runOnIdle { group.value = true }
            checkSurface(if (card) "chat_presence_group_card" else "chat_presence_group")
            summary.performClick()
            compose.onNodeWithText(lines.last(), useUnmergedTree = true).assertIsDisplayed()
            checkSurface(if (card) "chat_presence_group_card" else "event_container")
            summary.performClick()
        }
    }

    @Test
    @Config(sdk = [35])
    fun inlineAudioWallpaperTintAndBlurApplyOnceAndKeepThePlayGlyphSharp() {
        val opacity = mutableStateOf(100)
        val blur = mutableStateOf(0)
        val withMessage = mutableStateOf(false)
        val effectsEnabled = mutableStateOf(true)
        val readableBacking = mutableStateOf(false)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                BlurSample(
                    LayoutDensity.COMFORTABLE,
                    MessageKind.PRIVMSG,
                    nicknameBackgrounds = false,
                    opacity = opacity.value,
                    blur = blur.value,
                    audio = true,
                    showMessage = withMessage.value,
                    effectsEnabled = effectsEnabled.value,
                    readableBacking = readableBacking.value,
                    viewportHeight = 360,
                )
            }
        }
        val player = compose.onNodeWithTag("audio_player_surface", useUnmergedTree = true)
        val playFace = compose.onNodeWithTag("audio_player_toggle_face", useUnmergedTree = true)

        // Centered away from the rounded shoulders, below the outline and above the title.
        fun backingPixels(): List<Color> {
            val image = player.captureToImage().asAndroidBitmap()
            return (image.width / 3 until image.width * 2 / 3).map { Color(image.getPixel(it, 4)) }
        }

        fun playCenter(): Int {
            val image = playFace.captureToImage().asAndroidBitmap()
            return image.getPixel(image.width / 2, image.height / 2)
        }

        for (embedded in listOf(false, true)) {
            val label = if (embedded) "audio with a text bubble" else "standalone voice message"
            compose.runOnIdle {
                withMessage.value = embedded
                opacity.value = 100
                blur.value = 0
                effectsEnabled.value = true
                readableBacking.value = false
            }
            val bounds = player.fetchSemanticsNode().boundsInRoot
            val opaque = backingPixels()
            assertEquals("$label full opacity hides the checkerboard", 1, opaque.distinct().size)
            compose.runOnIdle { opacity.value = 0 }
            val wallpaper = backingPixels()
            assertEquals("$label zero opacity leaves the raw wallpaper", setOf(Color.Black, Color.White), wallpaper.toSet())

            compose.runOnIdle { opacity.value = 37 }
            val tinted = backingPixels()
            for (i in tinted.indices) {
                val expected = opaque[i].copy(alpha = 0.37f).compositeOver(wallpaper[i])
                for ((actualChannel, expectedChannel) in listOf(tinted[i].red to expected.red, tinted[i].green to expected.green, tinted[i].blue to expected.blue)) {
                    assertEquals("$label applies one tint at $i", expectedChannel, actualChannel, 0.01f)
                }
            }
            val glyph = playCenter()

            compose.runOnIdle { blur.value = 100 }
            val blurred = backingPixels()
            val sharpContrast = tinted.maxOf { it.red } - tinted.minOf { it.red }
            val blurredContrast = blurred.maxOf { it.red } - blurred.minOf { it.red }
            assertTrue("$label blurs the wallpaper pattern", blurredContrast < sharpContrast)
            assertEquals("$label play glyph is not blurred", glyph, playCenter())
            assertEquals("$label effects do not change its bounds", bounds, player.fetchSemanticsNode().boundsInRoot)

            compose.runOnIdle { effectsEnabled.value = false }
            assertEquals("$label master disables blur and nonzero transparency", opaque, backingPixels())
            compose.runOnIdle { opacity.value = 0 }
            assertEquals("$label master still preserves an explicitly clear backing", wallpaper, backingPixels())
            compose.runOnIdle {
                effectsEnabled.value = true
                readableBacking.value = true
            }
            assertEquals("$label respects the wallpaper readability fallback", opaque, backingPixels())
        }
    }

    @Test
    @Config(sdk = [35])
    fun loadedImageAndVideoCornerPresetsCoverEveryDensityAndActionAndRestoreDefault() {
        RoutedInlineMediaFixture().use { fixture ->
            fixture.server.enqueue(solidMediaResponse())
            fixture.server.enqueue(solidMediaResponse())
            val density = mutableStateOf(LayoutDensity.COMFORTABLE)
            val kind = mutableStateOf(MessageKind.PRIVMSG)
            val corners = mutableStateOf(UiCornerStyle.DEFAULT)
            val video = mutableStateOf(false)
            val opacity = mutableStateOf(100)
            val blur = mutableStateOf(0)
            val imageUrl = "http://media.invalid/corner-mask.png"
            val videoUrl = "http://media.invalid/corner-mask.mp4"
            var pixelsPerDp = 1f
            compose.setContent {
                pixelsPerDp = LocalDensity.current.density
                MotdTheme(
                    dynamicColor = false,
                    layoutDensity = density.value,
                    avatarStyle = AvatarStyle.NONE,
                    mediaCornerStyle = corners.value,
                    chatShadowsEnabled = false,
                    messageBackgroundOpacityPercent = opacity.value,
                    messageBackgroundBlur = blur.value,
                ) {
                    CompositionLocalProvider(
                        LocalAutomaticRemoteMedia provides true,
                        LocalNetworkMediaHttp provides fixture.http,
                    ) {
                        Box(Modifier.width(380.dp).background(Color.Cyan)) {
                            val backdrop = rememberMessageWallpaperBackdrop(blur.value)
                            Canvas(Modifier.matchParentSize().recordMessageWallpaper(backdrop, Color.Cyan)) {
                                for (x in 0..12) {
                                    drawRect(if (x % 2 == 0) Color.Black else Color.White, Offset(x * 32f, 0f), Size(32f, size.height))
                                }
                            }
                            CompositionLocalProvider(LocalMessageWallpaperBackdrop provides backdrop) {
                                MessageBubble(
                                    sender = "alice",
                                    text = "Media",
                                    timeMs = 0,
                                    formattedTime = TIME,
                                    isSelf = false,
                                    kind = kind.value,
                                    showSender = true,
                                    networkId = fixture.networkId,
                                    mediaUrls = listOf(if (video.value) videoUrl else imageUrl),
                                )
                            }
                        }
                    }
                }
            }
            for (isVideo in listOf(false, true)) {
                for (layout in LayoutDensity.entries) {
                    for (messageKind in listOf(MessageKind.PRIVMSG, MessageKind.ACTION)) {
                        compose.runOnIdle {
                            video.value = isVideo
                            density.value = layout
                            kind.value = messageKind
                            corners.value = UiCornerStyle.DEFAULT
                            opacity.value = 100
                            blur.value = 0
                        }
                        compose.waitUntil(10_000) {
                            compose.onAllNodesWithTag("inline_media_loaded", useUnmergedTree = true).fetchSemanticsNodes().size == 1
                        }
                        val media = compose.onNodeWithTag(if (isVideo) "inline_video_preview" else "inline_media_loaded", useUnmergedTree = true)
                        val baseline = media.captureToImage().asAndroidBitmap()
                        val bounds = media.fetchSemanticsNode().boundsInRoot
                        for (preset in UiCornerStyle.entries + UiCornerStyle.DEFAULT) {
                            compose.runOnIdle { corners.value = preset }
                            val image = media.captureToImage().asAndroidBitmap()
                            val radius =
                                when (preset) {
                                    UiCornerStyle.DEFAULT -> {
                                        when {
                                            messageKind == MessageKind.ACTION -> 10
                                            layout == LayoutDensity.COMFORTABLE -> 12
                                            layout == LayoutDensity.COMPACT -> 8
                                            else -> 10
                                        }
                                    }

                                    UiCornerStyle.SQUARE -> {
                                        0
                                    }

                                    UiCornerStyle.SOFT -> {
                                        8
                                    }

                                    UiCornerStyle.ROUNDED -> {
                                        24
                                    }
                                }
                            val label = "$layout $messageKind video=$isVideo $preset"
                            assertMediaCornerPixels(image, radius * pixelsPerDp, Color.Magenta, pixelsPerDp, label)
                            assertEquals("$label unchanged bounds", bounds, media.fetchSemanticsNode().boundsInRoot)
                            if (preset == UiCornerStyle.DEFAULT) assertTrue("$label restored loaded pixels", baseline.sameAs(image))
                        }
                        for (percent in listOf(37, 0, 100)) {
                            for (intensity in listOf(0, 75)) {
                                compose.runOnIdle {
                                    opacity.value = percent
                                    blur.value = intensity
                                }
                                val image = media.captureToImage().asAndroidBitmap()
                                for (x in image.width / 4 until image.width * 3 / 4) {
                                    for (y in image.height / 4 until image.height * 3 / 4) {
                                        assertEquals("$layout $messageKind video=$isVideo opacity=$percent blur=$intensity never fades or blurs loaded media", baseline.getPixel(x, y), image.getPixel(x, y))
                                    }
                                }
                            }
                        }
                    }
                }
            }
            assertTrue("media must really load through the controlled network", fixture.server.requestCount >= 2)
            assertTrue(fixture.selectedNetworks.isNotEmpty())
            assertTrue(fixture.selectedNetworks.all { it == fixture.networkId })
        }
    }

    @Test
    fun customComfortableFillKeepsIncomingAndSentInkReadableWithReadabilityOff() {
        val fill = Color.Black
        val selected = ComfortableBubbleColor(ComfortableBubbleColorRole.CUSTOM, fill.toArgb())
        val isSelf = mutableStateOf(false)
        compose.setContent {
            Sample(
                isSelf = isSelf.value,
                failed = isSelf.value,
                sentBubbleColor = selected,
                receivedBubbleColor = selected,
                adjustPaletteReadability = false,
            )
        }

        for (self in listOf(false, true)) {
            compose.runOnIdle { isSelf.value = self }
            val body = compose.onNodeWithText(BODY, useUnmergedTree = true).textLayout().inkAt(BODY)
            val time =
                compose
                    .onNodeWithText(TIME, useUnmergedTree = true)
                    .textLayout()
                    .layoutInput
                    .style
                    .color
            assertTrue("self=$self body=$body", contrastRatio(body, fill) >= MESSAGE_TEXT_CONTRAST)
            assertTrue("self=$self time=$time", contrastRatio(time, fill) >= 4.5)
        }
        compose.onNodeWithContentDescription(RuntimeEnvironment.getApplication().getString(R.string.chat_failed), useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun authoredReadingAndThemeIdentityRemainExactUntilAdjustmentAcrossNativeRenderers() {
        val authored = Color(0xFFDDDDDD)
        val adjust = mutableStateOf(false)
        val density = mutableStateOf(LayoutDensity.COMFORTABLE)
        val kind = mutableStateOf(MessageKind.PRIVMSG)
        val nickColorsEnabled = mutableStateOf(true)
        var fill = Color.Unspecified
        compose.setContent {
            MotdTheme(
                dynamicColor = false,
                useThemeTextColors = true,
                adjustPaletteReadability = adjust.value,
                layoutDensity = density.value,
                nicknameBackgroundsEnabled = false,
                avatarStyle = AvatarStyle.NONE,
            ) {
                val scheme = MaterialTheme.colorScheme.copy(background = Color.White, onBackground = authored, onSurface = authored, onSurfaceVariant = authored)
                val nicks = NickColorScheme(nickColorsEnabled.value, NickColorPalette.THEME, emptyMap(), false, identityPalette = listOf(authored), adjustPaletteReadability = adjust.value)
                fill =
                    when {
                        density.value == LayoutDensity.COMFORTABLE -> messageBubbleRoleColors(scheme, false, false, kind.value, LocalMotdSemanticColors.current).container
                        kind.value == MessageKind.ACTION -> scheme.tertiaryContainer.copy(alpha = 0.22f).compositeOver(scheme.background)
                        else -> scheme.background
                    }
                MaterialTheme(colorScheme = scheme) {
                    CompositionLocalProvider(LocalNickColors provides nicks) {
                        Surface(Modifier.width(380.dp), color = scheme.background) {
                            MessageBubble(
                                sender = "alice",
                                text = "Reading @bob",
                                timeMs = 0,
                                isSelf = false,
                                showSender = true,
                                kind = kind.value,
                                knownNicks = setOf("bob"),
                            )
                        }
                    }
                }
            }
        }
        for (layout in LayoutDensity.entries) {
            for (messageKind in listOf(MessageKind.PRIVMSG, MessageKind.ACTION)) {
                for (colored in listOf(true, false)) {
                    for (adjusted in listOf(false, true)) {
                        compose.runOnIdle {
                            density.value = layout
                            kind.value = messageKind
                            adjust.value = adjusted
                            nickColorsEnabled.value = colored
                        }
                        val label = "$layout $messageKind adjusted=$adjusted nickColors=$colored"
                        val body = compose.onNodeWithText("Reading", substring = true, useUnmergedTree = true).textLayout()
                        val sender = compose.onNodeWithText("alice", substring = true, useUnmergedTree = true).textLayout()
                        for (ink in listOf(body.inkAt("Reading"), body.inkAt("@bob"), sender.inkAt("alice"))) {
                            if (adjusted) {
                                assertTrue("$label ink=$ink fill=$fill", contrastRatio(ink, fill) >= 4.5)
                            } else {
                                assertEquals(label, authored, ink)
                            }
                        }
                    }
                }
            }
        }
    }

    @Test
    fun storedOwnNickAppearsOnceBelowBodyBesideStatusAndTime() {
        compose.setContent { Sample() }

        compose.onAllNodesWithText(NICK, useUnmergedTree = true).assertCountEquals(1)
        val nick = compose.onNodeWithTag("self_sender_label", useUnmergedTree = true)
        nick.assertTextEquals(NICK).assertIsDisplayed()
        val nickBounds = nick.fetchSemanticsNode().boundsInRoot
        val body = compose.onNodeWithText(BODY, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val time = compose.onNodeWithText(TIME, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val status = sent().assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val footer = compose.onNodeWithTag("message_metadata", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

        assertTrue("own nick must not remain a header", nickBounds.top >= body.bottom)
        assertTrue("nick and timestamp must share a footer band", nickBounds.top < time.bottom && time.top < nickBounds.bottom)
        assertTrue("status must share the footer band", status.top < nickBounds.bottom && nickBounds.top < status.bottom)
        assertTrue("nick must precede status and timestamp", nickBounds.right <= status.left && status.right <= time.left)
        assertEquals("timestamp must end the right-aligned footer", footer.right, time.right, 1f)
    }

    @Test
    fun hidingTimestampsKeepsOwnNickButContinuationOmitsIt() {
        val showTime = mutableStateOf(true)
        val showSender = mutableStateOf(true)
        compose.setContent { Sample(showTime = showTime.value, showSender = showSender.value) }

        compose.runOnIdle { showTime.value = false }
        compose.onNodeWithText(TIME, useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("self_sender_label", useUnmergedTree = true).assertTextEquals(NICK).assertIsDisplayed()
        sent().assertIsDisplayed()
        compose.runOnIdle { showSender.value = false }
        compose.onAllNodesWithText(NICK, useUnmergedTree = true).assertCountEquals(0)
        compose.onNodeWithTag("self_sender_label", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithText(BODY, useUnmergedTree = true).assertIsDisplayed()
        sent().assertIsDisplayed()
        compose.runOnIdle { showTime.value = true }
        compose.onNodeWithText(TIME, useUnmergedTree = true).assertIsDisplayed()
        compose.onAllNodesWithText(NICK, useUnmergedTree = true).assertCountEquals(0)
    }

    @Test
    fun longOwnNickEllipsizesWithoutClippingStatusOrTimeInNarrowPane() {
        compose.setContent { Sample(sender = LONG_NICK, width = 240.dp) }

        val nick = compose.onNodeWithTag("self_sender_label", useUnmergedTree = true).assertIsDisplayed()
        val time = compose.onNodeWithText(TIME, useUnmergedTree = true).assertIsDisplayed()
        val status = sent().assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val footer = compose.onNodeWithTag("message_metadata", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val pane = compose.onNodeWithTag("sample", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val nickBounds = nick.fetchSemanticsNode().boundsInRoot
        val timeBounds = time.fetchSemanticsNode().boundsInRoot
        val nickLayout = nick.textLayout()
        val timeLayout = time.textLayout()

        compose.onAllNodesWithText(LONG_NICK, useUnmergedTree = true).assertCountEquals(1)
        assertEquals(1, nickLayout.lineCount)
        assertTrue("long nick must visibly ellipsize", nickLayout.isLineEllipsized(0))
        assertEquals(1, timeLayout.lineCount)
        assertFalse("timestamp must not ellipsize", timeLayout.isLineEllipsized(0))
        assertEquals("timestamp must retain every character", TIME.length, timeLayout.getLineEnd(0, visibleEnd = true))
        // Paragraph width retains the measure constraint; visible glyph bounds detect actual clipping.
        TIME.indices.forEach { offset ->
            val glyph = timeLayout.getBoundingBox(offset)
            assertTrue(
                "timestamp character $offset must be wholly visible: $glyph in $timeBounds",
                glyph.left >= 0 && glyph.top >= 0 && glyph.right <= timeBounds.width && glyph.bottom <= timeBounds.height,
            )
        }
        assertEquals("timestamp must not be clipped by an ancestor", timeLayout.size.width.toFloat(), timeBounds.width, 1f)
        assertTrue("metadata must stay within the narrow pane", footer.left >= pane.left && footer.right <= pane.right)
        assertTrue("nick must leave room for delivery status", nickBounds.right <= status.left)
        assertTrue("status must leave room for timestamp", status.right <= timeBounds.left)
        assertTrue("timestamp must remain inside footer", timeBounds.right <= footer.right)
        assertTrue("status must remain inside footer", status.top >= footer.top && status.bottom <= footer.bottom)
    }

    @Test
    fun incomingSenderRemainsAboveBody() {
        compose.setContent { Sample(isSelf = false) }

        compose.onAllNodesWithText(NICK, useUnmergedTree = true).assertCountEquals(1)
        val nick = compose.onNodeWithText(NICK, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val body = compose.onNodeWithText(BODY, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue("incoming sender must remain a header", nick.bottom <= body.top)
        compose.onNodeWithTag("self_sender_label", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun compactKeepsOwnNickInline() {
        compose.setContent { Sample(density = LayoutDensity.COMPACT) }

        compose.onNodeWithText("<$NICK> $BODY", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("self_sender_label", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun denseMessagesAndActionsAlignTimeWithTheFirstLineInEitherDirection() {
        val direction = mutableStateOf(LayoutDirection.Ltr)
        val density = mutableStateOf(LayoutDensity.COMPACT)
        val kind = mutableStateOf(MessageKind.PRIVMSG)
        val body = "$BODY $BODY $BODY"
        compose.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(LocalDensity.current.density, 2f),
                LocalLayoutDirection provides direction.value,
            ) {
                Sample(width = 280.dp, density = density.value, kind = kind.value, body = body)
            }
        }

        for (layoutDirection in LayoutDirection.entries) {
            for ((mode, messageKind) in listOf(
                LayoutDensity.COMPACT to MessageKind.PRIVMSG,
                LayoutDensity.COMPACT to MessageKind.ACTION,
                LayoutDensity.TWO_LINE to MessageKind.ACTION,
            )) {
                compose.runOnIdle {
                    direction.value = layoutDirection
                    density.value = mode
                    kind.value = messageKind
                }
                val message = compose.onNodeWithText(body, substring = true, useUnmergedTree = true).assertIsDisplayed()
                val clock = compose.onNodeWithText(TIME, useUnmergedTree = true).assertIsDisplayed()
                val messageLayout = message.textLayout()
                val clockLayout = clock.textLayout()
                val messageBounds = message.fetchSemanticsNode().boundsInRoot
                val clockBounds = clock.fetchSemanticsNode().boundsInRoot
                assertTrue(messageLayout.lineCount > 1)
                assertEquals(TIME.length, clockLayout.getLineEnd(0, visibleEnd = true))
                assertEquals(messageBounds.top + messageLayout.firstBaseline, clockBounds.top + clockLayout.firstBaseline, 1f)
                if (layoutDirection == LayoutDirection.Ltr) {
                    assertTrue(messageBounds.right < clockBounds.left)
                } else {
                    assertTrue(clockBounds.right < messageBounds.left)
                }
            }
        }
    }

    @Test
    fun comfortableAvatarDoesNotNarrowTheBubbleReadingColumn() {
        val self = mutableStateOf(false)
        val body = BODY.repeat(8)
        compose.setContent { Sample(width = 320.dp, isSelf = self.value, avatarStyle = AvatarStyle.MONOGRAM, body = body) }

        val message = compose.onNodeWithText(body, useUnmergedTree = true)
        val received = message.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val avatar =
            compose
                .onNodeWithTag("chat_sender_avatar", useUnmergedTree = true)
                .assertIsDisplayed()
                .fetchSemanticsNode()
                .boundsInRoot
        val pane = compose.onNodeWithTag("sample").fetchSemanticsNode().boundsInRoot
        assertTrue(avatar.right < received.left)
        assertTrue(received.right < pane.right)
        compose.runOnIdle { self.value = true }
        val outgoing = message.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertEquals(received.width, outgoing.width, 1f)
    }

    @Test
    fun twoLineKeepsOwnNickAboveBody() {
        compose.setContent {
            Column {
                Sample(density = LayoutDensity.TWO_LINE)
                Sample(density = LayoutDensity.TWO_LINE, sender = LONG_NICK)
            }
        }

        val nick = compose.onNodeWithText(NICK, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val body = compose.onAllNodesWithText(BODY, useUnmergedTree = true)[0].fetchSemanticsNode().boundsInRoot
        val clocks = compose.onAllNodesWithText(TIME, useUnmergedTree = true)
        clocks.assertCountEquals(2)
        val shortNickClock = clocks[0].fetchSemanticsNode().boundsInRoot
        val longNickClock = clocks[1].fetchSemanticsNode().boundsInRoot
        assertTrue("two-line sender must remain in its header", nick.bottom <= body.top)
        assertEquals("clock position must not depend on nick length", shortNickClock.right, longNickClock.right, 1f)
        compose.onNodeWithTag("self_sender_label", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    @Config(sdk = [35])
    fun twoLinePaintsInsetSenderRunsWithFlushJoinsAndIndependentHitTargets() {
        val wallpaper = Color.Magenta
        val backing = Color(0xFF202020)
        val primary = Color.Cyan
        val rows = listOf("Starter", "Middle", "End", "Singleton", "Mention")
        val held = mutableListOf<String>()
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f), LocalLayoutDirection provides LayoutDirection.Ltr) {
                MotdTheme(
                    dynamicColor = false,
                    layoutDensity = LayoutDensity.TWO_LINE,
                    avatarStyle = AvatarStyle.NONE,
                    nicknameBackgroundsEnabled = false,
                    messageBackgroundOpacityPercent = 100,
                    twoLineMessageBorders = false,
                ) {
                    MaterialTheme(colorScheme = MaterialTheme.colorScheme.copy(background = backing, primary = primary)) {
                        Column(Modifier.width(240.dp).background(wallpaper).testTag("two_line_run")) {
                            rows.forEachIndexed { index, body ->
                                MessageBubble(
                                    sender = if (index < 3) "alice" else "bob",
                                    text = body,
                                    timeMs = 0,
                                    formattedTime = TIME,
                                    isSelf = false,
                                    kind = MessageKind.PRIVMSG,
                                    showSender = index !in 1..2,
                                    joinTwoLineAbove = index in 1..2,
                                    joinTwoLineBelow = index in 0..1,
                                    hasMention = body == "Mention",
                                    modifier = Modifier.testTag("two_line_$body"),
                                    onLongPress = { held += body },
                                )
                            }
                        }
                    }
                }
            }
        }

        val run = compose.onNodeWithTag("two_line_run")
        val bounds = run.fetchSemanticsNode().boundsInRoot
        val pixels = run.captureToImage().toPixelMap()
        var previousBottom = 0
        rows.dropLast(1).forEachIndexed { index, body ->
            val row = compose.onNodeWithTag("two_line_$body", useUnmergedTree = true)
            val rowBounds = row.fetchSemanticsNode().boundsInRoot
            val top = (rowBounds.top - bounds.top).toInt()
            val bottom = (rowBounds.bottom - bounds.top).toInt()
            val middle = (top + bottom) / 2
            assertEquals("$body starts immediately after the previous row", previousBottom, top)
            previousBottom = bottom
            assertEquals("$body retains the full row width", bounds.width, rowBounds.width, 0f)

            for (inset in 0..3) {
                for (y in top until bottom) {
                    assertEquals("$body left gutter at $inset,$y", wallpaper, pixels[inset, y])
                    assertEquals("$body right gutter at $inset,$y", wallpaper, pixels[pixels.width - 1 - inset, y])
                }
            }
            for (x in listOf(4, pixels.width - 5)) {
                assertEquals("$body backing begins exactly 4dp from the edge", backing, pixels[x, middle])
            }
            for (x in listOf(6, pixels.width - 7)) {
                assertEquals("$body top corner at x=$x", if (index in 1..2) backing else wallpaper, pixels[x, top])
                assertEquals("$body bottom corner at x=$x", if (index in 0..1) backing else wallpaper, pixels[x, bottom - 1])
            }
            for (y in listOf(top, bottom - 1)) {
                assertEquals("$body backing reaches the row edge at center", backing, pixels[pixels.width / 2, y])
            }
            val bodyBounds = compose.onNodeWithText(body, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            assertEquals("$body keeps its original text inset", 12f, bodyBounds.left - rowBounds.left, 0f)
            row.performTouchInput { longClick(Offset(if (index % 2 == 0) 1f else center.x * 2 - 1f, center.y)) }
            compose.runOnIdle { assertEquals("$body owns its gutter long-press", rows.take(index + 1), held) }
        }
        val nick = compose.onNodeWithText("alice", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val starterBody = compose.onNodeWithText("Starter", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertEquals("nick and body retain their shared left edge", nick.left, starterBody.left, 0f)
        assertTrue("the nick stays above the starter body", nick.bottom <= starterBody.top)
        val mentionY = (previousBottom + pixels.height) / 2
        assertEquals("the mention has a primary start rail", primary, pixels[5, mentionY])
        assertEquals("the opposite side is ordinary backing", backing, pixels[pixels.width - 5, mentionY])
        assertEquals("the top is ordinary backing", backing, pixels[pixels.width / 2, previousBottom])
        assertEquals("the bottom is ordinary backing", backing, pixels[pixels.width / 2, pixels.height - 1])
        assertEquals("the mention follows the rounded backing corner", wallpaper, pixels[6, previousBottom])
        for (inset in 0..3) {
            assertEquals("the rail leaves the left gutter clear", wallpaper, pixels[inset, mentionY])
            assertEquals("the rail leaves the right gutter clear", wallpaper, pixels[pixels.width - 1 - inset, mentionY])
        }
    }

    @Test
    @Config(sdk = [35])
    fun twoLineBordersOutlineGroupsWithoutInternalSeams() {
        val backing = Color(0xFF202020)
        val tertiary = Color.Cyan
        val wallpaper = Color.Black
        val borders = mutableStateOf(true)
        val rows = listOf("First", "Second", "Highlighted notice", "Mention again", "Fourth", "Action", "Highlighted action")
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(2f), LocalLayoutDirection provides LayoutDirection.Ltr) {
                MotdTheme(
                    dynamicColor = false,
                    layoutDensity = LayoutDensity.TWO_LINE,
                    avatarStyle = AvatarStyle.INITIALS,
                    avatarShape = AvatarShape.SQUARE,
                    nicknameBackgroundsEnabled = false,
                    twoLineMessageBorders = borders.value,
                ) {
                    MaterialTheme(
                        colorScheme =
                            MaterialTheme.colorScheme.copy(
                                background = backing,
                                onSurface = Color.White,
                                primary = backing,
                                tertiary = tertiary,
                                tertiaryContainer = backing,
                            ),
                    ) {
                        Column(Modifier.width(150.dp).background(backing).testTag("outlined_turn")) {
                            rows.forEachIndexed { index, body ->
                                MessageBubble(
                                    sender = "alice",
                                    text = body,
                                    timeMs = 0,
                                    formattedTime = TIME,
                                    isSelf = false,
                                    kind =
                                        when (index) {
                                            2 -> MessageKind.NOTICE
                                            in 5..6 -> MessageKind.ACTION
                                            else -> MessageKind.PRIVMSG
                                        },
                                    showSender = index == 0,
                                    joinTwoLineAbove = index in 1..4,
                                    joinTwoLineBelow = index in 0..3,
                                    joinTwoLineMentionAbove = index == 3,
                                    joinTwoLineMentionBelow = index == 2,
                                    hasMention = index in 2..3 || index == 6,
                                    modifier = Modifier.testTag("outline_$index").then(if (index >= 5) Modifier.background(wallpaper) else Modifier),
                                )
                            }
                        }
                    }
                }
            }
        }

        val turn = compose.onNodeWithTag("outlined_turn")
        val turnTop = turn.fetchSemanticsNode().boundsInRoot.top
        val rowBounds = rows.indices.map { compose.onNodeWithTag("outline_$it", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot }

        fun top(row: Int) = (rowBounds[row].top - turnTop).toInt()

        fun bottom(row: Int) = (rowBounds[row].bottom - turnTop).toInt()

        fun middle(row: Int) = (top(row) + bottom(row)) / 2
        val on = turn.captureToImage().toPixelMap()
        compose.runOnIdle { borders.value = false }
        val off = turn.captureToImage().toPixelMap()
        val center = on.width / 2
        val faint = on[8, middle(0)]
        assertTrue("ordinary outlines are visible but faint", contrastRatio(faint, backing) in 1.15..1.35)

        assertEquals(bottom(0), top(1))
        val bodies = compose.onAllNodesWithTag("message_two_line_body", useUnmergedTree = true)
        assertEquals("joined bottom keeps the original 2dp inset", 4f, rowBounds[0].bottom - bodies[0].fetchSemanticsNode().boundsInRoot.bottom, 0f)
        assertEquals("joined top keeps the original 2dp inset", 4f, bodies[1].fetchSemanticsNode().boundsInRoot.top - rowBounds[1].top, 0f)
        assertEquals("exposed bottom has 6dp of inner clearance", 12f, rowBounds[4].bottom - bodies[4].fetchSemanticsNode().boundsInRoot.bottom, 0f)
        val avatarCenterX = 44
        for (pixels in listOf(on, off)) {
            assertEquals("backing is clear just above the avatar's 6dp inset", backing, pixels[avatarCenterX, top(0) + 11])
            assertTrue("avatar begins at its 6dp inset with or without borders", pixels[avatarCenterX, top(0) + 12] != backing)
        }
        for (y in top(1) - 2..top(1) + 1) {
            assertEquals("no horizontal seam inside an ordinary turn", backing, on[center, y])
            assertEquals("the ordinary side border is continuous at the join", faint, on[8, y])
        }
        for (y in listOf(top(0), bottom(4) - 1)) {
            assertEquals("the ordinary turn keeps its outer caps", faint, on[center, y])
            assertEquals("disabling borders removes the ordinary caps", backing, off[center, y])
        }
        for (row in listOf(0, 1, 4, 5)) {
            val y = middle(row)
            val edge = on.width - 9
            val base = off[edge - 2, y]
            assertTrue("ordinary row $row has a faint outline", contrastRatio(on[edge, y], base) in 1.15..1.35)
            assertEquals("the ordinary border is 1dp wide", on[edge, y], on[edge - 1, y])
            assertEquals(base, on[edge - 2, y])
            assertEquals(base, off[edge, y])
        }
        val actionFill = off[14, middle(5)]
        for (x in 8..13) assertEquals("ordinary /me has no leading rail", actionFill, off[x, middle(5)])
        val highlight = off[8, middle(2)]
        assertTrue("the mention rail contrasts with its own backing", contrastRatio(highlight, backing) >= 2.95)
        for (row in listOf(2, 3)) {
            val y = middle(row)
            for (x in 8..13) {
                assertEquals("mentioned row $row confines its accent to the 3dp rail", highlight, on[x, y])
                assertEquals("the mention rail survives the toggle", highlight, off[x, y])
            }
            val base = off[off.width - 12, y]
            assertTrue("fixture backing may differ by one premultiplied channel", base == backing || base == Color(0xFF1F1F1F))
            assertEquals("the rail does not extend into the interior", base, on[14, y])
            assertTrue("the opposite edge retains the ordinary border", contrastRatio(on[on.width - 9, y], base) in 1.15..1.35)
            assertEquals("the opposite edge has no attention accent", base, off[off.width - 9, y])
        }
        val seam = top(3)
        assertEquals(bottom(2), seam)
        for (pixels in listOf(on, off)) {
            for (y in listOf(top(2) - 1, top(2), seam - 1, seam, bottom(3) - 1, bottom(3))) {
                assertEquals("no horizontal seam inside the sender turn", backing, pixels[center, y])
            }
            for (x in 8..13) {
                for (y in seam - 2..seam + 1) {
                    assertEquals("adjacent mention rails join flush at full width", highlight, pixels[x, y])
                }
                val ordinaryEdge = pixels[x, middle(1)]
                assertEquals("the preceding sibling has no rail", ordinaryEdge, pixels[x, top(2) - 1])
                assertEquals("the following sibling has no rail", ordinaryEdge, pixels[x, bottom(3)])
                for (gap in 0..3) {
                    assertEquals("the rail leaves a 2dp gap above the mentioned run", ordinaryEdge, pixels[x, top(2) + gap])
                    assertEquals("the rail leaves a 2dp gap below the mentioned run", ordinaryEdge, pixels[x, bottom(3) - 1 - gap])
                }
            }
            for (tip in listOf(top(2) + 4, bottom(3) - 5)) {
                assertTrue("exposed caps paint at the center", pixels[10, tip] != pixels[10, middle(1)])
                assertTrue("exposed caps round off both corners", pixels[8, tip] != highlight && pixels[13, tip] != highlight)
            }
        }
        val actionRail = off[8, middle(6)]
        assertTrue("mentioned /me has a visible leading rail", contrastRatio(actionRail, actionFill) >= 2.95)
        val actionKeyline = off[12, middle(6)]
        assertTrue("the translucent ACTION rail keeps its contrast keyline", contrastRatio(actionRail, actionKeyline) >= 2.95)
        for (x in 8..13) {
            val expected = if (x < 12) actionRail else actionKeyline
            assertEquals("the single 3dp rail includes its inner keyline", expected, off[x, middle(6)])
            assertEquals("the optional border leaves the rail visible", expected, on[x, middle(6)])
        }
        assertEquals("the rail stops at 3dp", actionFill, off[14, middle(6)])
        assertEquals("no second outline at the inner edge of the rail", actionFill, on[14, middle(6)])
        assertEquals("the opposite side has only the ordinary optional outline", actionFill, off[off.width - 9, middle(6)])
        assertEquals("the mentioned and ordinary /me have the same optional outline", on[on.width - 9, middle(5)], on[on.width - 9, middle(6)])
        for (row in 5..6) {
            for (cap in listOf(top(row), bottom(row) - 1)) {
                assertEquals("ACTION backing leaves its rounded start corner clear", wallpaper, off[8, cap])
                assertEquals("ACTION border respects the rounded end corner", wallpaper, on[on.width - 9, cap])
                assertEquals("ACTION has no attention cap", actionFill, off[center, cap])
                assertEquals("ACTION keeps its ordinary border cap", on[center, top(5)], on[center, cap])
                assertTrue("ACTION border is visible on the cap", off[center, cap] != on[center, cap])
            }
            val y = middle(row)
            for (x in 0..7) {
                assertEquals("ACTION backing has a 4dp inset", wallpaper, off[x, y])
                assertEquals("ACTION backing has a 4dp inset on both sides", wallpaper, off[off.width - 1 - x, y])
            }
        }
        for (pixels in listOf(on, off)) {
            for (x in 8..23) {
                for (depth in 0..23) {
                    assertEquals("the top ACTION corner is unchanged at $x,$depth", pixels[x, top(5) + depth], pixels[x, top(6) + depth])
                    assertEquals("the bottom ACTION corner is unchanged at $x,$depth", pixels[x, bottom(5) - 1 - depth], pixels[x, bottom(6) - 1 - depth])
                }
            }
            for ((ordinaryTip, mentionedTip) in listOf(top(5) + 24 to top(6) + 24, bottom(5) - 25 to bottom(6) - 25)) {
                assertTrue("the ACTION rail reaches the tangent", pixels[10, mentionedTip] != pixels[10, ordinaryTip])
                assertTrue("the ACTION core and keyline round off together", pixels[8, mentionedTip] != actionRail && pixels[13, mentionedTip] != actionKeyline)
            }
        }
        compose.onNodeWithText("Highlighted notice", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("alice Highlighted action", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    @Config(sdk = [35])
    fun twoLineMentionRailSurvivesMatchingWallpaperAtZeroOpacity() {
        val primary = Color(0xFF5040A0)
        val wallpaper = mutableStateOf(primary)
        val direction = mutableStateOf(LayoutDirection.Ltr)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f), LocalLayoutDirection provides direction.value) {
                MotdTheme(
                    themePreset = ColorThemePreset.AYU_LIGHT,
                    dynamicColor = false,
                    layoutDensity = LayoutDensity.TWO_LINE,
                    nicknameBackgroundsEnabled = false,
                    messageBackgroundOpacityPercent = 0,
                    twoLineMessageBorders = false,
                ) {
                    MaterialTheme(colorScheme = MaterialTheme.colorScheme.copy(background = Color.White, primary = primary, tertiary = primary)) {
                        Column(Modifier.width(200.dp).background(wallpaper.value).testTag("rail_wallpaper")) {
                            repeat(2) { row ->
                                MessageBubble(
                                    sender = "alice",
                                    text = "Mention",
                                    timeMs = 0,
                                    isSelf = false,
                                    kind = MessageKind.PRIVMSG,
                                    showSender = false,
                                    hasMention = true,
                                    joinTwoLineAbove = row == 1,
                                    joinTwoLineBelow = row == 0,
                                    joinTwoLineMentionAbove = row == 1,
                                    joinTwoLineMentionBelow = row == 0,
                                    modifier = Modifier.testTag("rail_row_$row"),
                                )
                            }
                            MessageBubble("alice", "waves", 0, false, MessageKind.ACTION, true)
                        }
                    }
                }
            }
        }

        val sample = compose.onNodeWithTag("rail_wallpaper")
        val secondRow = compose.onNodeWithTag("rail_row_1", useUnmergedTree = true)
        for (rtl in listOf(false, true)) {
            compose.runOnIdle {
                direction.value = if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr
                wallpaper.value = primary
            }
            val matched = sample.captureToImage().toPixelMap()
            val seam = (secondRow.fetchSemanticsNode().boundsInRoot.top - sample.fetchSemanticsNode().boundsInRoot.top).toInt()

            fun start(distance: Int) = if (rtl) matched.width - 1 - distance else distance

            val edge = matched[start(6), seam]
            assertTrue("the keyline stays visible on wallpaper matching the primary rail", contrastRatio(edge, primary) >= 2.95)
            val marker = compose.onNodeWithTag("chat_action_marker", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            val origin = sample.fetchSemanticsNode().boundsInRoot.topLeft
            val center = marker.center - origin
            assertEquals("the matching wallpaper and star core have the same color", primary, matched[center.x.toInt(), center.y.toInt()])
            assertTrue(
                "rtl=$rtl the star keyline is visible on wallpaper matching its core",
                ((marker.left - origin.x).toInt() until (marker.right - origin.x).toInt()).any { x ->
                    ((marker.top - origin.y).toInt() until (marker.bottom - origin.y).toInt()).any { y ->
                        contrastRatio(matched[x, y], primary) >= 2.5
                    }
                },
            )
            compose.runOnIdle { wallpaper.value = Color.Magenta }
            val different = sample.captureToImage().toPixelMap()
            for (y in seam - 2..seam + 1) {
                for (pixels in listOf(matched, different)) {
                    for (x in 4..5) assertEquals("the original primary core continues across the seam", primary, pixels[start(x), y])
                    assertEquals("the mirrored inner keyline continues across the seam", edge, pixels[start(6), y])
                }
                for (x in listOf(3, 7, matched.width / 2, matched.width - 6)) {
                    assertEquals("no extra paint outside the rail", primary, matched[start(x), y])
                    assertEquals("the rail leaves the rest of the wallpaper untinted", Color.Magenta, different[start(x), y])
                }
            }
        }
    }

    @Test
    @Config(sdk = [35])
    fun twoLineMentionRailRoundsAtBackingCornerTangentsAndJoinsFlush() {
        val backing = Color(0xFFF3F3F3)
        val primary = Color(0xFF5040A0)
        val direction = mutableStateOf(LayoutDirection.Ltr)
        val mentioned = mutableStateOf(false)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(2f), LocalLayoutDirection provides direction.value) {
                MotdTheme(
                    themePreset = ColorThemePreset.AYU_LIGHT,
                    dynamicColor = false,
                    layoutDensity = LayoutDensity.TWO_LINE,
                    avatarStyle = AvatarStyle.NONE,
                    nicknameBackgroundsEnabled = false,
                    messageBackgroundOpacityPercent = 100,
                    twoLineMessageBorders = false,
                    timestampConfig = TimestampConfig(show = false),
                ) {
                    MaterialTheme(colorScheme = MaterialTheme.colorScheme.copy(background = backing, primary = primary)) {
                        Column(Modifier.width(200.dp).background(Color.Magenta).testTag("straight_rail")) {
                            listOf("First message", "Last message").forEachIndexed { index, text ->
                                MessageBubble(
                                    sender = "alice",
                                    text = text,
                                    timeMs = 0,
                                    isSelf = false,
                                    kind = MessageKind.PRIVMSG,
                                    showSender = index == 0,
                                    joinTwoLineAbove = index == 1,
                                    joinTwoLineBelow = index == 0,
                                    hasMention = mentioned.value,
                                    joinTwoLineMentionAbove = mentioned.value && index == 1,
                                    joinTwoLineMentionBelow = mentioned.value && index == 0,
                                    modifier = Modifier.testTag("straight_rail_$index"),
                                )
                            }
                        }
                    }
                }
            }
        }

        val sample = compose.onNodeWithTag("straight_rail")
        val lastRow = compose.onNodeWithTag("straight_rail_1", useUnmergedTree = true)
        val body = compose.onNodeWithText("Last message", useUnmergedTree = true)
        for (rtl in listOf(false, true)) {
            compose.runOnIdle {
                direction.value = if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr
                mentioned.value = false
            }
            val ordinary = sample.captureToImage().toPixelMap()
            val ink = body.captureToImage().asAndroidBitmap()
            compose.runOnIdle { mentioned.value = true }
            val accent = sample.captureToImage().toPixelMap()
            val seam = (lastRow.fetchSemanticsNode().boundsInRoot.top - sample.fetchSemanticsNode().boundsInRoot.top).toInt()
            assertTrue("rtl=$rtl mention preserves painted body ink", ink.sameAs(body.captureToImage().asAndroidBitmap()))

            val cornerDepth = 24 // 12dp at 2x; the backing reaches its straight side here.
            val railEnd = accent.height - cornerDepth
            val straightSide = (cornerDepth + 3) until (railEnd - 3)
            assertTrue("rtl=$rtl the row join is inside the straight rail", seam - 2 in straightSide && seam + 1 in straightSide)

            fun start(x: Int) = if (rtl) accent.width - 1 - x else x

            for (tip in listOf(cornerDepth, railEnd - 1)) {
                assertTrue("rtl=$rtl the cap reaches the tangent", accent[start(10), tip] != ordinary[start(10), tip])
                assertTrue("rtl=$rtl the cap corners are not square", accent[start(8), tip] != primary && accent[start(13), tip] != primary)
            }
            for (y in 0 until accent.height) {
                for (x in 0 until accent.width) {
                    val fromStart = if (rtl) accent.width - 1 - x else x
                    if (fromStart in 8..13 && (y in cornerDepth until cornerDepth + 3 || y in railEnd - 3 until railEnd)) continue
                    val expected = if (y in straightSide && fromStart in 8..13) primary else ordinary[x, y]
                    val actual = accent[x, y]
                    if (expected != actual) {
                        assertEquals("rtl=$rtl straight 3dp rail or unchanged backing at $x,$y", expected, actual)
                    }
                }
            }
        }
    }

    @Test
    @Config(sdk = [35])
    fun twoLineMentionSweepMirrorsAndStaysInsideItsBackingWithExactStaticEndpoints() {
        val direction = mutableStateOf(LayoutDirection.Ltr)
        val dark = mutableStateOf(false)
        val kind = mutableStateOf(MessageKind.PRIVMSG)
        val withSweep = mutableStateOf(false)
        val progress = mutableStateOf(0f)
        val sampleProgress: () -> Float = { progress.value }
        val wallpaper = Color.Magenta
        compose.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalLayoutDirection provides direction.value,
                LocalTwoLineMentionShimmer provides if (withSweep.value) sampleProgress else null,
            ) {
                MotdTheme(
                    themePreset = if (dark.value) ColorThemePreset.AYU_DARK else ColorThemePreset.AYU_LIGHT,
                    dynamicColor = false,
                    layoutDensity = LayoutDensity.TWO_LINE,
                    avatarStyle = AvatarStyle.NONE,
                    nicknameBackgroundsEnabled = false,
                    twoLineMessageBorders = false,
                    timestampConfig = TimestampConfig(show = false),
                ) {
                    val backing = if (dark.value) Color(0xFF202020) else Color(0xFFF3F3F3)
                    // The dark custom palette's raw primary is invisible on its own backing.
                    val primary = if (dark.value) backing else Color(0xFF5040A0)
                    MaterialTheme(colorScheme = MaterialTheme.colorScheme.copy(background = backing, primary = primary, tertiaryContainer = backing)) {
                        Column(Modifier.width(240.dp).background(wallpaper).testTag("sweep_sample")) {
                            for (mentioned in listOf(false, true, false)) {
                                MessageBubble(
                                    sender = "a",
                                    text = if (mentioned) "MESSAGE" else "Ordinary",
                                    timeMs = 0,
                                    isSelf = false,
                                    kind = kind.value,
                                    showSender = true,
                                    hasMention = mentioned,
                                    modifier = if (mentioned) Modifier.testTag("swept_row") else Modifier,
                                )
                            }
                        }
                    }
                }
            }
        }

        val sample = compose.onNodeWithTag("sweep_sample")
        val row = compose.onNodeWithTag("swept_row", useUnmergedTree = true)
        val body = compose.onNodeWithText("MESSAGE", substring = true, useUnmergedTree = true)
        for (rtl in listOf(false, true)) {
            for (darkTheme in listOf(false, true)) {
                for (messageKind in listOf(MessageKind.PRIVMSG, MessageKind.ACTION)) {
                    val label = "$messageKind rtl=$rtl dark=$darkTheme"
                    compose.runOnIdle {
                        direction.value = if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr
                        dark.value = darkTheme
                        kind.value = messageKind
                        withSweep.value = false
                    }
                    val static = sample.captureToImage().asAndroidBitmap()
                    val bounds = sample.fetchSemanticsNode().boundsInRoot
                    val rowBounds = row.fetchSemanticsNode().boundsInRoot
                    val top = (rowBounds.top - bounds.top).toInt()
                    val bottom = (rowBounds.bottom - bounds.top).toInt()
                    val middle = (top + bottom) / 2
                    val start = if (rtl) static.width - 1 - static.width / 6 else static.width / 6
                    val end = static.width - 1 - start
                    val startEdge = if (rtl) static.width - 6 else 5
                    val rail = static.getPixel(startEdge, middle)
                    assertTrue("$label static rail follows layout start", rail != static.getPixel(static.width - 1 - startEdge, middle))
                    val ink = body.textLayout().inkAt("MESSAGE")

                    fun frame(fraction: Float): Bitmap {
                        compose.runOnIdle {
                            withSweep.value = true
                            progress.value = fraction
                        }
                        return sample.captureToImage().asAndroidBitmap()
                    }

                    assertTrue("$label start endpoint adds no pixels", static.sameAs(frame(0f)))
                    for ((fraction, leading, trailing) in listOf(Triple(0.30f, start, end), Triple(0.70f, end, start))) {
                        val painted = frame(fraction)
                        val y = bottom - 1
                        val peak = Color(painted.getPixel(leading, y))
                        val shoulderX = (2 * leading + trailing) / 3
                        val peakChange = kotlin.math.abs(peak.luminance() - Color(static.getPixel(leading, y)).luminance())
                        val shoulderChange = kotlin.math.abs(Color(painted.getPixel(shoulderX, y)).luminance() - Color(static.getPixel(shoulderX, y)).luminance())
                        assertTrue("$label sweep travels start to end with a soft shoulder", peakChange > shoulderChange && shoulderChange > 0f)
                        assertEquals("$label sweep doesn't hit the far side early", static.getPixel(trailing, y), painted.getPixel(trailing, y))
                        assertTrue("$label moving background stays readable", contrastRatio(ink, peak) >= MESSAGE_TEXT_CONTRAST)
                        assertEquals("$label sweep preserves ink", ink, body.textLayout().inkAt("MESSAGE"))
                        assertEquals("$label sweep preserves rail pixels", rail, painted.getPixel(startEdge, middle))
                        assertEquals("$label sweep doesn't move the row", rowBounds, row.fetchSemanticsNode().boundsInRoot)
                        for (x in 0 until static.width) {
                            for (py in 0 until static.height) {
                                if (py !in top until bottom || x < 4 || x >= static.width - 4) {
                                    if (static.getPixel(x, py) != painted.getPixel(x, py)) {
                                        throw AssertionError("$label sweep escaped its backing at $x,$py")
                                    }
                                }
                            }
                        }
                        for (x in listOf(4, static.width - 5)) {
                            assertEquals("$label rounded corner at x=$x starts clear", wallpaper.toArgb(), static.getPixel(x, top))
                            assertEquals("$label rounded corner at x=$x stays clear", static.getPixel(x, top), painted.getPixel(x, top))
                        }
                    }
                    assertTrue("$label end endpoint returns to the static rail", static.sameAs(frame(1f)))
                }
            }
        }
    }

    @Test
    fun twoLineLongSenderLeavesMetadataVisibleAtLargeFontScales() {
        val fontScale = mutableStateOf(1.5f)
        val self = mutableStateOf(false)
        val friend = mutableStateOf(false)
        val showTime = mutableStateOf(true)
        val showSender = mutableStateOf(true)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale.value)) {
                Sample(
                    sender = LONG_NICK,
                    width = 320.dp,
                    density = LayoutDensity.TWO_LINE,
                    avatarStyle = AvatarStyle.MONOGRAM,
                    isSelf = self.value,
                    senderIsFriend = friend.value,
                    showTime = showTime.value,
                    showSender = showSender.value,
                )
            }
        }

        for (scale in listOf(1.5f, 2f)) {
            for (own in listOf(false, true)) {
                for (isFriend in listOf(false, true)) {
                    compose.runOnIdle {
                        fontScale.value = scale
                        self.value = own
                        friend.value = isFriend
                        showTime.value = true
                        showSender.value = true
                    }
                    val nick = compose.onNodeWithText(LONG_NICK, useUnmergedTree = true).assertIsDisplayed()
                    val time = compose.onNodeWithText(TIME, useUnmergedTree = true).assertIsDisplayed()
                    val nickBounds = nick.fetchSemanticsNode().boundsInRoot
                    val timeBounds = time.fetchSemanticsNode().boundsInRoot
                    val pane = compose.onNodeWithTag("sample").fetchSemanticsNode().boundsInRoot
                    val body = compose.onNodeWithText(BODY, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
                    val nickLayout = nick.textLayout()
                    val timeLayout = time.textLayout()
                    assertEquals(1, nickLayout.lineCount)
                    assertTrue("long sender must ellipsize at fontScale=$scale", nickLayout.isLineEllipsized(0))
                    assertTrue("sender must remain above the body", nickBounds.bottom <= body.top)
                    assertEquals(1, timeLayout.lineCount)
                    assertFalse("timestamp must not ellipsize", timeLayout.isLineEllipsized(0))
                    assertEquals(TIME.length, timeLayout.getLineEnd(0, visibleEnd = true))
                    TIME.indices.forEach { offset ->
                        val glyph = timeLayout.getBoundingBox(offset)
                        assertTrue(
                            "timestamp character $offset must be wholly visible at fontScale=$scale: $glyph in $timeBounds",
                            glyph.left >= 0 && glyph.top >= 0 && glyph.right <= timeBounds.width && glyph.bottom <= timeBounds.height,
                        )
                    }
                    assertEquals(timeLayout.size.width.toFloat(), timeBounds.width, 1f)
                    assertTrue("timestamp must stay within the pane", timeBounds.right <= pane.right)
                    assertTrue("sender must leave room for metadata", nickBounds.right < timeBounds.left)
                    if (own) {
                        val status = sent().assertIsDisplayed().fetchSemanticsNode().boundsInRoot
                        assertTrue("status must retain positive bounds", status.width > 0 && status.height > 0)
                        assertTrue("sender must leave room for status", nickBounds.right <= status.left)
                        assertTrue("status must precede time", status.right <= timeBounds.left)
                        assertTrue("status must share the header band", status.top < nickBounds.bottom && nickBounds.top < status.bottom)
                        assertTrue("status must remain inside pane", status.left >= pane.left && status.right <= pane.right)
                    } else {
                        sent().assertDoesNotExist()
                    }

                    compose.runOnIdle { showTime.value = false }
                    compose.onNodeWithText(TIME, useUnmergedTree = true).assertDoesNotExist()
                    nick.assertIsDisplayed()
                    if (own) sent().assertIsDisplayed()
                    compose.runOnIdle { showSender.value = false }
                    nick.assertDoesNotExist()
                    sent().assertDoesNotExist()
                    compose.onNodeWithText(BODY, useUnmergedTree = true).assertIsDisplayed()
                }
            }
        }
    }

    @Test
    @Config(sdk = [35])
    fun actionShowsADecorativeStarAndOneUnprefixedLineInEveryLayoutWithoutAvatars() {
        val density = mutableStateOf(LayoutDensity.COMFORTABLE)
        val sender = "Alex"
        val body = "waves hello"
        compose.setContent {
            Sample(sender = sender, isSelf = false, density = density.value, kind = MessageKind.ACTION, avatarStyle = AvatarStyle.NONE, body = body)
        }

        for (layout in LayoutDensity.entries) {
            compose.runOnIdle { density.value = layout }
            val line = "$sender $body"
            val text = compose.onNodeWithTag("chat_action_text", useUnmergedTree = true).assertTextEquals(line).assertIsDisplayed()
            val textLayout = text.textLayout()
            assertEquals("$layout uses one running paragraph", line, textLayout.layoutInput.text.text)
            assertEquals("$layout short ACTION fits on one line", 1, textLayout.lineCount)
            val row =
                compose
                    .onNodeWithTag("chat_action_row", useUnmergedTree = true)
                    .assertContentDescriptionEquals(line)
                    .fetchSemanticsNode()
            assertEquals(RuntimeEnvironment.getApplication().getString(R.string.chat_action_message), row.config[SemanticsProperties.StateDescription])
            compose.onNodeWithTag("chat_sender_avatar", useUnmergedTree = true).assertDoesNotExist()
            compose.onNodeWithTag("self_sender_label", useUnmergedTree = true).assertDoesNotExist()
            val marker = compose.onNodeWithTag("chat_action_marker", useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()
            assertFalse(marker.config.contains(SemanticsProperties.ContentDescription))
            val bounds = marker.boundsInRoot
            val textBounds = text.fetchSemanticsNode().boundsInRoot
            val clock =
                compose
                    .onNodeWithText(TIME, useUnmergedTree = true)
                    .assertIsDisplayed()
                    .fetchSemanticsNode()
                    .boundsInRoot
            assertTrue("$layout marker precedes the paragraph and metadata trails it", bounds.right <= textBounds.left && textBounds.right <= clock.left)
            assertTrue("$layout marker fits within the first line", bounds.center.y in textBounds.top..textBounds.bottom)
            val sample = compose.onNodeWithTag("sample")
            val sampleBounds = sample.fetchSemanticsNode().boundsInRoot
            if (layout == LayoutDensity.TWO_LINE) {
                val inset = with(compose.density) { 7.dp.roundToPx().toFloat() }
                assertEquals("Two Line ACTION has top cap clearance", inset, minOf(bounds.top, textBounds.top, clock.top) - sampleBounds.top, 0f)
                assertEquals("Two Line ACTION has bottom cap clearance", inset, sampleBounds.bottom - maxOf(bounds.bottom, textBounds.bottom, clock.bottom), 0f)
            }
            val origin = sampleBounds.topLeft
            val pixels = sample.captureToImage().toPixelMap()
            val center = bounds.center - origin
            val corner = bounds.topLeft - origin + Offset(bounds.width / 7f, bounds.height / 7f)
            assertTrue("$layout paints a solid star center with a clear corner", contrastRatio(pixels[center.x.toInt(), center.y.toInt()], pixels[corner.x.toInt(), corner.y.toInt()]) >= 2.5)
        }
    }

    @Test
    fun comfortableAvatarKeepsSenderActionForOrdinaryAndActionMessages() {
        val kind = mutableStateOf(MessageKind.PRIVMSG)
        var senderOpens = 0
        compose.setContent { Sample(isSelf = false, kind = kind.value, onSenderClick = { senderOpens++ }) }

        compose.onNodeWithTag("chat_sender_avatar", useUnmergedTree = true).assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(1, senderOpens) }

        compose.runOnIdle { kind.value = MessageKind.ACTION }
        compose.onNodeWithTag("chat_sender_avatar", useUnmergedTree = true).assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(2, senderOpens) }
    }

    @Test
    fun comfortableShadowsCanBeDisabledForOrdinaryAndActionMessages() {
        val shadows = mutableStateOf(true)
        val kind = mutableStateOf(MessageKind.PRIVMSG)
        compose.setContent { Sample(isSelf = false, kind = kind.value, shadows = shadows.value) }

        for (messageKind in listOf(MessageKind.PRIVMSG, MessageKind.ACTION)) {
            compose.runOnIdle {
                kind.value = messageKind
                shadows.value = true
            }
            val withShadows = compose.onNodeWithTag("sample").captureToImage().toPixelMap()
            compose.runOnIdle { shadows.value = false }
            val withoutShadows = compose.onNodeWithTag("sample").captureToImage().toPixelMap()
            assertTrue(
                "$messageKind should render different pixels when chat shadows change",
                (0 until withShadows.width).any { x ->
                    (0 until withShadows.height).any { y -> withShadows[x, y] != withoutShadows[x, y] }
                },
            )
        }
    }

    @Test
    fun elevatedReactionChipHasRoomForItsShadowInsideAnimatedRow() {
        compose.setContent { Sample(reactions = listOf(ReactionChip("♥", 1, mine = false))) }

        val row = compose.onNodeWithTag("chat_reaction_row", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val chip = compose.onNodeWithTag("chat_reaction_chip_♥", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue("reaction shadow needs room at the bottom of its animated row", chip.bottom < row.bottom)
        assertTrue("reaction shadow needs room at the left edge of its animated row", row.left < chip.left)
        assertTrue("reaction shadow needs room at the right edge of its animated row", chip.right < row.right)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
    fun ceramicContactAndFlecksOnlyPlayForAnOwnCountIncreaseAndNeverResizeTheRow() {
        val count = mutableStateOf(2)
        val enabled = mutableStateOf(true)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            MotdTheme(dynamicColor = false, themePreset = ColorThemePreset.DARK) {
                CompositionLocalProvider(LocalLottieMotionEnabled provides enabled.value) {
                    Surface {
                        Column {
                            for (own in listOf(true, false)) {
                                Box(Modifier.testTag(if (own) "own" else "other")) {
                                    ReactionRow(listOf(ReactionChip("♥", count.value, mine = false)), onReact = {}, isSelf = own)
                                }
                            }
                        }
                    }
                }
            }
        }
        val own = compose.onNodeWithTag("own")
        val other = compose.onNodeWithTag("other")

        fun samePaint() = own.captureToImage().asAndroidBitmap().sameAs(other.captureToImage().asAndroidBitmap())

        compose.mainClock.advanceTimeBy(96)
        assertTrue("Scrollback is already settled", samePaint())
        val chip = compose.onAllNodesWithTag("chat_reaction_chip_♥", useUnmergedTree = true)[0]
        val center = chip.fetchSemanticsNode().boundsInRoot.center - own.fetchSemanticsNode().boundsInRoot.topLeft
        val dp = compose.density.density
        compose.runOnIdle {
            count.value = 3
            Snapshot.sendApplyNotifications()
        }
        compose.mainClock.advanceTimeBy(48)
        var flash = false
        var crown = false
        for (elapsed in 64..160 step 16) {
            compose.mainClock.advanceTimeByFrame()
            val image = own.captureToImage().asAndroidBitmap()
            val quiet = other.captureToImage().asAndroidBitmap()
            assertEquals(quiet.width, image.width)
            assertEquals(quiet.height, image.height)
            if (elapsed <= 96) {
                for (y in (center.y - 5 * dp).toInt() until (center.y - dp).toInt()) {
                    for (x in (center.x - 4 * dp).toInt() until (center.x + 4 * dp).toInt()) {
                        val color = image.getColor(x, y)
                        if (minOf(color.red(), color.green(), color.blue()) > 0.96f && quiet.getPixel(x, y) != image.getPixel(x, y)) flash = true
                    }
                }
            } else {
                for (y in (center.y - 12 * dp).toInt() until (center.y - 7 * dp).toInt()) {
                    for (x in center.x.toInt() until (center.x + 12 * dp).toInt()) {
                        val color = image.getColor(x, y)
                        if (color.green() > 0.65f && kotlin.math.abs(color.red() - color.blue()) > 0.08f && quiet.getPixel(x, y) != image.getPixel(x, y)) crown = true
                    }
                }
            }
        }
        assertTrue("A short white contact flash lights the gap between the emoji and count", flash)
        assertTrue("Colored porcelain travels above the live count", crown)
        compose.mainClock.advanceTimeBy(320)
        compose.onAllNodesWithText("3", useUnmergedTree = true).assertCountEquals(2)
        assertTrue("The chip returns to native paint", samePaint())
        compose.mainClock.advanceTimeBy(112)
        assertTrue("A completed burst does not loop", samePaint())
        compose.runOnIdle {
            count.value = 2
            Snapshot.sendApplyNotifications()
        }
        compose.mainClock.advanceTimeBy(80)
        assertTrue("Unreact only changes the count", samePaint())
        compose.runOnIdle {
            enabled.value = false
            count.value = 3
            Snapshot.sendApplyNotifications()
        }
        compose.mainClock.advanceTimeBy(80)
        assertTrue("Motion disabled leaves only native content", samePaint())
        compose.runOnIdle {
            enabled.value = true
            Snapshot.sendApplyNotifications()
        }
        compose.mainClock.advanceTimeBy(112)
        assertTrue("Re-enabling motion cannot replay a muted arrival", samePaint())
    }

    @Test
    fun pressedRectangleIndicationIsClippedToZeroElevationReactionCorners() {
        compose.setContent {
            MotdTheme(dynamicColor = false, themePreset = ColorThemePreset.LIGHT) {
                CompositionLocalProvider(LocalIndication provides PressedRectangleIndication) {
                    Surface(Modifier.width(120.dp)) {
                        ReactionRow(
                            reactions = listOf(ReactionChip("♥", 1, mine = false)),
                            onReact = {},
                            chipElevation = 0.dp,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
            }
        }
        val chip = compose.onNodeWithTag("chat_reaction_chip_♥", useUnmergedTree = true).assertIsDisplayed()
        val idle = chip.captureToImage().toPixelMap()
        chip.performTouchInput { down(center) }
        try {
            // A real press paints a rectangle; only the production chip clip rounds its corners.
            compose.waitForIdle()
            val pressed = chip.captureToImage().toPixelMap()
            assertEquals(idle.width, pressed.width)
            assertEquals(idle.height, pressed.height)
            assertTrue(
                "the held press must visibly paint the rectangle inside the chip",
                (idle.width / 4 until idle.width * 3 / 4).any { x ->
                    (1 until idle.height / 4).any { y -> idle[x, y] != pressed[x, y] }
                },
            )
            // These small patches are wholly outside the capsule, not on its antialiased edge.
            for (dx in 0 until idle.height / 8) {
                for (dy in 0 until idle.height / 8) {
                    for (x in listOf(dx, idle.width - 1 - dx)) {
                        for (y in listOf(dy, idle.height - 1 - dy)) {
                            assertEquals("pressed indication must not square off corner $x,$y", idle[x, y], pressed[x, y])
                        }
                    }
                }
            }
        } finally {
            chip.performTouchInput { cancel() }
        }
    }

    private object PressedRectangleIndication : IndicationNodeFactory {
        override fun create(interactionSource: InteractionSource): DelegatableNode =
            object : Modifier.Node(), DrawModifierNode {
                private var pressCount = 0

                override fun onAttach() {
                    coroutineScope.launch {
                        interactionSource.interactions.collect { interaction ->
                            when (interaction) {
                                is PressInteraction.Press -> pressCount++
                                is PressInteraction.Release, is PressInteraction.Cancel -> pressCount--
                            }
                            invalidateDraw()
                        }
                    }
                }

                override fun ContentDrawScope.draw() {
                    drawContent()
                    if (pressCount > 0) drawRect(Color.Magenta)
                }
            }

        override fun hashCode(): Int = 0

        override fun equals(other: Any?): Boolean = other === this
    }

    @Test
    @Config(sdk = [35])
    fun nativeMentionStylesUpdateLiveAcrossLayoutsAndActionsWithPlainNativeSelection() {
        val density = mutableStateOf(LayoutDensity.COMFORTABLE)
        val kind = mutableStateOf(MessageKind.PRIVMSG)
        val style = mutableStateOf(NickMentionStyle.BOLD)
        val enabled = mutableStateOf(true)
        val preset = mutableStateOf(ColorThemePreset.AYU_LIGHT)
        val selecting = mutableStateOf(false)
        val self = mutableStateOf(false)
        val hasMention = mutableStateOf(false)
        val dismissSelection: () -> Unit = {}
        val source = "Reading @bob, bob! @unknown `bob` https://example.com/bob"
        val plain = "Reading @bob, bob! @unknown bob https://example.com/bob"
        val body = mutableStateOf(source)
        val width = mutableStateOf(380.dp)
        val longNick = "bobbobbobbobbobbobbobbobbobbobbob"
        val mentionedNicks = mutableListOf<String>()
        var longPresses = 0
        var rawNick = Color.Unspecified

        compose.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalMessageSelection provides if (selecting.value) dismissSelection else null,
            ) {
                MotdTheme(
                    dynamicColor = false,
                    themePreset = preset.value,
                    layoutDensity = density.value,
                    nickMentionStyle = style.value,
                    nickColorsEnabled = enabled.value,
                    avatarStyle = AvatarStyle.NONE,
                    chatShadowsEnabled = false,
                    timestampConfig = TimestampConfig(show = false),
                ) {
                    rawNick = LocalNickColors.current.mention("bob")
                    Surface(Modifier.width(width.value).testTag("mention_style_sample")) {
                        MessageBubble(
                            sender = "alice",
                            text = body.value,
                            timeMs = 0,
                            isSelf = self.value,
                            hasMention = hasMention.value,
                            kind = kind.value,
                            showSender = true,
                            knownNicks = setOf("bob", "f", "i", "gyp", "é", longNick),
                            onMentionClick = mentionedNicks::add,
                            onLongPress = { longPresses++ },
                        )
                    }
                }
            }
        }
        val proofs = File("build/reports/nick-mention-styles").apply { mkdirs() }
        val coloredNicks = mutableMapOf<ColorThemePreset, Color>()
        for (theme in listOf(ColorThemePreset.AYU_LIGHT, ColorThemePreset.AYU_DARK)) {
            for (layout in LayoutDensity.entries) {
                for (messageKind in listOf(MessageKind.PRIVMSG, MessageKind.ACTION)) {
                    for (colorsEnabled in listOf(true, false)) {
                        compose.runOnIdle {
                            preset.value = theme
                            density.value = layout
                            kind.value = messageKind
                            enabled.value = colorsEnabled
                        }
                        var baseline: Bitmap? = null
                        var baselineText: String? = null
                        var baselinePrefix: androidx.compose.ui.text.AnnotatedString? = null
                        var chipGlyphHeights: List<Int>? = null
                        // Return to BOLD in the same composition to catch stale remember keys.
                        for ((step, mentionStyle) in listOf(NickMentionStyle.BOLD, NickMentionStyle.CHIP, NickMentionStyle.NONE, NickMentionStyle.BOLD).withIndex()) {
                            compose.runOnIdle {
                                selecting.value = false
                                style.value = mentionStyle
                            }
                            val label = "$theme-$layout-$messageKind-colors-$colorsEnabled-$mentionStyle"
                            val node =
                                (
                                    if (messageKind == MessageKind.ACTION) {
                                        compose.onNodeWithTag("chat_action_text", useUnmergedTree = true)
                                    } else {
                                        compose.onNodeWithText(plain, substring = true, useUnmergedTree = true)
                                    }
                                ).assertIsDisplayed()
                            val text = node.textLayout()
                            val annotated = text.layoutInput.text
                            val start = annotated.text.indexOf(plain)
                            val sample = compose.onNodeWithTag("mention_style_sample")
                            val bitmap = sample.captureToImage().asAndroidBitmap()
                            if (step < 3) {
                                File(proofs, "$label.png").outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                            }
                            assertTrue("$label keeps the complete body", start >= 0)
                            val prefix = annotated.subSequence(0, start)
                            val nickOffsets = listOf(start + plain.indexOf("bob"), start + plain.indexOf("bob!"))
                            if (step == 0) {
                                baselineText = annotated.text
                                baselinePrefix = prefix
                                if (colorsEnabled) coloredNicks[theme] = rawNick
                            }
                            assertEquals("$label keeps characters and prefix offsets", baselineText, annotated.text)
                            assertEquals("$label never restyles the sender prefix", baselinePrefix, prefix)
                            assertEquals("$label retains the raw nickname color with coloring disabled", coloredNicks[theme], rawNick)
                            for (offset in nickOffsets) {
                                val spans = annotated.spanStyles.filter { offset in it.start until it.end }
                                val weight = spans.lastOrNull { it.item.fontWeight != null }?.item?.fontWeight ?: text.layoutInput.style.fontWeight
                                assertEquals("$label mention weight at $offset", mentionStyle == NickMentionStyle.BOLD, weight == FontWeight.Bold)
                                if (mentionStyle == NickMentionStyle.CHIP) {
                                    val ink = text.inkAt("bob")
                                    val actualContrast = contrastRatio(ink, rawNick)
                                    val attainable = maxOf(contrastRatio(Color.Black, rawNick), contrastRatio(Color.White, rawNick))
                                    val target = minOf(MESSAGE_TEXT_CONTRAST, attainable)
                                    assertTrue("$label chip ink=$ink background=$rawNick contrast=$actualContrast target=$target", actualContrast >= target - 0.00001)
                                    assertTrue("$label chip retains accessible contrast", actualContrast >= 4.5)
                                } else {
                                    if (!colorsEnabled) assertEquals("$label disabled coloring inherits prose ink", text.inkAt("Reading"), text.inkAt("bob"))
                                }
                                if (mentionStyle != NickMentionStyle.CHIP) {
                                    val glyph = text.getBoundingBox(offset + 1)
                                    assertEquals("$label hit testing retains mention offsets", offset + 1, text.getOffsetForPosition(Offset(glyph.left + glyph.width * 0.2f, glyph.center.y)))
                                }
                            }
                            if (mentionStyle == NickMentionStyle.CHIP || mentionStyle == NickMentionStyle.NONE) {
                                val paragraph = ArgbPixels(node.captureToImage().asAndroidBitmap())
                                val chipFill = if (mentionStyle == NickMentionStyle.CHIP) rawNick.toArgb() else null
                                if (chipFill != null) {
                                    for (word in listOf("@unknown", "bob https://", "https://example.com/bob")) {
                                        val offset = annotated.text.indexOf(word)
                                        val excluded = if (word == "bob https://") "bob" else word
                                        for (index in offset until offset + excluded.length) {
                                            val box = text.getBoundingBox(index)
                                            val left = box.left.toInt().coerceAtLeast(0)
                                            val right =
                                                kotlin.math
                                                    .ceil(box.right)
                                                    .toInt()
                                                    .coerceAtMost(paragraph.width)
                                            val top = box.top.toInt().coerceAtLeast(0)
                                            val bottom =
                                                kotlin.math
                                                    .ceil(box.bottom)
                                                    .toInt()
                                                    .coerceAtMost(paragraph.height)
                                            for (y in top until bottom) {
                                                for (x in left until right) {
                                                    if (paragraph[x, y] == chipFill) fail("$label excludes chip fill from $excluded at $x,$y")
                                                }
                                            }
                                        }
                                    }
                                }
                                val ink = text.inkAt("bob").toArgb()
                                val glyphHeights =
                                    nickOffsets.map { offset ->
                                        val tokenStart = if (annotated.text.getOrNull(offset - 1) == '@') offset - 1 else offset
                                        val box =
                                            if (chipFill != null) {
                                                text.nickChipRects(tokenStart, offset + 3).single()
                                            } else {
                                                text.getPathForRange(tokenStart, offset + 3).getBounds()
                                            }
                                        val left = box.left.toInt().coerceAtLeast(0)
                                        val right =
                                            kotlin.math
                                                .ceil(box.right)
                                                .toInt()
                                                .coerceAtMost(paragraph.width)
                                        val top = box.top.toInt().coerceAtLeast(0)
                                        val bottom =
                                            kotlin.math
                                                .ceil(box.bottom)
                                                .toInt()
                                                .coerceAtMost(paragraph.height)
                                        val backing = chipFill ?: paragraph.dominantColor(left, top, right, bottom)
                                        var height = 0
                                        for (y in top until bottom) {
                                            for (x in left until right) {
                                                if (fittedNickInkPixel(paragraph[x, y], backing, ink)) {
                                                    height++
                                                    break
                                                }
                                            }
                                        }
                                        height
                                    }
                                if (chipFill != null) {
                                    chipGlyphHeights = glyphHeights
                                    for (offset in nickOffsets) {
                                        val tokenStart = if (annotated.text.getOrNull(offset - 1) == '@') offset - 1 else offset
                                        assertRoundedNickChip(paragraph, text, tokenStart, offset + 3, rawNick, label)
                                    }
                                    assertFalse("$label changes the native output", requireNotNull(baseline).sameAs(bitmap))
                                } else {
                                    val small = requireNotNull(chipGlyphHeights)
                                    File(proofs, "$label-ink-heights.txt").writeText("CHIP=$small\nNONE=$glyphHeights\n")
                                    assertTrue("$label CHIP label is visibly shorter than native prose-sized nick ink: $small vs $glyphHeights", small.zip(glyphHeights).all { (chip, prose) -> chip <= prose } && small.zip(glyphHeights).any { (chip, prose) -> chip < prose })
                                }
                            }
                            if (step == 0) baseline = bitmap
                            if (step == 3) assertTrue("$label restores exact native BOLD pixels", requireNotNull(baseline).sameAs(bitmap))
                            val clickCount = mentionedNicks.size
                            for (offset in nickOffsets) {
                                node.performTouchInput {
                                    click(if (mentionStyle == NickMentionStyle.CHIP) text.nickChipRects(offset, offset + 3).single().center else text.getBoundingBox(offset + 1).center)
                                }
                            }
                            compose.runOnIdle {
                                assertEquals("$label native mention taps resolve WHOIS without the @ prefix", listOf("bob", "bob"), mentionedNicks.drop(clickCount))
                            }
                            if (mentionStyle == NickMentionStyle.CHIP) {
                                val holds = longPresses
                                node.performTouchInput { longClick(text.nickChipRects(nickOffsets.first(), nickOffsets.first() + 3).single().center) }
                                compose.runOnIdle {
                                    assertEquals("$label chip hold opens row actions once", holds + 1, longPresses)
                                    assertEquals("$label chip hold does not resolve WHOIS on release", clickCount + 2, mentionedNicks.size)
                                }
                            }
                            for (word in listOf("@unknown", "bob https://")) {
                                val offset = annotated.text.indexOf(word)
                                node.performTouchInput { click(text.getBoundingBox(offset + 1).center) }
                            }
                            compose.runOnIdle {
                                assertEquals("$label unknown and code tokens never resolve WHOIS", clickCount + 2, mentionedNicks.size)
                            }
                            compose.runOnIdle { selecting.value = true }
                            val selected = compose.onNodeWithTag("message_selection_text", useUnmergedTree = true).assertIsDisplayed().textLayout()
                            if (mentionStyle == NickMentionStyle.CHIP) {
                                val selectedImage = sample.captureToImage().asAndroidBitmap()
                                File(proofs, "$label-selected.png").outputStream().use { assertTrue(selectedImage.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                            }
                            assertEquals("$label native selection retains characters", annotated.text, selected.layoutInput.text.text)
                            assertTrue("$label selection has no atomic placeholders", selected.placeholderRects.isEmpty())
                            for (offset in nickOffsets) {
                                val glyph = selected.getBoundingBox(offset + 1)
                                val selectedWeight =
                                    selected.layoutInput.text.spanStyles
                                        .lastOrNull { offset in it.start until it.end && it.item.fontWeight != null }
                                        ?.item
                                        ?.fontWeight ?: selected.layoutInput.style.fontWeight
                                assertEquals("$label selection only keeps BOLD for the BOLD setting", mentionStyle == NickMentionStyle.BOLD, selectedWeight == FontWeight.Bold)
                                assertEquals("$label selection hit offset", offset + 1, selected.getOffsetForPosition(Offset(glyph.left + glyph.width * 0.2f, glyph.center.y)))
                            }
                            val selectedNode = compose.onNodeWithTag("message_selection_text", useUnmergedTree = true)
                            val selectedClickCount = mentionedNicks.size
                            for (offset in nickOffsets) {
                                selectedNode.performTouchInput { click(selected.getBoundingBox(offset + 1).center) }
                            }
                            compose.runOnIdle {
                                assertEquals("$label selecting suppresses mention WHOIS", selectedClickCount, mentionedNicks.size)
                            }
                        }
                    }
                }
            }
        }
        for (layout in LayoutDensity.entries) {
            for ((case, content, nick) in listOf(
                Triple("wrapped", longNick, longNick),
                Triple("bidi", "שלום bob עולם", "bob"),
                Triple("punctuation", "Reading(bob),done.", "bob"),
                Triple("start-body", "bob Reading", "bob"),
                Triple("end-body", "Reading bob", "bob"),
                Triple("bare", "bob", "bob"),
                Triple("single-f", "f", "f"),
                Triple("single-i", "i", "i"),
                Triple("descenders", "gyp", "gyp"),
                Triple("accent", "é", "é"),
                Triple("capital-boundary", "BOB", "BOB"),
                Triple("self-frame", "Reading @bob, done.", "bob"),
                Triple("incoming-mention-frame", "Reading @bob, done.", "bob"),
            )) {
                compose.runOnIdle {
                    selecting.value = false
                    preset.value = ColorThemePreset.AYU_LIGHT
                    density.value = layout
                    kind.value = MessageKind.PRIVMSG
                    enabled.value = true
                    style.value = NickMentionStyle.CHIP
                    body.value = content
                    width.value = if (case == "wrapped") 150.dp else 380.dp
                    self.value = case == "self-frame"
                    hasMention.value = case == "incoming-mention-frame"
                }
                val label = "$layout-CHIP-$case"
                val node = compose.onNodeWithText(content, substring = layout == LayoutDensity.COMPACT, useUnmergedTree = true).assertIsDisplayed()
                val text = node.textLayout()
                val bitmap = compose.onNodeWithTag("mention_style_sample").captureToImage().asAndroidBitmap()
                File(proofs, "$label.png").outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                val token = nick
                val start =
                    text.layoutInput.text.text
                        .lastIndexOf(token)
                val end = start + token.length
                assertTrue("$label keeps the native token", start >= 0)
                val paragraph = node.captureToImage().asAndroidBitmap()
                assertRoundedNickChip(paragraph, text, start, end, if (nick == "bob") rawNick else null, label)
                if (case == "self-frame" || case == "incoming-mention-frame") {
                    val clicks = mentionedNicks.size
                    node.performTouchInput { click(text.nickChipRects(start, end).single().center) }
                    compose.runOnIdle {
                        assertEquals("$label padded chip retains native WHOIS inside its message frame", listOf("bob"), mentionedNicks.drop(clicks))
                    }
                }
                if (case == "wrapped") assertTrue("$label exercises multiple chip fragments", text.nickChipRects(start, end).size > 1)
                compose.runOnIdle { selecting.value = true }
                val selected = compose.onNodeWithTag("message_selection_text", useUnmergedTree = true).textLayout()
                val selectedBitmap = compose.onNodeWithTag("mention_style_sample").captureToImage().asAndroidBitmap()
                File(proofs, "$label-selected.png").outputStream().use { assertTrue(selectedBitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                val selectionText = selected.layoutInput.text.text
                val visibleText =
                    text.layoutInput.text.text
                        .filterNot { it in '\u2066'..'\u2069' }
                assertEquals("$label selection keeps visible characters without display-only bidi isolates", visibleText, selectionText)
                assertTrue("$label selection has no atomic placeholders", selected.placeholderRects.isEmpty())
                val selectionStart = selectionText.lastIndexOf(token)
                for (offset in selectionStart until selectionStart + token.length) {
                    val glyph = selected.getBoundingBox(offset)
                    val rtl = selected.getBidiRunDirection(offset) == ResolvedTextDirection.Rtl
                    val leading = if (rtl) glyph.right else glyph.left
                    val trailing = if (rtl) glyph.left else glyph.right
                    val splitCaret = case == "bidi" && selected.getHorizontalPosition(offset, true) != selected.getHorizontalPosition(offset, false)
                    val x = if (splitCaret) trailing + (leading - trailing) * 0.2f else leading + (trailing - leading) * 0.2f
                    val expected = if (splitCaret) offset + 1 else offset
                    assertEquals("$label selection retains native hit offset $offset", expected, selected.getOffsetForPosition(Offset(x, glyph.center.y)))
                }
            }
        }
    }

    @Test
    fun messageReadingInkAndTimestampsFollowSelectedTextColorsAcrossDensities() {
        val preset = mutableStateOf(ColorThemePreset.AYU_LIGHT)
        val density = mutableStateOf(LayoutDensity.COMFORTABLE)
        val role = mutableStateOf(Triple(MessageKind.PRIVMSG, false, false))
        val useThemeTextColors = mutableStateOf(false)
        var fill = Color.Unspecified
        var codeFill = Color.Unspecified
        var replyFill = Color.Unspecified
        var metadataInk = Color.Unspecified
        var timestampColor = Color.Unspecified
        var linkColor = Color.Unspecified
        var mentionColor = Color.Unspecified
        var paletteReadingInk = Color.Unspecified
        compose.setContent {
            MotdTheme(
                dynamicColor = false,
                themePreset = preset.value,
                layoutDensity = density.value,
                avatarStyle = AvatarStyle.NONE,
                useThemeTextColors = useThemeTextColors.value,
                adjustPaletteReadability = true,
                timestampConfig = TimestampConfig(show = true),
            ) {
                val scheme = MaterialTheme.colorScheme
                paletteReadingInk = scheme.onBackground
                val semantic = LocalMotdSemanticColors.current
                val nicks = LocalNickColors.current
                val (kind, self, mention) = role.value
                val highlighted = mention && !self
                val bubble = messageBubbleRoleColors(scheme, self, mention, kind, semantic)
                val flatTint =
                    when {
                        kind == MessageKind.ACTION && highlighted && density.value != LayoutDensity.TWO_LINE -> semantic.warningContainer.copy(alpha = MENTION_ROW_TINT_ALPHA)
                        kind == MessageKind.ACTION -> scheme.tertiaryContainer.copy(alpha = 0.22f)
                        highlighted && density.value == LayoutDensity.COMPACT -> scheme.secondaryContainer.copy(alpha = MENTION_ROW_TINT_ALPHA)
                        else -> nicks.nick("alice", scheme.onSurfaceVariant).copy(alpha = 0.10f)
                    }
                fill = if (density.value == LayoutDensity.COMFORTABLE) bubble.container else flatTint.compositeOver(scheme.background)
                metadataInk = if (density.value == LayoutDensity.COMFORTABLE) bubble.content else scheme.onSurfaceVariant
                timestampColor = ensureContrast(lerp(ensureContrast(metadataInk, listOf(fill), MESSAGE_TEXT_CONTRAST), fill, 0.30f), listOf(fill), 4.5)
                val codeBackground = scheme.surfaceVariant.copy(alpha = if (density.value == LayoutDensity.COMPACT && kind != MessageKind.ACTION) 0.72f else 1f)
                codeFill = codeBackground.compositeOver(fill)
                replyFill = scheme.primaryContainer
                val linkInk =
                    if (density.value == LayoutDensity.COMFORTABLE && (kind == MessageKind.ACTION || kind == MessageKind.NOTICE || self || mention)) {
                        bubble.content
                    } else {
                        scheme.primary
                    }
                linkColor = ensureContrast(linkInk, listOf(fill), MESSAGE_TEXT_CONTRAST)
                mentionColor = ensureContrast(nicks.nick("bob", Color.Unspecified), listOf(fill), MESSAGE_TEXT_CONTRAST)
                Surface(Modifier.width(380.dp), color = scheme.background) {
                    MessageBubble(
                        sender = "alice",
                        text = "Reading https://example.com @bob `code`",
                        timeMs = 0,
                        formattedTime = TIME,
                        kind = kind,
                        isSelf = self,
                        hasMention = mention,
                        // TWO_LINE continuations intentionally omit the timestamp-bearing header.
                        showSender = true,
                        knownNicks = setOf("bob"),
                        reply = ReplyPreviewData("quoted", "Quoted reply"),
                        modifier = Modifier.testTag("reading_ink_message"),
                    )
                }
            }
        }
        val roles =
            listOf(
                Triple(MessageKind.PRIVMSG, false, false),
                Triple(MessageKind.PRIVMSG, true, false),
                Triple(MessageKind.PRIVMSG, false, true),
                Triple(MessageKind.NOTICE, false, false),
                Triple(MessageKind.ACTION, false, false),
                Triple(MessageKind.ACTION, true, true),
            )
        for (theme in listOf(ColorThemePreset.AYU_LIGHT, ColorThemePreset.AYU_DARK)) {
            for (themed in listOf(false, true)) {
                for (layout in listOf(LayoutDensity.COMFORTABLE, LayoutDensity.COMPACT, LayoutDensity.TWO_LINE)) {
                    for (messageRole in roles) {
                        compose.runOnIdle {
                            preset.value = theme
                            useThemeTextColors.value = themed
                            density.value = layout
                            role.value = messageRole
                        }
                        compose.waitForIdle()
                        val seed =
                            when {
                                themed -> paletteReadingInk
                                theme == ColorThemePreset.AYU_LIGHT -> Color(0xFF171717)
                                else -> Color(0xFFF5F5F5)
                            }
                        val label = "$theme themed=$themed $layout $messageRole"
                        val body = compose.onNodeWithText("Reading", substring = true, useUnmergedTree = true).textLayout()
                        val timestamp =
                            compose
                                .onNodeWithText(TIME, useUnmergedTree = true)
                                .textLayout()
                                .layoutInput.style.color
                        if (layout == LayoutDensity.TWO_LINE) {
                            // Resolve contrast against the actual baseline over the known theme canvas,
                            // not the unattenuated nick tint or arbitrary wallpaper.
                            val pixels = compose.onNodeWithTag("reading_ink_message", useUnmergedTree = true).captureToImage().toPixelMap()
                            val paintedFill = pixels[pixels.width / 2, 2]
                            val attainable = maxOf(contrastRatio(Color.Black, paintedFill), contrastRatio(Color.White, paintedFill))
                            val minimum = if (attainable >= MESSAGE_TEXT_CONTRAST) MESSAGE_TEXT_CONTRAST else 4.5
                            for (word in listOf("Reading", "https://", "@bob")) {
                                assertTrue("$label $word reading contrast", contrastRatio(body.inkAt(word), paintedFill) >= minimum - 0.05)
                            }
                            val timestampContrast = contrastRatio(timestamp, paintedFill)
                            val originalContrast = contrastRatio(ensureContrast(metadataInk, listOf(paintedFill), MESSAGE_TEXT_CONTRAST), paintedFill)
                            assertTrue("$label timestamp reading contrast", timestampContrast >= 4.5 - 0.05)
                            assertTrue("$label timestamp is quieter than full metadata ink", timestampContrast < originalContrast)
                        } else {
                            assertEquals("$label prose", ensureContrast(seed, listOf(fill), MESSAGE_TEXT_CONTRAST), body.inkAt("Reading"))
                            assertEquals("$label link", linkColor, body.inkAt("https://"))
                            assertEquals("$label mention", mentionColor, body.inkAt("@bob"))
                            assertEquals("$label timestamp", timestampColor, timestamp)
                        }
                        assertEquals("$label code", ensureContrast(seed, listOf(codeFill), MESSAGE_TEXT_CONTRAST), body.inkAt("code"))
                        if (!themed) {
                            val prose = body.inkAt("Reading")
                            assertEquals("$label neutral prose red/green", prose.red, prose.green, 0.00001f)
                            assertEquals("$label neutral prose green/blue", prose.green, prose.blue, 0.00001f)
                        }
                        val quote = compose.onNodeWithText("Quoted reply", useUnmergedTree = true).textLayout()
                        assertEquals("$label reply", ensureContrast(seed, listOf(replyFill), MESSAGE_TEXT_CONTRAST), quote.inkAt("Quoted"))
                    }
                }
            }
        }
    }

    @Test
    fun ayuLightMessageTextUsesStrongerContrastOnItsActualFill() {
        val self = mutableStateOf(false)
        val kind = mutableStateOf(MessageKind.PRIVMSG)
        val mention = mutableStateOf(false)
        compose.setContent {
            ContrastSample(isSelf = self.value, kind = kind.value, hasMention = mention.value, reply = ReplyPreviewData("quoted", "Quoted reply"))
        }
        for (messageKind in listOf(MessageKind.PRIVMSG, MessageKind.NOTICE, MessageKind.ACTION)) {
            for (own in listOf(false, true)) {
                compose.runOnIdle {
                    self.value = own
                    kind.value = messageKind
                    mention.value = false
                }
                assertPaintedTextContrast("$messageKind self=$own", compose.onNodeWithText("Reading", substring = true, useUnmergedTree = true))
                assertPaintedTextContrast("reply $messageKind self=$own", compose.onNodeWithText("Quoted reply", useUnmergedTree = true))
            }
        }
        compose.runOnIdle {
            self.value = false
            kind.value = MessageKind.PRIVMSG
            mention.value = true
        }
        assertPaintedTextContrast("mention", compose.onNodeWithText("Reading", substring = true, useUnmergedTree = true))
    }

    @Test
    fun compactThemeBracketsChangeOnlyOrdinaryPrefixes() {
        val brackets = mutableStateOf(CompactNickBrackets.ANGLE)
        val kind = mutableStateOf(MessageKind.PRIVMSG)
        compose.setContent {
            MotdTheme(
                dynamicColor = false,
                layoutDensity = LayoutDensity.COMPACT,
                compactNickBrackets = brackets.value,
            ) {
                MessageBubble("alice", BODY, 0, false, kind.value, true)
            }
        }
        for (pair in CompactNickBrackets.entries) {
            for (messageKind in listOf(MessageKind.PRIVMSG, MessageKind.NOTICE, MessageKind.ACTION)) {
                compose.runOnIdle {
                    brackets.value = pair
                    kind.value = messageKind
                }
                val prefix =
                    when (messageKind) {
                        MessageKind.NOTICE -> "-alice-"
                        MessageKind.ACTION -> "alice"
                        else -> if (pair == CompactNickBrackets.NONE) "alice:" else "${pair.opening}alice${pair.closing}"
                    }
                val layout = compose.onNodeWithText("$prefix $BODY", useUnmergedTree = true).assertIsDisplayed().textLayout()
                assertTrue(
                    layout.layoutInput.text.spanStyles
                        .all { it.item.background == Color.Unspecified },
                )
            }
        }
    }

    @Test
    @Config(sdk = [35])
    fun clickableCompactSendersRetainTheirNickOverrideInk() {
        val overrides = mapOf("alice" to 0, "bob" to 120)
        val kind = mutableStateOf(MessageKind.PRIVMSG)
        val clickable = mutableStateOf(false)
        val taps = mutableListOf<String>()
        compose.setContent {
            MotdTheme(
                dynamicColor = false,
                themePreset = ColorThemePreset.LIGHT,
                layoutDensity = LayoutDensity.COMPACT,
                compactNickBrackets = CompactNickBrackets.ANGLE,
                nickColorPalette = NickColorPalette.VIVID,
                nickColorOverrides = overrides,
                nicknameBackgroundsEnabled = false,
                uiFontScalePercent = 160,
                timestampConfig = TimestampConfig(show = false),
            ) {
                Surface(Modifier.width(380.dp)) {
                    Column {
                        for (sender in overrides.keys) {
                            MessageBubble(
                                sender = sender,
                                text = BODY,
                                timeMs = 0,
                                isSelf = false,
                                kind = kind.value,
                                showSender = true,
                                onSenderClick = if (clickable.value) ({ taps += sender }) else null,
                            )
                        }
                    }
                }
            }
        }
        for (messageKind in listOf(MessageKind.PRIVMSG, MessageKind.ACTION)) {
            compose.runOnIdle {
                kind.value = messageKind
                clickable.value = false
            }
            val nodes =
                overrides.keys.associateWith { sender ->
                    val prefix = if (messageKind == MessageKind.ACTION) sender else "<$sender>"
                    compose.onNodeWithText("$prefix $BODY", useUnmergedTree = true).assertIsDisplayed()
                }
            // Unlinked rows supply the expected override ink after each row's contrast fitting.
            val expectedInks = nodes.mapValues { (sender, node) -> node.textLayout().inkAt(sender) }
            assertEquals(2, expectedInks.values.toSet().size)
            compose.runOnIdle { clickable.value = true }
            for ((sender, node) in nodes) {
                val ink = expectedInks.getValue(sender)
                val layout = node.textLayout()
                assertEquals("$messageKind $sender layout ink", ink, layout.inkAt(sender))
                val start = layout.layoutInput.text.indexOf(sender)
                val bounds = layout.getPathForRange(start, start + sender.length).getBounds()
                val pixels = node.captureToImage().asAndroidBitmap()
                val argb = ink.toArgb()
                assertTrue(
                    "$messageKind $sender paints the override ink in the native paragraph",
                    (bounds.top.toInt() until bounds.bottom.toInt().coerceAtMost(pixels.height)).any { y ->
                        (bounds.left.toInt() until bounds.right.toInt().coerceAtMost(pixels.width)).any { x ->
                            pixels.getPixel(x, y) == argb
                        }
                    },
                )
                node.performTouchInput { click(layout.getBoundingBox(start + 1).center) }
            }
            compose.runOnIdle {
                assertEquals("$messageKind sender taps", overrides.keys.toList(), taps)
                taps.clear()
            }
        }
    }

    @Test
    fun twoLineSenderIsPlainBoldColoredAndKeepsNativeClick() {
        var senderClicks = 0
        compose.setContent {
            MotdTheme(
                dynamicColor = false,
                layoutDensity = LayoutDensity.TWO_LINE,
                compactNickBrackets = CompactNickBrackets.ROUND,
                avatarStyle = AvatarStyle.NONE,
            ) {
                MessageBubble(
                    "alice",
                    BODY,
                    0,
                    false,
                    MessageKind.PRIVMSG,
                    true,
                    senderIsFriend = true,
                    onSenderClick = { senderClicks++ },
                )
            }
        }
        val nick = compose.onNodeWithText("alice", useUnmergedTree = true).assertIsDisplayed()
        val layout = nick.textLayout()
        assertEquals("alice", layout.layoutInput.text.text)
        assertEquals(FontWeight.Bold, layout.layoutInput.style.fontWeight)
        assertTrue(layout.layoutInput.style.color != Color.Unspecified)
        assertEquals(Color.Unspecified, layout.layoutInput.style.background)
        nick.performClick()
        compose.runOnIdle { assertEquals(1, senderClicks) }
    }

    @Test
    fun chatPreviewReportsRecipeIntensitySeparatelyFromPhotoOpacity() {
        val design =
            SavedWallpaperDesign(
                "a0000000-0000-4000-8000-000000000000",
                "Preview Only",
                checkNotNull(WallpaperStarters.find("motd")).pattern.copy(intensity = 35),
            )
        val selection =
            WallpaperSelection(
                ChatWallpaperPreset.PATTERN,
                intensity = 80,
                patternRef = WallpaperPatternRef(WallpaperPatternRefKind.SAVED, design.id),
            )
        val appearance = AppearanceConfig(wallpaper = selection, wallpaperLibrary = WallpaperLibrary(designs = listOf(design)))
        val wallpaper = mutableStateOf(resolveWallpaper(appearance))
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                ChatLayoutPreview(
                    LayoutDensity.COMPACT,
                    MessageSpacing.DEFAULT,
                    BubbleCornerStyle.ROUNDED,
                    wallpaper.value,
                    100,
                    "preview",
                )
            }
        }
        compose.onNodeWithTag("preview_wallpaper_pattern_35").assertIsDisplayed()
        compose.runOnIdle {
            wallpaper.value = resolveWallpaper(appearance.copy(wallpaper = selection.copy(localImageName = "a0000000-0000-4000-8000-000000000001.image")))
        }
        compose.onNodeWithTag("preview_wallpaper_custom_80").assertIsDisplayed()
    }

    @Test
    fun compactPreviewUsesExplicitPairOrInheritsThemePair() {
        val pair = mutableStateOf(CompactNickBrackets.SQUARE)
        val explicit = mutableStateOf(false)
        val wallpaper = resolveWallpaper(AppearanceConfig(wallpaper = WallpaperSelection(ChatWallpaperPreset.PATTERN)))
        compose.setContent {
            MotdTheme(dynamicColor = false, compactNickBrackets = pair.value) {
                if (explicit.value) {
                    ChatLayoutPreview(
                        LayoutDensity.COMPACT,
                        MessageSpacing.DEFAULT,
                        BubbleCornerStyle.ROUNDED,
                        wallpaper,
                        100,
                        "preview",
                        compactNickBrackets = CompactNickBrackets.NONE,
                    )
                } else {
                    ChatLayoutPreview(
                        LayoutDensity.COMPACT,
                        MessageSpacing.DEFAULT,
                        BubbleCornerStyle.ROUNDED,
                        wallpaper,
                        100,
                        "preview",
                    )
                }
            }
        }
        val sender = RuntimeEnvironment.getApplication().getString(R.string.settings_chat_preview_sender)
        val body = RuntimeEnvironment.getApplication().getString(R.string.settings_chat_preview_message)
        compose.onNodeWithText("[$sender] $body", useUnmergedTree = true).assertIsDisplayed()
        compose.runOnIdle { pair.value = CompactNickBrackets.ANGLE }
        compose.onNodeWithText("<$sender> $body", useUnmergedTree = true).assertIsDisplayed()
        compose.runOnIdle { pair.value = CompactNickBrackets.NONE }
        compose.onNodeWithText("$sender: $body", useUnmergedTree = true).assertIsDisplayed()
        compose.runOnIdle {
            pair.value = CompactNickBrackets.ROUND
            explicit.value = true
        }
        compose.onNodeWithText("$sender: $body", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun nicknameBackgroundToggleChangesOnlyEligibleDenseRowPixels() {
        data class Row(
            val self: Boolean = false,
            val sender: Boolean = true,
            val mention: Boolean = false,
            val kind: MessageKind = MessageKind.PRIVMSG,
            val friend: Boolean = false,
            val dimmed: Boolean = false,
        )
        val density = mutableStateOf(LayoutDensity.COMPACT)
        val row = mutableStateOf(Row())
        val enabled = mutableStateOf(true)
        val coloredNicks = mutableStateOf(true)
        val coloredNicknameInk = mutableMapOf<LayoutDensity, Color>()

        // Native rendering can round a composited channel one step differently from Color.toArgb().
        fun matchesPixel(
            actual: Int,
            expected: Int,
        ): Boolean =
            (0..3).all { channel ->
                val shift = channel * 8
                kotlin.math.abs((actual ushr shift and 255) - (expected ushr shift and 255)) <= 1
            }
        compose.setContent {
            ContrastSample(
                density = density.value,
                isSelf = row.value.self,
                showSender = row.value.sender,
                hasMention = row.value.mention,
                kind = row.value.kind,
                senderIsFriend = row.value.friend,
                dimmed = row.value.dimmed,
                nicknameBackgroundsEnabled = enabled.value,
                nickColorsEnabled = coloredNicks.value,
                avatarStyle = AvatarStyle.IRC_SPRITE,
            )
        }
        val scheme = requireNotNull(fixedThemeScheme(ColorThemePreset.AYU_LIGHT, adjustPaletteReadability = true))
        for (layout in LayoutDensity.entries) {
            for (nickColors in listOf(true, false)) {
                for (
                sample in
                listOf(
                    Row(),
                    Row(self = true),
                    Row(sender = false),
                    Row(self = true, sender = false),
                    Row(mention = true),
                    Row(self = true, mention = true),
                    Row(kind = MessageKind.ACTION),
                    Row(mention = true, kind = MessageKind.ACTION),
                    Row(friend = true),
                    Row(dimmed = true),
                )
                ) {
                    val label = "$layout coloredNicks=$nickColors $sample"
                    compose.runOnIdle {
                        density.value = layout
                        coloredNicks.value = nickColors
                        row.value = sample
                        enabled.value = true
                    }
                    val canvas = compose.onNodeWithTag("contrast_sample")
                    val tinted = canvas.captureToImage().asAndroidBitmap()
                    val avatar = compose.onAllNodesWithTag("chat_sender_avatar", useUnmergedTree = true).fetchSemanticsNodes().singleOrNull()
                    val identity = avatar?.let { compose.onNodeWithTag("chat_sender_avatar", useUnmergedTree = true).captureToImage().asAndroidBitmap() }
                    compose.runOnIdle { enabled.value = false }
                    val plain = canvas.captureToImage().asAndroidBitmap()
                    if (identity != null) {
                        assertTrue("$label must preserve avatar identity pixels", identity.sameAs(compose.onNodeWithTag("chat_sender_avatar", useUnmergedTree = true).captureToImage().asAndroidBitmap()))
                    }
                    val eligible =
                        sample.kind == MessageKind.PRIVMSG &&
                            (layout == LayoutDensity.TWO_LINE || layout == LayoutDensity.COMPACT && (!sample.mention || sample.self))
                    if (eligible) {
                        val canvasBounds = canvas.fetchSemanticsNode().boundsInRoot
                        val bounds = compose.onNodeWithTag("contrast_message", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
                        val y = (bounds.top - canvasBounds.top).toInt() + 2
                        val expected = messageContainerColor(scheme.background, scheme.background, sample.dimmed).toArgb()
                        val x = if (layout == LayoutDensity.TWO_LINE) plain.width / 2 else 8
                        assertTrue("$label OFF must paint the normal chat backing", matchesPixel(plain.getPixel(x, y), expected))
                        assertTrue("$label ON must have a sender wash", tinted.getPixel(x, y) != plain.getPixel(x, y))
                        if (sample == Row()) {
                            val ink = compose.onNodeWithText("alice", substring = true, useUnmergedTree = true).textLayout().inkAt("alice")
                            if (nickColors) {
                                coloredNicknameInk[layout] = ink
                            } else {
                                assertTrue("$label OFF must not disable nickname colors", coloredNicknameInk.getValue(layout) != ink)
                            }
                        }
                        assertPaintedTextContrast("$label OFF", compose.onNodeWithText("Reading", substring = true, useUnmergedTree = true), if (sample.dimmed) 4.5 else 7.0)
                    } else {
                        assertTrue("$label has no sender wash to toggle", tinted.sameAs(plain))
                    }
                    if (layout == LayoutDensity.TWO_LINE && sample.kind != MessageKind.ACTION) {
                        compose
                            .onAllNodesWithTag("chat_sender_friend_star", useUnmergedTree = true)
                            .assertCountEquals(if (sample.sender && sample.friend) 1 else 0)
                    }
                    compose.runOnIdle { enabled.value = true }
                    assertTrue("$label must restore its original rendered pixels", tinted.sameAs(canvas.captureToImage().asAndroidBitmap()))
                }
            }
        }
    }

    @Test
    fun messageBackgroundOpacityPaintsZeroIntermediateAndFullAlphaWithoutFadingContent() {
        data class Row(
            val self: Boolean = false,
            val sender: Boolean = true,
            val kind: MessageKind = MessageKind.PRIVMSG,
            val friend: Boolean = false,
            val dimmed: Boolean = false,
            val mention: Boolean = false,
        )
        val density = mutableStateOf(LayoutDensity.COMPACT)
        val row = mutableStateOf(Row())
        val opacity = mutableStateOf(100)
        compose.setContent {
            ContrastSample(
                density = density.value,
                isSelf = row.value.self,
                showSender = row.value.sender,
                showTimestamp = true,
                kind = row.value.kind,
                senderIsFriend = row.value.friend,
                dimmed = row.value.dimmed,
                hasMention = row.value.mention,
                nicknameBackgroundsEnabled = false,
                messageBackgroundOpacityPercent = opacity.value,
                // Mid-tone fills exercise the old opaque contrast fallback; the contrasting
                // canvas makes even zero opacity observable without asynchronous wallpaper loads.
                background = Color.Gray,
                canvasColor = Color.Magenta,
                avatarStyle = AvatarStyle.MONOGRAM,
            )
        }
        val cases = listOf(Row(), Row(self = true), Row(sender = false), Row(self = true, sender = false), Row(kind = MessageKind.NOTICE), Row(friend = true), Row(dimmed = true), Row(self = true, mention = true))
        for (layout in listOf(LayoutDensity.COMPACT, LayoutDensity.TWO_LINE)) {
            for (sample in if (layout == LayoutDensity.TWO_LINE) cases + Row(mention = true) else cases) {
                compose.runOnIdle {
                    density.value = layout
                    row.value = sample
                    opacity.value = 100
                }
                val canvas = compose.onNodeWithTag("contrast_sample")
                val original = canvas.captureToImage().asAndroidBitmap()
                val canvasBounds = canvas.fetchSemanticsNode().boundsInRoot
                val bounds = compose.onNodeWithTag("contrast_message", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
                val y = (bounds.top - canvasBounds.top).toInt() + 2
                val avatar = compose.onAllNodesWithTag("chat_sender_avatar", useUnmergedTree = true).fetchSemanticsNodes().singleOrNull()
                val identity = avatar?.let { compose.onNodeWithTag("chat_sender_avatar", useUnmergedTree = true).captureToImage().asAndroidBitmap() }
                for (percent in listOf(0, 37, 100)) {
                    compose.runOnIdle { opacity.value = percent }
                    val pixels = canvas.captureToImage().asAndroidBitmap()
                    val expected =
                        Color.Gray
                            .copy(alpha = percent / 100f)
                            .compositeOver(Color.Magenta)
                            .toArgb()
                    val x = if (layout == LayoutDensity.TWO_LINE) pixels.width / 2 else 8
                    val actual = pixels.getPixel(x, y)
                    for (channel in 0..3) {
                        val shift = channel * 8
                        assertTrue(
                            "$layout $sample opacity=$percent channel=$channel must paint the requested alpha, even when dimmed",
                            kotlin.math.abs((actual ushr shift and 255) - (expected ushr shift and 255)) <= 1,
                        )
                    }
                    val body = compose.onNodeWithText("Reading", substring = true, useUnmergedTree = true)
                    val text = body.textLayout()
                    val ink = text.inkAt("Reading")
                    assertEquals("$layout $sample opacity=$percent must retain opaque text ink", 1f, ink.alpha, 0f)
                    val textBounds = body.fetchSemanticsNode().boundsInRoot
                    val offset = text.layoutInput.text.indexOf("Reading")
                    val first = text.getBoundingBox(offset)
                    val last = text.getBoundingBox(offset + "Reading".lastIndex)
                    val left = (textBounds.left - canvasBounds.left + first.left).toInt()
                    val right = (textBounds.left - canvasBounds.left + last.right).toInt()
                    val top = (textBounds.top - canvasBounds.top + first.top).toInt()
                    val bottom = (textBounds.top - canvasBounds.top + first.bottom).toInt()
                    assertTrue(
                        "$layout $sample opacity=$percent must paint full-opacity glyph pixels",
                        (left until right).any { x -> (top until bottom).any { py -> pixels.getPixel(x, py) == ink.toArgb() } },
                    )
                    if (identity != null) {
                        assertTrue("$layout opacity=$percent must not fade avatars", identity.sameAs(compose.onNodeWithTag("chat_sender_avatar", useUnmergedTree = true).captureToImage().asAndroidBitmap()))
                    }
                }
                assertTrue("$layout $sample must restore the exact 100% rendering", original.sameAs(canvas.captureToImage().asAndroidBitmap()))
            }
        }
    }

    @Test
    fun opacityControlsEveryLayoutTintExceptOrdinaryMentionsOutsideTwoLine() {
        data class Row(
            val density: LayoutDensity,
            val enabled: Boolean,
            val mention: Boolean = false,
            val kind: MessageKind = MessageKind.PRIVMSG,
            val dimmed: Boolean = false,
        )
        val row = mutableStateOf(Row(LayoutDensity.COMFORTABLE, true))
        val opacity = mutableStateOf(100)
        compose.setContent {
            ContrastSample(
                density = row.value.density,
                nicknameBackgroundsEnabled = row.value.enabled,
                messageBackgroundOpacityPercent = opacity.value,
                hasMention = row.value.mention,
                kind = row.value.kind,
                dimmed = row.value.dimmed,
                showSender = true,
                showTimestamp = true,
                canvasColor = Color.Magenta,
            )
        }
        val rows =
            LayoutDensity.entries.flatMap { density ->
                listOf(false, true).flatMap { enabled ->
                    listOf(MessageKind.PRIVMSG, MessageKind.NOTICE, MessageKind.ACTION).flatMap { kind ->
                        listOf(Row(density, enabled, kind = kind), Row(density, enabled, kind = kind, dimmed = true), Row(density, enabled, mention = true, kind = kind))
                    }
                }
            }
        for (sample in rows) {
            compose.runOnIdle {
                row.value = sample
                opacity.value = 100
            }
            val canvas = compose.onNodeWithTag("contrast_sample")
            val original = canvas.captureToImage().asAndroidBitmap()
            val originalPixels = ArgbPixels(original)
            // A pixel from the dominant backing color avoids text, rounded edges, shadows and rails.
            val columns = if (sample.density == LayoutDensity.TWO_LINE) 16 until original.width - 16 else 0 until original.width
            val counts = mutableMapOf<Int, Int>()
            val canvasColor = Color.Magenta.toArgb()
            for (x in columns) {
                for (y in 0 until original.height) {
                    val pixel = originalPixels[x, y]
                    if (pixel != canvasColor) counts[pixel] = (counts[pixel] ?: 0) + 1
                }
            }
            val backing = counts.maxBy { it.value }.key
            var sampleX = 0
            var sampleY = 0
            findPixel@ for (y in 0 until original.height) {
                for (x in columns) {
                    if (originalPixels[x, y] == backing) {
                        sampleX = x
                        sampleY = y
                        break@findPixel
                    }
                }
            }
            for (percent in listOf(37, 0, 100)) {
                compose.runOnIdle { opacity.value = percent }
                val pixels = canvas.captureToImage().asAndroidBitmap()
                val opaqueMention = sample.mention && sample.kind != MessageKind.ACTION && sample.density != LayoutDensity.TWO_LINE
                if (opaqueMention || percent == 100) {
                    assertTrue("$sample opacity=$percent preserves highlights or restores baseline", original.sameAs(pixels))
                } else {
                    val expected = Color(backing).copy(alpha = percent / 100f).compositeOver(Color.Magenta).toArgb()
                    val actual = pixels.getPixel(sampleX, sampleY)
                    for (shift in listOf(0, 8, 16, 24)) {
                        assertTrue("$sample opacity=$percent backing channel=$shift", kotlin.math.abs((actual ushr shift and 255) - (expected ushr shift and 255)) <= 2)
                    }
                    assertTrue("$sample opacity=$percent changes backing", !original.sameAs(pixels))
                }
                val body = compose.onNodeWithText("Reading", substring = true, useUnmergedTree = true)
                val layout = body.textLayout()
                val ink = layout.inkAt("Reading")
                assertEquals("$sample text never fades", 1f, ink.alpha, 0f)
                val canvasBounds = canvas.fetchSemanticsNode().boundsInRoot
                val bounds = body.fetchSemanticsNode().boundsInRoot
                val offset = layout.layoutInput.text.indexOf("Reading")
                val first = layout.getBoundingBox(offset)
                val last = layout.getBoundingBox(offset + "Reading".lastIndex)
                val left = (bounds.left - canvasBounds.left + first.left).toInt()
                val right = (bounds.left - canvasBounds.left + last.right).toInt()
                val top = (bounds.top - canvasBounds.top + first.top).toInt()
                val bottom = (bounds.top - canvasBounds.top + first.bottom).toInt()
                val width = right - left
                val height = bottom - top
                val hasOpaqueInk =
                    if (width > 0 && height > 0) {
                        val glyphPixels = IntArray(width * height)
                        pixels.getPixels(glyphPixels, 0, width, left, top, width, height)
                        val inkArgb = ink.toArgb()
                        glyphPixels.any { it == inkArgb }
                    } else {
                        false
                    }
                assertTrue("$sample opacity=$percent paints fully opaque glyphs", hasOpaqueInk)
            }
        }
    }

    @Test
    fun opacityLeavesQuotedReplyOpaqueAcrossEveryLayout() {
        val density = mutableStateOf(LayoutDensity.COMFORTABLE)
        val opacity = mutableStateOf(100)
        compose.setContent {
            ContrastSample(
                density = density.value,
                reply = ReplyPreviewData("quoted", "Quoted reply"),
                messageBackgroundOpacityPercent = opacity.value,
                canvasColor = Color.Magenta,
            )
        }
        val quote = compose.onNodeWithText("Quoted reply", useUnmergedTree = true)
        for (layout in LayoutDensity.entries) {
            compose.runOnIdle {
                density.value = layout
                opacity.value = 100
            }
            val original = quote.captureToImage().asAndroidBitmap()
            for (percent in listOf(37, 0, 100)) {
                compose.runOnIdle { opacity.value = percent }
                assertTrue("$layout opacity=$percent quote does not fade", original.sameAs(quote.captureToImage().asAndroidBitmap()))
            }
        }
    }

    @Test
    fun opacityKeepsKnownCanvasBodyAndMetadataReadableInEveryLayoutAndKind() {
        val density = mutableStateOf(LayoutDensity.COMFORTABLE)
        val kind = mutableStateOf(MessageKind.PRIVMSG)
        val theme = mutableStateOf(ColorThemePreset.AYU_LIGHT)
        val opacity = mutableStateOf(100)
        compose.setContent {
            ContrastSample(
                density = density.value,
                kind = kind.value,
                theme = theme.value,
                messageBackgroundOpacityPercent = opacity.value,
                showSender = true,
                showTimestamp = true,
            )
        }
        for (preset in listOf(ColorThemePreset.AYU_LIGHT, ColorThemePreset.AYU_DARK)) {
            for (layout in LayoutDensity.entries) {
                for (messageKind in listOf(MessageKind.PRIVMSG, MessageKind.NOTICE, MessageKind.ACTION)) {
                    for (percent in listOf(0, 37, 100)) {
                        compose.runOnIdle {
                            theme.value = preset
                            density.value = layout
                            kind.value = messageKind
                            opacity.value = percent
                        }
                        val label = "$preset $layout $messageKind opacity=$percent"
                        assertPaintedTextContrast(label, compose.onNodeWithText("Reading", substring = true, useUnmergedTree = true))
                        assertPaintedTextContrast(label, compose.onNodeWithText(TIME, useUnmergedTree = true), 4.5)
                    }
                }
            }
        }
    }

    @Test
    fun messageBackgroundOpacityKeepsLightAndDarkBodyInkReadableAtZeroAndLowAlpha() {
        val theme = mutableStateOf(ColorThemePreset.AYU_LIGHT)
        val density = mutableStateOf(LayoutDensity.COMPACT)
        val opacity = mutableStateOf(0)
        compose.setContent {
            ContrastSample(
                theme = theme.value,
                density = density.value,
                nicknameBackgroundsEnabled = false,
                messageBackgroundOpacityPercent = opacity.value,
                showSender = true,
                showTimestamp = true,
            )
        }
        for (preset in listOf(ColorThemePreset.AYU_LIGHT, ColorThemePreset.AYU_DARK)) {
            for (layout in listOf(LayoutDensity.COMPACT, LayoutDensity.TWO_LINE)) {
                for (percent in listOf(0, 10, 37, 100)) {
                    compose.runOnIdle {
                        theme.value = preset
                        density.value = layout
                        opacity.value = percent
                    }
                    val label = "$preset $layout opacity=$percent"
                    val canvas = compose.onNodeWithTag("contrast_sample")
                    val image = canvas.captureToImage()
                    val pixels = image.toPixelMap()
                    val canvasBounds = canvas.fetchSemanticsNode().boundsInRoot
                    val row = compose.onNodeWithTag("contrast_message", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
                    val x = if (layout == LayoutDensity.TWO_LINE) pixels.width / 2 else 8
                    val fill = pixels[x, (row.top - canvasBounds.top).toInt() + 2]
                    val expectedFill = requireNotNull(fixedThemeScheme(preset, adjustPaletteReadability = true)).background.toArgb()
                    val actualFill = fill.toArgb()
                    for (channel in 0..3) {
                        val shift = channel * 8
                        assertTrue(
                            "$label must retain its actual theme canvas",
                            kotlin.math.abs(((expectedFill ushr shift) and 0xff) - ((actualFill ushr shift) and 0xff)) <= 1,
                        )
                    }
                    val body = compose.onNodeWithText("Reading", substring = true, useUnmergedTree = true)
                    val text = body.textLayout()
                    val ink = text.inkAt("Reading")
                    assertTrue(
                        "$label must use dark ink on the light canvas and light ink on the dark canvas",
                        if (preset == ColorThemePreset.AYU_LIGHT) ink.luminance() < 0.5f else ink.luminance() > 0.5f,
                    )
                    // Native 8-bit alpha compositing may shift the canvas by one channel step.
                    assertPaintedTextContrast(label, body, minimumTarget = MESSAGE_TEXT_CONTRAST - 0.1)
                    val textBounds = body.fetchSemanticsNode().boundsInRoot
                    val offset = text.layoutInput.text.indexOf("Reading")
                    val first = text.getBoundingBox(offset)
                    val last = text.getBoundingBox(offset + "Reading".lastIndex)
                    val left = (textBounds.left - canvasBounds.left + first.left).toInt()
                    val right = (textBounds.left - canvasBounds.left + last.right).toInt()
                    val top = (textBounds.top - canvasBounds.top + first.top).toInt()
                    val bottom = (textBounds.top - canvasBounds.top + first.bottom).toInt()
                    val paintedContrast = (left until right).maxOf { x -> (top until bottom).maxOf { y -> contrastRatio(pixels[x, y], fill) } }
                    assertTrue("$label actual body glyph contrast=$paintedContrast", paintedContrast >= MESSAGE_TEXT_CONTRAST - 0.2)
                }
            }
        }
    }

    @Test
    fun rowsPreserveInkWhileOnlyNormalTwoLineFillLetsWallpaperThrough() = assertRowsPreserveInkAndWallpaper(true)

    @Test
    fun nicknameBackgroundsOffPreservesInkAndWallpaperContrast() = assertRowsPreserveInkAndWallpaper(false)

    private fun assertRowsPreserveInkAndWallpaper(nicknameBackgroundsEnabled: Boolean) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = CustomWallpaperStore(context)
        val source = File.createTempFile("wallpaper-contrast", ".png", context.cacheDir)
        val bitmap = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.MAGENTA) }
        try {
            source.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        } finally {
            bitmap.recycle()
        }
        val image = runBlocking { store.import(Uri.fromFile(source)).getOrThrow() }
        val density = mutableStateOf(LayoutDensity.COMPACT)
        val role = mutableStateOf(Triple(MessageKind.PRIVMSG, false, false))
        val intensity = mutableStateOf(100)
        val localImage = mutableStateOf<String?>(null)
        compose.setContent {
            ContrastSample(
                density = density.value,
                kind = role.value.first,
                isSelf = role.value.second,
                hasMention = role.value.third,
                showSender = true,
                showTimestamp = true,
                wallpaperIntensity = intensity.value,
                wallpaperImage = localImage.value,
                nicknameBackgroundsEnabled = nicknameBackgroundsEnabled,
            )
        }
        try {
            for (name in listOf(null, image)) {
                compose.runOnIdle { localImage.value = name }
                for (layout in listOf(LayoutDensity.COMPACT, LayoutDensity.TWO_LINE)) {
                    for (
                    messageRole in
                    listOf(
                        Triple(MessageKind.PRIVMSG, false, false),
                        Triple(MessageKind.PRIVMSG, true, false),
                        Triple(MessageKind.PRIVMSG, false, true),
                        Triple(MessageKind.ACTION, false, false),
                    )
                    ) {
                        val (messageKind, self, mention) = messageRole
                        val label = "$layout $messageKind self=$self mention=$mention"
                        compose.runOnIdle {
                            density.value = layout
                            role.value = messageRole
                            intensity.value = 100
                        }
                        val sample = compose.onNodeWithTag("contrast_sample")
                        val sampleBounds = sample.fetchSemanticsNode().boundsInRoot
                        val row = compose.onNodeWithTag("contrast_message", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
                        val top = (row.top - sampleBounds.top).toInt()
                        val bottom = (row.bottom - sampleBounds.top).toInt()
                        compose.waitUntil(timeoutMillis = 5_000) {
                            val pixels = sample.captureToImage().toPixelMap()
                            if (name == null) {
                                (0 until pixels.width).any { x ->
                                    (0 until top - 8).any { y -> pixels[x, y].luminance() < 0.5f }
                                }
                            } else {
                                pixels[pixels.width / 2, 8] == Color.Magenta
                            }
                        }
                        val fullImage = sample.captureToImage()
                        val fullInk = fullImage.toPixelMap()
                        // Arbitrary wallpaper has no 7:1 guarantee; this fixture must still paint
                        // readable, full-opacity glyphs rather than fading the message content.
                        assertPaintedTextContrast("$label wallpaper=100", compose.onNodeWithText("Reading", substring = true, useUnmergedTree = true), minimumTarget = 4.5)
                        compose.runOnIdle { intensity.value = 0 }
                        val noImage = sample.captureToImage()
                        val noInk = noImage.toPixelMap()
                        assertPaintedTextContrast("$label known theme canvas", compose.onNodeWithText("Reading", substring = true, useUnmergedTree = true))
                        if (layout == LayoutDensity.TWO_LINE && (nicknameBackgroundsEnabled || messageKind == MessageKind.ACTION)) {
                            val x = fullInk.width / 2
                            assertTrue(
                                "$label must let wallpaper contribute to the row fill",
                                (top + 2 until bottom - 2).any { y -> noInk[x, y] != fullInk[x, y] },
                            )
                            if (name != null) {
                                val fill = fullInk[x, top + 2]
                                assertTrue("$label must retain more tint than wallpaper", contrastRatio(fill, noInk[x, top + 2]) < contrastRatio(fill, Color.Magenta))
                            }
                            for (word in listOf("Reading", "alice", TIME)) {
                                val node = compose.onNodeWithText(word, substring = word != TIME, useUnmergedTree = true)
                                val textBounds = node.fetchSemanticsNode().boundsInRoot
                                val text = node.textLayout()
                                val ink = Color(text.inkAt(word).toArgb())
                                val offset = text.layoutInput.text.indexOf(word)
                                val first = text.getBoundingBox(offset)
                                val last = text.getBoundingBox(offset + word.length - 1)
                                val left = (textBounds.left - sampleBounds.left + first.left).toInt()
                                val right = (textBounds.left - sampleBounds.left + last.right).toInt()
                                val textTop = (textBounds.top - sampleBounds.top + first.top).toInt()
                                val textBottom = (textBounds.top - sampleBounds.top + first.bottom).toInt()
                                assertTrue(
                                    "$label $word must paint full-opacity ink independently of wallpaper",
                                    (left until right).any { x ->
                                        (textTop until textBottom).any { y ->
                                            fullInk[x, y] == ink && noInk[x, y] == ink
                                        }
                                    },
                                )
                            }
                        } else {
                            // Two-line's rounded endcaps expose wallpaper outside the painted backing.
                            val inset = if (layout == LayoutDensity.TWO_LINE) 16 else 8
                            for (x in inset until fullInk.width - inset) {
                                for (y in top + 2 until bottom - 2) {
                                    assertEquals("$label wallpaper leaked under row at $x,$y", noInk[x, y], fullInk[x, y])
                                }
                            }
                        }
                        assertTrue(
                            "$label must leave full-intensity wallpaper visible outside the row",
                            (0 until fullInk.width).any { x -> (0 until top - 8).any { y -> noInk[x, y] != fullInk[x, y] } },
                        )
                    }
                }
            }
        } finally {
            runBlocking { store.delete(image) }
            source.delete()
        }
    }

    @Test
    fun midToneTwoLineFillStaysOpaqueWhenWallpaperWouldDefeatReadingContrast() {
        val intensity = mutableStateOf(0)
        compose.setContent {
            ContrastSample(
                density = LayoutDensity.TWO_LINE,
                background = Color.Gray,
                showSender = true,
                showTimestamp = true,
                wallpaperIntensity = intensity.value,
            )
        }
        val sample = compose.onNodeWithTag("contrast_sample")
        val sampleBounds = sample.fetchSemanticsNode().boundsInRoot
        val row = compose.onNodeWithTag("contrast_message", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val top = (row.top - sampleBounds.top).toInt()
        val bottom = (row.bottom - sampleBounds.top).toInt()
        val plain = sample.captureToImage().toPixelMap()
        compose.runOnIdle { intensity.value = 100 }
        compose.waitUntil(timeoutMillis = 5_000) {
            val pixels = sample.captureToImage().toPixelMap()
            (0 until pixels.width).any { x -> (0 until top - 8).any { y -> pixels[x, y] != plain[x, y] } }
        }
        val wallpaper = sample.captureToImage().toPixelMap()
        for (x in 16 until wallpaper.width - 16) {
            for (y in top + 2 until bottom - 2) {
                assertEquals("mid-tone fallback must keep wallpaper outside the row at $x,$y", plain[x, y], wallpaper[x, y])
            }
        }
        val fill = wallpaper[wallpaper.width / 2, top + 2]
        assertTrue("fixture must exercise a mid-tone fill without an attainable 7:1 ink", maxOf(contrastRatio(Color.Black, fill), contrastRatio(Color.White, fill)) < MESSAGE_TEXT_CONTRAST)
        for (word in listOf("Reading", "alice", TIME)) {
            assertPaintedTextContrast("mid-tone fallback $word", compose.onNodeWithText(word, substring = word != TIME, useUnmergedTree = true), 4.5)
        }
    }

    @Test
    fun dimmedMessagesPaintReadableSubduedInkAcrossEveryDensityKindSenderAndMetadata() {
        val density = mutableStateOf(LayoutDensity.COMFORTABLE)
        val kind = mutableStateOf(MessageKind.PRIVMSG)
        val dimmed = mutableStateOf(false)
        val intensity = mutableStateOf(100)
        compose.setContent {
            ContrastSample(density = density.value, kind = kind.value, dimmed = dimmed.value, showSender = true, showTimestamp = true, wallpaperIntensity = intensity.value)
        }
        for (layout in LayoutDensity.entries) {
            for (messageKind in listOf(MessageKind.PRIVMSG, MessageKind.NOTICE, MessageKind.ACTION)) {
                compose.runOnIdle {
                    density.value = layout
                    kind.value = messageKind
                    dimmed.value = false
                    intensity.value = 100
                }
                val normal = compose.onNodeWithTag("contrast_sample").captureToImage().asAndroidBitmap()
                compose.runOnIdle { dimmed.value = true }
                val sample = compose.onNodeWithTag("contrast_sample")
                val subduedImage = sample.captureToImage()
                val subdued = subduedImage.asAndroidBitmap()
                assertFalse("$layout $messageKind must change its painted palette", normal.sameAs(subdued))
                assertPaintedTextContrast("$layout $messageKind dimmed body", compose.onNodeWithText("Reading", substring = true, useUnmergedTree = true), 4.5)
                val sender = compose.onNodeWithText("alice", substring = messageKind == MessageKind.ACTION || layout == LayoutDensity.COMPACT, useUnmergedTree = true)
                assertPaintedTextContrast("$layout $messageKind dimmed sender", sender, 4.5)
                assertPaintedTextContrast("$layout $messageKind dimmed timestamp", compose.onNodeWithText(TIME, useUnmergedTree = true), 4.5)
                if (layout == LayoutDensity.TWO_LINE) {
                    compose.runOnIdle { intensity.value = 0 }
                    val noWallpaper = sample.captureToImage().toPixelMap()
                    val wallpaper = subduedImage.toPixelMap()
                    val sampleBounds = sample.fetchSemanticsNode().boundsInRoot
                    val row = compose.onNodeWithTag("contrast_message", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
                    val inset = with(compose.density) { kotlin.math.ceil(16.dp.toPx()).toInt() }
                    for (x in (row.left - sampleBounds.left + inset).toInt() until (row.right - sampleBounds.left - inset).toInt()) {
                        for (y in (row.top - sampleBounds.top + 2).toInt() until (row.bottom - sampleBounds.top - 2).toInt()) {
                            assertEquals("$layout $messageKind Dimmed must keep its opaque canvas at $x,$y", noWallpaper[x, y], wallpaper[x, y])
                        }
                    }
                }
            }
        }
    }

    @Test
    fun dimmedStandaloneAudioPaintsItsOwnOpaqueReadableSurfaceAndPreservesPlayAction() {
        val dimmed = mutableStateOf(false)
        compose.setContent { ContrastSample(dimmed = dimmed.value, audio = true, showTimestamp = true, wallpaperIntensity = 100) }
        val normal = compose.onNodeWithTag("audio_player_surface", useUnmergedTree = true).captureToImage().asAndroidBitmap()
        compose.runOnIdle { dimmed.value = true }
        val subdued = compose.onNodeWithTag("audio_player_surface", useUnmergedTree = true).captureToImage().asAndroidBitmap()
        assertFalse(normal.sameAs(subdued))
        assertPaintedTextContrast("dimmed standalone audio title", compose.onNodeWithText("Reading audio", useUnmergedTree = true), 4.5)
        assertPaintedTextContrast("dimmed standalone audio timestamp", compose.onNodeWithText(TIME, useUnmergedTree = true), 4.5)
        compose.onNodeWithContentDescription("Download and play audio").assertIsDisplayed().performClick()
    }

    @Composable
    private fun BlurSample(
        density: LayoutDensity,
        kind: MessageKind,
        nicknameBackgrounds: Boolean,
        opacity: Int,
        blur: Int,
        showSender: Boolean = true,
        isSelf: Boolean = false,
        frame: () -> Float = { 0f },
        invertWallpaper: () -> Boolean = { false },
        translation: () -> Offset = { Offset.Zero },
        scrolling: ScrollState? = null,
        mention: Boolean = false,
        reply: ReplyPreviewData? = null,
        audio: Boolean = false,
        showMessage: Boolean = true,
        effectsEnabled: Boolean = true,
        readableBacking: Boolean = false,
        viewportHeight: Int = 260,
        content: (@Composable () -> Unit)? = null,
    ) {
        MotdTheme(
            dynamicColor = false,
            themePreset = ColorThemePreset.AYU_LIGHT,
            layoutDensity = density,
            avatarStyle = AvatarStyle.MONOGRAM,
            nicknameBackgroundsEnabled = nicknameBackgrounds,
            messageBackgroundOpacityPercent = opacity,
            messageBackgroundBlur = blur,
            chatShadowsEnabled = false,
            surfaceEffects = SurfaceEffects(enabled = effectsEnabled),
        ) {
            val backdrop = rememberMessageWallpaperBackdrop(blur)
            Box(
                Modifier
                    .width(380.dp)
                    .height(viewportHeight.dp)
                    .background(Color.Magenta)
                    .testTag("blur_sample"),
            ) {
                Canvas(Modifier.matchParentSize().recordMessageWallpaper(backdrop, Color.Magenta)) {
                    val phase = frame()
                    val inverted = invertWallpaper()
                    for (x in -1..12) {
                        for (y in -1..9) {
                            drawRect(
                                if (((x + y) % 2 == 0) != inverted) Color.White else Color.Black,
                                topLeft = Offset(x * 32f + phase, y * 32f + phase),
                                size = Size(32f, 32f),
                            )
                        }
                    }
                }
                CompositionLocalProvider(
                    LocalMessageWallpaperBackdrop provides backdrop,
                    LocalWallpaperNeedsReadableBacking provides readableBacking,
                ) {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .clipToBounds()
                            .let { if (scrolling == null) it else it.verticalScroll(scrolling) }
                            .graphicsLayer {
                                translationX = translation().x
                                translationY = translation().y
                            },
                    ) {
                        Spacer(Modifier.height(80.dp))
                        content?.invoke()
                        if (showMessage) {
                            MessageBubble(
                                sender = "alice",
                                text = "Reading wallpaper with crisp text",
                                timeMs = 0,
                                formattedTime = TIME,
                                isSelf = isSelf,
                                kind = kind,
                                showSender = showSender,
                                hasMention = mention,
                                reply = reply,
                                modifier = Modifier.fillMaxWidth(),
                                containerModifier = Modifier.testTag("blur_backing"),
                            )
                        }
                        if (audio) {
                            AudioAttachmentPlayers(
                                attachments = listOf(AudioAttachment(url = "https://blur-preview.invalid/voice.ogg", title = "Audio clip", voice = !showMessage, durationMs = 42_000)),
                                playbackState = AudioPlaybackState(),
                                networkId = null,
                                isSelf = isSelf,
                                onToggle = { _, _ -> },
                                onSeek = { _, _ -> },
                            )
                        }
                        Spacer(Modifier.height(400.dp))
                    }
                }
            }
        }
    }

    @Composable
    private fun ContrastSample(
        isSelf: Boolean = false,
        kind: MessageKind = MessageKind.PRIVMSG,
        hasMention: Boolean = false,
        density: LayoutDensity = LayoutDensity.COMFORTABLE,
        theme: ColorThemePreset = ColorThemePreset.AYU_LIGHT,
        wallpaperIntensity: Int? = null,
        wallpaperImage: String? = null,
        reply: ReplyPreviewData? = null,
        dimmed: Boolean = false,
        showSender: Boolean = false,
        showTimestamp: Boolean = false,
        audio: Boolean = false,
        background: Color? = null,
        nicknameBackgroundsEnabled: Boolean = true,
        messageBackgroundOpacityPercent: Int = 100,
        canvasColor: Color? = null,
        nickColorsEnabled: Boolean = true,
        senderIsFriend: Boolean = false,
        avatarStyle: AvatarStyle = AvatarStyle.NONE,
    ) {
        MotdTheme(
            dynamicColor = false,
            adjustPaletteReadability = true,
            themePreset = theme,
            layoutDensity = density,
            avatarStyle = avatarStyle,
            timestampConfig = TimestampConfig(show = showTimestamp),
            nicknameBackgroundsEnabled = nicknameBackgroundsEnabled,
            messageBackgroundOpacityPercent = messageBackgroundOpacityPercent,
            nickColorsEnabled = nickColorsEnabled,
        ) {
            val scheme = MaterialTheme.colorScheme
            MaterialTheme(colorScheme = if (background == null) scheme else scheme.copy(background = background)) {
                Box(
                    Modifier
                        .width(380.dp)
                        .height(360.dp)
                        .background(canvasColor ?: MaterialTheme.colorScheme.background)
                        .testTag("contrast_sample"),
                ) {
                    wallpaperIntensity?.let {
                        ChatWallpaperBackground(resolveWallpaper(AppearanceConfig(wallpaper = WallpaperSelection(ChatWallpaperPreset.PATTERN, it, wallpaperImage))))
                    }
                    Column(Modifier.padding(top = 96.dp)) {
                        if (audio) {
                            AudioAttachmentPlayers(
                                attachments = listOf(AudioAttachment(url = "https://files.example/audio.ogg", title = "Reading audio", durationMs = 60_000)),
                                playbackState = AudioPlaybackState(),
                                networkId = null,
                                isSelf = false,
                                dimmed = dimmed,
                                formattedTime = TIME,
                                onToggle = { _, _ -> },
                                onSeek = { _, _ -> },
                            )
                        } else {
                            MessageBubble(
                                sender = "alice",
                                text = "Reading https://example.com @bob \u000315grey\u000f `code  `",
                                timeMs = 0,
                                formattedTime = TIME,
                                isSelf = isSelf,
                                kind = kind,
                                showSender = showSender,
                                hasMention = hasMention,
                                dimmed = dimmed,
                                senderIsFriend = senderIsFriend,
                                knownNicks = setOf("bob"),
                                reply = reply,
                                modifier = Modifier.testTag("contrast_message"),
                            )
                        }
                    }
                }
            }
        }
    }

    private fun assertPaintedTextContrast(
        label: String,
        node: SemanticsNodeInteraction,
        minimumTarget: Double = 7.0,
    ) {
        val layout = node.textLayout()
        val sample = compose.onNodeWithTag("contrast_sample")
        val sampleBounds = sample.fetchSemanticsNode().boundsInRoot
        val textBounds = node.fetchSemanticsNode().boundsInRoot
        val pixels = sample.captureToImage().toPixelMap()
        val container = pixels[(textBounds.left - sampleBounds.left - 3).toInt(), (textBounds.top - sampleBounds.top + 3).toInt()]
        for (word in listOf("Reading", "https://", "@bob", "grey", "code", "Quoted", "alice", TIME)) {
            val offset = layout.layoutInput.text.indexOf(word)
            if (offset < 0) continue
            var ink = layout.layoutInput.style.color
            var fill = container
            layout.layoutInput.text.spanStyles.filter { offset in it.start until it.end }.forEach { span ->
                if (span.item.color != Color.Unspecified) ink = span.item.color
                if (span.item.background != Color.Unspecified) {
                    // Sample the painted inline-code backdrop on its trailing space, away from glyphs.
                    val space = layout.getBoundingBox(offset + word.length)
                    fill =
                        pixels[
                            (textBounds.left - sampleBounds.left + space.center.x).toInt(),
                            (textBounds.top - sampleBounds.top + space.center.y).toInt(),
                        ]
                }
            }
            val attainable = maxOf(contrastRatio(Color.Black, fill), contrastRatio(Color.White, fill))
            val minimum = if (attainable >= minimumTarget) minimumTarget else 4.5
            assertTrue("$label $word ink=$ink fill=$fill contrast=${contrastRatio(ink, fill)}", contrastRatio(ink, fill) >= minimum - 0.05)
            if (minimumTarget == 4.5) {
                val glyph = layout.getBoundingBox(offset)
                val left = (textBounds.left - sampleBounds.left + glyph.left).toInt().coerceIn(0, pixels.width - 1)
                val right = (textBounds.left - sampleBounds.left + glyph.right).toInt().coerceIn(left + 1, pixels.width)
                val top = (textBounds.top - sampleBounds.top + glyph.top).toInt().coerceIn(0, pixels.height - 1)
                val bottom = (textBounds.top - sampleBounds.top + glyph.bottom).toInt().coerceIn(top + 1, pixels.height)
                val paintedContrast = (left until right).maxOf { x -> (top until bottom).maxOf { y -> contrastRatio(pixels[x, y], fill) } }
                assertTrue("$label $word actual glyph contrast=$paintedContrast", paintedContrast >= 4.5 - 0.2)
            }
        }
    }

    @Composable
    private fun Sample(
        sender: String = NICK,
        isSelf: Boolean = true,
        showSender: Boolean = true,
        showTime: Boolean = true,
        width: Dp = 380.dp,
        density: LayoutDensity = LayoutDensity.COMFORTABLE,
        kind: MessageKind = MessageKind.PRIVMSG,
        shadows: Boolean = true,
        reactions: List<ReactionChip> = emptyList(),
        onSenderClick: (() -> Unit)? = null,
        senderIsFriend: Boolean = false,
        avatarStyle: AvatarStyle = AvatarStyle.IRC_SPRITE,
        failed: Boolean = false,
        sentBubbleColor: ComfortableBubbleColor = ComfortableBubbleColor(),
        receivedBubbleColor: ComfortableBubbleColor = ComfortableBubbleColor(),
        adjustPaletteReadability: Boolean = false,
        body: String = BODY,
    ) {
        MotdTheme(
            dynamicColor = false,
            adjustPaletteReadability = adjustPaletteReadability,
            themePreset = ColorThemePreset.LIGHT,
            layoutDensity = density,
            avatarStyle = avatarStyle,
            chatShadowsEnabled = shadows,
            sentBubbleColor = sentBubbleColor,
            receivedBubbleColor = receivedBubbleColor,
            timestampConfig = TimestampConfig(show = showTime),
        ) {
            Surface(Modifier.width(width).testTag("sample")) {
                MessageBubble(
                    sender = sender,
                    text = body,
                    timeMs = 0,
                    formattedTime = TIME,
                    isSelf = isSelf,
                    kind = kind,
                    showSender = showSender,
                    reactions = reactions,
                    onSenderClick = onSenderClick,
                    senderIsFriend = senderIsFriend,
                    failed = failed,
                )
            }
        }
    }

    private fun TextLayoutResult.inkAt(word: String): Color {
        val offset = layoutInput.text.indexOf(word)
        assertTrue("Missing $word in ${layoutInput.text}", offset >= 0)
        return layoutInput.text.spanStyles
            .filter { offset in it.start until it.end && it.item.color != Color.Unspecified }
            .fold(layoutInput.style.color) { _, span -> span.item.color }
    }

    private fun sent() = compose.onNodeWithContentDescription(RuntimeEnvironment.getApplication().getString(R.string.chat_sent), useUnmergedTree = true)

    private fun SemanticsNodeInteraction.textLayout(): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        return results.single()
    }

    private companion object {
        const val NICK = "trev-before-rename"
        const val LONG_NICK = "trev-before-rename-with-a-very-long-stored-nickname"
        const val BODY = "That sounds good to me."
        const val TIME = "14:32"
    }
}

internal fun TextLayoutResult.nickChipRects(
    start: Int,
    end: Int,
): List<Rect> =
    layoutInput.placeholders.zip(placeholderRects).mapNotNull { (range, rect) ->
        rect.takeIf { range.start < end && range.end > start }
    }

private fun fittedNickInkPixel(
    pixel: Int,
    backing: Int,
    ink: Int,
    outside: Int? = null,
): Boolean {
    val red = android.graphics.Color.red(ink) - android.graphics.Color.red(backing)
    val green = android.graphics.Color.green(ink) - android.graphics.Color.green(backing)
    val blue = android.graphics.Color.blue(ink) - android.graphics.Color.blue(backing)
    val pixelRed = android.graphics.Color.red(pixel) - android.graphics.Color.red(backing)
    val pixelGreen = android.graphics.Color.green(pixel) - android.graphics.Color.green(backing)
    val pixelBlue = android.graphics.Color.blue(pixel) - android.graphics.Color.blue(backing)
    val distance = red * red + green * green + blue * blue
    if (distance == 0) return false
    val coverage = (pixelRed * red + pixelGreen * green + pixelBlue * blue).toFloat() / distance
    if (coverage !in 0.5f..1f ||
        kotlin.math.abs(pixelRed - coverage * red) > 1f ||
        kotlin.math.abs(pixelGreen - coverage * green) > 1f ||
        kotlin.math.abs(pixelBlue - coverage * blue) > 1f
    ) {
        return false
    }
    if (outside == null) return true

    val outsideRed = android.graphics.Color.red(outside) - android.graphics.Color.red(backing)
    val outsideGreen = android.graphics.Color.green(outside) - android.graphics.Color.green(backing)
    val outsideBlue = android.graphics.Color.blue(outside) - android.graphics.Color.blue(backing)
    val outsideDistance = outsideRed * outsideRed + outsideGreen * outsideGreen + outsideBlue * outsideBlue
    if (outsideDistance == 0) return true
    val outsideCoverage =
        ((pixelRed * outsideRed + pixelGreen * outsideGreen + pixelBlue * outsideBlue).toFloat() / outsideDistance).coerceIn(0f, 1f)
    val inkError =
        (pixelRed - coverage * red).let { it * it } +
            (pixelGreen - coverage * green).let { it * it } +
            (pixelBlue - coverage * blue).let { it * it }
    val outsideError =
        (pixelRed - outsideCoverage * outsideRed).let { it * it } +
            (pixelGreen - outsideCoverage * outsideGreen).let { it * it } +
            (pixelBlue - outsideCoverage * outsideBlue).let { it * it }
    return inkError < outsideError
}

private class ArgbPixels(
    bitmap: Bitmap,
) {
    val width = bitmap.width
    val height = bitmap.height
    private val pixels = IntArray(width * height).also { bitmap.getPixels(it, 0, width, 0, 0, width, height) }

    operator fun get(
        x: Int,
        y: Int,
    ): Int = pixels[y * width + x]

    inline fun dominantColor(
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        include: (Int) -> Boolean = { true },
    ): Int {
        val counts = mutableMapOf<Int, Int>()
        for (y in top until bottom) {
            for (x in left until right) {
                val pixel = this[x, y]
                if (include(pixel)) counts[pixel] = (counts[pixel] ?: 0) + 1
            }
        }
        return counts.maxBy { it.value }.key
    }
}

internal fun assertRoundedNickChip(
    bitmap: Bitmap,
    text: TextLayoutResult,
    start: Int,
    end: Int,
    fill: Color? = null,
    label: String,
) = assertRoundedNickChip(ArgbPixels(bitmap), text, start, end, fill, label)

private fun assertRoundedNickChip(
    pixels: ArgbPixels,
    text: TextLayoutResult,
    start: Int,
    end: Int,
    fill: Color?,
    label: String,
) {
    val rectangles = text.nickChipRects(start, end)
    assertTrue("$label reserves actual atomic nickname placeholders", rectangles.isNotEmpty())
    val ranges = text.layoutInput.placeholders.filter { it.start < end && it.end > start }
    assertEquals("$label placeholder ranges preserve every literal nickname character", end - start, ranges.sumOf { minOf(end, it.end) - maxOf(start, it.start) })
    val ink =
        text.layoutInput.text.spanStyles
            .filter { start in it.start until it.end && it.item.color != Color.Unspecified }
            .fold(text.layoutInput.style.color) { _, span -> span.item.color }
            .toArgb()

    for ((line, box) in rectangles.withIndex()) {
        val left =
            kotlin.math
                .ceil(box.left)
                .toInt()
                .coerceAtLeast(0)
        val right = box.right.toInt().coerceAtMost(pixels.width)
        val top =
            kotlin.math
                .ceil(box.top)
                .toInt()
                .coerceAtLeast(0)
        val bottom = box.bottom.toInt().coerceAtMost(pixels.height)
        val background = pixels[left, top]
        val chip = fill?.toArgb() ?: pixels.dominantColor(left, top, right, bottom) { it != background && it != ink }
        assertTrue("$label retains readable fitted ink", contrastRatio(Color(ink), Color(chip)) >= 4.5)
        var painted = 0
        var x0 = right
        var x1 = left - 1
        var y0 = bottom
        var y1 = top - 1
        var inkLeft = right
        var inkRight = left - 1
        for (y in top until bottom) {
            for (x in left until right) {
                val pixel = pixels[x, y]
                if (pixel == chip) {
                    painted++
                    x0 = minOf(x0, x)
                    x1 = maxOf(x1, x)
                    y0 = minOf(y0, y)
                    y1 = y
                }
                if (fittedNickInkPixel(pixel, chip, ink, outside = background)) {
                    inkLeft = minOf(inkLeft, x)
                    inkRight = maxOf(inkRight, x)
                }
            }
        }
        assertTrue("$label line $line paints nickname fill", painted > 3)
        assertTrue("$label line $line contains measured nickname ink", inkLeft <= inkRight)
        assertTrue("$label fragment $line has visible left interior padding: fill=$x0 ink=$inkLeft", inkLeft > x0)
        assertTrue("$label fragment $line has visible right interior padding: ink=$inkRight fill=$x1", inkRight < x1)

        fun assertCorner(
            x: Int,
            y: Int,
        ) {
            assertTrue("$label line $line cuts out rounded corner ($x,$y)", pixels[x, y] != chip)
        }
        assertCorner(x0, y0)
        assertCorner(x1, y0)
        assertCorner(x0, y1)
        assertCorner(x1, y1)
    }
}

/** A private imported image exercises the real wallpaper loader/crop in both settings previews. */
internal fun withStripedMessageWallpaper(block: (WallpaperSelection) -> Unit) {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val store = CustomWallpaperStore(context)
    val source = File.createTempFile("message-blur-wallpaper", ".png", context.cacheDir)
    val bitmap = Bitmap.createBitmap(380, 640, Bitmap.Config.ARGB_8888)
    try {
        for (x in 0 until bitmap.width) {
            for (y in 0 until bitmap.height) {
                bitmap.setPixel(x, y, if ((x / 32 + y / 32) % 2 == 0) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
            }
        }
        source.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    } finally {
        bitmap.recycle()
    }
    val image = runBlocking { store.import(Uri.fromFile(source)).getOrThrow() }
    try {
        block(WallpaperSelection(ChatWallpaperPreset.NONE, 100, image))
    } finally {
        runBlocking { store.delete(image) }
        source.delete()
    }
}
