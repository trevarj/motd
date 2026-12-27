package io.github.trevarj.motd.ui.imageviewer

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import coil.imageLoader
import coil.request.CachePolicy
import coil.request.ImageRequest
import io.github.trevarj.motd.R
import io.github.trevarj.motd.attachment.isLocalMediaUri
import io.github.trevarj.motd.audio.networkMediaData
import io.github.trevarj.motd.ui.components.LocalNetworkMediaHttp
import io.github.trevarj.motd.ui.components.PressIconButton
import io.github.trevarj.motd.ui.theme.MotdMotion
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.saket.telephoto.ExperimentalTelephotoApi
import me.saket.telephoto.zoomable.DoubleClickToZoomListener
import me.saket.telephoto.zoomable.Viewport
import me.saket.telephoto.zoomable.ZoomSpec
import me.saket.telephoto.zoomable.ZoomableImageState
import me.saket.telephoto.zoomable.ZoomableState
import me.saket.telephoto.zoomable.coil.ZoomableAsyncImage
import me.saket.telephoto.zoomable.rememberZoomableImageState
import me.saket.telephoto.zoomable.rememberZoomableState
import me.saket.telephoto.zoomable.spatial.CoordinateSpace
import okhttp3.Call
import io.github.trevarj.motd.ui.components.EmojiText as Text
import io.github.trevarj.motd.ui.theme.UiIcon as Icon

/** Ceiling for pinch/double-tap zoom, as a factor of the image's original size. */
internal const val MAX_IMAGE_SCALE = 5f

/** Double-tap zoom, as a factor of the *fitted* image (see [doubleTapZoom]). */
private const val DOUBLE_TAP_ZOOM_FACTOR = 2.5f

/**
 * Telephoto never surfaces a decode failure that happens after Coil hands over a successful result
 * (its sub-sampling error reporter is a no-op in release builds), so a corrupt or half-evicted
 * disk-cache entry would otherwise spin forever. Give up and show the error text after this long.
 */
private const val IMAGE_DISPLAY_TIMEOUT_MS = 30_000L

internal const val IMAGE_VIEWER_IMAGE_TAG = "image_viewer_image"
internal const val IMAGE_VIEWER_SAVE_BUTTON_TAG = "image_viewer_save_button"
internal const val IMAGE_VIEWER_SAVE_FEEDBACK_TAG = "image_viewer_save_feedback"
internal const val IMAGE_VIEWER_COPY_BUTTON_TAG = "image_viewer_copy_button"
internal const val IMAGE_VIEWER_COPY_FEEDBACK_TAG = "image_viewer_copy_feedback"
internal val ImageViewerTransformKey =
    SemanticsPropertyKey<ImageViewerTransform>("ImageViewerTransform")
private var SemanticsPropertyReceiver.imageViewerTransform by ImageViewerTransformKey

/**
 * Cycle between the fitted image and [DOUBLE_TAP_ZOOM_FACTOR] on double-tap, anchored on the tap.
 *
 * Telephoto's stock [DoubleClickToZoomListener.cycle] takes an *absolute* factor, measured against
 * the image's original size rather than its fitted size. That would make double-tap dead on images
 * already displayed above the factor (icons/thumbnails, where `resetZoom` is a no-op on the first
 * tap) and overshoot wildly on large photos. Rebasing on `initialScale` restores the fitted-relative
 * 2.5x this screen has always used.
 */
private val doubleTapZoom =
    DoubleClickToZoomListener { state, centroid ->
        val metadata = state.contentTransformation.scaleMetadata
        if (metadata.userZoom > 1.01f) {
            state.resetZoom()
        } else {
            state.zoomTo(
                zoomFactor = DOUBLE_TAP_ZOOM_FACTOR * metadata.initialScale.scaleX,
                centroid = centroid,
            )
        }
    }

/**
 * The zoom and pan Telephoto currently applies, flattened so instrumentation can read it without
 * depending on Telephoto's experimental coordinate-system types.
 *
 * Telephoto reports an unspecified transformation until it has measured the content, so these read
 * `0f` / [Rect.Zero] before the image is laid out. Gate reads on [ZoomableImageState.isImageDisplayed].
 */
internal data class ImageViewerTransform(
    /** Zoom relative to the fitted image; `1f` once the image exactly fits its viewport. */
    val scale: Float,
    /** Translation of the transformed content, in viewport pixels. */
    val offset: Offset,
    /** Bounds of the transformed content in viewport pixels, unclipped by the viewport. */
    val contentBounds: Rect,
)

/**
 * Full-screen image viewer: black background, a Telephoto [ZoomableAsyncImage] for pinch/double-tap
 * zoom and bounded pan, share/copy/save actions, and a tap that toggles the chrome.
 *
 * Telephoto owns the gesture and transform math (focal-point anchored zoom, pan clamped to the
 * scaled bounds, rubber-band overzoom), so this screen only supplies the zoom spec and the
 * loading/error affordances.
 */
@Composable
fun ImageViewerScreen(
    url: String,
    networkId: Long? = null,
    onBack: () -> Unit = {},
) {
    val context = LocalContext.current
    val mediaHttp = LocalNetworkMediaHttp.current
    val request =
        remember(context, url, networkId, mediaHttp) {
            ImageRequest
                .Builder(context)
                .apply {
                    if (mediaHttp != null) networkMediaData(url, networkId)
                }.build()
        }

    ImageViewerContent(
        model = request,
        onBack = onBack,
        onShare = { shareImage(context, url) },
        onSave = { saveImage(context, url, mediaHttp?.callFactory(networkId)) },
        onCopy = { copyImage(context, url, mediaHttp?.callFactory(networkId)) },
    )
}

@Composable
internal fun ImageViewerContent(
    model: ImageRequest,
    onBack: () -> Unit,
    onShare: () -> Unit,
    onSave: suspend () -> ImageSaveFeedback,
    onCopy: suspend () -> ImageSaveFeedback,
    state: ZoomableImageState =
        rememberZoomableImageState(
            rememberZoomableState(ZoomSpec(maxZoomFactor = MAX_IMAGE_SCALE)),
        ),
) {
    var chromeVisible by remember { mutableStateOf(true) }
    ImageViewerFrame(onBack, onShare, onSave, onCopy, chromeVisible = chromeVisible) {
        FittedZoomableImage(model, state, onClick = { chromeVisible = !chromeVisible })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ImageViewerFrame(
    onBack: () -> Unit,
    onShare: () -> Unit,
    onSave: suspend () -> ImageSaveFeedback,
    onCopy: suspend () -> ImageSaveFeedback,
    modifier: Modifier = Modifier,
    chromeVisible: Boolean = true,
    mediaActionsEnabled: Boolean = true,
    title: @Composable () -> Unit = {},
    content: @Composable BoxScope.() -> Unit,
) {
    val scope = rememberCoroutineScope()
    var feedback by remember { mutableStateOf<Int?>(null) }
    var feedbackTag by remember { mutableStateOf(IMAGE_VIEWER_SAVE_FEEDBACK_TAG) }
    var mediaInProgress by remember { mutableStateOf(false) }

    Box(
        modifier =
            modifier
                .fillMaxSize()
                .background(Color.Black),
        contentAlignment = Alignment.Center,
    ) {
        content()

        // Fade only: the chrome overlays the image, so the default expand/shrink would clip the
        // bar diagonally toward its top-start corner instead of dissolving in place.
        AnimatedVisibility(
            visible = chromeVisible,
            enter = fadeIn(MotdMotion.fadeIn),
            exit = fadeOut(MotdMotion.fadeOut),
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            TopAppBar(
                title = title,
                navigationIcon = {
                    PressIconButton(onClick = onBack) { face ->
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.image_viewer_back),
                            modifier = face,
                            tint = Color.White,
                        )
                    }
                },
                actions = {
                    PressIconButton(onClick = onShare) { face ->
                        Icon(
                            Icons.Filled.Share,
                            contentDescription = stringResource(R.string.image_viewer_share),
                            modifier = face,
                            tint = Color.White,
                        )
                    }
                    PressIconButton(
                        enabled = mediaActionsEnabled && !mediaInProgress,
                        onClick = {
                            feedback = null
                            feedbackTag = IMAGE_VIEWER_COPY_FEEDBACK_TAG
                            mediaInProgress = true
                            scope.launch {
                                try {
                                    val result = onCopy()
                                    feedback =
                                        when {
                                            result == ImageSaveFeedback.FAILED -> R.string.image_viewer_copy_failed
                                            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU -> R.string.image_viewer_copied
                                            else -> null // Android 13+ already confirms clipboard changes.
                                        }
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (_: Exception) {
                                    feedback = R.string.image_viewer_copy_failed
                                } finally {
                                    mediaInProgress = false
                                }
                            }
                        },
                        modifier = Modifier.testTag(IMAGE_VIEWER_COPY_BUTTON_TAG),
                    ) { face ->
                        Icon(
                            Icons.Filled.ContentCopy,
                            contentDescription = stringResource(R.string.image_viewer_copy),
                            modifier = face,
                            tint = Color.White,
                        )
                    }
                    // MediaStore RELATIVE_PATH is API 29+; pre-29 would need WRITE_EXTERNAL_STORAGE,
                    // so hide Save there rather than request a legacy permission.
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        PressIconButton(
                            enabled = mediaActionsEnabled && !mediaInProgress,
                            onClick = {
                                feedback = null
                                feedbackTag = IMAGE_VIEWER_SAVE_FEEDBACK_TAG
                                mediaInProgress = true
                                scope.launch {
                                    try {
                                        feedback =
                                            if (onSave() == ImageSaveFeedback.SAVED) {
                                                R.string.image_viewer_saved
                                            } else {
                                                R.string.image_viewer_save_failed
                                            }
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } catch (_: Exception) {
                                        feedback = R.string.image_viewer_save_failed
                                    } finally {
                                        mediaInProgress = false
                                    }
                                }
                            },
                            modifier = Modifier.testTag(IMAGE_VIEWER_SAVE_BUTTON_TAG),
                        ) { face ->
                            Icon(
                                Icons.Filled.Download,
                                contentDescription = stringResource(R.string.image_viewer_save),
                                modifier = face,
                                tint = Color.White,
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
            )
        }

        // The exit fade must not render an empty label after the state nulls out; hold the last
        // feedback for the outgoing frames, like the latched exits in ChatListScreen.
        var lastFeedback by remember { mutableStateOf<Int?>(null) }
        feedback?.let { lastFeedback = it }
        AnimatedVisibility(
            visible = feedback != null,
            enter = fadeIn(MotdMotion.fadeIn),
            exit = fadeOut(MotdMotion.microFadeOut),
            modifier =
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(24.dp),
        ) {
            lastFeedback?.let { message ->
                Text(
                    text = stringResource(message),
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier =
                        Modifier
                            .background(Color.Black.copy(alpha = 0.72f), MaterialTheme.shapes.small)
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                            .semantics { liveRegion = LiveRegionMode.Polite }
                            .testTag(feedbackTag),
                )
            }
        }
    }
}

@Composable
internal fun LocalReviewSystemBars() {
    val view = LocalView.current
    LaunchedEffect(view) {
        val window = (view.parent as? DialogWindowProvider)?.window ?: return@LaunchedEffect
        @Suppress("DEPRECATION")
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.setWindowAnimations(0)
        @Suppress("DEPRECATION")
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
        val controller = WindowCompat.getInsetsController(window, view)
        controller.isAppearanceLightStatusBars = false
        controller.isAppearanceLightNavigationBars = false
    }
}

@Composable
internal fun LocalImageReviewDialog(
    uri: Uri,
    onDismiss: () -> Unit,
    onEdit: (() -> Unit)? = null,
) {
    require(uri.isLocalMediaUri())
    val context = LocalContext.current
    val request =
        remember(context, uri) {
            ImageRequest
                .Builder(context)
                .data(uri)
                .networkCachePolicy(CachePolicy.DISABLED)
                .memoryCachePolicy(CachePolicy.DISABLED)
                .diskCachePolicy(CachePolicy.DISABLED)
                .build()
        }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        LocalReviewSystemBars()
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black)
                .safeDrawingPadding()
                .semantics { testTagsAsResourceId = true }
                .testTag("attachment_review_dialog"),
            contentAlignment = Alignment.Center,
        ) {
            FittedZoomableImage(request, crossfade = false)
            if (onEdit != null) {
                PressIconButton(
                    onClick = onEdit,
                    modifier =
                        Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                            .background(Color.Black.copy(alpha = 0.72f), CircleShape)
                            .testTag("attachment_review_edit"),
                ) { face ->
                    Icon(Icons.Outlined.Edit, stringResource(R.string.image_edit_title), face, Color.White)
                }
            }
            IconButton(
                onClick = onDismiss,
                modifier =
                    Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                        .background(Color.Black.copy(alpha = 0.72f), CircleShape)
                        .testTag("attachment_review_close"),
            ) {
                Icon(Icons.Filled.Close, stringResource(R.string.upload_review_close), tint = Color.White)
            }
        }
    }
}

@Composable
internal fun FittedZoomableImage(
    model: ImageRequest,
    state: ZoomableImageState =
        rememberZoomableImageState(
            rememberZoomableState(ZoomSpec(maxZoomFactor = MAX_IMAGE_SCALE)),
        ),
    onClick: ((Offset) -> Unit)? = null,
    crossfade: Boolean = true,
    cacheMissContent: @Composable (() -> Unit)? = null,
) {
    val context = LocalContext.current
    // Telephoto reports when an image is displayed but not why one failed, so the request listener
    // is the only signal for the error affordance. Both reset whenever the request changes.
    var loadFailed by remember(context, model) { mutableStateOf(false) }
    val request =
        remember(context, model, crossfade) {
            model
                .newBuilder(context)
                .crossfade(crossfade)
                .listener(
                    onError = { _, _ -> loadFailed = true },
                    onSuccess = { _, _ -> loadFailed = false },
                ).build()
        }
    val zoomableState = state.zoomableState
    // Coil can report success while Telephoto's sub-sampling decode still fails silently.
    LaunchedEffect(request) {
        delay(IMAGE_DISPLAY_TIMEOUT_MS)
        if (!state.isImageDisplayed) loadFailed = true
    }

    ZoomableAsyncImage(
        model = request,
        contentDescription = stringResource(R.string.image_viewer_content_description),
        state = state,
        // The app-wide loader carries the GIF decoders registered in MotdApplication.
        imageLoader = context.imageLoader,
        contentScale = ContentScale.Fit,
        onClick = onClick,
        onDoubleClick = doubleTapZoom,
        modifier =
            Modifier
                .fillMaxSize()
                // Read inside semantics so gesture frames don't recompose the screen.
                .semantics { imageViewerTransform = zoomableState.currentTransform() }
                .testTag(IMAGE_VIEWER_IMAGE_TAG),
    )

    when {
        cacheMissContent != null && !state.isImageDisplayed -> {
            cacheMissContent()
        }

        loadFailed -> {
            Text(
                text = stringResource(R.string.image_viewer_load_failed),
                color = Color.White,
                style = MaterialTheme.typography.bodyMedium,
            )
        }

        !state.isImageDisplayed -> {
            CircularProgressIndicator(color = Color.White)
        }
    }
}

/** Snapshot Telephoto's live transform in the shape instrumentation asserts against. */
@OptIn(ExperimentalTelephotoApi::class)
private fun ZoomableState.currentTransform(): ImageViewerTransform {
    val transformation = contentTransformation
    return ImageViewerTransform(
        // userZoom is relative to the fitted image, so 1f means "exactly fits" on every image.
        scale = transformation.scaleMetadata.userZoom,
        offset = transformation.offset,
        contentBounds =
            with(coordinateSystem) {
                contentBounds(clipToViewport = false).rectIn(CoordinateSpace.Viewport)
            },
    )
}

/** Share the image URL via a plain-text intent (viewers resolve the link). */
internal fun shareImage(
    context: Context,
    url: String,
) {
    val intent =
        Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, url)
        }
    context.startActivity(
        Intent.createChooser(intent, context.getString(R.string.image_viewer_share_chooser)),
    )
}

/** Stream the image into a pending MediaStore row on API 29+. Report success only after finalization. */
internal suspend fun saveImage(
    context: Context,
    url: String,
    callFactory: Call.Factory?,
): ImageSaveFeedback {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || callFactory == null) return ImageSaveFeedback.FAILED
    val store = MediaStoreImageSaveStore(context.contentResolver)
    return withContext(Dispatchers.IO) {
        ImageSaveOperation(
            connectionFactory = OkHttpImageSaveConnectionFactory(callFactory),
            store = store,
        ).save(url).feedback()
    }
}

/** Copy exact original bytes through the owning network route, never a text URL or screenshot. */
internal suspend fun copyImage(
    context: Context,
    url: String,
    callFactory: Call.Factory?,
): ImageSaveFeedback {
    if (callFactory == null) return ImageSaveFeedback.FAILED
    return withContext(Dispatchers.IO) {
        ImageSaveOperation(
            connectionFactory = OkHttpImageSaveConnectionFactory(callFactory),
            store = ClipboardImageSaveStore(context),
        ).save(url).feedback()
    }
}

@Preview
@Composable
private fun ImageViewerPreview() {
    ImageViewerScreen(url = "https://example.com/cat.png")
}
