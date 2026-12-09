package io.github.trevarj.motd.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import io.github.trevarj.motd.avatar.AvatarRecord
import io.github.trevarj.motd.avatar.avatarIdentity
import io.github.trevarj.motd.avatar.canonicalAvatarNick
import io.github.trevarj.motd.avatar.conversationAvatarModel
import io.github.trevarj.motd.avatar.expandAvatarUrl
import io.github.trevarj.motd.data.prefs.AvatarShape
import io.github.trevarj.motd.data.prefs.AvatarStyle
import io.github.trevarj.motd.data.prefs.normalizeNick
import io.github.trevarj.motd.ui.theme.LocalAvatarShape
import io.github.trevarj.motd.ui.theme.LocalAvatarStyle
import io.github.trevarj.motd.ui.theme.LocalNickColors
import io.github.trevarj.motd.ui.theme.MotdTheme
import io.github.trevarj.motd.ui.theme.bestOnColor
import io.github.trevarj.motd.ui.theme.shape
import io.github.trevarj.motd.ui.components.EmojiText as Text

data class RemoteAvatarState(
    val enabled: Boolean = false,
    val records: List<AvatarRecord> = emptyList(),
) {
    private val byNetworkIdentity by lazy(LazyThreadSafetyMode.NONE) {
        records.associateBy { it.networkId to it.identity }
    }
    private val byNetworkNick by lazy(LazyThreadSafetyMode.NONE) {
        records.associateBy { it.networkId to it.nick }
    }
    private val unambiguousByIdentity by lazy(LazyThreadSafetyMode.NONE) {
        records.groupBy { it.identity }.mapValues { (_, matches) ->
            matches.distinctBy { it.networkId to it.url }.singleOrNull()
        }
    }
    private val unambiguousByNick by lazy(LazyThreadSafetyMode.NONE) {
        records.groupBy { it.nick }.mapValues { (_, matches) ->
            matches.distinctBy { it.networkId to it.url }.singleOrNull()
        }
    }

    fun record(
        networkId: Long?,
        name: String,
        account: String?,
    ): AvatarRecord? {
        if (!enabled) return null
        val identity = avatarIdentity(name, account)
        val normalizedNick = canonicalAvatarNick(name)
        return if (networkId != null) {
            byNetworkIdentity[networkId to identity] ?: byNetworkNick[networkId to normalizedNick]
        } else {
            // Global management can only borrow a source record with one owning network.
            if (identity in unambiguousByIdentity) {
                unambiguousByIdentity[identity]
            } else {
                unambiguousByNick[normalizedNick]
            }
        }
    }
}

val LocalRemoteAvatars = staticCompositionLocalOf { RemoteAvatarState() }

/**
 * Darkness of the *applied* theme, derived from the resolved background luminance rather than
 * [isSystemInDarkTheme] -- so forced DARK/AMOLED read as dark even when the OS is light.
 * Used to pick nick-color palettes and on-color contrast across the chat components.
 */
@Composable
@ReadOnlyComposable
internal fun isAppliedThemeDark(): Boolean = MaterialTheme.colorScheme.background.luminance() < 0.5f

/** Pick a legible on-color (black/white) for text/initials over [bg] by its luminance. */
internal fun onColorFor(bg: Color): Color = bestOnColor(bg)

/**
 * True when the user chose [AvatarStyle.NONE]. [Avatar] then renders nothing at all, but call sites
 * must check this themselves too: hiding the avatar only pays off if the row also drops the gap,
 * spacer, or indent that was reserved for it.
 */
@Composable
@ReadOnlyComposable
fun avatarsHidden(): Boolean = LocalAvatarStyle.current == AvatarStyle.NONE

/**
 * Nick avatar with the selected people/channel shape across every style. Default keeps channels
 * rounded-square and people circular. [AvatarStyle.MONOGRAM] is a quiet theme-tinted disc with a
 * single initial; [AvatarStyle.INITIALS] is the bolder solid nick-color
 * chip with two initials; and [AvatarStyle.IRC_SPRITE] (default) renders deterministic IRC robot
 * sprites for people. Curated Libera rooms use bundled logos; other channels keep a neutral IRC
 * fallback. [AvatarStyle.NONE] renders nothing and occupies no space. Other styles take
 * their identity color from [name] via the current LocalNickColors scheme.
 *
 * [isChannel] uses the name as-is (channels keep the leading `#`); queries fall back to their nick.
 * [channelTarget] is the actual IRC target if [name] is a presentation label.
 */
@Composable
fun Avatar(
    name: String,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    isChannel: Boolean = false,
    networkId: Long? = null,
    account: String? = null,
    conversationModel: String? = null,
    profileColor: Color? = null,
    channelTarget: String = name,
) {
    // Avatars keep their generated/override color even when nick coloring is disabled (an all-gray
    // avatar column would be unusable, a confirmed design decision); avatar() ignores the flag.
    val style = LocalAvatarStyle.current
    // Hide means hide: return before the sizing Box so this composable reserves no space at all,
    // and so no remote override sneaks an image back in.
    if (style == AvatarStyle.NONE) return
    val colors = LocalNickColors.current
    val profileAccent = profileColor?.takeUnless { isChannel || normalizeNick(name) in colors.overrides }
    val nick = profileAccent ?: colors.avatar(name)
    val avatarShape = LocalAvatarShape.current
    val shape: Shape = if (!isChannel && avatarShape == AvatarShape.DEFAULT) CircleShape else avatarShape.shape(isChannel)
    val override = conversationAvatarModel(conversationModel, null, size.value.toInt())
    val record = if (override == null) LocalRemoteAvatars.current.record(networkId, if (isChannel) channelTarget else name, account) else null
    val owner = if (override != null) networkId else record?.networkId
    val url = override ?: record?.url?.let { expandAvatarUrl(it, size.value.toInt()) }
    var imageLoaded by remember(url, owner) { mutableStateOf(false) }
    Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
        if (!imageLoaded) {
            when (style) {
                AvatarStyle.MONOGRAM -> {
                    MonogramAvatar(name, nick, size, isChannel, shape, Modifier)
                }

                AvatarStyle.INITIALS -> {
                    InitialsAvatar(name, nick, size, isChannel, shape, Modifier)
                }

                AvatarStyle.IRC_SPRITE -> {
                    if (isChannel) {
                        val onLibera = networkId != null && networkId in LocalLiberaLogoNetworks.current
                        val logo = remember(channelTarget, onLibera) { if (onLibera) liberaChannelLogo(channelTarget) else null }
                        IrcChannelBadge(name, size, logo)
                    } else {
                        IrcSpriteV2Avatar(name, size, Modifier)
                        if (profileAccent != null) Box(Modifier.size(size).border(1.dp, profileAccent, shape))
                    }
                }

                AvatarStyle.NONE -> {}
            }
        }
        url?.let { url ->
            val context = LocalContext.current
            val automaticRemoteMedia = LocalAutomaticRemoteMedia.current
            val request =
                remember(context, url, owner, automaticRemoteMedia) {
                    ImageRequest
                        .Builder(context)
                        .apply {
                            if (url.startsWith("file://")) {
                                data(url)
                            } else {
                                routedRemoteMediaData(url, owner, automaticRemoteMedia)
                            }
                        }.build()
                }
            AsyncImage(
                model = request,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                onLoading = { imageLoaded = false },
                onSuccess = { imageLoaded = true },
                onError = { imageLoaded = false },
                modifier = Modifier.size(size).clip(shape),
            )
        }
    }
}

/**
 * Tonal monogram: a circle filled with the theme's raised surface gently washed with the nick color
 * (a quiet top-to-bottom sheen), a hairline nick-tinted ring, and one initial in a theme-safe tint of
 * the nick color. Everything derives from [MaterialTheme.colorScheme] + [isAppliedThemeDark], so it
 * adapts to light/dark/AMOLED and the terminal palettes with no hardcoded colors. The letter carries
 * the color identity; the disc stays mostly neutral, so the avatar column reads calm rather than busy.
 */
@Composable
private fun MonogramAvatar(
    name: String,
    nick: Color,
    size: Dp,
    isChannel: Boolean,
    shape: Shape,
    modifier: Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val dark = isAppliedThemeDark()
    val base = scheme.surfaceContainerHigh
    // compositeOver keeps the disc opaque: a raw low-alpha tint would let the row background bleed
    // through and make the circle muddy on textured/wallpapered backgrounds.
    val top = nick.copy(alpha = if (dark) 0.28f else 0.18f).compositeOver(base)
    val bottom = nick.copy(alpha = if (dark) 0.12f else 0.07f).compositeOver(base)
    // Pull the glyph toward the theme's guaranteed-contrast on-color while keeping the hue identity,
    // which fixes borderline pastel-on-light without any contrast-ratio math.
    val glyph = lerp(nick, scheme.onSurface, 0.30f)
    // ponytail: this decorative glyph follows the fixed disc, not scalable message typography.
    val glyphSize = with(LocalDensity.current) { (size * 0.42f).toSp() }

    Box(
        modifier =
            modifier
                .size(size)
                .clip(shape)
                .background(Brush.verticalGradient(listOf(top, bottom)))
                // The hairline ring is what defines the shape on AMOLED (disc barely above true black);
                // do not drop it.
                .border(1.dp, nick.copy(alpha = 0.40f), shape),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            // A single glyph stays crisp even in the 20dp two-line header.
            text = initials(name, isChannel).take(1),
            color = glyph,
            fontWeight = FontWeight.Medium,
            fontSize = glyphSize,
            lineHeight = glyphSize,
        )
    }
}

/** The bolder alternate: two initials over the solid, saturated nick color (the original style). */
@Composable
internal fun InitialsAvatar(
    name: String,
    bg: Color,
    size: Dp,
    isChannel: Boolean,
    shape: Shape,
    modifier: Modifier,
) {
    Box(
        modifier =
            modifier
                .size(size)
                .clip(shape)
                .background(bg),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = initials(name, isChannel),
            // Contrast the initials against the (possibly light) nick-color background.
            color = onColorFor(bg),
            fontWeight = FontWeight.SemiBold,
            fontSize = (size.value * 0.4f).sp,
        )
    }
}

/** First two significant characters. Skips channel sigils and non-letter/digit leading chars. */
private fun initials(
    name: String,
    isChannel: Boolean,
): String {
    val stripped = name.trimStart('#', '&', '@', '+', '~', '%', '!').ifEmpty { name }
    val words = stripped.split(' ', '-', '_', '.').filter { it.isNotBlank() }
    val chars =
        when {
            words.size >= 2 -> "${words[0].first()}${words[1].first()}"
            stripped.length >= 2 -> stripped.take(2)
            else -> stripped.take(1).ifEmpty { "?" }
        }
    return chars.uppercase()
}

@Preview
@Composable
private fun AvatarMonogramPreview() {
    MotdTheme {
        Avatar(name = "alice")
    }
}

@Preview
@Composable
private fun AvatarInitialsPreview() {
    MotdTheme(avatarStyle = AvatarStyle.INITIALS) {
        Avatar(name = "alice")
    }
}

@Preview
@Composable
private fun AvatarChannelPreview() {
    MotdTheme {
        Avatar(name = "#libera", isChannel = true)
    }
}
