package io.github.trevarj.motd.ui.chatlist

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.lifecycle.SavedStateHandle
import io.github.trevarj.motd.data.db.BufferType
import io.github.trevarj.motd.data.db.ChatFolderEntity
import io.github.trevarj.motd.data.db.ChatListRow
import io.github.trevarj.motd.data.db.NetworkEntity
import io.github.trevarj.motd.data.db.NetworkRole
import io.github.trevarj.motd.data.prefs.BuiltInChatView
import io.github.trevarj.motd.data.prefs.ChatViewGrouping
import io.github.trevarj.motd.data.prefs.ChatViewOrder
import io.github.trevarj.motd.data.prefs.ChatViewPreferences
import io.github.trevarj.motd.data.prefs.ChatViewsState
import io.github.trevarj.motd.data.prefs.FolderDisplayMode
import io.github.trevarj.motd.data.prefs.SavedChatView
import io.github.trevarj.motd.ui.nav.ChatKeyboardAction
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

internal fun testChatViewPreferences(): ChatViewPreferences =
    ChatViewPreferences(
        object : DataStore<Preferences> {
            override val data = MutableStateFlow(emptyPreferences())

            override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences = transform(data.value).also { data.value = it }
        },
    )

@RunWith(RobolectricTestRunner::class)
class ChatViewSessionTest {
    private val work = SavedChatView("work", "Work", BuiltInChatView.DMS_ONLY.rules, networkId = 1)
    private val saved = ChatViewsState(defaultId = work.id, custom = listOf(work))

    @Test
    fun `temporary All Chats and network survive task recreation but not a fresh start`() =
        runTest {
            val preferences = testChatViewPreferences()
            val task = SavedStateHandle()
            val views = ChatViewSessions(task, preferences)
            assertEquals("all", views.state.first().activeId)
            views.update { it.withSaved(saved) }
            assertEquals("all", views.state.first().activeId)
            assertFalse(views.state.first().atDefault)
            views.update { it.selectNetwork(2) }
            val restored = ChatViewSessions(SavedStateHandle(task.keys().associateWith { task.get<Any?>(it) }), preferences)
            assertEquals("all", restored.state.first().activeId)
            assertEquals(2L, restored.state.first().networkId)
            assertEquals(saved, preferences.state.first())
            val startup = ChatViewSessions(SavedStateHandle(), preferences).state.first()
            assertTrue(startup.atDefault)
            assertEquals(work.id, startup.activeId)
            assertEquals(1L, startup.networkId)
            restored.update { it.select(it.saved.defaultId) }
            assertTrue(restored.state.first().atDefault)
            assertEquals(1L, restored.state.first().networkId)
        }

    @Test
    fun `scoped activity defaults restore the task network only on recreation`() =
        runTest {
            for (preset in listOf(BuiltInChatView.UNREAD, BuiltInChatView.DRAFTS, BuiltInChatView.NEEDS_SENDING_ATTENTION)) {
                val preferences = testChatViewPreferences()
                preferences.update { saved }
                val task = SavedStateHandle()
                val views = ChatViewSessions(task, preferences)
                val workScope = views.state.first().networkId
                views.update { it.select(preset.id, workScope) }
                assertEquals(work.id, preferences.state.first().defaultId)
                views.update { it.setDefault(preset.id) }
                val restored = ChatViewSessions(SavedStateHandle(task.keys().associateWith { task.get<Any?>(it) }), preferences).state.first()
                assertEquals(preset.rules, restored.activeRules)
                assertEquals(1L, restored.networkId)
                assertFalse(restored.atDefault)
                val startup = ChatViewSessions(SavedStateHandle(), preferences).state.first()
                assertEquals(preset.id, startup.activeId)
                assertNull(startup.networkId)
                assertTrue(startup.atDefault)
            }
        }

    @Test
    fun `legacy scoped task and explicit All Networks override restore without changing the preset`() =
        runTest {
            val preferences = testChatViewPreferences()
            preferences.update { saved }
            val task = SavedStateHandle(mapOf("selected_network" to 2L))
            val views = ChatViewSessions(task, preferences)
            val legacy = views.state.first()
            assertEquals(work.id, legacy.activeId)
            assertEquals(2L, legacy.networkId)
            views.update { it.selectNetwork(null) }
            val restored = ChatViewSessions(SavedStateHandle(task.keys().associateWith { task.get<Any?>(it) }), preferences).state.first()
            assertNull(restored.networkId)
            assertFalse(restored.atDefault)
            assertEquals(work.rules, restored.activeRules)
            assertEquals(1L, restored.select("bots").select(work.id).networkId)
            assertEquals(saved, preferences.state.first())
        }

    @Test
    fun `pin changes leave temporary scope alone and choosing the active tab never resets an override`() {
        val session = ChatViewSession(saved, networkId = 2)
        val pinned =
            session
                .setPinned("all", true)
                .setPinned(work.id, true)
                .setPinned("unread", true)
                .setPinned("all", false)
        assertEquals(saved.copy(pinnedIds = listOf(work.id, "unread")), pinned.saved)
        assertEquals(work.id, pinned.activeId)
        assertEquals(2L, pinned.networkId)
        assertFalse(pinned.atDefault)
        assertEquals(pinned, pinned.choose(work.id))
        for (id in listOf("unread", "needs_sending_attention", "drafts")) {
            val scoped = pinned.choose(id)
            assertEquals(id, scoped.activeId)
            assertEquals(2L, scoped.networkId)
            assertNull(scoped.choose("all").networkId)
            assertTrue(scoped.choose(work.id).atDefault)
        }
        assertTrue(pinned.select(pinned.saved.defaultId).atDefault)
    }

    @Test
    fun `undo restores the pin beside surviving tabs without undoing new pins or session changes`() {
        val before = ChatViewSession(saved.copy(pinnedIds = listOf("all", "bots", work.id, "unread")), networkId = 2)
        val deleted = before.delete(work.id)
        assertEquals(listOf("all", "bots", "unread"), deleted.saved.pinnedIds)
        val undo = deleted.restore(work, before)
        assertEquals(before.saved, undo.saved)
        assertEquals(work.id, undo.activeId)
        assertEquals(2L, undo.networkId)
        val changed =
            deleted
                .setPinned("all", false)
                .setPinned("drafts", true)
                .setDefault("drafts")
                .choose("bots")
        val restored = changed.restore(work, before)
        assertEquals(listOf("bots", work.id, "unread", "drafts"), restored.saved.pinnedIds)
        assertEquals("drafts", restored.saved.defaultId)
        assertEquals("bots", restored.activeId)
        assertNull(restored.networkId)
        val withoutNext = changed.setPinned("unread", false).restore(work, before)
        assertEquals(listOf("bots", work.id, "drafts"), withoutNext.saved.pinnedIds)
    }

    @Test
    fun `deleting a default preserves a different active view and undo never supersedes later choices`() {
        val before = ChatViewSession(saved).select("bots").selectNetwork(2)
        val deleted = before.delete(work.id)
        assertEquals("all", deleted.saved.defaultId)
        assertEquals("bots", deleted.activeId)
        assertEquals(2L, deleted.networkId)
        val restored = deleted.restore(work, before)
        assertEquals(saved, restored.saved)
        assertEquals("bots", restored.activeId)
        val changed = deleted.setDefault("dms_only").setDefault("all").restore(work, before)
        assertEquals("all", changed.saved.defaultId)
        assertEquals(listOf(work), changed.saved.custom)
    }

    @Test
    fun `deleting an active view resets both parts and undo restores its temporary scope only when unchanged`() {
        val other = SavedChatView("other", "Other", BuiltInChatView.CHANNELS_ONLY.rules, networkId = 2)
        val before = ChatViewSession(saved.copy(custom = listOf(other, work))).select(other.id).selectNetwork(null)
        val deleted = before.delete(other.id)
        assertTrue(deleted.atDefault)
        assertEquals(1L, deleted.networkId)
        val restored = deleted.restore(other, before)
        assertEquals(other.id, restored.activeId)
        assertNull(restored.networkId)
        assertEquals(before.saved, restored.saved)
        val changed = deleted.selectNetwork(2).selectNetwork(1).restore(other, before)
        assertTrue(changed.atDefault)
        val both = ChatViewSession(saved, networkId = 2)
        val fallback = both.delete(work.id)
        assertTrue(fallback.atDefault)
        assertEquals("all", fallback.activeId)
        assertNull(fallback.networkId)
        val undo = fallback.restore(work, both)
        assertEquals(work.id, undo.saved.defaultId)
        assertEquals(work.id, undo.activeId)
        assertEquals(2L, undo.networkId)
    }

    @Test
    fun `keyboard follows grouped drawer order and a bouncer scope excludes unrelated and unavailable networks`() {
        val root = NetworkEntity(1, "Root", NetworkRole.BOUNCER_ROOT, host = "test.invalid", port = 6697, nick = "a", username = "a", realname = "A")
        val child = root.copy(id = 3, role = NetworkRole.BOUNCER_CHILD, parentId = 1, name = "Libera")
        val direct = root.copy(id = 2, role = NetworkRole.DIRECT, name = "Libera")
        val networks = listOf(root, direct, child)
        val dm = ChatListRow(1, 3, "Libera", "alice", BufferType.QUERY, false, false, null, null, 1, 0, 0)
        val source =
            ChatListSource(
                listOf(
                    dm.copy(bufferId = 2, networkId = 2),
                    dm,
                    dm.copy(bufferId = 3, type = BufferType.CHANNEL, displayName = "#work"),
                    dm.copy(bufferId = 4, networkId = 1, networkName = "Root"),
                ),
                emptyList(),
            )
        val rules = BuiltInChatView.ALL.rules.copy(groupBy = ChatViewGrouping.NETWORK_THEN_CHAT_TYPE, order = ChatViewOrder.CHANNELS_FIRST)
        val grouped = work.copy(rules = rules)
        val session = ChatViewSession(saved.copy(custom = listOf(grouped)))

        fun targets(views: ChatViewSession): List<Long> {
            val state =
                ChatListState(
                    rows = source.project(views.networkId, networks, false).active,
                    networks = networks,
                    drawerRows = buildDrawerRows(networks, source.rows, emptyMap()),
                    views = views,
                    loading = false,
                )
            return buildList {
                repeat(state.rows.size) {
                    add(checkNotNull(state.keyboardTarget(ChatKeyboardAction.NEXT, lastOrNull(), null, false)))
                }
            }
        }

        assertEquals(listOf(4L, 3L, 1L), targets(session))
        assertEquals(listOf(3L, 1L), targets(session.selectNetwork(3)))
        assertEquals(listOf(4L, 3L, 1L, 2L), targets(session.selectNetwork(null)))
        assertTrue(targets(session.selectNetwork(9)).isEmpty())
    }

    @Test
    fun `network then folder then view drive keyboard while mark read retains all ordinary scoped rows`() {
        val root = NetworkEntity(1, "Root", NetworkRole.BOUNCER_ROOT, host = "test.invalid", port = 6697, nick = "a", username = "a", realname = "A")
        val child = root.copy(id = 2, role = NetworkRole.BOUNCER_CHILD, parentId = 1, name = "Child")
        val direct = root.copy(id = 3, role = NetworkRole.DIRECT, name = "Direct")
        val networks = listOf(root, child, direct)
        val dm = ChatListRow(1, 2, "Child", "alice", BufferType.QUERY, false, false, null, null, 1, 0, 0, folderId = 7)
        val source =
            ChatListSource(
                listOf(
                    dm.copy(bufferId = 2, networkId = 3, networkName = "Direct", unreadCount = 1),
                    dm.copy(bufferId = 3, type = BufferType.CHANNEL, displayName = "#work", unreadCount = 3),
                    dm.copy(bufferId = 4, folderId = null, unreadCount = 2),
                    dm.copy(bufferId = 5, archived = true, unreadCount = 8),
                    dm,
                ),
                emptyList(),
            )

        fun list(views: ChatViewSession): ChatListState {
            val scope = source.project(views.networkId, networks, false)
            return ChatListState(
                rows = scope.active,
                archivedRows = scope.archived,
                source = source,
                networks = networks,
                views = views,
                folders = listOf(ChatFolderEntity(7, "Work", "work")),
                folderDisplayMode = FolderDisplayMode.TABS,
                loading = false,
            )
        }

        val state = list(ChatViewSession(saved))
        assertEquals(5, state.scopedUnreadCount)
        assertEquals(listOf(5L), state.archivedRows.map { it.bufferId })
        assertEquals(1L, state.keyboardTarget(ChatKeyboardAction.NEXT, null, 7, false))
        assertNull(state.keyboardTarget(ChatKeyboardAction.NEXT_UNREAD, null, 7, false))
        val unread = list(state.views.select(BuiltInChatView.UNREAD.id, state.selectedNetworkId))
        assertEquals(3L, unread.keyboardTarget(ChatKeyboardAction.NEXT, null, 7, false))
        assertNull(unread.keyboardTarget(ChatKeyboardAction.NEXT, 3, 7, false))
        val directOnly = list(unread.views.selectNetwork(3))
        assertEquals(2L, directOnly.keyboardTarget(ChatKeyboardAction.NEXT, null, 7, false))
        val missing = source.project(2, listOf(direct), false)
        assertTrue(missing.active.isEmpty())
        assertTrue(missing.archived.isEmpty())
    }
}
