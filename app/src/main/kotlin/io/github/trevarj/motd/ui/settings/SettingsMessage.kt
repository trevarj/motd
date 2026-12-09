package io.github.trevarj.motd.ui.settings

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource

sealed interface SettingsMessage {
    data class Resource(
        @StringRes val id: Int,
        val argument: String? = null,
    ) : SettingsMessage

    data class Raw(
        val value: String,
    ) : SettingsMessage
}

@Composable
internal fun SettingsMessage.text(): String =
    when (this) {
        is SettingsMessage.Resource -> if (argument == null) stringResource(id) else stringResource(id, argument)
        is SettingsMessage.Raw -> value
    }

internal class SettingsMessageException(
    @StringRes val resource: Int,
) : IllegalArgumentException()

internal fun Throwable.settingsMessage(
    @StringRes fallback: Int,
): SettingsMessage =
    when (this) {
        is SettingsMessageException -> SettingsMessage.Resource(resource)
        else -> message?.let { SettingsMessage.Raw(it) } ?: SettingsMessage.Resource(fallback)
    }
