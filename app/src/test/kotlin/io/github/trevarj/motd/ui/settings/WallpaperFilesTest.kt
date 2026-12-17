package io.github.trevarj.motd.ui.settings

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import io.github.trevarj.motd.data.prefs.WALLPAPER_DESIGN_EXTENSION
import io.github.trevarj.motd.data.prefs.WallpaperDesignDocument
import io.github.trevarj.motd.data.prefs.WallpaperPattern
import io.github.trevarj.motd.data.prefs.WallpaperPatternIcon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver
import java.io.File
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WallpaperFilesTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val authority get() = "${context.packageName}.camera"
    private val first = WallpaperDesignDocument("Night / day", WallpaperPattern(seed = 15, icons = listOf(WallpaperPatternIcon("builtin:rocket"))))
    private val second = first.copy(name = "Changed", pattern = first.pattern.copy(seed = -23))

    @Before fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val info = requireNotNull(context.packageManager.resolveContentProvider(authority, PackageManager.GET_META_DATA))
        ShadowContentResolver.registerProviderInternal(authority, FileProvider().also { it.attachInfo(context, info) })
    }

    @After fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test fun cancellingOnePickerDiscardsJustItsSnapshotWithoutTruncatingTheDestination() =
        runTest {
            val file = File.createTempFile("wallpaper-destination-", ".json", File(context.cacheDir, "camera").apply { mkdirs() })
            try {
                val destination = FileProvider.getUriForFile(context, authority, file)
                val accepted = prepareWallpaperExport(context, first)
                val cancelled = prepareWallpaperExport(context, second)
                finishWallpaperExport(context, cancelled, null)
                finishWallpaperExport(context, accepted, destination)
                try {
                    finishWallpaperExport(context, cancelled, destination)
                    fail("A cancelled export cannot be replayed")
                } catch (_: IOException) {
                    assertEquals(first, readWallpaperFile(context, destination))
                }
            } finally {
                file.delete()
            }
        }

    @Test fun sharesHaveIndependentReadableSnapshotsAndNeverGrantWriteAccess() =
        runTest {
            val activity = Robolectric.buildActivity(Activity::class.java).setup().get()

            suspend fun send(document: WallpaperDesignDocument): Uri {
                shareWallpaperFile(activity, document)
                val chooser = shadowOf(context).nextStartedActivity
                assertEquals(Intent.ACTION_CHOOSER, chooser.action)
                val send = requireNotNull(chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT))
                assertEquals(Intent.ACTION_SEND, send.action)
                assertEquals("application/json", send.type)
                assertTrue(send.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
                assertEquals(0, send.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                val uri = requireNotNull(send.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))
                assertEquals(uri, send.clipData!!.getItemAt(0).uri)
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)!!.use {
                    assertTrue(it.moveToFirst())
                    assertTrue(it.getString(0).endsWith(WALLPAPER_DESIGN_EXTENSION))
                }
                return uri
            }
            val original = send(first)
            val changed = send(second)
            assertNotEquals(original, changed)
            assertEquals(first, readWallpaperFile(context, original))
            assertEquals(second, readWallpaperFile(context, changed))
        }
}
