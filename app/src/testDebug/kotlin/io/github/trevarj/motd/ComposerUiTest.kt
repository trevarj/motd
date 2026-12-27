package io.github.trevarj.motd

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Rect
import android.view.Window
import android.view.WindowManager
import android.view.inspector.WindowInspector
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ApplicationProvider
import io.github.trevarj.motd.data.prefs.ColorThemePreset
import io.github.trevarj.motd.data.prefs.ComfortableBubbleColor
import io.github.trevarj.motd.data.prefs.ComfortableBubbleColorRole
import io.github.trevarj.motd.data.prefs.ComposerStyle
import io.github.trevarj.motd.data.prefs.EffectSurface
import io.github.trevarj.motd.data.prefs.LayoutDensity
import io.github.trevarj.motd.data.prefs.PaletteColors
import io.github.trevarj.motd.data.prefs.PaletteDocument
import io.github.trevarj.motd.data.prefs.PaletteMode
import io.github.trevarj.motd.data.prefs.SurfaceEffect
import io.github.trevarj.motd.data.prefs.SurfaceEffects
import io.github.trevarj.motd.data.prefs.UiCornerStyle
import io.github.trevarj.motd.data.prefs.UiIconSet
import io.github.trevarj.motd.irc.format.IRC_BOLD
import io.github.trevarj.motd.irc.format.IRC_COLOR
import io.github.trevarj.motd.irc.format.IRC_HEX_COLOR
import io.github.trevarj.motd.irc.format.IRC_RESET
import io.github.trevarj.motd.irc.format.IrcColor
import io.github.trevarj.motd.irc.format.IrcTextStyle
import io.github.trevarj.motd.irc.format.parseIrcFormatting
import io.github.trevarj.motd.ui.chat.VoiceRecordingUi
import io.github.trevarj.motd.ui.chat.assertEmojiCategoryVisible
import io.github.trevarj.motd.ui.chat.emojiScrollPosition
import io.github.trevarj.motd.ui.chat.findEmoji
import io.github.trevarj.motd.ui.chat.pickEmojiVariant
import io.github.trevarj.motd.ui.chat.swipeEmojiBody
import io.github.trevarj.motd.ui.chat.tapEmojiCategory
import io.github.trevarj.motd.ui.components.AutocompletePanel
import io.github.trevarj.motd.ui.components.Composer
import io.github.trevarj.motd.ui.components.ComposerReply
import io.github.trevarj.motd.ui.components.MESSAGE_TEXT_CONTRAST
import io.github.trevarj.motd.ui.components.SurfaceBackdropPage
import io.github.trevarj.motd.ui.components.captureSurfaceBackdrop
import io.github.trevarj.motd.ui.components.composerContainerColor
import io.github.trevarj.motd.ui.components.rememberSurfaceBackdropSource
import io.github.trevarj.motd.ui.theme.MotdTheme
import io.github.trevarj.motd.ui.theme.contrastRatio
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowContentResolver
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowDisplay
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp")
class ComposerUiTest {
    @get:Rule(order = 1)
    val uiDispatcher = UiDispatcherResetRule()

    @get:Rule
    val compose: ComposeContentTestRule = createComposeRule()

    @Before
    fun attachClipboardProviderForThisSandbox() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val authority = "${context.packageName}.camera"
        val info = requireNotNull(context.packageManager.resolveContentProvider(authority, PackageManager.GET_META_DATA))
        // Real attachment refreshes FileProvider's static roots for Robolectric's per-test cache.
        val provider = FileProvider().apply { attachInfo(context, info) }
        ShadowContentResolver.registerProviderInternal(authority, provider)
    }

    @Test
    fun iconSetChangesComposerArtworkWithoutChangingTargetsOrActions() {
        val iconSet = mutableStateOf(UiIconSet.MATERIAL)
        var sends = 0
        compose.setContent {
            MotdTheme(dynamicColor = false, uiIconSet = iconSet.value) {
                CompositionLocalProvider(LocalRippleConfiguration provides null) {
                    Composer(
                        value = TextFieldValue("Draft"),
                        onValueChange = {},
                        onSend = { sends++ },
                        enabled = true,
                    )
                }
            }
        }
        val send = compose.onNodeWithTag("chat_composer_send").assertHasClickAction().assertIsEnabled()
        val tools = compose.onNodeWithTag("chat_composer_tools").assertHasClickAction()
        val sendBounds = send.fetchSemanticsNode().boundsInRoot
        val toolsBounds = tools.fetchSemanticsNode().boundsInRoot
        val materialSend = send.captureToImage().asAndroidBitmap()
        val materialTools = tools.captureToImage().asAndroidBitmap()
        compose.runOnIdle { iconSet.value = UiIconSet.LUCIDE }
        assertEquals(sendBounds, send.fetchSemanticsNode().boundsInRoot)
        assertEquals(toolsBounds, tools.fetchSemanticsNode().boundsInRoot)
        assertTrue("The production send button must use Lucide geometry", !materialSend.sameAs(send.captureToImage().asAndroidBitmap()))
        assertTrue("The production tool button must use Lucide geometry", !materialTools.sameAs(tools.captureToImage().asAndroidBitmap()))
        send.performClick()
        compose.runOnIdle {
            assertEquals(1, sends)
            iconSet.value = UiIconSet.MATERIAL
        }
        assertTrue(materialSend.sameAs(send.captureToImage().asAndroidBitmap()))
        assertTrue(materialTools.sameAs(tools.captureToImage().asAndroidBitmap()))
    }

    @Test
    fun sendInkIsCenteredForBothIconSetsInBothDirections() {
        val iconSet = mutableStateOf(UiIconSet.MATERIAL)
        val direction = mutableStateOf(LayoutDirection.Ltr)
        var inkColor = 0
        compose.setContent {
            MotdTheme(dynamicColor = false, uiIconSet = iconSet.value) {
                inkColor = MaterialTheme.colorScheme.onPrimary.toArgb()
                CompositionLocalProvider(LocalLayoutDirection provides direction.value) {
                    Composer(value = TextFieldValue("Draft"), onValueChange = {}, onSend = {}, enabled = true)
                }
            }
        }
        val send = compose.onNodeWithTag("chat_composer_send")
        val tolerance = with(compose.density) { 1.dp.toPx() }
        for (set in UiIconSet.entries) {
            for (layout in LayoutDirection.entries) {
                compose.runOnIdle {
                    iconSet.value = set
                    direction.value = layout
                }
                val image = send.captureToImage().asAndroidBitmap()
                val centerX = (image.width - 1) / 2f
                val centerY = (image.height - 1) / 2f
                val radius = minOf(image.width, image.height) / 3f
                var count = 0
                var xSum = 0
                var ySum = 0
                for (y in image.height / 6 until image.height * 5 / 6) {
                    for (x in image.width / 6 until image.width * 5 / 6) {
                        val dx = x - centerX
                        val dy = y - centerY
                        if (dx * dx + dy * dy >= radius * radius || image.getPixel(x, y) != inkColor) continue
                        count++
                        xSum += x
                        ySum += y
                    }
                }
                assertTrue("$set $layout send ink is off-center horizontally", abs(xSum.toFloat() / count - centerX) <= tolerance)
                assertTrue("$set $layout send ink is off-center vertically", abs(ySum.toFloat() / count - centerY) <= tolerance)
            }
        }
    }

    @Test
    fun inputCornerPresetsClipEveryLayoutAndRestoreDefault() {
        val layout = mutableStateOf(LayoutDensity.COMFORTABLE)
        val composerStyle = mutableStateOf(ComposerStyle.COMFORTABLE)
        val corners = mutableStateOf(UiCornerStyle.DEFAULT)
        val draft = mutableStateOf(TextFieldValue("Draft"))
        // Explicit translucency exposes the Large field's mask over its same-color host.
        val fill = Color.Blue.copy(alpha = 0.5f)
        val backing = Color.White
        var pixelsPerDp = 1f
        var sends = 0
        compose.setContent {
            pixelsPerDp = LocalDensity.current.density
            MotdTheme(
                dynamicColor = false,
                layoutDensity = layout.value,
                inputCornerStyle = corners.value,
                receivedBubbleColor = ComfortableBubbleColor(ComfortableBubbleColorRole.CUSTOM, fill.toArgb()),
                surfaceEffects = SurfaceEffects(surfaces = mapOf(EffectSurface.INPUT_BAR to SurfaceEffect(50, 0))),
            ) {
                // Shape snapshots must not include transient interaction ink.
                CompositionLocalProvider(LocalRippleConfiguration provides null) {
                    Box(Modifier.fillMaxSize().background(backing), contentAlignment = Alignment.BottomCenter) {
                        key(layout.value, composerStyle.value) {
                            Composer(
                                value = draft.value,
                                onValueChange = {},
                                onSend = { sends++ },
                                enabled = true,
                                composerStyle = composerStyle.value,
                                ircFormattingEnabled = true,
                            )
                        }
                    }
                }
            }
        }

        for (density in LayoutDensity.entries) {
            for (style in ComposerStyle.entries) {
                compose.runOnIdle {
                    layout.value = density
                    composerStyle.value = style
                    draft.value = TextFieldValue("Draft")
                    corners.value = UiCornerStyle.DEFAULT
                }
                for (expanded in listOf(false, true)) {
                    if (expanded) {
                        compose.runOnIdle { draft.value = TextFieldValue("Draft\n".repeat(8)) }
                        if (style != ComposerStyle.LARGE) compose.onNodeWithTag("chat_composer_tools").performClick()
                        compose
                            .onNodeWithTag("chat_composer_format_expand")
                            .performScrollTo()
                            .assertIsDisplayed()
                            .performClick()
                        compose.onNodeWithTag("chat_composer_format_toolbar").assertIsDisplayed()
                    }
                    val pill = compose.onNodeWithTag("chat_composer_pill")
                    val field = compose.onNodeWithTag("chat_composer_field")
                    val send = compose.onNodeWithTag("chat_composer_send")
                    val pillBounds = pill.fetchSemanticsNode().boundsInRoot
                    val fieldBounds = field.fetchSemanticsNode().boundsInRoot
                    val sendBounds = send.fetchSemanticsNode().boundsInRoot
                    val baseline = pill.captureToImage().asAndroidBitmap()
                    val host = if (style == ComposerStyle.LARGE) fill.compositeOver(backing) else backing
                    val painted = fill.compositeOver(host)
                    for (preset in UiCornerStyle.entries + UiCornerStyle.DEFAULT) {
                        compose.runOnIdle { corners.value = preset }
                        val label = "$density $style expanded=$expanded $preset"
                        val image = pill.captureToImage().asAndroidBitmap()
                        val radius =
                            when (preset) {
                                UiCornerStyle.DEFAULT -> if (style == ComposerStyle.LARGE) 16 else 28
                                UiCornerStyle.SQUARE -> 0
                                UiCornerStyle.SOFT -> 8
                                UiCornerStyle.ROUNDED -> 28
                            }
                        val joined = expanded && style != ComposerStyle.LARGE
                        assertInputCornerPixels(image, radius * pixelsPerDp, painted, host, pixelsPerDp, label, joined)
                        assertEquals("$label pill bounds", pillBounds, pill.fetchSemanticsNode().boundsInRoot)
                        assertEquals("$label editor bounds", fieldBounds, field.fetchSemanticsNode().boundsInRoot)
                        assertEquals("$label send bounds", sendBounds, send.fetchSemanticsNode().boundsInRoot)
                        field.assertTextEquals(draft.value.text)
                        send.assertIsDisplayed().assertIsEnabled().assertHasClickAction()
                        assertTrue("$label send touch target", sendBounds.width >= 48 * pixelsPerDp - 0.5f && sendBounds.height >= 48 * pixelsPerDp - 0.5f)
                        assertTrue("$label editor does not overlap send", !fieldBounds.overlaps(sendBounds))
                        if (style != ComposerStyle.LARGE) {
                            val tools =
                                compose
                                    .onNodeWithTag("chat_composer_tools")
                                    .assertHasClickAction()
                                    .fetchSemanticsNode()
                                    .boundsInRoot
                            assertTrue("$label tools touch target", tools.width >= 48 * pixelsPerDp - 0.5f && tools.height >= 48 * pixelsPerDp - 0.5f)
                            assertTrue("$label tools do not overlap editor", !tools.overlaps(fieldBounds))
                            if (expanded) {
                                val toolbar = compose.onNodeWithTag("chat_composer_format_toolbar").fetchSemanticsNode().boundsInRoot
                                assertTrue("$label toolbar remains clear of the expanded editor", toolbar.bottom < pillBounds.top)
                                assertTrue("$label expanded surface exposes the full 28dp radius", pillBounds.height >= 56 * pixelsPerDp)
                            }
                        }
                        if (preset == UiCornerStyle.DEFAULT) assertTrue("$label restores baseline pixels", baseline.sameAs(image))
                    }
                }
                compose.onNodeWithTag("chat_composer_send").performClick()
            }
        }
        compose.runOnIdle { assertEquals(LayoutDensity.entries.size * ComposerStyle.entries.size, sends) }
    }

    @Test
    fun receivedChatColorPaintsTheComposerAcrossLayoutsAndStyles() {
        val selected = Color(0xFF123ABC)
        val density = mutableStateOf(LayoutDensity.COMFORTABLE)
        val style = mutableStateOf(ComposerStyle.COMFORTABLE)
        val received =
            mutableStateOf(
                ComfortableBubbleColor(ComfortableBubbleColorRole.CUSTOM, selected.toArgb()),
            )
        var defaultFill = Color.Unspecified
        compose.setContent {
            MotdTheme(
                layoutDensity = density.value,
                receivedBubbleColor = received.value,
            ) {
                defaultFill = MaterialTheme.colorScheme.secondaryContainer
                Composer(
                    value = TextFieldValue(),
                    onValueChange = {},
                    onSend = {},
                    enabled = true,
                    sendEnabled = false,
                    placeholder = "",
                    composerStyle = style.value,
                )
            }
        }

        LayoutDensity.entries.forEach { selectedDensity ->
            ComposerStyle.entries.forEach { selectedStyle ->
                compose.runOnIdle {
                    density.value = selectedDensity
                    style.value = selectedStyle
                }
                val image = compose.onNodeWithTag("chat_composer_pill").captureToImage().asAndroidBitmap()
                assertEquals(
                    "$selectedDensity $selectedStyle",
                    selected.toArgb(),
                    image.getPixel(image.width / 2, image.height / 2),
                )
            }
        }

        compose.runOnIdle { received.value = ComfortableBubbleColor() }
        val image = compose.onNodeWithTag("chat_composer_pill").captureToImage().asAndroidBitmap()
        assertEquals(defaultFill.toArgb(), image.getPixel(image.width / 2, image.height / 2))
        assertEquals(selected, composerContainerColor(selected, defaultFill))
        assertEquals(defaultFill, composerContainerColor(null, defaultFill))
    }

    @Test
    fun inputOpacityFitsDraftAndNicknameToTheirPaintedLayersWithoutADisabledSendDisc() {
        val style = mutableStateOf(ComposerStyle.COMFORTABLE)
        val effects = mutableStateOf(SurfaceEffects())
        var canvas = Color.Unspecified
        compose.setContent {
            MotdTheme(
                themePreset = ColorThemePreset.LIGHT,
                dynamicColor = false,
                surfaceEffects = effects.value,
                receivedBubbleColor = ComfortableBubbleColor(ComfortableBubbleColorRole.CUSTOM, Color.Black.toArgb()),
            ) {
                canvas = MaterialTheme.colorScheme.background
                val source = rememberSurfaceBackdropSource()
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                    Box(Modifier.matchParentSize().captureSurfaceBackdrop(source).background(canvas))
                    SurfaceBackdropPage(source) {
                        Composer(
                            value = TextFieldValue("Draft"),
                            onValueChange = {},
                            onSend = { error("Disabled") },
                            enabled = true,
                            sendEnabled = false,
                            composerStyle = style.value,
                            currentNick = "alice",
                        )
                    }
                }
            }
        }

        fun assertBacking(
            label: String,
            bitmap: Bitmap,
            expected: Color,
        ) {
            val actual = bitmap.getPixel(bitmap.width / 2, bitmap.height / 6)
            for (shift in 0..16 step 8) {
                val difference = (actual ushr shift and 255) - (expected.toArgb() ushr shift and 255)
                assertTrue("$label channel $shift differs by $difference", abs(difference) <= 2)
            }
        }

        for (layout in ComposerStyle.entries) {
            compose.runOnIdle { style.value = layout }
            val field = compose.onNodeWithTag("chat_composer_field")
            val bounds = field.fetchSemanticsNode().boundsInRoot
            for ((percent, enabled) in listOf(0 to true, 40 to true, 100 to true, 40 to false, 0 to false)) {
                compose.runOnIdle {
                    effects.value = SurfaceEffects(enabled, mapOf(EffectSurface.INPUT_BAR to SurfaceEffect(percent, 0)))
                }
                val label = "$layout $percent% enabled=$enabled"
                val tint = Color.Black.copy(alpha = if (!enabled && percent != 0) 1f else percent / 100f)
                val host = tint.compositeOver(canvas)
                val editor = if (layout == ComposerStyle.LARGE) tint.compositeOver(host) else host
                val target = minOf(MESSAGE_TEXT_CONTRAST, maxOf(contrastRatio(Color.Black, editor), contrastRatio(Color.White, editor)))
                assertTrue("$label draft", contrastRatio(composerTextLayout().layoutInput.style.color, editor) >= target - 0.00001)
                if (layout == ComposerStyle.COMPACT) {
                    val layouts = mutableListOf<TextLayoutResult>()
                    compose
                        .onNodeWithText("alice", useUnmergedTree = true)
                        .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
                    val nicknameInk =
                        layouts
                            .single()
                            .layoutInput.style.color
                    assertTrue("$label nickname", contrastRatio(nicknameInk, editor) >= target - 0.00001)
                }
                assertBacking("$label editor", compose.onNodeWithTag("chat_composer_pill").captureToImage().asAndroidBitmap(), editor)
                val send =
                    compose
                        .onNodeWithTag("chat_composer_send")
                        .assertIsNotEnabled()
                        .captureToImage()
                        .asAndroidBitmap()
                assertBacking("$label send", send, host)
                assertEquals("$label editor position", bounds, field.fetchSemanticsNode().boundsInRoot)
            }
        }
    }

    @Test
    fun authoredComposerInkAndNicknameStayExactUntilReadabilityIsEnabled() {
        val adjust = mutableStateOf(false)
        var fill = Color.Unspecified
        val colors =
            PaletteColors(
                primary = "#DDDDDD",
                secondary = "#DDDDDD",
                tertiary = "#DDDDDD",
                background = "#FFFFFF",
                surface = "#FFFFFF",
                surfaceContainer = "#FFFFFF",
                onBackground = "#EEEEEE",
                onSurface = "#EEEEEE",
                onSurfaceVariant = "#EEEEEE",
                outlineVariant = "#DDDDDD",
                nicknameColors = listOf("#EFEFEF"),
            )
        compose.setContent {
            MotdTheme(
                dynamicColor = false,
                customPalette = PaletteDocument("composer-authored", "Composer authored", 1, light = colors),
                paletteMode = PaletteMode.LIGHT,
                useThemeTextColors = true,
                adjustPaletteReadability = adjust.value,
            ) {
                fill = MaterialTheme.colorScheme.secondaryContainer
                Composer(
                    value = TextFieldValue("Draft"),
                    onValueChange = {},
                    onSend = {},
                    enabled = true,
                    composerStyle = ComposerStyle.COMPACT,
                    currentNick = "alice",
                )
            }
        }

        fun nickInk(): Color {
            val layouts = mutableListOf<TextLayoutResult>()
            compose
                .onNodeWithText("alice", useUnmergedTree = true)
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            return layouts
                .single()
                .layoutInput.style.color
        }
        assertEquals(Color(0xFFEEEEEE), composerTextLayout().layoutInput.style.color)
        assertEquals(Color(0xFFEFEFEF), nickInk())
        compose.runOnIdle { adjust.value = true }
        assertNotEquals(Color(0xFFEEEEEE), composerTextLayout().layoutInput.style.color)
        assertNotEquals(Color(0xFFEFEFEF), nickInk())
        val target = minOf(MESSAGE_TEXT_CONTRAST, maxOf(contrastRatio(Color.Black, fill), contrastRatio(Color.White, fill)))
        assertTrue(contrastRatio(composerTextLayout().layoutInput.style.color, fill) >= target - 0.00001)
        assertTrue(contrastRatio(nickInk(), fill) >= target - 0.00001)
        compose.runOnIdle { adjust.value = false }
        assertEquals(Color(0xFFEEEEEE), composerTextLayout().layoutInput.style.color)
        assertEquals(Color(0xFFEFEFEF), nickInk())
    }

    @Test
    fun receivedChatColorsKeepComposerTextReadableAndFollowPalette() {
        val received = mutableStateOf(ComfortableBubbleColor())
        val theme = mutableStateOf(ColorThemePreset.LIGHT)
        var paletteColor = Color.Unspecified
        compose.setContent {
            MotdTheme(
                dynamicColor = false,
                themePreset = theme.value,
                receivedBubbleColor = received.value,
                adjustPaletteReadability = false,
            ) {
                paletteColor = MaterialTheme.colorScheme.primary
                Composer(
                    value = TextFieldValue("Draft"),
                    onValueChange = {},
                    onSend = {},
                    enabled = true,
                    sendEnabled = false,
                )
            }
        }

        listOf(Color.Black, Color(0xFFFFF5D7), Color(0xFF7E5CAE)).forEach { color ->
            compose.runOnIdle {
                received.value = ComfortableBubbleColor(ComfortableBubbleColorRole.CUSTOM, color.toArgb())
            }
            compose.waitForIdle()
            val text = composerTextLayout()
            val strongestInk = maxOf(contrastRatio(Color.Black, color), contrastRatio(Color.White, color))
            assertTrue(
                "$color editor ink",
                contrastRatio(text.layoutInput.style.color, color) >= minOf(MESSAGE_TEXT_CONTRAST, strongestInk),
            )
        }

        compose.runOnIdle { received.value = ComfortableBubbleColor(ComfortableBubbleColorRole.PRIMARY) }
        compose.waitForIdle()
        val lightPrimary = paletteColor
        assertComposerFill(lightPrimary, "light primary")

        compose.runOnIdle { theme.value = ColorThemePreset.GRUVBOX_DARK }
        compose.waitForIdle()
        val darkPrimary = paletteColor
        assertNotEquals(lightPrimary, darkPrimary)
        assertComposerFill(darkPrimary, "dark primary")
    }

    @Test
    fun emojiPicker_opensAlongsideTheComposerInput() {
        compose.setContent {
            MotdTheme {
                Composer(
                    value = TextFieldValue("draft"),
                    onValueChange = {},
                    onSend = {},
                    enabled = true,
                )
            }
        }

        compose.onNodeWithTag("chat_composer_tools").performClick()
        compose.onNodeWithTag("chat_composer_emoji").performClick()
        compose.waitForIdle()

        compose.onNodeWithTag("chat_composer_input_row").assertIsDisplayed()
        compose.onNodeWithTag("chat_composer_emoji_picker").assertIsDisplayed()
    }

    @Test
    fun emojiPicker_toggle_keepsTheComposerInputAvailable() {
        compose.setContent {
            MotdTheme {
                Composer(
                    value = TextFieldValue("draft"),
                    onValueChange = {},
                    onSend = {},
                    enabled = true,
                )
            }
        }

        compose.onNodeWithTag("chat_composer_tools").performClick()
        compose.onNodeWithTag("chat_composer_emoji").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("chat_composer_input_row").assertIsDisplayed()
        compose.onNodeWithTag("chat_composer_emoji_picker").assertIsDisplayed()

        // Tools swaps the picker for the compact strip and restores the keyboard.
        compose.onNodeWithTag("chat_composer_tools").performClick()
        compose.waitForIdle()

        compose.onNodeWithTag("chat_composer_input_row").assertIsDisplayed()
        compose.onNodeWithTag("chat_composer_format_toolbar").assertIsDisplayed()
        // The picker stays inflated but reports no height, so closing it frees the space without
        // throwing away the populated emoji grid.
        compose.onNodeWithTag("chat_composer_emoji_picker").assertIsNotDisplayed()
        assertEquals(
            0,
            compose
                .onNodeWithTag("chat_composer_emoji_panel")
                .fetchSemanticsNode()
                .size.height,
        )
    }

    @Test
    @Config(sdk = [35], qualifiers = "en-w411dp-h891dp")
    fun emojiPicker_reopensWithCategoryAndScrollPositionPreserved() {
        val draft = mutableStateOf(TextFieldValue("draft", TextRange(5)))
        val reply = ComposerReply("alice", "parent")
        var sends = 0
        compose.setContent {
            MotdTheme {
                Composer(
                    value = draft.value,
                    onValueChange = { draft.value = it },
                    onSend = { sends++ },
                    enabled = true,
                    reply = reply,
                )
            }
        }

        compose.onNodeWithTag("chat_composer_tools").performClick()
        compose.onNodeWithTag("chat_composer_emoji").performClick()
        val height =
            compose
                .onNodeWithTag("chat_composer_emoji_panel")
                .fetchSemanticsNode()
                .size.height
        compose.tapEmojiCategory("food_drink", tagPrefix = "chat_composer")
        compose.swipeEmojiBody(upward = true, tagPrefix = "chat_composer")
        compose.swipeEmojiBody(upward = false, tagPrefix = "chat_composer")
        compose.swipeEmojiBody(upward = true, tagPrefix = "chat_composer")
        val scrollPosition = compose.emojiScrollPosition("chat_composer")
        assertTrue("Retain an actual scrolled position, not merely the category's start", scrollPosition > 0f)
        compose.runOnIdle {
            assertEquals(TextFieldValue("draft", TextRange(5)), draft.value)
            assertEquals(0, sends)
        }

        compose.onNodeWithTag("chat_composer_tools").performClick()
        compose.onNodeWithTag("chat_composer_emoji_picker").assertIsNotDisplayed()
        assertEquals(
            0,
            compose
                .onNodeWithTag("chat_composer_emoji_panel")
                .fetchSemanticsNode()
                .size.height,
        )
        compose.onNodeWithTag("chat_composer_emoji").performClick()
        compose.onNodeWithTag("chat_composer_emoji_category_food_drink").assertIsSelected()
        assertEquals(scrollPosition, compose.emojiScrollPosition("chat_composer"))
        assertEquals(
            height,
            compose
                .onNodeWithTag("chat_composer_emoji_panel")
                .fetchSemanticsNode()
                .size.height,
        )
        compose.swipeEmojiBody(upward = true, tagPrefix = "chat_composer")
        compose.swipeEmojiBody(upward = false, tagPrefix = "chat_composer")
        compose.onNodeWithText("Replying to alice").assertIsDisplayed()

        compose.findEmoji("animals_nature", "🦑", tagPrefix = "chat_composer").performTouchInput { click() }
        compose.pickEmojiVariant("people_body", "👍", "👍🏽", tagPrefix = "chat_composer")
        compose.onNodeWithTag("chat_composer_field").assertTextEquals("draft🦑👍🏽")
        compose.runOnIdle { assertEquals("Picker selections insert but never send", 0, sends) }
    }

    @Test
    @Config(sdk = [35], qualifiers = "en-w411dp-h891dp")
    fun emojiPicker_panelHeightComplementsTheImeThroughoutTheAnimation() {
        val imeHeightPx = mutableStateOf(200)
        compose.setContent {
            MotdTheme {
                Composer(
                    value = TextFieldValue("draft"),
                    onValueChange = {},
                    onSend = {},
                    enabled = true,
                    imeHeightPx = imeHeightPx.value,
                )
            }
        }
        compose.waitForIdle()

        compose.onNodeWithTag("chat_composer_tools").performClick()
        compose.onNodeWithTag("chat_composer_emoji").performClick()
        compose.waitForIdle()

        // Simulated keyboard fall and rise. The panel is measured from the same inset value the
        // ancestor imePadding() consumes, so their sum — the space below the input row — never moves.
        val gridTag = "chat_composer_emoji_grid"
        var expectedSumPx = -1
        listOf(200, 150, 100, 40, 0, 80, 160, 200, 0).forEach { currentImeHeightPx ->
            compose.runOnIdle { imeHeightPx.value = currentImeHeightPx }
            compose.waitForIdle()
            val panelHeightPx =
                compose
                    .onNodeWithTag("chat_composer_emoji_panel")
                    .fetchSemanticsNode()
                    .size
                    .height
            val sumPx = panelHeightPx + currentImeHeightPx
            if (expectedSumPx < 0) expectedSumPx = sumPx else assertEquals(expectedSumPx, sumPx)
            if (currentImeHeightPx == 0) {
                compose.onNodeWithTag("chat_composer_emoji_picker").assertIsDisplayed()
                compose.waitUntil(5_000) { compose.onAllNodesWithTag(gridTag).fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithTag(gridTag).assertIsDisplayed()
            }
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "en-w411dp-h891dp-night")
    fun emojiPicker_appliedThemeSwitchRefreshesColorsAndReopenPreservesSelection() {
        val theme = mutableStateOf(ColorThemePreset.LIGHT)
        var surface = Color.Unspecified
        compose.setContent {
            MotdTheme(themePreset = theme.value) {
                surface = MaterialTheme.colorScheme.surface
                Composer(
                    value = TextFieldValue("draft"),
                    onValueChange = { error("Theme/toggle changed the draft") },
                    onSend = { error("Theme/toggle sent the draft") },
                    enabled = true,
                    reply = ComposerReply("alice", "parent"),
                )
            }
        }
        compose.onNodeWithTag("chat_composer_tools").performClick()
        compose.onNodeWithTag("chat_composer_emoji").performClick()
        compose.assertEmojiCategoryVisible("food_drink", surface, tagPrefix = "chat_composer")

        compose.runOnIdle { theme.value = ColorThemePreset.DARK }
        compose.onNodeWithTag("chat_composer_emoji_picker").assertIsDisplayed()
        compose.onNodeWithTag("chat_composer_emoji_category_food_drink").assertIsSelected()
        compose.assertEmojiCategoryVisible("food_drink", surface, tagPrefix = "chat_composer")
        compose.onNodeWithTag("chat_composer_tools").performClick()
        compose.onNodeWithTag("chat_composer_emoji").performClick()
        compose.onNodeWithTag("chat_composer_emoji_category_food_drink").assertIsSelected()
        compose.onNodeWithTag("chat_composer_field").assertTextEquals("draft")
        compose.onNodeWithText("Replying to alice").assertIsDisplayed()
    }

    @Test
    @Config(sdk = [35])
    fun autocompletePopup_rowIsClickableOutsideComposerBounds() {
        val anchorY = mutableStateOf(126.dp)
        val draft = mutableStateOf(TextFieldValue("ali", TextRange(3)))
        val candidates = List(20) { "alice$it" }
        val showAutocomplete = mutableStateOf(false)
        compose.setContent {
            MotdTheme {
                Composer(
                    value = draft.value,
                    onValueChange = { draft.value = it },
                    onSend = {},
                    enabled = true,
                    modifier = Modifier.offset { IntOffset(0, anchorY.value.roundToPx()) }.testTag("composer_anchor"),
                    autocomplete = if (showAutocomplete.value) candidates else emptyList(),
                )
            }
        }

        val anchor = compose.onNodeWithTag("composer_anchor")
        val field = compose.onNodeWithTag("chat_composer_field")
        field.performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        val hostView = (checkNotNull(anchor.fetchSemanticsNode().root) as ViewRootForTest).view
        val safeTop = with(compose.density) { 30.dp.roundToPx() }

        fun dispatchSafeTop(pixels: Int) {
            compose.runOnIdle {
                ViewCompat.dispatchApplyWindowInsets(
                    hostView,
                    WindowInsetsCompat
                        .Builder()
                        .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, pixels, 0, 0))
                        .setVisible(WindowInsetsCompat.Type.statusBars(), true)
                        .build(),
                )
            }
        }

        fun assertPopupWindowPresent(expected: Boolean) {
            compose.runOnIdle {
                assertEquals(
                    expected,
                    WindowInspector.getGlobalWindowViews().any {
                        (it.layoutParams as? WindowManager.LayoutParams)?.type == WindowManager.LayoutParams.TYPE_APPLICATION_SUB_PANEL
                    },
                )
            }
        }

        dispatchSafeTop(safeTop)
        assertPopupWindowPresent(false)
        val panel = compose.onNodeWithTag("autocomplete_panel")
        val firstRow = compose.onNodeWithTag("autocomplete_item_0")
        val lastRow = compose.onNodeWithTag("autocomplete_item_${candidates.lastIndex}")
        val initialAnchor = anchor.fetchSemanticsNode().boundsInRoot

        fun firstRowTop(): Float {
            val coordinates = firstRow.fetchSemanticsNode().layoutInfo.coordinates
            return coordinates.localToRoot(Offset.Zero).y
        }

        compose.mainClock.autoAdvance = false
        try {
            compose.runOnUiThread { showAutocomplete.value = true }
            compose.mainClock.advanceTimeUntil(128) {
                compose.onAllNodesWithTag("autocomplete_item_0").fetchSemanticsNodes().size == 1
            }
            val enteringTop = firstRowTop()
            compose.mainClock.advanceTimeBy(500)
            assertTrue("Cold open slides upward into place", enteringTop > firstRowTop())
        } finally {
            compose.mainClock.autoAdvance = true
        }

        fun assertPopupFitsAboveAnchor() {
            val anchorCoordinates = anchor.fetchSemanticsNode().layoutInfo.coordinates
            val panelCoordinates =
                panel
                    .assertIsDisplayed()
                    .fetchSemanticsNode()
                    .layoutInfo.coordinates
            val anchorOrigin = anchorCoordinates.localToScreen(Offset.Zero)
            val topInWindow = anchorCoordinates.localToWindow(Offset.Zero).y
            val safeTopOnScreen = anchorOrigin.y - topInWindow + safeTop
            val panelOrigin = panelCoordinates.localToScreen(Offset.Zero)
            val padding = with(compose.density) { 4.dp.roundToPx() }
            assertEquals("Constrained menu starts below the safe top", safeTopOnScreen + padding, panelOrigin.y, 1f)
            assertEquals("Menu remains above the composer", anchorOrigin.y - padding, panelOrigin.y + panelCoordinates.size.height, 1f)
            val sidePadding = with(compose.density) { 8.dp.roundToPx() }
            assertEquals(anchorOrigin.x + sidePadding, panelOrigin.x, 1f)
            assertEquals(anchorCoordinates.size.width - 2 * sidePadding, panelCoordinates.size.width)
        }

        assertPopupFitsAboveAnchor()
        assertPopupWindowPresent(true)
        firstRow.assertIsDisplayed()
        lastRow.assertIsNotDisplayed()
        val display = shadowOf(ShadowDisplay.getDefaultDisplay())
        val displayHeight = compose.runOnIdle { Rect().also(hostView::getWindowVisibleDisplayFrame).height() }

        fun resizeVisibleFrame(height: Int) {
            compose.runOnIdle {
                display.setHeight(height)
                assertEquals(height, Rect().also(hostView::getWindowVisibleDisplayFrame).height())
                hostView.viewTreeObserver.dispatchOnPreDraw()
            }
        }

        try {
            resizeVisibleFrame(with(compose.density) { 40.dp.roundToPx() })
            assertEquals(initialAnchor, anchor.fetchSemanticsNode().boundsInRoot)
            assertPopupWindowPresent(false)
        } finally {
            resizeVisibleFrame(displayHeight)
        }
        assertPopupFitsAboveAnchor()
        assertPopupWindowPresent(true)

        dispatchSafeTop(with(compose.density) { 90.dp.roundToPx() })
        assertEquals(initialAnchor, anchor.fetchSemanticsNode().boundsInRoot)
        panel.assertDoesNotExist()
        assertPopupWindowPresent(false)
        dispatchSafeTop(safeTop)
        assertPopupFitsAboveAnchor()

        compose.runOnIdle { anchorY.value = 65.dp }
        assertEquals(initialAnchor.width, anchor.fetchSemanticsNode().boundsInRoot.width)
        panel.assertDoesNotExist()
        firstRow.assertDoesNotExist()
        assertPopupWindowPresent(false)
        field.assertIsFocused().assertTextEquals("ali")

        compose.runOnIdle { anchorY.value = 126.dp }
        assertEquals(initialAnchor, anchor.fetchSemanticsNode().boundsInRoot)
        assertPopupFitsAboveAnchor()
        compose
            .onNode(
                SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollToIndex) and hasAnyAncestor(hasTestTag("autocomplete_panel")),
                useUnmergedTree = true,
            ).performScrollToIndex(candidates.lastIndex)
        lastRow.assertIsDisplayed().performTouchInput { click() }
        val completed = "${candidates.last()}: "
        field.assertIsFocused().assertTextEquals(completed)
        compose.runOnIdle { assertEquals(TextFieldValue(completed, TextRange(completed.length)), draft.value) }

        compose.mainClock.autoAdvance = false
        try {
            compose.runOnIdle { anchorY.value = 65.dp }
            repeat(2) { compose.mainClock.advanceTimeByFrame() }
            panel.assertDoesNotExist()
            compose.runOnIdle { showAutocomplete.value = false }
            compose.mainClock.advanceTimeBy(500)
            compose.runOnIdle { anchorY.value = 126.dp }
            repeat(2) {
                compose.mainClock.advanceTimeByFrame()
                panel.assertDoesNotExist()
            }
            field.assertIsFocused().assertTextEquals(completed)
        } finally {
            compose.mainClock.autoAdvance = true
        }
        compose.runOnIdle { showAutocomplete.value = true }
        assertPopupFitsAboveAnchor()
        assertPopupWindowPresent(true)
        compose.runOnIdle { showAutocomplete.value = false }
        panel.assertDoesNotExist()
        assertPopupWindowPresent(false)
    }

    @Test
    fun autocompleteRetainsExitContentAndRapidReversalKeepsInputBoundsAndFocus() {
        val showAutocomplete = mutableStateOf(true)
        val candidates = mutableStateOf(listOf("alice", "alicia"))
        val draftText = mutableStateOf("ali")
        val draft = mutableStateOf(TextFieldValue("ali", TextRange(3)))
        var picked: String? = null
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                val panelCandidates = candidates.value
                Composer(
                    value = draft.value,
                    onValueChange = { draft.value = it },
                    onSend = {},
                    enabled = true,
                    modifier = Modifier.offset(y = 320.dp),
                    autocomplete = if (showAutocomplete.value) panelCandidates else emptyList(),
                    onAutocompletePick = {
                        picked = it.text
                        draftText.value = it.text
                        draft.value = it
                    },
                )
            }
        }
        val field = compose.onNodeWithTag("chat_composer_field")
        field.performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        compose.waitForIdle()
        val tags = listOf("chat_composer_field", "chat_composer_pill", "chat_composer_send")
        val bounds = tags.associateWith { compose.onNodeWithTag(it).fetchSemanticsNode().boundsInRoot }

        fun assertInputUnchanged() {
            for (tag in tags) assertEquals(tag, bounds.getValue(tag), compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot)
            field.assertIsFocused().assertTextEquals(draftText.value)
            compose.runOnIdle { assertEquals(TextRange(draftText.value.length), draft.value.selection) }
        }

        // Exercise both hiding a nonempty source and clearing the source itself.
        for (removeSlot in listOf(true, false)) {
            val first = if (removeSlot) "alice" else "/join"
            val second = if (removeSlot) "alicia" else "/away"
            val replacement = if (removeSlot) "charlie" else "/me"
            compose.mainClock.autoAdvance = true
            compose.runOnIdle {
                draftText.value = if (removeSlot) "ali" else "/a"
                draft.value = TextFieldValue(draftText.value, TextRange(draftText.value.length))
                candidates.value = listOf(first, second)
                picked = null
                showAutocomplete.value = true
            }
            compose.onNodeWithText(first).assertIsDisplayed()
            val row = compose.onNodeWithTag("autocomplete_item_0")
            val stalePick =
                row
                    .assertHasClickAction()
                    .fetchSemanticsNode()
                    .config[SemanticsActions.OnClick]
                    .action!!
            val setSelection = field.fetchSemanticsNode().config[SemanticsActions.SetSelection].action!!
            compose.runOnUiThread {
                assertTrue(setSelection(0, 0, false))
                stalePick()
            }
            compose.runOnIdle {
                assertEquals(null, picked)
                assertEquals(TextFieldValue(draftText.value, TextRange.Zero), draft.value)
            }
            val end = draftText.value.length
            field.performSemanticsAction(SemanticsActions.SetSelection) { assertTrue(it(end, end, false)) }
            assertInputUnchanged()
            compose.mainClock.autoAdvance = false
            compose.runOnUiThread {
                if (removeSlot) showAutocomplete.value = false else candidates.value = emptyList()
            }
            compose.mainClock.advanceTimeUntil(96) {
                compose.onAllNodesWithTag("autocomplete_item_0").fetchSemanticsNodes().singleOrNull()?.let {
                    SemanticsActions.OnClick !in it.config
                } == true
            }
            assertInputUnchanged()
            row.assertIsDisplayed().assertHasNoClickAction()
            val rowCoordinates = row.fetchSemanticsNode().layoutInfo.coordinates
            val fieldCoordinates = field.fetchSemanticsNode().layoutInfo.coordinates
            val rowTop = rowCoordinates.localToScreen(Offset.Zero).y
            val fieldTop = fieldCoordinates.localToScreen(Offset.Zero).y
            assertTrue("The popup tap must land on-screen above the composer", rowTop > 0f && rowTop < fieldTop)
            row.performTouchInput { click() }
            compose.runOnIdle { assertEquals(null, picked) }
            assertInputUnchanged()
            repeat(2) {
                compose.mainClock.advanceTimeByFrame()
                compose.onNodeWithText(first).assertIsDisplayed()
                compose.onNodeWithText(second).assertIsDisplayed()
                assertInputUnchanged()
            }
            compose.runOnUiThread {
                candidates.value = listOf(replacement)
                showAutocomplete.value = true
            }
            compose.mainClock.advanceTimeByFrame()
            compose.onNodeWithText(replacement).assertIsDisplayed()
            compose.onNodeWithText(first).assertDoesNotExist()
            assertInputUnchanged()
            compose.onNodeWithTag("autocomplete_item_0").performTouchInput { click() }
            compose.runOnIdle { assertEquals(if (removeSlot) "$replacement: " else "$replacement ", picked) }
            compose.mainClock.advanceTimeByFrame()
            assertInputUnchanged()
            compose.mainClock.advanceTimeBy(1_000)

            compose.runOnUiThread {
                if (removeSlot) showAutocomplete.value = false else candidates.value = emptyList()
            }
            compose.mainClock.advanceTimeByFrame()
            compose.onNodeWithText(replacement).assertIsDisplayed()
            compose.mainClock.advanceTimeBy(1_000)
            compose.onNodeWithTag("autocomplete_panel").assertDoesNotExist()
            assertInputUnchanged()
        }
    }

    @Test
    fun keyboardCompletionCyclesFormattedTokenAndTouchPicksItsOwnRow() {
        val original = TextFieldValue("hey a${IRC_BOLD}l! tail$IRC_RESET", TextRange(7))
        val draft = mutableStateOf(original)
        val candidates = listOf("alice", "alicia", "alina")
        compose.setContent {
            MotdTheme {
                Composer(
                    value = draft.value,
                    onValueChange = { draft.value = it },
                    onSend = {},
                    enabled = true,
                    modifier = Modifier.offset(y = 320.dp),
                    autocomplete = if (draft.value == original) candidates else emptyList(),
                )
            }
        }
        val field = compose.onNodeWithTag("chat_composer_field")
        field.performSemanticsAction(SemanticsActions.RequestFocus) { it() }

        fun tab(reverse: Boolean = false) {
            field.performKeyInput {
                if (reverse) keyDown(Key.ShiftLeft)
                keyDown(Key.Tab)
                if (reverse) advanceEventTime(650) // Holding the picked Tab neither cycles again nor inserts tabs.
                keyUp(Key.Tab)
                if (reverse) keyUp(Key.ShiftLeft)
            }
        }

        fun assertPick(nick: String) {
            field.assertIsFocused().assertTextEquals("hey $nick! tail")
            compose.runOnIdle {
                val parsed = parseIrcFormatting(draft.value.text)
                assertEquals(4 + nick.length, parsed.visibleOffset(draft.value.selection.end))
                assertTrue(!parsed.stateAtVisible(4).bold && parsed.stateAtVisible(parsed.visibleText.lastIndex).bold)
            }
        }
        compose.onNodeWithTag("autocomplete_item_0").assertIsDisplayed()
        tab(reverse = true)
        assertPick("alina")
        tab()
        assertPick("alice")
        tab()
        assertPick("alicia")
        compose.onNodeWithTag("autocomplete_item_0").performClick()
        assertPick("alice")
        compose.onNodeWithTag("autocomplete_panel").assertDoesNotExist()

        compose.runOnIdle { draft.value = original }
        tab()
        assertPick("alice")
        field.performKeyInput {
            keyDown(Key.Escape)
            keyUp(Key.Escape)
        }
        assertPick("alice")
        compose.onNodeWithTag("autocomplete_panel").assertDoesNotExist()
    }

    @Test
    fun keyboardCompletionKeepsTraversalAndResetsAfterFocusOrSelectionChange() {
        val original = TextFieldValue("/j", TextRange(2))
        val draft = mutableStateOf(original)
        val rows = mutableStateOf(listOf("/join"))
        compose.setContent {
            MotdTheme {
                Composer(
                    value = draft.value,
                    onValueChange = { draft.value = it },
                    onSend = {},
                    enabled = true,
                    modifier = Modifier.offset(y = 320.dp),
                    autocomplete = if (draft.value == original) rows.value else emptyList(),
                )
                Box(
                    Modifier
                        .offset(y = 470.dp)
                        .size(48.dp)
                        .focusable()
                        .testTag("next_keyboard_control"),
                )
            }
        }
        val field = compose.onNodeWithTag("chat_composer_field")

        fun focus() {
            field.performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        }

        fun tab() {
            field.performKeyInput {
                keyDown(Key.Tab)
                keyUp(Key.Tab)
            }
        }

        // Compare Ctrl+Tab with and without suggestions: leave the platform's own action intact.
        fun ctrlTab(): Pair<TextFieldValue, Boolean> {
            field.performKeyInput {
                keyDown(Key.CtrlLeft)
                keyDown(Key.Tab)
                keyUp(Key.Tab)
                keyUp(Key.CtrlLeft)
            }
            return compose.runOnIdle { draft.value } to field.fetchSemanticsNode().config[SemanticsProperties.Focused]
        }
        compose.runOnIdle { rows.value = emptyList() }
        focus()
        val withoutCandidates = ctrlTab()
        compose.runOnIdle {
            rows.value = listOf("/join")
            draft.value = original
        }
        focus()
        compose.onNodeWithTag("autocomplete_item_0").assertIsDisplayed()
        assertEquals(withoutCandidates, ctrlTab())
        compose.runOnIdle { draft.value = original }
        focus()
        compose.onNodeWithTag("autocomplete_item_0").assertIsDisplayed()
        tab()
        field.assertIsFocused().assertTextEquals("/join ")
        tab()
        field.assertIsNotFocused().assertTextEquals("/join ")

        compose.runOnIdle {
            rows.value = listOf("/join", "/joke")
            draft.value = original
        }
        focus()
        tab()
        field.assertIsFocused().assertTextEquals("/join ")
        compose.onNodeWithTag("next_keyboard_control").performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        field.assertIsNotFocused()
        focus()
        tab()
        field.assertIsNotFocused().assertTextEquals("/join ")

        compose.runOnIdle { draft.value = original }
        focus()
        tab()
        compose.runOnIdle { draft.value = draft.value.copy(selection = TextRange.Zero) }
        tab()
        field.assertIsNotFocused().assertTextEquals("/join ")

        compose.runOnIdle { draft.value = original }
        focus()
        val first = compose.onNodeWithTag("autocomplete_item_0").assertIsDisplayed().fetchSemanticsNode()
        val pick = checkNotNull(first.config[SemanticsActions.OnClick].action)
        val replace = checkNotNull(field.fetchSemanticsNode().config[SemanticsActions.SetText].action)
        compose.runOnUiThread {
            assertTrue(pick())
            assertEquals("/join ", draft.value.text)
            assertTrue(replace(AnnotatedString(original.text)))
        }
        field.assertIsFocused().assertTextEquals(original.text)
        compose.runOnIdle { assertEquals(original, draft.value) }
    }

    @Test
    fun emojiAutocompleteAcceptsUnchangedResultsAndRejectsStalePicks() {
        val query = ":smil"
        val prefix = query.dropLast(1)
        val draft = mutableStateOf(TextFieldValue(prefix, TextRange(prefix.length)))
        compose.setContent {
            MotdTheme {
                Composer(
                    value = draft.value,
                    onValueChange = { draft.value = it },
                    onSend = {},
                    enabled = true,
                    modifier = Modifier.offset(y = 320.dp),
                    autocomplete = if (draft.value.text.startsWith(":smi") && draft.value.selection.end == draft.value.text.length) listOf("smileyNick") else emptyList(),
                )
            }
        }
        val field = compose.onNodeWithTag("chat_composer_field")
        val label = "smiling_face"
        val suggestion = compose.onNodeWithText(label)
        compose.waitUntil(5_000) { compose.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }
        field.performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        suggestion.assertHasClickAction()
        field.performTextInput("l")
        field.assertTextEquals(query)
        suggestion.assertIsDisplayed().performTouchInput { click() }
        compose.runOnIdle {
            assertEquals(TextFieldValue("☺️", TextRange("☺️".length)), draft.value)
            draft.value = TextFieldValue(query, TextRange(query.length))
        }
        // A matching nickname must never steal Tab from the emoji rows actually on screen.
        val emojiRows = SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick) and hasAnyAncestor(hasTestTag("chat_composer_emoji_autocomplete"))
        val emojiTexts = compose.onAllNodes(emojiRows)[0].fetchSemanticsNode().config[SemanticsProperties.Text]
        val firstEmoji = emojiTexts.first().text
        field.performKeyInput {
            keyDown(Key.Tab)
            keyUp(Key.Tab)
        }
        compose.runOnIdle { assertEquals(TextFieldValue(firstEmoji, TextRange(firstEmoji.length)), draft.value) }
        suggestion.performClick()
        compose.runOnIdle {
            assertEquals(TextFieldValue("☺️", TextRange("☺️".length)), draft.value)
            draft.value = TextFieldValue(query, TextRange(query.length))
        }
        compose.waitForIdle()
        val stalePick =
            suggestion
                .assertHasClickAction()
                .fetchSemanticsNode()
                .config[SemanticsActions.OnClick]
                .action!!
        val setSelection = field.fetchSemanticsNode().config[SemanticsActions.SetSelection].action!!

        compose.mainClock.autoAdvance = false
        compose.runOnUiThread {
            assertTrue(setSelection(0, 0, false))
            stalePick()
        }
        compose.mainClock.advanceTimeUntil(96) {
            compose.onAllNodesWithText(label).fetchSemanticsNodes().singleOrNull()?.let {
                SemanticsActions.OnClick !in it.config
            } == true
        }
        suggestion.assertIsDisplayed().assertHasNoClickAction().performTouchInput { click() }
        compose.runOnIdle { assertEquals(TextFieldValue(query, TextRange.Zero), draft.value) }
        compose.mainClock.advanceTimeBy(1_000)
        suggestion.assertDoesNotExist()
        field.assertTextEquals(query)
    }

    @Test
    @Config(qualifiers = "en-ldrtl-w411dp-h891dp")
    fun commandAutocomplete_describesCommandsWithoutChangingNickRowsOrPicks() {
        val command = mutableStateOf(true)
        var picked: String? = null
        compose.setContent {
            MotdTheme {
                AutocompletePanel(
                    candidates = if (command.value) listOf("/join", "/away") else listOf("alice"),
                    onPick = { picked = it },
                    isCommand = command.value,
                )
            }
        }

        compose.onNodeWithText("Join a channel", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("Set or clear your away status", useUnmergedTree = true).assertIsDisplayed()
        val layouts = mutableListOf<TextLayoutResult>()
        compose
            .onNodeWithText("/join", useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val layout = layouts.single()
        assertEquals(FontFamily.Monospace, layout.layoutInput.style.fontFamily)
        assertTrue(layout.getBoundingBox(0).right <= layout.getBoundingBox(1).left)
        compose.onNodeWithTag("autocomplete_item_1").performClick()
        compose.runOnIdle { assertEquals("/away", picked) }

        compose.runOnIdle { command.value = false }
        compose.onNodeWithText("alice", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("Join a channel", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithText("Set or clear your away status", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("autocomplete_item_0").performClick()
        compose.runOnIdle { assertEquals("alice", picked) }
    }

    @Test
    fun departedNickWarningSharesTheReplyCardBackground() {
        val preset = mutableStateOf(ColorThemePreset.AYU_LIGHT)
        var fill = Color.Unspecified
        compose.setContent {
            MotdTheme(dynamicColor = false, themePreset = preset.value, adjustPaletteReadability = true) {
                fill = MaterialTheme.colorScheme.primaryContainer
                Composer(
                    value = TextFieldValue("reply"),
                    onValueChange = {},
                    onSend = {},
                    enabled = true,
                    reply = ComposerReply("alice", "original"),
                    replyWarning = "alice isn’t currently in this channel",
                )
            }
        }

        val warning =
            compose.onNodeWithTag("chat_composer_reply_warning", useUnmergedTree = true).assertIsDisplayed()
        val reply =
            compose
                .onNodeWithText("original")
                .assertIsDisplayed()
                .fetchSemanticsNode()
                .boundsInRoot
        val input = compose.onNodeWithTag("chat_composer_input_row").fetchSemanticsNode().boundsInRoot
        assertTrue(warning.fetchSemanticsNode().boundsInRoot.top >= reply.bottom)
        assertTrue(warning.fetchSemanticsNode().boundsInRoot.bottom <= input.top)
        val sender = RuntimeEnvironment.getApplication().getString(R.string.chat_composer_replying_to, "alice")
        for (theme in listOf(ColorThemePreset.AYU_LIGHT, ColorThemePreset.AYU_DARK)) {
            compose.runOnIdle { preset.value = theme }
            val warningPixels = warning.captureToImage().asAndroidBitmap()
            assertEquals(fill.toArgb(), warningPixels.getPixel(0, warningPixels.height - 1))
            val warningLayouts = mutableListOf<TextLayoutResult>()
            warning.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(warningLayouts) }
            val warningInk =
                warningLayouts
                    .single()
                    .layoutInput.style.color
            assertTrue(contrastRatio(warningInk, fill) >= MESSAGE_TEXT_CONTRAST)
            val bodyLayouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText("original", useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(bodyLayouts) }
            assertTrue(
                contrastRatio(
                    bodyLayouts
                        .single()
                        .layoutInput.style.color,
                    fill,
                ) >= MESSAGE_TEXT_CONTRAST,
            )
            val senderLayouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(sender, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(senderLayouts) }
            assertTrue(
                contrastRatio(
                    senderLayouts
                        .single()
                        .layoutInput.style.color,
                    fill,
                ) >= MESSAGE_TEXT_CONTRAST,
            )
        }
    }

    @Test
    fun replyBanner_keepsItsContentWhileSendExitRuns() {
        val replyVisible = mutableStateOf(true)
        var cancellations = 0
        compose.mainClock.autoAdvance = false
        compose.setContent {
            MotdTheme {
                Composer(
                    value = TextFieldValue("reply"),
                    onValueChange = {},
                    onSend = {},
                    enabled = true,
                    reply = ComposerReply("alice", "original"),
                    replyVisible = replyVisible.value,
                    replyWarning = if (replyVisible.value) "alice isn’t currently in this channel" else null,
                    onCancelReply = { cancellations++ },
                )
            }
        }
        compose.onNodeWithText("original").assertIsDisplayed()

        compose.runOnIdle {
            replyVisible.value = false
            Snapshot.sendApplyNotifications()
        }
        compose.mainClock.advanceTimeByFrame()

        // The retiring card must keep its original height but stop accepting taps.
        compose.onNodeWithText("original").assertIsDisplayed()
        compose.onNodeWithTag("chat_composer_reply_warning", useUnmergedTree = true).assertIsDisplayed()
        compose
            .onNodeWithContentDescription(RuntimeEnvironment.getApplication().getString(R.string.chat_composer_cancel_reply))
            .assertIsNotEnabled()
            .performTouchInput { click() }
        compose.runOnIdle { assertEquals(0, cancellations) }
        compose.mainClock.advanceTimeBy(1_000)
        compose.onNodeWithText("original").assertDoesNotExist()
        compose.onNodeWithTag("chat_composer_reply_warning", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun attachmentMovesToToolsWhileTypingAndReturnsWhenDraftIsCleared() {
        val draft = mutableStateOf(TextFieldValue())
        var uploads = 0
        var attachments = 0
        compose.setContent {
            MotdTheme {
                Composer(
                    value = draft.value,
                    onValueChange = { draft.value = it },
                    onSend = {},
                    enabled = true,
                    composerStyle = ComposerStyle.COMFORTABLE,
                    showEmojiTool = false,
                    ircFormattingEnabled = true,
                    onAttachment = { attachments++ },
                    onUploadDraft = { uploads++ },
                )
            }
        }
        val field = compose.onNodeWithTag("chat_composer_field")
        val attachment = compose.onNodeWithTag("chat_composer_attachment")
        val expand = compose.onNodeWithTag("chat_composer_format_expand")
        val toolbar = hasAnyAncestor(hasTestTag("chat_composer_format_toolbar"))
        val inputRow = hasAnyAncestor(hasTestTag("chat_composer_input_row"))
        attachment.assertIsDisplayed().assert(inputRow)
        expand.assertDoesNotExist()

        field.performTextInput("x")
        val typedDraft = compose.runOnIdle { draft.value }
        assertEquals("x", typedDraft.text)
        attachment.assertDoesNotExist()
        compose.onNodeWithTag("chat_composer_tools").performClick().assertIsSelected()
        attachment.assertIsDisplayed().assert(toolbar).performClick()
        compose.runOnIdle {
            assertEquals(1, attachments)
            assertEquals(typedDraft, draft.value)
        }
        expand.assertDoesNotExist()
        compose
            .onNodeWithTag("chat_composer_upload_draft")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        compose.runOnIdle {
            assertEquals(1, uploads)
            assertEquals(typedDraft, draft.value)
            draft.value = TextFieldValue()
        }
        compose.waitForIdle()
        compose.onNodeWithTag("chat_composer_format_toolbar").assertIsDisplayed()
        expand.assertDoesNotExist()
        attachment.assertIsDisplayed().assert(inputRow).performClick()
        compose.runOnIdle {
            assertEquals(2, attachments)
            assertEquals(TextFieldValue(), draft.value)
        }
    }

    @Test
    fun toolbarLongPressShowsHelpWithoutRunningMarkdownOrUpload() {
        val draft = mutableStateOf(TextFieldValue("**hello**", TextRange(2, 7)))
        var edits = 0
        var uploads = 0
        var attachments = 0
        var sends = 0
        compose.setContent {
            MotdTheme {
                Composer(
                    value = draft.value,
                    onValueChange = {
                        edits++
                        draft.value = it
                    },
                    onSend = { sends++ },
                    enabled = true,
                    composerStyle = ComposerStyle.LARGE,
                    ircFormattingEnabled = true,
                    onAttachment = { attachments++ },
                    onUploadDraft = { uploads++ },
                )
            }
        }
        val field = compose.onNodeWithTag("chat_composer_field")
        field.performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        field.performSemanticsAction(SemanticsActions.SetSelection) { it(2, 7, false) }
        compose.onNodeWithTag("chat_format_markdown").assertIsNotDisplayed()
        compose.onNodeWithTag("chat_composer_upload_draft").assertIsNotDisplayed()

        for (tag in listOf("chat_format_markdown", "chat_composer_upload_draft")) {
            val action = compose.onNodeWithTag(tag).performScrollTo().assertIsDisplayed()
            val before = compose.runOnIdle { draft.value to edits }
            val uploadsBefore = compose.runOnIdle { uploads }
            compose.mainClock.autoAdvance = false
            action.performTouchInput { longClick() }
            compose.mainClock.advanceTimeBy(200)
            val help = compose.onNodeWithTag("${tag}_tooltip").assertIsDisplayed()
            val helpNode = help.fetchSemanticsNode()
            assertTrue(!helpNode.config.contains(SemanticsActions.OnClick))
            compose.runOnIdle {
                assertEquals(before.first, draft.value)
                assertEquals(before.second, edits)
                assertEquals(uploadsBefore, uploads)
                assertEquals(0, attachments)
                assertEquals(0, sends)
            }

            compose.mainClock.advanceTimeBy(2_000)
            compose.onNodeWithTag("${tag}_tooltip").assertDoesNotExist()
            compose.mainClock.autoAdvance = true
            action.performTouchInput { click() }
            compose.runOnIdle {
                if (tag == "chat_format_markdown") {
                    val formatted = parseIrcFormatting(draft.value.text)
                    assertEquals("hello", formatted.visibleText)
                    assertTrue(formatted.runs.any { it.start == 0 && it.end == 5 && it.state.enabled(IrcTextStyle.BOLD) })
                    assertEquals(0, uploads)
                } else {
                    assertEquals(1, uploads)
                    assertEquals(before.first, draft.value)
                    assertEquals(before.second, edits)
                }
                assertEquals(0, attachments)
                assertEquals(0, sends)
            }
        }
        field.assertTextEquals("hello")
    }

    @Test
    fun nativeImagePastePreservesDraftAndSelectionWhileTextPasteReplacesSelection() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val image = context.cacheDir.resolve("image-clipboard/paste.png")
        image.parentFile!!.mkdirs()
        image.writeBytes(byteArrayOf(1, 2, 3))
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.camera", image)
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        val original = TextFieldValue("before selected after", TextRange(7, 15))
        val draft = mutableStateOf(original)
        val received = mutableListOf<Pair<android.net.Uri, String>>()
        compose.setContent {
            MotdTheme {
                Composer(
                    value = draft.value,
                    onValueChange = { draft.value = it },
                    onSend = {},
                    enabled = true,
                    onImageContent = { imageUri, mime ->
                        received += imageUri to mime
                        true
                    },
                )
            }
        }
        val field = compose.onNodeWithTag("chat_composer_field")
        field.performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        field.performSemanticsAction(SemanticsActions.SetSelection) { it(7, 15, false) }
        compose.runOnIdle {
            clipboard.setPrimaryClip(ClipData.newUri(context.contentResolver, "Image", uri))
        }
        field.performSemanticsAction(SemanticsActions.PasteText) { it() }
        compose.runOnIdle {
            assertEquals("Draft after image paste: ${draft.value}", listOf(uri to "image/png"), received)
            assertEquals(original, draft.value)
            clipboard.setPrimaryClip(ClipData.newPlainText("Text", "replacement"))
        }
        field.performSemanticsAction(SemanticsActions.PasteText) { it() }
        compose.runOnIdle {
            assertEquals(TextFieldValue("before replacement after", TextRange(18)), draft.value)
            assertEquals(listOf(uri to "image/png"), received)
        }
        image.delete()
    }

    @Test
    fun mixedClipboardChecksEachUriAndPastesRemainingText() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val directory = context.cacheDir.resolve("image-clipboard").also { it.mkdirs() }
        val image = directory.resolve("mixed.gif").also { it.writeBytes(byteArrayOf(1)) }
        val document = directory.resolve("mixed.txt").also { it.writeText("document text") }
        val imageUri = FileProvider.getUriForFile(context, "${context.packageName}.camera", image)
        val documentUri = FileProvider.getUriForFile(context, "${context.packageName}.camera", document)
        val draft = mutableStateOf(TextFieldValue("draft", TextRange(5)))
        val received = mutableListOf<android.net.Uri>()
        compose.setContent {
            MotdTheme {
                Composer(
                    value = draft.value,
                    onValueChange = { draft.value = it },
                    onSend = {},
                    enabled = true,
                    onImageContent = { uri, _ ->
                        received += uri
                        true
                    },
                )
            }
        }
        val field = compose.onNodeWithTag("chat_composer_field")
        field.performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        field.performSemanticsAction(SemanticsActions.SetSelection) { it(5, 5, false) }
        compose.runOnIdle {
            context.getSystemService(ClipboardManager::class.java).setPrimaryClip(
                ClipData("Mixed", arrayOf("image/gif", "text/plain"), ClipData.Item("document text", null, documentUri)).apply {
                    addItem(ClipData.Item(imageUri))
                    addItem(ClipData.Item(" plus text"))
                },
            )
        }
        field.performSemanticsAction(SemanticsActions.PasteText) { it() }
        compose.runOnIdle {
            assertEquals("Draft after mixed paste: ${draft.value}", listOf(imageUri), received)
            assertTrue(draft.value.text.startsWith("draftdocument text"))
            assertTrue(draft.value.text.endsWith(" plus text"))
        }
        image.delete()
        document.delete()
    }

    @Test
    fun collapsedCursorOnBlankLineCanEnableFormattingBeforeTyping() {
        val draft = mutableStateOf(TextFieldValue("first\n", TextRange(6)))
        compose.setContent {
            MotdTheme {
                Composer(
                    value = draft.value,
                    onValueChange = { draft.value = it },
                    onSend = {},
                    enabled = true,
                    ircFormattingEnabled = true,
                )
            }
        }

        compose.onNodeWithTag("chat_composer_tools").performClick()
        compose.onNodeWithTag("chat_format_bold").performClick()
        compose.onNodeWithTag("chat_composer_field").performTextInput("x")
        compose.runOnIdle {
            val formatted = parseIrcFormatting(draft.value.text)
            assertEquals("first\nx", formatted.visibleText)
            assertTrue(formatted.stateAtVisible(6).bold)
        }
    }

    @Test
    fun colorActionOpensAtCollapsedCursorOnBlankLine() {
        val draft = mutableStateOf(TextFieldValue("first\n", TextRange(6)))
        compose.setContent {
            MotdTheme {
                Composer(
                    value = draft.value,
                    onValueChange = { draft.value = it },
                    onSend = {},
                    enabled = true,
                    ircFormattingEnabled = true,
                )
            }
        }

        compose.onNodeWithTag("chat_composer_tools").performClick()
        compose.onNodeWithTag("chat_format_color").performScrollTo().performClick()
        compose.onNodeWithTag("chat_composer_color_sheet").assertIsDisplayed()
        compose.onNodeWithTag("chat_color_4").performClick()
        compose.onNodeWithTag("chat_composer_color_apply").assertIsDisplayed().performClick()
        compose.onNodeWithTag("chat_composer_field").performTextInput("x")
        compose.runOnIdle {
            val formatted = parseIrcFormatting(draft.value.text)
            assertEquals("first\nx", formatted.visibleText)
            assertEquals(IrcColor.Numeric(4), formatted.stateAtVisible(6).foreground)
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "en-w411dp-h891dp-night")
    fun colorSheetUpdatesItsOwnSystemBarsWhenPaletteChanges() {
        val theme = mutableStateOf(ColorThemePreset.LIGHT)
        lateinit var host: Window
        compose.setContent {
            host = requireNotNull(LocalActivity.current).window
            MotdTheme(themePreset = theme.value, dynamicColor = false) {
                Composer(
                    value = TextFieldValue("draft", TextRange(5)),
                    onValueChange = {},
                    onSend = {},
                    enabled = true,
                    ircFormattingEnabled = true,
                )
            }
        }

        fun assertHostBarsUnchanged() {
            val bars = WindowCompat.getInsetsController(host, host.decorView)
            assertEquals(false, bars.isAppearanceLightStatusBars)
            assertEquals(true, bars.isAppearanceLightNavigationBars)
            assertEquals(true, host.isNavigationBarContrastEnforced)
        }

        compose.runOnIdle {
            val bars = WindowCompat.getInsetsController(host, host.decorView)
            bars.isAppearanceLightStatusBars = false
            bars.isAppearanceLightNavigationBars = true
            host.isNavigationBarContrastEnforced = true
        }
        compose.onNodeWithTag("chat_composer_tools").performClick()
        compose.onNodeWithTag("chat_format_color").performScrollTo().performClick()
        val sheet = compose.onNodeWithTag("chat_composer_color_sheet").assertIsDisplayed()
        val dialog = compose.runOnIdle { checkNotNull(ShadowDialog.getLatestDialog()) }
        val window = checkNotNull(dialog.window)

        fun assertDialogBars(light: Boolean) {
            assertTrue(dialog.isShowing)
            assertSame(window, ShadowDialog.getLatestDialog().window)
            assertNotSame(host, window)
            val bars = WindowCompat.getInsetsController(window, window.decorView)
            assertEquals(light, bars.isAppearanceLightStatusBars)
            assertEquals(light, bars.isAppearanceLightNavigationBars)
            assertEquals(false, window.isNavigationBarContrastEnforced)
            assertHostBarsUnchanged()
        }

        compose.runOnIdle {
            assertDialogBars(light = true)
            theme.value = ColorThemePreset.DARK
        }
        sheet.assertIsDisplayed()
        compose.runOnIdle { assertDialogBars(light = false) }
        compose.onNodeWithTag("chat_composer_color_apply").performClick()
        sheet.assertDoesNotExist()
        compose.runOnIdle { assertHostBarsUnchanged() }
    }

    @Test
    fun clearFormattingIsTheOnlyStrikeoutToolbarAction() {
        val initial = "${IRC_BOLD}hello\nthere$IRC_BOLD"
        val draft = mutableStateOf(TextFieldValue(initial, TextRange(0, initial.length)))
        compose.setContent {
            MotdTheme {
                Composer(
                    value = draft.value,
                    onValueChange = { draft.value = it },
                    onSend = {},
                    enabled = true,
                    ircFormattingEnabled = true,
                )
            }
        }

        compose.onNodeWithTag("chat_composer_tools").performClick()
        compose.onAllNodesWithTag("chat_format_strike").assertCountEquals(0)
        compose.onNodeWithTag("chat_format_clear").performScrollTo().performClick()
        compose.runOnIdle {
            val formatted = parseIrcFormatting(draft.value.text)
            assertEquals("hello\nthere", formatted.visibleText)
            assertTrue(formatted.runs.all { it.state.isDefault })
        }
    }

    @Test
    fun richComposer_expandsAndFormatsSelectionWhilePlainComposerStaysPlain() {
        val text = "hello\nthere\nmore\nlines\nin\nthis\ndraft"
        val draft = mutableStateOf(TextFieldValue(text, TextRange(0, text.length)))
        val formattingEnabled = mutableStateOf(true)
        compose.setContent {
            MotdTheme {
                Composer(
                    value = draft.value,
                    onValueChange = { draft.value = it },
                    onSend = {},
                    enabled = true,
                    ircFormattingEnabled = formattingEnabled.value,
                )
            }
        }

        compose.onNodeWithTag("chat_composer_tools").performClick()
        compose.onNodeWithTag("chat_composer_format_expand").performScrollTo().performClick()
        compose.onNodeWithTag("chat_composer_format_toolbar").assertIsDisplayed()
        compose.onNodeWithTag("chat_format_bold").performScrollTo().performClick()
        compose.runOnIdle {
            val formatted = parseIrcFormatting(draft.value.text)
            assertEquals(text, formatted.visibleText)
            assertTrue(formatted.runs.all { it.state.bold })
        }
        compose.onNodeWithTag("chat_composer_format_expand").performScrollTo().performClick()
        compose.onNodeWithTag("chat_composer_format_toolbar").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(text, parseIrcFormatting(draft.value.text).visibleText)
            formattingEnabled.value = false
            draft.value = TextFieldValue(text)
        }
        compose.waitForIdle()
        compose.onAllNodesWithTag("chat_composer_format_expand").assertCountEquals(0)
    }

    @Test
    fun compactAndExpandedModesShareOneToolbar() {
        val draft = mutableStateOf(TextFieldValue("hello\n".repeat(8), TextRange(5)))
        compose.setContent {
            MotdTheme {
                Composer(
                    value = draft.value,
                    onValueChange = { draft.value = it },
                    onSend = {},
                    enabled = true,
                    ircFormattingEnabled = true,
                )
            }
        }

        val tools = compose.onNodeWithTag("chat_composer_tools")
        val expand = compose.onNodeWithTag("chat_composer_format_expand")
        tools.performClick()
        expand.performScrollTo().performClick().assertIsSelected()
        compose.onAllNodesWithTag("chat_composer_format_toolbar").assertCountEquals(1)
        expand.performClick()
        compose.onNodeWithTag("chat_composer_format_toolbar").assertIsDisplayed()
        expand.performScrollTo().performClick()
        tools.performClick()
        compose.onNodeWithTag("chat_composer_format_toolbar").assertDoesNotExist()
        expand.assertDoesNotExist()
        tools.performClick()
        compose.onNodeWithContentDescription("Expand rich editor").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun emojiReplacesExpandedToolsAndReturnsClosed() {
        val draft = mutableStateOf(TextFieldValue("hello\n".repeat(8), TextRange(5)))
        compose.setContent {
            MotdTheme {
                Composer(
                    value = draft.value,
                    onValueChange = { draft.value = it },
                    onSend = {},
                    enabled = true,
                    ircFormattingEnabled = true,
                )
            }
        }

        compose.onNodeWithTag("chat_composer_tools").performClick()
        compose.onNodeWithTag("chat_composer_format_expand").performScrollTo().performClick()
        compose.onNodeWithTag("chat_composer_emoji").performScrollTo().performClick()
        compose.onNodeWithTag("chat_composer_emoji_picker").assertIsDisplayed()
        compose.onNodeWithTag("chat_composer_format_toolbar").assertDoesNotExist()
        compose.onNodeWithTag("chat_composer_format_expand").assertDoesNotExist()

        compose.onNodeWithContentDescription("Close emoji picker").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("chat_composer_emoji_picker").assertIsNotDisplayed()
        compose.onNodeWithTag("chat_composer_format_toolbar").assertDoesNotExist()
    }

    @Test
    fun completedSlashCommandRendersChipWithoutChangingEditableDraftOrSend() {
        val draft = mutableStateOf(TextFieldValue())
        val formattingEnabled = mutableStateOf(true)
        var sent: String? = null
        var chipColor = Color.Unspecified
        compose.setContent {
            MotdTheme {
                chipColor = MaterialTheme.colorScheme.primary
                Composer(
                    value = draft.value,
                    onValueChange = { draft.value = it },
                    onSend = { sent = draft.value.text },
                    enabled = true,
                    ircFormattingEnabled = formattingEnabled.value,
                )
            }
        }

        val field = compose.onNodeWithTag("chat_composer_field")
        val chip = compose.onNodeWithTag("chat_composer_command_chip", useUnmergedTree = true)
        field.performTextInput("/jo")
        chip.assertDoesNotExist()
        field.performTextInput("in")
        chip.assertIsDisplayed()
        val pixels = chip.captureToImage().asAndroidBitmap()
        assertEquals(chipColor.toArgb(), pixels.getPixel(1, pixels.height / 2))
        field.performTextInput(" ")
        chip.assertIsDisplayed()
        field.performTextInput("#motd")
        field.assertTextEquals("/join #motd")
        compose.runOnIdle {
            assertEquals("/join #motd", draft.value.text)
            assertEquals(TextRange(11), draft.value.selection)
        }
        compose.onNodeWithTag("chat_composer_send").performClick()
        compose.runOnIdle { assertEquals("/join #motd", sent) }

        field.performTextReplacement("//join #motd")
        field.assertTextEquals("//join #motd")
        chip.assertDoesNotExist()
        compose.runOnIdle { assertEquals("//join #motd", draft.value.text) }

        compose.runOnIdle {
            formattingEnabled.value = false
            draft.value = TextFieldValue("/join #motd")
        }
        field.assertTextEquals("/join #motd")
        chip.assertDoesNotExist()
    }

    @Test
    fun commandParameterHintFollowsDraftWithoutChangingEditableTextOrSend() {
        val draft = mutableStateOf(TextFieldValue())
        val commandContext = mutableStateOf<Boolean?>(true)
        var sent: String? = null
        compose.setContent {
            MotdTheme {
                Composer(
                    value = draft.value,
                    onValueChange = { draft.value = it },
                    onSend = { sent = draft.value.text },
                    enabled = true,
                    ircFormattingEnabled = true,
                    composerStyle = ComposerStyle.COMPACT,
                    commandContextIsChannel = commandContext.value,
                )
            }
        }

        val field = compose.onNodeWithTag("chat_composer_field")
        val ghost = compose.onNodeWithTag("chat_composer_command_hint", useUnmergedTree = true)
        val chip = compose.onNodeWithTag("chat_composer_command_chip", useUnmergedTree = true)
        val send = compose.onNodeWithTag("chat_composer_send")

        fun assertParameterHint(
            typed: String,
            hint: String,
            inline: Boolean? = null,
        ) {
            field.assertTextEquals(typed)
            field.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, hint))
            ghost.assertIsDisplayed()
            val layouts = mutableListOf<TextLayoutResult>()
            field.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val draftBounds = chip.fetchSemanticsNode().boundsInRoot
            val caret = layouts.single().getCursorRect(typed.length)
            val ghostBounds = ghost.fetchSemanticsNode().boundsInRoot
            val belowCaret = ghostBounds.top >= draftBounds.top + caret.bottom - 1f
            inline?.let { assertEquals(!it, belowCaret) }
            assertTrue(belowCaret || ghostBounds.left > draftBounds.left + caret.right)
            assertTrue(ghostBounds.right <= field.fetchSemanticsNode().boundsInRoot.right)
        }

        field.performTextInput("/ms")
        ghost.assertDoesNotExist()
        field.performTextInput("g")
        assertParameterHint("/msg", "<nick> <message>")
        val longNickDraft = "/msg motdObserverWithALongName"
        field.performTextReplacement(longNickDraft)
        assertParameterHint(longNickDraft, "<message>", inline = false)
        field.performTextReplacement("/msg")

        compose.onNodeWithTag("chat_composer_tools").performClick()
        compose.onNodeWithTag("chat_composer_format_expand").assertDoesNotExist()
        assertParameterHint("/msg", "<nick> <message>", inline = true)
        field.performSemanticsAction(SemanticsActions.SetSelection) { it(0, 4, false) }
        ghost.assertDoesNotExist()
        field.performSemanticsAction(SemanticsActions.SetSelection) { it(4, 4, false) }
        field.performTextInput(" alice")
        assertParameterHint("/msg alice", "<message>", inline = true)
        send.performClick()
        compose.runOnIdle { assertEquals("/msg alice", sent) }

        field.performTextInput(" hello")
        ghost.assertDoesNotExist()
        field.assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.StateDescription))
        field.assertTextEquals("/msg alice hello")
        send.performClick()
        compose.runOnIdle { assertEquals("/msg alice hello", sent) }

        field.performTextReplacement("//msg")
        ghost.assertDoesNotExist()
        field.performTextReplacement("/msg")
        assertParameterHint("/msg", "<nick> <message>", inline = true)
        compose.runOnIdle { commandContext.value = null }
        ghost.assertDoesNotExist()
        field.assertTextEquals("/msg")
    }

    @Test
    fun sendDismissesComposerTools() {
        var sends = 0
        compose.setContent {
            MotdTheme {
                Composer(
                    value = TextFieldValue("hello", TextRange(5)),
                    onValueChange = {},
                    onSend = { sends++ },
                    enabled = true,
                    ircFormattingEnabled = true,
                )
            }
        }

        compose.onNodeWithTag("chat_composer_tools").performClick()
        compose.onNodeWithTag("chat_composer_send").performClick()
        compose.onNodeWithTag("chat_composer_format_toolbar").assertDoesNotExist()
        compose.runOnIdle { assertEquals(1, sends) }
    }

    @Test
    fun styleToolbarsKeepActionsReachable() {
        val draft = mutableStateOf(TextFieldValue("hello", TextRange(5)))
        val style = mutableStateOf(ComposerStyle.COMPACT)
        val formatting = mutableStateOf(false)
        val showEmoji = mutableStateOf(false)
        val showFormatting = mutableStateOf(false)
        val attachmentEnabled = mutableStateOf(true)
        val sendEnabled = mutableStateOf(false)
        val imeHeight = mutableStateOf(200)
        var attachments = 0
        var sends = 0
        var backs = 0
        var keyboardShows = 0
        var keyboardHides = 0
        var dispatcher: OnBackPressedDispatcher? = null
        var focusManager: FocusManager? = null
        val keyboard =
            object : SoftwareKeyboardController {
                override fun show() {
                    keyboardShows++
                }

                override fun hide() {
                    keyboardHides++
                }
            }
        compose.setContent {
            dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            focusManager = LocalFocusManager.current
            BackHandler { backs++ }
            CompositionLocalProvider(LocalSoftwareKeyboardController provides keyboard) {
                MotdTheme(dynamicColor = false) {
                    Composer(
                        value = draft.value,
                        onValueChange = { draft.value = it },
                        onSend = {
                            sends++
                            draft.value = TextFieldValue()
                        },
                        enabled = true,
                        sendEnabled = sendEnabled.value,
                        composerStyle = style.value,
                        currentNick = "alex",
                        showEmojiTool = showEmoji.value,
                        showFormattingTools = showFormatting.value,
                        ircFormattingEnabled = formatting.value,
                        onAttachment = if (attachmentEnabled.value) ({ attachments++ }) else null,
                        imeHeightPx = imeHeight.value,
                    )
                }
            }
        }
        val field = compose.onNodeWithTag("chat_composer_field")

        compose.onNodeWithTag("chat_composer_send").assertIsNotEnabled().performTouchInput { click() }
        compose.runOnIdle { assertEquals(0, sends) }
        compose.onNodeWithTag("chat_composer_attachment").assertDoesNotExist()
        compose.onNodeWithTag("chat_composer_tools").performClick().assertIsSelected()
        compose.onNodeWithTag("chat_composer_emoji").assertDoesNotExist()
        compose.onNodeWithTag("chat_format_bold").assertDoesNotExist()
        compose.onNodeWithTag("chat_composer_attachment").assertIsDisplayed().performClick()
        compose.runOnIdle {
            assertEquals(1, attachments)
            assertEquals("hello", draft.value.text)
            assertTrue(keyboardHides > 0)
            draft.value = TextFieldValue("hello\n".repeat(8))
            formatting.value = true
        }
        for (tag in listOf("chat_composer_attachment", "chat_composer_format_expand")) {
            compose.onAllNodesWithTag(tag).assertCountEquals(1)
            compose.onNodeWithTag(tag).performScrollTo().assertIsDisplayed()
        }
        compose
            .onNodeWithTag("chat_composer_format_expand")
            .performScrollTo()
            .performClick()
            .assertIsSelected()
        field.performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        field.performSemanticsAction(SemanticsActions.SetSelection) { it(1, 4, false) }
        compose.onNodeWithTag("chat_format_bold").performScrollTo().performClick()
        compose.runOnIdle {
            val parsed = parseIrcFormatting(draft.value.text)
            assertEquals("hello\n".repeat(8), parsed.visibleText)
            assertTrue(parsed.runs.any { it.start == 1 && it.end == 4 && it.state.enabled(IrcTextStyle.BOLD) })
            assertTrue(parsed.runs.none { (it.start < 1 || it.end > 4) && it.state.enabled(IrcTextStyle.BOLD) })
        }
        compose.runOnIdle { checkNotNull(dispatcher).onBackPressed() }
        compose.onNodeWithTag("chat_composer_format_toolbar").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(0, backs)
            style.value = ComposerStyle.LARGE
            showEmoji.value = true
            showFormatting.value = true
            focusManager?.clearFocus(force = true)
        }
        field.assertIsNotFocused()
        compose.onNodeWithTag("chat_composer_tools").assertDoesNotExist()
        compose.onNodeWithTag("chat_composer_format_toolbar").assertIsDisplayed()
        for (tag in listOf("chat_composer_attachment", "chat_composer_format_expand")) {
            compose.onAllNodesWithTag(tag).assertCountEquals(1)
        }
        compose.onNodeWithTag("chat_composer_attachment").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(2, attachments)
            checkNotNull(dispatcher).onBackPressed()
        }
        compose.runOnIdle {
            assertEquals(1, backs)
            sendEnabled.value = true
        }
        compose.onNodeWithTag("chat_composer_send").performClick()
        compose.onNodeWithTag("chat_composer_format_toolbar").assertIsDisplayed()
        compose.onNodeWithTag("chat_composer_send").assertIsNotEnabled()
        compose.runOnIdle {
            assertEquals(1, sends)
            assertEquals("", draft.value.text)
            checkNotNull(dispatcher).onBackPressed()
        }
        compose.runOnIdle { assertEquals(2, backs) }
        compose.onNodeWithTag("chat_format_bold").performScrollTo().assertIsEnabled()
        compose.onNodeWithTag("chat_composer_format_toolbar").assertIsDisplayed()

        field.performClick()
        compose.onNodeWithTag("chat_composer_emoji").performScrollTo().performClick()
        compose.runOnIdle { imeHeight.value = 0 }
        compose.onNodeWithTag("chat_composer_emoji_picker").assertIsDisplayed()
        compose.onNodeWithTag("chat_composer_format_toolbar").assertIsDisplayed()
        compose.runOnIdle { checkNotNull(dispatcher).onBackPressed() }
        compose.runOnIdle { imeHeight.value = 200 }
        compose.waitForIdle()
        compose.onNodeWithTag("chat_composer_emoji_picker").assertIsNotDisplayed()
        compose.onNodeWithTag("chat_composer_format_toolbar").assertIsDisplayed()
        compose.runOnIdle {
            assertTrue(keyboardShows > 0)
            assertEquals(2, backs)
            style.value = ComposerStyle.COMPACT
        }
        compose.onNodeWithTag("chat_composer_tools").performClick()
        compose.onNodeWithTag("chat_composer_emoji").performScrollTo().performClick()
        compose.runOnIdle { imeHeight.value = 0 }
        compose.onNodeWithTag("chat_composer_emoji_picker").assertIsDisplayed()
        compose.onNodeWithTag("chat_composer_tools").performClick()
        compose.runOnIdle { imeHeight.value = 200 }
        compose.waitForIdle()
        compose.onNodeWithTag("chat_composer_emoji_picker").assertIsNotDisplayed()
        compose.onNodeWithTag("chat_composer_format_toolbar").assertIsDisplayed()
        compose.onNodeWithTag("chat_composer_tools").performClick()
        compose.runOnIdle {
            attachmentEnabled.value = false
            formatting.value = false
            showEmoji.value = false
            showFormatting.value = false
        }
        compose.onNodeWithTag("chat_composer_tools").assertDoesNotExist()
        compose.onNodeWithTag("chat_composer_format_toolbar").assertDoesNotExist()
        compose.runOnIdle { style.value = ComposerStyle.LARGE }
        compose.onNodeWithTag("chat_composer_format_toolbar").assertDoesNotExist()
    }

    @Test
    fun colorSheet_appliesForegroundAndBackgroundAndFormattingOnlyCannotSend() {
        val draft = mutableStateOf(TextFieldValue("hello\nthere", TextRange(0, 11)))
        compose.setContent {
            MotdTheme {
                Composer(
                    value = draft.value,
                    onValueChange = { draft.value = it },
                    onSend = {},
                    enabled = true,
                    ircFormattingEnabled = true,
                )
            }
        }
        compose.onNodeWithTag("chat_composer_tools").performClick()
        compose.onNodeWithTag("chat_format_color").performScrollTo().performClick()
        compose.onNodeWithTag("chat_color_4").performClick()
        compose.onNodeWithText("Background").performClick()
        compose.onNodeWithTag("chat_color_1").performClick()
        compose.onNodeWithTag("chat_composer_color_apply").assertIsDisplayed().performClick()
        compose.runOnIdle {
            assertTrue(draft.value.text.startsWith("${IRC_COLOR}04,01"))
            val state = parseIrcFormatting(draft.value.text).runs.single().state
            assertEquals(IrcColor.Numeric(4), state.foreground)
            assertEquals(IrcColor.Numeric(1), state.background)
        }

        compose.runOnIdle { draft.value = TextFieldValue("$IRC_BOLD$IRC_BOLD") }
        compose.onNodeWithTag("chat_composer_send").assertIsNotEnabled()
    }

    @Test
    @Config(qualifiers = "w411dp-h460dp")
    fun themeColorSheetKeepsMixedRgbAndSendsReadableBackgroundOnlyColor() {
        val draft = mutableStateOf(TextFieldValue("pre sample", TextRange(4, 10)))
        var sent: String? = null
        val palette =
            PaletteColors(
                primary = "#123456",
                secondary = "#DDEEFF",
                tertiary = "#556677",
                background = "#FFFFFF",
                surface = "#FFFFFF",
                surfaceContainer = "#EEEEEE",
                onBackground = "#121212",
                onSurface = "#121212",
                onSurfaceVariant = "#333333",
                outlineVariant = "#999999",
            )
        compose.setContent {
            MotdTheme(
                dynamicColor = false,
                customPalette = PaletteDocument("composer-colors", "Composer colors", 1, light = palette),
                paletteMode = PaletteMode.LIGHT,
                adjustPaletteReadability = false,
            ) {
                Composer(
                    value = draft.value,
                    onValueChange = { draft.value = it },
                    onSend = { sent = draft.value.text },
                    enabled = true,
                    ircFormattingEnabled = true,
                )
            }
        }

        val paletteTitle = ApplicationProvider.getApplicationContext<Context>().getString(R.string.theme_color_swatches)
        val apply = compose.onNodeWithTag("chat_composer_color_apply")
        val formatColor = compose.onNodeWithTag("chat_format_color")
        val themeInk = compose.onNodeWithTag("theme_color_123456")
        val themeFill = compose.onNodeWithTag("theme_color_DDEEFF")
        val background = compose.onNodeWithText("Background")

        compose.onNodeWithTag("chat_composer_tools").performClick()
        formatColor.performScrollTo().performClick()
        compose.onNodeWithText(paletteTitle).performScrollTo()
        themeInk.assertIsDisplayed().performClick().assertIsSelected()
        background.performScrollTo().performClick()
        compose.onNodeWithTag("chat_color_4").performClick()
        apply.assertIsDisplayed().performClick()
        compose.runOnIdle {
            val raw = draft.value
            val parsed = parseIrcFormatting(raw.text)
            assertTrue(raw.text.contains("${IRC_HEX_COLOR}123456,ff0000"))
            assertEquals("pre sample", parsed.visibleText)
            assertTrue(parsed.stateAtVisible(3).isDefault)
            assertEquals(IrcColor.Hex(0x123456), parsed.stateAtVisible(4).foreground)
            assertEquals(IrcColor.Hex(0xFF0000), parsed.stateAtVisible(4).background)
            assertEquals(TextRange(4, 10), TextRange(parsed.visibleOffset(raw.selection.start), parsed.visibleOffset(raw.selection.end)))
        }

        formatColor.performScrollTo().performClick()
        compose.onNodeWithText(paletteTitle).performScrollTo()
        themeInk.assertIsSelected()
        compose.onNodeWithText("Remove colors").performClick()
        compose.runOnIdle { assertEquals("pre sample", draft.value.text) }

        formatColor.performScrollTo().performClick()
        background.performScrollTo().performClick()
        compose.onNodeWithText(paletteTitle).performScrollTo()
        themeFill.assertIsDisplayed().performClick()
        apply.assertIsDisplayed().performClick()
        compose.onNodeWithTag("chat_composer_send").performClick()
        compose.runOnIdle {
            val parsed = parseIrcFormatting(checkNotNull(sent))
            assertEquals("pre sample", parsed.visibleText)
            assertEquals(IrcColor.Hex(0x000000), parsed.stateAtVisible(4).foreground)
            assertEquals(IrcColor.Hex(0xDDEEFF), parsed.stateAtVisible(4).background)
        }
    }

    @Test
    @Config(qualifiers = "ur-rPK-ldrtl-w411dp-h891dp")
    fun urduVoiceHoldCancelsOnReleaseOverRightHandTrash() {
        var holds = 0
        var cancels = 0
        var stops = 0
        compose.setContent {
            MotdTheme {
                Composer(
                    value = TextFieldValue(),
                    onValueChange = {},
                    onSend = {},
                    enabled = true,
                    voiceEnabled = true,
                    onVoiceHoldStart = { holds++ },
                    onVoiceHoldCancel = { cancels++ },
                    onVoiceHoldStop = { stops++ },
                )
            }
        }
        val voice = compose.onNodeWithTag("chat_composer_voice")
        val field = compose.onNodeWithTag("chat_composer_field")
        val button = voice.fetchSemanticsNode().boundsInRoot
        assertTrue(button.right <= field.fetchSemanticsNode().boundsInRoot.left)
        voice.performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(1_000)
        val trash = compose.onNodeWithTag("composer_voice_discard")
        val target =
            trash
                .assertIsDisplayed()
                .fetchSemanticsNode()
                .boundsInRoot
                .center
        assertTrue(target.x > button.right)
        val hold = compose.onNodeWithTag("composer_voice_hold")
        hold.performTouchInput { moveBy(target - button.center) }
        trash.assertIsSelected()
        compose.runOnIdle { assertEquals(0, cancels) }
        hold.performTouchInput { up() }
        compose.runOnIdle {
            assertEquals(1, holds)
            assertEquals(1, cancels)
            assertEquals(0, stops)
        }
    }

    @Test
    fun semanticVoiceActivation_startsOneLockedRecordingAndStopsWhenActive() {
        var starts = 0
        var stops = 0
        var holds = 0
        var pixelsPerDp = 0f
        val recording = mutableStateOf<VoiceRecordingUi?>(null)
        val enabled = mutableStateOf(true)
        val voiceEnabled = mutableStateOf(true)
        val style = mutableStateOf(ComposerStyle.COMFORTABLE)
        compose.setContent {
            pixelsPerDp = LocalDensity.current.density
            MotdTheme {
                Composer(
                    value = TextFieldValue(),
                    onValueChange = {},
                    onSend = {},
                    enabled = enabled.value,
                    voiceEnabled = voiceEnabled.value,
                    voiceRecording = recording.value,
                    composerStyle = style.value,
                    onVoiceAccessibilityStart = {
                        starts++
                        recording.value = VoiceRecordingUi(elapsedMs = 0L, locked = true)
                    },
                    onVoiceHoldStart = {
                        holds++
                        recording.value = VoiceRecordingUi(elapsedMs = 0L, locked = false)
                    },
                    onVoiceHoldStop = {
                        stops++
                        recording.value = null
                    },
                )
            }
        }
        for (selectedStyle in listOf(ComposerStyle.COMFORTABLE, ComposerStyle.COMPACT)) {
            compose.runOnIdle { style.value = selectedStyle }
            val pill = compose.onNodeWithTag("chat_composer_pill").fetchSemanticsNode().boundsInRoot
            val voice =
                compose
                    .onNodeWithTag("chat_composer_voice")
                    .assertIsDisplayed()
                    .fetchSemanticsNode()
                    .boundsInRoot
            val field = compose.onNodeWithTag("chat_composer_field").fetchSemanticsNode().boundsInRoot
            val tools = compose.onNodeWithTag("chat_composer_tools").fetchSemanticsNode().boundsInRoot
            assertTrue(voice.left >= pill.left && voice.right < pill.right)
            assertTrue(voice.top >= pill.top && voice.bottom <= pill.bottom)
            assertTrue(voice.width >= 48 * pixelsPerDp - 0.5f && voice.height >= 48 * pixelsPerDp - 0.5f)
            assertTrue(!voice.overlaps(field) && !voice.overlaps(tools))
        }
        compose.onNodeWithTag("chat_composer_voice").performTouchInput { click(Offset(1.dp.toPx(), center.y)) }
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(0, starts) }

        compose
            .onNodeWithTag("chat_composer_voice")
            .assertHasClickAction()
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(1, starts) }

        compose.onNodeWithTag("composer_voice_switch").assertDoesNotExist()
        compose.onNodeWithTag("composer_voice_lock").assertIsSelected().assertHasNoClickAction()
        compose.onNodeWithTag("composer_voice_discard").assertHasClickAction()
        compose.onNodeWithTag("chat_composer_send").assertDoesNotExist()
        compose.onNodeWithTag("voice_stop_locked").assertHasClickAction().performTouchInput { click() }
        compose.waitForIdle()
        compose.runOnIdle {
            assertEquals(1, starts)
            assertEquals(1, stops)
        }

        compose.onNodeWithTag("chat_composer_voice").performTouchInput { down(Offset(1.dp.toPx(), center.y)) }
        compose.mainClock.advanceTimeBy(1_000)
        compose.onNodeWithTag("composer_voice_hold").performTouchInput { up() }
        compose.runOnIdle {
            assertEquals(1, holds)
            assertEquals(1, starts)
            assertEquals(2, stops)
        }

        compose.runOnIdle { enabled.value = false }
        compose
            .onNodeWithTag("chat_composer_voice")
            .assertIsNotEnabled()

        compose.runOnIdle {
            enabled.value = true
            voiceEnabled.value = false
        }
        compose.onAllNodesWithTag("chat_composer_voice").assertCountEquals(0)
        compose.runOnIdle { assertEquals(1, starts) }
    }

    private fun assertInputCornerPixels(
        image: Bitmap,
        requestedRadius: Float,
        fill: Color,
        backing: Color,
        pixelsPerDp: Float,
        label: String,
        joined: Boolean,
    ) {
        val radius = minOf(requestedRadius, image.width / 2f, image.height / 2f)
        val sampleSize = (10 * pixelsPerDp).roundToInt()
        val step = (2 * pixelsPerDp).roundToInt().coerceAtLeast(1)
        // Sample the fill on the inside of the shoulder's perimeter stroke.
        val inset = if (joined) pixelsPerDp.roundToInt() else 0
        for (y in inset until inset + sampleSize step step) {
            for (x in inset until inset + sampleSize step step) {
                val distance = hypot((radius - x - 0.5f).coerceAtLeast(0f), (radius - y - 0.5f).coerceAtLeast(0f))
                if (radius > 0 && abs(distance - radius) < 1.5f) continue
                val expected = if (radius == 0f || distance < radius) fill.toArgb() else backing.toArgb()
                val actual = image.getPixel(image.width - 1 - x, y)
                for (shift in listOf(24, 16, 8, 0)) {
                    assertEquals(
                        "$label corner ($x, $y) channel $shift",
                        ((expected ushr shift) and 255).toDouble(),
                        ((actual ushr shift) and 255).toDouble(),
                        1.0,
                    )
                }
            }
        }
    }

    private fun assertComposerFill(
        expected: Color,
        label: String,
    ) {
        val image = compose.onNodeWithTag("chat_composer_pill").captureToImage().asAndroidBitmap()
        assertEquals(label, expected.toArgb(), image.getPixel(image.width / 2, image.height / 2))
    }

    private fun composerTextLayout(): TextLayoutResult {
        val layouts = mutableListOf<TextLayoutResult>()
        compose
            .onNodeWithTag("chat_composer_field", useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        return layouts.single()
    }
}
