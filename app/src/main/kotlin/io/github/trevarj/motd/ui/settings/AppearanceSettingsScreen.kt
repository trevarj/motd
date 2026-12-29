package io.github.trevarj.motd.ui.settings

import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.ColorLens
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.ViewAgenda
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.trevarj.motd.R
import io.github.trevarj.motd.data.emoji.EmojiDownloadProgress
import io.github.trevarj.motd.data.emoji.EmojiSets
import io.github.trevarj.motd.data.prefs.AppearanceConfig
import io.github.trevarj.motd.data.prefs.AvatarShape
import io.github.trevarj.motd.data.prefs.AvatarStyle
import io.github.trevarj.motd.data.prefs.BubbleCornerStyle
import io.github.trevarj.motd.data.prefs.ColorThemePreset
import io.github.trevarj.motd.data.prefs.ComfortableBubbleColor
import io.github.trevarj.motd.data.prefs.CompactNickBrackets
import io.github.trevarj.motd.data.prefs.ComposerCaretTrailStyle
import io.github.trevarj.motd.data.prefs.ComposerStyle
import io.github.trevarj.motd.data.prefs.DEFAULT_FONT_SCALE_PERCENT
import io.github.trevarj.motd.data.prefs.EventPillStyle
import io.github.trevarj.motd.data.prefs.FONT_SCALE_STEP_PERCENT
import io.github.trevarj.motd.data.prefs.FolderDisplayMode
import io.github.trevarj.motd.data.prefs.FontChoice
import io.github.trevarj.motd.data.prefs.LauncherIcon
import io.github.trevarj.motd.data.prefs.LayoutDensity
import io.github.trevarj.motd.data.prefs.MAX_FONT_SCALE_PERCENT
import io.github.trevarj.motd.data.prefs.MIN_FONT_SCALE_PERCENT
import io.github.trevarj.motd.data.prefs.MessageSpacing
import io.github.trevarj.motd.data.prefs.NickColorPalette
import io.github.trevarj.motd.data.prefs.NickMentionStyle
import io.github.trevarj.motd.data.prefs.PaletteMode
import io.github.trevarj.motd.data.prefs.PaletteSelection
import io.github.trevarj.motd.data.prefs.Settings
import io.github.trevarj.motd.data.prefs.TimeFormat
import io.github.trevarj.motd.data.prefs.TypingIndicatorPlacement
import io.github.trevarj.motd.data.prefs.UiCornerStyle
import io.github.trevarj.motd.data.prefs.UiIconSet
import io.github.trevarj.motd.data.prefs.WallpaperSelection
import io.github.trevarj.motd.data.prefs.customPalette
import io.github.trevarj.motd.data.prefs.normalizePaletteSelection
import io.github.trevarj.motd.data.prefs.paletteSelection
import io.github.trevarj.motd.data.prefs.resolveWallpaper
import io.github.trevarj.motd.ui.chat.ChatWallpaperPicker
import io.github.trevarj.motd.ui.chat.WallpaperColorDialog
import io.github.trevarj.motd.ui.chat.wallpaperColorHex
import io.github.trevarj.motd.ui.chatlist.FolderLayoutPreview
import io.github.trevarj.motd.ui.components.ChatLayoutPreview
import io.github.trevarj.motd.ui.components.Composer
import io.github.trevarj.motd.ui.components.MentionBadge
import io.github.trevarj.motd.ui.components.UnreadBadge
import io.github.trevarj.motd.ui.components.captureSurfaceBackdrop
import io.github.trevarj.motd.ui.components.densityDescription
import io.github.trevarj.motd.ui.components.densityLabel
import io.github.trevarj.motd.ui.nav.SettingsTarget
import io.github.trevarj.motd.ui.theme.ConversationTypography
import io.github.trevarj.motd.ui.theme.LocalMentionBadgeColor
import io.github.trevarj.motd.ui.theme.MotdMotion
import io.github.trevarj.motd.ui.theme.MotdTheme
import io.github.trevarj.motd.ui.theme.SheetSystemBars
import io.github.trevarj.motd.ui.theme.TimestampConfig
import io.github.trevarj.motd.ui.theme.fontFamily
import io.github.trevarj.motd.ui.theme.readableForeground
import io.github.trevarj.motd.ui.theme.readableTextButtonColors
import io.github.trevarj.motd.ui.theme.rememberAppFontFamily
import io.github.trevarj.motd.ui.theme.resolvedMode
import java.io.File
import kotlin.math.roundToInt
import android.provider.Settings as AndroidSettings
import io.github.trevarj.motd.ui.components.EffectModalBottomSheet as ModalBottomSheet
import io.github.trevarj.motd.ui.components.EmojiOutlinedTextField as OutlinedTextField
import io.github.trevarj.motd.ui.components.EmojiText as Text
import io.github.trevarj.motd.ui.theme.UiIcon as Icon

/** Appearance category: theme, dynamic color, layout density, avatar style, nick colors, wallpaper. */
@Composable
fun AppearanceSettingsScreen(
    onBack: () -> Unit = {},
    onOpenNickColors: () -> Unit = {},
    onOpenPalettes: () -> Unit,
    onOpenWallpaperWorkshop: () -> Unit,
    onOpenSurfaceEffects: (SettingsTarget?) -> Unit = {},
    target: SettingsTarget? = null,
    viewModel: AppearanceSettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val emojiState by viewModel.emojiState.collectAsStateWithLifecycle()
    val emojiProgress by viewModel.emojiProgress.collectAsStateWithLifecycle()
    val wallpaperFailedMessage = stringResource(R.string.settings_wallpaper_invalid)
    val wallpaperImporting by viewModel.wallpaperImporting.collectAsStateWithLifecycle()
    var importedWallpaper by remember { mutableStateOf<WallpaperSelection?>(null) }
    LaunchedEffect(viewModel) {
        viewModel.importedWallpaper.collect { importedWallpaper = it }
    }
    LaunchedEffect(viewModel, wallpaperFailedMessage) {
        viewModel.wallpaperFailures.collect { snackbarHostState.showSnackbar(wallpaperFailedMessage) }
    }
    val importFailedMessage = stringResource(R.string.settings_font_custom_invalid)
    // Success is already visible in the picker row (it selects and shows the file name); only the
    // failure case needs transient scaffold feedback; success is visible in selected font row.
    LaunchedEffect(viewModel, importFailedMessage) {
        viewModel.customFontImportEvents.collect { event ->
            if (event == CustomFontImportEvent.FAILED) snackbarHostState.showSnackbar(importFailedMessage)
        }
    }
    // Re-read the on-disk font whenever the display name changes or the revision bumps: a
    // same-name re-import changes no persisted state, so the name alone would miss it.
    val fontRevision by viewModel.fontRevision.collectAsStateWithLifecycle()
    val customFontFile =
        remember(state.appearance.customFontName, fontRevision) {
            viewModel.customFontFile
        }
    AppearanceSettingsContent(
        settings = state.settings,
        appearance = state.appearance,
        customFontFile = customFontFile,
        emojiState = emojiState,
        emojiProgress = emojiProgress,
        onSelectEmojiSet = viewModel::selectEmojiSet,
        onDownloadEmojiSet = viewModel::downloadEmojiSet,
        onCancelEmojiDownload = viewModel::cancelEmojiDownload,
        onRemoveEmojiSet = viewModel::removeEmojiSet,
        onBack = onBack,
        onOpenNickColors = onOpenNickColors,
        onOpenPalettes = onOpenPalettes,
        onOpenWallpaperWorkshop = onOpenWallpaperWorkshop,
        onOpenSurfaceEffects = onOpenSurfaceEffects,
        onSelectPalette = viewModel::selectPalette,
        onTrueBlack = viewModel::setTrueBlack,
        onDynamicColor = viewModel::setDynamicColor,
        onUseThemeTextColors = viewModel::setUseThemeTextColors,
        onAdjustPaletteReadability = viewModel::setAdjustPaletteReadability,
        onLayoutDensity = viewModel::setLayoutDensity,
        onTwoLineMessageBorders = viewModel::setTwoLineMessageBorders,
        onCompactNickBrackets = viewModel::setCompactNickBrackets,
        onShowChannelPrefixes = viewModel::setShowChannelPrefixes,
        onComposerStyle = viewModel::setComposerStyle,
        onComposerCaretTrailEnabled = viewModel::setComposerCaretTrailEnabled,
        onComposerCaretTrailStyle = viewModel::setComposerCaretTrailStyle,
        onInputCornerStyle = viewModel::setInputCornerStyle,
        onAvatarShape = viewModel::setAvatarShape,
        onChatCardCornerStyle = viewModel::setChatCardCornerStyle,
        onCollapseTitleBar = viewModel::setCollapseTitleBar,
        onMediaCornerStyle = viewModel::setMediaCornerStyle,
        onUiIconSet = viewModel::setUiIconSet,
        onFolderDisplayMode = viewModel::setFolderDisplayMode,
        onShowFolderChatsInAll = viewModel::setShowFolderChatsInAll,
        onSeasonalWordmarksEnabled = viewModel::setSeasonalWordmarksEnabled,
        onAvatarStyle = viewModel::setAvatarStyle,
        onNickColorsEnabled = viewModel::setNickColorsEnabled,
        onNickColorPalette = viewModel::setNickColorPalette,
        onNickMentionStyle = viewModel::setNickMentionStyle,
        onTypingIndicatorPlacement = viewModel::setTypingIndicatorPlacement,
        onWallpaper = viewModel::setWallpaper,
        onImportWallpaper = viewModel::importWallpaper,
        importedWallpaper = importedWallpaper,
        wallpaperImporting = wallpaperImporting,
        onUiFontScale = viewModel::setUiFontScale,
        onConversationFontScale = viewModel::setConversationFontScale,
        onFontChoice = viewModel::setFontChoice,
        onImportCustomFont = viewModel::importCustomFont,
        onShowTimestamps = viewModel::setShowTimestamps,
        onTimeFormat = viewModel::setTimeFormat,
        onCustomTimeFormatPattern = viewModel::setCustomTimeFormatPattern,
        onMessageSpacing = viewModel::setMessageSpacing,
        onEventPillStyle = viewModel::setEventPillStyle,
        onBubbleCornerStyle = viewModel::setBubbleCornerStyle,
        onChatShadowsEnabled = viewModel::setChatShadowsEnabled,
        onNicknameBackgroundsEnabled = viewModel::setNicknameBackgroundsEnabled,
        onSentBubbleColor = viewModel::setSentBubbleColor,
        onReceivedBubbleColor = viewModel::setReceivedBubbleColor,
        onMentionBadgeColor = viewModel::setMentionBadgeColor,
        onLauncherIcon = viewModel::setLauncherIcon,
        target = target,
        snackbarHostState = snackbarHostState,
    )
}

@Composable
fun AppearanceSettingsContent(
    settings: Settings,
    appearance: io.github.trevarj.motd.data.prefs.AppearanceConfig,
    onBack: () -> Unit,
    onOpenNickColors: () -> Unit,
    onOpenPalettes: () -> Unit,
    onSelectPalette: (PaletteSelection) -> Unit,
    onTrueBlack: (Boolean) -> Unit,
    onDynamicColor: (Boolean) -> Unit,
    onUseThemeTextColors: (Boolean) -> Unit,
    onAdjustPaletteReadability: (Boolean) -> Unit = {},
    onLayoutDensity: (LayoutDensity) -> Unit,
    onComposerStyle: (ComposerStyle) -> Unit,
    onComposerCaretTrailEnabled: (Boolean) -> Unit = {},
    onComposerCaretTrailStyle: (ComposerCaretTrailStyle) -> Unit = {},
    onCompactNickBrackets: (CompactNickBrackets) -> Unit = {},
    onShowChannelPrefixes: (Boolean) -> Unit = {},
    onInputCornerStyle: (UiCornerStyle) -> Unit = {},
    onAvatarShape: (AvatarShape) -> Unit = {},
    onChatCardCornerStyle: (UiCornerStyle) -> Unit = {},
    onCollapseTitleBar: (Boolean) -> Unit = {},
    onMediaCornerStyle: (UiCornerStyle) -> Unit = {},
    onUiIconSet: (UiIconSet) -> Unit = {},
    onFolderDisplayMode: (FolderDisplayMode) -> Unit,
    onShowFolderChatsInAll: (Boolean) -> Unit = {},
    onSeasonalWordmarksEnabled: (Boolean) -> Unit = {},
    onAvatarStyle: (AvatarStyle) -> Unit,
    onNickColorsEnabled: (Boolean) -> Unit,
    onNickColorPalette: (NickColorPalette) -> Unit,
    onNickMentionStyle: (NickMentionStyle) -> Unit,
    onTypingIndicatorPlacement: (TypingIndicatorPlacement) -> Unit = {},
    onWallpaper: (io.github.trevarj.motd.data.prefs.WallpaperSelection) -> Unit,
    onUiFontScale: (Int) -> Unit,
    onConversationFontScale: (Int) -> Unit,
    onFontChoice: (FontChoice) -> Unit,
    onShowTimestamps: (Boolean) -> Unit,
    onTimeFormat: (TimeFormat) -> Unit,
    onCustomTimeFormatPattern: (String) -> Unit,
    onMessageSpacing: (io.github.trevarj.motd.data.prefs.MessageSpacing) -> Unit,
    onEventPillStyle: (EventPillStyle) -> Unit,
    onBubbleCornerStyle: (io.github.trevarj.motd.data.prefs.BubbleCornerStyle) -> Unit,
    onChatShadowsEnabled: (Boolean) -> Unit = {},
    onNicknameBackgroundsEnabled: (Boolean) -> Unit = {},
    onOpenSurfaceEffects: (SettingsTarget?) -> Unit = {},
    onOpenWallpaperWorkshop: () -> Unit = {},
    onSentBubbleColor: (ComfortableBubbleColor) -> Unit = {},
    onReceivedBubbleColor: (ComfortableBubbleColor) -> Unit = {},
    onMentionBadgeColor: (Int?) -> Unit = {},
    onLauncherIcon: (LauncherIcon) -> Unit,
    customFontFile: File? = null,
    onImportCustomFont: (Uri) -> Unit = {},
    onImportWallpaper: (Uri) -> Unit = {},
    importedWallpaper: WallpaperSelection? = null,
    wallpaperImporting: Boolean = false,
    target: SettingsTarget? = null,
    snackbarHostState: SnackbarHostState? = null,
    emojiState: EmojiSettingsState = EmojiSettingsState(),
    emojiProgress: EmojiDownloadProgress? = null,
    onSelectEmojiSet: (String) -> Unit = {},
    onDownloadEmojiSet: (String) -> Unit = {},
    onCancelEmojiDownload: () -> Unit = {},
    onRemoveEmojiSet: (String) -> Unit = {},
    onTwoLineMessageBorders: (Boolean) -> Unit = {},
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var deviceUses24Hour by remember(context) { mutableStateOf(DateFormat.is24HourFormat(context)) }
    DisposableEffect(context, configuration, lifecycleOwner) {
        fun refreshTimeFormat() {
            deviceUses24Hour = DateFormat.is24HourFormat(context)
        }
        val resolver = context.contentResolver
        val settingsObserver =
            object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) = refreshTimeFormat()
            }
        val lifecycleObserver =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) refreshTimeFormat()
            }
        resolver.registerContentObserver(AndroidSettings.System.getUriFor(AndroidSettings.System.TIME_12_24), false, settingsObserver)
        lifecycleOwner.lifecycle.addObserver(lifecycleObserver)
        refreshTimeFormat()
        onDispose {
            resolver.unregisterContentObserver(settingsObserver)
            lifecycleOwner.lifecycle.removeObserver(lifecycleObserver)
        }
    }
    var showFontSheet by rememberSaveable { mutableStateOf(false) }
    var showEmojiSheet by rememberSaveable { mutableStateOf(false) }
    var showBubbleColorSheet by rememberSaveable { mutableStateOf(false) }
    var showMentionBadgeColor by rememberSaveable { mutableStateOf(false) }
    var choiceSheet by rememberSaveable { mutableStateOf<AppearanceChoice?>(null) }
    LaunchedEffect(appearance.composerCaretTrailEnabled) {
        if (!appearance.composerCaretTrailEnabled && choiceSheet == AppearanceChoice.CARET_TRAIL_STYLE) choiceSheet = null
    }
    // Update the sample on tap, before the persisted settings flow emits its new value.
    var previewDensity by rememberSaveable { mutableStateOf(settings.layoutDensity) }
    var previewSpacing by rememberSaveable { mutableStateOf(appearance.messageSpacing) }
    var previewCorners by rememberSaveable { mutableStateOf(appearance.bubbleCornerStyle) }
    var previewShadows by rememberSaveable { mutableStateOf(appearance.chatShadowsEnabled) }
    var previewSettings by remember { mutableStateOf(settings) }
    var previewAppearance by remember { mutableStateOf(appearance) }
    var pendingWallpaper by remember { mutableStateOf<WallpaperSelection?>(null) }
    LaunchedEffect(settings.layoutDensity) { previewDensity = settings.layoutDensity }
    LaunchedEffect(appearance.messageSpacing) { previewSpacing = appearance.messageSpacing }
    LaunchedEffect(appearance.bubbleCornerStyle) { previewCorners = appearance.bubbleCornerStyle }
    LaunchedEffect(appearance.chatShadowsEnabled) { previewShadows = appearance.chatShadowsEnabled }
    LaunchedEffect(settings) { previewSettings = settings }
    LaunchedEffect(appearance) {
        if (appearance.wallpaper == pendingWallpaper) pendingWallpaper = null
        previewAppearance = appearance.copy(wallpaper = pendingWallpaper ?: appearance.wallpaper)
    }
    var forwardedEffectsTarget by rememberSaveable { mutableStateOf<SettingsTarget?>(null) }
    LaunchedEffect(target) {
        when (target) {
            SettingsTarget.MESSAGE_BACKGROUND_OPACITY,
            SettingsTarget.MESSAGE_BACKGROUND_BLUR,
            SettingsTarget.SURFACE_EFFECTS,
            -> {
                if (forwardedEffectsTarget != target) {
                    forwardedEffectsTarget = target
                    onOpenSurfaceEffects(target)
                }
            }

            else -> {
                Unit
            }
        }
    }
    LaunchedEffect(importedWallpaper) {
        importedWallpaper?.let {
            pendingWallpaper = it
            previewAppearance = previewAppearance.copy(wallpaper = it)
        }
    }
    val linkedSection = target.appearanceSection()
    var openedSection by rememberSaveable { mutableStateOf<AppearanceSection?>(null) }
    val section = linkedSection ?: openedSection
    val directoryScroll = rememberScrollState()
    val scroll = if (section == null) directoryScroll else key(section) { rememberScrollState() }

    fun back() {
        if (linkedSection == null && openedSection != null) {
            openedSection = null
        } else {
            onBack()
        }
    }

    BackHandler(enabled = linkedSection == null && openedSection != null, onBack = ::back)

    SettingsScaffold(
        title = stringResource(section?.title ?: R.string.settings_appearance),
        onBack = ::back,
        snackbarHostState = snackbarHostState,
        scrollState = scroll,
    ) {
        when (section) {
            null -> {
                Text(
                    stringResource(R.string.settings_appearance_summary),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
                SettingsGroup {
                    AppearanceSection.entries.forEach { entry ->
                        if (entry != AppearanceSection.THEME) SettingsDivider(afterLeadingIcon = true)
                        SettingsNavigationRow(
                            title = stringResource(entry.title),
                            icon = entry.icon,
                            value =
                                when (entry) {
                                    AppearanceSection.THEME -> appearancePaletteSummary(previewAppearance)
                                    AppearanceSection.TEXT -> appearanceFontSummary(previewAppearance)
                                    AppearanceSection.CHAT_LIST -> folderDisplayModeLabel(previewSettings.folderDisplayMode)
                                    AppearanceSection.MESSAGES -> densityLabel(previewDensity)
                                    AppearanceSection.NICKNAMES -> avatarStyleLabel(previewSettings.avatarStyle)
                                    AppearanceSection.BUBBLES -> bubbleCornerLabel(previewCorners)
                                },
                            modifier = Modifier.testTag(entry.tag),
                            onClick = { openedSection = entry },
                        )
                    }
                    SettingsDivider(afterLeadingIcon = true)
                    SettingsTarget(target?.name, SettingsTarget.WALLPAPER.name) { targetModifier ->
                        Box(targetModifier.then(if (target == SettingsTarget.WALLPAPER) Modifier.padding(2.dp) else Modifier)) {
                            ChatWallpaperPicker(
                                appearance = previewAppearance,
                                onChange = {
                                    pendingWallpaper = it
                                    previewAppearance = previewAppearance.copy(wallpaper = it)
                                    onWallpaper(it)
                                },
                                onOpenWallpaperWorkshop = onOpenWallpaperWorkshop,
                                onImportImage = onImportWallpaper,
                                importedSelection = importedWallpaper,
                                importing = wallpaperImporting,
                            )
                        }
                    }
                    SettingsDivider(afterLeadingIcon = true)
                    SettingsNavigationRow(
                        title = stringResource(R.string.settings_surface_effects),
                        icon = Icons.Outlined.Tune,
                        value = stringResource(if (previewAppearance.surfaceEffects.enabled) R.string.settings_surface_effects_on else R.string.settings_surface_effects_off),
                        onClick = { onOpenSurfaceEffects(null) },
                        modifier = Modifier.testTag("settings_surface_effects"),
                    )
                }
                Text(stringResource(R.string.settings_device_preferences_scope), style = MaterialTheme.typography.bodySmall)
            }

            AppearanceSection.THEME -> {
                val selection = previewAppearance.paletteSelection
                val mode = selection.resolvedMode(isSystemInDarkTheme())
                val choice = selection.choiceFor(mode == PaletteMode.DARK)
                val trueBlackAvailable = selection.mode != PaletteMode.LIGHT
                val dynamicColorAvailable = choice.installedId == null && choice.builtin == ColorThemePreset.SYSTEM
                SettingsGroup {
                    SettingsTarget(
                        if (target == SettingsTarget.APPEARANCE) SettingsTarget.THEME.name else target?.name,
                        SettingsTarget.THEME.name,
                    ) { targetModifier ->
                        SettingsNavigationRow(
                            icon = Icons.Outlined.Palette,
                            title = stringResource(R.string.palette_title),
                            value = appearancePaletteSummary(previewAppearance),
                            onClick = onOpenPalettes,
                            modifier = targetModifier.testTag("settings_palette_hub"),
                        )
                    }
                }
                SettingsGroup {
                    SettingsTarget(target?.name, SettingsTarget.FOLLOW_SYSTEM.name) { targetModifier ->
                        Column(targetModifier.testTag("settings_color_mode")) {
                            Text(stringResource(R.string.palette_color_mode), modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                            PaletteMode.entries.forEach { mode ->
                                RadioRow(
                                    label =
                                        stringResource(
                                            when (mode) {
                                                PaletteMode.SYSTEM -> R.string.palette_mode_system
                                                PaletteMode.LIGHT -> R.string.palette_mode_light
                                                PaletteMode.DARK -> R.string.palette_mode_dark
                                            },
                                        ),
                                    selected = selection.mode == mode,
                                    enabled = true,
                                    onClick = {
                                        val selected = normalizePaletteSelection(selection.copy(mode = mode), previewAppearance.customPalettes)
                                        previewAppearance = previewAppearance.copy(lightPalette = selected.light, darkPalette = selected.dark, paletteMode = selected.mode)
                                        onSelectPalette(selected)
                                    },
                                    modifier = Modifier.testTag("settings_color_mode_${mode.name.lowercase()}"),
                                )
                            }
                        }
                    }
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    SettingsTarget(target?.name, SettingsTarget.TRUE_BLACK.name) { targetModifier ->
                        SwitchRow(
                            title = stringResource(R.string.settings_true_black),
                            subtitle =
                                stringResource(
                                    when {
                                        choice.installedId == null && choice.builtin == ColorThemePreset.SYSTEM -> R.string.settings_true_black_system_desc
                                        trueBlackAvailable -> R.string.settings_true_black_desc
                                        appearance.trueBlack -> R.string.settings_true_black_saved_desc
                                        else -> R.string.settings_true_black_unavailable_desc
                                    },
                                ),
                            checked = appearance.trueBlack,
                            onCheckedChange = {
                                previewAppearance = previewAppearance.copy(trueBlack = it)
                                onTrueBlack(it)
                            },
                            switchTag = "settings_switch_true_black",
                            enabled = trueBlackAvailable,
                            modifier = targetModifier,
                        )
                    }
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    SettingsTarget(target?.name, SettingsTarget.DYNAMIC_COLOR.name) { targetModifier ->
                        SwitchRow(
                            title = stringResource(R.string.settings_dynamic_color),
                            subtitle =
                                stringResource(
                                    if (dynamicColorAvailable) {
                                        R.string.settings_dynamic_color_desc
                                    } else {
                                        R.string.settings_dynamic_color_unavailable
                                    },
                                ),
                            checked = settings.dynamicColor && dynamicColorAvailable,
                            onCheckedChange = {
                                previewSettings = previewSettings.copy(dynamicColor = it)
                                onDynamicColor(it)
                            },
                            switchTag = "settings_switch_dynamic_color",
                            enabled = dynamicColorAvailable,
                            modifier = targetModifier,
                        )
                    }
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    SettingsTarget(target?.name, SettingsTarget.ADJUST_PALETTE_READABILITY.name) { targetModifier ->
                        SwitchRow(
                            title = stringResource(R.string.settings_adjust_palette_readability),
                            subtitle = stringResource(R.string.settings_adjust_palette_readability_desc),
                            checked = appearance.adjustPaletteReadability,
                            onCheckedChange = {
                                previewAppearance = previewAppearance.copy(adjustPaletteReadability = it)
                                onAdjustPaletteReadability(it)
                            },
                            switchTag = "settings_switch_adjust_palette_readability",
                            modifier = targetModifier,
                        )
                    }
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    SettingsTarget(target?.name, SettingsTarget.THEME_TEXT_COLORS.name) { targetModifier ->
                        SwitchRow(
                            title = stringResource(R.string.settings_theme_text_colors),
                            subtitle = stringResource(R.string.settings_theme_text_colors_desc),
                            checked = appearance.useThemeTextColors,
                            onCheckedChange = {
                                previewAppearance = previewAppearance.copy(useThemeTextColors = it)
                                onUseThemeTextColors(it)
                            },
                            switchTag = "settings_switch_theme_text_colors",
                            modifier = targetModifier,
                        )
                    }
                }
                SettingsGroup {
                    SettingsTarget(target?.name, SettingsTarget.UI_ICON_SET.name) { targetModifier ->
                        SettingsNavigationRow(
                            title = stringResource(R.string.settings_icon_set),
                            value = uiIconSetLabel(previewAppearance.uiIconSet),
                            summary = stringResource(R.string.settings_icon_set_desc),
                            modifier = targetModifier.testTag("settings_icon_set_picker"),
                            onClick = { choiceSheet = AppearanceChoice.ICONS },
                        )
                    }
                    SettingsDivider()
                    SettingsNavigationRow(
                        title = stringResource(R.string.settings_app_icon_section),
                        value = stringResource(launcherIconLabelRes(previewAppearance.launcherIcon)),
                        requestedTarget = target?.name,
                        targetName = SettingsTarget.LAUNCHER_ICON.name,
                        modifier = Modifier.testTag("settings_app_icon_picker"),
                        onClick = { choiceSheet = AppearanceChoice.LAUNCHER },
                    )
                }
            }

            AppearanceSection.TEXT -> {
                SettingsGroup {
                    SettingsTarget(target?.name, SettingsTarget.APP_FONT.name) { targetModifier ->
                        SettingsNavigationRow(
                            icon = Icons.Outlined.TextFields,
                            title = stringResource(R.string.settings_app_font),
                            value = fontChoiceLabel(appearance.fontChoice),
                            onClick = { showFontSheet = true },
                            modifier = targetModifier.testTag("settings_font_picker"),
                        )
                    }
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    SettingsTarget(target?.name, SettingsTarget.APPEARANCE_EMOJI.name) { targetModifier ->
                        SettingsNavigationRow(
                            title = stringResource(R.string.settings_emoji_set),
                            value = emojiSetSummary(appearance.emojiSetId, emojiState),
                            summary = stringResource(R.string.settings_emoji_scope),
                            onClick = { showEmojiSheet = true },
                            modifier = targetModifier.testTag("settings_emoji_picker"),
                        )
                    }
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    SettingsTarget(target?.name, SettingsTarget.UI_FONT_SIZE.name) { targetModifier ->
                        FontScaleSlider(
                            title = stringResource(R.string.settings_ui_font_size),
                            description = stringResource(R.string.settings_ui_font_size_desc),
                            value = appearance.uiFontScalePercent,
                            tag = "settings_ui_font_scale",
                            onValue = {
                                previewAppearance = previewAppearance.copy(uiFontScalePercent = it)
                                onUiFontScale(it)
                            },
                            modifier = targetModifier,
                        )
                    }
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    SettingsTarget(target?.name, SettingsTarget.CONVERSATION_FONT_SIZE.name) { targetModifier ->
                        FontScaleSlider(
                            title = stringResource(R.string.settings_conversation_font_size),
                            description = stringResource(R.string.settings_conversation_font_size_desc),
                            value = appearance.conversationFontScalePercent,
                            tag = "settings_conversation_font_scale",
                            onValue = {
                                previewAppearance = previewAppearance.copy(conversationFontScalePercent = it)
                                onConversationFontScale(it)
                            },
                            modifier = targetModifier,
                        )
                    }
                }
            }

            AppearanceSection.CHAT_LIST -> {
                SettingsGroup {
                    SettingsTarget(target?.name, SettingsTarget.FOLDER_LAYOUT.name) { targetModifier ->
                        SettingsNavigationRow(
                            title = stringResource(R.string.settings_folder_layout),
                            value = folderDisplayModeLabel(settings.folderDisplayMode),
                            modifier = targetModifier.testTag("settings_folder_layout_picker"),
                            onClick = { choiceSheet = AppearanceChoice.FOLDER_LAYOUT },
                        )
                    }
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    SettingsTarget(target?.name, SettingsTarget.SHOW_FOLDER_CHATS_IN_ALL.name) { targetModifier ->
                        SwitchRow(
                            title = stringResource(R.string.settings_show_folder_chats_in_all),
                            subtitle = stringResource(R.string.settings_show_folder_chats_in_all_desc),
                            checked = settings.showFolderChatsInAll,
                            onCheckedChange = onShowFolderChatsInAll,
                            switchTag = "settings_switch_show_folder_chats_in_all",
                            enabled = settings.folderDisplayMode == FolderDisplayMode.TABS,
                            disabledExplanation = stringResource(R.string.settings_show_folder_chats_in_all_disabled_explanation),
                            modifier = targetModifier,
                        )
                    }
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    SettingsTarget(target?.name, SettingsTarget.CHAT_CARD_SHAPE.name) { targetModifier ->
                        SettingsNavigationRow(
                            title = stringResource(R.string.settings_chat_card_shape),
                            value = uiCornerStyleLabel(previewAppearance.chatCardCornerStyle, stringResource(R.string.settings_shape_radius, 16)),
                            summary = stringResource(R.string.settings_chat_card_shape_desc),
                            modifier = targetModifier.testTag("settings_chat_card_shape_picker"),
                            onClick = { choiceSheet = AppearanceChoice.CHAT_CARD_SHAPE },
                        )
                    }
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    SettingsTarget(target?.name, SettingsTarget.MENTION_BADGE_COLOR.name) { targetModifier ->
                        SettingsNavigationRow(
                            title = stringResource(R.string.settings_mention_badge_color),
                            value = previewAppearance.mentionBadgeColor?.let(::wallpaperColorHex) ?: stringResource(R.string.settings_theme_section),
                            summary = stringResource(R.string.settings_mention_badge_color_desc),
                            modifier = targetModifier.testTag("settings_mention_badge_color_picker"),
                            onClick = { showMentionBadgeColor = true },
                        )
                    }
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    SettingsTarget(target?.name, SettingsTarget.SEASONAL_WORDMARKS.name) { targetModifier ->
                        SwitchRow(
                            title = stringResource(R.string.settings_seasonal_wordmarks),
                            subtitle = stringResource(R.string.settings_seasonal_wordmarks_desc),
                            checked = settings.seasonalWordmarksEnabled,
                            onCheckedChange = onSeasonalWordmarksEnabled,
                            switchTag = "settings_switch_seasonal_wordmarks",
                            modifier = targetModifier,
                        )
                    }
                }
            }

            AppearanceSection.MESSAGES -> {
                SettingsGroup {
                    SettingsTarget(target?.name, SettingsTarget.COLLAPSE_TITLE_BAR.name) { targetModifier ->
                        SwitchRow(
                            title = stringResource(R.string.settings_collapse_title_bar),
                            subtitle = stringResource(R.string.settings_collapse_title_bar_desc),
                            checked = appearance.collapseTitleBar,
                            onCheckedChange = onCollapseTitleBar,
                            switchTag = "settings_switch_collapse_title_bar",
                            modifier = targetModifier,
                        )
                    }
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    SettingsTarget(target?.name, SettingsTarget.MESSAGE_STYLE.name) { targetModifier ->
                        SettingsNavigationRow(
                            title = stringResource(R.string.settings_density),
                            value = densityLabel(previewDensity),
                            modifier = targetModifier.testTag("settings_density_picker"),
                            onClick = { choiceSheet = AppearanceChoice.DENSITY },
                        )
                    }
                }
                SettingsGroup(title = stringResource(R.string.settings_composer_section)) {
                    SettingsTarget(target?.name, SettingsTarget.COMPOSER_STYLE.name) { targetModifier ->
                        SettingsNavigationRow(
                            title = stringResource(R.string.settings_composer_style),
                            value = composerStyleLabel(previewAppearance.composerStyle),
                            summary = stringResource(R.string.settings_composer_style_desc),
                            modifier = targetModifier.testTag("settings_composer_style_picker"),
                            onClick = { choiceSheet = AppearanceChoice.COMPOSER_STYLE },
                        )
                    }
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    SettingsTarget(target?.name, SettingsTarget.COMPOSER_CARET_TRAIL.name) { targetModifier ->
                        SwitchRow(
                            title = stringResource(R.string.settings_composer_caret_trail),
                            subtitle = stringResource(R.string.settings_composer_caret_trail_desc),
                            checked = appearance.composerCaretTrailEnabled,
                            onCheckedChange = onComposerCaretTrailEnabled,
                            modifier = targetModifier,
                            switchTag = "settings_composer_caret_trail_switch",
                        )
                    }
                    if (appearance.composerCaretTrailEnabled) {
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                        SettingsNavigationRow(
                            title = stringResource(R.string.settings_composer_caret_trail_style),
                            value = composerCaretTrailStyleLabel(appearance.composerCaretTrailStyle),
                            modifier = Modifier.testTag("settings_composer_caret_trail_style_picker"),
                            onClick = { choiceSheet = AppearanceChoice.CARET_TRAIL_STYLE },
                        )
                    }
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    SettingsTarget(target?.name, SettingsTarget.TYPING_INDICATOR_PLACEMENT.name) { targetModifier ->
                        SettingsNavigationRow(
                            title = stringResource(R.string.settings_typing_indicator_placement),
                            value = typingIndicatorPlacementLabel(previewSettings.typingIndicatorPlacement),
                            summary = stringResource(R.string.settings_typing_indicator_placement_desc),
                            modifier = targetModifier.testTag("settings_typing_indicator_placement_picker"),
                            onClick = { choiceSheet = AppearanceChoice.TYPING_INDICATOR_PLACEMENT },
                        )
                    }
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    SettingsTarget(target?.name, SettingsTarget.INPUT_SHAPE.name) { targetModifier ->
                        SettingsNavigationRow(
                            title = stringResource(R.string.settings_input_shape),
                            value = uiCornerStyleLabel(previewAppearance.inputCornerStyle, inputShapeBaselineLabel(previewAppearance.composerStyle)),
                            summary = stringResource(R.string.settings_input_shape_desc),
                            modifier = targetModifier.testTag("settings_input_shape_picker"),
                            onClick = { choiceSheet = AppearanceChoice.INPUT_SHAPE },
                        )
                    }
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    SettingsTarget(target?.name, SettingsTarget.MEDIA_SHAPE.name) { targetModifier ->
                        SettingsNavigationRow(
                            title = stringResource(R.string.settings_media_shape),
                            value = uiCornerStyleLabel(previewAppearance.mediaCornerStyle, stringResource(R.string.settings_media_shape_baseline)),
                            summary = stringResource(R.string.settings_media_shape_desc),
                            modifier = targetModifier.testTag("settings_media_shape_picker"),
                            onClick = { choiceSheet = AppearanceChoice.MEDIA_SHAPE },
                        )
                    }
                }
                SettingsGroup {
                    SettingsTarget(target?.name, SettingsTarget.TIMESTAMPS.name) { targetModifier ->
                        SwitchRow(
                            title = stringResource(R.string.settings_show_timestamps),
                            subtitle = stringResource(R.string.settings_show_timestamps_desc),
                            checked = appearance.showTimestamps,
                            onCheckedChange = {
                                previewAppearance = previewAppearance.copy(showTimestamps = it)
                                onShowTimestamps(it)
                            },
                            switchTag = "settings_switch_show_timestamps",
                            modifier = targetModifier,
                        )
                    }
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    SettingsTarget(target?.name, SettingsTarget.TIME_FORMAT.name) { targetModifier ->
                        SettingsNavigationRow(
                            title = stringResource(R.string.settings_time_format),
                            value = timeFormatLabel(appearance.timeFormat, deviceUses24Hour),
                            modifier = targetModifier.testTag("settings_time_format_picker"),
                            onClick = { choiceSheet = AppearanceChoice.TIME },
                        )
                    }
                    if (previewAppearance.timeFormat == TimeFormat.CUSTOM) {
                        OutlinedTextField(
                            value = previewAppearance.customTimeFormatPattern,
                            onValueChange = {
                                previewAppearance = previewAppearance.copy(customTimeFormatPattern = it)
                                onCustomTimeFormatPattern(it)
                            },
                            label = { Text(stringResource(R.string.settings_time_format)) },
                            supportingText = { Text(stringResource(R.string.settings_time_format_custom_help)) },
                            placeholder = { Text(stringResource(R.string.settings_time_format_custom_hint)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).testTag("settings_time_format_custom_pattern"),
                        )
                        TimestampExample(previewAppearance, Modifier.padding(horizontal = 16.dp))
                    }
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    SettingsTarget(target?.name, SettingsTarget.MESSAGE_SPACING.name) { targetModifier ->
                        SettingsNavigationRow(
                            title = stringResource(R.string.settings_message_spacing),
                            value = messageSpacingLabel(previewSpacing),
                            modifier = targetModifier.testTag("settings_message_spacing_picker"),
                            onClick = { choiceSheet = AppearanceChoice.SPACING },
                        )
                    }
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    SettingsTarget(target?.name, SettingsTarget.EVENT_PILL_STYLE.name) { targetModifier ->
                        SettingsNavigationRow(
                            title = stringResource(R.string.settings_event_pill_style),
                            summary = if (previewDensity == LayoutDensity.TWO_LINE) stringResource(R.string.settings_event_pill_card_note) else null,
                            value = eventPillStyleLabel(previewAppearance.eventPillStyle),
                            modifier = targetModifier.testTag("settings_event_pill_style_picker"),
                            onClick = { choiceSheet = AppearanceChoice.EVENT_PILL_STYLE },
                        )
                    }
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    AppearanceChatLayoutPreview(
                        settings = previewSettings,
                        appearance = previewAppearance,
                        customFontFile = customFontFile,
                        density = previewDensity,
                        messageSpacing = previewSpacing,
                        bubbleCorners = previewCorners,
                        chatShadowsEnabled = previewShadows,
                        tagPrefix = "settings_chat_preview_inline",
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                }
            }

            AppearanceSection.NICKNAMES -> {
                val nickPaletteUsed = previewSettings.nickColorsEnabled || previewSettings.nickMentionStyle == NickMentionStyle.CHIP
                SettingsGroup {
                    SettingsTarget(target?.name, SettingsTarget.CHANNEL_PREFIXES.name) { targetModifier ->
                        SwitchRow(
                            title = stringResource(R.string.settings_channel_prefixes),
                            subtitle = stringResource(R.string.settings_channel_prefixes_desc),
                            checked = settings.showChannelPrefixes,
                            onCheckedChange = onShowChannelPrefixes,
                            switchTag = "settings_switch_channel_prefixes",
                            modifier = targetModifier,
                        )
                    }
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    SettingsTarget(target?.name, SettingsTarget.NICK_COLORS.name) { targetModifier ->
                        SwitchRow(
                            title = stringResource(R.string.settings_nick_colors),
                            subtitle = stringResource(R.string.settings_nick_colors_desc),
                            checked = settings.nickColorsEnabled,
                            onCheckedChange = {
                                previewSettings = previewSettings.copy(nickColorsEnabled = it)
                                onNickColorsEnabled(it)
                            },
                            switchTag = "settings_switch_nick_colors",
                            modifier = targetModifier,
                        )
                    }
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    SettingsTarget(target?.name, SettingsTarget.NICK_MENTION_STYLE.name) { targetModifier ->
                        SettingsNavigationRow(
                            title = stringResource(R.string.settings_nick_mention_style),
                            value = nickMentionStyleLabel(previewSettings.nickMentionStyle),
                            summary = stringResource(R.string.settings_nick_mention_style_desc),
                            modifier = targetModifier.testTag("settings_nick_mention_style_picker"),
                            onClick = { choiceSheet = AppearanceChoice.NICK_MENTION_STYLE },
                        )
                    }
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    SettingsTarget(target?.name, SettingsTarget.NICK_PALETTE.name) { targetModifier ->
                        SettingsNavigationRow(
                            title = stringResource(R.string.settings_nick_palette),
                            value = nickPaletteLabel(settings.nickColorPalette),
                            summary =
                                if (nickPaletteUsed) {
                                    stringResource(R.string.settings_nick_palette_desc)
                                } else {
                                    stringResource(R.string.settings_nick_palette_disabled)
                                },
                            enabled = nickPaletteUsed,
                            modifier = targetModifier.testTag("settings_palette_picker"),
                            onClick = { choiceSheet = AppearanceChoice.PALETTE },
                        )
                    }
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    SettingsTarget(target?.name, SettingsTarget.NICK_OVERRIDES.name) { targetModifier ->
                        SettingsNavigationRow(
                            icon = Icons.Outlined.ColorLens,
                            title = stringResource(R.string.settings_nick_color_overrides),
                            summary = stringResource(R.string.settings_nick_color_overrides_desc),
                            value =
                                pluralStringResource(
                                    R.plurals.settings_nick_count,
                                    settings.nickColorOverrides.size,
                                    settings.nickColorOverrides.size,
                                ),
                            modifier = targetModifier.testTag("settings_nick_color_overrides"),
                            onClick = onOpenNickColors,
                        )
                    }
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    SettingsTarget(target?.name, SettingsTarget.NICKNAME_BACKGROUNDS.name) { targetModifier ->
                        SwitchRow(
                            title = stringResource(R.string.settings_nickname_backgrounds),
                            subtitle = stringResource(R.string.settings_nickname_backgrounds_desc),
                            checked = previewAppearance.nicknameBackgroundsEnabled,
                            onCheckedChange = {
                                previewAppearance = previewAppearance.copy(nicknameBackgroundsEnabled = it)
                                onNicknameBackgroundsEnabled(it)
                            },
                            switchTag = "settings_switch_nickname_backgrounds",
                            modifier = targetModifier,
                        )
                    }
                }
                SettingsGroup {
                    SettingsTarget(target?.name, SettingsTarget.AVATAR_STYLE.name) { targetModifier ->
                        SettingsNavigationRow(
                            title = stringResource(R.string.settings_avatar_style),
                            value = avatarStyleLabel(settings.avatarStyle),
                            modifier = targetModifier.testTag("settings_avatar_style_picker"),
                            onClick = { choiceSheet = AppearanceChoice.AVATAR },
                        )
                    }
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    SettingsTarget(target?.name, SettingsTarget.AVATAR_SHAPE.name) { targetModifier ->
                        SettingsNavigationRow(
                            title = stringResource(R.string.settings_avatar_shape),
                            value = avatarShapeLabel(previewAppearance.avatarShape),
                            summary = stringResource(R.string.settings_avatar_shape_desc),
                            modifier = targetModifier.testTag("settings_avatar_shape_picker"),
                            onClick = { choiceSheet = AppearanceChoice.AVATAR_SHAPE },
                        )
                    }
                }
            }

            AppearanceSection.BUBBLES -> {
                SettingsGroup {
                    SettingsTarget(target?.name, SettingsTarget.BUBBLE_CORNERS.name) { targetModifier ->
                        SettingsNavigationRow(
                            title = stringResource(R.string.settings_bubble_corners),
                            value = bubbleCornerLabel(previewCorners),
                            summary = stringResource(R.string.settings_bubble_corners_desc),
                            modifier = targetModifier.testTag("settings_bubble_corner_picker"),
                            onClick = { choiceSheet = AppearanceChoice.BUBBLES },
                        )
                    }
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    SettingsTarget(target?.name, SettingsTarget.BUBBLE_COLORS.name) { targetModifier ->
                        SettingsNavigationRow(
                            title = stringResource(R.string.settings_bubble_colors),
                            summary = stringResource(R.string.settings_bubble_colors_desc),
                            modifier = targetModifier.testTag("settings_bubble_color_picker"),
                            onClick = { showBubbleColorSheet = true },
                        )
                    }
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    SwitchRow(
                        title = stringResource(R.string.settings_chat_shadows),
                        subtitle = stringResource(R.string.settings_chat_shadows_desc),
                        checked = previewShadows,
                        onCheckedChange = {
                            previewShadows = it
                            previewAppearance = previewAppearance.copy(chatShadowsEnabled = it)
                            onChatShadowsEnabled(it)
                        },
                        switchTag = "settings_switch_chat_shadows",
                    )
                    AppearanceChatLayoutPreview(
                        previewSettings,
                        previewAppearance,
                        customFontFile,
                        LayoutDensity.COMFORTABLE,
                        previewSpacing,
                        previewCorners,
                        previewShadows,
                        "settings_shadow_preview",
                        Modifier.padding(16.dp),
                    )
                }
            }
        }
    }
    choiceSheet?.takeIf { it != AppearanceChoice.CARET_TRAIL_STYLE || appearance.composerCaretTrailEnabled }?.let { choice ->
        AppearanceChoiceSheet(
            choice = choice,
            settings = previewSettings,
            appearance = previewAppearance,
            deviceUses24Hour = deviceUses24Hour,
            customFontFile = customFontFile,
            previewDensity = previewDensity,
            previewSpacing = previewSpacing,
            previewCorners = previewCorners,
            previewShadows = previewShadows,
            onPalette = {
                previewSettings = previewSettings.copy(nickColorPalette = it)
                onNickColorPalette(it)
            },
            onNickMentionStyle = {
                previewSettings = previewSettings.copy(nickMentionStyle = it)
                onNickMentionStyle(it)
            },
            onTypingIndicatorPlacement = {
                previewSettings = previewSettings.copy(typingIndicatorPlacement = it)
                onTypingIndicatorPlacement(it)
            },
            onDensity = {
                previewDensity = it
                onLayoutDensity(it)
            },
            onTwoLineMessageBorders = {
                previewAppearance = previewAppearance.copy(twoLineMessageBorders = it)
                onTwoLineMessageBorders(it)
            },
            onCompactNickBrackets = {
                previewSettings = previewSettings.copy(compactNickBrackets = it)
                onCompactNickBrackets(it)
            },
            onComposerStyle = {
                previewAppearance = previewAppearance.copy(composerStyle = it)
                onComposerStyle(it)
            },
            onComposerCaretTrailStyle = onComposerCaretTrailStyle,
            onInputCornerStyle = {
                previewAppearance = previewAppearance.copy(inputCornerStyle = it)
                onInputCornerStyle(it)
            },
            onAvatarShape = {
                previewAppearance = previewAppearance.copy(avatarShape = it)
                onAvatarShape(it)
            },
            onChatCardCornerStyle = {
                previewAppearance = previewAppearance.copy(chatCardCornerStyle = it)
                onChatCardCornerStyle(it)
            },
            onMediaCornerStyle = {
                previewAppearance = previewAppearance.copy(mediaCornerStyle = it)
                onMediaCornerStyle(it)
            },
            onUiIconSet = {
                previewAppearance = previewAppearance.copy(uiIconSet = it)
                onUiIconSet(it)
            },
            onFolderDisplayMode = {
                previewSettings = previewSettings.copy(folderDisplayMode = it)
                onFolderDisplayMode(it)
            },
            onShowFolderChatsInAll = {
                previewSettings = previewSettings.copy(showFolderChatsInAll = it)
                onShowFolderChatsInAll(it)
            },
            onAvatar = {
                previewSettings = previewSettings.copy(avatarStyle = it)
                onAvatarStyle(it)
            },
            onTime = {
                previewAppearance = previewAppearance.copy(timeFormat = it)
                onTimeFormat(it)
            },
            onSpacing = {
                previewSpacing = it
                previewAppearance = previewAppearance.copy(messageSpacing = it)
                onMessageSpacing(it)
            },
            onEventPillStyle = {
                previewAppearance = previewAppearance.copy(eventPillStyle = it)
                onEventPillStyle(it)
            },
            onBubbles = {
                previewCorners = it
                previewAppearance = previewAppearance.copy(bubbleCornerStyle = it)
                onBubbleCornerStyle(it)
            },
            onLauncher = {
                previewAppearance = previewAppearance.copy(launcherIcon = it)
                onLauncherIcon(it)
            },
            onDismiss = { choiceSheet = null },
        )
    }
    if (showEmojiSheet) {
        EmojiSetPickerSheet(
            selectedId = appearance.emojiSetId,
            state = emojiState,
            progress = emojiProgress,
            onSelect = onSelectEmojiSet,
            onDownload = onDownloadEmojiSet,
            onCancel = onCancelEmojiDownload,
            onRemove = onRemoveEmojiSet,
            onDismiss = { showEmojiSheet = false },
        )
    }
    if (showFontSheet) {
        FontPickerSheet(
            current = previewAppearance.fontChoice,
            customFontName = appearance.customFontName,
            customFontFile = customFontFile,
            onSelect = {
                previewAppearance = previewAppearance.copy(fontChoice = it)
                onFontChoice(it)
            },
            onImportCustomFont = onImportCustomFont,
            onDismiss = { showFontSheet = false },
        )
    }
    if (showMentionBadgeColor) {
        WallpaperColorDialog(
            label = stringResource(R.string.settings_mention_badge_color),
            defaultLabel = stringResource(R.string.settings_theme_section),
            defaultColor = MaterialTheme.colorScheme.secondary.toArgb(),
            value = previewAppearance.mentionBadgeColor,
            onApply = {
                previewAppearance = previewAppearance.copy(mentionBadgeColor = it)
                onMentionBadgeColor(it)
                showMentionBadgeColor = false
            },
            onDismiss = { showMentionBadgeColor = false },
            previewLabel = stringResource(R.string.settings_mention_badge_preview),
            previewHeight = 48.dp,
            tagPrefix = "settings_mention_badge_color",
        ) { draft, modifier ->
            CompositionLocalProvider(LocalMentionBadgeColor provides draft) {
                Row(
                    modifier = modifier.background(MaterialTheme.colorScheme.surface, MaterialTheme.shapes.medium),
                    horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MentionBadge(2)
                    UnreadBadge(8)
                }
            }
        }
    }
    if (showBubbleColorSheet) {
        ComfortableBubbleColorPickerSheet(
            settings = previewSettings,
            appearance = previewAppearance,
            customFontFile = customFontFile,
            onSentColor = {
                previewAppearance = previewAppearance.copy(sentBubbleColor = it)
                onSentBubbleColor(it)
            },
            onReceivedColor = {
                previewAppearance = previewAppearance.copy(receivedBubbleColor = it)
                onReceivedBubbleColor(it)
            },
            onDismiss = { showBubbleColorSheet = false },
        )
    }
}

@Composable
internal fun emojiSetSummary(
    selectedId: String,
    state: EmojiSettingsState,
): String =
    when {
        selectedId == EmojiSets.SYSTEM_ID -> stringResource(R.string.settings_emoji_system)
        state.loading -> stringResource(R.string.settings_emoji_loading)
        selectedId in state.installed && EmojiSets.find(selectedId) != null -> EmojiSets.find(selectedId)!!.displayName
        else -> stringResource(R.string.settings_emoji_fallback_summary)
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EmojiSetPickerSheet(
    selectedId: String,
    state: EmojiSettingsState,
    progress: EmojiDownloadProgress?,
    onSelect: (String) -> Unit,
    onDownload: (String) -> Unit,
    onCancel: () -> Unit,
    onRemove: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true),
        modifier = Modifier.testTag("settings_emoji_sheet"),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        SheetSystemBars()
        EmojiSetPickerContent(selectedId, state, progress, onSelect, onDownload, onCancel, onRemove)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EmojiSetPickerContent(
    selectedId: String,
    state: EmojiSettingsState,
    progress: EmojiDownloadProgress? = null,
    onSelect: (String) -> Unit = {},
    onDownload: (String) -> Unit = {},
    onCancel: () -> Unit = {},
    onRemove: (String) -> Unit = {},
) {
    val context = LocalContext.current
    var previewId by remember(selectedId) { mutableStateOf(selectedId) }
    val effectiveId =
        if (previewId in state.installed && EmojiSets.find(previewId) != null) previewId else EmojiSets.SYSTEM_ID
    val unavailable =
        selectedId != EmojiSets.SYSTEM_ID && !state.loading &&
            (selectedId !in state.installed || EmojiSets.find(selectedId) == null)
    LazyColumn(
        Modifier
            .fillMaxWidth()
            .selectableGroup()
            .padding(bottom = 24.dp)
            .testTag("settings_emoji_options"),
    ) {
        item {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.settings_emoji_set), style = MaterialTheme.typography.titleLarge)
                Text(stringResource(R.string.settings_emoji_scope), style = MaterialTheme.typography.bodySmall)
                Text(stringResource(R.string.settings_emoji_privacy), style = MaterialTheme.typography.bodySmall)
                if (state.loading) Text(stringResource(R.string.settings_emoji_loading), Modifier.testTag("settings_emoji_loading"))
                if (unavailable) {
                    Text(
                        stringResource(R.string.settings_emoji_fallback),
                        Modifier.testTag("settings_emoji_fallback"),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (state.error) {
                    Text(
                        stringResource(R.string.settings_emoji_error),
                        Modifier.testTag("settings_emoji_error"),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (effectiveId == EmojiSets.SYSTEM_ID) EmojiSetComparisonSample(EmojiSets.SYSTEM_ID, null)
            }
        }
        item {
            RadioRow(
                label = stringResource(R.string.settings_emoji_system),
                selected = effectiveId == EmojiSets.SYSTEM_ID && (!state.loading || previewId == EmojiSets.SYSTEM_ID),
                enabled = true,
                onClick = {
                    previewId = EmojiSets.SYSTEM_ID
                    onSelect(EmojiSets.SYSTEM_ID)
                },
                modifier = Modifier.testTag("settings_emoji_system"),
                subtitle = stringResource(R.string.settings_emoji_system_desc),
            )
        }
        items(EmojiSets.all.size) { index ->
            val spec = EmojiSets.all[index]
            val installed = spec.id in state.installed
            val downloading = state.downloadingId == spec.id
            Column {
                RadioRow(
                    label = spec.displayName,
                    subtitle =
                        stringResource(
                            R.string.settings_emoji_catalog_detail,
                            spec.version,
                            android.text.format.Formatter
                                .formatShortFileSize(context, spec.sizeBytes),
                        ),
                    selected = effectiveId == spec.id,
                    enabled = installed && !state.loading,
                    onClick = {
                        previewId = spec.id
                        onSelect(spec.id)
                    },
                    modifier = Modifier.testTag("settings_emoji_${spec.id}"),
                )
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (effectiveId == spec.id) EmojiSetComparisonSample(spec.id, state.installed[spec.id])
                    if (downloading) {
                        val current = progress?.takeIf { it.id == spec.id }
                        if (current != null && current.totalBytes > 0) {
                            LinearProgressIndicator(
                                progress = { (current.bytes.toFloat() / current.totalBytes).coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth().testTag("settings_emoji_progress"),
                            )
                            Text(
                                stringResource(
                                    R.string.settings_emoji_progress,
                                    android.text.format.Formatter
                                        .formatShortFileSize(context, current.bytes),
                                    android.text.format.Formatter
                                        .formatShortFileSize(context, current.totalBytes),
                                ),
                            )
                        } else {
                            LinearProgressIndicator(Modifier.fillMaxWidth().testTag("settings_emoji_progress"))
                        }
                        TextButton(onClick = onCancel, colors = readableTextButtonColors(), modifier = Modifier.testTag("settings_emoji_cancel")) {
                            Text(stringResource(R.string.settings_emoji_cancel))
                        }
                    } else {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (installed) {
                                TextButton(
                                    colors = readableTextButtonColors(),
                                    onClick = { onRemove(spec.id) },
                                    enabled = !state.loading,
                                    modifier = Modifier.testTag("settings_emoji_remove_${spec.id}"),
                                ) { Text(stringResource(R.string.settings_emoji_remove)) }
                            }
                            TextButton(
                                colors = readableTextButtonColors(),
                                onClick = { onDownload(spec.id) },
                                enabled = !state.loading && state.downloadingId == null,
                                modifier = Modifier.testTag("settings_emoji_${if (installed || selectedId == spec.id) "reinstall" else "download"}_${spec.id}"),
                            ) {
                                Text(stringResource(if (installed || selectedId == spec.id) R.string.settings_emoji_reinstall else R.string.settings_emoji_download))
                            }
                        }
                    }
                }
                HorizontalDivider(Modifier.padding(horizontal = 16.dp))
            }
        }
    }
}

private enum class AppearanceSection(
    val title: Int,
    val tag: String,
    val icon: ImageVector,
) {
    THEME(R.string.settings_theme_section, "appearance_settings_theme", Icons.Outlined.Palette),
    TEXT(R.string.settings_appearance_text_section, "appearance_settings_text", Icons.Outlined.TextFields),
    CHAT_LIST(R.string.settings_appearance_chat_list_section, "appearance_settings_chat_list", Icons.Outlined.ViewAgenda),
    MESSAGES(R.string.settings_appearance_messages_section, "appearance_settings_messages", Icons.Outlined.Forum),
    NICKNAMES(R.string.settings_appearance_nicknames_section, "appearance_settings_nicknames", Icons.Outlined.PersonOutline),
    BUBBLES(R.string.settings_appearance_bubbles_section, "appearance_settings_bubbles", Icons.Outlined.ChatBubbleOutline),
}

private fun SettingsTarget?.appearanceSection(): AppearanceSection? =
    when (this) {
        SettingsTarget.APPEARANCE,
        SettingsTarget.THEME,
        SettingsTarget.FOLLOW_SYSTEM,
        SettingsTarget.TRUE_BLACK,
        SettingsTarget.DYNAMIC_COLOR,
        SettingsTarget.ADJUST_PALETTE_READABILITY,
        SettingsTarget.THEME_TEXT_COLORS,
        SettingsTarget.UI_ICON_SET,
        SettingsTarget.LAUNCHER_ICON,
        -> AppearanceSection.THEME

        SettingsTarget.APP_FONT,
        SettingsTarget.APPEARANCE_EMOJI,
        SettingsTarget.UI_FONT_SIZE,
        SettingsTarget.CONVERSATION_FONT_SIZE,
        -> AppearanceSection.TEXT

        SettingsTarget.FOLDER_LAYOUT,
        SettingsTarget.SHOW_FOLDER_CHATS_IN_ALL,
        SettingsTarget.CHAT_CARD_SHAPE,
        SettingsTarget.MENTION_BADGE_COLOR,
        SettingsTarget.SEASONAL_WORDMARKS,
        -> AppearanceSection.CHAT_LIST

        SettingsTarget.COLLAPSE_TITLE_BAR,
        SettingsTarget.MESSAGE_STYLE,
        SettingsTarget.COMPOSER_STYLE,
        SettingsTarget.COMPOSER_CARET_TRAIL,
        SettingsTarget.TYPING_INDICATOR_PLACEMENT,
        SettingsTarget.INPUT_SHAPE,
        SettingsTarget.MEDIA_SHAPE,
        SettingsTarget.TIMESTAMPS,
        SettingsTarget.TIME_FORMAT,
        SettingsTarget.MESSAGE_SPACING,
        SettingsTarget.EVENT_PILL_STYLE,
        -> AppearanceSection.MESSAGES

        SettingsTarget.CHANNEL_PREFIXES,
        SettingsTarget.NICK_COLORS,
        SettingsTarget.NICK_MENTION_STYLE,
        SettingsTarget.NICK_PALETTE,
        SettingsTarget.NICK_OVERRIDES,
        SettingsTarget.NICKNAME_BACKGROUNDS,
        SettingsTarget.AVATAR_STYLE,
        SettingsTarget.AVATAR_SHAPE,
        -> AppearanceSection.NICKNAMES

        SettingsTarget.BUBBLE_CORNERS,
        SettingsTarget.BUBBLE_COLORS,
        -> AppearanceSection.BUBBLES

        else -> null
    }

@Composable
private fun appearanceFontSummary(appearance: AppearanceConfig): String =
    if (appearance.fontChoice == FontChoice.CUSTOM && appearance.customFontName.isNotBlank()) {
        appearance.customFontName
    } else {
        fontChoiceLabel(appearance.fontChoice)
    }

private enum class AppearanceChoice { PALETTE, NICK_MENTION_STYLE, TYPING_INDICATOR_PLACEMENT, ICONS, FOLDER_LAYOUT, CHAT_CARD_SHAPE, DENSITY, COMPOSER_STYLE, CARET_TRAIL_STYLE, INPUT_SHAPE, MEDIA_SHAPE, AVATAR, AVATAR_SHAPE, TIME, SPACING, EVENT_PILL_STYLE, BUBBLES, LAUNCHER }

@Composable
internal fun appearancePaletteSummary(appearance: AppearanceConfig): String {
    val selection = appearance.paletteSelection
    return stringResource(
        R.string.palette_pair_summary,
        appearance.customPalette(selection.light)?.name ?: paletteBuiltinName(selection.light.builtin),
        appearance.customPalette(selection.dark)?.name ?: paletteBuiltinName(selection.dark.builtin),
    )
}

@Composable
internal fun AppearanceChatLayoutPreview(
    settings: Settings,
    appearance: io.github.trevarj.motd.data.prefs.AppearanceConfig,
    customFontFile: File?,
    density: LayoutDensity,
    messageSpacing: MessageSpacing,
    bubbleCorners: BubbleCornerStyle,
    chatShadowsEnabled: Boolean,
    tagPrefix: String,
    modifier: Modifier = Modifier,
    showPresenceEvents: Boolean = false,
) {
    AppearanceChatPreviewTheme(settings, appearance, customFontFile, density, messageSpacing, bubbleCorners, chatShadowsEnabled) {
        ChatLayoutPreview(
            density = density,
            messageSpacing = messageSpacing,
            bubbleCorners = bubbleCorners,
            wallpaper = resolveWallpaper(appearance),
            conversationFontScalePercent = appearance.conversationFontScalePercent,
            chatShadowsEnabled = chatShadowsEnabled,
            tagPrefix = tagPrefix,
            modifier = modifier,
            showPresenceEvents = showPresenceEvents,
        )
    }
}

@Composable
internal fun AppearanceChatPreviewTheme(
    settings: Settings,
    appearance: AppearanceConfig,
    customFontFile: File?,
    density: LayoutDensity = settings.layoutDensity,
    messageSpacing: MessageSpacing = appearance.messageSpacing,
    bubbleCorners: BubbleCornerStyle = appearance.bubbleCornerStyle,
    chatShadowsEnabled: Boolean = appearance.chatShadowsEnabled,
    previewPaletteMode: PaletteMode? = null,
    content: @Composable () -> Unit,
) {
    val configuredPalette = appearance.paletteSelection
    val selection = previewPaletteMode?.let { configuredPalette.copy(mode = it) } ?: configuredPalette
    val mode = selection.resolvedMode(isSystemInDarkTheme())
    val choice = selection.choiceFor(mode == PaletteMode.DARK)
    MotdTheme(
        themePreset = choice.builtin,
        paletteMode = mode,
        customPalette = appearance.customPalette(choice),
        trueBlack = appearance.trueBlack,
        dynamicColor = settings.dynamicColor,
        useThemeTextColors = appearance.useThemeTextColors,
        adjustPaletteReadability = appearance.adjustPaletteReadability,
        layoutDensity = density,
        compactNickBrackets = settings.compactNickBrackets,
        nickColorsEnabled = settings.nickColorsEnabled,
        nickMentionStyle = settings.nickMentionStyle,
        nickColorPalette = settings.nickColorPalette,
        nickColorOverrides = settings.nickColorOverrides,
        avatarStyle = settings.avatarStyle,
        uiFontScalePercent = appearance.uiFontScalePercent,
        fontChoice = appearance.fontChoice,
        customFontFile = customFontFile,
        timestampConfig =
            TimestampConfig(
                show = appearance.showTimestamps,
                format = appearance.timeFormat,
                customPattern = appearance.customTimeFormatPattern,
            ),
        messageSpacing = messageSpacing,
        bubbleCornerStyle = bubbleCorners,
        twoLineMessageBorders = appearance.twoLineMessageBorders,
        eventPillStyle = appearance.eventPillStyle,
        inputCornerStyle = appearance.inputCornerStyle,
        avatarShape = appearance.avatarShape,
        chatCardCornerStyle = appearance.chatCardCornerStyle,
        mediaCornerStyle = appearance.mediaCornerStyle,
        uiIconSet = appearance.uiIconSet,
        chatShadowsEnabled = chatShadowsEnabled,
        nicknameBackgroundsEnabled = appearance.nicknameBackgroundsEnabled,
        messageBackgroundOpacityPercent = appearance.messageBackgroundOpacityPercent,
        messageBackgroundBlur = appearance.messageBackgroundBlur,
        surfaceEffects = appearance.surfaceEffects,
        sentBubbleColor = appearance.sentBubbleColor,
        receivedBubbleColor = appearance.receivedBubbleColor,
        syncSystemBars = false,
        content = content,
    )
}

@Composable
private fun ComposerStylePreview(
    settings: Settings,
    appearance: AppearanceConfig,
    customFontFile: File?,
    tag: String,
) {
    val sample = stringResource(R.string.settings_chat_preview_message)
    var draft by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue(sample)) }
    val styleLabel = composerStyleLabel(appearance.composerStyle)
    val selection = appearance.paletteSelection
    val mode = selection.resolvedMode(isSystemInDarkTheme())
    val choice = selection.choiceFor(mode == PaletteMode.DARK)
    MotdTheme(
        themePreset = choice.builtin,
        paletteMode = mode,
        customPalette = appearance.customPalette(choice),
        trueBlack = appearance.trueBlack,
        dynamicColor = settings.dynamicColor,
        useThemeTextColors = appearance.useThemeTextColors,
        adjustPaletteReadability = appearance.adjustPaletteReadability,
        layoutDensity = settings.layoutDensity,
        nickColorsEnabled = settings.nickColorsEnabled,
        nickMentionStyle = settings.nickMentionStyle,
        nickColorPalette = settings.nickColorPalette,
        nickColorOverrides = settings.nickColorOverrides,
        avatarStyle = settings.avatarStyle,
        uiFontScalePercent = appearance.uiFontScalePercent,
        fontChoice = appearance.fontChoice,
        customFontFile = customFontFile,
        timestampConfig =
            TimestampConfig(
                show = appearance.showTimestamps,
                format = appearance.timeFormat,
                customPattern = appearance.customTimeFormatPattern,
            ),
        messageSpacing = appearance.messageSpacing,
        bubbleCornerStyle = appearance.bubbleCornerStyle,
        twoLineMessageBorders = appearance.twoLineMessageBorders,
        inputCornerStyle = appearance.inputCornerStyle,
        avatarShape = appearance.avatarShape,
        chatCardCornerStyle = appearance.chatCardCornerStyle,
        mediaCornerStyle = appearance.mediaCornerStyle,
        uiIconSet = appearance.uiIconSet,
        chatShadowsEnabled = appearance.chatShadowsEnabled,
        nicknameBackgroundsEnabled = appearance.nicknameBackgroundsEnabled,
        messageBackgroundOpacityPercent = appearance.messageBackgroundOpacityPercent,
        messageBackgroundBlur = appearance.messageBackgroundBlur,
        surfaceEffects = appearance.surfaceEffects,
        sentBubbleColor = appearance.sentBubbleColor,
        receivedBubbleColor = appearance.receivedBubbleColor,
        syncSystemBars = false,
    ) {
        val backdrop =
            io.github.trevarj.motd.ui.components
                .rememberSurfaceBackdropSource()
        Box {
            io.github.trevarj.motd.ui.chat.ChatWallpaperBackground(
                resolveWallpaper(appearance),
                Modifier.matchParentSize().captureSurfaceBackdrop(backdrop).background(MaterialTheme.colorScheme.surface),
                animate = false,
            )
            CompositionLocalProvider(io.github.trevarj.motd.ui.components.LocalSurfaceBackdrop provides backdrop) {
                ConversationTypography(appearance.conversationFontScalePercent) {
                    Composer(
                        value = draft,
                        onValueChange = { draft = it },
                        onSend = {},
                        enabled = true,
                        sendEnabled = false,
                        showEmojiTool = settings.showComposerEmoji,
                        showFormattingTools = settings.showComposerFormattingTools,
                        ircFormattingEnabled = true,
                        composerStyle = appearance.composerStyle,
                        currentNick = "alex",
                        modifier = Modifier.fillMaxWidth().testTag(tag).semantics { stateDescription = styleLabel },
                    )
                }
            }
        }
    }
}

@Composable
private fun AppearanceChoiceSheet(
    choice: AppearanceChoice,
    settings: Settings,
    appearance: io.github.trevarj.motd.data.prefs.AppearanceConfig,
    deviceUses24Hour: Boolean,
    customFontFile: File?,
    previewDensity: LayoutDensity,
    previewSpacing: MessageSpacing,
    previewCorners: BubbleCornerStyle,
    previewShadows: Boolean,
    onPalette: (NickColorPalette) -> Unit,
    onNickMentionStyle: (NickMentionStyle) -> Unit,
    onTypingIndicatorPlacement: (TypingIndicatorPlacement) -> Unit,
    onDensity: (LayoutDensity) -> Unit,
    onTwoLineMessageBorders: (Boolean) -> Unit,
    onCompactNickBrackets: (CompactNickBrackets) -> Unit,
    onComposerStyle: (ComposerStyle) -> Unit,
    onComposerCaretTrailStyle: (ComposerCaretTrailStyle) -> Unit,
    onInputCornerStyle: (UiCornerStyle) -> Unit,
    onAvatarShape: (AvatarShape) -> Unit,
    onChatCardCornerStyle: (UiCornerStyle) -> Unit,
    onMediaCornerStyle: (UiCornerStyle) -> Unit,
    onUiIconSet: (UiIconSet) -> Unit,
    onFolderDisplayMode: (FolderDisplayMode) -> Unit,
    onShowFolderChatsInAll: (Boolean) -> Unit,
    onAvatar: (AvatarStyle) -> Unit,
    onTime: (TimeFormat) -> Unit,
    onSpacing: (MessageSpacing) -> Unit,
    onEventPillStyle: (EventPillStyle) -> Unit,
    onBubbles: (BubbleCornerStyle) -> Unit,
    onLauncher: (LauncherIcon) -> Unit,
    onDismiss: () -> Unit,
) {
    when (choice) {
        AppearanceChoice.CARET_TRAIL_STYLE -> {
            SingleChoiceSheet(
                title = stringResource(R.string.settings_composer_caret_trail_style),
                selected = appearance.composerCaretTrailStyle,
                options =
                    ComposerCaretTrailStyle.entries.map {
                        ChoiceOption(it, composerCaretTrailStyleLabel(it), tag = "settings_composer_caret_trail_style_${it.name.lowercase()}")
                    },
                onSelect = onComposerCaretTrailStyle,
                onDismiss = onDismiss,
                tag = "settings_composer_caret_trail_style_sheet",
            )
        }

        AppearanceChoice.TYPING_INDICATOR_PLACEMENT -> {
            SingleChoiceSheet(
                title = stringResource(R.string.settings_typing_indicator_placement),
                selected = settings.typingIndicatorPlacement,
                options =
                    TypingIndicatorPlacement.entries.map {
                        ChoiceOption(it, typingIndicatorPlacementLabel(it), tag = "settings_typing_indicator_placement_${it.name.lowercase()}")
                    },
                onSelect = onTypingIndicatorPlacement,
                onDismiss = onDismiss,
                tag = "settings_typing_indicator_placement_sheet",
            )
        }

        AppearanceChoice.NICK_MENTION_STYLE -> {
            SingleChoiceSheet(
                title = stringResource(R.string.settings_nick_mention_style),
                selected = settings.nickMentionStyle,
                options =
                    NickMentionStyle.entries.map {
                        ChoiceOption(it, nickMentionStyleLabel(it), tag = "settings_nick_mention_style_${it.name.lowercase()}")
                    },
                onSelect = onNickMentionStyle,
                onDismiss = onDismiss,
                tag = "settings_nick_mention_style_sheet",
                dismissOnSelect = false,
                preview = {
                    AppearanceChatLayoutPreview(
                        settings,
                        appearance,
                        customFontFile,
                        settings.layoutDensity,
                        appearance.messageSpacing,
                        appearance.bubbleCornerStyle,
                        appearance.chatShadowsEnabled,
                        tagPrefix = "settings_nick_mention_preview",
                    )
                },
            )
        }

        AppearanceChoice.ICONS -> {
            SingleChoiceSheet(
                title = stringResource(R.string.settings_icon_set),
                selected = appearance.uiIconSet,
                options =
                    UiIconSet.entries.map {
                        ChoiceOption(it, uiIconSetLabel(it), null, "settings_icon_set_${it.name.lowercase()}")
                    },
                onSelect = onUiIconSet,
                onDismiss = onDismiss,
                tag = "settings_icon_set_sheet",
                dismissOnSelect = false,
                preview = {
                    AppearanceSampleTheme(settings, appearance, customFontFile) {
                        IconSetPreview()
                    }
                },
            )
        }

        AppearanceChoice.INPUT_SHAPE, AppearanceChoice.CHAT_CARD_SHAPE, AppearanceChoice.MEDIA_SHAPE -> {
            val title =
                when (choice) {
                    AppearanceChoice.INPUT_SHAPE -> R.string.settings_input_shape
                    AppearanceChoice.CHAT_CARD_SHAPE -> R.string.settings_chat_card_shape
                    else -> R.string.settings_media_shape
                }
            val prefix =
                when (choice) {
                    AppearanceChoice.INPUT_SHAPE -> "settings_input_shape"
                    AppearanceChoice.CHAT_CARD_SHAPE -> "settings_chat_card_shape"
                    else -> "settings_media_shape"
                }
            val selected =
                when (choice) {
                    AppearanceChoice.INPUT_SHAPE -> appearance.inputCornerStyle
                    AppearanceChoice.CHAT_CARD_SHAPE -> appearance.chatCardCornerStyle
                    else -> appearance.mediaCornerStyle
                }
            val baselineLabel =
                when (choice) {
                    AppearanceChoice.INPUT_SHAPE -> inputShapeBaselineLabel(appearance.composerStyle)
                    AppearanceChoice.CHAT_CARD_SHAPE -> stringResource(R.string.settings_shape_radius, 16)
                    else -> stringResource(R.string.settings_media_shape_baseline)
                }
            val baselineDescription =
                when (choice) {
                    AppearanceChoice.INPUT_SHAPE -> {
                        stringResource(R.string.settings_input_shape_baseline_desc)
                    }

                    AppearanceChoice.CHAT_CARD_SHAPE -> {
                        stringResource(R.string.settings_chat_card_shape_baseline_desc)
                    }

                    else -> {
                        stringResource(
                            R.string.settings_media_shape_baseline_desc,
                            when (previewDensity) {
                                LayoutDensity.COMFORTABLE -> 12
                                LayoutDensity.COMPACT -> 8
                                LayoutDensity.TWO_LINE -> 10
                            },
                        )
                    }
                }
            SingleChoiceSheet(
                title = stringResource(title),
                selected = selected,
                options =
                    UiCornerStyle.entries.map {
                        ChoiceOption(it, uiCornerStyleLabel(it, baselineLabel), if (it == UiCornerStyle.DEFAULT) baselineDescription else null, "${prefix}_${it.name.lowercase()}")
                    },
                onSelect =
                    when (choice) {
                        AppearanceChoice.INPUT_SHAPE -> onInputCornerStyle
                        AppearanceChoice.CHAT_CARD_SHAPE -> onChatCardCornerStyle
                        else -> onMediaCornerStyle
                    },
                onDismiss = onDismiss,
                tag = "${prefix}_sheet",
                dismissOnSelect = false,
                preview = {
                    if (choice == AppearanceChoice.INPUT_SHAPE) {
                        ComposerStylePreview(settings, appearance, customFontFile, "settings_input_shape_preview")
                    } else {
                        AppearanceSampleTheme(settings, appearance, customFontFile) {
                            if (choice == AppearanceChoice.CHAT_CARD_SHAPE) {
                                FolderLayoutPreview(settings.folderDisplayMode, settings.showFolderChatsInAll)
                            } else {
                                MediaShapePreview()
                            }
                        }
                    }
                },
            )
        }

        AppearanceChoice.AVATAR_SHAPE -> {
            val sampleSettings = if (settings.avatarStyle == AvatarStyle.NONE) settings.copy(avatarStyle = AvatarStyle.INITIALS) else settings
            SingleChoiceSheet(
                title = stringResource(R.string.settings_avatar_shape),
                selected = appearance.avatarShape,
                options =
                    AvatarShape.entries.map {
                        ChoiceOption(it, avatarShapeLabel(it), if (it == AvatarShape.DEFAULT) stringResource(R.string.settings_avatar_shape_baseline_desc) else null, "settings_avatar_shape_${it.name.lowercase()}")
                    },
                onSelect = onAvatarShape,
                onDismiss = onDismiss,
                tag = "settings_avatar_shape_sheet",
                dismissOnSelect = false,
                preview = {
                    AppearanceSampleTheme(sampleSettings, appearance, customFontFile) {
                        if (settings.avatarStyle == AvatarStyle.NONE) {
                            Text(stringResource(R.string.settings_avatar_shape_illustration))
                        }
                        AvatarStylePreview(sampleSettings.avatarStyle)
                    }
                },
            )
        }

        AppearanceChoice.PALETTE -> {
            SingleChoiceSheet(
                title = stringResource(R.string.settings_nick_palette),
                selected = settings.nickColorPalette,
                options = NickColorPalette.entries.map { ChoiceOption(it, nickPaletteLabel(it), tag = "settings_palette_${it.name.lowercase()}") },
                onSelect = onPalette,
                onDismiss = onDismiss,
                tag = "settings_palette_sheet",
                dismissOnSelect = false,
                preview = {
                    AppearanceSampleTheme(if (settings.nickColorsEnabled) settings else settings.copy(nickColorsEnabled = true), appearance, customFontFile) {
                        NickPalettePreview(settings.nickColorsEnabled || settings.nickMentionStyle == NickMentionStyle.CHIP)
                    }
                },
            )
        }

        AppearanceChoice.FOLDER_LAYOUT -> {
            SingleChoiceSheet(
                title = stringResource(R.string.settings_folder_layout),
                selected = settings.folderDisplayMode,
                options =
                    FolderDisplayMode.entries.map {
                        ChoiceOption(it, folderDisplayModeLabel(it), folderDisplayModeDescription(it), "settings_folder_layout_${it.name.lowercase()}")
                    },
                onSelect = onFolderDisplayMode,
                onDismiss = onDismiss,
                tag = "settings_folder_layout_sheet",
                dismissOnSelect = false,
                preview = {
                    AppearanceSampleTheme(settings, appearance, customFontFile) {
                        FolderLayoutPreview(settings.folderDisplayMode, settings.showFolderChatsInAll)
                    }
                },
                footer = {
                    SwitchRow(
                        title = stringResource(R.string.settings_show_folder_chats_in_all),
                        subtitle = stringResource(R.string.settings_show_folder_chats_in_all_desc),
                        checked = settings.showFolderChatsInAll,
                        onCheckedChange = onShowFolderChatsInAll,
                        enabled = settings.folderDisplayMode == FolderDisplayMode.TABS,
                        disabledExplanation = stringResource(R.string.settings_show_folder_chats_in_all_disabled_explanation),
                        switchTag = "settings_folder_preview_all_switch",
                    )
                },
            )
        }

        AppearanceChoice.DENSITY -> {
            SingleChoiceSheet(
                title = stringResource(R.string.settings_density),
                selected = previewDensity,
                options = LayoutDensity.entries.map { ChoiceOption(it, densityLabel(it), densityDescription(it), "settings_density_${it.name.lowercase()}") },
                onSelect = onDensity,
                onDismiss = onDismiss,
                tag = "settings_density_sheet",
                dismissOnSelect = false,
                preview = {
                    AppearanceChatLayoutPreview(
                        settings,
                        appearance,
                        customFontFile,
                        previewDensity,
                        previewSpacing,
                        previewCorners,
                        previewShadows,
                        "settings_chat_preview_sheet",
                    )
                },
                footer = {
                    if (previewDensity == LayoutDensity.COMPACT) {
                        Text(stringResource(R.string.settings_compact_nick_brackets), style = MaterialTheme.typography.titleSmall)
                        CompactNickBrackets.entries.forEach { brackets ->
                            RadioRow(
                                label =
                                    if (brackets == CompactNickBrackets.NONE) {
                                        stringResource(R.string.settings_compact_nick_brackets_none)
                                    } else {
                                        "${brackets.opening}nick${brackets.closing}"
                                    },
                                selected = settings.compactNickBrackets == brackets,
                                enabled = true,
                                onClick = { onCompactNickBrackets(brackets) },
                                modifier = Modifier.testTag("settings_compact_nick_brackets_${brackets.name.lowercase()}"),
                            )
                        }
                    }
                    SwitchRow(
                        title = stringResource(R.string.settings_two_line_message_borders),
                        subtitle = stringResource(R.string.settings_two_line_message_borders_desc),
                        checked = appearance.twoLineMessageBorders,
                        onCheckedChange = onTwoLineMessageBorders,
                        switchTag = "settings_two_line_message_borders",
                    )
                },
            )
        }

        AppearanceChoice.COMPOSER_STYLE -> {
            SingleChoiceSheet(
                title = stringResource(R.string.settings_composer_style),
                selected = appearance.composerStyle,
                options =
                    ComposerStyle.entries.map {
                        ChoiceOption(it, composerStyleLabel(it), composerStyleDescription(it), "settings_composer_style_${it.name.lowercase()}")
                    },
                onSelect = onComposerStyle,
                onDismiss = onDismiss,
                tag = "settings_composer_style_sheet",
                dismissOnSelect = false,
                preview = {
                    ComposerStylePreview(settings, appearance, customFontFile, "settings_composer_preview_sheet")
                },
            )
        }

        AppearanceChoice.AVATAR -> {
            SingleChoiceSheet(
                title = stringResource(R.string.settings_avatar_style),
                selected = settings.avatarStyle,
                options =
                    AvatarStyle.entries.map {
                        ChoiceOption(it, avatarStyleLabel(it), avatarStyleDescription(it), "settings_avatar_style_${it.name.lowercase()}")
                    },
                onSelect = onAvatar,
                onDismiss = onDismiss,
                tag = "settings_avatar_style_sheet",
                dismissOnSelect = false,
                preview = { AppearanceSampleTheme(settings, appearance, customFontFile) { AvatarStylePreview(settings.avatarStyle) } },
            )
        }

        AppearanceChoice.TIME -> {
            SingleChoiceSheet(
                title = stringResource(R.string.settings_time_format),
                selected = appearance.timeFormat,
                options = TimeFormat.entries.map { ChoiceOption(it, timeFormatLabel(it, deviceUses24Hour), tag = "settings_time_format_${it.name.lowercase()}") },
                onSelect = onTime,
                onDismiss = onDismiss,
                tag = "settings_time_format_sheet",
                dismissOnSelect = false,
                preview = { TimestampExample(appearance) },
            )
        }

        AppearanceChoice.SPACING -> {
            SingleChoiceSheet(
                title = stringResource(R.string.settings_message_spacing),
                selected = previewSpacing,
                options =
                    io.github.trevarj.motd.data.prefs.MessageSpacing.entries
                        .map { ChoiceOption(it, messageSpacingLabel(it), tag = "settings_message_spacing_${it.name.lowercase()}") },
                onSelect = onSpacing,
                onDismiss = onDismiss,
                tag = "settings_message_spacing_sheet",
                dismissOnSelect = false,
                preview = {
                    AppearanceChatLayoutPreview(
                        settings,
                        appearance,
                        customFontFile,
                        previewDensity,
                        previewSpacing,
                        previewCorners,
                        previewShadows,
                        "settings_chat_preview_sheet",
                    )
                },
            )
        }

        AppearanceChoice.EVENT_PILL_STYLE -> {
            SingleChoiceSheet(
                title = stringResource(R.string.settings_event_pill_style),
                selected = appearance.eventPillStyle,
                options =
                    EventPillStyle.entries.map {
                        val description =
                            when (it) {
                                EventPillStyle.SMALL_CAPSULE -> R.string.settings_event_pill_small_capsule_desc
                                EventPillStyle.MATCH_LAYOUT -> R.string.settings_event_pill_match_layout_desc
                            }
                        ChoiceOption(it, eventPillStyleLabel(it), stringResource(description), "settings_event_pill_style_${it.name.lowercase()}")
                    },
                onSelect = onEventPillStyle,
                onDismiss = onDismiss,
                tag = "settings_event_pill_style_sheet",
                dismissOnSelect = false,
                preview = {
                    AppearanceChatLayoutPreview(
                        settings,
                        appearance,
                        customFontFile,
                        previewDensity,
                        previewSpacing,
                        previewCorners,
                        previewShadows,
                        "settings_event_pill_preview",
                        showPresenceEvents = true,
                    )
                    Text(
                        stringResource(R.string.settings_event_pill_card_note),
                        modifier = Modifier.padding(top = 8.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
            )
        }

        AppearanceChoice.BUBBLES -> {
            SingleChoiceSheet(
                title = stringResource(R.string.settings_bubble_corners),
                selected = previewCorners,
                options =
                    io.github.trevarj.motd.data.prefs.BubbleCornerStyle.entries
                        .map { ChoiceOption(it, bubbleCornerLabel(it), tag = "settings_bubble_corner_${it.name.lowercase()}") },
                onSelect = onBubbles,
                onDismiss = onDismiss,
                tag = "settings_bubble_corner_sheet",
                dismissOnSelect = false,
                // Corners only affect Comfortable bubbles, even if another density is selected.
                preview = {
                    AppearanceChatLayoutPreview(
                        settings,
                        appearance,
                        customFontFile,
                        LayoutDensity.COMFORTABLE,
                        previewSpacing,
                        previewCorners,
                        previewShadows,
                        "settings_chat_preview_sheet",
                    )
                },
            )
        }

        AppearanceChoice.LAUNCHER -> {
            SingleChoiceSheet(
                title = stringResource(R.string.settings_app_icon_section),
                selected = appearance.launcherIcon,
                options = LauncherIcon.entries.map { ChoiceOption(it, stringResource(launcherIconLabelRes(it)), tag = "settings_app_icon_${it.name.lowercase()}") },
                onSelect = onLauncher,
                onDismiss = onDismiss,
                tag = "settings_app_icon_sheet",
                dismissOnSelect = false,
                preview = { LauncherArtworkPreview(appearance.launcherIcon) },
            )
        }
    }
}

@Composable
private fun composerCaretTrailStyleLabel(style: ComposerCaretTrailStyle): String =
    stringResource(
        when (style) {
            ComposerCaretTrailStyle.CLASSIC -> R.string.settings_composer_caret_trail_style_classic
            ComposerCaretTrailStyle.MOTION_BLUR -> R.string.settings_composer_caret_trail_style_motion_blur
            ComposerCaretTrailStyle.BLAZE -> R.string.settings_composer_caret_trail_style_blaze
            ComposerCaretTrailStyle.LIGHTNING -> R.string.settings_composer_caret_trail_style_lightning
            ComposerCaretTrailStyle.RAILGUN -> R.string.settings_composer_caret_trail_style_railgun
            ComposerCaretTrailStyle.TORPEDO -> R.string.settings_composer_caret_trail_style_torpedo
            ComposerCaretTrailStyle.PIXIEDUST -> R.string.settings_composer_caret_trail_style_pixiedust
        },
    )

@Composable
private fun typingIndicatorPlacementLabel(placement: TypingIndicatorPlacement): String =
    stringResource(
        when (placement) {
            TypingIndicatorPlacement.HEADER -> R.string.settings_typing_indicator_placement_header
            TypingIndicatorPlacement.ABOVE_COMPOSER -> R.string.settings_typing_indicator_placement_above_composer
        },
    )

@Composable
private fun nickMentionStyleLabel(style: NickMentionStyle): String =
    stringResource(
        when (style) {
            NickMentionStyle.NONE -> R.string.settings_nick_mention_style_none
            NickMentionStyle.BOLD -> R.string.settings_nick_mention_style_bold
            NickMentionStyle.CHIP -> R.string.settings_nick_mention_style_chip
        },
    )

@Composable
private fun uiIconSetLabel(iconSet: UiIconSet): String =
    stringResource(
        when (iconSet) {
            UiIconSet.MATERIAL -> R.string.settings_icon_set_material
            UiIconSet.LUCIDE -> R.string.settings_icon_set_lucide
        },
    )

@Composable
private fun nickPaletteLabel(value: NickColorPalette): String =
    stringResource(
        when (value) {
            NickColorPalette.THEME -> R.string.settings_palette_theme
            NickColorPalette.CLASSIC -> R.string.settings_palette_classic
            NickColorPalette.VIVID -> R.string.settings_palette_vivid
        },
    )

@Composable
private fun folderDisplayModeLabel(value: FolderDisplayMode): String =
    stringResource(
        when (value) {
            FolderDisplayMode.INLINE -> R.string.settings_folder_layout_inline
            FolderDisplayMode.TABS -> R.string.settings_folder_layout_tabs
        },
    )

@Composable
private fun folderDisplayModeDescription(value: FolderDisplayMode): String =
    stringResource(
        when (value) {
            FolderDisplayMode.INLINE -> R.string.settings_folder_layout_inline_desc
            FolderDisplayMode.TABS -> R.string.settings_folder_layout_tabs_desc
        },
    )

@Composable
private fun uiCornerStyleLabel(
    value: UiCornerStyle,
    baselineLabel: String,
): String =
    when (value) {
        UiCornerStyle.DEFAULT -> baselineLabel
        UiCornerStyle.SQUARE -> stringResource(R.string.settings_shape_square)
        UiCornerStyle.SOFT -> stringResource(R.string.settings_shape_soft)
        UiCornerStyle.ROUNDED -> stringResource(R.string.settings_shape_rounded)
    }

@Composable
private fun inputShapeBaselineLabel(composerStyle: ComposerStyle): String = stringResource(R.string.settings_shape_radius, if (composerStyle == ComposerStyle.LARGE) 16 else 28)

@Composable
private fun avatarShapeLabel(value: AvatarShape): String =
    stringResource(
        when (value) {
            AvatarShape.DEFAULT -> R.string.settings_avatar_shape_baseline
            AvatarShape.SQUARE -> R.string.settings_shape_square
            AvatarShape.SOFT -> R.string.settings_shape_soft
            AvatarShape.ROUNDED -> R.string.settings_shape_rounded
            AvatarShape.CIRCLE -> R.string.settings_shape_circle
        },
    )

@Composable
private fun composerStyleLabel(value: ComposerStyle): String =
    stringResource(
        when (value) {
            ComposerStyle.COMFORTABLE -> R.string.settings_composer_style_comfortable
            ComposerStyle.LARGE -> R.string.settings_composer_style_large
            ComposerStyle.COMPACT -> R.string.settings_composer_style_compact
        },
    )

@Composable
private fun composerStyleDescription(value: ComposerStyle): String =
    stringResource(
        when (value) {
            ComposerStyle.COMFORTABLE -> R.string.settings_composer_style_comfortable_desc
            ComposerStyle.LARGE -> R.string.settings_composer_style_large_desc
            ComposerStyle.COMPACT -> R.string.settings_composer_style_compact_desc
        },
    )

@Composable
private fun avatarStyleLabel(value: AvatarStyle): String =
    stringResource(
        when (value) {
            AvatarStyle.MONOGRAM -> R.string.settings_avatar_monogram
            AvatarStyle.INITIALS -> R.string.settings_avatar_initials
            AvatarStyle.IRC_SPRITE -> R.string.settings_avatar_irc_sprite
            AvatarStyle.NONE -> R.string.settings_avatar_none
        },
    )

@Composable
private fun avatarStyleDescription(value: AvatarStyle): String? =
    when (value) {
        AvatarStyle.IRC_SPRITE -> stringResource(R.string.settings_avatar_irc_sprite_desc)
        AvatarStyle.NONE -> stringResource(R.string.settings_avatar_none_desc)
        else -> null
    }

@Composable
private fun timeFormatLabel(
    value: TimeFormat,
    deviceUses24Hour: Boolean,
): String =
    when (value) {
        TimeFormat.AUTO -> {
            stringResource(
                R.string.settings_time_format_auto,
                stringResource(
                    if (deviceUses24Hour) {
                        R.string.settings_time_format_h24
                    } else {
                        R.string.settings_time_format_h12
                    },
                ),
            )
        }

        TimeFormat.H12 -> {
            stringResource(R.string.settings_time_format_h12)
        }

        TimeFormat.H24 -> {
            stringResource(R.string.settings_time_format_h24)
        }

        TimeFormat.CUSTOM -> {
            stringResource(R.string.settings_time_format_custom)
        }
    }

@Composable
private fun messageSpacingLabel(value: io.github.trevarj.motd.data.prefs.MessageSpacing): String =
    stringResource(
        when (value) {
            io.github.trevarj.motd.data.prefs.MessageSpacing.COMPACT -> R.string.settings_message_spacing_compact
            io.github.trevarj.motd.data.prefs.MessageSpacing.DEFAULT -> R.string.settings_message_spacing_default
            io.github.trevarj.motd.data.prefs.MessageSpacing.RELAXED -> R.string.settings_message_spacing_relaxed
        },
    )

@Composable
private fun eventPillStyleLabel(value: EventPillStyle): String =
    stringResource(
        when (value) {
            EventPillStyle.SMALL_CAPSULE -> R.string.settings_event_pill_small_capsule
            EventPillStyle.MATCH_LAYOUT -> R.string.settings_event_pill_match_layout
        },
    )

@Composable
private fun bubbleCornerLabel(value: io.github.trevarj.motd.data.prefs.BubbleCornerStyle): String =
    stringResource(
        when (value) {
            io.github.trevarj.motd.data.prefs.BubbleCornerStyle.ROUNDED -> R.string.settings_bubble_corner_rounded
            io.github.trevarj.motd.data.prefs.BubbleCornerStyle.SUBTLE -> R.string.settings_bubble_corner_subtle
            io.github.trevarj.motd.data.prefs.BubbleCornerStyle.SQUARE -> R.string.settings_bubble_corner_square
        },
    )

@Composable
private fun FontScaleSlider(
    title: String,
    description: String,
    value: Int,
    tag: String,
    onValue: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    var pending by remember(value) { mutableFloatStateOf(value.toFloat()) }
    val displayed = pending.toInt()
    val percent = stringResource(R.string.settings_font_size_percent, displayed)
    Column(modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
                Text(
                    description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            io.github.trevarj.motd.ui.components
                .MetadataPill(percent)
        }
        Slider(
            value = pending,
            onValueChange = { raw ->
                pending = (raw / FONT_SCALE_STEP_PERCENT).roundToInt() * FONT_SCALE_STEP_PERCENT.toFloat()
            },
            onValueChangeFinished = { onValue(pending.toInt()) },
            valueRange = MIN_FONT_SCALE_PERCENT.toFloat()..MAX_FONT_SCALE_PERCENT.toFloat(),
            steps = (MAX_FONT_SCALE_PERCENT - MIN_FONT_SCALE_PERCENT) / FONT_SCALE_STEP_PERCENT - 1,
            modifier =
                Modifier
                    .testTag(tag)
                    .semantics {
                        contentDescription = title
                        stateDescription = percent
                    },
        )
        // The threshold flips repeatedly while the slider is dragged; ease the reset button's row
        // in and out so the content below doesn't jump under the user's finger.
        AnimatedVisibility(
            visible = displayed != DEFAULT_FONT_SCALE_PERCENT,
            enter = fadeIn(MotdMotion.microFadeIn) + expandVertically(animationSpec = MotdMotion.contentSize),
            exit = fadeOut(MotdMotion.microFadeOut) + shrinkVertically(animationSpec = MotdMotion.contentSize),
            modifier = Modifier.align(androidx.compose.ui.Alignment.End),
        ) {
            TextButton(
                colors = readableTextButtonColors(),
                onClick = {
                    pending = DEFAULT_FONT_SCALE_PERCENT.toFloat()
                    onValue(DEFAULT_FONT_SCALE_PERCENT)
                },
            ) {
                Text(stringResource(R.string.settings_font_size_reset))
            }
        }
    }
}

/** Mime types accepted by the custom-font document picker; broad because OEM providers vary. */
private val CUSTOM_FONT_MIME_TYPES =
    arrayOf(
        "font/ttf",
        "font/otf",
        "font/*",
        "application/x-font-ttf",
        "application/octet-stream",
    )

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun FontPickerSheet(
    current: FontChoice,
    customFontName: String,
    customFontFile: File?,
    onSelect: (FontChoice) -> Unit,
    onImportCustomFont: (Uri) -> Unit,
    onDismiss: () -> Unit,
) {
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            uri?.let(onImportCustomFont)
        }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true),
        modifier = Modifier.testTag("settings_font_sheet"),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        SheetSystemBars()
        LazyColumn(
            Modifier
                .fillMaxWidth()
                .selectableGroup()
                .padding(bottom = 24.dp)
                .testTag("settings_font_options"),
        ) {
            item { Text(stringResource(R.string.settings_app_font), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.readableForeground(MaterialTheme.colorScheme.primary), modifier = Modifier.padding(16.dp)) }
            items(FontChoice.entries.size) { index ->
                val choice = FontChoice.entries[index]
                if (choice == FontChoice.CUSTOM) {
                    CustomFontRow(
                        selected = current == choice,
                        customFontName = customFontName,
                        customFontFile = customFontFile,
                        onClick = {
                            if (customFontName.isEmpty()) {
                                launcher.launch(CUSTOM_FONT_MIME_TYPES)
                            } else {
                                onSelect(choice)
                            }
                        },
                        onChange = { launcher.launch(CUSTOM_FONT_MIME_TYPES) },
                    )
                } else {
                    RadioRow(
                        label = fontChoiceLabel(choice),
                        selected = current == choice,
                        enabled = true,
                        onClick = { onSelect(choice) },
                        modifier = Modifier.testTag("settings_font_${choice.name.lowercase()}"),
                        supportingContent = {
                            Text("Aa 0O1lI", fontFamily = choice.fontFamily())
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun CustomFontRow(
    selected: Boolean,
    customFontName: String,
    customFontFile: File?,
    onClick: () -> Unit,
    onChange: () -> Unit,
) {
    val imported = customFontName.isNotEmpty()
    val previewFamily = rememberAppFontFamily(FontChoice.CUSTOM, customFontFile)
    RadioRow(
        label = stringResource(R.string.settings_font_custom),
        subtitle = if (imported) customFontName else stringResource(R.string.settings_font_custom_none),
        selected = selected,
        enabled = true,
        onClick = onClick,
        modifier = Modifier.testTag("settings_font_custom"),
        supportingContent = {
            Column {
                Text("Aa 0O1lI", fontFamily = previewFamily)
                if (imported) {
                    TextButton(
                        onClick = onChange,
                        colors =
                            readableTextButtonColors(
                                background = if (selected) MaterialTheme.colorScheme.secondaryContainer else androidx.compose.ui.graphics.Color.Unspecified,
                                colors = ButtonDefaults.textButtonColors(contentColor = if (selected) LocalContentColor.current else MaterialTheme.colorScheme.primary),
                            ),
                    ) {
                        Text(stringResource(R.string.settings_font_custom_change))
                    }
                }
            }
        },
    )
}

@Composable
private fun fontChoiceLabel(choice: FontChoice): String =
    stringResource(
        when (choice) {
            FontChoice.SYSTEM -> R.string.settings_font_system
            FontChoice.SANS -> R.string.settings_font_sans
            FontChoice.SERIF -> R.string.settings_font_serif
            FontChoice.MONOSPACE -> R.string.settings_font_mono
            FontChoice.JETBRAINS_MONO -> R.string.settings_font_jetbrains_mono
            FontChoice.CUSTOM -> R.string.settings_font_custom
        },
    )

internal fun themePresetLabelText(mode: ColorThemePreset): String =
    when (mode) {
        ColorThemePreset.SYSTEM -> "Device appearance"
        ColorThemePreset.LIGHT -> "Light"
        ColorThemePreset.DARK -> "Dark"
        ColorThemePreset.AMOLED -> "AMOLED (true black)"
        ColorThemePreset.AYU_DARK -> "Ayu Dark"
        ColorThemePreset.AYU_LIGHT -> "Ayu Light"
        ColorThemePreset.AYU_MIRAGE -> "Ayu Mirage"
        ColorThemePreset.CATPPUCCIN_LATTE -> "Catppuccin Latte"
        ColorThemePreset.CATPPUCCIN_MOCHA -> "Catppuccin Mocha"
        ColorThemePreset.DRACULA -> "Dracula"
        ColorThemePreset.DRACULA_LIGHT -> "Dracula Light"
        ColorThemePreset.EVERFOREST_DARK -> "Everforest Dark"
        ColorThemePreset.EVERFOREST_LIGHT -> "Everforest Light"
        ColorThemePreset.GRUVBOX_DARK -> "Gruvbox Dark"
        ColorThemePreset.GRUVBOX_LIGHT -> "Gruvbox Light"
        ColorThemePreset.KANAGAWA_DRAGON -> "Kanagawa Dragon"
        ColorThemePreset.KANAGAWA_LOTUS -> "Kanagawa Lotus"
        ColorThemePreset.KANAGAWA_WAVE -> "Kanagawa Wave"
        ColorThemePreset.MODUS_OPERANDI -> "Modus Operandi"
        ColorThemePreset.MODUS_VIVENDI -> "Modus Vivendi"
        ColorThemePreset.MODUS_OPERANDI_TINTED -> "Modus Operandi Tinted"
        ColorThemePreset.MODUS_VIVENDI_TINTED -> "Modus Vivendi Tinted"
        ColorThemePreset.MODUS_OPERANDI_DEUTERANOPIA -> "Modus Operandi Deuteranopia"
        ColorThemePreset.MODUS_VIVENDI_DEUTERANOPIA -> "Modus Vivendi Deuteranopia"
        ColorThemePreset.MODUS_OPERANDI_TRITANOPIA -> "Modus Operandi Tritanopia"
        ColorThemePreset.MODUS_VIVENDI_TRITANOPIA -> "Modus Vivendi Tritanopia"
        ColorThemePreset.MONOKAI -> "Monokai"
        ColorThemePreset.NORD -> "Nord"
        ColorThemePreset.NORD_LIGHT -> "Nord Light"
        ColorThemePreset.ONE_DARK -> "One Dark"
        ColorThemePreset.ROSE_PINE -> "Rosé Pine"
        ColorThemePreset.ROSE_PINE_DAWN -> "Rosé Pine Dawn"
        ColorThemePreset.ROSE_PINE_MOON -> "Rosé Pine Moon"
        ColorThemePreset.SOLARIZED_DARK -> "Solarized Dark"
        ColorThemePreset.SOLARIZED_LIGHT -> "Solarized Light"
        ColorThemePreset.TOKYO_NIGHT -> "Tokyo Night"
        ColorThemePreset.TOKYO_NIGHT_LIGHT -> "Tokyo Night Light"
        ColorThemePreset.ZENBURN -> "Zenburn"
    }

private fun launcherIconLabelRes(icon: LauncherIcon): Int =
    when (icon) {
        LauncherIcon.DEFAULT -> R.string.settings_app_icon_default
        LauncherIcon.MONO -> R.string.settings_app_icon_mono
        LauncherIcon.TERMINAL -> R.string.settings_app_icon_terminal
        LauncherIcon.GRUVBOX -> R.string.settings_app_icon_gruvbox
        LauncherIcon.CATPPUCCIN -> R.string.settings_app_icon_catppuccin
        LauncherIcon.NORD -> R.string.settings_app_icon_nord
        LauncherIcon.LIGHT -> R.string.settings_app_icon_light
    }

@Preview
@Composable
private fun AppearanceSettingsPreview() {
    MotdTheme {
        AppearanceSettingsContent(
            settings = Settings(dynamicColor = true),
            appearance =
                io.github.trevarj.motd.data.prefs
                    .AppearanceConfig(theme = ColorThemePreset.DARK),
            onBack = {},
            onOpenNickColors = {},
            onOpenPalettes = {},
            onSelectPalette = {},
            onTrueBlack = {},
            onDynamicColor = {},
            onUseThemeTextColors = {},
            onLayoutDensity = {},
            onComposerStyle = {},
            onFolderDisplayMode = {},
            onAvatarStyle = {},
            onNickColorsEnabled = {},
            onNickColorPalette = {},
            onNickMentionStyle = {},
            onWallpaper = {},
            onUiFontScale = {},
            onConversationFontScale = {},
            onFontChoice = {},
            onShowTimestamps = {},
            onTimeFormat = {},
            onCustomTimeFormatPattern = {},
            onMessageSpacing = {},
            onEventPillStyle = {},
            onBubbleCornerStyle = {},
            onLauncherIcon = {},
        )
    }
}

@Preview(name = "Interface 80%", fontScale = 1f)
@Composable
private fun AppearanceSettingsMinTextPreview() {
    MotdTheme(uiFontScalePercent = 80) {
        AppearanceSettingsContent(
            settings = Settings(dynamicColor = true),
            appearance =
                io.github.trevarj.motd.data.prefs
                    .AppearanceConfig(uiFontScalePercent = 80),
            onBack = {},
            onOpenNickColors = {},
            onOpenPalettes = {},
            onSelectPalette = {},
            onTrueBlack = {},
            onDynamicColor = {},
            onUseThemeTextColors = {},
            onLayoutDensity = {},
            onComposerStyle = {},
            onFolderDisplayMode = {},
            onAvatarStyle = {},
            onNickColorsEnabled = {},
            onNickColorPalette = {},
            onNickMentionStyle = {},
            onWallpaper = {},
            onUiFontScale = {},
            onConversationFontScale = {},
            onFontChoice = {},
            onShowTimestamps = {},
            onTimeFormat = {},
            onCustomTimeFormatPattern = {},
            onMessageSpacing = {},
            onEventPillStyle = {},
            onBubbleCornerStyle = {},
            onLauncherIcon = {},
        )
    }
}

@Preview(name = "Interface 140% + large system font", fontScale = 1.5f)
@Composable
private fun AppearanceSettingsMaxTextPreview() {
    MotdTheme(uiFontScalePercent = 140) {
        AppearanceSettingsContent(
            settings = Settings(dynamicColor = true),
            appearance =
                io.github.trevarj.motd.data.prefs
                    .AppearanceConfig(uiFontScalePercent = 140),
            onBack = {},
            onOpenNickColors = {},
            onOpenPalettes = {},
            onSelectPalette = {},
            onTrueBlack = {},
            onDynamicColor = {},
            onUseThemeTextColors = {},
            onLayoutDensity = {},
            onComposerStyle = {},
            onFolderDisplayMode = {},
            onAvatarStyle = {},
            onNickColorsEnabled = {},
            onNickColorPalette = {},
            onNickMentionStyle = {},
            onWallpaper = {},
            onUiFontScale = {},
            onConversationFontScale = {},
            onFontChoice = {},
            onShowTimestamps = {},
            onTimeFormat = {},
            onCustomTimeFormatPattern = {},
            onMessageSpacing = {},
            onEventPillStyle = {},
            onBubbleCornerStyle = {},
            onLauncherIcon = {},
        )
    }
}
