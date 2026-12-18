package io.github.trevarj.motd.ui.chat

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import io.github.trevarj.motd.R
import io.github.trevarj.motd.call.CallProvider
import io.github.trevarj.motd.call.newJitsiCallLink
import io.github.trevarj.motd.call.recognizeCallLink
import io.github.trevarj.motd.dickord.isDickordRelayNick
import io.github.trevarj.motd.irc.proto.IrcIdentityRules
import io.github.trevarj.motd.ui.components.rememberCallLinkOpener
import io.github.trevarj.motd.ui.theme.SheetSystemBars
import kotlinx.coroutines.launch
import io.github.trevarj.motd.ui.components.EffectDropdownMenu as DropdownMenu
import io.github.trevarj.motd.ui.components.EffectModalBottomSheet as ModalBottomSheet
import io.github.trevarj.motd.ui.components.EmojiOutlinedTextField as OutlinedTextField
import io.github.trevarj.motd.ui.components.EmojiText as Text

internal data class ChatCallOptions(
    val enabled: Boolean?,
    val providerBases: Map<CallProvider, String>?,
    val showCards: Boolean,
    val network: String?,
    val send: suspend (String, String, List<String>) -> CallInviteResult,
)

internal data class CallInviteSeed(
    val text: String = "",
    val nick: String? = null,
)

internal val CallInviteQueueSaver =
    listSaver<List<CallInviteSeed>, String>(
        save = { seeds -> seeds.flatMap { listOf(it.text, it.nick.orEmpty()) } },
        restore = { values -> values.chunked(2).map { CallInviteSeed(it[0], it[1].ifEmpty { null }) } },
    )

private val CallInviteNicksSaver = Saver<List<String>, ArrayList<String>>(save = { ArrayList(it) }, restore = { it })
private val CallInviteRejectedNicksSaver = Saver<List<String>?, ArrayList<String>>(save = { it?.let(::ArrayList) }, restore = { it })

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CallInviteSheet(
    conversation: String,
    channel: Boolean,
    network: String?,
    canSend: Boolean,
    memberNicks: List<String>,
    selfNick: String?,
    identityRules: IrcIdentityRules,
    providerBases: Map<CallProvider, String>,
    initialUrl: String,
    initialNote: String,
    initialNick: String?,
    onDismiss: () -> Unit,
    onSend: suspend (String, String, List<String>) -> CallInviteResult,
) {
    var url by rememberSaveable { mutableStateOf(initialUrl) }
    var note by rememberSaveable { mutableStateOf(initialNote) }
    var selectedDms by rememberSaveable { mutableStateOf(initialNick != null) }
    var selected by rememberSaveable(stateSaver = CallInviteNicksSaver) { mutableStateOf(listOfNotNull(initialNick)) }
    var filter by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf<Int?>(null) }
    var queued by rememberSaveable { mutableIntStateOf(0) }
    var rejected by rememberSaveable(stateSaver = CallInviteRejectedNicksSaver) { mutableStateOf<List<String>?>(null) }
    var wireFailures by rememberSaveable(stateSaver = CallInviteNicksSaver) { mutableStateOf(emptyList<String>()) }
    var retryBlocked by rememberSaveable { mutableStateOf(false) }
    // A recreated sheet cannot tell whether its canceled attempt reached durable admission.
    var sendInterrupted by rememberSaveable { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var providersOpen by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboard.current
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val uriHandler = LocalUriHandler.current
    val openCall =
        rememberCallLinkOpener { url ->
            val uri = url.toUri()
            if (uri.scheme == "mumble") {
                context.startActivity(Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE))
            } else {
                uriHandler.openUri(url)
            }
        }
    val latestSending by rememberUpdatedState(sending)
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true, confirmValueChange = { !latestSending })
    val formState = rememberLazyListState()
    val call = remember(url, providerBases) { recognizeCallLink(url.trim(), providerBases, explicit = true) }
    val jitsiBase = providerBases[CallProvider.JITSI]
    val preferredNick = selfNick?.let(identityRules::normalize)
    val roster =
        remember(memberNicks, initialNick, selected, rejected, filter, identityRules, preferredNick) {
            val query = filter.trim()
            (rejected ?: (listOfNotNull(initialNick) + selected + memberNicks))
                .asSequence()
                .filter { !isDickordRelayNick(it) && identityRules.normalize(it) != preferredNick && it.contains(query, ignoreCase = true) }
                .distinctBy(identityRules::normalize)
                .sortedWith(String.CASE_INSENSITIVE_ORDER)
                .toList()
        }
    val selectedKeys = remember(selected, identityRules) { selected.mapTo(hashSetOf(), identityRules::normalize) }
    val privateAudienceAvailable = channel || initialNick != null
    val urlError = url.isNotBlank() && call == null
    val persistedSendUncertain = sendInterrupted && !sending
    val controlsEnabled = !sending && !retryBlocked && !persistedSendUncertain

    fun setLink(value: String) {
        url = value
        error = null
    }

    fun reportError(message: Int) {
        error = message
        formState.requestScrollToItem(0)
    }

    ModalBottomSheet(onDismissRequest = { if (!sending) onDismiss() }, sheetState = sheetState) {
        SheetSystemBars()
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 16.dp)
                .semantics { testTagsAsResourceId = true },
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                stringResource(R.string.call_invite_title),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.semantics { heading() },
            )
            network?.let { Text(stringResource(R.string.call_invite_network, it), style = MaterialTheme.typography.bodyMedium) }
            LazyColumn(
                modifier = Modifier.weight(1f, fill = false).testTag("call_invite_fields"),
                state = formState,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (error != null || queued > 0 || wireFailures.isNotEmpty() || persistedSendUncertain) {
                    item(key = "status") {
                        Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                            if (queued > 0 && !rejected.isNullOrEmpty()) {
                                Text(pluralStringResource(R.plurals.call_invite_partial, queued, queued))
                            }
                            if (wireFailures.isNotEmpty()) {
                                Text(
                                    stringResource(R.string.call_invite_wire_failed, wireFailures.joinToString()),
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                            (if (persistedSendUncertain) R.string.call_invite_uncertain else error)
                                ?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
                        }
                    }
                }
                item {
                    Text(stringResource(R.string.call_invite_privacy), style = MaterialTheme.typography.bodyMedium)
                    if (!canSend) Text(stringResource(R.string.call_invite_unavailable), style = MaterialTheme.typography.bodyMedium)
                }
                item {
                    OutlinedTextField(
                        value = url,
                        onValueChange = ::setLink,
                        label = { Text(stringResource(R.string.call_invite_url)) },
                        modifier = Modifier.fillMaxWidth().testTag("call_invite_url"),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        singleLine = true,
                        enabled = controlsEnabled,
                        isError = urlError,
                        supportingText =
                            if (urlError) {
                                { Text(stringResource(R.string.call_invite_invalid_url)) }
                            } else {
                                null
                            },
                    )
                }
                item {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Column {
                            TextButton(
                                enabled = controlsEnabled,
                                onClick = { providersOpen = true },
                                modifier = Modifier.testTag("call_invite_choose_provider"),
                            ) {
                                Text(stringResource(R.string.call_invite_choose_provider))
                                Icon(Icons.Default.ExpandMore, contentDescription = null)
                            }
                            DropdownMenu(expanded = providersOpen, onDismissRequest = { providersOpen = false }) {
                                for (provider in CallProvider.entries) {
                                    val destination = providerBases[provider] ?: provider.launchUrl
                                    DropdownMenuItem(
                                        text = {
                                            Column {
                                                Text(provider.label)
                                                if (destination == null) {
                                                    Text(
                                                        stringResource(
                                                            if (provider == CallProvider.MUMBLE) {
                                                                R.string.call_invite_provider_needs_link
                                                            } else {
                                                                R.string.call_invite_provider_needs_host
                                                            },
                                                        ),
                                                        style = MaterialTheme.typography.bodySmall,
                                                    )
                                                }
                                            }
                                        },
                                        enabled = destination != null,
                                        onClick = {
                                            if (destination == null) return@DropdownMenuItem
                                            providersOpen = false
                                            try {
                                                uriHandler.openUri(destination)
                                            } catch (_: ActivityNotFoundException) {
                                                reportError(R.string.call_invite_provider_unavailable)
                                            } catch (_: IllegalArgumentException) {
                                                reportError(R.string.call_invite_provider_unavailable)
                                            }
                                        },
                                    )
                                }
                            }
                        }
                        TextButton(
                            enabled = controlsEnabled,
                            onClick = {
                                scope.launch {
                                    val clip = clipboard.getClipEntry()?.clipData
                                    val text = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text
                                    if (!sending) {
                                        if (!text.isNullOrBlank()) setLink(text.toString().trim()) else reportError(R.string.call_invite_empty_clipboard)
                                    }
                                }
                            },
                        ) { Text(stringResource(R.string.call_invite_paste)) }
                        if (jitsiBase != null) {
                            TextButton(enabled = controlsEnabled, onClick = { newJitsiCallLink(jitsiBase)?.let(::setLink) }) {
                                Text(stringResource(R.string.call_invite_new_jitsi))
                            }
                        }
                        if (call != null) {
                            TextButton(enabled = !sending, onClick = { openCall(call.url) }) {
                                Text(stringResource(R.string.call_invite_open_room, call.host))
                            }
                        }
                    }
                    if (jitsiBase != null) {
                        Text(stringResource(R.string.call_invite_jitsi_not_live), style = MaterialTheme.typography.bodySmall)
                    }
                }
                item {
                    OutlinedTextField(
                        value = note,
                        onValueChange = {
                            note = it
                            error = null
                        },
                        label = { Text(stringResource(R.string.call_invite_note)) },
                        modifier = Modifier.fillMaxWidth().testTag("call_invite_note"),
                        singleLine = true,
                        enabled = controlsEnabled,
                    )
                }
                item {
                    Text(
                        stringResource(R.string.call_invite_audience),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.semantics { heading() },
                    )
                    val chatLabel = stringResource(if (channel) R.string.call_invite_channel else R.string.call_invite_current_dm, conversation)
                    if (privateAudienceAvailable) {
                        val canChangeAudience = controlsEnabled && rejected == null
                        Column(Modifier.selectableGroup()) {
                            CallInviteRadio(chatLabel, !selectedDms, canChangeAudience) { selectedDms = false }
                            CallInviteRadio(stringResource(R.string.call_invite_selected_dms), selectedDms, canChangeAudience) { selectedDms = true }
                        }
                    } else {
                        Text(chatLabel, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                if (selectedDms) {
                    if (channel && rejected == null) {
                        item {
                            OutlinedTextField(
                                value = filter,
                                onValueChange = { filter = it },
                                label = { Text(stringResource(R.string.call_invite_filter)) },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                enabled = controlsEnabled,
                            )
                        }
                    }
                    if (roster.isEmpty()) {
                        item { Text(stringResource(R.string.call_invite_no_nicks), style = MaterialTheme.typography.bodyMedium) }
                    }
                    items(roster, key = identityRules::normalize) { nick ->
                        val normalized = identityRules.normalize(nick)
                        val checked = normalized in selectedKeys
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .toggleable(checked, enabled = controlsEnabled, role = Role.Checkbox) { check ->
                                    selected = if (check) selected + nick else selected.filterNot { identityRules.normalize(it) == normalized }
                                }.padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Checkbox(checked, onCheckedChange = null, enabled = controlsEnabled)
                            Text(nick)
                        }
                    }
                }
            }
            val sendLabel =
                when {
                    sending -> stringResource(R.string.call_invite_sending)
                    selectedDms && selected.isEmpty() -> stringResource(R.string.call_invite_choose_nicks)
                    selectedDms && selected.size == 1 -> stringResource(R.string.call_invite_send_dm, selected.single())
                    selectedDms -> pluralStringResource(R.plurals.call_invite_send_dms, selected.size, selected.size)
                    channel -> stringResource(R.string.call_invite_send_channel, conversation)
                    else -> stringResource(R.string.call_invite_send_dm, conversation)
                }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                TextButton(onClick = onDismiss, enabled = !sending, modifier = Modifier.heightIn(min = 48.dp).testTag("call_invite_cancel")) {
                    Text(stringResource(if (retryBlocked || persistedSendUncertain) R.string.call_invite_close else R.string.action_cancel))
                }
                Button(
                    enabled = canSend && controlsEnabled && call != null && (!selectedDms || selected.isNotEmpty()),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("call_invite_send"),
                    onClick = {
                        if (call == null || !controlsEnabled || sending) return@Button
                        val recipients = if (selectedDms) selected else emptyList()
                        focusManager.clearFocus()
                        keyboard?.hide()
                        sending = true
                        sendInterrupted = true
                        error = null
                        scope.launch {
                            try {
                                val result = onSend(call.url, note, recipients)
                                sendInterrupted = false
                                if (result.wireFailures.isNotEmpty()) wireFailures = wireFailures + result.wireFailures
                                if (selectedDms && (result.accepted > 0 || result.failed.isNotEmpty()) &&
                                    (result.failed.isNotEmpty() || rejected != null || wireFailures.isNotEmpty())
                                ) {
                                    queued += result.accepted
                                    val failed = result.failed.toList()
                                    rejected = failed
                                    selected = failed
                                    filter = ""
                                }
                                retryBlocked = result.uncertain ||
                                    wireFailures.isNotEmpty() && result.accepted > 0 && result.failed.isEmpty()
                                when {
                                    result.uncertain -> reportError(R.string.call_invite_uncertain)
                                    result.tooLong -> reportError(R.string.call_invite_too_long)
                                    retryBlocked || result.wireFailures.isNotEmpty() -> formState.requestScrollToItem(0)
                                    result.accepted > 0 && result.failed.isEmpty() -> onDismiss()
                                    result.accepted == 0 -> reportError(R.string.call_invite_failed)
                                    else -> formState.requestScrollToItem(0)
                                }
                            } finally {
                                sending = false
                            }
                        }
                    },
                ) { Text(sendLabel) }
            }
        }
    }
}

@Composable
private fun CallInviteRadio(
    label: String,
    checked: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .selectable(checked, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        RadioButton(checked, onClick = null, enabled = enabled)
        Text(label)
    }
}
