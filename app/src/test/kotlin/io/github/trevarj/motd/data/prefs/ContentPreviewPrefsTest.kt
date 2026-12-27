package io.github.trevarj.motd.data.prefs

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

internal class FakeContentPreviewPrefs : ContentPreviewPrefs {
    override val config = MutableStateFlow(ContentPreviewConfig())

    override suspend fun updateConfig(transform: (ContentPreviewConfig) -> ContentPreviewConfig) = config.update(transform)
}

@RunWith(RobolectricTestRunner::class)
class ContentPreviewPrefsTest {
    private fun withPreferences(block: suspend (ContentPreviewPrefs) -> Unit) =
        runTest {
            val prefs = ContentPreviewPrefsImpl(ApplicationProvider.getApplicationContext<Context>())
            val original = prefs.config.first()
            try {
                block(prefs)
            } finally {
                prefs.updateConfig { original }
            }
        }

    @Test
    fun defaults_and_independent_values_round_trip() =
        withPreferences { prefs ->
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
    fun independent_channel_edits_keep_the_latest_network_and_preview_choices_while_disabled() =
        withPreferences { prefs ->
            val initial = ContentPreviewConfig(autoLoadOnUnmetered = false, showCallCards = false)
            prefs.updateConfig { initial }
            prefs.updateChannelAutoLoad { it.copy(enabled = true) }
            coroutineScope {
                launch { prefs.updateChannelAutoLoad { it.copy(images = false) } }
                launch { prefs.updateChannelAutoLoad { it.copy(videos = true) } }
                launch { prefs.updateChannelAutoLoad { it.copy(limitMb = 25) } }
                launch { prefs.setShowLinkPreviews(false) }
                launch { prefs.setAutoLoadOnMetered(false) }
            }
            prefs.updateChannelAutoLoad { it.copy(enabled = false) }
            val saved =
                initial.copy(
                    showLinkPreviews = false,
                    autoLoadOnMetered = false,
                    channelAutoLoad = ChannelAutoLoad(images = false, videos = true, limitMb = 25),
                )
            val reloaded = ContentPreviewPrefsImpl(ApplicationProvider.getApplicationContext<Context>())
            assertEquals(saved, reloaded.config.first())
            reloaded.updateChannelAutoLoad { it.copy(enabled = true) }
            assertEquals(saved.copy(channelAutoLoad = saved.channelAutoLoad.copy(enabled = true)), reloaded.config.first())
            reloaded.updateChannelAutoLoad { it.copy(limitMb = Int.MAX_VALUE) }
            assertEquals(
                5_000_000L,
                reloaded.config
                    .first()
                    .channelAutoLoad.limitBytes,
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
        assertEquals(ChannelAutoLoad(enabled = false, images = true, videos = false, limitMb = 5), restored.channelAutoLoad)
    }
}
