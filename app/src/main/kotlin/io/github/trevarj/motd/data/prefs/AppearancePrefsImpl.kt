package io.github.trevarj.motd.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement
import javax.inject.Inject
import javax.inject.Singleton

internal val Context.appearanceDataStore by preferencesDataStore("appearance")
private val THEME = stringPreferencesKey("theme_preset_v1")
private val TRUE_BLACK = booleanPreferencesKey("true_black_v1")
private val FOLLOW_SYSTEM = booleanPreferencesKey("follow_system_v1")
private val PALETTE_MODE = stringPreferencesKey("palette_mode_v1")
private val CUSTOM_PALETTE_ID = stringPreferencesKey("custom_palette_id_v1")
private val CUSTOM_PALETTES = stringPreferencesKey("custom_palettes_v1")
private val LIGHT_PALETTE = stringPreferencesKey("light_palette_v1")
private val DARK_PALETTE = stringPreferencesKey("dark_palette_v1")
private val USE_THEME_TEXT_COLORS = booleanPreferencesKey("use_theme_text_colors_v1")
private val ADJUST_PALETTE_READABILITY = booleanPreferencesKey("adjust_palette_readability_v1")
private val WALLPAPER = stringPreferencesKey("wallpaper_preset_v1")
private val WALLPAPER_INTENSITY = intPreferencesKey("wallpaper_intensity_v1")
private val WALLPAPER_IMAGE = stringPreferencesKey("wallpaper_local_image_v1")
private val WALLPAPER_OUTLINE_COLOR = intPreferencesKey("wallpaper_outline_color_v1")
private val WALLPAPER_SCENIC_FOLLOW_SYSTEM = booleanPreferencesKey("wallpaper_scenic_follow_system_v1")
private val WALLPAPER_SCENIC_ANIMATION = booleanPreferencesKey("wallpaper_scenic_animation_v1")
private val WALLPAPER_PATTERN_REF = stringPreferencesKey("wallpaper_pattern_ref_v1")
internal val WALLPAPER_LIBRARY = stringPreferencesKey("wallpaper_library_v1")
private val UI_FONT_SCALE = intPreferencesKey("ui_font_scale_percent_v1")
private val CONVERSATION_FONT_SCALE = intPreferencesKey("conversation_font_scale_percent_v1")
private val FONT_CHOICE = stringPreferencesKey("font_choice_v1")
private val EMOJI_SET_ID = stringPreferencesKey("emoji_set_id_v1")
private val SHOW_TIMESTAMPS = booleanPreferencesKey("show_timestamps_v1")
private val TIME_FORMAT = stringPreferencesKey("time_format_v1")
private val CUSTOM_TIME_FORMAT_PATTERN = stringPreferencesKey("custom_time_format_pattern_v1")
private val MESSAGE_SPACING = stringPreferencesKey("message_spacing_v1")
private val EVENT_PILL_STYLE = stringPreferencesKey("event_pill_style_v1")
private val COMPOSER_STYLE = stringPreferencesKey("composer_style_v1")
private val COMPOSER_CARET_TRAIL_ENABLED = booleanPreferencesKey("composer_caret_trail_enabled_v1")
private val COMPOSER_CARET_TRAIL_STYLE = stringPreferencesKey("composer_caret_trail_style_v1")
private val INPUT_CORNER_STYLE = stringPreferencesKey("input_corner_style_v1")
private val AVATAR_SHAPE = stringPreferencesKey("avatar_shape_v1")
private val CHAT_CARD_CORNER_STYLE = stringPreferencesKey("chat_card_corner_style_v1")
private val COLLAPSE_TITLE_BAR = booleanPreferencesKey("collapse_title_bar_v1")
private val MEDIA_CORNER_STYLE = stringPreferencesKey("media_corner_style_v1")
private val UI_ICON_SET = stringPreferencesKey("ui_icon_set_v1")
private val BUBBLE_CORNER_STYLE = stringPreferencesKey("bubble_corner_style_v1")
private val TWO_LINE_MESSAGE_BORDERS = booleanPreferencesKey("two_line_message_borders")
private val CHAT_SHADOWS_ENABLED = booleanPreferencesKey("chat_shadows_enabled_v1")
private val NICKNAME_BACKGROUNDS_ENABLED = booleanPreferencesKey("nickname_backgrounds_enabled_v1")
private val MESSAGE_BACKGROUND_OPACITY = intPreferencesKey("message_background_opacity_v1")
private val MESSAGE_BACKGROUND_BLUR = intPreferencesKey("message_background_blur_v1")
private val SURFACE_EFFECTS = stringPreferencesKey("surface_effects_v1")
private val LINK_GLOBAL_OPACITY = booleanPreferencesKey("link_global_opacity_v1")
private val LINK_GLOBAL_BLUR = booleanPreferencesKey("link_global_blur_v1")
private val SENT_BUBBLE_COLOR_ROLE = stringPreferencesKey("sent_bubble_color_role_v1")
private val SENT_BUBBLE_COLOR_CUSTOM = intPreferencesKey("sent_bubble_color_custom_v1")
private val RECEIVED_BUBBLE_COLOR_ROLE = stringPreferencesKey("received_bubble_color_role_v1")
private val RECEIVED_BUBBLE_COLOR_CUSTOM = intPreferencesKey("received_bubble_color_custom_v1")
private val BADGE_PRESENTATION = stringPreferencesKey("badge_presentation_v1")
private val UNREAD_BADGE_COLOR = intPreferencesKey("unread_badge_color_v1")
private val MENTION_BADGE_COLOR = intPreferencesKey("mention_badge_color_v1")
private val MUTED_UNREAD_BADGE_COLOR = intPreferencesKey("muted_unread_badge_color_v1")
private val LAUNCHER_ICON = stringPreferencesKey("launcher_icon_v1")
private val SPLASH_SCREEN_ANIMATION = stringPreferencesKey("splash_screen_animation_v1")
private val CUSTOM_FONT_NAME = stringPreferencesKey("custom_font_name_v1")

internal data class StoredThemeResolution(
    val theme: ColorThemePreset,
    val trueBlack: Boolean,
)

internal fun resolveStoredTheme(
    name: String?,
    explicitTrueBlack: Boolean?,
): StoredThemeResolution {
    val storedTheme =
        name?.let { runCatching { ColorThemePreset.valueOf(it) }.getOrNull() }
            ?: ColorThemePreset.SYSTEM
    val legacyAmoled = storedTheme == ColorThemePreset.AMOLED
    return StoredThemeResolution(
        theme = if (legacyAmoled) ColorThemePreset.DARK else storedTheme,
        trueBlack = explicitTrueBlack ?: legacyAmoled,
    )
}

const val MAX_INSTALLED_PALETTES = 64
const val MAX_INSTALLED_PALETTE_BYTES = 512 * 1024
private val installedPaletteJson = Json { encodeDefaults = true }

private fun canonicalInstalledPalette(palette: InstalledPalette): InstalledPalette {
    validateInstalledPalette(palette)
    return palette.copy(document = decodePalette(encodePalette(palette.document)))
}

/** Shared preflight for storage and backup targets. Never drops invalid entries. */
fun validateInstalledPalettes(palettes: List<InstalledPalette>) {
    encodeInstalledPalettes(palettes)
}

private fun encodeInstalledPalettes(palettes: List<InstalledPalette>): String {
    if (palettes.size > MAX_INSTALLED_PALETTES) {
        throw PaletteException(PaletteError.TOO_LARGE, "Too many installed palettes")
    }
    if (palettes.map { it.document.id }.toSet().size != palettes.size) {
        throw PaletteException(PaletteError.INVALID, "Duplicate installed palette ID")
    }
    val text = installedPaletteJson.encodeToString(palettes.map(::canonicalInstalledPalette))
    if (text.toByteArray(Charsets.UTF_8).size > MAX_INSTALLED_PALETTE_BYTES) {
        throw PaletteException(PaletteError.TOO_LARGE, "Installed palettes exceed byte limit")
    }
    return text
}

private fun decodeInstalledPalettes(raw: String?): List<InstalledPalette> {
    if (raw == null) return emptyList()
    if (raw.toByteArray(Charsets.UTF_8).size > MAX_INSTALLED_PALETTE_BYTES) {
        throw PaletteException(PaletteError.TOO_LARGE, "Installed palettes exceed byte limit")
    }
    val array =
        installedPaletteJson.parseToJsonElement(raw) as? JsonArray
            ?: throw PaletteException(PaletteError.INVALID, "Installed palettes must be an array")
    if (array.size > MAX_INSTALLED_PALETTES) throw PaletteException(PaletteError.TOO_LARGE, "Too many installed palettes")
    val palettes =
        array.map { element ->
            val entry = element as? JsonObject ?: throw PaletteException(PaletteError.INVALID, "Invalid installed palette")
            for (key in listOf("catalogId", "sourceLink")) {
                val value = entry[key]
                if (value != null && value != JsonNull && (value !is JsonPrimitive || !value.isString)) {
                    throw PaletteException(PaletteError.INVALID, "Invalid $key")
                }
            }
            val revision = entry["catalogRevision"]
            if (revision != null && revision != JsonNull &&
                (revision !is JsonPrimitive || revision.isString || !Regex("[1-9][0-9]*").matches(revision.content))
            ) {
                throw PaletteException(PaletteError.INVALID, "Invalid catalog revision")
            }
            val document = entry["document"] ?: throw PaletteException(PaletteError.INVALID, "Missing palette document")
            val decoded = installedPaletteJson.decodeFromJsonElement<InstalledPalette>(entry)
            canonicalInstalledPalette(decoded.copy(document = decodePalette(document.toString().toByteArray(Charsets.UTF_8))))
        }
    validateInstalledPalettes(palettes)
    return palettes
}

private fun decodeStoredPaletteChoice(
    raw: String?,
    dark: Boolean,
    palettes: List<InstalledPalette>,
): PaletteChoice? {
    if (raw == null) return null
    val choice =
        try {
            installedPaletteJson.decodeFromString<PaletteChoice>(raw)
        } catch (_: IllegalArgumentException) {
            return PaletteChoice()
        }
    return choice.takeIf { it.supportsMode(dark, palettes) } ?: PaletteChoice()
}

private fun Preferences.storedPaletteSelection(palettes: List<InstalledPalette>): PaletteSelection =
    AppearanceConfig(
        theme = resolveStoredTheme(this[THEME], this[TRUE_BLACK]).theme,
        followSystem = this[FOLLOW_SYSTEM] ?: false,
        paletteMode = this[PALETTE_MODE]?.let { runCatching { PaletteMode.valueOf(it) }.getOrNull() },
        customPaletteId = this[CUSTOM_PALETTE_ID],
        customPalettes = palettes,
        lightPalette = decodeStoredPaletteChoice(this[LIGHT_PALETTE], false, palettes),
        darkPalette = decodeStoredPaletteChoice(this[DARK_PALETTE], true, palettes),
    ).paletteSelection

private fun MutablePreferences.writePaletteSelection(selection: PaletteSelection) {
    val legacy = selection.choiceFor(selection.mode == PaletteMode.DARK)
    this[THEME] = legacy.builtin.name
    this[PALETTE_MODE] = selection.mode.name
    legacy.installedId?.let { this[CUSTOM_PALETTE_ID] = it } ?: remove(CUSTOM_PALETTE_ID)
    this[LIGHT_PALETTE] = installedPaletteJson.encodeToString(selection.light)
    this[DARK_PALETTE] = installedPaletteJson.encodeToString(selection.dark)
    remove(FOLLOW_SYSTEM)
}

internal class WallpaperLibrarySnapshot(
    internal val raw: String?,
    val library: WallpaperLibrary?,
    val readError: WallpaperLibraryReadError? = null,
) {
    fun requireLibrary(): WallpaperLibrary = library ?: throw WallpaperLibraryException(requireNotNull(readError))
}

@Volatile
private var cachedWallpaperLibrary = WallpaperLibrarySnapshot(null, WallpaperLibrary())
private val wallpaperLibraryCacheLock = Any()

internal suspend fun Preferences.wallpaperLibrarySnapshot(): WallpaperLibrarySnapshot {
    val raw = this[WALLPAPER_LIBRARY]
    cachedWallpaperLibrary.let { if (it.raw == raw) return it }
    return withContext(Dispatchers.Default) {
        synchronized(wallpaperLibraryCacheLock) {
            cachedWallpaperLibrary.let { if (it.raw == raw) return@synchronized it }
            val snapshot =
                try {
                    WallpaperLibrarySnapshot(raw, decodeWallpaperLibrary(raw))
                } catch (error: WallpaperLibraryException) {
                    WallpaperLibrarySnapshot(raw, null, error.error)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    WallpaperLibrarySnapshot(raw, null, WallpaperLibraryReadError.INVALID)
                }
            cachedWallpaperLibrary = snapshot
            snapshot
        }
    }
}

// A malformed explicit reference must not pick up the legacy null-reference ink and intensity.
private val invalidWallpaperRef = WallpaperPatternRef(WallpaperPatternRefKind.SAVED, "")

@Volatile
private var cachedWallpaperRef: Pair<String, WallpaperPatternRef>? = null

private fun Preferences.storedWallpaperRef(): WallpaperPatternRef? {
    val raw = this[WALLPAPER_PATTERN_REF] ?: return null
    cachedWallpaperRef?.let { if (it.first == raw) return it.second }
    val ref =
        if (raw.length <= 512) {
            try {
                decodeWallpaperValue<WallpaperPatternRef>(wallpaperJson.parseToJsonElement(raw))
            } catch (_: IllegalArgumentException) {
                invalidWallpaperRef
            }
        } else {
            invalidWallpaperRef
        }
    cachedWallpaperRef = raw to ref
    return ref
}

internal fun Preferences.storedWallpaper(): WallpaperSelection {
    if (
        WALLPAPER !in this && WALLPAPER_PATTERN_REF !in this && WALLPAPER_INTENSITY !in this &&
        WALLPAPER_OUTLINE_COLOR !in this && WALLPAPER_IMAGE !in this &&
        WALLPAPER_SCENIC_FOLLOW_SYSTEM !in this && WALLPAPER_SCENIC_ANIMATION !in this
    ) {
        return WallpaperStarters.factorySelection
    }
    val preset = chatWallpaperPresetFromStored(this[WALLPAPER])
    return WallpaperSelection(
        preset = preset,
        intensity = (this[WALLPAPER_INTENSITY] ?: DEFAULT_WALLPAPER_INTENSITY).coerceIn(0, 100),
        localImageName = this[WALLPAPER_IMAGE],
        outlineColor = this[WALLPAPER_OUTLINE_COLOR]?.or(0xff000000.toInt()),
        scenicFollowSystem = this[WALLPAPER_SCENIC_FOLLOW_SYSTEM] ?: true,
        scenicAnimationEnabled = this[WALLPAPER_SCENIC_ANIMATION] ?: true,
        patternRef = if (preset == ChatWallpaperPreset.PATTERN) storedWallpaperRef() else null,
    )
}

internal fun MutablePreferences.writeWallpaper(selection: WallpaperSelection) {
    val normalized = selection.normalized()
    this[WALLPAPER] = normalized.preset.name
    this[WALLPAPER_INTENSITY] = normalized.intensity
    normalized.localImageName?.let { this[WALLPAPER_IMAGE] = it } ?: remove(WALLPAPER_IMAGE)
    normalized.outlineColor?.let { this[WALLPAPER_OUTLINE_COLOR] = it } ?: remove(WALLPAPER_OUTLINE_COLOR)
    this[WALLPAPER_SCENIC_FOLLOW_SYSTEM] = normalized.scenicFollowSystem
    this[WALLPAPER_SCENIC_ANIMATION] = normalized.scenicAnimationEnabled
    val ref = normalized.patternRef.takeIf { normalized.preset == ChatWallpaperPreset.PATTERN }
    if (ref == null) {
        remove(WALLPAPER_PATTERN_REF)
    } else if (ref != storedWallpaperRef()) {
        this[WALLPAPER_PATTERN_REF] = wallpaperJson.encodeToString(ref)
    }
}

@Singleton
class AppearancePrefsImpl
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) : AppearancePrefs {
        private val store = context.appearanceDataStore
        private var cachedPaletteRaw: String? = null
        private var cachedPalettes: List<InstalledPalette> = emptyList()
        private var cachedPaletteError: PaletteReadError? = null

        @Synchronized
        private fun readPalettes(raw: String?): Pair<List<InstalledPalette>, PaletteReadError?> {
            if (raw == cachedPaletteRaw) return cachedPalettes to cachedPaletteError
            var readError: PaletteReadError? = null
            val palettes =
                try {
                    decodeInstalledPalettes(raw)
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    readError =
                        if (error is PaletteException && error.error == PaletteError.TOO_LARGE) {
                            PaletteReadError.TOO_LARGE
                        } else {
                            PaletteReadError.INVALID
                        }
                    emptyList()
                }
            cachedPaletteRaw = raw
            cachedPalettes = palettes
            cachedPaletteError = readError
            return palettes to readError
        }

        override val config: Flow<AppearanceConfig> =
            store.data.map { prefs ->
                val storedTheme = resolveStoredTheme(prefs[THEME], prefs[TRUE_BLACK])
                val (palettes, paletteReadError) = readPalettes(prefs[CUSTOM_PALETTES])
                val wallpaperLibrary = prefs.wallpaperLibrarySnapshot()
                AppearanceConfig(
                    theme = storedTheme.theme,
                    wallpaper = prefs.storedWallpaper(),
                    wallpaperLibrary = wallpaperLibrary.library,
                    wallpaperLibraryReadError = wallpaperLibrary.readError,
                    uiFontScalePercent =
                        normalizeFontScalePercent(
                            prefs[UI_FONT_SCALE] ?: DEFAULT_FONT_SCALE_PERCENT,
                        ),
                    conversationFontScalePercent =
                        normalizeFontScalePercent(
                            prefs[CONVERSATION_FONT_SCALE] ?: DEFAULT_FONT_SCALE_PERCENT,
                        ),
                    trueBlack = storedTheme.trueBlack,
                    followSystem = prefs[FOLLOW_SYSTEM] ?: false,
                    useThemeTextColors = prefs[USE_THEME_TEXT_COLORS] ?: false,
                    adjustPaletteReadability = prefs[ADJUST_PALETTE_READABILITY] ?: false,
                    fontChoice =
                        prefs[FONT_CHOICE]?.let { runCatching { FontChoice.valueOf(it) }.getOrNull() }
                            ?: FontChoice.SYSTEM,
                    emojiSetId = normalizeEmojiSetId(prefs[EMOJI_SET_ID]),
                    showTimestamps = prefs[SHOW_TIMESTAMPS] ?: true,
                    timeFormat =
                        prefs[TIME_FORMAT]?.let { runCatching { TimeFormat.valueOf(it) }.getOrNull() }
                            ?: TimeFormat.AUTO,
                    customTimeFormatPattern =
                        prefs[CUSTOM_TIME_FORMAT_PATTERN]?.takeIf { it.isNotBlank() }
                            ?: DEFAULT_CUSTOM_TIME_FORMAT,
                    messageSpacing =
                        prefs[MESSAGE_SPACING]?.let { runCatching { MessageSpacing.valueOf(it) }.getOrNull() }
                            ?: MessageSpacing.DEFAULT,
                    eventPillStyle =
                        prefs[EVENT_PILL_STYLE]?.let { saved -> EventPillStyle.entries.find { it.name == saved } }
                            ?: EventPillStyle.SMALL_CAPSULE,
                    composerStyle =
                        prefs[COMPOSER_STYLE]?.let { runCatching { ComposerStyle.valueOf(it) }.getOrNull() }
                            ?: ComposerStyle.COMFORTABLE,
                    composerCaretTrailEnabled = prefs[COMPOSER_CARET_TRAIL_ENABLED] ?: false,
                    composerCaretTrailStyle =
                        prefs[COMPOSER_CARET_TRAIL_STYLE]?.let { runCatching { ComposerCaretTrailStyle.valueOf(it) }.getOrNull() }
                            ?: ComposerCaretTrailStyle.TORPEDO,
                    inputCornerStyle =
                        prefs[INPUT_CORNER_STYLE]?.let { runCatching { UiCornerStyle.valueOf(it) }.getOrNull() }
                            ?: UiCornerStyle.DEFAULT,
                    avatarShape =
                        prefs[AVATAR_SHAPE]?.let { runCatching { AvatarShape.valueOf(it) }.getOrNull() }
                            ?: AvatarShape.DEFAULT,
                    chatCardCornerStyle =
                        prefs[CHAT_CARD_CORNER_STYLE]?.let { runCatching { UiCornerStyle.valueOf(it) }.getOrNull() }
                            ?: UiCornerStyle.DEFAULT,
                    collapseTitleBar = prefs[COLLAPSE_TITLE_BAR] ?: true,
                    mediaCornerStyle =
                        prefs[MEDIA_CORNER_STYLE]?.let { runCatching { UiCornerStyle.valueOf(it) }.getOrNull() }
                            ?: UiCornerStyle.DEFAULT,
                    uiIconSet =
                        prefs[UI_ICON_SET]?.let { runCatching { UiIconSet.valueOf(it) }.getOrNull() }
                            ?: UiIconSet.MATERIAL,
                    bubbleCornerStyle =
                        prefs[BUBBLE_CORNER_STYLE]
                            ?.let { runCatching { BubbleCornerStyle.valueOf(it) }.getOrNull() }
                            ?: BubbleCornerStyle.ROUNDED,
                    twoLineMessageBorders = prefs[TWO_LINE_MESSAGE_BORDERS] ?: true,
                    chatShadowsEnabled = prefs[CHAT_SHADOWS_ENABLED] ?: false,
                    nicknameBackgroundsEnabled = prefs[NICKNAME_BACKGROUNDS_ENABLED] ?: true,
                    messageBackgroundOpacityPercent = (prefs[MESSAGE_BACKGROUND_OPACITY] ?: 100).coerceIn(0, 100),
                    messageBackgroundBlur = (prefs[MESSAGE_BACKGROUND_BLUR] ?: 0).coerceIn(0, 100),
                    surfaceEffects = prefs[SURFACE_EFFECTS]?.let { runCatching { Json.decodeFromString<SurfaceEffects>(it).normalized() }.getOrNull() } ?: SurfaceEffects(),
                    linkGlobalOpacity = prefs[LINK_GLOBAL_OPACITY] ?: false,
                    linkGlobalBlur = prefs[LINK_GLOBAL_BLUR] ?: false,
                    sentBubbleColor = storedComfortableBubbleColor(prefs[SENT_BUBBLE_COLOR_ROLE], prefs[SENT_BUBBLE_COLOR_CUSTOM]),
                    receivedBubbleColor = storedComfortableBubbleColor(prefs[RECEIVED_BUBBLE_COLOR_ROLE], prefs[RECEIVED_BUBBLE_COLOR_CUSTOM]),
                    badgePresentation = prefs[BADGE_PRESENTATION]?.let { runCatching { Json.decodeFromString<BadgePresentation>(it) }.getOrNull() } ?: BadgePresentation.Current,
                    unreadBadgeColor = prefs[UNREAD_BADGE_COLOR]?.or(0xff000000.toInt()),
                    mentionBadgeColor = prefs[MENTION_BADGE_COLOR]?.or(0xff000000.toInt()),
                    mutedUnreadBadgeColor = prefs[MUTED_UNREAD_BADGE_COLOR]?.or(0xff000000.toInt()),
                    launcherIcon =
                        prefs[LAUNCHER_ICON]?.let { runCatching { LauncherIcon.valueOf(it) }.getOrNull() }
                            ?: LauncherIcon.MONO,
                    splashScreenAnimation =
                        prefs[SPLASH_SCREEN_ANIMATION]
                            ?.let { runCatching { SplashScreenAnimation.valueOf(it) }.getOrNull() }
                            ?: SplashScreenAnimation.EDGE_TRACE,
                    customFontName = prefs[CUSTOM_FONT_NAME] ?: "",
                    paletteMode = prefs[PALETTE_MODE]?.let { runCatching { PaletteMode.valueOf(it) }.getOrNull() },
                    customPaletteId = prefs[CUSTOM_PALETTE_ID],
                    customPalettes = palettes,
                    lightPalette = decodeStoredPaletteChoice(prefs[LIGHT_PALETTE], false, palettes),
                    darkPalette = decodeStoredPaletteChoice(prefs[DARK_PALETTE], true, palettes),
                    customPaletteReadError = paletteReadError,
                )
            }

        override suspend fun selectPalette(selection: PaletteSelection) {
            store.edit { prefs ->
                val palettes = if (selection.light.installedId == null && selection.dark.installedId == null) emptyList() else decodeInstalledPalettes(prefs[CUSTOM_PALETTES])
                prefs.writePaletteSelection(normalizePaletteSelection(selection, palettes))
                if (selection.light.builtin == ColorThemePreset.AMOLED || selection.dark.builtin == ColorThemePreset.AMOLED) prefs[TRUE_BLACK] = true
            }
        }

        override suspend fun savePalette(
            palette: InstalledPalette,
            apply: Boolean,
            mode: PaletteMode,
            targetInstalledId: String?,
            expectedTarget: InstalledPalette?,
        ) {
            store.edit { prefs ->
                val palettes = decodeInstalledPalettes(prefs[CUSTOM_PALETTES])
                val canonical = canonicalInstalledPalette(palette)
                val existing = palettes.find { it.document.id == canonical.document.id }
                if (targetInstalledId != null) {
                    require(targetInstalledId == canonical.document.id && existing != null) { "Update target is no longer installed" }
                }
                require(expectedTarget == null || (targetInstalledId != null && existing == expectedTarget)) {
                    "Update target has changed"
                }
                val saved = canonical
                val target =
                    if (existing == null) {
                        palettes + saved
                    } else {
                        palettes.map {
                            if (it.document.id == saved.document.id) saved else it
                        }
                    }
                val selection = prefs.storedPaletteSelection(palettes)
                val repaired =
                    selection.copy(
                        light = selection.light.takeIf { it.supportsMode(false, target) } ?: PaletteChoice(),
                        dark = selection.dark.takeIf { it.supportsMode(true, target) } ?: PaletteChoice(),
                    )
                val nextSelection =
                    if (apply) {
                        repaired.withChoice(PaletteChoice(installedId = saved.document.id), mode, target)
                    } else {
                        repaired
                    }
                val encoded = encodeInstalledPalettes(target)
                prefs[CUSTOM_PALETTES] = encoded
                prefs.writePaletteSelection(normalizePaletteSelection(nextSelection, target))
            }
        }

        override suspend fun removePalette(id: String) {
            store.edit { prefs ->
                val palettes = decodeInstalledPalettes(prefs[CUSTOM_PALETTES])
                val selection = prefs.storedPaletteSelection(palettes)
                val target = palettes.filterNot { it.document.id == id }
                val encoded = encodeInstalledPalettes(target)
                prefs[CUSTOM_PALETTES] = encoded
                prefs.writePaletteSelection(
                    selection.copy(
                        light = selection.light.takeUnless { it.installedId == id } ?: PaletteChoice(),
                        dark = selection.dark.takeUnless { it.installedId == id } ?: PaletteChoice(),
                    ),
                )
            }
        }

        override suspend fun restorePalettes(
            palettes: List<InstalledPalette>,
            selection: PaletteSelection,
        ) {
            store.edit { prefs ->
                val encoded = encodeInstalledPalettes(palettes)
                val normalized = normalizePaletteSelection(selection, palettes)
                prefs[CUSTOM_PALETTES] = encoded
                prefs.writePaletteSelection(normalized)
                if (selection.light.builtin == ColorThemePreset.AMOLED || selection.dark.builtin == ColorThemePreset.AMOLED) prefs[TRUE_BLACK] = true
            }
        }

        override suspend fun setTrueBlack(enabled: Boolean) {
            store.edit { it[TRUE_BLACK] = enabled }
        }

        override suspend fun setUseThemeTextColors(enabled: Boolean) {
            store.edit { it[USE_THEME_TEXT_COLORS] = enabled }
        }

        override suspend fun setAdjustPaletteReadability(enabled: Boolean) {
            store.edit { it[ADJUST_PALETTE_READABILITY] = enabled }
        }

        override suspend fun setWallpaper(selection: WallpaperSelection) {
            store.edit { prefs ->
                val ref = selection.patternRef.takeIf { selection.preset == ChatWallpaperPreset.PATTERN }
                if (ref != null && ref != prefs.storedWallpaper().patternRef) {
                    require(ref.isValidIn(prefs.wallpaperLibrarySnapshot().requireLibrary())) { "Invalid wallpaper reference" }
                }
                prefs.writeWallpaper(selection)
            }
        }

        override suspend fun setUiFontScale(percent: Int) {
            store.edit { it[UI_FONT_SCALE] = normalizeFontScalePercent(percent) }
        }

        override suspend fun setConversationFontScale(percent: Int) {
            store.edit { it[CONVERSATION_FONT_SCALE] = normalizeFontScalePercent(percent) }
        }

        override suspend fun setFontChoice(choice: FontChoice) {
            store.edit { it[FONT_CHOICE] = choice.name }
        }

        override suspend fun setEmojiSetId(id: String) {
            require(normalizeEmojiSetId(id) == id) { "Invalid emoji set ID" }
            store.edit { it[EMOJI_SET_ID] = id }
        }

        override suspend fun setShowTimestamps(enabled: Boolean) {
            store.edit { it[SHOW_TIMESTAMPS] = enabled }
        }

        override suspend fun setTimeFormat(format: TimeFormat) {
            store.edit { it[TIME_FORMAT] = format.name }
        }

        override suspend fun setCustomTimeFormatPattern(pattern: String) {
            store.edit { it[CUSTOM_TIME_FORMAT_PATTERN] = pattern.ifBlank { DEFAULT_CUSTOM_TIME_FORMAT } }
        }

        override suspend fun setMessageSpacing(spacing: MessageSpacing) {
            store.edit { it[MESSAGE_SPACING] = spacing.name }
        }

        override suspend fun setEventPillStyle(style: EventPillStyle) {
            store.edit { it[EVENT_PILL_STYLE] = style.name }
        }

        override suspend fun setComposerStyle(style: ComposerStyle) {
            store.edit { it[COMPOSER_STYLE] = style.name }
        }

        override suspend fun setComposerCaretTrailEnabled(enabled: Boolean) {
            store.edit { it[COMPOSER_CARET_TRAIL_ENABLED] = enabled }
        }

        override suspend fun setComposerCaretTrailStyle(style: ComposerCaretTrailStyle) {
            store.edit { it[COMPOSER_CARET_TRAIL_STYLE] = style.name }
        }

        override suspend fun setInputCornerStyle(style: UiCornerStyle) {
            store.edit { it[INPUT_CORNER_STYLE] = style.name }
        }

        override suspend fun setAvatarShape(shape: AvatarShape) {
            store.edit { it[AVATAR_SHAPE] = shape.name }
        }

        override suspend fun setChatCardCornerStyle(style: UiCornerStyle) {
            store.edit { it[CHAT_CARD_CORNER_STYLE] = style.name }
        }

        override suspend fun setCollapseTitleBar(enabled: Boolean) {
            store.edit { it[COLLAPSE_TITLE_BAR] = enabled }
        }

        override suspend fun setMediaCornerStyle(style: UiCornerStyle) {
            store.edit { it[MEDIA_CORNER_STYLE] = style.name }
        }

        override suspend fun setUiIconSet(iconSet: UiIconSet) {
            store.edit { it[UI_ICON_SET] = iconSet.name }
        }

        override suspend fun setBubbleCornerStyle(style: BubbleCornerStyle) {
            store.edit { it[BUBBLE_CORNER_STYLE] = style.name }
        }

        override suspend fun setTwoLineMessageBorders(enabled: Boolean) {
            store.edit { it[TWO_LINE_MESSAGE_BORDERS] = enabled }
        }

        override suspend fun setChatShadowsEnabled(enabled: Boolean) {
            store.edit { it[CHAT_SHADOWS_ENABLED] = enabled }
        }

        override suspend fun setNicknameBackgroundsEnabled(enabled: Boolean) {
            store.edit { it[NICKNAME_BACKGROUNDS_ENABLED] = enabled }
        }

        override suspend fun setMessageBackgroundOpacity(percent: Int) = editGlobalEffect(null, percent, opacity = true)

        override suspend fun setMessageBackgroundBlur(intensity: Int) = editGlobalEffect(null, intensity, opacity = false)

        override suspend fun setSurfaceOpacity(
            surface: EffectSurface,
            percent: Int,
        ) = editGlobalEffect(surface, percent, opacity = true)

        override suspend fun setSurfaceBlur(
            surface: EffectSurface,
            percent: Int,
        ) = editGlobalEffect(surface, percent, opacity = false)

        private fun storedEffects(prefs: Preferences): SurfaceEffects = prefs[SURFACE_EFFECTS]?.let { runCatching { Json.decodeFromString<SurfaceEffects>(it).normalized() }.getOrNull() } ?: SurfaceEffects()

        private suspend fun editGlobalEffect(
            surface: EffectSurface?,
            percent: Int,
            opacity: Boolean,
        ) {
            val value = percent.coerceIn(0, 100)
            store.edit { prefs ->
                val linked = prefs[if (opacity) LINK_GLOBAL_OPACITY else LINK_GLOBAL_BLUR] ?: false
                if (surface == null || linked) prefs[if (opacity) MESSAGE_BACKGROUND_OPACITY else MESSAGE_BACKGROUND_BLUR] = value
                if (surface != null || linked) {
                    val effects = storedEffects(prefs)
                    val surfaces = effects.surfaces.toMutableMap()
                    for (target in if (linked) EffectSurface.entries else listOfNotNull(surface)) {
                        val old = effects[target]
                        surfaces[target] = if (opacity) old.copy(opacityPercent = value) else old.copy(blurPercent = value)
                    }
                    prefs[SURFACE_EFFECTS] = Json.encodeToString(effects.copy(surfaces = surfaces))
                }
            }
        }

        override suspend fun setSurfaceEffectsEnabled(enabled: Boolean) {
            store.edit { it[SURFACE_EFFECTS] = Json.encodeToString(storedEffects(it).copy(enabled = enabled)) }
        }

        override suspend fun setLinkGlobalOpacity(enabled: Boolean) {
            store.edit { it[LINK_GLOBAL_OPACITY] = enabled }
        }

        override suspend fun setLinkGlobalBlur(enabled: Boolean) {
            store.edit { it[LINK_GLOBAL_BLUR] = enabled }
        }

        override suspend fun restoreGlobalEffects(config: AppearanceConfig) {
            store.edit {
                it[MESSAGE_BACKGROUND_OPACITY] = config.messageBackgroundOpacityPercent.coerceIn(0, 100)
                it[MESSAGE_BACKGROUND_BLUR] = config.messageBackgroundBlur.coerceIn(0, 100)
                it[SURFACE_EFFECTS] = Json.encodeToString(config.surfaceEffects.normalized())
                it[LINK_GLOBAL_OPACITY] = config.linkGlobalOpacity
                it[LINK_GLOBAL_BLUR] = config.linkGlobalBlur
            }
        }

        override suspend fun setSentBubbleColor(color: ComfortableBubbleColor) {
            store.edit { it.storeComfortableBubbleColor(SENT_BUBBLE_COLOR_ROLE, SENT_BUBBLE_COLOR_CUSTOM, color) }
        }

        override suspend fun setReceivedBubbleColor(color: ComfortableBubbleColor) {
            store.edit { it.storeComfortableBubbleColor(RECEIVED_BUBBLE_COLOR_ROLE, RECEIVED_BUBBLE_COLOR_CUSTOM, color) }
        }

        override suspend fun setBadgePresentation(presentation: BadgePresentation) {
            store.edit { it[BADGE_PRESENTATION] = Json.encodeToString(presentation) }
        }

        override suspend fun setUnreadBadgeColor(color: Int?) = setBadgeColor(UNREAD_BADGE_COLOR, color)

        override suspend fun setMentionBadgeColor(color: Int?) = setBadgeColor(MENTION_BADGE_COLOR, color)

        override suspend fun setMutedUnreadBadgeColor(color: Int?) = setBadgeColor(MUTED_UNREAD_BADGE_COLOR, color)

        private suspend fun setBadgeColor(
            key: Preferences.Key<Int>,
            color: Int?,
        ) {
            store.edit { prefs ->
                if (color == null) prefs.remove(key) else prefs[key] = color.or(0xff000000.toInt())
            }
        }

        override suspend fun setLauncherIcon(icon: LauncherIcon) {
            store.edit { it[LAUNCHER_ICON] = icon.name }
        }

        override suspend fun setSplashScreenAnimation(animation: SplashScreenAnimation) {
            store.edit { it[SPLASH_SCREEN_ANIMATION] = animation.name }
        }

        override suspend fun setCustomFontName(name: String) {
            store.edit { it[CUSTOM_FONT_NAME] = name }
        }
    }

private fun storedComfortableBubbleColor(
    role: String?,
    custom: Int?,
): ComfortableBubbleColor =
    ComfortableBubbleColor(
        role = role?.let { runCatching { ComfortableBubbleColorRole.valueOf(it) }.getOrNull() } ?: ComfortableBubbleColorRole.DEFAULT,
        customColor = custom,
    ).normalized()

private fun androidx.datastore.preferences.core.MutablePreferences.storeComfortableBubbleColor(
    roleKey: androidx.datastore.preferences.core.Preferences.Key<String>,
    customKey: androidx.datastore.preferences.core.Preferences.Key<Int>,
    color: ComfortableBubbleColor,
) {
    val normalized = color.normalized()
    this[roleKey] = normalized.role.name
    normalized.customColor?.let { this[customKey] = it } ?: remove(customKey)
}
