package io.github.trevarj.motd.ui.components

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.os.PersistableBundle
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.trevarj.motd.R
import io.github.trevarj.motd.call.CallLink
import io.github.trevarj.motd.call.CallProvider
import io.github.trevarj.motd.data.repo.LinkPreview
import io.github.trevarj.motd.ui.theme.LocalMediaCornerStyle
import io.github.trevarj.motd.ui.theme.UiIcon
import io.github.trevarj.motd.ui.theme.cornerRadius
import io.github.trevarj.motd.ui.theme.readableForeground
import io.github.trevarj.motd.ui.components.EmojiText as Text

internal val LocalCallInvitePreview = staticCompositionLocalOf<CallLink?> { null }

@Composable
internal fun MessageLinkPreviewSlot(
    preview: LinkPreview?,
    networkId: Long?,
    loading: Boolean,
    resolved: Boolean,
    onClick: () -> Unit,
    compact: Boolean = false,
) {
    val call = LocalCallInvitePreview.current
    val modifier = Modifier.padding(top = if (compact) 2.dp else 4.dp)
    if (call != null) {
        CallInviteCard(call, onClick, modifier, compact)
    } else if (shouldShowLinkPreview(preview, loading, resolved)) {
        Box(modifier) {
            LinkPreviewCard(preview = preview, networkId = networkId, loading = loading, onClick = onClick)
        }
    }
}

@Composable
internal fun CallInviteCard(
    call: CallLink,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val title = call.provider?.label ?: stringResource(R.string.call_card_title)
    val open = stringResource(if (call.provider == CallProvider.DISCORD) R.string.call_card_open_discord else R.string.call_card_open)
    val canOpen = LocalChatLinksEnabled.current && LocalMessageSelection.current == null && !LocalFoolBodyConcealment.current.concealed
    val canShowActions = canOpen && LocalMessageActionsEnabled.current
    var showingActions by remember(call.url) { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val fill = colors.surfaceContainerHigh
    val ink = colors.readableForeground(colors.onSurface, fill)
    val shape = RoundedCornerShape(LocalMediaCornerStyle.current.cornerRadius(8.dp))
    Row(
        modifier =
            modifier
                .testTag("call_link_card")
                .heightIn(min = 48.dp)
                .clip(shape)
                .background(fill)
                .then(
                    if (canOpen) {
                        Modifier.combinedClickable(
                            role = Role.Button,
                            onClickLabel = open,
                            onClick = onClick,
                            onLongClickLabel = stringResource(R.string.chat_link_actions).takeIf { canShowActions },
                            onLongClick = if (canShowActions) ({ showingActions = true }) else null,
                        )
                    } else {
                        Modifier
                    },
                ).padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        UiIcon(Icons.Filled.Call, contentDescription = null, modifier = Modifier.size(18.dp), tint = ink)
        if (compact) {
            Text(stringResource(R.string.call_card_inline, title, call.host, open), color = ink, style = MaterialTheme.typography.labelMedium)
        } else {
            Column {
                Text(title, color = ink, style = MaterialTheme.typography.labelLarge)
                Text(call.host, color = ink, style = MaterialTheme.typography.bodySmall)
                Text(open, color = ink, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
    if (showingActions && canShowActions) {
        CallLinkCopyDialog(call.url, unavailable = false) { showingActions = false }
    }
}

@Composable
internal fun rememberCallLinkOpener(onOpenLink: (String) -> Unit): (String) -> Unit {
    var pendingCopy by remember { mutableStateOf<String?>(null) }
    pendingCopy?.let { url ->
        CallLinkCopyDialog(url, unavailable = true) { pendingCopy = null }
    }
    return { url ->
        if (!tryOpenCallLink(url, onOpenLink)) pendingCopy = url
    }
}

@Composable
private fun CallLinkCopyDialog(
    url: String,
    unavailable: Boolean,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val clipLabel = stringResource(R.string.call_card_title)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (unavailable) R.string.call_card_no_handler else R.string.call_card_copy_title)) },
        confirmButton = {
            TextButton(
                onClick = {
                    val clip = ClipData.newPlainText(clipLabel, url)
                    clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
                    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
                    onDismiss()
                },
            ) {
                Text(stringResource(R.string.call_card_copy))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

private fun tryOpenCallLink(
    url: String,
    onOpenLink: (String) -> Unit,
): Boolean {
    val routedUrl =
        if (!url.startsWith("mumble://") && url.startsWith("mumble://", ignoreCase = true)) {
            url.replaceRange(0, "mumble".length, "mumble")
        } else {
            url
        }
    return try {
        onOpenLink(routedUrl)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    } catch (_: IllegalArgumentException) {
        false
    }
}
