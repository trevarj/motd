package io.github.trevarj.motd.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.trevarj.motd.R
import io.github.trevarj.motd.data.db.MessageKind
import io.github.trevarj.motd.data.prefs.BubbleCornerStyle
import io.github.trevarj.motd.data.prefs.CompactNickBrackets
import io.github.trevarj.motd.data.prefs.LayoutDensity
import io.github.trevarj.motd.data.prefs.MessageSpacing
import io.github.trevarj.motd.data.prefs.WallpaperRenderSpec
import io.github.trevarj.motd.irc.proto.IrcIdentityRules
import io.github.trevarj.motd.ui.chat.ChatWallpaperBackground
import io.github.trevarj.motd.ui.chat.LocalWallpaperNeedsReadableBacking
import io.github.trevarj.motd.ui.chat.rememberWallpaperPhotoLoaded
import io.github.trevarj.motd.ui.chat.summarizeSystemRun
import io.github.trevarj.motd.ui.chat.wallpaperNeedsReadableBacking
import io.github.trevarj.motd.ui.theme.ConversationTypography
import io.github.trevarj.motd.ui.theme.LocalChatShadowsEnabled
import io.github.trevarj.motd.ui.theme.LocalCompactNickBrackets
import io.github.trevarj.motd.ui.theme.LocalMessageBackgroundBlur
import io.github.trevarj.motd.ui.theme.LocalSpacing
import io.github.trevarj.motd.ui.theme.LocalTimestampConfig
import io.github.trevarj.motd.ui.theme.MotdShapes
import io.github.trevarj.motd.ui.theme.spacingFor
import io.github.trevarj.motd.ui.components.EmojiText as Text

/** A local, display-only conversation using the same message renderers as the timeline. */
@Composable
internal fun ChatLayoutPreview(
    density: LayoutDensity,
    messageSpacing: MessageSpacing,
    bubbleCorners: BubbleCornerStyle,
    wallpaper: WallpaperRenderSpec,
    conversationFontScalePercent: Int,
    tagPrefix: String,
    modifier: Modifier = Modifier,
    chatShadowsEnabled: Boolean = LocalChatShadowsEnabled.current,
    compactNickBrackets: CompactNickBrackets = LocalCompactNickBrackets.current,
    showPresenceEvents: Boolean = false,
) {
    val spacing = remember(density, messageSpacing, bubbleCorners) { spacingFor(density, messageSpacing, bubbleCorners) }
    CompositionLocalProvider(
        LocalSpacing provides spacing,
        LocalCompactNickBrackets provides compactNickBrackets,
        LocalChatShadowsEnabled provides chatShadowsEnabled,
    ) {
        Column(modifier.testTag("${tagPrefix}_configuration")) {
            Text(
                stringResource(R.string.settings_chat_preview, densityLabel(density)),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(bottom = 8.dp),
            )
            Surface(
                modifier = Modifier.fillMaxWidth().testTag("${tagPrefix}_${density.name.lowercase()}_${messageSpacing.name.lowercase()}_${bubbleCorners.name.lowercase()}"),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = MotdShapes.card,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                ChatLayoutSample(wallpaper, conversationFontScalePercent, tagPrefix, short = showPresenceEvents, showPresenceEvents = showPresenceEvents)
            }
        }
    }
}

/** The live message plane, without Settings chrome. The host supplies the conversation theme. */
@Composable
internal fun ChatLayoutSample(
    wallpaper: WallpaperRenderSpec,
    conversationFontScalePercent: Int,
    tagPrefix: String,
    modifier: Modifier = Modifier,
    short: Boolean = false,
    showPresenceEvents: Boolean = false,
    canvasColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    photoLoaded: MutableState<Boolean> = rememberWallpaperPhotoLoaded(wallpaper),
    readableBacking: Boolean = wallpaperNeedsReadableBacking(wallpaper, photoLoaded.value),
    onRenderPending: ((Boolean) -> Unit)? = null,
) {
    val spacing = LocalSpacing.current
    val timestamps = LocalTimestampConfig.current
    val avatars = remember { RemoteAvatarState() }
    val sender = stringResource(R.string.settings_chat_preview_sender)
    val self = stringResource(R.string.settings_chat_preview_self)
    val knownNicks = remember(sender, self) { setOf(IrcIdentityRules().normalize(sender), IrcIdentityRules().normalize(self)) }
    val backdrop = rememberMessageWallpaperBackdrop(LocalMessageBackgroundBlur.current)
    val selection = wallpaper.selection
    val wallpaperKind = if (selection.localImageName == null) selection.preset.name.lowercase() else "custom"
    val intensity = if (selection.localImageName == null) wallpaper.pattern?.intensity ?: selection.intensity else selection.intensity
    Box(modifier.testTag("${tagPrefix}_wallpaper_${wallpaperKind}_$intensity")) {
        ChatWallpaperBackground(
            wallpaper,
            Modifier.matchParentSize().recordMessageWallpaper(backdrop, canvasColor),
            photoLoaded = photoLoaded,
            onRenderPending = onRenderPending,
        )
        CompositionLocalProvider(
            LocalMessageWallpaperBackdrop provides backdrop,
            LocalWallpaperNeedsReadableBacking provides readableBacking,
            LocalRemoteAvatars provides avatars,
            LocalAutomaticRemoteMedia provides false,
            LocalMessageActionsEnabled provides false,
        ) {
            ConversationTypography(conversationFontScalePercent) {
                Column(
                    Modifier
                        .padding(vertical = 8.dp)
                        .testTag("${tagPrefix}_timestamps_${timestamps.show}_${timestamps.format.name.lowercase()}"),
                ) {
                    Column(Modifier.testTag("${tagPrefix}_shadows_${LocalChatShadowsEnabled.current}")) {
                        MessageBubble(
                            sender = sender,
                            text = stringResource(R.string.settings_chat_preview_message),
                            timeMs = PREVIEW_MESSAGE_TIME_MILLIS,
                            isSelf = false,
                            kind = MessageKind.PRIVMSG,
                            showSender = true,
                            joinTwoLineBelow = spacing.twoLine && !short,
                            knownNicks = knownNicks,
                            modifier = Modifier.testTag("${tagPrefix}_incoming"),
                        )
                        if (!short) {
                            Spacer(Modifier.height(spacing.bubbleBurstGap))
                            MessageBubble(
                                sender = sender,
                                text = stringResource(R.string.settings_chat_preview_followup),
                                timeMs = PREVIEW_MESSAGE_TIME_MILLIS + 60_000,
                                isSelf = false,
                                kind = MessageKind.PRIVMSG,
                                showSender = false,
                                knownNicks = knownNicks,
                            )
                        }
                        if (showPresenceEvents) {
                            val away = stringResource(R.string.chat_system_self_away)
                            val run = remember { presenceExample.filter { it.kind == MessageKind.JOIN || it.kind == MessageKind.QUIT } }
                            SystemEventPill(away, 1, { listOf(away) }, away, presenceEvent = true)
                            SystemEventPill(
                                summary = LocalResources.current.summarizeSystemRun(run),
                                lineCount = run.size,
                                loadLines = { run.map { it.text } },
                                contentKey = run,
                                presenceEvent = true,
                            )
                        }
                        Spacer(Modifier.height(spacing.bubbleBreakGap))
                        MessageBubble(
                            sender = self,
                            text = stringResource(R.string.settings_chat_preview_reply),
                            timeMs = PREVIEW_MESSAGE_TIME_MILLIS + 120_000,
                            isSelf = true,
                            kind = MessageKind.PRIVMSG,
                            showSender = true,
                            knownNicks = knownNicks,
                        )
                        if (!short) {
                            Spacer(Modifier.height(spacing.bubbleBreakGap))
                            MessageBubble(
                                sender = sender,
                                text = stringResource(R.string.settings_chat_preview_action),
                                timeMs = PREVIEW_MESSAGE_TIME_MILLIS + 180_000,
                                isSelf = false,
                                kind = MessageKind.ACTION,
                                showSender = true,
                                knownNicks = knownNicks,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun densityLabel(value: LayoutDensity): String =
    stringResource(
        when (value) {
            LayoutDensity.COMPACT -> R.string.settings_density_compact
            LayoutDensity.COMFORTABLE -> R.string.settings_density_comfortable
            LayoutDensity.TWO_LINE -> R.string.settings_density_two_line
        },
    )

@Composable
internal fun densityDescription(value: LayoutDensity): String =
    stringResource(
        when (value) {
            LayoutDensity.COMPACT -> R.string.settings_density_compact_desc
            LayoutDensity.COMFORTABLE -> R.string.settings_density_comfortable_desc
            LayoutDensity.TWO_LINE -> R.string.settings_density_two_line_desc
        },
    )

private const val PREVIEW_MESSAGE_TIME_MILLIS = 1_704_110_040_000L
