package io.github.trevarj.motd.ui.chatlist

import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import io.github.trevarj.motd.ui.theme.MotdMotion
import io.github.trevarj.motd.ui.theme.MotdShapes

internal class FolderSelectionBacking {
    private var strip: LayoutCoordinates? = null
    private var painted = Rect.Zero
    private var requested: String? = null

    @Composable
    fun destination(key: String): Destination {
        val scale = rememberCoroutineScope().coroutineContext[MotionDurationScale]
        val destination = remember(key) { Destination(key, if (requested == key && scale?.scaleFactor != 0f) painted else Rect.Zero, scale) }
        LaunchedEffect(destination) {
            requested = null
            if (destination.progress.value < 1f) {
                destination.progress.animateTo(1f, MotdMotion.fadeIn)
            }
        }
        return destination
    }

    inner class Destination(
        val key: String,
        private var origin: Rect,
        private val scale: MotionDurationScale?,
    ) {
        internal val progress = Animatable(if (origin.isEmpty) 1f else 0f)
        private var target by mutableStateOf(Rect.Zero)

        fun request(next: String) {
            if (next != key) requested = next
        }

        val anchor =
            Modifier.onGloballyPositioned { pill ->
                val next = strip?.localBoundingBoxOf(pill, clipBounds = false) ?: return@onGloballyPositioned
                if (!target.isEmpty && target != next) origin = Rect.Zero
                target = next
            }

        fun Modifier.paint(color: Color): Modifier =
            onPlaced { strip = it }.drawBehind {
                val end = target
                if (!end.isEmpty) {
                    painted = if (origin.isEmpty || scale?.scaleFactor == 0f) end else lerp(origin, end, progress.value)
                    translate(painted.left, painted.top) {
                        drawOutline(MotdShapes.channelAvatar.createOutline(painted.size, layoutDirection, this), color)
                    }
                }
            }
    }
}
