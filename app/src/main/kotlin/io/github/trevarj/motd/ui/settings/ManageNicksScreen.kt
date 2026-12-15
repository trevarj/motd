package io.github.trevarj.motd.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.trevarj.motd.R
import io.github.trevarj.motd.data.prefs.FoolPreferences
import io.github.trevarj.motd.data.prefs.FoolsMode
import io.github.trevarj.motd.data.prefs.NickColorOverride
import io.github.trevarj.motd.data.prefs.normalizeNick
import io.github.trevarj.motd.ui.components.Avatar
import io.github.trevarj.motd.ui.components.avatarsHidden
import io.github.trevarj.motd.ui.theme.LocalNickColors
import io.github.trevarj.motd.ui.theme.MotdMotion
import io.github.trevarj.motd.ui.theme.MotdTheme
import io.github.trevarj.motd.ui.theme.SheetSystemBars
import io.github.trevarj.motd.ui.theme.readableOutlinedTextFieldColors
import io.github.trevarj.motd.ui.theme.readableTextButtonColors
import kotlinx.coroutines.launch
import java.io.IOException
import io.github.trevarj.motd.ui.components.EffectModalBottomSheet as ModalBottomSheet
import io.github.trevarj.motd.ui.components.EmojiOutlinedTextField as OutlinedTextField
import io.github.trevarj.motd.ui.components.EmojiText as Text
import io.github.trevarj.motd.ui.theme.UiIcon as Icon

/**
 * Sanitize raw add-nick input. Returns the trimmed nick, or null when unusable: blank, contains
 * whitespace or a comma, or starts with a channel sigil (`#`/`&`). Pure — unit-tested.
 */
fun sanitizeNickInput(raw: String): String? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return null
    if (trimmed.any { it.isWhitespace() } || trimmed.contains(',')) return null
    if (trimmed.startsWith('#') || trimmed.startsWith('&')) return null
    return trimmed
}

/** Stateful entry: one screen serves FRIENDS / FOOLS / COLORS routes. */
@Composable
fun ManageNicksScreen(
    kind: NickListKind,
    onBack: () -> Unit = {},
    viewModel: ManageNicksViewModel = hiltViewModel(),
) {
    LaunchedEffect(kind) { viewModel.init(kind) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    ManageNicksContent(
        state = state,
        onBack = onBack,
        onAdd = viewModel::add,
        onRemove = viewModel::remove,
        onSetColor = viewModel::setColor,
        onUpdateFoolPreferences = viewModel::updateFoolPreferences,
        onRenameFool = viewModel::renameFool,
        onRemoveFoolAccount = viewModel::removeFoolAccount,
        onUpdateFoolAccount = viewModel::updateFoolAccount,
    )
}

@Composable
fun ManageNicksContent(
    state: ManageNicksUiState,
    onBack: () -> Unit,
    onAdd: (String) -> Unit,
    onRemove: (String) -> Unit,
    onSetColor: (String, Int) -> Unit,
    onUpdateFoolPreferences: (String, (FoolPreferences) -> FoolPreferences) -> Unit,
    onRenameFool: suspend (String, String) -> Boolean,
    onRemoveFoolAccount: (Long, String) -> Unit,
    onUpdateFoolAccount: (Long, String, (FoolPreferences) -> FoolPreferences) -> Unit,
) {
    val scheme = LocalNickColors.current
    val titleRes =
        when (state.kind) {
            NickListKind.FRIENDS -> R.string.friends_title
            NickListKind.FOOLS -> R.string.fools_title
            NickListKind.COLORS -> R.string.nick_colors_title
        }

    var input by remember { mutableStateOf("") }
    // Nick whose color is being edited (COLORS): existing row tap or a freshly-added nick.
    var editingNick by remember { mutableStateOf<String?>(null) }
    var editingFool by remember { mutableStateOf<String?>(null) }
    var editingAccount by remember { mutableStateOf<String?>(null) }
    var renamingFool by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(renamingFool, state.nicks, state.kind) {
        if (state.kind == NickListKind.FOOLS && renamingFool !in state.nicks) renamingFool = null
    }
    renamingFool?.takeIf { state.kind == NickListKind.FOOLS && it in state.nicks }?.let { nick ->
        RenameFoolDialog(
            nick = nick,
            onRename = { onRenameFool(nick, it) },
            onDismiss = { renamingFool = null },
        )
    }
    LaunchedEffect(editingFool, state.nicks, state.kind) {
        if (state.kind != NickListKind.FOOLS || editingFool !in state.nicks) editingFool = null
    }
    editingFool?.takeIf { it in state.nicks }?.let { nick ->
        FoolSettingsSheet(
            nick = nick,
            globalMode = state.foolsMode,
            preferences = state.foolPreferences[nick] ?: FoolPreferences(),
            onChange = { onUpdateFoolPreferences(nick, it) },
            onDismiss = { editingFool = null },
        )
    }

    val accountEditor = editingAccount?.let { key -> state.foolAccounts.firstOrNull { it.key == key } }
    LaunchedEffect(accountEditor) {
        if (accountEditor == null) editingAccount = null
    }
    accountEditor?.let { entry ->
        FoolSettingsSheet(
            nick = entry.account,
            globalMode = state.foolsMode,
            preferences = entry.preferences,
            onChange = { onUpdateFoolAccount(entry.networkId, entry.account, it) },
            onDismiss = { editingAccount = null },
            networkName = entry.networkName,
        )
    }

    editingNick?.let { nick ->
        NickColorPickerDialog(
            nick = nick,
            currentColor = state.overrides[nick],
            onPick = { value ->
                if (value != null) onSetColor(nick, value) else onRemove(nick)
                editingNick = null
            },
            onDismiss = { editingNick = null },
        )
    }

    SettingsScaffold(
        title = stringResource(titleRes),
        onBack = onBack,
        scroll = false,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val sanitized = sanitizeNickInput(input)
            SettingsGroup {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        colors = readableOutlinedTextFieldColors(),
                        value = input,
                        onValueChange = { input = it },
                        singleLine = true,
                        label = { Text(stringResource(R.string.manage_add_nick_hint)) },
                        modifier = Modifier.weight(1f).testTag("manage_nick_input"),
                    )
                    TextButton(
                        colors = readableTextButtonColors(),
                        enabled = sanitized != null,
                        onClick = {
                            val nick = sanitized ?: return@TextButton
                            if (state.kind == NickListKind.COLORS) {
                                // Persist only once a swatch is picked in the dialog.
                                editingNick = nick
                            } else {
                                onAdd(nick)
                            }
                            input = ""
                        },
                        modifier = Modifier.testTag("manage_nick_add"),
                    ) {
                        Text(stringResource(R.string.manage_add))
                    }
                }
            }

            if (state.nicks.isEmpty() && state.foolAccounts.isEmpty()) {
                val emptyRes =
                    when (state.kind) {
                        NickListKind.FRIENDS -> R.string.manage_empty_friends
                        NickListKind.FOOLS -> R.string.manage_empty_fools
                        NickListKind.COLORS -> R.string.manage_empty_colors
                    }
                SettingsGroup {
                    Text(
                        text = stringResource(emptyRes),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            } else {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                ) {
                    LazyColumn(Modifier.fillMaxWidth()) {
                        if (state.nicks.isNotEmpty()) {
                            item {
                                val count = state.nicks.size
                                SubLabel(pluralStringResource(R.plurals.settings_nick_count, count, count))
                            }
                        }
                        items(state.nicks, key = { "nick:$it" }) { nick ->
                            // Nick keys are stable, so add/remove edits fade and the surviving rows
                            // settle into place instead of snapping.
                            val animatedModifier =
                                Modifier.animateItem(
                                    fadeInSpec = MotdMotion.microFadeIn,
                                    placementSpec = MotdMotion.rowPlacement,
                                    fadeOutSpec = MotdMotion.microFadeOut,
                                )
                            val rowModifier =
                                when (state.kind) {
                                    NickListKind.COLORS -> {
                                        animatedModifier.clickable { editingNick = nick }
                                    }

                                    NickListKind.FOOLS -> {
                                        animatedModifier.clickable(
                                            onClickLabel = stringResource(R.string.fool_settings_title, nick),
                                        ) { editingFool = nick }
                                    }

                                    NickListKind.FRIENDS -> {
                                        animatedModifier
                                    }
                                }.testTag("manage_nick_$nick")
                            ListItem(
                                headlineContent = { Text(nick) },
                                supportingContent =
                                    if (state.kind == NickListKind.FOOLS) {
                                        {
                                            FoolRuleSummary(state.foolPreferences[nick] ?: FoolPreferences(), state.foolsMode)
                                        }
                                    } else {
                                        null
                                    },
                                // The color list keeps its chip (it is the point of the row); the friends
                                // list drops the slot entirely when avatars are hidden.
                                leadingContent =
                                    if (state.kind != NickListKind.COLORS && avatarsHidden()) {
                                        null
                                    } else {
                                        {
                                            if (state.kind == NickListKind.COLORS) {
                                                val value = state.overrides[nick] ?: 0
                                                val swatch = NickColorOverride.toArgb(value)?.let { Color(it) } ?: scheme.hue(value)
                                                Box(
                                                    modifier =
                                                        Modifier
                                                            .size(20.dp)
                                                            .clip(CircleShape)
                                                            .background(swatch),
                                                )
                                            } else {
                                                Avatar(name = nick, size = 36.dp)
                                            }
                                        }
                                    },
                                trailingContent = {
                                    Row {
                                        if (state.kind == NickListKind.FOOLS) {
                                            IconButton(
                                                onClick = { renamingFool = nick },
                                                modifier = Modifier.testTag("manage_rename_$nick"),
                                            ) {
                                                Icon(
                                                    Icons.Outlined.Edit,
                                                    contentDescription = stringResource(R.string.fool_rename_action, nick),
                                                )
                                            }
                                        }
                                        IconButton(onClick = { onRemove(nick) }, modifier = Modifier.testTag("manage_remove_$nick")) {
                                            Icon(
                                                Icons.Filled.Close,
                                                contentDescription = stringResource(R.string.manage_remove),
                                            )
                                        }
                                    }
                                },
                                modifier = rowModifier,
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            )
                        }
                        if (state.nicks.isNotEmpty() && state.foolAccounts.isNotEmpty()) {
                            item { SettingsDivider() }
                        }
                        items(state.foolAccounts, key = ManageFoolAccount::key) { entry ->
                            ListItem(
                                headlineContent = { Text(stringResource(R.string.whois_account, entry.account)) },
                                supportingContent = {
                                    Column {
                                        Text(
                                            stringResource(R.string.new_sheet_network_selected, entry.networkName),
                                            style = MaterialTheme.typography.bodySmall,
                                        )
                                        FoolRuleSummary(entry.preferences, state.foolsMode)
                                    }
                                },
                                trailingContent = {
                                    IconButton(
                                        onClick = { onRemoveFoolAccount(entry.networkId, entry.account) },
                                        modifier = Modifier.testTag("manage_remove_${entry.key}"),
                                    ) {
                                        Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.manage_remove))
                                    }
                                },
                                modifier =
                                    Modifier
                                        .animateItem(
                                            fadeInSpec = MotdMotion.microFadeIn,
                                            placementSpec = MotdMotion.rowPlacement,
                                            fadeOutSpec = MotdMotion.microFadeOut,
                                        ).clickable(onClickLabel = stringResource(R.string.fool_settings_title, entry.account)) {
                                            editingAccount = entry.key
                                        }.testTag("manage_fool_${entry.key}"),
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FoolRuleSummary(
    preferences: FoolPreferences,
    globalMode: FoolsMode,
) {
    val mode = stringResource(foolVisibilityLabel(preferences.visibility ?: globalMode))
    val visibility = if (preferences.visibility == null) stringResource(R.string.fool_visibility_inherit, mode) else mode
    val notifications =
        when {
            preferences.notifyMentions && preferences.notifyDirectMessages -> R.string.fool_notifications_both
            preferences.notifyMentions -> R.string.fool_notifications_mentions
            preferences.notifyDirectMessages -> R.string.fool_notifications_direct
            else -> R.string.fool_notifications_none
        }
    Text("$visibility\n${stringResource(notifications)}", style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun RenameFoolDialog(
    nick: String,
    onRename: suspend (String) -> Boolean,
    onDismiss: () -> Unit,
) {
    var input by rememberSaveable(nick) { mutableStateOf(nick) }
    var error by rememberSaveable(nick) { mutableStateOf<Int?>(null) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val sanitized = sanitizeNickInput(input)
    val replacement = sanitized?.takeUnless { normalizeNick(it) == nick }
    val message = if (sanitized == null && input.isNotBlank()) R.string.fool_rename_invalid else error
    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text(stringResource(R.string.fool_rename_title)) },
        text = {
            OutlinedTextField(
                value = input,
                onValueChange = {
                    input = it
                    error = null
                },
                label = { Text(stringResource(R.string.manage_add_nick_hint)) },
                supportingText =
                    if (message != null) {
                        {
                            Text(
                                stringResource(message),
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            )
                        }
                    } else {
                        null
                    },
                colors = readableOutlinedTextFieldColors(),
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                singleLine = true,
                enabled = !saving,
                isError = message != null,
                modifier = Modifier.fillMaxWidth().testTag("fool_nick_replacement"),
            )
        },
        confirmButton = {
            TextButton(
                colors = readableTextButtonColors(),
                enabled = replacement != null && !saving,
                onClick = {
                    if (replacement != null && !saving) {
                        saving = true
                        error = null
                        scope.launch {
                            try {
                                if (onRename(replacement)) onDismiss() else error = R.string.fool_rename_conflict
                            } catch (_: IOException) {
                                error = R.string.fool_rename_failed
                            } finally {
                                saving = false
                            }
                        }
                    }
                },
                modifier = Modifier.testTag("fool_nick_save"),
            ) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = {
            TextButton(
                colors = readableTextButtonColors(),
                enabled = !saving,
                onClick = onDismiss,
                modifier = Modifier.testTag("fool_nick_cancel"),
            ) { Text(stringResource(R.string.action_cancel)) }
        },
        modifier = Modifier.semantics { testTagsAsResourceId = true },
    )
}

internal fun foolVisibilityLabel(mode: FoolsMode): Int =
    when (mode) {
        FoolsMode.DIMMED -> R.string.settings_fools_dimmed
        FoolsMode.BLUR -> R.string.settings_fools_blur
        FoolsMode.COLLAPSE -> R.string.settings_fools_collapse
        FoolsMode.HIDE -> R.string.settings_fools_hide
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FoolSettingsSheet(
    nick: String,
    globalMode: FoolsMode,
    preferences: FoolPreferences,
    onChange: ((FoolPreferences) -> FoolPreferences) -> Unit,
    onDismiss: () -> Unit,
    networkName: String? = null,
    accountScoped: Boolean = networkName != null,
) {
    ModalBottomSheet(
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface,
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        modifier = Modifier.testTag("fool_settings_sheet"),
    ) {
        SheetSystemBars()
        LazyColumn(Modifier.fillMaxWidth().testTag("fool_settings_options")) {
            item { Box(Modifier.padding(horizontal = 12.dp)) { SectionHeader(stringResource(R.string.fool_settings_title, nick)) } }
            item { Box(Modifier.padding(horizontal = 12.dp)) { SectionHeader(stringResource(R.string.fool_visibility)) } }
            item {
                Column(Modifier.padding(16.dp)) {
                    if (networkName != null) {
                        Text(stringResource(R.string.new_sheet_network_selected, networkName))
                    } else if (!accountScoped) {
                        Text(stringResource(R.string.settings_fool_person_scope))
                    }
                    io.github.trevarj.motd.ui.components
                        .FoolVisibilityExample(preferences.visibility ?: globalMode)
                }
            }
            item {
                Column(Modifier.selectableGroup()) {
                    RadioRow(
                        label = stringResource(R.string.fool_visibility_inherit, stringResource(foolVisibilityLabel(globalMode))),
                        selected = preferences.visibility == null,
                        enabled = true,
                        onClick = { onChange { it.copy(visibility = null) } },
                        modifier = Modifier.testTag("fool_visibility_inherit"),
                    )
                    for (mode in FoolsMode.entries) {
                        RadioRow(
                            label = stringResource(foolVisibilityLabel(mode)),
                            selected = preferences.visibility == mode,
                            enabled = true,
                            onClick = { onChange { it.copy(visibility = mode) } },
                            modifier = Modifier.testTag("fool_visibility_${mode.name.lowercase()}"),
                        )
                    }
                }
            }
            item {
                SwitchRow(
                    title = stringResource(R.string.fool_notify_mentions),
                    subtitle = "",
                    checked = preferences.notifyMentions,
                    onCheckedChange = { checked -> onChange { it.copy(notifyMentions = checked) } },
                    modifier = Modifier.testTag("fool_notify_mentions"),
                )
            }
            item {
                SwitchRow(
                    title = stringResource(R.string.fool_notify_direct_messages),
                    subtitle = "",
                    checked = preferences.notifyDirectMessages,
                    onCheckedChange = { checked -> onChange { it.copy(notifyDirectMessages = checked) } },
                    modifier = Modifier.testTag("fool_notify_direct_messages"),
                )
            }
            item {
                Text(
                    stringResource(R.string.fool_settings_help),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
    }
}

@Preview
@Composable
private fun ManageNicksFriendsPreview() {
    MotdTheme {
        ManageNicksContent(
            state =
                ManageNicksUiState(
                    kind = NickListKind.FRIENDS,
                    nicks = listOf("alice", "bob"),
                ),
            onBack = {},
            onAdd = {},
            onRemove = {},
            onSetColor = { _, _ -> },
            onUpdateFoolPreferences = { _, _ -> },
            onRenameFool = { _, _ -> false },
            onRemoveFoolAccount = { _, _ -> },
            onUpdateFoolAccount = { _, _, _ -> },
        )
    }
}

@Preview
@Composable
private fun ManageNicksColorsPreview() {
    MotdTheme {
        ManageNicksContent(
            state =
                ManageNicksUiState(
                    kind = NickListKind.COLORS,
                    nicks = listOf("alice", "carol"),
                    overrides = mapOf("alice" to 210, "carol" to 90),
                ),
            onBack = {},
            onAdd = {},
            onRemove = {},
            onSetColor = { _, _ -> },
            onUpdateFoolPreferences = { _, _ -> },
            onRenameFool = { _, _ -> false },
            onRemoveFoolAccount = { _, _ -> },
            onUpdateFoolAccount = { _, _, _ -> },
        )
    }
}

@Preview
@Composable
private fun ManageNicksEmptyPreview() {
    MotdTheme {
        ManageNicksContent(
            state = ManageNicksUiState(kind = NickListKind.FOOLS),
            onBack = {},
            onAdd = {},
            onRemove = {},
            onSetColor = { _, _ -> },
            onUpdateFoolPreferences = { _, _ -> },
            onRenameFool = { _, _ -> false },
            onRemoveFoolAccount = { _, _ -> },
            onUpdateFoolAccount = { _, _, _ -> },
        )
    }
}
