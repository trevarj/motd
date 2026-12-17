package io.github.trevarj.motd.ai

import android.os.CancellationSignal
import io.github.trevarj.motd.ai.text.BuildConfig
import java.io.EOFException
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.util.zip.GZIPInputStream
import java.util.zip.ZipException
import javax.net.ssl.HttpsURLConnection
import io.github.trevarj.motd.ai.nemotron.BuildConfig as NemotronConfig

internal data class AiModelIntegrity(
    val sizeBytes: Long,
    val sha256: String,
)

internal data class AiModelArtifact(
    val url: String,
    val sizeBytes: Long,
    val sha256: String,
) {
    val fileName: String get() = url.substringAfterLast('/')
    val repository: String get() = url.substringAfter("huggingface.co/").substringBefore("/resolve/")
    val integrity: AiModelIntegrity get() = AiModelIntegrity(sizeBytes, sha256)

    companion object {
        val Qwen = AiModelArtifact(BuildConfig.TEXT_MODEL_URL, BuildConfig.TEXT_MODEL_BYTES, BuildConfig.TEXT_MODEL_SHA256)
        val Nemotron = AiModelArtifact(NemotronConfig.NEMOTRON_MODEL_URL, NemotronConfig.NEMOTRON_MODEL_BYTES, NemotronConfig.NEMOTRON_MODEL_SHA256)
        val WhisperBase =
            AiModelArtifact(
                "https://huggingface.co/ggerganov/whisper.cpp/resolve/5359861c739e955e79d9a303bcbc70fb988958b1/ggml-base-q5_1.bin",
                59_707_625L,
                "422f1ae452ade6f30a004d7e5c6a43195e4433bc370bf23fac9cc591f01a8898",
            )
    }
}

internal data class AiEnglishFastArtifact(
    val integrity: AiModelIntegrity,
    val parts: List<AiGzipModelPart>,
) {
    val displayName: String get() = "TinyASR (English)"
    val repository: String get() = "dkaraush/tinyasr"

    companion object {
        private const val MODEL_BASE =
            "https://raw.githubusercontent.com/dkaraush/tinyasr/70ba462fabf7683f1da0252f8223a94396aca4f6/models/"

        val Pinned =
            AiEnglishFastArtifact(
                AiModelIntegrity(40_461_808L, "226f266c092be2a3eb6ec049807e1fe92a3f39dc49fd6d1c6eb101773405892f"),
                listOf(
                    AiGzipModelPart("${MODEL_BASE}en-ru-uk.tzf.gz", 33_400_935L, 38_257_705L),
                    AiGzipModelPart("${MODEL_BASE}silero_vad.onnx.gz", 1_936_861L, 2_204_103L),
                ),
            )
    }
}

internal data class AiGzipModelPart(
    val url: String,
    val packedBytes: Long,
    val unpackedBytes: Long,
) {
    val fileName: String get() = url.substringAfterLast('/')

    /** The caller owns [input]; closing the inflated stream only releases the inflater. */
    fun inflate(input: InputStream): InputStream {
        var received = 0L
        val packed =
            object : InputStream() {
                override fun read(): Int {
                    if (received == packedBytes) return -1
                    return input.read().also { if (it >= 0) received++ }
                }

                override fun read(
                    buffer: ByteArray,
                    offset: Int,
                    length: Int,
                ): Int {
                    if (length == 0) return 0
                    if (received == packedBytes) return -1
                    return input.read(buffer, offset, minOf(length.toLong(), packedBytes - received).toInt()).also {
                        if (it > 0) received += it
                    }
                }
            }
        return gzipRead {
            object : GZIPInputStream(packed, 8192) {
                private var decoded = 0L
                private var verified = false

                override fun read(
                    buffer: ByteArray,
                    offset: Int,
                    length: Int,
                ): Int =
                    gzipRead read@{
                        if (length == 0) return@read 0
                        if (verified) return@read -1
                        if (decoded == unpackedBytes) {
                            if (super.read(buffer, offset, 1) != -1 || received != packedBytes || input.read() != -1) {
                                throw AiLabsException(AiLabsFailureKind.CHECKSUM_MISMATCH)
                            }
                            verified = true
                            return@read -1
                        }
                        val count = super.read(buffer, offset, minOf(length.toLong(), unpackedBytes - decoded).toInt())
                        if (count < 0) throw AiLabsException(AiLabsFailureKind.CHECKSUM_MISMATCH)
                        decoded += count
                        count
                    }
            }
        }
    }
}

private inline fun <T> gzipRead(read: () -> T): T =
    try {
        read()
    } catch (_: EOFException) {
        throw AiLabsException(AiLabsFailureKind.CHECKSUM_MISMATCH)
    } catch (_: ZipException) {
        throw AiLabsException(AiLabsFailureKind.CHECKSUM_MISMATCH)
    }

/** No credentials, cookies, signed URL diagnostics, or automatic redirect handling. */
internal fun openModelDownload(
    url: String,
    cancellationSignal: CancellationSignal = CancellationSignal(),
    mozillaAttachment: Boolean = false,
    onHop: (String) -> Unit = {},
): InputStream {
    val pinnedRaw = !mozillaAttachment && AiEnglishFastArtifact.Pinned.parts.any { it.url == url }
    var next = url
    try {
        repeat(6) { hop ->
            val uri = URI(next)
            val host = uri.host?.lowercase() ?: throw AiLabsException(AiLabsFailureKind.NETWORK)
            val trustedHost =
                when {
                    mozillaAttachment -> {
                        host == "firefox-settings-attachments.cdn.mozilla.net" && next == url &&
                            uri.rawPath.startsWith("/main-workspace/translations-models/")
                    }

                    pinnedRaw -> {
                        host == "raw.githubusercontent.com" && next == url
                    }

                    else -> {
                        host == "huggingface.co" || host.endsWith(".huggingface.co") || host.endsWith(".hf.co")
                    }
                }
            if (uri.scheme != "https" || uri.rawUserInfo != null || uri.port !in listOf(-1, 443) || !trustedHost) {
                throw AiLabsException(AiLabsFailureKind.NETWORK)
            }
            onHop(host)
            val connection = uri.toURL().openConnection() as HttpsURLConnection
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.setRequestProperty("Accept", "application/octet-stream")
            connection.setRequestProperty("Accept-Encoding", "identity")
            connection.setRequestProperty("Cookie", "")
            connection.useCaches = false
            cancellationSignal.setOnCancelListener { connection.disconnect() }
            cancellationSignal.throwIfCanceled()
            try {
                val status = connection.responseCode
                if (status in listOf(301, 302, 303, 307, 308)) {
                    if (mozillaAttachment || pinnedRaw || hop == 5) throw AiLabsException(AiLabsFailureKind.NETWORK)
                    val location = connection.getHeaderField("Location") ?: throw AiLabsException(AiLabsFailureKind.NETWORK)
                    next = uri.resolve(location).toString()
                    connection.disconnect()
                } else {
                    if (status != 200) throw AiLabsException(AiLabsFailureKind.NETWORK)
                    val mime =
                        connection.contentType
                            ?.substringBefore(';')
                            ?.trim()
                            ?.lowercase()
                    val acceptedMime =
                        mime == null || mime == "application/octet-stream" || mime == "binary/octet-stream" ||
                            when {
                                mozillaAttachment -> mime == "text/plain" && uri.rawPath.endsWith(".spm")
                                pinnedRaw -> mime == "application/gzip" || mime == "application/x-gzip"
                                else -> mime == "application/gguf" || mime == "application/x-gguf"
                            }
                    if (!acceptedMime) {
                        throw AiLabsException(AiLabsFailureKind.NETWORK)
                    }
                    val encoding = connection.contentEncoding
                    if (encoding != null && !encoding.equals("identity", ignoreCase = true)) throw AiLabsException(AiLabsFailureKind.NETWORK)
                    return object : FilterInputStream(connection.inputStream) {
                        override fun read(): Int = networkRead { super.read() }

                        override fun read(
                            buffer: ByteArray,
                            offset: Int,
                            length: Int,
                        ): Int = networkRead { super.read(buffer, offset, length) }

                        override fun close() {
                            try {
                                super.close()
                            } finally {
                                connection.disconnect()
                            }
                        }
                    }
                }
            } catch (failure: Throwable) {
                connection.disconnect()
                throw failure
            }
        }
    } catch (failure: AiLabsException) {
        throw failure
    } catch (_: Exception) {
        throw AiLabsException(AiLabsFailureKind.NETWORK)
    }
    throw AiLabsException(AiLabsFailureKind.NETWORK)
}

private inline fun <T> networkRead(read: () -> T): T =
    try {
        read()
    } catch (_: IOException) {
        throw AiLabsException(AiLabsFailureKind.NETWORK)
    }
