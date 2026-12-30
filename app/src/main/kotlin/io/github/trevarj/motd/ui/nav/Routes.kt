package io.github.trevarj.motd.ui.nav

import android.os.BadParcelableException
import android.os.Bundle
import androidx.annotation.Keep
import androidx.navigation.NavType
import kotlinx.serialization.Serializable

@Serializable data object ChatListRoute

@Serializable data object DickordPortalRoute

@Serializable data class ChatRoute(
    val bufferId: Long,
    val jumpToMsgid: String? = null, // search deep-jump target
    val jumpToTime: Long = 0, // epoch ms of target; 0 = no jump
    val jumpToEventId: Long? = null, // canonical local identity; notifications prefer this
)

@Serializable data class ScheduledMessagesRoute(
    val bufferId: Long? = null,
)

@Serializable data object SavedMessagesRoute

@Serializable data object OnboardingRoute

@Serializable data object QrInviteScannerRoute

@Serializable data class JoinInviteRoute(
    val payload: String,
)

@Serializable data class CreateInviteRoute(
    val bufferId: Long,
)

@Serializable data class CreateContactInviteRoute(
    val preferredNetworkId: Long? = null,
)

@Serializable data class AccountSetupRoute(
    val networkId: Long,
    val returnChannel: String? = null,
)

@Serializable data class AboutRoute(
    val target: SettingsTarget? = null,
)

@Serializable data class SettingsRoute(
    val target: SettingsTarget? = null,
)

/** Typed anchors used by global Settings search. */
@Keep
@Serializable
enum class SettingsTarget {
    NETWORKS,
    APPEARANCE,
    CHAT,
    SECURITY,
    DELIVERY,
    NOTIFICATIONS,
    NOTIFICATION_QUIET_HOURS,
    NOTIFICATION_MUTE_WHILE_AWAY,
    HISTORY,
    UPLOADS,
    BACKUP,
    LABS,
    AI,
    AI_MODELS,
    AI_DICTATION,
    AI_TRANSCRIPTION,
    AI_TEXT_TOOLS,
    AI_TRANSLATION,
    READ_ALOUD,
    ABOUT,
    THEME,
    FOLLOW_SYSTEM,
    TRUE_BLACK,
    DYNAMIC_COLOR,
    ADJUST_PALETTE_READABILITY,
    THEME_TEXT_COLORS,
    UI_ICON_SET,
    NICK_COLORS,
    CHANNEL_PREFIXES,
    NICK_MENTION_STYLE,
    TYPING_INDICATOR_PLACEMENT,
    NICK_PALETTE,
    NICK_OVERRIDES,
    APP_FONT,
    APPEARANCE_EMOJI,
    UI_FONT_SIZE,
    CONVERSATION_FONT_SIZE,
    FOLDER_LAYOUT,
    SHOW_FOLDER_CHATS_IN_ALL,
    CHAT_CARD_SHAPE,
    BADGES,
    UNREAD_BADGE_COLOR,
    MENTION_BADGE_COLOR,
    MUTED_UNREAD_BADGE_COLOR,
    COLLAPSE_TITLE_BAR,
    MESSAGE_STYLE,
    COMPOSER_STYLE,
    COMPOSER_CARET_TRAIL,
    INPUT_SHAPE,
    MEDIA_SHAPE,
    AVATAR_STYLE,
    AVATAR_SHAPE,
    TIMESTAMPS,
    NICKNAME_BACKGROUNDS,
    MESSAGE_BACKGROUND_OPACITY,
    MESSAGE_BACKGROUND_BLUR,
    SURFACE_EFFECTS,
    TIME_FORMAT,
    MESSAGE_SPACING,
    EVENT_PILL_STYLE,
    BUBBLE_CORNERS,
    BUBBLE_COLORS,
    WALLPAPER,
    LAUNCHER_ICON,
    PRESENCE,
    MODE_CHANGES,
    DELETED_MESSAGES,
    REVEAL_SAME_COLOR_IRC_TEXT,
    SEND_TYPING,
    SHOW_TYPING,
    CHAT_LIST_MESSAGES_ONLY,
    CHAT_LIST_SWIPE,
    MENTIONS,
    MENTIONS_LOCATION,
    KEYWORD_HIGHLIGHTS,
    IMAGES,
    LINK_PREVIEWS,
    CALL_CARDS,
    CALL_PROVIDERS,
    MEDIA_UNMETERED,
    MEDIA_METERED,
    CHANNEL_AUTO_LOAD,
    SHARED_AVATARS,
    AUTO_AWAY,
    AUTO_AWAY_DELAY,
    AWAY_MESSAGE,
    CHAT_SOUNDS,
    COMPOSER_EMOJI,
    COMPOSER_FORMATTING,
    VOICE_MESSAGE_BUTTON,
    NICKNAME_TAP_ACTION,
    PROFILE_DISPLAY_NAME_FIRST,
    REPLY_PREFIX,
    SWIPE_TO_REPLY,
    DIRECT_CONNECTIONS,
    VOICE_QUALITY,
    VOICE_NOISE_REDUCTION,
    VOICE_ENCRYPTION,
    AUDIO_CACHE,
    HISTORY_RETENTION,
    HISTORY_SYNC_MODE,
    AUTO_COMPACT,
    COMPACT_DATABASE,
    FRIENDS,
    FOOLS,
    FOOLS_MODE,
    PERSISTENT_DELIVERY,
    UNIFIED_PUSH,
    TEST_ALERT,
    START_ON_BOOT,
    BATTERY,
    UPLOAD_PROVIDER,
    UPLOAD_CONNECTION,
    UPLOAD_METADATA,
    UPLOAD_PRIVACY,
    UPLOAD_LIMIT,
    EXPORT_BACKUP,
    IMPORT_BACKUP,
    GESTURES,
    DICKORD,
    GLOBAL_FEED,
    DIAGNOSTICS,
    LICENSE,
    PROJECT,
    HIDE_RECENTS_PREVIEWS,
    SEASONAL_WORDMARKS,
    VOICE_INVITES,
}

/** Optional search anchors must not prevent restoring a screen after an anchor is removed. */
internal object SettingsTargetNavType : NavType<SettingsTarget?>(isNullableAllowed = true) {
    override fun put(
        bundle: Bundle,
        key: String,
        value: SettingsTarget?,
    ) {
        bundle.putString(key, value?.name)
    }

    @Suppress("DEPRECATION")
    override fun get(
        bundle: Bundle,
        key: String,
    ): SettingsTarget? =
        try {
            when (val value = bundle[key]) {
                is SettingsTarget -> value

                // Older navigation saved Serializable enums.
                is String -> parseValue(value)

                else -> null
            }
        } catch (_: BadParcelableException) {
            // A removed enum constant cannot be deserialized from an older saved target.
            null
        }

    override fun parseValue(value: String): SettingsTarget? = SettingsTarget.entries.firstOrNull { it.name.equals(value, ignoreCase = true) }

    override fun serializeAsValue(value: SettingsTarget?): String = value?.name ?: "null"
}

@Keep
@Serializable
enum class NetworkSettingsTarget {
    CONNECTION,
    AUTHENTICATION,
    OBFUSCATION,
    TRUSTED_FILE_HOST,
    AVATAR,
    HISTORY,
    TOOLS,
    SERVER_MESSAGES,
    SOJU_NETWORKS,
    SOJU_CHANNELS,
    UPSTREAM_SIGN_IN,
}

// Settings category sub-screens (reached from the top-level Settings list).
@Serializable data class AppearanceSettingsRoute(
    val target: SettingsTarget? = null,
)

@Serializable data class WallpaperWorkshopRoute(
    val bufferId: Long? = null,
    val deliveryToken: Long? = null,
)

@Serializable data object PaletteHubRoute

@Serializable data class PaletteEditorRoute(
    val paletteJson: String,
    val editingInstalledId: String? = null,
    val assignmentTarget: io.github.trevarj.motd.data.prefs.PaletteMode? = null,
)

@Serializable data class PalettePreviewRoute(
    val paletteJson: String,
    val sourceLink: String? = null,
    val catalogId: String? = null,
    val targetInstalledId: String? = null,
    val assignmentTarget: io.github.trevarj.motd.data.prefs.PaletteMode? = null,
)

@Serializable data class SurfaceEffectsRoute(
    val target: SettingsTarget? = null,
)

@Serializable data class ChatSettingsRoute(
    val target: SettingsTarget? = null,
)

@Serializable data class SecuritySettingsRoute(
    val target: SettingsTarget? = null,
)

@Serializable data object ChatSoundSettingsRoute

@Keep
@Serializable
enum class ChatSoundCue { SEND, RECEIVE }

@Serializable data class ChatSoundCueEditorRoute(
    val cue: ChatSoundCue,
)

@Serializable data object DirectConnectionsRoute

@Serializable data class DeliverySettingsRoute(
    val target: SettingsTarget? = null,
)

@Serializable data class NotificationSettingsRoute(
    val target: SettingsTarget? = null,
)

@Serializable data class HistorySettingsRoute(
    val target: SettingsTarget? = null,
)

@Serializable data class UploadsSettingsRoute(
    val target: SettingsTarget? = null,
)

@Serializable data class NetworksSettingsRoute(
    val target: SettingsTarget? = null,
)

@Serializable data class BackupRestoreRoute(
    val target: SettingsTarget? = null,
)

@Serializable data class ManageFoldersRoute(
    val networkId: Long? = null,
)

@Serializable data class FolderEditorRoute(
    val folderId: Long = 0,
)

@Serializable data class AutoGroupRoute(
    val networkId: Long? = null,
)

// Experimental features live under their own category.
@Serializable data class LabsRoute(
    val target: SettingsTarget? = null,
)

@Serializable data class AiLabsRoute(
    val target: SettingsTarget? = null,
)

@Serializable data object AiModelLibraryRoute

// The gesture lab's menu-graph editor, reached from Labs > Gestures > Configure menu.
@Serializable data object GestureMenuEditorRoute

@Serializable data class NetworkSettingsRoute(
    val networkId: Long,
    val target: NetworkSettingsTarget? = null,
)

@Serializable data class NetworkToolsRoute(
    val networkId: Long,
    val highlightPrivacy: Boolean = false,
)

@Serializable data class SearchRoute(
    val bufferId: Long? = null,
)

// Read-only merged stream of conversation lines from every channel and DM.
@Serializable data object GlobalFeedRoute

@Serializable data object ActivityRoute

@Serializable data class ChannelInfoRoute(
    val bufferId: Long,
)

@Serializable data class UserProfileRoute(
    val networkId: Long,
)

@Serializable data class ChannelProfileRoute(
    val bufferId: Long,
)

@Serializable data class ImageViewerRoute(
    val url: String,
    val networkId: Long? = null,
)

@Serializable
internal data class PhotoAlbumViewerRoute(
    val urls: List<String>,
    val networkId: Long? = null,
    val initialIndex: Int? = null,
    val automaticRemoteMedia: Boolean = false,
)

@Serializable data class VideoViewerRoute(
    val url: String,
    val networkId: Long? = null,
)

// Inbound ACTION_SEND: pick the chat that receives the shared payload.
@Serializable data object SharePickerRoute

// Round 4: manage-nicks screens (one screen, three routes).
@Serializable data object FriendsRoute

@Serializable data object FoolsRoute

@Serializable data object NickColorsRoute

/**
 * Notification-tap deep-link target consumed by [MotdNavGraph]: open [bufferId] and jump to the
 * message (via the existing ChatRoute jump path). [jumpToMsgid] may be null and [jumpToTime] 0 when
 * the notification carried no msgid; the buffer still opens.
 */
data class NotificationTarget(
    val bufferId: Long,
    val jumpToMsgid: String?,
    val jumpToTime: Long,
    val jumpToEventId: Long? = null,
)

// Round 5: app shell / network management.
@Serializable data class AddNetworkRoute(
    val prefillHost: String? = null,
    val prefillPort: Int = 6697,
    val prefillTls: Boolean = true,
)

@Keep
@Serializable
enum class BouncerPanel { NETWORKS, CHANNELS, UPSTREAM_SIGN_IN, ADMIN, CONSOLE }

@Serializable data class BouncerNetworksRoute(
    val rootNetworkId: Long,
    val importAllByDefault: Boolean = false,
    val panel: BouncerPanel = BouncerPanel.NETWORKS,
    val highlightPanel: Boolean = false,
)

@Serializable data class ChannelListRoute(
    val networkId: Long,
)
