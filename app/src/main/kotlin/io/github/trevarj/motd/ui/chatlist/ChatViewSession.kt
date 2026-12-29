package io.github.trevarj.motd.ui.chatlist

import androidx.lifecycle.SavedStateHandle
import io.github.trevarj.motd.data.prefs.BuiltInChatView
import io.github.trevarj.motd.data.prefs.ChatViewPreferences
import io.github.trevarj.motd.data.prefs.ChatViewsState
import io.github.trevarj.motd.data.prefs.SavedChatView
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class ChatViewSession(
    val saved: ChatViewsState = ChatViewsState(),
    val activeId: String = saved.defaultId,
    val networkId: Long? = saved.networkFor(activeId),
    private val revision: Long = 0,
) {
    val activeRules get() = checkNotNull(saved.rulesFor(activeId))
    val atDefault get() = activeId == saved.defaultId && networkId == saved.networkFor(activeId)

    fun choiceNetwork(id: String): Long? =
        when (id) {
            activeId, BuiltInChatView.UNREAD.id, BuiltInChatView.NEEDS_SENDING_ATTENTION.id, BuiltInChatView.DRAFTS.id -> networkId
            else -> saved.networkFor(id)
        }

    fun choose(id: String): ChatViewSession = select(id, choiceNetwork(id))

    fun select(
        id: String,
        network: Long? = saved.networkFor(id),
    ): ChatViewSession {
        if (saved.rulesFor(id) == null) return this
        if (id == activeId && network == networkId) return this
        return copy(activeId = id, networkId = network, revision = revision + 1)
    }

    fun selectNetwork(id: Long?): ChatViewSession = if (id == networkId) this else copy(networkId = id, revision = revision + 1)

    fun withSaved(next: ChatViewsState): ChatViewSession {
        if (next == saved) return this
        if (next.rulesFor(activeId) == null) return ChatViewSession(next, revision = revision + 1)
        val scope = if (networkId == saved.networkFor(activeId)) next.networkFor(activeId) else networkId
        return copy(saved = next, networkId = scope, revision = revision + 1)
    }

    fun setDefault(id: String): ChatViewSession = if (saved.rulesFor(id) == null) this else withSaved(saved.copy(defaultId = id))

    fun setPinned(
        id: String,
        pinned: Boolean,
    ): ChatViewSession {
        val ids = saved.pinnedIds
        if (pinned == (id in ids) || saved.rulesFor(id) == null) return this
        return withSaved(saved.copy(pinnedIds = if (pinned) ids + id else ids - id))
    }

    fun delete(id: String): ChatViewSession {
        val index = saved.custom.indexOfFirst { it.id == id }
        if (index < 0) return this
        return withSaved(
            saved.copy(
                custom = saved.custom.toMutableList().apply { removeAt(index) },
                defaultId = if (saved.defaultId == id) BuiltInChatView.ALL.id else saved.defaultId,
                pinnedIds = if (id in saved.pinnedIds) saved.pinnedIds - id else saved.pinnedIds,
            ),
        )
    }

    fun restore(
        view: SavedChatView,
        before: ChatViewSession,
    ): ChatViewSession {
        if (saved.rulesFor(view.id) != null) return this
        val index = before.saved.custom.indexOfFirst { it.id == view.id }
        val custom = saved.custom.toMutableList().apply { add(index.coerceIn(0, size), view) }
        if (this == before.delete(view.id)) {
            return before.copy(saved = before.saved.copy(custom = custom), revision = revision + 1)
        }
        return withSaved(saved.copy(custom = custom, pinnedIds = restorePin(view.id, before.saved.pinnedIds)))
    }

    private fun restorePin(
        id: String,
        previous: List<String>,
    ): List<String> {
        val pins = saved.pinnedIds
        val index = previous.indexOf(id)
        if (index < 0) return pins

        fun neighbor(range: IntProgression): Int? = range.firstNotNullOfOrNull { pins.indexOf(previous[it]).takeIf { position -> position >= 0 } }

        val position = neighbor(index + 1..previous.lastIndex) ?: neighbor(index - 1 downTo 0)?.plus(1) ?: 0
        return pins.toMutableList().apply { add(position, id) }
    }
}

internal typealias UpdateViews = ((ChatViewSession) -> ChatViewSession) -> Unit

internal class ChatViewSessions(
    private val handle: SavedStateHandle,
    private val preferences: ChatViewPreferences,
) {
    private val changes = Mutex()
    private val current = MutableStateFlow<ChatViewSession?>(null)
    val state =
        current
            .onStart {
                changes.withLock {
                    val saved = preferences.state.first()
                    val previous = current.value
                    if (previous != null) {
                        publish(previous.withSaved(saved))
                    } else {
                        val id = handle.get<String>(VIEW)
                        val legacyNetwork = handle.remove<Long>(LEGACY_NETWORK)
                        val restored =
                            when {
                                id == null && legacyNetwork != null -> ChatViewSession(saved, networkId = legacyNetwork)
                                id == null || saved.rulesFor(id) == null -> ChatViewSession(saved)
                                handle.contains(NETWORK) -> ChatViewSession(saved, id, handle.get<Long>(NETWORK))
                                else -> ChatViewSession(saved, id)
                            }
                        publish(restored)
                    }
                }
            }.filterNotNull()

    suspend fun update(transform: (ChatViewSession) -> ChatViewSession) {
        changes.withLock {
            val previous = current.value ?: return
            var next = transform(previous)
            if (next.saved != previous.saved) {
                preferences.update { latest ->
                    if (latest != previous.saved) next = transform(previous.withSaved(latest))
                    next.saved
                }
            }
            publish(next)
        }
    }

    private fun publish(session: ChatViewSession) {
        handle[VIEW] = session.activeId
        if (session.networkId == session.saved.networkFor(session.activeId)) {
            handle.remove<Long>(NETWORK)
        } else {
            handle[NETWORK] = session.networkId
        }
        current.value = session
    }

    private companion object {
        const val VIEW = "session_view"
        const val NETWORK = "session_network_override"
        const val LEGACY_NETWORK = "selected_network"
    }
}
