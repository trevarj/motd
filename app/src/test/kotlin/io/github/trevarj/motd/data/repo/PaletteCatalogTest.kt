package io.github.trevarj.motd.data.repo

import android.content.Context
import android.content.ContextWrapper
import io.github.trevarj.motd.data.prefs.decodePalette
import io.github.trevarj.motd.data.prefs.encodePalette
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL
import java.net.URLConnection
import java.net.URLStreamHandler
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PaletteCatalogTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var context: Context
    private lateinit var cache: File

    @Before
    fun setUp() {
        server = MockWebServer().also { it.start() }
        val directory = temporary.newFolder("private-files")
        context =
            object : ContextWrapper(RuntimeEnvironment.getApplication()) {
                override fun getFilesDir(): File = directory
            }
        cache = File(directory, "palette-catalog.json")
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun constructionDoesNotFetchOrLoadCache() {
        cache.writeText(index(validFixture()))
        val production = PaletteCatalog(context)
        val local = catalog()
        assertEquals(PaletteCatalogState(), production.state.value)
        assertEquals(PaletteCatalogState(), local.state.value)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun validPairPersistsAndReloadsOfflineWithoutAnotherSource() =
        runBlocking {
            val legacy = decodePalette(validFixture().toByteArray())
            val document = legacy.copy(dark = requireNotNull(legacy.dark).copy(unreadBadge = "tertiary", mentionBadge = "#AAF011"))
            val bytes = index(encodePalette(document).decodeToString()).toByteArray()
            server.enqueue(MockResponse().setBody(Buffer().write(bytes)))
            val endpoint = server.url("/index-full.json").toUrl()
            val first = catalog()
            first.refresh()
            assertEquals(listOf(document), first.state.value.palettes)
            assertFalse(first.state.value.cached)
            assertFalse(first.state.value.refreshFailed)
            assertArrayEquals(bytes, cache.readBytes())
            val request = server.takeRequest(1, TimeUnit.SECONDS)!!
            assertEquals("/index-full.json", request.path)
            assertNull(request.getHeader("Authorization"))
            assertNull(request.getHeader("Cookie"))
            server.shutdown()
            val reloaded = PaletteCatalog(context, endpoint)
            reloaded.refresh()
            assertEquals(listOf(document), reloaded.state.value.palettes)
            assertTrue(reloaded.state.value.cached)
            assertTrue(reloaded.state.value.refreshFailed)
            assertFalse(reloaded.state.value.loading)
        }

    @Test
    fun invalidResponsesNeverReplaceLastGoodCache() =
        runBlocking {
            val good = index(validFixture())
            server.enqueue(MockResponse().setBody(good))
            val loader = catalog()
            loader.refresh()
            val expected = loader.state.value.palettes
            val singleMode = decodePalette(validFixture().toByteArray()).copy(light = null)
            val badBodies =
                listOf(
                    "{",
                    good.replace("\"version\":1", "\"version\":2"),
                    index(invalidFixture()),
                    index(encodePalette(singleMode).toString(Charsets.UTF_8)),
                    index(validFixture(), validFixture()),
                    good + " ".repeat(1024 * 1024),
                    good.replace("\"palettes\":", "\"unknown\":false,\"palettes\":"),
                )
            for (body in badBodies) {
                server.enqueue(MockResponse().setBody(body))
                loader.refresh()
                assertEquals(expected, loader.state.value.palettes)
                assertTrue(loader.state.value.cached)
                assertTrue(loader.state.value.refreshFailed)
                assertFalse(loader.state.value.loading)
                assertEquals(good, cache.readText())
            }
            assertEquals(listOf("palette-catalog.json"), context.filesDir.list()!!.toList())
        }

    @Test
    fun gzipIsDecodedBeforeLimitAndValidation() =
        runBlocking {
            val good = index(validFixture())
            val loader = catalog()
            server.enqueue(gzipResponse(good))
            loader.refresh()
            assertFalse(loader.state.value.refreshFailed)
            assertEquals(1, loader.state.value.palettes.size)
            assertEquals(good, cache.readText())
            for (body in listOf(good + " ".repeat(1024 * 1024), index(invalidFixture()))) {
                server.enqueue(gzipResponse(body))
                loader.refresh()
                assertTrue(loader.state.value.refreshFailed)
                assertEquals(good, cache.readText())
            }
        }

    @Test
    fun corruptCacheIsRevalidatedAndNotDisplayed() =
        runBlocking {
            cache.writeText(index(invalidFixture()))
            server.enqueue(MockResponse().setResponseCode(503))
            val loader = catalog()
            loader.refresh()
            assertTrue(
                loader.state.value.palettes
                    .isEmpty(),
            )
            assertFalse(loader.state.value.cached)
            assertTrue(loader.state.value.refreshFailed)
            assertEquals(index(invalidFixture()), cache.readText())
            server.enqueue(MockResponse().setBody(index(validFixture())))
            loader.refresh()
            assertEquals(1, loader.state.value.palettes.size)
            assertFalse(loader.state.value.refreshFailed)
        }

    @Test
    fun emptyCatalogIsValidAndErrorsRecover() =
        runBlocking {
            val loader = catalog()
            server.enqueue(MockResponse().setResponseCode(500))
            loader.refresh()
            assertTrue(loader.state.value.refreshFailed)
            assertFalse(cache.exists())
            server.enqueue(MockResponse().setBody(index()))
            loader.refresh()
            assertEquals(PaletteCatalogState(), loader.state.value)
            assertEquals(index(), cache.readText())
        }

    @Test
    fun redirectIsRejectedWithoutFollowingLocation() =
        runBlocking {
            server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", server.url("/other")))
            val loader = catalog()
            loader.refresh()
            assertTrue(loader.state.value.refreshFailed)
            assertEquals(1, server.requestCount)
            assertFalse(cache.exists())
        }

    @Test
    fun sharedDuplicateFixturesUseSameCanonicalTree() {
        val expected = decodePalette(validFixture().toByteArray())
        assertEquals(listOf(expected), decodePaletteCatalog(index(validFixture()).toByteArray()))
        assertThrows(IllegalArgumentException::class.java) {
            decodePaletteCatalog(index(invalidFixture()).toByteArray())
        }
        val duplicateCatalogKeys = "{\"format\":false,\"format\":\"motd-palette-catalog\",\"version\":false,\"version\":1,\"palettes\":false,\"palettes\":[${validFixture()}]}"
        assertEquals(listOf(expected), decodePaletteCatalog(duplicateCatalogKeys.toByteArray()))
    }

    @Test
    fun strictIndexTypesUtf8SizeAndEntryCountAreEnforced() {
        val empty = index()
        val invalid =
            listOf(
                empty.replace("\"version\":1", "\"version\":true"),
                empty.replace("\"version\":1", "\"version\":\"1\""),
                empty.replace("\"version\":1", "\"version\":1.0"),
                empty.replace("\"format\":\"motd-palette-catalog\"", "\"format\":false"),
                index(*Array(257) { validFixture() }),
            )
        for (body in invalid) {
            assertThrows(IllegalArgumentException::class.java) { decodePaletteCatalog(body.toByteArray()) }
        }
        assertThrows(IllegalArgumentException::class.java) { decodePaletteCatalog(byteArrayOf(0xC3.toByte(), 0x28)) }
        assertThrows(IllegalArgumentException::class.java) { decodePaletteCatalog(ByteArray(1024 * 1024 + 1)) }
        val palette = decodePalette(validFixture().toByteArray())
        val maximum = (1..256).map { encodePalette(palette.copy(id = "fixture-$it")).toString(Charsets.UTF_8) }
        assertEquals(256, decodePaletteCatalog(index(*maximum.toTypedArray()).toByteArray()).size)
        val atCap = empty + " ".repeat(1024 * 1024 - empty.toByteArray().size)
        assertTrue(decodePaletteCatalog(atCap.toByteArray()).isEmpty())
    }

    @Test
    fun cancellingRefreshRethrowsAndClearsLoadingWithoutReplacingCache() =
        runBlocking {
            val good = index(validFixture())
            cache.writeText(good)
            val reading = CompletableDeferred<Unit>()
            val disconnected = CountDownLatch(1)
            val cancellation = CompletableDeferred<CancellationException>()
            val endpoint = server.url("/index-full.json").toUrl()
            val connection =
                object : HttpURLConnection(endpoint) {
                    override fun connect() = Unit

                    override fun disconnect() = disconnected.countDown()

                    override fun usingProxy() = false

                    override fun getResponseCode() = HTTP_OK

                    override fun getInputStream(): InputStream =
                        object : InputStream() {
                            override fun read(): Int {
                                reading.complete(Unit)
                                check(disconnected.await(5, TimeUnit.SECONDS))
                                throw IOException("Read interrupted by disconnect")
                            }
                        }
                }
            var firstConnection = true
            val url =
                endpoint.withConnection { proxy ->
                    if (firstConnection) {
                        firstConnection = false
                        connection
                    } else {
                        endpoint.openConnection(proxy)
                    }
                }
            val loader = PaletteCatalog(context, url)
            val request =
                async {
                    try {
                        loader.refresh()
                    } catch (error: CancellationException) {
                        cancellation.complete(error)
                        throw error
                    }
                }
            withTimeout(5_000) { reading.await() }
            assertTrue(loader.state.value.loading)
            assertEquals(decodePaletteCatalog(good.toByteArray()), loader.state.value.palettes)
            request.cancelAndJoin()
            assertTrue(request.isCancelled)
            assertTrue(cancellation.isCompleted)
            assertFalse(loader.state.value.loading)
            assertFalse(loader.state.value.refreshFailed)
            assertEquals(good, cache.readText())
            assertEquals(decodePaletteCatalog(good.toByteArray()), loader.state.value.palettes)
            assertTrue(loader.state.value.cached)
            server.enqueue(MockResponse().setBody(index()))
            loader.refresh()
            assertEquals(PaletteCatalogState(), loader.state.value)
        }

    @Test
    fun wholeDeadlineRejectsAndDisconnectsAResponseThatKeepsYieldingBytes() =
        runBlocking {
            val payload = index(validFixture()).toByteArray()
            val endpoint = server.url("/index-full.json").toUrl()
            var elapsedNanos = 0L
            var disconnected = false
            val connection =
                object : HttpURLConnection(endpoint) {
                    override fun connect() = Unit

                    override fun disconnect() {
                        disconnected = true
                    }

                    override fun usingProxy() = false

                    override fun getResponseCode() = HTTP_OK

                    override fun getInputStream(): InputStream =
                        object : ByteArrayInputStream(payload) {
                            override fun read(
                                buffer: ByteArray,
                                offset: Int,
                                length: Int,
                            ): Int {
                                // Reads return immediately but advance logical time. Without the total deadline,
                                // the complete valid payload would be read and cached without a socket timeout.
                                elapsedNanos += TimeUnit.SECONDS.toNanos(1)
                                return super.read(buffer, offset, minOf(length, 1))
                            }
                        }
                }
            val loader = PaletteCatalog(context, endpoint.withConnection { connection }) { elapsedNanos }
            loader.refresh()
            assertEquals(TimeUnit.SECONDS.toNanos(15), elapsedNanos)
            assertTrue(disconnected)
            assertEquals(PaletteCatalogState(refreshFailed = true), loader.state.value)
            assertFalse(cache.exists())
        }

    @Test
    fun concurrentRefreshesSerializeTheirFetchAndCacheReplacement() =
        runBlocking {
            server.enqueue(MockResponse().setBody(index(validFixture())).setHeadersDelay(700, TimeUnit.MILLISECONDS))
            server.enqueue(MockResponse().setBody(index()))
            val loader = catalog()
            val first = async { loader.refresh() }
            assertNotNull(withContext(Dispatchers.IO) { server.takeRequest(5, TimeUnit.SECONDS) })
            val second = async { loader.refresh() }
            assertNull(withContext(Dispatchers.IO) { server.takeRequest(150, TimeUnit.MILLISECONDS) })
            first.await()
            second.await()
            assertEquals(2, server.requestCount)
            assertEquals(PaletteCatalogState(), loader.state.value)
            assertEquals(index(), cache.readText())
        }

    @Test
    fun shareLinkUsesValidatedUpstreamIdentityAndRevision() {
        assertEquals(
            "https://github.com/trevarj/motd/blob/main/palettes/upstream-palette/7.motd-palette.json",
            catalogPaletteLink("upstream-palette", 7),
        )
        assertThrows(IllegalArgumentException::class.java) { catalogPaletteLink("../escape", 1) }
        assertThrows(IllegalArgumentException::class.java) { catalogPaletteLink("valid-id", 0) }
    }

    private fun catalog() = PaletteCatalog(context, server.url("/index-full.json").toUrl())

    private fun URL.withConnection(open: (Proxy) -> URLConnection): URL =
        URL(
            null,
            toString(),
            object : URLStreamHandler() {
                override fun openConnection(url: URL): URLConnection = openConnection(url, Proxy.NO_PROXY)

                override fun openConnection(
                    url: URL,
                    proxy: Proxy,
                ): URLConnection = open(proxy)
            },
        )

    private fun validFixture() = fixture("duplicate-last-valid")

    private fun invalidFixture() = fixture("duplicate-last-invalid")

    private fun fixture(name: String) = javaClass.getResource("/palettes/$name.motd-palette.json")!!.readText()

    private fun index(vararg documents: String) = "{\"format\":\"motd-palette-catalog\",\"version\":1,\"palettes\":[${documents.joinToString(",")}]}"

    private fun gzipResponse(body: String): MockResponse {
        val bytes =
            ByteArrayOutputStream()
                .also { output ->
                    GZIPOutputStream(output).use { it.write(body.toByteArray()) }
                }.toByteArray()
        return MockResponse().setHeader("Content-Encoding", "gzip").setBody(Buffer().write(bytes))
    }
}
