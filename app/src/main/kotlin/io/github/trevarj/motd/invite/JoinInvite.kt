package io.github.trevarj.motd.invite

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.net.IDN
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Base64

private const val INVITE_VERSION_V1 = 1
private const val INVITE_VERSION_V2 = 2
private const val MAX_ENCODED_PAYLOAD = 2_048
private const val FALLBACK_URL = "https://github.com/trevarj/motd/releases/latest"
private val PIN_PATTERN = Regex("[0-9a-fA-F]{64}")
private val CHANNEL_PREFIXES = setOf('#', '&', '+', '!')

sealed interface JoinInvite {
    val v: Int
    val networkName: String
    val host: String
    val port: Int
    val tls: Boolean
    val certSha256: String?
}

/** Original channel invitation wire shape. Kept unchanged so existing QR codes remain valid. */
@Serializable
data class JoinInviteV1(
    override val v: Int = INVITE_VERSION_V1,
    override val networkName: String,
    override val host: String,
    override val port: Int,
    override val tls: Boolean = true,
    val channel: String,
    val channelKey: String? = null,
    override val certSha256: String? = null,
) : JoinInvite

/** Network onboarding that opens a DM target; [contactNick] is routing data, not identity proof. */
@Serializable
data class JoinInviteV2(
    override val v: Int = INVITE_VERSION_V2,
    override val networkName: String,
    override val host: String,
    override val port: Int,
    override val tls: Boolean = true,
    val contactNick: String,
    override val certSha256: String? = null,
) : JoinInvite

class InvalidJoinInviteException internal constructor(
    internal val reason: InvalidInviteReason,
) : IllegalArgumentException(reason.diagnostic)

internal enum class InvalidInviteReason(
    val diagnostic: String,
) {
    TOO_LARGE("invite is too large"),
    INVALID_SIZE("invalid invite size"),
    INVALID_ENCODING("invalid invite encoding"),
    INVALID_DATA("invalid invite data"),
    UNSUPPORTED_VERSION("unsupported invite version"),
    LINK_TOO_LARGE("invite link is too large"),
    INVALID_LINK("invalid invite link"),
    INVALID_PARAMETERS("invalid invite parameters"),
    NOT_MOTD_INVITE("not a motd invite"),
    MISSING_PAYLOAD("missing invite payload"),
    INVALID_NETWORK_NAME("invalid network name"),
    INVALID_SERVER_HOST("invalid server host"),
    INVALID_SERVER_PORT("invalid server port"),
    INVALID_CERTIFICATE_PIN("invalid certificate pin"),
    PLAINTEXT_CERTIFICATE_PIN("plaintext invite cannot carry a certificate pin"),
    INVALID_CHANNEL("invalid channel"),
    INVALID_CHANNEL_KEY("invalid channel key"),
    INVALID_CONTACT_NICKNAME("invalid contact nickname"),
}

/** Strict codec for QR/deep-link data. No field can contain IRC commands or line breaks. */
object JoinInviteCodec {
    private val json =
        Json {
            ignoreUnknownKeys = false
            encodeDefaults = true
        }

    fun encode(invite: JoinInvite): String {
        val serialized =
            when (val valid = validate(invite)) {
                is JoinInviteV1 -> json.encodeToString(valid)
                is JoinInviteV2 -> json.encodeToString(valid)
            }
        val encoded =
            Base64.getUrlEncoder().withoutPadding().encodeToString(
                serialized.toByteArray(StandardCharsets.UTF_8),
            )
        if (encoded.length > MAX_ENCODED_PAYLOAD) invalid(InvalidInviteReason.TOO_LARGE)
        return encoded
    }

    fun decode(encoded: String): JoinInvite {
        if (encoded.isEmpty() || encoded.length > MAX_ENCODED_PAYLOAD) invalid(InvalidInviteReason.INVALID_SIZE)
        val data =
            try {
                Base64.getUrlDecoder().decode(encoded).toString(StandardCharsets.UTF_8)
            } catch (_: IllegalArgumentException) {
                invalid(InvalidInviteReason.INVALID_ENCODING)
            }
        val invite =
            try {
                val objectValue = json.parseToJsonElement(data) as? JsonObject ?: invalid(InvalidInviteReason.INVALID_DATA)
                when (objectValue["v"]?.jsonPrimitive?.intOrNull ?: INVITE_VERSION_V1) {
                    INVITE_VERSION_V1 -> json.decodeFromString<JoinInviteV1>(data)
                    INVITE_VERSION_V2 -> json.decodeFromString<JoinInviteV2>(data)
                    else -> invalid(InvalidInviteReason.UNSUPPORTED_VERSION)
                }
            } catch (invalid: InvalidJoinInviteException) {
                throw invalid
            } catch (_: Exception) {
                invalid(InvalidInviteReason.INVALID_DATA)
            }
        return validate(invite)
    }

    fun appUri(invite: JoinInvite): String = "motd://invite?v=${encode(invite)}"

    /** HTTPS works in generic QR readers; fragment stays local to browser and carries invite for second scan. */
    fun installUri(invite: JoinInvite): String = "$FALLBACK_URL#motd-invite=${encode(invite)}"

    /** Scanner/paste fallback also accepts the compact payload code by itself. */
    fun parseScanned(raw: String): JoinInvite = runCatching { parse(raw) }.getOrElse { decode(raw.trim()) }

    /** Accepts canonical motd URI or exact GitHub Releases HTTPS envelope emitted by [installUri]. */
    fun parse(raw: String): JoinInvite {
        val trimmed = raw.trim()
        if (trimmed.length > MAX_ENCODED_PAYLOAD + 512) invalid(InvalidInviteReason.LINK_TOO_LARGE)
        val uri = runCatching { URI(trimmed) }.getOrElse { invalid(InvalidInviteReason.INVALID_LINK) }
        return when {
            uri.scheme.equals("motd", ignoreCase = true) && uri.host.equals("invite", ignoreCase = true) -> {
                val values = parseQuery(uri.rawQuery)
                if (values.keys != setOf("v") || uri.rawFragment != null) invalid(InvalidInviteReason.INVALID_PARAMETERS)
                decode(values.getValue("v"))
            }

            uri.scheme.equals("https", ignoreCase = true) && uri.host.equals("github.com", ignoreCase = true) -> {
                if (uri.rawPath != "/trevarj/motd/releases/latest" || uri.rawQuery != null || uri.userInfo != null || uri.port != -1) {
                    invalid(InvalidInviteReason.NOT_MOTD_INVITE)
                }
                val marker = "motd-invite="
                val fragment = uri.rawFragment ?: invalid(InvalidInviteReason.MISSING_PAYLOAD)
                if (!fragment.startsWith(marker)) invalid(InvalidInviteReason.INVALID_PARAMETERS)
                decode(fragment.removePrefix(marker))
            }

            else -> {
                invalid(InvalidInviteReason.NOT_MOTD_INVITE)
            }
        }
    }

    private fun parseQuery(raw: String?): Map<String, String> {
        if (raw.isNullOrEmpty()) invalid(InvalidInviteReason.MISSING_PAYLOAD)
        val pairs =
            raw.split('&').map { item ->
                val key = item.substringBefore('=', "")
                if (key.isEmpty() || '=' !in item) invalid(InvalidInviteReason.INVALID_PARAMETERS)
                key to URLDecoder.decode(item.substringAfter('='), StandardCharsets.UTF_8.name())
            }
        if (pairs.map { it.first }.distinct().size != pairs.size) invalid(InvalidInviteReason.INVALID_PARAMETERS)
        return pairs.toMap()
    }

    private fun validate(invite: JoinInvite): JoinInvite {
        val expectedVersion =
            when (invite) {
                is JoinInviteV1 -> INVITE_VERSION_V1
                is JoinInviteV2 -> INVITE_VERSION_V2
            }
        if (invite.v != expectedVersion) invalid(InvalidInviteReason.UNSUPPORTED_VERSION)
        val networkName = cleanText(invite.networkName, 80, InvalidInviteReason.INVALID_NETWORK_NAME)
        val host = validateHost(invite.host)
        if (invite.port !in 1..65535) invalid(InvalidInviteReason.INVALID_SERVER_PORT)
        val pin = invite.certSha256?.lowercase()?.also { if (!PIN_PATTERN.matches(it)) invalid(InvalidInviteReason.INVALID_CERTIFICATE_PIN) }
        if (!invite.tls && pin != null) invalid(InvalidInviteReason.PLAINTEXT_CERTIFICATE_PIN)
        return when (invite) {
            is JoinInviteV1 -> {
                val channel = cleanToken(invite.channel, 200, InvalidInviteReason.INVALID_CHANNEL)
                if (channel.firstOrNull() !in CHANNEL_PREFIXES) invalid(InvalidInviteReason.INVALID_CHANNEL)
                val key = invite.channelKey?.takeIf(String::isNotEmpty)?.let { cleanToken(it, 300, InvalidInviteReason.INVALID_CHANNEL_KEY) }
                invite.copy(
                    networkName = networkName,
                    host = host,
                    channel = channel,
                    channelKey = key,
                    certSha256 = pin,
                )
            }

            is JoinInviteV2 -> {
                val contactNick = cleanToken(invite.contactNick, 100, InvalidInviteReason.INVALID_CONTACT_NICKNAME)
                if (contactNick.firstOrNull() in CHANNEL_PREFIXES || ':' in contactNick) invalid(InvalidInviteReason.INVALID_CONTACT_NICKNAME)
                invite.copy(
                    networkName = networkName,
                    host = host,
                    contactNick = contactNick,
                    certSha256 = pin,
                )
            }
        }
    }

    private fun validateHost(raw: String): String {
        val host = cleanToken(raw.trim().removePrefix("[").removeSuffix("]"), 253, InvalidInviteReason.INVALID_SERVER_HOST)
        if (host.any { it in "/@?#" }) invalid(InvalidInviteReason.INVALID_SERVER_HOST)
        if (':' !in host) {
            val ascii = runCatching { IDN.toASCII(host) }.getOrElse { invalid(InvalidInviteReason.INVALID_SERVER_HOST) }
            if (ascii.isEmpty() || ascii.length > 253 || ascii.split('.').any { it.isEmpty() || it.length > 63 }) {
                invalid(InvalidInviteReason.INVALID_SERVER_HOST)
            }
        } else if (!host.matches(Regex("[0-9A-Fa-f:.%]+"))) {
            invalid(InvalidInviteReason.INVALID_SERVER_HOST)
        }
        return host
    }

    private fun cleanText(
        raw: String,
        maxBytes: Int,
        reason: InvalidInviteReason,
    ): String {
        val value = raw.trim()
        if (value.isEmpty() || value.hasControls() || value.toByteArray().size > maxBytes) invalid(reason)
        return value
    }

    private fun cleanToken(
        raw: String,
        maxBytes: Int,
        reason: InvalidInviteReason,
    ): String {
        val value = raw.trim()
        if (value.isEmpty() || value.hasControls() || value.any(Char::isWhitespace) || ',' in value || value.toByteArray().size > maxBytes) {
            invalid(reason)
        }
        return value
    }

    private fun String.hasControls(): Boolean = any { it.isISOControl() || it == '\r' || it == '\n' || it == '\u0000' }

    private fun invalid(reason: InvalidInviteReason): Nothing = throw InvalidJoinInviteException(reason)
}
