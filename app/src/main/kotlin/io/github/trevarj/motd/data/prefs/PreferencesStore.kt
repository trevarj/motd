package io.github.trevarj.motd.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.trevarj.motd.data.db.MessageKind
import io.github.trevarj.motd.irc.proto.IrcIdentityRules
import io.github.trevarj.motd.service.DeliveryMode
import io.github.trevarj.motd.service.NotificationPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import javax.inject.Inject
import javax.inject.Singleton

// Single Preferences DataStore named "settings" shared by SettingsRepository, PushPrefs, and the
// internal STS-policy accessor. Property delegate scopes one instance per process.
internal val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

internal object PrefKeys {
    val THEME_MODE = stringPreferencesKey("theme_mode")
    val DYNAMIC_COLOR = stringPreferencesKey("dynamic_color")
    val DELIVERY_MODE = stringPreferencesKey("delivery_mode")
    val NOTIFICATION_PREVIEW = stringPreferencesKey("notification_preview")
    val QUIET_HOURS_ENABLED = booleanPreferencesKey("quiet_hours_enabled")
    val QUIET_HOURS_START_MINUTE = intPreferencesKey("quiet_hours_start_minute")
    val QUIET_HOURS_END_MINUTE = intPreferencesKey("quiet_hours_end_minute")
    val SUPPRESS_ALERTS_WHILE_AWAY = booleanPreferencesKey("suppress_alerts_while_away")
    val HIDE_RECENTS_PREVIEWS = booleanPreferencesKey("hide_recents_previews")
    val PUSH_ENDPOINTS = stringPreferencesKey("push_endpoints")
    val EMBEDDED_INSTANCES = stringPreferencesKey("push_embedded_instances")
    val PUSH_KEYS = stringPreferencesKey("push_keys")
    val STS_POLICIES = stringPreferencesKey("sts_policies")
    val CERT_PINS = stringPreferencesKey("cert_pins")

    // Round 4
    val LAYOUT_DENSITY = stringPreferencesKey("layout_density")
    val COMPACT_NICK_BRACKETS = stringPreferencesKey("compact_nick_brackets")
    val SHOW_CHANNEL_PREFIXES = stringPreferencesKey("show_channel_prefixes")
    val FOLDER_DISPLAY_MODE = stringPreferencesKey("folder_display_mode")
    val SHOW_FOLDER_CHATS_IN_ALL = stringPreferencesKey("show_folder_chats_in_all")
    val SEASONAL_WORDMARKS_ENABLED = stringPreferencesKey("seasonal_wordmarks_enabled")
    val CHAT_LIST_SWIPE_ACTION = stringPreferencesKey("chat_list_swipe_action")
    val MENTIONS_ENABLED = stringPreferencesKey("mentions_enabled")
    val MENTIONS_PLACEMENT = stringPreferencesKey("mentions_placement")
    val MENTIONS_HIDE_BOT_SENDERS = booleanPreferencesKey("mentions_hide_bot_senders")
    val KEYWORD_HIGHLIGHT_RULES = stringPreferencesKey("keyword_highlight_rules")
    val NICK_COLORS_ENABLED = stringPreferencesKey("nick_colors_enabled")
    val NICK_COLOR_PALETTE = stringPreferencesKey("nick_color_palette")
    val NICK_MENTION_STYLE = stringPreferencesKey("nick_mention_style")
    val TYPING_INDICATOR_PLACEMENT = stringPreferencesKey("typing_indicator_placement")
    val NICKNAME_TAP_ACTION = stringPreferencesKey("nickname_tap_action")
    val PROFILE_DISPLAY_NAME_FIRST = booleanPreferencesKey("profile_display_name_first")
    val NICK_COLOR_OVERRIDES = stringPreferencesKey("nick_color_overrides")
    val FRIEND_NICKS = stringPreferencesKey("friend_nicks")
    val FOOL_NICKS = stringPreferencesKey("fool_nicks")
    val FOOLS_MODE = stringPreferencesKey("fools_mode")
    val FOOL_PREFERENCES = stringPreferencesKey("fool_preferences")
    val FOOL_ACCOUNTS = stringPreferencesKey("fool_accounts")

    /** Superseded by [PRESENCE_MODE]; still read so an existing hide/show choice is honored. */
    val SHOW_JOIN_PART_QUIT = stringPreferencesKey("show_join_part_quit")
    val PRESENCE_MODE = stringPreferencesKey("presence_mode")
    val CUSTOM_PRESENCE_KINDS = stringPreferencesKey("custom_presence_kinds")
    val SHOW_MODE_CHANGES = stringPreferencesKey("show_mode_changes")
    val SHOW_REDACTED_MESSAGES = stringPreferencesKey("show_redacted_messages")
    val REVEAL_SAME_COLOR_IRC_TEXT = stringPreferencesKey("reveal_same_color_irc_text")
    val CHAT_LIST_MESSAGES_ONLY = stringPreferencesKey("chat_list_messages_only")
    val SEND_TYPING_INDICATORS = stringPreferencesKey("send_typing_indicators")
    val SHOW_TYPING_INDICATORS = stringPreferencesKey("show_typing_indicators")
    val AVATAR_STYLE = stringPreferencesKey("avatar_style")
    val CHAT_WALLPAPER = stringPreferencesKey("chat_wallpaper")
    val SHOW_COMPOSER_EMOJI = stringPreferencesKey("show_composer_emoji")
    val SHOW_COMPOSER_FORMATTING_TOOLS = stringPreferencesKey("show_composer_formatting_tools")
    val SHOW_VOICE_MESSAGE_BUTTON = stringPreferencesKey("show_voice_message_button")
    val CHAT_SOUNDS_ENABLED = stringPreferencesKey("chat_sounds_enabled")
    val HISTORY_SYNC_DEPTH = stringPreferencesKey("history_sync_depth")
    val HISTORY_SYNC_MODE = stringPreferencesKey("history_sync_mode")
    val HISTORY_RETENTION = stringPreferencesKey("history_retention")
    val HISTORY_RETENTION_CUSTOM_ROWS = stringPreferencesKey("history_retention_custom_rows")
    val AUTO_COMPACT_MB = stringPreferencesKey("auto_compact_mb")
    val AUTO_AWAY_ENABLED = stringPreferencesKey("auto_away_enabled")
    val AUTO_AWAY_MINUTES = stringPreferencesKey("auto_away_minutes")
    val AUTO_AWAY_MESSAGE = stringPreferencesKey("auto_away_message")
}

// Nick settings JSON codecs, independently testable without DataStore.

private val nickJson = Json { ignoreUnknownKeys = true }

/** Decode a JSON array of nicks into a set; garbage/absent -> empty. */
internal fun decodeNickSet(raw: String?): Set<String> {
    if (raw == null) return emptySet()
    return runCatching {
        val arr = nickJson.parseToJsonElement(raw) as JsonArray
        arr.map { (it as JsonPrimitive).content }.toSet()
    }.getOrDefault(emptySet())
}

/** Encode a set of nicks as a JSON array (insertion order). */
internal fun encodeNickSet(nicks: Set<String>): String = buildJsonArray { for (n in nicks) add(JsonPrimitive(n)) }.toString()

/** Decode legacy hues and tagged exact colors; garbage -> empty. */
internal fun decodeNickColorOverrides(raw: String?): Map<String, Int> {
    if (raw == null) return emptyMap()
    return runCatching {
        val obj = nickJson.parseToJsonElement(raw) as JsonObject
        obj.entries.associate { (k, v) -> k to NickColorOverride.normalize(v.jsonPrimitive.int) }
    }.getOrDefault(emptyMap())
}

internal fun encodeNickColorOverrides(map: Map<String, Int>): String = buildJsonObject { map.forEach { (nick, value) -> put(nick, NickColorOverride.normalize(value)) } }.toString()

/** Fail closed per record; unknown visibility is inheritance, not a lost valid permission. */
internal fun decodeFoolPreferences(
    raw: String?,
    fools: Set<String>,
    globalMode: FoolsMode,
): Map<String, FoolPreferences> {
    val entries = runCatching { nickJson.parseToJsonElement(raw ?: return emptyMap()) as JsonObject }.getOrNull() ?: return emptyMap()
    val result = mutableMapOf<String, FoolPreferences>()
    for ((nick, value) in entries) {
        val key = normalizeNick(nick)
        if (key !in fools) continue
        val preferences = decodeFoolPreferenceRecord(value)
        result[key] = result[key]?.merge(preferences, globalMode) ?: preferences
    }
    return result.filterValues { it != FoolPreferences() }
}

internal fun encodeFoolPreferences(preferences: Map<String, FoolPreferences>): String =
    buildJsonObject {
        for ((key, value) in preferences) {
            if (value == FoolPreferences()) continue
            put(key, encodeFoolPreferenceRecord(value))
        }
    }.toString()

private fun decodeFoolPreferenceRecord(value: JsonElement): FoolPreferences =
    runCatching {
        val record = value as JsonObject

        fun permission(name: String): Boolean {
            val primitive = record[name] ?: return false
            require(primitive is JsonPrimitive && !primitive.isString)
            return requireNotNull(primitive.booleanOrNull)
        }
        val visibility = record["visibility"]
        require(visibility == null || visibility == JsonNull || (visibility is JsonPrimitive && visibility.isString))
        FoolPreferences(
            visibility = (visibility as? JsonPrimitive)?.content?.let { runCatching { FoolsMode.valueOf(it) }.getOrNull() },
            notifyMentions = permission("notifyMentions"),
            notifyDirectMessages = permission("notifyDirectMessages"),
        )
    }.getOrElse { FoolPreferences() }

private fun encodeFoolPreferenceRecord(value: FoolPreferences): JsonObject =
    buildJsonObject {
        value.visibility?.let { put("visibility", it.name) }
        put("notifyMentions", value.notifyMentions)
        put("notifyDirectMessages", value.notifyDirectMessages)
    }

internal fun decodeFoolAccounts(raw: String?): Map<Long, Map<String, FoolPreferences>> {
    val networks = runCatching { nickJson.parseToJsonElement(raw ?: return emptyMap()) as JsonObject }.getOrNull() ?: return emptyMap()
    return buildMap {
        for ((key, value) in networks) {
            val id = key.toLongOrNull() ?: continue
            if (id <= 0 || key != id.toString() || value !is JsonObject) continue
            val accounts =
                buildMap {
                    for ((account, preferences) in value) {
                        if (isFoolAccountName(account)) put(account, decodeFoolPreferenceRecord(preferences))
                    }
                }
            if (accounts.isNotEmpty()) put(id, accounts)
        }
    }
}

internal fun encodeFoolAccounts(accounts: Map<Long, Map<String, FoolPreferences>>): String =
    buildJsonObject {
        for ((networkId, entries) in accounts) {
            put(
                networkId.toString(),
                buildJsonObject {
                    for ((account, preferences) in entries) put(account, encodeFoolPreferenceRecord(preferences))
                },
            )
        }
    }.toString()

// Implements SettingsRepository, PushPrefs, and exposes STS-policy JSON storage (internal, for
// WP5) all over the one DataStore. Constructor-injectable so WP10 can rebind the interfaces.
@Singleton
class DataStoreSettingsRepository
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) : SettingsRepository,
        FoolNickRenamer,
        FoolAccountStore,
        PushPrefs,
        CertTrustStore {
        private val store get() = context.settingsDataStore
        private val json = Json { ignoreUnknownKeys = true }

        @Volatile
        private var keywordRuleSnapshot: Pair<String, List<KeywordHighlightRule>>? = null

        // -- SettingsRepository --

        override val notificationPreview: Flow<NotificationPreview> =
            store.data.map { notificationPreviewFromPreference(it[PrefKeys.NOTIFICATION_PREVIEW]) }.distinctUntilChanged()

        override val keywordHighlightRules: Flow<List<KeywordHighlightRule>> =
            store.data
                .map { it[PrefKeys.KEYWORD_HIGHLIGHT_RULES] }
                .distinctUntilChanged()
                .map(::decodeKeywordHighlightRules)

        internal val hideRecentsPreviews: Flow<Boolean> =
            store.data.map { it[PrefKeys.HIDE_RECENTS_PREVIEWS] ?: false }.distinctUntilChanged()

        override val settings: Flow<Settings> =
            store.data.map { prefs ->
                val fools = decodeNickSet(prefs[PrefKeys.FOOL_NICKS])
                val foolsMode = foolsModeFromPreference(prefs[PrefKeys.FOOLS_MODE], fools)
                Settings(
                    themeMode =
                        prefs[PrefKeys.THEME_MODE]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
                            ?: ThemeMode.SYSTEM,
                    dynamicColor = prefs[PrefKeys.DYNAMIC_COLOR]?.toBooleanStrictOrNull() ?: true,
                    deliveryMode =
                        prefs[PrefKeys.DELIVERY_MODE]?.let { runCatching { DeliveryMode.valueOf(it) }.getOrNull() }
                            ?: DeliveryMode.PERSISTENT_SOCKET,
                    notificationPreview = notificationPreviewFromPreference(prefs[PrefKeys.NOTIFICATION_PREVIEW]),
                    quietHoursEnabled = prefs[PrefKeys.QUIET_HOURS_ENABLED] ?: false,
                    quietHoursStartMinute = prefs[PrefKeys.QUIET_HOURS_START_MINUTE]?.takeIf { it in 0..1439 } ?: DEFAULT_QUIET_HOURS_START_MINUTE,
                    quietHoursEndMinute = prefs[PrefKeys.QUIET_HOURS_END_MINUTE]?.takeIf { it in 0..1439 } ?: DEFAULT_QUIET_HOURS_END_MINUTE,
                    suppressAlertsWhileAway = prefs[PrefKeys.SUPPRESS_ALERTS_WHILE_AWAY] ?: false,
                    hideRecentsPreviews = prefs[PrefKeys.HIDE_RECENTS_PREVIEWS] ?: false,
                    // Round 4: invalid enum strings fall back to defaults.
                    layoutDensity =
                        prefs[PrefKeys.LAYOUT_DENSITY]?.let { runCatching { LayoutDensity.valueOf(it) }.getOrNull() }
                            ?: LayoutDensity.COMFORTABLE,
                    compactNickBrackets =
                        prefs[PrefKeys.COMPACT_NICK_BRACKETS]?.let { runCatching { CompactNickBrackets.valueOf(it) }.getOrNull() }
                            ?: CompactNickBrackets.ANGLE,
                    showChannelPrefixes = prefs[PrefKeys.SHOW_CHANNEL_PREFIXES]?.toBooleanStrictOrNull() ?: false,
                    nickColorsEnabled = prefs[PrefKeys.NICK_COLORS_ENABLED]?.toBooleanStrictOrNull() ?: true,
                    nickColorPalette = nickColorPaletteFromPreference(prefs[PrefKeys.NICK_COLOR_PALETTE]),
                    nickMentionStyle = nickMentionStyleFromPreference(prefs[PrefKeys.NICK_MENTION_STYLE]),
                    nicknameTapAction = nicknameTapActionFromPreference(prefs[PrefKeys.NICKNAME_TAP_ACTION]),
                    profileDisplayNameFirst = prefs[PrefKeys.PROFILE_DISPLAY_NAME_FIRST] ?: false,
                    nickColorOverrides = decodeNickColorOverrides(prefs[PrefKeys.NICK_COLOR_OVERRIDES]),
                    friends = decodeNickSet(prefs[PrefKeys.FRIEND_NICKS]),
                    fools = fools,
                    foolPreferences = decodeFoolPreferences(prefs[PrefKeys.FOOL_PREFERENCES], fools, foolsMode),
                    foolAccounts = decodeFoolAccounts(prefs[PrefKeys.FOOL_ACCOUNTS]),
                    foolsMode = foolsMode,
                    presenceMode =
                        presenceModeFromPreference(
                            prefs[PrefKeys.PRESENCE_MODE],
                            prefs[PrefKeys.SHOW_JOIN_PART_QUIT],
                        ),
                    customPresenceKinds = customPresenceKindsFromPreference(prefs[PrefKeys.CUSTOM_PRESENCE_KINDS]),
                    showModeChanges = prefs[PrefKeys.SHOW_MODE_CHANGES]?.toBooleanStrictOrNull() ?: true,
                    showRedactedMessages = prefs[PrefKeys.SHOW_REDACTED_MESSAGES]?.toBooleanStrictOrNull() ?: true,
                    revealSameColorIrcText = prefs[PrefKeys.REVEAL_SAME_COLOR_IRC_TEXT]?.toBooleanStrictOrNull() ?: false,
                    chatListMessagesOnly = prefs[PrefKeys.CHAT_LIST_MESSAGES_ONLY]?.toBooleanStrictOrNull() ?: true,
                    sendTypingIndicators = prefs[PrefKeys.SEND_TYPING_INDICATORS]?.toBooleanStrictOrNull() ?: true,
                    showTypingIndicators = prefs[PrefKeys.SHOW_TYPING_INDICATORS]?.toBooleanStrictOrNull() ?: true,
                    typingIndicatorPlacement = typingIndicatorPlacementFromPreference(prefs[PrefKeys.TYPING_INDICATOR_PLACEMENT]),
                    avatarStyle = avatarStyleFromPreference(prefs[PrefKeys.AVATAR_STYLE]),
                    chatWallpaper =
                        prefs[PrefKeys.CHAT_WALLPAPER]?.let { runCatching { ChatWallpaper.valueOf(it) }.getOrNull() }
                            ?: ChatWallpaper.NONE,
                    showComposerEmoji = prefs[PrefKeys.SHOW_COMPOSER_EMOJI]?.toBooleanStrictOrNull() ?: true,
                    showComposerFormattingTools =
                        prefs[PrefKeys.SHOW_COMPOSER_FORMATTING_TOOLS]?.toBooleanStrictOrNull() ?: true,
                    showVoiceMessageButton = prefs[PrefKeys.SHOW_VOICE_MESSAGE_BUTTON]?.toBooleanStrictOrNull() ?: true,
                    chatSoundsEnabled = prefs[PrefKeys.CHAT_SOUNDS_ENABLED]?.toBooleanStrictOrNull() ?: true,
                    historySyncDepth =
                        prefs[PrefKeys.HISTORY_SYNC_DEPTH]
                            ?.let { runCatching { HistorySyncDepth.valueOf(it) }.getOrNull() }
                            ?: HistorySyncDepth.MONTH,
                    historySyncMode = historySyncModeFromPreference(prefs[PrefKeys.HISTORY_SYNC_MODE]),
                    historyRetention =
                        prefs[PrefKeys.HISTORY_RETENTION]
                            ?.let { runCatching { HistoryRetention.valueOf(it) }.getOrNull() }
                            ?: HistoryRetention.OFF,
                    historyRetentionCustomRows =
                        prefs[PrefKeys.HISTORY_RETENTION_CUSTOM_ROWS]
                            ?.toIntOrNull()
                            ?.coerceAtLeast(MIN_CUSTOM_RETENTION_ROWS)
                            ?: 1_000,
                    autoCompactMb = autoCompactMbFromPreference(prefs[PrefKeys.AUTO_COMPACT_MB]?.toIntOrNull()),
                    autoAwayEnabled = prefs[PrefKeys.AUTO_AWAY_ENABLED]?.toBooleanStrictOrNull() ?: false,
                    autoAwayMinutes = autoAwayMinutesFromPreference(prefs[PrefKeys.AUTO_AWAY_MINUTES]?.toIntOrNull()),
                    autoAwayMessage = prefs[PrefKeys.AUTO_AWAY_MESSAGE].orEmpty(),
                    folderDisplayMode = folderDisplayModeFromPreference(prefs[PrefKeys.FOLDER_DISPLAY_MODE]),
                    showFolderChatsInAll = prefs[PrefKeys.SHOW_FOLDER_CHATS_IN_ALL]?.toBooleanStrictOrNull() ?: true,
                    seasonalWordmarksEnabled = prefs[PrefKeys.SEASONAL_WORDMARKS_ENABLED]?.toBooleanStrictOrNull() ?: true,
                    chatListSwipeAction = chatListSwipeActionFromPreference(prefs[PrefKeys.CHAT_LIST_SWIPE_ACTION]),
                    mentionsEnabled = mentionsEnabledFromPreference(prefs[PrefKeys.MENTIONS_ENABLED]),
                    mentionsPlacement = mentionsPlacementFromPreference(prefs[PrefKeys.MENTIONS_PLACEMENT]),
                    mentionsHideBotSenders = prefs[PrefKeys.MENTIONS_HIDE_BOT_SENDERS] ?: false,
                    keywordHighlightRules = decodeKeywordHighlightRules(prefs[PrefKeys.KEYWORD_HIGHLIGHT_RULES]),
                )
            }

        override suspend fun setThemeMode(m: ThemeMode) {
            store.edit { it[PrefKeys.THEME_MODE] = m.name }
        }

        override suspend fun setDynamicColor(enabled: Boolean) {
            store.edit { it[PrefKeys.DYNAMIC_COLOR] = enabled.toString() }
        }

        override suspend fun setDeliveryMode(m: DeliveryMode) {
            store.edit { it[PrefKeys.DELIVERY_MODE] = m.name }
        }

        override suspend fun setNotificationPreview(preview: NotificationPreview) {
            store.edit { it[PrefKeys.NOTIFICATION_PREVIEW] = preview.name }
        }

        override suspend fun setQuietHoursEnabled(enabled: Boolean) {
            store.edit { it[PrefKeys.QUIET_HOURS_ENABLED] = enabled }
        }

        override suspend fun setQuietHoursStartMinute(minute: Int) {
            require(minute in 0..1439)
            store.edit { it[PrefKeys.QUIET_HOURS_START_MINUTE] = minute }
        }

        override suspend fun setQuietHoursEndMinute(minute: Int) {
            require(minute in 0..1439)
            store.edit { it[PrefKeys.QUIET_HOURS_END_MINUTE] = minute }
        }

        override suspend fun setSuppressAlertsWhileAway(enabled: Boolean) {
            store.edit { it[PrefKeys.SUPPRESS_ALERTS_WHILE_AWAY] = enabled }
        }

        internal suspend fun setHideRecentsPreviews(hide: Boolean) {
            store.edit { it[PrefKeys.HIDE_RECENTS_PREVIEWS] = hide }
        }

        private fun notificationPreviewFromPreference(value: String?): NotificationPreview =
            if (value == null) {
                NotificationPreview.FULL
            } else {
                NotificationPreview.entries.firstOrNull { it.name == value } ?: NotificationPreview.GENERIC
            }

        // -- Round 4: appearance/behavior settings --

        override suspend fun setLayoutDensity(d: LayoutDensity) {
            store.edit { it[PrefKeys.LAYOUT_DENSITY] = d.name }
        }

        override suspend fun setCompactNickBrackets(value: CompactNickBrackets) {
            store.edit { it[PrefKeys.COMPACT_NICK_BRACKETS] = value.name }
        }

        override suspend fun setShowChannelPrefixes(enabled: Boolean) {
            store.edit { it[PrefKeys.SHOW_CHANNEL_PREFIXES] = enabled.toString() }
        }

        override suspend fun setFolderDisplayMode(mode: FolderDisplayMode) {
            store.edit { it[PrefKeys.FOLDER_DISPLAY_MODE] = mode.name }
        }

        override suspend fun setShowFolderChatsInAll(enabled: Boolean) {
            store.edit { it[PrefKeys.SHOW_FOLDER_CHATS_IN_ALL] = enabled.toString() }
        }

        override suspend fun setSeasonalWordmarksEnabled(enabled: Boolean) {
            store.edit { it[PrefKeys.SEASONAL_WORDMARKS_ENABLED] = enabled.toString() }
        }

        override suspend fun setChatListSwipeAction(action: ChatListSwipeAction) {
            store.edit { it[PrefKeys.CHAT_LIST_SWIPE_ACTION] = action.name }
        }

        override suspend fun setMentionsEnabled(enabled: Boolean) {
            store.edit { it[PrefKeys.MENTIONS_ENABLED] = enabled.toString() }
        }

        override suspend fun setMentionsPlacement(placement: MentionsPlacement) {
            store.edit { it[PrefKeys.MENTIONS_PLACEMENT] = placement.name }
        }

        internal suspend fun setMentionsHideBotSenders(enabled: Boolean) {
            store.edit { it[PrefKeys.MENTIONS_HIDE_BOT_SENDERS] = enabled }
        }

        private fun decodeKeywordHighlightRules(raw: String?): List<KeywordHighlightRule> {
            if (raw == null) return emptyList()
            keywordRuleSnapshot?.let { if (it.first == raw) return it.second }
            val rules =
                try {
                    validateKeywordHighlightRules(json.decodeFromString(raw))
                } catch (_: IllegalArgumentException) {
                    emptyList()
                }
            keywordRuleSnapshot = raw to rules
            return rules
        }

        internal suspend fun setKeywordHighlightRules(rules: List<KeywordHighlightRule>) {
            val validated = validateKeywordHighlightRules(rules)
            store.edit { it[PrefKeys.KEYWORD_HIGHLIGHT_RULES] = json.encodeToString(validated) }
        }

        /** An exact previous value avoids editing or deleting a different row after a settings change. */
        internal suspend fun editKeywordHighlightRule(
            previous: KeywordHighlightRule?,
            replacement: KeywordHighlightRule?,
        ): Boolean {
            var saved = false
            store.edit { prefs ->
                val rules = decodeKeywordHighlightRules(prefs[PrefKeys.KEYWORD_HIGHLIGHT_RULES]).toMutableList()
                val index = if (previous == null) rules.size else rules.indexOf(previous)
                if (index < 0) return@edit
                if (previous != null) rules.removeAt(index)
                if (replacement != null) {
                    val term = replacement.phrase.trim()
                    if (keywordHighlightRuleError(term, rules, replacement.caseSensitive) != null) return@edit
                    rules.add(index, if (term == replacement.phrase) replacement else replacement.copy(phrase = term))
                }
                prefs[PrefKeys.KEYWORD_HIGHLIGHT_RULES] = json.encodeToString(rules)
                saved = true
            }
            return saved
        }

        override suspend fun setNickColorsEnabled(enabled: Boolean) {
            store.edit { it[PrefKeys.NICK_COLORS_ENABLED] = enabled.toString() }
        }

        override suspend fun setNickColorPalette(p: NickColorPalette) {
            store.edit { it[PrefKeys.NICK_COLOR_PALETTE] = p.name }
        }

        override suspend fun setNickMentionStyle(value: NickMentionStyle) {
            store.edit { it[PrefKeys.NICK_MENTION_STYLE] = value.name }
        }

        override suspend fun setTypingIndicatorPlacement(placement: TypingIndicatorPlacement) {
            store.edit { it[PrefKeys.TYPING_INDICATOR_PLACEMENT] = placement.name }
        }

        override suspend fun setNicknameTapAction(action: NicknameTapAction) {
            store.edit { it[PrefKeys.NICKNAME_TAP_ACTION] = action.name }
        }

        override suspend fun setProfileDisplayNameFirst(enabled: Boolean) {
            store.edit { it[PrefKeys.PROFILE_DISPLAY_NAME_FIRST] = enabled }
        }

        override suspend fun setNickColorOverride(
            nick: String,
            hue: Int?,
        ) {
            val key = normalizeNick(nick)
            store.edit { prefs ->
                val current = decodeNickColorOverrides(prefs[PrefKeys.NICK_COLOR_OVERRIDES]).toMutableMap()
                if (hue == null) current.remove(key) else current[key] = NickColorOverride.normalize(hue)
                if (current.isEmpty()) {
                    prefs.remove(PrefKeys.NICK_COLOR_OVERRIDES)
                } else {
                    prefs[PrefKeys.NICK_COLOR_OVERRIDES] = encodeNickColorOverrides(current)
                }
            }
        }

        override suspend fun setFriend(
            nick: String,
            isFriend: Boolean,
        ) {
            val key = normalizeNick(nick)
            // One transaction keeps friends/fools disjoint: adding a friend drops it from fools.
            store.edit { prefs ->
                val friends = decodeNickSet(prefs[PrefKeys.FRIEND_NICKS]).toMutableSet()
                val fools = decodeNickSet(prefs[PrefKeys.FOOL_NICKS]).toMutableSet()
                val mode = foolsModeFromPreference(prefs[PrefKeys.FOOLS_MODE], fools)
                val overrides = decodeFoolPreferences(prefs[PrefKeys.FOOL_PREFERENCES], fools, mode)
                if (isFriend) {
                    friends.add(key)
                    fools.remove(key)
                } else {
                    friends.remove(key)
                }
                writeNickSet(prefs, PrefKeys.FRIEND_NICKS, friends)
                writeNickSet(prefs, PrefKeys.FOOL_NICKS, fools)
                prefs[PrefKeys.FOOLS_MODE] = mode.name
                writeFoolPreferences(prefs, overrides.filterKeys { it in fools })
            }
        }

        override suspend fun setFool(
            nick: String,
            isFool: Boolean,
        ) {
            val key = normalizeNick(nick)
            store.edit { prefs ->
                val friends = decodeNickSet(prefs[PrefKeys.FRIEND_NICKS]).toMutableSet()
                val fools = decodeNickSet(prefs[PrefKeys.FOOL_NICKS]).toMutableSet()
                val mode = foolsModeFromPreference(prefs[PrefKeys.FOOLS_MODE], fools)
                val overrides = decodeFoolPreferences(prefs[PrefKeys.FOOL_PREFERENCES], fools, mode)
                if (isFool) {
                    fools.add(key)
                    friends.remove(key)
                } else {
                    fools.remove(key)
                }
                writeNickSet(prefs, PrefKeys.FRIEND_NICKS, friends)
                writeNickSet(prefs, PrefKeys.FOOL_NICKS, fools)
                prefs[PrefKeys.FOOLS_MODE] = mode.name
                writeFoolPreferences(prefs, overrides.filterKeys { it in fools })
            }
        }

        override suspend fun renameFool(
            nick: String,
            replacement: String,
        ): Boolean {
            val key = normalizeNick(nick)
            val replacementKey = normalizeNick(replacement)
            if (key == replacementKey) return false
            var renamed = false
            store.edit { prefs ->
                val fools = decodeNickSet(prefs[PrefKeys.FOOL_NICKS])
                if (key !in fools || replacementKey in fools || replacementKey in decodeNickSet(prefs[PrefKeys.FRIEND_NICKS])) return@edit
                val mode = foolsModeFromPreference(prefs[PrefKeys.FOOLS_MODE], fools)
                val overrides = decodeFoolPreferences(prefs[PrefKeys.FOOL_PREFERENCES], fools, mode)
                val retained = overrides[key]
                val renamedFools =
                    fools.toMutableSet().apply {
                        remove(key)
                        add(replacementKey)
                    }
                val renamedOverrides =
                    if (retained == null) {
                        overrides
                    } else {
                        overrides.toMutableMap().apply {
                            remove(key)
                            put(replacementKey, retained)
                        }
                    }
                writeNickSet(prefs, PrefKeys.FOOL_NICKS, renamedFools)
                writeFoolPreferences(prefs, renamedOverrides)
                renamed = true
            }
            return renamed
        }

        override suspend fun setFriend(
            nick: String,
            isFriend: Boolean,
            identityRules: IrcIdentityRules,
        ) = setSocialIdentity(nick, isFriend, identityRules, friend = true)

        override suspend fun setFool(
            nick: String,
            isFool: Boolean,
            identityRules: IrcIdentityRules,
        ) = setSocialIdentity(nick, isFool, identityRules, friend = false)

        private suspend fun setSocialIdentity(
            nick: String,
            enabled: Boolean,
            identityRules: IrcIdentityRules,
            friend: Boolean,
        ) {
            val key = normalizeNick(nick)
            val actor = identityRules.normalize(nick.trim())
            store.edit { prefs ->
                val friends = decodeNickSet(prefs[PrefKeys.FRIEND_NICKS]).toMutableSet()
                val fools = decodeNickSet(prefs[PrefKeys.FOOL_NICKS]).toMutableSet()
                val mode = foolsModeFromPreference(prefs[PrefKeys.FOOLS_MODE], fools)
                val overrides = decodeFoolPreferences(prefs[PrefKeys.FOOL_PREFERENCES], fools, mode).toMutableMap()
                val equivalentFools = fools.filter { identityRules.normalize(it.trim()) == actor }
                val retained =
                    if (!friend && enabled && equivalentFools.isNotEmpty()) {
                        equivalentFools.map { overrides[it] ?: FoolPreferences() }.reduce { a, b -> a.merge(b, mode) }
                    } else {
                        FoolPreferences()
                    }
                val target = if (friend) friends else fools
                target.removeAll { identityRules.normalize(it.trim()) == actor }
                if (enabled) {
                    val other = if (friend) fools else friends
                    other.removeAll { identityRules.normalize(it.trim()) == actor }
                    target.add(key)
                }
                if (!friend || enabled) equivalentFools.forEach(overrides::remove)
                if (!friend && enabled && retained != FoolPreferences()) overrides[key] = retained
                writeNickSet(prefs, PrefKeys.FRIEND_NICKS, friends)
                writeNickSet(prefs, PrefKeys.FOOL_NICKS, fools)
                prefs[PrefKeys.FOOLS_MODE] = mode.name
                writeFoolPreferences(prefs, overrides.filterKeys { it in fools })
            }
        }

        override suspend fun setFoolPreferences(
            nick: String,
            preferences: FoolPreferences,
            identityRules: IrcIdentityRules?,
        ) {
            val key = normalizeNick(nick)
            store.edit { prefs ->
                val fools = decodeNickSet(prefs[PrefKeys.FOOL_NICKS])
                val matching =
                    if (identityRules == null) {
                        fools.filter { it == key }
                    } else {
                        val actor = identityRules.normalize(nick.trim())
                        fools.filter { identityRules.normalize(it.trim()) == actor }
                    }
                if (matching.isEmpty()) return@edit
                val mode = foolsModeFromPreference(prefs[PrefKeys.FOOLS_MODE], fools)
                val overrides = decodeFoolPreferences(prefs[PrefKeys.FOOL_PREFERENCES], fools, mode).toMutableMap()
                for (configured in matching) {
                    if (preferences == FoolPreferences()) overrides.remove(configured) else overrides[configured] = preferences
                }
                writeFoolPreferences(prefs, overrides)
            }
        }

        override suspend fun setFoolAccount(
            networkId: Long,
            account: String,
            enabled: Boolean,
        ) = editFoolAccount(networkId, account) { current ->
            if (enabled) current ?: FoolPreferences() else null
        }

        override suspend fun updateFoolAccount(
            networkId: Long,
            account: String,
            transform: (FoolPreferences) -> FoolPreferences,
        ) = editFoolAccount(networkId, account) { it?.let(transform) }

        private suspend fun editFoolAccount(
            networkId: Long,
            account: String,
            transform: (FoolPreferences?) -> FoolPreferences?,
        ) {
            if (networkId <= 0 || !isFoolAccountName(account)) return
            store.edit { prefs ->
                val networks = decodeFoolAccounts(prefs[PrefKeys.FOOL_ACCOUNTS])
                val accounts = networks[networkId].orEmpty()
                val current = accounts[account]
                val updated = transform(current)
                if (updated == current) return@edit
                val result = if (updated == null) accounts - account else accounts + (account to updated)
                writeFoolAccounts(prefs, if (result.isEmpty()) networks - networkId else networks + (networkId to result))
            }
        }

        internal suspend fun clearFoolAccounts(networkIds: Collection<Long>) {
            if (networkIds.isEmpty()) return
            store.edit { prefs ->
                val networks = decodeFoolAccounts(prefs[PrefKeys.FOOL_ACCOUNTS])
                if (networkIds.any { it in networks }) writeFoolAccounts(prefs, networks - networkIds)
            }
        }

        internal suspend fun restoreFoolAccounts(
            accounts: Map<Long, List<Pair<String, FoolPreferences>>>,
            replace: Boolean,
        ) {
            if (!replace && accounts.isEmpty()) return
            store.edit { prefs ->
                val networks = if (replace) mutableMapOf() else decodeFoolAccounts(prefs[PrefKeys.FOOL_ACCOUNTS]).toMutableMap()
                val mode = foolsModeFromPreference(prefs[PrefKeys.FOOLS_MODE], decodeNickSet(prefs[PrefKeys.FOOL_NICKS]))
                for ((networkId, entries) in accounts) {
                    val merged = networks[networkId].orEmpty().toMutableMap()
                    for ((account, preferences) in entries) {
                        merged[account] = merged[account]?.merge(preferences, mode) ?: preferences
                    }
                    networks[networkId] = merged
                }
                writeFoolAccounts(prefs, networks)
            }
        }

        private fun writeFoolAccounts(
            prefs: MutablePreferences,
            accounts: Map<Long, Map<String, FoolPreferences>>,
        ) {
            if (accounts.isEmpty()) prefs.remove(PrefKeys.FOOL_ACCOUNTS) else prefs[PrefKeys.FOOL_ACCOUNTS] = encodeFoolAccounts(accounts)
        }

        private fun writeFoolPreferences(
            prefs: MutablePreferences,
            preferences: Map<String, FoolPreferences>,
        ) {
            if (preferences.isEmpty()) prefs.remove(PrefKeys.FOOL_PREFERENCES) else prefs[PrefKeys.FOOL_PREFERENCES] = encodeFoolPreferences(preferences)
        }

        override suspend fun setFoolsMode(m: FoolsMode) {
            store.edit { it[PrefKeys.FOOLS_MODE] = m.name }
        }

        /** Drops the superseded boolean so a later downgrade-then-upgrade cannot resurrect it. */
        override suspend fun setPresenceMode(m: PresenceMode) {
            store.edit {
                it[PrefKeys.PRESENCE_MODE] = m.name
                it.remove(PrefKeys.SHOW_JOIN_PART_QUIT)
            }
        }

        override suspend fun setCustomPresenceKinds(kinds: Set<MessageKind>) {
            store.edit { it[PrefKeys.CUSTOM_PRESENCE_KINDS] = encodeCustomPresenceKinds(kinds) }
        }

        override suspend fun toggleCustomPresenceKind(kind: MessageKind) {
            store.edit { prefs ->
                val current = customPresenceKindsFromPreference(prefs[PrefKeys.CUSTOM_PRESENCE_KINDS])
                prefs[PrefKeys.CUSTOM_PRESENCE_KINDS] = encodeCustomPresenceKinds(if (kind in current) current - kind else current + kind)
            }
        }

        internal suspend fun setShowModeChanges(show: Boolean) {
            store.edit { it[PrefKeys.SHOW_MODE_CHANGES] = show.toString() }
        }

        override suspend fun setShowRedactedMessages(show: Boolean) {
            store.edit { it[PrefKeys.SHOW_REDACTED_MESSAGES] = show.toString() }
        }

        internal suspend fun setRevealSameColorIrcText(reveal: Boolean) {
            store.edit { it[PrefKeys.REVEAL_SAME_COLOR_IRC_TEXT] = reveal.toString() }
        }

        override suspend fun setChatListMessagesOnly(enabled: Boolean) {
            store.edit { it[PrefKeys.CHAT_LIST_MESSAGES_ONLY] = enabled.toString() }
        }

        override suspend fun setSendTypingIndicators(enabled: Boolean) {
            store.edit { it[PrefKeys.SEND_TYPING_INDICATORS] = enabled.toString() }
        }

        override suspend fun setShowTypingIndicators(enabled: Boolean) {
            store.edit { it[PrefKeys.SHOW_TYPING_INDICATORS] = enabled.toString() }
        }

        override suspend fun setAvatarStyle(style: AvatarStyle) {
            store.edit { it[PrefKeys.AVATAR_STYLE] = style.name }
        }

        override suspend fun setChatWallpaper(w: ChatWallpaper) {
            store.edit { it[PrefKeys.CHAT_WALLPAPER] = w.name }
        }

        override suspend fun setShowComposerEmoji(show: Boolean) {
            store.edit { it[PrefKeys.SHOW_COMPOSER_EMOJI] = show.toString() }
        }

        override suspend fun setShowComposerFormattingTools(show: Boolean) {
            store.edit { it[PrefKeys.SHOW_COMPOSER_FORMATTING_TOOLS] = show.toString() }
        }

        override suspend fun setShowVoiceMessageButton(show: Boolean) {
            store.edit { it[PrefKeys.SHOW_VOICE_MESSAGE_BUTTON] = show.toString() }
        }

        override suspend fun setChatSoundsEnabled(enabled: Boolean) {
            store.edit { it[PrefKeys.CHAT_SOUNDS_ENABLED] = enabled.toString() }
        }

        override suspend fun setHistorySyncDepth(d: HistorySyncDepth) {
            store.edit { it[PrefKeys.HISTORY_SYNC_DEPTH] = d.name }
        }

        override suspend fun setHistorySyncMode(mode: HistorySyncMode) {
            store.edit { it[PrefKeys.HISTORY_SYNC_MODE] = mode.name }
        }

        override suspend fun setHistoryRetention(policy: HistoryPolicy) {
            store.edit {
                it[PrefKeys.HISTORY_RETENTION] = policy.retention.name
                it[PrefKeys.HISTORY_RETENTION_CUSTOM_ROWS] = policy.customRows.coerceAtLeast(MIN_CUSTOM_RETENTION_ROWS).toString()
            }
        }

        override suspend fun setAutoCompactMb(mb: Int) {
            store.edit { it[PrefKeys.AUTO_COMPACT_MB] = autoCompactMbFromPreference(mb).toString() }
        }

        override suspend fun setAutoAwayEnabled(enabled: Boolean) {
            store.edit { it[PrefKeys.AUTO_AWAY_ENABLED] = enabled.toString() }
        }

        /** Coerced on write as well as on read: an off-list delay must never reach the coordinator. */
        override suspend fun setAutoAwayMinutes(minutes: Int) {
            val choice = autoAwayMinutesFromPreference(minutes)
            store.edit { it[PrefKeys.AUTO_AWAY_MINUTES] = choice.toString() }
        }

        /** Blank clears the key so the localized default applies again. */
        override suspend fun setAutoAwayMessage(message: String) {
            val trimmed = message.trim()
            store.edit {
                if (trimmed.isEmpty()) {
                    it.remove(PrefKeys.AUTO_AWAY_MESSAGE)
                } else {
                    it[PrefKeys.AUTO_AWAY_MESSAGE] = trimmed
                }
            }
        }

        // Empty set removes its key (mirrors setEndpointFor); non-empty writes the JSON array.
        private fun writeNickSet(
            prefs: androidx.datastore.preferences.core.MutablePreferences,
            key: Preferences.Key<String>,
            nicks: Set<String>,
        ) {
            if (nicks.isEmpty()) prefs.remove(key) else prefs[key] = encodeNickSet(nicks)
        }

        // -- PushPrefs (values base64url; keys stored as JSON) --

        override suspend fun enablePushIfUnset(): Boolean {
            var enabled = false
            store.edit { prefs ->
                if (PrefKeys.DELIVERY_MODE !in prefs && PrefKeys.PUSH_ENDPOINTS !in prefs) {
                    prefs[PrefKeys.DELIVERY_MODE] = DeliveryMode.UNIFIED_PUSH.name
                    enabled = true
                }
            }
            return enabled
        }

        override suspend fun embeddedInstances(): Map<Long, String> = decodeNetworkValues(store.data.first()[PrefKeys.EMBEDDED_INSTANCES])

        override suspend fun setEmbeddedInstance(
            networkId: Long,
            instance: String?,
        ) = setNetworkValue(PrefKeys.EMBEDDED_INSTANCES, networkId, instance)

        override suspend fun endpoints(): Map<Long, String> = decodeNetworkValues(store.data.first()[PrefKeys.PUSH_ENDPOINTS])

        override suspend fun endpointFor(networkId: Long): String? = endpoints()[networkId]

        override suspend fun setEndpointFor(
            networkId: Long,
            endpoint: String?,
        ) = setNetworkValue(PrefKeys.PUSH_ENDPOINTS, networkId, endpoint)

        private suspend fun setNetworkValue(
            key: Preferences.Key<String>,
            networkId: Long,
            value: String?,
        ) {
            store.edit { prefs ->
                val current = decodeNetworkValues(prefs[key]).toMutableMap()
                if (value == null) current.remove(networkId) else current[networkId] = value
                if (current.isEmpty()) prefs.remove(key) else prefs[key] = encodeNetworkValues(current)
            }
        }

        override suspend fun clearEndpoints() {
            store.edit { it.remove(PrefKeys.PUSH_ENDPOINTS) }
        }

        private fun decodeNetworkValues(raw: String?): Map<Long, String> {
            if (raw == null) return emptyMap()
            return runCatching {
                val obj = json.parseToJsonElement(raw) as kotlinx.serialization.json.JsonObject
                obj.entries
                    .mapNotNull { (k, v) ->
                        val id = k.toLongOrNull() ?: return@mapNotNull null
                        id to v.jsonPrimitive.content
                    }.toMap()
            }.getOrDefault(emptyMap())
        }

        private fun encodeNetworkValues(map: Map<Long, String>): String =
            buildJsonObject {
                for ((id, url) in map) put(id.toString(), url)
            }.toString()

        // PushKeys is a frozen contract data class (no @Serializable), so (de)serialize it manually
        // as a plain JSON object.
        override suspend fun keys(): PushKeys? =
            store.data.first()[PrefKeys.PUSH_KEYS]?.let { raw ->
                runCatching {
                    val obj =
                        json
                            .parseToJsonElement(raw)
                            .let { it as kotlinx.serialization.json.JsonObject }
                    PushKeys(
                        privateKey = obj.getValue("privateKey").jsonPrimitive.content,
                        publicUncompressed = obj.getValue("publicUncompressed").jsonPrimitive.content,
                        auth = obj.getValue("auth").jsonPrimitive.content,
                    )
                }.getOrNull()
            }

        override suspend fun setKeys(keys: PushKeys) {
            val encoded =
                buildJsonObject {
                    put("privateKey", keys.privateKey)
                    put("publicUncompressed", keys.publicUncompressed)
                    put("auth", keys.auth)
                }.toString()
            store.edit { it[PrefKeys.PUSH_KEYS] = encoded }
        }

        // -- CertTrustStore (TOFU cert pins; JSON {"host:port":"<sha256 hex>"} under one key) --

        override suspend fun pinnedFor(
            host: String,
            port: Int,
        ): String? = decodeCertPins(store.data.first()[PrefKeys.CERT_PINS])[pinKey(host, port)]

        override suspend fun isPinned(
            host: String,
            port: Int,
            sha256: String,
        ): Boolean = pinnedFor(host, port)?.equals(sha256, ignoreCase = true) == true

        override suspend fun pin(
            host: String,
            port: Int,
            sha256: String,
        ) {
            store.edit { prefs ->
                val current = decodeCertPins(prefs[PrefKeys.CERT_PINS]).toMutableMap()
                current[pinKey(host, port)] = sha256.lowercase()
                prefs[PrefKeys.CERT_PINS] = encodeCertPins(current)
            }
        }

        override suspend fun unpin(
            host: String,
            port: Int,
        ) {
            store.edit { prefs ->
                val current = decodeCertPins(prefs[PrefKeys.CERT_PINS]).toMutableMap()
                current.remove(pinKey(host, port))
                if (current.isEmpty()) {
                    prefs.remove(PrefKeys.CERT_PINS)
                } else {
                    prefs[PrefKeys.CERT_PINS] = encodeCertPins(current)
                }
            }
        }

        // host:port composite key; host lowercased so pins are case-insensitive on the hostname.
        private fun pinKey(
            host: String,
            port: Int,
        ): String = "${host.lowercase()}:$port"

        private fun decodeCertPins(raw: String?): Map<String, String> {
            if (raw == null) return emptyMap()
            return runCatching {
                val obj = json.parseToJsonElement(raw) as kotlinx.serialization.json.JsonObject
                obj.entries.associate { (k, v) -> k to v.jsonPrimitive.content }
            }.getOrDefault(emptyMap())
        }

        private fun encodeCertPins(map: Map<String, String>): String =
            buildJsonObject {
                for ((k, v) in map) put(k, v)
            }.toString()

        // -- STS policy storage (the connection layer owns the JSON schema) --

        /** Read the last committed policy snapshot. */
        internal suspend fun stsPolicies(): String? = store.data.first()[PrefKeys.STS_POLICIES]

        /** Apply a read/modify/write to the current blob under DataStore's transaction. */
        internal suspend fun updateStsPolicies(update: (String?) -> String?) {
            store.edit {
                val jsonBlob = update(it[PrefKeys.STS_POLICIES])
                if (jsonBlob == null) {
                    it.remove(PrefKeys.STS_POLICIES)
                } else {
                    it[PrefKeys.STS_POLICIES] = jsonBlob
                }
            }
        }
    }
