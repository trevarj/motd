package io.github.trevarj.motd.ui.components

import androidx.annotation.DrawableRes
import io.github.trevarj.motd.R

/** Exact room marks; the caller must first verify that the connection is on Libera Chat. */
@DrawableRes
internal fun liberaChannelLogo(channelName: String): Int? {
    if (channelName.any { it > '\u007f' }) return null
    return when (channelName.lowercase()) {
        "#debian" -> R.drawable.channel_logo_debian
        "#git" -> R.drawable.channel_logo_git
        "#kde" -> R.drawable.channel_logo_kde
        "#lobsters" -> R.drawable.channel_logo_lobsters
        "#motd" -> R.drawable.motd_logo_mark
        "#thelounge" -> R.drawable.channel_logo_thelounge
        "#zig" -> R.drawable.channel_logo_zig
        else -> null
    }
}
