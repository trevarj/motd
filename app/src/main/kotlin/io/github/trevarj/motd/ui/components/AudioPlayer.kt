package io.github.trevarj.motd.ui.components

import android.app.DownloadManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.annotation.StringRes
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import io.github.trevarj.motd.R
import io.github.trevarj.motd.audio.AudioAttachment
import io.github.trevarj.motd.audio.AudioCacheStatus
import io.github.trevarj.motd.audio.AudioPlaybackOrigin
import io.github.trevarj.motd.audio.AudioPlaybackRequest
import io.github.trevarj.motd.audio.AudioPlaybackState
import io.github.trevarj.motd.audio.AudioWaveform
import io.github.trevarj.motd.audio.VoiceInputMode
import io.github.trevarj.motd.audio.formatAudioDuration
import io.github.trevarj.motd.ui.chat.VoiceTranscriptFailureKind
import io.github.trevarj.motd.ui.chat.VoiceTranscriptState
import io.github.trevarj.motd.ui.chat.formatBytes
import io.github.trevarj.motd.ui.chat.transcriptionLimitFailure
import io.github.trevarj.motd.ui.theme.LocalMediaCornerStyle
import io.github.trevarj.motd.ui.theme.LocalTimestampConfig
import io.github.trevarj.motd.ui.theme.MotdMotion
import io.github.trevarj.motd.ui.theme.MotdSizes
import io.github.trevarj.motd.ui.theme.SheetSystemBars
import io.github.trevarj.motd.ui.theme.cornerRadius
import io.github.trevarj.motd.ui.theme.readableForeground
import io.github.trevarj.motd.ui.theme.readableTextButtonColors
import io.github.trevarj.motd.ui.components.EffectModalBottomSheet as ModalBottomSheet
import io.github.trevarj.motd.ui.components.EmojiText as Text
import io.github.trevarj.motd.ui.theme.UiIcon as Icon

private const val MAX_COLLAPSED_AUDIO_PLAYERS = 3
private const val TRANSCRIPT_PREVIEW_LINES = 3

@Composable
fun AudioAttachmentPlayers(
    attachments: List<AudioAttachment>,
    playbackState: AudioPlaybackState,
    networkId: Long?,
    isSelf: Boolean,
    onToggle: (AudioAttachment, Long?) -> Unit,
    onSeek: (AudioAttachment, Long) -> Unit,
    modifier: Modifier = Modifier,
    origin: AudioPlaybackOrigin? = null,
    dimmed: Boolean = false,
    derivedWaveforms: Map<String, AudioWaveform> = emptyMap(),
    cacheStatuses: Map<String, AudioCacheStatus> = emptyMap(),
    formattedTime: String? = null,
    pending: Boolean = false,
    failed: Boolean = false,
    onInspectCache: (AudioAttachment) -> Unit = {},
    onLongPress: (() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    onClickLabel: String? = null,
    reactions: List<ReactionChip> = emptyList(),
    onReact: (String) -> Unit = {},
    onOpenReactions: (() -> Unit)? = null,
    transcripts: Map<String, VoiceTranscriptState> = emptyMap(),
    transcriptionEnabled: Boolean = false,
    transcriptionReady: Boolean = false,
    onTranscribe: ((AudioPlaybackRequest, Boolean) -> Unit)? = null,
    onCancelTranscription: (String) -> Unit = {},
    sourceWrapper: (@Composable (index: Int, content: @Composable () -> Unit) -> Unit)? = null,
    trailingContent: (@Composable (Color) -> Unit)? = null,
    detailsEnabled: Boolean = true,
    showTimestampTranscription: Boolean = formattedTime != null,
    revealPlaybackId: String? = null,
) {
    var expanded by remember(attachments) { mutableStateOf(false) }
    if (revealPlaybackId != null && !expanded && attachments.size > MAX_COLLAPSED_AUDIO_PLAYERS) {
        LaunchedEffect(attachments, revealPlaybackId) {
            if (attachments.indexOfFirst { it.playbackId == revealPlaybackId } >= MAX_COLLAPSED_AUDIO_PLAYERS) {
                expanded = true
            }
        }
    }
    val visible = if (expanded) attachments else attachments.take(MAX_COLLAPSED_AUDIO_PLAYERS)
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .animateContentSize(
                    animationSpec = MotdMotion.contentSize,
                    alignment = if (isSelf) Alignment.TopEnd else Alignment.TopStart,
                ),
        horizontalAlignment = if (isSelf) Alignment.End else Alignment.Start,
    ) {
        if (attachments.isNotEmpty()) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
                horizontalAlignment = if (isSelf) Alignment.End else Alignment.Start,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                visible.forEachIndexed { index, attachment ->
                    AudioAttachmentPlayer(
                        attachment = attachment,
                        playbackState = playbackState,
                        networkId = networkId,
                        origin = origin,
                        dimmed = dimmed,
                        derivedWaveform = derivedWaveforms[attachment.playbackId],
                        cacheStatus = cacheStatuses[attachment.playbackId] ?: AudioCacheStatus.UNKNOWN,
                        transcript = transcripts[attachment.playbackId],
                        transcriptionEnabled = transcriptionEnabled,
                        transcriptionReady = transcriptionReady,
                        onTranscribe = onTranscribe,
                        onCancelTranscription = onCancelTranscription,
                        showTimestampTranscription = showTimestampTranscription,
                        formattedTime = formattedTime,
                        pending = pending,
                        failed = failed,
                        onInspectCache = onInspectCache,
                        onToggle = onToggle,
                        onSeek = onSeek,
                        detailsEnabled = detailsEnabled,
                        onLongPress = onLongPress,
                        onClick = onClick,
                        onClickLabel = onClickLabel,
                        sourceWrapper = sourceWrapper?.let { wrapper -> { content -> wrapper(index, content) } },
                        trailingContent = trailingContent.takeIf { index == 0 },
                        modifier =
                            Modifier
                                .fillMaxWidth(0.82f)
                                .widthIn(max = 320.dp)
                                .testTag("audio_player"),
                    )
                }
                if (!expanded && attachments.size > MAX_COLLAPSED_AUDIO_PLAYERS) {
                    TextButton(
                        colors = readableTextButtonColors(),
                        onClick = { expanded = true },
                        modifier = Modifier.testTag("audio_player_expand"),
                    ) {
                        Icon(Icons.Filled.ExpandMore, null)
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.audio_player_more, attachments.size - MAX_COLLAPSED_AUDIO_PLAYERS))
                    }
                }
                ReactionRow(reactions = reactions, onReact = onReact, isSelf = isSelf, onOpenReactions = onOpenReactions)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AudioAttachmentPlayer(
    attachment: AudioAttachment,
    playbackState: AudioPlaybackState,
    networkId: Long?,
    origin: AudioPlaybackOrigin?,
    derivedWaveform: AudioWaveform?,
    cacheStatus: AudioCacheStatus,
    dimmed: Boolean,
    formattedTime: String?,
    pending: Boolean,
    failed: Boolean,
    onInspectCache: (AudioAttachment) -> Unit,
    onToggle: (AudioAttachment, Long?) -> Unit,
    onSeek: (AudioAttachment, Long) -> Unit,
    detailsEnabled: Boolean,
    onLongPress: (() -> Unit)?,
    onClick: (() -> Unit)?,
    onClickLabel: String?,
    modifier: Modifier = Modifier,
    transcript: VoiceTranscriptState?,
    transcriptionEnabled: Boolean,
    transcriptionReady: Boolean,
    onTranscribe: ((AudioPlaybackRequest, Boolean) -> Unit)?,
    onCancelTranscription: (String) -> Unit,
    showTimestampTranscription: Boolean,
    sourceWrapper: (@Composable (content: @Composable () -> Unit) -> Unit)?,
    trailingContent: (@Composable (Color) -> Unit)?,
) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val playerColor = messageContainerColor(scheme.surfaceContainer, scheme.background, dimmed)
    val playerInk = if (dimmed) messageContentColor(scheme.onSurfaceVariant, playerColor, true, scheme.surfaceContainer) else scheme.onSurfaceVariant
    val errorInk = if (dimmed) messageContentColor(scheme.error, playerColor, true, scheme.surfaceContainer) else scheme.error
    val accent = if (dimmed) messageContentColor(scheme.primary, playerColor, true, scheme.surfaceContainer) else audioDockTint(scheme.primary, playerColor)
    val active = playbackState.activeId == attachment.playbackId
    val playing = active && playbackState.playing
    val loading = active && playbackState.loading
    val error = playbackState.error.takeIf { active }
    val needsDownload = !active && cacheStatus != AudioCacheStatus.CACHED
    val duration = (if (active) playbackState.durationMs else attachment.durationMs) ?: attachment.durationMs
    val position = if (active) playbackState.positionMs else 0L
    val waveform = attachment.waveform?.takeIf { it.peaks.isNotEmpty() } ?: derivedWaveform ?: playbackState.waveform.takeIf { active }
    val toggleLabel =
        when {
            loading -> stringResource(R.string.audio_cancel_loading)
            error != null -> stringResource(R.string.audio_player_retry)
            playing -> stringResource(R.string.audio_player_pause)
            needsDownload -> stringResource(R.string.audio_download_and_play)
            else -> stringResource(R.string.audio_player_play)
        }
    var showDetails by remember(attachment.playbackId) { mutableStateOf(false) }
    var confirmHttp by remember(attachment.playbackId) { mutableStateOf(false) }
    val transcriptionAvailable = transcriptionEnabled && detailsEnabled && attachment.supportsTranscription
    val showTranscriptionAction =
        showTimestampTranscription && transcriptionAvailable && transcriptionReady && onTranscribe != null &&
            attachment.canStartAudioTranscription(transcript, duration)

    LaunchedEffect(attachment.playbackId) {
        onInspectCache(attachment)
    }

    AudioPlayerSurface(
        modifier = modifier,
        color = playerColor,
        sourceModifier =
            Modifier.combinedClickable(
                onClick = onClick ?: {},
                onClickLabel = onClickLabel,
                onLongClick = (onLongPress ?: { showDetails = true }).takeIf { detailsEnabled },
            ),
        sourceWrapper = sourceWrapper,
        transcription =
            if (transcriptionAvailable && transcript != null) {
                {
                    VoiceTranscriptionSection(
                        attachment = attachment,
                        playbackDurationMs = duration,
                        ready = transcriptionReady,
                        transcript = transcript,
                        onTranscribe = onTranscribe?.let { start -> { force -> start(AudioPlaybackRequest(attachment, networkId, origin), force) } },
                        onCancel = { onCancelTranscription(attachment.playbackId) },
                        inPlayer = true,
                    )
                }
            } else {
                null
            },
        trailingContent = trailingContent,
    ) {
        AudioMessageRail(
            toggle = {
                Box(Modifier.padding(start = 6.dp), contentAlignment = Alignment.Center) {
                    AudioDockButton(
                        icon =
                            when {
                                loading -> Icons.Filled.Close
                                error != null -> Icons.Filled.Refresh
                                playing -> Icons.Filled.Pause
                                else -> Icons.Filled.PlayArrow
                            },
                        description = toggleLabel,
                        tint = if (error == null) accent else errorInk,
                        enabled = true,
                        onClick = {
                            if (attachment.cleartextHttp && !active) confirmHttp = true else onToggle(attachment, networkId)
                        },
                        loading = loading,
                        loadingFraction = playbackState.loadingFraction.takeIf { loading },
                        modifier = Modifier.testTag("audio_player_toggle"),
                        faceModifier = Modifier.size(MotdSizes.touchTarget).testTag("audio_player_toggle_face"),
                    )
                    if (attachment.voice && playing && !loading && error == null && waveform != null) {
                        RadialPlaybackWave(
                            playbackId = attachment.playbackId,
                            waveform = waveform,
                            positionMs = position,
                            durationMs = duration,
                            modifier = Modifier.size(MotdSizes.touchTarget).testTag("audio_player_radial_wave"),
                        )
                    }
                }
            },
            track = {
                Column(verticalArrangement = Arrangement.spacedBy((-6).dp)) {
                    if (!attachment.voice) {
                        Text(
                            text = attachment.title,
                            modifier = Modifier.padding(top = 6.dp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelSmall,
                            color = playerInk,
                        )
                    }
                    key(attachment.playbackId) {
                        AudioDockScrubber(
                            waveform = waveform,
                            positionMs = position,
                            durationMs = duration,
                            speed = playbackState.speed,
                            playing = playing && !loading && error == null,
                            canSeek = active && !loading && error == null && playbackState.canSeek && duration != null && duration > 0L,
                            description = stringResource(R.string.audio_player_position),
                            accent = accent,
                            remaining = playerInk.copy(alpha = 0.48f),
                            onSeek = { onSeek(attachment, it) },
                            modifier = Modifier.fillMaxWidth().testTag("audio_player_scrubber"),
                        )
                    }
                }
            },
            clock = {
                if (error == null) {
                    val elapsed = remember(position / 1000) { formatAudioDuration(position) }
                    val total = remember(duration) { formatAudioDuration(duration) }
                    val time = stringResource(R.string.audio_player_time, elapsed, total)
                    Text(
                        remember(time, elapsed, accent) {
                            buildAnnotatedString {
                                append(time)
                                val start = time.indexOf(elapsed)
                                if (start >= 0) addStyle(SpanStyle(color = accent), start, start + elapsed.length)
                            }
                        },
                        modifier = Modifier.testTag("audio_player_time"),
                        style = MaterialTheme.typography.labelMedium.copy(textDirection = TextDirection.Ltr, fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.SemiBold,
                        color = playerInk,
                    )
                } else {
                    Text(
                        stringResource(R.string.audio_player_error_detail, error),
                        style = MaterialTheme.typography.labelSmall,
                        color = errorInk,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            },
            actions = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (attachment.encrypted) {
                        Icon(
                            Icons.Outlined.Lock,
                            contentDescription = stringResource(R.string.audio_player_encrypted),
                            modifier = Modifier.padding(end = 4.dp).size(13.dp),
                            tint = accent,
                        )
                    }
                    if (attachment.cleartextHttp) {
                        Icon(Icons.Outlined.Warning, null, modifier = Modifier.padding(end = 4.dp).size(14.dp), tint = errorInk)
                    }
                    val metadataColor = if (failed) errorInk else playerInk
                    if (formattedTime != null) {
                        MessageStatusIcon(isSelf = origin?.isSelf == true, pending = pending, failed = failed, contentColor = metadataColor)
                        if (LocalTimestampConfig.current.show) {
                            Text(
                                formattedTime,
                                modifier = Modifier.weight(1f, fill = false).testTag("audio_message_send_time"),
                                style = MaterialTheme.typography.labelSmall,
                                color = messageTimestampColor(metadataColor, playerColor),
                            )
                        }
                    }
                    if (showTranscriptionAction && onTranscribe != null) {
                        AudioTimestampTranscriptionAction(
                            attachment,
                            metadataColor,
                            playerColor,
                            onTranscribe = { target, force -> onTranscribe(AudioPlaybackRequest(target, networkId, origin), force) },
                            modifier = Modifier.size(MotdSizes.touchTarget),
                        )
                    }
                    IconButton(
                        onClick = { showDetails = true },
                        enabled = detailsEnabled,
                        modifier = Modifier.size(MotdSizes.touchTarget).testTag("audio_player_details"),
                    ) {
                        Icon(
                            Icons.Filled.MoreVert,
                            contentDescription = stringResource(if (attachment.voice) R.string.voice_message_details else R.string.audio_player_details),
                            modifier = Modifier.size(20.dp),
                            tint = if (detailsEnabled) playerInk else playerInk.copy(alpha = 0.38f),
                        )
                    }
                }
            },
        )
    }

    if (confirmHttp) {
        AlertDialog(
            onDismissRequest = { confirmHttp = false },
            icon = { Icon(Icons.Outlined.Warning, null) },
            title = { Text(stringResource(R.string.audio_player_http_title)) },
            text = { Text(stringResource(R.string.audio_player_http_message)) },
            confirmButton = {
                TextButton(colors = readableTextButtonColors(), onClick = {
                    confirmHttp = false
                    onToggle(attachment, networkId)
                }) {
                    Text(stringResource(R.string.audio_player_http_play))
                }
            },
            dismissButton = {
                TextButton(colors = readableTextButtonColors(), onClick = { confirmHttp = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }

    if (detailsEnabled && showDetails) {
        ModalBottomSheet(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            contentColor = MaterialTheme.colorScheme.onSurface,
            onDismissRequest = { showDetails = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            SheetSystemBars()
            AudioDetailsSheet(
                attachment = attachment,
                origin = origin,
                onCopy = {
                    context
                        .getSystemService(ClipboardManager::class.java)
                        ?.setPrimaryClip(ClipData.newPlainText(attachment.displayTitle(context), attachment.displayUrl))
                },
                onOpen = {
                    context.startActivity(Intent(Intent.ACTION_VIEW, attachment.displayUrl.toUri()))
                },
                onSave = { enqueueDownload(context, attachment) },
                playbackDurationMs = duration,
                transcriptionEnabled = transcriptionEnabled,
                transcriptionReady = transcriptionReady,
                transcript = transcript,
                onTranscribe = onTranscribe?.let { start -> { force -> start(AudioPlaybackRequest(attachment, networkId, origin), force) } },
                onCancelTranscription = { onCancelTranscription(attachment.playbackId) },
                voicePreview =
                    if (attachment.voice) {
                        { ink ->
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (waveform != null && waveform.peaks.isNotEmpty()) {
                                    VoicePlaybackTrace(
                                        waveform = waveform,
                                        positionMs = position,
                                        durationMs = duration,
                                        speed = if (active) playbackState.speed else 1f,
                                        playing = playing && !loading && error == null,
                                        ink = ink,
                                        modifier = Modifier.weight(1f).testTag("voice_message_details_waveform"),
                                    )
                                }
                                if (duration != null) {
                                    val total = formatAudioDuration(duration)
                                    Text(
                                        if (active) stringResource(R.string.voice_review_time, formatAudioDuration(position), total) else total,
                                        style = MaterialTheme.typography.labelMedium.copy(textDirection = TextDirection.Ltr),
                                        color = ink,
                                    )
                                }
                            }
                        }
                    } else {
                        null
                    },
            )
        }
    }
}

@Composable
private fun AudioMessageRail(
    toggle: @Composable () -> Unit,
    track: @Composable () -> Unit,
    clock: @Composable () -> Unit,
    actions: @Composable () -> Unit,
) {
    Layout(
        modifier = Modifier.fillMaxWidth(),
        content = {
            toggle()
            track()
            clock()
            actions()
        },
    ) { children, constraints ->
        val width = constraints.maxWidth
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val cap = children[0].measure(loose)
        val gap = 8.dp.roundToPx()
        val target = MotdSizes.touchTarget.roundToPx()
        val bodyWidth = (width - cap.width - gap).coerceAtLeast(0)
        val time = children[2].measure(loose.copy(maxWidth = bodyWidth))
        val end = children[3].measure(loose.copy(maxWidth = (width - gap).coerceAtLeast(0)))
        val inline = bodyWidth - end.width >= maxOf(time.width, target)
        val beside = !inline && bodyWidth - time.width - gap >= target
        val trackWidth =
            when {
                inline -> bodyWidth - end.width
                beside -> bodyWidth - time.width - gap
                else -> bodyWidth
            }
        val seek = children[1].measure(loose.copy(minWidth = trackWidth, maxWidth = trackWidth))
        val timeY = seek.height - 6.dp.roundToPx()
        val middleHeight = if (beside) maxOf(seek.height, time.height) else timeY + time.height + 4.dp.roundToPx()
        val band = maxOf(cap.height, middleHeight, if (inline) end.height else 0)
        layout(width, if (inline) band else band + end.height) {
            val top = (band - middleHeight) / 2
            cap.placeRelative(0, (band - cap.height) / 2)
            seek.placeRelative(cap.width, if (beside) (band - seek.height) / 2 else top)
            if (beside) {
                time.placeRelative(width - gap - time.width, (band - time.height) / 2)
            } else {
                time.placeRelative(cap.width + (seek.width - time.width) / 2, top + timeY)
            }
            end.placeRelative(width - end.width, if (inline) (band - end.height) / 2 else band)
        }
    }
}

/** Keep transcript actions and translated text outside the player's tap and long-press area. */
@Composable
private fun AudioPlayerSurface(
    modifier: Modifier,
    color: Color,
    sourceModifier: Modifier,
    sourceWrapper: (@Composable (content: @Composable () -> Unit) -> Unit)?,
    transcription: (@Composable () -> Unit)?,
    trailingContent: (@Composable (Color) -> Unit)?,
    content: @Composable () -> Unit,
) {
    val shape = RoundedCornerShape(LocalMediaCornerStyle.current.cornerRadius(26.dp, roundedRadius = 32.dp))
    val outline = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))
    if (transcription == null && trailingContent == null) {
        if (sourceWrapper == null) {
            Surface(modifier = modifier.then(sourceModifier), shape = shape, color = color, border = outline, content = content)
        } else {
            // Constrain and align the player before the full-width source gesture wrapper.
            Box(modifier = modifier, propagateMinConstraints = true) {
                sourceWrapper {
                    Surface(modifier = Modifier.fillMaxWidth().then(sourceModifier), shape = shape, color = color, border = outline, content = content)
                }
            }
        }
    } else {
        Surface(modifier = modifier, shape = shape, color = color, border = outline) {
            Column {
                val source: @Composable () -> Unit = { Box(sourceModifier) { content() } }
                if (sourceWrapper != null) sourceWrapper(source) else source()
                if (transcription != null) {
                    Box(Modifier.padding(horizontal = 12.dp)) { transcription() }
                }
                if (trailingContent != null) {
                    Box(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) { trailingContent(color) }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AudioDetailsSheet(
    attachment: AudioAttachment,
    origin: AudioPlaybackOrigin? = null,
    onCopy: (() -> Unit)? = null,
    onOpen: (() -> Unit)? = null,
    onSave: (() -> Unit)? = null,
    playbackDurationMs: Long? = null,
    transcriptionEnabled: Boolean = false,
    transcriptionReady: Boolean = false,
    transcript: VoiceTranscriptState? = null,
    onTranscribe: ((Boolean) -> Unit)? = null,
    onCancelTranscription: (() -> Unit)? = null,
    voicePreview: (@Composable (Color) -> Unit)? = null,
) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val accent = scheme.readableForeground(scheme.primary, background = scheme.surfaceContainerLow)
    var fileDetails by remember(attachment.playbackId) { mutableStateOf(false) }
    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        if (voicePreview != null) {
            Text(
                stringResource(R.string.voice_message_title),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                color = accent,
            )
            origin?.let {
                Text(
                    stringResource(
                        R.string.voice_message_source,
                        if (it.isSelf) stringResource(R.string.voice_message_self) else it.sender,
                        it.conversation,
                    ),
                    modifier = Modifier.padding(top = 4.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant,
                )
            }
            if (attachment.encrypted) {
                Row(
                    modifier = Modifier.padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Outlined.Lock, null, modifier = Modifier.size(16.dp), tint = accent)
                    Text(stringResource(R.string.voice_message_encrypted), style = MaterialTheme.typography.labelMedium, color = accent)
                }
            }
            Spacer(Modifier.height(12.dp))
            voicePreview(accent)
            Spacer(Modifier.height(4.dp))
        } else {
            Text(
                stringResource(R.string.audio_details_title),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                color = scheme.readableForeground(scheme.primary),
            )
            Spacer(Modifier.height(8.dp))
            DetailRow(stringResource(R.string.audio_details_link), attachment.displayUrl)
            origin?.let {
                DetailRow(stringResource(R.string.audio_details_from), if (it.isSelf) stringResource(R.string.voice_message_self) else it.sender)
                DetailRow(stringResource(R.string.audio_details_conversation), it.conversation)
            }
            DetailRow(stringResource(R.string.audio_details_type), attachment.mimeType ?: stringResource(R.string.audio_details_unknown), compact = true)
            DetailRow(stringResource(R.string.audio_details_duration), formatAudioDuration(attachment.durationMs), compact = true)
            DetailRow(stringResource(R.string.audio_details_size), attachment.sizeBytes?.let { formatBytes(it) } ?: stringResource(R.string.audio_details_unknown), compact = true)
            DetailRow(stringResource(R.string.audio_details_expiry), attachment.expiry ?: stringResource(R.string.audio_details_unknown))
            DetailRow(stringResource(R.string.audio_details_encryption), stringResource(if (attachment.encrypted) R.string.audio_details_host_blind else R.string.audio_details_encryption_off))
        }
        val actions: @Composable () -> Unit = {
            TextButton(
                colors = readableTextButtonColors(),
                onClick =
                    onCopy ?: {
                        context
                            .getSystemService(ClipboardManager::class.java)
                            ?.setPrimaryClip(ClipData.newPlainText(attachment.displayTitle(context), attachment.displayUrl))
                        Unit
                    },
            ) {
                Icon(Icons.Outlined.ContentCopy, null)
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.chat_action_copy))
            }
            TextButton(
                colors = readableTextButtonColors(),
                onClick =
                    onOpen ?: {
                        context.startActivity(Intent(Intent.ACTION_VIEW, attachment.displayUrl.toUri()))
                    },
            ) {
                Icon(Icons.AutoMirrored.Outlined.OpenInNew, null)
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.audio_details_open))
            }
            TextButton(colors = readableTextButtonColors(), onClick = onSave ?: { enqueueDownload(context, attachment) }) {
                Icon(Icons.Outlined.Download, null)
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.action_save))
            }
        }
        if (voicePreview != null) {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { actions() }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { actions() }
        }
        if (attachment.supportsTranscription && transcriptionEnabled) {
            Spacer(Modifier.height(8.dp))
            VoiceTranscriptionSection(
                attachment = attachment,
                playbackDurationMs = playbackDurationMs,
                ready = transcriptionReady,
                transcript = transcript,
                onTranscribe = onTranscribe,
                onCancel = onCancelTranscription ?: {},
            )
        }
        if (voicePreview != null) {
            TextButton(
                colors = readableTextButtonColors(),
                onClick = { fileDetails = !fileDetails },
                modifier = Modifier.testTag("voice_message_file_details"),
            ) {
                Text(stringResource(if (fileDetails) R.string.voice_message_hide_file_details else R.string.voice_message_file_details))
            }
            if (fileDetails) {
                DetailRow(stringResource(R.string.audio_details_link), attachment.displayUrl.substringBefore('#'))
                DetailRow(stringResource(R.string.audio_details_type), attachment.mimeType ?: stringResource(R.string.audio_details_unknown), compact = true)
                DetailRow(stringResource(R.string.audio_details_size), attachment.sizeBytes?.let { formatBytes(it) } ?: stringResource(R.string.audio_details_unknown), compact = true)
                DetailRow(stringResource(R.string.audio_details_expiry), attachment.expiry ?: stringResource(R.string.audio_details_unknown))
                DetailRow(stringResource(R.string.audio_details_encryption), stringResource(if (attachment.encrypted) R.string.audio_details_host_blind else R.string.audio_details_encryption_off))
            }
        }
        Spacer(Modifier.height(18.dp))
    }
}

internal fun AudioAttachment.canStartAudioTranscription(
    transcript: VoiceTranscriptState?,
    playbackDurationMs: Long?,
): Boolean = transcript == null && supportsTranscription && transcriptionLimitFailure(playbackDurationMs) == null

@Composable
internal fun AudioTimestampTranscriptionAction(
    attachment: AudioAttachment,
    ink: Color,
    background: Color,
    onTranscribe: (AudioAttachment, Boolean) -> Unit,
    modifier: Modifier = Modifier.height(28.dp),
) {
    val request = rememberAudioTranscriptionConsent(attachment, onTranscribe)
    AudioTranscriptionIcon(ink, background, modifier) { request(attachment, false) }
}

@Composable
internal fun AudioTimestampTranscriptionChooser(
    attachments: List<IndexedValue<AudioAttachment>>,
    ink: Color,
    background: Color,
    onTranscribe: (AudioAttachment, Boolean) -> Unit,
) {
    var expanded by remember(attachments) { mutableStateOf(false) }
    val request = rememberAudioTranscriptionConsent(attachments, onTranscribe)
    Box {
        AudioTranscriptionIcon(ink, background) { expanded = true }
        EffectDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.semantics { testTagsAsResourceId = true }.testTag("audio_transcription_attachment_chooser"),
        ) {
            val context = LocalContext.current
            attachments.forEach { (index, attachment) ->
                DropdownMenuItem(
                    text = {
                        Text(
                            text = stringResource(R.string.upload_batch_item, index + 1, attachment.displayTitle(context)),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    onClick = {
                        expanded = false
                        request(attachment, false)
                    },
                )
            }
        }
    }
}

@Composable
private fun AudioTranscriptionIcon(
    ink: Color,
    background: Color,
    modifier: Modifier = Modifier.height(28.dp),
    onClick: () -> Unit,
) {
    IconButton(
        onClick = onClick,
        modifier = modifier.width(MotdSizes.touchTarget).testTag("audio_transcription_timestamp_action"),
    ) {
        ComposerMicGlyph(
            mode = VoiceInputMode.DICTATION,
            contentDescription = stringResource(R.string.voice_transcription_start),
            tint = ink,
            modifier = Modifier.size(26.dp),
            badgeBackground = background,
        )
    }
}

@Composable
private fun rememberAudioTranscriptionConsent(
    scope: Any,
    onTranscribe: (AudioAttachment, Boolean) -> Unit,
): (AudioAttachment, Boolean) -> Unit {
    var pending by remember(scope) { mutableStateOf<Pair<AudioAttachment, Boolean>?>(null) }
    pending?.let { (attachment, force) ->
        AlertDialog(
            onDismissRequest = { pending = null },
            modifier = Modifier.semantics { testTagsAsResourceId = true }.testTag("audio_transcription_http_confirm"),
            icon = { Icon(Icons.Outlined.Warning, null) },
            title = { Text(stringResource(R.string.voice_transcription_http_title)) },
            text = { Text(stringResource(R.string.voice_transcription_http_message)) },
            confirmButton = {
                TextButton(
                    colors = readableTextButtonColors(),
                    onClick = {
                        pending = null
                        onTranscribe(attachment, force)
                    },
                ) {
                    Text(stringResource(R.string.voice_transcription_http_confirm))
                }
            },
            dismissButton = {
                TextButton(colors = readableTextButtonColors(), onClick = { pending = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
    return { attachment, force ->
        if (attachment.cleartextHttp) {
            pending = attachment to force
        } else {
            onTranscribe(attachment, force)
        }
    }
}

@Composable
private fun VoiceTranscriptionSection(
    attachment: AudioAttachment,
    playbackDurationMs: Long?,
    ready: Boolean,
    transcript: VoiceTranscriptState?,
    onTranscribe: ((Boolean) -> Unit)?,
    onCancel: () -> Unit,
    inPlayer: Boolean = false,
) {
    val tag = if (inPlayer) "audio_transcription_inline" else "audio_transcription"
    val limit = attachment.transcriptionLimitFailure(playbackDurationMs)
    val requestTranscription: ((Boolean) -> Unit)? =
        if (ready && onTranscribe != null && (limit == null || transcript is VoiceTranscriptState.Ready) &&
            (!inPlayer || transcript is VoiceTranscriptState.Failed)
        ) {
            val request = rememberAudioTranscriptionConsent(attachment) { _, force -> onTranscribe(force) }
            val invokeRequest: (Boolean) -> Unit = { force -> request(attachment, force) }
            invokeRequest
        } else {
            null
        }
    Column(
        modifier = Modifier.fillMaxWidth().testTag("${tag}_section"),
        verticalArrangement = Arrangement.spacedBy(if (inPlayer) 0.dp else 8.dp),
    ) {
        if (!inPlayer) {
            Text(
                stringResource(R.string.voice_transcription_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }
        if (limit != null && (transcript == null || transcript is VoiceTranscriptState.Failed)) {
            Text(
                stringResource(limit.messageResource()),
                modifier = Modifier.padding(vertical = 8.dp).testTag("${tag}_limit"),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@Column
        }
        if (!ready && !inPlayer) {
            Text(
                stringResource(R.string.voice_transcription_setup),
                modifier = Modifier.testTag("audio_transcription_setup"),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@Column
        }
        when {
            transcript == null -> {
                if (requestTranscription != null) {
                    TextButton(
                        colors = readableTextButtonColors(),
                        onClick = { requestTranscription(false) },
                        modifier = Modifier.testTag("${tag}_start"),
                    ) {
                        Text(stringResource(R.string.voice_transcription_start))
                    }
                }
            }

            transcript is VoiceTranscriptState.Ready -> {
                VoiceTranscriptResult(
                    transcript = transcript,
                    inPlayer = inPlayer,
                    tag = tag,
                    onTranscribeAgain = requestTranscription?.let { request -> { request(true) } },
                )
            }

            transcript is VoiceTranscriptState.Failed -> {
                Text(
                    stringResource(transcript.kind.messageResource()),
                    modifier = Modifier.testTag("${tag}_error"),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
                if (requestTranscription != null) {
                    TextButton(
                        colors = readableTextButtonColors(),
                        onClick = { requestTranscription(false) },
                        modifier = Modifier.testTag("${tag}_retry"),
                    ) {
                        Text(stringResource(R.string.chat_retry))
                    }
                }
            }

            else -> {
                val progress =
                    when (transcript) {
                        is VoiceTranscriptState.Preparing -> transcript.progress
                        is VoiceTranscriptState.Transcribing -> transcript.progress
                        else -> null
                    }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            when (transcript) {
                                is VoiceTranscriptState.Preparing -> stringResource(R.string.voice_transcription_preparing, transcript.progress)
                                is VoiceTranscriptState.Transcribing -> stringResource(R.string.voice_transcription_running, transcript.progress)
                                else -> stringResource(R.string.voice_transcription_waiting)
                            },
                            modifier = Modifier.testTag("${tag}_progress"),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        if (progress == null) {
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                        } else {
                            LinearProgressIndicator(
                                progress = { progress.coerceIn(0, 100) / 100f },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                    IconButton(onClick = onCancel, modifier = Modifier.testTag("${tag}_cancel")) {
                        Icon(Icons.Filled.Close, stringResource(R.string.voice_transcription_cancel))
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VoiceTranscriptResult(
    transcript: VoiceTranscriptState.Ready,
    inPlayer: Boolean,
    tag: String,
    onTranscribeAgain: (() -> Unit)?,
) {
    val context = LocalContext.current
    val concealment = LocalFoolBodyConcealment.current
    val noSpeech = transcript.text.isBlank()
    val displayed = if (noSpeech) stringResource(R.string.voice_transcription_no_speech) else transcript.text
    var expanded by remember(transcript) { mutableStateOf(false) }
    var overflows by remember(transcript) { mutableStateOf(false) }
    if (!inPlayer) {
        Text(stringResource(R.string.voice_transcription_transcript), style = MaterialTheme.typography.labelLarge)
    }
    FoolBodySelection {
        FoolBodyText(
            text = remember(displayed) { AnnotatedString(displayed) },
            concealment = concealment,
            modifier = Modifier.fillMaxWidth().testTag("${tag}_text"),
            style = if (inPlayer) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge,
            maxLines = if (inPlayer && !expanded) TRANSCRIPT_PREVIEW_LINES else Int.MAX_VALUE,
            overflow = TextOverflow.Ellipsis,
            onTextPositioned =
                if (inPlayer && !expanded) {
                    { _, layout, _ -> overflows = layout.hasVisualOverflow }
                } else {
                    null
                },
        )
    }
    if (!inPlayer && (transcript.cached || transcript.cacheUnavailable)) {
        Text(
            stringResource(if (transcript.cached) R.string.voice_transcription_cached else R.string.voice_transcription_error_cache),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    FlowRow(
        modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        if (onTranscribeAgain != null) {
            TextButton(
                colors = readableTextButtonColors(),
                onClick = onTranscribeAgain,
                modifier = Modifier.testTag("audio_transcription_again"),
            ) {
                Text(stringResource(R.string.voice_transcription_again))
            }
        } else if (inPlayer && (expanded || overflows)) {
            TextButton(
                colors = readableTextButtonColors(),
                onClick = { expanded = !expanded },
                modifier = Modifier.testTag("${tag}_expand"),
            ) {
                Text(stringResource(if (expanded) R.string.voice_transcription_collapse else R.string.voice_transcription_expand))
            }
        }
        if (!noSpeech && !concealment.concealed) {
            IconButton(
                onClick = {
                    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(
                        ClipData.newPlainText(context.getString(R.string.voice_transcription_transcript), transcript.text),
                    )
                },
                modifier = Modifier.testTag("${tag}_copy"),
            ) {
                Icon(Icons.Outlined.ContentCopy, stringResource(R.string.voice_transcription_copy))
            }
        }
    }
}

@StringRes
private fun VoiceTranscriptFailureKind.messageResource(): Int =
    when (this) {
        VoiceTranscriptFailureKind.FEATURE_UNAVAILABLE -> {
            R.string.voice_transcription_error_unavailable
        }

        VoiceTranscriptFailureKind.UNSUPPORTED_SCHEME -> {
            R.string.voice_transcription_error_scheme
        }

        VoiceTranscriptFailureKind.FILE_UNAVAILABLE -> {
            R.string.voice_transcription_error_file
        }

        VoiceTranscriptFailureKind.EXPIRED -> {
            R.string.voice_transcription_error_expired
        }

        VoiceTranscriptFailureKind.MISSING_ENCRYPTION_KEY -> {
            R.string.voice_transcription_error_missing_key
        }

        VoiceTranscriptFailureKind.INVALID_ENCRYPTION_KEY -> {
            R.string.voice_transcription_error_invalid_key
        }

        VoiceTranscriptFailureKind.AUTHENTICATION_FAILED -> {
            R.string.voice_transcription_error_authentication
        }

        VoiceTranscriptFailureKind.ROUTE_UNAVAILABLE -> {
            R.string.voice_transcription_error_route
        }

        VoiceTranscriptFailureKind.TLS_FAILED -> {
            R.string.voice_transcription_error_tls
        }

        VoiceTranscriptFailureKind.HTTP_AUTHENTICATION_FAILED -> {
            R.string.voice_transcription_error_host_authentication
        }

        VoiceTranscriptFailureKind.HTTP_FAILED -> {
            R.string.voice_transcription_error_http
        }

        VoiceTranscriptFailureKind.READ_FAILED -> {
            R.string.voice_transcription_error_read
        }

        VoiceTranscriptFailureKind.INPUT_TOO_LARGE -> {
            R.string.voice_transcription_error_input_too_large
        }

        VoiceTranscriptFailureKind.NO_AUDIO -> {
            R.string.voice_transcription_error_no_audio
        }

        VoiceTranscriptFailureKind.UNSUPPORTED_CODEC -> {
            R.string.voice_transcription_error_codec
        }

        VoiceTranscriptFailureKind.AUDIO_TOO_LONG -> {
            R.string.voice_transcription_error_too_long
        }

        VoiceTranscriptFailureKind.DECODE_FAILED -> {
            R.string.voice_transcription_error_decode
        }

        VoiceTranscriptFailureKind.MODEL_OPEN,
        VoiceTranscriptFailureKind.NO_MODEL_LOADED,
        -> {
            R.string.voice_transcription_error_model_unavailable
        }

        VoiceTranscriptFailureKind.INVALID_MODEL_FORMAT -> {
            R.string.ai_error_invalid_format
        }

        VoiceTranscriptFailureKind.TRUNCATED_MODEL -> {
            R.string.ai_error_truncated_model
        }

        VoiceTranscriptFailureKind.CORRUPT_MODEL -> {
            R.string.ai_error_corrupt_model
        }

        VoiceTranscriptFailureKind.UNSUPPORTED_MODEL_ARCHITECTURE -> {
            R.string.ai_error_unsupported_architecture
        }

        VoiceTranscriptFailureKind.INVALID_REQUEST -> {
            R.string.voice_transcription_error_request
        }

        VoiceTranscriptFailureKind.OUT_OF_MEMORY -> {
            R.string.voice_transcription_error_out_of_memory
        }

        VoiceTranscriptFailureKind.INVALID_AUDIO -> {
            R.string.voice_transcription_error_invalid_audio
        }

        VoiceTranscriptFailureKind.INFERENCE_FAILED -> {
            R.string.voice_transcription_error_inference
        }

        VoiceTranscriptFailureKind.NATIVE_FAILURE -> {
            R.string.voice_transcription_error_runtime
        }
    }

@Composable
private fun DetailRow(
    label: String,
    value: String,
    compact: Boolean = false,
) {
    ListItem(
        colors =
            androidx.compose.material3.ListItemDefaults
                .colors(containerColor = Color.Transparent),
        headlineContent = { Text(label, fontWeight = FontWeight.Medium) },
        supportingContent = { if (compact) MetadataPill(value) else Text(value) },
    )
}

internal fun nextVoiceSpeed(speed: Float): Float =
    when {
        speed < 1.25f -> 1.5f
        speed < 1.75f -> 2f
        else -> 1f
    }

private fun AudioAttachment.displayTitle(context: Context): String = if (voice) context.getString(R.string.voice_message_title) else title

private fun enqueueDownload(
    context: Context,
    attachment: AudioAttachment,
) {
    val request =
        DownloadManager
            .Request(attachment.url.substringBefore('#').toUri())
            .setTitle(attachment.displayTitle(context))
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
    context.getSystemService(DownloadManager::class.java)?.enqueue(request)
}
