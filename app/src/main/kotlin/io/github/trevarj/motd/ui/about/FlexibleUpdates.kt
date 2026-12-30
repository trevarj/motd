package io.github.trevarj.motd.ui.about

import androidx.activity.result.ActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import androidx.annotation.StringRes
import dagger.BindsOptionalOf
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.components.ViewModelComponent
import io.github.trevarj.motd.R
import kotlinx.coroutines.flow.StateFlow

internal sealed interface PlayUpdate : ReleaseUpdateUiState {
    data object Checking : PlayUpdate

    data object Current : PlayUpdate

    data object Unavailable : PlayUpdate

    data object CheckFailed : PlayUpdate

    enum class Interrupted(
        @StringRes val message: Int,
    ) : PlayUpdate {
        Canceled(R.string.about_update_play_canceled),
        Failed(R.string.about_update_play_failed),
    }

    data class Available(
        val previousAttempt: Interrupted? = null,
    ) : PlayUpdate

    data class Downloading(
        val progress: Float? = null,
    ) : PlayUpdate

    data object Ready : PlayUpdate

    data object Installing : PlayUpdate

    val canCheck: Boolean
        get() = this == Current || this == Unavailable || this == CheckFailed || this is Interrupted

    @get:StringRes
    val title: Int?
        get() =
            when (this) {
                is Available -> R.string.about_update_available
                is Downloading -> R.string.about_update_play_downloading
                Ready -> R.string.about_update_play_ready
                Installing -> R.string.about_update_play_installing
                else -> null
            }
}

internal interface FlexibleUpdates {
    val state: StateFlow<PlayUpdate>

    fun onResume()

    fun onPause()

    fun check()

    fun download(launcher: ActivityResultLauncher<IntentSenderRequest>)

    fun onResult(result: ActivityResult)

    fun install()
}

@Module
@InstallIn(ViewModelComponent::class)
internal abstract class FlexibleUpdatesModule {
    @BindsOptionalOf
    abstract fun flexibleUpdates(): FlexibleUpdates
}
