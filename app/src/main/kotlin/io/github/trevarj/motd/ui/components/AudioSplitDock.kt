package io.github.trevarj.motd.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import io.github.trevarj.motd.R
import io.github.trevarj.motd.audio.AudioAttachment
import io.github.trevarj.motd.audio.AudioPlaybackState
import io.github.trevarj.motd.audio.formatAudioDuration
import io.github.trevarj.motd.ui.theme.LocalAdjustPaletteReadability
import io.github.trevarj.motd.ui.theme.MotdSizes
import io.github.trevarj.motd.ui.theme.ensureContrast
import io.github.trevarj.motd.ui.theme.readableForeground
import io.github.trevarj.motd.ui.components.EmojiText as Text
import io.github.trevarj.motd.ui.theme.UiIcon as Icon

private val DockShape = RoundedCornerShape(26.dp)

@Composable
internal fun audioDockTint(
    tint: Color,
    panel: Color,
): Color {
    val colors = MaterialTheme.colorScheme
    val adjust = LocalAdjustPaletteReadability.current
    return remember(colors, tint, panel, adjust) {
        if (adjust) ensureContrast(tint, listOf(panel)) else colors.readableForeground(tint, panel)
    }
}

@Composable
internal fun AudioSplitDock(
    attachment: AudioAttachment,
    playback: AudioPlaybackState,
    onDismiss: () -> Unit,
    onPlayback: () -> Unit,
    onSeek: (Long) -> Unit,
    enteringReview: Boolean,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    actions: (@Composable (Color) -> Unit)?,
) {
    val colors = MaterialTheme.colorScheme
    val panel = colors.secondaryContainer
    val ink = colors.onSecondaryContainer
    val accent = audioDockTint(colors.primary, panel)
    val error = audioDockTint(colors.error, panel)
    val active = playback.takeIf { it.activeId == attachment.playbackId }
    val loading = active?.loading == true
    val failure = active?.error
    val playing = active?.playing == true && !loading && failure == null
    val duration = active?.durationMs?.takeIf { it > 0 } ?: attachment.durationMs
    val position = active?.positionMs ?: 0L
    val landing =
        if (enteringReview && rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor != 0f) {
            rememberVoiceFlight(400, attachment.playbackId, delayMillis = 116)
        } else {
            null
        }
    val backdrop = Modifier.shadow(3.dp, DockShape, clip = false)
    val outline = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.65f))
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val discard: @Composable () -> Unit = {
            AudioDockButton(
                icon = Icons.Filled.Delete,
                description = stringResource(R.string.voice_review_discard),
                tint = error,
                enabled = enabled,
                onClick = onDismiss,
                modifier = Modifier.testTag("voice_delete"),
            )
        }
        if (actions != null) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(modifier = backdrop, shape = DockShape, color = panel, border = outline, content = discard)
                Surface(
                    modifier = Modifier.weight(1f).then(backdrop).testTag("voice_preview_actions"),
                    shape = DockShape,
                    color = panel,
                    contentColor = ink,
                    border = outline,
                ) {
                    Box(Modifier.padding(2.dp)) { actions(accent) }
                }
            }
        }
        Surface(
            modifier = backdrop.fillMaxWidth().testTag("voice_preview_transport"),
            shape = DockShape,
            color = panel,
            contentColor = ink,
            border = outline,
        ) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AudioDockButton(
                        icon =
                            when {
                                loading -> Icons.Filled.Close
                                failure != null -> Icons.Filled.Refresh
                                playing -> Icons.Filled.Pause
                                else -> Icons.Filled.PlayArrow
                            },
                        description =
                            stringResource(
                                when {
                                    loading -> R.string.audio_cancel_loading
                                    failure != null -> R.string.voice_review_retry
                                    playing -> R.string.voice_review_pause
                                    else -> R.string.voice_review_play
                                },
                            ),
                        tint = if (failure == null) accent else error,
                        enabled = enabled,
                        onClick = onPlayback,
                        loading = loading,
                        loadingFraction = active?.loadingFraction,
                        modifier = Modifier.testTag("voice_preview_play"),
                    )
                    BoxWithConstraints(Modifier.weight(1f).padding(start = 4.dp, end = 16.dp)) {
                        val timeWidth = maxWidth - MotdSizes.touchTarget - 8.dp
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            key(attachment.playbackId) {
                                val canSeek = enabled && active?.canSeek == true && !loading && failure == null && duration != null && duration > 0L
                                val drag = remember(canSeek) { mutableFloatStateOf(Float.NaN) }
                                AudioDockScrubber(
                                    waveform = attachment.waveform?.takeIf { it.peaks.isNotEmpty() } ?: active?.waveform,
                                    positionMs = position,
                                    durationMs = duration,
                                    speed = playback.speed,
                                    playing = enabled && playing,
                                    voiceActive = enabled && active != null && !loading && failure == null,
                                    landing = landing.takeIf { enabled && active == null },
                                    canSeek = canSeek,
                                    drag = drag,
                                    description = stringResource(R.string.voice_review_position),
                                    accent = accent,
                                    remaining = ink.copy(alpha = 0.48f),
                                    onSeek = onSeek,
                                    modifier = Modifier.weight(1f).testTag("voice_preview_scrubber"),
                                )
                                ReviewClock(position, duration, drag, accent, ink, Modifier.widthIn(max = timeWidth.coerceAtLeast(0.dp)))
                            }
                        }
                    }
                    if (actions == null) discard()
                }
                if (failure != null) {
                    Text(
                        failure,
                        modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 10.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = error,
                    )
                }
            }
        }
    }
}

@Composable
private fun ReviewClock(
    position: Long,
    duration: Long?,
    drag: FloatState,
    accent: Color,
    ink: Color,
    modifier: Modifier,
) {
    val previewSeconds =
        remember(drag, duration) {
            derivedStateOf {
                val target = drag.floatValue
                if (target.isNaN() || duration == null) null else (target * duration).toLong() / 1000
            }
        }
    val seconds = previewSeconds.value ?: position / 1000
    val elapsed = remember(seconds) { formatAudioDuration(seconds * 1000) }
    val total = remember(duration) { formatAudioDuration(duration) }
    val time = stringResource(R.string.voice_review_time, elapsed, total)
    val style = MaterialTheme.typography.labelMedium.copy(textDirection = TextDirection.Ltr, fontFeatureSettings = "tnum", fontWeight = FontWeight.SemiBold)
    Box(modifier) {
        Text(
            stringResource(R.string.voice_review_time, total, total),
            modifier = Modifier.alpha(0f).clearAndSetSemantics {},
            style = style,
        )
        Text(
            remember(time, elapsed, accent) {
                buildAnnotatedString {
                    append(time)
                    val start = time.indexOf(elapsed)
                    if (start >= 0) addStyle(SpanStyle(color = accent), start, start + elapsed.length)
                }
            },
            modifier = Modifier.matchParentSize().testTag("voice_preview_time"),
            style = style,
            color = ink.copy(alpha = 0.8f),
        )
    }
}

internal fun Modifier.circularActionIndication(
    interactionSource: InteractionSource,
    color: Color,
): Modifier =
    // The press coordinates belong to the hit target, not this face.
    clip(CircleShape).indication(interactionSource, ripple(bounded = false, color = color))

internal val AudioMiniRailHeight = 36.dp

internal enum class AudioDockButtonPlacement(
    val faceAlignment: Alignment,
) {
    REGULAR(Alignment.Center),
    START_CAP(Alignment.CenterStart),
    END_CAP(Alignment.CenterEnd),
}

@Composable
internal fun AudioDockButton(
    icon: ImageVector,
    description: String,
    tint: Color,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    loading: Boolean = false,
    loadingFraction: Float? = null,
    placement: AudioDockButtonPlacement = AudioDockButtonPlacement.REGULAR,
    faceModifier: Modifier = Modifier,
    interactive: Boolean = true,
) {
    val endCap = placement != AudioDockButtonPlacement.REGULAR
    val interactionSource = remember { MutableInteractionSource() }
    val action =
        if (interactive) {
            Modifier.clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
        } else {
            Modifier
        }
    Box(
        modifier =
            Modifier
                .padding(if (endCap) 0.dp else 2.dp)
                .then(modifier)
                .size(MotdSizes.touchTarget)
                .clip(CircleShape)
                .then(action),
        contentAlignment = placement.faceAlignment,
    ) {
        Box(
            faceModifier
                .size(if (endCap) AudioMiniRailHeight else 44.dp)
                .background(tint.copy(alpha = 0.12f), CircleShape)
                .circularActionIndication(interactionSource, tint),
            contentAlignment = Alignment.Center,
        ) {
            if (loading) {
                val ring = Modifier.size(if (endCap) 26.dp else 32.dp)
                if (loadingFraction == null) {
                    CircularProgressIndicator(modifier = ring, color = tint, strokeWidth = 2.dp)
                } else {
                    CircularProgressIndicator(progress = { loadingFraction }, modifier = ring, color = tint, strokeWidth = 2.dp)
                }
            }
            val iconSize =
                when {
                    loading -> 18.dp
                    endCap -> 20.dp
                    else -> 24.dp
                }
            Icon(icon, description, Modifier.size(iconSize), tint = if (enabled) tint else tint.copy(alpha = 0.38f))
        }
    }
}
