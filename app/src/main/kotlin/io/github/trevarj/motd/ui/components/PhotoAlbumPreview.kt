package io.github.trevarj.motd.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.trevarj.motd.R
import io.github.trevarj.motd.ui.imageviewer.LocalOpenPhotoAlbum
import io.github.trevarj.motd.ui.theme.LocalMediaCornerStyle
import io.github.trevarj.motd.ui.theme.cornerRadius
import io.github.trevarj.motd.ui.components.EmojiText as Text

@Composable
internal fun PhotoAlbumPreview(
    urls: List<String>,
    networkId: Long?,
    color: Color,
    onLongPress: () -> Unit,
    compact: Boolean = false,
) {
    // A viewer is outside the channel provider. Do not pass an unrestricted grant to
    // its sibling pages; the selected photo is cached and uncached pages have Load.
    val automatic = LocalAutomaticRemoteMedia.current && LocalChannelAutoLoad.current == null
    val openAlbum = LocalOpenPhotoAlbum.current
    val openOverview = { openAlbum(urls, networkId, null, automatic) }
    val viewAll = stringResource(R.string.chat_photo_album_view_all)
    val actions = stringResource(R.string.chat_bubble_actions)
    val gap = 2.dp
    val origin =
        remember(urls) {
            val firstUrl = urls.first()
            val schemeLength = firstUrl.indexOf(':') + 1
            val firstHost = mediaOriginLabel(firstUrl)
            firstHost?.takeIf {
                (1 until urls.size).all { index ->
                    val url = urls[index]
                    url.regionMatches(0, firstUrl, 0, schemeLength, ignoreCase = true) && mediaOriginLabel(url) == firstHost
                }
            }
        }
    val corner = RoundedCornerShape(LocalMediaCornerStyle.current.cornerRadius(8.dp))

    val loads =
        List(minOf(urls.size, 4)) { index ->
            key(index, urls[index]) { rememberInlineImageLoad(urls[index], networkId) }
        }
    Column(
        Modifier.widthIn(max = 280.dp).padding(top = 2.dp).testTag("photo-album"),
        verticalArrangement = Arrangement.spacedBy(gap),
    ) {
        val tile: @Composable (Int, Modifier, Int) -> Unit = { index, modifier, more ->
            key(index, urls[index]) {
                val url = urls[index]
                val host = origin ?: remember(url) { mediaOriginLabel(url).orEmpty() }
                Box(modifier.clip(corner).background(MaterialTheme.colorScheme.surfaceVariant)) {
                    InlineImagePreview(
                        url = url,
                        networkId = networkId,
                        modifier = Modifier.matchParentSize().testTag("photo-album-tile-$index"),
                        onImageClick = { openAlbum(urls, networkId, index, automatic) },
                        onLongPress = onLongPress,
                        load = loads[index],
                        photoDescription = stringResource(R.string.chat_photo_album_photo, index + 1, urls.size, host),
                    )
                    if (origin == null) {
                        Text(
                            host,
                            modifier =
                                Modifier
                                    .align(Alignment.BottomStart)
                                    .fillMaxWidth()
                                    .background(Color.Black.copy(alpha = 0.72f))
                                    .padding(horizontal = 3.dp)
                                    .clearAndSetSemantics {},
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.MiddleEllipsis,
                        )
                    }
                    if (more > 0) {
                        PhotoAlbumOverflow(more, viewAll, actions, openOverview, onLongPress, Modifier.align(Alignment.TopEnd).size(48.dp))
                    }
                }
            }
        }
        BoxWithConstraints {
            val slots = if (compact) minOf(loads.size, ((maxWidth + gap) / (48.dp + gap)).toInt().coerceAtLeast(1)) else loads.size
            val shown = if (compact && urls.size > slots && slots > 1) slots - 1 else slots
            val failed = (0 until shown).filter { loads[it].compact }
            if (compact || failed.isNotEmpty()) {
                val size = minOf(56.dp, (maxWidth - gap * (slots - 1)) / slots)
                Column(verticalArrangement = Arrangement.spacedBy(gap)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                        repeat(shown) { index ->
                            if (!loads[index].compact) tile(index, Modifier.size(size), 0)
                        }
                        if (shown < slots || (failed.isNotEmpty() && urls.size > shown)) {
                            PhotoAlbumOverflow(urls.size - shown, viewAll, actions, openOverview, onLongPress, Modifier.size(size).clip(corner))
                        }
                    }
                    failed.forEach { index ->
                        key(index, urls[index]) {
                            val url = urls[index]
                            InlineImagePreview(
                                url = url,
                                networkId = networkId,
                                modifier = Modifier.testTag("photo-album-tile-$index"),
                                onImageClick = { openAlbum(urls, networkId, index, automatic) },
                                onLongPress = onLongPress,
                                load = loads[index],
                                photoDescription =
                                    stringResource(R.string.chat_photo_album_photo, index + 1, urls.size, origin ?: mediaOriginLabel(url).orEmpty()),
                            )
                        }
                    }
                }
            } else {
                val rowHeight = (maxWidth - gap).coerceAtLeast(0.dp) * 0.40f
                val count = minOf(urls.size, 4)
                if (count == 3) {
                    Row(Modifier.fillMaxWidth().height(rowHeight * 2 + gap), horizontalArrangement = Arrangement.spacedBy(gap)) {
                        tile(0, Modifier.weight(1.4f).fillMaxHeight(), 0)
                        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(gap)) {
                            tile(1, Modifier.fillMaxWidth().weight(1f), 0)
                            tile(2, Modifier.fillMaxWidth().weight(1f), 0)
                        }
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(gap)) {
                        repeat(count / 2) { row ->
                            Row(Modifier.fillMaxWidth().height(rowHeight), horizontalArrangement = Arrangement.spacedBy(gap)) {
                                tile(row * 2, Modifier.weight(1f).fillMaxHeight(), 0)
                                tile(row * 2 + 1, Modifier.weight(1f).fillMaxHeight(), if (row == 1) urls.size - count else 0)
                            }
                        }
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                origin ?: stringResource(R.string.chat_photo_album_mixed_origins),
                Modifier.weight(1f, fill = false),
                color = color,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.MiddleEllipsis,
            )
            Box(
                Modifier
                    .heightIn(min = 48.dp)
                    .widthIn(min = 48.dp)
                    .testTag("photo-album-overview")
                    .combinedClickable(role = Role.Button, onClick = openOverview, onLongClick = onLongPress, onLongClickLabel = actions)
                    .padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(viewAll, color = color, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun PhotoAlbumOverflow(
    more: Int,
    viewAll: String,
    actions: String,
    openOverview: () -> Unit,
    onLongPress: () -> Unit,
    modifier: Modifier,
) {
    Box(
        modifier
            .testTag("photo-album-overview")
            .background(Color.Black.copy(alpha = 0.78f), RoundedCornerShape(6.dp))
            .combinedClickable(
                role = Role.Button,
                onClickLabel = viewAll,
                onClick = openOverview,
                onLongClickLabel = actions,
                onLongClick = onLongPress,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(stringResource(R.string.chat_photo_album_more, more), color = Color.White, style = MaterialTheme.typography.labelLarge)
    }
}
