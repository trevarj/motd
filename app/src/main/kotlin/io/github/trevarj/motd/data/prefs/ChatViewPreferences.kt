package io.github.trevarj.motd.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
enum class ChatViewType { ALL, DMS, CHANNELS }

@Serializable
enum class ChatViewBots { INCLUDE, EXCLUDE, ONLY }

@Serializable
enum class ChatViewActivity { ANY, UNREAD, MENTIONS, NEEDS_ATTENTION, NEEDS_SENDING_ATTENTION, DRAFTS }

@Serializable
enum class ChatViewOrder { RECENT, DMS_FIRST, CHANNELS_FIRST, UNREAD_FIRST, MENTIONS_FIRST, NAME }

@Serializable
enum class ChatViewGrouping(
    val byNetwork: Boolean,
    val byType: Boolean,
) {
    NONE(false, false),
    CHAT_TYPE(false, true),
    NETWORK(true, false),
    NETWORK_THEN_CHAT_TYPE(true, true),
}

@Serializable
enum class ChatViewMute { ANY, UNMUTED, MUTED }

@Serializable
enum class ChatViewPriority { ANY, ANCHORED, PINNED, NEITHER }

@Serializable
enum class ChatViewFolder { ANY, IN_FOLDER, NO_FOLDER }

@Serializable
enum class ChatViewLatest { ANY, VOICE }

@Serializable
data class ChatViewRules(
    val type: ChatViewType = ChatViewType.ALL,
    val bots: ChatViewBots = ChatViewBots.INCLUDE,
    val activity: ChatViewActivity = ChatViewActivity.ANY,
    val order: ChatViewOrder = ChatViewOrder.RECENT,
    val mute: ChatViewMute = ChatViewMute.ANY,
    val priority: ChatViewPriority = ChatViewPriority.ANY,
    val folder: ChatViewFolder = ChatViewFolder.ANY,
    val latest: ChatViewLatest = ChatViewLatest.ANY,
    val groupBy: ChatViewGrouping = ChatViewGrouping.NONE,
)

enum class BuiltInChatView(
    val id: String,
    val rules: ChatViewRules,
) {
    ALL("all", ChatViewRules()),
    DMS_FIRST("dms_first", ChatViewRules(order = ChatViewOrder.DMS_FIRST)),
    DMS_ONLY("dms_only", ChatViewRules(type = ChatViewType.DMS)),
    CHANNELS_ONLY("channels_only", ChatViewRules(type = ChatViewType.CHANNELS)),
    UNREAD("unread", ChatViewRules(activity = ChatViewActivity.UNREAD)),
    NEEDS_ATTENTION("needs_attention", ChatViewRules(activity = ChatViewActivity.NEEDS_ATTENTION)),
    BOTS("bots", ChatViewRules(bots = ChatViewBots.ONLY)),
    NEEDS_SENDING_ATTENTION("needs_sending_attention", ChatViewRules(activity = ChatViewActivity.NEEDS_SENDING_ATTENTION)),
    DRAFTS("drafts", ChatViewRules(activity = ChatViewActivity.DRAFTS)),
}

@Serializable
data class SavedChatView(
    val id: String,
    val name: String,
    val rules: ChatViewRules,
    val networkId: Long? = null,
)

data class ChatViewsState(
    val defaultId: String = BuiltInChatView.ALL.id,
    val builtIns: List<BuiltInChatView> = BuiltInChatView.entries,
    val custom: List<SavedChatView> = emptyList(),
    val botOverrides: Map<Long, Boolean> = emptyMap(),
    val pinnedIds: List<String> = emptyList(),
) {
    fun rulesFor(id: String): ChatViewRules? = builtInsById[id]?.rules ?: custom.firstOrNull { it.id == id }?.rules

    fun networkFor(id: String): Long? = custom.firstOrNull { it.id == id }?.networkId
}

internal const val CHAT_VIEW_NAME_LIMIT = 64
internal val CHAT_VIEWS_KEY = stringPreferencesKey("chat_views_v1")
private val viewsJson = Json { ignoreUnknownKeys = true }
private val builtInsById = BuiltInChatView.entries.associateBy { it.id }

internal fun isValidChatViewName(name: String): Boolean = name.isNotBlank() && name.length <= CHAT_VIEW_NAME_LIMIT && name.none { it.isISOControl() || it == '\u2028' || it == '\u2029' }

private fun ChatViewsState.normalized(): ChatViewsState {
    val order = linkedSetOf(BuiltInChatView.ALL)
    for (view in builtIns) {
        if (view == BuiltInChatView.NEEDS_ATTENTION && BuiltInChatView.UNREAD !in builtIns) order.add(BuiltInChatView.UNREAD)
        order.add(view)
    }
    order.addAll(BuiltInChatView.entries)
    val ids = builtInsById.keys.toHashSet()
    val valid =
        custom.mapNotNull { view ->
            val name = view.name.trim()
            if (view.id.isEmpty() || view.id.any { it.isWhitespace() || it.isISOControl() }) return@mapNotNull null
            if (!isValidChatViewName(name) || !ids.add(view.id)) return@mapNotNull null
            if (name == view.name) view else view.copy(name = name)
        }
    return ChatViewsState(
        defaultId = if (defaultId in ids) defaultId else BuiltInChatView.ALL.id,
        builtIns = order.toList(),
        custom = valid,
        botOverrides = if (botOverrides.keys.all { it > 0 }) botOverrides else botOverrides.filterKeys { it > 0 },
        pinnedIds = pinnedIds.filter(ids::remove),
    )
}

private fun ChatViewsState.encode(): String =
    buildJsonObject {
        put("defaultId", defaultId)
        putJsonArray("builtIns") { builtIns.forEach { add(it.id) } }
        put("custom", viewsJson.encodeToJsonElement(custom))
        put("botOverrides", viewsJson.encodeToJsonElement(botOverrides))
        put("pinnedIds", viewsJson.encodeToJsonElement(pinnedIds))
    }.toString()

private val JsonElement?.stringValue: String?
    get() = (this as? JsonPrimitive)?.takeIf { it.isString }?.content

private fun decodeBotOverrides(element: JsonElement?): Map<Long, Boolean> {
    if (element !is JsonObject) return emptyMap()
    return buildMap {
        for ((key, value) in element) {
            val id = key.toLongOrNull() ?: continue
            if (id <= 0 || value !is JsonPrimitive || value.isString) continue
            put(id, value.content.toBooleanStrictOrNull() ?: continue)
        }
    }
}

private fun JsonObject.migrateLegacyRules(): JsonObject {
    val rules = this["rules"] as? JsonObject ?: return this
    val bots = rules["type"].stringValue == "BOTS"
    val groupByType = "groupBy" !in rules && rules["groupByType"] == JsonPrimitive(true)
    if (!bots && !groupByType) return this
    val migrated = rules.toMutableMap()
    if (bots) {
        migrated["type"] = JsonPrimitive(ChatViewType.ALL.name)
        migrated["bots"] = JsonPrimitive(ChatViewBots.ONLY.name)
    }
    if (groupByType) migrated["groupBy"] = JsonPrimitive(ChatViewGrouping.CHAT_TYPE.name)
    return JsonObject(this + ("rules" to JsonObject(migrated)))
}

private fun decodeChatViews(raw: String?): ChatViewsState {
    if (raw == null) return ChatViewsState()
    val root =
        try {
            viewsJson.parseToJsonElement(raw) as? JsonObject ?: return ChatViewsState()
        } catch (_: SerializationException) {
            return ChatViewsState()
        }
    val builtIns = (root["builtIns"] as? JsonArray).orEmpty().mapNotNull { it.stringValue?.let(builtInsById::get) }
    val custom =
        (root["custom"] as? JsonArray).orEmpty().mapNotNull { element ->
            if (element !is JsonObject) return@mapNotNull null
            try {
                viewsJson.decodeFromJsonElement<SavedChatView>(element.migrateLegacyRules())
            } catch (_: SerializationException) {
                null
            }
        }
    return ChatViewsState(
        defaultId = root["defaultId"].stringValue ?: root["activeId"].stringValue ?: BuiltInChatView.ALL.id,
        builtIns = builtIns,
        custom = custom,
        botOverrides = decodeBotOverrides(root["botOverrides"]),
        pinnedIds = (root["pinnedIds"] as? JsonArray).orEmpty().mapNotNull { it.stringValue },
    ).normalized()
}

@Singleton
class ChatViewPreferences
    internal constructor(
        private val store: DataStore<Preferences>,
    ) {
        @Inject
        constructor(
            @ApplicationContext context: Context,
        ) : this(context.settingsDataStore)

        val state: Flow<ChatViewsState> =
            store.data
                .map { it[CHAT_VIEWS_KEY] }
                .distinctUntilChanged()
                .map(::decodeChatViews)

        suspend fun update(transform: (ChatViewsState) -> ChatViewsState) {
            store.edit { preferences ->
                preferences[CHAT_VIEWS_KEY] = transform(decodeChatViews(preferences[CHAT_VIEWS_KEY])).normalized().encode()
            }
        }
    }
