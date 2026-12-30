package io.github.trevarj.motd.ui.about

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import io.github.trevarj.motd.BuildConfig
import io.github.trevarj.motd.R
import io.github.trevarj.motd.attachment.AttachmentBackend
import io.github.trevarj.motd.ui.theme.MotdTheme
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeTrue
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
    fun updateCheckKeepsProgressAndResultsInAbout() {
        assumeFalse(BuildConfig.MOTD_PLAY)
        var update by mutableStateOf(GitHubUpdate())
        var checks = 0
        var opened: String? = null
        compose.setContent {
            MotdTheme {
                AboutContent(
                    state = AboutDiagnosticsUiState(),
                    onBack = {},
                    onDiagnosticLoggingChanged = {},
                    onExportDiagnostics = {},
                    update = update,
                    onCheckForUpdates = {
                        checks++
                        update = update.copy(checking = true)
                    },
                    onViewRelease = { opened = it },
                )
            }
        }

        val check = compose.onNodeWithTag("about_update_check")
        val release = compose.onNodeWithTag("about_update_view_release")
        release.assertDoesNotExist()
        compose.runOnIdle { assertEquals(0, checks) }
        check.assertIsDisplayed().performClick()
        check.assertIsNotEnabled()
        compose.onNodeWithText("Checking for updates…").assertIsDisplayed()

        compose.runOnIdle { update = GitHubUpdate(failed = true) }
        compose.onNodeWithText("Couldn’t check for updates. Try again.").assertIsDisplayed()
        check.assertIsEnabled().performClick()
        compose.runOnIdle { update = GitHubUpdate(hasChecked = true) }
        compose.onNodeWithText("You’re up to date.").assertIsDisplayed()
        release.assertDoesNotExist()

        check.performClick()
        compose.runOnIdle { update = GitHubUpdate(hasChecked = true, availableVersion = "0.31.7") }
        compose.onNodeWithText("0.31.7").assertIsDisplayed()
        compose.onNodeWithTag("about_update_play_download").assertDoesNotExist()
        compose.onNodeWithTag("about_update_play_restart").assertDoesNotExist()
        release.assertIsDisplayed().performClick()
        compose.onNodeWithTag("about_update_refresh").performClick()
        compose.runOnIdle {
            assertEquals("0.31.7", opened)
            assertEquals(4, checks)
        }
    }

    @Test
    fun playAboutOffersDownloadAndRestartOnlyAtTheirRespectiveStages() {
        assumeTrue(BuildConfig.MOTD_PLAY)
        var update by mutableStateOf<PlayUpdate>(PlayUpdate.Unavailable)
        var downloads = 0
        var installs = 0
        compose.setContent {
            MotdTheme {
                AboutContent(
                    state = AboutDiagnosticsUiState(),
                    onBack = {},
                    onDiagnosticLoggingChanged = {},
                    onExportDiagnostics = {},
                    update = update,
                    onCheckForUpdates = { update = PlayUpdate.Available() },
                    onDownloadUpdate = {
                        downloads++
                        update = PlayUpdate.Downloading(0.5f)
                    },
                    onInstallUpdate = { installs++ },
                )
            }
        }

        val download = compose.onNodeWithTag("about_update_play_download")
        val restart = compose.onNodeWithTag("about_update_play_restart")
        compose.onNodeWithText("You’re up to date.").assertDoesNotExist()
        compose.onNodeWithTag("about_update_check").performClick()
        compose.onNodeWithTag("about_update_view_release").assertDoesNotExist()
        restart.assertDoesNotExist()
        compose.runOnIdle { assertEquals(0, downloads) }
        download.performScrollTo().performClick()
        compose.onNodeWithTag("about_update_play_progress", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        download.assertDoesNotExist()
        restart.assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(1, downloads)
            update = PlayUpdate.Ready
        }
        restart.performScrollTo().assertIsDisplayed()
        compose.runOnIdle { assertEquals(0, installs) }
        restart.performClick()
        compose.runOnIdle { assertEquals(1, installs) }
        compose.onNodeWithTag("about_privacy_policy").performScrollTo().assertIsDisplayed()
    }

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
        compose.onNodeWithTag("about_upload_diagnostics").assertIsNotEnabled()
        progress.performScrollTo().assertIsDisplayed()

        compose.runOnIdle {
            state = state.copy(exporting = false, exportResult = ExportResult.FAILURE)
        }
        progress.assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.about_export_diagnostics_failure)).performScrollTo().assertIsDisplayed()
        export.performScrollTo().assertIsEnabled()
    }

    @Test
    fun diagnosticUploadRequiresExplicitNetworkAndConsent() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val review =
            DiagnosticUploadState.Review(
                backend = AttachmentBackend.SOJU_FILEHOST,
                sojuNetworks =
                    listOf(
                        DiagnosticUploadNetwork(7L, "Lobby", "lobby.example"),
                        DiagnosticUploadNetwork(42L, "Support", "support.example"),
                    ),
            )
        var state by mutableStateOf(AboutDiagnosticsUiState())
        val confirmations = mutableListOf<Long?>()
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                AboutContent(
                    state = state,
                    onBack = {},
                    onDiagnosticLoggingChanged = {},
                    onExportDiagnostics = {},
                    onPrepareDiagnosticUpload = { state = state.copy(upload = review) },
                    onConfirmDiagnosticUpload = { networkId ->
                        confirmations += networkId
                        state = state.copy(upload = DiagnosticUploadState.Uploading)
                    },
                    onCancelDiagnosticUpload = { state = state.copy(upload = DiagnosticUploadState.Idle) },
                )
            }
        }

        val upload = compose.onNodeWithTag("about_upload_diagnostics")
        val dialog = compose.onNodeWithTag("about_upload_diagnostics_dialog")
        val confirm = compose.onNodeWithTag("about_upload_diagnostics_confirm")
        val cancel = compose.onNodeWithTag("about_upload_diagnostics_cancel")
        upload.performScrollTo().performClick()
        compose.onNodeWithText(context.getString(R.string.about_upload_diagnostics_consent)).assertIsDisplayed()
        confirm.assertIsNotEnabled()
        compose
            .onNodeWithTag("about_upload_diagnostics_network_7")
            .performScrollTo()
            .performClick()
            .assertIsSelected()
        confirm.assertIsEnabled()
        cancel.performClick()
        dialog.assertDoesNotExist()
        compose.runOnIdle { assertEquals(emptyList<Long?>(), confirmations) }

        upload.performScrollTo().performClick()
        confirm.assertIsNotEnabled()
        compose
            .onNodeWithTag("about_upload_diagnostics_network_42")
            .performScrollTo()
            .performClick()
            .assertIsSelected()
        compose.runOnIdle { assertEquals(emptyList<Long?>(), confirmations) }
        confirm.performClick()
        dialog.assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf(42L), confirmations) }
        upload.assertIsNotEnabled()
        compose.onNodeWithTag("about_export_diagnostics").assertIsNotEnabled()
        val progress = compose.onNodeWithTag("about_upload_diagnostics_progress")
        progress.performScrollTo().assertIsDisplayed()

        cancel.performScrollTo().performClick()
        progress.assertDoesNotExist()
        upload.performScrollTo().assertIsEnabled()
    }
}
