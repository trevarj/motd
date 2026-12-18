package io.github.trevarj.motd.ui.components

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalResources
import kotlinx.coroutines.launch

/** The global orb follows the resumed chat; its fallback belongs to the window, not a chat. */
internal class WindowFeedback {
    val fallback = SnackbarHostState()
    var chatHost: SnackbarHostState? = null

    val host: SnackbarHostState get() = chatHost ?: fallback
}

internal val LocalWindowFeedback = staticCompositionLocalOf<WindowFeedback?> { null }
internal val LocalTransientFeedback = staticCompositionLocalOf<((Int) -> Unit)?> { null }

@Composable
internal fun rememberFeedbackReporter(host: () -> SnackbarHostState): (Int) -> Unit {
    val latestHost by rememberUpdatedState(host)
    val resources by rememberUpdatedState(LocalResources.current)
    val scope = rememberCoroutineScope()
    return remember(scope) {
        { message ->
            val target = latestHost()
            scope.launch { target.showSnackbar(resources.getString(message)) }
        }
    }
}
