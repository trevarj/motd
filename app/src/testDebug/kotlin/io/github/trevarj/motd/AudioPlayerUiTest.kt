package io.github.trevarj.motd

import android.content.ClipboardManager
import android.os.Looper
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTouchHeightIsEqualTo
import androidx.compose.ui.test.assertTouchWidthIsEqualTo
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import io.github.trevarj.motd.audio.AudioAttachment
import io.github.trevarj.motd.audio.AudioCacheStatus
import io.github.trevarj.motd.audio.AudioInputFailureKind
import io.github.trevarj.motd.audio.AudioPlaybackOrigin
import io.github.trevarj.motd.audio.AudioPlaybackRequest
import io.github.trevarj.motd.audio.AudioPlaybackState
import io.github.trevarj.motd.audio.AudioWaveform
import io.github.trevarj.motd.audio.projectAudioPlaybackState
import io.github.trevarj.motd.data.prefs.UiCornerStyle
import io.github.trevarj.motd.data.prefs.UiIconSet
import io.github.trevarj.motd.ui.chat.VoiceTranscriptFailureKind
import io.github.trevarj.motd.ui.chat.VoiceTranscriptState
import io.github.trevarj.motd.ui.components.AudioAttachmentPlayers
import io.github.trevarj.motd.ui.components.AudioMiniPlayer
import io.github.trevarj.motd.ui.components.assertMediaCornerPixels
import io.github.trevarj.motd.ui.settings.MediaShapePreview
import io.github.trevarj.motd.ui.theme.MotdTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
@Config(qualifiers = "w411dp-h891dp")
class AudioPlayerUiTest {
    @get:Rule(order = 1)
    val uiDispatcher = UiDispatcherResetRule()

    @get:Rule val compose = createComposeRule()

    @Test
    fun mediaShapeSampleDisablesDetailsWhileProductionBodyLongPressOpensThem() {
        var sample by mutableStateOf(true)
        val attachment = voiceAudio()
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                if (sample) {
                    MediaShapePreview()
                } else {
                    AudioAttachmentPlayers(
                        attachments = listOf(attachment),
                        playbackState = AudioPlaybackState(),
                        networkId = null,
                        isSelf = false,
                        onToggle = { _, _ -> },
                        onSeek = { _, _ -> },
                    )
                }
            }
        }

        val player = compose.onNodeWithTag("audio_player", useUnmergedTree = true)
        val clock = compose.onNodeWithTag("audio_player_time", useUnmergedTree = true)
        player.assert(SemanticsMatcher.keyNotDefined(SemanticsActions.OnLongClick))
        clock.performTouchInput { longClick() }
        compose.onNodeWithText("Open").assertDoesNotExist()
        compose.onNodeWithText("Save").assertDoesNotExist()
        compose.onNodeWithTag("settings_media_shape_preview").assertIsDisplayed()

        compose.runOnIdle { sample = false }
        player.assert(SemanticsMatcher.keyIsDefined(SemanticsActions.OnLongClick))
        compose.onNodeWithContentDescription("Voice message details", useUnmergedTree = true).assertDoesNotExist()
        clock.performTouchInput { longClick() }
        compose.onNodeWithText("Open").assertIsDisplayed()
        compose.onNodeWithText("Save").assertIsDisplayed()
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Test
    fun mediaCornerPresetsClipOrdinarySourceWrapperAndTrailingContentAndRestoreDefault() {
        val attachment = voiceAudio().copy(durationMs = 42_000, waveform = AudioWaveform(listOf(3, 12, 25, 31, 18, 8, 21, 5)))
        val corners = mutableStateOf(UiCornerStyle.DEFAULT)
        val branch = mutableStateOf(0)
        val fill = Color(0xFFCCDDEE)
        var pixelsPerDp = 1f
        var plays = 0
        compose.setContent {
            pixelsPerDp = LocalDensity.current.density
            MotdTheme(dynamicColor = false, mediaCornerStyle = corners.value) {
                MaterialTheme(colorScheme = MaterialTheme.colorScheme.copy(surfaceContainer = fill)) {
                    CompositionLocalProvider(LocalRippleConfiguration provides null) {
                        Box(Modifier.width(380.dp).background(Color.Cyan)) {
                            AudioAttachmentPlayers(
                                attachments = listOf(attachment),
                                playbackState = AudioPlaybackState(),
                                networkId = null,
                                isSelf = false,
                                cacheStatuses = mapOf(attachment.playbackId to AudioCacheStatus.CACHED),
                                onToggle = { _, _ -> plays++ },
                                onSeek = { _, _ -> },
                                sourceWrapper =
                                    if (branch.value == 1 || branch.value == 3) {
                                        { _, content -> Box(Modifier.testTag("media_source")) { content() } }
                                    } else {
                                        null
                                    },
                                trailingContent =
                                    if (branch.value >= 2) {
                                        { Text("Translation", color = MaterialTheme.colorScheme.onSurface) }
                                    } else {
                                        null
                                    },
                            )
                        }
                    }
                }
            }
        }
        for (surfaceBranch in 0..3) {
            compose.runOnIdle {
                branch.value = surfaceBranch
                corners.value = UiCornerStyle.DEFAULT
            }
            val player = compose.onNodeWithTag("audio_player_surface", useUnmergedTree = true)
            val baseline = player.captureToImage().asAndroidBitmap()
            val bounds = player.fetchSemanticsNode().boundsInRoot
            val toggle = compose.onNodeWithTag("audio_player_toggle", useUnmergedTree = true)
            val toggleBounds = toggle.fetchSemanticsNode().boundsInRoot
            for (preset in UiCornerStyle.entries + UiCornerStyle.DEFAULT) {
                compose.runOnIdle { corners.value = preset }
                val radius =
                    when (preset) {
                        UiCornerStyle.DEFAULT -> 26
                        UiCornerStyle.SQUARE -> 0
                        UiCornerStyle.SOFT -> 8
                        UiCornerStyle.ROUNDED -> 32
                    }
                val label = "branch=$surfaceBranch $preset"
                val pixels = player.captureToImage().asAndroidBitmap()
                val border = kotlin.math.ceil(pixelsPerDp).toInt()
                val inner = IntRect(border, border, pixels.width - border, pixels.height - border)
                assertMediaCornerPixels(pixels, (radius * pixelsPerDp - border).coerceAtLeast(0f), fill, pixelsPerDp, label, inner)
                assertTrue("$label has an outline", pixels.getPixel(pixels.width / 2, 0) != fill.toArgb())
                assertEquals("$label retains the player fill", fill.toArgb(), pixels.getPixel(pixels.width / 2, border + 1))
                assertEquals("$label unchanged player bounds", bounds, player.fetchSemanticsNode().boundsInRoot)
                assertEquals("$label unchanged control bounds", toggleBounds, toggle.fetchSemanticsNode().boundsInRoot)
                toggle
                    .assertIsDisplayed()
                    .assertIsEnabled()
                    .assertTouchWidthIsEqualTo(48.dp)
                    .assertTouchHeightIsEqualTo(48.dp)
                if (preset == UiCornerStyle.DEFAULT) assertTrue("$label restores baseline pixels", baseline.sameAs(pixels))
            }
            toggle.performClick()
        }
        assertEquals("every Surface branch keeps playback", 4, plays)
    }

    @Test fun uncached_primary_downloads_and_plays_the_requested_attachment() {
        val attachment = audio()
        var status by mutableStateOf(AudioCacheStatus.UNKNOWN)
        val toggles = mutableListOf<Pair<AudioAttachment, Long?>>()
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                AudioAttachmentPlayers(
                    attachments = listOf(attachment),
                    playbackState = AudioPlaybackState(),
                    cacheStatuses = mapOf(attachment.playbackId to status),
                    networkId = 7,
                    isSelf = false,
                    onToggle = { item, network -> toggles += item to network },
                    onSeek = { _, _ -> },
                )
            }
        }

        for (uncached in listOf(AudioCacheStatus.UNKNOWN, AudioCacheStatus.NOT_CACHED, AudioCacheStatus.PARTIAL)) {
            compose.runOnIdle { status = uncached }
            compose.onNodeWithContentDescription("Download and play audio").assertIsDisplayed().performClick()
        }
        compose.runOnIdle { assertEquals(List(3) { attachment to 7L }, toggles) }
    }

    @Test fun cached_audio_uses_play_action() {
        val attachment = audio()
        var played: AudioAttachment? = null
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                AudioAttachmentPlayers(
                    attachments = listOf(attachment),
                    playbackState = AudioPlaybackState(),
                    cacheStatuses = mapOf(attachment.playbackId to AudioCacheStatus.CACHED),
                    networkId = null,
                    isSelf = false,
                    onToggle = { item, _ -> played = item },
                    onSeek = { _, _ -> },
                )
            }
        }

        compose.onNodeWithContentDescription("Play audio").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(attachment, played) }
    }

    @Test fun encrypted_audio_uses_lock_icon_and_keeps_full_timestamp() {
        val attachment = audio().copy(encrypted = true)
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                AudioAttachmentPlayers(
                    attachments = listOf(attachment),
                    playbackState = AudioPlaybackState(),
                    cacheStatuses = mapOf(attachment.playbackId to AudioCacheStatus.CACHED),
                    networkId = null,
                    isSelf = false,
                    formattedTime = "12:34 PM",
                    onToggle = { _, _ -> },
                    onSeek = { _, _ -> },
                )
            }
        }

        compose.onNodeWithContentDescription("Encrypted audio").assertIsDisplayed()
        compose.onNodeWithText("12:34 PM").assertIsDisplayed()
    }

    @Test fun loading_cancels_and_failure_retries_through_the_primary_control() {
        val attachment = audio()
        var state by mutableStateOf(
            AudioPlaybackState(activeId = attachment.playbackId, loading = true, loadingFraction = 0.25f),
        )
        val toggles = mutableListOf<Pair<AudioAttachment, Long?>>()
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                AudioAttachmentPlayers(
                    attachments = listOf(attachment),
                    playbackState = state,
                    networkId = 7,
                    isSelf = false,
                    onToggle = { item, network -> toggles += item to network },
                    onSeek = { _, _ -> },
                )
            }
        }

        compose.onNodeWithContentDescription("Cancel audio loading").assertIsDisplayed().performClick()
        compose.runOnIdle { state = state.copy(loadingFraction = null) }
        compose.onNodeWithContentDescription("Cancel audio loading").assertIsDisplayed().performClick()
        compose.runOnIdle { state = state.copy(loading = false, error = "Unsupported codec") }
        compose.onNodeWithText("Couldn’t play · Unsupported codec").assertIsDisplayed()
        compose.onNodeWithContentDescription("Retry audio").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(List(3) { attachment to 7L }, toggles) }
    }

    @Test
    fun remote_download_retry_keeps_its_card_metadata_and_message_actions_until_playback() {
        val attachment = voiceAudio("https://files.example/private/voice.opus?token=hidden#motd-key=private").copy(encrypted = true)
        val origin = audioOrigin(isSelf = false)
        val player = ProjectionPlayer()
        val item =
            SimpleBasePlayer.MediaItemData
                .Builder(attachment.playbackId)
                .setMediaItem(MediaItem.Builder().setMediaId(attachment.playbackId).build())
                .setDurationUs(60_000_000)
                .build()
        val ready =
            SimpleBasePlayer.State
                .Builder()
                .setPlaylist(listOf(item))
                .setPlaybackState(Player.STATE_READY)
                .build()
        var state by mutableStateOf(
            AudioPlaybackState(
                activeId = attachment.playbackId,
                error = "The media host returned HTTP 404.",
                attachment = attachment,
                origin = origin,
                downloadFailure = AudioInputFailureKind.HTTP_FAILED,
            ),
        )
        val retries = mutableListOf<AudioPlaybackRequest>()
        var actions = 0
        compose.setContent {
            MotdTheme(dynamicColor = false, uiIconSet = UiIconSet.LUCIDE) {
                AudioAttachmentPlayers(
                    attachments = listOf(attachment),
                    playbackState = state,
                    networkId = origin.networkId,
                    origin = origin,
                    isSelf = false,
                    formattedTime = "12:34 PM",
                    onToggle = { item, network ->
                        retries += AudioPlaybackRequest(item, network, origin)
                        state = state.copy(error = null, loading = true)
                    },
                    onSeek = { _, _ -> },
                    onMessageActions = { actions++ },
                )
            }
        }

        val card = compose.onNodeWithTag("audio_player", useUnmergedTree = true)
        val timestamp = compose.onNodeWithTag("audio_message_send_time", useUnmergedTree = true)
        val bounds = card.getUnclippedBoundsInRoot()
        val timestampBounds = timestamp.getUnclippedBoundsInRoot()
        assertTrue(timestampBounds.top >= bounds.bottom)
        compose.onNodeWithText("Download failed").assertIsDisplayed()
        compose.onNodeWithText("files.example").assertIsDisplayed()
        compose.onNodeWithText("hidden", substring = true).assertDoesNotExist()
        compose.onNodeWithText("private", substring = true).assertDoesNotExist()

        card.performTouchInput { longClick() }
        compose.onNodeWithText("The media host returned HTTP 404.").assertIsDisplayed()
        compose.onNodeWithTag("remote_media_context_action").performClick()
        compose.onNodeWithTag("audio_details_message_actions").performClick()
        compose.runOnIdle {
            assertEquals(1, actions)
            assertTrue(retries.isEmpty())
        }
        card.performTouchInput { click(Offset(12f, center.y)) }
        compose.onNodeWithText("Downloading…").assertIsDisplayed()
        assertEquals(bounds, card.getUnclippedBoundsInRoot())
        assertEquals(timestampBounds, timestamp.getUnclippedBoundsInRoot())
        card.performTouchInput { click(center) }
        card.performTouchInput { longClick() }
        compose.onNodeWithTag("audio_details_message_actions").performClick()
        compose.runOnIdle {
            assertEquals(2, actions)
            assertEquals(listOf(AudioPlaybackRequest(attachment, origin.networkId, origin)), retries)
            player.publish(ready.buildUpon().setPlaybackState(Player.STATE_BUFFERING).build())
            state = projectAudioPlaybackState(state, player)
        }
        compose.onNodeWithText("Downloading…").assertIsDisplayed()
        compose.runOnIdle {
            player.publish(ready)
            state = projectAudioPlaybackState(state, player)
        }
        compose.onNodeWithText("Downloading…").assertDoesNotExist()
        compose.onNodeWithTag("audio_player_scrubber", useUnmergedTree = true).assertIsEnabled()
        timestamp.assertIsDisplayed()
    }

    @Test
    fun the_same_audio_url_in_another_message_does_not_inherit_the_failed_download() {
        val attachment = audio()
        val failedOrigin = audioOrigin(isSelf = false)
        val otherOrigin = failedOrigin.copy(eventId = 8, msgid = "other")
        val state =
            AudioPlaybackState(
                activeId = attachment.playbackId,
                origin = failedOrigin,
                error = "The audio host could not provide the file",
                downloadFailure = AudioInputFailureKind.HTTP_FAILED,
            )
        var requestedOrigin: AudioPlaybackOrigin? = null
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                Column {
                    for (origin in listOf(failedOrigin, otherOrigin)) {
                        AudioAttachmentPlayers(
                            attachments = listOf(attachment),
                            playbackState = state,
                            networkId = origin.networkId,
                            origin = origin,
                            isSelf = false,
                            onToggle = { _, _ -> requestedOrigin = origin },
                            onSeek = { _, _ -> },
                        )
                    }
                }
            }
        }

        compose.onNodeWithText("Download failed").assertIsDisplayed()
        compose.onNodeWithContentDescription("Download and play audio").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(otherOrigin, requestedOrigin) }
    }

    @Test
    fun expired_links_and_local_file_errors_keep_their_playback_explanation() {
        val remote = audio()
        val local = AudioAttachment(url = "file:///missing.ogg")
        var attachment by mutableStateOf(remote)
        var error by mutableStateOf("This audio link has expired")
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                AudioAttachmentPlayers(
                    attachments = listOf(attachment),
                    playbackState = AudioPlaybackState(activeId = attachment.playbackId, error = error),
                    networkId = null,
                    isSelf = false,
                    onToggle = { _, _ -> },
                    onSeek = { _, _ -> },
                )
            }
        }

        compose.onNodeWithText("Couldn’t play · This audio link has expired").assertIsDisplayed()
        compose.onNodeWithText("Download failed").assertDoesNotExist()
        compose.runOnIdle {
            attachment = local
            error = "The local audio file is unavailable"
        }
        compose.onNodeWithText("Couldn’t play · The local audio file is unavailable").assertIsDisplayed()
        compose.onNodeWithText("Download failed").assertDoesNotExist()
    }

    @Test fun playback_http_consent_precedes_download_and_play_and_can_be_cancelled() {
        val attachment = voiceAudio("http://files.example/voice.opus#motd-key=secret").copy(encrypted = true)
        var played: AudioAttachment? = null
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                AudioAttachmentPlayers(
                    attachments = listOf(attachment),
                    playbackState = AudioPlaybackState(),
                    networkId = 7,
                    isSelf = false,
                    onToggle = { item, _ -> played = item },
                    onSeek = { _, _ -> },
                )
            }
        }

        compose.onNodeWithTag("audio_player_toggle").performClick()
        compose.onNodeWithText("Play Cleartext Audio?").assertIsDisplayed()
        compose.runOnIdle { assertNull(played) }
        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle { assertNull(played) }
        compose.onNodeWithTag("audio_player_toggle").performClick()
        compose.onNodeWithText("Play", substring = false).performClick()
        compose.runOnIdle { assertEquals(attachment, played) }
    }

    @Test fun inactive_loading_failed_and_unknown_duration_players_do_not_offer_seek() {
        val attachment = audio().copy(durationMs = 60_000)
        var state by mutableStateOf(AudioPlaybackState())
        var cache by mutableStateOf(AudioCacheStatus.CACHED)
        val seeks = mutableListOf<Long>()
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                AudioAttachmentPlayers(
                    attachments = listOf(attachment),
                    playbackState = state,
                    cacheStatuses = mapOf(attachment.playbackId to cache),
                    networkId = null,
                    isSelf = false,
                    onToggle = { _, _ -> },
                    onSeek = { _, position -> seeks += position },
                )
            }
        }

        val active = AudioPlaybackState(activeId = attachment.playbackId, durationMs = 60_000, canSeek = true)
        for ((next, status) in listOf(
            AudioPlaybackState() to AudioCacheStatus.CACHED,
            AudioPlaybackState() to AudioCacheStatus.NOT_CACHED,
            active.copy(loading = true, canSeek = false) to AudioCacheStatus.CACHED,
            active.copy(error = "Failed", canSeek = false) to AudioCacheStatus.CACHED,
            active.copy(durationMs = null, canSeek = false) to AudioCacheStatus.CACHED,
            active.copy(durationMs = 0, canSeek = false) to AudioCacheStatus.CACHED,
        )) {
            compose.runOnIdle {
                state = next
                cache = status
            }
            compose
                .onNodeWithTag("audio_player_scrubber", useUnmergedTree = true)
                .assertIsNotEnabled()
                .assert(SemanticsMatcher.keyNotDefined(SemanticsActions.SetProgress))
                .performTouchInput { click(center) }
        }
        compose.runOnIdle { assertTrue(seeks.isEmpty()) }
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    @Test
    fun cancelled_download_and_prepare_disable_both_scrubbers_until_media_is_ready() {
        val attachment = audio().copy(durationMs = 60_000)
        val player = ProjectionPlayer()
        var state by mutableStateOf(
            AudioPlaybackState(
                activeId = attachment.playbackId,
                attachment = attachment,
                durationMs = 60_000,
                loading = true,
            ),
        )
        val inlineSeeks = mutableListOf<Long>()
        val miniSeeks = mutableListOf<Long>()
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                Column {
                    AudioAttachmentPlayers(
                        attachments = listOf(attachment),
                        playbackState = state,
                        networkId = null,
                        isSelf = false,
                        onToggle = { _, _ -> },
                        onSeek = { _, position -> inlineSeeks += position },
                    )
                    AudioMiniPlayer(
                        state = state,
                        onToggle = {},
                        onCancelLoading = {},
                        onRetry = {},
                        onDismiss = {},
                        onSeek = { miniSeeks += it },
                        onOpenOrigin = {},
                    )
                }
            }
        }

        val item =
            SimpleBasePlayer.MediaItemData
                .Builder(attachment.playbackId)
                .setMediaItem(MediaItem.Builder().setMediaId(attachment.playbackId).build())
                .setDurationUs(60_000_000)
                .build()
        val ready =
            SimpleBasePlayer.State
                .Builder()
                .setPlaylist(listOf(item))
                .setPlaybackState(Player.STATE_READY)
                .setContentPositionMs(15_000)
                .build()
        val buffering = ready.buildUpon().setPlaybackState(Player.STATE_BUFFERING).build()
        val cancelled = SimpleBasePlayer.State.Builder().build()
        val scrubbers = listOf("audio_player_scrubber", "audio_mini_scrubber")

        fun project(
            next: SimpleBasePlayer.State,
            cancel: Boolean = false,
        ) {
            compose.runOnIdle {
                player.publish(next)
                if (cancel) state = state.copy(loading = false, loadingFraction = null, playing = false, positionMs = 0)
                state = projectAudioPlaybackState(state, player)
            }
        }

        fun assertNoSeek() {
            for (tag in scrubbers) {
                compose
                    .onNodeWithTag(tag, useUnmergedTree = true)
                    .assertIsNotEnabled()
                    .assert(SemanticsMatcher.keyNotDefined(SemanticsActions.SetProgress))
                    .performTouchInput { click(center) }
            }
            compose.runOnIdle {
                assertFalse(state.canSeek)
                assertEquals(attachment.playbackId, state.activeId)
                assertTrue(inlineSeeks.isEmpty())
                assertTrue(miniSeeks.isEmpty())
            }
        }

        // Downloading has no item; cancelling preserves the identity and displayed duration.
        project(cancelled)
        assertNoSeek()
        project(cancelled, cancel = true)
        assertNoSeek()
        compose.runOnIdle {
            assertFalse(state.loading)
            assertEquals(60_000L, state.durationMs)
            assertEquals(0, player.mediaItemCount)
        }

        // A known duration while preparing is still not prepared media.
        project(buffering)
        assertNoSeek()
        project(cancelled, cancel = true)
        assertNoSeek()
        compose.runOnIdle { assertEquals(60_000L, state.durationMs) }

        // Metadata duration cannot make idle, failed, or unknown-duration media seekable.
        for (unprepared in listOf(
            ready.buildUpon().setPlaybackState(Player.STATE_IDLE).build(),
            ready
                .buildUpon()
                .setPlaybackState(Player.STATE_IDLE)
                .setPlayerError(PlaybackException("Failed", null, PlaybackException.ERROR_CODE_UNSPECIFIED))
                .build(),
            ready.buildUpon().setPlaylist(listOf(item.buildUpon().setDurationUs(C.TIME_UNSET).build())).build(),
            ready.buildUpon().setPlaylist(listOf(item.buildUpon().setDurationUs(0).build())).build(),
        )) {
            project(unprepared)
            assertNoSeek()
        }

        for (playing in listOf(false, true)) {
            project(ready.buildUpon().setPlayWhenReady(playing, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST).build())
            compose.runOnIdle {
                assertTrue(state.canSeek)
                assertEquals(playing, state.playing)
            }
            for (tag in scrubbers) {
                val seeks = if (tag == "audio_player_scrubber") inlineSeeks else miniSeeks
                compose
                    .onNodeWithTag(tag, useUnmergedTree = true)
                    .assertIsEnabled()
                    .performTouchInput { click(Offset(width * 0.25f, center.y)) }
                compose.runOnIdle { assertEquals(15_000L, seeks.last()) }
                compose
                    .onNodeWithTag(tag, useUnmergedTree = true)
                    .performSemanticsAction(SemanticsActions.SetProgress) { assertTrue(it(0.5f)) }
                compose.runOnIdle { assertEquals(30_000L, seeks.last()) }
            }
        }
        compose.runOnIdle {
            inlineSeeks.clear()
            miniSeeks.clear()
        }
        // Removing a previously ready item also withdraws the capability.
        project(cancelled)
        assertNoSeek()
    }

    @Test fun paused_and_playing_players_seek_by_touch_and_accessibility_and_keep_position() {
        val attachment = audio()
        var state by mutableStateOf(
            AudioPlaybackState(activeId = attachment.playbackId, durationMs = 60_000, positionMs = 15_000, canSeek = true),
        )
        val seeks = mutableListOf<Long>()
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                AudioAttachmentPlayers(
                    attachments = listOf(attachment),
                    playbackState = state,
                    networkId = null,
                    isSelf = false,
                    onToggle = { _, _ -> },
                    onSeek = { _, position ->
                        seeks += position
                        state = state.copy(positionMs = position)
                    },
                )
            }
        }

        val scrubber = compose.onNodeWithTag("audio_player_scrubber", useUnmergedTree = true)
        scrubber.assertIsEnabled().assert(
            SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo(0.25f, 0f..1f)),
        )
        scrubber.performSemanticsAction(SemanticsActions.SetProgress) { assertTrue(it(0.5f)) }
        compose.onNodeWithText("0:30 / 1:00").assertIsDisplayed()
        scrubber.performTouchInput { click(Offset(width * 0.25f, center.y)) }
        compose.runOnIdle {
            assertEquals(listOf(30_000L, 15_000L), seeks)
            state = state.copy(playing = true, durationMs = 120_000)
        }
        compose.onNodeWithContentDescription("Pause audio").assertIsDisplayed()
        scrubber.assertIsEnabled().performTouchInput { click(Offset(width * 0.75f, center.y)) }
        scrubber.performSemanticsAction(SemanticsActions.SetProgress) { assertTrue(it(0.5f)) }
        compose.runOnIdle { assertEquals(listOf(30_000L, 15_000L, 90_000L, 60_000L), seeks) }
        compose.onNodeWithText("1:00 / 2:00").assertIsDisplayed()
    }

    @Test fun real_envelopes_arrive_in_place_and_never_leak_from_another_item() {
        var attachment by mutableStateOf(voiceAudio())
        val other = voiceAudio("https://files.example/other.opus")
        val envelope = AudioWaveform(listOf(0, 31, 0))
        var state by mutableStateOf(
            AudioPlaybackState(activeId = other.playbackId, attachment = other, waveform = envelope),
        )
        var derived by mutableStateOf<Map<String, AudioWaveform>>(emptyMap())
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                AudioAttachmentPlayers(
                    attachments = listOf(attachment),
                    playbackState = state,
                    derivedWaveforms = derived,
                    networkId = null,
                    isSelf = false,
                    onToggle = { _, _ -> },
                    onSeek = { _, _ -> },
                )
            }
        }

        val scrubber = compose.onNodeWithTag("audio_player_scrubber", useUnmergedTree = true)
        val flat = scrubber.captureToImage().asAndroidBitmap()
        val inset = flat.height / 8
        val background = flat.getPixel(flat.width / 2, inset)
        val trackRows = (inset until flat.height - inset).filter { flat.getPixel(flat.width / 2, it) != background }
        assertTrue("no-data track had ${trackRows.size} painted rows", trackRows.size in 1..with(compose.density) { 4.dp.roundToPx() + 1 })
        assertEquals("fallback track centered in its seek target", flat.height / 2f, (trackRows.first() + trackRows.last() + 1) / 2f, 1f)
        compose.runOnIdle { derived = mapOf(attachment.playbackId to envelope) }
        val analyzed = scrubber.captureToImage().asAndroidBitmap()
        assertFalse("derived envelope must replace the flat track without remounting", flat.sameAs(analyzed))

        fun tallestBar(
            start: Int,
            end: Int,
        ): Int = (start until end).maxOf { x -> (inset until analyzed.height - inset).count { y -> analyzed.getPixel(x, y) != background } }

        assertTrue("middle peak must span the track height", tallestBar(analyzed.width / 3, 2 * analyzed.width / 3) >= with(compose.density) { 20.dp.roundToPx() })
        assertTrue("quiet samples must stay short", tallestBar(0, analyzed.width / 4) <= with(compose.density) { 6.dp.roundToPx() })
        compose.runOnIdle {
            derived = emptyMap()
            state = state.copy(activeId = attachment.playbackId, attachment = attachment)
        }
        assertTrue("current-item envelope must be used", analyzed.sameAs(scrubber.captureToImage().asAndroidBitmap()))
        compose.runOnIdle { attachment = voiceAudio("https://files.example/third.opus") }
        assertTrue("other-item envelope must not leak into this timeline", flat.sameAs(scrubber.captureToImage().asAndroidBitmap()))
        compose.runOnIdle { attachment = attachment.copy(waveform = envelope) }
        assertTrue("supplied envelope must be used", analyzed.sameAs(scrubber.captureToImage().asAndroidBitmap()))
    }

    @Test fun voice_shares_wav_playback_paint_and_clock_alignment_with_an_optional_footer_action() {
        val wav =
            AudioAttachment(
                url = "https://files.example/recording.wav",
                durationMs = 60_000,
                waveform = AudioWaveform(listOf(2, 16, 31, 5, 20)),
            )
        val voice = wav.copy(voice = true)
        var item by mutableStateOf(wav)
        var playing by mutableStateOf(false)
        var ready by mutableStateOf(true)
        val requests = mutableListOf<AudioAttachment>()
        val seeks = mutableListOf<Long>()
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                AudioAttachmentPlayers(
                    attachments = listOf(item),
                    playbackState =
                        AudioPlaybackState(
                            activeId = item.playbackId,
                            attachment = item,
                            durationMs = item.durationMs,
                            positionMs = 15_000,
                            playing = playing,
                            canSeek = true,
                        ),
                    networkId = null,
                    isSelf = false,
                    formattedTime = "1:58 PM",
                    transcriptionEnabled = true,
                    transcriptionReady = ready,
                    onTranscribe = { request, _ -> requests += request.attachment },
                    onToggle = { _, _ -> playing = !playing },
                    onSeek = { _, time -> seeks += time },
                )
            }
        }

        fun node(tag: String) = compose.onNodeWithTag(tag, useUnmergedTree = true)

        fun bounds(tag: String) = node(tag).fetchSemanticsNode().boundsInRoot

        val action = node("audio_transcription_action")
        val track = node("audio_player_scrubber")
        val toggle = node("audio_player_toggle")
        val clocks = listOf("audio_player_time", "audio_message_send_time")
        val tags = clocks + listOf("audio_player", "audio_player_toggle_face", "audio_player_scrubber")
        compose.onNodeWithText("recording.wav", useUnmergedTree = true).assertIsDisplayed()
        action.assertDoesNotExist()
        val reference = tags.associateWith(::bounds)
        val waveform = track.assertHeightIsEqualTo(48.dp).captureToImage().asAndroidBitmap()
        compose.runOnIdle { playing = true }
        compose.onNodeWithContentDescription("Pause audio").assertIsDisplayed()
        val pause = toggle.captureToImage().asAndroidBitmap()
        compose.runOnIdle {
            item = voice
            ready = false
        }
        compose.onNodeWithText("Voice Message", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("recording.wav", useUnmergedTree = true).assertDoesNotExist()
        action.assertDoesNotExist()
        assertTrue("same Pause face during playback", pause.sameAs(toggle.captureToImage().asAndroidBitmap()))
        toggle.performTouchInput { click() }
        compose.onNodeWithContentDescription("Play audio").assertIsDisplayed()
        assertEquals(reference, tags.associateWith(::bounds))
        assertTrue("same painted waveform for matching peaks", waveform.sameAs(track.captureToImage().asAndroidBitmap()))

        compose.runOnIdle { ready = true }
        action.assertIsDisplayed()
        assertEquals(reference, tags.associateWith(::bounds))
        assertTrue("Transcribe does not shorten or shift the waveform", waveform.sameAs(track.captureToImage().asAndroidBitmap()))
        val seek = bounds("audio_player_scrubber")
        val button = bounds("audio_transcription_action")
        val mark = bounds("audio_transcription_mark")
        assertTrue("button below the seek target", button.top >= seek.bottom)
        assertEquals(with(compose.density) { 4.dp.toPx() }, mark.left - bounds(clocks.first()).right, 1f)
        for (tag in clocks) {
            assertEquals("$tag aligned with Transcribe", bounds(tag).center.y, mark.center.y, 1f)
        }
        track.performTouchInput {
            click(Offset(mark.center.x - seek.left, height - 2f))
            click(Offset(width * 0.9f, center.y))
        }
        action.performTouchInput { click(Offset(center.x, 2f)) }
        node("audio_transcription_mark").performTouchInput { click() }
        compose.runOnIdle {
            assertEquals(2, seeks.size)
            assertTrue("seek reaches the trailing waveform: $seeks", seeks.last() in 53_000L..55_000L)
            assertEquals(listOf(voice, voice), requests)
        }
    }

    @Test fun keyboard_focus_activates_transcription_without_toggling_playback() {
        val attachment = voiceAudio()
        lateinit var inputMode: InputModeManager
        var toggles = 0
        val transcriptions = mutableListOf<AudioAttachment>()
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                inputMode = LocalInputModeManager.current
                AudioAttachmentPlayers(
                    attachments = listOf(attachment),
                    playbackState = AudioPlaybackState(),
                    networkId = null,
                    isSelf = false,
                    onToggle = { _, _ -> toggles++ },
                    onSeek = { _, _ -> },
                    transcriptionEnabled = true,
                    transcriptionReady = true,
                    onTranscribe = { request, _ -> transcriptions += request.attachment },
                )
            }
        }
        compose.runOnIdle { inputMode.requestInputMode(InputMode.Keyboard) }
        val action = compose.onNodeWithTag("audio_transcription_action", useUnmergedTree = true)
        action.performSemanticsAction(SemanticsActions.RequestFocus) { assertTrue(it()) }
        action.assertIsFocused().performKeyInput { keyDown(Key.Enter) }
        compose.runOnIdle { assertTrue(transcriptions.isEmpty()) }
        action.performKeyInput { keyUp(Key.Enter) }
        compose.runOnIdle {
            assertEquals(listOf(attachment), transcriptions)
            assertEquals(0, toggles)
        }
    }

    @Test fun voice_and_generic_controls_keep_separate_touch_targets_with_enlarged_text() {
        var voice by mutableStateOf(false)
        var fontScale by mutableStateOf(1f)
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                    AudioAttachmentPlayers(
                        attachments = listOf(audio().copy(voice = voice, encrypted = true, durationMs = 60_000)),
                        playbackState = AudioPlaybackState(),
                        formattedTime = "12:34 PM",
                        networkId = null,
                        origin = audioOrigin(isSelf = true),
                        isSelf = true,
                        onToggle = { _, _ -> },
                        onSeek = { _, _ -> },
                    )
                }
            }
        }
        for ((nextVoice, scale) in listOf(false to 1f, true to 1f, false to 2f, true to 2f)) {
            compose.runOnIdle {
                voice = nextVoice
                fontScale = scale
            }
            val targets =
                listOf("audio_player_toggle", "audio_player_scrubber")
                    .map { compose.onNodeWithTag(it, useUnmergedTree = true).getUnclippedBoundsInRoot() }
            for (target in targets) {
                assertTrue(target.right - target.left >= 48.dp)
                assertTrue(target.bottom - target.top >= 48.dp)
            }
            val (play, seek) = targets
            val rail = compose.onNodeWithTag("audio_player", useUnmergedTree = true).getUnclippedBoundsInRoot()
            val elapsed = compose.onNodeWithTag("audio_player_time", useUnmergedTree = true).getUnclippedBoundsInRoot()
            val send = compose.onNodeWithText("12:34 PM", useUnmergedTree = true).assertIsDisplayed().getUnclippedBoundsInRoot()
            val status = compose.onNodeWithContentDescription("Sent", useUnmergedTree = true).assertIsDisplayed().getUnclippedBoundsInRoot()
            assertEquals((rail.top + rail.bottom).value / 2, (play.top + play.bottom).value / 2, 1f)
            assertTrue(play.right <= minOf(seek.left, elapsed.left, status.left))
            assertTrue(seek.bottom <= minOf(elapsed.top, send.top, status.top))
            if (!nextVoice) {
                val title = compose.onNodeWithText("song.ogg", useUnmergedTree = true).assertIsDisplayed().getUnclippedBoundsInRoot()
                assertTrue(title.left >= play.right && title.bottom <= seek.top)
            }
            assertTrue(status.right <= send.left && (status.top + status.bottom) / 2 in send.top..send.bottom)
            compose.onNodeWithContentDescription("Encrypted audio", useUnmergedTree = true).assertIsDisplayed()
        }
    }

    @Test fun voice_footer_keeps_full_clocks_and_independent_targets_at_both_widths() {
        val attachment = voiceAudio().copy(durationMs = 60_000, waveform = AudioWaveform(listOf(2, 16, 31, 5, 20)))
        val playback = AudioPlaybackState(activeId = attachment.playbackId, durationMs = 60_000, positionMs = 15_000, canSeek = true)
        var narrow by mutableStateOf(false)
        var rtl by mutableStateOf(false)
        var plays = 0
        val seeks = mutableListOf<Long>()
        val transcripts = mutableListOf<AudioAttachment>()
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                val density = LocalDensity.current
                CompositionLocalProvider(
                    LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
                    LocalDensity provides Density(density.density, if (narrow) 2f else 1f),
                ) {
                    AudioAttachmentPlayers(
                        attachments = listOf(attachment),
                        playbackState = playback,
                        networkId = 7,
                        isSelf = false,
                        modifier = Modifier.width(if (narrow) 320.dp else 411.dp),
                        formattedTime = "12:34 PM",
                        transcriptionEnabled = true,
                        transcriptionReady = true,
                        onTranscribe = { request, _ -> transcripts += request.attachment },
                        onToggle = { _, _ -> plays++ },
                        onSeek = { _, time -> seeks += time },
                    )
                }
            }
        }

        fun node(tag: String) = compose.onNodeWithTag(tag, useUnmergedTree = true)

        for ((compact, mirrored) in listOf(false to false, false to true, true to true)) {
            compose.runOnIdle {
                narrow = compact
                rtl = mirrored
            }
            val shell = node("audio_player").getUnclippedBoundsInRoot()
            val face = node("audio_player_toggle_face").getUnclippedBoundsInRoot()
            val inset = if (mirrored) shell.right - face.right else face.left - shell.left
            assertTrue("play face inset $inset", inset in 7.dp..9.dp)
            val targets = listOf("audio_player_toggle", "audio_player_scrubber", "audio_transcription_action")
            val bounds = targets.map { node(it).assertIsDisplayed().getUnclippedBoundsInRoot() }
            bounds.forEachIndexed { index, box ->
                assertTrue("${targets[index]}: $box", box.right - box.left >= 48.dp)
                if (index < 2) assertTrue("${targets[index]}: $box", box.bottom - box.top >= 48.dp)
                assertTrue(box.left >= shell.left && box.top >= shell.top && box.right <= shell.right && box.bottom <= shell.bottom)
                for (other in bounds.take(index)) {
                    assertTrue("overlap $box $other", box.right <= other.left || other.right <= box.left || box.bottom <= other.top || other.bottom <= box.top)
                }
            }
            node("audio_transcription_action")
                .assertContentDescriptionEquals("Transcribe")
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
                .assertTouchWidthIsEqualTo(48.dp)
            for (value in listOf("0:15 / 1:00", "12:34 PM")) {
                val layouts = mutableListOf<TextLayoutResult>()
                val text = compose.onNodeWithText(value, useUnmergedTree = true).assertIsDisplayed()
                text.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(layouts)) }
                val layout = layouts.single()
                val visible = text.fetchSemanticsNode().boundsInRoot
                val lineWidth = layout.getLineRight(0) - layout.getLineLeft(0)
                val message = "$value compact=$compact visible=$visible lineWidth=$lineWidth size=${layout.size} limits=${layout.layoutInput.constraints}"
                assertEquals(message, 1, layout.lineCount)
                assertEquals(message, value.length, layout.getLineEnd(0))
                assertFalse(message, layout.isLineEllipsized(0))
                assertFalse(message, layout.didOverflowHeight)
                assertTrue(message, lineWidth <= visible.width + 1f && layout.multiParagraph.height <= visible.height + 1f)
                if (value.contains('/')) {
                    assertEquals(ResolvedTextDirection.Ltr, layout.getParagraphDirection(0))
                }
            }
            val elapsed = node("audio_player_time").getUnclippedBoundsInRoot()
            val send = node("audio_message_send_time").getUnclippedBoundsInRoot()
            val badge = bounds[2]
            val mark = node("audio_transcription_mark").getUnclippedBoundsInRoot()
            val seek = bounds[1]
            val bodyWidth = seek.right - seek.left
            assertEquals(48f, (face.right - face.left).value, 1f)
            assertEquals(48f, (face.bottom - face.top).value, 1f)
            assertEquals((shell.top + shell.bottom).value / 2, (face.top + face.bottom).value / 2, 1f)
            assertTrue(if (mirrored) face.left >= seek.right else face.right <= seek.left)
            assertTrue(seek.bottom <= minOf(elapsed.top, send.top, badge.top))
            assertTrue(mark.top >= badge.top && mark.bottom <= badge.bottom)
            if (elapsed.right - elapsed.left + (badge.right - badge.left) <= bodyWidth) {
                val gap = if (mirrored) elapsed.left - mark.right else mark.left - elapsed.right
                assertTrue("mark follows elapsed time: $gap", gap in 3.dp..5.dp)
                assertEquals((elapsed.top + elapsed.bottom).value / 2, (mark.top + mark.bottom).value / 2, 1f)
            } else {
                assertTrue(compact && elapsed.bottom <= badge.top)
                assertEquals(seek.right.value, badge.right.value, 1f)
            }
            val endGap = if (mirrored) send.left - shell.left else shell.right - send.right
            assertTrue("send time must stay at the logical end: $endGap", endGap in 10.dp..14.dp)
            assertTrue(send.bottom <= shell.bottom)
            if (!compact || send.top < badge.bottom) {
                assertTrue(if (mirrored) send.right <= badge.left else send.left >= badge.right)
                assertEquals((send.top + send.bottom).value / 2, (mark.top + mark.bottom).value / 2, 1f)
            }
            val details = compose.onNode(hasAnyAncestor(isDialog()) and hasText("Voice Message"), useUnmergedTree = true)
            node(targets[0]).performTouchInput { click() }
            details.assertDoesNotExist()
            node(targets[1]).performTouchInput { click(Offset(width * 0.875f, center.y)) }
            details.assertDoesNotExist()
            node("audio_player_time").performTouchInput { click() }
            node("audio_message_send_time").performTouchInput { click() }
            details.assertDoesNotExist()
            node("audio_transcription_mark").performTouchInput { click() }
            details.assertDoesNotExist()
        }
        compose.runOnIdle {
            assertEquals(3, plays)
            assertEquals(listOf(52_500L, 7_500L, 7_500L), seeks)
            assertEquals(listOf(attachment, attachment, attachment), transcripts)
        }
        node("audio_player_time").performTouchInput { longClick() }
        compose.onNode(hasAnyAncestor(isDialog()) and hasText("Voice Message"), useUnmergedTree = true).assertIsDisplayed()
    }

    private fun assertMiniRail(
        voice: Boolean,
        rtl: Boolean,
    ) {
        val band = compose.onNodeWithTag("audio_mini_player").assertHeightIsEqualTo(48.dp).getUnclippedBoundsInRoot()
        val shell = compose.onNodeWithTag("audio_mini_shell").assertHeightIsEqualTo(36.dp).getUnclippedBoundsInRoot()
        assertTrue(shell.top > band.top && shell.bottom < band.bottom)
        val slots =
            buildList {
                addAll(listOf("toggle", "context", "scrubber", "time"))
                if (voice) add("speed")
                add("close")
            }
        val bounds =
            slots.map { slot ->
                val node = compose.onNodeWithTag("audio_mini_$slot").assertIsDisplayed()
                if (slot != "time") node.assertHeightIsEqualTo(48.dp).assertWidthIsAtLeast(48.dp)
                node.getUnclippedBoundsInRoot().also {
                    assertTrue("$slot outside player", it.left >= band.left && it.right <= band.right && it.top >= band.top && it.bottom <= band.bottom)
                }
            }
        for ((first, next) in bounds.zipWithNext()) {
            assertTrue("overlapping or reversed slots: $bounds", if (rtl) first.left >= next.right else first.right <= next.left)
        }
        val play = compose.onNodeWithTag("audio_mini_play_face", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val close = compose.onNodeWithTag("audio_mini_close_face", useUnmergedTree = true).getUnclippedBoundsInRoot()
        for (cap in listOf(play, close)) {
            assertEquals(shell.top.value, cap.top.value, 0.5f)
            assertEquals(shell.bottom.value, cap.bottom.value, 0.5f)
            assertEquals(36f, (cap.right - cap.left).value, 0.5f)
        }
        assertEquals(shell.left.value, (if (rtl) close else play).left.value, 0.5f)
        assertEquals(shell.right.value, (if (rtl) play else close).right.value, 0.5f)
    }

    @Test fun mini_player_keeps_all_targets_in_one_band_and_opens_origin_and_details() {
        val attachment = audio().copy(voice = true, waveform = AudioWaveform(listOf(0, 31, 0)))
        val origin = audioOrigin(isSelf = false)
        var opened: AudioPlaybackOrigin? = null
        var toggles = 0
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                AudioMiniPlayer(
                    state =
                        AudioPlaybackState(
                            activeId = attachment.playbackId,
                            attachment = attachment,
                            durationMs = 60_000,
                            positionMs = 30_000,
                            playing = true,
                            canSeek = true,
                            waveform = attachment.waveform,
                            origin = origin,
                        ),
                    onToggle = { toggles++ },
                    onCancelLoading = {},
                    onRetry = {},
                    onDismiss = {},
                    onSeek = {},
                    onOpenOrigin = { opened = it },
                )
            }
        }

        assertMiniRail(voice = true, rtl = false)
        compose.onNodeWithText("0:30 / 1:00").assertIsDisplayed()
        compose.onNodeWithContentDescription("alice · #voice").assertIsDisplayed()
        compose.onNodeWithContentDescription("Pause audio").performClick()
        compose.runOnIdle {
            assertEquals(1, toggles)
            assertNull(opened)
        }
        val source = compose.onNodeWithTag("audio_mini_context")
        source.performClick()
        compose.runOnIdle {
            assertEquals(origin, opened)
            opened = null
        }
        source.performTouchInput { longClick() }
        compose.onNode(isDialog()).assertIsDisplayed()
        compose.runOnIdle { assertNull(opened) }
    }

    @Test fun narrow_rtl_voice_keeps_full_time_accessible_and_compacts_numbers_without_clipping() {
        val item = voiceAudio().copy(encrypted = true)
        val origin = audioOrigin(isSelf = false).copy(sender = "very-long-sender-name")
        var large by mutableStateOf(false)
        val seeks = mutableListOf<Long>()
        var speed: Float? = null
        var toggles = 0
        var closes = 0
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                CompositionLocalProvider(
                    LocalLayoutDirection provides LayoutDirection.Rtl,
                    LocalDensity provides Density(LocalDensity.current.density, if (large) 2f else 1f),
                ) {
                    AudioMiniPlayer(
                        state =
                            AudioPlaybackState(
                                activeId = item.playbackId,
                                attachment = item,
                                durationMs = if (large) 3_720_000L else 60_000L,
                                positionMs = if (large) 3_615_000L else 15_000L,
                                speed = 1.5f,
                                origin = origin,
                                canSeek = true,
                            ),
                        onToggle = { toggles++ },
                        onCancelLoading = {},
                        onRetry = {},
                        onDismiss = { closes++ },
                        onSeek = { seeks += it },
                        onOpenOrigin = {},
                        onSpeed = { speed = it },
                        modifier = Modifier.width(320.dp),
                    )
                }
            }
        }
        for (enlarged in listOf(false, true)) {
            compose.runOnIdle { large = enlarged }
            assertMiniRail(voice = true, rtl = true)
            compose.onNodeWithContentDescription("very-long-sender-name · #voice").assertIsDisplayed()
            compose.onNodeWithContentDescription(if (enlarged) "1:00:15 / 1:02:00" else "0:15 / 1:00").assertIsDisplayed()
            for (value in listOf(if (enlarged) "1:00:15" else "0:15", "1.5x")) {
                val layouts = mutableListOf<TextLayoutResult>()
                compose.onNodeWithText(value, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
                val layout = layouts.single()
                assertFalse("$value clipped", layout.hasVisualOverflow)
                assertEquals(1, layout.lineCount)
                assertEquals(ResolvedTextDirection.Ltr, layout.getParagraphDirection(0))
            }
        }
        compose.onNodeWithContentDescription("Play audio").performTouchInput { click(Offset(center.x, 2f)) }
        compose.onNodeWithTag("audio_mini_scrubber").performTouchInput { click(Offset(width * 0.25f, center.y)) }
        compose.onNodeWithTag("audio_mini_speed").performTouchInput { click() }
        compose.onNodeWithTag("audio_mini_close").performTouchInput { click() }
        compose.runOnIdle {
            assertEquals(1, toggles)
            assertEquals(listOf(2_790_000L), seeks)
            assertEquals(2f, speed)
            assertEquals(1, closes)
        }
    }

    @Test fun narrow_rtl_remote_track_seeks_without_peaks_then_draws_received_peaks_and_hides_local_preview() {
        val item = audio()
        var state by mutableStateOf(
            AudioPlaybackState(
                activeId = item.playbackId,
                attachment = item,
                durationMs = 60_000,
                positionMs = 15_000,
                canSeek = true,
            ),
        )
        var seek = -1L
        var closes = 0
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                CompositionLocalProvider(
                    LocalLayoutDirection provides LayoutDirection.Rtl,
                    LocalDensity provides Density(LocalDensity.current.density, 2f),
                ) {
                    Box(Modifier.width(300.dp)) {
                        AudioMiniPlayer(
                            state = state,
                            onToggle = {},
                            onCancelLoading = {},
                            onRetry = {},
                            onDismiss = { closes++ },
                            onSeek = { seek = it },
                            onOpenOrigin = {},
                        )
                    }
                }
            }
        }
        compose.onNodeWithTag("audio_mini_speed").assertDoesNotExist()
        val close = compose.onNodeWithTag("audio_mini_close")
        assertMiniRail(voice = false, rtl = true)
        val track = compose.onNodeWithTag("audio_mini_scrubber")
        val flat = track.captureToImage().asAndroidBitmap()
        val x = flat.width / 2
        val inset = flat.height / 4
        val rows = (inset until flat.height - inset).count { flat.getPixel(x, it) != flat.getPixel(x, inset) }
        assertTrue("fallback track was $rows px tall", rows in 1..with(compose.density) { 6.dp.roundToPx() })
        track.performTouchInput { click(Offset(width * 0.25f, center.y)) }
        compose.runOnIdle { assertEquals(45_000L, seek) }
        track.performSemanticsAction(SemanticsActions.SetProgress) { assertTrue(it(0.5f)) }
        compose.runOnIdle {
            assertEquals(30_000L, seek)
            state = state.copy(waveform = AudioWaveform(listOf(2, 31, 7)))
        }
        assertFalse(flat.sameAs(track.captureToImage().asAndroidBitmap()))
        close.performClick()
        compose.runOnIdle {
            assertEquals(1, closes)
            val preview = voiceAudio("file:/cache/preview.ogg")
            state = AudioPlaybackState(activeId = preview.playbackId, attachment = preview)
        }
        compose.onNodeWithTag("audio_mini_player").assertDoesNotExist()
    }

    @Test fun mini_player_dismiss_passes_taps_through_and_does_not_hide_new_playback() {
        val first = audio().copy(title = "First track")
        val second = first.copy(url = "https://files.example/second.ogg", title = "Second track")
        var state by mutableStateOf(AudioPlaybackState(activeId = first.playbackId, attachment = first, playing = true))
        var dismissals = 0
        var backgroundTaps = 0
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                Box(Modifier.padding(top = 16.dp)) {
                    Box(Modifier.fillMaxWidth().height(48.dp).clickable { backgroundTaps++ })
                    AudioMiniPlayer(
                        state = state,
                        onToggle = { state = state.copy(playing = !state.playing) },
                        onCancelLoading = {},
                        onRetry = {},
                        onDismiss = {
                            dismissals++
                            state = AudioPlaybackState()
                            Snapshot.sendApplyNotifications()
                        },
                        onSeek = {},
                        onOpenOrigin = {},
                    )
                }
            }
        }
        val shell = compose.onNodeWithTag("audio_mini_shell", useUnmergedTree = true)
        val close = compose.onNodeWithTag("audio_mini_close", useUnmergedTree = true)
        val restingTop = shell.getUnclippedBoundsInRoot().top
        compose.mainClock.autoAdvance = false

        close.performTouchInput { click() }
        compose.runOnIdle {
            assertEquals(1, dismissals)
            assertNull(state.activeId)
        }
        compose.mainClock.advanceTimeBy(80)
        assertTrue(shell.getUnclippedBoundsInRoot().top < restingTop)
        close.assert(SemanticsMatcher.keyNotDefined(SemanticsActions.OnClick)).performTouchInput { click() }
        compose.runOnIdle {
            assertEquals(1, dismissals)
            assertEquals(1, backgroundTaps)
            state = AudioPlaybackState(activeId = second.playbackId, attachment = second, playing = true)
            Snapshot.sendApplyNotifications()
        }
        compose.mainClock.advanceTimeBy(320)
        compose.onNodeWithText("First track").assertDoesNotExist()
        compose.onNodeWithText("Second track").assertIsDisplayed()
        compose.onNodeWithTag("audio_mini_toggle").performClick()
        compose.runOnIdle { assertFalse(state.playing) }

        close.performClick()
        compose.mainClock.advanceTimeBy(320)
        shell.assertDoesNotExist()
        compose.runOnIdle { assertEquals(2, dismissals) }
    }

    @Test fun voiceMiniPauseLightSettlesAtReportedPositionAndDoesNotReplayOnClockUpdates() {
        val item = voiceAudio().copy(durationMs = 60_000, waveform = AudioWaveform(listOf(4, 25, 8, 31, 12)))
        var state by mutableStateOf(AudioPlaybackState(activeId = item.playbackId, attachment = item, canSeek = true, positionMs = 30_000))
        compose.mainClock.autoAdvance = false
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    AudioMiniPlayer(
                        state = state,
                        onToggle = { state = state.copy(playing = !state.playing) },
                        onCancelLoading = {},
                        onRetry = {},
                        onDismiss = {},
                        onSeek = { error("Playback gesture sought") },
                        onOpenOrigin = {},
                    )
                }
            }
        }
        val track = compose.onNodeWithTag("audio_mini_scrubber")
        val toggle = compose.onNodeWithTag("audio_mini_toggle")
        val paused = track.captureToImage().asAndroidBitmap()
        toggle.performSemanticsAction(SemanticsActions.OnClick)
        compose.runOnIdle {
            assertTrue(state.playing)
            Snapshot.sendApplyNotifications()
        }
        compose.mainClock.advanceTimeBy(352)
        toggle.assertContentDescriptionEquals("Pause audio").performSemanticsAction(SemanticsActions.OnClick)
        compose.runOnIdle {
            assertFalse(state.playing)
            Snapshot.sendApplyNotifications()
        }
        compose.mainClock.advanceTimeBy(160)
        toggle.assertContentDescriptionEquals("Play audio")
        val midway = track.captureToImage().asAndroidBitmap()
        val reported = SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo(0.5f, 0f..1f))
        track.assert(reported)
        assertFalse(paused.sameAs(midway))
        compose.mainClock.advanceTimeBy(352)
        assertTrue(paused.sameAs(track.captureToImage().asAndroidBitmap()))
        compose.runOnIdle {
            state = state.copy(positionMs = 45_000)
            Snapshot.sendApplyNotifications()
        }
        compose.mainClock.advanceTimeBy(160)
        val advanced = track.captureToImage().asAndroidBitmap()
        assertFalse(paused.sameAs(advanced))
        compose.mainClock.advanceTimeBy(352)
        assertTrue(advanced.sameAs(track.captureToImage().asAndroidBitmap()))
    }

    @Test fun mini_drag_does_not_transfer_to_a_new_attachment_or_survive_loss_of_seekability() {
        val first = audio().copy(durationMs = 60_000)
        val second = first.copy(url = "https://files.example/other.ogg")
        var state by mutableStateOf(AudioPlaybackState(activeId = first.playbackId, attachment = first, canSeek = true))
        val seeks = mutableListOf<Long>()
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                AudioMiniPlayer(
                    state = state,
                    onToggle = {},
                    onCancelLoading = {},
                    onRetry = {},
                    onDismiss = {},
                    onSeek = { seeks += it },
                    onOpenOrigin = {},
                )
            }
        }
        val track = compose.onNodeWithTag("audio_mini_scrubber")
        track.performTouchInput { down(Offset(width * 0.25f, center.y)) }
        compose.onNodeWithText("0:15 / 1:00").assertIsDisplayed()
        track.performTouchInput { cancel() }
        compose.onNodeWithText("0:00 / 1:00").assertIsDisplayed()
        compose.runOnIdle { assertTrue(seeks.isEmpty()) }

        track.performTouchInput { down(center) }
        compose.runOnIdle { state = state.copy(activeId = second.playbackId, attachment = second) }
        track.performTouchInput { up() }
        compose.runOnIdle { assertTrue(seeks.isEmpty()) }

        track.performTouchInput { down(center) }
        compose.runOnIdle { state = state.copy(canSeek = false, loading = true) }
        track.assertIsNotEnabled()
        compose.runOnIdle { state = state.copy(canSeek = true, loading = false) }
        track.performTouchInput { up() }
        compose.runOnIdle { assertTrue(seeks.isEmpty()) }

        track.performTouchInput { down(Offset(width * 0.25f, center.y)) }
        track.performTouchInput { moveTo(Offset(width * 0.75f, center.y)) }
        compose.onNodeWithText("0:45 / 1:00").assertIsDisplayed()
        compose.runOnIdle { assertTrue(seeks.isEmpty()) }
        track.performTouchInput { up() }
        compose.runOnIdle { assertEquals(listOf(45_000L), seeks) }
    }

    @Test fun mini_player_error_disables_seek_until_recovery() {
        val attachment = audio()
        var state by mutableStateOf(
            AudioPlaybackState(activeId = attachment.playbackId, attachment = attachment, durationMs = 60_000, error = "Failed"),
        )
        val seeks = mutableListOf<Long>()
        var retries = 0
        var cancellations = 0
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                AudioMiniPlayer(
                    state = state,
                    onToggle = { error("Unprepared media must not toggle") },
                    onCancelLoading = { cancellations++ },
                    onRetry = { retries++ },
                    onDismiss = {},
                    onSeek = { seeks += it },
                    onOpenOrigin = {},
                )
            }
        }
        val scrubber = compose.onNodeWithTag("audio_mini_scrubber", useUnmergedTree = true)
        compose.onNodeWithTag("audio_mini_player").assertHeightIsEqualTo(48.dp)
        compose
            .onNodeWithContentDescription("Retry audio")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Couldn’t play"))
            .assertTouchHeightIsEqualTo(48.dp)
            .assertTouchWidthIsEqualTo(48.dp)
            .performClick()
        compose.runOnIdle {
            assertEquals(1, retries)
            state = state.copy(error = null, loading = true, loadingFraction = 0.2f)
        }
        compose
            .onNodeWithContentDescription("Cancel audio loading")
            .assertTouchHeightIsEqualTo(48.dp)
            .assertTouchWidthIsEqualTo(48.dp)
            .performClick()
        compose.runOnIdle {
            assertEquals(1, cancellations)
            state = state.copy(loading = false, loadingFraction = null, error = "Failed")
        }
        scrubber
            .assertIsNotEnabled()
            .assert(SemanticsMatcher.keyNotDefined(SemanticsActions.SetProgress))
            .performTouchInput { click(center) }
        compose.runOnIdle {
            assertTrue(seeks.isEmpty())
            state = state.copy(error = null, canSeek = true)
        }
        scrubber.assertIsEnabled().performSemanticsAction(SemanticsActions.SetProgress) { assertTrue(it(0.5f)) }
        compose.runOnIdle { assertEquals(listOf(30_000L), seeks) }
    }

    @Test fun voice_speed_is_only_available_in_the_mini_player() {
        val attachment = audio().copy(voice = true, waveform = AudioWaveform(listOf(0, 31, 0)))
        var requestedSpeed: Float? = null
        val state =
            AudioPlaybackState(
                activeId = attachment.playbackId,
                attachment = attachment,
                durationMs = 60_000,
                canSeek = true,
                waveform = attachment.waveform,
            )
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                AudioAttachmentPlayers(
                    attachments = listOf(attachment),
                    playbackState = state,
                    networkId = null,
                    isSelf = false,
                    onToggle = { _, _ -> },
                    onSeek = { _, _ -> },
                )
                AudioMiniPlayer(
                    state = state,
                    onToggle = {},
                    onCancelLoading = {},
                    onRetry = {},
                    onDismiss = {},
                    onSeek = {},
                    onOpenOrigin = {},
                    onSpeed = { requestedSpeed = it },
                )
            }
        }

        compose.onAllNodesWithTag("audio_speed").assertCountEquals(0)
        compose.onNodeWithTag("audio_mini_speed").assertIsDisplayed().performClick()
        compose.runOnIdle { assertTrue(requestedSpeed == 1.5f) }
    }

    @Test
    fun voice_details_show_only_matching_waveform_and_hide_private_link_data() {
        val base = "https://files.example/voice.opus"
        val secret = "private-key-material"
        val attachment = voiceAudio("$base#motd-key=$secret").copy(encrypted = true)
        val other = audio()
        var playback by mutableStateOf(
            AudioPlaybackState(
                activeId = other.playbackId,
                attachment = other,
                playing = true,
                waveform = AudioWaveform(listOf(0, 31, 0)),
            ),
        )
        showDetails(attachment, transcriptionEnabled = false, playbackState = { playback })

        val inSheet = hasAnyAncestor(isDialog())
        for (label in listOf("Voice Message", "Copy", "Open", "Save")) {
            compose.onNode(inSheet and hasText(label)).assertIsDisplayed()
        }
        val link = compose.onNode(inSheet and hasText(base, substring = true), useUnmergedTree = true)
        val key = compose.onNode(inSheet and hasText(secret, substring = true), useUnmergedTree = true)
        val waveform = compose.onNodeWithTag("voice_message_details_waveform", useUnmergedTree = true)
        link.assertDoesNotExist()
        key.assertDoesNotExist()
        waveform.assertDoesNotExist()

        compose.runOnIdle { playback = playback.copy(activeId = attachment.playbackId, attachment = attachment) }
        waveform.assertIsDisplayed().assert(SemanticsMatcher.keyNotDefined(SemanticsActions.SetProgress))
        compose.onNode(inSheet and hasTestTag("audio_player_toggle"), useUnmergedTree = true).assertDoesNotExist()
        compose.onNode(inSheet and SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress), useUnmergedTree = true).assertDoesNotExist()

        compose.onNodeWithTag("voice_message_file_details").performClick()
        compose.onNode(inSheet and hasText(base), useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        key.assertDoesNotExist()
    }

    @Test
    fun inline_transcription_requires_http_consent_and_can_cancel_without_playing() {
        val attachment = voiceAudio("http://files.example/received.opus#motd-key=secret").copy(encrypted = true)
        val origin = audioOrigin(isSelf = false)
        val requests = mutableListOf<Pair<AudioPlaybackRequest, Boolean>>()
        var cancelled: String? = null
        var plays = 0
        var transcript by mutableStateOf<VoiceTranscriptState?>(null)
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                AudioAttachmentPlayers(
                    attachments = listOf(attachment),
                    playbackState = AudioPlaybackState(),
                    networkId = 7,
                    origin = origin,
                    isSelf = false,
                    onToggle = { _, _ -> plays++ },
                    onSeek = { _, _ -> },
                    formattedTime = "8:37 PM",
                    transcriptionEnabled = true,
                    transcriptionReady = true,
                    transcripts = transcript?.let { mapOf(attachment.playbackId to it) }.orEmpty(),
                    onTranscribe = { request, force ->
                        requests += request to force
                        transcript = VoiceTranscriptState.Preparing(10)
                    },
                    onCancelTranscription = {
                        cancelled = it
                        transcript = null
                    },
                )
            }
        }

        compose.runOnIdle { assertTrue(requests.isEmpty()) }
        compose.onNodeWithTag("audio_transcription_inline_section").assertDoesNotExist()
        val action = compose.onNodeWithTag("audio_transcription_action", useUnmergedTree = true)
        compose.onNodeWithContentDescription("Transcribe").assertIsDisplayed()
        action
            .assertTouchHeightIsEqualTo(48.dp)
            .assertTouchWidthIsEqualTo(48.dp)
            .performTouchInput { click() }
        compose.onNodeWithTag("audio_transcription_http_confirm").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle { assertTrue(requests.isEmpty()) }
        action.performClick()
        compose.onNode(hasAnyAncestor(hasTestTag("audio_transcription_http_confirm")) and hasText("Transcribe")).performClick()
        compose.onNodeWithTag("audio_transcription_inline_progress").assertIsDisplayed()
        action.assertDoesNotExist()
        compose.onNodeWithContentDescription("Cancel transcription").performClick()
        action.assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(listOf(AudioPlaybackRequest(attachment, 7, origin) to false), requests)
            assertEquals(attachment.playbackId, cancelled)
            assertEquals(0, plays)
        }
    }

    @Test
    fun inline_preview_copies_the_whole_transcript_and_expands_independently_of_playback_and_details() {
        val attachment = voiceAudio()
        val text = "One\nTwo\nThree\nFour\nFive\nSix"
        var plays = 0
        var messageActions = 0
        var translationClicks = 0
        var transcript by mutableStateOf<VoiceTranscriptState?>(null)
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                AudioAttachmentPlayers(
                    attachments = listOf(attachment),
                    playbackState = AudioPlaybackState(),
                    networkId = 7,
                    isSelf = false,
                    onToggle = { _, _ -> plays++ },
                    onSeek = { _, _ -> },
                    onMessageActions = { messageActions++ },
                    formattedTime = "8:37 PM",
                    transcriptionEnabled = true,
                    transcriptionReady = true,
                    transcripts = transcript?.let { mapOf(attachment.playbackId to it) }.orEmpty(),
                    onTranscribe = { _, _ -> transcript = VoiceTranscriptState.Ready(text, cached = false) },
                    trailingContent = { Text("External translation", modifier = Modifier.clickable { translationClicks++ }) },
                )
            }
        }

        compose.onNodeWithTag("audio_transcription_action", useUnmergedTree = true).performTouchInput { click() }
        val preview = compose.onNodeWithTag("audio_transcription_inline_text", useUnmergedTree = true)
        val collapsedHeight = preview.fetchSemanticsNode().boundsInRoot.height
        compose.onNodeWithContentDescription("Copy transcript").assertIsDisplayed().performClick()
        compose.runOnIdle {
            val clipboard = RuntimeEnvironment.getApplication().getSystemService(ClipboardManager::class.java)
            assertEquals(
                text,
                clipboard.primaryClip
                    ?.getItemAt(0)
                    ?.text
                    ?.toString(),
            )
            assertEquals(0, plays)
            assertEquals(0, messageActions)
        }
        compose.onNodeWithText("Show more").performClick()
        assertTrue(preview.fetchSemanticsNode().boundsInRoot.height > collapsedHeight)
        compose.onNodeWithText("Show less").performClick()
        assertEquals(collapsedHeight, preview.fetchSemanticsNode().boundsInRoot.height, 0.1f)
        compose.onNodeWithText("External translation").assertIsDisplayed().performTouchInput { click() }
        compose.onNodeWithTag("audio_transcription_again").assertDoesNotExist()
        compose.onNodeWithTag("audio_player_toggle").performClick()
        compose.onNodeWithTag("audio_player_time", useUnmergedTree = true).performTouchInput { longClick() }
        compose.onNodeWithTag("audio_transcription_again").performScrollTo().assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(1, plays)
            assertEquals(1, translationClicks)
            assertEquals(0, messageActions)
        }
        compose.onNodeWithTag("audio_details_message_actions").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Message actions").performClick()
        compose.onNodeWithTag("audio_transcription_again").assertDoesNotExist()
        compose.runOnIdle { assertEquals(1, messageActions) }
    }

    @Test
    fun known_excess_duration_warns_before_consent_and_unknown_duration_remains_eligible() {
        val attachment = voiceAudio("http://files.example/long.opus")
        var playback by mutableStateOf(AudioPlaybackState(activeId = "other", durationMs = 901_000L))
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                AudioAttachmentPlayers(
                    attachments = listOf(attachment),
                    playbackState = playback,
                    networkId = 7,
                    isSelf = false,
                    onToggle = { _, _ -> },
                    onSeek = { _, _ -> },
                    formattedTime = "8:37 PM",
                    transcriptionEnabled = true,
                    transcriptionReady = true,
                    onTranscribe = { _, _ -> },
                )
            }
        }
        val action = compose.onNodeWithTag("audio_transcription_action", useUnmergedTree = true)
        action.assertIsDisplayed()
        compose.runOnIdle { playback = playback.copy(activeId = attachment.playbackId) }
        action.assertDoesNotExist()
        compose.onNodeWithTag("audio_transcription_inline_section").assertDoesNotExist()
        openPlayerDetails()
        compose.onNodeWithTag("audio_transcription_limit").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("audio_transcription_start").assertDoesNotExist()
    }

    @Test
    fun footer_action_requires_feature_model_eligibility_and_a_start_callback() {
        var enabled by mutableStateOf(false)
        var ready by mutableStateOf(true)
        var start by mutableStateOf<((AudioPlaybackRequest, Boolean) -> Unit)?>({ _, _ -> })
        var attachment by mutableStateOf(voiceAudio())
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                AudioAttachmentPlayers(
                    attachments = listOf(attachment),
                    playbackState = AudioPlaybackState(),
                    networkId = 7,
                    isSelf = false,
                    onToggle = { _, _ -> },
                    onSeek = { _, _ -> },
                    formattedTime = "8:37 PM",
                    transcriptionEnabled = enabled,
                    transcriptionReady = ready,
                    onTranscribe = start,
                )
            }
        }

        val action = compose.onNodeWithTag("audio_transcription_action", useUnmergedTree = true)
        action.assertDoesNotExist()
        compose.runOnIdle {
            enabled = true
            ready = false
        }
        action.assertDoesNotExist()
        compose.runOnIdle { ready = true }
        action.assertIsDisplayed()
        compose.runOnIdle { start = null }
        action.assertDoesNotExist()
        compose.runOnIdle {
            start = { _, _ -> }
            attachment = AudioAttachment(url = "https://files.example/song.mp3")
        }
        action.assertDoesNotExist()
        compose.runOnIdle { attachment = voiceAudio().copy(sizeBytes = 101L * 1024 * 1024) }
        action.assertDoesNotExist()
        openPlayerDetails()
        compose.onNodeWithTag("audio_transcription_limit").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun transcription_is_hidden_when_lab_is_off() {
        val attachment = voiceAudio()
        showDetails(attachment, transcriptionEnabled = false, transcriptionReady = true)

        compose.onNodeWithTag("audio_transcription_section").assertDoesNotExist()
        compose.onNodeWithTag("audio_transcription_inline_section").assertDoesNotExist()
    }

    @Test
    fun linked_ogg_audio_can_request_transcription() {
        val attachment = audio()
        val origin = audioOrigin(isSelf = false)
        var request: AudioPlaybackRequest? = null
        var force = true
        showDetails(
            attachment = attachment,
            origin = origin,
            onTranscribe = { value, rerun ->
                request = value
                force = rerun
            },
        )

        compose.onNodeWithTag("audio_transcription_start").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(AudioPlaybackRequest(attachment, 7, origin), request)
            assertFalse(force)
        }
    }

    @Test
    fun transcription_is_hidden_for_non_voice_non_ogg_audio() {
        showDetails(
            AudioAttachment(url = "https://files.example/song.mp3"),
            transcriptionEnabled = true,
            transcriptionReady = true,
        )

        compose.onNodeWithTag("audio_transcription_section").assertDoesNotExist()
        compose.onNodeWithTag("audio_transcription_inline_section").assertDoesNotExist()
    }

    @Test
    fun enabled_transcription_without_assignment_shows_setup_guidance() {
        showDetails(voiceAudio(), transcriptionEnabled = true, transcriptionReady = false)

        compose.onNodeWithTag("audio_transcription_setup").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun preparing_waiting_and_transcribing_show_cancel() {
        var transcript by mutableStateOf<VoiceTranscriptState>(VoiceTranscriptState.Preparing(25))
        var cancelled = 0
        showDetails(
            attachment = voiceAudio(),
            transcript = { transcript },
            onCancel = { cancelled++ },
        )

        compose.onNodeWithTag("audio_transcription_cancel").performScrollTo().performClick()
        compose.runOnIdle { transcript = VoiceTranscriptState.Waiting }
        compose.onNodeWithTag("audio_transcription_cancel").performScrollTo().performClick()
        compose.runOnIdle { transcript = VoiceTranscriptState.Transcribing(60) }
        compose.onNodeWithTag("audio_transcription_cancel").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(3, cancelled) }
    }

    @Test
    fun ready_transcript_is_selectable_and_self_rerun_keeps_request_identity() {
        val attachment = voiceAudio("https://files.example/self.opus#motd-key=stored")
        val origin = audioOrigin(isSelf = true)
        var transcript by mutableStateOf<VoiceTranscriptState>(
            VoiceTranscriptState.Ready("hello from the model", cached = true),
        )
        var request: AudioPlaybackRequest? = null
        var force = false
        showDetails(
            attachment = attachment,
            origin = origin,
            transcript = { transcript },
            onTranscribe = { value, rerun ->
                request = value
                force = rerun
            },
        )

        compose.onNodeWithTag("audio_transcription_text").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Loaded from the local transcript cache.").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("audio_transcription_again").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(AudioPlaybackRequest(attachment, 7, origin), request)
            assertTrue(force)
            transcript = VoiceTranscriptState.Ready("", cached = false)
        }
        compose.onNode(hasAnyAncestor(isDialog()) and hasText("No speech detected.")).performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Copy transcript").assertDoesNotExist()
    }

    @Test
    fun failed_transcription_has_concrete_retry() {
        val attachment = voiceAudio()
        var request: AudioPlaybackRequest? = null
        var force = true
        showDetails(
            attachment = attachment,
            transcript = {
                VoiceTranscriptState.Failed(VoiceTranscriptFailureKind.AUTHENTICATION_FAILED)
            },
            onTranscribe = { value, rerun ->
                request = value
                force = rerun
            },
        )

        compose
            .onNode(hasAnyAncestor(isDialog()) and hasText("The encrypted audio could not be authenticated."))
            .performScrollTo()
            .assertIsDisplayed()
        compose.onNodeWithTag("audio_transcription_retry").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(attachment, request?.attachment)
            assertFalse(force)
        }
    }

    @Test
    fun cleartext_confirmation_precedes_received_encrypted_request() {
        val attachment =
            voiceAudio("http://files.example/received.opus#motd-key=secret")
                .copy(encrypted = true)
        val origin = audioOrigin(isSelf = false)
        var request: AudioPlaybackRequest? = null
        showDetails(
            attachment = attachment,
            origin = origin,
            onTranscribe = { value, _ -> request = value },
        )

        compose.onNodeWithTag("audio_transcription_start").performClick()
        compose.onNodeWithTag("audio_transcription_http_confirm").assertIsDisplayed()
        compose.runOnIdle { assertNull(request) }
        compose.onNode(hasAnyAncestor(hasTestTag("audio_transcription_http_confirm")) and hasText("Transcribe")).performClick()
        compose.runOnIdle {
            assertEquals(AudioPlaybackRequest(attachment, 7, origin), request)
        }
    }

    private fun showDetails(
        attachment: AudioAttachment,
        origin: AudioPlaybackOrigin = audioOrigin(isSelf = false),
        transcriptionEnabled: Boolean = true,
        transcriptionReady: Boolean = true,
        playbackState: () -> AudioPlaybackState = { AudioPlaybackState() },
        transcript: () -> VoiceTranscriptState? = { null },
        onTranscribe: (AudioPlaybackRequest, Boolean) -> Unit = { _, _ -> },
        onCancel: () -> Unit = {},
    ) {
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                AudioAttachmentPlayers(
                    attachments = listOf(attachment),
                    playbackState = playbackState(),
                    networkId = 7,
                    isSelf = origin.isSelf,
                    onToggle = { _, _ -> },
                    onSeek = { _, _ -> },
                    origin = origin,
                    transcripts =
                        transcript()?.let { mapOf(attachment.playbackId to it) }.orEmpty(),
                    transcriptionEnabled = transcriptionEnabled,
                    transcriptionReady = transcriptionReady,
                    onTranscribe = onTranscribe,
                    onCancelTranscription = { onCancel() },
                )
            }
        }
        openPlayerDetails()
    }

    private fun openPlayerDetails() {
        compose.onNodeWithTag("audio_player", useUnmergedTree = true).performSemanticsAction(SemanticsActions.OnLongClick) { it() }
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    private class ProjectionPlayer : SimpleBasePlayer(Looper.getMainLooper()) {
        private var snapshot = State.Builder().build()

        override fun getState(): State = snapshot

        fun publish(state: State) {
            snapshot = state
            invalidateState()
        }
    }

    private fun voiceAudio(url: String = "https://files.example/voice.opus") =
        AudioAttachment(
            url = url,
            title = "voice.opus",
            mimeType = "audio/ogg",
            voice = true,
        )

    private fun audioOrigin(isSelf: Boolean) =
        AudioPlaybackOrigin(
            bufferId = 9,
            networkId = 7,
            conversation = "#voice",
            sender = if (isSelf) "me" else "alice",
            isSelf = isSelf,
            directMessage = false,
            eventId = if (isSelf) 2 else 1,
            msgid = if (isSelf) "self" else "received",
            serverTime = 10,
        )

    private fun audio() =
        AudioAttachment(
            url = "https://files.example/song.ogg",
            title = "song.ogg",
            mimeType = "audio/ogg",
        )
}
