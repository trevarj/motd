package io.github.trevarj.motd.data.prefs

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ContentPreviewPrefsTest {
    @Test
    fun defaults_and_independent_values_round_trip() =
        runTest {
            val prefs: ContentPreviewPrefs =
                ContentPreviewPrefsImpl(
                    ApplicationProvider.getApplicationContext<Context>(),
                )

            assertEquals(ContentPreviewConfig(), prefs.config.first())

            prefs.setShowImages(false)
            assertEquals(ContentPreviewConfig(showImages = false), prefs.config.first())

            prefs.setShowLinkPreviews(false)
            assertEquals(
                ContentPreviewConfig(showImages = false, showLinkPreviews = false),
                prefs.config.first(),
            )

            prefs.setShowImages(true)
            assertEquals(
                ContentPreviewConfig(showImages = true, showLinkPreviews = false),
                prefs.config.first(),
            )

            prefs.setAutoLoadOnUnmetered(false)
            assertEquals(
                ContentPreviewConfig(showImages = true, showLinkPreviews = false, autoLoadOnUnmetered = false),
                prefs.config.first(),
            )

            prefs.setAutoLoadOnMetered(false)
            assertEquals(
                ContentPreviewConfig(
                    showImages = true,
                    showLinkPreviews = false,
                    autoLoadOnUnmetered = false,
                    autoLoadOnMetered = false,
                ),
                prefs.config.first(),
            )

            prefs.setShowCallCards(false)
            prefs.setShowLinkPreviews(true)
            assertEquals(
                ContentPreviewConfig(autoLoadOnUnmetered = false, autoLoadOnMetered = false, showCallCards = false),
                prefs.config.first(),
            )
        }

    @Test
    fun old_serialized_config_defaults_automatic_loading_on() {
        val restored =
            Json.decodeFromString<ContentPreviewConfig>(
                """{"showImages":false,"showLinkPreviews":false}""",
            )

        assertEquals(
            ContentPreviewConfig(
                showImages = false,
                showLinkPreviews = false,
            ),
            restored,
        )
    }
}
