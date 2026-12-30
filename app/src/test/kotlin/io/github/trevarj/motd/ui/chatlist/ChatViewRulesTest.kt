package io.github.trevarj.motd.ui.chatlist

import io.github.trevarj.motd.data.db.BufferType
import io.github.trevarj.motd.data.db.ChatListRow
import io.github.trevarj.motd.data.db.ChatListSend
import io.github.trevarj.motd.data.db.ComposerDelivery
import io.github.trevarj.motd.data.prefs.BuiltInChatView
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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class ChatViewRulesTest {
    private val channel =
        ChatListRow(
            bufferId = 1,
            networkId = 1,
            networkName = "Libera",
            displayName = "#general",
            type = BufferType.CHANNEL,
            pinned = false,
            muted = false,
            lastMessageText = null,
            lastMessageSender = null,
            lastMessageTime = null,
            unreadCount = 0,
            mentionCount = 0,
        )
    private val dm = channel.copy(bufferId = 2, networkId = 2, networkName = "OFTC", type = BufferType.QUERY, displayName = "Alex")

    @Test
    fun `type filters apply regardless of existing network archive folder or manual placement`() {
        val anchor = channel.copy(anchorOrder = 0, pinned = true, folderId = 7)
        val archived = dm.copy(archived = true, pinned = true, folderId = 8)
        val rows = listOf(anchor, archived)
        assertEquals(rows, rows.filter(BuiltInChatView.ALL.rules::matches))
        assertEquals(listOf(archived), rows.filter(BuiltInChatView.DMS_ONLY.rules::matches))
        assertEquals(listOf(anchor), rows.filter(BuiltInChatView.CHANNELS_ONLY.rules::matches))
        assertTrue(BuiltInChatView.DMS_ONLY.rules.restrictsMembership)
        assertFalse(BuiltInChatView.DMS_FIRST.rules.restrictsMembership)
        assertFalse(ChatViewRules(groupBy = ChatViewGrouping.CHAT_TYPE, order = ChatViewOrder.NAME).restrictsMembership)
    }

    @Test
    fun `bot guesses require exact ASCII service nicks in queries`() {
        val bots = BuiltInChatView.BOTS.rules
        assertTrue(bots.restrictsMembership)
        for (nick in listOf("nIcKsErV", "ChanServ", "MEMOSERV", "BotServ", "HostServ", "OperServ", "HelpServ", "BouncerServ", "GroupServ")) {
            assertTrue(nick, bots.matches(dm.copy(displayName = nick)))
        }
        for (nick in listOf("WeatherBot", "NickServ_", "myChanServ", "NıckServ", "Nickſerv", "BotServ ")) {
            assertFalse(nick, bots.matches(dm.copy(displayName = nick, peerAccount = "NickServ")))
        }
        assertFalse(bots.matches(channel.copy(displayName = "NickServ")))
        assertFalse(bots.matches(dm.copy(type = BufferType.SERVER, displayName = "NickServ")))
    }

    @Test
    fun `room overrides add and exclude bots without reclassifying other networks or channels`() {
        val bots = BuiltInChatView.BOTS.rules
        val service = dm.copy(bufferId = 3, displayName = "NickServ")
        val overrides = mapOf(dm.bufferId to true, service.bufferId to false, channel.bufferId to true)
        assertTrue(bots.matches(dm, overrides))
        assertFalse(bots.matches(dm.copy(bufferId = 4, networkId = 1), overrides))
        assertFalse(bots.matches(service, overrides))
        assertTrue(bots.matches(service.copy(bufferId = 5, networkId = 1), overrides))
        assertFalse(bots.matches(channel, overrides))
        assertTrue(BuiltInChatView.DMS_ONLY.rules.matches(service, overrides))
        val unreadBots = bots.copy(activity = ChatViewActivity.UNREAD)
        assertFalse(unreadBots.matches(dm, overrides))
        assertTrue(unreadBots.matches(dm.copy(unreadCount = 1), overrides))
    }

    @Test
    fun `excluding bot chats keeps channels and honors both kinds of query overrides before filtering unread DMs`() {
        val exclude = ChatViewRules(bots = ChatViewBots.EXCLUDE)
        val room = channel.copy(lastMessageSender = "NickServ")
        val service = dm.copy(bufferId = 3, displayName = "nIcKsErV", unreadCount = 1)
        val manual = dm.copy(bufferId = 4, displayName = "build-helper", unreadCount = 1)
        val rows = listOf(room, dm, service, manual)
        assertTrue(exclude.restrictsMembership)
        assertEquals(listOf(room, dm, manual), rows.filter(exclude::matches))
        val overrides = mapOf(room.bufferId to true, service.bufferId to false, manual.bufferId to true)
        assertEquals(listOf(room, dm, service), rows.filter { exclude.matches(it, overrides) })
        val unreadDms = exclude.copy(type = ChatViewType.DMS, activity = ChatViewActivity.UNREAD)
        assertEquals(listOf(service), rows.filter { unreadDms.matches(it, overrides) })
        val unreadBots = unreadDms.copy(bots = ChatViewBots.ONLY)
        assertEquals(listOf(manual), rows.filter { unreadBots.matches(it, overrides) })
    }

    @Test
    fun `attention keeps eligible muted mentions but unread excludes muted chats`() {
        val plain = channel.copy(unreadCount = 3)
        val mention = channel.copy(bufferId = 3, muted = true, unreadCount = 1, mentionCount = 1, mentionCountIncomplete = true)
        val unread = dm.copy(unreadCount = 1, unreadCountIncomplete = true)
        val muted = dm.copy(bufferId = 4, unreadCount = 1, mentionCount = 1, muted = true)
        val rows =
            listOf(
                plain,
                unread,
                mention,
                muted,
                channel.copy(bufferId = 5, mentionCountIncomplete = true),
                dm.copy(bufferId = 6, unreadCountIncomplete = true),
                dm.copy(bufferId = 7, advertisedUnread = true),
                channel.copy(bufferId = 8, type = BufferType.SERVER, unreadCount = 2, mentionCount = 1),
                dm.copy(bufferId = 9, muted = true, unreadCount = 1),
            )
        assertEquals(listOf(unread, mention, muted), rows.filter(BuiltInChatView.NEEDS_ATTENTION.rules::matches))
        assertEquals(listOf(plain, unread), rows.filter(BuiltInChatView.UNREAD.rules::matches))
        assertEquals(listOf(mention, muted), rows.filter(ChatViewRules(activity = ChatViewActivity.MENTIONS)::matches))
        val triage = ChatViewRules(type = ChatViewType.CHANNELS, activity = ChatViewActivity.MENTIONS, mute = ChatViewMute.MUTED)
        assertEquals(listOf(mention), rows.filter(triage::matches))
        assertTrue(rows.none(triage.copy(mute = ChatViewMute.UNMUTED)::matches))
    }

    @Test
    fun `drafts and unresolved sends are independent of unread mentions and ordering`() {
        val queued = ChatListSend(5, 10, ComposerDelivery.QUEUED)
        val waiting = channel.copy(pendingSend = queued)
        val draft = dm.copy(hasDraft = true)
        val uncertain = dm.copy(bufferId = 3, pendingSend = queued.copy(delivery = ComposerDelivery.UNCERTAIN))
        val blocked = channel.copy(bufferId = 4, muted = true, pendingSend = queued.copy(delivery = ComposerDelivery.BLOCKED), hasDraft = true)
        val rejected = channel.copy(bufferId = 5, pendingSend = queued.copy(delivery = null))
        val rows = listOf(waiting, draft, uncertain, blocked, rejected)
        val order = BuiltInChatView.ALL.rules.order
        assertSame(rows, order.orderRows(rows, Locale.ROOT))
        assertEquals(listOf(draft, blocked), rows.filter(BuiltInChatView.DRAFTS.rules::matches))
        assertEquals(listOf(uncertain, blocked, rejected), rows.filter(BuiltInChatView.NEEDS_SENDING_ATTENTION.rules::matches))
        assertTrue(rows.none(BuiltInChatView.NEEDS_ATTENTION.rules::matches))
        assertTrue(rows.none(BuiltInChatView.UNREAD.rules::matches))
    }

    @Test
    fun `priority uses the displayed tier even when an anchor retains its pin`() {
        val both = channel.copy(pinned = true, anchorOrder = 0, folderId = 7)
        val anchored = dm.copy(anchorOrder = 1)
        val pinned = channel.copy(bufferId = 3, pinned = true)
        val ordinary = dm.copy(bufferId = 4, folderId = 8)
        val rows = listOf(both, anchored, pinned, ordinary)
        val pins = ChatViewRules(priority = ChatViewPriority.PINNED)
        val anchors = ChatViewRules(priority = ChatViewPriority.ANCHORED)
        assertEquals(listOf(pinned), rows.filter(pins::matches))
        assertEquals(listOf(both, anchored), rows.filter(anchors::matches))
        assertEquals(listOf(ordinary), rows.filter(ChatViewRules(priority = ChatViewPriority.NEITHER)::matches))
        assertEquals(listOf(both), rows.filter(anchors.copy(folder = ChatViewFolder.IN_FOLDER)::matches))
        assertEquals(listOf(pinned), rows.filter(pins.copy(folder = ChatViewFolder.NO_FOLDER)::matches))
    }

    @Test
    fun `voice uses the displayed standalone preview and not later activity or mixed text`() {
        val voice = "[voice 0:14 audio/ogg] https://files.example/voice.ogg"
        val rules = ChatViewRules(latest = ChatViewLatest.VOICE)
        assertTrue(rules.restrictsMembership)
        assertTrue(rules.matches(channel.copy(lastMessageText = voice, previewTime = 10, lastMessageTime = 20)))
        assertFalse(rules.matches(dm.copy(lastMessageText = "Listen $voice")))
        assertFalse(rules.matches(dm.copy(lastMessageText = "https://files.example/voice.ogg")))
        assertFalse(rules.matches(dm))
    }

    @Test
    fun `ordering promotes categories stably and recent preserves the actual input list`() {
        val muted = channel.copy(muted = true, mentionCount = 2, unreadCount = 2)
        val advertised = dm.copy(advertisedUnread = true)
        val unread = channel.copy(bufferId = 3, unreadCount = 1)
        val loud = dm.copy(bufferId = 4, unreadCount = 50, mentionCount = 9)
        val rows = listOf(muted, advertised, unread, loud)
        val allOrder = BuiltInChatView.ALL.rules.order
        val dmsFirstOrder = BuiltInChatView.DMS_FIRST.rules.order
        assertSame(rows, allOrder.orderRows(rows, Locale.ROOT))
        assertEquals(listOf(advertised, loud, muted, unread), dmsFirstOrder.orderRows(rows, Locale.ROOT))
        assertEquals(listOf(unread, loud, muted, advertised), ChatViewOrder.UNREAD_FIRST.orderRows(rows, Locale.ROOT))
        assertEquals(listOf(muted, loud, advertised, unread), ChatViewOrder.MENTIONS_FIRST.orderRows(rows, Locale.ROOT))
        val grouped = ChatViewGrouping.CHAT_TYPE
        assertEquals(listOf(advertised, loud, muted, unread), ChatViewOrder.RECENT.orderRows(rows, Locale.ROOT, grouped))
        assertEquals(listOf(loud, advertised, unread, muted), ChatViewOrder.UNREAD_FIRST.orderRows(rows, Locale.ROOT, grouped))
        assertEquals(listOf(muted, unread, advertised, loud), ChatViewOrder.CHANNELS_FIRST.orderRows(rows, Locale.ROOT, grouped))
    }

    @Test
    fun `name order follows the requested locale with deterministic network and identity ties`() {
        val zoe = dm.copy(displayName = "Zoe")
        val ake = dm.copy(bufferId = 3, displayName = "Åke")
        val otherNetwork = ake.copy(bufferId = 5, networkId = 1, networkName = "Libera")
        val sameName = ake.copy(bufferId = 4)
        val rows = listOf(sameName, zoe, ake, otherNetwork)
        assertEquals(listOf(otherNetwork, ake, sameName, zoe), ChatViewOrder.NAME.orderRows(rows, Locale.ENGLISH))
        assertEquals(listOf(zoe, otherNetwork, ake, sameName), ChatViewOrder.NAME.orderRows(rows, Locale.forLanguageTag("sv-SE")))
    }
}
