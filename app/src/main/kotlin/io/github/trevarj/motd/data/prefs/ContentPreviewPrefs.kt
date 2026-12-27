package io.github.trevarj.motd.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import javax.inject.Inject
import javax.inject.Singleton

internal val CHANNEL_AUTO_LOAD_MB_CHOICES = listOf(1, 5, 10, 25, 50)
private const val DEFAULT_CHANNEL_LIMIT_MB = 5

private fun channelLimitMb(saved: Int?): Int = saved?.takeIf { it in CHANNEL_AUTO_LOAD_MB_CHOICES } ?: DEFAULT_CHANNEL_LIMIT_MB

/** Optional extra restrictions on automatic channel downloads, in decimal megabytes per item. */
@Serializable
data class ChannelAutoLoad(
    val enabled: Boolean = false,
    val images: Boolean = true,
    val videos: Boolean = false,
    val limitMb: Int = DEFAULT_CHANNEL_LIMIT_MB,
) {
    val limitBytes: Long get() = channelLimitMb(limitMb) * 1_000_000L
}

/** Display and automatic-loading preferences for media, link previews, and local call cards. */
@Serializable
data class ContentPreviewConfig(
    val showImages: Boolean = true,
    val showLinkPreviews: Boolean = true,
    val autoLoadOnUnmetered: Boolean = true,
    val autoLoadOnMetered: Boolean = true,
    val showCallCards: Boolean = true,
    val channelAutoLoad: ChannelAutoLoad = ChannelAutoLoad(),
)

interface ContentPreviewPrefs {
    val config: Flow<ContentPreviewConfig>

    suspend fun updateConfig(transform: (ContentPreviewConfig) -> ContentPreviewConfig)

    suspend fun setShowImages(show: Boolean) = updateConfig { it.copy(showImages = show) }

    suspend fun setShowLinkPreviews(show: Boolean) = updateConfig { it.copy(showLinkPreviews = show) }

    suspend fun setShowCallCards(show: Boolean) = updateConfig { it.copy(showCallCards = show) }

    suspend fun setAutoLoadOnUnmetered(enabled: Boolean) = updateConfig { it.copy(autoLoadOnUnmetered = enabled) }

    suspend fun setAutoLoadOnMetered(enabled: Boolean) = updateConfig { it.copy(autoLoadOnMetered = enabled) }

    suspend fun updateChannelAutoLoad(transform: (ChannelAutoLoad) -> ChannelAutoLoad) = updateConfig { it.copy(channelAutoLoad = transform(it.channelAutoLoad)) }
}

private val Context.contentPreviewDataStore by preferencesDataStore("content_previews")
private val SHOW_IMAGES = booleanPreferencesKey("show_images")
private val SHOW_LINK_PREVIEWS = booleanPreferencesKey("show_link_previews")
private val SHOW_CALL_CARDS = booleanPreferencesKey("show_call_cards")
private val AUTO_LOAD_ON_UNMETERED = booleanPreferencesKey("auto_load_on_unmetered")
private val AUTO_LOAD_ON_METERED = booleanPreferencesKey("auto_load_on_metered")
private val CHANNEL_AUTO_LOAD = booleanPreferencesKey("channel_auto_load")
private val CHANNEL_IMAGES = booleanPreferencesKey("channel_images")
private val CHANNEL_VIDEOS = booleanPreferencesKey("channel_videos")
private val CHANNEL_LIMIT_MB = intPreferencesKey("channel_limit_mb")

private fun Preferences.previewConfig() =
    ContentPreviewConfig(
        showImages = this[SHOW_IMAGES] ?: true,
        showLinkPreviews = this[SHOW_LINK_PREVIEWS] ?: true,
        autoLoadOnUnmetered = this[AUTO_LOAD_ON_UNMETERED] ?: true,
        autoLoadOnMetered = this[AUTO_LOAD_ON_METERED] ?: true,
        showCallCards = this[SHOW_CALL_CARDS] ?: true,
        channelAutoLoad =
            ChannelAutoLoad(
                enabled = this[CHANNEL_AUTO_LOAD] ?: false,
                images = this[CHANNEL_IMAGES] ?: true,
                videos = this[CHANNEL_VIDEOS] ?: false,
                limitMb = channelLimitMb(this[CHANNEL_LIMIT_MB]),
            ),
    )

@Singleton
class ContentPreviewPrefsImpl
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) : ContentPreviewPrefs {
        private val store = context.contentPreviewDataStore

        override val config: Flow<ContentPreviewConfig> = store.data.map { it.previewConfig() }

        override suspend fun updateConfig(transform: (ContentPreviewConfig) -> ContentPreviewConfig) {
            store.edit { prefs ->
                val updated = transform(prefs.previewConfig())
                prefs[SHOW_IMAGES] = updated.showImages
                prefs[SHOW_LINK_PREVIEWS] = updated.showLinkPreviews
                prefs[SHOW_CALL_CARDS] = updated.showCallCards
                prefs[AUTO_LOAD_ON_UNMETERED] = updated.autoLoadOnUnmetered
                prefs[AUTO_LOAD_ON_METERED] = updated.autoLoadOnMetered
                prefs[CHANNEL_AUTO_LOAD] = updated.channelAutoLoad.enabled
                prefs[CHANNEL_IMAGES] = updated.channelAutoLoad.images
                prefs[CHANNEL_VIDEOS] = updated.channelAutoLoad.videos
                prefs[CHANNEL_LIMIT_MB] = channelLimitMb(updated.channelAutoLoad.limitMb)
            }
        }
    }
