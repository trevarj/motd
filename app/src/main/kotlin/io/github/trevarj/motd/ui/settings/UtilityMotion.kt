package io.github.trevarj.motd.ui.settings

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.trevarj.motd.ui.theme.MotdMotion
import kotlin.math.roundToInt

private val revealSpec = tween<Float>(180)

@Composable
internal fun Modifier.revealUtilityPane(
    selection: Int,
    requested: Int? = selection,
    pane: Any = Unit,
): Modifier {
    if (rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor == 0f) return this
    var previousSelection by remember { mutableIntStateOf(selection) }
    var previousPane by remember { mutableStateOf(pane) }
    val slide =
        remember(selection) {
            if (selection == requested && selection != previousSelection) Animatable(selection.compareTo(previousSelection).toFloat()) else null
        }
    val fade =
        remember(selection, pane) {
            if (selection == previousSelection && pane != previousPane && (slide?.value ?: 0f) == 0f) Animatable(0.55f) else null
        }
    SideEffect {
        previousSelection = selection
        previousPane = pane
    }
    if (slide != null) LaunchedEffect(slide) { slide.animateTo(0f, revealSpec) }
    if (fade != null) LaunchedEffect(fade) { fade.animateTo(1f, MotdMotion.microFadeIn) }
    val spatial = if (slide == null) this else clipToBounds().offset { IntOffset((16.dp.toPx() * slide.value).roundToInt(), 0) }
    return if (fade == null) spatial else spatial.graphicsLayer { alpha = fade.value }
}

@Composable
internal fun Modifier.disclosureClip(
    expanded: Boolean,
    fromEnd: Boolean = false,
): Modifier {
    if (rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor == 0f) return this
    val reveal by animateFloatAsState(if (expanded) 1f else 0f, revealSpec, label = "disclosure")
    return drawWithContent {
        when {
            reveal == 1f -> drawContent()
            !fromEnd -> clipRect(bottom = size.height * reveal) { this@drawWithContent.drawContent() }
            layoutDirection == LayoutDirection.Rtl -> clipRect(right = size.width * reveal) { this@drawWithContent.drawContent() }
            else -> clipRect(left = size.width * (1f - reveal)) { this@drawWithContent.drawContent() }
        }
    }
}
