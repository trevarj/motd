package io.github.trevarj.motd.ui.imageviewer

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ColorSpace
import androidx.exifinterface.media.ExifInterface
import io.github.trevarj.motd.attachment.HostedImageSnapshot
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.Closeable
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.util.zip.CRC32
import java.util.zip.Deflater

private const val MAX_BYTES = 52L * 1024 * 1024
private const val MAX_PIXELS = 16_777_216L
private const val MAX_EDGE = 8192
private const val MAX_CHUNKS = 8192

internal class EditorImageTooLarge : IOException()

internal val HostedImageSnapshot.supportsEditing: Boolean
    get() =
        origin != HostedImageSnapshot.Origin.BATCH &&
            (detectedImageMime == "image/jpeg" || detectedImageMime == "image/png" || detectedImageMime == "image/webp")

/** BitmapFactory can return a plausible first frame for an animated image. Refuse
 * those containers (including APNG on pre-APNG platforms) before allocating pixels. */
private suspend fun requireSingleFrame(snapshot: HostedImageSnapshot) {
    val context = currentCoroutineContext()
    RandomAccessFile(snapshot.file, "r").use { file ->
        val size = file.length()
        val png = snapshot.detectedImageMime == "image/png"
        val webp = snapshot.detectedImageMime == "image/webp"
        if (png) {
            file.seek(8)
        } else if (webp) {
            file.seek(12)
        } else {
            file.seek(2)
        }
        repeat(MAX_CHUNKS) {
            context.ensureActive()
            val next =
                when {
                    png -> {
                        val length = file.readInt().toLong() and 0xffffffffL
                        when (file.readInt()) {
                            0x6163544c, 0x6663544c, 0x66644154 -> throw IOException("Animated PNG")

                            // acTL, fcTL, fdAT
                            0x49454e44 -> return // IEND
                        }
                        file.filePointer + length + 4
                    }

                    webp -> {
                        if (file.filePointer == size) return
                        val chunk = file.readInt()
                        val length = Integer.reverseBytes(file.readInt()).toLong() and 0xffffffffL
                        val end = file.filePointer + length + (length and 1L)
                        if (chunk == 0x414e494d || chunk == 0x414e4d46 || (chunk == 0x56503858 && file.readUnsignedByte() and 2 != 0)) {
                            throw IOException("Animated WebP")
                        }
                        end
                    }

                    else -> {
                        if (file.readUnsignedByte() != 0xff) throw IOException("Invalid JPEG marker")
                        var marker = file.readUnsignedByte()
                        var padding = 0
                        while (marker == 0xff) {
                            if (++padding > MAX_CHUNKS) throw IOException("Excessive JPEG padding")
                            marker = file.readUnsignedByte()
                        }
                        if (marker == 0xda) return // SOS; camera MPO directories are APP2 header segments.
                        val length = file.readUnsignedShort() - 2
                        if (length < 0) throw IOException("Invalid JPEG segment")
                        val end = file.filePointer + length
                        if (marker == 0xe2 && length >= 4 && file.readInt() == 0x4d504600) throw IOException("Multi-picture JPEG")
                        end
                    }
                }
            if (next > size) throw IOException("Truncated image")
            file.seek(next)
        }
        throw IOException("Too many image chunks")
    }
}

/** Runs only on the editor worker with a live snapshot lease. No provider, network
 * decoder, disk image cache, hardware bitmap or saved-state bitmap is involved. */
internal suspend fun decodeEditorImage(snapshot: HostedImageSnapshot): EditorImage {
    if (!snapshot.supportsEditing) throw IOException("Unsupported image")
    if (snapshot.file.length() > MAX_BYTES) throw EditorImageTooLarge()
    snapshot.verify()
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(snapshot.file.path, options)
    val width = options.outWidth
    val height = options.outHeight
    if (width <= 0 || height <= 0 || options.outMimeType != snapshot.detectedImageMime) throw IOException("Invalid image")
    // At most two full-sized ARGB surfaces are live: source + scratch or source + verification.
    val pixelBudget = minOf(MAX_PIXELS, Runtime.getRuntime().maxMemory() / 12L)
    if (width > MAX_EDGE || height > MAX_EDGE || width.toLong() * height > pixelBudget) throw EditorImageTooLarge()
    requireSingleFrame(snapshot)
    val orientation = ExifInterface(snapshot.file).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
    currentCoroutineContext().ensureActive()
    options.inJustDecodeBounds = false
    options.inScaled = false
    options.inPreferredConfig = Bitmap.Config.ARGB_8888
    options.inPreferredColorSpace = ColorSpace.get(ColorSpace.Named.SRGB)
    val bitmap = BitmapFactory.decodeFile(snapshot.file.path, options) ?: throw IOException("Unable to decode image")
    currentCoroutineContext().ensureActive()
    if (bitmap.width != width || bitmap.height != height) throw IOException("Decoded dimensions changed")
    bitmap.prepareToDraw()
    return EditorImage(bitmap, orientation)
}

internal class EditedImage(
    val snapshot: HostedImageSnapshot,
    val image: EditorImage,
) : Closeable {
    override fun close() = snapshot.close()
}

/** Write RGB rows directly as a single-frame PNG. No imported chunks, alpha, EXIF,
 * encoder-specific color tags, thumbnail, or original filename can enter the file.
 * Compress in bounded chunks so a cancelled session does not block in Bitmap.compress. */
private class PngWriter(
    private val output: DataOutputStream,
) {
    private val crc = CRC32()
    private val buffer = ByteArray(32 * 1024)

    private fun chunk(
        type: Int,
        bytes: ByteArray,
        length: Int = bytes.size,
    ) {
        if (output.size() + length + 12 > MAX_BYTES) throw EditorImageTooLarge()
        output.writeInt(length)
        output.writeInt(type)
        output.write(bytes, 0, length)
        crc.reset()
        for (shift in 24 downTo 0 step 8) crc.update(type ushr shift)
        crc.update(bytes, 0, length)
        output.writeInt(crc.value.toInt())
    }

    suspend fun write(bitmap: Bitmap): ByteArray {
        output.writeInt(0x89504e47.toInt())
        output.writeInt(0x0d0a1a0a)
        val header =
            ByteBuffer
                .allocate(13)
                .putInt(bitmap.width)
                .putInt(bitmap.height)
                .put(8)
                .put(2)
        chunk(0x49484452, header.array())
        val deflater = Deflater(3)
        try {
            val hash =
                bitmap.rgbDigest { row ->
                    // PNG Sub filter. Reverse traversal preserves the previous pixel for subtraction.
                    for (i in row.lastIndex downTo 4) row[i] = (row[i] - row[i - 3]).toByte()
                    deflater.setInput(row)
                    while (!deflater.needsInput()) emit(deflater)
                }
            deflater.finish()
            while (!deflater.finished()) {
                currentCoroutineContext().ensureActive()
                emit(deflater)
            }
            chunk(0x49454e44, buffer, 0)
            return hash
        } finally {
            deflater.end()
        }
    }

    private fun emit(deflater: Deflater) {
        val length = deflater.deflate(buffer)
        if (length > 0) chunk(0x49444154, buffer, length)
    }
}

private suspend inline fun Bitmap.rgbDigest(consume: (ByteArray) -> Unit): ByteArray {
    val digest = MessageDigest.getInstance("SHA-256")
    val pixels = IntArray(width)
    val row = ByteArray(1 + width * 3)
    row[0] = 1
    val context = currentCoroutineContext()
    for (y in 0 until height) {
        context.ensureActive()
        getPixels(pixels, 0, width, 0, y, width, 1)
        var index = 1
        for (pixel in pixels) {
            if (pixel ushr 24 != 255) throw IOException("Transparent output pixel")
            row[index++] = (pixel ushr 16).toByte()
            row[index++] = (pixel ushr 8).toByte()
            row[index++] = pixel.toByte()
        }
        digest.update(row, 1, row.size - 1)
        consume(row)
    }
    return digest.digest()
}

internal suspend fun stageEditedImage(
    original: HostedImageSnapshot,
    image: EditorImage,
    page: EditPage,
    blurs: BlurLayers?,
): EditedImage {
    currentCoroutineContext().ensureActive()
    val file = File.createTempFile("edit-", ".png", checkNotNull(original.file.parentFile))
    var accepted = false
    try {
        val digest = MessageDigest.getInstance("SHA-256")
        val rendered = EditRenderer().flatten(image, page, blurs)
        val expected =
            try {
                DataOutputStream(DigestOutputStream(file.outputStream().buffered(), digest)).use { PngWriter(it).write(rendered) }
            } finally {
                rendered.recycle()
            }
        currentCoroutineContext().ensureActive()
        val decoded = BitmapFactory.decodeFile(file.path) ?: throw IOException("Invalid edited PNG")
        if (decoded.width != page.frame.width || decoded.height != page.frame.height || !MessageDigest.isEqual(expected, decoded.rgbDigest {})) {
            throw IOException("Edited pixels changed")
        }
        decoded.prepareToDraw()
        val snapshot = HostedImageSnapshot.editedPng(file, digest.digest())
        return EditedImage(snapshot, EditorImage(decoded)).also { accepted = true }
    } finally {
        if (!accepted) file.delete()
    }
}
