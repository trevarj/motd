package io.github.trevarj.motd.data.repo

import android.os.SystemClock
import android.util.LruCache
import io.github.trevarj.motd.audio.MediaRouteResolver
import io.github.trevarj.motd.audio.NetworkMediaRoute
import io.github.trevarj.motd.data.prefs.ContentPreviewPrefs
import io.github.trevarj.motd.data.prefs.PALETTE_MAX_BYTES
import io.github.trevarj.motd.data.prefs.PaletteException
import io.github.trevarj.motd.data.prefs.decodePalette
import io.github.trevarj.motd.data.prefs.validatePalette
import io.github.trevarj.motd.di.ApplicationScope
import io.github.trevarj.motd.di.IoDispatcher
import io.github.trevarj.motd.diagnostics.DiagnosticLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URI
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.Charset
import java.nio.charset.CharsetDecoder
import java.nio.charset.CodingErrorAction
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.GZIPInputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private val metadataWhitespace = Regex("""[\s\p{Z}]+""")
private val mediaLabel = Regex("""(?:application|audio|font|image|message|model|multipart|text|video)/[\w.+-]+""", RegexOption.IGNORE_CASE)

internal fun usefulPreviewText(
    value: String?,
    url: String,
    host: String?,
    title: String? = null,
    siteName: String? = null,
): String? {
    val text = value?.trim()?.replace(metadataWhitespace, " ") ?: return null
    if (text.isEmpty() || '/' in text && mediaLabel.matches(text)) return null
    if (text.equals(host, ignoreCase = true) || text.equals(siteName, ignoreCase = true) ||
        text.trimEnd('/').equals(url.trimEnd('/'), ignoreCase = true) ||
        title != null && text.equals(title.trim().replace(metadataWhitespace, " "), ignoreCase = true)
    ) {
        return null
    }
    return text
}

internal data class PaletteLinkTarget(
    val fetchUrl: String,
    val community: Boolean,
)

private val communityPalettePath =
    Regex(
        "/trevarj/motd/(main|[0-9a-fA-F]{40})/palettes/[a-z0-9][a-z0-9-]{0,63}/[1-9][0-9]*\\.motd-palette\\.json",
    )

internal fun paletteLinkTarget(url: String): PaletteLinkTarget? {
    val uri = runCatching { URI(url) }.getOrNull() ?: return null
    if (!uri.scheme.equals("https", ignoreCase = true) || uri.host.isNullOrEmpty() ||
        uri.rawUserInfo != null || url.any(Char::isISOControl)
    ) {
        return null
    }
    val host = uri.host.lowercase()
    val path = uri.rawPath.orEmpty()
    val rawPath = if (host == "github.com") path.replaceFirst("/trevarj/motd/blob/", "/trevarj/motd/") else path
    if ((uri.port == -1 || uri.port == 443) &&
        (host == "raw.githubusercontent.com" || host == "github.com" && path.startsWith("/trevarj/motd/blob/")) &&
        communityPalettePath.matches(rawPath)
    ) {
        return PaletteLinkTarget("https://raw.githubusercontent.com$rawPath", community = true)
    }
    if (host == "github.com" && path.split('/').getOrNull(3) == "blob") return null
    if (!path.substringAfterLast('/').endsWith(".motd-palette.json", ignoreCase = true)) return null
    return PaletteLinkTarget(url.substringBefore('#'), community = false)
}

/**
 * Production fetch limits for link previews. The single relaxation flag exists for unit tests,
 * which exercise MockWebServer over cleartext loopback — exactly what the destination policy
 * forbids in production.
 */
data class LinkPreviewFetchPolicy(
    /** HTTPS-only plus loopback/private/link-local/ULA destination blocking, on every hop. */
    val enforceDestinationPolicy: Boolean = true,
    /** Whole-fetch deadline; connect/read timeouts alone cannot bound a byte-dripping server. */
    val fetchDeadlineMs: Long = 15_000,
    /** Bound on concurrently in-flight preview fetches across the process. */
    val maxConcurrentFetches: Int = 4,
    /** Manual redirect-hop cap; each hop is validated like the original URL. */
    val maxRedirects: Int = 4,
)

/** Internal signal for failures that must remain uncached and user-retryable. */
internal class RetryableLinkPreviewException(
    val classification: String,
    val status: Int? = null,
    val retryAfterMs: Long = 0,
) : IOException(classification)

// Declared web/text/media link preview. HttpURLConnection GET, 5s connect/read timeouts, HTML body
// capped at 512 KB, text body capped at 16 KB, YouTube oEmbed capped at 16 KB, and Wikipedia
// summaries capped at 128 KB. Definitive negative results live in a bounded process cache; retryable
// failures do not. Concurrent callers for the same network+URL await one shared request. HTML scanning
// remains dependency-free; metadata endpoints use the already-pinned kotlinx.serialization JSON parser.
//
// Every request is opened through the owning network's media route (never authenticated), so a
// preview for a proxied network traverses that network's proxy and fails closed — no direct
// fallback — when the proxy cannot be established or the network identity is unknown.
@Singleton
class LinkPreviewRepositoryImpl
    @Inject
    constructor(
        private val contentPreviewPrefs: ContentPreviewPrefs,
        private val routeResolver: MediaRouteResolver,
        private val fetchPolicy: LinkPreviewFetchPolicy,
        @ApplicationScope private val applicationScope: CoroutineScope,
        @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
        private val diagnostics: DiagnosticLogger = DiagnosticLogger.Noop,
    ) : LinkPreviewRepository {
        // LruCache does not permit null values, so wrap results in an Optional-ish holder.
        private val cache = LruCache<String, Holder>(CACHE_SIZE)
        private val retryAfter = LruCache<String, Long>(CACHE_SIZE)
        private val inFlight = mutableMapOf<String, Flight>()
        private val fetchPermits = Semaphore(fetchPolicy.maxConcurrentFetches)

        override fun cachedPreview(
            url: String,
            networkId: Long?,
        ): CachedLinkPreview? {
            val entry = cache.get(cacheKey(url, networkId))
            return if (entry?.isFresh() == true) CachedLinkPreview(entry.value) else null
        }

        override suspend fun preview(
            url: String,
            networkId: Long?,
        ): LinkPreview? {
            // Gate before even consulting cached metadata: disabled means neither network nor render.
            if (!contentPreviewPrefs.config.first().showLinkPreviews) return null
            val key = cacheKey(url, networkId)
            val request =
                synchronized(cache) {
                    val previous = cache.get(key)
                    if (previous != null && previous.isFresh()) return previous.value
                    inFlight[key]?.also { it.waiters++ } ?: run {
                        val until = retryAfter.get(key)
                        if (until != null) {
                            if (SystemClock.elapsedRealtime() < until) throw RetryableLinkPreviewException("retry_after")
                            retryAfter.remove(key)
                        }
                        sharedFetch(key, url, networkId, previous?.value)
                    }
                }
            val result =
                try {
                    request.result.await()
                } finally {
                    synchronized(cache) {
                        request.waiters--
                        if (request.waiters == 0 && !request.admitted) {
                            inFlight.remove(key, request)
                            request.result.cancel()
                        }
                    }
                }
            result.failure?.let { throw it }
            return result.value
        }

        /**
         * An admitted process-owned request survives one lazy row leaving composition: other rows (or a later
         * recycle of the same row) can join it, and its completed positive/negative value is retained.
         * Keyed per network as well as per URL because the route (and therefore the answer) differs.
         */
        private fun sharedFetch(
            key: String,
            url: String,
            networkId: Long?,
            previous: LinkPreview?,
        ): Flight {
            val flight = Flight()
            flight.result =
                applicationScope.async(ioDispatcher, start = CoroutineStart.LAZY) {
                    val holder =
                        try {
                            // Permit bounds concurrent work; deadline covers routing, redirects, and body reads.
                            Holder(
                                fetchPermits.withPermit {
                                    if (!contentPreviewPrefs.config.first().showLinkPreviews) return@async Holder()
                                    synchronized(cache) {
                                        if (flight.waiters == 0) return@async Holder()
                                        flight.admitted = true
                                    }
                                    withTimeout(fetchPolicy.fetchDeadlineMs) { fetchRouted(url, networkId) }
                                },
                            )
                        } catch (_: TimeoutCancellationException) {
                            Holder(failure = RetryableLinkPreviewException("deadline"))
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (retryable: RetryableLinkPreviewException) {
                            Holder(failure = retryable)
                        } catch (_: IOException) {
                            Holder(failure = RetryableLinkPreviewException("network"))
                        } catch (_: Exception) {
                            Holder(failure = RetryableLinkPreviewException("unexpected"))
                        }
                    holder.failure?.let { retryable ->
                        diagnostics.record("link_preview", "fetch_failed") {
                            mapOf(
                                "failure_class" to retryable.classification,
                                "http_status" to retryable.status,
                                "url_fingerprint" to diagnostics.fingerprint(url),
                            )
                        }
                        if (retryable.retryAfterMs > 0) retryAfter.put(key, SystemClock.elapsedRealtime() + retryable.retryAfterMs)
                        if (previous?.title == null || previous.title == textTitle(previous.url)) return@async holder
                        val retained = Holder(previous, refreshAfterMs = maxOf(WEAK_TTL_MS, retryable.retryAfterMs))
                        cache.put(key, retained)
                        return@async retained
                    }
                    cache.put(key, holder)
                    holder
                }
            inFlight[key] = flight
            flight.result.invokeOnCompletion { synchronized(cache) { inFlight.remove(key, flight) } }
            return flight
        }

        private suspend fun fetchRouted(
            url: String,
            networkId: Long?,
        ): LinkPreview? {
            // Fail closed and retry later: route identity/readiness can recover without process restart.
            if (networkId == null) throw RetryableLinkPreviewException("route_missing")
            val route = routeResolver.routeForNetwork(networkId) ?: throw RetryableLinkPreviewException("route_missing")
            return try {
                // Never fall back direct when the owning network's proxy is unavailable.
                if (route.proxyError != null) throw RetryableLinkPreviewException("proxy_unavailable")
                fetch(url, route)
            } finally {
                route.close()
            }
        }

        private suspend fun fetch(
            url: String,
            route: NetworkMediaRoute,
        ): LinkPreview? =
            suspendCancellableCoroutine { continuation ->
                val connection = AtomicReference<HttpURLConnection?>()
                val worker = AtomicReference<Job?>()
                continuation.invokeOnCancellation {
                    // HttpURLConnection reads do not reliably honor interruption. Detach the caller
                    // immediately, close asynchronously because disconnect itself may block, and bound
                    // any reluctant worker by the existing five-second socket timeout.
                    worker.get()?.cancel()
                    connection.get()?.let { conn -> applicationScope.launch(ioDispatcher) { conn.disconnect() } }
                }
                val job =
                    applicationScope.launch(ioDispatcher) {
                        try {
                            val paletteTarget = paletteLinkTarget(url)
                            if (paletteTarget != null) {
                                val result = fetchPalette(url, paletteTarget, route, connection)
                                if (continuation.isActive) continuation.resume(result)
                                return@launch
                            }
                            val youtubeUrl = youtubeOEmbedUrl(url)
                            if (youtubeUrl != null) {
                                // Watch HTML can redirect to supported_browsers; never cache that as a video.
                                val result = fetchYoutubeOEmbed(url, youtubeUrl, route, connection)
                                if (continuation.isActive) continuation.resume(result)
                                return@launch
                            }
                            // Wikimedia's summary response is purpose-built for link previews. Fall back to
                            // the ordinary HTML parser when a page or language edition does not expose it.
                            val summaryUrl = wikipediaSummaryUrl(url)
                            val summary =
                                if (summaryUrl == null) {
                                    null
                                } else {
                                    try {
                                        fetchWikipediaSummary(url, summaryUrl, route, connection)
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } catch (_: Exception) {
                                        // A summary outage must not suppress metadata available from the page.
                                        if (!isActive) return@launch
                                        null
                                    }
                                }
                            if (!isActive) return@launch
                            val result = summary ?: fetchGenericPreview(url, route, connection)
                            if (continuation.isActive) continuation.resume(result)
                        } catch (error: Exception) {
                            if (continuation.isActive) continuation.resumeWithException(error)
                        }
                    }
                worker.set(job)
                if (!continuation.isActive) {
                    job.cancel()
                    connection.get()?.let { conn -> applicationScope.launch(ioDispatcher) { conn.disconnect() } }
                }
            }

        private fun fetchPalette(
            originalUrl: String,
            target: PaletteLinkTarget,
            route: NetworkMediaRoute,
            connection: AtomicReference<HttpURLConnection?>,
        ): LinkPreview? =
            request(target.fetchUrl, JSON_ACCEPT, route, connection, exactDestination = target.fetchUrl.takeIf { target.community }) { conn ->
                if (!hasSupportedContentEncoding(conn)) return@request null
                val bytes = conn.readCappedBody(PALETTE_MAX_BYTES + 1)
                val palette =
                    try {
                        decodePalette(bytes).also { if (target.community) validatePalette(it, requireBothModes = true) }
                    } catch (_: PaletteException) {
                        return@request null
                    }
                LinkPreview(
                    url = originalUrl,
                    title = palette.name,
                    description = null,
                    imageUrl = null,
                    siteName = URL(originalUrl).host,
                    kind = LinkPreviewKind.PALETTE,
                    palette = palette,
                )
            }

        private fun fetchYoutubeOEmbed(
            videoUrl: String,
            oEmbedUrl: String,
            route: NetworkMediaRoute,
            connection: AtomicReference<HttpURLConnection?>,
        ): LinkPreview? =
            request(oEmbedUrl, JSON_ACCEPT, route, connection) { conn ->
                val contentType = conn.getHeaderField("Content-Type")
                if (mediaType(contentType) != "application/json" || !hasSupportedContentEncoding(conn)) {
                    return@request null
                }
                parseYoutubeOEmbed(videoUrl, conn.readCappedBody(YOUTUBE_MAX_BYTES).toString(Charsets.UTF_8))
            }

        private fun fetchWikipediaSummary(
            articleUrl: String,
            summaryUrl: String,
            route: NetworkMediaRoute,
            connection: AtomicReference<HttpURLConnection?>,
        ): LinkPreview? =
            request(summaryUrl, JSON_ACCEPT, route, connection) { conn ->
                val contentType = conn.getHeaderField("Content-Type")
                if (contentType?.substringBefore(';')?.trim()?.equals("application/json", ignoreCase = true) != true ||
                    !hasSupportedContentEncoding(conn)
                ) {
                    return@request null
                }
                val bytes = conn.readCappedBody(WIKIPEDIA_MAX_BYTES)
                parseWikipediaSummary(articleUrl, decodeBody(bytes, contentType))
            }

        private fun fetchGenericPreview(
            url: String,
            route: NetworkMediaRoute,
            connection: AtomicReference<HttpURLConnection?>,
        ): LinkPreview? =
            request(url, GENERIC_ACCEPT, route, connection) { conn ->
                if (!hasSupportedContentEncoding(conn)) return@request null
                val contentType = conn.getHeaderField("Content-Type")
                val finalUrl = conn.url.toString()
                if (mediaType(contentType).startsWith("image/")) {
                    return@request LinkPreview(
                        url = finalUrl,
                        title = textTitle(finalUrl),
                        description = contentType?.substringBefore(';')?.trim(),
                        imageUrl = finalUrl,
                        isDirectImage = true,
                        siteName = conn.url.host,
                        kind = LinkPreviewKind.WEB,
                    )
                }
                val declared = responseKind(contentType)
                val generic = isGenericContentType(contentType)
                if (!generic && (declared == LinkPreviewKind.VIDEO || declared == LinkPreviewKind.FILE)) {
                    // MIME identifies the video; playback resolves any expiring redirect from the chat link.
                    return@request filePreview(if (declared == LinkPreviewKind.VIDEO) url else finalUrl, contentType, declared)
                }
                if (!generic && declared == null) return@request null
                if (declared == LinkPreviewKind.TEXT) {
                    return@request parseTextPreview(finalUrl, decodeBody(conn.readCappedBody(TEXT_MAX_BYTES), contentType))
                }
                conn.decodedStream().use { readWebPreview(it, finalUrl, contentType, url) }
            }

        private fun <T> request(
            url: String,
            accept: String,
            route: NetworkMediaRoute,
            connection: AtomicReference<HttpURLConnection?>,
            exactDestination: String? = null,
            read: (HttpURLConnection) -> T?,
        ): T? {
            var current = url
            var redirects = 0
            while (true) {
                if (exactDestination != null && current != exactDestination) return null
                val parsed = runCatching { URL(current) }.getOrNull() ?: return null
                // Validate every hop. Proxy routes never resolve target hostnames locally.
                if (fetchPolicy.enforceDestinationPolicy &&
                    !validateDestination(parsed, resolveDns = route.proxy == null)
                ) {
                    return null
                }
                // The route can attach a Basic SASL header; previews are always opened
                // unauthenticated so credentials can never travel to an arbitrary host.
                val conn =
                    route.open(current).apply {
                        requestMethod = "GET"
                        connectTimeout = TIMEOUT_MS
                        readTimeout = TIMEOUT_MS
                        instanceFollowRedirects = false
                        setRequestProperty("Accept", accept)
                        setRequestProperty("Accept-Encoding", "identity")
                        setRequestProperty("User-Agent", USER_AGENT)
                    }
                connection.set(conn)
                val next: String
                try {
                    conn.connect()
                    val code = conn.responseCode
                    when {
                        code in 200..299 -> {
                            return read(conn)
                        }

                        code in REDIRECT_CODES -> {
                            val location = conn.getHeaderField("Location") ?: return null
                            next = runCatching { URL(parsed, location).toString() }.getOrNull() ?: return null
                        }

                        code == 404 || code == 410 || code in PERMANENT_HTTP_CODES -> {
                            return null
                        }

                        else -> {
                            throw RetryableLinkPreviewException("http_status", code, conn.retryAfterMs())
                        }
                    }
                } finally {
                    connection.compareAndSet(conn, null)
                    conn.disconnect()
                }
                if (++redirects > fetchPolicy.maxRedirects) return null
                current = next
            }
        }

        private fun HttpURLConnection.retryAfterMs(): Long {
            val value = getHeaderField("Retry-After")?.trim() ?: return 0
            val delay = value.toLongOrNull()?.let { TimeUnit.SECONDS.toMillis(it) } ?: (getHeaderFieldDate("Retry-After", 0) - System.currentTimeMillis())
            return delay.coerceIn(0, TimeUnit.DAYS.toMillis(1))
        }

        private fun HttpURLConnection.decodedStream(): InputStream =
            if (getHeaderField("Content-Encoding").equals("gzip", ignoreCase = true)) {
                GZIPInputStream(inputStream)
            } else {
                inputStream
            }

        private fun HttpURLConnection.readCappedBody(max: Int): ByteArray = decodedStream().use { it.readCappedBytes(ByteArray(max)) }

        private fun hasSupportedContentEncoding(connection: HttpURLConnection): Boolean =
            connection.getHeaderField("Content-Encoding").isNullOrBlank() ||
                connection.getHeaderField("Content-Encoding").equals("identity", ignoreCase = true) ||
                connection.getHeaderField("Content-Encoding").equals("gzip", ignoreCase = true)

        companion object {
            private const val CACHE_SIZE = 256
            private const val WEAK_TTL_MS = 15 * 60_000L
            private const val NEGATIVE_TTL_MS = 60 * 60_000L
            private const val TIMEOUT_MS = 5_000
            private const val HTML_MAX_BYTES = 512 * 1024
            private const val TEXT_MAX_BYTES = 16 * 1024
            private const val WIKIPEDIA_MAX_BYTES = 128 * 1024
            private const val YOUTUBE_MAX_BYTES = 16 * 1024
            private const val TEXT_MAX_CODE_POINTS = 2_048

            private const val HTML_SNIFF_MAX_BYTES = 4 * 1024
            private const val MAX_THUMBNAIL_URL_CHARS = 2_048
            private val CHARSET_PARAMETER = Regex("""(?:^|;)\s*charset\s*=\s*(?:"([^"]*)"|([^;\s]*))""", RegexOption.IGNORE_CASE)
            private val XML_ENCODING = Regex("""^\s*<\?xml\s+[^>]*?encoding\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
            private const val GENERIC_ACCEPT = "text/html, application/xhtml+xml, text/*, application/json, application/xml, image/*, video/*, application/*;q=0.1"
            private const val JSON_ACCEPT = "application/json"
            private const val USER_AGENT = "motd-Android (https://github.com/trevarj/motd)"
            private const val WIKIPEDIA_SITE_NAME = "Wikipedia"
            private val JSON = Json { ignoreUnknownKeys = true }
            private val WIKIPEDIA_HOST = Regex("""(?:^|[.])wikipedia[.]org$""", RegexOption.IGNORE_CASE)
            private val WIKIPEDIA_WHITESPACE = Regex("""\s+""")
            private val YOUTUBE_HOSTS = setOf("youtube.com", "www.youtube.com", "m.youtube.com", "music.youtube.com")
            private val YOUTUBE_EMBED_HOSTS = setOf("youtube-nocookie.com", "www.youtube-nocookie.com")
            private val YOUTUBE_SHORT_HOSTS = setOf("youtu.be", "www.youtu.be")
            private val YOUTUBE_VIDEO_ID = Regex("[A-Za-z0-9_-]{11}")
            private val YOUTUBE_VIDEO_ROUTES = setOf("shorts", "embed", "live")
            internal val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
            private val PERMANENT_HTTP_CODES = setOf(400, 401, 405, 406, 411, 413, 414, 415, 422)
            private val IPV4_LITERAL = Regex("""\d{1,3}(?:\.\d{1,3}){3}""")
            private val GENERIC_MEDIA_TYPES =
                setOf("", "application/octet-stream", "binary/octet-stream", "application/download")
            private val TEXT_APPLICATION_TYPES =
                setOf(
                    "application/javascript",
                    "application/x-javascript",
                    "application/ecmascript",
                    "application/x-ecmascript",
                    "application/yaml",
                    "application/x-yaml",
                    "application/toml",
                    "application/x-toml",
                    "application/sql",
                    "application/x-sql",
                    "application/ndjson",
                    "application/x-ndjson",
                    "application/json-seq",
                    "application/x-sh",
                    "application/x-shellscript",
                    "application/x-bash",
                    "application/x-zsh",
                    "application/x-httpd-php",
                    "application/x-httpd-php-source",
                    "application/x-php",
                    "application/x-ruby",
                    "application/x-perl",
                    "application/graphql",
                )
            private val TEXT_EXTENSIONS =
                setOf(
                    "txt",
                    "md",
                    "rst",
                    "log",
                    "csv",
                    "tsv",
                    "json",
                    "jsonl",
                    "ndjson",
                    "xml",
                    "yaml",
                    "yml",
                    "toml",
                    "ini",
                    "conf",
                    "config",
                    "env",
                    "properties",
                    "kt",
                    "kts",
                    "java",
                    "py",
                    "js",
                    "ts",
                    "tsx",
                    "jsx",
                    "c",
                    "cpp",
                    "h",
                    "hpp",
                    "rs",
                    "go",
                    "rb",
                    "php",
                    "sh",
                    "bash",
                    "zsh",
                    "fish",
                    "sql",
                    "swift",
                    "scala",
                    "clj",
                    "ex",
                    "exs",
                    "erl",
                    "hs",
                    "lua",
                    "r",
                    "pl",
                    "pm",
                    "groovy",
                    "gradle",
                    "nix",
                    "scm",
                    "proto",
                    "graphql",
                    "gql",
                    "vue",
                    "svelte",
                    "dart",
                    "css",
                    "scss",
                    "sass",
                    "less",
                )

            private fun cacheKey(
                url: String,
                networkId: Long?,
            ): String = "$networkId|$url"

            /**
             * Per-hop SSRF policy: HTTPS only, and never a destination inside the local machine or
             * private network. [resolveDns] performs the lookup locally for direct connections; via a
             * proxy the literal checks still apply but the hostname is left for the proxy to resolve.
             */
            internal fun isAllowedDestination(
                url: URL,
                resolveDns: Boolean,
            ): Boolean =
                try {
                    validateDestination(url, resolveDns)
                } catch (_: RetryableLinkPreviewException) {
                    false
                }

            private fun validateDestination(
                url: URL,
                resolveDns: Boolean,
            ): Boolean {
                if (!url.protocol.equals("https", ignoreCase = true)) return false
                if (url.userInfo != null) return false
                val host =
                    url.host
                        .orEmpty()
                        .removePrefix("[")
                        .removeSuffix("]")
                        .trimEnd('.')
                if (host.isEmpty()) return false
                if (looksLikeIpLiteral(host)) {
                    return ipLiteralOrNull(host)?.let { !isDisallowedAddress(it) } ?: false
                }
                if (!resolveDns) return true
                val addresses =
                    try {
                        InetAddress.getAllByName(host)
                    } catch (_: Exception) {
                        throw RetryableLinkPreviewException("dns")
                    }
                return addresses.none(::isDisallowedAddress)
            }

            /** Literal-only parse — [InetAddress.getByName] never queries DNS for detected address syntax. */
            private fun ipLiteralOrNull(host: String): InetAddress? = if (looksLikeIpLiteral(host)) runCatching { InetAddress.getByName(host) }.getOrNull() else null

            private fun looksLikeIpLiteral(host: String): Boolean {
                if (host.contains(':') || IPV4_LITERAL.matches(host) || host.all(Char::isDigit)) return true
                val parts = host.split('.')
                return parts.size <= 4 &&
                    parts.all { part ->
                        part.isNotEmpty() &&
                            (
                                part.all(Char::isDigit) ||
                                    part.startsWith("0x", ignoreCase = true) && part.drop(2).isNotEmpty() &&
                                    part.drop(2).all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }
                            )
                    }
            }

            internal fun isDisallowedAddress(address: InetAddress): Boolean =
                address.isLoopbackAddress || address.isSiteLocalAddress || address.isLinkLocalAddress ||
                    address.isAnyLocalAddress || address.isMulticastAddress ||
                    // IPv6 unique-local fc00::/7, which isSiteLocalAddress does not cover.
                    (address is Inet6Address && (address.address[0].toInt() and 0xFE) == 0xFC)

            internal fun responseKind(contentType: String?): LinkPreviewKind? {
                val mediaType = mediaType(contentType)
                return when {
                    mediaType == "text/html" || mediaType == "application/xhtml+xml" || mediaType.startsWith("image/") -> LinkPreviewKind.WEB

                    mediaType.startsWith("text/") -> LinkPreviewKind.TEXT

                    mediaType == "application/json" || mediaType == "application/xml" ||
                        mediaType in TEXT_APPLICATION_TYPES ||
                        (mediaType.startsWith("application/") && (mediaType.endsWith("+json") || mediaType.endsWith("+xml"))) -> LinkPreviewKind.TEXT

                    mediaType.startsWith("video/") -> LinkPreviewKind.VIDEO

                    mediaType.startsWith("audio/") || mediaType.isBlank() -> null

                    else -> LinkPreviewKind.FILE
                }
            }

            private fun InputStream.readCappedBytes(
                out: ByteArray,
                initial: Int = 0,
            ): ByteArray {
                var total = initial
                while (total < out.size) {
                    val read = read(out, total, minOf(8 * 1024, out.size - total))
                    if (read < 0) break
                    total += read
                }
                return if (total == out.size) out else out.copyOf(total)
            }

            internal fun readWebPreview(
                stream: InputStream,
                url: String,
                contentType: String?,
                originalUrl: String = url,
            ): LinkPreview? {
                val generic = isGenericContentType(contentType)
                val textExtension = generic && hasTextExtension(url)
                val limit = if (textExtension) TEXT_MAX_BYTES else HTML_MAX_BYTES
                val bytes = ByteBuffer.allocate(if (generic) TEXT_MAX_BYTES else 8 * 1024)
                bytes.limit(0)
                val chars = CharBuffer.allocate(8 * 1024)
                val html = StringBuilder()
                var head = LinkPreviewHtmlScanner.Head()
                var decoder: CharsetDecoder? = null
                var declared: Charset? = null
                var sniff = true
                var total = 0
                while (true) {
                    val offset = bytes.limit()
                    val remaining = (if (sniff) HTML_SNIFF_MAX_BYTES else limit) - total
                    val count = stream.read(bytes.array(), offset, minOf(remaining, bytes.capacity() - offset))
                    if (count > 0) {
                        bytes.limit(offset + count)
                        total += count
                    }
                    val done = count < 0 || total == limit
                    if (decoder == null) {
                        if (total < 3 && !done) continue
                        val (charset, skip) = declaredEncoding(bytes.array(), total, contentType)
                        bytes.position(skip)
                        declared = charset
                        decoder = (charset ?: Charsets.UTF_8).previewDecoder()
                    }
                    decoder.appendDecoded(bytes, chars, html, done)
                    head.advance(html)
                    if (sniff && (head.complete || done || total == HTML_SNIFF_MAX_BYTES)) {
                        sniff = false
                        val charset = declared ?: headEncoding(html, head)
                        if (charset != decoder.charset()) {
                            bytes.rewind()
                            html.clear()
                            decoder = charset.previewDecoder()
                            decoder.appendDecoded(bytes, chars, html, done)
                            head = LinkPreviewHtmlScanner.Head().apply { advance(html) }
                        }
                        if (generic && !looksLikeHtml(html.toString())) {
                            val text = if (done) html.toString() else decodeBody(stream.readCappedBytes(bytes.array(), total), contentType)
                            if (!isProbablyText(text)) {
                                return if (textExtension || mediaType(contentType).isEmpty()) null else filePreview(url, contentType, LinkPreviewKind.FILE)
                            }
                            return sanitizedTextPreview(url, text)
                        }
                    }
                    if (head.complete || done) return htmlPreview(url, head, originalUrl)
                    if (!sniff) {
                        bytes.compact()
                        bytes.flip()
                    }
                }
            }

            private fun Charset.previewDecoder(): CharsetDecoder =
                newDecoder()
                    .onMalformedInput(CodingErrorAction.REPLACE)
                    .onUnmappableCharacter(CodingErrorAction.REPLACE)

            private fun CharsetDecoder.appendDecoded(
                bytes: ByteBuffer,
                chars: CharBuffer,
                html: StringBuilder,
                done: Boolean,
            ) {
                do {
                    chars.clear()
                    val result = decode(bytes, chars, done)
                    html.append(chars.array(), 0, chars.position())
                } while (result.isOverflow)
            }

            private fun mediaType(contentType: String?): String =
                contentType
                    ?.substringBefore(';')
                    ?.trim()
                    ?.lowercase()
                    .orEmpty()

            private fun isGenericContentType(contentType: String?): Boolean = mediaType(contentType) in GENERIC_MEDIA_TYPES

            internal fun hasTextExtension(url: String): Boolean =
                runCatching {
                    val name = URL(url).path.substringAfterLast('/').lowercase()
                    name.removePrefix(".") in TEXT_EXTENSIONS || name.substringAfterLast('.', "") in TEXT_EXTENSIONS
                }.getOrDefault(false)

            private fun looksLikeHtml(prefix: String): Boolean {
                val normalized = prefix.trimStart('\uFEFF', ' ', '\t', '\r', '\n').lowercase()
                return normalized.startsWith("<!doctype html") || normalized.startsWith("<html") ||
                    normalized.startsWith("<?xml") && "<html" in normalized ||
                    normalized.startsWith("<head") || normalized.startsWith("<meta") || normalized.startsWith("<title")
            }

            internal fun isProbablyText(text: String): Boolean {
                if (text.isEmpty() || '\u0000' in text || '\uFFFD' in text) return false
                var printable = 0
                var total = 0
                var index = 0
                while (index < text.length && total < 4_096) {
                    val codePoint = text.codePointAt(index)
                    index += Character.charCount(codePoint)
                    total++
                    val type = Character.getType(codePoint)
                    if (codePoint == '\n'.code || codePoint == '\r'.code || codePoint == '\t'.code ||
                        (type != Character.CONTROL.toInt() && type != Character.FORMAT.toInt())
                    ) {
                        printable++
                    }
                }
                return total > 0 && printable * 5 >= total * 4
            }

            internal fun charsetFromContentType(contentType: String?): Charset = charsetNameFromContentType(contentType).charsetOrNull() ?: Charsets.UTF_8

            private fun String?.charsetOrNull(): Charset? = this?.let { runCatching { Charset.forName(it) }.getOrNull() }

            internal fun decodeBody(
                bytes: ByteArray,
                contentType: String?,
            ): String {
                val (declared, offset) = declaredEncoding(bytes, bytes.size, contentType)
                val charset =
                    declared ?: run {
                        val prefix = String(bytes, 0, minOf(bytes.size, HTML_SNIFF_MAX_BYTES), Charsets.ISO_8859_1)
                        headEncoding(prefix, LinkPreviewHtmlScanner.scan(prefix))
                    }
                return String(bytes, offset, bytes.size - offset, charset)
            }

            private fun declaredEncoding(
                bytes: ByteArray,
                size: Int,
                contentType: String?,
            ): Pair<Charset?, Int> =
                when {
                    size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte() -> Charsets.UTF_8 to 3
                    size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() -> Charsets.UTF_16BE to 2
                    size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() -> Charsets.UTF_16LE to 2
                    else -> charsetNameFromContentType(contentType).charsetOrNull() to 0
                }

            private fun headEncoding(
                prefix: CharSequence,
                head: LinkPreviewHtmlScanner.Head,
            ): Charset = charsetNameFromXmlDeclaration(prefix).charsetOrNull() ?: head.charset.charsetOrNull() ?: Charsets.UTF_8

            private fun charsetNameFromContentType(contentType: String?): String? =
                CHARSET_PARAMETER
                    .find(contentType.orEmpty())
                    ?.let { it.groupValues[1].ifEmpty { it.groupValues[2] } }
                    ?.takeIf(String::isNotBlank)

            private fun charsetNameFromXmlDeclaration(prefix: CharSequence): String? =
                XML_ENCODING
                    .find(prefix)
                    ?.groupValues
                    ?.getOrNull(1)
                    ?.takeIf(String::isNotBlank)

            internal fun sanitizeText(text: String): String? {
                val normalized = text.replace("\r\n", "\n").replace('\r', '\n')
                val out = StringBuilder()
                var kept = 0
                var index = 0
                while (index < normalized.length && kept < TEXT_MAX_CODE_POINTS) {
                    val codePoint = normalized.codePointAt(index)
                    index += Character.charCount(codePoint)
                    val type = Character.getType(codePoint)
                    if (codePoint == '\n'.code || codePoint == '\t'.code ||
                        (type != Character.CONTROL.toInt() && type != Character.FORMAT.toInt())
                    ) {
                        out.appendCodePoint(codePoint)
                        kept++
                    }
                }
                return out.toString().takeIf { it.isNotBlank() }
            }

            internal fun textTitle(url: String): String {
                val parsed = URL(url)
                val segment =
                    parsed.path
                        .split('/')
                        .lastOrNull { it.isNotBlank() }
                        ?.let { runCatching { URLDecoder.decode(it.replace("+", "%2B"), "UTF-8") }.getOrDefault(it) }
                return segment
                    ?.let(::sanitizeText)
                    ?.replace(WIKIPEDIA_WHITESPACE, " ")
                    ?.trim()
                    ?.takeIf(String::isNotEmpty)
                    ?: parsed.host
            }

            internal fun parseTextPreview(
                url: String,
                text: String,
            ): LinkPreview? = if (isProbablyText(text)) sanitizedTextPreview(url, text) else null

            private fun sanitizedTextPreview(
                url: String,
                text: String,
            ): LinkPreview? {
                val body = sanitizeText(text) ?: return null
                val host = URL(url).host
                return LinkPreview(url, textTitle(url), body, null, host, LinkPreviewKind.TEXT)
            }

            internal fun filePreview(
                url: String,
                contentType: String?,
                kind: LinkPreviewKind,
            ): LinkPreview {
                val declaredType = contentType?.substringBefore(';')?.trim()?.takeIf(String::isNotBlank)
                return LinkPreview(
                    url = url,
                    title = textTitle(url),
                    description = declaredType,
                    imageUrl = null,
                    siteName = URL(url).host,
                    kind = kind,
                    isDirectVideo = declaredType?.startsWith("video/", ignoreCase = true) == true,
                )
            }

            internal fun youtubeOEmbedUrl(url: String): String? {
                val parsed = runCatching { URL(url) }.getOrNull() ?: return null
                if (parsed.protocol != "http" && parsed.protocol != "https") return null
                if (parsed.userInfo != null || parsed.port != -1 && parsed.port != parsed.defaultPort) return null
                val host = parsed.host.lowercase()
                if (host !in YOUTUBE_HOSTS && host !in YOUTUBE_EMBED_HOSTS && host !in YOUTUBE_SHORT_HOSTS) return null
                val segments = parsed.path.removeSuffix("/").split('/')
                val id =
                    when {
                        host in YOUTUBE_SHORT_HOSTS && segments.size == 2 -> {
                            segments[1]
                        }

                        host in YOUTUBE_HOSTS && parsed.path == "/watch" -> {
                            parsed.query
                                ?.split('&')
                                ?.singleOrNull { it.startsWith("v=") }
                                ?.removePrefix("v=")
                        }

                        segments.size == 3 &&
                            (
                                host in YOUTUBE_HOSTS && segments[1] in YOUTUBE_VIDEO_ROUTES ||
                                    host in YOUTUBE_EMBED_HOSTS && segments[1] == "embed"
                            ) -> {
                            segments[2]
                        }

                        else -> {
                            null
                        }
                    } ?: return null
                if (!YOUTUBE_VIDEO_ID.matches(id)) return null
                val target = URLEncoder.encode("https://www.youtube.com/watch?v=$id", "UTF-8")
                return "https://www.youtube.com/oembed?url=$target&format=json"
            }

            internal fun parseYoutubeOEmbed(
                url: String,
                rawJson: String,
            ): LinkPreview? =
                runCatching {
                    val root = JSON.parseToJsonElement(rawJson) as? JsonObject ?: return@runCatching null
                    if (root.string("type") != "video") return@runCatching null
                    val title = root.string("title")?.cleanJsonText() ?: return@runCatching null
                    LinkPreview(
                        url = url,
                        title = title,
                        description = root.string("author_name")?.cleanJsonText(),
                        imageUrl = safeMetadataImageUrl(url, root.string("thumbnail_url")),
                        siteName = URL(url).host,
                        kind = LinkPreviewKind.VIDEO,
                    )
                }.getOrNull()

            internal fun wikipediaSummaryUrl(url: String): String? {
                val parsed = runCatching { URL(url) }.getOrNull() ?: return null
                if (parsed.protocol != "http" && parsed.protocol != "https") return null
                if (!WIKIPEDIA_HOST.containsMatchIn(parsed.host)) return null
                val title =
                    when {
                        parsed.path.startsWith("/wiki/") -> {
                            parsed.path.removePrefix("/wiki/")
                        }

                        parsed.path == "/w/index.php" -> {
                            parsed.query
                                ?.split('&')
                                ?.firstOrNull { it.startsWith("title=") }
                                ?.substringAfter('=')
                                ?.replace("+", "%20")
                        }

                        else -> {
                            null
                        }
                    }?.takeIf(String::isNotBlank) ?: return null
                val canonicalHost = parsed.host.replace(".m.wikipedia.org", ".wikipedia.org")
                return "https://$canonicalHost/api/rest_v1/page/summary/$title"
            }

            internal fun parseWikipediaSummary(
                url: String,
                rawJson: String,
            ): LinkPreview? =
                runCatching {
                    val root =
                        JSON.parseToJsonElement(rawJson) as? JsonObject
                            ?: return@runCatching null
                    val title = root.string("title")?.cleanJsonText()
                    val host = URL(url).host
                    val extract =
                        sequenceOf("extract", "description")
                            .mapNotNull { usefulPreviewText(root.string(it)?.cleanJsonText(), url, host, title, WIKIPEDIA_SITE_NAME) }
                            .firstOrNull()
                    val image = safeMetadataImageUrl(null, (root["thumbnail"] as? JsonObject)?.string("source"))
                    if (title == null && extract == null && image == null) {
                        null
                    } else {
                        LinkPreview(
                            url = url,
                            title = title,
                            description = extract,
                            imageUrl = image,
                            siteName = WIKIPEDIA_SITE_NAME,
                            kind = LinkPreviewKind.WIKIPEDIA,
                        )
                    }
                }.getOrNull()

            private fun JsonObject.string(name: String): String? = get(name)?.jsonPrimitive?.takeIf { it.isString }?.contentOrNull

            private fun String.cleanJsonText(): String? = sanitizeText(this)?.replace(WIKIPEDIA_WHITESPACE, " ")?.trim()?.takeIf(String::isNotEmpty)

            private val POPULAR_VIDEO_HOSTS =
                setOf(
                    "youtube.com",
                    "youtu.be",
                    "vimeo.com",
                    "dailymotion.com",
                    "twitch.tv",
                    "streamable.com",
                    "tiktok.com",
                )

            private val HTML_ENTITY = Regex("&(?:#(?:[xX][0-9a-fA-F]+|[0-9]+)|[a-zA-Z]+);")
            private val NAMED_ENTITIES =
                mapOf(
                    "amp" to "&",
                    "lt" to "<",
                    "gt" to ">",
                    "quot" to "\"",
                    "nbsp" to " ",
                    "ndash" to "–",
                    "mdash" to "—",
                    "hellip" to "…",
                    "rsquo" to "’",
                    "lsquo" to "‘",
                    "rdquo" to "”",
                    "ldquo" to "“",
                )

            // Decode one entity layer only; leave unknown, malformed, and surrogate references intact.
            private fun decodeEntities(s: String): String =
                HTML_ENTITY.replace(s) { match ->
                    val ref = match.value.substring(1, match.value.lastIndex)
                    if (!ref.startsWith('#')) {
                        NAMED_ENTITIES[ref.lowercase()] ?: match.value
                    } else {
                        val number = ref.drop(1)
                        val codePoint =
                            if (number.startsWith("x", ignoreCase = true)) {
                                number.drop(1).toIntOrNull(16)
                            } else {
                                number.toIntOrNull()
                            }
                        codePoint
                            ?.takeIf { Character.isValidCodePoint(it) && it !in 0xD800..0xDFFF }
                            ?.let { String(Character.toChars(it)) }
                            ?: match.value
                    }
                }

            internal fun isPopularVideoUrl(url: String): Boolean =
                runCatching {
                    val host = URL(url).host.lowercase().trimEnd('.')
                    POPULAR_VIDEO_HOSTS.any { root -> host == root || host.endsWith(".$root") }
                }.getOrDefault(false)

            private fun cleanMetadata(value: String?): String? =
                value
                    ?.let(::decodeEntities)
                    ?.let(::sanitizeText)
                    ?.replace(WIKIPEDIA_WHITESPACE, " ")
                    ?.trim()
                    ?.takeIf(String::isNotEmpty)

            private fun safeMetadataImageUrl(
                baseUrl: String?,
                value: String?,
            ): String? {
                val candidate = value?.trim() ?: return null
                if (candidate.isEmpty() || candidate.startsWith('#') || candidate.length > MAX_THUMBNAIL_URL_CHARS ||
                    candidate.any { it.isISOControl() || it.category == CharCategory.FORMAT }
                ) {
                    return null
                }
                val resolved = runCatching { URL(baseUrl?.let(::URL), candidate) }.getOrNull() ?: return null
                if (resolved.userInfo != null) return null
                val result = resolved.toString()
                val routed = result.toHttpUrlOrNull() ?: return null
                val host = routed.host.trimEnd('.')
                if (host == "localhost" || host.endsWith(".localhost") || !isAllowedDestination(routed.toUrl(), resolveDns = false)) return null
                return result
            }

            /** Bounded, linear head metadata extraction. Successful HTML always gets a safe fallback card. */
            fun parseOgTags(
                url: String,
                html: String,
            ): LinkPreview? = htmlPreview(url, LinkPreviewHtmlScanner.scan(html.take(HTML_MAX_BYTES)), url)

            private fun htmlPreview(
                url: String,
                metadata: LinkPreviewHtmlScanner.Head,
                originalUrl: String,
            ): LinkPreview? {
                val fetched = runCatching { URL(url) }.getOrNull() ?: return null

                fun candidates(vararg names: String): Sequence<String> = names.asSequence().flatMap { metadata[it].asSequence() }

                fun useful(
                    value: String,
                    title: String? = null,
                ): String? = usefulPreviewText(cleanMetadata(value), url, fetched.host, title, originalUrl)

                fun meta(name: String): String? = metadata[name].firstNotNullOfOrNull(::cleanMetadata)
                val title =
                    candidates("og:title", "twitter:title", "title", "itemprop:headline", "itemprop:name")
                        .firstNotNullOfOrNull { useful(it) } ?: textTitle(url)
                val description =
                    candidates("og:description", "twitter:description", "description", "itemprop:description")
                        .firstNotNullOfOrNull { useful(it, title) }
                val image =
                    candidates("og:image:secure_url", "og:image", "og:image:url", "twitter:image", "twitter:image:src", "itemprop:image", "image_src")
                        .firstNotNullOfOrNull { safeMetadataImageUrl(url, decodeEntities(it)) }
                val video =
                    isPopularVideoUrl(url) ||
                        meta("og:type")?.startsWith("video", ignoreCase = true) == true ||
                        meta("og:video") != null ||
                        meta("twitter:player") != null ||
                        meta("twitter:card")?.startsWith("player", ignoreCase = true) == true
                return LinkPreview(
                    url = url,
                    title = title,
                    description = description,
                    imageUrl = image,
                    siteName = fetched.host,
                    kind = if (video) LinkPreviewKind.VIDEO else LinkPreviewKind.WEB,
                )
            }
        }

        private class Flight {
            lateinit var result: Deferred<Holder>
            var waiters = 1
            var admitted = false
        }

        private class Holder(
            val value: LinkPreview? = null,
            val failure: RetryableLinkPreviewException? = null,
            refreshAfterMs: Long = WEAK_TTL_MS,
        ) {
            private val expiresAt =
                when {
                    value == null -> {
                        SystemClock.elapsedRealtime() + NEGATIVE_TTL_MS
                    }

                    value.description == null && value.imageUrl == null &&
                        (value.kind == LinkPreviewKind.WEB || value.kind == LinkPreviewKind.VIDEO || value.kind == LinkPreviewKind.WIKIPEDIA) -> {
                        SystemClock.elapsedRealtime() + refreshAfterMs
                    }

                    else -> {
                        Long.MAX_VALUE
                    }
                }

            fun isFresh(): Boolean = expiresAt == Long.MAX_VALUE || SystemClock.elapsedRealtime() < expiresAt
        }
    }
