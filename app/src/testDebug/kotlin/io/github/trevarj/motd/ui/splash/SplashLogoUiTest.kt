package io.github.trevarj.motd.ui.splash

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.window.SplashScreen
import android.window.SplashScreenView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import io.github.trevarj.motd.MainActivity
import io.github.trevarj.motd.R
import io.github.trevarj.motd.UiDispatcherResetRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers
import java.io.File
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SplashLogoUiTest {
    @get:Rule(order = 1)
    val uiDispatcher = UiDispatcherResetRule()

    @get:Rule val compose = createComposeRule()

    @Test
    fun loadingCoverCanBeSkippedBeforeRootIsReady() {
        assertTapSkipsUnreadySplash(loadingInitially = true)
    }

    @Test
    fun animatedCoverCanBeSkippedBeforeRootIsReady() {
        assertTapSkipsUnreadySplash(loadingInitially = false)
    }

    private fun assertTapSkipsUnreadySplash(loadingInitially: Boolean) {
        val loading = mutableStateOf(loadingInitially)
        val request = mutableStateOf(if (loadingInitially) null else SplashOverlayRequest(180.dp))
        var finished = 0
        var clicks = 0
        compose.mainClock.autoAdvance = false
        compose.setContent {
            StartupSplashGate(
                request = request.value,
                loading = loading.value,
                rootReady = false,
                onShown = {},
                onFinished = {
                    finished++
                    loading.value = false
                    request.value = null
                },
            ) {
                Box(Modifier.fillMaxSize().testTag("startup_content").clickable { clicks++ })
            }
        }
        if (!loadingInitially) {
            compose.mainClock.advanceTimeBy(80)
            compose.waitForIdle()
        }
        val skipLabel = RuntimeEnvironment.getApplication().getString(R.string.skip_splash_screen)
        val cover = compose.onNodeWithTag("splash_cover")
        cover
            .assertIsDisplayed()
            .assertContentDescriptionEquals(skipLabel)
            .assertHasClickAction()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        assertEquals(skipLabel, cover.fetchSemanticsNode().config[SemanticsActions.OnClick].label)
        compose.onNodeWithTag("startup_content").assertDoesNotExist()
        assertEquals(0, finished)
        cover.performTouchInput { click() }
        assertEquals("skip completes without waiting for readiness or advancing the clock", 1, finished)
        assertEquals("the dismissing tap is not delivered to the app", 0, clicks)
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()
        compose.onNodeWithTag("splash_cover").assertDoesNotExist()
        compose
            .onNodeWithTag("startup_content")
            .assertIsDisplayed()
            .assertHasClickAction()
            .performTouchInput { click() }
        assertEquals(1, clicks)
        compose.mainClock.advanceTimeBy(STARTUP_SPLASH_TIMEOUT_MS + 1_000)
        compose.waitForIdle()
        assertEquals("skip cancels both animation and deadline completion", 1, finished)
    }

    @Test
    @Config(sdk = [31])
    fun missingPlatformExitTimesOutAndLateExitCannotReplaySplash() {
        // Attach without onCreate: the splash boundary needs no Hilt graph or service startup.
        val activity = Robolectric.buildActivity(MainActivity::class.java).get()
        // ShadowActivity returns RoboSplashScreen, whose exit-listener methods are no-ops.
        // Install the SDK's real implementation in that framework-owned slot so both listener
        // registration and clearing, plus the saved late native callback, are exercised.
        val nativeSplash =
            Class
                .forName("android.window.SplashScreen\$SplashScreenImpl")
                .getDeclaredConstructor(Context::class.java)
                .newInstance(activity) as SplashScreen
        ReflectionHelpers.setField(shadowOf(activity), "splashScreen", nativeSplash)

        fun invoke(name: String) =
            MainActivity::class.java
                .getDeclaredMethod(name)
                .apply { isAccessible = true }
                .invoke(activity)

        fun value(name: String): Any? =
            MainActivity::class.java
                .getDeclaredMethod(name)
                .apply { isAccessible = true }
                .invoke(activity)
        MainActivity::class.java
            .getDeclaredMethod("configureStartupSplash", Boolean::class.javaPrimitiveType)
            .apply { isAccessible = true }
            .invoke(activity, true)
        assertTrue(activity.splashScreen === nativeSplash)
        val listenerField = nativeSplash.javaClass.getDeclaredField("mExitAnimationListener").apply { isAccessible = true }
        val lateExit = checkNotNull(listenerField.get(nativeSplash) as? SplashScreen.OnExitAnimationListener)
        var clicks = 0
        compose.mainClock.autoAdvance = false
        compose.setContent {
            StartupSplashGate(
                request = value("getStartupSplashOverlay") as SplashOverlayRequest?,
                loading = value("getStartupSplashLoading") as Boolean,
                rootReady = true,
                onShown = { invoke("removePlatformSplashForOverlay") },
                onFinished = { invoke("finishStartupSplash") },
            ) {
                Box(
                    Modifier
                        .size(80.dp)
                        .background(androidx.compose.ui.graphics.Color.Red)
                        .testTag("startup_content")
                        .clickable { clicks++ },
                )
            }
        }
        compose.onNodeWithTag("startup_content").assertDoesNotExist()
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(STARTUP_SPLASH_TIMEOUT_MS + 32)
        compose.waitForIdle()
        compose.onNodeWithTag("startup_content").assertIsDisplayed()
        assertNull("deadline relinquishes the native exit listener", listenerField.get(nativeSplash))
        val lateView =
            SplashScreenView::class.java
                .getDeclaredConstructor(Context::class.java)
                .newInstance(activity)
        compose.runOnIdle {
            lateExit.onSplashScreenExit(lateView)
            invoke("finishStartupSplash")
            invoke("startStartupSplash")
        }
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()
        assertEquals(android.view.View.GONE, lateView.visibility)
        compose.onNodeWithTag("splash_logo_mark").assertDoesNotExist()
        compose.onNodeWithTag("startup_content").performTouchInput { click() }
        assertEquals(1, clicks)
    }

    @Test
    fun readySplashShowsActiveMotionAndFinishesWithoutStaticHolds() {
        val request = mutableStateOf<SplashOverlayRequest?>(SplashOverlayRequest(180.dp))
        var shown = 0
        var finished = 0
        compose.mainClock.autoAdvance = false
        compose.setContent {
            StartupSplashGate(
                request = request.value,
                loading = false,
                rootReady = true,
                onShown = { shown++ },
                onFinished = {
                    finished++
                    request.value = null
                },
            ) {
                Box(Modifier.size(180.dp).testTag("startup_content"))
            }
        }
        val firstFrame = compose.onNodeWithTag("splash_logo_mark", useUnmergedTree = true).captureToImage().asAndroidBitmap()
        val startingGlow =
            (firstFrame.width * 2 / 5 until firstFrame.width / 2).any { x ->
                (firstFrame.height * 2 / 3 until firstFrame.height * 4 / 5).any { y ->
                    val pixel = firstFrame.getPixel(x, y)
                    Color.red(pixel) > 110 && Color.red(pixel) - Color.blue(pixel) > 55
                }
            }
        assertTrue("The spark is already lit in the first displayed frame", startingGlow)
        compose.mainClock.advanceTimeBy(80)
        compose.waitForIdle()
        assertEquals(1, shown)
        assertEquals(0, finished)
        val moving = compose.onNodeWithTag("splash_logo_mark", useUnmergedTree = true).captureToImage().asAndroidBitmap()
        assertFalse("startup starts at the active cut, not the opening hold", firstFrame.sameAs(moving))
        compose.onNodeWithTag("startup_content").assertDoesNotExist()
        compose.mainClock.advanceTimeBy(STARTUP_SPLASH_READY_DURATION_MS.toLong() - 80 + 48)
        compose.waitForIdle()
        assertEquals(1, finished)
        compose.onNodeWithTag("startup_content").assertIsDisplayed()
        compose.mainClock.advanceTimeBy(STARTUP_SPLASH_TIMEOUT_MS)
        compose.waitForIdle()
        assertEquals(1, finished)
    }

    @Test
    fun lateHandoffDoesNotRestartTheCoverDeadline() {
        val loading = mutableStateOf(true)
        val ready = mutableStateOf(false)
        val request = mutableStateOf<SplashOverlayRequest?>(null)
        var finished = 0
        var shown = 0
        compose.mainClock.autoAdvance = false
        compose.setContent {
            StartupSplashGate(
                request = request.value,
                loading = loading.value,
                onShown = { shown++ },
                rootReady = ready.value,
                onFinished = {
                    finished++
                    loading.value = false
                    request.value = null
                },
            ) {
                Box(Modifier.size(80.dp).testTag("startup_content"))
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("startup_content").assertDoesNotExist()
        assertEquals(0, finished)
        val coverStartedAt = compose.mainClock.currentTime
        // Start from a composed, covered root on the rule's queued effect dispatcher;
        // advancing before readiness makes the handoff's timing depend on initial dispatch.
        compose.mainClock.advanceTimeBy(STARTUP_SPLASH_TIMEOUT_MS - 500)
        compose.waitForIdle()
        assertEquals("the original cover still owns the deadline", 0, finished)
        compose.onNodeWithTag("startup_content").assertDoesNotExist()
        compose.runOnIdle {
            loading.value = false
            request.value = SplashOverlayRequest(180.dp)
        }
        compose.waitUntil(10_000) {
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
            shown == 1
        }
        assertEquals("the original deadline has not expired", 0, finished)
        compose.onNodeWithTag("startup_content").assertDoesNotExist()
        compose.mainClock.advanceTimeBy(coverStartedAt + STARTUP_SPLASH_TIMEOUT_MS - 80 - compose.mainClock.currentTime)
        compose.waitForIdle()
        compose.runOnIdle { ready.value = true }
        compose.mainClock.advanceTimeBy(coverStartedAt + STARTUP_SPLASH_TIMEOUT_MS + 32 - compose.mainClock.currentTime)
        compose.waitForIdle()
        assertEquals(1, finished)
        compose.onNodeWithTag("startup_content").assertIsDisplayed()
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()
        assertEquals(1, finished)
    }

    @Test
    fun readinessDuringMotionAcceleratesWithoutReplayingOrRepeatingNativeHandoff() {
        assertReadinessRetargets(afterMs = 300, remainingBoundMs = STARTUP_SPLASH_READY_DURATION_MS.toLong())
    }

    @Test
    fun readinessNearTheEndDoesNotExtendPlaybackAndCompletesToTheOriginalRaster() {
        assertReadinessRetargets(afterMs = 640, remainingBoundMs = 740 - 640)
    }

    private fun assertReadinessRetargets(
        afterMs: Long,
        remainingBoundMs: Long,
    ) {
        val request = mutableStateOf<SplashOverlayRequest?>(SplashOverlayRequest(180.dp))
        val ready = mutableStateOf(false)
        var shown = 0
        var finished = 0
        compose.mainClock.autoAdvance = false
        compose.setContent {
            StartupSplashGate(
                request = request.value,
                loading = false,
                rootReady = ready.value,
                onShown = { shown++ },
                onFinished = { finished++ },
            ) {
                Box(
                    Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(painterResource(R.drawable.ic_splash_logo), null, Modifier.size(180.dp).testTag("original_mark"))
                }
            }
        }
        compose.waitUntil(10_000) {
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
            shown == 1
        }
        compose.mainClock.advanceTimeBy(afterMs)
        compose.waitForIdle()
        assertEquals(0, finished)
        compose.runOnIdle { ready.value = true }
        compose.mainClock.advanceTimeBy(64)
        compose.waitForIdle()
        val after = compose.onNodeWithTag("splash_logo_mark", useUnmergedTree = true).captureToImage().asAndroidBitmap()

        assertTrue(
            "readiness must not replay the intact face",
            Color.red(after.getPixel(after.width / 2, after.height / 2)) < 180,
        )
        compose.mainClock.advanceTimeBy(remainingBoundMs - 64 + 48)
        compose.waitForIdle()
        assertEquals("readiness never extends normal remaining motion", 1, finished)
        assertEquals("readiness must not repeat the native handoff", 1, shown)
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()
        val completed = compose.onNodeWithTag("splash_logo_mark", useUnmergedTree = true).captureToImage().asAndroidBitmap()
        compose.runOnIdle { request.value = null }
        compose.waitUntil(10_000) {
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
            compose.onAllNodesWithTag("original_mark").fetchSemanticsNodes().isNotEmpty()
        }
        val original = compose.onNodeWithTag("original_mark").captureToImage().asAndroidBitmap()
        assertTrue(
            "completed playback matches the original raster " +
                "(${completed.width}x${completed.height} vs ${original.width}x${original.height})",
            completed.sameAs(original),
        )
    }

    @Test
    fun sparkCutOpensTheActualApertureAndSettlesToTheOriginal() {
        val progress = mutableFloatStateOf(0f)
        compose.setContent {
            Box(Modifier.size(180.dp).background(androidx.compose.ui.graphics.Color.Black)) {
                val modifier = Modifier.size(180.dp).testTag("splash_logo")
                if (progress.floatValue == 1f) {
                    Image(painterResource(R.drawable.ic_splash_logo), null, modifier)
                } else {
                    SplashMarkArtwork({ progress.floatValue }, 180.dp, modifier)
                }
            }
        }

        fun capture(at: Float): Bitmap {
            compose.runOnIdle { progress.floatValue = at }
            return compose.onNodeWithTag("splash_logo").captureToImage().asAndroidBitmap()
        }

        fun pose(frame: Int) = capture((120f + 740f * frame / 44) / SPARK_CUT_DURATION_MS)

        val intact = pose(0)
        val spark = pose(20)
        val cutting = pose(22)
        val tip = pose(30)
        val cooling = pose(43)
        val settled = pose(44)
        val original = capture(1f)
        val proofs = File("build/reports/spark-cut").apply { mkdirs() }
        listOf(
            "intact" to intact,
            "spark" to spark,
            "cutting" to cutting,
            "tip" to tip,
            "cooling" to cooling,
            "settled" to settled,
            "original" to original,
        ).forEach { (name, bitmap) ->
            File(proofs, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        assertFalse("The cut must visibly change the intact ceramic", intact.sameAs(cutting))
        assertTrue("The final still is the unchanged original raster", settled.sameAs(original))
        assertEquals(Color.BLACK, original.getPixel(original.width / 2, original.height / 2))
        assertTrue(Color.red(intact.getPixel(intact.width / 2, intact.height / 2)) > 180)

        // Sample the approved 528px Blender proof, excluding its 24px camera overscan.
        fun Bitmap.at(
            x: Int,
            y: Int,
        ) = getPixel((x - 24) * width / 480, (y - 24) * height / 480)

        fun hasMote(
            x: Int,
            y: Int,
        ) = (x - 5..x + 5).any { u ->
            (y - 5..y + 5).any { v ->
                val pixel = spark.at(u, v)
                Color.red(pixel) > 200 && Color.green(pixel) in 80..220 && Color.red(pixel) - Color.blue(pixel) > 70
            }
        }

        val core = spark.at(278, 235)
        assertTrue("The white-hot core tracks the moving contact", Color.red(core) > 245 && Color.blue(core) > 230)
        assertTrue("Ember flecks flank the contact", hasMote(267, 219) && hasMote(297, 249))
        assertTrue("The lower slash has opened", Color.red(cutting.at(234, 322)) < 20)
        assertTrue("The upper slash is still ceramic", Color.blue(cutting.at(300, 190)) > 180)
        assertTrue("The middle cools to black as the cut advances", Color.red(tip.at(264, 264)) < 20)
        val hotTip = tip.at(300, 190)
        assertTrue("The spark reaches the upper tip", Color.red(hotTip) - Color.blue(hotTip) > 90)

        // A substantial open region already exists behind the moving contact before completion.
        val opened =
            (0 until cutting.width).sumOf { x ->
                (0 until cutting.height).count { y ->
                    Color.red(intact.getPixel(x, y)) > 180 && cutting.getPixel(x, y) == Color.BLACK
                }
            }
        assertTrue("The hole must open progressively, not appear only at rest", opened > 40)
        // The former incoming ray entered the upper-right exterior. It must remain empty.
        for (image in listOf(intact, spark, cutting, tip, cooling, settled)) {
            assertEquals(Color.BLACK, image.getPixel(image.width * 9 / 10, image.height / 10))
            val before = Color.red(original.getPixel(image.width / 4, image.height / 2))
            val after = Color.red(image.getPixel(image.width / 4, image.height / 2))
            assertTrue("Untouched outer ceramic retains its shading", abs(before - after) <= 2)
        }
        var largestChange = 0
        for (y in 0 until original.height) {
            for (x in 0 until original.width) {
                val last = cooling.getPixel(x, y)
                val end = original.getPixel(x, y)
                largestChange =
                    maxOf(
                        largestChange,
                        abs(Color.red(last) - Color.red(end)),
                        abs(Color.green(last) - Color.green(end)),
                        abs(Color.blue(last) - Color.blue(end)),
                    )
            }
        }
        assertTrue("No contour or aperture pops on the final frame: $largestChange", largestChange < 32)
    }
}
