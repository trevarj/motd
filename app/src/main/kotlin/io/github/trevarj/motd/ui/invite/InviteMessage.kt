package io.github.trevarj.motd.ui.invite

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.trevarj.motd.R
import io.github.trevarj.motd.data.repo.NetworkAlreadyExistsException
import io.github.trevarj.motd.invite.InvalidInviteReason
import io.github.trevarj.motd.invite.InvalidJoinInviteException
import io.github.trevarj.motd.service.AccountRegistrationGuardException

sealed interface InviteMessage {
    data class Resource(
        @StringRes val id: Int,
    ) : InviteMessage

    data class Raw(
        val value: String,
    ) : InviteMessage
}

@Composable
internal fun InviteMessage.text(): String =
    when (this) {
        is InviteMessage.Resource -> stringResource(id)
        is InviteMessage.Raw -> value
    }

internal class InviteMessageException(
    @StringRes val resource: Int,
) : IllegalStateException()

internal fun Throwable.inviteMessage(
    @StringRes fallback: Int,
): InviteMessage =
    when (this) {
        is InviteMessageException -> InviteMessage.Resource(resource)
        is InvalidJoinInviteException -> InviteMessage.Resource(reason.messageResource())
        is AccountRegistrationGuardException -> InviteMessage.Resource(reason.messageResource())
        is NetworkAlreadyExistsException -> InviteMessage.Resource(R.string.invite_error_duplicate_network)
        else -> message?.let { InviteMessage.Raw(it) } ?: InviteMessage.Resource(fallback)
    }

@StringRes
private fun AccountRegistrationGuardException.Reason.messageResource(): Int =
    when (this) {
        AccountRegistrationGuardException.Reason.ALREADY_OPEN -> R.string.account_setup_error_already_open
        AccountRegistrationGuardException.Reason.ENDED -> R.string.account_setup_error_ended
        AccountRegistrationGuardException.Reason.NETWORK_MISSING -> R.string.invite_error_network_missing
        AccountRegistrationGuardException.Reason.UNSUPPORTED_NETWORK -> R.string.account_setup_error_unsupported_network
        AccountRegistrationGuardException.Reason.CERTIFICATE_REVIEW_REQUIRED -> R.string.account_setup_error_review_certificate
    }

@StringRes
private fun InvalidInviteReason.messageResource(): Int =
    when (this) {
        InvalidInviteReason.TOO_LARGE -> R.string.invite_error_too_large

        InvalidInviteReason.INVALID_SIZE -> R.string.invite_error_invalid_size

        InvalidInviteReason.INVALID_ENCODING -> R.string.invite_error_invalid_encoding

        InvalidInviteReason.INVALID_DATA -> R.string.invite_error_invalid_data

        InvalidInviteReason.UNSUPPORTED_VERSION -> R.string.invite_error_unsupported_version

        InvalidInviteReason.INVALID_NETWORK_NAME -> R.string.invite_error_invalid_network_name

        InvalidInviteReason.INVALID_SERVER_HOST -> R.string.invite_error_invalid_server_host

        InvalidInviteReason.INVALID_SERVER_PORT -> R.string.invite_error_invalid_server_port

        InvalidInviteReason.INVALID_CERTIFICATE_PIN -> R.string.invite_error_invalid_certificate_pin

        InvalidInviteReason.PLAINTEXT_CERTIFICATE_PIN -> R.string.invite_error_plaintext_certificate_pin

        InvalidInviteReason.INVALID_CHANNEL -> R.string.invite_error_invalid_channel

        InvalidInviteReason.INVALID_CHANNEL_KEY -> R.string.invite_error_invalid_channel_key

        InvalidInviteReason.INVALID_CONTACT_NICKNAME -> R.string.invite_error_invalid_contact_nickname

        InvalidInviteReason.LINK_TOO_LARGE,
        InvalidInviteReason.INVALID_LINK,
        InvalidInviteReason.INVALID_PARAMETERS,
        InvalidInviteReason.NOT_MOTD_INVITE,
        InvalidInviteReason.MISSING_PAYLOAD,
        -> R.string.invite_scan_invalid
    }
