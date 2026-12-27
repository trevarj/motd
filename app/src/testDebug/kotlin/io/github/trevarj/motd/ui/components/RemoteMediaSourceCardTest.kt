package io.github.trevarj.motd.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.outlined.Image
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import io.github.trevarj.motd.UiDispatcherResetRule
import io.github.trevarj.motd.ui.theme.LocalLottieMotionEnabled
import io.github.trevarj.motd.ui.theme.MotdTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RemoteMediaSourceCardTest {
    @get:Rule(order = 1)
    val uiDispatcher = UiDispatcherResetRule()

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun holdShowsOnlyTheReasonUntilMessageActionsAreRequested() {
        var retries = 0
        var actions = 0
        val reason = "The server denied access."
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                RemoteMediaSourceCard(
                    url = "https://media.invalid/private.png?token=secret",
                    icon = Icons.Outlined.Image,
                    modifier = Modifier.testTag("card"),
                    reason = reason,
                    onLongPress = { actions++ },
                    onRetry = { retries++ },
                )
            }
        }

        val card = compose.onNodeWithTag("card")
        compose.onNodeWithText(reason).assertDoesNotExist()
        card.performTouchInput { longClick() }
        compose.onNodeWithText(reason).assertIsDisplayed()
        compose.onNodeWithText("private", substring = true).assertDoesNotExist()
        compose.onNodeWithText("secret", substring = true).assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(0, actions)
            assertEquals(0, retries)
        }
        compose.onNodeWithText("Message actions").performClick()
        compose.onNodeWithText(reason).assertDoesNotExist()
        card.performTouchInput { click() }
        compose.runOnIdle {
            assertEquals(1, actions)
            assertEquals(1, retries)
        }
    }

    @Test
    fun standaloneFailureHasNoMessageActionAndRetryClearsTheOpenReason() {
        var loading by mutableStateOf(false)
        val reason = "The connection timed out."
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                CompositionLocalProvider(LocalLottieMotionEnabled provides false) {
                    RemoteMediaSourceCard(
                        url = "https://media.invalid/video.mp4",
                        icon = Icons.Filled.PlayCircle,
                        modifier = Modifier.testTag("card"),
                        loading = loading,
                        reason = reason,
                        onRetry = { loading = true },
                    )
                }
            }
        }

        compose.onNodeWithTag("card").performSemanticsAction(SemanticsActions.OnLongClick)
        compose.onNodeWithText(reason).assertIsDisplayed()
        compose.onNodeWithTag("remote_media_context_action").assertDoesNotExist()
        compose.runOnIdle { loading = true }
        compose.onNodeWithTag("remote_media_failure_sheet").assertDoesNotExist()
        compose.onNodeWithTag("card").assertHasNoClickAction()
        val progress = SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo.Indeterminate)
        compose.onNode(progress, useUnmergedTree = true).assertIsDisplayed()
        compose.runOnIdle { loading = false }
        compose.onNode(progress, useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithText(reason).assertDoesNotExist()
    }
}
