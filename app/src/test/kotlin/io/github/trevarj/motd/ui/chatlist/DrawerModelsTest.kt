package io.github.trevarj.motd.ui.chatlist

import io.github.trevarj.motd.data.db.BufferType
import io.github.trevarj.motd.data.db.ChatListRow
import io.github.trevarj.motd.data.db.NetworkEntity
import io.github.trevarj.motd.data.db.NetworkRole
import io.github.trevarj.motd.irc.event.IrcClientState
import io.github.trevarj.motd.service.unreadBufferIds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DrawerModelsTest {
    private fun net(
        id: Long,
        name: String = "net$id",
        role: NetworkRole = NetworkRole.DIRECT,
        parentId: Long? = null,
        iconUrl: String? = null,
    ) = NetworkEntity(
        id = id,
        name = name,
        role = role,
        parentId = parentId,
        host = "h",
        port = 6697,
        nick = "me",
        username = "me",
        realname = "Me",
        serverIconUrl = iconUrl,
    )

    private fun row(
        id: Long,
        networkId: Long,
        muted: Boolean = false,
        unread: Int = 0,
        mentions: Int = 0,
        type: BufferType = BufferType.CHANNEL,
    ) = ChatListRow(
        bufferId = id,
        networkId = networkId,
        networkName = "net",
        displayName = "#c$id",
        type = type,
        pinned = false,
        muted = muted,
        lastMessageText = null,
        lastMessageSender = null,
        lastMessageTime = null,
        unreadCount = unread,
        mentionCount = mentions,
    )

    @Test
    fun `absent state maps to Disconnected and nick null`() {
        val rows = buildDrawerRows(listOf(net(1)), emptyList(), emptyMap())
        assertEquals(1, rows.size)
        assertEquals(IrcClientState.Disconnected, rows[0].state)
        assertNull(rows[0].nick)
    }

    @Test
    fun `ready state exposes nick`() {
        val states = mapOf(1L to IrcClientState.Ready("neo", emptySet(), emptyMap()))
        val rows = buildDrawerRows(listOf(net(1)), emptyList(), states)
        assertEquals("neo", rows[0].nick)
    }

    @Test
    fun `server icon is carried into drawer rows`() {
        val icon = "https://example.org/icon-{size}.png"
        assertEquals(icon, buildDrawerRows(listOf(net(1, iconUrl = icon)), emptyList(), emptyMap()).single().iconUrl)
    }

    @Test
    fun `muted rows contribute only to mention rollups and their lower bounds`() {
        val rows =
            listOf(
                row(1, networkId = 1, muted = false, unread = 3, mentions = 1),
                row(2, networkId = 1, muted = true, unread = 5, mentions = 2).copy(mentionCountIncomplete = true, unreadCountIncomplete = true),
            )
        val drawer = buildDrawerRows(listOf(net(1)), rows, emptyMap())
        assertEquals(3, drawer[0].unread)
        assertEquals(3, drawer[0].mentions)
        assertTrue(drawer[0].mentionsIncomplete)
        assertEquals(false, drawer[0].unreadIncomplete)
    }

    @Test
    fun `global badges count active source rows once across drawer and portal scopes`() {
        val networks = listOf(net(1, role = NetworkRole.BOUNCER_ROOT), net(2, role = NetworkRole.BOUNCER_CHILD, parentId = 1), net(3))
        val active = row(1, 1, mentions = 1)
        val portal = row(2, 2, muted = true, mentions = 3).copy(displayName = "#discord.guild.general", mentionCountIncomplete = true)
        val archived = row(3, 3, mentions = 5).copy(archived = true, mentionCountIncomplete = true)
        val server = row(4, 3, mentions = 7, type = BufferType.SERVER).copy(mentionCountIncomplete = true)
        val rows = listOf(active, portal, archived, server)
        val source = ChatListSource(rows, emptyList())
        val drawer = buildDrawerRows(networks, rows, emptyMap())
        val state = ChatListState(rows = source.project(1, networks, dickordEnabled = true).active, source = source, drawerRows = drawer)
        assertEquals(listOf(active), state.rows)
        assertEquals(listOf(4, 3, 0), drawer.map { it.mentions })
        assertEquals(listOf(true, true, false), drawer.map { it.mentionsIncomplete })
        assertEquals(4, state.allMentions)
        assertTrue(state.copy(drawerRows = emptyList()).allMentionsIncomplete)
        val exact = state.copy(source = ChatListSource(listOf(active, archived, server), emptyList()))
        assertEquals(1, exact.allMentions)
        assertEquals(false, exact.allMentionsIncomplete)
    }

    @Test
    fun `bouncer root aggregates children counts and children follow indented`() {
        val networks =
            listOf(
                net(1, "soju", NetworkRole.BOUNCER_ROOT),
                net(2, "OFTC", NetworkRole.BOUNCER_CHILD, parentId = 1),
                net(3, "Rizon", NetworkRole.BOUNCER_CHILD, parentId = 1),
            )
        val rows =
            listOf(
                row(10, networkId = 1, unread = 1, mentions = 0), // root's own buffer
                row(20, networkId = 2, unread = 4, mentions = 1),
                row(30, networkId = 3, unread = 2, mentions = 3),
            )
        val drawer = buildDrawerRows(networks, rows, emptyMap())

        // Order: root, then its children in DB order.
        assertEquals(listOf(1L, 2L, 3L), drawer.map { it.networkId })
        assertEquals(listOf(0, 1, 1), drawer.map { it.depth })

        // Root aggregates own(1) + child unread(4+2)=7; mentions own(0) + (1+3)=4.
        assertEquals(7, drawer[0].unread)
        assertEquals(4, drawer[0].mentions)
        // Children keep their own counts.
        assertEquals(4, drawer[1].unread)
        assertEquals(2, drawer[2].unread)
    }

    @Test
    fun `direct networks stay flat in db order`() {
        val networks = listOf(net(1, "A"), net(2, "B"))
        val drawer = buildDrawerRows(networks, emptyList(), emptyMap())
        assertEquals(listOf(1L, 2L), drawer.map { it.networkId })
        assertTrue(drawer.all { it.depth == 0 })
    }

    @Test
    fun `only configured direct id is ZNC including when roots and children are configured`() {
        val networks =
            listOf(
                net(1, "ordinary"),
                net(2, "znc"),
                net(3, "soju", NetworkRole.BOUNCER_ROOT),
                net(4, "child", NetworkRole.BOUNCER_CHILD, parentId = 3),
            )

        assertEquals(
            listOf(false, false, false, false),
            buildDrawerRows(networks, emptyList(), emptyMap()).map { it.isZnc },
        )
        val drawer = buildDrawerRows(networks, emptyList(), emptyMap(), zncNetworkIds = setOf(2L, 3L, 4L))
        assertEquals(
            mapOf(1L to false, 2L to true, 3L to false, 4L to false),
            drawer.associate { it.networkId to it.isZnc },
        )
    }

    // -- scopeRows --

    @Test
    fun `null selection is identity`() {
        val rows = listOf(row(1, networkId = 1), row(2, networkId = 2))
        assertEquals(rows, scopeRows(rows, null, listOf(net(1), net(2))))
    }

    @Test
    fun `direct id filters to that network`() {
        val rows = listOf(row(1, networkId = 1), row(2, networkId = 2))
        val out = scopeRows(rows, 1, listOf(net(1), net(2)))
        assertEquals(listOf(1L), out.map { it.bufferId })
    }

    @Test
    fun `root id includes its children rows`() {
        val networks =
            listOf(
                net(1, "soju", NetworkRole.BOUNCER_ROOT),
                net(2, "OFTC", NetworkRole.BOUNCER_CHILD, parentId = 1),
            )
        val rows =
            listOf(
                row(1, networkId = 1),
                row(2, networkId = 2),
                row(3, networkId = 9), // unrelated network
            )
        val out = scopeRows(rows, 1, networks)
        assertEquals(listOf(1L, 2L), out.map { it.bufferId })
    }

    @Test
    fun `mark all and scoped count exclude muted server and read rows`() {
        val rows =
            listOf(
                row(1, networkId = 1, unread = 2),
                row(2, networkId = 1, muted = true, unread = 4),
                row(3, networkId = 1, unread = 0),
                row(4, networkId = 1, unread = 7, type = BufferType.SERVER),
            )

        assertEquals(listOf(1L), unreadBufferIds(rows))
        assertEquals(2, ChatListState(rows = rows).scopedUnreadCount)
    }
}
