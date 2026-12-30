package io.github.trevarj.motd.ui.chatlist

import io.github.trevarj.motd.data.db.BufferType
import io.github.trevarj.motd.data.db.ChatFolderEntity
import io.github.trevarj.motd.data.db.ChatListRow
import io.github.trevarj.motd.data.db.FolderIconKind
import io.github.trevarj.motd.data.db.IgnoredAutoGroupPatternEntity
import io.github.trevarj.motd.data.prefs.BuiltInChatView
import io.github.trevarj.motd.data.prefs.ChatViewActivity
import io.github.trevarj.motd.data.prefs.ChatViewRules
import io.github.trevarj.motd.data.prefs.FolderDisplayMode
import io.github.trevarj.motd.data.prefs.FoolPreferences
import io.github.trevarj.motd.data.prefs.MentionsPlacement
import io.github.trevarj.motd.data.repo.FolderIconRef
import io.github.trevarj.motd.irc.proto.IrcIdentityRules
import io.github.trevarj.motd.service.isUnreadChat
import io.github.trevarj.motd.ui.components.matchedChannelDevicon
import io.github.trevarj.motd.ui.nav.ChatKeyboardAction
import io.github.trevarj.motd.ui.nav.target
import java.util.Locale

/** Visible folder rollup. Expanded headers intentionally render only name/count. */
data class ChatFolderSummary(
    val visibleCount: Int,
    val previewText: String?,
    val previewSender: String?,
    val previewTime: Long?,
    val unreadCount: Int,
    val mentionCount: Int,
    val unreadIncomplete: Boolean,
    val mentionIncomplete: Boolean,
    val advertisedActivity: Boolean,
    val historyIncomplete: Boolean,
)

data class PresentedChatFolder(
    val folder: ChatFolderEntity,
    val children: List<ChatListRow>,
    val summary: ChatFolderSummary,
    val temporarilyExpanded: Boolean,
) {
    val expanded: Boolean get() = folder.expanded || temporarilyExpanded
}

data class FolderChatListPresentation(
    val rows: List<ChatListRow>,
    val pinned: List<ChatListRow>,
    val folders: List<PresentedChatFolder>,
    val remaining: ChatListSections,
    val anchored: List<ChatListRow> = emptyList(),
)

/** Resolve the same visible tab even when the phone's list pane isn't composed. */
internal class ChatFolderScope(
    state: ChatListState,
    selectedFolderId: Long?,
    scoped: ScopedChatRows? = null,
) {
    private val active = scoped?.active ?: state.rows
    val tabs = if (state.folderDisplayMode == FolderDisplayMode.TABS) presentFolderTabs(active, state.folders) else emptyList()
    val allRows = folderAllRows(active, state.showFolderChatsInAll)
    val activityAsTab = state.mentionsEnabled && state.mentionsPlacement == MentionsPlacement.FOLDER_TAB
    val showAllTab =
        state.dickordEnabled || activityAsTab || allRows.isNotEmpty() || (scoped?.archived ?: state.archivedRows).isNotEmpty() ||
            (scoped?.invitations ?: state.invitations).any(ChatListInvitation::actionable) || tabs.isEmpty()
    val folderId =
        selectedFolderId?.takeIf { id -> tabs.any { it.folder.id == id } }
            ?: tabs
                .firstOrNull()
                ?.folder
                ?.id
                ?.takeUnless { showAllTab }
    val rows =
        when {
            state.folderDisplayMode != FolderDisplayMode.TABS -> active
            folderId == null -> allRows
            else -> active.filter { it.folderId == folderId }
        }
}

internal fun ChatListViewModel.keyboardTarget(
    action: ChatKeyboardAction,
    current: Long?,
): Long? =
    state.value.keyboardTarget(
        action,
        current,
        folderSelection.value,
        foolsExpansion.value,
        chatViewLocale,
    )

internal fun ChatListState.keyboardTarget(
    action: ChatKeyboardAction,
    current: Long?,
    selectedFolderId: Long?,
    foolsExpanded: Boolean,
    locale: Locale = Locale.getDefault(),
): Long? {
    if (loading) return null
    val scope = ChatFolderScope(this, selectedFolderId)
    val rules = views.activeRules
    val unreadCursor = current.takeIf { rules.activity == ChatViewActivity.UNREAD }
    val presentation =
        presentChatFolders(
            scope.rows,
            if (folderDisplayMode == FolderDisplayMode.INLINE) folders else emptyList(),
            friends,
            fools,
            current,
            foolAccounts,
            rules,
            locale,
            botOverrides = views.saved.botOverrides,
            navigationCursor = unreadCursor,
            drawerOrder = if (rules.groupBy.byNetwork) drawerOrderIds(drawerRows) else emptyList(),
        )
    return action.target(presentation.navigationRows(foolsExpanded, unreadCursor), current)
}

internal fun FolderChatListPresentation.navigationRows(
    foolsExpanded: Boolean,
    unreadCursor: Long? = null,
): List<ChatListRow> =
    buildList {
        addAll(anchored)
        addAll(pinned)
        folders.forEach { folder ->
            if (folder.temporarilyExpanded && unreadCursor != null) {
                val anchor = folder.children.first { it.bufferId == unreadCursor }
                if (isUnreadChat(anchor)) addAll(folder.children) else add(anchor)
            } else if (folder.expanded) {
                addAll(folder.children)
            }
        }
        addAll(remaining.friends)
        addAll(remaining.regular)
        if (foolsExpanded) addAll(remaining.fools)
    }

fun presentChatFolders(
    rows: List<ChatListRow>,
    folders: List<ChatFolderEntity>,
    friends: Set<String>,
    fools: Set<String>,
    activeBufferId: Long? = null,
    foolAccounts: Map<Long, Map<String, FoolPreferences>> = emptyMap(),
    rules: ChatViewRules = BuiltInChatView.ALL.rules,
    locale: Locale = Locale.getDefault(),
    botOverrides: Map<Long, Boolean> = emptyMap(),
    navigationCursor: Long? = null,
    drawerOrder: List<Long> = emptyList(),
): FolderChatListPresentation {
    val matching = if (rules.restrictsMembership) rows.filter { it.bufferId == navigationCursor || rules.matches(it, botOverrides) } else rows
    val anchored = matching.filter { it.anchorOrder != null }.sortedWith(compareBy<ChatListRow> { it.anchorOrder }.thenBy { it.bufferId })
    val pinned = matching.filter { it.pinned && it.anchorOrder == null }
    val unpinned = matching.filter { !it.pinned && it.anchorOrder == null }
    val folderRows = unpinned.filter { it.folderId != null }.groupBy(ChatListRow::folderId)
    val presented =
        folders.mapNotNull { folder ->
            val children = folderRows[folder.id].orEmpty()
            if (children.isEmpty()) return@mapNotNull null
            PresentedChatFolder(
                folder = folder,
                children = rules.order.orderRows(children, locale),
                summary = summarizeFolder(children),
                temporarilyExpanded = !folder.expanded && children.any { it.bufferId == activeBufferId },
            )
        }
    val knownFolderIds = folders.mapTo(mutableSetOf(), ChatFolderEntity::id)
    val remaining = unpinned.filter { it.folderId == null || it.folderId !in knownFolderIds }
    return FolderChatListPresentation(matching, pinned, presented, sectionChatList(remaining, friends, fools, foolAccounts, rules, locale, drawerOrder), anchored)
}

internal fun folderAllRows(
    rows: List<ChatListRow>,
    includeFolderChats: Boolean,
): List<ChatListRow> = if (includeFolderChats) rows else rows.filter { it.folderId == null }

/** Non-empty tabs from already-scoped active rows. Raw assignments, pins, and stored order survive. */
fun presentFolderTabs(
    rows: List<ChatListRow>,
    folders: List<ChatFolderEntity>,
): List<PresentedChatFolder> {
    val byFolder = rows.filter { it.folderId != null }.groupBy(ChatListRow::folderId)
    return folders.mapNotNull { folder ->
        val children = byFolder[folder.id].orEmpty()
        if (children.isEmpty()) null else PresentedChatFolder(folder, children, summarizeFolder(children), temporarilyExpanded = false)
    }
}

fun summarizeFolder(rows: List<ChatListRow>): ChatFolderSummary {
    val latest = rows.maxWithOrNull(compareBy<ChatListRow> { it.previewTime ?: Long.MIN_VALUE }.thenBy(ChatListRow::bufferId))
    val badges = ChatBadgeTotals()
    var historyIncomplete = false
    for (row in rows) {
        badges.add(row)
        if (!row.muted && row.eligibleMentionIncomplete) historyIncomplete = true
    }
    return ChatFolderSummary(
        visibleCount = rows.size,
        previewText = latest?.lastMessageText,
        previewSender = latest?.lastMessageSender?.takeIf(String::isNotBlank),
        previewTime = latest?.previewTime,
        unreadCount = badges.unread,
        mentionCount = badges.mentions,
        unreadIncomplete = badges.unreadIncomplete,
        mentionIncomplete = badges.mentionsIncomplete,
        advertisedActivity = badges.unread == 0 && badges.mentions == 0 && badges.advertisedUnread,
        historyIncomplete = badges.unreadIncomplete || historyIncomplete,
    )
}

/** Drop selections hidden by a collapse while preserving selections elsewhere. */
fun pruneCollapsedFolderSelection(
    selectedIds: Collection<Long>,
    folder: PresentedChatFolder,
): List<Long> = if (folder.expanded) selectedIds.toList() else selectedIds.filterNot { id -> folder.children.any { it.bufferId == id } }

fun folderColorSeed(name: String): Int = name.fold(0x811c9dc5.toInt()) { hash, char -> (hash xor char.code) * 0x01000193 }

fun canApproveAutoGroup(
    destinationFolderId: Long?,
    checkedCount: Int,
): Boolean = checkedCount >= if (destinationFolderId == null) 2 else 1

data class AutoGroupProposal(
    val networkId: Long,
    val normalizedPrefix: String,
    val matchedPrefix: String,
    val suggestedName: String,
    val icon: FolderIconRef,
    val chats: List<ChatListRow>,
)

/** Deterministic, flat, boundary-prefix grouping. Input order remains chat activity order. */
fun autoGroupProposals(
    rows: List<ChatListRow>,
    ignored: Collection<IgnoredAutoGroupPatternEntity> = emptyList(),
    networkId: Long? = null,
): List<AutoGroupProposal> {
    val ignoredKeys = ignored.mapTo(mutableSetOf()) { it.networkId to it.normalizedPrefix }
    val candidates =
        rows
            .asSequence()
            .filter { it.type == BufferType.CHANNEL && !it.archived && it.folderId == null }
            .filter { networkId == null || it.networkId == networkId }
            .groupBy(ChatListRow::networkId)
            .flatMap { (id, networkRows) -> proposalsForNetwork(id, networkRows, ignoredKeys) }
    return candidates.sortedWith(compareBy<AutoGroupProposal> { it.networkId }.thenBy { it.normalizedPrefix })
}

private fun proposalsForNetwork(
    networkId: Long,
    rows: List<ChatListRow>,
    ignored: Set<Pair<Long, String>>,
): List<AutoGroupProposal> {
    if (rows.size < 2) return emptyList()
    val names =
        rows.associateWith { row ->
            val rules = IrcIdentityRules.from(row.caseMapping, row.chanTypes)
            rules.normalize(row.displayName.dropWhile { it in rules.chanTypes })
        }
    val prefixes =
        names.values.flatMap(::boundaryPrefixes).distinct().mapNotNull { prefix ->
            val terminal = prefix.substringAfterLastBoundary()
            if (terminal.length < 4 || networkId to prefix in ignored) return@mapNotNull null
            val members = rows.filter { boundaryPrefixMatch(names.getValue(it), prefix) }
            members.takeIf { it.size >= 2 }?.let { prefix to it }
        }
    val deepest =
        prefixes
            .groupBy { (_, members) -> members.map(ChatListRow::bufferId).toSet() }
            .values
            .map { equivalent -> equivalent.maxBy { it.first.length } }
            .sortedWith(compareByDescending<Pair<String, List<ChatListRow>>> { it.first.count(::isBoundary) }.thenByDescending { it.first.length })
    val used = mutableSetOf<Long>()
    return deepest.mapNotNull { (prefix, members) ->
        if (members.any { it.bufferId in used }) return@mapNotNull null
        used += members.map(ChatListRow::bufferId)
        val mark = matchedChannelDevicon(prefix)
        AutoGroupProposal(
            networkId = networkId,
            normalizedPrefix = prefix,
            matchedPrefix = prefix,
            suggestedName = prefix.substringAfterLastBoundary(),
            icon = mark?.let { FolderIconRef(FolderIconKind.DEVICON, it.markName) } ?: FolderIconRef(),
            chats = members,
        )
    }
}

private fun boundaryPrefixes(name: String): List<String> =
    buildList {
        name.forEachIndexed { index, char ->
            if (isBoundary(char) && index > 0) add(name.substring(0, index).trimEnd(::isBoundary))
        }
        if (name.isNotBlank()) add(name.trimEnd(::isBoundary))
    }.filter(String::isNotBlank)

private fun boundaryPrefixMatch(
    name: String,
    prefix: String,
): Boolean = name == prefix || name.startsWith(prefix) && name.getOrNull(prefix.length)?.let(::isBoundary) == true

private fun String.substringAfterLastBoundary(): String = substring(lastIndexOfAny(charArrayOf('.', '-', '_', '/', ':', '+')) + 1)

private fun isBoundary(char: Char): Boolean = !char.isLetterOrDigit()
