package io.github.trevarj.motd.attachment

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.util.Base64
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import io.github.trevarj.motd.audio.MediaRouteResolver
import io.github.trevarj.motd.testing.NoopConnectionManager
import io.github.trevarj.motd.ui.chat.AttachmentViewModel
import io.github.trevarj.motd.ui.imageviewer.EditTool
import io.github.trevarj.motd.ui.imageviewer.Region
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.security.KeyStore
import java.util.HexFormat
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.zip.CRC32
import javax.imageio.ImageIO
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class AttachmentUploaderMetadataTest {
    @get:Rule val temporary = TemporaryFolder()

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test
    fun unsupportedAttemptSurvivesNewScreenOwnerButCancelDiscardsIt() =
        runTest {
            Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
            val store = ViewModelStore()
            try {
                val context = ApplicationProvider.getApplicationContext<Context>()
                val prefs = AttachmentPrefsImpl(context)
                val uploader = AttachmentUploaderImpl(context, NoopConnectionManager(), MediaRouteResolver { null }, UploadMetadataSanitizer(context), prefs)
                val factory = attachmentFactory(prefs, uploader)
                val firstScreen = ViewModelProvider(store, factory)[AttachmentViewModel::class.java]
                val original = temporary.newFile("private.pdf").apply { writeText("%PDF-1.7 private author") }
                val source = AttachmentSource.LocalFile(original, original.name, "application/pdf")
                val config = PasteBackendConfig(backend = AttachmentBackend.CUSTOM_0X0, customEndpoint = "https://unreachable.invalid/upload")
                firstScreen.upload(source, config, AttachmentUploadContext(37), replaceDraft = true) {
                    fail("Unsupported file reached upload completion")
                }
                withContext(Dispatchers.Default) {
                    withTimeout(5_000) { firstScreen.error.filterNotNull().first() }
                }
                val recreatedScreen = ViewModelProvider(store, factory)[AttachmentViewModel::class.java]
                assertSame(firstScreen, recreatedScreen)
                val request = recreatedScreen.attempt.filterNotNull().first()
                assertSame(source, request.source)
                assertEquals(config, request.config)
                assertEquals(37L, request.context.networkId)
                assertTrue(request.replaceDraft)
                assertFalse(request.context.allowOriginalMetadata)
                assertTrue(recreatedScreen.error.value!!.metadataNotSupported)
                recreatedScreen.clearError()
                recreatedScreen.clearAttempt()
                assertNull(recreatedScreen.attempt.value)
                assertNull(recreatedScreen.error.value)
            } finally {
                store.clear()
                Dispatchers.resetMain()
            }
        }

    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test
    fun actualRequestContainsSanitizedMediaAndConsentDoesNotSurviveAnotherAttempt() =
        runBlocking {
            val cache = temporary.newFolder()
            val context =
                object : ContextWrapper(ApplicationProvider.getApplicationContext<Context>()) {
                    override fun getCacheDir(): File = cache
                }
            val prefs = AttachmentPrefsImpl(context)
            val uploader = AttachmentUploaderImpl(context, NoopConnectionManager(), MediaRouteResolver { null }, UploadMetadataSanitizer(context), prefs)
            withUploadServer { server ->
                val config = PasteBackendConfig(backend = AttachmentBackend.CUSTOM_0X0, customEndpoint = server.url("/upload").toString())
                val original = temporary.newFile("private-location.png")
                original.writeBytes(pngWithAuthor(BufferedImage(2, 3, BufferedImage.TYPE_INT_ARGB)))
                val before = original.readBytes()
                server.enqueue(MockResponse().setBody("https://example.com/clean.png"))
                val record = (uploader.upload(AttachmentSource.LocalFile(original, original.name, "image/png"), config).last() as UploadProgress.Complete).record
                assertEquals(record, prefs.recentUploads.first().single { it.url == record.url })
                val thumbnail = decodePreview(record.preview)
                assertEquals(2, thumbnail.outWidth)
                assertEquals(3, thumbnail.outHeight)
                val request = server.takeRequest(5, TimeUnit.SECONDS)!!
                val body = request.body.readByteArray()
                val text = body.toString(Charsets.ISO_8859_1)
                assertFalse(text.contains("private-author-location"))
                assertFalse(text.contains("private-location"))
                assertTrue(text.contains("filename=\"${record.displayName}\""))
                assertTrue(text.contains("Content-Type: image/png"))
                val headerEnd = text.indexOf("\r\n\r\n", text.indexOf("filename=")) + 4
                val payload = body.copyOfRange(headerEnd, headerEnd + record.sizeBytes!!.toInt())
                val decoded = ImageIO.read(payload.inputStream())
                assertEquals(2, decoded.width)
                assertEquals(3, decoded.height)
                assertArrayEquals(before, original.readBytes())
                assertTrue(cache.listFiles().orEmpty().isEmpty())

                val unknown = temporary.newFile("report.pdf").apply { writeText("%PDF-1.7\n/Author(private)") }
                val source = AttachmentSource.LocalFile(unknown, unknown.name, "application/pdf")

                suspend fun refuse() {
                    try {
                        uploader.upload(source, config).last()
                        fail("Unsupported file uploaded without consent")
                    } catch (_: MetadataNotSupportedException) {
                        assertTrue(cache.listFiles().orEmpty().isEmpty())
                    }
                }
                refuse()
                assertEquals(1, server.requestCount)
                server.enqueue(MockResponse().setBody("https://example.com/report.pdf"))
                uploader.upload(source, config, AttachmentUploadContext(allowOriginalMetadata = true)).last()
                val originalRequest = server.takeRequest(5, TimeUnit.SECONDS)!!
                assertTrue(originalRequest.body.readUtf8().contains("%PDF-1.7\n/Author(private)"))
                assertEquals(2, server.requestCount)
                refuse()
                assertEquals(2, server.requestCount)
                assertTrue(cache.listFiles().orEmpty().isEmpty())

                val malformed =
                    temporary.newFile("private-broken.png").apply {
                        writeBytes(byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a, 0, 0, 0, 13, 73, 72, 68, 82))
                    }
                val malformedSource = AttachmentSource.LocalFile(malformed, malformed.name, "image/png", 1)
                server.enqueue(MockResponse().setBody("https://example.com/original.png"))
                val originalRecord = (uploader.upload(malformedSource, config.copy(stripMetadata = false)).last() as UploadProgress.Complete).record
                assertNull(originalRecord.preview)
                val malformedRequest = server.takeRequest(5, TimeUnit.SECONDS)!!
                val originalBody = malformedRequest.body.readByteArray()
                val originalText = originalBody.toString(Charsets.ISO_8859_1)
                assertTrue(originalText.contains("filename=\"${malformed.name}\""))
                assertTrue(originalText.contains("Content-Type: image/png"))
                val originalHeaderEnd = originalText.indexOf("\r\n\r\n", originalText.indexOf("filename=")) + 4
                assertArrayEquals(malformed.readBytes(), originalBody.copyOfRange(originalHeaderEnd, originalHeaderEnd + malformed.length().toInt()))
                assertEquals(malformed.length(), originalRecord.sizeBytes)
                assertEquals(malformed.name, originalRecord.displayName)
                assertEquals(3, server.requestCount)
                assertTrue(cache.listFiles().orEmpty().isEmpty())
                try {
                    uploader.upload(malformedSource, config.copy(stripMetadata = true)).last()
                    fail("Re-enabled stripping accepted malformed media")
                } catch (_: java.io.IOException) {
                    assertEquals(3, server.requestCount)
                    assertTrue(cache.listFiles().orEmpty().isEmpty())
                }

                for (stripMetadata in listOf(true, false)) {
                    val received = CountDownLatch(1)
                    val completions =
                        java.util.concurrent.atomic
                            .AtomicInteger()
                    val releaseResponse = CountDownLatch(1)
                    server.dispatcher =
                        object : Dispatcher() {
                            override fun dispatch(request: RecordedRequest): MockResponse {
                                received.countDown()
                                releaseResponse.await()
                                return MockResponse().setBody("https://example.com/delayed.png")
                            }
                        }
                    val stalled =
                        launch(Dispatchers.IO) {
                            uploader.upload(AttachmentSource.LocalFile(original, original.name, "image/png"), config.copy(stripMetadata = stripMetadata)).collect {
                                if (it is UploadProgress.Complete) completions.incrementAndGet()
                            }
                        }
                    try {
                        assertTrue("Upload never reached the stalled response", withContext(Dispatchers.IO) { received.await(5, TimeUnit.SECONDS) })
                        assertTrue(cache.listFiles().orEmpty().isNotEmpty())
                        withTimeout(2_000) { stalled.cancelAndJoin() }
                        assertTrue("Cancellation retained staged media", cache.listFiles().orEmpty().isEmpty())
                        assertEquals("Cancelled upload emitted Complete", 0, completions.get())
                    } finally {
                        releaseResponse.countDown()
                        withContext(NonCancellable) { stalled.cancelAndJoin() }
                    }
                }
            }
        }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test
    fun acceptedEditIsTheOnlyMultipartFileAndRecentEvenIfItsPathIsReplacedDuringUpload() =
        runBlocking {
            val cache = temporary.newFolder()
            val context =
                object : ContextWrapper(ApplicationProvider.getApplicationContext<Context>()) {
                    override fun getCacheDir(): File = cache
                }
            val prefs = AttachmentPrefsImpl(context)
            val uploader = AttachmentUploaderImpl(context, NoopConnectionManager(), MediaRouteResolver { null }, UploadMetadataSanitizer(context), prefs)
            val picture = BufferedImage(112, 80, BufferedImage.TYPE_INT_RGB)
            for (y in 0 until picture.height) {
                for (x in 0 until picture.width) {
                    val pixel =
                        when {
                            x !in 8 until 104 || y !in 8 until 72 -> Color.RED
                            x in 32 until 80 && y in 24 until 56 -> Color.MAGENTA
                            y < 12 -> Color.rgb(2 * x, y, 255 - x)
                            x < 56 -> Color.GREEN
                            else -> Color.BLUE
                        }
                    picture.setRGB(x, y, pixel)
                }
            }
            val before = pngWithAuthor(picture)
            val original = temporary.newFile("private-location.png").apply { writeBytes(before) }
            val input = AttachmentSource.LocalFile(original, original.name, "image/png")
            withUploadServer { server ->
                val url = server.url("/edited.png").toString()
                val config = PasteBackendConfig(backend = AttachmentBackend.CUSTOM_0X0, customEndpoint = server.url("/upload").toString())
                val store = ViewModelStore()
                Dispatchers.setMain(UnconfinedTestDispatcher())
                try {
                    val model = ViewModelProvider(store, attachmentFactory(prefs, uploader))[AttachmentViewModel::class.java]
                    val scope = model.viewModelScope.coroutineContext.job
                    val subscriptions = scope.children.toSet()

                    suspend fun awaitEdit() =
                        withTimeout(5_000) {
                            scope.children
                                .filterNot { it in subscriptions }
                                .toList()
                                .joinAll()
                        }

                    val snapshot = checkNotNull(HostedImageSnapshot.capture(context, input, config.sizeLimitBytes))
                    model.replaceReviewedImage("photo", snapshot)
                    val editor = checkNotNull(model.editImage("photo", snapshot))
                    awaitEdit()
                    val document = checkNotNull(editor.document)
                    document.choose(EditTool.CROP)
                    document.crop = IntRect(8, 8, 104, 72)
                    document.applyCrop()
                    document.place(Region(EditTool.COVER, IntOffset(24, 16), IntOffset(72, 48)))
                    editor.review()
                    awaitEdit()
                    val reviewed = checkNotNull(editor.result).snapshot.file.readBytes()
                    val decoded = ImageIO.read(reviewed.inputStream())
                    assertEquals(96, decoded.width)
                    assertEquals(64, decoded.height)
                    for (y in 0 until decoded.height) {
                        for (x in 0 until decoded.width) {
                            val expected = if (x in 24 until 72 && y in 16 until 48) Color.BLACK else picture.getRGB(x + 8, y + 8)
                            assertEquals(expected, decoded.getRGB(x, y))
                        }
                    }
                    val accepted = checkNotNull(model.finishImageEdit("photo", editor, accept = true))
                    assertFalse(snapshot.file.exists())
                    assertArrayEquals(reviewed, accepted.file.readBytes())
                    val expectedPreview = checkNotNull(localUploadPreview(accepted.source))
                    // Replace the path after the request but before the response, using another valid PNG of identical length.
                    val replacement = pngWithAuthor(BufferedImage(96, 64, BufferedImage.TYPE_INT_RGB), reviewed.size)
                    assertEquals(reviewed.size, replacement.size)
                    server.dispatcher =
                        object : Dispatcher() {
                            override fun dispatch(request: RecordedRequest): MockResponse {
                                accepted.file.writeBytes(replacement)
                                return MockResponse().setBody(url)
                            }
                        }
                    var completed: UploadRecord? = null
                    model.upload(checkNotNull(model.reviewedImage("photo")).source, config) { completed = it }
                    withTimeout(10_000) { model.progress.first { it == null } }
                    val record = checkNotNull(completed) { model.error.value?.message ?: "Edited upload did not complete" }
                    assertEquals(reviewed.size.toLong(), record.sizeBytes)
                    assertEquals(accepted.source.name, record.displayName)
                    assertEquals("image/png", record.mimeType)
                    assertArrayEquals(replacement, accepted.file.readBytes())
                    assertEditedMultipart(checkNotNull(server.takeRequest(5, TimeUnit.SECONDS)), record.displayName, reviewed)
                    val recent = AttachmentPrefsImpl(context).recentUploads.first().single { it.url == url }
                    assertEquals(record, recent)
                    assertEquals(expectedPreview, recent.preview)
                    val bytes = Base64.decode(checkNotNull(recent.preview?.thumbnailBase64), Base64.DEFAULT)
                    val thumb = checkNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size))
                    try {
                        assertEquals(96, thumb.width)
                        assertEquals(64, thumb.height)
                        assertTrue(Color.green(thumb.getPixel(12, 32)) > 230)
                        assertTrue(Color.blue(thumb.getPixel(84, 32)) > 230)
                        val covered = thumb.getPixel(48, 32)
                        assertTrue(maxOf(Color.red(covered), Color.green(covered), Color.blue(covered)) < 20)
                    } finally {
                        thumb.recycle()
                    }

                    // A retry must verify the review again, even with stripping disabled and original consent.
                    try {
                        uploader.upload(accepted.source, config.copy(stripMetadata = false), AttachmentUploadContext(allowOriginalMetadata = true)).last()
                        fail("Same-size replacement was uploaded")
                    } catch (_: IOException) {
                        assertEquals(1, server.requestCount)
                        assertEquals(recent, prefs.recentUploads.first().single { it.url == url })
                    }
                    model.replaceReviewedImage("photo")
                    assertFalse(accepted.file.exists())
                    assertTrue(cache.walkTopDown().none { it.isFile })
                    assertArrayEquals(before, original.readBytes())
                } finally {
                    store.clear()
                    Dispatchers.resetMain()
                    prefs.removeUpload(url)
                }
            }
        }

    private fun assertEditedMultipart(
        request: RecordedRequest,
        name: String,
        reviewed: ByteArray,
    ) {
        val boundary = checkNotNull(request.getHeader("Content-Type")).substringAfter("boundary=")
        val body = request.body.readByteArray()
        val text = body.toString(Charsets.ISO_8859_1)
        assertFalse(text.contains("private-location"))
        assertFalse(text.contains("private-author-location"))
        val header = "name=\"file\"; filename=\"$name\"\r\nContent-Type: image/png\r\n\r\n"
        assertTrue(text.contains(header))
        assertEquals(text.indexOf("filename="), text.lastIndexOf("filename="))
        val end = "\r\n--$boundary--\r\n"
        assertTrue(text.endsWith(end))
        assertArrayEquals(reviewed, body.copyOfRange(text.indexOf(header) + header.length, body.size - end.length))
    }

    private fun attachmentFactory(
        prefs: AttachmentPrefs,
        uploader: AttachmentUploader,
    ) = object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = AttachmentViewModel(prefs, uploader) as T
    }

    private fun pngWithAuthor(
        picture: BufferedImage,
        totalBytes: Int = 0,
    ): ByteArray {
        val encoded = ByteArrayOutputStream().also { ImageIO.write(picture, "png", it) }.toByteArray()
        // tEXt adds 12 bytes of framing. Pad the text when a valid same-size replacement is needed.
        val privateText = "Author\u0000private-author-location".padEnd((totalBytes - encoded.size - 12).coerceAtLeast(0)).toByteArray()
        val crc =
            CRC32().apply {
                update("tEXt".toByteArray())
                update(privateText)
            }
        val bytes = ByteArrayOutputStream(encoded.size + privateText.size + 12)
        DataOutputStream(bytes).use {
            it.write(encoded, 0, encoded.size - 12)
            it.writeInt(privateText.size)
            it.writeBytes("tEXt")
            it.write(privateText)
            it.writeInt(crc.value.toInt())
            it.write(encoded, encoded.size - 12, 12)
        }
        return bytes.toByteArray()
    }

    @Test
    fun hostedReceiptIsDurableWhenUploadIsCancelledDuringOptionalPreview() =
        runBlocking {
            val cache = temporary.newFolder()
            val context =
                object : ContextWrapper(ApplicationProvider.getApplicationContext<Context>()) {
                    override fun getCacheDir(): File = cache
                }
            val prefs = AttachmentPrefsImpl(context)
            prefs.clearUploadHistory()
            val started = CompletableDeferred<LocalUploadPreview>()
            var saves = 0
            val pausingPrefs =
                object : AttachmentPrefs by prefs {
                    override suspend fun addUpload(record: UploadRecord) {
                        saves++
                        prefs.addUpload(record)
                    }

                    override suspend fun updateUploadPreview(
                        record: UploadRecord,
                        preview: LocalUploadPreview,
                    ) {
                        started.complete(preview)
                        awaitCancellation()
                    }
                }
            val uploader = AttachmentUploaderImpl(context, NoopConnectionManager(), MediaRouteResolver { null }, UploadMetadataSanitizer(context), pausingPrefs)
            val file = temporary.newFile("receipt.txt").apply { writeText("local preview") }
            withUploadServer { server ->
                val config =
                    PasteBackendConfig(
                        backend = AttachmentBackend.CUSTOM_0X0,
                        customEndpoint = server.url("/upload").toString(),
                        stripMetadata = false,
                    )
                server.enqueue(MockResponse().setBody("https://example.com/receipt.txt"))
                val upload =
                    launch {
                        uploader.upload(AttachmentSource.LocalFile(file, file.name, "text/plain"), config).collect {
                            if (it is UploadProgress.Complete) fail("Cancelled upload emitted Complete")
                        }
                    }
                val receipt =
                    try {
                        assertEquals("local preview", withTimeout(5_000) { started.await() }.textSnippet)
                        assertTrue("Preview enrichment retained staged bytes", cache.listFiles().orEmpty().isEmpty())
                        AttachmentPrefsImpl(context).recentUploads.first().single()
                    } finally {
                        upload.cancelAndJoin()
                    }
                assertEquals("https://example.com/receipt.txt", receipt.url)
                assertEquals(config.customEndpoint, receipt.endpoint)
                assertEquals(file.name, receipt.displayName)
                assertNull(receipt.preview)
                assertEquals(receipt, AttachmentPrefsImpl(context).recentUploads.first().single())
                assertEquals(1, saves)
                assertEquals(1, server.requestCount)
            }
        }

    private suspend fun withUploadServer(test: suspend (MockWebServer) -> Unit) {
        val password = "media-test".toCharArray()
        val store = KeyStore.getInstance("PKCS12")
        javaClass.getResourceAsStream("/network-media.p12")!!.use { store.load(it, password) }
        val keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(store, password) }
        val trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(store) }
        val tls = SSLContext.getInstance("TLS").apply { init(keys.keyManagers, trust.trustManagers, null) }
        val previousTls = HttpsURLConnection.getDefaultSSLSocketFactory()
        val previousVerifier = HttpsURLConnection.getDefaultHostnameVerifier()
        val server = MockWebServer()
        server.useHttps(tls.socketFactory, false)
        HttpsURLConnection.setDefaultSSLSocketFactory(tls.socketFactory)
        HttpsURLConnection.setDefaultHostnameVerifier { _, _ -> true }
        try {
            server.start()
            test(server)
        } finally {
            server.shutdown()
            HttpsURLConnection.setDefaultSSLSocketFactory(previousTls)
            HttpsURLConnection.setDefaultHostnameVerifier(previousVerifier)
        }
    }

    @Test
    @Config(sdk = [27, 28])
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun jpegOrientationAndGifFitInBoundedThumbnails() {
        val jpeg = temporary.newFile("rotated.jpg")
        // Let GIF exercise decoder sampling; the SDK 28 Robolectric JPEG sampling JNI crashes on this host.
        val bytes = ByteArrayOutputStream()
        val bitmap = Bitmap.createBitmap(320, 160, Bitmap.Config.ARGB_8888)
        try {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 80, bytes))
        } finally {
            bitmap.recycle()
        }
        val original = bytes.toByteArray()
        val exifOrientation6 = HexFormat.of().parseHex("ffe1002245786966000049492a0008000000010012010300010000000600000000000000")
        jpeg.outputStream().use {
            it.write(original, 0, 2)
            it.write(exifOrientation6)
            it.write(original, 2, original.size - 2)
        }
        val oriented = decodePreview(localUploadPreview(AttachmentSource.LocalFile(jpeg, jpeg.name, "image/jpeg")))
        assertEquals(96, oriented.outWidth)
        assertEquals(192, oriented.outHeight)

        val gif = temporary.newFile("first-frame.gif")
        ImageIO.write(BufferedImage(680, 340, BufferedImage.TYPE_BYTE_INDEXED), "gif", gif)
        val frame = decodePreview(localUploadPreview(AttachmentSource.LocalFile(gif, gif.name, "image/gif")))
        assertEquals(192, frame.outWidth)
        assertEquals(96, frame.outHeight)
    }

    private fun decodePreview(preview: LocalUploadPreview?): BitmapFactory.Options {
        val thumbnail = checkNotNull(preview?.thumbnailBase64)
        assertTrue(thumbnail.length <= MAX_UPLOAD_PREVIEW_BASE64_LENGTH)
        val bytes = Base64.decode(thumbnail, Base64.DEFAULT)
        return BitmapFactory.Options().apply {
            inJustDecodeBounds = true
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, this)
        }
    }
}
