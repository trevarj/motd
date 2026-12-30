package io.github.trevarj.motd.ui.about

import android.app.Activity
import android.content.Intent
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResult
import androidx.activity.result.contract.ActivityResultContracts.StartIntentSenderForResult
import androidx.test.core.app.ApplicationProvider
import com.google.android.play.core.appupdate.testing.FakeAppUpdateManager
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.InstallErrorCode
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.Optional
import com.google.android.play.core.install.model.ActivityResult as PlayResult

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PlayFlexibleUpdatesTest {
    private val manager = FakeAppUpdateManager(ApplicationProvider.getApplicationContext())
    private var updates = PlayFlexibleUpdates(manager) { true }
    private val launcher =
        Robolectric
            .buildActivity(ComponentActivity::class.java)
            .get()
            .registerForActivityResult(StartIntentSenderForResult()) { updates.onResult(it) }

    @After
    fun detach() {
        updates.onPause()
        launcher.unregister()
    }

    @Test
    fun onlyFlexibleAvailabilityEnablesAnExplicitRequest() {
        manager.setUpdateNotAvailable()
        resume()
        assertEquals(PlayUpdate.Current, updates.state.value)
        manager.setUpdateAvailable(42, AppUpdateType.IMMEDIATE)
        updates.check()
        idle()
        assertEquals(PlayUpdate.Unavailable, updates.state.value)
        updates.download(launcher)
        assertFalse(manager.isImmediateFlowVisible)
        assertFalse(manager.isConfirmationDialogVisible)

        manager.setUpdateAvailable(43, AppUpdateType.FLEXIBLE)
        updates.check()
        idle()
        assertEquals(PlayUpdate.Available(), updates.state.value)
        assertFalse(manager.isConfirmationDialogVisible)
        updates.download(launcher)
        assertTrue(manager.isConfirmationDialogVisible)
        assertFalse(manager.isImmediateFlowVisible)
    }

    @Test
    fun resumeDiscardsTheOldOfferBeforePlayReplies() {
        manager.setUpdateAvailable(42)
        resume()
        assertEquals(PlayUpdate.Available(), updates.state.value)
        updates.onPause()
        manager.setUpdateNotAvailable()
        updates.onResume()
        assertEquals(PlayUpdate.Checking, updates.state.value)
        updates.download(launcher)
        assertFalse(manager.isConfirmationDialogVisible)
        idle()
        assertEquals(PlayUpdate.Current, updates.state.value)
    }

    @Test
    fun resumeBlocksStaleRestartUntilPlayConfirmsTheDownload() {
        startDownload()
        manager.downloadCompletes()
        idle()
        assertEquals(PlayUpdate.Ready, updates.state.value)
        updates.onPause()
        updates.onResume()
        updates.install()
        assertFalse(manager.isInstallSplashScreenVisible)
        idle()
        assertEquals(PlayUpdate.Ready, updates.state.value)
        updates.install()
        assertTrue(manager.isInstallSplashScreenVisible)
    }

    @Test
    fun sideloadAndMissingOwnershipNeverReportCurrentOrFallBackToGitHub() {
        updates = PlayFlexibleUpdates(manager) { false }
        val model = ReleaseUpdateViewModel({ error("Must not open the GitHub cache") }, Optional.of(updates))
        manager.setUpdateNotAvailable()
        resume()
        assertEquals(PlayUpdate.Unavailable, model.state.value)
        manager.setInstallErrorCode(InstallErrorCode.ERROR_APP_NOT_OWNED)
        model.checkForUpdates()
        idle()
        assertEquals(PlayUpdate.Unavailable, model.state.value)
        manager.setInstallErrorCode(InstallErrorCode.ERROR_INTERNAL_ERROR)
        model.checkForUpdates()
        idle()
        assertEquals(PlayUpdate.CheckFailed, model.state.value)
        manager.setInstallErrorCode(InstallErrorCode.NO_ERROR)
        manager.setUpdateAvailable(42)
        model.checkForUpdates()
        idle()
        assertEquals(PlayUpdate.Available(), model.state.value)
        assertFalse(manager.isConfirmationDialogVisible)
    }

    @Test
    fun declinedAndFailedConsentRequireANewExplicitDownload() {
        manager.setUpdateAvailable(42)
        resume()
        for ((result, interruption) in listOf(
            ActivityResult(Activity.RESULT_CANCELED, null) to PlayUpdate.Interrupted.Canceled,
            ActivityResult(PlayResult.RESULT_IN_APP_UPDATE_FAILED, null) to PlayUpdate.Interrupted.Failed,
            ActivityResult(Activity.RESULT_CANCELED, Intent().putExtra(StartIntentSenderForResult.EXTRA_SEND_INTENT_EXCEPTION, true)) to PlayUpdate.Interrupted.Failed,
        )) {
            updates.download(launcher)
            assertTrue(manager.isConfirmationDialogVisible)
            updates.onPause()
            manager.userRejectsUpdate()
            updates.onResult(result)
            assertEquals(interruption, updates.state.value)
            updates.download(launcher)
            assertFalse(manager.isConfirmationDialogVisible)
            resume()
            assertEquals(PlayUpdate.Available(interruption), updates.state.value)
            updates.onPause()
            resume()
            assertEquals(PlayUpdate.Available(interruption), updates.state.value)
            assertFalse(manager.isConfirmationDialogVisible)
        }
    }

    @Test
    fun downloadFailureCanBeCheckedAndRequestedAgain() {
        startDownload()
        manager.downloadFails()
        idle()
        assertEquals(PlayUpdate.Interrupted.Failed, updates.state.value)
        manager.setUpdateAvailable(43)
        updates.check()
        idle()
        assertEquals(PlayUpdate.Available(), updates.state.value)
        assertFalse(manager.isConfirmationDialogVisible)
        updates.download(launcher)
        assertTrue(manager.isConfirmationDialogVisible)
    }

    @Test
    fun aFailedCompletionCanRecoverTheDownloadWithoutRestartingOnRetry() {
        startDownload()
        manager.downloadCompletes()
        idle()
        assertEquals(PlayUpdate.Ready, updates.state.value)
        manager.setInstallErrorCode(InstallErrorCode.ERROR_INTERNAL_ERROR)
        updates.install()
        idle()
        assertEquals(PlayUpdate.Interrupted.Failed, updates.state.value)
        manager.setInstallErrorCode(InstallErrorCode.NO_ERROR)
        updates.check()
        idle()
        assertEquals(PlayUpdate.Ready, updates.state.value)
        assertFalse(manager.isInstallSplashScreenVisible)
    }

    @Test
    fun listenerTracksBytesAndRecreationRecoversReadyWithoutAutoInstall() {
        startDownload()
        assertEquals(PlayUpdate.Downloading(), updates.state.value)
        manager.setTotalBytesToDownload(400)
        manager.setBytesDownloaded(100)
        idle()
        assertEquals(PlayUpdate.Downloading(0.25f), updates.state.value)
        updates.install()
        assertFalse(manager.isInstallSplashScreenVisible)

        updates.onPause()
        manager.downloadCompletes()
        idle()
        assertEquals(PlayUpdate.Downloading(0.25f), updates.state.value)
        updates = PlayFlexibleUpdates(manager) { true }
        resume()
        assertEquals(PlayUpdate.Ready, updates.state.value)
        assertFalse(manager.isInstallSplashScreenVisible)
        updates.install()
        idle()
        assertTrue(manager.isInstallSplashScreenVisible)
        assertEquals(PlayUpdate.Installing, updates.state.value)
        manager.installFails()
        idle()
        assertEquals(PlayUpdate.Interrupted.Failed, updates.state.value)
    }

    private fun startDownload() {
        manager.setUpdateAvailable(42)
        resume()
        updates.download(launcher)
        updates.onPause()
        manager.userAcceptsUpdate()
        updates.onResult(ActivityResult(Activity.RESULT_OK, null))
        resume()
        manager.downloadStarts()
        idle()
    }

    private fun resume() {
        updates.onResume()
        idle()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
}
