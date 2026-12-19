package io.github.trevarj.motd.ui.splash

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import io.github.trevarj.motd.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.roundToInt

internal const val STARTUP_SPLASH_TIMEOUT_MS = 5_000L
internal const val STARTUP_SPLASH_READY_DURATION_MS = 200
internal const val SPARK_CUT_DURATION_MS = 950
private const val SPARK_CUT_FRAMES = 44
private const val SPARK_CUT_COLUMNS = 11
private const val STARTUP_SPLASH_START_PROGRESS = 120f / SPARK_CUT_DURATION_MS
private const val STARTUP_SPLASH_END_PROGRESS = 860f / SPARK_CUT_DURATION_MS

@Composable
fun StartupSplashGate(
    request: SplashOverlayRequest?,
    loading: Boolean,
    rootReady: Boolean,
    onShown: () -> Unit,
    onFinished: () -> Unit,
    content: @Composable () -> Unit,
) {
    val isCoveringContent = loading || request != null
    val finish by rememberUpdatedState(onFinished)
    LaunchedEffect(isCoveringContent) {
        if (isCoveringContent) {
            // ponytail: one deadline spans the platform handoff and the cosmetic animation.
            delay(STARTUP_SPLASH_TIMEOUT_MS)
            finish()
        }
    }
    Box(Modifier.fillMaxSize()) {
        Box(if (isCoveringContent) Modifier.clearAndSetSemantics { } else Modifier) {
            content()
        }
        if (isCoveringContent) {
            val skipLabel = stringResource(R.string.skip_splash_screen)
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .testTag("splash_cover")
                    .semantics { contentDescription = skipLabel }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        role = Role.Button,
                        onClickLabel = skipLabel,
                        onClick = { finish() },
                    ),
            ) {
                if (!loading && request != null) {
                    val progress = remember(request) { Animatable(STARTUP_SPLASH_START_PROGRESS) }
                    val ready by rememberUpdatedState(rootReady)
                    val shown by rememberUpdatedState(onShown)
                    LaunchedEffect(request) {
                        withFrameNanos { }
                        shown()
                        snapshotFlow { ready }.collectLatest { isReady ->
                            val remainingMs =
                                ((STARTUP_SPLASH_END_PROGRESS - progress.value) * SPARK_CUT_DURATION_MS)
                                    .toInt()
                                    .coerceAtLeast(0)
                            val durationMs =
                                if (isReady) minOf(remainingMs, STARTUP_SPLASH_READY_DURATION_MS) else remainingMs
                            progress.animateTo(STARTUP_SPLASH_END_PROGRESS, tween(durationMs, easing = LinearEasing))
                            progress.snapTo(1f)
                            finish()
                        }
                    }
                    SplashMarkArtwork(
                        progress = { progress.value },
                        size = request.logoSize,
                        modifier =
                            (
                                request.locationInWindow?.let { location -> Modifier.absoluteOffset { location } }
                                    ?: Modifier.align(Alignment.Center)
                            ).testTag("splash_logo_mark"),
                    )
                }
            }
        }
    }
}

/** The original density-selected ceramic stays in place under the moving Blender plate. */
@Composable
internal fun SplashMarkArtwork(
    progress: () -> Float,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    val atlas = ImageBitmap.imageResource(R.drawable.splash_spark_cut)
    val tile = IntSize(atlas.width / SPARK_CUT_COLUMNS, atlas.height / (SPARK_CUT_FRAMES / SPARK_CUT_COLUMNS))
    Image(
        painter = painterResource(R.drawable.ic_splash_logo),
        contentDescription = null,
        modifier =
            modifier.size(size).drawWithContent {
                drawContent()
                // Read the gate's clock only at draw time, including when readiness retargets it.
                val position = progress()
                if (position >= STARTUP_SPLASH_END_PROGRESS) return@drawWithContent
                val active = (position - STARTUP_SPLASH_START_PROGRESS) / (STARTUP_SPLASH_END_PROGRESS - STARTUP_SPLASH_START_PROGRESS)
                val frame = (active * SPARK_CUT_FRAMES).roundToInt().coerceIn(0, SPARK_CUT_FRAMES - 1)
                val source = IntOffset(frame % SPARK_CUT_COLUMNS * tile.width, frame / SPARK_CUT_COLUMNS * tile.height)
                // tools/motion/splash/study.py packs two overlapping windows of the 480px mark.
                // Scale the entire coordinate space so the crop change never rounds to a new pixel.
                scale(this.size.width / 480f, this.size.height / 480f, pivot = Offset.Zero) {
                    drawImage(
                        image = atlas,
                        srcOffset = source,
                        srcSize = tile,
                        dstOffset = if (frame < 16) IntOffset(84, 132) else IntOffset(168, 36),
                        dstSize = IntSize(240, 300),
                    )
                }
            },
    )
}

data class SplashOverlayRequest(
    val logoSize: Dp,
    val locationInWindow: IntOffset? = null,
)
