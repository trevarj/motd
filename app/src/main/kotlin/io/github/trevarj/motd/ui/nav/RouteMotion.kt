package io.github.trevarj.motd.ui.nav

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedContentTransitionScope.SlideDirection
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.onConsumedWindowInsetsChanged
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import io.github.trevarj.motd.ui.theme.MotdMotion

private val settle = CubicBezierEasing(0.2f, 0f, 0f, 1f)
private val drawerOpen = tween<IntOffset>(240, easing = settle)
private val drawerClose = tween<IntOffset>(280, easing = settle)
private val utilityShift = tween<IntOffset>(MotdMotion.StandardDurationMs, easing = settle)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MotdRouteHost(
    navController: NavHostController,
    modifier: Modifier = Modifier,
    startDestination: Any = ChatListRoute,
    destinations: NavGraphBuilder.() -> Unit,
) {
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val scale = rememberCoroutineScope().coroutineContext[MotionDurationScale]
    var consumed by remember { mutableStateOf(WindowInsets(0, 0, 0, 0)) }
    var width by remember { mutableIntStateOf(0) }
    val remaining = WindowInsets.safeDrawing.exclude(consumed)
    val breakpoint = with(density) { CHAT_WORKSPACE_BREAKPOINT_DP.dp.toPx() }
    val front = with(density) { 32.dp.roundToPx() }
    val rear = with(density) { 12.dp.roundToPx() }

    fun AnimatedContentTransitionScope<NavBackStackEntry>.stationary(pop: Boolean): Boolean {
        if (scale?.scaleFactor == 0f) return true
        if (!pop && initialState.destination.hasRoute<ChatRoute>() && targetState.destination.hasRoute<ChatRoute>()) return true
        if (!initialState.destination.isWorkspace() || !targetState.destination.isWorkspace()) return false
        return width - remaining.getLeft(density, direction) - remaining.getRight(density, direction) >= breakpoint
    }

    fun AnimatedContentTransitionScope<NavBackStackEntry>.enter(pop: Boolean): EnterTransition =
        when {
            stationary(pop) -> EnterTransition.None
            initialState.destination.isViewer() || targetState.destination.isViewer() -> fadeIn(MotdMotion.navigationFade)
            pop && initialState.destination.hasRoute<ChatRoute>() -> EnterTransition.None
            !pop && targetState.destination.hasRoute<ChatRoute>() -> slideIntoContainer(SlideDirection.Start, drawerOpen)
            pop -> slideIntoContainer(SlideDirection.End, utilityShift) { it.coerceIn(-rear, rear) }
            else -> slideIntoContainer(SlideDirection.Start, utilityShift) { it.coerceIn(-front, front) } + fadeIn(MotdMotion.fadeIn)
        }

    fun AnimatedContentTransitionScope<NavBackStackEntry>.exit(pop: Boolean): ExitTransition =
        when {
            stationary(pop) -> ExitTransition.None
            initialState.destination.isViewer() || targetState.destination.isViewer() -> fadeOut(MotdMotion.navigationFade)
            pop && initialState.destination.hasRoute<ChatRoute>() -> slideOutOfContainer(SlideDirection.End, drawerClose)
            !pop && targetState.destination.hasRoute<ChatRoute>() -> ExitTransition.KeepUntilTransitionsFinished
            pop -> slideOutOfContainer(SlideDirection.End, utilityShift) { it.coerceIn(-front, front) } + fadeOut(MotdMotion.fadeIn)
            else -> slideOutOfContainer(SlideDirection.Start, utilityShift) { it.coerceIn(-rear, rear) }
        }

    NavHost(
        navController = navController,
        startDestination = startDestination,
        modifier = modifier.onConsumedWindowInsetsChanged { consumed = it }.onSizeChanged { width = it.width },
        enterTransition = { enter(pop = false) },
        exitTransition = { exit(pop = false) },
        popEnterTransition = { enter(pop = true) },
        popExitTransition = { exit(pop = true) },
        predictivePopEnterTransition = { enter(pop = true) },
        predictivePopExitTransition = { exit(pop = true) },
        builder = destinations,
    )
}

private fun NavDestination.isWorkspace(): Boolean = hasRoute<ChatRoute>() || hasRoute<ChatListRoute>() || hasRoute<DickordPortalRoute>()

private fun NavDestination.isViewer(): Boolean = hasRoute<ImageViewerRoute>() || hasRoute<PhotoAlbumViewerRoute>() || hasRoute<VideoViewerRoute>()
