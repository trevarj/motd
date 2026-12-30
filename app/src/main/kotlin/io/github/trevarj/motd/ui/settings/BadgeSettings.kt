package io.github.trevarj.motd.ui.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.trevarj.motd.R
import io.github.trevarj.motd.data.prefs.AppearanceConfig
import io.github.trevarj.motd.data.prefs.BadgePresentation
import io.github.trevarj.motd.data.prefs.MentionBadgeStyle
import io.github.trevarj.motd.data.prefs.MutedUnreadBadgeStyle
import io.github.trevarj.motd.data.prefs.UnreadBadgeStyle
import io.github.trevarj.motd.ui.chat.WallpaperColorDialog
import io.github.trevarj.motd.ui.chat.wallpaperColorHex
import io.github.trevarj.motd.ui.chatlist.ChatListBadgeState
import io.github.trevarj.motd.ui.chatlist.ChatListRowBadges
import io.github.trevarj.motd.ui.chatlist.chatUnreadStyle
import io.github.trevarj.motd.ui.components.MentionBadge
import io.github.trevarj.motd.ui.components.UnreadBadge
import io.github.trevarj.motd.ui.nav.SettingsTarget
import io.github.trevarj.motd.ui.theme.LocalBadgePresentation
import io.github.trevarj.motd.ui.theme.LocalMentionBadgeColor
import io.github.trevarj.motd.ui.theme.LocalMutedUnreadBadgeColor
import io.github.trevarj.motd.ui.theme.LocalPaletteBadgeColors
import io.github.trevarj.motd.ui.theme.LocalUnreadBadgeColor
import io.github.trevarj.motd.ui.components.EmojiText as Text

private enum class BadgePreset(
    @StringRes val label: Int,
    val presentation: BadgePresentation,
) {
    CURRENT(R.string.settings_badges_current, BadgePresentation.Current),
    MENTIONS_AND_DMS(R.string.settings_badges_mentions_and_dms, BadgePresentation.MentionsAndDms),
    MINIMAL(R.string.settings_badges_minimal, BadgePresentation.Minimal),
}

@Composable
internal fun badgePresetLabel(presentation: BadgePresentation): String {
    val preset = BadgePreset.entries.firstOrNull { it.presentation == presentation }
    return stringResource(preset?.label ?: R.string.settings_badges_custom)
}

@Composable
internal fun BadgeSettings(
    appearance: AppearanceConfig,
    target: SettingsTarget?,
    onPresentation: (BadgePresentation) -> Unit,
    onUnreadColor: (Int?) -> Unit,
    onMentionColor: (Int?) -> Unit,
    onMutedUnreadColor: (Int?) -> Unit,
) {
    val presentation = appearance.badgePresentation
    CompositionLocalProvider(
        LocalBadgePresentation provides presentation,
        LocalUnreadBadgeColor provides appearance.unreadBadgeColor,
        LocalMentionBadgeColor provides appearance.mentionBadgeColor,
        LocalMutedUnreadBadgeColor provides appearance.mutedUnreadBadgeColor,
    ) {
        SettingsGroup(title = stringResource(R.string.settings_badges_presets)) {
            SettingsTarget(target?.name, SettingsTarget.BADGES.name) { modifier ->
                FlowRow(
                    modifier = modifier.fillMaxWidth().selectableGroup().padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    BadgePreset.entries.forEach { preset ->
                        FilterChip(
                            selected = preset.presentation == presentation,
                            onClick = { onPresentation(preset.presentation) },
                            label = { Text(stringResource(preset.label)) },
                            modifier = Modifier.testTag("settings_badges_preset_${preset.name.lowercase()}"),
                        )
                    }
                }
            }
            SettingsDivider()
            BadgePreview()
        }
        SettingsGroup(title = stringResource(R.string.settings_badges_customize)) {
            UnreadChoices(R.string.settings_badges_channel, "channel", presentation.channelUnread) {
                onPresentation(presentation.copy(channelUnread = it))
            }
            SettingsDivider()
            UnreadChoices(R.string.settings_badges_dm, "dm", presentation.dmUnread) {
                onPresentation(presentation.copy(dmUnread = it))
            }
            SettingsDivider()
            BadgeChoices(
                title = R.string.settings_badges_muted,
                tag = "muted",
                choices = MutedUnreadBadgeStyle.entries,
                selected = presentation.mutedUnread,
                label = {
                    when (it) {
                        MutedUnreadBadgeStyle.FOLLOW_CHAT_TYPE -> R.string.settings_badges_follow
                        MutedUnreadBadgeStyle.COUNT -> R.string.settings_badges_count
                        MutedUnreadBadgeStyle.DOT -> R.string.settings_badges_dot
                        MutedUnreadBadgeStyle.OFF -> R.string.settings_badges_off
                    }
                },
                onSelect = { onPresentation(presentation.copy(mutedUnread = it)) },
            ) { UnreadBadge(7, presentation.chatUnreadStyle(directMessage = false, muted = true), muted = true, backing = MaterialTheme.colorScheme.surfaceContainerLow) }
            SettingsDivider()
            BadgeChoices(
                title = R.string.mentions_title,
                tag = "mentions",
                choices = MentionBadgeStyle.entries,
                selected = presentation.mentions,
                label = {
                    when (it) {
                        MentionBadgeStyle.COUNT -> R.string.settings_badges_mention_count
                        MentionBadgeStyle.SYMBOL -> R.string.settings_badges_symbol
                        MentionBadgeStyle.OFF -> R.string.settings_badges_off
                    }
                },
                onSelect = { onPresentation(presentation.copy(mentions = it)) },
            ) { MentionBadge(2) }
            SettingsDivider()
            UnreadChoices(R.string.settings_badges_navigation, "navigation", presentation.navigationUnread) {
                onPresentation(presentation.copy(navigationUnread = it))
            }
        }
        Text(stringResource(R.string.settings_badges_scope), style = MaterialTheme.typography.bodySmall)
        SettingsGroup(title = stringResource(R.string.settings_badges_colors)) {
            val palette = LocalPaletteBadgeColors.current
            val scheme = MaterialTheme.colorScheme
            BadgeColorRow(
                title = R.string.settings_unread_badge_color,
                target = target,
                destination = SettingsTarget.UNREAD_BADGE_COLOR,
                paletteColor = palette.unread ?: scheme.primary,
                personalColor = appearance.unreadBadgeColor,
                onApply = onUnreadColor,
            ) { draft ->
                CompositionLocalProvider(LocalUnreadBadgeColor provides draft) {
                    UnreadBadge(8, UnreadBadgeStyle.COUNT)
                    UnreadBadge(8, UnreadBadgeStyle.DOT)
                }
            }
            SettingsDivider()
            BadgeColorRow(
                title = R.string.settings_mention_badge_color,
                target = target,
                destination = SettingsTarget.MENTION_BADGE_COLOR,
                paletteColor = palette.mention ?: scheme.secondary,
                personalColor = appearance.mentionBadgeColor,
                onApply = onMentionColor,
            ) { draft ->
                CompositionLocalProvider(LocalMentionBadgeColor provides draft) {
                    MentionBadge(2, style = MentionBadgeStyle.COUNT)
                    MentionBadge(2, style = MentionBadgeStyle.SYMBOL)
                }
            }
            SettingsDivider()
            BadgeColorRow(
                title = R.string.settings_muted_unread_badge_color,
                target = target,
                destination = SettingsTarget.MUTED_UNREAD_BADGE_COLOR,
                paletteColor = palette.mutedUnread ?: scheme.surfaceContainerHighest,
                personalColor = appearance.mutedUnreadBadgeColor,
                onApply = onMutedUnreadColor,
            ) { draft ->
                CompositionLocalProvider(LocalMutedUnreadBadgeColor provides draft) {
                    UnreadBadge(7, UnreadBadgeStyle.COUNT, muted = true)
                    UnreadBadge(7, UnreadBadgeStyle.DOT, muted = true)
                }
            }
        }
        Text(stringResource(R.string.settings_badges_colors_desc), style = MaterialTheme.typography.bodySmall)
    }
}

private val channelSample = ChatListBadgeState(unread = 16)
private val mentionSample = ChatListBadgeState(mentions = 2, unread = 8)
private val dmSample = ChatListBadgeState(unread = 4)
private val mutedSample = ChatListBadgeState(mutedActivity = 7, mentions = 1)

@Composable
private fun BadgePreview() {
    Column(Modifier.fillMaxWidth().testTag("settings_badges_preview").padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(stringResource(R.string.settings_badges_preview), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        BadgeSample("#general", "channel") { ChatListRowBadges(channelSample, directMessage = false) }
        BadgeSample("#motd", "mentions") { ChatListRowBadges(mentionSample, directMessage = false) }
        BadgeSample(stringResource(R.string.settings_badges_sample_dm), "dm") { ChatListRowBadges(dmSample, directMessage = true) }
        BadgeSample(stringResource(R.string.settings_badges_sample_muted), "muted") { ChatListRowBadges(mutedSample, directMessage = false) }
        BadgeSample(stringResource(R.string.settings_badges_sample_folder), "navigation") {
            UnreadBadge(28, LocalBadgePresentation.current.navigationUnread, backing = MaterialTheme.colorScheme.surfaceContainerLow)
        }
    }
}

@Composable
private fun BadgeSample(
    name: String,
    tag: String,
    badges: @Composable () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 30.dp).testTag("settings_badges_preview_$tag"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(name, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        badges()
    }
}

@Composable
private fun UnreadChoices(
    @StringRes title: Int,
    tag: String,
    selected: UnreadBadgeStyle,
    onSelect: (UnreadBadgeStyle) -> Unit,
) {
    BadgeChoices(
        title = title,
        tag = tag,
        choices = UnreadBadgeStyle.entries,
        selected = selected,
        label = {
            when (it) {
                UnreadBadgeStyle.COUNT -> R.string.settings_badges_count
                UnreadBadgeStyle.DOT -> R.string.settings_badges_dot
                UnreadBadgeStyle.OFF -> R.string.settings_badges_off
            }
        },
        onSelect = onSelect,
    ) { UnreadBadge(8, selected, backing = MaterialTheme.colorScheme.surfaceContainerLow) }
}

@Composable
private fun <T : Enum<T>> BadgeChoices(
    @StringRes title: Int,
    tag: String,
    choices: List<T>,
    selected: T,
    label: (T) -> Int,
    onSelect: (T) -> Unit,
    sample: @Composable () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(modifier = Modifier.heightIn(min = 24.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(title), modifier = Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleSmall)
            sample()
        }
        FlowRow(modifier = Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            choices.forEach { choice ->
                FilterChip(
                    selected = choice == selected,
                    onClick = { onSelect(choice) },
                    label = { Text(stringResource(label(choice))) },
                    modifier = Modifier.testTag("settings_badges_${tag}_${choice.name.lowercase()}"),
                )
            }
        }
    }
}

@Composable
private fun BadgeColorRow(
    @StringRes title: Int,
    target: SettingsTarget?,
    destination: SettingsTarget,
    paletteColor: Color,
    personalColor: Int?,
    onApply: (Int?) -> Unit,
    preview: @Composable (Int?) -> Unit,
) {
    var editing by rememberSaveable { mutableStateOf(false) }
    val prefix = "settings_${destination.name.lowercase()}"
    val label = stringResource(title)
    val usePalette = stringResource(R.string.settings_badges_use_palette)
    SettingsTarget(target?.name, destination.name) { modifier ->
        SettingsNavigationRow(
            title = label,
            value = personalColor?.let(::wallpaperColorHex) ?: usePalette,
            modifier = modifier.testTag("${prefix}_picker"),
            onClick = { editing = true },
        )
    }
    if (!editing) return
    WallpaperColorDialog(
        label = label,
        defaultLabel = usePalette,
        defaultColor = paletteColor.toArgb(),
        value = personalColor,
        onApply = {
            onApply(it)
            editing = false
        },
        onDismiss = { editing = false },
        previewLabel = stringResource(if (destination == SettingsTarget.MENTION_BADGE_COLOR) R.string.settings_mention_badge_preview else R.string.settings_badges_preview),
        previewHeight = 48.dp,
        tagPrefix = prefix,
    ) { draft, modifier ->
        Row(
            modifier = modifier.background(MaterialTheme.colorScheme.surface, MaterialTheme.shapes.medium),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) { preview(draft) }
    }
}
