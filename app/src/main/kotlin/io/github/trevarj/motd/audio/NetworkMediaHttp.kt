package io.github.trevarj.motd.audio

import android.os.SystemClock
import android.util.LruCache
import coil.request.ImageRequest
import io.github.trevarj.motd.data.prefs.ChannelAutoLoad
import io.github.trevarj.motd.data.repo.LinkPreviewFetchPolicy
import io.github.trevarj.motd.data.repo.LinkPreviewRepositoryImpl
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.Dns
import okhttp3.EventListener
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okio.Buffer
import okio.ForwardingSource
import okio.buffer
import java.io.IOException
import java.net.Proxy
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton
import javax.net.ssl.SSLContext

private data class NetworkMediaIdentity(
    val networkId: Long?,
)

/** Only attached to automatic timeline fetches. Explicit actions never carry this tag. */
internal class AutomaticMediaRequest(
    val lifetime: Job,
    val rule: ChannelAutoLoad?,
)

internal class MediaAutoLoadBlocked(
    val overLimit: Boolean,
) : IOException(if (overLimit) "Media exceeds automatic download limit" else "Automatic download disabled for media type")

private data class BudgetKey(
    val networkId: Long,
    val url: HttpUrl,
    val rule: ChannelAutoLoad,
)

private data class BudgetRejection(
    val overLimit: Boolean,
    val time: Long = SystemClock.elapsedRealtime(),
)

/** Keep Coil's HTTP fetcher and caches while selecting the owning IRC network route. */
fun ImageRequest.Builder.networkMediaData(
    url: String,
    networkId: Long?,
    retry: Int = 0,
): ImageRequest.Builder {
    val key = "network-media:$networkId:$url"
    return data(url)
        .tag(NetworkMediaIdentity::class.java, NetworkMediaIdentity(networkId))
        .diskCacheKey(key)
        .memoryCacheKey("$key:retry=$retry")
}

@Singleton
class NetworkMediaHttp
    @Inject
    constructor(
        private val routes: MediaRouteResolver,
        private val fetchPolicy: LinkPreviewFetchPolicy = LinkPreviewFetchPolicy(),
    ) {
        private val exchanges = ConcurrentHashMap<Call, RoutedExchange>()

        // A lazy row can be recycled many times. Do not fetch the same oversized prefix
        // on every visit; this backoff never intercepts a cache hit or an explicit tap.
        private val rejected by lazy { LruCache<BudgetKey, BudgetRejection>(128) }
        private val transport =
            OkHttpClient
                .Builder()
                .followRedirects(false)
                .followSslRedirects(false)
                .retryOnConnectionFailure(false)
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(15, TimeUnit.SECONDS)
                .build()

        val client: OkHttpClient =
            OkHttpClient
                .Builder()
                .eventListener(
                    object : EventListener() {
                        override fun canceled(call: Call) {
                            exchanges[call]?.finish(cancel = true)
                        }
                    },
                ).addInterceptor(::intercept)
                .build()

        fun callFactory(networkId: Long?): Call.Factory =
            Call.Factory { request ->
                client.newCall(
                    request
                        .newBuilder()
                        .tag(NetworkMediaIdentity::class.java, NetworkMediaIdentity(networkId))
                        .build(),
                )
            }

        private fun intercept(chain: Interceptor.Chain): Response {
            val original = chain.request()
            // Let OkHttp itself return its cache-only miss, without even acquiring a tunnel lease.
            if (original.cacheControl.onlyIfCached) return chain.proceed(original)
            val networkId = original.tag(NetworkMediaIdentity::class.java)?.networkId ?: throw IOException("Media has no owning network")
            if (original.method != "GET" && original.method != "HEAD") throw IOException("Media requests must be GET or HEAD")
            val automatic = original.tag(AutomaticMediaRequest::class.java)
            val budget = automatic?.rule?.let { BudgetKey(networkId, original.url, it) }
            if (budget != null) {
                val previous = rejected.get(budget)
                if (previous != null && SystemClock.elapsedRealtime() - previous.time < TimeUnit.MINUTES.toMillis(5)) {
                    throw MediaAutoLoadBlocked(previous.overLimit)
                }
            }
            val outer = chain.call()
            val cancellation = automatic?.lifetime?.invokeOnCompletion { outer.cancel() }
            val exchange =
                RoutedExchange {
                    cancellation?.dispose()
                    exchanges.remove(outer)
                }
            exchanges[outer] = exchange
            try {
                if (outer.isCanceled()) throw IOException("Canceled")
                val route =
                    runBlocking(exchange.routingJob) {
                        val resolved = routes.routeForNetwork(networkId) ?: throw IOException("Media network is unavailable")
                        exchange.attach(resolved)
                        resolved
                    }
                route.proxyError?.let { throw IOException(it) }
                if (route.networkId != networkId) throw IOException("Media route belongs to another network")
                // Never reuse an idle connection from another network or an earlier tunnel lease.
                val routeTransport =
                    transport
                        .newBuilder()
                        .proxy(route.proxy ?: Proxy.NO_PROXY)
                        .connectionPool(ConnectionPool(0, 5, TimeUnit.MINUTES))
                        .apply {
                            if (fetchPolicy.enforceDestinationPolicy && (route.proxy == null || route.proxy.type() == Proxy.Type.DIRECT)) {
                                dns { hostname ->
                                    Dns.SYSTEM.lookup(hostname).also { addresses ->
                                        if (addresses.any { LinkPreviewRepositoryImpl.isDisallowedAddress(it) }) {
                                            throw UnknownHostException("Media destination is not public")
                                        }
                                    }
                                }
                            }
                        }.build()
                var request = original.withoutCredentials()
                var redirects = 0
                while (true) {
                    val url = request.url.toUrl()
                    // The proxy owns hostname resolution. Direct DNS is checked at lookup above,
                    // not in a separate lookup that could race DNS rebinding before the connection.
                    if (fetchPolicy.enforceDestinationPolicy && !LinkPreviewRepositoryImpl.isAllowedDestination(url, resolveDns = false)) {
                        throw IOException("Media destination is not allowed")
                    }
                    val trustManager = route.pinningTrustManager(url)
                    val targetTransport =
                        if (trustManager == null) {
                            routeTransport
                        } else {
                            val socketFactory = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trustManager), null) }.socketFactory
                            routeTransport
                                .newBuilder()
                                .sslSocketFactory(socketFactory, trustManager)
                                .hostnameVerifier { _, _ -> true }
                                .build()
                        }
                    val call = targetTransport.newCall(request)
                    exchange.attach(call)
                    val response = call.execute()
                    if (response.code !in LinkPreviewRepositoryImpl.REDIRECT_CODES) {
                        val body = response.body
                        val routed =
                            if (budget != null && response.isSuccessful) {
                                fun reject(overLimit: Boolean): Nothing {
                                    rejected.put(budget, BudgetRejection(overLimit))
                                    // Cancel before close: OkHttp must not drain a rejected body for reuse.
                                    call.cancel()
                                    response.close()
                                    throw MediaAutoLoadBlocked(overLimit)
                                }
                                val rule = budget.rule
                                when (body.contentType()?.type) {
                                    "video" -> if (!rule.videos) reject(overLimit = false)
                                    "image" -> if (!rule.images) reject(overLimit = false)
                                }
                                if (body.contentLength() > rule.limitBytes) reject(overLimit = true)
                                exchange.body(body, rule.limitBytes) { reject(overLimit = true) }
                            } else {
                                exchange.body(body)
                            }
                        return response.newBuilder().body(routed).build()
                    }
                    // A redirect's body is not part of the preview. Avoid OkHttp's
                    // connection-reuse discard reading it outside the item budget.
                    if (budget != null && response.body.contentLength() != 0L) call.cancel()
                    request =
                        response.use {
                            if (++redirects > fetchPolicy.maxRedirects) throw IOException("Too many media redirects")
                            val location = response.header("Location") ?: throw IOException("Media redirect has no destination")
                            val next = request.url.resolve(location) ?: throw IOException("Invalid media redirect")
                            request
                                .newBuilder()
                                .url(next)
                                .build()
                                .withoutCredentials()
                        }
                }
            } catch (error: Exception) {
                exchange.finish(cancel = true)
                throw if (error is IOException) error else IOException("Could not load media using its network", error)
            }
        }
    }

private fun Request.withoutCredentials(): Request =
    newBuilder()
        .url(
            url
                .newBuilder()
                .username("")
                .password("")
                .build(),
        ).removeHeader("Authorization")
        .removeHeader("Proxy-Authorization")
        .removeHeader("Cookie")
        .removeHeader("Cookie2")
        .removeHeader("Host")
        .build()

/** The outer call has no exchange of its own, so its cancellation must reach the real streaming call. */
private class RoutedExchange(
    private val onFinish: () -> Unit,
) {
    val routingJob = Job()
    private val finished = AtomicBoolean()
    private val route = AtomicReference<NetworkMediaRoute?>()
    private val call = AtomicReference<Call?>()

    fun attach(value: NetworkMediaRoute) {
        route.set(value)
        if (finished.get()) {
            route.getAndSet(null)?.close()
            throw IOException("Canceled")
        }
    }

    fun attach(value: Call) {
        call.set(value)
        if (finished.get()) {
            call.getAndSet(null)?.cancel()
            throw IOException("Canceled")
        }
    }

    fun finish(cancel: Boolean = false) {
        if (!finished.compareAndSet(false, true)) return
        routingJob.cancel()
        val inner = call.getAndSet(null)
        if (cancel) inner?.cancel()
        try {
            route.getAndSet(null)?.close()
        } finally {
            onFinish()
        }
    }

    fun body(
        delegate: ResponseBody,
        limitBytes: Long = Long.MAX_VALUE,
        onExceeded: (() -> Nothing)? = null,
    ): ResponseBody =
        object : ResponseBody() {
            private val upstream = delegate.source()
            private val source =
                object : ForwardingSource(upstream) {
                    private var remaining = limitBytes

                    override fun read(
                        sink: Buffer,
                        byteCount: Long,
                    ): Long =
                        try {
                            if (remaining == 0L && byteCount > 0) {
                                // Exact-size bodies are valid. Never expose a byte past the cap,
                                // or turn a truncated download into a successful cache entry.
                                if (!upstream.exhausted()) checkNotNull(onExceeded).invoke()
                                finish()
                                -1L
                            } else {
                                super.read(sink, minOf(byteCount, remaining)).also {
                                    if (it == -1L) finish() else remaining -= it
                                }
                            }
                        } catch (error: IOException) {
                            finish(cancel = true)
                            throw error
                        }

                    override fun close() {
                        try {
                            // A decoder may finish before EOF on a non-cacheable stream.
                            // Do not drain the unread remainder outside the counting source.
                            if (onExceeded != null) call.get()?.cancel()
                            super.close()
                        } finally {
                            finish()
                        }
                    }
                }.buffer()

            override fun contentType() = delegate.contentType()

            override fun contentLength() = delegate.contentLength()

            override fun source() = source
        }
}
