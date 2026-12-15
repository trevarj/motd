package io.github.trevarj.motd.ai

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.StatFs
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.BufferedSource
import okio.buffer
import okio.source
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.Proxy
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

private const val ASSET = "whisper-catalog.json"
private const val PATH = "app/src/main/assets/$ASSET"
private const val OWNER = "trevarj"
private const val OWNER_ID = 5448324
private const val COMMITS = "https://api.github.com/repos/$OWNER/motd/commits?sha=main&path=$PATH&per_page=1"
private const val MAX_BYTES = 64 * 1024L
private const val MIB = 1024L * 1024L
private val commitId = Regex("[0-9a-f]{40}")
private val whisperFile = Regex("ggml-(tiny|base|small|medium)(?:-(q5_[01]|q8_0))?\\.bin")

// Keep this independent of authenticated, proxied or device-identifying clients.
private val catalogHttp by lazy {
    OkHttpClient
        .Builder()
        .proxy(Proxy.NO_PROXY)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .callTimeout(10, TimeUnit.SECONDS)
        .build()
}

internal data class WhisperCatalogModel(
    val file: String,
    val commit: String,
    val bytes: Long,
    val sha256: String,
    val minimumRamMiB: Int,
    val recommendedRamMiB: Int,
) {
    val artifact: AiModelArtifact
    val architecture: String
    val quantization: String
    val displayName: String

    init {
        val match = requireNotNull(whisperFile.matchEntire(file))
        require(commitId.matches(commit) && isValidAiModelId(sha256))
        require(file != AiModelArtifact.WhisperBase.fileName && sha256 != AiModelArtifact.WhisperBase.sha256)
        require(bytes in 1..MAX_MODEL_BYTES)
        require(minimumRamMiB in 1024..recommendedRamMiB && recommendedRamMiB <= 65536)
        artifact = AiModelArtifact("https://huggingface.co/ggerganov/whisper.cpp/resolve/$commit/$file", bytes, sha256)
        architecture = match.groupValues[1]
        quantization = match.groupValues[2].ifEmpty { "f16" }
        displayName = "Whisper ${architecture.replaceFirstChar { it.uppercaseChar() }} ${quantization.uppercase()}"
    }
}

internal enum class WhisperFit(
    val available: Boolean,
) {
    READY(true),
    MAY_BE_SLOW(true),
    UNSUPPORTED_ABI(false),
    LOW_MEMORY(false),
    LOW_STORAGE(false),
}

internal data class WhisperDevice(
    val abis: List<String>,
    val totalMemory: Long,
    val availableBytes: Long,
) {
    fun fit(model: WhisperCatalogModel): WhisperFit =
        when {
            abis.none { it == "arm64-v8a" || it == "x86_64" } -> WhisperFit.UNSUPPORTED_ABI
            totalMemory < model.minimumRamMiB * MIB -> WhisperFit.LOW_MEMORY
            availableBytes < model.bytes + FREE_SPACE_RESERVE_BYTES -> WhisperFit.LOW_STORAGE
            totalMemory < model.recommendedRamMiB * MIB -> WhisperFit.MAY_BE_SLOW
            else -> WhisperFit.READY
        }
}

internal data class WhisperCatalogState(
    val revision: Int,
    val models: List<WhisperCatalogModel>,
    val device: WhisperDevice,
    val refresh: Refresh = Refresh.OFFLINE,
) {
    enum class Refresh { OFFLINE, REFRESHING, VERIFIED, FAILED }
}

@Singleton
internal class WhisperCatalog(
    private val cache: File,
    private val seed: () -> ByteArray,
    private val device: () -> WhisperDevice,
    private val http: () -> Call.Factory,
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) : this(
        File(context.noBackupFilesDir, ASSET),
        {
            context.assets
                .open(ASSET)
                .source()
                .buffer()
                .use { it.catalogBytes() }
        },
        {
            val memory = ActivityManager.MemoryInfo()
            checkNotNull(context.getSystemService(ActivityManager::class.java)).getMemoryInfo(memory)
            WhisperDevice(Build.SUPPORTED_64_BIT_ABIS.asList(), memory.totalMem, StatFs(context.noBackupFilesDir.absolutePath).availableBytes)
        },
        { catalogHttp },
    )

    private val mutex = Mutex()
    private val bundled by lazy { decodeWhisperCatalog(seed()) }

    suspend fun load(refresh: Boolean): WhisperCatalogState =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val offline =
                    if (cache.isFile) {
                        tryCatalog { decodeWhisperCatalog(cache.source().buffer().use { it.catalogBytes() }) }
                            ?.takeIf { it.revision > bundled.revision }
                    } else {
                        null
                    } ?: bundled
                val local = device()
                if (!refresh) return@withLock WhisperCatalogState(offline.revision, offline.models, local)
                val updated =
                    tryCatalog {
                        val sha = verifiedCommit(get(COMMITS))
                        currentCoroutineContext().ensureActive()
                        val bytes = get("https://raw.githubusercontent.com/$OWNER/motd/$sha/$PATH")
                        val remote = decodeWhisperCatalog(bytes)
                        require(remote.revision > offline.revision || remote == offline)
                        if (remote != offline) {
                            currentCoroutineContext().ensureActive()
                            save(bytes)
                        }
                        remote
                    }
                if (updated != null) {
                    WhisperCatalogState(updated.revision, updated.models, local, WhisperCatalogState.Refresh.VERIFIED)
                } else {
                    WhisperCatalogState(offline.revision, offline.models, local, WhisperCatalogState.Refresh.FAILED)
                }
            }
        }

    private fun get(url: String): ByteArray {
        val request =
            Request
                .Builder()
                .url(url)
                .header("User-Agent", "motd")
                .header("Accept-Encoding", "identity")
                .build()
        return http().newCall(request).execute().use { response ->
            require(response.code == 200)
            require(response.body.contentLength() <= MAX_BYTES)
            response.body.source().catalogBytes()
        }
    }

    private fun save(bytes: ByteArray) {
        val temporary = File.createTempFile("whisper-catalog-", ".tmp", cache.parentFile)
        try {
            FileOutputStream(temporary).use {
                it.write(bytes)
                it.fd.sync()
            }
            Files.move(temporary.toPath(), cache.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            temporary.delete()
        }
    }
}

private inline fun tryCatalog(read: () -> WhisperFeed): WhisperFeed? =
    try {
        read()
    } catch (_: IOException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

private fun BufferedSource.catalogBytes(): ByteArray {
    require(!request(MAX_BYTES + 1))
    return readByteArray()
}

private fun verifiedCommit(bytes: ByteArray): String {
    val commit = requireNotNull(Json.parseToJsonElement(bytes.decodeToString(throwOnInvalidSequence = true)).jsonArray.singleOrNull()).jsonObject
    for (role in listOf("author", "committer")) {
        val account = requireNotNull(commit[role]?.jsonObject)
        require(account["id"] == JsonPrimitive(OWNER_ID) && account["login"] == JsonPrimitive(OWNER))
    }
    val verification = requireNotNull(commit["commit"]?.jsonObject?.get("verification")?.jsonObject)
    require(verification["verified"] == JsonPrimitive(true) && verification["reason"] == JsonPrimitive("valid"))
    require(verification.string("signature").isNotBlank())
    return commit.string("sha").also { require(commitId.matches(it)) }
}

internal data class WhisperFeed(
    val revision: Int,
    val models: List<WhisperCatalogModel>,
)

internal fun decodeWhisperCatalog(bytes: ByteArray): WhisperFeed {
    require(bytes.size <= MAX_BYTES)
    val root = Json.parseToJsonElement(bytes.decodeToString(throwOnInvalidSequence = true)).jsonObject
    require(root.keys == setOf("version", "revision", "runtime", "license", "models"))
    require(root["version"] == JsonPrimitive(1) && root["runtime"] == JsonPrimitive(AiModelFormat.WHISPER_GGML.name))
    require(root["license"] == JsonPrimitive("MIT"))
    val revision = root.number("revision").toInt()
    require(revision > 0)
    val entries = requireNotNull(root["models"]?.jsonArray)
    require(entries.size in 1..32)
    val models =
        entries.map {
            val entry = it.jsonObject
            require(entry.keys == setOf("file", "commit", "bytes", "sha256", "minimumRamMiB", "recommendedRamMiB"))
            WhisperCatalogModel(
                entry.string("file"),
                entry.string("commit"),
                entry.number("bytes").toLong(),
                entry.string("sha256"),
                entry.number("minimumRamMiB").toInt(),
                entry.number("recommendedRamMiB").toInt(),
            )
        }
    require(models.map { it.sha256 }.toSet().size == models.size && models.map { it.file }.toSet().size == models.size)
    return WhisperFeed(revision, models)
}

private fun JsonObject.string(key: String) = requireNotNull(this[key] as? JsonPrimitive).also { require(it.isString) }.content

private fun JsonObject.number(key: String) = requireNotNull(this[key] as? JsonPrimitive).also { require(!it.isString) }.content
