package io.github.trevarj.motd.ui.about

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.os.Build
import androidx.activity.result.ActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts.StartIntentSenderForResult
import com.google.android.play.core.appupdate.AppUpdateInfo
import com.google.android.play.core.appupdate.AppUpdateManager
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.InstallException
import com.google.android.play.core.install.InstallStateUpdatedListener
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.InstallErrorCode
import com.google.android.play.core.install.model.InstallStatus
import com.google.android.play.core.install.model.UpdateAvailability
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.components.ViewModelComponent
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

@Module
@InstallIn(ViewModelComponent::class)
internal object PlayFlexibleUpdatesModule {
    @Provides
    fun flexibleUpdates(
        @ApplicationContext context: Context,
    ): FlexibleUpdates =
        PlayFlexibleUpdates(AppUpdateManagerFactory.create(context)) {
            val installer =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    context.packageManager.getInstallSourceInfo(context.packageName).installingPackageName
                } else {
                    @Suppress("DEPRECATION")
                    context.packageManager.getInstallerPackageName(context.packageName)
                }
            installer == "com.android.vending"
        }
}

internal class PlayFlexibleUpdates(
    private val manager: AppUpdateManager,
    isPlayInstall: () -> Boolean,
) : FlexibleUpdates {
    private val installedByPlay by lazy(isPlayInstall)
    private val options = AppUpdateOptions.newBuilder(AppUpdateType.FLEXIBLE).build()
    private val current = MutableStateFlow<PlayUpdate>(PlayUpdate.Checking)
    override val state = current.asStateFlow()
    private var offer: AppUpdateInfo? = null
    private var revision = 0L
    private val listener =
        InstallStateUpdatedListener { install ->
            publish(installState(install.installStatus(), install.bytesDownloaded(), install.totalBytesToDownload()))
        }

    override fun onResume() {
        manager.registerListener(listener)
        val previousAttempt =
            when (val previous = current.value) {
                is PlayUpdate.Interrupted -> previous
                is PlayUpdate.Available -> previous.previousAttempt
                else -> null
            }
        refresh(previousAttempt)
    }

    override fun onPause() {
        manager.unregisterListener(listener)
        revision++
    }

    override fun check() {
        if (current.value.canCheck) refresh()
    }

    private fun refresh(previousAttempt: PlayUpdate.Interrupted? = null) {
        publish(PlayUpdate.Checking)
        val request = revision
        manager.appUpdateInfo.addOnCompleteListener { task ->
            if (request != revision) return@addOnCompleteListener
            if (!task.isSuccessful) {
                val code = (task.exception as? InstallException)?.errorCode
                publish(
                    when (code) {
                        InstallErrorCode.ERROR_APP_NOT_OWNED,
                        InstallErrorCode.ERROR_PLAY_STORE_NOT_FOUND,
                        InstallErrorCode.ERROR_API_NOT_AVAILABLE,
                        InstallErrorCode.ERROR_INSTALL_UNAVAILABLE,
                        -> PlayUpdate.Unavailable

                        else -> PlayUpdate.CheckFailed
                    },
                )
                return@addOnCompleteListener
            }
            val info = task.result
            val availability = info.updateAvailability()
            when {
                availability == UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS -> {
                    val status = info.installStatus()
                    if (status == InstallStatus.DOWNLOADING) {
                        publish(installState(status, info.bytesDownloaded(), info.totalBytesToDownload()))
                    } else {
                        publish(installState(status, 0, 0))
                    }
                }

                availability == UpdateAvailability.UPDATE_AVAILABLE && info.isUpdateTypeAllowed(options) -> {
                    publish(PlayUpdate.Available(previousAttempt), info)
                }

                availability == UpdateAvailability.UPDATE_NOT_AVAILABLE && installedByPlay -> {
                    publish(PlayUpdate.Current)
                }

                else -> {
                    publish(PlayUpdate.Unavailable)
                }
            }
        }
    }

    override fun download(launcher: ActivityResultLauncher<IntentSenderRequest>) {
        val info = offer ?: return
        publish(PlayUpdate.Checking)
        val started =
            try {
                manager.startUpdateFlowForResult(info, launcher, options)
            } catch (_: ActivityNotFoundException) {
                false
            } catch (_: SecurityException) {
                false
            }
        if (!started) publish(PlayUpdate.Interrupted.Failed)
    }

    override fun onResult(result: ActivityResult) {
        if (current.value != PlayUpdate.Checking) return
        publish(
            when {
                result.resultCode == Activity.RESULT_OK -> PlayUpdate.Downloading()
                result.data?.hasExtra(StartIntentSenderForResult.EXTRA_SEND_INTENT_EXCEPTION) == true -> PlayUpdate.Interrupted.Failed
                result.resultCode == Activity.RESULT_CANCELED -> PlayUpdate.Interrupted.Canceled
                else -> PlayUpdate.Interrupted.Failed
            },
        )
    }

    override fun install() {
        if (current.value != PlayUpdate.Ready) return
        publish(PlayUpdate.Installing)
        manager.completeUpdate().addOnCompleteListener { task ->
            if (!task.isSuccessful && current.value == PlayUpdate.Installing) publish(PlayUpdate.Interrupted.Failed)
        }
    }

    private fun publish(
        update: PlayUpdate,
        available: AppUpdateInfo? = null,
    ) {
        revision++
        offer = available
        current.value = update
    }
}

private fun installState(
    status: Int,
    downloaded: Long,
    total: Long,
): PlayUpdate =
    when (status) {
        InstallStatus.PENDING -> PlayUpdate.Downloading()
        InstallStatus.DOWNLOADING -> PlayUpdate.Downloading(if (total > 0) (downloaded.toFloat() / total).coerceIn(0f, 1f) else null)
        InstallStatus.DOWNLOADED -> PlayUpdate.Ready
        InstallStatus.INSTALLING -> PlayUpdate.Installing
        InstallStatus.INSTALLED -> PlayUpdate.Current
        InstallStatus.CANCELED -> PlayUpdate.Interrupted.Canceled
        InstallStatus.FAILED -> PlayUpdate.Interrupted.Failed
        else -> PlayUpdate.Unavailable
    }
