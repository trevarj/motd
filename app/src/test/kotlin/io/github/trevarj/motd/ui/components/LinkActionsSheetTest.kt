package io.github.trevarj.motd.ui.components

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import io.github.trevarj.motd.ui.theme.MotdTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS-w360dp-h640dp")
class LinkActionsSheetTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun missingBrowserLeavesTheLinkAvailableToCopy() {
        val open = mutableStateOf(true)
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                if (open.value) LinkActionsSheet(listOf("https://example.test/"), onDismiss = { open.value = false })
            }
        }

        compose.onNodeWithTag("link_action_open_browser").performClick()
        compose.onNodeWithText("No browser is available to open this link.").assertIsDisplayed()
        compose.onNodeWithTag("link_action_copy").assertIsDisplayed().performClick()
        compose.onNodeWithTag("link_action_sheet").assertDoesNotExist()
    }
}
