package io.github.trevarj.motd.ui.components

import android.app.DownloadManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.annotation.StringRes
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.contentColorFor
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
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
import io.github.trevarj.motd.audio.formatAudioDuration
import io.github.trevarj.motd.ui.chat.VoiceTranscriptFailureKind
import io.github.trevarj.motd.ui.chat.VoiceTranscriptState
import io.github.trevarj.motd.ui.chat.formatBytes
import io.github.trevarj.motd.ui.chat.transcriptionLimitFailure
import io.github.trevarj.motd.ui.theme.LocalMediaCornerStyle
import io.github.trevarj.motd.ui.theme.LocalMessageBackgroundOpacityPercent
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
private val AudioTranscriptionMarkSize = 20.dp
private val AudioFooterTopPadding = 2.dp
private val AudioFooterBottomPadding = 8.dp
private val AudioFooterPadding = Modifier.padding(top = AudioFooterTopPadding, bottom = AudioFooterBottomPadding)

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
    onMessageActions: (() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    onClickLabel: String? = null,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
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
    inlineTranscriptionEnabled: Boolean = true,
) {
    var expanded by remember(attachments) { mutableStateOf(false) }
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
                        inlineTranscriptionEnabled = inlineTranscriptionEnabled,
                        formattedTime = formattedTime.takeIf { index == 0 },
                        isSelf = isSelf,
                        pending = pending,
                        failed = failed,
                        onInspectCache = onInspectCache,
                        onToggle = onToggle,
                        onSeek = onSeek,
                        detailsEnabled = detailsEnabled,
                        onMessageActions = onMessageActions,
                        onClick = onClick,
                        onClickLabel = onClickLabel,
                        onLongClick = onLongClick,
                        onLongClickLabel = onLongClickLabel,
                        sourceWrapper = sourceWrapper?.let { wrapper -> { content -> wrapper(index, content) } },
                        trailingContent = trailingContent.takeIf { index == 0 },
                        modifier =
                            Modifier
                                .fillMaxWidth(0.82f)
                                .widthIn(max = 320.dp),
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
    isSelf: Boolean,
    pending: Boolean,
    failed: Boolean,
    onInspectCache: (AudioAttachment) -> Unit,
    onToggle: (AudioAttachment, Long?) -> Unit,
    onSeek: (AudioAttachment, Long) -> Unit,
    detailsEnabled: Boolean,
    onMessageActions: (() -> Unit)?,
    onClick: (() -> Unit)?,
    onClickLabel: String?,
    onLongClick: (() -> Unit)?,
    onLongClickLabel: String?,
    modifier: Modifier = Modifier,
    transcript: VoiceTranscriptState?,
    transcriptionEnabled: Boolean,
    transcriptionReady: Boolean,
    onTranscribe: ((AudioPlaybackRequest, Boolean) -> Unit)?,
    onCancelTranscription: (String) -> Unit,
    inlineTranscriptionEnabled: Boolean,
    sourceWrapper: (@Composable (content: @Composable () -> Unit) -> Unit)?,
    trailingContent: (@Composable (Color) -> Unit)?,
) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val playerBase = messageContainerColor(scheme.surfaceContainer, scheme.background, dimmed)
    val playerFill = messageBackingFill(playerBase, LocalMessageBackgroundOpacityPercent.current / 100f)
    val translucent = playerFill.alpha < 1f
    val playerColor = if (translucent) playerFill.compositeOver(scheme.background) else playerFill
    val playerInk =
        remember(scheme, playerColor, dimmed, translucent) {
            messageContentColor(scheme.onSurfaceVariant, playerColor, dimmed, scheme.surfaceContainer, adjustPaletteReadability = translucent)
        }
    val errorInk =
        remember(scheme, playerColor, dimmed, translucent) {
            messageContentColor(scheme.error, playerColor, dimmed, scheme.surfaceContainer, adjustPaletteReadability = translucent)
        }
    val accent = if (dimmed) messageContentColor(scheme.primary, playerColor, true, scheme.surfaceContainer) else audioDockTint(scheme.primary, playerColor)
    val active =
        playbackState.activeId == attachment.playbackId &&
            (playbackState.downloadFailure == null || playbackState.isFrom(networkId, origin))
    val playing = active && playbackState.playing
    val loading = active && playbackState.loading
    val error = playbackState.error.takeIf { active }
    val localFile = attachment.url.startsWith("file:", ignoreCase = true)
    val showSourceCard = active && !localFile && playbackState.downloadFailure != null
    val duration = (if (active) playbackState.durationMs else attachment.durationMs) ?: attachment.durationMs
    val position = if (active) playbackState.positionMs else 0L
    val waveform = attachment.waveform?.takeIf { it.peaks.isNotEmpty() } ?: derivedWaveform ?: playbackState.waveform.takeIf { active }
    var showDetails by remember(attachment.playbackId) { mutableStateOf(false) }
    var confirmHttp by remember(attachment.playbackId) { mutableStateOf(false) }
    val transcriptionAvailable = transcriptionEnabled && detailsEnabled && attachment.supportsTranscription
    val showTranscriptionAction =
        inlineTranscriptionEnabled && transcriptionAvailable && transcriptionReady && onTranscribe != null &&
            transcript == null && attachment.transcriptionLimitFailure(duration) == null
    val detailsLabel =
        if (detailsEnabled) {
            stringResource(if (attachment.voice) R.string.voice_message_details else R.string.audio_player_details)
        } else {
            null
        }

    val longPress = onLongClick ?: if (detailsEnabled) ({ showDetails = true }) else null
    val sourceGestures =
        if (onClick != null || longPress != null) {
            Modifier.combinedClickable(
                onClick = onClick ?: {},
                onClickLabel = onClickLabel,
                onLongClickLabel = onLongClickLabel ?: detailsLabel,
                onLongClick = longPress,
            )
        } else {
            Modifier
        }

    LaunchedEffect(attachment.playbackId) {
        onInspectCache(attachment)
    }

    AudioPlayerSurface(
        modifier = modifier,
        fill = playerFill,
        parentColor = playerColor,
        contentColor = if (translucent) scheme.readableForeground(scheme.onSurface, playerColor) else contentColorFor(playerBase),
        sourceModifier = if (showSourceCard) Modifier else Modifier.testTag("audio_player").then(sourceGestures),
        sourceWrapper = sourceWrapper,
        plainSource = showSourceCard,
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
                        background = if (translucent) playerColor else Color.Unspecified,
                    )
                }
            } else {
                null
            },
        trailingContent = trailingContent,
    ) { railModifier ->
        val metadataColor = if (failed) errorInk else playerInk
        val metadata: @Composable () -> Unit = {
            AudioMessageMetadata(
                attachment = attachment,
                localFile = localFile,
                formattedTime = formattedTime,
                isSelf = isSelf,
                pending = pending,
                failed = failed,
                metadataColor = metadataColor,
                playerColor = playerColor,
                accent = accent,
                errorInk = errorInk,
            )
        }
        if (showSourceCard) {
            Column {
                RemoteMediaSourceCard(
                    url = attachment.url,
                    icon = Icons.Outlined.MusicNote,
                    modifier = Modifier.fillMaxWidth().testTag("audio_player"),
                    loading = loading,
                    reason = error,
                    onLongPress = longPress,
                    onLongPressLabel = onLongClickLabel ?: detailsLabel,
                    onRetry = { onToggle(attachment, networkId) },
                )
                if (attachment.encrypted || attachment.cleartextHttp || formattedTime != null) {
                    Box(
                        Modifier
                            .align(Alignment.End)
                            .then(sourceGestures)
                            .padding(end = 12.dp)
                            .then(AudioFooterPadding),
                    ) {
                        metadata()
                    }
                }
            }
            return@AudioPlayerSurface
        }

        AudioMessageRail(
            modifier = railModifier,
            toggle = {
                AudioDockButton(
                    icon =
                        when {
                            loading -> Icons.Filled.Close
                            error != null -> Icons.Filled.Refresh
                            playing -> Icons.Filled.Pause
                            else -> Icons.Filled.PlayArrow
                        },
                    description =
                        when {
                            loading -> stringResource(R.string.audio_cancel_loading)
                            error != null -> stringResource(R.string.audio_player_retry)
                            playing -> stringResource(R.string.audio_player_pause)
                            !active && !localFile && cacheStatus != AudioCacheStatus.CACHED -> stringResource(R.string.audio_download_and_play)
                            else -> stringResource(R.string.audio_player_play)
                        },
                    tint = if (error == null) accent else errorInk,
                    enabled = true,
                    onClick = {
                        if (attachment.cleartextHttp && !active) confirmHttp = true else onToggle(attachment, networkId)
                    },
                    loading = loading,
                    loadingFraction = playbackState.loadingFraction.takeIf { loading },
                    modifier = Modifier.padding(start = 6.dp).testTag("audio_player_toggle"),
                    faceModifier = Modifier.size(MotdSizes.touchTarget).testTag("audio_player_toggle_face"),
                )
            },
            title = {
                Text(
                    text = if (attachment.voice) stringResource(R.string.voice_message_title) else attachment.title,
                    modifier = Modifier.padding(top = 6.dp),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelSmall,
                    color = playerInk,
                )
            },
            track = {
                key(attachment.playbackId) {
                    AudioDockScrubber(
                        waveform = waveform,
                        positionMs = position,
                        durationMs = duration,
                        speed = playbackState.speed,
                        playing = playing && !loading && error == null,
                        voiceActive = attachment.voice && active && !loading && error == null,
                        canSeek = active && !loading && error == null && playbackState.canSeek && duration != null && duration > 0L,
                        description = stringResource(R.string.audio_player_position),
                        accent = accent,
                        remaining = playerInk.copy(alpha = 0.48f),
                        onSeek = { onSeek(attachment, it) },
                        modifier = Modifier.fillMaxWidth().testTag("audio_player_scrubber"),
                    )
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
            transcription =
                if (showTranscriptionAction && onTranscribe != null) {
                    {
                        AudioTranscriptionAction(
                            attachment = attachment,
                            ink = playerInk,
                            onTranscribe = { force -> onTranscribe(AudioPlaybackRequest(attachment, networkId, origin), force) },
                        )
                    }
                } else {
                    null
                },
            trailing = metadata,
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
                onMessageActions =
                    onMessageActions?.let { open ->
                        {
                            showDetails = false
                            open()
                        }
                    },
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
                                        active = active && !loading && error == null,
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
private fun AudioMessageMetadata(
    attachment: AudioAttachment,
    localFile: Boolean,
    formattedTime: String?,
    isSelf: Boolean,
    pending: Boolean,
    failed: Boolean,
    metadataColor: Color,
    playerColor: Color,
    accent: Color,
    errorInk: Color,
) {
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
        if (formattedTime != null) {
            if (!localFile) MessageStatusIcon(isSelf = isSelf, pending = pending, failed = failed, contentColor = metadataColor)
            if (LocalTimestampConfig.current.show) {
                Text(
                    formattedTime,
                    modifier = Modifier.weight(1f, fill = false).testTag("audio_message_send_time"),
                    style = MaterialTheme.typography.labelSmall,
                    color = messageTimestampColor(metadataColor, playerColor),
                )
            }
        }
    }
}

@Composable
private fun AudioMessageRail(
    modifier: Modifier,
    toggle: @Composable () -> Unit,
    title: @Composable () -> Unit,
    track: @Composable () -> Unit,
    clock: @Composable () -> Unit,
    transcription: (@Composable () -> Unit)?,
    trailing: @Composable () -> Unit,
) {
    Row(
        modifier = modifier.fillMaxWidth().padding(end = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        toggle()
        Column(Modifier.weight(1f)) {
            title()
            track()
            Layout(
                modifier = Modifier.fillMaxWidth(),
                content = {
                    Box(AudioFooterPadding) { clock() }
                    Box(AudioFooterPadding) { trailing() }
                    if (transcription != null) transcription()
                },
            ) { children, constraints ->
                val width = constraints.maxWidth
                val loose = constraints.copy(minWidth = 0, minHeight = 0)
                val elapsed = children[0].measure(loose)
                val sendTime = children[1].measure(loose)
                val hasAction = transcription != null
                val actionWidth = if (hasAction) MotdSizes.touchTarget.roundToPx().coerceAtMost(width) else 0
                val wrapAction = elapsed.width + actionWidth > width
                val actionX = if (wrapAction) 0 else elapsed.width
                val gap = if (sendTime.width > 0) 4.dp.roundToPx() else 0
                val wrapTime = actionX + actionWidth + gap + sendTime.width > width
                val markHeight = if (hasAction) (AudioTranscriptionMarkSize + AudioFooterBottomPadding - AudioFooterTopPadding).roundToPx() else 0
                val rowTop = if (wrapAction) elapsed.height else 0
                val rowHeight = maxOf(markHeight, if (wrapAction) 0 else elapsed.height, if (wrapTime) 0 else sendTime.height)
                val action = children.getOrNull(2)?.measure(loose.copy(maxWidth = actionWidth, maxHeight = rowHeight))
                val rowBottom = rowTop + rowHeight
                layout(width, rowBottom + if (wrapTime) sendTime.height else 0) {
                    elapsed.placeRelative(0, if (wrapAction) 0 else (rowHeight - elapsed.height) / 2)
                    action?.placeRelative(actionX, rowTop + (rowHeight - action.height) / 2)
                    sendTime.placeRelative(width - sendTime.width, if (wrapTime) rowBottom else rowTop + (rowHeight - sendTime.height) / 2)
                }
            }
        }
    }
}

/** Keep transcript actions and translated text outside the player's tap and long-press area. */
@Composable
private fun AudioPlayerSurface(
    modifier: Modifier,
    fill: Color,
    parentColor: Color,
    contentColor: Color,
    sourceModifier: Modifier,
    sourceWrapper: (@Composable (content: @Composable () -> Unit) -> Unit)?,
    plainSource: Boolean,
    transcription: (@Composable () -> Unit)?,
    trailingContent: (@Composable (Color) -> Unit)?,
    content: @Composable (Modifier) -> Unit,
) {
    val source: @Composable () -> Unit = { content(sourceModifier) }
    if (plainSource && transcription == null && trailingContent == null) {
        Box(modifier = modifier, propagateMinConstraints = true) {
            if (sourceWrapper != null) sourceWrapper(source) else source()
        }
        return
    }

    val shape = RoundedCornerShape(LocalMediaCornerStyle.current.cornerRadius(26.dp, roundedRadius = 32.dp))
    val outline = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))
    // Keep one backing for the rail and any transcript or translation, not one per inset.
    val opaque = fill.alpha == 1f
    val surfaceColor = if (opaque) fill else Color.Transparent
    val surfaceModifier = Modifier.testTag("audio_player_surface").let { if (opaque) it else it.messageBacking(fill, shape = shape) }
    if (transcription == null && trailingContent == null) {
        if (sourceWrapper == null) {
            Surface(modifier = modifier.then(surfaceModifier), shape = shape, color = surfaceColor, contentColor = contentColor, border = outline, content = source)
        } else {
            // Constrain and align the player before the full-width source gesture wrapper.
            Box(modifier = modifier, propagateMinConstraints = true) {
                sourceWrapper {
                    Surface(
                        modifier = Modifier.fillMaxWidth().then(surfaceModifier),
                        shape = shape,
                        color = surfaceColor,
                        contentColor = contentColor,
                        border = outline,
                        content = source,
                    )
                }
            }
        }
    } else {
        Surface(modifier = modifier.then(surfaceModifier), shape = shape, color = surfaceColor, contentColor = contentColor, border = outline) {
            Column {
                if (sourceWrapper != null) sourceWrapper(source) else source()
                if (transcription != null) {
                    Box(Modifier.padding(horizontal = 12.dp)) { transcription() }
                }
                if (trailingContent != null) {
                    Box(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) { trailingContent(parentColor) }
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
    onMessageActions: (() -> Unit)? = null,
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
        if (onMessageActions != null) {
            TextButton(
                colors = readableTextButtonColors(),
                onClick = onMessageActions,
                modifier = Modifier.testTag("audio_details_message_actions"),
            ) {
                Text(stringResource(R.string.chat_message_actions))
            }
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

@Composable
private fun AudioTranscriptionAction(
    attachment: AudioAttachment,
    ink: Color,
    onTranscribe: (Boolean) -> Unit,
) {
    val request = rememberAudioTranscriptionConsent(attachment, onTranscribe)
    val label = stringResource(R.string.voice_transcription_start)
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier =
            Modifier
                .size(MotdSizes.touchTarget)
                .testTag("audio_transcription_action")
                .semantics { contentDescription = label }
                .clip(CircleShape)
                .clickable(interactionSource = interactionSource, indication = null, role = Role.Button) { request(false) },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier.fillMaxWidth().padding(start = 4.dp, bottom = AudioFooterBottomPadding - AudioFooterTopPadding),
            contentAlignment = Alignment.CenterStart,
        ) {
            AudioTranscriptionMark(
                ink,
                Modifier
                    .size(AudioTranscriptionMarkSize)
                    .testTag("audio_transcription_mark")
                    .circularActionIndication(interactionSource, ink),
            )
        }
    }
}

@Composable
internal fun AudioTranscriptionMark(
    ink: Color,
    modifier: Modifier,
) {
    Canvas(modifier) {
        val unit = size.minDimension / 20f
        drawCircle(ink.copy(alpha = 0.45f), 9 * unit, style = Stroke(unit))
        for (i in -1..1) {
            val half = (if (i == 0) 4.5f else 2.75f) * unit
            val x = center.x + 4 * i * unit
            drawLine(ink, Offset(x, center.y - half), Offset(x, center.y + half), 1.5f * unit, StrokeCap.Round)
        }
    }
}

@Composable
private fun rememberAudioTranscriptionConsent(
    attachment: AudioAttachment,
    onTranscribe: (Boolean) -> Unit,
): (Boolean) -> Unit {
    var pending by remember(attachment) { mutableStateOf<Boolean?>(null) }
    pending?.let { force ->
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
                        onTranscribe(force)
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
    return { force ->
        if (attachment.cleartextHttp) {
            pending = force
        } else {
            onTranscribe(force)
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
    background: Color = Color.Unspecified,
) {
    val tag = if (inPlayer) "audio_transcription_inline" else "audio_transcription"
    val scheme = MaterialTheme.colorScheme
    val limit = attachment.transcriptionLimitFailure(playbackDurationMs)
    val requestTranscription: ((Boolean) -> Unit)? =
        if (ready && onTranscribe != null && (limit == null || transcript is VoiceTranscriptState.Ready) &&
            (!inPlayer || transcript is VoiceTranscriptState.Failed)
        ) {
            rememberAudioTranscriptionConsent(attachment, onTranscribe)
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
                color = if (background == Color.Unspecified) scheme.onSurfaceVariant else scheme.readableForeground(scheme.onSurfaceVariant, background),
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
                    background = background,
                    onTranscribeAgain = requestTranscription?.let { request -> { request(true) } },
                )
            }

            transcript is VoiceTranscriptState.Failed -> {
                Text(
                    stringResource(transcript.kind.messageResource()),
                    modifier = Modifier.testTag("${tag}_error"),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (background == Color.Unspecified) scheme.error else scheme.readableForeground(scheme.error, background),
                )
                if (requestTranscription != null) {
                    TextButton(
                        colors = readableTextButtonColors(background),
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
    background: Color,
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
                colors = readableTextButtonColors(background),
                onClick = { expanded = !expanded },
                modifier = Modifier.testTag("${tag}_expand"),
            ) {
                Text(stringResource(if (expanded) R.string.voice_transcription_collapse else R.string.voice_transcription_expand))
            }
        }
        if (!noSpeech && !concealment.concealed) {
            val resources = LocalResources.current
            IconButton(
                onClick = {
                    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(
                        ClipData.newPlainText(resources.getString(R.string.voice_transcription_transcript), transcript.text),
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
