package io.github.trevarj.motd.ui.chat

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.SnackbarDefaults
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarVisuals
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.trevarj.motd.ui.components.EmojiSnackbar
import io.github.trevarj.motd.ui.components.EmojiSnackbarHost
import io.github.trevarj.motd.ui.components.EmojiText
import io.github.trevarj.motd.ui.components.ToolsRise
import io.github.trevarj.motd.ui.theme.readableTextButtonColors

internal data class DraftUndoNotice(
    override val actionLabel: String,
) : SnackbarVisuals {
    override val message = ""
    override val duration = SnackbarDuration.Long
    override val withDismissAction = false
}

@Composable
internal fun TimelineFeedbackHost(host: SnackbarHostState) {
    BoxWithConstraints(Modifier.testTag("chat_feedback_host")) {
        // A short IME pane can have no usable timeline at all. Leave queued notices in the state
        // without starting Material's timeout until an action has at least one touch-target height.
        if (maxHeight >= 48.dp) {
            EmojiSnackbarHost(host) { data ->
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    when (val visuals = data.visuals) {
                        is DraftUndoNotice -> {
                            Surface(
                                modifier = Modifier.padding(horizontal = 12.dp),
                                shape = SnackbarDefaults.shape,
                                color = SnackbarDefaults.color,
                            ) {
                                TextButton(
                                    onClick = data::performAction,
                                    modifier = Modifier.testTag("chat_feedback_undo"),
                                    colors = readableTextButtonColors(background = SnackbarDefaults.color),
                                ) { EmojiText(visuals.actionLabel) }
                            }
                        }

                        is ScheduledConfirmation -> {
                            ScheduledConfirmationSnackbar(data)
                        }

                        else -> {
                            EmojiSnackbar(data, actionOnNewLine = visuals.actionLabel != null)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun timelineOverlayPadding(
    header: PaddingValues,
    composer: PaddingValues,
): PaddingValues =
    remember(header, composer) {
        // These are Scaffold's measure-updated values. Read them at layout, not on each IME frame
        // in composition. The shoulder rises above the measured composer without changing its size.
        object : PaddingValues {
            override fun calculateLeftPadding(layoutDirection: LayoutDirection) = 0.dp

            override fun calculateTopPadding() = header.calculateTopPadding()

            override fun calculateRightPadding(layoutDirection: LayoutDirection) = 0.dp

            override fun calculateBottomPadding() = composer.calculateBottomPadding() + ToolsRise
        }
    }
