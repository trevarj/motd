package io.github.trevarj.motd.call

import java.net.URI
import java.net.URISyntaxException
import java.net.URLDecoder
import java.util.UUID

internal enum class CallProvider(
    val label: String,
    val launchUrl: String?,
) {
    GOOGLE_MEET("Google Meet", "https://meet.google.com/"),
    ZOOM("Zoom", "https://zoom.us/"),
    SIGNAL("Signal", "https://support.signal.org/hc/articles/7860719423002-How-to-create-and-share-call-links"),
    WHATSAPP("WhatsApp", "https://faq.whatsapp.com/456694046556486/"),
    DISCORD("Discord", "https://discord.com/app"),
    BRAVE_TALK("Brave Talk", "https://talk.brave.com/"),
    FRAMATALK("Framatalk", "https://framatalk.org/abc/en/"),
    JITSI("Jitsi Meet", "https://meet.jit.si/"),
    MUMBLE("Mumble", null),
    NEXTCLOUD_TALK("Nextcloud Talk", null),
    ELEMENT_CALL("Element Call", null),
    LIVEKIT("LiveKit", "https://meet.livekit.io/"),
}

internal data class CallLink(
    val url: String,
    val host: String,
    val provider: CallProvider?,
)

internal const val CALL_LINK_PREFIX = "Call link: "

internal val configurableCallProviders =
    listOf(
        CallProvider.JITSI,
        CallProvider.NEXTCLOUD_TALK,
        CallProvider.ELEMENT_CALL,
        CallProvider.LIVEKIT,
    )

internal fun recognizeCallLink(
    url: String,
    configuredProviders: Map<CallProvider, String> = emptyMap(),
    explicit: Boolean = false,
): CallLink? {
    val uri = parseCallUri(url) ?: return null
    val host = uri.host.lowercase()
    if (uri.scheme.equals("mumble", ignoreCase = true)) {
        if (uri.rawFragment != null || params(uri.rawQuery).any { paramName(it) !in mumbleParams }) return null
        return CallLink(url, uri.displayHost(64738), CallProvider.MUMBLE)
    }
    if (!uri.scheme.equals("https", ignoreCase = true)) return null

    val path = uri.rawPath
    val dnsHost = host.removeSuffix(".")
    val builtIn = builtInProvider(host)
    val query = params(uri.rawQuery)
    val fragmentQuery = uri.rawFragment?.substringAfter('?', "")
    val safe = safePath(path)
    if (!safe && (builtIn != null || builtInProvider(dnsHost) != null)) return null
    if (dnsHost == "meet.google.com" && uri.path.trimEnd('/') == "/new") return null
    if (zoomHost.matches(dnsHost) && (zoomHostRoute.matches(uri.path) || query.any { paramName(it) in zoomHostParams })) return null
    if (dnsHost == "livekit.cloud" || dnsHost.endsWith(".livekit.cloud")) return null
    if (uri.path.trimEnd('/').endsWith("/rtc") && query.any { decode(it.substringBefore('=')) == "access_token" }) return null
    val liveKitBase = configuredProviders[CallProvider.LIVEKIT]?.let(::parseProviderBase)
    val liveKitPath = if (dnsHost == "meet.livekit.io") path else liveKitBase?.let(uri::relativePath)
    if (liveKitPath != null &&
        (!safe || liveKitEndpoint.matches(decodePath(liveKitPath)) || query.any { paramName(it) in liveKitSdkParams })
    ) {
        return null
    }
    val jitsiBase = configuredProviders[CallProvider.JITSI]?.let(::parseProviderBase)
    if ((dnsHost == "meet.jit.si" || dnsHost == "framatalk.org" || jitsiBase?.let(uri::relativePath) != null) &&
        query.any { paramName(it) == "jwt" }
    ) {
        return null
    }

    val provider =
        if (safe && !hasRedirectHint(uri.rawQuery) && !hasRedirectHint(fragmentQuery)) {
            when {
                builtIn != null -> {
                    builtIn.takeIf { uri.httpsPort() == HTTPS_PORT && it.matchesRoute(uri, path, explicit) }
                }

                teamsHost.matches(host) -> {
                    null
                }

                else -> {
                    configuredProviders.entries
                        .firstOrNull { (custom, base) ->
                            custom in configurableCallProviders && parseProviderBase(base)?.let { configured ->
                                uri.relativePath(configured)?.let { custom.matchesRoute(uri, it, explicit) }
                            } == true
                        }?.key
                }
            }
        } else {
            null
        }
    return if (provider != null || explicit) CallLink(url, uri.displayHost(HTTPS_PORT), provider) else null
}

internal fun validCallProviderBase(base: String): Boolean = parseProviderBase(base) != null

internal fun newJitsiCallLink(base: String): String? {
    parseProviderBase(base) ?: return null
    return "${base.removeSuffix("/")}/${UUID.randomUUID()}".takeIf { it.length <= MAX_CALL_URL_LENGTH }
}

private const val HTTPS_PORT = 443
private const val MAX_CALL_URL_LENGTH = 8192
private val encodedControl = Regex("%(?:[01][0-9a-f]|7f|c2%[89][0-9a-f])", RegexOption.IGNORE_CASE)
private val encodedPathDelimiter = Regex("%(?:2f|5c|25|3f|23)", RegexOption.IGNORE_CASE)
private val encodedDot = Regex("%2e", RegexOption.IGNORE_CASE)

private fun parseCallUri(url: String): URI? {
    if (url.length > MAX_CALL_URL_LENGTH || url.any { it.isWhitespace() || it.isISOControl() } ||
        encodedControl.containsMatchIn(url)
    ) {
        return null
    }
    val uri =
        try {
            URI(url)
        } catch (_: URISyntaxException) {
            return null
        }
    val host = uri.host ?: return null
    return uri.takeIf {
        uri.rawUserInfo == null && !uri.rawAuthority.endsWith(':') && '%' !in host &&
            (uri.port == -1 || uri.port in 1..65535)
    }
}

private fun parseProviderBase(base: String): URI? =
    parseCallUri(base)?.takeIf {
        it.scheme.equals("https", ignoreCase = true) && it.rawQuery == null && it.rawFragment == null && safePath(it.rawPath)
    }

private fun safePath(path: String): Boolean =
    "//" !in path && !encodedPathDelimiter.containsMatchIn(path) &&
        path.splitToSequence('/').none { segment -> encodedDot.replace(segment, ".").let { it == "." || it == ".." } }

private fun URI.httpsPort(): Int = if (port == -1) HTTPS_PORT else port

private fun URI.displayHost(defaultPort: Int): String = if (port == -1 || port == defaultPort) host else rawAuthority

private fun URI.relativePath(base: URI): String? {
    if (!host.equals(base.host, ignoreCase = true) || httpsPort() != base.httpsPort()) return null
    val prefix = base.rawPath.removeSuffix("/")
    return rawPath.takeIf { it.startsWith("$prefix/") }?.substring(prefix.length)
}

private val zoomHost = Regex("(?:[a-z0-9-]+\\.)?zoom\\.us")
private val teamsHost = Regex("teams\\.(?:microsoft\\.com|live\\.com|cloud\\.microsoft)\\.?")

private fun builtInProvider(host: String): CallProvider? =
    when (host) {
        "meet.google.com" -> CallProvider.GOOGLE_MEET
        "signal.link" -> CallProvider.SIGNAL
        "call.whatsapp.com" -> CallProvider.WHATSAPP
        "discord.com", "discord.gg" -> CallProvider.DISCORD
        "talk.brave.com" -> CallProvider.BRAVE_TALK
        "framatalk.org" -> CallProvider.FRAMATALK
        "meet.jit.si" -> CallProvider.JITSI
        "meet.livekit.io" -> CallProvider.LIVEKIT
        else -> CallProvider.ZOOM.takeIf { zoomHost.matches(host) }
    }

private val meetRoute = Regex("/[a-z]{3}-[a-z]{4}-[a-z]{3}/?")
private val zoomRoute = Regex("/(?:j/[0-9]{9,11}|wc/join/[0-9]{9,11}|wc/[0-9]{9,11}/join|my/[A-Za-z0-9_-]+(?:\\.[A-Za-z0-9_-]+)*+)/?")
private val zoomHostRoute = Regex("/(?:s|start)(?:/.*)?")
private val zoomHostParams = setOf("zak", "starturl")
private val signalKey = Regex("key=(?:[A-Za-z0-9_-]|%[0-9a-fA-F]{2})++")
private val whatsappRoute = Regex("/(?:voice|video)/[A-Za-z0-9_-]+/?")
private val discordRoute = Regex("/(?:channels/(?:[0-9]+|@me)/[0-9]+|invite/[A-Za-z0-9_-]+)/?")
private val discordInvite = Regex("/[A-Za-z0-9_-]+/?")
private val braveRoute = Regex("/[A-Za-z0-9_-]{43}")
private val jitsiRoom = Regex("[\\p{L}\\p{M}\\p{N}_ -]+")
private val jitsiReserved =
    setOf(
        "_api",
        "_unlock",
        "abc",
        "accueil",
        "api",
        "auth",
        "conference-request",
        "css",
        "fonts",
        "http-bind",
        "images",
        "lang",
        "libs",
        "login",
        "logout",
        "oauth",
        "redirect",
        "sounds",
        "static",
        "xmpp-websocket",
    )
private val nextcloudRoute = Regex("/(?:index\\.php/)?call/[a-z0-9]{4,30}/?")
private val elementRoomId = Regex("![A-Za-z0-9_-]+(?::[A-Za-z0-9.:-]+)?")
private val liveKitRoute = Regex("/rooms/(?:[A-Za-z0-9_.~-]|%[0-9a-fA-F]{2})++/?")
private val liveKitEndpoint = Regex("/(?:rtc(?:/.*)?|twirp(?:/.*)?|custom(?:/.*)?)")
private val liveKitSdkParams = setOf("token", "accesstoken", "livekiturl", "serverurl")
private val mumbleParams = setOf("title", "url", "version")
private val redirectParams = setOf("url", "continue", "dest", "destination", "next", "target", "return", "returnto", "returnurl", "parenturl", "baseurl")

private fun CallProvider.matchesRoute(
    uri: URI,
    path: String,
    explicit: Boolean,
): Boolean =
    when (this) {
        CallProvider.GOOGLE_MEET -> {
            meetRoute.matches(path)
        }

        CallProvider.ZOOM -> {
            zoomRoute.matches(path)
        }

        CallProvider.SIGNAL -> {
            (path == "/call" || path == "/call/") && signalKey.matches(uri.rawFragment.orEmpty())
        }

        CallProvider.WHATSAPP -> {
            whatsappRoute.matches(path)
        }

        CallProvider.DISCORD -> {
            explicit && if (uri.host.equals("discord.gg", ignoreCase = true)) discordInvite.matches(path) else discordRoute.matches(path)
        }

        CallProvider.BRAVE_TALK -> {
            braveRoute.matches(path)
        }

        CallProvider.FRAMATALK, CallProvider.JITSI -> {
            path.startsWith('/') &&
                decodePath(path.substring(1)).let { room ->
                    jitsiRoom.matches(room) && room.any(Char::isLetterOrDigit) && room.lowercase() !in jitsiReserved
                }
        }

        CallProvider.NEXTCLOUD_TALK -> {
            nextcloudRoute.matches(path)
        }

        CallProvider.ELEMENT_CALL -> {
            (path == "/room" || path == "/room/") && isElementInvite(uri.rawFragment.orEmpty())
        }

        CallProvider.LIVEKIT -> {
            liveKitRoute.matches(path)
        }

        CallProvider.MUMBLE -> {
            false
        }
    }

private fun isElementInvite(fragment: String): Boolean {
    val alias = fragment.substringBefore('?').removePrefix("/")
    if (!fragment.startsWith('/') || alias.isEmpty() || '/' in alias || !safePath(alias)) return false
    return fragment.substringAfter('?', "").splitToSequence('&').any {
        it.startsWith("roomId=") && elementRoomId.matches(decode(it.substringAfter('=')))
    }
}

private fun params(query: String?): Sequence<String> = query.orEmpty().splitToSequence('&', ';').filter { it.isNotEmpty() }

private fun decode(encoded: String): String = URLDecoder.decode(encoded, "UTF-8")

private fun decodePath(path: String): String = decode(path.replace("+", "%2B"))

private fun paramName(param: String): String = decode(param.substringBefore('=')).lowercase().replace("-", "").replace("_", "")

private fun hasRedirectHint(query: String?): Boolean =
    params(query).any {
        val name = paramName(it)
        name.startsWith("redirect") || name in redirectParams
    }
