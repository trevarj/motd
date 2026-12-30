package io.github.trevarj.motd.ui.chatlist

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDefaults
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import io.github.trevarj.motd.R
import io.github.trevarj.motd.data.db.ChatListRow
import io.github.trevarj.motd.data.db.NetworkRole
import io.github.trevarj.motd.data.prefs.BuiltInChatView
import io.github.trevarj.motd.data.prefs.CHAT_VIEW_NAME_LIMIT
import io.github.trevarj.motd.data.prefs.ChatViewActivity
import io.github.trevarj.motd.data.prefs.ChatViewBots
import io.github.trevarj.motd.data.prefs.ChatViewFolder
import io.github.trevarj.motd.data.prefs.ChatViewGrouping
import io.github.trevarj.motd.data.prefs.ChatViewLatest
import io.github.trevarj.motd.data.prefs.ChatViewMute
import io.github.trevarj.motd.data.prefs.ChatViewOrder
import io.github.trevarj.motd.data.prefs.ChatViewPriority
import io.github.trevarj.motd.data.prefs.ChatViewRules
import io.github.trevarj.motd.data.prefs.ChatViewType
import io.github.trevarj.motd.data.prefs.ChatViewsState
import io.github.trevarj.motd.data.prefs.SavedChatView
import io.github.trevarj.motd.data.prefs.isValidChatViewName
import io.github.trevarj.motd.ui.components.EmojiSnackbarHost
import io.github.trevarj.motd.ui.theme.SheetSystemBars
import io.github.trevarj.motd.ui.theme.UiDropdownTrailingIcon
import io.github.trevarj.motd.ui.theme.readableForeground
import io.github.trevarj.motd.ui.theme.readableTextButtonColors
import io.github.trevarj.motd.ui.theme.revealOnChange
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.util.Locale
import java.util.UUID
import io.github.trevarj.motd.ui.components.EffectDropdownMenu as DropdownMenu
import io.github.trevarj.motd.ui.components.EffectModalBottomSheet as ModalBottomSheet
import io.github.trevarj.motd.ui.components.EmojiOutlinedTextField as OutlinedTextField
import io.github.trevarj.motd.ui.components.EmojiText as Text
import io.github.trevarj.motd.ui.theme.UiIcon as Icon

@get:StringRes
private val BuiltInChatView.label: Int
    get() =
        when (this) {
            BuiltInChatView.ALL -> R.string.chatlist_views_all
            BuiltInChatView.DMS_FIRST -> R.string.chatlist_views_dms_first
            BuiltInChatView.DMS_ONLY -> R.string.chatlist_views_dms_only
            BuiltInChatView.CHANNELS_ONLY -> R.string.chatlist_views_channels_only
            BuiltInChatView.UNREAD -> R.string.chatlist_views_unread
            BuiltInChatView.NEEDS_ATTENTION -> R.string.chatlist_views_attention
            BuiltInChatView.BOTS -> R.string.chatlist_views_bots
            BuiltInChatView.NEEDS_SENDING_ATTENTION -> R.string.chatlist_views_sending_attention
            BuiltInChatView.DRAFTS -> R.string.chatlist_views_drafts
        }

@Composable
internal fun chatViewDisplayName(
    state: ChatViewsState,
    id: String,
): String {
    val preset = BuiltInChatView.entries.firstOrNull { it.id == id }
    if (preset != null) return stringResource(preset.label)
    return state.custom.firstOrNull { it.id == id }?.name ?: stringResource(BuiltInChatView.ALL.label)
}

private val nameBreaks = Regex("[\\p{Cc}\\u2028\\u2029]+")

private fun String.boundedViewName(limit: Int = CHAT_VIEW_NAME_LIMIT): String {
    val clipped = take(limit).dropLastWhile(Char::isHighSurrogate)
    return if (isValidChatViewName(clipped)) clipped else clipped.replace(nameBreaks, " ")
}

private fun SavedChatView.forRestore(
    presets: List<SavedChatView>,
    custom: List<SavedChatView>,
): SavedChatView {
    fun taken(candidate: String): Boolean = presets.any { it.name.equals(candidate, ignoreCase = true) } || custom.any { it.name.equals(candidate, ignoreCase = true) }

    if (!taken(name)) return this
    var number = 2
    var candidate: String
    do {
        val suffix = " (${number++})"
        candidate = name.boundedViewName(CHAT_VIEW_NAME_LIMIT - suffix.length).trimEnd() + suffix
    } while (taken(candidate))
    return copy(name = candidate)
}

@Stable
private class ViewDraft(
    val editingId: String? = null,
    name: String = "",
    rules: ChatViewRules = BuiltInChatView.ALL.rules,
    networkId: Long? = null,
) {
    var networkId by mutableStateOf(networkId)
    var name by mutableStateOf(name.boundedViewName())
        private set
    var rules by mutableStateOf(rules)

    fun rename(value: String) {
        name = value.boundedViewName()
    }

    companion object {
        val Saver =
            listSaver<ViewDraft?, Any?>(
                save = { draft ->
                    if (draft == null) {
                        emptyList()
                    } else {
                        with(draft.rules) { listOf(draft.editingId, draft.name, type, activity, order, mute, priority, folder, latest, groupBy, draft.networkId, bots) }
                    }
                },
                restore = {
                    ViewDraft(
                        it[0] as String?,
                        it[1] as String,
                        ChatViewRules(
                            type = it[2] as ChatViewType,
                            bots = it.getOrNull(11) as? ChatViewBots ?: ChatViewBots.INCLUDE,
                            activity = it[3] as ChatViewActivity,
                            order = it[4] as ChatViewOrder,
                            mute = it[5] as ChatViewMute,
                            priority = it[6] as ChatViewPriority,
                            folder = it[7] as ChatViewFolder,
                            latest = it[8] as ChatViewLatest,
                            groupBy = it[9] as? ChatViewGrouping ?: if (it[9] == true) ChatViewGrouping.CHAT_TYPE else ChatViewGrouping.NONE,
                        ),
                        it.getOrNull(10) as Long?,
                    )
                },
            )
    }
}

private class ViewScopes(
    private val list: ChatListState,
    private val selectedFolderId: Long?,
    private val current: ChatFolderScope,
) {
    private val others = mutableMapOf<Long?, ChatFolderScope>()

    operator fun get(networkId: Long?): ChatFolderScope {
        if (networkId == list.selectedNetworkId) return current
        return others.getOrPut(networkId) {
            val scoped = list.source.project(networkId, list.networks, list.dickordEnabled)
            ChatFolderScope(list, selectedFolderId, scoped)
        }
    }
}

@Composable
private fun ChatFolderScope.folderName(): String = tabs.firstOrNull { it.folder.id == folderId }?.folder?.displayName ?: stringResource(R.string.folders_all)

@Composable
internal fun DrawerRow.scopeName(): String = if (duplicateName) stringResource(R.string.chatlist_views_network_with_id, name, networkId.toString()) else name

@Composable
private fun networkName(
    networks: List<DrawerRow>,
    id: Long?,
): String =
    if (id == null) {
        stringResource(R.string.chatlist_views_networks)
    } else {
        networks.firstOrNull { it.networkId == id }?.scopeName() ?: stringResource(R.string.chatlist_views_network_unavailable)
    }

@Composable
internal fun chatViewsMenuLabel(list: ChatListState): String {
    val session = list.views
    val title = stringResource(R.string.chatlist_views_title)
    if (session.atDefault) return title
    val name = chatViewDisplayName(session.saved, session.activeId)
    val context =
        if (session.networkId == session.saved.networkFor(session.activeId)) {
            name
        } else {
            stringResource(R.string.chatlist_views_scope_pair, name, networkName(list.drawerRows, session.networkId))
        }
    return stringResource(R.string.chatlist_views_scope_pair, title, context)
}

private typealias PreviewRows = (List<ChatListRow>, ChatViewRules, Locale) -> List<ChatListRow>

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChatViewsSheet(
    list: ChatListState,
    selectedFolderId: Long?,
    folderScope: ChatFolderScope,
    previewRows: PreviewRows,
    onSelectNetwork: (Long?) -> Unit,
    onUpdate: UpdateViews,
    onDismiss: () -> Unit,
) {
    val session = list.views
    val state = session.saved
    val resources = LocalResources.current
    val presets =
        remember(state.builtIns, LocalConfiguration.current) {
            state.builtIns.map { SavedChatView(it.id, resources.getString(it.label), it.rules) }
        }
    val scopes = remember(list, selectedFolderId, folderScope) { ViewScopes(list, selectedFolderId, folderScope) }
    var managing by rememberSaveable { mutableStateOf(false) }
    var draft by rememberSaveable(stateSaver = ViewDraft.Saver) { mutableStateOf<ViewDraft?>(null) }
    val editing = draft
    val picking = editing == null && !managing
    val pickerScroll = rememberScrollState()
    val managerScroll = rememberScrollState()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    fun back() {
        if (draft != null) draft = null else managing = false
    }

    fun delete(view: SavedChatView) {
        onUpdate { it.delete(view.id) }
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val result = snackbar.showSnackbar(resources.getString(R.string.chatlist_views_deleted), resources.getString(R.string.chatlist_archive_undo), duration = SnackbarDuration.Long)
            if (result == SnackbarResult.ActionPerformed) {
                onUpdate { latest -> latest.restore(view.forRestore(presets, latest.saved.custom), session) }
            }
        }
    }

    fun setDefault(view: SavedChatView) {
        onUpdate { it.setDefault(view.id) }
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(resources.getString(R.string.chatlist_views_default_set, view.name))
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        sheetGesturesEnabled = picking,
        dragHandle = if (picking) ({ BottomSheetDefaults.DragHandle() }) else null,
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.semantics { testTagsAsResourceId = true }.testTag("chatlist_views_sheet"),
    ) {
        SheetSystemBars()
        BackHandler(enabled = !picking, onBack = ::back)
        val page =
            when {
                editing != null -> R.string.chatlist_views_edit
                managing -> R.string.chatlist_views_manage
                else -> R.string.chatlist_views_title
            }
        Column(
            Modifier
                .fillMaxWidth()
                .imePadding()
                .padding(start = 16.dp, end = 16.dp, top = if (picking) 0.dp else 12.dp, bottom = 12.dp)
                .revealOnChange(page),
        ) {
            when {
                editing != null -> {
                    ViewEditor(editing, presets, state.custom, scopes[editing.networkId], state.botOverrides, previewRows, list.drawerRows, ::back) { view, use ->
                        onUpdate { latest ->
                            val updated = latest.withSaved(latest.saved.saveView(view, editing.editingId != null))
                            if (use) updated.select(view.id) else updated
                        }
                        draft = null
                        if (use) onDismiss()
                    }
                }

                managing -> {
                    ManageViews(session, presets, list.drawerRows, managerScroll, onUpdate, ::back, { draft = it }, ::delete, ::setDefault)
                }

                else -> {
                    ViewPicker(
                        session,
                        presets,
                        scopes,
                        list.drawerRows,
                        onSelectNetwork,
                        pickerScroll,
                        onManage = { managing = true },
                        onCreate = { draft = ViewDraft(networkId = session.networkId) },
                        onSelect = { id ->
                            if (id != session.activeId) onUpdate { it.choose(id) }
                            onDismiss()
                        },
                    )
                }
            }
            EmojiSnackbarHost(snackbar) { data ->
                Snackbar(
                    modifier = Modifier.padding(top = 8.dp),
                    action =
                        data.visuals.actionLabel?.let { label ->
                            {
                                TextButton(
                                    onClick = data::performAction,
                                    colors = readableTextButtonColors(SnackbarDefaults.color, ButtonDefaults.textButtonColors(contentColor = SnackbarDefaults.actionColor)),
                                    modifier = Modifier.testTag("chatlist_views_undo"),
                                ) { Text(label) }
                            }
                        },
                ) { Text(data.visuals.message) }
            }
        }
    }
}

private fun ChatViewsState.saveView(
    view: SavedChatView,
    editing: Boolean,
): ChatViewsState {
    if (custom.any { it.id != view.id && it.name.equals(view.name, ignoreCase = true) }) return this
    val updated =
        if (editing) {
            val index = custom.indexOfFirst { it.id == view.id }
            if (index < 0) return this
            custom.toMutableList().apply { set(index, view) }
        } else {
            custom + view
        }
    return copy(custom = updated)
}

@Composable
private fun viewAccent(): Color {
    val scheme = MaterialTheme.colorScheme
    return scheme.readableForeground(scheme.primary, scheme.surfaceContainerLow)
}

@Composable
private fun ViewHeader(
    @StringRes title: Int,
    onBack: (() -> Unit)? = null,
    action: @Composable () -> Unit = {},
) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("chatlist_views_back")) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back))
            }
        }
        Text(stringResource(title), style = MaterialTheme.typography.titleLarge, color = viewAccent(), modifier = Modifier.weight(1f).padding(start = 8.dp).semantics { heading() })
        action()
    }
}

@Composable
private fun SectionLabel(
    @StringRes title: Int,
    modifier: Modifier = Modifier,
) {
    Text(stringResource(title), style = MaterialTheme.typography.titleSmall, color = viewAccent(), modifier = modifier.padding(horizontal = 12.dp, vertical = 8.dp).semantics { heading() })
}

@Composable
private fun ColumnScope.ViewPicker(
    session: ChatViewSession,
    presets: List<SavedChatView>,
    scopes: ViewScopes,
    networks: List<DrawerRow>,
    onSelectNetwork: (Long?) -> Unit,
    scroll: ScrollState,
    onManage: () -> Unit,
    onCreate: () -> Unit,
    onSelect: (String) -> Unit,
) {
    ViewHeader(R.string.chatlist_views_title) {
        TextButton(onClick = onManage, colors = readableTextButtonColors(), modifier = Modifier.testTag("chatlist_views_manage")) {
            Text(stringResource(R.string.chatlist_views_manage))
        }
    }
    val locale = LocalLocale.current.platformLocale
    val numbers = remember(locale) { NumberFormat.getIntegerInstance(locale) }
    Column(Modifier.weight(1f, fill = false).verticalScroll(scroll)) {
        Column(Modifier.padding(horizontal = 8.dp)) {
            NetworkMenu(networks, session.networkId, onSelectNetwork)
            Text(stringResource(R.string.chatlist_views_scope, scopes[session.networkId].folderName()), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 12.dp))
        }
        Column(Modifier.selectableGroup()) {
            presets.forEach { view -> ViewChoice(view, session, scopes, networks, numbers, onSelect) }
            if (session.saved.custom.isNotEmpty()) {
                SectionLabel(R.string.chatlist_views_custom)
                session.saved.custom.forEach { view -> key(view.id) { ViewChoice(view, session, scopes, networks, numbers, onSelect) } }
            }
        }
        TextButton(onClick = onCreate, colors = readableTextButtonColors(), modifier = Modifier.heightIn(min = 48.dp).testTag("chatlist_views_create")) {
            Icon(Icons.Filled.Add, null)
            Text(stringResource(R.string.chatlist_views_create), modifier = Modifier.padding(start = 12.dp))
        }
    }
}

@Composable
private fun rememberMatchCount(
    rows: List<ChatListRow>,
    rules: ChatViewRules,
    botOverrides: Map<Long, Boolean>,
): Int =
    remember(rows, rules, botOverrides) {
        if (rules.restrictsMembership) rows.count { rules.matches(it, botOverrides) } else rows.size
    }

@Composable
private fun ViewChoice(
    view: SavedChatView,
    session: ChatViewSession,
    scopes: ViewScopes,
    networks: List<DrawerRow>,
    numbers: NumberFormat,
    onSelect: (String) -> Unit,
) {
    val active = view.id == session.activeId
    val networkId = session.choiceNetwork(view.id)
    val rows = scopes[networkId].rows
    val count = rememberMatchCount(rows, view.rules, session.saved.botOverrides)
    val matches = pluralStringResource(R.plurals.chatlist_views_matches, count, count)
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(MaterialTheme.shapes.medium)
                .background(if (active) scheme.secondaryContainer else Color.Transparent)
                .testTag("chatlist_view_${view.id}")
                .selectable(active, role = Role.RadioButton, onClick = { onSelect(view.id) })
                .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        RadioButton(selected = active, onClick = null)
        Column(Modifier.weight(1f)) {
            Text(view.name, color = if (active) scheme.onSecondaryContainer else scheme.onSurface, style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content))
            if (networkId != null || view.networkId != null) {
                Text(networkName(networks, networkId), color = if (active) scheme.onSecondaryContainer else scheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
        }
        if (view.id == session.saved.defaultId) DefaultBadge(view.id)
        Text(
            numbers.format(count),
            style = MaterialTheme.typography.labelLarge,
            color = if (active) scheme.onSecondaryContainer else scheme.onSurfaceVariant,
            modifier = Modifier.clearAndSetSemantics { contentDescription = matches },
        )
    }
}

@Composable
private fun DefaultBadge(id: String) {
    val scheme = MaterialTheme.colorScheme
    Text(
        stringResource(R.string.chatlist_views_default_badge),
        style = MaterialTheme.typography.labelSmall,
        color = scheme.onPrimaryContainer,
        modifier = Modifier.testTag("chatlist_views_default_$id").background(scheme.primaryContainer, MaterialTheme.shapes.small).padding(horizontal = 6.dp, vertical = 3.dp),
    )
}

@Composable
private fun ColumnScope.ViewEditor(
    draft: ViewDraft,
    presets: List<SavedChatView>,
    custom: List<SavedChatView>,
    folderScope: ChatFolderScope,
    botOverrides: Map<Long, Boolean>,
    previewRows: PreviewRows,
    networks: List<DrawerRow>,
    onBack: () -> Unit,
    onSave: (SavedChatView, Boolean) -> Unit,
) {
    val name = draft.name.trim()
    val valid = isValidChatViewName(name)
    val taken = valid && (presets.any { it.name.equals(name, ignoreCase = true) } || custom.any { it.id != draft.editingId && it.name.equals(name, ignoreCase = true) })
    val canSave = valid && !taken && (draft.editingId == null || custom.any { it.id == draft.editingId })
    val error =
        when {
            taken -> stringResource(R.string.chatlist_views_name_taken)
            !valid && draft.name.isNotEmpty() -> stringResource(R.string.chatlist_views_name_invalid, CHAT_VIEW_NAME_LIMIT)
            else -> null
        }
    val rules = draft.rules
    val locale = LocalLocale.current.platformLocale
    val rows = folderScope.rows
    val scopeLabel = stringResource(R.string.chatlist_views_scope_pair, networkName(networks, draft.networkId), folderScope.folderName())
    val count = rememberMatchCount(rows, rules, botOverrides)
    val preview = remember(previewRows, rows, rules, locale, botOverrides) { previewRows(rows, rules, locale).take(3) }
    val previewReveal = Modifier.revealOnChange(remember(rules, draft.networkId) { rules to draft.networkId })
    val focus = LocalFocusManager.current

    fun save(use: Boolean) {
        focus.clearFocus()
        onSave(SavedChatView(draft.editingId ?: UUID.randomUUID().toString(), name, rules, draft.networkId), use)
    }

    ViewHeader(if (draft.editingId == null) R.string.chatlist_views_create else R.string.chatlist_views_edit, onBack) {
        TextButton(
            onClick = {
                draft.networkId = null
                draft.rules = BuiltInChatView.ALL.rules
            },
            enabled = draft.networkId != null || rules != BuiltInChatView.ALL.rules,
            colors = readableTextButtonColors(),
            modifier = Modifier.testTag("chatlist_views_reset"),
        ) { Text(stringResource(R.string.action_reset)) }
    }
    Column(
        Modifier
            .fillMaxWidth()
            .weight(1f, fill = false)
            .testTag("chatlist_views_editor")
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 8.dp, vertical = 8.dp),
    ) {
        OutlinedTextField(
            value = draft.name,
            onValueChange = draft::rename,
            label = { Text(stringResource(R.string.chatlist_views_name)) },
            singleLine = true,
            isError = error != null,
            supportingText = if (error == null) null else ({ Text(error) }),
            modifier = Modifier.fillMaxWidth().testTag("chatlist_views_name"),
        )
        NetworkMenu(networks, draft.networkId) { draft.networkId = it }
        ViewRuleFields(rules) { draft.rules = it }
        Column(
            Modifier
                .fillMaxWidth()
                .padding(top = 8.dp)
                .testTag("chatlist_views_preview")
                .then(previewReveal)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.shapes.medium)
                .padding(12.dp),
        ) {
            Text(stringResource(R.string.chatlist_views_scope, scopeLabel), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            preview.forEach { row ->
                Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(row.displayName, style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Content), modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(row.networkName, style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Content), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f), textAlign = TextAlign.End, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
    HorizontalDivider()
    Text(
        pluralStringResource(R.plurals.chatlist_views_matches, count, count),
        style = MaterialTheme.typography.labelLarge,
        color = viewAccent(),
        modifier = previewReveal.padding(start = 8.dp, top = 8.dp, bottom = 4.dp).testTag("chatlist_views_match_count").semantics { liveRegion = LiveRegionMode.Polite },
    )
    val padding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(
            onClick = { save(false) },
            enabled = canSave,
            colors = readableTextButtonColors(colors = ButtonDefaults.outlinedButtonColors()),
            contentPadding = padding,
            modifier = Modifier.weight(0.38f).heightIn(min = 48.dp).testTag("chatlist_views_save"),
        ) { Text(stringResource(R.string.action_save), textAlign = TextAlign.Center) }
        Button(onClick = { save(true) }, enabled = canSave, contentPadding = padding, modifier = Modifier.weight(0.62f).heightIn(min = 48.dp).testTag("chatlist_views_save_use")) {
            Text(stringResource(R.string.chatlist_views_save_use), textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun ViewRuleFields(
    rules: ChatViewRules,
    onChange: (ChatViewRules) -> Unit,
) {
    var expanded by rememberSaveable {
        mutableStateOf(rules.mute != ChatViewMute.ANY || rules.priority != ChatViewPriority.ANY || rules.folder != ChatViewFolder.ANY || rules.latest != ChatViewLatest.ANY)
    }
    val focus = LocalFocusManager.current
    RuleMenu("type", R.string.network_activity_show, rules.type, ChatViewType.entries, ChatViewType::label, enabled = { it != ChatViewType.CHANNELS || rules.bots != ChatViewBots.ONLY }) {
        onChange(rules.copy(type = it))
    }
    RuleMenu("bots", R.string.chatlist_views_bot_chats, rules.bots, ChatViewBots.entries, ChatViewBots::label, enabled = { it != ChatViewBots.ONLY || rules.type != ChatViewType.CHANNELS }) {
        onChange(rules.copy(bots = it))
    }
    if (rules.bots == ChatViewBots.ONLY) {
        Text(stringResource(R.string.chatlist_views_bots_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    RuleMenu("activity", R.string.activity_title, rules.activity, ChatViewActivity.entries, ChatViewActivity::label, enabled = { it != ChatViewActivity.UNREAD || rules.mute != ChatViewMute.MUTED }) {
        onChange(rules.copy(activity = it))
    }
    RuleMenu("order", R.string.chatlist_views_order, rules.order, ChatViewOrder.entries, ChatViewOrder::label) { onChange(rules.copy(order = it)) }
    RuleMenu("group", R.string.chatlist_views_group, rules.groupBy, ChatViewGrouping.entries, ChatViewGrouping::label) { onChange(rules.copy(groupBy = it)) }
    HorizontalDivider()
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("chatlist_views_more_filters")
                .semantics {
                    if (expanded) {
                        collapse {
                            expanded = false
                            true
                        }
                    } else {
                        expand {
                            expanded = true
                            true
                        }
                    }
                }.clickable(role = Role.Button) {
                    focus.clearFocus()
                    expanded = !expanded
                },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.chatlist_views_more_filters), color = viewAccent(), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        Icon(if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown, null, tint = viewAccent())
    }
    if (!expanded) return
    RuleMenu("mute", R.string.chatlist_views_mute, rules.mute, ChatViewMute.entries, ChatViewMute::label, enabled = { it != ChatViewMute.MUTED || rules.activity != ChatViewActivity.UNREAD }) {
        onChange(rules.copy(mute = it))
    }
    if (rules.activity == ChatViewActivity.UNREAD || rules.mute == ChatViewMute.MUTED) {
        Text(stringResource(R.string.chatlist_views_unread_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    RuleMenu("priority", R.string.chatlist_views_priority, rules.priority, ChatViewPriority.entries, ChatViewPriority::label) { onChange(rules.copy(priority = it)) }
    RuleMenu("folder", R.string.gesture_icon_folder, rules.folder, ChatViewFolder.entries, ChatViewFolder::label) { onChange(rules.copy(folder = it)) }
    RuleMenu("latest", R.string.chatlist_views_latest, rules.latest, ChatViewLatest.entries, ChatViewLatest::label) { onChange(rules.copy(latest = it)) }
}

@Composable
private fun <T : Enum<T>> RuleMenu(
    field: String,
    @StringRes title: Int,
    value: T,
    choices: List<T>,
    label: (T) -> Int,
    enabled: (T) -> Boolean = { true },
    onSelect: (T) -> Unit,
) {
    ChoiceMenu(field, title, value, choices, { stringResource(label(it)) }, { it.name.lowercase(Locale.ROOT) }, enabled, onSelect = onSelect)
}

@Composable
private fun NetworkMenu(
    networks: List<DrawerRow>,
    value: Long?,
    onSelect: (Long?) -> Unit,
) {
    val byId = remember(networks) { networks.associateBy(DrawerRow::networkId) }
    val choices = remember(networks) { networks.mapTo(mutableListOf<Long?>(null)) { it.networkId } }
    ChoiceMenu(
        field = "network",
        title = R.string.chatlist_views_network_scope,
        value = value,
        choices = choices,
        label = { networkName(networks, it) },
        tag = { it?.toString() ?: "all" },
        depth = { byId[it]?.depth ?: 0 },
        optionLabel = { id ->
            val row = byId[id]
            when (row?.role) {
                NetworkRole.BOUNCER_ROOT -> stringResource(R.string.chatlist_views_scope_pair, row.scopeName(), stringResource(R.string.drawer_bouncer_icon))
                NetworkRole.BOUNCER_CHILD -> stringResource(R.string.settings_network_via_suffix, row.scopeName(), byId.getValue(checkNotNull(row.parentId)).scopeName())
                NetworkRole.DIRECT -> row.scopeName()
                null -> stringResource(R.string.chatlist_views_networks)
            }
        },
        onSelect = onSelect,
    )
}

@Composable
private fun <T> ChoiceMenu(
    field: String,
    @StringRes title: Int,
    value: T,
    choices: List<T>,
    label: @Composable (T) -> String,
    tag: (T) -> String,
    enabled: (T) -> Boolean = { true },
    depth: (T) -> Int = { 0 },
    optionLabel: @Composable (T) -> String = label,
    onSelect: (T) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("chatlist_views_$field")
                .clickable(role = Role.Button) {
                    focus.clearFocus()
                    open = true
                }.padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(stringResource(title), modifier = Modifier.weight(0.42f))
            Text(label(value), modifier = Modifier.weight(0.58f).revealOnChange(value), textAlign = TextAlign.End, color = viewAccent(), style = MaterialTheme.typography.titleSmall)
            UiDropdownTrailingIcon(open)
        }
        DropdownMenu(open, { open = false }, modifier = Modifier.semantics { testTagsAsResourceId = true }.selectableGroup()) {
            choices.forEach { option ->
                val current = option == value
                val available = enabled(option)
                DropdownMenuItem(
                    text = { Text(optionLabel(option)) },
                    leadingIcon = { RadioButton(selected = current, enabled = available, onClick = null, modifier = Modifier.padding(start = (16 * depth(option)).dp)) },
                    enabled = available,
                    onClick = {
                        open = false
                        onSelect(option)
                    },
                    modifier =
                        Modifier.testTag("chatlist_views_${field}_${tag(option)}").semantics {
                            role = Role.RadioButton
                            selected = current
                        },
                )
            }
        }
    }
}

private fun ChatViewType.label(): Int =
    when (this) {
        ChatViewType.ALL -> R.string.chatlist_views_all
        ChatViewType.DMS -> R.string.dickord_dms
        ChatViewType.CHANNELS -> R.string.bouncer_tab_channels
    }

private fun ChatViewBots.label(): Int =
    when (this) {
        ChatViewBots.INCLUDE -> R.string.chatlist_views_bots_include
        ChatViewBots.EXCLUDE -> R.string.chatlist_views_bots_exclude
        ChatViewBots.ONLY -> R.string.chatlist_views_bots_only
    }

private fun ChatViewActivity.label(): Int =
    when (this) {
        ChatViewActivity.ANY -> R.string.chatlist_views_any
        ChatViewActivity.UNREAD -> R.string.chatlist_unread
        ChatViewActivity.MENTIONS -> R.string.activity_filter_mentions
        ChatViewActivity.NEEDS_ATTENTION -> R.string.chatlist_views_attention
        ChatViewActivity.NEEDS_SENDING_ATTENTION -> R.string.chatlist_views_sending_attention
        ChatViewActivity.DRAFTS -> R.string.chatlist_views_drafts
    }

private fun ChatViewOrder.label(): Int =
    when (this) {
        ChatViewOrder.RECENT -> R.string.chatlist_recent
        ChatViewOrder.DMS_FIRST -> R.string.chatlist_views_dms_first
        ChatViewOrder.CHANNELS_FIRST -> R.string.chatlist_views_channels_first
        ChatViewOrder.UNREAD_FIRST -> R.string.chatlist_views_unread_first
        ChatViewOrder.MENTIONS_FIRST -> R.string.chatlist_views_mentions_first
        ChatViewOrder.NAME -> R.string.channel_list_sort_name
    }

private fun ChatViewGrouping.label(): Int =
    when (this) {
        ChatViewGrouping.NONE -> R.string.chatlist_views_group_none
        ChatViewGrouping.CHAT_TYPE -> R.string.chatlist_views_group_type
        ChatViewGrouping.NETWORK -> R.string.new_sheet_network
        ChatViewGrouping.NETWORK_THEN_CHAT_TYPE -> R.string.chatlist_views_group_network_type
    }

private fun ChatViewMute.label(): Int =
    when (this) {
        ChatViewMute.ANY -> R.string.chatlist_views_any
        ChatViewMute.UNMUTED -> R.string.chatlist_views_unmuted
        ChatViewMute.MUTED -> R.string.chatlist_views_muted
    }

private fun ChatViewPriority.label(): Int =
    when (this) {
        ChatViewPriority.ANY -> R.string.chatlist_views_any
        ChatViewPriority.ANCHORED -> R.string.chatlist_views_anchored
        ChatViewPriority.PINNED -> R.string.chatlist_pinned
        ChatViewPriority.NEITHER -> R.string.chatlist_views_neither
    }

private fun ChatViewFolder.label(): Int =
    when (this) {
        ChatViewFolder.ANY -> R.string.chatlist_views_any
        ChatViewFolder.IN_FOLDER -> R.string.chatlist_views_in_folder
        ChatViewFolder.NO_FOLDER -> R.string.folders_none
    }

private fun ChatViewLatest.label(): Int =
    when (this) {
        ChatViewLatest.ANY -> R.string.chatlist_views_any
        ChatViewLatest.VOICE -> R.string.settings_chat_sounds_voice
    }

@Composable
private fun ColumnScope.ManageViews(
    session: ChatViewSession,
    presets: List<SavedChatView>,
    networks: List<DrawerRow>,
    scroll: ScrollState,
    onUpdate: UpdateViews,
    onBack: () -> Unit,
    onDraft: (ViewDraft) -> Unit,
    onDelete: (SavedChatView) -> Unit,
    onSetDefault: (SavedChatView) -> Unit,
) {
    val state = session.saved

    fun pin(
        id: String,
        pinned: Boolean,
    ) {
        onUpdate { it.setPinned(id, pinned) }
    }
    ViewHeader(R.string.chatlist_views_manage_title, onBack)
    Column(Modifier.weight(1f, fill = false).verticalScroll(scroll)) {
        if (state.pinnedIds.isNotEmpty()) {
            val pinned =
                remember(state.pinnedIds, presets, state.custom) {
                    val custom = state.custom.associateBy(SavedChatView::id)
                    state.pinnedIds.map { id -> custom[id] ?: presets.first { it.id == id } }
                }
            SectionLabel(R.string.chatlist_views_pinned_tabs)
            ManageGroup(pinned, session, networks, ViewGroup.PINNED, onDraft, onDelete, onSetDefault, ::pin) { id, delta ->
                onUpdate { latest -> latest.withSaved(latest.saved.copy(pinnedIds = latest.saved.pinnedIds.move(id, delta, 0) { it })) }
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            SectionLabel(R.string.chatlist_views_built_in, Modifier.weight(1f))
            TextButton(
                onClick = { onUpdate { it.withSaved(it.saved.copy(builtIns = BuiltInChatView.entries)) } },
                enabled = state.builtIns != BuiltInChatView.entries,
                colors = readableTextButtonColors(),
                modifier = Modifier.testTag("chatlist_views_reset_order"),
            ) { Text(stringResource(R.string.chatlist_views_reset_order)) }
        }
        ManageGroup(presets, session, networks, ViewGroup.BUILT_IN, onDraft, onDelete, onSetDefault, ::pin) { id, delta ->
            onUpdate { latest -> latest.withSaved(latest.saved.copy(builtIns = latest.saved.builtIns.move(id, delta, 1, BuiltInChatView::id))) }
        }
        if (state.custom.isNotEmpty()) {
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SectionLabel(R.string.chatlist_views_custom)
            ManageGroup(state.custom, session, networks, ViewGroup.CUSTOM, onDraft, onDelete, onSetDefault, ::pin) { id, delta ->
                onUpdate { latest -> latest.withSaved(latest.saved.copy(custom = latest.saved.custom.move(id, delta, 0, SavedChatView::id))) }
            }
        }
    }
}

private fun <T> List<T>.move(
    id: String,
    delta: Int,
    first: Int,
    key: (T) -> String,
): List<T> {
    val from = indexOfFirst { key(it) == id }
    if (from < first) return this
    val to = (from + delta).coerceIn(first, lastIndex)
    if (from == to) return this
    return toMutableList().apply { add(to, removeAt(from)) }
}

private enum class ViewGroup(
    val tag: String = "chatlist_views",
) {
    PINNED("chatlist_views_pinned"),
    BUILT_IN,
    CUSTOM,
}

@Composable
private fun ManageGroup(
    views: List<SavedChatView>,
    session: ChatViewSession,
    networks: List<DrawerRow>,
    group: ViewGroup,
    onDraft: (ViewDraft) -> Unit,
    onDelete: (SavedChatView) -> Unit,
    onSetDefault: (SavedChatView) -> Unit,
    onPin: (String, Boolean) -> Unit,
    onMove: (String, Int) -> Unit,
) {
    val first = if (group == ViewGroup.BUILT_IN) 1 else 0
    val heights = remember { mutableMapOf<String, Int>() }
    var display by remember(views) { mutableStateOf(views) }
    val move by rememberUpdatedState(onMove)
    val upLabel = stringResource(R.string.folders_move_up)
    val downLabel = stringResource(R.string.folders_move_down)
    display.forEachIndexed { index, view ->
        key(view.id) {
            val movable = index >= first
            val up: (() -> Unit)? = if (index > first) ({ move(view.id, -1) }) else null
            val down: (() -> Unit)? = if (movable && index < display.lastIndex) ({ move(view.id, 1) }) else null
            var dragging by remember { mutableStateOf(false) }
            var offset by remember { mutableFloatStateOf(0f) }
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .onSizeChanged { heights[view.id] = it.height }
                        .zIndex(if (dragging) 1f else 0f)
                        .graphicsLayer { translationY = offset }
                        .background(if (dragging) MaterialTheme.colorScheme.surfaceContainerHighest else Color.Transparent, MaterialTheme.shapes.medium),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (up != null || down != null) {
                    val label = stringResource(R.string.chatlist_views_reorder, view.name)
                    Box(
                        modifier =
                            Modifier
                                .size(48.dp)
                                .testTag("${group.tag}_handle_${view.id}")
                                .semantics {
                                    contentDescription = label
                                    customActions =
                                        buildList {
                                            if (up != null) {
                                                add(
                                                    CustomAccessibilityAction(upLabel) {
                                                        up()
                                                        true
                                                    },
                                                )
                                            }
                                            if (down != null) {
                                                add(
                                                    CustomAccessibilityAction(downLabel) {
                                                        down()
                                                        true
                                                    },
                                                )
                                            }
                                        }
                                }.pointerInput(views, view.id) {
                                    var origin = 0
                                    var target = 0
                                    detectVerticalDragGestures(
                                        onDragStart = {
                                            origin = display.indexOf(view)
                                            target = origin
                                            dragging = true
                                        },
                                        onDragCancel = {
                                            dragging = false
                                            offset = 0f
                                            display = views
                                        },
                                        onDragEnd = {
                                            dragging = false
                                            offset = 0f
                                            if (target != origin) move(view.id, target - origin)
                                        },
                                    ) { change, amount ->
                                        change.consume()
                                        offset += amount
                                        val step = if (amount > 0) 1 else -1
                                        while (target + step in first..display.lastIndex) {
                                            val height = heights[display[target + step].id] ?: break
                                            if (offset * step <= height / 2f) break
                                            display = display.move(view.id, step, first, SavedChatView::id)
                                            offset -= height * step
                                            target += step
                                        }
                                        if (target == first && offset < 0f || target == display.lastIndex && offset > 0f) offset = 0f
                                    }
                                },
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Filled.DragHandle, null) }
                } else {
                    Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                        if (!movable) Icon(Icons.Outlined.Lock, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                val active = view.id == session.activeId
                val default = view.id == session.saved.defaultId
                Column(Modifier.weight(1f).padding(vertical = 8.dp).semantics(mergeDescendants = true) { selected = active }) {
                    Text(view.name, style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content))
                    if (view.networkId != null) Text(networkName(networks, view.networkId), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
                if (default && group != ViewGroup.PINNED) DefaultBadge(view.id)
                if (active) Icon(Icons.Filled.Check, null, tint = viewAccent())
                ViewActions(view, group, up, down, onDraft, onDelete, if (default) null else onSetDefault, view.id in session.saved.pinnedIds, onPin)
            }
        }
    }
}

@Composable
private fun ViewActions(
    view: SavedChatView,
    group: ViewGroup,
    up: (() -> Unit)?,
    down: (() -> Unit)?,
    onDraft: (ViewDraft) -> Unit,
    onDelete: (SavedChatView) -> Unit,
    onSetDefault: ((SavedChatView) -> Unit)?,
    pinned: Boolean,
    onPin: (String, Boolean) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val resources = LocalResources.current
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.testTag("${group.tag}_more_${view.id}")) {
            Icon(Icons.Filled.MoreVert, stringResource(R.string.chatlist_views_actions, view.name))
        }
        DropdownMenu(open, { open = false }, modifier = Modifier.semantics { testTagsAsResourceId = true }) {
            @Composable
            fun ViewAction(
                @StringRes label: Int,
                tag: String,
                perform: () -> Unit,
            ) {
                DropdownMenuItem(
                    text = { Text(stringResource(label)) },
                    modifier = Modifier.testTag("chatlist_views_$tag"),
                    onClick = {
                        open = false
                        perform()
                    },
                )
            }
            if (pinned) {
                ViewAction(R.string.chatlist_unpin, "unpin") { onPin(view.id, false) }
            } else {
                ViewAction(R.string.chatlist_views_pin_tab, "pin") { onPin(view.id, true) }
            }
            if (group != ViewGroup.PINNED) {
                if (onSetDefault != null) ViewAction(R.string.chatlist_views_set_default, "set_default") { onSetDefault(view) }
                if (group == ViewGroup.CUSTOM) ViewAction(R.string.action_edit, "edit") { onDraft(ViewDraft(view.id, view.name, view.rules, view.networkId)) }
                ViewAction(R.string.chatlist_views_duplicate, "duplicate") { onDraft(ViewDraft(name = resources.getString(R.string.chatlist_views_copy, view.name), rules = view.rules, networkId = view.networkId)) }
            }
            if (up != null) ViewAction(R.string.folders_move_up, "up", up)
            if (down != null) ViewAction(R.string.folders_move_down, "down", down)
            if (group == ViewGroup.CUSTOM) ViewAction(R.string.action_delete, "delete") { onDelete(view) }
        }
    }
}
