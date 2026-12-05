package io.github.trevarj.motd.service

import android.content.Context
import android.security.KeyChain
import io.github.trevarj.motd.data.db.ObfsMode
import io.github.trevarj.motd.data.prefs.DataStoreSettingsRepository
import io.github.trevarj.motd.irc.client.StsPolicySession
import io.github.trevarj.motd.irc.transport.IrcTransport
import io.github.trevarj.motd.irc.transport.OkioLineTransport
import io.github.trevarj.motd.irc.transport.TransportConfigurationException
import io.github.trevarj.motd.irc.transport.TransportFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.IDN
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.security.Principal
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.KeyManager
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509KeyManager

@Serializable
private data class StsPolicy(
    val host: String,
    val port: Int,
    val until: Long,
    val durationSeconds: Long = 0,
    val revision: String? = null,
)

internal fun stsHost(host: String): String {
    val key =
        host
            .trim()
            .trimEnd('.')
            .removeSurrounding("[", "]")
            .lowercase()
    return when {
        ':' in key -> "https://[$key]/".toHttpUrlOrNull()?.host ?: key
        key.any { it.code > 127 } -> runCatching { IDN.toASCII(key).lowercase() }.getOrDefault(key)
        else -> key
    }
}

internal class StsUpgrade {
    private val pending = AtomicReference<Pair<String, Int>?>(null)

    fun portFor(host: String): Int? = pending.get()?.takeIf { it.first == host }?.second

    fun require(
        host: String,
        port: Int,
    ) {
        pending.set(host to port)
    }

    fun secured(host: String) {
        pending.updateAndGet { it?.takeUnless { route -> route.first == host } }
    }
}

internal class StsPolicyStore(
    private val prefs: DataStoreSettingsRepository,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Mutex()
    private val active = mutableMapOf<String, Int>()

    fun session(upgrade: StsUpgrade): StsPolicySession = Session(upgrade)

    private fun release(revision: String) {
        active.computeIfPresent(revision) { _, count -> (count - 1).takeIf { it > 0 } }
    }

    private fun decode(raw: String?): List<StsPolicy> = raw?.let { json.decodeFromString<List<StsPolicy>>(it) }.orEmpty()

    private fun deadline(
        time: Long,
        seconds: Long,
    ): Long {
        val epochMillis = time.coerceAtLeast(0)
        return if (seconds > (Long.MAX_VALUE - epochMillis) / 1_000) Long.MAX_VALUE else epochMillis + seconds * 1_000
    }

    private inner class Session(
        private val upgrade: StsUpgrade,
    ) : StsPolicySession {
        private var receipt: String? = null

        override suspend fun portFor(host: String): Int? =
            lock.withLock {
                val key = stsHost(host)
                val policy = decode(prefs.stsPolicies()).lastOrNull { stsHost(it.host) == key }
                val isActive = policy?.revision?.let { it in active } == true
                if (policy != null && policy.port in 1..65535 && (policy.until > now() || isActive)) {
                    policy.port
                } else {
                    upgrade.portFor(key)
                }
            }

        override fun requireUpgrade(
            host: String,
            port: Int,
        ) = upgrade.require(stsHost(host), port)

        override fun secured(host: String) = upgrade.secured(stsHost(host))

        override suspend fun advertised(
            host: String,
            port: Int,
            durationSeconds: Long,
        ) {
            val key = stsHost(host)
            val receivedAt = now()
            withContext(NonCancellable) {
                lock.withLock {
                    var revision: String? = null
                    prefs.updateStsPolicies { raw ->
                        val existing = decode(raw)
                        val policies =
                            buildList(existing.size + 1) {
                                var current: StsPolicy? = null
                                for (policy in existing) {
                                    if (stsHost(policy.host) == key) current = policy else add(policy)
                                }
                                if (durationSeconds > 0) {
                                    val same = current?.takeIf { it.port == port && it.durationSeconds == durationSeconds }
                                    val next = same?.revision ?: UUID.randomUUID().toString()
                                    val until = maxOf(same?.until ?: 0, deadline(receivedAt, durationSeconds))
                                    add(StsPolicy(key, port, until, durationSeconds, next))
                                    revision = next
                                }
                            }
                        policies.takeIf { it.isNotEmpty() }?.let { json.encodeToString(it) }
                    }
                    if (receipt != revision) {
                        receipt?.let(::release)
                        revision?.let { active[it] = (active[it] ?: 0) + 1 }
                        receipt = revision
                    }
                }
            }
        }

        override suspend fun disconnected() {
            val closedAt = now()
            withContext(NonCancellable) {
                lock.withLock {
                    val revision = receipt ?: return@withLock
                    try {
                        prefs.updateStsPolicies { raw ->
                            val policies = decode(raw)
                            if (policies.none { it.revision == revision }) {
                                raw
                            } else {
                                json.encodeToString(
                                    policies.map {
                                        if (it.revision == revision) {
                                            it.copy(until = maxOf(it.until, deadline(closedAt, it.durationSeconds)))
                                        } else {
                                            it
                                        }
                                    },
                                )
                            }
                        }
                    } finally {
                        receipt = null
                        release(revision)
                    }
                }
            }
        }
    }
}

/**
 * App-side [TransportFactory] wrapping [OkioLineTransport]. For TLS it always builds an
 * [SSLContext] pairing the optional Android KeyChain client-cert [KeyManager] (SASL EXTERNAL) with
 * a per-connection [PinningTrustManager] for TOFU leaf pinning. [TransportFactory.create] sees the
 * physical endpoint after the core applies STS and reads the pin for that actual TCP/WSS dial.
 * A pinned host skips hostname verification because the exact leaf is checked; unpinned hosts
 * keep CA and hostname validation.
 */
class AppTransportFactory(
    private val appContext: Context,
    private val pinnedFor: suspend (String, Int) -> String?,
    private val clientCertAlias: String?,
    /** Called from the handshake when an untrusted/changed leaf cert is hit; lets the connection
     *  layer publish a TOFU prompt even though IrcClient flattens the failure into a state string. */
    private val onCertUntrusted: (CertUntrustedException) -> Unit = {},
    /**
     * Optional SOCKS5 proxy to tunnel through. Built per-network
     * by [ConnectionManagerImpl] from the row's obfsMode/proxyHost/proxyPort and captured here (like
     * [clientCertAlias]) so it need not thread through IrcClient. STS/pinning/hostname logic is
     * untouched: it still keys on the REAL host:port, which the proxy resolves and reaches remotely.
     */
    private val proxy: Proxy? = null,
    /**
     * A persisted proxy mode was enabled but could not be converted to a usable SOCKS endpoint.
     * This is kept separate from [proxy] so a malformed setting cannot silently become a direct
     * connection. The failure is returned from [IrcTransport.connect], where [IrcClient] already
     * maps connection errors onto its visible failed state.
     */
    private val proxyConfigurationError: String? = null,
    /**
     * Dial-phase observer forwarded to [OkioLineTransport] so the connection layer can journal how
     * long the socket (including any SOCKS/VLESS tunnel) versus the TLS handshake took. Captured
     * here like [clientCertAlias]/[proxy] so it need not thread through IrcClient; the WS transport
     * is deliberately uninstrumented (it is not on the obfuscated bouncer path). Default silent.
     */
    private val onConnectPhase: (phase: String, elapsedMs: Long) -> Unit = { _, _ -> },
) : TransportFactory {
    override suspend fun create(
        host: String,
        port: Int,
        tls: Boolean,
        wsUrl: String?,
        proxy: Proxy?,
    ): IrcTransport {
        // The per-network proxy captured at construction is the source of truth; the create() param
        // (unused by IrcClient, present for the fun-interface) takes precedence if a caller supplies one.
        val effProxy = proxy ?: this.proxy

        transportConfigurationError(wsUrl, effProxy, proxyConfigurationError)?.let {
            return ConfigurationFailureTransport(it)
        }

        val webSocket =
            wsUrl?.takeIf(String::isNotBlank)?.let {
                val httpScheme = if (tls) "https" else "http"
                "$httpScheme://${it.substringAfter("://")}".toHttpUrlOrNull()
                    ?: return ConfigurationFailureTransport("Invalid WebSocket endpoint")
            }
        if (!tls) {
            return if (webSocket == null) {
                OkioLineTransport(host, port, tls = false, proxy = effProxy, onConnectPhase = onConnectPhase)
            } else {
                WsLineTransport(url = webSocket)
            }
        }

        val pinHost = webSocket?.host ?: host
        val pinPort = webSocket?.port ?: port
        val pinned = pinnedFor(pinHost, pinPort)
        val trustManager = PinningTrustManager(pinHost, pinPort, pinned, onCertUntrusted)
        val sslContext = buildTlsContext(clientCertAlias, trustManager)
        if (webSocket != null) {
            val verifier = if (pinned == null) null else HostnameVerifier { _, _ -> true }
            return WsLineTransport(webSocket, sslContext.socketFactory, trustManager, verifier)
        }
        return OkioLineTransport(
            host,
            port,
            tls = true,
            sslContext = sslContext,
            verifyHostname = pinned == null,
            peerCertificatePinned = pinned != null,
            proxy = effProxy,
            onConnectPhase = onConnectPhase,
        )
    }

    /** SSLContext with the optional KeyChain client-cert KeyManager + the pinning trust manager. */
    private suspend fun buildTlsContext(
        alias: String?,
        trustManager: TrustManager,
    ): SSLContext {
        val keyManagers: Array<KeyManager>? =
            alias?.let {
                val km = withContext(Dispatchers.IO) { KeyChainKeyManager(appContext, it).also { m -> m.resolve() } }
                arrayOf(km)
            }
        return SSLContext.getInstance("TLS").apply { init(keyManagers, arrayOf(trustManager), null) }
    }
}

/** Orbot's default local SOCKS5 endpoint, used by the TOR obfs shortcut. */
const val ORBOT_SOCKS_HOST = "127.0.0.1"
const val ORBOT_SOCKS_PORT = 9050

/**
 * Build the [Proxy] a network row's obfuscation config implies,
 * or null for a direct connection. Pure so [ConnectionManagerImpl] can resolve it and the unit test
 * can assert the exact [Proxy] built.
 *
 * - `null`/`NONE` → null (direct).
 * - `SOCKS5`/`EMBEDDED_REALITY` → SOCKS5 at the given [proxyHost]:[proxyPort]. EMBEDDED_REALITY maps
 *   to a plain SOCKS5 for a locally-run sing-box client; the in-app core just
 *   supplies a loopback host/port through the same field.
 * - `TOR` → SOCKS5 pinned at Orbot's 127.0.0.1:9050 (host/port ignored).
 *
 * The destination is left UNRESOLVED (`createUnresolved`) so DNS is performed remotely by the proxy
 * (leak-free, `.onion`-capable) — the same rule [OkioLineTransport] applies when dialing.
 */
fun proxyForNetwork(
    obfsMode: ObfsMode?,
    proxyHost: String?,
    proxyPort: Int?,
): Proxy? =
    when (obfsMode) {
        null, ObfsMode.NONE -> {
            null
        }

        ObfsMode.TOR -> {
            Proxy(
                Proxy.Type.SOCKS,
                InetSocketAddress.createUnresolved(ORBOT_SOCKS_HOST, ORBOT_SOCKS_PORT),
            )
        }

        ObfsMode.SOCKS5, ObfsMode.EMBEDDED_REALITY -> {
            val host = proxyHost?.trim()?.ifBlank { null }
            // No usable host/port → treat as direct (defensive; the UI keeps host/port populated).
            if (host == null || proxyPort == null || proxyPort !in 1..65535) {
                null
            } else {
                Proxy(Proxy.Type.SOCKS, InetSocketAddress.createUnresolved(host, proxyPort))
            }
        }
    }

/**
 * Validate an enabled persisted proxy mode before a connection is built. This must be checked
 * alongside [proxyForNetwork]: null is a legitimate direct setting only for `NONE`, never for an
 * invalid enabled proxy. Keeping the error as data lets [AppTransportFactory] surface it through
 * the normal `IrcClientState.Failed` path instead of throwing while the connection actor is built.
 */
internal fun proxyConfigurationErrorForNetwork(
    obfsMode: ObfsMode?,
    proxyHost: String?,
    proxyPort: Int?,
): String? =
    when (obfsMode) {
        null, ObfsMode.NONE, ObfsMode.TOR -> {
            null
        }

        ObfsMode.SOCKS5, ObfsMode.EMBEDDED_REALITY -> {
            when {
                proxyHost.isNullOrBlank() -> "SOCKS5 proxy host is required"
                proxyPort == null || proxyPort !in 1..65535 -> "SOCKS5 proxy port must be between 1 and 65535"
                else -> null
            }
        }
    }

/**
 * WSS is currently implemented by OkHttp without proxy plumbing. Selecting both transports used
 * to discard [proxy] and dial WSS directly, which is a censorship-bypass and DNS-leak hazard.
 */
internal fun transportConfigurationError(
    wsUrl: String?,
    proxy: Proxy?,
    proxyConfigurationError: String?,
): String? =
    proxyConfigurationError ?: if (!wsUrl.isNullOrBlank() && proxy != null) {
        "WebSocket transport cannot be used with a SOCKS5 or Tor proxy"
    } else {
        null
    }

/** A deferred configuration error: [connect] throws inside IrcClient's existing failure boundary. */
private class ConfigurationFailureTransport(
    private val reason: String,
) : IrcTransport {
    override suspend fun connect(): Nothing = throw TransportConfigurationException(reason)

    override val incoming = kotlinx.coroutines.flow.emptyFlow<String>()

    override suspend fun send(line: String): Nothing = throw TransportConfigurationException(reason)

    override suspend fun close() = Unit
}

/**
 * [X509KeyManager] resolving the private key + chain from the Android KeyChain by alias. KeyChain
 * calls are blocking; [resolve] is invoked on the transport's IO connect path before handshake.
 */
private class KeyChainKeyManager(
    private val ctx: Context,
    private val alias: String,
) : X509KeyManager {
    @Volatile private var resolvedKey: PrivateKey? = null

    @Volatile private var resolvedChain: Array<X509Certificate>? = null

    fun resolve() {
        resolvedKey = runCatching { KeyChain.getPrivateKey(ctx, alias) }.getOrNull()
        resolvedChain = runCatching { KeyChain.getCertificateChain(ctx, alias) }.getOrNull()
    }

    override fun chooseClientAlias(
        keyType: Array<out String>?,
        issuers: Array<out Principal>?,
        socket: Socket?,
    ): String = alias

    override fun getClientAliases(
        keyType: String?,
        issuers: Array<out Principal>?,
    ): Array<String> = arrayOf(alias)

    override fun getPrivateKey(alias: String): PrivateKey? = resolvedKey

    override fun getCertificateChain(alias: String): Array<X509Certificate>? = resolvedChain

    override fun chooseServerAlias(
        keyType: String?,
        issuers: Array<out Principal>?,
        socket: Socket?,
    ): String? = null

    override fun getServerAliases(
        keyType: String?,
        issuers: Array<out Principal>?,
    ): Array<String>? = null
}
