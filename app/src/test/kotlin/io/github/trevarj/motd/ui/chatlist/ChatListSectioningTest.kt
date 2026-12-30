package io.github.trevarj.motd.ui.chatlist

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Unarchive
import io.github.trevarj.motd.data.db.BufferType
import io.github.trevarj.motd.data.db.ChatFolderEntity
import io.github.trevarj.motd.data.db.ChatListRow
import io.github.trevarj.motd.data.db.InvitationEventRow
import io.github.trevarj.motd.data.db.InviteState
import io.github.trevarj.motd.data.prefs.ChatViewGrouping
import io.github.trevarj.motd.data.prefs.ChatViewOrder
import io.github.trevarj.motd.data.prefs.ChatViewRules
import io.github.trevarj.motd.data.prefs.FoolPreferences
import io.github.trevarj.motd.data.sync.InvitePayloadV1
import io.github.trevarj.motd.dickord.DickordLabsPrefs
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatListSectioningTest {
    @Test
    fun `invitation projection decodes typed payload and distinguishes handled state`() {
        fun event(state: InviteState) =
            InvitationEventRow(
                messageId = 7,
                bufferId = 8,
                networkId = 9,
                networkName = "libera",
                text = "alice invited you",
                eventPayload = InvitePayloadV1("alice", "me", "#secret").encode(),
                inviteState = state,
                serverTime = 10,
            )

        val pending = requireNotNull(toChatListInvitation(event(InviteState.PENDING)))
        val joined = requireNotNull(toChatListInvitation(event(InviteState.JOINED)))

        assertEquals("alice", pending.inviter)
        assertEquals("#secret", pending.channel)
        assertTrue(pending.actionable)
        assertFalse(joined.actionable)
        assertEquals(null, toChatListInvitation(event(InviteState.PENDING).copy(eventPayload = "broken")))
    }

    @Test
    fun `archive action icon matches the action direction`() {
        assertEquals(Icons.Outlined.Archive, archiveActionIcon(archiveMode = false))
        assertEquals(Icons.Outlined.Unarchive, archiveActionIcon(archiveMode = true))
    }

    private fun row(
        id: Long,
        name: String,
        type: BufferType = BufferType.QUERY,
        pinned: Boolean = false,
        networkId: Long = 1,
        caseMapping: String? = null,
        unreadCount: Int = 0,
        mentionCount: Int = 0,
    ) = ChatListRow(
        bufferId = id,
        networkId = networkId,
        networkName = "net",
        displayName = name,
        type = type,
        pinned = pinned,
        muted = false,
        lastMessageText = null,
        lastMessageSender = null,
        lastMessageTime = null,
        unreadCount = unreadCount,
        mentionCount = mentionCount,
        caseMapping = caseMapping,
    )

    @Test
    fun `anchor header leads even invitation folder and contributes no unread itself`() {
        val anchor = row(1, "alice", unreadCount = 4).copy(anchorOrder = 0)
        val sections = sectionChatList(listOf(anchor, row(2, "bob")), emptySet(), emptySet())
        assertEquals("anchored-header", chatListTopItemKey(false, emptyList(), 1, sections))
        assertEquals(0, unreadActivityBeforeDisplayIndex(sections, false, 1))
        assertEquals(4, unreadActivityBeforeDisplayIndex(sections, false, 2))
        assertTrue(sections.showRecentHeader)
    }

    @Test
    fun `anchors sort by manual order then id independent of activity and membership`() {
        val channel = row(8, "#channel", BufferType.CHANNEL).copy(anchorOrder = 1)
        val pinnedFriend = row(3, "friend", pinned = true).copy(anchorOrder = 0)
        val fool = row(2, "fool").copy(anchorOrder = 1)
        val recent = row(9, "recent")
        val inputs = listOf(channel, recent, pinnedFriend, fool)
        for (rows in listOf(inputs, inputs.reversed())) {
            val sections = sectionChatList(rows, setOf("friend"), setOf("fool"))
            assertEquals(listOf(3L, 2L, 8L), sections.anchored.map { it.bufferId })
            assertTrue(sections.pinned.isEmpty())
            assertTrue(sections.friends.isEmpty())
            assertTrue(sections.fools.isEmpty())
            assertEquals(listOf(recent), sections.regular)
        }
        val restored = sectionChatList(listOf(pinnedFriend.copy(anchorOrder = null), recent), setOf("friend"), emptySet())
        assertEquals(listOf(pinnedFriend.copy(anchorOrder = null)), restored.pinned)
        assertTrue(restored.friends.isEmpty())
        assertTrue(pinnedFriend.pinned)
    }

    @Test
    fun `scoped anchors exclude archived chats and never duplicate nested folder children`() {
        val folder = ChatFolderEntity(id = 7, displayName = "Work", normalizedName = "work", ordering = 0)
        val channel = row(1, "#channel", BufferType.CHANNEL).copy(anchorOrder = 3, folderId = 7)
        val query = row(2, "alice").copy(anchorOrder = 0, folderId = 7)
        val archived = row(3, "old").copy(anchorOrder = 1, archived = true)
        val hiddenNetwork = row(4, "elsewhere", networkId = 2).copy(anchorOrder = 2)
        val regular = row(5, "#regular", BufferType.CHANNEL).copy(folderId = 7)
        val (active, archive) = partitionArchivedRows(listOf(channel, query, archived, hiddenNetwork, regular).filter { it.networkId == 1L })
        val presentation = presentChatFolders(active, listOf(folder), emptySet(), emptySet())
        assertEquals(listOf(2L, 1L), presentation.anchored.map { it.bufferId })
        assertEquals(listOf(regular), presentation.folders.single().children)
        assertTrue(presentation.remaining.anchored.isEmpty())
        assertEquals(listOf(archived), presentChatFolders(archive, listOf(folder), emptySet(), emptySet()).anchored)
        val folderScope = active.filter { it.folderId == 7L }
        assertEquals(listOf(2L, 1L), presentChatFolders(folderScope, emptyList(), emptySet(), emptySet()).anchored.map { it.bufferId })
        assertTrue(presentChatFolders(folderAllRows(active, false), listOf(folder), emptySet(), emptySet()).anchored.isEmpty())
    }

    @Test
    fun `network and type headers follow drawer order and account for exactly one lazy item per group`() {
        val firstDm = row(1, "zoe", networkId = 20, unreadCount = 1)
        val unread = row(2, "amy", networkId = 20, unreadCount = 4)
        val channel = row(3, "#one", BufferType.CHANNEL, networkId = 20, unreadCount = 2)
        val other = row(4, "amy", networkId = 10, unreadCount = 8)
        val server = row(5, "server", BufferType.SERVER, networkId = 20)
        val rows = listOf(other, server, firstDm, channel, unread)
        val rules = ChatViewRules(order = ChatViewOrder.NAME, groupBy = ChatViewGrouping.NETWORK_THEN_CHAT_TYPE)

        fun section(input: List<ChatListRow>) = sectionChatList(input, emptySet(), emptySet(), ordering = rules, drawerOrder = listOf(7, 20, 10))

        val sections = section(rows)
        assertEquals(listOf(unread, firstDm, channel, server, other), sections.regular)
        val groups = sections.regularGroups
        assertEquals(listOf(20L, 20L, 20L, 10L), groups.map { it.networkId })
        assertEquals(listOf(BufferType.QUERY, BufferType.CHANNEL, BufferType.SERVER, BufferType.QUERY), groups.map { it.type })
        assertEquals(groups.first().key, chatListTopItemKey(false, emptyList(), 0, sections))
        assertEquals(4, groups.map { it.key }.distinct().size)
        assertEquals(groups.map { it.key }, section(rows.reversed()).regularGroups.map { it.key })
        assertEquals(0, unreadActivityBeforeDisplayIndex(sections, false, 1))
        assertEquals(4, unreadActivityBeforeDisplayIndex(sections, false, 2))
        assertEquals(5, unreadActivityBeforeDisplayIndex(sections, false, 4))
        assertEquals(7, unreadActivityBeforeDisplayIndex(sections, false, 8))
        assertEquals(15, unreadActivityBeforeDisplayIndex(sections, false, 9))

        val oneNetwork = section(listOf(firstDm, channel))
        assertEquals(listOf(BufferType.QUERY, BufferType.CHANNEL), oneNetwork.regularGroups.map { it.type })
        assertTrue(oneNetwork.regularGroups.all { it.networkId == null })
        val oneType = section(listOf(firstDm, other))
        assertEquals(listOf(20L, 10L), oneType.regularGroups.map { it.networkId })
        assertTrue(oneType.regularGroups.all { it.type == null })
        val sameGroup = section(listOf(firstDm, unread))
        assertTrue(sameGroup.regularGroups.isEmpty())
        assertEquals(unread.bufferId, chatListTopItemKey(false, emptyList(), 0, sameGroup))
        assertTrue(section(emptyList()).regularGroups.isEmpty())
    }

    @Test
    fun `network grouping preserves global tiers and inline folder order while sorting inside each network`() {
        val anchor = row(1, "anchor", networkId = 1).copy(anchorOrder = 0)
        val pin = row(2, "pin", pinned = true)
        val friends = listOf(row(3, "alex"), row(4, "bea", networkId = 2))
        val fools = listOf(row(5, "carol"), row(6, "dan", networkId = 2))
        val folder = ChatFolderEntity(7, "Work", "work", expanded = true)
        val children = listOf(row(7, "#dev", BufferType.CHANNEL), row(8, "eve", networkId = 2)).map { it.copy(folderId = 7) }
        val channel = row(9, "#help", BufferType.CHANNEL, networkId = 2)
        val unread = row(10, "maya", networkId = 2, unreadCount = 1)
        val other = row(11, "zoe", unreadCount = 3)
        val all = listOf(channel, pin, anchor, other, unread) + friends + fools + children
        val presentation =
            presentChatFolders(
                all,
                listOf(folder),
                setOf("alex", "bea"),
                setOf("carol", "dan"),
                rules = ChatViewRules(order = ChatViewOrder.UNREAD_FIRST, groupBy = ChatViewGrouping.NETWORK),
                drawerOrder = listOf(2, 1),
            )
        assertEquals(listOf(2L, 1L), presentation.remaining.regularGroups.map { it.networkId })
        assertEquals(listOf(anchor, pin) + children + friends + listOf(unread, channel, other) + fools, presentation.navigationRows(foolsExpanded = true))
    }

    @Test
    fun `anchor moves clamp boundaries and preserve scoped membership`() {
        assertEquals(listOf(30L, 10L, 20L), moveAnchoredChat(listOf(10, 20, 30), 30, -2))
        assertEquals(listOf(20L, 30L, 10L), moveAnchoredChat(listOf(10, 20, 30), 10, 99))
        assertEquals(listOf(10L, 20L), moveAnchoredChat(listOf(10, 20), 99, 1))
        assertEquals(emptyList<Long>(), moveAnchoredChat(emptyList(), 10, -1))
    }

    @Test
    fun `Discord mark-all selects active unmuted portal rows only`() {
        val active = row(id = 1, name = "#discord.guild.general", type = BufferType.CHANNEL, unreadCount = 3)
        val muted = row(id = 2, name = "#discord.guild.quiet", type = BufferType.CHANNEL, unreadCount = 2).copy(muted = true)
        val archived = row(id = 3, name = "#discord.guild.old", type = BufferType.CHANNEL, unreadCount = 4).copy(archived = true)
        val control = row(id = 4, name = "#discord.control", type = BufferType.CHANNEL, unreadCount = 1)
        val ordinary = row(id = 5, name = "#general", type = BufferType.CHANNEL, unreadCount = 5)

        assertEquals(listOf(1L), dickordUnreadBufferIds(listOf(active, muted, archived, control, ordinary)))
    }

    @Test
    fun `archived rows are excluded before active sectioning`() {
        val active = row(id = 1, name = "#active", type = BufferType.CHANNEL)
        val archived = row(id = 2, name = "alice", type = BufferType.QUERY).copy(archived = true)

        val (activeRows, archivedRows) = partitionArchivedRows(listOf(active, archived))

        assertEquals(listOf(active), activeRows)
        assertEquals(listOf(archived), archivedRows)
        assertEquals(listOf(active), sectionChatList(activeRows, emptySet(), emptySet()).regular)
    }

    @Test
    fun `optimistic archive overrides move rows before room emits`() {
        val active = row(id = 1, name = "alice", type = BufferType.QUERY)
        val remaining = row(id = 2, name = "#active", type = BufferType.CHANNEL)

        val (activeRows, archivedRows) =
            partitionArchivedRows(
                applyArchiveOverrides(listOf(active, remaining), mapOf(active.bufferId to true)),
            )

        assertEquals(listOf(remaining), activeRows)
        assertEquals(listOf(active.copy(archived = true)), archivedRows)
    }

    @Test
    fun `optimistic unarchive overrides move rows before room emits`() {
        val archived = row(id = 1, name = "alice", type = BufferType.QUERY).copy(archived = true)
        val remainingArchived = row(id = 2, name = "#old", type = BufferType.CHANNEL).copy(archived = true)

        val (activeRows, archivedRows) =
            partitionArchivedRows(
                applyArchiveOverrides(listOf(archived, remainingArchived), mapOf(archived.bufferId to false)),
            )

        assertEquals(listOf(archived.copy(archived = false)), activeRows)
        assertEquals(listOf(remainingArchived), archivedRows)
    }

    @Test
    fun `archive overrides settle when room projection matches`() {
        val archived = row(id = 1, name = "alice", type = BufferType.QUERY).copy(archived = true)
        val active = row(id = 2, name = "bob", type = BufferType.QUERY)

        assertEquals(
            setOf(archived.bufferId),
            settledArchiveOverrideIds(
                rows = listOf(archived, active),
                overrides = mapOf(archived.bufferId to true, active.bufferId to true),
            ),
        )
    }

    @Test
    fun `archive folder remains reachable when active scope is empty`() {
        val archived = row(id = 2, name = "alice").copy(archived = true)

        assertTrue(shouldRenderChatList(archiveMode = false, activeRows = emptyList(), archivedRows = listOf(archived)))
        assertFalse(shouldRenderChatList(archiveMode = false, activeRows = emptyList(), archivedRows = emptyList()))
        assertTrue(shouldRenderChatList(archiveMode = true, activeRows = emptyList(), archivedRows = listOf(archived)))
        assertFalse(shouldRenderChatList(archiveMode = true, activeRows = emptyList(), archivedRows = emptyList()))
    }

    @Test
    fun `archive folder visibility preserves active archived-only and archive-mode routes`() {
        val active = row(id = 1, name = "#active", type = BufferType.CHANNEL)
        val archived = row(id = 2, name = "alice").copy(archived = true)

        assertFalse(
            shouldShowArchiveFolder(
                archiveMode = false,
                hasActiveRows = true,
                hasArchivedRows = true,
                pullRevealed = false,
            ),
        )
        assertTrue(
            shouldShowArchiveFolder(
                archiveMode = false,
                hasActiveRows = listOf(active).isNotEmpty(),
                hasArchivedRows = listOf(archived).isNotEmpty(),
                pullRevealed = true,
            ),
        )
        assertTrue(
            shouldShowArchiveFolder(
                archiveMode = false,
                hasActiveRows = false,
                hasArchivedRows = true,
                pullRevealed = false,
            ),
        )
        assertFalse(
            shouldShowArchiveFolder(
                archiveMode = true,
                hasActiveRows = true,
                hasArchivedRows = true,
                pullRevealed = true,
            ),
        )
    }

    private val pullGeometry = ArchiveFolderPullGeometry(rowPx = 56f)

    private fun reduce(
        state: ArchiveFolderPullState,
        event: ArchiveFolderPullEvent,
    ): ArchiveFolderPullResult = reduceArchiveFolderPull(state, event, pullGeometry)

    @Test
    fun `archive pull is one to one through row then damped and capped`() {
        val started = reduce(ArchiveFolderPullState(), ArchiveFolderPullEvent.StartGesture(0)).state
        val row = reduce(started, ArchiveFolderPullEvent.DragDelta(56f, 0, ArchiveFolderPullSource.USER_INPUT, true))
        assertEquals(56f, row.state.exposurePx, 0f)
        assertEquals(56f, row.consumedY, 0f)

        val capped = reduce(row.state, ArchiveFolderPullEvent.DragDelta(200f, 0, ArchiveFolderPullSource.USER_INPUT, true))
        assertEquals(72f, capped.state.exposurePx, 0f)
        assertEquals(80f, capped.consumedY, 0f)
    }

    @Test
    fun `archive pull emits threshold then distinct activation after continuous hold`() {
        val started = reduce(ArchiveFolderPullState(), ArchiveFolderPullEvent.StartGesture(0)).state
        val below = reduce(started, ArchiveFolderPullEvent.DragDelta(pullGeometry.armPx - 1f, 10, ArchiveFolderPullSource.USER_INPUT, true))
        assertEquals(ArchiveFolderPullPhase.PULLING, below.state.phase)
        assertTrue(below.effects.isEmpty())
        assertEquals(null, below.state.holdStartedAtMs)
        assertEquals(below.state, reduce(below.state, ArchiveFolderPullEvent.Tick(1_000, below.state.gestureId)).state)

        val armed = reduce(below.state, ArchiveFolderPullEvent.DragDelta(1f, 20, ArchiveFolderPullSource.USER_INPUT, true))
        assertEquals(ArchiveFolderPullPhase.ARMED, armed.state.phase)
        assertEquals(20L, armed.state.holdStartedAtMs)
        assertEquals(listOf(ArchiveFolderPullEffect.HapticThresholdActivated), armed.effects)
        assertTrue(armed.state.hapticEmitted)
        val early = reduce(armed.state, ArchiveFolderPullEvent.Tick(20 + ArchiveFolderPull.HoldMillis - 1, armed.state.gestureId))
        assertEquals(armed.state, early.state)
        assertTrue(early.effects.isEmpty())

        val revealed = reduce(armed.state, ArchiveFolderPullEvent.Tick(20 + ArchiveFolderPull.HoldMillis, armed.state.gestureId))
        assertEquals(ArchiveFolderPullPhase.REVEALED, revealed.state.phase)
        assertEquals(pullGeometry.rowPx, revealed.state.exposurePx, 0f)
        assertTrue(revealed.state.gestureActive)
        assertEquals(null, revealed.state.holdStartedAtMs)
        assertEquals(
            listOf(ArchiveFolderPullEffect.HapticRevealActivated, ArchiveFolderPullEffect.AnnounceShown),
            revealed.effects,
        )
        assertTrue(reduce(revealed.state, ArchiveFolderPullEvent.Tick(ArchiveFolderPull.HoldMillis + 100, revealed.state.gestureId)).effects.isEmpty())
    }

    @Test
    fun `a new gesture can emit threshold haptic again`() {
        val started = reduce(ArchiveFolderPullState(), ArchiveFolderPullEvent.StartGesture(0)).state
        val armed = reduce(started, ArchiveFolderPullEvent.DragDelta(56f, 0, ArchiveFolderPullSource.USER_INPUT, true)).state
        val cancelled = reduce(armed, ArchiveFolderPullEvent.Cancel).state
        val restarted = reduce(cancelled, ArchiveFolderPullEvent.StartGesture(0)).state
        assertFalse(restarted.hapticEmitted)

        val rearmed = reduce(restarted, ArchiveFolderPullEvent.DragDelta(56f, 0, ArchiveFolderPullSource.USER_INPUT, true))
        assertEquals(ArchiveFolderPullPhase.ARMED, rearmed.state.phase)
        assertEquals(listOf(ArchiveFolderPullEffect.HapticThresholdActivated), rearmed.effects)
        assertEquals(rearmed.state, reduce(rearmed.state, ArchiveFolderPullEvent.Tick(ArchiveFolderPull.HoldMillis + 1_000, armed.gestureId)).state)
    }

    @Test
    fun `armed hysteresis restarts continuous hold without repeating threshold haptic`() {
        val started = reduce(ArchiveFolderPullState(), ArchiveFolderPullEvent.StartGesture(0)).state
        val armed = reduce(started, ArchiveFolderPullEvent.DragDelta(56f, 10, ArchiveFolderPullSource.USER_INPUT, true)).state
        assertEquals(ArchiveFolderPullPhase.ARMED, armed.phase)

        val boundary = reduce(armed, ArchiveFolderPullEvent.DragDelta(pullGeometry.disarmPx - armed.exposurePx, 100, ArchiveFolderPullSource.USER_INPUT, true))
        assertEquals(ArchiveFolderPullPhase.ARMED, boundary.state.phase)
        assertEquals(10L, boundary.state.holdStartedAtMs)
        assertTrue(boundary.effects.isEmpty())
        assertEquals(ArchiveFolderPullPhase.REVEALED, reduce(boundary.state, ArchiveFolderPullEvent.Tick(10 + ArchiveFolderPull.HoldMillis, armed.gestureId)).state.phase)
        val disarmed = reduce(boundary.state, ArchiveFolderPullEvent.DragDelta(-1f, 150, ArchiveFolderPullSource.USER_INPUT, true)).state
        assertEquals(ArchiveFolderPullPhase.PULLING, disarmed.phase)
        assertEquals(null, disarmed.holdStartedAtMs)
        assertTrue(disarmed.hapticEmitted)
        assertEquals(disarmed, reduce(disarmed, ArchiveFolderPullEvent.Tick(ArchiveFolderPull.HoldMillis + 1_000, disarmed.gestureId)).state)

        val rearmed = reduce(disarmed, ArchiveFolderPullEvent.DragDelta(pullGeometry.armPx - disarmed.exposurePx, 200, ArchiveFolderPullSource.USER_INPUT, true))
        assertEquals(ArchiveFolderPullPhase.ARMED, rearmed.state.phase)
        assertEquals(200L, rearmed.state.holdStartedAtMs)
        assertTrue(rearmed.effects.isEmpty())
        val further = reduce(rearmed.state, ArchiveFolderPullEvent.DragDelta(1f, 300, ArchiveFolderPullSource.USER_INPUT, true))
        assertEquals(200L, further.state.holdStartedAtMs)
        assertTrue(further.effects.isEmpty())
        assertEquals(further.state, reduce(further.state, ArchiveFolderPullEvent.Tick(200 + ArchiveFolderPull.HoldMillis - 1, further.state.gestureId)).state)
        assertEquals(
            listOf(ArchiveFolderPullEffect.HapticRevealActivated, ArchiveFolderPullEffect.AnnounceShown),
            reduce(further.state, ArchiveFolderPullEvent.Tick(200 + ArchiveFolderPull.HoldMillis, further.state.gestureId)).effects,
        )
    }

    @Test
    fun `early release cancellation and reset cannot reveal later`() {
        val started = reduce(ArchiveFolderPullState(), ArchiveFolderPullEvent.StartGesture(0)).state
        val pulling = reduce(started, ArchiveFolderPullEvent.DragDelta(pullGeometry.armPx - 1f, 0, ArchiveFolderPullSource.USER_INPUT, true)).state
        val armed = reduce(started, ArchiveFolderPullEvent.DragDelta(56f, 0, ArchiveFolderPullSource.USER_INPUT, true)).state
        for (state in listOf(pulling, armed)) {
            for (event in listOf(ArchiveFolderPullEvent.Release(ArchiveFolderPull.HoldMillis - 1), ArchiveFolderPullEvent.Cancel, ArchiveFolderPullEvent.Reset)) {
                val ended = reduce(state, event)
                assertEquals(ArchiveFolderPullPhase.HIDDEN, ended.state.phase)
                assertEquals(0f, ended.state.exposurePx, 0f)
                assertFalse(ended.state.gestureActive)
                assertEquals(null, ended.state.holdStartedAtMs)
                assertTrue(ended.effects.isEmpty())
                assertEquals(ended.state, reduce(ended.state, ArchiveFolderPullEvent.Tick(ArchiveFolderPull.HoldMillis + 1_000, state.gestureId)).state)
            }
        }
        assertEquals(ArchiveFolderPullState(), reduce(ArchiveFolderPullState(), ArchiveFolderPullEvent.Tick(1_000, 0)).state)
    }

    @Test
    fun `successful held reveal ignores queued drag and survives release or cancellation`() {
        val started = reduce(ArchiveFolderPullState(), ArchiveFolderPullEvent.StartGesture(0)).state
        val armed = reduce(started, ArchiveFolderPullEvent.DragDelta(56f, 0, ArchiveFolderPullSource.USER_INPUT, true)).state
        val revealed = reduce(armed, ArchiveFolderPullEvent.Tick(ArchiveFolderPull.HoldMillis, armed.gestureId)).state
        for (delta in listOf(-200f, 200f)) {
            val queued = reduce(revealed, ArchiveFolderPullEvent.DragDelta(delta, ArchiveFolderPull.HoldMillis + 1, ArchiveFolderPullSource.USER_INPUT, true))
            assertEquals(revealed, queued.state)
            assertEquals(delta, queued.consumedY, 0f)
            assertTrue(queued.effects.isEmpty())
        }
        for (event in listOf(ArchiveFolderPullEvent.Release(ArchiveFolderPull.HoldMillis + 1), ArchiveFolderPullEvent.Cancel)) {
            val ended = reduce(revealed, event)
            assertEquals(ArchiveFolderPullPhase.REVEALED, ended.state.phase)
            assertEquals(pullGeometry.rowPx, ended.state.exposurePx, 0f)
            assertFalse(ended.state.gestureActive)
            assertTrue(ended.effects.isEmpty())
        }
    }

    @Test
    fun `held remeasurement preserves deadline and reveals at latest row height`() {
        val started = reduce(ArchiveFolderPullState(), ArchiveFolderPullEvent.StartGesture(0)).state
        val armed = reduce(started, ArchiveFolderPullEvent.DragDelta(56f, 20, ArchiveFolderPullSource.USER_INPUT, true)).state
        val geometry = ArchiveFolderPullGeometry(112f)
        val resized = armed.copy(exposurePx = armed.exposurePx * 2)
        val early = reduceArchiveFolderPull(resized, ArchiveFolderPullEvent.Tick(20 + ArchiveFolderPull.HoldMillis - 1, armed.gestureId), geometry)
        assertEquals(resized, early.state)
        val revealed = reduceArchiveFolderPull(early.state, ArchiveFolderPullEvent.Tick(20 + ArchiveFolderPull.HoldMillis, armed.gestureId), geometry)
        assertEquals(ArchiveFolderPullPhase.REVEALED, revealed.state.phase)
        assertEquals(112f, revealed.state.exposurePx, 0f)
        assertEquals(
            listOf(ArchiveFolderPullEffect.HapticRevealActivated, ArchiveFolderPullEffect.AnnounceShown),
            revealed.effects,
        )
    }

    @Test
    fun `non user input and invalid geometry are inert`() {
        val started = reduce(ArchiveFolderPullState(), ArchiveFolderPullEvent.StartGesture(0)).state
        assertEquals(
            started,
            reduce(started, ArchiveFolderPullEvent.DragDelta(100f, 0, ArchiveFolderPullSource.NON_USER_INPUT, true)).state,
        )
        assertEquals(
            started,
            reduce(started, ArchiveFolderPullEvent.DragDelta(100f, 0, ArchiveFolderPullSource.USER_INPUT, false)).state,
        )
        val invalid =
            reduceArchiveFolderPull(
                ArchiveFolderPullState(exposurePx = Float.NaN),
                ArchiveFolderPullEvent.DragDelta(10f, 0, ArchiveFolderPullSource.USER_INPUT, true),
                ArchiveFolderPullGeometry(Float.NaN),
            )
        assertEquals(ArchiveFolderPullState(), invalid.state)
        assertEquals(0f, invalid.consumedY, 0f)
    }

    @Test
    fun `revealed row collapse resets and announces hidden`() {
        val revealed = ArchiveFolderPullState(exposurePx = 56f, phase = ArchiveFolderPullPhase.REVEALED)
        val hidden = reduce(revealed, ArchiveFolderPullEvent.RevealedRowHidden)
        assertEquals(ArchiveFolderPullPhase.HIDDEN, hidden.state.phase)
        assertEquals(listOf(ArchiveFolderPullEffect.AnnounceHidden), hidden.effects)
    }

    @Test
    fun `revealed archive folder scrolls with chats without changing list content`() {
        val partiallyHidden = scrollRevealedArchiveFolder(56f, -20f, pullGeometry)
        assertEquals(36f, partiallyHidden.exposurePx, 0f)
        assertEquals(-20f, partiallyHidden.consumedY, 0f)
        assertFalse(partiallyHidden.hidden)

        val restored = scrollRevealedArchiveFolder(36f, 30f, pullGeometry)
        assertEquals(56f, restored.exposurePx, 0f)
        assertEquals(20f, restored.consumedY, 0f)
        assertFalse(restored.hidden)

        val hidden = scrollRevealedArchiveFolder(10f, -30f, pullGeometry)
        assertEquals(0f, hidden.exposurePx, 0f)
        assertEquals(-10f, hidden.consumedY, 0f)
        assertTrue(hidden.hidden)
    }

    @Test
    fun `hint alpha and settle target are bounded`() {
        assertEquals(0f, archiveFolderPullHintAlpha(16f, pullGeometry), 0f)
        assertEquals(1f, archiveFolderPullHintAlpha(56f, pullGeometry), 0f)
        assertEquals(0f, archiveFolderPullSettleTarget(ArchiveFolderPullState(), pullGeometry), 0f)
        assertEquals(
            56f,
            archiveFolderPullSettleTarget(ArchiveFolderPullState(56f, ArchiveFolderPullPhase.REVEALED), pullGeometry),
            0f,
        )
    }

    @Test
    fun `classifies queries into friends and fools, regular otherwise`() {
        val rows =
            listOf(
                row(1, "alice"),
                row(2, "bob"),
                row(3, "carol"),
            )
        val s = sectionChatList(rows, friends = setOf("alice"), fools = setOf("bob"))
        assertEquals(listOf(1L), s.friends.map { it.bufferId })
        assertEquals(listOf(2L), s.fools.map { it.bufferId })
        assertEquals(listOf(3L), s.regular.map { it.bufferId })
    }

    @Test
    fun `account fools group only verified queries on their network`() {
        val renamed = row(1, "renamed").copy(peerAccount = "account")
        val unrelatedNick = row(2, "account")
        val otherNetwork = row(3, "renamed", networkId = 2).copy(peerAccount = "account")
        val sections =
            sectionChatList(
                listOf(renamed, unrelatedNick, otherNetwork),
                friends = emptySet(),
                fools = emptySet(),
                foolAccounts = mapOf(1L to mapOf("account" to FoolPreferences())),
            )
        assertEquals(listOf(renamed), sections.fools)
        assertEquals(listOf(unrelatedNick, otherNetwork), sections.regular)
    }

    @Test
    fun `channels never classify even if name matches a friend or fool`() {
        val rows =
            listOf(
                row(1, "#alice", type = BufferType.CHANNEL),
                row(2, "#bob", type = BufferType.CHANNEL),
            )
        val s = sectionChatList(rows, friends = setOf("#alice"), fools = setOf("#bob"))
        assertEquals(emptyList<Long>(), s.friends.map { it.bufferId })
        assertEquals(emptyList<Long>(), s.fools.map { it.bufferId })
        assertEquals(listOf(1L, 2L), s.regular.map { it.bufferId })
    }

    @Test
    fun `pinned rows override friend and fool tiers while preserving friend membership`() {
        val rows =
            listOf(
                row(1, "alice", pinned = true),
                row(2, "bob", pinned = true),
                row(3, "carol"),
            )
        val s = sectionChatList(rows, friends = setOf("alice", "carol"), fools = setOf("bob"))
        assertEquals(listOf(1L, 2L), s.pinned.map { it.bufferId })
        assertEquals(listOf(3L), s.friends.map { it.bufferId })
        assertEquals(emptyList<Long>(), s.fools.map { it.bufferId })
        assertTrue(isFriendQuery(s.pinned.single { it.bufferId == 1L }, setOf("alice", "carol")))
    }

    @Test
    fun `classification is case-insensitive via normalizeNick`() {
        val s = sectionChatList(listOf(row(1, "Alice")), friends = setOf("alice"), fools = emptySet())
        assertEquals(listOf(1L), s.friends.map { it.bufferId })
    }

    @Test
    fun `tiers preserve activity order and have global priority`() {
        // Input is descending activity. Tiering may move a row ahead of a newer lower-priority
        // row, but must never reorder two rows that remain in the same tier.
        val rows =
            listOf(
                row(10, "pinned-regular", pinned = true),
                row(11, "alice", pinned = true),
                row(12, "bob", pinned = true),
                row(20, "regular-newer"),
                row(21, "carol"),
                row(22, "regular-older"),
                row(23, "dave"),
                row(24, "eve"),
            )
        val s =
            sectionChatList(
                rows,
                friends = setOf("alice", "carol", "dave"),
                fools = setOf("bob", "eve"),
            )

        assertEquals(listOf(10L, 11L, 12L), s.pinned.map { it.bufferId })
        assertEquals(listOf(21L, 23L), s.friends.map { it.bufferId })
        assertEquals(listOf(20L, 22L), s.regular.map { it.bufferId })
        assertEquals(listOf(24L), s.fools.map { it.bufferId })
        assertEquals(
            listOf(10L, 11L, 12L, 21L, 23L, 20L, 22L, 24L),
            (s.pinned + s.friends + s.regular + s.fools).map { it.bufferId },
        )
    }

    @Test
    fun `empty friends and fools leaves everything regular`() {
        val rows = listOf(row(1, "alice"), row(2, "#chan", type = BufferType.CHANNEL))
        val s = sectionChatList(rows, friends = emptySet(), fools = emptySet())
        assertEquals(listOf(1L, 2L), s.regular.map { it.bufferId })
        assertEquals(emptyList<Long>(), s.friends + s.fools)
    }

    @Test
    fun `recent header appears only after pinned or friend rows`() {
        assertFalse(
            sectionChatList(
                rows = listOf(row(1, "regular")),
                friends = emptySet(),
                fools = emptySet(),
            ).showRecentHeader,
        )
        assertTrue(
            sectionChatList(
                rows = listOf(row(1, "pinned", pinned = true), row(2, "regular")),
                friends = emptySet(),
                fools = emptySet(),
            ).showRecentHeader,
        )
        assertTrue(
            sectionChatList(
                rows = listOf(row(1, "alice"), row(2, "regular")),
                friends = setOf("alice"),
                fools = emptySet(),
            ).showRecentHeader,
        )
        assertFalse(
            sectionChatList(
                rows = listOf(row(1, "alice")),
                friends = setOf("alice"),
                fools = emptySet(),
            ).showRecentHeader,
        )
    }

    @Test
    fun `sectioning applies each rows casemapping conservatively and keeps tier order`() {
        val rows =
            listOf(
                row(1, "friend^", networkId = 1, caseMapping = "rfc1459-strict"),
                row(2, "friend^", networkId = 2, caseMapping = "rfc1459"),
                row(3, "{helper}", networkId = 3, caseMapping = "vendor-unicode"),
                row(4, "[helper]", networkId = 3, caseMapping = "vendor-unicode"),
            )

        val sections =
            sectionChatList(
                rows,
                friends = linkedSetOf("friend~", "[helper]"),
                fools = emptySet(),
            )

        assertEquals(listOf(2L, 4L), sections.friends.map { it.bufferId })
        assertEquals(listOf(1L, 3L), sections.regular.map { it.bufferId })
    }

    @Test
    fun `activity above viewport follows rendered section indices`() {
        val sections =
            sectionChatList(
                rows =
                    listOf(
                        row(1, "pinned", pinned = true, unreadCount = 2),
                        row(2, "friend", unreadCount = 3),
                        row(3, "regular-new", unreadCount = 4),
                        row(4, "regular-old", mentionCount = 2),
                        row(5, "fool", unreadCount = 5),
                    ),
                friends = setOf("friend"),
                fools = setOf("fool"),
            )

        assertEquals(0, unreadActivityBeforeDisplayIndex(sections, foolsExpanded = false, 0))
        assertEquals(2, unreadActivityBeforeDisplayIndex(sections, foolsExpanded = false, 1))
        assertEquals(2, unreadActivityBeforeDisplayIndex(sections, foolsExpanded = false, 2))
        assertEquals(5, unreadActivityBeforeDisplayIndex(sections, foolsExpanded = false, 3))
        assertEquals(5, unreadActivityBeforeDisplayIndex(sections, foolsExpanded = false, 4))
        assertEquals(9, unreadActivityBeforeDisplayIndex(sections, foolsExpanded = false, 5))
        assertEquals(11, unreadActivityBeforeDisplayIndex(sections, foolsExpanded = false, 7))
        assertEquals(16, unreadActivityBeforeDisplayIndex(sections, foolsExpanded = true, 8))
    }

    @Test
    fun `activity above viewport uses only mentions from muted chats`() {
        val sections =
            sectionChatList(
                rows =
                    listOf(
                        row(1, "#quiet", BufferType.CHANNEL, unreadCount = 8).copy(muted = true),
                        row(2, "#muted", BufferType.CHANNEL, unreadCount = 9, mentionCount = 2).copy(muted = true),
                        row(3, "#normal", BufferType.CHANNEL, unreadCount = 4, mentionCount = 1),
                        row(4, "#mention-only", BufferType.CHANNEL, mentionCount = 3).copy(muted = true),
                    ),
                friends = emptySet(),
                fools = emptySet(),
            )

        assertEquals(0, unreadActivityBeforeDisplayIndex(sections, foolsExpanded = false, 1))
        assertEquals(2, unreadActivityBeforeDisplayIndex(sections, foolsExpanded = false, 2))
        assertEquals(6, unreadActivityBeforeDisplayIndex(sections, foolsExpanded = false, 3))
        assertEquals(9, unreadActivityBeforeDisplayIndex(sections, foolsExpanded = false, 4))
    }

    private fun invitation(
        id: Long,
        state: InviteState = InviteState.PENDING,
    ) = ChatListInvitation(
        messageId = id,
        bufferId = 1,
        networkId = 1,
        networkName = "net",
        inviter = "alice",
        channel = "#chan",
        text = "invite",
        state = state,
        serverTime = id,
    )

    @Test
    fun `top item key mirrors the lazy column emit order`() {
        val pinned = row(id = 1, name = "#pinned", type = BufferType.CHANNEL, pinned = true)
        val friend = row(id = 2, name = "ally")
        val regular = row(id = 3, name = "#chan", type = BufferType.CHANNEL)
        val fool = row(id = 4, name = "troll")

        fun sections(rows: List<ChatListRow>) = sectionChatList(rows, setOf("ally"), setOf("troll"))
        val all = sections(listOf(pinned, friend, regular, fool))
        val folder =
            PresentedChatFolder(
                folder = ChatFolderEntity(id = 7, displayName = "Real", normalizedName = "real", ordering = 0),
                children = listOf(regular),
                summary = summarizeFolder(listOf(regular)),
                temporarilyExpanded = false,
            )

        assertEquals(1L, chatListTopItemKey(false, emptyList(), 0, all))
        assertEquals("friends-header", chatListTopItemKey(false, emptyList(), 0, sections(listOf(friend, regular, fool))))
        assertEquals(3L, chatListTopItemKey(false, emptyList(), 0, sections(listOf(regular, fool))))
        assertEquals("fools-header", chatListTopItemKey(false, emptyList(), 0, sections(listOf(fool))))
        assertEquals(null, chatListTopItemKey(false, emptyList(), 0, sections(emptyList())))
        assertEquals("folder-7", chatListTopItemKey(false, emptyList(), 0, sections(listOf(friend, regular, fool)), listOf(folder)))
        assertEquals(1L, chatListTopItemKey(false, emptyList(), 0, all, listOf(folder)))
        // An actionable invitations folder leads every chat tier.
        assertEquals("invitations-folder", chatListTopItemKey(false, listOf(invitation(7)), 1, all, listOf(folder)))
        // Invitation mode presents invitation rows (or the empty state), never chat rows.
        assertEquals("invitation-7", chatListTopItemKey(true, listOf(invitation(7)), 1, all, listOf(folder)))
        assertEquals("invitations-empty", chatListTopItemKey(true, emptyList(), 0, all, listOf(folder)))
    }

    @Test
    fun `repin fires only for a changed top key while resting at the true top`() {
        assertTrue(shouldRepinChatListTop(1L, 2L, canScrollBackward = false, scrollInProgress = false))
        // Same top row: nothing was displaced.
        assertFalse(shouldRepinChatListTop(1L, 1L, canScrollBackward = false, scrollInProgress = false))
        // Away from the top the key anchor is the behavior the user wants.
        assertFalse(shouldRepinChatListTop(1L, 2L, canScrollBackward = true, scrollInProgress = false))
        // A repin cancels scrolls, so never fire during one.
        assertFalse(shouldRepinChatListTop(1L, 2L, canScrollBackward = false, scrollInProgress = true))
        // The list first appearing or emptying displaces nothing.
        assertFalse(shouldRepinChatListTop(null, 2L, canScrollBackward = false, scrollInProgress = false))
        assertFalse(shouldRepinChatListTop(1L, null, canScrollBackward = false, scrollInProgress = false))
    }
}

internal fun fakeDickordLabsPrefs(enabledFlow: Flow<Boolean> = flowOf(false)) =
    object : DickordLabsPrefs() {
        override val enabled = enabledFlow
    }
