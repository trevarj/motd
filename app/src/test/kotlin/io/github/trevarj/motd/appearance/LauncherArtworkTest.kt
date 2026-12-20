package io.github.trevarj.motd.appearance

import android.content.Context
import android.content.Intent
import android.content.res.AssetManager
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.util.DisplayMetrics
import androidx.test.core.app.ApplicationProvider
import io.github.trevarj.motd.R
import io.github.trevarj.motd.data.prefs.LauncherIcon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.xmlpull.v1.XmlPullParser
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [32])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LauncherArtworkTest {
    @Test fun each_launchable_choice_has_matching_legacy_and_adaptive_artwork() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val controller = LauncherIconController(context)
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(context.packageName)
        val backgrounds =
            mapOf(
                LauncherIcon.DEFAULT to R.color.ic_launcher_background,
                LauncherIcon.MONO to R.color.ic_launcher_background_mono,
                LauncherIcon.TERMINAL to R.color.ic_launcher_background_terminal,
                LauncherIcon.GRUVBOX to R.color.ic_launcher_background_gruvbox,
                LauncherIcon.CATPPUCCIN to R.color.ic_launcher_background_catppuccin,
                LauncherIcon.NORD to R.color.ic_launcher_background_nord,
                LauncherIcon.LIGHT to R.color.ic_launcher_background_light,
            )

        AssetManager::class.java.getDeclaredConstructor().newInstance().use { assets ->
            val legacy = resourcesAtLegacyVersion(context, assets)
            for (choice in LauncherIcon.entries) {
                controller.apply(choice)
                val selected =
                    context.packageManager
                        .queryIntentActivities(launcherIntent, 0)
                        .single()
                        .activityInfo
                val background = context.getColor(backgrounds.getValue(choice))
                val regularId = manifestIcon(legacy.assets, selected.name, "icon")
                val roundId = manifestIcon(legacy.assets, selected.name, "roundIcon")
                assertTrue("$choice activity icon is exposed by Android", selected.icon == regularId || selected.icon == roundId)
                assertNotEquals("$choice has a dedicated round icon", regularId, roundId)

                for ((round, iconId) in listOf(false to regularId, true to roundId)) {
                    val adaptive = requireNotNull(context.resources.getDrawableForDensity(iconId, DENSITY, null))
                    assertTrue("$choice must remain adaptive on current Android", adaptive is AdaptiveIconDrawable)
                    val adaptiveArt = render(adaptive)
                    assertEquals("$choice adaptive background", background, adaptiveArt.getPixel(48, 12))

                    val drawable = requireNotNull(legacy.getDrawableForDensity(iconId, DENSITY, null))
                    assertFalse("$choice must not be adaptive when resolved at SDK 25", drawable is AdaptiveIconDrawable)
                    val art = render(drawable)
                    assertEquals("$choice legacy background", background, art.getPixel(48, 12))
                    assertEquals("$choice legacy mask", if (round) Color.TRANSPARENT else background, art.getPixel(12, 12))
                    assertLogoInk(choice, adaptiveArt.getPixel(33, 58))
                    assertLogoInk(choice, art.getPixel(33, 58))
                }
            }
        }
    }

    @Test
    @Config(sdk = [26, 27])
    fun android_8_uses_selected_artwork_on_both_sides_of_the_adaptive_resource_boundary() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        LauncherIconController(context).apply(LauncherIcon.GRUVBOX)
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(context.packageName)
        val selected =
            context.packageManager
                .queryIntentActivities(launcherIntent, 0)
                .single()
                .activityInfo
        val artwork = selected.loadIcon(context.packageManager)
        assertEquals(Build.VERSION.SDK_INT >= 27, artwork is AdaptiveIconDrawable)
        assertEquals(context.getColor(R.color.ic_launcher_background_gruvbox), render(artwork).getPixel(48, 12))
    }

    private fun assertLogoInk(
        choice: LauncherIcon,
        pixel: Int,
    ) {
        val red = Color.red(pixel)
        val green = Color.green(pixel)
        val blue = Color.blue(pixel)
        val neutral = abs(red - green) <= 8 && abs(red - blue) <= 8
        val matches =
            when (choice) {
                LauncherIcon.TERMINAL -> green >= 150 && green > red * 2 && green > blue * 2
                LauncherIcon.LIGHT -> red <= 80 && neutral
                else -> red >= 150 && neutral
            }
        assertTrue("$choice preserves its logo's foreground color", matches)
    }

    /** Matches Trebuchet's legacy path: raw activity icon first, then the application icon. */
    private fun manifestIcon(
        assets: AssetManager,
        activity: String,
        attribute: String,
    ): Int {
        var applicationIcon = 0
        assets.openXmlResourceParser("AndroidManifest.xml").use { manifest ->
            while (manifest.nextToken() != XmlPullParser.END_DOCUMENT) {
                if (manifest.eventType != XmlPullParser.START_TAG) continue
                val id = manifest.getAttributeResourceValue(ANDROID_XML_NS, attribute, 0)
                if (id == 0) continue
                if (manifest.name == "application") applicationIcon = id
                if (manifest.name == "activity" && activity.endsWith(manifest.getAttributeValue(ANDROID_XML_NS, "name"))) return id
            }
        }
        return applicationIcon
    }

    @Suppress("DEPRECATION")
    private fun resourcesAtLegacyVersion(
        context: Context,
        assets: AssetManager,
    ): Resources {
        val assetManager = AssetManager::class.java
        assetManager.getDeclaredMethod("addAssetPath", String::class.java).invoke(assets, context.applicationInfo.sourceDir)
        val resources = Resources(assets, context.resources.displayMetrics, context.resources.configuration)
        // As in Trebuchet's ResourceHack, lower only the asset selection SDK, not the device SDK.
        val int = Integer.TYPE
        val setConfiguration = assetManager.getDeclaredMethod("setConfiguration", int, int, String::class.java, *Array(15) { int })
        val parameters = arrayOf(0, 0, null, 0, 0, DENSITY, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 25)
        setConfiguration.invoke(assets, *parameters)
        return resources
    }

    private fun render(drawable: Drawable): Bitmap =
        Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888).also { bitmap ->
            drawable.setBounds(0, 0, bitmap.width, bitmap.height)
            drawable.draw(Canvas(bitmap))
        }

    private companion object {
        const val ANDROID_XML_NS = "http://schemas.android.com/apk/res/android"
        const val DENSITY = DisplayMetrics.DENSITY_XHIGH
    }
}
