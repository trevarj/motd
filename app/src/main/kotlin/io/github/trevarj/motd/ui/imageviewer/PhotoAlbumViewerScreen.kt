package io.github.trevarj.motd.ui.imageviewer

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import io.github.trevarj.motd.R
import io.github.trevarj.motd.ui.components.LocalAutomaticRemoteMedia
import io.github.trevarj.motd.ui.components.LocalNetworkMediaHttp
import io.github.trevarj.motd.ui.components.mediaOriginLabel
import io.github.trevarj.motd.ui.components.routedRemoteMediaData
import kotlinx.coroutines.launch
import me.saket.telephoto.zoomable.ZoomSpec
import me.saket.telephoto.zoomable.ZoomableImageState
import me.saket.telephoto.zoomable.rememberZoomableImageState
import me.saket.telephoto.zoomable.rememberZoomableState
import io.github.trevarj.motd.ui.components.EmojiText as Text
import io.github.trevarj.motd.ui.theme.UiIcon as Icon

internal val LocalOpenPhotoAlbum =
    staticCompositionLocalOf<(urls: List<String>, networkId: Long?, initialIndex: Int?, automaticRemoteMedia: Boolean) -> Unit> {
        { _, _, _, _ -> }
    }

@Composable
internal fun PhotoAlbumViewerScreen(
    urls: List<String>,
    networkId: Long?,
    initialIndex: Int?,
    automaticRemoteMedia: Boolean,
    onBack: () -> Unit,
) {
    var photoIndex by rememberSaveable { mutableStateOf(initialIndex) }
    var backToOverview by rememberSaveable { mutableStateOf(false) }
    val index = photoIndex
    val hosts = remember(urls) { urls.map { mediaOriginLabel(it).orEmpty() } }
    val showOverview = { photoIndex = null }
    if (index == null) {
        PhotoAlbumOverview(urls, hosts, networkId, onBack) {
            backToOverview = true
            photoIndex = it
        }
    } else {
        BackHandler(enabled = backToOverview, onBack = showOverview)
        PhotoAlbumPager(
            urls = urls,
            hosts = hosts,
            networkId = networkId,
            initialIndex = index,
            automaticRemoteMedia = automaticRemoteMedia && LocalAutomaticRemoteMedia.current,
            onBack = if (backToOverview) showOverview else onBack,
            onOverview = showOverview,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PhotoAlbumOverview(
    urls: List<String>,
    hosts: List<String>,
    networkId: Long?,
    onBack: () -> Unit,
    onPhoto: (Int) -> Unit,
) {
    Scaffold(
        modifier = Modifier.semantics { testTagsAsResourceId = true }.testTag("photo-album-overview"),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.photo_album_viewer_overview)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.image_viewer_back))
                    }
                },
            )
        },
    ) { padding ->
        LazyVerticalGrid(
            columns = GridCells.Adaptive(128.dp),
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(urls.size) { index ->
                val shape = MaterialTheme.shapes.medium
                Column(
                    Modifier
                        .clip(shape)
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .clickable(role = Role.Button, onClick = { onPhoto(index) })
                        .testTag("photo-album-overview-photo-$index"),
                ) {
                    Box(Modifier.fillMaxWidth().aspectRatio(1f), contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Outlined.Image,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(32.dp),
                        )
                        AsyncImage(
                            model = albumPhotoRequest(urls[index], networkId, networkAllowed = false),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    Text(
                        stringResource(R.string.photo_album_viewer_origin, index + 1, urls.size, hosts[index]),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}

@Composable
private fun PhotoAlbumPager(
    urls: List<String>,
    hosts: List<String>,
    networkId: Long?,
    initialIndex: Int,
    automaticRemoteMedia: Boolean,
    onBack: () -> Unit,
    onOverview: () -> Unit,
) {
    val context = LocalContext.current
    val mediaHttp = LocalNetworkMediaHttp.current
    val scope = rememberCoroutineScope()
    val pager = rememberPagerState(initialPage = initialIndex) { urls.size }
    val page = pager.currentPage
    val activePhoto = urls[page]
    val images = remember { mutableStateMapOf<Int, ZoomableImageState>() }
    val activeImage = images[page]
    val transformation = activeImage?.zoomableState?.contentTransformation
    val zoomed = (transformation?.scaleMetadata?.userZoom ?: 1f) > 1.01f
    val iconColors =
        IconButtonDefaults.iconButtonColors(
            contentColor = Color.White,
            disabledContentColor = Color.White.copy(alpha = 0.38f),
        )
    Column(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
            .semantics { testTagsAsResourceId = true }
            .testTag("photo-album-viewer"),
    ) {
        ImageViewerFrame(
            onBack = onBack,
            onShare = { shareImage(context, activePhoto) },
            onSave = { saveImage(context, activePhoto, mediaHttp?.callFactory(networkId)) },
            onCopy = { copyImage(context, activePhoto, mediaHttp?.callFactory(networkId)) },
            modifier = Modifier.weight(1f),
            mediaActionsEnabled = page == pager.settledPage && activeImage?.isImageDisplayed == true,
            title = { Text(hosts[page], color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        ) {
            HorizontalPager(
                state = pager,
                userScrollEnabled = !zoomed,
                modifier = Modifier.fillMaxSize(),
            ) { index ->
                val state = rememberZoomableImageState(rememberZoomableState(ZoomSpec(maxZoomFactor = MAX_IMAGE_SCALE)))
                DisposableEffect(index, state) {
                    images[index] = state
                    onDispose { images.remove(index) }
                }
                var retry by remember { mutableIntStateOf(0) }
                val active = index == pager.settledPage && index == pager.currentPage
                val networkAllowed = active && (automaticRemoteMedia || retry != 0)
                val loadPrompt: (@Composable () -> Unit)? =
                    if (networkAllowed || !active) {
                        null
                    } else {
                        {
                            Button(onClick = { retry++ }) {
                                Text(stringResource(R.string.photo_album_viewer_load, hosts[index]))
                            }
                        }
                    }
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    FittedZoomableImage(
                        albumPhotoRequest(urls[index], networkId, networkAllowed, retry),
                        state = state,
                        cacheMissContent = loadPrompt,
                    )
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().navigationBarsPadding(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                enabled = page > 0,
                onClick = { scope.launch { pager.animateScrollToPage(page - 1) } },
                colors = iconColors,
                modifier = Modifier.testTag("photo-album-viewer-previous"),
            ) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, stringResource(R.string.photo_album_viewer_previous))
            }
            Text(
                stringResource(R.string.photo_album_viewer_position, page + 1, urls.size),
                color = Color.White,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }.testTag("photo-album-viewer-position"),
            )
            IconButton(
                enabled = page < urls.lastIndex,
                onClick = { scope.launch { pager.animateScrollToPage(page + 1) } },
                colors = iconColors,
                modifier = Modifier.testTag("photo-album-viewer-next"),
            ) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, stringResource(R.string.photo_album_viewer_next))
            }
            TextButton(onClick = onOverview) {
                Text(stringResource(R.string.photo_album_viewer_view_all), color = Color.White)
            }
        }
    }
}

@Composable
private fun albumPhotoRequest(
    url: String,
    networkId: Long?,
    networkAllowed: Boolean,
    retry: Int = 0,
): ImageRequest {
    val context = LocalContext.current
    val routed = LocalNetworkMediaHttp.current != null
    return remember(context, url, networkId, networkAllowed, retry, routed) {
        ImageRequest
            .Builder(context)
            .apply {
                if (routed) routedRemoteMediaData(url, networkId, networkAllowed, if (networkAllowed) retry else 0)
            }.build()
    }
}
