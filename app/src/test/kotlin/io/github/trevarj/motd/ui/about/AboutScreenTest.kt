package io.github.trevarj.motd.ui.about

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import io.github.trevarj.motd.R
import io.github.trevarj.motd.ui.theme.MotdTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

class AboutScreenTest {
    @Test
    fun buildLabelIncludesVersionAndSourceCommit() {
        assertEquals("1.2.3 (abc123)", aboutBuildLabel("1.2.3", "abc123"))
    }

    @Test
    fun buildLabelPreservesUnknownSourceCommit() {
        assertEquals("1.2.3 (unknown)", aboutBuildLabel("1.2.3", "unknown"))
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w320dp-h480dp")
class AboutScreenUiTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun diagnosticExportShowsProgressAndLeavesTheFailureVisibleForRetry() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        var state by mutableStateOf(AboutDiagnosticsUiState())
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                AboutContent(
                    state = state,
                    onBack = {},
                    onDiagnosticLoggingChanged = {},
                    onExportDiagnostics = { state = state.copy(exporting = true) },
                )
            }
        }

        val export = compose.onNodeWithTag("about_export_diagnostics")
        val progress = compose.onNodeWithTag("about_export_diagnostics_progress")
        export.performScrollTo().performClick().assertIsNotEnabled()
        progress.performScrollTo().assertIsDisplayed()

        compose.runOnIdle {
            state = state.copy(exporting = false, exportResult = ExportResult.FAILURE)
        }
        progress.assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.about_export_diagnostics_failure)).performScrollTo().assertIsDisplayed()
        export.performScrollTo().assertIsEnabled()
    }
}
