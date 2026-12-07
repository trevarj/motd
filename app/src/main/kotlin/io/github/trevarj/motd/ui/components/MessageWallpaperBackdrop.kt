package io.github.trevarj.motd.ui.components

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onLayoutRectChanged
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** One wallpaper display list and one native blur, shared by timeline backings. */
internal class MessageWallpaperBackdrop(
    val raw: GraphicsLayer,
    val blurred: GraphicsLayer,
    initialIntensity: Int,
) {
    var intensity by mutableIntStateOf(initialIntensity)
    var coordinates: LayoutCoordinates? = null
    var revision by mutableIntStateOf(0)
}

internal val LocalMessageWallpaperBackdrop = staticCompositionLocalOf<MessageWallpaperBackdrop?> { null }

@Composable
internal fun rememberMessageWallpaperBackdrop(intensity: Int): MessageWallpaperBackdrop? {
    // ponytail: Android 8–11 keep the existing tint; no software copies or idle frame loop.
    if (!io.github.trevarj.motd.ui.theme.LocalSurfaceEffects.current.enabled || intensity <= 0 || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
    val raw = rememberGraphicsLayer()
    val blurred = rememberGraphicsLayer()
    val backdrop = remember(raw, blurred) { MessageWallpaperBackdrop(raw, blurred, intensity.coerceIn(0, 100)) }
    SideEffect { backdrop.intensity = intensity.coerceIn(0, 100) }
    return backdrop
}

/** Attach only to the already-rendered wallpaper, never to a foreground/message host. */
internal fun Modifier.recordMessageWallpaper(
    backdrop: MessageWallpaperBackdrop?,
    canvasColor: Color,
): Modifier {
    if (backdrop == null) return this
    return this
        .onGloballyPositioned { backdrop.coordinates = it }
        .onLayoutRectChanged(throttleMillis = 0, debounceMillis = 0) { backdrop.revision++ }
        // Isolate source invalidation: consumer redraws must not re-record the wallpaper and
        // publish another revision. This retained host does not allocate an offscreen bitmap.
        .graphicsLayer()
        .drawWithCache {
            val radius = (32.dp * (backdrop.intensity / 100f)).toPx()
            backdrop.blurred.compositingStrategy = CompositingStrategy.Offscreen
            backdrop.blurred.renderEffect = BlurEffect(radius, radius, TileMode.Clamp)
            val recordWallpaper: ContentDrawScope.() -> Unit = {
                drawRect(canvasColor)
                drawContent()
            }
            val replayWallpaper: DrawScope.() -> Unit = { drawLayer(backdrop.raw) }
            onDrawWithContent {
                backdrop.raw.record(block = recordWallpaper)
                backdrop.blurred.record(block = replayWallpaper)
                // Consumers observe this only in draw. Do not subscribe this source to its own write.
                Snapshot.withoutReadObservation { backdrop.revision++ }
                drawLayer(backdrop.raw)
            }
        }
}

/** Blur the wallpaper behind the existing backing outline, then tint it; foreground stays sharp. */
@Composable
internal fun Modifier.messageBacking(
    tint: Color,
    blurEnabled: Boolean = true,
    shape: Shape = RectangleShape,
    horizontalInset: Dp = 0.dp,
): Modifier {
    val backdrop = LocalMessageWallpaperBackdrop.current
    // Opaque tint already covers the wallpaper. Keep its original single-paint clipped edge,
    // especially for incoming mention highlights; a second replay would compound edge coverage.
    val replay = io.github.trevarj.motd.ui.theme.LocalSurfaceEffects.current.enabled && blurEnabled && backdrop != null && tint.alpha != 1f
    val rectangular = shape == RectangleShape
    if (!replay) {
        if (horizontalInset == 0.dp) return background(tint, shape)
        if (tint.alpha == 0f) return this
        return drawWithCache {
            val inset = horizontalInset.toPx().coerceAtMost(size.width / 2f)
            val extent = Size(size.width - 2 * inset, size.height)
            val mask = if (rectangular) null else Path().apply { addOutline(shape.createOutline(extent, layoutDirection, this@drawWithCache)) }
            onDrawBehind {
                if (mask == null) {
                    drawRect(tint, topLeft = Offset(inset, 0f), size = extent)
                } else {
                    translate(inset, 0f) { drawPath(mask, tint) }
                }
            }
        }
    }
    checkNotNull(backdrop)
    var coordinates by remember(backdrop) { mutableStateOf<LayoutCoordinates?>(null) }
    var positionRevision by remember(backdrop) { mutableIntStateOf(0) }
    val positioned =
        this
            .onGloballyPositioned { coordinates = it }
            .onLayoutRectChanged(throttleMillis = 0, debounceMillis = 0) { positionRevision++ }
    return positioned.drawWithCache {
        val inset = horizontalInset.toPx().coerceAtMost(size.width / 2f)
        val extent = Size(size.width - 2 * inset, size.height)
        val mask = if (rectangular) null else Path().apply { addOutline(shape.createOutline(extent, layoutDirection, this@drawWithCache)) }
        onDrawBehind {
            val source = backdrop.coordinates
            val consumer = coordinates
            // Read live coordinates in draw, not a saved first-layout position or rounded rect.
            positionRevision
            backdrop.revision
            withTransform({
                translate(inset, 0f)
                if (mask == null) clipRect(0f, 0f, extent.width, extent.height) else clipPath(mask)
            }) {
                if (source?.isAttached == true && consumer?.isAttached == true) {
                    val offset = consumer.localPositionOf(source, Offset.Zero)
                    translate(offset.x - inset, offset.y) { drawLayer(backdrop.blurred) }
                }
                drawRect(tint, size = extent)
            }
        }
    }
}
