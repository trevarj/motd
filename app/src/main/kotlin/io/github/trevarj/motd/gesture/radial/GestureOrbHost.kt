package io.github.trevarj.motd.gesture.radial

import android.content.Context
import android.view.accessibility.AccessibilityManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.systemBars
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.unit.IntOffset
import androidx.core.graphics.toColorInt
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.toRoute
import io.github.trevarj.motd.R
import io.github.trevarj.motd.data.prefs.AppearanceConfig
import io.github.trevarj.motd.data.prefs.PaletteMode
import io.github.trevarj.motd.data.prefs.customPalette
import io.github.trevarj.motd.data.prefs.paletteSelection
import io.github.trevarj.motd.data.prefs.resolvePalettePreset
import io.github.trevarj.motd.gesture.GestureAction
import io.github.trevarj.motd.gesture.GestureActionResult
import io.github.trevarj.motd.gesture.GestureNavRequest
import io.github.trevarj.motd.ui.components.LocalTransientFeedback
import io.github.trevarj.motd.ui.nav.ChannelInfoRoute
import io.github.trevarj.motd.ui.nav.ChatListRoute
import io.github.trevarj.motd.ui.nav.ChatRoute
import io.github.trevarj.motd.ui.nav.SearchRoute
import io.github.trevarj.motd.ui.nav.isChatRoutePattern
import io.github.trevarj.motd.ui.nav.openChat
import io.github.trevarj.motd.ui.theme.MotdMotion
import io.github.trevarj.motd.ui.theme.readableTextButtonColors
import io.github.trevarj.motd.ui.theme.resolvedMode
import io.github.trevarj.motd.ui.theme.themeIdentityPalette
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import io.github.trevarj.motd.ui.components.EmojiText as Text

/** How long the tab stays fully opaque after it was last touched. */
private const val ORB_IDLE_FADE_DELAY_MILLIS = 4_000L

/** Resting opacity once the tab has been left alone: present, but not part of the screen. */
private const val ORB_IDLE_ALPHA = 0.35f

/**
 * Mounts the gesture orb above the navigation graph.
 *
 * Lives outside the `NavHost` on purpose: the orb belongs to the app rather than to any destination,
 * and the navigation the menu asks for is performed here, where a `NavController` is in scope, from
 * requests the dispatcher published without one (the notification-target split in `MainActivity`).
 */
@Composable
fun GestureOrbHost(
    navController: NavHostController,
    viewModel: GestureOrbViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val reportFeedback = LocalTransientFeedback.current
    LaunchedEffect(viewModel, navController) {
        viewModel.navRequests.collect { navController.perform(it) }
    }
    LaunchedEffect(viewModel, reportFeedback) {
        viewModel.actionResults.collect { result ->
            val message =
                when (result) {
                    GestureActionResult.NeedsChatContext -> R.string.gesture_action_needs_chat
                    GestureActionResult.Unavailable -> R.string.gesture_action_unavailable
                    GestureActionResult.Done -> return@collect
                }
            reportFeedback?.invoke(message)
        }
    }
    GestureOrbSurface(
        enabled = state.enabled,
        placement = state.placement,
        accent = gestureAccent(state.appearance),
        resolveMenu = viewModel::resolveMenu,
        onExecute = viewModel::execute,
        onPlacementChange = viewModel::setPlacement,
    )
}

private class OrbPaletteSession {
    var root by mutableStateOf<RadialEntry?>(null)
}

private class OrbHold(
    val origin: Offset,
) {
    var pointer = origin
}

private class OrbCapture(
    edge: OrbEdge,
) {
    var pressed by mutableStateOf(false)
    var dragEdge by mutableStateOf(edge)
    var dragY by mutableFloatStateOf(Float.NaN)
    var hold by mutableStateOf<OrbHold?>(null)
    var anchor by mutableStateOf(Offset.Zero)
    var frame by mutableStateOf<RadialMenuState?>(null)
}

@Composable
internal fun GestureOrbSurface(
    enabled: Boolean,
    placement: OrbPlacement,
    accent: Color,
    resolveMenu: suspend () -> RadialEntry,
    onExecute: (GestureAction) -> Unit,
    onPlacementChange: (OrbPlacement) -> Unit,
    accessible: Boolean = rememberTouchExplorationEnabled(),
) {
    if (!enabled) return
    val metrics = rememberRadialMetrics()
    val haptics = LocalHapticFeedback.current
    val resolve by rememberUpdatedState(resolveMenu)
    val moreLabel = stringResource(R.string.gesture_menu_more)
    var palette by remember { mutableStateOf<OrbPaletteSession?>(null) }
    var confirmation by remember { mutableStateOf<GestureAction?>(null) }
    var optimisticPlacement by remember(placement) { mutableStateOf<OrbPlacement?>(null) }
    val dock = optimisticPlacement ?: placement
    val moveOrb: (OrbPlacement) -> Unit = { next ->
        if (next != dock) {
            optimisticPlacement = next
            onPlacementChange(next)
        }
    }
    val choose: (GestureAction) -> Unit = { action ->
        when (action) {
            GestureAction.MarkAllRead, is GestureAction.DisconnectNetwork -> confirmation = action
            else -> onExecute(action)
        }
    }

    val openPalette = palette
    LaunchedEffect(openPalette) {
        if (openPalette != null) {
            val root = resolve()
            if (palette === openPalette) openPalette.root = root
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize(), contentAlignment = AbsoluteAlignment.TopLeft) {
        val density = LocalDensity.current
        val direction = LocalLayoutDirection.current
        val screen = with(density) { Size(maxWidth.toPx(), maxHeight.toPx()) }
        val ime = WindowInsets.ime.getBottom(density)
        val bars = WindowInsets.systemBars
        val cutout = WindowInsets.displayCutout
        val safeLeft = maxOf(bars.getLeft(density, direction), cutout.getLeft(density, direction)).coerceAtMost(screen.width.roundToInt())
        val safeRight =
            (screen.width.roundToInt() - maxOf(bars.getRight(density, direction), cutout.getRight(density, direction)))
                .coerceAtLeast(safeLeft)
        val safeTop = maxOf(bars.getTop(density), cutout.getTop(density)).coerceAtMost(screen.height.roundToInt())
        val safeBottom =
            (screen.height.roundToInt() - (maxOf(bars.getBottom(density), cutout.getBottom(density)) - ime).coerceAtLeast(0))
                .coerceAtLeast(safeTop)
        val fullScreen = Size(screen.width, screen.height + ime)
        val radialScreen = Size((safeRight - safeLeft).toFloat(), screen.height)
        val radialOrigin = Offset(safeLeft.toFloat(), 0f)
        val orb = with(density) { Size(RadialDimens.OrbWidth.toPx(), RadialDimens.OrbHeight.toPx()) }
        val hit = with(density) { Size(RadialDimens.OrbTouchWidth.toPx(), RadialDimens.OrbTouchHeight.toPx()) }
        val minY = minOf(safeTop + hit.height / 2f, (safeTop + safeBottom) / 2f)
        val maxY = maxOf(safeBottom - hit.height / 2f, minY)
        val restingY = (dock.verticalFraction * fullScreen.height).coerceIn(minY, maxY)
        val touchTopLeft =
            IntOffset(
                x = if (dock.edge == OrbEdge.LEFT) safeLeft else (safeRight - hit.width).roundToInt().coerceAtLeast(safeLeft),
                y = (restingY - hit.height / 2f).roundToInt().coerceAtLeast(0),
            )
        val capture =
            remember(screen, ime, safeLeft, safeRight, safeTop, safeBottom, touchTopLeft, metrics, dock, accessible) {
                OrbCapture(dock.edge)
            }
        val openHold = capture.hold
        LaunchedEffect(capture, openHold) {
            if (openHold != null) {
                val root = resolve()
                if (capture.hold === openHold) {
                    val frame = openRadialMenu(root, openHold.origin, radialScreen, metrics, moreLabel)
                    if (openHold.pointer == openHold.origin) {
                        capture.frame = frame
                    } else {
                        val update = onRadialPointer(frame, openHold.pointer, radialScreen, metrics, moreLabel)
                        capture.frame = update.state
                        haptics.perform(update)
                    }
                }
            }
        }
        BackHandler(enabled = openHold != null) { capture.hold = null }

        var touches by remember { mutableIntStateOf(0) }
        var idle by remember { mutableStateOf(false) }
        val active = capture.pressed || openPalette != null || openHold != null
        LaunchedEffect(active, touches) {
            idle = false
            if (!active) {
                delay(ORB_IDLE_FADE_DELAY_MILLIS)
                idle = true
            }
        }
        val orbAlpha by animateFloatAsState(
            targetValue = if (idle) ORB_IDLE_ALPHA else 1f,
            animationSpec = MotdMotion.fadeOut,
            label = "gesture_orb_alpha",
        )
        val shownEdge = capture.dragEdge
        OrbTab(
            edge = shownEdge,
            alpha =
                when {
                    openHold != null -> 0f
                    active -> 1f
                    else -> orbAlpha
                },
            pressed = capture.pressed,
            modifier =
                Modifier.absoluteOffset {
                    val y = capture.dragY
                    IntOffset(
                        x = if (shownEdge == OrbEdge.LEFT) safeLeft else (safeRight - orb.width).roundToInt().coerceAtLeast(safeLeft),
                        y = ((if (y.isNaN()) restingY else y.coerceIn(minY, maxY)) - orb.height / 2f).roundToInt(),
                    )
                },
        )

        val moveAcross = stringResource(if (dock.edge == OrbEdge.LEFT) R.string.gesture_orb_move_right else R.string.gesture_orb_move_left)
        val moveUp = stringResource(R.string.gesture_orb_move_up)
        val moveDown = stringResource(R.string.gesture_orb_move_down)
        val latestMoveOrb by rememberUpdatedState(moveOrb)
        val moveActions =
            remember(dock, moveAcross, moveUp, moveDown, restingY, minY, maxY, fullScreen.height) {
                buildList {
                    add(
                        CustomAccessibilityAction(moveAcross) {
                            latestMoveOrb(dock.copy(edge = if (dock.edge == OrbEdge.LEFT) OrbEdge.RIGHT else OrbEdge.LEFT))
                            true
                        },
                    )
                    if (restingY > minY) {
                        add(
                            CustomAccessibilityAction(moveUp) {
                                val y = (restingY - fullScreen.height * 0.1f).coerceAtLeast(minY)
                                latestMoveOrb(dock.copy(verticalFraction = y / fullScreen.height))
                                true
                            },
                        )
                    }
                    if (restingY < maxY) {
                        add(
                            CustomAccessibilityAction(moveDown) {
                                val y = (restingY + fullScreen.height * 0.1f).coerceAtMost(maxY)
                                latestMoveOrb(dock.copy(verticalFraction = y / fullScreen.height))
                                true
                            },
                        )
                    }
                }
            }

        GestureOrbTouchTarget(
            origin = touchTopLeft,
            captureKey = capture,
            accessible = accessible,
            contentDescription = stringResource(R.string.gesture_orb_open),
            moveActions = moveActions,
            onClick = {
                if (capture.hold == null && palette == null) {
                    touches++
                    palette = OrbPaletteSession()
                }
            },
            onPressed = { capture.pressed = it },
            onHoldStart = { position ->
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                capture.frame = null
                val point = position - radialOrigin
                capture.anchor = point
                capture.hold = OrbHold(point)
            },
            onHoldMove = { position ->
                capture.hold?.let { hold ->
                    val point = position - radialOrigin
                    hold.pointer = point
                    capture.frame?.let { frame ->
                        val update = onRadialPointer(frame, point, radialScreen, metrics, moreLabel)
                        capture.frame = update.state
                        haptics.perform(update)
                    }
                }
            },
            onHoldEnd = {
                if (capture.hold != null) {
                    capture.hold = null
                    val release = capture.frame?.let(::onRadialRelease)
                    if (release is RadialRelease.Execute) {
                        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                        release.entry.action?.let(choose)
                    } else {
                        haptics.performHapticFeedback(HapticFeedbackType.GestureEnd)
                    }
                }
            },
            onDragMove = { position ->
                capture.dragY = position.y
                capture.dragEdge = if (position.x < screen.width / 2f) OrbEdge.LEFT else OrbEdge.RIGHT
            },
            onDragEnd = { position ->
                capture.dragY = Float.NaN
                capture.dragEdge = dock.edge
                moveOrb(placementForDrag(position, fullScreen, orb))
            },
            onCancel = {
                capture.hold = null
                capture.dragY = Float.NaN
                capture.dragEdge = dock.edge
            },
            modifier = Modifier.absoluteOffset { touchTopLeft },
        )

        AnimatedVisibility(
            visible = openHold != null,
            enter = fadeIn(MotdMotion.microFadeIn),
            exit = fadeOut(MotdMotion.fadeOut),
        ) {
            RadialMenu(
                state = capture.frame,
                anchor = capture.anchor,
                leftPadding = with(density) { safeLeft.toDp() },
                rightPadding = with(density) { (screen.width.roundToInt() - safeRight).toDp() },
                safeTop = safeTop,
                safeBottom = safeBottom,
                metrics = metrics,
                accent = accent,
            )
        }

        if (openPalette != null) {
            GestureTapPalette(
                root = openPalette.root,
                edge = dock.edge,
                anchorY = restingY.roundToInt(),
                safeLeft = safeLeft,
                safeRight = safeRight,
                safeTop = safeTop,
                safeBottom = safeBottom,
                onExecute = { action ->
                    if (palette === openPalette) {
                        palette = null
                        choose(action)
                    }
                },
                onDismiss = {
                    if (palette === openPalette) palette = null
                },
            )
        }
    }

    confirmation?.let { action ->
        val markRead = action == GestureAction.MarkAllRead
        val title = if (markRead) R.string.gesture_confirm_mark_all_read_title else R.string.gesture_confirm_disconnect_title
        val message = if (markRead) R.string.gesture_confirm_mark_all_read_message else R.string.gesture_confirm_disconnect_message
        val confirm = if (markRead) R.string.gesture_confirm_mark_all_read else R.string.gesture_confirm_disconnect
        AlertDialog(
            onDismissRequest = { confirmation = null },
            title = { Text(stringResource(title)) },
            text = { Text(stringResource(message)) },
            confirmButton = {
                TextButton(
                    colors = readableTextButtonColors(),
                    onClick = {
                        if (confirmation == action) {
                            confirmation = null
                            onExecute(action)
                        }
                    },
                ) { Text(stringResource(confirm)) }
            },
            dismissButton = {
                TextButton(colors = readableTextButtonColors(), onClick = { confirmation = null }) {
                    Text(stringResource(android.R.string.cancel))
                }
            },
        )
    }
}

/** Use the selected palette's identity rather than a stale builtin accent. */
@Composable
internal fun gestureAccent(appearance: AppearanceConfig): Color {
    val systemDark = isSystemInDarkTheme()
    val selection = appearance.paletteSelection
    val mode = selection.resolvedMode(systemDark)
    val dark = mode == PaletteMode.DARK
    val choice = selection.choiceFor(dark)
    val custom = appearance.customPalette(choice)
    if (custom != null) {
        val colors = if (dark) custom.dark else custom.light
        return remember(colors) {
            colors?.let { Color((it.nicknameColors.firstOrNull() ?: it.primary).toColorInt()) }
        } ?: MaterialTheme.colorScheme.primary
    }
    val shown = resolvePalettePreset(choice.builtin, mode, systemDark)
    val palette = remember(shown) { themeIdentityPalette(shown) }
    return palette.firstOrNull() ?: MaterialTheme.colorScheme.primary
}

/**
 * Whether a screen reader is exploring by touch.
 *
 * Observed rather than sampled once: turning TalkBack on while the app is open has to swap the orb
 * to its button form immediately, not at the next process start.
 */
@Composable
private fun rememberTouchExplorationEnabled(): Boolean {
    val context = LocalContext.current
    return produceState(initialValue = false, context) {
        val manager = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
        if (manager == null) {
            value = false
            return@produceState
        }
        value = manager.isTouchExplorationEnabled
        val listener = AccessibilityManager.TouchExplorationStateChangeListener { value = it }
        manager.addTouchExplorationStateChangeListener(listener)
        awaitDispose { manager.removeTouchExplorationStateChangeListener(listener) }
    }.value
}

private fun HapticFeedback.perform(update: RadialUpdate) {
    when (update.effect) {
        RadialEffect.FOCUS_CHANGED -> {
            // Only entering a slice ticks; leaving one for empty space is not an event worth feeling.
            if (update.state.focusedEntry != null) performHapticFeedback(HapticFeedbackType.SegmentTick)
        }

        RadialEffect.DESCENDED -> {
            performHapticFeedback(HapticFeedbackType.Confirm)
        }

        RadialEffect.POPPED -> {
            performHapticFeedback(HapticFeedbackType.SegmentTick)
        }

        RadialEffect.NONE -> {}
    }
}

/** Perform one gesture navigation request on the graph. */
private fun NavHostController.perform(request: GestureNavRequest) {
    when (request) {
        // A jump to the chat already on screen is a no-op (prefill delivery arrives through
        // ComposerDraftStore.prefillPushes, not re-entry). Any other chat must replace the open
        // one: a launchSingleTop re-navigation to an on-top ChatRoute never updates its
        // arguments, so a non-replacing jump from inside a chat would be silently swallowed.
        is GestureNavRequest.OpenChat -> {
            if (shouldPerformChatJump(currentChatBufferId(), request.bufferId)) {
                openChat(ChatRoute(request.bufferId), replaceCurrentChat = true)
            }
        }

        GestureNavRequest.OpenSearch -> {
            navigate(SearchRoute())
        }

        is GestureNavRequest.OpenChannelInfo -> {
            navigate(ChannelInfoRoute(request.bufferId))
        }

        GestureNavRequest.OpenChatList -> {
            navigate(ChatListRoute) {
                popUpTo<ChatListRoute> { inclusive = true }
            }
        }
    }
}

/** The buffer of the ChatRoute on top of the back stack, or null when another screen is on top. */
private fun NavHostController.currentChatBufferId(): Long? {
    val entry = currentBackStackEntry ?: return null
    if (!isChatRoutePattern(entry.destination.route)) return null
    return runCatching { entry.toRoute<ChatRoute>().bufferId }.getOrNull()
}

/** False only when the requested chat is the one already on top — then navigating is pure churn. */
internal fun shouldPerformChatJump(
    currentChatBufferId: Long?,
    targetBufferId: Long,
): Boolean = currentChatBufferId != targetBufferId
