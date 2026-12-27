package io.github.trevarj.motd.ui.components

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertRangeInfoEquals
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertTouchHeightIsEqualTo
import androidx.compose.ui.test.assertTouchWidthIsEqualTo
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.trevarj.motd.R
import io.github.trevarj.motd.UiDispatcherResetRule
import io.github.trevarj.motd.audio.VoiceInputMode
import io.github.trevarj.motd.data.prefs.ComfortableBubbleColor
import io.github.trevarj.motd.data.prefs.ComfortableBubbleColorRole
import io.github.trevarj.motd.data.prefs.ComposerStyle
import io.github.trevarj.motd.data.prefs.EffectSurface
import io.github.trevarj.motd.data.prefs.PaletteMode
import io.github.trevarj.motd.data.prefs.SurfaceEffect
import io.github.trevarj.motd.data.prefs.SurfaceEffects
import io.github.trevarj.motd.ui.chat.VoiceRecordingUi
import io.github.trevarj.motd.ui.chat.insertDictation
import io.github.trevarj.motd.ui.theme.MotdTheme
import kotlinx.coroutines.flow.MutableSharedFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp")
class ComposerMotionUiTest {
    private val scale =
        object : MotionDurationScale {
            override var scaleFactor by mutableFloatStateOf(1f)
        }

    @get:Rule(order = 0)
    val dispatcher = UiDispatcherResetRule()

    @get:Rule(order = 1)
    val compose = createComposeRule(effectContext = scale)

    private var draft by mutableStateOf(TextFieldValue())
    private val sent = mutableListOf<String>()
    private var recordings = 0

    private fun mount() {
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                Box(Modifier.fillMaxSize().testTag("motion_scene"), contentAlignment = Alignment.BottomCenter) {
                    ComposerBottomHost(Modifier.testTag("motion_host"), PaddingValues(0.dp)) {
                        Composer(
                            value = draft,
                            onValueChange = { draft = it },
                            onSend = {
                                sent += draft.text
                                draft = TextFieldValue()
                            },
                            enabled = true,
                            voiceEnabled = true,
                            onVoiceAccessibilityStart = { recordings++ },
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
    }

    @Test
    fun midTurnTapSendsAndTheReturningTargetImmediatelyOwnsVoice() {
        mount()
        val voice = compose.onNodeWithTag("chat_composer_voice")
        val send = compose.onNodeWithTag("chat_composer_send")
        val bounds = voice.fetchSemanticsNode().boundsInRoot
        val resources = RuntimeEnvironment.getApplication().resources
        compose.onNodeWithTag("chat_composer_field").performTextInput("hello")
        compose.mainClock.advanceTimeBy(64)

        voice.assertDoesNotExist()
        send
            .assertContentDescriptionEquals(resources.getString(R.string.chat_composer_send))
            .assertTouchWidthIsEqualTo(48.dp)
            .assertTouchHeightIsEqualTo(48.dp)
        assertEquals(bounds, send.fetchSemanticsNode().boundsInRoot)
        send.performTouchInput { click() }
        compose.mainClock.advanceTimeBy(48)

        send.assertDoesNotExist()
        voice.assertContentDescriptionEquals(resources.getString(R.string.voice_record))
        assertEquals(bounds, voice.fetchSemanticsNode().boundsInRoot)
        voice.performTouchInput { click() }
        compose.runOnIdle {
            assertEquals(listOf("hello"), sent)
            assertEquals(0, recordings)
        }
        voice.performSemanticsAction(SemanticsActions.OnClick)
        compose.runOnIdle { assertEquals(1, recordings) }
    }

    @Test
    fun editingTheSameSendIntentDoesNotReplayTheFaceTurn() {
        mount()
        val field = compose.onNodeWithTag("chat_composer_field")
        val send = compose.onNodeWithTag("chat_composer_send")
        field.performTextInput("one")
        compose.mainClock.advanceTimeBy(64)
        val turning = send.captureToImage().asAndroidBitmap()
        compose.mainClock.advanceTimeBy(200)
        val settled = send.captureToImage().asAndroidBitmap()
        assertFalse(turning.sameAs(settled))
        field.performTextInput(" more")
        compose.mainClock.advanceTimeBy(64)
        assertTrue(settled.sameAs(send.captureToImage().asAndroidBitmap()))
    }

    @Test
    fun togglingToolsKeepsTheWholePillStationaryAndPreservesSelection() {
        val selection = TextFieldValue("keep this", TextRange(0, 4))
        draft = selection
        mount()
        val toggle = compose.onNodeWithTag("chat_composer_tools")
        val pill = compose.onNodeWithTag("chat_composer_pill")
        val field = compose.onNodeWithTag("chat_composer_field")
        field.performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        compose.mainClock.advanceTimeBy(64)
        val editor = field.assertIsFocused().fetchSemanticsNode()
        val bounds = editor.boundsInRoot
        val closed = pill.fetchSemanticsNode().boundsInRoot
        val host = compose.onNodeWithTag("motion_host")
        val inset = host.fetchSemanticsNode().boundsInRoot
        val send = compose.onNodeWithTag("chat_composer_send")
        val sendBounds = send.fetchSemanticsNode().boundsInRoot
        val plus = toggle.fetchSemanticsNode().boundsInRoot
        val rail = compose.onNodeWithTag("chat_composer_format_toolbar")
        val ribbon = compose.onNodeWithTag("chat_composer_tools_ribbon")
        val scene = compose.onNodeWithTag("motion_scene")
        val baseline = scene.captureToImage().asAndroidBitmap()
        val dp = compose.density.density

        fun paintedTop(): Int? {
            val current = scene.captureToImage().asAndroidBitmap()
            val x = plus.center.x.toInt()
            return ((closed.top - 76 * dp).toInt() until closed.top.toInt()).firstOrNull { y ->
                baseline.getPixel(x, y) != current.getPixel(x, y)
            }
        }

        fun assertEditorFixed() {
            val current = field.assertIsFocused().fetchSemanticsNode()
            assertEquals(editor.id, current.id)
            assertEquals(bounds, current.boundsInRoot)
            assertEquals(selection.selection, current.config[SemanticsProperties.TextSelectionRange])
            assertEquals(plus, toggle.fetchSemanticsNode().boundsInRoot)
            assertEquals(closed, pill.fetchSemanticsNode().boundsInRoot)
            assertEquals(sendBounds, send.fetchSemanticsNode().boundsInRoot)
            assertEquals(inset, host.fetchSemanticsNode().boundsInRoot)
            compose.runOnIdle { assertEquals(selection, draft) }
        }

        toggle.performClick()
        compose.mainClock.advanceTimeBy(48)
        toggle.assertIsSelected()
        val hitBand = ribbon.fetchSemanticsNode().boundsInRoot
        val rising = requireNotNull(paintedTop())
        assertTrue("The ribbon enters from below", rising > (closed.top - 76 * dp).toInt())
        assertEditorFixed()
        toggle.performClick()
        compose.mainClock.advanceTimeBy(32)
        toggle.assertIsNotSelected()
        rail.assertDoesNotExist()
        val reversing = requireNotNull(paintedTop())
        compose.mainClock.advanceTimeBy(32)
        val returning = requireNotNull(paintedTop())
        assertTrue("The retiring surface moves down while its controls are absent", returning >= reversing)
        assertEditorFixed()
        toggle.performClick()
        compose.mainClock.advanceTimeByFrame()
        assertEquals(hitBand, ribbon.fetchSemanticsNode().boundsInRoot)
        assertTrue("The reversing ribbon is still painted", paintedTop() != null)
        compose.mainClock.advanceTimeBy(256)
        val settled = ribbon.fetchSemanticsNode().boundsInRoot
        assertEquals(hitBand, settled)
        assertEquals(4 * dp, settled.left - closed.left, 1f)
        assertEquals(8 * dp, closed.top - settled.bottom, 1f)
        assertTrue(requireNotNull(paintedTop()) < returning)
        assertEditorFixed()
        toggle.performClick()
        compose.mainClock.advanceTimeBy(240)
        assertEquals(null, paintedTop())
        assertEditorFixed()
    }

    @Test
    fun closingToolsRetiresTheirPhysicalHitTargetsImmediately() {
        var invites = 0
        var outside = 0
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                    Box(Modifier.fillMaxSize().clickable { outside++ })
                    ComposerBottomHost(Modifier, PaddingValues(0.dp)) {
                        Composer(
                            value = TextFieldValue("draft"),
                            onValueChange = {},
                            onSend = {},
                            enabled = true,
                            onCallInvite = { invites++ },
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        val toggle = compose.onNodeWithTag("chat_composer_tools")
        val invite = compose.onNodeWithTag("chat_composer_call_invite", useUnmergedTree = true)
        toggle.performClick()
        compose.mainClock.advanceTimeBy(256)
        val target = invite.fetchSemanticsNode().boundsInRoot.center
        toggle.performClick()
        compose.mainClock.advanceTimeByFrame()
        invite.assertDoesNotExist()
        compose.onRoot().performTouchInput { click(target) }
        compose.runOnIdle {
            assertEquals(0, invites)
            assertEquals(1, outside)
        }
        toggle.performClick()
        compose.mainClock.advanceTimeByFrame()
        invite.performTouchInput { click() }
        compose.runOnIdle { assertEquals(1, invites) }
    }

    private fun mountDictation() {
        var finishing by mutableStateOf(false)
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                Composer(
                    value = draft,
                    onValueChange = { draft = it },
                    onSend = {},
                    enabled = true,
                    composerStyle = ComposerStyle.LARGE,
                    dictation = ComposerDictationActions({ false }, { finishing = true }, {}, !finishing, finishing),
                )
            }
        }
    }

    private fun hasListeningGlyphShimmer(): Boolean {
        val layouts = mutableListOf<TextLayoutResult>()
        compose
            .onNodeWithTag("composer_dictation_listening_hint")
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(layouts)) }
        return layouts
            .single()
            .layoutInput
            .text
            .spanStyles
            .any { it.item.brush is ShaderBrush }
    }

    @Test
    fun listeningLightGivesWayToProgressInTheStopSlot() {
        mountDictation()
        val resources = RuntimeEnvironment.getApplication().resources
        val hint = compose.onNodeWithTag("composer_dictation_listening_hint")
        val panel = compose.onNodeWithTag("composer_dictation_panel")
        val stop = compose.onNodeWithTag("composer_dictation_stop")
        val cancel = compose.onNodeWithTag("composer_voice_discard")
        val listening = resources.getString(R.string.composer_dictation_listening)
        hint.assertTextEquals(listening).assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.LiveRegion))
        panel.assertContentDescriptionEquals(listening)
        assertEquals(LiveRegionMode.Polite, panel.fetchSemanticsNode().config[SemanticsProperties.LiveRegion])
        val stopBounds = stop.fetchSemanticsNode().boundsInRoot
        val cancelBounds = cancel.fetchSemanticsNode().boundsInRoot
        assertTrue(hasListeningGlyphShimmer())

        stop.performClick()
        val finishing = resources.getString(R.string.composer_dictation_finishing)
        hint.assertDoesNotExist()
        compose.onNodeWithText(finishing).assertDoesNotExist()
        panel.assertContentDescriptionEquals(finishing)
        assertEquals(LiveRegionMode.Polite, panel.fetchSemanticsNode().config[SemanticsProperties.LiveRegion])
        stop.assertIsNotEnabled().assertHasNoClickAction().assertRangeInfoEquals(ProgressBarRangeInfo.Indeterminate)
        assertEquals(stopBounds, stop.fetchSemanticsNode().boundsInRoot)
        assertEquals(cancelBounds, cancel.fetchSemanticsNode().boundsInRoot)
    }

    @Test
    fun listeningLightDoesNotAnimateWhenTheSystemDisablesMotion() {
        scale.scaleFactor = 0f
        mountDictation()
        compose
            .onNodeWithTag("composer_dictation_listening_hint")
            .assertTextEquals(RuntimeEnvironment.getApplication().resources.getString(R.string.composer_dictation_listening))
        assertFalse(hasListeningGlyphShimmer())
        val stop = compose.onNodeWithTag("composer_dictation_stop")
        compose.mainClock.autoAdvance = false
        stop.performTouchInput { click() }
        compose.mainClock.advanceTimeBy(48)
        stop.assertIsNotEnabled().assertHasNoClickAction().assertRangeInfoEquals(ProgressBarRangeInfo.Indeterminate)
        val still = frame()
        compose.mainClock.advanceTimeBy(240)
        assertTrue(still.sameAs(frame()))
    }

    @Test
    @Config(sdk = [30, 35])
    fun voiceAndDictationClipOneInputBackdropToTheRaisedShoulder() {
        scale.scaleFactor = 0f
        var voice by mutableStateOf(true)
        var recording by mutableStateOf<VoiceRecordingUi?>(null)
        var listening by mutableStateOf(false)
        var effects by mutableStateOf(SurfaceEffects())
        compose.setContent {
            MotdTheme(
                dynamicColor = false,
                receivedBubbleColor = ComfortableBubbleColor(ComfortableBubbleColorRole.CUSTOM, Color.Blue.toArgb()),
                surfaceEffects = effects,
            ) {
                val wallpaper = rememberSurfaceBackdropSource()
                val timeline = rememberSurfaceBackdropSource(wallpaper)
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                    Box(Modifier.matchParentSize().captureSurfaceBackdrop(wallpaper).background(Color.White))
                    Box(Modifier.matchParentSize().captureSurfaceBackdrop(timeline))
                    Box(Modifier.matchParentSize().background(Color.Yellow))
                    SurfaceBackdropPage(timeline) {
                        CompositionLocalProvider(LocalLayoutDirection provides if (voice) LayoutDirection.Ltr else LayoutDirection.Rtl) {
                            Composer(
                                value = draft,
                                onValueChange = { draft = it },
                                onSend = {},
                                enabled = true,
                                voiceEnabled = voice,
                                voiceRecording = recording,
                                onVoiceAccessibilityStart = { recording = VoiceRecordingUi(1200L, locked = true) },
                                onVoiceHoldCancel = { recording = null },
                                dictation =
                                    if (voice) {
                                        null
                                    } else {
                                        ComposerDictationActions(
                                            onStart = {
                                                listening = true
                                                true
                                            },
                                            onStop = {},
                                            onCancel = { listening = false },
                                            listening = listening,
                                            finishing = false,
                                        )
                                    },
                            )
                        }
                    }
                }
            }
        }
        for (record in listOf(true, false)) {
            compose.runOnIdle { voice = record }
            compose.onNodeWithTag("chat_composer_voice").performSemanticsAction(SemanticsActions.OnClick)
            val lock =
                compose
                    .onNodeWithTag("composer_voice_lock")
                    .assertIsSelected()
                    .fetchSemanticsNode()
                    .boundsInRoot.center
            val stop =
                compose
                    .onNodeWithTag(if (record) "voice_stop_locked" else "composer_dictation_stop")
                    .fetchSemanticsNode()
                    .boundsInRoot.center
            val neck = (lock + stop) / 2f
            val outside = neck + Offset((if (record) -140f else 140f) * compose.density.density, 0f)
            for ((percent, enabled) in listOf(40 to true, 0 to true, 100 to true, 40 to false, 0 to false)) {
                compose.runOnIdle {
                    effects = SurfaceEffects(enabled, mapOf(EffectSurface.INPUT_BAR to SurfaceEffect(percent, 20)))
                }
                val image = frame()
                val label = "voice=$record $percent% enabled=$enabled"
                val expected =
                    when {
                        percent == 0 -> Color.Yellow
                        !enabled || percent == 100 -> Color.Blue
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> Color(0xFF9999FF)
                        else -> Color(0xFF999966)
                    }
                assertEquals("$label cutout", Color.Yellow.toArgb(), image.getPixel(outside.x.toInt(), outside.y.toInt()))
                val actual = image.getPixel(neck.x.toInt(), neck.y.toInt())
                for (shift in 0..16 step 8) {
                    assertEquals("$label neck", (expected.toArgb() ushr shift and 255).toDouble(), (actual ushr shift and 255).toDouble(), 2.0)
                }
            }
            compose.onNodeWithTag("composer_voice_discard").performSemanticsAction(SemanticsActions.OnClick)
        }
    }

    @Test
    fun recordingRimKeepsTravelingFromHoldThroughLock() = checkCaptureRim(VoiceInputMode.MESSAGE)

    @Test
    fun dictationRimKeepsTravelingFromHoldThroughLock() = checkCaptureRim(VoiceInputMode.DICTATION)

    private fun checkCaptureRim(mode: VoiceInputMode) {
        val record = mode == VoiceInputMode.MESSAGE
        val fill = Color(0xFF151B1E)
        var recording by mutableStateOf<VoiceRecordingUi?>(null)
        var listening by mutableStateOf(false)
        var finishing by mutableStateOf(false)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            MotdTheme(
                dynamicColor = false,
                paletteMode = PaletteMode.DARK,
                receivedBubbleColor = ComfortableBubbleColor(ComfortableBubbleColorRole.CUSTOM, fill.toArgb()),
                surfaceEffects = SurfaceEffects(true, mapOf(EffectSurface.INPUT_BAR to SurfaceEffect(if (record) 40 else 0, 20))),
            ) {
                Box(Modifier.fillMaxSize().background(fill), contentAlignment = Alignment.BottomCenter) {
                    Composer(
                        value = draft,
                        onValueChange = { draft = it },
                        onSend = {},
                        enabled = true,
                        voiceEnabled = true,
                        voiceInputMode = mode,
                        voiceRecording = recording,
                        onVoiceHoldStart = { recording = VoiceRecordingUi(1200L, locked = false) },
                        onVoiceLock = { recording = checkNotNull(recording).copy(locked = true) },
                        onVoiceHoldStop = { recording = null },
                        dictation =
                            ComposerDictationActions(
                                onStart = {
                                    listening = true
                                    true
                                },
                                onStop = {
                                    listening = false
                                    finishing = true
                                },
                                onCancel = { listening = false },
                                listening = listening,
                                finishing = finishing,
                                onSwitchToVoice = { error("Lock must not switch modes") },
                            ),
                    )
                }
            }
        }
        val mic = compose.onNodeWithTag("chat_composer_voice")
        val grip = mic.fetchSemanticsNode().boundsInRoot.center
        mic.performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(1_088)
        compose.onNodeWithTag("composer_voice_hold").assertExists()
        val lock = compose.onNodeWithTag("composer_voice_lock").assertIsNotSelected()
        val upper = lock.fetchSemanticsNode().boundsInRoot.center
        val alternate =
            compose
                .onNodeWithTag("composer_voice_switch")
                .fetchSemanticsNode()
                .boundsInRoot.center
        val inset = with(compose.density) { 26.dp.roundToPx() }.toFloat()
        val top = (upper + alternate) / 2f - Offset(0f, inset)
        val edge = Offset(upper.x + inset, (upper.y + grip.y) / 2f)
        val inside = edge - Offset(with(compose.density) { 12.dp.toPx() }, 0f)

        fun sample(): RimPixels {
            val image = frame()
            return RimPixels(
                rimBrightness(image, top, horizontal = true),
                rimBrightness(image, edge, horizontal = false),
                image.getPixel(inside.x.toInt(), inside.y.toInt()),
            )
        }

        fun sweep(): List<RimPixels> =
            List(9) {
                sample().also { compose.mainClock.advanceTimeBy(320) }
            }

        fun assertSweep(samples: List<RimPixels>) {
            assertTrue("$mode did not light the raised top: $samples", samples.maxOf { it.top } - samples.minOf { it.top } > 30)
            assertTrue("$mode did not light the side of the neck: $samples", samples.maxOf { it.edge } - samples.minOf { it.edge } > 30)
            assertEquals("Only the contour should move", 1, samples.map { it.inside }.distinct().size)
        }

        val held = sweep()
        assertSweep(held)
        val base = held.minOf { it.top }
        val peak = held.maxOf { it.top } - base

        fun seekCrest(): RimPixels {
            var brightest = 0
            repeat(28) {
                val pixels = sample()
                if (pixels.top > base + peak * 3 / 4) return pixels
                brightest = maxOf(brightest, pixels.top)
                compose.mainClock.advanceTimeBy(96)
            }
            error("$mode did not return to the raised top: brightest=$brightest, base=$base, peak=$peak")
        }

        seekCrest()
        compose.onRoot().performTouchInput { moveTo(upper) }
        compose.mainClock.advanceTimeBy(32)
        lock.assertIsSelected()
        assertTrue("Lock must not restart at the bottom of the contour", sample().top > base + peak / 2)
        compose.onRoot().performTouchInput { up() }
        val stop = compose.onNodeWithTag(if (record) "voice_stop_locked" else "composer_dictation_stop").assertHasClickAction()

        compose.mainClock.advanceTimeBy(3_200)
        assertSweep(sweep())
        compose.runOnIdle {
            scale.scaleFactor = 0f
            Snapshot.sendApplyNotifications()
        }
        compose.mainClock.advanceTimeBy(64)
        val still = sample()
        assertTrue("Reduced motion keeps a visible outline", still.top > (fill.red + fill.green + fill.blue) * 255f + 15f)
        compose.mainClock.advanceTimeBy(640)
        assertEquals(still, sample())

        compose.runOnIdle {
            scale.scaleFactor = 1f
            Snapshot.sendApplyNotifications()
        }
        compose.mainClock.advanceTimeBy(32)
        seekCrest()
        stop.performSemanticsAction(SemanticsActions.OnClick)
        compose.mainClock.advanceTimeByFrame()
        if (record) stop.assertDoesNotExist() else stop.assertIsNotEnabled()
        val ended = sample()
        assertTrue("Ending capture must remove the current crest", ended.top <= base)
        compose.mainClock.advanceTimeBy(560)
        assertEquals(ended, sample())
    }

    private data class RimPixels(
        val top: Int,
        val edge: Int,
        val inside: Int,
    )

    private fun rimBrightness(
        image: Bitmap,
        center: Offset,
        horizontal: Boolean,
    ): Int {
        val across = with(compose.density) { 22.dp.roundToPx() }
        val depth = with(compose.density) { 2.dp.roundToPx() }
        val x = center.x.toInt()
        val y = center.y.toInt()
        var brightest = 0
        for (u in -across..across) {
            for (v in -depth..depth) {
                val pixel = image.getPixel(x + if (horizontal) u else v, y + if (horizontal) v else u)
                val brightness = (pixel ushr 16 and 255) + (pixel ushr 8 and 255) + (pixel and 255)
                brightest = maxOf(brightest, brightness)
            }
        }
        return brightest
    }

    private fun SemanticsNodeInteraction.captureGlyph(): Bitmap {
        val image = captureToImage().asAndroidBitmap()
        return Bitmap.createBitmap(image, image.width / 4, image.height / 4, image.width / 2, image.height / 2)
    }

    @Test
    fun alreadyLockedCaptureKeepsAFixedRedTargetWithAndWithoutMotion() {
        compose.mainClock.autoAdvance = false
        mountDictation()
        compose.mainClock.advanceTimeBy(200)
        val lock = compose.onNodeWithTag("composer_voice_lock").assertIsSelected().assertHasNoClickAction()
        val bounds = lock.fetchSemanticsNode().boundsInRoot
        val before = lock.captureGlyph()
        compose.mainClock.advanceTimeBy(480)
        assertTrue(before.sameAs(lock.captureGlyph()))
        compose.runOnIdle { scale.scaleFactor = 0f }
        compose.mainClock.advanceTimeBy(64)
        val still = lock.captureGlyph()
        assertTrue(
            (0 until still.height).any { y ->
                (0 until still.width).any { x ->
                    val color = still.getColor(x, y)
                    color.red() > maxOf(color.green(), color.blue()) + 0.15f
                }
            },
        )
        compose.mainClock.advanceTimeBy(600)
        assertEquals(bounds, lock.fetchSemanticsNode().boundsInRoot)
        assertTrue(still.sameAs(lock.captureGlyph()))
        compose.onNodeWithTag("composer_dictation_stop").performTouchInput { click() }
        compose.mainClock.advanceTimeBy(64)
        lock.assertDoesNotExist()
    }

    @Test
    fun committedLockSeatsOnceWithoutMovingTheSwitchOrChangingItsTarget() {
        var recording by mutableStateOf<VoiceRecordingUi?>(null)
        var requests = 0
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                    Composer(
                        value = draft,
                        onValueChange = { draft = it },
                        onSend = { error("Lock must not send") },
                        enabled = true,
                        composerStyle = ComposerStyle.COMPACT,
                        voiceEnabled = true,
                        voiceRecording = recording,
                        onVoiceHoldStart = { recording = VoiceRecordingUi(1200L, locked = false) },
                        onVoiceLock = { requests++ },
                        dictation = ComposerDictationActions({ false }, {}, {}, false, false),
                    )
                }
            }
        }
        compose.onNodeWithTag("chat_composer_voice").performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(1_000)
        val lock = compose.onNodeWithTag("composer_voice_lock").assertIsNotSelected()
        val bounds = lock.fetchSemanticsNode().boundsInRoot
        val switch = compose.onNodeWithTag("composer_voice_switch")
        val alternate = switch.fetchSemanticsNode().boundsInRoot
        val root = compose.onRoot()
        root.performTouchInput { moveTo(bounds.center) }
        compose.runOnIdle { assertEquals(1, requests) }
        lock.assertIsNotSelected()
        compose.mainClock.autoAdvance = false
        compose.mainClock.advanceTimeBy(208)
        val open = lock.assertIsNotSelected().captureGlyph()
        compose.mainClock.advanceTimeBy(112)
        assertTrue(open.sameAs(lock.captureGlyph()))
        compose.runOnIdle {
            assertEquals(1, requests)
            recording = checkNotNull(recording).copy(locked = true)
            Snapshot.sendApplyNotifications()
        }
        compose.mainClock.advanceTimeBy(48)
        lock
            .assertIsSelected()
            .assertHasNoClickAction()
            .assertTouchWidthIsEqualTo(48.dp)
            .assertTouchHeightIsEqualTo(48.dp)
        assertEquals(bounds, lock.fetchSemanticsNode().boundsInRoot)
        val swing = lock.captureGlyph()
        val other = switch.captureGlyph()
        root.performTouchInput { up() }
        compose.mainClock.advanceTimeBy(64)
        val seat = lock.captureGlyph()
        assertFalse(swing.sameAs(seat))
        assertTrue(other.sameAs(switch.captureGlyph()))
        compose.mainClock.advanceTimeBy(176)
        val settled = lock.captureGlyph()
        assertFalse(seat.sameAs(settled))
        assertFalse(open.sameAs(settled))
        compose.runOnIdle { recording = checkNotNull(recording).copy(elapsedMs = 3200L) }
        compose.mainClock.advanceTimeBy(640)
        assertTrue(settled.sameAs(lock.captureGlyph()))
        assertEquals(bounds, lock.fetchSemanticsNode().boundsInRoot)
        assertEquals(alternate, switch.fetchSemanticsNode().boundsInRoot)
        compose.runOnIdle { assertEquals(1, requests) }
    }

    @Test
    fun directDictationSlideWithMotionDisabledLocksWithoutARevealOrASecondMove() {
        scale.scaleFactor = 0f
        mountSpokenPreview()
        compose.mainClock.autoAdvance = true
        val origin =
            compose
                .onNodeWithTag("chat_composer_voice")
                .fetchSemanticsNode()
                .boundsInRoot.center
        val root = compose.onRoot()
        root.performTouchInput {
            down(origin)
            moveBy(Offset(0f, -94.dp.toPx()))
        }
        compose.onNodeWithTag("composer_voice_lock").assertIsSelected()
        val stop = compose.onNodeWithTag("composer_dictation_stop").assertHasClickAction()
        root.performTouchInput {
            moveTo(origin)
            up()
        }
        stop.assertHasClickAction()
        compose.runOnIdle {
            assertEquals(0, stops)
            assertEquals(0, cancellations)
            assertTrue(sent.isEmpty())
        }
        stop.performClick()
        compose.runOnIdle { assertEquals(1, stops) }
    }

    private var cancellations = 0
    private var stops = 0

    private fun frame() = compose.onRoot().captureToImage().asAndroidBitmap()

    // Compare the painted ring around a measured face, excluding the progress indicator,
    // the returning glyph, or any other content that legitimately changes independently.
    private fun changes(
        before: Bitmap,
        after: Bitmap,
        center: Offset,
        innerDp: Int,
        outerDp: Int,
    ): Int {
        val inner = with(compose.density) { innerDp.dp.toPx() }
        val outer = with(compose.density) { outerDp.dp.toPx() }
        var count = 0
        for (y in maxOf(0, (center.y - outer).toInt())..minOf(before.height - 1, (center.y + outer).toInt())) {
            for (x in maxOf(0, (center.x - outer).toInt())..minOf(before.width - 1, (center.x + outer).toInt())) {
                val distance = (Offset(x + 0.5f, y + 0.5f) - center).getDistanceSquared()
                if (distance in inner * inner..outer * outer && before.getPixel(x, y) != after.getPixel(x, y)) count++
            }
        }
        return count
    }

    private fun assertEditorInk(
        before: Bitmap,
        after: Bitmap,
        end: Int = before.width,
    ) {
        assertEquals(before.width, after.width)
        assertEquals(before.height, after.height)
        val rim = with(compose.density) { 2.dp.roundToPx() }
        for (y in rim until before.height - rim) {
            for (x in 0 until end) assertEquals(before.getPixel(x, y), after.getPixel(x, y))
        }
    }

    private fun mountSpokenPreview(hasWords: () -> Boolean = { true }) {
        val original = "mine          old"
        draft = TextFieldValue(original, TextRange(original.length, original.length - 3))
        var listening by mutableStateOf(false)
        var finishing by mutableStateOf(false)
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                    Composer(
                        value = draft,
                        onValueChange = { draft = it },
                        onSend = { sent += draft.text },
                        enabled = true,
                        dictation =
                            ComposerDictationActions(
                                onStart = {
                                    listening = true
                                    true
                                },
                                onStop = {
                                    stops++
                                    listening = false
                                    finishing = true
                                },
                                onCancel = {
                                    cancellations++
                                    listening = false
                                    finishing = false
                                },
                                listening = listening,
                                finishing = finishing,
                                provisionalText = if (hasWords()) "words" else "",
                                preview = if (hasWords() && (listening || finishing)) draft.insertDictation("new words") else null,
                            ),
                    )
                }
            }
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
    }

    private fun startDictating() {
        compose.mainClock.autoAdvance = true
        compose.onNodeWithTag("chat_composer_voice").performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithTag("composer_dictation_preview").assertTextEquals("mine          new words")
        compose.mainClock.autoAdvance = false
    }

    @Test
    fun lockedDiscardBreaksUpOnlySpokenInkAndRestoresTheDraftImmediately() {
        mountSpokenPreview()
        val field = compose.onNodeWithTag("chat_composer_field")
        val original = draft
        val before = field.captureToImage().asAndroidBitmap()
        val left = field.fetchSemanticsNode().boundsInRoot.left
        startDictating()
        val preview = compose.onNodeWithTag("composer_dictation_preview")
        val layouts = mutableListOf<TextLayoutResult>()
        preview.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(layouts)) }
        val typedEnd = (preview.fetchSemanticsNode().boundsInRoot.left - left + layouts.single().getBoundingBox(3).right).toInt()
        val trash = compose.onNodeWithTag("composer_voice_discard")
        val bounds = trash.fetchSemanticsNode().boundsInRoot
        val resting = trash.captureToImage().asAndroidBitmap()
        trash.performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(180)
        assertFalse(resting.sameAs(trash.captureToImage().asAndroidBitmap()))
        assertEquals(bounds, trash.fetchSemanticsNode().boundsInRoot)
        trash.performTouchInput { up() }
        compose.runOnIdle {
            assertEquals(1, cancellations)
            assertEquals(0, stops)
            assertEquals(original, draft)
            assertTrue(sent.isEmpty())
        }
        compose.mainClock.advanceTimeBy(96)
        preview.assertDoesNotExist()
        field.assertTextEquals(original.text)
        val breaking = field.captureToImage().asAndroidBitmap()
        assertFalse(before.sameAs(breaking))
        assertEditorInk(before, breaking, typedEnd)
        compose.mainClock.advanceTimeBy(96)
        assertFalse(breaking.sameAs(field.captureToImage().asAndroidBitmap()))
        compose.mainClock.advanceTimeBy(800)
        assertTrue(before.sameAs(field.captureToImage().asAndroidBitmap()))
    }

    @Test
    fun newDictationInterruptsTheCatchAndAnEmptyDiscardNeverReplaysTheOldWords() {
        var words by mutableStateOf(true)
        mountSpokenPreview { words }
        val original = draft
        val field = compose.onNodeWithTag("chat_composer_field")
        val restored = field.captureToImage().asAndroidBitmap()
        val before = frame()
        val trash = compose.onNodeWithTag("composer_voice_discard")
        startDictating()
        val native = frame()
        trash.performTouchInput { click() }
        compose.mainClock.advanceTimeBy(128)
        assertFalse(restored.sameAs(field.captureToImage().asAndroidBitmap()))
        compose.runOnIdle { words = false }
        compose.onNodeWithTag("chat_composer_voice").performSemanticsAction(SemanticsActions.OnClick)
        compose.mainClock.advanceTimeBy(224)
        compose.onNodeWithTag("composer_dictation_listening_hint").assertExists()
        val bin = trash.fetchSemanticsNode().boundsInRoot.center
        assertEquals("The new capture shows its native glyph, not the old open bin", 0, changes(native, frame(), bin, 0, 15))
        trash.performTouchInput { click() }
        compose.mainClock.advanceTimeBy(96)
        trash.assertDoesNotExist()
        assertTrue(changes(before, frame(), bin, 0, 15) > 0)
        assertEditorInk(restored, field.captureToImage().asAndroidBitmap())
        compose.runOnIdle {
            assertEquals(2, cancellations)
            assertEquals(original, draft)
        }
        field.performTextInput("now")
        compose.mainClock.advanceTimeByFrame()
        field.assertTextEquals("mine          now")
        compose.onNodeWithTag("chat_composer_tools").assertExists()
        assertEquals(0, changes(before, frame(), bin, 0, 15))
    }

    @Test
    fun stopConvergesOnTheTypedDraftMicWhileProgressIsAlreadyInItsSlot() {
        mountSpokenPreview()
        val mic = compose.onNodeWithTag("chat_composer_voice").fetchSemanticsNode().boundsInRoot
        compose.onNodeWithTag("chat_composer_send").assertExists()
        startDictating()
        val stop = compose.onNodeWithTag("composer_dictation_stop")
        assertEquals(mic, stop.fetchSemanticsNode().boundsInRoot)
        stop.performSemanticsAction(SemanticsActions.OnClick)
        compose.runOnIdle {
            assertEquals(1, stops)
            Snapshot.sendApplyNotifications()
        }
        compose.mainClock.advanceTimeBy(48)
        stop.assertIsNotEnabled().assertHasNoClickAction().assertRangeInfoEquals(ProgressBarRangeInfo.Indeterminate)
        assertEquals(mic, stop.fetchSemanticsNode().boundsInRoot)
        val approaching = frame()
        compose.mainClock.advanceTimeBy(128)
        val braking = frame()
        compose.mainClock.advanceTimeBy(96)
        val settled = frame()
        assertTrue(changes(approaching, settled, mic.center, 26, 40) > 0)
        assertEquals(0, changes(braking, settled, mic.center, 25, 40))
        assertTrue(changes(braking, settled, mic.center, 14, 22) > 0)
        compose.mainClock.advanceTimeBy(240)
        assertEquals(0, changes(settled, frame(), mic.center, 14, 40))
        compose.runOnIdle {
            assertEquals(1, stops)
            assertEquals(0, cancellations)
            assertTrue(sent.isEmpty())
        }
    }

    @Test
    fun discardingDuringFinishingReplacesTheBrakeWithTheSpokenCatch() {
        mountSpokenPreview()
        val original = draft
        val before = frame()
        startDictating()
        val stop = compose.onNodeWithTag("composer_dictation_stop")
        val grip = stop.fetchSemanticsNode().boundsInRoot.center
        val trash = compose.onNodeWithTag("composer_voice_discard")
        val origin = trash.fetchSemanticsNode().boundsInRoot.center
        val preview = compose.onNodeWithTag("composer_dictation_preview")
        val layouts = mutableListOf<TextLayoutResult>()
        preview.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(layouts)) }
        val layout = layouts.single()
        val spoken = preview.fetchSemanticsNode().boundsInRoot.topLeft + layout.getBoundingBox(layout.layoutInput.text.lastIndex - 2).center
        stop.performTouchInput { click() }
        compose.mainClock.advanceTimeBy(48)
        stop.assertIsNotEnabled()
        trash.performSemanticsAction(SemanticsActions.OnClick)
        compose.runOnIdle {
            assertEquals(1, cancellations)
            Snapshot.sendApplyNotifications()
        }
        compose.mainClock.advanceTimeBy(48)
        compose.onNodeWithTag("chat_composer_field").assertTextEquals(original.text)
        val near = frame()
        assertTrue(changes(before, near, spoken, 0, 18) > 0)
        assertTrue(changes(before, near, origin, 0, 12) > 0)
        compose.mainClock.advanceTimeBy(144)
        val far = frame()
        assertEquals(0, changes(near, far, grip, 13, 35))
        val lifted = spoken - Offset(12f, 22f) * compose.density.density
        assertTrue(changes(before, far, lifted, 0, 24) > 0)
        assertTrue(changes(near, far, origin, 14, 28) > 0)
        compose.mainClock.advanceTimeBy(800)
        assertTrue(before.sameAs(frame()))
        compose.runOnIdle {
            assertEquals(original, draft)
            assertEquals(1, stops)
            assertEquals(1, cancellations)
            assertTrue(sent.isEmpty())
        }
    }

    @Test
    fun releasingVoiceBrakesAtTheGripEvenWhenReviewRemovesTheMic() {
        var recording by mutableStateOf<VoiceRecordingUi?>(null)
        var reviewing by mutableStateOf(false)
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                    Composer(
                        value = draft,
                        onValueChange = { draft = it },
                        onSend = { sent += draft.text },
                        enabled = true,
                        voiceEnabled = !reviewing,
                        voiceRecording = recording,
                        onVoiceHoldStart = { recording = VoiceRecordingUi(1200L, locked = false) },
                        onVoiceHoldStop = {
                            stops++
                            recording = null
                            reviewing = true
                        },
                        onVoiceHoldCancel = { error("Backtracking is not a discard") },
                        placeholder = "",
                    )
                }
            }
        }
        val mic = compose.onNodeWithTag("chat_composer_voice")
        val grip = mic.fetchSemanticsNode().boundsInRoot.center
        mic.performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(1_000)
        val trash = compose.onNodeWithTag("composer_voice_discard")
        val target = trash.fetchSemanticsNode().boundsInRoot.center
        val root = compose.onRoot()
        root.performTouchInput { moveTo(target) }
        trash.assertIsSelected()
        root.performTouchInput { moveTo(grip) }
        trash.assertIsNotSelected()
        compose.mainClock.autoAdvance = false
        root.performTouchInput { up() }
        compose.runOnIdle {
            assertTrue(reviewing)
            assertEquals(1, stops)
            assertTrue(sent.isEmpty())
        }
        compose.mainClock.advanceTimeBy(48)
        mic.assertDoesNotExist()
        val approaching = frame()
        compose.mainClock.advanceTimeBy(256)
        val settled = frame()
        assertTrue(changes(approaching, settled, grip, 26, 40) > 0)
        assertEquals(0, changes(approaching, settled, target, 0, 40))
    }

    @Test
    fun heldDiscardKeepsTheMeasuredShoulderUntilTheBinClosesThenReshapesTheSameEditor() {
        var recording by mutableStateOf<VoiceRecordingUi?>(null)
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                    ComposerBottomHost(Modifier, PaddingValues(0.dp)) {
                        Composer(
                            value = draft,
                            onValueChange = { draft = it },
                            onSend = { error("Discard must not send") },
                            enabled = true,
                            voiceEnabled = true,
                            voiceRecording = recording,
                            onAttachment = { error("Hidden attachment is not a target") },
                            onVoiceHoldStart = {
                                recordings++
                                recording = VoiceRecordingUi(1200L, locked = false)
                            },
                            onVoiceAccessibilityStart = { error("Discard must not activate the mic") },
                            onVoiceHoldStop = { error("Discard must not stage voice") },
                            onVoiceHoldCancel = {
                                cancellations++
                                recording = null
                            },
                            dictation = ComposerDictationActions({ error("The retired switch must not dictate") }, {}, {}, false, false),
                        )
                    }
                }
            }
        }
        val root = compose.onRoot()
        val field = compose.onNodeWithTag("chat_composer_field")
        val editor = field.fetchSemanticsNode()
        val area = editor.boundsInRoot
        val mic = compose.onNodeWithTag("chat_composer_voice")
        val grip = mic.fetchSemanticsNode().boundsInRoot
        val original = frame()
        mic.performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(1_000)
        val trash = compose.onNodeWithTag("composer_voice_discard")
        val bin = trash.fetchSemanticsNode().boundsInRoot.center
        val upper =
            compose
                .onNodeWithTag("composer_voice_lock")
                .fetchSemanticsNode()
                .boundsInRoot.center
        val other =
            compose
                .onNodeWithTag("composer_voice_switch")
                .fetchSemanticsNode()
                .boundsInRoot.center
        root.performTouchInput { moveTo(bin) }
        trash.assertIsSelected()
        val held = frame()
        val dp = compose.density.density
        val high = (other + upper) / 2f
        val cutout = Offset(bin.x, high.y)
        val neck = Offset(other.x - 14f * dp, (high.y + bin.y) / 2f)
        val leading = bin - Offset(42f * dp, 0f)

        fun Bitmap.at(point: Offset) = getPixel(point.x.toInt(), point.y.toInt())

        fun height(image: Bitmap): Int =
            ((high.y - 24f * dp).toInt() until (bin.y - 30f * dp).toInt()).count {
                val x = high.x.toInt()
                image.getPixel(x, it) != original.getPixel(x, it)
            }

        fun assertDock(image: Bitmap) {
            for (point in listOf(high, neck, leading)) {
                assertTrue(held.at(point) != original.at(point))
                assertEquals(held.at(point), image.at(point))
            }
            assertEquals(original.at(cutout), image.at(cutout))
            assertEquals(height(held), height(image))
            assertEquals(grip, mic.assertHasClickAction().fetchSemanticsNode().boundsInRoot)
            assertEquals(editor.id, field.fetchSemanticsNode().id)
            assertEquals(area, field.fetchSemanticsNode().boundsInRoot)
        }
        compose.mainClock.autoAdvance = false
        root.performTouchInput { up() }
        compose.runOnIdle {
            assertEquals(1, cancellations)
            assertEquals(null, recording)
            Snapshot.sendApplyNotifications()
        }
        compose.mainClock.advanceTimeByFrame()
        val first = frame()
        assertDock(first)
        val retired =
            listOf(
                "composer_voice_hold",
                "composer_voice_grip",
                "composer_voice_elapsed",
                "composer_voice_edge",
                "composer_voice_discard",
                "composer_voice_lock",
                "composer_voice_switch",
                "voice_stop_locked",
                "chat_composer_tools",
                "chat_composer_attachment",
                "chat_composer_send",
            )
        for (tag in retired) compose.onNodeWithTag(tag, useUnmergedTree = true).assertDoesNotExist()
        root.performTouchInput {
            click(bin)
            click(upper)
            click(other)
        }
        compose.mainClock.advanceTimeBy(304)
        val catching = frame()
        assertDock(catching)
        compose.mainClock.advanceTimeBy(336)
        assertDock(frame())
        compose.mainClock.advanceTimeBy(144)
        val retreat = frame()
        assertTrue(height(retreat) in 1 until height(held))
        assertTrue(changes(first, retreat, bin, 0, 9) > 0)
        assertTrue(changes(catching, retreat, bin, 0, 9) > 0)
        assertEquals(original.at(cutout), retreat.at(cutout))
        assertEquals(area, field.fetchSemanticsNode().boundsInRoot)
        compose.mainClock.advanceTimeBy(224)
        assertTrue(original.sameAs(frame()))
        assertEquals(editor.id, field.fetchSemanticsNode().id)
        assertEquals(area, field.fetchSemanticsNode().boundsInRoot)
        compose.runOnIdle {
            assertEquals(1, recordings)
            assertEquals(1, cancellations)
            assertEquals(TextFieldValue(), draft)
        }
    }

    @Test
    @Config(qualifiers = "w640dp-h891dp")
    fun lockedDiscardBreaksUpTheLiveEdgeWithoutStagingVoice() {
        discardLiveEdge(LayoutDirection.Ltr)
    }

    @Test
    fun rtlDiscardLiftsTheWaveformFromTheTrashSideFirst() {
        discardLiveEdge(LayoutDirection.Rtl)
    }

    private fun discardLiveEdge(direction: LayoutDirection) {
        val peaks = MutableSharedFlow<Int>(extraBufferCapacity = 1)
        var recording by mutableStateOf<VoiceRecordingUi?>(null)
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                MotdTheme(dynamicColor = false) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                        Composer(
                            value = draft,
                            onValueChange = { draft = it },
                            onSend = { sent += draft.text },
                            enabled = true,
                            voiceEnabled = true,
                            composerStyle = if (direction == LayoutDirection.Rtl) ComposerStyle.COMPACT else ComposerStyle.COMFORTABLE,
                            voiceRecording = recording,
                            onVoiceAccessibilityStart = { recording = VoiceRecordingUi(1200L, locked = true, amplitudes = peaks) },
                            onVoiceHoldStop = { error("Discard must not stage voice") },
                            onVoiceHoldCancel = {
                                cancellations++
                                recording = null
                            },
                            placeholder = "",
                        )
                    }
                }
            }
        }
        val field = compose.onNodeWithTag("chat_composer_field")
        val before = field.captureToImage().asAndroidBitmap()
        val mic = compose.onNodeWithTag("chat_composer_voice")
        val grip = mic.fetchSemanticsNode().boundsInRoot.center
        mic.performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithTag("composer_voice_lock").assertIsSelected()
        val trash = compose.onNodeWithTag("composer_voice_discard")
        val bounds = trash.fetchSemanticsNode().boundsInRoot
        val resting = trash.captureToImage().asAndroidBitmap()
        compose.mainClock.autoAdvance = false
        trash.performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(160)
        assertEquals(bounds, trash.fetchSemanticsNode().boundsInRoot)
        assertFalse(resting.sameAs(trash.captureToImage().asAndroidBitmap()))
        val wave = compose.onNodeWithTag("composer_voice_edge").fetchSemanticsNode().boundsInRoot
        compose.runOnIdle { assertTrue(peaks.tryEmit(32767)) }
        compose.mainClock.advanceTimeBy(32)
        trash.performTouchInput { up() }
        compose.runOnIdle {
            assertEquals(1, cancellations)
            assertEquals(null, recording)
            assertTrue(sent.isEmpty())
        }
        compose.mainClock.advanceTimeBy(128)
        compose.onNodeWithTag("voice_recording_panel").assertDoesNotExist()
        trash.assertDoesNotExist()
        val breaking = frame()
        compose.mainClock.advanceTimeBy(96)
        val curling = frame()
        compose.mainClock.advanceTimeBy(128)
        val catching = frame()
        compose.mainClock.advanceTimeBy(176)
        val emptied = frame()
        compose.mainClock.advanceTimeBy(128)
        val closed = frame()
        compose.mainClock.advanceTimeBy(80)
        val cleared = frame()
        val ltr = direction == LayoutDirection.Ltr
        val dp = compose.density.density
        val mouth = bounds.center - Offset(0f, 6.5f * dp)
        val body = bounds.center + Offset(0f, 3f * dp)
        val lid = bounds.center + Offset(if (ltr) -13f else 13f, -20f) * dp
        assertTrue("The stream crosses the open mouth", changes(catching, emptied, mouth, 0, 2) > 0)
        assertEquals("The front wall occludes the stream", 0, changes(catching, emptied, body, 0, 3))
        assertTrue("The lid waits for the last cluster", changes(emptied, cleared, lid, 0, 4) > 0)
        assertEquals("The lid has swung back down", 0, changes(closed, cleared, lid, 0, 4))
        assertTrue("The lid covers the opening before dismissal", changes(emptied, closed, mouth, 0, 2) > 0)
        assertTrue(changes(closed, cleared, body, 0, 3) > 0)
        assertEquals("Flight stays away from the restored mic", 0, changes(catching, cleared, grip, 0, 21))

        fun paint(
            image: Bitmap,
            start: Float,
            end: Float,
            minLift: Int,
            maxLift: Int,
        ): Int {
            var count = 0
            for (row in (wave.bottom - maxLift * dp).toInt() until (wave.bottom - minLift * dp).toInt()) {
                for (column in (wave.width * start).toInt() until (wave.width * end).toInt()) {
                    val x = if (ltr) wave.left.toInt() + column else wave.right.toInt() - 1 - column
                    if (image.getPixel(x, row) != cleared.getPixel(x, row)) count++
                }
            }
            return count
        }

        assertTrue("The recorded crest is still attached", paint(breaking, 0.64f, 1f, 4, 14) > 0)
        assertTrue("The leading edge curls above the source", paint(breaking, 0f, 0.46f, 16, 54) > 0)
        assertEquals("The trailing edge has not lifted", 0, paint(breaking, 0.64f, 1f, 16, 54))
        assertTrue("The curl travels to the far end", paint(curling, 0.48f, 1f, 16, 54) > 0)
        assertEquals("The leading baseline has cleared", 0, paint(curling, 0f, 0.4f, 0, 4))
        compose.mainClock.advanceTimeBy(256)
        assertTrue(before.sameAs(field.captureToImage().asAndroidBitmap()))
        val settled = frame()
        assertEquals(0, changes(catching, settled, grip, 0, 21))
        compose.mainClock.advanceTimeBy(224)
        assertTrue(settled.sameAs(frame()))
    }

    @Test
    fun reducedMotionDropsDiscardInkImmediately() {
        scale.scaleFactor = 0f
        mountSpokenPreview()
        val original = draft
        val before = frame()
        val field = compose.onNodeWithTag("chat_composer_field")
        val trash = compose.onNodeWithTag("composer_voice_discard")
        startDictating()
        trash.performTouchInput { click() }
        compose.runOnIdle {
            assertEquals(1, cancellations)
            Snapshot.sendApplyNotifications()
        }
        compose.mainClock.advanceTimeByFrame()
        trash.assertDoesNotExist()
        compose.onNodeWithTag("composer_voice_lock").assertDoesNotExist()
        compose.onNodeWithTag("composer_dictation_preview").assertDoesNotExist()
        field.assertTextEquals(original.text)
        val restored = field.captureToImage().asAndroidBitmap()
        assertTrue(before.sameAs(frame()))
        compose.mainClock.advanceTimeBy(400)
        assertTrue(restored.sameAs(field.captureToImage().asAndroidBitmap()))
        compose.runOnIdle {
            assertEquals(original, draft)
            scale.scaleFactor = 1f
        }
        compose.mainClock.advanceTimeByFrame()
        startDictating()
        trash.performTouchInput { click() }
        compose.runOnIdle { assertEquals(2, cancellations) }
        compose.mainClock.advanceTimeBy(96)
        assertFalse(restored.sameAs(field.captureToImage().asAndroidBitmap()))
        compose.runOnIdle { scale.scaleFactor = 0f }
        compose.mainClock.advanceTimeBy(48)
        assertTrue(before.sameAs(frame()))
        assertTrue(restored.sameAs(field.captureToImage().asAndroidBitmap()))
        compose.runOnIdle {
            assertEquals(original, draft)
            assertEquals(2, cancellations)
        }
    }

    @Test
    fun zeroScaleReplacesAndRetiresRepliesWithoutMovingTheFocusedEditor() {
        scale.scaleFactor = 0f
        var reply by mutableStateOf<ComposerReply?>(null)
        draft = TextFieldValue("keep this", TextRange(2, 6))
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                    Composer(value = draft, onValueChange = { draft = it }, onSend = {}, enabled = true, reply = reply)
                }
            }
        }
        val field = compose.onNodeWithTag("chat_composer_field")
        field.performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        val anchor = field.fetchSemanticsNode().boundsInRoot
        compose.mainClock.autoAdvance = false
        val banner = compose.onNodeWithTag("chat_composer_reply_bar", useUnmergedTree = true)

        fun showReply(next: ComposerReply?) {
            compose.runOnIdle {
                reply = next
                Snapshot.sendApplyNotifications()
            }
            compose.mainClock.advanceTimeByFrame()
        }

        showReply(ComposerReply("alice", "First"))
        val first = banner.fetchSemanticsNode().boundsInRoot
        assertTrue(first.height > 0f)
        showReply(ComposerReply("bob", "Replacement"))
        compose.onNodeWithText("First").assertDoesNotExist()
        compose.onNodeWithText("Replacement").assertExists()
        assertEquals(first, banner.fetchSemanticsNode().boundsInRoot)
        showReply(null)
        banner.assertDoesNotExist()
        assertEquals(anchor, field.assertIsFocused().fetchSemanticsNode().boundsInRoot)
        field.assert(SemanticsMatcher.expectValue(SemanticsProperties.TextSelectionRange, TextRange(2, 6)))
    }

    @Test
    fun zeroScaleShowsTheSettledFaceAndFullTrayOnTheirFirstFrame() {
        scale.scaleFactor = 0f
        mount()
        val send = compose.onNodeWithTag("chat_composer_send")
        val mic = compose.onNodeWithTag("chat_composer_voice").captureToImage().asAndroidBitmap()
        compose.onNodeWithTag("chat_composer_field").performTextInput("x")
        compose.mainClock.advanceTimeByFrame()
        val firstFace = send.captureToImage().asAndroidBitmap()
        assertFalse(mic.sameAs(firstFace))
        compose.mainClock.advanceTimeBy(240)
        assertTrue("The first send frame must already be settled", firstFace.sameAs(send.captureToImage().asAndroidBitmap()))
        val pill = compose.onNodeWithTag("chat_composer_pill")
        val closed = pill.fetchSemanticsNode().boundsInRoot
        val toggle = compose.onNodeWithTag("chat_composer_tools")
        toggle.performClick()
        compose.mainClock.advanceTimeByFrame()
        val rail = compose.onNodeWithTag("chat_composer_format_toolbar")
        val firstOpen = rail.fetchSemanticsNode().boundsInRoot
        val firstInk = rail.captureToImage().asAndroidBitmap()
        val ribbon = compose.onNodeWithTag("chat_composer_tools_ribbon").fetchSemanticsNode().boundsInRoot
        assertEquals(4 * compose.density.density, ribbon.left - closed.left, 1f)
        assertEquals(8 * compose.density.density, closed.top - firstOpen.bottom, 1f)
        assertEquals(closed, pill.fetchSemanticsNode().boundsInRoot)
        compose.mainClock.advanceTimeBy(240)
        assertEquals(firstOpen, rail.fetchSemanticsNode().boundsInRoot)
        assertTrue(firstInk.sameAs(rail.captureToImage().asAndroidBitmap()))
        toggle.performClick()
        compose.mainClock.advanceTimeByFrame()
        rail.assertDoesNotExist()
        assertEquals(closed, pill.fetchSemanticsNode().boundsInRoot)
    }
}
