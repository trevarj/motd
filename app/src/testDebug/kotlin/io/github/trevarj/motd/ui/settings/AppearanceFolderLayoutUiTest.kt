package io.github.trevarj.motd.ui.settings

import android.content.Context
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.core.app.ApplicationProvider
import io.github.trevarj.motd.UiDispatcherResetRule
import io.github.trevarj.motd.data.db.FolderIconKind
import io.github.trevarj.motd.data.emoji.EmojiDownloadProgress
import io.github.trevarj.motd.data.emoji.EmojiSets
import io.github.trevarj.motd.data.prefs.AppearanceConfig
import io.github.trevarj.motd.data.prefs.AvatarShape
import io.github.trevarj.motd.data.prefs.AvatarStyle
import io.github.trevarj.motd.data.prefs.BadgePresentation
import io.github.trevarj.motd.data.prefs.BubbleCornerStyle
import io.github.trevarj.motd.data.prefs.ChatWallpaperPreset
import io.github.trevarj.motd.data.prefs.ColorThemePreset
import io.github.trevarj.motd.data.prefs.ComfortableBubbleColor
import io.github.trevarj.motd.data.prefs.ComfortableBubbleColorRole
import io.github.trevarj.motd.data.prefs.CompactNickBrackets
import io.github.trevarj.motd.data.prefs.ComposerCaretTrailStyle
import io.github.trevarj.motd.data.prefs.ComposerStyle
import io.github.trevarj.motd.data.prefs.EventPillStyle
import io.github.trevarj.motd.data.prefs.FolderDisplayMode
import io.github.trevarj.motd.data.prefs.FontChoice
import io.github.trevarj.motd.data.prefs.InstalledPalette
import io.github.trevarj.motd.data.prefs.LayoutDensity
import io.github.trevarj.motd.data.prefs.MessageSpacing
import io.github.trevarj.motd.data.prefs.NickMentionStyle
import io.github.trevarj.motd.data.prefs.PaletteChoice
import io.github.trevarj.motd.data.prefs.PaletteColors
import io.github.trevarj.motd.data.prefs.PaletteDocument
import io.github.trevarj.motd.data.prefs.PaletteMode
import io.github.trevarj.motd.data.prefs.PaletteSelection
import io.github.trevarj.motd.data.prefs.Settings
import io.github.trevarj.motd.data.prefs.TimeFormat
import io.github.trevarj.motd.data.prefs.TypingIndicatorPlacement
import io.github.trevarj.motd.data.prefs.UiCornerStyle
import io.github.trevarj.motd.data.prefs.UiIconSet
import io.github.trevarj.motd.data.prefs.UnreadBadgeStyle
import io.github.trevarj.motd.data.prefs.WallpaperSelection
import io.github.trevarj.motd.data.prefs.customPalette
import io.github.trevarj.motd.data.prefs.paletteSelection
import io.github.trevarj.motd.data.repo.FolderIconRef
import io.github.trevarj.motd.ui.components.FolderIcon
import io.github.trevarj.motd.ui.components.MESSAGE_TEXT_CONTRAST
import io.github.trevarj.motd.ui.components.assertRoundedNickChip
import io.github.trevarj.motd.ui.components.withStripedMessageWallpaper
import io.github.trevarj.motd.ui.nav.SettingsTarget
import io.github.trevarj.motd.ui.theme.MotdTheme
import io.github.trevarj.motd.ui.theme.UiIcon
import io.github.trevarj.motd.ui.theme.contrastRatio
import io.github.trevarj.motd.ui.theme.ensureContrast
import io.github.trevarj.motd.ui.theme.fixedThemeScheme
import io.github.trevarj.motd.ui.theme.motdThemeScheme
import io.github.trevarj.motd.ui.theme.resolvedMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import android.provider.Settings as AndroidSettings

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AppearanceFolderLayoutUiTest {
    @get:Rule(order = 1)
    val uiDispatcher = UiDispatcherResetRule()

    @get:Rule val compose = createComposeRule()

    @Test
    fun typingPlacementTargetSelectsAndReopensPersistedChoiceWithoutEnablingTyping() {
        val settings = mutableStateOf(Settings(showTypingIndicators = false))
        setContent(
            settingsProvider = { settings.value },
            targetProvider = { SettingsTarget.TYPING_INDICATOR_PLACEMENT },
            onTypingIndicatorPlacement = { settings.value = settings.value.copy(typingIndicatorPlacement = it) },
        )
        compose.onNodeWithTag("settings_target_highlight_TYPING_INDICATOR_PLACEMENT").assertIsDisplayed().performClick()
        compose.onNodeWithTag("settings_typing_indicator_placement_header").assertIsSelected()
        compose.onNodeWithTag("settings_typing_indicator_placement_above_composer").performClick()
        compose.onNodeWithTag("settings_target_highlight_TYPING_INDICATOR_PLACEMENT").assertIsDisplayed().performClick()
        compose.onNodeWithTag("settings_typing_indicator_placement_above_composer").assertIsSelected()
        compose.runOnIdle {
            assertEquals(TypingIndicatorPlacement.ABOVE_COMPOSER, settings.value.typingIndicatorPlacement)
            assertFalse(settings.value.showTypingIndicators)
        }
    }

    @Test
    fun typingTrailStylePickerFollowsMasterSwitchAndRetainsSelection() {
        val appearance = mutableStateOf(AppearanceConfig())
        setContent(
            appearanceProvider = { appearance.value },
            targetProvider = { SettingsTarget.COMPOSER_CARET_TRAIL },
            onComposerCaretTrailEnabled = { appearance.value = appearance.value.copy(composerCaretTrailEnabled = it) },
            onComposerCaretTrailStyle = { appearance.value = appearance.value.copy(composerCaretTrailStyle = it) },
        )
        val toggle = compose.onNodeWithTag("settings_target_highlight_COMPOSER_CARET_TRAIL")
        val picker = compose.onNodeWithTag("settings_composer_caret_trail_style_picker")
        val sheet = "settings_composer_caret_trail_style_sheet"
        val motionBlur = "settings_composer_caret_trail_style_motion_blur"

        picker.assertDoesNotExist()
        toggle.assertIsOff().performClick()
        picker.performScrollTo().assertTextContains("Torpedo").performClick()
        scrollToSheetNode(sheet, "settings_composer_caret_trail_style_torpedo").assertIsSelected()
        scrollToSheetNode(sheet, motionBlur).assertTextContains("Motion Blur").performClick()
        picker.assertTextContains("Motion Blur").performClick()
        scrollToSheetNode(sheet, motionBlur).assertIsSelected()

        compose.runOnIdle { appearance.value = appearance.value.copy(composerCaretTrailEnabled = false) }
        compose.onNodeWithTag(sheet, useUnmergedTree = true).assertDoesNotExist()
        picker.assertDoesNotExist()
        toggle.performScrollTo().assertIsOff().performClick()
        compose.onNodeWithTag(sheet, useUnmergedTree = true).assertDoesNotExist()
        picker.performScrollTo().assertTextContains("Motion Blur").performClick()
        scrollToSheetNode(sheet, motionBlur).assertIsSelected()
    }

    @Test
    fun emojiTargetShowsMissingSavedSetAsSystemWithoutDownloading() {
        val downloads = mutableListOf<String>()
        setContent(
            appearance = AppearanceConfig(emojiSetId = "noto"),
            emojiStateProvider = { EmojiSettingsState(loading = false) },
            onDownloadEmojiSet = { downloads.add(it) },
            targetProvider = { SettingsTarget.APPEARANCE_EMOJI },
        )
        compose.onNodeWithTag("settings_target_highlight_APPEARANCE_EMOJI").assertIsDisplayed().performClick()
        compose.onNodeWithTag("settings_emoji_fallback").assertIsDisplayed()
        compose.onNodeWithTag("settings_emoji_options").performScrollToNode(hasTestTag("settings_emoji_system"))
        compose.onNodeWithTag("settings_emoji_system").assertIsSelected()
        compose.onNodeWithTag("settings_emoji_options").performScrollToNode(hasTestTag("settings_emoji_noto"))
        compose.onNodeWithTag("settings_emoji_noto").assertIsNotSelected().assertIsNotEnabled()
        compose.onNodeWithTag("settings_emoji_options").performScrollToNode(hasTestTag("settings_emoji_reinstall_noto"))
        compose.runOnIdle { assertTrue(downloads.isEmpty()) }
        compose.onNodeWithTag("settings_emoji_reinstall_noto").performClick()
        compose.runOnIdle { assertEquals(listOf("noto"), downloads) }
    }

    @Test
    fun unknownSavedEmojiSetNeverClaimsActiveAndSystemRemainsSelectable() {
        val selected = mutableListOf<String>()
        compose.setContent {
            MotdTheme {
                EmojiSetPickerContent(
                    selectedId = "unknown-restored-id",
                    state = EmojiSettingsState(loading = false),
                    onSelect = { selected.add(it) },
                )
            }
        }
        compose.onNodeWithTag("settings_emoji_fallback").assertIsDisplayed()
        compose.onNodeWithTag("settings_emoji_options").performScrollToNode(hasTestTag("settings_emoji_system"))
        compose.onNodeWithTag("settings_emoji_system").assertIsSelected().performClick()
        compose.runOnIdle { assertEquals(listOf(EmojiSets.SYSTEM_ID), selected) }
    }

    @Test
    fun emojiDownloadProgressCanCancelAndFailureOffersExplicitRetry() {
        val state = mutableStateOf(EmojiSettingsState(loading = false, downloadingId = "noto"))
        var cancelled = false
        val downloads = mutableListOf<String>()
        compose.setContent {
            MotdTheme {
                EmojiSetPickerContent(
                    selectedId = EmojiSets.SYSTEM_ID,
                    state = state.value,
                    progress = EmojiDownloadProgress("noto", 50, 100),
                    onDownload = { downloads.add(it) },
                    onCancel = {
                        cancelled = true
                        state.value = EmojiSettingsState(loading = false, error = true)
                    },
                )
            }
        }
        compose.onNodeWithTag("settings_emoji_options").performScrollToNode(hasTestTag("settings_emoji_progress"))
        compose.onNodeWithTag("settings_emoji_progress").assert(
            SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo(0.5f, 0f..1f)),
        )
        compose.onNodeWithTag("settings_emoji_options").performScrollToNode(hasTestTag("settings_emoji_cancel"))
        compose.onNodeWithTag("settings_emoji_cancel").performClick()
        compose.runOnIdle {
            assertTrue(cancelled)
            assertTrue(downloads.isEmpty())
        }
        compose.onNodeWithTag("settings_emoji_options").performScrollToIndex(0)
        compose.onNodeWithTag("settings_emoji_error").assertIsDisplayed()
        compose.onNodeWithTag("settings_emoji_options").performScrollToNode(hasTestTag("settings_emoji_system"))
        compose.onNodeWithTag("settings_emoji_system").assertIsSelected()
        compose.onNodeWithTag("settings_emoji_options").performScrollToNode(hasTestTag("settings_emoji_download_noto"))
        compose.onNodeWithTag("settings_emoji_download_noto").performClick()
        compose.runOnIdle { assertEquals(listOf("noto"), downloads) }
    }

    @Test
    fun installedEmojiSelectionIsImmediateOfflineAndRemovalShowsFallback() {
        // This font is a UI fixture only; font integrity and emoji coverage belong to store tests.
        val context = RuntimeEnvironment.getApplication()
        val font = java.io.File.createTempFile("emoji-settings-", ".ttf", context.cacheDir)
        context.resources.openRawResource(io.github.trevarj.motd.R.font.jetbrains_mono_wght).use { input ->
            font.outputStream().use { input.copyTo(it) }
        }
        try {
            val state = mutableStateOf(EmojiSettingsState(installed = mapOf("noto" to font), loading = false))
            val selected = mutableListOf<String>()
            val removed = mutableListOf<String>()
            val appearance = AppearanceConfig(fontChoice = FontChoice.JETBRAINS_MONO)
            compose.setContent {
                MotdTheme(fontChoice = appearance.fontChoice) {
                    EmojiSetPickerContent(
                        selectedId = "noto",
                        state = state.value,
                        onSelect = { selected.add(it) },
                        onRemove = {
                            removed.add(it)
                            state.value = EmojiSettingsState(loading = false)
                        },
                    )
                }
            }
            compose.onNodeWithTag("settings_emoji_options").performScrollToNode(hasTestTag("settings_emoji_system"))
            compose.onNodeWithTag("settings_emoji_system").performClick().assertIsSelected()
            compose.onNodeWithTag("settings_emoji_options").performScrollToNode(hasTestTag("settings_emoji_noto"))
            compose
                .onNodeWithTag("settings_emoji_noto")
                .assertIsEnabled()
                .performClick()
                .assertIsSelected()
            compose.runOnIdle {
                assertEquals(listOf("system", "noto"), selected)
                assertEquals(FontChoice.JETBRAINS_MONO, appearance.fontChoice)
            }
            compose.onNodeWithTag("settings_emoji_options").performScrollToNode(hasTestTag("settings_emoji_remove_noto"))
            compose.onNodeWithTag("settings_emoji_remove_noto").performClick()
            compose.runOnIdle { assertEquals(listOf("noto"), removed) }
            compose.onNodeWithTag("settings_emoji_options").performScrollToIndex(0)
            compose.onNodeWithTag("settings_emoji_fallback").assertIsDisplayed()
            compose.onNodeWithTag("settings_emoji_options").performScrollToNode(hasTestTag("settings_emoji_system"))
            compose.onNodeWithTag("settings_emoji_system").assertIsSelected()
        } finally {
            font.delete()
        }
    }

    @Test
    fun appearanceKeepsAppIconChoiceWithoutSplashConfiguration() {
        setContent()
        openAppearancePanel("theme")
        compose.onNodeWithTag("settings_app_icon_picker").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("settings_splash_screen_picker").assertDoesNotExist()
    }

    @Test
    fun iconSetPickerChangesNativeArtworkBeforePersistenceAndRestoresMaterial() {
        val persisted = AppearanceConfig(theme = ColorThemePreset.AYU_LIGHT)
        val selected = mutableListOf<UiIconSet>()
        setContent(
            appearance = persisted,
            onUiIconSet = { selected.add(it) },
            targetProvider = { SettingsTarget.UI_ICON_SET },
        )
        compose.onNodeWithTag("settings_target_highlight_UI_ICON_SET").assertIsDisplayed().performClick()
        val sheet = "settings_icon_set_sheet"
        val tags = listOf("menu", "search", "send", "settings", "play", "dropdown").map { "settings_icon_set_preview_$it" }

        fun capture() =
            tags.map { tag ->
                compose.onNodeWithTag("${sheet}_options").performScrollToNode(hasTestTag(tag))
                compose.onNodeWithTag(tag, useUnmergedTree = true).captureToImage().asAndroidBitmap()
            }
        scrollToSheetNode(sheet, "settings_icon_set_material").assertIsSelected()
        val material = capture()
        scrollToSheetNode(sheet, "settings_icon_set_lucide").performClick().assertIsSelected()
        compose.onNodeWithTag(sheet).assertIsDisplayed()
        val lucide = capture()
        material.zip(lucide).forEachIndexed { index, (before, after) ->
            assertEquals(before.width, after.width)
            assertEquals(before.height, after.height)
            assertTrue("${tags[index]} must paint different real geometry", !before.sameAs(after))
        }
        assertEquals(UiIconSet.MATERIAL, persisted.uiIconSet)
        scrollToSheetNode(sheet, "settings_icon_set_material").performClick().assertIsSelected()
        material.zip(capture()).forEach { (before, restored) ->
            assertTrue("Material must restore its exact native pixels", before.sameAs(restored))
        }
        assertEquals(listOf(UiIconSet.LUCIDE, UiIconSet.MATERIAL), selected)
        dismissSheet(sheet)
        compose.onNodeWithTag("settings_target_highlight_UI_ICON_SET").performClick()
        scrollToSheetNode(sheet, "settings_icon_set_material").assertIsSelected()
    }

    @Test
    fun iconPreviewMirrorsDirectionalGlyphsInRtlForBothSetsAndRestoresDefault() {
        val iconSet = mutableStateOf(UiIconSet.MATERIAL)
        val direction = mutableStateOf(LayoutDirection.Ltr)
        val forceReflection = mutableStateOf(false)
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                MotdTheme(dynamicColor = false, uiIconSet = iconSet.value) {
                    // Keep placement fixed while changing only the painters' layout direction.
                    Row {
                        CompositionLocalProvider(LocalLayoutDirection provides direction.value) {
                            UiIcon(
                                Icons.AutoMirrored.Filled.Send,
                                null,
                                Modifier
                                    .size(32.dp)
                                    .drawWithContent {
                                        if (forceReflection.value) {
                                            scale(-1f, 1f) { this@drawWithContent.drawContent() }
                                        } else {
                                            drawContent()
                                        }
                                    }.testTag("settings_icon_set_preview_send"),
                            )
                            UiIcon(Icons.Filled.Menu, null, Modifier.size(32.dp).testTag("settings_icon_set_preview_menu"))
                        }
                    }
                }
            }
        }

        fun capture(name: String) = compose.onNodeWithTag("settings_icon_set_preview_$name", useUnmergedTree = true).captureToImage().asAndroidBitmap()
        val original = capture("send")
        for (set in listOf(UiIconSet.MATERIAL, UiIconSet.LUCIDE, UiIconSet.MATERIAL)) {
            compose.runOnIdle {
                direction.value = LayoutDirection.Ltr
                iconSet.value = set
            }
            val send = capture("send")
            val menu = capture("menu")
            // Use a native reflection of the LTR painter, not byte-reversal of a tinted capture.
            compose.runOnIdle { forceReflection.value = true }
            val expected = capture("send")
            compose.runOnIdle {
                forceReflection.value = false
                direction.value = LayoutDirection.Rtl
            }
            val mirrored = capture("send")
            assertTrue("$set directional artwork must change in RTL", !send.sameAs(mirrored))
            assertTrue("$set must match the native reflection of the LTR vector exactly", expected.sameAs(mirrored))
            assertTrue("$set non-directional artwork must not mirror", menu.sameAs(capture("menu")))
        }
        compose.runOnIdle { direction.value = LayoutDirection.Ltr }
        assertTrue("Returning to Material must not retain Lucide geometry", original.sameAs(capture("send")))
    }

    @Test
    fun genericFolderAffordanceFollowsSetButExplicitSavedMaterialArtworkDoesNot() {
        val iconSet = mutableStateOf(UiIconSet.MATERIAL)
        compose.setContent {
            MotdTheme(dynamicColor = false, uiIconSet = iconSet.value) {
                Row {
                    FolderIcon(FolderIconRef(), null, Modifier.size(48.dp).testTag("generic_folder"))
                    FolderIcon(FolderIconRef(FolderIconKind.MATERIAL, "folder"), null, Modifier.size(48.dp).testTag("explicit_folder"))
                }
            }
        }

        fun capture(tag: String) = compose.onNodeWithTag(tag, useUnmergedTree = true).captureToImage().asAndroidBitmap()
        val generic = capture("generic_folder")
        val explicit = capture("explicit_folder")
        compose.runOnIdle { iconSet.value = UiIconSet.LUCIDE }
        assertTrue(!generic.sameAs(capture("generic_folder")))
        assertTrue("Saved Material choices retain their exact pixels", explicit.sameAs(capture("explicit_folder")))
        compose.runOnIdle { iconSet.value = UiIconSet.MATERIAL }
        assertTrue(generic.sameAs(capture("generic_folder")))
        assertTrue(explicit.sameAs(capture("explicit_folder")))
    }

    @Test
    fun folderLayoutControlsInvokeCallbacks() {
        var selected: FolderDisplayMode? = null
        var showFolderChatsInAll: Boolean? = null
        setContent(
            settings = Settings(folderDisplayMode = FolderDisplayMode.TABS),
            onFolderDisplayMode = { selected = it },
            onShowFolderChatsInAll = { showFolderChatsInAll = it },
        )

        openAppearancePanel("chat_list")
        compose.onNodeWithTag("settings_folder_layout_picker").performScrollTo().performClick()
        compose.onNodeWithTag("settings_folder_layout_sheet").assertIsDisplayed()
        scrollToSheetNode("settings_folder_layout_sheet", "settings_folder_layout_tabs").performClick().assertIsSelected()
        scrollToSheetNode("settings_folder_layout_sheet", "settings_folder_preview_all_switch_row").performClick()
        scrollToSheetNode("settings_folder_layout_sheet", "settings_folder_preview").assertIsDisplayed()
        compose.onNodeWithTag("chatlist_row_-1").assertDoesNotExist()
        compose.onNodeWithTag("chatlist_folder_tab_-1").performClick()
        compose.onNodeWithTag("chatlist_row_-1").assertExists()

        assertEquals(FolderDisplayMode.TABS, selected)
        assertEquals(false, showFolderChatsInAll)
    }

    @Test
    fun inlineLayoutDisablesFolderChatsToggle() {
        setContent(settings = Settings(folderDisplayMode = FolderDisplayMode.INLINE))
        openAppearancePanel("chat_list")

        compose
            .onNodeWithTag("settings_switch_show_folder_chats_in_all_row", useUnmergedTree = true)
            .performScrollTo()
            .assertIsNotEnabled()
    }

    @Test
    fun seasonalWordmarksSearchTargetTogglesInInlineLayout() {
        val settings = mutableStateOf(Settings(folderDisplayMode = FolderDisplayMode.INLINE))
        setContent(
            settingsProvider = { settings.value },
            targetProvider = { SettingsTarget.SEASONAL_WORDMARKS },
            onSeasonalWordmarksEnabled = { settings.value = settings.value.copy(seasonalWordmarksEnabled = it) },
        )

        compose
            .onNodeWithTag("settings_target_highlight_SEASONAL_WORDMARKS", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertIsOn()
            .performClick()
            .assertIsOff()
            .performClick()
            .assertIsOn()
    }

    @Test
    fun searchTargetsScrollToReorganizedControlsAndKeepBothPreviewsLive() {
        val context = RuntimeEnvironment.getApplication()
        val entries = buildSettingsSearchEntries(emptyList(), { context.getString(it) }, { network, section -> "$network · $section" })
        val nicknameTarget = (searchSettings("sender tint", entries).single().destination as SettingsSearchDestination.Page).target
        val bubbleTarget =
            (
                searchSettings("rounded square", entries)
                    .single {
                        it.destination == SettingsSearchDestination.Page(SettingsSearchPage.APPEARANCE, SettingsTarget.BUBBLE_CORNERS)
                    }.destination as SettingsSearchDestination.Page
            ).target
        val target = mutableStateOf(nicknameTarget)
        var backgrounds: Boolean? = null
        var corners: BubbleCornerStyle? = null
        setContent(
            targetProvider = { target.value },
            onNicknameBackgroundsEnabled = { backgrounds = it },
            onBubbleCornerStyle = { corners = it },
        )

        val toggle = compose.onNodeWithTag("settings_target_highlight_NICKNAME_BACKGROUNDS", useUnmergedTree = true)
        toggle
            .assertIsDisplayed()
            .assertIsOn()
            .performClick()
            .assertIsOff()
        assertEquals(false, backgrounds)

        compose.runOnIdle { target.value = bubbleTarget }
        compose.onNodeWithTag("settings_target_highlight_BUBBLE_CORNERS").assertIsDisplayed().performClick()
        scrollToSheetNode("settings_bubble_corner_sheet", "settings_bubble_corner_square").performClick().assertIsSelected()
        assertEquals(BubbleCornerStyle.SQUARE, corners)
        dismissSheet("settings_bubble_corner_sheet")
        compose.onNodeWithTag("settings_shadow_preview_comfortable_default_square").performScrollTo().assertIsDisplayed()
        compose.runOnIdle { target.value = SettingsTarget.MESSAGE_STYLE }
        compose.onNodeWithTag("settings_target_highlight_MESSAGE_STYLE").assertIsDisplayed()
        compose.onNodeWithTag("settings_chat_preview_inline_comfortable_default_square").performScrollTo().assertIsDisplayed()

        compose.runOnIdle { target.value = nicknameTarget }
        toggle.assertIsDisplayed().assertIsOff()
    }

    @Test
    fun avatarStylePickerSelectsIrcSprites() {
        var selected: AvatarStyle? = null
        setContent(onAvatarStyle = { selected = it })
        openAppearancePanel("nicknames")

        compose.onNodeWithTag("settings_avatar_style_picker").performScrollTo().performClick()
        scrollToSheetNode("settings_avatar_style_sheet", "settings_avatar_style_irc_sprite").performClick().assertIsSelected()
        compose.onNodeWithTag("settings_avatar_style_sheet").assertIsDisplayed()
        scrollToSheetNode("settings_avatar_style_sheet", "settings_avatar_preview_irc_sprite").assertExists()

        assertEquals(AvatarStyle.IRC_SPRITE, selected)
    }

    @Test
    fun chatShadowSwitchUpdatesPreviewAndInvokesCallback() {
        var enabled: Boolean? = null
        setContent(onChatShadowsEnabled = { enabled = it })

        openAppearancePanel("messages")
        compose.onNodeWithTag("settings_chat_preview_inline_shadows_false").performScrollTo().assertIsDisplayed()
        appearanceBack()
        openAppearancePanel("bubbles")
        compose.onNodeWithTag("settings_switch_chat_shadows", useUnmergedTree = true).performScrollTo().performClick()

        assertEquals(true, enabled)
        compose.onNodeWithTag("settings_shadow_preview_shadows_true").performScrollTo().assertIsDisplayed()
        appearanceBack()
        openAppearancePanel("messages")
        compose.onNodeWithTag("settings_chat_preview_inline_shadows_true").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun nicknameBackgroundSwitchChangesDensePreviewBeforePersistenceEmits() {
        val persisted = AppearanceConfig(theme = ColorThemePreset.AYU_LIGHT, wallpaper = WallpaperSelection(ChatWallpaperPreset.NONE))
        var selected: Boolean? = null
        setContent(
            settings = Settings(layoutDensity = LayoutDensity.COMPACT, dynamicColor = false),
            appearance = persisted,
            onNicknameBackgroundsEnabled = { selected = it },
        )
        openAppearancePanel("messages")
        for (density in listOf("compact", "two_line")) {
            if (density == "two_line") {
                compose.onNodeWithTag("settings_density_picker").performScrollTo().performClick()
                scrollToSheetNode("settings_density_sheet", "settings_density_two_line").performClick()
                dismissSheet("settings_density_sheet")
            }
            val preview = compose.onNodeWithTag("settings_chat_preview_inline_${density}_default_rounded")
            val toggle = compose.onNodeWithTag("settings_switch_nickname_backgrounds_row", useUnmergedTree = true)
            val tinted =
                preview
                    .performScrollTo()
                    .assertIsDisplayed()
                    .captureToImage()
                    .asAndroidBitmap()
            appearanceBack()
            openAppearancePanel("nicknames")
            toggle
                .performScrollTo()
                .assertIsOn()
                .performClick()
                .assertIsOff()
            assertEquals(false, selected)
            assertEquals(true, persisted.nicknameBackgroundsEnabled)
            appearanceBack()
            openAppearancePanel("messages")
            val plain =
                preview
                    .performScrollTo()
                    .assertIsDisplayed()
                    .captureToImage()
                    .asAndroidBitmap()
            assertTrue("$density live preview must lose its sender wash", !tinted.sameAs(plain))
            appearanceBack()
            openAppearancePanel("nicknames")
            toggle.performScrollTo().performClick().assertIsOn()
            assertEquals(true, selected)
            appearanceBack()
            openAppearancePanel("messages")
            preview.performScrollTo().assertIsDisplayed()
            assertTrue("$density live preview must restore its sender wash", tinted.sameAs(preview.captureToImage().asAndroidBitmap()))
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h1600dp")
    fun nickMentionStyleSavesAllChoicesPreviewsImmediatelyAndReopensPersistedSelection() {
        val settings = mutableStateOf(Settings(dynamicColor = false, nickColorsEnabled = false))
        val saved = mutableListOf<NickMentionStyle>()
        setContent(
            settingsProvider = { settings.value },
            appearance = AppearanceConfig(theme = ColorThemePreset.AYU_LIGHT, wallpaper = WallpaperSelection(ChatWallpaperPreset.NONE)),
            onNickMentionStyle = saved::add,
        )
        openAppearancePanel("nicknames")
        compose.onNodeWithTag("settings_palette_picker").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithTag("settings_nick_mention_style_picker").performScrollTo().performClick()
        scrollToSheetNode("settings_nick_mention_style_sheet", "settings_nick_mention_style_bold").assertIsSelected()
        val context = RuntimeEnvironment.getApplication()
        val reply = context.getString(io.github.trevarj.motd.R.string.settings_chat_preview_reply)
        val nick = context.getString(io.github.trevarj.motd.R.string.settings_chat_preview_sender)
        var literalPreview: String? = null
        for (style in listOf(NickMentionStyle.NONE, NickMentionStyle.BOLD, NickMentionStyle.CHIP)) {
            val option = scrollToSheetNode("settings_nick_mention_style_sheet", "settings_nick_mention_style_${style.name.lowercase()}")
            val bounds = option.getUnclippedBoundsInRoot()
            assertTrue("Whole choice row must remain accessible", bounds.bottom - bounds.top >= 48.dp)
            option.performClick().assertIsSelected()
            compose.onNodeWithTag("settings_nick_mention_style_sheet").assertIsDisplayed()
            assertEquals(style, saved.last())
            assertEquals(NickMentionStyle.BOLD, settings.value.nickMentionStyle)
            scrollToSheetNode("settings_nick_mention_style_sheet", "settings_nick_mention_preview_configuration").assertExists()
            val layouts = mutableListOf<TextLayoutResult>()
            val preview =
                compose.onNode(
                    hasText(reply, substring = true) and hasAnyAncestor(hasTestTag("settings_nick_mention_preview_configuration")),
                    useUnmergedTree = true,
                )
            preview.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val text = layouts.single().layoutInput.text
            val start = text.text.indexOf(nick)
            assertTrue("The production sample must contain a known nickname", start >= 0)
            val spans = text.spanStyles.filter { it.start <= start && it.end >= start + nick.length }.map { it.item }
            assertEquals(style == NickMentionStyle.BOLD, spans.any { it.fontWeight == FontWeight.Bold })
            val output =
                java.io
                    .File(
                        System.getenv("MOTD_NICK_MENTION_PNG_DIR") ?: "build/reports/nick-mention-styles/appearance",
                    ).apply { mkdirs() }
            val image = compose.onNodeWithTag("settings_nick_mention_style_sheet_options").captureToImage().asAndroidBitmap()
            try {
                java.io.File(output, "nick_mention_${style.name.lowercase()}.png").outputStream().use {
                    assertTrue(image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it))
                }
            } finally {
                image.recycle()
            }
            if (style == NickMentionStyle.CHIP) {
                assertEquals("Production inline alternate text stays literal", requireNotNull(literalPreview), text.text)
                val paragraph = preview.captureToImage().asAndroidBitmap()
                try {
                    assertRoundedNickChip(paragraph, layouts.single(), start, start + nick.length, label = "settings CHIP preview")
                } finally {
                    paragraph.recycle()
                }
            } else {
                assertTrue("Ordinary preview styles use native text without placeholders", layouts.single().placeholderRects.isEmpty())
                literalPreview = text.text
            }
        }
        assertEquals(listOf(NickMentionStyle.NONE, NickMentionStyle.BOLD, NickMentionStyle.CHIP), saved)
        dismissSheet("settings_nick_mention_style_sheet")
        compose.onNodeWithTag("settings_palette_picker").performScrollTo().assertIsEnabled()
        compose.onNodeWithTag("settings_nick_color_overrides").performScrollTo().assertIsEnabled()
        compose.onNodeWithTag("settings_switch_nick_colors_row").performScrollTo().assertIsOff()
        compose.runOnIdle { settings.value = settings.value.copy(nickMentionStyle = saved.last()) }
        compose.onNodeWithTag("settings_nick_mention_style_picker").performScrollTo().performClick()
        scrollToSheetNode("settings_nick_mention_style_sheet", "settings_nick_mention_style_chip").assertIsSelected()
        scrollToSheetNode("settings_nick_mention_style_sheet", "settings_nick_mention_preview_configuration").assertExists()
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h1600dp")
    fun effectsMessagePreviewKeepsOpacityAndBlurIndependentAcrossLayouts() =
        withStripedMessageWallpaper { wallpaper ->
            val appearance = mutableStateOf(AppearanceConfig(theme = ColorThemePreset.AYU_LIGHT, wallpaper = wallpaper, messageBackgroundOpacityPercent = 0))
            val settings = mutableStateOf(Settings(layoutDensity = LayoutDensity.COMFORTABLE, dynamicColor = false, avatarStyle = AvatarStyle.NONE))
            val opacityCalls = mutableListOf<Int>()
            val blurCalls = mutableListOf<Int>()
            setEffectsContent(appearance, settings, onMessageOpacity = opacityCalls::add, onMessageBlur = blurCalls::add)
            val page = compose.onNodeWithTag("surface_effects_page")

            fun pixels(): android.graphics.Bitmap {
                // Keep the complete preview visible; a clipped incoming row is not a pixel baseline.
                page.performScrollToNode(hasTestTag("settings_effects_message_preview_configuration"))
                compose.onNodeWithTag("settings_effects_message_preview_configuration").performScrollTo()
                return compose
                    .onNodeWithTag("settings_effects_message_preview_incoming")
                    .assertIsDisplayed()
                    .captureToImage()
                    .asAndroidBitmap()
            }
            compose.waitUntil(10_000) {
                val image = pixels()
                var black = 0
                var white = 0
                for (x in 0 until image.width) {
                    for (y in 0 until image.height) {
                        if (image.getPixel(x, y) == android.graphics.Color.BLACK) black++
                        if (image.getPixel(x, y) == android.graphics.Color.WHITE) white++
                    }
                }
                black > image.width * image.height / 8 && white > image.width * image.height / 8
            }
            for (layout in LayoutDensity.entries) {
                compose.runOnIdle { settings.value = settings.value.copy(layoutDensity = layout) }
                val baseline = pixels()
                var medium: android.graphics.Bitmap? = null
                for (intensity in listOf(25, 75, 0)) {
                    page.performScrollToNode(hasTestTag("settings_message_background_blur"))
                    val slider = compose.onNodeWithTag("settings_message_background_blur")
                    slider.assertIsEnabled().performSemanticsAction(SemanticsActions.SetProgress) { it(intensity.toFloat()) }
                    slider.assert(SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo(intensity.toFloat(), 0f..100f, 0)))
                    val image = pixels()
                    if (intensity == 0) {
                        assertTrue("$layout Off restores exact preview pixels", baseline.sameAs(image))
                    } else {
                        assertTrue("$layout blur changes the real wallpaper preview at zero opacity", !baseline.sameAs(image))
                        if (medium != null) assertTrue("$layout blur intensities differ", !medium.sameAs(image))
                        medium = image
                    }
                    assertEquals(0, appearance.value.messageBackgroundOpacityPercent)
                    assertEquals("preview edits do not require an emitted saved value", 0, appearance.value.messageBackgroundBlur)
                }
                compose.runOnIdle { appearance.value = appearance.value.copy(messageBackgroundOpacityPercent = 100) }
                val opaque = pixels()
                for (opacity in listOf(37, 0, 100)) {
                    page.performScrollToNode(hasTestTag("settings_message_background_opacity"))
                    val slider = compose.onNodeWithTag("settings_message_background_opacity")
                    slider.performSemanticsAction(SemanticsActions.SetProgress) { it(opacity.toFloat()) }
                    assertTrue(slider.fetchSemanticsNode().boundsInRoot.height >= with(compose.density) { 48.dp.toPx() })
                    assertEquals(0, appearance.value.messageBackgroundBlur)
                    val image = pixels()
                    assertEquals("$layout opacity restores exact preview", opacity == 100, opaque.sameAs(image))
                }
                compose.runOnIdle { appearance.value = appearance.value.copy(messageBackgroundOpacityPercent = 0) }
            }
            assertEquals(List(3) { listOf(25, 75, 0) }.flatten(), blurCalls)
            assertEquals(List(3) { listOf(37, 0, 100) }.flatten(), opacityCalls)
        }

    @Test
    fun effectsSearchHighlightsMessageSliderAndSharedPreviewFollowsSelectedSurface() {
        val appearance = mutableStateOf(AppearanceConfig(messageBackgroundOpacityPercent = 37, messageBackgroundBlur = 23))
        val settings = mutableStateOf(Settings())
        setEffectsContent(appearance, settings, SettingsTarget.MESSAGE_BACKGROUND_BLUR)
        val page = compose.onNodeWithTag("surface_effects_page")
        compose.onNodeWithTag("settings_target_highlight_MESSAGE_BACKGROUND_BLUR").assertIsDisplayed()
        compose.onNodeWithTag("settings_message_background_blur").assertIsDisplayed().assert(
            SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo(23f, 0f..100f, 0)),
        )
        page.performScrollToNode(hasTestTag("surface_floating_button_select"))
        compose
            .onNodeWithTag("surface_floating_button_select")
            .assertIsNotSelected()
            .performClick()
            .assertIsSelected()
        compose.onNodeWithTag("surface_effects_preview").assertIsDisplayed()
        compose.onNode(hasText(RuntimeEnvironment.getApplication().getString(io.github.trevarj.motd.R.string.settings_surface_floating_button)) and hasAnyAncestor(hasTestTag("surface_effects_preview")), useUnmergedTree = true).assertExists()
        page.performScrollToNode(hasTestTag("surface_floating_button_blur"))
        compose.onNodeWithTag("surface_floating_button_blur").performSemanticsAction(SemanticsActions.SetProgress) { it(73f) }
        assertEquals(73, appearance.value.surfaceEffects[io.github.trevarj.motd.data.prefs.EffectSurface.FLOATING_BUTTON].blurPercent)
        assertEquals(37, appearance.value.messageBackgroundOpacityPercent)
    }

    @Test
    @Config(qualifiers = "en-w411dp-h891dp-notnight")
    fun inputEffectPreviewUsesTheComposerRoleAndFitsInkToTheReceivedOverride() {
        val appearance = mutableStateOf(AppearanceConfig(wallpaper = WallpaperSelection(preset = ChatWallpaperPreset.NONE)))
        setEffectsContent(appearance, mutableStateOf(Settings()))
        val page = compose.onNodeWithTag("surface_effects_page")
        page.performScrollToNode(hasTestTag("surface_input_bar_select"))
        val preview = compose.onNodeWithTag("surface_effects_preview")
        val scheme = motdThemeScheme(false)

        fun previewPixel(): Int {
            val image = preview.captureToImage().asAndroidBitmap()
            return image.getPixel(image.width * 3 / 4, image.height / 4)
        }

        assertEquals(scheme.surfaceContainerLow.toArgb(), previewPixel())
        compose.onNodeWithTag("surface_input_bar_select").performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(scheme.secondaryContainer.toArgb(), previewPixel())
        compose.runOnIdle {
            appearance.value = appearance.value.copy(receivedBubbleColor = ComfortableBubbleColor(ComfortableBubbleColorRole.PRIMARY))
        }
        assertEquals(scheme.primary.toArgb(), previewPixel())
        compose.runOnIdle {
            appearance.value = appearance.value.copy(receivedBubbleColor = ComfortableBubbleColor(ComfortableBubbleColorRole.CUSTOM, Color.Black.toArgb()))
        }
        assertEquals(Color.Black.toArgb(), previewPixel())
        val label = RuntimeEnvironment.getApplication().getString(io.github.trevarj.motd.R.string.settings_surface_input_bar)
        assertTrue(contrastRatio(inkOf(label, "surface_effects_preview"), Color.Black) >= MESSAGE_TEXT_CONTRAST)
        page.performScrollToNode(hasTestTag("surface_input_bar_opacity"))
        compose.onNodeWithTag("surface_input_bar_opacity").performSemanticsAction(SemanticsActions.SetProgress) { it(0f) }
        assertEquals(scheme.surface.toArgb(), previewPixel())
        assertTrue(contrastRatio(inkOf(label, "surface_effects_preview"), scheme.background) >= MESSAGE_TEXT_CONTRAST)
    }

    @Test
    fun groupedEffectsSlidersKeepTheirSurfaceIdentityForAccessibility() {
        setEffectsContent(mutableStateOf(AppearanceConfig()), mutableStateOf(Settings()))
        val page = compose.onNodeWithTag("surface_effects_page")
        val resources = RuntimeEnvironment.getApplication().resources
        for (surface in io.github.trevarj.motd.data.prefs.EffectSurface.entries) {
            val surfaceTitle = resources.getString(surfaceEffectTitle(surface))
            for (effect in listOf("opacity", "blur")) {
                val tag = "surface_${surface.name.lowercase()}_$effect"
                page.performScrollToNode(hasTestTag(tag))
                compose.onNodeWithTag(tag).assert(
                    SemanticsMatcher("slider identifies $surface independently of its group header") {
                        it.config[SemanticsProperties.ContentDescription].any { label -> label.contains(surfaceTitle) }
                    },
                )
            }
        }
    }

    @Test
    fun effectsSearchRestoresScrolledSurfaceAndSelectedPreview() {
        val appearance = mutableStateOf(AppearanceConfig(messageBackgroundOpacityPercent = 37))
        val restoration = StateRestorationTester(compose)
        setEffectsContent(
            appearance,
            mutableStateOf(Settings()),
            SettingsTarget.MESSAGE_BACKGROUND_OPACITY,
            setContent = restoration::setContent,
        )
        compose.onNodeWithTag("settings_message_background_opacity").assertIsDisplayed()
        val page = compose.onNodeWithTag("surface_effects_page")
        page.performScrollToNode(hasTestTag("surface_floating_button_select"))
        compose.onNodeWithTag("surface_floating_button_select").performClick()
        page.performScrollToNode(hasTestTag("surface_floating_button_blur"))
        val slider = compose.onNodeWithTag("surface_floating_button_blur")
        slider.performSemanticsAction(SemanticsActions.SetProgress) { it(73f) }
        val position =
            slider
                .assertIsDisplayed()
                .fetchSemanticsNode()
                .boundsInRoot.top
        restoration.emulateSavedInstanceStateRestore()
        assertEquals(
            position,
            slider
                .assertIsDisplayed()
                .fetchSemanticsNode()
                .boundsInRoot.top,
            1f,
        )
        slider.assert(SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo(73f, 0f..100f, 0)))
        compose.onNodeWithTag("surface_effects_preview").assertIsDisplayed()
        compose
            .onNode(
                hasText(RuntimeEnvironment.getApplication().getString(io.github.trevarj.motd.R.string.settings_surface_floating_button)) and
                    hasAnyAncestor(hasTestTag("surface_effects_preview")),
                useUnmergedTree = true,
            ).assertIsDisplayed()
        assertEquals(37, appearance.value.messageBackgroundOpacityPercent)
    }

    @Test
    fun surfaceEffectsOpenFromDirectoryInsteadOfDensitySheet() {
        val target = mutableStateOf<SettingsTarget?>(null)
        val opened = mutableListOf<SettingsTarget?>()
        setContent(targetProvider = { target.value }, onOpenSurfaceEffects = { opened.add(it) })
        openAppearancePanel("messages")
        compose.onNodeWithTag("settings_density_picker").performScrollTo().performClick()
        compose.onNodeWithTag("settings_message_background_opacity").assertDoesNotExist()
        compose.onNodeWithTag("settings_message_background_blur").assertDoesNotExist()
        dismissSheet("settings_density_sheet")
        compose.onNodeWithTag("settings_surface_effects").assertDoesNotExist()
        appearanceBack()
        compose
            .onNodeWithTag("settings_surface_effects")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        assertEquals(listOf<SettingsTarget?>(null), opened)

        compose.runOnIdle { target.value = SettingsTarget.MESSAGE_BACKGROUND_OPACITY }
        compose.runOnIdle { assertEquals(listOf(null, SettingsTarget.MESSAGE_BACKGROUND_OPACITY), opened) }
    }

    @Test
    fun wallpaperSearchHighlightsTheDirectPickerAndBackExitsAppearance() {
        var exits = 0
        setContent(targetProvider = { SettingsTarget.WALLPAPER }, onBack = { exits++ })
        val focused = hasTestTag("settings_target_highlight_WALLPAPER")
        compose
            .onNode(hasTestTag("settings_wallpaper_picker") and hasAnyAncestor(focused), useUnmergedTree = true)
            .assertIsDisplayed()
            .performClick()
        compose.onNodeWithTag("settings_wallpaper_sheet").assertIsDisplayed()
        compose.onNodeWithTag("settings_wallpaper_list").performScrollToNode(hasTestTag("settings_wallpaper_done"))
        compose.onNodeWithTag("settings_wallpaper_done").performClick()
        appearanceBack()
        assertEquals(1, exits)
    }

    @Test
    fun directoryPanelBackStaysInAppearanceButSearchTargetBackExits() {
        val target = mutableStateOf<SettingsTarget?>(null)
        val restoration = StateRestorationTester(compose)
        var exits = 0
        setContent(
            targetProvider = { target.value },
            onBack = { exits++ },
            setContent = restoration::setContent,
        )
        openAppearancePanel("text")
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithTag("settings_font_picker").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("settings_target_highlight_APP_FONT").assertDoesNotExist()
        appearanceBack()
        compose.onNodeWithTag("appearance_settings_text").assertIsDisplayed()
        compose.onNodeWithTag("settings_font_picker").assertDoesNotExist()
        assertEquals(0, exits)

        compose.runOnIdle { target.value = SettingsTarget.APP_FONT }
        compose.onNodeWithTag("appearance_settings_text").assertDoesNotExist()
        compose.onNodeWithTag("settings_target_highlight_APP_FONT").assertIsDisplayed().performClick()
        compose.onNodeWithTag("settings_font_sheet").assertIsDisplayed()
        dismissSheet("settings_font_sheet")
        appearanceBack()
        assertEquals(1, exits)
    }

    private fun setEffectsContent(
        appearance: androidx.compose.runtime.MutableState<AppearanceConfig>,
        settings: androidx.compose.runtime.MutableState<Settings>,
        target: SettingsTarget? = null,
        onMessageOpacity: (Int) -> Unit = { appearance.value = appearance.value.copy(messageBackgroundOpacityPercent = it) },
        onMessageBlur: (Int) -> Unit = { appearance.value = appearance.value.copy(messageBackgroundBlur = it) },
        setContent: (@Composable () -> Unit) -> Unit = { compose.setContent(it) },
    ) {
        setContent {
            MotdTheme(dynamicColor = false) {
                SurfaceEffectsSettingsContent(
                    appearance.value,
                    settings.value,
                    {},
                    { appearance.value = appearance.value.copy(surfaceEffects = appearance.value.surfaceEffects.copy(enabled = it)) },
                    { appearance.value = appearance.value.copy(linkGlobalOpacity = it) },
                    { appearance.value = appearance.value.copy(linkGlobalBlur = it) },
                    onMessageOpacity,
                    onMessageBlur,
                    { surface, value ->
                        val effects = appearance.value.surfaceEffects
                        appearance.value = appearance.value.copy(surfaceEffects = effects.copy(surfaces = effects.surfaces + (surface to effects[surface].copy(opacityPercent = value))))
                    },
                    { surface, value ->
                        val effects = appearance.value.surfaceEffects
                        appearance.value = appearance.value.copy(surfaceEffects = effects.copy(surfaces = effects.surfaces + (surface to effects[surface].copy(blurPercent = value))))
                    },
                    target,
                )
            }
        }
    }

    @Test
    fun themeTextColorSwitchUpdatesOrdinaryTextAndMessagePreviewLive() {
        val appearance = mutableStateOf(AppearanceConfig(theme = ColorThemePreset.GRUVBOX_DARK, adjustPaletteReadability = true))
        var selected: Boolean? = null
        setContent(
            appearanceProvider = { appearance.value },
            onUseThemeTextColors = {
                selected = it
                appearance.value = appearance.value.copy(useThemeTextColors = it)
            },
        )
        val preview = compose.onNodeWithTag("settings_chat_preview_inline_comfortable_default_rounded")
        val body = "See you in the channel!"
        openAppearancePanel("messages")
        preview.performScrollTo().assertIsDisplayed()
        val static = requireNotNull(fixedThemeScheme(ColorThemePreset.GRUVBOX_DARK, adjustPaletteReadability = true))
        val staticBody = inkOf(body, "settings_chat_preview_inline_configuration")
        assertEquals(ensureContrast(Color(0xFFF5F5F5), listOf(static.secondaryContainer), MESSAGE_TEXT_CONTRAST), staticBody)
        appearanceBack()
        openAppearancePanel("theme")

        compose
            .onNodeWithTag("settings_switch_theme_text_colors_row", useUnmergedTree = true)
            .performScrollTo()
            .assertIsOff()
            .performClick()
        compose.onNodeWithTag("settings_switch_theme_text_colors_row", useUnmergedTree = true).assertIsOn()
        assertEquals(true, selected)
        val themed = requireNotNull(fixedThemeScheme(ColorThemePreset.GRUVBOX_DARK, useThemeTextColors = true, adjustPaletteReadability = true))
        assertEquals(themed.onSurface, themeTitleInk())
        appearanceBack()
        openAppearancePanel("messages")
        preview.performScrollTo().assertIsDisplayed()
        assertEquals(ensureContrast(themed.onBackground, listOf(themed.secondaryContainer), MESSAGE_TEXT_CONTRAST), inkOf(body, "settings_chat_preview_inline_configuration"))
        appearanceBack()
        openAppearancePanel("theme")

        compose
            .onNodeWithTag("settings_switch_theme_text_colors_row", useUnmergedTree = true)
            .performScrollTo()
            .performClick()
            .assertIsOff()
        assertEquals(false, selected)
        appearanceBack()
        openAppearancePanel("messages")
        preview.performScrollTo().assertIsDisplayed()
        assertEquals(staticBody, inkOf(body, "settings_chat_preview_inline_configuration"))
    }

    @Test
    fun readabilitySwitchChangesRootAndContainedPreviewWithoutOverwritingTextChoice() {
        val appearance = mutableStateOf(AppearanceConfig(theme = ColorThemePreset.GRUVBOX_DARK))
        setContent(
            appearanceProvider = { appearance.value },
            onAdjustPaletteReadability = { appearance.value = appearance.value.copy(adjustPaletteReadability = it) },
            onUseThemeTextColors = { appearance.value = appearance.value.copy(useThemeTextColors = it) },
        )
        openAppearancePanel("theme")
        val adjustment = compose.onNodeWithTag("settings_switch_adjust_palette_readability_row", useUnmergedTree = true)
        val text = compose.onNodeWithTag("settings_switch_theme_text_colors_row", useUnmergedTree = true)
        adjustment.performScrollTo().assertIsOff()
        text.performScrollTo().assertIsEnabled().assertIsOff()
        text.performClick().assertIsOn()
        assertFalse(appearance.value.adjustPaletteReadability)
        assertTrue(appearance.value.useThemeTextColors)
        val themeInk = requireNotNull(fixedThemeScheme(ColorThemePreset.GRUVBOX_DARK, useThemeTextColors = true))
        assertEquals(themeInk.onSurface, themeTitleInk())
        text.performClick().assertIsOff()
        val authored = requireNotNull(fixedThemeScheme(ColorThemePreset.GRUVBOX_DARK))
        assertEquals(authored.onSurface, themeTitleInk())
        appearanceBack()
        openAppearancePanel("messages")
        val preview = compose.onNodeWithTag("settings_chat_preview_inline_comfortable_default_rounded")
        val before = preview.performScrollTo().captureToImage().asAndroidBitmap()
        appearanceBack()
        openAppearancePanel("theme")
        adjustment.performScrollTo().performClick().assertIsOn()
        text.performScrollTo().assertIsEnabled().assertIsOff()
        val fitted = requireNotNull(fixedThemeScheme(ColorThemePreset.GRUVBOX_DARK, adjustPaletteReadability = true))
        assertEquals(fitted.onSurface, themeTitleInk())
        appearanceBack()
        openAppearancePanel("messages")
        val after = preview.performScrollTo().captureToImage().asAndroidBitmap()
        assertFalse(before.sameAs(after))
        for ((name, image) in listOf("authored" to before, "adjusted" to after)) {
            val file = java.io.File("build/reports/palettes/appearance-$name.png").apply { parentFile!!.mkdirs() }
            file.outputStream().use { image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
        appearanceBack()
        openAppearancePanel("theme")
        text.performScrollTo().performClick().assertIsOn()
        adjustment.performScrollTo().performClick().assertIsOff()
        text.performScrollTo().assertIsEnabled().assertIsOn()
        assertEquals(true, appearance.value.useThemeTextColors)
        assertEquals(themeInk.onSurface, themeTitleInk())
        text.performClick().assertIsOff()
        assertFalse(appearance.value.adjustPaletteReadability)
        assertFalse(appearance.value.useThemeTextColors)
        assertEquals(authored.onSurface, themeTitleInk())
        adjustment.performScrollTo().performClick()
        text.performScrollTo().assertIsEnabled().assertIsOff()
    }

    @Test
    fun colorModeRetainsPaletteBeforePersistenceEmits() {
        val selected = mutableListOf<PaletteSelection>()
        val light = PaletteChoice(ColorThemePreset.AYU_DARK)
        val dark = PaletteChoice(ColorThemePreset.MONOKAI)
        setContent(
            appearance = AppearanceConfig(lightPalette = light, darkPalette = dark, paletteMode = PaletteMode.DARK),
            onSelectPalette = selected::add,
        )
        openAppearancePanel("theme")
        compose.onNodeWithTag("settings_color_mode_light").performScrollTo().performClick()
        assertEquals(PaletteSelection(light, dark, PaletteMode.LIGHT), selected.single())
        compose.onNodeWithTag("settings_color_mode_light").assertIsSelected()
        compose.onNodeWithTag("settings_color_mode_system").performScrollTo().performClick()
        assertEquals(PaletteSelection(light, dark, PaletteMode.SYSTEM), selected.last())
        compose.onNodeWithTag("settings_color_mode_system").assertIsSelected()
    }

    @Test
    fun paletteNavigationLeavesAppearanceControlsAvailable() {
        var opened = false
        setContent(onOpenPalettes = { opened = true })
        openAppearancePanel("theme")
        compose.onNodeWithTag("settings_palette_hub").performScrollTo().performClick()
        assertTrue(opened)
        appearanceBack()
        openAppearancePanel("nicknames")
        compose.onNodeWithTag("settings_avatar_style_picker").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun mixedPaletteSlotsKeepAllColorModesAvailable() {
        val light = PaletteChoice(ColorThemePreset.AYU_DARK)
        val dark = PaletteChoice(ColorThemePreset.MONOKAI)
        val selected = mutableListOf<PaletteSelection>()
        setContent(
            appearance = AppearanceConfig(lightPalette = light, darkPalette = dark, paletteMode = PaletteMode.DARK),
            onSelectPalette = selected::add,
        )
        openAppearancePanel("theme")
        for (mode in listOf(PaletteMode.SYSTEM, PaletteMode.LIGHT, PaletteMode.DARK)) {
            compose
                .onNodeWithTag("settings_color_mode_${mode.name.lowercase()}")
                .performScrollTo()
                .assertIsEnabled()
                .performClick()
                .assertIsSelected()
            assertEquals(PaletteSelection(light, dark, mode), selected.last())
        }
    }

    @Test
    fun compactBracketsUpdatePreviewAndSurviveOtherLayouts() {
        val writes = mutableListOf<CompactNickBrackets>()
        setContent(
            settings = Settings(layoutDensity = LayoutDensity.COMPACT),
            onCompactNickBrackets = writes::add,
        )
        openAppearancePanel("messages")
        compose.onNodeWithTag("settings_density_picker").performScrollTo().performClick()
        scrollToSheetNode("settings_density_sheet", "settings_compact_nick_brackets_angle").assertIsSelected()
        CompactNickBrackets.entries.forEach { brackets ->
            val row = scrollToSheetNode("settings_density_sheet", "settings_compact_nick_brackets_${brackets.name.lowercase()}")
            row.assertIsEnabled().performClick().assertIsSelected()
            if (brackets == CompactNickBrackets.NONE) {
                compose.onNode(hasTestTag("settings_compact_nick_brackets_none") and hasText("None")).assertExists()
            }
            val bounds = row.getUnclippedBoundsInRoot()
            assertTrue(bounds.bottom - bounds.top >= 48.dp)
            scrollToSheetNode("settings_density_sheet", "settings_chat_preview_sheet_configuration")
            compose
                .onNode(
                    hasAnyAncestor(hasTestTag("settings_chat_preview_sheet_incoming")) and
                        hasText(
                            if (brackets == CompactNickBrackets.NONE) "Alex:" else "${brackets.opening}Alex${brackets.closing}",
                            substring = true,
                        ),
                    useUnmergedTree = true,
                ).assertExists()
        }
        assertEquals(CompactNickBrackets.entries, writes)
        scrollToSheetNode("settings_density_sheet", "settings_density_two_line").performClick()
        compose.onNodeWithTag("settings_compact_nick_brackets_none").assertDoesNotExist()
        scrollToSheetNode("settings_density_sheet", "settings_density_comfortable").performClick()
        compose.onNodeWithTag("settings_compact_nick_brackets_none").assertDoesNotExist()
        scrollToSheetNode("settings_density_sheet", "settings_density_compact").performClick()
        scrollToSheetNode("settings_density_sheet", "settings_compact_nick_brackets_none").assertIsSelected()
        compose.onNodeWithTag("settings_density_sheet").assertIsDisplayed()
    }

    @Test
    fun twoLineMessageBordersDefaultOnAndRetainTheSavedChoiceAcrossLayouts() {
        val settings = mutableStateOf(Settings(layoutDensity = LayoutDensity.COMFORTABLE))
        val appearance = mutableStateOf(AppearanceConfig())
        setContent(
            settingsProvider = { settings.value },
            appearanceProvider = { appearance.value },
            onLayoutDensity = { settings.value = settings.value.copy(layoutDensity = it) },
            onTwoLineMessageBorders = { appearance.value = appearance.value.copy(twoLineMessageBorders = it) },
        )
        openAppearancePanel("messages")
        val picker = compose.onNodeWithTag("settings_density_picker")
        val sheet = "settings_density_sheet"
        val switchRow = "settings_two_line_message_borders_row"

        picker.performScrollTo().performClick()
        scrollToSheetNode(sheet, switchRow).assertIsOn().performClick().assertIsOff()
        compose.runOnIdle {
            assertEquals(LayoutDensity.COMFORTABLE, settings.value.layoutDensity)
            assertFalse(appearance.value.twoLineMessageBorders)
        }

        scrollToSheetNode(sheet, "settings_density_compact").performClick()
        scrollToSheetNode(sheet, switchRow).assertIsOff()
        dismissSheet(sheet)
        picker.performScrollTo().performClick()
        scrollToSheetNode(sheet, "settings_density_two_line").performClick()
        scrollToSheetNode(sheet, switchRow).assertIsOff()
    }

    @Test
    fun chatLayoutPreviewUpdatesWhileEachChoiceSheetRemainsOpen() {
        var selectedDensity: LayoutDensity? = null
        var selectedSpacing: MessageSpacing? = null
        var selectedCorners: BubbleCornerStyle? = null
        setContent(
            onLayoutDensity = { selectedDensity = it },
            onMessageSpacing = { selectedSpacing = it },
            onBubbleCornerStyle = { selectedCorners = it },
        )

        openAppearancePanel("messages")
        compose.onNodeWithTag("settings_density_picker").performScrollTo().performClick()
        scrollToSheetNode("settings_density_sheet", "settings_density_compact").performClick()
        compose.onNodeWithTag("settings_density_sheet").assertIsDisplayed()
        scrollToSheetNode("settings_density_sheet", "settings_chat_preview_sheet_compact_default_rounded").assertIsDisplayed()
        assertEquals(LayoutDensity.COMPACT, selectedDensity)
        dismissSheet("settings_density_sheet")

        compose.onNodeWithTag("settings_message_spacing_picker").performScrollTo().performClick()
        scrollToSheetNode("settings_message_spacing_sheet", "settings_message_spacing_relaxed").performClick()
        compose.onNodeWithTag("settings_message_spacing_sheet").assertIsDisplayed()
        scrollToSheetNode("settings_message_spacing_sheet", "settings_chat_preview_sheet_compact_relaxed_rounded").assertIsDisplayed()
        assertEquals(MessageSpacing.RELAXED, selectedSpacing)
        dismissSheet("settings_message_spacing_sheet")

        appearanceBack()
        openAppearancePanel("bubbles")
        compose.onNodeWithTag("settings_bubble_corner_picker").performScrollTo().performClick()
        scrollToSheetNode("settings_bubble_corner_sheet", "settings_bubble_corner_square").performClick()
        compose.onNodeWithTag("settings_bubble_corner_sheet").assertIsDisplayed()
        scrollToSheetNode("settings_bubble_corner_sheet", "settings_chat_preview_sheet_comfortable_relaxed_square").assertIsDisplayed()
        assertEquals(BubbleCornerStyle.SQUARE, selectedCorners)
    }

    @Test
    fun eventPillSheetPreviewsTheChosenStyle() {
        var selected: EventPillStyle? = null
        setContent(settings = Settings(layoutDensity = LayoutDensity.COMPACT), onEventPillStyle = { selected = it })
        openAppearancePanel("messages")
        compose.onNodeWithTag("settings_event_pill_style_picker").performScrollTo().performClick()
        val sheet = "settings_event_pill_style_sheet"
        scrollToSheetNode(sheet, "settings_event_pill_style_small_capsule").assertIsSelected()
        scrollToSheetNode(sheet, "settings_event_pill_style_match_layout").performClick().assertIsSelected()
        assertEquals(EventPillStyle.MATCH_LAYOUT, selected)
        scrollToSheetNode(sheet, "settings_event_pill_preview_configuration")
        val single = compose.onNodeWithTag("chat_presence_single", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val group = compose.onNodeWithTag("chat_presence_group", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertEquals(single.left, group.left, 1f)
        assertEquals(with(compose.density) { 22.dp.toPx() }, single.height, 1f)
        assertEquals(with(compose.density) { 26.dp.toPx() }, group.height, 1f)
    }

    @Test
    fun twoLinePreviewKeepsCardsWhenChangingTheOtherLayoutsPills() {
        setContent(settings = Settings(layoutDensity = LayoutDensity.TWO_LINE))
        openAppearancePanel("messages")
        compose.onNodeWithTag("settings_event_pill_style_picker").performScrollTo().performClick()
        val sheet = "settings_event_pill_style_sheet"
        val preview = "settings_event_pill_preview_configuration"
        val single = "chat_presence_single_card"
        val group = "chat_presence_group_card"

        fun width(tag: String) =
            compose
                .onNodeWithTag(tag, useUnmergedTree = true)
                .assertIsDisplayed()
                .fetchSemanticsNode()
                .boundsInRoot.width

        scrollToSheetNode(sheet, preview)
        val initialWidth = width(single)
        assertEquals(initialWidth, width(group), 1f)
        scrollToSheetNode(sheet, "settings_event_pill_style_match_layout").performClick().assertIsSelected()
        scrollToSheetNode(sheet, preview)
        assertEquals(initialWidth, width(single), 1f)
        assertEquals(initialWidth, width(group), 1f)
    }

    @Test
    fun composerStyleSelectionUpdatesLivePreviewWithoutDismissingSheet() {
        val persistedAppearance = mutableStateOf(AppearanceConfig())
        var selected: ComposerStyle? = null
        setContent(
            settings = Settings(showComposerEmoji = false),
            appearanceProvider = { persistedAppearance.value },
            onComposerStyle = { selected = it },
        )

        openAppearancePanel("messages")
        compose.onNodeWithTag("settings_composer_style_picker").performScrollTo().performClick()
        scrollToSheetNode("settings_composer_style_sheet", "settings_composer_style_compact").performClick().assertIsSelected()
        compose.onNodeWithTag("settings_composer_style_sheet").assertIsDisplayed()
        scrollToSheetNode("settings_composer_style_sheet", "settings_composer_preview_sheet")
        val preview = compose.onNodeWithTag("settings_composer_preview_sheet")
        preview.performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("chat_composer_self_nick", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("alex", useUnmergedTree = true).assertIsDisplayed()
        val tools = compose.onNodeWithTag("chat_composer_tools")
        tools.assertIsDisplayed()
        val toolsBounds = tools.fetchSemanticsNode().boundsInRoot
        val pillBounds = compose.onNodeWithTag("chat_composer_pill", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue("Compact tools must fit inside the painted pill", toolsBounds.left >= pillBounds.left && toolsBounds.right <= pillBounds.right)
        assertTrue(toolsBounds.top >= pillBounds.top && toolsBounds.bottom <= pillBounds.bottom)
        compose.onNodeWithTag("chat_composer_send").assertIsNotEnabled()
        compose.onNodeWithTag("chat_composer_attachment").assertDoesNotExist()
        compose.onNodeWithTag("chat_composer_ai").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(ComposerStyle.COMPACT, selected)
            assertEquals(ComposerStyle.COMFORTABLE, persistedAppearance.value.composerStyle)
        }

        val field = compose.onNodeWithTag("chat_composer_field")
        field.performTextReplacement("hello")
        field.performSemanticsAction(SemanticsActions.SetSelection) { it(0, 5, false) }
        val collapsedPreviewHeight =
            compose
                .onNodeWithTag("chat_composer_pill")
                .fetchSemanticsNode()
                .boundsInRoot.height
        tools.performClick().assertIsSelected()
        compose.onNodeWithTag("chat_composer_format_toolbar").assertIsDisplayed()
        assertTrue(
            "The real preview uses native single-row scrolling",
            compose
                .onNodeWithTag("chat_composer_format_toolbar")
                .fetchSemanticsNode()
                .config
                .contains(SemanticsActions.ScrollBy),
        )
        compose.onNodeWithTag("chat_composer_overflow").assertDoesNotExist()
        val expandedPreviewPill = compose.onNodeWithTag("chat_composer_pill").fetchSemanticsNode().boundsInRoot
        val expandedPreviewTools = compose.onNodeWithTag("chat_composer_format_toolbar").fetchSemanticsNode().boundsInRoot
        assertEquals("The preview editor stays the same size", collapsedPreviewHeight, expandedPreviewPill.height, 0.5f)
        val ribbon = compose.onNodeWithTag("chat_composer_tools_ribbon").fetchSemanticsNode().boundsInRoot
        assertEquals(4 * compose.density.density, ribbon.left - expandedPreviewPill.left, 1f)
        assertTrue("Preview tools are above the editor", expandedPreviewTools.bottom < expandedPreviewPill.top)
        compose.onNodeWithTag("chat_composer_emoji").assertDoesNotExist()
        compose
            .onNodeWithTag("chat_format_bold")
            .performScrollTo()
            .assertIsEnabled()
            .performTouchInput { click() }
            .assertIsSelected()
        field.assertTextEquals("hello")
        compose.onNodeWithTag("chat_composer_format_expand").assertDoesNotExist()
        field.performTextReplacement("hello" + "\nmore".repeat(7))
        compose
            .onNodeWithTag("chat_composer_format_expand")
            .performScrollTo()
            .performClick()
            .assertIsSelected()
        compose.onNodeWithTag("settings_composer_style_sheet").assertIsDisplayed()
        compose.onNodeWithTag("chat_composer_format_expand").performClick().assertIsNotSelected()
        field.performTextReplacement("hello")
        field.performSemanticsAction(SemanticsActions.SetSelection) { it(0, 5, false) }
        compose.onNodeWithTag("chat_format_markdown").performScrollTo().assertIsEnabled()
        tools.performClick()
        compose.onNodeWithTag("chat_composer_format_toolbar").assertDoesNotExist()
        assertEquals(
            collapsedPreviewHeight,
            compose
                .onNodeWithTag("chat_composer_pill")
                .fetchSemanticsNode()
                .boundsInRoot.height,
            0.5f,
        )

        scrollToSheetNode("settings_composer_style_sheet", "settings_composer_style_large").performClick().assertIsSelected()
        compose.onNodeWithTag("settings_composer_style_sheet").assertIsDisplayed()
        scrollToSheetNode("settings_composer_style_sheet", "settings_composer_preview_sheet")
        preview.performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("chat_composer_format_toolbar").assertIsDisplayed()
        compose.onNodeWithTag("chat_composer_tools").assertDoesNotExist()
        compose.onNodeWithTag("chat_composer_self_nick", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("chat_format_bold").performScrollTo().assertIsSelected()
        field.assertTextEquals("hello")
        compose.runOnIdle {
            assertEquals(ComposerStyle.LARGE, selected)
            persistedAppearance.value = persistedAppearance.value.copy(composerStyle = requireNotNull(selected))
        }
        compose.onNodeWithTag("chat_composer_format_toolbar").assertIsDisplayed()
        compose.onNodeWithTag("chat_composer_tools").assertDoesNotExist()
        field.assertTextEquals("hello")
        scrollToSheetNode("settings_composer_style_sheet", "settings_composer_style_large").assertIsSelected()
        compose.onNodeWithTag("settings_composer_style_sheet").assertIsDisplayed()
        dismissSheet("settings_composer_style_sheet")
        compose.runOnIdle { assertEquals(ComposerStyle.LARGE, persistedAppearance.value.composerStyle) }
    }

    @Test
    fun chatPreviewAppliesMessageAppearanceConfiguration() {
        val expectedTime = previewTimeText()
        setContent(
            settings = Settings(avatarStyle = AvatarStyle.NONE, nickColorsEnabled = false),
            appearance =
                AppearanceConfig(
                    conversationFontScalePercent = 140,
                    fontChoice = FontChoice.MONOSPACE,
                    showTimestamps = false,
                    timeFormat = TimeFormat.H24,
                    messageSpacing = MessageSpacing.RELAXED,
                    bubbleCornerStyle = BubbleCornerStyle.SQUARE,
                    chatShadowsEnabled = false,
                    wallpaper = WallpaperSelection(ChatWallpaperPreset.NONE),
                ),
        )

        openAppearancePanel("messages")
        compose.onNodeWithTag("settings_chat_preview_inline_comfortable_relaxed_square").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("settings_chat_preview_inline_wallpaper_none_50").assertExists()
        compose.onNodeWithTag("settings_chat_preview_inline_timestamps_false_h24").assertExists()
        compose.onNodeWithTag("settings_chat_preview_inline_shadows_false").assertExists()
        compose.onNodeWithTag("chat_sender_avatar", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithText(expectedTime, useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun bubbleColorPickerUpdatesSentAndReceivedColorsAndKeepsCustomDraftUntilApply() {
        val colors =
            PaletteColors(
                primary = "#CC8844",
                secondary = "#4080CC",
                tertiary = "#996633",
                background = "#101010",
                surface = "#202020",
                surfaceContainer = "#303030",
                onBackground = "#FFFFFF",
                onSurface = "#FFFFFF",
                onSurfaceVariant = "#CCCCCC",
                outlineVariant = "#888888",
            )
        val palette = PaletteDocument("bubble-colors", "Bubble colors", 1, dark = colors)
        setContent(
            appearance =
                AppearanceConfig(
                    paletteMode = PaletteMode.DARK,
                    darkPalette = PaletteChoice(installedId = palette.id),
                    customPalettes = listOf(InstalledPalette(palette)),
                ),
        )

        openAppearancePanel("bubbles")
        compose.onNodeWithTag("settings_bubble_color_picker").performScrollTo().performClick()
        compose.onNodeWithTag("settings_bubble_color_sheet").assertIsDisplayed()
        val preview = compose.onNodeWithTag("settings_bubble_color_composer_preview").performScrollTo().assertIsDisplayed()
        val plus = compose.onNodeWithTag("chat_composer_tools")
        plus.performTouchInput { click() }
        preview.performScrollTo()
        val tools = compose.onNodeWithTag("chat_composer_format_toolbar").assertIsDisplayed().getUnclippedBoundsInRoot()
        val frame = preview.getUnclippedBoundsInRoot()
        assertTrue(tools.top >= frame.top && tools.bottom <= frame.bottom)
        plus.performTouchInput { click() }
        compose.onNodeWithTag("chat_composer_format_toolbar").assertDoesNotExist()
        compose.onNodeWithTag("settings_bubble_color_primary").performScrollTo().performClick()
        compose.onNodeWithTag("settings_bubble_color_primary").assertIsSelected()
        compose
            .onNodeWithTag("settings_bubble_color_received")
            .performScrollTo()
            .performClick()
            .assertIsSelected()
        compose.onNodeWithTag("settings_bubble_color_tertiary_container").performScrollTo().performClick()
        compose.onNodeWithTag("settings_bubble_color_tertiary_container").assertIsSelected()
        compose.onNodeWithTag("settings_bubble_color_custom").performScrollTo().performClick()
        compose.onNodeWithTag("settings_bubble_color_hex").performScrollTo().performTextReplacement("#bad")
        compose.onNodeWithTag("settings_bubble_color_apply").assertIsNotEnabled()
        compose.onNodeWithTag("settings_bubble_color_cancel").performClick()
        compose.onNodeWithTag("settings_bubble_color_custom").performScrollTo().performClick()
        compose
            .onNodeWithTag("theme_color_4080CC")
            .performScrollTo()
            .performClick()
            .assertIsSelected()
        compose.onNodeWithTag("settings_bubble_color_hex").performScrollTo().assertTextContains("#4080CC")
        compose.onNodeWithTag("settings_bubble_color_brightness").assert(
            SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo(0.8f, 0f..1f)),
        )
        compose.onNodeWithTag("settings_bubble_color_tertiary_container").assertIsSelected()
        compose.onNodeWithTag("settings_bubble_color_apply").performClick()
        compose.onNodeWithTag("settings_bubble_color_custom").performScrollTo().assertIsSelected()
        assertEquals(0xFF4080CC.toInt(), swatchPixel("settings_bubble_color_received_swatch"))
        assertEquals(0xFFCC8844.toInt(), swatchPixel("settings_bubble_color_sent_swatch"))
    }

    @Test
    fun bubbleColorPickerShowsLiveSentReceivedAndOptionSwatches() {
        setContent(appearance = AppearanceConfig(theme = ColorThemePreset.GRUVBOX_DARK))
        val scheme = requireNotNull(fixedThemeScheme(ColorThemePreset.GRUVBOX_DARK))

        openAppearancePanel("bubbles")
        compose.onNodeWithTag("settings_bubble_color_picker").performScrollTo().performClick()
        assertRoundedSelectedTarget("settings_bubble_color_sent", scheme.secondaryContainer.toArgb())
        val sentDefault = swatchPixel("settings_bubble_color_sent_swatch")
        assertEquals(scheme.secondaryContainer.toArgb(), swatchPixel("settings_bubble_color_received_swatch"))
        assertTrue("Default sent and received fills remain distinguishable", sentDefault != swatchPixel("settings_bubble_color_received_swatch"))
        assertEquals(scheme.primary.toArgb(), swatchPixel("settings_bubble_color_primary_swatch"))

        compose.onNodeWithTag("settings_bubble_color_primary").performScrollTo().performClick()
        assertEquals(scheme.primary.toArgb(), swatchPixel("settings_bubble_color_sent_swatch"))

        compose
            .onNodeWithTag("settings_bubble_color_received")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick) { it() }
        assertRoundedSelectedTarget("settings_bubble_color_received", scheme.secondaryContainer.toArgb())
        assertEquals(scheme.secondaryContainer.toArgb(), swatchPixel("settings_bubble_color_default_swatch"))
        compose
            .onNodeWithTag("settings_bubble_color_custom")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick) { it() }
        compose.onNodeWithTag("settings_bubble_color_hex").performScrollTo().performTextReplacement("#12AB34")
        compose.onNodeWithTag("settings_bubble_color_apply").performClick()

        val custom = Color(0xFF12AB34).toArgb()
        assertEquals(custom, swatchPixel("settings_bubble_color_received_swatch"))
        assertEquals(custom, swatchPixel("settings_bubble_color_custom_swatch"))
        assertEquals(scheme.primary.toArgb(), swatchPixel("settings_bubble_color_sent_swatch"))
    }

    @Test
    fun avatarAndTimeSelectionsUpdateInlinePreviewBeforeSettingsEmit() {
        val expectedTime = previewTimeText()
        setContent()

        openAppearancePanel("messages")
        compose.onNodeWithTag("settings_chat_preview_inline_configuration").performScrollTo().assertIsDisplayed()
        val previewAvatar =
            compose.onNode(
                hasTestTag("chat_sender_avatar") and hasAnyAncestor(hasTestTag("settings_chat_preview_inline_incoming")),
                useUnmergedTree = true,
            )
        previewAvatar.assertExists()
        appearanceBack()
        openAppearancePanel("nicknames")
        compose.onNodeWithTag("settings_avatar_style_picker").performScrollTo().performClick()
        scrollToSheetNode("settings_avatar_style_sheet", "settings_avatar_style_none").performClick()
        scrollToSheetNode("settings_avatar_style_sheet", "settings_avatar_preview_none").assertExists()
        dismissSheet("settings_avatar_style_sheet")
        appearanceBack()
        openAppearancePanel("messages")
        compose.onNodeWithTag("settings_chat_preview_inline_configuration").performScrollTo().assertIsDisplayed()
        previewAvatar.assertDoesNotExist()

        compose.onNodeWithTag("settings_time_format_picker").performScrollTo().performClick()
        scrollToSheetNode("settings_time_format_sheet", "settings_time_format_h24").performClick().assertIsSelected()
        scrollToSheetNode("settings_time_format_sheet", "settings_time_preview_value").assertExists()
        dismissSheet("settings_time_format_sheet")
        compose.onNodeWithTag("settings_chat_preview_inline_timestamps_true_h24").performScrollTo().assertExists()
        compose.onNode(hasText(expectedTime) and hasAnyAncestor(hasTestTag("settings_chat_preview_inline_configuration")), useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun deviceTimeFormatLabelsFollowNativeChangesAndResumeWithoutChangingAuto() {
        val context = RuntimeEnvironment.getApplication()
        val resolver = context.contentResolver
        val original = AndroidSettings.System.getString(resolver, AndroidSettings.System.TIME_12_24)
        val persisted = AppearanceConfig(timeFormat = TimeFormat.AUTO)
        val selected = mutableListOf<TimeFormat>()
        val owner =
            object : LifecycleOwner {
                override val lifecycle = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
            }
        val sheet = "settings_time_format_sheet"

        fun label(format: Int) =
            context.getString(
                io.github.trevarj.motd.R.string.settings_time_format_auto,
                context.getString(format),
            )
        val twelveHour = label(io.github.trevarj.motd.R.string.settings_time_format_h12)
        val twentyFourHour = label(io.github.trevarj.motd.R.string.settings_time_format_h24)
        try {
            AndroidSettings.System.putString(resolver, AndroidSettings.System.TIME_12_24, "12")
            setContent(appearance = persisted, onTimeFormat = selected::add, lifecycleOwner = owner)
            openAppearancePanel("messages")
            val row = compose.onNodeWithTag("settings_time_format_picker")
            row.performScrollTo().assert(hasText(twelveHour))
            compose.runOnIdle { AndroidSettings.System.putString(resolver, AndroidSettings.System.TIME_12_24, "24") }
            row.assert(hasText(twentyFourHour)).performClick()
            scrollToSheetNode(sheet, "settings_time_format_auto").assertIsSelected().assertTextEquals(twentyFourHour)

            // The already-open sheet must refresh without a tap or an appearance emission.
            compose.runOnIdle { AndroidSettings.System.putString(resolver, AndroidSettings.System.TIME_12_24, "12") }
            compose.onNodeWithTag("settings_time_format_auto").assertIsSelected().assertTextEquals(twelveHour)
            dismissSheet(sheet)
            row.assert(hasText(twelveHour))

            // Returning from native settings keeps the same composition and stored AUTO choice.
            compose.runOnIdle {
                owner.lifecycle.currentState = Lifecycle.State.CREATED
                AndroidSettings.System.putString(resolver, AndroidSettings.System.TIME_12_24, "24")
                owner.lifecycle.currentState = Lifecycle.State.RESUMED
            }
            row.assert(hasText(twentyFourHour)).performClick()
            scrollToSheetNode(sheet, "settings_time_format_auto").assertIsSelected().assertTextEquals(twentyFourHour)
            assertEquals(TimeFormat.AUTO, persisted.timeFormat)
            assertTrue("Resolving the device setting must not persist a different choice", selected.isEmpty())
        } finally {
            compose.runOnUiThread { AndroidSettings.System.putString(resolver, AndroidSettings.System.TIME_12_24, original) }
        }
    }

    @Test
    fun wallpaperPreviewKeepsImmediateEditsAcrossStaleEmissionsAndClosesBeforeWorkshop() {
        val appearance = mutableStateOf(AppearanceConfig(wallpaper = WallpaperSelection(scenicAnimationEnabled = false)))
        val imported = mutableStateOf<WallpaperSelection?>(null)
        var applied: WallpaperSelection? = null
        var changes = 0
        var workshopOpens = 0
        val context = ApplicationProvider.getApplicationContext<Context>()
        val entries = buildSettingsSearchEntries(emptyList(), { context.getString(it) }, { network, section -> "$network · $section" })
        val destination = SettingsSearchDestination.Page(SettingsSearchPage.APPEARANCE, SettingsTarget.WALLPAPER)
        for (query in listOf("wallpaper workshop", "workshop", "pattern", "icon", "svg")) {
            assertTrue("Wallpaper search should match '$query'", searchSettings(query, entries).any { it.destination == destination })
        }
        setContent(
            appearanceProvider = { appearance.value },
            importedWallpaperProvider = { imported.value },
            onOpenWallpaperWorkshop = { workshopOpens++ },
            onWallpaper = {
                changes++
                applied = it
                appearance.value =
                    AppearanceConfig(
                        wallpaper = WallpaperSelection(ChatWallpaperPreset.NONE, 30),
                        chatShadowsEnabled = changes % 2 == 1,
                    )
            },
        )
        compose.onNodeWithTag("settings_wallpaper_picker").performScrollTo().performClick()
        val list = compose.onNodeWithTag("settings_wallpaper_list")
        list.performScrollToNode(hasTestTag("settings_wallpaper_preset_rainy_cafe"))
        compose.onNodeWithTag("settings_wallpaper_preset_rainy_cafe").performClick().assertIsSelected()
        list.performScrollToNode(hasTestTag("settings_wallpaper_intensity"))
        compose.onNodeWithTag("settings_wallpaper_intensity").performSemanticsAction(SemanticsActions.SetProgress) { it(80f) }
        val scenic = WallpaperSelection(ChatWallpaperPreset.RAINY_CAFE, 80, scenicAnimationEnabled = false)
        assertEquals(scenic, applied)
        compose.runOnIdle {
            imported.value = scenic.copy(localImageName = "12345678-1234-1234-1234-123456789abc.image")
        }
        list.performScrollToNode(hasTestTag("settings_wallpaper_remove"))
        compose.onNodeWithTag("settings_wallpaper_remove").assertIsEnabled()
        list.performScrollToNode(hasTestTag("settings_wallpaper_done"))
        compose.onNodeWithTag("settings_wallpaper_done").performClick()
        openAppearancePanel("messages")
        compose.onNodeWithTag("settings_chat_preview_inline_wallpaper_custom_80").performScrollTo().assertIsDisplayed()
        appearanceBack()
        compose.onNodeWithTag("settings_wallpaper_picker").performScrollTo().performClick()
        list.performScrollToNode(hasTestTag("settings_wallpaper_remove"))
        compose.onNodeWithTag("settings_wallpaper_remove").performClick()
        assertEquals(scenic, applied)
        list.performScrollToNode(hasTestTag("settings_wallpaper_workshop"))
        compose.onNodeWithTag("settings_wallpaper_workshop").performClick()
        compose.onNodeWithTag("settings_wallpaper_sheet").assertDoesNotExist()
        compose.runOnIdle { assertEquals(1, workshopOpens) }
        openAppearancePanel("messages")
        compose.onNodeWithTag("settings_chat_preview_inline_wallpaper_rainy_cafe_80").performScrollTo().assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w320dp-h360dp", fontScale = 2f)
    fun largeFontPickerKeepsLongImportedNameAndChangeActionReachable() {
        val filename = "My readable custom conversation and interface typeface with a long filename.ttf"
        var selected: FontChoice? = null
        setContent(
            appearance = AppearanceConfig(customFontName = filename, uiFontScalePercent = 140),
            onFontChoice = { selected = it },
        )
        openAppearancePanel("text")
        compose.onNodeWithTag("settings_font_picker").performScrollTo().performClick()
        compose.onNodeWithTag("settings_font_options").performScrollToNode(hasTestTag("settings_font_custom"))
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(filename, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertTrue("The full imported name wraps at native large fonts", layouts.single().lineCount > 1)
        assertTrue("The imported name is not clipped or ellipsized", !layouts.single().hasVisualOverflow)
        compose.onNodeWithText("Change").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("settings_font_custom").performClick().assertIsSelected()
        compose.onNodeWithTag("settings_font_sheet").assertIsDisplayed()
        compose.runOnIdle { assertEquals(FontChoice.CUSTOM, selected) }
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp")
    fun selectedFontSamplesAndCustomChangeStayReadableInOneDarkThemeText() {
        val filename = "Imported conversation font.ttf"
        val context = RuntimeEnvironment.getApplication()
        val customFont = java.io.File.createTempFile("palette-imported-", ".ttf", context.cacheDir)
        context.resources.openRawResource(io.github.trevarj.motd.R.font.jetbrains_mono_wght).use { source ->
            customFont.outputStream().use { source.copyTo(it) }
        }
        setContent(
            customFontFile = customFont,
            appearance =
                AppearanceConfig(
                    theme = ColorThemePreset.ONE_DARK,
                    useThemeTextColors = true,
                    customFontName = filename,
                ),
        )
        openAppearancePanel("text")
        compose.onNodeWithTag("settings_font_picker").performScrollTo().performClick()
        val captures = mutableListOf<android.graphics.Bitmap>()
        for (choice in listOf(FontChoice.SYSTEM, FontChoice.SERIF, FontChoice.CUSTOM, FontChoice.SYSTEM)) {
            val tag = "settings_font_${choice.name.lowercase()}"
            compose.onNodeWithTag("settings_font_options").performScrollToNode(hasTestTag(tag))
            val row = compose.onNodeWithTag(tag).performClick().assertIsSelected()
            compose.onNodeWithTag("settings_font_sheet").assertIsDisplayed()
            for (text in if (choice == FontChoice.CUSTOM) listOf("Aa 0O1lI", filename, "Change") else listOf("Aa 0O1lI")) {
                // A visible lazy row can still have supporting text below the sheet viewport.
                val sample =
                    compose
                        .onNode(hasText(text) and hasAnyAncestor(hasTestTag(tag)), useUnmergedTree = true)
                        .performScrollTo()
                        .assertIsDisplayed()
                val image = row.captureToImage().asAndroidBitmap()
                val fill = Color(image.getPixel(image.width - 2, image.height / 2))
                assertTrue("$choice $text ink contrasts with the painted selected row", contrastRatio(inkOf(text, tag), fill) >= 4.49)
                val rendered = sample.captureToImage().asAndroidBitmap()
                var paintedContrast = 1.0
                for (y in 0 until rendered.height) {
                    for (x in 0 until rendered.width) {
                        paintedContrast = maxOf(paintedContrast, contrastRatio(Color(rendered.getPixel(x, y)), fill))
                    }
                }
                // Native 8-bit captures may round a contrast-fitted channel by one step.
                assertTrue("$choice $text must paint readable native glyphs", paintedContrast >= 4.49)
            }
            if (choice == FontChoice.CUSTOM) {
                assertEquals("The selected Change action uses the sample's readable ink", inkOf("Aa 0O1lI", tag), inkOf("Change", tag))
            }
            captures +=
                row
                    .performScrollTo()
                    .assertIsDisplayed()
                    .captureToImage()
                    .asAndroidBitmap()
        }
        assertTrue("Restoring System restores its exact selected native pixels", captures.first().sameAs(captures.last()))
        customFont.delete()
    }

    @Test
    @Config(qualifiers = "fr-w411dp-h891dp")
    fun timestampExampleUsesFixedLocalTimeAndNativeInvalidPatternFallback() {
        val appearance = mutableStateOf(AppearanceConfig(timeFormat = TimeFormat.AUTO))
        compose.setContent {
            MotdTheme(dynamicColor = false) { TimestampExample(appearance.value) }
        }
        val system =
            compose
                .onNodeWithTag("settings_time_preview_value")
                .fetchSemanticsNode()
                .config[SemanticsProperties.Text]
                .single()
                .text
        compose.runOnIdle { appearance.value = appearance.value.copy(timeFormat = TimeFormat.CUSTOM, customTimeFormatPattern = "'") }
        compose.onNodeWithTag("settings_time_preview_value").assertTextEquals(system)
        compose.runOnIdle { appearance.value = appearance.value.copy(customTimeFormatPattern = "yyyy-MM-dd HH:mm:ss") }
        compose.onNodeWithTag("settings_time_preview_value").assertTextEquals("2024-01-02 15:04:05")
    }

    @Test
    fun inputBaselineNameTracksTheDraftLayoutWithoutChangingTheStoredShape() {
        val persisted = AppearanceConfig(theme = ColorThemePreset.AYU_LIGHT)
        val calls = mutableListOf<ComposerStyle>()
        setContent(appearance = persisted, onComposerStyle = calls::add)
        openAppearancePanel("messages")
        val resources = RuntimeEnvironment.getApplication().resources
        for ((layout, radius) in listOf("large" to 16, "comfortable" to 28, "compact" to 28)) {
            compose.onNodeWithTag("settings_composer_style_picker").performScrollTo().performClick()
            scrollToSheetNode("settings_composer_style_sheet", "settings_composer_style_$layout").performClick().assertIsSelected()
            dismissSheet("settings_composer_style_sheet")
            openShapeSheet("input")
            val baseline = scrollToSheetNode("settings_input_shape_sheet", "settings_input_shape_default").assertIsSelected()
            baseline.assertTextEquals(
                resources.getString(io.github.trevarj.motd.R.string.settings_shape_radius, radius),
                resources.getString(io.github.trevarj.motd.R.string.settings_input_shape_baseline_desc),
            )
            dismissSheet("settings_input_shape_sheet")
            assertEquals(UiCornerStyle.DEFAULT, persisted.inputCornerStyle)
        }
        assertEquals(listOf(ComposerStyle.LARGE, ComposerStyle.COMFORTABLE, ComposerStyle.COMPACT), calls)
    }

    @Test
    fun shapeSheetsUpdateRealCornersImmediatelyIndependentlyAndRestoreDefaults() {
        val persisted = AppearanceConfig(theme = ColorThemePreset.AYU_LIGHT)
        val calls = listOf("input", "avatar", "chat_card", "media").associateWith { mutableListOf<String>() }
        setContent(
            settings = Settings(dynamicColor = false, avatarStyle = AvatarStyle.INITIALS, folderDisplayMode = FolderDisplayMode.INLINE),
            appearance = persisted,
            onInputCornerStyle = { calls.getValue("input").add(it.name) },
            onAvatarShape = { calls.getValue("avatar").add(it.name) },
            onChatCardCornerStyle = { calls.getValue("chat_card").add(it.name) },
            onMediaCornerStyle = { calls.getValue("media").add(it.name) },
        )
        var openedPanel: String? = null

        fun openSheet(surface: String) {
            val panel =
                when (surface) {
                    "avatar" -> "nicknames"
                    "chat_card" -> "chat_list"
                    else -> "messages"
                }
            if (openedPanel != panel) {
                if (openedPanel != null) appearanceBack()
                openAppearancePanel(panel)
                openedPanel = panel
            }
            openShapeSheet(surface)
        }
        val samples =
            linkedMapOf(
                "input" to listOf("chat_composer_pill"),
                "avatar" to listOf("settings_avatar_preview_person", "settings_avatar_preview_channel"),
                "chat_card" to listOf("chatlist_row_-1"),
                "media" to listOf("settings_media_shape_link", "audio_player"),
            )
        val expected = mutableMapOf<String, List<List<Int>>>()
        val selected = samples.keys.associateWith { "default" }.toMutableMap()
        for ((surface, tags) in samples) {
            openSheet(surface)
            expected[surface] = shapeCorners(surface, tags)
            dismissSheet("settings_${surface}_shape_sheet")
        }
        val baseline = expected.toMap()
        for (preset in listOf("square", "default")) {
            for ((surface, tags) in samples) {
                val sheet = "settings_${surface}_shape_sheet"
                openSheet(surface)
                scrollToSheetNode(sheet, "settings_${surface}_shape_default").assertIsSelectedIf(selected.getValue(surface) == "default")
                for (label in listOf("Square", "Soft", "Rounded") + if (surface == "avatar") listOf("Circle") else emptyList()) {
                    scrollToSheetNode(sheet, "settings_${surface}_shape_${label.lowercase()}")
                    compose.onNode(hasTestTag("settings_${surface}_shape_${label.lowercase()}") and hasText(label)).assertExists()
                }
                scrollToSheetNode(sheet, "settings_${surface}_shape_$preset").performClick().assertIsSelected()
                compose.onNodeWithTag(sheet).assertIsDisplayed()
                selected[surface] = preset
                assertEquals(preset.uppercase(), calls.getValue(surface).last())
                assertEquals(UiCornerStyle.DEFAULT, persisted.inputCornerStyle)
                assertEquals(AvatarShape.DEFAULT, persisted.avatarShape)
                assertEquals(UiCornerStyle.DEFAULT, persisted.chatCardCornerStyle)
                assertEquals(UiCornerStyle.DEFAULT, persisted.mediaCornerStyle)
                val corners = shapeCorners(surface, tags)
                if (preset == "square") {
                    corners.zip(baseline.getValue(surface)).forEachIndexed { index, (actual, original) ->
                        assertTrue("$surface ${tags[index]} must paint a formerly clipped native corner", actual != original)
                    }
                } else {
                    assertEquals("$surface Default restores its own exact baseline", baseline.getValue(surface), corners)
                }
                expected[surface] = corners
                dismissSheet(sheet)
                for ((other, otherTags) in samples.filterKeys { it != surface }) {
                    openSheet(other)
                    scrollToSheetNode("settings_${other}_shape_sheet", "settings_${other}_shape_${selected.getValue(other)}").assertIsSelected()
                    assertEquals("$surface must not alter $other geometry", expected.getValue(other), shapeCorners(other, otherTags))
                    dismissSheet("settings_${other}_shape_sheet")
                }
                for (other in samples.keys) {
                    assertEquals(
                        "$surface must invoke only its own persistence callback",
                        if (selected.getValue(other) == "square") {
                            listOf("SQUARE")
                        } else if (calls.getValue(other).isEmpty()) {
                            emptyList()
                        } else {
                            listOf("SQUARE", "DEFAULT")
                        },
                        calls.getValue(other),
                    )
                }
            }
        }
    }

    @Test
    fun avatarShapeRemainsEnabledWithLabeledInitialsIllustrationWhenAvatarsAreHidden() {
        val settings = Settings(avatarStyle = AvatarStyle.NONE, dynamicColor = false)
        var selected: AvatarShape? = null
        var artChanges = 0
        setContent(settings = settings, onAvatarShape = { selected = it }, onAvatarStyle = { artChanges++ })
        openAppearancePanel("nicknames")
        compose
            .onNodeWithTag("settings_avatar_shape_picker")
            .performScrollTo()
            .assertIsEnabled()
            .performClick()
        compose.onNodeWithText("Illustrative initials only: avatars remain hidden in chats.").assertExists()
        scrollToSheetNode("settings_avatar_shape_sheet", "settings_avatar_preview_initials").assertExists()
        val baseline = shapeCorners("avatar", listOf("settings_avatar_preview_person", "settings_avatar_preview_channel"))
        scrollToSheetNode("settings_avatar_shape_sheet", "settings_avatar_shape_square").performClick().assertIsSelected()
        assertEquals(AvatarShape.SQUARE, selected)
        assertTrue(baseline != shapeCorners("avatar", listOf("settings_avatar_preview_person", "settings_avatar_preview_channel")))
        scrollToSheetNode("settings_avatar_shape_sheet", "settings_avatar_shape_circle").performClick().assertIsSelected()
        assertEquals(AvatarShape.CIRCLE, selected)
        compose.onNodeWithTag("settings_avatar_shape_sheet").assertIsDisplayed()
        assertEquals(AvatarStyle.NONE, settings.avatarStyle)
        assertEquals(0, artChanges)
    }

    @Test
    fun shapeSearchTargetsBringEachHighlightedControlIntoViewAndOpenItsSheet() {
        val context = RuntimeEnvironment.getApplication()
        val entries = buildSettingsSearchEntries(emptyList(), { context.getString(it) }, { network, section -> "$network · $section" })
        val target = mutableStateOf<SettingsTarget?>(null)
        setContent(targetProvider = { target.value })
        for ((query, surface, expected) in listOf(
            Triple("audio corners", "media", SettingsTarget.MEDIA_SHAPE),
            Triple("composer roundness", "input", SettingsTarget.INPUT_SHAPE),
            Triple("profile image shape", "avatar", SettingsTarget.AVATAR_SHAPE),
            Triple("archive card corners", "chat_card", SettingsTarget.CHAT_CARD_SHAPE),
        )) {
            val destination = searchSettings(query, entries).single { it.destination == SettingsSearchDestination.Page(SettingsSearchPage.APPEARANCE, expected) }.destination as SettingsSearchDestination.Page
            val previous = target.value
            compose.runOnIdle { target.value = destination.target }
            if (previous != null) compose.onNodeWithTag("settings_target_highlight_${previous.name}").assertDoesNotExist()
            compose.onNodeWithTag("settings_target_highlight_${expected.name}").assertIsDisplayed().performClick()
            compose.onNodeWithTag("settings_${surface}_shape_sheet").assertIsDisplayed()
            scrollToSheetNode("settings_${surface}_shape_sheet", "settings_${surface}_shape_default").assertIsSelected()
            dismissSheet("settings_${surface}_shape_sheet")
        }
    }

    private fun androidx.compose.ui.test.SemanticsNodeInteraction.assertIsSelectedIf(selected: Boolean) {
        if (selected) assertIsSelected() else assertIsNotSelected()
    }

    @Test
    fun badgePresetsUpdateThePreviewBeforePersistenceAndRemainEditable() {
        val context = RuntimeEnvironment.getApplication()
        val entries = buildSettingsSearchEntries(emptyList(), { context.getString(it) }, { network, section -> "$network · $section" })
        val target = SettingsSearchDestination.Page(SettingsSearchPage.APPEARANCE, SettingsTarget.BADGES)
        assertEquals(target, searchSettings("channel unread dot", entries).single().destination)
        val changes = mutableListOf<BadgePresentation>()
        setContent(onBadgePresentation = changes::add)
        openAppearancePanel("badges")

        fun tap(tag: String) = compose.onNodeWithTag("settings_badges_$tag").performScrollTo().performClick()

        fun sample(
            tag: String,
            matcher: SemanticsMatcher,
        ) = compose.onNode(hasAnyAncestor(hasTestTag("settings_badges_preview_$tag")) and matcher, useUnmergedTree = true)

        val unread = context.resources.getQuantityString(io.github.trevarj.motd.R.plurals.badge_unread, 16, 16)
        sample("channel", hasText("16")).assertExists()
        tap("preset_mentions_and_dms")
        sample("channel", hasText("16")).assertDoesNotExist()
        sample("channel", hasContentDescription(unread)).assertExists()
        sample("dm", hasText("4")).assertExists()
        sample("mentions", hasText("@2")).assertExists()
        sample("muted", hasText("7")).assertDoesNotExist()
        sample("muted", hasText("@1")).assertExists()
        tap("preset_minimal")
        sample("dm", hasText("4")).assertDoesNotExist()
        sample("mentions", hasText("@")).assertExists()
        tap("channel_off")
        sample("channel", hasContentDescription(unread)).assertDoesNotExist()
        sample("mentions", hasText("@")).assertExists()
        tap("dm_count")
        sample("dm", hasText("4")).assertExists()
        assertEquals(BadgePresentation.Minimal.copy(channelUnread = UnreadBadgeStyle.OFF, dmUnread = UnreadBadgeStyle.COUNT), changes.last())
        tap("preset_current")
        sample("channel", hasText("16")).assertExists()
        sample("mentions", hasText("@2")).assertExists()
    }

    @Test
    fun personalBadgeColorResetRestoresTheActivePaletteWithoutClearingOtherOverrides() {
        val colors =
            PaletteColors(
                primary = "#CC8844",
                secondary = "#4080CC",
                tertiary = "#996633",
                background = "#101010",
                surface = "#202020",
                surfaceContainer = "#303030",
                onBackground = "#FFFFFF",
                onSurface = "#FFFFFF",
                onSurfaceVariant = "#CCCCCC",
                outlineVariant = "#888888",
                unreadBadge = "#215BCD",
                mutedUnreadBadge = "#BBEEDD",
            )
        val palette = PaletteDocument("badges", "Badges", 1, dark = colors)
        val changes = mutableListOf<Pair<String, Int?>>()
        setContent(
            appearance =
                AppearanceConfig(
                    paletteMode = PaletteMode.DARK,
                    darkPalette = PaletteChoice(installedId = palette.id),
                    customPalettes = listOf(InstalledPalette(palette)),
                    unreadBadgeColor = Color.Black.toArgb(),
                    mutedUnreadBadgeColor = Color.White.toArgb(),
                ),
            onUnreadBadgeColor = { changes += "unread" to it },
            onMutedUnreadBadgeColor = { changes += "muted" to it },
            onMentionBadgeColor = { changes += "mention" to it },
        )
        openAppearancePanel("badges")

        fun reset(
            prefix: String,
            before: String,
            after: String,
        ) {
            val picker = compose.onNodeWithTag("${prefix}_picker")
            picker.performScrollTo().performClick()
            val hex = compose.onNodeWithTag("${prefix}_hex")
            hex.performScrollTo().assertTextContains(before)
            compose.onNodeWithTag("${prefix}_default").performScrollTo().performClick()
            hex.performScrollTo().assertTextContains(after)
            compose.onNodeWithTag("${prefix}_apply").performClick()
            picker.performScrollTo().performClick()
            hex.performScrollTo().assertTextContains(after)
            compose.onNodeWithTag("${prefix}_cancel").performClick()
        }

        reset("settings_unread_badge_color", "#000000", "#215BCD")
        reset("settings_muted_unread_badge_color", "#FFFFFF", "#BBEEDD")
        assertEquals(listOf("unread" to null, "muted" to null), changes)
    }

    @Test
    fun mentionBadgeSearchOpensLiveContrastingPreviewAndOnlyApplyCommits() {
        val context = RuntimeEnvironment.getApplication()
        val entries = buildSettingsSearchEntries(emptyList(), { context.getString(it) }, { network, section -> "$network · $section" })
        val target = SettingsSearchDestination.Page(SettingsSearchPage.APPEARANCE, SettingsTarget.MENTION_BADGE_COLOR)
        val match = searchSettings("mention badge color", entries).single { it.destination == target }
        val changes = mutableListOf<Int?>()
        setContent(targetProvider = { (match.destination as SettingsSearchDestination.Page).target }, onMentionBadgeColor = changes::add)
        val picker = compose.onNodeWithTag("settings_target_highlight_MENTION_BADGE_COLOR")
        val prefix = "settings_mention_badge_color"
        picker.assertIsDisplayed().performClick()
        val hex = compose.onNodeWithTag("${prefix}_hex")
        val preview = compose.onNodeWithTag("${prefix}_preview")
        hex.performScrollTo().performTextReplacement("#FFFFFF")
        preview.performScrollTo().assertIsDisplayed()
        assertTrue(contrastRatio(inkOf("@2", "${prefix}_preview"), Color.White) >= 4.5)
        hex.performScrollTo().performTextReplacement("#000000")
        preview.performScrollTo().assertIsDisplayed()
        assertTrue(contrastRatio(inkOf("@2", "${prefix}_preview"), Color.Black) >= 4.5)
        compose.onNodeWithTag("${prefix}_cancel").performClick()
        assertTrue(changes.isEmpty())
        picker.performClick()
        hex.performScrollTo().performTextReplacement("#F01234")
        compose.onNodeWithTag("${prefix}_apply").performClick()
        assertEquals(listOf(0xfff01234.toInt()), changes)
        picker.performClick()
        compose.onNodeWithTag("${prefix}_default").performScrollTo().performClick()
        compose.onNodeWithTag("${prefix}_apply").performClick()
        assertEquals(listOf(0xfff01234.toInt(), null), changes)
    }

    private fun openAppearancePanel(panel: String) {
        compose.onNodeWithTag("appearance_settings_$panel").performScrollTo().performClick()
    }

    private fun appearanceBack() {
        compose.onNodeWithTag("settings_back").performClick()
    }

    private fun themeTitleInk(): Color = inkOf(RuntimeEnvironment.getApplication().getString(io.github.trevarj.motd.R.string.settings_theme_section))

    private fun openShapeSheet(surface: String) {
        compose.onNodeWithTag("settings_${surface}_shape_picker").performScrollTo().performClick()
        compose.onNodeWithTag("settings_${surface}_shape_sheet").assertIsDisplayed()
    }

    private fun shapeCorners(
        surface: String,
        tags: List<String>,
    ): List<List<Int>> =
        tags.map { tag ->
            val sheet = "settings_${surface}_shape_sheet"
            compose.onNodeWithTag("${sheet}_options").performScrollToNode(hasTestTag(tag))
            val image = compose.onNodeWithTag(tag, useUnmergedTree = true).captureToImage().asAndroidBitmap()
            // Only production corner pixels: text, avatar artwork inside a chat card, and the
            // voice waveform cannot make an unrelated shape look changed.
            (0 until minOf(8, image.height)).flatMap { y ->
                (0 until minOf(8, image.width)).map { x -> image.getPixel(x, y) }
            }
        }

    private fun scrollToSheetNode(
        sheetTag: String,
        nodeTag: String,
    ): androidx.compose.ui.test.SemanticsNodeInteraction {
        compose.onNodeWithTag("${sheetTag}_options").performScrollToNode(hasTestTag(nodeTag))
        return compose.onNodeWithTag(nodeTag)
    }

    private fun dismissSheet(tag: String) {
        val sheet = hasTestTag(tag)
        val dismissAction = SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss) and (sheet or hasAnyAncestor(sheet))
        compose.onAllNodes(dismissAction, useUnmergedTree = true)[0].performSemanticsAction(SemanticsActions.Dismiss)
        compose.onNodeWithTag(tag, useUnmergedTree = true).assertDoesNotExist()
    }

    private fun previewTimeText(): String = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(PREVIEW_MESSAGE_TIME_MILLIS))

    private fun inkOf(
        text: String,
        within: String? = null,
    ): Color {
        val layouts = mutableListOf<TextLayoutResult>()
        val matcher = if (within == null) hasText(text) else hasText(text) and hasAnyAncestor(hasTestTag(within))
        compose.onNode(matcher, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        return layouts
            .single()
            .layoutInput.style.color
    }

    @OptIn(ExperimentalMaterial3Api::class)
    private fun setContent(
        settings: Settings = Settings(),
        appearance: AppearanceConfig = AppearanceConfig(),
        settingsProvider: () -> Settings = { settings },
        appearanceProvider: () -> AppearanceConfig = { appearance },
        customFontFile: java.io.File? = null,
        onSelectPalette: (PaletteSelection) -> Unit = {},
        onOpenPalettes: () -> Unit = {},
        onFolderDisplayMode: (FolderDisplayMode) -> Unit = {},
        onShowFolderChatsInAll: (Boolean) -> Unit = {},
        onSeasonalWordmarksEnabled: (Boolean) -> Unit = {},
        onAvatarStyle: (AvatarStyle) -> Unit = {},
        onTimeFormat: (TimeFormat) -> Unit = {},
        lifecycleOwner: LifecycleOwner? = null,
        onLayoutDensity: (LayoutDensity) -> Unit = {},
        onCompactNickBrackets: (CompactNickBrackets) -> Unit = {},
        onTwoLineMessageBorders: (Boolean) -> Unit = {},
        onComposerStyle: (ComposerStyle) -> Unit = {},
        onComposerCaretTrailEnabled: (Boolean) -> Unit = {},
        onComposerCaretTrailStyle: (ComposerCaretTrailStyle) -> Unit = {},
        onInputCornerStyle: (UiCornerStyle) -> Unit = {},
        onAvatarShape: (AvatarShape) -> Unit = {},
        onChatCardCornerStyle: (UiCornerStyle) -> Unit = {},
        onBadgePresentation: (BadgePresentation) -> Unit = {},
        onUnreadBadgeColor: (Int?) -> Unit = {},
        onMentionBadgeColor: (Int?) -> Unit = {},
        onMutedUnreadBadgeColor: (Int?) -> Unit = {},
        onMediaCornerStyle: (UiCornerStyle) -> Unit = {},
        onUiIconSet: (UiIconSet) -> Unit = {},
        onFontChoice: (FontChoice) -> Unit = {},
        onMessageSpacing: (MessageSpacing) -> Unit = {},
        onEventPillStyle: (EventPillStyle) -> Unit = {},
        onBubbleCornerStyle: (BubbleCornerStyle) -> Unit = {},
        onChatShadowsEnabled: (Boolean) -> Unit = {},
        onNicknameBackgroundsEnabled: (Boolean) -> Unit = {},
        onNickMentionStyle: (NickMentionStyle) -> Unit = {},
        onTypingIndicatorPlacement: (TypingIndicatorPlacement) -> Unit = {},
        onUseThemeTextColors: (Boolean) -> Unit = {},
        onAdjustPaletteReadability: (Boolean) -> Unit = {},
        onOpenSurfaceEffects: (SettingsTarget?) -> Unit = {},
        onOpenWallpaperWorkshop: () -> Unit = {},
        onWallpaper: (WallpaperSelection) -> Unit = {},
        importedWallpaperProvider: () -> WallpaperSelection? = { null },
        targetProvider: () -> SettingsTarget? = { null },
        emojiStateProvider: () -> EmojiSettingsState = { EmojiSettingsState() },
        onDownloadEmojiSet: (String) -> Unit = {},
        onBack: () -> Unit = {},
        setContent: (@Composable () -> Unit) -> Unit = { compose.setContent(it) },
    ) {
        setContent {
            val currentAppearance = appearanceProvider()
            val currentSettings = settingsProvider()
            val selection = currentAppearance.paletteSelection
            val mode = selection.resolvedMode(isSystemInDarkTheme())
            val choice = selection.choiceFor(mode == PaletteMode.DARK)
            MotdTheme(
                dynamicColor = false,
                themePreset = choice.builtin,
                paletteMode = mode,
                customPalette = currentAppearance.customPalette(choice),
                trueBlack = currentAppearance.trueBlack,
                useThemeTextColors = currentAppearance.useThemeTextColors,
                adjustPaletteReadability = currentAppearance.adjustPaletteReadability,
                uiFontScalePercent = currentAppearance.uiFontScalePercent,
                uiIconSet = currentAppearance.uiIconSet,
                nickMentionStyle = currentSettings.nickMentionStyle,
            ) {
                CompositionLocalProvider(
                    LocalRippleConfiguration provides null,
                    LocalLifecycleOwner provides (lifecycleOwner ?: LocalLifecycleOwner.current),
                ) {
                    AppearanceSettingsContent(
                        settings = currentSettings,
                        customFontFile = customFontFile,
                        appearance = currentAppearance,
                        onBack = onBack,
                        onOpenNickColors = {},
                        onOpenPalettes = onOpenPalettes,
                        onSelectPalette = onSelectPalette,
                        onTrueBlack = {},
                        onDynamicColor = {},
                        onUseThemeTextColors = onUseThemeTextColors,
                        onAdjustPaletteReadability = onAdjustPaletteReadability,
                        onLayoutDensity = onLayoutDensity,
                        onCompactNickBrackets = onCompactNickBrackets,
                        onTwoLineMessageBorders = onTwoLineMessageBorders,
                        onComposerStyle = onComposerStyle,
                        onComposerCaretTrailEnabled = onComposerCaretTrailEnabled,
                        onComposerCaretTrailStyle = onComposerCaretTrailStyle,
                        onInputCornerStyle = onInputCornerStyle,
                        onAvatarShape = onAvatarShape,
                        onChatCardCornerStyle = onChatCardCornerStyle,
                        onBadgePresentation = onBadgePresentation,
                        onUnreadBadgeColor = onUnreadBadgeColor,
                        onMentionBadgeColor = onMentionBadgeColor,
                        onMutedUnreadBadgeColor = onMutedUnreadBadgeColor,
                        onMediaCornerStyle = onMediaCornerStyle,
                        onUiIconSet = onUiIconSet,
                        onFolderDisplayMode = onFolderDisplayMode,
                        onShowFolderChatsInAll = onShowFolderChatsInAll,
                        onSeasonalWordmarksEnabled = onSeasonalWordmarksEnabled,
                        onAvatarStyle = onAvatarStyle,
                        onNickColorsEnabled = {},
                        onNickColorPalette = {},
                        onNickMentionStyle = onNickMentionStyle,
                        onTypingIndicatorPlacement = onTypingIndicatorPlacement,
                        onWallpaper = onWallpaper,
                        onOpenWallpaperWorkshop = onOpenWallpaperWorkshop,
                        importedWallpaper = importedWallpaperProvider(),
                        onUiFontScale = {},
                        onConversationFontScale = {},
                        onFontChoice = onFontChoice,
                        onShowTimestamps = {},
                        onTimeFormat = onTimeFormat,
                        onCustomTimeFormatPattern = {},
                        onMessageSpacing = onMessageSpacing,
                        onEventPillStyle = onEventPillStyle,
                        onBubbleCornerStyle = onBubbleCornerStyle,
                        onChatShadowsEnabled = onChatShadowsEnabled,
                        onNicknameBackgroundsEnabled = onNicknameBackgroundsEnabled,
                        onOpenSurfaceEffects = onOpenSurfaceEffects,
                        onLauncherIcon = {},
                        target = targetProvider(),
                        emojiState = emojiStateProvider(),
                        onDownloadEmojiSet = onDownloadEmojiSet,
                    )
                }
            }
        }
    }

    private fun swatchPixel(tag: String): Int {
        val image =
            compose
                .onNodeWithTag(tag, useUnmergedTree = true)
                .performScrollTo()
                .captureToImage()
                .asAndroidBitmap()
        return image.getPixel(image.width / 2, image.height / 2)
    }

    private fun assertRoundedSelectedTarget(
        tag: String,
        expectedFill: Int,
    ) {
        val image =
            compose
                .onNodeWithTag(tag)
                .performScrollTo()
                .captureToImage()
                .asAndroidBitmap()
        assertEquals(expectedFill, image.getPixel(image.width / 2, image.height / 2))
        assertTrue("$tag selected fill must leave its corner unpainted", image.getPixel(0, 0) != expectedFill)
    }
}

private const val PREVIEW_MESSAGE_TIME_MILLIS = 1_704_110_040_000L
