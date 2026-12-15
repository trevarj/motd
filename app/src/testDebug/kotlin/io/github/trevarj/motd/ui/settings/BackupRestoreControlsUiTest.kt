package io.github.trevarj.motd.ui.settings

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.core.app.ActivityOptionsCompat
import androidx.test.core.app.ApplicationProvider
import io.github.trevarj.motd.UiDispatcherResetRule
import io.github.trevarj.motd.data.backup.BackupExportMode
import io.github.trevarj.motd.data.backup.BackupImportMode
import io.github.trevarj.motd.data.backup.ConfigurationBackupRepository
import io.github.trevarj.motd.ui.theme.MotdTheme
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp")
class BackupRestoreControlsUiTest {
    @get:Rule(order = 1)
    val uiDispatcher = UiDispatcherResetRule()

    @get:Rule val compose = createComposeRule()

    @Test fun passwordField_exposesVisibilityToggle() {
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                PasswordField(
                    value = "correct horse battery staple",
                    onValueChange = {},
                    label = "Backup password",
                    modifier = Modifier.testTag("password"),
                )
            }
        }

        compose.onNodeWithContentDescription("Show password").assertIsDisplayed().performClick()
        compose.onNodeWithContentDescription("Hide password").assertIsDisplayed()
    }

    @Test fun importMode_fullRowSelectsTheOption() {
        var selected by mutableStateOf(BackupImportMode.MERGE)
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                ImportModeRow(selected = selected, onSelected = { selected = it })
            }
        }

        compose.onNodeWithTag("backup_import_mode_replace").performClick()

        compose.runOnIdle { assertEquals(BackupImportMode.REPLACE, selected) }
    }

    @Test
    fun encryptedPickerRetainsPasswordOnRecreationButCannotRestoreItAfterProcessDeath() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val submittedPasswords = mutableListOf<String?>()
        val repository =
            object : ConfigurationBackupRepository {
                override suspend fun exportToString(
                    mode: BackupExportMode,
                    password: String?,
                    nowEpochMillis: Long,
                ): String {
                    assertEquals(BackupExportMode.ENCRYPTED_WITH_CREDENTIALS, mode)
                    submittedPasswords += password
                    return "test backup"
                }

                override suspend fun preview(
                    rawDocument: String,
                    password: String?,
                    importMode: BackupImportMode,
                ) = error("No import was requested")

                override suspend fun import(
                    rawDocument: String,
                    password: String?,
                    importMode: BackupImportMode,
                ) = error("No import was requested")

                override fun isEncrypted(rawDocument: String) = error("No import was requested")
            }

        fun newViewModel() =
            BackupRestoreViewModel(repository, context, Dispatchers.Main.immediate).apply {
                writeDocument = { _, _ -> }
            }

        var launchedRequestCode = -1
        val owner =
            object : ActivityResultRegistryOwner {
                override val activityResultRegistry =
                    object : ActivityResultRegistry() {
                        override fun <I, O> onLaunch(
                            requestCode: Int,
                            contract: ActivityResultContract<I, O>,
                            input: I,
                            options: ActivityOptionsCompat?,
                        ) {
                            launchedRequestCode = requestCode
                        }
                    }
            }

        var viewModel = newViewModel()
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) {
                MotdTheme(dynamicColor = false) {
                    BackupRestoreScreen(onBack = {}, viewModel = viewModel)
                }
            }
        }
        val export = compose.onNodeWithTag("backup_export")
        val password = compose.onNodeWithTag("backup_export_password")

        fun completePicker() {
            compose.runOnIdle {
                assertTrue(
                    owner.activityResultRegistry.dispatchResult(
                        launchedRequestCode,
                        Activity.RESULT_OK,
                        Intent().setData(Uri.parse("content://backup/destination")),
                    ),
                )
            }
        }

        compose.onNodeWithTag("backup_export_with_credentials").performScrollTo().performClick()
        password.performScrollTo().performTextInput("first passphrase")
        export.performScrollTo().performClick()
        restoration.emulateSavedInstanceStateRestore()
        completePicker()

        compose.onNodeWithTag("backup_export_result").performScrollTo().assertIsDisplayed()
        export.assertIsNotEnabled()
        compose.runOnIdle { assertEquals(listOf("first passphrase"), submittedPasswords) }

        password.performScrollTo().performTextInput("second passphrase")
        export.performScrollTo().performClick()
        compose.runOnIdle { viewModel = newViewModel() }
        restoration.emulateSavedInstanceStateRestore()
        completePicker()

        password.performScrollTo().assertIsDisplayed()
        export.assertIsNotEnabled()
        compose.onNodeWithTag("backup_export_result").assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf("first passphrase"), submittedPasswords) }

        password.performTextInput("reentered passphrase")
        export.performScrollTo().performClick()
        completePicker()

        compose.onNodeWithTag("backup_export_result").performScrollTo().assertIsDisplayed()
        compose.runOnIdle { assertEquals(listOf("first passphrase", "reentered passphrase"), submittedPasswords) }
    }
}
