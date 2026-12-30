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
import java.text.Collator
import java.text.Normalizer
import java.util.Locale

enum class SettingsSearchPage { ROOT, APPEARANCE, CHAT, SECURITY, CHAT_SOUNDS, DELIVERY, NOTIFICATIONS, HISTORY, UPLOADS, NETWORKS, BACKUP, LABS, AI_LABS, ABOUT }

sealed interface SettingsSearchDestination {
    data object Language : SettingsSearchDestination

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
    private val locale: Locale = Locale.ROOT,
) {
    internal val indexedTitle = title.settingsSearchKey(locale)
    internal val indexedSummary = summary.settingsSearchKey(locale)
    internal val indexedKeywords = keywords.settingsSearchKey(locale)
}

internal class SettingsSearchSpec(
    @StringRes val title: Int,
    @StringRes val summary: Int,
    @StringRes val keywords: Int,
    val page: SettingsSearchPage,
    val target: SettingsTarget,
    val tokens: Array<out String>,
)

private val SEARCH_MARKS = Regex("\\p{M}+")

internal fun String.settingsSearchKey(locale: Locale): String = Normalizer.normalize(lowercase(locale), Normalizer.Form.NFD).replace(SEARCH_MARKS, "")

/** Case- and accent-insensitive substring search with title-prefix matches first. */
fun searchSettings(
    query: String,
    entries: List<SettingsSearchEntry>,
    locale: Locale = Locale.ROOT,
): List<SettingsSearchEntry> {
    val needle = query.trim().settingsSearchKey(locale)
    if (needle.isEmpty()) return emptyList()
    return entries
        .asSequence()
        .filter {
            it.indexedTitle.contains(needle) ||
                it.indexedSummary.contains(needle) ||
                it.indexedKeywords.contains(needle)
        }.sortedWith(
            compareByDescending<SettingsSearchEntry> { it.indexedTitle.startsWith(needle) }
                .thenBy(Collator.getInstance(locale)) { it.title },
        ).toList()
}

fun buildSettingsSearchEntries(
    networks: List<NetworkEntity>,
    resolve: (Int) -> String,
    networkTitle: (String, String) -> String,
    uploads: PasteBackendConfig = PasteBackendConfig(),
    locale: Locale = Locale.ROOT,
    voiceInvitesEnabled: Boolean = false,
    usesGooglePush: Boolean = false,
): List<SettingsSearchEntry> =
    (STATIC_SEARCH_SPECS + uploadSearchSpecs(uploads.backend)).mapNotNull { spec ->
        if (spec.target == SettingsTarget.HIDE_RECENTS_PREVIEWS && Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return@mapNotNull null
        }
        if (!voiceInvitesEnabled && (spec.target == SettingsTarget.CALL_CARDS || spec.target == SettingsTarget.CALL_PROVIDERS)) {
            return@mapNotNull null
        }
        val googlePush = usesGooglePush && spec.target == SettingsTarget.UNIFIED_PUSH
        val keywords = resolve(spec.keywords).withTechnicalTokens(spec.tokens)
        SettingsSearchEntry(
            title = resolve(if (googlePush) R.string.settings_delivery_google_push else spec.title),
            summary = resolve(if (googlePush) R.string.settings_delivery_google_push_desc else spec.summary),
            keywords = if (googlePush) "$keywords ${resolve(spec.title)}" else keywords,
            destination = SettingsSearchDestination.Page(spec.page, spec.target),
            locale = locale,
        )
    } +
        SettingsSearchEntry(
            title = resolve(R.string.settings_app_language),
            summary = resolve(appLanguageSummary()),
            keywords = "",
            destination = SettingsSearchDestination.Language,
            locale = locale,
        ) +
        networkSearchEntries(networks, resolve, networkTitle, locale)

private fun networkSearchEntries(
    networks: List<NetworkEntity>,
    resolve: (Int) -> String,
    networkTitle: (String, String) -> String,
    locale: Locale,
): List<SettingsSearchEntry> {
    val byId = networks.associateBy { it.id }
    val nameCounts = networks.groupingBy { it.name.settingsSearchKey(locale) }.eachCount()
    return buildList {
        for (network in networks) {
            val child = network.role == NetworkRole.BOUNCER_CHILD
            val root = network.role == NetworkRole.BOUNCER_ROOT
            val name =
                if (nameCounts[network.name.settingsSearchKey(locale)] == 1) {
                    network.name
                } else {
                    val parent = byId[network.parentId]
                    val scope =
                        when {
                            root -> resolve(R.string.bouncer_control_title)
                            child && parent != null -> String.format(locale, resolve(R.string.network_detail_attached_to), parent.name)
                            child -> resolve(R.string.network_detail_attached)
                            else -> resolve(R.string.network_detail_direct_irc)
                        }
                    String.format(locale, resolve(R.string.settings_network_supporting_status), network.name, scope)
                }

            fun addEntry(
                target: NetworkSettingsTarget,
                @StringRes title: Int,
                @StringRes keywords: Int,
                vararg tokens: String,
                @StringRes alias: Int? = null,
            ) {
                add(
                    SettingsSearchEntry(
                        title = networkTitle(name, resolve(title)),
                        summary = resolve(R.string.settings_search_network_summary),
                        keywords =
                            buildString {
                                append(network.name)
                                append(' ')
                                append(resolve(keywords).withTechnicalTokens(tokens))
                                if (alias != null) {
                                    append(' ')
                                    append(resolve(alias))
                                }
                            },
                        destination = SettingsSearchDestination.Network(network.id, target),
                        locale = locale,
                    ),
                )
            }

            if (child) {
                addEntry(NetworkSettingsTarget.CONNECTION, R.string.network_detail_on_connect, R.string.settings_search_keywords_network_startup)
            } else {
                addEntry(NetworkSettingsTarget.CONNECTION, R.string.network_detail_server_startup, R.string.settings_search_keywords_network_connection, "tls", "websocket", "autoconnect")
                addEntry(
                    NetworkSettingsTarget.AUTHENTICATION,
                    if (root) R.string.network_detail_soju_sign_in else R.string.network_detail_identity_sign_in,
                    R.string.settings_search_keywords_network_authentication,
                    "sasl",
                )
                addEntry(
                    NetworkSettingsTarget.OBFUSCATION,
                    R.string.network_detail_routing_security,
                    R.string.settings_search_keywords_network_obfuscation,
                    "socks",
                    "tor",
                    "vless",
                    "reality",
                    alias = R.string.network_settings_routing,
                )
            }
            addEntry(NetworkSettingsTarget.TRUSTED_FILE_HOST, R.string.network_detail_trusted_file_host, R.string.settings_search_keywords_network_file_host, "filehost")
            addEntry(NetworkSettingsTarget.AVATAR, R.string.network_detail_name_avatar, R.string.settings_search_keywords_network_avatar)
            addEntry(NetworkSettingsTarget.TOOLS, R.string.network_detail_privacy_moderation, R.string.network_settings_network_tools_desc)
            addEntry(NetworkSettingsTarget.SERVER_MESSAGES, R.string.network_settings_server_messages, R.string.network_settings_server_messages)
            if (root) {
                addEntry(NetworkSettingsTarget.SOJU_NETWORKS, R.string.bouncer_tab_networks, R.string.settings_networks_manage_soju)
                addEntry(NetworkSettingsTarget.SOJU_CHANNELS, R.string.bouncer_tab_channels, R.string.bouncer_channels_summary)
                addEntry(NetworkSettingsTarget.UPSTREAM_SIGN_IN, R.string.bouncer_upstream_sign_in, R.string.bouncer_upstream_sign_in_summary)
            } else {
                addEntry(NetworkSettingsTarget.HISTORY, R.string.network_detail_messages_history, R.string.settings_search_keywords_network_history)
            }
        }
    }
}

@StringRes
internal fun appLanguageSummary(): Int =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        R.string.settings_app_language_summary
    } else {
        R.string.settings_app_language_device_summary
    }

private fun String.withTechnicalTokens(tokens: Array<out String>): String = if (tokens.isEmpty()) this else format(Locale.ROOT, *tokens)

private fun uploadSearchSpecs(backend: AttachmentBackend): List<SettingsSearchSpec> =
    buildList {
        if (backend == AttachmentBackend.CUSTOM_0X0) {
            add(
                spec(
                    R.string.settings_upload_endpoint,
                    R.string.settings_upload_custom_desc,
                    R.string.settings_search_keywords_upload_connection,
                    SettingsSearchPage.UPLOADS,
                    SettingsTarget.UPLOAD_CONNECTION,
                    "url",
                ),
            )
        }
        if (backend in setOf(AttachmentBackend.CRAFTERBIN, AttachmentBackend.ZERO_X_ZERO, AttachmentBackend.CUSTOM_0X0, AttachmentBackend.LITTERBOX)) {
            add(
                spec(
                    R.string.settings_upload_privacy,
                    R.string.settings_upload_secret_desc,
                    R.string.settings_search_keywords_upload_privacy,
                    SettingsSearchPage.SECURITY,
                    SettingsTarget.UPLOAD_PRIVACY,
                ),
            )
        }
    }

private fun spec(
    @StringRes title: Int,
    @StringRes summary: Int,
    @StringRes keywords: Int,
    page: SettingsSearchPage,
    target: SettingsTarget,
    vararg tokens: String,
) = SettingsSearchSpec(title, summary, keywords, page, target, tokens)

private val STATIC_SEARCH_SPECS =
    listOf(
        spec(R.string.settings_networks, R.string.settings_networks_summary, R.string.settings_search_keywords_networks, SettingsSearchPage.NETWORKS, SettingsTarget.NETWORKS),
        spec(R.string.settings_appearance, R.string.settings_appearance_summary, R.string.settings_search_keywords_appearance, SettingsSearchPage.APPEARANCE, SettingsTarget.APPEARANCE),
        spec(R.string.settings_chat, R.string.settings_chat_summary, R.string.settings_search_keywords_chat, SettingsSearchPage.CHAT, SettingsTarget.CHAT),
        spec(R.string.settings_security, R.string.settings_security_summary, R.string.settings_search_keywords_security, SettingsSearchPage.SECURITY, SettingsTarget.SECURITY),
        spec(R.string.settings_delivery, R.string.settings_delivery_summary, R.string.settings_search_keywords_delivery, SettingsSearchPage.DELIVERY, SettingsTarget.DELIVERY),
        spec(R.string.settings_notifications, R.string.settings_notifications_summary, R.string.settings_search_keywords_notifications, SettingsSearchPage.NOTIFICATIONS, SettingsTarget.NOTIFICATIONS, "Android"),
        spec(R.string.notification_quiet_hours, R.string.notification_quiet_hours_summary, R.string.settings_search_keywords_notification_quiet_hours, SettingsSearchPage.NOTIFICATIONS, SettingsTarget.NOTIFICATION_QUIET_HOURS),
        spec(R.string.notification_mute_while_away, R.string.notification_mute_while_away_summary, R.string.settings_search_keywords_notification_mute_while_away, SettingsSearchPage.NOTIFICATIONS, SettingsTarget.NOTIFICATION_MUTE_WHILE_AWAY, "IRC"),
        spec(R.string.settings_history, R.string.settings_history_summary, R.string.settings_search_keywords_history, SettingsSearchPage.HISTORY, SettingsTarget.HISTORY),
        spec(R.string.settings_uploads, R.string.settings_uploads_summary, R.string.settings_search_keywords_uploads, SettingsSearchPage.UPLOADS, SettingsTarget.UPLOADS),
        spec(R.string.settings_backup_restore, R.string.settings_backup_restore_summary, R.string.settings_search_keywords_backup, SettingsSearchPage.BACKUP, SettingsTarget.BACKUP),
        spec(R.string.settings_labs, R.string.settings_labs_summary, R.string.settings_search_keywords_labs, SettingsSearchPage.LABS, SettingsTarget.LABS),
        spec(R.string.labs_ai, R.string.labs_ai_desc, R.string.settings_search_keywords_ai, SettingsSearchPage.AI_LABS, SettingsTarget.AI, "whisper", "GGUF", "Qwen"),
        spec(R.string.settings_about, R.string.settings_about_summary_search, R.string.settings_search_keywords_about, SettingsSearchPage.ABOUT, SettingsTarget.ABOUT),
        spec(R.string.palette_title, R.string.settings_theme_section, R.string.settings_search_keywords_theme, SettingsSearchPage.APPEARANCE, SettingsTarget.THEME),
        spec(R.string.palette_color_mode, R.string.settings_follow_system_desc, R.string.settings_search_keywords_follow_system, SettingsSearchPage.APPEARANCE, SettingsTarget.FOLLOW_SYSTEM),
        spec(R.string.settings_true_black, R.string.settings_true_black_desc, R.string.settings_search_keywords_true_black, SettingsSearchPage.APPEARANCE, SettingsTarget.TRUE_BLACK, "oled", "amoled"),
        spec(R.string.settings_dynamic_color, R.string.settings_dynamic_color_desc, R.string.settings_search_keywords_dynamic_color, SettingsSearchPage.APPEARANCE, SettingsTarget.DYNAMIC_COLOR),
        spec(R.string.settings_adjust_palette_readability, R.string.settings_adjust_palette_readability_desc, R.string.settings_search_keywords_adjust_palette_readability, SettingsSearchPage.APPEARANCE, SettingsTarget.ADJUST_PALETTE_READABILITY),
        spec(R.string.settings_theme_text_colors, R.string.settings_theme_text_colors_desc, R.string.settings_search_keywords_theme_text_colors, SettingsSearchPage.APPEARANCE, SettingsTarget.THEME_TEXT_COLORS),
        spec(R.string.settings_icon_set, R.string.settings_icon_set_desc, R.string.settings_search_keywords_ui_icon_set, SettingsSearchPage.APPEARANCE, SettingsTarget.UI_ICON_SET, "lucide"),
        spec(R.string.settings_nick_colors, R.string.settings_nick_colors_desc, R.string.settings_search_keywords_nick_colors, SettingsSearchPage.APPEARANCE, SettingsTarget.NICK_COLORS),
        spec(R.string.settings_channel_prefixes, R.string.settings_channel_prefixes_desc, R.string.settings_search_keywords_channel_prefixes, SettingsSearchPage.APPEARANCE, SettingsTarget.CHANNEL_PREFIXES),
        spec(R.string.settings_nick_mention_style, R.string.settings_nick_mention_style_desc, R.string.settings_search_keywords_nick_mention_style, SettingsSearchPage.APPEARANCE, SettingsTarget.NICK_MENTION_STYLE),
        spec(R.string.settings_typing_indicator_placement, R.string.settings_typing_indicator_placement_desc, R.string.settings_search_keywords_typing_indicator_placement, SettingsSearchPage.APPEARANCE, SettingsTarget.TYPING_INDICATOR_PLACEMENT),
        spec(R.string.settings_nick_palette, R.string.settings_nick_palette_desc, R.string.settings_search_keywords_nick_palette, SettingsSearchPage.APPEARANCE, SettingsTarget.NICK_PALETTE),
        spec(R.string.settings_nick_color_overrides, R.string.settings_nick_color_overrides_desc, R.string.settings_search_keywords_nick_overrides, SettingsSearchPage.APPEARANCE, SettingsTarget.NICK_OVERRIDES),
        spec(R.string.settings_app_font, R.string.settings_appearance_text_section, R.string.settings_search_keywords_app_font, SettingsSearchPage.APPEARANCE, SettingsTarget.APP_FONT),
        spec(R.string.settings_emoji_set, R.string.settings_emoji_scope, R.string.settings_search_keywords_appearance_emoji, SettingsSearchPage.APPEARANCE, SettingsTarget.APPEARANCE_EMOJI, "noto", "openmoji"),
        spec(R.string.settings_ui_font_size, R.string.settings_ui_font_size_desc, R.string.settings_search_keywords_ui_font_size, SettingsSearchPage.APPEARANCE, SettingsTarget.UI_FONT_SIZE),
        spec(R.string.settings_conversation_font_size, R.string.settings_conversation_font_size_desc, R.string.settings_search_keywords_conversation_font_size, SettingsSearchPage.APPEARANCE, SettingsTarget.CONVERSATION_FONT_SIZE),
        spec(R.string.settings_folder_layout, R.string.settings_folder_layout_desc, R.string.settings_search_keywords_folder_layout, SettingsSearchPage.APPEARANCE, SettingsTarget.FOLDER_LAYOUT),
        spec(R.string.settings_show_folder_chats_in_all, R.string.settings_show_folder_chats_in_all_desc, R.string.settings_search_keywords_show_folder_chats_in_all, SettingsSearchPage.APPEARANCE, SettingsTarget.SHOW_FOLDER_CHATS_IN_ALL),
        spec(R.string.settings_chat_card_shape, R.string.settings_chat_card_shape_desc, R.string.settings_search_keywords_chat_card_shape, SettingsSearchPage.APPEARANCE, SettingsTarget.CHAT_CARD_SHAPE),
        spec(R.string.settings_badges, R.string.settings_badges_summary, R.string.settings_search_keywords_badges, SettingsSearchPage.APPEARANCE, SettingsTarget.BADGES),
        spec(R.string.settings_unread_badge_color, R.string.settings_badges_colors_desc, R.string.settings_search_keywords_unread_badge_color, SettingsSearchPage.APPEARANCE, SettingsTarget.UNREAD_BADGE_COLOR),
        spec(R.string.settings_mention_badge_color, R.string.settings_mention_badge_color_desc, R.string.settings_search_keywords_mention_badge_color, SettingsSearchPage.APPEARANCE, SettingsTarget.MENTION_BADGE_COLOR),
        spec(R.string.settings_muted_unread_badge_color, R.string.settings_badges_colors_desc, R.string.settings_search_keywords_unread_badge_color, SettingsSearchPage.APPEARANCE, SettingsTarget.MUTED_UNREAD_BADGE_COLOR),
        spec(R.string.settings_seasonal_wordmarks, R.string.settings_seasonal_wordmarks_desc, R.string.settings_search_keywords_seasonal_wordmarks, SettingsSearchPage.APPEARANCE, SettingsTarget.SEASONAL_WORDMARKS),
        spec(R.string.settings_collapse_title_bar, R.string.settings_collapse_title_bar_desc, R.string.settings_search_keywords_collapse_title_bar, SettingsSearchPage.APPEARANCE, SettingsTarget.COLLAPSE_TITLE_BAR),
        spec(R.string.settings_density, R.string.settings_density_comfortable_desc, R.string.settings_search_keywords_message_style, SettingsSearchPage.APPEARANCE, SettingsTarget.MESSAGE_STYLE),
        spec(R.string.settings_composer_style, R.string.settings_composer_style_desc, R.string.settings_search_keywords_composer_style, SettingsSearchPage.APPEARANCE, SettingsTarget.COMPOSER_STYLE),
        spec(R.string.settings_composer_caret_trail, R.string.settings_composer_caret_trail_desc, R.string.settings_search_keywords_composer_caret_trail, SettingsSearchPage.APPEARANCE, SettingsTarget.COMPOSER_CARET_TRAIL),
        spec(R.string.settings_input_shape, R.string.settings_input_shape_desc, R.string.settings_search_keywords_input_shape, SettingsSearchPage.APPEARANCE, SettingsTarget.INPUT_SHAPE),
        spec(R.string.settings_media_shape, R.string.settings_media_shape_desc, R.string.settings_search_keywords_media_shape, SettingsSearchPage.APPEARANCE, SettingsTarget.MEDIA_SHAPE),
        spec(R.string.settings_avatar_style, R.string.settings_avatar_irc_sprite_desc, R.string.settings_search_keywords_avatar_style, SettingsSearchPage.APPEARANCE, SettingsTarget.AVATAR_STYLE),
        spec(R.string.settings_avatar_shape, R.string.settings_avatar_shape_desc, R.string.settings_search_keywords_avatar_shape, SettingsSearchPage.APPEARANCE, SettingsTarget.AVATAR_SHAPE),
        spec(R.string.settings_show_timestamps, R.string.settings_show_timestamps_desc, R.string.settings_search_keywords_timestamps, SettingsSearchPage.APPEARANCE, SettingsTarget.TIMESTAMPS),
        spec(R.string.settings_nickname_backgrounds, R.string.settings_nickname_backgrounds_desc, R.string.settings_search_keywords_nickname_backgrounds, SettingsSearchPage.APPEARANCE, SettingsTarget.NICKNAME_BACKGROUNDS),
        spec(R.string.settings_message_background_opacity, R.string.settings_message_background_opacity_desc, R.string.settings_search_keywords_message_background_opacity, SettingsSearchPage.APPEARANCE, SettingsTarget.MESSAGE_BACKGROUND_OPACITY),
        spec(R.string.settings_message_background_blur, R.string.settings_message_background_blur_desc, R.string.settings_search_keywords_message_background_blur, SettingsSearchPage.APPEARANCE, SettingsTarget.MESSAGE_BACKGROUND_BLUR),
        spec(R.string.settings_surface_effects, R.string.settings_surface_effects_desc, R.string.settings_search_keywords_surface_effects, SettingsSearchPage.APPEARANCE, SettingsTarget.SURFACE_EFFECTS),
        spec(R.string.settings_time_format, R.string.settings_time_format_custom_help, R.string.settings_search_keywords_time_format, SettingsSearchPage.APPEARANCE, SettingsTarget.TIME_FORMAT),
        spec(R.string.settings_message_spacing, R.string.settings_appearance_messages_section, R.string.settings_search_keywords_message_spacing, SettingsSearchPage.APPEARANCE, SettingsTarget.MESSAGE_SPACING),
        spec(R.string.settings_event_pill_style, R.string.settings_appearance_messages_section, R.string.settings_search_keywords_presence, SettingsSearchPage.APPEARANCE, SettingsTarget.EVENT_PILL_STYLE),
        spec(R.string.settings_bubble_corners, R.string.settings_bubble_corners_desc, R.string.settings_search_keywords_bubble_corners, SettingsSearchPage.APPEARANCE, SettingsTarget.BUBBLE_CORNERS),
        spec(R.string.settings_bubble_colors, R.string.settings_bubble_colors_desc, R.string.settings_search_keywords_bubble_colors, SettingsSearchPage.APPEARANCE, SettingsTarget.BUBBLE_COLORS),
        spec(R.string.settings_wallpaper, R.string.settings_appearance_summary, R.string.settings_search_keywords_wallpaper, SettingsSearchPage.APPEARANCE, SettingsTarget.WALLPAPER, "svg"),
        spec(R.string.settings_app_icon_section, R.string.settings_appearance_summary, R.string.settings_search_keywords_launcher_icon, SettingsSearchPage.APPEARANCE, SettingsTarget.LAUNCHER_ICON),
        spec(R.string.settings_presence_title, R.string.settings_presence_smart_desc, R.string.settings_search_keywords_presence, SettingsSearchPage.CHAT, SettingsTarget.PRESENCE),
        spec(R.string.settings_show_mode_changes, R.string.settings_show_mode_changes_desc, R.string.settings_search_keywords_mode_changes, SettingsSearchPage.CHAT, SettingsTarget.MODE_CHANGES),
        spec(R.string.settings_show_redacted_messages, R.string.settings_show_redacted_messages_desc, R.string.settings_search_keywords_deleted_messages, SettingsSearchPage.CHAT, SettingsTarget.DELETED_MESSAGES),
        spec(R.string.settings_reveal_same_color_irc_text, R.string.settings_reveal_same_color_irc_text_desc, R.string.settings_search_keywords_reveal_same_color_irc_text, SettingsSearchPage.CHAT, SettingsTarget.REVEAL_SAME_COLOR_IRC_TEXT),
        spec(R.string.settings_chat_list_messages_only, R.string.settings_chat_list_messages_only_desc, R.string.settings_search_keywords_chat_list_messages_only, SettingsSearchPage.CHAT, SettingsTarget.CHAT_LIST_MESSAGES_ONLY),
        spec(R.string.settings_chat_list_swipe, R.string.settings_chat_list_swipe_desc, R.string.settings_search_keywords_chat_list_swipe, SettingsSearchPage.CHAT, SettingsTarget.CHAT_LIST_SWIPE),
        spec(R.string.settings_hide_recents_previews, R.string.settings_hide_recents_previews_desc, R.string.settings_search_keywords_hide_recents_previews, SettingsSearchPage.SECURITY, SettingsTarget.HIDE_RECENTS_PREVIEWS),
        spec(R.string.settings_show_images, R.string.settings_show_images_desc, R.string.settings_search_keywords_images, SettingsSearchPage.SECURITY, SettingsTarget.IMAGES),
        spec(R.string.settings_show_link_previews, R.string.settings_show_link_previews_desc, R.string.settings_search_keywords_link_previews, SettingsSearchPage.SECURITY, SettingsTarget.LINK_PREVIEWS, "url"),
        spec(R.string.settings_show_call_cards, R.string.settings_show_call_cards_desc, R.string.settings_search_keywords_call_cards, SettingsSearchPage.SECURITY, SettingsTarget.CALL_CARDS),
        spec(R.string.settings_call_providers, R.string.settings_call_providers_desc, R.string.settings_search_keywords_call_providers, SettingsSearchPage.SECURITY, SettingsTarget.CALL_PROVIDERS, "Jitsi", "Nextcloud Talk", "Element Call", "LiveKit"),
        spec(R.string.settings_auto_media_unmetered, R.string.settings_auto_media_unmetered_desc, R.string.settings_search_keywords_media_unmetered, SettingsSearchPage.SECURITY, SettingsTarget.MEDIA_UNMETERED, "wifi"),
        spec(R.string.settings_auto_media_metered, R.string.settings_auto_media_metered_desc, R.string.settings_search_keywords_media_metered, SettingsSearchPage.SECURITY, SettingsTarget.MEDIA_METERED),
        spec(R.string.settings_channel_auto_load, R.string.settings_channel_auto_load_desc, R.string.settings_search_keywords_channel_auto_load, SettingsSearchPage.SECURITY, SettingsTarget.CHANNEL_AUTO_LOAD, "MB"),
        spec(R.string.settings_show_shared_avatars, R.string.settings_show_shared_avatars_desc, R.string.settings_search_keywords_shared_avatars, SettingsSearchPage.SECURITY, SettingsTarget.SHARED_AVATARS),
        spec(R.string.settings_auto_away, R.string.settings_auto_away_desc, R.string.settings_search_keywords_auto_away, SettingsSearchPage.CHAT, SettingsTarget.AUTO_AWAY),
        spec(R.string.settings_auto_away_delay, R.string.settings_auto_away_desc, R.string.settings_search_keywords_auto_away_delay, SettingsSearchPage.CHAT, SettingsTarget.AUTO_AWAY_DELAY),
        spec(R.string.settings_auto_away_message_title, R.string.settings_auto_away_message_hint, R.string.settings_search_keywords_away_message, SettingsSearchPage.CHAT, SettingsTarget.AWAY_MESSAGE),
        spec(R.string.settings_chat_sounds, R.string.settings_chat_sounds_configure_desc, R.string.settings_search_keywords_chat_sounds, SettingsSearchPage.CHAT_SOUNDS, SettingsTarget.CHAT_SOUNDS),
        spec(R.string.settings_composer_emoji, R.string.settings_composer_emoji_desc, R.string.settings_search_keywords_composer_emoji, SettingsSearchPage.CHAT, SettingsTarget.COMPOSER_EMOJI),
        spec(R.string.settings_composer_formatting_tools, R.string.settings_composer_formatting_tools_desc, R.string.settings_search_keywords_composer_formatting, SettingsSearchPage.CHAT, SettingsTarget.COMPOSER_FORMATTING),
        spec(R.string.settings_voice_message_button, R.string.settings_voice_message_button_desc, R.string.settings_search_keywords_voice_message_button, SettingsSearchPage.CHAT, SettingsTarget.VOICE_MESSAGE_BUTTON, "IRC"),
        spec(R.string.settings_nickname_tap_action, R.string.settings_nickname_tap_action_desc, R.string.settings_search_keywords_nickname_tap_action, SettingsSearchPage.CHAT, SettingsTarget.NICKNAME_TAP_ACTION),
        spec(R.string.settings_profile_display_name_first, R.string.settings_profile_display_name_first_summary, R.string.settings_search_keywords_profile_display_name_first, SettingsSearchPage.CHAT, SettingsTarget.PROFILE_DISPLAY_NAME_FIRST, "IRC"),
        spec(R.string.settings_reply_prefix, R.string.settings_reply_prefix_desc, R.string.settings_search_keywords_reply_prefix, SettingsSearchPage.CHAT, SettingsTarget.REPLY_PREFIX),
        spec(R.string.settings_swipe_to_reply, R.string.settings_swipe_to_reply_desc, R.string.settings_search_keywords_swipe_to_reply, SettingsSearchPage.CHAT, SettingsTarget.SWIPE_TO_REPLY),
        spec(R.string.settings_direct_connections, R.string.settings_direct_connections_summary, R.string.settings_search_keywords_direct_connections, SettingsSearchPage.SECURITY, SettingsTarget.DIRECT_CONNECTIONS, "dcc"),
        spec(R.string.settings_voice_quality, R.string.settings_voice_section, R.string.settings_search_keywords_voice_quality, SettingsSearchPage.CHAT, SettingsTarget.VOICE_QUALITY, "opus", "aac"),
        spec(R.string.settings_voice_noise_reduction, R.string.settings_voice_noise_reduction_desc, R.string.settings_search_keywords_voice_noise_reduction, SettingsSearchPage.CHAT, SettingsTarget.VOICE_NOISE_REDUCTION),
        spec(R.string.settings_voice_encryption, R.string.settings_voice_encryption_desc, R.string.settings_search_keywords_voice_encryption, SettingsSearchPage.SECURITY, SettingsTarget.VOICE_ENCRYPTION),
        spec(R.string.settings_send_typing_indicators, R.string.settings_send_typing_indicators_desc, R.string.settings_search_keywords_send_typing, SettingsSearchPage.SECURITY, SettingsTarget.SEND_TYPING, "ircv3"),
        spec(R.string.settings_show_typing_indicators, R.string.settings_show_typing_indicators_desc, R.string.settings_search_keywords_show_typing, SettingsSearchPage.SECURITY, SettingsTarget.SHOW_TYPING, "ircv3"),
        spec(R.string.settings_friends, R.string.settings_people, R.string.settings_search_keywords_friends, SettingsSearchPage.CHAT, SettingsTarget.FRIENDS),
        spec(R.string.settings_fools, R.string.settings_people, R.string.settings_search_keywords_fools, SettingsSearchPage.CHAT, SettingsTarget.FOOLS),
        spec(R.string.settings_fools_mode, R.string.settings_fools_mode_desc, R.string.settings_search_keywords_fools_mode, SettingsSearchPage.CHAT, SettingsTarget.FOOLS_MODE),
        spec(R.string.activity_title, R.string.settings_mentions_desc, R.string.settings_search_keywords_mentions, SettingsSearchPage.CHAT, SettingsTarget.MENTIONS),
        spec(R.string.settings_mentions_location, R.string.settings_mentions_desc, R.string.settings_search_keywords_mentions_location, SettingsSearchPage.CHAT, SettingsTarget.MENTIONS_LOCATION),
        spec(R.string.settings_keyword_highlights, R.string.settings_keyword_highlights_summary, R.string.settings_search_keywords_keyword_highlights, SettingsSearchPage.CHAT, SettingsTarget.KEYWORD_HIGHLIGHTS),
        spec(R.string.settings_history_sync_mode, R.string.settings_history_sync_disclosure, R.string.settings_search_keywords_history_sync_mode, SettingsSearchPage.HISTORY, SettingsTarget.HISTORY_SYNC_MODE),
        spec(R.string.settings_history_retention, R.string.settings_history_retention_desc, R.string.settings_search_keywords_history_retention, SettingsSearchPage.HISTORY, SettingsTarget.HISTORY_RETENTION),
        spec(R.string.settings_auto_compact, R.string.settings_auto_compact_desc, R.string.settings_search_keywords_auto_compact, SettingsSearchPage.HISTORY, SettingsTarget.AUTO_COMPACT),
        spec(R.string.settings_compact_database, R.string.settings_compact_database_search_desc, R.string.settings_search_keywords_compact_database, SettingsSearchPage.HISTORY, SettingsTarget.COMPACT_DATABASE),
        spec(R.string.settings_delivery_socket, R.string.settings_delivery_socket_desc, R.string.settings_search_keywords_persistent_delivery, SettingsSearchPage.DELIVERY, SettingsTarget.PERSISTENT_DELIVERY),
        spec(R.string.settings_delivery_push, R.string.settings_delivery_push_desc, R.string.settings_search_keywords_unified_push, SettingsSearchPage.DELIVERY, SettingsTarget.UNIFIED_PUSH),
        spec(R.string.settings_test_alert, R.string.settings_test_alert_explanation, R.string.settings_search_keywords_test_alert, SettingsSearchPage.DELIVERY, SettingsTarget.TEST_ALERT),
        spec(R.string.settings_start_on_boot, R.string.settings_start_on_boot_desc, R.string.settings_search_keywords_start_on_boot, SettingsSearchPage.DELIVERY, SettingsTarget.START_ON_BOOT),
        spec(R.string.settings_battery, R.string.settings_battery_desc, R.string.settings_search_keywords_battery, SettingsSearchPage.DELIVERY, SettingsTarget.BATTERY),
        spec(R.string.settings_upload_destination, R.string.settings_uploads_summary, R.string.settings_search_keywords_upload_provider, SettingsSearchPage.UPLOADS, SettingsTarget.UPLOAD_PROVIDER),
        spec(R.string.upload_strip_metadata, R.string.upload_strip_metadata_description, R.string.settings_search_keywords_upload_metadata, SettingsSearchPage.UPLOADS, SettingsTarget.UPLOAD_METADATA, "exif"),
        spec(R.string.settings_upload_limits, R.string.settings_upload_limit_desc_search, R.string.settings_search_keywords_upload_limit, SettingsSearchPage.UPLOADS, SettingsTarget.UPLOAD_LIMIT, "mib"),
        spec(R.string.backup_export_title, R.string.backup_export_guidance, R.string.settings_search_keywords_export_backup, SettingsSearchPage.BACKUP, SettingsTarget.EXPORT_BACKUP),
        spec(R.string.backup_import_title, R.string.backup_import_guidance, R.string.settings_search_keywords_import_backup, SettingsSearchPage.BACKUP, SettingsTarget.IMPORT_BACKUP),
        spec(R.string.labs_gestures, R.string.labs_gestures_desc, R.string.settings_search_keywords_gestures, SettingsSearchPage.LABS, SettingsTarget.GESTURES),
        spec(R.string.labs_dickord, R.string.labs_dickord_desc, R.string.settings_search_keywords_dickord, SettingsSearchPage.LABS, SettingsTarget.DICKORD, "dickord", "discord", "filehost"),
        spec(R.string.labs_global_feed, R.string.labs_global_feed_desc, R.string.settings_search_keywords_global_feed, SettingsSearchPage.LABS, SettingsTarget.GLOBAL_FEED),
        spec(R.string.labs_voice_invites, R.string.labs_voice_invites_desc, R.string.settings_search_keywords_voice_invites, SettingsSearchPage.LABS, SettingsTarget.VOICE_INVITES, "Jitsi", "Nextcloud Talk", "Element Call", "LiveKit"),
        spec(R.string.ai_model_library, R.string.ai_model_library_summary, R.string.settings_search_keywords_ai_models, SettingsSearchPage.AI_LABS, SettingsTarget.AI_MODELS, "whisper", "ggml", "GGUF", "Qwen"),
        spec(R.string.ai_dictation, R.string.ai_dictation_instruction, R.string.ai_english_fast, SettingsSearchPage.AI_LABS, SettingsTarget.AI_DICTATION),
        spec(R.string.ai_transcription, R.string.ai_transcription_summary, R.string.settings_search_keywords_ai_transcription, SettingsSearchPage.AI_LABS, SettingsTarget.AI_TRANSCRIPTION, "whisper"),
        spec(R.string.ai_text_tools, R.string.ai_text_tools_summary, R.string.settings_search_keywords_ai_text_tools, SettingsSearchPage.AI_LABS, SettingsTarget.AI_TEXT_TOOLS, "GGUF", "Qwen"),
        spec(R.string.chat_translation_label, R.string.ai_translation_settings_summary, R.string.ai_translation_settings_search_keywords, SettingsSearchPage.AI_LABS, SettingsTarget.AI_TRANSLATION),
        spec(R.string.read_aloud_title, R.string.read_aloud_settings_summary, R.string.settings_search_keywords_read_aloud, SettingsSearchPage.CHAT, SettingsTarget.READ_ALOUD, "TTS", "Android"),
        spec(R.string.about_diagnostic_logging, R.string.about_diagnostic_logging_summary, R.string.settings_search_keywords_diagnostics, SettingsSearchPage.ABOUT, SettingsTarget.DIAGNOSTICS),
        spec(R.string.about_license, R.string.about_license_gpl, R.string.settings_search_keywords_license, SettingsSearchPage.ABOUT, SettingsTarget.LICENSE),
        spec(R.string.settings_github, R.string.settings_github_url, R.string.settings_search_keywords_project, SettingsSearchPage.ABOUT, SettingsTarget.PROJECT),
    )
