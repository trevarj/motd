package io.github.trevarj.motd.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProgressIndicatorDefaults
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.trevarj.motd.R
import io.github.trevarj.motd.ui.theme.LocalLottieMotionEnabled
import io.github.trevarj.motd.ui.theme.LocalMediaCornerStyle
import io.github.trevarj.motd.ui.theme.SheetSystemBars
import io.github.trevarj.motd.ui.theme.cornerRadius
import io.github.trevarj.motd.ui.theme.readableTextButtonColors
import io.github.trevarj.motd.ui.theme.revealOnChange
import io.github.trevarj.motd.ui.components.EmojiText as Text
import io.github.trevarj.motd.ui.theme.UiIcon as Icon

// Share the timeline's idle gate without making every message observe scrolling.
internal val LocalMediaMotionReady = staticCompositionLocalOf<State<Boolean>?> { null }

@Composable
internal fun mediaMotionEnabled(): Boolean = LocalLottieMotionEnabled.current && LocalMediaMotionReady.current?.value != false

@Composable
internal fun MediaLoadProgress(
    modifier: Modifier,
    strokeWidth: Dp = ProgressIndicatorDefaults.CircularStrokeWidth,
) {
    if (mediaMotionEnabled()) {
        CircularProgressIndicator(modifier = modifier, strokeWidth = strokeWidth)
    } else {
        CircularProgressIndicator(
            progress = { 0.75f },
            modifier = modifier.clearAndSetSemantics { progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate },
            strokeWidth = strokeWidth,
        )
    }
}

@Composable
internal fun RemoteMediaSourceCard(
    url: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    loading: Boolean = false,
    reason: String? = null,
    onLongPress: (() -> Unit)? = null,
    onLongPressLabel: String? = null,
    onRetry: () -> Unit,
) {
    val failure = reason.takeUnless { loading }
    var showingReason by remember(url, failure) { mutableStateOf(false) }
    MediaSourceCard(
        url = url,
        title = stringResource(if (loading) R.string.chat_remote_media_retrying else R.string.chat_remote_media_failed),
        icon = icon,
        action = stringResource(R.string.chat_retry),
        actionLabel = stringResource(R.string.chat_remote_media_retry),
        actionIcon = Icons.Filled.Refresh,
        modifier = modifier,
        loading = loading,
        onLongPress = if (failure != null) ({ showingReason = true }) else onLongPress,
        onLongPressLabel = if (failure != null) stringResource(R.string.chat_remote_media_show_reason) else onLongPressLabel,
        onAction = onRetry,
    )
    if (showingReason && failure != null) {
        MediaFailureSheet(
            icon = icon,
            reason = failure,
            onDismiss = { showingReason = false },
            onLongPress = onLongPress,
            onLongPressLabel = onLongPressLabel,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MediaFailureSheet(
    icon: ImageVector,
    reason: String,
    onDismiss: () -> Unit,
    onLongPress: (() -> Unit)?,
    onLongPressLabel: String?,
) {
    EffectModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("remote_media_failure_sheet"),
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        SheetSystemBars()
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    stringResource(R.string.chat_remote_media_failed),
                    modifier = Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            Text(reason, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (onLongPress != null) {
                TextButton(
                    modifier = Modifier.align(Alignment.End).testTag("remote_media_context_action"),
                    colors = readableTextButtonColors(),
                    onClick = {
                        onDismiss()
                        onLongPress()
                    },
                ) {
                    Text(onLongPressLabel ?: stringResource(R.string.chat_message_actions))
                }
            }
        }
    }
}

@Composable
internal fun ChannelMediaSourceCard(
    url: String,
    title: String,
    icon: ImageVector,
    modifier: Modifier,
    onLongPress: () -> Unit,
    onLoad: () -> Unit,
) {
    MediaSourceCard(
        url = url,
        title = title,
        icon = icon,
        action = stringResource(R.string.chat_channel_media_load),
        actionLabel = stringResource(R.string.chat_remote_media_download),
        actionIcon = Icons.Outlined.Download,
        modifier = modifier,
        loading = false,
        onLongPress = onLongPress,
        onAction = onLoad,
    )
}

@Composable
internal fun RemoteVideoSourceCard(
    url: String,
    modifier: Modifier,
    onLongPress: () -> Unit,
    onPlay: () -> Unit,
    restriction: String? = null,
) {
    val play = stringResource(R.string.chat_video_play)
    MediaSourceCard(
        url = url,
        title = restriction ?: stringResource(R.string.chat_video_thumbnail_unavailable),
        icon = Icons.Filled.PlayCircle,
        action = play,
        actionLabel = play,
        actionIcon = Icons.Filled.PlayArrow,
        modifier = modifier,
        loading = false,
        onLongPress = onLongPress,
        onAction = onPlay,
    )
}

@Composable
private fun MediaSourceCard(
    url: String,
    title: String,
    icon: ImageVector,
    action: String,
    actionLabel: String,
    actionIcon: ImageVector,
    modifier: Modifier,
    loading: Boolean,
    onLongPress: (() -> Unit)?,
    onLongPressLabel: String? = null,
    onAction: () -> Unit,
) {
    val host = remember(url) { mediaOriginLabel(url) }
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(LocalMediaCornerStyle.current.cornerRadius(16.dp))
    val actions =
        when {
            !loading -> {
                Modifier.combinedClickable(
                    role = Role.Button,
                    onClickLabel = actionLabel,
                    onLongClick = onLongPress,
                    onLongClickLabel = onLongPressLabel,
                    onClick = onAction,
                )
            }

            onLongPress != null -> {
                Modifier
                    .pointerInput(onLongPress) { detectTapGestures(onLongPress = { onLongPress() }) }
                    .semantics {
                        onLongClick(label = onLongPressLabel) {
                            onLongPress()
                            true
                        }
                    }
            }

            else -> {
                Modifier
            }
        }
    BoxWithConstraints(
        modifier
            .widthIn(max = 340.dp)
            .fillMaxWidth()
            .heightIn(min = 62.dp)
            .clip(shape)
            .background(colors.surfaceContainerHigh)
            .then(actions)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        val showActionText = maxWidth >= 224.dp * LocalDensity.current.fontScale
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp), tint = colors.onSurfaceVariant)
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.labelLarge, color = colors.onSurface)
                if (host != null) {
                    Text(
                        host,
                        style = MaterialTheme.typography.labelSmall.copy(textDirection = TextDirection.Ltr),
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.MiddleEllipsis,
                    )
                }
            }
            val actionMotion = if (mediaMotionEnabled()) Modifier.revealOnChange(loading) else Modifier
            Box(modifier = actionMotion, contentAlignment = Alignment.Center) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(actionIcon, contentDescription = null, modifier = Modifier.size(18.dp), tint = colors.primary.copy(alpha = if (loading) 0f else 1f))
                    if (showActionText) {
                        Text(
                            action,
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.primary.copy(alpha = if (loading) 0f else 1f),
                            modifier = if (loading) Modifier.clearAndSetSemantics {} else Modifier,
                        )
                    }
                }
                if (loading) {
                    MediaLoadProgress(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                }
            }
        }
    }
}
