package io.github.trevarj.motd.data.prefs

import io.github.trevarj.motd.data.db.MessageKind
import io.github.trevarj.motd.irc.proto.IrcIdentityRules
import io.github.trevarj.motd.service.DeliveryMode
import io.github.trevarj.motd.service.NotificationPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK,
    AMOLED,

    // Terminal color schemes (light + dark where the scheme has both).
    GRUVBOX_DARK,
    GRUVBOX_LIGHT,
    SOLARIZED_DARK,
    SOLARIZED_LIGHT,
    DRACULA,
    NORD,
    CATPPUCCIN_LATTE,
    CATPPUCCIN_MOCHA,
    TOKYO_NIGHT,
}

// Round 4: user-customizable UI settings.
enum class LayoutDensity { COMPACT, COMFORTABLE, TWO_LINE }

enum class CompactNickBrackets(
    val opening: String,
    val closing: String,
) {
    ANGLE("<", ">"),
    SQUARE("[", "]"),
    ROUND("(", ")"),
    NONE("", ""),
}

enum class NickColorPalette { THEME, CLASSIC, VIVID }

enum class NickMentionStyle { NONE, BOLD, CHIP }

enum class TypingIndicatorPlacement { HEADER, ABOVE_COMPOSER }

internal fun typingIndicatorPlacementFromPreference(saved: String?): TypingIndicatorPlacement = saved?.let { runCatching { TypingIndicatorPlacement.valueOf(it) }.getOrNull() } ?: TypingIndicatorPlacement.HEADER

internal fun nickMentionStyleFromPreference(saved: String?): NickMentionStyle = saved?.let { runCatching { NickMentionStyle.valueOf(it) }.getOrNull() } ?: NickMentionStyle.BOLD

enum class NicknameTapAction { MENTION, USER_MENU }

internal fun nicknameTapActionFromPreference(saved: String?): NicknameTapAction = saved?.let { runCatching { NicknameTapAction.valueOf(it) }.getOrNull() } ?: NicknameTapAction.MENTION

enum class FoolsMode { DIMMED, BLUR, COLLAPSE, HIDE }

@Serializable
data class FoolPreferences(
    val visibility: FoolsMode? = null,
    val notifyMentions: Boolean = false,
    val notifyDirectMessages: Boolean = false,
)

/** Coalescing equivalent identities must never make either identity less restrictive. */
internal fun FoolPreferences.merge(
    other: FoolPreferences,
    globalMode: FoolsMode,
): FoolPreferences =
    FoolPreferences(
        visibility =
            if (visibility == null && other.visibility == null) {
                null
            } else {
                maxOf(visibility ?: globalMode, other.visibility ?: globalMode)
            },
        notifyMentions = notifyMentions && other.notifyMentions,
        notifyDirectMessages = notifyDirectMessages && other.notifyDirectMessages,
    )

internal fun foolsModeFromPreference(
    saved: String?,
    fools: Set<String>,
): FoolsMode =
    saved?.let { runCatching { FoolsMode.valueOf(it) }.getOrNull() }
        ?: if (fools.isEmpty()) FoolsMode.DIMMED else FoolsMode.COLLAPSE

enum class FolderDisplayMode { INLINE, TABS }

/** Decode folder presentation without letting unknown future values break startup. */
internal fun folderDisplayModeFromPreference(saved: String?): FolderDisplayMode = saved?.let { runCatching { FolderDisplayMode.valueOf(it) }.getOrNull() } ?: FolderDisplayMode.INLINE

/** Where the optional cross-network Mentions feed is presented. */
enum class MentionsPlacement { DRAWER, CHAT_LIST, FOLDER_TAB }

/** Decode a saved location without letting a newer value block startup. */
internal fun mentionsPlacementFromPreference(saved: String?): MentionsPlacement = saved?.let { runCatching { MentionsPlacement.valueOf(it) }.getOrNull() } ?: MentionsPlacement.DRAWER

/** Decode the stored state, making Mentions visible for new installations. */
internal fun mentionsEnabledFromPreference(saved: String?): Boolean = saved?.toBooleanStrictOrNull() ?: true

enum class ChatListSwipeAction { ARCHIVE, MARK_READ, MUTE, PIN, DELETE, NONE }

internal fun chatListSwipeActionFromPreference(saved: String?): ChatListSwipeAction = saved?.let { runCatching { ChatListSwipeAction.valueOf(it) }.getOrNull() } ?: ChatListSwipeAction.ARCHIVE

/**
 * How presence events (join/part/quit, nick changes, away and back) are presented in a conversation.
 *
 * [SMART] is the default: a presence row is shown when that user sent a conversation message in
 * the same room within [SMART_PRESENCE_WINDOW_MS] before the event, or at least
 * [SMART_PRESENCE_COMMON_MIN_MESSAGES] conversation messages within
 * [SMART_PRESENCE_COMMON_WINDOW_MS] before it with speech within [SMART_PRESENCE_COMMON_GRACE_MS].
 * These inclusive windows are relative to the presence event, not the current clock.
 * A JOIN is also revealed when that user speaks after it in the same room within
 * [SMART_PRESENCE_WINDOW_MS]; other presence kinds do not look forward. Your own presence rows
 * always survive, so "you joined" still anchors a fresh buffer.
 *
 * Netsplit/netjoin rows are aggregates covering many users at once, so they are already condensed to
 * a single row and are not subject to the smart test; [HIDDEN] or a Custom selection can hide them.
 */
enum class PresenceMode { ALL, SMART, CUSTOM, HIDDEN }

/** The stable set of timeline kinds governed by the Custom presence filter. */
val DEFAULT_CUSTOM_PRESENCE_KINDS: Set<MessageKind> =
    setOf(MessageKind.JOIN, MessageKind.PART, MessageKind.QUIT, MessageKind.NICK, MessageKind.AWAY, MessageKind.BACK, MessageKind.NETSPLIT, MessageKind.NETJOIN)

internal fun customPresenceKindsFromPreference(saved: String?): Set<MessageKind> =
    saved
        ?.split(',')
        ?.mapNotNull { name -> runCatching { MessageKind.valueOf(name) }.getOrNull() }
        ?.filterTo(linkedSetOf()) { it in DEFAULT_CUSTOM_PRESENCE_KINDS }
        ?: DEFAULT_CUSTOM_PRESENCE_KINDS

internal fun encodeCustomPresenceKinds(kinds: Set<MessageKind>): String = kinds.filter { it in DEFAULT_CUSTOM_PRESENCE_KINDS }.sortedBy(MessageKind::name).joinToString(",") { it.name }

/** Recent speech window for presence, also the following-speech window for JOIN under SMART. */
const val SMART_PRESENCE_WINDOW_MS: Long = 5 * 60 * 1000

/** Longer participation window for common chatters under [PresenceMode.SMART]. */
const val SMART_PRESENCE_COMMON_WINDOW_MS: Long = 7 * 24 * 60 * 60 * 1000L

/** Maximum silence before a presence event for common chatters under [PresenceMode.SMART]. */
const val SMART_PRESENCE_COMMON_GRACE_MS: Long = 60 * 60 * 1000L

/** Conversation messages in the common-chatter window required to keep presence events visible. */
const val SMART_PRESENCE_COMMON_MIN_MESSAGES: Int = 5

/**
 * Decode the stored presence preference. Installations predating this setting carry the former
 * `show_join_part_quit` boolean instead: an explicit `false` stays a full hide, an explicit `true`
 * stays "show everything", and no stored choice at all adopts the new smart default.
 */
internal fun presenceModeFromPreference(
    saved: String?,
    legacyShowJoinPartQuit: String?,
): PresenceMode =
    saved?.let { runCatching { PresenceMode.valueOf(it) }.getOrNull() }
        ?: when (legacyShowJoinPartQuit?.toBooleanStrictOrNull()) {
            false -> PresenceMode.HIDDEN
            true -> PresenceMode.ALL
            null -> PresenceMode.SMART
        }

/** Decode saved palettes, migrating both former defaults to the theme-derived default. */
internal fun nickColorPaletteFromPreference(saved: String?): NickColorPalette =
    when (saved) {
        "CLASSIC" -> NickColorPalette.CLASSIC
        "VIVID" -> NickColorPalette.VIVID
        "THEME", "DEFAULT", "PASTEL", null -> NickColorPalette.THEME
        else -> NickColorPalette.THEME
    }

enum class HistorySyncMode { BALANCED, AGGRESSIVE, LAZY }

internal fun historySyncModeFromPreference(saved: String?): HistorySyncMode = saved?.let { runCatching { HistorySyncMode.valueOf(it) }.getOrNull() } ?: HistorySyncMode.BALANCED

/**
 * How far back the first history sync of a network enumerates. A bounded window keeps onboarding
 * responsive on a large bouncer account; EVERYTHING enumerates from epoch in one pass, so nothing
 * is left for the paced backfill.
 */
enum class HistorySyncDepth(
    val lookbackMs: Long?,
) {
    WEEK(7L * 24 * 60 * 60 * 1_000),
    MONTH(30L * 24 * 60 * 60 * 1_000),
    QUARTER(90L * 24 * 60 * 60 * 1_000),
    EVERYTHING(null),
}

/**
 * How many of a room's newest rows stay on the device, separately for presence and other rows.
 * Older chat may be fetched again only while the server retains it. [OFF] never prunes.
 */
enum class HistoryRetention(
    val channelRows: Int?,
    val queryRows: Int?,
) {
    OFF(null, null),
    COMPACT(300, 2_000),
    BALANCED(1_000, 5_000),
    GENEROUS(5_000, 20_000),

    /** Caps come from [Settings.historyRetentionCustomRows]; see [HistoryPolicy]. */
    CUSTOM(null, null),
}

/** Direct messages keep this many times a channel's cap for custom values. */
const val QUERY_RETENTION_MULTIPLIER: Int = 5

/** Smallest custom cap: below this a channel cannot be scrolled before the next fetch. */
const val MIN_CUSTOM_RETENTION_ROWS: Int = 50
const val MAX_CUSTOM_RETENTION_ROWS: Int = Int.MAX_VALUE / QUERY_RETENTION_MULTIPLIER

/**
 * Thresholds offered for automatic compaction, in MB of reclaimable space after a prune; 0 turns
 * it off. Coerced onto this list so a hand-edited preference can never arm a surprising rewrite.
 */
val AUTO_COMPACT_MB_CHOICES: List<Int> = listOf(0, 20, 50, 100, 250, 500)

/** Default automatic-compaction threshold: a fast-paced account shouldn't need a weekly button press. */
const val DEFAULT_AUTO_COMPACT_MB: Int = 50

/** Snap a stored/incoming threshold onto [AUTO_COMPACT_MB_CHOICES]; anything unknown takes the default. */
internal fun autoCompactMbFromPreference(saved: Int?): Int = saved?.takeIf { it in AUTO_COMPACT_MB_CHOICES } ?: DEFAULT_AUTO_COMPACT_MB

data class HistoryPolicy(
    val retention: HistoryRetention,
    val customRows: Int,
) {
    /** Effective channel cap, or null when pruning is off. */
    val channelRows: Int? = if (retention == HistoryRetention.CUSTOM) customRows else retention.channelRows

    /** Effective direct-message cap, or null when pruning is off. */
    val queryRows: Int? =
        if (retention == HistoryRetention.CUSTOM) {
            (customRows.toLong() * QUERY_RETENTION_MULTIPLIER).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        } else {
            retention.queryRows
        }
}

val Settings.historyPolicy get() = HistoryPolicy(historyRetention, historyRetentionCustomRows)

/**
 * Background delays offered for auto-away, in minutes. The stored value is coerced onto this list so
 * a hand-edited or future-build preference can never arm an unexpected timer.
 */
val AUTO_AWAY_MINUTE_CHOICES: List<Int> = listOf(1, 5, 10, 15, 30, 60)

/** Default auto-away delay: the choice used until the user picks another one. */
const val DEFAULT_AUTO_AWAY_MINUTES: Int = 10

/** Snap a stored/incoming delay onto [AUTO_AWAY_MINUTE_CHOICES]; anything unknown takes the default. */
internal fun autoAwayMinutesFromPreference(saved: Int?): Int = saved?.takeIf { it in AUTO_AWAY_MINUTE_CHOICES } ?: DEFAULT_AUTO_AWAY_MINUTES

/**
 * Which visual style to use for nick avatars. IRC sprites are the default for new users; [NONE]
 * hides avatars in the UI entirely (notifications still need an icon, so they fall back to
 * initials).
 */
@Serializable(with = AvatarStyleSerializer::class)
enum class AvatarStyle { MONOGRAM, INITIALS, IRC_SPRITE, NONE }

/** Decode preferences and backups, including the retired raster-style name. */
internal fun avatarStyleFromPreference(saved: String?): AvatarStyle =
    when (saved) {
        "MONOGRAM" -> AvatarStyle.MONOGRAM
        "INITIALS" -> AvatarStyle.INITIALS
        "NONE" -> AvatarStyle.NONE
        "IRC_SPRITE", "IRC_SPRITE_V2", null -> AvatarStyle.IRC_SPRITE
        else -> AvatarStyle.IRC_SPRITE
    }

internal object AvatarStyleSerializer : KSerializer<AvatarStyle> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("io.github.trevarj.motd.data.prefs.AvatarStyle", PrimitiveKind.STRING)

    override fun serialize(
        encoder: Encoder,
        value: AvatarStyle,
    ) = encoder.encodeString(value.name)

    override fun deserialize(decoder: Decoder): AvatarStyle = avatarStyleFromPreference(decoder.decodeString())
}

/** Subtle IRC-themed chat background rendered behind the message list. NONE keeps the plain
 *  theme background (opt-in; default for existing users). */
enum class ChatWallpaper { NONE, CLASSIC, NETWORK, PIXEL }

/** True for terminal color-scheme variants (dynamic color does not apply to these). */
val ThemeMode.isTerminalTheme: Boolean
    get() =
        when (this) {
            ThemeMode.SYSTEM, ThemeMode.LIGHT, ThemeMode.DARK, ThemeMode.AMOLED -> false
            else -> true
        }

/** Stores an opaque color alongside legacy 0..359 hues without changing the backup format. */
internal object NickColorOverride {
    private const val RGB_MASK = 0x00FFFFFF
    private const val EXACT_TAG = 0x4E000000

    fun fromArgb(argb: Int): Int = EXACT_TAG or (argb and RGB_MASK)

    fun toArgb(value: Int): Int? = if (isExact(value)) value or 0xFF000000.toInt() else null

    fun normalize(value: Int): Int = if (isExact(value)) value else value.coerceIn(0, 359)

    private fun isExact(value: Int): Boolean = value ushr 24 == EXACT_TAG ushr 24
}

internal const val DEFAULT_QUIET_HOURS_START_MINUTE = 22 * 60
internal const val DEFAULT_QUIET_HOURS_END_MINUTE = 7 * 60

@Serializable
data class Settings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
    val deliveryMode: DeliveryMode = DeliveryMode.PERSISTENT_SOCKET,
    // Round 4
    val layoutDensity: LayoutDensity = LayoutDensity.COMFORTABLE,
    val compactNickBrackets: CompactNickBrackets = CompactNickBrackets.ANGLE,
    val showChannelPrefixes: Boolean = false,
    val nickColorsEnabled: Boolean = true,
    val nickColorPalette: NickColorPalette = NickColorPalette.THEME,
    val nickMentionStyle: NickMentionStyle = NickMentionStyle.BOLD,
    val nicknameTapAction: NicknameTapAction = NicknameTapAction.MENTION,
    val profileDisplayNameFirst: Boolean = false,
    /** Normalized nick -> a legacy hue/position 0..359 or a tagged exact color. */
    val nickColorOverrides: Map<String, Int> = emptyMap(),
    /** Normalized nicks. friends and fools are kept disjoint by the repository. */
    val friends: Set<String> = emptySet(),
    val fools: Set<String> = emptySet(),
    /** Sparse overrides; [fools] remains the membership authority. */
    val foolPreferences: Map<String, FoolPreferences> = emptyMap(),
    /** Local network ID -> exact authenticated account -> preferences. Backups remap network IDs separately. */
    @Transient val foolAccounts: Map<Long, Map<String, FoolPreferences>> = emptyMap(),
    val foolsMode: FoolsMode = FoolsMode.DIMMED,
    /** Global presence-event presentation; a conversation may override it (RoomEntity). */
    val presenceMode: PresenceMode = PresenceMode.SMART,
    /** Types shown when [presenceMode] is [PresenceMode.CUSTOM]. */
    val customPresenceKinds: Set<MessageKind> = DEFAULT_CUSTOM_PRESENCE_KINDS,
    /** Channel MODE rows are independent of every presence preset. */
    val showModeChanges: Boolean = true,
    /** Keep visible accountability tombstones for messages deleted through IRCv3 redaction. */
    val showRedactedMessages: Boolean = true,
    val revealSameColorIrcText: Boolean = false,
    /** Limit overview previews without changing chat activity or timeline visibility. */
    val chatListMessagesOnly: Boolean = true,
    /** Send IRCv3 +typing state to peers while composing. */
    val sendTypingIndicators: Boolean = true,
    /** Show IRCv3 +typing state received from peers. */
    val showTypingIndicators: Boolean = true,
    val typingIndicatorPlacement: TypingIndicatorPlacement = TypingIndicatorPlacement.HEADER,
    /**
     * Backup compatibility only, never populated at runtime. Archives written before presence modes
     * existed carry the former boolean here; restore maps it onto [presenceMode] (see
     * ConfigurationBackup). Newer archives omit it entirely.
     */
    val showJoinPartQuit: Boolean? = null,
    /** Avatar rendering style; explicit saved choices override the IRC-sprite default. */
    val avatarStyle: AvatarStyle = AvatarStyle.IRC_SPRITE,
    /** Opt-in patterned chat background; NONE preserves the existing plain theme background. */
    val chatWallpaper: ChatWallpaper = ChatWallpaper.NONE,
    /** Show Emoji inside the shared composer tools strip. */
    val showComposerEmoji: Boolean = true,
    /** Show IRC formatting actions in the compact composer tools strip. */
    val showComposerFormattingTools: Boolean = true,
    /** Show the voice-message button where IRC voice recording is available. */
    val showVoiceMessageButton: Boolean = true,
    /** Play subtle send/receive sounds for the currently open foreground chat. */
    val chatSoundsEnabled: Boolean = true,
    /** Window the first history sync of a network enumerates; chosen during soju onboarding. */
    val historySyncDepth: HistorySyncDepth = HistorySyncDepth.MONTH,
    /** Global automatic history policy; CHANNEL/QUERY conversations may override it. */
    val historySyncMode: HistorySyncMode = HistorySyncMode.BALANCED,
    /** Per-room cap on locally retained history; see [HistoryRetention]. Off unless the user opts in. */
    val historyRetention: HistoryRetention = HistoryRetention.OFF,
    /** Channel cap used by [HistoryRetention.CUSTOM]; chosen directly or derived from a size target. */
    val historyRetentionCustomRows: Int = 1_000,
    /** Rewrite the database file after a prune once at least this many MB are reclaimable; 0 = never. */
    val autoCompactMb: Int = DEFAULT_AUTO_COMPACT_MB,
    /** Mark yourself away on every connected network while the app stays in the background. */
    val autoAwayEnabled: Boolean = false,
    /** How long the app must stay backgrounded before auto-away fires (minutes). */
    val autoAwayMinutes: Int = DEFAULT_AUTO_AWAY_MINUTES,
    /** Away text written by auto-away; blank means "use the localized default". */
    val autoAwayMessage: String = "",
    /** Present chat folders as expandable inline sections or a tab strip. */
    val folderDisplayMode: FolderDisplayMode = FolderDisplayMode.INLINE,
    /** Include chats assigned to folders in the All tab. */
    val showFolderChatsInAll: Boolean = true,
    val seasonalWordmarksEnabled: Boolean = true,
    /** End-to-start action on active chat-list rows; archived rows always unarchive. */
    val chatListSwipeAction: ChatListSwipeAction = ChatListSwipeAction.ARCHIVE,
    /** Show the cross-network Activity feed. */
    val mentionsEnabled: Boolean = true,
    /** Presentation location retained while [mentionsEnabled] is off. */
    val mentionsPlacement: MentionsPlacement = MentionsPlacement.DRAWER,
    val mentionsHideBotSenders: Boolean = false,
    val keywordHighlightRules: List<KeywordHighlightRule> = emptyList(),
    @Transient val notificationPreview: NotificationPreview = NotificationPreview.FULL,
    @Transient val hideRecentsPreviews: Boolean = false,
    val quietHoursEnabled: Boolean = false,
    val quietHoursStartMinute: Int = DEFAULT_QUIET_HOURS_START_MINUTE,
    val quietHoursEndMinute: Int = DEFAULT_QUIET_HOURS_END_MINUTE,
    val suppressAlertsWhileAway: Boolean = false,
)

/** Canonical key for friends/fools/override lookups: trimmed + lowercased.
 *  Deliberate simplification of RFC 1459 casemapping. */
fun normalizeNick(nick: String): String = nick.trim().lowercase()

/** Compare stored preference entries using one network's advertised IRC identity rules. */
fun IrcIdentityRules.matchesConfiguredNick(
    nick: String,
    configuredNicks: Set<String>,
): Boolean {
    if (configuredNicks.isEmpty()) return false
    val normalizedNick = normalize(nick.trim())
    return configuredNicks.any { normalize(it.trim()) == normalizedNick }
}

interface SettingsRepository {
    val settings: Flow<Settings>

    val notificationPreview: Flow<NotificationPreview>
        get() = settings.map { it.notificationPreview }.distinctUntilChanged()

    val keywordHighlightRules: Flow<List<KeywordHighlightRule>>
        get() = settings.map { it.keywordHighlightRules }.distinctUntilChanged()

    suspend fun setThemeMode(m: ThemeMode)

    suspend fun setDynamicColor(enabled: Boolean)

    suspend fun setDeliveryMode(m: DeliveryMode)

    suspend fun setNotificationPreview(preview: NotificationPreview)

    suspend fun setQuietHoursEnabled(enabled: Boolean) {}

    suspend fun setQuietHoursStartMinute(minute: Int) {}

    suspend fun setQuietHoursEndMinute(minute: Int) {}

    suspend fun setSuppressAlertsWhileAway(enabled: Boolean) {}

    // Round 4
    suspend fun setLayoutDensity(d: LayoutDensity)

    suspend fun setCompactNickBrackets(value: CompactNickBrackets)

    suspend fun setShowChannelPrefixes(enabled: Boolean)

    suspend fun setFolderDisplayMode(mode: FolderDisplayMode) {}

    suspend fun setShowFolderChatsInAll(enabled: Boolean) {}

    suspend fun setSeasonalWordmarksEnabled(enabled: Boolean) {}

    suspend fun setChatListSwipeAction(action: ChatListSwipeAction) {}

    suspend fun setMentionsEnabled(enabled: Boolean) {}

    suspend fun setMentionsPlacement(placement: MentionsPlacement) {}

    suspend fun setNickColorsEnabled(enabled: Boolean)

    suspend fun setNickColorPalette(p: NickColorPalette)

    suspend fun setNickMentionStyle(value: NickMentionStyle)

    suspend fun setTypingIndicatorPlacement(placement: TypingIndicatorPlacement)

    suspend fun setNicknameTapAction(action: NicknameTapAction)

    suspend fun setProfileDisplayNameFirst(enabled: Boolean)

    /** [hue] is a palette position 0..359 (coerced) or a tagged exact color; null removes. */
    suspend fun setNickColorOverride(
        nick: String,
        hue: Int?,
    )

    /** Adding a friend removes the nick from fools, and vice versa. */
    suspend fun setFriend(
        nick: String,
        isFriend: Boolean,
    )

    suspend fun setFool(
        nick: String,
        isFool: Boolean,
    )

    /** Rules-aware variants remove the actual equivalent stored entries in one transaction. */
    suspend fun setFriend(
        nick: String,
        isFriend: Boolean,
        identityRules: IrcIdentityRules,
    ) {
        setFriend(nick, isFriend)
    }

    suspend fun setFool(
        nick: String,
        isFool: Boolean,
        identityRules: IrcIdentityRules,
    ) {
        setFool(nick, isFool)
    }

    /** Editing a nonmember does not add it; null visibility inherits the current global mode. */
    suspend fun setFoolPreferences(
        nick: String,
        preferences: FoolPreferences,
        identityRules: IrcIdentityRules? = null,
    )

    suspend fun setFoolsMode(m: FoolsMode)

    suspend fun setPresenceMode(m: PresenceMode)

    suspend fun setCustomPresenceKinds(kinds: Set<MessageKind>) {}

    suspend fun toggleCustomPresenceKind(kind: MessageKind) {}

    suspend fun setShowRedactedMessages(show: Boolean) {}

    suspend fun setChatListMessagesOnly(enabled: Boolean) {}

    suspend fun setSendTypingIndicators(enabled: Boolean) {}

    suspend fun setShowTypingIndicators(enabled: Boolean) {}

    suspend fun setAvatarStyle(style: AvatarStyle)

    suspend fun setChatWallpaper(w: ChatWallpaper)

    suspend fun setShowComposerEmoji(show: Boolean)

    suspend fun setShowComposerFormattingTools(show: Boolean)

    suspend fun setShowVoiceMessageButton(show: Boolean)

    suspend fun setChatSoundsEnabled(enabled: Boolean)

    suspend fun setHistorySyncDepth(d: HistorySyncDepth)

    suspend fun setHistorySyncMode(mode: HistorySyncMode)

    suspend fun setHistoryRetention(policy: HistoryPolicy) {}

    suspend fun setAutoCompactMb(mb: Int) {}

    suspend fun setAutoAwayEnabled(enabled: Boolean)

    /** [minutes] is coerced onto [AUTO_AWAY_MINUTE_CHOICES]. */
    suspend fun setAutoAwayMinutes(minutes: Int)

    /** Blank keeps the localized default message. */
    suspend fun setAutoAwayMessage(message: String)
}

fun interface FoolNickRenamer {
    suspend fun renameFool(
        nick: String,
        replacement: String,
    ): Boolean
}

interface FoolAccountStore {
    suspend fun setFoolAccount(
        networkId: Long,
        account: String,
        enabled: Boolean,
    )

    /** Atomically edit a member's preferences without adding a missing account. */
    suspend fun updateFoolAccount(
        networkId: Long,
        account: String,
        transform: (FoolPreferences) -> FoolPreferences,
    )
}

internal fun isFoolAccountName(account: String): Boolean = account.isNotEmpty() && account != "*" && account.none { it.isWhitespace() || it.isISOControl() }

/** Webpush endpoint + client keypair persistence (DataStore). Implemented by WP4 alongside
 *  SettingsRepository; consumed by WP9. All values base64url. */
data class PushKeys(
    val privateKey: String,
    val publicUncompressed: String,
    val auth: String,
)

interface PushPrefs {
    suspend fun enablePushIfUnset(): Boolean

    suspend fun embeddedInstances(): Map<Long, String>

    suspend fun setEmbeddedInstance(
        networkId: Long,
        instance: String?,
    )

    suspend fun instanceFor(networkId: Long): String = embeddedInstances()[networkId] ?: networkId.toString()

    // Per-network endpoints (keyed by network row id).
    suspend fun endpoints(): Map<Long, String>

    suspend fun endpointFor(networkId: Long): String?

    suspend fun setEndpointFor(networkId: Long, endpoint: String?) // null removes

    suspend fun clearEndpoints()

    suspend fun keys(): PushKeys? // one shared keypair

    suspend fun setKeys(keys: PushKeys)
}

/**
 * TOFU cert pins for self-signed / bare-IP TLS bouncers. Persists the accepted leaf
 * SHA-256 (lowercase hex) per host:port. A pinned host skips CA/hostname validation; a pin mismatch
 * later triggers a change warning. DataStore key `cert_pins` = JSON `{"host:port":"<sha256 hex>"}`.
 */
interface CertTrustStore {
    /** Pinned lowercase-hex SHA-256 for [host]:[port], or null when unpinned. */
    suspend fun pinnedFor(
        host: String,
        port: Int,
    ): String?

    /** True when [sha256] (case-insensitive) matches the pin for [host]:[port]. */
    suspend fun isPinned(
        host: String,
        port: Int,
        sha256: String,
    ): Boolean

    /** Pin (or re-pin) [sha256] for [host]:[port]; stored lowercase. */
    suspend fun pin(
        host: String,
        port: Int,
        sha256: String,
    )

    /** Remove any pin for [host]:[port]. */
    suspend fun unpin(
        host: String,
        port: Int,
    )
}
