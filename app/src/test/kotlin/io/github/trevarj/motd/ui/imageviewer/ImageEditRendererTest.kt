package io.github.trevarj.motd.ui.imageviewer

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.test.core.app.ApplicationProvider
import io.github.trevarj.motd.attachment.AttachmentSource
import io.github.trevarj.motd.attachment.DEFAULT_PUBLIC_LIMIT_BYTES
import io.github.trevarj.motd.attachment.HostedImageSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.Base64
import java.util.HexFormat
import java.util.concurrent.Executor
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ImageEditRendererTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test
    fun exifReflectionsAndQuarterTurnsNormalizeEachJpegPixelExactlyOnce() =
        runBlocking {
            // Six distinct grey levels, ABC over DEF. Compare against the actual JPEG samples, not pre-compression RGB.
            val grid = BufferedImage(3, 2, BufferedImage.TYPE_INT_RGB)
            repeat(6) { grid.setRGB(it % 3, it / 3, it * 0x333333) }
            val jpeg = ByteArrayOutputStream().also { ImageIO.write(grid, "jpg", it) }.toByteArray()
            val raw = checkNotNull(BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)).pixels()
            assertEquals(6, raw.toSet().size)
            val orders = mapOf(2 to "CBAFED", 3 to "FEDCBA", 4 to "DEFABC", 5 to "ADBECF", 6 to "DAEBFC", 7 to "FCEBDA", 8 to "CFBEAD")
            for ((orientation, order) in orders) {
                val app1 = HexFormat.of().parseHex("ffe1002245786966000049492a0008000000010012010300010000000${orientation}00000000000000")
                val file = temporary.newFile("orientation-$orientation.jpg")
                file.outputStream().use {
                    it.write(jpeg, 0, 2)
                    it.write(app1)
                    it.write(jpeg, 2, jpeg.size - 2)
                }
                capture(file, "image/jpeg").use { snapshot ->
                    val source = decodeEditorImage(snapshot)
                    val output = EditRenderer().flatten(source, EditPage(source.frame), null)
                    assertEquals(if (orientation < 5) 3 else 2, output.width)
                    assertEquals(if (orientation < 5) 2 else 3, output.height)
                    assertArrayEquals("EXIF $orientation", IntArray(6) { raw[order[it] - 'A'] }, output.pixels())
                }
            }
        }

    @Test
    fun rotatingPendingCropKeepsSourceInkAndTheUncutPortionOfAnOvalCoverAligned() {
        val grid = Bitmap.createBitmap(32, 24, Bitmap.Config.ARGB_8888)
        for (y in 0 until grid.height) {
            for (x in 0 until grid.width) grid.setPixel(x, y, Color.rgb(x, y, 128))
        }
        val source = EditorImage(grid)
        val document = EditDocument(source.frame)
        val stroke = InkBuilder(Offset(10f, 6f), Pen(InkColor.RED, 4), 1f)
        stroke.add(Offset(22f, 6f), finish = true)
        document.place(stroke.ink)
        document.place(Region(EditTool.COVER, IntOffset(12, 8), IntOffset(20, 18), Figure.OVAL))
        document.choose(EditTool.CROP)
        document.crop = IntRect(8, 2, 17, 21)
        document.rotate()
        document.applyCrop()
        val renderer = EditRenderer()
        val rotated = renderer.flatten(source, document.page, null)
        assertEquals(19, rotated.width)
        assertEquals(9, rotated.height)
        // Destination (x,y) came from (8+y,20-x). The right half of the original oval was cut off, not resized.
        assertEquals(grid.getPixel(9, 19), rotated.getPixel(1, 1))
        assertEquals(InkColor.RED.argb, rotated.getPixel(14, 5))
        assertEquals(Color.BLACK, rotated.getPixel(11, 8))
        assertEquals(grid.getPixel(12, 9), rotated.getPixel(11, 4))
        document.choose(EditTool.CROP)
        document.crop = IntRect(1, 2, 18, 9)
        document.applyCrop()
        val inset = renderer.flatten(source, document.page, null)
        assertEquals(InkColor.RED.argb, inset.getPixel(13, 3))
        assertEquals(Color.BLACK, inset.getPixel(10, 6))
        assertEquals(grid.getPixel(10, 19), inset.getPixel(0, 0))
        document.undo()
        assertArrayEquals(rotated.pixels(), renderer.flatten(source, document.page, null).pixels())
    }

    @Test
    fun hiddenAndCroppedPixelsCannotInfluenceBlurEdgesOrReappearUnderInkAndShapes() =
        runBlocking {
            suspend fun render(secret: Int): ByteArray {
                val picture = BufferedImage(96, 80, BufferedImage.TYPE_INT_RGB)
                for (y in 8 until 72) {
                    for (x in 8 until 88) picture.setRGB(x, y, if (x in 32 until 64 && y in 24 until 56) secret else Color.WHITE)
                }
                for (y in 0 until 8) {
                    for (x in 0 until 96) picture.setRGB(x, y, secret)
                }
                capture(picture).use { snapshot ->
                    val source = decodeEditorImage(snapshot)
                    val frame = source.frame.crop(IntRect(8, 8, 88, 72))
                    val cover = Region(EditTool.COVER, IntOffset(24, 16), IntOffset(56, 48))
                    val blur = Region(EditTool.BLUR, IntOffset.Zero, IntOffset(80, 64), strength = 5)
                    val red = Pen(InkColor.RED, 4)
                    val box = Region(EditTool.SHAPES, IntOffset(10, 24), IntOffset(40, 50), Figure.RECTANGLE, red)
                    val oval = Region(EditTool.SHAPES, IntOffset(40, 8), IntOffset(72, 32), Figure.OVAL, Pen(InkColor.BLUE, 4))
                    val arrow = Region(EditTool.SHAPES, IntOffset(16, 40), IntOffset(64, 40), Figure.ARROW, red)
                    val ink = InkBuilder(Offset(20f, 40f), Pen(InkColor.BLUE, 4), 1f)
                    ink.add(Offset(56f, 40f), finish = true)
                    val page = EditPage(frame, listOf(blur, cover, box, oval, arrow, ink.ink))
                    val levels = page.blurLevels()
                    // A preview was prepared before the user added the cover. Reusing its samples would leak a colored halo.
                    val old = prepareBlurs(source, BlurInput(frame, emptyList()), levels, null)
                    assertEquals(secret, old.images.getValue(5).getPixel(40, 32))
                    val layers = prepareBlurs(source, BlurInput(frame, page.covers), levels, old)
                    val samples = layers.images.getValue(5)
                    assertEquals(Color.BLACK, samples.getPixel(40, 32))
                    assertEquals(Color.WHITE, samples.getPixel(40, 0))
                    val edge = samples.getPixel(23, 18)
                    assertTrue(Color.red(edge) in 1..254)
                    assertEquals(Color.red(edge), Color.green(edge))
                    assertEquals(Color.red(edge), Color.blue(edge))
                    val preview = Bitmap.createBitmap(80, 64, Bitmap.Config.ARGB_8888)
                    EditRenderer().preview(Canvas(preview), source, page, layers, null, -1)
                    stageEditedImage(snapshot, source, page, layers).use { edited ->
                        val png = edited.snapshot.file.readBytes()
                        val decoded = ImageIO.read(png.inputStream())
                        val pixels = decoded.getRGB(0, 0, 80, 64, null, 0, 80)
                        assertArrayEquals(preview.pixels(), pixels)
                        assertArrayEquals(edited.image.bitmap.pixels(), pixels)
                        assertEquals(edge, decoded.getRGB(23, 18))
                        assertEquals(InkColor.RED.argb, decoded.getRGB(16, 24))
                        assertEquals(InkColor.BLUE.argb, decoded.getRGB(71, 20))
                        assertEquals(InkColor.RED.argb, decoded.getRGB(58, 43)) // arrowhead, not shaft
                        assertEquals(InkColor.BLUE.argb, decoded.getRGB(18, 32))
                        for (y in 16 until 48) {
                            for (x in 24 until 56) assertEquals(Color.BLACK, decoded.getRGB(x, y))
                        }
                        return png
                    }
                }
            }
            assertArrayEquals("Even the blur ring must be independent of hidden colors", render(Color.RED), render(Color.BLUE))
        }

    @Test
    fun stagedPngFlattensAlphaOntoWhiteAndContainsOnlyOpaqueRgbPixels() =
        runBlocking {
            val picture = BufferedImage(3, 1, BufferedImage.TYPE_INT_ARGB)
            picture.setRGB(0, 0, 0x00ff0000)
            picture.setRGB(1, 0, 0x8000ffff.toInt())
            picture.setRGB(2, 0, Color.MAGENTA)
            capture(picture).use { snapshot ->
                val image = decodeEditorImage(snapshot)
                val page = EditPage(image.frame).rotated()
                stageEditedImage(snapshot, image, page, null).use { edited ->
                    val png = edited.snapshot.file.readBytes()
                    assertArrayEquals(MessageDigest.getInstance("SHA-256").digest(png), edited.snapshot.contentDigest)
                    val decoded = ImageIO.read(png.inputStream())
                    assertFalse(decoded.colorModel.hasAlpha())
                    assertEquals(1, decoded.width)
                    assertEquals(3, decoded.height)
                    assertEquals(Color.WHITE, decoded.getRGB(0, 0))
                    assertEquals(Color.rgb(127, 255, 255), decoded.getRGB(0, 1))
                    assertEquals(Color.MAGENTA, decoded.getRGB(0, 2))
                    val chunks = ByteBuffer.wrap(png).apply { position(8) }
                    val types = mutableListOf<String>()
                    while (chunks.hasRemaining()) {
                        val size = chunks.int
                        types += String(png, chunks.position(), 4, Charsets.US_ASCII)
                        chunks.position(chunks.position() + size + 8)
                    }
                    assertEquals(listOf("IHDR", "IDAT", "IEND"), types.distinct())
                }
                snapshot.verify()
                assertEquals(
                    listOf(snapshot.file),
                    snapshot.file.parentFile!!
                        .listFiles()!!
                        .toList(),
                )
            }
        }

    @Test
    fun decodableAnimationsCannotBecomeSingleFrameEdits() =
        runBlocking {
            // Two-frame fixtures: red/blue APNG and GIF, and a one-pixel WebP frame moving across a three-pixel canvas.
            val animations =
                mapOf(
                    "image/png" to
                        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAIAAACQd1PeAAAACGFjVEwAAAACAAAAAPONk3AAAAAaZmNUTAAAAAAAAAABAAAAAQAAAAAAAAAAAAEACgAAWn8w0AAAAAxJREFUeJxj+M/AAAADAQEAyf6S7wAAABpmY1RMAAAAAQAAAAEAAAABAAAAAAAAAAAAAQAKAADBDNoEAAAAEGZkQVQAAAACeJxjYGD4DwABAwEAaL/t9AAAAABJRU5ErkJggg==",
                    "image/webp" to
                        "UklGRpAAAABXRUJQVlA4WAoAAAACAAAAAgAAAAAAQU5JTQYAAAD/////AABBTk1GLgAAAAAAAAAAAAAAAAAAAGQAAAFWUDggFgAAADABAJ0BKgEAAQAOwP4lpAADcAAAAABBTk1GLgAAAAEAAAAAAAAAAAAAAGQAAAFWUDggFgAAADABAJ0BKgEAAQAOwP4lpAADcAAAAAA=",
                    "image/gif" to "R0lGODlhAQABAIAAAP8AAAAA/yH5BAAKAAAALAAAAAABAAEAAAICRAEAIfkEAAoAAAAsAAAAAAEAAQAAAgJMAQA7",
                )
            for ((mime, encoded) in animations) {
                val file = temporary.newFile().apply { writeBytes(Base64.getDecoder().decode(encoded)) }
                capture(file, mime).use { snapshot ->
                    assertEquals(mime, snapshot.detectedImageMime)
                    checkNotNull(BitmapFactory.decodeFile(snapshot.file.path)).recycle()
                    try {
                        decodeEditorImage(snapshot)
                        fail("$mime lost its animation")
                    } catch (_: IOException) {
                        snapshot.verify()
                    }
                }
            }
        }

    @Test
    fun cancellingAfterEncodingButBeforeMainReceivesTheReviewReleasesBothFiles() =
        runBlocking {
            // Stop exactly at the return from the IO worker, with a completed PNG still awaiting delivery.
            val posts = LinkedBlockingQueue<Runnable>()
            val scope = CoroutineScope(Executor { posts.add(it) }.asCoroutineDispatcher())

            fun next() = checkNotNull(posts.poll(5, TimeUnit.SECONDS)) { "Missing editor continuation" }
            val original = capture(BufferedImage(16, 8, BufferedImage.TYPE_INT_RGB))
            try {
                original.use { snapshot ->
                    ImageEditorSession(snapshot, scope).use { session ->
                        while (session.document == null && session.error == null) next().run()
                        checkNotNull(session.document).rotate()
                        session.review()
                        next().run()
                        val delivery = next()
                        val staged =
                            snapshot.file.parentFile!!
                                .listFiles()!!
                                .single { it != snapshot.file }
                        assertEquals(8, ImageIO.read(staged).width)
                        session.resumeEditing()
                        delivery.run()
                        assertNull(session.result)
                        assertFalse(staged.exists())
                        snapshot.verify()
                    }
                }
                assertFalse(original.file.exists())
            } finally {
                scope.cancel()
            }
        }

    private suspend fun capture(image: BufferedImage): HostedImageSnapshot = capture(temporary.newFile().also { ImageIO.write(image, "png", it) }, "image/png")

    private suspend fun capture(
        file: File,
        mime: String,
    ): HostedImageSnapshot {
        val context =
            object : ContextWrapper(ApplicationProvider.getApplicationContext<Context>()) {
                override fun getCacheDir(): File = temporary.root
            }
        return checkNotNull(HostedImageSnapshot.capture(context, AttachmentSource.LocalFile(file, file.name, mime), DEFAULT_PUBLIC_LIMIT_BYTES))
    }

    private fun Bitmap.pixels() = IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) }
}
