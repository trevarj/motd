package io.github.trevarj.motd.irc.client

import io.github.trevarj.motd.irc.proto.IrcMessage
import io.github.trevarj.motd.irc.proto.Isupport
import io.github.trevarj.motd.irc.transport.TransportConfigurationException
import java.net.IDN
import java.net.URI
import java.net.URISyntaxException

/** Persistence and retry state for the normalized physical host of one IRC route. */
interface StsPolicySession {
    suspend fun portFor(host: String): Int?

    fun requireUpgrade(
        host: String,
        port: Int,
    )

    fun secured(host: String)

    suspend fun advertised(
        host: String,
        port: Int,
        durationSeconds: Long,
    )

    suspend fun disconnected()
}

internal fun stsUpgradePort(advertised: String): Int? = stsNumber(advertised, "port", 65_535L)?.toInt()?.takeIf { it > 0 }

internal fun stsPersistenceDuration(advertised: String): Long? = stsNumber(advertised, "duration", Long.MAX_VALUE)

private fun stsNumber(
    advertised: String,
    key: String,
    maximum: Long,
): Long? {
    var result: Long? = null
    var start = 0
    while (start < advertised.length) {
        val end = advertised.indexOf(',', start).takeIf { it >= 0 } ?: advertised.length
        val keyEnd = start + key.length
        if (keyEnd <= end && advertised.startsWith(key, start) && (keyEnd == end || advertised[keyEnd] == '=')) {
            if (result != null || keyEnd + 1 >= end) return null
            var value = 0L
            for (index in keyEnd + 1 until end) {
                val digit = advertised[index] - '0'
                if (digit !in 0..9 || value > (maximum - digit) / 10) return null
                value = value * 10 + digit
            }
            result = value
        }
        if (end == advertised.length) break
        start = end + 1
    }
    return result
}

internal const val STS_CAP = "sts"

internal fun String.capabilityName(): String = trimStart('-', '=', '~').substringBefore('=')

internal fun IrcMessage.stsValue(): String? {
    val caps = params.last()
    var end = caps.length
    while (end > 0) {
        val start = caps.lastIndexOf(' ', end - 1) + 1
        val nameEnd = start + STS_CAP.length
        if (nameEnd <= end && caps.startsWith(STS_CAP, start)) {
            if (nameEnd == end) return ""
            if (caps[nameEnd] == '=') return caps.substring(nameEnd + 1, end)
        }
        end = start - 1
    }
    return null
}

internal fun IrcMessage.isLiveCapReply(
    nick: String,
    isupport: Isupport,
    allowWildcard: Boolean,
): Boolean {
    if (!isLiveNickReply()) return false
    val recipient = params.firstOrNull() ?: return false
    if (recipient == "*") {
        if (!allowWildcard) return false
    } else if (isupport.normalize(recipient) != isupport.normalize(nick)) {
        return false
    }
    return when (params.getOrNull(1)) {
        "LS" -> (params.size == 3 && params[2] != "*") || (params.size == 4 && params[2] == "*")
        "ACK", "NAK", "NEW", "DEL" -> params.size == 3
        else -> false
    }
}

internal class DialEndpoint(
    val host: String,
    val port: Int,
    val tls: Boolean,
    private val ws: URI? = null,
    private val explicitWsPort: Boolean = false,
) {
    val policyHost: String
        get() = (if (':' in host) host else IDN.toASCII(host)).removeSuffix(".").lowercase()

    val wsUrl: String?
        get() =
            ws?.let {
                buildString {
                    append(if (tls) "wss://" else "ws://")
                    if (':' in host) append('[').append(host).append(']') else append(host)
                    if (explicitWsPort) append(':').append(port)
                    append(it.rawPath)
                    it.rawQuery?.let { query -> append('?').append(query) }
                }
            }

    fun secured(port: Int): DialEndpoint {
        if (port !in 1..65535) throw TransportConfigurationException("invalid STS port")
        return DialEndpoint(host, port, tls = true, ws = ws, explicitWsPort = true)
    }
}

internal fun IrcClientConfig.dialEndpoint(): DialEndpoint {
    val url = wsUrl?.takeIf { it.isNotBlank() } ?: return DialEndpoint(host.removeSurrounding("[", "]"), port, tls)
    val ws =
        try {
            URI(url)
        } catch (_: URISyntaxException) {
            throw TransportConfigurationException("invalid WebSocket URL")
        }
    val tls =
        when (ws.scheme?.lowercase()) {
            "wss", "https" -> true
            "ws", "http", "ws+insecure" -> false
            else -> throw TransportConfigurationException("unsupported WebSocket scheme")
        }
    val authority = ws.rawAuthority ?: throw TransportConfigurationException("invalid WebSocket authority")
    if ('@' in authority || ws.rawFragment != null) throw TransportConfigurationException("invalid WebSocket authority or fragment")
    val physical =
        if (ws.host != null) {
            ws
        } else {
            // URI treats Unicode DNS names as registry-based authorities. Normalize just the
            // host; rebuilding the whole URI with its raw path would double-escape it.
            val name = authority.substringBeforeLast(':', authority)
            try {
                URI("ws://${IDN.toASCII(name)}${authority.substring(name.length)}").parseServerAuthority()
            } catch (_: URISyntaxException) {
                throw TransportConfigurationException("invalid WebSocket host")
            } catch (_: IllegalArgumentException) {
                throw TransportConfigurationException("invalid WebSocket host")
            }
        }
    val host = physical.host ?: throw TransportConfigurationException("invalid WebSocket host")
    val port =
        when {
            physical.port != -1 -> physical.port
            tls -> 443
            else -> 80
        }
    if (port !in 1..65535) throw TransportConfigurationException("invalid WebSocket port")
    return DialEndpoint(host.removeSurrounding("[", "]"), port, tls, ws, explicitWsPort = physical.port != -1)
}
