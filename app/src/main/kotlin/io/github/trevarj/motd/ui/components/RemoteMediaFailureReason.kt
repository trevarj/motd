package io.github.trevarj.motd.ui.components

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import coil.network.HttpException
import io.github.trevarj.motd.R
import io.github.trevarj.motd.audio.MediaAutoLoadBlocked
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

internal data class RemoteMediaFailureReason(
    @StringRes val message: Int,
    val httpStatus: Int? = null,
) {
    val channelRestriction: Boolean get() = message == R.string.chat_channel_media_over_limit || message == R.string.chat_channel_media_manual

    @Composable
    fun label(): String = if (httpStatus != null) stringResource(message, httpStatus) else stringResource(message)
}

internal fun remoteMediaFailureReason(
    error: Throwable,
    @StringRes fallback: Int = R.string.chat_media_failure_unreadable,
): RemoteMediaFailureReason {
    var failure: Throwable? = error
    repeat(8) {
        when (val cause = failure) {
            is MediaAutoLoadBlocked -> return RemoteMediaFailureReason(if (cause.overLimit) R.string.chat_channel_media_over_limit else R.string.chat_channel_media_manual)
            is HttpException -> return RemoteMediaFailureReason(R.string.chat_media_failure_http, cause.response.code)
            is SSLException -> return RemoteMediaFailureReason(R.string.chat_media_failure_tls)
            is SocketTimeoutException -> return RemoteMediaFailureReason(R.string.chat_media_failure_timeout)
            is ConnectException, is UnknownHostException -> return RemoteMediaFailureReason(R.string.chat_media_failure_unreachable)
            null -> return RemoteMediaFailureReason(fallback)
            else -> failure = cause.cause
        }
    }
    return RemoteMediaFailureReason(fallback)
}
