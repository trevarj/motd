package io.github.trevarj.motd.ui.components

import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateTo
import androidx.compose.animation.core.spring
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonColors
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.semantics.Role
import io.github.trevarj.motd.ui.theme.LocalLottieMotionEnabled
import io.github.trevarj.motd.ui.theme.MotdMotion
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

private val PressIn = spring<Float>(stiffness = Spring.StiffnessMedium * 2f)
private const val MIN_TAP_PRESSURE = 0.6f

private class PressFace {
    var pressure by mutableStateOf<AnimationState<Float, AnimationVector1D>?>(null)

    val visual =
        Modifier.drawWithContent {
            val amount = pressure?.value ?: 0f
            if (amount == 0f) {
                drawContent()
            } else {
                scale(1f - 0.08f * amount) { this@drawWithContent.drawContent() }
            }
        }

    suspend fun observe(source: InteractionSource) =
        coroutineScope {
            val scale = coroutineContext[MotionDurationScale]
            val held = mutableListOf<PressInteraction.Press>()
            var motion: Job? = null
            source.interactions.collect { event ->
                when (event) {
                    is PressInteraction.Press -> {
                        if (scale?.scaleFactor == 0f) return@collect
                        held.add(event)
                        if (held.size > 1) return@collect
                    }

                    is PressInteraction.Release -> {
                        if (!held.remove(event.press) || held.isNotEmpty()) return@collect
                    }

                    is PressInteraction.Cancel -> {
                        if (!held.remove(event.press) || held.isNotEmpty()) return@collect
                    }

                    else -> {
                        return@collect
                    }
                }
                val state = pressure ?: AnimationState(0f).also { pressure = it }
                val continuing = state.isRunning
                motion?.cancelAndJoin()
                val down = event is PressInteraction.Press
                val tap = event is PressInteraction.Release && state.value < MIN_TAP_PRESSURE
                motion =
                    launch(start = CoroutineStart.UNDISPATCHED) {
                        if (down || tap) {
                            state.animateTo(1f, PressIn, sequentialAnimation = continuing) {
                                if (tap && value >= MIN_TAP_PRESSURE) cancelAnimation()
                            }
                        }
                        if (!down && state.value != 0f) {
                            state.animateTo(0f, MotdMotion.softSpring, sequentialAnimation = continuing || tap)
                        }
                    }
            }
        }
}

private data class PressIndication(
    val ink: IndicationNodeFactory,
    val face: PressFace,
) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode =
        object : DelegatingNode() {
            init {
                delegate(ink.create(interactionSource))
            }

            override fun onAttach() {
                coroutineScope.launch(start = CoroutineStart.UNDISPATCHED) { face.observe(interactionSource) }
            }

            override fun onDetach() {
                face.pressure = null
            }
        }
}

@Composable
internal fun Modifier.pressClickable(
    enabled: Boolean = true,
    role: Role? = null,
    onClick: () -> Unit,
): Modifier {
    val ink = LocalIndication.current
    val feedback =
        if (enabled && LocalLottieMotionEnabled.current && ink is IndicationNodeFactory) {
            remember(ink) { PressIndication(ink, PressFace()) }
        } else {
            null
        }
    return clickable(
        interactionSource = null,
        indication = feedback ?: ink,
        enabled = enabled,
        role = role,
        onClick = onClick,
    ).then(feedback?.face?.visual ?: Modifier)
}

@Composable
internal fun Modifier.pressFeedback(
    interactions: InteractionSource,
    enabled: Boolean,
): Modifier {
    if (!enabled || !LocalLottieMotionEnabled.current) return this
    val face = remember(interactions) { PressFace() }
    LaunchedEffect(face) { face.observe(interactions) }
    return then(face.visual)
}

@Composable
internal fun PressIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: IconButtonColors = IconButtonDefaults.iconButtonColors(),
    content: @Composable (Modifier) -> Unit,
) {
    val interactions = remember { MutableInteractionSource() }
    IconButton(onClick = onClick, modifier = modifier, enabled = enabled, colors = colors, interactionSource = interactions) {
        content(Modifier.pressFeedback(interactions, enabled))
    }
}
