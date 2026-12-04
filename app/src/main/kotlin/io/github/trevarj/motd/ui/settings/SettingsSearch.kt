package io.github.trevarj.motd.ui.settings

import android.os.Build
import androidx.annotation.StringRes
import io.github.trevarj.motd.R
import io.github.trevarj.motd.attachment.AttachmentBackend
import io.github.trevarj.motd.attachment.PasteBackendConfig
import io.github.trevarj.motd.data.db.NetworkEntity
import io.github.trevarj.motd.data.db.NetworkRole
import io.github.trevarj.motd.ui.nav.NetworkSettingsTarget
import io.github.trevarj.motd.ui.nav.SettingsTarget

enum class SettingsSearchPage { ROOT, APPEARANCE, CHAT, SECURITY, CHAT_SOUNDS, DELIVERY, NOTIFICATIONS, HISTORY, UPLOADS, NETWORKS, BACKUP, LABS, AI_LABS, ABOUT }

sealed interface SettingsSearchDestination {
    data class Page(
        val page: SettingsSearchPage,
        val target: SettingsTarget,
    ) : SettingsSearchDestination

    data class Network(
        val networkId: Long,
        val target: NetworkSettingsTarget,
    ) : SettingsSearchDestination
}

data class SettingsSearchEntry(
    val title: String,
    val summary: String,
    val keywords: String,
    val destination: SettingsSearchDestination,
)

internal data class SettingsSearchSpec(
    @StringRes val title: Int,
    @StringRes val summary: Int,
    val keywords: String,
    val page: SettingsSearchPage,
    val target: SettingsTarget,
)

/** Case-insensitive substring search with title-prefix matches first. */
fun searchSettings(
    query: String,
    entries: List<SettingsSearchEntry>,
): List<SettingsSearchEntry> {
    val needle = query.trim().lowercase()
    if (needle.isEmpty()) return emptyList()
    return entries
        .asSequence()
        .filter {
            it.title.lowercase().contains(needle) ||
                it.summary.lowercase().contains(needle) ||
                it.keywords.lowercase().contains(needle)
        }.sortedWith(compareByDescending<SettingsSearchEntry> { it.title.lowercase().startsWith(needle) }.thenBy { it.title.lowercase() })
        .toList()
}

fun buildSettingsSearchEntries(
    networks: List<NetworkEntity>,
    resolve: (Int) -> String,
    networkTitle: (String, String) -> String,
    uploads: PasteBackendConfig = PasteBackendConfig(),
): List<SettingsSearchEntry> =
    (STATIC_SEARCH_SPECS + uploadSearchSpecs(uploads.backend)).mapNotNull { spec ->
        if (spec.target == SettingsTarget.HIDE_RECENTS_PREVIEWS && Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return@mapNotNull null
        }
        SettingsSearchEntry(
            title = resolve(spec.title),
            summary = resolve(spec.summary),
            keywords = spec.keywords,
            destination = SettingsSearchDestination.Page(spec.page, spec.target),
        )
    } +
        networks.flatMap { network ->
            buildList {
                add(networkEntry(network, NetworkSettingsTarget.CONNECTION, R.string.network_settings_connection_section, "server host port tls websocket filehost trusted upload credentials", resolve, networkTitle))
                if (network.role != NetworkRole.BOUNCER_CHILD) {
                    add(networkEntry(network, NetworkSettingsTarget.AUTHENTICATION, R.string.network_settings_identity_section, "nick username sasl password certificate", resolve, networkTitle))
                    add(networkEntry(network, NetworkSettingsTarget.OBFUSCATION, R.string.network_settings_routing, "proxy socks tor vless reality transport", resolve, networkTitle))
                }
                add(networkEntry(network, NetworkSettingsTarget.AVATAR, R.string.network_settings_avatar_section, "profile image", resolve, networkTitle))
                add(networkEntry(network, NetworkSettingsTarget.TOOLS, R.string.network_settings_tools_section, "server messages ignores mutes operator", resolve, networkTitle))
            }
        }

private fun networkEntry(
    network: NetworkEntity,
    target: NetworkSettingsTarget,
    @StringRes section: Int,
    keywords: String,
    resolve: (Int) -> String,
    networkTitle: (String, String) -> String,
) = SettingsSearchEntry(
    title = networkTitle(network.name, resolve(section)),
    summary = resolve(R.string.settings_search_network_summary),
    keywords = "${network.name} $keywords",
    destination = SettingsSearchDestination.Network(network.id, target),
)

private fun uploadSearchSpecs(backend: AttachmentBackend): List<SettingsSearchSpec> =
    buildList {
        if (backend == AttachmentBackend.CUSTOM_0X0) {
            add(
                spec(
                    R.string.settings_upload_endpoint,
                    R.string.settings_upload_custom_desc,
                    "url username password",
                    SettingsSearchPage.UPLOADS,
                    SettingsTarget.UPLOAD_CONNECTION,
                ),
            )
        }
        if (backend in setOf(AttachmentBackend.CRAFTERBIN, AttachmentBackend.ZERO_X_ZERO, AttachmentBackend.CUSTOM_0X0, AttachmentBackend.LITTERBOX)) {
            add(
                spec(
                    R.string.settings_upload_privacy,
                    R.string.settings_upload_secret_desc,
                    "secret expiry retention",
                    SettingsSearchPage.SECURITY,
                    SettingsTarget.UPLOAD_PRIVACY,
                ),
            )
        }
    }

private fun spec(
    @StringRes title: Int,
    @StringRes summary: Int,
    keywords: String,
    page: SettingsSearchPage,
    target: SettingsTarget,
) = SettingsSearchSpec(title, summary, keywords, page, target)

private val STATIC_SEARCH_SPECS =
    listOf(
        spec(R.string.settings_networks, R.string.settings_networks_summary, "connections servers bouncers", SettingsSearchPage.NETWORKS, SettingsTarget.NETWORKS),
        spec(R.string.settings_appearance, R.string.settings_appearance_summary, "experience display", SettingsSearchPage.APPEARANCE, SettingsTarget.APPEARANCE),
        spec(R.string.settings_chat, R.string.settings_chat_summary, "conversation messages", SettingsSearchPage.CHAT, SettingsTarget.CHAT),
        spec(R.string.settings_security, R.string.settings_security_summary, "privacy remote content transfers typing media avatars encryption", SettingsSearchPage.SECURITY, SettingsTarget.SECURITY),
        spec(R.string.settings_delivery, R.string.settings_delivery_summary, "notifications push background", SettingsSearchPage.DELIVERY, SettingsTarget.DELIVERY),
        spec(R.string.settings_notifications, R.string.settings_notifications_summary, "notifications alerts mentions mute watch all messages privacy previews lock screen Android Auto", SettingsSearchPage.NOTIFICATIONS, SettingsTarget.NOTIFICATIONS),
        spec(R.string.notification_quiet_hours, R.string.notification_quiet_hours_summary, "quiet hours overnight schedule silence bedtime", SettingsSearchPage.NOTIFICATIONS, SettingsTarget.NOTIFICATION_QUIET_HOURS),
        spec(R.string.notification_mute_while_away, R.string.notification_mute_while_away_summary, "mute alerts while away IRC status", SettingsSearchPage.NOTIFICATIONS, SettingsTarget.NOTIFICATION_MUTE_WHILE_AWAY),
        spec(R.string.settings_history, R.string.settings_history_summary, "messages storage database prune size", SettingsSearchPage.HISTORY, SettingsTarget.HISTORY),
        spec(R.string.settings_uploads, R.string.settings_uploads_summary, "attachments paste files", SettingsSearchPage.UPLOADS, SettingsTarget.UPLOADS),
        spec(R.string.settings_backup_restore, R.string.settings_backup_restore_summary, "data export import", SettingsSearchPage.BACKUP, SettingsTarget.BACKUP),
        spec(R.string.settings_labs, R.string.settings_labs_summary, "experimental", SettingsSearchPage.LABS, SettingsTarget.LABS),
        spec(R.string.labs_ai, R.string.labs_ai_desc, "local on device voice transcription composer grammar spelling correction styles translation whisper GGUF Qwen", SettingsSearchPage.LABS, SettingsTarget.AI),
        spec(R.string.settings_about, R.string.settings_about_summary_search, "version help support", SettingsSearchPage.ABOUT, SettingsTarget.ABOUT),
        spec(R.string.palette_title, R.string.settings_theme_section, "theme dark light color palette device appearance system default", SettingsSearchPage.APPEARANCE, SettingsTarget.THEME),
        spec(R.string.palette_color_mode, R.string.settings_follow_system_desc, "follow system device dark light mode", SettingsSearchPage.APPEARANCE, SettingsTarget.FOLLOW_SYSTEM),
        spec(R.string.settings_true_black, R.string.settings_true_black_desc, "oled amoled", SettingsSearchPage.APPEARANCE, SettingsTarget.TRUE_BLACK),
        spec(R.string.settings_dynamic_color, R.string.settings_dynamic_color_desc, "dynamic color phone wallpaper material you android 12", SettingsSearchPage.APPEARANCE, SettingsTarget.DYNAMIC_COLOR),
        spec(R.string.settings_adjust_palette_readability, R.string.settings_adjust_palette_readability_desc, "authored palette colors contrast accessibility correction readability", SettingsSearchPage.APPEARANCE, SettingsTarget.ADJUST_PALETTE_READABILITY),
        spec(R.string.settings_theme_text_colors, R.string.settings_theme_text_colors_desc, "match theme static neutral font ink text palette", SettingsSearchPage.APPEARANCE, SettingsTarget.THEME_TEXT_COLORS),
        spec(R.string.settings_icon_set, R.string.settings_icon_set_desc, "ui icons icon set material lucide symbols glyphs interface toolbar menus", SettingsSearchPage.APPEARANCE, SettingsTarget.UI_ICON_SET),
        spec(R.string.settings_nick_colors, R.string.settings_nick_colors_desc, "nickname sender", SettingsSearchPage.APPEARANCE, SettingsTarget.NICK_COLORS),
        spec(R.string.settings_channel_prefixes, R.string.settings_channel_prefixes_desc, "channel privilege prefixes nickname sender operator op voice admin owner halfop rank status", SettingsSearchPage.APPEARANCE, SettingsTarget.CHANNEL_PREFIXES),
        spec(R.string.settings_nick_mention_style, R.string.settings_nick_mention_style_desc, "nickname mentions message body none bold chip background", SettingsSearchPage.APPEARANCE, SettingsTarget.NICK_MENTION_STYLE),
        spec(R.string.settings_typing_indicator_placement, R.string.settings_typing_indicator_placement_desc, "typing indicator location position header above composer input typing position", SettingsSearchPage.APPEARANCE, SettingsTarget.TYPING_INDICATOR_PLACEMENT),
        spec(R.string.settings_nick_palette, R.string.settings_nick_palette_desc, "nickname colors classic vivid avatars", SettingsSearchPage.APPEARANCE, SettingsTarget.NICK_PALETTE),
        spec(R.string.settings_nick_color_overrides, R.string.settings_nick_color_overrides_desc, "nickname hue overrides custom avatars", SettingsSearchPage.APPEARANCE, SettingsTarget.NICK_OVERRIDES),
        spec(R.string.settings_app_font, R.string.settings_appearance_text_section, "app typeface text font system device default", SettingsSearchPage.APPEARANCE, SettingsTarget.APP_FONT),
        spec(R.string.settings_emoji_set, R.string.settings_emoji_scope, "emoji emoticons noto openmoji system download install fonts", SettingsSearchPage.APPEARANCE, SettingsTarget.APPEARANCE_EMOJI),
        spec(R.string.settings_ui_font_size, R.string.settings_ui_font_size_desc, "interface text scale", SettingsSearchPage.APPEARANCE, SettingsTarget.UI_FONT_SIZE),
        spec(R.string.settings_conversation_font_size, R.string.settings_conversation_font_size_desc, "conversation message text scale", SettingsSearchPage.APPEARANCE, SettingsTarget.CONVERSATION_FONT_SIZE),
        spec(R.string.settings_folder_layout, R.string.settings_folder_layout_desc, "folders tabs inline chat list", SettingsSearchPage.APPEARANCE, SettingsTarget.FOLDER_LAYOUT),
        spec(R.string.settings_show_folder_chats_in_all, R.string.settings_show_folder_chats_in_all_desc, "folders all assigned unassigned chat list", SettingsSearchPage.APPEARANCE, SettingsTarget.SHOW_FOLDER_CHATS_IN_ALL),
        spec(R.string.settings_chat_card_shape, R.string.settings_chat_card_shape_desc, "chat card shape chat card corners list corners list roundness archive shape archive card corners square soft rounded 16 dp default chat card 16", SettingsSearchPage.APPEARANCE, SettingsTarget.CHAT_CARD_SHAPE),
        spec(R.string.settings_seasonal_wordmarks, R.string.settings_seasonal_wordmarks_desc, "seasonal easter eggs orthodox pascha holiday wordmark logo chat list", SettingsSearchPage.APPEARANCE, SettingsTarget.SEASONAL_WORDMARKS),
        spec(R.string.settings_collapse_title_bar, R.string.settings_collapse_title_bar_desc, "messages input chat collapse title bar shrink header scrolling reading older messages floating menu button", SettingsSearchPage.APPEARANCE, SettingsTarget.COLLAPSE_TITLE_BAR),
        spec(R.string.settings_density, R.string.settings_density_comfortable_desc, "message style layout compact two line bubbles", SettingsSearchPage.APPEARANCE, SettingsTarget.MESSAGE_STYLE),
        spec(R.string.settings_composer_style, R.string.settings_composer_style_desc, "message input style layout composer default large nickname nick compact pill floating", SettingsSearchPage.APPEARANCE, SettingsTarget.COMPOSER_STYLE),
        spec(R.string.settings_composer_caret_trail, R.string.settings_composer_caret_trail_desc, "composer caret trail cursor animation cursor particles typing effects text editing", SettingsSearchPage.APPEARANCE, SettingsTarget.COMPOSER_CARET_TRAIL),
        spec(R.string.settings_input_shape, R.string.settings_input_shape_desc, "input shape input corners input roundness composer corners composer roundness square soft rounded 16 28 dp default input 28 input 16", SettingsSearchPage.APPEARANCE, SettingsTarget.INPUT_SHAPE),
        spec(R.string.settings_media_shape, R.string.settings_media_shape_desc, "media shape media corners media roundness image corners video shape video corners link corners link roundness audio corners audio roundness square soft rounded mixed corners 8 16 dp default", SettingsSearchPage.APPEARANCE, SettingsTarget.MEDIA_SHAPE),
        spec(R.string.settings_avatar_style, R.string.settings_avatar_irc_sprite_desc, "monogram initials sprite", SettingsSearchPage.APPEARANCE, SettingsTarget.AVATAR_STYLE),
        spec(R.string.settings_avatar_shape, R.string.settings_avatar_shape_desc, "avatar shape avatar corners avatar roundness profile image shape person people channel corners network roundness square soft rounded squares circles default people circles", SettingsSearchPage.APPEARANCE, SettingsTarget.AVATAR_SHAPE),
        spec(R.string.settings_show_timestamps, R.string.settings_show_timestamps_desc, "timestamps time", SettingsSearchPage.APPEARANCE, SettingsTarget.TIMESTAMPS),
        spec(R.string.settings_nickname_backgrounds, R.string.settings_nickname_backgrounds_desc, "nickname background sender tint compact two line", SettingsSearchPage.APPEARANCE, SettingsTarget.NICKNAME_BACKGROUNDS),
        spec(R.string.settings_message_background_opacity, R.string.settings_message_background_opacity_desc, "message layout background opacity transparency comfortable bubbles compact opacity two line opacity", SettingsSearchPage.APPEARANCE, SettingsTarget.MESSAGE_BACKGROUND_OPACITY),
        spec(R.string.settings_message_background_blur, R.string.settings_message_background_blur_desc, "message layout wallpaper backdrop blur intensity comfortable bubbles compact blur two line blur", SettingsSearchPage.APPEARANCE, SettingsTarget.MESSAGE_BACKGROUND_BLUR),
        spec(R.string.settings_surface_effects, R.string.settings_surface_effects_desc, "transparency opacity blur effects master link linked all global sliders link all opacity sliders link all blur sliders global transparency floating buttons blur header title input composer chat list folder menus popup bottom sheet drawer mini player orb radial", SettingsSearchPage.APPEARANCE, SettingsTarget.SURFACE_EFFECTS),
        spec(R.string.settings_time_format, R.string.settings_time_format_custom_help, "12 24 clock device system time format default", SettingsSearchPage.APPEARANCE, SettingsTarget.TIME_FORMAT),
        spec(R.string.settings_message_spacing, R.string.settings_appearance_messages_section, "compact relaxed standard 1× spacing default", SettingsSearchPage.APPEARANCE, SettingsTarget.MESSAGE_SPACING),
        spec(R.string.settings_bubble_corners, R.string.settings_bubble_corners_desc, "shape corners rounded square", SettingsSearchPage.APPEARANCE, SettingsTarget.BUBBLE_CORNERS),
        spec(R.string.settings_bubble_colors, R.string.settings_bubble_colors_desc, "chat bubble background composer input palette custom color wheel sent received accent blend secondary surface default", SettingsSearchPage.APPEARANCE, SettingsTarget.BUBBLE_COLORS),
        spec(R.string.settings_wallpaper, R.string.settings_appearance_summary, "background image drawing outline tint color wheel wallpaper workshop pattern icon svg", SettingsSearchPage.APPEARANCE, SettingsTarget.WALLPAPER),
        spec(R.string.settings_app_icon_section, R.string.settings_appearance_summary, "launcher teal ceramic original default", SettingsSearchPage.APPEARANCE, SettingsTarget.LAUNCHER_ICON),
        spec(R.string.settings_presence_title, R.string.settings_presence_smart_desc, "join part quit away", SettingsSearchPage.CHAT, SettingsTarget.PRESENCE),
        spec(R.string.settings_show_redacted_messages, R.string.settings_show_redacted_messages_desc, "deleted accountability", SettingsSearchPage.CHAT, SettingsTarget.DELETED_MESSAGES),
        spec(R.string.settings_chat_list_messages_only, R.string.settings_chat_list_messages_only_desc, "last message preview system events nick rename", SettingsSearchPage.CHAT, SettingsTarget.CHAT_LIST_MESSAGES_ONLY),
        spec(R.string.settings_chat_list_swipe, R.string.settings_chat_list_swipe_desc, "left swipe gesture archive read mute unmute pin unpin delete nothing chat list", SettingsSearchPage.CHAT, SettingsTarget.CHAT_LIST_SWIPE),
        spec(R.string.settings_hide_recents_previews, R.string.settings_hide_recents_previews_desc, "recents task switcher privacy", SettingsSearchPage.SECURITY, SettingsTarget.HIDE_RECENTS_PREVIEWS),
        spec(R.string.settings_show_images, R.string.settings_show_images_desc, "media photos", SettingsSearchPage.SECURITY, SettingsTarget.IMAGES),
        spec(R.string.settings_show_link_previews, R.string.settings_show_link_previews_desc, "url metadata", SettingsSearchPage.SECURITY, SettingsTarget.LINK_PREVIEWS),
        spec(R.string.settings_auto_media_unmetered, R.string.settings_auto_media_unmetered_desc, "wifi download", SettingsSearchPage.SECURITY, SettingsTarget.MEDIA_UNMETERED),
        spec(R.string.settings_auto_media_metered, R.string.settings_auto_media_metered_desc, "mobile data download", SettingsSearchPage.SECURITY, SettingsTarget.MEDIA_METERED),
        spec(R.string.settings_show_shared_avatars, R.string.settings_show_shared_avatars_desc, "profile images", SettingsSearchPage.SECURITY, SettingsTarget.SHARED_AVATARS),
        spec(R.string.settings_auto_away, R.string.settings_auto_away_desc, "background idle", SettingsSearchPage.CHAT, SettingsTarget.AUTO_AWAY),
        spec(R.string.settings_auto_away_delay, R.string.settings_auto_away_desc, "minutes idle", SettingsSearchPage.CHAT, SettingsTarget.AUTO_AWAY_DELAY),
        spec(R.string.settings_auto_away_message_title, R.string.settings_auto_away_message_hint, "status", SettingsSearchPage.CHAT, SettingsTarget.AWAY_MESSAGE),
        spec(R.string.settings_chat_sounds, R.string.settings_chat_sounds_configure_desc, "audio send receive melody volume pitch tone variation soft glass terminal tick arcade pluck 16-bit synth", SettingsSearchPage.CHAT_SOUNDS, SettingsTarget.CHAT_SOUNDS),
        spec(R.string.settings_composer_emoji, R.string.settings_composer_emoji_desc, "input", SettingsSearchPage.CHAT, SettingsTarget.COMPOSER_EMOJI),
        spec(R.string.settings_composer_formatting_tools, R.string.settings_composer_formatting_tools_desc, "bold italic input", SettingsSearchPage.CHAT, SettingsTarget.COMPOSER_FORMATTING),
        spec(R.string.settings_voice_message_button, R.string.settings_voice_message_button_desc, "microphone record audio IRC", SettingsSearchPage.CHAT, SettingsTarget.VOICE_MESSAGE_BUTTON),
        spec(R.string.settings_nickname_tap_action, R.string.settings_nickname_tap_action_desc, "nick mention insert user menu tap", SettingsSearchPage.CHAT, SettingsTarget.NICKNAME_TAP_ACTION),
        spec(R.string.settings_profile_display_name_first, R.string.settings_profile_display_name_first_summary, "IRC identity profile nick channel name order", SettingsSearchPage.CHAT, SettingsTarget.PROFILE_DISPLAY_NAME_FIRST),
        spec(R.string.settings_reply_prefix, R.string.settings_reply_prefix_desc, "channel", SettingsSearchPage.CHAT, SettingsTarget.REPLY_PREFIX),
        spec(R.string.settings_swipe_to_reply, R.string.settings_swipe_to_reply_desc, "message gesture reply swipe", SettingsSearchPage.CHAT, SettingsTarget.SWIPE_TO_REPLY),
        spec(R.string.settings_direct_connections, R.string.settings_direct_connections_summary, "dcc files peer", SettingsSearchPage.SECURITY, SettingsTarget.DIRECT_CONNECTIONS),
        spec(R.string.settings_voice_quality, R.string.settings_voice_section, "opus aac bitrate", SettingsSearchPage.CHAT, SettingsTarget.VOICE_QUALITY),
        spec(R.string.settings_voice_noise_reduction, R.string.settings_voice_noise_reduction_desc, "audio", SettingsSearchPage.CHAT, SettingsTarget.VOICE_NOISE_REDUCTION),
        spec(R.string.settings_voice_encryption, R.string.settings_voice_encryption_desc, "password secure", SettingsSearchPage.SECURITY, SettingsTarget.VOICE_ENCRYPTION),
        spec(R.string.settings_send_typing_indicators, R.string.settings_send_typing_indicators_desc, "ircv3 typing privacy", SettingsSearchPage.SECURITY, SettingsTarget.SEND_TYPING),
        spec(R.string.settings_show_typing_indicators, R.string.settings_show_typing_indicators_desc, "ircv3 typing privacy", SettingsSearchPage.SECURITY, SettingsTarget.SHOW_TYPING),
        spec(R.string.settings_friends, R.string.settings_people, "people nicks", SettingsSearchPage.CHAT, SettingsTarget.FRIENDS),
        spec(R.string.settings_fools, R.string.settings_people, "ignore people nicks", SettingsSearchPage.CHAT, SettingsTarget.FOOLS),
        spec(R.string.settings_fools_mode, R.string.settings_fools_mode_desc, "default inherit dim dimmed blur reveal blurred tap collapse collapsed hide hidden visibility", SettingsSearchPage.CHAT, SettingsTarget.FOOLS_MODE),
        spec(R.string.activity_title, R.string.settings_mentions_desc, "activity keyword highlight mentions replies feed", SettingsSearchPage.CHAT, SettingsTarget.MENTIONS),
        spec(R.string.settings_mentions_location, R.string.settings_mentions_desc, "activity mentions drawer chat list folder tab", SettingsSearchPage.CHAT, SettingsTarget.MENTIONS_LOCATION),
        spec(R.string.settings_keyword_highlights, R.string.settings_keyword_highlights_summary, "activity keyword highlight words phrases alert notifications rules", SettingsSearchPage.CHAT, SettingsTarget.KEYWORD_HIGHLIGHTS),
        spec(R.string.settings_history_sync_mode, R.string.settings_history_sync_disclosure, "sync history balanced aggressive lazy gaps", SettingsSearchPage.HISTORY, SettingsTarget.HISTORY_SYNC_MODE),
        spec(R.string.settings_history_retention, R.string.settings_history_retention_desc, "prune storage database size old messages", SettingsSearchPage.HISTORY, SettingsTarget.HISTORY_RETENTION),
        spec(R.string.settings_auto_compact, R.string.settings_auto_compact_desc, "vacuum automatic storage database size free space", SettingsSearchPage.HISTORY, SettingsTarget.AUTO_COMPACT),
        spec(R.string.settings_compact_database, R.string.settings_compact_database_search_desc, "vacuum storage database size free space", SettingsSearchPage.HISTORY, SettingsTarget.COMPACT_DATABASE),
        spec(R.string.settings_delivery_socket, R.string.settings_delivery_socket_desc, "persistent connection", SettingsSearchPage.DELIVERY, SettingsTarget.PERSISTENT_DELIVERY),
        spec(R.string.settings_delivery_push, R.string.settings_delivery_push_desc, "unified push distributor", SettingsSearchPage.DELIVERY, SettingsTarget.UNIFIED_PUSH),
        spec(R.string.settings_test_alert, R.string.settings_test_alert_explanation, "test notification local android", SettingsSearchPage.DELIVERY, SettingsTarget.TEST_ALERT),
        spec(R.string.settings_start_on_boot, R.string.settings_start_on_boot_desc, "restart reconnect", SettingsSearchPage.DELIVERY, SettingsTarget.START_ON_BOOT),
        spec(R.string.settings_battery, R.string.settings_battery_desc, "optimization background", SettingsSearchPage.DELIVERY, SettingsTarget.BATTERY),
        spec(R.string.settings_upload_destination, R.string.settings_uploads_summary, "provider backend service", SettingsSearchPage.UPLOADS, SettingsTarget.UPLOAD_PROVIDER),
        spec(R.string.upload_strip_metadata, R.string.upload_strip_metadata_description, "metadata exif location privacy", SettingsSearchPage.UPLOADS, SettingsTarget.UPLOAD_METADATA),
        spec(R.string.settings_upload_limits, R.string.settings_upload_limit_desc_search, "size mib", SettingsSearchPage.UPLOADS, SettingsTarget.UPLOAD_LIMIT),
        spec(R.string.backup_export_title, R.string.backup_export_guidance, "save configuration credentials encrypted", SettingsSearchPage.BACKUP, SettingsTarget.EXPORT_BACKUP),
        spec(R.string.backup_import_title, R.string.backup_import_guidance, "restore merge replace", SettingsSearchPage.BACKUP, SettingsTarget.IMPORT_BACKUP),
        spec(R.string.labs_gestures, R.string.labs_gestures_desc, "orb radial menu", SettingsSearchPage.LABS, SettingsTarget.GESTURES),
        spec(R.string.labs_dickord, R.string.labs_dickord_desc, "dickord discord bridge relay filehost attachments portal servers channels direct messages", SettingsSearchPage.LABS, SettingsTarget.DICKORD),
        spec(R.string.labs_global_feed, R.string.labs_global_feed_desc, "merged stream", SettingsSearchPage.LABS, SettingsTarget.GLOBAL_FEED),
        spec(R.string.ai_model_library, R.string.ai_model_library_summary, "import download local whisper ggml speech model composer grammar spelling correction styles translation GGUF Qwen", SettingsSearchPage.AI_LABS, SettingsTarget.AI_MODELS),
        spec(R.string.ai_transcription, R.string.ai_transcription_summary, "voice speech audio text whisper", SettingsSearchPage.AI_LABS, SettingsTarget.AI_TRANSCRIPTION),
        spec(R.string.ai_text_tools, R.string.ai_text_tools_summary, "local grammar spelling correction styles translation GGUF Qwen", SettingsSearchPage.AI_LABS, SettingsTarget.AI_TEXT_TOOLS),
        spec(R.string.read_aloud_title, R.string.read_aloud_settings_summary, "read aloud TTS speech Android installed offline voice style masculine feminine speed rate pitch gap", SettingsSearchPage.CHAT, SettingsTarget.READ_ALOUD),
        spec(R.string.about_diagnostic_logging, R.string.about_diagnostic_logging_summary, "support logs export", SettingsSearchPage.ABOUT, SettingsTarget.DIAGNOSTICS),
        spec(R.string.about_license, R.string.about_license_gpl, "legal free software", SettingsSearchPage.ABOUT, SettingsTarget.LICENSE),
        spec(R.string.settings_github, R.string.settings_github_url, "source project repository", SettingsSearchPage.ABOUT, SettingsTarget.PROJECT),
    )
