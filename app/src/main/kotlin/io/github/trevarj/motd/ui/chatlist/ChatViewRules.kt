package io.github.trevarj.motd.ui.chatlist

import io.github.trevarj.motd.data.db.BufferType
import io.github.trevarj.motd.data.db.ChatListRow
import io.github.trevarj.motd.data.isServiceBotNick
import io.github.trevarj.motd.data.prefs.ChatViewActivity
import io.github.trevarj.motd.data.prefs.ChatViewBots
import io.github.trevarj.motd.data.prefs.ChatViewFolder
import io.github.trevarj.motd.data.prefs.ChatViewLatest
import io.github.trevarj.motd.data.prefs.ChatViewMute
import io.github.trevarj.motd.data.prefs.ChatViewOrder
import io.github.trevarj.motd.data.prefs.ChatViewPriority
import io.github.trevarj.motd.data.prefs.ChatViewRules
import io.github.trevarj.motd.data.prefs.ChatViewType
import io.github.trevarj.motd.service.isUnreadChat
import java.text.Collator
import java.util.Locale

internal val ChatViewRules.restrictsMembership: Boolean
    get() =
        type != ChatViewType.ALL || bots != ChatViewBots.INCLUDE || activity != ChatViewActivity.ANY || mute != ChatViewMute.ANY ||
            priority != ChatViewPriority.ANY || folder != ChatViewFolder.ANY || latest != ChatViewLatest.ANY

internal val ChatListRow.eligibleMentionCount: Int get() = if (type == BufferType.SERVER) 0 else mentionCount
internal val ChatListRow.eligibleMentionIncomplete: Boolean get() = type != BufferType.SERVER && mentionCountIncomplete

private fun hasMentions(row: ChatListRow): Boolean = row.eligibleMentionCount > 0

internal fun isBotChat(
    row: ChatListRow,
    botOverrides: Map<Long, Boolean>,
): Boolean = row.type == BufferType.QUERY && (botOverrides[row.bufferId] ?: isServiceBotNick(row.displayName))

internal fun ChatViewRules.matches(
    row: ChatListRow,
    botOverrides: Map<Long, Boolean> = emptyMap(),
): Boolean {
    if (type == ChatViewType.DMS && row.type != BufferType.QUERY) return false
    if (type == ChatViewType.CHANNELS && row.type != BufferType.CHANNEL) return false
    when (bots) {
        ChatViewBots.INCLUDE -> Unit
        ChatViewBots.EXCLUDE -> if (isBotChat(row, botOverrides)) return false
        ChatViewBots.ONLY -> if (!isBotChat(row, botOverrides)) return false
    }
    if (mute == ChatViewMute.UNMUTED && row.muted) return false
    if (mute == ChatViewMute.MUTED && !row.muted) return false
    if (folder == ChatViewFolder.IN_FOLDER && row.folderId == null) return false
    if (folder == ChatViewFolder.NO_FOLDER && row.folderId != null) return false
    when (priority) {
        ChatViewPriority.ANY -> Unit
        ChatViewPriority.ANCHORED -> if (row.anchorOrder == null) return false
        ChatViewPriority.PINNED -> if (!row.pinned || row.anchorOrder != null) return false
        ChatViewPriority.NEITHER -> if (row.anchorOrder != null || row.pinned) return false
    }
    val active =
        when (activity) {
            ChatViewActivity.ANY -> {
                true
            }

            ChatViewActivity.UNREAD -> {
                isUnreadChat(row)
            }

            ChatViewActivity.MENTIONS -> {
                hasMentions(row)
            }

            ChatViewActivity.NEEDS_SENDING_ATTENTION -> {
                row.type != BufferType.SERVER && row.pendingSend?.needsAttention == true
            }

            ChatViewActivity.DRAFTS -> {
                row.type != BufferType.SERVER && row.hasDraft
            }

            ChatViewActivity.NEEDS_ATTENTION -> {
                hasMentions(row) || (row.type == BufferType.QUERY && isUnreadChat(row))
            }
        }
    return active && (latest == ChatViewLatest.ANY || chatListMessagePreview(row.lastMessageText) is ChatListMessagePreview.Voice)
}

private val dmsFirst = compareByDescending<ChatListRow> { it.type == BufferType.QUERY }
private val channelsFirst = compareByDescending<ChatListRow> { it.type == BufferType.CHANNEL }
private val unreadFirst = compareByDescending<ChatListRow>(::isUnreadChat)
private val mentionsFirst = compareByDescending<ChatListRow>(::hasMentions)

internal fun ChatViewRules.orderRows(
    rows: List<ChatListRow>,
    locale: Locale,
): List<ChatListRow> {
    if (rows.size < 2) return rows
    val comparator =
        when (order) {
            ChatViewOrder.RECENT -> {
                return if (groupByType) rows.sortedWith(dmsFirst) else rows
            }

            ChatViewOrder.DMS_FIRST -> {
                return rows.sortedWith(dmsFirst)
            }

            ChatViewOrder.CHANNELS_FIRST -> {
                return rows.sortedWith(channelsFirst)
            }

            ChatViewOrder.UNREAD_FIRST -> {
                unreadFirst
            }

            ChatViewOrder.MENTIONS_FIRST -> {
                mentionsFirst
            }

            ChatViewOrder.NAME -> {
                val collator = Collator.getInstance(locale)
                compareBy(collator) { row: ChatListRow -> row.displayName }
                    .thenBy(collator) { it.networkName }
                    .thenBy { it.bufferId }
            }
        }
    return rows.sortedWith(if (groupByType) dmsFirst.then(comparator) else comparator)
}
