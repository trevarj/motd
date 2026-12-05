package io.github.trevarj.motd.irc.client

import io.github.trevarj.motd.irc.proto.IrcCaseMapping
import io.github.trevarj.motd.irc.proto.IrcMessage
import io.github.trevarj.motd.irc.transport.IrcTransport
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex

data class AccountRegistrationPolicy(
    val beforeConnect: Boolean = false,
    val customAccountName: Boolean = false,
    val emailRequired: Boolean = false,
    val minPasswordLength: Int? = null,
    val maxPasswordLength: Int? = null,
)

data class AccountRegistrationOffer(
    val nick: String,
    val policy: AccountRegistrationPolicy,
)

sealed interface AccountRegistrationResult {
    data class Success(
        val account: String,
        val message: String,
    ) : AccountRegistrationResult

    data class VerificationRequired(
        val account: String,
        val message: String,
    ) : AccountRegistrationResult
}

fun accountRegistrationPolicy(caps: Set<String>): AccountRegistrationPolicy? {
    val token = caps.firstOrNull { it == ACCOUNT_REGISTRATION_CAP || it.startsWith("$ACCOUNT_REGISTRATION_CAP=") } ?: return null
    val values = token.substringAfter('=', "").split(',').filter(String::isNotBlank)
    val map = values.associate { it.substringBefore('=') to it.substringAfter('=', "") }
    return AccountRegistrationPolicy(
        beforeConnect = "before-connect" in map,
        customAccountName = "custom-account-name" in map,
        emailRequired = "email-required" in map,
        minPasswordLength = map["min-password-length"]?.toIntOrNull()?.takeIf { it > 0 },
        maxPasswordLength = map["max-password-length"]?.toIntOrNull()?.takeIf { it > 0 },
    )
}

const val ACCOUNT_REGISTRATION_CAP = "draft/account-registration"

internal class AccountRegistrationSession(
    val transport: IrcTransport,
) {
    val commands = Mutex()
    val ready = CompletableDeferred<Boolean>()
    var earlyCaseMapping: IrcCaseMapping = IrcCaseMapping.Rfc1459

    @Volatile var pending: AccountRegistrationRequest? = null

    fun revoke() {
        val request = pending ?: return
        request.reply.completeExceptionally(IrcProtocolException(request.command, "account registration capability was withdrawn"))
    }

    fun close() {
        ready.complete(false)
        pending?.disconnect()
        pending = null
    }
}

internal class AccountRegistrationRequest(
    val command: String,
    private val account: String,
    val early: Boolean,
    private val caseMapping: IrcCaseMapping,
) {
    private val normalizedAccount = caseMapping.normalize(account)
    val reply = CompletableDeferred<AccountRegistrationReply>()

    fun disconnect() {
        reply.completeExceptionally(IrcDisconnectedException(command, null))
    }

    fun parseReply(message: IrcMessage): AccountRegistrationReply? {
        if (!message.isLiveNickReply() || "label" in message.tags) return null
        val params = message.params
        if (message.command == "FAIL" && params.size >= 3 && params[0].equals(command, ignoreCase = true)) {
            val code = params[1].uppercase()
            val addressed =
                when (code) {
                    "COMPLETE_CONNECTION_REQUIRED" -> params.size == 3
                    "NEED_NICK" -> command == "REGISTER" && params.size == 4 && params[2] == "*"
                    else -> params.size == 4 && matchesAccount(params[2])
                }
            if (addressed) {
                val retryAccount = account.takeIf { early && code == "COMPLETE_CONNECTION_REQUIRED" }
                return AccountRegistrationReply.Failure(params[1], params.last(), retryAccount)
            }
        } else if (message.command == command && params.size == 3 && matchesAccount(params[1])) {
            val result =
                when (params[0]) {
                    "SUCCESS" -> {
                        AccountRegistrationResult.Success(params[1], params[2])
                    }

                    "VERIFICATION_REQUIRED" -> {
                        if (command != "REGISTER") return null
                        AccountRegistrationResult.VerificationRequired(params[1], params[2])
                    }

                    else -> {
                        return null
                    }
                }
            return AccountRegistrationReply.Result(result)
        }
        return null
    }

    private fun matchesAccount(value: String): Boolean = caseMapping.normalize(value) == normalizedAccount
}

internal sealed interface AccountRegistrationReply {
    data class Result(
        val result: AccountRegistrationResult,
    ) : AccountRegistrationReply

    data class Failure(
        val code: String,
        val message: String,
        val retryAccount: String?,
    ) : AccountRegistrationReply
}

internal fun IrcMessage.isAccountRegistrationReply(): Boolean =
    when (command) {
        "REGISTER", "VERIFY" -> {
            true
        }

        "FAIL", "WARN", "NOTE" -> {
            params.firstOrNull().let { it.equals("REGISTER", ignoreCase = true) || it.equals("VERIFY", ignoreCase = true) }
        }

        else -> {
            false
        }
    }
