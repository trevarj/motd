package io.github.trevarj.motd.ui.ai

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import io.github.trevarj.motd.R
import io.github.trevarj.motd.ai.text.TextOperation
import io.github.trevarj.motd.ai.text.TextTermination
import io.github.trevarj.motd.ai.text.TextTransformResult
import io.github.trevarj.motd.ai.translation.MlKitTranslation
import io.github.trevarj.motd.data.prefs.PaletteMode
import io.github.trevarj.motd.ui.theme.MotdTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-w411dp-h891dp")
class MlKitAttributionUiTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    @Test
    fun onlyGoogleResultsDisplayAttributionAlongsideThePreview() {
        val message = AiTextSource.TransientMessage("row", "Good morning!")
        var palette by mutableStateOf(PaletteMode.LIGHT)
        var review by mutableStateOf(
            AiTextUiState.Result(
                requestId = 1,
                source = message,
                original = message.text,
                result = TextTransformResult("Bom dia!", TextTermination.EOG),
                configurationVersion = 1,
                action = AiTextAction(TextOperation.TRANSLATE),
                translationBadge = MlKitTranslation().badge,
            ),
        )
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            val activity = controller.get()
            val description = activity.getString(R.string.ai_translation_google_badge)
            activity.setContent {
                MotdTheme(dynamicColor = false, paletteMode = palette) {
                    AiTextSheet(review, null, onGenerate = {}, onChange = {}, onDismiss = {}, onOpenSetup = {})
                }
            }
            val result = compose.onNodeWithText("Bom dia!").assertIsDisplayed()
            val attribution = compose.onNodeWithContentDescription(description).assertIsDisplayed()
            assertTrue(result.getUnclippedBoundsInRoot().bottom < attribution.getUnclippedBoundsInRoot().top)
            compose.runOnIdle { palette = PaletteMode.DARK }
            attribution.assertIsDisplayed()
            compose.runOnIdle { review = review.copy(translationBadge = null) }
            compose.onNodeWithText("Bom dia!").assertIsDisplayed()
            compose.onNodeWithContentDescription(description).assertDoesNotExist()
        } finally {
            controller.destroy()
        }
    }
}
