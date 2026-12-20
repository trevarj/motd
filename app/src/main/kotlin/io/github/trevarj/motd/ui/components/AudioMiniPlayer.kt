package io.github.trevarj.motd.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import io.github.trevarj.motd.R
import io.github.trevarj.motd.audio.AudioAttachment
import io.github.trevarj.motd.audio.AudioPlaybackOrigin
import io.github.trevarj.motd.audio.AudioPlaybackState
import io.github.trevarj.motd.audio.contextLabel
import io.github.trevarj.motd.audio.formatAudioDuration
import io.github.trevarj.motd.data.prefs.EffectSurface
import io.github.trevarj.motd.ui.theme.MotdMotion
import io.github.trevarj.motd.ui.theme.MotdSizes
import io.github.trevarj.motd.ui.theme.SheetSystemBars
import java.text.NumberFormat
import io.github.trevarj.motd.ui.components.EffectModalBottomSheet as ModalBottomSheet
import io.github.trevarj.motd.ui.components.EmojiText as Text
import io.github.trevarj.motd.ui.theme.UiIcon as Icon

private val RailNumberSize = TextAutoSize.StepBased(minFontSize = 4.sp, maxFontSize = 12.sp)
private val RailExit =
    fadeOut(MotdMotion.microFadeOut) +
        slideOutVertically(tween(MotdMotion.MicroDurationMs)) { -it / 6 }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioMiniPlayer(
    state: AudioPlaybackState,
    onToggle: () -> Unit,
    onCancelLoading: () -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    onSeek: (Long) -> Unit,
    onOpenOrigin: (AudioPlaybackOrigin) -> Unit,
    modifier: Modifier = Modifier,
    onSpeed: (Float) -> Unit = {},
    includeNetwork: Boolean = false,
) {
    val attachment = state.attachment
    val visible =
        attachment != null &&
            state.activeId == attachment.playbackId &&
            !(attachment.voice && attachment.url.startsWith("file:", ignoreCase = true))
    // A local recording preview replaces the floating player rather than dismissing it.
    if (state.activeId != null && !visible) return

    var showDetails by remember(state.activeId) { mutableStateOf(false) }
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = EnterTransition.None,
        exit = RailExit,
    ) {
        // Retain the last rail only while Compose still draws it; playback stops at the tap.
        val lastVisible = remember { mutableStateOf(state) }
        val lastIncludesNetwork = remember { mutableStateOf(includeNetwork) }
        if (visible) {
            lastVisible.value = state
            lastIncludesNetwork.value = includeNetwork
        }
        AudioMiniRail(
            state = if (visible) state else lastVisible.value,
            interactive = visible,
            includeNetwork = if (visible) includeNetwork else lastIncludesNetwork.value,
            onToggle = onToggle,
            onCancelLoading = onCancelLoading,
            onRetry = onRetry,
            onDismiss = onDismiss,
            onSeek = onSeek,
            onOpenOrigin = onOpenOrigin,
            onSpeed = onSpeed,
            onDetails = { showDetails = true },
        )
    }

    if (visible && showDetails) {
        ModalBottomSheet(onDismissRequest = { showDetails = false }, containerColor = MaterialTheme.colorScheme.surfaceContainerLow, contentColor = MaterialTheme.colorScheme.onSurface) {
            SheetSystemBars()
            AudioDetailsSheet(
                attachment = attachment,
                origin = state.origin,
                playbackDurationMs = state.durationMs ?: attachment.durationMs,
            )
        }
    }
}

@Composable
private fun AudioMiniRail(
    state: AudioPlaybackState,
    interactive: Boolean,
    includeNetwork: Boolean,
    onToggle: () -> Unit,
    onCancelLoading: () -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    onSeek: (Long) -> Unit,
    onOpenOrigin: (AudioPlaybackOrigin) -> Unit,
    onSpeed: (Float) -> Unit,
    onDetails: () -> Unit,
) {
    val attachment = state.attachment ?: return
    val colors = MaterialTheme.colorScheme
    val panel = colors.surfaceContainerHigh
    val ink = colors.onSurface
    val accent = audioDockTint(colors.primary, panel)
    val ready = !state.loading && state.error == null
    val duration = state.durationMs?.takeIf { it > 0 } ?: attachment.durationMs
    val canSeek = ready && state.canSeek && duration != null && duration > 0
    val target = MotdSizes.touchTarget
    BoxWithConstraints(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(target)
                .testTag("audio_mini_player")
                .then(if (interactive) Modifier else Modifier.clearAndSetSemantics { hideFromAccessibility() })
                .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        // Only the backdrop is thin. The controls above it own the full, unclipped touch band.
        Box(
            Modifier
                .fillMaxWidth()
                .height(AudioMiniRailHeight)
                .testTag("audio_mini_shell")
                .shadow(3.dp, CircleShape, clip = false)
                .effectSurface(EffectSurface.MINI_PLAYER, panel, CircleShape)
                .border(1.dp, colors.outlineVariant.copy(alpha = 0.65f), CircleShape),
        )
        // Keep the seek bounds stable through a drag, including across minute/hour boundaries.
        val middle = maxWidth - target * (if (attachment.voice) 3 else 2)
        val hours = (duration ?: state.positionMs) >= 3_600_000L
        val compact = middle < 200.dp || LocalDensity.current.fontScale > 1.3f || hours
        val clockWidth =
            when {
                !compact -> 72.dp
                hours -> 60.dp
                else -> 40.dp
            }.coerceAtMost((middle - target * 2).coerceAtLeast(0.dp))
        val titleWidth = ((middle - clockWidth) / 2).coerceIn(target, 160.dp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            RailPlaybackButton(state, accent, interactive, onToggle, onCancelLoading, onRetry)
            RailTitle(
                attachment = attachment,
                origin = state.origin,
                networkName = state.networkName.takeIf { includeNetwork },
                interactive = interactive,
                onOpenOrigin = onOpenOrigin,
                onDetails = onDetails,
                modifier = Modifier.width(titleWidth).height(target),
            )
            key(attachment.playbackId) {
                val drag = remember(interactive, canSeek) { mutableFloatStateOf(Float.NaN) }
                AudioDockScrubber(
                    waveform = attachment.waveform?.takeIf { it.peaks.isNotEmpty() } ?: state.waveform,
                    positionMs = state.positionMs,
                    durationMs = duration,
                    speed = state.speed,
                    playing = interactive && ready && state.playing,
                    voiceActive = interactive && attachment.voice && ready,
                    canSeek = canSeek,
                    description = stringResource(R.string.audio_player_position),
                    accent = accent,
                    remaining = ink.copy(alpha = 0.48f),
                    onSeek = onSeek,
                    modifier = Modifier.weight(1f).testTag("audio_mini_scrubber"),
                    drag = drag,
                    interactive = interactive,
                )
                RailClock(state.positionMs, duration, drag, compact, accent, Modifier.width(clockWidth).padding(start = 4.dp))
            }
            if (attachment.voice) RailSpeed(state.speed, interactive, onSpeed)
            AudioDockButton(
                icon = Icons.Filled.Close,
                description = stringResource(R.string.audio_player_close),
                tint = ink,
                enabled = true,
                onClick = onDismiss,
                modifier = Modifier.testTag("audio_mini_close"),
                placement = AudioDockButtonPlacement.END_CAP,
                faceModifier = Modifier.testTag("audio_mini_close_face"),
                interactive = interactive,
            )
        }
    }
}

@Composable
private fun RailPlaybackButton(
    state: AudioPlaybackState,
    accent: Color,
    interactive: Boolean,
    onToggle: () -> Unit,
    onCancelLoading: () -> Unit,
    onRetry: () -> Unit,
) {
    val failed = !state.loading && state.error != null
    val colors = MaterialTheme.colorScheme
    val error = if (failed) stringResource(R.string.audio_player_error) else null
    AudioDockButton(
        icon =
            when {
                state.loading -> Icons.Filled.Close
                failed -> Icons.Filled.Refresh
                state.playing -> Icons.Filled.Pause
                else -> Icons.Filled.PlayArrow
            },
        description =
            stringResource(
                when {
                    state.loading -> R.string.audio_cancel_loading
                    failed -> R.string.audio_player_retry
                    state.playing -> R.string.audio_player_pause
                    else -> R.string.audio_player_play
                },
            ),
        tint = if (failed) audioDockTint(colors.error, colors.surfaceContainerHigh) else accent,
        enabled = true,
        onClick =
            when {
                state.loading -> onCancelLoading
                failed -> onRetry
                else -> onToggle
            },
        modifier =
            when {
                state.loading -> Modifier.testTag("audio_mini_cancel_loading")
                error != null -> Modifier.testTag("audio_mini_retry").semantics { stateDescription = error }
                else -> Modifier.testTag("audio_mini_toggle")
            },
        loading = state.loading,
        loadingFraction = state.loadingFraction,
        placement = AudioDockButtonPlacement.START_CAP,
        faceModifier = Modifier.testTag("audio_mini_play_face"),
        interactive = interactive,
    )
}

@Composable
private fun RailTitle(
    attachment: AudioAttachment,
    origin: AudioPlaybackOrigin?,
    networkName: String?,
    interactive: Boolean,
    onOpenOrigin: (AudioPlaybackOrigin) -> Unit,
    onDetails: () -> Unit,
    modifier: Modifier,
) {
    val title =
        when {
            !attachment.voice -> attachment.title
            origin == null -> stringResource(R.string.voice_message_title)
            origin.isSelf -> stringResource(R.string.notification_projection_you)
            else -> origin.sender
        }
    val source = origin?.contextLabel(LocalContext.current, networkName, includeNetwork = networkName != null)
    val context = if (source != null && !attachment.voice) stringResource(R.string.voice_message_source, title, source) else source
    val ink = MaterialTheme.colorScheme.onSurface
    val actions =
        if (interactive) {
            Modifier.combinedClickable(
                role = Role.Button,
                onClick = { origin?.let(onOpenOrigin) ?: onDetails() },
                onLongClickLabel = stringResource(if (attachment.voice) R.string.voice_message_details else R.string.audio_player_details),
                onLongClick = onDetails,
            )
        } else {
            Modifier
        }
    Row(
        modifier =
            modifier
                .testTag("audio_mini_context")
                .semantics { if (context != null) contentDescription = context }
                .then(actions)
                .padding(start = 2.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            modifier = Modifier.weight(1f, fill = false),
            style = MaterialTheme.typography.titleSmall.copy(textDirection = TextDirection.Content),
            color = ink,
            fontSize = with(LocalDensity.current) { minOf(13.sp.toDp(), 17.dp).toSp() },
            lineHeight = 1.3.em,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (origin != null) {
            Icon(Icons.AutoMirrored.Outlined.OpenInNew, null, Modifier.padding(start = 4.dp).size(12.dp), tint = ink)
        }
    }
}

@Composable
private fun RailClock(
    positionMs: Long,
    durationMs: Long?,
    drag: FloatState,
    compact: Boolean,
    accent: Color,
    modifier: Modifier,
) {
    val fraction = drag.floatValue
    val position = if (fraction.isNaN() || durationMs == null) positionMs else (fraction * durationMs).toLong()
    val elapsed = remember(position / 1000) { formatAudioDuration(position) }
    val total = remember(durationMs) { formatAudioDuration(durationMs) }
    val full = stringResource(R.string.audio_player_time, elapsed, total)
    val display = if (compact) elapsed else full
    Text(
        remember(display, elapsed, accent) {
            buildAnnotatedString {
                append(display)
                val start = display.indexOf(elapsed)
                if (start >= 0) addStyle(SpanStyle(color = accent), start, start + elapsed.length)
            }
        },
        modifier = modifier.heightIn(max = 24.dp).testTag("audio_mini_time").semantics { if (compact) contentDescription = full },
        style = MaterialTheme.typography.labelMedium.copy(textDirection = TextDirection.Ltr, fontFeatureSettings = "tnum"),
        autoSize = RailNumberSize,
        textAlign = TextAlign.Center,
        lineHeight = 1.2.em,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
        maxLines = 1,
    )
}

@Composable
private fun RailSpeed(
    speed: Float,
    interactive: Boolean,
    onSpeed: (Float) -> Unit,
) {
    val locale = LocalResources.current.configuration.locales[0]
    val value = remember(locale, speed) { NumberFormat.getNumberInstance(locale).format(speed) }
    val ink = MaterialTheme.colorScheme.onSurface
    val interactionSource = remember { MutableInteractionSource() }
    val action =
        if (interactive) {
            Modifier.clickable(interactionSource = interactionSource, indication = null, role = Role.Button) {
                onSpeed(nextVoiceSpeed(speed))
            }
        } else {
            Modifier
        }
    Box(
        modifier =
            Modifier
                .testTag("audio_mini_speed")
                .size(MotdSizes.touchTarget)
                .clip(CircleShape)
                .then(action),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(32.dp)
                .testTag("audio_mini_speed_face")
                .background(ink.copy(alpha = 0.08f), CircleShape)
                .circularActionIndication(interactionSource, ink)
                .padding(2.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                stringResource(R.string.audio_player_speed, value),
                modifier = Modifier.heightIn(max = 20.dp),
                style = MaterialTheme.typography.labelMedium.copy(textDirection = TextDirection.Ltr),
                autoSize = RailNumberSize,
                fontWeight = FontWeight.SemiBold,
                lineHeight = 1.2.em,
                color = ink,
                maxLines = 1,
            )
        }
    }
}
